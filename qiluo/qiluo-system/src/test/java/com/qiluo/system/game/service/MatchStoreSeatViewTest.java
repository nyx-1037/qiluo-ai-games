package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.Action;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameContracts.FirstPlayer;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.common.game.GameException;
import com.qiluo.system.game.domain.GameRows.Match;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 按请求者席位投影：参与者各看自己的手牌与席位，非参与者一律 404，且永不输出 userId。 */
class MatchStoreSeatViewTest {
  GameServiceFixture f;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
  }

  @Test
  void View_ParticipantGetsOwnSeat() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    ObjectNode seven = f.service.match(7, id);
    ObjectNode eight = f.service.match(8, id);
    assertEquals("MULTI", seven.path("arena").asText());
    assertEquals(0, seven.path("mySeat").asInt());
    assertEquals(1, eight.path("mySeat").asInt());
    assertEquals("SELF", seven.path("seats").path(0).path("control").asText());
    assertEquals("HUMAN", seven.path("seats").path(1).path("control").asText());
    assertEquals("SELF", eight.path("seats").path(1).path("control").asText());
    assertEquals("HUMAN", eight.path("seats").path(0).path("control").asText());
    assertEquals(seven.path("version").asLong(), eight.path("version").asLong());
  }

  @Test
  void View_NonParticipantGets404() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    GameException missing = assertThrows(GameException.class, () -> f.service.match(9, id));
    assertEquals(404, missing.getCode());
    assertEquals(404, assertThrows(GameException.class, () -> f.service.replay(9, id)).getCode());
    assertEquals(404, assertThrows(GameException.class,
        () -> f.service.act(9, id, new Command("x", 0L, new Action(object().put("type", "PLACE")
            .put("row", 0).put("col", 0))))).getCode());
  }

  @Test
  void View_NeverExposesUserId() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    String seven = f.service.match(7, id).toString();
    String eight = f.service.match(8, id).toString();
    assertFalse(seven.contains("\"userId\""));
    assertFalse(seven.contains("\"humans\""));
    assertFalse(eight.contains("\"userId\""));
    assertFalse(eight.contains("\"humans\""));
  }

  @Test
  void View_MultiSeatControlAndOnline() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    f.sessionService.touch(id, 7, false);
    f.sessionService.touch(id, 8, false);
    f.clock.now = f.clock.now.plusSeconds(300);
    f.sessionService.touch(id, 7, false);
    Match row = f.mapper.matchById(id);
    ObjectNode view = f.store.view(row, 0, null);
    JsonNode rival = view.path("seats").path(1);
    assertEquals(false, rival.path("online").asBoolean());
    assertFalse(rival.path("offlineSince").isNull());
    assertFalse(rival.path("hosted").asBoolean());
  }

  @Test
  void View_SoloKeepsHumanSeat() {
    ObjectNode created = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.AI));
    assertEquals("SOLO", created.path("arena").asText());
    assertEquals(1, created.path("humanSeat").asInt());
    assertEquals(1, created.path("mySeat").asInt());
    assertEquals("SELF", created.path("seats").path(1).path("control").asText());
    assertEquals("AI", created.path("seats").path(0).path("control").asText());
    assertTrue(created.path("seats").path(0).path("online").isNull());
    assertEquals(0, created.path("offlineSeconds").asInt());
    assertEquals(0, created.path("turnSeconds").asInt());
    assertTrue(created.path("turnDeadline").isNull());
    assertTrue(created.path("turnRemainingMs").isNull());
    assertTrue(created.path("timeoutCount").isNull());
    assertTrue(created.path("timeoutLimit").isNull());
    assertTrue(created.path("hostedSteps").isNull());
  }

  @Test
  void View_MultiComputesRemainingTurnAndTimeoutFields() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    f.clock.now = f.clock.now.plusSeconds(60);
    Match row = f.mapper.matchById(id);
    ObjectNode view = f.store.view(row, 0, null);
    assertEquals(180, view.path("turnSeconds").asInt());
    assertEquals(120_000L, view.path("turnRemainingMs").asLong(), "剩余时间由服务端锚点计算");
    assertEquals(0, view.path("timeoutCount").asInt());
    assertEquals(3, view.path("timeoutLimit").asInt());
    assertEquals(0, view.path("hostedSteps").asInt());
  }

  @Test
  void View_HostedStepsAndTimeoutCountAreRequesterScoped() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      ObjectNode legal = com.qiluo.system.game.engine.GameEngines.get("GOMOKU")
          .legalActions(f.store.state(row), 0).get(0);
      f.store.apply(row, 0, legal, "s0", "SYSTEM", null);
    });
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      ObjectNode legal = com.qiluo.system.game.engine.GameEngines.get("GOMOKU")
          .legalActions(f.store.state(row), 1).get(0);
      f.store.apply(row, 1, legal, "s1", "SYSTEM", null);
    });
    ObjectNode payload = com.qiluo.system.game.infrastructure.GameJson.read(f.matches.get(id).payload);
    payload.putObject("turnTimeouts").put("0", 2).put("1", 1);
    f.matches.get(id).payload = payload.toString();
    ObjectNode seven = f.service.match(7, id);
    ObjectNode eight = f.service.match(8, id);
    assertEquals(1, seven.path("hostedSteps").asInt());
    assertEquals(2, seven.path("timeoutCount").asInt());
    assertEquals(1, eight.path("hostedSteps").asInt());
    assertEquals(1, eight.path("timeoutCount").asInt(), "只公开请求者自己的超时计数");
  }

  @Test
  void Move_HostedOnlyForHumanSeat() {
    String id = f.multi(GameType.GOMOKU, 2, 7);
    f.service.act(7, id, new Command("h", 0L, new Action(object().put("type", "PLACE")
        .put("row", 0).put("col", 0))));
    ObjectNode afterAi = f.service.requestAi(7, id, 1L);
    JsonNode aiMove = afterAi.path("moves").path(afterAi.path("moves").size() - 1);
    assertEquals("LOCAL", aiMove.path("source").asText());
    assertFalse(aiMove.path("hosted").asBoolean(), "AI 席位不是“人类本人代打”");
    // 真人席位由系统代走时标记 hosted。
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      ObjectNode legal = com.qiluo.system.game.engine.GameEngines.get("GOMOKU")
          .legalActions(f.store.state(row), 0).get(0);
      f.store.apply(row, 0, legal, "system-test", "SYSTEM", null);
    });
    Match row = f.mapper.matchById(id);
    JsonNode moves = f.store.view(row, 0, null).path("moves");
    JsonNode hostedMove = moves.path(moves.size() - 1);
    assertEquals("SYSTEM", hostedMove.path("source").asText());
    assertTrue(hostedMove.path("hosted").asBoolean());
    assertTrue(hostedMove.path("text").asText().startsWith("系统代管"));
  }

  @Test
  void Replay_UsesRequesterSeat() {
    String id = f.multi(GameType.DOUDIZHU, 3, 7, 8, 9);
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      Map<Integer, String> outcomes = new LinkedHashMap<>();
      Map<Integer, String> reasons = new LinkedHashMap<>();
      for (int seat = 0; seat < 3; seat++) {
        outcomes.put(seat, seat == 0 ? "WIN" : "LOSS");
        reasons.put(seat, "NORMAL");
      }
      f.settlement.end(row, "FINISHED", "NORMAL", outcomes, reasons, Set.of());
    });
    ObjectNode replay = f.service.replay(8, id);
    assertEquals(1, replay.path("match").path("mySeat").asInt());
    assertTrue(replay.path("frames").size() > 0);
    for (JsonNode frame : replay.path("frames")) {
      assertTrue(frame.path("hands").path(0).isEmpty(), "回放不泄露其他席位手牌");
      assertTrue(frame.path("hands").path(2).isEmpty());
      assertTrue(frame.path("hands").path(1).size() > 0);
    }
  }
}
