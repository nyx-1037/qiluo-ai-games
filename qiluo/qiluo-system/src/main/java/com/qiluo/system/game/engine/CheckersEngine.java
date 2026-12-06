package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.active;
import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.base;
import static com.qiluo.system.game.engine.EngineSupport.fields;
import static com.qiluo.system.game.engine.EngineSupport.finish;
import static com.qiluo.system.game.engine.EngineSupport.first;
import static com.qiluo.system.game.engine.EngineSupport.object;
import static com.qiluo.system.game.engine.EngineSupport.projection;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.EngineSupport.seat;
import static com.qiluo.system.game.engine.EngineSupport.turn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 跳棋纯规则引擎：中国跳棋（17×17 六角星盘、弹珠走位与连跳）与国际跳棋（8×8、强制吃子与升王）。
 *
 * <p>席位零先行。中国跳棋以 1/2 编码双方弹珠、无效洞位为 -1；国际跳棋以 1/2 编码普通子、
 * 3/4 编码王棋。棋盘、计数、上一手与棋谱全部公开，合法走法不写入状态，
 * 仅在 {@link #legalActions} 与 {@link #view} 中即时计算。本引擎没有随机初始化，因此不读取种子。
 */
public final class CheckersEngine implements GameEngine {
  private static final String CN = "CN";
  private static final String INTL = "INTL";
  private static final int CN_SIZE = 17;
  private static final int CN_CENTER = 8;
  private static final int CN_GOAL = 10;
  private static final int CN_DRAW_PLIES = 400;
  private static final int CN_LIMIT = 12;
  private static final int CN_UNREACHABLE = 999;
  private static final int INTL_SIZE = 8;
  private static final int INTL_DRAW_PLIES = 80;
  private static final int INTL_LIMIT = 10;
  private static final int INTL_DEPTH = 3;
  private static final int[][] CN_STEPS = {{0, 1}, {-1, 1}, {-1, 0}, {0, -1}, {1, -1}, {1, 0}};
  private static final int[][] INTL_DIAGONALS = {{-1, -1}, {-1, 1}, {1, -1}, {1, 1}};
  private static final int[][] INTL_DOWN = {{1, -1}, {1, 1}};
  private static final int[][] INTL_UP = {{-1, -1}, {-1, 1}};
  /** 以下常量表在类加载时一次生成且永不修改，等价于只读配置。 */
  private static final boolean[][] CN_VALID = new boolean[CN_SIZE][CN_SIZE];
  private static final List<Point> CN_START_A;
  private static final List<Point> CN_START_B;
  private static final int[][] CN_GOAL_A = new int[CN_SIZE][CN_SIZE];
  private static final int[][] CN_GOAL_B = new int[CN_SIZE][CN_SIZE];

  static {
    for (int q = -4; q <= 4; q++) {
      for (int r = -4; r <= 4; r++) {
        if (Math.abs(q + r) <= 4) {
          hole(q, r);
        }
      }
    }
    List<int[]> arm = new ArrayList<>();
    for (int q = 5; q <= 8; q++) {
      for (int r = -4; r <= 4 - q; r++) {
        arm.add(new int[] {q, r});
      }
    }
    List<int[]> current = arm;
    for (int index = 0; index < 6; index++) {
      for (int[] point : current) {
        hole(point[0], point[1]);
      }
      current = rotate(current);
    }
    List<int[]> opposite = arm;
    for (int index = 0; index < 3; index++) {
      opposite = rotate(opposite);
    }
    CN_START_A = offset(arm);
    CN_START_B = offset(opposite);
    distances(CN_GOAL_A, CN_START_A);
    distances(CN_GOAL_B, CN_START_B);
  }

  /** 返回由共享契约注册的游戏类型。 */
  @Override
  public String type() {
    return "CHECKERS";
  }

  /** 跳棋没有随机初始化，因此不读取种子；默认变体为中国跳棋。 */
  @Override
  public ObjectNode initial(int playerCount, long seed) {
    return initial(playerCount, seed, CN);
  }

  /** 按目录变体创建初始局面；空变体取中国跳棋，其余取值一律拒绝。 */
  @Override
  public ObjectNode initial(int playerCount, long seed, String variant) {
    require(playerCount == 2, "跳棋仅支持两人对局");
    String value = variant == null || variant.isEmpty() ? CN : variant;
    require(CN.equals(value) || INTL.equals(value), "跳棋变体无效");
    boolean cn = CN.equals(value);
    int size = cn ? CN_SIZE : INTL_SIZE;
    int[][] board = new int[size][size];
    if (cn) {
      for (int row = 0; row < CN_SIZE; row++) {
        for (int col = 0; col < CN_SIZE; col++) {
          board[row][col] = CN_VALID[row][col] ? 0 : -1;
        }
      }
      for (Point point : CN_START_A) {
        board[point.row()][point.col()] = 1;
      }
      for (Point point : CN_START_B) {
        board[point.row()][point.col()] = 2;
      }
    } else {
      for (int row = 0; row < 3; row++) {
        for (int col = 0; col < INTL_SIZE; col++) {
          if ((row + col) % 2 == 1) {
            board[row][col] = 1;
          }
        }
      }
      for (int row = 5; row < INTL_SIZE; row++) {
        for (int col = 0; col < INTL_SIZE; col++) {
          if ((row + col) % 2 == 1) {
            board[row][col] = 2;
          }
        }
      }
    }
    ObjectNode state = base(type(), "PLAY");
    state.set("board", matrix(board));
    ObjectNode details = state.putObject("checkers");
    details.put("variant", value).put("size", size).put("mustCapture", false);
    details.putNull("lastMove");
    details.set("captured", numbers(0, 0));
    details.set("progress", numbers(0, 0));
    details.set("kings", numbers(0, 0));
    details.put("quietPlies", 0).put("ply", 0).put("endReason", "").put("notation", "");
    if (cn) {
      ObjectNode zones = details.putObject("zones");
      zones.set("startA", points(CN_START_A));
      zones.set("startB", points(CN_START_B));
    }
    return state;
  }

  /** 返回该席位全部合法走法；国际跳棋有吃子时只返回吃子路径。 */
  @Override
  public List<ObjectNode> legalActions(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    List<ObjectNode> result = new ArrayList<>();
    if (playable(state, seat)) {
      for (List<Point> path : paths(state, seat)) {
        result.add(move(path));
      }
    }
    return result;
  }

  /**
   * 候选动作按战术评分截断，避免把全量合法走法塞进模型上下文。
   *
   * <p>中国跳棋按到对方阵地的目标距离启发式取前十二；国际跳棋按三层 negamax 与子力评估取前十。
   */
  @Override
  public List<ObjectNode> candidateActions(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    List<ObjectNode> result = new ArrayList<>();
    if (playable(state, seat)) {
      String variant = variant(state);
      boolean cn = CN.equals(variant);
      List<Scored> scored = cn ? cnScored(board(state, variant), seat)
          : intlScored(board(state, variant), seat);
      scored.sort(Comparator.comparingDouble(Scored::score).reversed()
          .thenComparing(Scored::key));
      int limit = Math.min(cn ? CN_LIMIT : INTL_LIMIT, scored.size());
      for (int index = 0; index < limit; index++) {
        result.add(move(scored.get(index).path()));
      }
    }
    return result;
  }

  /** 深复制后严格校验路径，再更新棋盘、棋谱与胜负；非法输入不影响原状态与原动作。 */
  @Override
  public ObjectNode apply(ObjectNode state, int seat, ObjectNode action) {
    require(state != null, "局面不能为空");
    ObjectNode next = state.deepCopy();
    turn(next, type(), seat, 2);
    require("PLAY".equals(next.path("phase").asText()), "当前阶段不能走棋");
    String variant = variant(next);
    fields(action, "CHECKERS_MOVE", "path");
    List<Point> path = parsePath(action.path("path"), CN.equals(variant) ? CN_SIZE : INTL_SIZE);
    int[][] board = board(next, variant);
    if (CN.equals(variant)) {
      applyCn(next, board, seat, path);
    } else {
      applyIntl(next, board, seat, path);
    }
    return next;
  }

  /** 白名单投影：棋盘与规则快照公开，合法走法仅在本人回合暴露。 */
  @Override
  public ObjectNode view(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    String variant = variant(state);
    ObjectNode result = projection(state);
    result.set("board", matrix(board(state, variant)));
    result.set("checkers", detailsView(state, variant, seat));
    return result;
  }

  /** 模型的棋盘文本与公开快照一并提供，便于纯文本推理。 */
  @Override
  public ObjectNode modelView(ObjectNode state, int seat) {
    ObjectNode result = view(state, seat);
    String variant = variant(state);
    int[][] board = board(state, variant);
    result.put("boardText", CN.equals(variant) ? cnBoardText(board) : intlBoardText(board));
    return result;
  }

  /** 本地策略取候选中的首个走法；终局或无合法动作时抛出。 */
  @Override
  public ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty) {
    return first(candidateActions(state, seat));
  }

  private static boolean playable(ObjectNode state, int seat) {
    return active(state, seat) && "PLAY".equals(state.path("phase").asText());
  }

  private static List<List<Point>> paths(ObjectNode state, int seat) {
    String variant = variant(state);
    int[][] board = board(state, variant);
    return CN.equals(variant) ? cnPaths(board, seat) : intlPaths(board, seat);
  }

  private static String variant(ObjectNode state) {
    String variant = details(state).path("variant").asText();
    require(CN.equals(variant) || INTL.equals(variant), "跳棋变体无效");
    return variant;
  }

  private static ObjectNode details(ObjectNode state) {
    JsonNode source = state.path("checkers");
    require(source.isObject(), "跳棋局面缺少规则数据");
    return (ObjectNode) source;
  }

  private static int[][] board(ObjectNode state, String variant) {
    int size = CN.equals(variant) ? CN_SIZE : INTL_SIZE;
    JsonNode source = state.path("board");
    require(source.isArray() && source.size() == size, "棋盘尺寸不匹配");
    int[][] result = new int[size][size];
    for (int row = 0; row < size; row++) {
      JsonNode line = source.path(row);
      require(line.isArray() && line.size() == size, "棋盘尺寸不匹配");
      for (int col = 0; col < size; col++) {
        JsonNode cell = line.path(col);
        require(cell.isIntegralNumber() && cell.canConvertToInt(), "棋盘数据无效");
        result[row][col] = cell.intValue();
      }
    }
    return result;
  }

  private static List<Point> parsePath(JsonNode node, int size) {
    require(node != null && node.isArray() && node.size() >= 2, "跳棋路径至少包含起点与终点");
    List<Point> path = new ArrayList<>(node.size());
    for (JsonNode item : node) {
      require(item.isObject(), "跳棋路径字段无效");
      item.fieldNames().forEachRemaining(
          name -> require("row".equals(name) || "col".equals(name), "跳棋路径字段无效"));
      path.add(new Point(coordinate(item, "row", size), coordinate(item, "col", size)));
    }
    return path;
  }

  private static int coordinate(JsonNode point, String name, int size) {
    JsonNode value = point.get(name);
    require(value != null && value.isIntegralNumber() && value.canConvertToInt()
        && value.intValue() >= 0 && value.intValue() < size, "跳棋路径坐标无效");
    return value.intValue();
  }

  private static ObjectNode move(List<Point> path) {
    ObjectNode result = action("CHECKERS_MOVE");
    result.set("path", points(path));
    return result;
  }

  private static ArrayNode points(List<Point> path) {
    ArrayNode result = array();
    for (Point point : path) {
      result.add(object().put("row", point.row()).put("col", point.col()));
    }
    return result;
  }

  private static ArrayNode pointArray(JsonNode source) {
    ArrayNode result = array();
    for (JsonNode item : source) {
      result.add(object().put("row", item.path("row").asInt()).put("col", item.path("col").asInt()));
    }
    return result;
  }

  private static ArrayNode matrix(int[][] board) {
    ArrayNode result = array();
    for (int[] line : board) {
      ArrayNode cells = result.addArray();
      for (int value : line) {
        cells.add(value);
      }
    }
    return result;
  }

  private static ArrayNode numbers(int... values) {
    ArrayNode result = array();
    for (int value : values) {
      result.add(value);
    }
    return result;
  }

  private static ObjectNode lastMove(List<Point> path, List<Point> captures, boolean promoted) {
    ObjectNode result = object();
    result.set("path", points(path));
    result.set("captures", points(captures));
    result.put("promoted", promoted);
    return result;
  }

  private static void end(ObjectNode state, int winner, String reason) {
    finish(state, winner);
    details(state).put("endReason", reason);
  }

  private static String pathKey(List<Point> path) {
    StringBuilder result = new StringBuilder();
    for (Point point : path) {
      if (result.length() > 0) {
        result.append('|');
      }
      result.append(point.row()).append(',').append(point.col());
    }
    return result.toString();
  }

  private static String label(List<Point> path) {
    StringBuilder result = new StringBuilder();
    for (int index = 0; index < path.size(); index++) {
      if (index > 0) {
        result.append('\u2192');
      }
      Point point = path.get(index);
      result.append((char) ('A' + point.col())).append(point.row() + 1);
    }
    return result.toString();
  }

  private static String cnNotation(List<Point> path) {
    String result = label(path);
    return path.size() > 2 ? result + "（连跳 " + (path.size() - 1) + " 步）" : result;
  }

  private static String intlNotation(List<Point> path, int captures, boolean promoted) {
    String result = label(path);
    if (captures > 0) {
      result = result + "（吃 " + captures + " 子）";
    }
    return promoted ? result + "（升王）" : result;
  }

  private static int key(int row, int col, int size) {
    return row * size + col;
  }

  private static void hole(int q, int r) {
    if (q < -CN_CENTER || q > CN_CENTER || r < -CN_CENTER || r > CN_CENTER) {
      return;
    }
    CN_VALID[r + CN_CENTER][q + CN_CENTER] = true;
  }

  private static List<int[]> rotate(List<int[]> axial) {
    List<int[]> result = new ArrayList<>(axial.size());
    for (int[] point : axial) {
      result.add(new int[] {-point[1], point[0] + point[1]});
    }
    return result;
  }

  private static List<Point> offset(List<int[]> axial) {
    List<Point> result = new ArrayList<>(axial.size());
    for (int[] point : axial) {
      result.add(new Point(point[1] + CN_CENTER, point[0] + CN_CENTER));
    }
    return List.copyOf(result);
  }

  /** 目标阵地的最短步数表，供中国跳棋候选启发式使用。 */
  private static void distances(int[][] distance, List<Point> goals) {
    for (int[] line : distance) {
      Arrays.fill(line, CN_UNREACHABLE);
    }
    List<Point> queue = new ArrayList<>(goals);
    for (Point goal : goals) {
      distance[goal.row()][goal.col()] = 0;
    }
    for (int index = 0; index < queue.size(); index++) {
      Point point = queue.get(index);
      int current = distance[point.row()][point.col()];
      for (int[] step : CN_STEPS) {
        int row = point.row() + step[0];
        int col = point.col() + step[1];
        if (!cnValid(row, col) || distance[row][col] <= current + 1) {
          continue;
        }
        distance[row][col] = current + 1;
        queue.add(new Point(row, col));
      }
    }
  }

  private static boolean cnValid(int row, int col) {
    return row >= 0 && row < CN_SIZE && col >= 0 && col < CN_SIZE && CN_VALID[row][col];
  }

  private static int cnCount(int[][] board, List<Point> zone, int color) {
    int total = 0;
    for (Point point : zone) {
      if (board[point.row()][point.col()] == color) {
        total++;
      }
    }
    return total;
  }

  private static int[] direction(int[][] steps, Point from, Point to, int scale) {
    for (int[] step : steps) {
      if (to.row() == from.row() + step[0] * scale && to.col() == from.col() + step[1] * scale) {
        return step;
      }
    }
    return null;
  }

  /** 中国跳棋：全部单步与连跳路径，连跳不得重复经过同一洞。 */
  private static List<List<Point>> cnPaths(int[][] board, int seat) {
    List<List<Point>> paths = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    int color = seat + 1;
    for (int row = 0; row < CN_SIZE; row++) {
      for (int col = 0; col < CN_SIZE; col++) {
        if (board[row][col] != color) {
          continue;
        }
        for (int[] step : CN_STEPS) {
          int nextRow = row + step[0];
          int nextCol = col + step[1];
          if (cnValid(nextRow, nextCol) && board[nextRow][nextCol] == 0) {
            addPath(paths, seen, List.of(new Point(row, col), new Point(nextRow, nextCol)));
          }
        }
        Set<Integer> visited = new HashSet<>();
        visited.add(key(row, col, CN_SIZE));
        cnJump(board, paths, seen, List.of(new Point(row, col)), visited);
      }
    }
    return paths;
  }

  private static void cnJump(int[][] board, List<List<Point>> paths, Set<String> seen,
      List<Point> path, Set<Integer> visited) {
    Point last = path.get(path.size() - 1);
    for (int[] step : CN_STEPS) {
      int midRow = last.row() + step[0];
      int midCol = last.col() + step[1];
      int landRow = last.row() + step[0] * 2;
      int landCol = last.col() + step[1] * 2;
      if (!cnValid(midRow, midCol) || board[midRow][midCol] == 0) {
        continue;
      }
      if (!cnValid(landRow, landCol) || board[landRow][landCol] != 0) {
        continue;
      }
      if (visited.contains(key(landRow, landCol, CN_SIZE))) {
        continue;
      }
      List<Point> next = new ArrayList<>(path);
      next.add(new Point(landRow, landCol));
      addPath(paths, seen, next);
      Set<Integer> nextVisited = new HashSet<>(visited);
      nextVisited.add(key(landRow, landCol, CN_SIZE));
      cnJump(board, paths, seen, next, nextVisited);
    }
  }

  private static void addPath(List<List<Point>> paths, Set<String> seen, List<Point> path) {
    if (seen.add(pathKey(path))) {
      paths.add(path);
    }
  }

  private static void applyCn(ObjectNode next, int[][] board, int seat, List<Point> path) {
    int color = seat + 1;
    Point start = path.get(0);
    require(board[start.row()][start.col()] == color, "起点必须是己方弹珠");
    Set<Integer> visited = new HashSet<>();
    visited.add(key(start.row(), start.col(), CN_SIZE));
    for (int index = 1; index < path.size(); index++) {
      Point from = path.get(index - 1);
      Point to = path.get(index);
      require(cnValid(to.row(), to.col()) && board[to.row()][to.col()] == 0,
          "落点必须是空置的合法洞位");
      require(!visited.contains(key(to.row(), to.col(), CN_SIZE)), "连跳不能重复经过同一洞");
      int[] step = direction(CN_STEPS, from, to, 1);
      int[] jump = direction(CN_STEPS, from, to, 2);
      if (path.size() > 2) {
        require(jump != null, "连跳路径每一步都必须是跳跃");
      } else {
        require(step != null || jump != null, "跳棋只能走一步或跳跃");
      }
      if (jump != null) {
        int midRow = from.row() + jump[0];
        int midCol = from.col() + jump[1];
        require(cnValid(midRow, midCol) && board[midRow][midCol] != 0, "跳跃必须越过一枚棋子");
      }
      visited.add(key(to.row(), to.col(), CN_SIZE));
    }
    Point end = path.get(path.size() - 1);
    board[start.row()][start.col()] = 0;
    board[end.row()][end.col()] = color;
    next.set("board", matrix(board));
    ObjectNode details = details(next);
    details.set("lastMove", lastMove(path, List.of(), false));
    details.put("ply", details.path("ply").asInt() + 1);
    details.put("notation", cnNotation(path));
    details.put("mustCapture", false);
    int[] progress = {cnCount(board, CN_START_B, 1), cnCount(board, CN_START_A, 2)};
    details.set("progress", numbers(progress[0], progress[1]));
    next.put("turn", 1 - seat);
    if (progress[0] >= CN_GOAL) {
      end(next, 0, "全部弹珠进入对方阵地");
    } else if (progress[1] >= CN_GOAL) {
      end(next, 1, "全部弹珠进入对方阵地");
    } else if (details.path("ply").asInt() >= CN_DRAW_PLIES) {
      end(next, -1, "400 手未分胜负，判和");
    } else if (cnPaths(board, 1 - seat).isEmpty()) {
      end(next, -1, "无合法移动，判和");
    }
  }

  private static boolean intlInside(int row, int col) {
    return row >= 0 && row < INTL_SIZE && col >= 0 && col < INTL_SIZE;
  }

  private static int intlColor(int piece) {
    return piece > 2 ? piece - 2 : piece;
  }

  private static boolean intlKing(int piece) {
    return piece > 2;
  }

  private static boolean intlOwn(int piece, int seat) {
    return piece != 0 && intlColor(piece) == seat + 1;
  }

  private static boolean intlOpponent(int piece, int seat) {
    return piece != 0 && intlColor(piece) != seat + 1;
  }

  private static int intlPromotionRow(int seat) {
    return seat == 0 ? INTL_SIZE - 1 : 0;
  }

  private static int[][] intlDirs(int seat, boolean king) {
    if (king) {
      return INTL_DIAGONALS;
    }
    return seat == 0 ? INTL_DOWN : INTL_UP;
  }

  private static int intlCount(int[][] board, int seat) {
    int total = 0;
    for (int[] line : board) {
      for (int piece : line) {
        if (intlOwn(piece, seat)) {
          total++;
        }
      }
    }
    return total;
  }

  private static int intlKings(int[][] board, int seat) {
    int total = 0;
    for (int[] line : board) {
      for (int piece : line) {
        if (intlOwn(piece, seat) && intlKing(piece)) {
          total++;
        }
      }
    }
    return total;
  }

  private static List<Point> intlCapturePoints(List<Point> path) {
    List<Point> result = new ArrayList<>();
    for (int index = 1; index < path.size(); index++) {
      Point from = path.get(index - 1);
      Point to = path.get(index);
      if (Math.abs(to.row() - from.row()) == 2) {
        result.add(new Point((from.row() + to.row()) / 2, (from.col() + to.col()) / 2));
      }
    }
    return result;
  }

  /** 国际跳棋：有吃子时只返回吃子路径，连吃必须走到不能再吃。 */
  private static List<List<Point>> intlPaths(int[][] board, int seat) {
    List<List<Point>> captures = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (int row = 0; row < INTL_SIZE; row++) {
      for (int col = 0; col < INTL_SIZE; col++) {
        if (!intlOwn(board[row][col], seat)) {
          continue;
        }
        for (List<Point> path : intlCaptures(board, seat, row, col)) {
          addPath(captures, seen, path);
        }
      }
    }
    if (!captures.isEmpty()) {
      return captures;
    }
    List<List<Point>> moves = new ArrayList<>();
    for (int row = 0; row < INTL_SIZE; row++) {
      for (int col = 0; col < INTL_SIZE; col++) {
        int piece = board[row][col];
        if (!intlOwn(piece, seat)) {
          continue;
        }
        for (int[] direction : intlDirs(seat, intlKing(piece))) {
          int nextRow = row + direction[0];
          int nextCol = col + direction[1];
          if (intlInside(nextRow, nextCol) && board[nextRow][nextCol] == 0) {
            moves.add(List.of(new Point(row, col), new Point(nextRow, nextCol)));
          }
        }
      }
    }
    return moves;
  }

  private static List<List<Point>> intlCaptures(int[][] board, int seat, int row, int col) {
    List<List<Point>> results = new ArrayList<>();
    Set<Integer> visited = new HashSet<>();
    visited.add(key(row, col, INTL_SIZE));
    intlCaptureDfs(board, seat, intlKing(board[row][col]), row, col,
        List.of(new Point(row, col)), new HashSet<>(), visited, results);
    return results;
  }

  private static void intlCaptureDfs(int[][] board, int seat, boolean king, int row, int col,
      List<Point> path, Set<Integer> captured, Set<Integer> visited, List<List<Point>> results) {
    boolean extended = false;
    for (int[] direction : intlDirs(seat, king)) {
      int midRow = row + direction[0];
      int midCol = col + direction[1];
      int landRow = row + direction[0] * 2;
      int landCol = col + direction[1] * 2;
      if (!intlInside(midRow, midCol) || !intlInside(landRow, landCol)) {
        continue;
      }
      if (!intlOpponent(board[midRow][midCol], seat)
          || captured.contains(key(midRow, midCol, INTL_SIZE))) {
        continue;
      }
      if (board[landRow][landCol] != 0
          && !captured.contains(key(landRow, landCol, INTL_SIZE))) {
        continue;
      }
      if (visited.contains(key(landRow, landCol, INTL_SIZE))) {
        continue;
      }
      boolean promoted = !king && landRow == intlPromotionRow(seat);
      List<Point> nextPath = new ArrayList<>(path);
      nextPath.add(new Point(landRow, landCol));
      Set<Integer> nextCaptured = new HashSet<>(captured);
      nextCaptured.add(key(midRow, midCol, INTL_SIZE));
      Set<Integer> nextVisited = new HashSet<>(visited);
      nextVisited.add(key(landRow, landCol, INTL_SIZE));
      extended = true;
      if (promoted) {
        // 升王立即结束本回合，不再继续连吃。
        results.add(nextPath);
        continue;
      }
      intlCaptureDfs(board, seat, king, landRow, landCol, nextPath, nextCaptured, nextVisited,
          results);
    }
    if (!extended && path.size() > 1) {
      results.add(path);
    }
  }

  private static Applied intlApply(int[][] board, int seat, List<Point> path) {
    int[][] next = new int[INTL_SIZE][];
    for (int row = 0; row < INTL_SIZE; row++) {
      next[row] = board[row].clone();
    }
    Point start = path.get(0);
    Point end = path.get(path.size() - 1);
    int piece = next[start.row()][start.col()];
    next[start.row()][start.col()] = 0;
    for (Point point : intlCapturePoints(path)) {
      next[point.row()][point.col()] = 0;
    }
    boolean promoted = !intlKing(piece) && end.row() == intlPromotionRow(seat);
    next[end.row()][end.col()] = promoted ? seat + 3 : piece;
    return new Applied(next, promoted);
  }

  private static boolean intlMustCapture(int[][] board, int seat) {
    for (List<Point> path : intlPaths(board, seat)) {
      if (!intlCapturePoints(path).isEmpty()) {
        return true;
      }
    }
    return false;
  }

  private static void applyIntl(ObjectNode next, int[][] board, int seat, List<Point> path) {
    String key = pathKey(path);
    boolean legal = false;
    for (List<Point> candidate : intlPaths(board, seat)) {
      if (pathKey(candidate).equals(key)) {
        legal = true;
        break;
      }
    }
    require(legal, "该跳棋走法不合法，或未完成强制连吃");
    List<Point> captures = intlCapturePoints(path);
    Applied applied = intlApply(board, seat, path);
    int[][] result = applied.board();
    next.set("board", matrix(result));
    ObjectNode details = details(next);
    int[] captured = {details.path("captured").path(0).asInt(),
        details.path("captured").path(1).asInt()};
    captured[seat] += captures.size();
    details.set("captured", numbers(captured[0], captured[1]));
    details.set("lastMove", lastMove(path, captures, applied.promoted()));
    details.put("quietPlies", captures.isEmpty() && !applied.promoted()
        ? details.path("quietPlies").asInt() + 1 : 0);
    details.put("ply", details.path("ply").asInt() + 1);
    details.set("kings", numbers(intlKings(result, 0), intlKings(result, 1)));
    details.put("notation", intlNotation(path, captures.size(), applied.promoted()));
    details.put("mustCapture", false);
    next.put("turn", 1 - seat);
    int mover = 1 - seat;
    if (intlCount(result, mover) == 0) {
      end(next, seat, "吃光对方棋子");
    } else if (intlPaths(result, mover).isEmpty()) {
      end(next, seat, "对方无合法移动");
    } else if (details.path("quietPlies").asInt() >= INTL_DRAW_PLIES) {
      end(next, -1, "80 手无吃子或升王，判和");
    } else {
      details.put("mustCapture", intlMustCapture(result, mover));
    }
  }

  private static List<Scored> cnScored(int[][] board, int seat) {
    int[][] goal = seat == 0 ? CN_GOAL_B : CN_GOAL_A;
    List<Scored> result = new ArrayList<>();
    for (List<Point> path : cnPaths(board, seat)) {
      Point from = path.get(0);
      Point to = path.get(path.size() - 1);
      double score = (double) goal[from.row()][from.col()] - goal[to.row()][to.col()]
          + (path.size() - 1) * 0.5;
      result.add(new Scored(path, score, pathKey(path)));
    }
    return result;
  }

  private static List<Scored> intlScored(int[][] board, int seat) {
    List<Scored> result = new ArrayList<>();
    for (List<Point> path : intlPaths(board, seat)) {
      int[][] next = intlApply(board, seat, path).board();
      double score = -intlSearch(next, 1 - seat, INTL_DEPTH, Double.NEGATIVE_INFINITY,
          Double.POSITIVE_INFINITY);
      result.add(new Scored(path, score, pathKey(path)));
    }
    return result;
  }

  /** 固定三层、无时钟与随机性的 negamax；无合法移动按失败计分。 */
  private static double intlSearch(int[][] board, int seat, int depth, double alpha, double beta) {
    List<List<Point>> moves = intlPaths(board, seat);
    if (moves.isEmpty()) {
      return -100000 + (4 - depth);
    }
    if (depth <= 0) {
      return intlEvaluate(board, seat);
    }
    moves.sort(Comparator.comparingInt((List<Point> path) -> path.size()).reversed());
    double best = Double.NEGATIVE_INFINITY;
    for (List<Point> move : moves) {
      int[][] next = intlApply(board, seat, move).board();
      double score = -intlSearch(next, 1 - seat, depth - 1, -beta, -alpha);
      if (score > best) {
        best = score;
      }
      if (best > alpha) {
        alpha = best;
      }
      if (alpha >= beta) {
        break;
      }
    }
    return best;
  }

  private static double intlEvaluate(int[][] board, int seat) {
    double score = 0;
    for (int row = 0; row < INTL_SIZE; row++) {
      for (int col = 0; col < INTL_SIZE; col++) {
        int piece = board[row][col];
        if (piece == 0) {
          continue;
        }
        int color = intlColor(piece);
        double sign = color == seat + 1 ? 1 : -1;
        boolean king = intlKing(piece);
        double value = king ? 175 : 100;
        if (!king) {
          value += (color == 1 ? row : INTL_SIZE - 1 - row) * 4;
        }
        value += 3 - (Math.abs(3.5 - row) + Math.abs(3.5 - col)) / 2;
        if (!king && row == (color == 1 ? 0 : INTL_SIZE - 1)) {
          value += 8;
        }
        score += sign * value;
      }
    }
    return score;
  }

  private static ObjectNode detailsView(ObjectNode state, String variant, int seat) {
    JsonNode source = state.path("checkers");
    boolean cn = CN.equals(variant);
    ObjectNode details = object();
    details.put("variant", variant).put("size", cn ? CN_SIZE : INTL_SIZE)
        .put("mustCapture", source.path("mustCapture").asBoolean());
    JsonNode lastMove = source.path("lastMove");
    if (lastMove.isObject()) {
      ObjectNode last = details.putObject("lastMove");
      last.set("path", pointArray(lastMove.path("path")));
      last.set("captures", pointArray(lastMove.path("captures")));
      last.put("promoted", lastMove.path("promoted").asBoolean());
    } else {
      details.putNull("lastMove");
    }
    details.set("captured", numbers(source.path("captured").path(0).asInt(),
        source.path("captured").path(1).asInt()));
    details.set("progress", numbers(source.path("progress").path(0).asInt(),
        source.path("progress").path(1).asInt()));
    details.set("kings", numbers(source.path("kings").path(0).asInt(),
        source.path("kings").path(1).asInt()));
    details.put("quietPlies", source.path("quietPlies").asInt())
        .put("ply", source.path("ply").asInt())
        .put("endReason", source.path("endReason").asText())
        .put("notation", source.path("notation").asText());
    if (cn) {
      ObjectNode zones = details.putObject("zones");
      zones.set("startA", points(CN_START_A));
      zones.set("startB", points(CN_START_B));
    }
    ArrayNode legal = details.putArray("legalMoves");
    if (playable(state, seat)) {
      for (List<Point> path : paths(state, seat)) {
        legal.add(move(path));
      }
    }
    return details;
  }

  private static String rowLabel(int row) {
    return row + 1 < 10 ? " " + (row + 1) : String.valueOf(row + 1);
  }

  private static String cnBoardText(int[][] board) {
    StringBuilder result = new StringBuilder("     ");
    for (int col = 0; col < CN_SIZE; col++) {
      if (col > 0) {
        result.append(' ');
      }
      result.append((char) ('A' + col));
    }
    for (int row = 0; row < CN_SIZE; row++) {
      result.append('\n').append(rowLabel(row)).append("  ");
      for (int col = 0; col < CN_SIZE; col++) {
        if (col > 0) {
          result.append(' ');
        }
        int value = board[row][col];
        result.append(value == -1 ? '-' : value == 0 ? '\u00B7' : value == 1 ? 'A' : 'B');
      }
    }
    return result.toString();
  }

  private static String intlBoardText(int[][] board) {
    StringBuilder result = new StringBuilder("    A B C D E F G H");
    for (int row = 0; row < INTL_SIZE; row++) {
      result.append('\n').append(rowLabel(row)).append("  ");
      for (int col = 0; col < INTL_SIZE; col++) {
        if (col > 0) {
          result.append(' ');
        }
        if ((row + col) % 2 != 1) {
          result.append('-');
          continue;
        }
        int value = board[row][col];
        result.append(value == 1 ? 'b' : value == 3 ? 'B' : value == 2 ? 'w' : value == 4 ? 'W'
            : '\u00B7');
      }
    }
    return result.toString();
  }

  /** 路径上的一个洞位，仅存在于单次调用内。 */
  private record Point(int row, int col) {}

  /** 走子后的棋盘与升王标记，仅存在于单次调用内。 */
  private record Applied(int[][] board, boolean promoted) {}

  /** 候选评分，仅存在于一次调用中的搜索结果，不持有外部状态。 */
  private record Scored(List<Point> path, double score, String key) {}
}
