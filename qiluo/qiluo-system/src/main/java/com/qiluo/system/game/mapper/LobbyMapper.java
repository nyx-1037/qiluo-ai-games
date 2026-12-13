package com.qiluo.system.game.mapper;

import com.qiluo.system.game.domain.LobbyRows.Bucket;
import com.qiluo.system.game.domain.LobbyRows.Display;
import com.qiluo.system.game.domain.LobbyRows.History;
import com.qiluo.system.game.domain.LobbyRows.Member;
import com.qiluo.system.game.domain.LobbyRows.Opponent;
import com.qiluo.system.game.domain.LobbyRows.Queue;
import com.qiluo.system.game.domain.LobbyRows.Rank;
import com.qiluo.system.game.domain.LobbyRows.Room;
import com.qiluo.system.game.domain.LobbyRows.Session;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 大厅、匹配、排行、历史与会话的持久化入口。
 *
 * <p>全部语句使用固定表名与 {@code #{}} 绑定参数，下划线列由 XML 的显式 resultMap 映射
 * （生产环境未开启驼峰转换）。在场判定只使用数据库时间戳列，Redis 只承载离场原因回显。
 */
@Mapper
public interface LobbyMapper {
  List<Room> rooms(@Param("gameType") String gameType, @Param("freshSince") LocalDateTime freshSince,
      @Param("offset") long offset, @Param("limit") int limit);

  int roomsTotal(@Param("gameType") String gameType,
      @Param("freshSince") LocalDateTime freshSince);

  Room room(String id);

  Room lockRoom(String id);

  Room roomByCode(String code);

  /** 固定用户行是“一人一个联机上下文”的串行点；缺失或停用返回 null。 */
  Long lockUser(long user);

  int insertRoom(Room row);

  int touchRoom(@Param("id") String id, @Param("now") LocalDateTime now);

  int updateAiFill(@Param("id") String id, @Param("aiFill") boolean aiFill,
      @Param("now") LocalDateTime now);

  int cancelCountdown(@Param("id") String id, @Param("now") LocalDateTime now);

  int startRoom(@Param("id") String id, @Param("matchId") String matchId,
      @Param("now") LocalDateTime now);

  int updateHost(@Param("id") String id, @Param("hostUserId") long hostUserId,
      @Param("now") LocalDateTime now);

  int deleteRoom(String id);

  /** 巡检候选：等待中且存在离线成员、或完全没有成员。 */
  List<String> staleRooms(@Param("freshSince") LocalDateTime freshSince,
      @Param("limit") int limit);

  List<Member> members(String roomId);

  Member member(long userId);

  Member memberOfRoom(@Param("roomId") String roomId, @Param("userId") long userId);

  int insertMember(Member row);

  /** 轮询即心跳；时间取数据库 {@code UTC_TIMESTAMP()}，不接收调用方时间。 */
  int touchMember(@Param("roomId") String roomId, @Param("userId") long userId,
      @Param("hidden") boolean hidden);

  int updateMemberReady(@Param("roomId") String roomId, @Param("userId") long userId,
      @Param("ready") boolean ready);

  int resetReady(@Param("roomId") String roomId, @Param("hostUserId") long hostUserId);

  int deleteMember(@Param("roomId") String roomId, @Param("userId") long userId);

  int deleteMembersByRoom(String roomId);

  /** 开局时只保留入选成员；空列表表示清空整房成员。 */
  int deleteMembersNotIn(@Param("roomId") String roomId,
      @Param("userIds") List<Long> userIds);

  Queue queue(long userId);

  List<Queue> queuePool(@Param("gameType") String gameType, @Param("variant") String variant,
      @Param("players") int players, @Param("freshSince") LocalDateTime freshSince);

  /**
   * 同池全部行数，含后台、本人与已离线的遗留行；用于 {@code QueueView.poolSize}。
   * 这是“同池排队人数”而非“可参与配对人数”：后台者与过旧的遗留行不会进入本轮配对。
   */
  int queuePoolSize(@Param("gameType") String gameType, @Param("variant") String variant,
      @Param("players") int players);

  Integer ratingOf(@Param("gameType") String gameType, @Param("userId") long userId);

  int insertQueue(Queue row);

  int touchQueue(@Param("userId") long userId, @Param("hidden") boolean hidden);

  int dequeue(long userId);

  /** 抢占凭证：受影响行数等于集合大小才算配对成功。 */
  int claim(@Param("userIds") List<Long> userIds,
      @Param("freshSince") LocalDateTime freshSince);

  int deleteStaleQueues(@Param("freshSince") LocalDateTime freshSince,
      @Param("limit") int limit);

  List<Rank> leaderboard(@Param("gameType") String gameType, @Param("board") String board,
      @Param("minRatedGames") int minRatedGames, @Param("offset") long offset,
      @Param("limit") int limit);

  int leaderboardTotal(@Param("gameType") String gameType, @Param("board") String board,
      @Param("minRatedGames") int minRatedGames);

  Rank userStats(@Param("gameType") String gameType, @Param("userId") long userId);

  /** 比我名次更靠前的人数 + 1；资格线与公开榜同源。 */
  int ratedRank(@Param("gameType") String gameType, @Param("userId") long userId,
      @Param("rating") int rating, @Param("wins") int wins, @Param("played") int played,
      @Param("minRatedGames") int minRatedGames);

  int aiRank(@Param("gameType") String gameType, @Param("userId") long userId,
      @Param("aiWins") int aiWins, @Param("aiPlayed") int aiPlayed);

  Display displayUser(long userId);

  List<Opponent> historyOpponents(@Param("userId") long userId,
      @Param("ids") List<String> ids);

  List<History> history(@Param("me") long me, @Param("gameType") String gameType,
      @Param("status") String status, @Param("outcome") String outcome,
      @Param("arena") String arena, @Param("keyword") String keyword,
      @Param("offset") long offset, @Param("limit") int limit);

  int historyTotal(@Param("me") long me, @Param("gameType") String gameType,
      @Param("status") String status, @Param("outcome") String outcome,
      @Param("arena") String arena, @Param("keyword") String keyword);

  List<Bucket> soloStats(long userId);

  /** 联机桶来自永不清理的账本；单人/人机行恒带 SINGLE_HUMAN，被排除。 */
  List<Bucket> multiStats(long userId);

  /**
   * 我进行中的对局；SQL 按 arena 惰性过滤可续期：SOLO 用 {@code soloFreshSince}，
   * MULTI 用 {@code multiFreshSince}（1 名真人的单人练习房回落单人阈值）。
   */
  List<Session> sessions(@Param("userId") long userId,
      @Param("soloFreshSince") LocalDateTime soloFreshSince,
      @Param("multiFreshSince") LocalDateTime multiFreshSince);
}
