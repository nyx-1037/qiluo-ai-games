package com.qiluo.system.game.engine;

import java.util.Map;

/** 无状态规则引擎的只读注册表，可安全地跨线程复用。 */
public final class GameEngines {
  private static final Map<String, GameEngine> ENGINES =
      Map.of(
          "GOMOKU", new GomokuEngine(),
          "DOUDIZHU", new DoudizhuEngine(),
          "AEROPLANE", new AeroplaneEngine(),
          "MONOPOLY", new MonopolyEngine(),
          "XIANGQI", new XiangqiEngine(),
          "GO", new GoEngine(),
          "CHECKERS", new CheckersEngine(),
          "WEREWOLF", new WerewolfEngine());

  private GameEngines() {}

  /** 获取固定类型的引擎；不接受空类型或隐式类型回退。 */
  public static GameEngine get(String type) {
    if (type == null || !ENGINES.containsKey(type)) {
      throw new IllegalArgumentException("不支持的游戏类型");
    }
    return ENGINES.get(type);
  }
}
