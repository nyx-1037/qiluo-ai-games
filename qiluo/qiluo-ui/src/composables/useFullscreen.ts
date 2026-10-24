// 全屏切换 composable（供头部工具栏按钮消费）
// - 默认作用于 document.documentElement，可传入目标元素
// - Fullscreen API 的 Promise 拒绝（用户取消 / 浏览器安全策略 / iframe 限制）静默吞掉，不打扰用户
// - 监听 document 'fullscreenchange' 同步 isFullscreen，覆盖 F11 / ESC 等外部方式引起的状态变化
export function useFullscreen() {
  const isFullscreen = ref(false)

  function sync() {
    isFullscreen.value = Boolean(document.fullscreenElement)
  }

  async function enter(el: Element = document.documentElement) {
    try {
      await el.requestFullscreen()
    } catch {
      // 拒绝全屏时静默（不弹错误提示）
    }
  }

  async function exit() {
    try {
      if (document.fullscreenElement) {
        await document.exitFullscreen()
      }
    } catch {
      // ignore
    }
  }

  async function toggle(el?: Element) {
    if (document.fullscreenElement) {
      await exit()
    } else {
      await enter(el)
    }
  }

  onMounted(() => {
    sync()
    document.addEventListener('fullscreenchange', sync)
  })

  onUnmounted(() => {
    document.removeEventListener('fullscreenchange', sync)
  })

  return { isFullscreen, enter, exit, toggle }
}
