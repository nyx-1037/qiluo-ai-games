<script setup lang="ts">
import { computed } from 'vue'
import PlayerAvatar from './PlayerAvatar.vue'
import type { Board, RankRow } from '@/types/lobby'

/** 榜单行只消费服务端名次与口径字段；前端不二次排序。 */
const props = defineProps<{ row: RankRow; board: Board; id?: string }>()

const percent = (value: number | null) => value == null ? '—' : `${(value * 100).toFixed(1)}%`
const metric = computed(() => props.board === 'AI' ? `${props.row.aiWins ?? 0} 胜` : `${props.row.rating ?? '—'} 分`)
const record = computed(() => {
  const parts = [`${props.row.played} 场`]
  if (props.board === 'AI') {
    parts.push(`胜率 ${percent(props.row.winRate)}`)
  } else {
    parts.push(`${props.row.wins} 胜 ${props.row.losses} 负 ${props.row.draws} 和`)
    parts.push(`胜率 ${percent(props.row.winRate)}`)
  }
  return parts.join(' · ')
})
</script>

<template>
  <li :id="id" class="ql-rank-row ql-panel" :class="{ 'ql-rank-row--me': row.me }" :tabindex="row.me ? -1 : undefined">
    <span class="ql-rank-no mono" aria-hidden="true">{{ row.rank }}</span>
    <player-avatar :name="row.name" :avatar="row.avatar" :size="36" />
    <div class="ql-rank-player">
      <strong>{{ row.name }}<span v-if="row.me" class="ql-chip">我</span></strong>
      <p class="ql-muted">{{ record }}</p>
    </div>
    <strong class="ql-rank-metric mono" :aria-label="board === 'AI' ? '对 AI 胜场' : '天梯积分'">{{ metric }}</strong>
  </li>
</template>

<style scoped>
.ql-rank-row { display: flex; align-items: center; gap: 12px; padding: 12px 16px; }
.ql-rank-row--me { border-color: var(--ql-primary); background: var(--ql-game-soft); }
.ql-rank-row--me:focus-visible { outline: 2px solid var(--ql-ring); outline-offset: 2px; }
.ql-rank-no { flex: 0 0 2.5em; color: var(--ql-text-secondary); font-size: 13px; text-align: right; }
.ql-rank-player { flex: 1; min-width: 0; }
.ql-rank-player strong { display: flex; align-items: center; gap: 6px; font-size: 13px; }
.ql-rank-player p { font-size: 11px; }
.ql-rank-metric { font-size: 15px; color: var(--ql-text); white-space: nowrap; }
</style>
