<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'
import type { GameAction, GameSeat, MonopolyTradeInput, MonopolyView } from '@/types/game'
import { counterOffer, money, moneyInput, mortgageFee, parseMoney, tradePreview, transferable } from './MonopolyRules'

/** 完整双边报价编辑器；只提交意图，不本地转移现金、地契或卡牌。 */
const props = defineProps<{ view: MonopolyView; seats: GameSeat[]; humanSeat: number; disabled: boolean; readonly?: boolean; kinds: string[] }>()
const emit = defineEmits<{ action: [action: GameAction]; close: [] }>()
const uid = useId()
const editing = ref(!props.view.trade)
const countering = ref(false)
const giveCash = ref('0')
const receiveCash = ref('0')
const localError = ref('')
const targets = computed(() => props.view.players.filter((player) => player.seat !== props.humanSeat && !player.bankrupt))
const empty = (): MonopolyTradeInput => ({ targetSeat: targets.value[0]?.seat ?? -1, giveCash: 0, receiveCash: 0, giveProperties: [], receiveProperties: [], giveCards: [], receiveCards: [], redeemProperties: [] })
const draft = ref<MonopolyTradeInput>(empty())
const name = (seat: number) => props.seats.find((item) => item.seat === seat)?.name ?? `席位 ${seat + 1}`
const actor = computed(() => editing.value ? props.humanSeat : props.view.trade?.from ?? props.humanSeat)
const offer = computed<MonopolyTradeInput>(() => editing.value ? { ...draft.value, giveCash: parseMoney(giveCash.value) ?? NaN, receiveCash: parseMoney(receiveCash.value) ?? NaN } : props.view.trade ?? draft.value)
const preview = computed(() => tradePreview(props.view, actor.value, offer.value))
const sides = computed(() => [
  { key: 'give' as const, seat: actor.value, cash: offer.value.giveCash, properties: offer.value.giveProperties, cards: offer.value.giveCards },
  { key: 'receive' as const, seat: offer.value.targetSeat, cash: offer.value.receiveCash, properties: offer.value.receiveProperties, cards: offer.value.receiveCards },
])
const mortgaged = computed(() => props.view.tiles.filter((tile) => tile.mortgaged && [...offer.value.giveProperties, ...offer.value.receiveProperties].includes(tile.id)))
const propertyName = (id: number) => props.view.tiles.find((tile) => tile.id === id)?.name ?? `地块 ${id}`
const canRespond = computed(() => !props.disabled && !props.readonly && props.view.trade?.to === props.humanSeat)

/** 切换交易对象不可沿用原对手资产；当前方清单和现金仍保留。 */
function changeTarget() {
  draft.value.receiveProperties = []
  draft.value.receiveCards = []
  receiveCash.value = '0'
  draft.value.redeemProperties = draft.value.redeemProperties.filter((id) => draft.value.giveProperties.includes(id))
}
function beginCounter() {
  if (!canRespond.value || !props.view.trade) return
  draft.value = counterOffer(props.view.trade, props.humanSeat)
  giveCash.value = moneyInput(draft.value.giveCash)
  receiveCash.value = moneyInput(draft.value.receiveCash)
  countering.value = true
  editing.value = true
  localError.value = ''
}
function submit() {
  if (props.disabled || props.readonly || !editing.value) return
  if (preview.value.error) { localError.value = preview.value.error; return }
  emit('action', { type: countering.value ? 'COUNTER_TRADE' : 'PROPOSE_TRADE', ...offer.value,
    giveProperties: [...offer.value.giveProperties], receiveProperties: [...offer.value.receiveProperties],
    giveCards: [...offer.value.giveCards], receiveCards: [...offer.value.receiveCards], redeemProperties: [...offer.value.redeemProperties] })
}
function respond(type: 'ACCEPT_TRADE' | 'REJECT_TRADE') {
  if (!canRespond.value || !props.kinds.includes(type) || (type === 'ACCEPT_TRADE' && preview.value.error)) return
  emit('action', { type })
}
// 相同快照轮询不清空草稿；新报价到达才丢弃过期的接受/还价状态。
watch(() => JSON.stringify(props.view.trade), () => {
  editing.value = !props.view.trade
  countering.value = false
  draft.value = empty()
  giveCash.value = '0'
  receiveCash.value = '0'
  localError.value = ''
})
watch(() => [...draft.value.giveProperties, ...draft.value.receiveProperties], (ids) => {
  draft.value.redeemProperties = draft.value.redeemProperties.filter((id) => ids.includes(id))
})
</script>

<template>
  <section class="mn-trade mn-panel" aria-label="双边交易">
    <header class="mn-line"><div><span class="mn-kicker">现金 / 多地契 / 出狱卡</span><h3>{{ editing ? countering ? '从你的视角还价' : '发起双边交易' : `${name(actor)} 的完整报价` }}</h3></div><button v-if="!view.trade" type="button" @click="emit('close')">收起</button></header>
    <p class="mn-muted">确认前没有资产转移。双方现金和银行费用一起重新校验；有建筑的街区须先清售建筑。</p>
    <form v-if="editing && !readonly" class="mn-trade-form" novalidate @submit.prevent="submit">
      <fieldset :disabled="disabled">
        <label class="mn-field" :for="`${uid}-target`">交易对象<select :id="`${uid}-target`" v-model.number="draft.targetSeat" data-field="targetSeat" @change="changeTarget"><option v-for="player in targets" :key="player.seat" :value="player.seat">{{ name(player.seat) }} · 现金 {{ money(player.cash) }}</option></select></label>
        <div class="mn-trade-sides">
          <section v-for="side in sides" :key="side.key" class="mn-trade-side">
            <h4>{{ side.key === 'give' ? '你提供' : `${name(side.seat)} 提供` }}</h4>
            <label class="mn-field" :for="`${uid}-${side.key}-cash`">现金（游戏币，最多两位小数）<input v-if="side.key === 'give'" :id="`${uid}-${side.key}-cash`" v-model="giveCash" data-field="giveCash" inputmode="decimal" autocomplete="off" /><input v-else :id="`${uid}-${side.key}-cash`" v-model="receiveCash" data-field="receiveCash" inputmode="decimal" autocomplete="off" /></label>
            <p class="mn-muted">可选多个无建筑地产</p>
            <label v-for="tile in view.tiles.filter(item => item.owner === side.seat && transferable(view, item))" :key="tile.id" class="mn-check"><input v-if="side.key === 'give'" v-model="draft.giveProperties" type="checkbox" :value="tile.id" :data-property="`give-${tile.id}`" /><input v-else v-model="draft.receiveProperties" type="checkbox" :value="tile.id" :data-property="`receive-${tile.id}`" /><span>{{ tile.name }} <small>{{ tile.mortgaged ? '已抵押' : `地价 ${money(tile.price)}` }}</small></span></label>
            <p v-if="!view.tiles.some(item => item.owner === side.seat && transferable(view, item))" class="mn-muted">没有可转让地契</p>
            <label v-for="card in view.players.find(player => player.seat === side.seat)?.jailCards ?? []" :key="card" class="mn-check"><input v-if="side.key === 'give'" v-model="draft.giveCards" type="checkbox" :value="card" :data-card="`give-${card}`" /><input v-else v-model="draft.receiveCards" type="checkbox" :value="card" :data-card="`receive-${card}`" /><span>出狱卡 · {{ card }}</span></label>
          </section>
        </div>
        <section v-if="mortgaged.length" class="mn-notice"><h4>抵押接收方式（双方均适用）</h4><label v-for="tile in mortgaged" :key="tile.id" class="mn-check"><input v-model="draft.redeemProperties" type="checkbox" :value="tile.id" :data-redeem="tile.id" /><span>{{ tile.name }} · 接收者 {{ name(tile.owner === actor ? offer.targetSeat : actor) }}<small>勾选：立即解押 {{ money(mortgageFee(tile, true)) }}；不勾选：保留抵押付 {{ money(mortgageFee(tile, false)) }}</small></span></label></section>
      </fieldset>
      <dl class="mn-kv"><div><dt>你的银行费用 / 交易后现金</dt><dd>{{ money(preview.giveFee) }} / {{ money(preview.fromBalance) }}</dd></div><div><dt>对方银行费用 / 交易后现金</dt><dd>{{ money(preview.receiveFee) }} / {{ money(preview.toBalance) }}</dd></div></dl>
      <p v-if="preview.error || localError" class="mn-error" role="alert">{{ preview.error || localError }}</p>
      <div class="mn-actions"><button class="mn-primary" type="submit" data-action="submit-trade" :disabled="disabled || !!preview.error">{{ countering ? '提交新还价' : '提交完整报价' }}</button><button v-if="countering" type="button" :disabled="disabled" @click="editing = false">返回原报价</button></div>
    </form>
    <template v-else>
      <div class="mn-trade-sides"><section v-for="side in sides" :key="side.key" class="mn-trade-side"><h4>{{ name(side.seat) }} 提供</h4><p>现金 {{ money(side.cash) }}</p><ul><li v-for="id in side.properties" :key="id">{{ propertyName(id) }}</li><li v-for="card in side.cards" :key="card">出狱卡 · {{ card }}</li></ul><p v-if="!side.properties.length && !side.cards.length" class="mn-muted">无地产或卡牌</p></section></div>
      <p v-for="tile in mortgaged" :key="tile.id" class="mn-notice">{{ tile.name }}：{{ offer.redeemProperties.includes(tile.id) ? '接收后立即解押' : '保持抵押' }}，接收方费用 {{ money(mortgageFee(tile, offer.redeemProperties.includes(tile.id))) }}</p>
      <dl class="mn-kv"><div><dt>{{ name(actor) }} 费用 / 交易后现金</dt><dd>{{ money(preview.giveFee) }} / {{ money(preview.fromBalance) }}</dd></div><div><dt>{{ name(offer.targetSeat) }} 费用 / 交易后现金</dt><dd>{{ money(preview.receiveFee) }} / {{ money(preview.toBalance) }}</dd></div></dl>
      <p v-if="preview.error" class="mn-error" role="alert">{{ preview.error }}</p>
      <div v-if="!readonly" class="mn-actions"><button class="mn-primary" type="button" data-action="ACCEPT_TRADE" :disabled="!canRespond || !!preview.error || !kinds.includes('ACCEPT_TRADE')" @click="respond('ACCEPT_TRADE')">接受完整报价</button><button type="button" data-action="REJECT_TRADE" :disabled="!canRespond || !kinds.includes('REJECT_TRADE')" @click="respond('REJECT_TRADE')">拒绝交易</button><button type="button" data-action="COUNTER_TRADE" :disabled="!canRespond" @click="beginCounter">编辑还价</button></div>
    </template>
    <p class="mn-muted">保持抵押的接收方现在支付 10% 利息；以后赎回仍需本金 + 10%。上方余额为预览，最终以服务端确认为准。</p>
  </section>
</template>
