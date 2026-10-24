package com.qiluo.system.service;

import java.util.Date;
import java.util.List;
import com.qiluo.system.domain.SysRateLimitLog;

/**
 * 限流日志 服务层
 *
 * @author qiluo
 */
public interface ISysRateLimitLogService
{
    /**
     * 新增限流日志
     *
     * @param rateLimitLog 限流日志
     * @return 结果
     */
    public int insertRateLimitLog(SysRateLimitLog rateLimitLog);

    /**
     * 查询限流日志列表
     *
     * @param rateLimitLog 查询条件
     * @return 限流日志集合
     */
    public List<SysRateLimitLog> selectRateLimitLogList(SysRateLimitLog rateLimitLog);

    /**
     * 清空限流日志
     *
     * @return 结果
     */
    public int cleanRateLimitLog();

    /**
     * 删除早于时间截点的限流日志（数据清理）
     *
     * @param cutoff 时间截点
     * @return 删除行数
     */
    public int deleteRateLimitLogBefore(Date cutoff);
}
