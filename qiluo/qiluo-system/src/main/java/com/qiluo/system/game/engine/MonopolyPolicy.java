package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.MonopolyEconomy.alive;
import static com.qiluo.system.game.engine.MonopolyEconomy.board;
import static com.qiluo.system.game.engine.MonopolyEconomy.canSell;
import static com.qiluo.system.game.engine.MonopolyEconomy.cash;
import static com.qiluo.system.game.engine.MonopolyEconomy.count;
import static com.qiluo.system.game.engine.MonopolyEconomy.group;
import static com.qiluo.system.game.engine.MonopolyEconomy.internal;
import static com.qiluo.system.game.engine.MonopolyEconomy.liquidation;
import static com.qiluo.system.game.engine.MonopolyEconomy.monopoly;
import static com.qiluo.system.game.engine.MonopolyEconomy.player;
import static com.qiluo.system.game.engine.MonopolyEconomy.tile;
import static com.qiluo.system.game.engine.MonopolyEconomy.traded;
import static com.qiluo.system.game.engine.MonopolyEconomy.transferable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 大富翁的有限代表候选与确定性本地策略，金额单位均为分。
 *
 * <p>候选不是规则白名单：人工任意金额及组合仍由引擎独立验算。只有候选生成读取内部
 * 建造意向和继承目标；评分只读取公开经济数据、动作和上次效果，不预测随机事件。
 */
final class MonopolyPolicy {
  private static final int MAX_CANDIDATES = 64;
  private static final long CARD_VALUE = 3000L;

  private MonopolyPolicy() {}

  /** 生成当前决策的严格动作；按动作类型轮转截断，避免交易挤掉推进或资产处置。 */
  static List<ObjectNode> candidates(ObjectNode state, int seat) {
    if (!EngineSupport.active(state, seat) || !alive(state, seat)) {
      return List.of();
    }
    List<ObjectNode> result = new ArrayList<>();
    String phase = state.path("phase").asText();
    switch (phase) {
      case "MANAGEMENT" -> {
        result.add(action("FINISH_MANAGEMENT"));
        assets(state, seat, phase, result);
        offers(state, seat, -1, "PROPOSE_TRADE", result);
      }
      case "BUILD_REQUESTS" -> {
        result.add(action("FINISH_BUILD_REQUESTS"));
        for (JsonNode property : board(state).path("tiles")) {
          int id = property.path("id").asInt();
          if (MonopolyFlow.canRequest(state, seat, id)) {
            result.add(propertyAction("REQUEST_BUILD", id));
          }
        }
      }
      case "ROLL" -> result.add(action("ESTATE_ROLL"));
      case "JAIL" -> {
        result.add(action("ESTATE_ROLL"));
        if (cash(state, seat) >= 5000) {
          result.add(action("PAY_JAIL"));
        }
        for (String card : List.of("CHANCE_JAIL", "COMMUNITY_JAIL")) {
          if (MonopolyEconomy.contains(player(state, seat).path("jailCards"), card)) {
            result.add(action("USE_JAIL_CARD").put("cardId", card));
          }
        }
      }
      case "PURCHASE" -> {
        result.add(action("DECLINE_PURCHASE"));
        if (cash(state, seat) >= tile(state, board(state).path("purchaseTile").asInt())
            .path("price").asLong()) {
          result.add(action("BUY_PROPERTY"));
        }
      }
      case "AUCTION" -> {
        result.add(action("AUCTION_WITHDRAW"));
        bids(state, seat, result);
        assets(state, seat, phase, result);
      }
      case "TRADE" -> {
        result.add(action("REJECT_TRADE"));
        ObjectNode trade = (ObjectNode) board(state).path("trade");
        if (executable(state, trade)) {
          result.add(action("ACCEPT_TRADE"));
        }
        counter(state, seat, trade, result);
        offers(state, seat, trade.path("from").asInt(), "COUNTER_TRADE", result);
      }
      case "DEBT" -> {
        if (liquidation(state, seat) < board(state).path("debt").path("amount").asLong()) {
          result.add(action("DECLARE_BANKRUPTCY"));
        }
        assets(state, seat, phase, result);
        offers(state, seat, -1, "PROPOSE_TRADE", result);
      }
      case "TRANSFER" -> {
        int id = internal(state).path("transferProperty").asInt();
        long principal = tile(state, id).path("mortgage").asLong();
        result.add(propertyAction("TRANSFER_MORTGAGE_CHOICE", id).put("redeem", false));
        if (cash(state, seat) >= principal + principal / 10) {
          result.add(propertyAction("TRANSFER_MORTGAGE_CHOICE", id).put("redeem", true));
        }
      }
      default -> { /* 终局无动作；引擎不公开 RESOLVING 中间状态。 */ }
    }
    return bounded(result);
  }

  /** 同一类型按原顺序取样，去重后最多 64 个，至少保留每种实际可用动作。 */
  private static List<ObjectNode> bounded(List<ObjectNode> source) {
    Map<String, List<ObjectNode>> kinds = new LinkedHashMap<>();
    for (ObjectNode candidate : source) {
      List<ObjectNode> bucket = kinds.computeIfAbsent(candidate.path("type").asText(),
          ignored -> new ArrayList<>());
      if (!bucket.contains(candidate)) {
        bucket.add(candidate);
      }
    }
    List<ObjectNode> result = new ArrayList<>();
    for (int index = 0; result.size() < MAX_CANDIDATES; index++) {
      boolean added = false;
      for (List<ObjectNode> bucket : kinds.values()) {
        if (index < bucket.size() && result.size() < MAX_CANDIDATES) {
          result.add(bucket.get(index));
          added = true;
        }
      }
      if (!added) {
        break;
      }
    }
    return result;
  }

  /** 建筑拍卖的目标组被锁定；酒店缺屋时仍保留整组清售这一合法救援出口。 */
  private static void assets(ObjectNode state, int seat, String phase, List<ObjectNode> result) {
    int lockedGroup = -2;
    if ("AUCTION".equals(phase)
        && !"PROPERTY".equals(board(state).path("auction").path("kind").asText())) {
      int target = MonopolyFlow.auctionTarget(state, seat).path("propertyId").asInt();
      lockedGroup = tile(state, target).path("group").asInt();
    }
    Set<Integer> soldGroups = new HashSet<>();
    for (JsonNode node : board(state).path("tiles")) {
      ObjectNode property = (ObjectNode) node;
      int id = property.path("id").asInt();
      int groupId = property.path("group").asInt();
      if (property.path("owner").asInt() != seat || groupId == lockedGroup) {
        continue;
      }
      if (canSell(state, seat, property)) {
        result.add(propertyAction("SELL_BUILDING", id));
      }
      if (property.path("level").asInt() > 0 && monopoly(state, property, seat)
          && soldGroups.add(groupId)) {
        result.add(propertyAction("SELL_GROUP", id));
      }
      if (transferable(state, property, seat)) {
        long principal = property.path("mortgage").asLong();
        if (!property.path("mortgaged").asBoolean()) {
          result.add(propertyAction("MORTGAGE", id));
        } else if ("MANAGEMENT".equals(phase) && cash(state, seat) >= principal + principal / 10) {
          result.add(propertyAction("REDEEM", id));
        }
      }
    }
  }

  /** 向上对齐最高价再加一币，先作边界检查，绝不溢出、超现金或输出非整百金额。 */
  private static void bids(ObjectNode state, int seat, List<ObjectNode> result) {
    JsonNode auction = board(state).path("auction");
    long highest = auction.path("highestBid").asLong();
    long maximum = Math.min(cash(state, seat), MonopolyEconomy.MAX_AMOUNT);
    if (highest < 0 || highest > MonopolyEconomy.MAX_AMOUNT - 100) {
      return;
    }
    long minimum = (highest + 199) / 100 * 100;
    if (minimum > maximum) {
      return;
    }
    result.add(action("AUCTION_BID").put("amount", minimum));
    int id = "PROPERTY".equals(auction.path("kind").asText())
        ? auction.path("propertyId").asInt()
        : MonopolyFlow.auctionTarget(state, seat).path("propertyId").asInt();
    ObjectNode property = tile(state, id);
    long value = "PROPERTY".equals(auction.path("kind").asText())
        ? propertyValue(state, property, seat) : property.path("buildingCost").asLong();
    long offer = Math.min(maximum, Math.min(value * 3 / 4, cash(state, seat) - 20000));
    offer = offer / 100 * 100;
    if (offer > minimum) {
      result.add(action("AUCTION_BID").put("amount", offer));
    }
  }

  /** 交易草案字段与严格契约完全一致，不夹带用于评分的元数据。 */
  private static ObjectNode offer(String type, int target) {
    ObjectNode result = action(type).put("targetSeat", target).put("giveCash", 0L)
        .put("receiveCash", 0L);
    for (String field : List.of("giveProperties", "receiveProperties", "giveCards",
        "receiveCards", "redeemProperties")) {
      result.putArray(field);
    }
    return result;
  }

  /** 将意图转换为经济校验使用的报价；原动作和原状态均不修改。 */
  private static ObjectNode trade(ObjectNode intent, int seat) {
    ObjectNode result = intent.deepCopy();
    result.remove("type");
    return result.put("from", seat).put("to", intent.path("targetSeat").asInt());
  }

  /** 无副作用验算失败代表该报价不可执行，而非吞掉引擎执行期间的异常。 */
  private static boolean executable(ObjectNode state, ObjectNode trade) {
    try {
      traded(state, trade);
      return true;
    } catch (IllegalArgumentException | ArithmeticException invalidOffer) {
      return false;
    }
  }

  /** 有限枚举买卖地契、地契互换及卡牌现金交易，优先展示双方都可获益的报价。 */
  private static void offers(ObjectNode state, int seat, int onlyTarget, String type,
      List<ObjectNode> result) {
    List<ObjectNode> proposals = new ArrayList<>();
    List<ObjectNode> owned = properties(state, seat);
    for (int target = 0; target < count(state); target++) {
      if (target == seat || !alive(state, target) || (onlyTarget >= 0 && target != onlyTarget)) {
        continue;
      }
      List<ObjectNode> theirs = properties(state, target);
      for (ObjectNode property : theirs) {
        ObjectNode buy = offer(type, target);
        buy.withArray("receiveProperties").add(property.path("id").asInt());
        buy.put("giveCash", fairPrice(state, property, target, seat));
        addOffer(state, seat, buy, proposals);
      }
      for (ObjectNode property : owned) {
        ObjectNode sell = offer(type, target);
        sell.withArray("giveProperties").add(property.path("id").asInt());
        sell.put("receiveCash", fairPrice(state, property, seat, target));
        addOffer(state, seat, sell, proposals);
        for (ObjectNode other : theirs) {
          // 同组互换没有积累意义；只交换双方原本低效的可转让地契。
          if (property.path("group").asInt() == other.path("group").asInt()) {
            continue;
          }
          ObjectNode swap = offer(type, target);
          swap.withArray("giveProperties").add(property.path("id").asInt());
          swap.withArray("receiveProperties").add(other.path("id").asInt());
          long balance = fairPrice(state, other, target, seat)
              - fairPrice(state, property, seat, target);
          swap.put("giveCash", Math.max(0, balance)).put("receiveCash", Math.max(0, -balance));
          addOffer(state, seat, swap, proposals);
        }
      }
      for (String card : List.of("CHANCE_JAIL", "COMMUNITY_JAIL")) {
        if (MonopolyEconomy.contains(player(state, seat).path("jailCards"), card)) {
          ObjectNode sell = offer(type, target).put("receiveCash", CARD_VALUE);
          sell.withArray("giveCards").add(card);
          addOffer(state, seat, sell, proposals);
        }
        if (MonopolyEconomy.contains(player(state, target).path("jailCards"), card)) {
          ObjectNode buy = offer(type, target).put("giveCash", CARD_VALUE);
          buy.withArray("receiveCards").add(card);
          addOffer(state, seat, buy, proposals);
        }
      }
    }
    if (proposals.isEmpty()) {
      // 没有资产可交易时，仍保留真实的现金援助意图，不能把退出/破产标成规则强制。
      for (int target = 0; target < count(state); target++) {
        if (target != seat && alive(state, target) && (onlyTarget < 0 || target == onlyTarget)) {
          addOffer(state, seat, offer(type, target)
              .put("receiveCash", Math.min(100L, cash(state, target))), proposals);
          addOffer(state, seat, offer(type, target)
              .put("giveCash", Math.min(100L, cash(state, seat))), proposals);
        }
      }
    }
    proposals.sort(Comparator.comparingDouble((ObjectNode candidate) -> {
      ObjectNode quote = trade(candidate, seat);
      return Math.min(tradeGain(state, quote, seat),
          tradeGain(state, quote, candidate.path("targetSeat").asInt()));
    }).reversed());
    // 每种交易内容先留代表，避免高价值地产报价挤掉卡牌或互换选择。
    Map<String, ObjectNode> representatives = new LinkedHashMap<>();
    for (ObjectNode candidate : proposals) {
      String category = !candidate.path("giveCards").isEmpty() ? "SELL_CARD"
          : !candidate.path("receiveCards").isEmpty() ? "BUY_CARD"
          : candidate.path("giveProperties").isEmpty() ? "BUY"
          : candidate.path("receiveProperties").isEmpty() ? "SELL" : "SWAP";
      representatives.putIfAbsent(category, candidate);
    }
    result.addAll(representatives.values());
    result.addAll(proposals.subList(0, Math.min(40, proposals.size())));
  }

  /** 只枚举法律上可转让的地契，建筑组由经济模块整体锁定。 */
  private static List<ObjectNode> properties(ObjectNode state, int seat) {
    List<ObjectNode> result = new ArrayList<>();
    for (JsonNode node : board(state).path("tiles")) {
      ObjectNode property = (ObjectNode) node;
      if (transferable(state, property, seat)) {
        result.add(property);
      }
    }
    return result;
  }

  /** 包含双方转入费用与债务反逃债检查，候选预算不改变人工报价的规则空间。 */
  private static void addOffer(ObjectNode state, int seat, ObjectNode candidate,
      List<ObjectNode> result) {
    if (executable(state, trade(candidate, seat))) {
      result.add(candidate);
    }
  }

  /** 依据买卖双方机会价值取中间价，允许缺一块成套者支付溢价。 */
  private static long fairPrice(ObjectNode state, ObjectNode property, int seller, int buyer) {
    return (propertyValue(state, property, seller) + propertyValue(state, property, buyer)) / 2;
  }

  /** 对现有报价反向复制并补足己方估值差额；不沿用原报价的赎回支出承诺。 */
  private static void counter(ObjectNode state, int seat, ObjectNode current,
      List<ObjectNode> result) {
    ObjectNode reply = offer("COUNTER_TRADE", current.path("from").asInt())
        .put("giveCash", current.path("receiveCash").asLong())
        .put("receiveCash", current.path("giveCash").asLong());
    reply.set("giveProperties", current.path("receiveProperties").deepCopy());
    reply.set("receiveProperties", current.path("giveProperties").deepCopy());
    reply.set("giveCards", current.path("receiveCards").deepCopy());
    reply.set("receiveCards", current.path("giveCards").deepCopy());
    long missing = Math.max(0, (long) Math.ceil(-tradeGain(state, trade(reply, seat), seat)) + 1000);
    long reduction = Math.min(missing, reply.path("giveCash").asLong());
    reply.put("giveCash", reply.path("giveCash").asLong() - reduction);
    reply.put("receiveCash", reply.path("receiveCash").asLong() + missing - reduction);
    addOffer(state, seat, reply, result);
  }

  /** 公开持有比例估值；已成套资产同样昂贵，防止将核心地产按裸地价格卖掉。 */
  private static long propertyValue(ObjectNode state, ObjectNode property, int seat) {
    long price = property.path("price").asLong();
    List<ObjectNode> members = group(state, property);
    int partners = 0;
    for (ObjectNode member : members) {
      if (member.path("id").asInt() != property.path("id").asInt()
          && member.path("owner").asInt() == seat) {
        partners++;
      }
    }
    long value = price;
    if (!members.isEmpty()) {
      value += partners == members.size() - 1 ? price * 3 / 2
          : price * partners / members.size();
    } else if ("STATION".equals(property.path("kind").asText())) {
      for (JsonNode other : board(state).path("tiles")) {
        if (other.path("owner").asInt() == seat && "STATION".equals(other.path("kind").asText())
            && other.path("id").asInt() != property.path("id").asInt()) {
          value += price / 3;
        }
      }
    }
    return property.path("mortgaged").asBoolean()
        ? Math.max(0, value - property.path("mortgage").asLong()) : value;
  }

  /** 单边公开估值净收益；转入抵押利息及自愿赎回本金均单独记为成本。 */
  private static double tradeGain(ObjectNode state, ObjectNode trade, int seat) {
    boolean from = trade.path("from").asInt() == seat;
    String incoming = from ? "receive" : "give";
    String outgoing = from ? "give" : "receive";
    double gain = trade.path(incoming + "Cash").asLong() - trade.path(outgoing + "Cash").asLong();
    for (JsonNode id : trade.path(incoming + "Properties")) {
      ObjectNode property = tile(state, id.asInt());
      gain += propertyValue(state, property, seat);
      if (property.path("mortgaged").asBoolean()) {
        // 赎回本金换回同额资产价值，净收益只扣利息；现金占用由 acceptable 检查。
        gain -= property.path("mortgage").asLong() / 10;
      }
    }
    for (JsonNode id : trade.path(outgoing + "Properties")) {
      gain -= propertyValue(state, tile(state, id.asInt()), seat);
    }
    long cardValue = player(state, seat).path("jailTurns").asInt() >= 0 ? 5000 : 2500;
    return gain + cardValue * (trade.path(incoming + "Cards").size()
        - trade.path(outgoing + "Cards").size());
  }

  /** 只对公开 actions 评分并返回副本，不重新生成候选、不调用 view/apply 或内部状态。 */
  static ObjectNode choose(ObjectNode visible, int seat, String personality, int difficulty) {
    require(EngineSupport.active(visible, seat) && alive(visible, seat), "当前席位没有合法动作");
    ObjectNode best = null;
    double bestScore = -Double.MAX_VALUE;
    long reserve = reserve(personality, difficulty);
    for (JsonNode node : board(visible).path("actions")) {
      ObjectNode candidate = (ObjectNode) node;
      double score = score(visible, seat, candidate, reserve);
      if (best == null || score > bestScore) {
        best = candidate;
        bestScore = score;
      }
    }
    require(best != null, "当前席位没有合法动作");
    return best.deepCopy();
  }

  /** 难度与性格只影响安全现金，不访问随机源，也不会制造非法动作。 */
  private static long reserve(String personality, int difficulty) {
    long value = 15000L + EngineSupport.difficulty(difficulty) * 2500L;
    if (personality != null && (personality.contains("稳健") || personality.contains("保守"))) {
      value += 10000;
    } else if (personality != null && (personality.contains("激进") || personality.contains("冒险"))) {
      value -= 5000;
    }
    return value;
  }

  /** 推进为零分基线；负分操作仍在候选内，但不会因压缩候选而成为虚假的规则强制。 */
  private static double score(ObjectNode visible, int seat, ObjectNode candidate, long reserve) {
    String type = candidate.path("type").asText();
    long money = cash(visible, seat);
    String phase = visible.path("phase").asText();
    return switch (type) {
      case "BUY_PROPERTY" -> {
        ObjectNode property = tile(visible, board(visible).path("purchaseTile").asInt());
        long price = property.path("price").asLong();
        yield money - price >= reserve / 2
            ? 1000 + propertyValue(visible, property, seat) - price : -1;
      }
      case "AUCTION_BID" -> auctionScore(visible, seat, candidate, reserve);
      case "REQUEST_BUILD" -> {
        ObjectNode property = tile(visible, candidate.path("propertyId").asInt());
        long cost = property.path("buildingCost").asLong();
        // 每个公开窗口建一栋，下个窗口继续均匀升级；无需泄露累计意向和预算。
        if (recent(visible, "BUILD_REQUEST") || money - cost < reserve) {
          yield -1;
        }
        int level = property.path("level").asInt();
        long increase = property.path("rents").path(level + 1).asLong()
            - property.path("rents").path(level).asLong();
        yield 2000 + increase * 1000.0 / Math.max(1, cost);
      }
      case "REDEEM" -> {
        ObjectNode property = tile(visible, candidate.path("propertyId").asInt());
        long cost = property.path("mortgage").asLong() * 11 / 10;
        yield !recent(visible, "MORTGAGE") && money - cost >= reserve * 2
            ? 500 + propertyValue(visible, property, seat) / 100.0 : -1;
      }
      case "MORTGAGE", "SELL_BUILDING", "SELL_GROUP" -> "DEBT".equals(phase)
          ? liquidationScore(visible, seat, candidate) : -1;
      case "DECLARE_BANKRUPTCY" -> 1_000_000;
      case "PROPOSE_TRADE", "COUNTER_TRADE" -> offerScore(visible, seat, candidate, reserve);
      case "ACCEPT_TRADE" -> acceptable(visible, seat, (ObjectNode) board(visible).path("trade"),
          reserve) ? 10000 : -1;
      case "USE_JAIL_CARD" -> 2000;
      case "PAY_JAIL" -> money >= reserve + 5000 ? 1000 : -1;
      case "TRANSFER_MORTGAGE_CHOICE" -> {
        long cost = tile(visible, candidate.path("propertyId").asInt()).path("mortgage").asLong()
            * 11 / 10;
        yield candidate.path("redeem").asBoolean() ? (money - cost >= reserve ? 100 : -1) : 0;
      }
      default -> 0;
    };
  }

  /** 竞价不超过经济价值及现金缓冲；建筑目标只能从自己的公开建造资格推导。 */
  private static double auctionScore(ObjectNode visible, int seat, ObjectNode candidate,
      long reserve) {
    JsonNode auction = board(visible).path("auction");
    long value;
    if ("PROPERTY".equals(auction.path("kind").asText())) {
      value = propertyValue(visible, tile(visible, auction.path("propertyId").asInt()), seat);
    } else {
      value = 0;
      boolean hotel = "HOTEL".equals(auction.path("kind").asText());
      for (JsonNode node : board(visible).path("tiles")) {
        ObjectNode property = (ObjectNode) node;
        if (MonopolyEconomy.canBuild(visible, seat, property)
            && (property.path("level").asInt() == 4) == hotel) {
          value = Math.max(value, property.path("buildingCost").asLong());
        }
      }
    }
    long bid = candidate.path("amount").asLong();
    long limit = Math.min(value, cash(visible, seat) - reserve / 2);
    return bid <= limit ? 1000 + bid * 100.0 / Math.max(1, limit) : -1;
  }

  /** 先抵押低协同裸地，再均匀拆屋，最后整组清售；保留产生高租金的核心资产。 */
  private static double liquidationScore(ObjectNode visible, int seat, ObjectNode candidate) {
    ObjectNode property = tile(visible, candidate.path("propertyId").asInt());
    String type = candidate.path("type").asText();
    if ("MORTGAGE".equals(type)) {
      return 100000 - propertyValue(visible, property, seat) * 1000.0
          / Math.max(1, property.path("mortgage").asLong());
    }
    int level = property.path("level").asInt();
    long loss = property.path("rents").path(level).asLong()
        - property.path("rents").path(Math.max(0, level - 1)).asLong();
    return ("SELL_BUILDING".equals(type) ? 50000 : 10000)
        - loss * 1000.0 / Math.max(1, property.path("buildingCost").asLong());
  }

  /** 接受前验证公开净价值与交割后的现金；债务救援不受平时现金缓冲限制。 */
  private static boolean acceptable(ObjectNode visible, int seat, ObjectNode trade, long reserve) {
    if (tradeGain(visible, trade, seat) < -1 || !executable(visible, trade)) {
      return false;
    }
    ObjectNode next = traded(visible, trade);
    return board(visible).has("debt") || cash(next, seat) >= Math.min(reserve, cash(visible, seat));
  }

  /** 公开上次交涉效果阻止即时重提和反复还价；负收益或明显损害对方的报价不主动提出。 */
  private static double offerScore(ObjectNode visible, int seat, ObjectNode candidate,
      long reserve) {
    if (recent(visible, "ACCEPT_TRADE", "REJECT_TRADE", "COUNTER_TRADE")) {
      return -1;
    }
    ObjectNode quote = trade(candidate, seat);
    double gain = tradeGain(visible, quote, seat);
    double theirs = tradeGain(visible, quote, candidate.path("targetSeat").asInt());
    if (!acceptable(visible, seat, quote, reserve) || gain < 100 || theirs < -1) {
      return -1;
    }
    return 3000 + Math.min(5000, gain / 10);
  }

  /** effects 只含上次动作的公开效果，不需要服务端历史、隐藏预算或局外记忆。 */
  private static boolean recent(ObjectNode visible, String... kinds) {
    for (JsonNode effect : board(visible).path("effects")) {
      for (String kind : kinds) {
        if (kind.equals(effect.path("kind").asText())) {
          return true;
        }
      }
    }
    return false;
  }

  /** 构造只含类型与地块编号的严格动作。 */
  private static ObjectNode propertyAction(String type, int id) {
    return action(type).put("propertyId", id);
  }
}
