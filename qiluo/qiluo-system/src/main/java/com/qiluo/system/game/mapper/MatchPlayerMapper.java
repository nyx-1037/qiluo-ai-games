package com.qiluo.system.game.mapper;

import com.qiluo.system.game.domain.GameRows.Player;
import com.qiluo.system.game.domain.GameRows.RatingLog;
import com.qiluo.system.game.domain.GameRows.Stats;
import java.util.Date;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 多人参与者、统计、积分流水与对手日计数。
 *
 * <p>结算锁序固定为「对局行 → 统计行（按 user_id 升序）→ 房间行」：本 Mapper 的 `lockStats`
 * 只按单个 (game_type,user_id) 加锁，由结算服务保证升序调用。所有语句显式 resultMap、
 * 绑定参数，时间一律 `UTC_TIMESTAMP()`。
 *
 * <p>房间行不属于本侧领域，但 02 §U-rev 2 明确：`onMatchFinished` 必须由对局核心在终态事务内
 * 删除房间，因此这里只放两条按 `match_id` 的删除语句，不引用大厅侧的任何类。
 */
@Mapper
public interface MatchPlayerMapper {
  Player player(@Param("matchId") String matchId, @Param("userId") long userId);
  List<Player> playersOf(String matchId);
  int insertPlayer(Player row);
  int updatePlayerOutcome(Player row);
  int markLeftEarly(@Param("matchId") String matchId, @Param("userId") long userId);
  int liveCount(long userId);
  Stats stats(@Param("gameType") String gameType, @Param("userId") long userId);
  int ensureStats(@Param("gameType") String gameType, @Param("userId") long userId);
  Stats lockStats(@Param("gameType") String gameType, @Param("userId") long userId);
  int upsertStats(Stats row);
  RatingLog log(@Param("matchId") String matchId, @Param("userId") long userId);
  int insertRatingLog(RatingLog row);
  int pairCount(@Param("gameType") String gameType, @Param("userLow") long userLow,
      @Param("userHigh") long userHigh);
  int bumpPair(@Param("gameType") String gameType, @Param("userLow") long userLow,
      @Param("userHigh") long userHigh);
  int deleteRoomByMatch(String matchId);
  int deleteRoomMembersByMatch(String matchId);
  int cleanupMatchPlayers(Date cutoff);
}
