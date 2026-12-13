package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.Action;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Player;
import com.qiluo.system.game.domain.GameRows.RatingLog;
import com.qiluo.system.game.domain.GameRows.Stats;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 终局结算：参与者结果、积分流水、统计与同对手计数只写一次，并与终态同事务。 */
class MatchSettlementTest {
  GameServiceFixture f;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
  }

  /** 五子棋 2 真人：座位 0 连成五子，驱动真实走子与终局结算。 */
  String finishedGomoku() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    for (int step = 0; step < 9; step++) {
      long user = step % 2 == 0 ? 7 : 8;
      int row = step % 2;
      int col = step / 2;
      ObjectNode action = object().put("type", "PLACE").put("row", row).put("col", col);
      f.service.act(user, id, new Command("m" + step, (long) step, new Action(action)));
    }
    return id;
  }

  @Test
  void Finish_MultiGomoku_WritesPlayerStatsAndLogOnce() {
    String id = finishedGomoku();
    assertEquals("FINISHED", f.matches.get(id).status);
    assertEquals(2, f.participants.size());
    Player winner = f.participants.get(id + ":7");
    Player loser = f.participants.get(id + ":8");
    assertEquals("WIN", winner.outcome);
    assertEquals("LOSS", loser.outcome);
    assertEquals(16, winner.ratingDelta);
    assertEquals(-16, loser.ratingDelta);
    assertTrue(winner.rated);
    assertEquals(2, f.ratingLogs.size());
    Stats winnerStats = f.stats.get("GOMOKU:7");
    assertEquals(1216, winnerStats.rating);
    assertEquals(1216, winnerStats.peakRating);
    assertEquals(1, winnerStats.ratedPlayed);
    assertEquals(1, winnerStats.ratedWins);
    assertEquals(1, winnerStats.streak);
    assertEquals(1, winnerStats.bestStreak);
    assertEquals(1, f.pairDaily.get("GOMOKU:2026-01-01:7:8"));
    RatingLog winnerLog = f.ratingLogs.stream().filter(log -> log.userId == 7).findFirst()
        .orElseThrow();
    assertEquals("0", winnerLog.side, "非阵营游戏存席位号字符串");
    assertTrue(winnerLog.pairDetail.contains("\"opponent\":8"));
    assertTrue(winnerLog.pairDetail.contains("\"capped\":false"));
    assertTrue(winnerLog.pairDetail.contains("\"expected\":0.5000"));
    ObjectNode view = f.service.match(7, id);
    assertEquals("WIN", view.path("myOutcome").asText());
    assertEquals("NORMAL", view.path("endReason").asText());
    assertTrue(view.path("rated").asBoolean());
    assertEquals(16, view.path("ratingDelta").asInt());
    assertEquals(1216, view.path("ratingAfter").asInt());
  }

  @Test
  void Finish_SecondPath_DoesNotDoubleCharge() {
    String id = finishedGomoku();
    assertEquals(2, f.ratingLogs.size());
    ObjectNode replay = f.service.abandon(7, id);
    assertEquals("FINISHED", replay.path("status").asText());
    // 已结束局不会再次落账；重复请求仍可读取原结果。
    assertEquals(2, f.ratingLogs.size());
    assertEquals(1, f.stats.get("GOMOKU:7").ratedPlayed);
    assertEquals(16, f.participants.get(id + ":7").ratingDelta);
  }

  @Test
  void Finish_SoloAbandon_WritesSINGLEHUMANAndUnfinishedStats() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, com.qiluo.common.game.GameContracts.FirstPlayer.HUMAN))
        .path("id").asText();
    ObjectNode view = f.service.abandon(7, id);
    assertEquals("ABANDONED", view.path("status").asText());
    assertEquals("玩家已放弃", view.path("result").asText());
    RatingLog log = f.ratingLogs.get(0);
    assertFalse(log.scored);
    assertEquals("SINGLE_HUMAN", log.unscoredReason);
    assertEquals("UNFINISHED", log.outcome);
    Stats stats = f.stats.get("GOMOKU:7");
    assertEquals(1, stats.aiUnfinished);
    assertEquals(0, stats.aiPlayed);
    assertEquals(1200, stats.rating);
    assertEquals("SINGLE_HUMAN", view.path("unratedReason").asText());
    assertFalse(view.path("rated").asBoolean());
    assertTrue(view.path("ratingDelta").isNull());
  }

  @Test
  void Finish_DoudizhuFarmersBothWin() {
    String id = f.multi(GameType.DOUDIZHU, 3, 7, 8, 9);
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      ObjectNode payload = read(row.payload);
      ((ObjectNode) payload.path("state")).put("landlord", 0);
      row.payload = payload.toString();
      Map<Integer, String> outcomes = new LinkedHashMap<>();
      outcomes.put(0, "LOSS");
      outcomes.put(1, "WIN");
      outcomes.put(2, "WIN");
      Map<Integer, String> reasons = new LinkedHashMap<>();
      outcomes.keySet().forEach(seat -> reasons.put(seat, "NORMAL"));
      f.settlement.end(row, "FINISHED", "NORMAL", outcomes, reasons, Set.of());
    });
    assertEquals(-16, f.participants.get(id + ":7").ratingDelta);
    assertEquals(8, f.participants.get(id + ":8").ratingDelta);
    assertEquals(8, f.participants.get(id + ":9").ratingDelta);
    assertEquals("LANDLORD", f.ratingLogs.stream().filter(r -> r.userId == 7).findFirst()
        .orElseThrow().side);
    assertEquals("FARMER", f.ratingLogs.stream().filter(r -> r.userId == 8).findFirst()
        .orElseThrow().side);
  }

  @Test
  void Finish_AllOfflineVoid_WritesLogButNoStats() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      Map<Integer, String> outcomes = new LinkedHashMap<>();
      Map<Integer, String> reasons = new LinkedHashMap<>();
      for (int seat = 0; seat < 3; seat++) {
        outcomes.put(seat, "UNFINISHED");
        reasons.put(seat, "ALL_OFFLINE");
      }
      f.settlement.end(row, "FINISHED", "ALL_OFFLINE", outcomes, reasons, Set.of());
    });
    assertEquals(3, f.ratingLogs.size());
    assertTrue(f.ratingLogs.stream().allMatch(log -> !log.scored));
    assertTrue(f.ratingLogs.stream().allMatch(log -> "ALL_OFFLINE_VOID".equals(log.unscoredReason)));
    assertTrue(f.participants.values().stream().allMatch(player -> !player.rated));
    assertTrue(f.stats.isEmpty(), "不计分的联机局不写统计，账本承担联机口径");
    assertTrue(f.pairDaily.isEmpty());
  }

  @Test
  void Finish_DeletesRoomInSameTransaction() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    f.room(id);
    for (int step = 0; step < 9; step++) {
      long user = step % 2 == 0 ? 7 : 8;
      ObjectNode action = object().put("type", "PLACE").put("row", step % 2).put("col", step / 2);
      f.service.act(user, id, new Command("m" + step, (long) step, new Action(action)));
    }
    assertFalse(f.roomsByMatch.containsKey(id));
    assertTrue(f.roomMemberRooms.isEmpty());
  }

  @Test
  void Finish_UpdatesPeakAndStreakOnWin() {
    finishedGomoku();
    Stats winner = f.stats.get("GOMOKU:7");
    assertEquals(1216, winner.peakRating);
    assertEquals(1, winner.streak);
    Stats loser = f.stats.get("GOMOKU:8");
    assertEquals(-1, loser.streak);
    assertEquals(0, loser.bestStreak);
    assertEquals(1184, loser.rating);
  }

  @Test
  void Finish_IdleExpiry_LazyOnMatchRead() {
    String id = f.multi(GameType.AEROPLANE, 2, 7, 8);
    f.clock.now = f.clock.now.plusSeconds(25L * 3600);
    ObjectNode view = f.service.match(7, id);
    assertEquals("ABANDONED", view.path("status").asText());
    assertEquals("IDLE_TIMEOUT", view.path("endReason").asText());
    assertEquals("UNFINISHED", f.participants.get(id + ":7").outcome);
    RatingLog log = f.ratingLogs.stream().filter(item -> item.userId == 7).findFirst().orElseThrow();
    assertFalse(log.scored);
    assertEquals("TIMEOUT_UNFINISHED", log.unscoredReason);
  }

  @Test
  void Finish_TwoHumansTwoAi_FreeForAll_OnlyHumansTransferRating() {
    // 4 人桌 2 真人 + 2 AI 自由战：AI 不入列，真人之间只有一对，同分 ±16。
    String id = f.multi(GameType.AEROPLANE, 4, 7, 8);
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      Map<Integer, String> outcomes = new LinkedHashMap<>();
      for (int seat = 0; seat < 4; seat++) {
        outcomes.put(seat, seat == 0 ? "WIN" : "LOSS");
      }
      Map<Integer, String> reasons = new LinkedHashMap<>();
      outcomes.keySet().forEach(seat -> reasons.put(seat, "NORMAL"));
      f.settlement.end(row, "FINISHED", "NORMAL", outcomes, reasons, Set.of());
    });
    assertEquals(16, f.participants.get(id + ":7").ratingDelta);
    assertEquals(-16, f.participants.get(id + ":8").ratingDelta);
    assertEquals(2, f.ratingLogs.size(), "AI 席位不写积分流水");
  }

  @Test
  void Preferences_OutOfBounds_FallBackToDefaults() {
    f.preference("sys.game.match.turnSeconds", "99999");
    f.preference("sys.game.match.offlineSeconds", "abc");
    f.preference("sys.game.match.soloIdleDays", "-1");
    assertEquals(180, f.rules.turnSeconds("GOMOKU"));
    assertEquals(120, f.rules.offlineSeconds());
    assertEquals(14, f.rules.soloIdleDays());
    assertEquals(300, f.rules.turnSeconds("XIANGQI"), "长考棋类由元数据覆盖");
  }

  @Test
  void Preferences_TurnSecondsZero_DisablesEveryMetadataOverride() {
    f.preference("sys.game.match.turnSeconds", "0");
    assertEquals(0, f.rules.turnSeconds("GOMOKU"));
    assertEquals(0, f.rules.turnSeconds("XIANGQI"), "配置 0 是全局关闭，优先于长考覆盖");
    assertEquals(0, f.rules.turnSeconds("GO"));
    assertEquals(0, f.rules.turnSeconds("MONOPOLY"));
  }

  @Test
  void Practice_OneHumanWithAi_UsesSoloExpiryInsteadOfAllOffline() {
    String id = f.multi(GameType.AEROPLANE, 2, 7);
    f.sessionService.touch(id, 7, false);
    // 超过全员离线 10 分钟：1 人练习房不参与 allOffline 作废。
    f.clock.now = f.clock.now.plusSeconds(11L * 60);
    assertEquals("PLAYING", f.service.match(7, id).path("status").asText(),
        "1 人 + AI 补位房按单人练习，不作废");
    // 14 天单人续期到期后按“超时未完成”结束。
    f.clock.now = f.clock.now.plusSeconds(15L * 24 * 3600);
    ObjectNode expired = f.service.match(7, id);
    assertEquals("ABANDONED", expired.path("status").asText());
    assertEquals("IDLE_TIMEOUT", expired.path("endReason").asText());
    assertEquals("UNFINISHED", f.participants.get(id + ":7").outcome);
    assertEquals("SINGLE_HUMAN", f.ratingLogs.get(0).unscoredReason);
    assertEquals(1, f.stats.get("AEROPLANE:7").aiUnfinished);
  }

  @Test
  void Practice_FinishedMatch_AccumulatesAiStatsAndStaysSingleHuman() {
    String id = f.multi(GameType.GOMOKU, 2, 7);
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      Map<Integer, String> outcomes = new LinkedHashMap<>();
      outcomes.put(0, "WIN");
      outcomes.put(1, "LOSS");
      Map<Integer, String> reasons = new LinkedHashMap<>();
      outcomes.keySet().forEach(seat -> reasons.put(seat, "NORMAL"));
      f.settlement.end(row, "FINISHED", "NORMAL", outcomes, reasons, Set.of());
    });
    Stats stats = f.stats.get("GOMOKU:7");
    assertEquals(1, stats.aiPlayed, "练习房计入人机统计");
    assertEquals(1, stats.aiWins);
    assertEquals(0, stats.ratedPlayed);
    assertEquals(1200, stats.rating, "练习房不进天梯");
    RatingLog log = f.ratingLogs.get(0);
    assertFalse(log.scored);
    assertEquals("SINGLE_HUMAN", log.unscoredReason);
  }

  @Test
  void Finish_FlooredPlayer_WritesFlooredIntoPairDetail() {
    Stats low = new Stats();
    low.gameType = "GOMOKU";
    low.userId = 8;
    low.rating = 100;
    low.peakRating = 100;
    f.stats.put("GOMOKU:8", low);
    Stats high = new Stats();
    high.gameType = "GOMOKU";
    high.userId = 7;
    high.rating = 400;
    high.peakRating = 400;
    f.stats.put("GOMOKU:7", high);
    finishedGomoku();
    RatingLog loser = f.ratingLogs.stream().filter(log -> log.userId == 8).findFirst()
        .orElseThrow();
    assertEquals(0, loser.delta, "下限 100 托底后实际变化为 0");
    assertTrue(loser.pairDetail.contains("\"floored\":true"));
    RatingLog winner = f.ratingLogs.stream().filter(log -> log.userId == 7).findFirst()
        .orElseThrow();
    assertEquals(5, winner.delta);
    assertTrue(winner.pairDetail.contains("\"floored\":false"));
  }
}
