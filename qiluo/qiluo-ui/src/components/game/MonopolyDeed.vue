<script setup lang="ts">
import { computed } from 'vue'
import type { GameAction, GameSeat, MonopolyTile, MonopolyView } from '@/types/game'
import MonopolyIcon from './MonopolyIcon.vue'
import { groupTiles, isProperty, money, mortgageFee, propertyProblem, tileIcon } from './MonopolyRules'

/** 可浏览任何席位地契；经营动作只基于人类席位和公开地块约束。 */
const props = defineProps<{ view: MonopolyView; tile: MonopolyTile; seats: GameSeat[]; humanSeat: number; kinds: string[]; disabled: boolean; readonly?: boolean }>()
const emit = defineEmits<{ action: [action: GameAction] }>()
const group = computed(() => groupTiles(props.view, props.tile))
const owner = computed(() => props.seats.find((seat) => seat.seat === props.tile.owner)?.name ?? (props.tile.owner < 0 ? '银行 · 无人持有' : `席位 ${props.tile.owner + 1}`))
const owned = computed(() => group.value.filter((tile) => tile.owner === props.humanSeat).length)
const operations: { type: GameAction['type']; label: string }[] = [
  { type: 'REQUEST_BUILD', label: '申请建造一层' }, { type: 'SELL_BUILDING', label: '出售一层建筑' },
  { type: 'SELL_GROUP', label: '整组建筑清售' }, { type: 'MORTGAGE', label: '抵押地契' }, { type: 'REDEEM', label: '赎回地契' },
]
const available = computed(() => operations.filter((operation) => props.kinds.includes(operation.type)).map((operation) => ({ ...operation, problem: propertyProblem(props.view, props.humanSeat, props.tile, operation.type) })))
const rentRows = computed(() => props.tile.rents.map((rent, level) => ({
  level,
  label: props.tile.kind === 'STREET' ? ['空地', '1 屋', '2 屋', '3 屋', '4 屋', '酒店'][level] : props.tile.kind === 'STATION' ? `持有 ${level + 1} 站` : `持有 ${level + 1} 处 · 倍率`,
  value: props.tile.kind === 'UTILITY' ? `骰子和 × ${rent}` : money(rent),
})))
function act(type: GameAction['type']) {
  if (props.disabled || props.readonly || !props.kinds.includes(type) || propertyProblem(props.view, props.humanSeat, props.tile, type)) return
  emit('action', { type, propertyId: props.tile.id })
}
</script>

<template>
  <article class="mn-deed mn-panel" :data-group="tile.group" aria-label="所选地契详情">
    <div class="mn-deed-heading"><monopoly-icon :kind="tileIcon(tile)" :level="tile.level" /><div><span class="mn-kicker">{{ String(tile.id).padStart(2, '0') }} · {{ tile.kind === 'STREET' ? `街区 ${tile.group + 1}` : '海湾地点' }}</span><h3>{{ tile.name }}</h3><p>{{ owner }}</p></div></div>
    <template v-if="isProperty(tile)">
      <p class="mn-notice">{{ tile.mortgaged ? '已抵押 · 暂不收租' : tile.level === 5 ? '酒店 · 5 级' : tile.level ? `${tile.level} 栋房屋` : '未建造' }}<span v-if="tile.kind === 'STREET'"> · 你的成套进度 {{ owned }}/{{ group.length }}</span></p>
      <dl class="mn-kv"><div><dt>地契售价</dt><dd>{{ money(tile.price) }}</dd></div><div><dt>抵押可获得</dt><dd>{{ money(tile.mortgage) }}</dd></div><div><dt>解押本金 + 10%</dt><dd>{{ money(mortgageFee(tile, true)) }}</dd></div><div v-if="tile.kind === 'STREET'"><dt>每级建造 / 售回</dt><dd>{{ money(tile.buildingCost) }} / {{ money(tile.buildingCost / 2) }}</dd></div></dl>
      <table class="mn-rents"><caption>地契租金表（游戏币）</caption><thead><tr><th scope="col">状态</th><th scope="col">租金</th></tr></thead><tbody><tr v-for="row in rentRows" :key="row.level" :class="{ current: tile.kind === 'STREET' && tile.level === row.level }"><th scope="row">{{ row.label }}</th><td>{{ row.value }}</td></tr></tbody></table>
      <p class="mn-muted">{{ tile.kind === 'STREET' ? '成套未建房基础租金翻倍；均匀建造 / 出售。整组清售只卖建筑，不卖地契。' : tile.kind === 'STATION' ? '车站按持有数量计租。' : '公用事业按实际骰子和计租，卡牌特殊费用以服务端结算为准。' }}</p>
      <div v-if="!readonly && tile.owner === humanSeat" class="mn-deed-actions">
        <div v-for="operation in available" :key="operation.type"><button type="button" :data-action="operation.type" :disabled="disabled || !!operation.problem" :title="operation.problem || operation.label" @click="act(operation.type)">{{ operation.label }}</button><small v-if="operation.problem">{{ operation.problem }}</small></div>
        <p v-if="!available.length" class="mn-muted">当前决策窗口不能经营这张地契，可继续浏览。</p>
      </div>
    </template>
    <p v-else class="mn-notice">{{ tile.kind === 'GO' ? '经过或停留出发港可领取工资；入狱移动除外。' : tile.kind === 'JAIL' ? '正常落点仅为探访；入狱状态以玩家卡片为准。' : tile.kind === 'PARKING' ? '免费停车，没有奖金池。' : tile.kind === 'GO_TO_JAIL' ? '前往监狱，不领取经过出发港工资。' : tile.kind === 'TAX' ? '税费由服务端结算；不足时先进入债务救援。' : '卡牌效果由服务端确认，不展示未抽取的牌序。' }}</p>
  </article>
</template>
