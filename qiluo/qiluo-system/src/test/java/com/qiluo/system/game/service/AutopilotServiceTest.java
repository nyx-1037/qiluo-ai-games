package com.qiluo.system.game.service;

import static com.qiluo.system.game.infrastructure.GameJson.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.Action;
import com.qiluo.common.game.GameContracts.Agent;
import com.qiluo.common.game.GameContracts.Autopilot;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameContracts.CreateMatch;
import com.qiluo.common.game.GameContracts.FirstPlayer;
import com.qiluo.common.game.GameContracts.GameType;
import com.qiluo.common.game.GameContracts.Mode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.engine.GameEngines;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 局内 AI 托管：开关快照、人类席位托管回合、接管取消与同回合限制。 */
class AutopilotServiceTest {
  GameServiceFixture f;
  Payload text;
  long host;
  long rival;
  final List<ObjectNode> contexts = new ArrayList<>();

  @BeforeEach
  void setup() {
    f = new GameServiceFixture();
    text = f.model("TEXT");
    host = agent("托管测试");
    rival = agent("对手");
  }

  long agent(String name) {
    return f.service.saveAgent(7, new Agent(null, name, "calm", "耐心", "只替玩家行动。", 3,
        text.id, null), false).path("id").asLong();
  }

  String match(GameType type, FirstPlayer first) {
    int count = type == GameType.DOUDIZHU ? 2 : 1;
    return f.service.create(7, new CreateMatch("match-" + f.ids.incrementAndGet(), type,
        Collections.nCopies(count, new Agent(rival, "对手", "spark", "活泼", "", 3, text.id, null)),
        Mode.TEXT_ONLY, first, "", false, null)).path("id").asText();
  }

  Autopilot on(long version, Long agentId) { return new Autopilot(version, true, agentId); }

  Autopilot off(long version) { return new Autopilot(version, false, null); }

  void validGateway() {
    when(f.gateway.call(any(), anyString(), any(), any())).thenAnswer(call -> {
      ObjectNode context = call.getArgument(2);
      contexts.add(context);
      return new ModelGateway.Result(object().put("actionId", "A0").put("summary", "托管决策"), 3L, 2L);
    });
  }

  /** 创建并执行一个回合任务，返回最新对局视图。 */
  ObjectNode turn(String id, long version) {
    f.service.requestAi(7, id, version);
    f.queued.get(f.queued.size() - 1).run();
    return f.service.match(7, id);
  }

  JsonNode payload(String id) { return read(f.matches.get(id).payload); }

  @Test
  void Enable_SnapshotsOwnedAgent_WithoutVersionOpponentOrReplayChange() {
    String id = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    ObjectNode view = f.service.autopilot(7, id, on(0, host));
    assertEquals(0, view.path("version").asLong());
    assertEquals(host, view.path("autopilot").path("id").asLong());
    assertEquals("托管测试", view.path("autopilot").path("name").asText());
    assertTrue(view.path("autopilot").path("enabled").asBoolean());
    // 描述与模型编号只留在服务端快照，不进入公开视图。
    assertFalse(view.toString().contains("只替玩家行动"));
    assertFalse(view.toString().contains("textModelId"));
    assertEquals("对手", payload(id).path("agentsBySeat").path(1).path("name").asText());
    assertEquals(1, payload(id).path("configVersion").asLong());
    assertEquals(1, f.moves.size(), "托管开关不写回放事件");

    // 托管不改变人类手动操作的服务端权限，手动动作不标记为托管。
    ObjectNode action = GameEngines.get("GOMOKU").legalActions(f.store.state(f.matches.get(id)), 0).get(0);
    ObjectNode moved = f.service.act(7, id, new Command("manual", 0L, new Action(action)));
    assertEquals(1, moved.path("version").asLong());
    assertEquals("HUMAN", moved.path("moves").path(0).path("source").asText());
    assertFalse(moved.path("moves").path(0).has("hosted"));
  }

  @Test
  void HostedTurn_UsesHumanSeatViewAndHostAgent_OpponentUnaffected() {
    String id = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    f.service.autopilot(7, id, on(0, host));
    validGateway();
    ObjectNode started = f.service.requestAi(7, id, 0);
    assertTrue(started.path("job").path("autopilot").asBoolean());
    assertEquals(0, started.path("job").path("seat").asInt());
    assertEquals(0, started.path("job").path("version").asLong());

    ObjectNode done = turn(id, 0);
    JsonNode move = done.path("moves").path(0);
    assertEquals(0, move.path("seat").asInt());
    assertTrue(move.path("hosted").asBoolean());
    assertEquals("TEXT_ONLY", move.path("source").asText());
    assertEquals("耐心", contexts.get(0).path("personality").asText());
    assertEquals(0, contexts.get(0).path("seat").asInt());
    assertTrue(contexts.get(0).path("autopilot").asBoolean());

    // 对手回合沿用席位自己的智能体，上下文不携带托管标记。
    assertEquals(1, done.path("state").path("turn").asInt());
    turn(id, 1);
    assertEquals("活泼", contexts.get(1).path("personality").asText());
    assertEquals(1, contexts.get(1).path("seat").asInt());
    assertFalse(contexts.get(1).has("autopilot"));
    assertFalse(f.service.match(7, id).path("moves").path(1).has("hosted"));
    assertEquals(2, f.modelService.quota(7).path("usedCalls").asInt(), "托管调用计入本人额度");
    // 回放只公开已校验的摘要，托管回合的摘要归属人类席位那一步。
    JsonNode decisions = f.service.replay(7, f.service.abandon(7, id).path("id").asText())
        .path("decisions");
    assertEquals(2, decisions.size());
    assertEquals(1, decisions.path(0).path("seq").asLong());
    assertEquals("托管决策", decisions.path(0).path("detail").path("text").path("summary").asText());
  }

  @Test
  void HostedDoudizhu_ModelOnlySeesTheHumanHand() {
    // 斗地主首个叫分者由服务端洗牌决定，反复开局直到玩家席位先叫分。
    String id = "";
    for (int attempt = 0; attempt < 50; attempt++) {
      id = match(GameType.DOUDIZHU, FirstPlayer.HUMAN);
      if (f.store.state(f.matches.get(id)).path("turn").asInt() == 0) {
        break;
      }
    }
    assertEquals(0, f.store.state(f.matches.get(id)).path("turn").asInt(), "未找到由玩家先叫分的开局");
    f.service.autopilot(7, id, on(0, host));
    validGateway();
    assertEquals(1, turn(id, 0).path("version").asLong());
    JsonNode state = contexts.get(0).path("state");
    assertEquals(17, state.path("hands").path(0).size());
    assertEquals(0, state.path("hands").path(1).size());
    assertEquals(0, state.path("hands").path(2).size());
  }

  @Test
  void Disable_CancelsInFlightHostedJob_RefundsReservation_AndAllowsImmediateTakeover() {
    String id = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    f.service.autopilot(7, id, on(0, host));
    f.service.requestAi(7, id, 0);
    assertEquals(1, f.modelService.quota(7).path("usedCalls").asInt());

    ObjectNode view = f.service.autopilot(7, id, off(0));
    assertFalse(view.path("autopilot").path("enabled").asBoolean());
    assertEquals("托管测试", view.path("autopilot").path("name").asText(), "关闭后保留代打者以便再次开启");
    assertEquals("CANCELLED", view.path("job").path("phase").asText());
    assertTrue(view.path("job").path("autopilot").asBoolean());
    assertEquals(0, view.path("version").asLong());
    assertEquals(0, f.modelService.quota(7).path("usedCalls").asInt(), "未发起的预留应退还");
    assertEquals(0, f.modelService.quota(7).path("usedTokens").asLong());

    // 已排队的迟到任务不能落子；同版本的重复请求只返回原任务，不再次创建或收费。
    f.queued.get(0).run();
    assertEquals(0, f.service.match(7, id).path("moves").size());
    assertEquals("CANCELLED", f.service.requestAi(7, id, 0).path("job").path("phase").asText());
    assertEquals(1, f.jobs.size());
    verifyNoInteractions(f.gateway);

    // 接管后玩家可以在同一版本立即手动行动；关闭状态下的人类回合不能再创建任务。
    ObjectNode action = GameEngines.get("GOMOKU").legalActions(f.store.state(f.matches.get(id)), 0).get(0);
    assertEquals(1, f.service.act(7, id,
        new Command("takeover", 0L, new Action(action))).path("version").asLong());
    turn(id, 1);
    assertEquals(2, f.service.match(7, id).path("version").asLong());
    assertEquals(409, assertThrows(GameException.class, () -> f.service.requestAi(7, id, 2)).getCode());
    assertEquals(2, f.jobs.size());
  }

  @Test
  void Disable_DuringModelCall_DiscardsLateAnswer_AndKeepsOnlyTheSentCall() {
    String id = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    f.service.autopilot(7, id, on(0, host));
    when(f.gateway.call(any(), anyString(), any(), any())).thenAnswer(call -> {
      f.service.autopilot(7, id, off(0));
      return new ModelGateway.Result(object().put("actionId", "A0").put("summary", ""), 3L, 2L);
    });
    f.service.requestAi(7, id, 0);
    f.queued.get(0).run();
    ObjectNode view = f.service.match(7, id);
    assertEquals(0, view.path("version").asLong());
    assertEquals(0, view.path("moves").size());
    assertEquals("CANCELLED", view.path("job").path("phase").asText());
    assertEquals("已关闭 AI 托管，当前托管任务取消", view.path("job").path("message").asText());
    assertEquals(1, f.modelService.quota(7).path("usedCalls").asInt(), "已发出的调用保守计量");
    assertEquals(5, f.modelService.quota(7).path("usedTokens").asLong());
    f.jobService.recoverExpired();
    assertEquals(0, f.service.match(7, id).path("version").asLong());
  }

  @Test
  void Reenable_InCancelledTurn_RejectedUntilPlayerCompletesTheTurn() {
    String id = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    f.service.autopilot(7, id, on(0, host));
    f.service.requestAi(7, id, 0);
    f.service.autopilot(7, id, off(0));
    assertEquals(409, assertThrows(GameException.class,
        () -> f.service.autopilot(7, id, on(0, null))).getCode());
    assertEquals(409, assertThrows(GameException.class,
        () -> f.service.autopilot(7, id, on(0, rival))).getCode());
    assertFalse(f.service.match(7, id).path("autopilot").path("enabled").asBoolean());

    ObjectNode action = GameEngines.get("GOMOKU").legalActions(f.store.state(f.matches.get(id)), 0).get(0);
    f.service.act(7, id, new Command("manual", 0L, new Action(action)));
    assertTrue(f.service.autopilot(7, id, on(1, null)).path("autopilot").path("enabled").asBoolean());
    assertEquals("托管测试", payload(id).path("autopilot").path("agent").path("name").asText());
  }

  @Test
  void SwitchHost_DuringHostedJob_Rejected_SameHostIsNoop_OpponentJobUnaffected() {
    String hosted = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    f.service.autopilot(7, hosted, on(0, host));
    f.service.requestAi(7, hosted, 0);
    long other = agent("替补");
    assertEquals(409, assertThrows(GameException.class,
        () -> f.service.autopilot(7, hosted, on(0, other))).getCode());
    assertEquals("托管测试", f.service.autopilot(7, hosted, on(0, host))
        .path("autopilot").path("name").asText());
    assertEquals(1, payload(hosted).path("configVersion").asLong(), "同代打者重复开启不重复写入");
    // 取消后释放本人唯一的并发名额，否则后续回合无法创建任务。
    f.service.autopilot(7, hosted, off(0));
    assertEquals(0, f.billing.active(7));

    // 对手任务在途时仍可开启托管：开关版本中性，不作废对手任务。
    String opponent = match(GameType.GOMOKU, FirstPlayer.AI);
    f.service.requestAi(7, opponent, 0);
    ObjectNode view = f.service.autopilot(7, opponent, on(0, other));
    assertEquals(0, view.path("version").asLong());
    assertEquals("QUEUED", view.path("job").path("phase").asText());
    assertFalse(view.path("job").has("autopilot"));
    assertEquals("替补", view.path("autopilot").path("name").asText());
    f.queued.get(f.queued.size() - 1).run();
    assertEquals(1, f.service.match(7, opponent).path("version").asLong());
  }

  @Test
  void Disable_KeepsOpponentJob_AndRepeatedDisableIsNoop() {
    String id = match(GameType.GOMOKU, FirstPlayer.AI);
    f.service.autopilot(7, id, on(0, host));
    f.service.requestAi(7, id, 0);
    // 关闭托管只取消托管任务，不能作废在途的对手回合或退还它的预留。
    ObjectNode view = f.service.autopilot(7, id, off(0));
    assertFalse(view.path("autopilot").path("enabled").asBoolean());
    assertEquals("QUEUED", view.path("job").path("phase").asText());
    assertEquals(1, f.modelService.quota(7).path("usedCalls").asInt());
    f.service.autopilot(7, id, off(0));
    assertEquals(1, payload(id).path("configVersion").asLong());
    assertEquals(0, f.service.autopilot(7, id, on(0, null)).path("version").asLong());
  }

  @Test
  void ForeignOwner_StaleVersion_UnknownAgentOrFinishedMatch_Rejected() {
    String id = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    assertEquals(404, assertThrows(GameException.class,
        () -> f.service.autopilot(8, id, on(0, null))).getCode());
    assertEquals(409, assertThrows(GameException.class,
        () -> f.service.autopilot(7, id, on(1, null))).getCode());
    assertEquals(404, assertThrows(GameException.class,
        () -> f.service.autopilot(7, id, on(0, 999L))).getCode());
    f.service.abandon(7, id);
    assertEquals(409, assertThrows(GameException.class,
        () -> f.service.autopilot(7, id, on(1, null))).getCode());
    assertFalse(f.service.match(7, id).hasNonNull("autopilot"));
    assertEquals(0, payload(id).path("configVersion").asLong());
  }

  @Test
  void DeletedOrEditedAgent_DoesNotChangeRunningAutopilot() {
    String id = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    f.service.autopilot(7, id, on(0, host));
    f.service.saveAgent(7, new Agent(host, "已改名", "calm", "激进", "", 5, null, null), true);
    validGateway();
    assertTrue(turn(id, 0).path("moves").path(0).path("hosted").asBoolean());
    assertEquals("耐心", contexts.get(0).path("personality").asText());

    f.service.deleteAgent(7, host);
    assertEquals(404, assertThrows(GameException.class,
        () -> f.service.autopilot(7, id, on(1, host))).getCode());
    assertEquals("托管测试", f.service.match(7, id).path("autopilot").path("name").asText());
  }

  @Test
  void NoPersonalAgent_UsesBuiltinHostAndLocalStrategy() {
    // 用户 8 没有任何个人智能体，托管回落到内置人设，并由本地策略完成。
    String id = f.service.create(8, f.create(GameType.GOMOKU, FirstPlayer.HUMAN)).path("id").asText();
    ObjectNode view = f.service.autopilot(8, id, on(0, null));
    assertEquals("七洛托管", view.path("autopilot").path("name").asText());
    assertFalse(view.path("autopilot").has("id"));
    f.service.requestAi(8, id, 0);
    f.queued.get(0).run();
    ObjectNode done = f.service.match(8, id);
    assertEquals("FALLBACK", done.path("job").path("phase").asText());
    assertTrue(done.path("moves").path(0).path("hosted").asBoolean());
    assertEquals(0, f.modelService.quota(8).path("usedCalls").asInt());
    verifyNoInteractions(f.gateway);
  }

  @Test
  void CancelledJob_FreesConcurrencySlotAndKeepsNoModelSecrets() {
    String id = match(GameType.GOMOKU, FirstPlayer.HUMAN);
    f.service.autopilot(7, id, on(0, host));
    f.service.requestAi(7, id, 0);
    f.service.autopilot(7, id, off(0));
    assertEquals(0, f.billing.active(7));
    Job job = f.jobs.values().iterator().next();
    ObjectNode saved = read(job.payload);
    assertFalse(saved.has("models"));
    assertFalse(saved.has("snapshot"));
    assertEquals("DECISION", job.kind);
    assertEquals("turn:0:0", job.requestKey);
  }
}
