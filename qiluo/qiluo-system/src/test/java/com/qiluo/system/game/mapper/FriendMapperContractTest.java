package com.qiluo.system.game.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.qiluo.system.game.domain.FriendRows.InviteTarget;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.reflection.ParamNameResolver;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 直接解析生产 MyBatis 映射并校验参数绑定形状，不用内存 Mapper 自证，也不连接数据库。 */
class FriendMapperContractTest {
  private static final String RESOURCE = "mapper/game/FriendMapper.xml";
  private static final String PREFIX = FriendMapper.class.getName() + ".";
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 8, 0, 0);
  private Configuration configuration;

  @BeforeEach
  void setup() throws Exception {
    configuration = new Configuration();
    parse();
  }

  private void parse() throws Exception {
    try (InputStream input = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
      assertNotNull(input, RESOURCE);
      new XMLMapperBuilder(input, configuration, RESOURCE, configuration.getSqlFragments()).parse();
    }
  }

  private BoundSql bound(String name, Object parameters) {
    return configuration.getMappedStatement(PREFIX + name).getBoundSql(parameters);
  }

  private String sql(String name) {
    return bound(name, Map.of()).getSql().replaceAll("\\s+", " ").trim();
  }

  private List<String> properties(BoundSql bound) {
    return bound.getParameterMappings().stream().map(ParameterMapping::getProperty).toList();
  }

  @Test
  void Xml_AllMethodsResolve_AndKeepNoForbiddenTokens() throws Exception {
    try (InputStream input = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
      String xml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
      assertFalse(xml.contains("${"));
      assertFalse(xml.contains("NOW()"));
      assertFalse(xml.contains("CURDATE"));
      assertFalse(xml.contains("CURRENT_DATE"));
      assertFalse(xml.contains("SELECT *"));
    }
    for (Method method : FriendMapper.class.getDeclaredMethods()) {
      assertTrue(configuration.hasStatement(PREFIX + method.getName()), method.getName());
    }
    assertEquals(FriendMapper.class.getDeclaredMethods().length,
        configuration.getMappedStatementNames().stream()
            .filter(name -> name.startsWith(PREFIX)).count());
  }

  @Test
  void EveryStatement_BindsEveryPlaceholder_WithNamedParameters() throws Exception {
    for (Method method : FriendMapper.class.getDeclaredMethods()) {
      Object params = sampleParams(method);
      BoundSql bound = bound(method.getName(), params);
      long placeholders = bound.getSql().chars().filter(ch -> ch == '?').count();
      assertEquals(placeholders, bound.getParameterMappings().size(), method.getName());
      assertFalse(bound.getSql().contains("OR 1=1"), method.getName());
      for (ParameterMapping mapping : bound.getParameterMappings()) {
        String property = mapping.getProperty();
        boolean boundToParam = params instanceof Map<?, ?> map ? map.containsKey(property)
            : configuration.newMetaObject(params).hasGetter(property);
        assertTrue(bound.hasAdditionalParameter(property) || boundToParam,
            method.getName() + " -> " + property);
      }
    }
  }

  @Test
  void LockSearchAndInvite_BoundSqlKeepsContractShape() {
    String lock = sql("lockUser");
    assertTrue(lock.endsWith("FOR UPDATE"));
    assertEquals(List.of("userId"), properties(bound("lockUser", Map.of("userId", 7L))));
    assertEquals(List.of("userId"), properties(bound("user", Map.of("userId", 7L))));

    BoundSql search = bound("searchPlayers", Map.of("me", 7L, "pattern", "!%", "exactId", 1024L));
    String searchSql = search.getSql().replaceAll("\\s+", " ").trim();
    assertTrue(searchSql.contains("ESCAPE '!'"));
    assertTrue(searchSql.contains("LIMIT 21"));
    assertTrue(searchSql.contains("u.del_flag='0' AND u.status='0'"));
    assertFalse(searchSql.contains("!%"));
    assertEquals(List.of("me", "pattern", "exactId", "exactId", "exactId"), properties(search));

    InviteTarget row = new InviteTarget();
    row.roomId = "012345";
    row.fromUserId = 7L;
    row.toUserId = 8L;
    row.createTime = NOW;
    row.updateTime = NOW;
    BoundSql insert = bound("insertInvite", row);
    assertEquals(List.of("roomId", "fromUserId", "toUserId", "createTime", "updateTime"),
        properties(insert));
    assertFalse(insert.getSql().contains("012345"));
    assertEquals("id", configuration.getMappedStatement(PREFIX + "insertInvite")
        .getKeyProperties()[0]);
    assertEquals(List.of("roomId", "to"), properties(bound("inviteTarget",
        Map.of("roomId", "012345", "to", 8L))));
  }

  @Test
  void BatchStatements_ExpandIdsIntoPlaceholders_AndKeepInvitePredicate() {
    Map<String, Object> ids = Map.of("me", 7L, "ids", List.of(11L, 12L, 13L));
    for (String name : List.of("friendIdsAmong", "outgoingRequestIds", "incomingRequestIds")) {
      BoundSql query = bound(name, ids);
      assertTrue(query.getSql().replaceAll("\\s+", "").contains("IN(?,?,?)"), name);
      assertEquals(4, query.getParameterMappings().size(), name);
      assertEquals("me", query.getParameterMappings().get(0).getProperty(), name);
    }
    Map<String, Object> presence = Map.of("ids", List.of(11L, 12L), "since", NOW);
    for (String name : List.of("presenceInMatch", "presenceInQueue", "presenceInRoom")) {
      BoundSql query = bound(name, presence);
      assertTrue(query.getSql().replaceAll("\\s+", "").contains("IN(?,?)"), name);
      assertEquals(3, query.getParameterMappings().size(), name);
    }
    String matchSql = bound("presenceInMatch", presence).getSql().replaceAll("\\s+", " ").trim();
    assertTrue(matchSql.contains("m.status='PLAYING'"));
    assertTrue(matchSql.contains("JSON_UNQUOTE(JSON_EXTRACT(m.payload,'$.arena'))"));
    assertTrue(matchSql.contains("'MULTI'"));
    assertTrue(sql("invites").contains("r.status='WAITING'"));
    assertTrue(sql("invites").contains("JOIN sys_user"));
    assertTrue(sql("invites").contains("LIMIT 100"));
    assertEquals(List.of("me"), properties(bound("invites", Map.of("me", 7L))));
    assertEquals(List.of("me"), properties(bound("inviteCountTo", Map.of("me", 7L))));
    assertEquals(List.of("me"), properties(bound("inviteCountFrom", Map.of("me", 7L))));
  }

  @Test
  void LockInviteAndDeleteStaleInvites_KeepContractShape() {
    BoundSql lock = bound("lockInvite", Map.of("roomId", "012345", "to", 8L));
    String lockSql = lock.getSql().replaceAll("\\s+", " ").trim();
    assertTrue(lockSql.endsWith("FOR UPDATE"));
    assertTrue(lockSql.contains("FROM game_room_invite"));
    assertEquals(List.of("roomId", "to"), properties(lock));

    BoundSql stale = bound("deleteStaleInvites", Map.of("owner", 9L));
    String staleSql = stale.getSql().replaceAll("\\s+", " ").trim();
    assertTrue(staleSql.startsWith("DELETE i FROM game_room_invite i"));
    assertTrue(staleSql.contains("LEFT JOIN game_room r ON r.id=i.room_id"));
    assertTrue(staleSql.contains("i.from_user_id=?"));
    assertTrue(staleSql.contains("r.id IS NULL OR r.status <> 'WAITING'"));
    assertFalse(staleSql.contains("sys_user"));
    assertFalse(staleSql.contains("game_friend"));
    assertEquals(List.of("owner"), properties(stale));
  }

  private Object sampleParams(Method method) throws Exception {
    Parameter[] parameters = method.getParameters();
    Object[] args = new Object[parameters.length];
    for (int index = 0; index < parameters.length; index++) {
      args[index] = sampleValue(parameters[index].getType());
    }
    return new ParamNameResolver(configuration, method).getNamedParams(args);
  }

  private static Object sampleValue(Class<?> type) {
    if (type == long.class || type == Long.class) {
      return 7L;
    }
    if (type == int.class || type == Integer.class) {
      return 1;
    }
    if (type == String.class) {
      return "x' OR 1=1 --";
    }
    if (type == LocalDateTime.class) {
      return NOW;
    }
    if (List.class.isAssignableFrom(type)) {
      return List.of(1L, 2L);
    }
    if (type == InviteTarget.class) {
      InviteTarget row = new InviteTarget();
      row.id = 3L;
      row.roomId = "x' OR 1=1 --";
      row.fromUserId = 7L;
      row.toUserId = 8L;
      row.createTime = NOW;
      row.updateTime = NOW;
      return row;
    }
    throw new IllegalArgumentException("未支持的参数类型：" + type);
  }
}
