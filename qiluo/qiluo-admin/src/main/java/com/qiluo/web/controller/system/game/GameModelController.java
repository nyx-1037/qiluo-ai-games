package com.qiluo.web.controller.system.game;

import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.game.GameContracts.Empty;
import com.qiluo.common.game.GameContracts.ModelInput;
import com.qiluo.common.game.api.GameModelService;
import com.qiluo.common.utils.SecurityUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.concurrent.CompletableFuture;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 管理员模型入口，不添加记录敏感请求体的操作日志注解。 */
@RestController
@RequestMapping("/system/gameModel")
@Validated
public class GameModelController {
  private final GameModelService service;

  public GameModelController(GameModelService service) {
    this.service = service;
  }

  @GetMapping
  @PreAuthorize("@ss.hasPermi('system:gameModel:list')")
  public AjaxResult list() {
    return AjaxResult.success(service.models(true));
  }

  @PostMapping
  @PreAuthorize("@ss.hasPermi('system:gameModel:add')")
  public AjaxResult create(@Valid @RequestBody ModelInput input) {
    return AjaxResult.success(service.save(input, false));
  }

  @PutMapping
  @PreAuthorize("@ss.hasPermi('system:gameModel:edit')")
  public AjaxResult update(@Valid @RequestBody ModelInput input) {
    return AjaxResult.success(service.save(input, true));
  }

  @DeleteMapping("/{id}")
  @PreAuthorize("@ss.hasPermi('system:gameModel:remove')")
  public AjaxResult delete(@PathVariable @Positive long id) {
    service.delete(id);
    return AjaxResult.success();
  }

  @PostMapping("/{id}/test")
  @PreAuthorize("@ss.hasPermi('system:gameModel:test')")
  public CompletableFuture<AjaxResult> test(@PathVariable @Positive long id,
      @RequestBody(required = false) Empty input) {
    return service.test(SecurityUtils.getUserId(), id).thenApply(AjaxResult::success);
  }
}
