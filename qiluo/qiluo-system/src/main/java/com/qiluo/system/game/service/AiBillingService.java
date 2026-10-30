package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRows.Usage;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 独立数据库额度账本，任何基础设施异常均关闭付费通道，不阻止本地玩法。 */
@Service
public class AiBillingService {
  private final GameMapper mapper;
  private final TransactionTemplate tx;
  private final ModelGateway gateway;
  private final Clock clock;

  public AiBillingService(GameMapper mapper, TransactionTemplate tx, ModelGateway gateway,
      Clock clock) {
    this.mapper = mapper;
    this.tx = tx;
    this.gateway = gateway;
    this.clock = clock;
  }

  public ObjectNode limits() {
    try {
      String saved = mapper.quota();
      ObjectNode limits = saved == null ? object().put("dailyCalls", 1000)
          .put("dailyTokens", 1000000).put("rpm", 30).put("concurrency", 1) : read(saved);
      // 配置损坏不能通过隐式类型转换或截断恢复成意外的大额度。
      limit(limits.get("dailyCalls"), 100000);
      limit(limits.get("dailyTokens"), 1000000000);
      limit(limits.get("rpm"), 600);
      limit(limits.get("concurrency"), 8);
      return limits;
    } catch (RuntimeException unavailable) {
      // 统一为独立额度错误，使任务可转入不收费的规则路径，且不回显配置正文。
      throw new GameException(GameException.QUOTA, "额度配置不可用");
    }
  }

  private void limit(JsonNode value, long maximum) {
    require(value != null && value.isIntegralNumber() && value.canConvertToLong()
        && value.longValue() > 0 && value.longValue() <= maximum,
        GameException.QUOTA, "额度配置不可用");
  }

  /** 必须先锁用户再读取计量快照，避免跨午夜和可重复读快照产生并发放行。 */
  public void lockOwner(long owner) {
    require(mapper.lockOwner(owner) != null, 403, "用户不可用");
  }

  /** 调用方持有短事务；锁顺序为用户、日账本、对局、任务。 */
  public Usage lock(long owner, LocalDate day) {
    lockOwner(owner);
    mapper.ensureUsage(owner, day);
    Usage usage = mapper.lockUsage(owner, day);
    require(usage != null, GameException.QUOTA, "额度账本不可用");
    return usage;
  }

  /** 固定管理员测试与游戏任务共享并发限制，没有身份豁免。 */
  public int active(long owner) {
    return mapper.activeJobs(owner)
        + mapper.activeTests(owner, LocalDateTime.now(clock).minusSeconds(50));
  }

  public boolean reserve(Usage usage, long calls, long tokens, ObjectNode limits) {
    require(calls >= 0 && tokens >= 0 && usage.calls >= 0 && usage.tokens >= 0,
        GameException.QUOTA, "额度计量无效");
    if (calls > limits.path("dailyCalls").asLong() - usage.calls
        || tokens > limits.path("dailyTokens").asLong() - usage.tokens) {
      return false;
    }
    require(mapper.adjustUsage(usage.userId, usage.usageDate, calls, tokens) == 1,
        GameException.QUOTA, "额度预留失败");
    return true;
  }

  /** 释放只覆盖尚未发起的请求；已发出但无返回的请求保守计量。 */
  public void release(Job job, ObjectNode payload) {
    long calls = payload.path("remainingCalls").asLong();
    long tokens = payload.path("remainingTokens").asLong();
    if (calls > 0 || tokens > 0) {
      require(mapper.adjustUsage(job.userId, LocalDate.parse(payload.path("usageDate").asText()),
          -calls, -tokens) == 1, GameException.QUOTA, "额度释放失败");
      payload.put("remainingCalls", 0).put("remainingTokens", 0);
    }
  }

  public ModelGateway.Result call(long owner, String jobId, ObjectNode config,
      String credential, ObjectNode context, Duration timeout) {
    return call(owner, jobId, config, credential, context, timeout, answer -> {});
  }

  /** 校验纳入结算范围：收到真实用量但答案非法时仍计费，并记录失败而非成功。 */
  public ModelGateway.Result call(long owner, String jobId, ObjectNode config,
      String credential, ObjectNode context, Duration timeout, Consumer<ObjectNode> validator) {
    long started = System.nanoTime();
    long budget = config.path("contextTokens").asLong() + config.path("maxTokens").asLong();
    require(budget > 0 && budget <= 40960, GameException.QUOTA, "请求预算无效");
    Payload call = tx.execute(status -> begin(owner, jobId, config, budget));
    ModelGateway.Result result = null;
    try {
      Duration remaining = timeout.minusNanos(System.nanoTime() - started);
      if (remaining.isNegative() || remaining.isZero()) {
        throw new ModelGateway.RequestFailure(false, null);
      }
      // 此处位于事务之外。SDK 关闭重试，一次调用只有一个账单。
      result = gateway.call(config, credential, context, remaining);
      require(result != null && result.answer() != null, GameException.MODEL, "模型答案为空");
      validator.accept(result.answer());
    } catch (ModelGateway.RequestFailure failure) {
      settle(call, failure.observed(), budget, started, failure.sent() ? "FAILED" : "REJECTED");
      throw new GameException(GameException.MODEL, failure.sent()
          ? "模型调用失败，已记录用量" : "模型请求前校验未通过，未消耗调用额度");
    } catch (RuntimeException failure) {
      // 无法证明请求未发出时绝不退还调用次数；校验失败保留已观察到的真实用量。
      settle(call, result, budget, started, "FAILED");
      throw new GameException(GameException.MODEL, "模型请求或答案校验失败，已记录用量");
    }
    settle(call, result, budget, started, "SUCCESS");
    return result;
  }

  private Payload begin(long owner, String jobId, ObjectNode config, long budget) {
    lockOwner(owner);
    Job initial = jobId == null ? null : mapper.job(jobId);
    require(jobId == null || initial != null, GameException.QUOTA, "任务不存在");
    require(initial == null || initial.userId == owner, 404, "任务不存在或无权访问");
    LocalDate date = initial == null ? LocalDate.now(clock)
        : LocalDate.parse(read(initial.payload).path("usageDate").asText());
    Usage usage = lock(owner, date);
    ObjectNode limits = limits();
    require(mapper.recentCalls(owner, LocalDateTime.now(clock).minusMinutes(1))
        < limits.path("rpm").asInt(), GameException.QUOTA, "每分钟调用额度已用尽");
    if (initial == null) {
      require(active(owner) < limits.path("concurrency").asInt(),
          GameException.QUOTA, "已有在途任务或模型测试");
      require(reserve(usage, 1, budget, limits), GameException.QUOTA, "当日模型额度已用尽");
    } else {
      Match match = mapper.lockMatch(owner, initial.matchId);
      Job current = mapper.lockJob(jobId);
      require(match != null && current != null && "PLAYING".equals(match.status)
          && match.version == current.version && current.userId == owner
          && MatchStore.isActive(current) && current.leaseUntil.isAfter(LocalDateTime.now(clock)),
          GameException.CONFLICT, "任务已过期或对局已改变");
      ObjectNode payload = read(current.payload);
      require(payload.path("remainingCalls").asLong() > 0
          && payload.path("remainingTokens").asLong() >= budget,
          GameException.QUOTA, "任务预留额度不足");
      payload.put("remainingCalls", payload.path("remainingCalls").asLong() - 1)
          .put("remainingTokens", payload.path("remainingTokens").asLong() - budget);
      current.payload = payload.toString();
      require(mapper.updateJob(current) == 1, GameException.CONFLICT, "任务已完成");
    }
    Payload row = new Payload();
    row.userId = owner;
    row.matchId = initial == null ? null : initial.matchId;
    row.createTime = LocalDateTime.now(clock);
    ObjectNode payload = object().put("userName", Long.toString(owner))
        .put("model", config.path("model").asText())
        .put("requestedModel", config.path("model").asText())
        .put("configVersion", config.path("version").asLong())
        .put("actualModelKnown", false).put("provider", config.path("provider").asText())
        .put("status", "PENDING").put("inputTokens", budget).put("outputTokens", 0)
        .put("estimated", true).put("latencyMs", 0).put("message", "请求在途，预留保守计量")
        .put("usageDate", date.toString()).put("createdAt", row.createTime.toString());
    if (initial != null) {
      payload.put("jobId", initial.id);
    }
    row.payload = payload.toString();
    require(mapper.insertCall(row) == 1, GameException.QUOTA, "调用账单预留失败");
    return row;
  }

  private void settle(Payload call, ModelGateway.Result result, long reserved, long started,
      String status) {
    tx.executeWithoutResult(transaction -> {
      ObjectNode payload = read(call.payload);
      boolean rejected = "REJECTED".equals(status);
      boolean known = result != null && result.inputTokens() != null && result.outputTokens() != null
          && result.inputTokens() >= 0 && result.outputTokens() >= 0
          && result.inputTokens() < 1000000000L && result.outputTokens() < 1000000000L;
      long used = rejected ? 0 : known ? result.inputTokens() + result.outputTokens() : reserved;
      LocalDate date = LocalDate.parse(payload.path("usageDate").asText());
      lock(call.userId, date);
      require(mapper.adjustUsage(call.userId, date, rejected ? -1 : 0, used - reserved) == 1,
          GameException.QUOTA, "额度结算失败");
      payload.put("status", status).put("estimated", !known && !rejected)
          .put("actualRequest", !rejected)
          .put("inputTokens", rejected ? 0 : known ? result.inputTokens() : reserved)
          .put("outputTokens", rejected ? 0 : known ? result.outputTokens() : 0)
          .put("latencyMs", Duration.ofNanos(System.nanoTime() - started).toMillis())
          .put("message", rejected ? "请求前拒绝，预留额度已退还"
              : known ? "已按供应商用量结算" : "用量未知，按预留估算");
      if (result != null && safeIdentifier(result.actualModel())) {
        payload.put("model", result.actualModel()).put("actualModelKnown", true);
      }
      if (result != null && safeIdentifier(result.requestId())) {
        payload.put("requestId", result.requestId());
      }
      call.payload = payload.toString();
      require(mapper.updateCall(call) == 1, GameException.QUOTA, "调用账单结算失败");
    });
  }

  private boolean safeIdentifier(String value) {
    return value != null && value.matches("[a-zA-Z0-9._:/@-]{1,200}");
  }
}
