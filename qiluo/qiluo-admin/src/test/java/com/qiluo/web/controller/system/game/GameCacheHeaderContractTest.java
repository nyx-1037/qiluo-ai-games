package com.qiluo.web.controller.system.game;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qiluo.common.core.domain.entity.SysUser;
import com.qiluo.common.core.domain.model.LoginUser;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.FriendTarget;
import com.qiluo.common.game.api.FriendService;
import com.qiluo.common.game.api.GameService;
import com.qiluo.common.game.api.LeaderboardService;
import com.qiluo.common.game.api.LobbyService;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 对局/房间/会话/好友响应不得被任何共享缓存复用（US-14 AC6 / AC-S38）：
 * 入口必须显式 `Cache-Control: no-store, no-cache, must-revalidate, max-age=0`，不能依赖默认值。
 */
@SpringJUnitWebConfig(GameHttpContractTest.WebTestConfiguration.class)
class GameCacheHeaderContractTest {
  private static final String NO_STORE = "no-store, no-cache, must-revalidate, max-age=0";

  @Autowired private WebApplicationContext context;
  @Autowired private GameService games;
  @Autowired private LobbyService lobbies;
  @Autowired private LeaderboardService leaderboards;
  @Autowired private FriendService friends;
  private MockMvc mvc;

  @BeforeEach
  void setup() {
    reset(games, lobbies, leaderboards, friends);
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private RequestPostProcessor login(String... permissions) {
    SysUser user = new SysUser();
    user.setUserId(7L);
    user.setUserName("测试用户");
    LoginUser principal = new LoginUser(7L, 1L, user, Set.of(permissions));
    return authentication(new UsernamePasswordAuthenticationToken(principal, null, List.of()));
  }

  @Test
  void MatchViewResponses_AreNotSharedCacheable() throws Exception {
    when(games.match(7, "m")).thenReturn(object().put("id", "m"));
    when(games.replay(7, "m")).thenReturn(object());
    for (String path : List.of("/game/matches/m", "/game/matches/m/updates?afterSeq=0",
        "/game/matches/m/replay")) {
      mvc.perform(get(path).with(login("game:match:query")))
          .andExpect(status().isOk())
          .andExpect(header().string("Cache-Control", containsString("no-store")));
    }
  }

  @Test
  void RoomAndSessionResponses_AreNotSharedCacheable() throws Exception {
    when(lobbies.room(7, "room", false)).thenReturn(object().put("id", "room"));
    when(leaderboards.sessions(7)).thenReturn(List.of());
    mvc.perform(get("/game/rooms/room").with(login("game:match:query")))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", containsString("no-store")));
    mvc.perform(get("/game/sessions").with(login("game:match:query")))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", containsString("no-store")));
  }

  @Test
  void FriendResponses_AreNotSharedCacheable() throws Exception {
    when(friends.overview(7)).thenReturn(object());
    when(friends.summary(7)).thenReturn(object());
    when(friends.search(7, "ab")).thenReturn(object());
    when(friends.request(eq(7L), any(FriendTarget.class))).thenReturn(object());
    when(friends.accept(7, 2)).thenReturn(object());
    when(friends.reject(7, 2)).thenReturn(object());
    when(friends.cancel(7, 2)).thenReturn(object());
    when(friends.delete(7, 2)).thenReturn(object());
    when(friends.invite(eq(7L), eq("012345"), any(FriendTarget.class))).thenReturn(object());
    when(friends.cancelInvite(7, "012345", 2)).thenReturn(object());
    when(friends.acceptInvite(7, "012345")).thenReturn(object());
    when(friends.rejectInvite(7, "012345")).thenReturn(object());
    for (String path : List.of("/game/friends", "/game/friends/summary",
        "/game/friends/search?keyword=ab")) {
      mvc.perform(get(path).with(login("game:plaza:list")))
          .andExpect(status().isOk())
          .andExpect(header().string("Cache-Control", NO_STORE));
    }
    for (FriendWrite call : friendWrites()) {
      mvc.perform(request(HttpMethod.valueOf(call.method()), call.path())
              .with(login("game:match:play"))
              .contentType(MediaType.APPLICATION_JSON).content(call.body()))
          .andExpect(status().isOk())
          .andExpect(header().string("Cache-Control", NO_STORE));
    }
  }

  @Test
  void FriendErrorResponses_AreNotSharedCacheable() throws Exception {
    when(friends.request(eq(7L), any(FriendTarget.class)))
        .thenThrow(new GameException(409, "你们已经是好友"));
    when(friends.invite(eq(7L), eq("012345"), any(FriendTarget.class)))
        .thenThrow(new GameException(409, "对方已在房间中"));
    when(friends.search(7, " ")).thenThrow(new GameException(400, "请输入昵称或用户ID"));
    mvc.perform(post("/game/friends/requests").with(login("game:match:play"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":1}"))
        .andExpect(status().isConflict())
        .andExpect(header().string("Cache-Control", NO_STORE));
    mvc.perform(post("/game/rooms/012345/invites").with(login("game:match:play"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":2}"))
        .andExpect(status().isConflict())
        .andExpect(header().string("Cache-Control", NO_STORE));
    mvc.perform(get("/game/friends/search").param("keyword", " ").with(login("game:plaza:list")))
        .andExpect(status().isBadRequest())
        .andExpect(header().string("Cache-Control", NO_STORE));
  }

  private static List<FriendWrite> friendWrites() {
    return List.of(
        new FriendWrite("POST", "/game/friends/requests", "{\"userId\":1}"),
        new FriendWrite("POST", "/game/friends/requests/2/accept", ""),
        new FriendWrite("POST", "/game/friends/requests/2/reject", ""),
        new FriendWrite("DELETE", "/game/friends/requests/2", ""),
        new FriendWrite("DELETE", "/game/friends/2", ""),
        new FriendWrite("POST", "/game/rooms/012345/invites", "{\"userId\":1}"),
        new FriendWrite("DELETE", "/game/rooms/012345/invites/2", ""),
        new FriendWrite("POST", "/game/friends/invites/012345/accept", ""),
        new FriendWrite("POST", "/game/friends/invites/012345/reject", ""));
  }

  private record FriendWrite(String method, String path, String body) {}
}
