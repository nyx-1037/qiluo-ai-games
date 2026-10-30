package com.qiluo.system.game.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 中文纵线棋谱；红黑均用中文数字，路数从己方右手边开始。 */
final class XiangqiNotation {
  private static final String NUMERALS = "一二三四五六七八九";
  private static final String RED = " 帅仕相马车炮兵";
  private static final String BLACK = " 将士象马车炮卒";

  /** 不允许实例化棋谱格式化工具。 */
  private XiangqiNotation() {}

  /** 必须使用走子前的棋盘，以便同路棋子位置仍可用于消歧。 */
  static String format(int[] board, XiangqiRules.Move move) {
    int piece = board[move.from()];
    boolean red = piece > 0;
    int kind = Math.abs(piece);
    int fromRow = move.from() / 9;
    int fromCol = move.from() % 9;
    int toRow = move.to() / 9;
    int toCol = move.to() % 9;
    String name = String.valueOf((red ? RED : BLACK).charAt(kind));
    List<Integer> sameFile = sameFile(board, piece, fromCol);
    String prefix = name + numeral(file(fromCol, red));
    // 仕相的标准棋谱可由目标路数区分，车马炮兵同路则必须标明前后。
    if (sameFile.size() > 1 && kind >= 4) {
      prefix = ordinal(sameFile.indexOf(move.from()), sameFile.size()) + name;
      if (kind == 7 && multiplePawnFiles(board, piece)) {
        // 多路叠兵采用“前兵九”等扩展纵线记谱，保留路数以免产生同名动作。
        prefix += numeral(file(fromCol, red));
      }
    }
    if (fromRow == toRow) {
      return prefix + "平" + numeral(file(toCol, red));
    }
    boolean advance = red ? toRow < fromRow : toRow > fromRow;
    int suffix = kind >= 2 && kind <= 4 ? file(toCol, red) : Math.abs(toRow - fromRow);
    return prefix + (advance ? "进" : "退") + numeral(suffix);
  }

  /** 同路同色同类棋子按前方到后方排列。 */
  private static List<Integer> sameFile(int[] board, int piece, int col) {
    List<Integer> result = new ArrayList<>();
    for (int row = 0; row < 10; row++) {
      if (board[row * 9 + col] == piece) {
        result.add(row * 9 + col);
      }
    }
    if (piece < 0) {
      result.sort(Comparator.reverseOrder());
    }
    return result;
  }

  /** 两路以上各自叠兵时单纯“前兵”不足以标识来源。 */
  private static boolean multiplePawnFiles(int[] board, int piece) {
    int stacked = 0;
    for (int col = 0; col < 9; col++) {
      stacked += sameFile(board, piece, col).size() > 1 ? 1 : 0;
    }
    return stacked > 1;
  }

  /** 前后之间恰有一子称中，更多中间子从前至后用二三四编号。 */
  private static String ordinal(int index, int count) {
    if (index == 0) {
      return "前";
    }
    if (index == count - 1) {
      return "后";
    }
    return count == 3 ? "中" : numeral(index + 1);
  }

  /** 固定服务端坐标转换为棋手视角的路数。 */
  private static int file(int col, boolean red) {
    return red ? 9 - col : col + 1;
  }

  /** 纵线与移动距离都位于一至九。 */
  private static String numeral(int number) {
    return String.valueOf(NUMERALS.charAt(number - 1));
  }
}
