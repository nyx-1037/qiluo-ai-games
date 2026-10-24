package com.qiluo.common.core.oss;

import java.io.InputStream;
import java.net.URL;

/**
 * 文件存储客户端通用接口（SPI，由 framework 层提供 S3/本地实现）
 *
 * @author qiluo
 */
public interface FileStorageClient
{
    /**
     * 上传文件
     *
     * @param config 存储配置
     * @param key 对象相对key（如 2026/09/06/uuid.png）
     * @param in 文件输入流
     * @param size 文件大小（字节）
     * @param contentType MIME类型
     * @return 对象相对key
     */
    String upload(OssConfig config, String key, InputStream in, long size, String contentType);

    /**
     * 删除文件
     *
     * @param config 存储配置
     * @param key 对象相对key
     */
    void delete(OssConfig config, String key);

    /**
     * 获取临时访问URL（预签名，带有效期）
     *
     * @param config 存储配置
     * @param key 对象相对key
     * @param expireMinutes 有效期（分钟）
     * @return 临时URL，无临时签名能力时返回 null
     */
    URL getPresignedUrl(OssConfig config, String key, int expireMinutes);

    /**
     * 获取公开访问URL
     *
     * @param config 存储配置
     * @param key 对象相对key
     * @return 公开URL，无公开访问能力时返回 null
     */
    URL getPublicUrl(OssConfig config, String key);
}
