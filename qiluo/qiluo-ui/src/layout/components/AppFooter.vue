<script setup lang="ts">
import { useSettingsStore } from '@/stores/settings'
import { useSiteStore } from '@/stores/site'

// 页脚：footerVisible 开关显隐（SettingsPanel 消费点）；footerContent 非空时优先渲染其纯文本；
// 默认版权文案的站点名来自 /site/config（sys.site.name）
const settingsStore = useSettingsStore()
const siteStore = useSiteStore()
</script>

<template>
  <footer v-if="settingsStore.footerVisible" class="app-footer">
    <template v-if="settingsStore.footerContent">
      <span class="footer-text">{{ settingsStore.footerContent }}</span>
    </template>
    <template v-else>
      <span class="footer-text">Copyright © 2026 {{ siteStore.siteName }}</span>
      <!-- TODO: 替换为真实备案号 -->
      <a
        class="footer-link"
        href="https://beian.miit.gov.cn/"
        target="_blank"
        rel="noopener noreferrer"
      >X ICP 备 XXXXXXXX 号</a>
    </template>
  </footer>
</template>

<style lang="scss" scoped>
// 32px 高、上边框分层、右对齐小字——Google Design 扁平页脚
.app-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;
  height: 32px;
  padding: 0 16px;
  border-top: 1px solid var(--ql-border);
  background: var(--ql-bg);
}

.footer-text,
.footer-link {
  font-size: 12px;
  color: var(--ql-text-muted);
}

.footer-link {
  text-decoration: none;
  transition: color 0.15s ease;

  &:hover {
    color: var(--ql-primary);
  }
}
</style>
