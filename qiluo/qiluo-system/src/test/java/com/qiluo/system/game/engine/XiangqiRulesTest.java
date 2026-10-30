package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.XiangqiEngineTest.move;
import static com.qiluo.system.game.engine.XiangqiEngineTest.position;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 七种棋子的走法、将军、牵制、棋谱歧义和终局规则测试。 */
class XiangqiRulesTest {
  private final XiangqiEngine engine = new XiangqiEngine();

  /** 非法几何动作不能通过合法动作生成器或 apply。 */
  @ParameterizedTest
  @CsvSource({
      "4,7,4,5,5,true", "4,7,4,5,4,false", "4,7,4,6,6,true",
      "3,9,2,7,4,true", "3,5,2,3,4,false", "3,7,2,6,3,false",
      "2,9,3,8,4,true", "2,9,3,8,2,false", "2,9,3,7,5,false",
      "1,9,4,8,4,true", "1,9,4,9,2,false", "1,9,4,8,3,false",
      "5,7,4,7,8,true", "5,7,4,5,5,false", "6,7,4,7,8,true",
      "7,6,2,5,2,true", "7,6,2,6,3,false", "7,4,2,4,3,true",
      "7,4,2,5,2,false", "-7,3,2,4,2,true", "-7,5,2,5,1,true",
      "-7,3,2,3,3,false", "-7,5,2,4,2,false",
      "-3,0,2,2,4,true", "-3,4,2,6,4,false", "-2,0,3,1,4,true"
  })
  void legalActions_PieceGeometry_EnforcesPalaceRiverAndDirection(
      int piece, int fr, int fc, int tr, int tc, boolean expected) {
    int seat = piece > 0 ? 0 : 1;
    ObjectNode state = Math.abs(piece) == 1
        ? position(seat, new int[] {fr, fc, piece}, new int[] {0, 3, -1})
        : position(seat, new int[] {9, 5, 1}, new int[] {0, 4, -1},
            new int[] {fr, fc, piece});
    assertEquals(expected, engine.legalActions(state, seat).contains(move(fr, fc, tr, tc)));
    if (!expected) {
      assertThrows(IllegalArgumentException.class,
          () -> engine.apply(state, seat, move(fr, fc, tr, tc)));
    }
  }

  /** 马腿、象眼、车路与炮架分别验证，不以通用跳跃规则替代。 */
  @Test
  void legalActions_Blockers_EnforcesHorseLegElephantEyeAndCannonScreen() {
    ObjectNode horse = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1},
        new int[] {7, 4, 4}, new int[] {6, 4, 7});
    assertFalse(engine.legalActions(horse, 0).contains(move(7, 4, 5, 5)));
    ObjectNode elephant = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1},
        new int[] {9, 2, 3}, new int[] {8, 3, 2});
    assertFalse(engine.legalActions(elephant, 0).contains(move(9, 2, 7, 4)));
    ObjectNode cannon = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1},
        new int[] {7, 0, 6}, new int[] {4, 0, 7}, new int[] {1, 0, -5});
    assertTrue(engine.legalActions(cannon, 0).contains(move(7, 0, 1, 0)));
    assertFalse(engine.legalActions(cannon, 0).contains(move(7, 0, 3, 0)));
    XiangqiEngineTest.cell(cannon, 3, 0, -7);
    assertFalse(engine.legalActions(cannon, 0).contains(move(7, 0, 1, 0)));
    XiangqiEngineTest.cell(cannon, 7, 0, 5);
    assertFalse(engine.legalActions(cannon, 0).contains(move(7, 0, 1, 0)));
    XiangqiEngineTest.cell(cannon, 4, 0, 0);
    XiangqiEngineTest.cell(cannon, 3, 0, 0);
    XiangqiEngineTest.cell(cannon, 7, 0, 6);
    assertFalse(engine.legalActions(cannon, 0).contains(move(7, 0, 1, 0)));
  }

  /** 将帅照面与主动露将均非法；攻击检测不能递归合法着法而漏掉牵制。 */
  @Test
  void legalActions_FlyingGeneralsAndPinnedRook_RejectsExposingKing() {
    ObjectNode state = position(0, new int[] {9, 4, 1}, new int[] {0, 4, -1},
        new int[] {5, 4, 5});
    assertFalse(engine.legalActions(state, 0).contains(move(5, 4, 5, 3)));
    assertTrue(engine.legalActions(state, 0).contains(move(5, 4, 4, 4)));
    assertFalse(engine.legalActions(state, 0).contains(move(5, 4, 0, 4)));
    ObjectNode pinned = position(0, new int[] {9, 4, 1}, new int[] {0, 3, -1},
        new int[] {0, 4, -5}, new int[] {7, 4, 5});
    assertFalse(engine.legalActions(pinned, 0).contains(move(7, 4, 7, 3)));
    assertTrue(engine.legalActions(pinned, 0).contains(move(7, 4, 0, 4)));
  }

  /** 将军视图只标记受将方，而且该方所有着法都必须解将。 */
  @Test
  void view_CheckedPosition_ReportsOnlyLegalEvasions() {
    ObjectNode state = position(0, new int[] {9, 4, 1}, new int[] {0, 3, -1},
        new int[] {5, 4, -5}, new int[] {8, 0, 5});
    assertTrue(engine.view(state, 0).path("xiangqi").path("check").asBoolean());
    assertEquals(0, engine.view(state, 1).path("xiangqi").path("checkedSeat").asInt());
    List<ObjectNode> legal = engine.legalActions(state, 0);
    assertTrue(legal.contains(move(8, 0, 8, 4)));
    assertFalse(legal.contains(move(8, 0, 7, 0)));
    for (ObjectNode action : legal) {
      ObjectNode next = engine.apply(state, 0, action);
      assertFalse(XiangqiRules.checked(XiangqiRules.board(next), 0));
    }
  }

  /** 困毙与将死都判走子方胜，不能套用国际象棋的无子可走和棋。 */
  @ParameterizedTest
  @CsvSource({"1,0,1,4,CHECKMATE", "1,0,1,5,STALEMATE"})
  void apply_NoOpponentMoves_AwardsWinEvenWithoutCheck(
      int fr, int fc, int tr, int tc, String reason) {
    ObjectNode state = position(0, new int[] {9, 4, 1}, new int[] {0, 4, -1},
        new int[] {2, 3, 5}, new int[] {2, 5, 5}, new int[] {1, 0, 5},
        new int[] {5, 4, 7}, new int[] {1, 8, 5});
    ObjectNode next = engine.apply(state, 0, move(fr, fc, tr, tc));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(0, next.path("winner").asInt());
    assertEquals(reason, next.path("xiangqi").path("endReason").asText());
    assertTrue(engine.legalActions(next, 1).isEmpty());
  }

  /** 吃子记录保留被吃方符号，兵卒前进不是吃子，不能重置无吃子计数。 */
  @Test
  void apply_CaptureAndPawnMove_UpdatesQuietCounterCorrectly() {
    ObjectNode state = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1},
        new int[] {5, 0, 5}, new int[] {4, 0, -7});
    ((ObjectNode) state.path("xiangqi")).put("quietPly", 30);
    ObjectNode next = engine.apply(state, 0, move(5, 0, 4, 0));
    assertEquals(0, next.path("xiangqi").path("quietPly").asInt());
    assertEquals(-7, next.path("xiangqi").path("captured").path(0).asInt());
    ObjectNode initial = engine.apply(engine.initial(2, 0), 0, move(6, 0, 5, 0));
    assertEquals(1, initial.path("xiangqi").path("quietPly").asInt());
  }

  /** 同路两子使用前后，三个或更多兵使用中、二、三等稳定序号。 */
  @ParameterizedTest
  @CsvSource({"5,5,0,5,1,前车平八", "5,7,0,7,1,后车平八",
      "-5,2,0,2,1,后车平二", "-5,4,0,4,1,前车平二"})
  void apply_SameFilePieces_DisambiguatesFrontAndRear(
      int piece, int fr, int fc, int tr, int tc, String expected) {
    ObjectNode state = piece > 0
        ? position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1},
            new int[] {5, 0, piece}, new int[] {7, 0, piece})
        : position(1, new int[] {9, 5, 1}, new int[] {0, 3, -1},
            new int[] {2, 0, piece}, new int[] {4, 0, piece});
    assertEquals(expected, engine.apply(state, piece > 0 ? 0 : 1, move(fr, fc, tr, tc))
        .path("xiangqi").path("notation").asText());
  }

  /** 初始前三层 perft 是独立于策略排序的标准着法数量基准。 */
  @Test
  void legalActions_InitialThreePlyPerft_EqualsKnownCounts() {
    int[] board = XiangqiRules.board(engine.initial(2, 0));
    int[] before = board.clone();
    long second = 0;
    long third = 0;
    for (XiangqiRules.Move move : XiangqiRules.legal(board, 0)) {
      int captured = XiangqiRules.make(board, move);
      List<XiangqiRules.Move> replies = XiangqiRules.legal(board, 1);
      second += replies.size();
      for (XiangqiRules.Move reply : replies) {
        int taken = XiangqiRules.make(board, reply);
        third += XiangqiRules.legal(board, 0).size();
        XiangqiRules.undo(board, reply, taken);
      }
      XiangqiRules.undo(board, move, captured);
    }
    assertEquals(1920, second);
    assertEquals(79666, third);
    org.junit.jupiter.api.Assertions.assertArrayEquals(before, board);
  }

  /** 敌车虽被牵制，其伪攻击仍限制帅的落点；不能用敌方合法移动代替攻击图。 */
  @Test
  void legalActions_EnemyPinnedRook_StillRestrictsKingDestination() {
    ObjectNode state = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1},
        new int[] {9, 3, 5}, new int[] {8, 3, -5});
    int[] board = XiangqiRules.board(state);
    assertTrue(XiangqiRules.pseudo(board, 8 * 9 + 3, 8 * 9 + 5));
    assertFalse(XiangqiRules.legal(board, 1)
        .contains(new XiangqiRules.Move(8 * 9 + 3, 8 * 9 + 5)));
    assertFalse(engine.legalActions(state, 0).contains(move(9, 5, 8, 5)));
  }

  /** 多兵同路必须区别中间兵，三兵以上按顺序编号，不生成重名棋谱。 */
  @Test
  void apply_StackedPawns_DisambiguatesMiddleAndNumberedPawns() {
    ObjectNode three = position(0, new int[] {9, 5, 1}, new int[] {0, 3, -1},
        new int[] {0, 0, 7}, new int[] {2, 0, 7}, new int[] {4, 0, 7});
    assertEquals("中兵平八", engine.apply(three, 0, move(2, 0, 2, 1))
        .path("xiangqi").path("notation").asText());
    XiangqiEngineTest.cell(three, 1, 0, 7);
    assertEquals("三兵平八", engine.apply(three, 0, move(2, 0, 2, 1))
        .path("xiangqi").path("notation").asText());
    XiangqiEngineTest.cell(three, 1, 0, 0);
    XiangqiEngineTest.cell(three, 0, 8, 7);
    XiangqiEngineTest.cell(three, 2, 8, 7);
    assertEquals("前兵九平八", engine.apply(three, 0, move(0, 0, 0, 1))
        .path("xiangqi").path("notation").asText());
    assertEquals("前兵一平二", engine.apply(three, 0, move(0, 8, 0, 7))
        .path("xiangqi").path("notation").asText());
  }
}
