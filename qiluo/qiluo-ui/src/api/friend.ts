import { gameRequest, type GameRequestConfig } from './game'
import type { ApiResponse } from '@/types/api'
import type { FriendOverview, FriendSearchResult, FriendSummary, RoomView } from '@/types/lobby'

/**
 * 好友与房间邀请 API（12 个端点，字段/路径与 reports/02-技术架构.md 冻结契约逐字一致）。
 * 读接口与轮询使用 silent + 8 秒超时：错误由页面内联呈现，不逐次弹全局 Toast；
 * 写接口保持非 silent：拦截器统一 Toast 一次，调用方只在行内/卡内显示同一中文原因，不再手写 $message.error。
 */
const base = '/game'
/** 读接口/轮询配置：静默 + 8 秒超时（与大厅轮询口径一致）。 */
const polling = (signal?: AbortSignal): GameRequestConfig => ({ signal, silent: true, timeout: 8000 })
/** 路径参数统一编码；数字 ID 也走同一函数，避免拼接歧义。 */
const seg = (value: string | number) => encodeURIComponent(String(value))
const roomInvites = (roomId: string) => `${base}/rooms/${seg(roomId)}/invites`

/** #1 好友总览（好友/收到的申请/发出的申请/收到的邀请/发出的邀请/摘要）。 */
export const getFriends = (signal?: AbortSignal) => gameRequest.get<ApiResponse<FriendOverview>>(`${base}/friends`, polling(signal))

/** #2 红点计数（只读摘要；红点 = incomingRequests + invites）。 */
export const getFriendSummary = (signal?: AbortSignal) => gameRequest.get<ApiResponse<FriendSummary>>(`${base}/friends/summary`, polling(signal))

/** #3 搜索玩家：`keyword` 已由调用方 trim；路径用 encodeURIComponent 保留关键词字面值。 */
export const searchFriends = (keyword: string, signal?: AbortSignal) => gameRequest.get<ApiResponse<FriendSearchResult>>(
  `${base}/friends/search?keyword=${encodeURIComponent(keyword)}`,
  polling(signal),
)

/** #4 发起好友申请；请求体只含契约字段 `{ userId }`。 */
export const requestFriend = (userId: number, signal?: AbortSignal) => gameRequest.post<ApiResponse<FriendOverview>>(`${base}/friends/requests`, { userId }, { signal })

/** #5 同意好友申请（路径为申请发起人 requesterId）。 */
export const acceptFriendRequest = (requesterId: number, signal?: AbortSignal) => gameRequest.post<ApiResponse<FriendOverview>>(
  `${base}/friends/requests/${seg(requesterId)}/accept`, undefined, { signal },
)

/** #6 拒绝好友申请。 */
export const rejectFriendRequest = (requesterId: number, signal?: AbortSignal) => gameRequest.post<ApiResponse<FriendOverview>>(
  `${base}/friends/requests/${seg(requesterId)}/reject`, undefined, { signal },
)

/** #7 撤回我发出的好友申请（路径为被申请人 targetId）。 */
export const cancelFriendRequest = (targetId: number, signal?: AbortSignal) => gameRequest.delete<ApiResponse<FriendOverview>>(
  `${base}/friends/requests/${seg(targetId)}`, { signal },
)

/** #8 删除好友（非好友幂等成功；事务内双删关系/申请/邀请，不踢房、不中止对局）。 */
export const deleteFriend = (friendId: number, signal?: AbortSignal) => gameRequest.delete<ApiResponse<FriendOverview>>(
  `${base}/friends/${seg(friendId)}`, { signal },
)

/** #9 邀请好友加入房间；请求体只含契约字段 `{ userId }`。 */
export const inviteToRoom = (roomId: string, userId: number, signal?: AbortSignal) => gameRequest.post<ApiResponse<FriendOverview>>(
  roomInvites(roomId), { userId }, { signal },
)

/** #10 撤回房间邀请（仅邀请人或房主）。 */
export const cancelRoomInvite = (roomId: string, userId: number, signal?: AbortSignal) => gameRequest.delete<ApiResponse<FriendOverview>>(
  `${roomInvites(roomId)}/${seg(userId)}`, { signal },
)

/** #11 接受房间邀请：复用加入房间语义，返回 RoomView。 */
export const acceptRoomInvite = (roomId: string, signal?: AbortSignal) => gameRequest.post<ApiResponse<RoomView>>(
  `${base}/friends/invites/${seg(roomId)}/accept`, undefined, { signal },
)

/** #12 拒绝房间邀请。 */
export const rejectRoomInvite = (roomId: string, signal?: AbortSignal) => gameRequest.post<ApiResponse<FriendOverview>>(
  `${base}/friends/invites/${seg(roomId)}/reject`, undefined, { signal },
)
