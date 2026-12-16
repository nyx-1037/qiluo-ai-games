<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { useSettingsStore } from '@/stores/settings'
import { adventureGenres, adventureTextModel, useAdventureWorkshop } from '@/composables/useAdventure'
import AdventureArtwork from '@/components/game/AdventureArtwork.vue'
import GeoScape from '@/components/game/GeoScape.vue'
import BoardThemePicker from '@/components/game/BoardThemePicker.vue'
import { useGameRoute } from '../support'
import '@/components/game/Adventure.scss'

/** 开局工坊不创建敌方席位，也不读取或展示模型凭证。 */
const router = useRouter()
const user = useUserStore()
const settingsStore = useSettingsStore()
const boardTheme = computed({
  get: () => settingsStore.boardTheme,
  set: (value) => settingsStore.changeSetting('boardTheme', value),
})
const { eligible } = useGameRoute()
const identity = computed(() => user.token)
const authorized = computed(() => eligible.value && (user.permissions.includes('*:*:*') || user.permissions.includes('game:match:play')))
const { scripts, textModels, models, draft, loading, pending, locked, error, modelError, validation, uncertain, created, selectScript, load, create } = useAdventureWorkshop(authorized, identity)
const selectedScript = computed(() => scripts.value.find((script) => script.id === draft.value.scriptId))
const selectedModel = computed(() => adventureTextModel(models.value, draft.value.textModelId))
async function begin() {
  const result = await create()
  if (result && authorized.value) await router.push(`/game/adventure/play/${encodeURIComponent(result.id)}`)
}
</script>

<template>
  <main class="adventure-page ql-board-skin" :data-board-theme="boardTheme" data-game="ADVENTURE">
    <nav class="adventure-toolbar" aria-label="冒险导航"><RouterLink to="/game/plaza">返回游戏广场</RouterLink><span class="adventure-muted">文字冒险 / 开局工坊</span><board-theme-picker v-model="boardTheme" size="sm" /></nav>
    <header class="adventure-hero">
      <geo-scape variant="adventure" />
      <div><span class="adventure-kicker">A WORLD, YOUR WAY</span><h1>故事有主线，旅程由你决定。</h1><p>选择一封雾港来信，或写下只属于你的世界。沿着目标探索、搜集线索，让每一次行动成为故事的一部分。</p><div class="adventure-tags"><span class="adventure-tag">4 个原创剧本</span><span class="adventure-tag">章节式探索</span><span class="adventure-tag">随时回顾已保存正文</span></div></div>
      <AdventureArtwork class="adventure-hero-art" :script-id="draft.scriptId" />
    </header>
    <p v-if="!authorized" class="adventure-notice" role="alert">当前账号没有开局权限，请返回已授权的页面。</p>
    <p v-if="loading" class="adventure-notice" role="status">正在加载剧本和文本模型能力…</p>
    <div v-if="error" class="adventure-notice adventure-error" role="alert">{{ error }} <button v-if="!uncertain" type="button" class="adventure-button" :disabled="pending" @click="load">重新加载</button></div>
    <form v-if="authorized" @submit.prevent="begin">
      <fieldset :disabled="locked" aria-label="选择剧本">
        <legend>01 / 从一个世界出发</legend>
        <div class="adventure-scripts">
          <button v-for="script in scripts" :key="script.id" type="button" class="adventure-script" :aria-pressed="draft.scriptId === script.id" :data-script="script.id" @click="selectScript(script.id)">
            <AdventureArtwork :script-id="script.id" /><span class="adventure-kicker">{{ adventureGenres[script.genre] }} · {{ script.chapters }} 章</span><strong>{{ script.name }}</strong><span>{{ script.subtitle }}</span><p>{{ script.description }}</p>
          </button>
        </div>
        <p v-if="!loading && !scripts.length" class="adventure-empty">暂无可用内置剧本。可重新加载，或在文本模型可用时创建私人世界。</p>
        <button type="button" class="adventure-script adventure-custom" :aria-pressed="draft.scriptId === 'CUSTOM'" data-script="CUSTOM" @click="selectScript('CUSTOM')"><AdventureArtwork script-id="CUSTOM" /><span><strong>私人世界</strong><span class="adventure-muted" style="display: block">自己的设定与角色 · 需要可用的 TEXT 模型</span></span></button>
      </fieldset>
      <div class="adventure-layout adventure-workshop-layout">
        <section class="adventure-panel">
          <fieldset :disabled="locked" class="adventure-form-grid">
            <legend>02 / 写下你的世界</legend>
            <label>世界名称<input v-model="draft.world.name" name="worldName" maxlength="40" required autocomplete="off"><span class="adventure-count">{{ draft.world.name.length }} / 40</span></label>
            <label>故事类型<select v-model="draft.world.genre" name="genre"><option v-for="(label, value) in adventureGenres" :key="value" :value="value">{{ label }}</option></select></label>
            <label class="adventure-wide">你的角色<input v-model="draft.world.role" name="role" maxlength="80" required autocomplete="off"><span class="adventure-count">{{ draft.world.role.length }} / 80</span></label>
            <label class="adventure-wide">世界设定<textarea v-model="draft.world.lore" name="lore" rows="6" maxlength="1200" required placeholder="时代、世界规则、角色处境，以及你想探索的故事。无需编写模型提示词。" /><span class="adventure-count">{{ draft.world.lore.length }} / 1200</span></label>
            <label class="adventure-wide">不希望出现的内容 <span class="adventure-muted">（可选）</span><textarea v-model="draft.world.exclusions" name="exclusions" rows="2" maxlength="200" placeholder="例如：不出现惊吓、避免沉重离别。请勿填写个人敏感信息。" /><span class="adventure-count">{{ draft.world.exclusions.length }} / 200</span></label>
          </fieldset>
          <p class="adventure-muted">世界设定仅用于本次冒险，不是通用聊天。剧情与行动仍需经过规则校验与安全审核。</p>
        </section>
        <aside class="adventure-stack">
          <section class="adventure-panel">
            <fieldset :disabled="locked" class="adventure-form-grid">
              <legend>03 / 旅程设置</legend>
              <label class="adventure-wide">故事篇幅<select v-model="draft.length" name="length"><option value="SHORT">短篇 · 紧凑探索</option><option value="STANDARD">标准 · 从容展开</option></select></label>
              <label class="adventure-check adventure-wide"><input v-model="draft.useModel" type="checkbox" name="useModel" :disabled="draft.scriptId === 'CUSTOM'">启用文本模型扩展剧情</label>
              <label v-if="draft.useModel" class="adventure-wide">文本模型<select v-model="draft.textModelId" name="textModelId"><option :value="null">管理员默认 TEXT 模型</option><option v-for="model in textModels.filter((item) => item.id != null)" :key="model.id" :value="model.id">{{ model.name }}</option></select></label>
            </fieldset>
            <p v-if="modelError" class="adventure-notice" role="alert">模型列表暂不可用：{{ modelError }}。内置剧本仍可关闭模型游玩。</p>
            <p v-if="draft.useModel" class="adventure-notice">当前：{{ selectedModel?.name ?? '无可用文本模型' }}。剧情生成调用及安全审核另计费用，可能消耗多次调用额度；仅使用你明确选择的模型或管理员默认 TEXT 模型，不会暗中切换收费模型。</p>
            <p v-else class="adventure-notice">内置模式不调用 LLM。可沿原创主线选择行动，但自由输入不可用，世界文字调整不代表会重新生成剧情。</p>
            <div v-if="selectedScript" class="adventure-goal"><span>故事主线</span>{{ selectedScript.goal }}</div>
            <p v-if="validation && !uncertain" class="adventure-notice adventure-error" role="alert">{{ validation }}</p>
            <p v-if="uncertain && !pending" class="adventure-notice" role="status">开局结果未确认，设定已锁定。重试只会发送原 body 和原 commandId；也可前往对局记录检查，不要另开收费任务。</p>
            <button class="adventure-button adventure-primary adventure-full" type="submit" :disabled="pending || loading || !!created || (!uncertain && !!validation)">{{ pending ? '正在保存开局…' : uncertain ? '用原命令重试开局' : '开启这段冒险' }}</button>
            <RouterLink v-if="created" :to="`/game/adventure/play/${encodeURIComponent(created.id)}`">进入已创建的冒险</RouterLink>
            <RouterLink v-if="uncertain" to="/game/history">查看对局记录</RouterLink>
          </section>
          <p class="adventure-muted">探索而非聊天：场景、目标、行动与手记相伴。重新进入只读取已保存内容，不自动生成下一段。</p>
        </aside>
      </div>
    </form>
  </main>
</template>
