/* 运营后台“全品类主数据工作台”里主数据变更流程和归一回补批次的 mock（15 个操作）。
 *
 * 示例数据是原型页面 docs/prototype/admin/master-category.html 用的那些：
 * - 回补生效周期、下一个回补生效日、最小回补批量取自原型的 mock.js（M.BACKFILL），k 取自 app.js（STP.PV.k），用 proto() 取，不抄。
 * - 本批待回补项（页面脚本里的 bfItems）、历次批次的执行结果（bfRuns）、变更单号的样子（MDC-1124-002）写在那个页面自己的脚本里，
 *   不在 mock.js 里；读原型文件只许经过 src/mock/prototype.ts，所以这几样是照页面的脚本转写在下面的（PROTO_ 开头的常量）。
 *   原型那一页改了，这里要跟着改。
 *
 * 和后端现在的行为对齐的地方：
 * - 状态和转换照 SM-25：草稿、影响评估、待复核、待生效、已生效、已驳回、已撤回；不在状态图里的操作报 3802；
 *   只有起草人能改、评估、提交、撤回、退回草稿（3804）；提交人不能复核自己的变更（3805）；改草稿要带修订号（3803）。
 * - 待生效的变更到生效日期由后端的定时任务生效，没有接口；mock 里它们一直是待生效。
 * - 原型那张“待复核”表里唯一的一条是披露粒度的调整（MDC-1124-002），那是披露参数的事，不走这里的变更单；
 *   这里的待复核示例是原型“新增方矩管标准规格”那个弹窗提交以后的样子，单号接着原型的往下排。后端的单号是“MDC-年月日-三位序号”。
 * - 原型的待回补项上“涉及企业”“涉及行数”是示例数；后端在批次执行以前不统计（给 null，页面显示“执行时统计”），
 *   这里照原型给出数来，页面两种都要能显示。
 * - 影响评估在后端是把操作试做一遍得出来的；这里只按操作的种类给出同样形状的内容，不做真的校验
 *   （只有“操作内容是空的”“大类变更没勾已核对”“生效日期早于今天或没留出公示期”这几样会拒绝）。
 * - 没有“提前回补”“单项强制回补”的操作（MD-42）。 */
import type {
  MasterChangeDetail,
  MasterChangeHistoryTreatment,
  MasterChangeImpact,
  MasterChangeObject,
  MasterChangeOp,
  MasterChangeOpKind,
  MasterChangePage,
  MasterChangeStatus,
  MasterChangeSummary,
  NormBackfillBatch,
  NormBackfillItem,
  NormBackfillOverview,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { mockSessionOf } from './session'

interface ProtoBackfill {
  cycle: string
  next: string
  minBatch: number
  history: string[]
}

/* ---- 以下到 PROTO_RUNS 为止，照原型页面的脚本转写 ---- */

interface ProtoItem {
  prod: string
  chg: string
  to: string
  ents: number
  rows: number
  by: string
  rev: string
  at: string
  carry: string
}

/** 页面脚本里的 bfItems：本批待回补项 */
const PROTO_ITEMS: ProtoItem[] = [
  { prod: '焊管', chg: '公称口径与外径对照表新增外径写法 60.3（归 DN50）', to: 'DN50', ents: 14, rows: 2380, by: '林若彤', rev: '赵启明', at: '2026-11-23 10:26', carry: '' },
  { prod: '方矩管', chg: '写法 75*75 新增为标准规格', to: '75*75', ents: 11, rows: 1642, by: '赵启明', rev: '林若彤', at: '2026-11-23 15:40', carry: '' },
  { prod: '镀锌管', chg: '俗称“1.2 寸”登记到 DN32', to: 'DN32', ents: 5, rows: 318, by: '林若彤', rev: '赵启明', at: '2026-11-24 09:12', carry: '' },
  { prod: '焊管', chg: '写法 42*3.25 确认按外径处理（只对 2 家企业）', to: 'DN32', ents: 2, rows: 96, by: '林若彤', rev: '赵启明', at: '2026-10-22 14:05', carry: '2026-11-01、2026-11-11、2026-11-21 三个批次所有历史格子都没有达到条件' },
]

interface ProtoRun {
  date: string
  ok: boolean
  note: string
  items: { prod: string; chg: string; to: string; done: string; miss: string }[]
}

/** 页面脚本里的 bfRuns：历次批次的执行结果 */
const PROTO_RUNS: ProtoRun[] = [
  {
    date: '2026-11-21', ok: true, note: '02:10 执行，02:41 完成；2 项中 1 项部分回补、1 项未回补；发布前检查通过；已通知受影响的下游经销企业 16 家',
    items: [
      { prod: '焊管', chg: '公称口径与外径对照表新增外径写法 48.3（归 DN40）', to: 'DN40', done: '2026-05 上旬至 2026-11 中旬共 20 个整旬：全国各旬；河北、山东、江苏、天津 4 省各旬；广东、浙江 2026-08 上旬至 2026-11 中旬', miss: '其余 9 个省，以及广东、浙江 2026-05 上旬至 2026-07 下旬：格子涉及的企业数不足，这些省的行在全国也不计入，留到下一批' },
      { prod: '焊管', chg: '写法 42*3.25 确认按外径处理（只对 2 家企业）', to: 'DN32', done: '无（生效日及以后的数据已按新规则归入）', miss: '全部历史格子：涉及的企业数不足，留到下一批' },
    ],
  },
  {
    date: '2026-11-11', ok: true, note: '02:10 执行，02:29 完成；2 项中 1 项全部回补、1 项未回补；发布前检查通过；已通知受影响的下游经销企业 23 家',
    items: [
      { prod: '热镀锌方矩管', chg: '写法 100*100 新增为标准规格', to: '100*100', done: '2026-05 上旬至 2026-11 上旬共 19 个整旬：全国和有货的 7 个省各旬', miss: '无' },
      { prod: '焊管', chg: '写法 42*3.25 确认按外径处理（只对 2 家企业）', to: 'DN32', done: '无', miss: '全部历史格子：涉及的企业数不足，留到下一批' },
    ],
  },
  {
    date: '2026-11-01', ok: true, note: '02:10 执行，02:36 完成；2 项：重新判定上一批未发布的 1 项，部分回补，另 1 项未回补；发布前检查通过；已通知受影响的下游经销企业 12 家',
    items: [
      { prod: '镀锌管', chg: '公称口径与外径对照表新增外径写法 114（归 DN100）', to: 'DN100', done: '2026-04 上旬至 2026-10 下旬共 21 个整旬：全国各旬；河北、天津各旬', miss: '山东 2026-06 中旬：回补的数据里最大一家占比超过优势度门槛，该格子不回补，以后的批次重新判定' },
      { prod: '焊管', chg: '写法 42*3.25 确认按外径处理（只对 2 家企业）', to: 'DN32', done: '无', miss: '全部历史格子：涉及的企业数不足，留到下一批' },
    ],
  },
  {
    date: '2026-10-21', ok: false, note: '02:10 执行；发布前检查不通过：1 个格子回补前后的差不满足优势度门槛。整批不发布，保持回补前的结果，已告警（运营值班、平台安全负责人）；本批各项留到 2026-11-01 重新判定',
    items: [{ prod: '镀锌管', chg: '公称口径与外径对照表新增外径写法 114（归 DN100）', to: 'DN100', done: '未发布', miss: '整批未发布' }],
  },
]

/* ---- 照原型转写的到这里为止 ---- */

/** 原型的“今天”（页面脚本里新建变更单用的日期） */
const TODAY = '2026-11-24'
const NOTICE_DAYS = 30
/** 品名标识和品类树的 mock（master-category.ts）、后端的初始数据用同一套 */
const PRODUCT_IDS: Record<string, string> = { 焊管: '700501', 镀锌管: '700502', 方矩管: '700504', 热镀锌方矩管: '700505' }
const PIPE = { code: 'PIPE', name: '管材' }

const OBJECT_OF: Record<string, MasterChangeObject> = {
  category: 'category', product: 'product', compat: 'compat', std: 'spec_value', candidate: 'spec_value', alias: 'spec_value',
  dn: 'dn_map', merge: 'merge_group', band: 'band', theory: 'theory_weight', grade: 'material', mill: 'mill', brand: 'brand',
}
const KIND_LABEL: Partial<Record<MasterChangeOpKind, string>> = {
  category_create: '新增大类', category_update: '修改大类', category_acceptance: '调整受理范围', product_create: '新增品名',
  product_update: '修改品名', product_move: '品名改归别的大类', compat_save: '保存品名与材质的合法组合',
  std_value_add: '新增标准规格或标准取值', candidate_drop: '忽略候选取值', std_value_status: '启用或停用标准规格、标准取值',
  alias_add: '登记别名或等价写法', alias_remove: '去掉别名或等价写法', dn_entry_add: '对照表新增公称口径或写法',
  dn_entry_remove: '对照表去掉一行', merge_group_save: '新建或调整规格合并组', merge_group_dissolve: '解散规格合并组',
  band_publish: '分段字典发布新版本', theory_weight_save: '保存理论重量',
}
const BACKFILL_KINDS: MasterChangeOpKind[] = ['std_value_add', 'alias_add', 'dn_entry_add']
const RECALC_KINDS: MasterChangeOpKind[] = ['std_value_status', 'alias_remove', 'merge_group_save', 'merge_group_dissolve', 'band_publish', 'theory_weight_save']
const HISTORY_TEXT: Record<MasterChangeHistoryTreatment, [string, string]> = {
  none: ['不涉及', '不涉及历史数据'],
  no_recalc: ['不重算', '历史数据不重算，生效日期之前的仍按原来的口径展示'],
  never_recalc: ['一律不重算', '第二维度的类型改了，历史数据一律不按新类型重算'],
  recalc_on_request: ['默认不重算', '历史数据默认不重算；可以申请按新方案重算'],
  layer_open: ['整层开放的回补', '标准化深度调整后整层开放的回补按原规则处理，不进归一回补批次'],
  backfill_batch: ['进入归一回补批次', '生效日及以后的业务日期按新规则归一；历史数据不立即回补，复核通过后进入归一回补批次，到回补生效日逐个历史格子判定'],
}

interface State {
  changes: MasterChangeDetail[]
  batches: NormBackfillBatch[]
  items: NormBackfillItem[]
  seq: number
}

let state: State | null = null

function me(): string {
  return mockSessionOf('admin').userName
}

function iso(minuteText: string): string {
  return `${minuteText.replace(' ', 'T')}:00+08:00`
}

function objectOf(kind: MasterChangeOpKind): MasterChangeObject {
  const head = kind.startsWith('std_value') ? 'std' : kind.startsWith('merge') ? 'merge' : kind.startsWith('theory') ? 'theory' : kind.split('_')[0]
  return OBJECT_OF[head] ?? 'category'
}

function isPermissionChange(ops: MasterChangeOp[]): boolean {
  return ops.some((op) => op.kind === 'category_create' || op.kind === 'product_move' || (op.kind === 'category_update' && op.body.status !== undefined))
}

function treatmentOf(ops: MasterChangeOp[]): MasterChangeHistoryTreatment {
  if (ops.some((op) => BACKFILL_KINDS.includes(op.kind))) return 'backfill_batch'
  if (ops.some((op) => op.kind === 'product_update' && op.body.depth !== undefined)) return 'layer_open'
  if (ops.some((op) => RECALC_KINDS.includes(op.kind))) return 'recalc_on_request'
  if (ops.some((op) => op.kind === 'product_update' && op.body.dim2 !== undefined)) return 'never_recalc'
  if (isPermissionChange(ops)) return 'no_recalc'
  return 'none'
}

function addDays(day: string, days: number): string {
  const t = new Date(`${day}T00:00:00Z`)
  t.setUTCDate(t.getUTCDate() + days)
  return t.toISOString().slice(0, 10)
}

function impactOf(change: MasterChangeDetail): MasterChangeImpact {
  const treatment = treatmentOf(change.ops)
  const permission = isPermissionChange(change.ops)
  return {
    rows: change.ops.map((op) => ({ item: KIND_LABEL[op.kind] ?? op.kind, before: '', after: '', note: change.target })),
    history: { treatment, label: HISTORY_TEXT[treatment][0], detail: HISTORY_TEXT[treatment][1] },
    downstream: '生效后字典出新版本，厂家端、下游端按新字典展示和校验',
    version: '生效时出新版本',
    warnings: [],
    ...(permission && {
      permission: {
        objects: [{ object: '有这些大类资格的厂家', count: 0, unit: '家', change: '没有厂家受影响' }],
        mills: [],
        summary: '没有厂家的资格范围会变',
        losses: [],
        categoryCodes: change.categoryCode ? [change.categoryCode] : [],
        noticeDays: NOTICE_DAYS,
        earliestEffectiveDate: addDays(TODAY, NOTICE_DAYS),
      },
    }),
    backfill: change.ops.flatMap((op, i) =>
      BACKFILL_KINDS.includes(op.kind)
        ? [{ opIndex: i, changeType: op.kind, productId: op.body.productId ?? null, productName: change.target.split(' · ')[0], changeText: change.content, targetSpec: op.body.value ?? op.body.dnCode ?? null }]
        : [],
    ),
  }
}

function seedChange(id: number, no: string, item: ProtoItem, kind: MasterChangeOpKind, body: MasterChangeOp['body'], status: MasterChangeStatus, effectiveDate: string): MasterChangeDetail {
  const change: MasterChangeDetail = {
    changeId: String(id),
    changeNo: no,
    objectType: objectOf(kind),
    categoryCode: PIPE.code,
    categoryName: PIPE.name,
    target: `${item.prod} · ${kind === 'dn_entry_add' ? '公称口径与外径对照表' : '标准规格清单'}`,
    content: item.chg,
    status,
    permissionChange: false,
    revision: 3,
    ops: [{ kind, body }],
    assessedAt: iso(item.at),
    reason: '待归一写法经处理',
    effectiveDate,
    recalcRequested: false,
    impactAcked: false,
    noticeDays: null,
    submitterName: item.by,
    mine: item.by === me(),
    createdAt: iso(item.at),
    submittedAt: iso(item.at),
    reviewerName: status === 'in_review' ? null : item.rev,
    reviewedAt: status === 'in_review' ? null : iso(item.at),
    reviewComment: null,
    withdrawnAt: null,
    activatedAt: status === 'effective' ? `${effectiveDate}T00:00:30+08:00` : null,
    applyError: null,
  }
  change.impact = impactOf(change)
  return change
}

function seed(): State {
  const bf = proto<ProtoBackfill>('M.BACKFILL')
  const batches: NormBackfillBatch[] = [
    { batchId: '9100', effectiveDate: bf.next, status: 'pending', startedAt: null, finishedAt: null, note: null },
    ...PROTO_RUNS.map((run, i) => ({
      batchId: String(9099 - i),
      effectiveDate: run.date,
      status: run.ok ? ('published' as const) : ('check_failed' as const),
      startedAt: `${run.date}T02:10:00+08:00`,
      finishedAt: run.ok ? `${run.date}T${/，(\d\d:\d\d) 完成/.exec(run.note)?.[1] ?? '03:00'}:00+08:00` : null,
      note: run.note,
    })),
  ]
  const kinds: [MasterChangeOpKind, MasterChangeOp['body']][] = [
    ['dn_entry_add', { dnCode: 'DN50', kind: 'od', text: '60.3' }],
    ['std_value_add', { productId: PRODUCT_IDS.方矩管, dimId: '71031', value: '75*75' }],
    ['alias_add', { valueId: '7200032', aliasText: '1.2 寸', fromPending: true }],
    ['alias_add', { valueId: '7200032', aliasText: '42*3.25', enterpriseId: '9200021', fromPending: true }],
  ]
  const changes = PROTO_ITEMS.map((item, i) => {
    const day = item.at.slice(0, 10)
    return seedChange(9001 + i, `MDC-${day.slice(5, 7)}${day.slice(8, 10)}-00${i + 1}`, item, kinds[i][0], kinds[i][1], 'effective', addDays(day, 1))
  })
  const items: NormBackfillItem[] = PROTO_ITEMS.map((item, i) => ({
    itemId: String(9201 + i),
    batchId: '9100',
    changeId: changes[i].changeId,
    changeNo: changes[i].changeNo,
    changeType: kinds[i][0],
    productId: PRODUCT_IDS[item.prod] ?? null,
    productName: item.prod,
    changeText: item.chg,
    targetSpec: item.to,
    handlerName: item.by,
    reviewerName: item.rev,
    reviewedAt: iso(item.at),
    changeEffectiveDate: changes[i].effectiveDate ?? TODAY,
    changeActivated: true,
    carriedFromBatchId: item.carry ? '9099' : null,
    enterpriseCount: item.ents,
    rowCount: item.rows,
    doneNote: null,
    missNote: item.carry || null,
  }))
  PROTO_RUNS.forEach((run, r) =>
    run.items.forEach((x, i) =>
      items.push({
        itemId: String(9300 + r * 10 + i),
        batchId: String(9099 - r),
        changeId: String(8900 + r * 10 + i),
        changeNo: `MDC-${run.date.slice(2, 4)}${run.date.slice(5, 7)}-0${r}${i + 1}`,
        changeType: x.chg.includes('对照表') ? 'dn_entry_add' : x.chg.includes('标准规格') ? 'std_value_add' : 'alias_add',
        productId: PRODUCT_IDS[x.prod] ?? null,
        productName: x.prod,
        changeText: x.chg,
        targetSpec: x.to,
        handlerName: '林若彤',
        reviewerName: '赵启明',
        reviewedAt: `${addDays(run.date, -9)}T10:00:00+08:00`,
        changeEffectiveDate: addDays(run.date, -8),
        changeActivated: true,
        carriedFromBatchId: null,
        enterpriseCount: null,
        rowCount: null,
        doneNote: x.done,
        missNote: x.miss === '无' ? null : x.miss,
      }),
    ),
  )
  /* 待复核的一张：原型“新增方矩管标准规格”弹窗提交以后的样子，起草人不是当前这个人，可以拿来复核 */
  const other = me() === '赵启明' ? '林若彤' : '赵启明'
  const pending = seedChange(
    9010, 'MDC-1124-003',
    { prod: '方矩管', chg: '新增方矩管标准规格“90*90”（适用：方矩管、热镀锌方矩管）', to: '90*90', ents: 0, rows: 0, by: other, rev: '', at: '2026-11-24 09:40', carry: '' },
    'std_value_add', { productId: PRODUCT_IDS.方矩管, dimId: '71031', value: '90*90' }, 'in_review', '2026-12-01',
  )
  /* 草稿的一张：当前这个人自己的 */
  const draft = seedChange(
    9011, 'MDC-1124-004',
    { prod: '焊管', chg: '公称口径与外径对照表新增外径写法 76.1（归 DN65）', to: 'DN65', ents: 0, rows: 0, by: me(), rev: '', at: '2026-11-24 10:05', carry: '' },
    'dn_entry_add', { dnCode: 'DN65', kind: 'od', text: '76.1' }, 'draft', TODAY,
  )
  delete draft.impact
  Object.assign(draft, { revision: 1, assessedAt: null, reason: null, effectiveDate: null, submittedAt: null, reviewerName: null, reviewedAt: null })
  return { changes: [draft, pending, ...[...changes].reverse()], batches, items, seq: 5 }
}

function current(): State {
  if (!state) state = seed()
  return state
}

export function resetMasterChangeMock(): void {
  state = null
}

function find(changeId: string): MasterChangeDetail {
  const change = current().changes.find((c) => c.changeId === changeId)
  if (!change) throw mockError(3801, '变更单不存在', 404)
  return change
}

function own(changeId: string): MasterChangeDetail {
  const change = find(changeId)
  if (!change.mine) throw mockError(3804, '只有起草人可以做这个操作', 409)
  return change
}

function requireStatus(change: MasterChangeDetail, ...allowed: MasterChangeStatus[]): void {
  if (!allowed.includes(change.status)) throw mockError(3802, '变更单现在的状态不能这样操作', 409)
}

function summaryOf(c: MasterChangeDetail): MasterChangeSummary {
  return {
    changeId: c.changeId, changeNo: c.changeNo, objectType: c.objectType, categoryCode: c.categoryCode, categoryName: c.categoryName,
    target: c.target, content: c.content, status: c.status, permissionChange: c.permissionChange, submitterName: c.submitterName,
    mine: c.mine, createdAt: c.createdAt, submittedAt: c.submittedAt, effectiveDate: c.effectiveDate, reviewerName: c.reviewerName,
    activatedAt: c.activatedAt,
  }
}

function page<T>(all: T[], idOf: (x: T) => string, cursor: string | undefined, pageSize: number | undefined, fallback: number): { items: T[]; nextCursor: string | null } {
  const size = pageSize ?? fallback
  if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '每页条数不对')
  let start = 0
  if (cursor) {
    const at = all.findIndex((x) => idOf(x) === cursor)
    if (at < 0) throw mockError(2003, '游标不对')
    start = at + 1
  }
  const items = all.slice(start, start + size)
  return { items, nextCursor: start + size < all.length ? idOf(items[items.length - 1]) : null }
}

function listChanges(params: { status?: MasterChangeStatus; cursor?: string; pageSize?: number }): MasterChangePage {
  const all = current().changes.filter((c) => !params.status || c.status === params.status).map(summaryOf)
  return page(all, (c) => c.changeId, params.cursor, params.pageSize, 20)
}

function checkOps(ops: MasterChangeOp[]): void {
  if (!ops.length) throw mockError(2002, '必填字段缺失：ops')
}

function create(body: { categoryCode?: string; target: string; content?: string; ops: MasterChangeOp[] }): MasterChangeDetail {
  checkOps(body.ops)
  const s = current()
  const now = `${TODAY}T14:${String(20 + s.seq).padStart(2, '0')}:00+08:00`
  const change: MasterChangeDetail = {
    changeId: String(9020 + s.seq),
    changeNo: `MDC-1124-00${s.seq}`,
    objectType: objectOf(body.ops[0].kind),
    categoryCode: body.categoryCode ?? null,
    categoryName: body.categoryCode === PIPE.code ? PIPE.name : (body.categoryCode ?? null),
    target: body.target,
    content: body.content ?? body.ops.map((op) => KIND_LABEL[op.kind] ?? op.kind).join('；'),
    status: 'draft',
    permissionChange: isPermissionChange(body.ops),
    revision: 1,
    ops: body.ops,
    assessedAt: null, reason: null, effectiveDate: null, recalcRequested: false, impactAcked: false, noticeDays: null,
    submitterName: me(), mine: true, createdAt: now, submittedAt: null, reviewerName: null, reviewedAt: null, reviewComment: null,
    withdrawnAt: null, activatedAt: null, applyError: null,
  }
  s.seq++
  s.changes.unshift(change)
  return change
}

function update(changeId: string, body: { revision: number; categoryCode?: string; target: string; content?: string; ops: MasterChangeOp[] }): MasterChangeDetail {
  const change = own(changeId)
  requireStatus(change, 'draft')
  if (body.revision !== change.revision) throw mockError(3803, '变更单已经被处理过或者改过，请刷新后再看', 409)
  checkOps(body.ops)
  Object.assign(change, {
    categoryCode: body.categoryCode ?? null,
    categoryName: body.categoryCode === PIPE.code ? PIPE.name : (body.categoryCode ?? null),
    target: body.target,
    content: body.content ?? change.content,
    ops: body.ops,
    objectType: objectOf(body.ops[0].kind),
    permissionChange: isPermissionChange(body.ops),
    revision: change.revision + 1,
  })
  return change
}

function toDraft(change: MasterChangeDetail): MasterChangeDetail {
  delete change.impact
  Object.assign(change, {
    status: 'draft', revision: change.revision + 1, assessedAt: null, submittedAt: null, reviewerName: null,
    reviewedAt: null, withdrawnAt: null,
  })
  return change
}

function submit(changeId: string, body: { reason: string; effectiveDate: string; recalcRequested?: boolean; impactAcked?: boolean }): MasterChangeDetail {
  const change = own(changeId)
  requireStatus(change, 'assessing')
  if (!body.reason.trim()) throw mockError(2002, '必填字段缺失：reason')
  if (body.effectiveDate < TODAY) throw mockError(2802, '生效日期不对：必填，不能早于今天')
  const impact = impactOf(change)
  if (impact.permission) {
    if (!body.impactAcked) throw mockError(3808, '要先确认已经核对权限影响评估', 409)
    if (body.effectiveDate < impact.permission.earliestEffectiveDate) throw mockError(3807, '生效日期没有留出公示期', 409)
  }
  if (body.recalcRequested && impact.history.treatment !== 'recalc_on_request') throw mockError(3809, '这张变更不能申请重算历史数据', 409)
  Object.assign(change, {
    status: 'in_review', revision: change.revision + 1, impact, reason: body.reason.trim(), effectiveDate: body.effectiveDate,
    recalcRequested: body.recalcRequested ?? false, impactAcked: body.impactAcked ?? false,
    noticeDays: impact.permission ? impact.permission.noticeDays : null, submittedAt: `${TODAY}T14:30:00+08:00`,
  })
  return change
}

function review(changeId: string, approve: boolean, comment: string | undefined): MasterChangeDetail {
  const change = find(changeId)
  requireStatus(change, 'in_review')
  if (change.mine) throw mockError(3805, '提交人不能复核自己的变更', 409)
  if (!approve && !comment?.trim()) throw mockError(2002, '必填字段缺失：comment')
  Object.assign(change, {
    status: approve ? 'pending_effective' : 'rejected', revision: change.revision + 1, reviewerName: me(),
    reviewedAt: `${TODAY}T15:00:00+08:00`, reviewComment: comment?.trim() || null,
  })
  if (approve) {
    /* 在回补范围内的操作各生成一条待回补项，挂到下一个回补生效日的批次上 */
    const s = current()
    for (const b of change.impact?.backfill ?? []) {
      s.items.push({
        itemId: String(9400 + s.items.length), batchId: s.batches[0].batchId, changeId: change.changeId, changeNo: change.changeNo,
        changeType: b.changeType, productId: b.productId, productName: b.productName, changeText: b.changeText, targetSpec: b.targetSpec,
        handlerName: change.submitterName, reviewerName: me(), reviewedAt: change.reviewedAt ?? `${TODAY}T15:00:00+08:00`,
        changeEffectiveDate: change.effectiveDate ?? TODAY, changeActivated: false, carriedFromBatchId: null, enterpriseCount: null,
        rowCount: null, doneNote: null, missNote: null,
      })
    }
  }
  return change
}

/** 原型的回补生效周期（M.BACKFILL.cycle，现在是旬）对应契约的哪个值 */
const BACKFILL_CYCLE: Record<string, NormBackfillOverview['frequency']> = { 旬: 'ten_day', 月: 'monthly', 季: 'quarterly' }

function unknownCycle(cycle: string): never {
  throw new Error(`原型里的回补生效周期“${cycle}”这里不认识，照原型补上对应关系`)
}

function overview(): NormBackfillOverview {
  const bf = proto<ProtoBackfill>('M.BACKFILL')
  const s = current()
  return {
    nextEffectiveDate: bf.next,
    frequency: BACKFILL_CYCLE[bf.cycle] ?? unknownCycle(bf.cycle),
    minBackfillBatch: bf.minBatch,
    k: proto<number>('STP.PV.k'),
    batch: s.batches[0],
    itemCount: s.items.filter((x) => x.batchId === s.batches[0].batchId).length,
  }
}

const DRAFT_EXAMPLE = {
  categoryCode: 'PIPE',
  target: '方矩管 · 标准规格清单',
  content: '新增方矩管标准规格“120*120”',
  ops: [{ kind: 'std_value_add' as const, body: { productId: '700504', dimId: '71031', value: '120*120' } }],
}
const MOVE_EXAMPLE = {
  categoryCode: 'PIPE',
  target: '管材 · 品名改归',
  ops: [{ kind: 'product_move' as const, body: { productId: '700505', targetCategoryCode: 'COATED' } }],
}

/** 把自己的那张草稿推进到某个状态，给示例做准备 */
function prepare(to: 'draft' | 'assessing' | 'in_review' | 'rejected'): void {
  resetMasterChangeMock()
  if (to === 'draft') return
  const draft = find('9011')
  Object.assign(draft, { status: 'assessing', impact: impactOf(draft), assessedAt: `${TODAY}T10:10:00+08:00` })
  if (to === 'assessing') return
  submit('9011', { reason: '客户常用外径', effectiveDate: '2026-12-01' })
  if (to === 'rejected') Object.assign(draft, { status: 'rejected', reviewerName: '赵启明', reviewComment: '外径写法要带单位说明' })
}

export function masterChangeMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listMasterChanges', {
    handler: ({ params }) => listChanges(params),
    examples: [
      { name: '全部，从新到旧', before: resetMasterChangeMock },
      { name: '只看待复核的', params: { status: 'in_review' } },
      { name: '一页两条', params: { pageSize: 2 } },
      { name: '接着取', params: { pageSize: 2, cursor: '9010' } },
      { name: '每页条数不对', params: { pageSize: 0 }, error: 2003 },
    ],
  })

  mocks.define('createMasterChange', {
    handler: ({ body }) => create(body),
    examples: [
      { name: '新增一个方矩管标准规格', body: DRAFT_EXAMPLE, before: resetMasterChangeMock },
      { name: '品名改归别的大类（按权限变更管理）', body: MOVE_EXAMPLE },
      { name: '没有操作', body: { target: '方矩管 · 标准规格清单', ops: [] }, error: 2002 },
    ],
  })

  mocks.define('getMasterChange', {
    handler: ({ params }) => find(params.changeId),
    examples: [
      { name: '自己的草稿', params: { changeId: '9011' }, before: resetMasterChangeMock },
      { name: '别人提交的、待复核', params: { changeId: '9010' } },
      { name: '已生效，带影响评估和待回补项', params: { changeId: '9001' } },
      { name: '不存在', params: { changeId: '404' }, error: 3801 },
    ],
  })

  mocks.define('updateMasterChange', {
    handler: ({ params, body }) => update(params.changeId, body),
    examples: [
      { name: '改自己的草稿', params: { changeId: '9011' }, body: { revision: 1, ...DRAFT_EXAMPLE }, before: resetMasterChangeMock },
      { name: '修订号对不上', params: { changeId: '9011' }, body: { revision: 9, ...DRAFT_EXAMPLE }, before: resetMasterChangeMock, error: 3803 },
      { name: '不是自己的', params: { changeId: '9010' }, body: { revision: 3, ...DRAFT_EXAMPLE }, error: 3804 },
    ],
  })

  mocks.define('discardMasterChange', {
    handler: ({ params }) => {
      const change = own(params.changeId)
      requireStatus(change, 'draft')
      const s = current()
      s.changes = s.changes.filter((c) => c !== change)
      return { changeId: change.changeId }
    },
    examples: [
      { name: '放弃自己的草稿', params: { changeId: '9011' }, before: resetMasterChangeMock },
      { name: '已经生效的放弃不了', params: { changeId: '9001' }, before: resetMasterChangeMock, error: me() === '林若彤' ? 3802 : 3804 },
    ],
  })

  mocks.define('assessMasterChange', {
    handler: ({ params }) => {
      const change = own(params.changeId)
      requireStatus(change, 'draft')
      Object.assign(change, { status: 'assessing', impact: impactOf(change), assessedAt: `${TODAY}T10:10:00+08:00` })
      return change
    },
    examples: [
      { name: '草稿查看影响评估：对照表新增写法，历史数据进归一回补批次', params: { changeId: '9011' }, before: resetMasterChangeMock },
      { name: '已经在影响评估了', params: { changeId: '9011' }, error: 3802 },
    ],
  })

  mocks.define('reviseMasterChange', {
    handler: ({ params }) => {
      const change = own(params.changeId)
      requireStatus(change, 'assessing')
      return toDraft(change)
    },
    examples: [
      { name: '从影响评估返回修改', params: { changeId: '9011' }, before: () => prepare('assessing') },
      { name: '草稿没有可返回的', params: { changeId: '9011' }, before: () => prepare('draft'), error: 3802 },
    ],
  })

  mocks.define('submitMasterChange', {
    handler: ({ params, body }) => submit(params.changeId, body),
    examples: [
      { name: '填原因和生效日期后提交', params: { changeId: '9011' }, body: { reason: '客户常用外径', effectiveDate: '2026-12-01' }, before: () => prepare('assessing') },
      { name: '生效日期早于今天', params: { changeId: '9011' }, body: { reason: '客户常用外径', effectiveDate: '2026-11-01' }, before: () => prepare('assessing'), error: 2802 },
      { name: '这种变更不能申请重算', params: { changeId: '9011' }, body: { reason: '客户常用外径', effectiveDate: '2026-12-01', recalcRequested: true }, before: () => prepare('assessing'), error: 3809 },
      { name: '还没做影响评估', params: { changeId: '9011' }, body: { reason: '客户常用外径', effectiveDate: '2026-12-01' }, before: () => prepare('draft'), error: 3802 },
    ],
  })

  mocks.define('approveMasterChange', {
    handler: ({ params, body }) => review(params.changeId, true, body.comment),
    examples: [
      { name: '复核通过别人提交的：进入待生效，生成待回补项', params: { changeId: '9010' }, body: { comment: '同意' }, before: resetMasterChangeMock },
      { name: '提交人不能复核自己的', params: { changeId: '9011' }, body: {}, before: () => prepare('in_review'), error: 3805 },
    ],
  })

  mocks.define('rejectMasterChange', {
    handler: ({ params, body }) => review(params.changeId, false, body.comment),
    examples: [
      { name: '驳回，写明意见', params: { changeId: '9010' }, body: { comment: '规格写法和清单里已有的重复' }, before: resetMasterChangeMock },
      { name: '已经驳回的不能再驳回', params: { changeId: '9010' }, body: { comment: '重复' }, error: 3802 },
    ],
  })

  mocks.define('withdrawMasterChange', {
    handler: ({ params }) => {
      const change = own(params.changeId)
      requireStatus(change, 'in_review')
      Object.assign(change, { status: 'withdrawn', revision: change.revision + 1, withdrawnAt: `${TODAY}T15:10:00+08:00` })
      return change
    },
    examples: [
      { name: '提交人撤回', params: { changeId: '9011' }, before: () => prepare('in_review') },
      { name: '别人提交的撤不了', params: { changeId: '9010' }, error: 3804 },
    ],
  })

  mocks.define('reopenMasterChange', {
    handler: ({ params }) => {
      const change = own(params.changeId)
      requireStatus(change, 'rejected', 'withdrawn')
      return toDraft(change)
    },
    examples: [
      { name: '已驳回的退回草稿，修改后重新提交', params: { changeId: '9011' }, before: () => prepare('rejected') },
      { name: '草稿不用退回', params: { changeId: '9011' }, before: () => prepare('draft'), error: 3802 },
    ],
  })

  mocks.define('getNormBackfillOverview', {
    handler: () => overview(),
    examples: [{ name: '下一个回补生效日、周期、最小回补批量、本批待回补项数', before: resetMasterChangeMock }],
  })

  mocks.define('listNormBackfillBatches', {
    handler: ({ params }) => page(current().batches, (b) => b.batchId, params.cursor, params.pageSize, 20),
    examples: [
      { name: '本批和原型的四个历次批次', before: resetMasterChangeMock },
      { name: '一页两个', params: { pageSize: 2 } },
      { name: '每页条数不对', params: { pageSize: 101 }, error: 2003 },
    ],
  })

  mocks.define('listNormBackfillItems', {
    handler: ({ params }) => {
      const s = current()
      if (!s.batches.some((b) => b.batchId === params.batchId)) throw mockError(3810, '回补批次不存在', 404)
      return page(s.items.filter((x) => x.batchId === params.batchId), (x) => x.itemId, params.cursor, params.pageSize, 50)
    },
    examples: [
      { name: '本批待回补项（原型的四项）', params: { batchId: '9100' }, before: resetMasterChangeMock },
      { name: '2026-11-01 批次的执行结果', params: { batchId: '9099' } },
      { name: '整批未发布的 2026-08-01 批次', params: { batchId: '9096' } },
      { name: '批次不存在', params: { batchId: '404' }, error: 3810 },
    ],
  })
}
