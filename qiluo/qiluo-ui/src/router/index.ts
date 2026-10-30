// 路由：静态常量路由 + 全局前置守卫（动态路由由守卫内 addRoute 注入）
import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'

// 布局延迟导入，断开 Layout → permission → router 的初始化环。
import { useUserStore } from '@/stores/user'
import { usePermissionStore } from '@/stores/permission'
import { useSettingsStore } from '@/stores/settings'
import { useSiteStore } from '@/stores/site'

// 静态路由：登录页 / 注册页 / 404 / 根布局（根布局 children 中的 dashboard 为占位首页，
// 动态菜单路由由守卫追加到根布局之外的顶级）
export const constantRoutes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login.vue'),
    meta: { title: '登录' },
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('@/views/register.vue'),
    meta: { title: '注册' },
  },
  {
    path: '/404',
    name: 'NotFound',
    component: () => import('@/views/error/404.vue'),
    meta: { title: '404' },
  },
  {
    path: '/',
    component: () => import('@/layout/index.vue'),
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/dashboard/index.vue'),
        meta: { title: '首页', affix: true },
      },
      {
        // 页面内刷新中转：tags 栏“刷新”按钮先跳 /redirect?to=... 再 replace 回原地址，
        // 触发组件重建（keep-alive 缓存不命中同名路由）
        path: 'redirect',
        name: 'Redirect',
        component: () => import('@/views/redirect/index.vue'),
        meta: { title: '刷新中' },
      },
      {
        path: 'user/profile',
        name: 'UserProfile',
        component: () => import('@/views/system/user/profile/index.vue'),
        meta: { title: '个人中心' },
      },
    ],
  },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: constantRoutes,
})

// 免登录白名单（/register 是否可用由后端 sys.account.registerEnabled 开关控制，页面自身可达）
const whiteList = ['/login', '/register']

// 动态路由管理：记录已注册的动态路由 name（登出时逐一移除，防止切换账号后旧用户页面越权可见）
// vue-router 5 的 RouteRecordName = string | symbol
const dynamicRouteNames: Array<string | symbol> = []
// 404 兜底路由只能在动态路由生成后添加，否则会吞掉后注册的动态路由；标记位防止重复注册
let notFoundFallbackAdded = false

router.beforeEach(async (to) => {
  const userStore = useUserStore()
  const permissionStore = usePermissionStore()

  // 已携带 token
  if (userStore.token) {
    if (to.path === '/login') {
      return '/'
    }
    // 有 token 但尚未拉取过用户信息：拉取 getInfo + 生成动态路由，然后重新进入目标路由。
    // 判断依据是 infoLoaded 而非 roles.length——自助注册用户可以没有任何角色，
    // 以角色数判断会让无角色用户陷入"getInfo → replace → 再 getInfo"的无限重定向（vue-router 中止导航 → 白屏）
    if (!userStore.infoLoaded) {
      try {
        await userStore.getInfo()
        const dynamicRoutes = await permissionStore.generateRoutes()
        for (const route of dynamicRoutes) {
          router.addRoute(route)
          if (route.name) {
            dynamicRouteNames.push(route.name)
          }
        }
        // 404 兜底：动态路由全部注册完后再添加，确保匹配不到的路径重定向 /404
        if (!notFoundFallbackAdded) {
          router.addRoute({ path: '/:pathMatch(.*)*', name: 'NotFoundFallback', redirect: '/404' })
          notFoundFallbackAdded = true
        }
        // addRoute 后当前导航匹配不到新路由，需要 replace 重新解析
        return { ...to, replace: true }
      } catch (error) {
        console.error('[router] 初始化用户信息失败', error)
        await userStore.logOut()
        permissionStore.reset()
        return `/login?redirect=${encodeURIComponent(to.fullPath)}`
      }
    }
    return true
  }

  // 无 token：白名单放行，其余全部去登录页并记录回跳地址
  if (whiteList.includes(to.path)) {
    return true
  }
  return `/login?redirect=${encodeURIComponent(to.fullPath)}`
})

/** 清除动态路由（登出 / 切换账号时调用；幂等）。404 兜底路由保留，重登后不重复注册 */
export function resetRouter() {
  for (const name of dynamicRouteNames) {
    if (router.hasRoute(name)) {
      router.removeRoute(name)
    }
  }
  dynamicRouteNames.length = 0
}

// 页面标题：dynamicTitle 开启时标题随页面变化，关闭时固定为站点名；
// 站点名来自 /site/config（sys.site.title），store 拉取失败回落内置默认
router.afterEach((to) => {
  const settingsStore = useSettingsStore()
  const siteStore = useSiteStore()
  // siteStore 自带默认值，非空
  const siteTitle = siteStore.siteTitle
  if (settingsStore.dynamicTitle) {
    document.title = to.meta.title ? `${to.meta.title} · ${siteTitle}` : siteTitle
  } else {
    document.title = siteTitle
  }
})

export default router
