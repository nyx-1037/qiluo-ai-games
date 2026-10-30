package com.qiluo.web.controller.system.game;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qiluo.common.core.domain.entity.SysUser;
import com.qiluo.common.core.domain.model.LoginUser;
import com.qiluo.common.game.api.AdventureService;
import com.qiluo.common.game.api.GameService;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** 冒险定稿 HTTP 契约验证，使用生产严格转换器、安全链及权限表达式。 */
@SpringJUnitWebConfig(GameHttpContractTest.WebTestConfiguration.class)
class AdventureHttpContractTest {
  @Autowired private WebApplicationContext context;
  @Autowired private AdventureService adventures;
  @Autowired private GameService games;
  private MockMvc mvc;

  @BeforeEach
  void setup() {
    reset(adventures, games);
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private RequestPostProcessor login(String... permissions) {
    SysUser user = new SysUser();
    user.setUserId(7L);
    user.setUserName("冒险测试者");
    LoginUser principal = new LoginUser(7L, 1L, user, Set.of(permissions));
    return authentication(new UsernamePasswordAuthenticationToken(principal, null, List.of()));
  }

  static String create() {
    return """
        {"commandId":"open","scriptId":"HARBOR","world":{"name":"雾港","genre":"MYSTERY",
        "role":"记录员","lore":"观察公共标记","exclusions":""},"length":"STANDARD","useModel":false}
        """;
  }

  static String action() {
    return "{\"commandId\":\"a\",\"expectedVersion\":0,\"choiceId\":\"TALK\"}";
  }

  static Stream<Arguments> routes() {
    return Stream.of(
        Arguments.of("GET", "/game/catalog/ADVENTURE", ""),
        Arguments.of("GET", "/game/adventures/scripts", ""),
        Arguments.of("POST", "/game/adventures", create()),
        Arguments.of("GET", "/game/adventures/a", ""),
        Arguments.of("GET", "/game/adventures/a/updates", ""),
        Arguments.of("POST", "/game/adventures/a/actions", action()),
        Arguments.of("POST", "/game/adventures/a/abandon", "{\"commandId\":\"stop\",\"expectedVersion\":0}"),
        Arguments.of("GET", "/game/adventures/a/content", ""));
  }

  @ParameterizedTest
  @MethodSource("routes")
  void Request_AnonymousOrUnprivileged_RejectsBeforeBusiness(String method, String path, String body)
      throws Exception {
    mvc.perform(request(HttpMethod.valueOf(method), path).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(jsonPath("$.code").value(401));
    mvc.perform(request(HttpMethod.valueOf(method), path).with(login())
        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
    verifyNoInteractions(adventures, games);
  }

  @ParameterizedTest
  @MethodSource("routes")
  void Request_GrantedPermissions_AcceptsFinalContract(String method, String path, String body)
      throws Exception {
    mvc.perform(request(HttpMethod.valueOf(method), path).with(login("*:*:*"))
        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
  }

  static Stream<String> invalidCreate() {
    return Stream.of(
        create().replace("\"useModel\":false", "\"useModel\":\"false\""),
        create().replace("\"useModel\":false", "\"useModel\":null"),
        create().replace(",\"useModel\":false", ""),
        create().replace("\"HARBOR\"", "\"CUSTOM\""),
        create().replace("\"HARBOR\"", "1"),
        create().replace("\"name\":\"雾港\"", "\"name\":false"),
        create().replace("\"name\":\"雾港\"", "\"name\":\"雾港\",\"name\":\"重复\""),
        create().replace("\"lore\":\"观察公共标记\"", "\"lore\":\" \""),
        create().replace("\"world\":", "\"userId\":8,\"world\":"),
        create().replace("\"exclusions\":\"\"", "\"hiddenAnswer\":\"X\",\"exclusions\":\"\""),
        create().replace("\"useModel\":false", "\"useModel\":false,\"customModelEnabled\":true"),
        create() + "{}");
  }

  @ParameterizedTest
  @MethodSource("invalidCreate")
  void Create_UnknownDuplicateMissingOrCoercedFields_Rejects(String body) throws Exception {
    mvc.perform(post("/game/adventures").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    verifyNoInteractions(adventures);
  }

  static Stream<String> invalidAction() {
    return Stream.of(
        action().replace("\"expectedVersion\":0", "\"expectedVersion\":\"0\""),
        action().replace("\"expectedVersion\":0", "\"expectedVersion\":0.1"),
        action().replace("\"expectedVersion\":0", "\"expectedVersion\":null"),
        action().replace("\"choiceId\":\"TALK\"", "\"text\":\" \""),
        action().replace("\"choiceId\":\"TALK\"", "\"choiceId\":null"),
        action().replace("\"choiceId\":\"TALK\"", "\"choiceId\":\"TALK\",\"text\":\"交谈\""),
        action().replace("\"choiceId\":\"TALK\"", "\"choiceId\":\"TALK\",\"health\":100"),
        action().replace("\"choiceId\":\"TALK\"", "\"choiceId\":\"TALK\",\"seat\":0"),
        action() + "{}",
        action().replace("\"commandId\":\"a\"", "\"commandId\":\"a\",\"commandId\":\"b\""));
  }

  @ParameterizedTest
  @MethodSource("invalidAction")
  void Action_InvalidIntent_RejectsBeforeService(String body) throws Exception {
    mvc.perform(post("/game/adventures/a/actions").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    verifyNoInteractions(adventures);
  }

  @Test
  void ReadOrWrite_ClientIdentity_UsesOnlyAuthenticatedOwner() throws Exception {
    mvc.perform(get("/game/adventures/a/content?afterSeq=-1&limit=50&userId=8")
        .with(login("game:match:query"))).andExpect(status().isOk());
    verify(adventures).content(7, "a", -1, 50);
    mvc.perform(post("/game/adventures/a/actions?userId=8").with(login("game:match:play"))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"commandId\":\"free\",\"expectedVersion\":0,\"choiceId\":null,\"text\":\"与引路员交谈\"}"))
        .andExpect(status().isOk());
    verify(adventures).act(eq(7L), eq("a"), any());
    mvc.perform(get("/game/catalog/ADVENTURE").with(login("game:plaza:list")))
        .andExpect(status().isOk());
    verify(games).catalog("ADVENTURE");
  }

  @Test
  void Content_InvalidCursorOrLimit_RejectsWithoutQuery() throws Exception {
    for (String query : List.of("afterSeq=-2", "limit=0", "limit=51", "limit=1.5")) {
      mvc.perform(get("/game/adventures/a/content?" + query).with(login("game:match:query")))
          .andExpect(status().isBadRequest());
    }
    verifyNoInteractions(adventures);
  }
}
