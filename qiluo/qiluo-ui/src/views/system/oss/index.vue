<script setup lang="ts">
import type { VNode } from 'vue'
import { SearchOutline, AddOutline, TrashOutline } from '@vicons/ionicons5'
import { NSpace, NTag } from 'naive-ui'
import type { DataTableColumns, DataTableRowKey, FormInst, FormRules } from 'naive-ui'
import {
  listOssConfig,
  getOssConfig,
  addOssConfig,
  updateOssConfig,
  delOssConfig,
  setOssDefault,
} from '@/api/system'
import type { SysOssConfig } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { STATUS, YES_NO } from '@/constants/common'

defineOptions({ name: 'Oss' })

const userStore = useUserStore()

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysOssConfig[]>([])
const checkedRowKeys = ref<DataTableRowKey[]>([])
const pagination = reactive({
  page: 1,
  pageSize: 10,
  itemCount: 0,
  prefix: (info: { itemCount: number | undefined }) => `共 ${info.itemCount ?? 0} 条`,
  onChange: (page: number) => {
    pagination.page = page
    getList()
  },
})
// secretKey 回显为掩码，列表不展示
const queryParams = reactive({ configKey: '' })

async function getList() {
  loading.value = true
  try {
    const res = await listOssConfig({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      configKey: queryParams.configKey || undefined,
    })
    data.value = res.rows ?? []
    pagination.itemCount = res.total ?? 0
    checkedRowKeys.value = []
  } finally {
    loading.value = false
  }
}

const columns = computed<DataTableColumns<SysOssConfig>>(() => [
  { type: 'selection' },
  { title: '编号', key: 'ossConfigId', width: 70 },
  {
    title: '配置键',
    key: 'configKey',
    width: 110,
    render: (r) => h('span', { class: 'mono' }, r.configKey ?? '-'),
  },
  { title: 'AccessKey', key: 'accessKey', minWidth: 150, render: (r) => h('span', { class: 'mono' }, r.accessKey ?? '-') },
  { title: 'Endpoint', key: 'endpoint', minWidth: 200, render: (r) => h('span', { class: 'mono' }, r.endpoint ?? '-') },
  { title: 'Bucket', key: 'bucketName', width: 130, render: (r) => h('span', { class: 'mono' }, r.bucketName ?? '-') },
  {
    title: 'HTTPS',
    key: 'isHttps',
    width: 80,
    render: (row) => (row.isHttps === YES_NO.YES ? '是' : '否'),
  },
  {
    title: '状态',
    key: 'status',
    width: 100,
    render(row) {
      return h(
        NTag,
        { size: 'small', type: row.status === STATUS.NORMAL ? 'success' : 'error', bordered: false },
        { default: () => (row.status === STATUS.NORMAL ? '默认存储' : '停用') },
      )
    },
  },
  {
    title: '操作',
    key: 'action',
    width: 210,
    render(row) {
      const btns: VNode[] = []
      if (hasPerm('system:oss:edit')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openForm(row) },
            { default: () => '编辑' },
          ),
          h(
            NButton,
            {
              size: 'small',
              quaternary: true,
              type: 'primary',
              disabled: row.status === STATUS.NORMAL,
              onClick: () => handleSetDefault(row),
            },
            { default: () => '设为默认' },
          ),
        )
      }
      if (hasPerm('system:oss:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete([row.ossConfigId!]) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

function handleSetDefault(row: SysOssConfig) {
  window.$dialog?.info({
    title: '设为默认',
    content: `确定将「${row.configKey}」设为默认存储吗？切换后新上传文件将落到该存储。`,
    positiveText: '确定',
    negativeText: '取消',
    onPositiveClick: async () => {
      await setOssDefault(row.configKey!)
      window.$message?.success('设置成功')
      getList()
    },
  })
}

function handleDelete(ids: Array<number | string>) {
  window.$dialog?.warning({
    title: '删除确认',
    content: ids.length > 1 ? `是否删除选中的 ${ids.length} 个存储配置？` : '是否删除该存储配置？',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delOssConfig(ids)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

// ============ 新增 / 编辑弹窗 ============
const showForm = ref(false)
const isEdit = ref(false)
const formRef = ref<FormInst | null>(null)
const form = reactive<SysOssConfig>({
  ossConfigId: undefined,
  configKey: 'aliyun',
  accessKey: '',
  secretKey: '',
  endpoint: '',
  bucketName: '',
  isHttps: 'N',
  status: '1',
  remark: '',
})
const rules: FormRules = {
  configKey: { required: true, message: '请选择配置键', trigger: 'change' },
  accessKey: { required: true, message: '请输入 AccessKey', trigger: 'blur' },
  secretKey: { required: true, message: '请输入 SecretKey', trigger: 'blur' },
  endpoint: { required: true, message: '请输入 Endpoint', trigger: 'blur' },
  bucketName: { required: true, message: '请输入 Bucket 名称', trigger: 'blur' },
}

function openForm(row?: SysOssConfig) {
  isEdit.value = !!row
  Object.assign(form, {
    ossConfigId: undefined,
    configKey: 'aliyun',
    accessKey: '',
    secretKey: '',
    endpoint: '',
    bucketName: '',
    isHttps: 'N',
    status: '1',
    remark: '',
  })
  if (row) {
    // secretKey 回显为掩码 "******"，原样回填提交，后端识别掩码跳过更新
    getOssConfig(row.ossConfigId!).then((res) => {
      Object.assign(form, res.data ?? {})
    })
  }
  showForm.value = true
}

function submitForm() {
  formRef.value?.validate(async (errors) => {
    if (errors) return
    if (isEdit.value) {
      await updateOssConfig(form)
      window.$message?.success('修改成功')
    } else {
      await addOssConfig(form)
      window.$message?.success('新增成功')
    }
    showForm.value = false
    getList()
  })
}

onMounted(getList)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="配置键">
          <n-input v-model:value="queryParams.configKey" placeholder="如 aliyun" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item>
          <n-space>
            <n-button type="primary" @click="getList">
              <template #icon><n-icon :component="SearchOutline" :size="16" /></template>
              搜索
            </n-button>
          </n-space>
        </n-form-item>
      </n-form>

      <n-space class="toolbar">
        <n-button v-hasPermi="['system:oss:add']" type="primary" @click="openForm()">
          <template #icon><n-icon :component="AddOutline" :size="16" /></template>
          新增
        </n-button>
        <n-button
          v-hasPermi="['system:oss:remove']"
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
        :row-key="(row: SysOssConfig) => row.ossConfigId!"
        :scroll-x="1100"
      />
    </n-card>

    <!-- 新增/编辑存储配置 -->
    <n-modal v-model:show="showForm" preset="card" :title="isEdit ? '编辑存储配置' : '新增存储配置'" style="width: 560px">
      <n-form ref="formRef" :model="form" :rules="rules" label-placement="left" :label-width="100">
        <n-form-item label="配置键" path="configKey">
          <n-select
            v-model:value="form.configKey"
            :options="[
              { label: 'aliyun（阿里云 OSS）', value: 'aliyun' },
              { label: 'tencent（腾讯云 COS）', value: 'tencent' },
              { label: 'minio（MinIO）', value: 'minio' },
              { label: 'local（本地磁盘）', value: 'local' },
            ]"
            :disabled="isEdit"
            placeholder="请选择配置键"
          />
        </n-form-item>
        <n-form-item label="AccessKey" path="accessKey">
          <n-input v-model:value="form.accessKey" placeholder="请输入 AccessKey" />
        </n-form-item>
        <n-form-item label="SecretKey" path="secretKey">
          <n-input
            v-model:value="form.secretKey"
            type="password"
            show-password-on="click"
            placeholder="修改时才填写新密钥"
          />
          <div class="form-tip">编辑时保持掩码 ****** 表示不修改密钥；仅修改密钥时填写新值</div>
        </n-form-item>
        <n-form-item label="Endpoint" path="endpoint">
          <n-input v-model:value="form.endpoint" placeholder="如 https://oss-cn-hangzhou.aliyuncs.com" />
        </n-form-item>
        <n-form-item label="Bucket" path="bucketName">
          <n-input v-model:value="form.bucketName" placeholder="请输入 Bucket 名称" />
        </n-form-item>
        <n-form-item label="HTTPS" path="isHttps">
          <n-radio-group v-model:value="form.isHttps">
            <n-radio :value="YES_NO.YES">启用</n-radio>
            <n-radio :value="YES_NO.NO">关闭</n-radio>
          </n-radio-group>
        </n-form-item>
        <n-form-item label="状态" path="status">
          <n-radio-group v-model:value="form.status">
            <n-radio :value="STATUS.NORMAL">默认存储</n-radio>
            <n-radio :value="STATUS.DISABLE">停用</n-radio>
          </n-radio-group>
        </n-form-item>
        <n-form-item label="备注" path="remark">
          <n-input v-model:value="form.remark" type="textarea" placeholder="请输入备注" />
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showForm = false">取消</n-button>
          <n-button type="primary" @click="submitForm">确定</n-button>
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

.form-tip {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  color: var(--ql-text-muted, #999);
  line-height: 1.4;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
