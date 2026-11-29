/* 参数中心与双人复核的 mock（T-M0-12）。
 * 示例数据取自原型的“防反推参数”页（docs/prototype/admin/privacy-params.html）：页面里的参数清单、待复核的变更、变更记录。
 * 那一页的数据写在页面自己的脚本里，不在 mock.js、app.js 里，所以这里把页面源码原样读进来，取出那几段对象字面量，不另外抄一份。
 * 和原型不一样的地方：
 * - 参数编码是后端登记的编码（PlatformParams），原型没有编码，按名称一一对应；
 * - 原型的“最细规格粒度”是分品类的配置，PRD 08 第 7.1 节没有把它列成一个全局参数，后端没有登记，这里也不返回；
 * - 原型变更记录里的“初始参数集上线”“价格类参数首次配置”是一次配置很多项，后端一条变更只改一个对象，这两条不返回；
 * - 原型里的示例身份是运营主管，能提交也能复核；真实的权限以后端按权限矩阵判断的为准。 */
import pageSource from '../../../../docs/prototype/admin/privacy-params.html?raw'
import type {
  ParamChange,
  ParamChangeDetail,
  ParamChangeDirection,
  ParamChangeStatus,
  ParamChangeType,
  ParamGroup,
  ParamInFlight,
  ParamItem,
  ParamObject,
  ParamValueType,
  ParamVersion,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

const PARAM_TYPE = 'PLATFORM_PARAM'
const PARAM_TYPE_NAME = '平台参数'

interface ProtoParam {
  id: string
  g: 'vol' | 'price'
  name: string
  type: 'num' | 'select' | 'text'
  v: number | string
  def: number | string
  unit?: string
  min?: number
  max?: number
  loose?: 'up' | 'down'
  opts?: string[]
  last?: { t: string; by: string; rv: string } | null
}

interface ProtoChange {
  id: string
  pid?: string
  name: string
  from: string
  to: string
  dir?: string
  reason: string
  rejectReason?: string
  effMode: string
  eff: string
  notice: boolean
  days: number
  by: string
  t: string
  rv?: string
  rvT?: string
  status?: string
}

/** 原型的参数对应后端登记的哪个参数；选项和区间在后端的取值是什么（顺序和原型的选项一致） */
const REGISTERED: Record<string, { code: string; group: ParamGroup; type: ParamValueType; choices?: string[]; list?: (label: string) => string }> = {
  nMin: { code: 'disclosure.nMin', group: 'DISCLOSURE', type: 'INTEGER' },
  k: { code: 'disclosure.k', group: 'DISCLOSURE', type: 'INTEGER' },
  dom1: { code: 'disclosure.dominance1', group: 'DISCLOSURE', type: 'INTEGER' },
  dom2: { code: 'disclosure.dominance2', group: 'DISCLOSURE', type: 'INTEGER' },
  time: { code: 'disclosure.finestTime', group: 'DISCLOSURE', type: 'CHOICE', choices: ['DAY_T1', 'DAY_T3', 'WEEK', 'TEN_DAY', 'MONTH'] },
  geo: { code: 'disclosure.finestRegion', group: 'DISCLOSURE', type: 'CHOICE', choices: ['CITY', 'PROVINCE'] },
  roundTon: { code: 'disclosure.tonnageRounding', group: 'DISCLOSURE', type: 'CHOICE', choices: ['1', '10', '100'] },
  bands: { code: 'disclosure.contributorBands', group: 'DISCLOSURE', type: 'INT_LIST', list: (label) => label.split('、').map((s) => parseInt(s, 10)).join(',') },
  freq: { code: 'disclosure.poolChangeFrequency', group: 'DISCLOSURE', type: 'CHOICE', choices: ['MONTHLY', 'QUARTERLY'] },
  replace: { code: 'trade.replaceRatioMax', group: 'TRADE', type: 'INTEGER' },
  batch: { code: 'disclosure.minChangeBatch', group: 'DISCLOSURE', type: 'INTEGER' },
  kPrice: { code: 'price.kPrice', group: 'PRICE', type: 'INTEGER' },
  pDom1: { code: 'price.dominance1', group: 'PRICE', type: 'INTEGER' },
  pDom2: { code: 'price.dominance2', group: 'PRICE', type: 'INTEGER' },
  obN: { code: 'price.otherBrandMinBrands', group: 'PRICE', type: 'INTEGER' },
  obDom: { code: 'price.otherBrandMaxShare', group: 'PRICE', type: 'INTEGER' },
  pTime: { code: 'price.finestTime', group: 'PRICE', type: 'CHOICE', choices: ['DAY_T1', 'DAY_T3', 'WEEK', 'TEN_DAY'] },
  roundPrice: { code: 'price.rounding', group: 'PRICE', type: 'CHOICE', choices: ['10', '50', '100'] },
  cover: { code: 'price.coverageBands', group: 'PRICE', type: 'INT_LIST', list: (label) => Array.from(new Set(label.match(/\d+/g) ?? [])).join(',') },
}

const GROUP_NAME: Record<ParamGroup, string> = {
  DISCLOSURE: '披露参数',
  PRICE: '价格参数',
  COMPLIANCE: '报送达标参数',
  NO_INVENTORY: '无库存经营标记的参数',
  INGEST: '接入与数据质量参数',
  TRADE: '交易参数',
  OTHER: '其他参数',
}

/** 原型变更记录里只写了名称的，对应哪个参数 */
const HISTORY_PARAM: Record<string, string> = { '价格单元格最小有价企业数（k_价）': 'kPrice', 替换比例上限: 'replace', '优势度 2': 'dom2' }
const STATUS_FROM_PROTO: Record<string, ParamChangeStatus> = { 已生效: 'EFFECTIVE', 已驳回: 'REJECTED', 已撤回: 'WITHDRAWN' }
const DIRECTION_FROM_PROTO: Record<string, ParamChangeDirection> = { 放宽: 'LOOSEN', 收紧: 'TIGHTEN', 调整: 'ADJUST' }

/* 原型页面的脚本是普通的对象字面量，只能这样取值；内容来自仓库里的文件，不是外来输入 */
function evaluate<T>(literal: string): T {
  return new Function(`return (${literal})`)() as T
}

function section(pattern: RegExp, what: string): string {
  const m = pattern.exec(pageSource)
  if (!m) throw new Error(`原型的防反推参数页里找不到${what}，页面的结构可能变了`)
  return m[1]
}

function protoParams(): ProtoParam[] {
  const rows = Array.from(pageSource.matchAll(/^\s*P\((\{.*\})\),?\s*$/gm), (m) => evaluate<ProtoParam>(m[1]))
  if (rows.length === 0) throw new Error('原型的防反推参数页里找不到参数清单，页面的结构可能变了')
  return rows
}

const protoPending = (): ProtoChange[] => evaluate<ProtoChange[]>(`[${section(/pending: \[\n([\s\S]*?)\],\n\s*history: \[/, '待复核的变更')}]`)
const protoHistory = (): ProtoChange[] => evaluate<ProtoChange[]>(`[${section(/history: \[\n([\s\S]*?)\],\n\s*dlg:/, '变更记录')}]`)
const protoMe = (): string => section(/me: '([^']+)'/, '当前操作人')
const protoVersion = (): number => Number(section(/\bver: (\d+)/, '参数版本'))

const at = (text: string): string => (text.length === 10 ? `${text}T00:00:00+08:00` : `${text.replace(' ', 'T')}:00+08:00`)

function valueOf(p: ProtoParam, shown: number | string): string {
  const reg = REGISTERED[p.id]
  if (reg.choices) return reg.choices[(p.opts ?? []).indexOf(String(shown))] ?? reg.choices[0]
  if (reg.list) return reg.list(String(shown))
  return String(shown)
}

const labelOf = (p: ProtoParam, shown: number | string): string => (p.type === 'num' ? `${shown}${p.unit ?? ''}` : String(shown))

function directionOf(p: ProtoParam, c: ProtoChange): ParamChangeDirection {
  if (c.dir) return DIRECTION_FROM_PROTO[c.dir] ?? 'ADJUST'
  if (!p.loose) return 'ADJUST'
  const up = parseFloat(c.to) > parseFloat(c.from)
  return up === (p.loose === 'up') ? 'LOOSEN' : 'TIGHTEN'
}

interface MockState {
  me: string
  params: ProtoParam[]
  changes: ParamChangeDetail[]
  seq: number
}

let state: MockState | null = null

function toChange(c: ProtoChange, params: ProtoParam[], me: string, index: number): ParamChangeDetail | null {
  const p = params.find((x) => x.id === (c.pid ?? HISTORY_PARAM[c.name]))
  if (!p || !REGISTERED[p.id]) return null
  const status: ParamChangeStatus = c.status ? (STATUS_FROM_PROTO[c.status] ?? 'EFFECTIVE') : 'IN_REVIEW'
  const change: ParamChange = {
    changeId: String(7410000000000000000n + BigInt(index)),
    changeNo: c.id,
    paramType: PARAM_TYPE,
    paramTypeName: PARAM_TYPE_NAME,
    objectKey: REGISTERED[p.id].code,
    objectName: p.name,
    status,
    direction: directionOf(p, c),
    afterLabel: c.to,
    reason: c.reason,
    effectiveMode: c.effMode === 'date' ? 'AT_TIME' : 'ON_APPROVAL',
    announceDays: c.notice ? c.days : 0,
    reviewRequired: true,
    submitterName: c.by,
    submittedAt: at(c.t),
    submittedByMe: c.by === me,
    canApprove: false,
    canWithdraw: false,
    canCancel: false,
  }
  if (c.from) change.beforeLabel = c.from
  if (/^\d{4}-/.test(c.eff)) change.effectiveAt = at(c.eff)
  if (c.rv) change.reviewerName = c.rv
  if (c.rvT) change.reviewedAt = at(c.rvT)
  if (c.rejectReason) change.reviewComment = c.rejectReason
  if (status === 'EFFECTIVE') {
    change.activatedAt = change.effectiveAt
    change.versionNo = 1
  }
  const detail: ParamChangeDetail = { change, afterValue: valueOf(p, c.pid ? c.to : parseFloat(c.to)) }
  if (c.from) detail.beforeValue = valueOf(p, c.pid ? c.from : parseFloat(c.from))
  return refresh(detail, me)
}

/** 按状态和是不是自己提交的，重算三个“能不能” */
function refresh(detail: ParamChangeDetail, me: string): ParamChangeDetail {
  const c = detail.change
  c.submittedByMe = c.submitterName === me
  c.canApprove = c.status === 'IN_REVIEW' && !c.submittedByMe
  c.canWithdraw = c.status === 'IN_REVIEW' && c.submittedByMe
  c.canCancel = c.status === 'PENDING_EFFECTIVE'
  return detail
}

function load(): MockState {
  if (state) return state
  const params = protoParams()
  const me = protoMe()
  const changes = [...protoPending(), ...protoHistory()].map((c, i) => toChange(c, params, me, i + 1)).filter((c): c is ParamChangeDetail => c !== null)
  state = { me, params, changes, seq: changes.length }
  return state
}

/** 回到原型的初始数据。给示例和测试用 */
export function resetParamMocks(): void {
  state = null
}

function requireAdmin(): MockState {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, '未登录或登录已失效，请重新登录')
  if (s.portal !== 'admin') throw mockError(1102, '没有权限执行这个操作')
  const st = load()
  st.me = proto<string>('STP.PORTALS.admin.user')
  st.changes.forEach((c) => refresh(c, st.me))
  return st
}

function inFlightOf(st: MockState, code: string): ParamInFlight | undefined {
  const d = st.changes.find((x) => x.change.objectKey === code && (x.change.status === 'IN_REVIEW' || x.change.status === 'PENDING_EFFECTIVE'))
  if (!d) return undefined
  const f: ParamInFlight = { changeId: d.change.changeId, changeNo: d.change.changeNo, status: d.change.status, afterValue: d.afterValue, afterLabel: d.change.afterLabel, submittedByMe: d.change.submittedByMe }
  if (d.change.effectiveAt) f.effectiveAt = d.change.effectiveAt
  return f
}

function toItem(st: MockState, p: ProtoParam): ParamItem {
  const reg = REGISTERED[p.id]
  const effective = st.changes.filter((c) => c.change.objectKey === reg.code && c.change.status === 'EFFECTIVE')
  const item: ParamItem = {
    code: reg.code,
    group: reg.group,
    groupName: GROUP_NAME[reg.group],
    name: p.name,
    valueType: reg.type,
    value: valueOf(p, p.v),
    valueLabel: labelOf(p, p.v),
    defaultValue: valueOf(p, p.def),
    reviewRequired: true,
    announceBeforeEffective: true,
    effect: 'NEXT_PUBLISH_BATCH',
    tentative: true,
    usingDefault: effective.length === 0,
    versionNo: effective.length,
    canSubmit: true,
  }
  if (p.unit) item.unit = p.unit.trim()
  if (p.min !== undefined) item.min = String(p.min)
  if (p.max !== undefined) item.max = String(p.max)
  if (reg.choices && p.opts) item.options = p.opts.map((label, i) => ({ value: reg.choices![i], label }))
  if (effective.length > 0 && effective[0].change.activatedAt) item.effectiveFrom = effective[0].change.activatedAt
  const flight = inFlightOf(st, reg.code)
  if (flight) item.inFlight = flight
  return item
}

const registeredParams = (st: MockState): ProtoParam[] => st.params.filter((p) => REGISTERED[p.id])

function paramOf(st: MockState, paramType: string, objectKey: string): ProtoParam {
  const p = paramType === PARAM_TYPE ? registeredParams(st).find((x) => REGISTERED[x.id].code === objectKey) : undefined
  if (!p) throw mockError(3530, '没有这个变更类型或对象', 404)
  return p
}

function changeOf(st: MockState, changeId: string): ParamChangeDetail {
  const d = st.changes.find((x) => x.change.changeId === changeId)
  if (!d) throw mockError(3101, '数据不存在')
  return d
}

function requireStatus(d: ParamChangeDetail, status: ParamChangeStatus, action: string): void {
  if (d.change.status !== status) throw mockError(3102, `这条变更现在不能${action}`)
}

const now = (): string => {
  const d = new Date(Date.now() + 8 * 3600 * 1000)
  return `${d.toISOString().slice(0, 19)}+08:00`
}

const FIRST_PENDING_ID = '7410000000000000001'
const KNOWN_PARAM = { paramType: PARAM_TYPE, objectKey: 'price.kPrice' }
const asAdmin = (): void => {
  resetParamMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}
/** 原型里那条待复核的变更是别人提交的。要演示撤回，先让它变成自己提交的 */
const asSubmitter = (): void => {
  asAdmin()
  const st = load()
  st.changes[0].change.submitterName = proto<string>('STP.PORTALS.admin.user')
}
const afterApproval = (): void => {
  asAdmin()
  load().changes[0].change.status = 'PENDING_EFFECTIVE'
}

export function paramsMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listParamChangeTypes', {
    handler() {
      requireAdmin()
      const types: ParamChangeType[] = [{ paramType: PARAM_TYPE, name: PARAM_TYPE_NAME, kind: 'KEY_VALUE', canSubmit: true, canReview: true }]
      return types
    },
    examples: [
      { name: '运营后台的人', before: asAdmin },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '不是运营后台的人', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('listParams', {
    handler({ params }) {
      const st = requireAdmin()
      const items = registeredParams(st).map((p) => toItem(st, p)).filter((i) => !params.group || i.group === params.group)
      return { revision: protoVersion(), items }
    },
    examples: [
      { name: '全部参数', before: asAdmin },
      { name: '只看价格参数', params: { group: 'PRICE' }, before: asAdmin },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('getParamObject', {
    handler({ params }) {
      const st = requireAdmin()
      const item = toItem(st, paramOf(st, params.paramType, params.objectKey))
      const object: ParamObject = { paramType: PARAM_TYPE, objectKey: item.code, objectName: item.name, versionNo: item.versionNo, value: item.value, valueLabel: item.valueLabel }
      if (item.effectiveFrom) object.effectiveFrom = item.effectiveFrom
      if (item.inFlight) object.inFlight = item.inFlight
      return object
    },
    examples: [
      { name: '改过的参数', params: KNOWN_PARAM, before: asAdmin },
      { name: '有待复核变更的参数', params: { paramType: PARAM_TYPE, objectKey: 'price.finestTime' }, before: asAdmin },
      { name: '没有这个参数', params: { paramType: PARAM_TYPE, objectKey: 'no.such' }, before: asAdmin, error: 3530 },
    ],
  })

  mocks.define('listParamVersions', {
    handler({ params }) {
      const st = requireAdmin()
      const code = REGISTERED[paramOf(st, params.paramType, params.objectKey).id].code
      return st.changes
        .filter((d) => d.change.objectKey === code && (d.change.status === 'EFFECTIVE' || d.change.status === 'SUPERSEDED'))
        .map((d): ParamVersion => ({ versionNo: d.change.versionNo ?? 1, value: d.afterValue, valueLabel: d.change.afterLabel, status: d.change.status, effectiveFrom: d.change.activatedAt ?? d.change.submittedAt, changeId: d.change.changeId, changeNo: d.change.changeNo }))
    },
    examples: [
      { name: '生效过一次的参数', params: KNOWN_PARAM, before: asAdmin },
      { name: '没有改过的参数', params: { paramType: PARAM_TYPE, objectKey: 'disclosure.k' }, before: asAdmin },
    ],
  })

  mocks.define('listParamChanges', {
    handler({ params }) {
      const st = requireAdmin()
      const items = st.changes
        .map((d) => d.change)
        .filter((c) => !params.paramType || c.paramType === params.paramType)
        .filter((c) => !params.objectKey || c.objectKey === params.objectKey)
        .filter((c) => !params.status || c.status === params.status)
        .filter((c) => params.scope !== 'TO_REVIEW' || c.canApprove)
        .filter((c) => params.scope !== 'MINE' || c.submittedByMe)
      return { items }
    },
    examples: [
      { name: '全部变更记录', before: asAdmin },
      { name: '待我复核', params: { scope: 'TO_REVIEW' }, before: asAdmin },
      { name: '我提交的、已驳回的', params: { scope: 'MINE', status: 'REJECTED' }, before: asAdmin },
    ],
  })

  mocks.define('getParamChange', {
    handler({ params }) {
      return changeOf(requireAdmin(), params.changeId)
    },
    examples: [
      { name: '待复核的变更', params: { changeId: FIRST_PENDING_ID }, before: asAdmin },
      { name: '没有这条变更', params: { changeId: '1' }, before: asAdmin, error: 3101 },
    ],
  })

  mocks.define('submitParamChange', {
    handler({ body }) {
      const st = requireAdmin()
      const p = paramOf(st, body.paramType, body.objectKey)
      if (!body.reason?.trim()) throw mockError(2002, '请填写变更原因')
      if (inFlightOf(st, body.objectKey)) throw mockError(3531, '这个参数已有一条在途的变更，请先处理完再提交新的', 409)
      if (body.value === valueOf(p, p.v)) throw mockError(3532, '新的取值和现行的取值相同', 409)
      if (body.effectiveMode === 'AT_TIME' && !body.effectiveAt) throw mockError(2531, '请填写生效时间')
      const reg = REGISTERED[p.id]
      const shown = reg.choices ? (p.opts ?? [])[reg.choices.indexOf(body.value)] : body.value
      if (shown === undefined) throw mockError(2530, '取值不在可选的范围内')
      st.seq += 1
      const change: ParamChange = {
        changeId: String(7410000000000000000n + BigInt(st.seq)),
        changeNo: `CHG-${now().slice(0, 10).replaceAll('-', '')}-${String(st.seq).padStart(2, '0')}`,
        paramType: PARAM_TYPE,
        paramTypeName: PARAM_TYPE_NAME,
        objectKey: reg.code,
        objectName: p.name,
        status: 'IN_REVIEW',
        direction: 'ADJUST',
        beforeLabel: labelOf(p, p.v),
        afterLabel: labelOf(p, shown),
        reason: body.reason,
        effectiveMode: body.effectiveMode,
        announceDays: body.announceDays ?? 0,
        reviewRequired: true,
        submitterName: st.me,
        submittedAt: now(),
        submittedByMe: true,
        canApprove: false,
        canWithdraw: true,
        canCancel: false,
      }
      if (body.effectiveAt) change.effectiveAt = body.effectiveAt
      const detail: ParamChangeDetail = { change, beforeValue: valueOf(p, p.v), afterValue: body.value }
      st.changes.unshift(detail)
      return detail
    },
    examples: [
      { name: '收紧 k', body: { ...KNOWN_PARAM, objectKey: 'disclosure.k', value: '6', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: '2026-12-15T00:00:00+08:00', announceDays: 7 }, before: asAdmin },
      { name: '这个参数已有在途的变更', body: { paramType: PARAM_TYPE, objectKey: 'price.finestTime', value: 'WEEK', reason: '再收紧一档', effectiveMode: 'ON_APPROVAL' }, before: asAdmin, error: 3531 },
      { name: '没有填原因', body: { ...KNOWN_PARAM, value: '9', reason: ' ', effectiveMode: 'ON_APPROVAL' }, before: asAdmin, error: 2002 },
    ],
  })

  mocks.define('approveParamChange', {
    handler({ params, body }) {
      const st = requireAdmin()
      const d = changeOf(st, params.changeId)
      if (d.change.submittedByMe) throw mockError(1530, '提交人不能复核自己提交的变更', 403)
      requireStatus(d, 'IN_REVIEW', '复核')
      Object.assign(d.change, { status: 'PENDING_EFFECTIVE', reviewerName: st.me, reviewedAt: now() })
      if (body?.comment) d.change.reviewComment = body.comment
      if (!d.change.effectiveAt) d.change.effectiveAt = now()
      return refresh(d, st.me)
    },
    examples: [
      { name: '复核通过别人提交的变更', params: { changeId: FIRST_PENDING_ID }, body: {}, before: asAdmin },
      { name: '复核自己提交的变更', params: { changeId: FIRST_PENDING_ID }, body: {}, before: asSubmitter, error: 1530 },
    ],
  })

  mocks.define('rejectParamChange', {
    handler({ params, body }) {
      const st = requireAdmin()
      const d = changeOf(st, params.changeId)
      if (!body.comment?.trim()) throw mockError(2002, '请填写驳回的意见')
      if (d.change.submittedByMe) throw mockError(1530, '提交人不能复核自己提交的变更', 403)
      requireStatus(d, 'IN_REVIEW', '复核')
      Object.assign(d.change, { status: 'REJECTED', reviewerName: st.me, reviewedAt: now(), reviewComment: body.comment })
      return refresh(d, st.me)
    },
    examples: [
      { name: '驳回', params: { changeId: FIRST_PENDING_ID }, body: { comment: '延迟 3 天的依据不充分，请补充法务的书面意见。' }, before: asAdmin },
      { name: '没有填意见', params: { changeId: FIRST_PENDING_ID }, body: { comment: '' }, before: asAdmin, error: 2002 },
    ],
  })

  mocks.define('withdrawParamChange', {
    handler({ params }) {
      const st = requireAdmin()
      const d = changeOf(st, params.changeId)
      if (!d.change.submittedByMe) throw mockError(1102, '只有提交人能撤回')
      requireStatus(d, 'IN_REVIEW', '撤回')
      Object.assign(d.change, { status: 'WITHDRAWN', withdrawnByName: st.me, withdrawnAt: now() })
      return refresh(d, st.me)
    },
    examples: [
      { name: '提交人撤回', params: { changeId: FIRST_PENDING_ID }, before: asSubmitter },
      { name: '不是提交人', params: { changeId: FIRST_PENDING_ID }, before: asAdmin, error: 1102 },
    ],
  })

  mocks.define('cancelParamChange', {
    handler({ params, body }) {
      const st = requireAdmin()
      const d = changeOf(st, params.changeId)
      if (!body.reason?.trim()) throw mockError(2002, '请填写撤销的原因')
      requireStatus(d, 'PENDING_EFFECTIVE', '撤销')
      Object.assign(d.change, { status: 'WITHDRAWN', withdrawnByName: st.me, withdrawnAt: now(), withdrawReason: body.reason })
      return refresh(d, st.me)
    },
    examples: [
      { name: '生效前撤销', params: { changeId: FIRST_PENDING_ID }, body: { reason: '法务意见有调整，先撤销。' }, before: afterApproval },
      { name: '还在待复核的不能撤销', params: { changeId: FIRST_PENDING_ID }, body: { reason: '先撤销' }, before: asAdmin, error: 3102 },
    ],
  })
}
