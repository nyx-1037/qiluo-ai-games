package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRows.Player;
import com.qiluo.system.game.domain.GameRows.RatingLog;
import com.qiluo.system.game.domain.GameRuleVersions;
import com.qiluo.system.game.engine.GameEngine;
import com.qiluo.system.game.engine.GameEngines;
import com.qiluo.system.game.lobby.MatchPlayers;
import com.qiluo.system.game.lobby.MatchRules;
import com.qiluo.system.game.lobby.MatchSessionService;
import com.qiluo.system.game.lobby.MatchSessionService.Presence;
import com.qiluo.system.game.mapper.GameMapper;
import com.qiluo.system.game.mapper.MatchPlayerMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** 权威快照与公开投影。写操作只能在调用方的短事务内执行。 */
@Service
public class MatchStore {
  private final GameMapper mapper;
  private final MatchPlayerMapper players;
  private final MatchSessionService sessions;
  private final MatchRules rules;
  private final Clock clock;

  public MatchStore(GameMapper mapper, MatchPlayerMapper players, MatchSessionService sessions,
      MatchRules rules, Clock clock) {
    this.mapper = mapper;
    this.players = players;
    this.sessions = sessions;
    this.rules = rules;
    this.clock = clock;
  }

  public Match owned(long owner, String id, boolean lock) {
    Match row = lock ? mapper.lockMatch(owner, id) : mapper.match(owner, id);
    require(row != null, 404, "对局不存在或无权访问");
    return row;
  }

  /** 参与者访问闸口：owner 或参与者；非成员一律 404，不泄露对局是否存在。 */
  public Match lockedFor(long userId, String id) {
    return gate(userId, id, true);
  }

  public Match readableFor(long userId, String id) {
    return gate(userId, id, false);
  }

  private Match gate(long userId, String id, boolean lock) {
    Match row = lock ? mapper.lockMatchById(id) : mapper.matchById(id);
    require(row != null && seatOf(row, userId) >= 0, 404, "对局不存在或无权访问");
    return row;
  }

  /** 请求者席位（0 基）；SOLO 只在 owner 时返回 humanSeat，MULTI 从 payload.humans 取。 */
  public int seatOf(Match row, long userId) {
    ObjectNode payload = read(row.payload);
    if (!MatchPlayers.multi(payload)) {
      return row.userId == userId ? payload.path("humanSeat").asInt() : -1;
    }
    for (MatchPlayers.Human human : MatchPlayers.humans(payload)) {
      if (human.userId() == userId) {
        return human.seat();
      }
    }
    return -1;
  }

  /** 对局模式；旧存档没有 arena 字段一律按 SOLO 处理，永不自动超时。 */
  public static String arena(Match row) {
    return read(row.payload).path("arena").asText("SOLO");
  }

  public void active(Match row, long expected) {
    require(row.version == expected, 409, "对局已更新，请同步最新状态");
    require("PLAYING".equals(row.status), 409, "对局已经结束");
  }

  public ObjectNode state(Match row) {
    ObjectNode state = (ObjectNode) read(row.payload).get("state");
    // 仅兼容本次发行前缺少版本字段的开发存档，不替换已明确记录的其他规则版本。
    if (!state.hasNonNull("ruleVersion")) {
      state.put("ruleVersion", GameRuleVersions.current(row.gameType));
    }
    return state;
  }

  public boolean humanTurn(Match row) {
    ObjectNode payload = read(row.payload);
    return payload.path("humanSeat").asInt() == payload.path("state").path("turn").asInt();
  }

  /** 2 参重载保持既有 owner 语义，供单人路径与旧调用点使用。 */
  public ObjectNode view(Match row, Job job) {
    if ("ADVENTURE".equals(row.gameType)) {
      return AdventureStore.view(row, job, clock);
    }
    ObjectNode payload = read(row.payload);
    int seat = MatchPlayers.multi(payload) ? seatOf(row, row.userId)
        : payload.path("humanSeat").asInt();
    return view(row, seat, job);
  }

  /** 3 参投影：所有席位相关字段都按请求者席位输出，绝不携带 userId。 */
  public ObjectNode view(Match row, int seat, Job job) {
    if ("ADVENTURE".equals(row.gameType)) {
      return AdventureStore.view(row, job, clock);
    }
    ObjectNode payload = read(row.payload);
    boolean multi = MatchPlayers.multi(payload);
    ObjectNode current = state(row);
    GameEngine engine = GameEngines.get(row.gameType);
    ObjectNode result = object().put("id", row.id).put("gameType", row.gameType)
        .put("status", row.status).put("version", row.version)
        .put("ruleVersion", current.path("ruleVersion").asText())
        .put("canConfigure", "PLAYING".equals(row.status) && engine.canConfigure(current))
        .put("createdAt", row.createTime.toString()).put("updatedAt", row.updateTime.toString());
    for (String key : List.of("humanSeat", "seats", "mode", "reasoningEffort", "thinkingEnabled",
        "result", "moves")) {
      if (payload.has(key)) {
        result.set(key, payload.get(key).deepCopy());
      }
    }
    if (!result.has("humanSeat")) {
      // 多人局没有单一人类席位；保留该键给既有棋盘组件当“我的席位”。
      result.put("humanSeat", seat);
    }
    result.set("state", engine.view(current, seat));
    result.set("autopilot", autopilot(payload.path("autopilot")));
    // 多人局不创建 AI 任务，job 恒为 null。
    if (job != null && !multi) {
      require(job.userId == row.userId && row.id.equals(job.matchId), 404, "任务不属于当前对局");
      ObjectNode details = read(job.payload);
      long elapsed = Duration.between(job.createTime,
          isActive(job) ? LocalDateTime.now(clock) : job.updateTime).toMillis();
      ObjectNode visible = object().put("id", job.id).put("phase", job.phase)
          .put("source", details.path("source").asText(""))
          .put("message", details.path("message").asText("等待处理"))
          .put("startedAt", job.createTime.toString()).put("elapsedMs", Math.max(0, elapsed))
          .put("version", job.version).put("seat", job.seat);
      if (hosted(job)) {
        visible.put("autopilot", true);
      }
      result.set("job", visible);
    }
    augment(result, row, payload, current, seat, multi);
    return result;
  }

  /** 多人视图增量：席位控制状态、在场与结算结果；所有键都按 02 §3.4 固定出现。 */
  private void augment(ObjectNode result, Match row, ObjectNode payload, ObjectNode current, int seat,
      boolean multi) {
    int turn = current.path("turn").asInt(-1);
    int turnSeconds = multi ? rules.turnSeconds(row.gameType) : 0;
    int offlineSeconds = multi ? rules.offlineSeconds() : 0;
    Set<Integer> system = multi ? MatchPlayers.systemSeats(payload) : Set.of();
    Map<Long, Presence> presence = multi ? sessions.presence(row.id) : Map.of();
    Map<Integer, Boolean> offline = new HashMap<>();
    Map<Integer, Long> seenAt = new HashMap<>();
    if (multi) {
      long now = clock.millis();
      for (MatchPlayers.Human human : MatchPlayers.humans(payload)) {
        Presence saved = presence.get(human.userId());
        if (saved != null) {
          seenAt.put(human.seat(), saved.seenAt());
          offline.put(human.seat(), now - saved.seenAt() > offlineSeconds * 1000L);
        }
      }
    }
    int humanCount = MatchPlayers.humans(payload).size();
    boolean turnHuman = MatchPlayers.humanSeat(payload, turn);
    boolean turnStale = multi && offline.getOrDefault(turn, false);
    boolean turnTimeout = multi && turnSeconds > 0 && turn >= 0 && !turnStale
        && !row.updateTime.plusSeconds(turnSeconds).isAfter(LocalDateTime.now(clock));
    // 与 GameServiceImpl.aiTurn 的写入门槛一致：离线即代管只适用于 ≥3 人局；
    // 2 人局与 1 人练习房的离线席位仍等待（或直接判负/作废），不累计回合超时。
    boolean turnOffline = multi && humanCount >= 3 && turnStale;
    boolean turnAutomated = multi
        ? !turnHuman || system.contains(turn) || turnOffline || turnTimeout
        : turn != payload.path("humanSeat").asInt()
            || payload.path("autopilot").path("enabled").asBoolean();
    result.put("arena", multi ? "MULTI" : "SOLO");
    result.put("mySeat", seat);
    result.put("turnAutomated", turnAutomated);
    if (multi && turnSeconds > 0) {
      result.put("turnDeadline", row.updateTime.plusSeconds(turnSeconds).toString());
      long remaining = Duration.between(LocalDateTime.now(clock),
          row.updateTime.plusSeconds(turnSeconds)).toMillis();
      result.put("turnRemainingMs", "PLAYING".equals(row.status) ? Math.max(0, remaining) : 0L);
    } else {
      result.putNull("turnDeadline");
      result.putNull("turnRemainingMs");
    }
    // 只公开请求者自己的累计超时与代走步数；其他席位的计数不出服务端。
    if (multi) {
      result.put("timeoutCount", MatchPlayers.timeouts(payload, seat));
      result.put("timeoutLimit", MatchPlayers.TIMEOUT_LIMIT);
      result.put("hostedSteps", hostedSteps(payload, seat));
    } else {
      result.putNull("timeoutCount");
      result.putNull("timeoutLimit");
      result.putNull("hostedSteps");
    }
    result.put("offlineSeconds", offlineSeconds);
    result.put("turnSeconds", turnSeconds);
    result.set("seats", seats(payload, seat, multi, humanCount, system, offline, seenAt));
    outcome(result, row, payload, seat, multi);
  }

  /** 请求者席位被系统代走的步数（`moves[].hosted`）；只统计最近保留的事件窗口。 */
  private static int hostedSteps(ObjectNode payload, int seat) {
    int count = 0;
    for (JsonNode move : payload.path("moves")) {
      if (move.path("seat").asInt(-1) == seat && move.path("hosted").asBoolean()) {
        count++;
      }
    }
    return count;
  }

  private ArrayNode seats(ObjectNode payload, int seat, boolean multi, int humans,
      Set<Integer> system, Map<Integer, Boolean> offline, Map<Integer, Long> seenAt) {
    ArrayNode visible = JsonNodeFactory.instance.arrayNode();
    for (JsonNode node : payload.path("seats")) {
      ObjectNode copy = node.deepCopy();
      int index = copy.path("seat").asInt(-1);
      boolean human = copy.path("human").asBoolean();
      // 2 人局没有“系统代管”：对方离线会直接判负结束，只有 ≥3 人局才转代管。
      boolean hosted = multi && human && (system.contains(index)
          || humans >= 3 && offline.getOrDefault(index, false));
      String control;
      if (!human) {
        control = "AI";
      } else if (hosted) {
        control = "SYSTEM";
      } else if (multi ? index == seat : index == payload.path("humanSeat").asInt()) {
        control = "SELF";
      } else {
        control = "HUMAN";
      }
      copy.put("control", control);
      copy.put("hosted", hosted);
      if (multi && seenAt.containsKey(index)) {
        copy.put("online", !offline.getOrDefault(index, false));
        if (offline.getOrDefault(index, false)) {
          copy.put("offlineSince", seenAt.get(index));
        } else {
          copy.putNull("offlineSince");
        }
      } else {
        copy.putNull("online");
        copy.putNull("offlineSince");
      }
      visible.add(copy);
    }
    return visible;
  }

  private void outcome(ObjectNode result, Match row, ObjectNode payload, int seat, boolean multi) {
    String myOutcome = null;
    String endReason = null;
    String unrated = null;
    Boolean rated = null;
    Integer delta = null;
    Integer after = null;
    boolean done = !"PLAYING".equals(row.status);
    if (multi && done) {
      long userId = 0;
      for (MatchPlayers.Human human : MatchPlayers.humans(payload)) {
        if (human.seat() == seat) {
          userId = human.userId();
        }
      }
      Player player = userId > 0 ? players.player(row.id, userId) : null;
      if (player != null) {
        myOutcome = player.outcome;
        endReason = player.endReason;
        rated = player.rated;
        delta = player.ratingDelta;
      }
      RatingLog log = userId > 0 ? players.log(row.id, userId) : null;
      if (log != null) {
        after = log.ratingAfter;
        if (!log.scored) {
          unrated = log.unscoredReason;
        }
      }
    } else if (!multi && done) {
      myOutcome = payload.path("outcome").asText(null);
      endReason = payload.path("endReason").asText(null);
      rated = false;
      unrated = payload.path("unratedReason").asText("SINGLE_HUMAN");
    }
    if (myOutcome == null) {
      result.putNull("myOutcome");
    } else {
      result.put("myOutcome", myOutcome);
    }
    if (endReason == null) {
      result.putNull("endReason");
    } else {
      result.put("endReason", endReason);
    }
    if (rated == null) {
      result.putNull("rated");
    } else {
      result.put("rated", rated);
    }
    if (delta == null) {
      result.putNull("ratingDelta");
    } else {
      result.put("ratingDelta", delta);
    }
    if (after == null) {
      result.putNull("ratingAfter");
    } else {
      result.put("ratingAfter", after);
    }
    if (unrated == null) {
      result.putNull("unratedReason");
    } else {
      result.put("unratedReason", unrated);
    }
  }

  /** 托管任务代替人类席位行动；只认任务载荷里的显式标记，不按席位猜测。 */
  public static boolean hosted(Job job) {
    return job != null && "DECISION".equals(job.kind) && read(job.payload).path("autopilot").asBoolean();
  }

  /** 视图只公开人设，代打智能体的模型编号与描述留在服务端快照。 */
  private static ObjectNode autopilot(JsonNode saved) {
    if (!saved.isObject()) {
      return null;
    }
    ObjectNode visible = object().put("enabled", saved.path("enabled").asBoolean());
    JsonNode agent = saved.path("agent");
    for (String key : List.of("id", "name", "avatar", "personality")) {
      if (agent.hasNonNull(key)) {
        visible.set(key, agent.get(key).deepCopy());
      }
    }
    return visible;
  }

  public static boolean isActive(Job job) {
    return job != null && List.of("QUEUED", "ANALYZING", "DECIDING").contains(job.phase);
  }

  /** 事件持有实际随机结果和完整快照；仅公开动作进入进行中的视图。 */
  public void apply(Match row, int seat, ObjectNode action, String command, String source,
      ObjectNode diagnostics) {
    GameEngine engine = GameEngines.get(row.gameType);
    ObjectNode before = state(row);
    String ruleVersion = before.path("ruleVersion").asText();
    require(GameRuleVersions.current(row.gameType).equals(ruleVersion), 409, "当前规则版本不支持续局");
    // 全不叫等引擎重新初始化路径也必须沿用开局规则版本。
    ObjectNode next = engine.apply(before, seat, action).put("ruleVersion", ruleVersion);
    ObjectNode payload = read(row.payload);
    payload.set("state", next);
    payload.put("moveCount", payload.path("moveCount").asLong() + 1);
    ObjectNode move = object().put("seq", row.version + 1).put("seat", seat)
        .put("text", publicText(action, next, source)).put("source", source)
        .put("createdAt", LocalDateTime.now(clock).toString());
    // 非玩家来源落在真人席位上只可能是代打（托管 / 系统代管 / 超时代走）。
    if (MatchPlayers.humanSeat(payload, seat) && !"HUMAN".equals(source)) {
      move.put("hosted", true);
    }
    move.set("action", publicAction(row.gameType, action).deepCopy());
    ArrayNode recent = payload.withArray("moves");
    recent.add(move);
    if (recent.size() > 100) {
      recent.remove(0);
    }
    if (next.path("finished").asBoolean()) {
      row.status = "FINISHED";
      int winner = next.path("winner").asInt(-1);
      payload.put("result", winner < 0 ? "平局" : "席位 " + (winner + 1) + " 获胜");
    }
    save(row, payload, command, diagnostics);
  }

  public void save(Match row, ObjectNode payload, String command, ObjectNode diagnostics) {
    row.updateTime = LocalDateTime.now(clock);
    row.payload = payload.toString();
    require(mapper.casMatch(row) == 1, 409, "对局版本冲突");
    row.version++;
    snapshot(row, command, diagnostics);
  }

  /** 版本中性保存：不递增 version，也不写回放事件，避免作废在途任务或污染回放帧。 */
  public void touch(Match row, ObjectNode payload) {
    row.payload = payload.toString();
    require(mapper.touchMatch(row) == 1, 409, "对局版本冲突");
  }

  /** 终局后的版本中性保存：结算字段写在最后一帧之后，不产生第二帧回放事件。 */
  public void touchFinished(Match row, ObjectNode payload) {
    row.payload = payload.toString();
    require(mapper.touchFinishedMatch(row) == 1, 409, "对局版本冲突");
  }

  public void snapshot(Match row, String command, ObjectNode diagnostics) {
    Payload event = new Payload();
    event.matchId = row.id;
    event.seq = row.version;
    event.commandId = command;
    event.createTime = row.updateTime;
    ObjectNode payload = read(row.payload);
    ObjectNode saved = object().put("seq", row.version).put("commandId", command)
        .put("status", row.status).put("ruleVersion", state(row).path("ruleVersion").asText())
        .put("configVersion", payload.path("configVersion").asLong())
        .put("moveCount", payload.path("moveCount").asLong());
    saved.set("state", state(row));
    // 配置只来自对局偏好，不含任务中的凭证明文、密文或模型请求上下文。
    ObjectNode configuration = saved.putObject("configuration");
    for (String key : List.of("mode", "reasoningEffort", "thinkingEnabled", "agentsBySeat")) {
      if (payload.has(key)) {
        configuration.set(key, payload.get(key).deepCopy());
      }
    }
    JsonNode moves = payload.path("moves");
    JsonNode last = moves.path(moves.size() - 1);
    boolean actionEvent = row.version > 0 && last.path("seq").asLong(-1) == row.version;
    saved.put("eventType", row.version == 0 ? "INITIAL" : actionEvent ? "ACTION"
        : "ABANDONED".equals(row.status) ? "ABANDON"
        : "FINISHED".equals(row.status) ? "FINISH" : "SETTINGS");
    if (actionEvent) {
      saved.set("move", last.deepCopy());
      if ("ROLL".equals(last.path("action").path("type").asText())) {
        saved.putObject("randomEvent").put("dice", state(row).path("dice").asInt());
      }
      if ("MONOPOLY".equals(row.gameType)) {
        JsonNode visible = GameEngines.get(row.gameType)
            .view(state(row), payload.path("humanSeat").asInt()).path("monopoly");
        saved.set("effects", visible.path("effects").deepCopy());
        if ("ESTATE_ROLL".equals(last.path("action").path("type").asText())) {
          saved.putObject("randomEvent").set("diceValues", visible.path("dice").deepCopy());
        }
      }
    }
    if (diagnostics != null) {
      saved.set("decision", diagnostics.deepCopy());
    }
    event.payload = saved.toString();
    require(mapper.insertMove(event) == 1, 409, "动作事件保存失败");
  }

  /** 回放固定请求者席位视角；非参与者已在 readableFor 处 404。 */
  public ObjectNode replay(Match row, int seat) {
    require(!"PLAYING".equals(row.status), 409, "对局结束后才能回放");
    ObjectNode result = object();
    result.set("match", view(row, seat, null));
    ArrayNode frames = result.putArray("frames");
    ArrayNode decisions = result.putArray("decisions");
    ArrayNode events = result.putArray("events");
    GameEngine engine = GameEngines.get(row.gameType);
    for (Payload move : mapper.moves(row.id)) {
      ObjectNode saved = read(move.payload);
      // 回放只读取已保存随机结果；也不泄露随机种子和非本人手牌。
      frames.add(engine.view((ObjectNode) saved.get("state"), seat));
      ObjectNode event = events.addObject().put("seq", move.seq);
      for (String field : List.of("eventType", "ruleVersion", "configVersion", "move", "randomEvent", "effects")) {
        if (saved.has(field)) {
          event.set(field, saved.get(field).deepCopy());
        }
      }
      if (saved.has("decision")) {
        decisions.add(object().put("seq", move.seq).set("detail", saved.get("decision")));
      }
    }
    return result;
  }

  /** 狼人杀夜间动作的目标与药水选择属于私有信息，公开动作列表与回放事件都只保留动作类型。 */
  private static ObjectNode publicAction(String gameType, ObjectNode action) {
    if ("WEREWOLF".equals(gameType) && "WEREWOLF_NIGHT".equals(action.path("type").asText())) {
      return object().put("type", "WEREWOLF_NIGHT");
    }
    return action;
  }

  private String publicText(ObjectNode action, ObjectNode next, String source) {
    String prefix = "SYSTEM".equals(source) ? "系统代管 · "
        : "TIMEOUT".equals(source) ? "超时由系统代走 · " : "";
    return prefix + switch (action.path("type").asText()) {
      case "PLACE" -> "落子（" + (action.path("row").asInt() + 1) + "，"
          + (action.path("col").asInt() + 1) + "）";
      case "BID" -> "叫分 " + action.path("score").asInt();
      case "PLAY" -> "出牌 " + action.path("cards").size() + " 张";
      case "PASS" -> "不出";
      case "ROLL" -> "掷骰 " + next.path("dice").asInt();
      case "MOVE" -> "移动飞机 " + (action.path("piece").asInt() + 1);
      case "XIANGQI_MOVE" -> next.path("xiangqi").path("notation").asText("象棋走子");
      case "XIANGQI_RESIGN" -> "认输";
      case "GO_PLACE", "GO_PASS", "GO_RESIGN" -> next.path("go").path("notation").asText("围棋");
      case "CHECKERS_MOVE" -> next.path("checkers").path("notation").asText("跳棋走子");
      // 夜间行动只公开发生了一次行动，目标与药水结果必须保密。
      case "WEREWOLF_NIGHT" -> "夜晚行动（内容保密）";
      case "WEREWOLF_SPEAK" -> "发言";
      case "WEREWOLF_VOTE" -> "投票给 " + (action.path("targetSeat").asInt() + 1) + " 号";
      case "ESTATE_ROLL" -> "掷骰 " + next.path("monopoly").path("dice").path(0).asInt()
          + " + " + next.path("monopoly").path("dice").path(1).asInt();
      case "BUY_PROPERTY" -> "购买地产";
      case "DECLINE_PURCHASE" -> "暂不购买，进入拍卖";
      case "AUCTION_BID" -> "竞拍出价 "
          + java.math.BigDecimal.valueOf(action.path("amount").asLong(), 2).stripTrailingZeros().toPlainString();
      case "AUCTION_WITHDRAW" -> "退出本场竞拍";
      case "REQUEST_BUILD" -> "申请建造";
      case "FINISH_BUILD_REQUESTS" -> "提交建造意向";
      case "SELL_BUILDING" -> "出售一层建筑";
      case "SELL_GROUP" -> "整组出售建筑";
      case "MORTGAGE" -> "抵押地产";
      case "REDEEM" -> "赎回地产";
      case "TRANSFER_MORTGAGE_CHOICE" -> action.path("redeem").asBoolean() ? "接收并赎回抵押地产" : "接收并保留抵押";
      case "PROPOSE_TRADE" -> "提出资产交易";
      case "COUNTER_TRADE" -> "提出交易还价";
      case "ACCEPT_TRADE" -> "接受资产交易";
      case "REJECT_TRADE" -> "拒绝资产交易";
      case "PAY_JAIL" -> "缴纳出狱费用";
      case "USE_JAIL_CARD" -> "使用出狱卡";
      case "FINISH_MANAGEMENT" -> "结束资产管理";
      case "DECLARE_BANKRUPTCY" -> "无力偿债，进行破产清算";
      default -> throw new IllegalArgumentException("未知动作");
    };
  }
}
