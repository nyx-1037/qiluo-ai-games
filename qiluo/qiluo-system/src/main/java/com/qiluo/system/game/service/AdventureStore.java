package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRuleVersions;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;

/** 冒险专用状态、事件及正文提交。所有写入由应用层短事务包围，无服务循环依赖。 */
@Service
public class AdventureStore {
  private final GameMapper mapper;
  private final Clock clock;

  public AdventureStore(GameMapper mapper, Clock clock) {
    this.mapper = mapper;
    this.clock = clock;
  }

  /** 先 owner 再类型校验，不向调用者泄露其他用户的资源类型。 */
  public Match owned(long owner, String id, boolean lock) {
    Match row = lock ? mapper.lockMatch(owner, id) : mapper.match(owner, id);
    require(row != null, 404, "冒险不存在或无权访问");
    require("ADVENTURE".equals(row.gameType), 409, "请使用对应游戏接口");
    return row;
  }

  public ObjectNode state(Match row) {
    return (ObjectNode) read(row.payload).path("state");
  }

  public void active(Match row, long version) {
    require(row.version == version && "PLAYING".equals(row.status), 409, "冒险已更新或结束");
    require(GameRuleVersions.current("ADVENTURE").equals(read(row.payload).path("ruleVersion").asText()),
        409, "冒险规则版本不支持续局");
  }

  /** 初始记录与首正文同事务落地；生成中的开局可没有正文。 */
  public void insert(Match row, ObjectNode state, ObjectNode content) {
    ObjectNode payload = object().put("ruleVersion", GameRuleVersions.current("ADVENTURE"));
    payload.set("state", state);
    attach(row, payload, content);
    row.payload = payload.toString();
    require(mapper.insertMatch(row) == 1, 409, "冒险保存失败");
    event(row, "@initial");
    if (content != null) {
      persistContent(row, payload.path("latestContent"));
    }
  }

  /** 与棋类相同的 owner/version/PLAYING CAS，独立写事件而不调用棋类引擎。 */
  public void save(Match row, ObjectNode state, String command, ObjectNode content) {
    ObjectNode payload = read(row.payload);
    payload.set("state", state);
    row.updateTime = LocalDateTime.now(clock);
    if ("FINISHED".equals(state.path("phase").asText()) && "PLAYING".equals(row.status)) {
      row.status = "FINISHED";
    }
    long expected = row.version;
    row.version++;
    attach(row, payload, content);
    row.version = expected;
    row.payload = payload.toString();
    require(mapper.casMatch(row) == 1, 409, "冒险版本冲突");
    row.version++;
    event(row, command);
    if (content != null) {
      persistContent(row, payload.path("latestContent"));
    }
  }

  private void attach(Match row, ObjectNode payload, ObjectNode content) {
    if (content != null) {
      require(List.of("BUILTIN", "MODEL").contains(content.path("source").asText())
          && content.path("text").asText().length() <= 3000, 400, "正文无效");
      ObjectNode saved = content.deepCopy().put("seq", row.version)
          .put("createdAt", row.updateTime.toString());
      payload.set("latestContent", saved);
      payload.put("contentSeq", row.version);
    }
  }

  private void persistContent(Match row, JsonNode content) {
    Payload body = new Payload();
    body.matchId = row.id;
    body.seq = row.version;
    body.payload = content.toString();
    body.createTime = row.updateTime;
    require(mapper.insertAdventureContent(body) == 1, 409, "冒险正文保存冲突");
  }

  /** 快照不含正文和原始请求，只有有界状态及正文游标。 */
  private void event(Match row, String command) {
    ObjectNode payload = read(row.payload);
    ObjectNode snapshot = state(row).deepCopy();
    snapshot.remove(List.of("_narration", "_generatedChoices"));
    Payload event = new Payload();
    event.matchId = row.id;
    event.seq = row.version;
    event.commandId = command;
    event.createTime = row.updateTime;
    ObjectNode saved = object().put("seq", row.version).put("status", row.status)
        .put("ruleVersion", GameRuleVersions.current("ADVENTURE"))
        .put("contentSeq", payload.path("contentSeq").asLong(-1));
    saved.set("state", snapshot);
    event.payload = saved.toString();
    require(mapper.insertMove(event) == 1, 409, "冒险事件保存冲突");
  }

  /** 有界游标查询只加载 limit 条与下一页探针，不假装所有正文已加载。 */
  public ObjectNode content(long owner, String id, long afterSeq, int limit) {
    require(afterSeq >= -1 && limit >= 1 && limit <= 50, 400, "正文分页参数无效");
    owned(owner, id, false);
    List<Payload> rows = mapper.adventureContent(owner, id, afterSeq, limit + 1);
    ObjectNode page = object().put("hasMore", rows.size() > limit);
    var items = page.putArray("items");
    long next = afterSeq;
    for (Payload row : rows.subList(0, Math.min(rows.size(), limit))) {
      items.add(fields(read(row.payload), "seq", "chapter", "title", "text", "source", "createdAt"));
      next = row.seq;
    }
    return page.put("nextSeq", next);
  }

  /** 可由 MatchStore 静态调用；逐层白名单，不依赖 AdventureService 或任务服务。 */
  public static ObjectNode view(Match row, Job job, Clock clock) {
    ObjectNode payload = read(row.payload);
    ObjectNode state = (ObjectNode) payload.path("state");
    ObjectNode result = object().put("id", row.id).put("gameType", "ADVENTURE")
        .put("ruleVersion", payload.path("ruleVersion").asText())
        .put("status", row.status).put("version", row.version)
        .put("createdAt", row.createTime.toString()).put("updatedAt", row.updateTime.toString());
    for (String key : List.of("title", "scriptId", "useModel", "textModelId", "phase", "chapter",
        "chapterCount", "sceneIndex", "goal", "message", "result")) {
      if (state.has(key)) {
        result.set(key, state.get(key).deepCopy());
      }
    }
    result.set("world", fields(state.path("world"), "name", "genre", "role", "lore", "exclusions"));
    result.set("hero", fields(state.path("hero"), "name", "role", "health", "maxHealth", "focus", "maxFocus"));
    projectArray(result, state, "inventory", "id", "name", "quantity");
    projectArray(result, state, "locations", "id", "name", "visited");
    projectArray(result, state, "relationships", "id", "name", "trust");
    projectArray(result, state, "choices", "id", "label", "hint", "kind");
    var clues = result.putArray("clues");
    state.path("clues").forEach(clue -> clues.add(clue.asText()));
    result.putNull("latestContent");
    if (payload.hasNonNull("latestContent")) {
      result.set("latestContent", fields(payload.path("latestContent"), "seq", "chapter", "title", "text", "source", "createdAt"));
    }
    result.putNull("job");
    if (job != null) {
      require(job.userId == row.userId && row.id.equals(job.matchId) && "NARRATIVE".equals(job.kind),
          404, "任务不属于当前冒险");
      ObjectNode details = read(job.payload);
      long elapsed = Duration.between(job.createTime,
          MatchStore.isActive(job) ? LocalDateTime.now(clock) : job.updateTime).toMillis();
      result.set("job", object().put("id", job.id).put("phase", job.phase)
          .put("source", details.path("source").asText(""))
          .put("message", details.path("message").asText("等待处理"))
          .put("startedAt", job.createTime.toString()).put("elapsedMs", Math.max(0, elapsed)));
    }
    return result;
  }

  private static ObjectNode fields(JsonNode source, String... names) {
    ObjectNode result = object();
    for (String name : names) {
      if (source.has(name)) {
        result.set(name, source.get(name).deepCopy());
      }
    }
    return result;
  }

  private static void projectArray(ObjectNode target, JsonNode source, String key, String... fields) {
    var array = target.putArray(key);
    for (JsonNode entry : source.path(key)) {
      array.add(fields(entry, fields));
    }
  }
}
