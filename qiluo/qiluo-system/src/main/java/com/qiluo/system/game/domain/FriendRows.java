package com.qiluo.system.game.domain;

import java.time.LocalDateTime;

/** 好友关系、待处理好友申请与房间邀请的持久化行对象；完整行只供服务端使用，不直接下发。 */
public final class FriendRows {
  private FriendRows() {}

  /**
   * 用户行（行锁与可用性校验）。status/del_flag 保留原值由 Java 判定账号是否可用，
   * 行锁 SQL 不过滤停用/删除，避免把“行不存在”与“账号不可用”混成同一种锁行为。
   */
  public static class User {
    public long userId;
    public String status;
    public String delFlag;
    public String nickName;
    public String avatar;
  }

  /** 好友/申请/搜索行：对方展示白名单（昵称、头像）与关系建立或申请时间。 */
  public static class FriendUser {
    public long userId;
    public String nickName;
    public String avatar;
    public LocalDateTime createdAt;
  }

  /** 收到的房间邀请行：JOIN 房间与邀请人展示信息；只含好友可见字段，不含成局细节。 */
  public static class Invite {
    public long id;
    public String roomId;
    public String roomCode;
    public String gameType;
    public long fromUserId;
    public String fromNickName;
    public String fromAvatar;
    public LocalDateTime createdAt;
  }

  /** 我发出的房间邀请行：按冻结契约不含 gameType/gameName 与邀请人字段。 */
  public static class SentInvite {
    public long id;
    public String roomId;
    public String roomCode;
    public long toUserId;
    public String toNickName;
    public String toAvatar;
    public LocalDateTime createdAt;
  }

  /** 单条邀请原始行：按 (room_id,to_user_id) 定位，供接受/拒绝/撤回在锁内校验。 */
  public static class InviteTarget {
    public long id;
    public String roomId;
    public long fromUserId;
    public long toUserId;
    public LocalDateTime createTime;
    public LocalDateTime updateTime;
  }
}
