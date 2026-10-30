package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.active;
import static com.qiluo.system.game.engine.EngineSupport.base;
import static com.qiluo.system.game.engine.EngineSupport.fields;
import static com.qiluo.system.game.engine.EngineSupport.integer;
import static com.qiluo.system.game.engine.EngineSupport.object;
import static com.qiluo.system.game.engine.EngineSupport.projection;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.EngineSupport.seat;
import static com.qiluo.system.game.engine.EngineSupport.turn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.system.game.engine.XiangqiRules.Move;
import java.util.ArrayList;
import java.util.List;

/**
 * 中国象棋纯规则引擎：十行九列、红先、将死和困毙均判负，不真正吃掉将帅。
 *
 * <p>红为席位零且棋子编码为正，黑为席位一且编码为负。棋盘、计数、上一步棋谱公开，
 * 循环证据仅保存在下划线前缀私有字段，JSON 存档可确定性续局。
 * 重复局面采用 {@link XiangqiAdjudication} 中明确的产品口径，不是赛事认证引擎。
 */
public final class XiangqiEngine implements GameEngine {
  /** 返回由共享契约注册的游戏类型。 */
  @Override
  public String type() {
    return "XIANGQI";
  }

  /** 创建标准三十二子布局；象棋没有随机初始化，因此不读取种子。 */
  @Override
  public ObjectNode initial(int playerCount, long seed) {
    require(playerCount == 2, "中国象棋必须为两人");
    ObjectNode state = base(type(), "PLAY");
    int[] board = new int[90];
    int[] back = {5, 4, 3, 2, 1, 2, 3, 4, 5};
    for (int col = 0; col < 9; col++) {
      board[col] = -back[col];
      board[81 + col] = back[col];
      if (col % 2 == 0) {
        board[27 + col] = -7;
        board[54 + col] = 7;
      }
    }
    board[19] = -6;
    board[25] = -6;
    board[64] = 6;
    board[70] = 6;
    state.set("board", XiangqiRules.matrix(board));
    ObjectNode details = state.putObject("xiangqi").put("check", false).put("checkedSeat", -1)
        .put("ply", 0).put("quietPly", 0).put("notation", "").put("endReason", "");
    details.putArray("captured");
    details.putNull("lastMove");
    XiangqiAdjudication.initialize(state, board);
    return state;
  }

  /** 返回完整且战术排序的合法着法，认输从不进入 AI 候选。 */
  @Override
  public List<ObjectNode> legalActions(ObjectNode state, int seat) {
    seat(state, type(), seat, 2);
    List<ObjectNode> result = new ArrayList<>();
    if (active(state, seat) && "PLAY".equals(state.path("phase").asText())) {
      for (Move move : XiangqiRules.ordered(XiangqiRules.board(state), seat, true)) {
        result.add(move.action());
      }
    }
    return result;
  }

  /** 深复制后严格验证动作，更新公开快照与私有循环证据，不修改调用方数据。 */
  @Override
  public ObjectNode apply(ObjectNode state, int seat, ObjectNode action) {
    require(state != null, "局面不能为空");
    ObjectNode next = state.deepCopy();
    turn(next, type(), seat, 2);
    require("PLAY".equals(next.path("phase").asText()), "当前阶段不能走棋");
    if (action != null && "XIANGQI_RESIGN".equals(action.path("type").asText())) {
      fields(action, "XIANGQI_RESIGN");
      XiangqiAdjudication.end(next, 1 - seat, "RESIGNATION");
      return next;
    }
    fields(action, "XIANGQI_MOVE", "fromRow", "fromCol", "toRow", "toCol");
    Move move = new Move(integer(action, "fromRow", 0, 9) * 9
        + integer(action, "fromCol", 0, 8), integer(action, "toRow", 0, 9) * 9
        + integer(action, "toCol", 0, 8));
    int[] board = XiangqiRules.board(next);
    require(XiangqiRules.owns(board[move.from()], seat), "起点不是本方棋子");
    require(Math.abs(board[move.to()]) != 1 && XiangqiRules.pseudo(board, move.from(), move.to())
        && XiangqiRules.safe(board, move, seat), "走法不合法或未解除将军");
    XiangqiAdjudication.initialize(next, board);
    ObjectNode details = (ObjectNode) next.path("xiangqi");
    details.put("notation", XiangqiNotation.format(board, move));
    int captured = XiangqiRules.make(board, move);
    next.set("board", XiangqiRules.matrix(board));
    next.put("turn", 1 - seat);
    details.put("ply", details.path("ply").asInt() + 1);
    details.put("quietPly", captured == 0 ? details.path("quietPly").asInt() + 1 : 0);
    details.set("lastMove", coordinates(move));
    if (captured != 0) {
      ((ArrayNode) details.path("captured")).add(captured);
    }
    boolean check = XiangqiRules.checked(board, 1 - seat);
    details.put("check", check).put("checkedSeat", check ? 1 - seat : -1);
    XiangqiAdjudication.record(next, board, seat, captured);
    if (!XiangqiRules.hasLegal(board, 1 - seat)) {
      XiangqiAdjudication.end(next, seat, check ? "CHECKMATE" : "STALEMATE");
    } else {
      XiangqiAdjudication.adjudicate(next);
    }
    return next;
  }

  /** 对棋盘和象棋信息逐层白名单投影，仅本人当前回合暴露合法走子。 */
  @Override
  public ObjectNode view(ObjectNode state, int seat) {
    return visible(state, seat, true);
  }

  /** 模型的候选由编排层另行提供，避免重复发送体积较大的 legalMoves。 */
  @Override
  public ObjectNode modelView(ObjectNode state, int seat) {
    return visible(state, seat, false);
  }

  /** 本地策略仅从紧凑公开视图取棋盘，难度限制在一至五；性格不改变合法性。 */
  @Override
  public ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty) {
    ObjectNode visible = modelView(state, seat);
    require(active(visible, seat) && "PLAY".equals(visible.path("phase").asText()),
        "当前席位没有合法动作");
    return XiangqiPolicy.choose(XiangqiRules.board(visible), seat, difficulty).action();
  }

  /** 只重建已约定字段，嵌套未知字段同样不传播。 */
  private ObjectNode visible(ObjectNode state, int seat, boolean includeMoves) {
    seat(state, type(), seat, 2);
    int[] board = XiangqiRules.board(state);
    ObjectNode result = projection(state);
    result.set("board", XiangqiRules.matrix(board));
    JsonNode source = state.path("xiangqi");
    int turn = state.path("turn").asInt();
    boolean check = XiangqiRules.checked(board, turn);
    ObjectNode details = result.putObject("xiangqi").put("check", check)
        .put("checkedSeat", check ? turn : -1).put("ply", source.path("ply").asInt())
        .put("quietPly", source.path("quietPly").asInt())
        .put("notation", source.path("notation").asText())
        .put("endReason", source.path("endReason").asText());
    ArrayNode captured = details.putArray("captured");
    for (JsonNode piece : source.path("captured")) {
      captured.add(piece.asInt());
    }
    JsonNode lastMove = source.path("lastMove");
    if (lastMove.isObject()) {
      ObjectNode last = details.putObject("lastMove");
      for (String field : List.of("fromRow", "fromCol", "toRow", "toCol")) {
        last.put(field, lastMove.path(field).asInt());
      }
    } else {
      details.putNull("lastMove");
    }
    if (includeMoves) {
      details.putArray("legalMoves").addAll(legalActions(state, seat));
    }
    return result;
  }

  /** 上一步坐标不携带动作类型，严格匹配公开 lastMove 契约。 */
  private static ObjectNode coordinates(Move move) {
    return object().put("fromRow", move.from() / 9).put("fromCol", move.from() % 9)
        .put("toRow", move.to() / 9).put("toCol", move.to() % 9);
  }
}
