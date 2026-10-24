package com.qiluo.system.cleanup;

import java.util.Date;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.qiluo.common.core.cleanup.CleanupHandler;
import com.qiluo.system.mapper.SysOperLogMapper;

/**
 * 操作日志清理处理器（sys_oper_log，按 oper_time）
 *
 * @author qiluo
 */
@Component
public class OperLogCleanupHandler implements CleanupHandler
{
    @Autowired
    private SysOperLogMapper operLogMapper;

    @Override
    public String getKey()
    {
        return "operLog";
    }

    @Override
    public String getTableName()
    {
        return "sys_oper_log";
    }

    @Override
    public String getDescription()
    {
        return "系统操作日志（@Log 切面异步写入）";
    }

    @Override
    public int getDefaultRetainDays()
    {
        return 90;
    }

    @Override
    public int cleanup(Date cutoff)
    {
        return operLogMapper.deleteOperLogBefore(cutoff);
    }
}
