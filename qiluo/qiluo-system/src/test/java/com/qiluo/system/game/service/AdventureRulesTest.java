package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureContracts.Length;
import com.qiluo.common.game.AdventureContracts.ScriptId;
import com.qiluo.common.game.GameException;
import com.qiluo.system.game.adventure.AdventureRules;
import com.qiluo.system.game.adventure.AdventureScripts;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** 纯规则闭环：不使用数据库、随机源或模型。 */
class AdventureRulesTest {
  @ParameterizedTest
  @EnumSource(value = ScriptId.class, names = {"HARBOR", "SPACE", "MOUNTAIN", "FOREST"})
  void Apply_FourScriptsAndBothLengths_ReachTwoDistinctEndings(ScriptId script) {
    for (Length length : Length.values()) {
      ObjectNode start = AdventureRules.initial(script, length);
      ObjectNode together = start.deepCopy();
      ObjectNode alone = start.deepCopy();
      int chapters = length == Length.SHORT ? 1 : 3;
      for (int i = 0; i < chapters; i++) {
        together = AdventureRules.apply(together, "TALK");
        together = AdventureRules.apply(together, "COOPERATE");
        together = AdventureRules.apply(together, "SHARE");
        alone = AdventureRules.apply(alone, "SEARCH");
        alone = AdventureRules.apply(alone, "USE_ITEM");
        alone = AdventureRules.apply(alone, "KEEP");
      }
      assertEquals("FINISHED", together.path("phase").asText());
      assertEquals("FINISHED", alone.path("phase").asText());
      assertNotEquals(together.path("result"), alone.path("result"));
      assertTrue(AdventureRules.choices(together).isEmpty());
      assertEquals(0, start.path("sceneIndex").asInt(), "纯裁决不得改变原状态");
    }
  }

  @Test
  void Apply_UnknownOrUnreachableChoice_RejectsWithoutMutation() {
    ObjectNode state = AdventureRules.initial(ScriptId.HARBOR, Length.SHORT);
    assertThrows(GameException.class, () -> AdventureRules.apply(state, "SET_HEALTH"));
    assertThrows(GameException.class, () -> AdventureRules.apply(state, "USE_ITEM"));
    assertEquals(0, state.path("sceneIndex").asInt());
  }

  @Test
  void Apply_GuaranteedExit_AlwaysTerminatesWithBoundedResources() {
    ObjectNode state = AdventureRules.initial(ScriptId.FOREST, Length.STANDARD);
    for (int i = 0; i < 9; i++) {
      String id = AdventureRules.exitChoice(state);
      state = AdventureRules.apply(state, id);
      assertTrue(state.path("hero").path("health").asInt() >= 0);
      assertTrue(state.path("hero").path("focus").asInt() >= 0);
      assertTrue(state.toString().length() < 16000);
    }
    assertEquals("FINISHED", state.path("phase").asText());
  }

  @Test
  void View_CatalogAndFirstChapter_DoNotExposeFutureLocations() {
    assertEquals(4, AdventureScripts.catalog().size());
    for (ScriptId script : List.of(ScriptId.HARBOR, ScriptId.SPACE, ScriptId.MOUNTAIN, ScriptId.FOREST)) {
      ObjectNode state = AdventureRules.initial(script, Length.STANDARD);
      assertEquals(1, state.path("locations").size());
      assertFalse(state.toString().contains("seed"));
      assertFalse(AdventureScripts.catalog().toString().contains("ending"));
    }
  }
}
