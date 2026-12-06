package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.*;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import com.qiluo.system.game.domain.GameRows.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 模型账本与任务生命周期，使用真实编排服务及纯替身依赖。 */
class AiJobServiceTest {
  GameServiceFixture f;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
  }

  String configured(Mode mode) {
    Payload text = f.model("TEXT");
    Payload decision = f.model("DECISION");
    Agent agent = new Agent(null, "模型席位", "robot", "稳健", "", 2, text.id, decision.id);
    return f.service.create(7, new CreateMatch("configured", GameType.GOMOKU, List.of(agent),
        mode, FirstPlayer.AI, "", false, null)).path("id").asText();
  }

  void validGateway() {
    when(f.gateway.call(any(), anyString(), any(), any())).thenAnswer(call -> {
      assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "网络期间不得持有事务");
      ObjectNode config = call.getArgument(0);
      ObjectNode context = call.getArgument(2);
      ObjectNode answer = object().put("actionId", "A0").put("summary", "优先合法动作");
      if (config.path("kind").asText().equals("DECISION")) {
        ObjectNode distribution = answer.putObject("probabilities");
        for (int i = 0; i < context.path("candidates").size(); i++) {
          distribution.put("A" + i, i == 0 ? 1 : 0);
        }
      }
      return new ModelGateway.Result(answer, 100L, 20L);
    });
  }

  @ParameterizedTest
  @EnumSource(Mode.class)
  void Request_ValidModes_ReservesAndAccountsEachActualRequest(Mode mode) {
    String id = configured(mode);
    validGateway();
    ObjectNode first = f.service.requestAi(7, id, 0);
    assertEquals("QUEUED", first.path("job").path("phase").asText());
    ObjectNode duplicate = f.service.requestAi(7, id, 0);
    assertEquals(first.path("job").path("id"), duplicate.path("job").path("id"));
    assertEquals(1, f.jobs.size());
    assertEquals(1, f.queued.size(), "重复请求不能重复入队");
    int count = mode == Mode.HYBRID ? 2 : 1;
    assertEquals(count, f.modelService.quota(7).path("usedCalls").asInt());
    assertEquals(count * 10240, f.modelService.quota(7).path("usedTokens").asLong());
    f.queued.get(0).run();
    f.jobService.run(first.path("job").path("id").asText());
    ObjectNode completed = f.service.match(7, id);
    assertEquals("COMPLETED", completed.path("job").path("phase").asText());
    assertEquals(mode.name(), completed.path("moves").path(0).path("source").asText());
    assertEquals(1, completed.path("version").asLong());
    assertEquals(count, f.calls.size());
    assertEquals(count * 120, f.modelService.quota(7).path("usedTokens").asLong());
    assertEquals(completed.path("job").path("id"), f.service.requestAi(7, id, 0).path("job").path("id"));
    assertFalse(completed.toString().contains("credential"));
    assertFalse(completed.toString().contains("candidates"));
    assertEquals(1, f.queued.size(), "结束后不能自行派发下一任务");
    f.service.abandon(7, id);
    assertEquals(1, f.service.replay(7, id).path("decisions").size());
  }

  @Test
  void Run_TextFailure_UsesDecisionAndConservativelyAccountsUnknownUsage() {
    String id = configured(Mode.HYBRID);
    validGateway();
    // 覆盖既有 Answer 时不能通过 when 触发该 Answer。
    doThrow(new IllegalStateException("测试供应商异常")).when(f.gateway)
        .call(argThat(c -> c != null && c.path("kind").asText().equals("TEXT")),
            anyString(), any(), any());
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    assertEquals("DECISION_ONLY", f.service.match(7, id).path("moves").path(0).path("source").asText());
    assertEquals(2, f.calls.size());
    assertEquals(10360, f.modelService.quota(7).path("usedTokens").asLong());
    assertTrue(f.modelService.calls().stream().anyMatch(c -> c.path("estimated").asBoolean()));
  }

  @Test
  void Run_InvalidOutputs_FallsBackWithoutChangingIllegalState() {
    String id = configured(Mode.HYBRID);
    when(f.gateway.call(any(), anyString(), any(), any()))
        .thenReturn(new ModelGateway.Result(object().put("actionId", "OUTSIDE"), null, null));
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    ObjectNode view = f.service.match(7, id);
    assertEquals("FALLBACK", view.path("job").path("phase").asText());
    assertEquals(1, view.path("version").asLong());
    assertEquals(20480, f.modelService.quota(7).path("usedTokens").asLong());
    assertTrue(f.modelService.calls().stream().allMatch(c -> c.path("status").asText().equals("FAILED")));
  }

  @Test
  void Run_NoCredentials_CompletesLocallyWithoutPaidCalls() {
    String id = f.service.create(7, f.create(GameType.DOUDIZHU, FirstPlayer.AI)).path("id").asText();
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    assertEquals("FALLBACK", f.service.match(7, id).path("job").path("phase").asText());
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Request_QuotaExhausted_LocalFallbackAndNoReservation() {
    String id = configured(Mode.HYBRID);
    f.quota = "{\"dailyCalls\":1,\"dailyTokens\":1,\"rpm\":30,\"concurrency\":1}";
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    assertEquals("FALLBACK", f.service.match(7, id).path("job").path("phase").asText());
    assertEquals(0, f.modelService.quota(7).path("usedCalls").asInt());
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Request_QuotaStorageUnavailable_UsesUnbilledRuleFallback() {
    String id = configured(Mode.HYBRID);
    doThrow(new DataAccessResourceFailureException("测试额度不可用"))
        .when(f.mapper).ensureUsage(anyLong(), any());
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    assertEquals("FALLBACK", f.service.match(7, id).path("job").path("phase").asText());
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Request_ExecutorFull_CompletesRuleMoveAndReleasesReservation() {
    f.executor = task -> { throw new RejectedExecutionException(); };
    f.rebuild();
    String id = configured(Mode.HYBRID);
    ObjectNode view = f.service.requestAi(7, id, 0);
    assertEquals("FALLBACK", view.path("job").path("phase").asText());
    assertEquals(0, f.modelService.quota(7).path("usedCalls").asInt());
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Request_DuplicateDuringCallAndFullPool_DoesNotTakeOverRunningJob() {
    String id = configured(Mode.TEXT_ONLY);
    when(f.gateway.call(any(), anyString(), any(), any())).thenAnswer(call -> {
      f.executor = task -> { throw new RejectedExecutionException(); };
      f.rebuild();
      ObjectNode duplicate = f.service.requestAi(7, id, 0);
      assertEquals("ANALYZING", duplicate.path("job").path("phase").asText());
      assertEquals(0, duplicate.path("version").asInt());
      return new ModelGateway.Result(object().put("actionId", "A0").put("summary", ""), 3L, 2L);
    });
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    assertEquals("COMPLETED", f.service.match(7, id).path("job").path("phase").asText());
    assertEquals(1, f.calls.size());
  }

  @Test
  void Request_MidnightWithAnotherActiveMatch_RejectsNewJobWithoutReservation() {
    f.clock.now = Instant.parse("2026-01-01T23:59:59Z");
    String id = configured(Mode.TEXT_ONLY);
    String another = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.AI)).path("id").asText();
    f.service.requestAi(7, id, 0);
    f.clock.now = f.clock.now.plusSeconds(2);
    assertEquals(GameException.QUEUED,
        assertThrows(GameException.class, () -> f.service.requestAi(7, another, 0)).getCode());
    assertEquals(1, f.jobs.size());
    validGateway();
    f.queued.get(0).run();
    Usage yesterday = f.mapper.usage(7, LocalDate.parse("2026-01-01"));
    assertEquals(1, yesterday.calls);
    assertEquals(120, yesterday.tokens);
    assertEquals(0, f.modelService.quota(7).path("usedCalls").asInt());
  }

  @Test
  void Recover_ExpiredQueuedTask_UsesRulesOnceAndNeverChargesAgain() {
    String id = configured(Mode.HYBRID);
    f.service.requestAi(7, id, 0);
    f.clock.now = f.clock.now.plusSeconds(51);
    f.jobService.recoverExpired();
    f.jobService.recoverExpired();
    f.queued.get(0).run();
    assertEquals(1, f.service.match(7, id).path("version").asInt());
    assertEquals(0, f.modelService.quota(7).path("usedCalls").asInt());
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Run_AbandonDuringCall_DiscardsLateAnswerButKeepsBill() {
    String id = configured(Mode.TEXT_ONLY);
    when(f.gateway.call(any(), anyString(), any(), any())).thenAnswer(call -> {
      f.service.abandon(7, id);
      return new ModelGateway.Result(object().put("actionId", "A0").put("summary", ""), 3L, 2L);
    });
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    ObjectNode view = f.service.match(7, id);
    assertEquals("ABANDONED", view.path("status").asText());
    assertEquals("CANCELLED", view.path("job").path("phase").asText());
    assertEquals(0, view.path("moves").size());
    assertEquals(5, f.modelService.quota(7).path("usedTokens").asLong());
  }

  @Test
  void Run_TotalDeadlineExceeded_DiscardsModelAndRecoversLocally() {
    String id = configured(Mode.TEXT_ONLY);
    when(f.gateway.call(any(), anyString(), any(), any())).thenAnswer(call -> {
      f.clock.now = f.clock.now.plusSeconds(51);
      return new ModelGateway.Result(object().put("actionId", "A0").put("summary", ""), 3L, 2L);
    });
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    assertEquals(0, f.service.match(7, id).path("version").asLong());
    f.jobService.recoverExpired();
    assertEquals("FALLBACK", f.service.match(7, id).path("job").path("phase").asText());
    assertEquals(1, f.calls.size());
  }

  @Test
  void Request_HumanOrForeignOrStale_RejectsBeforeQueue() {
    String id = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.HUMAN)).path("id").asText();
    assertThrows(GameException.class, () -> f.service.requestAi(8, id, 0));
    assertThrows(GameException.class, () -> f.service.requestAi(7, id, 0));
    assertThrows(GameException.class, () -> f.service.requestAi(7, id, 1));
    assertTrue(f.jobs.isEmpty());
  }

  @Test
  void Run_UniqueRoll_UsesRuleDirectWithoutCalls() {
    String id = f.service.create(7, f.create(GameType.AEROPLANE, FirstPlayer.AI)).path("id").asText();
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    assertEquals("RULE_DIRECT", f.service.match(7, id).path("moves").path(0).path("source").asText());
    verifyNoInteractions(f.gateway);
  }
}
