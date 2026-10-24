<script setup lang="ts">
import type { VNode } from 'vue'
import { SearchOutline, AddOutline, TrashOutline } from '@vicons/ionicons5'
import { NSpace, NSwitch } from 'naive-ui'
import type { DataTableColumns, DataTableRowKey, FormInst, FormRules } from 'naive-ui'
import {
  listUser,
  getUser,
  addUser,
  updateUser,
  delUser,
  resetUserPwd,
  changeUserStatus,
  authRole,
  roleOptionselect,
} from '@/api/system'
import type { SysRole, SysUser } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDict } from '@/stores/dict'
import { formatTime } from '@/utils/format'
import { STATUS } from '@/constants/common'

defineOptions({ name: 'User' })

const userStore = useUserStore()
const { sys_normal_disable, sys_user_sex } = useDict('sys_normal_disable', 'sys_user_sex')

// 渲染函数内权限判断（v-hasPermi 指令仅可用于模板）
function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysUser[]>([])
const checkedRowKeys = ref<DataTableRowKey[]>([])
const pagination = reactive({
  page: 1,
  pageSize: 10,
  showSizePicker: true,
  pageSizes: [10, 20, 50],
  itemCount: 0,
  prefix: (info: { itemCount: number | undefined }) => `共 ${info.itemCount ?? 0} 条`,
  onChange: (page: number) => {
    pagination.page = page
    getList()
  },
  onUpdatePageSize: (size: number) => {
    pagination.pageSize = size
    pagination.page = 1
    getList()
  },
})
const queryParams = reactive({ userName: '', phonenumber: '', status: null as string | null })

async function getList() {
  loading.value = true
  try {
    const res = await listUser({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      userName: queryParams.userName || undefined,
      phonenumber: queryParams.phonenumber || undefined,
      status: queryParams.status ?? undefined,
    })
    data.value = res.rows ?? []
    pagination.itemCount = res.total ?? 0
    checkedRowKeys.value = []
  } finally {
    loading.value = false
  }
}

function handleReset() {
  queryParams.userName = ''
  queryParams.phonenumber = ''
  queryParams.status = null
  pagination.page = 1
  getList()
}

// 角色下拉（新增/编辑表单多选用）
const roleOptions = ref<SysRole[]>([])
async function loadRoleOptions() {
  const res = await roleOptionselect()
  roleOptions.value = res.data ?? []
}
const roleNameMap = computed(() => {
  const map = new Map<number, string>()
  for (const r of roleOptions.value) {
    if (r.roleId !== undefined) map.set(r.roleId, r.roleName ?? String(r.roleId))
  }
  return map
})

const columns = computed<DataTableColumns<SysUser>>(() => [
  { type: 'selection' },
  { title: '编号', key: 'userId', width: 70 },
  { title: '用户名称', key: 'userName', width: 120 },
  { title: '昵称', key: 'nickName', width: 120 },
  { title: '手机号码', key: 'phonenumber', width: 130 },
  {
    title: '角色',
    key: 'roleIds',
    minWidth: 140,
    render(row) {
      const ids = row.roleIds ?? []
      if (!ids.length) return '-'
      return ids.map((id) => roleNameMap.value.get(id) ?? id).join('、')
    },
  },
  {
    title: '状态',
    key: 'status',
    width: 80,
    render(row) {
      return h(NSwitch, {
        value: row.status === STATUS.NORMAL,
        size: 'small',
        disabled: !hasPerm('system:user:edit'),
        'onUpdate:value': (val: boolean) => handleStatusChange(row, val),
      })
    },
  },
  {
    title: '创建时间',
    key: 'createTime',
    width: 170,
    render: (row) => formatTime(row.createTime),
  },
  {
    title: '操作',
    key: 'action',
    width: 250,
    render(row) {
      const btns: VNode[] = []
      if (hasPerm('system:user:edit')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openForm(row) },
            { default: () => '编辑' },
          ),
        )
      }
      if (hasPerm('system:user:resetPwd')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openResetPwd(row) },
            { default: () => '重置密码' },
          ),
        )
      }
      if (hasPerm('system:user:edit')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openAuthRole(row) },
            { default: () => '分配角色' },
          ),
        )
      }
      if (hasPerm('system:user:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete([row.userId!]) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

async function handleStatusChange(row: SysUser, val: boolean) {
  const status = val ? STATUS.NORMAL : STATUS.DISABLE
  try {
    await changeUserStatus(row.userId!, status)
    row.status = status
    window.$message?.success('状态修改成功')
  } catch {
    getList()
  }
}

function handleDelete(ids: Array<number | string>) {
  const tip = ids.length > 1 ? `是否删除选中的 ${ids.length} 个用户？` : '是否删除该用户？'
  window.$dialog?.warning({
    title: '删除确认',
    content: tip,
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delUser(ids)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

// ============ 新增 / 编辑弹窗 ============
const showForm = ref(false)
const isEdit = ref(false)
const formRef = ref<FormInst | null>(null)
const form = reactive<SysUser>({
  userId: undefined,
  userName: '',
  nickName: '',
  password: '',
  phonenumber: '',
  email: '',
  sex: '0',
  status: STATUS.NORMAL,
  remark: '',
  roleIds: [],
})
const formRules = computed<FormRules>(() => {
  const rules: FormRules = {
    userName: [
      { required: true, message: '请输入用户名称', trigger: 'blur' },
      { min: 2, max: 30, message: '长度 2 到 30 个字符', trigger: 'blur' },
    ],
    nickName: { required: true, message: '请输入昵称', trigger: 'blur' },
    email: { type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' },
    phonenumber: { pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号码', trigger: 'blur' },
  }
  // 仅新增时校验密码
  if (!isEdit.value) {
    rules.password = [
      { required: true, message: '请输入密码', trigger: 'blur' },
      { min: 5, max: 20, message: '长度 5 到 20 个字符', trigger: 'blur' },
    ]
  }
  return rules
})

function openForm(row?: SysUser) {
  isEdit.value = !!row
  Object.assign(form, {
    userId: undefined,
    userName: '',
    nickName: '',
    password: '',
    phonenumber: '',
    email: '',
    sex: '0',
    status: STATUS.NORMAL,
    remark: '',
    roleIds: [],
  })
  showForm.value = true
  if (row?.userId) {
    // 编辑：详情接口 data=用户、roleIds 平铺顶层
    getUser(row.userId).then((res) => {
      Object.assign(form, res.data ?? {})
      form.roleIds = (res.roleIds as number[] | undefined) ?? []
      form.password = ''
    })
  }
}

function submitForm() {
  formRef.value?.validate(async (errors) => {
    if (errors) return
    if (isEdit.value) {
      await updateUser(form)
      window.$message?.success('修改成功')
    } else {
      await addUser(form)
      window.$message?.success('新增成功')
    }
    showForm.value = false
    getList()
  })
}

// ============ 重置密码弹窗 ============
const showResetPwd = ref(false)
const resetFormRef = ref<FormInst | null>(null)
const resetModel = reactive({ userId: 0, userName: '', password: '' })
const resetRules: FormRules = {
  password: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 5, max: 20, message: '长度 5 到 20 个字符', trigger: 'blur' },
  ],
}

function openResetPwd(row: SysUser) {
  resetModel.userId = row.userId!
  resetModel.userName = row.userName ?? ''
  resetModel.password = ''
  showResetPwd.value = true
}

function submitResetPwd() {
  resetFormRef.value?.validate(async (errors) => {
    if (errors) return
    await resetUserPwd(resetModel.userId, resetModel.password)
    window.$message?.success('密码重置成功')
    showResetPwd.value = false
  })
}

// ============ 分配角色弹窗 ============
const showAuthRole = ref(false)
const authModel = reactive({ userId: 0, userName: '', nickName: '' })
const authRoleIds = ref<number[]>([])

function openAuthRole(row: SysUser) {
  authModel.userId = row.userId!
  authModel.userName = row.userName ?? ''
  authModel.nickName = row.nickName ?? ''
  authRoleIds.value = []
  getUser(row.userId!).then((res) => {
    authRoleIds.value = (res.roleIds as number[] | undefined) ?? []
    showAuthRole.value = true
  })
}

async function submitAuthRole() {
  await authRole(authModel.userId, authRoleIds.value)
  window.$message?.success('分配角色成功')
  showAuthRole.value = false
  getList()
}

onMounted(() => {
  getList()
  loadRoleOptions()
})
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="用户名称">
          <n-input
            v-model:value="queryParams.userName"
            placeholder="请输入用户名称"
            clearable
            @keyup.enter="getList"
          />
        </n-form-item>
        <n-form-item label="手机号码">
          <n-input
            v-model:value="queryParams.phonenumber"
            placeholder="请输入手机号码"
            clearable
            @keyup.enter="getList"
          />
        </n-form-item>
        <n-form-item label="状态">
          <n-select
            v-model:value="queryParams.status"
            :options="sys_normal_disable"
            placeholder="状态"
            clearable
            style="width: 140px"
            label-field="dictLabel"
            value-field="dictValue"
          />
        </n-form-item>
        <n-form-item>
          <n-space>
            <n-button type="primary" @click="getList">
              <template #icon><n-icon :component="SearchOutline" :size="16" /></template>
              搜索
            </n-button>
            <n-button @click="handleReset">重置</n-button>
          </n-space>
        </n-form-item>
      </n-form>

      <n-space class="toolbar">
        <n-button v-hasPermi="['system:user:add']" type="primary" @click="openForm()">
          <template #icon><n-icon :component="AddOutline" :size="16" /></template>
          新增
        </n-button>
        <n-button
          v-hasPermi="['system:user:remove']"
          type="error"
          ghost
          :disabled="!checkedRowKeys.length"
          @click="handleDelete(checkedRowKeys as number[])"
        >
          <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
          批量删除
        </n-button>
      </n-space>

      <n-data-table
        v-model:checked-row-keys="checkedRowKeys"
        remote
        :columns="columns"
        :data="data"
        :loading="loading"
        :pagination="pagination"
        :row-key="(row: SysUser) => row.userId!"
        :scroll-x="1100"
      />
    </n-card>

    <!-- 新增/编辑用户 -->
    <n-modal v-model:show="showForm" preset="card" :title="isEdit ? '编辑用户' : '新增用户'" style="width: 620px">
      <n-form
        ref="formRef"
        :model="form"
        :rules="formRules"
        label-placement="left"
        :label-width="90"
      >
        <n-grid :cols="2" :x-gap="12">
          <n-gi>
            <n-form-item label="用户名称" path="userName">
              <n-input v-model:value="form.userName" placeholder="请输入用户名称" />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="昵称" path="nickName">
              <n-input v-model:value="form.nickName" placeholder="请输入昵称" />
            </n-form-item>
          </n-gi>
          <n-gi v-if="!isEdit">
            <n-form-item label="密码" path="password">
              <n-input v-model:value="form.password" type="password" show-password-on="click" placeholder="请输入密码" />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="手机号码" path="phonenumber">
              <n-input v-model:value="form.phonenumber" placeholder="请输入手机号码" />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="邮箱" path="email">
              <n-input v-model:value="form.email" placeholder="请输入邮箱" />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="性别" path="sex">
              <n-select v-model:value="form.sex" :options="sys_user_sex" label-field="dictLabel" value-field="dictValue" placeholder="请选择性别" />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="状态" path="status">
              <n-radio-group v-model:value="form.status">
                <n-radio v-for="d in sys_normal_disable" :key="d.dictValue" :value="d.dictValue">
                  {{ d.dictLabel }}
                </n-radio>
              </n-radio-group>
            </n-form-item>
          </n-gi>
          <n-gi :span="2">
            <n-form-item label="角色" path="roleIds">
              <n-select
                v-model:value="form.roleIds"
                :options="roleOptions"
                multiple
                clearable
                label-field="roleName"
                value-field="roleId"
                placeholder="请选择角色（可多选）"
              />
            </n-form-item>
          </n-gi>
          <n-gi :span="2">
            <n-form-item label="备注" path="remark">
              <n-input v-model:value="form.remark" type="textarea" placeholder="请输入备注" />
            </n-form-item>
          </n-gi>
        </n-grid>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showForm = false">取消</n-button>
          <n-button type="primary" @click="submitForm">确定</n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- 重置密码 -->
    <n-modal v-model:show="showResetPwd" preset="card" title="重置密码" style="width: 440px">
      <n-form ref="resetFormRef" :model="resetModel" :rules="resetRules" label-placement="left" :label-width="80">
        <n-form-item label="用户">
          <n-input :value="resetModel.userName" disabled />
        </n-form-item>
        <n-form-item label="新密码" path="password">
          <n-input v-model:value="resetModel.password" type="password" show-password-on="click" placeholder="请输入新密码" />
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showResetPwd = false">取消</n-button>
          <n-button type="primary" @click="submitResetPwd">确定</n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- 分配角色 -->
    <n-modal v-model:show="showAuthRole" preset="card" title="分配角色" style="width: 480px">
      <n-form label-placement="left" :label-width="80">
        <n-form-item label="用户">
          <n-input :value="`${authModel.nickName}（${authModel.userName}）`" disabled />
        </n-form-item>
        <n-form-item label="角色">
          <n-select
            v-model:value="authRoleIds"
            :options="roleOptions"
            multiple
            clearable
            label-field="roleName"
            value-field="roleId"
            placeholder="请选择角色"
          />
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showAuthRole = false">取消</n-button>
          <n-button type="primary" @click="submitAuthRole">确定</n-button>
        </n-space>
      </template>
    </n-modal>
  </div>
</template>

<style lang="scss" scoped>
.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

.toolbar {
  margin-bottom: 12px;
}
</style>
