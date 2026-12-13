package com.qiluo.framework.game;

import static com.qiluo.system.game.infrastructure.GameJson.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import com.qiluo.system.game.engine.GameEngines;
import com.qiluo.system.game.service.AiDecisionService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 本机 HTTP 协议测试，不启动 Spring Boot，不请求真实供应商。 */
class ModelHttpTest {
  HttpServer server;
  java.util.concurrent.ExecutorService serverPool;
  String origin;
  GameModelGateway gateway;
  GameModelSecurity security;
  final List<ObjectNode> requests = java.util.Collections.synchronizedList(new ArrayList<>());
  final AtomicInteger hits = new AtomicInteger();
  int status = 200;
  long delay;
  String finish = "stop";
  String content = "{\"actionId\":\"A0\",\"summary\":\"合法选择\"}";
  boolean refusal;
  boolean malformedProbability;
  boolean missingUsage;
  final String credential = UUID.randomUUID().toString();

  @BeforeEach
  void setup() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    serverPool = Executors.newCachedThreadPool();
    server.setExecutor(serverPool);
    origin = "http://127.0.0.1:" + server.getAddress().getPort();
    server.createContext("/", this::handle);
    server.start();
    security = new GameModelSecurity(origin, origin,
        key -> key.equals("QILUO_GAME_MODEL_TEST") ? credential : null);
    gateway = new GameModelGateway(security);
  }

  @AfterEach
  void close() {
    server.stop(0);
    serverPool.shutdownNow();
  }

  void handle(HttpExchange exchange) throws IOException {
    hits.incrementAndGet();
    ObjectNode request = read(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    request.put("testPath", exchange.getRequestURI().getPath());
    requests.add(request);
    assertEquals("Bearer " + credential, exchange.getRequestHeaders().getFirst("Authorization"));
    try {
      if (delay > 0) { Thread.sleep(delay); }
      ObjectNode response = object().put("model", "actual-fixture-model");
      if (exchange.getRequestURI().getPath().endsWith("chat/completions")) {
        response.put("id", "fixture").put("object", "chat.completion").put("created", 1);
        ObjectNode choice = response.putArray("choices").addObject().put("index", 0).put("finish_reason", finish);
        ObjectNode message = choice.putObject("message").put("role", "assistant")
            .put("reasoning_content", "私有思考不应出现在结果中");
        if (content != null) { message.put("content", content); }
        if (refusal) { message.put("refusal", "拒绝"); }
        if (!missingUsage) {
          response.putObject("usage").put("prompt_tokens", 12).put("completion_tokens", 3).put("total_tokens", 15);
        }
      } else {
        response.put("request_id", "decision-fixture");
        ObjectNode answers = response.putObject("answers");
        request.path("questions").fields().forEachRemaining(entry -> {
          JsonNode question = entry.getValue();
          String type = question.path("type").asText();
          ObjectNode answer = answers.putObject(entry.getKey()).put("type", type).put("confidence", 0.9);
          if (type.equals("noul")) {
            answer.put("noul", 0.8);
          } else if (type.equals("score")) {
            answer.put("score", 0.5);
            answer.putObject("probabilities").put("0", 0.5).put("1", 0.5);
          } else {
            ObjectNode probabilities = answer.putObject("probabilities");
            var keys = question.path("criteria").fieldNames();
            boolean first = true;
            while (keys.hasNext()) {
              String key = keys.next();
              if (first) { answer.put("choice", key); }
              probabilities.put(key, first ? (malformedProbability ? 5 : 1) : 0);
              first = false;
            }
          }
        });
        if (!missingUsage) { response.putObject("usage").put("input_tokens", 9).put("output_tokens", 2); }
      }
      byte[] bytes = response.toString().getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      if (status == 302) { exchange.getResponseHeaders().set("Location", origin + "/redirected"); }
      exchange.sendResponseHeaders(status, bytes.length);
      exchange.getResponseBody().write(bytes);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } finally {
      exchange.close();
    }
  }

  ObjectNode config(String kind) {
    return object().put("kind", kind).put("provider", kind.equals("TEXT") ? "OPENAI" : "TYPESAFE")
        .put("baseUrl", origin + (kind.equals("TEXT") ? "/v1" : "/v1/systemone"))
        .put("model", "fixture").put("maxTokens", 64).put("contextTokens", 8192)
        .put("thinkingType", "NONE").put("structuredOutput", "JSON_SCHEMA");
  }

  ObjectNode context() {
    ObjectNode context = object().put("state", "本机固定样例");
    context.putArray("candidates").add(object().put("id", "A0").put("description", "合法动作"));
    return context;
  }

  @ParameterizedTest
  @ValueSource(strings = {"JSON_SCHEMA", "JSON_OBJECT", "TEXT"})
  void Call_StructuredModes_UsesSdkAndFinalContentOnly(String mode) {
    var result = gateway.call(config("TEXT").put("structuredOutput", mode),
        "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3));
    assertEquals("A0", result.answer().path("actionId").asText());
    assertFalse(result.answer().toString().contains("私有思考"));
    assertEquals(12L, result.inputTokens());
    assertEquals(3L, result.outputTokens());
    assertEquals("actual-fixture-model", result.actualModel());
    assertEquals("fixture", result.requestId());
    ObjectNode request = requests.get(0);
    assertEquals("/v1/chat/completions", request.path("testPath").asText());
    assertEquals(2, request.path("messages").size());
    if (mode.equals("JSON_SCHEMA")) {
      assertEquals("json_schema", request.path("response_format").path("type").asText());
      assertTrue(request.path("response_format").path("json_schema").path("strict").asBoolean());
    } else if (mode.equals("JSON_OBJECT")) {
      assertEquals("json_object", request.path("response_format").path("type").asText());
    } else {
      assertFalse(request.has("response_format"));
    }
    assertEquals(1, hits.get());
  }

  @ParameterizedTest
  @ValueSource(strings = {"NONE", "REASONING_EFFORT", "ENABLE_THINKING"})
  void Call_ThinkingCapabilities_OnlySendsSupportedFields(String capability) {
    gateway.call(config("TEXT").put("thinkingType", capability).put("reasoningEffort", "low")
        .put("thinkingEnabled", true), "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3));
    ObjectNode request = requests.get(0);
    assertEquals(capability.equals("REASONING_EFFORT"), request.has("reasoning_effort"));
    assertEquals(capability.equals("ENABLE_THINKING"), request.has("enable_thinking"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"length", "content_filter", "tool_calls"})
  void Call_TruncatedOrFiltered_RejectsWithoutRetry(String finishReason) {
    finish = finishReason;
    ModelGateway.RequestFailure failure = assertThrows(ModelGateway.RequestFailure.class,
        () -> gateway.call(config("TEXT"), "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3)));
    assertTrue(failure.sent());
    assertEquals(12L, failure.observed().inputTokens());
    assertEquals("actual-fixture-model", failure.observed().actualModel());
    assertTrue(failure.observed().answer().isEmpty());
    assertEquals(1, hits.get());
  }

  @Test
  void Call_OnlyReasoningOrRefusal_Rejects() {
    content = null;
    assertThrows(GameException.class, () -> gateway.call(config("TEXT"),
        "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3)));
    content = "{}"; refusal = true;
    assertThrows(GameException.class, () -> gateway.call(config("TEXT"),
        "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3)));
    assertEquals(2, hits.get());
  }

  @ParameterizedTest
  @ValueSource(strings = {"```json\n{}\n```", "{}{}", "{\"actionId\":\"A0\",\"actionId\":\"A1\"}"})
  void Call_MalformedFinalJson_Rejects(String invalid) {
    content = invalid;
    assertThrows(GameException.class, () -> gateway.call(config("TEXT"),
        "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3)));
  }

  @ParameterizedTest
  @ValueSource(ints = {429, 500, 302})
  void Call_NetworkFailureOrRedirect_OneAttemptOnly(int responseStatus) {
    status = responseStatus;
    ModelGateway.RequestFailure failure = assertThrows(ModelGateway.RequestFailure.class,
        () -> gateway.call(config("TEXT"), "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3)));
    assertTrue(failure.sent());
    assertNull(failure.observed());
    assertEquals(1, hits.get());
  }

  @Test
  void Call_Timeout_StopsWithinDeadline() {
    // 先完成 SDK 类加载，计时只验证网络超时，不把首次类验证和 JIT 当成网络等待。
    gateway.call(config("TEXT"), "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3));
    requests.clear();
    hits.set(0);
    delay = 1000;
    long start = System.nanoTime();
    assertThrows(GameException.class, () -> gateway.call(config("TEXT"),
        "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofMillis(100)));
    assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() < 1500);
    assertTrue(hits.get() <= 1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/v1/systemone", "/compatible-mode/v1/systemone"})
  void Call_SystemOneProviders_UseNamedQuestionsAndIndependentPath(String path) {
    ObjectNode config = config("DECISION").put("baseUrl", origin + path)
        .put("provider", path.startsWith("/compatible") ? "ALIYUN" : "TYPESAFE");
    var result = gateway.call(config, "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3));
    assertEquals("A0", result.answer().path("actionId").asText());
    assertEquals(9L, result.inputTokens());
    assertEquals(2L, result.outputTokens());
    assertEquals("actual-fixture-model", result.actualModel());
    assertEquals("decision-fixture", result.requestId());
    assertEquals(path, requests.get(0).path("testPath").asText());
    assertEquals("choice", requests.get(0).path("questions").path("action").path("type").asText());
    assertTrue(requests.get(0).path("questions").path("action").path("criteria").has("A0"));
    assertFalse(requests.get(0).has("messages"));
    assertFalse(requests.get(0).path("state").has("candidates"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"TEXT", "DECISION"})
  void Call_HostedContext_DeclaresDelegationInFixedInstructionOnly(String kind) {
    gateway.call(config(kind), "env:QILUO_GAME_MODEL_TEST", context().put("autopilot", true),
        Duration.ofSeconds(3));
    gateway.call(config(kind), "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3));
    assertTrue(instruction(requests.get(0), kind).contains("代替玩家托管其席位"));
    assertTrue(instruction(requests.get(0), kind).contains("只能使用该席位可见的信息与合法候选"));
    // 普通回合（含对手席位）的固定指令与请求体都不出现托管声明。
    assertFalse(instruction(requests.get(1), kind).contains("托管"));
    assertFalse(requests.get(1).toString().contains("autopilot"));
    assertEquals(2, hits.get());
  }

  private static String instruction(ObjectNode request, String kind) {
    return kind.equals("TEXT")
        ? request.path("messages").path(0).path("content").asText()
        : request.path("questions").path("action").path("instructions").asText();
  }

  @Test
  void Call_SystemOneBadProbability_Rejects() {
    malformedProbability = true;
    assertThrows(GameException.class, () -> gateway.call(config("DECISION"),
        "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3)));
  }

  @Test
  void Evaluate_NoulAndScore_UsesIndependentResponseTypes() {
    ObjectNode request = object().put("model", "fixture").put("state", "固定样例");
    ObjectNode questions = request.putObject("questions");
    questions.putObject("yes").put("type", "noul").put("instructions", "是否可行");
    questions.putObject("rating").put("type", "score").putArray("criteria").add("低").add("高");
    ObjectNode result = new SystemOneClient(new SafeModelHttp(security)).evaluate(config("DECISION"),
        credential, request, Duration.ofSeconds(3));
    assertEquals(0.8, result.path("answers").path("yes").path("noul").asDouble());
    assertEquals(0.5, result.path("answers").path("rating").path("score").asDouble());
  }

  @Test
  void Decide_Hybrid_ActuallyCallsBothHttpProtocols() {
    var engine = GameEngines.get("GOMOKU");
    ObjectNode models = object(); models.set("TEXT", config("TEXT")); models.set("DECISION", config("DECISION"));
    var result = new AiDecisionService(-1).decide(engine, engine.initial(2, 1), 0,
        object().put("difficulty", 1), object().put("mode", "HYBRID"), models,
        (kind, config, context) -> gateway.call(config, "env:QILUO_GAME_MODEL_TEST", context,
            Duration.ofSeconds(3)).answer());
    assertEquals("HYBRID", result.source());
    assertEquals(2, hits.get());
    assertTrue(requests.get(1).path("state").has("strategy"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"TEXT", "DECISION"})
  void Call_UnknownUsage_RemainsUnknown(String kind) {
    missingUsage = true;
    var result = gateway.call(config(kind), "env:QILUO_GAME_MODEL_TEST", context(), Duration.ofSeconds(3));
    assertNull(result.inputTokens());
    assertNull(result.outputTokens());
  }

  @Test
  void Call_MissingCredential_RejectsBeforeRequest() {
    var failure = assertThrows(ModelGateway.RequestFailure.class, () -> gateway.call(config("TEXT"),
        "env:QILUO_GAME_MODEL_MISSING", context(), Duration.ofSeconds(3)));
    assertFalse(failure.sent());
    assertNull(failure.observed());
    assertEquals(0, hits.get());
    assertFalse(failure.getMessage().contains(credential));
  }

  @Test
  void Call_SystemOneBudgetExceeded_RejectsBeforeRequest() {
    var failure = assertThrows(ModelGateway.RequestFailure.class, () -> gateway.call(
        config("DECISION").put("contextTokens", 10), "env:QILUO_GAME_MODEL_TEST",
        context(), Duration.ofSeconds(3)));
    assertFalse(failure.sent());
    assertEquals(0, hits.get());
  }

  @Test
  void Call_UnauthorizedOrigin_RejectsBeforeRequest() {
    var failure = assertThrows(ModelGateway.RequestFailure.class, () -> gateway.call(
        config("TEXT").put("baseUrl", "https://127.0.0.1/v1"), "env:QILUO_GAME_MODEL_TEST",
        context(), Duration.ofSeconds(3)));
    assertFalse(failure.sent());
    assertEquals(0, hits.get());
  }
}
