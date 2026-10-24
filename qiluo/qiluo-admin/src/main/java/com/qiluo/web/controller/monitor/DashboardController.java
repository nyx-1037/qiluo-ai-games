package com.qiluo.web.controller.monitor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.qiluo.common.core.controller.BaseController;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.system.service.IDashboardService;
import com.qiluo.system.service.ISysNoticeService;

/**
 * 首页概览/数据大屏统计 业务处理
 *
 * @author qiluo
 */
@RestController
@RequestMapping("/dashboard")
public class DashboardController extends BaseController
{
    /** 首页公告展示条数 */
    private static final int HOME_NOTICE_LIMIT = 10;

    @Autowired
    private IDashboardService dashboardService;

    @Autowired
    private ISysNoticeService noticeService;

    /**
     * 首页概览数据（登录即可访问，不含后台管理敏感数据）
     */
    @GetMapping("/home")
    public AjaxResult home()
    {
        return success(dashboardService.getHomeStats(getUserId()));
    }

    /**
     * 首页公告列表（登录即可访问，携带当前用户已读标记）
     */
    @GetMapping("/notices")
    public AjaxResult notices()
    {
        Map<String, Object> data = new HashMap<>();
        data.put("list", noticeService.selectHomeNoticeList(getUserId(), HOME_NOTICE_LIMIT));
        data.put("unread", noticeService.countUnread(getUserId()));
        return success(data);
    }

    /**
     * 标记单条公告已读（登录即可访问）
     */
    @PostMapping("/notices/read/{noticeId}")
    public AjaxResult readNotice(@PathVariable Long noticeId)
    {
        return toAjax(noticeService.markRead(getUserId(), noticeId));
    }

    /**
     * 全部公告已读（登录即可访问）
     */
    @PostMapping("/notices/read-all")
    public AjaxResult readAllNotices()
    {
        return toAjax(noticeService.markAllRead(getUserId()));
    }

    /**
     * 数据大屏统计数据（需 system:screen:list 权限）
     */
    @PreAuthorize("@ss.hasPermi('system:screen:list')")
    @GetMapping("/screen")
    public AjaxResult screen()
    {
        return success(dashboardService.getScreenStats());
    }
}
