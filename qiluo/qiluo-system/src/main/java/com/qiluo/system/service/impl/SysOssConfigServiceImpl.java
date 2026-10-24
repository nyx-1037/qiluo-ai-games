package com.qiluo.system.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.qiluo.common.enums.UserStatus;
import com.qiluo.common.exception.ServiceException;
import com.qiluo.system.domain.SysOssConfig;
import com.qiluo.system.mapper.SysOssConfigMapper;
import com.qiluo.system.service.ISysOssConfigService;

/**
 * 对象存储配置 业务层处理
 *
 * @author qiluo
 */
@Service
public class SysOssConfigServiceImpl implements ISysOssConfigService
{
    @Autowired
    private SysOssConfigMapper ossConfigMapper;

    @Override
    public List<SysOssConfig> selectOssConfigList(SysOssConfig ossConfig)
    {
        return ossConfigMapper.selectOssConfigList(ossConfig);
    }

    @Override
    public SysOssConfig selectOssConfigByOssConfigId(Long ossConfigId)
    {
        return ossConfigMapper.selectOssConfigByOssConfigId(ossConfigId);
    }

    @Override
    public int insertOssConfig(SysOssConfig ossConfig)
    {
        return ossConfigMapper.insertOssConfig(ossConfig);
    }

    @Override
    public int updateOssConfig(SysOssConfig ossConfig)
    {
        return ossConfigMapper.updateOssConfig(ossConfig);
    }

    @Override
    public int deleteOssConfigByOssConfigIds(Long[] ossConfigIds)
    {
        return ossConfigMapper.deleteOssConfigByOssConfigIds(ossConfigIds);
    }

    @Override
    @Transactional
    public int changeDefaultConfig(String configKey, String operName)
    {
        SysOssConfig query = new SysOssConfig();
        query.setConfigKey(configKey);
        SysOssConfig target = ossConfigMapper.selectOssConfigList(query).stream()
                .filter(c -> configKey.equals(c.getConfigKey())).findFirst()
                .orElseThrow(() -> new ServiceException("对象存储配置不存在：" + configKey));
        // 原默认行置为停用
        SysOssConfig currentDefault = ossConfigMapper.selectDefaultOssConfig();
        if (currentDefault != null && !currentDefault.getOssConfigId().equals(target.getOssConfigId()))
        {
            currentDefault.setStatus(UserStatus.DISABLE.getCode());
            currentDefault.setUpdateBy(operName);
            ossConfigMapper.updateOssConfig(currentDefault);
        }
        // 指定行置为默认存储
        target.setStatus(UserStatus.OK.getCode());
        target.setUpdateBy(operName);
        return ossConfigMapper.updateOssConfig(target);
    }
}
