package com.qiluo.framework.security.filter;

import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import com.alibaba.fastjson2.JSON;
import com.qiluo.common.constant.HttpStatus;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.core.domain.model.LoginUser;
import com.qiluo.common.utils.ServletUtils;
import com.qiluo.common.utils.SecurityUtils;
import com.qiluo.common.utils.ip.IpUtils;
import com.qiluo.framework.web.service.RateLimitService;
import com.qiluo.system.domain.SysRateLimitLog;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 分层限流过滤器（注册在 JWT 认证过滤器之后，可取到登录用户与角色）
 *
 * 判定顺序：IP 白名单（跳过全部限流）→ IP 黑名单（423 拒绝）→ 用户/IP 双 scope 阶梯裁决
 * （达到验证线 429 弹滑块、通过后授予信任期；达到封禁线 423，IP 与用户一并临时封禁，到期自动恢复）。
 * 验证码挑战/封禁/黑名单事件异步落库 sys_rate_limit_log（窗口级去重，防攻击流量刷表）。
 * Redis 异常时放行（fail-open），避免限流基础设施故障放大为全站不可用。
 *
 * @author qiluo
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter
{
    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    @Autowired
    private RateLimitService rateLimitService;

    /**
     * 静态资源、验证码族（generate/check/verify，弹窗所需端点不可被挑战拦截）与登出不参与限流计数
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request)
    {
        String uri = request.getRequestURI();
        if ("/".equals(uri) || uri.startsWith("/profile/") || uri.startsWith("/captcha/") || "/logout".equals(uri))
        {
            return true;
        }
        String lower = uri.toLowerCase();
        return lower.endsWith(".html") || lower.endsWith(".css") || lower.endsWith(".js");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException
    {
        RateLimitService.TierConfig cfg = rateLimitService.loadConfig();
        if (!cfg.enabled)
        {
            filterChain.doFilter(request, response);
            return;
        }
        LoginUser loginUser = getLoginUser();
        String ip = IpUtils.getIpAddr(request);
        String uri = request.getRequestURI();
        String username = loginUser == null ? "" : loginUser.getUsername();
        try
        {
            // IP 白名单：受信地址跳过全部限流
            if (rateLimitService.isIpWhitelisted(ip, cfg))
            {
                filterChain.doFilter(request, response);
                return;
            }
            // IP 黑名单：固定拒绝（去重记录限流日志）
            if (rateLimitService.isIpBlacklisted(ip, cfg))
            {
                rateLimitService.recordBlacklistHit(username, ip, uri);
                log.info("限流黑名单拒绝 ip={} user={} uri={}", ip, username, uri);
                ServletUtils.renderString(response, JSON.toJSONString(AjaxResult.error(HttpStatus.LOCKED,
                        "当前 IP 已被加入黑名单，禁止访问")));
                return;
            }
            // 用户维度（超管跳过用户 scope 防自锁，IP 维度照常）
            RateLimitService.VerdictResult userResult = loginUser != null && !SecurityUtils.isAdmin(loginUser.getUserId())
                    ? rateLimitService.checkUser(loginUser, cfg) : RateLimitService.VerdictResult.allow();
            RateLimitService.VerdictResult ipResult = rateLimitService.checkIp(ip, cfg);
            int verdict = Math.max(userResult.verdict, ipResult.verdict);
            if (verdict == RateLimitService.VERDICT_ALLOW)
            {
                filterChain.doFilter(request, response);
                return;
            }
            if (verdict == RateLimitService.VERDICT_BAN)
            {
                // 仅本次真正触发封禁时记日志（已封禁期间的 423 不再记）；双 scope 一并封禁（与触发方同 TTL）
                if (userResult.banTriggered || ipResult.banTriggered)
                {
                    rateLimitService.recordLog(SysRateLimitLog.TYPE_BAN, username, ip, uri,
                            "触发封禁线，IP 与用户一并临时封禁 " + cfg.banMinutes + " 分钟");
                    rateLimitService.banIp(ip, cfg.banMinutes);
                    if (loginUser != null)
                    {
                        rateLimitService.banUser(loginUser.getUserId(), cfg.banMinutes);
                    }
                    log.info("限流封禁触发 ip={} user={} uri={}", ip, username, uri);
                }
                ServletUtils.renderString(response, JSON.toJSONString(AjaxResult.error(HttpStatus.LOCKED,
                        "请求过于频繁，访问已被临时封禁，请于 " + cfg.banMinutes + " 分钟后再试")));
                return;
            }
            // 仅窗口内首次越过验证线时记日志
            if (userResult.captchaCrossed || ipResult.captchaCrossed)
            {
                rateLimitService.recordLog(SysRateLimitLog.TYPE_CAPTCHA, username, ip, uri, "达到验证线，弹出滑块验证");
                log.info("限流验证码触发 ip={} user={} uri={}", ip, username, uri);
            }
            ServletUtils.renderString(response, JSON.toJSONString(AjaxResult.error(HttpStatus.TOO_MANY_REQUESTS,
                    "请求过于频繁，请完成滑块验证后重试")));
        }
        catch (Exception e)
        {
            log.error("限流裁决异常，本次请求放行: {}", e.getMessage());
            filterChain.doFilter(request, response);
        }
    }

    /**
     * 匿名请求返回 null（JWT 过滤器仅在 token 有效时写入 SecurityContext）
     */
    private LoginUser getLoginUser()
    {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof LoginUser loginUser)
        {
            return loginUser;
        }
        return null;
    }
}
