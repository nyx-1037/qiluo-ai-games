<script setup lang="ts">
import { computed } from 'vue'
import PlayerAvatar from './PlayerAvatar.vue'
import ChibiAvatar from './chibi/ChibiAvatar.vue'
import type { RoomMember } from '@/types/lobby'

/** 房间座位卡：座位号 1 基（RoomMember.seat），空位只展示等待或 AI 补位。 */
const props = defineProps<{ member: RoomMember | null; seat: number; aiFill: boolean }>()

const onlineLabel = computed(() => {
  if (!props.member) return ''
  if (props.member.online === null) return '在线状态未知 · 按在线处理'
  return props.member.online ? '在线' : '已离线 · 超时将被移出'
})
const readyLabel = computed(() => {
  if (!props.member) return ''
  if (props.member.host) return '房主恒为已准备'
  return props.member.ready ? '已准备' : '未准备 · 开局时不带入'
})
</script>

<template>
  <article class="ql-room-seat ql-panel" :class="{ 'ql-room-seat--mine': member?.me, 'ql-room-seat--offline': member?.online === false }">
    <template v-if="member">
      <player-avatar :name="member.name" :avatar="member.avatar" :size="44" />
      <div class="ql-room-seat__body">
        <strong>
          {{ member.name }}
          <span v-if="member.me" class="ql-chip">我</span>
          <span v-if="member.host" class="ql-chip">房主</span>
        </strong>
        <p class="ql-muted">{{ onlineLabel }}</p>
        <p class="ql-room-seat__ready" :class="{ ready: member.ready || member.host }">{{ readyLabel }}</p>
      </div>
      <span class="ql-room-seat__no mono" aria-hidden="true">{{ seat }}</span>
    </template>
    <template v-else>
      <chibi-avatar v-if="aiFill" class="ql-room-seat__chibi" theme="lagoon" :interactive="false" motion="calm" label="AI 补位" />
      <span v-else class="ql-room-seat__empty" aria-hidden="true">+</span>
      <div class="ql-room-seat__body">
        <strong>{{ aiFill ? 'AI 补位' : '等待玩家' }}</strong>
        <p class="ql-muted">{{ aiFill ? '开局时由本地策略补齐，不消耗额度' : '把房间号发给朋友，或等别人加入' }}</p>
      </div>
      <span class="ql-room-seat__no mono" aria-hidden="true">{{ seat }}</span>
    </template>
  </article>
</template>

<style scoped>
.ql-room-seat { display: flex; align-items: center; gap: 12px; padding: 14px; min-height: 92px; position: relative; }
.ql-room-seat--mine { border-color: var(--ql-primary); }
.ql-room-seat--offline { border-style: dashed; }
.ql-room-seat__body { min-width: 0; flex: 1; }
.ql-room-seat__body strong { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; font-size: 13px; }
.ql-room-seat__body p { font-size: 11px; margin-top: 4px; }
.ql-room-seat__ready { color: var(--ql-text-secondary); }
.ql-room-seat__ready.ready { color: color-mix(in srgb, var(--ql-success) 72%, var(--ql-text)); font-weight: 600; }
.ql-room-seat__no { position: absolute; top: 8px; right: 10px; color: var(--ql-text-secondary); font-size: 10px; }
.ql-room-seat__empty { display: grid; place-items: center; width: 44px; height: 44px; flex: 0 0 44px; border: 1px dashed var(--ql-border); border-radius: 50%; color: var(--ql-text-secondary); font-size: 20px; }
.ql-room-seat__chibi { --chibi-size: 38px; }
</style>
