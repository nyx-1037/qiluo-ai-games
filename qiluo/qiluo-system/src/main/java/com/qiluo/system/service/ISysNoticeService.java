package com.qiluo.system.service;

import java.util.List;
import java.util.Map;
import com.qiluo.system.domain.SysNotice;

/**
 * 通知公告 服务层
 *
 * @author qiluo
 */
public interface ISysNoticeService
{
    /**
     * 查询公告信息
     *
     * @param noticeId 公告ID
     * @return 公告信息
     */
    public SysNotice selectNoticeById(Long noticeId);

    /**
     * 查询公告列表
     *
     * @param notice 公告信息
     * @return 公告集合
     */
    public List<SysNotice> selectNoticeList(SysNotice notice);

    /**
     * 首页公告列表（仅正常状态，携带当前用户已读标记）
     *
     * @param userId 用户ID
     * @param limit 最大条数
     * @return 公告集合
     */
    public List<Map<String, Object>> selectHomeNoticeList(Long userId, int limit);

    /**
     * 统计当前用户未读公告数
     *
     * @param userId 用户ID
     * @return 结果
     */
    public int countUnread(Long userId);

    /**
     * 标记单条公告已读（幂等）
     *
     * @param userId 用户ID
     * @param noticeId 公告ID
     * @return 结果
     */
    public int markRead(Long userId, Long noticeId);

    /**
     * 全部已读
     *
     * @param userId 用户ID
     * @return 结果
     */
    public int markAllRead(Long userId);

    /**
     * 新增公告
     *
     * @param notice 公告信息
     * @return 结果
     */
    public int insertNotice(SysNotice notice);

    /**
     * 修改公告
     *
     * @param notice 公告信息
     * @return 结果
     */
    public int updateNotice(SysNotice notice);

    /**
     * 批量删除公告（同步清理已读记录）
     *
     * @param noticeIds 需要删除的公告ID
     * @return 结果
     */
    public int deleteNoticeByIds(Long[] noticeIds);
}
