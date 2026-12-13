package com.qiluo.system.game.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRows.Player;
import com.qiluo.system.game.domain.GameRows.RatingLog;
import com.qiluo.system.game.domain.GameRows.Stats;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.reflection.ParamNameResolver;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 直接解析生产 MyBatis 映射和绑定 SQL，不用内存 Mapper 自证，也不连接数据库。 */
class GameMapperContractTest {
  private static final String RESOURCE = "mapper/game/GameMapper.xml";
  private static final String PLAYER_RESOURCE = "mapper/game/MatchPlayerMapper.xml";
  private static final String PREFIX = GameMapper.class.getName() + ".";
  private static final String PLAYER_PREFIX = MatchPlayerMapper.class.getName() + ".";
  private Configuration configuration;

  @BeforeEach
  void setup() throws Exception {
    configuration = new Configuration();
    configuration.setMapUnderscoreToCamelCase(true);
    parse(RESOURCE);
    parse(PLAYER_RESOURCE);
  }

  private void parse(String resource) throws Exception {
    try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
      assertNotNull(input);
      new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments()).parse();
    }
  }

  private BoundSql bound(String name, Object parameters) {
    return configuration.getMappedStatement(PREFIX + name).getBoundSql(parameters);
  }

  private BoundSql boundPlayer(String name, Object parameters) {
    return configuration.getMappedStatement(PLAYER_PREFIX + name).getBoundSql(parameters);
  }

  private String sql(String name) {
    return bound(name, Map.of()).getSql().replaceAll("\\s+", " ").trim();
  }

  private String playerSql(String name) {
    return boundPlayer(name, Map.of()).getSql().replaceAll("\\s+", " ").trim();
  }

  private List<String> properties(BoundSql bound) {
    return bound.getParameterMappings().stream().map(ParameterMapping::getProperty).toList();
  }

  @Test
  void Adventure_ContentAndPurposeQueries_BindOwnerAndCursor() {
    BoundSql content = bound("adventureContent", Map.of("owner", 7L, "matchId", "m",
        "afterSeq", -1L, "limit", 21));
    assertTrue(content.getSql().contains("JOIN game_match"));
    assertTrue(content.getSql().contains("m.user_id=?"));
    assertTrue(content.getSql().contains("m.game_type='ADVENTURE'"));
    assertEquals(List.of("owner", "matchId", "afterSeq", "limit"), properties(content));
    assertTrue(sql("requestJob").contains("m.user_id=j.user_id"));
    assertEquals(List.of("owner", "matchId", "kind", "requestKey"),
        properties(bound("requestJob", Map.of())));
    assertTrue(properties(bound("insertJob", Map.of())).containsAll(List.of("seat", "kind", "requestKey")));
    assertEquals(Integer.class, configuration.getResultMap(PREFIX + "job").getResultMappings().stream()
        .filter(mapping -> "seat".equals(mapping.getColumn())).findFirst().orElseThrow().getJavaType());
    assertTrue(sql("cleanupAdventureContent").contains("NOT EXISTS"));
    assertTrue(sql("cleanupAdventureContent").contains("('FINISHED','ABANDONED')"));
  }

  @Test
  void Parse_AllMethods_ResolveStatementsWithoutDynamicIdentifiers() throws Exception {
    for (Method method : GameMapper.class.getDeclaredMethods()) {
      assertTrue(configuration.hasStatement(PREFIX + method.getName()), method.getName());
      assertFalse(sql(method.getName()).contains("${"));
    }
    try (InputStream input = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
      String xml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
      assertFalse(xml.contains("${"));
      assertFalse(xml.contains("NOW()"), "时间不能受数据库会话时区影响");
      assertFalse(xml.contains("CURRENT_DATE"));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"agents", "matches", "match", "lockMatch", "created", "deleteAgent"})
  void ReadOrDelete_PlayerResources_BindsOwner(String statement) {
    BoundSql query = bound(statement, Map.of("owner", 7L, "id", "x' OR 1=1 --", "command", "c"));
    assertTrue(query.getSql().contains("user_id=?"));
    assertTrue(properties(query).contains("owner"));
    assertFalse(query.getSql().contains("OR 1=1"));
  }

  @Test
  void CasMatch_CurrentVersionAndOwner_ConditionsAreAllBound() {
    Match match = new Match();
    match.id = "x' OR 1=1 --";
    match.userId = 7;
    match.version = 9;
    BoundSql query = bound("casMatch", match);
    assertTrue(query.getSql().contains("version=version+1"));
    assertTrue(query.getSql().contains("WHERE id=? AND user_id=? AND version=? AND status='PLAYING'"));
    assertEquals(List.of("status", "payload", "updateTime", "id", "userId", "version"),
        properties(query));
    assertFalse(query.getSql().contains(match.id));
  }

  @Test
  void TouchMatch_NeutralWrite_KeepsVersionAndUpdateTime() {
    Match match = new Match();
    match.id = "x' OR 1=1 --";
    match.userId = 7;
    match.version = 9;
    BoundSql query = bound("touchMatch", match);
    assertTrue(query.getSql().contains(
        "SET payload=? WHERE id=? AND user_id=? AND version=? AND status='PLAYING'"));
    assertEquals(List.of("payload", "id", "userId", "version"), properties(query));
    assertFalse(query.getSql().contains("version+1"));
    assertFalse(query.getSql().contains("update_time"));
    assertFalse(query.getSql().contains(match.id));
  }

  @Test
  void AdjustUsage_NegativeSettlement_PreventsUnderflowAndBindsDate() throws Exception {
    Method method = GameMapper.class.getMethod("adjustUsage", long.class, LocalDate.class,
        long.class, long.class);
    Object params = new ParamNameResolver(configuration, method)
        .getNamedParams(new Object[] {7L, LocalDate.of(2026, 1, 1), -1L, -200L});
    BoundSql query = bound("adjustUsage", params);
    assertEquals(-1L, configuration.newMetaObject(params).getValue("calls"));
    assertEquals(-200L, configuration.newMetaObject(params).getValue("tokens"));
    assertTrue(query.getSql().contains("AND calls+? >= 0 AND tokens+? >= 0"));
    assertEquals(List.of("calls", "tokens", "owner", "date", "calls", "tokens"),
        properties(query));
    assertTrue(sql("lockUsage").endsWith("FOR UPDATE"));
    assertTrue(sql("lockOwner").contains("FROM sys_user WHERE user_id=?"));
    assertTrue(sql("lockOwner").endsWith("FOR UPDATE"));
  }

  @Test
  void Job_ClaimAndRecovery_UseUtcAndActiveStates() {
    String claim = sql("claimJob");
    assertTrue(claim.contains("phase='QUEUED' AND lease_until > UTC_TIMESTAMP()"));
    assertTrue(sql("expiredJob").contains("lease_until <= UTC_TIMESTAMP()"));
    assertTrue(sql("expiredJob").endsWith("LIMIT 1"));
    for (String phase : List.of("QUEUED", "ANALYZING", "DECIDING")) {
      assertTrue(sql("activeJobs").contains(phase));
      assertTrue(sql("updateJob").contains(phase));
      assertTrue(sql("expiredJob").contains(phase));
    }
    assertTrue(sql("activeTests").contains("user_id=? AND match_id IS NULL"));
    assertTrue(sql("activeTests").contains("'PENDING'"));
  }

  @Test
  void UpdateCall_Settlement_IsPendingOnlyAndOwnerBound() {
    Payload call = new Payload();
    BoundSql query = bound("updateCall", call);
    assertEquals(List.of("payload", "id", "userId"), properties(query));
    assertTrue(query.getSql().contains("WHERE id=? AND user_id=?"));
    assertTrue(query.getSql().contains("JSON_EXTRACT(payload,'$.status'))='PENDING'"));
    assertTrue(sql("recentCalls").contains("<> 'REJECTED'"));
  }

  @Test
  void Cleanup_FinishedOnly_ProtectsActiveJobsAndCurrentDay() {
    for (String statement : List.of("cleanupMoves", "cleanupMatches")) {
      String cleanup = sql(statement);
      assertTrue(cleanup.contains("('FINISHED','ABANDONED')"));
      assertTrue(cleanup.contains("NOT EXISTS"));
      assertTrue(cleanup.contains("'QUEUED','ANALYZING','DECIDING'"));
      assertEquals(List.of("cutoff"), properties(bound(statement, Map.of())));
    }
    assertTrue(sql("cleanupJobs").contains("phase NOT IN"));
    assertTrue(sql("cleanupCalls").contains("c.create_time < UTC_DATE()"));
    assertTrue(sql("cleanupCalls").contains("NOT EXISTS"));
    assertFalse(configuration.getMappedStatementNames().stream()
        .anyMatch(name -> name.contains("cleanupUsage")), "不得清除当日额度账本");
  }

  @Test
  void InsertEvent_CommandAndSequence_BindsSnapshotAndGeneratedId() {
    BoundSql query = bound("insertMove", new Payload());
    assertEquals(List.of("matchId", "seq", "commandId", "payload", "createTime"),
        properties(query));
    assertEquals("id", configuration.getMappedStatement(PREFIX + "insertMove")
        .getKeyProperties()[0]);
    assertEquals("leaseUntil", configuration.getResultMap(PREFIX + "job").getResultMappings()
        .stream().filter(mapping -> "lease_until".equals(mapping.getColumn()))
        .findFirst().orElseThrow().getProperty());
  }

  @Test
  void NewStatements_HaveNoNowOrCurrentDate() throws Exception {
    for (String resource : List.of(RESOURCE, PLAYER_RESOURCE)) {
      try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
        String xml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        assertFalse(xml.contains("${"), resource);
        assertFalse(xml.contains("NOW()"), resource);
        assertFalse(xml.contains("CURRENT_DATE"), resource);
      }
    }
  }

  @Test
  void ExpiredMatches_OnlyArenaRows_AndAllParametersBound() {
    BoundSql query = bound("expiredMatches", Map.of());
    assertTrue(query.getSql().contains("status='PLAYING'"));
    assertTrue(query.getSql().contains("JSON_UNQUOTE(JSON_EXTRACT(payload,'$.arena'))"));
    // 1 真人 + AI 补位的联机练习房与单人局共用 soloCutoff，不参与全员离线作废。
    assertTrue(query.getSql().contains("JSON_LENGTH(JSON_EXTRACT(payload,'$.humans'))"));
    assertEquals(List.of("soloCutoff", "soloCutoff", "soloCutoff", "soloCutoff", "multiCutoff",
        "limit"), properties(query));
    assertTrue(query.getSql().contains("update_time < ?"));
  }

  @Test
  void TouchFinished_IsVersionNeutral_AndTerminalOnly() {
    Match match = new Match();
    match.id = "m";
    match.userId = 7;
    match.version = 3;
    BoundSql query = bound("touchFinishedMatch", match);
    assertTrue(query.getSql().contains("status IN ('FINISHED','ABANDONED')"));
    assertFalse(query.getSql().contains("version+1"));
    assertFalse(query.getSql().contains("update_time"));
    assertEquals(List.of("payload", "id", "userId", "version"), properties(query));
  }

  @Test
  void MatchById_DoesNotFilterOwner_ButStillBindsId() {
    BoundSql query = bound("lockMatchById", Map.of("id", "x' OR 1=1 --"));
    assertTrue(query.getSql().endsWith("FOR UPDATE"));
    assertEquals(List.of("id"), properties(query));
    assertFalse(query.getSql().contains("OR 1=1"));
    assertFalse(sql("matchById").contains("user_id"));
  }

  @Test
  void PlayerStatements_MapExplicitlyAndBindEveryParameter() {
    Player player = new Player();
    player.outcome = "WIN";
    assertEquals(List.of("outcome", "endReason", "rated", "ratingDelta", "leftEarly", "matchId",
        "userId"), properties(boundPlayer("updatePlayerOutcome", player)));
    Stats stats = new Stats();
    assertTrue(properties(boundPlayer("upsertStats", stats)).containsAll(List.of("rating",
        "peakRating", "ratedPlayed", "ratedWins", "ratedLosses", "ratedDraws", "aiPlayed",
        "aiWins", "aiLosses", "aiDraws", "aiUnfinished", "streak", "bestStreak", "gameType",
        "userId")));
    RatingLog log = new RatingLog();
    assertTrue(properties(boundPlayer("insertRatingLog", log)).containsAll(List.of("matchId",
        "userId", "gameType", "scored", "unscoredReason", "side", "outcome", "endReason",
        "ratingBefore", "delta", "ratingAfter", "leftEarly", "rule", "pairDetail")));
    assertTrue(configuration.getResultMap(PLAYER_PREFIX + "stats").getResultMappings().stream()
        .anyMatch(mapping -> "game_type".equals(mapping.getColumn())
            && "gameType".equals(mapping.getProperty())));
    assertTrue(configuration.getResultMap(PLAYER_PREFIX + "stats").getResultMappings().stream()
        .anyMatch(mapping -> "user_id".equals(mapping.getColumn())
            && "userId".equals(mapping.getProperty())));
  }

  @Test
  void ParticipantAndPairStatements_UseUtcAndUniqueKeys() {
    assertTrue(playerSql("liveCount").contains("m.status='PLAYING'"));
    assertTrue(playerSql("ensureStats").contains("ON DUPLICATE KEY UPDATE"));
    assertTrue(playerSql("ensureStats").contains("UTC_TIMESTAMP()"));
    assertTrue(playerSql("pairCount").contains("DATE(UTC_TIMESTAMP())"));
    assertTrue(playerSql("bumpPair").contains("ON DUPLICATE KEY UPDATE cnt=cnt+1"));
    assertTrue(playerSql("bumpPair").contains("DATE(UTC_TIMESTAMP())"));
    assertEquals(List.of("gameType", "userLow", "userHigh"),
        properties(boundPlayer("pairCount", Map.of())));
    assertEquals(List.of("gameType", "userLow", "userHigh"),
        properties(boundPlayer("bumpPair", Map.of())));
  }

  @Test
  void RoomDelete_AndCleanupPlayers_AreMatchScoped() {
    assertEquals(List.of("matchId"), properties(boundPlayer("deleteRoomByMatch", Map.of())));
    assertEquals(List.of("matchId"), properties(boundPlayer("deleteRoomMembersByMatch", Map.of())));
    String cleanup = playerSql("cleanupMatchPlayers");
    assertTrue(cleanup.contains("('FINISHED','ABANDONED')"));
    assertTrue(cleanup.contains("NOT EXISTS"));
    assertTrue(cleanup.contains("'QUEUED','ANALYZING','DECIDING'"));
    assertEquals(List.of("cutoff"), properties(boundPlayer("cleanupMatchPlayers", Map.of())));
  }

  @Test
  void PlayerMapper_AllMethods_ResolveStatements() {
    for (java.lang.reflect.Method method : MatchPlayerMapper.class.getDeclaredMethods()) {
      assertTrue(configuration.hasStatement(PLAYER_PREFIX + method.getName()), method.getName());
      assertFalse(playerSql(method.getName()).contains("${"));
    }
  }
}
