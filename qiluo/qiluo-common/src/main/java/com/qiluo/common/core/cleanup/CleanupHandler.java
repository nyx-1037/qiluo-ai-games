package com.qiluo.common.core.cleanup;

import java.util.Date;

/**
 * 数据清理处理器 SPI
 *
 * 数据清理模块的扩展点：业务模块只需实现本接口并注册为 Spring Bean，
 * 即自动出现在【系统监控-数据清理】页面，无需改动任何既有代码。
 * 编排服务（IDataCleanupService）运行时按类型收集容器内全部实现。
 *
 * 实现约定：cleanup 只做"按时间截点删除"，不做 TRUNCATE（整表清空走各日志页既有入口）。
 *
 * @author qiluo
 */
public interface CleanupHandler
{
    /** 唯一标识（对应 sys_config 策略键 sys.cleanup.&lt;key&gt;） */
    String getKey();

    /** 物理表名（用于与 information_schema 表清单对齐展示） */
    String getTableName();

    /** 中文说明（页面展示） */
    String getDescription();

    /** 默认保留天数（策略未配置时兜底） */
    default int getDefaultRetainDays()
    {
        return 90;
    }

    /**
     * 执行清理：删除创建/发生时间早于 cutoff 的记录
     *
     * @param cutoff 时间截点
     * @return 删除的行数
     */
    int cleanup(Date cutoff);
}
