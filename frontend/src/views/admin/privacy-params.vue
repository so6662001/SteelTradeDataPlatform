<script setup lang="ts">
/* PG-O11 防反推参数。原型见 docs/prototype/admin/privacy-params.html，页面规格见 docs/prd/07-page-specs.md。
 *
 * 六个页签：参数配置、待复核变更、待生效变更、变更历史、反推测试用例集、屏蔽率监控。
 * 参数修改走“提交 → 另一人复核 → 按生效时间生效”，生效前撤销走“申请撤销 → 申请人以外的另一人复核”（PRD 04 的 SM-26）；
 * k 可以和 k_价、最小回补批量“一起改”（一张变更单一个申请编号，接口里是连着的两条或三条变更，列表里按 pair.pairId 折成一行）。
 * 能进这一页的是运营、安全审计员、超级管理员；运营只读（页面顶上有一条说明，各处操作的位置写“只读”），
 * 按钮按接口给的 canSubmit、canApprove、canWithdraw、canCancel、canReviewCancel 显示，这只是体验，真正拦的是后端。
 * 别的角色路由就进不来（去 /403）；万一进来了而接口一项参数也不给，显示“没有权限”的卡片。
 *
 * 契约里现在没有的数据（反推用例集的用例数和执行结果、屏蔽率、入驻下游企业的家数）：区块照原型画出来，数据位写“—”，
 * 并在页面上说明等哪个任务（文字集中在 ./privacy-params/text.ts 的 WAITING）。原型右上角切换操作人的下拉是演示用的，不实现：
 * 当前操作人就是登录的人。 */
import { Bell, CircleCheck, Hide, Lock, QuestionFilled, Stamp, VideoPlay } from '@element-plus/icons-vue'
import { ElBadge, ElButton, ElIcon, ElMessage, ElMessageBox, ElTabPane, ElTabs, ElTooltip, vLoading } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import {
  approveParamChange,
  approveParamChangeCancel,
  listDisclosureGranularity,
  listParamChanges,
  listParams,
  rejectParamChange,
  rejectParamChangeCancel,
  withdrawParamChange,
  type DisclosureGranularityList,
  type ParamChange,
  type ParamChangeStatus,
  type ParamItem,
} from '@/api/sdp-biz-api'
import AppLayout from '@/components/AppLayout.vue'
import { roleNames } from '@/config/roles'
import { isApiError } from '@/request'
import { useSessionStore } from '@/session/store'
import EditDialog from './privacy-params/EditDialog.vue'
import HistoryTab from './privacy-params/HistoryTab.vue'
import MaskTab from './privacy-params/MaskTab.vue'
import { buildRows, busyMsg, busyNote, foldChanges, isPageChange, noticeOfRow, pastNoticeDate, type ChangeRow, type NoticeModel, type ParamRow } from './privacy-params/model'
import NoticeDialog from './privacy-params/NoticeDialog.vue'
import PairDialog from './privacy-params/PairDialog.vue'
import ParamsTab from './privacy-params/ParamsTab.vue'
import PendingTab from './privacy-params/PendingTab.vue'
import QueueTab from './privacy-params/QueueTab.vue'
import RevokeDialog from './privacy-params/RevokeDialog.vue'
import TestsTab from './privacy-params/TestsTab.vue'
import { BATCH_CODE, K_CODE, K_PRICE_CODE, NO_DATA, OPERATORS, WAITING, dateText, timeText, today } from './privacy-params/text'

type TabName = 'params' | 'pending' | 'queue' | 'history' | 'tests' | 'mask'

/* 变更记录一次取 100 条；待复核、待生效的最多取这么多次（再多就不是页面能办完的量了） */
const CHANGE_PAGE = 100
const PENDING_MAX_PAGES = 5

const session = useSessionStore()
const tab = ref<TabName>('params')
const todayText = today()
const me = computed(() => session.userName)
const role = computed(() => roleNames(session.roles))

// ---------------------------------------------------------------- 数据

const items = ref<ParamItem[]>([])
const revision = ref<number | null>(null)
const paramsLoading = ref(false)
const paramsFailed = ref(false)
const paramsLoaded = ref(false)

async function loadParams(): Promise<void> {
  paramsLoading.value = true
  try {
    const list = await listParams()
    items.value = list.items
    revision.value = list.revision
    paramsFailed.value = false
    paramsLoaded.value = true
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

/** 某种状态的变更全部取回来（一页一页取，最多 PENDING_MAX_PAGES 页），只留这一页管的 */
async function loadByStatus(status: ParamChangeStatus, keep: ParamChangeStatus[]): Promise<ParamChange[]> {
  const all: ParamChange[] = []
  let cursor: string | undefined
  let pages = 0
  do {
    const page = await listParamChanges({ status, cursor, pageSize: CHANGE_PAGE })
    all.push(...page.items.filter((c) => isPageChange(c) && keep.includes(c.status)))
    cursor = page.nextCursor
    pages++
  } while (cursor && pages < PENDING_MAX_PAGES)
  return all
}

const pending = ref<ParamChange[]>([])
const pendingLoaded = ref(false)
const pendingNote = ref('')

async function loadPending(): Promise<void> {
  try {
    pending.value = await loadByStatus('IN_REVIEW', ['IN_REVIEW'])
    pendingLoaded.value = true
    pendingNote.value = ''
  } catch {
    pending.value = []
    pendingLoaded.value = false
    pendingNote.value = '待复核的变更没有取到，请稍后重试'
  }
}

/* 已复核、还没到生效时间的：按“待生效”筛，接口把撤销待复核的也带出来（它们仍按原定时间生效） */
const queue = ref<ParamChange[]>([])
const queueNote = ref('')

async function loadQueue(): Promise<void> {
  try {
    queue.value = await loadByStatus('PENDING_EFFECTIVE', ['PENDING_EFFECTIVE', 'CANCEL_REVIEW'])
    queueNote.value = ''
  } catch {
    queue.value = []
    queueNote.value = '待生效的变更没有取到，请稍后重试'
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
  await Promise.all([loadParams(), loadPending(), loadQueue(), loadHistory()])
}

onMounted(() => void Promise.all([reload(), loadGranularity()]))

const rows = computed(() => buildRows(items.value, granularity.value, history.value))
const pendingRows = computed(() => foldChanges(pending.value))
const queueRows = computed(() => foldChanges(queue.value))
const historyRows = computed(() => foldChanges(history.value))
const offDefault = computed(() => rows.value.filter((r) => r.off).length)
const itemOf = (code: string): ParamItem | undefined => items.value.find((i) => i.code === code)
const valueOf = (code: string): string => itemOf(code)?.valueLabel ?? NO_DATA
/** 当前的人能不能操作防反推参数：接口说这一页的参数里有他能提交变更的（安全审计员、超级管理员） */
const canOp = computed(() => rows.value.some((r) => r.item?.canSubmit))
/** 接口一项本页的参数也没有给：没有防反推参数的权限 */
const noPerm = computed(() => paramsLoaded.value && !rows.value.some((r) => r.item))
const pendingCountText = computed(() => (pendingLoaded.value ? String(pendingRows.value.length) : NO_DATA))

// ---------------------------------------------------------------- 弹窗

const editOpen = ref(false)
const editRow = ref<ParamRow | null>(null)

const warn = (message: string, duration = 3000): void => void ElMessage({ message, type: 'warning', duration })

/** 这项参数有已复核、待生效的变更时不开弹窗，提示先做生效前撤销（原型的 openEdit） */
function openEdit(row: ParamRow): void {
  const busy = busyMsg(row.item)
  if (busy) {
    warn(busy, 6000)
    return
  }
  editRow.value = row
  editOpen.value = true
}

const pairOpen = ref(false)

/** k 有在途的变更，或者 k_价、最小回补批量都有在途的变更时，一起改提交不了，入口先拦住并说明（后端同样拦，3531） */
function openBoth(): void {
  const busy = busyMsg(itemOf(K_CODE))
  if (busy) {
    warn(busy, 6000)
    return
  }
  if (busyNote(itemOf(K_PRICE_CODE)) && busyNote(itemOf(BATCH_CODE))) {
    warn('k_价和最小回补批量都有变更在途，现在不能一起改。待复核的等复核完成；待生效的先到“待生效变更”做生效前撤销，已经申请撤销的等撤销复核通过', 6000)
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

/** 提交成功：count 是一起改的变更单上有几项；单项修改是 0 */
function onSubmitted(count: number): void {
  tab.value = 'pending'
  const wait = `等待另一位有这项权限的人（${OPERATORS}）复核。提交人不能复核自己的申请。`
  ElMessage({ message: count ? `已提交一张变更单（一起改，${count} 项），${wait}` : `已提交，${wait}`, type: 'success' })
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
    ElMessage({ message: `提交人不能复核自己的申请，须由另一位有这项权限的人（${OPERATORS}）复核`, type: 'info' })
    return
  }
  /* 复核时已经过了公告的发出时间的不让通过，只能驳回或撤回后重新提交，公告期不缩短（后端同样拦，3534）。
   * 按时刻比，不按日期比（业务方 2026-12-04 13:46 UTC，照后端）：发出日当天也算已过 */
  if (pastNoticeDate(row)) {
    warn(`这张变更单的公告发出时间（${timeText(c.announcePlannedAt)}，生效日 0 点减提前的 ${c.announceDays} 天）已经过了，现在是 ${timeText(new Date().toISOString())}，不能复核通过。按时刻比，发出日当天也算已过。只能驳回，或由提交人撤回后重新提交；公告期不缩短`, 8000)
    return
  }
  const n = row.items.length
  try {
    await ElMessageBox.confirm(`确认通过“${row.name}：${row.from} → ${row.to}”？${row.pair ? `${n} 项同时生效。` : ''}通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。`, '复核参数变更', { type: 'warning', confirmButtonText: '确认通过', cancelButtonText: '取消' })
  } catch {
    return
  }
  await act(
    row,
    () => approveParamChange({ changeId: c.changeId }, {}),
    (result) => {
      const head = `复核通过。${row.pair ? `${n} 项` : ''}`
      if (c.effectiveMode === 'ON_APPROVAL') {
        /* 后端由生效任务在半分钟以内把它改成已生效；复核的这一刻可能还是待生效 */
        const effective = (result as { change?: ParamChange }).change?.status === 'EFFECTIVE'
        return `${head}${effective ? '参数已更新' : '参数随即更新（生效任务在半分钟以内处理）'}，下一发布批次起适用。请回归反推测试用例集。`
      }
      return `${head}将于 ${dateText(c.effectiveAt)}${row.pair ? ' 同时生效' : ' 生效'}${row.notice ? '，系统按期向全部下游发送公告。' : '；不提前公告，生效时通知全部下游。'}生效前这${row.pair ? '几项' : '项'}参数不能再提交新变更，要改先做生效前撤销。请回归反推测试用例集。`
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

// ---------------------------------------------------------------- 生效前撤销：申请、复核通过、驳回

const revokeOpen = ref(false)
const revokeRow = ref<ChangeRow | null>(null)

function openRevoke(row: ChangeRow): void {
  revokeRow.value = row
  revokeOpen.value = true
}

function onRevokeSubmitted(): void {
  tab.value = 'queue'
  ElMessage({ message: `已提交撤销申请，等待另一位有这项权限的人（${OPERATORS}）复核。复核通过前，原变更仍按原定时间生效；到了生效时间还没复核的，这张撤销申请自动关闭并记入审计。`, type: 'success' })
  void reload()
}

/** 公告发出了没有，撤销以后通知不通知下游：两处提示用同一句 */
const afterRevoke = (row: ChangeRow, will: boolean): string => (row.noticeSent ? `公告已经发出，系统${will ? '将' : ''}通知全部下游原公告作废。` : '这张变更单没发过公告，不通知下游。')

async function approveRevoke(row: ChangeRow): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认撤销“${row.no} ${row.name}”？${row.pair ? `这是一张一起改的变更单，${row.items.length} 项一起撤销。` : ''}撤销后参数保持现行值。${afterRevoke(row, true)}`, '复核生效前撤销', { type: 'warning', confirmButtonText: '确认撤销', cancelButtonText: '取消' })
  } catch {
    return
  }
  await act(
    row,
    () => approveParamChangeCancel({ changeId: row.change.changeId }, {}),
    () => `撤销已复核通过。${row.no}${row.pair ? ' 整单' : ' '}不再生效，参数保持现行值，可以重新提交变更。${afterRevoke(row, false)}`,
  )
}

async function rejectRevoke(row: ChangeRow): Promise<void> {
  let comment: string
  try {
    const { value } = await ElMessageBox.prompt('请填写驳回意见（申请撤销的人可见）', '驳回撤销申请', { confirmButtonText: '确认驳回', cancelButtonText: '取消', inputPlaceholder: '驳回意见', inputValidator: required('驳回意见') })
    comment = value.trim()
  } catch {
    return
  }
  await act(row, () => rejectParamChangeCancel({ changeId: row.change.changeId }, { comment }), () => '已驳回撤销申请，变更回到待生效，仍按原定时间生效；可以再次申请撤销')
}
</script>

<template>
  <AppLayout desc="面向上游的全部数据出口（看板、多维查询、导出、定时发送、拉取接口）都经过同一个聚合引擎，引擎按本页参数做披露判定。参数修改须经“提交 → 另一人复核 → 生效”，并在调整前通知全部下游企业。">
    <template #actions>
      <ElButton :disabled="noPerm" @click="previewLatest"><ElIcon><Bell /></ElIcon>参数变更公告预览</ElButton>
      <ElButton type="primary" disabled :title="WAITING.run"><ElIcon><VideoPlay /></ElIcon>执行全部用例</ElButton>
    </template>

    <!-- 权限按 PRD 01 第 3.4 节“平台运营后台”一表的“防反推参数”一行：安全审计员、超级管理员可操作；“运营”只读；其余角色没有权限 -->
    <div v-if="noPerm" class="card" style="padding:56px 24px;text-align:center" data-role="no-perm">
      <ElIcon style="font-size:44px;color:#c0c7d1"><Lock /></ElIcon>
      <div style="font-size:16px;color:#1f2d3d;margin-top:12px"><b>{{ me }}（{{ role }}）没有防反推参数的权限</b></div>
      <div class="small muted mt8">防反推参数只有<b>安全审计员</b>和<b>超级管理员</b>能改，“运营”只读，其余角色没有权限。</div>
    </div>
    <template v-else>
      <div v-if="paramsLoaded && !canOp" class="tip-box orange small mb12" data-role="readonly">
        <b>只读</b>　当前操作人 {{ me }}（{{ role }}）对防反推参数只读：能看参数、变更单、公告预览和用例结果，<b>不能提交参数变更、不能复核、不能发起或复核生效前撤销</b>，也不能执行用例。
        防反推参数只有<b>安全审计员</b>和<b>超级管理员</b>能改，提交和复核须是其中不同的两个人。
      </div>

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
          <div class="foot"><span>提交人不能复核自己的申请</span><span v-if="queueRows.length" style="cursor:pointer" data-role="queue-count" @click.stop="tab = 'queue'">另有 <b style="color:#b26a00">{{ queueRows.length }}</b> 张待生效</span></div>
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
            <ParamsTab v-else :rows="rows" :can-submit="canOp" :granularity="granularity" :granularity-note="granularityNote" @edit="openEdit" @both="openBoth" @queue="tab = 'queue'" />
          </ElTabPane>

          <ElTabPane name="pending">
            <template #label>待复核变更<ElBadge v-if="pendingRows.length" :value="pendingRows.length" style="margin-left:6px" /></template>
            <PendingTab :rows="pendingRows" :note="pendingNote" :me="me" :role="role" :can-op="canOp" :busy="busy" @notice="(row) => previewNotice(noticeOfRow(row))" @approve="approve" @reject="reject" @withdraw="withdraw" />
          </ElTabPane>

          <ElTabPane name="queue">
            <template #label>待生效变更<ElBadge v-if="queueRows.length" :value="queueRows.length" type="warning" style="margin-left:6px" /></template>
            <QueueTab :rows="queueRows" :note="queueNote" :me="me" :role="role" :can-op="canOp" :busy="busy" @revoke="openRevoke" @approve-revoke="approveRevoke" @reject-revoke="rejectRevoke" />
          </ElTabPane>

          <ElTabPane label="变更历史" name="history">
            <HistoryTab :rows="historyRows" :note="historyNote" :has-more="!!historyCursor" :loading-more="historyLoadingMore" @more="loadHistory(true)" />
          </ElTabPane>

          <ElTabPane label="反推测试用例集" name="tests">
            <TestsTab />
          </ElTabPane>

          <ElTabPane label="屏蔽率监控" name="mask" lazy>
            <MaskTab :k-price="valueOf(K_PRICE_CODE)" :k="valueOf(K_CODE)" />
          </ElTabPane>
        </ElTabs>
      </div>
    </template>

    <EditDialog v-model="editOpen" :row="editRow" :items="items" :today="todayText" @submitted="onSubmitted(0)" @preview="previewNotice" @both="openBoth" />
    <PairDialog v-model="pairOpen" :items="items" :today="todayText" @submitted="onSubmitted" @preview="previewNotice" />
    <RevokeDialog v-model="revokeOpen" :row="revokeRow" @submitted="onRevokeSubmitted" />
    <NoticeDialog v-model="noticeOpen" :model="noticeModel" :today="todayText" />
  </AppLayout>
</template>

<style scoped src="./privacy-params/privacy-params.css"></style>
