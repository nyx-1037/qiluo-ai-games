<script setup lang="ts">
import type { VNode } from 'vue'
import { SearchOutline, TrashOutline, CloudUploadOutline } from '@vicons/ionicons5'
import { NImage, NSpace, NTag } from 'naive-ui'
import type { DataTableColumns, DataTableRowKey, SelectOption, UploadCustomRequestOptions } from 'naive-ui'
import { listFile, delFile, getFileUrl, uploadFile } from '@/api/system'
import type { SysFile } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatTime, formatFileSize } from '@/utils/format'

defineOptions({ name: 'File' })

const userStore = useUserStore()

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysFile[]>([])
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
const queryParams = reactive({ originalName: '', fileType: null as string | null })

async function getList() {
  loading.value = true
  try {
    const res = await listFile({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      originalName: queryParams.originalName || undefined,
      fileType: queryParams.fileType ?? undefined,
    })
    data.value = res.rows ?? []
    pagination.itemCount = res.total ?? 0
    checkedRowKeys.value = []
  } finally {
    loading.value = false
  }
}

function handleReset() {
  queryParams.originalName = ''
  queryParams.fileType = null
  pagination.page = 1
  getList()
}

// 存储类型标签四色
const fileTypeMeta: Record<string, { label: string; type: 'default' | 'info' | 'success' | 'warning' }> = {
  aliyun: { label: '阿里云', type: 'warning' },
  tencent: { label: '腾讯云', type: 'info' },
  minio: { label: 'MinIO', type: 'success' },
  local: { label: '本地', type: 'default' },
}

const typeOptions: SelectOption[] = [
  { label: '阿里云', value: 'aliyun' },
  { label: '腾讯云', value: 'tencent' },
  { label: 'MinIO', value: 'minio' },
  { label: '本地', value: 'local' },
]

const columns = computed<DataTableColumns<SysFile>>(() => [
  { type: 'selection' },
  { title: '编号', key: 'fileId', width: 80 },
  { title: '文件名', key: 'originalName', minWidth: 200 },
  {
    title: '存储类型',
    key: 'fileType',
    width: 100,
    render(row) {
      const meta = fileTypeMeta[row.fileType ?? '']
      return meta
        ? h(NTag, { size: 'small', type: meta.type, bordered: false }, { default: () => meta.label })
        : (row.fileType ?? '-')
    },
  },
  { title: 'MIME 类型', key: 'mimeType', width: 130, render: (r) => h('span', { class: 'mono' }, r.mimeType ?? '-') },
  { title: '大小', key: 'fileSize', width: 90, render: (row) => formatFileSize(row.fileSize) },
  {
    title: '上传时间',
    key: 'createTime',
    width: 170,
    render: (row) => formatTime(row.createTime),
  },
  {
    title: '操作',
    key: 'action',
    width: 130,
    render(row) {
      const btns: VNode[] = []
      if (hasPerm('system:file:query')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => handlePreview(row) },
            { default: () => '预览' },
          ),
        )
      }
      if (hasPerm('system:file:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete([row.fileId!]) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

function handleDelete(ids: Array<number | string>) {
  window.$dialog?.warning({
    title: '删除确认',
    content: ids.length > 1 ? `是否删除选中的 ${ids.length} 个文件？远端存储对象将同步删除。` : '是否删除该文件？远端存储对象将同步删除。',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delFile(ids)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

// ============ 上传（custom-request 走 request.ts，自动携带 token） ============
// '' 表示默认存储
const uploadType = ref('')

function customUpload({ file, onFinish, onError }: UploadCustomRequestOptions) {
  const formData = new FormData()
  formData.append('file', file.file as File)
  // 可选 type：留空取默认存储配置
  if (uploadType.value) {
    formData.append('type', uploadType.value)
  }
  uploadFile(formData)
    .then(() => {
      onFinish()
      window.$message?.success('上传成功')
      getList()
    })
    .catch(() => {
      onError()
    })
}

// ============ 预览 ============
const showPreview = ref(false)
const previewUrl = ref('')
const previewIsImage = ref(false)

async function handlePreview(row: SysFile) {
  const res = await getFileUrl(row.fileId!)
  // FileUrlResult：url 平铺顶层
  let url = res.url ?? ''
  // local 类型 url 为 /profile/upload/... 相对路径，需拼 API 前缀（开发环境经 vite 代理访问）
  if (url.startsWith('/')) {
    url = import.meta.env.VITE_APP_BASE_API + url
  }
  previewUrl.value = url
  previewIsImage.value = (row.mimeType ?? '').startsWith('image/')
  if (previewIsImage.value) {
    showPreview.value = true
  } else {
    window.open(url, '_blank')
  }
}

onMounted(getList)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="文件名">
          <n-input v-model:value="queryParams.originalName" placeholder="请输入文件名" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="存储类型">
          <n-select
            v-model:value="queryParams.fileType"
            :options="typeOptions"
            placeholder="存储类型"
            clearable
            style="width: 140px"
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

      <n-space class="toolbar" align="center">
        <n-select
          v-model:value="uploadType"
          :options="[{ label: '默认存储', value: '' }, ...typeOptions]"
          size="small"
          style="width: 130px"
        />
        <n-upload
          v-hasPermi="['system:file:upload']"
          :custom-request="customUpload"
          :show-upload-list="false"
          accept="*/*"
        >
          <n-button v-hasPermi="['system:file:upload']" type="primary">
            <template #icon><n-icon :component="CloudUploadOutline" :size="16" /></template>
            上传文件
          </n-button>
        </n-upload>
        <n-button
          v-hasPermi="['system:file:remove']"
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
        :row-key="(row: SysFile) => row.fileId!"
        :scroll-x="1000"
      />
    </n-card>

    <!-- 图片预览 -->
    <n-modal v-model:show="showPreview" preset="card" title="图片预览" style="width: 640px">
      <div class="preview-box">
        <n-image :src="previewUrl" object-fit="contain" style="max-width: 100%" />
      </div>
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

.preview-box {
  display: flex;
  justify-content: center;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
