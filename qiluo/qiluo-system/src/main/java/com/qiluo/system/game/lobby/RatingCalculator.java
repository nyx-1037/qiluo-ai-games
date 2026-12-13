package com.qiluo.system.game.lobby;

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

/**
 * 成对比较式天梯积分 {@code elo-pair-k32-v1} 的纯函数实现：不读时钟、不读配置、不做 IO。
 *
 * <p>公式（07b §A.1）：{@code E_ij = 1/(1+10^((R_j-R_i)/400))}，
 * {@code Δ_i = Σ_j (K/(m_i×m_j))×(O_ij−E_ij)}，j 只遍历与 i <b>不同阵营</b>的真人。
 * 取整按 user_id 升序 HALF_UP，user_id 最大者吸收残差，因此整数层面严格零和；只有下限托底
 * （{@code max(100, ...)}）会铸币，流水必须记 {@code floored}。
 *
 * <p>阵营结果由“该阵营是否存在 WIN”推导：任一真人胜出则胜方阵营 WIN、其余阵营 LOSS；
 * 没有任何真人胜者（AI 夺冠、大富翁全员破产）时所有阵营按平局（O=0.5）结算。同一阵营真人
 * 之间不转移分数，AI 席位不入列。
 */
public final class RatingCalculator {
  private RatingCalculator() {}

  /** 一名真人参与者：阵营键与原始逐席位结果（WIN/LOSS/DRAW）都由调用方与引擎给出。 */
  public record Player(long userId, int rating, String side, String outcome) {}

  /**
   * 一对跨阵营真人。{@code expected} 是低 user_id 一方对高 user_id 一方的期望得分，
   * 供 {@code game_rating_log.pair_detail} 复算；{@code capped} 表示该对当日已达上限被跳过。
   */
  public record Pair(long lowId, long highId, boolean capped, double expected) {}

  /** 结算结果；{@code delta} 是实际生效的整数变化（已含下限托底）。 */
  public record Result(Map<Long, Integer> delta, Map<Long, Integer> after,
      Map<Long, Boolean> floored, List<Pair> pairs) {}

  /** 不限同一对手每日上限的便捷入口。 */
  public static Result settle(List<Player> players, int dailyCap) {
    return settle(players, dailyCap, Map.of());
  }

  /**
   * @param dailyCap   同一对手每日计分局上限，{@code 0} 表示不限
   * @param pairCounts 当日已计分局数，键为 {@code 低user_id:高user_id}；缺失按 0 处理
   */
  public static Result settle(List<Player> players, int dailyCap, Map<String, Integer> pairCounts) {
    List<Player> roster = players == null ? List.of() : players.stream()
        .sorted(Comparator.comparingLong(Player::userId)).toList();
    Map<Long, Integer> empty = new LinkedHashMap<>();
    for (Player player : roster) {
      empty.put(player.userId(), 0);
    }
    Map<Long, Boolean> nothingFloored = new LinkedHashMap<>();
    for (Player player : roster) {
      nothingFloored.put(player.userId(), false);
    }
    if (roster.size() < 2) {
      return new Result(empty, new LinkedHashMap<>(empty), nothingFloored, List.of());
    }
    Map<String, Integer> members = new HashMap<>();
    for (Player player : roster) {
      members.merge(player.side(), 1, Integer::sum);
    }
    boolean anyWin = roster.stream().anyMatch(player -> "WIN".equals(player.outcome()));
    Map<String, String> sideResult = new HashMap<>();
    for (String side : members.keySet()) {
      boolean won = anyWin && roster.stream()
          .anyMatch(player -> side.equals(player.side()) && "WIN".equals(player.outcome()));
      sideResult.put(side, anyWin ? (won ? "WIN" : "LOSS") : "DRAW");
    }

    Map<Long, Double> raw = new HashMap<>();
    Set<Long> scored = new LinkedHashSet<>();
    List<Pair> pairs = new ArrayList<>();
    for (int i = 0; i < roster.size(); i++) {
      for (int j = i + 1; j < roster.size(); j++) {
        Player low = roster.get(i);
        Player high = roster.get(j);
        if (low.side().equals(high.side())) {
          continue;
        }
        int count = pairCounts == null ? 0
            : pairCounts.getOrDefault(low.userId() + ":" + high.userId(), 0);
        boolean capped = dailyCap > 0 && count >= dailyCap;
        double expected = 1.0 / (1.0 + Math.pow(10.0,
            (high.rating() - low.rating()) / (double) RatingRules.S));
        pairs.add(new Pair(low.userId(), high.userId(), capped, expected));
        if (capped) {
          continue;
        }
        scored.add(low.userId());
        scored.add(high.userId());
        double weight = (double) RatingRules.K
            / (members.get(low.side()) * members.get(high.side()));
        double score = score(sideResult.get(low.side()), sideResult.get(high.side()));
        double chip = weight * (score - expected);
        raw.merge(low.userId(), chip, Double::sum);
        raw.merge(high.userId(), -chip, Double::sum);
      }
    }

    // 残差归 user_id 最大的“已计分”玩家：未计分者与所有对手对都被跳过，必须保持 0。
    long absorber = -1;
    for (Player player : roster) {
      if (scored.contains(player.userId())) {
        absorber = player.userId();
      }
    }
    Map<Long, Integer> rounded = new LinkedHashMap<>();
    for (Player player : roster) {
      if (!scored.contains(player.userId())) {
        rounded.put(player.userId(), 0);
      } else if (player.userId() != absorber) {
        rounded.put(player.userId(), round(raw.getOrDefault(player.userId(), 0.0)));
      }
    }
    if (absorber >= 0) {
      int others = rounded.values().stream().mapToInt(Integer::intValue).sum();
      rounded.put(absorber, -others);
    }
    Map<Long, Integer> delta = new LinkedHashMap<>();
    Map<Long, Integer> after = new LinkedHashMap<>();
    Map<Long, Boolean> floored = new LinkedHashMap<>();
    for (Player player : roster) {
      int roundedDelta = rounded.getOrDefault(player.userId(), 0);
      int next = Math.max(RatingRules.R_MIN, player.rating() + roundedDelta);
      int applied = next - player.rating();
      delta.put(player.userId(), applied);
      after.put(player.userId(), next);
      floored.put(player.userId(), applied != roundedDelta);
    }
    return new Result(delta, after, floored, pairs);
  }

  private static double score(String own, String rival) {
    if ("WIN".equals(own) && "LOSS".equals(rival)) {
      return 1.0;
    }
    if ("LOSS".equals(own) && "WIN".equals(rival)) {
      return 0.0;
    }
    return 0.5;
  }

  private static int round(double value) {
    return BigDecimal.valueOf(value).setScale(0, RoundingMode.HALF_UP).intValue();
  }
}
