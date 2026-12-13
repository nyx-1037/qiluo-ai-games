package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Session;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class LobbySessionServiceTest {
  private LobbyFixture fx;

  @BeforeEach
  void setup() {
    fx = new LobbyFixture();
    fx.user(1, "甲");
    fx.user(2, "乙");
    fx.user(3, "丙");
  }

  @Test
  void Tombstone_DirectWriteRead() {
    fx.cache.setCacheMapValue("probe", "code", "123");
    assertEquals("123", fx.cache.getCacheMapValue("probe", "code"));
    fx.tombstones.write(2, "r1", "482916", "REMOVED", LocalDateTime.now(fx.clock));
    ObjectNode read = fx.tombstones.read(2);
    assertNotNull(read);
    assertEquals("REMOVED", read.path("reason").asText());
  }

  @Test
  void Presence_UsesHiddenFlag() {
    fx.room("r1", "482916", "GOMOKU", 2, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    Member member = fx.join("r1", 2, 2, false);
    member.lastSeen = LocalDateTime.now(fx.clock).minusSeconds(80);
    ObjectNode view = fx.roomsService.room(2, "r1", true);
    assertTrue(fx.memberOf(2).hidden);
    assertFalse(fx.memberOf(2).lastSeen.isBefore(LocalDateTime.now(fx.clock).minusSeconds(1)));
    assertEquals("WAITING", view.path("status").asText());
    assertTrue(view.path("members").get(1).path("online").asBoolean());
  }

  @Test
  void Session_ListedWithoutPayloadParse() {
    Session multi = fx.session("m1", "GOMOKU", "MULTI", 3);
    multi.mySeat = 1;
    multi.turnSeat = 1;
    multi.opponentCount = 1;
    Session solo = fx.session("m2", "GOMOKU", "SOLO", 1);
    solo.humanSeat = 0;
    solo.turnSeat = 1;
    List<ObjectNode> sessions = fx.sessionService.sessions(1);
    assertEquals(2, sessions.size());
    assertEquals("m1", sessions.get(0).path("matchId").asText());
    assertTrue(sessions.get(0).path("myTurn").asBoolean());
    assertEquals(3, sessions.get(0).path("version").asInt());
    assertEquals("m2", sessions.get(1).path("matchId").asText());
    assertEquals("SOLO", sessions.get(1).path("arena").asText());
    ObjectNode me = fx.sessionService.me(1);
    assertEquals("m1", me.path("liveMatch").path("matchId").asText());
    assertTrue(me.path("room").isNull());
    assertTrue(me.path("queue").isNull());
  }

  @Test
  void Sessions_FilteredByArenaIdleThreshold() {
    LocalDateTime now = LocalDateTime.now(fx.clock);
    Session freshMulti = fx.session("m1", "GOMOKU", "MULTI", 1);
    freshMulti.updateTime = now.minusHours(23);
    Session staleMulti = fx.session("m2", "GOMOKU", "MULTI", 1);
    staleMulti.updateTime = now.minusHours(25);
    Session freshSolo = fx.session("m3", "GOMOKU", "SOLO", 1);
    freshSolo.updateTime = now.minusDays(13);
    Session staleSolo = fx.session("m4", "GOMOKU", "SOLO", 1);
    staleSolo.updateTime = now.minusDays(15);
    Session soloPractice = fx.session("m5", "GOMOKU", "MULTI", 1);
    soloPractice.updateTime = now.minusDays(13);
    fx.sessionHumans.put("m5", 1);
    List<String> ids = fx.sessionService.sessions(1).stream()
        .map(row -> row.path("matchId").asText()).toList();
    assertTrue(ids.contains("m1"));
    assertTrue(ids.contains("m3"));
    // 1 名真人的 MULTI 是单人练习房，按 soloIdleDays 而不是 idleHours 判断过期。
    assertTrue(ids.contains("m5"));
    assertFalse(ids.contains("m2"));
    assertFalse(ids.contains("m4"));
  }

  @Test
  void Sessions_ThresholdsReadFromConfig() {
    when(fx.configs.selectConfigByKey("sys.game.match.soloIdleDays")).thenReturn("7");
    when(fx.configs.selectConfigByKey("sys.game.match.idleHours")).thenReturn("1");
    fx.session("m1", "GOMOKU", "MULTI", 1);
    fx.sessionService.sessions(1);
    ArgumentCaptor<LocalDateTime> solo = ArgumentCaptor.forClass(LocalDateTime.class);
    ArgumentCaptor<LocalDateTime> multi = ArgumentCaptor.forClass(LocalDateTime.class);
    verify(fx.mapper).sessions(eq(1L), solo.capture(), multi.capture());
    assertEquals(LocalDateTime.now(fx.clock).minusDays(7), solo.getValue());
    assertEquals(LocalDateTime.now(fx.clock).minusHours(1), multi.getValue());
  }

  @Test
  void Session_HostedSuppressesMyTurn() {
    Session hosted = fx.session("m1", "GOMOKU", "MULTI", 2);
    hosted.mySeat = 1;
    hosted.turnSeat = 1;
    hosted.hosted = 1;
    hosted.opponentCount = 1;
    ObjectNode row = fx.sessionService.sessions(1).get(0);
    assertTrue(row.path("hosted").asBoolean());
    assertTrue(row.path("myTurn").isBoolean());
    assertFalse(row.path("myTurn").asBoolean());
  }

  @Test
  void Tombstone_ReadBackAfterRemoval() {
    fx.room("r1", "482916", "AEROPLANE", 4, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    Member offline = fx.join("r1", 2, 2, true);
    offline.lastSeen = LocalDateTime.now(fx.clock).minusSeconds(120);
    fx.roomsService.sweep(20);
    ObjectNode me = fx.sessionService.me(2);
    assertNotNull(me.path("lastRoom"));
    assertEquals("REMOVED", me.path("lastRoom").path("reason").asText());
    assertEquals("482916", me.path("lastRoom").path("code").asText());
    assertTrue(me.path("room").isNull());
  }

  @Test
  void Presence_MissingRedisTreatedOnline() {
    fx.room("r1", "482916", "GOMOKU", 2, "PUBLIC", 1);
    fx.join("r1", 1, 1, true);
    Member unknown = fx.join("r1", 2, 2, false);
    unknown.lastSeen = null;
    ObjectNode me = fx.sessionService.me(1);
    assertEquals("r1", me.path("room").path("id").asText());
    assertTrue(me.path("room").path("members").get(1).path("online").isNull());
    assertTrue(me.path("room").path("members").get(1).path("offlineSince").isNull());
    assertTrue(me.path("lastRoom").isNull());
  }
}
