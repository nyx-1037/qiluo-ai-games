<script setup lang="ts">
import { useRouter } from 'vue-router'
import type { FormInst, FormItemRule, FormRules } from 'naive-ui'

import { register } from '@/api/login'
import { useSiteStore } from '@/stores/site'
import BrandHero from '@/components/BrandHero.vue'
import CaptchaPanel from '@/utils/captcha/CaptchaPanel.vue'
import logoUrl from '@/assets/logo.png'
import { LockClosedOutline, PersonOutline, ReaderOutline } from '@vicons/ionicons5'

defineOptions({ name: 'Register' })

const router = useRouter()
const siteStore = useSiteStore()

const formRef = ref<FormInst | null>(null)
const captchaRef = ref<InstanceType<typeof CaptchaPanel> | null>(null)
const loading = ref(false)
const showCaptcha = ref(false)
const captchaOpening = ref(false)
const model = reactive({
  username: '',
  password: '',
  confirmPassword: '',
})

const rules: FormRules = {
  username: [
    { required: true, message: '请输入账号', trigger: 'blur' },
    { min: 2, max: 20, message: '账号长度 2 到 20 个字符', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 5, max: 20, message: '密码长度 5 到 20 个字符', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (_rule: FormItemRule, value: string) => value === model.password,
      message: '两次输入的密码不一致',
      trigger: 'blur',
    },
  ],
}

// 验证码通过（弹窗内）：携带 ticket 提交注册——表单已在 handleRegister 中校验通过；
// ticket 一次性（2 分钟有效），失败后 regenerate 换图重滑
async function onCaptchaSuccess(result: { ticket: string; uuid: string }) {
  await submitRegister(result.ticket, result.uuid)
}

// 表单校验通过后的统一提交入口：
// - captchaEnabled=false（后端 sys.account.captchaEnabled 关闭）→ 直接提交，不传 code/uuid
// - captchaEnabled=true → 弹验证码弹窗（类型由后端配置决定），ticket 通过后提交
// 是否开放注册由后端 /register 校验 sys.account.registerEnabled，前端不做开关缓存
async function submitRegister(code?: string, uuid?: string) {
  loading.value = true
  try {
    await register({
      username: model.username,
      password: model.password,
      ...(code ? { code, uuid } : {}),
    })
    showCaptcha.value = false
    window.$message?.success('注册成功，请使用新账号登录')
    router.push('/login')
  } catch (error) {
    // 错误提示已由响应拦截器统一弹出；ticket 已消耗，换图重滑；
    // 直提被后端要求验证码（开关中途开启）时切入验证码流程
    const msg = error instanceof Error ? error.message : ''
    if (msg.includes('验证码') && !code) {
      showCaptcha.value = true
      window.$message?.warning('该操作已启用验证码，请完成验证后继续')
      return
    }
    if (showCaptcha.value) captchaRef.value?.regenerate()
  } finally {
    loading.value = false
  }
}

async function handleRegister() {
  if (captchaOpening.value || loading.value) return
  try {
    await formRef.value?.validate()
  } catch {
    return
  }
  if (!siteStore.captchaEnabled) {
    await submitRegister()
    return
  }
  if (showCaptcha.value) return
  captchaOpening.value = true
  try {
    showCaptcha.value = true
  } finally {
    captchaOpening.value = false
  }
}
</script>

<template>
  <div class="register-page">
    <!-- 左栏品牌 hero：与登录页共用组件 -->
    <BrandHero />
    <main class="register-panel">
      <div class="register-card">
        <div class="brand">
          <img class="brand-mark" :src="logoUrl" alt="QiLuo" />
          <div class="brand-text">
            <h1 class="brand-title">注册账号</h1>
            <p class="brand-sub mono">{{ siteStore.siteName }}</p>
          </div>
        </div>

        <n-form
          ref="formRef"
          :model="model"
          :rules="rules"
          :show-label="false"
          size="medium"
          @submit.prevent="handleRegister"
        >
          <n-form-item path="username">
            <n-input v-model:value="model.username" placeholder="账号（2-20 个字符）" :input-props="{ autocomplete: 'username' }">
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
              placeholder="密码（5-20 个字符）"
              :input-props="{ autocomplete: 'new-password' }"
            >
              <template #prefix>
                <n-icon :component="LockClosedOutline" :size="16" />
              </template>
            </n-input>
          </n-form-item>
          <n-form-item path="confirmPassword">
            <n-input
              v-model:value="model.confirmPassword"
              type="password"
              show-password-on="click"
              placeholder="确认密码"
              :input-props="{ autocomplete: 'new-password' }"
              @keydown.enter="handleRegister"
            >
              <template #prefix>
                <n-icon :component="LockClosedOutline" :size="16" />
              </template>
            </n-input>
          </n-form-item>
          <n-button type="primary" block :loading="loading" @click="handleRegister">
            <template #icon>
              <n-icon :component="ReaderOutline" :size="16" />
            </template>
            注 册
          </n-button>
        </n-form>

        <p class="register-foot">
          已有账号？
          <a class="login-link" @click="router.push('/login')">返回登录</a>
        </p>
      </div>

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
.register-page {
  display: flex;
  min-height: 100vh;
}

// 右栏：注册表单面（与登录页同款分栏比例与响应式断点）
.register-panel {
  flex: 0 0 45%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

@media (max-width: 1023.98px) {
  .register-panel {
    flex: 1 1 auto;
    width: 100%;
  }
}

.register-card {
  width: 380px;
  max-width: 100%;
  background: var(--ql-bg);
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
  padding: 40px 36px 28px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 32px;
}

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

.register-foot {
  margin: 20px 0 0;
  text-align: center;
  font-size: 13px;
  color: var(--ql-text-muted);
}

.login-link {
  color: var(--ql-primary);
  cursor: pointer;

  &:hover {
    text-decoration: underline;
  }
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
