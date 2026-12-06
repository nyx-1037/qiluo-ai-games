package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.active;
import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.base;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 围棋纯规则引擎：九路、十三路与十九路，黑先，支持提子、简单劫、虚着终局数子与认输。
 *
 * <p>席位零为黑子且编码为一，席位一为白子且编码为二。棋盘、提子数、劫点、棋谱与终局数子结果公开，
 * 合法落点不写入状态，仅在 legalActions、candidateActions 与 view 中即时计算。
 */
public final class GoEngine implements GameEngine {
  private static final String COLUMNS = "ABCDEFGHJKLMNOPQRST";
  private static final double KOMI = 6.5;
  private static final int CANDIDATES = 16;
  private static final String PASS_REASON = "双方连续虚着，数子终局";
  private static final String RESIGN_REASON = "认输";
  private static final int[][] DIRECTIONS = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
  private static final int[][] DIAGONALS = {{-1, -1}, {-1, 1}, {1, -1}, {1, 1}};
  private static final int[] PREFERRED_SMALL = {0, 1, 4, 3, 1, 0, 0};
  private static final int[] PREFERRED_LARGE = {0, 0, 2, 5, 4, 2, 0};

  /** 返回由共享契约注册的游戏类型。 */
  @Override
  public String type() {
    return "GO";
  }

  /** 围棋没有随机初始化，因此不读取种子；默认九路。 */
  @Override
  public ObjectNode initial(int playerCount, long seed) {
    return initial(playerCount, seed, null);
  }

  /** 按目录变体创建空盘；变体只能是九、十三或十九路。 */
  @Override
  public ObjectNode initial(int playerCount, long seed, String variant) {
    require(playerCount == 2, "围棋必须为两人");
    int size = size(variant);
    ObjectNode state = base(type(), "PLAY");
    state.set("board", matrix(new int[size][size]));
    ObjectNode details = state.putObject("go");
    details.put("size", size);
    details.putArray("captures").add(0).add(0);
    details.putNull("koPoint");
    details.put("passes", 0);
    details.put("moveNumber", 0);
    details.putNull("lastMove");
    details.put("endReason", "");
    details.put("notation", "");
    return state;
  }

  /** 全部合法落点外加虚着与认输；非当前席位或终局返回空列表。 */
  @Override
  public List<ObjectNode> legalActions(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    List<ObjectNode> actions = new ArrayList<>();
    if (!playing(state, seat)) {
      return actions;
    }
    for (int[] point : legalPoints(state, seat)) {
      actions.add(place(point[0], point[1]));
    }
    actions.add(action("GO_PASS"));
    actions.add(action("GO_RESIGN"));
    return actions;
  }

  /** 按战术评分截断到十六个落点；只填自己的眼位时应停一手。 */
  @Override
  public List<ObjectNode> candidateActions(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    List<ObjectNode> actions = new ArrayList<>();
    if (!playing(state, seat)) {
      return actions;
    }
    List<int[]> points = legalPoints(state, seat);
    if (points.isEmpty()) {
      actions.add(action("GO_PASS"));
      return actions;
    }
    int[][] board = board(state);
    JsonNode details = state.path("go");
    List<Candidate> scored = new ArrayList<>();
    for (int[] point : points) {
      double score = moveScore(board, details, point[0], point[1], seat);
      scored.add(new Candidate(point[0], point[1], score));
    }
    scored.sort(Comparator.comparingDouble(Candidate::score).reversed()
        .thenComparingInt(Candidate::row).thenComparingInt(Candidate::col));
    for (Candidate candidate : scored.subList(0, Math.min(CANDIDATES, scored.size()))) {
      actions.add(place(candidate.row(), candidate.col()));
    }
    if (shouldPass(board, details.path("passes").asInt(), points, seat + 1)) {
      actions.add(0, action("GO_PASS"));
    }
    return actions;
  }

  /** 深复制后严格验证动作，先提子再判自杀，并维护劫点、棋谱与数子终局。 */
  @Override
  public ObjectNode apply(ObjectNode state, int seat, ObjectNode action) {
    require(state != null, "局面不能为空");
    ObjectNode next = state.deepCopy();
    turn(next, type(), seat, 2);
    require("PLAY".equals(next.path("phase").asText()), "当前阶段不能落子");
    ObjectNode details = (ObjectNode) next.path("go");
    String kind = action == null ? "" : action.path("type").asText("");
    if ("GO_RESIGN".equals(kind)) {
      fields(action, "GO_RESIGN");
      details.put("notation", RESIGN_REASON);
      score(next, RESIGN_REASON, 1 - seat);
      return next;
    }
    if ("GO_PASS".equals(kind)) {
      fields(action, "GO_PASS");
      details.put("passes", details.path("passes").asInt() + 1).putNull("koPoint");
      details.put("notation", "虚着");
      next.put("turn", 1 - seat);
      if (details.path("passes").asInt() >= 2) {
        score(next, PASS_REASON, -1);
      }
      return next;
    }
    fields(action, "GO_PLACE", "row", "col");
    int size = details.path("size").asInt();
    int row = integer(action, "row", 0, size - 1);
    int col = integer(action, "col", 0, size - 1);
    int[][] board = board(next);
    require(board[row][col] == 0, "落点已有棋子");
    JsonNode ko = details.path("koPoint");
    require(!(ko.isObject() && ko.path("row").asInt() == row && ko.path("col").asInt() == col),
        "该点正在打劫，不能立即回提");
    Simulation simulation = simulate(board, row, col, seat + 1);
    require(simulation != null, "该点是自杀禁着");
    next.set("board", matrix(simulation.board()));
    int black = details.path("captures").path(0).asInt();
    int white = details.path("captures").path(1).asInt();
    int captured = simulation.captured().size();
    details.putArray("captures").add(seat == 0 ? black + captured : black)
        .add(seat == 1 ? white + captured : white);
    if (captured == 1 && simulation.liberties() == 1) {
      int[] stone = simulation.captured().get(0);
      details.set("koPoint", object().put("row", stone[0]).put("col", stone[1]));
    } else {
      details.putNull("koPoint");
    }
    details.set("lastMove", object().put("row", row).put("col", col));
    details.put("moveNumber", details.path("moveNumber").asInt() + 1);
    details.put("passes", 0);
    details.put("notation", (seat == 0 ? "黑" : "白") + " " + label(row, col));
    next.put("turn", 1 - seat);
    return next;
  }

  /** 对棋盘和围棋信息逐层白名单投影，仅本人当前回合暴露合法落点。 */
  @Override
  public ObjectNode view(ObjectNode state, int seat) {
    return visible(state, seat);
  }

  /** 模型视图在公开投影之外附带紧凑棋盘文本。 */
  @Override
  public ObjectNode modelView(ObjectNode state, int seat) {
    ObjectNode visible = visible(state, seat);
    visible.put("boardText", boardText(visible));
    return visible;
  }

  /** 本地策略取评分最高的候选；难度与性格不改变合法性。 */
  @Override
  public ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty) {
    return first(candidateActions(state, seat));
  }

  /** 只重建已约定字段，嵌套未知字段同样不传播。 */
  private ObjectNode visible(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    JsonNode source = state.path("go");
    int size = source.path("size").asInt();
    ObjectNode result = projection(state, "board");
    ObjectNode details = result.putObject("go").put("size", size);
    details.putArray("captures").add(source.path("captures").path(0).asInt())
        .add(source.path("captures").path(1).asInt());
    point(details, "koPoint", source.path("koPoint"));
    details.put("passes", source.path("passes").asInt());
    details.put("moveNumber", source.path("moveNumber").asInt());
    point(details, "lastMove", source.path("lastMove"));
    details.put("endReason", source.path("endReason").asText());
    details.put("notation", source.path("notation").asText());
    if (state.path("finished").asBoolean()) {
      int[][] territory = new int[size][size];
      JsonNode territorySource = source.path("territory");
      for (int row = 0; row < size; row++) {
        for (int col = 0; col < size; col++) {
          territory[row][col] = territorySource.path(row).path(col).asInt();
        }
      }
      details.set("territory", matrix(territory));
      JsonNode scoreSource = source.path("score");
      ObjectNode score = details.putObject("score");
      score.put("black", scoreSource.path("black").asInt());
      score.put("white", scoreSource.path("white").asDouble());
      score.put("komi", scoreSource.path("komi").asDouble());
      score.put("result", scoreSource.path("result").asText());
    }
    ArrayNode points = details.putArray("legalPoints");
    if (playing(state, seat)) {
      for (int[] point : legalPoints(state, seat)) {
        points.add(object().put("row", point[0]).put("col", point[1]));
      }
    }
    return result;
  }

  /** 变体为空取九路，其余必须是白名单中的路数。 */
  private static int size(String variant) {
    if (variant == null || variant.isEmpty()) {
      return 9;
    }
    require("9".equals(variant) || "13".equals(variant) || "19".equals(variant), "围棋棋盘规格无效");
    return Integer.parseInt(variant);
  }

  private static boolean playing(ObjectNode state, int seat) {
    return active(state, seat) && "PLAY".equals(state.path("phase").asText());
  }

  private static ObjectNode place(int row, int col) {
    return action("GO_PLACE").put("row", row).put("col", col);
  }

  /** 坐标缺省时写空值，避免把历史复制或私有字段带给用户。 */
  private static void point(ObjectNode target, String name, JsonNode source) {
    if (source.isObject()) {
      target.set(name, object().put("row", source.path("row").asInt()).put("col", source.path("col").asInt()));
    } else {
      target.putNull(name);
    }
  }

  /** 落子坐标的棋谱标签，列字母跳过 I。 */
  private static String label(int row, int col) {
    return COLUMNS.charAt(col) + String.valueOf(row + 1);
  }

  private static int[][] board(ObjectNode state) {
    int size = state.path("go").path("size").asInt();
    int[][] result = new int[size][size];
    JsonNode source = state.path("board");
    for (int row = 0; row < size; row++) {
      for (int col = 0; col < size; col++) {
        result[row][col] = source.path(row).path(col).asInt();
      }
    }
    return result;
  }

  private static ArrayNode matrix(int[][] board) {
    ArrayNode result = array();
    for (int[] line : board) {
      ArrayNode cells = result.addArray();
      for (int cell : line) {
        cells.add(cell);
      }
    }
    return result;
  }

  private static boolean inside(int size, int row, int col) {
    return row >= 0 && col >= 0 && row < size && col < size;
  }

  /** 当前席位的全部合法落点；劫点与自杀禁着即时排除。 */
  private static List<int[]> legalPoints(ObjectNode state, int seat) {
    int[][] board = board(state);
    int size = board.length;
    JsonNode ko = state.path("go").path("koPoint");
    List<int[]> points = new ArrayList<>();
    for (int row = 0; row < size; row++) {
      for (int col = 0; col < size; col++) {
        if (board[row][col] != 0) {
          continue;
        }
        if (ko.isObject() && ko.path("row").asInt() == row && ko.path("col").asInt() == col) {
          continue;
        }
        if (simulate(board, row, col, seat + 1) == null) {
          continue;
        }
        points.add(new int[] {row, col});
      }
    }
    return points;
  }

  /** 试落一子并返回提子后的局面；禁着返回空。 */
  private static Simulation simulate(int[][] board, int row, int col, int color) {
    if (board[row][col] != 0) {
      return null;
    }
    int size = board.length;
    int[][] next = new int[size][];
    for (int line = 0; line < size; line++) {
      next[line] = board[line].clone();
    }
    next[row][col] = color;
    List<int[]> captured = new ArrayList<>();
    for (int[] direction : DIRECTIONS) {
      int nextRow = row + direction[0];
      int nextCol = col + direction[1];
      if (!inside(size, nextRow, nextCol) || next[nextRow][nextCol] != 3 - color) {
        continue;
      }
      Group group = groupAt(next, nextRow, nextCol);
      if (group.liberties() > 0) {
        continue;
      }
      for (int[] stone : group.stones()) {
        next[stone[0]][stone[1]] = 0;
        captured.add(stone);
      }
    }
    Group own = groupAt(next, row, col);
    if (own.liberties() == 0) {
      return null;
    }
    return new Simulation(next, captured, own.liberties());
  }

  /** 连通的同色棋块及其气数。 */
  private static Group groupAt(int[][] board, int row, int col) {
    int size = board.length;
    int color = board[row][col];
    List<int[]> stones = new ArrayList<>();
    boolean[][] seen = new boolean[size][size];
    boolean[][] libertySeen = new boolean[size][size];
    int liberties = 0;
    Deque<int[]> stack = new ArrayDeque<>();
    stack.push(new int[] {row, col});
    while (!stack.isEmpty()) {
      int[] current = stack.pop();
      if (seen[current[0]][current[1]]) {
        continue;
      }
      seen[current[0]][current[1]] = true;
      stones.add(current);
      for (int[] direction : DIRECTIONS) {
        int nextRow = current[0] + direction[0];
        int nextCol = current[1] + direction[1];
        if (!inside(size, nextRow, nextCol)) {
          continue;
        }
        int value = board[nextRow][nextCol];
        if (value == 0) {
          if (!libertySeen[nextRow][nextCol]) {
            libertySeen[nextRow][nextCol] = true;
            liberties++;
          }
        } else if (value == color && !seen[nextRow][nextCol]) {
          stack.push(new int[] {nextRow, nextCol});
        }
      }
    }
    return new Group(stones, liberties);
  }

  /** 只剩一口气的棋块数量。 */
  private static int atariCount(int[][] board, int color) {
    int size = board.length;
    boolean[][] seen = new boolean[size][size];
    int count = 0;
    for (int row = 0; row < size; row++) {
      for (int col = 0; col < size; col++) {
        if (board[row][col] != color || seen[row][col]) {
          continue;
        }
        Group group = groupAt(board, row, col);
        for (int[] stone : group.stones()) {
          seen[stone[0]][stone[1]] = true;
        }
        if (group.liberties() == 1) {
          count++;
        }
      }
    }
    return count;
  }

  /** 单个真眼：四邻同色且对角多数同色或出界。 */
  private static boolean isEye(int[][] board, int row, int col, int color) {
    int size = board.length;
    if (row <= 0 || row >= size - 1 || col <= 0 || col >= size - 1) {
      return false;
    }
    for (int[] direction : DIRECTIONS) {
      if (board[row + direction[0]][col + direction[1]] != color) {
        return false;
      }
    }
    int friendly = 0;
    for (int[] diagonal : DIAGONALS) {
      int nextRow = row + diagonal[0];
      int nextCol = col + diagonal[1];
      if (!inside(size, nextRow, nextCol)) {
        friendly++;
      } else if (board[nextRow][nextCol] == color) {
        friendly++;
      }
    }
    return friendly >= 3;
  }

  /** 落点战术评分：提子、打吃、气数、连接、靠近上一手与金角银边。 */
  private static double moveScore(int[][] board, JsonNode details, int row, int col, int seat) {
    Simulation simulation = simulate(board, row, col, seat + 1);
    if (simulation == null) {
      return Double.NEGATIVE_INFINITY;
    }
    int size = board.length;
    int color = seat + 1;
    double score = simulation.captured().size() * 40;
    score += simulation.liberties() == 1 ? -60 : simulation.liberties() * 2;
    score += atariCount(simulation.board(), 3 - color) * 8;
    for (int[] direction : DIRECTIONS) {
      int nextRow = row + direction[0];
      int nextCol = col + direction[1];
      if (inside(size, nextRow, nextCol) && board[nextRow][nextCol] == color) {
        score += 3;
      }
    }
    JsonNode last = details.path("lastMove");
    if (last.isObject() && Math.abs(last.path("row").asInt() - row) <= 2
        && Math.abs(last.path("col").asInt() - col) <= 2) {
      score += 4;
    }
    int line = Math.min(Math.min(row, col), Math.min(size - 1 - row, size - 1 - col)) + 1;
    int[] preferred = size >= 13 ? PREFERRED_LARGE : PREFERRED_SMALL;
    score += preferred[Math.min(line, preferred.length - 1)];
    double center = (size - 1) / 2.0;
    score += Math.max(0, 3 - (Math.abs(center - row) + Math.abs(center - col)) / 6);
    if (isEye(board, row, col, color)) {
      score -= 50;
    }
    return score;
  }

  /** 对方已虚着且己方只剩自己的眼位时停一手。 */
  private static boolean shouldPass(int[][] board, int passes, List<int[]> points, int color) {
    if (passes == 0) {
      return false;
    }
    if (points.isEmpty()) {
      return true;
    }
    for (int[] point : points) {
      if (!isEye(board, point[0], point[1], color)) {
        return false;
      }
    }
    return true;
  }

  /** 终局数子：子数加只被单色包围的空点，白方另加贴目。 */
  private static void score(ObjectNode state, String reason, int forcedWinner) {
    ObjectNode details = (ObjectNode) state.path("go");
    int[][] board = board(state);
    int size = board.length;
    int[][] territory = new int[size][size];
    int black = 0;
    int white = 0;
    for (int[] line : board) {
      for (int cell : line) {
        if (cell == 1) {
          black++;
        } else if (cell == 2) {
          white++;
        }
      }
    }
    boolean[][] visited = new boolean[size][size];
    for (int row = 0; row < size; row++) {
      for (int col = 0; col < size; col++) {
        if (board[row][col] != 0 || visited[row][col]) {
          continue;
        }
        List<int[]> region = new ArrayList<>();
        Set<Integer> borders = new HashSet<>();
        Deque<int[]> stack = new ArrayDeque<>();
        visited[row][col] = true;
        stack.push(new int[] {row, col});
        while (!stack.isEmpty()) {
          int[] current = stack.pop();
          region.add(current);
          for (int[] direction : DIRECTIONS) {
            int nextRow = current[0] + direction[0];
            int nextCol = current[1] + direction[1];
            if (!inside(size, nextRow, nextCol)) {
              continue;
            }
            int value = board[nextRow][nextCol];
            if (value == 0) {
              if (!visited[nextRow][nextCol]) {
                visited[nextRow][nextCol] = true;
                stack.push(new int[] {nextRow, nextCol});
              }
            } else {
              borders.add(value);
            }
          }
        }
        if (borders.size() == 1) {
          int owner = borders.iterator().next();
          for (int[] cell : region) {
            territory[cell[0]][cell[1]] = owner;
          }
          if (owner == 1) {
            black += region.size();
          } else {
            white += region.size();
          }
        }
      }
    }
    double blackScore = black;
    double whiteScore = white + KOMI;
    int winner = forcedWinner >= 0 ? forcedWinner : (blackScore > whiteScore ? 0 : 1);
    double margin = Math.abs(blackScore - whiteScore);
    details.set("territory", matrix(territory));
    ObjectNode result = details.putObject("score");
    result.put("black", black);
    result.put("white", whiteScore);
    result.put("komi", KOMI);
    result.put("result", (winner == 0 ? "黑棋" : "白棋") + "胜 "
        + String.format(Locale.ROOT, "%.1f", margin) + " 目"
        + (RESIGN_REASON.equals(reason) ? "（认输）" : ""));
    details.put("endReason", reason);
    finish(state, winner);
  }

  /** 列字母表头加每行行号与黑白棋子，供模型阅读。 */
  private static String boardText(ObjectNode state) {
    int size = state.path("go").path("size").asInt();
    StringBuilder result = new StringBuilder("     ");
    for (int col = 0; col < size; col++) {
      result.append(COLUMNS.charAt(col));
    }
    for (int row = 0; row < size; row++) {
      result.append('\n').append(String.format(Locale.ROOT, "%2d", row + 1)).append("   ");
      for (int col = 0; col < size; col++) {
        int value = state.path("board").path(row).path(col).asInt();
        result.append(value == 1 ? '●' : value == 2 ? '○' : '·');
      }
    }
    return result.toString();
  }

  /** 一次试落的结果，仅存在于单次调用中。 */
  private record Simulation(int[][] board, List<int[]> captured, int liberties) {}

  /** 连通棋块，仅存在于单次调用中。 */
  private record Group(List<int[]> stones, int liberties) {}

  /** 评分候选，仅存在于单次调用中。 */
  private record Candidate(int row, int col, double score) {}
}
