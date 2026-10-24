package com.qiluo.web.controller.system;

import java.io.InputStream;
import java.net.URL;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.qiluo.common.annotation.Log;
import com.qiluo.common.constant.Constants;
import com.qiluo.common.core.controller.BaseController;
import com.qiluo.common.core.domain.AjaxResult;
import com.qiluo.common.core.oss.FileStorageClient;
import com.qiluo.common.core.oss.OssConfig;
import com.qiluo.common.core.page.TableDataInfo;
import com.qiluo.common.enums.BusinessType;
import com.qiluo.common.utils.DateUtils;
import com.qiluo.common.utils.SecurityUtils;
import com.qiluo.common.utils.uuid.IdUtils;
import com.qiluo.common.utils.StringUtils;
import com.qiluo.common.utils.file.FileUploadUtils;
import com.qiluo.common.utils.file.MimeTypeUtils;
import com.qiluo.framework.oss.OssFactory;
import com.qiluo.system.domain.SysFile;
import com.qiluo.system.service.ISysFileService;

/**
 * 文件管理 业务处理
 *
 * @author qiluo
 */
@RestController
@RequestMapping("/system/file")
public class SysFileController extends BaseController
{
    /** 临时URL默认有效期（分钟） */
    private static final int URL_EXPIRE_MINUTES = 60;

    @Autowired
    private ISysFileService fileService;

    /**
     * 文件上传（缺省 type 时取默认存储配置）
     */
    @PreAuthorize("@ss.hasPermi('system:file:upload')")
    @Log(title = "文件管理", businessType = BusinessType.INSERT)
    @PostMapping("/upload")
    public AjaxResult upload(@RequestParam("file") MultipartFile file,
            @RequestParam(value = "type", required = false) String type) throws Exception
    {
        if (file.isEmpty())
        {
            return error("上传文件不能为空");
        }
        // 文件大小/类型校验（默认允许的扩展名）
        FileUploadUtils.assertAllowed(file, MimeTypeUtils.DEFAULT_ALLOWED_EXTENSION);

        // 选择存储配置：缺省取默认存储
        OssConfig config = StringUtils.isNotEmpty(type) ? OssFactory.getConfig(type) : OssFactory.getDefaultConfig();
        FileStorageClient client = OssFactory.getClient(config);

        // 生成对象key：按日期分目录 + UUID + 原扩展名
        String extension = FileUploadUtils.getExtension(file);
        String key = DateUtils.datePath() + "/" + IdUtils.fastSimpleUUID()
                + (StringUtils.isNotEmpty(extension) ? "." + extension : "");

        try (InputStream in = file.getInputStream())
        {
            client.upload(config, key, in, file.getSize(), file.getContentType());
        }

        SysFile sysFile = new SysFile();
        sysFile.setFileName(StringUtils.substringAfterLast(key, "/"));
        sysFile.setOriginalName(file.getOriginalFilename());
        sysFile.setFileKey(key);
        sysFile.setFileType(config.getConfigKey());
        sysFile.setMimeType(file.getContentType());
        sysFile.setFileSize(file.getSize());
        sysFile.setCreateBy(SecurityUtils.getUsername());
        fileService.insertFile(sysFile);

        AjaxResult ajax = AjaxResult.success();
        ajax.put("fileId", sysFile.getFileId());
        ajax.put("fileName", sysFile.getFileName());
        ajax.put("fileType", sysFile.getFileType());
        ajax.put("url", buildAccessUrl(config, client, key));
        return ajax;
    }

    /**
     * 查询文件列表
     */
    @PreAuthorize("@ss.hasPermi('system:file:list')")
    @GetMapping("/list")
    public TableDataInfo list(SysFile sysFile)
    {
        startPage();
        List<SysFile> list = fileService.selectFileList(sysFile);
        return getDataTable(list);
    }

    /**
     * 删除文件（删除记录与远端对象）
     */
    @PreAuthorize("@ss.hasPermi('system:file:remove')")
    @Log(title = "文件管理", businessType = BusinessType.DELETE)
    @DeleteMapping("/{fileIds}")
    public AjaxResult remove(@PathVariable Long[] fileIds)
    {
        for (Long fileId : fileIds)
        {
            SysFile sysFile = fileService.selectFileByFileId(fileId);
            if (sysFile != null)
            {
                // 单文件远端删除失败（配置已删/存储异常）不中断批量，降级为仅删除记录
                try
                {
                    OssConfig config = OssFactory.getConfig(sysFile.getFileType());
                    OssFactory.getClient(config).delete(config, sysFile.getFileKey());
                }
                catch (Exception e)
                {
                    logger.warn("文件[{}]远端对象删除失败，降级为仅删除记录", sysFile.getFileId(), e);
                }
            }
        }
        return toAjax(fileService.deleteFileByFileIds(fileIds));
    }

    /**
     * 获取文件临时访问URL
     */
    @PreAuthorize("@ss.hasPermi('system:file:query')")
    @GetMapping("/{fileId}/url")
    public AjaxResult getUrl(@PathVariable Long fileId)
    {
        SysFile sysFile = fileService.selectFileByFileId(fileId);
        if (sysFile == null)
        {
            return error("文件不存在或已被删除");
        }
        OssConfig config = OssFactory.getConfig(sysFile.getFileType());
        FileStorageClient client = OssFactory.getClient(config);
        AjaxResult ajax = AjaxResult.success();
        ajax.put("url", buildAccessUrl(config, client, sysFile.getFileKey()));
        return ajax;
    }

    /**
     * 构建访问URL：优先临时签名URL，本地存储回退为静态资源路径
     */
    private String buildAccessUrl(OssConfig config, FileStorageClient client, String key)
    {
        URL presigned = client.getPresignedUrl(config, key, URL_EXPIRE_MINUTES);
        return presigned != null ? presigned.toString() : Constants.RESOURCE_PREFIX + "/upload/" + key;
    }
}
