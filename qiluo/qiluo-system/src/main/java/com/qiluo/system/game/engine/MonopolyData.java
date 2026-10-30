package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.array;
import static com.qiluo.system.game.engine.EngineSupport.object;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** QL_CLASSIC_1 冻结地图。源表为游戏币，构造快照时统一换成 long 分。 */
final class MonopolyData {
  private MonopolyData() {}

  private static final int[][] STREETS = {
      {1, 0, 60, 50, 2, 10, 30, 90, 160, 250},
      {3, 0, 60, 50, 4, 20, 60, 180, 320, 450},
      {6, 1, 100, 50, 6, 30, 90, 270, 400, 550},
      {8, 1, 100, 50, 6, 30, 90, 270, 400, 550},
      {9, 1, 120, 50, 8, 40, 100, 300, 450, 600},
      {11, 2, 140, 100, 10, 50, 150, 450, 625, 750},
      {13, 2, 140, 100, 10, 50, 150, 450, 625, 750},
      {14, 2, 160, 100, 12, 60, 180, 500, 700, 900},
      {16, 3, 180, 100, 14, 70, 200, 550, 750, 950},
      {18, 3, 180, 100, 14, 70, 200, 550, 750, 950},
      {19, 3, 200, 100, 16, 80, 220, 600, 800, 1000},
      {21, 4, 220, 150, 18, 90, 250, 700, 875, 1050},
      {23, 4, 220, 150, 18, 90, 250, 700, 875, 1050},
      {24, 4, 240, 150, 20, 100, 300, 750, 925, 1100},
      {26, 5, 260, 150, 22, 110, 330, 800, 975, 1150},
      {27, 5, 260, 150, 22, 110, 330, 800, 975, 1150},
      {29, 5, 280, 150, 24, 120, 360, 850, 1025, 1200},
      {31, 6, 300, 200, 26, 130, 390, 900, 1100, 1275},
      {32, 6, 300, 200, 26, 130, 390, 900, 1100, 1275},
      {34, 6, 320, 200, 28, 150, 450, 1000, 1200, 1400},
      {37, 7, 350, 200, 35, 175, 500, 1100, 1300, 1500},
      {39, 7, 400, 200, 50, 200, 600, 1400, 1700, 2000}
  };

  private static final String[] NAMES = {
      "出发港", "旧码头", "社区", "渔人巷", "所得税", "港口站", "白帆街", "机会",
      "海风路", "栈桥里", "监狱", "花园街", "电力", "樱花巷", "剧院路", "花园站",
      "咖啡街", "社区", "艺术大道", "日落广场", "海湾广场", "红枫路", "机会", "博物馆街",
      "城市大道", "中央站", "金沙湾", "滨海大道", "供水", "灯塔路", "前往监狱",
      "翡翠园", "湖畔新城", "社区", "云端大道", "北岸站", "机会", "星光半岛", "奢侈税", "皇家海湾"
  };

  /** 每次独立构造，任何对局的所有权和建筑修改都不会污染固定表。 */
  static ArrayNode tiles() {
    ArrayNode result = array();
    for (int id = 0; id < 40; id++) {
      String kind = switch (id) {
        case 0 -> "GO";
        case 2, 17, 33 -> "COMMUNITY";
        case 4, 38 -> "TAX";
        case 5, 15, 25, 35 -> "STATION";
        case 7, 22, 36 -> "CHANCE";
        case 10 -> "JAIL";
        case 12, 28 -> "UTILITY";
        case 20 -> "PARKING";
        case 30 -> "GO_TO_JAIL";
        default -> "STREET";
      };
      long price = "STATION".equals(kind) ? 20000L : "UTILITY".equals(kind) ? 15000L : 0L;
      ObjectNode tile = object().put("id", id).put("kind", kind).put("name", NAMES[id])
          .put("group", -1).put("price", price).put("buildingCost", 0L)
          .put("mortgage", price / 2).put("owner", -1).put("level", 0).put("mortgaged", false);
      tile.putArray("rents");
      for (int[] row : STREETS) {
        if (row[0] == id) {
          tile.put("group", row[1]).put("price", row[2] * 100L)
              .put("buildingCost", row[3] * 100L).put("mortgage", row[2] * 50L);
          ArrayNode rents = tile.putArray("rents");
          for (int i = 4; i < row.length; i++) {
            rents.add(row[i] * 100L);
          }
        }
      }
      if ("STATION".equals(kind)) {
        tile.set("rents", array().add(2500L).add(5000L).add(10000L).add(20000L));
      } else if ("UTILITY".equals(kind)) {
        // 公用事业表为每点骰子的分值，而非一次固定租金。
        tile.set("rents", array().add(400L).add(1000L));
      }
      result.add(tile);
    }
    return result;
  }
}
