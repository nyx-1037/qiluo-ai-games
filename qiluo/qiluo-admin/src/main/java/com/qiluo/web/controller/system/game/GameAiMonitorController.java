package com.qiluo.web.controller.system.game;

import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.game.GameContracts.Quota;
import com.qiluo.common.game.api.GameModelService;
import com.qiluo.common.utils.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 管理员计量监控，仅返回脱敏账单。 */
@RestController
@RequestMapping("/monitor/gameAi")
public class GameAiMonitorController {
  private final GameModelService service;

  public GameAiMonitorController(GameModelService service) { this.service = service; }

  @GetMapping("/calls")
  @PreAuthorize("@ss.hasPermi('monitor:gameAi:list')")
  public AjaxResult calls() { return AjaxResult.success(service.calls()); }

  @GetMapping("/quota")
  @PreAuthorize("@ss.hasPermi('monitor:gameAi:list')")
  public AjaxResult quota() { return AjaxResult.success(service.quota(SecurityUtils.getUserId())); }

  @PutMapping("/quota")
  @PreAuthorize("@ss.hasPermi('monitor:gameAi:edit')")
  public AjaxResult quota(@Valid @RequestBody Quota input) {
    return AjaxResult.success(service.saveQuota(SecurityUtils.getUserId(), input));
  }
}
