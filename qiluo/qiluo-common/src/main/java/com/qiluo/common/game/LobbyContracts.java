package com.qiluo.common.game;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 联机大厅、匹配、排行榜、对局历史与在线会话的输入契约。
 *
 * <p>身份只来自认证上下文，任何请求体都不得携带可信 {@code userId}。所有请求体必须是本类的
 * <b>直接嵌套</b>类型：{@code GameWebConfiguration} 的严格解析器只对外围类恰为
 * {@code GameContracts}、{@code AdventureContracts} 或本类的直接嵌套类生效；参数化类型
 * （{@code List<JoinRoom>} 等）不会走严格解析，因此不要用它们承载请求体。
 *
 * <p>约定：房间号是 6 位数字字符串（保留前导 0）；服务端时间一律 UTC；分页默认
 * {@value #DEFAULT_PAGE_SIZE} 条、上限 {@value #MAX_PAGE_SIZE} 条；枚举取值区分大小写，
 * 未知取值由严格解析或参数绑定直接拒绝（400）。
 */
public final class LobbyContracts {
  private LobbyContracts() {}

  /** 房间号位数；前导 0 必须保留，所以输入与输出都是字符串。 */
  public static final int ROOM_CODE_LENGTH = 6;
  /** 房间号精确匹配正则：服务端只生成 6 位数字，不做大小写、空格或分隔符容忍。 */
  public static final String ROOM_CODE_PATTERN = "\\d{6}";
  /** 目录最大桌面人数（狼人杀 8 人）；每个游戏的合法人数由 MultiplayerGames 裁决。 */
  public static final int MAX_PLAYERS = 8;
  /** 桌面人数下限；1 名真人 + AI 补位仍按“单人练习”走单人规则。 */
  public static final int MIN_PLAYERS = 2;
  public static final int DEFAULT_PAGE_SIZE = 20;
  public static final int MAX_PAGE_SIZE = 100;
  /** 历史搜索关键词上界，超出按参数错误拒绝，不做静默截断。 */
  public static final int MAX_KEYWORD_LENGTH = 64;
  /** 目录声明的变体编号白名单形状，与 {@code GameContracts.CreateMatch} 保持一致。 */
  public static final String VARIANT_PATTERN = "[a-zA-Z0-9_-]{0,16}";
  /** 单用户好友数量上限；同意好友时双方都不得超过，超限 409。 */
  public static final int MAX_FRIENDS = 200;
  /** 单用户待处理好友申请上限（发出与收到均受此约束），超限 409。 */
  public static final int MAX_PENDING_REQUESTS = 100;
  /** 单用户待处理房间邀请上限（发出与收到均受此约束），超限 409。 */
  public static final int MAX_PENDING_INVITES = 100;
  /** 搜索玩家结果上限；SQL 多取 1 条用于判定 {@code truncated}，不静默截断。 */
  public static final int MAX_SEARCH_RESULTS = 20;
  /** 搜索关键词长度上限（trim 后 1..64，否则 400）。 */
  public static final int MAX_FRIEND_KEYWORD = 64;

  /** 房间可见性。私有房间不进大厅列表，只能凭房间号加入；房间号即邀请凭证，不设密码。 */
  public enum Visibility { PUBLIC, PRIVATE }

  /** 房间状态；PLAYING 只表示“已开局并持有对局号”，对局结束即删房。 */
  public enum RoomStatus { WAITING, COUNTDOWN, PLAYING }

  /** 匹配状态；MATCHED 表示取消请求发现“取消前已配对成功”，需要带回房间。 */
  public enum QueueStatus { QUEUED, MATCHED }

  /** 对局模式；旧存档没有 arena 字段，一律视为 SOLO 且永不自动超时。 */
  public enum Arena { SOLO, MULTI }

  /** 数据库里对局行的状态，仅用于历史筛选；玩家可见语义由 outcome 与 endReason 表达。 */
  public enum MatchStatus { PLAYING, FINISHED, ABANDONED }

  /** 我的主结果；进行中为 null，未完成（放弃、超时、作废）统一为 UNFINISHED。 */
  public enum Outcome { WIN, LOSS, DRAW, UNFINISHED }

  /** 排行榜口径：RATED 天梯榜（积分），AI 人机榜（娱乐榜，对 AI 胜场）。 */
  public enum Board { RATED, AI }

  /** 席位控制状态；只描述“谁在操作这个席位”，永不携带 userId。 */
  public enum SeatControl { SELF, HUMAN, SYSTEM, AI }

  /** 我与他人的好友关系（搜索结果四态）；优先级 FRIEND > OUTGOING > INCOMING > NONE。 */
  public enum FriendRelation { NONE, FRIEND, OUTGOING, INCOMING }

  /** 好友联机活动状态；只由现有房间/队列/对局表推断，不代表是否登录，不新增心跳表。 */
  public enum FriendPresence { IDLE, IN_ROOM, IN_QUEUE, IN_MATCH }

  /** 终局原因码；视图与历史行同时给主结果，界面不靠文案推导。 */
  public enum EndReason {
    /** 正常终局（含平局、全员破产、AI 夺冠等引擎裁决）。 */
    NORMAL,
    /** 对手离场，留守方获胜。 */
    OPPONENT_LEFT,
    /** 我方离线超过阈值被判负。 */
    OFFLINE_LOSS,
    /** 本人主动退出对局（2 人局判负）。 */
    SELF_LEFT,
    /** 同一席位累计 3 次回合超时被代走，视同离开。 */
    TIMEOUT_LEFT,
    /** 双方同时离线超过阈值，中止且不计分。 */
    MUTUAL_OFFLINE,
    /** 全员离线超过阈值，作废且不计分。 */
    ALL_OFFLINE,
    /** 无走子超时（单人 14 天 / 多人 24 小时），未完成。 */
    IDLE_TIMEOUT,
    /** 主动放弃（SOLO 语义）。 */
    ABANDONED
  }

  /** 不计天梯分的原因码；与 {@link EndReason} 分开，避免“未完成”与“不计分”混为一谈。 */
  public enum UnratedReason {
    /** 只有 1 名真人（人机局、单人练习）。 */
    SINGLE_HUMAN,
    /** 有 2 名真人但没有跨阵营的真人对手（斗地主两名农民 + AI 地主）。 */
    NO_HUMAN_OPPONENT,
    /** 全员离线作废。 */
    ALL_OFFLINE_VOID,
    /** 超时未完成。 */
    TIMEOUT_UNFINISHED,
    /** 该对手对当日计分局已达上限（逐对跳过）。 */
    SAME_OPPONENT_CAP
  }

  /**
   * 创建房间。{@code players} 为空时取该游戏合法人数的最大值（房间容量可全用）。
   *
   * <p>建房天然受“一人一个联机上下文”唯一键保护：重复提交不会产生第二个房间，
   * 而是返回 409 并由前端用 {@code GET /game/lobby/me} 回到原房间，因此不需要 commandId。
   */
  public record CreateRoom(
      @NotNull GameContracts.GameType gameType,
      @NotNull Visibility visibility,
      @Min(MIN_PLAYERS) @Max(MAX_PLAYERS) Integer players,
      @Pattern(regexp = VARIANT_PATTERN) String variant,
      boolean aiFill) {}

  /** 凭 6 位房间号加入；公开与私有房间都接受房间号。 */
  public record JoinRoom(@NotBlank @Pattern(regexp = ROOM_CODE_PATTERN) String code) {}

  /** 准备开关：表示参加下一局；同状态重复提交幂等。 */
  public record Ready(boolean ready) {}

  /** 房主切换 AI 补位；成员只读。 */
  public record AiFill(boolean enabled) {}

  /**
   * 入队匹配。{@code players} 为空时取该游戏合法人数的最大值（与建房同一规则；前端必须显式提交用户选择）。
   * 池键是（游戏，变体，目标人数），服务端不做跨池合并。
   */
  public record QueueRequest(
      @NotNull GameContracts.GameType gameType,
      @Pattern(regexp = VARIANT_PATTERN) String variant,
      @Min(MIN_PLAYERS) @Max(MAX_PLAYERS) Integer players) {}

  /**
   * 好友目标：发起好友申请与发送房间邀请的请求体。
   *
   * <p>只承载目标 userId，身份仍只来自认证上下文；不做 {@code @Min}，≤0 与不存在同为 404，
   * 避免泄露账号是否存在。嵌套在本类内因此自动命中 {@code GameWebConfiguration} 的严格解析。
   */
  public record FriendTarget(@NotNull Long userId) {}
}
