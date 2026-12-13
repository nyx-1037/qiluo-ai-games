package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.QueueRequest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MatchmakingServiceTest {
  private LobbyFixture fx;
  private final QueueRequest request = new QueueRequest(GameType.GOMOKU, null, 2);

  @BeforeEach
  void setup() {
    fx = new LobbyFixture();
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.user(3, "丙");
  }

  @Test
  void Enqueue_RejectsWhenInRoomOrMatch() {
    fx.room("r1", "482916", "GOMOKU", 2, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    assertEquals(409, assertThrows(GameException.class,
        () -> fx.matchmaking.enqueue(1, request)).getCode());
    fx.live.add(2L);
    assertEquals(409, assertThrows(GameException.class,
        () -> fx.matchmaking.enqueue(2, request)).getCode());
    fx.queue(3, "GOMOKU", 2, 1200, false);
    assertEquals(409, assertThrows(GameException.class,
        () -> fx.matchmaking.enqueue(3, request)).getCode());
  }

  @Test
  void Pair_TwoPlayersImmediate() {
    ObjectNode first = fx.matchmaking.enqueue(1, request);
    assertEquals("QUEUED", first.path("status").asText());
    assertEquals(1, first.path("queue").path("poolSize").asInt());
    ObjectNode second = fx.matchmaking.enqueue(2, request);
    assertEquals("MATCHED", second.path("status").asText());
    assertEquals("COUNTDOWN", second.path("room").path("status").asText());
    assertEquals(1, second.path("room").path("members").get(0).path("seat").asInt());
    assertEquals(1, fx.rooms.size());
    assertEquals(1L, fx.rooms.values().iterator().next().hostUserId);
    assertEquals(2, fx.memberCount(fx.rooms.keySet().iterator().next()));
    assertTrue(fx.setups.isEmpty());
    assertTrue(fx.queues.isEmpty());
  }

  @Test
  void Pair_AnchorIsEarliest() {
    fx.queue(3, "GOMOKU", 2, 1200, false);
    fx.queue(1, "GOMOKU", 2, 1200, true);
    fx.queue(2, "GOMOKU", 2, 1200, true);
    ObjectNode result = fx.matchmaking.queue(2, false);
    assertEquals("MATCHED", result.path("status").asText());
    assertEquals(3L, fx.rooms.values().iterator().next().hostUserId);
    assertEquals(2, fx.memberCount(fx.rooms.keySet().iterator().next()));
    assertNotNull(fx.queues.get(1L));
  }

  @Test
  void Pair_NearestRatingFirst() {
    fx.queue(1, "GOMOKU", 2, 1200, false);
    fx.queue(2, "GOMOKU", 2, 1300, false);
    fx.queue(3, "GOMOKU", 2, 1210, false);
    ObjectNode result = fx.matchmaking.queue(1, false);
    assertEquals("MATCHED", result.path("status").asText());
    String roomId = fx.rooms.keySet().iterator().next();
    List<Long> users = fx.members.stream().filter(m -> m.roomId.equals(roomId))
        .map(m -> m.userId).toList();
    assertTrue(users.contains(1L));
    assertTrue(users.contains(3L));
    assertFalse(users.contains(2L));
    assertNotNull(fx.queues.get(2L));
    assertNull(fx.queues.get(3L));
  }

  @Test
  void Pair_HiddenPlayerExcludedButStaysQueued() {
    fx.queue(1, "GOMOKU", 2, 1200, false);
    fx.queue(2, "GOMOKU", 2, 1200, true);
    fx.queue(3, "GOMOKU", 2, 1200, false);
    ObjectNode result = fx.matchmaking.queue(1, false);
    assertEquals("MATCHED", result.path("status").asText());
    String roomId = fx.rooms.keySet().iterator().next();
    List<Long> users = fx.members.stream().filter(m -> m.roomId.equals(roomId))
        .map(m -> m.userId).toList();
    assertTrue(users.contains(1L));
    assertTrue(users.contains(3L));
    assertFalse(users.contains(2L));
    assertNotNull(fx.queues.get(2L));
  }

  @Test
  void Pair_RequesterExcludedFromSelectedStaysQueued() {
    fx.user(4, "丁");
    // 4 人几乎同时入队、积分相同：锚点 1 + 最近的 2、3 成桌，最后入队的 4 是请求者。
    fx.queue(1, "AEROPLANE", 3, 1200, false);
    fx.queue(2, "AEROPLANE", 3, 1200, false);
    fx.queue(3, "AEROPLANE", 3, 1200, false);
    fx.queue(4, "AEROPLANE", 3, 1200, false);
    ObjectNode result = fx.matchmaking.queue(4, false);
    // 心跳返回的是 QueueView 本身（status=QUEUED），不是 enqueue 的 {queue,room} 包装。
    assertEquals("QUEUED", result.path("status").asText());
    // 其余 3 人已被成桌移出队列，只剩请求者自己的行。
    assertEquals(1, result.path("poolSize").asInt());
    assertNotNull(fx.queues.get(4L));
    assertEquals(1, fx.rooms.size());
    assertFalse(fx.members.stream().anyMatch(member -> member.userId == 4L));
    List<Long> seated = fx.members.stream()
        .map(member -> member.userId).sorted().toList();
    assertEquals(List.of(1L, 2L, 3L), seated);
  }

  @Test
  void Claim_DeleteAffectedRowsGuardsDoubleMatch() {
    fx.matchmaking.enqueue(1, request);
    doAnswer(call -> 0).when(fx.mapper).claim(any(), any());
    ObjectNode result = fx.matchmaking.enqueue(2, request);
    assertEquals("QUEUED", result.path("status").asText());
    assertEquals(0, fx.rooms.size());
    assertTrue(fx.setups.isEmpty());
    assertNotNull(fx.queues.get(2L));
  }

  @Test
  void Cancel_AlreadyMatchedReturnsRoom() {
    fx.matchmaking.enqueue(1, request);
    fx.matchmaking.enqueue(2, request);
    ObjectNode result = fx.matchmaking.cancelQueue(2);
    assertEquals("MATCHED", result.path("status").asText());
    assertEquals(fx.rooms.keySet().iterator().next(), result.path("room").path("id").asText());
  }

  @Test
  void OfflineQueueEntryRemoved() {
    var queue = fx.queue(1, "GOMOKU", 2, 1200, false);
    queue.lastSeen = java.time.LocalDateTime.now(fx.clock).minusSeconds(100);
    assertEquals(1, fx.matchmaking.sweepOffline(20));
    assertNull(fx.queues.get(1L));
  }
}
