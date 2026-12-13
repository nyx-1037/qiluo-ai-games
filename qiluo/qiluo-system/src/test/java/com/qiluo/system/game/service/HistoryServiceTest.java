package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.LobbyContracts.Arena;
import com.qiluo.common.game.LobbyContracts.MatchStatus;
import com.qiluo.common.game.LobbyContracts.Outcome;
import com.qiluo.system.game.domain.LobbyRows.Bucket;
import com.qiluo.system.game.domain.LobbyRows.History;
import com.qiluo.system.game.domain.LobbyRows.Opponent;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HistoryServiceTest {
  private LobbyFixture fx;

  @BeforeEach
  void setup() {
    fx = new LobbyFixture();
    fx.user(1, "甲");
    fx.user(2, "乙");
  }

  @Test
  void Page_SecondPageNoDuplicate() {
    History first = fx.history("m1", "GOMOKU", "MULTI", "FINISHED", "WIN");
    first.updateTime = LocalDateTime.now(fx.clock).minusMinutes(3);
    History second = fx.history("m2", "GOMOKU", "MULTI", "FINISHED", "LOSS");
    second.updateTime = LocalDateTime.now(fx.clock).minusMinutes(2);
    History third = fx.history("m3", "GOMOKU", "MULTI", "FINISHED", "WIN");
    third.updateTime = LocalDateTime.now(fx.clock).minusMinutes(1);
    ObjectNode page1 = fx.historyService.history(1, "GOMOKU", null, null, null, null, 1, 2);
    ObjectNode page2 = fx.historyService.history(1, "GOMOKU", null, null, null, null, 2, 2);
    assertEquals(3, page1.path("total").asInt());
    assertEquals("m3", page1.path("rows").get(0).path("id").asText());
    assertEquals("m2", page1.path("rows").get(1).path("id").asText());
    assertEquals("m1", page2.path("rows").get(0).path("id").asText());
    assertEquals(1, page2.path("rows").size());
  }

  @Test
  void Filter_OutcomeWin() {
    fx.history("m1", "GOMOKU", "MULTI", "FINISHED", "WIN");
    fx.history("m2", "GOMOKU", "MULTI", "FINISHED", "LOSS");
    fx.history("m3", "GOMOKU", "SOLO", "FINISHED", "WIN");
    ObjectNode page = fx.historyService.history(1, null, null, Outcome.WIN, null, null, 1, 20);
    assertEquals(2, page.path("total").asInt());
    assertEquals("WIN", page.path("rows").get(0).path("outcome").asText());
    assertEquals("WIN", page.path("rows").get(1).path("outcome").asText());
  }

  @Test
  void Filter_PlayingUsesStatus() {
    fx.history("m1", "GOMOKU", "MULTI", "PLAYING", null);
    fx.history("m2", "GOMOKU", "MULTI", "FINISHED", "WIN");
    ObjectNode page = fx.historyService.history(1, null, MatchStatus.PLAYING, null, null, null,
        1, 20);
    assertEquals(1, page.path("total").asInt());
    assertEquals("PLAYING", page.path("rows").get(0).path("status").asText());
    assertFalse(page.path("rows").get(0).path("replayable").asBoolean());
  }

  @Test
  void Filter_ArenaMulti() {
    fx.history("m1", "GOMOKU", "MULTI", "FINISHED", "WIN");
    fx.history("m2", "GOMOKU", "SOLO", "FINISHED", "WIN");
    ObjectNode page = fx.historyService.history(1, null, null, null, Arena.MULTI, null, 1, 20);
    assertEquals(1, page.path("total").asInt());
    assertEquals("MULTI", page.path("rows").get(0).path("arena").asText());
  }

  @Test
  void Keyword_MatchesOpponentNickname() {
    fx.history("m1", "GOMOKU", "MULTI", "FINISHED", "WIN");
    fx.history("m2", "GOMOKU", "MULTI", "FINISHED", "LOSS");
    Opponent opponent = new Opponent();
    opponent.matchId = "m2";
    opponent.name = "小七";
    fx.opponents.add(opponent);
    ObjectNode page = fx.historyService.history(1, null, null, null, null, "小七", 1, 20);
    assertEquals(1, page.path("total").asInt());
    assertEquals("m2", page.path("rows").get(0).path("id").asText());
    assertEquals("小七", page.path("rows").get(0).path("opponents").get(0).asText());
  }

  @Test
  void AdventureRow_HasTitleAndNoSeat() {
    History row = fx.history("a1", "ADVENTURE", "SOLO", "FINISHED", null);
    row.title = "海湾迷雾";
    row.chapter = 2;
    row.soloSeat = null;
    row.seatCount = null;
    row.moveCount = null;
    ObjectNode page = fx.historyService.history(1, "ADVENTURE", null, null, null, null, 1, 20);
    ObjectNode value = (ObjectNode) page.path("rows").get(0);
    assertEquals("ADVENTURE", value.path("gameType").asText());
    assertEquals("文字冒险", value.path("gameName").asText());
    assertEquals("海湾迷雾", value.path("title").asText());
    assertEquals(2, value.path("chapter").asInt());
    assertTrue(value.path("mySeat").isNull());
    assertTrue(value.path("seatCount").isNull());
    assertTrue(value.path("moveCount").isNull());
    assertEquals(0, value.path("opponentCount").asInt());
  }

  @Test
  void Row_LeftEarlyFromParticipantOrLedger() {
    History multiLeft = fx.history("m1", "GOMOKU", "MULTI", "FINISHED", "LOSS");
    multiLeft.playerLeftEarly = 1;
    multiLeft.updateTime = LocalDateTime.now(fx.clock).minusMinutes(3);
    History soloLeft = fx.history("m2", "GOMOKU", "SOLO", "FINISHED", "UNFINISHED");
    soloLeft.logLeftEarly = 1;
    soloLeft.updateTime = LocalDateTime.now(fx.clock).minusMinutes(2);
    History plain = fx.history("m3", "GOMOKU", "MULTI", "FINISHED", "WIN");
    plain.updateTime = LocalDateTime.now(fx.clock).minusMinutes(1);
    ObjectNode page = fx.historyService.history(1, null, null, null, null, null, 1, 20);
    assertEquals(3, page.path("rows").size());
    assertFalse(page.path("rows").get(0).path("leftEarly").asBoolean());
    assertTrue(page.path("rows").get(1).path("leftEarly").asBoolean());
    assertTrue(page.path("rows").get(2).path("leftEarly").asBoolean());
  }

  @Test
  void Stats_MultiFromLedgerSoloFromStats() {
    Bucket solo = new Bucket();
    solo.gameType = "GOMOKU";
    solo.aiPlayed = 10;
    solo.aiWins = 6;
    solo.aiLosses = 3;
    solo.aiDraws = 1;
    solo.aiUnfinished = 2;
    fx.soloStats.add(solo);
    Bucket multi = new Bucket();
    multi.gameType = "GOMOKU";
    multi.multiPlayed = 5;
    multi.multiWins = 3;
    multi.multiLosses = 2;
    fx.multiStats.add(multi);
    ObjectNode stats = fx.historyService.historyStats(1);
    ObjectNode game = (ObjectNode) stats.path("games").get(0);
    assertEquals("GOMOKU", game.path("gameType").asText());
    assertEquals(10, game.path("solo").path("played").asInt());
    assertEquals(6, game.path("solo").path("wins").asInt());
    assertEquals(2, game.path("solo").path("unfinished").asInt());
    assertEquals(5, game.path("multi").path("played").asInt());
    assertEquals(3, game.path("multi").path("wins").asInt());
    assertEquals(15, stats.path("total").path("played").asInt());
    assertEquals(9, stats.path("total").path("wins").asInt());
    assertEquals(2, stats.path("total").path("unfinished").asInt());
  }

  @Test
  void Stats_AdventureExcluded() {
    ObjectNode stats = fx.historyService.historyStats(1);
    assertEquals(8, stats.path("games").size());
    for (var game : stats.path("games")) {
      assertFalse("ADVENTURE".equals(game.path("gameType").asText()));
    }
  }

  @Test
  void Empty_DistinguishedFromNoFilter() {
    ObjectNode empty = fx.historyService.history(1, null, null, null, null, null, 1, 20);
    assertEquals(0, empty.path("total").asInt());
    fx.history("m1", "GOMOKU", "MULTI", "FINISHED", "LOSS");
    ObjectNode filtered = fx.historyService.history(1, null, null, Outcome.WIN, null, null, 1, 20);
    ObjectNode unfiltered = fx.historyService.history(1, null, null, null, null, null, 1, 20);
    assertEquals(0, filtered.path("total").asInt());
    assertEquals(1, unfiltered.path("total").asInt());
    assertNull(filtered.path("rows").get(0));
  }
}
