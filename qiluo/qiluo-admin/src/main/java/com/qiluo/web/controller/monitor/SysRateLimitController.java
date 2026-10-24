package com.qiluo.web.controller.monitor;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.qiluo.common.annotation.Log;
import com.qiluo.common.core.controller.BaseController;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.core.page.TableDataInfo;
import com.qiluo.common.enums.BusinessType;
import com.qiluo.common.utils.SecurityUtils;
import com.qiluo.framework.web.service.RateLimitService;
import com.qiluo.system.domain.SysRateLimitLog;
import com.qiluo.system.service.ISysRateLimitLogService;

/**
 * 访问限流管控（分层限流：角色 RPM + IP 黑白名单 + 验证码预警峰值 + IP/用户临时封禁 + 限流日志）
 *
 * @author qiluo
 */
@RestController
@RequestMapping("/monitor/ratelimit")
public class SysRateLimitController extends BaseController
{
    @Autowired
    private RateLimitService rateLimitService;

    @Autowired
    private ISysRateLimitLogService rateLimitLogService;

    /**
     * 查询限流配置：全局阈值 + 全部角色当前 RPM（rpm=null 表示跟随默认值）
     */
    @PreAuthorize("@ss.hasPermi('monitor:ratelimit:list')")
    @GetMapping("/config")
    public AjaxResult getConfig()
    {
        return success(rateLimitService.selectConfig());
    }

    /**
     * 保存限流配置（全局阈值 + 各角色 RPM，写 sys_config 即时生效）
     *
     * @param body { enabled, defaultRpm, ipRpm, captchaRatio, banRatio, banMinutes, captchaPassMinutes, roles:[{roleKey, rpm}] }
     */
    @PreAuthorize("@ss.hasPermi('monitor:ratelimit:edit')")
    @Log(title = "访问限流", businessType = BusinessType.UPDATE)
    @PutMapping("/config")
    public AjaxResult updateConfig(@RequestBody Map<String, Object> body)
    {
        rateLimitService.updateConfig(body, SecurityUtils.getUsername());
        return success();
    }

    /**
     * 查询当前活跃封禁（type: user/ip）
     */
    @PreAuthorize("@ss.hasPermi('monitor:ratelimit:list')")
    @GetMapping("/bans")
    public AjaxResult bans()
    {
        return success(rateLimitService.selectBans());
    }

    /**
     * 手动解禁（type: user/ip，value: 用户ID或IP）
     */
    @PreAuthorize("@ss.hasPermi('monitor:ratelimit:unban')")
    @Log(title = "访问限流", businessType = BusinessType.FORCE)
    @DeleteMapping("/bans/{type}/{value}")
    public AjaxResult unban(@PathVariable String type, @PathVariable String value)
    {
        return toAjax(rateLimitService.unban(type, value) ? 1 : 0);
    }

    /**
     * 限流日志列表（验证码挑战/临时封禁/黑名单拒绝事件，按时间倒序分页）
     */
    @PreAuthorize("@ss.hasPermi('monitor:ratelimit:list')")
    @GetMapping("/log/list")
    public TableDataInfo logList(SysRateLimitLog query)
    {
        startPage();
        List<SysRateLimitLog> list = rateLimitLogService.selectRateLimitLogList(query);
        return getDataTable(list);
    }

    /**
     * 清空限流日志
     */
    @PreAuthorize("@ss.hasPermi('monitor:ratelimit:remove')")
    @Log(title = "限流日志", businessType = BusinessType.CLEAN)
    @DeleteMapping("/log/clean")
    public AjaxResult cleanLog()
    {
        return toAjax(rateLimitLogService.cleanRateLimitLog());
    }
}
