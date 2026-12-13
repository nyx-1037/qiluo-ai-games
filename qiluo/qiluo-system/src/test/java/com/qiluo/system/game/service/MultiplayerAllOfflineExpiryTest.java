package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.system.game.domain.GameRows.Player;
import com.qiluo.system.game.domain.GameRows.RatingLog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 全员离线作废：阈值 10 分钟只由巡检/惰性收尾触发，不依赖任何参与者回到页面；
 * 在场缓存丢失必须按“全部在线”处理，绝不因此误判作废。
 */
class MultiplayerAllOfflineExpiryTest {
  GameServiceFixture f;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
  }

  private void seen(String id, long... users) {
    for (long user : users) {
      f.sessionService.touch(id, user, false);
    }
  }

  @Test
  void Sweep_ThreeHumansAllOfflineOverTenMinutes_VoidsMatch() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    seen(id, 7, 8, 9);
    f.clock.now = f.clock.now.plusSeconds(11 * 60);

    f.expiry.sweep();

    assertEquals("FINISHED", f.matches.get(id).status, "全员离线超过阈值应由巡检收尾");
    for (long user : new long[] {7, 8, 9}) {
      Player player = f.participants.get(id + ":" + user);
      assertEquals("UNFINISHED", player.outcome);
      assertEquals("ALL_OFFLINE", player.endReason);
      assertTrue(!player.rated, "全员离线作废不计分");
    }
    assertEquals(3, f.ratingLogs.size());
    for (RatingLog log : f.ratingLogs) {
      assertTrue(!log.scored);
      assertEquals("ALL_OFFLINE_VOID", log.unscoredReason);
    }
    assertTrue(f.pairDaily.isEmpty(), "作废局不增加同对手日计数");
    assertTrue(f.stats.isEmpty(), "不计分的联机局不写人机统计");
  }

  @Test
  void Sweep_PresenceCacheLost_TreatedOnlineAndKeepsPlaying() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    seen(id, 7, 8, 9);
    f.sessionService.forget(id);
    f.clock.now = f.clock.now.plusSeconds(15 * 60);

    f.expiry.sweep();

    assertEquals("PLAYING", f.matches.get(id).status, "缓存丢失按全员在线，不得误作废");
    assertTrue(f.ratingLogs.isEmpty());
  }

  @Test
  void Sweep_OneHumanStillPresent_NotVoided() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    seen(id, 7, 8, 9);
    f.clock.now = f.clock.now.plusSeconds(11 * 60);
    seen(id, 9);
    f.clock.now = f.clock.now.plusSeconds(60);

    f.expiry.sweep();

    assertEquals("PLAYING", f.matches.get(id).status, "仍有一人在线时不得按全员离线作废");
    assertTrue(f.ratingLogs.isEmpty());
  }
}
