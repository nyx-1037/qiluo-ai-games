package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.require;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 斗地主牌型及点数组合枚举，花色不参与比较。
 *
 * <p>单翅允许同点数多张（含对子），但不得与主体点数重叠；对翅及四带两对必须是
 * 不同点数的对子。序列最高为 A。四带二单允许一对，不作为炸弹加倍。
 */
final class DoudizhuCards {
  private DoudizhuCards() {}

  enum Kind {
    SINGLE,
    PAIR,
    TRIPLE,
    TRIPLE_SINGLE,
    TRIPLE_PAIR,
    STRAIGHT,
    PAIR_STRAIGHT,
    PLANE,
    PLANE_SINGLE,
    PLANE_PAIR,
    FOUR_SINGLE,
    FOUR_PAIR,
    BOMB,
    ROCKET
  }

  /** size 同时约束序列长度；main 为主体最高点数。 */
  record Shape(Kind kind, int size, int main) {
    boolean bomb() {
      return kind == Kind.BOMB || kind == Kind.ROCKET;
    }

    boolean beats(Shape previous) {
      if (previous == null) {
        return true;
      }
      if (previous.kind == Kind.ROCKET) {
        return false;
      }
      if (kind == Kind.ROCKET) {
        return true;
      }
      if (kind == Kind.BOMB && previous.kind != Kind.BOMB) {
        return true;
      }
      return kind == previous.kind && size == previous.size && main > previous.main;
    }
  }

  static int rank(int id) {
    return id < 52 ? id / 4 + 3 : id - 36;
  }

  /** 校验具体牌 ID，不把字符串、小数、重复牌或空出牌强制转换为合法动作。 */
  static List<Integer> read(JsonNode source) {
    require(
        source != null && source.isArray() && !source.isEmpty() && source.size() <= 20,
        "出牌数量不合法");
    boolean[] seen = new boolean[54];
    List<Integer> result = new ArrayList<>();
    for (JsonNode card : source) {
      require(card.isIntegralNumber() && card.canConvertToInt(), "牌 ID 必须为整数");
      int id = card.intValue();
      require(id >= 0 && id < 54 && !seen[id], "牌 ID 越界或重复");
      seen[id] = true;
      result.add(id);
    }
    result.sort(Integer::compareTo);
    return result;
  }

  static int[] counts(List<Integer> cards) {
    int[] result = new int[18];
    for (int card : cards) {
      result[rank(card)]++;
    }
    return result;
  }

  static Shape classify(List<Integer> cards) {
    return classify(counts(cards));
  }

  /** 优先识别纯飞机；含翅膀歧义时按最高合法主体统一比较。 */
  private static Shape classify(int[] counts) {
    int size = Arrays.stream(counts).sum();
    int distinct = 0;
    int high = 0;
    for (int rank = 3; rank <= 17; rank++) {
      if (counts[rank] > 0) {
        distinct++;
        high = rank;
      }
    }
    if (size == 2 && counts[16] == 1 && counts[17] == 1) {
      return new Shape(Kind.ROCKET, 2, 17);
    }
    if (distinct == 1) {
      Kind kind =
          switch (size) {
            case 1 -> Kind.SINGLE;
            case 2 -> Kind.PAIR;
            case 3 -> Kind.TRIPLE;
            case 4 -> Kind.BOMB;
            default -> null;
          };
      return kind == null ? null : new Shape(kind, size, high);
    }
    for (int rank = 3; rank <= 15; rank++) {
      if (counts[rank] == 3 && size == 4) {
        return new Shape(Kind.TRIPLE_SINGLE, size, rank);
      }
      if (counts[rank] == 3 && size == 5 && distinct == 2) {
        return new Shape(Kind.TRIPLE_PAIR, size, rank);
      }
      if (counts[rank] == 4 && size == 6) {
        return new Shape(Kind.FOUR_SINGLE, size, rank);
      }
      if (counts[rank] == 4 && size == 8 && pairsOutside(counts, rank, rank) == 2) {
        return new Shape(Kind.FOUR_PAIR, size, rank);
      }
    }
    for (int copies = 1; copies <= 3; copies++) {
      int minimum = copies == 1 ? 5 : copies == 2 ? 3 : 2;
      if (distinct >= minimum && size == distinct * copies && high <= 14) {
        boolean sequence = true;
        for (int rank = high - distinct + 1; rank <= high; rank++) {
          sequence &= rank >= 3 && counts[rank] == copies;
        }
        if (sequence) {
          Kind kind = copies == 1 ? Kind.STRAIGHT : copies == 2 ? Kind.PAIR_STRAIGHT : Kind.PLANE;
          return new Shape(kind, size, high);
        }
      }
    }
    for (int wing = 1; wing <= 2; wing++) {
      int length = size / (3 + wing);
      if (length < 2 || size % (3 + wing) != 0) {
        continue;
      }
      for (int end = 14; end >= length + 2; end--) {
        int start = end - length + 1;
        boolean body = true;
        for (int rank = start; rank <= end; rank++) {
          body &= counts[rank] == 3;
        }
        if (body && (wing == 1 || pairsOutside(counts, start, end) == length)) {
          return new Shape(wing == 1 ? Kind.PLANE_SINGLE : Kind.PLANE_PAIR, size, end);
        }
      }
    }
    return null;
  }

  private static int pairsOutside(int[] counts, int start, int end) {
    int pairs = 0;
    for (int rank = 3; rank <= 17; rank++) {
      if (rank >= start && rank <= end || counts[rank] == 0) {
        continue;
      }
      if (counts[rank] != 2) {
        return -1;
      }
      pairs++;
    }
    return pairs;
  }

  /**
   * 按主体及翅膀生成所有点数组合，而非指数扫描具体花色子集。
   * 每个点数取手中最小 ID 作为等价代表；apply 仍接受任意合法花色组合。
   */
  static List<ObjectNode> moves(List<Integer> hand, Shape previous) {
    int[] available = counts(hand);
    Map<String, ObjectNode> unique = new LinkedHashMap<>();
    Consumer<int[]> collect =
        selected -> {
          Shape shape = classify(selected);
          if (shape == null || !shape.beats(previous)) {
            return;
          }
          int[] remaining = selected.clone();
          ObjectNode move = action("PLAY");
          ArrayNode cards = move.putArray("cards");
          for (int card : hand) {
            int rank = rank(card);
            if (remaining[rank] > 0) {
              cards.add(card);
              remaining[rank]--;
            }
          }
          unique.putIfAbsent(cards.toString(), move);
        };
    for (int rank = 3; rank <= 17; rank++) {
      for (int copies = 1; copies <= available[rank]; copies++) {
        int[] body = new int[18];
        body[rank] = copies;
        collect.accept(body);
        if (copies == 3) {
          wings(available, body, 1, false, collect);
          wings(available, body, 1, true, collect);
        } else if (copies == 4) {
          wings(available, body, 2, false, collect);
          wings(available, body, 2, true, collect);
        }
      }
    }
    if (available[16] == 1 && available[17] == 1) {
      int[] rocket = new int[18];
      rocket[16] = 1;
      rocket[17] = 1;
      collect.accept(rocket);
    }
    for (int copies = 1; copies <= 3; copies++) {
      int minimum = copies == 1 ? 5 : copies == 2 ? 3 : 2;
      for (int start = 3; start <= 14; start++) {
        int[] body = new int[18];
        for (int end = start; end <= 14 && available[end] >= copies; end++) {
          body[end] = copies;
          int length = end - start + 1;
          if (length >= minimum) {
            collect.accept(body);
            if (copies == 3) {
              wings(available, body, length, false, collect);
              wings(available, body, length, true, collect);
            }
          }
        }
      }
    }
    List<ObjectNode> result = new ArrayList<>(unique.values());
    result.sort(
        Comparator.<ObjectNode>comparingInt(move -> move.path("cards").size())
            .reversed()
            .thenComparingInt(move -> classify(read(move.path("cards"))).main()));
    return result;
  }

  private static void wings(
      int[] available, int[] body, int units, boolean pairs, Consumer<int[]> collect) {
    int[] capacity = available.clone();
    int total = 0;
    for (int rank = 3; rank <= 17; rank++) {
      // 主体即使还有第四张也不可作为翅膀，避免主体重叠。
      capacity[rank] =
          body[rank] > 0 ? 0 : pairs ? Math.min(1, capacity[rank] / 2) : capacity[rank];
      total += capacity[rank];
    }
    if (total >= units) {
      attach(capacity, body.clone(), 3, units, pairs ? 2 : 1, collect);
    }
  }

  /** 递增点数的有界组合递归：单翅可重复点数，对翅每点数最多一对。 */
  private static void attach(
      int[] capacity, int[] selected, int rank, int needed, int unit, Consumer<int[]> collect) {
    if (needed == 0) {
      collect.accept(selected);
      return;
    }
    if (rank > 17) {
      return;
    }
    int remaining = 0;
    for (int next = rank; next <= 17; next++) {
      remaining += capacity[next];
    }
    if (remaining < needed) {
      return;
    }
    int saved = selected[rank];
    for (int amount = 0; amount <= Math.min(capacity[rank], needed); amount++) {
      selected[rank] = saved + amount * unit;
      attach(capacity, selected, rank + 1, needed - amount, unit, collect);
    }
    selected[rank] = saved;
  }

  /** 本地策略的剩余手数估计：先合并长序列，再保留炸弹／三张／对子结构。 */
  static int estimatedTurns(List<Integer> cards) {
    int[] counts = counts(cards);
    int turns = 0;
    for (int copies = 3; copies >= 1; copies--) {
      int minimum = copies == 3 ? 2 : copies == 2 ? 3 : 5;
      for (int start = 3; start <= 14; start++) {
        int end = start;
        while (end <= 14 && counts[end] >= copies) {
          end++;
        }
        if (end - start >= minimum) {
          for (int rank = start; rank < end; rank++) {
            counts[rank] -= copies;
          }
          turns++;
        }
      }
    }
    for (int rank = 3; rank <= 17; rank++) {
      if (counts[rank] > 0) {
        turns++;
      }
    }
    return turns;
  }
}
