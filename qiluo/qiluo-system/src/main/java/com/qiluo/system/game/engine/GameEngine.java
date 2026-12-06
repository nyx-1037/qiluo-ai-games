package com.qiluo.system.game.engine;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;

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

  default boolean canConfigure(ObjectNode state) {
    return !state.path("finished").asBoolean();
  }
}
