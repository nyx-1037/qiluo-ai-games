package com.qiluo.system.cleanup;

import java.util.Date;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.qiluo.common.core.cleanup.CleanupHandler;
import com.qiluo.system.mapper.SysLogininforMapper;

/**
 * 登录日志清理处理器（sys_logininfor，按 login_time）
 *
 * @author qiluo
 */
@Component
public class LogininforCleanupHandler implements CleanupHandler
{
    @Autowired
    private SysLogininforMapper logininforMapper;

    @Override
    public String getKey()
    {
        return "logininfor";
    }

    @Override
    public String getTableName()
    {
        return "sys_logininfor";
    }

    @Override
    public String getDescription()
    {
        return "系统登录日志（登录/登出/注册全量记录）";
    }

    @Override
    public int getDefaultRetainDays()
    {
        return 90;
    }

    @Override
    public int cleanup(Date cutoff)
    {
        return logininforMapper.deleteLogininforBefore(cutoff);
    }
}
