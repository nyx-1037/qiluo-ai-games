package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.common.game.api.MultiplayerMatchService.MatchSetup;
import com.qiluo.system.game.domain.GameRows.Match;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 大厅与对局核心的接缝：创建、互斥判定与终局删房。 */
class MultiplayerMatchServiceImplTest {
  GameServiceFixture f;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
  }

  private static MatchSetup.Human human(int seat, long userId) {
    return new MatchSetup.Human(seat, userId, "玩家" + userId, "avatar" + seat);
  }

  @Test
  void Create_WritesMatchAndPlayersAndInitialFrame() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    Match row = f.matches.get(id);
    assertTrue(row != null);
    ObjectNode payload = read(row.payload);
    assertEquals("MULTI", payload.path("arena").asText());
    assertEquals("", payload.path("variant").asText());
    assertEquals("ROOM", payload.path("source").asText());
    assertEquals(2, payload.path("humans").size());
    assertEquals(2, payload.path("seats").size());
    assertEquals(2, f.participants.size());
    assertEquals(1, f.moves.size());
    assertEquals("@initial", f.moves.get(0).commandId);
    assertEquals("INITIAL", read(f.moves.get(0).payload).path("eventType").asText());
    assertEquals("PLAYING", row.status);
  }

  @Test
  void Create_SameCommandReturnsSameId() {
    MatchSetup setup = new MatchSetup(7, "room-same", MatchSetup.Source.MATCH, "GOMOKU", "", 2,
        List.of(human(0, 7), human(1, 8)), "cmd-same");
    String first = f.tx.execute(status -> f.multiplayerService.createMultiplayer(setup));
    String second = f.tx.execute(status -> f.multiplayerService.createMultiplayer(setup));
    assertEquals(first, second);
    assertEquals(1, f.matches.size());
    assertEquals(2, f.participants.size());
  }

  @Test
  void Create_AiFillsRemainingSeats() {
    String id = f.multi(GameType.AEROPLANE, 4, 7, 8);
    ObjectNode payload = read(f.matches.get(id).payload);
    assertEquals(4, payload.path("seats").size());
    int humans = 0;
    int ai = 0;
    for (JsonNode seat : payload.path("seats")) {
      if (seat.path("human").asBoolean()) {
        humans++;
      } else {
        ai++;
        assertEquals("AI 补位", seat.path("name").asText());
        assertEquals("orbit", seat.path("avatar").asText());
      }
    }
    assertEquals(2, humans);
    assertEquals(2, ai);
    assertEquals(2, f.participants.size());
  }

  @Test
  void InLiveMultiplayer_TrueOnlyWhilePlaying() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    assertTrue(f.multiplayerService.inLiveMultiplayer(7));
    assertTrue(f.multiplayerService.inLiveMultiplayer(8));
    assertFalse(f.multiplayerService.inLiveMultiplayer(9));
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      Map<Integer, String> outcomes = new LinkedHashMap<>();
      Map<Integer, String> reasons = new LinkedHashMap<>();
      outcomes.put(0, "WIN");
      outcomes.put(1, "LOSS");
      reasons.put(0, "NORMAL");
      reasons.put(1, "NORMAL");
      f.settlement.end(row, "FINISHED", "NORMAL", outcomes, reasons, Set.of());
    });
    assertFalse(f.multiplayerService.inLiveMultiplayer(7));
    assertFalse(f.multiplayerService.inLiveMultiplayer(8));
  }

  @Test
  void OnMatchFinished_DeletesRoomIdempotently() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    f.room(id);
    f.multiplayerService.onMatchFinished(id);
    assertFalse(f.roomsByMatch.containsKey(id));
    assertTrue(f.roomMemberRooms.isEmpty());
    // 第二次调用（房间已删）静默返回，不再抛异常。
    f.multiplayerService.onMatchFinished(id);
    assertTrue(f.roomsByMatch.isEmpty());
  }

  @Test
  void Create_PersistsVariantForHistory() {
    MatchSetup setup = new MatchSetup(7, "room-go", MatchSetup.Source.ROOM, "GO", "13", 2,
        List.of(human(0, 7), human(1, 8)), "cmd-go");
    String id = f.tx.execute(status -> f.multiplayerService.createMultiplayer(setup));
    ObjectNode payload = read(f.matches.get(id).payload);
    assertEquals("13", payload.path("variant").asText());
    assertEquals(13, payload.path("state").path("go").path("size").asInt());
  }
}
