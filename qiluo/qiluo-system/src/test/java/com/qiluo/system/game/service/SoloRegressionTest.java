package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.Action;
import com.qiluo.common.game.GameContracts.Autopilot;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameContracts.FirstPlayer;
import com.qiluo.common.game.GameContracts.GameType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 单人/人机路径零语义回归：创建、走子、AI 任务、托管与放弃行为保持不变。 */
class SoloRegressionTest {
  GameServiceFixture f;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
  }

  @Test
  void Solo_CreateActAiTurnAbandonUnchanged() {
    ObjectNode created = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN));
    String id = created.path("id").asText();
    assertEquals("SOLO", read(f.matches.get(id).payload).path("arena").asText());
    assertEquals("PLAYING", created.path("status").asText());
    assertEquals(1, f.moves.size());
    assertEquals("@initial", f.moves.get(0).commandId);
    ObjectNode moved = f.service.act(7, id, new Command("a1", 0L,
        new Action(object().put("type", "PLACE").put("row", 7).put("col", 7))));
    assertEquals(1, moved.path("version").asLong());
    assertEquals(2, f.moves.size());
    assertEquals("HUMAN", read(f.moves.get(1).payload).path("move").path("source").asText());
    ObjectNode abandoned = f.service.abandon(7, id);
    assertEquals("ABANDONED", abandoned.path("status").asText());
    assertEquals("玩家已放弃", abandoned.path("result").asText());
    assertEquals("UNFINISHED", abandoned.path("myOutcome").asText());
  }

  @Test
  void Solo_ViewStillHasNoArenaFieldsLeak() {
    ObjectNode created = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN));
    assertEquals("SOLO", created.path("arena").asText());
    assertEquals(0, created.path("mySeat").asInt());
    assertEquals(0, created.path("offlineSeconds").asInt());
    assertEquals(0, created.path("turnSeconds").asInt());
    assertTrue(created.path("turnDeadline").isNull());
    assertFalse(created.path("turnAutomated").asBoolean());
    String json = created.toString();
    assertFalse(json.contains("\"humans\""));
    assertFalse(json.contains("\"userId\""));
    ObjectNode abandoned = f.service.abandon(7, created.path("id").asText());
    assertFalse(abandoned.path("rated").asBoolean());
    assertEquals("SINGLE_HUMAN", abandoned.path("unratedReason").asText());
  }

  @Test
  void Solo_AutopilotStillWorks() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN))
        .path("id").asText();
    f.service.saveAgent(7, new com.qiluo.common.game.GameContracts.Agent(null, "托管", "orbit",
        "稳健", "", 3, null, null), false);
    long agentId = f.service.agents(7).get(0).path("id").asLong();
    ObjectNode enabled = f.service.autopilot(7, id, new Autopilot(0L, true, agentId));
    assertTrue(enabled.path("autopilot").path("enabled").asBoolean());
    assertEquals(0, enabled.path("version").asLong(), "托管开关版本中性");
    ObjectNode disabled = f.service.autopilot(7, id, new Autopilot(0L, false, null));
    assertFalse(disabled.path("autopilot").path("enabled").asBoolean());
  }

  @Test
  void Solo_AiTurnsStillCreatesJob() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.AI))
        .path("id").asText();
    ObjectNode view = f.service.requestAi(7, id, 0L);
    assertEquals(1, f.jobs.size());
    assertEquals(1, f.queued.size(), "单人局 AI 回合仍走任务通道");
    assertTrue(view.path("job").isObject());
    assertEquals("QUEUED", view.path("job").path("phase").asText());
  }

  @Test
  void Solo_IdleTimeout_EndsAbandonedOnce() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN))
        .path("id").asText();
    f.clock.now = f.clock.now.plusSeconds(15L * 24 * 3600);
    ObjectNode view = f.service.match(7, id);
    assertEquals("ABANDONED", view.path("status").asText());
    assertEquals("IDLE_TIMEOUT", view.path("endReason").asText());
    assertEquals("UNFINISHED", view.path("myOutcome").asText());
    assertEquals("SINGLE_HUMAN", view.path("unratedReason").asText());
    assertEquals(1, f.stats.get("GOMOKU:7").aiUnfinished);
    assertEquals(1, f.ratingLogs.size());
  }

  @Test
  void LegacyMatchWithoutArena_NeverExpires() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN))
        .path("id").asText();
    com.qiluo.system.game.domain.GameRows.Match row = f.matches.get(id);
    ObjectNode payload = read(row.payload);
    payload.remove("arena");
    row.payload = payload.toString();
    f.clock.now = f.clock.now.plusSeconds(365L * 24 * 3600);
    ObjectNode listed = f.service.matches(7).get(0);
    assertEquals("PLAYING", listed.path("status").asText());
    assertEquals("SOLO", listed.path("arena").asText());
  }
}
