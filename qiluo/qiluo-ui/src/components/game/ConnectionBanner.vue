<script setup lang="ts">
import { computed } from 'vue'
import { NAlert } from 'naive-ui'

/** 瞬时故障只做自动退避重试：页面不逐次弹错，也不把玩家判为离线。 */
const props = withDefaults(defineProps<{
  kind: 'network' | 'busy' | 'blocked'
  retryInSeconds?: number
  lastSyncSeconds?: number | null
  note?: string
}>(), { retryInSeconds: 0, lastSyncSeconds: null, note: '' })

const title = computed(() => props.kind === 'busy'
  ? '请求过于频繁，正在自动重试'
  : props.kind === 'blocked' ? '访问受限，正在自动重试' : '连接中断，正在重试')
const detail = computed(() => {
  const parts: string[] = []
  if (props.retryInSeconds > 0) parts.push(`${props.retryInSeconds} 秒后重试`)
  if (props.lastSyncSeconds != null) parts.push(`上次同步 ${props.lastSyncSeconds} 秒前`)
  if (props.note) parts.push(props.note)
  return parts.join(' · ')
})
</script>

<template>
  <n-alert class="ql-connection-banner" type="warning" :show-icon="true" role="status" aria-live="polite">
    <strong>{{ title }}</strong><span v-if="detail"> · {{ detail }}</span>
  </n-alert>
</template>

<style scoped>
.ql-connection-banner { margin-bottom: 16px; }
.ql-connection-banner span { color: var(--ql-text-secondary); }
</style>
