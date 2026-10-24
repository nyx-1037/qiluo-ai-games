import 'vue-router'

// 路由 meta 扩展声明
declare module 'vue-router' {
  interface RouteMeta {
    /** 菜单/页面标题 */
    title?: string
    /** 菜单图标（批次 8 接入图标渲染前可省略） */
    icon?: string
    /** 是否不缓存页面 */
    noCache?: boolean
  }
}
