<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, ref } from 'vue'
import { NAlert, NButton, NForm, NFormItem, NInput, NInputNumber, NModal, NSelect, NSwitch, NTag } from 'naive-ui'
import { gameData } from '@/api/game'
import { deleteModel, listModels, saveModel, testModel } from '@/api/gameModel'
import type { GameModel, ReasoningEffort } from '@/types/game'
import GameFeedback from '@/components/game/GameFeedback.vue'
import { effortNames, effortOptions, isMock, needsModelCredential, normalizeModel, outputNames, useDebouncedQuery, useGamePage } from '@/views/game/support'
import '@/styles/game.scss'

const models = ref<GameModel[]>([])
const search = ref('')
const query = useDebouncedQuery(search)
const filtered = computed(() => models.value.filter((model) => `${model.name} ${model.model} ${model.provider}`.toLowerCase().includes(query.value)))
const editor = ref(false)
const removing = ref<GameModel>()
const testing = ref<GameModel>()
const tested = ref<Record<number, string>>({})
const originalModel = ref<GameModel>()
const blank = (): GameModel => ({ name: '', kind: 'TEXT', provider: 'OPENAI', baseUrl: '', model: '', enabled: false, defaultModel: false, credentialType: 'ENV', credential: '', structuredOutput: 'JSON_SCHEMA', thinkingType: 'NONE', reasoningEffort: '', reasoningEfforts: [], thinkingEnabled: false, thinkingBudget: 0, maxTokens: 2048, contextTokens: 8192, timeoutSeconds: 30 })
const draft = ref<GameModel>(blank())
const { loading, busy, error, success, reload, run } = useGamePage(async (signal) => {
  const response = await listModels(signal)
  if (!signal.aborted) models.value = gameData(response).map((model) => ({ ...model, credential: '' }))
})
function edit(model?: GameModel) {
  draft.value = model ? normalizeModel({ ...model, credential: '' }) : blank()
  originalModel.value = model ? { ...model, credential: '' } : undefined
  error.value = ''
  editor.value = true
}
const needsCredential = computed(() => needsModelCredential(draft.value, originalModel.value))
const validation = computed(() => {
  const value = draft.value
  if (!value.name.trim() || value.name.length > 60 || !value.model.trim() || value.model.length > 100 || !value.baseUrl.trim()) return '请填写名称（最多60字）、模型标识（最多100字）和端点。'
  try {
    const url = new URL(value.baseUrl)
    if (!['https:', 'http:'].includes(url.protocol) || url.username || url.password || url.hash || url.search) return '端点须为 HTTP(S) 地址，不能内嵌凭证、查询参数或片段。'
    if (value.kind === 'DECISION' && !url.pathname.replace(/\/$/, '').endsWith('/systemone')) return 'System One 端点必须以 /systemone 结尾。'
  } catch { return '请填写有效的 HTTP(S) 端点地址。' }
  if (!Number.isInteger(value.maxTokens) || value.maxTokens < 16 || value.maxTokens > 8192) return '最大输出范围为 16–8192 Token。'
  if (!Number.isInteger(value.contextTokens) || value.contextTokens < 256 || value.contextTokens > 32768) return '上下文范围为 256–32768 Token。'
  if (!Number.isInteger(value.timeoutSeconds) || value.timeoutSeconds < 1 || value.timeoutSeconds > 40) return '超时范围为 1–40 秒。'
  if (value.defaultModel && !value.enabled) return '默认模型必须对玩家开放。'
  if (value.temperature != null && (!Number.isFinite(value.temperature) || value.temperature < 0 || value.temperature > 2 || value.kind !== 'TEXT')) return '温度仅支持文本模型，范围为 0–2。'
  if (!Number.isInteger(value.thinkingBudget ?? 0) || (value.thinkingBudget ?? 0) < 0 || (value.thinkingBudget ?? 0) > value.maxTokens) return '思考预算必须为 0 至最大输出 Token 的整数。'
  if (value.reasoningEffort && !value.reasoningEfforts?.includes(value.reasoningEffort as ReasoningEffort)) return '默认等级必须包含在能力声明中。'
  if (needsCredential.value && !value.credential.trim()) return '新增模型或更换目标、凭证方式时，请重新填写凭证引用或凭证。'
  if (value.credentialType === 'ENV' && value.credential && !/^[A-Za-z_][A-Za-z0-9_]*$/.test(value.credential.trim())) return '环境变量名称仅允许字母、数字和下划线，不能以数字开头。'
  return ''
})
function setThinking(thinkingType: GameModel['thinkingType']) { draft.value = normalizeModel({ ...draft.value, thinkingType }) }
function setEfforts(values: ReasoningEffort[]) { draft.value = normalizeModel({ ...draft.value, reasoningEfforts: values }) }
function setProvider(provider: GameModel['provider']) {
  if (draft.value.provider === provider) return
  draft.value.provider = provider
  draft.value.baseUrl = provider === 'TYPESAFE' ? 'https://api.typesafe.ai/v1/systemone' : ''
  draft.value.model = provider === 'TYPESAFE' ? 'jev-1.14.0' : provider === 'ALIYUN' ? 'decision-model-preview' : ''
  // 更换供应商时清除尚未提交的新凭证，避免误发。
  draft.value.credential = ''
}
function setKind(kind: GameModel['kind']) {
  if (draft.value.kind === kind) return
  draft.value.kind = kind
  draft.value.structuredOutput = kind === 'TEXT' ? 'JSON_SCHEMA' : 'TEXT'
  draft.value.timeoutSeconds = kind === 'TEXT' ? 30 : 10
  setThinking('NONE')
  setProvider(kind === 'TEXT' ? 'OPENAI' : 'TYPESAFE')
}
const providers = computed(() => (draft.value.kind === 'TEXT' ? ['OPENAI'] : ['TYPESAFE', 'ALIYUN']).map((value) => ({ label: value === 'OPENAI' ? 'OpenAI Compatible' : value === 'TYPESAFE' ? 'TypeSafe / System One' : '阿里云 / System One', value })))
async function save() {
  if (validation.value) return
  const data = normalizeModel({ ...draft.value, name: draft.value.name.trim(), baseUrl: draft.value.baseUrl.trim(), model: draft.value.model.trim() })
  if (data.credentialType === 'ENV') data.credential = data.credential.trim()
  const ok = await run(async (signal) => { await saveModel(data, signal) }, '模型配置已保存')
  data.credential = ''
  if (ok) { if (draft.value.id != null) delete tested.value[draft.value.id]; clearSensitive(); await reload() }
}
async function remove() {
  if (removing.value?.id == null) return
  const id = removing.value.id
  const ok = await run(async (signal) => { await deleteModel(id, signal) }, '模型已删除')
  if (ok) { removing.value = undefined; delete tested.value[id]; await reload() }
}
async function test() {
  if (testing.value?.id == null) return
  const id = testing.value.id
  const ok = await run(async (signal) => {
    const response = await testModel(id, signal)
    if (!signal.aborted) tested.value[id] = response.msg || '测试请求完成，请核对服务端结果'
  }, '测试请求已完成，请查看模型旁的返回结果')
  if (ok) testing.value = undefined
}
function clearSensitive() { draft.value.credential = ''; originalModel.value = undefined; editor.value = false; testing.value = undefined; removing.value = undefined }
onDeactivated(clearSensitive)
onBeforeUnmount(clearSensitive)
</script>

<template>
  <main class="ql-game-page">
    <header class="ql-page-heading"><div><div class="ql-eyebrow">模型注册表</div><h1>游戏模型 <n-tag v-if="isMock" size="small" type="warning">模拟环境 · 测试不代表真实连通</n-tag></h1><p>管理文本与决策模型的能力、默认配置及安全凭证。</p></div><n-button type="primary" :disabled="busy || loading" @click="edit()">＋ 新增模型</n-button></header>
    <n-alert type="info" :show-icon="false" class="ql-feedback">玩家模型编号留空时只使用同类管理员默认模型；没有可用默认时本地接管。每类最多一个默认，变更不会改写在途任务快照。</n-alert>
    <div class="ql-section-heading"><h2>模型注册表 <span class="ql-count">{{ models.length }}</span></h2><div class="ql-actions"><n-input v-model:value="search" clearable placeholder="搜索模型或供应商" aria-label="搜索模型" class="ql-search" /><n-button :loading="loading" :disabled="busy" @click="reload">刷新</n-button></div></div>
    <game-feedback :loading="loading" :error="error" :success="success" :empty="!filtered.length" empty-text="暂无模型。添加后，普通玩家即可选择使用。" @retry="reload" />
    <div v-if="!loading" class="ql-game-grid"><article v-for="model in filtered" :key="model.id" class="ql-panel ql-panel-body ql-agent-card"><div class="ql-section-heading"><h3>{{ model.name }}</h3><div class="ql-actions"><n-tag v-if="model.defaultModel" size="small" type="info">管理员默认</n-tag><n-tag size="small" :type="model.enabled ? 'success' : 'default'">{{ model.enabled ? '已开放' : '未开放' }}</n-tag></div></div><p>{{ model.kind === 'TEXT' ? '文本' : '决策' }} · {{ model.provider }} · {{ model.model }}</p><p class="ql-muted">{{ model.kind === 'TEXT' ? outputNames[model.structuredOutput] : 'System One 独立决策协议' }} · {{ model.configured ? '凭证已配置' : '凭证未确认' }}</p><p class="ql-muted">{{ model.thinkingType }} · 等级 {{ model.reasoningEfforts?.join(' / ') || '未声明' }} · 默认等级 {{ model.reasoningEffort || '不发送' }}</p><p class="ql-muted">温度 {{ model.temperature ?? '未设置' }} · 思考预算 {{ model.thinkingBudget ?? 0 }} · {{ model.timeoutSeconds }}s · 配置 v{{ model.version ?? '—' }}</p><p v-if="model.id != null && tested[model.id]" class="ql-call-message" role="status">{{ tested[model.id] }}</p><div class="ql-agent-footer"><n-button :disabled="busy || model.id == null" @click="edit(model)">编辑</n-button><n-button :disabled="busy || model.id == null" @click="testing = model; error = ''">测试</n-button><n-button type="error" quaternary :disabled="busy || model.id == null" @click="removing = model; error = ''">删除</n-button></div></article></div>
    <n-modal :show="editor" preset="card" :title="draft.id == null ? '新增模型' : '编辑模型'" class="ql-game-dialog" :closable="!busy" :mask-closable="!busy" :close-on-esc="!busy" @update:show="value => { if (!value && !busy) clearSensitive() }">
      <n-form label-placement="top" :disabled="busy" @submit.prevent="save"><div class="ql-form-grid">
        <n-form-item label="显示名称" required><n-input v-model:value="draft.name" maxlength="60" placeholder="玩家看到的名称" /></n-form-item>
        <n-form-item label="类型（已保存类型不可变，请新建）"><n-select :value="draft.kind" :disabled="draft.id != null" :options="[{ label: '文本模型', value: 'TEXT' }, { label: '决策模型', value: 'DECISION' }]" @update:value="setKind" /></n-form-item>
        <n-form-item label="供应商"><n-select :value="draft.provider" :options="providers" @update:value="setProvider" /></n-form-item>
        <n-form-item label="模型标识" required><n-input v-model:value="draft.model" maxlength="100" placeholder="供应商定义的模型标识" /></n-form-item>
        <n-form-item label="Base URL / System One 端点" required class="ql-span-all"><n-input v-model:value="draft.baseUrl" maxlength="500" placeholder="https://…（需在部署出站白名单内）" /></n-form-item>
        <n-alert v-if="draft.provider === 'ALIYUN'" type="info" :show-icon="false" class="ql-span-all ql-feedback">填写所属工作空间的 System One 端点，不是 /chat/completions。本平台上下文上限为 32768 Token。</n-alert>
        <n-form-item label="凭证方式"><n-select v-model:value="draft.credentialType" :options="[{ label: '环境变量引用（推荐）', value: 'ENV' }, { label: '服务端加密存储', value: 'ENCRYPTED' }]" @update:value="draft.credential = ''" /></n-form-item>
        <n-form-item :label="draft.credentialType === 'ENV' ? '环境变量名称' : '新的 API 凭证'" :required="needsCredential"><n-input v-model:value="draft.credential" :type="draft.credentialType === 'ENV' ? 'text' : 'password'" autocomplete="off" maxlength="4096" :placeholder="!needsCredential ? '留空保留原凭证' : '填写新的凭证或部署引用，不会回显'" /></n-form-item>
        <n-alert v-if="draft.credentialType === 'ENCRYPTED'" type="warning" class="ql-span-all ql-feedback">需部署服务端加密主密钥；未配置时拒绝保存。浏览器不持久化凭证。</n-alert>
        <n-form-item v-if="draft.kind === 'TEXT'" label="结构化输出"><n-select v-model:value="draft.structuredOutput" :options="Object.entries(outputNames).map(([value, label]) => ({ value, label }))" /></n-form-item>
        <n-form-item v-if="draft.kind === 'TEXT'" label="思考能力"><n-select :value="draft.thinkingType" :options="[{ label: '不支持 / 不发送参数', value: 'NONE' }, { label: 'reasoning_effort', value: 'REASONING_EFFORT' }, { label: 'enable_thinking', value: 'ENABLE_THINKING' }]" @update:value="setThinking" /></n-form-item>
        <n-alert v-if="draft.kind === 'DECISION'" type="info" :show-icon="false" class="ql-span-all ql-feedback">System One 不发送文本思考或温度参数。选择概率和模型置信度不是胜率。</n-alert>
        <n-form-item v-if="draft.thinkingType === 'REASONING_EFFORT'" label="声明支持的推理等级" class="ql-span-all"><n-select :value="draft.reasoningEfforts" multiple :options="Object.entries(effortNames).map(([value, label]) => ({ value, label: `${label} · ${value}` }))" @update:value="setEfforts" /></n-form-item>
        <n-form-item v-if="draft.thinkingType === 'REASONING_EFFORT'" label="默认推理等级"><n-select v-model:value="draft.reasoningEffort" :options="effortOptions(draft.reasoningEfforts ?? []).map(option => option.value === '' ? { ...option, label: '不发送默认等级参数' } : option)" /></n-form-item>
        <n-form-item v-if="draft.thinkingType === 'ENABLE_THINKING'" label="默认启用思考"><n-switch v-model:value="draft.thinkingEnabled" /></n-form-item>
        <n-form-item v-if="draft.thinkingType === 'ENABLE_THINKING'" label="思考预算（0 表示不发送）"><n-input-number v-model:value="draft.thinkingBudget" :min="0" :max="draft.maxTokens" :precision="0" /></n-form-item>
        <n-form-item v-if="draft.kind === 'TEXT'" label="温度（新建留空不发送，编辑留空保留）"><n-input-number v-model:value="draft.temperature" :min="0" :max="2" :step="0.1" /></n-form-item>
        <n-form-item label="最大输出 Token"><n-input-number v-model:value="draft.maxTokens" :min="16" :max="8192" :precision="0" /></n-form-item>
        <n-form-item label="上下文 Token"><n-input-number v-model:value="draft.contextTokens" :min="256" :max="32768" :precision="0" /></n-form-item>
        <n-form-item label="超时（秒）"><n-input-number v-model:value="draft.timeoutSeconds" :min="1" :max="40" :precision="0" /></n-form-item>
        <n-form-item label="对玩家开放"><n-switch v-model:value="draft.enabled" @update:value="value => { if (!value) draft.defaultModel = false }" /></n-form-item>
        <n-form-item label="设为同类管理员默认"><n-switch v-model:value="draft.defaultModel" :disabled="!draft.enabled" /></n-form-item>
      </div><p v-if="validation" class="ql-muted" role="status">{{ validation }}</p><p v-if="error" class="ql-error-text" role="alert">{{ error }}</p><div class="ql-actions ql-end"><n-button :disabled="busy" @click="clearSensitive">取消</n-button><n-button type="primary" attr-type="submit" :loading="busy" :disabled="!!validation">保存配置</n-button></div></n-form>
    </n-modal>
    <n-modal :show="!!removing || !!testing" preset="card" :title="removing ? '删除模型配置？' : '执行连通性测试？'" class="ql-game-dialog ql-dialog-small" :closable="!busy" :mask-closable="!busy" :close-on-esc="!busy" @update:show="value => { if (!value) { removing = undefined; testing = undefined } }"><p>{{ removing ? '删除后新回合不再使用此模型，已有存档保留。' : isMock ? '仅运行本地固定样例，不访问真实模型，成功不代表供应商连通。' : '提交固定小样例测试，可能产生实际调用与额度消耗。' }}</p><p v-if="error" class="ql-error-text" role="alert">{{ error }}</p><div class="ql-actions ql-end"><n-button :disabled="busy" @click="removing = undefined; testing = undefined">取消</n-button><n-button :type="removing ? 'error' : 'primary'" :loading="busy" @click="removing ? remove() : test()">{{ removing ? '确认删除' : '确认测试' }}</n-button></div></n-modal>
  </main>
</template>
