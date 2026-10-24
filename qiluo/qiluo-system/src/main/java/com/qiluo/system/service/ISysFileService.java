package com.qiluo.system.service;

import java.util.List;
import com.qiluo.system.domain.SysFile;

/**
 * 文件信息 业务层
 *
 * @author qiluo
 */
public interface ISysFileService
{
    /**
     * 查询文件信息列表
     *
     * @param sysFile 文件信息
     * @return 文件信息集合
     */
    public List<SysFile> selectFileList(SysFile sysFile);

    /**
     * 根据ID查询文件信息
     *
     * @param fileId 文件ID
     * @return 文件信息
     */
    public SysFile selectFileByFileId(Long fileId);

    /**
     * 新增文件信息
     *
     * @param sysFile 文件信息
     * @return 结果
     */
    public int insertFile(SysFile sysFile);

    /**
     * 批量删除文件信息
     *
     * @param fileIds 需要删除的文件ID
     * @return 结果
     */
    public int deleteFileByFileIds(Long[] fileIds);
}
