package com.qiluo.system.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.qiluo.system.domain.SysNotice;

/**
 * 通知公告 数据层
 *
 * @author qiluo
 */
public interface SysNoticeMapper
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
     * @return 公告集合（noticeId/noticeTitle/noticeType/createTime/readFlag）
     */
    public List<Map<String, Object>> selectHomeNoticeList(@Param("userId") Long userId, @Param("limit") int limit);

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
     * 删除公告
     *
     * @param noticeId 公告ID
     * @return 结果
     */
    public int deleteNoticeById(Long noticeId);

    /**
     * 批量删除公告
     *
     * @param noticeIds 需要删除的公告ID
     * @return 结果
     */
    public int deleteNoticeByIds(Long[] noticeIds);

    /**
     * 批量删除公告的已读记录（公告删除后清理，防孤儿数据）
     *
     * @param noticeIds 公告ID数组
     * @return 结果
     */
    public int deleteNoticeReadByNoticeIds(Long[] noticeIds);
}
