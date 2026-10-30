package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineTestSupport.action;
import static com.qiluo.system.game.engine.EngineTestSupport.cardArray;
import static com.qiluo.system.game.engine.EngineTestSupport.ids;
import static com.qiluo.system.game.engine.EngineTestSupport.numbers;
import static com.qiluo.system.game.engine.EngineTestSupport.play;
import static com.qiluo.system.game.engine.EngineTestSupport.playing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 叫分、轮次、春天、倍数及席位信息隔离测试。 */
class DoudizhuEngineTest {
  private final GameEngine engine = new DoudizhuEngine();

  @Test
  void initial_FixedSeed_DealsAll54UniqueCardsDeterministically() {
    ObjectNode state = engine.initial(3, 123);
    assertEquals(state, engine.initial(3, 123));
    assertNotEquals(state.path("hands"), engine.initial(3, 124).path("hands"));
    Set<Integer> all = new HashSet<>();
    state.path("hands").forEach(hand -> {
      assertEquals(17, hand.size());
      hand.forEach(card -> assertTrue(all.add(card.asInt())));
    });
    state.path("bottom").forEach(card -> assertTrue(all.add(card.asInt())));
    assertEquals(54, all.size());
    assertEquals(numbers(17, 17, 17), state.path("handCounts"));
    assertEquals(4, engine.legalActions(state, 0).size());
    assertTrue(engine.legalActions(state, 1).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> engine.initial(2, 0));
  }

  @Test
  void apply_AllPass_RedealsAndRotatesFirstBidderWithoutMutation() {
    ObjectNode state = engine.initial(3, 10);
    state = engine.apply(state, 0, action("BID").put("score", 0));
    state = engine.apply(state, 1, action("BID").put("score", 0));
    ObjectNode before = state.deepCopy();
    ObjectNode next = engine.apply(state, 2, action("BID").put("score", 0));
    assertEquals(before, state);
    assertEquals("BID", next.path("phase").asText());
    assertEquals(1, next.path("dealIndex").asInt());
    assertEquals(1, next.path("turn").asInt());
    assertEquals(0, next.path("bidsMade").asInt());
    assertNotEquals(before.path("hands"), next.path("hands"));
    assertEquals(next, engine.apply(state, 2, action("BID").put("score", 0)));
  }

  @Test
  void apply_HighestBidAfterThreeBids_GrantsBottomAndFirstLead() {
    ObjectNode state = engine.initial(3, 10);
    state = engine.apply(state, 0, action("BID").put("score", 1));
    state = engine.apply(state, 1, action("BID").put("score", 2));
    ObjectNode current = state;
    assertEquals(List.of(action("BID").put("score", 0), action("BID").put("score", 3)),
        engine.legalActions(current, 2));
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(current, 2, action("BID").put("score", 2)));
    ObjectNode next = engine.apply(current, 2, action("BID").put("score", 0));
    assertEquals("PLAY", next.path("phase").asText());
    assertEquals(1, next.path("landlord").asInt());
    assertEquals(1, next.path("turn").asInt());
    assertEquals(2, next.path("multiplier").asInt());
    assertEquals(20, next.path("hands").path(1).size());
    assertTrue(ids(next.path("hands").path(1)).containsAll(ids(next.path("bottom"))));
    assertEquals(next.path("bottom"), engine.view(next, 2).path("bottom"));
  }

  @Test
  void apply_ThreePoints_ImmediatelyEndsBidding() {
    ObjectNode state = engine.initial(3, 7);
    ObjectNode next = engine.apply(state, 0, action("BID").put("score", 3));
    assertEquals(1, next.path("bidsMade").asInt());
    assertEquals("PLAY", next.path("phase").asText());
    assertEquals(0, next.path("landlord").asInt());
    assertEquals(3, next.path("multiplier").asInt());
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(next, 0, action("BID").put("score", 3)));
  }

  @Test
  void apply_TwoPasses_ClearsTrickAndReturnsLeadToLastPlayer() {
    ObjectNode state = playing(new int[] {3, 8}, new int[] {4, 9}, new int[] {5, 10});
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, action("PASS")));
    ObjectNode first = engine.apply(state, 0, play(3));
    ObjectNode second = engine.apply(first, 1, play(4));
    ObjectNode third = engine.apply(second, 2, action("PASS"));
    assertEquals(1, third.path("passes").asInt());
    ObjectNode next = engine.apply(third, 0, action("PASS"));
    assertEquals(1, next.path("turn").asInt());
    assertEquals(0, next.path("passes").asInt());
    assertTrue(next.path("lastCards").isEmpty());
    assertEquals(-1, next.path("lastSeat").asInt());
    assertEquals(cardArray(3), first.path("lastCards"));
    assertFalse(engine.legalActions(next, 1).contains(action("PASS")));
  }

  @Test
  void apply_BombRocketAndSpring_MultipliesExactlyOncePerEvent() {
    ObjectNode state = playing(new int[] {3, 3, 3, 3, 16, 17}, new int[] {4}, new int[] {5});
    ObjectNode bomb = engine.apply(state, 0, play(3, 3, 3, 3));
    assertEquals(6, bomb.path("multiplier").asInt());
    ObjectNode pass1 = engine.apply(bomb, 1, action("PASS"));
    ObjectNode pass2 = engine.apply(pass1, 2, action("PASS"));
    ObjectNode finish = engine.apply(pass2, 0, play(16, 17));
    assertEquals(24, finish.path("multiplier").asInt());
    assertEquals(0, finish.path("winner").asInt());
    assertTrue(finish.path("finished").asBoolean());
    assertEquals(0, finish.path("handCounts").path(0).asInt());
    assertTrue(engine.legalActions(finish, 0).isEmpty());
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 2})
  void apply_FarmerWins_ReverseSpringDependsOnLandlordPlayCount(int landlordPlays) {
    ObjectNode state = playing(new int[] {3, 8}, new int[] {4}, new int[] {5, 10});
    state = engine.apply(state, 0, play(3));
    state.set("playCounts", numbers(landlordPlays, 0, 0));
    ObjectNode next = engine.apply(state, 1, play(4));
    assertEquals(1, next.path("winner").asInt());
    assertTrue(next.path("finished").asBoolean());
    assertEquals(landlordPlays == 1 ? 6 : 3, next.path("multiplier").asInt());
  }

  @Test
  void apply_LandlordWinsAfterFarmerPlayed_DoesNotAwardSpring() {
    ObjectNode state = playing(new int[] {8}, new int[] {9}, new int[] {10});
    state.set("playCounts", numbers(2, 1, 0));
    ObjectNode next = engine.apply(state, 0, play(8));
    assertEquals(3, next.path("multiplier").asInt());
  }

  @Test
  void apply_FourWithPair_IsNotBombAndAcceptsEquivalentSuits() {
    ObjectNode state = playing(new int[] {3, 3, 3, 3, 4, 4, 9}, new int[] {10}, new int[] {11});
    ObjectNode next = engine.apply(state, 0, play(3, 3, 3, 3, 4, 4));
    assertEquals(3, next.path("multiplier").asInt());
    ObjectNode alternative = playing(new int[] {3, 3, 3, 9}, new int[] {10}, new int[] {11});
    ObjectNode move = action("PLAY");
    move.set("cards", numbers(1, 2));
    assertEquals(2, engine.apply(alternative, 0, move).path("handCounts").path(0).asInt());
    assertEquals(numbers(1, 2), move.path("cards"));
  }

  @Test
  void apply_InvalidActions_RejectsAndPreservesInput() {
    ObjectNode state = playing(new int[] {3, 4, 8}, new int[] {5, 9}, new int[] {6, 10});
    ObjectNode duplicate = action("PLAY");
    duplicate.set("cards", numbers(0, 0));
    List<ObjectNode> invalid = List.of(play(3, 4), play(17), duplicate, action("PLAY"),
        action("PLACE"), action("PLAY").put("cards", "0"), play(3).put("multiplier", 99));
    ObjectNode before = state.deepCopy();
    for (ObjectNode move : invalid) {
      assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, move));
      assertEquals(before, state);
    }
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 0, null));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(null, 0, play(3)));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(state, 1, play(5)));
    ObjectNode response = state.deepCopy();
    response.set("lastCards", cardArray(17));
    response.put("lastSeat", 2);
    assertEquals(List.of(action("PASS")), engine.legalActions(response, 0));
    assertThrows(IllegalArgumentException.class, () -> engine.apply(response, 0, play(8)));
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(engine.initial(3, 1), 0, action("BID").put("score", 4)));
  }

  @Test
  void view_HiddenHandsBottomAndFutureFields_UsesWhitelistAndIndependentCopies() {
    ObjectNode state = engine.initial(3, 88).put("privateAnalysis", "private");
    ObjectNode visible = engine.view(state, 1);
    assertEquals(state.path("hands").path(1), visible.path("hands").path(1));
    assertTrue(visible.path("hands").path(0).isEmpty());
    assertTrue(visible.path("hands").path(2).isEmpty());
    assertTrue(visible.path("bottom").isEmpty());
    for (String name : List.of("seed", "dealIndex", "bidsMade", "highestSeat", "playCounts",
        "privateAnalysis")) {
      assertFalse(visible.has(name));
    }
    ((ArrayNode) visible.path("hands").path(1)).removeAll();
    assertEquals(17, state.path("hands").path(1).size());
    assertThrows(IllegalArgumentException.class, () -> engine.view(state, 3));
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 3, 5})
  void chooseLocal_OtherPrivateCardsAndRandomChanged_MakesIdenticalDecision(int difficulty) {
    for (ObjectNode state : List.of(engine.initial(3, 2), playing(new int[] {3, 3, 4, 5, 16},
        new int[] {6, 8}, new int[] {7, 9}))) {
      ObjectNode changed = state.deepCopy().put("seed", 787).put("dealIndex", 99);
      ((ArrayNode) changed.path("hands")).set(1, cardArray(12, 13));
      ((ArrayNode) changed.path("hands")).set(2, cardArray(14, 15));
      if (state.path("landlord").asInt() < 0) {
        changed.set("bottom", cardArray(15, 16, 17));
      }
      ObjectNode before = state.deepCopy();
      ObjectNode decision = engine.chooseLocal(state, 0, "激进", difficulty);
      assertEquals(decision, engine.chooseLocal(changed, 0, "激进", difficulty));
      assertEquals(decision, engine.chooseLocal(engine.view(state, 0), 0, "激进", difficulty));
      assertTrue(engine.legalActions(state, 0).contains(decision));
      assertEquals(before, state);
    }
  }

  @Test
  void chooseLocal_PartnerLeading_PassesUnlessCanWinImmediately() {
    ObjectNode state = playing(new int[] {3, 8}, new int[] {4, 9}, new int[] {5, 10});
    state.put("turn", 2).put("lastSeat", 1);
    state.set("lastCards", cardArray(4));
    assertEquals(action("PASS"), engine.chooseLocal(state, 2, null, 3));
    ((ArrayNode) state.path("hands")).set(2, cardArray(5));
    ((ArrayNode) state.path("handCounts")).set(2, numbers().numberNode(1));
    assertEquals(play(5), engine.chooseLocal(state, 2, "稳健", 5));
  }
}
