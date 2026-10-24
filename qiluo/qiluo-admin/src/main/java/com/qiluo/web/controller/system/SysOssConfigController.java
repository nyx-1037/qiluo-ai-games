package com.qiluo.web.controller.system;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.qiluo.common.annotation.Log;
import com.qiluo.common.constant.Constants;
import com.qiluo.common.core.controller.BaseController;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.core.page.TableDataInfo;
import com.qiluo.common.enums.BusinessType;
import com.qiluo.common.utils.SecurityUtils;
import com.qiluo.common.utils.StringUtils;
import com.qiluo.framework.oss.OssFactory;
import com.qiluo.system.domain.SysOssConfig;
import com.qiluo.system.service.ISysOssConfigService;

/**
 * 对象存储配置 业务处理
 *
 * @author qiluo
 */
@RestController
@RequestMapping("/system/oss/config")
public class SysOssConfigController extends BaseController
{
    @Autowired
    private ISysOssConfigService ossConfigService;

    /**
     * 查询对象存储配置列表
     */
    @PreAuthorize("@ss.hasPermi('system:oss:list')")
    @GetMapping("/list")
    public TableDataInfo list(SysOssConfig ossConfig)
    {
        startPage();
        List<SysOssConfig> list = ossConfigService.selectOssConfigList(ossConfig);
        list.forEach(this::maskSecretKey);
        return getDataTable(list);
    }

    /**
     * 获取对象存储配置详细信息
     */
    @PreAuthorize("@ss.hasPermi('system:oss:query')")
    @GetMapping("/{ossConfigId}")
    public AjaxResult getInfo(@PathVariable Long ossConfigId)
    {
        SysOssConfig config = ossConfigService.selectOssConfigByOssConfigId(ossConfigId);
        maskSecretKey(config);
        return success(config);
    }

    /**
     * 新增对象存储配置
     */
    @PreAuthorize("@ss.hasPermi('system:oss:add')")
    @Log(title = "存储配置", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody SysOssConfig config)
    {
        config.setCreateBy(SecurityUtils.getUsername());
        int rows = ossConfigService.insertOssConfig(config);
        if (rows > 0)
        {
            OssFactory.refresh();
        }
        return toAjax(rows);
    }

    /**
     * 修改对象存储配置
     */
    @PreAuthorize("@ss.hasPermi('system:oss:edit')")
    @Log(title = "存储配置", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody SysOssConfig config)
    {
        // 前端回传掩码时保持原密钥不变（XML 动态 SQL 跳过 null 字段）
        if (Constants.SECRET_MASK.equals(config.getSecretKey()))
        {
            config.setSecretKey(null);
        }
        config.setUpdateBy(SecurityUtils.getUsername());
        int rows = ossConfigService.updateOssConfig(config);
        if (rows > 0)
        {
            OssFactory.refresh();
        }
        return toAjax(rows);
    }

    /**
     * 删除对象存储配置
     */
    @PreAuthorize("@ss.hasPermi('system:oss:remove')")
    @Log(title = "存储配置", businessType = BusinessType.DELETE)
    @DeleteMapping("/{ossConfigIds}")
    public AjaxResult remove(@PathVariable Long[] ossConfigIds)
    {
        int rows = ossConfigService.deleteOssConfigByOssConfigIds(ossConfigIds);
        if (rows > 0)
        {
            OssFactory.refresh();
        }
        return toAjax(rows);
    }

    /**
     * 切换默认存储配置
     */
    @PreAuthorize("@ss.hasPermi('system:oss:edit')")
    @Log(title = "存储配置", businessType = BusinessType.UPDATE)
    @PutMapping("/default/{configKey}")
    public AjaxResult changeDefault(@PathVariable String configKey)
    {
        int rows = ossConfigService.changeDefaultConfig(configKey, SecurityUtils.getUsername());
        if (rows > 0)
        {
            OssFactory.refresh();
        }
        return toAjax(rows);
    }

    /**
     * 密钥回显脱敏
     */
    private void maskSecretKey(SysOssConfig config)
    {
        if (config != null && StringUtils.isNotEmpty(config.getSecretKey()))
        {
            config.setSecretKey(Constants.SECRET_MASK);
        }
    }
}
