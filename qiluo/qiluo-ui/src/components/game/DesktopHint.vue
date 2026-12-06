<script setup lang="ts">
// 窄屏提示：只读视口宽度与一个布尔标记，不携带任何对局数据。
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { DESKTOP_HINT_STORAGE_KEY, desktopHintDismissed, dismissDesktopHint, shouldShowDesktopHint } from './desktopHint'

const props = withDefaults(defineProps<{ storageKey?: string }>(), { storageKey: DESKTOP_HINT_STORAGE_KEY })
const visible = ref(false)

function refresh() {
  visible.value = shouldShowDesktopHint(window.innerWidth) && !desktopHintDismissed(props.storageKey)
}

function close() {
  dismissDesktopHint(props.storageKey)
  visible.value = false
}

onMounted(() => {
  refresh()
  window.addEventListener('resize', refresh)
})
onBeforeUnmount(() => window.removeEventListener('resize', refresh))
</script>

<template>
  <aside v-if="visible" class="ql-desktop-hint" role="note" aria-label="桌面浏览器建议">
    <p>建议使用桌面浏览器或全屏对局，棋盘与手牌区域会更完整。</p>
    <button type="button" class="ql-desktop-hint__close" aria-label="关闭提示" @click="close">知道了</button>
  </aside>
</template>

<style scoped>
.ql-desktop-hint {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 12px;
  padding: 10px 12px;
  border: 1px solid var(--ql-border);
  border-radius: 8px;
  background: var(--ql-bg-muted);
  color: var(--ql-text);
  font-size: 12px;
}
.ql-desktop-hint p { flex: 1 1 200px; min-width: 0; margin: 0; }
.ql-desktop-hint__close {
  min-height: 44px;
  padding: 6px 12px;
  border: 1px solid var(--ql-border);
  border-radius: 8px;
  background: var(--ql-bg);
  color: var(--ql-text);
  font: inherit;
  cursor: pointer;
}
.ql-desktop-hint__close:hover { border-color: var(--ql-primary); color: var(--ql-primary); }
</style>
