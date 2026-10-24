package com.qiluo.system.mapper;

import org.apache.ibatis.annotations.Param;

/**
 * 公告已读记录 数据层
 *
 * @author qiluo
 */
public interface SysNoticeReadMapper
{
    /**
     * 标记单条公告已读（唯一键冲突时忽略，幂等）
     *
     * @param noticeId 公告ID
     * @param userId 用户ID
     * @return 结果
     */
    public int insertNoticeRead(@Param("noticeId") Long noticeId, @Param("userId") Long userId);

    /**
     * 全部已读：把当前用户未读的正常公告一次性补齐已读记录
     *
     * @param userId 用户ID
     * @return 结果
     */
    public int insertNoticeReadAll(@Param("userId") Long userId);

    /**
     * 统计当前用户未读公告数
     *
     * @param userId 用户ID
     * @return 结果
     */
    public int countUnread(@Param("userId") Long userId);
}
