<script setup lang="ts">
import { computed } from 'vue'
import { NFormItem, NInput, NInputNumber, NSelect } from 'naive-ui'
import { AGENT_AVATARS, AGENT_PERSONALITIES } from '@/constants/agents'
import type { AiMode, GameAgent, GameModel } from '@/types/game'
import AgentAvatar from './AgentAvatar.vue'
const props = defineProps<{ modelValue: GameAgent; models: GameModel[]; disabled?: boolean; compact?: boolean; mode?: AiMode }>()
const emit = defineEmits<{ 'update:modelValue': [value: GameAgent] }>()
function update<K extends keyof GameAgent>(key: K, value: GameAgent[K]) { emit('update:modelValue', { ...props.modelValue, [key]: value }) }
const modelOptions = (kind: GameModel['kind']) => {
  const options = props.models.filter((model) => model.enabled && model.kind === kind && model.id != null).map((model) => ({ label: `${model.name}${model.defaultModel ? ' · 默认模型' : ''}`, value: model.id!, disabled: false }))
  const selected = kind === 'TEXT' ? props.modelValue.textModelId : props.modelValue.decisionModelId
  if (selected != null && !options.some((option) => option.value === selected)) options.push({ label: '已下线模型 · 请重选或清空', value: selected, disabled: true })
  return options
}
const textOptions = computed(() => modelOptions('TEXT'))
const decisionOptions = computed(() => modelOptions('DECISION'))
const selectedText = computed(() => props.models.find((model) => model.enabled && model.kind === 'TEXT' && (props.modelValue.textModelId == null ? model.defaultModel : model.id === props.modelValue.textModelId)))
const outputs = { JSON_SCHEMA: 'JSON Schema', JSON_OBJECT: 'JSON Object', TEXT: '文本 JSON 严格解析' }
const personalities = computed(() => [...new Set([...AGENT_PERSONALITIES, '均衡稳健', '积极进攻', '谨慎防守', '随机应变', props.modelValue.personality].filter(Boolean))].map((value) => ({ label: value, value })))
</script>

<template>
  <div class="ql-form-grid">
    <n-form-item label="名称" required><n-input :value="modelValue.name" :disabled="disabled" maxlength="40" show-count placeholder="给你的搭档取个名字" @update:value="update('name', $event)" /></n-form-item>
    <n-form-item label="性格"><n-select :to="false" :value="modelValue.personality" :options="personalities" :disabled="disabled" @update:value="update('personality', $event)" /></n-form-item>
    <n-form-item v-if="!compact" label="矢量头像" class="ql-span-all">
      <div class="ql-actions"><button v-for="avatar in AGENT_AVATARS" :key="avatar" type="button" class="ql-avatar-choice" :class="{ selected: modelValue.avatar === avatar }" :aria-label="`选择${avatar}头像`" :aria-pressed="modelValue.avatar === avatar" :disabled="disabled" @click="update('avatar', avatar)"><agent-avatar :variant="avatar" :size="40" /></button></div>
    </n-form-item>
    <n-form-item label="文本模型"><n-select :to="false" :value="modelValue.textModelId" :options="textOptions" clearable :placeholder="mode === 'DECISION_ONLY' ? '当前模式不调用文本模型' : '默认模型'" :disabled="disabled || mode === 'DECISION_ONLY'" @update:value="update('textModelId', $event)" /></n-form-item>
    <n-form-item label="决策模型"><n-select :to="false" :value="modelValue.decisionModelId" :options="decisionOptions" clearable :placeholder="mode === 'TEXT_ONLY' ? '当前模式不调用决策模型' : '默认模型'" :disabled="disabled || mode === 'TEXT_ONLY'" @update:value="update('decisionModelId', $event)" /></n-form-item>
    <p v-if="mode !== 'DECISION_ONLY'" class="ql-span-all ql-capability-note" aria-live="polite">{{ selectedText ? `${selectedText.name} · ${outputs[selectedText.structuredOutput]} · ${selectedText.thinkingType === 'NONE' ? '不发送思考参数' : selectedText.thinkingType === 'REASONING_EFFORT' ? `声明等级：${selectedText.reasoningEfforts?.join(' / ') || '无'}` : '支持 enable_thinking'}` : '空编号使用同类默认模型；没有可用默认模型时由本地策略接管，不擅自选择其他模型。' }}</p>
    <n-form-item label="难度 · 1 入门 / 5 挑战"><n-input-number :value="modelValue.difficulty" :min="1" :max="5" :precision="0" :disabled="disabled" @update:value="update('difficulty', $event ?? 3)" /></n-form-item>
    <n-form-item label="补充性格描述" class="ql-span-all"><n-input :value="modelValue.description ?? ''" type="textarea" :maxlength="500" show-count :autosize="{ minRows: 2, maxRows: 4 }" placeholder="描述风格偏好，不会改变游戏规则" :disabled="disabled" @update:value="update('description', $event)" /></n-form-item>
  </div>
</template>
