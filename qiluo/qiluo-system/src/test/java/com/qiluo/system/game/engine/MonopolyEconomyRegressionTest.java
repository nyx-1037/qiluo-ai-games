package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.object;
import static com.qiluo.system.game.engine.MonopolyEconomy.*;
import static com.qiluo.system.game.engine.MonopolyFlow.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class MonopolyEconomyRegressionTest {
  private final MonopolyEngine engine = new MonopolyEngine();

  @Test
  void mortgage_UtilityInterest_PreservesFractionalGameCoin() {
    ObjectNode state = engine.initial(2, 1);
    tile(state, 12).put("owner", 0);
    ObjectNode mortgaged = engine.apply(state, 0, action("MORTGAGE").put("propertyId", 12));
    assertEquals(157500, cash(mortgaged, 0));
    ObjectNode redeemed = engine.apply(mortgaged, 0, action("REDEEM").put("propertyId", 12));
    assertEquals(149250, cash(redeemed, 0));
    assertFalse(tile(redeemed, 12).path("mortgaged").asBoolean());
  }

  @Test
  void trade_MortgagedProperty_ChargesBothTransferAndLaterRedemption() {
    ObjectNode state = engine.initial(2, 1);
    tile(state, 12).put("owner", 0).put("mortgaged", true);
    ObjectNode offer = trade(0, 1);
    offer.withArray("giveProperties").add(12);
    ObjectNode after = traded(state, offer);
    assertEquals(1, tile(after, 12).path("owner").asInt());
    assertEquals(149250, cash(after, 1));
    mortgage(after, 1, 12, true);
    assertEquals(141000, cash(after, 1));
    assertEquals(150000, cash(state, 1));
  }

  @Test
  void trade_ImmediateRedemption_ChargesInterestOnlyOnce() {
    ObjectNode state = engine.initial(2, 1);
    tile(state, 12).put("owner", 0).put("mortgaged", true);
    ObjectNode offer = trade(0, 1);
    offer.withArray("giveProperties").add(12);
    offer.withArray("redeemProperties").add(12);
    ObjectNode after = traded(state, offer);
    assertEquals(141750, cash(after, 1));
    assertFalse(tile(after, 12).path("mortgaged").asBoolean());
  }

  @Test
  void trade_SamePropertyInBothDirections_RejectsWithoutMutation() {
    ObjectNode state = engine.initial(2, 1);
    tile(state, 1).put("owner", 0);
    ObjectNode before = state.deepCopy();
    ObjectNode offer = trade(0, 1);
    offer.withArray("giveProperties").add(1);
    offer.withArray("receiveProperties").add(1);
    assertThrows(IllegalArgumentException.class, () -> traded(state, offer));
    assertEquals(before, state);
  }

  @Test
  void trade_InsufficientReceiverInterest_IsAtomic() {
    ObjectNode state = engine.initial(2, 1);
    tile(state, 12).put("owner", 0).put("mortgaged", true);
    player(state, 1).put("cash", 0L);
    ObjectNode before = state.deepCopy();
    ObjectNode offer = trade(0, 1);
    offer.withArray("giveProperties").add(12);
    assertThrows(IllegalArgumentException.class, () -> traded(state, offer));
    assertEquals(before, state);
  }

  @Test
  void build_EvennessAndHotelConversion_ConservesPhysicalInventory() {
    ObjectNode state = engine.initial(2, 1);
    own(state, 0, 1, 3);
    build(state, 0, 1, 5000);
    assertFalse(canBuild(state, 0, tile(state, 1)));
    build(state, 0, 3, 5000);
    for (int level = 1; level < 4; level++) {
      build(state, 0, 1, 5000);
      build(state, 0, 3, 5000);
    }
    assertEquals(24, board(state).path("bankHouses").asInt());
    build(state, 0, 1, 5000);
    assertEquals(28, board(state).path("bankHouses").asInt());
    assertEquals(11, board(state).path("bankHotels").asInt());
    assertFalse(canSell(state, 0, tile(state, 3)));
    MonopolyEngineTest.assertInventory(state);
  }

  @Test
  void sell_HotelWithoutFourHouses_CannotInventStock() {
    ObjectNode state = engine.initial(2, 1);
    own(state, 0, 1, 3);
    tile(state, 1).put("level", 5);
    tile(state, 3).put("level", 5);
    board(state).put("bankHotels", 10).put("bankHouses", 0);
    own(state, 1, 6, 8, 9, 11, 13, 14, 16, 18);
    for (int id : new int[] {6, 8, 9, 11, 13, 14, 16, 18}) tile(state, id).put("level", 4);
    assertThrows(IllegalArgumentException.class, () -> sell(state, 0, 1, false));
    sell(state, 0, 1, true);
    assertEquals(12, board(state).path("bankHotels").asInt());
    assertEquals(0, board(state).path("bankHouses").asInt());
    MonopolyEngineTest.assertInventory(state);
  }

  @Test
  void rent_MortgagedSibling_DoesNotCancelUnimprovedMonopolyRent() {
    ObjectNode state = engine.initial(2, 1);
    own(state, 0, 1, 3);
    tile(state, 3).put("mortgaged", true);
    assertEquals(400, rent(state, tile(state, 1), 7, 1));
    assertEquals(0, rent(state, tile(state, 3), 7, 1));
    assertThrows(IllegalArgumentException.class, () -> build(state, 0, 1, 5000));
  }

  @Test
  void auction_RefuserCanBidAndDoublesResumeOriginalOwner() {
    ObjectNode state = engine.initial(2, 1);
    state.put("phase", "PURCHASE");
    board(state).put("purchaseTile", 1).put("doubles", 1);
    internal(state).put("extraRoll", true);
    prepend(state, action("END"));
    state = engine.apply(state, 0, action("DECLINE_PURCHASE"));
    assertEquals("AUCTION", state.path("phase").asText());
    assertEquals(0, state.path("turn").asInt());
    state = engine.apply(state, 0, action("AUCTION_BID").put("amount", 100L));
    assertEquals(1, state.path("turn").asInt());
    state = engine.apply(state, 1, action("AUCTION_WITHDRAW"));
    assertEquals(0, tile(state, 1).path("owner").asInt());
    assertEquals(149900, cash(state, 0));
    assertEquals("ROLL", state.path("phase").asText());
    assertEquals(0, state.path("turn").asInt());
    assertEquals(1, board(state).path("doubles").asInt());
  }

  @Test
  void auction_AllWithdraw_LeavesPropertyAtBank() {
    ObjectNode state = engine.initial(2, 1);
    state.put("phase", "PURCHASE");
    board(state).put("purchaseTile", 1);
    prepend(state, action("END"));
    state = engine.apply(state, 0, action("DECLINE_PURCHASE"));
    state = engine.apply(state, 0, action("AUCTION_WITHDRAW"));
    state = engine.apply(state, 1, action("AUCTION_WITHDRAW"));
    assertEquals(-1, tile(state, 1).path("owner").asInt());
    assertFalse(board(state).has("auction"));
  }

  @Test
  void roll_ThirdDoubles_GoesToJailWithoutMovingOrSalary() {
    long seed = seedWithDoubles(true);
    ObjectNode state = engine.initial(2, seed);
    state.put("phase", "ROLL");
    board(state).put("doubles", 2);
    player(state, 0).put("position", 39);
    ObjectNode next = engine.apply(state, 0, action("ESTATE_ROLL"));
    assertEquals(10, player(next, 0).path("position").asInt());
    assertEquals(0, player(next, 0).path("jailTurns").asInt());
    assertEquals(150000, cash(next, 0));
  }

  @Test
  void jail_ThirdFailedRoll_RescuesBeforeMoving() {
    long seed = seedWithDoubles(false);
    ObjectNode state = engine.initial(2, seed);
    state.put("phase", "JAIL");
    player(state, 0).put("position", 10).put("jailTurns", 2).put("cash", 0L);
    own(state, 0, 5);
    state = engine.apply(state, 0, action("ESTATE_ROLL"));
    assertEquals("DEBT", state.path("phase").asText());
    assertEquals(10, player(state, 0).path("position").asInt());
    int distance = board(state).path("dice").path(0).asInt() + board(state).path("dice").path(1).asInt();
    state = engine.apply(state, 0, action("MORTGAGE").put("propertyId", 5));
    assertEquals(10 + distance, player(state, 0).path("position").asInt());
    assertEquals(-1, player(state, 0).path("jailTurns").asInt());
    assertFalse(board(state).has("debt"));
  }

  @Test
  void inheritance_InterestCanBankruptCreditorAndResumeBankAuction() {
    ObjectNode state = engine.initial(3, 1);
    state.put("phase", "DEBT");
    player(state, 0).put("cash", 0L);
    player(state, 1).put("cash", 0L);
    tile(state, 12).put("owner", 0).put("mortgaged", true);
    board(state).set("debt", object().put("debtor", 0).put("creditor", 1)
        .put("amount", 10000L).put("reason", "测试租金"));
    prepend(state, action("END"));
    state = engine.apply(state, 0, action("DECLARE_BANKRUPTCY"));
    assertEquals("TRANSFER", state.path("phase").asText());
    state = engine.apply(state, 1, action("TRANSFER_MORTGAGE_CHOICE")
        .put("propertyId", 12).put("redeem", false));
    assertEquals("DEBT", state.path("phase").asText());
    assertEquals(750, board(state).path("debt").path("amount").asLong());
    state = engine.apply(state, 1, action("DECLARE_BANKRUPTCY"));
    assertEquals("AUCTION", state.path("phase").asText());
    assertEquals(2, state.path("turn").asInt());
    assertFalse(tile(state, 12).path("mortgaged").asBoolean());
    state = engine.apply(state, 2, action("AUCTION_BID").put("amount", 100L));
    assertTrue(state.path("finished").asBoolean());
    assertEquals(2, state.path("winner").asInt());
  }

  @Test
  void cards_BackThree_ResolvesCommunityBeforeContinuing() {
    ObjectNode state = engine.initial(2, 1);
    player(state, 0).put("position", 36);
    firstCard(state, "CHANCE", "CHANCE_7");
    firstCard(state, "COMMUNITY", "COMMUNITY_1");
    prepend(state, action("END"));
    MonopolyCards.draw(state, 0, "CHANCE");
    pump(state);
    assertEquals(33, player(state, 0).path("position").asInt());
    assertEquals(170000, cash(state, 0));
    assertEquals(16, internal(state).path("CHANCE").size());
    assertEquals(16, internal(state).path("COMMUNITY").size());
    assertEquals(2, java.util.stream.StreamSupport.stream(board(state).path("effects").spliterator(), false)
        .filter(e -> "CARD".equals(e.path("kind").asText())).count());
  }

  private static ObjectNode trade(int from, int to) {
    ObjectNode offer = object().put("from", from).put("to", to).put("targetSeat", to)
        .put("giveCash", 0L).put("receiveCash", 0L);
    for (String key : new String[] {"giveProperties", "receiveProperties", "giveCards", "receiveCards", "redeemProperties"}) {
      offer.set(key, array());
    }
    return offer;
  }

  private static void own(ObjectNode state, int seat, int... ids) {
    for (int id : ids) tile(state, id).put("owner", seat);
  }

  private static long seedWithDoubles(boolean doubles) {
    for (long seed = 0; seed < 1000; seed++) {
      SplittableRandom random = new SplittableRandom(seed);
      if ((random.nextInt(1, 7) == random.nextInt(1, 7)) == doubles) return seed;
    }
    throw new AssertionError("缺少骰子测试种子");
  }

  private static void firstCard(ObjectNode state, String kind, String card) {
    ArrayNode deck = (ArrayNode) internal(state).path(kind);
    for (int i = 0; i < deck.size(); i++) {
      if (card.equals(deck.path(i).asText())) {
        deck.remove(i);
        deck.insert(0, card);
        return;
      }
    }
    throw new AssertionError("卡牌不存在");
  }
}
