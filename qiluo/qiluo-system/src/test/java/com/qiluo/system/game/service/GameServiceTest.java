package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.*;
import com.qiluo.common.game.GameException;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.engine.GameEngines;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** 对局应用服务测试，不依赖业务服务启动。 */
class GameServiceTest {
  GameServiceFixture f;

  @BeforeEach void setup() { f = new GameServiceFixture(); }

  @ParameterizedTest
  @EnumSource(GameType.class)
  void Create_AllGames_PersistsAndProjectsOwnerState(GameType type) {
    CreateMatch command = f.create(type, FirstPlayer.HUMAN);
    ObjectNode view = f.service.create(7, command);
    assertEquals(type.name(), view.path("state").path("type").asText());
    assertEquals(0, view.path("humanSeat").asInt());
    assertFalse(view.toString().contains("seed"));
    assertFalse(view.has("agentsBySeat"));
    assertEquals(1, f.moves.size());
    assertEquals(view.path("id"), f.service.create(7, command).path("id"));
    assertEquals(1, f.matches.size());
    assertEquals(1, f.service.matches(7).size());
    assertTrue(f.service.matches(8).isEmpty());
    assertEquals(view.path("id"), f.service.match(7, view.path("id").asText()).path("id"));
    assertEquals(404, assertThrows(GameException.class,
        () -> f.service.match(8, view.path("id").asText())).getCode());
    if (type == GameType.DOUDIZHU) {
      assertEquals(17, view.path("state").path("hands").path(0).size());
      assertEquals(0, view.path("state").path("hands").path(1).size());
      assertEquals(0, view.path("state").path("hands").path(2).size());
    }
  }

  @ParameterizedTest
  @EnumSource(value = GameType.class, names = {"WEREWOLF"}, mode = EnumSource.Mode.EXCLUDE)
  void Act_ValidCommand_CommitsOnceAndRejectsOldVersion(GameType type) {
    ObjectNode created = f.service.create(7, f.create(type, FirstPlayer.HUMAN));
    String id = created.path("id").asText();
    ObjectNode action = GameEngines.get(type.name()).legalActions(f.store.state(f.matches.get(id)), 0).get(0);
    Command command = new Command("action1", 0L, new Action(action));
    ObjectNode next = f.service.act(7, id, command);
    assertEquals(1, next.path("version").asLong());
    assertEquals(2, f.moves.size());
    assertEquals(next, f.service.act(7, id, command));
    assertEquals(409, assertThrows(GameException.class,
        () -> f.service.act(7, id, new Command("action2", 0L, new Action(action)))).getCode());
    assertEquals(404, assertThrows(GameException.class,
        () -> f.service.act(8, id, command)).getCode());
  }

  /** 狼人杀首个行动者由服务端洗牌决定，反复开局直到玩家席位先行动再验证提交语义。 */
  @Test
  void Act_Werewolf_CommitsOnceWhenHumanActsFirst() {
    String id = "";
    ObjectNode state = null;
    for (int attempt = 0; attempt < 50; attempt++) {
      id = f.service.create(7, f.create(GameType.WEREWOLF, FirstPlayer.HUMAN)).path("id").asText();
      state = f.store.state(f.matches.get(id));
      if (state.path("turn").asInt() == 0) {
        break;
      }
    }
    assertEquals(0, state.path("turn").asInt(), "未找到由玩家先行动的狼人杀开局");
    final String matchId = id;
    ObjectNode action = GameEngines.get("WEREWOLF").legalActions(state, 0).get(0);
    Command command = new Command("action1", 0L, new Action(action));
    ObjectNode next = f.service.act(7, matchId, command);
    assertEquals(1, next.path("version").asLong());
    // 夜间目标只保留在服务端状态里，公开动作列表不得泄露袭击或查验目标。
    com.fasterxml.jackson.databind.JsonNode lastMove =
        next.path("moves").path(next.path("moves").size() - 1);
    assertEquals("WEREWOLF_NIGHT", lastMove.path("action").path("type").asText());
    assertFalse(lastMove.path("action").has("targetSeat"));
    assertEquals(next, f.service.act(7, matchId, command));
    assertEquals(409, assertThrows(GameException.class,
        () -> f.service.act(7, matchId, new Command("action2", 0L, new Action(action)))).getCode());
    assertEquals(404, assertThrows(GameException.class, () -> f.service.act(8, matchId, command)).getCode());
  }

  @Test
  void Act_AiSeat_RejectsHumanIntent() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.AI)).path("id").asText();
    assertThrows(GameException.class, () -> f.service.act(7, id,
        new Command("a", 0L, new Action(object().put("type", "PLACE").put("row", 0).put("col", 0)))));
  }

  @Test
  void Act_CasFailure_DoesNotInsertEvent() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN)).path("id").asText();
    doReturn(0).when(f.mapper).casMatch(any());
    assertThrows(GameException.class, () -> f.service.act(7, id,
        new Command("a", 0L, new Action(object().put("type", "PLACE").put("row", 0).put("col", 0)))));
    assertEquals(1, f.moves.size());
  }

  @Test
  void Abandon_Repeated_PersistsOneFinalFrameAndEnablesReplay() {
    String id = f.service.create(7, f.create(GameType.AEROPLANE, FirstPlayer.HUMAN)).path("id").asText();
    assertThrows(GameException.class, () -> f.service.replay(7, id));
    assertThrows(GameException.class, () -> f.service.abandon(8, id));
    assertEquals("ABANDONED", f.service.abandon(7, id).path("status").asText());
    f.service.abandon(7, id);
    assertEquals(2, f.moves.size());
    ObjectNode replay = f.service.replay(7, id);
    assertEquals(2, replay.path("frames").size());
    assertFalse(replay.toString().contains("seed"));
    assertThrows(GameException.class, () -> f.service.replay(8, id));
  }

  @Test
  void Act_WinningMove_PersistsFinishedResultAndReplay() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN)).path("id").asText();
    Match row = f.matches.get(id);
    ObjectNode payload = read(row.payload);
    for (int col = 0; col < 4; col++) {
      ((com.fasterxml.jackson.databind.node.ArrayNode) payload.path("state").path("board").path(0))
          .set(col, object().numberNode(1));
    }
    row.payload = payload.toString();
    ObjectNode next = f.service.act(7, id, new Command("win", 0L,
        new Action(object().put("type", "PLACE").put("row", 0).put("col", 4))));
    assertEquals("FINISHED", next.path("status").asText());
    assertTrue(next.has("result"));
    assertEquals(2, f.service.replay(7, id).path("frames").size());
  }

  @Test
  void SaveAgent_ForeignId_IsolatedForUpdateDeleteAndCreateMatch() {
    long id = f.service.saveAgent(7, f.agent(), false).path("id").asLong();
    Agent owned = new Agent(id, "编辑", "robot", "激进", "", 3, null, null);
    assertEquals(1, f.service.agents(7).size());
    assertEquals("编辑", f.service.saveAgent(7, owned, true).path("name").asText());
    assertThrows(GameException.class, () -> f.service.saveAgent(8, owned, true));
    assertThrows(GameException.class, () -> f.service.deleteAgent(8, id));
    assertThrows(GameException.class, () -> f.service.create(8, new CreateMatch("foreign",
        GameType.GOMOKU, List.of(owned), Mode.HYBRID, FirstPlayer.HUMAN, "", false, null)));
    f.service.deleteAgent(7, id);
    assertTrue(f.service.agents(7).isEmpty());
    assertThrows(GameException.class, () -> f.service.saveAgent(7, owned, false));
  }

  @Test
  void Create_InvalidSeatCount_RejectsBeforePersistence() {
    assertThrows(GameException.class, () -> f.service.create(7, new CreateMatch("wrong",
        GameType.DOUDIZHU, List.of(f.agent()), Mode.HYBRID, FirstPlayer.HUMAN, "", false, null)));
    assertTrue(f.matches.isEmpty());
  }

  @Test
  void Settings_Boundary_RecordsVersionAndIdempotentSnapshot() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN)).path("id").asText();
    Settings input = new Settings("settings", 0L, Mode.TEXT_ONLY, "low", true, List.of(f.agent()));
    ObjectNode changed = f.service.settings(7, id, input);
    assertEquals("TEXT_ONLY", changed.path("mode").asText());
    assertEquals(1, changed.path("version").asLong());
    assertEquals(changed, f.service.settings(7, id, input));
    assertEquals(2, f.moves.size());
    assertThrows(GameException.class, () -> f.service.settings(7, id,
        new Settings("wrong", 0L, Mode.HYBRID, "", false, null)));
  }

  @Test
  void Settings_InFlight_RejectsConfigurationChange() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.AI)).path("id").asText();
    f.service.requestAi(7, id, 0);
    assertThrows(GameException.class, () -> f.service.settings(7, id,
        new Settings("blocked", 0L, Mode.HYBRID, "", false, null)));
  }

  @ParameterizedTest
  @EnumSource(FirstPlayer.class)
  void Create_FirstPlayerOptions_KeepOneHuman(FirstPlayer first) {
    ObjectNode match = f.service.create(7, f.create(GameType.GOMOKU, first));
    assertEquals(2, match.path("seats").size());
    int human = match.path("humanSeat").asInt();
    assertTrue(match.path("seats").path(human).path("human").asBoolean());
  }

  @Test
  void Catalog_AllTypes_ExposeRulesAndRejectUnknown() {
    assertEquals(9, f.service.catalog().size());
    assertThrows(IllegalArgumentException.class, () -> f.service.catalog("UNKNOWN"));
  }

  @Test
  void Create_UnknownVariant_RejectsBeforePersistence() {
    assertThrows(GameException.class, () -> f.service.create(7, new CreateMatch("variant",
        GameType.GO, List.of(f.agent()), Mode.HYBRID, FirstPlayer.HUMAN, "", false, "20")));
    assertThrows(GameException.class, () -> f.service.create(7, new CreateMatch("variant2",
        GameType.GOMOKU, List.of(f.agent()), Mode.HYBRID, FirstPlayer.HUMAN, "", false, "9")));
    assertTrue(f.matches.isEmpty());
  }

  @Test
  void Create_WerewolfVariant_MustMatchSeatCount() {
    assertThrows(GameException.class, () -> f.service.create(7, new CreateMatch("mismatch",
        GameType.WEREWOLF, java.util.Collections.nCopies(5, f.agent()), Mode.HYBRID,
        FirstPlayer.HUMAN, "", false, "8")));
    assertTrue(f.matches.isEmpty());
  }
}
