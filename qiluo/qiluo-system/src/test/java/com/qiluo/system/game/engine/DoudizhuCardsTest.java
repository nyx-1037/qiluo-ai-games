package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineTestSupport.cards;
import static com.qiluo.system.game.engine.EngineTestSupport.numbers;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 所有牌型、比较、飞机翅膀边界及合法动作枚举完备性测试。 */
class DoudizhuCardsTest {

  @ParameterizedTest
  @MethodSource("validShapes")
  void classify_AllSupportedShapes_ReturnsExpectedKind(String kind, int[] ranks) {
    DoudizhuCards.Shape shape = DoudizhuCards.classify(cards(ranks));
    assertNotNull(shape);
    assertEquals(kind, shape.kind().name());
    assertEquals(ranks.length, shape.size());
    assertTrue(shape.beats(null));
    assertFalse(shape.beats(shape));
    assertEquals(kind.equals("BOMB") || kind.equals("ROCKET"), shape.bomb());
  }

  static Stream<Arguments> validShapes() {
    return Stream.of(
        Arguments.of("SINGLE", new int[] {17}),
        Arguments.of("PAIR", new int[] {15, 15}),
        Arguments.of("TRIPLE", new int[] {3, 3, 3}),
        Arguments.of("TRIPLE_SINGLE", new int[] {3, 3, 3, 17}),
        Arguments.of("TRIPLE_PAIR", new int[] {15, 15, 15, 3, 3}),
        Arguments.of("STRAIGHT", new int[] {10, 11, 12, 13, 14}),
        Arguments.of("PAIR_STRAIGHT", new int[] {12, 12, 13, 13, 14, 14}),
        Arguments.of("PLANE", new int[] {13, 13, 13, 14, 14, 14}),
        Arguments.of("PLANE_SINGLE", new int[] {3, 3, 3, 4, 4, 4, 7, 8}),
        Arguments.of("PLANE_SINGLE", new int[] {3, 3, 3, 4, 4, 4, 7, 7}),
        Arguments.of("PLANE_SINGLE", new int[] {3, 3, 3, 4, 4, 4, 16, 17}),
        Arguments.of("PLANE_PAIR", new int[] {3, 3, 3, 4, 4, 4, 7, 7, 8, 8}),
        Arguments.of("PLANE", new int[] {3, 3, 3, 4, 4, 4, 5, 5, 5, 6, 6, 6}),
        Arguments.of("FOUR_SINGLE", new int[] {3, 3, 3, 3, 7, 7}),
        Arguments.of("FOUR_SINGLE", new int[] {3, 3, 3, 3, 16, 17}),
        Arguments.of("FOUR_PAIR", new int[] {3, 3, 3, 3, 7, 7, 8, 8}),
        Arguments.of("BOMB", new int[] {15, 15, 15, 15}),
        Arguments.of("ROCKET", new int[] {16, 17}));
  }

  @ParameterizedTest
  @MethodSource("invalidShapes")
  void classify_InvalidSequenceOrWings_ReturnsNull(int[] ranks) {
    assertNull(DoudizhuCards.classify(cards(ranks)));
  }

  static Stream<Arguments> invalidShapes() {
    return Stream.of(
        Arguments.of((Object) new int[] {}),
        Arguments.of((Object) new int[] {3, 4}),
        Arguments.of((Object) new int[] {3, 3, 4, 4}),
        Arguments.of((Object) new int[] {3, 4, 5, 6}),
        Arguments.of((Object) new int[] {11, 12, 13, 14, 15}),
        Arguments.of((Object) new int[] {12, 13, 14, 16, 17}),
        Arguments.of((Object) new int[] {3, 3, 4, 4, 6, 6}),
        Arguments.of((Object) new int[] {14, 14, 15, 15, 13, 13}),
        Arguments.of((Object) new int[] {14, 14, 14, 15, 15, 15}),
        Arguments.of((Object) new int[] {3, 3, 3, 3, 4, 4, 4, 5}),
        Arguments.of((Object) new int[] {3, 3, 3, 4, 4, 4, 7, 7, 7, 7}),
        Arguments.of((Object) new int[] {3, 3, 3, 3, 4, 4, 4, 4}),
        Arguments.of((Object) new int[] {3, 3, 3, 4, 5}));
  }

  @Test
  void beats_DifferentTypesLengthsAndBombs_UsesCorrectHierarchy() {
    DoudizhuCards.Shape single = DoudizhuCards.classify(cards(17));
    DoudizhuCards.Shape pair = DoudizhuCards.classify(cards(3, 3));
    DoudizhuCards.Shape lowBomb = DoudizhuCards.classify(cards(3, 3, 3, 3));
    DoudizhuCards.Shape highBomb = DoudizhuCards.classify(cards(4, 4, 4, 4));
    DoudizhuCards.Shape rocket = DoudizhuCards.classify(cards(16, 17));
    assertFalse(pair.beats(single));
    assertFalse(single.beats(pair));
    assertTrue(lowBomb.beats(single));
    assertTrue(highBomb.beats(lowBomb));
    assertFalse(lowBomb.beats(highBomb));
    assertTrue(rocket.beats(highBomb));
    assertFalse(highBomb.beats(rocket));
    assertFalse(single.beats(lowBomb));
    assertTrue(DoudizhuCards.classify(cards(7, 7)).beats(DoudizhuCards.classify(cards(6, 6))));
    assertTrue(
        DoudizhuCards.classify(cards(4, 5, 6, 7, 8))
            .beats(DoudizhuCards.classify(cards(3, 4, 5, 6, 7))));
    assertFalse(
        DoudizhuCards.classify(cards(4, 5, 6, 7, 8, 9))
            .beats(DoudizhuCards.classify(cards(3, 4, 5, 6, 7))));
    // 比较飞机主体而非翅膀的大牌。
    assertTrue(
        DoudizhuCards.classify(cards(4, 4, 4, 5, 5, 5, 6, 6))
            .beats(DoudizhuCards.classify(cards(3, 3, 3, 4, 4, 4, 16, 17))));
  }

  @Test
  void read_InvalidCardIds_RejectsRatherThanCoercing() {
    assertThrows(IllegalArgumentException.class, () -> DoudizhuCards.read(null));
    assertThrows(IllegalArgumentException.class, () -> DoudizhuCards.read(numbers()));
    assertThrows(IllegalArgumentException.class, () -> DoudizhuCards.read(numbers(0, 0)));
    assertThrows(IllegalArgumentException.class, () -> DoudizhuCards.read(numbers(-1)));
    assertThrows(IllegalArgumentException.class, () -> DoudizhuCards.read(numbers(54)));
    assertThrows(IllegalArgumentException.class, () -> DoudizhuCards.read(numbers().add("0")));
    assertThrows(IllegalArgumentException.class, () -> DoudizhuCards.read(numbers().add(0.5)));
    assertThrows(
        IllegalArgumentException.class, () -> DoudizhuCards.read(numbers().add(Long.MAX_VALUE)));
    assertEquals(3, DoudizhuCards.rank(0));
    assertEquals(15, DoudizhuCards.rank(51));
    assertEquals(16, DoudizhuCards.rank(52));
    assertEquals(17, DoudizhuCards.rank(53));
  }

  @Test
  void moves_RepresentativeHands_MatchesExhaustiveSubsetOracle() {
    for (List<Integer> hand :
        List.of(
            cards(3, 3, 3, 4, 4, 4, 7, 7, 8, 8, 16, 17),
            cards(3, 3, 3, 3, 5, 5, 6, 6, 7, 8, 9, 10),
            cards(3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8))) {
      Set<String> expected = new HashSet<>();
      for (int mask = 1; mask < 1 << hand.size(); mask++) {
        List<Integer> subset = new ArrayList<>();
        for (int i = 0; i < hand.size(); i++) {
          if ((mask & 1 << i) != 0) {
            subset.add(hand.get(i));
          }
        }
        if (DoudizhuCards.classify(subset) != null) {
          expected.add(Arrays.toString(DoudizhuCards.counts(subset)));
        }
      }
      Set<String> actual = new HashSet<>();
      List<ObjectNode> moves = DoudizhuCards.moves(hand, null);
      for (ObjectNode move : moves) {
        List<Integer> selected = DoudizhuCards.read(move.path("cards"));
        assertTrue(hand.containsAll(selected));
        assertTrue(actual.add(Arrays.toString(DoudizhuCards.counts(selected))));
      }
      assertEquals(expected, actual);
    }
  }

  @Test
  void moves_ResponseFiltering_OnlyReturnsBeatingShapes() {
    List<Integer> hand = cards(3, 3, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 16, 17);
    DoudizhuCards.Shape previous = DoudizhuCards.classify(cards(4, 4));
    List<ObjectNode> moves = DoudizhuCards.moves(hand, previous);
    assertFalse(moves.isEmpty());
    for (ObjectNode move : moves) {
      assertTrue(DoudizhuCards.classify(DoudizhuCards.read(move.path("cards"))).beats(previous));
    }
    assertTrue(DoudizhuCards.moves(hand, DoudizhuCards.classify(cards(16, 17))).isEmpty());
  }
}
