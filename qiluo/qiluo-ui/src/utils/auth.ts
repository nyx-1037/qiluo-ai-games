// Token 存取（js-cookie 持久化，键名统一在 constants/common.ts 管理）
import Cookies from 'js-cookie'
import { STORAGE_KEYS } from '@/constants/common'

const TokenKey = STORAGE_KEYS.TOKEN

export function getToken(): string | undefined {
  return Cookies.get(TokenKey)
}

export function setToken(token: string) {
  return Cookies.set(TokenKey, token)
}

export function removeToken() {
  return Cookies.remove(TokenKey)
}
