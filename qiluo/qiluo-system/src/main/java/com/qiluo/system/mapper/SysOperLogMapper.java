package com.qiluo.system.mapper;

import java.util.List;
import com.qiluo.system.domain.SysOperLog;

/**
 * 操作日志 数据层
 * 
 * @author qiluo
 */
public interface SysOperLogMapper
{
    /**
     * 新增操作日志
     * 
     * @param operLog 操作日志对象
     */
    public void insertOperlog(SysOperLog operLog);

    /**
     * 查询系统操作日志集合
     * 
     * @param operLog 操作日志对象
     * @return 操作日志集合
     */
    public List<SysOperLog> selectOperLogList(SysOperLog operLog);

    /**
     * 批量删除系统操作日志
     * 
     * @param operIds 需要删除的操作日志ID
     * @return 结果
     */
    public int deleteOperLogByIds(Long[] operIds);

    /**
     * 查询操作日志详细
     *
     * @param operId 操作ID
     * @return 操作日志对象
     */
    public SysOperLog selectOperLogById(Long operId);

    /**
     * 清空操作日志
     */
    public void cleanOperLog();

    /**
     * 删除早于指定时间截点的操作日志（数据清理用）
     *
     * @param cutoff 时间截点
     * @return 删除行数
     */
    public int deleteOperLogBefore(java.util.Date cutoff);
}
