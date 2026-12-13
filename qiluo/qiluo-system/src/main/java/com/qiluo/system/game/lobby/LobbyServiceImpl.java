package com.qiluo.system.game.lobby;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.LobbyContracts.AiFill;
import com.qiluo.common.game.LobbyContracts.CreateRoom;
import com.qiluo.common.game.LobbyContracts.JoinRoom;
import com.qiluo.common.game.LobbyContracts.QueueRequest;
import com.qiluo.common.game.LobbyContracts.Ready;
import com.qiluo.common.game.api.LobbyService;
import org.springframework.stereotype.Service;

/** 大厅应用服务门面：房间生命周期、匹配与我的联机上下文按领域委派，控制器只依赖本接口。 */
@Service
public class LobbyServiceImpl implements LobbyService {
  private final RoomService rooms;
  private final MatchmakingService matchmaking;
  private final LobbySessionService sessions;

  public LobbyServiceImpl(RoomService rooms, MatchmakingService matchmaking,
      LobbySessionService sessions) {
    this.rooms = rooms;
    this.matchmaking = matchmaking;
    this.sessions = sessions;
  }

  @Override
  public ObjectNode rooms(long userId, String gameType, int page, int pageSize) {
    return rooms.rooms(userId, gameType, page, pageSize);
  }

  @Override
  public ObjectNode me(long userId) {
    return sessions.me(userId);
  }

  @Override
  public ObjectNode createRoom(long userId, CreateRoom input) {
    return rooms.create(userId, input);
  }

  @Override
  public ObjectNode joinRoom(long userId, JoinRoom input) {
    return rooms.join(userId, input);
  }

  @Override
  public ObjectNode room(long userId, String roomId, boolean hidden) {
    return rooms.room(userId, roomId, hidden);
  }

  @Override
  public ObjectNode ready(long userId, String roomId, Ready input) {
    return rooms.ready(userId, roomId, input);
  }

  @Override
  public ObjectNode aiFill(long userId, String roomId, AiFill input) {
    return rooms.aiFill(userId, roomId, input);
  }

  @Override
  public ObjectNode leaveRoom(long userId, String roomId) {
    return rooms.leave(userId, roomId);
  }

  @Override
  public ObjectNode start(long userId, String roomId) {
    return rooms.start(userId, roomId);
  }

  @Override
  public ObjectNode cancelStart(long userId, String roomId) {
    return rooms.cancelStart(userId, roomId);
  }

  @Override
  public ObjectNode enqueue(long userId, QueueRequest input) {
    return matchmaking.enqueue(userId, input);
  }

  @Override
  public ObjectNode queue(long userId, boolean hidden) {
    return matchmaking.queue(userId, hidden);
  }

  @Override
  public ObjectNode cancelQueue(long userId) {
    return matchmaking.cancelQueue(userId);
  }
}
