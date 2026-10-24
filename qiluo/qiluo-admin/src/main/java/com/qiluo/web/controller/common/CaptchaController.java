package com.qiluo.web.controller.common;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import cloud.tianai.captcha.application.ImageCaptchaApplication;
import cloud.tianai.captcha.application.vo.CaptchaResponse;
import cloud.tianai.captcha.application.vo.ImageCaptchaVO;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.common.response.ApiResponse;
import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;
import com.alibaba.fastjson2.JSON;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import com.qiluo.common.annotation.Anonymous;
import com.qiluo.common.constant.CacheConstants;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.core.redis.RedisCache;
import com.qiluo.common.utils.SecurityUtils;
import com.qiluo.common.utils.StringUtils;
import com.qiluo.common.utils.ip.IpUtils;
import com.qiluo.common.utils.uuid.IdUtils;
import com.qiluo.framework.web.service.RateLimitService;
import com.qiluo.system.service.ISysConfigService;

/**
 * 多形态验证码操作处理（滑块/旋转/滑动还原/文字点选）
 * 基于 tianai-captcha 1.5.2（技能验证基线 1.5.1，契约已按 1.5.2 jar 反编译逐条核对）；
 * 生成类型由 sys_config 的 sys.account.captchaTypes 控制（单值固定，逗号分隔随机混用），
 * check 按生成时存储的类型自动分发，无需感知类型
 * 凭证方案为自签一次性 ticket（Redis GETDEL 原子消费），与技能 secondary 插件方案语义等价（三段式：generate→check→登录侧一次性消费），刻意不迁移以避免登录链路回归
 *
 * @author qiluo
 */
@RestController
public class CaptchaController
{
    private static final Logger log = LoggerFactory.getLogger(CaptchaController.class);

    /** 验证码类型配置键（sys_config）：单值=固定类型；逗号分隔=每次生成随机混用 */
    private static final String CAPTCHA_TYPES_CONFIG_KEY = "sys.account.captchaTypes";

    /** 默认类型（配置缺失/全部非法时回落，与历史行为一致） */
    private static final String DEFAULT_CAPTCHA_TYPE = CaptchaTypeConstant.SLIDER;

    /** 1.5.2 支持的验证码类型白名单（配置值大小写不敏感，非法项忽略） */
    private static final List<String> SUPPORTED_CAPTCHA_TYPES = List.of(
            CaptchaTypeConstant.SLIDER,
            CaptchaTypeConstant.ROTATE,
            CaptchaTypeConstant.CONCAT,
            CaptchaTypeConstant.WORD_IMAGE_CLICK);

    /** 滑块校验通过后签发的 ticket 有效期（分钟），对齐技能 secondary.expire 基线（2 分钟），缩小一次性凭证重放窗口 */
    private static final int TICKET_EXPIRATION_MINUTES = 2;

    @Autowired
    private ImageCaptchaApplication imageCaptchaApplication;

    @Autowired
    private RedisCache redisCache;

    @Autowired
    private RateLimitService rateLimitService;

    @Autowired
    private ISysConfigService configService;

    /**
     * 解析本次生成使用的验证码类型：读 sys_config → 逗号拆分 → 白名单过滤 → 随机取一
     * （旁路缓存读，参数设置页改值即热生效）
     */
    private String resolveCaptchaType()
    {
        String value = configService.selectConfigByKey(CAPTCHA_TYPES_CONFIG_KEY);
        List<String> enabled = new ArrayList<>();
        if (StringUtils.isNotEmpty(value))
        {
            for (String item : value.split(","))
            {
                String type = item.trim().toUpperCase();
                if (SUPPORTED_CAPTCHA_TYPES.contains(type) && !enabled.contains(type))
                {
                    enabled.add(type);
                }
            }
        }
        if (enabled.isEmpty())
        {
            return DEFAULT_CAPTCHA_TYPE;
        }
        return enabled.get(ThreadLocalRandom.current().nextInt(enabled.size()));
    }

    /**
     * 生成验证码（类型由 sys.account.captchaTypes 配置决定）
     */
    @GetMapping("/captcha/generate")
    public AjaxResult generate()
    {
        AjaxResult ajax = AjaxResult.success();
        try
        {
            CaptchaResponse<ImageCaptchaVO> captcha = imageCaptchaApplication.generateCaptcha(resolveCaptchaType());
            ajax.put("captcha", captcha.getCaptcha());
            ajax.put("secretKey", captcha.getId());
        }
        catch (Exception e)
        {
            log.warn("验证码生成失败: {}", e.getMessage());
            return AjaxResult.error("验证码生成失败，请稍后重试");
        }
        return ajax;
    }

    /**
     * 校验验证码（按生成时存储的类型自动分发），校验通过后签发一次性 ticket 供登录接口使用
     *
     * @param params secretKey 生成验证码返回的凭证 / pointJSON 用户行为轨迹（拖拽位移或点选坐标）
     * @return ticket + uuid（登录接口透传）
     */
    @PostMapping("/captcha/check")
    public AjaxResult check(@RequestBody Map<String, String> params)
    {
        String secretKey = params.get("secretKey");
        String pointJson = params.get("pointJSON");
        if (StringUtils.isEmpty(secretKey) || StringUtils.isEmpty(pointJson))
        {
            return AjaxResult.error("验证码校验失败");
        }
        ImageCaptchaTrack track;
        try
        {
            track = JSON.parseObject(pointJson, ImageCaptchaTrack.class);
        }
        catch (Exception e)
        {
            return AjaxResult.error("验证码校验失败");
        }
        ApiResponse<?> response;
        try
        {
            response = imageCaptchaApplication.matching(secretKey, track);
        }
        catch (Exception e)
        {
            log.warn("验证码校验失败: {}", e.getMessage());
            return AjaxResult.error("验证码校验失败，请重试");
        }
        if (!response.isSuccess())
        {
            return AjaxResult.error("验证码校验失败");
        }
        // 校验通过，签发一次性 ticket（uuid 供登录接口透传）
        String uuid = IdUtils.simpleUUID();
        String ticket = IdUtils.simpleUUID();
        redisCache.setCacheObject(CacheConstants.CAPTCHA_TICKET_KEY + uuid, ticket, TICKET_EXPIRATION_MINUTES, TimeUnit.MINUTES);
        AjaxResult ajax = AjaxResult.success();
        ajax.put("ticket", ticket);
        ajax.put("uuid", uuid);
        return ajax;
    }

    /**
     * 限流验证码校验：验证通过后消费一次性 ticket，对当前 IP / 登录用户授予限流信任期
     * （期内限流过滤器不再弹验证码，计数与封禁线照常；匿名也可调用，供 IP 维度挑战使用）
     *
     * @param params code 一次性 ticket / uuid ticket 标识
     */
    @Anonymous
    @PostMapping("/captcha/verify")
    public AjaxResult verify(@RequestBody Map<String, String> params)
    {
        String code = params.get("code");
        String uuid = params.get("uuid");
        if (StringUtils.isEmpty(code) || StringUtils.isEmpty(uuid))
        {
            return AjaxResult.error("验证码校验失败");
        }
        // GET+DEL 组合原子消费一次性 ticket（与登录侧 validateCaptcha 同款语义）
        String ticket = (String) redisCache.redisTemplate.execute(
                RedisScript.of("""
                        local v = redis.call('GET', KEYS[1])
                        if v then redis.call('DEL', KEYS[1]) end
                        return v
                        """, String.class),
                Collections.singletonList(CacheConstants.CAPTCHA_TICKET_KEY + uuid));
        if (ticket == null || !StringUtils.equalsIgnoreCase(code, ticket))
        {
            return AjaxResult.error("验证码校验失败，请重试");
        }
        rateLimitService.grantPass(IpUtils.getIpAddr(), currentUserId());
        return AjaxResult.success();
    }

    /**
     * 匿名可访问，未登录返回 null（仅授予 IP 信任期）
     */
    private Long currentUserId()
    {
        try
        {
            return SecurityUtils.getUserId();
        }
        catch (Exception e)
        {
            return null;
        }
    }
}
