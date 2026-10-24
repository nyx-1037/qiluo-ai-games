// 站点公开配置：登录页/注册页/后台布局共用的站点名、标签页标题与功能开关
// 数据源为后端 /site/config 匿名接口（sys_config 的 sys.site.* 与 sys.account.* 键），
// 进程内拉取一次；拉取失败（后端未升级/网络异常）回落内置默认值
import { ref } from 'vue'
import { defineStore } from 'pinia'
import { getSiteConfig } from '@/api/login'

export const useSiteStore = defineStore('site', () => {
  const siteName = ref('七洛管理系统')
  const siteTitle = ref('七洛管理系统')
  const registerEnabled = ref(false)
  const captchaEnabled = ref(true)
  let loaded = false

  async function load() {
    if (loaded) return
    loaded = true
    try {
      const res = await getSiteConfig()
      if (res.siteName) siteName.value = res.siteName
      if (res.siteTitle) siteTitle.value = res.siteTitle
      if (typeof res.registerEnabled === 'boolean') registerEnabled.value = res.registerEnabled
      if (typeof res.captchaEnabled === 'boolean') captchaEnabled.value = res.captchaEnabled
    } catch {
      // 保底默认值，不打断登录页渲染
    }
  }

  return { siteName, siteTitle, registerEnabled, captchaEnabled, load }
})
