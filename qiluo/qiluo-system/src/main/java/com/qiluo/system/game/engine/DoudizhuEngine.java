package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.active;
import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.base;
import static com.qiluo.system.game.engine.EngineSupport.difficulty;
import static com.qiluo.system.game.engine.EngineSupport.fields;
import static com.qiluo.system.game.engine.EngineSupport.finish;
import static com.qiluo.system.game.engine.EngineSupport.first;
import static com.qiluo.system.game.engine.EngineSupport.integer;
import static com.qiluo.system.game.engine.EngineSupport.projection;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.EngineSupport.seat;
import static com.qiluo.system.game.engine.EngineSupport.turn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * 经典三人斗地主纯状态机：叫分、重新发牌、轮流出牌及阵营结算。
 *
 * <p>seed、dealIndex、bidsMade、highestSeat、playCounts 为服务端恢复用私有字段。
 * multiplier 包含底分、炸弹／王炸及春天倍数，winner 为实际出完牌的席位；
 * winner 等于 landlord 时地主胜，否则两名农民共同获胜。
 */
public final class DoudizhuEngine implements GameEngine {

  @Override
  public String type() {
    return "DOUDIZHU";
  }

  @Override
  public ObjectNode initial(int playerCount, long seed) {
    require(playerCount == 3, "斗地主必须为三人");
    return deal(seed, 0);
  }

  @Override
  public List<ObjectNode> legalActions(ObjectNode state, int seat) {
    seat(state, type(), seat, 3);
    if (!active(state, seat)) {
      return new ArrayList<>();
    }
    if ("BID".equals(state.path("phase").asText())) {
      List<ObjectNode> actions = new ArrayList<>();
      actions.add(action("BID").put("score", 0));
      for (int score = state.path("highestBid").asInt() + 1; score <= 3; score++) {
        actions.add(action("BID").put("score", score));
      }
      return actions;
    }
    if (!"PLAY".equals(state.path("phase").asText())) {
      return new ArrayList<>();
    }
    List<Integer> hand = DoudizhuCards.read(state.path("hands").path(seat));
    DoudizhuCards.Shape previous = previous(state);
    List<ObjectNode> result = DoudizhuCards.moves(hand, previous);
    if (previous != null) {
      result.add(action("PASS"));
    }
    return result;
  }

  @Override
  public ObjectNode apply(ObjectNode state, int seat, ObjectNode action) {
    require(state != null, "局面不能为空");
    ObjectNode next = state.deepCopy();
    turn(next, type(), seat, 3);
    if ("BID".equals(next.path("phase").asText())) {
      fields(action, "BID", "score");
      return bid(next, seat, integer(action, "score", 0, 3));
    }
    require("PLAY".equals(next.path("phase").asText()), "当前阶段不能出牌");
    require(action != null, "动作不能为空");
    if ("PASS".equals(action.path("type").asText())) {
      fields(action, "PASS");
      pass(next, seat);
    } else {
      fields(action, "PLAY", "cards");
      play(next, seat, DoudizhuCards.read(action.get("cards")));
    }
    return next;
  }

  @Override
  public ObjectNode view(ObjectNode state, int seat) {
    seat(state, type(), seat, 3);
    ObjectNode result =
        projection(state, "handCounts", "landlord", "highestBid", "lastCards",
            "lastSeat", "passes", "multiplier");
    ArrayNode hands = result.putArray("hands");
    for (int other = 0; other < 3; other++) {
      // 不读取其他席位牌面，连终局投影也保持同一隐私边界。
      hands.add(other == seat ? state.path("hands").path(seat).deepCopy() : array());
    }
    if (state.path("landlord").asInt(-1) >= 0) {
      result.set("bottom", state.path("bottom").deepCopy());
    } else {
      result.putArray("bottom");
    }
    return result;
  }

  @Override
  public ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty) {
    ObjectNode visible = view(state, seat);
    List<ObjectNode> actions = legalActions(visible, seat);
    ObjectNode best = first(actions);
    List<Integer> hand = DoudizhuCards.read(visible.path("hands").path(seat));
    int level = difficulty(difficulty);
    boolean aggressive =
        personality != null
            && (personality.contains("激进")
                || personality.toUpperCase(Locale.ROOT).contains("AGGRESSIVE"));
    if ("BID".equals(visible.path("phase").asText())) {
      int strength = 0;
      int[] counts = DoudizhuCards.counts(hand);
      for (int rank = 3; rank <= 17; rank++) {
        strength += counts[rank] == 4 ? 5 : 0;
        strength += rank >= 15 ? counts[rank] * (rank - 13) : 0;
      }
      int desired = Math.min(3, Math.max(0, (strength + (aggressive ? 3 : 0) - 3) / 4));
      for (ObjectNode candidate : actions) {
        if (candidate.path("score").asInt() <= desired) {
          best = candidate;
        }
      }
      return best;
    }
    int landlord = visible.path("landlord").asInt();
    int lastSeat = visible.path("lastSeat").asInt(-1);
    boolean partnerLeading =
        lastSeat >= 0 && lastSeat != seat && seat != landlord
            && lastSeat != landlord && !visible.path("lastCards").isEmpty();
    int danger = 20;
    for (int other = 0; other < 3; other++) {
      if (other != seat && (seat == landlord || other == landlord)) {
        danger = Math.min(danger, visible.path("handCounts").path(other).asInt(20));
      }
    }
    long bestScore = Long.MIN_VALUE;
    for (ObjectNode candidate : actions) {
      if ("PASS".equals(candidate.path("type").asText())) {
        long passScore = partnerLeading ? 100_000 : -100_000;
        if (passScore > bestScore) {
          bestScore = passScore;
          best = candidate;
        }
        continue;
      }
      List<Integer> cards = DoudizhuCards.read(candidate.path("cards"));
      if (cards.size() == hand.size()) {
        return candidate;
      }
      DoudizhuCards.Shape shape = DoudizhuCards.classify(cards);
      List<Integer> remaining = new ArrayList<>(hand);
      remaining.removeAll(cards);
      long score = cards.size() * 60L - shape.main() * 2L;
      if (level >= 2) {
        score -= DoudizhuCards.estimatedTurns(remaining) * (30L + level * 10L);
      }
      if (shape.bomb()) {
        score -= aggressive ? 50 : 180;
      }
      if (danger <= 2) {
        // 对手报单／报双时优先管住大牌，但绝不查询其具体手牌。
        score += shape.main() * 15L + (cards.size() > danger ? 100 : 0);
      }
      if (score > bestScore) {
        bestScore = score;
        best = candidate;
      }
    }
    return best;
  }

  private static ObjectNode deal(long seed, long dealIndex) {
    ObjectNode state = base("DOUDIZHU", "BID");
    state.put("seed", seed)
        .put("dealIndex", dealIndex)
        .put("bidsMade", 0)
        .put("highestSeat", -1)
        .put("landlord", -1)
        .put("highestBid", 0)
        .put("lastSeat", -1)
        .put("passes", 0)
        .put("multiplier", 1)
        .put("turn", (int) (dealIndex % 3));
    int[] deck = new int[54];
    for (int i = 0; i < deck.length; i++) {
      deck[i] = i;
    }
    SplittableRandom random = new SplittableRandom(seed + dealIndex);
    for (int i = deck.length - 1; i > 0; i--) {
      int j = random.nextInt(i + 1);
      int saved = deck[i];
      deck[i] = deck[j];
      deck[j] = saved;
    }
    ArrayNode hands = state.putArray("hands");
    for (int seat = 0; seat < 3; seat++) {
      List<Integer> cards = new ArrayList<>();
      for (int i = seat * 17; i < (seat + 1) * 17; i++) {
        cards.add(deck[i]);
      }
      cards.sort(Integer::compareTo);
      ArrayNode hand = hands.addArray();
      cards.forEach(hand::add);
    }
    state.putArray("bottom").add(deck[51]).add(deck[52]).add(deck[53]);
    state.putArray("handCounts").add(17).add(17).add(17);
    state.putArray("playCounts").add(0).add(0).add(0);
    state.putArray("lastCards");
    return state;
  }

  private static ObjectNode bid(ObjectNode state, int seat, int score) {
    require(score == 0 || score > state.path("highestBid").asInt(), "叫分必须高于当前最高分");
    if (score > 0) {
      state.put("highestBid", score).put("highestSeat", seat);
    }
    int bids = state.path("bidsMade").asInt() + 1;
    state.put("bidsMade", bids);
    if (score == 3 || bids == 3) {
      if (state.path("highestBid").asInt() == 0) {
        long dealIndex = state.path("dealIndex").asLong();
        require(dealIndex >= 0 && dealIndex < Long.MAX_VALUE, "发牌序号不合法");
        return deal(state.path("seed").asLong(), dealIndex + 1);
      }
      int landlord = state.path("highestSeat").asInt();
      state.put("landlord", landlord)
          .put("turn", landlord)
          .put("phase", "PLAY")
          .put("multiplier", state.path("highestBid").asInt());
      List<Integer> cards = DoudizhuCards.read(state.path("hands").path(landlord));
      for (JsonNode card : state.path("bottom")) {
        cards.add(card.asInt());
      }
      cards.sort(Integer::compareTo);
      ArrayNode hand = array();
      cards.forEach(hand::add);
      ((ArrayNode) state.path("hands")).set(landlord, hand);
      ((ArrayNode) state.path("handCounts")).set(landlord, array().numberNode(20));
    } else {
      state.put("turn", (seat + 1) % 3);
    }
    return state;
  }

  private static DoudizhuCards.Shape previous(ObjectNode state) {
    if (state.path("lastCards").isEmpty()) {
      return null;
    }
    DoudizhuCards.Shape result =
        DoudizhuCards.classify(DoudizhuCards.read(state.path("lastCards")));
    require(result != null, "上一手牌型不合法");
    return result;
  }

  private static void pass(ObjectNode state, int seat) {
    require(previous(state) != null && state.path("lastSeat").asInt() != seat, "领出时不能不出");
    int passes = state.path("passes").asInt() + 1;
    if (passes == 2) {
      state.put("turn", state.path("lastSeat").asInt()).put("passes", 0).put("lastSeat", -1);
      state.putArray("lastCards");
    } else {
      state.put("passes", passes).put("turn", (seat + 1) % 3);
    }
  }

  private static void play(ObjectNode state, int seat, List<Integer> cards) {
    List<Integer> hand = DoudizhuCards.read(state.path("hands").path(seat));
    require(hand.containsAll(cards), "不能打出不属于自己的牌");
    DoudizhuCards.Shape shape = DoudizhuCards.classify(cards);
    require(shape != null, "出牌牌型不合法");
    require(shape.beats(previous(state)), "出牌不能压过上一手");
    hand.removeAll(cards);
    ArrayNode remaining = array();
    hand.forEach(remaining::add);
    ((ArrayNode) state.path("hands")).set(seat, remaining);
    ((ArrayNode) state.path("handCounts")).set(seat, array().numberNode(hand.size()));
    ArrayNode last = state.putArray("lastCards");
    cards.forEach(last::add);
    state.put("lastSeat", seat).put("passes", 0);
    ArrayNode counts = (ArrayNode) state.path("playCounts");
    counts.set(seat, array().numberNode(counts.path(seat).asInt() + 1));
    if (shape.bomb()) {
      state.put("multiplier", state.path("multiplier").asInt() * 2);
    }
    if (hand.isEmpty()) {
      int landlord = state.path("landlord").asInt();
      boolean spring =
          seat == landlord
              ? counts.path((landlord + 1) % 3).asInt() == 0
                  && counts.path((landlord + 2) % 3).asInt() == 0
              : counts.path(landlord).asInt() == 1;
      if (spring) {
        state.put("multiplier", state.path("multiplier").asInt() * 2);
      }
      finish(state, seat);
    } else {
      state.put("turn", (seat + 1) % 3);
    }
  }

  /** 地主胜则地主 WIN、两名农民共 LOSS；农民胜则两名农民共 WIN、地主 LOSS。 */
  @Override
  public Map<Integer, String> outcomes(ObjectNode state, int seats) {
    int landlord = state.path("landlord").asInt(-1);
    int winner = state.path("winner").asInt(-1);
    Map<Integer, String> result = new LinkedHashMap<>();
    for (int seat = 0; seat < seats; seat++) {
      boolean landlordSide = seat == landlord;
      boolean won = winner == landlord ? landlordSide : !landlordSide && winner >= 0;
      result.put(seat, won ? "WIN" : "LOSS");
    }
    return result;
  }

  /** 地主与农民是两个阵营；同阵营的两名农民之间不转移积分。 */
  @Override
  public List<String> sides(ObjectNode state, int seats) {
    int landlord = state.path("landlord").asInt(-1);
    List<String> result = new ArrayList<>(seats);
    for (int seat = 0; seat < seats; seat++) {
      result.add(seat == landlord ? "LANDLORD" : "FARMER");
    }
    return result;
  }
}
