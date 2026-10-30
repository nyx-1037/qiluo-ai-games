<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { NButton, NForm, NInput, NModal, NTag } from 'naive-ui'
import { deleteAgent, gameData, listAgents, listGameModels, saveAgent } from '@/api/game'
import type { GameAgent, GameModel } from '@/types/game'
import AgentAvatar from '@/components/game/AgentAvatar.vue'
import AgentFields from '@/components/game/AgentFields.vue'
import GameFeedback from '@/components/game/GameFeedback.vue'
import { useDebouncedQuery, useGamePage } from '../support'
import '@/styles/game.scss'
const agents = ref<GameAgent[]>([])
const models = ref<GameModel[]>([])
const search = ref('')
const query = useDebouncedQuery(search)
const filtered = computed(() => agents.value.filter((agent) => `${agent.name} ${agent.personality}`.toLowerCase().includes(query.value)))
const editor = ref(false)
const removing = ref<GameAgent>()
const blank = (): GameAgent => ({ name: '', avatar: 'orbit', personality: '均衡稳健', description: '', difficulty: 3, textModelId: null, decisionModelId: null })
const draft = ref<GameAgent>(blank())
const { loading, busy, error, success, reload, run } = useGamePage(async (signal) => {
  const [list, options] = await Promise.all([listAgents(signal), listGameModels(signal)])
  if (signal.aborted) return
  agents.value = gameData(list)
  models.value = gameData(options)
})
const modelName = (id: number | null | undefined) => id == null ? '管理员默认配置' : models.value.find((model) => model.id === id && model.enabled)?.name ?? '已下线模型'
const validModel = (id: number | null | undefined, kind: GameModel['kind']) => id == null || models.value.some((model) => model.id === id && model.kind === kind && model.enabled)
const validation = computed(() => {
  const value = draft.value
  if (!value.name.trim() || value.name.trim().length > 40) return '名称为 1–40 个字符'
  if (!value.personality.trim() || value.personality.length > 40) return '性格为 1–40 个字符'
  if (!Number.isInteger(value.difficulty) || value.difficulty < 1 || value.difficulty > 5) return '请选择 1–5 的整数难度'
  if ((value.description ?? '').length > 500) return '性格描述最多 500 个字符'
  if (!validModel(value.textModelId, 'TEXT') || !validModel(value.decisionModelId, 'DECISION')) return '所选模型已下线，请重新选择或清空以使用管理员默认配置'
  return ''
})
function edit(agent?: GameAgent) { draft.value = agent ? { ...agent, description: agent.description ?? '' } : blank(); error.value = ''; editor.value = true }
async function save() {
  if (validation.value) return
  const ok = await run(async (signal) => { await saveAgent({ ...draft.value, name: draft.value.name.trim() }, signal) }, '智能体已保存，已有对局的席位快照不会改变')
  if (ok) { editor.value = false; await reload() }
}
async function remove() {
  if (removing.value?.id == null) return
  const id = removing.value.id
  const ok = await run(async (signal) => { await deleteAgent(id, signal) }, '智能体已删除')
  if (ok) { removing.value = undefined; await reload() }
}
function closeDialogs() { editor.value = false; removing.value = undefined }
onDeactivated(closeDialogs)
onBeforeUnmount(closeDialogs)
</script>

<template>
  <main class="ql-game-page">
    <header class="ql-page-heading"><div><router-link to="/game/plaza" class="ql-back">← 游戏广场</router-link><h1>个人智能体</h1><p>熟悉的搭档，不同的棋风。配置可在开局时一键载入。</p></div><n-button type="primary" :disabled="loading || busy" @click="edit()">＋ 创建智能体</n-button></header>
    <div class="ql-section-heading"><h2>我的搭档 <span class="ql-count">{{ agents.length }}</span></h2><n-input v-model:value="search" class="ql-search" clearable placeholder="搜索名称、性格" aria-label="搜索智能体" /></div>
    <game-feedback :loading="loading" :error="error" :success="success" :empty="!filtered.length" empty-text="还没有搭档。创建一个专属于你的智能体吧。" @retry="reload" />
    <div v-if="!loading" class="ql-game-grid"><article v-for="agent in filtered" :key="agent.id" class="ql-panel ql-panel-body ql-agent-card"><div class="ql-actions"><agent-avatar :variant="agent.avatar" :size="56" /><div><h2>{{ agent.name }}</h2><p class="ql-muted">{{ agent.personality }}</p></div></div><p class="ql-agent-description">{{ agent.description || '不预设台词，用每一步表达风格。' }}</p><div class="ql-actions"><n-tag size="small">难度 {{ agent.difficulty }} / 5</n-tag></div><p class="ql-muted">文本：{{ modelName(agent.textModelId) }}<br />决策：{{ modelName(agent.decisionModelId) }}</p><div class="ql-agent-footer"><n-button :disabled="busy || agent.id == null" @click="edit(agent)">编辑配置</n-button><n-button quaternary type="error" :disabled="busy || agent.id == null" @click="removing = agent; error = ''">删除</n-button></div></article></div>
    <n-modal v-model:show="editor" preset="card" :title="draft.id == null ? '创建智能体' : '编辑智能体'" class="ql-game-dialog" :mask-closable="!busy" :closable="!busy" :close-on-esc="!busy"><n-form label-placement="top" @submit.prevent="save"><agent-fields v-model="draft" :models="models" :disabled="busy" /><p v-if="validation" class="ql-muted" role="status">{{ validation }}</p><p v-if="error" role="alert" class="ql-error-text">{{ error }}</p><div class="ql-actions ql-end"><n-button :disabled="busy" @click="editor = false">取消</n-button><n-button type="primary" attr-type="submit" :loading="busy" :disabled="!!validation">保存智能体</n-button></div></n-form></n-modal>
    <n-modal :show="!!removing" preset="card" title="删除这个智能体？" class="ql-game-dialog ql-dialog-small" :mask-closable="!busy" :closable="!busy" :close-on-esc="!busy" @update:show="value => { if (!value) removing = undefined }"><p>「{{ removing?.name }}」将从你的搭档列表中移除。已有对局和历史记录不受影响。</p><p v-if="error" class="ql-error-text" role="alert">{{ error }}</p><div class="ql-actions ql-end"><n-button :disabled="busy" @click="removing = undefined">保留</n-button><n-button type="error" :loading="busy" @click="remove">确认删除</n-button></div></n-modal>
  </main>
</template>
