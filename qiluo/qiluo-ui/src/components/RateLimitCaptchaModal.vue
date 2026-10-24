<script setup lang="ts">
// 全局限流验证码弹窗：后端返回 429（达到验证线）时由 rateLimitGuard 控制弹出，
// 挂载于 App.vue provider 内常驻；验证码契约与登录页一致（多形态，tianai-captcha 1.5.2）
import CaptchaPanel from '@/utils/captcha/CaptchaPanel.vue'
import { rateLimitState, onRateLimitCaptchaSuccess, cancelRateLimitCaptcha } from '@/utils/rateLimitGuard'

const captchaRef = ref<InstanceType<typeof CaptchaPanel> | null>(null)

// ticket 一次性（2 分钟），失败后必须 regenerate 换图重滑
async function onSuccess(result: { ticket: string; uuid: string }) {
  const ok = await onRateLimitCaptchaSuccess(result)
  if (!ok) {
    captchaRef.value?.regenerate()
  }
}

// 右上关闭 = 取消本次验证：排队请求全部拒绝；v-if 卸载滑块，下次打开自动拉新图
function onUpdateShow(v: boolean) {
  if (!v) {
    cancelRateLimitCaptcha()
  }
}
</script>

<template>
  <n-modal
    :show="rateLimitState.visible"
    preset="card"
    title="访问验证"
    style="width: 420px"
    :mask-closable="false"
    @update:show="onUpdateShow"
  >
    <p class="rate-limit-tip">当前访问频率较高，请完成验证后继续操作</p>
    <CaptchaPanel v-if="rateLimitState.visible" ref="captchaRef" @success="onSuccess" />
  </n-modal>
</template>

<style lang="scss" scoped>
.rate-limit-tip {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--ql-text-muted, #999);
}
</style>
