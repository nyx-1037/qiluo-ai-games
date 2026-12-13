package com.qiluo.system.game.lobby;

import static com.qiluo.system.game.infrastructure.GameJson.object;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.constant.CacheConstants;
import com.qiluo.common.core.redis.RedisCache;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 房间离场原因回显（{@code game:room:tombstone:{userId}}，10 分钟）。
 *
 * <p>Redis 只做降级展示：丢失时 {@code LobbyMe.lastRoom} 为 null，绝不据此判定在场或阻止重新加入。
 * 不使用 {@code keys()} 扫描，只读写精确键。
 */
@Component
public class RoomTombstone {
  private static final Logger log = LoggerFactory.getLogger(RoomTombstone.class);
  private static final int TTL_MINUTES = 10;

  private final RedisCache cache;

  public RoomTombstone(RedisCache cache) {
    this.cache = cache;
  }

  public void write(long userId, String roomId, String code, String reason, LocalDateTime at) {
    String key = key(userId);
    try {
      cache.setCacheMapValue(key, "roomId", roomId);
      cache.setCacheMapValue(key, "code", code);
      cache.setCacheMapValue(key, "reason", reason);
      cache.setCacheMapValue(key, "at", at.toString());
      cache.expire(key, TTL_MINUTES, TimeUnit.MINUTES);
    } catch (RuntimeException unavailable) {
      // 缓存故障只影响原因回显，不影响房间事务本身。
      log.debug("房间离场原因写入缓存失败，已跳过", unavailable);
    }
  }

  /** 返回 {@code {code, reason, at}}；无记录或缓存不可用时返回 null。 */
  public ObjectNode read(long userId) {
    String key = key(userId);
    try {
      String code = value(cache.getCacheMapValue(key, "code"));
      String reason = value(cache.getCacheMapValue(key, "reason"));
      String at = value(cache.getCacheMapValue(key, "at"));
      if (code == null || reason == null) {
        return null;
      }
      return object().put("code", code).put("reason", reason)
          .put("at", at == null ? "" : at);
    } catch (RuntimeException unavailable) {
      log.debug("房间离场原因读取失败，按无记录处理", unavailable);
      return null;
    }
  }

  public String reason(long userId) {
    ObjectNode tombstone = read(userId);
    return tombstone == null ? null : tombstone.path("reason").asText(null);
  }

  private static String key(long userId) {
    return CacheConstants.GAME_ROOM_TOMBSTONE_KEY + userId;
  }

  private static String value(Object stored) {
    return stored == null ? null : String.valueOf(stored);
  }
}
