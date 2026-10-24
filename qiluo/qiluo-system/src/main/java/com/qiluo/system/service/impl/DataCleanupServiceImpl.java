package com.qiluo.system.service.impl;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.qiluo.common.core.cleanup.CleanupHandler;
import com.qiluo.common.core.text.Convert;
import com.qiluo.common.exception.ServiceException;
import com.qiluo.common.utils.DateUtils;
import com.qiluo.system.domain.SysConfig;
import com.qiluo.system.mapper.SysCleanupMapper;
import com.qiluo.system.service.IDataCleanupService;
import com.qiluo.system.service.ISysConfigService;

/**
 * 数据清理 业务层处理
 *
 * 清理策略复用 sys_config：键 sys.cleanup.&lt;key&gt;，值为保留天数（0 停用），
 * 读取走 sys_config Redis 缓存，参数页与清理页修改即时生效。
 *
 * @author qiluo
 */
@Service
public class DataCleanupServiceImpl implements IDataCleanupService
{
    private static final Logger log = LoggerFactory.getLogger(DataCleanupServiceImpl.class);

    /** 清理策略的 sys_config 键前缀 */
    public static final String POLICY_PREFIX = "sys.cleanup.";

    /** 保留天数上限（约 10 年，防误配） */
    private static final int MAX_RETAIN_DAYS = 3650;

    /** 目标未启用/未匹配的删除行数标记 */
    private static final int SKIPPED = -1;

    @Autowired
    private SysCleanupMapper cleanupMapper;

    @Autowired
    private ISysConfigService configService;

    /**
     * 容器内全部清理处理器：各业务模块（含 qiluo-system 自身及后期模块）
     * 注册的 Handler Bean 由 Spring 按类型自动收齐，按表名排序保证展示稳定
     */
    @Autowired
    private List<CleanupHandler> handlers = new ArrayList<>();

    @Override
    public List<Map<String, Object>> selectTableList()
    {
        return cleanupMapper.selectTableList();
    }

    @Override
    public List<Map<String, Object>> selectTargets()
    {
        List<Map<String, Object>> targets = new ArrayList<>();
        for (CleanupHandler handler : sortedHandlers())
        {
            int retainDays = readRetainDays(handler);
            Map<String, Object> target = new LinkedHashMap<>();
            target.put("key", handler.getKey());
            target.put("tableName", handler.getTableName());
            target.put("description", handler.getDescription());
            target.put("retainDays", retainDays);
            target.put("enabled", retainDays > 0);
            targets.add(target);
        }
        return targets;
    }

    @Override
    public int updatePolicy(String key, int retainDays, String operName)
    {
        CleanupHandler handler = findHandler(key);
        if (handler == null)
        {
            throw new ServiceException("未注册的清理目标：" + key);
        }
        if (retainDays < 0 || retainDays > MAX_RETAIN_DAYS)
        {
            throw new ServiceException("保留天数必须在 0-" + MAX_RETAIN_DAYS + " 之间（0 为停用）");
        }
        String configKey = POLICY_PREFIX + key;
        SysConfig query = new SysConfig();
        query.setConfigKey(configKey);
        SysConfig found = configService.selectConfigList(query).stream()
                .filter(c -> configKey.equals(c.getConfigKey())).findFirst().orElse(null);
        if (found != null)
        {
            found.setConfigValue(String.valueOf(retainDays));
            found.setUpdateBy(operName);
            return configService.updateConfig(found);
        }
        SysConfig config = new SysConfig();
        config.setConfigName("数据清理-" + handler.getDescription());
        config.setConfigKey(configKey);
        config.setConfigValue(String.valueOf(retainDays));
        config.setConfigType("Y");
        config.setCreateBy(operName);
        config.setRemark(handler.getTableName() + " 按保留天数清理（0 为停用）");
        return configService.insertConfig(config);
    }

    @Override
    public Map<String, Integer> runCleanup(List<String> keys)
    {
        Map<String, Integer> result = new LinkedHashMap<>();
        List<CleanupHandler> targets = new ArrayList<>();
        if (keys == null || keys.isEmpty())
        {
            targets.addAll(sortedHandlers());
        }
        else
        {
            for (String key : keys)
            {
                CleanupHandler handler = findHandler(key);
                if (handler != null)
                {
                    targets.add(handler);
                }
            }
        }
        Date now = new Date();
        for (CleanupHandler handler : targets)
        {
            int retainDays = readRetainDays(handler);
            if (retainDays <= 0)
            {
                result.put(handler.getKey(), SKIPPED);
                continue;
            }
            Date cutoff = org.apache.commons.lang3.time.DateUtils.addDays(now, -retainDays);
            int deleted = handler.cleanup(cutoff);
            result.put(handler.getKey(), deleted);
            log.info("数据清理[{}] 已删除 {} 之前 {} 条记录", handler.getTableName(),
                    DateUtils.parseDateToStr("yyyy-MM-dd HH:mm:ss", cutoff), deleted);
        }
        return result;
    }

    /** 读取目标的保留天数策略：sys_config 未配置/非法值时回落 Handler 默认值 */
    private int readRetainDays(CleanupHandler handler)
    {
        Integer retainDays = Convert.toInt(configService.selectConfigByKey(POLICY_PREFIX + handler.getKey()));
        return retainDays == null ? handler.getDefaultRetainDays() : retainDays;
    }

    private CleanupHandler findHandler(String key)
    {
        return sortedHandlers().stream().filter(h -> h.getKey().equals(key)).findFirst().orElse(null);
    }

    private List<CleanupHandler> sortedHandlers()
    {
        handlers.sort((a, b) -> a.getTableName().compareTo(b.getTableName()));
        return handlers;
    }
}
