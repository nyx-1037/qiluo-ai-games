package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.common.game.GameContracts.*;
import com.qiluo.common.game.api.MultiplayerMatchService.MatchSetup;
import com.qiluo.common.game.spi.ModelGateway;
import com.qiluo.common.game.spi.ModelSecurity;
import com.qiluo.system.game.domain.GameRows.*;
import com.qiluo.system.game.lobby.MatchBanCheck;
import com.qiluo.system.game.lobby.MatchExpiryService;
import com.qiluo.system.game.lobby.MatchRules;
import com.qiluo.system.game.lobby.MatchSessionService;
import com.qiluo.system.game.lobby.MatchSettlement;
import com.qiluo.system.game.lobby.MultiplayerMatchServiceImpl;
import com.qiluo.system.game.mapper.GameMapper;
import com.qiluo.system.game.mapper.MatchPlayerMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
  /** 参与者：键 matchId:userId。 */
  final Map<String, Player> participants = new LinkedHashMap<>();
  /** 统计：键 gameType:userId。 */
  final Map<String, Stats> stats = new LinkedHashMap<>();
  final List<RatingLog> ratingLogs = new ArrayList<>();
  /** 同对手日计数：键 gameType:day:low:high → 局数。 */
  final Map<String, Integer> pairDaily = new LinkedHashMap<>();
  /** 房间：matchId -> roomId（只用于验证终局删房与顺序）。 */
  final Map<String, String> roomsByMatch = new HashMap<>();
  final Set<String> roomMemberRooms = new HashSet<>();
  final Map<String, String> config = new HashMap<>();
  final AtomicLong ids = new AtomicLong();
  String quota = "{\"dailyCalls\":1000,\"dailyTokens\":1000000,\"rpm\":30,\"concurrency\":1}";
  final GameMapper mapper = mock(GameMapper.class, this::invoke);
  final MatchPlayerMapper playerMapper = mock(MatchPlayerMapper.class, this::invokePlayer);
  final ModelSecurity security = mock(ModelSecurity.class);
  final ModelGateway gateway = mock(ModelGateway.class);
  final RedisCache cache = mock(RedisCache.class);
  final TransactionTemplate tx = new TransactionTemplate(new MemoryTransactions());
  final List<Runnable> queued = java.util.Collections.synchronizedList(new ArrayList<>());
  Executor executor = queued::add;
  final MatchRules rules = MatchRules.of(config::get);
  final MatchSessionService sessionService = MatchSessionService.inMemory(clock);
  final MatchBanCheck.MemoryBan bans = new MatchBanCheck.MemoryBan();
  final MatchBanCheck banCheck = MatchBanCheck.inMemory(bans);
  MatchStore store;
  final AiBillingService billing = new AiBillingService(mapper, tx, gateway, clock);
  GameModelServiceImpl modelService;
  AiJobService jobService;
  GameServiceImpl service;
  final AdventureStore adventureStore = new AdventureStore(mapper, clock);
  AdventureJobService adventureJobs;
  AdventureServiceImpl adventures;
  MultiplayerMatchServiceImpl multiplayerService;
  MatchSettlement settlement;
  MatchExpiryService expiry;

  GameServiceFixture() {
    when(security.configured(anyString())).thenReturn(true);
    rebuild();
  }

  void rebuild() {
    store = new MatchStore(mapper, playerMapper, sessionService, rules, clock);
    modelService = new GameModelServiceImpl(mapper, security, billing, tx, executor, cache, clock);
    adventureJobs = new AdventureJobService(mapper, adventureStore, billing, tx, executor, clock);
    adventures = new AdventureServiceImpl(mapper, adventureStore, adventureJobs, modelService,
        billing, tx, clock);
    multiplayerService = new MultiplayerMatchServiceImpl(mapper, playerMapper, store, clock);
    settlement = new MatchSettlement(playerMapper, store, multiplayerService, rules, sessionService);
    jobService = new AiJobService(mapper, store, billing, modelService,
        new AiDecisionService(-1), settlement, tx, executor, clock, adventureJobs);
    expiry = new MatchExpiryService(mapper, settlement, sessionService, rules, banCheck, tx, clock);
    service = new GameServiceImpl(mapper, store, modelService, jobService, billing, settlement,
        expiry, sessionService, rules, playerMapper, banCheck, tx, clock);
  }

  Agent agent() { return new Agent(null, "测试智能体", "robot", "稳健", "", 2, null, null); }

  CreateMatch create(GameType type, FirstPlayer first) {
    // 狼人杀必须补齐 6 人局所需的 5 位 AI，其余游戏沿用目录最小席位。
    int count = type == GameType.DOUDIZHU ? 2 : type == GameType.WEREWOLF ? 5 : 1;
    return new CreateMatch("create_" + ids.incrementAndGet(), type,
        java.util.Collections.nCopies(count, agent()), Mode.HYBRID, first, "", false, null);
  }

  /** 创建一场多人对局；users[0] 为房主，seat 按传入顺序分配，空位由 AI 补齐。 */
  String multi(GameType type, int seats, long... users) {
    List<MatchSetup.Human> humans = new ArrayList<>();
    for (int seat = 0; seat < users.length; seat++) {
      humans.add(new MatchSetup.Human(seat, users[seat], "玩家" + users[seat], "avatar" + seat));
    }
    String roomId = "room-" + ids.incrementAndGet();
    return tx.execute(status -> multiplayerService.createMultiplayer(new MatchSetup(users[0],
        roomId, MatchSetup.Source.ROOM, type.name(), "", seats, humans,
        "start-" + ids.incrementAndGet())));
  }

  /** 预置房间行，供终局删房断言使用。 */
  void room(String matchId) {
    String roomId = "room-" + matchId;
    roomsByMatch.put(matchId, roomId);
    roomMemberRooms.add(roomId);
  }

  void preference(String key, String value) {
    config.put(key, value);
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
      case "matchById", "lockMatchById" -> copy(matches.get((String) a[0]));
      case "matches" -> matches.values().stream().filter(r -> r.userId == (Long) a[0]).map(GameServiceFixture::copy).toList();
      case "created" -> matches.values().stream().filter(r -> r.userId == (Long) a[0]
          && r.commandId.equals(a[1])).findFirst().map(GameServiceFixture::copy).orElse(null);
      case "expiredMatches" -> {
        LocalDateTime soloCutoff = (LocalDateTime) a[0];
        LocalDateTime multiCutoff = (LocalDateTime) a[1];
        int limit = (Integer) a[2];
        yield matches.values().stream().filter(r -> "PLAYING".equals(r.status))
            .filter(r -> {
              ObjectNode payload = read(r.payload);
              String arena = payload.path("arena").asText("");
              if ("SOLO".equals(arena)) {
                return soloCutoff != null && r.updateTime.isBefore(soloCutoff);
              }
              if (!"MULTI".equals(arena)) {
                return false;
              }
              // 1 真人 + AI 补位的练习房与单人局同口径。
              if (payload.path("humans").size() < 2) {
                return soloCutoff != null && r.updateTime.isBefore(soloCutoff);
              }
              return r.updateTime.isBefore(multiCutoff);
            })
            .sorted(Comparator.comparing(r -> r.updateTime)).limit(limit)
            .map(GameServiceFixture::copy).toList();
      }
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
      case "touchMatch" -> {
        Match row = (Match) a[0]; Match old = matches.get(row.id);
        if (old == null || old.userId != row.userId || old.version != row.version
            || !old.status.equals("PLAYING")) { yield 0; }
        matches.put(row.id, copy(row)); yield 1;
      }
      case "touchFinishedMatch" -> {
        Match row = (Match) a[0]; Match old = matches.get(row.id);
        if (old == null || old.version != row.version || "PLAYING".equals(old.status)) { yield 0; }
        matches.put(row.id, copy(row)); yield 1;
      }
      case "moves" -> moves.stream().filter(r -> r.matchId.equals(a[0])).map(GameServiceFixture::copy).toList();
      case "command" -> moves.stream().filter(r -> r.matchId.equals(a[0]) && r.commandId.equals(a[1]))
          .findFirst().map(GameServiceFixture::copy).orElse(null);
      case "insertMove" -> {
        Payload row = (Payload) a[0];
        if (moves.stream().anyMatch(r -> r.matchId.equals(row.matchId)
            && (r.seq == row.seq || r.commandId.equals(row.commandId)))) {
          throw new DuplicateKeyException("测试事件唯一键 seq=" + row.seq + " cmd=" + row.commandId);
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
      case "cleanupAdventureContent" -> {
        LocalDateTime cutoff = local((java.util.Date) a[0]);
        int before = adventureContents.size();
        adventureContents.removeIf(r -> oldTerminal(r.matchId, cutoff));
        yield before - adventureContents.size();
      }
      case "cleanupMoves" -> {
        LocalDateTime cutoff = local((java.util.Date) a[0]);
        int before = moves.size();
        moves.removeIf(r -> oldTerminal(r.matchId, cutoff));
        yield before - moves.size();
      }
      case "cleanupJobs" -> {
        LocalDateTime cutoff = local((java.util.Date) a[0]);
        int before = jobs.size();
        jobs.values().removeIf(j -> !MatchStore.isActive(j) && oldTerminal(j.matchId, cutoff));
        yield before - jobs.size();
      }
      case "cleanupMatches" -> {
        LocalDateTime cutoff = local((java.util.Date) a[0]);
        int before = matches.size();
        matches.values().removeIf(r -> "FINISHED".equals(r.status) || "ABANDONED".equals(r.status)
            ? r.updateTime.isBefore(cutoff) && jobs.values().stream().noneMatch(j ->
                j.matchId.equals(r.id) && MatchStore.isActive(j)) : false);
        yield before - matches.size();
      }
      case "cleanupCalls" -> 0;
      default -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
    };
  }

  private Object invokePlayer(InvocationOnMock call) throws Throwable {
    Object[] a = call.getArguments();
    return switch (call.getMethod().getName()) {
      case "player" -> copy(participants.get(a[0] + ":" + a[1]));
      case "playersOf" -> participants.values().stream().filter(p -> p.matchId.equals(a[0]))
          .sorted(Comparator.comparingInt(p -> p.seat)).map(GameServiceFixture::copy).toList();
      case "insertPlayer" -> {
        Player row = (Player) a[0];
        String key = row.matchId + ":" + row.userId;
        if (participants.containsKey(key)) {
          throw new DuplicateKeyException("测试参与者唯一键");
        }
        row.id = ids.incrementAndGet();
        participants.put(key, copy(row));
        yield 1;
      }
      case "updatePlayerOutcome" -> {
        Player row = (Player) a[0];
        Player old = participants.get(row.matchId + ":" + row.userId);
        if (old == null) { yield 0; }
        old.outcome = row.outcome; old.endReason = row.endReason; old.rated = row.rated;
        old.ratingDelta = row.ratingDelta; old.leftEarly = row.leftEarly;
        yield 1;
      }
      case "markLeftEarly" -> {
        Player old = participants.get(a[0] + ":" + a[1]);
        if (old == null) { yield 0; }
        old.leftEarly = true; yield 1;
      }
      case "liveCount" -> (int) participants.values().stream().filter(p -> p.userId == (Long) a[0]
          && matches.get(p.matchId) != null && "PLAYING".equals(matches.get(p.matchId).status)).count();
      case "stats" -> copy(stats.get(a[0] + ":" + a[1]));
      case "ensureStats" -> {
        String key = a[0] + ":" + a[1];
        if (!stats.containsKey(key)) {
          Stats row = new Stats();
          row.gameType = (String) a[0];
          row.userId = (Long) a[1];
          row.rating = 1200;
          row.peakRating = 1200;
          row.updateTime = LocalDateTime.now(clock);
          stats.put(key, row);
        }
        yield 1;
      }
      case "lockStats" -> copy(stats.get(a[0] + ":" + a[1]));
      case "upsertStats" -> {
        Stats row = (Stats) a[0];
        row.updateTime = LocalDateTime.now(clock);
        stats.put(row.gameType + ":" + row.userId, copy(row));
        yield 1;
      }
      case "log" -> ratingLogs.stream().filter(r -> r.matchId.equals(a[0]) && r.userId == (Long) a[1])
          .findFirst().map(GameServiceFixture::copy).orElse(null);
      case "insertRatingLog" -> {
        RatingLog row = (RatingLog) a[0];
        if (ratingLogs.stream().anyMatch(r -> r.matchId.equals(row.matchId) && r.userId == row.userId)) {
          throw new DuplicateKeyException("测试流水唯一键");
        }
        row.id = ids.incrementAndGet();
        row.createTime = LocalDateTime.now(clock);
        ratingLogs.add(copy(row));
        yield 1;
      }
      case "pairCount" -> {
        yield pairDaily.getOrDefault(pairKey((String) a[0], LocalDate.now(clock),
            (Long) a[1], (Long) a[2]), 0);
      }
      case "bumpPair" -> {
        pairDaily.merge(pairKey((String) a[0], LocalDate.now(clock), (Long) a[1], (Long) a[2]),
            1, Integer::sum);
        yield 1;
      }
      case "deleteRoomMembersByMatch" -> {
        String roomId = roomsByMatch.get((String) a[0]);
        yield roomId != null && roomMemberRooms.remove(roomId) ? 1 : 0;
      }
      case "deleteRoomByMatch" -> {
        String roomId = roomsByMatch.remove((String) a[0]);
        yield roomId == null ? 0 : 1;
      }
      case "cleanupMatchPlayers" -> {
        LocalDateTime cutoff = local((java.util.Date) a[0]);
        int before = participants.size();
        participants.values().removeIf(p -> oldTerminal(p.matchId, cutoff));
        yield before - participants.size();
      }
      default -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
    };
  }

  private static LocalDateTime local(java.util.Date date) {
    return LocalDateTime.ofInstant(date.toInstant(), ZoneOffset.UTC);
  }

  private boolean oldTerminal(String matchId, LocalDateTime cutoff) {
    Match row = matches.get(matchId);
    return row != null && ("FINISHED".equals(row.status) || "ABANDONED".equals(row.status))
        && row.updateTime.isBefore(cutoff)
        && jobs.values().stream().noneMatch(j -> j.matchId.equals(matchId) && MatchStore.isActive(j));
  }

  private static String pairKey(String gameType, LocalDate day, long low, long high) {
    return gameType + ":" + day + ":" + low + ":" + high;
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
