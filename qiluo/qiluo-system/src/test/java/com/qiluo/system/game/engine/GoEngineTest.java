package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineTestSupport.action;
import static com.qiluo.system.game.engine.EngineTestSupport.cell;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 围棋路数、提子、禁着、劫争、数子终局、白名单投影和有界候选的纯规则测试。 */
class GoEngineTest {
  private final GameEngine engine = new GoEngine();

  private static ObjectNode go(int row, int col) {
    return action("GO_PLACE").put("row", row).put("col", col);
  }

  private static void fillRows(ObjectNode state, int fromRow, int toRow, int color) {
    int size = state.path("go").path("size").asInt();
    for (int row = fromRow; row <= toRow; row++) {
      for (int col = 0; col < size; col++) {
        cell(state, row, col, color);
      }
    }
  }

  /** 三种路数都给出全空棋盘与完整初始契约。 */
  @ParameterizedTest
  @CsvSource({"9,9", "13,13", "19,19"})
  void initial_SupportedVariants_CreatesEmptyContract(int expected, String variant) {
    ObjectNode state = engine.initial(2, 1, variant);
    assertEquals("GO", state.path("type").asText());
    assertEquals(0, state.path("turn").asInt());
    assertEquals("PLAY", state.path("phase").asText());
    assertEquals(-1, state.path("winner").asInt());
    assertFalse(state.path("finished").asBoolean());
    assertEquals(expected, state.path("board").size());
    assertEquals(expected, state.path("board").path(0).size());
    assertEquals(expected, state.path("go").path("size").asInt());
    assertEquals(0, state.path("go").path("captures").path(0).asInt());
    assertEquals(0, state.path("go").path("captures").path(1).asInt());
    assertTrue(state.path("go").path("koPoint").isNull());
    assertTrue(state.path("go").path("lastMove").isNull());
    assertEquals(0, state.path("go").path("passes").asInt());
    assertEquals(0, state.path("go").path("moveNumber").asInt());
    assertEquals("", state.path("go").path("endReason").asText());
    assertEquals("", state.path("go").path("notation").asText());
    assertFalse(state.path("go").has("territory"));
    assertFalse(state.path("go").has("score"));
    assertFalse(state.has("ruleVersion"));
    assertEquals(expected * expected + 2, engine.legalActions(state, 0).size());
    assertTrue(engine.legalActions(state, 1).isEmpty());
  }

  /** 默认九路，种子不影响局面，路数与人数必须落在白名单内。 */
  @Test
  void initial_DefaultVariantAndInvalidInputs_Rejects() {
    assertEquals(9, engine.initial(2, 0).path("go").path("size").asInt());
    assertEquals(9, engine.initial(2, 0, "").path("go").path("size").asInt());
    assertEquals(9, engine.initial(2, 0, null).path("go").path("size").asInt());
    assertEquals(engine.initial(2, 42, "19"), engine.initial(2, 42, "19"));
    assertEquals(engine.initial(2, 1), engine.initial(2, 999));
    assertNotEquals(engine.initial(2, 42, "19"), engine.initial(2, 42, "13"));
    for (String variant : List.of("7", "99", "9.0", " 9", "GO", "9路")) {
      assertThrows(IllegalArgumentException.class, () -> engine.initial(2, 0, variant));
    }
    assertThrows(IllegalArgumentException.class, () -> engine.initial(1, 0));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(3, 0, "9"));
  }

  /** 落子写棋谱、换手并保持输入不变。 */
  @Test
  void apply_Place_UpdatesNotationAndKeepsInputs() {
    ObjectNode state = engine.initial(2, 0, "9");
    ObjectNode before = state.deepCopy();
    ObjectNode move = go(3, 3);
    ObjectNode next = engine.apply(state, 0, move);
    assertEquals(before, state);
    assertEquals(go(3, 3), move);
    assertEquals(1, next.path("board").path(3).path(3).asInt());
    assertEquals(1, next.path("turn").asInt());
    assertEquals("黑 D4", next.path("go").path("notation").asText());
    assertEquals(1, next.path("go").path("moveNumber").asInt());
    assertEquals(3, next.path("go").path("lastMove").path("row").asInt());
    assertEquals(3, next.path("go").path("lastMove").path("col").asInt());
    assertTrue(next.path("go").path("koPoint").isNull());
    ObjectNode white = engine.apply(next, 1, go(8, 8));
    assertEquals(2, white.path("board").path(8).path(8).asInt());
    assertEquals("白 J9", white.path("go").path("notation").asText());
    assertEquals(0, white.path("turn").asInt());
    assertEquals(2, white.path("go").path("moveNumber").asInt());
  }

  /** 编排层写入的规则版本必须随深复制保留。 */
  @Test
  void apply_ExistingRuleVersion_IsPreserved() {
    ObjectNode state = engine.initial(2, 0, "9").put("ruleVersion", 3);
    assertEquals(3, engine.apply(state, 0, go(0, 0)).path("ruleVersion").asInt());
  }

  /** 占点、越界、非整数、夹带字段、错席位与终局后动作一律拒绝且不产生部分写入。 */
  @Test
  void apply_InvalidInputs_RejectsWithoutMutation() {
    ObjectNode state = engine.initial(2, 0, "9");
    List<ObjectNode> invalid =
        List.of(
            go(-1, 0), go(9, 0), go(0, 9), go(0, -1),
            action("GO_PLACE"), action("PLACE"), action("GO_PASS").put("seat", 1),
            action("GO_RESIGN").put("winner", 0), go(0, 0).put("row", "1"),
            go(0, 0).put("col", 1.2), go(0, 0).put("row", Long.MAX_VALUE),
            go(0, 0).put("winner", 0));
    ObjectNode before = state.deepCopy();
    for (ObjectNode move : invalid) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, move));
      assertEquals(before, state);
    }
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, null));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(null, 0, go(0, 0)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 1, go(0, 0)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 2, go(0, 0)));
    assertThrows(IllegalArgumentException.class, () -> engine.legalActions(state, 2));
    assertThrows(IllegalArgumentException.class, () -> engine.view(state, -1));
    ObjectNode occupied = engine.apply(state, 0, go(0, 0));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(occupied, 1, go(0, 0)));
    assertThrows(
        IllegalArgumentException.class,
        () -> engine.apply(state.deepCopy().put("phase", "ROLL"), 0, go(0, 0)));
  }

  /** 无气的对方棋块整体提掉并计入本方提子数。 */
  @Test
  void apply_Capture_RemovesGroupAndCountsStones() {
    ObjectNode state = engine.initial(2, 0, "9");
    cell(state, 0, 0, 2);
    cell(state, 0, 1, 2);
    cell(state, 1, 0, 1);
    cell(state, 1, 1, 1);
    ObjectNode next = engine.apply(state, 0, go(0, 2));
    assertEquals(0, next.path("board").path(0).path(0).asInt());
    assertEquals(0, next.path("board").path(0).path(1).asInt());
    assertEquals(2, next.path("go").path("captures").path(0).asInt());
    assertEquals(0, next.path("go").path("captures").path(1).asInt());
    assertTrue(next.path("go").path("koPoint").isNull());

    ObjectNode corner = engine.initial(2, 0, "9");
    cell(corner, 0, 0, 1);
    cell(corner, 0, 1, 2);
    corner.put("turn", 1);
    ObjectNode captured = engine.apply(corner, 1, go(1, 0));
    assertEquals(0, captured.path("board").path(0).path(0).asInt());
    assertEquals(1, captured.path("go").path("captures").path(1).asInt());
  }

  /** 自杀禁着非法；提子后自己有气则合法。 */
  @Test
  void apply_Suicide_IsRejectedUnlessItCaptures() {
    ObjectNode state = engine.initial(2, 0, "9");
    cell(state, 0, 1, 2);
    cell(state, 1, 0, 2);
    ObjectNode before = state.deepCopy();
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, go(0, 0)));
    assertEquals(before, state);
    assertFalse(engine.legalActions(state, 0).contains(go(0, 0)));

    ObjectNode capture = engine.initial(2, 0, "9");
    cell(capture, 0, 0, 2);
    cell(capture, 0, 1, 1);
    ObjectNode next = engine.apply(capture, 0, go(1, 0));
    assertEquals(1, next.path("board").path(1).path(0).asInt());
    assertEquals(0, next.path("board").path(0).path(0).asInt());
  }

  /** 简单劫禁止立即回提，其他落子后劫点清空。 */
  @Test
  void apply_Ko_ForbidsImmediateRecaptureUntilAnotherMove() {
    ObjectNode state = engine.initial(2, 0, "9");
    cell(state, 0, 1, 1);
    cell(state, 1, 0, 1);
    cell(state, 2, 1, 1);
    cell(state, 1, 1, 2);
    cell(state, 0, 2, 2);
    cell(state, 2, 2, 2);
    cell(state, 1, 3, 2);
    ObjectNode next = engine.apply(state, 0, go(1, 2));
    assertEquals(0, next.path("board").path(1).path(1).asInt());
    assertEquals(1, next.path("go").path("captures").path(0).asInt());
    assertEquals(1, next.path("go").path("koPoint").path("row").asInt());
    assertEquals(1, next.path("go").path("koPoint").path("col").asInt());
    ObjectNode before = next.deepCopy();
    assertThrows(IllegalArgumentException.class, () -> engine.apply(next, 1, go(1, 1)));
    assertEquals(before, next);
    assertFalse(engine.legalActions(next, 1).contains(go(1, 1)));

    ObjectNode elsewhere = engine.apply(next, 1, go(8, 8));
    assertTrue(elsewhere.path("go").path("koPoint").isNull());
    ObjectNode black = engine.apply(elsewhere, 0, go(8, 7));
    ObjectNode recapture = engine.apply(black, 1, go(1, 1));
    assertEquals(0, recapture.path("board").path(1).path(2).asInt());
    assertEquals(1, recapture.path("go").path("captures").path(1).asInt());
    assertEquals(1, recapture.path("go").path("koPoint").path("row").asInt());
    assertEquals(2, recapture.path("go").path("koPoint").path("col").asInt());
  }

  /** 两次虚着进入数子终局：单色包围的空点计入领地，白方加贴目。 */
  @Test
  void apply_TwoPasses_EndsWithTerritoryAndKomi() {
    ObjectNode state = engine.initial(2, 0, "9");
    cell(state, 0, 1, 1);
    cell(state, 1, 0, 1);
    cell(state, 8, 7, 2);
    cell(state, 7, 8, 2);
    ObjectNode passed = engine.apply(state, 0, action("GO_PASS"));
    assertFalse(passed.path("finished").asBoolean());
    assertEquals(1, passed.path("go").path("passes").asInt());
    assertEquals("虚着", passed.path("go").path("notation").asText());
    assertEquals(1, passed.path("turn").asInt());
    assertEquals(0, engine.apply(passed, 1, go(8, 0)).path("go").path("passes").asInt());

    ObjectNode ended = engine.apply(passed, 1, action("GO_PASS"));
    assertTrue(ended.path("finished").asBoolean());
    assertEquals("FINISHED", ended.path("phase").asText());
    assertEquals(1, ended.path("winner").asInt());
    assertEquals("双方连续虚着，数子终局", ended.path("go").path("endReason").asText());
    assertEquals("虚着", ended.path("go").path("notation").asText());
    assertEquals(3, ended.path("go").path("score").path("black").asInt());
    assertEquals(9.5, ended.path("go").path("score").path("white").asDouble());
    assertEquals(6.5, ended.path("go").path("score").path("komi").asDouble());
    assertEquals("白棋胜 6.5 目", ended.path("go").path("score").path("result").asText());
    assertEquals(1, ended.path("go").path("territory").path(0).path(0).asInt());
    assertEquals(2, ended.path("go").path("territory").path(8).path(8).asInt());
    assertEquals(0, ended.path("go").path("territory").path(4).path(4).asInt());
    assertTrue(engine.legalActions(ended, 0).isEmpty());
    assertTrue(engine.candidateActions(ended, 1).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> engine.apply(ended, 1, action("GO_PASS")));
  }

  /** 黑方子数占优时判黑胜并给出目数。 */
  @Test
  void apply_TwoPasses_BlackWinsWhenStonesOutnumberKomi() {
    ObjectNode state = engine.initial(2, 0, "9");
    fillRows(state, 0, 3, 1);
    fillRows(state, 8, 8, 2);
    ObjectNode ended = engine.apply(engine.apply(state, 0, action("GO_PASS")), 1, action("GO_PASS"));
    assertEquals(0, ended.path("winner").asInt());
    assertEquals(36, ended.path("go").path("score").path("black").asInt());
    assertEquals(15.5, ended.path("go").path("score").path("white").asDouble());
    assertEquals("黑棋胜 20.5 目", ended.path("go").path("score").path("result").asText());
  }

  /** 认输直接终局，对手获胜并标注认输。 */
  @Test
  void apply_Resign_AwardsOpponentAndAnnotatesResult() {
    ObjectNode state = engine.initial(2, 0, "9");
    ObjectNode ended = engine.apply(state, 0, action("GO_RESIGN"));
    assertTrue(ended.path("finished").asBoolean());
    assertEquals("FINISHED", ended.path("phase").asText());
    assertEquals(1, ended.path("winner").asInt());
    assertEquals(0, ended.path("turn").asInt());
    assertEquals("认输", ended.path("go").path("endReason").asText());
    assertEquals("认输", ended.path("go").path("notation").asText());
    assertEquals("白棋胜 6.5 目（认输）", ended.path("go").path("score").path("result").asText());
    assertEquals(9, ended.path("go").path("territory").size());
    assertThrows(IllegalArgumentException.class, () -> engine.apply(ended, 1, action("GO_PASS")));
  }

  /** 白名单投影不外泄私有字段，非当前席位与终局不暴露落点。 */
  @Test
  void view_ObserverAndPrivateFields_HidesLegalPointsAndSecrets() {
    ObjectNode state = engine.initial(2, 0, "9");
    state.put("_secret", "private");
    ((ObjectNode) state.path("go")).put("_secret", "nested");
    ObjectNode own = engine.view(state, 0);
    assertFalse(own.toString().contains("_secret"));
    assertEquals(81, own.path("go").path("legalPoints").size());
    assertEquals(0, own.path("go").path("legalPoints").path(0).path("row").asInt());
    assertEquals(0, own.path("go").path("legalPoints").path(0).path("col").asInt());
    assertTrue(engine.view(state, 1).path("go").path("legalPoints").isEmpty());
    assertFalse(own.path("go").has("territory"));
    assertFalse(own.path("go").has("score"));
    cell(own, 0, 0, 2);
    assertEquals(0, state.path("board").path(0).path(0).asInt());

    ObjectNode ended = engine.apply(state, 0, action("GO_RESIGN"));
    assertTrue(engine.view(ended, 0).path("go").path("legalPoints").isEmpty());
    assertTrue(engine.view(ended, 1).path("go").has("territory"));
    assertTrue(engine.view(ended, 1).path("go").has("score"));
    assertThrows(IllegalArgumentException.class, () -> engine.view(state, 2));
  }

  /** 模型视图在公开投影之外附带紧凑棋盘文本。 */
  @Test
  void modelView_AppendsCompactBoardText() {
    ObjectNode state = engine.initial(2, 0, "9");
    cell(state, 0, 0, 1);
    cell(state, 8, 8, 2);
    ObjectNode model = engine.modelView(state, 0);
    assertEquals(79, model.path("go").path("legalPoints").size());
    String[] lines = model.path("boardText").asText().split("\n", -1);
    assertEquals(10, lines.length);
    assertEquals("     ABCDEFGHJ", lines[0]);
    assertEquals(" 1   ●········", lines[1]);
    assertEquals(" 2   ·········", lines[2]);
    assertEquals(" 9   ········○", lines[9]);
  }

  /** 候选按评分截断且始终是合法动作的子集，认输不进入候选。 */
  @Test
  void candidateActions_RankedSubsetOfLegalActions() {
    ObjectNode state = engine.initial(2, 0, "9");
    List<ObjectNode> legal = engine.legalActions(state, 0);
    List<ObjectNode> candidates = engine.candidateActions(state, 0);
    assertEquals(16, candidates.size());
    assertTrue(legal.containsAll(candidates));
    assertTrue(candidates.stream()
        .allMatch(move -> "GO_PLACE".equals(move.path("type").asText())));
    assertEquals(candidates, engine.candidateActions(state, 0));
    assertTrue(engine.candidateActions(state, 1).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> engine.candidateActions(state, 2));
  }

  /** 无合法落点只留虚着；对方已虚着且只剩自己的眼位时虚着排最前。 */
  @Test
  void candidateActions_OnlyEyesOrNoLegalPoint_OffersPass() {
    ObjectNode state = engine.initial(2, 0, "9");
    fillRows(state, 0, 8, 1);
    cell(state, 4, 4, 0);
    List<ObjectNode> blocked = engine.candidateActions(state, 0);
    assertEquals(List.of(action("GO_PASS")), blocked);
    assertTrue(engine.legalActions(state, 0).containsAll(blocked));

    cell(state, 4, 6, 0);
    assertEquals(4, engine.legalActions(state, 0).size());
    assertEquals("GO_PLACE", engine.candidateActions(state, 0).get(0).path("type").asText());
    ((ObjectNode) state.path("go")).put("passes", 1);
    List<ObjectNode> candidates = engine.candidateActions(state, 0);
    assertEquals(3, candidates.size());
    assertEquals(action("GO_PASS"), candidates.get(0));
    assertTrue(engine.legalActions(state, 0).containsAll(candidates));
  }

  /** 本地策略只取合法候选且结果确定，终局或非本方回合抛异常。 */
  @ParameterizedTest
  @ValueSource(ints = {1, 3, 5})
  void chooseLocal_ActiveSeat_ReturnsLegalDeterministicAction(int difficulty) {
    ObjectNode state = engine.initial(2, 0, "9");
    ObjectNode before = state.deepCopy();
    ObjectNode move = engine.chooseLocal(state, 0, "激进", difficulty);
    assertTrue(engine.legalActions(state, 0).contains(move));
    assertEquals(move, engine.chooseLocal(state, 0, "激进", difficulty));
    assertEquals(before, state);
    assertFalse(engine.apply(state, 0, move).path("finished").asBoolean());
  }

  /** 终局、非本方回合与越界席位都不能由本地策略代打。 */
  @Test
  void chooseLocal_FinishedOrForeignSeat_Throws() {
    ObjectNode state = engine.initial(2, 0, "9");
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(state, 1, "稳健", 3));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(state, 2, "稳健", 3));
    ObjectNode ended = engine.apply(state, 0, action("GO_RESIGN"));
    assertThrows(IllegalArgumentException.class, () -> engine.chooseLocal(ended, 0, "稳健", 3));
  }

  /** 每个 JSON 快照可恢复，续着结果与未断线局面完全一致。 */
  @Test
  void apply_JsonRoundTrip_ReproducesSameResult() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    ObjectNode state = engine.initial(2, 7, "13");
    state = engine.apply(state, 0, go(3, 3));
    state = engine.apply(state, 1, go(3, 4));
    state = engine.apply(state, 0, action("GO_PASS"));
    ObjectNode restored = (ObjectNode) mapper.readTree(state.toString());
    assertEquals(state.toString(), restored.toString());
    ObjectNode move = go(6, 6);
    assertEquals(engine.apply(state, 1, move).toString(), engine.apply(restored, 1, move).toString());

    ObjectNode ended = engine.apply(state, 1, action("GO_PASS"));
    assertTrue(ended.path("finished").asBoolean());
    ObjectNode restoredEnd = (ObjectNode) mapper.readTree(ended.toString());
    assertEquals(engine.view(ended, 0).toString(), engine.view(restoredEnd, 0).toString());
    assertEquals(ended.path("go").path("score").path("result").asText(),
        restoredEnd.path("go").path("score").path("result").asText());
  }

  /** 双方自对弈必须在步数上限内终局，且每一步都能从 JSON 存档恢复。 */
  @Test
  void apply_SelfPlay_TerminatesAndRestoresEverySnapshot() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    ObjectNode state = engine.initial(2, 5, "9");
    int steps = 0;
    while (!state.path("finished").asBoolean() && steps < 400) {
      int seat = state.path("turn").asInt();
      List<ObjectNode> legal = engine.legalActions(state, seat);
      assertFalse(legal.isEmpty(), "围棋卡在无合法动作状态");
      ObjectNode move = engine.chooseLocal(state, seat, "稳健", 3);
      assertTrue(legal.contains(move));
      ObjectNode before = state.deepCopy();
      ObjectNode restored = (ObjectNode) mapper.readTree(state.toString());
      ObjectNode next = engine.apply(state, seat, move);
      assertEquals(before, state);
      assertEquals(next.toString(), engine.apply(restored, seat, move).toString());
      state = next;
      steps++;
    }
    assertTrue(state.path("finished").asBoolean(), "自对弈超出步数上限");
    assertTrue(state.path("winner").asInt() >= 0 && state.path("winner").asInt() <= 1);
    assertTrue(engine.legalActions(state, 0).isEmpty());
  }
}
