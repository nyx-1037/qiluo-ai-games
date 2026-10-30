package com.qiluo.framework.game;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** 两个协议独立路由；每次调用独占计费观察状态，不在单例中共享用户上下文。 */
@Component
public class GameModelGateway implements ModelGateway {
  private final GameModelSecurity security;

  public GameModelGateway(GameModelSecurity security) {
    this.security = security;
  }

  @Override
  public Result call(ObjectNode configuration, String credentialReference, ObjectNode context,
      Duration timeout) {
    SafeModelHttp http = new SafeModelHttp(security, timeout);
    try {
      http.validateEndpoint(configuration.path("baseUrl").asText());
      String credential = security.resolveCredential(credentialReference);
      http.remaining();
      if (context.has("_purpose")) {
        com.qiluo.common.game.AdventureModelProtocol.purpose(context);
        GameException.require("TEXT".equals(configuration.path("kind").asText()),
            GameException.MODEL, "叙事用途不支持决策模型");
      }
      Result result = switch (configuration.path("kind").asText()) {
        case "TEXT" -> context.has("_purpose")
            ? new AdventureTextClient(http).call(configuration, credential, context, timeout)
            : new LangChainTextClient(http).call(configuration, credential, context, timeout);
        case "DECISION" -> new SystemOneClient(http).call(configuration, credential, context, timeout);
        default -> throw new GameException(GameException.MODEL, "模型类型无效");
      };
      // 最终反序列化也不得使已过期的答案进入成功路径。
      http.remaining();
      Result observed = http.observed();
      return observed == null ? result : new Result(result.answer(), observed.inputTokens(),
          observed.outputTokens(), observed.actualModel(), observed.requestId());
    } catch (RuntimeException failure) {
      throw new RequestFailure(http.sent(), http.observed());
    }
  }
}
