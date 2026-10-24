package com.qiluo.common.core.oss;

/**
 * 对象存储配置值对象（来源于 sys_oss_config 表，供存储客户端使用）
 *
 * @author qiluo
 */
public class OssConfig
{
    /** 配置键（aliyun/tencent/minio/local） */
    private String configKey;

    /** 访问密钥 */
    private String accessKey;

    /** 秘密密钥 */
    private String secretKey;

    /** 对象存储端点（为空表示本地存储） */
    private String endpoint;

    /** 存储桶名称 */
    private String bucketName;

    /** 是否HTTPS（Y是 N否） */
    private String isHttps;

    /** 状态（0默认存储 1停用） */
    private String status;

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
}
