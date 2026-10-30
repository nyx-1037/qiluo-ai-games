package com.qiluo.system.game.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 持久化循环证据与保守裁决，绝不把所有三次重复直接判和。
 *
 * <p>自动处理单方长将、双方长将和其余三次重复局面。本产品口径是：单方持续将军判负；
 * 双方持续将军或其他三次重复局面判和。未实现赛事规则中的捉、兑、献、闲细分裁判，
 * 因此不声称赛事认证；该简化是明确可续局的规则，不会把对局停在无法操作的裁决阶段。
 *
 * <p>自然限着采用明确的本产品口径：每方六十着无吃子，单方十次以外的将军不计入限着。
 * 兵卒移动不重置计数。
 */
final class XiangqiAdjudication {

  /** 不允许实例化裁决工具。 */
  private XiangqiAdjudication() {}

  /** 首局或测试残局建立独立的历史起点，全部保存在私有字段中。 */
  static void initialize(ObjectNode state, int[] board) {
    if (state.has("_history")) {
      return;
    }
    state.putArray("_history").add(EngineSupport.object()
        .put("key", key(board, state.path("turn").asInt())));
    ObjectNode limits = state.putObject("_limits");
    limits.putArray("moves").add(0).add(0);
    limits.putArray("checks").add(0).add(0);
  }

  /** 记录执行后的局面；吃子不可逆，之前的重复证据与限着计数可安全丢弃。 */
  static void record(ObjectNode state, int[] after, int seat, int captured) {
    boolean check = XiangqiRules.checked(after, 1 - seat);
    ArrayNode history = (ArrayNode) state.path("_history");
    if (captured != 0) {
      history.removeAll();
      ObjectNode limits = (ObjectNode) state.path("_limits");
      limits.putArray("moves").add(0).add(0);
      limits.putArray("checks").add(0).add(0);
    } else {
      increment((ArrayNode) state.path("_limits").path("moves"), seat);
      if (check) {
        increment((ArrayNode) state.path("_limits").path("checks"), seat);
      }
    }
    history.add(EngineSupport.object().put("key", key(after, 1 - seat))
        .put("seat", seat).put("check", check));
  }

  /** 将死/困毙优先于本方法；重复争议优先于自然限着，不能被随后自动判和掩盖。 */
  static void adjudicate(ObjectNode state) {
    ArrayNode history = (ArrayNode) state.path("_history");
    String current = history.get(history.size() - 1).path("key").asText();
    int matches = 0;
    int first = -1;
    for (int index = history.size() - 1; index >= 0; index--) {
      if (current.equals(history.get(index).path("key").asText()) && ++matches == 3) {
        first = index;
        break;
      }
    }
    if (first >= 0) {
      repetition(state, history, first);
      return;
    }
    JsonNode limits = state.path("_limits");
    boolean reached = true;
    for (int seat = 0; seat < 2; seat++) {
      int extraChecks = Math.max(0, limits.path("checks").path(seat).asInt() - 10);
      reached &= limits.path("moves").path(seat).asInt() - extraChecks >= 60;
    }
    if (reached) {
      end(state, -1, "NATURAL_LIMIT");
    }
  }

  /** 两个完整重复区间都必须满足长将，不能只看最后两三步。 */
  private static void repetition(ObjectNode state, ArrayNode history, int first) {
    boolean[] allChecks = {true, true};
    int[] moves = {0, 0};
    for (int index = first + 1; index < history.size(); index++) {
      JsonNode frame = history.get(index);
      int seat = frame.path("seat").asInt();
      moves[seat]++;
      allChecks[seat] &= frame.path("check").asBoolean();
    }
    for (int seat = 0; seat < 2; seat++) {
      allChecks[seat] &= moves[seat] > 0;
    }
    if (allChecks[0] != allChecks[1]) {
      end(state, allChecks[0] ? 1 : 0, "PERPETUAL_CHECK");
    } else if (allChecks[0]) {
      end(state, -1, "MUTUAL_PERPETUAL_CHECK");
    } else {
      end(state, -1, "REPETITION_DRAW");
    }
  }

  /** 局面键包含行棋方，完全相同的棋子互换身份不影响棋盘重复等价性。 */
  private static String key(int[] board, int turn) {
    StringBuilder result = new StringBuilder(91).append(turn);
    for (int piece : board) {
      result.append((char) ('a' + piece + 7));
    }
    return result.toString();
  }

  /** 私有的无吃子计数更新，不复用调用方节点。 */
  private static void increment(ArrayNode values, int seat) {
    values.set(seat, values.numberNode(values.path(seat).asInt() + 1));
  }

  /** 所有自动终局使用同一个顶层胜负协议。 */
  static void end(ObjectNode state, int winner, String reason) {
    EngineSupport.finish(state, winner);
    ((ObjectNode) state.path("xiangqi")).put("endReason", reason);
  }
}
