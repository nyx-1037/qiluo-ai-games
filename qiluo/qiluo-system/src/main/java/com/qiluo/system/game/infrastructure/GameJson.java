package com.qiluo.system.game.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** 内部 JSON 快照工具，拒绝重复字段及拼接的第二个 JSON。 */
public final class GameJson {
  private static final ObjectMapper MAPPER = new ObjectMapper()
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

  private GameJson() {}

  public static ObjectNode object() {
    return MAPPER.createObjectNode();
  }

  public static ObjectNode read(String json) {
    try {
      JsonNode value = MAPPER.readTree(json);
      if (value instanceof ObjectNode node) {
        return node;
      }
    } catch (Exception error) {
      throw new IllegalArgumentException("JSON 数据格式错误");
    }
    throw new IllegalArgumentException("JSON 必须是对象");
  }

  public static ObjectNode node(Object value) {
    return MAPPER.valueToTree(value);
  }
}
