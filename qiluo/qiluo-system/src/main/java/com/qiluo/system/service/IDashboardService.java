package com.qiluo.system.service;

import java.util.Map;

/**
 * 首页/数据大屏统计 业务层
 *
 * @author qiluo
 */
public interface IDashboardService
{
    /**
     * 首页概览数据（登录即可见，不含后台管理敏感数据）
     *
     * @return fileStats/unreadNoticeCount
     */
    public Map<String, Object> getHomeStats(Long userId);

    /**
     * 数据大屏统计数据（需 system:screen:list 权限）
     *
     * @return loginTrend/operTypeDist/onlineCount/fileStats/userCount/roleCount/noticeCount/tableCount/tableTotalSize
     */
    public Map<String, Object> getScreenStats();
}
