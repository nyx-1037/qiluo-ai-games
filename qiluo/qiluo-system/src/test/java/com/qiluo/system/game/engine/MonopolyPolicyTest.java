package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.object;
import static com.qiluo.system.game.engine.MonopolyEconomy.board;
import static com.qiluo.system.game.engine.MonopolyEconomy.cash;
import static com.qiluo.system.game.engine.MonopolyEconomy.internal;
import static com.qiluo.system.game.engine.MonopolyEconomy.player;
import static com.qiluo.system.game.engine.MonopolyEconomy.tile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 候选严格合法性、有限采样、公开数据策略及经济推进回归；不连接任何外部服务。 */
class MonopolyPolicyTest {
  private final MonopolyEngine engine = new MonopolyEngine();

  @Test
  void candidates_InactiveOrFinishedSeat_ReturnsNoActions() {
    ObjectNode state = state("MANAGEMENT");
    assertTrue(MonopolyPolicy.candidates(state, 1).isEmpty());
    state.put("finished", true);
    assertTrue(MonopolyPolicy.candidates(state, 0).isEmpty());
    assertThrows(IllegalArgumentException.class,
        () -> MonopolyPolicy.choose(engine.view(state, 0), 0, null, 3));
    state.put("finished", false).put("phase", "RESOLVING");
    assertTrue(MonopolyPolicy.candidates(state, 0).isEmpty());
    assertThrows(IllegalArgumentException.class,
        () -> MonopolyPolicy.choose(engine.view(state, 0), 0, null, 3));
  }

  @Test
  void candidates_ManagementAssets_PreservesAllTypesAndDoesNotMutate() {
    ObjectNode state = state("MANAGEMENT");
    own(state, 0, 1, 3);
    own(state, 1, 6, 8, 9);
    tile(state, 6).put("mortgaged", true);
    own(state, 0, 11);
    tile(state, 11).put("mortgaged", true);
    own(state, 0, 5);
    buildings(state, 1, 1);
    buildings(state, 3, 1);
    holdCard(state, 0, "CHANCE_JAIL");
    holdCard(state, 1, "COMMUNITY_JAIL");
    assertTrue(types(state).containsAll(Set.of("FINISH_MANAGEMENT", "SELL_BUILDING", "SELL_GROUP",
        "MORTGAGE", "REDEEM", "PROPOSE_TRADE")));
    assertAllApplicable(state);
    List<ObjectNode> offers = ofType(state, "PROPOSE_TRADE");
    assertTrue(offers.stream().anyMatch(a -> !a.path("giveCards").isEmpty()));
    assertTrue(offers.stream().anyMatch(a -> !a.path("receiveCards").isEmpty()));
    assertTrue(offers.stream().anyMatch(a -> !a.path("giveProperties").isEmpty()
        && !a.path("receiveProperties").isEmpty()));
  }

  @Test
  void candidates_LargeManagementPortfolio_BoundsWithoutRemovingActionKinds() {
    ObjectNode state = state("MANAGEMENT");
    for (JsonNode node : board(state).path("tiles")) {
      ObjectNode property = (ObjectNode) node;
      if (property.path("price").asLong() > 0) {
        property.put("owner", 0);
      }
    }
    own(state, 1, 6, 11, 16, 21, 26);
    buildings(state, 1, 1);
    buildings(state, 3, 1);
    tile(state, 8).put("mortgaged", true);
    holdCard(state, 0, "CHANCE_JAIL");
    List<ObjectNode> actions = MonopolyPolicy.candidates(state, 0);
    assertEquals(64, actions.size());
    assertEquals(actions.size(), new HashSet<>(actions).size());
    assertTrue(types(state).containsAll(Set.of("FINISH_MANAGEMENT", "SELL_BUILDING", "SELL_GROUP",
        "MORTGAGE", "REDEEM", "PROPOSE_TRADE")));
    assertAllApplicable(state);
  }

  @Test
  void candidates_PolicyBudgetsExhausted_DoesNotPresentFalseForcedExit() {
    ObjectNode state = state("MANAGEMENT");
    own(state, 0, 1);
    own(state, 1, 3);
    internal(state).put("managementBudget", 1000).put("tradeBudget", 1000);
    assertTrue(types(state).containsAll(Set.of("FINISH_MANAGEMENT", "MORTGAGE", "PROPOSE_TRADE")));
    assertAllApplicable(state);
  }

  @Test
  void candidates_BuildRequests_UsesReservedCashAndPredictedEvenLevels() {
    ObjectNode state = state("BUILD_REQUESTS");
    own(state, 0, 1, 3);
    player(state, 0).put("cash", 10000L);
    assertEquals(Set.of(1, 3), propertyIds(ofType(state, "REQUEST_BUILD")));
    state = engine.apply(state, 0, action("REQUEST_BUILD").put("propertyId", 1));
    assertEquals(Set.of(3), propertyIds(ofType(state, "REQUEST_BUILD")));
    assertAllApplicable(state);
    state = engine.apply(state, 0, action("REQUEST_BUILD").put("propertyId", 3));
    assertEquals(Set.of("FINISH_BUILD_REQUESTS"), types(state));
  }

  @Test
  void choose_BuildWindow_BuildsOneLevelAndKeepsReserve() {
    ObjectNode state = state("BUILD_REQUESTS");
    own(state, 0, 1, 3);
    ObjectNode first = choose(state);
    assertEquals("REQUEST_BUILD", first.path("type").asText());
    state = engine.apply(state, 0, first);
    assertEquals("FINISH_BUILD_REQUESTS", choose(state).path("type").asText());
    assertTrue(types(state).contains("REQUEST_BUILD"), "策略停止不应隐藏其他人工合法建造");
    board(state).putArray("effects");
    player(state, 0).put("cash", 26000L);
    assertEquals("FINISH_BUILD_REQUESTS", choose(state).path("type").asText());
  }

  @Test
  void candidates_RollAndJail_ContainsBothFixedCardsAndAffordableFee() {
    ObjectNode state = state("ROLL");
    assertEquals(Set.of("ESTATE_ROLL"), types(state));
    assertAllApplicable(state);
    state.put("phase", "JAIL");
    player(state, 0).put("jailTurns", 0);
    holdCard(state, 0, "CHANCE_JAIL");
    holdCard(state, 0, "COMMUNITY_JAIL");
    assertEquals(2, ofType(state, "USE_JAIL_CARD").size());
    assertEquals("USE_JAIL_CARD", choose(state).path("type").asText());
    assertAllApplicable(state);
    player(state, 0).putArray("jailCards");
    assertEquals("PAY_JAIL", choose(state).path("type").asText());
    player(state, 0).put("cash", 4999L);
    assertEquals(Set.of("ESTATE_ROLL"), types(state));
    assertEquals("ESTATE_ROLL", choose(state).path("type").asText());
  }

  @Test
  void choose_Purchase_AccumulatesPropertyWithoutSpendingLastCash() {
    ObjectNode state = state("PURCHASE");
    board(state).put("purchaseTile", 39);
    assertEquals("BUY_PROPERTY", choose(state).path("type").asText());
    assertAllApplicable(state);
    player(state, 0).put("cash", 40000L);
    assertEquals("DECLINE_PURCHASE", choose(state).path("type").asText());
    assertTrue(types(state).contains("BUY_PROPERTY"));
    player(state, 0).put("cash", 39999L);
    assertEquals(Set.of("DECLINE_PURCHASE"), types(state));
  }

  @ParameterizedTest
  @ValueSource(longs = {0, 100, 101, 199, 200, 12345})
  void candidates_AuctionAmount_RoundsUpAndAddsAtLeastOneCoin(long highest) {
    ObjectNode state = auction("PROPERTY", 39, highest);
    for (ObjectNode bid : ofType(state, "AUCTION_BID")) {
      long amount = bid.path("amount").asLong();
      assertTrue(amount >= highest + 100);
      assertEquals(0, amount % 100);
      assertTrue(amount <= cash(state, 0));
    }
    assertEquals((highest + 199) / 100 * 100,
        ofType(state, "AUCTION_BID").get(0).path("amount").asLong());
    assertAllApplicable(state);
  }

  @ParameterizedTest
  @ValueSource(longs = {999999999999L, 1000000000000L, Long.MAX_VALUE})
  void candidates_AuctionNearAmountLimit_DoesNotOverflow(long highest) {
    ObjectNode state = auction("PROPERTY", 39, highest);
    player(state, 0).put("cash", Long.MAX_VALUE);
    assertTrue(ofType(state, "AUCTION_BID").isEmpty());
    assertTrue(types(state).contains("AUCTION_WITHDRAW"));
  }

  @Test
  void candidates_LastRepresentableAuctionBid_AllowsExactMaximum() {
    ObjectNode state = auction("PROPERTY", 39, MonopolyEconomy.MAX_AMOUNT - 100);
    player(state, 0).put("cash", MonopolyEconomy.MAX_AMOUNT);
    assertEquals(MonopolyEconomy.MAX_AMOUNT,
        ofType(state, "AUCTION_BID").get(0).path("amount").asLong());
    player(state, 0).put("cash", MonopolyEconomy.MAX_AMOUNT - 1);
    assertTrue(ofType(state, "AUCTION_BID").isEmpty());
  }

  @Test
  void candidates_NoAssets_KeepsCashAidInsteadOfFalseForcedExitOrBankruptcy() {
    ObjectNode management = state("MANAGEMENT");
    assertTrue(types(management).containsAll(Set.of("FINISH_MANAGEMENT", "PROPOSE_TRADE")));
    assertEquals("FINISH_MANAGEMENT", choose(management).path("type").asText());
    assertAllApplicable(management);
    ObjectNode insolvent = debt(20000);
    assertTrue(types(insolvent).containsAll(Set.of("DECLARE_BANKRUPTCY", "PROPOSE_TRADE")));
    assertEquals("DECLARE_BANKRUPTCY", choose(insolvent).path("type").asText());
    assertAllApplicable(insolvent);
  }

  @Test
  void choose_Auction_CompetesWithinValueAndCash() {
    ObjectNode state = auction("PROPERTY", 39, 0);
    assertEquals("AUCTION_BID", choose(state).path("type").asText());
    ((ObjectNode) board(state).path("auction")).put("highestBid", 60000L);
    assertEquals("AUCTION_WITHDRAW", choose(state).path("type").asText());
    player(state, 0).put("cash", 99L);
    assertEquals(Set.of("AUCTION_WITHDRAW"), types(state));
    assertAllApplicable(state);
  }

  @Test
  void candidates_BuildingAuction_ProtectsTargetGroupButAllowsOtherLiquidation() {
    ObjectNode state = auction("HOUSE", 1, 0);
    own(state, 0, 1, 3, 5, 11, 13, 14);
    buildings(state, 11, 1);
    buildings(state, 13, 1);
    buildings(state, 14, 1);
    internal(state).putArray("auctionTargets").add(object().put("seat", 0)
        .put("propertyId", 1).put("level", 1));
    internal(state).withArray("requests").add(object().put("seat", 0)
        .put("propertyId", 1).put("level", 1));
    assertFalse(propertyIds(ofType(state, "MORTGAGE")).contains(1));
    assertTrue(propertyIds(ofType(state, "MORTGAGE")).contains(5));
    assertTrue(types(state).containsAll(Set.of("SELL_BUILDING", "SELL_GROUP", "AUCTION_BID")));
    assertEquals("AUCTION_BID", choose(state).path("type").asText());
    assertAllApplicable(state);
  }

  @Test
  void candidates_HotelAuction_UsesOwnEligibleBuildingValue() {
    ObjectNode state = auction("HOTEL", 1, 0);
    own(state, 0, 1, 3);
    buildings(state, 1, 4);
    buildings(state, 3, 4);
    internal(state).putArray("auctionTargets").add(object().put("seat", 0)
        .put("propertyId", 1).put("level", 5));
    internal(state).withArray("requests").add(object().put("seat", 0)
        .put("propertyId", 1).put("level", 5));
    assertEquals("AUCTION_BID", choose(state).path("type").asText());
    assertAllApplicable(state);
  }

  @Test
  void candidates_Transfer_AlwaysAllowsKeepingMortgageEvenWithoutInterestCash() {
    ObjectNode state = state("TRANSFER");
    own(state, 0, 39);
    tile(state, 39).put("mortgaged", true);
    internal(state).put("transferProperty", 39);
    assertEquals(2, MonopolyPolicy.candidates(state, 0).size());
    assertTrue(choose(state).path("redeem").asBoolean());
    assertAllApplicable(state);
    player(state, 0).put("cash", 0L);
    List<ObjectNode> options = MonopolyPolicy.candidates(state, 0);
    assertEquals(1, options.size());
    assertEquals(39, options.get(0).path("propertyId").asInt());
    assertFalse(options.get(0).path("redeem").asBoolean());
    ObjectNode next = engine.apply(state, 0, options.get(0));
    assertEquals("DEBT", next.path("phase").asText());
    assertEquals(2000L, board(next).path("debt").path("amount").asLong());
  }

  @Test
  void choose_Management_DoesNotMortgageRedeemLoop() {
    ObjectNode state = state("MANAGEMENT");
    own(state, 0, 1, 3);
    assertEquals("FINISH_MANAGEMENT", choose(state).path("type").asText());
    tile(state, 1).put("mortgaged", true);
    assertEquals("REDEEM", choose(state).path("type").asText());
    MonopolyFlow.effect(state, "MORTGAGE", "刚抵押", 0).put("propertyId", 1);
    assertEquals("FINISH_MANAGEMENT", choose(state).path("type").asText());
    board(state).putArray("effects");
    state = engine.apply(state, 0, choose(state));
    assertEquals("FINISH_MANAGEMENT", choose(state).path("type").asText());
  }

  @Test
  void choose_TradeOpportunity_PursuesSetAndStopsImmediateResubmission() {
    ObjectNode state = state("MANAGEMENT");
    own(state, 0, 1);
    own(state, 1, 3);
    ObjectNode offer = choose(state);
    assertEquals("PROPOSE_TRADE", offer.path("type").asText());
    assertTrue(offer.path("giveProperties").size() + offer.path("receiveProperties").size() > 0);
    ObjectNode response = engine.apply(state, 0, offer);
    assertEquals("ACCEPT_TRADE", choose(response).path("type").asText());
    ObjectNode resumed = engine.apply(response, 1, action("ACCEPT_TRADE"));
    assertEquals("FINISH_MANAGEMENT", choose(resumed).path("type").asText());
    assertAllApplicable(response);
  }

  @Test
  void choose_UnfairTrade_RejectsOrCountersWithoutGivingAwaySet() {
    ObjectNode state = state("MANAGEMENT");
    own(state, 1, 1, 3);
    ObjectNode quote = tradeIntent(1).put("giveCash", 100L);
    quote.withArray("receiveProperties").add(3);
    state = engine.apply(state, 0, quote);
    assertTrue(types(state).containsAll(Set.of("ACCEPT_TRADE", "REJECT_TRADE", "COUNTER_TRADE")));
    assertNotEquals("ACCEPT_TRADE", choose(state).path("type").asText());
    assertAllApplicable(state);
    MonopolyFlow.effect(state, "COUNTER_TRADE", "已经还价", 0);
    assertEquals("REJECT_TRADE", choose(state).path("type").asText());
  }

  @Test
  void choose_UnderpricedSetCompletion_CountersOnceThenAcceptsFairPrice() {
    ObjectNode state = state("MANAGEMENT");
    own(state, 0, 1);
    own(state, 1, 3);
    ObjectNode quote = tradeIntent(1).put("giveCash", 100L);
    quote.withArray("receiveProperties").add(3);
    ObjectNode offered = engine.apply(state, 0, quote);
    ObjectNode counter = choose(offered);
    assertEquals("COUNTER_TRADE", counter.path("type").asText());
    ObjectNode replied = engine.apply(offered, 1, counter);
    assertEquals("ACCEPT_TRADE", choose(replied).path("type").asText());
    assertAllApplicable(replied);
  }

  @Test
  void choose_CashForJailCard_CanProposeAndAcceptWhenUseful() {
    ObjectNode state = state("MANAGEMENT");
    player(state, 0).put("jailTurns", 0);
    holdCard(state, 1, "CHANCE_JAIL");
    ObjectNode proposed = choose(state);
    assertEquals("PROPOSE_TRADE", proposed.path("type").asText());
    assertEquals("CHANCE_JAIL", proposed.path("receiveCards").path(0).asText());
    ObjectNode reply = engine.apply(state, 0, proposed);
    assertEquals("ACCEPT_TRADE", choose(reply).path("type").asText());
    assertAllApplicable(reply);
  }

  @Test
  void candidates_MortgagedTrade_AccountsForRecipientInterestAndCash() {
    ObjectNode state = state("MANAGEMENT");
    own(state, 0, 1);
    own(state, 1, 3);
    tile(state, 3).put("mortgaged", true);
    assertAllApplicable(state);
    ObjectNode quote = tradeIntent(1).put("giveCash", 6000L);
    quote.withArray("receiveProperties").add(3);
    quote.withArray("redeemProperties").add(3);
    ObjectNode offered = engine.apply(state, 0, quote);
    assertAllApplicable(offered);
    assertEquals("ACCEPT_TRADE", choose(offered).path("type").asText());
    player(offered, 0).put("cash", 0L);
    assertFalse(types(offered).contains("ACCEPT_TRADE"));
    assertNotEquals("ACCEPT_TRADE", choose(offered).path("type").asText());
  }

  @Test
  void apply_ManualOfferOutsideFiniteCandidates_RemainsLegallyAvailable() {
    ObjectNode state = state("MANAGEMENT");
    own(state, 0, 1, 5);
    own(state, 1, 3, 15);
    ObjectNode quote = tradeIntent(1).put("giveCash", 12345L).put("receiveCash", 2345L);
    quote.withArray("giveProperties").add(1).add(5);
    quote.withArray("receiveProperties").add(3).add(15);
    assertFalse(MonopolyPolicy.candidates(state, 0).contains(quote));
    assertEquals("TRADE", engine.apply(state, 0, quote).path("phase").asText());
  }

  @Test
  void choose_Debt_PrefersLowSynergyMortgageAndNeverPrematureBankruptcy() {
    ObjectNode state = debt(5000);
    own(state, 0, 1, 3, 6);
    assertFalse(types(state).contains("DECLARE_BANKRUPTCY"));
    ObjectNode selected = choose(state);
    assertEquals("MORTGAGE", selected.path("type").asText());
    assertEquals(6, selected.path("propertyId").asInt());
    assertAllApplicable(state);
    state = engine.apply(state, 0, selected);
    assertFalse(board(state).has("debt"));
  }

  @Test
  void choose_DebtWithBuildings_SellsEvenlyAndPreservesInventory() {
    ObjectNode state = debt(2000);
    own(state, 0, 1, 3);
    buildings(state, 1, 1);
    buildings(state, 3, 1);
    assertEquals("SELL_BUILDING", choose(state).path("type").asText());
    assertAllApplicable(state);
    MonopolyEngineTest.assertInventory(engine.apply(state, 0, choose(state)));
  }

  @Test
  void choose_HotelWithoutReplacementHouses_UsesWholeGroupLiquidation() {
    ObjectNode state = debt(2000);
    own(state, 0, 1, 3);
    own(state, 1, 6, 8, 9, 11, 13, 14, 16, 18);
    for (int id : List.of(6, 8, 9, 11, 13, 14, 16, 18)) {
      buildings(state, id, 4);
    }
    buildings(state, 1, 5);
    buildings(state, 3, 5);
    assertFalse(types(state).contains("SELL_BUILDING"));
    assertEquals("SELL_GROUP", choose(state).path("type").asText());
    assertAllApplicable(state);
    MonopolyEngineTest.assertInventory(engine.apply(state, 0, choose(state)));
  }

  @Test
  void candidates_DebtRescueTrade_ImprovesCashWithoutReducingLiquidationValue() {
    ObjectNode state = debt(5000);
    own(state, 0, 1, 3);
    own(state, 1, 6);
    assertFalse(ofType(state, "PROPOSE_TRADE").isEmpty());
    for (ObjectNode quote : ofType(state, "PROPOSE_TRADE")) {
      ObjectNode response = engine.apply(state, 0, quote);
      ObjectNode settled = MonopolyEconomy.traded(response,
          (ObjectNode) board(response).path("trade"));
      assertTrue(cash(settled, 0) > cash(state, 0));
      assertTrue(MonopolyEconomy.liquidation(settled, 0)
          >= MonopolyEconomy.liquidation(state, 0));
      assertAllApplicable(response);
    }
  }

  @Test
  void choose_UnpayableDebt_DeclaresOnlyLegalBankruptcy() {
    ObjectNode state = debt(200000);
    own(state, 0, 1);
    assertTrue(types(state).contains("DECLARE_BANKRUPTCY"));
    assertEquals("DECLARE_BANKRUPTCY", choose(state).path("type").asText());
    assertAllApplicable(state);
    ObjectNode next = engine.apply(state, 0, choose(state));
    assertTrue(player(next, 0).path("bankrupt").asBoolean());
  }

  @ParameterizedTest
  @ValueSource(strings = {"稳健", "成套投资", "激进", "保守", "冒险"})
  void choose_PublicViewOnly_IsDeterministicAndReturnsIndependentAction(String personality) {
    ObjectNode state = state("MANAGEMENT");
    own(state, 0, 1, 5);
    own(state, 1, 3, 15);
    ObjectNode visible = engine.view(state, 0);
    ObjectNode before = visible.deepCopy();
    ObjectNode expected = MonopolyPolicy.choose(visible, 0, personality, 4);
    internal(state).put("seed", Long.MIN_VALUE).put("randomIndex", Long.MAX_VALUE)
        .put("tradeBudget", 999).put("counterBudget", 999);
    assertEquals(expected, engine.chooseLocal(state, 0, personality, 4));
    assertEquals(expected, MonopolyPolicy.choose(visible, 0, personality, 4));
    expected.put("privateMutation", true);
    assertEquals(before, visible);
    assertFalse(visible.has("_monopoly"));
    assertTrue(board(visible).path("actions").size() > 1);
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 7, 42})
  void choose_FullLocalGame_FinishesWithinActionBudget(long seed) throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    ObjectNode state = engine.initial(4, seed);
    for (int step = 0; step < 18000 && !state.path("finished").asBoolean(); step++) {
      int seat = state.path("turn").asInt();
      ObjectNode selected = choose(state);
      ObjectNode next;
      try {
        next = engine.apply(state, seat, selected);
      } catch (RuntimeException error) {
        throw new AssertionError("seed=" + seed + ", step=" + step + ", phase="
            + state.path("phase").asText() + ", seat=" + seat + ", action=" + selected, error);
      }
      if (step % 97 == 0) {
        ObjectNode restored = (ObjectNode) mapper.readTree(state.toString());
        // JSON 数字不区分 IntNode/LongNode，文本比较验证持久化后的实际经济行为。
        assertEquals(next.toString(), engine.apply(restored, seat, selected).toString());
      }
      assertNotEquals(state, next);
      MonopolyEngineTest.assertInventory(next);
      state = next;
    }
    assertTrue(state.path("finished").asBoolean(), "seed=" + seed + ", phase="
        + state.path("phase").asText() + ", round=" + board(state).path("round").asInt());
  }

  /** 创建标准二人快照，仅改变待测阶段，不启动业务编排或网络客户端。 */
  private ObjectNode state(String phase) {
    return engine.initial(2, 42).put("phase", phase);
  }

  /** 为测试建立拍卖最高价及合法的当前应价者。 */
  private ObjectNode auction(String kind, int id, long highest) {
    ObjectNode state = state("AUCTION");
    MonopolyFlow.startAuction(state, kind, id, new java.util.LinkedHashSet<>(List.of(0, 1)));
    ObjectNode auction = (ObjectNode) board(state).path("auction");
    auction.put("highestBid", highest).put("highestSeat", highest == 0 ? -1 : 1);
    return state;
  }

  /** 债务人为银行，清偿或破产的续接由真实规则解释器处理。 */
  private ObjectNode debt(long amount) {
    ObjectNode state = state("DEBT");
    player(state, 0).put("cash", 0L);
    board(state).set("debt", object().put("debtor", 0).put("creditor", -1)
        .put("amount", amount).put("reason", "测试税款"));
    return state;
  }

  /** 调整地契归属，建筑库存由独立辅助方法维护。 */
  private void own(ObjectNode state, int seat, int... ids) {
    for (int id : ids) {
      tile(state, id).put("owner", seat);
    }
  }

  /** 从零级设置建筑并同步实体库存，避免测试自身构造不守恒快照。 */
  private void buildings(ObjectNode state, int id, int level) {
    tile(state, id).put("level", level);
    String stock = level == 5 ? "bankHotels" : "bankHouses";
    board(state).put(stock, board(state).path(stock).asInt() - (level == 5 ? 1 : level));
  }

  /** 将固定出狱卡从真实牌堆移至玩家手中，保持卡牌守恒。 */
  private void holdCard(ObjectNode state, int seat, String card) {
    ArrayNode deck = (ArrayNode) internal(state).path(card.startsWith("CHANCE")
        ? "CHANCE" : "COMMUNITY");
    for (int i = 0; i < deck.size(); i++) {
      if (card.equals(deck.path(i).asText())) {
        deck.remove(i);
        break;
      }
    }
    player(state, seat).withArray("jailCards").add(card);
  }

  /** 严格交易字段模板；测试自行指定与有限候选不同的金额或组合。 */
  private ObjectNode tradeIntent(int target) {
    ObjectNode quote = action("PROPOSE_TRADE").put("targetSeat", target)
        .put("giveCash", 0L).put("receiveCash", 0L);
    for (String field : List.of("giveProperties", "receiveProperties", "giveCards",
        "receiveCards", "redeemProperties")) {
      quote.putArray(field);
    }
    return quote;
  }

  /** 使用实际公开投影调用策略，禁止测试意外依赖完整状态选择动作。 */
  private ObjectNode choose(ObjectNode state) {
    int seat = state.path("turn").asInt();
    return MonopolyPolicy.choose(engine.view(state, seat), seat, "成套投资", 4);
  }

  /** 读取当前席位可执行的类型集合。 */
  private Set<String> types(ObjectNode state) {
    return MonopolyPolicy.candidates(state, state.path("turn").asInt()).stream()
        .map(a -> a.path("type").asText()).collect(Collectors.toSet());
  }

  /** 筛选指定类型的动作，保留生成顺序以测试最低拍卖报价。 */
  private List<ObjectNode> ofType(ObjectNode state, String type) {
    return MonopolyPolicy.candidates(state, state.path("turn").asInt()).stream()
        .filter(a -> type.equals(a.path("type").asText())).toList();
  }

  /** 抽取地块编号集合用于均匀建造和目标组保护断言。 */
  private Set<Integer> propertyIds(List<ObjectNode> actions) {
    return actions.stream().map(a -> a.path("propertyId").asInt()).collect(Collectors.toSet());
  }

  /** 每个候选都在原快照独立 apply；错误报告包含确切阶段及失败动作。 */
  private void assertAllApplicable(ObjectNode state) {
    ObjectNode before = state.deepCopy();
    int seat = state.path("turn").asInt();
    List<ObjectNode> candidates = MonopolyPolicy.candidates(state, seat);
    assertFalse(candidates.isEmpty());
    assertTrue(candidates.size() <= 64);
    for (ObjectNode candidate : candidates) {
      try {
        engine.apply(state, seat, candidate);
      } catch (RuntimeException error) {
        throw new AssertionError("phase=" + state.path("phase").asText() + ", action=" + candidate,
            error);
      }
    }
    assertEquals(before, state);
  }
}
