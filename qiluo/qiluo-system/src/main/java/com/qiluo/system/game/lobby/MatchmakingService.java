package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.QueueRequest;
import com.qiluo.common.game.api.MultiplayerMatchService;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Queue;
import com.qiluo.system.game.domain.LobbyRows.Room;
import com.qiluo.system.game.mapper.LobbyMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 匹配队列：即到即配 + 积分最近优先，配对成功在同一事务内建房并进入自动开局倒计时。
 *
 * <p>每次入队/心跳只尝试自己所在池；锚点是同池最早入队且不在后台者，候选按（与锚点积分差、
 * 入队时间、user_id）排序。抢占用删除影响行数校验，不足即回滚整个事务，避免多实例重复配对。
 * 后台中的排队者保留在队列但不参与配对；离线超过 {@code sys.game.queue.offlineSeconds} 自动出队。
 */
@Service
public class MatchmakingService {
  private final LobbyMapper mapper;
  private final RoomService rooms;
  private final LobbySettings settings;
  private final MultiplayerMatchService multiplayer;
  private final Clock clock;
  private final TransactionTemplate tx;

  public MatchmakingService(LobbyMapper mapper, RoomService rooms, LobbySettings settings,
      MultiplayerMatchService multiplayer, Clock clock, TransactionTemplate tx) {
    this.mapper = mapper;
    this.rooms = rooms;
    this.settings = settings;
    this.multiplayer = multiplayer;
    this.clock = clock;
    this.tx = tx;
  }

  /** 入队并立即尝试配对；成功后返回匹配房，否则返回排队视图。 */
  public ObjectNode enqueue(long userId, QueueRequest input) {
    LocalDateTime now = LocalDateTime.now(clock);
    MultiplayerGames.Selection selection;
    try {
      selection = MultiplayerGames.select(input.gameType().name(), input.players(),
          input.variant());
    } catch (IllegalArgumentException unknown) {
      throw new GameException(400, "不支持的游戏类型");
    }
    try {
      return tx.execute(status -> {
        require(mapper.lockUser(userId) != null, 403, "用户不可用");
        Member existing = mapper.member(userId);
        if (existing != null) {
          Room current = mapper.room(existing.roomId);
          throw new GameException(409,
              "你已在房间 " + (current == null ? "" : current.code) + " 中");
        }
        require(mapper.queue(userId) == null, 409, "你正在匹配中");
        require(!multiplayer.inLiveMultiplayer(userId), 409, "你有一场联机对局正在进行");
        Queue mine = new Queue();
        mine.userId = userId;
        mine.gameType = input.gameType().name();
        mine.variant = selection.variant();
        mine.players = selection.players();
        Integer rating = mapper.ratingOf(mine.gameType, userId);
        mine.rating = rating == null ? 1200 : rating;
        mine.hidden = false;
        mine.enqueuedAt = now;
        mine.lastSeen = now;
        try {
          mapper.insertQueue(mine);
        } catch (DuplicateKeyException duplicate) {
          throw new GameException(409, "你正在匹配中");
        }
        Room matched = pair(userId, now);
        if (matched != null) {
          return matched(rooms.view(matched, userId, now));
        }
        return enqueueQueued(mine, false, now);
      });
    } catch (ClaimConflict conflict) {
      return recover(userId, false, now);
    } catch (DuplicateKeyException conflict) {
      // 另一个实例在配对时为本用户建房（成员唯一键）：按最新状态返回。
      return recover(userId, false, now);
    }
  }

  /** 队列心跳：刷新在场与后台标记并尝试配对；后台中的排队者不参与配对但保留在队列。 */
  public ObjectNode queue(long userId, boolean hidden) {
    LocalDateTime now = LocalDateTime.now(clock);
    try {
      return tx.execute(status -> {
        Queue mine = mapper.queue(userId);
        if (mine == null) {
          return matchedOrMissing(userId, now);
        }
        mapper.touchQueue(userId, hidden);
        Room matched = pair(userId, now);
        if (matched != null) {
          return matched(rooms.view(matched, userId, now));
        }
        Queue latest = mapper.queue(userId);
        if (latest == null) {
          return matchedOrMissing(userId, now);
        }
        return queueView(latest, hidden, now);
      });
    } catch (ClaimConflict conflict) {
      return recoverHeartbeat(userId, hidden, now);
    } catch (DuplicateKeyException conflict) {
      return recoverHeartbeat(userId, hidden, now);
    }
  }

  /** 取消匹配（幂等）；配对已先落地时返回匹配房而不是取消。 */
  public ObjectNode cancelQueue(long userId) {
    LocalDateTime now = LocalDateTime.now(clock);
    return tx.execute(status -> {
      // 先做写操作：若并发配对已删除我的队列行，DELETE 会阻塞到对方提交，随后返回 0；
      // 此时后续普通读建立新的快照，能看到刚建成的房间。
      int removed = mapper.dequeue(userId);
      if (removed > 0) {
        return object().put("status", "CANCELLED");
      }
      Member member = mapper.member(userId);
      if (member != null) {
        Room room = mapper.room(member.roomId);
        if (room != null && !"PLAYING".equals(room.status)) {
          return matched(rooms.view(room, userId, now));
        }
      }
      return object().put("status", "CANCELLED");
    });
  }

  /**
   * 队列视图供 {@code LobbyMe} 复用。
   *
   * <p>poolSize 是“同池排队人数”，含本人与后台中的排队者，不代表可立即参与配对的人数：
   * 后台者在配对时会被跳过但仍保留在队列，因此 poolSize 可能大于本轮实际可配对数。
   */
  public ObjectNode queueView(Queue mine, boolean hidden, LocalDateTime now) {
    int poolSize = mapper.queuePoolSize(mine.gameType, mine.variant, mine.players);
    return RoomPresenter.queueView(mine, poolSize, hidden, now);
  }

  /** 巡检一轮离线队列；只删除超时行，不改对局、不创建任务。 */
  public int sweepOffline(int limit) {
    LocalDateTime now = LocalDateTime.now(clock);
    LocalDateTime freshSince = now.minusSeconds(settings.queueOfflineSeconds());
    Integer removed = tx.execute(status -> mapper.deleteStaleQueues(freshSince, limit));
    return removed == null ? 0 : removed;
  }

  private Room pair(long requester, LocalDateTime now) {
    Queue mine = mapper.queue(requester);
    if (mine == null) {
      return null;
    }
    LocalDateTime freshSince = now.minusSeconds(settings.queueOfflineSeconds());
    List<Queue> pool = mapper.queuePool(mine.gameType, mine.variant, mine.players, freshSince);
    Queue anchor = null;
    for (Queue row : pool) {
      if (!row.hidden) {
        anchor = row;
        break;
      }
    }
    if (anchor == null) {
      return null;
    }
    List<Queue> candidates = new ArrayList<>();
    for (Queue row : pool) {
      if (row.userId != anchor.userId && !row.hidden) {
        candidates.add(row);
      }
    }
    if (candidates.isEmpty()) {
      return null;
    }
    Queue head = anchor;
    candidates.sort(Comparator
        .comparingInt((Queue row) -> Math.abs(row.rating - head.rating))
        .thenComparing(row -> row.enqueuedAt)
        .thenComparingLong(row -> row.userId));
    List<Queue> selected = new ArrayList<>();
    selected.add(anchor);
    for (Queue row : candidates) {
      if (selected.size() >= mine.players) {
        break;
      }
      selected.add(row);
    }
    List<Long> ids = new ArrayList<>();
    selected.forEach(row -> ids.add(row.userId));
    if (mapper.claim(ids, freshSince) != ids.size()) {
      throw new ClaimConflict();
    }
    Room matched = rooms.createMatchedRoom(selected, mine.gameType, mine.variant, mine.players, now);
    // 请求者可能只是“别人的桌”的旁观者：锚点与最近积分的候选会排除最后入队者。
    // 此时仍让别人成桌，但请求者必须继续 QUEUED，不能把非成员房间当作已配对返回。
    return selected.stream().anyMatch(row -> row.userId == requester) ? matched : null;
  }

  private ObjectNode enqueueQueued(Queue mine, boolean hidden, LocalDateTime now) {
    ObjectNode result = object().put("status", "QUEUED");
    result.set("queue", queueView(mine, hidden, now));
    result.putNull("room");
    return result;
  }

  private ObjectNode matched(ObjectNode room) {
    ObjectNode result = object().put("status", "MATCHED");
    result.putNull("queue");
    result.set("room", room);
    return result;
  }

  /** 队列心跳在“行已被并发配对删除”时的收敛：先看房间，再看队列是否仍在。 */
  private ObjectNode matchedOrMissing(long userId, LocalDateTime now) {
    Member member = mapper.member(userId);
    if (member != null) {
      Room room = mapper.room(member.roomId);
      if (room != null) {
        return object().put("status", "MATCHED").set("room", rooms.view(room, userId, now));
      }
    }
    Queue mine = mapper.queue(userId);
    if (mine != null) {
      return queueView(mine, false, now);
    }
    throw new GameException(404, "你不在匹配队列中");
  }

  private ObjectNode recover(long userId, boolean hidden, LocalDateTime now) {
    Member member = mapper.member(userId);
    if (member != null) {
      Room room = mapper.room(member.roomId);
      if (room != null) {
        return matched(rooms.view(room, userId, now));
      }
    }
    Queue mine = mapper.queue(userId);
    if (mine != null) {
      return enqueueQueued(mine, hidden, now);
    }
    throw new GameException(409, "匹配状态已变化，请重试");
  }

  private ObjectNode recoverHeartbeat(long userId, boolean hidden, LocalDateTime now) {
    Member member = mapper.member(userId);
    if (member != null) {
      Room room = mapper.room(member.roomId);
      if (room != null) {
        return object().put("status", "MATCHED").set("room", rooms.view(room, userId, now));
      }
    }
    Queue mine = mapper.queue(userId);
    if (mine != null) {
      return queueView(mine, hidden, now);
    }
    throw new GameException(404, "你不在匹配队列中");
  }

  /** 抢占行数不足时回滚整个事务；由调用方在事务外收敛为最新状态。 */
  private static final class ClaimConflict extends RuntimeException {}
}
