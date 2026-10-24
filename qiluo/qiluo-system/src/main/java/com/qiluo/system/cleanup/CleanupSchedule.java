package com.qiluo.system.cleanup;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.qiluo.system.service.IDataCleanupService;

/**
 * 数据清理定时任务：每日 04:00 对保留天数 &gt; 0 的目标自动执行清理，防止日志/流水表无限膨胀
 *
 * 需要启动类开启 @EnableScheduling；cron 如需调整，后期可平滑迁移到 sys_config 动态读取。
 *
 * @author qiluo
 */
@Component
public class CleanupSchedule
{
    private static final Logger log = LoggerFactory.getLogger(CleanupSchedule.class);

    @Autowired
    private IDataCleanupService cleanupService;

    @Scheduled(cron = "0 0 4 * * ?")
    public void dailyCleanup()
    {
        try
        {
            // keys 传 null = 执行全部目标（保留天数 <= 0 的目标自动跳过）
            Map<String, Integer> result = cleanupService.runCleanup(null);
            log.info("数据清理定时任务执行完成：{}", result);
        }
        catch (Exception e)
        {
            log.error("数据清理定时任务执行失败", e);
        }
    }
}
