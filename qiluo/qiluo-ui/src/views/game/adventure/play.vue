<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { NModal } from 'naive-ui'
import { gameData, getCatalog } from '@/api/game'
import type { GameCatalog } from '@/types/game'
import { useUserStore } from '@/stores/user'
import { useSettingsStore } from '@/stores/settings'
import { useAdventure } from '@/composables/useAdventure'
import AdventureArtwork from '@/components/game/AdventureArtwork.vue'
import AdventureJournal from '@/components/game/AdventureJournal.vue'
import GeoScape from '@/components/game/GeoScape.vue'
import BoardThemePicker from '@/components/game/BoardThemePicker.vue'
import DesktopHint from '@/components/game/DesktopHint.vue'
import GameResultOverlay from '@/components/game/GameResultOverlay.vue'
import GameRulesCard from '@/components/game/GameRulesCard.vue'
import { shouldCelebrate, type ResultOutcome, type ResultSnapshot } from '@/components/game/gameResult'
import { useGameRoute } from '../support'
import '@/components/game/Adventure.scss'

/** 同一存档页支持游玩与 ?review=1 只读回顾；任何只读入口都不会创建任务。 */
const route = useRoute()
const user = useUserStore()
const settingsStore = useSettingsStore()
const boardTheme = computed({
  get: () => settingsStore.boardTheme,
  set: (value) => settingsStore.changeSetting('boardTheme', value),
})
const root = ref<HTMLElement>()
const { value: id, eligible } = useGameRoute('id')
const identity = computed(() => user.token)
const mayPlay = computed(() => user.permissions.includes('*:*:*') || user.permissions.includes('game:match:play'))
const mayRead = computed(() => user.permissions.includes('*:*:*') || user.permissions.includes('game:match:query'))
const enabled = computed(() => eligible.value && mayRead.value)
const readOnly = computed(() => route.query.review === '1' || !mayPlay.value)
const { match, loading, submitting, error, contentError, contents, contentLoading, hasMore, canAct, canAbandon, jobPending, finished, active, refresh, loadContent, act, abandon } = useAdventure(id, enabled, identity, readOnly)
const freeText = ref('')
const showRecap = ref(readOnly.value)
const confirmAbandon = ref(false)
// 规则卡只是公开目录展示，读取失败不阻断旅程。
const adventureCatalog = ref<GameCatalog>()
let catalogController: AbortController | undefined
async function loadCatalog() {
  if (adventureCatalog.value) return
  catalogController?.abort()
  const controller = new AbortController()
  catalogController = controller
  try {
    const catalog = gameData(await getCatalog('ADVENTURE', controller.signal))
    if (!controller.signal.aborted && catalogController === controller) adventureCatalog.value = catalog
  } catch { /* 规则卡仅是辅助信息。 */ }
}
const phases: Record<string, string> = { QUEUED: '等待生成', ANALYZING: '正在处理剧情', DECIDING: '正在校验行动', COMPLETED: '已完成', FALLBACK: '已切换内置内容', CANCELLED: '任务已取消' }
const freeValid = computed(() => freeText.value.trim().length > 0 && freeText.value.length <= 300)
const statusText = computed(() => readOnly.value ? '只读回顾' : finished.value ? '旅程已归档' : !active.value ? '页面已暂停' : submitting.value ? '正在确认行动' : loading.value ? '正在同步存档' : jobPending.value ? phases[match.value?.job?.phase ?? ''] : '等待你的行动')
const celebration = ref<{ key: string; outcome: ResultOutcome; subtitle: string }>()
let resultSnapshot: ResultSnapshot | undefined

watch(match, (value) => {
  const next = value
    ? { id: value.id, status: value.status, finished: value.status !== 'PLAYING' || value.phase === 'FINISHED' }
    : undefined
  const ended = !!value && (value.status === 'FINISHED' || value.phase === 'FINISHED')
  if (value && next && !readOnly.value && ended && value.status !== 'ABANDONED' && shouldCelebrate(resultSnapshot, next)) {
    celebration.value = { key: `${value.id}:${value.version}`, outcome: 'victory', subtitle: value.result || '旅程已结束，正文仍可回顾' }
  }
  resultSnapshot = next
}, { flush: 'post' })
async function choose(choiceId: string) { if (await act(choiceId, null)) freeText.value = '' }
async function freeAction() { if (freeValid.value && await act(null, freeText.value)) freeText.value = '' }
async function confirmLeave() { if (await abandon()) confirmAbandon.value = false; return false }
async function openRecap() { showRecap.value = !showRecap.value; if (showRecap.value && !contents.value.length) await loadContent() }
// 私人输入不能跨账号、路由或失活状态残留；终局与路由切换关闭确认框。
watch([id, identity, enabled], () => { freeText.value = ''; confirmAbandon.value = false; showRecap.value = readOnly.value; celebration.value = undefined; resultSnapshot = undefined })
watch([finished, active], () => { if (finished.value || !active.value) confirmAbandon.value = false })
watch([readOnly, () => match.value?.id, loading, enabled], () => {
  if (enabled.value) void loadCatalog()
  if (readOnly.value) showRecap.value = true
  if (showRecap.value && match.value && !loading.value && !contents.value.length && !contentLoading.value) void loadContent()
}, { immediate: true })
onBeforeUnmount(() => catalogController?.abort())
</script>

<template>
  <main ref="root" class="adventure-page ql-board-skin" :data-board-theme="boardTheme" data-game="ADVENTURE">
    <nav class="adventure-toolbar" aria-label="存档导航"><RouterLink to="/game/history">返回对局记录</RouterLink><div class="adventure-tags"><button type="button" class="adventure-button" :aria-pressed="settingsStore.debugMode" @click="settingsStore.changeSetting('debugMode', !settingsStore.debugMode)">调试模式 · {{ settingsStore.debugMode ? '开' : '关' }}</button><button type="button" class="adventure-button" :disabled="loading || submitting || !enabled" @click="refresh">只读同步</button><span class="adventure-tag" role="status">{{ statusText }}</span></div><board-theme-picker v-model="boardTheme" size="sm" /></nav>
    <p v-if="!enabled" class="adventure-notice" role="alert">当前账号无法读取此存档。</p>
    <div v-if="error" class="adventure-notice adventure-error" role="alert">{{ error }}<p>请先只读同步最新状态。同步不创建付费任务，也不会重新生成正文。</p></div>
    <p v-if="loading && !match" class="adventure-notice" role="status">正在打开已保存的旅程…</p>
    <p v-else-if="!match && !error && enabled" class="adventure-empty">尚无可展示的存档，请同步状态或返回对局记录。</p>
    <template v-if="match && enabled">
      <header class="adventure-hero">
        <geo-scape variant="adventure" />
        <div><span class="adventure-kicker">YOUR ADVENTURE / {{ match.chapter }} OF {{ match.chapterCount }}</span><h1>{{ match.title }}</h1><p>{{ match.world.role }}</p><div class="adventure-tags"><span class="adventure-tag">第 {{ match.chapter }} / {{ match.chapterCount }} 章</span><span class="adventure-tag">{{ match.useModel ? '文本模型模式' : '内置模式 · 不调用 LLM' }}</span><span v-if="match.simulated" class="adventure-tag">simulated · 本地模拟，无真实费用</span></div></div>
        <AdventureArtwork class="adventure-hero-art" :script-id="match.scriptId" />
      </header>
      <div class="adventure-layout">
        <aside v-if="adventureCatalog" class="adventure-panel adventure-rules-desktop"><game-rules-card :catalog="adventureCatalog" /></aside>
        <details v-if="adventureCatalog" class="adventure-panel adventure-rules-fold"><summary>游戏规则 · {{ adventureCatalog.name }} <span>展开 ↓</span></summary><game-rules-card :catalog="adventureCatalog" /></details>
        <div class="adventure-stack">
          <section class="adventure-panel adventure-scene" aria-label="当前场景" :aria-busy="jobPending || submitting">
            <geo-scape variant="adventure" />
            <div class="adventure-heading"><span class="adventure-kicker">CHAPTER {{ match.chapter }} / 场景 {{ match.sceneIndex + 1 }}</span><span v-if="match.latestContent" class="adventure-tag">已保存 · {{ match.latestContent.source === 'MODEL' ? '模型生成' : '内置正文' }}</span></div>
            <div class="adventure-goal"><span>当前目标</span>{{ match.goal }}</div>
            <template v-if="match.latestContent"><article :key="match.latestContent.seq" class="adventure-scene-copy"><h2>{{ match.latestContent.title }}</h2><p class="adventure-prose" data-testid="scene-text">{{ match.latestContent.text }}</p><p class="adventure-count">存档 #{{ match.latestContent.seq }} · {{ match.latestContent.createdAt }}</p></article></template>
            <p v-else class="adventure-empty">开篇正文尚未保存。已有任务会由服务端完成；只读同步不会发起新的生成。</p>
            <p v-if="jobPending" class="adventure-notice" role="status"><span class="adventure-pending" />{{ match.job?.message || '已有剧情任务处理中，仅查询进度。' }}<br>可以离开页面，稍后回来读取结果。不会自动续写下一段。</p>
            <p v-if="match.message" class="adventure-notice">{{ match.message }}</p>
            <p v-if="finished" class="adventure-notice" role="status">{{ match.status === 'ABANDONED' ? '你已放下这段旅程。' : '这段旅程已经结束。' }} {{ match.result }} 正文仍可只读回顾。</p>
          </section>
          <section v-if="!readOnly && !finished" class="adventure-panel" aria-label="行动区">
            <div class="adventure-heading"><h2>接下来，你打算怎么做？</h2><span class="adventure-muted">行动将推进剧情</span></div>
            <div class="adventure-choices"><button v-for="choice in match.choices" :key="choice.id" type="button" class="adventure-choice" :disabled="!canAct" :data-choice="choice.id" @click="choose(choice.id)"><strong>{{ choice.label }}</strong><small>{{ choice.hint }}</small></button></div>
            <p v-if="!match.choices.length" class="adventure-empty">暂无已确认的行动选项，请等待任务完成或只读同步。</p>
            <form @submit.prevent="freeAction"><label for="adventure-free-action">自由行动 <span class="adventure-muted">描述你要尝试的动作，而非与模型聊天</span></label><textarea id="adventure-free-action" v-model="freeText" rows="3" maxlength="300" :disabled="!canAct || !match.useModel" :placeholder="match.useModel ? '例如：检查窗边的旧航海图，寻找与信封印记相同的标记。' : '内置模式不支持自由输入，请选择上方行动卡。'" /><div class="adventure-actions-footer"><span class="adventure-muted">{{ freeText.length }} / 300 · {{ match.useModel ? '生成与安全审核可能分别计费' : '内置模式不调用 LLM' }}</span><button class="adventure-button adventure-primary" type="submit" :disabled="!canAct || !match.useModel || !freeValid">执行自由行动</button></div></form>
          </section>
          <section class="adventure-panel" aria-label="正文回顾">
            <div class="adventure-heading"><h2>旅程书页</h2><button type="button" class="adventure-button" :aria-expanded="showRecap" @click="openRecap">{{ showRecap ? '收起书页' : '回顾已保存正文' }}</button></div>
            <p class="adventure-muted">仅加载持久化正文，不重新生成，不调用模型。</p>
            <template v-if="showRecap"><article v-for="entry in contents" :key="entry.seq" class="adventure-recap"><span class="adventure-tag">第 {{ entry.chapter }} 章 · #{{ entry.seq }} · {{ entry.source === 'MODEL' ? '模型生成' : '内置正文' }}</span><h3>{{ entry.title }}</h3><p class="adventure-prose">{{ entry.text }}</p><small class="adventure-muted">{{ entry.createdAt }}</small></article><p v-if="contentError" class="adventure-notice adventure-error" role="alert">{{ contentError }}</p><p v-if="!contents.length && !contentLoading" class="adventure-empty">尚无已保存的书页。</p><button v-if="hasMore" type="button" class="adventure-button adventure-full" :disabled="contentLoading" @click="loadContent">{{ contentLoading ? '正在读取书页…' : '加载后续已保存书页' }}</button><p v-else class="adventure-muted">已读到最后一页。</p></template>
          </section>
          <details class="adventure-panel"><summary>本次世界设定</summary><p class="adventure-prose">{{ match.world.lore }}</p><p v-if="match.world.exclusions" class="adventure-muted">排除项：{{ match.world.exclusions }}</p></details>
          <button v-if="!readOnly && !finished" type="button" class="adventure-button adventure-danger" :disabled="!canAbandon" @click="confirmAbandon = true">放弃本次冒险</button>
        </div>
        <AdventureJournal :match="match" :reduced-motion="settingsStore.reducedMotion" :debug="settingsStore.debugMode" :debug-target="root" />
      </div>
    </template>
    <NModal v-model:show="confirmAbandon" preset="dialog" title="放弃本次冒险？" content="这会结束当前旅程，已保存正文仍可回顾。已发送的生成与审核调用不会因此退还费用。" positive-text="确认放弃" negative-text="继续探索" :loading="submitting" :positive-button-props="{ disabled: !canAbandon }" @positive-click="confirmLeave" @negative-click="confirmAbandon = false" />
    <Teleport to="body">
      <game-result-overlay v-if="celebration" :key="celebration.key" :outcome="celebration.outcome" :subtitle="celebration.subtitle" :reduced-motion="settingsStore.reducedMotion" @done="celebration = undefined" />
    </Teleport>
    <desktop-hint />
  </main>
</template>
