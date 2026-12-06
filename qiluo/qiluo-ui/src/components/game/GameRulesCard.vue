<script setup lang="ts">
// 规则卡：只展示调用方传入的规则文案，不请求目录接口、不补全任何规则内容。
import { ref } from 'vue'
import './GameRulesCard.scss'

const props = withDefaults(defineProps<{
  title: string
  rules: string[]
  ruleVersion?: string
  players?: string
  duration?: string
  defaultOpen?: boolean
}>(), { defaultOpen: false })

const open = ref(props.defaultOpen)
</script>

<template>
  <details v-if="rules.length" class="ql-rules-card" :open="open">
    <summary class="ql-rules-card__summary" @click.prevent="open = !open">
      <span class="ql-rules-eyebrow">游戏规则</span>
      <strong class="ql-rules-card__title">{{ title }}</strong>
      <span class="ql-rules-card__hint">{{ open ? '收起' : '展开' }}</span>
    </summary>
    <div class="ql-rules-card__body">
      <dl v-if="players || duration" class="ql-rules-meta">
        <div v-if="players"><dt>人数</dt><dd>{{ players }}</dd></div>
        <div v-if="duration"><dt>时长</dt><dd>{{ duration }}</dd></div>
      </dl>
      <ol>
        <li v-for="(rule, index) in rules" :key="index">
          <span class="mono">{{ String(index + 1).padStart(2, '0') }}</span>
          <p>{{ rule }}</p>
        </li>
      </ol>
      <p v-if="ruleVersion" class="ql-rules-version">规则版本 · {{ ruleVersion }}</p>
    </div>
  </details>
</template>
