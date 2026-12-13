package com.qiluo.system.game.domain;

import java.time.LocalDateTime;

/** 大厅、房间、匹配、排行与历史表的持久化行对象；完整行只供服务端使用，不直接下发。 */
public final class LobbyRows {
  private LobbyRows() {}

  /** 房间行；列表查询额外带回房主展示名、成员数与在场标记。 */
  public static class Room {
    public String id;
    public String code;
    public String gameType;
    public String variant;
    public int players;
    public String visibility;
    public String status;
    public long hostUserId;
    public boolean aiFill;
    public String matchId;
    public LocalDateTime autoStartAt;
    public LocalDateTime createTime;
    public LocalDateTime updateTime;
    public int joined;
    public String hostName;
    public String hostAvatar;
  }

  /** 房间成员；seatNo 与契约同为 1 基，展示名来自 sys_user 且不含账号。 */
  public static class Member {
    public Long id;
    public String roomId;
    public long userId;
    public int seatNo;
    public boolean ready;
    public boolean hidden;
    public LocalDateTime joinedAt;
    public LocalDateTime lastSeen;
    public String name;
    public String avatar;
  }

  /** 匹配队列行；rating 是入队时的积分快照。 */
  public static class Queue {
    public long userId;
    public String gameType;
    public String variant;
    public int players;
    public int rating;
    public boolean hidden;
    public LocalDateTime enqueuedAt;
    public LocalDateTime lastSeen;
  }

  /** 统计行，同时承载天梯与人机口径。 */
  public static class Rank {
    public String gameType;
    public long userId;
    public int rating;
    public int ratedPlayed;
    public int ratedWins;
    public int ratedLosses;
    public int ratedDraws;
    public int aiPlayed;
    public int aiWins;
    public int aiLosses;
    public int aiDraws;
    public int aiUnfinished;
    public String name;
    public String avatar;
  }

  /** 用户展示白名单：昵称与头像。 */
  public static class Display {
    public long userId;
    public String name;
    public String avatar;
  }

  /**
   * 历史行。MULTI 的结算字段来自参与者行，SOLO 来自 payload 与积分流水；
   * 两套列同时取出，由服务层按 arena 选择，SQL 不做游戏分支。
   */
  public static class History {
    public String id;
    public String gameType;
    public String status;
    public String arena;
    public String source;
    public String variant;
    public LocalDateTime createTime;
    public LocalDateTime updateTime;
    public Integer mySeat;
    public Integer soloSeat;
    public String playerOutcome;
    public String playerEndReason;
    public Integer playerRated;
    public Integer playerRatingDelta;
    /** 多人行来自 game_match_player.left_early；单人行来自积分流水，无记录时为 false。 */
    public Integer playerLeftEarly;
    public Integer logLeftEarly;
    public String soloOutcome;
    public String soloEndReason;
    public String soloRated;
    public Integer soloRatingDelta;
    public Integer soloRatingAfter;
    public String soloUnratedReason;
    public Integer logScored;
    public String logUnscoredReason;
    public Integer logDelta;
    public Integer logRatingAfter;
    public Integer moveCount;
    public Integer seatCount;
    public Integer chapter;
    public String title;
  }

  /** 统计聚合行：game_rating_log 的联机桶与人机行分别查询后按游戏合并。 */
  public static class Bucket {
    public String gameType;
    public int aiPlayed;
    public int aiWins;
    public int aiLosses;
    public int aiDraws;
    public int aiUnfinished;
    public int multiPlayed;
    public int multiWins;
    public int multiLosses;
    public int multiDraws;
    public int multiUnfinished;
  }

  /** 会话摘要：轮次与系统代管席位在 SQL 侧用 JSON 函数取值，不把 payload 拉进 JVM。 */
  public static class Session {
    public String id;
    public String gameType;
    public String status;
    public String arena;
    public long version;
    public Integer mySeat;
    public Integer humanSeat;
    public Integer turnSeat;
    public Integer hosted;
    public Integer opponentCount;
    public Integer chapter;
    public String title;
    public LocalDateTime updateTime;
  }

  /** 历史行对手昵称，按 match_id 分组后在服务层截断到 3 个。 */
  public static class Opponent {
    public String matchId;
    public String name;
  }
}
