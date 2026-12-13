package com.qiluo.system.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.Board;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LeaderboardServiceImplTest {
  private LobbyFixture fx;

  @BeforeEach
  void setup() {
    fx = new LobbyFixture();
    for (long id = 1; id <= 6; id++) {
      fx.user(id, "玩家" + id);
    }
    fx.user(9, "看客");
    fx.stats("GOMOKU", 1, 1300, 10, 5, 3, 2, 0, 0, 0, 0);
    fx.stats("GOMOKU", 2, 1250, 10, 8, 1, 1, 0, 0, 0, 0);
    fx.stats("GOMOKU", 3, 1250, 6, 8, 0, 1, 0, 0, 0, 0);
    fx.stats("GOMOKU", 4, 1200, 5, 5, 0, 0, 0, 0, 0, 0);
    fx.stats("GOMOKU", 5, 1210, 4, 3, 1, 0, 0, 0, 0, 0);
  }

  @Test
  void Rated_SortByRatingThenWinsThenFewerGames() {
    ObjectNode board = fx.leaderboard.leaderboard(9, "GOMOKU", Board.RATED, 1, 20);
    assertEquals(4, board.path("total").asInt());
    assertEquals(1L, board.path("rows").get(0).path("rank").asLong());
    assertEquals("玩家1", board.path("rows").get(0).path("name").asText());
    assertEquals("玩家3", board.path("rows").get(1).path("name").asText());
    assertEquals("玩家2", board.path("rows").get(2).path("name").asText());
    assertEquals("玩家4", board.path("rows").get(3).path("name").asText());
    assertEquals(1300, board.path("rows").get(0).path("rating").asInt());
    assertTrue(board.path("rows").get(0).path("aiWins").isNull());
  }

  @Test
  void Rated_ProvisionalNotListed() {
    ObjectNode board = fx.leaderboard.leaderboard(5, "GOMOKU", Board.RATED, 1, 20);
    assertEquals(4, board.path("total").asInt());
    for (var row : board.path("rows")) {
      assertFalse(row.path("me").asBoolean());
    }
  }

  @Test
  void Me_ProvisionalShowsRemaining() {
    ObjectNode me = (ObjectNode) fx.leaderboard.leaderboard(5, "GOMOKU", Board.RATED, 1, 20)
        .path("me");
    assertTrue(me.path("provisional").asBoolean());
    assertEquals(4, me.path("ratedGames").asInt());
    assertEquals(5, me.path("minRatedGames").asInt());
    assertEquals(1, me.path("remaining").asInt());
    assertEquals(1210, me.path("rating").asInt());
    assertTrue(me.path("rank").isNull());
  }

  @Test
  void Me_RankMatchesPosition() {
    ObjectNode board = fx.leaderboard.leaderboard(3, "GOMOKU", Board.RATED, 1, 20);
    ObjectNode me = (ObjectNode) board.path("me");
    assertEquals(2, me.path("rank").asInt());
    assertFalse(me.path("provisional").asBoolean());
    assertTrue(board.path("rows").get(1).path("me").asBoolean());
  }

  @Test
  void Ai_SortByWinsThenWinRate() {
    fx.stats("GOMOKU", 1, 1200, 0, 0, 0, 0, 20, 10, 10, 0);
    fx.stats("GOMOKU", 2, 1200, 0, 0, 0, 0, 12, 10, 2, 0);
    fx.stats("GOMOKU", 3, 1200, 0, 0, 0, 0, 30, 12, 18, 0);
    ObjectNode board = fx.leaderboard.leaderboard(9, "GOMOKU", Board.AI, 1, 20);
    assertEquals(3, board.path("total").asInt());
    assertEquals("玩家3", board.path("rows").get(0).path("name").asText());
    assertEquals("玩家2", board.path("rows").get(1).path("name").asText());
    assertEquals("玩家1", board.path("rows").get(2).path("name").asText());
    assertTrue(board.path("rows").get(0).path("rating").isNull());
    assertEquals(12, board.path("rows").get(0).path("aiWins").asInt());
  }

  @Test
  void Adventure_Returns400() {
    GameException error = assertThrows(GameException.class,
        () -> fx.leaderboard.leaderboard(1, "ADVENTURE", Board.RATED, 1, 20));
    assertEquals(400, error.getCode());
    assertEquals("该游戏不设排行榜", error.getMessage());
  }

  @Test
  void DisabledUserExcluded() {
    fx.stats("GOMOKU", 6, 1400, 10, 9, 1, 0, 0, 0, 0, 0);
    fx.users.remove(6L);
    ObjectNode board = fx.leaderboard.leaderboard(9, "GOMOKU", Board.RATED, 1, 20);
    assertEquals(4, board.path("total").asInt());
    for (var row : board.path("rows")) {
      assertFalse("玩家6".equals(row.path("name").asText()));
    }
  }

  @Test
  void UnknownType_Returns400() {
    GameException error = assertThrows(GameException.class,
        () -> fx.leaderboard.leaderboard(1, "BOGUS", Board.RATED, 1, 20));
    assertEquals(400, error.getCode());
    assertEquals("不支持的游戏类型", error.getMessage());
  }
}
