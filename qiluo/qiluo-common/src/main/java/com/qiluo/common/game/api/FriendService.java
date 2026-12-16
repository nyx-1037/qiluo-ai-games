package com.qiluo.common.game.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.LobbyContracts.FriendTarget;

/**
 * 好友关系、好友申请与房间邀请的应用服务契约。
 *
 * <p>首位参数恒为认证用户；实现方必须按 userId 校验归属与当事人身份，非当事人一律 404
 * （不泄露关系、申请、邀请或房间是否存在）。返回值必须是可直接下发的 JSON 对象，字段名与
 * {@code LobbyContracts} 的好友 DTO、{@code types/lobby.ts} 逐字一致；时间一律 ISO-8601 UTC
 * 字符串（{@code LocalDateTime.toString()}），{@code avatar} 允许 {@code null}。
 *
 * <p>错误码只允许既有集合：400 参数或目标不合法（不能添加自己、不能邀请自己、只能邀请好友、
 * 搜索关键词空或过长）；403 无权限或本人账号不可用；404 玩家/申请/邀请/房间不存在；
 * 409 已是好友、反向申请待处理、数量上限、房间已满/已开始、联机上下文占用、邀请已失效。
 * 好友写操作全局锁序：{@code sys_user}（按 user_id 升序逐行）→ {@code game_room} →
 * 关系/申请/邀请行；任何读请求都不得推进回合、创建 AI 任务或产生模型费用。
 */
public interface FriendService {

  /**
   * 好友总览：我的好友（带联机活动状态）、收到/发出的待处理申请、收到/发出的有效房间邀请与摘要。
   *
   * @return {@code {friends, incoming, outgoing, invites, sentInvites, summary}}
   */
  ObjectNode overview(long userId);

  /**
   * 红点计数：只统计有效项，对方账号停用/删除或邀请已失效的条目不计入。
   *
   * @return {@code {incomingRequests, invites, pending}}；{@code pending} 为我发出的有效待处理申请数
   */
  ObjectNode summary(long userId);

  /**
   * 搜索玩家：昵称模糊 + 纯数字 user_id 精确（精确命中排最前）；排除自己与停用/删除账号。
   *
   * @return {@code {items:[{userId,nickName,avatar,relation}], truncated}}；
   *     400 关键词为空或超过 {@code MAX_FRIEND_KEYWORD}
   */
  ObjectNode search(long userId, String keyword);

  /**
   * 发起好友申请；同向已存在幂等成功。
   *
   * @throws com.qiluo.common.game.GameException 400 不能添加自己为好友；404 玩家不存在或不可用；
   *     409 你们已经是好友、对方已向你发出申请、待处理申请已达上限
   */
  ObjectNode request(long userId, FriendTarget input);

  /**
   * 同意好友申请：单事务内成对写好友关系并删除双向待处理申请。
   *
   * @throws com.qiluo.common.game.GameException 404 申请不存在或已处理、玩家不存在或不可用；
   *     409 好友数量已达上限
   */
  ObjectNode accept(long userId, long requesterId);

  /** 拒绝好友申请：删除待处理申请，不通知申请人。404 申请不存在或已处理。 */
  ObjectNode reject(long userId, long requesterId);

  /** 撤回我发出的待处理申请。404 申请不存在或已处理。 */
  ObjectNode cancel(long userId, long targetId);

  /**
   * 删除好友：事务内删除双向关系、双向待处理申请与双方互发的房间邀请；不踢房、不中止在途对局。
   * 非好友幂等成功。
   */
  ObjectNode delete(long userId, long friendId);

  /**
   * 向好友发送房间邀请；调用方必须是该房间成员。同一 (房间, 被邀请人) 已存在邀请时幂等返回，
   * 不覆盖原邀请人；被邀请人忙碌（他房/匹配/对局中）不拒发，接受时强校验。
   *
   * @throws com.qiluo.common.game.GameException 400 不能邀请自己、只能邀请好友；404 房间不存在
   *     （含非成员）、玩家不存在或不可用；409 对方已在房间中、房间已满、房间已开始、待处理邀请已达上限
   */
  ObjectNode invite(long userId, String roomId, FriendTarget input);

  /**
   * 撤回邀请：仅邀请人或房主可撤回；无权或不存在一律 404 邀请不存在或已失效。
   */
  ObjectNode cancelInvite(long userId, String roomId, long inviteeId);

  /**
   * 接受邀请并加入房间：复用房间加入语义（座位分配、新成员加入重置准备）。
   *
   * @return RoomView；404 邀请不存在或已失效、房间不存在；409 邀请已失效、房间已满、
   *     这间房间已经开局或已在其他联机上下文（占用时邀请保留）
   */
  ObjectNode acceptInvite(long userId, String roomId);

  /**
   * 拒绝邀请：删除待处理邀请；邀请已失效同样清理并 404。
   *
   * @return FriendOverview；404 邀请不存在或已失效
   */
  ObjectNode rejectInvite(long userId, String roomId);
}
