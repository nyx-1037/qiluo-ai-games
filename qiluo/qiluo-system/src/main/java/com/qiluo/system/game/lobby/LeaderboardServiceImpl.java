package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.Arena;
import com.qiluo.common.game.LobbyContracts.Board;
import com.qiluo.common.game.LobbyContracts.MatchStatus;
import com.qiluo.common.game.LobbyContracts.Outcome;
import com.qiluo.common.game.api.LeaderboardService;
import com.qiluo.system.game.domain.LobbyRows.Display;
import com.qiluo.system.game.domain.LobbyRows.Rank;
import com.qiluo.system.game.mapper.LobbyMapper;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 排行榜、历史、统计与会话的只读门面。
 *
 * <p>榜单排序由服务端保证：天梯 积分↓ → 计分胜场↓ → 计分场次↑ → user_id↑；人机 胜场↓ →
 * 胜率↓ → 场次↑ → user_id↑。公开榜只列满门槛的账号；定级中只给本人看积分与进度。
 * 文字冒险与未知类型一律 400，停用/删除账号由 SQL 的 sys_user 条件排除。
 */
@Service
public class LeaderboardServiceImpl implements LeaderboardService {
  private final LobbyMapper mapper;
  private final HistoryService history;
  private final LobbySessionService sessions;
  private final LobbySettings settings;

  public LeaderboardServiceImpl(LobbyMapper mapper, HistoryService history,
      LobbySessionService sessions, LobbySettings settings) {
    this.mapper = mapper;
    this.history = history;
    this.sessions = sessions;
    this.settings = settings;
  }

  @Override
  public ObjectNode leaderboard(long userId, String gameType, Board board, int page, int pageSize) {
    LobbySettings.page(page, pageSize);
    String type = rankedType(gameType);
    Board selected = board == null ? Board.RATED : board;
    int minRated = settings.minRatedGames();
    long offset = (long) (page - 1) * pageSize;
    int total = mapper.leaderboardTotal(type, selected.name(), minRated);
    List<Rank> rows = mapper.leaderboard(type, selected.name(), minRated, offset, pageSize);
    ObjectNode result = object().put("gameType", type).put("board", selected.name())
        .put("total", total).put("page", page).put("pageSize", pageSize)
        .put("minRatedGames", minRated);
    ArrayNode list = result.putArray("rows");
    long rank = offset;
    for (Rank row : rows) {
      list.add(rankRow(++rank, row, selected, userId));
    }
    result.set("me", me(userId, type, selected, minRated));
    return result;
  }

  @Override
  public ObjectNode history(long userId, String gameType, MatchStatus status, Outcome outcome,
      Arena arena, String keyword, int page, int pageSize) {
    return history.history(userId, gameType, status, outcome, arena, keyword, page, pageSize);
  }

  @Override
  public ObjectNode historyStats(long userId) {
    return history.historyStats(userId);
  }

  @Override
  public List<ObjectNode> sessions(long userId) {
    return sessions.sessions(userId);
  }

  private ObjectNode rankRow(long rank, Rank row, Board board, long viewer) {
    boolean ai = board == Board.AI;
    ObjectNode node = object().put("rank", rank).put("name", RoomPresenter.safeName(row.name))
        .put("avatar", row.avatar).put("me", row.userId == viewer);
    if (ai) {
      node.putNull("rating").put("played", row.aiPlayed).put("wins", row.aiWins)
          .put("losses", row.aiLosses).put("draws", row.aiDraws)
          .put("aiWins", row.aiWins);
      putRate(node, row.aiPlayed, row.aiWins, row.aiDraws);
    } else {
      node.put("rating", row.rating).put("played", row.ratedPlayed).put("wins", row.ratedWins)
          .put("losses", row.ratedLosses).put("draws", row.ratedDraws).putNull("aiWins");
      putRate(node, row.ratedPlayed, row.ratedWins, row.ratedDraws);
    }
    return node;
  }

  private ObjectNode me(long userId, String type, Board board, int minRated) {
    Rank stats = mapper.userStats(type, userId);
    String name = stats == null ? null : stats.name;
    String avatar = stats == null ? null : stats.avatar;
    if (stats == null) {
      Display display = mapper.displayUser(userId);
      name = display == null ? "" : display.name;
      avatar = display == null ? null : display.avatar;
    }
    Rank row = stats == null ? new Rank() : stats;
    if (row.rating == 0) {
      row.rating = 1200;
    }
    ObjectNode node = object().put("name", RoomPresenter.safeName(name)).put("avatar", avatar)
        .put("me", true);
    if (board == Board.AI) {
      node.putNull("rank").putNull("rating").put("played", row.aiPlayed)
          .put("wins", row.aiWins).put("losses", row.aiLosses).put("draws", row.aiDraws)
          .put("aiWins", row.aiWins);
      putRate(node, row.aiPlayed, row.aiWins, row.aiDraws);
      node.put("ratedGames", 0).put("minRatedGames", minRated).put("remaining", 0)
          .put("provisional", false);
      if (row.aiPlayed > 0) {
        node.put("rank", mapper.aiRank(type, userId, row.aiWins, row.aiPlayed));
      }
      return node;
    }
    boolean provisional = row.ratedPlayed < minRated;
    node.putNull("rank").put("rating", row.rating).put("played", row.ratedPlayed)
        .put("wins", row.ratedWins).put("losses", row.ratedLosses).put("draws", row.ratedDraws)
        .putNull("aiWins");
    putRate(node, row.ratedPlayed, row.ratedWins, row.ratedDraws);
    node.put("ratedGames", row.ratedPlayed).put("minRatedGames", minRated)
        .put("remaining", Math.max(0, minRated - row.ratedPlayed)).put("provisional", provisional);
    if (!provisional) {
      node.put("rank", mapper.ratedRank(type, userId, row.rating, row.ratedWins,
          row.ratedPlayed, minRated));
    }
    return node;
  }

  private static void putRate(ObjectNode node, int played, int wins, int draws) {
    if (played == 0) {
      node.putNull("winRate");
    } else {
      node.put("winRate", (wins + 0.5 * draws) / played);
    }
  }

  private static String rankedType(String gameType) {
    require(gameType != null && !gameType.isBlank(), 400, "不支持的游戏类型");
    try {
      MultiplayerGames.GameMeta game = MultiplayerGames.of(gameType);
      require(game.ranked(), 400, "该游戏不设排行榜");
      return game.type();
    } catch (IllegalArgumentException unknown) {
      throw new GameException(400, "不支持的游戏类型");
    }
  }
}
