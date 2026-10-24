// 字典组合式函数：useDict('sys_normal_disable', ...)
// - 进程内 Map 缓存（同一类型只请求一次，多个组件共享）
// - 返回 Record<type, Ref<DictData[]>>，模板中可直接使用
import { getDicts } from '@/api/system'
import type { DictData } from '@/types/api'

// 已完成加载的字典缓存
const dictCache = new Map<string, DictData[]>()
// 进行中的请求（并发去重）
const dictPending = new Map<string, Promise<DictData[]>>()

function loadDict(dictType: string): Promise<DictData[]> {
  const cached = dictCache.get(dictType)
  if (cached) return Promise.resolve(cached)

  let pending = dictPending.get(dictType)
  if (!pending) {
    pending = getDicts(dictType)
      .then((res) => {
        const list = res.data ?? []
        dictCache.set(dictType, list)
        dictPending.delete(dictType)
        return list
      })
      .catch((err) => {
        dictPending.delete(dictType)
        throw err
      })
    dictPending.set(dictType, pending)
  }
  return pending
}

// 泛型映射返回：useDict('sys_oper_type') 的解构结果不再被 noUncheckedIndexedAccess 标记为可 undefined
export function useDict<T extends string>(...types: T[]): { [K in T]: Ref<DictData[]> } {
  const result: Record<string, Ref<DictData[]>> = {}
  for (const type of types) {
    const data = ref<DictData[]>([])
    const cached = dictCache.get(type)
    if (cached) {
      data.value = cached
    } else {
      loadDict(type)
        .then((list) => {
          data.value = list
        })
        .catch((err) => {
          console.warn(`[dict] 字典 ${type} 加载失败`, err)
        })
    }
    result[type] = data
  }
  return result as { [K in T]: Ref<DictData[]> }
}
