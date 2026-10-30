package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.XiangqiEngineTest.move;
import static com.qiluo.system.game.engine.XiangqiEngineTest.position;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 循环规则必须有可重放证据，复杂捉兑不允许悄悄退化成三重复和棋。 */
class XiangqiAdjudicationTest {
  private final XiangqiEngine engine = new XiangqiEngine();

  /** 双方颜色对称，连续两轮循环都将军的一方必须判负。 */
  @ParameterizedTest
  @ValueSource(ints = {0, 1})
  void apply_UnilateralPerpetualCheck_LosesInsteadOfDrawing(int checker) throws Exception {
    ObjectNode state = checker == 0
        ? position(0, new int[] {9, 5, 1}, new int[] {0, 4, -1}, new int[] {2, 3, 5})
        : position(1, new int[] {0, 5, -1}, new int[] {9, 4, 1}, new int[] {7, 3, -5});
    int rookRow = checker == 0 ? 2 : 7;
    int kingRow = checker == 0 ? 0 : 9;
    for (int cycle = 0; cycle < 2; cycle++) {
      state = play(state, move(rookRow, 3, rookRow, 4), move(kingRow, 4, kingRow, 3),
          move(rookRow, 4, rookRow, 3), move(kingRow, 3, kingRow, 4));
      // 断线恢复必须连私有将军证据一起恢复，不能靠刷新清空责任。
      state = (ObjectNode) new ObjectMapper().readTree(state.toString());
      assertEquals(cycle == 1, state.path("finished").asBoolean());
    }
    assertEquals(1 - checker, state.path("winner").asInt());
    assertEquals("PERPETUAL_CHECK", state.path("xiangqi").path("endReason").asText());
  }

  /** 双方单纯走闲着可按重复判和，但第二次出现不得过早结束。 */
  @Test
  void apply_QuietCycle_DrawsOnlyAtThirdOccurrence() {
    ObjectNode state = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1});
    for (int cycle = 0; cycle < 2; cycle++) {
      state = play(state, move(9, 5, 8, 5), move(0, 3, 1, 3),
          move(8, 5, 9, 5), move(1, 3, 0, 3));
      assertEquals(cycle == 1, state.path("finished").asBoolean());
    }
    assertEquals(-1, state.path("winner").asInt());
    assertEquals("REPETITION_DRAW", state.path("xiangqi").path("endReason").asText());
  }

  /** 未实现捉子细分裁判：三次重复按产品口径判和，且终局后不可继续走棋。 */
  @Test
  void apply_RepeatedRookChasingHorse_DrawsByExplicitProductRule() {
    ObjectNode state = position(0, new int[] {9, 5, 1}, new int[] {0, 4, -1},
        new int[] {5, 3, 5}, new int[] {3, 1, -4});
    for (int cycle = 0; cycle < 2; cycle++) {
      state = play(state, move(5, 3, 5, 1), move(3, 1, 4, 3),
          move(5, 1, 5, 3), move(4, 3, 3, 1));
    }
    assertRepetitionDraw(state);
    ObjectNode ended = state;
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(ended, 0, move(5, 3, 5, 1)));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(ended, 0, null, 1));
  }

  /** 双方都有吃子机会的循环同样进入同一明确和棋规则，不保留不可操作阶段。 */
  @Test
  void apply_MutualThreatCycle_DrawsByExplicitProductRule() {
    ObjectNode state = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1},
        new int[] {5, 0, 5}, new int[] {3, 0, -5});
    for (int cycle = 0; cycle < 2; cycle++) {
      state = play(state, move(5, 0, 4, 0), move(3, 0, 2, 0),
          move(4, 0, 5, 0), move(2, 0, 3, 0));
    }
    assertRepetitionDraw(state);
  }

  /** 自然限着按无吃子着数而不是兵卒是否移动计数。 */
  @Test
  void apply_SixtyNonCapturingMovesEach_DrawsAtNaturalLimit() {
    ObjectNode state = limitPosition(10);
    ObjectNode next = engine.apply(state, 0, move(9, 5, 8, 5));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(-1, next.path("winner").asInt());
    assertEquals(120, next.path("xiangqi").path("quietPly").asInt());
    assertEquals("NATURAL_LIMIT", next.path("xiangqi").path("endReason").asText());
  }

  /** 单方十次以上的将军不得帮助其提前耗尽自然限着。 */
  @Test
  void apply_ExcessChecks_DoesNotCountThemTowardNaturalLimit() {
    ObjectNode state = limitPosition(11);
    assertFalse(engine.apply(state, 0, move(9, 5, 8, 5)).path("finished").asBoolean());
  }

  /** 验证责任分类器的双方长将分支；此用例只验证证据分类，不伪称实战棋谱。 */
  @Test
  void adjudicate_BothSidesCheckEveryMove_ClassifiesMutualChecks() {
    ObjectNode state = engine.initial(2, 0);
    ArrayNode history = state.putArray("_history");
    history.addObject().put("key", "same");
    for (int cycle = 0; cycle < 2; cycle++) {
      history.addObject().put("key", "other").put("seat", 0).put("check", true);
      history.addObject().put("key", "same").put("seat", 1).put("check", true);
    }
    XiangqiAdjudication.adjudicate(state);
    assertTrue(state.path("finished").asBoolean());
    assertEquals(-1, state.path("winner").asInt());
    assertEquals("MUTUAL_PERPETUAL_CHECK", state.path("xiangqi").path("endReason").asText());
  }

  /** 重复和棋必须真正终局，不能停在无法操作又不在恢复流程内的阶段。 */
  private void assertRepetitionDraw(ObjectNode state) {
    assertTrue(state.path("finished").asBoolean());
    assertEquals(-1, state.path("winner").asInt());
    assertEquals("FINISHED", state.path("phase").asText());
    assertEquals("REPETITION_DRAW", state.path("xiangqi").path("endReason").asText());
    assertTrue(engine.legalActions(state, state.path("turn").asInt()).isEmpty());
    assertFalse(engine.canConfigure(state));
  }

  /** 构造即将到达自然限着的已保存服务端计数，不使用长随机对局拖慢测试。 */
  private ObjectNode limitPosition(int checks) {
    ObjectNode state = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1});
    XiangqiAdjudication.initialize(state, XiangqiRules.board(state));
    ((ObjectNode) state.path("xiangqi")).put("quietPly", 119);
    ObjectNode limits = (ObjectNode) state.path("_limits");
    limits.putArray("moves").add(59).add(60);
    limits.putArray("checks").add(checks).add(0);
    return state;
  }

  /** 按权威回合依次执行一段完整循环。 */
  private ObjectNode play(ObjectNode state, ObjectNode... moves) {
    for (ObjectNode action : moves) {
      state = engine.apply(state, state.path("turn").asInt(), action);
    }
    return state;
  }
}
