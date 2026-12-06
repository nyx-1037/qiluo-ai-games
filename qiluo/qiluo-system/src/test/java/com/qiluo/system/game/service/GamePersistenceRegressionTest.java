package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.Action;
import com.qiluo.common.game.GameContracts.Agent;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameContracts.CreateMatch;
import com.qiluo.common.game.GameContracts.FirstPlayer;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.common.game.GameContracts.Mode;
import com.qiluo.common.game.GameContracts.Settings;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRows.Usage;
import com.qiluo.system.game.engine.GameEngine;
import com.qiluo.system.game.engine.GameEngines;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 事件审计、跨午夜结算及管理固定样例的回归测试，不启动数据库。 */
class GamePersistenceRegressionTest {
  private GameServiceFixture f;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
  }

  @Test
  void Request_PreparationCrossesMidnight_SettlesOriginalReservationDate() {
    Payload model = f.model("TEXT");
    Agent agent = new Agent(null, "测试", "robot", "稳健", "", 2, model.id, null);
    String id = f.service.create(7, new CreateMatch("midnight", GameType.GOMOKU,
        List.of(agent), Mode.TEXT_ONLY, FirstPlayer.AI, "", false, null)).path("id").asText();
    f.clock.now = Instant.parse("2026-01-01T23:59:59Z");
    LocalDate original = LocalDate.of(2026, 1, 1);
    doAnswer(call -> {
      Usage usage = GameServiceFixture.copy(f.usage.get("7:" + original));
      f.clock.now = Instant.parse("2026-01-02T00:00:00Z");
      return usage;
    }).when(f.mapper).lockUsage(eq(7L), eq(original));
    when(f.gateway.call(any(), anyString(), any(), any())).thenReturn(
        new ModelGateway.Result(object().put("actionId", "A0").put("summary", "合法"), 4L, 2L));
    f.service.requestAi(7, id, 0);
    Job job = f.jobs.values().iterator().next();
    assertEquals(original.toString(), read(job.payload).path("usageDate").asText());
    assertEquals(1, f.usage.get("7:" + original).calls);
    f.queued.get(0).run();
    assertEquals("COMPLETED", f.jobs.get(job.id).phase);
    assertEquals(6, f.usage.get("7:" + original).tokens);
    assertFalse(f.usage.containsKey("7:2026-01-02"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"not-json", "[]", "{}", "{\"dailyCalls\":\"1000\"}",
      "{\"dailyCalls\":1000,\"dailyTokens\":1000000,\"rpm\":30,\"concurrency\":9}"})
  void Request_CorruptQuota_UsesLocalWithoutExternalRequest(String quota) {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.AI))
        .path("id").asText();
    f.quota = quota;
    assertEquals(GameException.QUOTA,
        assertThrows(GameException.class, f.billing::limits).getCode());
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    ObjectNode match = f.service.match(7, id);
    assertEquals("FALLBACK", match.path("job").path("phase").asText());
    assertTrue(match.path("job").path("message").asText().contains("额度服务不可用"));
    assertEquals(1, match.path("version").asLong());
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Test_InvalidFixedAnswer_ChargesUsageAndMarksFailure() {
    Payload model = f.model("TEXT");
    when(f.gateway.call(any(), anyString(), any(), any())).thenReturn(
        new ModelGateway.Result(object().put("actionId", "INVALID_PRIVATE_ANSWER"), 7L, 3L));
    var future = f.modelService.test(7, model.id);
    f.queued.get(0).run();
    assertThrows(CompletionException.class, future::join);
    ObjectNode bill = f.modelService.calls().get(0);
    assertEquals("FAILED", bill.path("status").asText());
    assertEquals(7, bill.path("inputTokens").asLong());
    assertEquals(3, bill.path("outputTokens").asLong());
    assertFalse(bill.path("estimated").asBoolean());
    assertFalse(bill.toString().contains("INVALID_PRIVATE_ANSWER"));
  }

  @Test
  void Replay_EventKindsAndVersions_PreservesAuditWithoutPrivateConfiguration() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN))
        .path("id").asText();
    Settings settings = new Settings("settings", 0L, Mode.TEXT_ONLY, "low", true, null);
    f.service.settings(7, id, settings);
    f.service.settings(7, id, settings);
    Command command = new Command("place", 1L,
        new Action(object().put("type", "PLACE").put("row", 7).put("col", 7)));
    f.service.act(7, id, command);
    f.service.act(7, id, command);
    f.service.abandon(7, id);
    ObjectNode replay = f.service.replay(7, id);
    assertEquals(4, replay.path("events").size());
    List<String> kinds = List.of("INITIAL", "SETTINGS", "ACTION", "ABANDON");
    for (int i = 0; i < kinds.size(); i++) {
      assertEquals(kinds.get(i), replay.path("events").path(i).path("eventType").asText());
      assertEquals(i, replay.path("events").path(i).path("seq").asInt());
      assertFalse(replay.path("events").path(i).path("ruleVersion").asText().isBlank());
      assertEquals(i == 0 ? 0 : 1,
          replay.path("events").path(i).path("configVersion").asLong());
    }
    assertEquals(1, read(f.matches.get(id).payload).path("moveCount").asLong());
    assertEquals("place", read(f.moves.get(2).payload).path("commandId").asText());
    assertEquals("low", read(f.moves.get(1).payload)
        .path("configuration").path("reasoningEffort").asText());
    assertFalse(replay.toString().contains("configuration"));
    assertFalse(replay.toString().contains("agentsBySeat"));
  }

  @Test
  void Replay_FixedDice_ReusesPersistedResultAfterRefresh() {
    String id = f.service.create(7, f.create(GameType.AEROPLANE, FirstPlayer.HUMAN))
        .path("id").asText();
    Match row = f.matches.get(id);
    ObjectNode payload = read(row.payload);
    ((ObjectNode) payload.get("state")).put("seed", 37L).put("rollIndex", 0L);
    row.payload = payload.toString();
    GameEngine engine = GameEngines.get("AEROPLANE");
    int expected = engine.apply(f.store.state(row), 0, object().put("type", "ROLL"))
        .path("dice").asInt();
    Command command = new Command("dice", 0L, new Action(object().put("type", "ROLL")));
    f.service.act(7, id, command);
    f.service.act(7, id, command);
    f.service.abandon(7, id);
    ObjectNode replay = f.service.replay(7, id);
    assertEquals(expected, replay.path("events").path(1).path("randomEvent").path("dice").asInt());
    assertEquals(expected, replay.path("frames").path(1).path("dice").asInt());
    assertEquals(replay, f.service.replay(7, id));
    assertEquals(1, read(f.moves.get(1).payload).path("state").path("rollIndex").asLong());
    assertFalse(replay.toString().contains("seed"));
    assertFalse(replay.toString().contains("rollIndex"));
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Apply_HistoryTruncated_KeepsCumulativeActionCount() {
    String id = f.service.create(7, f.create(GameType.AEROPLANE, FirstPlayer.HUMAN))
        .path("id").asText();
    GameEngine engine = GameEngines.get("AEROPLANE");
    for (int i = 0; i < 105; i++) {
      final int seq = i;
      f.tx.executeWithoutResult(status -> {
        Match row = f.store.owned(7, id, true);
        ObjectNode state = f.store.state(row);
        int seat = state.path("turn").asInt();
        f.store.apply(row, seat, engine.chooseLocal(state, seat, "稳健", 1),
            "history_" + seq, "LOCAL", null);
      });
    }
    ObjectNode saved = read(f.matches.get(id).payload);
    assertEquals(105, saved.path("moveCount").asLong());
    assertEquals(100, saved.path("moves").size());
    assertEquals(106, f.moves.size());
    assertEquals(105, read(f.moves.get(105).payload).path("moveCount").asLong());
  }

  @Test
  void View_ForeignTask_RejectsEvenForOwnedMatch() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.AI))
        .path("id").asText();
    f.service.requestAi(7, id, 0);
    Job job = GameServiceFixture.copy(f.jobs.values().iterator().next());
    job.userId = 8;
    assertThrows(GameException.class, () -> f.store.view(f.matches.get(id), job));
    job.userId = 7;
    job.matchId = "foreign-match";
    assertThrows(GameException.class, () -> f.store.view(f.matches.get(id), job));
  }

  @Test
  void Act_EventInsertRejected_ReportsConflictInsteadOfSuccess() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN))
        .path("id").asText();
    doReturn(0).when(f.mapper).insertMove(any());
    assertEquals(409, assertThrows(GameException.class, () -> f.service.act(7, id,
        new Command("event-failed", 0L,
            new Action(object().put("type", "PLACE").put("row", 1).put("col", 1)))))
        .getCode());
    // 内存事务替身不证明数据库回滚；此处只验证失败传播，真实 SQL 条件另测。
    assertEquals(1, f.moves.size());
  }
}
