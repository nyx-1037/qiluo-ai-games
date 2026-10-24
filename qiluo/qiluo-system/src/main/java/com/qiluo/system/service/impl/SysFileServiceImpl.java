package com.qiluo.system.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.qiluo.system.domain.SysFile;
import com.qiluo.system.mapper.SysFileMapper;
import com.qiluo.system.service.ISysFileService;

/**
 * 文件信息 业务层处理
 *
 * @author qiluo
 */
@Service
public class SysFileServiceImpl implements ISysFileService
{
    @Autowired
    private SysFileMapper fileMapper;

    @Override
    public List<SysFile> selectFileList(SysFile sysFile)
    {
        return fileMapper.selectFileList(sysFile);
    }

    @Override
    public SysFile selectFileByFileId(Long fileId)
    {
        return fileMapper.selectFileByFileId(fileId);
    }

    @Override
    public int insertFile(SysFile sysFile)
    {
        return fileMapper.insertFile(sysFile);
    }

    @Override
    public int deleteFileByFileIds(Long[] fileIds)
    {
        return fileMapper.deleteFileByFileIds(fileIds);
    }
}
