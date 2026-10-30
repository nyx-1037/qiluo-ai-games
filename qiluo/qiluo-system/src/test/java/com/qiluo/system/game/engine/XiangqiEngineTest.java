package com.qiluo.system.game.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 象棋公开契约、输入隔离、棋谱和存档恢复的无外部依赖回归测试。 */
class XiangqiEngineTest {
  private final XiangqiEngine engine = new XiangqiEngine();

  /** 初始局面须具备完整棋子与已知的四十四种合法着法。 */
  @Test
  void initial_TwoPlayers_CreatesStandardBoardAnd44Moves() {
    ObjectNode state = engine.initial(2, 1);
    assertEquals(state, engine.initial(2, 99));
    assertEquals("XIANGQI", state.path("type").asText());
    assertEquals(0, state.path("turn").asInt());
    assertEquals(10, state.path("board").size());
    int[] counts = new int[8];
    for (JsonNode row : state.path("board")) {
      assertEquals(9, row.size());
      for (JsonNode piece : row) {
        counts[Math.abs(piece.asInt())]++;
      }
    }
    assertEquals(List.of(58, 2, 4, 4, 4, 4, 4, 10),
        java.util.Arrays.stream(counts).boxed().toList());
    assertEquals(44, engine.legalActions(state, 0).size());
    assertTrue(engine.legalActions(state, 1).isEmpty());
    assertEquals(-1, state.path("winner").asInt());
    assertThrows(IllegalArgumentException.class, () -> engine.initial(3, 0));
  }

  /** 红黑路数都以己方右侧起算，中文数字不随界面翻转改变。 */
  @Test
  void apply_OpeningMoves_UsesChineseNotationAndImmutableInputs() {
    ObjectNode state = engine.initial(2, 0);
    ObjectNode before = state.deepCopy();
    ObjectNode action = move(7, 7, 7, 4);
    ObjectNode next = engine.apply(state, 0, action);
    assertEquals(before, state);
    assertEquals("炮二平五", next.path("xiangqi").path("notation").asText());
    assertEquals(1, next.path("xiangqi").path("ply").asInt());
    next = engine.apply(next, 1, move(0, 1, 2, 2));
    assertEquals("马二进三", next.path("xiangqi").path("notation").asText());
    action.put("toCol", 8);
    assertEquals(4, engine.apply(state, 0, move(7, 7, 7, 4))
        .path("xiangqi").path("lastMove").path("toCol").asInt());
  }

  /** 非法动作，包括伪造服务器字段，不得产生部分写入。 */
  @Test
  void apply_InvalidInputs_RejectsWithoutMutation() {
    ObjectNode state = engine.initial(2, 0);
    ObjectNode before = state.deepCopy();
    List<ObjectNode> invalid = new ArrayList<>(List.of(
        move(-1, 0, 1, 0), move(9, 9, 8, 0), move(9, 0, 10, 0),
        move(9, 0, 8, -1), move(5, 0, 4, 0), move(0, 0, 1, 0),
        move(9, 0, 9, 1), move(9, 0, 9, 0), move(9, 0, 7, 1),
        move(9, 0, 8, 0).put("winner", 0), move(9, 0, 8, 0).put("fromRow", "9"),
        move(9, 0, 8, 0).put("toRow", 8.1),
        move(9, 0, 8, 0).put("toRow", Long.MAX_VALUE),
        EngineSupport.action("XIANGQI_MOVE"), EngineSupport.action("PASS"),
        EngineSupport.action("XIANGQI_RESIGN").put("seat", 1)));
    invalid.add(null);
    for (ObjectNode action : invalid) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, action));
      assertEquals(before, state);
    }
    assertThrows(IllegalArgumentException.class, () -> engine.apply(null, 0, move(9, 0, 8, 0)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 1, move(0, 0, 1, 0)));
    assertThrows(IllegalArgumentException.class, () -> engine.view(state, -1));
    assertThrows(IllegalArgumentException.class, () -> engine.legalActions(state, 2));
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(state.deepCopy().put("phase", "ROLL"), 0, move(9, 0, 8, 0)));
  }

  /** 白名单必须逐层投影，不能把未知嵌套字段或历史复制给用户。 */
  @Test
  void view_PrivateFieldsAndObserver_DoesNotLeakOrOfferMoves() {
    ObjectNode state = engine.initial(2, 123);
    state.put("_secret", "private");
    ((ObjectNode) state.path("xiangqi")).put("_secret", "nested");
    ObjectNode visible = engine.view(state, 0);
    assertFalse(visible.toString().contains("\"_"));
    assertEquals(44, visible.path("xiangqi").path("legalMoves").size());
    assertTrue(engine.view(state, 1).path("xiangqi").path("legalMoves").isEmpty());
    assertFalse(engine.modelView(state, 0).path("xiangqi").has("legalMoves"));
    cell(visible, 9, 0, 0);
    assertEquals(5, state.path("board").path(9).path(0).asInt());
    assertTrue(visible.path("xiangqi").path("lastMove").isNull());
    assertEquals(-1, visible.path("xiangqi").path("checkedSeat").asInt());
  }

  /** 认输只能是玩家意图，不能成为模型或本地策略的候选。 */
  @Test
  void apply_Resignation_EndsGameWithoutOfferingResignToAi() {
    ObjectNode state = engine.initial(2, 0);
    assertTrue(engine.legalActions(state, 0).stream()
        .allMatch(action -> "XIANGQI_MOVE".equals(action.path("type").asText())));
    ObjectNode ended = engine.apply(state, 0, EngineSupport.action("XIANGQI_RESIGN"));
    assertEquals(1, ended.path("winner").asInt());
    assertEquals("RESIGNATION", ended.path("xiangqi").path("endReason").asText());
    assertEquals("FINISHED", ended.path("phase").asText());
    assertTrue(engine.view(ended, 0).path("xiangqi").path("legalMoves").isEmpty());
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(ended, 0, EngineSupport.action("XIANGQI_RESIGN")));
  }

  /** 每个 JSON 快照可直接恢复，续着结果与未断线局面完全一致。 */
  @Test
  void apply_MultiplePliesAndJsonRestore_PreservesInvariantsAndReplay() throws Exception {
    ObjectNode state = engine.initial(2, 0);
    ObjectMapper mapper = new ObjectMapper();
    for (int ply = 0; ply < 36 && !state.path("finished").asBoolean(); ply++) {
      if (!"PLAY".equals(state.path("phase").asText())) {
        break;
      }
      int seat = state.path("turn").asInt();
      List<ObjectNode> legal = engine.legalActions(state, seat);
      assertFalse(legal.isEmpty());
      ObjectNode selected = legal.get((ply * 7 + 3) % legal.size());
      ObjectNode before = state.deepCopy();
      ObjectNode restored = (ObjectNode) mapper.readTree(state.toString());
      ObjectNode next = engine.apply(state, seat, selected);
      assertEquals(next, engine.apply(restored, seat, selected));
      assertEquals(before, state);
      assertNotEquals(state.path("board"), next.path("board"));
      assertEquals(ply + 1, next.path("xiangqi").path("ply").asInt());
      int pieces = 0;
      int generals = 0;
      for (JsonNode row : next.path("board")) {
        for (JsonNode piece : row) {
          pieces += piece.asInt() == 0 ? 0 : 1;
          generals += Math.abs(piece.asInt()) == 1 ? 1 : 0;
        }
      }
      assertEquals(2, generals);
      assertEquals(32, pieces + next.path("xiangqi").path("captured").size());
      assertFalse(engine.view(next, seat).toString().contains("_history"));
      state = next;
    }
  }

  /** 构造仅限测试使用的公开意图。 */
  static ObjectNode move(int fromRow, int fromCol, int toRow, int toCol) {
    return EngineSupport.action("XIANGQI_MOVE").put("fromRow", fromRow)
        .put("fromCol", fromCol).put("toRow", toRow).put("toCol", toCol);
  }

  /** 构造残局时去掉初始历史，由引擎在下一着重新建立历史起点。 */
  static ObjectNode position(int turn, int[]... pieces) {
    ObjectNode state = new XiangqiEngine().initial(2, 0).put("turn", turn);
    for (int row = 0; row < 10; row++) {
      for (int col = 0; col < 9; col++) {
        cell(state, row, col, 0);
      }
    }
    for (int[] piece : pieces) {
      cell(state, piece[0], piece[1], piece[2]);
    }
    state.remove("_history");
    state.remove("_limits");
    return state;
  }

  /** 在测试的独立棋盘上放置棋子。 */
  static void cell(ObjectNode state, int row, int col, int piece) {
    ((ArrayNode) state.path("board").path(row)).set(col,
        EngineSupport.array().numberNode(piece));
  }
}
