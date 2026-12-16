<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { NAvatar } from 'naive-ui'

/** 真实玩家头像：有地址用图片，缺失、非地址标识或加载失败回落昵称首字徽章；AI 席位仍用 Q 版头像。 */
const props = withDefaults(defineProps<{ name: string; avatar?: string | null; size?: number }>(), {
  avatar: null,
  size: 32,
})

/** 仅 http(s) 外链或站内相对路径视为图片地址；human/orbit 等非 URL 标识直接走首字徽章，不发图片请求。 */
const IMAGE_URL = /^(https?:\/\/|\/)/i
/** 相对路径与顶栏一致拼 API 前缀；外链原样使用。 */
const src = computed(() => {
  const value = props.avatar?.trim()
  if (!value || !IMAGE_URL.test(value)) return ''
  return value.startsWith('/') ? `${import.meta.env.VITE_APP_BASE_API}${value}` : value
})
const broken = ref(false)
const showImage = computed(() => !!src.value && !broken.value)
const initial = computed(() => {
  const name = props.name.trim()
  return (name ? name.slice(0, 1) : '?').toUpperCase()
})
const rootStyle = computed(() => ({ width: `${props.size}px`, height: `${props.size}px` }))
const initialStyle = computed(() => ({ fontSize: `${Math.max(11, Math.round(props.size * 0.42))}px` }))
// 不使用 lazy：普通加载确保 @error 在视口外也能触发，失败一次即回落首字徽章，不无限重试。
const imgProps = { alt: '' }
// 地址变化后重新尝试新地址，避免一次失败永久降级为首字徽章。
watch(src, () => { broken.value = false })
</script>

<template>
  <span class="player-avatar" :style="rootStyle" aria-hidden="true">
    <n-avatar v-if="showImage" round :size="size" :src="src" :img-props="imgProps" @error="broken = true" />
    <span v-else class="player-avatar__initial" :style="initialStyle">{{ initial }}</span>
  </span>
</template>

<style scoped>
.player-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 auto;
  line-height: 1;
}
.player-avatar__initial {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  border-radius: 50%;
  background: color-mix(in srgb, var(--ql-primary) 18%, var(--ql-bg));
  color: color-mix(in srgb, var(--ql-primary) 70%, var(--ql-text));
  font-weight: 700;
  user-select: none;
}
</style>
