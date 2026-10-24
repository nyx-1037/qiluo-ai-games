package com.qiluo.framework.web.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimerTask;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import com.qiluo.common.constant.CacheConstants;
import com.qiluo.common.core.domain.entity.SysRole;
import com.qiluo.common.core.domain.model.LoginUser;
import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.common.core.text.Convert;
import com.qiluo.common.exception.ServiceException;
import com.qiluo.common.utils.DateUtils;
import com.qiluo.common.utils.StringUtils;
import com.qiluo.common.utils.ip.IpUtils;
import com.qiluo.common.utils.spring.SpringUtils;
import com.qiluo.framework.manager.AsyncManager;
import com.qiluo.system.domain.SysConfig;
import com.qiluo.system.domain.SysRateLimitLog;
import com.qiluo.system.service.ISysConfigService;
import com.qiluo.system.service.ISysRateLimitLogService;
import com.qiluo.system.service.ISysRoleService;

/**
 * 分层限流服务：角色每分钟请求数（RPM）→ 验证码预警峰值 → IP/用户临时封禁
 *
 * 配置存 sys_config（键 sys.ratelimit.*，读取走 Redis 旁路缓存，进程内 30 秒快照减压）；
 * 计数/封禁/信任期存 Redis，由 rateLimitTierScript Lua 原子裁决。
 * 窗口为自然分钟固定窗口；RPM 配置为 0 表示该维度不限流。
 *
 * @author qiluo
 */
@Component
public class RateLimitService
{
    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);

    /** 裁决结果：放行 */
    public static final int VERDICT_ALLOW = 0;
    /** 裁决结果：需要完成滑块验证码 */
    public static final int VERDICT_CAPTCHA = 1;
    /** 裁决结果：已临时封禁 */
    public static final int VERDICT_BAN = 2;

    public static final String CFG_ENABLED = "sys.ratelimit.enabled";
    public static final String CFG_DEFAULT_RPM = "sys.ratelimit.defaultRpm";
    public static final String CFG_IP_RPM = "sys.ratelimit.ipRpm";
    public static final String CFG_CAPTCHA_RATIO = "sys.ratelimit.captchaRatio";
    public static final String CFG_BAN_RATIO = "sys.ratelimit.banRatio";
    public static final String CFG_BAN_MINUTES = "sys.ratelimit.banMinutes";
    public static final String CFG_PASS_MINUTES = "sys.ratelimit.captchaPassMinutes";
    public static final String CFG_IP_WHITELIST = "sys.ratelimit.ipWhitelist";
    public static final String CFG_IP_BLACKLIST = "sys.ratelimit.ipBlacklist";
    public static final String CFG_ROLE_PREFIX = "sys.ratelimit.role.";

    private static final int DEFAULT_RPM = 120;
    private static final int DEFAULT_IP_RPM = 300;
    private static final int DEFAULT_CAPTCHA_RATIO = 80;
    private static final int DEFAULT_BAN_RATIO = 120;
    private static final int DEFAULT_BAN_MINUTES = 10;
    private static final int DEFAULT_PASS_MINUTES = 10;

    /** 窗口键 TTL（秒）：键内含 yyyyMMddHHmm 时间片，跨分钟后旧键自动清理，取 2 倍窗口留缓冲 */
    private static final int WINDOW_TTL_SECONDS = 120;

    /** 进程内配置快照有效期（毫秒） */
    private static final long SNAPSHOT_TTL_MS = 30_000L;

    @Autowired
    private RedisCache redisCache;

    @Autowired
    private ISysConfigService configService;

    @Autowired
    private ISysRoleService roleService;

    private RedisTemplate<Object, Object> redisTemplate;

    private RedisScript<List> tierScript;

    @Autowired
    public void setRedisTemplate1(RedisTemplate<Object, Object> redisTemplate)
    {
        this.redisTemplate = redisTemplate;
    }

    @Autowired
    public void setTierScript(RedisScript<List> tierScript)
    {
        this.tierScript = tierScript;
    }

    /**
     * 限流配置快照
     */
    public static class TierConfig
    {
        public boolean enabled = true;
        public int defaultRpm = DEFAULT_RPM;
        public int ipRpm = DEFAULT_IP_RPM;
        public int captchaRatio = DEFAULT_CAPTCHA_RATIO;
        public int banRatio = DEFAULT_BAN_RATIO;
        public int banMinutes = DEFAULT_BAN_MINUTES;
        public int passMinutes = DEFAULT_PASS_MINUTES;
        /** IP 白名单（分号分隔，支持 * 通配；命中的地址跳过全部限流） */
        public String ipWhitelist = "";
        /** IP 黑名单（分号分隔，支持 * 通配；命中的地址固定拒绝） */
        public String ipBlacklist = "";
    }

    private volatile TierConfig snapshot;

    private volatile long snapshotAt;

    /**
     * 读取限流配置（30 秒进程内快照，避免每请求多次读 Redis）
     */
    public TierConfig loadConfig()
    {
        TierConfig cached = snapshot;
        if (cached != null && System.currentTimeMillis() - snapshotAt < SNAPSHOT_TTL_MS)
        {
            return cached;
        }
        TierConfig cfg = readConfig();
        snapshot = cfg;
        snapshotAt = System.currentTimeMillis();
        return cfg;
    }

    private TierConfig readConfig()
    {
        TierConfig cfg = new TierConfig();
        cfg.enabled = Convert.toBool(configService.selectConfigByKey(CFG_ENABLED), true);
        cfg.defaultRpm = Convert.toInt(configService.selectConfigByKey(CFG_DEFAULT_RPM), DEFAULT_RPM);
        cfg.ipRpm = Convert.toInt(configService.selectConfigByKey(CFG_IP_RPM), DEFAULT_IP_RPM);
        cfg.captchaRatio = Convert.toInt(configService.selectConfigByKey(CFG_CAPTCHA_RATIO), DEFAULT_CAPTCHA_RATIO);
        cfg.banRatio = Convert.toInt(configService.selectConfigByKey(CFG_BAN_RATIO), DEFAULT_BAN_RATIO);
        cfg.banMinutes = Convert.toInt(configService.selectConfigByKey(CFG_BAN_MINUTES), DEFAULT_BAN_MINUTES);
        cfg.passMinutes = Convert.toInt(configService.selectConfigByKey(CFG_PASS_MINUTES), DEFAULT_PASS_MINUTES);
        cfg.ipWhitelist = StringUtils.defaultString(configService.selectConfigByKey(CFG_IP_WHITELIST));
        cfg.ipBlacklist = StringUtils.defaultString(configService.selectConfigByKey(CFG_IP_BLACKLIST));
        return cfg;
    }

    /**
     * 裁决结果：Lua 返回的 {裁决, 计数, 封禁触发标记} 加工态
     */
    public static class VerdictResult
    {
        /** 裁决：0 放行 / 1 需验证码 / 2 已封禁 */
        public final int verdict;
        /** 本窗口当前计数（已封禁时为 0） */
        public final int count;
        /** 本次调用是否真正写入封禁键（供日志去重：已封禁期间的请求不再记录） */
        public final boolean banTriggered;
        /** 本次调用是否为窗口内首次越过验证码线（供日志去重） */
        public final boolean captchaCrossed;

        VerdictResult(int verdict, int count, boolean banTriggered, boolean captchaCrossed)
        {
            this.verdict = verdict;
            this.count = count;
            this.banTriggered = banTriggered;
            this.captchaCrossed = captchaCrossed;
        }

        public static VerdictResult allow()
        {
            return new VerdictResult(VERDICT_ALLOW, 0, false, false);
        }
    }

    /**
     * 用户维度裁决（登录后请求）：按用户各角色配置的最大 RPM 计数
     */
    public VerdictResult checkUser(LoginUser loginUser, TierConfig cfg)
    {
        Long userId = loginUser.getUserId();
        if (userId == null)
        {
            return VerdictResult.allow();
        }
        int rpm = resolveUserRpm(loginUser, cfg);
        if (rpm <= 0)
        {
            return VerdictResult.allow();
        }
        return judge(winKey("user", String.valueOf(userId)), CacheConstants.RATE_LIMIT_BAN_KEY + "user:" + userId,
                CacheConstants.RATE_LIMIT_PASS_KEY + "user:" + userId, rpm, cfg);
    }

    /**
     * IP 维度裁决（含匿名请求）
     */
    public VerdictResult checkIp(String ip, TierConfig cfg)
    {
        if (StringUtils.isEmpty(ip) || cfg.ipRpm <= 0)
        {
            return VerdictResult.allow();
        }
        String value = normalizeIp(ip);
        return judge(winKey("ip", value), CacheConstants.RATE_LIMIT_BAN_KEY + "ip:" + value,
                CacheConstants.RATE_LIMIT_PASS_KEY + "ip:" + value, cfg.ipRpm, cfg);
    }

    /**
     * IP 白名单命中：受信地址跳过全部限流（含用户/IP scope 与黑名单）
     */
    public boolean isIpWhitelisted(String ip, TierConfig cfg)
    {
        return StringUtils.isNotEmpty(cfg.ipWhitelist) && IpUtils.isMatchedIp(cfg.ipWhitelist, ip);
    }

    /**
     * IP 黑名单命中：固定拒绝（限流日志按 IP 每分钟去重记录，防攻击流量刷表）
     */
    public boolean isIpBlacklisted(String ip, TierConfig cfg)
    {
        return StringUtils.isNotEmpty(cfg.ipBlacklist) && IpUtils.isMatchedIp(cfg.ipBlacklist, ip);
    }

    /**
     * 记录限流事件（异步落库 sys_rate_limit_log，不阻塞请求）
     *
     * @param type 事件类型（SysRateLimitLog.TYPE_*）
     */
    public void recordLog(String type, String userName, String ip, String uri, String msg)
    {
        AsyncManager.me().execute(new TimerTask()
        {
            @Override
            public void run()
            {
                SysRateLimitLog log = new SysRateLimitLog();
                log.setType(type);
                log.setUserName(StringUtils.isNotEmpty(userName) ? userName : "");
                log.setIpaddr(StringUtils.isNotEmpty(ip) ? ip : "");
                log.setUri(StringUtils.isNotEmpty(uri) ? uri : "");
                log.setMsg(msg);
                SpringUtils.getBean(ISysRateLimitLogService.class).insertRateLimitLog(log);
            }
        });
    }

    /**
     * 黑名单命中记录（带去重闸门：同 IP 每分钟最多一条，避免已封禁流量刷爆日志表）
     */
    public void recordBlacklistHit(String userName, String ip, String uri)
    {
        Boolean first = redisTemplate.opsForValue().setIfAbsent(
                CacheConstants.RATE_LIMIT_KEY + "log_dedup:black:" + normalizeIp(ip), "1", 60, TimeUnit.SECONDS);
        if (Boolean.TRUE.equals(first))
        {
            recordLog(SysRateLimitLog.TYPE_BLACKLIST, userName, ip, uri, "命中 IP 黑名单，已拒绝访问");
        }
    }

    /**
     * 验证码通过：对 IP 与用户（若已登录）授予信任期，期内不再弹验证码，但计数照常、封禁线仍然生效
     */
    public void grantPass(String ip, Long userId)
    {
        TierConfig cfg = loadConfig();
        redisCache.setCacheObject(CacheConstants.RATE_LIMIT_PASS_KEY + "ip:" + normalizeIp(ip), DateUtils.getTime(),
                cfg.passMinutes, TimeUnit.MINUTES);
        if (userId != null)
        {
            redisCache.setCacheObject(CacheConstants.RATE_LIMIT_PASS_KEY + "user:" + userId, DateUtils.getTime(),
                    cfg.passMinutes, TimeUnit.MINUTES);
        }
    }

    /**
     * 设置封禁标记（幂等，覆盖 TTL；用于封禁触发时对端 scope 一并封禁）
     */
    public void banIp(String ip, int banMinutes)
    {
        redisCache.setCacheObject(CacheConstants.RATE_LIMIT_BAN_KEY + "ip:" + normalizeIp(ip), DateUtils.getTime(),
                banMinutes, TimeUnit.MINUTES);
    }

    public void banUser(Long userId, int banMinutes)
    {
        redisCache.setCacheObject(CacheConstants.RATE_LIMIT_BAN_KEY + "user:" + userId, DateUtils.getTime(),
                banMinutes, TimeUnit.MINUTES);
    }

    /**
     * 当前活跃封禁列表（实时扫描，非历史台账）
     */
    public List<Map<String, Object>> selectBans()
    {
        List<Map<String, Object>> bans = new ArrayList<>();
        Collection<String> keys = redisCache.keys(CacheConstants.RATE_LIMIT_BAN_KEY + "*");
        for (String key : keys)
        {
            String scope = key.substring(CacheConstants.RATE_LIMIT_BAN_KEY.length());
            int idx = scope.indexOf(':');
            if (idx <= 0)
            {
                continue;
            }
            Map<String, Object> ban = new LinkedHashMap<>();
            ban.put("type", scope.substring(0, idx));
            ban.put("value", scope.substring(idx + 1));
            ban.put("banTime", redisCache.getCacheObject(key));
            ban.put("remainSeconds", Math.max(redisCache.getExpire(key), 0));
            bans.add(ban);
        }
        return bans;
    }

    /**
     * 手动解禁（type: user/ip）
     */
    public boolean unban(String type, String value)
    {
        if (!"user".equals(type) && !"ip".equals(type))
        {
            throw new ServiceException("非法封禁类型：" + type);
        }
        return redisCache.deleteObject(CacheConstants.RATE_LIMIT_BAN_KEY + type + ":" + value);
    }

    /**
     * 查询限流配置：全局阈值 + 全部角色（rpm 为 null 表示跟随默认值）
     */
    public Map<String, Object> selectConfig()
    {
        TierConfig cfg = readConfig();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("enabled", cfg.enabled);
        data.put("defaultRpm", cfg.defaultRpm);
        data.put("ipRpm", cfg.ipRpm);
        data.put("captchaRatio", cfg.captchaRatio);
        data.put("banRatio", cfg.banRatio);
        data.put("banMinutes", cfg.banMinutes);
        data.put("captchaPassMinutes", cfg.passMinutes);
        data.put("ipWhitelist", cfg.ipWhitelist);
        data.put("ipBlacklist", cfg.ipBlacklist);
        List<Map<String, Object>> roles = new ArrayList<>();
        for (SysRole role : roleService.selectRoleList(new SysRole()))
        {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("roleId", role.getRoleId());
            item.put("roleName", role.getRoleName());
            item.put("roleKey", role.getRoleKey());
            item.put("status", role.getStatus());
            item.put("rpm", Convert.toInt(configService.selectConfigByKey(CFG_ROLE_PREFIX + role.getRoleKey())));
            roles.add(item);
        }
        data.put("roles", roles);
        return data;
    }

    /**
     * 保存限流配置（写 sys_config，经 SysConfigService 增改自动同步 Redis 缓存，即时生效）
     *
     * @param body 全局阈值字段 + roles:[{roleKey, rpm}]
     */
    public void updateConfig(Map<String, Object> body, String operName)
    {
        boolean enabled = Convert.toBool(asString(body.get("enabled")), true);
        int defaultRpm = requireRange(asString(body.get("defaultRpm")), 0, 100000, "默认每分钟请求数");
        int ipRpm = requireRange(asString(body.get("ipRpm")), 0, 100000, "单IP每分钟请求数");
        int captchaRatio = requireRange(asString(body.get("captchaRatio")), 1, 999, "验证码线百分比");
        int banRatio = requireRange(asString(body.get("banRatio")), 1, 1000, "封禁线百分比");
        if (banRatio <= captchaRatio)
        {
            throw new ServiceException("封禁线百分比必须大于验证码线百分比");
        }
        int banMinutes = requireRange(asString(body.get("banMinutes")), 1, 1440, "封禁时长");
        int passMinutes = requireRange(asString(body.get("captchaPassMinutes")), 1, 1440, "验证码信任期");
        String ipWhitelist = asString(body.get("ipWhitelist"));
        String ipBlacklist = asString(body.get("ipBlacklist"));
        if (ipWhitelist != null && ipWhitelist.length() > 2000)
        {
            throw new ServiceException("IP 白名单过长（上限 2000 字符）");
        }
        if (ipBlacklist != null && ipBlacklist.length() > 2000)
        {
            throw new ServiceException("IP 黑名单过长（上限 2000 字符）");
        }

        saveConfig(CFG_ENABLED, String.valueOf(enabled), "分层限流总开关", operName);
        saveConfig(CFG_DEFAULT_RPM, String.valueOf(defaultRpm), "分层限流-角色默认每分钟请求数", operName);
        saveConfig(CFG_IP_RPM, String.valueOf(ipRpm), "分层限流-单IP每分钟请求数", operName);
        saveConfig(CFG_CAPTCHA_RATIO, String.valueOf(captchaRatio), "分层限流-验证码线（角色RPM百分比）", operName);
        saveConfig(CFG_BAN_RATIO, String.valueOf(banRatio), "分层限流-封禁线（角色RPM百分比）", operName);
        saveConfig(CFG_BAN_MINUTES, String.valueOf(banMinutes), "分层限流-临时封禁时长（分钟）", operName);
        saveConfig(CFG_PASS_MINUTES, String.valueOf(passMinutes), "分层限流-验证码信任期（分钟）", operName);
        saveConfig(CFG_IP_WHITELIST, ipWhitelist == null ? "" : ipWhitelist.trim(), "分层限流-IP白名单", operName);
        saveConfig(CFG_IP_BLACKLIST, ipBlacklist == null ? "" : ipBlacklist.trim(), "分层限流-IP黑名单", operName);

        Object rolesObj = body.get("roles");
        if (rolesObj instanceof List<?> roleList)
        {
            for (Object item : roleList)
            {
                if (!(item instanceof Map<?, ?> role))
                {
                    continue;
                }
                String roleKey = asString(role.get("roleKey"));
                String rpm = asString(role.get("rpm"));
                if (StringUtils.isEmpty(roleKey) || StringUtils.isEmpty(rpm))
                {
                    continue;
                }
                requireRange(rpm, 0, 100000, "角色[" + roleKey + "]每分钟请求数");
                saveConfig(CFG_ROLE_PREFIX + roleKey, rpm, "分层限流-角色[" + roleKey + "]每分钟请求数", operName);
            }
        }
        // 保存后立即失效进程内快照，下次请求读取新配置
        snapshot = null;
    }

    /**
     * 用户 RPM = 其各角色配置的最大值（与权限并集语义一致）；任一角色显式配置 0 表示该用户不限流；
     * 全部未配置时回落默认值
     */
    private int resolveUserRpm(LoginUser loginUser, TierConfig cfg)
    {
        List<SysRole> roles = loginUser.getUser() != null ? loginUser.getUser().getRoles() : null;
        int rpm = 0;
        if (roles != null)
        {
            for (SysRole role : roles)
            {
                if (role == null || StringUtils.isEmpty(role.getRoleKey()))
                {
                    continue;
                }
                Integer configured = Convert.toInt(configService.selectConfigByKey(CFG_ROLE_PREFIX + role.getRoleKey()));
                if (configured != null && configured == 0)
                {
                    return 0;
                }
                if (configured != null && configured > rpm)
                {
                    rpm = configured;
                }
            }
        }
        return rpm > 0 ? rpm : cfg.defaultRpm;
    }

    /**
     * 执行 Lua 原子裁决（计数 + 阈值判定 + 封禁写入一步完成），Redis 异常由调用方兜底放行
     */
    private VerdictResult judge(String winKey, String banKey, String passKey, int rpm, TierConfig cfg)
    {
        int captchaLine = Math.max(1, rpm * cfg.captchaRatio / 100);
        int banLine = Math.max(captchaLine + 1, rpm * cfg.banRatio / 100);
        List result = redisTemplate.execute(tierScript, List.of(winKey, banKey, passKey),
                rpm, captchaLine, banLine, WINDOW_TTL_SECONDS, banMinutesSeconds(cfg), DateUtils.getTime());
        if (result == null || result.isEmpty())
        {
            return VerdictResult.allow();
        }
        int verdict = ((Number) result.get(0)).intValue();
        int count = result.size() > 1 ? ((Number) result.get(1)).intValue() : 0;
        int triggered = result.size() > 2 ? ((Number) result.get(2)).intValue() : 0;
        return new VerdictResult(verdict, count, verdict == VERDICT_BAN && triggered == 1,
                verdict == VERDICT_CAPTCHA && count == captchaLine);
    }

    private long banMinutesSeconds(TierConfig cfg)
    {
        return cfg.banMinutes * 60L;
    }

    private String winKey(String scope, String value)
    {
        return CacheConstants.RATE_LIMIT_WIN_KEY + scope + ":" + value + ":" + DateUtils.dateTimeNow("yyyyMMddHHmm");
    }

    /** IPv6 地址中的冒号替换为下划线，保证 Redis 键可读 */
    private String normalizeIp(String ip)
    {
        return ip.replace(':', '_');
    }

    private String asString(Object value)
    {
        return value == null ? null : String.valueOf(value);
    }

    private int requireRange(String value, int min, int max, String label)
    {
        Integer v = Convert.toInt(value);
        if (v == null || v < min || v > max)
        {
            throw new ServiceException(label + " 必须在 " + min + "-" + max + " 之间");
        }
        return v;
    }

    private void saveConfig(String key, String value, String name, String operName)
    {
        SysConfig query = new SysConfig();
        query.setConfigKey(key);
        SysConfig found = configService.selectConfigList(query).stream()
                .filter(c -> key.equals(c.getConfigKey())).findFirst().orElse(null);
        if (found != null)
        {
            found.setConfigValue(value);
            found.setUpdateBy(operName);
            configService.updateConfig(found);
            return;
        }
        SysConfig config = new SysConfig();
        config.setConfigName(name);
        config.setConfigKey(key);
        config.setConfigValue(value);
        config.setConfigType("Y");
        config.setCreateBy(operName);
        configService.insertConfig(config);
    }
}
