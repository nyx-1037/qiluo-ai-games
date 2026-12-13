package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;

import com.qiluo.common.core.cleanup.CleanupHandler;
import com.qiluo.common.game.GameContracts.FirstPlayer;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.infrastructure.GameCleanupConfiguration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** 清理顺序：冒险正文 → 参与者 → 动作 → 任务 → 对局；积分账本与统计不清理。 */
class GameCleanupOrderTest {
  GameServiceFixture f;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
  }

  private String finishedMulti() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      Map<Integer, String> outcomes = new LinkedHashMap<>();
      Map<Integer, String> reasons = new LinkedHashMap<>();
      outcomes.put(0, "WIN");
      outcomes.put(1, "LOSS");
      reasons.put(0, "NORMAL");
      reasons.put(1, "NORMAL");
      f.settlement.end(row, "FINISHED", "NORMAL", outcomes, reasons, Set.of());
    });
    return id;
  }

  private CleanupHandler handler() {
    return new GameCleanupConfiguration().gameMatchCleanup(f.mapper, f.playerMapper, f.tx);
  }

  private Date cutoff() {
    return Date.from(LocalDateTime.now(f.clock).minusDays(1).toInstant(ZoneOffset.UTC));
  }

  @Test
  void Cleanup_DeletesPlayersBeforeMatches() {
    String finished = finishedMulti();
    String live = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN))
        .path("id").asText();
    f.clock.now = f.clock.now.plusSeconds(100L * 24 * 3600);
    int deleted = handler().cleanup(cutoff());
    assertEquals(1, deleted);
    assertFalse(f.matches.containsKey(finished));
    assertTrue(f.matches.containsKey(live), "进行中的对局不能被清理");
    assertTrue(f.participants.isEmpty());
    assertTrue(f.moves.stream().noneMatch(move -> move.matchId.equals(finished)));
    assertTrue(f.moves.stream().anyMatch(move -> move.matchId.equals(live)),
        "进行中对局的回放帧保留");
    InOrder order = inOrder(f.playerMapper, f.mapper);
    order.verify(f.playerMapper).cleanupMatchPlayers(any());
    order.verify(f.mapper).cleanupMoves(any());
    order.verify(f.mapper).cleanupMatches(any());
  }

  @Test
  void Cleanup_KeepsRatingLedger() {
    finishedMulti();
    assertFalse(f.ratingLogs.isEmpty());
    assertFalse(f.stats.isEmpty());
    assertEquals(1, f.pairDaily.size());
    f.clock.now = f.clock.now.plusSeconds(100L * 24 * 3600);
    handler().cleanup(cutoff());
    assertFalse(f.ratingLogs.isEmpty(), "积分流水是账本，永不清理");
    assertFalse(f.stats.isEmpty(), "统计不随对局清理变化");
    assertEquals(1, f.pairDaily.size(), "同对手日计数保留到自然日失效");
  }
}
