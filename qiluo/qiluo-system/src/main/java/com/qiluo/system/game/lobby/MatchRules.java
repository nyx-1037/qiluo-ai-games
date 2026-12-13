package com.qiluo.system.game.lobby;

import com.qiluo.system.service.ISysConfigService;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 多人对局与积分的运维阈值（`sys_config` 的 `sys.game.*`）。
 *
 * <p>07b §F 的口径：越界或无法解析一律回落默认值，不让配置问题阻断对局。每个键做 30 秒
 * 进程内快照（与 `RateLimitService` 同思路），避免每次 2 秒轮询都打一次配置读取；直接改库后
 * 仍需删除 Redis 的 `sys_config:<键>` 才会在全集群生效。
 *
 * <p>测试通过 {@link #of(Function)} 构造，按调用即时取值，便于在用例里切换阈值。
 */
@Component
public class MatchRules {
  private static final long SNAPSHOT_MILLIS = 30_000;

  private final Function<String, String> source;
  private final LongSupplier now;
  private final Map<String, Cached> cache = new ConcurrentHashMap<>();

  @Autowired
  public MatchRules(ISysConfigService config, Clock clock) {
    this(key -> config.selectConfigByKey(key), clock::millis);
  }

  private MatchRules(Function<String, String> source, LongSupplier now) {
    this.source = source;
    this.now = now;
  }

  /** 测试用：直接读给定取值函数，不做快照。 */
  public static MatchRules of(Function<String, String> source) {
    return new MatchRules(source, null);
  }

  /** 多人局掉线阈值（秒），120 = 默认；也与“隐藏页面仍有低频心跳”的间隔相匹配。 */
  public int offlineSeconds() {
    return value("sys.game.match.offlineSeconds", 120, 30, 900);
  }

  /**
   * 回合时限（秒），0 = 关闭；长考棋类与长局桌游由 {@link MultiplayerGames} 覆盖。
   *
   * <p>配置 0 是“全局关闭”的运维开关：它优先于游戏元数据覆盖，否则象棋/围棋/大富翁在
   * 回合推进故障时无法用配置一键停掉计时。
   */
  public int turnSeconds(String gameType) {
    int configured = value("sys.game.match.turnSeconds", 180, 0, 3600);
    if (configured == 0) {
      return 0;
    }
    Integer override = MultiplayerGames.turnSeconds(gameType);
    return override != null ? override : configured;
  }

  /** 全员离线作废分钟数。 */
  public int allOfflineMinutes() {
    return value("sys.game.match.allOfflineMinutes", 10, 2, 120);
  }

  /** 多人局无走子过期小时数。 */
  public int idleHours() {
    return value("sys.game.match.idleHours", 24, 1, 720);
  }

  /** 单人局无走子过期天数；0 = 永不超时（旧存档同样永不超时）。 */
  public int soloIdleDays() {
    return value("sys.game.match.soloIdleDays", 14, 0, 365);
  }

  /** 同一对手每日计分局上限；0 = 不限。 */
  public int sameOpponentDailyCap() {
    return value("sys.game.rating.sameOpponentDailyCap", 5, 0, 100);
  }

  private int value(String key, int fallback, int min, int max) {
    String raw = read(key);
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    try {
      int parsed = Integer.parseInt(raw.trim());
      return parsed >= min && parsed <= max ? parsed : fallback;
    } catch (NumberFormatException invalid) {
      return fallback;
    }
  }

  private String read(String key) {
    if (now == null) {
      return source.apply(key);
    }
    long millis = now.getAsLong();
    Cached cached = cache.get(key);
    if (cached != null && millis - cached.at() < SNAPSHOT_MILLIS) {
      return cached.value();
    }
    String value = source.apply(key);
    String normalized = value == null ? "" : value;
    cache.put(key, new Cached(normalized, millis));
    return normalized;
  }

  private record Cached(String value, long at) {}
}
