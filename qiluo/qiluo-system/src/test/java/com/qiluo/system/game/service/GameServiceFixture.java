package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.*;
import static org.mockito.Mockito.*;

import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.common.game.GameContracts.*;
import com.qiluo.common.game.spi.ModelGateway;
import com.qiluo.common.game.spi.ModelSecurity;
import com.qiluo.system.game.domain.GameRows.*;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** 纯内存 Mapper 替身：保留归属、唯一键、CAS 与短事务串行语义，不启动数据库。 */
class GameServiceFixture {
  final MutableClock clock = new MutableClock();
  final Map<String, Match> matches = new LinkedHashMap<>();
  final Map<String, Job> jobs = new LinkedHashMap<>();
  final Map<Long, Payload> agents = new LinkedHashMap<>();
  final Map<Long, Payload> models = new LinkedHashMap<>();
  final Map<Long, Payload> calls = new LinkedHashMap<>();
  final List<Payload> moves = new ArrayList<>();
  final List<Payload> adventureContents = new ArrayList<>();
  final Map<String, Usage> usage = new HashMap<>();
  final AtomicLong ids = new AtomicLong();
  String quota = "{\"dailyCalls\":1000,\"dailyTokens\":1000000,\"rpm\":30,\"concurrency\":1}";
  final GameMapper mapper = mock(GameMapper.class, this::invoke);
  final ModelSecurity security = mock(ModelSecurity.class);
  final ModelGateway gateway = mock(ModelGateway.class);
  final RedisCache cache = mock(RedisCache.class);
  final TransactionTemplate tx = new TransactionTemplate(new MemoryTransactions());
  final List<Runnable> queued = java.util.Collections.synchronizedList(new ArrayList<>());
  Executor executor = queued::add;
  final MatchStore store = new MatchStore(mapper, clock);
  final AiBillingService billing = new AiBillingService(mapper, tx, gateway, clock);
  GameModelServiceImpl modelService;
  AiJobService jobService;
  GameServiceImpl service;
  final AdventureStore adventureStore = new AdventureStore(mapper, clock);
  AdventureJobService adventureJobs;
  AdventureServiceImpl adventures;

  GameServiceFixture() {
    when(security.configured(anyString())).thenReturn(true);
    rebuild();
  }

  void rebuild() {
    modelService = new GameModelServiceImpl(mapper, security, billing, tx, executor, cache, clock);
    adventureJobs = new AdventureJobService(mapper, adventureStore, billing, tx, executor, clock);
    adventures = new AdventureServiceImpl(mapper, adventureStore, adventureJobs, modelService,
        billing, tx, clock);
    jobService = new AiJobService(mapper, store, billing, modelService,
        new AiDecisionService(-1), tx, executor, clock, adventureJobs);
    service = new GameServiceImpl(mapper, store, modelService, jobService, tx, clock);
  }

  Agent agent() { return new Agent(null, "测试智能体", "robot", "稳健", "", 2, null, null); }

  CreateMatch create(GameType type, FirstPlayer first) {
    // 狼人杀必须补齐 6 人局所需的 5 位 AI，其余游戏沿用目录最小席位。
    int count = type == GameType.DOUDIZHU ? 2 : type == GameType.WEREWOLF ? 5 : 1;
    return new CreateMatch("create_" + ids.incrementAndGet(), type,
        java.util.Collections.nCopies(count, agent()), Mode.HYBRID, first, "", false, null);
  }

  Payload model(String kind) {
    Payload row = new Payload();
    row.id = ids.incrementAndGet();
    row.credential = "env:QILUO_GAME_MODEL_TEST";
    row.payload = object().put("kind", kind).put("enabled", true).put("model", "fixture-model")
        .put("provider", kind.equals("TEXT") ? "OPENAI" : "TYPESAFE")
        .put("contextTokens", 8192).put("maxTokens", 2048).put("timeoutSeconds", 10)
        .put("credentialType", "ENV").put("baseUrl", "https://fixture.invalid/v1")
        .put("thinkingType", "NONE").toString();
    models.put(row.id, row);
    return row;
  }

  private Object invoke(InvocationOnMock call) throws Throwable {
    Object[] a = call.getArguments();
    return switch (call.getMethod().getName()) {
      case "lockOwner" -> (Long) a[0];
      case "models" -> copies(models.values());
      case "model" -> copy(models.get((Long) a[0]));
      case "insertModel" -> insert(models, (Payload) a[0]);
      case "updateModel" -> {
        Payload row = (Payload) a[0];
        Payload old = models.get(row.id);
        if (old == null || old.version != row.version) { yield 0; }
        Payload next = copy(row); next.version++;
        models.put(next.id, next); yield 1;
      }
      case "deleteModel" -> models.remove((Long) a[0]) == null ? 0 : 1;
      case "agents" -> agents.values().stream().filter(r -> r.userId == (Long) a[0]).map(GameServiceFixture::copy).toList();
      case "insertAgent" -> insert(agents, (Payload) a[0]);
      case "updateAgent" -> {
        Payload row = (Payload) a[0]; Payload old = agents.get(row.id);
        if (old == null || old.userId != row.userId) { yield 0; }
        agents.put(row.id, copy(row)); yield 1;
      }
      case "deleteAgent" -> {
        Payload row = agents.get((Long) a[1]);
        yield row != null && row.userId == (Long) a[0] && agents.remove(row.id) != null ? 1 : 0;
      }
      case "match", "lockMatch" -> {
        Match row = matches.get((String) a[1]);
        yield row != null && row.userId == (Long) a[0] ? copy(row) : null;
      }
      case "matches" -> matches.values().stream().filter(r -> r.userId == (Long) a[0]).map(GameServiceFixture::copy).toList();
      case "created" -> matches.values().stream().filter(r -> r.userId == (Long) a[0]
          && r.commandId.equals(a[1])).findFirst().map(GameServiceFixture::copy).orElse(null);
      case "insertMatch" -> {
        Match row = (Match) a[0];
        if (matches.values().stream().anyMatch(r -> r.userId == row.userId && r.commandId.equals(row.commandId))) {
          throw new DuplicateKeyException("测试唯一键");
        }
        matches.put(row.id, copy(row)); yield 1;
      }
      case "casMatch" -> {
        Match row = (Match) a[0]; Match old = matches.get(row.id);
        if (old == null || old.version != row.version || !old.status.equals("PLAYING")) { yield 0; }
        Match next = copy(row); next.version++;
        matches.put(row.id, next); yield 1;
      }
      case "moves" -> moves.stream().filter(r -> r.matchId.equals(a[0])).map(GameServiceFixture::copy).toList();
      case "command" -> moves.stream().filter(r -> r.matchId.equals(a[0]) && r.commandId.equals(a[1]))
          .findFirst().map(GameServiceFixture::copy).orElse(null);
      case "insertMove" -> {
        Payload row = (Payload) a[0];
        if (moves.stream().anyMatch(r -> r.matchId.equals(row.matchId)
            && (r.seq == row.seq || r.commandId.equals(row.commandId)))) {
          throw new DuplicateKeyException("测试事件唯一键");
        }
        moves.add(copy(row)); yield 1;
      }
      case "adventureContent" -> adventureContents.stream()
          .filter(r -> r.matchId.equals(a[1]) && r.seq > (Long) a[2])
          .filter(r -> matches.get(r.matchId).userId == (Long) a[0]
              && "ADVENTURE".equals(matches.get(r.matchId).gameType))
          .sorted(Comparator.comparingLong(r -> r.seq)).limit((Integer) a[3])
          .map(GameServiceFixture::copy).toList();
      case "insertAdventureContent" -> {
        Payload row = (Payload) a[0];
        if (adventureContents.stream().anyMatch(r -> r.matchId.equals(row.matchId) && r.seq == row.seq)) {
          throw new DuplicateKeyException("测试正文唯一键");
        }
        adventureContents.add(copy(row)); yield 1;
      }
      case "requestJob" -> jobs.values().stream().filter(j -> j.userId == (Long) a[0]
          && j.matchId.equals(a[1]) && java.util.Objects.equals(j.kind, a[2])
          && java.util.Objects.equals(j.requestKey, a[3])).findFirst()
          .map(GameServiceFixture::copy).orElse(null);
      case "job", "lockJob" -> copy(jobs.get((String) a[0]));
      case "latestJob" -> jobs.values().stream().filter(j -> j.matchId.equals(a[0]))
          .max(Comparator.comparingLong(j -> j.version)).map(GameServiceFixture::copy).orElse(null);
      case "turnJob" -> jobs.values().stream().filter(j -> j.matchId.equals(a[0])
          && j.version == (Long) a[1] && java.util.Objects.equals(j.seat, a[2])
          && "DECISION".equals(j.kind)).findFirst().map(GameServiceFixture::copy).orElse(null);
      case "activeJobs" -> (int) jobs.values().stream().filter(j -> j.userId == (Long) a[0]
          && MatchStore.isActive(j)).count();
      case "activeTests" -> (int) calls.values().stream().filter(r -> r.userId == (Long) a[0]
          && r.matchId == null && !r.createTime.isBefore((LocalDateTime) a[1])
          && read(r.payload).path("status").asText().equals("PENDING")).count();
      case "insertJob" -> {
        Job row = (Job) a[0];
        if (jobs.values().stream().anyMatch(j -> j.matchId.equals(row.matchId)
            && (j.version == row.version && j.seat != null && j.seat.equals(row.seat)
                || java.util.Objects.equals(j.kind, row.kind) && java.util.Objects.equals(j.requestKey, row.requestKey)))) {
          throw new DuplicateKeyException("测试任务唯一键");
        }
        jobs.put(row.id, copy(row)); yield 1;
      }
      case "updateJob" -> {
        Job row = (Job) a[0]; Job old = jobs.get(row.id);
        if (!MatchStore.isActive(old)) { yield 0; }
        Job next = copy(row); next.updateTime = LocalDateTime.now(clock);
        jobs.put(row.id, next); yield 1;
      }
      case "claimJob" -> {
        Job row = jobs.get((String) a[0]);
        if (row == null || !row.phase.equals("QUEUED") || !row.leaseUntil.isAfter(LocalDateTime.now(clock))) { yield 0; }
        row.phase = "ANALYZING"; yield 1;
      }
      case "expiredJob" -> jobs.values().stream().filter(j -> MatchStore.isActive(j)
          && !j.leaseUntil.isAfter(LocalDateTime.now(clock))).findFirst().map(GameServiceFixture::copy).orElse(null);
      case "ensureUsage" -> {
        Usage row = new Usage(); row.userId = (Long) a[0]; row.usageDate = (LocalDate) a[1];
        usage.putIfAbsent(a[0] + ":" + a[1], row); yield 1;
      }
      case "usage", "lockUsage" -> copy(usage.get(a[0] + ":" + a[1]));
      case "adjustUsage" -> {
        Usage row = usage.get(a[0] + ":" + a[1]);
        if (row == null || row.calls + (Long) a[2] < 0 || row.tokens + (Long) a[3] < 0) { yield 0; }
        row.calls += (Long) a[2]; row.tokens += (Long) a[3]; yield 1;
      }
      case "recentCalls" -> (int) calls.values().stream().filter(r -> r.userId == (Long) a[0]
          && !r.createTime.isBefore((LocalDateTime) a[1])
          && !read(r.payload).path("status").asText().equals("REJECTED")).count();
      case "insertCall" -> insert(calls, (Payload) a[0]);
      case "updateCall" -> {
        Payload row = (Payload) a[0]; Payload old = calls.get(row.id);
        if (old == null || old.userId != row.userId
            || !read(old.payload).path("status").asText().equals("PENDING")) { yield 0; }
        calls.put(row.id, copy(row)); yield 1;
      }
      case "calls" -> copies(calls.values());
      case "quota" -> quota;
      case "updateQuota" -> { quota = (String) a[0]; yield 1; }
      default -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
    };
  }

  private int insert(Map<Long, Payload> rows, Payload row) {
    row.id = ids.incrementAndGet(); rows.put(row.id, copy(row)); return 1;
  }

  private List<Payload> copies(java.util.Collection<Payload> rows) {
    return rows.stream().map(GameServiceFixture::copy).toList();
  }

  @SuppressWarnings("unchecked")
  static <T> T copy(T value) {
    if (value == null) { return null; }
    try {
      T result = (T) value.getClass().getDeclaredConstructor().newInstance();
      for (var field : value.getClass().getFields()) { field.set(result, field.get(value)); }
      return result;
    } catch (Exception error) { throw new AssertionError(error); }
  }

  static class MutableClock extends Clock {
    volatile Instant now = Instant.parse("2026-01-01T00:00:00Z");
    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return now; }
  }

  /** 事务替身仅负责串行与回调，SQL 语义另由映射契约测试验证。 */
  static class MemoryTransactions extends AbstractPlatformTransactionManager {
    final ReentrantLock lock = new ReentrantLock();
    @Override protected Object doGetTransaction() { return new Object(); }
    @Override protected void doBegin(Object value, TransactionDefinition definition) { lock.lock(); }
    @Override protected void doCommit(DefaultTransactionStatus status) {}
    @Override protected void doRollback(DefaultTransactionStatus status) {}
    @Override protected void doCleanupAfterCompletion(Object value) { lock.unlock(); }
  }
}
