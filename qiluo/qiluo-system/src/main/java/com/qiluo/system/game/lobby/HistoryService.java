package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.LobbyContracts.MAX_KEYWORD_LENGTH;
import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.Arena;
import com.qiluo.common.game.LobbyContracts.MatchStatus;
import com.qiluo.common.game.LobbyContracts.Outcome;
import com.qiluo.system.game.domain.LobbyRows.Bucket;
import com.qiluo.system.game.domain.LobbyRows.History;
import com.qiluo.system.game.domain.LobbyRows.Opponent;
import com.qiluo.system.game.mapper.LobbyMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 对局历史与个人统计：服务端分页与筛选，行是摘要，不含完整 state 与动作列表。
 *
 * <p>结果按“主结果 + 结束原因”结构化下发，界面不靠文案推导；筛选 outcome 只看我的主结果，
 * status 只看数据库状态。人机桶来自 {@code game_player_stats.ai_*}，联机桶聚合永不清理的
 * {@code game_rating_log}（排除单人/人机行的 SINGLE_HUMAN）。文字冒险只出现在历史列表。
 */
@Service
public class HistoryService {
  private final LobbyMapper mapper;

  public HistoryService(LobbyMapper mapper) {
    this.mapper = mapper;
  }

  public ObjectNode history(long me, String gameType, MatchStatus status, Outcome outcome,
      Arena arena, String keyword, int page, int pageSize) {
    LobbySettings.page(page, pageSize);
    String type = null;
    if (gameType != null && !gameType.isBlank()) {
      type = knownType(gameType);
    }
    String search = keyword == null || keyword.isBlank() ? null : keyword;
    if (search != null && search.length() > MAX_KEYWORD_LENGTH) {
      throw new GameException(400, "搜索关键词过长");
    }
    String statusName = status == null ? null : status.name();
    String outcomeName = outcome == null ? null : outcome.name();
    String arenaName = arena == null ? null : arena.name();
    long offset = (long) (page - 1) * pageSize;
    int total = mapper.historyTotal(me, type, statusName, outcomeName, arenaName, search);
    List<History> rows = mapper.history(me, type, statusName, outcomeName, arenaName, search,
        offset, pageSize);
    Map<String, List<String>> opponents = opponents(me, rows);
    ObjectNode result = object().put("total", total).put("page", page).put("pageSize", pageSize);
    ArrayNode list = result.putArray("rows");
    for (History row : rows) {
      list.add(row(row, opponents.getOrDefault(row.id, List.of())));
    }
    return result;
  }

  public ObjectNode historyStats(long me) {
    Map<String, Bucket> solo = new LinkedHashMap<>();
    for (Bucket row : mapper.soloStats(me)) {
      solo.put(row.gameType, row);
    }
    Map<String, Bucket> multi = new LinkedHashMap<>();
    for (Bucket row : mapper.multiStats(me)) {
      multi.put(row.gameType, row);
    }
    int played = 0;
    int wins = 0;
    int losses = 0;
    int draws = 0;
    int unfinished = 0;
    int soloPlayed = 0;
    int soloWins = 0;
    int soloLosses = 0;
    int soloDraws = 0;
    int soloUnfinished = 0;
    int multiPlayed = 0;
    int multiWins = 0;
    int multiLosses = 0;
    int multiDraws = 0;
    int multiUnfinished = 0;
    ObjectNode result = object();
    ArrayNode games = result.putArray("games");
    for (MultiplayerGames.GameMeta game : MultiplayerGames.all()) {
      if ("ADVENTURE".equals(game.type())) {
        continue;
      }
      Bucket one = solo.getOrDefault(game.type(), new Bucket());
      Bucket many = multi.getOrDefault(game.type(), new Bucket());
      ObjectNode node = games.addObject().put("gameType", game.type())
          .put("gameName", RoomPresenter.gameName(game.type()));
      node.set("solo", RoomPresenter.bucket(one.aiPlayed, one.aiWins, one.aiLosses,
          one.aiDraws, one.aiUnfinished));
      node.set("multi", RoomPresenter.bucket(many.multiPlayed, many.multiWins, many.multiLosses,
          many.multiDraws, many.multiUnfinished));
      soloPlayed += one.aiPlayed;
      soloWins += one.aiWins;
      soloLosses += one.aiLosses;
      soloDraws += one.aiDraws;
      soloUnfinished += one.aiUnfinished;
      multiPlayed += many.multiPlayed;
      multiWins += many.multiWins;
      multiLosses += many.multiLosses;
      multiDraws += many.multiDraws;
      multiUnfinished += many.multiUnfinished;
    }
    played = soloPlayed + multiPlayed;
    wins = soloWins + multiWins;
    losses = soloLosses + multiLosses;
    draws = soloDraws + multiDraws;
    unfinished = soloUnfinished + multiUnfinished;
    result.set("total", RoomPresenter.bucket(played, wins, losses, draws, unfinished));
    result.set("solo", RoomPresenter.bucket(soloPlayed, soloWins, soloLosses, soloDraws,
        soloUnfinished));
    result.set("multi", RoomPresenter.bucket(multiPlayed, multiWins, multiLosses, multiDraws,
        multiUnfinished));
    return result;
  }

  private ObjectNode row(History row, List<String> names) {
    boolean multi = "MULTI".equals(row.arena);
    boolean adventure = "ADVENTURE".equals(row.gameType);
    Integer mySeat = multi ? row.mySeat : row.soloSeat;
    String outcome = multi ? row.playerOutcome : row.soloOutcome;
    String endReason = multi ? row.playerEndReason : row.soloEndReason;
    Boolean rated;
    if (multi) {
      rated = row.playerOutcome == null ? null
          : row.logScored != null ? row.logScored != 0
          : row.playerRated != null && row.playerRated != 0;
    } else {
      rated = "true".equals(row.soloRated) ? Boolean.TRUE
          : "false".equals(row.soloRated) ? Boolean.FALSE
          : row.logScored == null ? null : row.logScored != 0;
    }
    Integer delta = Boolean.TRUE.equals(rated)
        ? multi ? (row.playerRatingDelta != null ? row.playerRatingDelta : row.logDelta)
            : (row.soloRatingDelta != null ? row.soloRatingDelta : row.logDelta)
        : null;
    Integer after = Boolean.TRUE.equals(rated)
        ? (row.logRatingAfter != null ? row.logRatingAfter : row.soloRatingAfter) : null;
    String unrated = Boolean.FALSE.equals(rated)
        ? (row.logUnscoredReason != null ? row.logUnscoredReason : row.soloUnratedReason) : null;
    long duration = row.createTime == null || row.updateTime == null ? 0
        : Math.max(0, Duration.between(row.createTime, row.updateTime).toMillis());
    ObjectNode node = object().put("id", row.id).put("gameType", row.gameType)
        .put("gameName", RoomPresenter.gameName(row.gameType))
        .put("variant", RoomPresenter.safe(row.variant))
        .put("variantLabel", RoomPresenter.variantLabel(row.gameType, row.variant))
        .put("arena", row.arena)
        .put("source", multi ? row.source : null)
        .put("status", row.status);
    if (outcome == null) {
      node.putNull("outcome");
    } else {
      node.put("outcome", outcome);
    }
    if (endReason == null) {
      node.putNull("endReason");
    } else {
      node.put("endReason", endReason);
    }
    if (mySeat == null) {
      node.putNull("mySeat");
    } else {
      node.put("mySeat", mySeat);
    }
    if (row.seatCount == null) {
      node.putNull("seatCount");
    } else {
      node.put("seatCount", row.seatCount);
    }
    ArrayNode opponents = node.putArray("opponents");
    names.stream().limit(3).forEach(opponents::add);
    node.put("opponentCount", names.size());
    if (row.moveCount == null) {
      node.putNull("moveCount");
    } else {
      node.put("moveCount", row.moveCount);
    }
    node.put("durationMs", duration);
    if (rated == null) {
      node.putNull("rated");
    } else {
      node.put("rated", rated);
    }
    node.put("ratingDelta", delta).put("ratingAfter", after).put("unratedReason", unrated)
        .put("replayable", !"PLAYING".equals(row.status));
    // 中途离场只做展示：多人行取参与者标记，单人行取积分流水；旧记录无标记时恒 false。
    boolean leftEarly = multi ? flag(row.playerLeftEarly) : flag(row.logLeftEarly);
    node.put("leftEarly", leftEarly);
    node.put("title", adventure ? row.title : null);
    node.put("chapter", adventure ? row.chapter : null);
    node.put("createdAt", row.createTime == null ? "" : row.createTime.toString())
        .put("updatedAt", row.updateTime == null ? "" : row.updateTime.toString());
    return node;
  }

  private Map<String, List<String>> opponents(long me, List<History> rows) {
    List<String> ids = new ArrayList<>();
    for (History row : rows) {
      if ("MULTI".equals(row.arena)) {
        ids.add(row.id);
      }
    }
    Map<String, List<String>> names = new LinkedHashMap<>();
    if (ids.isEmpty()) {
      return names;
    }
    for (Opponent opponent : mapper.historyOpponents(me, ids)) {
      names.computeIfAbsent(opponent.matchId, key -> new ArrayList<>()).add(opponent.name);
    }
    return names;
  }

  private static String knownType(String gameType) {
    try {
      MultiplayerGames.of(gameType);
      return gameType;
    } catch (IllegalArgumentException unknown) {
      throw new GameException(400, "不支持的游戏类型");
    }
  }

  private static boolean flag(Integer value) {
    return value != null && value != 0;
  }
}
