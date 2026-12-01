<script setup lang="ts">
/* 归一回补批次（MD-42、PV-134）：下一个回补生效日、回补生效周期、最小回补批量，本批待回补项，历次批次的执行结果。
 * 都是只读接口；批次由调度任务执行。这里没有手工提前回补、单项强制回补的入口（规则就是没有，不是没做）。
 * 回补生效周期和最小回补批量是防反推参数，在“防反推参数”页调整，这里不能改。 */
import { ElButton, ElTag, vLoading } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { listNormBackfillBatches, listNormBackfillItems, type NormBackfillBatch, type NormBackfillItem } from '@/api/sdp-biz-api'
import { fmt } from '@/utils/format'
import { FREQUENCY_TEXT, batchTag, minBatchNote } from './norm'
import { useMasterCategory } from './store'
import { timeText } from './text'

const store = useMasterCategory()

/** 一次取多少：待回补项、历次批次各一页 */
const PAGE = 100
const RUNS = 20

const state = ref<'loading' | 'failed' | 'ok'>('loading')
/** 本批待回补项 */
const items = ref<NormBackfillItem[]>([])
const itemsMore = ref(false)
/** 历次批次（执行过的、正在执行的）和它们各自的回补项 */
const runs = ref<{ batch: NormBackfillBatch; items: NormBackfillItem[] }[]>([])
const runsMore = ref(false)
let seq = 0

const overview = computed(() => store.backfill.value)

async function load(): Promise<void> {
  const mine = ++seq
  state.value = 'loading'
  try {
    await store.loadBackfill()
    const now = store.backfill.value
    if (mine !== seq) return
    if (!now) throw new Error('回补总览没有取到')
    const [current, batches] = await Promise.all([
      now.batch ? listNormBackfillItems({ batchId: now.batch.batchId, pageSize: PAGE }, { silent: true }) : Promise.resolve({ items: [], nextCursor: null }),
      listNormBackfillBatches({ pageSize: RUNS }, { silent: true }),
    ])
    const past = batches.items.filter((b) => b.status !== 'pending')
    const pastItems = await Promise.all(past.map((b) => listNormBackfillItems({ batchId: b.batchId, pageSize: PAGE }, { silent: true })))
    if (mine !== seq) return
    items.value = current.items
    itemsMore.value = current.nextCursor !== null
    runs.value = past.map((batch, i) => ({ batch, items: pastItems[i].items }))
    runsMore.value = batches.nextCursor !== null
    state.value = 'ok'
  } catch {
    if (mine === seq) state.value = 'failed'
  }
}

onMounted(() => void load())
</script>

<template>
  <div data-block="backfill">
    <div id="backfill" class="card-title" style="margin:24px 0 8px"><span>归一回补批次<small>规格归一引起的历史回补按周期集中生效，一个历史格子涉及的企业数达到最小回补批量才回补</small></span></div>
    <div class="tip-box blue small mb12">待归一写法经处理、标准规格清单新增规格、公称口径与外径对照表新增写法，复核通过后<b>不立即回补历史</b>。生效日及以后的业务日期按新规则归一，不设条件；生效日之前的历史数据列在这里，到回补生效日由调度任务统一判定。判定逐个历史格子做（最细的披露成员 × 品名以下可组合的最细地区 × 一个整周期）：本次待回补的数据涉及的企业数不少于最小回补批量，并且这部分数据整体满足优势度门槛的才回补；没达到的不回补，继续不参与聚合，留到下一批与新累计的数据一起重新判定。<b>这里没有手工提前回补、单项强制回补的入口。</b>队列和批次只在运营后台可见。</div>

    <div v-if="state === 'failed'" class="empty-block" data-role="backfill-failed">加载失败　<ElButton link type="primary" @click="load">重试</ElButton></div>
    <div v-else-if="state === 'loading' || !overview" v-loading="true" class="empty-block">&nbsp;</div>
    <template v-else>
      <div class="grid c3" style="margin-bottom:12px" data-role="bf-stats">
        <div class="bf-stat"><span>下一个回补生效日</span><b class="num">{{ overview.nextEffectiveDate }}</b><i>调度任务在当日的聚合窗口内统一执行</i></div>
        <div class="bf-stat"><span>回补生效周期</span><b>{{ FREQUENCY_TEXT[overview.frequency].text }}</b><i>生效日取{{ FREQUENCY_TEXT[overview.frequency].dayText }}，是整周期的首日，一个整周期不会前一半按旧规则、后一半按新规则</i></div>
        <div class="bf-stat"><span>最小回补批量</span><b><span class="num">{{ overview.minBackfillBatch }}</span> 家</b><i>{{ minBatchNote(overview.minBackfillBatch, overview.k) }}</i></div>
      </div>
      <div class="small muted" style="margin:-4px 0 12px" data-role="bf-params">回补生效周期和最小回补批量是防反推参数，在<RouterLink v-if="store.canOpen('privacy-params')" to="/admin/privacy-params">防反推参数</RouterLink><span v-else title="当前角色不能进入“防反推参数”">防反推参数</span>里调整，须双人复核并在生效前公告；这里不能修改。</div>

      <div class="small" style="margin:0 0 6px" data-role="bf-items-title"><b>本批待回补项</b>（回补生效日 {{ overview.nextEffectiveDate }}，共 {{ overview.itemCount }} 项）</div>
      <table class="plain-table" data-table="bf-items">
        <thead><tr><th style="width:96px">品名</th><th>规格写法或清单变更</th><th style="width:96px">去向的规格</th><th style="width:76px" class="r">涉及企业</th><th style="width:86px" class="r">涉及行数</th><th style="width:132px">处理人 / 复核人</th><th style="width:230px">状态</th></tr></thead>
        <tbody>
          <tr v-for="x in items" :key="x.itemId">
            <td>{{ x.productName }}</td><td>{{ x.changeText }}<div class="small muted">复核通过 {{ timeText(x.reviewedAt) }}</div></td><td><b class="code">{{ x.targetSpec ?? '—' }}</b></td>
            <td class="r"><template v-if="x.enterpriseCount != null"><span class="num">{{ x.enterpriseCount }}</span> 家</template><span v-else class="muted small">执行时统计</span></td>
            <td class="r"><span v-if="x.rowCount != null" class="num">{{ fmt(x.rowCount) }}</span><span v-else class="muted small">执行时统计</span></td>
            <td class="small">{{ x.handlerName }} / {{ x.reviewerName }}</td>
            <td class="small"><ElTag size="small" :type="x.carriedFromBatchId ? 'warning' : 'info'" effect="plain">{{ x.carriedFromBatchId ? '上一批未达到，本批重新判定' : '待回补生效日判定' }}</ElTag><div v-if="x.carriedFromBatchId && x.missNote" class="muted" style="margin-top:2px">{{ x.missNote }}</div></td>
          </tr>
          <tr v-if="!items.length"><td colspan="7" class="muted small" style="text-align:center">本批暂无待回补项</td></tr>
        </tbody>
      </table>
      <div v-if="itemsMore" class="small muted mt8" data-role="bf-items-more">这里只列出前 {{ PAGE }} 项。</div>
      <div class="small muted mt8">“涉及企业”是这项变更在全部历史数据里涉及的企业数，只用于运营排查；能不能回补要到回补生效日逐个历史格子判定，这里的数达到 {{ overview.minBackfillBatch }} 家不代表每个格子都能回补。一种写法改归另一个公称口径的，移出和移入两边的格子都达到才回补。</div>

      <div class="small" style="margin:18px 0 6px"><b>历次批次的执行结果</b>（由调度任务执行，逐项记录，写入审计日志）</div>
      <table class="plain-table" data-table="bf-runs">
        <thead><tr><th style="width:96px">品名</th><th style="width:250px">规格写法或清单变更</th><th style="width:76px">去向</th><th>回补了哪些周期和地区</th><th>没有达到条件的</th></tr></thead>
        <tbody>
          <template v-for="r in runs" :key="r.batch.batchId">
            <tr class="bf-run">
              <td colspan="5"><b class="num">{{ r.batch.effectiveDate }}</b> 批次<ElTag size="small" :type="batchTag(r.batch.status).type" effect="light" style="margin:0 8px">{{ batchTag(r.batch.status).text }}</ElTag><span class="small">{{ r.batch.note }}</span></td>
            </tr>
            <tr v-for="x in r.items" :key="x.itemId">
              <td>{{ x.productName }}</td><td>{{ x.changeText }}</td><td><b class="code">{{ x.targetSpec ?? '—' }}</b></td>
              <td class="small">{{ x.doneNote ?? '—' }}</td><td class="small" :style="x.missNote ? '' : 'color:#8a94a3'">{{ x.missNote ?? '无' }}</td>
            </tr>
          </template>
          <tr v-if="!runs.length"><td colspan="5" class="muted small" style="text-align:center">还没有执行过的批次</td></tr>
        </tbody>
      </table>
      <div v-if="runsMore" class="small muted mt8" data-role="bf-runs-more">这里只列出最近 {{ RUNS }} 个批次。</div>
      <div class="small muted mt8">回补完成后重算受影响的预聚合并做发布前检查：归一回补前后同一个格子的差，要么是零，要么满足最小回补批量和优势度。检查不通过的整批不发布，保持回补前的结果并告警。回补生效后通知受影响的下游经销企业，并更新厂家端说明里的回补生效日；厂家端不显示涉及的企业数、规格写法和具体的格子。</div>
    </template>
  </div>
</template>

<style scoped src="./master-category.css"></style>
