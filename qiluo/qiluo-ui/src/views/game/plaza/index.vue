<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { NButton, NInput, NTag } from 'naive-ui'
import { gameData, listCatalog, listGameModels, listMatches, type ListedMatch } from '@/api/game'
import type { GameCatalog, GameModel } from '@/types/game'
import GameArtwork from '@/components/game/GameArtwork.vue'
import AdventureArtwork from '@/components/game/AdventureArtwork.vue'
import MonopolyCity from '@/components/game/MonopolyCity.vue'
import GameFeedback from '@/components/game/GameFeedback.vue'
import IsoScape from '@/components/game/IsoScape.vue'
import { dateLabel, gameNames, isMock, matchPlayPath, useDebouncedQuery, useGamePage } from '../support'
import '@/styles/game.scss'
const games = ref<GameCatalog[]>([])
const matches = ref<ListedMatch[]>([])
const models = ref<GameModel[]>([])
const search = ref('')
const query = useDebouncedQuery(search)
const filtered = computed(() => games.value.filter((game) => `${game.name} ${game.subtitle}`.toLowerCase().includes(query.value)))
const ongoing = computed(() => matches.value.filter((match) => match.status === 'PLAYING'))
const { loading, error, reload } = useGamePage(async (signal) => {
  const [catalog, history, options] = await Promise.all([listCatalog(signal), listMatches(signal), listGameModels(signal)])
  if (signal.aborted) return
  games.value = gameData(catalog)
  matches.value = gameData(history)
  models.value = gameData(options)
})
</script>

<template>
  <main class="ql-game-page">
    <header class="ql-page-heading"><div><div class="ql-eyebrow">QILUO / PLAY</div><h1>游戏广场 <n-tag v-if="isMock" size="small" type="warning">模拟环境</n-tag></h1><p>选一款经典，和你的 AI 搭档认真玩一局。</p></div><nav class="ql-actions" aria-label="游戏导航"><router-link class="ql-link-button" to="/game/agents">个人智能体</router-link><router-link class="ql-link-button" to="/game/history">对局记录 ↗</router-link></nav></header>
    <section class="ql-plaza-intro ql-panel" style="position: relative; overflow: hidden"><iso-scape class="ql-plaza-iso" style="opacity: .4" /><div style="position: relative; z-index: 1"><span class="ql-eyebrow">YOUR NEXT MOVE</span><h2>让每一步，都有点不一样。</h2><p>落子、出牌、起飞、经营海湾，或走进你定义的故事世界，由你开场。</p></div><div class="ql-intro-note" style="position: relative; z-index: 1"><span class="ql-status-dot" /><div><strong>{{ models.filter(model => model.enabled).length ? `${models.filter(model => model.enabled).length} 个模型可选` : '本地策略随时就绪' }}</strong><p>棋类可本地接管；冒险可选择内置剧本模式</p></div></div></section>
    <section v-if="ongoing.length" class="ql-resume ql-panel" aria-label="继续对局"><div><span class="ql-eyebrow">未完待续</span><h3>{{ ongoing.length }} 场对局等待你回来</h3></div><div class="ql-resume-list"><router-link v-for="match in ongoing.slice(0, 3)" :key="match.id" :to="matchPlayPath(match)" class="ql-resume-item"><strong>{{ gameNames[match.gameType] }}</strong><span>{{ dateLabel(match.updatedAt) }}</span><span>继续 →</span></router-link></div></section>
    <div class="ql-section-heading"><h2>全部游戏 <span class="ql-count">{{ games.length }}</span></h2><n-input v-model:value="search" clearable placeholder="搜索游戏" aria-label="搜索游戏" class="ql-search" /></div>
    <game-feedback :loading="loading" :error="error" :empty="!filtered.length" empty-text="没有找到游戏，试试其他关键词" @retry="reload" />
    <div v-if="!loading" class="ql-game-grid">
      <article v-for="game in filtered" :key="game.type" class="ql-game-card ql-panel">
        <monopoly-city v-if="game.type === 'MONOPOLY'" cover />
        <adventure-artwork v-else-if="game.type === 'ADVENTURE'" cover />
        <game-artwork v-else :type="game.type" />
        <div class="ql-game-card-body">
          <div class="ql-actions ql-between"><h2>{{ game.name }}</h2><span class="ql-chip">{{ game.type === 'ADVENTURE' ? '私人故事' : `${game.minAi === game.maxAi ? game.minAi : `${game.minAi}–${game.maxAi}`} 位 AI` }}</span></div>
          <p class="ql-card-subtitle">{{ game.subtitle }}</p><p class="ql-card-description">{{ game.description }}</p>
          <div class="ql-card-meta"><span>{{ game.players }}</span><span>{{ game.duration }}</span></div>
          <router-link :to="game.type === 'ADVENTURE' ? '/game/adventure/create' : `/game/detail/${game.type}`" class="ql-card-start">{{ game.type === 'ADVENTURE' ? '开启故事' : '开始游戏' }} <span aria-hidden="true">→</span></router-link>
        </div>
      </article>
    </div>
    <footer class="ql-footnote"><span>独立对局 · 自动保存 · 支持续局</span><n-button text :loading="loading" @click="reload">刷新状态</n-button></footer>
  </main>
</template>
