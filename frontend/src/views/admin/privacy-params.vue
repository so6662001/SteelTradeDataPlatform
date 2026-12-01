<script setup lang="ts">
/* PG-O11 防反推参数。原型见 docs/prototype/admin/privacy-params.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 五个页签：参数配置、待复核变更、变更历史、反推测试用例集、屏蔽率监控。
 * 参数修改走“提交 → 另一人复核 → 生效”（PRD 04 的 SM-26）；k 和最小回补批量可以“两项一起改”（一张变更单，接口里是连着的两条变更，
 * 列表里按 pair.pairId 折成一行）。能进这一页的是运营、安全审计员、超级管理员；运营只能看，
 * 按钮按接口给的 canSubmit、canApprove、canWithdraw、canCancel 显示，这只是体验，真正拦的是后端。
 *
 * 契约里现在没有的数据（反推用例集的用例数和执行结果、屏蔽率、入驻下游企业的家数）：区块照原型画出来，数据位写“—”，
 * 并在页面上说明等哪个任务（文字集中在 ./privacy-params/text.ts 的 WAITING）。原型右上角切换操作人的下拉是演示用的，不实现。 */
import { Bell, CircleCheck, Hide, Lock, QuestionFilled, Stamp, VideoPlay } from '@element-plus/icons-vue'
import { ElBadge, ElButton, ElIcon, ElMessage, ElMessageBox, ElTabPane, ElTabs, ElTooltip, vLoading } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import {
  approveParamChange,
  cancelParamChange,
  listDisclosureGranularity,
  listParamChanges,
  listParams,
  rejectParamChange,
  withdrawParamChange,
  type DisclosureGranularityList,
  type ParamChange,
  type ParamItem,
} from '@/api/sdp-biz-api'
import AppLayout from '@/components/AppLayout.vue'
import { roleNames } from '@/config/roles'
import { isApiError } from '@/request'
import { useSessionStore } from '@/session/store'
import EditDialog from './privacy-params/EditDialog.vue'
import HistoryTab from './privacy-params/HistoryTab.vue'
import MaskTab from './privacy-params/MaskTab.vue'
import { buildRows, foldChanges, isPageChange, noticeOfRow, type ChangeRow, type NoticeModel, type ParamRow } from './privacy-params/model'
import NoticeDialog from './privacy-params/NoticeDialog.vue'
import PairDialog from './privacy-params/PairDialog.vue'
import ParamsTab from './privacy-params/ParamsTab.vue'
import PendingTab from './privacy-params/PendingTab.vue'
import TestsTab from './privacy-params/TestsTab.vue'
import { BATCH_CODE, K_CODE, K_PRICE_CODE, NO_DATA, WAITING, dateText, today } from './privacy-params/text'

type TabName = 'params' | 'pending' | 'history' | 'tests' | 'mask'

/* 变更记录一次取 100 条；待复核的最多取这么多次（再多就不是页面能办完的量了） */
const CHANGE_PAGE = 100
const PENDING_MAX_PAGES = 5

const session = useSessionStore()
const tab = ref<TabName>('params')
const todayText = today()

// ---------------------------------------------------------------- 数据

const items = ref<ParamItem[]>([])
const revision = ref<number | null>(null)
const paramsLoading = ref(false)
const paramsFailed = ref(false)

async function loadParams(): Promise<void> {
  paramsLoading.value = true
  try {
    const list = await listParams()
    items.value = list.items
    revision.value = list.revision
    paramsFailed.value = false
  } catch {
    paramsFailed.value = true
  } finally {
    paramsLoading.value = false
  }
}

const granularity = ref<DisclosureGranularityList | null>(null)
const granularityNote = ref('')

async function loadGranularity(): Promise<void> {
  try {
    granularity.value = await listDisclosureGranularity({ silent: true })
    granularityNote.value = ''
  } catch (e) {
    granularity.value = null
    granularityNote.value = isApiError(e) && e.kind === 'forbidden' ? WAITING.granularityForbidden : WAITING.granularityFailed
  }
}

const pending = ref<ParamChange[]>([])
const pendingLoaded = ref(false)
const pendingNote = ref('')

async function loadPending(): Promise<void> {
  try {
    const all: ParamChange[] = []
    let cursor: string | undefined
    let pages = 0
    do {
      const page = await listParamChanges({ status: 'IN_REVIEW', cursor, pageSize: CHANGE_PAGE })
      all.push(...page.items.filter(isPageChange))
      cursor = page.nextCursor
      pages++
    } while (cursor && pages < PENDING_MAX_PAGES)
    pending.value = all
    pendingLoaded.value = true
    pendingNote.value = ''
  } catch {
    pending.value = []
    pendingLoaded.value = false
    pendingNote.value = '待复核的变更没有取到，请稍后重试'
  }
}

const history = ref<ParamChange[]>([])
const historyCursor = ref<string | undefined>(undefined)
const historyNote = ref('')
const historyLoadingMore = ref(false)

async function loadHistory(more = false): Promise<void> {
  if (more) historyLoadingMore.value = true
  try {
    const page = await listParamChanges({ cursor: more ? historyCursor.value : undefined, pageSize: CHANGE_PAGE })
    const rows = page.items.filter((c) => isPageChange(c) && c.status !== 'IN_REVIEW')
    history.value = more ? [...history.value, ...rows] : rows
    historyCursor.value = page.nextCursor
    historyNote.value = ''
  } catch {
    if (!more) {
      history.value = []
      historyCursor.value = undefined
      historyNote.value = '变更记录没有取到，请稍后重试'
    }
  } finally {
    historyLoadingMore.value = false
  }
}

async function reload(): Promise<void> {
  await Promise.all([loadParams(), loadPending(), loadHistory()])
}

onMounted(() => void Promise.all([reload(), loadGranularity()]))

const rows = computed(() => buildRows(items.value, granularity.value, history.value))
const pendingRows = computed(() => foldChanges(pending.value))
const historyRows = computed(() => foldChanges(history.value))
const offDefault = computed(() => rows.value.filter((r) => r.off).length)
const itemOf = (code: string): ParamItem | undefined => items.value.find((i) => i.code === code)
const valueOf = (code: string): string => itemOf(code)?.valueLabel ?? NO_DATA
const canSubmitPair = computed(() => !!itemOf(K_CODE)?.canSubmit && !!itemOf(BATCH_CODE)?.canSubmit)
const pendingCountText = computed(() => (pendingLoaded.value ? String(pendingRows.value.length) : NO_DATA))

// ---------------------------------------------------------------- 弹窗

const editOpen = ref(false)
const editRow = ref<ParamRow | null>(null)

function openEdit(row: ParamRow): void {
  editRow.value = row
  editOpen.value = true
}

const pairOpen = ref(false)

/** 两项里有一项有在途的变更时入口不可用（后端同样拦，3531） */
function openBoth(): void {
  const flights = [itemOf(K_CODE)?.inFlight, itemOf(BATCH_CODE)?.inFlight].filter((f) => !!f)
  if (flights.some((f) => f.status === 'IN_REVIEW')) {
    ElMessage({ message: 'k 或最小回补批量有变更待复核，复核完成后才能再提交', type: 'warning' })
    return
  }
  if (flights.length) {
    ElMessage({ message: 'k 或最小回补批量有变更已复核、待生效，生效或撤销以后才能再提交', type: 'warning' })
    return
  }
  pairOpen.value = true
}

const noticeOpen = ref(false)
const noticeModel = ref<NoticeModel | null>(null)

function previewNotice(model: NoticeModel): void {
  noticeModel.value = model
  noticeOpen.value = true
}

/** 页头的“参数变更公告预览”：看第一条待复核的；没有就看变更历史里最近的一条（原型的 openNotice(null)） */
function previewLatest(): void {
  const row = pendingRows.value[0] ?? historyRows.value.find((h) => h.from)
  if (!row) {
    ElMessage({ message: '暂无可预览的参数变更', type: 'info' })
    return
  }
  previewNotice(noticeOfRow(row))
}

function onSubmitted(pair: boolean): void {
  tab.value = 'pending'
  ElMessage({ message: pair ? '已提交一张变更单（两项一起改），等待另一位平台人员复核。提交人不能复核自己的申请。' : '已提交，等待另一位平台人员复核。提交人不能复核自己的申请。', type: 'success' })
  void reload()
}

// ---------------------------------------------------------------- 复核、驳回、撤回、生效前撤销

const busy = ref('')

/** 办一件事：办的时候这一行的按钮先不让再点；办完重新取数。后端不收时提示已经由请求层弹出来了 */
async function act(row: ChangeRow, run: () => Promise<unknown>, done: (result: unknown) => string): Promise<void> {
  busy.value = row.key
  try {
    const result = await run()
    ElMessage({ message: done(result), type: 'success' })
  } catch {
    /* 留在原处 */
  } finally {
    busy.value = ''
    await reload()
  }
}

const required = (what: string) => (v: string) => !!(v && v.trim()) || `请填写${what}`

async function approve(row: ChangeRow): Promise<void> {
  const c = row.change
  if (c.submittedByMe) {
    ElMessage({ message: '提交人不能复核自己的申请，须由另一位平台人员复核', type: 'info' })
    return
  }
  try {
    await ElMessageBox.confirm(`确认通过“${row.name}：${row.from} → ${row.to}”？${row.pair ? '两项同时生效。' : ''}通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。`, '复核参数变更', { type: 'warning', confirmButtonText: '确认通过', cancelButtonText: '取消' })
  } catch {
    return
  }
  await act(
    row,
    () => approveParamChange({ changeId: c.changeId }, {}),
    (result) => {
      const two = row.pair ? '两项' : ''
      if (c.effectiveMode === 'ON_APPROVAL') {
        /* 后端由生效任务在半分钟以内把它改成已生效；复核的这一刻可能还是待生效 */
        const effective = (result as { change?: ParamChange }).change?.status === 'EFFECTIVE'
        return `复核通过。${two}${effective ? '参数已更新' : '参数随即更新（生效任务在半分钟以内处理）'}，下一发布批次起适用。请回归反推测试用例集。`
      }
      return `复核通过。${two}将于 ${dateText(c.effectiveAt)}${row.pair ? ' 同时' : ''} 生效${c.announceDays > 0 ? '，系统按期向全部下游发送公告。' : '。'}请回归反推测试用例集。`
    },
  )
}

async function reject(row: ChangeRow): Promise<void> {
  let comment: string
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回意见（提交人可见，写入变更历史）', '驳回参数变更', { confirmButtonText: '确认驳回', cancelButtonText: '取消', inputPlaceholder: '驳回意见', inputValidator: required('驳回意见') })
    comment = value.trim()
  } catch {
    return
  }
  await act(row, () => rejectParamChange({ changeId: row.change.changeId }, { comment }), () => '已驳回，参数保持不变')
}

async function withdraw(row: ChangeRow): Promise<void> {
  await act(row, () => withdrawParamChange({ changeId: row.change.changeId }), () => '已撤回申请')
}

async function cancel(row: ChangeRow): Promise<void> {
  let reason: string
  try {
    const { value } = await ElMessageBox.prompt(`请填写撤销原因（写入变更历史）。撤销以后这条变更不再生效${row.pair ? '，两项一起撤销' : ''}，参数保持现行的取值。`, '生效前撤销', { confirmButtonText: '确认撤销', cancelButtonText: '取消', inputPlaceholder: '撤销原因', inputValidator: required('撤销原因') })
    reason = value.trim()
  } catch {
    return
  }
  await act(row, () => cancelParamChange({ changeId: row.change.changeId }, { reason }), () => '已撤销，参数保持不变')
}
</script>

<template>
  <AppLayout desc="面向上游的全部数据出口（看板、多维查询、导出、定时发送、拉取接口）都经过同一个聚合引擎，引擎按本页参数做披露判定。参数修改须经“提交 → 另一人复核 → 生效”，并在调整前通知全部下游企业。">
    <template #actions>
      <ElButton @click="previewLatest"><ElIcon><Bell /></ElIcon>参数变更公告预览</ElButton>
      <ElButton type="primary" disabled :title="WAITING.run"><ElIcon><VideoPlay /></ElIcon>执行全部用例</ElButton>
    </template>

    <div class="grid c4">
      <div class="stat">
        <div class="label">当前生效参数版本</div>
        <div class="value num">{{ revision === null ? NO_DATA : `V1.${revision}` }}</div>
        <div class="foot"><span>共 {{ rows.length }} 项参数</span><span v-if="offDefault">其中 <b style="color:#b26a00">{{ offDefault }}</b> 项偏离建议值</span><span v-else>全部等于建议默认值</span></div>
        <div class="ico"><ElIcon><Lock /></ElIcon></div>
      </div>
      <div class="stat" style="cursor:pointer" @click="tab = 'pending'">
        <div class="label">待复核变更</div>
        <div class="value num">{{ pendingCountText }}<span class="unit">项</span></div>
        <div class="foot"><span>提交人不能复核自己的申请</span></div>
        <div class="ico"><ElIcon><Stamp /></ElIcon></div>
      </div>
      <div class="stat" style="cursor:pointer" @click="tab = 'tests'">
        <div class="label">反推测试用例集</div>
        <div class="value num">{{ NO_DATA }} / {{ NO_DATA }}<span class="unit">通过</span></div>
        <div class="foot"><span>上次执行 {{ NO_DATA }}</span></div>
        <div class="ico"><ElIcon><CircleCheck /></ElIcon></div>
      </div>
      <div class="stat" style="cursor:pointer" @click="tab = 'mask'">
        <div class="label">全平台屏蔽率（近 30 日，量指标）<ElTooltip content="全部上游的查询命中单元格中，被屏蔽单元格所占比例。只统计单元格数，不涉及任何企业数值" placement="top"><ElIcon><QuestionFilled /></ElIcon></ElTooltip></div>
        <div class="value num">{{ NO_DATA }}<span class="unit">%</span></div>
        <div class="foot"><span>较上月 <b>{{ NO_DATA }}</b></span><span>最高：{{ NO_DATA }}</span></div>
        <div class="ico"><ElIcon><Hide /></ElIcon></div>
      </div>
    </div>
    <div class="small muted stat-note">{{ WAITING.stats }}</div>

    <div v-loading="paramsLoading && !items.length" class="card">
      <ElTabs v-model="tab">
        <ElTabPane label="参数配置" name="params">
          <div v-if="paramsFailed && !items.length" class="empty-block" data-role="params-failed">参数没有取到，请稍后重试。<ElButton link type="primary" @click="reload()">重新加载</ElButton></div>
          <ParamsTab v-else :rows="rows" :can-submit="canSubmitPair" :granularity="granularity" :granularity-note="granularityNote" @edit="openEdit" @both="openBoth" />
        </ElTabPane>

        <ElTabPane name="pending">
          <template #label>待复核变更<ElBadge v-if="pendingRows.length" :value="pendingRows.length" style="margin-left:6px" /></template>
          <PendingTab :rows="pendingRows" :note="pendingNote" :me="session.userName" :role="roleNames(session.roles)" :busy="busy" @notice="(row) => previewNotice(noticeOfRow(row))" @approve="approve" @reject="reject" @withdraw="withdraw" />
        </ElTabPane>

        <ElTabPane label="变更历史" name="history">
          <HistoryTab :rows="historyRows" :note="historyNote" :has-more="!!historyCursor" :loading-more="historyLoadingMore" :busy="busy" @more="loadHistory(true)" @cancel="cancel" />
        </ElTabPane>

        <ElTabPane label="反推测试用例集" name="tests">
          <TestsTab />
        </ElTabPane>

        <ElTabPane label="屏蔽率监控" name="mask" lazy>
          <MaskTab :k-price="valueOf(K_PRICE_CODE)" :k="valueOf(K_CODE)" />
        </ElTabPane>
      </ElTabs>
    </div>

    <EditDialog v-model="editOpen" :row="editRow" :items="items" :today="todayText" @submitted="onSubmitted(false)" @preview="previewNotice" @both="openBoth" />
    <PairDialog v-model="pairOpen" :items="items" :today="todayText" @submitted="onSubmitted(true)" @preview="previewNotice" />
    <NoticeDialog v-model="noticeOpen" :model="noticeModel" :today="todayText" />
  </AppLayout>
</template>

<style scoped src="./privacy-params/privacy-params.css"></style>
