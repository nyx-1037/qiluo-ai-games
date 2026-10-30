package com.qiluo.system.game.adventure;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureModelProtocol;
import com.qiluo.common.game.GameException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 生成结构的规则校验，不把创作模型的安全自述当作独立语义审核。 */
public final class AdventureValidator {
  private AdventureValidator() {}

  /** 当前可引用实体白名单；只包含已经解锁的地点、人物、持有过的物品和主角。 */
  public static Set<String> entities(ObjectNode state) {
    Set<String> ids = new java.util.LinkedHashSet<>();
    ids.add("hero");
    for (String key : List.of("locations", "relationships", "inventory")) {
      for (JsonNode entity : state.path(key)) {
        ids.add(entity.path("id").asText());
      }
    }
    return ids;
  }

  /** 代价奖励只是规则的说明，不接受模型写入；每项必须与权威值相同。 */
  public static ArrayNode candidates(ObjectNode state) {
    ArrayNode result = AdventureRules.choices(state);
    for (JsonNode choice : result) {
      String id = choice.path("id").asText();
      ((ObjectNode) choice).put("cost", List.of("SEARCH", "USE_ITEM", "EXPLORE").contains(id) ? 1 : 0)
          .put("reward", List.of("SEARCH", "TALK").contains(id) ? 1 : 0);
    }
    return result;
  }

  /** 精确引用、完整可达选项和有界代价验证；没有让模型新增规则的后门。 */
  public static void scene(ObjectNode state, ObjectNode answer, String purpose) {
    AdventureModelProtocol.validate(purpose, answer);
    require(answer.path("text").asText().length()
        + answer.path("challenge").path("prompt").asText().length() + 2 <= 3000,
        GameException.MODEL, "正文与挑战合计超出长度限制");
    Set<String> allowed = entities(state);
    Set<String> referenced = new HashSet<>();
    for (JsonNode entity : answer.path("entities")) {
      require(allowed.contains(entity.asText()) && referenced.add(entity.asText()),
          GameException.MODEL, "生成引用了未知或重复实体");
    }
    require(referenced.contains(answer.path("challenge").path("targetId").asText()),
        GameException.MODEL, "挑战目标未公开");
    ArrayNode choices = candidates(state);
    require(answer.path("options").size() == choices.size(), GameException.MODEL, "生成不能删除安全出口");
    Set<String> chosen = new HashSet<>();
    for (JsonNode option : answer.path("options")) {
      String id = option.path("id").asText();
      require(chosen.add(id), GameException.MODEL, "生成选项重复");
      JsonNode expected = null;
      for (JsonNode candidate : choices) {
        if (candidate.path("id").asText().equals(id)) {
          expected = candidate;
        }
      }
      require(expected != null, GameException.MODEL, "生成选项不可达");
      for (String key : List.of("kind", "cost", "reward")) {
        require(expected.path(key).equals(option.path(key)), GameException.MODEL, "生成不能修改规则代价奖励");
      }
    }
    Set<String> challenge = new HashSet<>();
    for (JsonNode id : answer.path("challenge").path("choiceIds")) {
      require(challenge.add(id.asText()), GameException.MODEL, "挑战选项重复");
    }
    require(chosen.equals(challenge), GameException.MODEL, "挑战缺少可达出口");
  }

  /** 审核后才调用：保存正文不包含原始供应商响应、审核标记或额外字段。 */
  public static ObjectNode content(ObjectNode state, ObjectNode answer) {
    return object().put("chapter", state.path("chapter").asInt())
        .put("title", answer.path("title").asText())
        .put("text", answer.path("text").asText() + "\n\n" + answer.path("challenge").path("prompt").asText())
        .put("source", "MODEL");
  }

  /** 展示选项仅可替换文案；数值仍由 AdventureRules 决定。 */
  public static void decorate(ObjectNode state, ObjectNode answer) {
    ArrayNode choices = object().putArray("choices");
    for (JsonNode option : answer.path("options")) {
      ObjectNode choice = choices.addObject();
      for (String key : List.of("id", "label", "hint", "kind")) {
        choice.set(key, option.get(key).deepCopy());
      }
    }
    state.set("_generatedChoices", choices);
    AdventureRules.refresh(state);
  }
}
