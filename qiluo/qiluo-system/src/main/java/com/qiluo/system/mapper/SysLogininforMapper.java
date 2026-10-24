package com.qiluo.system.mapper;

import java.util.List;
import com.qiluo.system.domain.SysLogininfor;

/**
 * 系统访问日志情况信息 数据层
 * 
 * @author qiluo
 */
public interface SysLogininforMapper
{
    /**
     * 新增系统登录日志
     * 
     * @param logininfor 访问日志对象
     */
    public void insertLogininfor(SysLogininfor logininfor);

    /**
     * 查询系统登录日志集合
     * 
     * @param logininfor 访问日志对象
     * @return 登录记录集合
     */
    public List<SysLogininfor> selectLogininforList(SysLogininfor logininfor);

    /**
     * 批量删除系统登录日志
     * 
     * @param infoIds 需要删除的登录日志ID
     * @return 结果
     */
    public int deleteLogininforByIds(Long[] infoIds);

    /**
     * 清空系统登录日志
     *
     * @return 结果
     */
    public int cleanLogininfor();

    /**
     * 删除早于指定时间截点的登录日志（数据清理用）
     *
     * @param cutoff 时间截点
     * @return 删除行数
     */
    public int deleteLogininforBefore(java.util.Date cutoff);
}
