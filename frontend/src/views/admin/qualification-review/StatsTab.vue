<script setup lang="ts">
/* “按资格品类统计”页签：照原型的表。数是接口算好的（每个大类一行，再加钢材、非钢材两行小计），页面只算通过率。
 * 比原型多一列“取得资格的厂家”（PRD 07 这个页签写的就是各大类取得资格的厂家数，接口有）。
 * 原型的“驳回的主要原因”和最后一行“合计”现在没有接口：照原型画出来，取值写“—”，表下面说明。 */
import { ElButton, vLoading } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { getAdminQualificationStats, type QualificationCategoryStat, type QualificationStats } from '@/api/sdp-biz-api'
import { fmt } from '@/utils/format'
import { NO_DATA, WAITING } from './text'

const stats = ref<QualificationStats | null>(null)
const loading = ref(false)
const failed = ref(false)
let seq = 0

async function load(): Promise<void> {
  const mine = ++seq
  loading.value = true
  failed.value = false
  try {
    const data = await getAdminQualificationStats()
    if (mine !== seq) return
    stats.value = data
  } catch {
    if (mine !== seq) return
    failed.value = true
    stats.value = null
  } finally {
    if (mine === seq) loading.value = false
  }
}

onMounted(() => void load())
defineExpose({ reload: load })

interface Row extends QualificationCategoryStat {
  sum: boolean
}

const rows = computed<Row[]>(() => {
  const s = stats.value
  if (!s) return []
  return [...s.categories.map((c) => ({ ...c, sum: false })), { ...s.steelTotal, sum: true }, { ...s.nonSteelTotal, sum: true }]
})

/** 通过率：通过 ÷（通过 + 驳回）；还没有有结论的申请时写“—” */
function passRate(r: QualificationCategoryStat): string {
  const done = r.passed + r.rejected
  return done ? `${((r.passed / done) * 100).toFixed(1)}%` : NO_DATA
}

const hours = (r: QualificationCategoryStat): string => (r.averageReviewHours === undefined ? NO_DATA : `${fmt(r.averageReviewHours, Number.isInteger(r.averageReviewHours) ? 0 : 1)} 小时`)
</script>

<template>
  <div v-loading="loading">
    <div class="small muted mb8">近 {{ stats ? stats.days : NO_DATA }} 天，按申报的资格品类统计；一份申请申报多个品类的，在每个品类各计一次。<template v-if="stats?.truncated">申请或资格太多，只按最近的一部分算。</template></div>
    <table class="plain-table">
      <thead>
        <tr><th>资格品类</th><th class="c">计量</th><th class="r">申请量</th><th class="r">通过</th><th class="r">驳回</th><th class="r">在审</th><th class="r">通过率</th><th class="r">平均在审时长</th><th class="r">取得资格的厂家</th><th>驳回的主要原因</th></tr>
      </thead>
      <tbody>
        <tr v-for="r in rows" :key="r.categoryCode ?? r.name" :class="{ total: r.sum }">
          <td>{{ r.name }}</td>
          <td class="c"><span v-if="!r.sum" class="unit-pill" :class="{ ns: !r.steel }">{{ r.steel ? '吨位' : '数量' }}</span></td>
          <td class="r num">{{ fmt(r.applied) }}</td>
          <td class="r num">{{ fmt(r.passed) }}</td>
          <td class="r num">{{ fmt(r.rejected) }}</td>
          <td class="r num">{{ fmt(r.inReview) }}</td>
          <td class="r num">{{ passRate(r) }}</td>
          <td class="r num">{{ hours(r) }}</td>
          <td class="r num">{{ fmt(r.qualifiedMills) }}</td>
          <td class="small muted" :title="WAITING.rejectReasons">{{ NO_DATA }}</td>
        </tr>
        <tr v-if="rows.length" class="total" data-role="grand-total" :title="WAITING.grandTotal">
          <td>合计</td>
          <td class="c"></td>
          <td v-for="i in 7" :key="i" class="r num">{{ NO_DATA }}</td>
          <td class="small muted">{{ NO_DATA }}</td>
        </tr>
        <tr v-if="!rows.length">
          <td colspan="10" class="c muted">
            <template v-if="failed">统计没有取到，请稍后重试。<ElButton link type="primary" @click="load">重新加载</ElButton></template>
            <template v-else-if="loading">&nbsp;</template>
            <template v-else>暂无数据</template>
          </td>
        </tr>
      </tbody>
    </table>
    <div class="small muted mt8">“钢材小计”“非钢材小计”按申请份数去重后统计，所以不等于各品类之和。“取得资格的厂家”是现在资格有效、登记了这个大类的厂家数。{{ WAITING.rejectReasons }}；{{ WAITING.grandTotal }}。</div>
  </div>
</template>

<style scoped src="./qualification-review.css"></style>
