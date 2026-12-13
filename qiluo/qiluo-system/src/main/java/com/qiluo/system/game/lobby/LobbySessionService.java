package com.qiluo.system.game.lobby;

import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Queue;
import com.qiluo.system.game.domain.LobbyRows.Room;
import com.qiluo.system.game.domain.LobbyRows.Session;
import com.qiluo.system.game.mapper.LobbyMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 我的联机上下文、进行中对局摘要与房间离场原因。
 *
 * <p>{@code me} 不做心跳写入：在场只由房间页与队列页的轮询刷新，避免大厅页把“已经离开的人”
 * 一直保活。会话摘要用 SQL 的 JSON 函数取轮次与系统代管席位，不解析完整 payload。
 */
@Service
public class LobbySessionService {
  private final LobbyMapper mapper;
  private final MatchmakingService matchmaking;
  private final RoomTombstone tombstones;
  private final LobbySettings settings;
  private final Clock clock;

  public LobbySessionService(LobbyMapper mapper, MatchmakingService matchmaking,
      RoomTombstone tombstones, LobbySettings settings, Clock clock) {
    this.mapper = mapper;
    this.matchmaking = matchmaking;
    this.tombstones = tombstones;
    this.settings = settings;
    this.clock = clock;
  }

  /** 房间、队列、进行中的联机对局三者互斥；都没有时三个字段都是 null。 */
  public ObjectNode me(long userId) {
    LocalDateTime now = LocalDateTime.now(clock);
    ObjectNode lastRoom = tombstones.read(userId);
    ObjectNode live = null;
    for (ObjectNode session : sessions(userId)) {
      if ("MULTI".equals(session.path("arena").asText())) {
        live = session;
        break;
      }
    }
    if (live != null) {
      return assemble(null, null, live, lastRoom);
    }
    Member member = mapper.member(userId);
    if (member != null) {
      Room room = mapper.room(member.roomId);
      if (room != null && !"PLAYING".equals(room.status)) {
        ObjectNode view = RoomPresenter.roomView(room, mapper.members(room.id), userId, now,
            settings.roomOfflineSeconds());
        return assemble(view, null, null, lastRoom);
      }
    }
    Queue queue = mapper.queue(userId);
    if (queue != null) {
      return assemble(null, matchmaking.queueView(queue, false, now), null, lastRoom);
    }
    return assemble(null, null, null, lastRoom);
  }

  /**
   * 我全部进行中的对局：联机优先、轮到我优先、其余按更新时间降序。
   *
   * <p>SQL 按竞技场惰性过滤已过可续期的对局：SOLO 用 {@code soloIdleDays}，MULTI 用
   * {@code idleHours}；1 名真人的 MULTI（单人练习房）按单人阈值处理，避免“继续对局”列出
   * 实际已被过期收尾的对局。阈值为 0 表示永不超时，用 1970 年起点代替。
   */
  public List<ObjectNode> sessions(long userId) {
    LocalDateTime now = LocalDateTime.now(clock);
    LocalDateTime soloFreshSince = since(now, settings.soloIdleDays(), ChronoUnit.DAYS);
    LocalDateTime multiFreshSince = since(now, settings.multiIdleHours(), ChronoUnit.HOURS);
    List<Session> rows = new ArrayList<>(mapper.sessions(userId, soloFreshSince, multiFreshSince));
    rows.sort(Comparator.comparingInt(LobbySessionService::group)
        .thenComparing(row -> row.updateTime, Comparator.nullsLast(Comparator.reverseOrder()))
        .thenComparing(row -> row.id));
    List<ObjectNode> result = new ArrayList<>(rows.size());
    for (Session row : rows) {
      result.add(session(row));
    }
    return result;
  }

  private static LocalDateTime since(LocalDateTime now, int amount, ChronoUnit unit) {
    return amount <= 0 ? LocalDateTime.of(1970, 1, 1, 0, 0) : now.minus(amount, unit);
  }

  private ObjectNode session(Session row) {
    String arena = row.arena == null ? "SOLO" : row.arena;
    boolean multi = "MULTI".equals(arena);
    boolean adventure = "ADVENTURE".equals(row.gameType);
    Integer seat = multi ? row.mySeat : row.humanSeat;
    boolean hosted = multi && row.hosted != null && row.hosted != 0;
    // 系统代管时席位不由本人操作，“轮到你”与“代管中”不能同时成立。
    Boolean myTurn;
    if (hosted) {
      myTurn = Boolean.FALSE;
    } else if (seat == null || row.turnSeat == null) {
      myTurn = null;
    } else {
      myTurn = seat.equals(row.turnSeat);
    }
    ObjectNode node = object().put("matchId", row.id).put("gameType", row.gameType)
        .put("gameName", RoomPresenter.gameName(row.gameType)).put("arena", arena)
        .put("status", "PLAYING");
    if (seat == null) {
      node.putNull("mySeat");
    } else {
      node.put("mySeat", seat);
    }
    if (myTurn == null) {
      node.putNull("myTurn");
    } else {
      node.put("myTurn", myTurn);
    }
    node.put("hosted", hosted)
        .put("version", row.version)
        .put("opponentCount", row.opponentCount == null ? 0 : row.opponentCount)
        .put("title", adventure ? row.title : null)
        .put("chapter", adventure ? row.chapter : null)
        .put("updatedAt", row.updateTime == null ? "" : row.updateTime.toString());
    return node;
  }

  private static int group(Session row) {
    if ("MULTI".equals(row.arena)) {
      Integer seat = row.mySeat;
      boolean hosted = row.hosted != null && row.hosted != 0;
      boolean turn = !hosted && seat != null && row.turnSeat != null && seat.equals(row.turnSeat);
      return turn ? 0 : 1;
    }
    return 2;
  }

  private static ObjectNode assemble(ObjectNode room, ObjectNode queue, ObjectNode live,
      ObjectNode lastRoom) {
    ObjectNode result = object();
    result.set("room", room);
    result.set("queue", queue);
    result.set("liveMatch", live);
    result.set("lastRoom", lastRoom);
    return result;
  }
}
