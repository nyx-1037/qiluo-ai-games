package com.qiluo.system.service;

import java.util.List;
import com.qiluo.system.domain.SysOssConfig;

/**
 * 对象存储配置 业务层
 *
 * @author qiluo
 */
public interface ISysOssConfigService
{
    /**
     * 查询对象存储配置列表
     *
     * @param ossConfig 对象存储配置信息
     * @return 对象存储配置集合
     */
    public List<SysOssConfig> selectOssConfigList(SysOssConfig ossConfig);

    /**
     * 根据ID查询对象存储配置
     *
     * @param ossConfigId 配置ID
     * @return 对象存储配置信息
     */
    public SysOssConfig selectOssConfigByOssConfigId(Long ossConfigId);

    /**
     * 新增对象存储配置
     *
     * @param ossConfig 对象存储配置信息
     * @return 结果
     */
    public int insertOssConfig(SysOssConfig ossConfig);

    /**
     * 修改对象存储配置
     *
     * @param ossConfig 对象存储配置信息
     * @return 结果
     */
    public int updateOssConfig(SysOssConfig ossConfig);

    /**
     * 批量删除对象存储配置
     *
     * @param ossConfigIds 需要删除的配置ID
     * @return 结果
     */
    public int deleteOssConfigByOssConfigIds(Long[] ossConfigIds);

    /**
     * 切换默认存储配置：原默认行置为停用，指定 configKey 行置为默认
     *
     * @param configKey 配置键
     * @param operName 操作人
     * @return 结果
     */
    public int changeDefaultConfig(String configKey, String operName);
}
