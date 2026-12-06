package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineTestSupport.action;
import static com.qiluo.system.game.engine.EngineTestSupport.cell;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 中国跳棋连跳、国际跳棋强制吃子与升王、胜负和棋、白名单投影及有界策略测试。 */
class CheckersEngineTest {
  private final GameEngine engine = new CheckersEngine();

  @Test
  void initial_BothVariants_BuildsDeterministicBoards() {
    assertEquals("CHECKERS", engine.type());
    ObjectNode cn = engine.initial(2, 7, "CN");
    assertEquals(cn, engine.initial(2, 7, "CN"));
    assertEquals(cn, engine.initial(2, 999, "CN"));
    assertEquals(cn, engine.initial(2, 7));
    assertEquals(cn, engine.initial(2, 7, null));
    assertEquals(cn, engine.initial(2, 7, ""));
    assertEquals(17, cn.path("board").size());
    assertEquals(121, count(cn, 0) + count(cn, 1) + count(cn, 2));
    assertEquals(10, count(cn, 1));
    assertEquals(10, count(cn, 2));
    assertEquals("CN", cn.path("checkers").path("variant").asText());
    assertEquals(17, cn.path("checkers").path("size").asInt());
    assertEquals(10, cn.path("checkers").path("zones").path("startA").size());
    assertEquals(10, cn.path("checkers").path("zones").path("startB").size());
    assertEquals("", cn.path("checkers").path("notation").asText());
    assertTrue(cn.path("checkers").path("lastMove").isNull());

    ObjectNode intl = engine.initial(2, 7, "INTL");
    assertEquals(intl, engine.initial(2, 7, "INTL"));
    assertEquals(8, intl.path("board").size());
    assertEquals(12, count(intl, 1));
    assertEquals(12, count(intl, 2));
    assertEquals("INTL", intl.path("checkers").path("variant").asText());
    assertEquals(8, intl.path("checkers").path("size").asInt());
    assertFalse(intl.path("checkers").has("zones"));
    assertEquals(0, intl.path("checkers").path("kings").path(0).asInt());

    assertThrows(IllegalArgumentException.class, () -> engine.initial(3, 0, "CN"));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(1, 0));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(2, 0, "cn"));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(2, 0, "XX"));
  }

  @Test
  void apply_CnSingleStep_UpdatesBoardNotationAndSnapshot() {
    ObjectNode state = engine.initial(2, 0, "CN");
    ObjectNode move = move(4, 13, 4, 12);
    assertTrue(engine.legalActions(state, 0).contains(move));
    ObjectNode before = state.deepCopy();
    ObjectNode next = engine.apply(state, 0, move);
    assertEquals(before, state);
    assertEquals(0, next.path("board").path(4).path(13).asInt());
    assertEquals(1, next.path("board").path(4).path(12).asInt());
    assertEquals(1, next.path("turn").asInt());
    assertEquals(1, next.path("checkers").path("ply").asInt());
    assertEquals("N5\u2192M5", next.path("checkers").path("notation").asText());
    assertEquals(2, next.path("checkers").path("lastMove").path("path").size());
    assertTrue(next.path("checkers").path("lastMove").path("captures").isEmpty());
    assertFalse(next.path("checkers").path("lastMove").path("promoted").asBoolean());
    assertEquals(0, next.path("checkers").path("progress").path(0).asInt());
    assertTrue(engine.legalActions(next, 0).isEmpty());
    assertFalse(engine.legalActions(next, 1).isEmpty());
  }

  @Test
  void apply_CnJumpChain_AcceptsJumpsAndKeepsJumpedMarbles() {
    ObjectNode state = cnBoard(8, 8, 1, 8, 9, 2, 9, 10, 2, 0, 12, 2);
    ObjectNode chain = move(8, 8, 8, 10, 10, 10);
    assertTrue(engine.legalActions(state, 0).contains(chain));
    assertTrue(engine.legalActions(state, 0).contains(move(8, 8, 8, 10)));
    ObjectNode next = engine.apply(state, 0, chain);
    assertEquals(0, next.path("board").path(8).path(8).asInt());
    assertEquals(1, next.path("board").path(10).path(10).asInt());
    // 中国跳棋只越过不吃掉，被越过的弹珠留在原位。
    assertEquals(2, next.path("board").path(8).path(9).asInt());
    assertEquals(2, next.path("board").path(9).path(10).asInt());
    assertEquals("I9\u2192K9\u2192K11（连跳 2 步）", next.path("checkers").path("notation").asText());
    assertFalse(next.path("finished").asBoolean());
  }

  @Test
  void apply_CnIllegalPaths_RejectWithoutMutation() {
    ObjectNode state = cnBoard(8, 8, 1, 8, 9, 2, 8, 11, 2, 9, 10, 2, 7, 7, 2, 0, 12, 2);
    List<ObjectNode> invalid =
        List.of(
            move(8, 8, 8, 9),
            move(8, 8, 8, 13),
            move(8, 8, 10, 10),
            move(8, 8, 8, 7, 6, 7),
            move(8, 8, 8, 10, 8, 12, 8, 10),
            move(8, 9, 8, 10),
            move(0, 12, 1, 12),
            move(8, 8));
    ObjectNode before = state.deepCopy();
    for (ObjectNode move : invalid) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, move));
      assertEquals(before, state);
    }
    // 跳过空洞与跳过空位同样拒绝。
    ObjectNode empty = cnBoard(8, 8, 1, 0, 12, 2);
    assertThrows(IllegalArgumentException.class, () -> engine.apply(empty, 0, move(8, 8, 8, 10)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(empty, 0, move(8, 8, 8, 12)));
  }

  @Test
  void apply_CnAllMarblesInOppositeZone_Wins() {
    ObjectNode state =
        cnBoard(12, 3, 1, 11, 3, 1, 10, 3, 1, 12, 2, 1, 11, 2, 1, 10, 2, 1, 12, 1, 1, 11, 1, 1,
            12, 0, 1, 9, 4, 1, 16, 4, 2);
    ObjectNode next = engine.apply(state, 0, move(9, 4, 9, 3));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(0, next.path("winner").asInt());
    assertEquals("FINISHED", next.path("phase").asText());
    assertEquals("全部弹珠进入对方阵地", next.path("checkers").path("endReason").asText());
    assertEquals(10, next.path("checkers").path("progress").path(0).asInt());
    assertTrue(engine.legalActions(next, 0).isEmpty());
    assertTrue(engine.legalActions(next, 1).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> engine.apply(next, 1, move(16, 4, 15, 4)));
  }

  @Test
  void apply_CnPlyLimit_Draws() {
    ObjectNode state = engine.initial(2, 0, "CN");
    ((ObjectNode) state.path("checkers")).put("ply", 399);
    ObjectNode next = engine.apply(state, 0, engine.legalActions(state, 0).get(0));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(-1, next.path("winner").asInt());
    assertEquals(400, next.path("checkers").path("ply").asInt());
    assertEquals("400 手未分胜负，判和", next.path("checkers").path("endReason").asText());
  }

  @Test
  void apply_CnOpponentWithoutMove_Draws() {
    ObjectNode state = cnBoard(4, 16, 2, 4, 15, 1, 5, 15, 1, 4, 14, 1, 6, 14, 1, 8, 8, 1);
    ObjectNode next = engine.apply(state, 0, move(8, 8, 8, 9));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(-1, next.path("winner").asInt());
    assertEquals("无合法移动，判和", next.path("checkers").path("endReason").asText());
  }

  @Test
  void apply_IntlForcedCapture_RejectsQuietMove() {
    ObjectNode state = intlBoard(2, 1, 1, 3, 2, 2, 6, 1, 2, 0, 1, 1);
    ObjectNode capture = move(2, 1, 4, 3);
    assertEquals(List.of(capture), engine.legalActions(state, 0));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, move(0, 1, 1, 0)));
    ObjectNode next = engine.apply(state, 0, capture);
    assertEquals(0, next.path("board").path(3).path(2).asInt());
    assertEquals(0, next.path("board").path(2).path(1).asInt());
    assertEquals(1, next.path("board").path(4).path(3).asInt());
    assertEquals(1, next.path("checkers").path("captured").path(0).asInt());
    assertEquals(0, next.path("checkers").path("captured").path(1).asInt());
    assertEquals("B3\u2192D5（吃 1 子）", next.path("checkers").path("notation").asText());
    assertEquals(1, next.path("checkers").path("lastMove").path("captures").size());
    assertEquals(0, next.path("checkers").path("quietPlies").asInt());
    assertEquals(1, next.path("turn").asInt());
    assertFalse(next.path("finished").asBoolean());
  }

  @Test
  void apply_IntlQuietMove_MarksMustCaptureForOpponent() {
    ObjectNode state = intlBoard(0, 1, 1, 5, 4, 1, 3, 2, 1, 4, 3, 2, 6, 1, 2);
    ObjectNode next = engine.apply(state, 0, move(0, 1, 1, 0));
    assertTrue(next.path("checkers").path("mustCapture").asBoolean());
    assertEquals(List.of(move(4, 3, 2, 1)), engine.legalActions(next, 1));
    assertEquals(1, next.path("checkers").path("quietPlies").asInt());
  }

  @Test
  void apply_IntlChainCapture_RequiresCompleteChain() {
    ObjectNode state = intlBoard(1, 0, 1, 2, 1, 2, 4, 3, 2, 7, 0, 2, 7, 2, 2);
    ObjectNode chain = move(1, 0, 3, 2, 5, 4);
    assertEquals(List.of(chain), engine.legalActions(state, 0));
    ObjectNode before = state.deepCopy();
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, move(1, 0, 3, 2)));
    assertEquals(before, state);
    ObjectNode next = engine.apply(state, 0, chain);
    assertEquals(0, next.path("board").path(2).path(1).asInt());
    assertEquals(0, next.path("board").path(4).path(3).asInt());
    assertEquals(1, next.path("board").path(5).path(4).asInt());
    assertEquals(2, next.path("checkers").path("captured").path(0).asInt());
    assertEquals(2, next.path("checkers").path("lastMove").path("captures").size());
    assertEquals("A2\u2192C4\u2192E6（吃 2 子）", next.path("checkers").path("notation").asText());
    assertFalse(next.path("finished").asBoolean());
  }

  @Test
  void apply_IntlPromotion_EndsTurnImmediately() {
    ObjectNode state = intlBoard(5, 2, 1, 6, 3, 2, 6, 5, 2, 2, 1, 2);
    ObjectNode promote = move(5, 2, 7, 4);
    assertEquals(List.of(promote), engine.legalActions(state, 0));
    // 升王后即使还能吃子也不得继续连吃。
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, move(5, 2, 7, 4, 5, 6)));
    ObjectNode next = engine.apply(state, 0, promote);
    assertEquals(3, next.path("board").path(7).path(4).asInt());
    assertEquals(1, next.path("checkers").path("kings").path(0).asInt());
    assertEquals(0, next.path("checkers").path("kings").path(1).asInt());
    assertTrue(next.path("checkers").path("lastMove").path("promoted").asBoolean());
    assertEquals("C6\u2192E8（吃 1 子）（升王）", next.path("checkers").path("notation").asText());
    assertEquals(0, next.path("checkers").path("quietPlies").asInt());
    assertEquals(1, next.path("turn").asInt());
  }

  @Test
  void apply_IntlKing_MovesInAllDiagonals() {
    ObjectNode state = intlBoard(3, 2, 3, 6, 5, 2);
    List<ObjectNode> legal = engine.legalActions(state, 0);
    assertEquals(4, legal.size());
    assertTrue(legal.contains(move(3, 2, 2, 1)));
    assertTrue(legal.contains(move(3, 2, 2, 3)));
    assertTrue(legal.contains(move(3, 2, 4, 1)));
    assertTrue(legal.contains(move(3, 2, 4, 3)));
    ObjectNode next = engine.apply(state, 0, move(3, 2, 2, 1));
    assertEquals(3, next.path("board").path(2).path(1).asInt());
    assertEquals("C4\u2192B3", next.path("checkers").path("notation").asText());
    assertEquals(1, next.path("checkers").path("quietPlies").asInt());
  }

  @Test
  void apply_IntlKing_CapturesBackwards() {
    ObjectNode state = intlBoard(3, 2, 3, 2, 1, 2, 6, 5, 2);
    ObjectNode capture = move(3, 2, 1, 0);
    assertEquals(List.of(capture), engine.legalActions(state, 0));
    ObjectNode next = engine.apply(state, 0, capture);
    assertEquals(0, next.path("board").path(2).path(1).asInt());
    assertEquals(3, next.path("board").path(1).path(0).asInt());
    assertEquals("C4\u2192A2（吃 1 子）", next.path("checkers").path("notation").asText());
    assertFalse(next.path("finished").asBoolean());
  }

  @Test
  void apply_IntlQuietPlies_Draws() {
    ObjectNode state = engine.initial(2, 0, "INTL");
    ((ObjectNode) state.path("checkers")).put("quietPlies", 79);
    ObjectNode next = engine.apply(state, 0, move(2, 1, 3, 0));
    assertEquals(80, next.path("checkers").path("quietPlies").asInt());
    assertTrue(next.path("finished").asBoolean());
    assertEquals(-1, next.path("winner").asInt());
    assertEquals("80 手无吃子或升王，判和", next.path("checkers").path("endReason").asText());
  }

  @Test
  void apply_IntlOpponentWithoutMove_Wins() {
    ObjectNode state = intlBoard(2, 1, 1, 0, 1, 2);
    ObjectNode next = engine.apply(state, 0, move(2, 1, 3, 2));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(0, next.path("winner").asInt());
    assertEquals("对方无合法移动", next.path("checkers").path("endReason").asText());
  }

  @Test
  void apply_IntlCaptureAll_Wins() {
    ObjectNode state = intlBoard(2, 1, 1, 3, 2, 2);
    assertEquals(List.of(move(2, 1, 4, 3)), engine.legalActions(state, 0));
    ObjectNode next = engine.apply(state, 0, move(2, 1, 4, 3));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(0, next.path("winner").asInt());
    assertEquals("吃光对方棋子", next.path("checkers").path("endReason").asText());
  }

  @Test
  void view_OtherSeat_HidesLegalMovesAndKeepsPublicSnapshot() {
    ObjectNode state = engine.initial(2, 0, "CN");
    ObjectNode own = engine.view(state, 0);
    assertEquals(engine.legalActions(state, 0).size(), own.path("checkers").path("legalMoves").size());
    assertEquals(10, own.path("checkers").path("zones").path("startA").size());
    ObjectNode other = engine.view(state, 1);
    assertTrue(other.path("checkers").path("legalMoves").isEmpty());
    assertEquals(state.path("board"), other.path("board"));
    assertThrows(IllegalArgumentException.class, () -> engine.view(state, 2));
    assertThrows(IllegalArgumentException.class, () -> engine.view(state, -1));
    // 视图与状态彼此独立，修改投影不会污染权威状态。
    own.put("type", "X");
    ((ObjectNode) own.path("checkers")).put("variant", "INTL");
    assertEquals("CHECKERS", state.path("type").asText());
    assertEquals("CN", state.path("checkers").path("variant").asText());
    assertNotEquals(state, own);

    ObjectNode intl = engine.view(engine.initial(2, 0, "INTL"), 0);
    assertFalse(intl.path("checkers").has("zones"));
    assertFalse(intl.path("checkers").path("legalMoves").isEmpty());

    ObjectNode finished = engine.apply(state, 0, engine.legalActions(state, 0).get(0));
    ((ObjectNode) finished.path("checkers")).put("ply", 400);
    ObjectNode terminal = engine.apply(finished, 1, engine.legalActions(finished, 1).get(0));
    assertTrue(engine.view(terminal, 1).path("checkers").path("legalMoves").isEmpty());
  }

  @Test
  void modelView_AppendsBoardText() {
    ObjectNode cn = engine.modelView(engine.initial(2, 0, "CN"), 0);
    String cnText = cn.path("boardText").asText();
    assertTrue(cnText.startsWith("     A B C"));
    assertEquals(18, cnText.split("\n").length);
    assertEquals(engine.view(engine.initial(2, 0, "CN"), 0).path("checkers"),
        cn.path("checkers"));
    ObjectNode intl = engine.modelView(engine.initial(2, 0, "INTL"), 0);
    assertTrue(intl.path("boardText").asText().startsWith("    A B C D E F G H"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CN", "INTL"})
  void candidateActions_AreSubsetOfLegalActions(String variant) {
    ObjectNode state = engine.initial(2, 0, variant);
    List<ObjectNode> legal = engine.legalActions(state, 0);
    List<ObjectNode> candidates = engine.candidateActions(state, 0);
    assertFalse(candidates.isEmpty());
    assertTrue(legal.containsAll(candidates));
    assertEquals(Math.min("CN".equals(variant) ? 12 : 10, legal.size()), candidates.size());
    assertTrue(engine.candidateActions(state, 1).isEmpty());
    assertTrue(engine.legalActions(state, 1).isEmpty());
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 3, 5})
  void chooseLocal_ReturnsFirstCandidateAndRejectsTerminal(int difficulty) {
    ObjectNode state = engine.initial(2, 0, "CN");
    ObjectNode before = state.deepCopy();
    ObjectNode move = engine.chooseLocal(state, 0, "稳健", difficulty);
    assertTrue(engine.legalActions(state, 0).contains(move));
    assertEquals(engine.candidateActions(state, 0).get(0), move);
    assertEquals(move, engine.chooseLocal(state, 0, null, difficulty));
    assertEquals(before, state);
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(state, 1, "稳健", 3));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(state, 5, "稳健", 3));
    ObjectNode intl = engine.initial(2, 0, "INTL");
    assertTrue(engine.legalActions(intl, 0).contains(engine.chooseLocal(intl, 0, "激进", 3)));
    ObjectNode terminal = intlBoard(2, 1, 1, 0, 1, 2);
    ObjectNode finished = engine.apply(terminal, 0, move(2, 1, 3, 2));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(finished, 0, "稳健", 3));
  }

  @Test
  void apply_InvalidInputs_RejectWithoutMutation() {
    ObjectNode state = engine.initial(2, 0, "CN");
    List<ObjectNode> invalid =
        List.of(
            move(4, 13, 4, 17),
            move(4, 13, 4, 12).put("winner", 0),
            move(4, 13, 4, 12).put("type", "PASS"),
            action("PLACE"),
            action("CHECKERS_MOVE"),
            points(point(4, 13).put("seat", 0), point(4, 12)),
            points(JsonNodeFactory.instance.objectNode().put("row", "4").put("col", 12),
                point(4, 12)),
            points(point(4, 13), point(4, 12).put("col", 1.5)));
    ObjectNode before = state.deepCopy();
    for (ObjectNode move : invalid) {
      ObjectNode actionBefore = move.deepCopy();
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, move));
      assertEquals(before, state);
      assertEquals(actionBefore, move);
    }
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, null));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(null, 0, move(4, 13, 4, 12)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 1, move(4, 13, 4, 12)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 2, move(4, 13, 4, 12)));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(state.deepCopy().put("phase", "ROLL"), 0, move(4, 13, 4, 12)));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(state.deepCopy().put("type", "GOMOKU"), 0, move(4, 13, 4, 12)));
    // 国际跳棋坐标按 8×8 裁决。
    ObjectNode intl = engine.initial(2, 0, "INTL");
    assertThrows(IllegalArgumentException.class, () -> engine.apply(intl, 0, move(2, 1, 3, 9)));
  }

  @Test
  @Timeout(120)
  void apply_SeededPlay_KeepsInvariantsAndJsonRoundTrip() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    for (String variant : List.of("CN", "INTL")) {
      ObjectNode state = engine.initial(2, 0, variant);
      int steps = 0;
      while (!state.path("finished").asBoolean() && steps < 6) {
        int seat = state.path("turn").asInt();
        List<ObjectNode> legal = engine.legalActions(state, seat);
        assertFalse(legal.isEmpty(), variant + " 卡在无合法动作状态");
        ObjectNode move = engine.chooseLocal(state, seat, "稳健", 3);
        assertTrue(legal.contains(move));
        ObjectNode before = state.deepCopy();
        ObjectNode actionBefore = move.deepCopy();
        ObjectNode next = engine.apply(state, seat, move);
        assertEquals(before, state);
        assertEquals(actionBefore, move);
        assertFalse(next.path("checkers").path("notation").asText().isEmpty());
        ObjectNode restored = (ObjectNode) mapper.readTree(state.toString());
        assertEquals(next.toString(), engine.apply(restored, seat, move).toString());
        for (int viewer = 0; viewer < 2; viewer++) {
          ObjectNode visible = engine.view(next, viewer);
          visible.fieldNames().forEachRemaining(name -> assertTrue(
              List.of("type", "turn", "phase", "winner", "finished", "board", "checkers")
                  .contains(name)));
          if (viewer != next.path("turn").asInt() || next.path("finished").asBoolean()) {
            assertTrue(visible.path("checkers").path("legalMoves").isEmpty());
          } else {
            assertFalse(visible.path("checkers").path("legalMoves").isEmpty());
          }
        }
        state = next;
        steps++;
      }
    }
  }

  private static ObjectNode cnBoard(int... placements) {
    ObjectNode state = new CheckersEngine().initial(2, 0, "CN");
    for (int row = 0; row < 17; row++) {
      for (int col = 0; col < 17; col++) {
        if (state.path("board").path(row).path(col).asInt() != -1) {
          cell(state, row, col, 0);
        }
      }
    }
    return place(state, placements);
  }

  private static ObjectNode intlBoard(int... placements) {
    ObjectNode state = new CheckersEngine().initial(2, 0, "INTL");
    for (int row = 0; row < 8; row++) {
      for (int col = 0; col < 8; col++) {
        cell(state, row, col, 0);
      }
    }
    return place(state, placements);
  }

  private static ObjectNode place(ObjectNode state, int... placements) {
    for (int index = 0; index < placements.length; index += 3) {
      cell(state, placements[index], placements[index + 1], placements[index + 2]);
    }
    return state;
  }

  private static int count(ObjectNode state, int value) {
    int total = 0;
    for (JsonNode row : state.path("board")) {
      for (JsonNode item : row) {
        if (item.asInt() == value) {
          total++;
        }
      }
    }
    return total;
  }

  private static ObjectNode point(int row, int col) {
    return JsonNodeFactory.instance.objectNode().put("row", row).put("col", col);
  }

  private static ObjectNode points(JsonNode... items) {
    ObjectNode result = action("CHECKERS_MOVE");
    ArrayNode path = result.putArray("path");
    for (JsonNode item : items) {
      path.add(item);
    }
    return result;
  }

  private static ObjectNode move(int... coordinates) {
    JsonNode[] items = new JsonNode[coordinates.length / 2];
    for (int index = 0; index < items.length; index++) {
      items[index] = point(coordinates[index * 2], coordinates[index * 2 + 1]);
    }
    return points(items);
  }
}
