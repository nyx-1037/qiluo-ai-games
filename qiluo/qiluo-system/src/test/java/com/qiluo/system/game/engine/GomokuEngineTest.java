package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineTestSupport.action;
import static com.qiluo.system.game.engine.EngineTestSupport.cell;
import static com.qiluo.system.game.engine.EngineTestSupport.place;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 五子棋四方向、长连、和棋、输入边界和有界策略测试。 */
class GomokuEngineTest {
  private final GameEngine engine = new GomokuEngine();

  @Test
  void initial_TwoPlayers_CreatesEmptyBlackFirstBoard() {
    ObjectNode state = engine.initial(2, 1);
    assertEquals(state, engine.initial(2, 999));
    assertEquals(15, state.path("board").size());
    assertEquals(225, engine.legalActions(state, 0).size());
    assertTrue(engine.legalActions(state, 1).isEmpty());
    assertEquals(-1, state.path("winner").asInt());
    assertThrows(IllegalArgumentException.class, () -> engine.initial(3, 0));
  }

  @ParameterizedTest
  @CsvSource({"0,0,0,1", "0,14,1,0", "0,0,1,1", "0,14,1,-1"})
  void apply_FiveInEachDirection_WinsAtEdge(int row, int col, int dr, int dc) {
    ObjectNode state = engine.initial(2, 0);
    for (int i = 0; i < 4; i++) {
      cell(state, row + i * dr, col + i * dc, 1);
    }
    ObjectNode before = state.deepCopy();
    ObjectNode next = engine.apply(state, 0, place(row + 4 * dr, col + 4 * dc));
    assertEquals(before, state);
    assertTrue(next.path("finished").asBoolean());
    assertEquals(0, next.path("winner").asInt());
    assertEquals(5, next.path("winningLine").size());
    assertTrue(engine.legalActions(next, 0).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> engine.apply(next, 0, place(7, 7)));
  }

  @Test
  void apply_WhiteLongConnection_WinsWithoutForbiddenMove() {
    ObjectNode state = engine.initial(2, 0).put("turn", 1);
    for (int col : new int[] {0, 1, 2, 4, 5}) {
      cell(state, 14, col, 2);
    }
    ObjectNode next = engine.apply(state, 1, place(14, 3));
    assertEquals(1, next.path("winner").asInt());
    assertEquals(6, next.path("winningLine").size());
  }

  @Test
  void apply_LastEmptyCellWithoutFive_Draws() {
    ObjectNode state = engine.initial(2, 0);
    // 该周期染色在横、竖和两条斜线方向均不存在连续五子。
    for (int row = 0; row < 15; row++) {
      for (int col = 0; col < 15; col++) {
        cell(state, row, col, (row + 2 * col) % 4 < 2 ? 1 : 2);
      }
    }
    cell(state, 14, 14, 0);
    state.put("turn", 1);
    ObjectNode next = engine.apply(state, 1, place(14, 14));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(-1, next.path("winner").asInt());
    assertTrue(next.path("winningLine").isEmpty());
  }

  @Test
  void apply_ValidMove_AlternatesColorsAndDeepCopies() {
    ObjectNode initial = engine.initial(2, 0);
    ObjectNode move = place(7, 7);
    ObjectNode next = engine.apply(initial, 0, move);
    assertEquals(0, initial.path("board").path(7).path(7).asInt());
    assertEquals(1, next.path("board").path(7).path(7).asInt());
    assertEquals(1, next.path("turn").asInt());
    ObjectNode white = engine.apply(next, 1, place(7, 8));
    assertEquals(2, white.path("board").path(7).path(8).asInt());
    move.put("row", 1);
    assertEquals(7, next.path("lastMove").path("row").asInt());
    ObjectNode view = engine.view(next, 0);
    cell(view, 7, 7, 2);
    assertNotEquals(view, next);
  }

  @Test
  void apply_InvalidInputs_RejectsWithoutMutation() {
    ObjectNode state = engine.initial(2, 0);
    List<ObjectNode> invalid =
        List.of(
            place(-1, 0), place(15, 0), place(0, 15), place(0, -1),
            action("PLACE"), action("PASS"), place(0, 0).put("row", "1"),
            place(0, 0).put("row", 1.2), place(0, 0).put("row", Long.MAX_VALUE),
            place(0, 0).put("winner", 0));
    ObjectNode before = state.deepCopy();
    for (ObjectNode move : invalid) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, move));
      assertEquals(before, state);
    }
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, null));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(null, 0, place(0, 0)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 1, place(0, 0)));
    assertThrows(IllegalArgumentException.class, () -> engine.view(state, -1));
    ObjectNode occupied = engine.apply(state, 0, place(0, 0));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(occupied, 1, place(0, 0)));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(state.deepCopy().put("phase", "ROLL"), 0, place(0, 0)));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 1, 3, 5, 99})
  void chooseLocal_ImmediateWinOrBlock_PreservesMandatoryMove(int difficulty) {
    ObjectNode state = engine.initial(2, 0);
    cell(state, 0, 0, 2);
    for (int col = 1; col <= 4; col++) {
      cell(state, 0, col, 1);
      cell(state, 14, col, 2);
    }
    assertEquals(place(0, 5), engine.chooseLocal(state, 0, "激进", difficulty));
    ObjectNode defend = engine.initial(2, 0);
    cell(defend, 0, 0, 1);
    for (int col = 1; col <= 4; col++) {
      cell(defend, 0, col, 2);
    }
    assertEquals(place(0, 5), engine.chooseLocal(defend, 0, "谨慎", difficulty));
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 3, 5})
  void chooseLocal_NoImmediateThreat_UsesBoundedLegalSearch(int difficulty) {
    ObjectNode state = engine.initial(2, 0);
    ObjectNode before = state.deepCopy();
    String personality = difficulty == 1 ? null : "AGGRESSIVE";
    ObjectNode move = engine.chooseLocal(state, 0, personality, difficulty);
    assertTrue(engine.legalActions(state, 0).contains(move));
    assertEquals(before, state);
    assertEquals(move, engine.chooseLocal(state, 0, personality, difficulty));
    assertFalse(engine.apply(state, 0, move).path("finished").asBoolean());
  }
}
