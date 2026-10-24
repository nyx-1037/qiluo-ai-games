package com.qiluo.system.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * 首页/数据大屏统计 数据层
 *
 * @author qiluo
 */
public interface DashboardMapper
{
    /**
     * 按日统计成功登录次数，窗口为【今天 - daysBack 天，今天】（无数据日由 Java 侧补0）
     *
     * @param daysBack 回溯天数（不含当天偏移，13 即近14天）
     * @return [{date: yyyy-MM-dd, count: n}]
     */
    public List<Map<String, Object>> selectLoginTrend(@Param("daysBack") int daysBack);

    /**
     * 近30天操作日志按业务类型分组统计
     *
     * @return [{businessType: n, value: n}]
     */
    public List<Map<String, Object>> selectOperTypeDist();

    /**
     * 文件按存储类型分组统计
     *
     * @return [{fileType: xxx, count: n, totalSize: n}]
     */
    public List<Map<String, Object>> selectFileStats();

    /**
     * 系统用户总数
     *
     * @return 结果
     */
    public int selectUserCount();

    /**
     * 角色总数
     *
     * @return 结果
     */
    public int selectRoleCount();

    /**
     * 公告总数
     *
     * @return 结果
     */
    public int selectNoticeCount();
}
