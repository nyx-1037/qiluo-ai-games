package com.qiluo.framework.game;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.JsonNode;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.ChainElement;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.Timeout;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** 单请求传输与单调时钟期限，准备、DNS、连接和读取共用预算，禁止隐式重试。 */
public final class SafeModelHttp {
  private static final int MAX_RESPONSE = 1024 * 1024;
  private static final ScheduledThreadPoolExecutor DEADLINES = deadlines();
  // 系统 DNS 可能不响应中断，必须限制工作线程和等待队列；这些任务绝不执行模型请求。
  private static final ThreadPoolExecutor DNS = new ThreadPoolExecutor(4, 4, 30,
      TimeUnit.SECONDS, new ArrayBlockingQueue<>(16), task -> {
        Thread thread = new Thread(task, "game-model-dns");
        thread.setDaemon(true);
        return thread;
      }, new ThreadPoolExecutor.AbortPolicy());
  private final GameModelSecurity security;
  private final long started = System.nanoTime();
  private long budgetNanos;
  private boolean sent;
  private ModelGateway.Result observed;

  public SafeModelHttp(GameModelSecurity security) {
    this(security, Duration.ofSeconds(50));
  }

  public SafeModelHttp(GameModelSecurity security, Duration timeout) {
    this.security = security;
    this.budgetNanos = Math.min(Duration.ofSeconds(50).toNanos(), timeout.toNanos());
  }

  private static ScheduledThreadPoolExecutor deadlines() {
    ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, task -> {
      Thread thread = new Thread(task, "game-model-deadlines");
      thread.setDaemon(true);
      return thread;
    });
    executor.setRemoveOnCancelPolicy(true);
    return executor;
  }

  public Duration remaining() {
    long left = budgetNanos - (System.nanoTime() - started);
    require(left > 0 && !Thread.currentThread().isInterrupted(), GameException.MODEL,
        "模型请求总期限已到");
    return Duration.ofNanos(left);
  }

  /** 初次白名单及 DNS 检查也受剩余期限约束，超时后不允许迟发请求。 */
  public void validateEndpoint(String endpoint) {
    boundedDns(() -> {
      security.validateEndpoint(endpoint);
      return null;
    });
  }

  private <T> T boundedDns(Callable<T> lookup) {
    Future<T> future = null;
    try {
      remaining();
      future = DNS.submit(lookup);
      return future.get(remaining().toNanos(), TimeUnit.NANOSECONDS);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new GameException(GameException.MODEL, "模型地址解析已取消");
    } catch (Exception failed) {
      throw new GameException(GameException.MODEL, "模型地址不可用、解析超时或队列已满");
    } finally {
      if (future != null) {
        future.cancel(true);
        DNS.remove((Runnable) future);
      }
    }
  }

  public boolean sent() {
    return sent;
  }

  public ModelGateway.Result observed() {
    return observed;
  }

  public String post(String endpoint, Map<String, List<String>> headers, String body,
      Duration timeout) {
    budgetNanos = Math.min(budgetNanos, timeout.toNanos());
    require(!sent, GameException.MODEL, "禁止隐式重复请求");
    validateEndpoint(endpoint);
    String host = URI.create(endpoint).getHost();
    boolean privateAllowed = security.privateAllowed(endpoint);
    DnsResolver resolver = new DnsResolver() {
      @Override
      public InetAddress[] resolve(String target) {
        require(host.equalsIgnoreCase(target), GameException.MODEL, "禁止跨源连接");
        return boundedDns(() -> security.resolve(target, privateAllowed));
      }

      @Override
      public String resolveCanonicalHostname(String target) {
        return target;
      }
    };
    long millis = Math.max(1, remaining().toMillis());
    var manager = PoolingHttpClientConnectionManagerBuilder.create().setDnsResolver(resolver)
        .setMaxConnTotal(1).setMaxConnPerRoute(1)
        .setDefaultConnectionConfig(ConnectionConfig.custom()
            .setConnectTimeout(Timeout.ofMilliseconds(Math.min(5000, millis)))
            .setSocketTimeout(Timeout.ofMilliseconds(millis)).build()).build();
    try (var client = HttpClients.custom().setConnectionManager(manager)
        .disableRedirectHandling().disableAutomaticRetries().disableCookieManagement()
        .addExecInterceptorBefore(ChainElement.MAIN_TRANSPORT.name(), "game-request-meter",
            (request, scope, chain) -> {
              // 连接成功仍需重查期限；禁止 DNS 或 SDK 准备过期之后发送付费请求。
              remaining();
              // 此后连接中断无法证明供应商未处理，必须保留估算账单。
              sent = true;
              return chain.proceed(request, scope);
            }).build()) {
      var deadline = DEADLINES.schedule(() -> client.close(CloseMode.IMMEDIATE),
          remaining().toNanos(), TimeUnit.NANOSECONDS);
      try {
        var factory = new HttpComponentsClientHttpRequestFactory(client);
        factory.setConnectionRequestTimeout(Duration.ofMillis(millis));
        factory.setReadTimeout(Duration.ofMillis(millis));
        return RestClient.builder().requestFactory(factory).build().method(HttpMethod.POST)
            .uri(endpoint).headers(values -> headers.forEach(values::put)).body(body)
            .exchange((request, response) -> {
              require(response.getStatusCode().is2xxSuccessful(), GameException.MODEL,
                  "模型服务返回失败状态");
              byte[] bytes = response.getBody().readNBytes(MAX_RESPONSE + 1);
              require(bytes.length <= MAX_RESPONSE, GameException.MODEL, "模型响应超出大小限制");
              String content = new String(bytes, StandardCharsets.UTF_8);
              // 先保存计量，迟到答案或非法答案都不能抹去实际 usage。
              JsonNode raw = read(content);
              JsonNode usage = raw.path("usage");
              boolean text = raw.has("choices");
              observed = new ModelGateway.Result(object(),
                  tokens(usage.path(text ? "prompt_tokens" : "input_tokens")),
                  tokens(usage.path(text ? "completion_tokens" : "output_tokens")),
                  identifier(raw.path("model")),
                  identifier(raw.path(text ? "id" : "request_id")));
              remaining();
              return content;
            });
      } finally {
        deadline.cancel(false);
      }
    } catch (Exception failed) {
      // 网络异常可能携带端点或响应正文，不允许原异常穿透日志边界。
      throw new GameException(GameException.MODEL, "模型网络请求失败或超时");
    }
  }

  private static Long tokens(JsonNode value) {
    return value.isIntegralNumber() && value.canConvertToLong() && value.asLong() >= 0
        && value.asLong() < 1000000000L ? value.asLong() : null;
  }

  private static String identifier(JsonNode value) {
    String text = value.asText("");
    return value.isTextual() && text.matches("[a-zA-Z0-9._:/@-]{1,200}") ? text : null;
  }
}
