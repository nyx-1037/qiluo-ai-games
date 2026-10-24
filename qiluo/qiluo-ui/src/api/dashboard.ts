// 首页概览 / 数据大屏 / 首页公告接口
// 契约：
//   GET /dashboard/home    → data { fileStats, unreadNoticeCount }（登录即可，无后台敏感数据）
//   GET /dashboard/notices → data { list: HomeNotice[], unread }（登录即可）
//   POST /dashboard/notices/read/{id} | /dashboard/notices/read-all
//   GET /dashboard/screen  → data ScreenStats（需 system:screen:list 权限）
import request from '@/utils/request'
import type { ApiResponse, HomeNoticeResult, HomeStats, ScreenStats } from '@/types/api'

// 首页概览统计（文件存储 + 未读公告数）
export function getHomeStats() {
  return request.get<ApiResponse<HomeStats>>('/dashboard/home')
}

// 首页公告列表（含当前用户已读标记与未读数）
export function getHomeNotices() {
  return request.get<ApiResponse<HomeNoticeResult>>('/dashboard/notices')
}

// 标记单条公告已读
export function readNotice(noticeId: number) {
  return request.post<ApiResponse<null>>(`/dashboard/notices/read/${noticeId}`)
}

// 全部公告已读
export function readAllNotices() {
  return request.post<ApiResponse<null>>('/dashboard/notices/read-all')
}

// 数据大屏统计（运营级：登录趋势/操作分布/在线数/用户角色/公告/库表体量）
export function getScreenStats() {
  return request.get<ApiResponse<ScreenStats>>('/dashboard/screen')
}
