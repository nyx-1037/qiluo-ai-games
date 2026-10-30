package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.XiangqiEngineTest.position;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 五级本地搜索、公开信息隔离与六十四候选之前的战术优先级测试。 */
class XiangqiPolicyTest {
  private final XiangqiEngine engine = new XiangqiEngine();

  /** 搜索只从公开视图取值，五级预算下均可复现且不修改传入快照。 */
  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 4, 5})
  void chooseLocal_EachDifficulty_IsLegalDeterministicAndPublicOnly(int difficulty) {
    ObjectNode state = engine.initial(2, 1);
    ObjectNode before = state.deepCopy();
    ObjectNode selected = engine.chooseLocal(state, 0, "稳健", difficulty);
    assertTrue(engine.legalActions(state, 0).contains(selected));
    assertEquals(before, state);
    state.put("_seed", Long.MIN_VALUE);
    state.putObject("_future").put("winner", 1);
    assertEquals(selected, engine.chooseLocal(engine.modelView(state, 0), 0, "稳健", difficulty));
    assertEquals(selected, engine.chooseLocal(state, 0, "稳健", difficulty));
  }

  /** 完整候选超过六十四时，晚扫描到的终局着法仍必须排到前面。 */
  @Test
  void legalActions_MoreThan64Moves_PreservesImmediateWinsBeforeTruncation() {
    ObjectNode state = tacticalPosition();
    List<ObjectNode> legal = engine.legalActions(state, 0);
    assertTrue(legal.size() > 64, "测试局面必须实际覆盖截断边界，实际=" + legal.size());
    assertTrue(engine.apply(state, 0, legal.get(0)).path("finished").asBoolean());
    for (int difficulty = 1; difficulty <= 5; difficulty++) {
      ObjectNode selected = engine.chooseLocal(state, 0, null, difficulty);
      assertTrue(legal.subList(0, 64).contains(selected));
      assertEquals(0, engine.apply(state, 0, selected).path("winner").asInt());
    }
  }

  /** 正在被将军时整个候选集只能由应将组成，所有难度都不能选择普通贪子。 */
  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 4, 5})
  void chooseLocal_InCheck_AlwaysReturnsLegalEvasion(int difficulty) {
    ObjectNode state = position(0, new int[] {9, 4, 1}, new int[] {0, 3, -1},
        new int[] {6, 4, -5}, new int[] {8, 0, 5}, new int[] {7, 0, -6});
    ObjectNode selected = engine.chooseLocal(state, 0, null, difficulty);
    assertTrue(engine.legalActions(state, 0).contains(selected));
    ObjectNode next = engine.apply(state, 0, selected);
    assertFalse(XiangqiRules.checked(XiangqiRules.board(next), 0));
  }

  /** 经现有模型编排截断后所有候选仍合法，模型上下文不会重复携带 legalMoves。 */
  @Test
  void decide_TextModel_ReceivesOnlyLegalCandidatesAndCompactView() {
    ObjectNode state = tacticalPosition();
    List<ObjectNode> legal = engine.legalActions(state, 0);
    ObjectNode agent = EngineSupport.object().put("difficulty", 3);
    ObjectNode settings = EngineSupport.object().put("mode", "TEXT_ONLY");
    ObjectNode models = EngineSupport.object();
    models.putObject("TEXT").put("contextTokens", 32768);
    com.qiluo.system.game.service.AiDecisionService service =
        new com.qiluo.system.game.service.AiDecisionService(-1);
    var decision = service.decide(engine, state, 0, agent, settings, models,
        (kind, config, context) -> {
          assertEquals("TEXT", kind);
          assertEquals(64, context.path("candidates").size());
          assertFalse(context.path("state").path("xiangqi").has("legalMoves"));
          assertFalse(context.path("state").toString().contains("\"_"));
          for (var candidate : context.path("candidates")) {
            assertTrue(legal.contains(candidate.path("action")));
          }
          return EngineSupport.object().put("actionId", "A0").put("summary", "选择合法制胜着法");
        });
    assertEquals("TEXT_ONLY", decision.source());
    assertTrue(engine.apply(state, 0, decision.action()).path("finished").asBoolean());
  }

  /** 难度越界钳制，不允许由非法席位或已终局状态触发搜索。 */
  @Test
  void chooseLocal_OutOfRangeAndInactive_ClampsDifficultyAndRejectsInactiveSeat() {
    ObjectNode state = engine.initial(2, 0);
    assertEquals(engine.chooseLocal(state, 0, null, 1), engine.chooseLocal(state, 0, null, -100));
    ObjectNode tactical = tacticalPosition();
    assertEquals(engine.chooseLocal(tactical, 0, null, 5),
        engine.chooseLocal(tactical, 0, null, 99));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(state, 1, null, 1));
    ObjectNode ended = engine.apply(state, 0, EngineSupport.action("XIANGQI_RESIGN"));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(ended, 0, null, 1));
    assertFalse(engine.canConfigure(ended));
    assertTrue(engine.canConfigure(state));
  }

  /** 两车封锁九宫，进车一格可困毙；其余正常数量棋子提供大量非必胜着法。 */
  private ObjectNode tacticalPosition() {
    return position(0, new int[] {9, 4, 1}, new int[] {0, 4, -1},
        new int[] {2, 3, 5}, new int[] {2, 5, 5},
        new int[] {9, 2, 3}, new int[] {9, 6, 3},
        new int[] {7, 2, 6}, new int[] {7, 6, 6},
        new int[] {5, 2, 4}, new int[] {5, 6, 4},
        new int[] {4, 0, 7}, new int[] {4, 2, 7}, new int[] {4, 4, 7},
        new int[] {4, 6, 7}, new int[] {4, 8, 7});
  }
}
