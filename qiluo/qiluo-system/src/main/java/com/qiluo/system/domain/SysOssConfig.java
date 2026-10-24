package com.qiluo.system.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.qiluo.common.core.domain.BaseEntity;
import com.qiluo.common.core.oss.OssConfig;

/**
 * 对象存储配置对象 sys_oss_config
 *
 * @author qiluo
 */
public class SysOssConfig extends BaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 配置ID */
    private Long ossConfigId;

    /** 配置键（aliyun/tencent/minio/local） */
    private String configKey;

    /** 访问密钥 */
    private String accessKey;

    /** 秘密密钥 */
    private String secretKey;

    /** 对象存储端点 */
    private String endpoint;

    /** 存储桶名称 */
    private String bucketName;

    /** 是否HTTPS（Y是 N否） */
    private String isHttps;

    /** 状态（0默认存储 1停用） */
    private String status;

    public Long getOssConfigId()
    {
        return ossConfigId;
    }

    public void setOssConfigId(Long ossConfigId)
    {
        this.ossConfigId = ossConfigId;
    }

    public String getConfigKey()
    {
        return configKey;
    }

    public void setConfigKey(String configKey)
    {
        this.configKey = configKey;
    }

    public String getAccessKey()
    {
        return accessKey;
    }

    public void setAccessKey(String accessKey)
    {
        this.accessKey = accessKey;
    }

    public String getSecretKey()
    {
        return secretKey;
    }

    public void setSecretKey(String secretKey)
    {
        this.secretKey = secretKey;
    }

    public String getEndpoint()
    {
        return endpoint;
    }

    public void setEndpoint(String endpoint)
    {
        this.endpoint = endpoint;
    }

    public String getBucketName()
    {
        return bucketName;
    }

    public void setBucketName(String bucketName)
    {
        this.bucketName = bucketName;
    }

    public String getIsHttps()
    {
        return isHttps;
    }

    public void setIsHttps(String isHttps)
    {
        this.isHttps = isHttps;
    }

    public String getStatus()
    {
        return status;
    }

    public void setStatus(String status)
    {
        this.status = status;
    }

    /**
     * 转换为存储客户端使用的配置值对象
     */
    public OssConfig toOssConfig()
    {
        OssConfig config = new OssConfig();
        config.setConfigKey(configKey);
        config.setAccessKey(accessKey);
        config.setSecretKey(secretKey);
        config.setEndpoint(endpoint);
        config.setBucketName(bucketName);
        config.setIsHttps(isHttps);
        config.setStatus(status);
        return config;
    }

    @Override
    public String toString()
    {
        return new ToStringBuilder(this, ToStringStyle.MULTI_LINE_STYLE)
            .append("ossConfigId", getOssConfigId())
            .append("configKey", getConfigKey())
            .append("accessKey", getAccessKey())
            .append("endpoint", getEndpoint())
            .append("bucketName", getBucketName())
            .append("isHttps", getIsHttps())
            .append("status", getStatus())
            .append("createBy", getCreateBy())
            .append("createTime", getCreateTime())
            .append("updateBy", getUpdateBy())
            .append("updateTime", getUpdateTime())
            .append("remark", getRemark())
            .toString();
    }
}
