<script setup lang="ts">
// 棋盘主题选择器：只发出选中值，不读写任何对局数据。
import { useId } from 'vue'
import { boardThemes, boardThemeStyle } from './boardThemes'

const props = withDefaults(defineProps<{ modelValue: string; disabled?: boolean }>(), { disabled: false })
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()
const groupName = `ql-board-theme-${useId()}`

function select(value: string) {
  if (!props.disabled) emit('update:modelValue', value)
}
</script>

<template>
  <div class="ql-board-theme" role="radiogroup" aria-label="棋盘主题">
    <label
      v-for="theme in boardThemes"
      :key="theme.value"
      class="ql-board-theme__item"
      :class="{ selected: theme.value === modelValue }"
    >
      <input
        class="ql-board-theme__input"
        type="radio"
        :name="groupName"
        :value="theme.value"
        :checked="theme.value === modelValue"
        :disabled="disabled"
        :aria-label="`${theme.label}：${theme.description}`"
        @change="select(theme.value)"
      />
      <span class="ql-board-theme__swatch" :style="boardThemeStyle(theme.value)" aria-hidden="true"><i></i><i></i><i></i></span>
      <span class="ql-board-theme__text">
        <strong>{{ theme.label }}</strong>
        <small>{{ theme.description }}</small>
      </span>
    </label>
  </div>
</template>

<style scoped>
.ql-board-theme { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 200px), 1fr)); gap: 8px; min-width: 0; }
.ql-board-theme__item {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 44px;
  padding: 8px 10px;
  border: 1px solid var(--ql-border);
  border-radius: 8px;
  background: var(--ql-bg);
  color: var(--ql-text);
  cursor: pointer;
}
.ql-board-theme__item.selected { border-color: var(--ql-primary); background: var(--ql-game-soft, var(--ql-bg-muted)); }
.ql-board-theme__item:focus-within { outline: 2px solid var(--ql-ring); outline-offset: 2px; }
.ql-board-theme__item:has(.ql-board-theme__input:disabled) { cursor: not-allowed; opacity: .55; }
.ql-board-theme__input { flex: 0 0 auto; margin: 0; accent-color: var(--ql-primary); }
.ql-board-theme__swatch { display: inline-flex; flex: 0 0 auto; gap: 2px; padding: 3px; border: 1px solid var(--ql-border); border-radius: 6px; }
.ql-board-theme__swatch i { width: 12px; height: 22px; border-radius: 3px; }
.ql-board-theme__swatch i:nth-child(1) { background: var(--ql-game-board, var(--ql-bg-muted)); }
.ql-board-theme__swatch i:nth-child(2) { background: var(--ql-game-line, var(--ql-border)); }
.ql-board-theme__swatch i:nth-child(3) { background: var(--ql-game-warm, var(--ql-bg-muted)); }
.ql-board-theme__text { display: grid; min-width: 0; }
.ql-board-theme__text strong { font-size: 13px; }
.ql-board-theme__text small { color: var(--ql-text-secondary); font-size: 11px; overflow-wrap: anywhere; }
</style>
