<script setup lang="ts">
// Q 版头像：纯展示组件，只按 variant 取主题并绘制 SVG，不访问接口、不持有对局状态。
import { computed } from 'vue'
import { chibiThemeStyle, isChibiMood, resolveChibiTheme, type ChibiMood } from './chibiThemes'
import './ChibiAvatar.scss'

const props = withDefaults(defineProps<{
  variant: string
  size?: number
  mood?: ChibiMood
  reducedMotion?: boolean
}>(), { size: 48, mood: 'idle', reducedMotion: false })

const theme = computed(() => resolveChibiTheme(props.variant))
const mood = computed<ChibiMood>(() => (isChibiMood(props.mood) ? props.mood : 'idle'))
const animated = computed(() => !props.reducedMotion)
const rootClass = computed(() => [
  `ql-chibi--${theme.value.variant}`,
  `ql-chibi--${mood.value}`,
  { 'is-animated': animated.value, 'is-reduced': !animated.value },
])
const rootStyle = computed(() => chibiThemeStyle(theme.value))

const HAIR_PATHS = {
  bob: 'M16.6 31C16.6 21.5 23 15.5 32 15.5C41 15.5 47.4 21.5 47.4 31C45 25.5 39 22.5 32 22.5C25 22.5 19 25.5 16.6 31Z',
  tuft: 'M16.6 31C16.4 23 20.5 17.5 27 15.8L29 9.5L32.5 15L36 8.8L38.5 15.6C44 17.6 47.6 23.4 47.4 31C45 25.5 39 22.5 32 22.5C25 22.5 19 25.5 16.6 31Z',
  long: 'M16.6 31C16.6 21.5 23 15.5 32 15.5C41 15.5 47.4 21.5 47.4 31C45 25.5 39 22.5 32 22.5C25 22.5 19 25.5 16.6 31Z',
} as const
const LOCK_PATHS = [
  'M16.6 30C15.2 36 16 42 19.5 46.5C20.4 41 20.6 36 21.6 31.5Z',
  'M47.4 30C48.8 36 48 42 44.5 46.5C43.6 41 43.4 36 42.4 31.5Z',
] as const

const hairPath = computed(() => HAIR_PATHS[theme.value.shape.hair])
const headTransform = computed(() => `rotate(${theme.value.shape.headTilt} 32 46)`)
const eyeShift = computed(() => (mood.value === 'think' ? 'translate(1.4 -1.6)' : undefined))
const mouthPath = computed(() => {
  if (mood.value === 'think') return 'M29 38.4H35'
  if (mood.value === 'win') return 'M27.6 36.6Q32 43.2 36.4 36.6Z'
  if (mood.value === 'lose') return 'M28.6 39.6Q32 36.6 35.4 39.6'
  return `M28.6 37.6Q32 ${(37.6 + 2.8 * theme.value.shape.smile).toFixed(2)} 35.4 37.6`
})
</script>

<template>
  <svg
    class="ql-chibi"
    :class="rootClass"
    :style="rootStyle"
    :width="size"
    :height="size"
    viewBox="0 0 64 64"
    fill="none"
    focusable="false"
    aria-hidden="true"
    :data-variant="theme.variant"
    :data-mood="mood"
  >
    <rect class="ql-chibi__card" x="1" y="1" width="62" height="62" rx="12" />
    <g :class="{ 'ql-chibi__breathe': animated }">
      <path class="ql-chibi__body" d="M13.5 63C13.5 51.5 21 45.5 32 45.5C43 45.5 50.5 51.5 50.5 63Z" />
      <path class="ql-chibi__collar" d="M25.5 47.4C28 50.6 36 50.6 38.5 47.4L36.2 52.6H27.8Z" />
      <g :transform="headTransform">
        <g :class="{ 'ql-chibi__sway': animated }">
          <circle class="ql-chibi__face" cx="32" cy="31" r="15" />
          <template v-if="theme.shape.hair === 'long'">
            <path v-for="lock in LOCK_PATHS" :key="lock" class="ql-chibi__lock" :d="lock" />
          </template>
          <path class="ql-chibi__hair" :d="hairPath" />
          <ellipse class="ql-chibi__shine" cx="27" cy="18.8" rx="3.4" ry="1.1" />
          <g :class="{ 'ql-chibi__blink': animated }">
            <template v-if="mood === 'win'">
              <path class="ql-chibi__eye-line" d="M23 33Q25.6 29 28.2 33" />
              <path class="ql-chibi__eye-line" d="M35.8 33Q38.4 29 41 33" />
            </template>
            <template v-else-if="mood === 'lose'">
              <path class="ql-chibi__eye-line" d="M22.8 30.6L28.2 32.8" />
              <path class="ql-chibi__eye-line" d="M41.2 30.6L35.8 32.8" />
            </template>
            <g v-else :transform="eyeShift">
              <template v-if="theme.shape.eye === 'spark'">
                <path class="ql-chibi__eye-line" d="M23 29.5L27 32.5L23 35.5" />
                <path class="ql-chibi__eye-line" d="M41 29.5L37 32.5L41 35.5" />
              </template>
              <template v-else-if="theme.shape.eye === 'calm'">
                <ellipse class="ql-chibi__eye" cx="25.6" cy="32.8" rx="2.2" ry="1.7" />
                <ellipse class="ql-chibi__eye" cx="38.4" cy="32.8" rx="2.2" ry="1.7" />
                <path class="ql-chibi__eye-line" d="M23.2 30.6H28" />
                <path class="ql-chibi__eye-line" d="M36 30.6H40.8" />
              </template>
              <template v-else>
                <ellipse class="ql-chibi__eye" cx="25.6" cy="32" rx="2.2" ry="3" />
                <ellipse class="ql-chibi__eye" cx="38.4" cy="32" rx="2.2" ry="3" />
              </template>
            </g>
          </g>
          <ellipse class="ql-chibi__cheek" cx="21.6" cy="36.6" rx="2.6" ry="1.6" />
          <ellipse class="ql-chibi__cheek" cx="42.4" cy="36.6" rx="2.6" ry="1.6" />
          <path class="ql-chibi__mouth" :class="{ 'ql-chibi__mouth--open': mood === 'win' }" :d="mouthPath" />
          <g v-if="theme.shape.crest === 'antenna'">
            <path class="ql-chibi__crest-line" d="M32 15.4V9.8" />
            <circle class="ql-chibi__crest-dot" cx="32" cy="7.6" r="2.2" />
          </g>
          <path v-else-if="theme.shape.crest === 'bolt'" class="ql-chibi__crest" d="M34.6 4.4L27.6 11.6H31.4L29.6 17.2L37 9.6H32.8Z" />
          <ellipse v-else class="ql-chibi__crest-line" cx="32" cy="10.4" rx="8.6" ry="2.6" />
        </g>
      </g>
    </g>
    <g v-if="mood === 'win'" :class="{ 'ql-chibi__twinkle': animated }">
      <path class="ql-chibi__star" d="M10 8l1.6 4.4 4.4 1.6-4.4 1.6L10 20l-1.6-4.4L4 14l4.4-1.6Z" />
      <path class="ql-chibi__star" d="M54 12.5l1.3 3.6 3.6 1.3-3.6 1.3-1.3 3.6-1.3-3.6-3.6-1.3 3.6-1.3Z" />
      <path class="ql-chibi__star" d="M52 45l1.2 3.2 3.2 1.2-3.2 1.2-1.2 3.2-1.2-3.2-3.2-1.2 3.2-1.2Z" />
    </g>
    <g v-else-if="mood === 'think'" :class="{ 'ql-chibi__think': animated }">
      <circle class="ql-chibi__dot" cx="47" cy="17" r="1.6" />
      <circle class="ql-chibi__dot" cx="51.6" cy="12.6" r="2.2" />
      <circle class="ql-chibi__dot" cx="57" cy="7.6" r="2.8" />
    </g>
    <path
      v-else-if="mood === 'lose'"
      class="ql-chibi__tear-drop"
      :class="{ 'ql-chibi__tear': animated }"
      d="M41.2 35.4C41.2 35.4 43.4 38.2 43.4 39.8C43.4 41.2 42.4 42.2 41.2 42.2C40 42.2 39 41.2 39 39.8C39 38.2 41.2 35.4 41.2 35.4Z"
    />
  </svg>
</template>
