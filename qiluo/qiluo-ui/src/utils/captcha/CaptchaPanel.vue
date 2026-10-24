<script setup lang="ts">
// 多形态验证码面板（自绘，tianai-captcha 1.5.2 契约，官方 web SDK 曾全渠道不可达故维持自绘方案）
// 类型由后端 sys_config 的 sys.account.captchaTypes 决定（单值固定 / 逗号分隔随机混用），
// generate 响应的 captcha.type 分发渲染：
// - SLIDER 拼图 / ROTATE 旋转 / CONCAT 滑动还原 → DragCaptchaBody（拖拽轨迹）
// - WORD_IMAGE_CLICK 文字点选 → WordClickCaptchaBody（点击坐标序列）
// 契约（对 CaptchaController.java + 1.5.2 jar 反编译逐一核对）：
// - GET  /captcha/generate → { captcha: ImageCaptchaVO, secretKey }（secretKey 平铺顶层）
// - POST /captcha/check { secretKey, pointJSON } → { ticket, uuid }
//   pointJSON 为 ImageCaptchaTrack JSON，拖拽类按 (末点.x-首点.x)/bgImageWidth 百分比比对
//   （±2%，CONCAT ±5%），点选类按 trackList 中 type=click 的点按序比对 x/y 百分比
import { captchaCheck, captchaGenerate } from '@/api/login'
import { CODE } from '@/constants/common'
import type { CaptchaType, ImageCaptchaVO } from '@/types/api'
import DragCaptchaBody from './DragCaptchaBody.vue'
import WordClickCaptchaBody from './WordClickCaptchaBody.vue'

const emit = defineEmits<{
  success: [result: { ticket: string; uuid: string }]
  refresh: []
}>()

const captchaVO = ref<ImageCaptchaVO | null>(null)
const secretKey = ref('')
const generating = ref(false)
const checking = ref(false)
// idle=待交互 success=通过 fail=失败（自动刷新重试）
const state = ref<'idle' | 'success' | 'fail'>('idle')
const stateText = ref('')

let refreshTimer = 0

// 当前验证码类型（响应缺 type 时回落滑块，向后兼容）
const captchaType = computed<CaptchaType>(() => captchaVO.value?.type ?? 'SLIDER')
const isClick = computed(() => captchaType.value === 'WORD_IMAGE_CLICK')

// 底部状态行默认文案（无失败/成功提示时展示）
const footDefault = computed(() => {
  switch (captchaType.value) {
    case 'ROTATE':
      return '拖动滑块旋转图案复位'
    case 'CONCAT':
      return '拖动滑块还原图片'
    case 'WORD_IMAGE_CLICK':
      return '按提示顺序点击图中文字'
    default:
      return '拖动滑块完成拼图验证'
  }
})

// ---- 生成 / 刷新 ----
async function regenerate() {
  if (generating.value) return
  generating.value = true
  state.value = 'idle'
  stateText.value = ''
  try {
    const res = await captchaGenerate()
    // 业务失败兜底：后端可能返回 HTTP 200 + {code:500, msg:...}（如运行中进程缺该接口时
    // DispatcherServlet 落入静态资源兜底），显式校验业务码，失败体绝不进入成功路径、
    // msg 原文不渲染到 DOM，仅显示既有占位
    if (res.code === CODE.SUCCESS && res.captcha?.backgroundImage && res.secretKey) {
      captchaVO.value = res.captcha
      secretKey.value = res.secretKey
      emit('refresh')
    } else {
      captchaVO.value = null
      stateText.value = '验证码加载失败，点击刷新重试'
    }
  } catch {
    captchaVO.value = null
    stateText.value = '验证码加载失败，点击刷新重试'
  } finally {
    generating.value = false
  }
}

// ---- 校验提交（body 按类型组装 pointJSON 后回调）----
async function submit(pointJSON: string) {
  if (!captchaVO.value || !secretKey.value || checking.value) return
  checking.value = true
  try {
    const res = await captchaCheck({ secretKey: secretKey.value, pointJSON })
    // 业务码校验与 generate 一致：HTTP 200 + {code:500, msg:...} 失败体不渲染 msg 原文，
    // 仅走 fail → 600ms 自动刷新（错误弹窗由拦截器统一处理，行为不变）
    if (res.code === CODE.SUCCESS && res.ticket && res.uuid) {
      state.value = 'success'
      stateText.value = '验证通过'
      emit('success', { ticket: res.ticket, uuid: res.uuid })
    } else {
      fail('验证失败，请重试')
    }
  } catch {
    // 错误提示已由响应拦截器统一弹出
    fail('验证失败，请重试')
  } finally {
    checking.value = false
  }
}

// 本地预检失败（如拖拽过快）：不发请求直接走失败路径
function localFail(text: string) {
  fail(text)
}

function fail(text: string) {
  state.value = 'fail'
  stateText.value = text
  // 失败重试：短暂展示提示后自动刷新（body 监听 state/vo 复位交互态）
  window.clearTimeout(refreshTimer)
  refreshTimer = window.setTimeout(() => void regenerate(), 600)
}

// 供父组件重置（如登录失败后重新验证）
defineExpose({ regenerate })

onMounted(() => void regenerate())

onUnmounted(() => {
  window.clearTimeout(refreshTimer)
})
</script>

<template>
  <div class="captcha-panel">
    <DragCaptchaBody
      v-if="captchaVO?.backgroundImage && !isClick"
      :vo="captchaVO"
      :type="captchaType"
      :state="state"
      :checking="checking"
      :generating="generating"
      @submit="submit"
      @local-fail="localFail"
    />
    <WordClickCaptchaBody
      v-else-if="captchaVO?.backgroundImage && isClick"
      :vo="captchaVO"
      :state="state"
      :checking="checking"
      :generating="generating"
      @submit="submit"
    />
    <button v-else type="button" class="captcha-loading mono" :disabled="generating" @click="regenerate">
      {{ generating ? '生成中…' : '加载失败，点击重试' }}
    </button>

    <!-- 状态行 + 刷新 -->
    <div class="captcha-foot">
      <span class="foot-state" :class="state">{{ stateText || footDefault }}</span>
      <button type="button" class="refresh-btn mono" :disabled="generating" title="刷新验证码" @click="regenerate">
        ↻
      </button>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.captcha-panel {
  width: 100%;
  user-select: none;
}

.captcha-loading {
  width: 100%;
  height: 120px;
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
  background: var(--ql-accent);
  color: var(--ql-text-muted);
  font-size: 12px;
  cursor: pointer;
}

// ---- 底部状态行 ----
.captcha-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 6px;
  min-height: 22px;
}

.foot-state {
  font-size: 12px;
  color: var(--ql-text-muted);

  &.success {
    color: var(--ql-success, #34a853);
  }

  &.fail {
    color: var(--ql-danger, #ea4335);
  }
}

.refresh-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  font-size: 14px;
  color: var(--ql-text-muted);
  cursor: pointer;
  border: 1px solid var(--ql-border);
  border-radius: 6px;
  background: transparent;

  &:hover:not(:disabled) {
    color: var(--ql-primary, #4285f4);
    border-color: var(--ql-primary, #4285f4);
  }

  &:disabled {
    opacity: 0.5;
    cursor: default;
  }
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
