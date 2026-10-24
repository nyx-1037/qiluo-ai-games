package com.qiluo.system.service.impl;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.qiluo.common.constant.CacheConstants;
import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.system.mapper.DashboardMapper;
import com.qiluo.system.mapper.SysCleanupMapper;
import com.qiluo.system.mapper.SysNoticeReadMapper;
import com.qiluo.system.service.IDashboardService;

/**
 * 首页/数据大屏统计 业务层处理
 *
 * @author qiluo
 */
@Service
public class DashboardServiceImpl implements IDashboardService
{
    /** 业务类型名称映射（下标即 business_type） */
    private static final String[] OPER_TYPE_NAMES = { "其它", "新增", "修改", "删除", "授权", "导出", "导入", "强退", "生成代码", "清空数据" };

    /** 登录趋势统计天数 */
    private static final int TREND_DAYS = 14;

    @Autowired
    private DashboardMapper dashboardMapper;

    @Autowired
    private SysCleanupMapper cleanupMapper;

    @Autowired
    private SysNoticeReadMapper noticeReadMapper;

    @Autowired
    private RedisCache redisCache;

    @Override
    public Map<String, Object> getHomeStats(Long userId)
    {
        Map<String, Object> data = new HashMap<>();
        data.put("fileStats", dashboardMapper.selectFileStats());
        data.put("unreadNoticeCount", noticeReadMapper.countUnread(userId));
        return data;
    }

    @Override
    public Map<String, Object> getScreenStats()
    {
        Map<String, Object> data = new HashMap<>();
        data.put("loginTrend", buildLoginTrend());
        data.put("operTypeDist", buildOperTypeDist());
        data.put("onlineCount", countOnline());
        data.put("fileStats", dashboardMapper.selectFileStats());
        data.put("userCount", dashboardMapper.selectUserCount());
        data.put("roleCount", dashboardMapper.selectRoleCount());
        data.put("noticeCount", dashboardMapper.selectNoticeCount());
        data.putAll(buildTableSummary());
        return data;
    }

    /**
     * 近14天登录趋势：SQL 按日聚合 + Java 侧无数据日补0
     */
    private List<Map<String, Object>> buildLoginTrend()
    {
        List<Map<String, Object>> rows = dashboardMapper.selectLoginTrend(TREND_DAYS - 1);
        Map<String, Object> countByDate = new HashMap<>();
        for (Map<String, Object> row : rows)
        {
            countByDate.put(String.valueOf(row.get("date")), row.get("count"));
        }
        List<Map<String, Object>> trend = new ArrayList<>();
        LocalDate today = LocalDate.now();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        for (int i = TREND_DAYS - 1; i >= 0; i--)
        {
            Map<String, Object> item = new HashMap<>();
            String date = today.minusDays(i).format(formatter);
            item.put("date", date);
            item.put("count", countByDate.getOrDefault(date, 0));
            trend.add(item);
        }
        return trend;
    }

    /**
     * 近30天操作类型分布：分组结果映射业务类型名称
     */
    private List<Map<String, Object>> buildOperTypeDist()
    {
        List<Map<String, Object>> rows = dashboardMapper.selectOperTypeDist();
        List<Map<String, Object>> dist = new ArrayList<>();
        for (Map<String, Object> row : rows)
        {
            Map<String, Object> item = new HashMap<>();
            int type = ((Number) row.get("businessType")).intValue();
            item.put("name", type >= 0 && type < OPER_TYPE_NAMES.length ? OPER_TYPE_NAMES[type] : "未知");
            item.put("value", row.get("value"));
            dist.add(item);
        }
        return dist;
    }

    /**
     * 在线用户数：Redis login_tokens:* 键数量
     */
    private int countOnline()
    {
        Collection<String> keys = redisCache.keys(CacheConstants.LOGIN_TOKEN_KEY + "*");
        return keys == null ? 0 : keys.size();
    }

    /**
     * 库表体量汇总：复用数据清理的 information_schema 查询，聚合表数量与总大小
     */
    private Map<String, Object> buildTableSummary()
    {
        long totalSize = 0;
        int tableCount = 0;
        for (Map<String, Object> table : cleanupMapper.selectTableList())
        {
            tableCount++;
            Object size = table.get("totalSize");
            if (size instanceof Number number)
            {
                totalSize += number.longValue();
            }
        }
        Map<String, Object> summary = new HashMap<>();
        summary.put("tableCount", tableCount);
        summary.put("tableTotalSize", totalSize);
        return summary;
    }
}
