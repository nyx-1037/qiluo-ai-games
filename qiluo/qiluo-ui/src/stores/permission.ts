// 动态路由状态
// 设计要点：摒弃传统实现的三重深拷贝（filterAsyncRouter / generateRoutes / 重新遍历拼树），
// getRouters 返回一份菜单树，两处轻量消费：
//   1) sidebarMenus —— 原始树直接供侧边菜单渲染（渲染时跳过 hidden）
//   2) filterAsyncRouter —— 单次递归映射为 vue-router 路由树并 addRoute
// 布局与 store 相互引用，注册时使用懒加载避免模块初始化循环。
import { getRouters } from '@/api/login'
import { resetRouter } from '@/router'
import type { MenuItem } from '@/types/api'
import type { RouteRecordRaw } from 'vue-router'

// 视图组件懒加载注册表（key 形如 '/src/views/system/user/index.vue'）
const viewModules = import.meta.glob('@/views/**/*.vue')

// 后端 component 字段（如 'system/user/index'）→ 视图懒加载函数
function loadView(component?: string): RouteRecordRaw['component'] {
  if (!component || component === 'Layout') return undefined
  const normalized = component.replace(/^\//, '').replace(/\.vue$/, '')
  const loader = viewModules[`/src/views/${normalized}.vue`]
  if (!loader) {
    console.warn(`[permission] 未找到视图组件: /src/views/${normalized}.vue`)
    return undefined
  }
  return loader
}

// 后端菜单树 → vue-router 路由树（单次递归，无深拷贝）
function filterAsyncRouter(menus: MenuItem[]): RouteRecordRaw[] {
  const routes: RouteRecordRaw[] = []
  for (const menu of menus) {
    // hidden 仅控制菜单展示；已经后端授权的详情和对局页仍须注册路由。
    // 外链菜单（http/https 开头）：仅保留在侧边菜单中（由侧边栏以 <a target="_blank"> 渲染），不注册为路由
    if (/^https?:\/\//i.test(menu.path)) continue
    // vue-router 5 的 RouteRecordRaw 为严格判别联合：
    // - SingleView：有 component，redirect/children 均为 never
    // - SingleViewWithChildren：有 children，component/redirect 可选
    // - Redirect：有 redirect，component 为 never
    // 因此必须按分支构造，避免 undefined 字段破坏类型匹配
    const base = {
      path: menu.path,
      name: menu.name,
      meta: menu.meta,
    }
    // 三分支特判：Layout/ParentView 为布局层协议名，不能落入 viewModules 查找
    const component =
      menu.component === 'Layout'
        ? () => import('@/layout/index.vue')
        : menu.component === 'ParentView'
          ? () => import('@/layout/ParentView.vue')
          : loadView(menu.component)
    const children = menu.children?.length ? filterAsyncRouter(menu.children) : undefined

    // ParentView 中间层拍平（只作用于本返回的注册用路由树，
    // sidebarMenus 原树绝不动）：component 指向 ParentView 的节点仅为多级菜单的可视层级，
    // 是 vue-router 的冗余中间层——将其 children 的 path 前缀化本层 path 后上提到本层位置，
    // 丢弃 ParentView 节点本身（其 redirect 随中间层一并丢弃）。
    // 嵌套 ParentView 已在递归中先拍平（孙级 path 已含子层前缀），此处追加本层前缀即得完整链路
    if (menu.component === 'ParentView' && children?.length) {
      const prefix = menu.path.endsWith('/') ? menu.path : `${menu.path}/`
      for (const child of children) {
        // 子 path 已是绝对路径（'/' 开头）时不重复前缀化
        if (!child.path.startsWith('/')) {
          child.path = `${prefix}${child.path}`
        }
      }
      routes.push(...children)
      continue
    }

    let route: RouteRecordRaw
    if (children?.length) {
      // 目录节点：component（Layout / 视图）与 redirect 均可选
      if (component && menu.redirect) {
        route = { ...base, component, children, redirect: menu.redirect }
      } else if (component) {
        route = { ...base, component, children }
      } else if (menu.redirect) {
        route = { ...base, children, redirect: menu.redirect }
      } else {
        route = { ...base, children }
      }
    } else if (component) {
      // 叶子视图节点：不允许同时携带 redirect
      if (menu.redirect) {
        console.warn(`[permission] 菜单 ${menu.name} 无子路由时忽略 redirect`)
      }
      route = { ...base, component }
    } else if (menu.redirect) {
      // 纯跳转节点
      route = { ...base, redirect: menu.redirect }
    } else {
      console.warn(`[permission] 菜单 ${menu.name} 缺少 component 与 redirect，已跳过`)
      continue
    }
    routes.push(route)
  }
  return routes
}

// 首页常量菜单项：/dashboard 是常量路由（router/index.ts，meta.affix），后端菜单树不含它，
// 侧边栏需常驻入口，故在 sidebarMenus 头部并入。注意仅影响侧边栏渲染，filterAsyncRouter
// 仍消费原始 menuTree，不会重复注册路由。icon 走 'dashboard' 字典值（ICON_MAP 已映射
// HomeOutline，见 menu-icon.ts）；label 渲染由 layout 的 toMenuOptions 渲染函数路径承担
// （naive-ui label 禁传 VNode 对象）
function withHomeMenu(menus: MenuItem[]): MenuItem[] {
  // 后端若已下发顶层 /dashboard 菜单则不重复注入
  if (menus.some((menu) => menu.path === '/dashboard')) return menus
  return [{ path: '/dashboard', name: 'Dashboard', meta: { title: '首页', icon: 'dashboard' } }, ...menus]
}

export const usePermissionStore = defineStore('permission', () => {
  /** 菜单树（后端原始树，供侧边菜单渲染；hidden 项由渲染层跳过） */
  const sidebarMenus = ref<MenuItem[]>([])
  /** 动态路由是否已生成 */
  const isLoaded = ref(false)

  // 拉取菜单树并构建路由（addRoute 由路由守卫执行，避免循环依赖 router）
  async function generateRoutes(): Promise<RouteRecordRaw[]> {
    const res = await getRouters()
    const menuTree = res.data ?? []
    sidebarMenus.value = withHomeMenu(menuTree)
    isLoaded.value = true
    return filterAsyncRouter(menuTree)
  }

  function reset() {
    sidebarMenus.value = []
    isLoaded.value = false
    // 同步移除已注册的动态路由（幂等），防止切换账号后旧用户页面路由残留越权可见
    resetRouter()
  }

  return { sidebarMenus, isLoaded, generateRoutes, reset }
})
