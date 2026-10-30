package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.MonopolyEconomy.*;
import static com.qiluo.system.game.engine.MonopolyFlow.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;

/** 两组各十六张冻结卡表；洗牌、循环队列与被持有的出狱卡全部保存于完整 JSON。 */
final class MonopolyCards {
  private MonopolyCards() {}

  static void initialize(ObjectNode state, long seed) {
    for (String kind : List.of("CHANCE", "COMMUNITY")) {
      List<String> ids = new ArrayList<>();
      for (int i = 0; i < 16; i++) {
        ids.add(kind + (i == ("CHANCE".equals(kind) ? 9 : 15) ? "_JAIL" : "_" + i));
      }
      SplittableRandom random = new SplittableRandom(seed ^ ("CHANCE".equals(kind)
          ? 0x6a09e667f3bcc909L : 0xbb67ae8584caa73bL));
      for (int i = ids.size() - 1; i > 0; i--) {
        Collections.swap(ids, i, random.nextInt(i + 1));
      }
      ArrayNode deck = internal(state).putArray(kind);
      ids.forEach(deck::add);
    }
  }

  static void returnCard(ObjectNode state, String cardId) {
    require(JAIL_CARDS.contains(cardId), "出狱卡编号不合法");
    ((ArrayNode) internal(state).path(cardId.startsWith("CHANCE") ? "CHANCE" : "COMMUNITY"))
        .add(cardId);
  }

  static void draw(ObjectNode state, int seat, String kind) {
    ArrayNode deck = (ArrayNode) internal(state).path(kind);
    require(!deck.isEmpty(), "牌堆不能耗尽");
    String card = deck.remove(0).asText();
    effect(state, "CARD", "抽取" + ("CHANCE".equals(kind) ? "机会" : "社区") + "卡", seat)
        .put("cardId", card);
    if (JAIL_CARDS.contains(card)) {
      ((ArrayNode) player(state, seat).path("jailCards")).add(card);
      return;
    }
    deck.add(card);
    int id = Integer.parseInt(card.substring(kind.length() + 1));
    if ("CHANCE".equals(kind)) {
      chance(state, seat, id);
    } else {
      community(state, seat, id);
    }
  }

  private static void chance(ObjectNode state, int seat, int id) {
    switch (id) {
      case 0 -> advance(state, seat, 0, 1);
      case 1 -> advance(state, seat, 24, 1);
      case 2 -> advance(state, seat, 11, 1);
      case 3 -> advance(state, seat, 39, 1);
      case 4, 5 -> nearest(state, seat, "STATION", 2);
      case 6 -> nearest(state, seat, "UTILITY", 10);
      case 7 -> prepend(state, action("MOVE").put("seat", seat).put("steps", -3));
      case 8 -> jail(state, seat);
      case 10 -> reward(state, seat, 5000);
      case 11 -> repairs(state, seat, 2500, 10000);
      case 12 -> prepend(state, payment(seat, -1, 1500, "机会罚款"));
      case 13 -> advance(state, seat, 5, 1);
      case 14 -> everyone(state, seat, false, 5000);
      case 15 -> reward(state, seat, 15000);
      default -> throw new IllegalArgumentException("机会卡编号不合法");
    }
  }

  private static void community(ObjectNode state, int seat, int id) {
    switch (id) {
      case 0 -> advance(state, seat, 0, 1);
      case 1 -> reward(state, seat, 20000);
      case 2 -> reward(state, seat, 5000);
      case 3, 5, 8 -> reward(state, seat, 10000);
      case 4 -> reward(state, seat, 2000);
      case 6 -> reward(state, seat, 2500);
      case 7 -> reward(state, seat, 1000);
      case 9, 11 -> prepend(state, payment(seat, -1, 5000, "社区费用"));
      case 10 -> prepend(state, payment(seat, -1, 10000, "社区费用"));
      case 12 -> everyone(state, seat, true, 1000);
      case 13 -> repairs(state, seat, 4000, 11500);
      case 14 -> jail(state, seat);
      default -> throw new IllegalArgumentException("社区卡编号不合法");
    }
  }

  private static void reward(ObjectNode state, int seat, long amount) {
    credit(state, seat, amount);
    effect(state, "REWARD", "领取卡牌奖励", seat).put("amount", amount);
  }

  private static void advance(ObjectNode state, int seat, int target, int multiplier) {
    int steps = Math.floorMod(target - player(state, seat).path("position").asInt(), 40);
    prepend(state, action("MOVE").put("seat", seat).put("steps", steps == 0 ? 40 : steps)
        .put("multiplier", multiplier));
  }

  private static void nearest(ObjectNode state, int seat, String kind, int multiplier) {
    int position = player(state, seat).path("position").asInt();
    for (int i = 1; i <= 40; i++) {
      if (tile(state, (position + i) % 40).path("kind").asText().equals(kind)) {
        prepend(state, action("MOVE").put("seat", seat).put("steps", i).put("multiplier", multiplier));
        return;
      }
    }
  }

  private static void repairs(ObjectNode state, int seat, long houseCost, long hotelCost) {
    long amount = 0;
    for (JsonNode property : board(state).path("tiles")) {
      if (property.path("owner").asInt() == seat) {
        int level = property.path("level").asInt();
        amount += level == 5 ? hotelCost : level * houseCost;
      }
    }
    prepend(state, payment(seat, -1, amount, "建筑维修费"));
  }

  /** 任务本身保存双方席位，解释时再次确认存活，从而取消破产者未发生的收付款。 */
  private static void everyone(ObjectNode state, int seat, boolean collecting, long amount) {
    List<ObjectNode> tasks = new ArrayList<>();
    for (int i = 1; i < count(state); i++) {
      int other = (seat + i) % count(state);
      if (alive(state, other)) {
        tasks.add(payment(collecting ? other : seat, collecting ? seat : other, amount,
            collecting ? "社区逐席收款" : "机会逐席付款"));
      }
    }
    prepend(state, tasks.toArray(ObjectNode[]::new));
  }
}
