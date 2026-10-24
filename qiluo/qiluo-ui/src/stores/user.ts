// 用户状态：token 持久化（js-cookie）、登录 / 登出 / 用户信息
import { getToken, removeToken, setToken } from '@/utils/auth'
import { resetRouter } from '@/router'
import { login as loginApi, logout as logoutApi, getInfo as getInfoApi } from '@/api/login'
import type { LoginFormData, UserInfo } from '@/types/api'

export const useUserStore = defineStore('user', () => {
  const token = ref<string>(getToken() ?? '')
  const userInfo = ref<UserInfo | null>(null)
  const roles = ref<string[]>([])
  const permissions = ref<string[]>([])
  // 用户信息是否已成功拉取过。不能用 roles.length 判断"未初始化"——
  // 自助注册用户可能没有任何角色，roles 恒为空数组会让守卫陷入无限 getInfo 循环
  const infoLoaded = ref(false)

  async function login(loginForm: LoginFormData) {
    const res = await loginApi(loginForm)
    // POST /login 返回 { code, msg, token }：token 平铺在顶层
    const jwt = res.token
    if (typeof jwt !== 'string' || !jwt) {
      return Promise.reject(new Error('登录返回中缺少 token'))
    }
    token.value = jwt
    setToken(jwt)
  }

  // 拉取当前用户信息（路由守卫在有 token 且未拉取过信息时调用）
  async function getInfo() {
    const res = await getInfoApi()
    // getInfo 返回 { code, msg, user, roles, permissions }：字段平铺在顶层
    if (!res.user) {
      return Promise.reject(new Error('获取用户信息失败'))
    }
    userInfo.value = res.user
    roles.value = res.roles ?? []
    permissions.value = res.permissions ?? []
    infoLoaded.value = true
  }

  // 退出登录：通知后端 + 清理本地状态
  async function logOut() {
    try {
      await logoutApi()
    } catch {
      // 后端登出失败不阻断本地清理
    }
    resetToken()
  }

  // 仅清理登录态（登出 / 401 场景复用）
  function resetToken() {
    token.value = ''
    userInfo.value = null
    roles.value = []
    permissions.value = []
    infoLoaded.value = false
    removeToken()
    // 移除动态路由，防止切换账号后旧用户页面路由越权可见（幂等）
    resetRouter()
  }

  return { token, userInfo, roles, permissions, infoLoaded, login, getInfo, logOut, resetToken }
})
