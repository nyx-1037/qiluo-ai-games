package com.qiluo.system.game.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Set;

/** 引擎内部的 JSON 构造、严格动作校验与白名单投影工具。 */
final class EngineSupport {
  private EngineSupport() {}

  static ObjectNode object() {
    return JsonNodeFactory.instance.objectNode();
  }

  static ArrayNode array() {
    return JsonNodeFactory.instance.arrayNode();
  }

  static ObjectNode base(String type, String phase) {
    return object().put("type", type).put("turn", 0).put("phase", phase)
        .put("winner", -1).put("finished", false);
  }

  static ObjectNode action(String type) {
    return object().put("type", type);
  }

  static void require(boolean condition, String message) {
    if (!condition) {
      throw new IllegalArgumentException(message);
    }
  }

  static int integer(ObjectNode node, String name, int min, int max) {
    JsonNode value = node == null ? null : node.get(name);
    require(value != null && value.isIntegralNumber() && value.canConvertToInt(),
        "动作字段必须是整数：" + name);
    int result = value.intValue();
    require(result >= min && result <= max, "动作字段超出范围：" + name);
    return result;
  }

  /** 严格限制字段，拒绝由客户端夹带骰子、随机源、胜负等权威数据。 */
  static void fields(ObjectNode action, String type, String... names) {
    require(action != null && action.path("type").isTextual()
        && type.equals(action.path("type").asText()), "动作类型不合法");
    Set<String> allowed = new java.util.HashSet<>(List.of(names));
    allowed.add("type");
    action.fieldNames().forEachRemaining(name -> require(allowed.contains(name), "动作包含未知字段"));
  }

  static void seat(ObjectNode state, String type, int seat, int count) {
    require(state != null && type.equals(state.path("type").asText()), "局面类型不匹配");
    require(seat >= 0 && seat < count, "席位不合法");
  }

  static boolean active(ObjectNode state, int seat) {
    return !state.path("finished").asBoolean() && state.path("turn").asInt(-1) == seat;
  }

  static void turn(ObjectNode state, String type, int seat, int count) {
    seat(state, type, seat, count);
    require(active(state, seat), "对局已结束或尚未轮到该席位");
  }

  /** 白名单输出，未来新增的服务端私有字段也不会自动泄露。 */
  static ObjectNode projection(ObjectNode state, String... fields) {
    ObjectNode result = object();
    for (String field : List.of("type", "turn", "phase", "winner", "finished")) {
      result.set(field, state.path(field).deepCopy());
    }
    for (String field : fields) {
      if (state.has(field)) {
        result.set(field, state.get(field).deepCopy());
      }
    }
    return result;
  }

  static ObjectNode first(List<ObjectNode> actions) {
    require(!actions.isEmpty(), "当前席位没有合法动作");
    return actions.get(0);
  }

  static int difficulty(int value) {
    return Math.max(1, Math.min(5, value));
  }

  static void finish(ObjectNode state, int winner) {
    state.put("finished", true).put("winner", winner).put("phase", "FINISHED");
  }
}
