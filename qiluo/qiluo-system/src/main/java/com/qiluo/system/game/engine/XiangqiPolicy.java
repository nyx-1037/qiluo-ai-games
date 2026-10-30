package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.require;

import com.qiluo.system.game.engine.XiangqiRules.Move;
import java.util.List;

/** 五级确定性 Alpha-Beta 搜索；固定节点预算，无墙钟、随机源、网络与跨调用缓存。 */
final class XiangqiPolicy {
  private static final int[] BUDGETS = {128, 512, 1_800, 5_000, 12_000};

  /** 不允许实例化策略入口。 */
  private XiangqiPolicy() {}

  /** 接收从公开视图提取的棋盘；先完整检查根节点必胜，再逐层加深。 */
  static Move choose(int[] board, int seat, int difficulty) {
    int level = EngineSupport.difficulty(difficulty);
    List<Move> root = XiangqiRules.ordered(board, seat, true);
    require(!root.isEmpty(), "当前席位没有合法动作");
    for (Move move : root) {
      int captured = XiangqiRules.make(board, move);
      boolean win = !XiangqiRules.hasLegal(board, 1 - seat);
      XiangqiRules.undo(board, move, captured);
      if (win) {
        return move;
      }
    }
    Search search = new Search(BUDGETS[level - 1]);
    Move best = root.get(0);
    for (int depth = 1; depth <= level; depth++) {
      int alpha = -XiangqiRules.MATE;
      Move completedBest = best;
      for (Move move : root) {
        int captured = XiangqiRules.make(board, move);
        int score = -search.score(board, 1 - seat, depth - 1,
            -XiangqiRules.MATE, -alpha, 1);
        XiangqiRules.undo(board, move, captured);
        if (search.exhausted) {
          break;
        }
        if (score > alpha) {
          alpha = score;
          completedBest = move;
        }
      }
      if (search.exhausted) {
        break;
      }
      // 只有完整搜索过整层才发布结果，预算用尽不偏爱先扫描的部分分支。
      best = completedBest;
    }
    return best;
  }

  /** 仅计算公开子力和位置；不根据私有重复历史或未发生的随机量评价。 */
  private static int evaluate(int[] board, int seat) {
    int total = 0;
    for (int square = 0; square < 90; square++) {
      int piece = board[square];
      if (piece == 0) {
        continue;
      }
      int kind = Math.abs(piece);
      int advancement = piece > 0 ? 9 - square / 9 : square / 9;
      int center = 4 - Math.abs(square % 9 - 4);
      int positional = switch (kind) {
        case 7 -> advancement * 6 + (advancement >= 5 ? 35 + center * 3 : 0);
        case 4 -> center * 8 + advancement * 2;
        case 5, 6 -> center * 3 + advancement;
        default -> 0;
      };
      total += (XiangqiRules.owns(piece, seat) ? 1 : -1)
          * (XiangqiRules.value(piece) + positional);
    }
    return total;
  }

  /** 单次搜索独占的预算计数器，不存在静态可变搜索状态。 */
  private static final class Search {
    private int remaining;
    private boolean exhausted;

    /** 节点预算包含叶节点，不含至多九十格完整根着法的固定规则扫描。 */
    private Search(int budget) {
      remaining = budget;
    }

    /** Negamax 搜索只调用数组规则；不递归调用公开 view/apply。 */
    private int score(int[] board, int seat, int depth, int alpha, int beta, int ply) {
      if (remaining == 0) {
        exhausted = true;
        return 0;
      }
      remaining--;
      if (depth == 0) {
        return XiangqiRules.hasLegal(board, seat)
            ? evaluate(board, seat) : -XiangqiRules.MATE + ply;
      }
      List<Move> moves = XiangqiRules.ordered(board, seat, false);
      if (moves.isEmpty()) {
        return -XiangqiRules.MATE + ply;
      }
      for (Move move : moves) {
        int captured = XiangqiRules.make(board, move);
        int value = -score(board, 1 - seat, depth - 1, -beta, -alpha, ply + 1);
        XiangqiRules.undo(board, move, captured);
        if (exhausted) {
          return 0;
        }
        if (value >= beta) {
          return value;
        }
        alpha = Math.max(alpha, value);
      }
      return alpha;
    }
  }
}
