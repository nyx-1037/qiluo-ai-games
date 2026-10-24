package com.qiluo.system.service;

import java.util.List;
import java.util.Map;

/**
 * 数据清理 服务层（库表体量统计 + 清理目标编排）
 *
 * 扩展方式：业务模块实现 com.qiluo.common.core.cleanup.CleanupHandler 并注册为 Bean，
 * 自动纳入本服务的目标清单与执行范围，无需改动任何既有代码。
 *
 * @author qiluo
 */
public interface IDataCleanupService
{
    /**
     * 查询当前库全部数据表体量（行数为 InnoDB 估算值，大小为字节）
     *
     * @return tableName/tableComment/tableRows/dataLength/indexLength/totalSize
     */
    public List<Map<String, Object>> selectTableList();

    /**
     * 查询已注册的清理目标及当前策略
     *
     * @return key/tableName/description/retainDays/enabled
     */
    public List<Map<String, Object>> selectTargets();

    /**
     * 修改清理策略（保留天数，0 为停用）
     *
     * @param key 目标键
     * @param retainDays 保留天数（0-3650）
     * @param operName 操作人
     * @return 结果
     */
    public int updatePolicy(String key, int retainDays, String operName);

    /**
     * 执行清理：keys 为空/null 时执行全部已启用目标
     *
     * @param keys 目标键集合
     * @return key -&gt; 删除行数（未启用/未匹配的目标值为 -1）
     */
    public Map<String, Integer> runCleanup(List<String> keys);
}
