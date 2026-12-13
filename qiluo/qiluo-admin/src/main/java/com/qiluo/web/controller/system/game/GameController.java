package com.qiluo.web.controller.system.game;

import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.game.GameContracts.*;
import com.qiluo.common.game.api.GameModelService;
import com.qiluo.common.game.api.GameService;
import com.qiluo.common.utils.SecurityUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** 已登录玩家入口，仅参数校验、认证身份转换与返回封装。 */
@RestController
@RequestMapping("/game")
@Validated
public class GameController {
  private final GameService games;
  private final GameModelService models;

  public GameController(GameService games, GameModelService models) {
    this.games = games;
    this.models = models;
  }

  @GetMapping("/catalog")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult catalog() { return AjaxResult.success(games.catalog()); }

  @GetMapping("/catalog/{type}")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult catalog(@PathVariable GameType type) {
    return AjaxResult.success(games.catalog(type.name()));
  }

  @GetMapping("/models")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult models() { return AjaxResult.success(models.models(false)); }

  @GetMapping("/agents")
  @PreAuthorize("@ss.hasPermi('game:agent:list')")
  public AjaxResult agents() { return AjaxResult.success(games.agents(SecurityUtils.getUserId())); }

  @PostMapping("/agents")
  @PreAuthorize("@ss.hasPermi('game:agent:add')")
  public AjaxResult createAgent(@Valid @RequestBody Agent input) {
    return AjaxResult.success(games.saveAgent(SecurityUtils.getUserId(), input, false));
  }

  @PutMapping("/agents")
  @PreAuthorize("@ss.hasPermi('game:agent:edit')")
  public AjaxResult updateAgent(@Valid @RequestBody Agent input) {
    return AjaxResult.success(games.saveAgent(SecurityUtils.getUserId(), input, true));
  }

  @DeleteMapping("/agents/{id}")
  @PreAuthorize("@ss.hasPermi('game:agent:remove')")
  public AjaxResult deleteAgent(@PathVariable @Positive long id) {
    games.deleteAgent(SecurityUtils.getUserId(), id);
    return AjaxResult.success();
  }

  @GetMapping("/matches")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult matches() { return AjaxResult.success(games.matches(SecurityUtils.getUserId())); }

  @PostMapping("/matches")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult create(@Valid @RequestBody CreateMatch input) {
    return AjaxResult.success(games.create(SecurityUtils.getUserId(), input));
  }

  @GetMapping("/matches/{id}")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult match(@PathVariable String id) {
    return AjaxResult.success(games.match(SecurityUtils.getUserId(), id));
  }

  @GetMapping("/matches/{id}/updates")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult updates(@PathVariable String id,
      @RequestParam(defaultValue = "0") @PositiveOrZero long afterSeq) {
    return AjaxResult.success(games.match(SecurityUtils.getUserId(), id));
  }

  @PostMapping("/matches/{id}/actions")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult action(@PathVariable String id, @Valid @RequestBody Command input) {
    return AjaxResult.success(games.act(SecurityUtils.getUserId(), id, input));
  }

  @PostMapping("/matches/{id}/ai-turns")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult ai(@PathVariable String id, @Valid @RequestBody Turn input) {
    return AjaxResult.success(games.requestAi(SecurityUtils.getUserId(), id, input.expectedVersion()));
  }

  @PostMapping("/matches/{id}/autopilot")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult autopilot(@PathVariable String id, @Valid @RequestBody Autopilot input) {
    return AjaxResult.success(games.autopilot(SecurityUtils.getUserId(), id, input));
  }

  @PostMapping("/matches/{id}/settings")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult settings(@PathVariable String id, @Valid @RequestBody Settings input) {
    return AjaxResult.success(games.settings(SecurityUtils.getUserId(), id, input));
  }

  @PostMapping("/matches/{id}/abandon")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult abandon(@PathVariable String id) {
    return AjaxResult.success(games.abandon(SecurityUtils.getUserId(), id));
  }

  @GetMapping("/matches/{id}/replay")
  @PreAuthorize("@ss.hasPermi('game:match:query')")
  public AjaxResult replay(@PathVariable String id) {
    return AjaxResult.success(games.replay(SecurityUtils.getUserId(), id));
  }
}
