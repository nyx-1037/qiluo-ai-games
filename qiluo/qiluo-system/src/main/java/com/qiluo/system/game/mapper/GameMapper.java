package com.qiluo.system.game.mapper;

import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRows.Usage;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 所有 SQL 使用固定表名及绑定参数，集合一次批量读取。 */
@Mapper
public interface GameMapper {
  List<Payload> models();
  Payload model(long id);
  Long lockModelDefaults();
  int clearOtherDefaults(@Param("id") long id, @Param("kind") String kind);
  int insertModel(Payload row);
  int updateModel(Payload row);
  int deleteModel(long id);
  List<Payload> agents(long owner);
  int insertAgent(Payload row);
  int updateAgent(Payload row);
  int deleteAgent(@Param("owner") long owner, @Param("id") long id);
  Match match(@Param("owner") long owner, @Param("id") String id);
  Match lockMatch(@Param("owner") long owner, @Param("id") String id);
  Match created(@Param("owner") long owner, @Param("command") String command);
  List<Match> matches(long owner);
  int insertMatch(Match row);
  int casMatch(Match row);
  List<Payload> moves(String matchId);
  Payload command(@Param("matchId") String matchId, @Param("command") String command);
  int insertMove(Payload row);
  Job job(String id);
  Job lockJob(String id);
  Job turnJob(@Param("matchId") String matchId, @Param("version") long version,
      @Param("seat") int seat);
  Job latestJob(String matchId);
  /** 查询在当前归属内的用途幂等键，调用者不能跳过 match owner 校验。 */
  Job requestJob(@Param("owner") long owner, @Param("matchId") String matchId,
      @Param("kind") String kind, @Param("requestKey") String requestKey);
  /** 正文以 owner JOIN 隔离，实际 SQL 上限由应用校验后传入。 */
  List<Payload> adventureContent(@Param("owner") long owner, @Param("matchId") String matchId,
      @Param("afterSeq") long afterSeq, @Param("limit") int limit);
  int insertAdventureContent(Payload row);
  int cleanupAdventureContent(Date cutoff);
  Job expiredJob();
  int activeJobs(long owner);
  int activeTests(@Param("owner") long owner, @Param("since") LocalDateTime since);
  int insertJob(Job row);
  int updateJob(Job row);
  int claimJob(String id);
  Long lockOwner(long owner);
  int ensureUsage(@Param("owner") long owner, @Param("date") LocalDate date);
  Usage lockUsage(@Param("owner") long owner, @Param("date") LocalDate date);
  Usage usage(@Param("owner") long owner, @Param("date") LocalDate date);
  int adjustUsage(@Param("owner") long owner, @Param("date") LocalDate date,
      @Param("calls") long calls, @Param("tokens") long tokens);
  int recentCalls(@Param("owner") long owner, @Param("since") LocalDateTime since);
  int insertCall(Payload row);
  int updateCall(Payload row);
  List<Payload> calls();
  String quota();
  int updateQuota(String payload);
  int cleanupMoves(Date cutoff);
  int cleanupJobs(Date cutoff);
  int cleanupMatches(Date cutoff);
  int cleanupCalls(Date cutoff);
}
