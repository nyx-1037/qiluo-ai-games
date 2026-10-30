<script setup lang="ts">
import { computed, onBeforeUnmount, onDeactivated, ref } from 'vue'
import { NAlert, NButton, NForm, NFormItem, NInput, NInputNumber, NModal, NSelect, NTag } from 'naive-ui'
import { gameData } from '@/api/game'
import { getGameQuota, listGameCalls, saveGameQuota } from '@/api/gameModel'
import { gameQuotaBounds, type GameCall, type GameQuota } from '@/types/game'
import GameFeedback from '@/components/game/GameFeedback.vue'
import { dateLabel, isMock, quotaChanged, quotaFields, useDebouncedQuery, useGamePage } from '@/views/game/support'
import '@/styles/game.scss'

const calls = ref<GameCall[]>([])
const quota = ref<GameQuota>()
const original = ref<GameQuota>()
const search = ref('')
const query = useDebouncedQuery(search)
const status = ref('ALL')
const discard = ref(false)
const hasSimulated = computed(() => isMock || calls.value.some((call) => call.simulated))
const statuses = computed(() => [{ label: '全部状态', value: 'ALL' }, ...[...new Set(calls.value.map((call) => call.status))].map((value) => ({ label: value, value }))])
const filtered = computed(() => calls.value.filter((call) => (status.value === 'ALL' || call.status === status.value) && `${call.userName} ${call.model} ${call.requestedModel ?? ''} ${call.provider} ${call.message} ${call.requestId ?? ''} ${call.jobId ?? ''}`.toLowerCase().includes(query.value)).sort((a, b) => b.createdAt.localeCompare(a.createdAt)))
const known = (value: number) => Number.isFinite(value) && value >= 0
const amount = (value: number) => known(value) ? value.toLocaleString() : '未知'
const measured = (call: GameCall) => known(call.inputTokens) && known(call.outputTokens)
const total = (list: GameCall[]) => list.filter(measured).reduce((sum, call) => sum + call.inputTokens + call.outputTokens, 0)
const confirmed = computed(() => calls.value.filter((call) => !call.simulated && call.actualRequest === true && call.estimated === false && measured(call)))
const estimated = computed(() => calls.value.filter((call) => !call.simulated && call.estimated === true && measured(call)))
const simulated = computed(() => calls.value.filter((call) => call.simulated))
const pending = computed(() => calls.value.filter((call) => call.actualRequest == null).length)
const latencyRecords = computed(() => calls.value.filter((call) => !call.simulated && call.actualRequest === true && known(call.latencyMs)))
const average = computed(() => latencyRecords.value.length ? Math.round(latencyRecords.value.reduce((sum, call) => sum + call.latencyMs, 0) / latencyRecords.value.length) : null)
const failures = computed(() => calls.value.filter((call) => !['SUCCESS', 'COMPLETED', 'OK', 'PENDING'].includes(call.status.toUpperCase())).length)
// 已确认用量必须同时有请求确认与完整数值，不能把缺省字段当作成功证据。
function metering(call: GameCall) {
  if (call.actualRequest === false) return '未发请求，无供应商用量'
  if (call.estimated === true) return '估算 / 预留 Token（非实际 usage）'
  if (call.estimated === false && call.actualRequest === true && measured(call)) return '已确认 usage'
  return '计量尚未确认'
}
const requestLabel = (call: GameCall) => call.actualRequest === true ? '已发起请求' : call.actualRequest === false ? '未发起请求' : '是否发起尚未确认'
const changed = computed(() => quotaChanged(quota.value, original.value))
const valid = computed(() => !!quota.value && quotaFields.every((key) => Number.isSafeInteger(quota.value![key]) && quota.value![key] >= gameQuotaBounds[key].min && quota.value![key] <= gameQuotaBounds[key].max))
const labels = { dailyCalls: '每日调用上限', dailyTokens: '每日 Token 上限', rpm: '每分钟请求数（RPM）', concurrency: '用户并发上限' }
const { loading, busy, error, success, reload, run } = useGamePage(async (signal) => {
  const [list, limits] = await Promise.all([listGameCalls(signal), getGameQuota(signal)])
  if (signal.aborted) return
  const saved = gameData(limits)
  calls.value = gameData(list)
  // 恢复页面时保留未保存的配置，但用量始终刷新为服务端记录。
  quota.value = changed.value && quota.value ? { ...quota.value, usedCalls: saved.usedCalls, usedTokens: saved.usedTokens } : { ...saved }
  original.value = { ...saved }
})
async function save() {
  if (!quota.value || !valid.value || !changed.value) return
  const data = { ...quota.value }
  const ok = await run(async (signal) => {
    const saved = gameData(await saveGameQuota(data, signal))
    if (!signal.aborted) { quota.value = { ...saved }; original.value = { ...saved } }
  }, '额度配置已保存，管理员同样受限')
  if (ok) await reload()
}
function refresh() { if (changed.value) discard.value = true; else void reload() }
async function discardAndReload() {
  discard.value = false
  if (original.value) quota.value = { ...original.value }
  await reload()
}
onDeactivated(() => { discard.value = false })
onBeforeUnmount(() => { discard.value = false })
</script>

<template>
  <main class="ql-game-page">
    <header class="ql-page-heading"><div><div class="ql-eyebrow">AI OBSERVABILITY</div><h1>游戏 AI 监控 <n-tag v-if="hasSimulated" size="small" type="warning">含模拟数据，不代表真实调用</n-tag></h1><p>区分估算、实际请求与供应商确认结果；不展示凭证、原始请求或私有推理。</p></div><n-button :loading="loading" :disabled="busy" @click="refresh">刷新监控</n-button></header>
    <game-feedback :loading="loading" :error="error" :success="success" @retry="refresh" />
    <template v-if="!loading && original">
      <div class="ql-metric-grid">
        <div class="ql-metric ql-panel"><span>当前返回记录</span><strong>{{ calls.length.toLocaleString() }}</strong><span>{{ pending }} 条请求状态未确认 · {{ failures }} 条异常 / 接管</span></div>
        <div class="ql-metric ql-panel"><span>真实请求 · 已确认 Token</span><strong>{{ total(confirmed).toLocaleString() }}</strong><span>{{ confirmed.length }} 条，排除模拟与估算</span></div>
        <div class="ql-metric ql-panel"><span>估算 / 预留 Token</span><strong>{{ total(estimated).toLocaleString() }}</strong><span>{{ estimated.length }} 条，不等同实际供应商用量</span></div>
        <div class="ql-metric ql-panel"><span>真实请求平均耗时</span><strong>{{ average == null ? '—' : average.toLocaleString() }}<small v-if="average != null"> ms</small></strong><span>{{ latencyRecords.length }} 条有耗时的真实请求</span></div>
      </div>
      <n-alert v-if="hasSimulated" type="warning" :show-icon="false" class="ql-feedback">模拟记录 {{ simulated.length }} 条，模拟 Token {{ total(simulated).toLocaleString() }}；模拟请求状态、模型确认、耗时及用量仅演示契约，不计入真实统计。</n-alert>
      <div class="ql-admin-layout">
        <section class="ql-panel ql-panel-body">
          <div class="ql-section-heading"><h2>调用记录</h2><n-select v-model:value="status" :options="statuses" aria-label="调用状态" class="ql-filter-select" /></div>
          <n-input v-model:value="search" clearable placeholder="搜索用户、模型、请求 / 任务编号" aria-label="搜索调用记录" />
          <game-feedback :empty="!filtered.length" empty-text="暂无符合条件的调用记录" />
          <article v-for="call in filtered" :key="call.id" class="ql-activity-block ql-call-record">
            <div class="ql-section-heading"><strong>{{ call.userName }}</strong><n-tag size="small">{{ call.status }}</n-tag><n-tag v-if="call.simulated" size="small" type="warning">模拟记录 / 模拟耗时</n-tag></div>
            <dl class="ql-call-details">
              <div><dt>请求模型</dt><dd>{{ call.requestedModel || '未记录' }}</dd></div>
              <div><dt>实际模型</dt><dd>{{ call.actualModelKnown === true && call.model ? call.model : '未知，供应商未确认' }} <span v-if="call.simulated">（模拟）</span></dd></div>
              <div><dt>请求状态</dt><dd>{{ requestLabel(call) }}{{ call.simulated ? '（模拟）' : '' }}</dd></div>
              <div><dt>计量来源</dt><dd>{{ metering(call) }}{{ call.simulated ? '（模拟）' : '' }}</dd></div>
              <div><dt>Token（入 / 出）</dt><dd>{{ amount(call.inputTokens) }} / {{ amount(call.outputTokens) }}</dd></div>
              <div><dt>耗时 / 供应商</dt><dd>{{ amount(call.latencyMs) }}{{ known(call.latencyMs) ? ' ms' : '' }} · {{ call.provider }}</dd></div>
              <div><dt>请求编号</dt><dd>{{ call.requestId || '未返回' }}</dd></div>
              <div><dt>任务编号</dt><dd>{{ call.jobId || '无关联任务' }}</dd></div>
              <div><dt>配置版本</dt><dd>{{ call.configVersion ?? '未记录' }}</dd></div>
              <div><dt>时间</dt><dd>{{ dateLabel(call.createdAt) }}</dd></div>
            </dl>
            <p class="ql-call-message">{{ call.message || '无补充消息' }}</p>
          </article>
        </section>
        <aside v-if="quota" class="ql-panel ql-panel-body">
          <h2>每用户额度</h2><p class="ql-muted">管理员不自动豁免</p>
          <n-form label-placement="top" :disabled="busy" @submit.prevent="save">
            <n-form-item v-for="key in quotaFields" :key="key" :label="`${labels[key]}（${gameQuotaBounds[key].min.toLocaleString()}–${gameQuotaBounds[key].max.toLocaleString()}）`"><n-input-number v-model:value="quota[key]" :min="gameQuotaBounds[key].min" :max="gameQuotaBounds[key].max" :precision="0" /></n-form-item>
            <n-alert type="info" :show-icon="false" class="ql-feedback">当前额度视图：已用 {{ amount(original?.usedCalls ?? quota.usedCalls) }} 次 / {{ amount(original?.usedTokens ?? quota.usedTokens) }} Token。额度不足时禁止付费调用，由规则策略接管。</n-alert>
            <p v-if="changed" class="ql-muted" role="status">有未保存的修改</p><p v-if="!valid" class="ql-error-text">请填写各项标注范围内的整数。</p>
            <n-button block type="primary" attr-type="submit" :loading="busy" :disabled="!changed || !valid">保存额度配置</n-button>
          </n-form>
        </aside>
      </div>
    </template>
    <n-modal v-model:show="discard" preset="card" title="放弃未保存的额度修改？" class="ql-game-dialog ql-dialog-small"><p>刷新会丢弃尚未保存的配置。</p><div class="ql-actions ql-end"><n-button @click="discard = false">继续编辑</n-button><n-button type="warning" @click="discardAndReload">放弃修改并刷新</n-button></div></n-modal>
  </main>
</template>
