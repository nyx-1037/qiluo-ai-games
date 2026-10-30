package com.qiluo.system.game.engine;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 经典地图、确定性存档、公开边界与完整本地对局的不变量回归。 */
class MonopolyEngineTest {
  private final MonopolyEngine engine = new MonopolyEngine();

  @ParameterizedTest
  @ValueSource(ints = {2, 3, 4})
  void initial_AllowedPlayers_CreatesClassicEconomy(int count) {
    ObjectNode state = engine.initial(count, 42);
    assertEquals(state, engine.initial(count, 42));
    assertEquals(40, state.path("monopoly").path("tiles").size());
    assertEquals(count, state.path("monopoly").path("players").size());
    assertEquals(150000L, state.at("/monopoly/players/0/cash").asLong());
    assertEquals(32, state.at("/monopoly/bankHouses").asInt());
    assertEquals(12, state.at("/monopoly/bankHotels").asInt());
    assertTrue(engine.canConfigure(state));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(1, 0));
    assertThrows(IllegalArgumentException.class, () -> engine.initial(5, 0));
  }

  @Test
  void apply_UnknownOrWrongTurnIntent_DoesNotMutateSource() {
    ObjectNode state = engine.initial(2, 1);
    ObjectNode copy = state.deepCopy();
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(state, 0, EngineSupport.action("FINISH_MANAGEMENT").put("seed", 1)));
    assertThrows(IllegalArgumentException.class,
        () -> engine.apply(state, 1, EngineSupport.action("FINISH_MANAGEMENT")));
    assertEquals(copy, state);
  }

  @Test
  void view_PrivateFutureFields_UsesNestedWhitelist() {
    ObjectNode state = engine.initial(2, 99);
    state.put("futureSecret", "hidden");
    ((ObjectNode) state.at("/monopoly/players/0")).put("secret", "hidden");
    ObjectNode visible = engine.view(state, 0);
    assertFalse(visible.has("_monopoly"));
    assertFalse(visible.toString().contains("hidden"));
    assertEquals(engine.chooseLocal(state, 0, "稳健", 3),
        engine.chooseLocal(visible, 0, "稳健", 3));
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 7, 42})
  void apply_LocalGameAndJsonRestoration_ProgressesWithConservedInventory(long seed)
      throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    ObjectNode state = engine.initial(4, seed);
    for (int step = 0; step < 18000 && !state.path("finished").asBoolean(); step++) {
      int seat = state.path("turn").asInt();
      assertFalse(engine.legalActions(state, seat).isEmpty(), "无可推进动作：" + state);
      ObjectNode action = engine.chooseLocal(state, seat, "成套投资", 4);
      ObjectNode next = engine.apply(state, seat, action);
      if (step % 97 == 0) {
        ObjectNode restored = (ObjectNode) mapper.readTree(state.toString());
        assertEquals(next.toString(), engine.apply(restored, seat, action).toString());
      }
      assertNotEquals(state, next);
      assertInventory(next);
      state = next;
    }
    assertTrue(state.path("finished").asBoolean(), "本地局未结束，seed=" + seed);
  }

  /** 酒店占一座库存，不同时占用四栋房屋。 */
  static void assertInventory(ObjectNode state) {
    int houses = state.at("/monopoly/bankHouses").asInt();
    int hotels = state.at("/monopoly/bankHotels").asInt();
    assertTrue(houses >= 0 && hotels >= 0);
    for (var tile : state.at("/monopoly/tiles")) {
      int level = tile.path("level").asInt();
      assertTrue(level >= 0 && level <= 5);
      if (level == 5) {
        hotels++;
      } else {
        houses += level;
      }
    }
    assertEquals(32, houses);
    assertEquals(12, hotels);
    for (var player : state.at("/monopoly/players")) {
      assertTrue(player.path("cash").asLong() >= 0);
    }
  }
}
