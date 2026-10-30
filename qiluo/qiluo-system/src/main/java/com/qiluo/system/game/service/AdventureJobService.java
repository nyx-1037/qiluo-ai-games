package com.qiluo.system.game.service;

import static com.qiluo.common.game.AdventureModelProtocol.INPUT;
import static com.qiluo.common.game.AdventureModelProtocol.INTENT;
import static com.qiluo.common.game.AdventureModelProtocol.OUTPUT;
import static com.qiluo.common.game.AdventureModelProtocol.PLAN;
import static com.qiluo.common.game.AdventureModelProtocol.SCENE;
import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureModelProtocol;
import com.qiluo.common.game.GameException;
import com.qiluo.system.game.adventure.AdventureRules;
import com.qiluo.system.game.adventure.AdventureValidator;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Usage;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 共享有界执行器、额度账本和租约的叙事流水线。无对手、无重试，审核失败关闭自由生成。 */
@Service
public class AdventureJobService {
  private static final Logger LOG = LoggerFactory.getLogger(AdventureJobService.class);
  private final GameMapper mapper;
  private final AdventureStore store;
  private final AiBillingService billing;
  private final TransactionTemplate tx;
  private final Executor executor;
  private final Clock clock;

  public AdventureJobService(GameMapper mapper, AdventureStore store, AiBillingService billing,
      TransactionTemplate tx, @Qualifier("gameAiExecutor") Executor executor, Clock clock) {
    this.mapper = mapper;
    this.store = store;
    this.billing = billing;
    this.tx = tx;
    this.executor = executor;
    this.clock = clock;
  }

  /** 调用方已按序锁定并预留；任务与生成中快照必须在同一短事务内插入。 */
  public Job prepare(Match row, ObjectNode config, Usage usage, int calls, String key,
      ObjectNode world, ObjectNode before, ObjectNode resolved, String text,
      LocalDateTime deadline) {
    Job job = new Job();
    job.id = UUID.randomUUID().toString();
    job.matchId = row.id;
    job.userId = row.userId;
    job.version = row.version;
    job.seat = null;
    job.kind = "NARRATIVE";
    job.requestKey = key;
    job.phase = "QUEUED";
    job.createTime = LocalDateTime.now(clock);
    job.updateTime = job.createTime;
    job.leaseUntil = deadline;
    long budget = config.path("contextTokens").asLong() + config.path("maxTokens").asLong();
    ObjectNode payload = object().put("usageDate", usage.usageDate.toString())
        .put("remainingCalls", calls).put("remainingTokens", calls * budget)
        .put("step", "QUEUED").put("source", "").put("message", "等待叙事生成与审核");
    payload.set("config", config.deepCopy());
    payload.set("before", before.deepCopy());
    if (resolved != null) {
      payload.set("resolved", resolved.deepCopy());
    }
    if (world != null) {
      payload.set("inputWorld", world.deepCopy());
    }
    if (text != null) {
      payload.put("inputText", text);
    }
    job.payload = payload.toString();
    require(mapper.insertJob(job) == 1, 409, "叙事任务创建冲突");
    return job;
  }

  /** 只能在 prepare 所在事务提交之后调用，重复命令不会传入任务。 */
  public void submit(Job job) {
    if (job == null) {
      return;
    }
    try {
      executor.execute(() -> run(job.id));
    } catch (RejectedExecutionException full) {
      fallback(job, "执行队列已满，已关闭自由生成");
    }
  }

  /** 一次开场最多三请求，选项两请求，自由意图四请求；每一阶段均单独计量。 */
  public void run(String id) {
    Job job = mapper.job(id);
    if (job == null || !"NARRATIVE".equals(job.kind) || mapper.claimJob(id) != 1) {
      return;
    }
    try {
      ObjectNode payload = read(job.payload);
      ObjectNode before = (ObjectNode) payload.get("before");
      ObjectNode resolved = payload.has("resolved") ? (ObjectNode) payload.get("resolved") : null;
      boolean opening = job.requestKey.startsWith("OPEN:");
      if (opening) {
        review(job, INPUT, payload.get("inputWorld"), payload.path("inputWorld").path("exclusions").asText(), 3);
        resolved.set("world", payload.get("inputWorld").deepCopy());
        resolved.put("title", payload.path("inputWorld").path("name").asText());
        ((ObjectNode) resolved.get("hero")).put("role", payload.path("inputWorld").path("role").asText());
        progress(job, "PLAN", resolved);
      } else if (payload.has("inputText")) {
        review(job, INPUT, payload.get("inputText"), before.path("world").path("exclusions").asText(), 4);
        ObjectNode context = context(before).put("text", payload.path("inputText").asText());
        ObjectNode intent = invoke(job, INTENT, context, 3, answer -> {
          AdventureModelProtocol.validate(INTENT, answer);
          if (!answer.path("needsInput").asBoolean()) {
            AdventureRules.apply(before, answer.path("choiceId").asText());
          }
        });
        if (intent.path("needsInput").asBoolean()) {
          complete(job, null, null, false, false, "行动尚不明确，请选择选项或补充意图");
          return;
        }
        resolved = AdventureRules.apply(before, intent.path("choiceId").asText());
        progress(job, "GENERATE", resolved);
      }
      ObjectNode target = resolved;
      require(target != null, GameException.MODEL, "行动未获得规则裁决");
      ObjectNode generation = context(target);
      generation.put("outcome", AdventureRules.builtin(target).path("text").asText());
      String purpose = opening ? PLAN : SCENE;
      ObjectNode answer = invoke(job, purpose, generation, 2,
          value -> AdventureValidator.scene(target, value, purpose));
      // 创作模型输出的每个文字字段一起送入独立审核，审核前不写正文、不修改公开状态。
      ObjectNode material = object();
      material.set("world", target.path("world"));
      material.set("generated", answer);
      review(job, OUTPUT, material, target.path("world").path("exclusions").asText(), 1);
      AdventureValidator.decorate(target, answer);
      complete(job, target, AdventureValidator.content(target, answer), false, false, "叙事已生成并完成独立审核");
    } catch (RuntimeException failed) {
      // 只记录任务标识，不记录未审核的输入输出、凭证或供应商异常。
      LOG.warn("冒险生成或审核未完成，关闭自由生成，任务={}", id);
      fallback(job, "生成或审核未通过，已关闭自由生成；可继续使用内置选项");
    }
  }

  /** 上下文只包含有界世界和已解锁事实；从不读取其他用户或完整历史正文。 */
  private ObjectNode context(ObjectNode state) {
    ObjectNode context = object();
    ObjectNode facts = AdventureRules.publicFacts(state);
    facts.remove(List.of("world", "choices"));
    context.set("facts", facts);
    context.set("choices", AdventureValidator.candidates(state));
    var entities = context.putArray("entities");
    AdventureValidator.entities(state).forEach(entities::add);
    context.set("world", state.path("world").deepCopy());
    context.set("history", state.has("_history") ? state.get("_history").deepCopy()
        : object().putArray("history"));
    return context;
  }

  private void review(Job job, String purpose, com.fasterxml.jackson.databind.JsonNode material,
      String exclusions, int stages) {
    ObjectNode context = object().put("exclusions", exclusions);
    context.set("material", material);
    invoke(job, purpose, context, stages, answer -> {
      AdventureModelProtocol.validate(purpose, answer);
      require("ALLOW".equals(answer.path("verdict").asText()), GameException.MODEL, "独立审核未放行");
    });
  }

  /** 每阶段按剩余阶段数分配期限，排队与准备时间已计入同一个 50 秒租约。 */
  private ObjectNode invoke(Job job, String purpose, ObjectNode context, int stages,
      Consumer<ObjectNode> validator) {
    progress(job, purpose, null);
    long remaining = Duration.between(LocalDateTime.now(clock), job.leaseUntil).toMillis();
    require(remaining > stages * 250L, GameException.MODEL, "叙事任务期限已到");
    ObjectNode config = (ObjectNode) read(job.payload).path("config");
    long millis = Math.min((remaining - 100) / stages, config.path("timeoutSeconds").asLong(10) * 1000);
    context.put("_purpose", purpose);
    return billing.call(job.userId, job.id, config, config.path("credentialRef").asText(),
        context, Duration.ofMillis(millis), validator).answer();
  }

  /** 写细阶段与已裁决结果供崩溃恢复使用，保持 owner → usage → match → job 锁序。 */
  private void progress(Job original, String step, ObjectNode resolved) {
    tx.executeWithoutResult(status -> {
      lockBilling(original);
      Match match = store.owned(original.userId, original.matchId, true);
      Job job = mapper.lockJob(original.id);
      require(current(match, job) && job.leaseUntil.isAfter(LocalDateTime.now(clock)),
          409, "叙事任务已失效");
      ObjectNode payload = read(job.payload).put("step", step);
      if (resolved != null) {
        payload.set("resolved", resolved.deepCopy());
      }
      job.phase = INTENT.equals(step) ? "DECIDING" : "ANALYZING";
      job.payload = payload.toString();
      require(mapper.updateJob(job) == 1, 409, "叙事阶段冲突");
    });
  }

  private void lockBilling(Job job) {
    billing.lockOwner(job.userId);
    ObjectNode payload = read(job.payload);
    if (payload.path("remainingCalls").asLong() > 0) {
      billing.lock(job.userId, LocalDate.parse(payload.path("usageDate").asText()));
    }
  }

  private boolean current(Match match, Job job) {
    return MatchStore.isActive(job) && "NARRATIVE".equals(job.kind) && job.seat == null
        && match.userId == job.userId && match.id.equals(job.matchId)
        && "PLAYING".equals(match.status) && match.version == job.version;
  }

  /** 队列满、失败与调度恢复共用入口；未理解行动绝不选择一个猜测动作执行。 */
  public void fallback(Job original, String message) {
    Job latest = mapper.job(original.id);
    if (!MatchStore.isActive(latest)) {
      return;
    }
    ObjectNode payload = read(latest.payload);
    ObjectNode resolved = payload.has("resolved") ? (ObjectNode) payload.get("resolved") : null;
    complete(latest, resolved, resolved == null ? null : AdventureRules.builtin(resolved),
        true, true, message);
  }

  /** 二次围栏只提交已审核正文或安全内置结果；迟到、取消、放弃一律不能推进剧情。 */
  private void complete(Job original, ObjectNode candidate, ObjectNode content,
      boolean fallback, boolean disable, String message) {
    tx.executeWithoutResult(status -> {
      lockBilling(original);
      Match match = store.owned(original.userId, original.matchId, true);
      Job job = mapper.lockJob(original.id);
      if (!MatchStore.isActive(job)) {
        return;
      }
      ObjectNode payload = read(job.payload);
      if (!current(match, job)) {
        cancelLocked(job, "状态已改变，丢弃在途答案");
        return;
      }
      boolean expired = !job.leaseUntil.isAfter(LocalDateTime.now(clock));
      // 过期恢复只恢复可操作状态，不把迟到模型答案或已暂存行动推进为已执行。
      ObjectNode next = candidate == null || expired
          ? ((ObjectNode) payload.path("before")).deepCopy() : candidate.deepCopy();
      ObjectNode accepted = expired ? null : content;
      if (candidate == null || expired) {
        next.put("phase", "NEEDS_INPUT");
      }
      if (disable || expired) {
        next.put("useModel", false).putNull("textModelId");
        next.remove("_generatedChoices");
      }
      next.put("message", expired ? "任务已过期，未推进剧情；请选择内置选项" : message);
      AdventureRules.refresh(next);
      store.save(match, next, "@narrative-" + job.id, accepted);
      job.phase = expired ? "CANCELLED" : fallback ? "FALLBACK" : "COMPLETED";
      payload.put("source", accepted == null ? "" : accepted.path("source").asText())
          .put("message", next.path("message").asText()).put("step", "DONE");
      billing.release(job, payload);
      strip(payload);
      job.payload = payload.toString();
      require(mapper.updateJob(job) == 1, 409, "叙事任务收尾冲突");
    });
  }

  /** 调用方已持有 owner、账本、match、job；在途已发送额度不会被 release 退还。 */
  public void cancelLocked(Job job, String message) {
    if (!MatchStore.isActive(job)) {
      return;
    }
    ObjectNode payload = read(job.payload).put("message", message).put("step", "DONE").put("source", "");
    billing.release(job, payload);
    strip(payload);
    job.phase = "CANCELLED";
    job.payload = payload.toString();
    require(mapper.updateJob(job) == 1, 409, "叙事取消冲突");
  }

  private static void strip(ObjectNode payload) {
    payload.remove(List.of("config", "before", "resolved", "inputText", "inputWorld"));
  }
}
