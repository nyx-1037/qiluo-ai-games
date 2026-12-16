// 菜单/操作图标映射：后端 sys_menu.icon 字典值（如 'system'、'log'）→ @vicons/ionicons5 组件
// 渲染约定：Outline 风格 stroke 继承 currentColor，由 NIcon 包裹，颜色随上下文文字色
import { h } from 'vue'
import type { Component } from 'vue'
import type { VNodeChild } from 'vue'
import { NIcon } from 'naive-ui'
import {
  AppsOutline,
  BookOutline,
  ChatbubbleEllipsesOutline,
  ChatbubblesOutline,
  ClipboardOutline,
  CloudOutline,
  CloudUploadOutline,
  CompassOutline,
  CreateOutline,
  DesktopOutline,
  DocumentTextOutline,
  GitNetworkOutline,
  HomeOutline,
  ListOutline,
  LogInOutline,
  OptionsOutline,
  PeopleOutline,
  PersonOutline,
  ServerOutline,
  SettingsOutline,
  SparklesOutline,
  StatsChartOutline,
  WifiOutline,
} from '@vicons/ionicons5'

// sys_menu.icon 字典值 → 图标组件（22 项，组件名已按 node_modules/@vicons/ionicons5/es 核实）
export const ICON_MAP: Record<string, Component> = {
  dashboard: HomeOutline,
  system: SettingsOutline,
  monitor: DesktopOutline,
  guide: CompassOutline,
  user: PersonOutline,
  peoples: PeopleOutline,
  'tree-table': GitNetworkOutline,
  dict: BookOutline,
  edit: CreateOutline,
  log: DocumentTextOutline,
  online: WifiOutline,
  redis: ServerOutline,
  'redis-list': ListOutline,
  form: ClipboardOutline,
  logininfor: LogInOutline,
  upload: CloudUploadOutline,
  server: CloudOutline,
  chat: ChatbubblesOutline,
  sparkles: SparklesOutline,
  message: ChatbubbleEllipsesOutline,
  screen: StatsChartOutline,
  configcenter: OptionsOutline,
  // 游戏空间/游戏广场沿用纯前端版本的星芒图标（与 菜单 icon=game 的数据兼容）
  game: SparklesOutline,
}

// NIcon 包裹渲染。注意必须返回【渲染函数】而非 VNode 对象——naive-ui 内部 render()
// 只处理 function/string/number，传入 VNode 对象会返回 null（label 渲染为空的同源坑）
export function renderIcon(comp: Component): () => VNodeChild {
  return () => h(NIcon, null, { default: () => h(comp) })
}

// 解析菜单图标：未命中（undefined / '#' / 空 / 未知字典值）一律回落 AppsOutline
export function resolveMenuIcon(icon?: string): Component {
  if (!icon || icon === '#') return AppsOutline
  return ICON_MAP[icon] ?? AppsOutline
}
