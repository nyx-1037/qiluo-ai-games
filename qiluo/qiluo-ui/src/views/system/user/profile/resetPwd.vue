<script setup lang="ts">
import type { FormInst, FormItemRule, FormRules } from 'naive-ui'
import { updateUserPwd } from '@/api/system'

defineOptions({ name: 'ProfileResetPwd' })

const formRef = ref<FormInst | null>(null)
const form = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
})

// 两次输入一致性校验
function validateConfirm(_rule: FormItemRule, value: string) {
  if (value !== form.newPassword) {
    return new Error('两次输入的密码不一致')
  }
  return true
}

// 长度规则与用户管理页重置密码一致（5-20）；新密码 ≠ 旧密码前置校验，
// 旧密码错误 / 新旧相同由后端兜底，失败经 request 拦截器弹出后端 msg
const rules: FormRules = {
  oldPassword: [{ required: true, message: '请输入旧密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 5, max: 20, message: '长度 5 到 20 个字符', trigger: 'blur' },
    {
      validator: (_rule: FormItemRule, value: string) =>
        value && value === form.oldPassword ? new Error('新密码不能与旧密码相同') : true,
      trigger: 'blur',
    },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    { validator: validateConfirm, trigger: 'blur' },
  ],
}

function submit() {
  formRef.value?.validate(async (errors) => {
    if (errors) return
    // PUT /system/user/profile/updatePwd：JSON body { oldPassword, newPassword }（绝不能走 query）
    await updateUserPwd({ oldPassword: form.oldPassword, newPassword: form.newPassword })
    // 本工程 token 仍在有效期内，不强退；提示下次登录使用新密码
    window.$message?.success('密码修改成功，下次登录请使用新密码')
    form.oldPassword = ''
    form.newPassword = ''
    form.confirmPassword = ''
  })
}
</script>

<template>
  <n-form
    ref="formRef"
    :model="form"
    :rules="rules"
    label-placement="left"
    :label-width="90"
    style="max-width: 460px"
  >
    <n-form-item label="旧密码" path="oldPassword">
      <n-input
        v-model:value="form.oldPassword"
        type="password"
        show-password-on="click"
        placeholder="请输入旧密码"
      />
    </n-form-item>
    <n-form-item label="新密码" path="newPassword">
      <n-input
        v-model:value="form.newPassword"
        type="password"
        show-password-on="click"
        placeholder="请输入新密码"
      />
    </n-form-item>
    <n-form-item label="确认密码" path="confirmPassword">
      <n-input
        v-model:value="form.confirmPassword"
        type="password"
        show-password-on="click"
        placeholder="请再次输入新密码"
      />
    </n-form-item>
    <div class="form-actions">
      <n-button type="primary" @click="submit">保存修改</n-button>
    </div>
  </n-form>
</template>

<style lang="scss" scoped>
// 对齐 label-width 90，与表单项左缩进一致
.form-actions {
  padding-left: 90px;
}
</style>
