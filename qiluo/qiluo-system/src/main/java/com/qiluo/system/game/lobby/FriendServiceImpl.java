package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.common.game.LobbyContracts.MAX_FRIEND_KEYWORD;
import static com.qiluo.common.game.LobbyContracts.MAX_FRIENDS;
import static com.qiluo.common.game.LobbyContracts.MAX_PENDING_INVITES;
import static com.qiluo.common.game.LobbyContracts.MAX_PENDING_REQUESTS;
import static com.qiluo.common.game.LobbyContracts.MAX_SEARCH_RESULTS;
import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.FriendPresence;
import com.qiluo.common.game.LobbyContracts.FriendTarget;
import com.qiluo.common.game.api.FriendService;
import com.qiluo.system.game.domain.FriendRows.FriendUser;
import com.qiluo.system.game.domain.FriendRows.Invite;
import com.qiluo.system.game.domain.FriendRows.InviteTarget;
import com.qiluo.system.game.domain.FriendRows.SentInvite;
import com.qiluo.system.game.domain.FriendRows.User;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Room;
import com.qiluo.system.game.mapper.FriendMapper;
import com.qiluo.system.game.mapper.LobbyMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 好友关系、好友申请与房间邀请的编排服务。
 *
 * <p>并发与锁序（ADR-03）：所有写操作在短事务内先按 {@code sys_user.user_id} 升序逐行
 * {@code FOR UPDATE} 锁定当事人（去重），邀请类再锁 {@code game_room}，最后先查后写关系/申请/邀请行；
 * 该顺序与 {@code RoomService.join/start}（user→room）一致，不存在 room→user 反向路径。
 * 唯一键冲突（同向申请、好友对、同房同被邀请人）由 DuplicateKey 兜底为幂等或已存在语义。
 *
 * <p>有效邀请（ADR-04）：房间存在且 WAITING 且未满、邀请人与被邀请人都可用且仍是好友；
 * 列出的邀请与红点计数同谓词。接受/拒绝命中无效邀请时在同一事务内删除该行并返回 404/409，
 * 因此清理分支通过“返回异常对象、提交后再抛出”的方式落库（抛在事务内会回滚删除）；
 * 每次发邀请前在事务外 best-effort 清理邀请人自己的失效邀请（房间已删或非 WAITING，F2/S-1），
 * 防止房间解散残留无界累积；该清理不持有行锁，避免多表 DELETE 的锁范围阻塞房间/好友写入或死锁。
 *
 * <p>好友的联机活动状态（ADR-05）由现有房间/队列/对局表批量推断（IN_MATCH &gt; IN_QUEUE &gt;
 * IN_ROOM &gt; IDLE），不新增心跳表、不写 Redis、不推进任何对局。
 */
@Service
public class FriendServiceImpl implements FriendService {
  private final FriendMapper friendMapper;
  private final LobbyMapper lobbyMapper;
  private final RoomService rooms;
  private final LobbySettings settings;
  private final Clock clock;
  private final TransactionTemplate tx;

  public FriendServiceImpl(FriendMapper friendMapper, LobbyMapper lobbyMapper, RoomService rooms,
      LobbySettings settings, Clock clock, TransactionTemplate tx) {
    this.friendMapper = friendMapper;
    this.lobbyMapper = lobbyMapper;
    this.rooms = rooms;
    this.settings = settings;
    this.clock = clock;
    this.tx = tx;
  }

  @Override
  public ObjectNode overview(long userId) {
    return overviewNode(userId);
  }

  @Override
  public ObjectNode summary(long userId) {
    return object().put("incomingRequests", friendMapper.requestCountTo(userId))
        .put("invites", friendMapper.inviteCountTo(userId))
        .put("pending", friendMapper.requestCountFrom(userId));
  }

  @Override
  public ObjectNode search(long userId, String keyword) {
    String trimmed = keyword == null ? "" : keyword.trim();
    require(!trimmed.isEmpty(), 400, "请输入昵称或用户ID");
    require(trimmed.length() <= MAX_FRIEND_KEYWORD, 400, "搜索关键词过长");
    List<FriendUser> rows = friendMapper.searchPlayers(userId, escapeLike(trimmed),
        exactId(trimmed));
    if (rows == null) {
      rows = List.of();
    }
    boolean truncated = rows.size() > MAX_SEARCH_RESULTS;
    List<FriendUser> page = truncated ? rows.subList(0, MAX_SEARCH_RESULTS) : rows;
    List<Long> ids = new ArrayList<>();
    for (FriendUser row : page) {
      ids.add(row.userId);
    }
    Set<Long> friendIds = new HashSet<>();
    Set<Long> outgoingIds = new HashSet<>();
    Set<Long> incomingIds = new HashSet<>();
    if (!ids.isEmpty()) {
      friendIds.addAll(friendMapper.friendIdsAmong(userId, ids));
      outgoingIds.addAll(friendMapper.outgoingRequestIds(userId, ids));
      incomingIds.addAll(friendMapper.incomingRequestIds(userId, ids));
    }
    ObjectNode result = object();
    ArrayNode items = result.putArray("items");
    for (FriendUser row : page) {
      String relation = friendIds.contains(row.userId) ? "FRIEND"
          : outgoingIds.contains(row.userId) ? "OUTGOING"
          : incomingIds.contains(row.userId) ? "INCOMING" : "NONE";
      items.add(object().put("userId", row.userId)
          .put("nickName", RoomPresenter.safeName(row.nickName))
          .put("avatar", row.avatar).put("relation", relation));
    }
    result.put("truncated", truncated);
    return result;
  }

  @Override
  public ObjectNode request(long userId, FriendTarget input) {
    long targetId = targetOf(input);
    require(targetId != userId, 400, "不能添加自己为好友");
    boolean otherKnown = knownUser(targetId);
    return tx.execute(status -> {
      LockedUsers pair = lockPairOrSelf(userId, targetId, otherKnown);
      require(available(pair.self()), 403, "用户不可用");
      require(available(pair.other()), 404, "玩家不存在或不可用");
      require(friendMapper.friendExists(userId, targetId) == 0, 409, "你们已经是好友");
      require(friendMapper.requestExists(targetId, userId) == 0, 409,
          "对方已向你发出申请，请在申请列表处理");
      if (friendMapper.requestExists(userId, targetId) > 0) {
        // 同向重复提交幂等：不产生第二条待处理申请。
        return overviewNode(userId);
      }
      require(friendMapper.requestCountFrom(userId) < MAX_PENDING_REQUESTS
          && friendMapper.requestCountTo(targetId) < MAX_PENDING_REQUESTS, 409,
          "待处理申请已达上限");
      try {
        friendMapper.insertRequest(userId, targetId, LocalDateTime.now(clock));
      } catch (DuplicateKeyException existing) {
        // 并发同向申请：唯一键兜底为幂等成功，不返回 500。
      }
      return overviewNode(userId);
    });
  }

  @Override
  public ObjectNode accept(long userId, long requesterId) {
    boolean otherKnown = knownUser(requesterId);
    Object result = tx.execute(status -> {
      LockedUsers pair = lockPairOrSelf(userId, requesterId, otherKnown);
      require(available(pair.self()), 403, "用户不可用");
      // F1：先判申请是否存在，无申请一律 404「申请不存在或已处理」，避免以文案差异探测对方账号状态。
      require(friendMapper.requestExists(requesterId, userId) > 0, 404, "申请不存在或已处理");
      if (!available(pair.other())) {
        // 对方停用/删除：清理双向遗留待处理申请并提交后返回 404。
        friendMapper.deleteRequestsBetween(userId, requesterId);
        return new GameException(404, "玩家不存在或不可用");
      }
      require(friendMapper.friendCount(userId) < MAX_FRIENDS
          && friendMapper.friendCount(requesterId) < MAX_FRIENDS, 409, "好友数量已达上限");
      LocalDateTime now = LocalDateTime.now(clock);
      try {
        friendMapper.insertFriend(userId, requesterId, now);
      } catch (DuplicateKeyException alreadyFriends) {
        // 并发双击同意：唯一键冲突按已好友幂等，不产生重复关系。
      }
      try {
        friendMapper.insertFriend(requesterId, userId, now);
      } catch (DuplicateKeyException alreadyFriends) {
        // 同上：反向关系已存在同样视为已好友。
      }
      // 双向待处理申请一并清理，避免异常遗留的反向 PENDING 残留。
      friendMapper.deleteRequestsBetween(userId, requesterId);
      return overviewNode(userId);
    });
    return unwrap(result);
  }

  @Override
  public ObjectNode reject(long userId, long requesterId) {
    boolean otherKnown = knownUser(requesterId);
    Object result = tx.execute(status -> {
      LockedUsers pair = lockPairOrSelf(userId, requesterId, otherKnown);
      require(available(pair.self()), 403, "用户不可用");
      require(friendMapper.requestExists(requesterId, userId) > 0, 404, "申请不存在或已处理");
      if (!available(pair.other())) {
        // 无法处理的失效申请（对方已停用/删除）：清理后统一按“申请不存在或已处理”返回。
        friendMapper.deleteRequestsBetween(userId, requesterId);
        return new GameException(404, "申请不存在或已处理");
      }
      friendMapper.deleteRequest(requesterId, userId);
      return overviewNode(userId);
    });
    return unwrap(result);
  }

  @Override
  public ObjectNode cancel(long userId, long targetId) {
    boolean otherKnown = knownUser(targetId);
    return tx.execute(status -> {
      if (!otherKnown) {
        // F4：目标账号不存在/非法时不锁不存在的行，按申请不存在统一 404。
        require(available(friendMapper.lockUser(userId)), 403, "用户不可用");
        throw new GameException(404, "申请不存在或已处理");
      }
      LockedUsers pair = lockPair(userId, targetId);
      require(available(pair.self()), 403, "用户不可用");
      int removed = friendMapper.deleteRequest(userId, targetId);
      require(removed > 0, 404, "申请不存在或已处理");
      return overviewNode(userId);
    });
  }

  @Override
  public ObjectNode delete(long userId, long friendId) {
    boolean otherKnown = friendId != userId && knownUser(friendId);
    return tx.execute(status -> {
      // F4：删除自己或不存在 id 保持幂等 200，只锁本人行，不对不存在行执行 FOR UPDATE。
      LockedUsers pair = lockPairOrSelf(userId, friendId, otherKnown);
      require(available(pair.self()), 403, "用户不可用");
      if (otherKnown) {
        friendMapper.deleteFriend(userId, friendId);
        friendMapper.deleteFriend(friendId, userId);
        friendMapper.deleteRequestsBetween(userId, friendId);
        // 未处理的双向房间邀请随删除好友失效（不踢房、不中止在途对局）。
        friendMapper.deleteInvitesBetween(userId, friendId);
      }
      return overviewNode(userId);
    });
  }

  @Override
  public ObjectNode invite(long userId, String roomId, FriendTarget input) {
    long targetId = targetOf(input);
    require(targetId != userId, 400, "不能邀请自己");
    boolean otherKnown = knownUser(targetId);
    // S-1/A-1：失效邀请清理必须在开启写事务之前以独立自动提交执行（详见 cleanupStaleInvites）。
    cleanupStaleInvites(userId);
    return tx.execute(status -> {
      LockedUsers pair = lockPairOrSelf(userId, targetId, otherKnown);
      require(available(pair.self()), 403, "用户不可用");
      String roomKey = roomKey(roomId);
      Room room = lobbyMapper.lockRoom(roomKey);
      require(room != null, 404, "房间不存在");
      // 只有房间成员能为本房间邀请；非成员与房间不存在同文案，避免探测房间号。
      require(lobbyMapper.memberOfRoom(roomKey, userId) != null, 404, "房间不存在");
      // F1：先判好友关系再判账号可用，非好友（含不存在/停用/删除账号）统一 400，避免账号状态探测。
      require(friendMapper.friendExists(userId, targetId) > 0, 400, "只能邀请好友");
      require(available(pair.other()), 404, "玩家不存在或不可用");
      require("WAITING".equals(room.status), 409, "房间已开始，无法邀请");
      require(lobbyMapper.memberOfRoom(roomKey, targetId) == null, 409, "对方已在房间中");
      List<Member> members = lobbyMapper.members(roomKey);
      require(members.size() < room.players, 409, "房间已满");
      LocalDateTime now = LocalDateTime.now(clock);
      if (friendMapper.inviteTarget(roomKey, targetId) != null) {
        // 同一房间对被邀请人仅一条待处理邀请：已存在即幂等成功，不覆盖原邀请人。
        return overviewNode(userId);
      }
      require(friendMapper.inviteCountFrom(userId) < MAX_PENDING_INVITES
          && friendMapper.inviteCountTo(targetId) < MAX_PENDING_INVITES, 409,
          "待处理邀请已达上限");
      InviteTarget row = new InviteTarget();
      row.roomId = roomKey;
      row.fromUserId = userId;
      row.toUserId = targetId;
      row.createTime = now;
      row.updateTime = now;
      try {
        friendMapper.insertInvite(row);
      } catch (DuplicateKeyException existing) {
        // 并发下唯一键 (room_id,to_user_id) 兜底为幂等成功。
      }
      return overviewNode(userId);
    });
  }

  @Override
  public ObjectNode cancelInvite(long userId, String roomId, long inviteeId) {
    String roomKey = roomKey(roomId);
    boolean inviteeKnown = knownUser(inviteeId);
    return tx.execute(status -> {
      if (!inviteeKnown) {
        // F4：被邀请人 id 非法/不存在时不锁不存在的行，按邀请不存在统一 404。
        require(available(friendMapper.lockUser(userId)), 403, "用户不可用");
        throw new GameException(404, "邀请不存在或已失效");
      }
      LockedUsers pair = lockPair(userId, inviteeId);
      require(available(pair.self()), 403, "用户不可用");
      Room room = lobbyMapper.lockRoom(roomKey);
      // 锁后当前读（锁序 sys_user → game_room → invite），避免 RR 旧快照。
      InviteTarget invite = friendMapper.lockInvite(roomKey, inviteeId);
      require(invite != null, 404, "邀请不存在或已失效");
      boolean inviter = invite.fromUserId == userId;
      boolean host = room != null && room.hostUserId == userId;
      // 仅邀请人或房主可撤回；其他一律 404，不泄露邀请与房间是否存在。
      require(inviter || host, 404, "邀请不存在或已失效");
      int removed = inviter
          ? friendMapper.deleteInviteBySender(roomKey, userId, inviteeId)
          : friendMapper.deleteInvite(roomKey, inviteeId);
      require(removed > 0, 404, "邀请不存在或已失效");
      return overviewNode(userId);
    });
  }

  @Override
  public ObjectNode acceptInvite(long userId, String roomId) {
    String roomKey = roomKey(roomId);
    return inviteTx(() -> acceptInviteLocked(userId, roomKey));
  }

  @Override
  public ObjectNode rejectInvite(long userId, String roomId) {
    String roomKey = roomKey(roomId);
    return inviteTx(() -> rejectInviteLocked(userId, roomKey));
  }

  /**
   * 接受邀请：锁序 sys_user（邀请人与我，升序）→ game_room → invite。
   *
   * <p>失败分支分两类：需要落库清理的（邀请失效、房间不存在/已开局/已满）返回异常对象由调用方
   * 在提交后抛出；占用分支（已在其他房间/匹配中/联机对局中）直接抛出并回滚，邀请保留。
   */
  private Object acceptInviteLocked(long userId, String roomKey) {
    // 初始无锁读仅用于定位邀请人（锁 sys_user 需按 user_id 升序）；锁后用 lockInvite 当前读复核（F3）。
    InviteTarget invite = friendMapper.inviteTarget(roomKey, userId);
    if (invite == null) {
      // 非被邀请人与邀请不存在同 404，不泄露房间是否存在。
      throw new GameException(404, "邀请不存在或已失效");
    }
    LockedUsers pair = lockPairOrSelf(userId, invite.fromUserId, knownUser(invite.fromUserId));
    require(available(pair.self()), 403, "用户不可用");
    // 锁序保持 sys_user(升序) → game_room → invite；RR 下锁后复核必须当前读，避免旧快照误判。
    Room room = lobbyMapper.lockRoom(roomKey);
    InviteTarget current = friendMapper.lockInvite(roomKey, userId);
    if (current == null) {
      throw new GameException(404, "邀请不存在或已失效");
    }
    if (current.fromUserId != invite.fromUserId) {
      // 定位邀请人与加锁完成之间邀请被替换：回滚后按新邀请人重试，避免用未加锁的对方数据判定。
      throw InviteReplacedException.INSTANCE;
    }
    if (!available(pair.other()) || friendMapper.friendExists(current.fromUserId, userId) == 0) {
      friendMapper.deleteInvite(roomKey, userId);
      return new GameException(409, "邀请已失效");
    }
    if (room == null) {
      friendMapper.deleteInvite(roomKey, userId);
      return new GameException(404, "房间不存在");
    }
    if (!"WAITING".equals(room.status)) {
      friendMapper.deleteInvite(roomKey, userId);
      return new GameException(409, "这间房间已经开局");
    }
    LocalDateTime now = LocalDateTime.now(clock);
    if (lobbyMapper.memberOfRoom(roomKey, userId) != null) {
      // 已在本房间：幂等返回房间视图并清理邀请，不重复占座。
      ObjectNode view = rooms.joinLocked(userId, room, now);
      friendMapper.deleteInvite(roomKey, userId);
      return view;
    }
    List<Member> members = lobbyMapper.members(roomKey);
    if (members.size() >= room.players) {
      friendMapper.deleteInvite(roomKey, userId);
      return new GameException(409, "房间已满");
    }
    // 占用校验（已在其他房间/匹配中/联机对局中）由 joinLocked 抛出 409 并回滚，邀请保留。
    ObjectNode view = rooms.joinLocked(userId, room, now);
    friendMapper.deleteInvite(roomKey, userId);
    return view;
  }

  /** 拒绝邀请：锁序同上；有效即接受方拒绝并删除；无效（房间已开局/已满/非好友等）清理后 404。 */
  private Object rejectInviteLocked(long userId, String roomKey) {
    // 初始无锁读仅用于定位邀请人；锁后用 lockInvite 当前读复核（F3）。
    InviteTarget invite = friendMapper.inviteTarget(roomKey, userId);
    if (invite == null) {
      throw new GameException(404, "邀请不存在或已失效");
    }
    LockedUsers pair = lockPairOrSelf(userId, invite.fromUserId, knownUser(invite.fromUserId));
    require(available(pair.self()), 403, "用户不可用");
    Room room = lobbyMapper.lockRoom(roomKey);
    InviteTarget current = friendMapper.lockInvite(roomKey, userId);
    if (current == null) {
      throw new GameException(404, "邀请不存在或已失效");
    }
    if (current.fromUserId != invite.fromUserId) {
      // 同 acceptInviteLocked：邀请被并发替换时回滚并按新邀请人重试。
      throw InviteReplacedException.INSTANCE;
    }
    boolean valid = available(pair.other())
        && friendMapper.friendExists(current.fromUserId, userId) > 0
        && room != null && "WAITING".equals(room.status)
        && lobbyMapper.members(roomKey).size() < room.players;
    int removed = friendMapper.deleteInvite(roomKey, userId);
    if (removed == 0) {
      throw new GameException(404, "邀请不存在或已失效");
    }
    if (!valid) {
      return new GameException(404, "邀请不存在或已失效");
    }
    return overviewNode(userId);
  }

  /** 邀请事务执行器：定位邀请人与加锁之间邀请被换人重发时回滚并按新邀请人重试一次（F3）。 */
  private ObjectNode inviteTx(Supplier<Object> action) {
    for (int attempt = 0; attempt < 2; attempt++) {
      try {
        return unwrap(tx.execute(status -> action.get()));
      } catch (InviteReplacedException replaced) {
        // 重试前事务已因异常回滚且尚未写入任何数据。
      }
    }
    throw new GameException(404, "邀请不存在或已失效");
  }

  /** 总览投影：字段名、形状与 {@code LobbyContracts} 好友 DTO、{@code types/lobby.ts} 逐字一致。 */
  private ObjectNode overviewNode(long userId) {
    List<FriendUser> friendRows = friendMapper.friends(userId);
    if (friendRows == null) {
      friendRows = List.of();
    }
    List<Long> friendIds = new ArrayList<>();
    for (FriendUser row : friendRows) {
      friendIds.add(row.userId);
    }
    Map<Long, String> presence = presence(friendIds);
    ObjectNode result = object();
    ArrayNode friends = result.putArray("friends");
    for (FriendUser row : friendRows) {
      ObjectNode node = userRow(row);
      node.put("presence", presence.getOrDefault(row.userId, FriendPresence.IDLE.name()));
      friends.add(node);
    }
    ArrayNode incoming = result.putArray("incoming");
    for (FriendUser row : nonNull(friendMapper.incomingRequests(userId))) {
      incoming.add(userRow(row));
    }
    ArrayNode outgoing = result.putArray("outgoing");
    for (FriendUser row : nonNull(friendMapper.outgoingRequests(userId))) {
      outgoing.add(userRow(row));
    }
    ArrayNode invites = result.putArray("invites");
    for (Invite row : nonNull(friendMapper.invites(userId))) {
      invites.add(inviteRow(row));
    }
    ArrayNode sent = result.putArray("sentInvites");
    for (SentInvite row : nonNull(friendMapper.sentInvites(userId))) {
      sent.add(sentInviteRow(row));
    }
    ObjectNode summary = result.putObject("summary");
    summary.put("incomingRequests", friendMapper.requestCountTo(userId))
        .put("invites", friendMapper.inviteCountTo(userId))
        .put("pending", friendMapper.requestCountFrom(userId));
    return result;
  }

  /** 批量推断好友联机活动状态：IN_MATCH &gt; IN_QUEUE &gt; IN_ROOM &gt; IDLE（3 条 IN 查询）。 */
  private Map<Long, String> presence(List<Long> ids) {
    Map<Long, String> result = new HashMap<>();
    if (ids.isEmpty()) {
      return result;
    }
    LocalDateTime now = LocalDateTime.now(clock);
    Set<Long> inMatch = new HashSet<>(nonNull(friendMapper.presenceInMatch(ids,
        multiFreshSince(now))));
    Set<Long> inQueue = new HashSet<>(nonNull(friendMapper.presenceInQueue(ids,
        now.minusSeconds(settings.queueOfflineSeconds()))));
    Set<Long> inRoom = new HashSet<>(nonNull(friendMapper.presenceInRoom(ids,
        now.minusSeconds(settings.roomOfflineSeconds()))));
    for (Long id : ids) {
      if (inMatch.contains(id)) {
        result.put(id, FriendPresence.IN_MATCH.name());
      } else if (inQueue.contains(id)) {
        result.put(id, FriendPresence.IN_QUEUE.name());
      } else if (inRoom.contains(id)) {
        result.put(id, FriendPresence.IN_ROOM.name());
      } else {
        result.put(id, FriendPresence.IDLE.name());
      }
    }
    return result;
  }

  /** 多人对局阈值：idleHours=0 表示永不超时，用 1970 起点，与 LobbySessionService 同口径。 */
  private LocalDateTime multiFreshSince(LocalDateTime now) {
    int hours = settings.multiIdleHours();
    return hours <= 0 ? LocalDateTime.of(1970, 1, 1, 0, 0) : now.minusHours(hours);
  }

  private ObjectNode userRow(FriendUser row) {
    return object().put("userId", row.userId)
        .put("nickName", RoomPresenter.safeName(row.nickName))
        .put("avatar", row.avatar).put("createdAt", time(row.createdAt));
  }

  private ObjectNode inviteRow(Invite row) {
    return object().put("roomId", row.roomId).put("roomCode", RoomPresenter.safe(row.roomCode))
        .put("gameType", row.gameType).put("gameName", RoomPresenter.gameName(row.gameType))
        .put("fromUserId", row.fromUserId)
        .put("fromNickName", RoomPresenter.safeName(row.fromNickName))
        .put("fromAvatar", row.fromAvatar).put("createdAt", time(row.createdAt));
  }

  private ObjectNode sentInviteRow(SentInvite row) {
    return object().put("roomId", row.roomId).put("roomCode", RoomPresenter.safe(row.roomCode))
        .put("toUserId", row.toUserId)
        .put("toNickName", RoomPresenter.safeName(row.toNickName))
        .put("toAvatar", row.toAvatar).put("createdAt", time(row.createdAt));
  }

  private static String time(LocalDateTime value) {
    return value == null ? "" : value.toString();
  }

  /**
   * S-1/A-1：清理当前邀请人自己的失效邀请（房间已删或非 WAITING）。
   * 必须在主事务之外以独立自动提交执行：MySQL 默认 RR 下多表 DELETE 会对扫描/连接的行加共享锁，
   * 若在持有 {@code sys_user}+{@code game_room} 排他锁的事务内执行，并发邀请可能互相等待/死锁
   * 并阻塞无关房间/好友写入。清理失败只留待读路径过滤与 accept/reject 惰性清理，不得阻断本次邀请。
   */
  private void cleanupStaleInvites(long userId) {
    try {
      friendMapper.deleteStaleInvites(userId);
    } catch (RuntimeException ignored) {
      // best-effort：清理异常不影响邀请结果与状态码，残留行由读谓词过滤与接受/拒绝惰性清理。
    }
  }

  /**
   * F4：对方 id 是否指向真实存在的 sys_user 行（含停用/删除标志行）；仅决定是否对对方行执行
   * FOR UPDATE（不存在的主键不锁，避免 RR 主键间隙锁），锁后仍保留原可用性二次校验。
   * 常规入口在开启事务前调用，避免无锁 SELECT 先于行锁建立 RR 快照导致锁后普通读陈旧
   * （acceptInvite/rejectInvite 本就先做定位邀请人的无锁读，快照时点不受此调用影响）。
   */
  private boolean knownUser(long userId) {
    return userId > 0 && friendMapper.user(userId) != null;
  }

  /** F4：对方行存在时按升序锁双方；不存在/非法时只锁本人行，锁后仍保留原可用性二次校验。 */
  private LockedUsers lockPairOrSelf(long userId, long otherId, boolean otherKnown) {
    if (otherKnown) {
      return lockPair(userId, otherId);
    }
    return new LockedUsers(friendMapper.lockUser(userId), null);
  }

  /** 按 user_id 升序逐行锁定两行 sys_user（去重）；self 对应用户，other 对应另一方。 */
  private LockedUsers lockPair(long userId, long otherId) {
    if (userId == otherId) {
      User self = friendMapper.lockUser(userId);
      return new LockedUsers(self, self);
    }
    if (userId < otherId) {
      User self = friendMapper.lockUser(userId);
      User other = friendMapper.lockUser(otherId);
      return new LockedUsers(self, other);
    }
    User other = friendMapper.lockUser(otherId);
    User self = friendMapper.lockUser(userId);
    return new LockedUsers(self, other);
  }

  private static boolean available(User row) {
    return row != null && "0".equals(row.status) && "0".equals(row.delFlag);
  }

  private static long targetOf(FriendTarget input) {
    require(input != null && input.userId() != null, 400, "请求参数或动作格式不符合契约");
    return input.userId();
  }

  private static String roomKey(String roomId) {
    return roomId == null ? "" : roomId;
  }

  /** LIKE 字面量转义：先转义转义符本身，再转义通配符（SQL 侧 ESCAPE '!'）。 */
  private static String escapeLike(String value) {
    return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }

  /** 纯数字 1..19 位尝试解析为精确 user_id；溢出或超长只按昵称模糊匹配（不 500）。 */
  private static Long exactId(String keyword) {
    if (!keyword.matches("\\d{1,19}")) {
      return null;
    }
    try {
      return Long.parseLong(keyword);
    } catch (NumberFormatException overflow) {
      return null;
    }
  }

  private static <T> List<T> nonNull(List<T> rows) {
    return rows == null ? List.of() : rows;
  }

  /** 事务回调返回异常对象时，先提交清理写入再抛出，保证失效邀请/申请的删除与错误响应同时成立。 */
  private static ObjectNode unwrap(Object result) {
    if (result instanceof GameException failure) {
      throw failure;
    }
    return (ObjectNode) result;
  }

  private record LockedUsers(User self, User other) {}

  /** 内部控制异常：锁后当前读发现邀请已被换人重发，需回滚并按新邀请人重试（不对外暴露）。 */
  private static final class InviteReplacedException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private static final InviteReplacedException INSTANCE = new InviteReplacedException();

    private InviteReplacedException() {
      super("invite replaced");
    }
  }
}
