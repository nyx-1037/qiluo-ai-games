package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineTestSupport.ids;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 固定种子完整对局验证：可达终局、状态守恒、序列化恢复和响应契约。 */
class GameEngineInvariantTest {
  private static final Set<String> PUBLIC_FIELDS =
      Set.of(
          "type", "turn", "phase", "winner", "finished", "board", "lastMove", "winningLine",
          "hands", "handCounts", "bottom", "landlord", "highestBid", "lastCards", "lastSeat",
          "passes", "multiplier", "pieces", "dice", "consecutiveSixes", "movablePieces");

  @Test
  void get_RegisteredTypes_ReturnsStatelessSingletonsAndRejectsUnknown() {
    for (String type : List.of("GOMOKU", "DOUDIZHU", "AEROPLANE")) {
      assertSame(GameEngines.get(type), GameEngines.get(type));
      assertEquals(type, GameEngines.get(type).type());
    }
    assertThrows(IllegalArgumentException.class, () -> GameEngines.get(null));
    assertThrows(IllegalArgumentException.class, () -> GameEngines.get("gomoku"));
    assertThrows(IllegalArgumentException.class, () -> GameEngines.get("UNKNOWN"));
  }

  @ParameterizedTest
  @CsvSource({
    "GOMOKU,2,225,4", "DOUDIZHU,3,500,24", "AEROPLANE,2,4000,8",
    "AEROPLANE,3,5000,8", "AEROPLANE,4,6000,8"
  })
  @Timeout(90)
  void apply_SeededCompleteGames_TerminatesWithValidSnapshots(
      String type, int players, int limit, int games) throws Exception {
    GameEngine engine = GameEngines.get(type);
    ObjectMapper mapper = new ObjectMapper();
    for (int seed = 0; seed < games; seed++) {
      ObjectNode state = engine.initial(players, seed);
      SplittableRandom openings = new SplittableRandom(seed);
      Set<Integer> played = new HashSet<>();
      int steps = 0;
      while (!state.path("finished").asBoolean() && steps < limit) {
        int seat = state.path("turn").asInt();
        List<ObjectNode> legal = engine.legalActions(state, seat);
        assertFalse(legal.isEmpty(), type + " 卡在无合法动作状态");
        ObjectNode move =
            "GOMOKU".equals(type) && steps < 4
                ? legal.get(openings.nextInt(legal.size()))
                : engine.chooseLocal(state, seat, seed % 2 == 0 ? "稳健" : "激进", seed % 2 + 1);
        assertTrue(legal.contains(move));
        ObjectNode before = state.deepCopy();
        ObjectNode actionBefore = move.deepCopy();
        ObjectNode next = engine.apply(state, seat, move);
        assertEquals(before, state);
        assertEquals(actionBefore, move);
        // JSON 恢复会把小数值 LongNode 读为 IntNode；应比较实际持久化 JSON，而非节点子类。
        ObjectNode restored = (ObjectNode) mapper.readTree(state.toString());
        assertEquals(next.toString(), engine.apply(restored, seat, move).toString());
        for (int viewer = 0; viewer < players; viewer++) {
          ObjectNode visible = engine.view(next, viewer);
          visible.fieldNames().forEachRemaining(name -> assertTrue(PUBLIC_FIELDS.contains(name)));
          if ("DOUDIZHU".equals(type)) {
            for (int other = 0; other < players; other++) {
              if (other != viewer) {
                assertTrue(visible.path("hands").path(other).isEmpty());
              }
            }
          }
        }
        if ("PLAY".equals(move.path("type").asText())) {
          move.path("cards").forEach(card -> assertTrue(played.add(card.asInt())));
        }
        verifyConservation(next, played);
        state = next;
        steps++;
      }
      assertTrue(state.path("finished").asBoolean(), type + " 种子 " + seed + " 超出步骤上限");
      assertTrue(state.path("winner").asInt() >= -1 && state.path("winner").asInt() < players);
      assertTrue(engine.legalActions(state, state.path("turn").asInt()).isEmpty());
      ObjectNode finished = state;
      assertThrows(
          IllegalArgumentException.class, () -> engine.chooseLocal(finished, 0, "稳健", 2));
    }
  }

  private static void verifyConservation(ObjectNode state, Set<Integer> played) {
    if ("DOUDIZHU".equals(state.path("type").asText())) {
      Set<Integer> cards = new HashSet<>(played);
      for (int seat = 0; seat < 3; seat++) {
        JsonNode hand = state.path("hands").path(seat);
        assertEquals(hand.size(), state.path("handCounts").path(seat).asInt());
        for (int card : ids(hand)) {
          assertTrue(cards.add(card), "手牌与已出牌必须互不重叠");
        }
      }
      if ("BID".equals(state.path("phase").asText())) {
        state.path("bottom").forEach(card -> assertTrue(cards.add(card.asInt())));
      }
      assertEquals(54, cards.size());
    } else if ("AEROPLANE".equals(state.path("type").asText())) {
      for (JsonNode pieces : state.path("pieces")) {
        assertEquals(4, pieces.size());
        pieces.forEach(piece -> assertTrue(piece.asInt() >= -1 && piece.asInt() <= 57));
      }
    } else {
      assertEquals(15, state.path("board").size());
      state.path("board").forEach(
          row -> row.forEach(cell -> assertTrue(cell.asInt() >= 0 && cell.asInt() <= 2)));
    }
  }
}
