<script setup lang="ts">
import { computed } from 'vue'
import { NSlider } from 'naive-ui'
import { BOARD_THEMES, type BoardThemeKey } from './boardThemes'

const props = withDefaults(defineProps<{
  modelValue: BoardThemeKey
  size?: 'sm' | 'md'
  disabled?: boolean
  showOpacity?: boolean
  opacity?: number
}>(), { size: 'md', disabled: false, showOpacity: false, opacity: 55 })
const emit = defineEmits<{
  'update:modelValue': [value: BoardThemeKey]
  'update:opacity': [value: number]
}>()
const theme = computed({
  get: () => props.modelValue,
  set: (value: BoardThemeKey) => emit('update:modelValue', value),
})
</script>

<template>
  <div
    class="ql-theme-picker"
    :class="[`ql-theme-picker--${size}`, { 'ql-theme-picker--stacked': showOpacity }]"
    role="group"
    aria-label="棋盘材质"
  >
    <div class="ql-theme-chips">
      <button
        v-for="item in BOARD_THEMES"
        :key="item.key"
        type="button"
        class="ql-theme-chip"
        :class="{ selected: item.key === modelValue }"
        :aria-pressed="item.key === modelValue"
        :disabled="disabled"
        :title="item.description"
        @click="theme = item.key"
      >
        <span class="ql-theme-swatch" aria-hidden="true"><i v-for="(color, index) in item.swatch" :key="index" :style="{ background: color }" /></span>
        <span class="ql-theme-name">{{ item.label }}</span>
      </button>
    </div>
    <div v-if="showOpacity" class="ql-theme-opacity">
      <span class="ql-theme-opacity-label">背景透明度</span>
      <n-slider
        class="ql-theme-opacity-slider"
        :value="opacity"
        :min="0"
        :max="100"
        :step="5"
        :disabled="disabled"
        aria-label="背景透明度"
        @update:value="(value: number) => emit('update:opacity', value)"
      />
      <span class="ql-theme-opacity-value">{{ opacity }}%</span>
    </div>
  </div>
</template>

<style scoped>
.ql-theme-picker { display: inline-flex; flex-wrap: wrap; gap: 6px; }
.ql-theme-picker--stacked { display: flex; flex-direction: column; align-items: flex-start; gap: 8px; width: 100%; }
.ql-theme-chips { display: inline-flex; flex-wrap: wrap; gap: 6px; }
.ql-theme-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 32px;
  padding: 3px 10px 3px 4px;
  border: 1px solid var(--ql-border);
  border-radius: 999px;
  background: var(--ql-bg);
  color: var(--ql-text-secondary);
  font-size: 12px;
  line-height: 1.4;
  cursor: pointer;
  transition: border-color .15s ease, color .15s ease, background-color .15s ease;
}
.ql-theme-chip:hover:not(:disabled) { border-color: var(--ql-primary); color: var(--ql-text); }
.ql-theme-chip.selected { border-color: var(--ql-primary); outline: 1px solid var(--ql-primary); color: var(--ql-text); background: var(--ql-game-soft, var(--ql-bg-muted)); }
.ql-theme-chip:disabled { cursor: not-allowed; opacity: .55; }
.ql-theme-chip:focus-visible { outline: 2px solid var(--ql-ring); outline-offset: 2px; }
.ql-theme-swatch { display: inline-flex; gap: 2px; padding: 2px; border: 1px solid var(--ql-border); border-radius: 999px; }
.ql-theme-swatch i { width: 8px; height: 8px; border-radius: 50%; }
.ql-theme-picker--sm .ql-theme-chip { min-height: 28px; padding: 2px 8px 2px 3px; font-size: 11px; }
.ql-theme-picker--sm .ql-theme-swatch i { width: 6px; height: 6px; }
.ql-theme-opacity { display: flex; align-items: center; gap: 10px; width: min(300px, 100%); }
.ql-theme-opacity-label { color: var(--ql-text-secondary); font-size: 12px; white-space: nowrap; }
.ql-theme-opacity-slider { flex: 1 1 120px; min-width: 90px; }
.ql-theme-opacity-value { min-width: 36px; color: var(--ql-text-secondary); font-size: 12px; font-variant-numeric: tabular-nums; text-align: right; }
</style>
