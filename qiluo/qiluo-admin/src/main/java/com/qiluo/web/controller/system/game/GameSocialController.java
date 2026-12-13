package com.qiluo.web.controller.system.game;

import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.game.LobbyContracts.Arena;
import com.qiluo.common.game.LobbyContracts.Board;
import com.qiluo.common.game.LobbyContracts.MatchStatus;
import com.qiluo.common.game.LobbyContracts.Outcome;
import com.qiluo.common.game.api.LeaderboardService;
import com.qiluo.common.utils.SecurityUtils;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 排行榜、对局历史、个人统计与在线会话的只读入口；不加操作日志、不产生模型费用。 */
@RestController
@RequestMapping("/game")
@Validated
public class GameSocialController {
  private final LeaderboardService leaderboards;

  public GameSocialController(LeaderboardService leaderboards) {
    this.leaderboards = leaderboards;
  }

  @GetMapping("/leaderboard")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult leaderboard(@RequestParam(required = false) String gameType,
      @RequestParam(defaultValue = "RATED") Board board,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize) {
    return AjaxResult.success(leaderboards.leaderboard(SecurityUtils.getUserId(), gameType,
        board, page, pageSize));
  }

  @GetMapping("/history")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult history(@RequestParam(required = false) String gameType,
      @RequestParam(required = false) MatchStatus status,
      @RequestParam(required = false) Outcome outcome,
      @RequestParam(required = false) Arena arena,
      @RequestParam(required = false) String keyword,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize) {
    return AjaxResult.success(leaderboards.history(SecurityUtils.getUserId(), gameType, status,
        outcome, arena, keyword, page, pageSize));
  }

  @GetMapping("/history/stats")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult historyStats() {
    return AjaxResult.success(leaderboards.historyStats(SecurityUtils.getUserId()));
  }

  @GetMapping("/sessions")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult sessions(HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    return AjaxResult.success(leaderboards.sessions(SecurityUtils.getUserId()));
  }
}
