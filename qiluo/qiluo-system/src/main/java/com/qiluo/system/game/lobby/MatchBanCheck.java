package com.qiluo.system.game.lobby;

import com.qiluo.common.constant.CacheConstants;
import com.qiluo.common.core.redis.RedisCache;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 分层限流“用户级临时封禁”的可替换小端口（SEC-02）。
 *
 * <p>429/423 在进入 Controller 之前返回，封禁期间对局心跳同样被拒绝；若直接按“在场过期”判负，
 * 同出口 IP 的攻击者可以把对手打成掉线判负。掉线裁决与全员离线作废前先查用户级封禁：
 * 命中时把该玩家当作“在场未知”，既不判负也不作废；Redis 不可用时返回 {@code false}
 * （按未封禁处理），规则后果与“在场未知”一致，不阻断玩法。
 */
@Component
public class MatchBanCheck {
  /** 只读查询；生产用 Redis，测试用内存实现。 */
  public interface BanStore {
    boolean banned(long userId);
  }

  /** 与 `RateLimitService.banUser` 使用同一前缀，不新增键空间。 */
  private static final String USER_BAN_KEY = CacheConstants.RATE_LIMIT_BAN_KEY + "user:";

  private final BanStore store;

  @Autowired
  public MatchBanCheck(RedisCache redis) {
    this(new RedisBan(redis));
  }

  private MatchBanCheck(BanStore store) {
    this.store = store;
  }

  /** 测试用：注入可控的内存封禁存储。 */
  public static MatchBanCheck inMemory(MemoryBan store) {
    return new MatchBanCheck(store);
  }

  /** 该用户当前是否处于限流用户级封禁；缓存故障按未封禁处理。 */
  public boolean banned(long userId) {
    try {
      return store.banned(userId);
    } catch (RuntimeException unavailable) {
      return false;
    }
  }

  /** 测试用内存封禁集合；与 Redis 版同一语义，只是没有 TTL。 */
  public static final class MemoryBan implements BanStore {
    private final Set<Long> banned = ConcurrentHashMap.newKeySet();

    public void ban(long userId) {
      banned.add(userId);
    }

    public void unban(long userId) {
      banned.remove(userId);
    }

    @Override
    public boolean banned(long userId) {
      return banned.contains(userId);
    }
  }

  private static final class RedisBan implements BanStore {
    private final RedisCache redis;

    private RedisBan(RedisCache redis) {
      this.redis = redis;
    }

    @Override
    public boolean banned(long userId) {
      return Boolean.TRUE.equals(redis.hasKey(USER_BAN_KEY + userId));
    }
  }
}
