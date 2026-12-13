package com.qiluo.system.game.engine;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 无数据库、网络及共享可变状态的游戏规则接口。
 *
 * <p>席位从零开始。完整状态仅供服务端保存，向用户或模型输出前必须调用 {@link #view}。
 * 非当前席位或终局的合法动作列表为空；执行非法动作抛出 IllegalArgumentException。
 * 所有返回值均可独立修改，apply 不修改传入状态和动作。
 */
public interface GameEngine {

  /** 返回契约中的游戏类型。 */
  String type();

  /** 按人数及服务端种子创建确定性的初始状态。 */
  ObjectNode initial(int playerCount, long seed);

  /**
   * 按人数、服务端种子与目录变体创建确定性的初始状态；未声明变体的引擎忽略该参数。
   *
   * <p>变体取值必须由目录白名单给出，引擎仍需自行校验人数与变体的组合。
   */
  default ObjectNode initial(int playerCount, long seed, String variant) {
    return initial(playerCount, seed);
  }

  /**
   * 供模型与本地策略使用的候选动作；默认与合法动作一致。
   *
   * <p>落点或路径数量巨大的棋类应重写本方法，按战术评分截断，避免把全量合法动作塞进模型上下文。
   */
  default List<ObjectNode> candidateActions(ObjectNode state, int seat) {
    return legalActions(state, seat);
  }

  /** 返回合法动作；斗地主将同点数、不同花色的等价出牌合并为一个代表。 */
  List<ObjectNode> legalActions(ObjectNode state, int seat);

  /** 先深复制状态，再校验并执行动作；非法输入不影响原状态。 */
  ObjectNode apply(ObjectNode state, int seat, ObjectNode action);

  /** 返回该席位可见的 DTO 白名单投影，不泄露随机源或其他玩家手牌。 */
  ObjectNode view(ObjectNode state, int seat);

  /** 仅根据本席位视图选择合法动作；难度被限制到 1–5。 */
  ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty);

  default ObjectNode modelView(ObjectNode state, int seat) {
    return view(state, seat);
  }

  /**
   * 逐席位统计结果（WIN/LOSS/DRAW），供多人结算与统计使用。
   *
   * <p>默认语义只读 `state.winner`：获胜席位 WIN、其余 LOSS，`winner &lt; 0` 全员 DRAW。
   * 阵营共胜与“全员破产”等特例在对应引擎内覆盖，结算层因此不需要任何 gameType 分支。
   * `seats` 由调用方按 `payload.seats.size()` 给出。
   */
  default Map<Integer, String> outcomes(ObjectNode state, int seats) {
    int winner = state.path("winner").asInt(-1);
    Map<Integer, String> result = new LinkedHashMap<>();
    for (int seat = 0; seat < seats; seat++) {
      result.put(seat, winner < 0 ? "DRAW" : seat == winner ? "WIN" : "LOSS");
    }
    return result;
  }

  /**
   * 阵营键：同阵营的真人之间不转移积分。默认每人一阵营；
   * 斗地主（LANDLORD/FARMER）与狼人杀（WOLVES/VILLAGE）覆盖本方法。
   */
  default List<String> sides(ObjectNode state, int seats) {
    List<String> result = new ArrayList<>(seats);
    for (int seat = 0; seat < seats; seat++) {
      result.add("S" + seat);
    }
    return result;
  }

  default boolean canConfigure(ObjectNode state) {
    return !state.path("finished").asBoolean();
  }
}
