package com.qiluo.system.game.domain;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 管理员声明模型能力，玩家只能选择已声明的等级，不能任意透传供应商参数。 */
public final class GameModelCapabilities {
  private GameModelCapabilities() {}

  public static ObjectNode normalize(ObjectNode input, ObjectNode previous) {
    ObjectNode result = input.deepCopy();
    for (String field : List.of("defaultModel", "temperature", "thinkingBudget", "reasoningEfforts")) {
      if (!result.hasNonNull(field)) {
        result.remove(field);
        if (previous.hasNonNull(field)) {
          result.set(field, previous.get(field).deepCopy());
        }
      }
    }
    if (!result.has("defaultModel")) {
      result.put("defaultModel", false);
    }
    require(!result.path("defaultModel").asBoolean() || result.path("enabled").asBoolean(),
        400, "默认模型必须处于开放状态");
    String thinking = result.path("thinkingType").asText("NONE");
    boolean text = "TEXT".equals(result.path("kind").asText());
    require(text || "NONE".equals(thinking), 400, "System One 不支持文本思考参数");
    if (result.hasNonNull("temperature")) {
      JsonNode temperature = result.get("temperature");
      require(text && temperature.isNumber() && Double.isFinite(temperature.asDouble())
          && temperature.asDouble() >= 0 && temperature.asDouble() <= 2,
          400, "温度参数不符合模型协议");
    }
    int budget = result.path("thinkingBudget").asInt(0);
    require(budget >= 0 && budget <= result.path("maxTokens").asInt(),
        400, "思考预算不可超过输出上限");
    require(budget == 0 || text && "ENABLE_THINKING".equals(thinking),
        400, "当前模型不支持思考预算参数");
    if (!result.has("reasoningEfforts")) {
      ArrayNode efforts = result.putArray("reasoningEfforts");
      if ("REASONING_EFFORT".equals(thinking)) {
        List.of("low", "medium", "high").forEach(efforts::add);
      }
    }
    JsonNode efforts = result.path("reasoningEfforts");
    require(efforts.isArray() && efforts.size() <= 5, 400, "思考等级配置无效");
    Set<String> unique = new HashSet<>();
    for (JsonNode effort : efforts) {
      require(effort.isTextual() && Set.of("none", "minimal", "low", "medium", "high")
          .contains(effort.asText()) && unique.add(effort.asText()), 400, "思考等级配置无效");
    }
    require("REASONING_EFFORT".equals(thinking) || efforts.isEmpty(),
        400, "当前模型不支持推理等级");
    String preferred = result.path("reasoningEffort").asText("");
    require(preferred.isBlank() || "REASONING_EFFORT".equals(thinking) && unique.contains(preferred),
        400, "默认思考等级未在模型能力中声明");
    return result;
  }

  public static void applySettings(ObjectNode config, JsonNode settings) {
    if ("REASONING_EFFORT".equals(config.path("thinkingType").asText())) {
      JsonNode declared = config.get("reasoningEfforts");
      if (declared == null) {
        declared = object().putArray("legacy").add("low").add("medium").add("high");
      }
      String requested = settings.path("reasoningEffort").asText("");
      boolean supported = false;
      for (JsonNode effort : declared) {
        supported |= effort.asText().equals(requested);
      }
      // 用户选择不被该模型支持时保持管理员默认，不能盲发其他模型的等级。
      if (supported) {
        config.put("reasoningEffort", requested);
      }
    }
    if ("ENABLE_THINKING".equals(config.path("thinkingType").asText())) {
      config.put("thinkingEnabled", settings.path("thinkingEnabled").asBoolean());
    }
  }
}
