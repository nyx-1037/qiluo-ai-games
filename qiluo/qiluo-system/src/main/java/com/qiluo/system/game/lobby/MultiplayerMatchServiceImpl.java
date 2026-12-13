package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.api.MultiplayerMatchService;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Player;
import com.qiluo.system.game.engine.GameEngine;
import com.qiluo.system.game.engine.GameEngines;
import com.qiluo.system.game.domain.GameRuleVersions;
import com.qiluo.system.game.mapper.GameMapper;
import com.qiluo.system.game.mapper.MatchPlayerMapper;
import com.qiluo.system.game.service.MatchStore;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * 大厅与对局核心的唯一接缝实现。
 *
 * <p>创建多人对局必须加入调用方事务（大厅侧已锁房间行），这里只插入新对局行与参与者行、
 * 写初始事件帧，不等待任何既有对局行，因此不会与“结算持对局行再删房间”形成环。
 * AI 补位使用内置本地人设：不写 `game_agent`、不计费、不创建任务。
 */
@Service
public class MultiplayerMatchServiceImpl implements MultiplayerMatchService {
  private final GameMapper mapper;
  private final MatchPlayerMapper players;
  private final MatchStore store;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public MultiplayerMatchServiceImpl(GameMapper mapper, MatchPlayerMapper players, MatchStore store,
      Clock clock) {
    this.mapper = mapper;
    this.players = players;
    this.store = store;
    this.clock = clock;
  }

  @Override
  public String createMultiplayer(MatchSetup setup) {
    Match existing = mapper.created(setup.hostUserId(), setup.commandId());
    if (existing != null) {
      ObjectNode saved = read(existing.payload);
      require(MatchPlayers.multi(saved) && setup.roomId().equals(saved.path("roomId").asText()),
          409, "开局命令发生冲突");
      return existing.id;
    }
    MultiplayerGames.GameMeta meta;
    try {
      meta = MultiplayerGames.openOrFail(setup.gameType());
    } catch (IllegalArgumentException unsupported) {
      throw new GameException(400, "不支持的游戏类型");
    }
    require(meta.players().contains(setup.seats()), 400,
        "该游戏不支持 " + setup.seats() + " 人联机");
    Match row = new Match();
    row.id = UUID.randomUUID().toString();
    row.userId = setup.hostUserId();
    row.commandId = setup.commandId();
    row.gameType = setup.gameType();
    row.status = "PLAYING";
    row.createTime = LocalDateTime.now(clock);
    row.updateTime = row.createTime;
    ObjectNode payload = object().put("arena", "MULTI")
        .put("variant", setup.variant() == null ? "" : setup.variant())
        .put("source", setup.source() == null ? "ROOM" : setup.source().name())
        .put("roomId", setup.roomId()).put("configVersion", 0).put("moveCount", 0);
    ArrayNode humans = payload.putArray("humans");
    for (MatchSetup.Human human : setup.humans()) {
      humans.add(object().put("seat", human.seat()).put("userId", human.userId()));
    }
    ArrayNode seats = payload.putArray("seats");
    for (int seat = 0; seat < setup.seats(); seat++) {
      MatchSetup.Human human = humanAt(setup.humans(), seat);
      if (human == null) {
        seats.add(MatchPlayers.aiSeat(seat));
      } else {
        seats.add(object().put("seat", seat)
            .put("name", human.name() == null || human.name().isBlank() ? "玩家" : human.name())
            .put("avatar", human.avatar() == null ? "human" : human.avatar())
            .put("human", true).put("personality", ""));
      }
    }
    payload.putArray("moves");
    ObjectNode initial;
    try {
      GameEngine engine = GameEngines.get(row.gameType);
      initial = engine.initial(setup.seats(), random.nextLong(), setup.variant());
    } catch (IllegalArgumentException invalid) {
      throw new GameException(400, invalid.getMessage());
    }
    payload.set("state", initial.put("ruleVersion", GameRuleVersions.current(row.gameType)));
    row.payload = payload.toString();
    require(mapper.insertMatch(row) == 1, 409, "对局保存失败");
    for (MatchSetup.Human human : setup.humans()) {
      Player participant = new Player();
      participant.matchId = row.id;
      participant.userId = human.userId();
      participant.seat = human.seat();
      require(players.insertPlayer(participant) == 1, 409, "参与者保存失败");
    }
    store.snapshot(row, "@initial", null);
    return row.id;
  }

  @Override
  public boolean inLiveMultiplayer(long userId) {
    return players.liveCount(userId) > 0;
  }

  @Override
  public void onMatchFinished(String matchId) {
    // 先删成员再删房间；房间已删时两条语句都静默返回 0（幂等）。
    players.deleteRoomMembersByMatch(matchId);
    players.deleteRoomByMatch(matchId);
  }

  private static MatchSetup.Human humanAt(List<MatchSetup.Human> humans, int seat) {
    for (MatchSetup.Human human : humans) {
      if (human.seat() == seat) {
        return human;
      }
    }
    return null;
  }
}
