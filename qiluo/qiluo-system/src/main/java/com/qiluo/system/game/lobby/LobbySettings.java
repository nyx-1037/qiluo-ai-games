package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.GameException.require;

import com.qiluo.system.service.ISysConfigService;
import org.springframework.stereotype.Component;

/**
 * 大厅与排行榜的运行时配置。
 *
 * <p>沿用 {@code sys.ratelimit.*} 的读取方式：{@code sys_config} 旁路缓存、越界或解析失败回落默认值。
 * 直接改库后需删除 Redis 的 {@code sys_config:<键>} 才立即生效。
 */
@Component
public class LobbySettings {
  public static final String MIN_RATED_GAMES = "sys.game.rating.minRatedGames";
  public static final String QUEUE_OFFLINE_SECONDS = "sys.game.queue.offlineSeconds";
  public static final String ROOM_OFFLINE_SECONDS = "sys.game.room.offlineSeconds";
  public static final String SOLO_IDLE_DAYS = "sys.game.match.soloIdleDays";
  public static final String MULTI_IDLE_HOURS = "sys.game.match.idleHours";

  public static final int DEFAULT_MIN_RATED_GAMES = 5;
  public static final int DEFAULT_QUEUE_OFFLINE_SECONDS = 90;
  public static final int DEFAULT_ROOM_OFFLINE_SECONDS = 90;
  public static final int DEFAULT_SOLO_IDLE_DAYS = 14;
  public static final int DEFAULT_MULTI_IDLE_HOURS = 24;

  private final ISysConfigService config;

  public LobbySettings(ISysConfigService config) {
    this.config = config;
  }

  /** 上榜门槛：0–100，越界回落 5。 */
  public int minRatedGames() {
    int value = integer(MIN_RATED_GAMES, DEFAULT_MIN_RATED_GAMES);
    return value < 0 || value > 100 ? DEFAULT_MIN_RATED_GAMES : value;
  }

  /** 队列离线：5–300 秒，越界回落 90。 */
  public int queueOfflineSeconds() {
    int value = integer(QUEUE_OFFLINE_SECONDS, DEFAULT_QUEUE_OFFLINE_SECONDS);
    return value < 5 || value > 300 ? DEFAULT_QUEUE_OFFLINE_SECONDS : value;
  }

  /** 房间离线：10–600 秒，越界回落 90。 */
  public int roomOfflineSeconds() {
    int value = integer(ROOM_OFFLINE_SECONDS, DEFAULT_ROOM_OFFLINE_SECONDS);
    return value < 10 || value > 600 ? DEFAULT_ROOM_OFFLINE_SECONDS : value;
  }

  /** 单人局无走子可续期天数：0–3650，0 表示永不超时；越界回落 14。 */
  public int soloIdleDays() {
    int value = integer(SOLO_IDLE_DAYS, DEFAULT_SOLO_IDLE_DAYS);
    return value < 0 || value > 3650 ? DEFAULT_SOLO_IDLE_DAYS : value;
  }

  /** 多人局无走子可续期小时：0–8760，0 表示永不超时；越界回落 24。 */
  public int multiIdleHours() {
    int value = integer(MULTI_IDLE_HOURS, DEFAULT_MULTI_IDLE_HOURS);
    return value < 0 || value > 8760 ? DEFAULT_MULTI_IDLE_HOURS : value;
  }

  /** 分页契约：page ≥ 1、1 ≤ pageSize ≤ 100，越界一律 400，不静默截断。 */
  public static void page(int page, int pageSize) {
    require(page >= 1 && pageSize >= 1 && pageSize <= 100, 400, "分页参数越界");
  }

  private int integer(String key, int fallback) {
    try {
      String value = config.selectConfigByKey(key);
      return value == null || value.isBlank() ? fallback : Integer.parseInt(value.trim());
    } catch (RuntimeException invalid) {
      return fallback;
    }
  }
}
