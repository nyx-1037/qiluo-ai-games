package com.qiluo.web.controller.system.game;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qiluo.common.core.domain.entity.SysUser;
import com.qiluo.common.core.domain.model.LoginUser;
import com.qiluo.common.game.api.GameService;
import com.qiluo.common.game.api.LeaderboardService;
import com.qiluo.common.game.api.LobbyService;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 对局/房间/会话响应不得被任何共享缓存复用（US-14 AC6 / 02 §3 响应头要求）：
 * 三个入口必须显式 `Cache-Control: no-store`，不能依赖默认值。
 */
@SpringJUnitWebConfig(GameHttpContractTest.WebTestConfiguration.class)
class GameCacheHeaderContractTest {
  @Autowired private WebApplicationContext context;
  @Autowired private GameService games;
  @Autowired private LobbyService lobbies;
  @Autowired private LeaderboardService leaderboards;
  private MockMvc mvc;

  @BeforeEach
  void setup() {
    reset(games, lobbies, leaderboards);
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
}
