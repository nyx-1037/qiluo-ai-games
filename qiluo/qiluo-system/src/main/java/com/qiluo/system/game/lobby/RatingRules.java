package com.qiluo.system.game.lobby;

/**
 * 天梯积分的规则常量（07b §A.1 / §F）。
 *
 * <p>这些值是规则定义，不是运维旋钮：改动会让历史积分的含义变化，必须升 {@link #RULE} 版本
 * 并公告，因此刻意不放进 {@code sys_config}。
 */
public final class RatingRules {
  private RatingRules() {}

  /** 规则版本，写入 {@code game_rating_log.rule}；与是否存在 {@code payload.arena} 无关。 */
  public static final String RULE = "elo-pair-k32-v1";

  /** 每局筹码上限；恒定 32，不设级期。 */
  public static final int K = 32;

  /** 积分刻度；积分差 400 时强方期望胜率约 91%。 */
  public static final int S = 400;

  /** 新号入场分；封闭零和系统里只作约定，上线后不得改。 */
  public static final int R0 = 1200;

  /** 积分下限；触底后不再扣分（唯一的非零和来源，流水记 floored）。 */
  public static final int R_MIN = 100;
}
