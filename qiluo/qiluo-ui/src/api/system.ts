// 系统管理 + 系统监控全部接口（协议见 @/types/api，路由以后端 Controller 为准）
// request 泛型 T 为完整响应类型：data 包裹的接口传 ApiResponse<载荷>，顶层平铺字段的传扩展类型
import request from '@/utils/request'
import type {
  ApiResponse,
  AvatarResult,
  CacheInfo,
  DictData,
  FileUploadResult,
  FileUrlResult,
  PageQuery,
  ProfileResult,
  RoleMenuTreeResult,
  SysCache,
  SysConfig,
  SysDictType,
  SysFile,
  SysLogininfor,
  SysMenu,
  SysNotice,
  SysOssConfig,
  SysOperLog,
  SysRole,
  SysUser,
  SysUserOnline,
  TreeSelect,
} from '@/types/api'

// ============ 字典（dict store 依赖） ============

// 按字典类型查询字典数据
export function getDicts(dictType: string) {
  return request.get<ApiResponse<DictData[]>>(`/system/dict/data/type/${dictType}`)
}

// ============ 用户管理 ============

// 用户分页列表
export function listUser(params: PageQuery) {
  return request.list<SysUser>('/system/user/list', { params })
}

// 用户详情（data=用户、roleIds/roles 平铺顶层）
export function getUser(userId: number) {
  return request.get<ApiResponse<SysUser> & { roleIds?: number[]; roles?: SysRole[] }>(
    `/system/user/${userId}`,
  )
}

export function addUser(data: SysUser) {
  return request.post<ApiResponse<null>>('/system/user', data)
}

export function updateUser(data: SysUser) {
  return request.put<ApiResponse<null>>('/system/user', data)
}

export function delUser(userIds: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/system/user/${userIds.join(',')}`)
}

// 重置密码
export function resetUserPwd(userId: number, password: string) {
  return request.put<ApiResponse<null>>('/system/user/resetPwd', { userId, password })
}

// 修改用户状态
export function changeUserStatus(userId: number, status: string) {
  return request.put<ApiResponse<null>>('/system/user/changeStatus', { userId, status })
}

// 分配角色（PUT /system/user/authRole?userId=&roleIds=，query 参数）
export function authRole(userId: number, roleIds: number[]) {
  return request.put<ApiResponse<null>>('/system/user/authRole', null, {
    params: { userId, roleIds: roleIds.join(',') },
  })
}

// 角色下拉
export function roleOptionselect() {
  return request.get<ApiResponse<SysRole[]>>('/system/role/optionselect')
}

// ============ 个人中心 ============

// 当前登录用户个人信息（data=用户完整信息、roleGroup 平铺顶层）
export function getUserProfile() {
  return request.get<ProfileResult>('/system/user/profile')
}

// 修改个人资料（后端仅消费 nickName/email/phonenumber/sex 四字段）
export function updateUserProfile(
  data: Pick<SysUser, 'nickName' | 'email' | 'phonenumber' | 'sex'>,
) {
  return request.put<ApiResponse<null>>('/system/user/profile', data)
}

// 修改密码（PUT JSON body：oldPassword/newPassword，不走 query）
export function updateUserPwd(data: { oldPassword: string; newPassword: string }) {
  return request.put<ApiResponse<null>>('/system/user/profile/updatePwd', data)
}

// 上传头像（multipart，FormData 字段名必须为 avatarfile，由调用方组装）
export function uploadAvatar(formData: FormData) {
  return request.post<AvatarResult>('/system/user/profile/avatar', formData)
}

// ============ 角色管理 ============

export function listRole(params: PageQuery) {
  return request.list<SysRole>('/system/role/list', { params })
}

export function getRole(roleId: number) {
  return request.get<ApiResponse<SysRole>>(`/system/role/${roleId}`)
}

export function addRole(data: SysRole) {
  return request.post<ApiResponse<null>>('/system/role', data)
}

// 编辑角色（含 menuIds → 后端同步角色菜单授权）
export function updateRole(data: SysRole) {
  return request.put<ApiResponse<null>>('/system/role', data)
}

export function delRole(roleIds: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/system/role/${roleIds.join(',')}`)
}

export function changeRoleStatus(roleId: number, status: string) {
  return request.put<ApiResponse<null>>('/system/role/changeStatus', { roleId, status })
}

// 角色已授权菜单树：{ checkedKeys, menus } 平铺顶层（路径在 menu 控制器下）
export function roleMenuTreeselect(roleId: number) {
  return request.get<RoleMenuTreeResult>(`/system/menu/roleMenuTreeselect/${roleId}`)
}

// ============ 菜单管理 ============

// 菜单平铺列表（前端组树）
export function listMenu(params?: PageQuery) {
  return request.get<ApiResponse<SysMenu[]>>('/system/menu/list', { params })
}

export function getMenu(menuId: number) {
  return request.get<ApiResponse<SysMenu>>(`/system/menu/${menuId}`)
}

export function addMenu(data: SysMenu) {
  return request.post<ApiResponse<null>>('/system/menu', data)
}

export function updateMenu(data: SysMenu) {
  return request.put<ApiResponse<null>>('/system/menu', data)
}

export function delMenu(menuId: number) {
  return request.delete<ApiResponse<null>>(`/system/menu/${menuId}`)
}

// 菜单下拉树
export function menuTreeselect() {
  return request.get<ApiResponse<TreeSelect[]>>('/system/menu/treeselect')
}

// 批量保存同级菜单排序（拖拽排序：[{ menuId, orderNum }]）
export function sortMenu(data: Pick<SysMenu, 'menuId' | 'orderNum'>[]) {
  return request.put<ApiResponse<null>>('/system/menu/sort', data)
}

// ============ 通知公告 ============

export function listNotice(params: PageQuery) {
  return request.list<SysNotice>('/system/notice/list', { params })
}

export function getNotice(noticeId: number) {
  return request.get<ApiResponse<SysNotice>>(`/system/notice/${noticeId}`)
}

export function addNotice(data: SysNotice) {
  return request.post<ApiResponse<null>>('/system/notice', data)
}

export function updateNotice(data: SysNotice) {
  return request.put<ApiResponse<null>>('/system/notice', data)
}

export function delNotice(noticeIds: number[]) {
  return request.delete<ApiResponse<null>>(`/system/notice/${noticeIds.join(',')}`)
}

// ============ 字典类型 ============

export function listDictType(params: PageQuery) {
  return request.list<SysDictType>('/system/dict/type/list', { params })
}

export function getDictType(dictId: number) {
  return request.get<ApiResponse<SysDictType>>(`/system/dict/type/${dictId}`)
}

export function addDictType(data: SysDictType) {
  return request.post<ApiResponse<null>>('/system/dict/type', data)
}

export function updateDictType(data: SysDictType) {
  return request.put<ApiResponse<null>>('/system/dict/type', data)
}

export function delDictType(dictIds: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/system/dict/type/${dictIds.join(',')}`)
}

// 刷新字典缓存（注意为 DELETE 方法）
export function refreshDictCache() {
  return request.delete<ApiResponse<null>>('/system/dict/type/refreshCache')
}

// ============ 字典数据 ============

export function listDictData(params: PageQuery & { dictType?: string }) {
  return request.list<DictData>('/system/dict/data/list', { params })
}

export function addDictData(data: DictData) {
  return request.post<ApiResponse<null>>('/system/dict/data', data)
}

export function updateDictData(data: DictData) {
  return request.put<ApiResponse<null>>('/system/dict/data', data)
}

export function delDictData(dictCodes: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/system/dict/data/${dictCodes.join(',')}`)
}

// ============ 参数配置 ============

export function listConfig(params: PageQuery) {
  return request.list<SysConfig>('/system/config/list', { params })
}

export function getConfig(configId: number) {
  return request.get<ApiResponse<SysConfig>>(`/system/config/${configId}`)
}

export function addConfig(data: SysConfig) {
  return request.post<ApiResponse<null>>('/system/config', data)
}

export function updateConfig(data: SysConfig) {
  return request.put<ApiResponse<null>>('/system/config', data)
}

export function delConfig(configIds: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/system/config/${configIds.join(',')}`)
}

// 刷新参数缓存（DELETE 方法）
export function refreshConfigCache() {
  return request.delete<ApiResponse<null>>('/system/config/refreshCache')
}

// ============ 文件管理 ============

export function listFile(params: PageQuery) {
  return request.list<SysFile>('/system/file/list', { params })
}

export function delFile(fileIds: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/system/file/${fileIds.join(',')}`)
}

// 获取文件访问地址（云存储为签名临时地址，local 为 /profile/upload/...）
export function getFileUrl(fileId: number) {
  return request.get<FileUrlResult>(`/system/file/${fileId}/url`)
}

// 上传文件（FormData：file + 可选 type）
export function uploadFile(formData: FormData) {
  return request.post<FileUploadResult>('/system/file/upload', formData)
}

// ============ 存储配置 ============

export function listOssConfig(params: PageQuery) {
  return request.list<SysOssConfig>('/system/oss/config/list', { params })
}

export function getOssConfig(ossConfigId: number) {
  return request.get<ApiResponse<SysOssConfig>>(`/system/oss/config/${ossConfigId}`)
}

export function addOssConfig(data: SysOssConfig) {
  return request.post<ApiResponse<null>>('/system/oss/config', data)
}

// 编辑（secretKey 回显为 ****** 掩码，原样回传后端识别掩码跳过更新）
export function updateOssConfig(data: SysOssConfig) {
  return request.put<ApiResponse<null>>('/system/oss/config', data)
}

export function delOssConfig(ossConfigIds: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/system/oss/config/${ossConfigIds.join(',')}`)
}

// 设为默认存储
export function setOssDefault(configKey: string) {
  return request.put<ApiResponse<null>>(`/system/oss/config/default/${configKey}`)
}

// ============ 在线用户 ============

export function listOnline(params: PageQuery) {
  return request.list<SysUserOnline>('/monitor/online/list', { params })
}

// 强退
export function forceLogout(tokenId: string) {
  return request.delete<ApiResponse<null>>(`/monitor/online/${tokenId}`)
}

// ============ 操作日志 ============

export function listOperLog(params: PageQuery) {
  return request.list<SysOperLog>('/monitor/operlog/list', { params })
}

export function delOperLog(operIds: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/monitor/operlog/${operIds.join(',')}`)
}

export function cleanOperLog() {
  return request.delete<ApiResponse<null>>('/monitor/operlog/clean')
}

// ============ 登录日志 ============

export function listLogininfor(params: PageQuery) {
  return request.list<SysLogininfor>('/monitor/logininfor/list', { params })
}

export function delLogininfor(infoIds: Array<number | string>) {
  return request.delete<ApiResponse<null>>(`/monitor/logininfor/${infoIds.join(',')}`)
}

export function cleanLogininfor() {
  return request.delete<ApiResponse<null>>('/monitor/logininfor/clean')
}

// 解锁（清除该用户的 Redis 登录重试锁定）
export function unlockLogininfor(userName: string) {
  return request.get<ApiResponse<null>>(`/monitor/logininfor/unlock/${userName}`)
}

// ============ 缓存监控 ============

// 缓存监控概览：data = { info, dbSize, commandStats }
export function getCacheInfo() {
  return request.get<ApiResponse<CacheInfo>>('/monitor/cache')
}

// 缓存名称列表
export function getCacheNames() {
  return request.get<ApiResponse<SysCache[]>>('/monitor/cache/getNames')
}

// 指定缓存名称下的键列表
export function getCacheKeys(cacheName: string) {
  return request.get<ApiResponse<string[]>>(`/monitor/cache/getKeys/${cacheName}`)
}

// 键内容
export function getCacheValue(cacheName: string, cacheKey: string) {
  return request.get<ApiResponse<SysCache>>(`/monitor/cache/getValue/${cacheName}/${cacheKey}`)
}

export function clearCacheName(cacheName: string) {
  return request.delete<ApiResponse<null>>(`/monitor/cache/clearCacheName/${cacheName}`)
}

export function clearCacheKey(cacheKey: string) {
  return request.delete<ApiResponse<null>>(`/monitor/cache/clearCacheKey/${cacheKey}`)
}

export function clearCacheAll() {
  return request.delete<ApiResponse<null>>('/monitor/cache/clearCacheAll')
}

// 统一导出（业务侧便捷引用）
export type { ApiResponse, PageQuery }
