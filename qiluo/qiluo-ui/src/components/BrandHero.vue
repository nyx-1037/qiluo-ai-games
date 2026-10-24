<script setup lang="ts">
// 认证页（登录/注册）共用品牌 hero：恒蓝渐变 + 爪印/圆环装饰 + 星点闪烁 + 站点名称
// 双主题均消费 global.scss 的 --ql-hero-from/--ql-hero-to（不随主色预设切换），≥1024px 显示
import { useSiteStore } from '@/stores/site'
import heroUrl from '@/assets/qiluo-hero.jpg'

const siteStore = useSiteStore()
</script>

<template>
  <aside class="brand-hero">
    <!-- 装饰：爪印（右上）+ 圆环（左下），低透明度白 -->
    <svg class="hero-deco hero-paw" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
      <ellipse cx="7.2" cy="6.6" rx="2.1" ry="2.8" transform="rotate(-15 7.2 6.6)" />
      <ellipse cx="16.8" cy="6.6" rx="2.1" ry="2.8" transform="rotate(15 16.8 6.6)" />
      <ellipse cx="3.4" cy="11.4" rx="1.9" ry="2.5" transform="rotate(-28 3.4 11.4)" />
      <ellipse cx="20.6" cy="11.4" rx="1.9" ry="2.5" transform="rotate(28 20.6 11.4)" />
      <path
        d="M12 10.6c-3.1 0-5.6 2.3-5.6 5.2 0 2 1.5 3.4 3.5 3.4.8 0 1.5-.2 2.1-.6.6.4 1.3.6 2.1.6 2 0 3.5-1.4 3.5-3.4 0-2.9-2.5-5.2-5.6-5.2z"
      />
    </svg>
    <svg
      class="hero-deco hero-ring"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="2.5"
      aria-hidden="true"
    >
      <circle cx="12" cy="12" r="8.5" />
    </svg>

    <div class="hero-sticker">
      <img class="hero-img" :src="heroUrl" alt="QiLuo" />
    </div>
    <h2 class="hero-title">{{ siteStore.siteName }}</h2>
    <p class="hero-sub mono">QILUO ADMIN CONSOLE</p>
  </aside>
</template>

<style lang="scss" scoped>
// ===== 品牌 hero：恒蓝系品牌面 =====
// 双主题均消费 global.scss 的 --ql-hero-from/--ql-hero-to（light #dbeafe→#4285f4 / dark #0d1b33→#10315e）；
// fallback 仅兜底 token 未就位的中间态，不替代 token
.brand-hero {
  position: relative;
  flex: 0 0 55%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48px 40px;
  overflow: hidden;
  background: linear-gradient(160deg, var(--ql-hero-from, #dbeafe), var(--ql-hero-to, #4285f4));
}

// 星点装饰：伪元素多重 box-shadow 散布白色实心点（无模糊，贴合零阴影约定），
// 两组不同周期错峰闪烁
.brand-hero::before,
.brand-hero::after {
  content: '';
  position: absolute;
  border-radius: 50%;
  background: transparent;
}

.brand-hero::before {
  top: 14%;
  left: 14%;
  width: 2px;
  height: 2px;
  box-shadow:
    60px 40px 0 1px rgba(255, 255, 255, 0.95),
    150px 120px 0 0 rgba(255, 255, 255, 0.6),
    260px 60px 0 1px rgba(255, 255, 255, 0.8),
    380px 160px 0 0 rgba(255, 255, 255, 0.5),
    120px 240px 0 0 rgba(255, 255, 255, 0.65),
    300px 300px 0 1px rgba(255, 255, 255, 0.85),
    450px 80px 0 0 rgba(255, 255, 255, 0.45),
    520px 220px 0 0 rgba(255, 255, 255, 0.7),
    240px 380px 0 0 rgba(255, 255, 255, 0.5),
    420px 420px 0 1px rgba(255, 255, 255, 0.75),
    80px 400px 0 0 rgba(255, 255, 255, 0.55),
    560px 340px 0 0 rgba(255, 255, 255, 0.4);
  animation: hero-twinkle 5s ease-in-out infinite;
}

.brand-hero::after {
  top: 8%;
  left: 52%;
  width: 3px;
  height: 3px;
  box-shadow:
    100px 200px 0 1px rgba(255, 255, 255, 0.8),
    260px 120px 0 0 rgba(255, 255, 255, 0.5),
    380px 300px 0 1px rgba(255, 255, 255, 0.65),
    60px 420px 0 0 rgba(255, 255, 255, 0.45),
    200px 520px 0 0 rgba(255, 255, 255, 0.6),
    420px 480px 0 1px rgba(255, 255, 255, 0.7),
    540px 200px 0 0 rgba(255, 255, 255, 0.4);
  animation: hero-twinkle 7s ease-in-out 1.2s infinite;
}

// 内联 SVG 装饰：爪印（右上）+ 圆环（左下）
.hero-deco {
  position: absolute;
  color: #fff;
  pointer-events: none;
}

.hero-paw {
  top: 10%;
  right: 8%;
  width: 88px;
  height: 88px;
  opacity: 0.22;
  transform: rotate(-18deg);
}

.hero-ring {
  bottom: 12%;
  left: 7%;
  width: 140px;
  height: 140px;
  opacity: 0.16;
}

// 白色"贴纸卡"：细蓝描边、≤12px 圆角、零阴影
.hero-sticker {
  position: relative;
  z-index: 1;
  padding: 22px;
  background: #fff;
  // 描边随主题主色（28% 透明度），预设/自定义配色切换时同步变化
  border: 1px solid color-mix(in srgb, var(--ql-primary, #4285f4) 28%, transparent);
  border-radius: 12px;
  animation: hero-rise 0.6s ease backwards;
}

.hero-img {
  display: block;
  width: 320px;
  max-width: 100%;
  border-radius: 8px;
}

.hero-title {
  position: relative;
  z-index: 1;
  margin: 28px 0 0;
  font-size: 30px;
  font-weight: 700;
  letter-spacing: 0.06em;
  line-height: 1.25;
  color: #fff;
  // 渐变浅端兜底可读性：极轻深蓝晕，不做发光
  text-shadow: 0 1px 2px rgba(13, 27, 51, 0.3);
  animation: hero-rise 0.6s ease 0.12s backwards;
}

.hero-sub {
  position: relative;
  z-index: 1;
  margin: 10px 0 0;
  font-size: 12px;
  letter-spacing: 0.32em;
  color: rgba(255, 255, 255, 0.78);
  animation: hero-rise 0.6s ease 0.22s backwards;
}

@keyframes hero-rise {
  from {
    opacity: 0;
    transform: translateY(14px);
  }

  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes hero-twinkle {
  0%,
  100% {
    opacity: 1;
  }

  50% {
    opacity: 0.35;
  }
}

@media (max-width: 1023.98px) {
  .brand-hero {
    display: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .hero-sticker,
  .hero-title,
  .hero-sub {
    animation: none;
  }

  .brand-hero::before,
  .brand-hero::after {
    animation: none;
  }
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
