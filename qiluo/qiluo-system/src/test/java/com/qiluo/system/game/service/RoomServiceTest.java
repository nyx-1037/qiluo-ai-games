package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.AiFill;
import com.qiluo.common.game.LobbyContracts.CreateRoom;
import com.qiluo.common.game.LobbyContracts.JoinRoom;
import com.qiluo.common.game.LobbyContracts.Ready;
import com.qiluo.common.game.LobbyContracts.Visibility;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Room;
import com.qiluo.system.game.mapper.LobbyMapper;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RoomServiceTest {
  private LobbyFixture fx;

  @BeforeEach
  void setup() {
    fx = new LobbyFixture();
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.user(3, "丙");
    fx.user(4, "丁");
  }

  @Test
  void Create_PublicRoomVisibleInList() {
    ObjectNode view = fx.roomsService.create(1,
        new CreateRoom(GameType.GOMOKU, Visibility.PUBLIC, 2, null, false));
    assertEquals("WAITING", view.path("status").asText());
    assertEquals(1, view.path("mySeat").asInt());
    assertEquals(1, view.path("seatsFilled").asInt());
    assertEquals(2, view.path("members").size());
    assertTrue(view.path("members").get(0).path("host").asBoolean());
    assertTrue(view.path("members").get(1).isNull());
    ObjectNode list = fx.roomsService.rooms(2, null, 1, 20);
    assertEquals(1, list.path("total").asInt());
    assertEquals(view.path("code").asText(), list.path("rows").get(0).path("code").asText());
  }

  @Test
  void Create_PrivateRoomHiddenFromList() {
    fx.roomsService.create(1, new CreateRoom(GameType.GOMOKU, Visibility.PRIVATE, 2, null, false));
    assertEquals(0, fx.roomsService.rooms(2, null, 1, 20).path("total").asInt());
  }

  @Test
  void Create_DuplicateContextFails409() {
    fx.roomsService.create(1, new CreateRoom(GameType.GOMOKU, Visibility.PUBLIC, 2, null, false));
    GameException room = assertThrows(GameException.class, () -> fx.roomsService.create(1,
        new CreateRoom(GameType.GOMOKU, Visibility.PUBLIC, 2, null, false)));
    assertEquals(409, room.getCode());
    fx.queue(2, "GOMOKU", 2, 1200, false);
    GameException queue = assertThrows(GameException.class, () -> fx.roomsService.create(2,
        new CreateRoom(GameType.GOMOKU, Visibility.PUBLIC, 2, null, false)));
    assertEquals(409, queue.getCode());
    fx.live.add(3L);
    GameException match = assertThrows(GameException.class, () -> fx.roomsService.create(3,
        new CreateRoom(GameType.GOMOKU, Visibility.PUBLIC, 2, null, false)));
    assertEquals(409, match.getCode());
  }

  @Test
  void Join_LeadingZeroCodeAccepted() {
    fx.room("r1", "000123", "GOMOKU", 2, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    ObjectNode view = fx.roomsService.join(2, new JoinRoom("000123"));
    assertEquals("000123", view.path("code").asText());
    assertEquals(2, view.path("mySeat").asInt());
    assertEquals(2, view.path("seatsFilled").asInt());
  }

  @Test
  void Join_FullRejected() {
    fx.room("r1", "482916", "GOMOKU", 2, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    fx.join("r1", 2, 2, true);
    GameException full = assertThrows(GameException.class,
        () -> fx.roomsService.join(3, new JoinRoom("482916")));
    assertEquals(409, full.getCode());
    assertEquals("房间已满", full.getMessage());
  }

  @Test
  void Join_StartedRejected() {
    Room room = fx.room("r1", "482916", "GOMOKU", 2, "PUBLIC", 1);
    room.status = "PLAYING";
    fx.join("r1", 1, 1, true);
    GameException started = assertThrows(GameException.class,
        () -> fx.roomsService.join(2, new JoinRoom("482916")));
    assertEquals(409, started.getCode());
    assertEquals("这间房间已经开局", started.getMessage());
  }

  @Test
  void Join_ResetsOthersReady() {
    fx.room("r1", "482916", "AEROPLANE", 4, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    fx.join("r1", 2, 2, true);
    fx.roomsService.join(3, new JoinRoom("482916"));
    assertEquals(Boolean.FALSE, fx.memberOf(2).ready);
    assertEquals(Boolean.TRUE, fx.memberOf(1).ready);
    assertEquals(Boolean.FALSE, fx.memberOf(3).ready);
  }

  @Test
  void Join_RepeatedFailuresRateLimited() {
    for (int attempt = 0; attempt < 11; attempt++) {
      GameException missing = assertThrows(GameException.class,
          () -> fx.roomsService.join(2, new JoinRoom("000999")));
      assertEquals(404, missing.getCode());
      assertEquals("房间不存在", missing.getMessage());
    }
    verify(fx.cache).setCacheObject(eq("game:room:join-fail:2"), eq(1), eq(60),
        eq(TimeUnit.SECONDS));
    GameException limited = assertThrows(GameException.class,
        () -> fx.roomsService.join(2, new JoinRoom("000999")));
    assertEquals(429, limited.getCode());
    assertEquals("尝试过于频繁，请稍后再试", limited.getMessage());
  }

  @Test
  void Leave_HostTransfersToEarliestPresent() {
    fx.room("r1", "482916", "AEROPLANE", 4, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    fx.join("r1", 2, 2, false);
    fx.join("r1", 3, 3, false);
    ObjectNode result = fx.roomsService.leave(1, "r1");
    assertTrue(result.path("hostTransferred").asBoolean());
    assertFalse(result.path("roomDeleted").asBoolean());
    assertEquals(2L, fx.rooms.get("r1").hostUserId);
    assertTrue(fx.memberOf(2).ready);
  }

  @Test
  void Leave_LastMemberDissolves() {
    fx.roomsService.create(1, new CreateRoom(GameType.GOMOKU, Visibility.PUBLIC, 2, null, false));
    String id = fx.rooms.keySet().iterator().next();
    ObjectNode result = fx.roomsService.leave(1, id);
    assertTrue(result.path("roomDeleted").asBoolean());
    assertFalse(result.path("hostTransferred").asBoolean());
    assertEquals(0, fx.roomCount());
  }

  @Test
  void OfflineMemberRemovedAndTombstoned() {
    fx.room("r1", "482916", "AEROPLANE", 4, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    Member offline = fx.join("r1", 2, 2, true);
    offline.lastSeen = java.time.LocalDateTime.now(fx.clock).minusSeconds(100);
    fx.roomsService.sweep(20);
    assertNull(fx.memberOf(2));
    ObjectNode tombstone = fx.tombstones.read(2);
    assertNotNull(tombstone);
    assertEquals("REMOVED", tombstone.path("reason").asText());
  }

  @Test
  void Start_OnlyIncludesPresentReady() {
    fx.room("r1", "482916", "AEROPLANE", 4, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    fx.join("r1", 2, 2, true);
    fx.join("r1", 3, 3, false);
    Member gone = fx.join("r1", 4, 4, true);
    gone.lastSeen = java.time.LocalDateTime.now(fx.clock).minusSeconds(100);
    ObjectNode result = fx.roomsService.start(1, "r1");
    assertTrue(result.path("matchId").asText().startsWith("match-"));
    assertEquals(1, fx.setups.size());
    assertEquals(2, fx.setups.get(0).humans().size());
    assertEquals(2, fx.setups.get(0).seats());
    assertEquals("PLAYING", fx.rooms.get("r1").status);
    assertNull(fx.memberOf(3));
    assertNull(fx.memberOf(4));
    assertEquals("EXCLUDED", fx.tombstones.read(3).path("reason").asText());
    assertEquals("EXCLUDED", fx.tombstones.read(4).path("reason").asText());
  }

  @Test
  void Start_NeedsTwoHumansOrAiFill() {
    fx.roomsService.create(1, new CreateRoom(GameType.GOMOKU, Visibility.PUBLIC, 2, null, false));
    String id = fx.rooms.keySet().iterator().next();
    GameException blocked = assertThrows(GameException.class,
        () -> fx.roomsService.start(1, id));
    assertEquals(409, blocked.getCode());
    assertEquals("至少需要 2 名真人，或开启 AI 补位", blocked.getMessage());
    fx.roomsService.aiFill(1, id, new AiFill(true));
    ObjectNode result = fx.roomsService.start(1, id);
    assertTrue(result.path("matchId").asText().startsWith("match-"));
    assertEquals(2, fx.setups.get(0).seats());
    assertEquals(1, fx.setups.get(0).humans().size());
  }

  @Test
  void Start_IdempotentByRoomId() {
    fx.roomsService.create(1, new CreateRoom(GameType.GOMOKU, Visibility.PUBLIC, 2, null, true));
    String id = fx.rooms.keySet().iterator().next();
    ObjectNode first = fx.roomsService.start(1, id);
    ObjectNode second = fx.roomsService.start(1, id);
    assertEquals(first.path("matchId").asText(), second.path("matchId").asText());
    assertEquals(1, fx.setups.size());
  }

  @Test
  void Countdown_CancelledWhenMemberHidden() {
    Room room = fx.room("r1", "482916", "GOMOKU", 2, "PRIVATE", 1);
    room.status = "COUNTDOWN";
    room.autoStartAt = java.time.LocalDateTime.now(fx.clock).minusSeconds(1);
    fx.join("r1", 1, 1, true);
    Member hidden = fx.join("r1", 2, 2, true);
    hidden.hidden = true;
    ObjectNode view = fx.roomsService.room(1, "r1", false);
    assertEquals("WAITING", view.path("status").asText());
    assertTrue(fx.setups.isEmpty());
  }

  @Test
  void LobbyMapper_AllStatementsResolveWithoutForbiddenSql() throws Exception {
    String resource = "mapper/game/LobbyMapper.xml";
    Configuration configuration = new Configuration();
    configuration.setMapUnderscoreToCamelCase(true);
    try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
      assertNotNull(input);
      new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments())
          .parse();
      String xml = new String(getClass().getClassLoader().getResourceAsStream(resource)
          .readAllBytes(), StandardCharsets.UTF_8);
      assertFalse(xml.contains("${"));
      assertFalse(xml.contains("NOW()"));
      assertFalse(xml.contains("CURRENT_DATE"));
      // 会话列表必须按 arena 阈值在 SQL 侧惰性过滤，1 名真人的 MULTI 回落单人阈值。
      assertTrue(xml.contains("#{soloFreshSince}"));
      assertTrue(xml.contains("#{multiFreshSince}"));
      assertTrue(xml.contains("JSON_LENGTH(m.payload,'$.humans')"));
    }
    for (Method method : LobbyMapper.class.getDeclaredMethods()) {
      assertTrue(configuration.hasStatement(LobbyMapper.class.getName() + "." + method.getName()),
          method.getName());
    }
  }
}
