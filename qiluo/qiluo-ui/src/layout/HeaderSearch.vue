<script setup lang="ts">
import type { AutoCompleteInst, AutoCompleteOption } from 'naive-ui'
import { usePermissionStore } from '@/stores/permission'
import type { MenuItem } from '@/types/api'

// 头部菜单搜索：拍平 sidebarMenus → auto-complete 选项
// label 一律用纯字符串（规避 naive-ui render() 不接受 VNode 对象的历史缺陷 A7-b）
interface FlatMenu {
  /** titlePath.join(' / ')，如 "系统管理 / 用户管理" */
  label: string
  fullPath: string
  isExternal: boolean
  link?: string
}

const route = useRoute()
const router = useRouter()
const permissionStore = usePermissionStore()

const keyword = ref('')
const inputRef = ref<AutoCompleteInst | null>(null)

// 相对路径拼接：外链或以 / 开头的路径原样返回，否则拼父路径并压缩连续斜杠
// （与 layout/index.vue 的 resolvePath 保持同一套语义）
function resolvePath(parentPath: string, path: string): string {
  if (/^https?:\/\//.test(path) || path.startsWith('/')) {
    return path
  }
  return `${parentPath}/${path}`.replace(/\/{2,}/g, '/')
}

const flatMenus = computed<FlatMenu[]>(() => {
  const result: FlatMenu[] = []

  function walk(menus: MenuItem[], parentPath: string, titlePath: string[]) {
    for (const menu of menus) {
      // 跳过 hidden 与无标题节点
      if (menu.hidden || !menu.meta?.title) continue
      const fullPath = resolvePath(parentPath, menu.path)
      const link = menu.meta?.link
      const isExternal = Boolean(link && /^https?:\/\//.test(link))
      const titles = [...titlePath, menu.meta.title]
      result.push({ label: titles.join(' / '), fullPath, isExternal, link })
      if (menu.children?.length) {
        walk(menu.children, fullPath, titles)
      }
    }
  }

  walk(permissionStore.sidebarMenus, '', [])
  return result
})

const options = computed<AutoCompleteOption[]>(() => {
  const kw = keyword.value.trim()
  if (!kw) return []
  return flatMenus.value
    .filter((m) => m.label.includes(kw) || m.fullPath.includes(kw))
    .slice(0, 20)
    // label 为纯字符串：naive-ui 内部 render() 只处理 function/string/number
    .map((m) => ({ label: m.label, value: m.fullPath }))
})

function handleSelect(path: string) {
  const menu = flatMenus.value.find((m) => m.fullPath === path)
  if (menu?.isExternal) {
    // 外链：新窗口打开，不走路由
    if (menu.link) {
      window.open(menu.link, '_blank', 'noopener')
    }
  } else if (path !== route.path) {
    router.push(path)
  }
  keyword.value = ''
  inputRef.value?.blur()
}
</script>

<template>
  <n-auto-complete
    ref="inputRef"
    v-model:value="keyword"
    :options="options"
    placeholder="搜索菜单"
    size="small"
    clearable
    class="header-search"
    @select="handleSelect"
  />
</template>

<style lang="scss" scoped>
.header-search {
  width: 200px;
}
</style>
