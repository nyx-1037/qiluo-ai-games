package com.qiluo.framework.game;

import static com.qiluo.common.game.AdventureModelProtocol.object;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureModelProtocol;
import com.qiluo.common.game.spi.ModelGateway;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 真实受控 HTTP 通道的本机替身测试，不访问供应商，也不启动应用服务。 */
class AdventureModelHttpTest {
  private final ModelHttpTest http = new ModelHttpTest();

  @BeforeEach
  void setup() throws Exception {
    http.setup();
  }

  @AfterEach
  void close() {
    http.close();
  }

  private ObjectNode context(String purpose) {
    return object().put("_purpose", purpose).put("material", "一段友好的公共邮路故事");
  }

  @ParameterizedTest
  @ValueSource(strings = {"JSON_SCHEMA", "JSON_OBJECT", "TEXT"})
  void Call_IndependentReviewPrompt_UsesOwnSchemaAndObservedUsage(String mode) {
    http.content = "{\"verdict\":\"ALLOW\",\"reason\":\"NONE\"}";
    var result = http.gateway.call(http.config("TEXT").put("structuredOutput", mode),
        "env:QILUO_GAME_MODEL_TEST", context(AdventureModelProtocol.INPUT), Duration.ofSeconds(3));
    assertEquals(12L, result.inputTokens());
    assertEquals(3L, result.outputTokens());
    assertEquals("actual-fixture-model", result.actualModel());
    ObjectNode request = http.requests.get(0);
    assertTrue(request.path("messages").path(0).path("content").asText().contains("独立"));
    assertFalse(request.path("stream").asBoolean());
    assertFalse(request.has("tools"));
    assertFalse(request.toString().contains("actionId"));
    if (mode.equals("JSON_SCHEMA")) {
      assertTrue(request.path("response_format").path("json_schema").path("schema")
          .path("properties").has("verdict"));
    }
    assertEquals(1, http.hits.get());
  }

  @Test
  void Call_UnknownPurposeOrDecisionKind_RejectsBeforeSend() {
    assertThrows(ModelGateway.RequestFailure.class, () -> http.gateway.call(http.config("TEXT"),
        "env:QILUO_GAME_MODEL_TEST", context("CUSTOM_PROMPT"), Duration.ofSeconds(3)));
    assertThrows(ModelGateway.RequestFailure.class, () -> http.gateway.call(http.config("DECISION"),
        "env:QILUO_GAME_MODEL_TEST", context(AdventureModelProtocol.SCENE), Duration.ofSeconds(3)));
    assertEquals(0, http.hits.get());
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"verdict\":\"ALLOW\",\"reason\":\"NONE\",\"safe\":true}",
      "{\"verdict\":\"ALLOW\",\"verdict\":\"BLOCK\",\"reason\":\"NONE\"}",
      "{\"verdict\":\"ALLOW\",\"reason\":\"NONE\"}{}", "[]"})
  void Call_InvalidReviewStructure_PreservesObservedBillingAndNeverRetries(String invalid) {
    http.content = invalid;
    var failed = assertThrows(ModelGateway.RequestFailure.class, () -> http.gateway.call(http.config("TEXT"),
        "env:QILUO_GAME_MODEL_TEST", context(AdventureModelProtocol.OUTPUT), Duration.ofSeconds(3)));
    assertTrue(failed.sent());
    assertEquals(12L, failed.observed().inputTokens());
    assertEquals(1, http.hits.get());
  }

  @Test
  void Call_IndependentLengthBudget_DoesNotRelaxLegacy8192Limit() {
    ObjectNode scene = object().put("title", "新场景").put("text", "文".repeat(2800));
    scene.putArray("entities").add("hero");
    scene.putArray("options");
    scene.putObject("challenge").put("kind", "OBSERVATION").put("targetId", "hero")
        .put("prompt", "回顾已完成旅程").putArray("choiceIds");
    http.content = scene.toString().replace("文", "\\u6587");
    var result = http.gateway.call(http.config("TEXT"), "env:QILUO_GAME_MODEL_TEST",
        context(AdventureModelProtocol.SCENE), Duration.ofSeconds(3));
    assertEquals(2800, result.answer().path("text").asText().length());
    assertThrows(ModelGateway.RequestFailure.class, () -> http.gateway.call(http.config("TEXT"),
        "env:QILUO_GAME_MODEL_TEST", http.context(), Duration.ofSeconds(3)));
    assertEquals(2, http.hits.get());
  }

  @Test
  void Call_TooSmallContext_RejectsBeforeBillingSend() {
    var failure = assertThrows(ModelGateway.RequestFailure.class, () -> http.gateway.call(
        http.config("TEXT").put("contextTokens", 32), "env:QILUO_GAME_MODEL_TEST",
        context(AdventureModelProtocol.PLAN), Duration.ofSeconds(3)));
    assertFalse(failure.sent());
    assertEquals(0, http.hits.get());
  }

  @Test
  void Call_ThinkingCapabilityAndRefusal_NeverEnablesHiddenGeneration() {
    http.content = "{\"choiceId\":\"TALK\",\"needsInput\":false}";
    http.gateway.call(http.config("TEXT").put("thinkingType", "ENABLE_THINKING"),
        "env:QILUO_GAME_MODEL_TEST", context(AdventureModelProtocol.INTENT), Duration.ofSeconds(3));
    assertFalse(http.requests.get(0).path("enable_thinking").asBoolean());
    http.refusal = true;
    var failure = assertThrows(ModelGateway.RequestFailure.class, () -> http.gateway.call(http.config("TEXT"),
        "env:QILUO_GAME_MODEL_TEST", context(AdventureModelProtocol.INTENT), Duration.ofSeconds(3)));
    assertTrue(failure.sent());
    assertEquals(2, http.hits.get());
  }
}
