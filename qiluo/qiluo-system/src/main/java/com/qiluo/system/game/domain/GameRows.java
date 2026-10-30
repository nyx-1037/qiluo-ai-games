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
}
