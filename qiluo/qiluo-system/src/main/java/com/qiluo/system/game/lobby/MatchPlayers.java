package com.qiluo.system.game.lobby;

import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 多人对局 `payload` 的读写辅助：真人席位、永久代管席位与累计回合超时。
 *
 * <p>`payload` 是服务端私有快照，这些字段都不进入任何投影（{@code MatchStore.view} 只按
 * 白名单复制键），所以“谁在代管”“超时几次”不会泄露给对手。所有方法都不做 IO。
 */
public final class MatchPlayers {
  /** 同一席位累计 3 次回合超时视同离开；视图的 `timeoutLimit` 与写入门槛共用。 */
  public static final int TIMEOUT_LIMIT = 3;
  /** 多人局补位/代管一律使用本地策略的内置难度 3（不开放模型与托管设置）。 */
  public static final int LOCAL_DIFFICULTY = 3;

  private MatchPlayers() {}

  /** 真人席位；`humans` 是服务端私有字段，只用于归属与结算。 */
  public record Human(int seat, long userId) {}

  /** 是否多人对局；旧存档没有 arena 字段，一律按单人处理。 */
  public static boolean multi(ObjectNode payload) {
    return "MULTI".equals(payload.path("arena").asText(""));
  }

  /** 读取真人席位（按 seat 升序存储）；单人局没有 humans 字段时返回空列表。 */
  public static List<Human> humans(ObjectNode payload) {
    List<Human> result = new ArrayList<>();
    for (JsonNode node : payload.path("humans")) {
      result.add(new Human(node.path("seat").asInt(), node.path("userId").asLong()));
    }
    return result;
  }

  /** 该席位是否是真人；单人局以 `humanSeat` 为准。 */
  public static boolean humanSeat(ObjectNode payload, int seat) {
    if (!multi(payload)) {
      return seat == payload.path("humanSeat").asInt();
    }
    for (JsonNode node : payload.path("seats")) {
      if (node.path("seat").asInt(-1) == seat) {
        return node.path("human").asBoolean();
      }
    }
    return false;
  }

  /** 永久系统代管席位：累计 3 次回合超时，或 ≥3 人局主动退出。 */
  public static Set<Integer> systemSeats(ObjectNode payload) {
    Set<Integer> result = new LinkedHashSet<>();
    for (JsonNode node : payload.path("systemSeats")) {
      result.add(node.asInt());
    }
    return result;
  }

  /** 累计回合超时次数；只在“轮到该真人且已过回合时限”的代走落地时 +1。 */
  public static int timeouts(ObjectNode payload, int seat) {
    return payload.path("turnTimeouts").path(String.valueOf(seat)).asInt(0);
  }

  /** 累计一次回合超时并返回新值；`touch`（托管开关）不得调用本方法。 */
  public static int addTimeout(ObjectNode payload, int seat) {
    ObjectNode timeouts = payload.withObject("turnTimeouts");
    int next = timeouts.path(String.valueOf(seat)).asInt(0) + 1;
    timeouts.put(String.valueOf(seat), next);
    return next;
  }

  /** 写入永久代管席位（幂等）。 */
  public static void addSystemSeat(ObjectNode payload, int seat) {
    ArrayNode seats = payload.withArray("systemSeats");
    for (JsonNode node : seats) {
      if (node.asInt() == seat) {
        return;
      }
    }
    seats.add(seat);
  }

  /** 席位人设；AI 补位与固定人设缺失时回落“稳健”，不读取任何模型配置。 */
  public static String personality(ObjectNode payload, int seat) {
    for (JsonNode node : payload.path("seats")) {
      if (node.path("seat").asInt(-1) == seat) {
        String value = node.path("personality").asText("");
        return value.isBlank() ? "稳健" : value;
      }
    }
    return "稳健";
  }

  /** 内置 AI 补位人设：不写 game_agent、不计费、不创建任务。 */
  public static ObjectNode aiSeat(int seat) {
    return object().put("seat", seat).put("name", "AI 补位").put("human", false)
        .put("avatar", "orbit").put("personality", "稳健");
  }
}
