<script setup lang="ts">
import type { FormInst, FormRules } from 'naive-ui'
import { updateUserProfile } from '@/api/system'
import type { UserInfo } from '@/types/api'
import { useDict } from '@/stores/dict'

defineOptions({ name: 'ProfileUserInfo' })

const props = defineProps<{ user: UserInfo }>()

const emit = defineEmits<{
  success: [data: { nickName: string; email: string; phonenumber: string; sex: string }]
}>()

// 性别字典（sys_user_sex：0 男 / 1 女 / 2 未知，与用户管理页取值一致）
const { sys_user_sex } = useDict('sys_user_sex')

const formRef = ref<FormInst | null>(null)
const form = reactive({
  nickName: '',
  phonenumber: '',
  email: '',
  sex: '0',
})

// 回显当前用户资料（父页面刷新 props 后重置表单）
watch(
  () => props.user,
  (u) => {
    form.nickName = u.nickName ?? ''
    form.phonenumber = u.phonenumber ?? ''
    form.email = u.email ?? ''
    form.sex = u.sex ?? '0'
  },
  { immediate: true, deep: true },
)

// 校验规则与用户管理页对齐：昵称必填、手机号正则、邮箱格式（非必填项空值跳过）
const rules: FormRules = {
  nickName: [{ required: true, message: '请输入用户昵称', trigger: 'blur' }],
  phonenumber: [{ pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号码', trigger: 'blur' }],
  email: [{ type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' }],
}

function submit() {
  formRef.value?.validate(async (errors) => {
    if (errors) return
    // PUT /system/user/profile：后端仅消费 nickName/email/phonenumber/sex
    await updateUserProfile({
      nickName: form.nickName,
      email: form.email,
      phonenumber: form.phonenumber,
      sex: form.sex,
    })
    window.$message?.success('资料修改成功')
    emit('success', { nickName: form.nickName, email: form.email, phonenumber: form.phonenumber, sex: form.sex })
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
    style="max-width: 560px"
  >
    <n-form-item label="用户昵称" path="nickName">
      <n-input v-model:value="form.nickName" maxlength="30" placeholder="请输入用户昵称" />
    </n-form-item>
    <n-form-item label="手机号码" path="phonenumber">
      <n-input v-model:value="form.phonenumber" maxlength="11" placeholder="请输入手机号码" />
    </n-form-item>
    <n-form-item label="邮箱" path="email">
      <n-input v-model:value="form.email" maxlength="50" placeholder="请输入邮箱" />
    </n-form-item>
    <n-form-item label="性别" path="sex">
      <n-radio-group v-model:value="form.sex">
        <n-radio v-for="d in sys_user_sex" :key="d.dictValue" :value="d.dictValue ?? ''">
          {{ d.dictLabel }}
        </n-radio>
      </n-radio-group>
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
