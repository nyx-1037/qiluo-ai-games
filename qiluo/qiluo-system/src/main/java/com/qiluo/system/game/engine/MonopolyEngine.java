package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.base;
import static com.qiluo.system.game.engine.EngineSupport.fields;
import static com.qiluo.system.game.engine.EngineSupport.integer;
import static com.qiluo.system.game.engine.EngineSupport.object;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.MonopolyEconomy.*;
import static com.qiluo.system.game.engine.MonopolyFlow.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 海湾经典大富翁纯引擎：经典经济、有限实物库存、公开交易及可恢复连锁清算。
 *
 * <p>完整快照的 _monopoly 只供服务端保存；所有公开字段以 GameState/MonopolyView 为白名单。
 * apply 独立验证人工动作，不将有限代表候选当作全部合法动作集合。
 */
public final class MonopolyEngine implements GameEngine {
  private static final String[] TRADE_FIELDS = {"targetSeat", "giveCash", "receiveCash",
      "giveProperties", "receiveProperties", "giveCards", "receiveCards", "redeemProperties"};

  @Override
  public String type() {
    return "MONOPOLY";
  }

  @Override
  public ObjectNode initial(int playerCount, long seed) {
    require(playerCount >= 2 && playerCount <= 4, "大富翁必须为二至四人");
    ObjectNode state = base(type(), "MANAGEMENT");
    ObjectNode board = state.putObject("monopoly").put("turnOwner", 0).put("round", 1)
        .put("doubles", 0).put("bankHouses", 32).put("bankHotels", 12).put("purchaseTile", -1);
    board.set("dice", array().add(0).add(0));
    board.set("tiles", MonopolyData.tiles());
    board.putArray("effects");
    ArrayNode players = board.putArray("players");
    for (int seat = 0; seat < playerCount; seat++) {
      ObjectNode player = object().put("seat", seat).put("position", 0).put("cash", 150000L)
          .put("jailTurns", -1).put("bankrupt", false);
      player.putArray("jailCards");
      players.add(player);
    }
    ObjectNode hidden = state.putObject("_monopoly").put("seed", seed).put("randomIndex", 0L);
    hidden.putArray("queue");
    hidden.putArray("requests");
    MonopolyCards.initialize(state, seed);
    startTurn(state, 0);
    return state;
  }

  @Override
  public List<ObjectNode> legalActions(ObjectNode state, int seat) {
    EngineSupport.seat(state, type(), seat, count(state));
    if (!EngineSupport.active(state, seat) || !alive(state, seat)) {
      return List.of();
    }
    // 已公开视图只消费服务端提供的候选，不依赖私有预算或未来随机结果。
    if (!state.has("_monopoly")) {
      List<ObjectNode> result = new ArrayList<>();
      for (JsonNode candidate : board(state).path("actions")) {
        result.add(candidate.deepCopy());
      }
      return result;
    }
    return MonopolyPolicy.candidates(state, seat);
  }

  @Override
  public ObjectNode apply(ObjectNode state, int seat, ObjectNode intent) {
    require(state != null, "局面不能为空");
    EngineSupport.turn(state, type(), seat, count(state));
    require(alive(state, seat) && state.path("_monopoly").isObject(), "席位已破产或缺少完整快照");
    require(intent != null && intent.path("type").isTextual(), "缺少动作类型");
    ObjectNode next = state.deepCopy();
    board(next).putArray("effects");
    String type = intent.path("type").asText();
    validateFields(intent, type);
    String phase = next.path("phase").asText();
    switch (type) {
      case "FINISH_MANAGEMENT" -> {
        phase(phase, "MANAGEMENT");
        finishManagement(next);
      }
      case "FINISH_BUILD_REQUESTS" -> {
        phase(phase, "BUILD_REQUESTS");
        finishBuildRequests(next);
      }
      case "ESTATE_ROLL" -> {
        phase(phase, "ROLL", "JAIL");
        roll(next, seat);
      }
      case "BUY_PROPERTY", "DECLINE_PURCHASE" -> {
        phase(phase, "PURCHASE");
        int id = board(next).path("purchaseTile").asInt();
        ObjectNode property = tile(next, id);
        require(property.path("owner").asInt() < 0 && property.path("price").asLong() > 0,
            "待购买地契无效");
        if ("BUY_PROPERTY".equals(type)) {
          long cost = property.path("price").asLong();
          credit(next, seat, -cost);
          property.put("owner", seat);
          board(next).put("purchaseTile", -1);
          effect(next, "PURCHASE", "按标价购买地产", seat).put("propertyId", id).put("amount", cost);
          pump(next);
        } else {
          startAuction(next, "PROPERTY", id, livingSeats(next, seat));
        }
      }
      case "AUCTION_BID", "AUCTION_WITHDRAW" -> {
        phase(phase, "AUCTION");
        auctionAction(next, seat, "AUCTION_WITHDRAW".equals(type),
            "AUCTION_BID".equals(type) ? amount(intent, "amount") : 0L);
      }
      case "REQUEST_BUILD" -> {
        phase(phase, "BUILD_REQUESTS");
        requestBuild(next, seat, integer(intent, "propertyId", 0, 39));
      }
      case "SELL_BUILDING", "SELL_GROUP", "MORTGAGE", "REDEEM" -> {
        phase(phase, "MANAGEMENT", "DEBT", "AUCTION");
        require(!"REDEEM".equals(type) || "MANAGEMENT".equals(phase), "救援或竞拍中禁止非救援支出");
        int id = integer(intent, "propertyId", 0, 39);
        if ("AUCTION".equals(phase)
            && !"PROPERTY".equals(board(next).path("auction").path("kind").asText())) {
          // 已锁定的建筑竞拍组不可在拍卖中拆售/抵押，其他资产仍可合法变现。
          int target = auctionTarget(next, seat).path("propertyId").asInt();
          require(tile(next, id).path("group").asInt() != tile(next, target).path("group").asInt(),
              "竞拍中的目标街区已锁定");
        }
        long before = cash(next, seat);
        if (type.startsWith("SELL")) {
          sell(next, seat, id, "SELL_GROUP".equals(type));
        } else {
          mortgage(next, seat, id, "REDEEM".equals(type));
        }
        effect(next, type, "资产管理", seat).put("propertyId", id)
            .put("amount", Math.abs(cash(next, seat) - before));
        increment(next, "managementBudget");
        if ("DEBT".equals(phase)) {
          settleDebt(next);
        }
      }
      case "PROPOSE_TRADE", "COUNTER_TRADE" -> {
        boolean counter = "COUNTER_TRADE".equals(type);
        phase(phase, counter ? new String[] {"TRADE"} : new String[] {"MANAGEMENT", "DEBT"});
        int to = integer(intent, "targetSeat", 0, count(next) - 1);
        require(to != seat && alive(next, to), "交易对象不合法");
        if (counter) {
          require(to == board(next).path("trade").path("from").asInt(), "还价只能回复当前对手");
        }
        ObjectNode trade = intent.deepCopy();
        trade.remove("type");
        trade.put("from", seat).put("to", to);
        // 报价本身也必须可执行；响应时仍会重新验算，不能靠旧报价绕过校验。
        traded(next, trade);
        if (!counter) {
          prepend(next, action("RESUME").put("phase", phase).put("seat", seat));
          internal(next).put("counterBudget", 0);
          increment(next, "tradeBudget");
        } else {
          increment(next, "counterBudget");
        }
        board(next).set("trade", trade);
        decide(next, "TRADE", to);
        effect(next, type, counter ? "提交还价" : "提交双边报价", seat).put("to", to);
      }
      case "ACCEPT_TRADE", "REJECT_TRADE" -> {
        phase(phase, "TRADE");
        if ("ACCEPT_TRADE".equals(type)) {
          ObjectNode settled = traded(next, (ObjectNode) board(next).path("trade"));
          next.set("monopoly", board(settled));
        }
        board(next).remove("trade");
        effect(next, type, "ACCEPT_TRADE".equals(type) ? "交易原子交割" : "拒绝交易", seat);
        pump(next);
      }
      case "PAY_JAIL" -> {
        phase(phase, "JAIL");
        // 主动缴费仅在现金足够时允许；第三次失败的强制罚金由队列进入救援。
        credit(next, seat, -5000L);
        player(next, seat).put("jailTurns", -1);
        effect(next, "PAYMENT", "支付出狱罚金", seat).put("amount", 5000L).put("to", -1);
        decide(next, "ROLL", seat);
      }
      case "USE_JAIL_CARD" -> {
        phase(phase, "JAIL");
        require(intent.path("cardId").isTextual() && JAIL_CARDS.contains(intent.path("cardId").asText()),
            "出狱卡编号不合法");
        String card = intent.path("cardId").asText();
        removeCard(next, seat, card);
        MonopolyCards.returnCard(next, card);
        player(next, seat).put("jailTurns", -1);
        decide(next, "ROLL", seat);
        effect(next, type, "使用出狱卡并归还牌堆", seat).put("cardId", card);
      }
      case "TRANSFER_MORTGAGE_CHOICE" -> {
        phase(phase, "TRANSFER");
        int id = integer(intent, "propertyId", 0, 39);
        require(id == internal(next).path("transferProperty").asInt()
            && intent.path("redeem").isBoolean(), "抵押继承选择不合法");
        ObjectNode property = tile(next, id);
        boolean redeem = intent.path("redeem").asBoolean();
        long principal = property.path("mortgage").asLong();
        long fee = principal / 10 + (redeem ? principal : 0);
        // 自愿立即赎回必须已备现金；保留抵押的强制利息不足则允许救援/再破产。
        require(!redeem || cash(next, seat) >= fee, "立即赎回现金不足，可保留抵押后救援");
        if (redeem) {
          property.put("mortgaged", false);
        }
        internal(next).remove("transferProperty");
        prepend(next, payment(seat, -1, fee, "抵押遗产转入费用"));
        pump(next);
      }
      case "DECLARE_BANKRUPTCY" -> {
        phase(phase, "DEBT");
        bankrupt(next, seat);
      }
      default -> throw new IllegalArgumentException("不支持的大富翁动作");
    }
    require(!"RESOLVING".equals(next.path("phase").asText()), "规则未推进至有效决策点");
    return next;
  }

  private static void increment(ObjectNode state, String key) {
    internal(state).put(key, Math.min(1000, internal(state).path(key).asInt() + 1));
  }

  private static void phase(String actual, String... allowed) {
    require(List.of(allowed).contains(actual), "当前阶段不允许此动作");
  }

  /** 字段白名单与必填类型分离：既拒绝多余字段，也拒绝缺失字段和宽松类型转换。 */
  private static void validateFields(ObjectNode intent, String type) {
    switch (type) {
      case "AUCTION_BID" -> fields(intent, type, "amount");
      case "REQUEST_BUILD", "SELL_BUILDING", "SELL_GROUP", "MORTGAGE", "REDEEM" ->
          fields(intent, type, "propertyId");
      case "TRANSFER_MORTGAGE_CHOICE" -> fields(intent, type, "propertyId", "redeem");
      case "USE_JAIL_CARD" -> fields(intent, type, "cardId");
      case "PROPOSE_TRADE", "COUNTER_TRADE" -> fields(intent, type, TRADE_FIELDS);
      default -> fields(intent, type);
    }
  }

  @Override
  public ObjectNode view(ObjectNode state, int seat) {
    EngineSupport.seat(state, type(), seat, count(state));
    ObjectNode result = copyFields(state, "type", "turn", "phase", "finished", "winner", "ruleVersion");
    ObjectNode visible = copyFields(board(state), "turnOwner", "round", "dice", "doubles",
        "bankHouses", "bankHotels", "purchaseTile");
    ArrayNode players = visible.putArray("players");
    for (JsonNode player : board(state).path("players")) {
      players.add(copyFields(player, "seat", "position", "cash", "jailTurns", "bankrupt", "jailCards"));
    }
    ArrayNode tiles = visible.putArray("tiles");
    for (JsonNode tile : board(state).path("tiles")) {
      tiles.add(copyFields(tile, "id", "kind", "name", "group", "price", "buildingCost", "mortgage",
          "rents", "owner", "level", "mortgaged"));
    }
    ArrayNode effects = visible.putArray("effects");
    for (JsonNode effect : board(state).path("effects")) {
      effects.add(copyFields(effect, "kind", "text", "seat", "from", "to", "amount", "propertyId",
          "dice", "cardId"));
    }
    JsonNode auction = board(state).path("auction");
    if (auction.isObject()) {
      visible.set("auction", copyFields(auction, "kind", "propertyId", "highestBid", "highestSeat", "activeSeats"));
    }
    JsonNode trade = board(state).path("trade");
    if (trade.isObject()) {
      ObjectNode publicTrade = copyFields(trade, TRADE_FIELDS);
      publicTrade.put("from", trade.path("from").asInt()).put("to", trade.path("to").asInt());
      visible.set("trade", publicTrade);
    }
    JsonNode debt = board(state).path("debt");
    if (debt.isObject()) {
      visible.set("debt", copyFields(debt, "debtor", "creditor", "amount", "reason"));
    }
    ArrayNode candidates = visible.putArray("actions");
    legalActions(state, seat).forEach(candidates::add);
    result.set("monopoly", visible);
    return result;
  }

  private static ObjectNode copyFields(JsonNode source, String... fields) {
    ObjectNode result = object();
    for (String field : fields) {
      if (source.has(field)) {
        result.set(field, source.path(field).deepCopy());
      }
    }
    return result;
  }

  @Override
  public ObjectNode modelView(ObjectNode state, int seat) {
    ObjectNode visible = view(state, seat);
    // 保留所有有效经济数字；省略装饰地名、逐帧效果，模型无需重新理解动画。
    for (JsonNode tile : board(visible).path("tiles")) {
      ((ObjectNode) tile).remove("name");
    }
    board(visible).remove(List.of("effects", "actions"));
    return visible;
  }

  @Override
  public boolean canConfigure(ObjectNode state) {
    if (state == null || state.path("finished").asBoolean()
        || !"MANAGEMENT".equals(state.path("phase").asText()) || !state.has("_monopoly")) {
      return false;
    }
    return queue(state).isEmpty() && internal(state).path("requests").isEmpty()
        && !board(state).has("debt") && !board(state).has("auction") && !board(state).has("trade")
        && internal(state).path("windowIndex").asInt() == 0
        && internal(state).path("managementBudget").asInt() == 0
        && internal(state).path("tradeBudget").asInt() == 0;
  }

  @Override
  public ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty) {
    ObjectNode visible = view(state, seat);
    return MonopolyPolicy.choose(visible, seat, personality, difficulty);
  }

  /**
   * `winner = -1` 在引擎里表示“全部清算完成、无人存活”，不是和棋：
   * 真人全部记负（07b §A.2），因此不能沿用默认的“全员 DRAW”。
   */
  @Override
  public Map<Integer, String> outcomes(ObjectNode state, int seats) {
    int winner = state.path("winner").asInt(-1);
    Map<Integer, String> result = new LinkedHashMap<>();
    for (int seat = 0; seat < seats; seat++) {
      result.put(seat, winner >= 0 && seat == winner ? "WIN" : "LOSS");
    }
    return result;
  }
}
