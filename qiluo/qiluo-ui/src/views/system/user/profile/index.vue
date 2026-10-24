<script setup lang="ts">
import {
  CallOutline,
  ImageOutline,
  LockClosedOutline,
  MailOutline,
  PersonOutline,
  PeopleOutline,
  TimeOutline,
} from '@vicons/ionicons5'
import { getUserProfile } from '@/api/system'
import type { UserInfo } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { formatTime } from '@/utils/format'
import UserInfoForm from './userInfo.vue'
import ResetPwdForm from './resetPwd.vue'
import UserAvatarUpload from './userAvatar.vue'

// 与常量路由 name 对齐（keep-alive include 匹配组件名）
defineOptions({ name: 'UserProfile' })

const userStore = useUserStore()

// ============ 个人信息（GET /system/user/profile：data=用户完整信息、roleGroup 平铺顶层） ============
// userName 为 UserInfo 必填字段，接口返回前以空串占位
const user = ref<UserInfo>({ userName: '' })
const roleGroup = ref('')
const loading = ref(false)

async function loadProfile() {
  loading.value = true
  try {
    const res = await getUserProfile()
    user.value = res.data ?? { userName: '' }
    roleGroup.value = res.roleGroup ?? ''
  } finally {
    loading.value = false
  }
}

// keep-alive 兼容：首挂载时 onMounted 与 onActivated 都会触发，用标志位避免双请求；
// 缓存重进时仅 onActivated 触发，重新拉取最新资料
let firstActivate = true
onMounted(loadProfile)
onActivated(() => {
  if (firstActivate) {
    firstActivate = false
    return
  }
  loadProfile()
})

// ============ 头像展示：local 存储为 /profile/upload/... 相对路径，需拼 API 前缀（先例 getFileUrl） ============
function resolveAvatarUrl(avatar?: string): string {
  if (!avatar) return ''
  return avatar.startsWith('/') ? import.meta.env.VITE_APP_BASE_API + avatar : avatar
}

const avatarUrl = computed(() => resolveAvatarUrl(user.value.avatar))
const displayName = computed(
  () => user.value.nickName || userStore.userInfo?.nickName || user.value.userName || '用户',
)
const initial = computed(() => displayName.value.slice(0, 1).toUpperCase())

// ============ 子组件更新回调 ============

// 基本资料保存成功：同步全局用户信息并刷新左侧信息列表
function handleProfileUpdated(data: {
  nickName: string
  email: string
  phonenumber: string
  sex: string
}) {
  const info = userStore.userInfo
  if (info) {
    info.nickName = data.nickName
    info.email = data.email
    info.phonenumber = data.phonenumber
    info.sex = data.sex
  }
  loadProfile()
}

// 头像上传成功：同步 store 头像（顶栏）与左侧展示
function handleAvatarUpdated(imgUrl: string) {
  user.value.avatar = imgUrl
  const info = userStore.userInfo
  if (info) info.avatar = imgUrl
}

const activeTab = ref('userinfo')
</script>

<template>
  <div class="page">
    <n-grid :cols="24" :x-gap="16" item-responsive responsive="screen">
      <!-- 左列：头像 + 信息列表 -->
      <n-gi span="24 m:8 l:7">
        <n-card class="ql-card" :content-style="{ padding: '24px' }">
          <n-spin :show="loading">
            <div class="profile-side">
              <div class="avatar-block">
                <n-avatar v-if="avatarUrl" round :size="96" :src="avatarUrl" alt="头像" />
                <div v-else class="avatar-fallback">{{ initial }}</div>
                <div class="user-name">{{ displayName }}</div>
                <div v-if="user.userName" class="user-account mono">{{ user.userName }}</div>
              </div>

              <div class="info-list">
                <div class="info-item">
                  <span class="info-label">
                    <n-icon :component="CallOutline" :size="15" />
                    手机号码
                  </span>
                  <span class="info-value">{{ user.phonenumber || '-' }}</span>
                </div>
                <div class="info-item">
                  <span class="info-label">
                    <n-icon :component="MailOutline" :size="15" />
                    用户邮箱
                  </span>
                  <span class="info-value">{{ user.email || '-' }}</span>
                </div>
                <div class="info-item">
                  <span class="info-label">
                    <n-icon :component="PeopleOutline" :size="15" />
                    所属角色
                  </span>
                  <span class="info-value">{{ roleGroup || '-' }}</span>
                </div>
                <div class="info-item">
                  <span class="info-label">
                    <n-icon :component="TimeOutline" :size="15" />
                    创建日期
                  </span>
                  <span class="info-value">{{ formatTime(user.createTime) || '-' }}</span>
                </div>
              </div>
            </div>
          </n-spin>
        </n-card>
      </n-gi>

      <!-- 右列：基本资料 / 修改密码 / 头像 -->
      <n-gi span="24 m:16 l:17">
        <n-card class="ql-card" :content-style="{ padding: '8px 24px 24px' }">
          <n-tabs v-model:value="activeTab" type="line" animated>
            <n-tab-pane name="userinfo">
              <template #tab>
                <span class="tab-label">
                  <n-icon :component="PersonOutline" :size="16" />
                  基本资料
                </span>
              </template>
              <UserInfoForm :user="user" @success="handleProfileUpdated" />
            </n-tab-pane>

            <n-tab-pane name="resetPwd">
              <template #tab>
                <span class="tab-label">
                  <n-icon :component="LockClosedOutline" :size="16" />
                  修改密码
                </span>
              </template>
              <ResetPwdForm />
            </n-tab-pane>

            <n-tab-pane name="avatar">
              <template #tab>
                <span class="tab-label">
                  <n-icon :component="ImageOutline" :size="16" />
                  头像
                </span>
              </template>
              <UserAvatarUpload :avatar="avatarUrl" @success="handleAvatarUpdated" />
            </n-tab-pane>
          </n-tabs>
        </n-card>
      </n-gi>
    </n-grid>
  </div>
</template>

<style lang="scss" scoped>
// 扁平卡片：零阴影，仅边框 + 8px 圆角（对齐全局 .panel 规范）
.ql-card {
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
}

.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.profile-side {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.avatar-block {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ql-border);
}

// 无头像时的首字徽章（96px 圆形，与 n-avatar 尺寸一致）
.avatar-fallback {
  width: 96px;
  height: 96px;
  border-radius: 50%;
  background: var(--ql-primary);
  color: #fff;
  font-size: 36px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.user-name {
  margin-top: 12px;
  font-size: 16px;
  font-weight: 600;
  color: var(--ql-text);
}

.user-account {
  margin-top: 2px;
  font-size: 12px;
  color: var(--ql-text-muted);
}

.info-list {
  display: flex;
  flex-direction: column;
}

.info-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 0;
  border-bottom: 1px dashed var(--ql-border);

  &:last-child {
    border-bottom: none;
  }
}

.info-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
  font-size: 13px;
  color: var(--ql-text-muted);
}

.info-value {
  font-size: 13px;
  color: var(--ql-text-secondary);
  text-align: right;
  word-break: break-all;
}
</style>
