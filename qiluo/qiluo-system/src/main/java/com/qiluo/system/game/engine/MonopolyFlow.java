package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.finish;
import static com.qiluo.system.game.engine.EngineSupport.object;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.MonopolyEconomy.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * 可持久化的规则解释器。queue 的队首就是恢复栈顶；任何中断都先记录剩余工作再交接席位。
 *
 * <p>所有自动事件仅在本次 apply 内顺序解释，不跨请求保存 Java 对象、回调或随机数生成器。
 */
final class MonopolyFlow {
  private MonopolyFlow() {}

  static ArrayNode queue(ObjectNode state) {
    return (ArrayNode) internal(state).path("queue");
  }

  static void prepend(ObjectNode state, ObjectNode... tasks) {
    for (int i = tasks.length - 1; i >= 0; i--) {
      queue(state).insert(0, tasks[i]);
    }
  }

  static ObjectNode effect(ObjectNode state, String kind, String text, int seat) {
    ObjectNode effect = object().put("kind", kind).put("text", text);
    if (seat >= 0) {
      effect.put("seat", seat);
    }
    ((ArrayNode) board(state).path("effects")).add(effect);
    return effect;
  }

  static void decide(ObjectNode state, String phase, int seat) {
    state.put("phase", phase).put("turn", seat);
  }

  static ObjectNode payment(int from, int to, long amount, String reason) {
    return action("PAY").put("seat", from).put("creditor", to).put("amount", amount)
        .put("reason", reason);
  }

  /** 开始全体存活玩家的公开管理窗口；当前决策席位并不等于回合所有者。 */
  static void startTurn(ObjectNode state, int owner) {
    board(state).put("turnOwner", owner).put("doubles", 0).put("purchaseTile", -1);
    internal(state).put("extraRoll", false).put("windowIndex", 0)
        .put("tradeBudget", 0).put("managementBudget", 0);
    ArrayNode order = internal(state).putArray("windowSeats");
    for (int i = 0; i < count(state); i++) {
      int seat = (owner + i) % count(state);
      if (alive(state, seat)) {
        order.add(seat);
      }
    }
    internal(state).putArray("requests");
    decide(state, "MANAGEMENT", owner);
  }

  static void finishManagement(ObjectNode state) {
    int index = internal(state).path("windowIndex").asInt() + 1;
    JsonNode seats = internal(state).path("windowSeats");
    internal(state).put("tradeBudget", 0).put("managementBudget", 0);
    while (index < seats.size() && !alive(state, seats.path(index).asInt())) {
      index++;
    }
    internal(state).put("windowIndex", index);
    if (index < seats.size()) {
      decide(state, "MANAGEMENT", seats.path(index).asInt());
    } else {
      internal(state).put("windowIndex", -1);
      finishBuildRequests(state);
    }
  }

  /** 跳过无可建地块的玩家；有资格者可提交多栋意向，全部收集完才扣库存。 */
  static void finishBuildRequests(ObjectNode state) {
    int index = internal(state).path("windowIndex").asInt() + 1;
    JsonNode seats = internal(state).path("windowSeats");
    while (index < seats.size()) {
      int seat = seats.path(index).asInt();
      if (alive(state, seat) && hasBuildRequest(state, seat)) {
        internal(state).put("windowIndex", index);
        decide(state, "BUILD_REQUESTS", seat);
        return;
      }
      index++;
    }
    prepend(state, action("ALLOCATE"), action("READY_ROLL"));
    pump(state);
  }

  static boolean hasBuildRequest(ObjectNode state, int seat) {
    for (JsonNode property : board(state).path("tiles")) {
      if (canRequest(state, seat, property.path("id").asInt())) {
        return true;
      }
    }
    return false;
  }

  /** 以已提交的本席意向作虚拟均匀建造，避免同一栋被重复请求或超额预订。 */
  static boolean canRequest(ObjectNode state, int seat, int id) {
    ObjectNode virtual = state.deepCopy();
    long reserved = 0;
    for (JsonNode request : internal(state).path("requests")) {
      if (request.path("seat").asInt() == seat) {
        ObjectNode property = tile(virtual, request.path("propertyId").asInt());
        property.put("level", request.path("level").asInt());
        reserved += property.path("buildingCost").asLong();
      }
    }
    ObjectNode property = tile(virtual, id);
    return canBuild(virtual, seat, property)
        && cash(state, seat) >= reserved + property.path("buildingCost").asLong();
  }

  static void requestBuild(ObjectNode state, int seat, int id) {
    require(canRequest(state, seat, id), "建造意向不合法或现金不足");
    int level = tile(state, id).path("level").asInt();
    for (JsonNode request : internal(state).path("requests")) {
      if (request.path("propertyId").asInt() == id) {
        level = Math.max(level, request.path("level").asInt());
      }
    }
    ((ArrayNode) internal(state).path("requests")).add(object().put("seat", seat)
        .put("propertyId", id).put("level", level + 1));
    effect(state, "BUILD_REQUEST", "提交建造意向，等待全体分配", seat).put("propertyId", id);
  }

  /** 有争议的库存逐栋竞拍；酒店优先尝试以便返还可再分配房屋。 */
  private static void allocate(ObjectNode state) {
    ArrayNode requests = (ArrayNode) internal(state).path("requests");
    for (String kind : List.of("HOTEL", "HOUSE")) {
      int stock = board(state).path("HOTEL".equals(kind) ? "bankHotels" : "bankHouses").asInt();
      if (stock == 0) {
        continue;
      }
      List<ObjectNode> eligible = new ArrayList<>();
      int demand = 0;
      for (JsonNode node : requests) {
        ObjectNode request = (ObjectNode) node;
        int seat = request.path("seat").asInt();
        int id = request.path("propertyId").asInt();
        ObjectNode property = tile(state, id);
        boolean hotel = request.path("level").asInt() == 5;
        if (hotel != "HOTEL".equals(kind) || !alive(state, seat)) {
          continue;
        }
        demand++;
        if (canBuild(state, seat, property)
            && request.path("level").asInt() == property.path("level").asInt() + 1
            && cash(state, seat) >= 100) {
          eligible.add(request);
        }
      }
      if (eligible.isEmpty()) {
        continue;
      }
      Set<Integer> seats = new LinkedHashSet<>();
      eligible.forEach(r -> seats.add(r.path("seat").asInt()));
      if (demand > stock && seats.size() > 1) {
        prepend(state, action("ALLOCATE"));
        internal(state).set("auctionTargets", array());
        ArrayNode targets = (ArrayNode) internal(state).path("auctionTargets");
        for (int seat : seats) {
          targets.add(eligible.stream().filter(r -> r.path("seat").asInt() == seat)
              .findFirst().orElseThrow().deepCopy());
        }
        startAuction(state, kind, eligible.get(0).path("propertyId").asInt(), seats);
        return;
      }
      // 无竞争者按标价购买，不能以一元拍卖给自己打折。
      for (ObjectNode request : eligible) {
        int seat = request.path("seat").asInt();
        int id = request.path("propertyId").asInt();
        long cost = tile(state, id).path("buildingCost").asLong();
        if (cash(state, seat) >= cost) {
          build(state, seat, id, cost);
          effect(state, "BUILD", "按标价建造", seat).put("propertyId", id).put("amount", cost);
          removeRequest(state, id, request.path("level").asInt());
          prepend(state, action("ALLOCATE"));
          return;
        }
      }
    }
    requests.removeAll();
  }

  static void removeRequest(ObjectNode state, int id, int level) {
    ArrayNode requests = (ArrayNode) internal(state).path("requests");
    for (int i = 0; i < requests.size(); i++) {
      if (requests.path(i).path("propertyId").asInt() == id
          && requests.path(i).path("level").asInt() == level) {
        requests.remove(i);
        return;
      }
    }
  }

  static Set<Integer> livingSeats(ObjectNode state, int start) {
    Set<Integer> result = new LinkedHashSet<>();
    for (int i = 0; i < count(state); i++) {
      int seat = (start + i) % count(state);
      if (alive(state, seat)) {
        result.add(seat);
      }
    }
    return result;
  }

  static void startAuction(ObjectNode state, String kind, int id, Set<Integer> seats) {
    ObjectNode auction = object().put("kind", kind).put("propertyId", id)
        .put("highestBid", 0L).put("highestSeat", -1);
    ArrayNode active = auction.putArray("activeSeats");
    seats.forEach(active::add);
    board(state).set("auction", auction);
    board(state).put("purchaseTile", -1);
    require(!seats.isEmpty(), "拍卖缺少存活席位");
    decide(state, "AUCTION", seats.iterator().next());
    effect(state, "AUCTION_START", "开始公开拍卖", -1).put("propertyId", id);
  }

  /** 最高报价者跳过，退出者不可重入；最后一个对手退出后在当前动作原子交割。 */
  static void auctionAction(ObjectNode state, int seat, boolean withdraw, long bid) {
    ObjectNode auction = (ObjectNode) board(state).path("auction");
    ArrayNode active = (ArrayNode) auction.path("activeSeats");
    if (withdraw) {
      for (int i = 0; i < active.size(); i++) {
        if (active.path(i).asInt() == seat) {
          active.remove(i);
          break;
        }
      }
    } else {
      require(bid > auction.path("highestBid").asLong() && bid % 100 == 0
          && bid <= cash(state, seat), "报价须为整币、超过最高价且不超过现金");
      auction.put("highestBid", bid).put("highestSeat", seat);
      if (!"PROPERTY".equals(auction.path("kind").asText())) {
        auction.put("propertyId", auctionTarget(state, seat).path("propertyId").asInt());
      }
    }
    effect(state, withdraw ? "AUCTION_WITHDRAW" : "AUCTION_BID", withdraw ? "退出拍卖" : "竞拍出价",
        seat).put("amount", bid).put("propertyId", auction.path("propertyId").asInt());
    int winner = auction.path("highestSeat").asInt();
    if (active.isEmpty() || (active.size() == 1 && active.path(0).asInt() == winner)) {
      if (winner >= 0) {
        int id = auction.path("propertyId").asInt();
        long price = auction.path("highestBid").asLong();
        if ("PROPERTY".equals(auction.path("kind").asText())) {
          credit(state, winner, -price);
          tile(state, id).put("owner", winner);
        } else {
          build(state, winner, id, price);
          removeRequest(state, id, tile(state, id).path("level").asInt());
        }
        effect(state, "AUCTION_SOLD", "拍卖交割", winner).put("amount", price).put("propertyId", id);
      } else if (!"PROPERTY".equals(auction.path("kind").asText())) {
        // 全员退出该库存的竞争，取消相应意向，避免自动再次开启同一场无报价拍卖。
        Set<Integer> cancelled = new LinkedHashSet<>();
        for (JsonNode target : internal(state).path("auctionTargets")) {
          cancelled.add(target.path("seat").asInt());
        }
        ArrayNode requests = (ArrayNode) internal(state).path("requests");
        for (int i = requests.size() - 1; i >= 0; i--) {
          if (cancelled.contains(requests.path(i).path("seat").asInt())) {
            requests.remove(i);
          }
        }
      }
      board(state).remove("auction");
      internal(state).remove("auctionTargets");
      pump(state);
      return;
    }
    for (int distance = 1; distance <= count(state); distance++) {
      int next = (seat + distance) % count(state);
      if (next != winner && containsSeat(active, next)) {
        decide(state, "AUCTION", next);
        return;
      }
    }
    throw new IllegalArgumentException("拍卖缺少下一个有效席位");
  }

  static boolean containsSeat(JsonNode seats, int seat) {
    for (JsonNode node : seats) {
      if (node.asInt() == seat) {
        return true;
      }
    }
    return false;
  }

  static ObjectNode auctionTarget(ObjectNode state, int seat) {
    for (JsonNode target : internal(state).path("auctionTargets")) {
      if (target.path("seat").asInt() == seat) {
        return (ObjectNode) target;
      }
    }
    throw new IllegalArgumentException("缺少建筑竞拍意向");
  }

  /** 一次随机事件产生双骰，额外租金骰也递增同一个已保存序号。 */
  static int[] dice(ObjectNode state, int seat, boolean rentOnly) {
    ObjectNode hidden = internal(state);
    require(hidden.path("seed").isIntegralNumber() && hidden.path("randomIndex").isIntegralNumber(),
        "缺少服务端随机状态");
    long index = hidden.path("randomIndex").asLong();
    require(index >= 0 && index < Long.MAX_VALUE, "随机事件序号越界");
    SplittableRandom random = new SplittableRandom(hidden.path("seed").asLong() + index);
    int[] dice = {random.nextInt(1, 7), random.nextInt(1, 7)};
    hidden.put("randomIndex", index + 1);
    ArrayNode values = array().add(dice[0]).add(dice[1]);
    if (!rentOnly) {
      board(state).set("dice", values.deepCopy());
    }
    effect(state, rentOnly ? "RENT_DICE" : "DICE", rentOnly ? "公用事业计租骰" : "掷双骰", seat)
        .set("dice", values);
    return dice;
  }

  static void roll(ObjectNode state, int seat) {
    boolean jailed = player(state, seat).path("jailTurns").asInt() >= 0;
    int[] dice = dice(state, seat, false);
    boolean doubles = dice[0] == dice[1];
    int total = dice[0] + dice[1];
    internal(state).put("extraRoll", false);
    if (jailed) {
      int tries = player(state, seat).path("jailTurns").asInt();
      if (doubles) {
        player(state, seat).put("jailTurns", -1);
        prepend(state, action("MOVE").put("seat", seat).put("steps", total), action("END"));
      } else if (tries == 2) {
        prepend(state, payment(seat, -1, 5000, "第三次出狱罚金"),
            action("JAIL_RELEASE").put("seat", seat),
            action("MOVE").put("seat", seat).put("steps", total), action("END"));
      } else {
        player(state, seat).put("jailTurns", tries + 1);
        prepend(state, action("END"));
      }
    } else {
      int streak = doubles ? board(state).path("doubles").asInt() + 1 : 0;
      board(state).put("doubles", streak);
      if (streak == 3) {
        jail(state, seat);
        prepend(state, action("END"));
      } else {
        internal(state).put("extraRoll", doubles);
        prepend(state, action("MOVE").put("seat", seat).put("steps", total), action("END"));
      }
    }
    pump(state);
  }

  static void jail(ObjectNode state, int seat) {
    int from = player(state, seat).path("position").asInt();
    player(state, seat).put("position", 10).put("jailTurns", 0);
    board(state).put("doubles", 0);
    internal(state).put("extraRoll", false);
    effect(state, "JAIL", "前往监狱，不领取工资", seat).put("from", from).put("to", 10);
  }

  private static void move(ObjectNode state, ObjectNode task) {
    int seat = task.path("seat").asInt();
    int from = player(state, seat).path("position").asInt();
    int steps = task.path("steps").asInt();
    int to = Math.floorMod(from + steps, 40);
    if (steps > 0 && from + steps >= 40) {
      credit(state, seat, 20000L);
      effect(state, "SALARY", "经过出发港领取工资", seat).put("amount", 20000L);
    }
    player(state, seat).put("position", to);
    effect(state, "MOVE", steps < 0 ? "后退移动" : "沿路线移动", seat).put("from", from).put("to", to);
    prepend(state, action("LAND").put("seat", seat).put("multiplier", task.path("multiplier").asInt(1)));
  }

  private static void land(ObjectNode state, ObjectNode task) {
    int seat = task.path("seat").asInt();
    int id = player(state, seat).path("position").asInt();
    ObjectNode property = tile(state, id);
    String kind = property.path("kind").asText();
    if (property.path("price").asLong() > 0) {
      int owner = property.path("owner").asInt();
      if (owner < 0) {
        board(state).put("purchaseTile", id);
        decide(state, "PURCHASE", seat);
      } else if (owner != seat && !property.path("mortgaged").asBoolean()) {
        int multiplier = task.path("multiplier").asInt(1);
        int total;
        if ("UTILITY".equals(kind) && multiplier == 10) {
          int[] dice = dice(state, seat, true);
          total = dice[0] + dice[1];
        } else {
          total = board(state).path("dice").path(0).asInt()
              + board(state).path("dice").path(1).asInt();
        }
        prepend(state, payment(seat, owner, rent(state, property, total, multiplier), "地产租金"));
      }
    } else {
      switch (kind) {
        case "GO_TO_JAIL" -> jail(state, seat);
        case "TAX" -> prepend(state, payment(seat, -1, id == 4 ? 20000L : 10000L, "固定税款"));
        case "CHANCE", "COMMUNITY" -> MonopolyCards.draw(state, seat, kind);
        default -> { /* 出发港、探访监狱和免费停车不产生额外结算。 */ }
      }
    }
  }

  /** 现金足够自动付款；救援暂停时不扣部分款，不丢失剩余多人收付款队列。 */
  private static void pay(ObjectNode state, ObjectNode task) {
    int debtor = task.path("seat").asInt();
    int creditor = task.path("creditor").asInt();
    long amount = task.path("amount").asLong();
    if (!alive(state, debtor) || (creditor >= 0 && !alive(state, creditor)) || amount == 0) {
      return;
    }
    if (cash(state, debtor) < amount) {
      board(state).set("debt", object().put("debtor", debtor).put("creditor", creditor)
          .put("amount", amount).put("reason", task.path("reason").asText()));
      internal(state).put("tradeBudget", 0);
      decide(state, "DEBT", debtor);
      effect(state, "DEBT", "现金不足，进入债务救援", debtor).put("amount", amount).put("to", creditor);
      return;
    }
    credit(state, debtor, -amount);
    if (creditor >= 0) {
      credit(state, creditor, amount);
    }
    effect(state, "PAYMENT", task.path("reason").asText(), debtor)
        .put("from", debtor).put("to", creditor).put("amount", amount);
  }

  static void settleDebt(ObjectNode state) {
    JsonNode debt = board(state).path("debt");
    if (debt.isObject() && cash(state, debt.path("debtor").asInt()) >= debt.path("amount").asLong()) {
      ObjectNode payment = payment(debt.path("debtor").asInt(), debt.path("creditor").asInt(),
          debt.path("amount").asLong(), debt.path("reason").asText());
      board(state).remove("debt");
      prepend(state, payment);
      pump(state);
    }
  }

  /** 先变现建筑再转移遗产；继承费与银行拍卖置于原始 continuation 之前。 */
  static void bankrupt(ObjectNode state, int seat) {
    JsonNode debt = board(state).path("debt");
    require(debt.isObject() && debt.path("debtor").asInt() == seat
        && liquidation(state, seat) < debt.path("amount").asLong(), "仍可清偿债务，不得宣告破产");
    int creditor = debt.path("creditor").asInt();
    board(state).remove("debt");
    List<ObjectNode> inherited = new ArrayList<>();
    for (JsonNode node : board(state).path("tiles")) {
      ObjectNode property = (ObjectNode) node;
      if (property.path("owner").asInt() != seat) {
        continue;
      }
      liquidateBuildings(state, property, seat);
      property.put("owner", creditor);
      int id = property.path("id").asInt();
      if (creditor < 0) {
        property.put("mortgaged", false);
        inherited.add(action("BANK_AUCTION").put("propertyId", id));
      } else if (property.path("mortgaged").asBoolean()) {
        inherited.add(action("TRANSFER").put("seat", creditor).put("propertyId", id));
      }
    }
    ArrayNode cards = (ArrayNode) player(state, seat).path("jailCards");
    for (JsonNode card : cards) {
      if (creditor < 0) {
        MonopolyCards.returnCard(state, card.asText());
      } else {
        ((ArrayNode) player(state, creditor).path("jailCards")).add(card.asText());
      }
    }
    cards.removeAll();
    if (creditor >= 0) {
      credit(state, creditor, cash(state, seat));
    }
    player(state, seat).put("cash", 0L).put("bankrupt", true);
    effect(state, "BANKRUPTCY", "破产资产清算", seat).put("to", creditor);
    prepend(state, inherited.toArray(ObjectNode[]::new));
    pump(state);
  }

  /** 解释直到下一人工/AI决策；外部永远不会获得 RESOLVING 中间阶段。 */
  static void pump(ObjectNode state) {
    state.put("phase", "RESOLVING");
    while ("RESOLVING".equals(state.path("phase").asText())) {
      if (queue(state).isEmpty()) {
        endTurn(state);
        return;
      }
      ObjectNode task = (ObjectNode) queue(state).remove(0);
      String type = task.path("type").asText();
      if (task.has("seat") && !alive(state, task.path("seat").asInt())) {
        continue;
      }
      switch (type) {
        case "PAY" -> pay(state, task);
        case "MOVE" -> move(state, task);
        case "LAND" -> land(state, task);
        case "JAIL_RELEASE" -> player(state, task.path("seat").asInt()).put("jailTurns", -1);
        case "END" -> endTurn(state);
        case "READY_ROLL" -> readyRoll(state);
        case "ALLOCATE" -> allocate(state);
        case "RESUME" -> {
          String phase = task.path("phase").asText();
          decide(state, phase, task.path("seat").asInt());
          if ("DEBT".equals(phase)) {
            settleDebt(state);
          }
        }
        case "BANK_AUCTION" -> startAuction(state, "PROPERTY", task.path("propertyId").asInt(),
            livingSeats(state, (board(state).path("turnOwner").asInt() + 1) % count(state)));
        case "TRANSFER" -> {
          int seat = task.path("seat").asInt();
          int id = task.path("propertyId").asInt();
          if (tile(state, id).path("owner").asInt() == seat && tile(state, id).path("mortgaged").asBoolean()) {
            internal(state).put("transferProperty", id);
            decide(state, "TRANSFER", seat);
          }
        }
        default -> throw new IllegalArgumentException("未知规则续接任务：" + type);
      }
    }
  }

  private static boolean terminal(ObjectNode state) {
    Set<Integer> living = livingSeats(state, 0);
    if (living.size() <= 1 && queue(state).isEmpty()) {
      finish(state, living.isEmpty() ? -1 : living.iterator().next());
      effect(state, "FINISHED", "全部清算完成，对局结束", -1);
      return true;
    }
    return false;
  }

  private static void readyRoll(ObjectNode state) {
    if (terminal(state)) {
      return;
    }
    int owner = board(state).path("turnOwner").asInt();
    if (!alive(state, owner)) {
      endTurn(state);
    } else {
      decide(state, player(state, owner).path("jailTurns").asInt() >= 0 ? "JAIL" : "ROLL", owner);
    }
  }

  private static void endTurn(ObjectNode state) {
    if (terminal(state)) {
      return;
    }
    int owner = board(state).path("turnOwner").asInt();
    if (alive(state, owner) && internal(state).path("extraRoll").asBoolean()
        && player(state, owner).path("jailTurns").asInt() < 0) {
      internal(state).put("extraRoll", false);
      decide(state, "ROLL", owner);
      return;
    }
    for (int i = 1; i <= count(state); i++) {
      int next = (owner + i) % count(state);
      if (alive(state, next)) {
        if (next <= owner) {
          board(state).put("round", board(state).path("round").asInt() + 1);
        }
        startTurn(state, next);
        return;
      }
    }
    finish(state, -1);
  }
}
