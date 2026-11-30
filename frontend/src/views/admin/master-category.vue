<script setup lang="ts">
/* PG-O07 全品类主数据工作台。原型见 docs/prototype/admin/master-category.html，页面规格见 docs/prd/07-page-specs.md。
 * 这个页面分两个任务做：这里是 T-M1-13 的部分——标题区、指标卡、全品类总览、统计维度模板、品名归属与计量单位、
 * 分段字典、大类变更、品类受理范围、主数据维护（材质、规格段方案、兼容性规则等）、生产厂家与品牌、变更日志。
 * 标准取值表、品名披露粒度、规格归一和归一回补批次、草稿与待复核的变更、待映射队列归 T-M1-14，这里留位置和一句说明。
 * 数据都取只读接口；改动要走“保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效”（MD-29），
 * 那一套接口（T-M1-05）还没有：编辑的按钮、弹窗和表单照原型做，做到提交那一步为止并说明在等什么。
 * 主数据管理员和超级管理员可以改，运营专员只读（PRD 01 第 3.4 节）。 */
import { Download, Promotion } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElMessage } from 'element-plus'
import { computed, onMounted, provide, ref } from 'vue'
import { listMaterialGrades } from '@/api/sdp-biz-api'
import AppLayout from '@/components/AppLayout.vue'
import { openOp } from '@/components/op-dialog'
import StatCard from '@/components/StatCard.vue'
import { fmt } from '@/utils/format'
import BrandCard from './master-category/BrandCard.vue'
import CategoryChangeCard from './master-category/CategoryChangeCard.vue'
import CategoryChangeDialog from './master-category/CategoryChangeDialog.vue'
import DepthDialog from './master-category/DepthDialog.vue'
import DimCard from './master-category/DimCard.vue'
import EditorDialog from './master-category/EditorDialog.vue'
import GrainDialog from './master-category/GrainDialog.vue'
import LogCard from './master-category/LogCard.vue'
import MaintainCard from './master-category/MaintainCard.vue'
import NewProductDialog from './master-category/NewProductDialog.vue'
import OverviewCard from './master-category/OverviewCard.vue'
import ScopeCard from './master-category/ScopeCard.vue'
import ScopeDialog from './master-category/ScopeDialog.vue'
import SplitDialog from './master-category/SplitDialog.vue'
import { MASTER_CATEGORY_KEY, createMasterCategoryStore } from './master-category/store'
import { NO_DATA, WAITING, cardValue, percentText } from './master-category/text'

const store = createMasterCategoryStore()
provide(MASTER_CATEGORY_KEY, store)

/* ---- 指标卡 ---- */

/** 牌号的个数要把牌号一页一页取完才知道；最多取这么多页，再多就写“N+” */
const GRADE_PAGES = 10
const GRADE_PAGE_SIZE = 100

const gradeCount = ref<{ n: number; more: boolean } | null>(null)

async function loadGradeCount(): Promise<void> {
  gradeCount.value = null
  try {
    let n = 0
    let cursor: string | undefined
    for (let i = 0; i < GRADE_PAGES; i++) {
      const page = await listMaterialGrades({ cursor, pageSize: GRADE_PAGE_SIZE }, { silent: true })
      n += page.items.length
      if (page.nextCursor === null) {
        gradeCount.value = { n, more: false }
        return
      }
      cursor = page.nextCursor
    }
    gradeCount.value = { n, more: true }
  } catch {
    /* 这个数取不到就写“—”，不挡页面上别的东西 */
  }
}

const backlogTotal = computed(() => {
  const known = store.categories.value.filter((c) => c.mappingBacklog !== null)
  return known.length ? known.reduce((sum, c) => sum + (c.mappingBacklog as number), 0) : null
})

const steelCount = computed(() => store.categories.value.filter((c) => c.steel).length)

const productCount = computed(() => (store.categories.value.length ? store.categories.value.reduce((sum, c) => sum + c.products.filter((p) => !p.longTail).length, 0) : null))

const topOther = computed(() => {
  const known = store.categories.value.filter((c) => c.otherShare !== null)
  return known.length ? known.reduce((a, b) => ((b.otherShare as number) > (a.otherShare as number) ? b : a)) : null
})

/* ---- 标题区 ---- */

function publishDict(): void {
  openOp({
    title: '发布字典版本',
    okText: '发布并下发',
    width: '640px',
    info: [
      ['当前已发布', NO_DATA],
      ['本次包含', NO_DATA],
      ['不包含', NO_DATA],
    ],
    fields: [
      { k: 'ver', label: '版本号', type: 'text', required: true },
      { k: 'when', label: '下发时间', type: 'radio', options: [{ value: 'now', label: '立即下发' }, { value: 'date', label: '指定日期 00:00' }], value: 'now' },
      { k: 'date', label: '日期', type: 'date', required: true, show: (f) => f.when === 'date' },
      { k: 'note', label: '版本说明', type: 'textarea', rows: 3, required: true, placeholder: '写给接口对接员看的变更摘要' },
      { k: 'notify', label: '通知', type: 'checks', options: ['下游企业的接口对接员', '上游厂家的企业管理员', '运营内部'], value: ['下游企业的接口对接员', '运营内部'] },
    ],
    tip: `发布后 ERP 端可通过字典接口比对版本并拉取增量。发布不改变已生效的规则，只是把字典内容打成一个版本下发。${WAITING.dict}，现在点“发布并下发”不会发布。`,
    tipType: 'orange',
    onOk: () => {
      ElMessage.warning(`${WAITING.dict}，没有发布`)
      return false
    },
  })
}

function toQueue(): void {
  document.getElementById('queue')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

onMounted(() => {
  void store.load()
  void loadGradeCount()
})
</script>

<template>
  <AppLayout desc="全品类接入、分级标准化：各大类的标准化深度决定该品类可聚合和可下钻的层级；披露粒度按品类单独配置。这里维护品类树、牌号与别名库、规格模板、兼容性规则、计量换算，并处理待映射队列。">
    <template #actions>
      <span class="small muted" style="margin-right:4px" :title="WAITING.dict">已发布 <b class="num" style="color:#1f2d3d">{{ NO_DATA }}</b></span>
      <ElButton disabled :title="WAITING.dict"><ElIcon><Download /></ElIcon>导出字典</ElButton>
      <ElButton v-if="store.canEdit.value" type="primary" @click="publishDict"><ElIcon><Promotion /></ElIcon>发布字典版本</ElButton>
    </template>

    <div class="grid c5" data-block="stats">
      <StatCard label="标准品类映射率" value="" :d="1" unit="%" icon="Files" tip="能映射到平台标准品名的入库行数占比（全品类加权）"><span>较上周 <b>{{ NO_DATA }}</b></span></StatCard>
      <StatCard label="待映射积压" :value="cardValue(backlogTotal)" unit="项" icon="List" tip="无法自动映射、待平台或企业确认的原始值；未映射数据不参与聚合"><span>高置信度可批量确认 <b>{{ NO_DATA }}</b></span></StatCard>
      <StatCard label="达到上线门槛的大类" value="" :unit="`/ ${steelCount || NO_DATA} 个`" icon="CircleCheck" tip="按品类设标准映射率门槛；未达标的品类只开放到品名级"><span>门槛为<b>示例参数</b>，待业务方确定</span></StatCard>
      <StatCard label="字典规模：标准品名" :value="cardValue(productCount)" unit="个" icon="Collection"><span>牌号 <b>{{ gradeCount ? fmt(gradeCount.n) + (gradeCount.more ? '+' : '') : NO_DATA }}</b></span><span>别名 <b>{{ NO_DATA }}</b></span><span>规格段方案 <b>{{ NO_DATA }}</b> 套</span></StatCard>
      <StatCard label="长尾归口“其他品名”占比" value="" :d="1" unit="%" icon="Box" tip="各大类“其他品名”归口项的入库行数占比（全品类加权）。归口项参与大类级聚合，不开放下钻"><span>最高：<template v-if="topOther">{{ topOther.name }} <b>{{ percentText(topOther.otherShare) }}</b></template><b v-else>{{ NO_DATA }}</b></span></StatCard>
    </div>
    <div class="small muted stat-note" data-role="wait-note">{{ WAITING.stats }}{{ WAITING.dict }}。</div>

    <OverviewCard @queue="toQueue" />
    <DimCard />
    <CategoryChangeCard />

    <div class="grid c2">
      <ScopeCard />
      <div id="pend" class="card" data-block="pend">
        <div class="card-title"><span>草稿与待复核的变更<small>保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效；提交前可修改和放弃，复核前可撤回</small></span></div>
        <div class="tip-box blue small" style="margin-top:0" data-role="waiting-pend">{{ WAITING.pending }}</div>
      </div>
    </div>

    <MaintainCard />
    <BrandCard />

    <div id="queue" class="card" data-block="queue">
      <div class="card-title"><span>待映射队列<small>按大类分组；待映射数据不参与聚合，确认后写入别名库并自动回补</small></span></div>
      <div class="tip-box blue small" style="margin-top:0" data-role="waiting-queue">{{ WAITING.queue }}</div>
    </div>

    <LogCard />

    <EditorDialog />
    <GrainDialog />
    <DepthDialog />
    <SplitDialog />
    <NewProductDialog />
    <ScopeDialog />
    <CategoryChangeDialog />
  </AppLayout>
</template>

<style scoped>
/* 指标卡下面那一行说明（原型没有）：说明哪些数现在没有接口 */
.stat-note { margin: -4px 0 12px; line-height: 1.7; }
</style>
