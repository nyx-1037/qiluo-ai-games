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
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;

/**
 * 七洛经典飞行棋固定路径版本。
 *
 * <p>-1 为机场，0–51 为公共环线，52–57 为私有终点航道，57 完成。
 * 公共坐标为 (seat * 13 + progress) % 52；仅处理最终落点撞机。
 * seed 与 rollIndex 只保存于服务端快照；每次骰子由二者之和确定，不接受客户端点数。
 */
public final class AeroplaneEngine implements GameEngine {

  @Override
  public String type() {
    return "AEROPLANE";
  }

  @Override
  public boolean canConfigure(ObjectNode state) {
    return GameEngine.super.canConfigure(state) && !"MOVE".equals(state.path("phase").asText());
  }

  @Override
  public ObjectNode initial(int playerCount, long seed) {
    require(playerCount >= 2 && playerCount <= 4, "飞行棋必须为二至四人");
    ObjectNode state = base(type(), "ROLL");
    state.put("seed", seed).put("rollIndex", 0L).put("dice", 0).put("consecutiveSixes", 0);
    ArrayNode pieces = state.putArray("pieces");
    for (int seat = 0; seat < playerCount; seat++) {
      pieces.addArray().add(-1).add(-1).add(-1).add(-1);
    }
    state.putArray("movablePieces");
    return state;
  }

  @Override
  public List<ObjectNode> legalActions(ObjectNode state, int seat) {
    seat(state, type(), seat, count(state));
    List<ObjectNode> actions = new ArrayList<>();
    if (!active(state, seat)) {
      return actions;
    }
    if ("ROLL".equals(state.path("phase").asText())) {
      actions.add(action("ROLL"));
    } else if ("MOVE".equals(state.path("phase").asText())) {
      for (int piece : movable(state, seat)) {
        actions.add(action("MOVE").put("piece", piece));
      }
    }
    return actions;
  }

  @Override
  public ObjectNode apply(ObjectNode state, int seat, ObjectNode action) {
    require(state != null, "局面不能为空");
    ObjectNode next = state.deepCopy();
    turn(next, type(), seat, count(next));
    if ("ROLL".equals(next.path("phase").asText())) {
      fields(action, "ROLL");
      roll(next, seat);
    } else {
      require("MOVE".equals(next.path("phase").asText()), "当前阶段不能移动");
      fields(action, "MOVE", "piece");
      int piece = integer(action, "piece", 0, 3);
      require(movable(next, seat).contains(piece), "该飞机不能移动");
      move(next, seat, piece);
    }
    return next;
  }

  @Override
  public ObjectNode view(ObjectNode state, int seat) {
    seat(state, type(), seat, count(state));
    return projection(state, "pieces", "dice", "consecutiveSixes", "movablePieces");
  }

  @Override
  public ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty) {
    // 决策只使用公开投影，因此连未来骰子也不可预知。
    ObjectNode visible = view(state, seat);
    List<ObjectNode> actions = legalActions(visible, seat);
    ObjectNode best = first(actions);
    if ("ROLL".equals(best.path("type").asText())) {
      return best;
    }
    int level = difficulty(difficulty);
    boolean cautious = personality != null
        && (personality.contains("谨慎") || personality.contains("稳健")
            || personality.toUpperCase(Locale.ROOT).contains("CAUTIOUS"));
    int bestScore = Integer.MIN_VALUE;
    for (ObjectNode candidate : actions) {
      int piece = candidate.path("piece").asInt();
      int from = visible.path("pieces").path(seat).path(piece).asInt();
      int to = destination(from, visible.path("dice").asInt());
      int score = to == 57 ? 10_000 : (to - Math.max(0, from)) * 10 + to;
      if (from == -1) {
        score += 180;
      }
      if (to < 52) {
        int target = global(seat, to);
        for (int other = 0; other < count(visible); other++) {
          if (other == seat) {
            continue;
          }
          for (JsonNode enemy : visible.path("pieces").path(other)) {
            int progress = enemy.asInt();
            if (progress >= 0 && progress < 52) {
              if (global(other, progress) == target) {
                score += 200 + level * 40;
              }
              // 仅评估公开的六种可能落点，不读取随机源。
              for (int dice = 1; dice <= 6; dice++) {
                int landing = destination(progress, dice);
                if (landing < 52 && global(other, landing) == target) {
                  score -= (cautious ? 18 : 8) * level;
                }
              }
            }
          }
        }
      }
      if (score > bestScore) {
        bestScore = score;
        best = candidate;
      }
    }
    return best;
  }

  private static int count(ObjectNode state) {
    require(state != null && state.path("pieces").isArray(), "飞机局面不完整");
    int count = state.path("pieces").size();
    require(count >= 2 && count <= 4, "飞机席位数量不合法");
    return count;
  }

  private static List<Integer> movable(ObjectNode state, int seat) {
    int dice = state.path("dice").asInt();
    require(dice >= 1 && dice <= 6, "骰子状态不合法");
    List<Integer> result = new ArrayList<>();
    for (int piece = 0; piece < 4; piece++) {
      int progress = state.path("pieces").path(seat).path(piece).asInt();
      if (progress >= 0 && progress < 57 || progress == -1 && dice == 6) {
        result.add(piece);
      }
    }
    return result;
  }

  private static void roll(ObjectNode state, int seat) {
    require(state.path("seed").isIntegralNumber() && state.path("rollIndex").isIntegralNumber(),
        "缺少服务端随机源");
    long index = state.path("rollIndex").asLong();
    require(index >= 0 && index < Long.MAX_VALUE, "骰子序号不合法");
    int dice = new SplittableRandom(state.path("seed").asLong() + index).nextInt(1, 7);
    int sixes = dice == 6 ? state.path("consecutiveSixes").asInt() + 1 : 0;
    state.put("rollIndex", index + 1).put("dice", dice).put("consecutiveSixes", sixes);
    state.putArray("movablePieces");
    if (sixes >= 3) {
      // 第三次六点只作废本次骰子，不回滚前两次已落地移动。
      nextTurn(state, seat);
      return;
    }
    List<Integer> choices = movable(state, seat);
    if (choices.isEmpty()) {
      nextTurn(state, seat);
    } else {
      ArrayNode available = state.putArray("movablePieces");
      choices.forEach(available::add);
      state.put("phase", "MOVE");
    }
  }

  private static void move(ObjectNode state, int seat, int piece) {
    ArrayNode own = (ArrayNode) state.path("pieces").path(seat);
    int to = destination(own.path(piece).asInt(), state.path("dice").asInt());
    own.set(piece, array().numberNode(to));
    if (to < 52) {
      for (int other = 0; other < count(state); other++) {
        if (other == seat) {
          continue;
        }
        ArrayNode enemies = (ArrayNode) state.path("pieces").path(other);
        for (int i = 0; i < 4; i++) {
          int enemy = enemies.path(i).asInt();
          if (enemy >= 0 && enemy < 52 && global(other, enemy) == global(seat, to)) {
            enemies.set(i, array().numberNode(-1));
          }
        }
      }
    }
    state.putArray("movablePieces");
    boolean complete = true;
    for (JsonNode progress : own) {
      complete &= progress.asInt() == 57;
    }
    if (complete) {
      finish(state, seat);
    } else if (state.path("dice").asInt() == 6) {
      state.put("phase", "ROLL");
    } else {
      nextTurn(state, seat);
    }
  }

  /** 跳跃和捷径各至多触发一次；起飞直接停在 0，不额外消耗六步。 */
  private static int destination(int progress, int dice) {
    if (progress == -1) {
      return 0;
    }
    int result = progress + dice;
    if (result > 57) {
      result = 114 - result;
    }
    if (result < 52 && result % 4 == 3 && result + 4 < 52) {
      result += 4;
    }
    if (result == 18) {
      result = 30;
    }
    return result;
  }

  private static int global(int seat, int progress) {
    return (seat * 13 + progress) % 52;
  }

  private static void nextTurn(ObjectNode state, int seat) {
    state.put("turn", (seat + 1) % count(state)).put("phase", "ROLL")
        .put("consecutiveSixes", 0);
    state.putArray("movablePieces");
  }
}
