package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.common.game.LobbyContracts.ROOM_CODE_PATTERN;
import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.AiFill;
import com.qiluo.common.game.LobbyContracts.CreateRoom;
import com.qiluo.common.game.LobbyContracts.JoinRoom;
import com.qiluo.common.game.LobbyContracts.Ready;
import com.qiluo.common.game.api.MultiplayerMatchService;
import com.qiluo.common.game.api.MultiplayerMatchService.MatchSetup;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Queue;
import com.qiluo.system.game.domain.LobbyRows.Room;
import com.qiluo.system.game.mapper.LobbyMapper;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 房间生命周期：建房、凭房间号加入、准备、AI 补位、离开、开局与自动开局倒计时。
 *
 * <p>数据库是真相源，成员在场由 {@code last_seen} 与阈值比较；轮询即心跳，{@code hidden=1}
 * 仍刷新在场，只影响自动开局的取消判定。Redis 只写离场原因回显。所有写操作在短事务内先锁用户
 * 行（建房/加入/开局）再锁房间行；被移出与开局排除的玩家在事务提交后收到原因回显。
 */
@Service
public class RoomService {
  private static final Logger log = LoggerFactory.getLogger(RoomService.class);
  /** 匹配房自动开局倒计时：代码常量，不随环境调整（v3.1 数值终稿）。 */
  public static final int AUTO_START_SECONDS = 10;
  /** 同一用户 1 分钟内加入失败超过该次数即拒绝，降低房间号枚举与存在性探测（SEC-01）。 */
  private static final int JOIN_ATTEMPT_LIMIT = 10;
  private static final int JOIN_ATTEMPT_TTL_SECONDS = 60;
  private static final String JOIN_ATTEMPT_KEY = "game:room:join-fail:";

  private final LobbyMapper mapper;
  private final MultiplayerMatchService multiplayer;
  private final LobbySettings settings;
  private final RoomTombstone tombstones;
  private final RedisCache cache;
  private final Clock clock;
  private final TransactionTemplate tx;
  private final SecureRandom random = new SecureRandom();

  public RoomService(LobbyMapper mapper, MultiplayerMatchService multiplayer, LobbySettings settings,
      RoomTombstone tombstones, RedisCache cache, Clock clock, TransactionTemplate tx) {
    this.mapper = mapper;
    this.multiplayer = multiplayer;
    this.settings = settings;
    this.tombstones = tombstones;
    this.cache = cache;
    this.clock = clock;
    this.tx = tx;
  }

  /** 公开房间列表；只列公开、未开局且至少有一名在场成员的房间，创建时间升序。 */
  public ObjectNode rooms(long userId, String gameType, int page, int pageSize) {
    LobbySettings.page(page, pageSize);
    String filter = null;
    if (gameType != null && !gameType.isBlank()) {
      filter = openType(gameType);
    }
    LocalDateTime now = LocalDateTime.now(clock);
    LocalDateTime freshSince = now.minusSeconds(settings.roomOfflineSeconds());
    int total = mapper.roomsTotal(filter, freshSince);
    ObjectNode result = object().put("total", total).put("page", page).put("pageSize", pageSize);
    ArrayNode rows = result.putArray("rows");
    for (Room room : mapper.rooms(filter, freshSince, (long) (page - 1) * pageSize, pageSize)) {
      rows.add(RoomPresenter.roomSummary(room));
    }
    return result;
  }

  /** 创建房间：房主席位固定 1 号，房间号撞唯一键时重试，重复上下文直接 409。 */
  public ObjectNode create(long userId, CreateRoom input) {
    MultiplayerGames.Selection selection = selection(input.gameType().name(), input.players(),
        input.variant());
    return tx.execute(status -> {
      require(mapper.lockUser(userId) != null, 403, "用户不可用");
      requireContextFree(userId);
      LocalDateTime now = LocalDateTime.now(clock);
      Room room = new Room();
      room.id = UUID.randomUUID().toString();
      room.gameType = input.gameType().name();
      room.variant = selection.variant();
      room.players = selection.players();
      room.visibility = input.visibility().name();
      room.status = "WAITING";
      room.hostUserId = userId;
      room.aiFill = input.aiFill();
      room.createTime = now;
      room.updateTime = now;
      insertRoom(room);
      try {
        mapper.insertMember(member(room.id, userId, 1, true, now));
      } catch (DuplicateKeyException conflict) {
        // 同一用户并发建房/被匹配：唯一键兜底“一人一房”，返回当前房间而不是 500。
        throw occupied(userId);
      }
      return view(room, mapper.members(room.id), userId, now);
    });
  }

  /** 凭 6 位房间号加入；重复加入同一房间幂等返回，已在别处一律 409。 */
  public ObjectNode join(long userId, JoinRoom input) {
    String code = input.code();
    require(code != null && code.matches(ROOM_CODE_PATTERN), 400, "房间号是 6 位数字");
    requireJoinAttemptAllowed(userId);
    try {
      return tx.execute(status -> {
        require(mapper.lockUser(userId) != null, 403, "用户不可用");
        LocalDateTime now = LocalDateTime.now(clock);
        Member existing = mapper.member(userId);
        if (existing != null) {
          Room current = mapper.room(existing.roomId);
          if (current != null && current.code.equals(code)) {
            mapper.touchMember(current.id, userId, false);
            return view(current, mapper.members(current.id), userId, now);
          }
          throw new GameException(409, "你已在房间 " + (current == null ? "" : current.code) + " 中");
        }
        require(mapper.queue(userId) == null, 409, "你正在匹配中");
        require(!multiplayer.inLiveMultiplayer(userId), 409, "你有一场联机对局正在进行");
        Room target = mapper.roomByCode(code);
        require(target != null, 404, "房间不存在");
        Room room = mapper.lockRoom(target.id);
        require(room != null, 404, "房间不存在");
        return joinLocked(userId, room, now);
      });
    } catch (GameException failed) {
      // 只累计“房间不存在/已满/已开局/已在别处”等加入失败，逐原因文案原样返回。
      recordJoinFailure(userId);
      throw failed;
    }
  }

  /**
   * 锁内加入房间核心：调用方已按全局锁序（{@code sys_user} → {@code game_room}）锁定请求者用户行
   * 与目标房间行。行为与 {@link #join} 的核心步骤一致：已在本房幂等返回、队列/联机对局互斥、
   * 仅 WAITING 且未满、重置其他成员准备、分配空座、成员唯一键冲突转 occupied、刷新房间时间。
   *
   * <p>供好友“接受邀请”复用同一套入房语义；不含房间号枚举失败计数。返回请求者视角的 RoomView。
   */
  ObjectNode joinLocked(long userId, Room room, LocalDateTime now) {
    Member existing = mapper.member(userId);
    if (existing != null) {
      Room current = mapper.room(existing.roomId);
      if (current != null && current.id.equals(room.id)) {
        mapper.touchMember(current.id, userId, false);
        return view(current, mapper.members(current.id), userId, now);
      }
      throw new GameException(409, "你已在房间 " + (current == null ? "" : current.code) + " 中");
    }
    require(mapper.queue(userId) == null, 409, "你正在匹配中");
    require(!multiplayer.inLiveMultiplayer(userId), 409, "你有一场联机对局正在进行");
    require("WAITING".equals(room.status), 409, "这间房间已经开局");
    List<Member> members = mapper.members(room.id);
    require(members.size() < room.players, 409, "房间已满");
    // 只有“新成员加入”才重置其他成员准备；房主恒准备，不参与重置。
    mapper.resetReady(room.id, room.hostUserId);
    try {
      mapper.insertMember(member(room.id, userId, freeSeat(members, room.players), false, now));
    } catch (DuplicateKeyException conflict) {
      throw occupied(userId);
    }
    mapper.touchRoom(room.id, now);
    return view(mapper.room(room.id), mapper.members(room.id), userId, now);
  }

  /**
   * 房间详情，同时记为在场。倒计时到期时任一成员轮询即可触发开局；有成员在后台或离线则取消倒计时。
   */
  public ObjectNode room(long userId, String roomId, boolean hidden) {
    return tx.execute(status -> {
      LocalDateTime now = LocalDateTime.now(clock);
      Room room = mapper.room(roomId);
      require(room != null, 404, "房间不存在");
      Member member = mapper.memberOfRoom(roomId, userId);
      if (member == null) {
        throw missingMember(userId);
      }
      mapper.touchMember(roomId, userId, hidden);
      if ("COUNTDOWN".equals(room.status) && due(room, now)) {
        Room locked = mapper.lockRoom(roomId);
        if (locked != null && "COUNTDOWN".equals(locked.status) && due(locked, now)) {
          List<Member> current = mapper.members(roomId);
          boolean invalid = false;
          for (Member item : current) {
            if (item.hidden || !RoomPresenter.present(item, now, settings.roomOfflineSeconds())) {
              invalid = true;
              break;
            }
          }
          if (invalid) {
            mapper.cancelCountdown(roomId, now);
          } else {
            startLocked(locked, current, now, MatchSetup.Source.MATCH);
          }
          room = mapper.room(roomId);
          if (room != null && mapper.memberOfRoom(roomId, userId) == null) {
            throw new GameException(404, "对局已开始，你未准备或已离线");
          }
        }
      }
      return view(room, mapper.members(roomId), userId, now);
    });
  }

  /** 准备开关；房主恒准备且幂等。倒计时期间取消准备会取消自动开局。 */
  public ObjectNode ready(long userId, String roomId, Ready input) {
    return tx.execute(status -> {
      LocalDateTime now = LocalDateTime.now(clock);
      Room room = mapper.lockRoom(roomId);
      require(room != null, 404, "房间不存在");
      Member member = mapper.memberOfRoom(roomId, userId);
      require(member != null, 404, "房间不存在");
      mapper.touchMember(roomId, userId, false);
      require(!"PLAYING".equals(room.status), 409, "这间房间已经开局");
      if (room.hostUserId == userId || member.ready == input.ready()) {
        return view(room, mapper.members(roomId), userId, now);
      }
      mapper.updateMemberReady(roomId, userId, input.ready());
      if (!input.ready() && "COUNTDOWN".equals(room.status)) {
        mapper.cancelCountdown(roomId, now);
      }
      mapper.touchRoom(roomId, now);
      return view(mapper.room(roomId), mapper.members(roomId), userId, now);
    });
  }

  /** 房主切换 AI 补位；只看等待中的房间。 */
  public ObjectNode aiFill(long userId, String roomId, AiFill input) {
    return tx.execute(status -> {
      LocalDateTime now = LocalDateTime.now(clock);
      Room room = mapper.lockRoom(roomId);
      require(room != null, 404, "房间不存在");
      Member member = mapper.memberOfRoom(roomId, userId);
      require(member != null, 404, "房间不存在");
      mapper.touchMember(roomId, userId, false);
      require(room.hostUserId == userId, 403, "只有房主可以执行此操作");
      require("WAITING".equals(room.status), 409, "这间房间已经开局");
      mapper.updateAiFill(roomId, input.enabled(), now);
      return view(mapper.room(roomId), mapper.members(roomId), userId, now);
    });
  }

  /** 离开房间：房主转移给最早加入的在场成员，无人在场或最后一人离开则解散。 */
  public ObjectNode leave(long userId, String roomId) {
    return tx.execute(status -> {
      LocalDateTime now = LocalDateTime.now(clock);
      Room room = mapper.lockRoom(roomId);
      require(room != null, 404, "房间不存在");
      require(mapper.memberOfRoom(roomId, userId) != null, 404, "房间不存在");
      require(!"PLAYING".equals(room.status), 409, "这间房间已经开局");
      mapper.deleteMember(roomId, userId);
      List<Member> rest = mapper.members(roomId);
      boolean deleted = false;
      boolean transferred = false;
      if (rest.isEmpty()) {
        mapper.deleteRoom(roomId);
        deleted = true;
      } else {
        if (room.hostUserId == userId) {
          Member next = earliestPresent(rest, now, settings.roomOfflineSeconds());
          if (next == null) {
            dissolve(room, rest, now);
            deleted = true;
          } else {
            mapper.updateHost(roomId, next.userId, now);
            // 房主恒视为已准备，接任者立即满足下一局的带入条件。
            mapper.updateMemberReady(roomId, next.userId, true);
            transferred = true;
          }
        }
        if (!deleted) {
          if ("COUNTDOWN".equals(room.status)) {
            mapper.cancelCountdown(roomId, now);
          }
          mapper.touchRoom(roomId, now);
        }
      }
      return object().put("status", "LEFT").put("roomDeleted", deleted)
          .put("hostTransferred", transferred);
    });
  }

  /**
   * 房主开局。只带入“在场且已准备”的成员；重复调用返回同一对局号。倒计时中的立即开始
   * 与自动开局同样记为匹配来源，倒计时取消后的手动开局记房间来源。
   */
  public ObjectNode start(long userId, String roomId) {
    return tx.execute(status -> {
      LocalDateTime now = LocalDateTime.now(clock);
      require(mapper.lockUser(userId) != null, 403, "用户不可用");
      Room room = mapper.lockRoom(roomId);
      require(room != null, 404, "房间不存在");
      require(mapper.memberOfRoom(roomId, userId) != null, 404, "房间不存在");
      mapper.touchMember(roomId, userId, false);
      require(room.hostUserId == userId, 403, "只有房主可以执行此操作");
      if ("PLAYING".equals(room.status)) {
        require(room.matchId != null, 409, "这间房间已经开局");
        return object().put("matchId", room.matchId);
      }
      MatchSetup.Source source = "COUNTDOWN".equals(room.status)
          ? MatchSetup.Source.MATCH : MatchSetup.Source.ROOM;
      return startLocked(room, mapper.members(roomId), now, source);
    });
  }

  /** 房主取消自动开局；非倒计时状态幂等返回当前视图。 */
  public ObjectNode cancelStart(long userId, String roomId) {
    return tx.execute(status -> {
      LocalDateTime now = LocalDateTime.now(clock);
      Room room = mapper.lockRoom(roomId);
      require(room != null, 404, "房间不存在");
      require(mapper.memberOfRoom(roomId, userId) != null, 404, "房间不存在");
      mapper.touchMember(roomId, userId, false);
      require(room.hostUserId == userId, 403, "只有房主可以执行此操作");
      if ("COUNTDOWN".equals(room.status)) {
        mapper.cancelCountdown(roomId, now);
      }
      return view(mapper.room(roomId), mapper.members(roomId), userId, now);
    });
  }

  /**
   * 匹配成功后在同一事务内建房：房主为锚点，成员按配对顺序落 1 基座位，全部已准备，
   * 默认开启 AI 补位并进入 10 秒自动开局倒计时。匹配房不进入公开列表，避免倒计时闪现。
   */
  public Room createMatchedRoom(List<Queue> selected, String gameType, String variant, int players,
      LocalDateTime now) {
    Room room = new Room();
    room.id = UUID.randomUUID().toString();
    room.gameType = gameType;
    room.variant = variant;
    room.players = players;
    room.visibility = "PRIVATE";
    room.status = "COUNTDOWN";
    room.hostUserId = selected.get(0).userId;
    room.aiFill = true;
    room.autoStartAt = now.plusSeconds(AUTO_START_SECONDS);
    room.createTime = now;
    room.updateTime = now;
    insertRoom(room);
    for (int seat = 0; seat < selected.size(); seat++) {
      mapper.insertMember(member(room.id, selected.get(seat).userId, seat + 1, true, now));
    }
    return room;
  }

  /** 供匹配服务组装 MATCHED 响应；不刷新在场，调用方已在自己的事务内处理心跳。 */
  public ObjectNode view(Room room, long viewerId, LocalDateTime now) {
    return view(room, mapper.members(room.id), viewerId, now);
  }

  /**
   * 巡检一轮：移除离线成员并转移房主；无人则解散；倒计时房有后台/离线成员则取消倒计时。
   * 只处理房间，不创建对局、不推进回合。
   */
  public void sweep(int limit) {
    LocalDateTime now = LocalDateTime.now(clock);
    LocalDateTime freshSince = now.minusSeconds(settings.roomOfflineSeconds());
    for (String roomId : mapper.staleRooms(freshSince, limit)) {
      try {
        tx.execute(status -> {
          sweepRoom(roomId, now, freshSince);
          return null;
        });
      } catch (RuntimeException error) {
        // 单个房间的并发变化不应阻断整轮巡检。
        log.warn("房间巡检单条失败，稍后重试：{}", roomId, error);
      }
    }
  }

  private void sweepRoom(String roomId, LocalDateTime now, LocalDateTime freshSince) {
    Room room = mapper.lockRoom(roomId);
    if (room == null || "PLAYING".equals(room.status)) {
      return;
    }
    List<Member> rest = new ArrayList<>();
    List<Member> removed = new ArrayList<>();
    boolean hostRemoved = false;
    for (Member member : mapper.members(roomId)) {
      if (member.lastSeen != null && member.lastSeen.isBefore(freshSince)) {
        removed.add(member);
        hostRemoved |= member.userId == room.hostUserId;
      } else {
        rest.add(member);
      }
    }
    for (Member member : removed) {
      mapper.deleteMember(roomId, member.userId);
    }
    if (!removed.isEmpty()) {
      afterCommit(() -> {
        for (Member member : removed) {
          tombstones.write(member.userId, room.id, room.code, "REMOVED", now);
        }
      });
    }
    if (rest.isEmpty()) {
      mapper.deleteRoom(roomId);
      return;
    }
    if (hostRemoved) {
      Member next = earliestPresent(rest, now, settings.roomOfflineSeconds());
      if (next == null) {
        dissolve(room, rest, now);
        return;
      }
      mapper.updateHost(roomId, next.userId, now);
      mapper.updateMemberReady(roomId, next.userId, true);
    }
    boolean countdownInvalid = false;
    for (Member member : rest) {
      countdownInvalid |= member.hidden;
    }
    if ("COUNTDOWN".equals(room.status) && (!removed.isEmpty() || countdownInvalid)) {
      mapper.cancelCountdown(roomId, now);
    }
    mapper.touchRoom(roomId, now);
  }

  private ObjectNode startLocked(Room room, List<Member> members, LocalDateTime now,
      MatchSetup.Source source) {
    int offline = settings.roomOfflineSeconds();
    List<Member> included = new ArrayList<>();
    List<Member> excluded = new ArrayList<>();
    for (Member member : members) {
      boolean present = RoomPresenter.present(member, now, offline);
      boolean ready = member.userId == room.hostUserId || member.ready;
      if (present && ready) {
        included.add(member);
      } else {
        excluded.add(member);
      }
    }
    require(included.size() >= 2 || room.aiFill, 409, "至少需要 2 名真人，或开启 AI 补位");
    int seats;
    if (room.aiFill) {
      seats = room.players;
    } else {
      seats = included.size();
      // 关闭补位时必须仍是该游戏的合法人数（斗地主不能 2 人、五子棋不能 3 人）。
      if (!MultiplayerGames.of(room.gameType).players().contains(seats)) {
        throw new GameException(409, "至少需要 2 名真人，或开启 AI 补位");
      }
    }
    List<Member> shuffled = new ArrayList<>(included);
    Collections.shuffle(shuffled, random);
    List<MatchSetup.Human> humans = new ArrayList<>();
    for (int seat = 0; seat < shuffled.size(); seat++) {
      Member member = shuffled.get(seat);
      humans.add(new MatchSetup.Human(seat, member.userId, RoomPresenter.safeName(member.name),
          member.avatar));
    }
    MatchSetup setup = new MatchSetup(room.hostUserId, room.id, source, room.gameType,
        RoomPresenter.safe(room.variant), seats, humans, "room-start:" + room.id);
    String matchId = multiplayer.createMultiplayer(setup);
    require(mapper.startRoom(room.id, matchId, now) == 1, 409, "这间房间已经开局");
    if (!excluded.isEmpty()) {
      List<Long> kept = new ArrayList<>();
      included.forEach(member -> kept.add(member.userId));
      mapper.deleteMembersNotIn(room.id, kept);
      afterCommit(() -> {
        for (Member member : excluded) {
          tombstones.write(member.userId, room.id, room.code, "EXCLUDED", now);
        }
      });
    }
    return object().put("matchId", matchId);
  }

  private ObjectNode view(Room room, List<Member> members, long viewerId, LocalDateTime now) {
    return RoomPresenter.roomView(room, members, viewerId, now, settings.roomOfflineSeconds());
  }

  private void requireContextFree(long userId) {
    if (mapper.member(userId) != null || mapper.queue(userId) != null
        || multiplayer.inLiveMultiplayer(userId)) {
      throw occupied(userId);
    }
  }

  /** 加入失败计数达到上限后直接 429，不再查询房间号，避免枚举/存在性探测。 */
  private void requireJoinAttemptAllowed(long userId) {
    require(joinFailures(userId) <= JOIN_ATTEMPT_LIMIT, 429, "尝试过于频繁，请稍后再试");
  }

  private int joinFailures(long userId) {
    try {
      Object value = cache.getCacheObject(joinAttemptKey(userId));
      return value == null ? 0 : Integer.parseInt(String.valueOf(value));
    } catch (RuntimeException unavailable) {
      // 缓存故障只影响加固计数，不能阻断加入房间本身。
      log.debug("加入失败计数读取失败，按无计数处理", unavailable);
      return 0;
    }
  }

  private void recordJoinFailure(long userId) {
    String key = joinAttemptKey(userId);
    try {
      Object value = cache.getCacheObject(key);
      int next = value == null ? 1 : Integer.parseInt(String.valueOf(value)) + 1;
      // 每次都带 TTL：Redis 的普通 SET 会清除旧过期时间，不能只给第一次写入设 TTL。
      cache.setCacheObject(key, next, JOIN_ATTEMPT_TTL_SECONDS, TimeUnit.SECONDS);
    } catch (RuntimeException unavailable) {
      log.debug("加入失败计数写入失败，已跳过", unavailable);
    }
  }

  private static String joinAttemptKey(long userId) {
    return JOIN_ATTEMPT_KEY + userId;
  }

  private GameException occupied(long userId) {
    Member member = mapper.member(userId);
    if (member != null) {
      Room current = mapper.room(member.roomId);
      return new GameException(409, "你已在房间 " + (current == null ? "" : current.code) + " 中");
    }
    if (mapper.queue(userId) != null) {
      return new GameException(409, "你正在匹配中");
    }
    return new GameException(409, "你有一场联机对局正在进行");
  }

  private void insertRoom(Room room) {
    for (int attempt = 0; attempt < 5; attempt++) {
      room.code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
      try {
        require(mapper.insertRoom(room) == 1, 409, "房间保存失败");
        return;
      } catch (DuplicateKeyException conflict) {
        // 6 位房间号全表唯一；撞号后换一个再试，前导 0 由格式化保留。
      }
    }
    throw new GameException(409, "房间号生成失败，请重试");
  }

  private Member member(String roomId, long userId, int seat, boolean ready, LocalDateTime now) {
    Member member = new Member();
    member.roomId = roomId;
    member.userId = userId;
    member.seatNo = seat;
    member.ready = ready;
    member.hidden = false;
    member.joinedAt = now;
    member.lastSeen = now;
    return member;
  }

  private int freeSeat(List<Member> members, int players) {
    Set<Integer> used = new HashSet<>();
    for (Member member : members) {
      used.add(member.seatNo);
    }
    for (int seat = 1; seat <= players; seat++) {
      if (!used.contains(seat)) {
        return seat;
      }
    }
    throw new GameException(409, "房间已满");
  }

  private Member earliestPresent(List<Member> members, LocalDateTime now, int offline) {
    Member next = null;
    for (Member member : members) {
      if (!RoomPresenter.present(member, now, offline)) {
        continue;
      }
      if (next == null || member.joinedAt.isBefore(next.joinedAt)
          || (member.joinedAt.isEqual(next.joinedAt) && member.userId < next.userId)) {
        next = member;
      }
    }
    return next;
  }

  private void dissolve(Room room, List<Member> members, LocalDateTime now) {
    mapper.deleteMembersByRoom(room.id);
    mapper.deleteRoom(room.id);
    afterCommit(() -> {
      for (Member member : members) {
        tombstones.write(member.userId, room.id, room.code, "DISSOLVED", now);
      }
    });
  }

  private GameException missingMember(long userId) {
    String reason = tombstones.reason(userId);
    if ("REMOVED".equals(reason)) {
      return new GameException(404, "你已离线被移出房间");
    }
    if ("EXCLUDED".equals(reason)) {
      return new GameException(404, "对局已开始，你未准备或已离线");
    }
    return new GameException(404, "房间不存在");
  }

  private static boolean due(Room room, LocalDateTime now) {
    return room.autoStartAt != null && !now.isBefore(room.autoStartAt);
  }

  private static String openType(String gameType) {
    try {
      MultiplayerGames.openOrFail(gameType);
      return gameType;
    } catch (IllegalArgumentException unknown) {
      throw new GameException(400, "不支持的游戏类型");
    }
  }

  private static MultiplayerGames.Selection selection(String type, Integer players, String variant) {
    try {
      return MultiplayerGames.select(type, players, variant);
    } catch (IllegalArgumentException unknown) {
      throw new GameException(400, "不支持的游戏类型");
    }
  }

  private static void afterCommit(Runnable action) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          action.run();
        }
      });
    } else {
      // 单元测试与无事务调用没有同步器，直接执行；生产事务内延迟到提交后。
      action.run();
    }
  }
}
