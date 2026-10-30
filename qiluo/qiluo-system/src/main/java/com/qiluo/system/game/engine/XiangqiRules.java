package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.require;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 象棋几何走法与将军检测；只在调用内使用九十格数组，搜索不经过 JSON 状态机。 */
final class XiangqiRules {
  static final int MATE = 1_000_000;
  private static final int[] VALUES = {0, 20_000, 120, 120, 300, 600, 320, 70};

  /** 不允许实例化纯规则工具。 */
  private XiangqiRules() {}

  /** 读入服务端棋盘，拒绝损坏的形状、棋子编码及缺失的将帅。 */
  static int[] board(ObjectNode state) {
    JsonNode source = state.path("board");
    require(source.isArray() && source.size() == 10, "象棋棋盘必须为十行九列");
    int[] result = new int[90];
    int red = 0;
    int black = 0;
    for (int row = 0; row < 10; row++) {
      require(source.get(row).isArray() && source.get(row).size() == 9, "象棋棋盘列数不合法");
      for (int col = 0; col < 9; col++) {
        JsonNode cell = source.get(row).get(col);
        require(cell.isIntegralNumber() && cell.canConvertToInt()
            && cell.intValue() >= -7 && cell.intValue() <= 7, "象棋棋子编码不合法");
        int piece = cell.intValue();
        result[row * 9 + col] = piece;
        red += piece == 1 ? 1 : 0;
        black += piece == -1 ? 1 : 0;
      }
    }
    require(red == 1 && black == 1, "象棋局面必须各有一个将帅");
    return result;
  }

  /** 输出独立矩阵，绝不把可变的搜索数组留在状态中。 */
  static ArrayNode matrix(int[] board) {
    ArrayNode result = EngineSupport.array();
    for (int row = 0; row < 10; row++) {
      ArrayNode cells = result.addArray();
      for (int col = 0; col < 9; col++) {
        cells.add(board[row * 9 + col]);
      }
    }
    return result;
  }

  /** 穷举完整合法着法；将死通过无应手判定，不以真正吃掉将帅结束。 */
  static List<Move> legal(int[] board, int seat) {
    List<Move> result = new ArrayList<>();
    for (int from = 0; from < 90; from++) {
      if (!owns(board[from], seat)) {
        continue;
      }
      for (int to = 0; to < 90; to++) {
        Move move = new Move(from, to);
        if (Math.abs(board[to]) != 1 && pseudo(board, from, to)
            && safe(board, move, seat)) {
          result.add(move);
        }
      }
    }
    return result;
  }

  /** 终局判定只需找到一着，不分配完整应手列表。 */
  static boolean hasLegal(int[] board, int seat) {
    for (int from = 0; from < 90; from++) {
      if (!owns(board[from], seat)) {
        continue;
      }
      for (int to = 0; to < 90; to++) {
        if (Math.abs(board[to]) != 1 && pseudo(board, from, to)
            && safe(board, new Move(from, to), seat)) {
          return true;
        }
      }
    }
    return false;
  }

  /** 检查自身将帅是否受伪攻击；被牵制的敌子也不能被错误地从攻击图删除。 */
  static boolean checked(int[] board, int seat) {
    int king = -1;
    int ownKing = seat == 0 ? 1 : -1;
    for (int square = 0; square < 90; square++) {
      if (board[square] == ownKing) {
        king = square;
        break;
      }
    }
    if (king < 0) {
      return true;
    }
    for (int from = 0; from < 90; from++) {
      if (owns(board[from], 1 - seat) && pseudo(board, from, king)) {
        return true;
      }
    }
    return false;
  }

  /** 仅校验几何与阻挡，不递归检查攻击者自己的将帅。 */
  static boolean pseudo(int[] board, int from, int to) {
    int piece = board[from];
    if (from == to || piece == 0 || piece * board[to] > 0) {
      return false;
    }
    int fr = from / 9;
    int fc = from % 9;
    int tr = to / 9;
    int tc = to % 9;
    int dr = tr - fr;
    int dc = tc - fc;
    int ar = Math.abs(dr);
    int ac = Math.abs(dc);
    boolean red = piece > 0;
    return switch (Math.abs(piece)) {
      case 1 -> (palace(tr, tc, red) && ar + ac == 1)
          || (Math.abs(board[to]) == 1 && dc == 0 && screens(board, from, to) == 0);
      case 2 -> palace(tr, tc, red) && ar == 1 && ac == 1;
      case 3 -> ar == 2 && ac == 2 && (red ? tr >= 5 : tr <= 4)
          && board[(fr + dr / 2) * 9 + fc + dc / 2] == 0;
      case 4 -> (ar == 2 && ac == 1 && board[(fr + dr / 2) * 9 + fc] == 0)
          || (ar == 1 && ac == 2 && board[fr * 9 + fc + dc / 2] == 0);
      case 5 -> (dr == 0 || dc == 0) && screens(board, from, to) == 0;
      case 6 -> (dr == 0 || dc == 0)
          && screens(board, from, to) == (board[to] == 0 ? 0 : 1);
      case 7 -> (dc == 0 && dr == (red ? -1 : 1))
          || (dr == 0 && ac == 1 && (red ? fr <= 4 : fr >= 5));
      default -> false;
    };
  }

  /** 九宫边界以棋子颜色为准，不以当前回合为准。 */
  private static boolean palace(int row, int col, boolean red) {
    return col >= 3 && col <= 5 && (red ? row >= 7 && row <= 9 : row >= 0 && row <= 2);
  }

  /** 统计同一直线两端之间的棋子数；调用前已确保起终点不相同且共线。 */
  private static int screens(int[] board, int from, int to) {
    int step = from / 9 == to / 9 ? Integer.signum(to - from)
        : 9 * Integer.signum(to - from);
    int count = 0;
    for (int square = from + step; square != to; square += step) {
      count += board[square] == 0 ? 0 : 1;
    }
    return count;
  }

  /** 临时走子后检查露将，返回之前恢复数组。 */
  static boolean safe(int[] board, Move move, int seat) {
    int captured = make(board, move);
    boolean valid = !checked(board, seat);
    undo(board, move, captured);
    return valid;
  }

  /** 在调用方独占的数组上走子，返回撤销所需的被吃棋子。 */
  static int make(int[] board, Move move) {
    int captured = board[move.to()];
    board[move.to()] = board[move.from()];
    board[move.from()] = 0;
    return captured;
  }

  /** 撤销一层走子，不依赖历史、随机数或共享状态。 */
  static void undo(int[] board, Move move, int captured) {
    board[move.from()] = board[move.to()];
    board[move.to()] = captured;
  }

  /** 空格不属于任何一方。 */
  static boolean owns(int piece, int seat) {
    return seat == 0 ? piece > 0 : piece < 0;
  }

  /** 固定子力值用于战术排序与本地搜索，不作为规则裁判。 */
  static int value(int piece) {
    return VALUES[Math.abs(piece)];
  }

  /** 所有候选参与排序；根节点额外遍历每着的终局，保证必胜不因截断丢失。 */
  static List<Move> ordered(int[] board, int seat, boolean detectMate) {
    List<Ranked> ranked = new ArrayList<>();
    for (Move move : legal(board, seat)) {
      int attacker = board[move.from()];
      int captured = make(board, move);
      int score = captured == 0 ? 0 : 10 * value(captured) - value(attacker);
      score += checked(board, 1 - seat) ? 2_000 : 0;
      if (detectMate && !hasLegal(board, 1 - seat)) {
        score = MATE;
      }
      undo(board, move, captured);
      ranked.add(new Ranked(move, score));
    }
    // Java 稳定排序让同分候选保持固定的行列顺序，保证跨重启可复现。
    ranked.sort(Comparator.comparingInt(Ranked::score).reversed());
    return ranked.stream().map(Ranked::move).toList();
  }

  /** 行列坐标只在输入输出边界转换，内部使用零起始格号。 */
  record Move(int from, int to) {
    /** 输出唯一允许的走子意图，不含棋子、将军或胜负等权威字段。 */
    ObjectNode action() {
      return EngineSupport.action("XIANGQI_MOVE").put("fromRow", from / 9)
          .put("fromCol", from % 9).put("toRow", to / 9).put("toCol", to % 9);
    }
  }

  /** 当前调用内的战术分数，避免比较器反复改动棋盘。 */
  private record Ranked(Move move, int score) {}
}
