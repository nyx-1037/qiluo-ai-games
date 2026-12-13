package com.qiluo.common.game.api;

import java.util.List;

/**
 * 大厅与对局核心之间的唯一接缝。
 *
 * <p>房间服务（大厅侧）通过 {@link #createMultiplayer} 把一桌已确定的席位交给对局核心，拿回对局号；
 * 对局核心在结算落库的同一事务里回调 {@link #onMatchFinished} 通知大厅删房；
 * 大厅的“一人一个联机上下文”互斥通过 {@link #inLiveMultiplayer} 判定。
 *
 * <p>两侧不得互相引用实现类：大厅侧只依赖本接口与 7 张新表，对局核心只依赖
 * {@code MatchStore}/{@code GameMapper}。任何跨侧副作用必须经由本接口。
 */
public interface MultiplayerMatchService {

  /**
   * 创建一场多人对局。调用方必须已在自身事务内锁定房间行并校验开局条件；
   * 本方法负责：随机种子、完整状态初始化、{@code payload.arena=multi}、真人席位昵称与头像、
   * 空位 AI 补位（本地策略人设，无模型、不计费）、写 {@code game_match} 与
   * {@code game_match_player} 参与者行、写初始事件帧。
   *
   * <p>{@code game_match.user_id} 记为房主；{@code command_id} 由调用方给出，幂等键仍是
   * {@code (user_id, command_id)}，重复调用返回同一对局号。
   *
   * @return 对局号（UUID 字符串）
   * @throws com.qiluo.common.game.GameException 400 席位计划不合法；409 同一 commandId 已存在但内容不同
   */
  String createMultiplayer(MatchSetup setup);

  /**
   * 该用户是否处在一场未结束的多人对局中（大厅互斥用）。
   *
   * <p>实现必须是单条存在性查询，不解析 payload：存在 {@code game_match_player}
   * 参与者行且父对局 {@code status='PLAYING'} 即为真。
   */
  boolean inLiveMultiplayer(long userId);

  /**
   * 对局进入终态后的回调：删除该对局关联的房间（若存在），并清理房间成员行。
   *
   * <p>由对局核心在“终态落库 + 结算流水”的同一事务内调用；必须幂等（房间已被删时静默返回），
   * 且不得反向加锁（锁序：对局行 → 房间行）。
   */
  void onMatchFinished(String matchId);

  /**
   * 一桌已确定的席位计划。座位随机分配由房间服务完成，本结构只承载结果。
   *
   * @param hostUserId 房主，必须出现在 {@code humans} 中，并成为 {@code game_match.user_id}
   * @param roomId     房间号（36 位 UUID），写入 {@code payload.roomId}；匹配产生的房间同样有房间行
   * @param source     ROOM 房间局 / MATCH 匹配局，写入 {@code payload.source}
   * @param gameType   引擎游戏类型（不含 ADVENTURE；狼人杀在开放前不得进入）
   * @param variant    目录变体取值，无变体时为空串
   * @param seats      桌面总席位（2–8）；{@code humans.size() < seats} 时其余席位由 AI 补齐
   * @param humans     真人席位，按 seat 升序且互不重复
   * @param commandId  幂等命令，服务端生成 {@code "room-start:" + roomId}
   */
  record MatchSetup(
      long hostUserId,
      String roomId,
      Source source,
      String gameType,
      String variant,
      int seats,
      List<Human> humans,
      String commandId) {

    public MatchSetup {
      if (hostUserId <= 0 || roomId == null || roomId.isBlank() || gameType == null
          || source == null || commandId == null || commandId.isBlank()) {
        throw new IllegalArgumentException("多人对局席位计划缺少必要字段");
      }
      if (seats < 2 || seats > 8) {
        throw new IllegalArgumentException("多人对局桌面人数必须在 2 到 8 之间");
      }
      if (humans == null || humans.isEmpty() || humans.size() > seats) {
        throw new IllegalArgumentException("真人席位数必须为 1 到桌面人数之间");
      }
      boolean host = false;
      int previous = -1;
      for (Human human : humans) {
        if (human == null || human.seat() < 0 || human.seat() >= seats
            || human.seat() <= previous || human.userId() <= 0) {
          throw new IllegalArgumentException("真人席位必须按座位升序且互不重复");
        }
        previous = human.seat();
        host |= human.userId() == hostUserId;
      }
      if (!host) {
        throw new IllegalArgumentException("房主必须占用一个真人席位");
      }
      humans = List.copyOf(humans);
    }

    /** 真人席位：昵称与头像只来自 {@code sys_user}，不携带账号与联系方式。 */
    public record Human(int seat, long userId, String name, String avatar) {}

    /** 开局来源，决定“再找对手”回到匹配还是房间，也决定历史行的来源标签。 */
    public enum Source { ROOM, MATCH }
  }
}
