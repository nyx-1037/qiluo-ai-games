package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.Action;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.common.game.GameException;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Player;
import com.qiluo.system.game.domain.GameRows.RatingLog;
import com.qiluo.system.game.engine.GameEngines;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 掉线裁决与回合超时：行锁内惰性判定，服务端从不自动推进回合。 */
class DisconnectAdjudicationTest {
  GameServiceFixture f;
  Instant base;

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
    base = f.clock.now;
  }

  private void seen(String id, long... users) {
    for (long user : users) {
      f.sessionService.touch(id, user, false);
    }
  }

  private void advance(long seconds) {
    f.clock.now = f.clock.now.plusSeconds(seconds);
  }

  /** 让当前在走的真人走一步合法动作，把回合交给下一个席位。 */
  private void play(String id, int seat, long user, String command) {
    long version = f.matches.get(id).version;
    ObjectNode legal = GameEngines.get(f.matches.get(id).gameType)
        .legalActions(f.store.state(f.matches.get(id)), seat).get(0);
    f.service.act(user, id, new Command(command, version, new Action(legal)));
  }

  private void landlord(String id, int seat) {
    f.tx.executeWithoutResult(status -> {
      Match row = f.mapper.lockMatchById(id);
      ObjectNode payload = read(row.payload);
      ((ObjectNode) payload.path("state")).put("landlord", seat);
      row.payload = payload.toString();
      assertTrue(f.mapper.casMatch(row) == 1);
    });
  }

  private String lastEventType(String id) {
    return f.moves.stream().filter(move -> move.matchId.equals(id))
        .reduce((first, second) -> second)
        .map(move -> read(move.payload).path("eventType").asText()).orElse("");
  }

  @Test
  void TwoHumans_OpponentOffline_Winner() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    seen(id, 7, 8);
    advance(200);
    seen(id, 7);
    ObjectNode view = f.service.match(7, id);
    assertEquals("FINISHED", view.path("status").asText());
    assertEquals("WIN", view.path("myOutcome").asText());
    assertEquals("OPPONENT_LEFT", view.path("endReason").asText());
    assertTrue(view.path("rated").asBoolean());
    assertEquals("LOSS", f.participants.get(id + ":8").outcome);
    assertEquals("OFFLINE_LOSS", f.participants.get(id + ":8").endReason);
    assertTrue(f.participants.get(id + ":8").leftEarly);
    assertEquals(2, f.ratingLogs.size());
  }

  @Test
  void TwoHumans_BothOffline_Void() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    seen(id, 7, 8);
    advance(200);
    ObjectNode view = f.service.match(7, id);
    assertEquals("FINISHED", view.path("status").asText());
    assertEquals("UNFINISHED", view.path("myOutcome").asText());
    assertEquals("MUTUAL_OFFLINE", view.path("endReason").asText());
    RatingLog log = f.ratingLogs.stream().filter(item -> item.userId == 7).findFirst().orElseThrow();
    assertFalse(log.scored);
    assertEquals("ALL_OFFLINE_VOID", log.unscoredReason);
    assertEquals("MUTUAL_OFFLINE", log.endReason);
  }

  @Test
  void ThreeHumans_OfflineSeatHosted() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    seen(id, 7, 8, 9);
    advance(200);
    seen(id, 7, 8);
    ObjectNode view = f.service.match(7, id);
    assertEquals("PLAYING", view.path("status").asText());
    JsonNode seat = view.path("seats").path(2);
    assertEquals("SYSTEM", seat.path("control").asText());
    assertTrue(seat.path("hosted").asBoolean());
    assertFalse(seat.path("online").asBoolean());
  }

  @Test
  void ThreeStrikes_PermanentCustody() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    seen(id, 7, 8, 9);
    long version = 0;
    // 掷出 6 会追加回合，累计到 3 次的席位不固定；循环直到出现永久代管。
    for (int step = 0; step < 30
        && read(f.matches.get(id).payload).path("systemSeats").isEmpty(); step++) {
      advance(181);
      // 模拟三名玩家都在轮询：回合超时期间仍在场，只是不行动。
      seen(id, 7, 8, 9);
      f.service.requestAi(7, id, version);
      version++;
    }
    ObjectNode payload = read(f.matches.get(id).payload);
    assertEquals(1, payload.path("systemSeats").size());
    int hostedSeat = payload.path("systemSeats").path(0).asInt();
    assertEquals("PLAYING", f.matches.get(id).status);
    ObjectNode view = f.service.match(7, id);
    assertEquals("SYSTEM", view.path("seats").path(hostedSeat).path("control").asText());
  }

  @Test
  void TwoHumans_ThreeStrikes_LossEndsMatch() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    seen(id, 7, 8);
    long version = 0;
    for (int step = 0; step < 5; step++) {
      advance(181);
      seen(id, 7, 8);
      f.service.requestAi(7, id, version);
      version++;
    }
    Match row = f.matches.get(id);
    assertEquals("FINISHED", row.status);
    ObjectNode payload = read(row.payload);
    assertEquals("TIMEOUT_LEFT", payload.path("endReason").asText());
    Player leaver = f.participants.get(id + ":7");
    assertEquals("LOSS", leaver.outcome);
    assertEquals("TIMEOUT_LEFT", leaver.endReason);
    assertTrue(leaver.leftEarly);
    Player rival = f.participants.get(id + ":8");
    assertEquals("WIN", rival.outcome);
    assertEquals("OPPONENT_LEFT", rival.endReason);
    assertEquals(-16, leaver.ratingDelta);
    assertEquals(16, rival.ratingDelta);
  }

  @Test
  void ReturningPlayer_ResumesManualControl() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    seen(id, 7, 8, 9);
    advance(200);
    seen(id, 7, 8);
    assertEquals("SYSTEM", f.service.match(7, id).path("seats").path(2)
        .path("control").asText());
    seen(id, 9);
    ObjectNode resumed = f.service.match(7, id);
    assertEquals("PLAYING", resumed.path("status").asText());
    assertEquals("HUMAN", resumed.path("seats").path(2).path("control").asText());
    assertFalse(resumed.path("seats").path(2).path("hosted").asBoolean());
  }

  @Test
  void TwoHumans_Abandon_LeaverLosesRated() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    ObjectNode view = f.service.abandon(7, id);
    assertEquals("FINISHED", view.path("status").asText());
    assertEquals("LOSS", view.path("myOutcome").asText());
    assertEquals("SELF_LEFT", view.path("endReason").asText());
    assertEquals("WIN", f.participants.get(id + ":8").outcome);
    assertEquals("OPPONENT_LEFT", f.participants.get(id + ":8").endReason);
    assertTrue(view.path("rated").asBoolean());
    assertEquals(-16, view.path("ratingDelta").asInt());
  }

  @Test
  void ThreeHumans_Abandon_StaysPlayingAndMarksLeft() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    ObjectNode view = f.service.abandon(7, id);
    assertEquals("PLAYING", view.path("status").asText());
    assertTrue(f.participants.get(id + ":7").leftEarly);
    assertEquals("SYSTEM", view.path("seats").path(0).path("control").asText());
    assertTrue(read(f.matches.get(id).payload).path("systemSeats").size() == 1);
  }

  @Test
  void AiSeatTimeout_NeverEndsMatchOrStrikes() {
    // 2 真人 + 1 AI 自由战：AI 回合迟到多次也不能判负或改写人类胜负。
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8);
    seen(id, 7, 8);
    for (int guard = 0; guard < 12 && "PLAYING".equals(f.matches.get(id).status); guard++) {
      ObjectNode view = f.service.match(7, id);
      int turn = view.path("state").path("turn").asInt();
      long version = view.path("version").asLong();
      if (turn == 2) {
        advance(400);
        seen(id, 7, 8);
        f.service.requestAi(7, id, version);
      } else {
        play(id, turn, turn == 0 ? 7 : 8, "g" + guard);
      }
    }
    assertEquals("PLAYING", f.matches.get(id).status, "AI 席位超时不触发三振或判负");
    ObjectNode payload = read(f.matches.get(id).payload);
    assertEquals(0, payload.path("turnTimeouts").path("2").asInt(0));
    assertFalse(payload.path("turnTimeouts").has("0"));
    assertFalse(payload.path("turnTimeouts").has("1"));
  }

  @Test
  void PracticeAiSeatTimeout_DoesNotEndMatchOrStrike() {
    String id = f.multi(GameType.GOMOKU, 2, 7);
    // 只推进 4 手，避免 AI 真的获胜把对局下完；本用例只验证 AI 席位的超时不累计。
    for (int guard = 0; guard < 4; guard++) {
      ObjectNode view = f.service.match(7, id);
      if (!"PLAYING".equals(view.path("status").asText())) {
        break;
      }
      play(id, 0, 7, "h" + guard);
      advance(400);
      f.service.requestAi(7, id, f.matches.get(id).version);
    }
    assertEquals("PLAYING", f.matches.get(id).status);
    ObjectNode payload = read(f.matches.get(id).payload);
    assertFalse(payload.path("turnTimeouts").has("1"), "AI 补位席位不累计超时");
    assertFalse(payload.path("turnTimeouts").has("0"), "练习房真人只在线不行动时也不因 AI 回合累计");
  }

  @Test
  void OfflineSeatInThreeHumans_AutoPlaysWithoutStrike() {
    String id = f.multi(GameType.AEROPLANE, 3, 7, 8, 9);
    seen(id, 7, 8, 9);
    // 9 号停止心跳超过 120 秒，其余两人继续。
    advance(130);
    seen(id, 7, 8);
    // 飞行棋骰子由随机种子驱动，可能出现额外回合；循环上限必须远大于正常轮次，避免周期性偶发失败。
    for (int guard = 0; guard < 200; guard++) {
      ObjectNode view = f.service.match(7, id);
      int turn = view.path("state").path("turn").asInt();
      if (turn == 2) {
        break;
      }
      play(id, turn, turn == 0 ? 7 : 8, "o" + guard);
    }
    ObjectNode view = f.service.match(7, id);
    assertEquals(2, view.path("state").path("turn").asInt());
    assertTrue(view.path("turnAutomated").asBoolean(), "离线席位立即转系统代管");
    assertEquals("SYSTEM", view.path("seats").path(2).path("control").asText());
    ObjectNode after = f.service.requestAi(7, id, view.path("version").asLong());
    JsonNode last = after.path("moves").path(after.path("moves").size() - 1);
    assertEquals(2, last.path("seat").asInt());
    assertEquals("SYSTEM", last.path("source").asText());
    assertTrue(last.path("hosted").asBoolean());
    assertFalse(read(f.matches.get(id).payload).path("turnTimeouts").has("2"),
        "离线代管不计回合超时");
  }

  @Test
  void BannedPlayerOffline_IsNotJudgedLoss() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    seen(id, 7, 8);
    advance(200);
    f.bans.ban(8);
    seen(id, 7);
    ObjectNode view = f.service.match(7, id);
    assertEquals("PLAYING", view.path("status").asText(), "封禁期间的掉线不判负");
    assertTrue(f.ratingLogs.isEmpty());
    f.bans.unban(8);
    seen(id, 8);
    assertEquals("PLAYING", f.service.match(7, id).path("status").asText());
  }

  @Test
  void SameFaction_Abandon_RecordsUnfinishedNotLoss() {
    String id = f.multi(GameType.DOUDIZHU, 3, 7, 8);
    landlord(id, 2); // 地主是 AI：两名真人同为农民
    ObjectNode view = f.service.abandon(7, id);
    assertEquals("FINISHED", view.path("status").asText());
    assertEquals("UNFINISHED", view.path("myOutcome").asText());
    assertEquals("NO_HUMAN_OPPONENT", view.path("unratedReason").asText());
    assertEquals("无真人对手，本局未完成", view.path("result").asText());
    assertEquals("UNFINISHED", f.participants.get(id + ":7").outcome);
    assertEquals("UNFINISHED", f.participants.get(id + ":8").outcome);
    assertFalse(f.participants.get(id + ":8").rated);
    assertTrue(f.ratingLogs.stream().noneMatch(log -> log.scored));
  }

  @Test
  void SameFaction_Offline_RecordsUnfinishedNotLoss() {
    String id = f.multi(GameType.DOUDIZHU, 3, 7, 8);
    landlord(id, 2);
    seen(id, 7, 8);
    advance(200);
    seen(id, 7);
    ObjectNode view = f.service.match(7, id);
    assertEquals("FINISHED", view.path("status").asText());
    assertEquals("UNFINISHED", view.path("myOutcome").asText());
    assertEquals("UNFINISHED", f.participants.get(id + ":8").outcome);
    RatingLog log = f.ratingLogs.stream().filter(item -> item.userId == 8).findFirst()
        .orElseThrow();
    assertFalse(log.scored);
    assertEquals("NO_HUMAN_OPPONENT", log.unscoredReason);
  }

  @Test
  void TurnSecondsZero_GlobalOffDisablesMetadataOverride() {
    f.preference("sys.game.match.turnSeconds", "0");
    String id = f.multi(GameType.XIANGQI, 2, 7, 8);
    seen(id, 7, 8);
    advance(1000);
    seen(id, 7, 8);
    GameException waiting = assertThrows(GameException.class,
        () -> f.service.requestAi(7, id, 0L));
    assertEquals(409, waiting.getCode());
    assertEquals("等待对手行动", waiting.getMessage());
    assertTrue(f.service.match(7, id).path("turnDeadline").isNull());
  }

  @Test
  void TerminalFrameWithoutAction_IsMarkedFinish() {
    String id = f.multi(GameType.GOMOKU, 2, 7, 8);
    seen(id, 7, 8);
    advance(200);
    seen(id, 7);
    assertEquals("FINISHED", f.service.match(7, id).path("status").asText());
    assertEquals("FINISH", lastEventType(id), "掉线判负帧不能标成 SETTINGS");
  }
}
