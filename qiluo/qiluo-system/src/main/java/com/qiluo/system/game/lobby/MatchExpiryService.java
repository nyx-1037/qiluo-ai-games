package com.qiluo.system.game.lobby;

import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.lobby.MatchSessionService.Presence;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 对局过期收尾：惰性（任何读取/列表遇到已过期的进行中对局，在行锁内收尾）+ 低频巡检兜底。
 *
 * <p>只处理 `payload.arena` 存在的对局：本次发行前的旧存档没有该字段，永不自动超时。
 * 单人局按 `soloIdleDays`（0 = 永不）结束为“已放弃 · 超时未完成”；多人局按 `idleHours`
 * 或“全员离线超过 `allOfflineMinutes`”作废。巡检只改状态，绝不推进任何回合、不创建任务。
 */
@Service
public class MatchExpiryService {
  private static final Logger LOG = LoggerFactory.getLogger(MatchExpiryService.class);
  private static final int SWEEP_LIMIT = 20;

  private final GameMapper mapper;
  private final MatchSettlement settlement;
  private final MatchSessionService sessions;
  private final MatchRules rules;
  private final MatchBanCheck bans;
  private final TransactionTemplate tx;
  private final Clock clock;

  public MatchExpiryService(GameMapper mapper, MatchSettlement settlement,
      MatchSessionService sessions, MatchRules rules, MatchBanCheck bans, TransactionTemplate tx,
      Clock clock) {
    this.mapper = mapper;
    this.settlement = settlement;
    this.sessions = sessions;
    this.rules = rules;
    this.bans = bans;
    this.tx = tx;
    this.clock = clock;
  }

  /**
   * 只做内存判断，不写库；调用方通常已持有对局行或列表行。
   *
   * <p>1 名真人 + AI 补位的联机房按单人练习的过期口径（`soloIdleDays`），不参与全员离线作废。
   */
  public boolean isExpired(Match row) {
    if (row == null || !"PLAYING".equals(row.status)) {
      return false;
    }
    ObjectNode payload = read(row.payload);
    if (!payload.hasNonNull("arena")) {
      return false;
    }
    LocalDateTime now = LocalDateTime.now(clock);
    if (!MatchPlayers.multi(payload)) {
      return soloExpired(row, now);
    }
    // 练习房（1 真人 + AI 补位）与单人局同口径：14 天续期、永不作废。
    if (MatchPlayers.humans(payload).size() < 2) {
      return soloExpired(row, now);
    }
    if (row.updateTime.plusHours(rules.idleHours()).isBefore(now)) {
      return true;
    }
    return allOffline(row, payload);
  }

  private boolean soloExpired(Match row, LocalDateTime now) {
    int days = rules.soloIdleDays();
    return days > 0 && row.updateTime.plusDays(days).isBefore(now);
  }

  /**
   * 行锁内收尾；调用方必须已锁定对局行。返回是否真的结束了本局。
   */
  public boolean settleIfExpired(Match row) {
    if (!isExpired(row)) {
      return false;
    }
    ObjectNode payload = read(row.payload);
    boolean multi = MatchPlayers.multi(payload);
    List<MatchPlayers.Human> humans = multi ? MatchPlayers.humans(payload)
        : List.of(new MatchPlayers.Human(payload.path("humanSeat").asInt(), row.userId));
    String reason = multi && allOffline(row, payload) ? "ALL_OFFLINE" : "IDLE_TIMEOUT";
    Map<Integer, String> outcomes = new LinkedHashMap<>();
    Map<Integer, String> reasons = new LinkedHashMap<>();
    for (MatchPlayers.Human human : humans) {
      outcomes.put(human.seat(), "UNFINISHED");
      reasons.put(human.seat(), reason);
    }
    settlement.end(row, "ALL_OFFLINE".equals(reason) ? "FINISHED" : "ABANDONED", reason, outcomes,
        reasons, Set.of());
    return true;
  }

  /** 列表/读取路径的惰性入口：自己开短事务并重新加锁，避免把调用方的事务拖长。 */
  public void settle(String matchId) {
    tx.executeWithoutResult(status -> {
      Match row = mapper.lockMatchById(matchId);
      if (row != null) {
        settleIfExpired(row);
      }
    });
  }

  /**
   * 低频巡检：每轮最多 {@value #SWEEP_LIMIT} 条，逐条行锁 + CAS；多副本并发时由行锁与状态守卫裁决。
   * 只做兜底，正常路径由请求触发的惰性收尾完成。
   */
  @Scheduled(fixedDelayString = "${game.match.sweep-delay-ms:300000}")
  public void sweep() {
    try {
      LocalDateTime now = LocalDateTime.now(clock);
      int days = rules.soloIdleDays();
      LocalDateTime soloCutoff = days > 0 ? now.minusDays(days) : null;
      long multiMinutes = Math.min(rules.allOfflineMinutes(), rules.idleHours() * 60L);
      LocalDateTime multiCutoff = now.minusMinutes(multiMinutes);
      for (Match candidate : mapper.expiredMatches(soloCutoff, multiCutoff, SWEEP_LIMIT)) {
        try {
          settle(candidate.id);
        } catch (RuntimeException failed) {
          LOG.warn("对局过期收尾失败，等待下一轮巡检，对局={}", candidate.id);
        }
      }
    } catch (RuntimeException unavailable) {
      LOG.warn("对局过期巡检暂不可用，将在下一轮重试");
    }
  }

  private boolean allOffline(Match row, ObjectNode payload) {
    List<MatchPlayers.Human> humans = MatchPlayers.humans(payload);
    if (humans.size() < 2) {
      // 1 真人 + AI 补位是单人练习：没有“全员离线”概念，过期只看 soloIdleDays。
      return false;
    }
    Map<Long, Presence> presence = sessions.presence(row.id);
    if (presence.isEmpty()) {
      // 缓存丢失按“全部在线”处理，绝不因此作废对局。
      return false;
    }
    long now = clock.millis();
    long limit = rules.allOfflineMinutes() * 60_000L;
    for (MatchPlayers.Human human : humans) {
      Presence seen = presence.get(human.userId());
      if (seen == null || now - seen.seenAt() <= limit) {
        return false;
      }
      if (bans.banned(human.userId())) {
        // SEC-02：封禁期间心跳被限流器拦截，视为“在场未知”，不因封禁作废整局。
        return false;
      }
    }
    return true;
  }
}
