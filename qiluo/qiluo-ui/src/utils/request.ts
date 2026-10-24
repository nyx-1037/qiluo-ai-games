// axios 请求封装
// - baseURL 取自环境变量 VITE_APP_BASE_API（开发环境为 /dev-api，由 vite proxy 转发）
// - 请求拦截器注入 Authorization: Bearer <token>
// - 响应拦截器统一处理业务码：非 200 弹错；401 清理登录态并跳转 /login；
//   429 转入限流验证码守卫（弹滑块→验证→自动重试一次）；423 已封禁弹错拒绝；二进制流直接透传
import axios from 'axios'
import type { AxiosRequestConfig } from 'axios'

import { getToken, removeToken } from '@/utils/auth'
import { CODE } from '@/constants/common'
import { handleCaptchaRequired, registerRetryExecutor } from '@/utils/rateLimitGuard'
import type { ApiResponse, TableDataInfo } from '@/types/api'

// window.$message 由 App.vue 挂载（跟随全局主题）；拦截器/守卫等非组件上下文通过它弹错
function notifyError(content: string) {
  if (window.$message) {
    window.$message.error(content)
  } else {
    console.warn(`[request] ${content}`)
  }
}

const service = axios.create({
  baseURL: import.meta.env.VITE_APP_BASE_API,
  timeout: 30000,
})

// 限流验证码守卫通过原实例重试验证通过后的请求（函数内调用，避免循环引用）
registerRetryExecutor((config) => service.request(config as AxiosRequestConfig))

// 请求拦截器
service.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// 是否已提示过登录过期，避免并发请求重复弹错/跳转
let isRelogin = false

// 响应拦截器
service.interceptors.response.use(
  (response) => {
    // 下载流（blob / arraybuffer）直接透传
    const responseType = response.request?.responseType
    if (responseType === 'blob' || responseType === 'arraybuffer') {
      return response.data
    }

    const res = response.data as ApiResponse
    // 无 code 的响应（如静态资源）直接返回
    if (res.code === undefined) {
      return res
    }

    if (res.code === CODE.UNAUTHORIZED) {
      if (!isRelogin) {
        isRelogin = true
        notifyError('登录状态已过期，请重新登录')
        removeToken()
        // 回到登录页后允许再次提示
        setTimeout(() => {
          isRelogin = false
        }, 1000)
        const redirect = encodeURIComponent(location.pathname + location.search)
        if (location.pathname !== '/login') {
          location.href = `/login?redirect=${redirect}`
        }
      }
      return Promise.reject(new Error(res.msg || '未授权'))
    }

    if (res.code === CODE.TOO_MANY_REQUESTS) {
      // 达到验证线：排队等待全局滑块验证，通过后自动重试（守卫内部处理，弹错交给弹窗组件）
      return handleCaptchaRequired(response.config)
    }

    if (res.code === CODE.LOCKED) {
      // 达到封禁线：IP/用户已被临时封禁，提示后拒绝（封禁到期自动恢复）
      notifyError(res.msg || '请求过于频繁，已被临时封禁')
      return Promise.reject(new Error(res.msg || '请求过于频繁，已被临时封禁'))
    }

    if (res.code !== CODE.SUCCESS) {
      notifyError(res.msg || '请求失败')
      return Promise.reject(new Error(res.msg || '请求失败'))
    }

    return res
  },
  (error) => {
    let msg = error.message || '网络异常'
    if (msg === 'Network Error') {
      msg = '网络连接异常'
    } else if (msg.includes('timeout')) {
      msg = '请求超时'
    } else if (msg.includes('Request failed with status code')) {
      msg = `接口请求失败[${error.response?.status ?? ''}]`
    }
    notifyError(msg)
    return Promise.reject(error)
  },
)

// 泛型便捷方法：T 为完整响应类型（默认 ApiResponse<unknown>；
// 顶层平铺字段的接口传入扩展类型如 InfoResult/RoleMenuTreeResult，
// data 包裹的接口传 ApiResponse<载荷>）
const request = {
  get<T = ApiResponse<unknown>>(url: string, config?: AxiosRequestConfig) {
    return service.get<unknown, T>(url, config)
  },
  post<T = ApiResponse<unknown>>(url: string, data?: unknown, config?: AxiosRequestConfig) {
    return service.post<unknown, T>(url, data, config)
  },
  put<T = ApiResponse<unknown>>(url: string, data?: unknown, config?: AxiosRequestConfig) {
    return service.put<unknown, T>(url, data, config)
  },
  delete<T = ApiResponse<unknown>>(url: string, config?: AxiosRequestConfig) {
    return service.delete<unknown, T>(url, config)
  },
  /** 分页列表请求（TableDataInfo：{ total, rows }） */
  list<T = unknown>(url: string, config?: AxiosRequestConfig) {
    return service.get<unknown, TableDataInfo<T>>(url, config)
  },
  /** 下载二进制流（如 Excel 导出） */
  download(url: string, data?: unknown, config?: AxiosRequestConfig) {
    return service.post<unknown, Blob>(url, data, {
      responseType: 'blob',
      ...config,
    })
  },
}

export default request
