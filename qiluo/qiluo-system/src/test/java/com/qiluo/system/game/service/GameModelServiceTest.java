package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.constant.CacheConstants;
import com.qiluo.common.game.GameContracts.*;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import com.qiluo.system.game.domain.GameRows.Payload;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 管理端掩码、配置版本、固定测试与配额变更。 */
class GameModelServiceTest {
  GameServiceFixture f;
  @BeforeEach void setup() { f = new GameServiceFixture(); }

  ModelInput input() {
    ModelInput input = new ModelInput();
    input.name = "测试配置"; input.kind = "TEXT"; input.provider = "OPENAI";
    input.baseUrl = "https://fixture.invalid/v1"; input.model = "fixture";
    input.enabled = true; input.credentialType = "ENV"; input.credential = "QILUO_GAME_MODEL_TEST";
    input.structuredOutput = "JSON_SCHEMA"; input.thinkingType = "NONE";
    input.maxTokens = 2048; input.contextTokens = 8192; input.timeoutSeconds = 10;
    return input;
  }

  @Test
  void Save_NewConfiguration_RemovesCredentialFromPayloadAndMasksOutput() {
    when(f.security.storeCredential(anyString(), anyString())).thenReturn("env:QILUO_GAME_MODEL_TEST");
    ObjectNode result = f.modelService.save(input(), false);
    assertEquals("********", result.path("credential").asText());
    Payload saved = f.models.get(result.path("id").asLong());
    assertFalse(read(saved.payload).has("credential"));
    assertEquals("env:QILUO_GAME_MODEL_TEST", saved.credential);
    assertTrue(result.path("configured").asBoolean());
    assertEquals("", f.modelService.models(false).get(0).path("baseUrl").asText());
    assertEquals("", f.modelService.models(false).get(0).path("credential").asText());
    assertFalse(f.modelService.models(true).toString().contains("QILUO_GAME_MODEL_TEST"));
  }

  @Test
  void Save_MaskedUpdate_KeepsCredentialAndChecksCas() {
    Payload model = f.model("TEXT");
    ModelInput input = input(); input.id = model.id; input.version = 0L; input.credential = "********";
    ObjectNode updated = f.modelService.save(input, true);
    assertEquals(1, updated.path("version").asLong());
    assertEquals(model.credential, f.models.get(model.id).credential);
    verify(f.security, never()).storeCredential(anyString(), anyString());
    assertThrows(GameException.class, () -> f.modelService.save(input, true));
    input.version = 1L; input.credentialType = "ENCRYPTED";
    assertThrows(GameException.class, () -> f.modelService.save(input, true));
  }

  @Test
  void Save_NoCredential_AllowsLocalOnlyConfiguration() {
    ModelInput input = input(); input.credential = "";
    ObjectNode result = f.modelService.save(input, false);
    assertFalse(result.path("configured").asBoolean());
    assertEquals("", result.path("credential").asText());
  }

  @Test
  void Save_InvalidProtocolOrIdentity_Rejects() {
    ModelInput input = input(); input.provider = "TYPESAFE";
    assertThrows(GameException.class, () -> f.modelService.save(input, false));
    input.provider = "OPENAI";
    assertThrows(GameException.class, () -> f.modelService.save(input, true));
    input.id = 999L; input.version = 0L;
    assertThrows(GameException.class, () -> f.modelService.save(input, true));
  }

  @Test
  void Delete_ExistingAndMissing_ReportsCorrectResult() {
    Payload model = f.model("TEXT");
    f.modelService.delete(model.id);
    assertThrows(GameException.class, () -> f.modelService.delete(model.id));
  }

  @Test
  void ValidateAgents_DisabledOrWrongKind_RejectsSelection() {
    Payload model = f.model("TEXT");
    Agent wrong = new Agent(null, "测试", "robot", "稳健", "", 2, null, model.id);
    assertThrows(GameException.class, () -> f.modelService.validateAgents(List.of(wrong)));
    model.payload = read(model.payload).put("enabled", false).toString();
    Agent disabled = new Agent(null, "测试", "robot", "稳健", "", 2, model.id, null);
    assertThrows(GameException.class, () -> f.modelService.validateAgents(List.of(disabled)));
    assertTrue(f.modelService.models(false).isEmpty());
    assertEquals(1, f.modelService.models(true).size());
  }

  @Test
  void Snapshot_CapabilitySpecificThinking_UsesOnlySupportedFields() {
    Payload text = f.model("TEXT");
    text.payload = read(text.payload).put("thinkingType", "REASONING_EFFORT").toString();
    Payload decision = f.model("DECISION");
    decision.payload = read(decision.payload).put("thinkingType", "ENABLE_THINKING").toString();
    ObjectNode snapshot = f.modelService.snapshot(object().put("textModelId", text.id)
        .put("decisionModelId", decision.id), object().put("reasoningEffort", "low").put("thinkingEnabled", true));
    assertEquals("low", snapshot.path("TEXT").path("reasoningEffort").asText());
    assertTrue(snapshot.path("DECISION").path("thinkingEnabled").asBoolean());
    when(f.security.configured(anyString())).thenReturn(false);
    assertTrue(f.modelService.snapshot(object().put("textModelId", text.id), object()).isEmpty());
  }

  @Test
  void Test_FixedSample_UsesExecutorAndIndependentMetering() {
    Payload model = f.model("TEXT");
    when(f.gateway.call(any(), anyString(), any(), any())).thenAnswer(call -> {
      ObjectNode context = call.getArgument(2);
      assertEquals(1, context.path("candidates").size());
      assertEquals("A", context.path("candidates").path(0).path("id").asText());
      return new ModelGateway.Result(object().put("actionId", "A"), 10L, 2L);
    });
    var future = f.modelService.test(7, model.id);
    assertFalse(future.isDone());
    f.queued.get(0).run();
    assertEquals("固定样例测试通过", future.join());
    assertEquals(1, f.calls.size());
    assertNull(f.calls.values().iterator().next().matchId);
    assertEquals(12, f.modelService.quota(7).path("usedTokens").asLong());
  }

  @Test
  void Test_FullPoolOrMissingModel_RejectsWithoutNetwork() {
    f.executor = task -> { throw new RejectedExecutionException(); }; f.rebuild();
    Payload model = f.model("TEXT");
    assertEquals(GameException.QUEUED, assertThrows(GameException.class,
        () -> f.modelService.test(7, model.id)).getCode());
    assertThrows(GameException.class, () -> f.modelService.test(7, 999));
    verifyNoInteractions(f.gateway);
  }

  @Test
  void SaveQuota_Committed_ChangesLimitsAndInvalidatesCache() {
    ObjectNode quota = f.modelService.saveQuota(7, new Quota(4, 99999, 2, 1, 500, 500));
    assertEquals(4, quota.path("dailyCalls").asInt());
    assertEquals(0, quota.path("usedCalls").asInt());
    verify(f.cache).deleteObject(CacheConstants.SYS_CONFIG_KEY + "sys.game.quota");
    assertFalse(read(f.quota).has("usedCalls"));
  }

  @Test
  void Billing_UnknownUsage_UsesReservationEstimate() {
    Payload model = f.model("TEXT");
    when(f.gateway.call(any(), anyString(), any(), any()))
        .thenReturn(new ModelGateway.Result(object(), null, null));
    f.billing.call(7, null, read(model.payload), model.credential, object(), Duration.ofSeconds(1));
    assertEquals(10240, f.modelService.quota(7).path("usedTokens").asLong());
    assertTrue(f.modelService.calls().get(0).path("estimated").asBoolean());
  }

  @Test
  void Billing_RpmAndDailyLimits_PreventAdditionalExternalRequests() {
    Payload model = f.model("TEXT");
    f.quota = "{\"dailyCalls\":5,\"dailyTokens\":1000000,\"rpm\":1,\"concurrency\":1}";
    when(f.gateway.call(any(), anyString(), any(), any())).thenReturn(new ModelGateway.Result(object(), 1L, 1L));
    f.billing.call(7, null, read(model.payload), model.credential, object(), Duration.ofSeconds(1));
    assertThrows(GameException.class, () -> f.billing.call(7, null, read(model.payload),
        model.credential, object(), Duration.ofSeconds(1)));
    verify(f.gateway, times(1)).call(any(), anyString(), any(), any());
    f.quota = "{\"dailyCalls\":1,\"dailyTokens\":1,\"rpm\":10,\"concurrency\":1}";
    assertThrows(GameException.class, () -> f.billing.call(7, null, read(model.payload),
        model.credential, object(), Duration.ofSeconds(1)));
  }
}
