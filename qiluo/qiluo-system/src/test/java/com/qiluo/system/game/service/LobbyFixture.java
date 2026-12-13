package com.qiluo.system.game.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.common.game.api.MultiplayerMatchService;
import com.qiluo.common.game.api.MultiplayerMatchService.MatchSetup;
import com.qiluo.system.game.domain.LobbyRows.Bucket;
import com.qiluo.system.game.domain.LobbyRows.Display;
import com.qiluo.system.game.domain.LobbyRows.History;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Opponent;
import com.qiluo.system.game.domain.LobbyRows.Queue;
import com.qiluo.system.game.domain.LobbyRows.Rank;
import com.qiluo.system.game.domain.LobbyRows.Room;
import com.qiluo.system.game.domain.LobbyRows.Session;
import com.qiluo.system.game.lobby.HistoryService;
import com.qiluo.system.game.lobby.LeaderboardServiceImpl;
import com.qiluo.system.game.lobby.LobbyServiceImpl;
import com.qiluo.system.game.lobby.LobbySessionService;
import com.qiluo.system.game.lobby.LobbySettings;
import com.qiluo.system.game.lobby.MatchmakingService;
import com.qiluo.system.game.lobby.RoomService;
import com.qiluo.system.game.lobby.RoomTombstone;
import com.qiluo.system.game.mapper.LobbyMapper;
import com.qiluo.system.service.ISysConfigService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** 大厅测试基座：纯内存表与事务替身，不启动应用、不连接 MySQL/Redis。 */
class LobbyFixture {
  final MutableClock clock = new MutableClock();
  final Map<Long, Display> users = new LinkedHashMap<>();
  final Map<String, Room> rooms = new LinkedHashMap<>();
  final List<Member> members = new ArrayList<>();
  final Map<Long, Queue> queues = new LinkedHashMap<>();
  final List<Rank> stats = new ArrayList<>();
  final List<Bucket> soloStats = new ArrayList<>();
  final List<Bucket> multiStats = new ArrayList<>();
  final List<History> history = new ArrayList<>();
  final List<Session> sessions = new ArrayList<>();
  /** 测试专用：会话对应的真人席位数，用于模拟 SQL 的 JSON_LENGTH(payload,'$.humans')。 */
  final Map<String, Integer> sessionHumans = new HashMap<>();
  final List<Opponent> opponents = new ArrayList<>();
  final List<MatchSetup> setups = new ArrayList<>();
  final Set<Long> live = new HashSet<>();
  final Map<String, Map<String, String>> hashes = new HashMap<>();
  final Map<String, Object> values = new HashMap<>();
  final AtomicLong ids = new AtomicLong();

  final LobbyMapper mapper = mock(LobbyMapper.class, this::invoke);
  final RedisCache cache = mock(RedisCache.class);
  final ISysConfigService configs = mock(ISysConfigService.class);
  final MultiplayerMatchService multiplayer = mock(MultiplayerMatchService.class);
  final TransactionTemplate tx = new TransactionTemplate(new MemoryTransactions());
  final LobbySettings settings = new LobbySettings(configs);
  final RoomTombstone tombstones = new RoomTombstone(cache);
  final RoomService roomsService =
      new RoomService(mapper, multiplayer, settings, tombstones, cache, clock, tx);
  final MatchmakingService matchmaking =
      new MatchmakingService(mapper, roomsService, settings, multiplayer, clock, tx);
  final LobbySessionService sessionService =
      new LobbySessionService(mapper, matchmaking, tombstones, settings, clock);
  final HistoryService historyService = new HistoryService(mapper);
  final LeaderboardServiceImpl leaderboard =
      new LeaderboardServiceImpl(mapper, historyService, sessionService, settings);
  final LobbyServiceImpl lobby = new LobbyServiceImpl(roomsService, matchmaking, sessionService);

  LobbyFixture() {
    when(configs.selectConfigByKey(any())).thenReturn(null);
    when(cache.getCacheMapValue(any(), any())).thenAnswer(call -> {
      Map<String, String> hash = hashes.get(call.getArgument(0));
      return hash == null ? null : hash.get(call.getArgument(1));
    });
    doAnswer(call -> {
      hashes.computeIfAbsent(call.getArgument(0), key -> new HashMap<>())
          .put(call.getArgument(1), String.valueOf((Object) call.getArgument(2)));
      return null;
    }).when(cache).setCacheMapValue(any(), any(), any());
    when(cache.expire(any(), anyLong(), any())).thenReturn(true);
    when(cache.getCacheObject(any())).thenAnswer(call -> values.get(call.getArgument(0)));
    doAnswer(call -> {
      values.put(call.getArgument(0), call.getArgument(1));
      return null;
    }).when(cache).setCacheObject(any(), any());
    doAnswer(call -> {
      values.put(call.getArgument(0), call.getArgument(1));
      return null;
    }).when(cache).setCacheObject(any(), any(), any(), any());
    when(multiplayer.inLiveMultiplayer(anyLong()))
        .thenAnswer(call -> live.contains(((Number) call.getArgument(0)).longValue()));
    when(multiplayer.createMultiplayer(any())).thenAnswer(call -> {
      MatchSetup setup = call.getArgument(0);
      setups.add(setup);
      return "match-" + ids.incrementAndGet();
    });
  }

  Display user(long userId, String name) {
    Display user = new Display();
    user.userId = userId;
    user.name = name;
    user.avatar = "avatar-" + userId;
    users.put(userId, user);
    return user;
  }

  Room room(String id, String code, String gameType, int players, String visibility, long host) {
    Room room = new Room();
    room.id = id;
    room.code = code;
    room.gameType = gameType;
    room.variant = "";
    room.players = players;
    room.visibility = visibility;
    room.status = "WAITING";
    room.hostUserId = host;
    room.aiFill = false;
    room.createTime = LocalDateTime.now(clock);
    room.updateTime = room.createTime;
    rooms.put(id, room);
    return room;
  }

  Member join(String roomId, long userId, int seat, boolean ready) {
    Member member = new Member();
    member.id = ids.incrementAndGet();
    member.roomId = roomId;
    member.userId = userId;
    member.seatNo = seat;
    member.ready = ready;
    member.hidden = false;
    member.joinedAt = LocalDateTime.now(clock).plusSeconds(seat);
    member.lastSeen = LocalDateTime.now(clock);
    members.add(member);
    return member;
  }

  Queue queue(long userId, String gameType, int players, int rating, boolean hidden) {
    Queue queue = new Queue();
    queue.userId = userId;
    queue.gameType = gameType;
    queue.variant = "";
    queue.players = players;
    queue.rating = rating;
    queue.hidden = hidden;
    queue.enqueuedAt = LocalDateTime.now(clock).plusSeconds(ids.incrementAndGet());
    queue.lastSeen = LocalDateTime.now(clock);
    queues.put(userId, queue);
    return queue;
  }

  Rank stats(String gameType, long userId, int rating, int ratedPlayed, int ratedWins,
      int ratedLosses, int ratedDraws, int aiPlayed, int aiWins, int aiLosses, int aiDraws) {
    Rank rank = new Rank();
    rank.gameType = gameType;
    rank.userId = userId;
    rank.rating = rating;
    rank.ratedPlayed = ratedPlayed;
    rank.ratedWins = ratedWins;
    rank.ratedLosses = ratedLosses;
    rank.ratedDraws = ratedDraws;
    rank.aiPlayed = aiPlayed;
    rank.aiWins = aiWins;
    rank.aiLosses = aiLosses;
    rank.aiDraws = aiDraws;
    stats.add(rank);
    return rank;
  }

  History history(String id, String gameType, String arena, String status, String outcome) {
    History row = new History();
    row.id = id;
    row.gameType = gameType;
    row.arena = arena;
    row.status = status;
    row.playerOutcome = "MULTI".equals(arena) ? outcome : null;
    row.soloOutcome = "MULTI".equals(arena) ? null : outcome;
    row.mySeat = "MULTI".equals(arena) ? 1 : null;
    row.soloSeat = "MULTI".equals(arena) ? null : 0;
    row.seatCount = 2;
    row.moveCount = 10;
    row.createTime = LocalDateTime.now(clock).minusMinutes(5);
    row.updateTime = LocalDateTime.now(clock);
    history.add(row);
    return row;
  }

  Session session(String id, String gameType, String arena, long version) {
    Session row = new Session();
    row.id = id;
    row.gameType = gameType;
    row.arena = arena;
    row.status = "PLAYING";
    row.version = version;
    row.updateTime = LocalDateTime.now(clock);
    sessions.add(row);
    return row;
  }

  int roomCount() {
    return rooms.size();
  }

  Member memberOf(long userId) {
    return members.stream().filter(m -> m.userId == userId).findFirst().orElse(null);
  }

  int memberCount(String roomId) {
    return (int) members.stream().filter(m -> m.roomId.equals(roomId)).count();
  }

  private Object invoke(InvocationOnMock call) throws Throwable {
    Object[] a = call.getArguments();
    return switch (call.getMethod().getName()) {
      case "lockUser" -> users.containsKey(((Number) a[0]).longValue())
          ? ((Number) a[0]).longValue() : null;
      case "room", "lockRoom" -> rows(rooms.get((String) a[0]));
      case "roomByCode" -> rooms.values().stream().filter(room -> room.code.equals(a[0]))
          .findFirst().map(this::rows).orElse(null);
      case "rooms" -> rooms(a);
      case "roomsTotal" -> (int) rooms(a).size();
      case "insertRoom" -> insertRoom((Room) a[0]);
      case "touchRoom" -> updateRoom(id(a[0]), room -> room.updateTime = (LocalDateTime) a[1]);
      case "updateAiFill" -> updateRoom(id(a[0]),
          room -> room.aiFill = (Boolean) a[1]);
      case "cancelCountdown" -> updateRoomIf(id(a[0]), "COUNTDOWN", room -> {
        room.status = "WAITING";
        room.autoStartAt = null;
      });
      case "startRoom" -> updateRoom(id(a[0]), room -> {
        room.status = "PLAYING";
        room.matchId = (String) a[1];
        room.autoStartAt = null;
      });
      case "updateHost" -> updateRoom(id(a[0]), room -> room.hostUserId = ((Number) a[1]).longValue());
      case "deleteRoom" -> rooms.remove((String) a[0]) == null ? 0 : 1;
      case "staleRooms" -> staleRooms(a);
      case "members" -> memberRows((String) a[0]);
      case "member" -> memberRow(((Number) a[0]).longValue());
      case "memberOfRoom" -> memberRows((String) a[0]).stream()
          .filter(m -> m.userId == ((Number) a[1]).longValue()).findFirst().orElse(null);
      case "insertMember" -> insertMember((Member) a[0]);
      case "touchMember" -> touchMember(a);
      case "updateMemberReady" -> memberUpdate(a, m -> m.ready = (Boolean) a[2]);
      case "resetReady" -> {
        long host = ((Number) a[1]).longValue();
        for (Member member : members) {
          if (member.roomId.equals(a[0]) && member.userId != host) {
            member.ready = false;
          }
        }
        yield 1;
      }
      case "deleteMember" -> removeMember((String) a[0], ((Number) a[1]).longValue());
      case "deleteMembersByRoom" -> {
        int before = members.size();
        members.removeIf(m -> m.roomId.equals(a[0]));
        yield before - members.size();
      }
      case "deleteMembersNotIn" -> deleteMembersNotIn(a);
      case "queue" -> copy(queues.get(((Number) a[0]).longValue()));
      case "queuePool" -> queuePool(a);
      case "queuePoolSize" -> (int) queues.values().stream()
          .filter(q -> q.gameType.equals(a[0]) && q.variant.equals(a[1])
              && q.players == ((Number) a[2]).intValue()).count();
      case "ratingOf" -> stats.stream()
          .filter(s -> s.gameType.equals(a[0]) && s.userId == ((Number) a[1]).longValue())
          .map(s -> s.rating).findFirst().orElse(null);
      case "insertQueue" -> insertQueue((Queue) a[0]);
      case "touchQueue" -> {
        Queue queue = queues.get(((Number) a[0]).longValue());
        if (queue == null) {
          yield 0;
        }
        queue.hidden = (Boolean) a[1];
        queue.lastSeen = LocalDateTime.now(clock);
        yield 1;
      }
      case "dequeue" -> queues.remove(((Number) a[0]).longValue()) == null ? 0 : 1;
      case "claim" -> claim(a);
      case "deleteStaleQueues" -> deleteStaleQueues(a);
      case "leaderboard" -> leaderboard(a);
      case "leaderboardTotal" -> leaderboardTotal(a);
      case "userStats" -> copy(stats.stream()
          .filter(s -> s.gameType.equals(a[0]) && s.userId == ((Number) a[1]).longValue())
          .findFirst().map(this::named).orElse(null));
      case "ratedRank" -> ratedRank(a);
      case "aiRank" -> aiRank(a);
      case "displayUser" -> copy(users.get(((Number) a[0]).longValue()));
      case "historyOpponents" -> opponents.stream()
          .filter(o -> ((List<String>) a[1]).contains(o.matchId)).map(LobbyFixture::copy).toList();
      case "history" -> history(a);
      case "historyTotal" -> (int) history(a).size();
      case "soloStats" -> soloStats.stream().map(LobbyFixture::copy).toList();
      case "multiStats" -> multiStats.stream().map(LobbyFixture::copy).toList();
      case "sessions" -> sessions(a);
      default -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
    };
  }

  private List<Room> rooms(Object[] a) {
    LocalDateTime freshSince = (LocalDateTime) a[1];
    String filter = (String) a[0];
    List<Room> rows = rooms.values().stream()
        .filter(room -> "PUBLIC".equals(room.visibility))
        .filter(room -> List.of("WAITING", "COUNTDOWN").contains(room.status))
        .filter(room -> filter == null || room.gameType.equals(filter))
        .filter(room -> members.stream().anyMatch(m -> m.roomId.equals(room.id)
            && m.lastSeen != null && !m.lastSeen.isBefore(freshSince)))
        .sorted(Comparator.comparing((Room room) -> room.createTime).thenComparing(room -> room.id))
        .map(this::rows).toList();
    if (a.length == 4) {
      long offset = ((Number) a[2]).longValue();
      int limit = ((Number) a[3]).intValue();
      int from = (int) Math.min(offset, rows.size());
      int to = Math.min(from + limit, rows.size());
      return rows.subList(from, to);
    }
    return rows;
  }

  private int insertRoom(Room row) {
    if (rooms.values().stream().anyMatch(room -> room.code.equals(row.code))) {
      throw new DuplicateKeyException("uk_room_code");
    }
    rooms.put(row.id, copy(row));
    return 1;
  }

  private int updateRoom(String id, java.util.function.Consumer<Room> change) {
    Room room = rooms.get(id);
    if (room == null) {
      return 0;
    }
    change.accept(room);
    return 1;
  }

  private int updateRoomIf(String id, String status, java.util.function.Consumer<Room> change) {
    Room room = rooms.get(id);
    if (room == null || !status.equals(room.status)) {
      return 0;
    }
    change.accept(room);
    return 1;
  }

  private List<String> staleRooms(Object[] a) {
    LocalDateTime freshSince = (LocalDateTime) a[0];
    int limit = ((Number) a[1]).intValue();
    return rooms.values().stream()
        .filter(room -> List.of("WAITING", "COUNTDOWN").contains(room.status))
        .filter(room -> {
          List<Member> roomMembers = members.stream()
              .filter(m -> m.roomId.equals(room.id)).toList();
          return roomMembers.isEmpty() || roomMembers.stream()
              .anyMatch(m -> m.lastSeen != null && m.lastSeen.isBefore(freshSince));
        })
        .map(room -> room.id).limit(limit).toList();
  }

  private List<Member> memberRows(String roomId) {
    return members.stream().filter(m -> m.roomId.equals(roomId))
        .sorted(Comparator.comparingInt(m -> m.seatNo)).map(this::named).toList();
  }

  private Member memberRow(long userId) {
    return members.stream().filter(m -> m.userId == userId).findFirst()
        .map(this::named).orElse(null);
  }

  private int insertMember(Member row) {
    if (members.stream().anyMatch(m -> m.userId == row.userId)) {
      throw new DuplicateKeyException("uk_room_member_user");
    }
    if (members.stream().anyMatch(m -> m.roomId.equals(row.roomId) && m.seatNo == row.seatNo)) {
      throw new DuplicateKeyException("uk_room_member_seat");
    }
    Member copy = copy(row);
    copy.id = ids.incrementAndGet();
    members.add(copy);
    return 1;
  }

  private int touchMember(Object[] a) {
    Member member = members.stream()
        .filter(m -> m.roomId.equals(a[0]) && m.userId == ((Number) a[1]).longValue())
        .findFirst().orElse(null);
    if (member == null) {
      return 0;
    }
    member.hidden = (Boolean) a[2];
    member.lastSeen = LocalDateTime.now(clock);
    return 1;
  }

  private int memberUpdate(Object[] a, java.util.function.Consumer<Member> change) {
    Member member = members.stream()
        .filter(m -> m.roomId.equals(a[0]) && m.userId == ((Number) a[1]).longValue())
        .findFirst().orElse(null);
    if (member == null) {
      return 0;
    }
    change.accept(member);
    return 1;
  }

  private int removeMember(String roomId, long userId) {
    return members.removeIf(m -> m.roomId.equals(roomId) && m.userId == userId) ? 1 : 0;
  }

  private int deleteMembersNotIn(Object[] a) {
    List<Long> keep = (List<Long>) a[1];
    return members.removeIf(m -> m.roomId.equals(a[0]) && !keep.contains(m.userId)) ? 1 : 0;
  }

  private List<Queue> queuePool(Object[] a) {
    LocalDateTime freshSince = (LocalDateTime) a[3];
    return queues.values().stream()
        .filter(q -> q.gameType.equals(a[0]) && q.variant.equals(a[1])
            && q.players == ((Number) a[2]).intValue())
        .filter(q -> q.lastSeen != null && !q.lastSeen.isBefore(freshSince))
        .sorted(Comparator.comparing((Queue q) -> q.enqueuedAt).thenComparingLong(q -> q.userId))
        .map(LobbyFixture::copy).toList();
  }

  private int insertQueue(Queue row) {
    if (queues.containsKey(row.userId)) {
      throw new DuplicateKeyException("PRIMARY");
    }
    queues.put(row.userId, copy(row));
    return 1;
  }

  private int claim(Object[] a) {
    List<Long> ids = (List<Long>) a[0];
    LocalDateTime freshSince = (LocalDateTime) a[1];
    int removed = 0;
    for (Long id : ids) {
      Queue queue = queues.get(id);
      if (queue != null && !queue.hidden && !queue.lastSeen.isBefore(freshSince)) {
        queues.remove(id);
        removed++;
      }
    }
    return removed;
  }

  private int deleteStaleQueues(Object[] a) {
    LocalDateTime freshSince = (LocalDateTime) a[0];
    int limit = ((Number) a[1]).intValue();
    List<Long> stale = queues.values().stream()
        .filter(q -> q.lastSeen.isBefore(freshSince)).map(q -> q.userId).limit(limit).toList();
    stale.forEach(queues::remove);
    return stale.size();
  }

  private List<Rank> leaderboard(Object[] a) {
    String gameType = (String) a[0];
    String board = (String) a[1];
    int minRated = ((Number) a[2]).intValue();
    long offset = ((Number) a[3]).longValue();
    int limit = ((Number) a[4]).intValue();
    List<Rank> rows = ranked(gameType, board, minRated);
    int from = (int) Math.min(offset, rows.size());
    int to = Math.min(from + limit, rows.size());
    return rows.subList(from, to).stream().map(this::named).toList();
  }

  private int leaderboardTotal(Object[] a) {
    return ranked((String) a[0], (String) a[1], ((Number) a[2]).intValue()).size();
  }

  private List<Rank> ranked(String gameType, String board, int minRated) {
    List<Rank> rows = new ArrayList<>(stats.stream()
        .filter(s -> s.gameType.equals(gameType))
        .filter(s -> users.containsKey(s.userId))
        .filter(s -> "AI".equals(board) ? s.aiPlayed > 0 : s.ratedPlayed >= minRated)
        .toList());
    if ("AI".equals(board)) {
      rows.sort(Comparator.comparingInt((Rank s) -> s.aiWins).reversed()
          .thenComparing(Comparator.comparingDouble((Rank s) -> rate(s.aiWins, s.aiPlayed)).reversed())
          .thenComparingInt(s -> s.aiPlayed).thenComparingLong(s -> s.userId));
    } else {
      rows.sort(Comparator.comparingInt((Rank s) -> s.rating).reversed()
          .thenComparing(Comparator.comparingInt((Rank s) -> s.ratedWins).reversed())
          .thenComparingInt(s -> s.ratedPlayed).thenComparingLong(s -> s.userId));
    }
    return rows;
  }

  private int ratedRank(Object[] a) {
    String gameType = (String) a[0];
    long userId = ((Number) a[1]).longValue();
    int rating = ((Number) a[2]).intValue();
    int wins = ((Number) a[3]).intValue();
    int played = ((Number) a[4]).intValue();
    int minRated = ((Number) a[5]).intValue();
    int better = 0;
    for (Rank row : stats) {
      if (!row.gameType.equals(gameType) || row.userId == userId
          || !users.containsKey(row.userId) || row.ratedPlayed < minRated) {
        continue;
      }
      if (row.rating > rating
          || (row.rating == rating && row.ratedWins > wins)
          || (row.rating == rating && row.ratedWins == wins && row.ratedPlayed < played)
          || (row.rating == rating && row.ratedWins == wins && row.ratedPlayed == played
              && row.userId < userId)) {
        better++;
      }
    }
    return better + 1;
  }

  private int aiRank(Object[] a) {
    String gameType = (String) a[0];
    long userId = ((Number) a[1]).longValue();
    int aiWins = ((Number) a[2]).intValue();
    int aiPlayed = ((Number) a[3]).intValue();
    int better = 0;
    for (Rank row : stats) {
      if (!row.gameType.equals(gameType) || row.userId == userId
          || !users.containsKey(row.userId) || row.aiPlayed <= 0) {
        continue;
      }
      long left = (long) row.aiWins * aiPlayed;
      long right = (long) aiWins * row.aiPlayed;
      if (row.aiWins > aiWins
          || (row.aiWins == aiWins && left > right)
          || (row.aiWins == aiWins && left == right && row.aiPlayed < aiPlayed)
          || (row.aiWins == aiWins && left == right && row.aiPlayed == aiPlayed
              && row.userId < userId)) {
        better++;
      }
    }
    return better + 1;
  }

  /** 模拟 sessions SQL 的 arena 阈值过滤：MULTI 且真人数 >1 用多人阈值，其余用单人阈值。 */
  private List<Session> sessions(Object[] a) {
    LocalDateTime soloFreshSince = (LocalDateTime) a[1];
    LocalDateTime multiFreshSince = (LocalDateTime) a[2];
    return sessions.stream()
        .filter(row -> !row.updateTime.isBefore(threshold(row, soloFreshSince, multiFreshSince)))
        .map(LobbyFixture::copy).toList();
  }

  private LocalDateTime threshold(Session row, LocalDateTime soloFreshSince,
      LocalDateTime multiFreshSince) {
    boolean multi = "MULTI".equals(row.arena);
    int humans = sessionHumans.getOrDefault(row.id, multi ? 2 : 1);
    return multi && humans > 1 ? multiFreshSince : soloFreshSince;
  }

  private List<History> history(Object[] a) {    String gameType = (String) a[1];
    String status = (String) a[2];
    String outcome = (String) a[3];
    String arena = (String) a[4];
    String keyword = (String) a[5];
    List<History> rows = this.history.stream()
        .filter(row -> gameType == null || row.gameType.equals(gameType))
        .filter(row -> status == null || row.status.equals(status))
        .filter(row -> arena == null || arena.equals(row.arena))
        .filter(row -> outcome == null || outcome.equals(
            row.playerOutcome != null ? row.playerOutcome : row.soloOutcome))
        .filter(row -> keyword == null || row.id.contains(keyword)
            || (row.title != null && row.title.contains(keyword))
            || opponents.stream().anyMatch(o -> o.matchId.equals(row.id)
                && o.name.contains(keyword)))
        .sorted(Comparator.comparing((History row) -> row.updateTime).reversed()
            .thenComparing(row -> row.id, Comparator.reverseOrder()))
        .toList();
    if (a.length == 8) {
      long offset = ((Number) a[6]).longValue();
      int limit = ((Number) a[7]).intValue();
      int from = (int) Math.min(offset, rows.size());
      int to = Math.min(from + limit, rows.size());
      return rows.subList(from, to).stream().map(LobbyFixture::copy).toList();
    }
    return rows.stream().map(LobbyFixture::copy).toList();
  }

  private static double rate(int wins, int played) {
    return played == 0 ? 0 : (double) wins / played;
  }

  private Room rows(Room room) {
    if (room == null) {
      return null;
    }
    Room copy = copy(room);
    copy.joined = (int) members.stream().filter(m -> m.roomId.equals(room.id)).count();
    Display host = users.get(room.hostUserId);
    copy.hostName = host == null ? null : host.name;
    copy.hostAvatar = host == null ? null : host.avatar;
    return copy;
  }

  private Member named(Member member) {
    if (member == null) {
      return null;
    }
    Member copy = copy(member);
    Display user = users.get(member.userId);
    copy.name = user == null ? null : user.name;
    copy.avatar = user == null ? null : user.avatar;
    return copy;
  }

  private Rank named(Rank rank) {
    if (rank == null) {
      return null;
    }
    Rank copy = copy(rank);
    Display user = users.get(rank.userId);
    copy.name = user == null ? null : user.name;
    copy.avatar = user == null ? null : user.avatar;
    return copy;
  }

  private String id(Object value) {
    return (String) value;
  }

  @SuppressWarnings("unchecked")
  static <T> T copy(T value) {
    if (value == null) {
      return null;
    }
    try {
      T result = (T) value.getClass().getDeclaredConstructor().newInstance();
      for (var field : value.getClass().getFields()) {
        field.set(result, field.get(value));
      }
      return result;
    } catch (Exception error) {
      throw new AssertionError(error);
    }
  }

  static class MutableClock extends Clock {
    volatile Instant now = Instant.parse("2026-01-01T00:00:00Z");

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }

    void advance(long seconds) {
      now = now.plusSeconds(seconds);
    }
  }

  /** 事务替身只负责串行与回调，SQL 语义另由映射契约测试验证。 */
  static class MemoryTransactions extends AbstractPlatformTransactionManager {
    @Override
    protected Object doGetTransaction() {
      return new Object();
    }

    @Override
    protected void doBegin(Object value, TransactionDefinition definition) {}

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
      // 测试替身没有真实连接，提交时显式触发事务后回调（离场原因回显依赖它）。
      if (org.springframework.transaction.support.TransactionSynchronizationManager
          .isSynchronizationActive()) {
        org.springframework.transaction.support.TransactionSynchronizationManager
            .getSynchronizations()
            .forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
      }
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {}

    @Override
    protected void doCleanupAfterCompletion(Object value) {}
  }
}
