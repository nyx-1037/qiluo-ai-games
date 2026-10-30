package com.qiluo.system.game.infrastructure;

import com.qiluo.common.core.cleanup.CleanupHandler;
import com.qiluo.system.game.mapper.GameMapper;
import java.util.Date;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionTemplate;

/** 完成对局与模型账单接入既有清理 SPI，保留活跃任务和当日额度。 */
@Configuration
public class GameCleanupConfiguration {
  @Bean
  public CleanupHandler gameMatchCleanup(GameMapper mapper, TransactionTemplate tx) {
    return new CleanupHandler() {
      @Override
      public String getKey() { return "gameMatch"; }
      @Override
      public String getTableName() { return "game_match"; }
      @Override
      public String getDescription() { return "已完成或放弃的游戏对局及回放"; }
      @Override
      public int getDefaultRetainDays() { return 90; }
      @Override
      public int cleanup(Date cutoff) {
        return tx.execute(status -> {
          mapper.cleanupAdventureContent(cutoff);
          mapper.cleanupMoves(cutoff);
          mapper.cleanupJobs(cutoff);
          return mapper.cleanupMatches(cutoff);
        });
      }
    };
  }

  @Bean
  public CleanupHandler gameCallCleanup(GameMapper mapper) {
    return new CleanupHandler() {
      @Override
      public String getKey() { return "gameAiCall"; }
      @Override
      public String getTableName() { return "game_ai_call"; }
      @Override
      public String getDescription() { return "脱敏模型调用记录"; }
      @Override
      public int getDefaultRetainDays() { return 30; }
      @Override
      public int cleanup(Date cutoff) { return mapper.cleanupCalls(cutoff); }
    };
  }
}
