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
import static com.qiluo.system.game.engine.EngineSupport.object;
import static com.qiluo.system.game.engine.EngineSupport.projection;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.EngineSupport.seat;
import static com.qiluo.system.game.engine.EngineSupport.turn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** 15×15 自由五子棋：黑先、无禁手，长连同样获胜。 */
public final class GomokuEngine implements GameEngine {
  private static final int SIZE = 15;
  private static final int[][] DIRECTIONS = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
  private static final int WIN = 1_000_000;

  @Override
  public String type() {
    return "GOMOKU";
  }

  @Override
  public ObjectNode initial(int playerCount, long seed) {
    require(playerCount == 2, "五子棋必须为两人");
    ObjectNode state = base(type(), "PLAY");
    ArrayNode board = state.putArray("board");
    for (int row = 0; row < SIZE; row++) {
      ArrayNode cells = board.addArray();
      for (int col = 0; col < SIZE; col++) {
        cells.add(0);
      }
    }
    state.putArray("winningLine");
    return state;
  }

  @Override
  public List<ObjectNode> legalActions(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    List<ObjectNode> actions = new ArrayList<>();
    if (active(state, seat) && "PLAY".equals(state.path("phase").asText())) {
      for (int row = 0; row < SIZE; row++) {
        for (int col = 0; col < SIZE; col++) {
          if (state.path("board").path(row).path(col).asInt(-1) == 0) {
            actions.add(place(row, col));
          }
        }
      }
    }
    return actions;
  }

  @Override
  public ObjectNode apply(ObjectNode state, int seat, ObjectNode action) {
    require(state != null, "局面不能为空");
    ObjectNode next = state.deepCopy();
    turn(next, type(), seat, 2);
    require("PLAY".equals(next.path("phase").asText()), "当前阶段不能落子");
    fields(action, "PLACE", "row", "col");
    int row = integer(action, "row", 0, SIZE - 1);
    int col = integer(action, "col", 0, SIZE - 1);
    require(next.path("board").path(row).path(col).asInt(-1) == 0, "落点已有棋子");
    ((ArrayNode) next.path("board").path(row)).set(col, array().numberNode(seat + 1));
    next.set("lastMove", object().put("row", row).put("col", col));
    int[][] board = board(next);
    for (int[] direction : DIRECTIONS) {
      List<int[]> line = line(board, row, col, seat + 1, direction);
      if (line.size() >= 5) {
        ArrayNode winning = next.putArray("winningLine");
        for (int[] cell : line) {
          winning.add(object().put("row", cell[0]).put("col", cell[1]));
        }
        finish(next, seat);
        return next;
      }
    }
    boolean full = true;
    for (int[] cells : board) {
      for (int cell : cells) {
        full &= cell != 0;
      }
    }
    if (full) {
      finish(next, -1);
    } else {
      next.put("turn", 1 - seat);
    }
    return next;
  }

  @Override
  public ObjectNode view(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    return projection(state, "board", "lastMove", "winningLine");
  }

  @Override
  public ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty) {
    ObjectNode visible = view(state, seat);
    List<ObjectNode> legal = legalActions(visible, seat);
    first(legal);
    int[][] board = board(visible);
    int own = seat + 1;
    int enemy = 3 - own;
    // 必胜和必防扫描全盘，不因难度或候选截断而遗漏。
    for (int color : new int[] {own, enemy}) {
      for (ObjectNode move : legal) {
        if (potential(board, move.path("row").asInt(), move.path("col").asInt(), color)
            >= WIN) {
          return move;
        }
      }
    }
    int level = difficulty(difficulty);
    boolean aggressive =
        personality != null
            && (personality.contains("激进")
                || personality.toUpperCase(Locale.ROOT).contains("AGGRESSIVE"));
    List<Candidate> candidates = candidates(board, own, 4 + level * 2, aggressive);
    Candidate best = candidates.get(0);
    long bestScore = Long.MIN_VALUE;
    for (Candidate candidate : candidates) {
      long score = candidate.score();
      if (level >= 3) {
        // 固定两层、有限分支的最坏应手搜索；无时钟、线程和随机性依赖。
        board[candidate.row()][candidate.col()] = own;
        long worst = Long.MAX_VALUE;
        for (Candidate reply : candidates(board, enemy, level + 2, false)) {
          board[reply.row()][reply.col()] = enemy;
          long continuation = bestPotential(board, own) - bestPotential(board, enemy);
          board[reply.row()][reply.col()] = 0;
          worst = Math.min(worst, continuation - reply.score());
        }
        board[candidate.row()][candidate.col()] = 0;
        score = candidate.score() + (worst == Long.MAX_VALUE ? 0 : worst);
      }
      if (score > bestScore) {
        bestScore = score;
        best = candidate;
      }
    }
    return place(best.row(), best.col());
  }

  private static ObjectNode place(int row, int col) {
    return action("PLACE").put("row", row).put("col", col);
  }

  private static int[][] board(ObjectNode state) {
    int[][] result = new int[SIZE][SIZE];
    JsonNode source = state.path("board");
    for (int row = 0; row < SIZE; row++) {
      for (int col = 0; col < SIZE; col++) {
        result[row][col] = source.path(row).path(col).asInt();
      }
    }
    return result;
  }

  private static boolean inside(int row, int col) {
    return row >= 0 && col >= 0 && row < SIZE && col < SIZE;
  }

  /** 返回经过落点的整条连续同色线，包含超过五子的长连。 */
  private static List<int[]> line(int[][] board, int row, int col, int color, int[] direction) {
    int dr = direction[0];
    int dc = direction[1];
    while (inside(row - dr, col - dc) && board[row - dr][col - dc] == color) {
      row -= dr;
      col -= dc;
    }
    List<int[]> result = new ArrayList<>();
    while (inside(row, col) && board[row][col] == color) {
      result.add(new int[] {row, col});
      row += dr;
      col += dc;
    }
    return result;
  }

  /** 评价一个空格的连子与两端开放程度，临时落子在返回前恢复。 */
  private static int potential(int[][] board, int row, int col, int color) {
    board[row][col] = color;
    int score = 0;
    for (int[] direction : DIRECTIONS) {
      List<int[]> cells = line(board, row, col, color, direction);
      if (cells.size() >= 5) {
        score = WIN;
        break;
      }
      int[] head = cells.get(0);
      int[] tail = cells.get(cells.size() - 1);
      int open =
          empty(board, head[0] - direction[0], head[1] - direction[1])
              + empty(board, tail[0] + direction[0], tail[1] + direction[1]);
      if (open > 0) {
        int weight =
            switch (cells.size()) {
              case 4 -> 40_000;
              case 3 -> 2_000;
              case 2 -> 100;
              default -> 4;
            };
        score += weight * open;
      }
    }
    board[row][col] = 0;
    return score;
  }

  private static int empty(int[][] board, int row, int col) {
    return inside(row, col) && board[row][col] == 0 ? 1 : 0;
  }

  private static int bestPotential(int[][] board, int color) {
    int best = 0;
    for (int row = 0; row < SIZE; row++) {
      for (int col = 0; col < SIZE; col++) {
        if (board[row][col] == 0) {
          best = Math.max(best, potential(board, row, col, color));
        }
      }
    }
    return best;
  }

  private static List<Candidate> candidates(int[][] board, int color, int limit, boolean attack) {
    List<Candidate> result = new ArrayList<>();
    for (int row = 0; row < SIZE; row++) {
      for (int col = 0; col < SIZE; col++) {
        if (board[row][col] == 0) {
          int score =
              potential(board, row, col, color) * (attack ? 3 : 2)
                  + potential(board, row, col, 3 - color) * 2
                  + 14 - Math.abs(row - 7) - Math.abs(col - 7);
          result.add(new Candidate(row, col, score));
        }
      }
    }
    result.sort(Comparator.comparingInt(Candidate::score).reversed());
    return result.subList(0, Math.min(limit, result.size()));
  }

  /** 仅存在于一次调用中的搜索候选，不持有外部状态。 */
  private record Candidate(int row, int col, int score) {}
}
