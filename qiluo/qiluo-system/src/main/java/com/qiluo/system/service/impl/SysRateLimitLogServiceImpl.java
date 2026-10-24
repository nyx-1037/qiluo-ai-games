package com.qiluo.system.service.impl;

import java.util.Date;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.qiluo.system.domain.SysRateLimitLog;
import com.qiluo.system.mapper.SysRateLimitLogMapper;
import com.qiluo.system.service.ISysRateLimitLogService;

/**
 * 限流日志 服务层实现
 *
 * @author qiluo
 */
@Service
public class SysRateLimitLogServiceImpl implements ISysRateLimitLogService
{
    @Autowired
    private SysRateLimitLogMapper rateLimitLogMapper;

    @Override
    public int insertRateLimitLog(SysRateLimitLog rateLimitLog)
    {
        return rateLimitLogMapper.insertRateLimitLog(rateLimitLog);
    }

    @Override
    public List<SysRateLimitLog> selectRateLimitLogList(SysRateLimitLog rateLimitLog)
    {
        return rateLimitLogMapper.selectRateLimitLogList(rateLimitLog);
    }

    @Override
    public int cleanRateLimitLog()
    {
        return rateLimitLogMapper.cleanRateLimitLog();
    }

    @Override
    public int deleteRateLimitLogBefore(Date cutoff)
    {
        return rateLimitLogMapper.deleteRateLimitLogBefore(cutoff);
    }
}
