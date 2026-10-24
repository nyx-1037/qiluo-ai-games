package com.qiluo.system.cleanup;

import java.util.Date;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.qiluo.common.core.cleanup.CleanupHandler;
import com.qiluo.system.mapper.SysRateLimitLogMapper;

/**
 * 限流日志清理处理器（sys_rate_limit_log，按 log_time）
 *
 * @author qiluo
 */
@Component
public class RateLimitLogCleanupHandler implements CleanupHandler
{
    @Autowired
    private SysRateLimitLogMapper rateLimitLogMapper;

    @Override
    public String getKey()
    {
        return "rateLimitLog";
    }

    @Override
    public String getTableName()
    {
        return "sys_rate_limit_log";
    }

    @Override
    public String getDescription()
    {
        return "限流日志（验证码挑战/临时封禁/黑名单拒绝事件）";
    }

    @Override
    public int getDefaultRetainDays()
    {
        return 30;
    }

    @Override
    public int cleanup(Date cutoff)
    {
        return rateLimitLogMapper.deleteRateLimitLogBefore(cutoff);
    }
}
