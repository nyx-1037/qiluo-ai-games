package com.qiluo.web.controller.monitor;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.qiluo.common.annotation.Log;
import com.qiluo.common.core.controller.BaseController;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.enums.BusinessType;
import com.qiluo.common.utils.SecurityUtils;
import com.qiluo.system.service.IDataCleanupService;

/**
 * 数据清理 业务处理（库表体量查看 + 清理目标策略与执行）
 *
 * @author qiluo
 */
@RestController
@RequestMapping("/monitor/cleanup")
public class SysCleanupController extends BaseController
{
    @Autowired
    private IDataCleanupService cleanupService;

    /**
     * 查询当前库全部数据表体量（行数为 InnoDB 估算值）
     */
    @PreAuthorize("@ss.hasPermi('monitor:cleanup:list')")
    @GetMapping("/tables")
    public AjaxResult tables()
    {
        return success(cleanupService.selectTableList());
    }

    /**
     * 查询已注册的清理目标及当前策略
     */
    @PreAuthorize("@ss.hasPermi('monitor:cleanup:list')")
    @GetMapping("/targets")
    public AjaxResult targets()
    {
        return success(cleanupService.selectTargets());
    }

    /**
     * 修改清理策略（保留天数，0 为停用）
     */
    @PreAuthorize("@ss.hasPermi('monitor:cleanup:edit')")
    @Log(title = "数据清理", businessType = BusinessType.UPDATE)
    @PutMapping("/policy/{key}")
    public AjaxResult updatePolicy(@PathVariable String key, @RequestParam int retainDays)
    {
        return toAjax(cleanupService.updatePolicy(key, retainDays, SecurityUtils.getUsername()));
    }

    /**
     * 立即执行清理（keys 为空执行全部已启用目标）
     */
    @PreAuthorize("@ss.hasPermi('monitor:cleanup:run')")
    @Log(title = "数据清理", businessType = BusinessType.CLEAN)
    @PostMapping("/run")
    public AjaxResult run(@RequestBody(required = false) List<String> keys)
    {
        Map<String, Integer> result = cleanupService.runCleanup(keys);
        return success(result);
    }
}
