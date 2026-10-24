package com.qiluo.framework.oss;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.qiluo.common.constant.UserConstants;
import com.qiluo.common.core.oss.FileStorageClient;
import com.qiluo.common.core.oss.OssConfig;
import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.common.exception.ServiceException;
import com.qiluo.common.utils.StringUtils;
import com.qiluo.common.utils.spring.SpringUtils;
import com.qiluo.system.domain.SysOssConfig;
import com.qiluo.system.service.ISysOssConfigService;

/**
 * 对象存储客户端工厂：按 configKey 路由 S3/本地实现，配置全量缓存于 Redis
 *
 * @author qiluo
 */
public class OssFactory
{
    private static final Logger log = LoggerFactory.getLogger(OssFactory.class);

    /** Redis 缓存键：全量配置列表（List<OssConfig>） */
    public static final String CACHE_CONFIG_KEY = "sys_oss_config:list";

    /** S3 客户端缓存（key = configKey） */
    private static final Map<String, FileStorageClient> CLIENTS = new ConcurrentHashMap<>();

    /** 本地存储客户端单例 */
    private static final FileStorageClient LOCAL_CLIENT = new LocalStorageClient();

    private OssFactory()
    {
    }

    /**
     * 获取指定 configKey 的存储客户端（endpoint 为空路由到本地实现）
     */
    public static FileStorageClient getClient(OssConfig config)
    {
        if (config == null)
        {
            throw new ServiceException("对象存储配置不存在");
        }
        if (StringUtils.isEmpty(config.getEndpoint()))
        {
            return LOCAL_CLIENT;
        }
        return CLIENTS.computeIfAbsent(config.getConfigKey(), k -> new S3StorageClient());
    }

    /**
     * 获取指定 configKey 的存储配置（优先 Redis 缓存）
     */
    public static OssConfig getConfig(String configKey)
    {
        List<OssConfig> configs = getConfigList();
        if (configs != null)
        {
            for (OssConfig config : configs)
            {
                if (config.getConfigKey().equals(configKey))
                {
                    return config;
                }
            }
        }
        throw new ServiceException("对象存储配置不存在：" + configKey);
    }

    /**
     * 获取全量配置（优先 Redis 缓存，未命中则从数据库加载并回写缓存）
     */
    @SuppressWarnings("unchecked")
    public static List<OssConfig> getConfigList()
    {
        RedisCache redisCache = SpringUtils.getBean(RedisCache.class);
        List<OssConfig> configs = redisCache.getCacheObject(CACHE_CONFIG_KEY);
        if (configs == null || configs.isEmpty())
        {
            synchronized (OssFactory.class)
            {
                configs = redisCache.getCacheObject(CACHE_CONFIG_KEY);
                if (configs == null || configs.isEmpty())
                {
                    refresh();
                    configs = redisCache.getCacheObject(CACHE_CONFIG_KEY);
                }
            }
        }
        return configs;
    }

    /**
     * 获取默认存储配置（status='0' 的行）
     */
    public static OssConfig getDefaultConfig()
    {
        List<OssConfig> configs = getConfigList();
        if (configs != null)
        {
            for (OssConfig config : configs)
            {
                if (UserConstants.NORMAL.equals(config.getStatus()))
                {
                    return config;
                }
            }
        }
        throw new ServiceException("未找到默认存储配置，请先在【系统管理-存储配置】中设置");
    }

    /**
     * 从数据库重新加载配置：回写 Redis 缓存并清空客户端缓存
     */
    public static void refresh()
    {
        RedisCache redisCache = SpringUtils.getBean(RedisCache.class);
        // 旧配置先清理对应的 S3 客户端缓存，避免凭证/端点变更后残留旧连接
        List<OssConfig> oldConfigs = redisCache.getCacheObject(CACHE_CONFIG_KEY);
        if (oldConfigs != null)
        {
            for (OssConfig oldConfig : oldConfigs)
            {
                S3StorageClient.evict(oldConfig);
            }
        }
        ISysOssConfigService ossConfigService = SpringUtils.getBean(ISysOssConfigService.class);
        List<OssConfig> configs = ossConfigService.selectOssConfigList(new SysOssConfig()).stream()
                .map(SysOssConfig::toOssConfig).collect(Collectors.toList());
        redisCache.setCacheObject(CACHE_CONFIG_KEY, configs);
        CLIENTS.clear();
        log.info("对象存储配置已刷新，共 {} 条", configs.size());
    }
}
