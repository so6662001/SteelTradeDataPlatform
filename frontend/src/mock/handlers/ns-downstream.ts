/* “非钢材下游准入与申报核对”（PG-O05，T-M1-20）要用、而别的 mock 文件没有覆盖的那一部分：参数中心里的三个对象。
 *
 *   - 规模档（非钢材）的分界值：规则型变更 NS_SCALE_BAND，只有一个对象 default（后端 NonSteelScaleBandChangeType）；
 *   - 申报核对的两个阈值：平台参数 other.declarationCheckMonths、other.declarationCheckSharePercent（后端 PlatformParams，
 *     归“其他参数”一组，这一组不须复核，提交以后直接进待生效）。
 *
 * 参数中心的十一个操作已经由 params.ts 登记（它只有“防反推参数”页的那些参数）。一个操作只能登记一个 mock，
 * 所以这里不重新登记，而是把已经登记的处理包一层：请求说的是上面三个对象（或者是它们的变更）才由这里回，
 * 别的原样交回原来的处理，原来的返回一个字不变。复核撤销申请的两个操作（approveParamChangeCancel、
 * rejectParamChangeCancel）params.ts 现在还没有登记：没登记时由这里登记（不是这里的变更回“数据不存在”），
 * 以后 params.ts 登记了就和别的操作一样包一层，两边谁先谁后都不冲突。两处例外是往原来的返回里“加”东西：
 *   - listParamChangeTypes 多返回 NS_SCALE_BAND 这个类型（后端也是把登记了的类型全部返回）；
 *   - listParams 只在 group=OTHER 时多返回那两个参数（原来这一组是空的）。不带 group 时不加：
 *     “防反推参数”“地区与标准仓库”两页都是不带 group 取全部，加了会改变它们在 mock 下看到的内容。
 * listParamChanges 只在请求里点明了这三个对象之一时由这里回；不带条件的列表里没有它们（同样是为了不动别的页面）。
 *
 * 示例数据：
 *   - 规模档的现行版本照原型 admin/ns-downstream.html 的 band：500 / 2000 / 10000 万元，版本 NSB-2026.11，
 *     2026-11-18 生效，林若彤提交、赵启明复核；这一页的数据写在页面自己的脚本里，这里是照抄的；
 *   - 两个阈值照原型的 chk：连续 3 个月、占比 10%（也是后端的默认值），没有改过。
 * 规则照后端的写：分界值是 1 到 9 个从小到大的正整数（万元，最大 10000000），JSON 数组和逗号分开两种写法都收；
 * 须复核的（规模档）提交后待复核，提交人自己不能复核（1530）；不须复核的（两个阈值）提交后直接待生效。
 * “复核通过后即生效”的在 mock 里当场生效（后端是生效任务在半分钟以内做），指定了生效时间的停在待生效。
 * 生效前撤销（后端 ParamChangeService.cancel、approveCancel、rejectCancel）：须复核的变更只是申请撤销，进入“撤销待复核”，
 * 仍算在途；申请人以外的另一人复核通过才算撤销（申请人自己复核报 1530），驳回（意见必填）回到待生效，可以再申请。
 * 不须复核的变更一个人就能撤销。“撤销待复核时到了生效时间照常生效”mock 里没有做（mock 里没有到时间生效这回事）。 */
import type {
  ParamChange,
  ParamChangeDetail,
  ParamChangeStatus,
  ParamChangeType,
  ParamInFlight,
  ParamItem,
  ParamObject,
  ParamVersion,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockDefinition, type MockExample, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

export const NS_BAND_TYPE = 'NS_SCALE_BAND'
export const NS_BAND_TYPE_NAME = '规模档（非钢材）分界值'
export const NS_BAND_KEY = 'default'
export const PLATFORM_PARAM = 'PLATFORM_PARAM'
export const CHECK_MONTHS_CODE = 'other.declarationCheckMonths'
export const CHECK_SHARE_CODE = 'other.declarationCheckSharePercent'

/* 照原型页面脚本里的 band 和 chk */
export const PROTO_BAND = { ver: 'NSB-2026.11', at: '2026-11-18', cuts: [500, 2000, 10000], by: '林若彤', reviewer: '赵启明' }
export const PROTO_CHECK = { months: 3, pct: 10 }

const MAX_BOUNDARIES = 9
const MAX_BOUNDARY_WAN = 10_000_000
const MAX_EFFECTIVE_AHEAD_DAYS = 366
const DAY_MS = 24 * 3600 * 1000

interface MockObject {
  paramType: string
  objectKey: string
  typeName: string
  name: string
  /** 现行的内容（接口里的写法） */
  value: string
  defaultValue: string
  versionNo: number
  effectiveFrom?: string
  reviewRequired: boolean
  /** 整数参数的范围和单位；规模档没有 */
  min?: number
  max?: number
  unit?: string
  numberPrefix: string
}

interface MockState {
  me: string
  seq: number
  objects: MockObject[]
  changes: ParamChangeDetail[]
}

let state: MockState | null = null

const at = (date: string, time: string): string => `${date}T${time}+08:00`
const now = (): string => at(proto<string>('M.TODAY'), '14:30:00')

/** 规模档分界值的检查，和后端 NonSteelScaleBands.parse 一样；不合要求返回 null */
export function parseBoundaries(raw: string | undefined): number[] | null {
  const text = (raw ?? '').trim().replace(/^\[(.*)\]$/, '$1')
  if (!text) return null
  const parts = text.split(/[,，]/).map((s) => s.trim())
  if (parts.length > MAX_BOUNDARIES || parts.some((s) => !/^\d+$/.test(s))) return null
  const list = parts.map(Number)
  if (list.some((n, i) => n <= 0 || n > MAX_BOUNDARY_WAN || (i > 0 && n <= list[i - 1]))) return null
  return list
}

const describeBand = (value: string): string => `分界值（万元）：${(parseBoundaries(value) ?? []).join('、')}`

function labelOf(o: MockObject, value: string): string {
  return o.paramType === NS_BAND_TYPE ? describeBand(value) : `${value}${o.unit === '%' ? '%' : ` ${o.unit}`}`
}

function load(): MockState {
  const band: MockObject = { paramType: NS_BAND_TYPE, objectKey: NS_BAND_KEY, typeName: NS_BAND_TYPE_NAME, name: NS_BAND_TYPE_NAME, value: JSON.stringify(PROTO_BAND.cuts), defaultValue: '[500,2000,10000]', versionNo: 1, effectiveFrom: at(PROTO_BAND.at, '00:00:00'), reviewRequired: true, numberPrefix: 'NSB' }
  const months: MockObject = { paramType: PLATFORM_PARAM, objectKey: CHECK_MONTHS_CODE, typeName: '平台参数', name: '申报核对的阈值（连续月数）', value: String(PROTO_CHECK.months), defaultValue: '3', versionNo: 0, reviewRequired: false, min: 1, max: 24, unit: '个月', numberPrefix: 'CHG' }
  const share: MockObject = { paramType: PLATFORM_PARAM, objectKey: CHECK_SHARE_CODE, typeName: '平台参数', name: '申报核对的阈值（占比）', value: String(PROTO_CHECK.pct), defaultValue: '10', versionNo: 0, reviewRequired: false, min: 1, max: 100, unit: '%', numberPrefix: 'CHG' }
  const first: ParamChange = {
    changeId: '7420000000000000001',
    changeNo: PROTO_BAND.ver,
    paramType: NS_BAND_TYPE,
    paramTypeName: NS_BAND_TYPE_NAME,
    objectKey: NS_BAND_KEY,
    objectName: NS_BAND_TYPE_NAME,
    status: 'EFFECTIVE',
    direction: 'ADJUST',
    afterLabel: describeBand(band.value),
    reason: '非钢材规模档的初始档位',
    effectiveMode: 'AT_TIME',
    effectiveAt: at(PROTO_BAND.at, '00:00:00'),
    announceDays: 0,
    reviewRequired: true,
    versionNo: 1,
    submitterName: PROTO_BAND.by,
    submittedAt: at('2026-11-10', '10:00:00'),
    submittedByMe: false,
    reviewerName: PROTO_BAND.reviewer,
    reviewedAt: at('2026-11-11', '15:00:00'),
    activatedAt: at(PROTO_BAND.at, '00:00:00'),
    canApprove: false,
    canWithdraw: false,
    canCancel: false,
  }
  return { me: '', seq: 1, objects: [band, months, share], changes: [{ change: first, afterValue: band.value }] }
}

const data = (): MockState => (state ??= load())

/** 把示例数据恢复成刚打开页面的样子 */
export function resetNsDownstreamMock(): void {
  state = null
}

/** 把一条变更的提交人改成另一个人。mock 里登录的人只有一个，示例和测试用它演示“提交人和复核人不是同一个人” */
export function setNsParamMockSubmitter(changeId: string, name: string): void {
  const d = data().changes.find((x) => x.change.changeId === changeId)
  if (d) d.change.submitterName = name
}

/** 把一条变更直接改成某个状态（例如已经复核通过、等生效日期）。示例和测试用 */
export function setNsParamMockStatus(changeId: string, status: ParamChangeStatus): void {
  const d = data().changes.find((x) => x.change.changeId === changeId)
  if (d) d.change.status = status
}

/** 把一条变更的撤销申请人改成另一个人。mock 里登录的人只有一个，示例和测试用它演示“申请撤销的人和复核撤销的人不是同一个人” */
export function setNsParamMockCancelApplicant(changeId: string, name: string): void {
  const d = data().changes.find((x) => x.change.changeId === changeId)
  if (d) d.change.cancelApplicantName = name
}

/** 把申报核对的两个阈值改成须复核（或改回不须复核）。后端现在登记成不须复核；测试用它看“后端改成须复核以后”页面怎么走 */
export function setNsCheckMockReviewRequired(required: boolean): void {
  data()
    .objects.filter((o) => o.paramType === PLATFORM_PARAM)
    .forEach((o) => (o.reviewRequired = required))
}

/** 把规模档现行的版本去掉，回到“从来没有调整过、用的是默认值”的样子（真实环境刚装好就是这样）。测试用 */
export function clearNsBandMockVersions(): void {
  const st = data()
  st.changes = st.changes.filter((d) => d.change.paramType !== NS_BAND_TYPE)
  const band = st.objects[0]
  band.value = band.defaultValue
  band.versionNo = 0
  delete band.effectiveFrom
}

function refresh(st: MockState, d: ParamChangeDetail): ParamChangeDetail {
  const c = d.change
  c.submittedByMe = c.submitterName === st.me
  c.canApprove = c.status === 'IN_REVIEW' && !c.submittedByMe
  c.canWithdraw = c.status === 'IN_REVIEW' && c.submittedByMe
  c.canCancel = c.status === 'PENDING_EFFECTIVE'
  c.canReviewCancel = c.status === 'CANCEL_REVIEW' && c.cancelApplicantName !== st.me
  return d
}

function requireAdmin(): MockState {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, '未登录或登录已失效，请重新登录')
  if (s.portal !== 'admin') throw mockError(1102, '没有权限执行这个操作')
  const st = data()
  st.me = proto<string>('STP.PORTALS.admin.user')
  st.changes.forEach((d) => refresh(st, d))
  return st
}

/** 这个对象归不归这里管。不看会话：归这里管的才由这里查登录和权限，别的交回原来的处理去查 */
const objectOf = (paramType: string | undefined, objectKey: string | undefined): MockObject | undefined => data().objects.find((o) => o.paramType === paramType && o.objectKey === objectKey)
const changeOf = (changeId: string | undefined): ParamChangeDetail | undefined => data().changes.find((d) => d.change.changeId === changeId)

const IN_FLIGHT: ParamChangeStatus[] = ['IN_REVIEW', 'PENDING_EFFECTIVE', 'CANCEL_REVIEW']

function inFlightOf(st: MockState, o: MockObject): ParamInFlight | undefined {
  const d = st.changes.find((x) => x.change.paramType === o.paramType && x.change.objectKey === o.objectKey && IN_FLIGHT.includes(x.change.status))
  if (!d) return undefined
  const f: ParamInFlight = { changeId: d.change.changeId, changeNo: d.change.changeNo, status: d.change.status, afterValue: d.afterValue, afterLabel: d.change.afterLabel, submittedByMe: d.change.submittedByMe }
  if (d.change.effectiveAt) f.effectiveAt = d.change.effectiveAt
  return f
}

function toObject(st: MockState, o: MockObject): ParamObject {
  const object: ParamObject = { paramType: o.paramType, objectKey: o.objectKey, objectName: o.name, versionNo: o.versionNo, value: o.value, valueLabel: labelOf(o, o.value) }
  if (o.effectiveFrom) object.effectiveFrom = o.effectiveFrom
  const flight = inFlightOf(st, o)
  if (flight) object.inFlight = flight
  return object
}

function toItem(st: MockState, o: MockObject): ParamItem {
  const item: ParamItem = {
    code: o.objectKey,
    group: 'OTHER',
    groupName: '其他参数',
    name: o.name,
    valueType: 'INTEGER',
    value: o.value,
    valueLabel: labelOf(o, o.value),
    defaultValue: o.defaultValue,
    unit: o.unit,
    min: String(o.min),
    max: String(o.max),
    reviewRequired: o.reviewRequired,
    announceBeforeEffective: false,
    effect: 'IMMEDIATE',
    tentative: true,
    usingDefault: o.versionNo === 0,
    versionNo: o.versionNo,
    canSubmit: true,
  }
  if (o.effectiveFrom) item.effectiveFrom = o.effectiveFrom
  const flight = inFlightOf(st, o)
  if (flight) item.inFlight = flight
  return item
}

function requireStatus(d: ParamChangeDetail, status: ParamChangeStatus, action: string): void {
  if (d.change.status !== status) throw mockError(3102, `这条变更现在不能${action}，请刷新后重试`, 409)
}

/** 到生效时间了：现行的版本被取代，这一条成为现行的 */
function activate(st: MockState, d: ParamChangeDetail, when: string): void {
  const o = objectOf(d.change.paramType, d.change.objectKey)!
  st.changes.filter((x) => x !== d && x.change.paramType === o.paramType && x.change.objectKey === o.objectKey && x.change.status === 'EFFECTIVE').forEach((x) => Object.assign(x.change, { status: 'SUPERSEDED', supersededAt: when }))
  o.value = d.afterValue
  o.versionNo += 1
  o.effectiveFrom = when
  Object.assign(d.change, { status: 'EFFECTIVE', activatedAt: when, versionNo: o.versionNo })
}

/** 已有在途的变更时的提示，照后端 ParamChangeService.inFlightMessage：按那一条的状态说该怎么办 */
function inFlightMessage(status: ParamChangeStatus): string {
  if (status === 'PENDING_EFFECTIVE') return '这个对象已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交'
  if (status === 'CANCEL_REVIEW') return '这个对象已有一条复核通过、还没有生效的变更，它的撤销申请正在等另一人复核，撤销复核通过以后才能重新提交'
  return '这个对象已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的'
}

/** 申请生效前撤销。须复核的进入撤销待复核，变更单上只留最近一次申请；不须复核的直接撤销 */
function requestCancel(st: MockState, d: ParamChangeDetail, reason: string): void {
  const c = d.change
  if (!c.reviewRequired) {
    Object.assign(c, { status: 'WITHDRAWN', withdrawnByName: st.me, withdrawnAt: now(), withdrawReason: reason })
    return
  }
  Object.assign(c, { status: 'CANCEL_REVIEW', cancelStatus: 'APPLIED', cancelApplicantName: st.me, cancelAppliedAt: now(), cancelReason: reason })
  delete c.cancelReviewerName
  delete c.cancelReviewedAt
  delete c.cancelReviewComment
}

/** 复核撤销申请的前提，先后照后端：现在是撤销待复核；不是申请撤销的人自己 */
function requireCancelReviewer(st: MockState, d: ParamChangeDetail): void {
  requireStatus(d, 'CANCEL_REVIEW', '复核撤销')
  if (d.change.cancelApplicantName === st.me) throw mockError(1530, '申请撤销的人不能复核自己提出的撤销申请，要由另一人复核', 403)
}

function normalize(o: MockObject, raw: string): string {
  if (o.paramType === NS_BAND_TYPE) {
    const list = parseBoundaries(raw)
    if (!list) throw mockError(2530, `分界值要填 1 到 ${MAX_BOUNDARIES} 个从小到大的正整数（万元），最大 ${MAX_BOUNDARY_WAN}`)
    return JSON.stringify(list)
  }
  const value = Number(raw)
  if (!/^\d+$/.test(raw ?? '') || value < o.min! || value > o.max!) throw mockError(2530, `${o.name}要填 ${o.min} 到 ${o.max} 之间的整数`)
  return String(value)
}

function submit(st: MockState, o: MockObject, body: OperationTypes['submitParamChange']['body']): ParamChangeDetail {
  /* 检查的先后照后端：原因、取值、和现行值相同、生效时间、在途互斥 */
  if (!body.reason?.trim()) throw mockError(2002, '请填写变更原因')
  const value = normalize(o, body.value)
  if (value === o.value) throw mockError(3532, '新的取值和现行的取值相同', 409)
  if (body.effectiveMode === 'AT_TIME') {
    const when = Date.parse(body.effectiveAt ?? '')
    if (Number.isNaN(when)) throw mockError(2531, '指定时间生效的要填生效时间')
    if (when <= Date.now()) throw mockError(2531, '生效时间要晚于现在')
    if (when > Date.now() + MAX_EFFECTIVE_AHEAD_DAYS * DAY_MS) throw mockError(2531, `生效时间最晚是 ${MAX_EFFECTIVE_AHEAD_DAYS} 天以后`)
  }
  const flight = inFlightOf(st, o)
  if (flight) throw mockError(3531, inFlightMessage(flight.status), 409)
  st.seq += 1
  const stamp = now()
  const change: ParamChange = {
    changeId: String(7420000000000000000n + BigInt(st.seq)),
    changeNo: `${o.numberPrefix}-${stamp.slice(0, 10).replaceAll('-', '')}-${String(st.seq).padStart(2, '0')}`,
    paramType: o.paramType,
    paramTypeName: o.typeName,
    objectKey: o.objectKey,
    objectName: o.name,
    status: o.reviewRequired ? 'IN_REVIEW' : 'PENDING_EFFECTIVE',
    direction: 'ADJUST',
    beforeLabel: labelOf(o, o.value),
    afterLabel: labelOf(o, value),
    reason: body.reason,
    effectiveMode: body.effectiveMode,
    announceDays: 0,
    reviewRequired: o.reviewRequired,
    submitterName: st.me,
    submittedAt: stamp,
    submittedByMe: true,
    canApprove: false,
    canWithdraw: false,
    canCancel: false,
  }
  if (body.effectiveMode === 'AT_TIME') change.effectiveAt = body.effectiveAt
  const detail: ParamChangeDetail = { change, beforeValue: o.value, afterValue: value }
  st.changes.unshift(detail)
  if (!o.reviewRequired && body.effectiveMode === 'ON_APPROVAL') {
    change.effectiveAt = stamp
    activate(st, detail, stamp)
  }
  return refresh(st, detail)
}

type Handler<K extends keyof OperationTypes & string> = MockDefinition<OperationTypes[K]>['handler']

/** 把已经登记的处理包一层，再补上这里的示例请求（一致性测试会拿它们核对返回的结构） */
function extend<K extends keyof OperationTypes & string>(mocks: MockRegistry<OperationTypes>, operationId: K, wrap: (base: Handler<K>) => Handler<K>, examples: MockExample<OperationTypes[K]>[]): void {
  const def = mocks.get(operationId) as unknown as MockDefinition<OperationTypes[K]> | undefined
  if (!def) throw new Error(`${operationId} 还没有登记 mock：nsDownstreamMocks 要排在 paramsMocks 后面`)
  def.handler = wrap(def.handler)
  def.examples.push(...examples)
}

/** 已经登记了的包一层；还没有登记的由这里登记，不是这里的变更回“数据不存在”（和 params.ts 对不认识的变更的回法一样） */
function extendOrDefine<K extends keyof OperationTypes & string>(mocks: MockRegistry<OperationTypes>, operationId: K, wrap: (base: Handler<K>) => Handler<K>, examples: MockExample<OperationTypes[K]>[]): void {
  if (mocks.get(operationId)) {
    extend(mocks, operationId, wrap, examples)
    return
  }
  const base: Handler<K> = () => {
    requireAdmin()
    throw mockError(3101, '数据不存在')
  }
  mocks.define(operationId, { handler: wrap(base), examples } as MockDefinition<OperationTypes[K]>)
}

const BAND = { paramType: NS_BAND_TYPE, objectKey: NS_BAND_KEY }
const MONTHS = { paramType: PLATFORM_PARAM, objectKey: CHECK_MONTHS_CODE }
const FIRST_BAND_CHANGE = '7420000000000000001'
/** 示例数据恢复以后提交的第一条变更的标识 */
export const NS_NEXT_CHANGE = '7420000000000000002'

const asAdmin = (): void => {
  resetNsDownstreamMock()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}

/** 生效时间用的：从现在起若干天以后的零点（东八区） */
export function nsMockDayAfter(days: number): string {
  const d = new Date(Date.now() + days * DAY_MS + 8 * 3600 * 1000)
  return `${d.toISOString().slice(0, 10)}T00:00:00+08:00`
}

const bandBody = (): OperationTypes['submitParamChange']['body'] => ({ ...BAND, value: '[300,1000,5000]', reason: '第 1 档企业占比过高，区分度不够', effectiveMode: 'AT_TIME', effectiveAt: nsMockDayAfter(30) })

/** 示例和测试里用：恢复示例数据，再提交一条规模档的调整；by 给了就把提交人改成那个人 */
export function withNsBandMockChange(by?: string): void {
  asAdmin()
  const st = requireAdmin()
  submit(st, st.objects[0], bandBody())
  if (by) setNsParamMockSubmitter(NS_NEXT_CHANGE, by)
}

const CANCEL_REASON = '分界值还要再核一遍，先撤销。'

/** 示例和测试里用：恢复示例数据，赵启明提交、当前的人复核通过了一条规模档的调整，等生效日期 */
export function withNsBandMockPendingEffective(): void {
  withNsBandMockChange('赵启明')
  const st = requireAdmin()
  Object.assign(changeOf(NS_NEXT_CHANGE)!.change, { status: 'PENDING_EFFECTIVE', reviewerName: st.me, reviewedAt: now() })
}

/** 示例和测试里用：在上面的基础上申请了生效前撤销，等另一人复核。applicant 给了就把申请人改成那个人（当前的人就能复核） */
export function withNsBandMockCancelRequest(applicant?: string): void {
  withNsBandMockPendingEffective()
  requestCancel(requireAdmin(), changeOf(NS_NEXT_CHANGE)!, CANCEL_REASON)
  if (applicant) setNsParamMockCancelApplicant(NS_NEXT_CHANGE, applicant)
}

export function nsDownstreamMocks(mocks: MockRegistry<OperationTypes>): void {
  const BAND_BODY = bandBody()

  extend(
    mocks,
    'listParamChangeTypes',
    (base) => async (req) => {
      const types = await base(req)
      const mine: ParamChangeType = { paramType: NS_BAND_TYPE, name: NS_BAND_TYPE_NAME, kind: 'RULE', canSubmit: true, canReview: true }
      return [...types, mine]
    },
    [],
  )

  extend(
    mocks,
    'listParams',
    (base) => async (req) => {
      const list = await base(req)
      if (req.params.group !== 'OTHER') return list
      const st = requireAdmin()
      return { ...list, items: [...list.items, ...st.objects.filter((o) => o.paramType === PLATFORM_PARAM).map((o) => toItem(st, o))] }
    },
    [{ name: '其他参数：申报核对的两个阈值', params: { group: 'OTHER' }, before: asAdmin }],
  )

  extend(
    mocks,
    'getParamObject',
    (base) => (req) => {
      const o = objectOf(req.params.paramType, req.params.objectKey)
      if (!o) return base(req)
      return toObject(requireAdmin(), o)
    },
    [
      { name: '规模档（非钢材）现行的分界值', params: BAND, before: asAdmin },
      { name: '规模档有待复核的调整', params: BAND, before: () => withNsBandMockChange() },
      { name: '规模档有撤销待复核的调整（仍算在途）', params: BAND, before: () => withNsBandMockCancelRequest() },
      { name: '申报核对的连续月数', params: MONTHS, before: asAdmin },
      { name: '规模档：没有登录', params: BAND, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  )

  extend(
    mocks,
    'listParamVersions',
    (base) => (req) => {
      const o = objectOf(req.params.paramType, req.params.objectKey)
      if (!o) return base(req)
      return requireAdmin()
        .changes.filter((d) => d.change.paramType === o.paramType && d.change.objectKey === o.objectKey && (d.change.status === 'EFFECTIVE' || d.change.status === 'SUPERSEDED'))
        .map((d): ParamVersion => {
          const v: ParamVersion = { versionNo: d.change.versionNo ?? 1, value: d.afterValue, valueLabel: d.change.afterLabel, status: d.change.status, effectiveFrom: d.change.activatedAt ?? d.change.submittedAt, changeId: d.change.changeId, changeNo: d.change.changeNo }
          if (d.change.supersededAt) v.supersededAt = d.change.supersededAt
          return v
        })
    },
    [
      { name: '规模档生效过一版', params: BAND, before: asAdmin },
      { name: '申报核对的连续月数没有改过', params: MONTHS, before: asAdmin },
    ],
  )

  extend(
    mocks,
    'listParamChanges',
    (base) => (req) => {
      const o = objectOf(req.params.paramType, req.params.objectKey)
      if (!o) return base(req)
      const items = requireAdmin()
        .changes.map((d) => d.change)
        .filter((c) => c.paramType === o.paramType && c.objectKey === o.objectKey)
        .filter((c) => !req.params.status || c.status === req.params.status || (req.params.status === 'PENDING_EFFECTIVE' && c.status === 'CANCEL_REVIEW'))
        .filter((c) => req.params.scope !== 'TO_REVIEW' || c.canApprove || c.canReviewCancel)
        .filter((c) => req.params.scope !== 'MINE' || c.submittedByMe)
      return { items }
    },
    [
      { name: '规模档的变更记录', params: BAND, before: asAdmin },
      { name: '规模档待我复核的', params: { ...BAND, scope: 'TO_REVIEW' }, before: () => withNsBandMockChange('赵启明') },
      { name: '规模档待我复核的：别人提出的撤销申请', params: { ...BAND, scope: 'TO_REVIEW' }, before: () => withNsBandMockCancelRequest('赵启明') },
    ],
  )

  extend(
    mocks,
    'getParamChange',
    (base) => (req) => {
      if (!changeOf(req.params.changeId)) return base(req)
      requireAdmin()
      return changeOf(req.params.changeId)!
    },
    [
      { name: '规模档现行版本的那一条变更', params: { changeId: FIRST_BAND_CHANGE }, before: asAdmin },
      { name: '规模档待复核的调整', params: { changeId: NS_NEXT_CHANGE }, before: () => withNsBandMockChange() },
      { name: '规模档撤销待复核的调整：带撤销申请', params: { changeId: NS_NEXT_CHANGE }, before: () => withNsBandMockCancelRequest('赵启明') },
    ],
  )

  extend(
    mocks,
    'submitParamChange',
    (base) => (req) => {
      const o = objectOf(req.body?.paramType, req.body?.objectKey)
      if (!o) return base(req)
      return submit(requireAdmin(), o, req.body)
    },
    [
      { name: '调整规模档，指定生效日期，待复核', body: BAND_BODY, before: asAdmin },
      { name: '规模档：分界值不是从小到大', body: { ...BAND_BODY, value: '[2000,500,10000]' }, before: asAdmin, error: 2530 },
      { name: '规模档：和现行的一样', body: { ...BAND_BODY, value: '500,2000,10000' }, before: asAdmin, error: 3532 },
      { name: '规模档：生效日期已经过了', body: { ...BAND_BODY, effectiveAt: nsMockDayAfter(-1) }, before: asAdmin, error: 2531 },
      { name: '规模档：已经有一条在途的调整', body: { ...BAND_BODY, value: '[400,1000]' }, before: () => withNsBandMockChange(), error: 3531 },
      { name: '规模档：撤销待复核的调整也算在途', body: { ...BAND_BODY, value: '[400,1000]' }, before: () => withNsBandMockCancelRequest(), error: 3531 },
      { name: '规模档：没有填原因', body: { ...BAND_BODY, reason: ' ' }, before: asAdmin, error: 2002 },
      { name: '申报核对的连续月数：不须复核，提交即生效', body: { ...MONTHS, value: '4', reason: '3 个月太短，季节性的品类会被误列', effectiveMode: 'ON_APPROVAL' }, before: asAdmin },
      { name: '申报核对的连续月数：超出范围', body: { ...MONTHS, value: '25', reason: '试一下', effectiveMode: 'ON_APPROVAL' }, before: asAdmin, error: 2530 },
    ],
  )

  extend(
    mocks,
    'approveParamChange',
    (base) => (req) => {
      const d = changeOf(req.params.changeId)
      if (!d) return base(req)
      const st = requireAdmin()
      if (d.change.submittedByMe) throw mockError(1530, '提交人不能复核自己提交的变更', 403)
      requireStatus(d, 'IN_REVIEW', '复核')
      const reviewedAt = now()
      Object.assign(d.change, { status: 'PENDING_EFFECTIVE', reviewerName: st.me, reviewedAt })
      if (req.body?.comment) d.change.reviewComment = req.body.comment
      if (d.change.effectiveMode === 'ON_APPROVAL') {
        d.change.effectiveAt = reviewedAt
        activate(st, d, reviewedAt)
      }
      return refresh(st, d)
    },
    [
      { name: '复核通过别人提交的规模档调整，等生效日期', params: { changeId: NS_NEXT_CHANGE }, body: {}, before: () => withNsBandMockChange('赵启明') },
      { name: '复核自己提交的规模档调整', params: { changeId: NS_NEXT_CHANGE }, body: {}, before: () => withNsBandMockChange(), error: 1530 },
    ],
  )

  extend(
    mocks,
    'rejectParamChange',
    (base) => (req) => {
      const d = changeOf(req.params.changeId)
      if (!d) return base(req)
      const st = requireAdmin()
      if (!req.body.comment?.trim()) throw mockError(2002, '请填写驳回的意见')
      if (d.change.submittedByMe) throw mockError(1530, '提交人不能复核自己提交的变更', 403)
      requireStatus(d, 'IN_REVIEW', '复核')
      Object.assign(d.change, { status: 'REJECTED', reviewerName: st.me, reviewedAt: now(), reviewComment: req.body.comment })
      return refresh(st, d)
    },
    [
      { name: '驳回别人提交的规模档调整', params: { changeId: NS_NEXT_CHANGE }, body: { comment: '分界值的依据不充分。' }, before: () => withNsBandMockChange('赵启明') },
      { name: '驳回规模档调整没有填意见', params: { changeId: NS_NEXT_CHANGE }, body: { comment: '' }, before: () => withNsBandMockChange('赵启明'), error: 2002 },
    ],
  )

  extend(
    mocks,
    'withdrawParamChange',
    (base) => (req) => {
      const d = changeOf(req.params.changeId)
      if (!d) return base(req)
      const st = requireAdmin()
      if (!d.change.submittedByMe) throw mockError(1102, '只有提交人能撤回')
      requireStatus(d, 'IN_REVIEW', '撤回')
      Object.assign(d.change, { status: 'WITHDRAWN', withdrawnByName: st.me, withdrawnAt: now() })
      return refresh(st, d)
    },
    [
      { name: '提交人撤回规模档调整', params: { changeId: NS_NEXT_CHANGE }, before: () => withNsBandMockChange() },
      { name: '不是提交人撤回规模档调整', params: { changeId: NS_NEXT_CHANGE }, before: () => withNsBandMockChange('赵启明'), error: 1102 },
    ],
  )

  extend(
    mocks,
    'cancelParamChange',
    (base) => (req) => {
      const d = changeOf(req.params.changeId)
      if (!d) return base(req)
      const st = requireAdmin()
      requireStatus(d, 'PENDING_EFFECTIVE', '撤销')
      if (!req.body.reason?.trim()) throw mockError(2002, '请填写撤销的原因')
      requestCancel(st, d, req.body.reason)
      return refresh(st, d)
    },
    [
      { name: '申请生效前撤销规模档调整，进入撤销待复核', params: { changeId: NS_NEXT_CHANGE }, body: { reason: CANCEL_REASON }, before: withNsBandMockPendingEffective },
      { name: '申请撤销规模档调整没有填原因', params: { changeId: NS_NEXT_CHANGE }, body: { reason: ' ' }, before: withNsBandMockPendingEffective, error: 2002 },
      { name: '还在待复核的规模档调整不能撤销', params: { changeId: NS_NEXT_CHANGE }, body: { reason: '先撤销' }, before: () => withNsBandMockChange(), error: 3102 },
      { name: '已经在撤销待复核的不能再申请', params: { changeId: NS_NEXT_CHANGE }, body: { reason: '再申请一次' }, before: () => withNsBandMockCancelRequest(), error: 3102 },
    ],
  )

  extendOrDefine(
    mocks,
    'approveParamChangeCancel',
    (base) => (req) => {
      const d = changeOf(req.params.changeId)
      if (!d) return base(req)
      const st = requireAdmin()
      requireCancelReviewer(st, d)
      const c = d.change
      /* 照后端：撤销的人记申请人，撤销的原因记申请时填的 */
      Object.assign(c, { status: 'WITHDRAWN', cancelStatus: 'APPROVED', cancelReviewerName: st.me, cancelReviewedAt: now(), withdrawnByName: c.cancelApplicantName, withdrawnAt: now(), withdrawReason: c.cancelReason })
      if (req.body?.comment?.trim()) c.cancelReviewComment = req.body.comment
      return refresh(st, d)
    },
    [
      { name: '复核通过别人提出的规模档撤销申请，变更撤销', params: { changeId: NS_NEXT_CHANGE }, body: {}, before: () => withNsBandMockCancelRequest('赵启明') },
      { name: '申请撤销的人复核自己的撤销申请', params: { changeId: NS_NEXT_CHANGE }, body: {}, before: () => withNsBandMockCancelRequest(), error: 1530 },
      { name: '没有申请撤销的规模档调整不能复核撤销', params: { changeId: NS_NEXT_CHANGE }, body: {}, before: withNsBandMockPendingEffective, error: 3102 },
    ],
  )

  extendOrDefine(
    mocks,
    'rejectParamChangeCancel',
    (base) => (req) => {
      const d = changeOf(req.params.changeId)
      if (!d) return base(req)
      const st = requireAdmin()
      requireCancelReviewer(st, d)
      if (!req.body.comment?.trim()) throw mockError(2002, '请填写驳回撤销的意见')
      Object.assign(d.change, { status: 'PENDING_EFFECTIVE', cancelStatus: 'REJECTED', cancelReviewerName: st.me, cancelReviewedAt: now(), cancelReviewComment: req.body.comment })
      return refresh(st, d)
    },
    [
      { name: '驳回别人提出的规模档撤销申请，回到待生效', params: { changeId: NS_NEXT_CHANGE }, body: { comment: '新档位已经和业务方对过，按原定时间生效。' }, before: () => withNsBandMockCancelRequest('赵启明') },
      { name: '驳回规模档撤销申请没有填意见', params: { changeId: NS_NEXT_CHANGE }, body: { comment: ' ' }, before: () => withNsBandMockCancelRequest('赵启明'), error: 2002 },
      { name: '申请撤销的人驳回自己的撤销申请', params: { changeId: NS_NEXT_CHANGE }, body: { comment: '不撤了' }, before: () => withNsBandMockCancelRequest(), error: 1530 },
    ],
  )
}
