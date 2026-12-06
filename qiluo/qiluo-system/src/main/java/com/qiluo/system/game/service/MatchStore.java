package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRuleVersions;
import com.qiluo.system.game.engine.GameEngine;
import com.qiluo.system.game.engine.GameEngines;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;

/** 权威快照与公开投影。写操作只能在调用方的短事务内执行。 */
@Service
public class MatchStore {
  private final GameMapper mapper;
  private final Clock clock;

  public MatchStore(GameMapper mapper, Clock clock) {
    this.mapper = mapper;
    this.clock = clock;
  }

  public Match owned(long owner, String id, boolean lock) {
    Match row = lock ? mapper.lockMatch(owner, id) : mapper.match(owner, id);
    require(row != null, 404, "对局不存在或无权访问");
    return row;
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

  public ObjectNode view(Match row, Job job) {
    if ("ADVENTURE".equals(row.gameType)) {
      return AdventureStore.view(row, job, clock);
    }
    ObjectNode payload = read(row.payload);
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
    result.set("state", engine.view(current, payload.path("humanSeat").asInt()));
    if (job != null) {
      require(job.userId == row.userId && row.id.equals(job.matchId), 404, "任务不属于当前对局");
      ObjectNode details = read(job.payload);
      long elapsed = Duration.between(job.createTime,
          isActive(job) ? LocalDateTime.now(clock) : job.updateTime).toMillis();
      result.set("job", object().put("id", job.id).put("phase", job.phase)
          .put("source", details.path("source").asText(""))
          .put("message", details.path("message").asText("等待处理"))
          .put("startedAt", job.createTime.toString()).put("elapsedMs", Math.max(0, elapsed)));
    }
    return result;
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
        .put("text", publicText(action, next)).put("source", source)
        .put("createdAt", LocalDateTime.now(clock).toString());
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
        : "ABANDONED".equals(row.status) ? "ABANDON" : "SETTINGS");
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

  public ObjectNode replay(Match row) {
    require(!"PLAYING".equals(row.status), 409, "对局结束后才能回放");
    ObjectNode result = object();
    result.set("match", view(row, null));
    ArrayNode frames = result.putArray("frames");
    ArrayNode decisions = result.putArray("decisions");
    ArrayNode events = result.putArray("events");
    int human = read(row.payload).path("humanSeat").asInt();
    GameEngine engine = GameEngines.get(row.gameType);
    for (Payload move : mapper.moves(row.id)) {
      ObjectNode saved = read(move.payload);
      // 回放只读取已保存随机结果；也不泄露随机种子和非本人手牌。
      frames.add(engine.view((ObjectNode) saved.get("state"), human));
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

  private String publicText(ObjectNode action, ObjectNode next) {    return switch (action.path("type").asText()) {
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
