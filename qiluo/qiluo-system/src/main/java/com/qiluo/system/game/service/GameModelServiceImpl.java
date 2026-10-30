package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.node;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.constant.CacheConstants;
import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.common.game.GameContracts.Agent;
import com.qiluo.common.game.GameContracts.ModelInput;
import com.qiluo.common.game.GameContracts.Quota;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.api.GameModelService;
import com.qiluo.common.game.spi.ModelSecurity;
import com.qiluo.system.game.domain.GameModelCapabilities;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRows.Usage;
import com.qiluo.system.game.mapper.GameMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 模型配置管理，不缓存密钥，不向玩家返回端点或凭证引用。 */
@Service
public class GameModelServiceImpl implements GameModelService {
  private final GameMapper mapper;
  private final ModelSecurity security;
  private final AiBillingService billing;
  private final TransactionTemplate tx;
  private final Executor executor;
  private final RedisCache cache;
  private final Clock clock;

  public GameModelServiceImpl(GameMapper mapper, ModelSecurity security, AiBillingService billing,
      TransactionTemplate tx, @Qualifier("gameAiExecutor") Executor executor, RedisCache cache,
      Clock clock) {
    this.mapper = mapper;
    this.security = security;
    this.billing = billing;
    this.tx = tx;
    this.executor = executor;
    this.cache = cache;
    this.clock = clock;
  }

  @Override
  public List<ObjectNode> models(boolean administrator) {
    List<ObjectNode> result = new ArrayList<>();
    for (Payload row : mapper.models()) {
      ObjectNode config = read(row.payload);
      if (administrator || config.path("enabled").asBoolean()) {
        result.add(projection(row, administrator));
      }
    }
    return result;
  }

  private ObjectNode projection(Payload row, boolean administrator) {
    ObjectNode config = read(row.payload).put("id", row.id).put("version", row.version);
    boolean configured = security.configured(row.credential);
    config.put("credential", configured ? "********" : "").put("configured", configured);
    if (!administrator) {
      config.put("baseUrl", "");
      // 环境变量名称也属于部署信息，始终不予回显。
      config.put("credential", "");
    }
    return config;
  }

  @Override
  public ObjectNode save(ModelInput input, boolean update) {
    require(update == (input.id != null), 400, "模型主键与操作不匹配");
    require("TEXT".equals(input.kind) == "OPENAI".equals(input.provider), 400, "模型协议不匹配");
    security.validateEndpoint(input.baseUrl);
    return tx.execute(status -> {
      Payload row = update ? mapper.model(input.id) : new Payload();
      require(row != null, 404, "模型不存在");
      if (update) {
        require(input.version != null && input.version == row.version, 409, "模型配置已更新");
      }
      ObjectNode previous = update ? read(row.payload) : object();
      ObjectNode config = GameModelCapabilities.normalize(node(input), previous);
      config.remove(List.of("id", "version", "credential", "configured"));
      boolean useDefault = config.path("defaultModel").asBoolean();
      if (useDefault) {
        require(mapper.lockModelDefaults() != null, 409, "请先执行游戏增量迁移");
      }
      String secret = input.credential;
      if ("********".equals(secret)) {
        require(update && previous.path("credentialType").asText().equals(input.credentialType),
            400, "更换凭证类型必须重新配置凭证");
      } else if (secret != null && !secret.isBlank()) {
        row.credential = security.storeCredential(input.credentialType, secret);
      } else if (!update) {
        row.credential = null;
      } else {
        require(previous.path("credentialType").asText().equals(input.credentialType),
            400, "更换凭证类型必须重新配置凭证");
      }
      row.payload = config.toString();
      if (update) {
        require(mapper.updateModel(row) == 1, 409, "模型配置冲突");
        row.version++;
      } else {
        require(mapper.insertModel(row) == 1, 409, "模型配置保存失败");
      }
      if (useDefault) {
        // 一条批量更新清除同类旧默认；既有任务仍使用已持久化的不可变快照。
        mapper.clearOtherDefaults(row.id, input.kind);
      }
      return projection(row, true);
    });
  }

  @Override
  public void delete(long id) {
    require(mapper.deleteModel(id) == 1, 404, "模型不存在");
  }

  /** 配置校验批量加载模型，不在席位循环中访问数据库。 */
  public void validateAgents(List<Agent> agents) {
    Map<Long, Payload> models = mapper.models().stream()
        .collect(Collectors.toMap(row -> row.id, Function.identity()));
    for (Agent agent : agents) {
      checkSelection(models, agent.textModelId(), "TEXT");
      checkSelection(models, agent.decisionModelId(), "DECISION");
    }
  }

  private void checkSelection(Map<Long, Payload> models, Long id, String kind) {
    if (id == null) {
      return;
    }
    Payload row = models.get(id);
    require(row != null && read(row.payload).path("enabled").asBoolean()
        && kind.equals(read(row.payload).path("kind").asText()), 400, "选择的模型未开放或类型错误");
  }

  /** 任务不可变配置快照，凭证只存引用或密文；管理员停用后的新任务不会使用旧配置。 */
  public ObjectNode snapshot(JsonNode agent, JsonNode settings) {
    Map<Long, Payload> models = mapper.models().stream()
        .collect(Collectors.toMap(row -> row.id, Function.identity()));
    ObjectNode result = object();
    for (String kind : List.of("TEXT", "DECISION")) {
      String field = kind.equals("TEXT") ? "textModelId" : "decisionModelId";
      // 只有未选择时使用管理员默认；明确选中的模型失效时不能擅自换成另一收费模型。
      Payload row = agent.hasNonNull(field) ? models.get(agent.path(field).asLong())
          : models.values().stream().filter(candidate -> {
            ObjectNode config = read(candidate.payload);
            return config.path("defaultModel").asBoolean() && config.path("enabled").asBoolean()
                && kind.equals(config.path("kind").asText());
          }).min(Comparator.comparingLong(candidate -> candidate.id)).orElse(null);
      if (row == null) {
        continue;
      }
      ObjectNode config = read(row.payload);
      if (!kind.equals(config.path("kind").asText()) || !config.path("enabled").asBoolean()
          || !security.configured(row.credential)) {
        continue;
      }
      GameModelCapabilities.applySettings(config, settings);
      config.put("id", row.id).put("version", row.version).put("credentialRef", row.credential);
      result.set(kind, config);
    }
    return result;
  }

  /** 叙事固定使用 TEXT；明确选择失效时不切换到其他付费模型。 */
  public ObjectNode adventureSnapshot(Long id) {
    ObjectNode selection = object();
    if (id != null) {
      selection.put("textModelId", id);
    }
    ObjectNode configurations = snapshot(selection, object().put("thinkingEnabled", false));
    return configurations.has("TEXT") ? (ObjectNode) configurations.get("TEXT") : null;
  }

  @Override
  public CompletableFuture<String> test(long owner, long id) {
    long started = System.nanoTime();
    Payload row = mapper.model(id);
    require(row != null && security.configured(row.credential), GameException.MODEL, "模型未配置凭证");
    ObjectNode config = read(row.payload).put("id", row.id).put("version", row.version);
    ObjectNode context = object().put("ruleVersion", "fixed-test-v1").put("summary", "请选择 A");
    context.putArray("candidates").add(object().put("id", "A").put("description", "固定连通性样例"));
    try {
      return CompletableFuture.supplyAsync(() -> {
        // 排队也计入期限，过期测试不预留、更不会在响应结束后偷偷发起请求。
        Duration remaining = Duration.ofSeconds(10).minusNanos(System.nanoTime() - started);
        require(!remaining.isNegative() && !remaining.isZero(), GameException.MODEL, "测试等待超时");
        Duration configured = Duration.ofSeconds(config.path("timeoutSeconds").asInt(10));
        billing.call(owner, null, config, row.credential, context,
            remaining.compareTo(configured) < 0 ? remaining : configured,
            answer -> require("A".equals(answer.path("actionId").asText()), GameException.MODEL,
                "模型返回不符合固定样例"));
        return "固定样例测试通过";
      }, executor);
    } catch (RejectedExecutionException rejected) {
      throw new GameException(GameException.QUEUED, "模型执行队列已满");
    }
  }

  @Override
  public List<ObjectNode> calls() {
    return mapper.calls().stream().map(row -> {
      ObjectNode result = read(row.payload).put("id", row.id);
      result.remove("usageDate");
      return result;
    }).toList();
  }

  @Override
  public ObjectNode quota(long owner) {
    ObjectNode result = billing.limits();
    Usage usage = mapper.usage(owner, LocalDate.now(clock));
    return result.put("usedCalls", usage == null ? 0 : usage.calls)
        .put("usedTokens", usage == null ? 0 : usage.tokens);
  }

  @Override
  public ObjectNode saveQuota(long owner, Quota input) {
    tx.executeWithoutResult(status -> {
      ObjectNode payload = node(input);
      payload.remove(List.of("usedCalls", "usedTokens"));
      require(mapper.updateQuota(payload.toString()) > 0, 409, "请先执行游戏增量迁移");
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          cache.deleteObject(CacheConstants.SYS_CONFIG_KEY + "sys.game.quota");
        }
      });
    });
    return quota(owner);
  }
}
