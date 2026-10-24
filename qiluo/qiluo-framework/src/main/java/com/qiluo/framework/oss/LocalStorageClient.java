package com.qiluo.framework.oss;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import com.qiluo.common.config.QiluoConfig;
import com.qiluo.common.core.oss.FileStorageClient;
import com.qiluo.common.core.oss.OssConfig;
import com.qiluo.common.exception.ServiceException;

/**
 * 本地磁盘存储客户端（endpoint 为空的 local 配置兜底实现，根目录取 qiluo.profile + /upload）
 *
 * @author qiluo
 */
public class LocalStorageClient implements FileStorageClient
{
    @Override
    public String upload(OssConfig config, String key, InputStream in, long size, String contentType)
    {
        Path target = resolve(key);
        try
        {
            Files.createDirectories(target.getParent());
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (IOException e)
        {
            throw new ServiceException("本地文件写入失败：" + e.getMessage());
        }
        return key;
    }

    @Override
    public void delete(OssConfig config, String key)
    {
        try
        {
            Files.deleteIfExists(resolve(key));
        }
        catch (IOException e)
        {
            throw new ServiceException("本地文件删除失败：" + e.getMessage());
        }
    }

    @Override
    public URL getPresignedUrl(OssConfig config, String key, int expireMinutes)
    {
        // 本地存储无预签名能力，由调用方回退为静态资源路径
        return null;
    }

    @Override
    public URL getPublicUrl(OssConfig config, String key)
    {
        // 本地存储无公开 URL，由调用方回退为静态资源路径
        return null;
    }

    /**
     * 解析相对key为根目录下的绝对路径，并校验防目录穿越
     */
    private Path resolve(String key)
    {
        Path root = Paths.get(QiluoConfig.getProfile(), "upload").toAbsolutePath().normalize();
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root))
        {
            throw new ServiceException("非法的文件路径：" + key);
        }
        return target;
    }
}
