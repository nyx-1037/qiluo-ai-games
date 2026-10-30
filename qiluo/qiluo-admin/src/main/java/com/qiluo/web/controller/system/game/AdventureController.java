package com.qiluo.web.controller.system.game;

import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.game.AdventureContracts.Abandon;
import com.qiluo.common.game.AdventureContracts.Action;
import com.qiluo.common.game.AdventureContracts.Create;
import com.qiluo.common.game.api.AdventureService;
import com.qiluo.common.game.api.GameService;
import com.qiluo.common.utils.SecurityUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 冒险专属 HTTP 适配器，复用权限与脱敏 Advice；不记录含玩家自由文字的操作日志。 */
@RestController
@Validated
public class AdventureController {
  private final AdventureService adventures;
  private final GameService games;

  public AdventureController(AdventureService adventures, GameService games) {
    this.adventures = adventures;
    this.games = games;
  }

  /** 字面路径优先于旧 GameType 参数路由，无需放宽棋类 GameContracts。 */
  @GetMapping("/game/catalog/ADVENTURE")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult catalog() {
    return AjaxResult.success(games.catalog("ADVENTURE"));
  }

  @GetMapping("/game/adventures/scripts")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult scripts() {
    return AjaxResult.success(adventures.scripts());
  }

  @PostMapping("/game/adventures")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult create(@Valid @RequestBody Create input) {
    return AjaxResult.success(adventures.create(SecurityUtils.getUserId(), input));
  }

  @GetMapping("/game/adventures/{id}")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult match(@PathVariable String id) {
    return AjaxResult.success(adventures.match(SecurityUtils.getUserId(), id));
  }

  @GetMapping("/game/adventures/{id}/updates")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult updates(@PathVariable String id) {
    return AjaxResult.success(adventures.match(SecurityUtils.getUserId(), id));
  }

  @PostMapping("/game/adventures/{id}/actions")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult act(@PathVariable String id, @Valid @RequestBody Action input) {
    return AjaxResult.success(adventures.act(SecurityUtils.getUserId(), id, input));
  }

  @PostMapping("/game/adventures/{id}/abandon")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult abandon(@PathVariable String id, @Valid @RequestBody Abandon input) {
    return AjaxResult.success(adventures.abandon(SecurityUtils.getUserId(), id, input));
  }

  @GetMapping("/game/adventures/{id}/content")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult content(@PathVariable String id,
      @RequestParam(defaultValue = "-1") @Min(-1) long afterSeq,
      @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit) {
    return AjaxResult.success(adventures.content(SecurityUtils.getUserId(), id, afterSeq, limit));
  }
}
