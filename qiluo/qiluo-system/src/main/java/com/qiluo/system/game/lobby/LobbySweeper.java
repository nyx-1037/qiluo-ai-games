package com.qiluo.system.game.lobby;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 大厅低频巡检：只清理离线房间成员、无人房间与超时排队行。
 *
 * <p>对局过期收尾属于对局核心（A 侧）的职责，本类不读取也不修改 {@code game_match}；
 * 每轮只处理少量行，绝不创建对局、推进回合或产生模型调用。
 */
@Component
public class LobbySweeper {
  private static final Logger log = LoggerFactory.getLogger(LobbySweeper.class);
  private static final int BATCH = 20;

  private final RoomService rooms;
  private final MatchmakingService matchmaking;

  public LobbySweeper(RoomService rooms, MatchmakingService matchmaking) {
    this.rooms = rooms;
    this.matchmaking = matchmaking;
  }

  @Scheduled(fixedDelay = 30_000)
  public void sweep() {
    try {
      rooms.sweep(BATCH);
    } catch (RuntimeException error) {
      // 巡检失败不影响请求路径；下一轮会重新读取数据库事实。
      log.warn("房间巡检失败，下一轮重试", error);
    }
    try {
      int removed = matchmaking.sweepOffline(BATCH);
      if (removed > 0) {
        log.debug("匹配队列清理离线行：{}", removed);
      }
    } catch (RuntimeException error) {
      log.warn("匹配队列巡检失败，下一轮重试", error);
    }
  }
}
