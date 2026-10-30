package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineTestSupport.action;
import static com.qiluo.system.game.engine.EngineTestSupport.numbers;
import static com.qiluo.system.game.engine.EngineTestSupport.pieces;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 固定路径、碰撞、连续六点及服务端随机事件的纯规则测试。 */
class AeroplaneEngineTest {
  private final GameEngine engine = new AeroplaneEngine();

  @ParameterizedTest
  @ValueSource(ints = {2, 3, 4})
  void initial_AllowedPlayerCounts_CreatesFourAirportPieces(int players) {
    ObjectNode state = engine.initial(players, 5);
    assertEquals(players, state.path("pieces").size());
    assertEquals(numbers(-1, -1, -1, -1), state.path("pieces").path(players - 1));
    assertEquals(List.of(action("ROLL")), engine.legalActions(state, 0));
    assertTrue(engine.legalActions(state, 1).isEmpty());
    assertEquals(state, engine.initial(players, 5));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(1, 0));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(5, 0));
  }

  @ParameterizedTest
  @CsvSource({"-1,6,0", "0,3,7", "4,3,11", "12,6,30", "47,4,51",
      "49,3,52", "54,3,57", "56,3,55", "56,6,52", "51,6,57"})
  void apply_FixedRouteRules_ComputesOneJumpShortcutOrBounce(int from, int dice, int to) {
    ObjectNode state = moving(from, dice);
    ObjectNode before = state.deepCopy();
    ObjectNode next = engine.apply(state, 0, action("MOVE").put("piece", 0));
    assertEquals(to, next.path("pieces").path(0).path(0).asInt());
    assertEquals(before, state);
    assertEquals("ROLL", next.path("phase").asText());
    assertEquals(dice == 6 ? 0 : 1, next.path("turn").asInt());
    assertTrue(next.path("movablePieces").isEmpty());
  }

  @Test
  void apply_FinalLanding_CapturesAllEnemiesButNotTransitOrOwnStack() {
    ObjectNode state = moving(0, 3);
    // 席位 0 落在全局 7；席位 1 的相对 46 同为全局 7，相对 42 为途经 3。
    pieces(state, 0, 0, 7, -1, -1);
    pieces(state, 1, 46, 46, 42, -1);
    ObjectNode next = engine.apply(state, 0, action("MOVE").put("piece", 0));
    assertEquals(numbers(7, 7, -1, -1), next.path("pieces").path(0));
    assertEquals(numbers(-1, -1, 42, -1), next.path("pieces").path(1));
  }

  @Test
  void apply_PrivateLane_DoesNotCaptureEnemyAtSameModuloCoordinate() {
    ObjectNode state = moving(49, 3);
    pieces(state, 1, 39, 52, -1, -1);
    ObjectNode next = engine.apply(state, 0, action("MOVE").put("piece", 0));
    assertEquals(numbers(39, 52, -1, -1), next.path("pieces").path(1));
  }

  @Test
  void apply_NonzeroSeat_UsesSeatOffsetForCapture() {
    ObjectNode state = moving(0, 3).put("turn", 1);
    pieces(state, 0, 20, -1, -1, -1);
    pieces(state, 1, 0, -1, -1, -1);
    ObjectNode next = engine.apply(state, 1, action("MOVE").put("piece", 0));
    assertEquals(-1, next.path("pieces").path(0).path(0).asInt());
    assertEquals(7, next.path("pieces").path(1).path(0).asInt());
  }

  @Test
  void apply_ThirdConsecutiveSix_DiscardsOnlyThirdRoll() {
    ObjectNode state = engine.initial(2, seedFor(6, 6, 6));
    for (int i = 0; i < 2; i++) {
      state = engine.apply(state, 0, action("ROLL"));
      assertEquals(i + 1, state.path("consecutiveSixes").asInt());
      state = engine.apply(state, 0, action("MOVE").put("piece", 0));
    }
    ObjectNode before = state.deepCopy();
    ObjectNode next = engine.apply(state, 0, action("ROLL"));
    assertEquals(6, next.path("dice").asInt());
    assertEquals(3, next.path("rollIndex").asInt());
    assertEquals(before.path("pieces"), next.path("pieces"));
    assertEquals(6, next.path("pieces").path(0).path(0).asInt());
    assertEquals(1, next.path("turn").asInt());
    assertEquals(0, next.path("consecutiveSixes").asInt());
    assertEquals("ROLL", next.path("phase").asText());
  }

  @Test
  void apply_NoMovablePlane_AutomaticallySkipsAndResetsStreak() {
    ObjectNode state = engine.initial(3, seedFor(2)).put("consecutiveSixes", 2).put("turn", 2);
    ObjectNode next = engine.apply(state, 2, action("ROLL"));
    assertEquals(0, next.path("turn").asInt());
    assertEquals(0, next.path("consecutiveSixes").asInt());
    assertEquals("ROLL", next.path("phase").asText());
    assertTrue(next.path("movablePieces").isEmpty());
  }

  @Test
  void apply_FourPlanesArrived_FinishesAndRejectsFurtherMoves() {
    ObjectNode state = moving(56, 1);
    pieces(state, 0, 56, 57, 57, 57);
    assertEquals(1, engine.legalActions(state, 0).size());
    ObjectNode next = engine.apply(state, 0, action("MOVE").put("piece", 0));
    assertTrue(next.path("finished").asBoolean());
    assertEquals(0, next.path("winner").asInt());
    assertTrue(engine.legalActions(next, 0).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> engine.apply(next, 0, action("ROLL")));
  }

  @Test
  void apply_InvalidIntent_RejectsDiceSpoofingAndImmovablePieces() {
    ObjectNode state = engine.initial(2, 1);
    ObjectNode before = state.deepCopy();
    for (ObjectNode intent : List.of(action("ROLL").put("dice", 6), action("MOVE").put("piece", 0),
        action("ROLL").put("seed", 10))) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, intent));
    }
    assertEquals(before, state);
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, null));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(null, 0, action("ROLL")));
    assertThrows(IllegalArgumentException.class, () -> engine.view(state, 4));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 1, action("ROLL")));
    ObjectNode move = moving(0, 2);
    for (ObjectNode invalid : List.of(action("ROLL"), action("MOVE").put("piece", -1),
        action("MOVE").put("piece", 4), action("MOVE").put("piece", 1), action("MOVE"))) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(move, 0, invalid));
    }
    pieces(move, 0, 57, -1, -1, -1);
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(move, 0, action("MOVE").put("piece", 0)));
    state.remove("seed");
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, action("ROLL")));
  }

  @Test
  void view_PrivateRandomAndUnknownFields_AreNeverExposed() {
    ObjectNode state = engine.initial(4, 9).put("futurePrivate", "private");
    ObjectNode view = engine.view(state, 3);
    for (String field : List.of("seed", "rollIndex", "futurePrivate")) {
      assertFalse(view.has(field));
    }
    pieces(view, 0, 0, 0, 0, 0);
    assertEquals(-1, state.path("pieces").path(0).path(0).asInt());
  }

  @Test
  void chooseLocal_PublicPositionOnly_PrefersFinishAndCannotPredictDice() {
    ObjectNode state = moving(56, 1);
    pieces(state, 0, 56, 0, -1, -1);
    assertEquals(action("MOVE").put("piece", 0), engine.chooseLocal(state, 0, "谨慎", 5));
    ObjectNode changedSeed = state.deepCopy().put("seed", 9899).put("rollIndex", 55);
    assertEquals(engine.chooseLocal(state, 0, null, 3),
        engine.chooseLocal(changedSeed, 0, null, 3));
    assertEquals(action("ROLL"), engine.chooseLocal(engine.initial(2, 3), 0, "激进", 1));
  }

  @Test
  void chooseLocal_CaptureOrLaunch_ReturnsLegalActionWithoutMutation() {
    ObjectNode state = moving(0, 3);
    pieces(state, 0, 0, 10, -1, -1);
    pieces(state, 1, 46, 20, 52, -1);
    ObjectNode before = state.deepCopy();
    ObjectNode decision = engine.chooseLocal(state, 0, "CAUTIOUS", 4);
    assertEquals(action("MOVE").put("piece", 0), decision);
    assertEquals(before, state);
    ObjectNode launch = moving(-1, 6);
    assertTrue(engine.legalActions(launch, 0).contains(engine.chooseLocal(launch, 0, "稳健", 2)));
  }

  @Test
  void apply_SameSavedStateAndAction_ReplaysExactDiceAndMovement() {
    ObjectNode state = engine.initial(2, seedFor(6));
    ObjectNode first = engine.apply(state, 0, action("ROLL"));
    ObjectNode replayed = engine.apply(state.deepCopy(), 0, action("ROLL"));
    assertEquals(first, replayed);
    assertEquals(1, first.path("rollIndex").asInt());
    assertEquals(0, state.path("rollIndex").asInt());
    assertEquals(engine.apply(first, 0, action("MOVE").put("piece", 2)),
        engine.apply(replayed, 0, action("MOVE").put("piece", 2)));
  }

  private ObjectNode moving(int progress, int dice) {
    ObjectNode state = engine.initial(2, 7).put("phase", "MOVE").put("dice", dice);
    pieces(state, 0, progress, -1, -1, -1);
    state.set("movablePieces", numbers(0));
    return state;
  }

  /** 搜索固定骰子序列的种子，仍经过真实掷骰代码而非测试专用入口。 */
  private static long seedFor(int... sequence) {
    for (long seed = 0; seed < 100_000; seed++) {
      boolean match = true;
      for (int i = 0; i < sequence.length; i++) {
        match &= new SplittableRandom(seed + i).nextInt(1, 7) == sequence[i];
      }
      if (match) {
        return seed;
      }
    }
    throw new AssertionError("未找到固定骰子序列");
  }
}
