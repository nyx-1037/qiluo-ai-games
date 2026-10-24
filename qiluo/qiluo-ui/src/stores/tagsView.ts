// 多标签页（TagsView）状态：visitedViews 已访问页签、cachedViews keep-alive 缓存名单
// sessionStorage 持久化（'ql-tags'）：每次数组变动后按白名单字段序列化写回
// 消费约定：view.name 为空时不进 cachedViews；affix 页签在 delOthers/delLeft/delRight/delAll 中豁免删除
import router from '@/router'
import { STORAGE_KEYS } from '@/constants/common'

export interface TagView {
  name?: string
  path: string
  fullPath: string
  title: string
  noCache?: boolean
  affix?: boolean
  icon?: string
}

// restore 时无 name 的兜底白名单（静态路由 name 不稳定场景）
const RESTORE_PATH_WHITELIST = ['/dashboard']

// 持久化白名单字段（序列化时仅保留这些键，过滤运行期附加字段）
const PERSIST_FIELDS: Array<keyof TagView> = [
  'name',
  'path',
  'fullPath',
  'title',
  'noCache',
  'affix',
  'icon',
]

export const useTagsViewStore = defineStore('tagsView', () => {
  const TAGS_KEY = STORAGE_KEYS.TAGS

  const visitedViews = ref<TagView[]>([])
  const cachedViews = ref<string[]>([])

  function persist() {
    const data = visitedViews.value.map((view) => {
      const item: Record<string, unknown> = {}
      for (const field of PERSIST_FIELDS) {
        if (view[field] !== undefined) item[field] = view[field]
      }
      return item
    })
    sessionStorage.setItem(TAGS_KEY, JSON.stringify(data))
  }

  /** 新增页签：visitedViews 按 path 去重；有 name 且未禁缓存时按 name 去重进 cachedViews */
  function addView(view: TagView) {
    if (!visitedViews.value.some((v) => v.path === view.path)) {
      visitedViews.value.push(view)
    }
    if (view.name && !view.noCache && !cachedViews.value.includes(view.name)) {
      cachedViews.value.push(view.name)
    }
    persist()
  }

  /** 删除页签：visited 按 path 删、cached 按 name 删，成对删除 */
  function delView(view: TagView) {
    const vi = visitedViews.value.findIndex((v) => v.path === view.path)
    if (vi > -1) visitedViews.value.splice(vi, 1)
    if (view.name) {
      const ci = cachedViews.value.indexOf(view.name)
      if (ci > -1) cachedViews.value.splice(ci, 1)
    }
    persist()
  }

  /** 删除其他页签：保留自身与 affix 页签；cached 只留自身 name */
  function delOthersViews(view: TagView) {
    visitedViews.value = visitedViews.value.filter((v) => v.affix || v.path === view.path)
    cachedViews.value = view.name && !view.noCache ? [view.name] : []
    persist()
  }

  /** 删除左侧页签：豁免 affix，cached 成对删对应 name */
  function delLeftViews(view: TagView) {
    const index = visitedViews.value.findIndex((v) => v.path === view.path)
    if (index <= 0) return
    const removed = visitedViews.value.filter((v, i) => i < index && !v.affix)
    visitedViews.value = visitedViews.value.filter((v, i) => i >= index || v.affix)
    for (const item of removed) {
      if (item.name) {
        const ci = cachedViews.value.indexOf(item.name)
        if (ci > -1) cachedViews.value.splice(ci, 1)
      }
    }
    persist()
  }

  /** 删除右侧页签：豁免 affix，cached 成对删对应 name */
  function delRightViews(view: TagView) {
    const index = visitedViews.value.findIndex((v) => v.path === view.path)
    if (index === -1) return
    const removed = visitedViews.value.filter((v, i) => i > index && !v.affix)
    visitedViews.value = visitedViews.value.filter((v, i) => i <= index || v.affix)
    for (const item of removed) {
      if (item.name) {
        const ci = cachedViews.value.indexOf(item.name)
        if (ci > -1) cachedViews.value.splice(ci, 1)
      }
    }
    persist()
  }

  /** 删除全部页签：仅保留 affix 页签，cached 清空 */
  function delAllViews() {
    visitedViews.value = visitedViews.value.filter((v) => v.affix)
    cachedViews.value = []
    persist()
  }

  /** 更新已访问页签（query 变化导致的 fullPath/title 变化同步；按 path 定位） */
  function updateVisitedView(view: TagView) {
    const target = visitedViews.value.find((v) => v.path === view.path)
    if (!target) return
    target.fullPath = view.fullPath
    target.title = view.title
    persist()
  }

  /** 清空（登出 / 切换账号）：两数组清空并移除持久化数据 */
  function reset() {
    visitedViews.value = []
    cachedViews.value = []
    sessionStorage.removeItem(TAGS_KEY)
  }

  /** 恢复（应用启动）：读 sessionStorage 逐条校验后还原 visitedViews，
   *  name 须已注册（router.hasRoute）或 path 落在白名单；cachedViews 由 visitedViews 过滤重建 */
  function restore() {
    try {
      const raw = sessionStorage.getItem(TAGS_KEY)
      if (!raw) return
      const saved = JSON.parse(raw) as unknown
      if (!Array.isArray(saved)) return
      const restored: TagView[] = []
      for (const item of saved) {
        if (!item || typeof item !== 'object') continue
        const v = item as Partial<TagView>
        if (typeof v.path !== 'string' || typeof v.fullPath !== 'string' || typeof v.title !== 'string') {
          continue
        }
        const valid = (v.name ? router.hasRoute(v.name) : false) || RESTORE_PATH_WHITELIST.includes(v.path)
        if (!valid) continue
        restored.push(v as TagView)
      }
      visitedViews.value = restored
      cachedViews.value = restored
        .filter((v) => v.name && !v.noCache)
        .map((v) => v.name as string)
      persist()
    } catch {
      // 恢复失败（JSON 损坏等）：保持空态
    }
  }

  return {
    visitedViews,
    cachedViews,
    addView,
    delView,
    delOthersViews,
    delLeftViews,
    delRightViews,
    delAllViews,
    updateVisitedView,
    reset,
    restore,
  }
})
