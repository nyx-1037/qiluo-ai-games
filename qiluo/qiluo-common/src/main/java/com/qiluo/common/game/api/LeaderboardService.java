package com.qiluo.common.game.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.LobbyContracts.Arena;
import com.qiluo.common.game.LobbyContracts.Board;
import com.qiluo.common.game.LobbyContracts.MatchStatus;
import com.qiluo.common.game.LobbyContracts.Outcome;
import java.util.List;

/**
 * 排行榜、对局历史、个人统计与在线会话的只读契约。
 *
 * <p>全部方法只读，不产生模型费用、不推进回合、不改变对局状态；唯一允许的写副作用是
 * “遇到已过期的进行中棋类对局时在行锁内收尾”（惰性过期），以及把请求者记为在场。
 *
 * <p>隐私白名单：昵称（{@code sys_user.nick_name}）与头像；禁止返回登录账号、邮箱、手机号、
 * 用户主键。归属过滤在 SQL 内完成：对局按 {@code game_match.user_id = 我}
 * 或 {@code game_match_player.user_id = 我}。
 */
public interface LeaderboardService {

  /**
   * 分页榜单，同一次响应带回“我的名次”卡（首屏即可渲染，不依赖第二次请求）。
   *
   * <p>排序由服务端保证，前端不得二次排序：天梯 积分降序 → 胜场降序 → 场次升序 → user_id 升序；
   * 人机 胜场降序 → 胜率降序 → 场次升序 → user_id 升序。公开榜只列满
   * {@code sys.game.rating.minRatedGames} 场计分局的账号。
   *
   * @param gameType 引擎游戏类型；文字冒险或未知类型一律 400
   * @param board    RATED 天梯榜 / AI 人机榜（娱乐榜）
   * @return {@code {gameType, board, total, page, pageSize, minRatedGames, rows:[RankRow], me:RankMe}}
   */
  ObjectNode leaderboard(long userId, String gameType, Board board, int page, int pageSize);

  /**
   * 对局历史，棋类与文字冒险混排。服务端分页并给出总数；行是摘要，不含完整 {@code state}
   * 与动作列表（回放仍走既有 {@code GET /game/matches/{id}/replay}）。
   *
   * <p>筛选语义：{@code outcome} 按“我的主结果”，{@code status} 按数据库状态（“进行中”用它），
   * {@code arena} 按人机/联机，{@code keyword} 匹配我的昵称对手昵称、对局号与冒险标题。
   *
   * @param gameType 为空表示全部（含 ADVENTURE）
   * @param status   可空
   * @param outcome  可空
   * @param arena    可空
   * @param keyword  可空，≤ {@code LobbyContracts.MAX_KEYWORD_LENGTH}
   * @return {@code {total, page, pageSize, rows:[HistoryRow]}}
   */
  ObjectNode history(long userId, String gameType, MatchStatus status, Outcome outcome, Arena arena,
      String keyword, int page, int pageSize);

  /**
   * 我的统计，不随对局 90 天清理变化：人机桶来自 {@code game_player_stats.ai_*}，
   * 联机桶聚合 {@code game_rating_log}（账本永不清理，含计分与不计分联机局）。
   * 人机与联机分开计数、不混算；按目录顺序返回 8 个引擎游戏（不含 ADVENTURE；缺失计 0）。
   *
   * @return {@code {total: Bucket, solo: Bucket, multi: Bucket, games:[{gameType, gameName, solo, multi}]}}
   *     其中 {@code Bucket = {played, wins, losses, draws, unfinished, winRate}}
   */
  ObjectNode historyStats(long userId);

  /**
   * 我全部进行中的对局（含文字冒险），供广场、大厅与记录页的“继续对局”。轻量摘要：
   * 不返回 payload，也不做引擎投影；轮次与代管状态用 {@code JSON_EXTRACT} 在 SQL 侧取值。
   *
   * @return {@code [SessionSummary]}，联机局优先、轮到我优先、其余按 {@code update_time} 降序
   */
  List<ObjectNode> sessions(long userId);
}
