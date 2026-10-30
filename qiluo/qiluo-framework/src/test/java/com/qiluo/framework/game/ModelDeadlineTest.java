package com.qiluo.framework.game;

import static com.qiluo.system.game.infrastructure.GameJson.object;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import com.qiluo.common.game.GameException;
import com.qiluo.common.game.spi.ModelGateway;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 验证总期限覆盖发送之前的阻塞，超时后即使 DNS 完成也不会发送请求。 */
class ModelDeadlineTest {
  @Test
  void Call_BlockedDns_ReturnsByDeadlineAndNeverSendsLate() throws Exception {
    AtomicInteger hits = new AtomicInteger();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      hits.incrementAndGet();
      exchange.sendResponseHeaders(500, -1);
      exchange.close();
    });
    server.start();
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch finished = new CountDownLatch(1);
    try {
      String origin = "http://127.0.0.1:" + server.getAddress().getPort();
      GameModelSecurity security = spy(new GameModelSecurity(origin, origin, name -> null));
      doAnswer(call -> {
        try {
          // 模拟系统解析不响应中断；此任务只有校验职责，没有发送请求的能力。
          boolean waiting = true;
          while (waiting) {
            try {
              waiting = !release.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
              // 专门模拟不可取消的系统解析，测试结束由 release 显式释放。
            }
          }
          call.callRealMethod();
          return null;
        } finally {
          finished.countDown();
        }
      }).when(security).validateEndpoint(anyString());
      GameModelGateway gateway = new GameModelGateway(security);
      var failure = assertTimeout(Duration.ofSeconds(2), () -> assertThrows(
          ModelGateway.RequestFailure.class, () -> gateway.call(
              object().put("baseUrl", origin).put("kind", "TEXT"), null, object(),
              Duration.ofMillis(150))));
      assertFalse(failure.sent());
      release.countDown();
      assertTrue(finished.await(3, TimeUnit.SECONDS));
      assertEquals(0, hits.get());
    } finally {
      release.countDown();
      server.stop(0);
    }
  }

  @Test
  void Post_PreparationAlreadyExpired_RejectsWithoutTransport() throws Exception {
    SafeModelHttp http = new SafeModelHttp(new GameModelSecurity("", "", name -> null),
        Duration.ofMillis(1));
    Thread.sleep(10);
    assertThrows(GameException.class, () -> http.post("https://invalid.example/v1",
        Map.of(), "{}", Duration.ofSeconds(30)));
    assertFalse(http.sent());
  }

  @Test
  void Executor_FullQueue_RejectsInsteadOfCallerRuns() throws Exception {
    var executor = new GameAiConfiguration().gameAiExecutor(1, 1);
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger calls = new AtomicInteger();
    try {
      executor.execute(() -> {
        entered.countDown();
        try {
          release.await();
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
        }
      });
      assertTrue(entered.await(2, TimeUnit.SECONDS));
      executor.execute(calls::incrementAndGet);
      assertThrows(RejectedExecutionException.class, () -> executor.execute(calls::incrementAndGet));
      assertEquals(0, calls.get());
      assertEquals(1, executor.getQueue().size());
    } finally {
      release.countDown();
      executor.shutdown();
      assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS));
    }
    assertEquals(1, calls.get());
  }
}
