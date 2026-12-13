package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Usage;
import com.qiluo.system.game.engine.GameEngines;
import com.qiluo.system.game.lobby.MatchSettlement;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 唯一任务、预留额度、租约与迟到丢弃；模型请求不持有数据库事务。 */
@Service
public class AiJobService {
  private static final Logger LOG = LoggerFactory.getLogger(AiJobService.class);
  private final GameMapper mapper;
  private final MatchStore store;
  private final AiBillingService billing;
  private final GameModelServiceImpl models;
  private final AiDecisionService decisions;
  private final MatchSettlement settlement;
  private final TransactionTemplate tx;
  private final Executor executor;
  private final Clock clock;
  private final AdventureJobService adventures;

  public AiJobService(GameMapper mapper, MatchStore store, AiBillingService billing,
      GameModelServiceImpl models, AiDecisionService decisions, MatchSettlement settlement,
      TransactionTemplate tx, @Qualifier("gameAiExecutor") Executor executor, Clock clock,
      AdventureJobService adventures) {
    this.mapper = mapper;
    this.store = store;
    this.billing = billing;
    this.models = models;
    this.decisions = decisions;
    this.settlement = settlement;
    this.tx = tx;
    this.executor = executor;
    this.clock = clock;
    this.adventures = adventures;
  }

  private record Prepared(Job job, boolean created) {}

  public ObjectNode request(long owner, String id, long version) {
    LocalDateTime deadline = LocalDateTime.now(clock).plusSeconds(50);
    Prepared prepared;
    try {
      prepared = tx.execute(status -> prepare(owner, id, version, false, deadline));
    } catch (DataAccessException unavailable) {
      // 额度基础设施异常时只能尝试不使用日账本的本地接管。
      prepared = tx.execute(status -> prepare(owner, id, version, true, deadline));
    } catch (GameException unavailable) {
      if (unavailable.getCode() != GameException.QUOTA) {
        throw unavailable;
      }
      prepared = tx.execute(status -> prepare(owner, id, version, true, deadline));
    }
    Job job = prepared.job();
    // 只有插入者投递。重复请求不能填满队列，更不能提前接管另一个线程的模型任务。
    if (prepared.created()) {
      try {
        executor.execute(() -> run(job.id));
      } catch (RejectedExecutionException full) {
        fallback(job, "执行队列已满，本地策略接管");
      }
    }
    return store.view(store.owned(owner, id, false), mapper.job(job.id));
  }

  private Prepared prepare(long owner, String id, long version, boolean quotaUnavailable,
      LocalDateTime deadline) {
    billing.lockOwner(owner);
    Usage usage = quotaUnavailable ? null : billing.lock(owner, LocalDate.now(clock));
    Match match = store.owned(owner, id, true);
    require(!"ADVENTURE".equals(match.gameType), 409, "请使用冒险专用接口");
    // 多人联机一律走同步本地策略，不建任务、不计费、不占额度。
    require(!"MULTI".equals(MatchStore.arena(match)), 409, "多人对局不支持 AI 任务");
    // 已执行的重复请求仍返回原任务，不能因为版本推进再次收费。
    Job existing = mapper.latestJob(id);
    if (existing != null && existing.version == version) {
      return new Prepared(existing, false);
    }
    store.active(match, version);
    ObjectNode snapshot = read(match.payload);
    int seat = snapshot.path("state").path("turn").asInt();
    // 人类回合只有在玩家开启托管后才允许创建任务，且只能由托管代打智能体执行。
    boolean hosted = seat == snapshot.path("humanSeat").asInt();
    require(!hosted || snapshot.path("autopilot").path("enabled").asBoolean(),
        409, "当前不是 AI 回合");
    ObjectNode limits = quotaUnavailable ? object().put("concurrency", 1) : billing.limits();
    require(billing.active(owner) < limits.path("concurrency").asInt(),
        GameException.QUEUED, "已有在途 AI 回合或模型测试，请等待其结束");
    ObjectNode configurations = quotaUnavailable ? object()
        : models.snapshot(actor(snapshot, seat, hosted), snapshot);
    String mode = snapshot.path("mode").asText();
    if ("TEXT_ONLY".equals(mode)) {
      configurations.remove("DECISION");
    } else if ("DECISION_ONLY".equals(mode)) {
      configurations.remove("TEXT");
    }
    long calls = configurations.size();
    long tokens = 0;
    for (JsonNode config : configurations) {
      tokens += config.path("contextTokens").asLong() + config.path("maxTokens").asLong();
    }
    String reason = quotaUnavailable ? "额度服务不可用，本地策略接管" : "等待模型执行";
    if (!quotaUnavailable && !billing.reserve(usage, calls, tokens, limits)) {
      configurations.removeAll();
      calls = 0;
      tokens = 0;
      reason = "额度不足，本地策略接管";
    }
    if (calls == 0 && !quotaUnavailable && reason.equals("等待模型执行")) {
      reason = "未配置可用模型，本地策略接管";
    }
    Job job = new Job();
    job.id = UUID.randomUUID().toString();
    job.matchId = id;
    job.userId = owner;
    job.version = version;
    job.seat = seat;
    job.kind = "DECISION";
    job.requestKey = "turn:" + version + ":" + seat;
    job.phase = "QUEUED";
    job.createTime = LocalDateTime.now(clock);
    job.updateTime = job.createTime;
    job.leaseUntil = deadline;
    // 结算与恢复必须沿用真正锁定的账本日期，不可在准备跨午夜后重新取日期。
    LocalDate usageDate = usage == null ? job.createTime.toLocalDate() : usage.usageDate;
    ObjectNode payload = object().put("remainingCalls", calls).put("remainingTokens", tokens)
        .put("usageDate", usageDate.toString()).put("message", reason);
    payload.set("models", configurations);
    payload.set("snapshot", snapshot);
    if (hosted) {
      payload.put("autopilot", true);
    }
    job.payload = payload.toString();
    require(mapper.insertJob(job) == 1, 409, "任务创建冲突");
    return new Prepared(job, true);
  }

  /** 决策主体：托管任务沿用开启时快照进对局的代打智能体，绝不读取对手席位配置。 */
  private static JsonNode actor(ObjectNode snapshot, int seat, boolean hosted) {
    return hosted ? snapshot.path("autopilot").path("agent")
        : snapshot.path("agentsBySeat").path(seat);
  }

  public void run(String id) {
    Job job = mapper.job(id);
    if (job != null && "NARRATIVE".equals(job.kind)) {
      adventures.run(id);
      return;
    }
    if (job == null || mapper.claimJob(id) != 1) {
      return;
    }
    try {
      ObjectNode payload = read(job.payload);
      ObjectNode snapshot = (ObjectNode) payload.get("snapshot");
      ObjectNode state = (ObjectNode) snapshot.get("state");
      ObjectNode configs = (ObjectNode) payload.get("models");
      AiDecisionService.Decision decision = decisions.decide(
          GameEngines.get(state.path("type").asText()), state, job.seat,
          actor(snapshot, job.seat, MatchStore.hosted(job)), snapshot, configs,
          (kind, config, context) -> invoke(job, kind, config, context));
      if ("LOCAL".equals(decision.source()) && configs.isEmpty()) {
        decision = new AiDecisionService.Decision(decision.action(), "LOCAL",
            payload.path("message").asText(), decision.diagnostics());
      }
      finish(job, decision, false);
    } catch (RuntimeException failed) {
      // 不打印供应商异常或请求体；失败任务由持久化租约保证最终恢复。
      LOG.warn("游戏 AI 任务执行失败，进入规则恢复，任务={}", id);
      fallback(job, "任务失败，本地策略接管");
    }
  }

  private ObjectNode invoke(Job job, String kind, ObjectNode config, ObjectNode context) {
    tx.executeWithoutResult(status -> {
      Job current = mapper.lockJob(job.id);
      require(MatchStore.isActive(current), 409, "任务已完成");
      current.phase = "TEXT".equals(kind) ? "ANALYZING" : "DECIDING";
      require(mapper.updateJob(current) == 1, 409, "任务已完成");
    });
    long remaining = Duration.between(LocalDateTime.now(clock), job.leaseUntil).toMillis();
    require(remaining > 250, GameException.MODEL, "回合总期限已到");
    Duration timeout = Duration.ofMillis(Math.min(remaining,
        config.path("timeoutSeconds").asLong("TEXT".equals(kind) ? 30 : 10) * 1000));
    return billing.call(job.userId, job.id, config, config.path("credentialRef").asText(),
        context, timeout, answer -> {
          decisions.validate(answer, context.path("candidates").size(), "DECISION".equals(kind));
          if ("TEXT".equals(kind)) {
            require(answer.path("summary").isTextual()
                && answer.path("summary").asText().length() <= 500,
                GameException.MODEL, "文本摘要无效");
          }
        }).answer();
  }

  private void fallback(Job job, String message) {
    if ("NARRATIVE".equals(job.kind)) {
      adventures.fallback(job, "叙事任务恢复为可操作状态，未自动推进剧情");
      return;
    }
    ObjectNode snapshot = (ObjectNode) read(job.payload).get("snapshot");
    ObjectNode state = (ObjectNode) snapshot.get("state");
    JsonNode agent = actor(snapshot, job.seat, MatchStore.hosted(job));
    ObjectNode local = GameEngines.get(state.path("type").asText()).chooseLocal(state, job.seat,
        agent.path("personality").asText(), agent.path("difficulty").asInt(3));
    finish(job, new AiDecisionService.Decision(local, "LOCAL", message, object()), true);
  }

  /** 调用方已按 owner → 账本 → 对局 → 任务顺序持锁；只退还未发起的预留，迟到答案由 finish 丢弃。 */
  public void cancelLocked(Job job, String message) {
    if (!MatchStore.isActive(job)) {
      return;
    }
    ObjectNode payload = read(job.payload).put("source", "LOCAL").put("message", message);
    billing.release(job, payload);
    payload.remove(List.of("models", "snapshot"));
    job.phase = "CANCELLED";
    job.payload = payload.toString();
    require(mapper.updateJob(job) == 1, 409, "托管任务取消冲突");
  }

  private void finish(Job original, AiDecisionService.Decision decision, boolean recovery) {
    tx.executeWithoutResult(status -> {
      billing.lockOwner(original.userId);
      ObjectNode initial = read(original.payload);
      if (initial.path("remainingCalls").asLong() > 0) {
        billing.lock(original.userId, LocalDate.parse(initial.path("usageDate").asText()));
      }
      Match match = store.owned(original.userId, original.matchId, true);
      Job job = mapper.lockJob(original.id);
      if (!MatchStore.isActive(job)) {
        return;
      }
      ObjectNode payload = read(job.payload);
      boolean current = "PLAYING".equals(match.status) && match.version == job.version
          && store.state(match).path("turn").asInt() == job.seat;
      boolean expired = !job.leaseUntil.isAfter(LocalDateTime.now(clock));
      if (current && (recovery || !expired)) {
        ObjectNode diagnostics = decision.diagnostics().deepCopy();
        diagnostics.put("source", decision.source()).put("reason", decision.message());
        // 所有可能终局的写操作都走结算入口：AI 落子也可能直接结束对局。
        settlement.apply(match, job.seat, decision.action(), decision.source(),
            "@ai-" + job.id, diagnostics);
        job.phase = "LOCAL".equals(decision.source()) ? "FALLBACK" : "COMPLETED";
        payload.put("source", decision.source()).put("message", decision.message());
      } else if (current) {
        // 迟到的模型答案不得落地，留给过期恢复流程使用纯规则动作。
        return;
      } else {
        job.phase = "CANCELLED";
        payload.put("source", "LOCAL").put("message", "局面已改变，丢弃迟到答案");
      }
      billing.release(job, payload);
      payload.remove(List.of("models", "snapshot"));
      job.payload = payload.toString();
      require(mapper.updateJob(job) == 1, 409, "任务状态冲突");
    });
  }

  /** 重启或超时只恢复一个当前步骤，绝不自动开始下一回合或重新付费。 */
  @Scheduled(fixedDelayString = "${game.ai.recovery-delay-ms:2000}")
  public void recoverExpired() {
    try {
      Job expired = mapper.expiredJob();
      if (expired != null) {
        fallback(expired, "任务租约到期，本地策略恢复");
      }
    } catch (RuntimeException unavailable) {
      LOG.warn("游戏任务恢复暂不可用，将在下一次租约扫描重试");
    }
  }
}
