package com.qiluo.system.mapper;

import java.util.List;
import java.util.Map;

/**
 * 数据清理 数据层（库表体量统计）
 *
 * @author qiluo
 */
public interface SysCleanupMapper
{
    /**
     * 查询当前库全部数据表的体量信息（行数为 InnoDB 统计估算值）
     *
     * @return tableName/tableComment/tableRows/dataLength/indexLength
     */
    public List<Map<String, Object>> selectTableList();
}
