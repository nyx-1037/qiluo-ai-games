<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { NInput } from 'naive-ui'

/**
 * 6 位房间号输入：3+3 两段，保留前导 0；整段粘贴（含空格）会自动拆到两段。
 * 提交与拼接都由调用方拿 modelValue 的 6 位字符串完成，页面不做二次清洗。
 */
const props = withDefaults(defineProps<{ modelValue: string; disabled?: boolean }>(), { disabled: false })
const emit = defineEmits<{ 'update:modelValue': [string]; submit: [] }>()

const first = ref('')
const second = ref('')
const secondInput = ref<InstanceType<typeof NInput> | null>(null)

function split(value: string) {
  const digits = value.replace(/\D/g, '').slice(0, 6)
  first.value = digits.slice(0, 3)
  second.value = digits.slice(3)
}

watch(() => props.modelValue, split, { immediate: true })

function emitValue() {
  emit('update:modelValue', `${first.value}${second.value}`)
}

function onFirst(raw: string) {
  const digits = raw.replace(/\D/g, '').slice(0, 6)
  if (digits.length > 3) {
    first.value = digits.slice(0, 3)
    second.value = digits.slice(3)
  } else {
    first.value = digits
  }
  emitValue()
  if (digits.length >= 3 && second.value.length < 3) secondInput.value?.focus()
}

function onSecond(raw: string) {
  const digits = raw.replace(/\D/g, '').slice(0, 6)
  if (digits.length > 3) {
    first.value = digits.slice(0, 3)
    second.value = digits.slice(3)
  } else {
    second.value = digits
  }
  emitValue()
}

function onSecondBackspace() {
  if (second.value || !first.value) return
  first.value = first.value.slice(0, -1)
  emitValue()
}

const complete = computed(() => /^\d{6}$/.test(props.modelValue))
</script>

<template>
  <div class="ql-room-code" role="group" aria-label="6 位房间号">
    <n-input
      :value="first"
      class="ql-room-code__seg mono"
      inputmode="numeric"
      :maxlength="6"
      :disabled="disabled"
      placeholder="000"
      aria-label="房间号前 3 位"
      @update:value="onFirst"
      @keyup.enter="complete && emit('submit')"
    />
    <span class="ql-room-code__dash" aria-hidden="true">–</span>
    <n-input
      ref="secondInput"
      :value="second"
      class="ql-room-code__seg mono"
      inputmode="numeric"
      :maxlength="6"
      :disabled="disabled"
      placeholder="000"
      aria-label="房间号后 3 位"
      @update:value="onSecond"
      @keydown.backspace="onSecondBackspace"
      @keyup.enter="complete && emit('submit')"
    />
  </div>
</template>

<style scoped>
.ql-room-code { display: flex; align-items: center; gap: 8px; }
.ql-room-code__seg { width: 84px; }
.ql-room-code__seg :deep(input) { text-align: center; letter-spacing: 4px; font-size: 18px; }
.ql-room-code__dash { color: var(--ql-text-secondary); font-size: 18px; }
</style>
