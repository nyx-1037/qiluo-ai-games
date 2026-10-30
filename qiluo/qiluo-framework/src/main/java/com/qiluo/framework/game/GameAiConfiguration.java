package com.qiluo.framework.game;

import java.time.Clock;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 独立有界模型线程池，不占用日志调度器，不在请求线程推理。 */
@Configuration
@EnableScheduling
public class GameAiConfiguration {
  @Bean
  public Clock gameClock() {
    return Clock.systemUTC();
  }

  @Bean
  public TransactionTemplate gameTransactionTemplate(PlatformTransactionManager manager) {
    TransactionTemplate template = new TransactionTemplate(manager);
    template.setTimeout(5);
    return template;
  }

  @Bean(name = "gameAiExecutor", destroyMethod = "shutdown")
  public ThreadPoolExecutor gameAiExecutor(@Value("${game.ai.concurrency:8}") int concurrency,
      @Value("${game.ai.queue-capacity:32}") int capacity) {
    if (concurrency < 1 || concurrency > 32 || capacity < 1 || capacity > 256) {
      throw new IllegalArgumentException("游戏执行器配置越界");
    }
    AtomicInteger index = new AtomicInteger();
    return new ThreadPoolExecutor(concurrency, concurrency, 60, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(capacity), runnable -> {
          Thread thread = new Thread(runnable, "game-ai-" + index.incrementAndGet());
          thread.setDaemon(true);
          return thread;
        }, new ThreadPoolExecutor.AbortPolicy());
  }
}
