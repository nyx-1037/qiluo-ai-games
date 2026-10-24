<script setup lang="ts">
import { CloseOutline, ChevronBackOutline, ChevronForwardOutline } from '@vicons/ionicons5'
import type { DropdownOption } from 'naive-ui'
import { useTagsViewStore } from '@/stores/tagsView'
import type { TagView } from '@/stores/tagsView'

// 标签页栏：visitedViews 渲染 + 左右箭头滚动 + 右键批量关闭 + redirect 桥刷新
// （keep-alive / redirect 路由 / 持久化由基建层注册，本组件只消费 store 契约）
const route = useRoute()
const router = useRouter()
const tagsViewStore = useTagsViewStore()

function isActive(tag: TagView) {
  return tag.fullPath === route.fullPath
}

function handleClick(tag: TagView) {
  if (!isActive(tag)) {
    router.push(tag.fullPath)
  }
}

// ---------- 左右箭头滚动 ----------
// 滚动容器 ref；按滚动位置计算两侧箭头禁用态，scrollBy 平滑滚动一屏的 60%
const scrollRef = ref<HTMLElement | null>(null)
const canScrollLeft = ref(false)
const canScrollRight = ref(false)

function updateScrollState() {
  const el = scrollRef.value
  if (!el) return
  canScrollLeft.value = el.scrollLeft > 1
  canScrollRight.value = el.scrollLeft + el.clientWidth < el.scrollWidth - 1
}

function scrollByStep(direction: 'left' | 'right') {
  const el = scrollRef.value
  if (!el) return
  el.scrollBy({ left: direction === 'left' ? -el.clientWidth * 0.6 : el.clientWidth * 0.6, behavior: 'smooth' })
}

// ---------- 右键菜单 ----------
const showMenu = ref(false)
const menuX = ref(0)
const menuY = ref(0)
const menuTag = ref<TagView | null>(null)

function openMenu(e: MouseEvent, tag: TagView) {
  menuTag.value = tag
  menuX.value = e.clientX
  menuY.value = e.clientY
  showMenu.value = true
}

// label 全部为纯字符串（规避 naive-ui render() 不接受 VNode 对象的缺陷 A7-b）；
// affix 锚点不可关闭，“关闭当前”对其隐藏
const menuOptions = computed<DropdownOption[]>(() => {
  const options: DropdownOption[] = [{ label: '刷新页面', key: 'refresh' }]
  if (!menuTag.value?.affix) {
    options.push({ label: '关闭当前', key: 'closeCurrent' })
  }
  options.push(
    { label: '关闭其他', key: 'closeOthers' },
    { label: '关闭左侧', key: 'closeLeft' },
    { label: '关闭右侧', key: 'closeRight' },
    { label: '全部关闭', key: 'closeAll' },
  )
  return options
})

// 跳转到剩余标签末位；全部关空时回 dashboard 兜底
function toLastView() {
  const views = tagsViewStore.visitedViews
  const latest = views[views.length - 1]
  if (latest?.fullPath) {
    router.push(latest.fullPath)
  } else {
    router.push('/dashboard')
  }
}

// 关闭单个标签（affix 豁免）；若关闭的是激活标签则跳转剩余末位
function closeTag(tag: TagView) {
  if (tag.affix) return
  const active = isActive(tag)
  tagsViewStore.delView(tag)
  if (active) {
    toLastView()
  }
}

// 刷新：delView 释放 keep-alive 缓存后经 /redirect 桥原位重载（桥由基建注册）
function refreshView(tag: TagView) {
  tagsViewStore.delView(tag)
  router.replace({ path: '/redirect', query: { to: tag.fullPath } })
}

function handleMenuSelect(key: string | number) {
  showMenu.value = false
  const tag = menuTag.value
  if (!tag) return
  switch (key) {
    case 'refresh':
      refreshView(tag)
      break
    case 'closeCurrent':
      closeTag(tag)
      break
    case 'closeOthers':
      tagsViewStore.delOthersViews(tag)
      // 锚点标签未激活时先跳到锚点
      if (!isActive(tag)) {
        router.push(tag.fullPath)
      }
      break
    case 'closeLeft':
    case 'closeRight':
    case 'closeAll': {
      if (key === 'closeLeft') {
        tagsViewStore.delLeftViews(tag)
      } else if (key === 'closeRight') {
        tagsViewStore.delRightViews(tag)
      } else {
        tagsViewStore.delAllViews()
      }
      // 激活标签被删时回退到剩余末位（affix 豁免保留，激活为 affix 时仍命中，不跳转）
      const stillVisible = tagsViewStore.visitedViews.some((v) => v.fullPath === route.fullPath)
      if (!stillVisible) {
        toLastView()
      }
      break
    }
  }
}

// ---------- 路由 → 标签同步 ----------
function syncRoute() {
  // /redirect 刷新桥中转页不进标签（否则刷新时会把桥路由误记为一个页签），
  // 落地回原路径后 fullPath 再次变化时走正常同步
  if (route.path === '/redirect') return
  if (!route.name) return
  const { name, path, fullPath, meta } = route
  const tag: TagView = {
    name: String(name),
    path,
    fullPath,
    title: meta?.title ?? String(name),
    noCache: Boolean(meta?.noCache),
    affix: Boolean(meta?.affix),
  }
  // 同一路由 fullPath 变化（query/params 更新）→ 原位更新而非重复新增（affix 标记保真）
  const existing = tagsViewStore.visitedViews.find((v) => v.path === path)
  if (existing) {
    tagsViewStore.updateVisitedView({ ...tag, affix: existing.affix ?? tag.affix })
  } else {
    tagsViewStore.addView(tag)
  }
  // 激活标签滚入可视区（ref 定位滚动容器，避免跨组件 querySelector）
  nextTick(() => {
    const el = scrollRef.value
    el?.querySelector('.tag.active')?.scrollIntoView({ inline: 'nearest', block: 'nearest' })
    updateScrollState()
  })
}

watch(() => route.fullPath, syncRoute)

onMounted(() => {
  tagsViewStore.restore()
  syncRoute()
  updateScrollState()
})
</script>

<template>
  <div class="tags-bar-wrap">
    <button
      type="button"
      class="scroll-btn"
      :class="{ disabled: !canScrollLeft }"
      :disabled="!canScrollLeft"
      aria-label="向左滚动标签"
      @click="scrollByStep('left')"
    >
      <n-icon :component="ChevronBackOutline" :size="14" />
    </button>

    <div ref="scrollRef" class="tags-bar" @scroll="updateScrollState">
      <span
        v-for="tag in tagsViewStore.visitedViews"
        :key="tag.fullPath"
        class="tag"
        :class="{ active: isActive(tag) }"
        @click="handleClick(tag)"
        @auxclick.middle="closeTag(tag)"
        @contextmenu.prevent="openMenu($event, tag)"
      >
        <span class="tag-title">{{ tag.title }}</span>
        <!-- affix 锚点不显示关闭 -->
        <n-icon
          v-if="!tag.affix"
          class="tag-close"
          :size="12"
          :component="CloseOutline"
          @click.stop="closeTag(tag)"
        />
      </span>
    </div>

    <button
      type="button"
      class="scroll-btn"
      :class="{ disabled: !canScrollRight }"
      :disabled="!canScrollRight"
      aria-label="向右滚动标签"
      @click="scrollByStep('right')"
    >
      <n-icon :component="ChevronForwardOutline" :size="14" />
    </button>

    <!-- 右键菜单：manual 定位，clickoutside 收起 -->
    <n-dropdown
      trigger="manual"
      placement="bottom-start"
      :show="showMenu"
      :x="menuX"
      :y="menuY"
      :options="menuOptions"
      @select="handleMenuSelect"
      @clickoutside="showMenu = false"
    />
  </div>
</template>

<style lang="scss" scoped>
.tags-bar-wrap {
  display: flex;
  align-items: stretch;
  flex-shrink: 0;
  height: 34px;
  background: var(--ql-bg);
  border-bottom: 1px solid var(--ql-border);
}

// 左右滚动箭头：与标签栏同高的窄条按钮，不可滚动方向置灰
.scroll-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  flex-shrink: 0;
  border: none;
  background: transparent;
  color: var(--ql-text-secondary);
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease;

  &:hover:not(.disabled) {
    color: var(--ql-primary);
    background: var(--ql-bg-muted);
  }

  &.disabled {
    color: var(--ql-border);
    cursor: default;
  }
}

.tags-bar {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 1;
  min-width: 0;
  padding: 0 6px;
  overflow-x: auto;
  overflow-y: hidden;
  white-space: nowrap;
  background: var(--ql-bg);
  border-left: 1px solid var(--ql-border);
  border-right: 1px solid var(--ql-border);

  &::-webkit-scrollbar {
    height: 4px;
  }

  &::-webkit-scrollbar-thumb {
    background: var(--ql-border);
    border-radius: 2px;
  }
}

.tag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
  height: 24px;
  padding: 0 10px;
  border: 1px solid transparent;
  border-radius: var(--ql-radius-md);
  font-size: 12px;
  color: var(--ql-text-secondary);
  cursor: pointer;
  user-select: none;
  transition: color 0.15s ease, background-color 0.15s ease, border-color 0.15s ease;

  &:hover {
    color: var(--ql-primary);
  }

  // 激活态：primary 前景 + 半透明 primary 底（--ql-primary-soft 不在变量族，用 color-mix 等效）
  &.active {
    color: var(--ql-primary);
    background: color-mix(in srgb, var(--ql-primary) 12%, transparent);
    border-color: color-mix(in srgb, var(--ql-primary) 24%, transparent);
  }
}

.tag-close {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 14px;
  height: 14px;
  border-radius: 50%;
  opacity: 0.55;
  transition: opacity 0.15s ease, background-color 0.15s ease;

  &:hover {
    opacity: 1;
    background: color-mix(in srgb, var(--ql-primary) 16%, transparent);
  }
}
</style>
