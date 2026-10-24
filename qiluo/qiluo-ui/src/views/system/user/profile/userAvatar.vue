<script setup lang="ts">
import type { UploadCustomRequestOptions, UploadFileInfo } from 'naive-ui'
import { uploadAvatar } from '@/api/system'

defineOptions({ name: 'ProfileUserAvatar' })

const props = defineProps<{ avatar: string }>()

const emit = defineEmits<{
  success: [imgUrl: string]
}>()

// 大小预检阈值（与 :max-size 一致，naive-ui 单位 MB）
const MAX_SIZE_MB = 5

// 选择文件后的本地即时预览（objectURL，上传成功/失败后释放）
const localPreview = ref('')
const uploading = ref(false)

// 展示优先级：本地预览 > 服务器头像
const displayUrl = computed(() => localPreview.value || props.avatar)

// 上传前校验：图片格式 + 5MB 大小预检（不通过直接拦截，不进入上传流程）
function beforeUpload({ file }: { file: UploadFileInfo }) {
  const raw = file.file
  if (!raw) return false
  if (!raw.type.startsWith('image/')) {
    window.$message?.error('文件格式错误，请上传图片类型文件（如 JPG、PNG）')
    return false
  }
  if (raw.size > MAX_SIZE_MB * 1024 * 1024) {
    window.$message?.error(`图片大小不能超过 ${MAX_SIZE_MB}MB`)
    return false
  }
  localPreview.value = URL.createObjectURL(raw)
  return true
}

function clearPreview() {
  if (localPreview.value) {
    URL.revokeObjectURL(localPreview.value)
    localPreview.value = ''
  }
}

// custom-request 走 request.ts（自动携带 token）；
// 后端 @RequestParam 字段名固定为 avatarfile，逐字对齐不可改动
function customUpload({ file, onFinish, onError }: UploadCustomRequestOptions) {
  const formData = new FormData()
  formData.append('avatarfile', file.file as File)
  uploading.value = true
  uploadAvatar(formData)
    .then((res) => {
      onFinish()
      window.$message?.success('头像修改成功')
      clearPreview()
      // 后端返回 imgUrl：local 存储为 /profile/upload/... 相对路径，
      // 交由父级统一拼 API 前缀后展示
      emit('success', res.imgUrl ?? '')
    })
    .catch(() => {
      clearPreview()
      onError()
    })
    .finally(() => {
      uploading.value = false
    })
}
</script>

<template>
  <div class="avatar-upload">
    <div class="preview-block">
      <n-avatar v-if="displayUrl" round :size="160" :src="displayUrl" alt="头像预览" />
      <div v-else class="preview-empty">暂无头像</div>
    </div>
    <div class="upload-tip">支持 JPG/PNG 等图片格式，大小不超过 {{ MAX_SIZE_MB }}MB</div>
    <n-upload
      accept="image/*"
      :max-size="MAX_SIZE_MB"
      :show-upload-list="false"
      :custom-request="customUpload"
      :on-before-upload="beforeUpload"
      :disabled="uploading"
    >
      <n-button type="primary" :loading="uploading">更换头像</n-button>
    </n-upload>
  </div>
</template>

<style lang="scss" scoped>
.avatar-upload {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  padding: 12px 0;
}

.preview-block {
  width: 160px;
  height: 160px;
}

// 无头像时的占位（虚线圆，扁平零阴影）
.preview-empty {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  border: 1px dashed var(--ql-border);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  color: var(--ql-text-muted);
}

.upload-tip {
  font-size: 12px;
  color: var(--ql-text-muted);
}
</style>
