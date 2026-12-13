<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { NButton, NPagination, NRadioButton, NRadioGroup, NTab, NTabs } from 'naive-ui'
import GameFeedback from '@/components/game/GameFeedback.vue'
import PlayerAvatar from '@/components/game/PlayerAvatar.vue'
import RankRowItem from '@/components/game/RankRowItem.vue'
import { useLeaderboard } from '@/composables/useLeaderboard'
import { formatWinRate, useGameRoute } from '../support'
import type { Board } from '@/types/lobby'
import type { GameType } from '@/types/game'
import '@/styles/game.scss'

const route = useRoute()
const router = useRouter()
const { eligible } = useGameRoute()
const initialPage = Number(typeof route.query.page === 'string' ? route.query.page : '')
const leaderboard = useLeaderboard({
  eligible,
  initialGame: typeof route.query.game === 'string' ? route.query.game : '',
  initialBoard: route.query.board === 'AI' ? 'AI' : 'RATED',
  initialPage: Number.isSafeInteger(initialPage) ? initialPage : 1,
})
const { catalogError, tabs, unranked, gameType, board, page, pageSize, data, loading, error, loadCatalog, load, selectGame, selectBoard, setPage, jumpToMe, refresh } = leaderboard

const currentTab = computed(() => tabs.value.find((tab) => tab.type === gameType.value) ?? null)
const me = computed(() => data.value?.me ?? null)
const boardTitle = computed(() => board.value === 'AI' ? '人机榜 · 娱乐榜' : '天梯榜')
const emptyText = computed(() => board.value === 'AI'
  ? '还没有人和 AI 对战过。'
  : `暂无上榜玩家。完成 ${data.value?.minRatedGames ?? ''} 场计分的联机对局即可上榜。`)

function syncQuery() {
  const query = { ...route.query }
  if (gameType.value) query.game = gameType.value
  if (board.value !== 'RATED') query.board = board.value
  if (page.value > 1) query.page = String(page.value)
  else delete query.page
  void router.replace({ path: route.path, query }).catch(() => undefined)
}
function onTab(value: string | number) {
  if (typeof value !== 'string') return
  selectGame(value as GameType)
}
function onBoard(value: string | number) {
  if (value === 'RATED' || value === 'AI') selectBoard(value as Board)
}
async function jump() {
  if (!me.value?.rank) return
  await jumpToMe()
  await nextTick()
  const row = document.getElementById('rank-me-row')
  if (row) { row.scrollIntoView({ block: 'center' }); row.focus() }
}
function viewAiBoard() {
  selectBoard('AI')
  syncQuery()
}
const boardUnavailable = computed(() => board.value === 'RATED' && currentTab.value != null && !currentTab.value.available)

watch([gameType, board, page], syncQuery)
onMounted(async () => {
  await loadCatalog()
  if (gameType.value && eligible.value) await load()
})
</script>

<template>
  <main class="ql-game-page ql-leaderboard-page">
    <header class="ql-page-heading">
      <div>
        <router-link to="/game/plaza" class="ql-back">← 游戏广场</router-link>
        <h1>排行榜</h1>
        <p>每款游戏一个榜。天梯看真人对战，人机榜看打 AI 的战绩。</p>
      </div>
      <div class="ql-actions"><n-button :loading="loading" @click="refresh">刷新</n-button></div>
    </header>

    <game-feedback v-if="catalogError" :error="catalogError" @retry="loadCatalog" />
    <template v-else>
      <n-tabs v-if="tabs.length" type="line" :value="gameType" class="ql-rank-tabs" @update:value="onTab">
        <n-tab v-for="tab in tabs" :key="tab.type" :name="tab.type" :tab="tab.name" />
      </n-tabs>

      <section v-if="me" class="ql-rank-me ql-panel" aria-label="我的名次">
        <player-avatar :name="me.name" :avatar="me.avatar" :size="44" />
        <div class="ql-rank-me__body">
          <strong>{{ me.name }}</strong>
          <p v-if="boardUnavailable">联机暂未开放<template v-if="currentTab?.reason">：{{ currentTab.reason }}</template>，先看人机榜。</p>
          <p v-else-if="board === 'RATED' && me.provisional">定级中 · 已完成 {{ me.ratedGames }}/{{ me.minRatedGames }} 场 · 当前积分 {{ me.rating ?? '—' }}</p>
          <p v-else-if="me.rank != null">第 {{ me.rank }} 名 · 共 {{ data?.total ?? 0 }} 人 · {{ board === 'AI' ? `对 AI 胜场 ${me.aiWins ?? 0}` : `天梯积分 ${me.rating ?? '—'}` }}</p>
          <p v-else>{{ board === 'AI' ? '未上榜 · 和 AI 下一局并获胜，就能进入人机榜。' : '未上榜 · 完成计分的联机对局后进入公开榜。' }}</p>
          <p class="ql-muted">{{ me.played }} 场 · {{ me.wins }} 胜 {{ me.losses }} 负 {{ me.draws }} 和 · 胜率 {{ formatWinRate(me.winRate) }}</p>
          <div v-if="board === 'RATED' && me.provisional && !boardUnavailable" class="ql-rank-progress">
            <progress :value="me.ratedGames" :max="Math.max(1, me.minRatedGames)" :aria-label="`定级进度 ${me.ratedGames}/${me.minRatedGames}`" />
            <span>再完成 {{ me.remaining }} 场计分联机对局即可进入公开榜</span>
          </div>
        </div>
        <div class="ql-actions">
          <n-button v-if="me.rank != null" @click="jump">跳到我的名次</n-button>
          <template v-else-if="boardUnavailable">
            <span class="ql-muted">联机暂未开放</span>
            <n-button size="small" @click="viewAiBoard">查看人机榜</n-button>
          </template>
          <router-link v-else-if="board === 'RATED'" class="ql-link-button" :to="`/game/lobby${gameType ? `?game=${gameType}` : ''}`">去联机</router-link>
          <router-link v-else class="ql-link-button" :to="`/game/detail/${gameType}`">去人机</router-link>
        </div>
      </section>
      <section class="ql-rank-toolbar">
        <n-radio-group :value="board" name="榜单口径" @update:value="onBoard">
          <n-radio-button value="RATED">天梯榜</n-radio-button>
          <n-radio-button value="AI">人机榜 · 娱乐榜</n-radio-button>
        </n-radio-group>
        <span class="ql-muted">{{ boardTitle }} · 共 {{ data?.total ?? 0 }} 人 · 第 {{ page }} / {{ Math.max(1, Math.ceil((data?.total ?? 0) / pageSize)) }} 页</span>
      </section>

      <game-feedback v-if="loading && !data" :loading="true" />
      <game-feedback v-else-if="error" :error="error" @retry="load" />
      <template v-else-if="data">
        <div v-if="boardUnavailable" class="ql-rank-unavailable ql-panel" role="status">
          <p>多人对战暂未开放：{{ currentTab?.reason }}</p>
          <n-button size="small" @click="viewAiBoard">查看人机榜</n-button>
        </div>
        <template v-if="!boardUnavailable && data.rows.length">
          <ol class="ql-rank-list" aria-label="榜单">
            <rank-row-item v-for="row in data.rows" :key="`${board}-${row.rank}-${row.name}`" :row="row" :board="board" :id="row.me ? 'rank-me-row' : undefined" />
          </ol>
          <n-pagination
            v-if="data.total > pageSize" :page="page" :item-count="data.total" :page-size="pageSize"
            :page-slot="5" class="ql-rank-pagination" @update:page="setPage"
          />
        </template>
        <game-feedback v-else-if="!boardUnavailable" :empty="true" :empty-text="emptyText">
          <div class="ql-actions ql-rank-empty-actions">
            <router-link class="ql-link-button" :to="`/game/lobby${gameType ? `?game=${gameType}` : ''}`">去联机</router-link>
            <router-link class="ql-link-button" :to="`/game/detail/${gameType}`">去人机</router-link>
          </div>
        </game-feedback>
        <p v-if="me?.provisional && board === 'RATED'" class="ql-muted">公开榜只列计分局满 {{ me.minRatedGames }} 场的玩家；我的计分局数来自服务端。</p>
      </template>
    </template>

    <footer class="ql-footnote">
      <span v-for="game in unranked" :key="game.name">{{ game.name }}不设排行榜。{{ game.reason }}</span>
      <span>只展示昵称与头像，不公开账号信息。</span>
    </footer>
  </main>
</template>

<style scoped>
.ql-rank-tabs { margin-bottom: 12px; }
.ql-rank-me { display: flex; flex-wrap: wrap; align-items: center; gap: 14px; padding: 16px; margin-bottom: 12px; }
.ql-rank-me__body { flex: 1; min-width: 220px; }
.ql-rank-me__body strong { font-size: 15px; }
.ql-rank-me__body p { font-size: 12px; margin-top: 4px; }
.ql-rank-progress { display: grid; gap: 4px; margin-top: 8px; }
.ql-rank-progress progress { width: 100%; height: 6px; accent-color: var(--ql-primary); }
.ql-rank-progress span { font-size: 11px; color: var(--ql-text-secondary); }
.ql-rank-toolbar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
.ql-rank-list { list-style: none; margin: 0; padding: 0; display: grid; gap: 6px; }
.ql-rank-pagination { justify-content: center; margin-top: 12px; }
.ql-rank-unavailable { padding: 16px; display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
.ql-rank-empty-actions { justify-content: center; margin-top: 12px; }
@container ql-game (min-width: 550px) {
  .ql-rank-tabs :deep(.n-tabs-nav) { overflow-x: auto; }
}
</style>
