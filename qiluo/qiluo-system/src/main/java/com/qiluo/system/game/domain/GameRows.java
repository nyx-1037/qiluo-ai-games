package com.qiluo.system.game.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 固定表的持久化对象，严禁将这些完整载荷直接返回给客户端。 */
public final class GameRows {
  private GameRows() {}

  public static class Payload {
    public Long id;
    public long userId;
    public String matchId;
    public String payload;
    public String credential;
    public long version;
    public long seq;
    public String commandId;
    public LocalDateTime createTime;
    public LocalDateTime updateTime;
  }

  public static class Match {
    public String id;
    public long userId;
    public String commandId;
    public String gameType;
    public String status;
    public long version;
    public String payload;
    public LocalDateTime createTime;
    public LocalDateTime updateTime;
  }

  public static class Job {
    public String id;
    public String matchId;
    public long userId;
    public long version;
    /** 叙事任务无敌方席位，必须显式写 NULL。 */
    public Integer seat;
    /** DECISION / NARRATIVE，与用途内稳定请求键共同去重。 */
    public String kind;
    public String requestKey;
    public String phase;
    public String payload;
    public LocalDateTime leaseUntil;
    public LocalDateTime createTime;
    public LocalDateTime updateTime;
  }

  public static class Usage {
    public long userId;
    public LocalDate usageDate;
    public long calls;
    public long tokens;
  }

  /** 对局真人参与者；`outcome` 为空表示尚未结算。 */
  public static class Player {
    public Long id;
    public String matchId;
    public long userId;
    public int seat;
    public String outcome;
    public String endReason;
    public boolean rated;
    public Integer ratingDelta;
    public boolean leftEarly;
    public LocalDateTime createTime;
  }

  /** 玩家统计；人机场次在 ai_*，计分联机场次在 rated_*，两者不混算。 */
  public static class Stats {
    public String gameType;
    public long userId;
    public int rating;
    public int peakRating;
    public int ratedPlayed;
    public int ratedWins;
    public int ratedLosses;
    public int ratedDraws;
    public int aiPlayed;
    public int aiWins;
    public int aiLosses;
    public int aiDraws;
    public int aiUnfinished;
    public int streak;
    public int bestStreak;
    public LocalDateTime updateTime;
  }

  /** 天梯积分流水；每局每人一行，`pair_detail` 存成对明细 JSON，账本不接入清理。 */
  public static class RatingLog {
    public Long id;
    public String matchId;
    public long userId;
    public String gameType;
    public boolean scored;
    public String unscoredReason;
    public String side;
    public String outcome;
    public String endReason;
    public int ratingBefore;
    public int delta;
    public int ratingAfter;
    public boolean leftEarly;
    public String rule;
    public String pairDetail;
    public LocalDateTime createTime;
  }
}
