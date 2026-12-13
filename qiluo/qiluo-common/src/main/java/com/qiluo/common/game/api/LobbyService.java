package com.qiluo.common.game.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.LobbyContracts.AiFill;
import com.qiluo.common.game.LobbyContracts.CreateRoom;
import com.qiluo.common.game.LobbyContracts.JoinRoom;
import com.qiluo.common.game.LobbyContracts.QueueRequest;
import com.qiluo.common.game.LobbyContracts.Ready;

/**
 * 联机大厅、房间与匹配的应用服务契约。
 *
 * <p>首位参数恒为认证用户；实现方必须按 userId 校验归属，非成员一律 404（不泄露房间是否存在）。
 * 返回值必须是可直接下发的 JSON 对象，命名与 {@code LobbyContracts} 的枚举逐字一致；
 * 时间戳一律 ISO-8601 UTC 字符串，时长一律毫秒整数。
 *
 * <p>错误码只允许既有集合：400 参数或人数/变体不合法、游戏未开放联机；403 无权限（如非房主改
 * AI 补位）；404 房间或对局不存在、无权访问；409 已在房间/队列/多人对局中、已满、已开局、
 * 开局条件不满足、取消前已配对。
 *
 * <p>轮询约定：{@code rooms}/{@code room}/{@code queue} 同时充当在场心跳，请求带 hidden 标记；
 * 不另设心跳接口。任何读请求都不得推进回合、创建任务或产生模型费用。
 */
public interface LobbyService {

  /**
   * 公开房间列表。只列 PUBLIC、WAITING 或 COUNTDOWN、且至少有一名在场成员的房间；
   * 按 {@code create_time} 升序（轮询时行不跳动）。{@code gameType} 为空表示全部频道。
   *
   * @return {@code {total, page, pageSize, rows:[RoomSummary]}}
   */
  ObjectNode rooms(long userId, String gameType, int page, int pageSize);

  /**
   * 我的联机上下文，用于刷新后恢复大厅状态。
   *
   * @return {@code {room: RoomView|null, queue: QueueView|null, liveMatch: SessionSummary|null, lastRoom: object|null}}
   *     三者互斥；都没有时三个字段分别为 null。
   */
  ObjectNode me(long userId);

  /**
   * 创建房间。房主席位号固定为房间内最早加入的成员序号；房间号由服务端生成并在唯一键冲突时重试。
   *
   * @return RoomView；400 游戏未开放联机/人数或变体不合法；409 你已在房间、队列或多人对局中
   */
  ObjectNode createRoom(long userId, CreateRoom input);

  /**
   * 凭房间号加入。加入是“新成员加入”，因此重置其他成员（不含房主）的准备并广播原因。
   *
   * @return RoomView；400 房间号格式由严格解析拦截；404 房间不存在或已解散；
   *     409 已满、已开局、你已在别处
   */
  ObjectNode joinRoom(long userId, JoinRoom input);

  /**
   * 房间详情，同时刷新请求者的在场时间。非成员返回 404，且 {@code reason} 区分
   * {@code NOT_FOUND}/{@code REMOVED}/{@code EXCLUDED}（离线被移出、开局时未准备或离线）。
   *
   * @param hidden 页面当前是否不可见（{@code hidden=1}），只影响在场心跳的判定强度
   * @return RoomView
   */
  ObjectNode room(long userId, String roomId, boolean hidden);

  /** 准备开关；房主恒视为已准备，对房主提交视为幂等成功并返回当前 RoomView。 */
  ObjectNode ready(long userId, String roomId, Ready input);

  /** 房主切换 AI 补位；非房主 403，非等待中的房间 409。 */
  ObjectNode aiFill(long userId, String roomId, AiFill input);

  /**
   * 离开房间。房主离开触发房主转移（最早加入的在场成员）或房间解散；COUNTDOWN 房间的离开
   * 取消自动开局。
   *
   * @return {@code {status:"LEFT", roomDeleted:boolean, hostTransferred:boolean}}
   */
  ObjectNode leaveRoom(long userId, String roomId);

  /**
   * 房主开局。只带入“在场且已准备”的成员（房主恒算已准备），空位在 {@code aiFill} 开启时由
   * 本地策略 AI 补齐。幂等键由服务端生成（{@code room-start:<roomId>}），重复调用返回同一对局号。
   *
   * @return {@code {matchId: string}}
   * @throws com.qiluo.common.game.GameException 403 非房主；409 人数不足或状态已变化（带原因）
   */
  ObjectNode start(long userId, String roomId);

  /** 房主取消自动开局倒计时，房间回到 WAITING；非倒计时状态幂等返回当前 RoomView。 */
  ObjectNode cancelStart(long userId, String roomId);

  /**
   * 入队。每次调用触发一次配对尝试；成功后在同一事务内创建房间（房主为锚点）并进入倒计时。
   *
   * @return {@code {status:"QUEUED"|"MATCHED", queue: QueueView|null, room: RoomView|null}}
   * @throws com.qiluo.common.game.GameException 409 你已在房间、队列或多人对局中
   */
  ObjectNode enqueue(long userId, QueueRequest input);

  /**
   * 队列心跳：刷新在场、尝试配对。后台中的排队者不参与配对但仍保留在队列。
   *
   * @return QUEUED 时 {@code {status, waitedMs, poolSize, gameType, variant, players}}；
   *     已配对的同一响应改为 {@code {status:"MATCHED", room: RoomView}}
   */
  ObjectNode queue(long userId, boolean hidden);

  /**
   * 取消匹配（幂等）。与配对并发时以服务端先后为准：已配对则不会取消，而是返回房间。
   *
   * @return {@code {status:"CANCELLED"}} 或 {@code {status:"MATCHED", room: RoomView}}
   */
  ObjectNode cancelQueue(long userId);
}
