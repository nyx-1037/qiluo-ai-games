package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.require;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 纯经济运算及原子交易校验；所有金额采用 long 分，不涉及存储或 I/O。 */
final class MonopolyEconomy {
  static final long MAX_AMOUNT = 1_000_000_000_000L;
  static final Set<String> JAIL_CARDS = Set.of("CHANCE_JAIL", "COMMUNITY_JAIL");

  private MonopolyEconomy() {}

  static ObjectNode board(ObjectNode state) {
    return (ObjectNode) state.path("monopoly");
  }

  static ObjectNode internal(ObjectNode state) {
    return (ObjectNode) state.path("_monopoly");
  }

  static ObjectNode player(ObjectNode state, int seat) {
    return (ObjectNode) board(state).path("players").path(seat);
  }

  static ObjectNode tile(ObjectNode state, int id) {
    require(id >= 0 && id < 40, "地块编号越界");
    return (ObjectNode) board(state).path("tiles").path(id);
  }

  static int count(ObjectNode state) {
    require(state != null && state.path("monopoly").path("players").isArray(), "大富翁状态不完整");
    return state.path("monopoly").path("players").size();
  }

  static boolean alive(ObjectNode state, int seat) {
    return seat >= 0 && seat < count(state) && !player(state, seat).path("bankrupt").asBoolean();
  }

  static long cash(ObjectNode state, int seat) {
    return player(state, seat).path("cash").asLong();
  }

  /** 加减均检查溢出及负余额；银行付款只由状态机中的已校验债务入口调用。 */
  static void credit(ObjectNode state, int seat, long delta) {
    long value = Math.addExact(cash(state, seat), delta);
    require(value >= 0, "现金不足");
    player(state, seat).put("cash", value);
  }

  static long amount(ObjectNode action, String field) {
    JsonNode value = action.path(field);
    require(value.isIntegralNumber() && value.canConvertToLong(), "金额必须是整数分");
    long result = value.longValue();
    require(result >= 0 && result <= MAX_AMOUNT, "金额超出范围");
    return result;
  }

  static List<ObjectNode> group(ObjectNode state, ObjectNode property) {
    List<ObjectNode> result = new ArrayList<>();
    int group = property.path("group").asInt();
    if (group >= 0) {
      for (JsonNode candidate : board(state).path("tiles")) {
        if (candidate.path("group").asInt() == group) {
          result.add((ObjectNode) candidate);
        }
      }
    }
    return result;
  }

  static boolean monopoly(ObjectNode state, ObjectNode property, int seat) {
    List<ObjectNode> members = group(state, property);
    return !members.isEmpty() && members.stream().allMatch(t -> t.path("owner").asInt() == seat);
  }

  static boolean buildingsInGroup(ObjectNode state, ObjectNode property) {
    return group(state, property).stream().anyMatch(t -> t.path("level").asInt() > 0);
  }

  static boolean transferable(ObjectNode state, ObjectNode property, int seat) {
    return property.path("owner").asInt() == seat && !buildingsInGroup(state, property);
  }

  /** 目的地抵押免租；其他同组地块抵押不消除整组空地翻倍。 */
  static long rent(ObjectNode state, ObjectNode property, int dice, int multiplier) {
    if (property.path("mortgaged").asBoolean() || property.path("owner").asInt() < 0) {
      return 0;
    }
    int owner = property.path("owner").asInt();
    String kind = property.path("kind").asText();
    if ("STREET".equals(kind)) {
      int level = property.path("level").asInt();
      long rent = property.path("rents").path(level).asLong();
      return level == 0 && monopoly(state, property, owner) ? rent * 2 : rent;
    }
    int owned = 0;
    for (JsonNode other : board(state).path("tiles")) {
      if (other.path("kind").asText().equals(kind) && other.path("owner").asInt() == owner) {
        owned++;
      }
    }
    if ("STATION".equals(kind)) {
      return (2500L << (owned - 1)) * multiplier;
    }
    return dice * (multiplier == 10 || owned == 2 ? 1000L : 400L);
  }

  static boolean canBuild(ObjectNode state, int seat, ObjectNode property) {
    if (!monopoly(state, property, seat) || property.path("level").asInt() >= 5) {
      return false;
    }
    int level = property.path("level").asInt();
    return group(state, property).stream().allMatch(t -> !t.path("mortgaged").asBoolean()
        && t.path("level").asInt() >= level);
  }

  static boolean canSell(ObjectNode state, int seat, ObjectNode property) {
    int level = property.path("level").asInt();
    return property.path("owner").asInt() == seat && level > 0
        && (level < 5 || board(state).path("bankHouses").asInt() >= 4)
        && group(state, property).stream().allMatch(t -> t.path("level").asInt() <= level);
  }

  /** 单栋安装；竞拍价不改变未来售房使用的标准半价。 */
  static void build(ObjectNode state, int seat, int id, long price) {
    ObjectNode property = tile(state, id);
    require(canBuild(state, seat, property), "不符合均匀建造规则");
    int level = property.path("level").asInt();
    String stock = level == 4 ? "bankHotels" : "bankHouses";
    require(board(state).path(stock).asInt() > 0, "银行建筑库存不足");
    credit(state, seat, -price);
    stock(state, stock, -1);
    if (level == 4) {
      stock(state, "bankHouses", 4);
    }
    property.put("level", level + 1);
  }

  static void sell(ObjectNode state, int seat, int id, boolean wholeGroup) {
    ObjectNode property = tile(state, id);
    require(property.path("owner").asInt() == seat, "只能出售自有建筑");
    if (wholeGroup) {
      require(monopoly(state, property, seat) && buildingsInGroup(state, property), "该组没有建筑");
      for (ObjectNode member : group(state, property)) {
        liquidateBuildings(state, member, seat);
      }
    } else {
      require(canSell(state, seat, property), "不符合均匀拆售或酒店换房库存规则");
      int level = property.path("level").asInt();
      if (level == 5) {
        stock(state, "bankHotels", 1);
        stock(state, "bankHouses", -4);
      } else {
        stock(state, "bankHouses", 1);
      }
      property.put("level", level - 1);
      credit(state, seat, property.path("buildingCost").asLong() / 2);
    }
  }

  /** 整组清售及破产直接返还实物库存，不凭空生成酒店对应的四屋。 */
  static void liquidateBuildings(ObjectNode state, ObjectNode property, int seat) {
    int level = property.path("level").asInt();
    if (level > 0) {
      stock(state, level == 5 ? "bankHotels" : "bankHouses", level == 5 ? 1 : level);
      credit(state, seat, property.path("buildingCost").asLong() * level / 2);
      property.put("level", 0);
    }
  }

  static void stock(ObjectNode state, String name, int delta) {
    int value = board(state).path(name).asInt() + delta;
    require(value >= 0 && value <= ("bankHouses".equals(name) ? 32 : 12), "建筑库存不守恒");
    board(state).put(name, value);
  }

  /** 不含不可保证成交的交易收益，用于禁止持有足够抵押/拆售价值却主动逃债。 */
  static long liquidation(ObjectNode state, int seat) {
    long value = cash(state, seat);
    for (JsonNode property : board(state).path("tiles")) {
      if (property.path("owner").asInt() == seat) {
        value += property.path("buildingCost").asLong() * property.path("level").asInt() / 2;
        if (!property.path("mortgaged").asBoolean()) {
          value += property.path("mortgage").asLong();
        }
      }
    }
    return value;
  }

  static void mortgage(ObjectNode state, int seat, int id, boolean redeem) {
    ObjectNode property = tile(state, id);
    require(transferable(state, property, seat), "抵押操作要求整组无建筑且拥有地契");
    require(property.path("mortgaged").asBoolean() == redeem, "抵押状态不匹配");
    long principal = property.path("mortgage").asLong();
    credit(state, seat, redeem ? -(principal + principal / 10) : principal);
    property.put("mortgaged", !redeem);
  }

  /** 严格集合校验：卡牌与地契均不可重复，不能接受 Jackson 的字符串数值强转。 */
  static Set<Integer> propertyIds(JsonNode values) {
    require(values.isArray() && values.size() <= 28, "地产清单不合法");
    Set<Integer> result = new HashSet<>();
    for (JsonNode value : values) {
      require(value.isIntegralNumber() && value.canConvertToInt()
          && value.intValue() >= 0 && value.intValue() < 40 && result.add(value.intValue()),
          "地产清单存在重复或越界编号");
    }
    return result;
  }

  static Set<String> cardIds(JsonNode values) {
    require(values.isArray() && values.size() <= 2, "卡牌清单不合法");
    Set<String> result = new HashSet<>();
    for (JsonNode value : values) {
      require(value.isTextual() && JAIL_CARDS.contains(value.textValue())
          && result.add(value.textValue()), "出狱卡清单不合法");
    }
    return result;
  }

  static boolean contains(JsonNode values, String value) {
    for (JsonNode item : values) {
      if (item.asText().equals(value)) {
        return true;
      }
    }
    return false;
  }

  static void removeCard(ObjectNode state, int seat, String card) {
    ArrayNode cards = (ArrayNode) player(state, seat).path("jailCards");
    for (int i = 0; i < cards.size(); i++) {
      if (cards.path(i).asText().equals(card)) {
        cards.remove(i);
        return;
      }
    }
    throw new IllegalArgumentException("未持有该出狱卡");
  }

  /** 返回完全验算后的副本；调用方只在接受时报价整体替换，失败永不部分交割。 */
  static ObjectNode traded(ObjectNode state, ObjectNode trade) {
    int from = trade.path("from").asInt();
    int to = trade.path("to").asInt();
    require(alive(state, from) && alive(state, to) && from != to, "交易席位不合法");
    long give = amount(trade, "giveCash");
    long receive = amount(trade, "receiveCash");
    Set<Integer> giving = propertyIds(trade.path("giveProperties"));
    Set<Integer> receiving = propertyIds(trade.path("receiveProperties"));
    Set<Integer> redeem = propertyIds(trade.path("redeemProperties"));
    Set<String> giveCards = cardIds(trade.path("giveCards"));
    Set<String> receiveCards = cardIds(trade.path("receiveCards"));
    require(java.util.Collections.disjoint(giving, receiving)
        && java.util.Collections.disjoint(giveCards, receiveCards), "同一资产不能出现在交易双方清单");
    require(give + receive > 0 || !giving.isEmpty() || !receiving.isEmpty()
        || !giveCards.isEmpty() || !receiveCards.isEmpty(), "空交易没有意义");
    for (int id : redeem) {
      require((giving.contains(id) || receiving.contains(id))
          && tile(state, id).path("mortgaged").asBoolean(), "赎回清单必须属于本次抵押转让");
    }
    ObjectNode next = state.deepCopy();
    long fromFee = transferProperties(next, from, to, giving, redeem);
    long toFee = transferProperties(next, to, from, receiving, redeem);
    // 净额可使用对手本次支付的现金；双方转入费用在同一交割内分别扣除。
    long fromCash = Math.addExact(cash(state, from), receive - give - toFee);
    long toCash = Math.addExact(cash(state, to), give - receive - fromFee);
    require(fromCash >= 0 && toCash >= 0, "交易现金或抵押转入费用不足");
    player(next, from).put("cash", fromCash);
    player(next, to).put("cash", toCash);
    transferCards(next, from, to, giveCards);
    transferCards(next, to, from, receiveCards);
    JsonNode debt = board(state).path("debt");
    if (debt.isObject()) {
      int debtor = debt.path("debtor").asInt();
      require(cash(next, debtor) > cash(state, debtor)
          && liquidation(next, debtor) >= liquidation(state, debtor), "救援交易不得赠送资产逃债");
    }
    return next;
  }

  /** 返回接收者须支付的费用；所有权不改变挂牌抵押本金。 */
  private static long transferProperties(ObjectNode state, int from, int to, Set<Integer> ids,
      Set<Integer> redeem) {
    long fees = 0;
    for (int id : ids) {
      ObjectNode property = tile(state, id);
      require(transferable(state, property, from), "交易资产不属于出让者或整组有建筑");
      if (property.path("mortgaged").asBoolean()) {
        long principal = property.path("mortgage").asLong();
        fees += principal / 10 + (redeem.contains(id) ? principal : 0);
        if (redeem.contains(id)) {
          property.put("mortgaged", false);
        }
      }
      property.put("owner", to);
    }
    return fees;
  }

  private static void transferCards(ObjectNode state, int from, int to, Set<String> cards) {
    for (String card : cards) {
      removeCard(state, from, card);
      ((ArrayNode) player(state, to).path("jailCards")).add(card);
    }
  }
}
