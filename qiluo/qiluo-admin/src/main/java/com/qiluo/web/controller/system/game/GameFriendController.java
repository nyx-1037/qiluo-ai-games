package com.qiluo.web.controller.system.game;

import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.game.LobbyContracts.FriendTarget;
import com.qiluo.common.game.api.FriendService;
import com.qiluo.common.utils.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 好友、好友申请与房间邀请入口。读端点只认 {@code game:plaza:list}，写端点只认
 * {@code game:match:play}；身份只取认证上下文，不写操作日志、不调用模型、不占额度。
 * 业务错误由同包 {@code GameExceptionAdvice} 映射为真实 HTTP 400/403/404/409，响应自动带
 * {@code /game/**} 的 no-store 头。
 */
@RestController
@RequestMapping("/game")
@Validated
public class GameFriendController {
  private final FriendService friends;

  public GameFriendController(FriendService friends) {
    this.friends = friends;
  }

  @GetMapping("/friends")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult overview() {
    return AjaxResult.success(friends.overview(SecurityUtils.getUserId()));
  }

  @GetMapping("/friends/summary")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult summary() {
    return AjaxResult.success(friends.summary(SecurityUtils.getUserId()));
  }

  @GetMapping("/friends/search")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult search(@RequestParam(required = false) String keyword) {
    return AjaxResult.success(friends.search(SecurityUtils.getUserId(), keyword));
  }

  @PostMapping("/friends/requests")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult request(@Valid @RequestBody FriendTarget input) {
    return AjaxResult.success(friends.request(SecurityUtils.getUserId(), input));
  }

  @PostMapping("/friends/requests/{requesterId}/accept")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult accept(@PathVariable long requesterId) {
    return AjaxResult.success(friends.accept(SecurityUtils.getUserId(), requesterId));
  }

  @PostMapping("/friends/requests/{requesterId}/reject")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult reject(@PathVariable long requesterId) {
    return AjaxResult.success(friends.reject(SecurityUtils.getUserId(), requesterId));
  }

  @DeleteMapping("/friends/requests/{targetId}")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult cancel(@PathVariable long targetId) {
    return AjaxResult.success(friends.cancel(SecurityUtils.getUserId(), targetId));
  }

  @DeleteMapping("/friends/{friendId}")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult delete(@PathVariable long friendId) {
    return AjaxResult.success(friends.delete(SecurityUtils.getUserId(), friendId));
  }

  @PostMapping("/rooms/{roomId}/invites")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult invite(@PathVariable String roomId, @Valid @RequestBody FriendTarget input) {
    return AjaxResult.success(friends.invite(SecurityUtils.getUserId(), roomId, input));
  }

  @DeleteMapping("/rooms/{roomId}/invites/{userId}")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult cancelInvite(@PathVariable String roomId, @PathVariable long userId) {
    return AjaxResult.success(friends.cancelInvite(SecurityUtils.getUserId(), roomId, userId));
  }

  @PostMapping("/friends/invites/{roomId}/accept")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult acceptInvite(@PathVariable String roomId) {
    return AjaxResult.success(friends.acceptInvite(SecurityUtils.getUserId(), roomId));
  }

  @PostMapping("/friends/invites/{roomId}/reject")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult rejectInvite(@PathVariable String roomId) {
    return AjaxResult.success(friends.rejectInvite(SecurityUtils.getUserId(), roomId));
  }
}
