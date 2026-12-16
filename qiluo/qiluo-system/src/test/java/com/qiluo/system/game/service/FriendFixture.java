package com.qiluo.system.game.service;

import static org.mockito.Mockito.mock;

import com.qiluo.system.game.domain.FriendRows.FriendUser;
import com.qiluo.system.game.domain.FriendRows.Invite;
import com.qiluo.system.game.domain.FriendRows.InviteTarget;
import com.qiluo.system.game.domain.FriendRows.SentInvite;
import com.qiluo.system.game.domain.FriendRows.User;
import com.qiluo.system.game.domain.LobbyRows.Queue;
import com.qiluo.system.game.domain.LobbyRows.Room;
import com.qiluo.system.game.lobby.FriendServiceImpl;
import com.qiluo.system.game.mapper.FriendMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.dao.DuplicateKeyException;

/**
 * 好友服务测试基座：纯内存好友/申请/邀请表 + 复用 LobbyFixture 的房间、队列与事务替身；
 * 不启动应用、不连接 MySQL/Redis。SQL 语义（JOIN 过滤、排序、LIMIT）在此按契约逐条模拟。
 */
class FriendFixture {
  final LobbyFixture lobby = new LobbyFixture();
  /** sys_user 模型：含停用/删除标志，供 lockUser 与查询过滤使用。 */
  final Map<Long, User> sysUsers = new LinkedHashMap<>();
  /** user_id -> (friend_id -> create_time)：好友关系双向各一行。 */
  final Map<Long, Map<Long, LocalDateTime>> friendRows = new LinkedHashMap<>();
  /** from_user_id -> (to_user_id -> create_time)：待处理申请。 */
  final Map<Long, Map<Long, LocalDateTime>> requestRows = new LinkedHashMap<>();
  /** 待处理邀请；插入时校验 (room_id,to_user_id) 唯一，模拟 uk_room_invite_target。 */
  final List<InviteTarget> inviteRows = new ArrayList<>();
  /** 模拟 game_match_player + game_match：用户 -> 进行中 MULTI 对局的 update_time。 */
  final Map<Long, LocalDateTime> multiPresence = new HashMap<>();
  final AtomicLong inviteIds = new AtomicLong();
  /** 测试观测：deleteStaleInvites 调用次数与是否曾在事务内被调用（S-1 要求必须在事务外）。 */
  int staleCleanupCalls;
  boolean staleCleanupInTx;
  /** 测试开关：为 true 时 deleteStaleInvites 抛出异常，用于验证 best-effort 清理失败不阻断邀请。 */
  boolean failStaleCleanup;

  final FriendMapper mapper = mock(FriendMapper.class, this::invoke);
  final FriendServiceImpl service = new FriendServiceImpl(mapper, lobby.mapper,
      lobby.roomsService, lobby.settings, lobby.clock, lobby.tx);

  User user(long id, String name) {
    User row = new User();
    row.userId = id;
    row.status = "0";
    row.delFlag = "0";
    row.nickName = name;
    row.avatar = "avatar-" + id;
    sysUsers.put(id, row);
    if (!lobby.users.containsKey(id)) {
      lobby.user(id, name);
    }
    return row;
  }

  void disable(long id) {
    sysUsers.get(id).status = "1";
  }

  void markDeleted(long id) {
    sysUsers.get(id).delFlag = "2";
  }

  void remove(long id) {
    sysUsers.remove(id);
  }

  void beFriends(long a, long b) {
    beFriends(a, b, LocalDateTime.now(lobby.clock));
  }

  void beFriends(long a, long b, LocalDateTime at) {
    friendRows.computeIfAbsent(a, key -> new LinkedHashMap<>()).put(b, at);
    friendRows.computeIfAbsent(b, key -> new LinkedHashMap<>()).put(a, at);
  }

  void request(long from, long to) {
    requestRows.computeIfAbsent(from, key -> new LinkedHashMap<>())
        .put(to, LocalDateTime.now(lobby.clock));
  }

  InviteTarget invite(String roomId, long from, long to) {
    InviteTarget row = new InviteTarget();
    row.roomId = roomId;
    row.fromUserId = from;
    row.toUserId = to;
    row.createTime = LocalDateTime.now(lobby.clock);
    row.updateTime = row.createTime;
    row.id = inviteIds.incrementAndGet();
    inviteRows.add(row);
    return row;
  }

  void inMulti(long userId) {
    multiPresence.put(userId, LocalDateTime.now(lobby.clock));
  }

  int requestCount() {
    int count = 0;
    for (Map<Long, LocalDateTime> rows : requestRows.values()) {
      count += rows.size();
    }
    return count;
  }

  private Object invoke(InvocationOnMock call) throws Throwable {
    Object[] a = call.getArguments();
    switch (call.getMethod().getName()) {
      case "lockUser":
      case "user":
        return copyUser(sysUsers.get(((Number) a[0]).longValue()));
      case "friends":
        return friendList(((Number) a[0]).longValue());
      case "friendExists":
        return exists(friendRows, ((Number) a[0]).longValue(), ((Number) a[1]).longValue())
            ? 1 : 0;
      case "friendCount":
        return friendRows.getOrDefault(((Number) a[0]).longValue(), Map.of()).size();
      case "insertFriend": {
        long userId = ((Number) a[0]).longValue();
        long friendId = ((Number) a[1]).longValue();
        Map<Long, LocalDateTime> rows =
            friendRows.computeIfAbsent(userId, key -> new LinkedHashMap<>());
        if (rows.containsKey(friendId)) {
          throw new DuplicateKeyException("PRIMARY");
        }
        rows.put(friendId, (LocalDateTime) a[2]);
        return 1;
      }
      case "deleteFriend": {
        Map<Long, LocalDateTime> rows = friendRows.get(((Number) a[0]).longValue());
        return rows != null && rows.remove(((Number) a[1]).longValue()) != null ? 1 : 0;
      }
      case "incomingRequests":
        return requestList(((Number) a[0]).longValue(), true);
      case "outgoingRequests":
        return requestList(((Number) a[0]).longValue(), false);
      case "requestCountTo":
        return validRequestCount(((Number) a[0]).longValue(), true);
      case "requestCountFrom":
        return validRequestCount(((Number) a[0]).longValue(), false);
      case "requestExists":
        return exists(requestRows, ((Number) a[0]).longValue(), ((Number) a[1]).longValue())
            ? 1 : 0;
      case "insertRequest": {
        long from = ((Number) a[0]).longValue();
        long to = ((Number) a[1]).longValue();
        Map<Long, LocalDateTime> rows =
            requestRows.computeIfAbsent(from, key -> new LinkedHashMap<>());
        if (rows.containsKey(to)) {
          throw new DuplicateKeyException("PRIMARY");
        }
        rows.put(to, (LocalDateTime) a[2]);
        return 1;
      }
      case "deleteRequest":
        return removeRequest(((Number) a[0]).longValue(), ((Number) a[1]).longValue());
      case "deleteRequestsBetween": {
        long x = ((Number) a[0]).longValue();
        long y = ((Number) a[1]).longValue();
        int removed = removeRequest(x, y);
        if (x != y) {
          removed += removeRequest(y, x);
        }
        return removed;
      }
      case "searchPlayers":
        return search(((Number) a[0]).longValue(), (String) a[1], (Long) a[2]);
      case "friendIdsAmong":
        return relationIds(friendRows, ((Number) a[0]).longValue(), ids(a[1]));
      case "outgoingRequestIds":
        return relationIds(requestRows, ((Number) a[0]).longValue(), ids(a[1]));
      case "incomingRequestIds":
        return incomingRelationIds(((Number) a[0]).longValue(), ids(a[1]));
      case "presenceInMatch":
        return presenceInMatch(ids(a[0]), (LocalDateTime) a[1]);
      case "presenceInQueue":
        return presenceInQueue(ids(a[0]), (LocalDateTime) a[1]);
      case "presenceInRoom":
        return presenceInRoom(ids(a[0]), (LocalDateTime) a[1]);
      case "invites":
        return incomingInviteList(((Number) a[0]).longValue());
      case "sentInvites":
        return sentInviteList(((Number) a[0]).longValue());
      case "inviteCountTo":
        return validInviteCount(((Number) a[0]).longValue(), true);
      case "inviteCountFrom":
        return validInviteCount(((Number) a[0]).longValue(), false);
      case "inviteTarget":
      case "lockInvite":
        return copyInvite(findInvite((String) a[0], ((Number) a[1]).longValue()));
      case "deleteStaleInvites": {
        long owner = ((Number) a[0]).longValue();
        staleCleanupCalls++;
        if (org.springframework.transaction.support.TransactionSynchronizationManager
            .isActualTransactionActive()) {
          staleCleanupInTx = true;
        }
        if (failStaleCleanup) {
          throw new IllegalStateException("stale cleanup failed");
        }
        // 新语义：仅清理该邀请人发出的、所在房间已删或非 WAITING 的邀请（不判定好友/账号/房间是否已满）。
        int before = inviteRows.size();
        inviteRows.removeIf(row -> row.fromUserId == owner && staleInvite(row));
        return before - inviteRows.size();
      }
      case "insertInvite": {
        InviteTarget row = (InviteTarget) a[0];
        if (findInvite(row.roomId, row.toUserId) != null) {
          throw new DuplicateKeyException("uk_room_invite_target");
        }
        InviteTarget saved = copyInvite(row);
        saved.id = inviteIds.incrementAndGet();
        inviteRows.add(saved);
        row.id = saved.id;
        return 1;
      }
      case "deleteInvite": {
        String roomId = (String) a[0];
        long to = ((Number) a[1]).longValue();
        return inviteRows.removeIf(row -> row.roomId.equals(roomId) && row.toUserId == to) ? 1 : 0;
      }
      case "deleteInviteBySender": {
        String roomId = (String) a[0];
        long from = ((Number) a[1]).longValue();
        long to = ((Number) a[2]).longValue();
        return inviteRows.removeIf(row -> row.roomId.equals(roomId)
            && row.fromUserId == from && row.toUserId == to) ? 1 : 0;
      }
      case "deleteInvitesBetween": {
        long x = ((Number) a[0]).longValue();
        long y = ((Number) a[1]).longValue();
        return inviteRows.removeIf(row -> (row.fromUserId == x && row.toUserId == y)
            || (row.fromUserId == y && row.toUserId == x)) ? 1 : 0;
      }
      default:
        return org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
    }
  }

  private List<FriendUser> friendList(long me) {
    List<FriendUser> result = new ArrayList<>();
    for (Map.Entry<Long, LocalDateTime> entry
        : friendRows.getOrDefault(me, Map.of()).entrySet()) {
      User other = sysUsers.get(entry.getKey());
      if (!available(other)) {
        continue;
      }
      result.add(friendUser(other, entry.getValue()));
    }
    result.sort(Comparator.comparing((FriendUser row) -> row.createdAt).reversed()
        .thenComparingLong(row -> row.userId));
    return limit(result, 200);
  }

  private List<FriendUser> requestList(long me, boolean incoming) {
    List<FriendUser> result = new ArrayList<>();
    if (incoming) {
      for (Map.Entry<Long, Map<Long, LocalDateTime>> outer : requestRows.entrySet()) {
        LocalDateTime at = outer.getValue().get(me);
        User from = sysUsers.get(outer.getKey());
        if (at == null || !available(from)) {
          continue;
        }
        result.add(friendUser(from, at));
      }
    } else {
      for (Map.Entry<Long, LocalDateTime> entry
          : requestRows.getOrDefault(me, Map.of()).entrySet()) {
        User to = sysUsers.get(entry.getKey());
        if (!available(to)) {
          continue;
        }
        result.add(friendUser(to, entry.getValue()));
      }
    }
    result.sort(Comparator.comparing((FriendUser row) -> row.createdAt).reversed()
        .thenComparingLong(row -> row.userId));
    return limit(result, 100);
  }

  private int validRequestCount(long me, boolean incoming) {
    int count = 0;
    if (incoming) {
      for (Map.Entry<Long, Map<Long, LocalDateTime>> outer : requestRows.entrySet()) {
        if (outer.getValue().containsKey(me) && available(sysUsers.get(outer.getKey()))) {
          count++;
        }
      }
    } else {
      for (Long to : requestRows.getOrDefault(me, Map.of()).keySet()) {
        if (available(sysUsers.get(to))) {
          count++;
        }
      }
    }
    return count;
  }

  private List<FriendUser> search(long me, String pattern, Long exactId) {
    String literal = unescape(pattern);
    List<FriendUser> result = new ArrayList<>();
    for (User user : sysUsers.values()) {
      if (!available(user) || user.userId == me) {
        continue;
      }
      boolean idHit = exactId != null && user.userId == exactId;
      boolean nameHit = literal.isEmpty() || (user.nickName != null && user.nickName.contains(literal));
      if (idHit || nameHit) {
        FriendUser row = new FriendUser();
        row.userId = user.userId;
        row.nickName = user.nickName;
        row.avatar = user.avatar;
        result.add(row);
      }
    }
    result.sort(Comparator
        .comparingInt((FriendUser row) -> exactId != null && row.userId == exactId ? 1 : 0)
        .reversed().thenComparingLong(row -> row.userId));
    return limit(result, 21);
  }

  private List<Long> relationIds(Map<Long, Map<Long, LocalDateTime>> rows, long owner,
      List<Long> ids) {
    Map<Long, LocalDateTime> mine = rows.getOrDefault(owner, Map.of());
    List<Long> result = new ArrayList<>();
    for (Long id : ids) {
      if (mine.containsKey(id)) {
        result.add(id);
      }
    }
    return result;
  }

  private List<Long> incomingRelationIds(long me, List<Long> ids) {
    List<Long> result = new ArrayList<>();
    for (Long id : ids) {
      if (requestRows.getOrDefault(id, Map.of()).containsKey(me)) {
        result.add(id);
      }
    }
    return result;
  }

  private List<Long> presenceInMatch(List<Long> ids, LocalDateTime since) {
    List<Long> result = new ArrayList<>();
    for (Long id : ids) {
      LocalDateTime at = multiPresence.get(id);
      if (at != null && !at.isBefore(since)) {
        result.add(id);
      }
    }
    return result;
  }

  private List<Long> presenceInQueue(List<Long> ids, LocalDateTime since) {
    List<Long> result = new ArrayList<>();
    for (Long id : ids) {
      Queue queue = lobby.queues.get(id);
      if (queue != null && queue.lastSeen != null && !queue.lastSeen.isBefore(since)) {
        result.add(id);
      }
    }
    return result;
  }

  private List<Long> presenceInRoom(List<Long> ids, LocalDateTime since) {
    List<Long> result = new ArrayList<>();
    for (Long id : ids) {
      boolean present = lobby.members.stream().anyMatch(member -> member.userId == id
          && member.lastSeen != null && !member.lastSeen.isBefore(since)
          && activeRoom(member.roomId));
      if (present) {
        result.add(id);
      }
    }
    return result;
  }

  private boolean activeRoom(String roomId) {
    Room room = lobby.rooms.get(roomId);
    return room != null && ("WAITING".equals(room.status) || "COUNTDOWN".equals(room.status));
  }

  private List<Invite> incomingInviteList(long me) {
    List<Invite> result = new ArrayList<>();
    for (InviteTarget row : inviteRows) {
      if (row.toUserId != me || !validInvite(row)) {
        continue;
      }
      Room room = lobby.rooms.get(row.roomId);
      User from = sysUsers.get(row.fromUserId);
      Invite invite = new Invite();
      invite.id = row.id;
      invite.roomId = row.roomId;
      invite.roomCode = room.code;
      invite.gameType = room.gameType;
      invite.fromUserId = row.fromUserId;
      invite.fromNickName = from.nickName;
      invite.fromAvatar = from.avatar;
      invite.createdAt = row.createTime;
      result.add(invite);
    }
    result.sort(Comparator.comparing((Invite row) -> row.createdAt).reversed()
        .thenComparingLong(row -> row.id));
    return limit(result, 100);
  }

  private List<SentInvite> sentInviteList(long me) {
    List<SentInvite> result = new ArrayList<>();
    for (InviteTarget row : inviteRows) {
      if (row.fromUserId != me || !validInvite(row)) {
        continue;
      }
      Room room = lobby.rooms.get(row.roomId);
      User to = sysUsers.get(row.toUserId);
      SentInvite invite = new SentInvite();
      invite.id = row.id;
      invite.roomId = row.roomId;
      invite.roomCode = room.code;
      invite.toUserId = row.toUserId;
      invite.toNickName = to.nickName;
      invite.toAvatar = to.avatar;
      invite.createdAt = row.createTime;
      result.add(invite);
    }
    result.sort(Comparator.comparing((SentInvite row) -> row.createdAt).reversed()
        .thenComparingLong(row -> row.id));
    return limit(result, 100);
  }

  private int validInviteCount(long me, boolean incoming) {
    int count = 0;
    for (InviteTarget row : inviteRows) {
      if (!validInvite(row)) {
        continue;
      }
      if (incoming ? row.toUserId == me : row.fromUserId == me) {
        count++;
      }
    }
    return count;
  }

  private boolean validInvite(InviteTarget row) {
    User from = sysUsers.get(row.fromUserId);
    User to = sysUsers.get(row.toUserId);
    if (!available(from) || !available(to)) {
      return false;
    }
    if (!exists(friendRows, row.fromUserId, row.toUserId)) {
      return false;
    }
    Room room = lobby.rooms.get(row.roomId);
    if (room == null || !"WAITING".equals(room.status)) {
      return false;
    }
    long count = lobby.members.stream().filter(member -> member.roomId.equals(room.id)).count();
    return count < room.players;
  }

  /** deleteStaleInvites 替身谓词：仅房间已删或非 WAITING（与 FriendMapper.xml 的新条件逐项一致）。 */
  private boolean staleInvite(InviteTarget row) {
    Room room = lobby.rooms.get(row.roomId);
    return room == null || !"WAITING".equals(room.status);
  }

  private int removeRequest(long from, long to) {
    Map<Long, LocalDateTime> rows = requestRows.get(from);
    return rows != null && rows.remove(to) != null ? 1 : 0;
  }

  private InviteTarget findInvite(String roomId, long to) {
    for (InviteTarget row : inviteRows) {
      if (row.roomId.equals(roomId) && row.toUserId == to) {
        return row;
      }
    }
    return null;
  }

  private static boolean exists(Map<Long, Map<Long, LocalDateTime>> rows, long from, long to) {
    return rows.getOrDefault(from, Map.of()).containsKey(to);
  }

  private static boolean available(User row) {
    return row != null && "0".equals(row.status) && "0".equals(row.delFlag);
  }

  private static FriendUser friendUser(User user, LocalDateTime at) {
    FriendUser row = new FriendUser();
    row.userId = user.userId;
    row.nickName = user.nickName;
    row.avatar = user.avatar;
    row.createdAt = at;
    return row;
  }

  private static User copyUser(User row) {
    return row == null ? null : LobbyFixture.copy(row);
  }

  private static InviteTarget copyInvite(InviteTarget row) {
    return row == null ? null : LobbyFixture.copy(row);
  }

  private static List<Long> ids(Object value) {
    @SuppressWarnings("unchecked")
    List<Long> list = (List<Long>) value;
    return list;
  }

  private static <T> List<T> limit(List<T> rows, int max) {
    return rows.size() <= max ? rows : new ArrayList<>(rows.subList(0, max));
  }

  private static String unescape(String pattern) {
    StringBuilder out = new StringBuilder();
    for (int index = 0; index < pattern.length(); index++) {
      char current = pattern.charAt(index);
      if (current == '!' && index + 1 < pattern.length()) {
        out.append(pattern.charAt(++index));
      } else {
        out.append(current);
      }
    }
    return out.toString();
  }
}
