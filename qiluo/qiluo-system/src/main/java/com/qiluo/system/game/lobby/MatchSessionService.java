package com.qiluo.system.game.lobby;

import com.qiluo.common.constant.CacheConstants;
import com.qiluo.common.core.redis.RedisCache;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 在场（presence）的唯一写入口。
 *
 * <p>在场只是“现在连着”的提示，不是事实源：可续期只看数据库 `game_match.update_time`。
 * Redis 丢失时 {@link #presence} 返回空表，调用方必须按“全部在线”处理，绝不因此判负或代管。
 * 轮询/动作请求即心跳；隐藏页面由前端降频并带 `hidden=1`，这里只记录，不改变离线阈值。
 */
@Component
public class MatchSessionService {
  private static final int PRESENCE_HOURS = 25;

  /** 单个用户的在场快照；`seenAt` 是 epoch 毫秒，与数据库时间戳分离。 */
  public record Presence(long userId, long seenAt, boolean hidden) {}

  /** 在场读写；Redis 实现用于生产，内存实现供测试。 */
  public interface PresenceStore {
    void write(String matchId, long userId, long seenAt, boolean hidden);
    Map<Long, Presence> read(String matchId);
    void forget(String matchId);
  }

  private final PresenceStore store;
  private final Clock clock;

  @Autowired
  public MatchSessionService(RedisCache redis, Clock clock) {
    this.store = new RedisPresence(redis);
    this.clock = clock;
  }

  private MatchSessionService(PresenceStore store, Clock clock) {
    this.store = store;
    this.clock = clock;
  }

  /** 测试用内存实现；行为与 Redis 版一致，只是没有 TTL。 */
  public static MatchSessionService inMemory(Clock clock) {
    return new MatchSessionService(new MemoryPresence(), clock);
  }

  /** 请求即心跳：先刷新请求者，再做任何“别人是否离线”的判定。 */
  public void touch(String matchId, long userId, boolean hidden) {
    try {
      store.write(matchId, userId, clock.millis(), hidden);
    } catch (RuntimeException unavailable) {
      // 缓存故障只降级为“在线状态未知”，规则后果为零。
    }
  }

  /** 对局全部参与者的最近在场时间；空表表示缓存丢失或刚重建。 */
  public Map<Long, Presence> presence(String matchId) {
    try {
      Map<Long, Presence> result = store.read(matchId);
      return result == null ? Map.of() : result;
    } catch (RuntimeException unavailable) {
      return Map.of();
    }
  }

  /** 终局后清掉在场键；TTL 之外再显式删除，避免已结束对局残留在场状态。 */
  public void forget(String matchId) {
    try {
      store.forget(matchId);
    } catch (RuntimeException unavailable) {
      // 忽略：TTL 会兜底。
    }
  }

  private static final class RedisPresence implements PresenceStore {
    private final RedisCache redis;

    private RedisPresence(RedisCache redis) {
      this.redis = redis;
    }

    @Override
    public void write(String matchId, long userId, long seenAt, boolean hidden) {
      String key = CacheConstants.GAME_PRESENCE_KEY + matchId;
      redis.setCacheMapValue(key, "u" + userId, seenAt);
      redis.setCacheMapValue(key, "h" + userId, hidden ? "1" : "0");
      redis.expire(key, PRESENCE_HOURS, TimeUnit.HOURS);
    }

    @Override
    public Map<Long, Presence> read(String matchId) {
      String key = CacheConstants.GAME_PRESENCE_KEY + matchId;
      Map<String, Object> raw = redis.getCacheMap(key);
      Map<Long, Long> seen = new LinkedHashMap<>();
      Map<Long, Boolean> hidden = new LinkedHashMap<>();
      for (Map.Entry<String, Object> entry : raw.entrySet()) {
        String field = entry.getKey();
        if (field.length() < 2) {
          continue;
        }
        long userId = Long.parseLong(field.substring(1));
        if (field.startsWith("u")) {
          seen.put(userId, millis(entry.getValue()));
        } else if (field.startsWith("h")) {
          hidden.put(userId, "1".equals(String.valueOf(entry.getValue())));
        }
      }
      Map<Long, Presence> result = new LinkedHashMap<>();
      for (Map.Entry<Long, Long> entry : seen.entrySet()) {
        result.put(entry.getKey(), new Presence(entry.getKey(), entry.getValue(),
            hidden.getOrDefault(entry.getKey(), false)));
      }
      return result;
    }

    @Override
    public void forget(String matchId) {
      redis.deleteObject(CacheConstants.GAME_PRESENCE_KEY + matchId);
    }

    private static long millis(Object value) {
      if (value instanceof Number number) {
        return number.longValue();
      }
      try {
        return Long.parseLong(String.valueOf(value));
      } catch (NumberFormatException invalid) {
        return 0L;
      }
    }
  }

  /** 测试用内存实现；与 Redis 版的键结构保持同一语义。 */
  private static final class MemoryPresence implements PresenceStore {
    private final Map<String, Map<Long, Presence>> matches = new ConcurrentHashMap<>();

    @Override
    public void write(String matchId, long userId, long seenAt, boolean hidden) {
      matches.computeIfAbsent(matchId, key -> new ConcurrentHashMap<>())
          .put(userId, new Presence(userId, seenAt, hidden));
    }

    @Override
    public Map<Long, Presence> read(String matchId) {
      return new LinkedHashMap<>(matches.getOrDefault(matchId, Map.of()));
    }

    @Override
    public void forget(String matchId) {
      matches.remove(matchId);
    }
  }
}
