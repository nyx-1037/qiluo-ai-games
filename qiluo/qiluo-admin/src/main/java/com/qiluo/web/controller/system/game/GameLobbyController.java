package com.qiluo.web.controller.system.game;

import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.game.LobbyContracts.AiFill;
import com.qiluo.common.game.LobbyContracts.CreateRoom;
import com.qiluo.common.game.LobbyContracts.JoinRoom;
import com.qiluo.common.game.LobbyContracts.QueueRequest;
import com.qiluo.common.game.LobbyContracts.Ready;
import com.qiluo.common.game.api.LobbyService;
import com.qiluo.common.utils.SecurityUtils;
import jakarta.servlet.http.HttpServletResponse;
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
 * 联机大厅、房间与匹配入口。身份只取认证上下文，游戏入口不写操作日志；
 * 业务错误由同包 {@code GameExceptionAdvice} 映射为真实 HTTP 400/403/404/409。
 */
@RestController
@RequestMapping("/game")
@Validated
public class GameLobbyController {
  private final LobbyService lobby;

  public GameLobbyController(LobbyService lobby) {
    this.lobby = lobby;
  }

  @GetMapping("/lobby/rooms")
  @PreAuthorize("@ss.hasPermi('game:plaza:list')")
  public AjaxResult rooms(@RequestParam(required = false) String gameType,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize) {
    return AjaxResult.success(lobby.rooms(SecurityUtils.getUserId(), gameType, page, pageSize));
  }

  /** 读端点放宽到三个游戏权限任一：大厅菜单只授 {@code game:plaza:list} 的角色也能读到自己的联机状态。 */
  @GetMapping("/lobby/me")
  @PreAuthorize("@ss.hasAnyPermi('game:plaza:list,game:match:query,game:match:play')")
  public AjaxResult me() {
    return AjaxResult.success(lobby.me(SecurityUtils.getUserId()));
  }

  @PostMapping("/lobby/rooms")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult createRoom(@Valid @RequestBody CreateRoom input) {
    return AjaxResult.success(lobby.createRoom(SecurityUtils.getUserId(), input));
  }

  @PostMapping("/lobby/rooms/join")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult joinRoom(@Valid @RequestBody JoinRoom input) {
    return AjaxResult.success(lobby.joinRoom(SecurityUtils.getUserId(), input));
  }

  /** 房间读端点接受查询或游玩权限：房间菜单授 {@code game:match:play}，不应因缺 query 而 403。 */
  @GetMapping("/rooms/{id}")
  @PreAuthorize("@ss.hasAnyPermi('game:match:query,game:match:play')")
  public AjaxResult room(@PathVariable String id,
      @RequestParam(defaultValue = "0") boolean hidden, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    return AjaxResult.success(lobby.room(SecurityUtils.getUserId(), id, hidden));
  }

  @PostMapping("/rooms/{id}/ready")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult ready(@PathVariable String id, @Valid @RequestBody Ready input) {
    return AjaxResult.success(lobby.ready(SecurityUtils.getUserId(), id, input));
  }

  @PostMapping("/rooms/{id}/ai-fill")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult aiFill(@PathVariable String id, @Valid @RequestBody AiFill input) {
    return AjaxResult.success(lobby.aiFill(SecurityUtils.getUserId(), id, input));
  }

  @PostMapping("/rooms/{id}/leave")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult leave(@PathVariable String id) {
    return AjaxResult.success(lobby.leaveRoom(SecurityUtils.getUserId(), id));
  }

  @PostMapping("/rooms/{id}/start")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult start(@PathVariable String id) {
    return AjaxResult.success(lobby.start(SecurityUtils.getUserId(), id));
  }

  @PostMapping("/rooms/{id}/cancel-start")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult cancelStart(@PathVariable String id) {
    return AjaxResult.success(lobby.cancelStart(SecurityUtils.getUserId(), id));
  }

  @PostMapping("/matchmaking")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult enqueue(@Valid @RequestBody QueueRequest input) {
    return AjaxResult.success(lobby.enqueue(SecurityUtils.getUserId(), input));
  }

  /** 匹配状态读端点与 {@code /lobby/me} 同口径；写端点仍只认 {@code game:match:play}。 */
  @GetMapping("/matchmaking")
  @PreAuthorize("@ss.hasAnyPermi('game:plaza:list,game:match:query,game:match:play')")
  public AjaxResult queue(@RequestParam(defaultValue = "0") boolean hidden) {
    return AjaxResult.success(lobby.queue(SecurityUtils.getUserId(), hidden));
  }

  @DeleteMapping("/matchmaking")
  @PreAuthorize("@ss.hasPermi('game:match:play')")
  public AjaxResult cancelQueue() {
    return AjaxResult.success(lobby.cancelQueue(SecurityUtils.getUserId()));
  }
}
