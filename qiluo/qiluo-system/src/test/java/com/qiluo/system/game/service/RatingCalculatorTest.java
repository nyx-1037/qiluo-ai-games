package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.qiluo.system.game.lobby.RatingCalculator;
import com.qiluo.system.game.lobby.RatingCalculator.Player;
import com.qiluo.system.game.lobby.RatingCalculator.Result;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

/** 07b §G 的积分向量逐条落成参数化行；计算器不做 IO、不读时钟。 */
class RatingCalculatorTest {

  record Case(String name, List<Player> players, int cap, Map<String, Integer> counts,
      int[] delta, int[] after) {}

  private static Case vector(String name, List<Player> players, int cap, Map<String, Integer> counts,
      int[] delta, int[] after) {
    return new Case(name, players, cap, counts, delta, after);
  }

  private static Player p(long userId, int rating, String side, String outcome) {
    return new Player(userId, rating, side, outcome);
  }

  static Stream<Case> vectors() {
    return Stream.of(
        // V01 二人局同分，7 号胜
        vector("V01", List.of(p(7, 1200, "A", "WIN"), p(8, 1200, "B", "LOSS")), 5, Map.of(),
            new int[] {16, -16}, new int[] {1216, 1184}),
        // V02 二人局积分悬殊，高分方胜
        vector("V02", List.of(p(7, 1300, "A", "WIN"), p(8, 1200, "B", "LOSS")), 5, Map.of(),
            new int[] {12, -12}, new int[] {1312, 1188}),
        // V03 二人局冷门
        vector("V03", List.of(p(7, 1300, "A", "LOSS"), p(8, 1200, "B", "WIN")), 5, Map.of(),
            new int[] {-20, 20}, new int[] {1280, 1220}),
        // V04 二人局平局
        vector("V04", List.of(p(7, 1300, "A", "DRAW"), p(8, 1200, "B", "DRAW")), 5, Map.of(),
            new int[] {-4, 4}, new int[] {1296, 1204}),
        // V05 3 人自由战同分，7 号夺冠
        vector("V05", List.of(p(7, 1200, "A", "WIN"), p(8, 1200, "B", "LOSS"),
            p(9, 1200, "C", "LOSS")), 5, Map.of(),
            new int[] {32, -16, -16}, new int[] {1232, 1184, 1184}),
        // V06 3 人自由战积分不等，8 号夺冠
        vector("V06", List.of(p(7, 1300, "A", "LOSS"), p(8, 1200, "B", "WIN"),
            p(9, 1100, "C", "LOSS")), 5, Map.of(),
            new int[] {-29, 32, -3}, new int[] {1271, 1232, 1097}),
        // V07 4 人自由战同分，10 号夺冠
        vector("V07", List.of(p(7, 1200, "A", "LOSS"), p(8, 1200, "B", "LOSS"),
            p(9, 1200, "C", "LOSS"), p(10, 1200, "D", "WIN")), 5, Map.of(),
            new int[] {-16, -16, -16, 48}, new int[] {1184, 1184, 1184, 1248}),
        // V08 4 人自由战积分不等，1200 分者夺冠
        vector("V08", List.of(p(7, 1500, "A", "LOSS"), p(8, 1400, "B", "LOSS"),
            p(9, 1300, "C", "LOSS"), p(10, 1200, "D", "WIN")), 5, Map.of(),
            new int[] {-40, -24, -8, 72}, new int[] {1460, 1376, 1292, 1272}),
        // V09 斗地主 3 真人同分，地主胜
        vector("V09", List.of(p(7, 1200, "LANDLORD", "WIN"), p(8, 1200, "FARMER", "LOSS"),
            p(9, 1200, "FARMER", "LOSS")), 5, Map.of(),
            new int[] {16, -8, -8}, new int[] {1216, 1192, 1192}),
        // V10 斗地主 3 真人同分，农民胜
        vector("V10", List.of(p(7, 1200, "LANDLORD", "LOSS"), p(8, 1200, "FARMER", "WIN"),
            p(9, 1200, "FARMER", "WIN")), 5, Map.of(),
            new int[] {-16, 8, 8}, new int[] {1184, 1208, 1208}),
        // V11 斗地主残差由最大 user_id 吸收
        vector("V11", List.of(p(7, 1500, "LANDLORD", "LOSS"), p(8, 1200, "FARMER", "WIN"),
            p(9, 1100, "FARMER", "WIN")), 5, Map.of(),
            new int[] {-28, 14, 14}, new int[] {1472, 1214, 1114}),
        // V12 斗地主 2 真人 + 1 AI 农民，地主胜
        vector("V12", List.of(p(7, 1200, "LANDLORD", "WIN"), p(8, 1200, "FARMER", "LOSS")), 5,
            Map.of(), new int[] {16, -16}, new int[] {1216, 1184}),
        // V13 斗地主 2 真人同为农民：没有跨阵营真人对，0 变化
        vector("V13", List.of(p(7, 1200, "FARMER", "LOSS"), p(8, 1200, "FARMER", "LOSS")), 5,
            Map.of(), new int[] {0, 0}, new int[] {1200, 1200}),
        // V14 自由战 2 真人 + 1 AI，AI 夺冠：双方记负，积分按未分胜负
        vector("V14", List.of(p(7, 1300, "A", "LOSS"), p(8, 1200, "B", "LOSS")), 5, Map.of(),
            new int[] {-4, 4}, new int[] {1296, 1204}),
        // V15 大富翁 3 真人全员破产：统计全负，积分 0
        vector("V15", List.of(p(7, 1200, "A", "LOSS"), p(8, 1200, "B", "LOSS"),
            p(9, 1200, "C", "LOSS")), 5, Map.of(),
            new int[] {0, 0, 0}, new int[] {1200, 1200, 1200}),
        // V16 二人局 7 号离场判负
        vector("V16", List.of(p(7, 1300, "A", "LOSS"), p(8, 1200, "B", "WIN")), 5, Map.of(),
            new int[] {-20, 20}, new int[] {1280, 1220}),
        // V17 3 人自由战 9 号中途离开，7 号最终夺冠
        vector("V17", List.of(p(7, 1200, "A", "WIN"), p(8, 1200, "B", "LOSS"),
            p(9, 1200, "C", "LOSS")), 5, Map.of(),
            new int[] {32, -16, -16}, new int[] {1232, 1184, 1184}),
        // V18 V01 但 (7,8) 当日已满 5 局：该对跳过
        vector("V18", List.of(p(7, 1200, "A", "WIN"), p(8, 1200, "B", "LOSS")), 5,
            Map.of("7:8", 5), new int[] {0, 0}, new int[] {1200, 1200}),
        // V19 V05 但 (7,8) 已达上限
        vector("V19", List.of(p(7, 1200, "A", "WIN"), p(8, 1200, "B", "LOSS"),
            p(9, 1200, "C", "LOSS")), 5, Map.of("7:8", 5),
            new int[] {16, 0, -16}, new int[] {1216, 1200, 1184}),
        // V20 V09 但 (7,8) 已达上限；8 号与 9 号同阵营，没有计分对
        vector("V20", List.of(p(7, 1200, "LANDLORD", "WIN"), p(8, 1200, "FARMER", "LOSS"),
            p(9, 1200, "FARMER", "LOSS")), 5, Map.of("7:8", 5),
            new int[] {8, 0, -8}, new int[] {1208, 1200, 1192}),
        // V21 下限 100：8 号原始 -5 被托底，本局铸币 5
        vector("V21", List.of(p(7, 400, "A", "WIN"), p(8, 100, "B", "LOSS")), 5, Map.of(),
            new int[] {5, 0}, new int[] {405, 100}),
        // V30 4 人桌 2 真人 + 2 AI 自由战：AI 不入列，只剩一对跨阵营真人；
        // 同分时 Δ = K/(1×1) × (1 − 0.5) = ±16（07b 算例 6 括号内的口径）。
        vector("V30", List.of(p(7, 1200, "S0", "WIN"), p(8, 1200, "S1", "LOSS")), 5, Map.of(),
            new int[] {16, -16}, new int[] {1216, 1184}));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("vectors")
  void Settle_Vector_MatchesExpectedDeltas(Case vector) {
    Result result = RatingCalculator.settle(vector.players(), vector.cap(), vector.counts());
    for (int index = 0; index < vector.players().size(); index++) {
      Player player = vector.players().get(index);
      assertEquals(vector.delta()[index], result.delta().get(player.userId()),
          vector.name() + " delta user " + player.userId());
      assertEquals(vector.after()[index], result.after().get(player.userId()),
          vector.name() + " after user " + player.userId());
    }
  }

  @Test
  void Settle_EveryScoredVector_IsZeroSumExceptFloor() {
    for (Case vector : vectors().toList()) {
      Result result = RatingCalculator.settle(vector.players(), vector.cap(), vector.counts());
      int sum = result.delta().values().stream().mapToInt(Integer::intValue).sum();
      if ("V21".equals(vector.name())) {
        assertEquals(5, sum, "下限托底是唯一允许的非零和");
      } else {
        assertEquals(0, sum, vector.name() + " 必须整数层面零和");
      }
    }
  }

  @Test
  void Settle_Flooring_IsMarkedAndMintsOnlyTheGap() {
    Result result = RatingCalculator.settle(List.of(p(7, 400, "A", "WIN"), p(8, 100, "B", "LOSS")),
        5);
    assertTrue(result.floored().get(8L));
    assertEquals(100, result.after().get(8L));
    assertEquals(405, result.after().get(7L));
  }

  @Test
  void Settle_CapZeroMeansUnlimited() {
    Result result = RatingCalculator.settle(List.of(p(7, 1200, "A", "WIN"), p(8, 1200, "B", "LOSS")),
        0, Map.of("7:8", 99));
    assertEquals(16, result.delta().get(7L));
    assertEquals(-16, result.delta().get(8L));
  }

  @Test
  void Settle_UncappedPairsAreReportedWithExpectedScore() {
    Result result = RatingCalculator.settle(List.of(p(7, 1300, "A", "WIN"), p(8, 1200, "B", "LOSS")),
        5);
    assertEquals(1, result.pairs().size());
    assertTrue(!result.pairs().get(0).capped());
    assertTrue(Math.abs(result.pairs().get(0).expected() - 0.640065) < 0.00001);
  }
}
