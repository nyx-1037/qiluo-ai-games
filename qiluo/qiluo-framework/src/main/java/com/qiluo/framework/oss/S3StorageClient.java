package com.qiluo.framework.oss;

import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import com.qiluo.common.constant.Constants;
import com.qiluo.common.constant.UserConstants;
import com.qiluo.common.core.oss.FileStorageClient;
import com.qiluo.common.core.oss.OssConfig;
import com.qiluo.common.exception.ServiceException;
import com.qiluo.common.utils.StringUtils;

/**
 * S3 协议对象存储客户端（兼容 MinIO/阿里云/腾讯云等 S3 协议存储，强制 path-style 访问）
 *
 * @author qiluo
 */
public class S3StorageClient implements FileStorageClient
{
    /** S3Client 缓存（key = 凭证与端点组合） */
    private static final Map<String, S3Client> CLIENT_CACHE = new ConcurrentHashMap<>();

    /** S3Presigner 缓存（key = 凭证与端点组合） */
    private static final Map<String, S3Presigner> PRESIGNER_CACHE = new ConcurrentHashMap<>();

    @Override
    public String upload(OssConfig config, String key, InputStream in, long size, String contentType)
    {
        S3Client client = getClient(config);
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(config.getBucketName())
                .key(key)
                .contentType(contentType)
                .build();
        client.putObject(request, RequestBody.fromInputStream(in, size));
        return key;
    }

    @Override
    public void delete(OssConfig config, String key)
    {
        S3Client client = getClient(config);
        client.deleteObject(DeleteObjectRequest.builder()
                .bucket(config.getBucketName())
                .key(key)
                .build());
    }

    @Override
    public URL getPresignedUrl(OssConfig config, String key, int expireMinutes)
    {
        S3Presigner presigner = getPresigner(config);
        GetObjectRequest getRequest = GetObjectRequest.builder()
                .bucket(config.getBucketName())
                .key(key)
                .build();
        PresignedGetObjectRequest presigned = presigner.presignGetObject(GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(expireMinutes))
                .getObjectRequest(getRequest)
                .build());
        return presigned.url();
    }

    @Override
    public URL getPublicUrl(OssConfig config, String key)
    {
        URI endpoint = buildEndpoint(config);
        if (endpoint == null)
        {
            return null;
        }
        String url = endpoint.toString().replaceAll("/$", "") + "/" + config.getBucketName() + "/" + key;
        try
        {
            return URI.create(url).toURL();
        }
        catch (Exception e)
        {
            throw new ServiceException("生成对象访问地址失败：" + e.getMessage());
        }
    }

    /**
     * 获取（或构建并缓存）S3Client
     */
    private S3Client getClient(OssConfig config)
    {
        checkCredentials(config);
        String cacheKey = buildCacheKey(config);
        S3Client client = CLIENT_CACHE.get(cacheKey);
        if (client != null)
        {
            return client;
        }
        synchronized (CLIENT_CACHE)
        {
            client = CLIENT_CACHE.get(cacheKey);
            if (client != null)
            {
                return client;
            }
            URI endpoint = buildEndpoint(config);
            S3ClientBuilder builder = S3Client.builder()
                    .region(Region.US_EAST_1)
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(config.getAccessKey(), config.getSecretKey())))
                    .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
            if (endpoint != null)
            {
                builder.endpointOverride(endpoint);
            }
            client = builder.build();
            CLIENT_CACHE.put(cacheKey, client);
            return client;
        }
    }

    /**
     * 获取（或构建并缓存）S3Presigner
     */
    private S3Presigner getPresigner(OssConfig config)
    {
        checkCredentials(config);
        String cacheKey = buildCacheKey(config);
        S3Presigner presigner = PRESIGNER_CACHE.get(cacheKey);
        if (presigner != null)
        {
            return presigner;
        }
        synchronized (PRESIGNER_CACHE)
        {
            presigner = PRESIGNER_CACHE.get(cacheKey);
            if (presigner != null)
            {
                return presigner;
            }
            URI endpoint = buildEndpoint(config);
            S3Presigner.Builder builder = S3Presigner.builder()
                    .region(Region.US_EAST_1)
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(config.getAccessKey(), config.getSecretKey())));
            if (endpoint != null)
            {
                builder.endpointOverride(endpoint);
            }
            presigner = builder.build();
            PRESIGNER_CACHE.put(cacheKey, presigner);
            return presigner;
        }
    }

    /**
     * 校验密钥已配置（local/未配置时给出友好提示）
     */
    private void checkCredentials(OssConfig config)
    {
        if (StringUtils.isEmpty(config.getAccessKey()) || StringUtils.isEmpty(config.getSecretKey()))
        {
            throw new ServiceException(String.format("存储配置[%s]的访问密钥未配置，请先在【系统管理-存储配置】中填写", config.getConfigKey()));
        }
    }

    /**
     * 构建端点地址（isHttps 控制 scheme；未配置端点时返回 null 走 AWS 默认解析）
     */
    private URI buildEndpoint(OssConfig config)
    {
        String endpoint = config.getEndpoint();
        if (StringUtils.isEmpty(endpoint))
        {
            return null;
        }
        if (!endpoint.startsWith(Constants.HTTP) && !endpoint.startsWith(Constants.HTTPS))
        {
            endpoint = (UserConstants.YES.equalsIgnoreCase(config.getIsHttps()) ? Constants.HTTPS : Constants.HTTP) + endpoint;
        }
        return URI.create(endpoint);
    }

    /**
     * 构建客户端缓存key（凭证或端点变化时重建；各字段 defaultString 兑底，is_https 等列可能为 NULL）
     */
    private static String buildCacheKey(OssConfig config)
    {
        return String.join("|", StringUtils.defaultString(config.getAccessKey()), StringUtils.defaultString(config.getSecretKey()),
                StringUtils.defaultString(config.getEndpoint()), StringUtils.defaultString(config.getIsHttps()),
                StringUtils.defaultString(config.getBucketName()));
    }

    /**
     * 清理指定配置对应的客户端缓存（配置变更或删除时调用，避免残留旧连接）
     */
    static void evict(OssConfig config)
    {
        if (config == null)
        {
            return;
        }
        String cacheKey = buildCacheKey(config);
        CLIENT_CACHE.remove(cacheKey);
        PRESIGNER_CACHE.remove(cacheKey);
    }
}
