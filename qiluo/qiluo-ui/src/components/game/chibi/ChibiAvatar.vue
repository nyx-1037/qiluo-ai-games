<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, ref, watch } from 'vue'
import { getActivePinia } from 'pinia'
import { useSettingsStore } from '@/stores/settings'
import {
  chibiThemeVars,
  pickChibiQuip,
  resolveChibiTheme,
  type ChibiMood,
  type ChibiTheme,
} from './chibiThemes'
import './ChibiAvatar.scss'

const props = withDefaults(defineProps<{
  theme?: ChibiTheme | string
  mood?: ChibiMood
  thinking?: boolean
  interactive?: boolean
  reducedMotion?: boolean
  motion?: 'full' | 'calm'
  label?: string
}>(), {
  theme: 'ocean',
  mood: 'idle',
  thinking: false,
  interactive: true,
  reducedMotion: false,
  motion: 'full',
  label: '戳一戳鲸鱼女仆',
})

const emit = defineEmits<{ poke: [value: { theme: ChibiTheme; mood: ChibiMood }] }>()

type ChibiAction = 'cheer' | 'wave' | 'hop' | 'spin' | 'nod' | 'heart' | 'stretch'
const IDLE_ACTIONS: readonly ChibiAction[] = ['wave', 'hop', 'nod', 'heart', 'stretch', 'spin']
const POKE_ACTIONS: readonly ChibiAction[] = ['cheer', 'wave', 'hop', 'heart', 'stretch', 'spin']
const ACTION_MS: Record<ChibiAction, number> = {
  cheer: 900,
  wave: 1400,
  hop: 900,
  spin: 900,
  nod: 1100,
  heart: 1300,
  stretch: 1200,
}

const settingsStore = getActivePinia() ? useSettingsStore() : undefined
const enabled = computed(() => settingsStore?.virtualAvatars ?? true)
const resolvedTheme = computed(() => resolveChibiTheme(props.theme))
const assetBase = `${import.meta.env.BASE_URL.replace(/\/$/, '')}/chibi`
const layerSrc = (layer: string) => `${assetBase}/${resolvedTheme.value}/${layer}.svg`
const motionSeed = Math.random()
const themeStyle = computed(() => ({
  ...chibiThemeVars(resolvedTheme.value),
  '--chibi-blink-delay': `${(-motionSeed * 6.6).toFixed(2)}s`,
  '--chibi-hair-delay': `${(-motionSeed * 5.8).toFixed(2)}s`,
  '--chibi-arm-delay': `${(-motionSeed * 6.2).toFixed(2)}s`,
  '--chibi-head-delay': `${(-motionSeed * 6.2).toFixed(2)}s`,
}))
const poked = ref(false)
const bubble = ref('')
const idleAction = ref<ChibiAction>()
const pokeAction = ref<ChibiAction>()
const rootEl = ref<HTMLElement>()
let bubbleTimer: ReturnType<typeof setTimeout> | undefined
let idleTimer: ReturnType<typeof setTimeout> | undefined
let idleActionTimer: ReturnType<typeof setTimeout> | undefined
let pokeActionTimer: ReturnType<typeof setTimeout> | undefined
const displayMood = computed<ChibiMood>(() => poked.value ? 'cheer' : props.mood)
const activeAction = computed(() => pokeAction.value ?? idleAction.value)
const rootClass = computed(() => {
  const classes: (string | Record<string, boolean>)[] = [
    `ql-chibi--${resolvedTheme.value}`,
    `ql-chibi--${displayMood.value}`,
    {
      'ql-chibi--calm': props.motion === 'calm',
      'is-poking': poked.value,
      'is-thinking': props.thinking && displayMood.value === 'focus',
      'is-reduced': props.reducedMotion,
    },
  ]
  if (activeAction.value) classes.push(`is-action-${activeAction.value}`)
  return classes
})

function canIdle() {
  return enabled.value && !props.reducedMotion && props.motion !== 'calm' && !poked.value && displayMood.value === 'idle'
}

function pickAction(list: readonly ChibiAction[]): ChibiAction {
  return list[Math.floor(Math.random() * list.length)] ?? 'wave'
}

function clearTimer() {
  if (bubbleTimer) {
    clearTimeout(bubbleTimer)
    bubbleTimer = undefined
  }
}

function clearIdleTimer() {
  if (idleTimer) {
    clearTimeout(idleTimer)
    idleTimer = undefined
  }
}

function clearIdleAction() {
  clearIdleTimer()
  if (idleActionTimer) {
    clearTimeout(idleActionTimer)
    idleActionTimer = undefined
  }
  idleAction.value = undefined
}

function clearPokeAction() {
  if (pokeActionTimer) {
    clearTimeout(pokeActionTimer)
    pokeActionTimer = undefined
  }
  pokeAction.value = undefined
}

function clearActions() {
  clearIdleAction()
  clearPokeAction()
}

function scheduleIdle() {
  clearIdleTimer()
  if (!canIdle()) return
  idleTimer = setTimeout(() => {
    idleTimer = undefined
    if (!canIdle()) return
    const action = pickAction(IDLE_ACTIONS)
    idleAction.value = action
    idleActionTimer = setTimeout(() => {
      idleAction.value = undefined
      idleActionTimer = undefined
      scheduleIdle()
    }, ACTION_MS[action])
  }, 4200 + Math.random() * 5200)
}

function triggerPokeAction() {
  clearPokeAction()
  if (!enabled.value || props.reducedMotion || props.motion === 'calm') return
  const action = pickAction(POKE_ACTIONS)
  pokeAction.value = action
  pokeActionTimer = setTimeout(() => {
    pokeAction.value = undefined
    pokeActionTimer = undefined
  }, ACTION_MS[action])
}

function resetLook() {
  rootEl.value?.style.setProperty('--look-x', '0')
  rootEl.value?.style.setProperty('--look-y', '0')
}

function resetState() {
  clearTimer()
  poked.value = false
  bubble.value = ''
  resetLook()
  clearActions()
}

function track(event: Event) {
  if (!props.interactive || props.reducedMotion || props.motion === 'calm') return
  const pointer = event as PointerEvent
  if (pointer.pointerType !== 'mouse') return
  const element = event.currentTarget as HTMLElement
  const rect = element.getBoundingClientRect()
  if (!rect.width || !rect.height) return
  const x = Math.max(-1, Math.min(1, ((pointer.clientX - rect.left) / rect.width - 0.5) * 2))
  const y = Math.max(-1, Math.min(1, ((pointer.clientY - rect.top) / rect.height - 0.5) * 2))
  rootEl.value?.style.setProperty('--look-x', x.toFixed(3))
  rootEl.value?.style.setProperty('--look-y', y.toFixed(3))
}

function poke() {
  if (!props.interactive || !enabled.value) return
  clearTimer()
  clearIdleAction()
  poked.value = true
  bubble.value = pickChibiQuip(resolvedTheme.value)
  triggerPokeAction()
  emit('poke', { theme: resolvedTheme.value, mood: displayMood.value })
  bubbleTimer = setTimeout(() => {
    poked.value = false
    bubble.value = ''
    bubbleTimer = undefined
  }, 1900)
}

watch(
  () => [enabled.value, props.reducedMotion, props.motion, poked.value, displayMood.value] as const,
  () => {
    if (!enabled.value) {
      resetState()
      return
    }
    if (props.reducedMotion || props.motion === 'calm') clearPokeAction()
    if (!canIdle()) {
      clearIdleAction()
      return
    }
    scheduleIdle()
  },
  { immediate: true },
)
watch(() => props.theme, () => { resetState(); scheduleIdle() })
watch(() => props.reducedMotion, (value) => { if (value) resetLook() })
onActivated(scheduleIdle)
onDeactivated(resetState)
onBeforeUnmount(resetState)
</script>

<template>
  <span
    v-if="enabled"
    ref="rootEl"
    class="ql-chibi"
    :class="rootClass"
    :style="themeStyle"
    :data-theme="resolvedTheme"
    :data-mood="displayMood"
    :data-action="activeAction || undefined"
    :aria-hidden="interactive ? undefined : 'true'"
  >
    <component
      :is="interactive ? 'button' : 'span'"
      class="ql-chibi__hit"
      :class="{ 'ql-chibi__hit--static': !interactive }"
      :type="interactive ? 'button' : undefined"
      :aria-label="interactive ? label : undefined"
      @click="poke"
      @pointermove="track"
      @pointerleave="resetLook"
      @blur="resetLook"
    >
      <span class="ql-chibi__art">
        <span class="ql-chibi__breathe">
          <span class="ql-chibi__layer ql-chibi__hair ql-chibi__hair--left" data-layer="hair-left">
            <img :src="layerSrc('hair-left')" alt="" draggable="false" decoding="async" />
          </span>
          <span class="ql-chibi__layer ql-chibi__hair ql-chibi__hair--right" data-layer="hair-right">
            <img :src="layerSrc('hair-right')" alt="" draggable="false" decoding="async" />
          </span>
          <span class="ql-chibi__layer ql-chibi__body" data-layer="body">
            <img :src="layerSrc('body')" alt="" draggable="false" decoding="async" />
          </span>
          <span class="ql-chibi__layer ql-chibi__arm ql-chibi__arm--left" data-layer="arm-left">
            <img :src="layerSrc('arm-left')" alt="" draggable="false" decoding="async" />
          </span>
          <span class="ql-chibi__layer ql-chibi__arm ql-chibi__arm--right" data-layer="arm-right">
            <img :src="layerSrc('arm-right')" alt="" draggable="false" decoding="async" />
          </span>
          <span class="ql-chibi__gaze">
            <span class="ql-chibi__head">
              <span class="ql-chibi__layer ql-chibi__head-base" data-layer="head">
                <img :src="layerSrc('head')" alt="" draggable="false" decoding="async" />
              </span>
              <span class="ql-chibi__layer ql-chibi__eye ql-chibi__eye--left" data-layer="eye-left">
                <img :src="layerSrc('eye-left')" alt="" draggable="false" decoding="async" />
              </span>
              <span class="ql-chibi__layer ql-chibi__eye ql-chibi__eye--right" data-layer="eye-right">
                <img :src="layerSrc('eye-right')" alt="" draggable="false" decoding="async" />
              </span>
              <span class="ql-chibi__layer ql-chibi__mouth" data-layer="mouth">
                <img :src="layerSrc('mouth')" alt="" draggable="false" decoding="async" />
              </span>
              <svg v-if="displayMood === 'sad'" class="ql-chibi__face-fx" viewBox="112 93 390.5 603.5" aria-hidden="true">
                <path class="ql-chibi__tear" d="M349 337C349 337 356 349 356 355C356 360 353 363 349.5 363C346 363 343 360 343 355C343 349 349 337 349 337Z" fill="var(--chibi-accent)" stroke="var(--chibi-deep)" stroke-width="1.1" />
              </svg>
            </span>
          </span>
          <svg v-if="displayMood === 'cheer' || displayMood === 'winner'" class="ql-chibi__sparkles" viewBox="112 93 390.5 603.5" aria-hidden="true">
            <g class="ql-chibi__star ql-chibi__star--1"><path d="M134 120l4 11 11 4-11 4-4 11-4-11-11-4 11-4Z" fill="var(--chibi-accent)" /></g>
            <g class="ql-chibi__star ql-chibi__star--2"><path d="M468 144l3 8 8 3-8 3-3 8-3-8-8-3 8-3Z" fill="var(--chibi-accent)" /></g>
            <g class="ql-chibi__star ql-chibi__star--3"><path d="M455 620l3.5 9 9 3.5-9 3.5-3.5 9-3.5-9-9-3.5 9-3.5Z" fill="var(--chibi-accent)" /></g>
            <g class="ql-chibi__star ql-chibi__star--4"><path d="M118 520l2.8 7 7 2.8-7 2.8-2.8 7-2.8-7-7-2.8 7-2.8Z" fill="var(--chibi-accent)" /></g>
          </svg>
          <svg v-if="activeAction === 'heart'" class="ql-chibi__action-fx" viewBox="112 93 390.5 603.5" aria-hidden="true">
            <path class="ql-chibi__action-heart" d="M438 168C438 150 456 146 466 160C476 146 494 150 494 168C494 188 466 208 466 208C466 208 438 188 438 168Z" fill="#FF8FA3" stroke="var(--chibi-deep)" stroke-width="2" />
            <path class="ql-chibi__action-heart-glint" d="M450 161C454 155 461 155 464 161" fill="none" stroke="#FFF" stroke-width="3" stroke-linecap="round" opacity=".85" />
          </svg>
          <svg v-else-if="activeAction === 'wave'" class="ql-chibi__action-fx" viewBox="112 93 390.5 603.5" aria-hidden="true">
            <g class="ql-chibi__action-wave" fill="none" stroke="var(--chibi-accent)" stroke-width="4" stroke-linecap="round">
              <path d="M402 430C420 420 432 430 436 448" />
              <path d="M414 410C434 402 448 412 452 430" />
              <path d="M426 390C444 384 458 394 462 410" />
            </g>
          </svg>
          <svg v-else-if="activeAction === 'hop'" class="ql-chibi__action-fx" viewBox="112 93 390.5 603.5" aria-hidden="true">
            <g class="ql-chibi__action-dust" fill="var(--chibi-light)">
              <ellipse cx="230" cy="686" rx="18" ry="7" />
              <ellipse cx="360" cy="686" rx="16" ry="6" />
              <ellipse cx="290" cy="698" rx="12" ry="5" />
            </g>
          </svg>
          <svg v-else-if="activeAction === 'spin'" class="ql-chibi__action-fx" viewBox="112 93 390.5 603.5" aria-hidden="true">
            <g class="ql-chibi__action-spin-star" fill="var(--chibi-accent)">
              <path d="M134 216l4 11 11 4-11 4-4 11-4-11-11-4 11-4Z" />
              <path d="M470 300l3 8 8 3-8 3-3 8-3-8-8-3 8-3Z" />
              <path d="M448 620l3.5 9 9 3.5-9 3.5-3.5 9-3.5-9-9-3.5 9-3.5Z" />
            </g>
          </svg>
        </span>
      </span>
    </component>
    <span v-if="thinking && displayMood === 'focus'" class="ql-chibi__thought" aria-hidden="true">
      <i></i><i></i><i></i>
    </span>
    <span v-if="bubble" class="ql-chibi__bubble" role="status">{{ bubble }}</span>
  </span>
</template>
