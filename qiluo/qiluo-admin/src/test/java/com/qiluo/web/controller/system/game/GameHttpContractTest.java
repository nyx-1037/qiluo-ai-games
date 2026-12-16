package com.qiluo.web.controller.system.game;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qiluo.common.core.domain.entity.SysUser;
import com.qiluo.common.core.domain.model.LoginUser;
import com.qiluo.common.game.GameContracts.Autopilot;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.LobbyContracts.Board;
import com.qiluo.common.game.LobbyContracts.FriendTarget;
import com.qiluo.common.game.LobbyContracts.JoinRoom;
import com.qiluo.common.game.api.FriendService;
import com.qiluo.common.game.api.GameModelService;
import com.qiluo.common.game.api.GameService;
import com.qiluo.common.game.api.LeaderboardService;
import com.qiluo.common.game.api.LobbyService;
import com.qiluo.common.game.api.MultiplayerMatchService;
import com.qiluo.framework.config.SecurityConfig;
import com.qiluo.framework.config.properties.PermitAllUrlProperties;
import com.qiluo.framework.security.filter.JwtAuthenticationTokenFilter;
import com.qiluo.framework.security.filter.RateLimitFilter;
import com.qiluo.framework.security.handle.AuthenticationEntryPointImpl;
import com.qiluo.framework.security.handle.LogoutSuccessHandlerImpl;
import com.qiluo.framework.web.service.PermissionService;
import com.qiluo.web.game.infrastructure.GameWebConfiguration;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.InstantiationAwareBeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.MethodValidationPostProcessor;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** 真实 MVC、权限表达式与安全链；仅认证缓存和业务依赖替身，不启动应用或监听端口。 */
@SpringJUnitWebConfig(GameHttpContractTest.WebTestConfiguration.class)
class GameHttpContractTest {
  @Autowired private WebApplicationContext context;
  @Autowired private GameService games;
  @Autowired private GameModelService models;
  @Autowired private LobbyService lobbies;
  @Autowired private LeaderboardService leaderboards;
  @Autowired private MultiplayerMatchService multiplayer;
  @Autowired private FriendService friends;
  private MockMvc mvc;

  @BeforeEach
  void setup() {
    reset(games, models, lobbies, leaderboards, multiplayer, friends);
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private RequestPostProcessor login(String... permissions) {
    SysUser user = new SysUser();
    user.setUserId(7L);
    user.setUserName("测试用户");
    LoginUser principal = new LoginUser(7L, 1L, user, Set.of(permissions));
    return authentication(new UsernamePasswordAuthenticationToken(principal, null, List.of()));
  }

  static Stream<Arguments> routes() {
    Stream<Arguments> existing = Stream.of(
        Arguments.of("GET", "/game/catalog", ""),
        Arguments.of("GET", "/game/catalog/GOMOKU", ""),
        Arguments.of("GET", "/game/models", ""),
        Arguments.of("GET", "/game/agents", ""),
        Arguments.of("POST", "/game/agents", agent()),
        Arguments.of("PUT", "/game/agents", agent()),
        Arguments.of("DELETE", "/game/agents/1", ""),
        Arguments.of("GET", "/game/matches", ""),
        Arguments.of("POST", "/game/matches", create()),
        Arguments.of("GET", "/game/matches/match", ""),
        Arguments.of("GET", "/game/matches/match/updates", ""),
        Arguments.of("POST", "/game/matches/match/actions", command()),
        Arguments.of("POST", "/game/matches/match/ai-turns", "{\"expectedVersion\":0}"),
        Arguments.of("POST", "/game/matches/match/autopilot", autopilot()),
        Arguments.of("POST", "/game/matches/match/settings", settings()),
        Arguments.of("POST", "/game/matches/match/abandon", ""),
        Arguments.of("GET", "/game/matches/match/replay", ""),
        Arguments.of("GET", "/game/lobby/rooms", ""),
        Arguments.of("GET", "/game/lobby/me", ""),
        Arguments.of("POST", "/game/lobby/rooms", createRoom()),
        Arguments.of("POST", "/game/lobby/rooms/join", joinRoom()),
        Arguments.of("GET", "/game/rooms/room", ""),
        Arguments.of("POST", "/game/rooms/room/ready", ready()),
        Arguments.of("POST", "/game/rooms/room/ai-fill", aiFill()),
        Arguments.of("POST", "/game/rooms/room/leave", ""),
        Arguments.of("POST", "/game/rooms/room/start", ""),
        Arguments.of("POST", "/game/rooms/room/cancel-start", ""),
        Arguments.of("POST", "/game/matchmaking", queue()),
        Arguments.of("GET", "/game/matchmaking", ""),
        Arguments.of("DELETE", "/game/matchmaking", ""),
        Arguments.of("GET", "/game/leaderboard?gameType=GOMOKU", ""),
        Arguments.of("GET", "/game/history", ""),
        Arguments.of("GET", "/game/history/stats", ""),
        Arguments.of("GET", "/game/sessions", ""),
        Arguments.of("GET", "/system/gameModel", ""),
        Arguments.of("POST", "/system/gameModel", model()),
        Arguments.of("PUT", "/system/gameModel", model()),
        Arguments.of("DELETE", "/system/gameModel/1", ""),
        Arguments.of("POST", "/system/gameModel/1/test", ""),
        Arguments.of("GET", "/monitor/gameAi/calls", ""),
        Arguments.of("GET", "/monitor/gameAi/quota", ""),
        Arguments.of("PUT", "/monitor/gameAi/quota",
            "{\"dailyCalls\":1,\"dailyTokens\":1024,\"rpm\":1,\"concurrency\":1,\"usedCalls\":0,\"usedTokens\":0}"));
    return Stream.concat(existing,
        friendCalls().stream().map(call -> Arguments.of(call.method(), call.path(), call.body())));
  }

  /** 好友/邀请 12 端点：读端点只认 {@code game:plaza:list}，写端点（POST/DELETE）只认 {@code game:match:play}。 */
  static List<FriendCall> friendCalls() {
    return List.of(
        new FriendCall("GET", "/game/friends", ""),
        new FriendCall("GET", "/game/friends/summary", ""),
        new FriendCall("GET", "/game/friends/search?keyword=ab", ""),
        new FriendCall("POST", "/game/friends/requests", friendTarget()),
        new FriendCall("POST", "/game/friends/requests/2/accept", ""),
        new FriendCall("POST", "/game/friends/requests/2/reject", ""),
        new FriendCall("DELETE", "/game/friends/requests/2", ""),
        new FriendCall("DELETE", "/game/friends/2", ""),
        new FriendCall("POST", "/game/rooms/012345/invites", friendTarget()),
        new FriendCall("DELETE", "/game/rooms/012345/invites/2", ""),
        new FriendCall("POST", "/game/friends/invites/012345/accept", ""),
        new FriendCall("POST", "/game/friends/invites/012345/reject", ""));
  }

  private record FriendCall(String method, String path, String body) {
    boolean write() {
      return !"GET".equals(method);
    }
  }

  @ParameterizedTest
  @MethodSource("routes")
  void Request_Unauthenticated_DeniedByProductionSecurityChain(String method, String path,
      String body) throws Exception {
    // 既有认证入口沿用 AjaxResult.code=401，不更改原系统 HTTP 状态兼容行为。
    mvc.perform(request(HttpMethod.valueOf(method), path).contentType(MediaType.APPLICATION_JSON)
        .content(body)).andExpect(jsonPath("$.code").value(401));
    verifyNoInteractions(games, models, friends);
  }

  @ParameterizedTest
  @MethodSource("routes")
  void Request_NoPermission_RejectsBeforeBusiness(String method, String path, String body)
      throws Exception {
    mvc.perform(request(HttpMethod.valueOf(method), path).with(login())
        .contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
    verifyNoInteractions(games, models, friends);
  }

  @Test
  void Lists_GrantedPermissions_ReturnAjaxDataArrays() throws Exception {
    when(games.catalog()).thenReturn(List.of(object().put("type", "GOMOKU")));
    when(games.agents(7)).thenReturn(List.of());
    when(games.matches(7)).thenReturn(List.of());
    when(models.models(false)).thenReturn(List.of());
    when(models.models(true)).thenReturn(List.of());
    when(models.calls()).thenReturn(List.of());
    for (String path : List.of("/game/catalog", "/game/agents", "/game/matches", "/game/models",
        "/system/gameModel", "/monitor/gameAi/calls")) {
      mvc.perform(get(path).with(login("*:*:*"))).andExpect(status().isOk())
          .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data").isArray());
    }
  }

  @Test
  void Reads_ClientOwnerIgnored_UsesAuthenticatedOwner() throws Exception {
    when(games.match(7, "m")).thenReturn(object().put("id", "m"));
    when(games.replay(7, "m")).thenReturn(object());
    mvc.perform(get("/game/matches/m?userId=8").with(login("game:match:query")))
        .andExpect(status().isOk());
    mvc.perform(get("/game/matches/m/updates?afterSeq=0&userId=8")
        .with(login("game:match:query"))).andExpect(status().isOk());
    mvc.perform(get("/game/matches/m/replay?userId=8").with(login("game:match:query")))
        .andExpect(status().isOk());
    verify(games, org.mockito.Mockito.times(2)).match(7, "m");
    verify(games).replay(7, "m");
  }

  @Test
  void Action_ValidNestedInput_UsesAuthenticatedOwner() throws Exception {
    when(games.act(eq(7L), eq("m"), any())).thenReturn(object().put("version", 1));
    mvc.perform(post("/game/matches/m/actions?userId=8").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(command()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));
    verify(games).act(eq(7L), eq("m"), any(Command.class));
  }

  @Test
  void Writes_GrantedPermissions_UseOwnerForEveryPlayerOperation() throws Exception {
    mvc.perform(post("/game/matches").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(create())).andExpect(status().isOk());
    mvc.perform(post("/game/matches/m/ai-turns").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":0}"))
        .andExpect(status().isOk());
    mvc.perform(post("/game/matches/m/autopilot").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(autopilot())).andExpect(status().isOk());
    mvc.perform(post("/game/matches/m/settings").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(settings())).andExpect(status().isOk());
    mvc.perform(post("/game/matches/m/abandon").with(login("game:match:play")))
        .andExpect(status().isOk());
    for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT)) {
      mvc.perform(request(method, "/game/agents").with(login("*:*:*"))
          .contentType(MediaType.APPLICATION_JSON).content(agent())).andExpect(status().isOk());
    }
    mvc.perform(request(HttpMethod.DELETE, "/game/agents/1").with(login("game:agent:remove")))
        .andExpect(status().isOk());
    verify(games).create(eq(7L), any());
    verify(games).requestAi(7, "m", 0);
    verify(games).autopilot(eq(7L), eq("m"), any(Autopilot.class));
    verify(games).settings(eq(7L), eq("m"), any());
    verify(games).abandon(7, "m");
    verify(games).saveAgent(eq(7L), any(), eq(false));
    verify(games).saveAgent(eq(7L), any(), eq(true));
    verify(games).deleteAgent(7, 1);
  }

  static Stream<String> invalidCommands() {
    return Stream.of(
        command().replace("\"expectedVersion\":0", "\"expectedVersion\":\"0\""),
        command().replace("\"expectedVersion\":0", "\"expectedVersion\":0.5"),
        command().replace("\"expectedVersion\":0", "\"expectedVersion\":null"),
        command().replace("\"commandId\":\"c\"", "\"commandId\":42"),
        command().replace("\"commandId\":\"c\"", "\"commandId\":\"c\",\"userId\":8"),
        command().replace("\"expectedVersion\":0", "\"expectedVersion\":0,\"expectedVersion\":1"),
        command().replace("\"row\":1", "\"row\":1,\"row\":2"),
        command().replace("\"row\":1", "\"row\":\"1\""),
        command().replace("\"row\":1", "\"row\":15"),
        command().replace("\"row\":1", "\"row\":1,\"seat\":1"),
        command() + "{}",
        "{\"commandId\":\"c\",\"expectedVersion\":0,\"action\":{\"type\":\"ROLL\",\"dice\":6}}",
        "{\"commandId\":\"c\",\"expectedVersion\":0,\"action\":{\"type\":\"PLAY\",\"cards\":[1,1]}}");
  }

  @ParameterizedTest
  @MethodSource("invalidCommands")
  void Action_InvalidJson_RejectsWithoutServiceOrSensitiveEcho(String body) throws Exception {
    mvc.perform(post("/game/matches/m/actions").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.msg").value("请求参数或动作格式不符合契约"));
    verifyNoInteractions(games, models);
  }

  static Stream<String> invalidAutopilot() {
    return Stream.of(
        "{\"expectedVersion\":0}",
        "{\"expectedVersion\":0,\"enabled\":\"true\"}",
        "{\"expectedVersion\":0,\"enabled\":1}",
        "{\"expectedVersion\":0,\"enabled\":null}",
        "{\"expectedVersion\":0,\"enabled\":true,\"agentId\":\"1\"}",
        "{\"expectedVersion\":0,\"enabled\":true,\"agentId\":0}",
        "{\"expectedVersion\":0,\"enabled\":true,\"agentId\":1.5}",
        "{\"expectedVersion\":0,\"enabled\":true,\"userId\":8}",
        "{\"expectedVersion\":0,\"enabled\":true,\"agent\":{\"name\":\"伪造人设\"}}",
        "{\"expectedVersion\":-1,\"enabled\":true}",
        autopilot() + "{}");
  }

  @ParameterizedTest
  @MethodSource("invalidAutopilot")
  void Autopilot_InvalidInput_RejectsWithoutService(String body) throws Exception {
    mvc.perform(post("/game/matches/m/autopilot").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.msg").value("请求参数或动作格式不符合契约"));
    verifyNoInteractions(games, models);
  }

  @Test
  void Autopilot_ValidInput_IgnoresClientOwnerAndMapsOnlyContractFields() throws Exception {
    when(games.autopilot(eq(7L), eq("m"), any())).thenReturn(object().put("version", 4));
    mvc.perform(post("/game/matches/m/autopilot?userId=8").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"expectedVersion\":4,\"enabled\":true,\"agentId\":null}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(4));
    var captured = org.mockito.ArgumentCaptor.forClass(Autopilot.class);
    verify(games).autopilot(eq(7L), eq("m"), captured.capture());
    assertEquals(4L, captured.getValue().expectedVersion());
    assertTrue(captured.getValue().enabled());
    assertNull(captured.getValue().agentId());
  }

  static Stream<String> validEstateActions() {
    Stream<String> simple = Stream.of("ESTATE_ROLL", "BUY_PROPERTY", "DECLINE_PURCHASE",
        "AUCTION_WITHDRAW", "FINISH_BUILD_REQUESTS", "FINISH_MANAGEMENT", "PAY_JAIL",
        "DECLARE_BANKRUPTCY", "ACCEPT_TRADE", "REJECT_TRADE")
        .map(type -> "{\"type\":\"" + type + "\"}");
    return Stream.concat(simple, Stream.of(
        "{\"type\":\"AUCTION_BID\",\"amount\":1000000000000}",
        "{\"type\":\"REQUEST_BUILD\",\"propertyId\":39}",
        "{\"type\":\"SELL_BUILDING\",\"propertyId\":39}",
        "{\"type\":\"SELL_GROUP\",\"propertyId\":39}",
        "{\"type\":\"MORTGAGE\",\"propertyId\":12}",
        "{\"type\":\"REDEEM\",\"propertyId\":12}",
        "{\"type\":\"TRANSFER_MORTGAGE_CHOICE\",\"propertyId\":12,\"redeem\":false}",
        "{\"type\":\"USE_JAIL_CARD\",\"cardId\":\"CHANCE_JAIL\"}",
        estateTrade(), estateTrade().replace("PROPOSE_TRADE", "COUNTER_TRADE")));
  }

  @ParameterizedTest
  @MethodSource("validEstateActions")
  void Monopoly_ValidIntents_KeepAuthenticatedActor(String action) throws Exception {
    when(games.act(eq(7L), eq("m"), any())).thenReturn(object().put("version", 1));
    mvc.perform(post("/game/matches/m/actions").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(estateCommand(action)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));
    verify(games).act(eq(7L), eq("m"), any(Command.class));
  }

  static Stream<String> invalidEstateActions() {
    return Stream.of(
        "{\"type\":\"ESTATE_ROLL\",\"dice\":[3,4]}",
        "{\"type\":\"BUY_PROPERTY\",\"owner\":7}",
        "{\"type\":\"AUCTION_BID\",\"amount\":-100}",
        "{\"type\":\"AUCTION_BID\",\"amount\":101}",
        "{\"type\":\"AUCTION_BID\",\"amount\":\"100\"}",
        "{\"type\":\"AUCTION_BID\",\"amount\":100.0}",
        "{\"type\":\"AUCTION_BID\",\"amount\":1000000000100}",
        "{\"type\":\"AUCTION_BID\",\"amount\":100,\"amount\":200}",
        "{\"type\":\"MORTGAGE\",\"propertyId\":40}",
        "{\"type\":\"MORTGAGE\",\"propertyId\":1.5}",
        "{\"type\":\"TRANSFER_MORTGAGE_CHOICE\",\"propertyId\":12,\"redeem\":\"false\"}",
        "{\"type\":\"USE_JAIL_CARD\",\"cardId\":\"arbitrary\"}",
        estateTrade().replace("\"targetSeat\":1", "\"targetSeat\":4"),
        estateTrade().replace("\"giveCash\":750", "\"giveCash\":7.5"),
        estateTrade().replace("\"giveCash\":750", "\"giveCash\":null"),
        estateTrade().replace("\"giveProperties\":[1,3]", "\"giveProperties\":[1,1]"),
        estateTrade().replace("\"giveProperties\":[1,3]", "\"giveProperties\":[\"1\"]"),
        estateTrade().replace("\"giveCards\":[\"CHANCE_JAIL\"]",
            "\"giveCards\":[\"CHANCE_JAIL\",\"CHANCE_JAIL\"]"),
        estateTrade().replace(",\"redeemProperties\":[]", ""));
  }

  @ParameterizedTest
  @MethodSource("invalidEstateActions")
  void Monopoly_InvalidIntent_RejectsBeforeBusiness(String action) throws Exception {
    mvc.perform(post("/game/matches/m/actions").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(estateCommand(action)))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(games, models);
  }

  static Stream<String> validNewGameActions() {
    return Stream.of(
        "{\"type\":\"GO_PLACE\",\"row\":18,\"col\":18}",
        "{\"type\":\"GO_PASS\"}",
        "{\"type\":\"GO_RESIGN\"}",
        "{\"type\":\"CHECKERS_MOVE\",\"path\":[{\"row\":0,\"col\":0},{\"row\":1,\"col\":1}]}",
        "{\"type\":\"WEREWOLF_NIGHT\"}",
        "{\"type\":\"WEREWOLF_NIGHT\",\"targetSeat\":3}",
        "{\"type\":\"WEREWOLF_NIGHT\",\"save\":true,\"poisonTarget\":2}",
        "{\"type\":\"WEREWOLF_SPEAK\",\"targetSeat\":1,\"message\":\"我先听大家说\"}",
        "{\"type\":\"WEREWOLF_VOTE\",\"targetSeat\":4}");
  }

  @ParameterizedTest
  @MethodSource("validNewGameActions")
  void NewGames_ValidIntents_KeepAuthenticatedActor(String action) throws Exception {
    when(games.act(eq(7L), eq("m"), any())).thenReturn(object().put("version", 1));
    mvc.perform(post("/game/matches/m/actions").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(estateCommand(action)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));
    verify(games).act(eq(7L), eq("m"), any(Command.class));
  }

  static Stream<String> invalidNewGameActions() {
    String longMessage = "发".repeat(241);
    return Stream.of(
        "{\"type\":\"GO_PLACE\",\"row\":19,\"col\":0}",
        "{\"type\":\"GO_PLACE\",\"row\":0,\"col\":0,\"color\":1}",
        "{\"type\":\"GO_PASS\",\"row\":0}",
        "{\"type\":\"CHECKERS_MOVE\",\"path\":[{\"row\":0,\"col\":0}]}",
        "{\"type\":\"CHECKERS_MOVE\",\"path\":[{\"row\":0,\"col\":0},{\"row\":0,\"col\":0}]}",
        "{\"type\":\"CHECKERS_MOVE\",\"path\":[{\"row\":0,\"col\":0,\"z\":1},{\"row\":1,\"col\":1}]}",
        "{\"type\":\"CHECKERS_MOVE\",\"path\":[{\"row\":17,\"col\":0},{\"row\":1,\"col\":1}]}",
        "{\"type\":\"CHECKERS_MOVE\",\"path\":\"A1-B2\"}",
        "{\"type\":\"WEREWOLF_NIGHT\",\"dice\":6}",
        "{\"type\":\"WEREWOLF_NIGHT\",\"save\":\"true\"}",
        "{\"type\":\"WEREWOLF_NIGHT\",\"targetSeat\":8}",
        "{\"type\":\"WEREWOLF_SPEAK\",\"message\":\"" + longMessage + "\"}",
        "{\"type\":\"WEREWOLF_SPEAK\",\"message\":42}",
        "{\"type\":\"WEREWOLF_VOTE\"}",
        "{\"type\":\"WEREWOLF_VOTE\",\"targetSeat\":1,\"reason\":\"x\"}");
  }

  @ParameterizedTest
  @MethodSource("invalidNewGameActions")
  void NewGames_InvalidIntent_RejectsBeforeBusiness(String action) throws Exception {
    mvc.perform(post("/game/matches/m/actions").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(estateCommand(action)))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(games, models);
  }

  @Test
  void Monopoly_Create_UsesExistingPermissionAndProtocol() throws Exception {
    mvc.perform(post("/game/matches").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(create().replace("GOMOKU", "MONOPOLY")))
        .andExpect(status().isOk());
    verify(games).create(eq(7L), any());
  }

  private static String estateCommand(String action) {
    return "{\"commandId\":\"estate\",\"expectedVersion\":0,\"action\":" + action + "}";
  }

  private static String estateTrade() {
    return "{\"type\":\"PROPOSE_TRADE\",\"targetSeat\":1,\"giveCash\":750,\"receiveCash\":0,"
        + "\"giveProperties\":[1,3],\"receiveProperties\":[12],\"giveCards\":[\"CHANCE_JAIL\"],"
        + "\"receiveCards\":[],\"redeemProperties\":[]}";
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"false\"", "0", "null"})
  void Create_CoercedBoolean_Rejects(String booleanValue) throws Exception {
    mvc.perform(post("/game/matches").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON)
        .content(create().replace("\"thinkingEnabled\":false", "\"thinkingEnabled\":" + booleanValue)))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(games);
  }

  @Test
  void Test_CustomPrompt_RejectsBeforeBilling() throws Exception {
    mvc.perform(post("/system/gameModel/1/test").with(login("system:gameModel:test"))
        .contentType(MediaType.APPLICATION_JSON).content("{\"prompt\":\"任意代理请求\"}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(models);
  }

  @Test
  void Test_EmptyRequest_UsesAuthenticatedBillingOwner() throws Exception {
    when(models.test(7, 1)).thenReturn(CompletableFuture.completedFuture("固定样例测试通过"));
    var result = mvc.perform(post("/system/gameModel/1/test").with(login("system:gameModel:test")))
        .andReturn();
    mvc.perform(asyncDispatch(result)).andExpect(status().isOk())
        .andExpect(jsonPath("$.msg").value("固定样例测试通过"));
    verify(models).test(7, 1);
  }

  @Test
  void Read_ForeignIdAndInternalError_ReturnsSafeErrors() throws Exception {
    when(games.match(7, "foreign")).thenThrow(new GameException(404, "对局不存在或无权访问"));
    when(games.match(7, "broken")).thenThrow(new IllegalStateException("供应商私有原文"));
    mvc.perform(get("/game/matches/foreign").with(login("game:match:query")))
        .andExpect(status().isNotFound());
    mvc.perform(get("/game/matches/broken").with(login("game:match:query")))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.msg").value("游戏服务暂不可用，请同步重试"));
  }

  @Test
  void JoinRoom_NumericCode_Rejected() throws Exception {
    mvc.perform(post("/game/lobby/rooms/join").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":482916}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(lobbies);
  }

  @Test
  void JoinRoom_LeadingZeroCode_Accepted() throws Exception {
    when(lobbies.joinRoom(eq(7L), any())).thenReturn(object().put("id", "room"));
    mvc.perform(post("/game/lobby/rooms/join").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"000123\"}"))
        .andExpect(status().isOk());
    var captured = org.mockito.ArgumentCaptor.forClass(JoinRoom.class);
    verify(lobbies).joinRoom(eq(7L), captured.capture());
    assertEquals("000123", captured.getValue().code());
  }

  @Test
  void CreateRoom_UnknownField_Rejected() throws Exception {
    mvc.perform(post("/game/lobby/rooms").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"gameType\":\"GOMOKU\",\"visibility\":\"PUBLIC\",\"players\":2,"
            + "\"aiFill\":false,\"userId\":8}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(lobbies);
  }

  @Test
  void Leaderboard_Adventure_Rejected() throws Exception {
    when(leaderboards.leaderboard(7, "ADVENTURE", Board.RATED, 1, 20))
        .thenThrow(new GameException(400, "该游戏不设排行榜"));
    mvc.perform(get("/game/leaderboard?gameType=ADVENTURE").with(login("game:plaza:list")))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.msg").value("该游戏不设排行榜"));
  }

  @Test
  void Rooms_UserIdQueryIgnored() throws Exception {
    when(lobbies.rooms(7, "GOMOKU", 1, 20)).thenReturn(object().put("total", 0));
    mvc.perform(get("/game/lobby/rooms?gameType=GOMOKU&userId=8")
        .with(login("game:plaza:list"))).andExpect(status().isOk());
    verify(lobbies).rooms(7, "GOMOKU", 1, 20);
  }

  @Test
  void Rooms_RequiresPlazaPermission() throws Exception {
    mvc.perform(get("/game/lobby/rooms").with(login("game:match:query")))
        .andExpect(status().isForbidden());
    verifyNoInteractions(lobbies);
  }

  @Test
  void LobbyMe_AcceptsAnyPlazaOrMatchReadPermission() throws Exception {
    when(lobbies.me(7)).thenReturn(object());
    for (String permission : List.of("game:plaza:list", "game:match:query", "game:match:play")) {
      mvc.perform(get("/game/lobby/me").with(login(permission))).andExpect(status().isOk());
    }
    verify(lobbies, org.mockito.Mockito.times(3)).me(7);
  }

  @Test
  void MatchmakingRead_AcceptsAnyPlazaOrMatchReadPermission() throws Exception {
    when(lobbies.queue(7, false)).thenReturn(object());
    for (String permission : List.of("game:plaza:list", "game:match:query", "game:match:play")) {
      mvc.perform(get("/game/matchmaking").with(login(permission))).andExpect(status().isOk());
    }
    verify(lobbies, org.mockito.Mockito.times(3)).queue(7, false);
  }

  @Test
  void RoomRead_AcceptsQueryOrPlayPermission() throws Exception {
    when(lobbies.room(7, "room", false)).thenReturn(object());
    for (String permission : List.of("game:match:query", "game:match:play")) {
      mvc.perform(get("/game/rooms/room").with(login(permission))).andExpect(status().isOk());
    }
    mvc.perform(get("/game/rooms/room").with(login("game:plaza:list")))
        .andExpect(status().isForbidden());
    verify(lobbies, org.mockito.Mockito.times(2)).room(7, "room", false);
  }

  @Test
  void Ready_RequiresPlayPermission() throws Exception {
    mvc.perform(post("/game/rooms/room/ready").with(login("game:match:query"))
        .contentType(MediaType.APPLICATION_JSON).content("{\"ready\":true}"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(lobbies);
  }

  @Test
  void History_RequiresQueryPermission() throws Exception {
    mvc.perform(get("/game/history").with(login("game:plaza:list")))
        .andExpect(status().isForbidden());
    verifyNoInteractions(leaderboards);
  }

  @Test
  void Friends_AllTwelveEndpoints_ReturnAjaxSuccessWithRequiredPermission() throws Exception {
    stubFriendSuccess();
    for (FriendCall call : friendCalls()) {
      var result = mvc.perform(request(HttpMethod.valueOf(call.method()), call.path())
              .with(login(call.write() ? "game:match:play" : "game:plaza:list"))
              .contentType(MediaType.APPLICATION_JSON).content(call.body()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.code").value(200))
          .andExpect(jsonPath("$.msg").value("操作成功"));
      if ("/game/friends/invites/012345/accept".equals(call.path())) {
        // 接受邀请返回 RoomView（最小形状）；服务替身只验证 HTTP 200 与 AjaxResult 包装。
        result.andExpect(jsonPath("$.data.id").value("r1"));
      } else if ("/game/friends".equals(call.path())) {
        result.andExpect(jsonPath("$.data.friends").isArray())
            .andExpect(jsonPath("$.data.summary.incomingRequests").value(0));
      }
    }
    verify(friends).overview(7);
    verify(friends).summary(7);
    verify(friends).search(7, "ab");
    verify(friends).request(eq(7L), eq(new FriendTarget(1L)));
    verify(friends).accept(7, 2);
    verify(friends).reject(7, 2);
    verify(friends).cancel(7, 2);
    verify(friends).delete(7, 2);
    verify(friends).invite(eq(7L), eq("012345"), eq(new FriendTarget(1L)));
    verify(friends).cancelInvite(7, "012345", 2);
    verify(friends).acceptInvite(7, "012345");
    verify(friends).rejectInvite(7, "012345");
  }

  @Test
  void Friends_PlazaListOnly_Reads200Writes403() throws Exception {
    stubFriendSuccess();
    for (FriendCall call : friendCalls()) {
      var result = mvc.perform(request(HttpMethod.valueOf(call.method()), call.path())
          .with(login("game:plaza:list"))
          .contentType(MediaType.APPLICATION_JSON).content(call.body()));
      if (call.write()) {
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
      } else {
        result.andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
      }
    }
    verify(friends).overview(7);
    verify(friends).summary(7);
    verify(friends).search(7, "ab");
    verify(friends, never()).request(eq(7L), any(FriendTarget.class));
    verify(friends, never()).accept(7, 2);
    verify(friends, never()).reject(7, 2);
    verify(friends, never()).cancel(7, 2);
    verify(friends, never()).delete(7, 2);
    verify(friends, never()).invite(eq(7L), eq("012345"), any(FriendTarget.class));
    verify(friends, never()).cancelInvite(7, "012345", 2);
    verify(friends, never()).acceptInvite(7, "012345");
    verify(friends, never()).rejectInvite(7, "012345");
  }

  @Test
  void Friends_MatchPlayOnly_Writes200Reads403() throws Exception {
    stubFriendSuccess();
    for (FriendCall call : friendCalls()) {
      var result = mvc.perform(request(HttpMethod.valueOf(call.method()), call.path())
          .with(login("game:match:play"))
          .contentType(MediaType.APPLICATION_JSON).content(call.body()));
      if (call.write()) {
        result.andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
      } else {
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
      }
    }
    verify(friends).request(eq(7L), eq(new FriendTarget(1L)));
    verify(friends).accept(7, 2);
    verify(friends).reject(7, 2);
    verify(friends).cancel(7, 2);
    verify(friends).delete(7, 2);
    verify(friends).invite(eq(7L), eq("012345"), eq(new FriendTarget(1L)));
    verify(friends).cancelInvite(7, "012345", 2);
    verify(friends).acceptInvite(7, "012345");
    verify(friends).rejectInvite(7, "012345");
    verify(friends, never()).overview(7);
    verify(friends, never()).summary(7);
    verify(friends, never()).search(eq(7L), any());
  }

  static Stream<String> invalidFriendTargets() {
    return Stream.of(
        "{\"userId\":1,\"extra\":1}",
        "{\"userId\":1,\"userId\":2}",
        "{\"userId\":\"1\"}",
        "{\"userId\":1.5}",
        "{\"userId\":\"\"}",
        "{\"userId\":null}",
        "{}",
        "{\"userId\":[1]}",
        "{\"userId\":true}",
        "{\"userId\":1}{}");
  }

  @ParameterizedTest
  @MethodSource("invalidFriendTargets")
  void FriendWrite_InvalidTargetBody_RejectsBeforeService(String body) throws Exception {
    for (String path : List.of("/game/friends/requests", "/game/rooms/012345/invites")) {
      mvc.perform(post(path).with(login("game:match:play"))
              .contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value(400))
          .andExpect(jsonPath("$.msg").value("请求参数或动作格式不符合契约"));
    }
    verifyNoInteractions(friends);
  }

  @Test
  void FriendWrite_ValidTarget_MapsBodyAndIgnoresClientOwner() throws Exception {
    stubFriendSuccess();
    mvc.perform(post("/game/friends/requests?userId=8").with(login("game:match:play"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":3}"))
        .andExpect(status().isOk());
    mvc.perform(post("/game/rooms/012345/invites?userId=8").with(login("game:match:play"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":4}"))
        .andExpect(status().isOk());
    var requestTarget = org.mockito.ArgumentCaptor.forClass(FriendTarget.class);
    verify(friends).request(eq(7L), requestTarget.capture());
    assertEquals(3L, requestTarget.getValue().userId());
    var inviteTarget = org.mockito.ArgumentCaptor.forClass(FriendTarget.class);
    verify(friends).invite(eq(7L), eq("012345"), inviteTarget.capture());
    assertEquals(4L, inviteTarget.getValue().userId());
  }

  @Test
  void Friends_SearchBlankOrOverlongKeyword_MapsServiceValidationTo400() throws Exception {
    when(friends.search(7, null)).thenThrow(new GameException(400, "请输入昵称或用户ID"));
    when(friends.search(7, "")).thenThrow(new GameException(400, "请输入昵称或用户ID"));
    when(friends.search(7, "   ")).thenThrow(new GameException(400, "请输入昵称或用户ID"));
    String overlong = "a".repeat(65);
    when(friends.search(7, overlong)).thenThrow(new GameException(400, "搜索关键词过长"));
    // 依次覆盖：缺参（null）、空串、纯空白、65 字符超长；控制器只透传，由服务层校验并抛 GameException。
    mvc.perform(get("/game/friends/search").with(login("game:plaza:list")))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400))
        .andExpect(jsonPath("$.msg").value("请输入昵称或用户ID"));
    mvc.perform(get("/game/friends/search").param("keyword", "").with(login("game:plaza:list")))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.msg").value("请输入昵称或用户ID"));
    mvc.perform(get("/game/friends/search").param("keyword", "   ").with(login("game:plaza:list")))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.msg").value("请输入昵称或用户ID"));
    mvc.perform(get("/game/friends/search").param("keyword", overlong)
            .with(login("game:plaza:list")))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.msg").value("搜索关键词过长"));
    verify(friends).search(7, null);
    verify(friends).search(7, "");
    verify(friends).search(7, "   ");
    verify(friends).search(7, overlong);
  }

  @Test
  void Friends_SearchValidKeyword_ReturnsServiceResult() throws Exception {
    var result = object().put("truncated", false);
    result.putArray("items");
    when(friends.search(7, "ab")).thenReturn(result);
    mvc.perform(get("/game/friends/search?keyword=ab&userId=8").with(login("game:plaza:list")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value(200))
        .andExpect(jsonPath("$.data.truncated").value(false))
        .andExpect(jsonPath("$.data.items").isArray());
    verify(friends).search(7, "ab");
  }

  static Stream<String> invalidFriendPaths() {
    return Stream.of(
        "POST /game/friends/requests/abc/accept",
        "POST /game/friends/requests/1.5/accept",
        "POST /game/friends/requests/abc/reject",
        "DELETE /game/friends/requests/abc",
        "DELETE /game/friends/abc",
        "DELETE /game/rooms/012345/invites/abc",
        "DELETE /game/rooms/012345/invites/1.5");
  }

  @ParameterizedTest
  @MethodSource("invalidFriendPaths")
  void FriendPath_NonNumericId_RejectsBeforeService(String route) throws Exception {
    String[] parts = route.split(" ", 2);
    mvc.perform(request(HttpMethod.valueOf(parts[0]), parts[1]).with(login("game:match:play")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(400))
        .andExpect(jsonPath("$.msg").value("请求参数或动作格式不符合契约"));
    verifyNoInteractions(friends);
  }

  @Test
  void Friends_BusinessErrors_MapToRealHttpStatusAndChineseMessage() throws Exception {
    when(friends.request(7, new FriendTarget(1L)))
        .thenThrow(new GameException(409, "你们已经是好友"));
    when(friends.accept(7, 2)).thenThrow(new GameException(404, "玩家不存在或不可用"));
    when(friends.request(7, new FriendTarget(8L)))
        .thenThrow(new GameException(400, "不能添加自己为好友"));
    when(friends.invite(7, "012345", new FriendTarget(3L)))
        .thenThrow(new GameException(409, "对方已在房间中"));
    when(friends.acceptInvite(7, "012345"))
        .thenThrow(new GameException(409, "这间房间已经开局"));
    mvc.perform(post("/game/friends/requests").with(login("game:match:play"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":1}"))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409))
        .andExpect(jsonPath("$.msg").value("你们已经是好友"));
    mvc.perform(post("/game/friends/requests/2/accept").with(login("game:match:play")))
        .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(404))
        .andExpect(jsonPath("$.msg").value("玩家不存在或不可用"));
    mvc.perform(post("/game/friends/requests").with(login("game:match:play"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":8}"))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400))
        .andExpect(jsonPath("$.msg").value("不能添加自己为好友"));
    mvc.perform(post("/game/rooms/012345/invites").with(login("game:match:play"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":3}"))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409))
        .andExpect(jsonPath("$.msg").value("对方已在房间中"));
    mvc.perform(post("/game/friends/invites/012345/accept").with(login("game:match:play")))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409))
        .andExpect(jsonPath("$.msg").value("这间房间已经开局"));
  }

  @Test
  void Friends_UnexpectedError_ReturnsSanitized500() throws Exception {
    when(friends.overview(7)).thenThrow(new IllegalStateException("内部堆栈原文"));
    mvc.perform(get("/game/friends").with(login("game:plaza:list")))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value(500))
        .andExpect(jsonPath("$.msg").value("游戏服务暂不可用，请同步重试"));
  }

  private void stubFriendSuccess() {
    when(friends.overview(7)).thenReturn(friendOverview());
    when(friends.summary(7)).thenReturn(friendSummary());
    var search = object().put("truncated", false);
    search.putArray("items");
    when(friends.search(7, "ab")).thenReturn(search);
    when(friends.request(eq(7L), any(FriendTarget.class))).thenReturn(friendOverview());
    when(friends.accept(7, 2)).thenReturn(friendOverview());
    when(friends.reject(7, 2)).thenReturn(friendOverview());
    when(friends.cancel(7, 2)).thenReturn(friendOverview());
    when(friends.delete(7, 2)).thenReturn(friendOverview());
    when(friends.invite(eq(7L), eq("012345"), any(FriendTarget.class)))
        .thenReturn(friendOverview());
    when(friends.cancelInvite(7, "012345", 2)).thenReturn(friendOverview());
    when(friends.acceptInvite(7, "012345")).thenReturn(roomView());
    when(friends.rejectInvite(7, "012345")).thenReturn(friendOverview());
  }

  private static com.fasterxml.jackson.databind.node.ObjectNode friendOverview() {
    var view = object();
    view.putArray("friends");
    view.putArray("incoming");
    view.putArray("outgoing");
    view.putArray("invites");
    view.putArray("sentInvites");
    view.set("summary", friendSummary());
    return view;
  }

  private static com.fasterxml.jackson.databind.node.ObjectNode friendSummary() {
    return object().put("incomingRequests", 0).put("invites", 0).put("pending", 0);
  }

  /** 最小合法 RoomView：服务端真实结构由 FriendService 交付，HTTP 契约只验证包装与状态。 */
  private static com.fasterxml.jackson.databind.node.ObjectNode roomView() {
    var view = object();
    view.put("id", "r1").put("code", "012345").put("gameType", "GOMOKU").put("gameName", "五子棋")
        .put("players", 2).put("status", "WAITING").put("amMember", true);
    view.putArray("members");
    return view;
  }

  private static String friendTarget() {
    return "{\"userId\":1}";
  }

  private static String command() {
    // action 故意放在版本前面，防止嵌套解析误把同级字段当成尾随 JSON。
    return "{\"commandId\":\"c\",\"action\":{\"type\":\"PLACE\",\"row\":1,\"col\":2},\"expectedVersion\":0}";
  }

  private static String agent() {
    return "{\"name\":\"测试\",\"avatar\":\"robot\",\"personality\":\"稳健\",\"difficulty\":2}";
  }

  private static String create() {
    return "{\"commandId\":\"c\",\"gameType\":\"GOMOKU\",\"agents\":[" + agent()
        + "],\"mode\":\"HYBRID\",\"firstPlayer\":\"HUMAN\",\"thinkingEnabled\":false}";
  }

  private static String settings() {
    return "{\"commandId\":\"s\",\"expectedVersion\":0,\"mode\":\"HYBRID\",\"thinkingEnabled\":false}";
  }

  private static String autopilot() {
    return "{\"expectedVersion\":0,\"enabled\":true}";
  }

  private static String createRoom() {
    return "{\"gameType\":\"GOMOKU\",\"visibility\":\"PUBLIC\",\"players\":2,\"aiFill\":false}";
  }

  private static String joinRoom() {
    return "{\"code\":\"000123\"}";
  }

  private static String ready() {
    return "{\"ready\":true}";
  }

  private static String aiFill() {
    return "{\"enabled\":true}";
  }

  private static String queue() {
    return "{\"gameType\":\"GOMOKU\",\"players\":2}";
  }

  private static String model() {
    return "{\"name\":\"测试\",\"kind\":\"TEXT\",\"provider\":\"OPENAI\","
        + "\"baseUrl\":\"https://example.invalid/v1\",\"model\":\"test\",\"credentialType\":\"ENV\","
        + "\"structuredOutput\":\"TEXT\",\"thinkingType\":\"NONE\",\"maxTokens\":64,"
        + "\"contextTokens\":1024,\"timeoutSeconds\":10}";
  }

  @Configuration
  @EnableWebMvc
  @EnableWebSecurity
  @Import({SecurityConfig.class, PermissionService.class, PermitAllUrlProperties.class,
      AuthenticationEntryPointImpl.class, GameWebConfiguration.class, GameController.class,
      GameModelController.class, GameAiMonitorController.class, AdventureController.class,
      GameLobbyController.class, GameSocialController.class, GameFriendController.class,
      GameExceptionAdvice.class})
  static class WebTestConfiguration {
    @Bean
    static InstantiationAwareBeanPostProcessor mockIsolation() {
      // 内联 Mockito 替身保留类字段注解；阻止替身被注入真实 Redis/令牌服务。
      return new InstantiationAwareBeanPostProcessor() {
        @Override
        public boolean postProcessAfterInstantiation(Object bean, String name) {
          return !mockingDetails(bean).isMock();
        }
      };
    }

    @Bean
    ObjectMapper objectMapper() { return new ObjectMapper(); }

    @Bean
    GameService games() { return mock(GameService.class); }

    @Bean
    com.qiluo.common.game.api.AdventureService adventures() {
      return mock(com.qiluo.common.game.api.AdventureService.class);
    }

    @Bean
    GameModelService models() { return mock(GameModelService.class); }

    @Bean
    LobbyService lobbies() { return mock(LobbyService.class); }

    @Bean
    LeaderboardService leaderboards() { return mock(LeaderboardService.class); }

    @Bean
    MultiplayerMatchService multiplayer() { return mock(MultiplayerMatchService.class); }

    @Bean
    FriendService friends() { return mock(FriendService.class); }

    @Bean
    static MethodValidationPostProcessor validation() {
      MethodValidationPostProcessor processor = new MethodValidationPostProcessor();
      processor.setProxyTargetClass(true);
      return processor;
    }

    @Bean
    JwtAuthenticationTokenFilter jwt() throws Exception {
      return passthrough(JwtAuthenticationTokenFilter.class);
    }

    @Bean
    RateLimitFilter rateLimit() throws Exception { return passthrough(RateLimitFilter.class); }

    @Bean
    CorsFilter cors() { return new CorsFilter(new UrlBasedCorsConfigurationSource()); }

    @Bean
    LogoutSuccessHandlerImpl logout() { return mock(LogoutSuccessHandlerImpl.class); }

    private static <T extends Filter> T passthrough(Class<T> type) throws Exception {
      T filter = mock(type);
      doAnswer(call -> {
        FilterChain chain = call.getArgument(2);
        chain.doFilter(call.getArgument(0), call.getArgument(1));
        return null;
      }).when(filter).doFilter(any(), any(), any());
      return filter;
    }
  }
}
