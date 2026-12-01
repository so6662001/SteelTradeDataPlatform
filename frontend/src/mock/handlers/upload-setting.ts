/* 上传设置与粒度（T-M2-03）的 mock：下游经销端“上传设置”页（PG-D05）的“上传粒度”区块。
 *
 * 示例数据照抄原型页面 docs/prototype/downstream/upload-settings.html 的页面脚本（两个来源系统：SRC-HQ 行级、SRC-WX 日汇总，
 * 一条已生效的切换记录）。这些数据只写在那个页面文件里，公共脚本里没有，proto() 取不到，所以抄在这里。
 * 原型没有的字段（切换的标识）是编的；沙箱环境原型没有，这里两个来源系统都是行级、没有切换记录。
 *
 * 和原型页面不一样的地方（规则以后端为准）：
 *   - 原型的切换记录里有“登记来源系统，初始粒度：行级模式”“入驻时选择：行级模式”两种行；后端的切换记录只有提交过的切换，
 *     初始粒度不是一次切换（没有切换过的来源系统就是行级，起始日期见 grainEffectiveFrom）；
 *   - 原型的状态写“已撤销”；后端照 PRD 04 的 SM-10 是 CANCELLED（已取消）；
 *   - 原型的“日均上传量”一列、“连续维度取值方式”“焊管、镀锌管的规格写法”两项设置，后端这一批没有；
 *   - 价格上传的开关和范围是 T-M2-05 的，不在这里。
 * 提交、撤销会改这里的内存状态，刷新页面就恢复。 */
import type { AccessEnv, UploadSettingGrain, UploadSettingGrainSource, UploadSettingGrainSwitch } from '@/api/sdp-downstream-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'
import { mockSessionOf } from './session'

interface MockSource {
  env: AccessEnv
  sourceSystem: string
  sourceSystemName: string
  /** 登记来源系统的那一天：没有切换过时，粒度从这一天起算 */
  registeredOn: string
}

const MAX_PER_MONTH = 1
const NOT_LOGGED_IN = '未登录或登录已失效'
const FORBIDDEN = '没有权限执行该操作'

const SOURCES: MockSource[] = [
  { env: 'PROD', sourceSystem: 'SRC-HQ', sourceSystemName: '总部 ERP', registeredOn: '2025-09-26' },
  { env: 'PROD', sourceSystem: 'SRC-WX', sourceSystemName: '无锡分公司进销存', registeredOn: '2026-09-22' },
  { env: 'SANDBOX', sourceSystem: 'SRC-HQ', sourceSystemName: '总部 ERP', registeredOn: '2026-09-21' },
  { env: 'SANDBOX', sourceSystem: 'SRC-WX', sourceSystemName: '无锡分公司进销存', registeredOn: '2026-09-21' },
]

let switches: UploadSettingGrainSwitch[] | null = null
let seq = 0

const today = (): string => proto<string>('M.TODAY')
const addDays = (date: string, n: number): string => proto<(d: string, n: number) => string>('STP.addDays')(date, n)
const me = (): string => mockSessionOf('downstream').userName

/** 还原成示例数据开始时的样子：原型的切换记录里唯一一条真正的切换 */
export function resetUploadSettingMock(): void {
  switches = [
    {
      switchId: '7630000000000000001',
      env: 'PROD',
      sourceSystem: 'SRC-WX',
      fromGrain: 'LINE',
      toGrain: 'DAILY_SUMMARY',
      effectiveDate: '2026-10-01',
      status: 'ACTIVE',
      cancellable: false,
      submittedAt: '2026-09-24T10:32:00+08:00',
      submittedByName: me(),
    },
  ]
  seq = 0
}

function all(): UploadSettingGrainSwitch[] {
  if (!switches) resetUploadSettingMock()
  return switches!
}

function requireDownstream(): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== 'downstream') throw mockError(1102, FORBIDDEN)
}

const asDownstream = (): void => {
  resetUploadSettingMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
}

/** 一个来源系统没有取消的切换，生效日期早的在前 */
const liveOf = (env: AccessEnv, sourceSystem: string): UploadSettingGrainSwitch[] =>
  all()
    .filter((s) => s.env === env && s.sourceSystem === sourceSystem && s.status !== 'CANCELLED')
    .sort((a, b) => a.effectiveDate.localeCompare(b.effectiveDate))

/** 某个业务日期当时用的粒度：生效日期不晚于这一天的最后一条切换的目标粒度；没有就是行级 */
function grainAt(env: AccessEnv, sourceSystem: string, date: string): UploadSettingGrain {
  const hit = liveOf(env, sourceSystem).filter((s) => s.effectiveDate <= date).pop()
  return hit ? hit.toGrain : 'LINE'
}

const thisMonth = (env: AccessEnv, sourceSystem: string): number =>
  all().filter((s) => s.env === env && s.sourceSystem === sourceSystem && s.submittedAt.slice(0, 7) === today().slice(0, 7)).length

function sourceView(src: MockSource): UploadSettingGrainSource {
  const live = liveOf(src.env, src.sourceSystem)
  const current = live.filter((s) => s.effectiveDate <= today()).pop()
  const pending = live.find((s) => s.status === 'PENDING')
  const used = thisMonth(src.env, src.sourceSystem)
  const view: UploadSettingGrainSource = {
    sourceSystem: src.sourceSystem,
    sourceSystemName: src.sourceSystemName,
    grain: current ? current.toGrain : 'LINE',
    grainEffectiveFrom: current ? current.effectiveDate : src.registeredOn,
    switchesThisMonth: used,
    canSwitch: !pending && used < MAX_PER_MONTH,
  }
  if (pending) view.pendingSwitch = pending
  return view
}

export function uploadSettingMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listDownstreamUploadSettingGrains', {
    handler({ params }) {
      requireDownstream()
      return {
        env: params.env,
        earliestEffectiveDate: addDays(today(), 1),
        maxSwitchesPerMonth: MAX_PER_MONTH,
        items: SOURCES.filter((s) => s.env === params.env).map(sourceView),
      }
    },
    examples: [
      { name: '正式环境', params: { env: 'PROD' }, before: asDownstream },
      { name: '沙箱环境', params: { env: 'SANDBOX' }, before: asDownstream },
      { name: '没有登录', params: { env: 'PROD' }, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '上游厂家端的人拿不到', params: { env: 'PROD' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('listDownstreamUploadSettingGrainSwitches', {
    handler({ params }) {
      requireDownstream()
      const size = params.pageSize ?? 20
      if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '请求参数格式不正确：pageSize')
      const from = params.cursor === undefined ? 0 : Number(params.cursor)
      if (!Number.isInteger(from) || from < 0) throw mockError(2003, '分页游标无效')
      const rows = all()
        .filter((s) => s.env === params.env && (!params.sourceSystem || s.sourceSystem === params.sourceSystem))
        .sort((a, b) => b.submittedAt.localeCompare(a.submittedAt))
      const page: OperationTypes['listDownstreamUploadSettingGrainSwitches']['data'] = { items: rows.slice(from, from + size) }
      if (from + size < rows.length) page.nextCursor = String(from + size)
      return page
    },
    examples: [
      { name: '正式环境的切换记录', params: { env: 'PROD' }, before: asDownstream },
      { name: '只看一个来源系统', params: { env: 'PROD', sourceSystem: 'SRC-WX', pageSize: 10 }, before: asDownstream },
      { name: '沙箱环境没有记录', params: { env: 'SANDBOX' }, before: asDownstream },
      { name: '一页的大小超出范围', params: { env: 'PROD', pageSize: 500 }, before: asDownstream, error: 2003 },
    ],
  })

  mocks.define('submitDownstreamUploadSettingGrainSwitch', {
    handler({ body }) {
      requireDownstream()
      const src = SOURCES.find((s) => s.env === body.env && s.sourceSystem === body.sourceSystem)
      if (!src) throw mockError(3940, '本企业在这个环境里没有这个来源系统', 404)
      if (!/^\d{4}-\d{2}-\d{2}$/.test(body.effectiveDate)) throw mockError(2003, '请求参数格式不正确：effectiveDate')
      if (body.effectiveDate <= today()) throw mockError(3944, '生效业务日期不能早于明天')
      const live = liveOf(body.env, body.sourceSystem)
      if (live.some((s) => s.status === 'PENDING')) throw mockError(3946, '这个来源系统已经有一条待生效的切换', 409)
      const from = grainAt(body.env, body.sourceSystem, body.effectiveDate)
      if (from === body.toGrain) throw mockError(3945, '目标粒度和现在用的粒度相同')
      if (thisMonth(body.env, body.sourceSystem) >= MAX_PER_MONTH) throw mockError(3947, '这个来源系统本月的切换次数已经到上限', 409)
      const created: UploadSettingGrainSwitch = {
        switchId: String(7630000000000001000n + BigInt(++seq)),
        env: body.env,
        sourceSystem: body.sourceSystem,
        fromGrain: from,
        toGrain: body.toGrain,
        effectiveDate: body.effectiveDate,
        status: 'PENDING',
        cancellable: true,
        submittedAt: `${today()}T14:30:00+08:00`,
        submittedByName: me(),
      }
      all().push(created)
      return created
    },
    examples: [
      { name: '总部 ERP 下月起改成日汇总', body: { env: 'PROD', sourceSystem: 'SRC-HQ', toGrain: 'DAILY_SUMMARY', effectiveDate: '2026-12-01' }, before: asDownstream },
      { name: '无锡分公司改回行级', body: { env: 'PROD', sourceSystem: 'SRC-WX', toGrain: 'LINE', effectiveDate: '2026-11-25' }, before: asDownstream },
      { name: '生效业务日期是今天', body: { env: 'PROD', sourceSystem: 'SRC-HQ', toGrain: 'DAILY_SUMMARY', effectiveDate: '2026-11-24' }, before: asDownstream, error: 3944 },
      { name: '目标粒度和现在的一样', body: { env: 'PROD', sourceSystem: 'SRC-HQ', toGrain: 'LINE', effectiveDate: '2026-12-01' }, before: asDownstream, error: 3945 },
      { name: '没有这个来源系统', body: { env: 'PROD', sourceSystem: 'SRC-SH', toGrain: 'DAILY_SUMMARY', effectiveDate: '2026-12-01' }, before: asDownstream, error: 3940 },
      {
        name: '已经有一条待生效的',
        body: { env: 'PROD', sourceSystem: 'SRC-HQ', toGrain: 'LINE', effectiveDate: '2026-12-10' },
        before: () => {
          asDownstream()
          all().push({ switchId: '7630000000000000002', env: 'PROD', sourceSystem: 'SRC-HQ', fromGrain: 'LINE', toGrain: 'DAILY_SUMMARY', effectiveDate: '2026-12-01', status: 'PENDING', cancellable: true, submittedAt: '2026-11-20T09:00:00+08:00', submittedByName: me() })
        },
        error: 3946,
      },
      {
        name: '本月已经提交过（撤销了也算）',
        body: { env: 'PROD', sourceSystem: 'SRC-HQ', toGrain: 'DAILY_SUMMARY', effectiveDate: '2026-12-01' },
        before: () => {
          asDownstream()
          all().push({ switchId: '7630000000000000002', env: 'PROD', sourceSystem: 'SRC-HQ', fromGrain: 'LINE', toGrain: 'DAILY_SUMMARY', effectiveDate: '2026-12-01', status: 'CANCELLED', cancellable: false, submittedAt: '2026-11-20T09:00:00+08:00', submittedByName: me(), cancelledAt: '2026-11-21T09:00:00+08:00', cancelledByName: me() })
        },
        error: 3947,
      },
    ],
  })

  mocks.define('cancelDownstreamUploadSettingGrainSwitch', {
    handler({ params }) {
      requireDownstream()
      if (!/^\d+$/.test(params.switchId)) throw mockError(2003, '请求参数格式不正确：switchId')
      const hit = all().find((s) => s.switchId === params.switchId)
      if (!hit) throw mockError(3941, '没有这次粒度切换', 404)
      if (hit.status !== 'PENDING') throw mockError(3942, '这次粒度切换当前的状态不允许这个操作', 409)
      if (hit.effectiveDate <= today()) throw mockError(3948, '已经到了生效业务日期，不能撤销', 409)
      hit.status = 'CANCELLED'
      hit.cancellable = false
      hit.cancelledAt = `${today()}T15:00:00+08:00`
      hit.cancelledByName = me()
      return hit
    },
    examples: [
      {
        name: '撤销待生效的',
        params: { switchId: '7630000000000000002' },
        before: () => {
          asDownstream()
          all().push({ switchId: '7630000000000000002', env: 'PROD', sourceSystem: 'SRC-HQ', fromGrain: 'LINE', toGrain: 'DAILY_SUMMARY', effectiveDate: '2026-12-01', status: 'PENDING', cancellable: true, submittedAt: '2026-11-20T09:00:00+08:00', submittedByName: me() })
        },
      },
      { name: '已经生效的不能撤销', params: { switchId: '7630000000000000001' }, before: asDownstream, error: 3942 },
      { name: '没有这次切换', params: { switchId: '7639999999999999999' }, before: asDownstream, error: 3941 },
    ],
  })
}
