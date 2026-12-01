<script setup lang="ts">
/* 大类变更的权限影响评估（MD-32）：受影响的对象各有多少、怎么变；按自产品名迁移以后各厂家的资格大类怎么变；一句小结。
 * 内容是后端把变更试做一遍得出来的（MasterChangeImpact.permission），这里只管显示。资格大类接口给的是编码，名称用品类树对。 */
import { computed } from 'vue'
import type { MasterChangeImpactPermission } from '@/api/sdp-biz-api'
import { useMasterCategory } from './store'
import { NO_DATA } from './text'

const props = defineProps<{ permission: MasterChangeImpactPermission }>()

const store = useMasterCategory()

const nameOf = (code: string): string => store.categories.value.find((c) => c.categoryCode === code)?.name ?? code
const names = (codes: string[]): string => (codes.length ? codes.map(nameOf).join('、') : NO_DATA)

const mills = computed(() => props.permission.mills.map((m) => ({ ...m, a: names(m.before), b: names(m.after) })))
</script>

<template>
  <table class="plain-table" style="font-size:12.5px" data-table="perm-objects">
    <thead><tr><th style="width:118px">受影响的对象</th><th class="r" style="width:66px">数量</th><th>怎么变</th></tr></thead>
    <tbody>
      <tr v-for="r in permission.objects" :key="r.object"><td>{{ r.object }}</td><td class="r num"><b>{{ r.count }}</b> {{ r.unit }}</td><td class="small">{{ r.change }}</td></tr>
    </tbody>
  </table>
  <div class="small muted mt8 mb8">受影响的厂家（{{ mills.length }} 家）</div>
  <table class="plain-table" style="font-size:12.5px" data-table="perm-mills">
    <thead><tr><th>厂家</th><th>登记的自产品名</th><th>现在的资格大类</th><th>生效后</th></tr></thead>
    <tbody>
      <tr v-for="m in mills" :key="m.enterpriseId"><td>{{ m.name }}</td><td class="small muted">{{ m.ownProducts.join('、') }}</td><td>{{ m.a }}</td><td><b :style="{ color: m.a === m.b ? '' : '#b26a00' }">{{ m.b }}</b><div v-if="m.note" class="small muted">{{ m.note }}</div></td></tr>
      <tr v-if="!mills.length"><td colspan="4" class="muted" style="text-align:center">没有厂家的资格大类会变</td></tr>
    </tbody>
  </table>
  <div class="tip-box small mt8" :class="permission.losses.length ? 'red' : 'green'" data-role="perm-summary">{{ permission.summary }}<div v-for="x in permission.losses" :key="x">{{ x }}</div></div>
</template>

<style scoped src="./master-category.css"></style>
