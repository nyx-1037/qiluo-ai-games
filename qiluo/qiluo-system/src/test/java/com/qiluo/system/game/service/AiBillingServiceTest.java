package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.FirstPlayer;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 计量边界与真实多线程调用竞争；供应商替身不访问网络。 */
class AiBillingServiceTest {
  GameServiceFixture f;
  ObjectNode config;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
    config = read(f.model("TEXT").payload);
  }

  ModelGateway.Result call() {
    return f.billing.call(7, null, config, "env:QILUO_GAME_MODEL_TEST", object(),
        Duration.ofSeconds(10));
  }

  ObjectNode bill() {
    return f.modelService.calls().get(0);
  }

  @Test
  void Call_PreflightRejected_RefundsAndDoesNotConsumeRpm() {
    f.quota = "{\"dailyCalls\":10,\"dailyTokens\":100000,\"rpm\":1,\"concurrency\":1}";
    doThrow(new ModelGateway.RequestFailure(false, null)).when(f.gateway)
        .call(any(), anyString(), any(), any());
    assertThrows(GameException.class, this::call);
    assertThrows(GameException.class, this::call);
    assertEquals(2, f.calls.size(), "请求前拒绝不能阻止下一次合法尝试");
    assertEquals("REJECTED", bill().path("status").asText());
    assertFalse(bill().path("actualRequest").asBoolean());
    assertFalse(bill().path("estimated").asBoolean());
    assertEquals(0, f.modelService.quota(7).path("usedCalls").asLong());
    assertEquals(0, f.modelService.quota(7).path("usedTokens").asLong());
  }

  @Test
  void Call_SentFailureWithUsage_RecordsActualModelAndUsage() {
    var observed = new ModelGateway.Result(object(), 12L, 3L, "resolved-model-v2", "request-123");
    doThrow(new ModelGateway.RequestFailure(true, observed)).when(f.gateway)
        .call(any(), anyString(), any(), any());
    assertThrows(GameException.class, this::call);
    assertEquals("FAILED", bill().path("status").asText());
    assertEquals("resolved-model-v2", bill().path("model").asText());
    assertEquals("request-123", bill().path("requestId").asText());
    assertEquals("fixture-model", bill().path("requestedModel").asText());
    assertTrue(bill().path("actualModelKnown").asBoolean());
    assertEquals(1, f.modelService.quota(7).path("usedCalls").asInt());
    assertEquals(15, f.modelService.quota(7).path("usedTokens").asInt());
  }

  @Test
  void Call_SemanticallyInvalidAnswer_ChargesObservedUsageButMarksFailure() {
    when(f.gateway.call(any(), anyString(), any(), any())).thenReturn(
        new ModelGateway.Result(object().put("actionId", "OUTSIDE"), 4L, 2L));
    assertThrows(GameException.class, () -> f.billing.call(7, null, config,
        "env:QILUO_GAME_MODEL_TEST", object(), Duration.ofSeconds(10),
        answer -> { throw new GameException(GameException.MODEL, "固定校验失败"); }));
    assertEquals("FAILED", bill().path("status").asText());
    assertEquals(6, f.modelService.quota(7).path("usedTokens").asInt());
    assertFalse(bill().toString().contains("OUTSIDE"));
  }

  @ParameterizedTest
  @ValueSource(longs = {-1, 1000000000})
  void Call_InvalidUsageAndIdentifiers_KeepsEstimateWithoutEcho(long tokens) {
    when(f.gateway.call(any(), anyString(), any(), any())).thenReturn(
        new ModelGateway.Result(object(), tokens, 3L, "含私密信息的非法标识", "bad\nidentifier"));
    call();
    assertTrue(bill().path("estimated").asBoolean());
    assertFalse(bill().path("actualModelKnown").asBoolean());
    assertFalse(bill().has("requestId"));
    assertEquals(10240, f.modelService.quota(7).path("usedTokens").asInt());
  }

  @Test
  void Call_ReservationStoreFailure_NeverEntersGateway() {
    doThrow(new DataAccessResourceFailureException("测试故障")).when(f.mapper)
        .ensureUsage(anyLong(), any());
    assertThrows(DataAccessResourceFailureException.class, this::call);
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Call_ExpiredBeforeTransport_RefundsWithoutGateway() {
    assertThrows(GameException.class, () -> f.billing.call(7, null, config,
        "env:QILUO_GAME_MODEL_TEST", object(), Duration.ZERO));
    verifyNoInteractions(f.gateway);
    assertEquals("REJECTED", bill().path("status").asText());
    assertEquals(0, f.modelService.quota(7).path("usedTokens").asInt());
  }

  @Test
  void Call_DisabledOwner_DeniesBeforeReservation() {
    doReturn(null).when(f.mapper).lockOwner(7);
    assertEquals(403, assertThrows(GameException.class, this::call).getCode());
    assertTrue(f.calls.isEmpty());
    verifyNoInteractions(f.gateway);
  }

  @Test
  void Call_AdminTestInFlightAcrossMidnight_BlocksSecondTestAndGameTask() throws Exception {
    f.clock.now = Instant.parse("2026-01-01T23:59:59Z");
    String match = f.service.create(7, f.create(GameType.GOMOKU, FirstPlayer.AI)).path("id").asText();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var workers = Executors.newSingleThreadExecutor();
    when(f.gateway.call(any(), anyString(), any(), any())).thenAnswer(invocation -> {
      assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
      entered.countDown();
      assertTrue(release.await(5, TimeUnit.SECONDS));
      return new ModelGateway.Result(object(), 1L, 1L);
    });
    try {
      var running = workers.submit(this::call);
      assertTrue(entered.await(5, TimeUnit.SECONDS));
      f.clock.now = f.clock.now.plusSeconds(2);
      assertEquals(GameException.QUOTA, assertThrows(GameException.class, this::call).getCode());
      assertEquals(GameException.QUEUED,
          assertThrows(GameException.class, () -> f.service.requestAi(7, match, 0)).getCode());
      assertTrue(f.jobs.isEmpty());
      assertEquals(1, f.calls.size());
      release.countDown();
      running.get(5, TimeUnit.SECONDS);
      assertEquals("SUCCESS", bill().path("status").asText());
      assertEquals(2, f.usage.get("7:2026-01-01").tokens);
    } finally {
      release.countDown();
      workers.shutdownNow();
    }
  }
}
