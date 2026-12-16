package com.qiluo.system.game.mapper;

import com.qiluo.system.game.domain.FriendRows.FriendUser;
import com.qiluo.system.game.domain.FriendRows.Invite;
import com.qiluo.system.game.domain.FriendRows.InviteTarget;
import com.qiluo.system.game.domain.FriendRows.SentInvite;
import com.qiluo.system.game.domain.FriendRows.User;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 好友关系、待处理好友申请与房间邀请的持久化入口。
 *
 * <p>全部语句使用固定表名与 {@code #{}} 绑定参数，列名显式列出，下划线列由 XML 的显式 resultMap
 * 映射（生产环境未开启驼峰转换）。时间由 Java 传入 UTC 值，不使用数据库 {@code NOW()}/
 * {@code CURDATE()}；行锁按 {@code sys_user.user_id} 升序逐行加锁，锁序由服务层保证。
 */
@Mapper
public interface FriendMapper {
  /** 逐行行锁：返回含停用/删除行的完整可用性字段，不存在返回 null。 */
  User lockUser(@Param("userId") long userId);

  /** 用户展示与可用性信息（不加锁）。 */
  User user(@Param("userId") long userId);

  List<FriendUser> friends(@Param("me") long me);

  int friendExists(@Param("userId") long userId, @Param("friendId") long friendId);

  int friendCount(@Param("userId") long userId);

  int insertFriend(@Param("userId") long userId, @Param("friendId") long friendId,
      @Param("now") LocalDateTime now);

  int deleteFriend(@Param("userId") long userId, @Param("friendId") long friendId);

  /** 收到的待处理申请（申请人账号须可用），申请时间倒序，LIMIT 100。 */
  List<FriendUser> incomingRequests(@Param("me") long me);

  /** 我发出的待处理申请（被申请人账号须可用），申请时间倒序，LIMIT 100。 */
  List<FriendUser> outgoingRequests(@Param("me") long me);

  /** 有效收到申请数（申请人账号可用），红点口径。 */
  int requestCountTo(@Param("me") long me);

  /** 有效发出申请数（被申请人账号可用），{@code summary.pending} 口径。 */
  int requestCountFrom(@Param("me") long me);

  int requestExists(@Param("from") long from, @Param("to") long to);

  int insertRequest(@Param("from") long from, @Param("to") long to,
      @Param("now") LocalDateTime now);

  int deleteRequest(@Param("from") long from, @Param("to") long to);

  /** 双向删除一对用户之间的待处理申请（同意好友 / 清理无效账号遗留）。 */
  int deleteRequestsBetween(@Param("a") long a, @Param("b") long b);

  /**
   * 搜索玩家：昵称模糊（pattern 已在服务层按 {@code !} 转义）+ 纯数字精确 user_id 优先，
   * 排除自己与停用/删除账号，LIMIT 21 供服务层判定截断。
   */
  List<FriendUser> searchPlayers(@Param("me") long me, @Param("pattern") String pattern,
      @Param("exactId") Long exactId);

  /** 搜索结果关系批量判定：已是好友。 */
  List<Long> friendIdsAmong(@Param("me") long me, @Param("ids") List<Long> ids);

  /** 搜索结果关系批量判定：我已向对方发出申请。 */
  List<Long> outgoingRequestIds(@Param("me") long me, @Param("ids") List<Long> ids);

  /** 搜索结果关系批量判定：对方向我发出申请。 */
  List<Long> incomingRequestIds(@Param("me") long me, @Param("ids") List<Long> ids);

  /** 进行中的多人对局用户（PLAYING 且 arena=MULTI 且对局在续期阈值内）。 */
  List<Long> presenceInMatch(@Param("ids") List<Long> ids, @Param("since") LocalDateTime since);

  /** 队列在场用户（last_seen 在阈值内）。 */
  List<Long> presenceInQueue(@Param("ids") List<Long> ids, @Param("since") LocalDateTime since);

  /** 房间在场用户（WAITING/COUNTDOWN 且 last_seen 在阈值内）。 */
  List<Long> presenceInRoom(@Param("ids") List<Long> ids, @Param("since") LocalDateTime since);

  /** 有效收到的房间邀请（房间 WAITING 未满、双方可用且仍为好友），时间倒序，LIMIT 100。 */
  List<Invite> invites(@Param("me") long me);

  /** 有效发出的房间邀请，时间倒序，LIMIT 100。 */
  List<SentInvite> sentInvites(@Param("me") long me);

  /** 有效收到邀请数，红点口径。 */
  int inviteCountTo(@Param("me") long me);

  /** 有效发出邀请数，发送上限与 {@code sentInvites} 同谓词。 */
  int inviteCountFrom(@Param("me") long me);

  /** 按 (room_id,to_user_id) 定位唯一邀请行（唯一键约束保证至多一条）。 */
  InviteTarget inviteTarget(@Param("roomId") String roomId, @Param("to") long to);

  /**
   * 加锁当前读邀请行（{@code FOR UPDATE}），锁序 {@code sys_user → game_room → invite}；
   * RR 隔离下锁后复核必须用当前读，避免无锁读旧快照误判（F3）。不存在返回 null。
   */
  InviteTarget lockInvite(@Param("roomId") String roomId, @Param("to") long to);

  /**
   * 清理指定邀请人发出的失效邀请（所在房间已删或非 WAITING）。
   * 只连接 {@code game_room}，不触及 {@code sys_user}/{@code game_friend}，也不在持有行锁的事务内执行（S-1/A-1）；
   * 对方停用/非好友的失效行由列表谓词过滤与 accept/reject 惰性清理。
   */
  int deleteStaleInvites(@Param("owner") long ownerUserId);

  /** 插入邀请并回填自增主键；同 (room_id,to_user_id) 冲突由唯一键抛出。 */
  int insertInvite(InviteTarget row);

  /** 按 (room_id,to_user_id) 删除（接受/拒绝/房主撤回）。 */
  int deleteInvite(@Param("roomId") String roomId, @Param("to") long to);

  /** 按 (room_id,from_user_id,to_user_id) 删除（邀请人撤回）。 */
  int deleteInviteBySender(@Param("roomId") String roomId, @Param("from") long from,
      @Param("to") long to);

  /** 双向删除两个用户互发的房间邀请（删除好友时清理）。 */
  int deleteInvitesBetween(@Param("a") long a, @Param("b") long b);
}
