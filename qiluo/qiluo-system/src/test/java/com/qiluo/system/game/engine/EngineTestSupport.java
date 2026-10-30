package com.qiluo.system.game.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;

/** 纯规则测试夹具；不启动 Spring、数据库或外部模型。 */
final class EngineTestSupport {
  private EngineTestSupport() {}

  static ObjectNode action(String type) {
    return JsonNodeFactory.instance.objectNode().put("type", type);
  }

  static ArrayNode numbers(int... values) {
    ArrayNode result = JsonNodeFactory.instance.arrayNode();
    for (int value : values) {
      result.add(value);
    }
    return result;
  }

  /** 用点数描述测试牌；自动分配同点数不同花色。 */
  static List<Integer> cards(int... ranks) {
    int[] used = new int[18];
    List<Integer> result = new ArrayList<>();
    for (int rank : ranks) {
      if (rank < 3 || rank > 17 || used[rank] >= (rank <= 15 ? 4 : 1)) {
        throw new IllegalArgumentException("测试牌点数重复过多或越界");
      }
      result.add(rank <= 15 ? (rank - 3) * 4 + used[rank] : rank + 36);
      used[rank]++;
    }
    result.sort(Integer::compareTo);
    return result;
  }

  static ArrayNode cardArray(int... ranks) {
    ArrayNode result = JsonNodeFactory.instance.arrayNode();
    cards(ranks).forEach(result::add);
    return result;
  }

  static ObjectNode play(int... ranks) {
    ObjectNode result = action("PLAY");
    result.set("cards", cardArray(ranks));
    return result;
  }

  static ObjectNode place(int row, int col) {
    return action("PLACE").put("row", row).put("col", col);
  }

  static void cell(ObjectNode state, int row, int col, int color) {
    ((ArrayNode) state.path("board").path(row)).set(col, numbers().numberNode(color));
  }

  static void pieces(ObjectNode state, int seat, int... progress) {
    ((ArrayNode) state.path("pieces")).set(seat, numbers(progress));
  }

  /** 构造已叫三分的局面，再替换手牌以隔离验证出牌规则。 */
  static ObjectNode playing(int[] own, int[] second, int[] third) {
    GameEngine engine = new DoudizhuEngine();
    ObjectNode state = engine.apply(engine.initial(3, 42), 0, action("BID").put("score", 3));
    ArrayNode hands = state.putArray("hands");
    hands.add(cardArray(own)).add(cardArray(second)).add(cardArray(third));
    state.set("handCounts", numbers(own.length, second.length, third.length));
    return state;
  }

  static List<Integer> ids(JsonNode source) {
    List<Integer> result = new ArrayList<>();
    source.forEach(value -> result.add(value.asInt()));
    return result;
  }
}
