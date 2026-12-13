package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.api.MultiplayerMatchService;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Player;
import com.qiluo.system.game.domain.GameRows.RatingLog;
import com.qiluo.system.game.domain.GameRows.Stats;
import com.qiluo.system.game.engine.GameEngine;
import com.qiluo.system.game.engine.GameEngines;
import com.qiluo.system.game.mapper.MatchPlayerMapper;
import com.qiluo.system.game.service.MatchStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * 终局结算：与终态同事务写参与者结果、积分流水、玩家统计与同对手日计数，并删除房间。
 *
 * <p>调用约定：调用方必须已持有对局行锁，且对局刚从 `PLAYING` 进入终态（`store.apply` 或
 * {@link #end} 的 `store.save`）。一局只结算一次的凭证是 `game_match_player` 的
 * `UNIQUE(match_id,user_id)` 与 `game_rating_log` 的同一唯一键，再加状态守卫；重复触发只会
 * 静默返回或 409，绝不二次加分。
 *
 * <p>锁序：对局行 → 统计行（按 user_id 升序）→ 房间行。模型调用不在这里发生，多人局不扣额度。
 */
@Service
public class MatchSettlement {
  /** 作废终局：不计分，但照常写参与者结果与流水。 */
  private static final Set<String> VOID = Set.of("ALL_OFFLINE", "MUTUAL_OFFLINE", "IDLE_TIMEOUT");

  private final MatchPlayerMapper players;
  private final MatchStore store;
  private final MultiplayerMatchService multiplayer;
  private final MatchRules rules;
  private final MatchSessionService sessions;

  public MatchSettlement(MatchPlayerMapper players, MatchStore store,
      MultiplayerMatchService multiplayer, MatchRules rules, MatchSessionService sessions) {
    this.players = players;
    this.store = store;
    this.multiplayer = multiplayer;
    this.rules = rules;
    this.sessions = sessions;
  }

  /** 走子入口：动作落库后若已终局，在同一事务内结算。 */
  public void apply(Match row, int seat, ObjectNode action, String source, String command,
      ObjectNode diagnostics) {
    store.apply(row, seat, action, command, source, diagnostics);
    if ("FINISHED".equals(row.status)) {
      ObjectNode payload = read(row.payload);
      int seats = payload.path("seats").size();
      Map<Integer, String> outcomes = GameEngines.get(row.gameType).outcomes(store.state(row), seats);
      Map<Integer, String> reasons = new LinkedHashMap<>();
      outcomes.keySet().forEach(item -> reasons.put(item, "NORMAL"));
      settle(row, "NORMAL", outcomes, reasons, Set.of());
    }
  }

  /**
   * 非走子终局：放弃、退出、掉线裁决、累计超时与过期收尾。先把终态与展示文案持久化，再结算。
   *
   * @param status      FINISHED（裁决结束）或 ABANDONED（放弃/无走子超时）
   * @param matchReason 对局级原因码，写入 `payload.endReason`
   * @param outcomes    逐席位主结果；为 null 时由引擎状态推导
   * @param reasons     逐席位原因码；为 null 时全部取 `matchReason`
   * @param leftEarly   中途离场的席位
   */
  public void end(Match row, String status, String matchReason, Map<Integer, String> outcomes,
      Map<Integer, String> reasons, Set<Integer> leftEarly) {
    require("PLAYING".equals(row.status), 409, "对局已经结束");
    ObjectNode payload = read(row.payload);
    int seats = payload.path("seats").size();
    Map<Integer, String> finalOutcomes = outcomes == null
        ? GameEngines.get(row.gameType).outcomes(store.state(row), seats) : outcomes;
    Map<Integer, String> finalReasons = reasons == null ? new LinkedHashMap<>()
        : new LinkedHashMap<>(reasons);
    if (finalReasons.isEmpty()) {
      finalOutcomes.keySet().forEach(seat -> finalReasons.put(seat, matchReason));
    }
    payload.put("endReason", matchReason);
    if (payload.path("result").asText("").isBlank() || !"NORMAL".equals(matchReason)) {
      payload.put("result", display(matchReason));
    }
    if (!MatchPlayers.multi(payload)) {
      payload.put("outcome", finalOutcomes.getOrDefault(payload.path("humanSeat").asInt(),
          "UNFINISHED"));
    }
    row.status = status;
    store.save(row, payload, "@end-" + matchReason.toLowerCase(java.util.Locale.ROOT), null);
    settle(row, matchReason, finalOutcomes, finalReasons, leftEarly == null ? Set.of() : leftEarly);
  }

  private void settle(Match row, String matchReason, Map<Integer, String> outcomes,
      Map<Integer, String> reasons, Set<Integer> leftEarly) {
    if ("ADVENTURE".equals(row.gameType)) {
      return;
    }
    ObjectNode payload = read(row.payload);
    boolean multi = MatchPlayers.multi(payload);
    List<MatchPlayers.Human> humans = humans(row, payload);
    if (humans.isEmpty()) {
      return;
    }
    // 1 人 + AI 补位的联机房按单人练习：账本照写 SINGLE_HUMAN，但统计累加人机口径。
    boolean practice = multi && humans.size() < 2;
    boolean liveMulti = multi && !practice;
    Set<Integer> departed = new LinkedHashSet<>(leftEarly);
    if (alreadySettled(row, multi, humans, departed)) {
      return;
    }
    int seats = payload.path("seats").size();
    GameEngine engine = GameEngines.get(row.gameType);
    List<String> sides = engine.sides(store.state(row), seats);
    Map<Integer, String> sideOf = new HashMap<>();
    for (MatchPlayers.Human human : humans) {
      sideOf.put(human.seat(), sides.get(human.seat()) == null ? "S" + human.seat()
          : sides.get(human.seat()));
    }
    boolean cross = hasHumanOpponent(humans, sideOf);
    boolean eligible = multi && humans.size() >= 2 && MultiplayerGames.rated(row.gameType)
        && !VOID.contains(matchReason) && cross;

    Map<String, Integer> pairCounts = new LinkedHashMap<>();
    Set<Long> scoredIds = new LinkedHashSet<>();
    if (eligible) {
      collectPairs(row.gameType, humans, sideOf, pairCounts, scoredIds);
    }

    // 统计行锁按 user_id 升序；单人局与单人练习房也要锁，避免同一玩家两局并发结算互相覆盖。
    Map<Long, Stats> stats = lockStats(row, multi, practice, humans, scoredIds, eligible);
    Map<Long, Integer> ratings = new HashMap<>();
    for (MatchPlayers.Human human : humans) {
      Stats stat = stats.get(human.userId());
      ratings.put(human.userId(), stat == null ? RatingRules.R0 : stat.rating);
    }
    List<RatingCalculator.Player> roster = new ArrayList<>();
    for (MatchPlayers.Human human : humans) {
      roster.add(new RatingCalculator.Player(human.userId(), ratings.get(human.userId()),
          sideOf.get(human.seat()),
          outcomes.getOrDefault(human.seat(), "UNFINISHED")));
    }
    RatingCalculator.Result result = eligible
        ? RatingCalculator.settle(roster, rules.sameOpponentDailyCap(), pairCounts)
        : neutral(roster);

    String overallReason = overallReason(multi, humans, cross, matchReason, row.gameType);
    for (MatchPlayers.Human human : humans) {
      boolean scored = eligible && scoredIds.contains(human.userId());
      int delta = scored ? result.delta().getOrDefault(human.userId(), 0) : 0;
      int after = scored ? result.after().getOrDefault(human.userId(), ratings.get(human.userId()))
          : ratings.get(human.userId());
      String unscored = scored ? null
          : overallReason != null ? overallReason : eligible ? "SAME_OPPONENT_CAP" : null;
      String outcome = outcomes.getOrDefault(human.seat(), "UNFINISHED");
      String reason = reasons.getOrDefault(human.seat(), matchReason);
      boolean left = departed.contains(human.seat());
      if (multi) {
        Player row2 = new Player();
        row2.matchId = row.id;
        row2.userId = human.userId();
        row2.outcome = outcome;
        row2.endReason = reason;
        row2.rated = scored;
        row2.ratingDelta = delta;
        row2.leftEarly = left;
        require(players.updatePlayerOutcome(row2) == 1, 409, "对局结算冲突");
      }
      RatingLog log = new RatingLog();
      log.matchId = row.id;
      log.userId = human.userId();
      log.gameType = row.gameType;
      log.scored = scored;
      log.unscoredReason = unscored;
      log.side = storedSide(sideOf.getOrDefault(human.seat(), String.valueOf(human.seat())));
      log.outcome = outcome;
      log.endReason = reason;
      log.ratingBefore = ratings.get(human.userId());
      log.delta = delta;
      log.ratingAfter = after;
      log.leftEarly = left;
      log.rule = RatingRules.RULE;
      log.pairDetail = pairDetail(human.userId(), result.pairs(), result.floored());
      require(players.insertRatingLog(log) == 1, 409, "积分流水保存失败");
      updateStats(row.gameType, human.userId(), stats.get(human.userId()), outcome, scored, after,
          liveMulti);
    }
    if (eligible) {
      pairCounts.keySet().stream().sorted().forEach(key -> {
        String[] parts = key.split(":");
        players.bumpPair(row.gameType, Long.parseLong(parts[0]), Long.parseLong(parts[1]));
      });
    }
    finishPayload(row, payload, multi, matchReason, overallReason, outcomes, departed, eligible,
        scoredIds);
    if (multi) {
      multiplayer.onMatchFinished(row.id);
    }
    sessions.forget(row.id);
  }

  private static List<MatchPlayers.Human> humans(Match row, ObjectNode payload) {
    if (MatchPlayers.multi(payload)) {
      List<MatchPlayers.Human> humans = MatchPlayers.humans(payload);
      if (!humans.isEmpty()) {
        return humans;
      }
    }
    return List.of(new MatchPlayers.Human(payload.path("humanSeat").asInt(), row.userId));
  }

  /** 幂等守卫；同时把此前“≥3 人局已退出”的离场标记并入本次结算。 */
  private boolean alreadySettled(Match row, boolean multi, List<MatchPlayers.Human> humans,
      Set<Integer> departed) {
    if (!multi) {
      return players.log(row.id, row.userId) != null;
    }
    for (MatchPlayers.Human human : humans) {
      Player existing = players.player(row.id, human.userId());
      if (existing != null && existing.outcome != null) {
        return true;
      }
      if (existing != null && existing.leftEarly) {
        departed.add(human.seat());
      }
    }
    return false;
  }

  private static boolean hasHumanOpponent(List<MatchPlayers.Human> humans,
      Map<Integer, String> sideOf) {
    for (int i = 0; i < humans.size(); i++) {
      for (int j = i + 1; j < humans.size(); j++) {
        if (!sideOf.get(humans.get(i).seat()).equals(sideOf.get(humans.get(j).seat()))) {
          return true;
        }
      }
    }
    return false;
  }

  /** 逐对读取当日计数：因上限被跳过的对手对仍会 +1，同桌其他对照常。 */
  private void collectPairs(String gameType, List<MatchPlayers.Human> humans,
      Map<Integer, String> sideOf, Map<String, Integer> pairCounts, Set<Long> scoredIds) {
    int cap = rules.sameOpponentDailyCap();
    for (int i = 0; i < humans.size(); i++) {
      for (int j = i + 1; j < humans.size(); j++) {
        MatchPlayers.Human left = humans.get(i);
        MatchPlayers.Human right = humans.get(j);
        if (sideOf.get(left.seat()).equals(sideOf.get(right.seat()))) {
          continue;
        }
        long low = Math.min(left.userId(), right.userId());
        long high = Math.max(left.userId(), right.userId());
        int count = players.pairCount(gameType, low, high);
        pairCounts.put(low + ":" + high, count);
        if (!(cap > 0 && count >= cap)) {
          scoredIds.add(low);
          scoredIds.add(high);
        }
      }
    }
  }

  private Map<Long, Stats> lockStats(Match row, boolean multi, boolean practice,
      List<MatchPlayers.Human> humans, Set<Long> scoredIds, boolean eligible) {
    Set<Long> lockIds = new TreeSet<>();
    if (!multi || practice) {
      lockIds.add(row.userId);
    } else if (eligible) {
      lockIds.addAll(scoredIds);
    }
    Map<Long, Stats> stats = new HashMap<>();
    for (long userId : lockIds) {
      players.ensureStats(row.gameType, userId);
      Stats locked = players.lockStats(row.gameType, userId);
      require(locked != null, 409, "玩家统计锁定失败");
      stats.put(userId, locked);
    }
    for (MatchPlayers.Human human : humans) {
      if (!stats.containsKey(human.userId())) {
        stats.put(human.userId(), players.stats(row.gameType, human.userId()));
      }
    }
    return stats;
  }

  private static RatingCalculator.Result neutral(List<RatingCalculator.Player> roster) {
    Map<Long, Integer> zero = new LinkedHashMap<>();
    Map<Long, Boolean> nothing = new LinkedHashMap<>();
    for (RatingCalculator.Player player : roster) {
      zero.put(player.userId(), 0);
      nothing.put(player.userId(), false);
    }
    return new RatingCalculator.Result(zero, new LinkedHashMap<>(zero), nothing, List.of());
  }

  private String overallReason(boolean multi, List<MatchPlayers.Human> humans, boolean cross,
      String matchReason, String gameType) {
    if (!multi || humans.size() < 2) {
      // 单人/人机局恒写 SINGLE_HUMAN（不论放弃或超时），联机统计靠这一不变量区分口径。
      return "SINGLE_HUMAN";
    }
    if (VOID.contains(matchReason)) {
      return "IDLE_TIMEOUT".equals(matchReason) ? "TIMEOUT_UNFINISHED" : "ALL_OFFLINE_VOID";
    }
    if (!cross) {
      return "NO_HUMAN_OPPONENT";
    }
    if (!MultiplayerGames.rated(gameType)) {
      return null;
    }
    return null;
  }

  private void updateStats(String gameType, long userId, Stats stat, String outcome, boolean scored,
      int after, boolean liveMulti) {
    if (stat == null) {
      return;
    }
    if (scored) {
      stat.rating = after;
      stat.peakRating = Math.max(stat.peakRating, after);
      if (!"UNFINISHED".equals(outcome)) {
        stat.ratedPlayed++;
        switch (outcome) {
          case "WIN" -> stat.ratedWins++;
          case "LOSS" -> stat.ratedLosses++;
          case "DRAW" -> stat.ratedDraws++;
          default -> { }
        }
      }
    } else if (liveMulti) {
      // 联机未计分局只写账本（历史统计靠 game_rating_log 聚合），不动人机口径。
      return;
    } else {
      // 单人/人机局不含天梯分，只累计人机场次。
      if ("UNFINISHED".equals(outcome)) {
        stat.aiUnfinished++;
      } else {
        stat.aiPlayed++;
        switch (outcome) {
          case "WIN" -> stat.aiWins++;
          case "LOSS" -> stat.aiLosses++;
          case "DRAW" -> stat.aiDraws++;
          default -> { }
        }
      }
    }
    switch (outcome) {
      case "WIN" -> {
        stat.streak = stat.streak >= 0 ? stat.streak + 1 : 1;
        stat.bestStreak = Math.max(stat.bestStreak, stat.streak);
      }
      case "LOSS" -> stat.streak = stat.streak <= 0 ? stat.streak - 1 : -1;
      case "DRAW" -> stat.streak = 0;
      default -> { }
    }
    require(players.upsertStats(stat) == 1, 409, "玩家统计保存失败");
  }

  private static String pairDetail(long userId, List<RatingCalculator.Pair> pairs,
      Map<Long, Boolean> floored) {
    ArrayNode detail = JsonNodeFactory.instance.arrayNode();
    boolean isFloored = floored.getOrDefault(userId, false);
    pairs.stream()
        .filter(pair -> pair.lowId() == userId || pair.highId() == userId)
        .sorted(Comparator.comparingLong(pair -> pair.lowId() == userId ? pair.highId() : pair.lowId()))
        .forEach(pair -> {
          long opponent = pair.lowId() == userId ? pair.highId() : pair.lowId();
          double expected = pair.lowId() == userId ? pair.expected() : 1.0 - pair.expected();
          detail.add(object().put("opponent", opponent).put("capped", pair.capped())
              .put("expected", BigDecimal.valueOf(expected).setScale(4, RoundingMode.HALF_UP))
              .put("floored", isFloored));
        });
    return detail.toString();
  }

  private void finishPayload(Match row, ObjectNode payload, boolean multi, String matchReason,
      String overallReason, Map<Integer, String> outcomes, Set<Integer> leftEarly, boolean eligible,
      Set<Long> scoredIds) {
    payload.put("endReason", matchReason);
    if (multi) {
      boolean rated = eligible && !scoredIds.isEmpty();
      payload.put("rated", rated);
      if (!rated && overallReason != null) {
        payload.put("unratedReason", overallReason);
      }
      if (!leftEarly.isEmpty()) {
        payload.put("leftEarly", true);
      }
    } else {
      int seat = payload.path("humanSeat").asInt();
      payload.put("outcome", outcomes.getOrDefault(seat, "UNFINISHED"));
      payload.put("rated", false);
      payload.put("unratedReason", overallReason == null ? "SINGLE_HUMAN" : overallReason);
    }
    store.touchFinished(row, payload);
  }

  /** 账本口径：斗地主/狼人杀存阵营键，其余存席位号字符串（去掉引擎默认的 S 前缀）。 */
  private static String storedSide(String side) {
    if (side != null && side.length() > 1 && side.charAt(0) == 'S'
        && side.substring(1).chars().allMatch(Character::isDigit)) {
      return side.substring(1);
    }
    return side;
  }

  private static String display(String reason) {
    return switch (reason) {
      case "OPPONENT_LEFT" -> "对手已离场";
      case "OFFLINE_LOSS" -> "离线超时判负";
      case "SELF_LEFT" -> "玩家已退出对局";
      case "TIMEOUT_LEFT" -> "多次超时判负";
      case "MUTUAL_OFFLINE" -> "双方掉线，本局作废";
      case "ALL_OFFLINE" -> "全员离线，本局作废";
      case "IDLE_TIMEOUT" -> "超时未完成";
      case "ABANDONED" -> "玩家已放弃";
      // 同阵营二人局没有真人对手：一方离开/掉线只记未完成，不判负。
      case "NO_HUMAN_OPPONENT" -> "无真人对手，本局未完成";
      default -> "对局结束";
    };
  }
}
