package com.qiluo.common.game.spi;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameException;
import java.time.Duration;

/** 一次调用对应一次真实请求，禁止隐式重试和敏感日志。 */
public interface ModelGateway {
  Result call(ObjectNode configuration, String credentialReference, ObjectNode context,
      Duration timeout);

  /** 不包含思维链；未知用量使用空值，实际模型与请求标识仅取自供应商响应。 */
  record Result(ObjectNode answer, Long inputTokens, Long outputTokens, String actualModel,
      String requestId) {
    public Result(ObjectNode answer, Long inputTokens, Long outputTokens) {
      this(answer, inputTokens, outputTokens, null, null);
    }
  }

  /** 请求前拒绝不消耗额度；已发送但结果未知时仍保守计量，不附带原始异常。 */
  final class RequestFailure extends GameException {
    private final boolean sent;
    private final Result observed;

    public RequestFailure(boolean sent, Result observed) {
      super(GameException.MODEL, sent ? "模型请求或答案校验失败" : "模型请求前校验未通过");
      this.sent = sent;
      this.observed = observed;
    }

    public boolean sent() {
      return sent;
    }

    public Result observed() {
      return observed;
    }
  }
}
