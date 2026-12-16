<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { NButton, NModal } from 'naive-ui'
import { useResponsive } from '@/composables/useResponsive'
import { useSettingsStore } from '@/stores/settings'
import { desktopHintDismissed, dismissDesktopHint, shouldShowDesktopHint } from './desktopHint'

const { isMobile } = useResponsive()
const settingsStore = useSettingsStore()
const show = ref(false)

function refresh() {
  show.value = shouldShowDesktopHint(isMobile.value, settingsStore.forceDesktop, desktopHintDismissed())
}
function continueMobile() {
  dismissDesktopHint()
  show.value = false
}
function useDesktopLayout() {
  settingsStore.changeSetting('forceDesktop', true)
  dismissDesktopHint()
  show.value = false
}

onMounted(refresh)
watch([isMobile, () => settingsStore.forceDesktop], refresh)
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    class="ql-game-dialog ql-dialog-small"
    title="建议使用电脑横屏游玩"
    :mask-closable="false"
    :close-on-esc="true"
    @update:show="value => { if (!value) continueMobile() }"
  >
    <p>本作以桌面横屏为主要体验：棋盘、决策台与 3D 骰子需要更宽的可视区域，桌面端操作不需要向下滚动。</p>
    <ul class="ql-muted desktop-hint-list">
      <li>大富翁的决策台固定在棋盘右侧，购买、竞拍、还债都在同一屏完成。</li>
      <li>移动端仍可继续游玩，但棋盘与手牌区域会更紧凑。</li>
    </ul>
    <div class="ql-actions ql-end">
      <n-button @click="continueMobile">继续使用移动版</n-button>
      <n-button type="primary" @click="useDesktopLayout">开启桌面布局</n-button>
    </div>
  </n-modal>
</template>
