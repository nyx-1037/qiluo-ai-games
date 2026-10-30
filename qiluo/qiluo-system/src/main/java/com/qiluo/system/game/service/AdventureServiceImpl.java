package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.node;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureContracts.Abandon;
import com.qiluo.common.game.AdventureContracts.Action;
import com.qiluo.common.game.AdventureContracts.Create;
import com.qiluo.common.game.AdventureContracts.ScriptId;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.api.AdventureService;
import com.qiluo.system.game.adventure.AdventureRules;
import com.qiluo.system.game.adventure.AdventureScripts;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Usage;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 独立叙事编排：短事务提交状态与任务后才投递，不借用棋类引擎或对手身份。 */
@Service
public class AdventureServiceImpl implements AdventureService {
  private final GameMapper mapper;
  private final AdventureStore store;
  private final AdventureJobService jobs;
  private final GameModelServiceImpl models;
  private final AiBillingService billing;
  private final TransactionTemplate tx;
  private final Clock clock;

  public AdventureServiceImpl(GameMapper mapper, AdventureStore store, AdventureJobService jobs,
      GameModelServiceImpl models, AiBillingService billing, TransactionTemplate tx, Clock clock) {
    this.mapper = mapper;
    this.store = store;
    this.jobs = jobs;
    this.models = models;
    this.billing = billing;
    this.tx = tx;
    this.clock = clock;
  }

  private record Prepared(String id, Job job) {}

  @Override
  public List<ObjectNode> scripts() {
    return AdventureScripts.catalog();
  }

  @Override
  public ObjectNode create(long owner, Create input) {
    require(input != null && input.scriptId() != null && input.length() != null
        && input.useModel() != null && input.world() != null && input.isCustomModelEnabled(),
        400, "冒险开局参数无效");
    LocalDateTime deadline = LocalDateTime.now(clock).plusSeconds(50);
    Prepared prepared = execute(disabled -> {
      billing.lockOwner(owner);
      Match existing = mapper.created(owner, input.commandId());
      if (existing != null) {
        require("ADVENTURE".equals(existing.gameType), 409, "命令已用于其他游戏开局");
        return new Prepared(existing.id, null);
      }
      ObjectNode config = !disabled && input.useModel() ? models.adventureSnapshot(input.textModelId()) : null;
      require(input.scriptId() != ScriptId.CUSTOM || config != null,
          GameException.MODEL, "自定义世界需要可用文本模型与审核额度");
      Usage usage = config == null ? null : billing.lock(owner, LocalDate.now(clock));
      if (config != null && !reserve(owner, usage, config, 3)) {
        config = null;
      }
      require(input.scriptId() != ScriptId.CUSTOM || config != null,
          GameException.QUOTA, "自定义世界审核额度不足");
      Match row = new Match();
      row.id = UUID.randomUUID().toString();
      row.userId = owner;
      row.commandId = input.commandId();
      row.gameType = "ADVENTURE";
      row.status = "PLAYING";
      row.createTime = LocalDateTime.now(clock);
      row.updateTime = row.createTime;
      ObjectNode state = AdventureRules.initial(input.scriptId(), input.length());
      configure(state, config);
      if (config == null) {
        state.put("message", input.useModel() ? "模型或额度不可用，使用内置剧情；自由文本不可用"
            : "内置剧情模式，不调用模型；自由文本不可用");
        store.insert(row, state, AdventureRules.builtin(state));
        return new Prepared(row.id, null);
      }
      ObjectNode resolved = state.deepCopy();
      state.put("phase", "GENERATING").put("message", "正在生成并独立审核开场");
      state.putArray("choices");
      store.insert(row, state, null);
      Job job = jobs.prepare(row, config, usage, 3, "OPEN:" + input.commandId(),
          node(input.world()), resolved, resolved, null, deadline);
      return new Prepared(row.id, job);
    }, input.scriptId() != ScriptId.CUSTOM);
    jobs.submit(prepared.job());
    return match(owner, prepared.id());
  }

  @Override
  public ObjectNode match(long owner, String id) {
    Match row = store.owned(owner, id, false);
    return AdventureStore.view(row, mapper.latestJob(id), clock);
  }

  @Override
  public ObjectNode act(long owner, String id, Action input) {
    require(input != null && input.isExactlyOneIntent() && input.expectedVersion() != null,
        400, "请选择选项或填写一项明确意图");
    LocalDateTime deadline = LocalDateTime.now(clock).plusSeconds(50);
    Prepared prepared = execute(disabled -> {
      billing.lockOwner(owner);
      Match initial = store.owned(owner, id, false);
      // 同一 owner 串行点内先查幂等，避免重复命令访问损坏配额或再次预留。
      if (mapper.command(id, input.commandId()) != null
          || mapper.requestJob(owner, id, "NARRATIVE", "ACT:" + input.commandId()) != null) {
        return new Prepared(id, null);
      }
      ObjectNode before = store.state(initial);
      store.active(initial, input.expectedVersion());
      require(!MatchStore.isActive(mapper.latestJob(id)), 409, "本局叙事任务仍在执行");
      ObjectNode config = !disabled && before.path("useModel").asBoolean()
          ? models.adventureSnapshot(before.hasNonNull("textModelId") ? before.path("textModelId").asLong() : null)
          : null;
      require(input.text() == null || config != null, 400, "当前自由文本不可用，请选择内置选项");
      ObjectNode resolved = input.choiceId() == null ? null : AdventureRules.apply(before, input.choiceId());
      Usage usage = config == null ? null : billing.lock(owner, LocalDate.now(clock));
      Match row = store.owned(owner, id, true);
      store.active(row, input.expectedVersion());
      int calls = input.text() == null ? 2 : 4;
      if (config != null && !reserve(owner, usage, config, calls)) {
        config = null;
      }
      if (config == null) {
        ObjectNode next = resolved == null ? before.deepCopy() : resolved;
        configure(next, null);
        next.put("message", "模型或额度不可用，请使用内置选项");
        if (resolved == null) {
          next.put("phase", "NEEDS_INPUT");
        }
        store.save(row, next, input.commandId(), resolved == null ? null : AdventureRules.builtin(next));
        return new Prepared(id, null);
      }
      ObjectNode pending = before.deepCopy().put("phase", "GENERATING").put("message", "正在处理并独立审核行动");
      pending.putArray("choices");
      store.save(row, pending, input.commandId(), null);
      Job job = jobs.prepare(row, config, usage, calls, "ACT:" + input.commandId(),
          null, before, resolved, input.text(), deadline);
      return new Prepared(id, job);
    }, true);
    jobs.submit(prepared.job());
    return match(owner, prepared.id());
  }

  /** 预留时用户、日账本已先锁定，且所有幂等检查均已完成。 */
  private boolean reserve(long owner, Usage usage, ObjectNode config, int calls) {
    ObjectNode limits = billing.limits();
    if (billing.active(owner) >= limits.path("concurrency").asInt()) {
      return false;
    }
    long budget = config.path("contextTokens").asLong() + config.path("maxTokens").asLong();
    require(budget > 0 && budget <= 40960, GameException.QUOTA, "模型预算不可用");
    return billing.reserve(usage, calls, calls * budget, limits);
  }

  private static void configure(ObjectNode state, ObjectNode config) {
    state.put("useModel", config != null);
    if (config == null) {
      state.putNull("textModelId");
    } else {
      state.put("textModelId", config.path("id").asLong());
    }
  }

  /** 只有明确的额度基础设施失败可重做不收费路径；绝不重试模型请求。 */
  private Prepared execute(Function<Boolean, Prepared> work, boolean builtinAllowed) {
    try {
      return tx.execute(status -> work.apply(false));
    } catch (DataAccessException unavailable) {
      if (!builtinAllowed) {
        throw new GameException(GameException.QUOTA, "审核额度服务不可用");
      }
      return tx.execute(status -> work.apply(true));
    } catch (GameException unavailable) {
      if (!builtinAllowed || unavailable.getCode() != GameException.QUOTA) {
        throw unavailable;
      }
      return tx.execute(status -> work.apply(true));
    }
  }

  @Override
  public ObjectNode abandon(long owner, String id, Abandon input) {
    tx.executeWithoutResult(status -> {
      billing.lockOwner(owner);
      store.owned(owner, id, false);
      if (mapper.command(id, input.commandId()) != null) {
        return;
      }
      Job initial = mapper.latestJob(id);
      if (MatchStore.isActive(initial) && read(initial.payload).path("remainingCalls").asLong() > 0) {
        billing.lock(owner, LocalDate.parse(read(initial.payload).path("usageDate").asText()));
      }
      Match row = store.owned(owner, id, true);
      store.active(row, input.expectedVersion());
      if (MatchStore.isActive(initial)) {
        jobs.cancelLocked(mapper.lockJob(initial.id), "玩家已放弃，丢弃在途答案");
      }
      ObjectNode state = store.state(row).put("phase", "FINISHED").put("result", "玩家已放弃")
          .put("message", "冒险已放弃，已发送请求仍按实际或保守用量结算");
      state.putArray("choices");
      row.status = "ABANDONED";
      store.save(row, state, input.commandId(), null);
    });
    return match(owner, id);
  }

  @Override
  public ObjectNode content(long owner, String id, long afterSeq, int limit) {
    return store.content(owner, id, afterSeq, limit);
  }
}
