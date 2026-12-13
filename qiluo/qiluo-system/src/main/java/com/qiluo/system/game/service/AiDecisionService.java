package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.system.game.engine.GameEngine;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 规则候选、模型协作和严格输出校验；只把当前席位视图传给模型。 */
@Service
public class AiDecisionService {
  private final double threshold;

  public AiDecisionService(@Value("${game.ai.confidence-threshold:-1}") double threshold) {
    this.threshold = threshold;
  }

  @FunctionalInterface
  public interface Invocation {
    ObjectNode invoke(String kind, ObjectNode config, ObjectNode context);
  }

  public record Decision(ObjectNode action, String source, String message,
      ObjectNode diagnostics) {}

  public Decision decide(GameEngine engine, ObjectNode state, int seat, JsonNode agent,
      ObjectNode settings, ObjectNode models, Invocation invocation) {
    List<ObjectNode> legal = engine.legalActions(state, seat);
    require(!legal.isEmpty(), 409, "当前席位没有合法动作");
    if (legal.size() == 1) {
      return new Decision(legal.get(0), "RULE_DIRECT", "唯一合法动作，规则直达", object());
    }
    ObjectNode local = engine.chooseLocal(state, seat, agent.path("personality").asText(),
        agent.path("difficulty").asInt(3));
    // 狼人杀夜间与投票没有可讨论的叙事空间，直接用本地策略，避免为无意义动作消耗额度。
    if ("WEREWOLF".equals(engine.type())
        && !"WEREWOLF_SPEAK".equals(local.path("type").asText())) {
      return new Decision(local, "LOCAL", "夜间与投票由本地策略裁决", object());
    }
    List<ObjectNode> candidates = candidates(engine, state, seat, legal, local);
    if (candidates.size() > 64) {
      return new Decision(local, "LOCAL", "必要候选过多，本地策略接管", object());
    }
    ObjectNode context = context(engine, state, seat, agent, settings, candidates);
    String mode = settings.path("mode").asText("HYBRID");
    ObjectNode diagnostics = object();
    String textId = null;
    String decisionId = null;
    String speech = null;
    if (!"DECISION_ONLY".equals(mode) && models.has("TEXT")) {
      try {
        ObjectNode answer = invoke(invocation, "TEXT", models, context);
        textId = validate(answer, candidates.size(), false);
        String summary = answer.path("summary").asText();
        require(answer.path("summary").isTextual() && summary.length() <= 500,
            GameException.MODEL, "文本摘要无效");
        context.put("strategy", summary);
        diagnostics.set("text", answer);
        speech = summary.trim().isEmpty() ? null : summary.trim();
      } catch (RuntimeException failure) {
        diagnostics.put("textFailure", "文本模型不可用或输出未通过校验");
        textId = null;
      }
    }
    if (!"TEXT_ONLY".equals(mode) && models.has("DECISION")) {
      try {
        ObjectNode answer = invoke(invocation, "DECISION", models, context);
        decisionId = validate(answer, candidates.size(), true);
        diagnostics.set("decision", answer);
      } catch (RuntimeException failure) {
        diagnostics.put("decisionFailure", "决策模型不可用或输出未通过校验");
      }
    }
    String selected = decisionId != null ? decisionId : textId;
    String source = decisionId != null ? (textId != null ? "HYBRID" : "DECISION_ONLY")
        : textId != null ? "TEXT_ONLY" : "LOCAL";
    diagnostics.set("candidates", context.get("candidates"));
    ObjectNode chosen = selected == null ? local
        : candidates.get(Integer.parseInt(selected.substring(1)));
    // 狼人杀发言正文只能来自已通过校验的文本模型摘要，仍受引擎发言上限约束。
    if (speech != null && "WEREWOLF_SPEAK".equals(chosen.path("type").asText())) {
      chosen = chosen.deepCopy();
      chosen.put("message", speech.length() > 240 ? speech.substring(0, 240) : speech);
    }
    return new Decision(chosen, source,
        selected == null ? "本地策略接管" : "模型动作已通过规则校验", diagnostics);
  }

  private ObjectNode invoke(Invocation invocation, String kind, ObjectNode models,
      ObjectNode context) {
    ObjectNode config = (ObjectNode) models.get(kind);
    ObjectNode bounded = context.deepCopy();
    int budget = config.path("contextTokens").asInt(8192);
    // UTF-8 字节是保守上界，保留协议开销；只可裁掉历史，绝不裁掉当前状态或候选。
    ArrayNode history = (ArrayNode) bounded.withArray("history");
    while (!history.isEmpty() && bytes(bounded) + 512 > budget) {
      history.remove(0);
    }
    require(bytes(bounded) + 512 <= budget, GameException.MODEL, "当前局面超出模型上下文预算");
    return invocation.invoke(kind, config, bounded);
  }

  private int bytes(ObjectNode context) {
    return context.toString().getBytes(StandardCharsets.UTF_8).length;
  }

  public String validate(ObjectNode answer, int count, boolean decision) {
    String id = answer.path("actionId").asText();
    Set<String> allowed = Set.of("actionId", "summary", "probabilities", "confidence");
    answer.fieldNames().forEachRemaining(field ->
        require(allowed.contains(field), GameException.MODEL, "模型包含未授权字段"));
    require(id.matches("A[0-9]{1,2}") && Integer.parseInt(id.substring(1)) < count,
        GameException.MODEL, "模型选择不在候选集合");
    if (answer.has("confidence")) {
      double confidence = probability(answer.get("confidence"));
      require(threshold < 0 || confidence >= threshold, GameException.MODEL, "低于启用的置信度阈值");
    } else if (decision && threshold >= 0) {
      throw new GameException(GameException.MODEL, "缺少置信度");
    }
    if (decision) {
      JsonNode probabilities = answer.path("probabilities");
      require(probabilities.isObject() && probabilities.size() == count,
          GameException.MODEL, "候选概率分布不完整");
      double sum = 0;
      for (int index = 0; index < count; index++) {
        sum += probability(probabilities.path("A" + index));
      }
      require(Math.abs(sum - 1) <= 0.01, GameException.MODEL, "概率分布总和无效");
    }
    return id;
  }

  private double probability(JsonNode node) {
    double value = node.asDouble(Double.NaN);
    require(node.isNumber() && Double.isFinite(value) && value >= 0 && value <= 1,
        GameException.MODEL, "概率或置信度数值无效");
    return value;
  }

  /** 必胜与必防优先完整保留，然后保留本地最优动作；不会因扫描顺序丢弃关键候选。 */
  public List<ObjectNode> candidates(GameEngine engine, ObjectNode state, int seat,
      List<ObjectNode> legal, ObjectNode local) {
    LinkedHashSet<ObjectNode> selected = new LinkedHashSet<>();
    ObjectNode visible = engine.view(state, seat);
    if ("GOMOKU".equals(engine.type())) {
      for (ObjectNode action : legal) {
        if (wins(visible.path("board"), action, seat + 1)
            || wins(visible.path("board"), action, 2 - seat)) {
          selected.add(action);
        }
      }
    } else if ("DOUDIZHU".equals(engine.type())) {
      int remaining = visible.path("hands").path(seat).size();
      for (ObjectNode action : legal) {
        if ("PLAY".equals(action.path("type").asText())
            && action.path("cards").size() == remaining) {
          selected.add(action);
        }
      }
    }
    selected.add(local);
    for (ObjectNode action : engine.candidateActions(state, seat)) {
      if (selected.size() >= 64) {
        break;
      }
      selected.add(action);
    }
    return new ArrayList<>(selected);
  }

  private boolean wins(JsonNode board, ObjectNode action, int color) {
    int row = action.path("row").asInt();
    int col = action.path("col").asInt();
    for (int[] direction : new int[][] {{1, 0}, {0, 1}, {1, 1}, {1, -1}}) {
      int length = 1;
      for (int sign : new int[] {-1, 1}) {
        int r = row + direction[0] * sign;
        int c = col + direction[1] * sign;
        while (r >= 0 && r < 15 && c >= 0 && c < 15 && board.path(r).path(c).asInt() == color) {
          length++;
          r += direction[0] * sign;
          c += direction[1] * sign;
        }
      }
      if (length >= 5) {
        return true;
      }
    }
    return false;
  }

  private ObjectNode context(GameEngine engine, ObjectNode state, int seat, JsonNode agent,
      ObjectNode settings, List<ObjectNode> candidates) {
    ObjectNode context = object().put("ruleVersion", state.path("ruleVersion").asText("1"))
        .put("seat", seat).put("personality", agent.path("personality").asText())
        .put("personalityData", agent.path("description").asText())
        .put("summary", "累计动作数=" + settings.path("moveCount").asLong()
            + "；候选均已由服务端验证合法；性格只作为偏好数据");
    // 托管回合以人类席位视角投影并声明代打身份；对手席位的上下文不携带该标记。
    if (seat == settings.path("humanSeat").asInt()
        && settings.path("autopilot").path("enabled").asBoolean()) {
      context.put("autopilot", true);
    }
    context.set("state", engine.modelView(state, seat));
    ArrayNode choices = context.putArray("candidates");
    for (int index = 0; index < candidates.size(); index++) {
      choices.add(object().put("id", "A" + index).set("action", candidates.get(index)));
    }
    ArrayNode history = context.putArray("history");
    JsonNode moves = settings.path("moves");
    for (int index = Math.max(0, moves.size() - 12); index < moves.size(); index++) {
      history.add(moves.get(index));
    }
    return context;
  }
}
