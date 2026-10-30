package com.qiluo.framework.game;

import static com.qiluo.common.game.AdventureModelProtocol.object;
import static com.qiluo.common.game.AdventureModelProtocol.read;
import static com.qiluo.common.game.GameException.require;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureModelProtocol;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** 独立叙事协议：复用安全传输，一次请求，不使用工具、流式或供应商自动重试。 */
final class AdventureTextClient {
  private final SafeModelHttp http;

  AdventureTextClient(SafeModelHttp http) {
    this.http = http;
  }

  ModelGateway.Result call(ObjectNode config, String credential, ObjectNode context,
      Duration timeout) {
    String purpose = AdventureModelProtocol.purpose(context);
    require("TEXT".equals(config.path("kind").asText()), GameException.MODEL, "叙事仅支持文本模型");
    ObjectNode request = object().put("model", config.path("model").asText())
        .put("max_tokens", config.path("maxTokens").asInt()).put("stream", false);
    var messages = request.putArray("messages");
    messages.addObject().put("role", "system").put("content", AdventureModelProtocol.prompt(purpose));
    messages.addObject().put("role", "user").put("content", context.toString());
    switch (config.path("structuredOutput").asText("TEXT")) {
      case "JSON_SCHEMA" -> {
        ObjectNode schema = request.putObject("response_format").put("type", "json_schema")
            .putObject("json_schema").put("name", purpose.toLowerCase(java.util.Locale.ROOT))
            .put("strict", true);
        schema.set("schema", AdventureModelProtocol.schema(purpose));
      }
      case "JSON_OBJECT" -> request.putObject("response_format").put("type", "json_object");
      default -> { /* 文本兼容模式仍须经过同一严格结构及后续语义审核。 */ }
    }
    // 审核不启用思考；不允许额外的不可见思考吞掉有界阶段期限。
    if ("ENABLE_THINKING".equals(config.path("thinkingType").asText())) {
      request.put("enable_thinking", false);
    }
    require(request.toString().getBytes(StandardCharsets.UTF_8).length
        <= config.path("contextTokens").asInt(8192), GameException.MODEL, "叙事上下文预算不足");
    String base = config.path("baseUrl").asText();
    String endpoint = base.endsWith("/") ? base + "chat/completions" : base + "/chat/completions";
    ObjectNode response = read(http.post(endpoint, Map.of("Authorization", List.of("Bearer " + credential),
        "Content-Type", List.of("application/json")), request.toString(), timeout));
    JsonNode choices = response.path("choices");
    JsonNode choice = choices.path(0);
    JsonNode message = choice.path("message");
    require(choices.isArray() && choices.size() == 1 && "stop".equals(choice.path("finish_reason").asText())
        && !message.hasNonNull("tool_calls") && !message.hasNonNull("function_call")
        && message.path("refusal").asText("").isBlank() && message.path("content").isTextual(),
        GameException.MODEL, "叙事模型拒答或返回非最终文本");
    String text = message.path("content").asText();
    require(!text.isBlank() && text.length() <= AdventureModelProtocol.maxLength(purpose),
        GameException.MODEL, "叙事最终文本越界");
    ObjectNode answer = read(text);
    AdventureModelProtocol.validate(purpose, answer);
    // SafeModelHttp 已保存原始 usage；Gateway 合并它，非法答案同样保留实际计量。
    return new ModelGateway.Result(answer, null, null);
  }
}
