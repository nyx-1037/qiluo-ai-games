package com.qiluo.system.game.domain;

/** 规则发行版本由编排层管理，纯引擎接口不承担持久化元数据职责。 */
public final class GameRuleVersions {
  private GameRuleVersions() {}

  public static String current(String type) {
    return switch (type) {
      case "GOMOKU" -> "gomoku-free-15-v1";
      case "DOUDIZHU" -> "doudizhu-classic-v1";
      case "AEROPLANE" -> "aeroplane-qiluo-v1";
      case "MONOPOLY" -> "monopoly-qiluo-classic-v1";
      case "XIANGQI" -> "xiangqi-qiluo-classic-v1";
      case "GO" -> "go-qiluo-v1";
      case "CHECKERS" -> "checkers-qiluo-v1";
      case "WEREWOLF" -> "werewolf-qiluo-v1";
      case "ADVENTURE" -> "adventure-qiluo-v1";
      default -> throw new IllegalArgumentException("游戏规则类型无效");
    };
  }
}
