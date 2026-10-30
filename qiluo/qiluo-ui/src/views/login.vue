<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import type { FormInst, FormRules } from 'naive-ui'

import { useUserStore } from '@/stores/user'
import { useSiteStore } from '@/stores/site'
import BrandHero from '@/components/BrandHero.vue'
import CaptchaPanel from '@/utils/captcha/CaptchaPanel.vue'
import logoUrl from '@/assets/logo.png'
import { LockClosedOutline, LogInOutline, PersonOutline } from '@vicons/ionicons5'

defineOptions({ name: 'Login' })

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const siteStore = useSiteStore()

// 验证码模式开关（默认开启验证码）：
// - 'slider'：弹出验证码面板（类型由后端 sys.account.captchaTypes 决定，可为滑块/旋转/滑动还原/文字点选），
//   通过后以 code(ticket)/uuid 提交 /login
// - 'none'：直接登录不校验验证码（后端 sys.account.captchaEnabled 开关关闭时可用）
const captchaMode = ref<'none' | 'slider'>('slider')
// 验证码弹窗显隐 + 开启中闸门（防按钮 click / 表单 submit / enter 三路径双开）
const showCaptcha = ref(false)
const captchaOpening = ref(false)

const formRef = ref<FormInst | null>(null)
const captchaRef = ref<InstanceType<typeof CaptchaPanel> | null>(null)
const loading = ref(false)
/** 开发模拟身份只在 mock 构建分支提供，生产表单不预填口令。 */
const mockMode = import.meta.env.DEV && import.meta.env.MODE === 'mock'
const model = reactive({
  username: mockMode ? 'mock-player' : '',
  password: mockMode ? 'mock123' : '',
})

const rules: FormRules = {
  username: { required: true, message: '请输入账号', trigger: 'blur' },
  password: { required: true, message: '请输入密码', trigger: 'blur' },
}

// 验证码通过（弹窗内）：直接提交登录——表单已在 handleLogin 中校验通过，不再二次 validate；
// ticket 一次性（2 分钟有效，与后端 CaptchaController 对齐），失败后必须 regenerate 换图重滑，严禁缓存复用
async function onCaptchaSuccess(result: { ticket: string; uuid: string }) {
  loading.value = true
  try {
    await userStore.login({
      username: model.username,
      password: model.password,
      code: result.ticket,
      uuid: result.uuid,
    })
    showCaptcha.value = false
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.replace(redirect)
  } catch {
    // 错误提示已由响应拦截器统一弹出；保持弹窗，ticket 已消耗，换图重滑
    captchaRef.value?.regenerate()
  } finally {
    loading.value = false
  }
}

// 统一登录入口（按钮 click / 表单 submit.prevent / 密码框 enter 三路径归一）：
// captchaOpening/loading 闸门防双开双提交；表单校验通过后：none 模式直接登录，slider 模式弹出验证码弹窗
async function handleLogin() {
  if (captchaOpening.value || loading.value) return
  try {
    await formRef.value?.validate()
  } catch {
    return
  }
  if (captchaMode.value === 'none') {
    loading.value = true
    try {
      // 不传 code/uuid，由后端 captchaEnabled 开关控制是否校验
      await userStore.login({
        username: model.username,
        password: model.password,
      })
      const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
      router.replace(redirect)
    } catch (error) {
      // 错误提示已由响应拦截器统一弹出；
      // 直登被后端拒绝（开关中途开启/开关读取失败，CaptchaExpireException → “验证码已失效”）时
      // 切换滑块模式并直接弹出验证码弹窗，用户完成验证后自动续登
      const msg = error instanceof Error ? error.message : ''
      if (msg.includes('验证码')) {
        captchaMode.value = 'slider'
        captchaOpening.value = true
        try {
          showCaptcha.value = true
        } finally {
          captchaOpening.value = false
        }
        window.$message?.warning('该账号已启用验证码，请完成验证后继续登录')
      }
    } finally {
      loading.value = false
    }
    return
  }
  // slider 模式：开启验证码弹窗（已开启时幂等返回）
  if (showCaptcha.value) return
  captchaOpening.value = true
  try {
    showCaptcha.value = true
  } finally {
    captchaOpening.value = false
  }
}

// 验证码开关消费：/site/config 匿名接口（sys.account.captchaEnabled），无需 token 即可读取；
// 读取失败/非 false 一律回落 'slider'（安全侧默认）；无 token 直登被后端要求验证码时由上方登录失败信号兜底
onMounted(() => {
  void siteStore.load().then(() => {
    captchaMode.value = siteStore.captchaEnabled ? 'slider' : 'none'
  })
})
</script>

<template>
  <div class="login-page">
    <!-- 左栏品牌 hero：共用组件（恒蓝系，≥1024px 显示） -->
    <BrandHero />

    <!-- 右栏：登录表单 -->
    <main class="login-panel">
      <div class="login-card">
        <div class="brand">
          <img class="brand-mark" :src="logoUrl" alt="QiLuo" />
          <div class="brand-text">
            <h1 class="brand-title">{{ siteStore.siteName }}</h1>
            <p class="brand-sub mono">QILUO AI GAMES</p>
          </div>
        </div>

        <n-alert v-if="mockMode" type="info" :show-icon="false" style="margin-bottom: 16px">
          模拟环境 · 不连接真实模型<br />
          体验账号：mock-player / mock-admin，密码：mock123
        </n-alert>
        <n-form
          ref="formRef"
          :model="model"
          :rules="rules"
          :show-label="false"
          size="medium"
          @submit.prevent="handleLogin"
        >
          <n-form-item path="username">
            <n-input v-model:value="model.username" placeholder="账号" :input-props="{ autocomplete: 'username', 'aria-label': '账号' }">
              <template #prefix>
                <n-icon :component="PersonOutline" :size="16" />
              </template>
            </n-input>
          </n-form-item>
          <n-form-item path="password">
            <n-input
              v-model:value="model.password"
              type="password"
              show-password-on="click"
              placeholder="密码"
              :input-props="{ autocomplete: 'current-password', 'aria-label': '密码' }"
              @keydown.enter="handleLogin"
            >
              <template #prefix>
                <n-icon :component="LockClosedOutline" :size="16" />
              </template>
            </n-input>
          </n-form-item>
          <n-button type="primary" block :loading="loading" @click="handleLogin">
            <template #icon>
              <n-icon :component="LogInOutline" :size="16" />
            </template>
            登 录
          </n-button>
        </n-form>

        <p v-if="siteStore.registerEnabled" class="register-entry">
          还没有账号？
          <a class="register-link" @click="router.push('/register')">立即注册</a>
        </p>

        <p class="login-foot mono">© QILUO · 与 AI 棋逢对手</p>
      </div>

      <!-- 验证码弹窗：表单校验通过后弹出；mask-closable=false 防误触；右上关闭=取消本次验证
           （无需 regenerate：v-if 卸载，下次打开重新挂载自动拉新图）；
           n-modal 默认 teleport to body，挂载在 panel 内不影响行为 -->
      <n-modal
        :show="showCaptcha"
        preset="card"
        title="安全验证"
        style="width: 420px"
        :mask-closable="false"
        @update:show="(v) => (showCaptcha = v)"
      >
        <CaptchaPanel v-if="showCaptcha" ref="captchaRef" @success="onCaptchaSuccess" />
      </n-modal>
    </main>
  </div>
</template>

<style lang="scss" scoped>
.login-page {
  display: flex;
  min-height: 100vh;
}

// ===== 右栏：登录表单面 =====
.login-panel {
  flex: 0 0 45%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

.login-card {
  width: 380px;
  max-width: 100%;
  background: var(--ql-bg);
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
  padding: 40px 36px 28px;
}

@media (max-width: 1023.98px) {
  .login-panel {
    flex: 1 1 auto;
    width: 100%;
  }
}

.brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 32px;
}

// 品牌图片标识：白底衬垫（dark 模式同色衬底，与侧边栏 logo 处理思路一致）
.brand-mark {
  width: 44px;
  height: 44px;
  padding: 3px;
  border-radius: 8px;
  object-fit: contain;
  background: #fff;
  flex-shrink: 0;
}

.brand-title {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: var(--ql-text);
  line-height: 1.3;
}

.brand-sub {
  margin: 2px 0 0;
  font-size: 11px;
  letter-spacing: 0.08em;
  color: var(--ql-text-muted);
}

.register-entry {
  margin: 16px 0 0;
  text-align: center;
  font-size: 13px;
  color: var(--ql-text-muted);
}

.register-link {
  color: var(--ql-primary);
  cursor: pointer;

  &:hover {
    text-decoration: underline;
  }
}

.login-foot {
  margin: 24px 0 0;
  text-align: center;
  font-size: 11px;
  color: var(--ql-text-muted);
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
