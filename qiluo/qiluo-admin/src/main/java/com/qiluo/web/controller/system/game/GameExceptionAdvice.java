package com.qiluo.web.controller.system.game;

import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.game.GameException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 游戏异常优先脱敏，避免既有全局处理器记录模型输入或原始响应。 */
@RestControllerAdvice(basePackageClasses = GameController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GameExceptionAdvice {
  @ExceptionHandler(GameException.class)
  public ResponseEntity<AjaxResult> business(GameException error) {
    int code = error.getCode();
    int status = code >= 400 && code <= 599 ? code : 200;
    return ResponseEntity.status(status).body(AjaxResult.error(code, error.getMessage()));
  }

  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<AjaxResult> denied() {
    return ResponseEntity.status(403).body(AjaxResult.error(403, "没有执行此操作的权限"));
  }

  @ExceptionHandler({HttpMessageNotReadableException.class, BindException.class,
      ConstraintViolationException.class, IllegalArgumentException.class,
      MethodArgumentTypeMismatchException.class})
  public ResponseEntity<AjaxResult> validation() {
    return ResponseEntity.badRequest().body(AjaxResult.error(400, "请求参数或动作格式不符合契约"));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<AjaxResult> unexpected() {
    return ResponseEntity.internalServerError().body(AjaxResult.error(500, "游戏服务暂不可用，请同步重试"));
  }
}
