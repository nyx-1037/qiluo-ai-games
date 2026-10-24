package com.qiluo.framework.config;

import java.util.List;
import org.springframework.cache.annotation.CachingConfigurerSupport;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * redis配置
 * 
 * @author qiluo
 */
@SuppressWarnings("deprecation")
@Configuration
@EnableCaching
public class RedisConfig extends CachingConfigurerSupport
{
    @Bean
    @SuppressWarnings(value = { "unchecked", "rawtypes" })
    public RedisTemplate<Object, Object> redisTemplate(RedisConnectionFactory connectionFactory)
    {
        RedisTemplate<Object, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);

        FastJson2JsonRedisSerializer serializer = new FastJson2JsonRedisSerializer(Object.class);

        // 使用StringRedisSerializer来序列化和反序列化redis的key值
        template.setKeySerializer(new StringRedisSerializer());
        template.setValueSerializer(serializer);

        // Hash的key也采用StringRedisSerializer的序列化方式
        template.setHashKeySerializer(new StringRedisSerializer());
        template.setHashValueSerializer(serializer);

        template.afterPropertiesSet();
        return template;
    }

    @Bean
    public DefaultRedisScript<Long> limitScript()
    {
        DefaultRedisScript<Long> redisScript = new DefaultRedisScript<>();
        redisScript.setScriptText(limitScriptText());
        redisScript.setResultType(Long.class);
        return redisScript;
    }

    /**
     * 限流脚本
     */
    private String limitScriptText()
    {
        return "local key = KEYS[1]\n" +
                "local count = tonumber(ARGV[1])\n" +
                "local time = tonumber(ARGV[2])\n" +
                "local current = redis.call('get', key);\n" +
                "if current and tonumber(current) > count then\n" +
                "    return tonumber(current);\n" +
                "end\n" +
                "current = redis.call('incr', key)\n" +
                "if tonumber(current) == 1 then\n" +
                "    redis.call('expire', key, time)\n" +
                "end\n" +
                "return tonumber(current);";
    }

    @Bean
    public DefaultRedisScript<List> rateLimitTierScript()
    {
        DefaultRedisScript<List> redisScript = new DefaultRedisScript<>();
        redisScript.setScriptText(rateLimitTierScriptText());
        redisScript.setResultType(List.class);
        return redisScript;
    }

    /**
     * 分层限流裁决脚本：返回 {裁决, 计数, 封禁触发标记}
     * 裁决：0 放行 / 1 需要验证码 / 2 已封禁；封禁触发标记 1=本次调用写入封禁（0=此前已封禁），供限流日志去重
     * KEYS[1] 窗口计数 KEYS[2] 封禁标记 KEYS[3] 验证码信任标记
     * ARGV[1] 限额 ARGV[2] 验证码线 ARGV[3] 封禁线 ARGV[4] 窗口TTL秒 ARGV[5] 封禁TTL秒 ARGV[6] 封禁标记写入值
     * 封禁与计数原子完成；信任期内跳过验证码挑战但仍计数、仍可封禁
     */
    private String rateLimitTierScriptText()
    {
        return "if redis.call('exists', KEYS[2]) == 1 then\n" +
                "    return {2, 0, 0}\n" +
                "end\n" +
                "local count = redis.call('incr', KEYS[1])\n" +
                "if count == 1 then\n" +
                "    redis.call('expire', KEYS[1], ARGV[4])\n" +
                "end\n" +
                "if count >= tonumber(ARGV[3]) then\n" +
                "    redis.call('set', KEYS[2], ARGV[6], 'ex', tonumber(ARGV[5]))\n" +
                "    return {2, count, 1}\n" +
                "end\n" +
                "if redis.call('exists', KEYS[3]) == 0 and count >= tonumber(ARGV[2]) then\n" +
                "    return {1, count, 0}\n" +
                "end\n" +
                "return {0, count, 0}";
    }
}
