<script setup lang="ts">
import { h, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { NIcon, type DropdownOption, type MenuOption } from 'naive-ui'

import { useAppStore } from '@/stores/app'
import { useUserStore } from '@/stores/user'
import { usePermissionStore } from '@/stores/permission'
import { useSettingsStore } from '@/stores/settings'
import { useTagsViewStore } from '@/stores/tagsView'
import { useSiteStore } from '@/stores/site'
import { useFriendBadgeStore } from '@/stores/friendBadge'
import type { MenuItem } from '@/types/api'
import { renderIcon, resolveMenuIcon } from '@/utils/menu-icon'
import { useFullscreen } from '@/composables/useFullscreen'
import { useResponsive } from '@/composables/useResponsive'
import { useFriendBadge } from '@/composables/useFriendBadge'
import HeaderSearch from '@/layout/HeaderSearch.vue'
import TagsBar from '@/layout/components/TagsBar.vue'
import SettingsPanel from '@/layout/components/SettingsPanel.vue'
import AppFooter from '@/layout/components/AppFooter.vue'
import {
  ContractOutline,
  ExpandOutline,
  LogInOutline,
  LogOutOutline,
  MenuOutline,
  MoonOutline,
  PersonCircleOutline,
  SettingsOutline,
  SunnyOutline,
} from '@vicons/ionicons5'
import logoUrl from '@/assets/logo.png'

const route = useRoute()
const router = useRouter()
const appStore = useAppStore()
const userStore = useUserStore()
const permissionStore = usePermissionStore()
const settingsStore = useSettingsStore()
const tagsViewStore = useTagsViewStore()
const siteStore = useSiteStore()

// ---------- 好友红点：布局层唯一摘要轮询实例（30s、可见时；403/404 静默停止） ----------
const friendBadgeStore = useFriendBadgeStore()
useFriendBadge()
const friendTotal = computed(() => friendBadgeStore.total)
/** 红点变化播报：首次取得摘要静默，之后仅在总数变化时更新 status 文本。 */
const friendAnnouncement = ref('')
let announcedFriendTotal: number | null = null
watch(() => friendBadgeStore.total, (total) => {
  if (friendBadgeStore.summary === null) return
  const previous = announcedFriendTotal
  announcedFriendTotal = total
  if (previous === null || previous === total) return
  friendAnnouncement.value = total > 0 ? `好友有 ${total} 项待处理` : '好友待处理已清空'
})

// ---------- 界面偏好接线：标签页栏 / Logo 显隐 / 侧边栏反色 / 页脚均由 settings store 驱动 ----------
// 系统设置抽屉：齿轮按钮经 ref.open() 唤起（组件 defineExpose({ open })）
const settingsPanelRef = ref<InstanceType<typeof SettingsPanel> | null>(null)

// 全屏切换（fullscreenchange 监听由 composable 自理，覆盖 F11 / ESC 外部变化）
const { isFullscreen, toggle: toggleFullscreen } = useFullscreen()

// 响应式：移动端（<768 且未强制桌面）下侧边栏变抽屉覆盖层
const { isMobile } = useResponsive()

// 侧边栏收缩：桌面端持久化到 settings（仅图标模式）；移动端恒展开（由抽屉开合控制显隐）
const siderCollapsed = computed(() => !isMobile.value && settingsStore.sidebarCollapsed)
const mobileSidebarOpen = ref(false)

function toggleSidebar() {
  if (isMobile.value) {
    mobileSidebarOpen.value = !mobileSidebarOpen.value
    return
  }
  settingsStore.changeSetting('sidebarCollapsed', !settingsStore.sidebarCollapsed)
}

// 头像展示：/profile/upload/... 相对路径拼 API 前缀（与 profile 页 resolveAvatarUrl 同语义），
// 外链 URL 或空值回落首字徽章
const avatarUrl = computed(() => {
  const avatar = userStore.userInfo?.avatar
  if (!avatar) return ''
  return avatar.startsWith('/') ? import.meta.env.VITE_APP_BASE_API + avatar : avatar
})

// 侧边栏 Logo 图片加载失败时回退为“七”字徽章
const logoFailed = ref(false)

// ---------- 侧边菜单：后端菜单树 → NMenu options（跳过 hidden，相对路径拼接为完整路径） ----------
function resolvePath(parentPath: string, path: string): string {
  if (/^https?:\/\//.test(path) || path.startsWith('/')) {
    return path
  }
  return `${parentPath}/${path}`.replace(/\/{2,}/g, '/')
}

function renderLabel(title: string, link?: string) {
  if (link && /^https?:\/\//.test(link)) {
    // 外链 label：children 必须用字符串而非 { default: () => title } slots 语法——
    // slots 对象仅对组件生效，普通元素会渲染为空 <a>（外链菜单文字为空的根因）；
    // onClick 阻止 <a> 默认导航，避免与 handleMenuSelect 的 window.open 双开新窗口
    return h(
      'a',
      {
        href: link,
        target: '_blank',
        rel: 'noopener noreferrer',
        onClick: (e: MouseEvent) => e.preventDefault(),
      },
      title,
    )
  }
  return title
}

/** 侧栏「好友」菜单标签：文本 + 角标（1–99 数字，>99 显示 99+，aria-hidden）+ sr-only 待处理说明。 */
function renderFriendLabel(title: string, total: number) {
  if (total <= 0) return renderLabel(title)
  return h('span', { class: 'sider-friend-label' }, [
    h('span', { class: 'sider-friend-label__text' }, title),
    h('span', { class: 'sider-friend-label__badge', 'aria-hidden': 'true' }, total > 99 ? '99+' : String(total)),
    h('span', { class: 'sider-friend-label__sr' }, `，${total} 项待处理`),
  ])
}

/** 侧栏折叠（64px）时 NMenu 只渲染图标：把红点挂在图标右上角（仅圆点），保证角标仍易见。 */
function renderFriendIcon(component: Component, total: number) {
  return () => h('span', { class: 'sider-friend-icon' }, [
    h(NIcon, null, { default: () => h(component) }),
    total > 0 ? h('span', { class: 'sider-friend-dot', 'aria-hidden': 'true' }) : null,
  ])
}

// 外链分发表：option.key（fullPath）→ meta.link，供 handleMenuSelect 点击分发用；
// 随 menuOptions 重算而重建（computed 内 clear），避免菜单刷新后残留旧 key
const externalLinks = new Map<string, string>()

function toMenuOptions(menus: MenuItem[], parentPath = '', friendBadge = 0, collapsed = false): MenuOption[] {
  const options: MenuOption[] = []
  for (const menu of menus) {
    if (menu.hidden) continue
    const fullPath = resolvePath(parentPath, menu.path)
    const link = menu.meta?.link
    const isFriends = fullPath.replace(/\/+$/, '') === '/game/friends'
    const title = menu.meta?.title ?? menu.name
    if (link && /^https?:\/\//.test(link)) {
      externalLinks.set(fullPath, link)
    }
    const iconComponent = resolveMenuIcon(menu.meta?.icon)
    const option: MenuOption = {
      key: fullPath,
      // label 必须传【渲染函数】而非 VNode 对象：naive-ui 内部 render() 只处理
      // function/string/number，VNode 对象返回 null（外链菜单文字为空的根因 A7-b）；
      // 内链分支 renderLabel 返回字符串，函数路径同样兼容
      label: () => (isFriends ? renderFriendLabel(title, friendBadge) : renderLabel(title, link)),
      icon: isFriends && collapsed && friendBadge > 0 ? renderFriendIcon(iconComponent, friendBadge) : renderIcon(iconComponent),
    }
    if (isFriends && friendBadge > 0) {
      // 可访问名：包含菜单标题与待处理数量（折叠态同样可读）。
      option.props = { 'aria-label': `${title}，${friendBadge} 项待处理` }
    }
    if (menu.children?.length) {
      const children = toMenuOptions(menu.children, fullPath, friendBadge, collapsed)
      if (children.length) {
        option.children = children
      } else {
        // children 全部隐藏时退化为叶子节点
        option.children = undefined
      }
    }
    options.push(option)
  }
  return options
}

const menuOptions = computed<MenuOption[]>(() => {
  externalLinks.clear()
  return toMenuOptions(permissionStore.sidebarMenus, '', friendTotal.value, siderCollapsed.value)
})

const activeKey = computed(() => route.path)

// 菜单点击分发：外链项（meta.link 为 http(s)）新窗口打开且不 push 路由——
// 路由过滤已保证 http 路径无路由注册，直接 push 会命中 404 兜底
function handleMenuSelect(key: string) {
  const externalLink = externalLinks.get(key)
  if (externalLink) {
    window.open(externalLink, '_blank', 'noopener')
    return
  }
  if (key !== route.path) {
    router.push(key)
  }
}

// 移动端：路由变化即收起抽屉侧栏（覆盖菜单点击 / 页面内跳转两种路径）
watch(
  () => route.path,
  () => {
    mobileSidebarOpen.value = false
  },
)

// ---------- 顶部栏 ----------
const userOptions: DropdownOption[] = [
  { label: '个人中心', key: 'profile', icon: renderIcon(PersonCircleOutline) },
  { type: 'divider', key: 'user-divider' },
  { label: '退出登录', key: 'logout', icon: renderIcon(LogOutOutline) },
]

async function handleUserAction(key: string | number) {
  if (key === 'profile') {
    router.push('/user/profile')
    return
  }
  if (key !== 'logout') return
  await userStore.logOut()
  permissionStore.reset()
  // 登出同步清空多标签页状态（visitedViews / cachedViews + sessionStorage），避免串号残留
  tagsViewStore.reset()
  router.replace('/login')
}

const displayName = computed(
  () => userStore.userInfo?.nickName || userStore.userInfo?.userName || '用户',
)
const initial = computed(() => displayName.value.slice(0, 1).toUpperCase())

// 内容区留白：移动端收窄（16px → 10px）
const contentStyle = computed(() => ({
  padding: isMobile.value ? '10px' : '16px',
  minHeight: '100%',
}))
</script>

<template>
  <n-layout has-sider position="absolute" class="app-layout" :class="{ 'is-mobile-layout': isMobile }">
    <n-layout-sider
      bordered
      :width="220"
      :collapsed="siderCollapsed"
      :collapsed-width="64"
      collapse-mode="width"
      :native-scrollbar="false"
      class="app-sider"
      :class="{ 'sider-open': isMobile && mobileSidebarOpen }"
      :data-side="settingsStore.sidebarInverse ? 'dark' : 'auto'"
    >
      <div v-if="settingsStore.sidebarLogo" class="sider-logo" :class="{ collapsed: siderCollapsed }">
        <img v-if="!logoFailed" class="logo-mark" :src="logoUrl" alt="QiLuo" @error="logoFailed = true" />
        <div v-else class="logo-mark">七</div>
        <div v-show="!siderCollapsed" class="logo-text">
          <span class="logo-title">{{ siteStore.siteName }}</span>
          <span class="logo-sub mono">QILUO AI GAMES</span>
        </div>
      </div>
      <n-menu
        class="sider-menu"
        :options="menuOptions"
        :value="activeKey"
        :indent="18"
        :collapsed-width="64"
        :collapsed-icon-size="20"
        @update:value="handleMenuSelect"
      />
    </n-layout-sider>

    <n-layout class="app-body" content-class="app-body-flow">
      <header class="app-header">
        <div class="header-left">
          <n-button quaternary circle aria-label="切换侧边栏" @click="toggleSidebar">
            <template #icon>
              <n-icon :component="MenuOutline" :size="18" />
            </template>
          </n-button>
          <div class="header-title">{{ route.meta?.title ?? '' }}</div>
        </div>
        <div class="header-actions">
          <div class="hide-mobile">
            <HeaderSearch />
          </div>

          <n-button quaternary circle :aria-label="appStore.isDark ? '切换亮色' : '切换暗色'" @click="appStore.toggleTheme()">
            <template #icon>
              <n-icon :component="appStore.isDark ? SunnyOutline : MoonOutline" :size="18" />
            </template>
          </n-button>

          <div class="hide-mobile">
            <n-tooltip trigger="hover" placement="bottom">
              <template #trigger>
                <n-button quaternary circle :aria-label="isFullscreen ? '退出全屏' : '全屏'" @click="toggleFullscreen()">
                  <template #icon>
                    <n-icon :component="isFullscreen ? ContractOutline : ExpandOutline" :size="18" />
                  </template>
                </n-button>
              </template>
              {{ isFullscreen ? '退出全屏' : '全屏' }}
            </n-tooltip>
          </div>

          <n-tooltip trigger="hover" placement="bottom">
            <template #trigger>
              <n-button quaternary circle aria-label="系统设置" @click="settingsPanelRef?.open()">
                <template #icon>
                  <n-icon :component="SettingsOutline" :size="18" />
                </template>
              </n-button>
            </template>
            系统设置
          </n-tooltip>

          <n-dropdown trigger="click" :options="userOptions" @select="handleUserAction">
            <n-button quaternary class="user-btn">
              <n-avatar v-if="avatarUrl" round :size="24" :src="avatarUrl" />
              <span v-else class="user-avatar">{{ initial }}</span>
              <span class="user-name">{{ displayName }}</span>
            </n-button>
          </n-dropdown>
        </div>
      </header>

      <!-- 标签页栏：自驱动（内部 watch route + restore），tagsView 开关控制显隐 -->
      <TagsBar v-if="settingsStore.tagsView" />

      <!-- 内容区 padding 由 isMobile 驱动（16px/10px），页面 .page 自身无 padding -->
      <n-layout-content class="app-content" :native-scrollbar="false" :content-style="contentStyle">
        <!-- keep-alive 以路由 name 为缓存名单（cachedViews），外链（meta.link）不进缓存 -->
        <router-view v-slot="{ Component, route }">
          <keep-alive :include="tagsViewStore.cachedViews" :max="20">
            <component :is="Component" :key="route.path" v-if="!route.meta.link" />
          </keep-alive>
        </router-view>
      </n-layout-content>

      <!-- 页脚：自消费 footerVisible / footerContent -->
      <AppFooter />
    </n-layout>
  </n-layout>

  <!-- 移动端抽屉遮罩：点击收起侧边栏 -->
  <transition name="fade">
    <div v-if="isMobile" class="sider-mask" :class="{ show: mobileSidebarOpen }" @click="mobileSidebarOpen = false" />
  </transition>

  <!-- 系统设置抽屉：settingsPanelRef.open() 唤起 -->
  <SettingsPanel ref="settingsPanelRef" />

  <!-- 好友红点变化播报（仅总数变化时更新文本；视觉隐藏） -->
  <p class="sider-friend-sr" role="status" aria-live="polite">{{ friendAnnouncement }}</p>
</template>

<style lang="scss" scoped>
// ---------- 侧边栏：light #f0f6ff / dark #171717，签名式配色 ----------
:deep(.app-sider.n-layout-sider) {
  background-color: var(--ql-sidebar-bg);

  &.n-layout-sider--bordered {
    border-right: 1px solid var(--ql-sidebar-border);
  }
}

// ---------- 移动端：侧边栏抽屉化（fixed 覆盖层，脱离 flex 流，内容区占满全宽） ----------
// app-layout 根元素挂 .is-mobile-layout（随 useResponsive 切换），抽屉开合走 transform 动画
.app-layout.is-mobile-layout {
  .app-sider.n-layout-sider {
    position: fixed;
    top: 0;
    bottom: 0;
    left: 0;
    z-index: 1001;
    width: 220px !important;
    max-width: 78vw;
    transform: translateX(-100%);
    transition: transform 0.25s ease;
  }

  .app-sider.n-layout-sider.sider-open {
    transform: translateX(0);
  }
}

// 抽屉遮罩：淡入淡出，位于侧栏之下（z-index 1000 < 1001）
.sider-mask {
  position: fixed;
  inset: 0;
  z-index: 1000;
  background: rgba(0, 0, 0, 0.35);
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.25s ease;

  &.show {
    opacity: 1;
    pointer-events: auto;
  }
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.25s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

// ---------- 侧边栏反色（sidebarInverse → data-side='dark'）----------
// 取值对齐 html.dark 的侧栏变量组（bg #171717 / border #404040 / 文字 eff1f4·e5e5e5·949494），
// light / dark 主题下同套深色呈现；元素级重定义变量，logo / 菜单子树经继承自动换肤
:deep(.app-sider.n-layout-sider[data-side='dark']) {
  --ql-sidebar-bg: #171717;
  --ql-sidebar-border: #404040;
  --ql-text: #eff1f4;
  --ql-text-secondary: #e5e5e5;
  --ql-text-muted: #949494;

  // n-menu 的 --n-* 主题变量由 naive-ui 以内联 style 定义在 .n-menu 根元素上（class 规则盖不过内联样式），
  // 故在更近祖先 .n-menu-item-content 上重定义同名变量，按 CSS 变量就近遮蔽覆盖全部状态取值；
  // 高亮前景走 --ql-primary（light 蓝系 / dark 红系），深底上均可读
  .n-menu-item-content {
    --n-item-text-color: #eff1f4;
    --n-item-text-color-hover: #ffffff;
    --n-item-text-color-active: var(--ql-primary);
    --n-item-text-color-active-hover: var(--ql-primary);
    --n-item-text-color-child-active: var(--ql-primary);
    --n-item-text-color-child-active-hover: var(--ql-primary);
    --n-item-icon-color: #949494;
    --n-item-icon-color-hover: #eff1f4;
    --n-item-icon-color-active: var(--ql-primary);
    --n-item-icon-color-active-hover: var(--ql-primary);
    --n-item-icon-color-child-active: var(--ql-primary);
    --n-item-icon-color-child-active-hover: var(--ql-primary);
    --n-arrow-color: #949494;
    --n-arrow-color-hover: #eff1f4;
    --n-arrow-color-active: var(--ql-primary);
    --n-arrow-color-active-hover: var(--ql-primary);
    --n-arrow-color-child-active: var(--ql-primary);
    --n-arrow-color-child-active-hover: var(--ql-primary);
    --n-item-color-hover: rgba(255, 255, 255, 0.08);
    --n-item-color-active: rgba(255, 255, 255, 0.1);
    --n-item-color-active-hover: rgba(255, 255, 255, 0.14);
  }
}

// ---------- 非反色形态（data-side='auto'）：外科手术式归位父级 child-active 前景 ----------
// 根因：google.ts 主题覆盖 Menu.itemTextColorChildActive(Hover)='#fff'（该取值隐含“child-active 有蓝底”
// 的假设，但 naive-ui 的 child-active 只换前景无背景），经 App.vue 全局 n-config-provider 对全部形态
// 生效并流入 .n-menu 根内联变量 --n-item-text-color-child-active；父级 submenu 标题行同为
// .n-menu-item-content，子项选中时挂 --child-active → 白字直接落在浅色侧栏上不可见
// （data-side='dark' 被上方遮蔽块修复、dark 主题深底白字可读，故缺陷仅在浅侧栏暴露）。
// 修法：仅遮蔽 child-active 前景组为 var(--ql-primary)（light 蓝 #4285f4 / dark 红 #fc2c50，
// 恰为 naive 默认语义 child-active=主色，且与上方 dark 块取值路径一致）；图标/箭头 child-active
// 未被主题覆盖污染（naive 默认即主色），等值遮蔽保持两形态语义对称、防御后续覆盖回归。
// 叶子项 active 态（选中项）图标/文字前景已由 google.ts Menu 覆盖组统一为 menuActiveText，无需在此处理
:deep(.app-sider.n-layout-sider[data-side='auto']) {
  .n-menu-item-content {
    --n-item-text-color-child-active: var(--ql-primary);
    --n-item-text-color-child-active-hover: var(--ql-primary);
    --n-item-icon-color-child-active: var(--ql-primary);
    --n-item-icon-color-child-active-hover: var(--ql-primary);
    --n-arrow-color-child-active: var(--ql-primary);
    --n-arrow-color-child-active-hover: var(--ql-primary);
  }
}

.sider-logo {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 56px;
  padding: 0 16px;
  border-bottom: 1px solid var(--ql-sidebar-border);

  // 收缩态（仅图标）：隐藏文字后徽章居中
  &.collapsed {
    justify-content: center;
    padding: 0;
  }
}

.logo-mark {
  width: 32px;
  height: 32px;
  border-radius: var(--ql-radius-md);
  object-fit: cover;
  background: #fff;
  flex-shrink: 0;
}

// 暗色模式下为 Logo 图片加徽章轮廓（零 box-shadow，用 border 等效实现）
html.dark .logo-mark {
  border: 1px solid rgba(255, 255, 255, 0.12);
}

.logo-text {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}

.logo-title {
  font-size: 14px;
  font-weight: 700;
  color: var(--ql-text);
  white-space: nowrap;
}

.logo-sub {
  font-size: 10px;
  letter-spacing: 0.08em;
  color: var(--ql-text-muted);
}

:deep(.sider-menu) {
  padding: 8px;
  background: transparent;
}

// ---------- 侧栏「好友」红点：展开时数字角标，折叠时图标右上圆点 ----------
:deep(.sider-friend-label) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

:deep(.sider-friend-label__text) {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

:deep(.sider-friend-label__badge) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: var(--ql-danger);
  color: #fff;
  font-size: 11px;
  font-weight: 600;
  line-height: 1;
}

:deep(.sider-friend-label__sr),
.sider-friend-sr {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}

:deep(.sider-friend-icon) {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

:deep(.sider-friend-dot) {
  position: absolute;
  top: -2px;
  right: -4px;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--ql-danger);
}

// ---------- 收缩态图标居中 ----------
// naive 收缩态用内联 padding-left（随 indent 计算）定位图标，64px 栏中图标中心落在 x=40
// 而非栏中心 32（整体偏右 8px，active 色块内偏移尤其明显）。覆盖为 flex 居中，
// 宽度过渡期间图标随内容区平滑移动，不再跳变（!important 对抗内联 padding）
:deep(.app-sider.n-layout-sider--collapsed) .sider-menu {
  .n-menu-item-content {
    display: flex;
    align-items: center;
    justify-content: center;
    padding-left: 0 !important;

    // 收缩态图标绝对定位居中：content 内有 ::before 缩进伪元素、header（flex-grow）、
    // arrow 等多处占位，flex 居中无法生效，直接锚定 content 中心最可靠
    .n-menu-item-content__icon {
      position: absolute;
      left: 50%;
      top: 50%;
      margin: 0;
      transform: translate(-50%, -50%);
    }
  }
}

// ---------- 顶部栏 ----------
:deep(.app-body.n-layout) {
  background-color: var(--ql-bg-body);
}

// 主区纵向流：header / TagsBar / content(flex:1 内部滚动) / footer；
// 滚动容器为 n-layout 的 .n-layout-scroll-container（经 content-class 透出），改 flex column 后
// 页面滚动收敛到 content 内部 Scrollbar，header / TagsBar / footer 固定在文档流
:deep(.app-body-flow) {
  display: flex;
  flex-direction: column;
  height: 100%;
}

:deep(.tags-bar),
:deep(.app-footer) {
  flex-shrink: 0;
}

.app-header {
  height: 52px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px;
  background: var(--ql-bg);
  border-bottom: 1px solid var(--ql-border);
}

.header-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

// 内容区吃掉剩余高度，滚动发生在其内部 Scrollbar（native-scrollbar=false）
.app-content {
  flex: 1;
  min-height: 0;
}

.header-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--ql-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.user-btn {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 10px;
}

.user-avatar {
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--ql-primary);
  color: #fff;
  font-size: 12px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.user-name {
  font-size: 13px;
  color: var(--ql-text);
}

// ---------- 移动端头部精简：隐藏菜单搜索/全屏/用户名文字（app-layout 根挂 .is-mobile-layout） ----------
.app-layout.is-mobile-layout {
  .hide-mobile,
  .user-name {
    display: none;
  }

  .app-header {
    padding: 0 8px;
  }

  .user-btn {
    padding: 0 4px;
  }
}
</style>
