package com.qiluo.system.game.adventure;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureContracts.Length;
import com.qiluo.common.game.AdventureContracts.ScriptId;
import com.qiluo.system.game.adventure.AdventureScripts.Chapter;
import com.qiluo.system.game.adventure.AdventureScripts.Script;
import java.util.List;

/** 单人叙事的纯权威状态机。每章三个单向步骤，没有骰子、敌方席位或任意资源写入。 */
public final class AdventureRules {
  private AdventureRules() {}

  /** 初始化只解锁第一地点；未来章节和结局不进入状态或模型上下文。 */
  public static ObjectNode initial(ScriptId id, Length length) {
    Script script = AdventureScripts.get(id);
    ObjectNode state = object().put("scriptId", id.name()).put("chapter", 1)
        .put("chapterCount", length == Length.SHORT ? 1 : 3).put("sceneIndex", 0)
        .put("phase", "READY").put("_stage", 0).put("_shared", 0).put("_trust", 0)
        .put("goal", script.goal()).put("title", script.name()).put("message", "请选择行动");
    state.putObject("hero").put("name", "旅行者").put("role", script.role())
        .put("health", 6).put("maxHealth", 6).put("focus", 6).put("maxFocus", 6);
    state.set("world", AdventureScripts.world(id));
    state.putArray("inventory");
    state.putArray("clues");
    state.putArray("locations");
    state.putArray("relationships");
    enter(state);
    return state;
  }

  private static Chapter chapter(ObjectNode state) {
    return AdventureScripts.get(ScriptId.valueOf(state.path("scriptId").asText()))
        .chapters().get(state.path("chapter").asInt() - 1);
  }

  /** 解锁时才把当前地点、人物和目标加入记忆；记忆不依赖模型摘要。 */
  private static void enter(ObjectNode state) {
    int number = state.path("chapter").asInt();
    Chapter chapter = chapter(state);
    state.withArray("locations").add(object().put("id", "place-" + number)
        .put("name", chapter.place()).put("visited", true));
    state.withArray("relationships").add(object().put("id", "person-" + number)
        .put("name", chapter.person()).put("trust", 0));
    state.put("goal", chapter.obstacle());
    state.put("_narration", chapter.opening());
    refresh(state);
  }

  /** 只返回有限意图；无条件 TALK/EXPLORE/SHARE 构成完整安全出口。 */
  public static ArrayNode choices(ObjectNode state) {
    ArrayNode choices = object().putArray("choices");
    if ("FINISHED".equals(state.path("phase").asText())) {
      return choices;
    }
    switch (state.path("_stage").asInt()) {
      case 0 -> {
        if (state.path("hero").path("focus").asInt() >= 1) {
          choices.add(choice("SEARCH", "仔细观察公共线索", "专注 -1；得到本章工具和线索", "OBSERVE"));
        }
        choices.add(choice("TALK", "与在场的人物交谈", "无消耗；本章信任 +1", "DIALOGUE"));
      }
      case 1 -> {
        if (state.path("_hasItem").asBoolean()) {
          choices.add(choice("USE_ITEM", "运用工具核对标记", "消耗本章工具；完成当前目标", "USE_ITEM"));
        }
        if (state.path("_trust").asInt() > 0) {
          choices.add(choice("COOPERATE", "邀请伙伴一起核对", "需要本章信任；无资源消耗", "COOPERATE"));
        }
        choices.add(choice("EXPLORE", "沿公共路线逐项核查", "体力 -1（不足时休息后核查）；目标仍可完成", "EXPLORE"));
      }
      case 2 -> {
        choices.add(choice("SHARE", "分享公开记录", "记录交给公共站点；继续旅程", "SHARE"));
        choices.add(choice("KEEP", "保留个人记录并值守", "不公开私人物件；继续旅程", "KEEP"));
      }
      default -> throw new IllegalArgumentException("冒险规则阶段无效");
    }
    return choices;
  }

  private static ObjectNode choice(String id, String label, String hint, String kind) {
    return object().put("id", id).put("label", label).put("hint", hint).put("kind", kind);
  }

  /** 每步至少一个无需资源且有限推进的出口，生成器不得删除它。 */
  public static String exitChoice(ObjectNode state) {
    return switch (state.path("_stage").asInt()) {
      case 0 -> "TALK";
      case 1 -> "EXPLORE";
      default -> "SHARE";
    };
  }

  /** 从公开选项重新校验意图；模型与玩家均不能指定生命、奖励、章节或结局。 */
  public static ObjectNode apply(ObjectNode before, String choiceId) {
    require(!"FINISHED".equals(before.path("phase").asText()), 409, "冒险已结束");
    boolean legal = false;
    for (JsonNode choice : choices(before)) {
      legal |= choice.path("id").asText().equals(choiceId);
    }
    require(legal, 400, "行动不在当前可达选项中");
    ObjectNode state = before.deepCopy();
    state.remove("_generatedChoices");
    int number = state.path("chapter").asInt();
    Chapter chapter = chapter(state);
    ObjectNode hero = (ObjectNode) state.get("hero");
    String actionText;
    switch (choiceId) {
      case "SEARCH" -> {
        hero.put("focus", hero.path("focus").asInt() - 1);
        state.withArray("clues").add(chapter.clue());
        state.withArray("inventory").add(object().put("id", "item-" + number)
            .put("name", chapter.item()).put("quantity", 1));
        state.put("_hasItem", true).put("_stage", 1);
        actionText = "你找到" + chapter.item() + "，确认：" + chapter.clue() + "。";
      }
      case "TALK" -> {
        state.put("_trust", 1).put("_stage", 1);
        ((ObjectNode) state.withArray("relationships").get(number - 1)).put("trust", 1);
        actionText = chapter.person() + "愿意协助你。你们约定只核对公开标记，不探问他人的秘密。";
      }
      case "USE_ITEM", "COOPERATE", "EXPLORE" -> {
        if ("USE_ITEM".equals(choiceId)) {
          for (JsonNode item : state.withArray("inventory")) {
            if (item.path("id").asText().equals("item-" + number)) {
              ((ObjectNode) item).put("quantity", 0);
            }
          }
          state.put("_hasItem", false);
        } else if ("EXPLORE".equals(choiceId)) {
          hero.put("health", Math.max(0, hero.path("health").asInt() - 1));
        }
        state.put("_stage", 2);
        actionText = chapter.resolution();
      }
      case "SHARE", "KEEP" -> {
        state.put("_shared", state.path("_shared").asInt() + ("SHARE".equals(choiceId) ? 1 : 0));
        if (number == state.path("chapterCount").asInt()) {
          Script script = AdventureScripts.get(ScriptId.valueOf(state.path("scriptId").asText()));
          actionText = state.path("_shared").asInt() > 0 ? script.sharedEnding() : script.keptEnding();
          state.put("phase", "FINISHED").put("result", actionText).put("goal", "本次旅程已完成");
        } else {
          state.put("chapter", number + 1).put("_stage", 0).put("_trust", 0).put("_hasItem", false);
          enter(state);
          actionText = ("SHARE".equals(choiceId) ? "你分享了本章公共记录。" : "你妥善保留了个人记录。")
              + state.path("_narration").asText();
        }
      }
      default -> throw new IllegalArgumentException("冒险意图无效");
    }
    state.put("sceneIndex", before.path("sceneIndex").asInt() + 1).put("_narration", actionText);
    // 历史只记最近三个已执行意图和章节，不复制正文，也不作为资源事实来源。
    ArrayNode history = state.withArray("_history");
    history.add(object().put("chapter", number).put("intent", choiceId));
    if (history.size() > 3) {
      history.remove(0);
    }
    if (!"FINISHED".equals(state.path("phase").asText())) {
      state.put("phase", "READY");
    }
    refresh(state);
    return state;
  }

  /** 同步有限选项，生成后的标签仅改变展示，不改变意图规则。 */
  public static void refresh(ObjectNode state) {
    state.set("choices", state.has("_generatedChoices")
        ? state.get("_generatedChoices").deepCopy() : choices(state));
  }

  /** 静态内置正文与规则结果一致，绝不把它标成模型生成。 */
  public static ObjectNode builtin(ObjectNode state) {
    return object().put("chapter", state.path("chapter").asInt())
        .put("title", chapter(state).place()).put("text", state.path("_narration").asText())
        .put("source", "BUILTIN");
  }

  /** 模型仅能读取白名单事实；不含内部标志、尚未解锁章节、谜底或历史全文。 */
  public static ObjectNode publicFacts(ObjectNode state) {
    ObjectNode visible = object();
    for (String key : List.of("title", "scriptId", "phase", "chapter", "chapterCount", "sceneIndex",
        "goal", "world", "hero", "inventory", "clues", "locations", "relationships", "choices", "result")) {
      if (state.has(key)) {
        visible.set(key, state.get(key).deepCopy());
      }
    }
    return visible;
  }
}
