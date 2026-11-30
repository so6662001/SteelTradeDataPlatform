/* 应用、密钥与沙箱（T-M2-01）的 mock：下游经销端“ERP 接口接入”页（PG-D02）的应用管理和接口调用日志，
 * 平台运营后台“企业管理”页（PG-O02）企业详情里的“接入应用与密钥状态”。
 *
 * 示例数据：
 *   - 下游经销端的应用和调用日志照抄原型页面 docs/prototype/downstream/api-access.html 的页面脚本（两个环境各两个应用、
 *     正式环境 13 条日志、沙箱环境 5 条）。这些数据只写在那个页面文件里，公共脚本里没有，proto() 取不到，所以抄在这里；
 *   - 运营后台看示例经销企业（E100000）时用的是同一份应用；别的企业原型是按页面脚本里的散列值现算的，取不到，
 *     这里每家给一个“SRC-ERP 主 ERP”的应用，应用标识按企业标识推出来；
 *   - 原型没有的字段（应用的标识、调用标识、请求追踪号、创建时间）是编的。
 *
 * 和原型页面不一样的地方（规则以后端为准）：
 *   - 原型的限流写的是每个应用“20 次/秒”；后端的配额按企业定、按每分钟算（每秒 20 次就是每分钟 1200 次），这里照后端；
 *   - 原型的白名单只认 IPv4；后端还认 IPv6 和网段。mock 只做了很粗的格式检查；
 *   - 原型的运营后台停用、启用只弹确认框；后端必须写原因，而且平台只能重新启用平台自己停用的应用；
 *   - 原型运营后台的应用标识是“开头四位 + 圆点 + 末四位”，这里一样。
 * 创建、轮换、停用、启用、改白名单会改这里的内存状态，刷新页面就恢复。 */
import type { AccessApp, AccessCallLog, AccessEnv } from '@/api/sdp-downstream-api'
import type { AccessOpsApp } from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

interface MockApp extends AccessApp {
  /** 属于哪家企业；下游经销端“本企业”是示例经销企业 */
  enterpriseId: string
}

const MINE = 'E100000'
const PREFIX: Record<AccessEnv, string> = { PROD: 'sk_live_', SANDBOX: 'sk_test_' }
const KEY_HEAD: Record<AccessEnv, string> = { PROD: 'hy', SANDBOX: 'sbx' }
const DEFAULT_PARALLEL_DAYS = 7
const MIN_PARALLEL_DAYS = 1
const MAX_PARALLEL_DAYS = 14
const MAX_APPS = 20
const MAX_WHITELIST = 20
const LOG_RETENTION_DAYS = 30
const NOT_LOGGED_IN = '未登录或登录已失效'
const FORBIDDEN = '没有权限执行该操作'

let apps: MockApp[] | null = null
let logs: Record<AccessEnv, AccessCallLog[]> | null = null
let seq = 0

const today = (): string => proto<string>('M.TODAY')
const addDays = (date: string, n: number): string => proto<(d: string, n: number) => string>('STP.addDays')(date, n)
const at = (dateTime: string): string => `${dateTime.replace(' ', 'T')}+08:00`

function app(env: AccessEnv, n: number, name: string, src: string, srcName: string, appKey: string, tail: string, expire: string, last: string, ips: string[] = [], rotating = ''): MockApp {
  const a: MockApp = {
    enterpriseId: MINE,
    appId: String(7600000000000000000n + BigInt((env === 'PROD' ? 10 : 20) + n)),
    env,
    name,
    sourceSystem: src,
    sourceSystemName: srcName,
    appKey,
    status: rotating ? 'ROTATING' : 'ENABLED',
    secretPrefix: PREFIX[env],
    secretTail: tail,
    secretExpiresOn: expire,
    whitelistEnabled: ips.length > 0,
    whitelist: ips,
    lastCalledAt: at(last),
    createdAt: at('2026-09-21 10:00:00'),
  }
  if (rotating) a.parallelUntil = rotating
  return a
}

/** 原型页面脚本里的 apps：正式环境的无锡分公司正在轮换（新旧并行至 2026-11-27） */
function loadApps(): MockApp[] {
  return [
    app('PROD', 1, '总部 ERP 上传', 'SRC-HQ', '总部 ERP', 'hy3a8f26c1d07e45', '7f3a', '2027-02-22', '2026-11-23 23:52:05', ['58.210.36.18', '58.210.36.19']),
    app('PROD', 2, '无锡分公司上传', 'SRC-WX', '无锡分公司进销存', 'hy9d41b7e2a65c08', 'c2e9', '2027-11-20', '2026-11-23 23:58:30', [], '2026-11-27'),
    app('SANDBOX', 1, '总部 ERP 联调', 'SRC-HQ', '总部 ERP', 'sbx5c07e19ab3d264', '0b6d', '2027-09-21', '2026-11-18 10:05:27'),
    app('SANDBOX', 2, '无锡分公司联调', 'SRC-WX', '无锡分公司进销存', 'sbx2e86d40f7a91c3', 'a41f', '2027-09-21', '2026-11-20 15:42:10'),
  ]
}

type LogRow = [time: string, src: string, api: string, batch: string, count: number | null, http: number, code: number, message: string, ms: number, hint?: boolean]

/* 原型页面脚本里的 LOGS。原型把错误码和说明写在一起（“3004 上传粒度与当前设置不符”），这里拆成 resultCode 和 resultMessage；
 * 带价格字段而企业没开价格上传的批次，原型在明细里标 PRICE_DROPPED，这里放进 hintCodes */
const PROD_LOGS: LogRow[] = [
  ['2026-11-23 23:58:30', 'SRC-WX', 'POST /inventory/snapshot', 'S-WX-20261123-01', 86, 202, 0, '已受理 · 处理完成', 142],
  ['2026-11-23 23:56:02', 'SRC-WX', 'POST /reconcile/daily', 'RC-WX-20261123-01', 1, 202, 0, '已受理 · 对账有差异（1 条）', 64],
  ['2026-11-23 23:55:08', 'SRC-WX', 'POST /sales/daily-summary', 'SB-WX-20261123-01', 45, 202, 0, '已受理 · 整批替换生效', 127],
  ['2026-11-23 23:52:05', 'SRC-HQ', 'POST /inventory/snapshot', 'S-HQ-20261123-01', 412, 202, 0, '已受理 · 处理完成', 318],
  ['2026-11-23 23:40:36', 'SRC-HQ', 'POST /sales/batch', 'B-HQ-20261123-003', 75, 202, 0, '已受理 · 处理完成', 186, true],
  ['2026-11-23 23:40:02', 'SRC-HQ', 'GET /rules/effective', '', null, 200, 0, '成功 · 规则版本 v7', 42],
  ['2026-11-23 23:40:01', 'SRC-HQ', 'GET /settings', '', null, 200, 0, '成功', 38],
  ['2026-11-23 18:05:31', 'SRC-HQ', 'POST /sales/batch', 'B-HQ-20261123-002', 118, 202, 0, '已受理 · 处理完成', 204, true],
  ['2026-11-23 12:05:27', 'SRC-HQ', 'POST /sales/batch', 'B-HQ-20261123-001', 108, 202, 0, '已受理 · 处理完成', 221, true],
  ['2026-11-23 09:14:22', 'SRC-WX', 'POST /sales/batch', 'B-WX-20261123-001', 38, 409, 3004, '上传粒度与当前设置不符', 21],
  ['2026-11-22 23:41:48', 'SRC-HQ', 'POST /sales/batch', 'B-HQ-20261122-002', 87, 202, 0, '已受理 · 处理完成', 173, true],
  ['2026-11-22 13:02:43', 'SRC-HQ', 'POST /sales/batch', 'B-HQ-20261122-001', 102, 202, 0, '已受理 · 处理完成', 196, true],
  ['2026-11-22 12:58:12', 'SRC-HQ', 'POST /sales/batch', 'B-HQ-20261122-001', 102, 401, 1003, '时间戳过期（偏差超过 5 分钟）', 9],
]
const SANDBOX_LOGS: LogRow[] = [
  ['2026-11-20 15:42:10', 'SRC-WX', 'POST /reconcile/daily', 'RC-SBX-20261119-01', 1, 202, 0, '已受理', 58],
  ['2026-11-20 15:40:33', 'SRC-WX', 'POST /sales/daily-summary', 'SB-SBX-20261119-01', 12, 202, 0, '已受理 · 整批替换生效', 96, true],
  ['2026-11-18 10:05:27', 'SRC-HQ', 'POST /sales/batch', 'B-SBX-20261118-002', 20, 202, 0, '已受理 · 处理完成', 133, true],
  ['2026-11-18 10:03:02', 'SRC-HQ', 'POST /sales/batch', 'B-SBX-20261118-001', 20, 400, 2002, '必填缺失：millName', 12],
  ['2026-11-18 10:01:44', 'SRC-HQ', 'GET /ping', '', null, 200, 0, '成功', 18],
]

function logOf(row: LogRow, i: number, env: AccessEnv): AccessCallLog {
  const [time, src, api, batch, count, http, code, message, ms, hint] = row
  const log: AccessCallLog = {
    callId: String(7610000000000000000n + BigInt((env === 'PROD' ? 1000 : 2000) - i)),
    calledAt: at(time),
    sourceSystem: src,
    api,
    httpStatus: http,
    resultCode: code,
    resultMessage: message,
    success: code === 0,
    hintCodes: hint ? ['PRICE_DROPPED'] : [],
    durationMs: ms,
    requestId: `req-${(0x9f2c41d7a6b8 + i * 7919 + (env === 'PROD' ? 0 : 500000)).toString(16)}`,
  }
  if (batch) log.batchNo = batch
  if (count !== null) log.rowCount = count
  return log
}

/** 还原成示例数据开始时的样子 */
export function resetAccessMock(): void {
  apps = loadApps()
  logs = { PROD: PROD_LOGS.map((r, i) => logOf(r, i, 'PROD')), SANDBOX: SANDBOX_LOGS.map((r, i) => logOf(r, i, 'SANDBOX')) }
  seq = 0
}

function allApps(): MockApp[] {
  if (!apps) resetAccessMock()
  return apps!
}

function allLogs(): Record<AccessEnv, AccessCallLog[]> {
  if (!logs) resetAccessMock()
  return logs!
}

function requirePortal(portal: 'downstream' | 'admin'): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== portal) throw mockError(1102, FORBIDDEN)
}

const asDownstream = (): void => {
  resetAccessMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
}
const asAdmin = (): void => {
  resetAccessMock()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}

/** 给下游经销端看的样子：去掉 mock 自己记的“属于哪家企业” */
const viewOf = (a: MockApp): AccessApp => {
  const view: Partial<MockApp> = { ...a }
  delete view.enterpriseId
  return view as AccessApp
}

function mine(appId: string): MockApp {
  if (!/^\d+$/.test(appId)) throw mockError(2003, '请求参数格式不正确：appId')
  const hit = allApps().find((a) => a.enterpriseId === MINE && a.appId === appId)
  if (!hit) throw mockError(3840, '应用不存在', 404)
  return hit
}

function hex(n: number, seed: string): string {
  let h = 2166136261
  for (const ch of seed + String(++seq)) h = Math.imul(h ^ ch.charCodeAt(0), 16777619) >>> 0
  let out = ''
  while (out.length < n) {
    h = (Math.imul(h, 1103515245) + 12345) >>> 0
    out += h.toString(16).padStart(8, '0')
  }
  return out.slice(0, n)
}

/* 很粗的格式检查：IPv4 或 IPv6 地址，后面可以带网段长度。后端的检查严得多 */
const IP = /^((\d{1,3}\.){3}\d{1,3}(\/\d{1,2})?|[0-9a-fA-F:]*:[0-9a-fA-F:.]*(\/\d{1,3})?)$/

/* ---- 运营后台 ---- */

const masked = (appKey: string): string => `${appKey.slice(0, 4)}••••${appKey.slice(-4)}`

function opsViewOf(a: MockApp): AccessOpsApp {
  const expiring = a.secretExpiresOn <= addDays(today(), 30)
  const view: AccessOpsApp = {
    appId: a.appId,
    env: a.env,
    name: a.name,
    sourceSystem: a.sourceSystem,
    sourceSystemName: a.sourceSystemName,
    appKeyMasked: masked(a.appKey),
    status: a.status,
    canEnable: a.status === 'DISABLED' && a.disabledBy === 'OPERATOR',
    secretState: a.status === 'DISABLED' ? 'DISABLED' : a.secretExpiresOn < today() ? 'EXPIRED' : expiring ? 'EXPIRING_SOON' : 'NORMAL',
    secretExpiresOn: a.secretExpiresOn,
  }
  if (a.disabledBy) view.disabledBy = a.disabledBy
  if (a.parallelUntil) view.parallelUntil = a.parallelUntil
  if (a.lastCalledAt) view.lastCalledAt = a.lastCalledAt
  return view
}

/** 一家企业的应用。示例经销企业以外的企业第一次被看到时给它造一个 */
function appsOf(enterpriseId: string): MockApp[] {
  if (!/^E\d+$/.test(enterpriseId)) throw mockError(2003, '请求参数格式不正确：enterpriseId')
  const found = allApps().filter((a) => a.enterpriseId === enterpriseId)
  if (found.length > 0 || enterpriseId === MINE) return found
  const n = Number(enterpriseId.slice(1))
  const created: MockApp = {
    ...app('PROD', 1, '主 ERP 上传', 'SRC-ERP', '主 ERP', `hy${(n * 2654435761 % 0xffffffffffff).toString(16).padStart(14, '0').slice(0, 14)}`, (n % 65536).toString(16).padStart(4, '0'), n % 11 === 0 ? addDays(today(), 12) : '2027-08-07', `${addDays(today(), -1)} 02:${String(n % 60).padStart(2, '0')}:00`),
    enterpriseId,
    appId: String(7600000000000100000n + BigInt(n % 100000)),
  }
  allApps().push(created)
  return [created]
}

function opsApp(enterpriseId: string, appId: string): MockApp {
  if (!/^\d+$/.test(appId)) throw mockError(2003, '请求参数格式不正确：appId')
  const hit = appsOf(enterpriseId).find((a) => a.appId === appId)
  if (!hit) throw mockError(3840, '应用不存在', 404)
  return hit
}

function reasonOf(reason: string): void {
  if (!reason.trim() || reason.trim().length > 200) throw mockError(3853, '须写明原因')
}

function disable(a: MockApp, by: 'ENTERPRISE' | 'OPERATOR'): void {
  if (a.status === 'DISABLED') throw mockError(3841, '应用当前的状态不允许这个操作', 409)
  a.status = 'DISABLED'
  a.disabledBy = by
  delete a.parallelUntil
}

function enable(a: MockApp): void {
  a.status = 'ENABLED'
  delete a.disabledBy
}

export function accessMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listDownstreamAccessApps', {
    handler({ params }) {
      requirePortal('downstream')
      return {
        env: params.env,
        secretPrefix: PREFIX[params.env],
        quota: { ratePerMinute: 1200, batchMaxRows: 1000 },
        defaultParallelDays: DEFAULT_PARALLEL_DAYS,
        minParallelDays: MIN_PARALLEL_DAYS,
        maxParallelDays: MAX_PARALLEL_DAYS,
        maxApps: MAX_APPS,
        maxWhitelistEntries: MAX_WHITELIST,
        logRetentionDays: LOG_RETENTION_DAYS,
        items: allApps().filter((a) => a.enterpriseId === MINE && a.env === params.env).map(viewOf),
      }
    },
    examples: [
      { name: '正式环境', params: { env: 'PROD' }, before: asDownstream },
      { name: '沙箱环境', params: { env: 'SANDBOX' }, before: asDownstream },
      { name: '没有登录', params: { env: 'PROD' }, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '上游厂家端的人拿不到', params: { env: 'PROD' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('createDownstreamAccessApp', {
    handler({ body }) {
      requirePortal('downstream')
      const name = body.name.trim()
      if (!name || name.length > 20) throw mockError(3844, '应用名称须填写，最长二十个字')
      if (!/^[A-Z][A-Z0-9-]{0,31}$/.test(body.sourceSystem) || !body.sourceSystemName.trim() || body.sourceSystemName.trim().length > 30) {
        throw mockError(3845, '来源系统编码须以大写字母开头，由大写字母、数字、短横线组成，名称须填写')
      }
      if (body.validityYears !== 1 && body.validityYears !== 2) throw mockError(3848, '密钥有效期只能选一年或两年')
      const existing = allApps().filter((a) => a.enterpriseId === MINE && a.env === body.env)
      if (existing.some((a) => a.sourceSystem === body.sourceSystem)) throw mockError(3846, '这个来源系统在这个环境里已经有应用了', 409)
      if (existing.length >= MAX_APPS) throw mockError(3847, '这个环境里的应用数量已经到上限', 409)
      const secret = PREFIX[body.env] + hex(32, name)
      const created: MockApp = {
        enterpriseId: MINE,
        appId: String(7600000000000001000n + BigInt(seq)),
        env: body.env,
        name,
        sourceSystem: body.sourceSystem,
        sourceSystemName: body.sourceSystemName.trim(),
        appKey: KEY_HEAD[body.env] + hex(14, `k${name}`),
        status: 'ENABLED',
        secretPrefix: PREFIX[body.env],
        secretTail: secret.slice(-4),
        secretExpiresOn: `${Number(today().slice(0, 4)) + body.validityYears}${today().slice(4)}`,
        whitelistEnabled: false,
        whitelist: [],
        createdAt: at(`${today()} 14:30:00`),
      }
      allApps().push(created)
      return { app: viewOf(created), secret }
    },
    examples: [
      { name: '给上海分公司建一个', body: { env: 'PROD', name: '上海分公司上传', sourceSystem: 'SRC-SH', sourceSystemName: '上海分公司 ERP', validityYears: 1 }, before: asDownstream },
      { name: '沙箱里建一个，两年', body: { env: 'SANDBOX', name: '上海分公司联调', sourceSystem: 'SRC-SH', sourceSystemName: '上海分公司 ERP', validityYears: 2 }, before: asDownstream },
      { name: '来源系统已经有应用', body: { env: 'PROD', name: '总部再建一个', sourceSystem: 'SRC-HQ', sourceSystemName: '总部 ERP', validityYears: 1 }, before: asDownstream, error: 3846 },
      { name: '名称没填', body: { env: 'PROD', name: ' ', sourceSystem: 'SRC-SH', sourceSystemName: '上海分公司 ERP', validityYears: 1 }, before: asDownstream, error: 3844 },
      { name: '有效期不是一年或两年', body: { env: 'PROD', name: '上海分公司上传', sourceSystem: 'SRC-SH', sourceSystemName: '上海分公司 ERP', validityYears: 3 }, before: asDownstream, error: 3848 },
    ],
  })

  mocks.define('rotateDownstreamAccessSecret', {
    handler({ params, body }) {
      requirePortal('downstream')
      const a = mine(params.appId)
      const days = body.parallelDays ?? DEFAULT_PARALLEL_DAYS
      if (!Number.isInteger(days) || days < MIN_PARALLEL_DAYS || days > MAX_PARALLEL_DAYS) throw mockError(3849, '并行期的天数不在允许的范围内')
      if (a.status !== 'ENABLED') throw mockError(3841, '应用当前的状态不允许这个操作', 409)
      const secret = PREFIX[a.env] + hex(32, a.appKey)
      a.status = 'ROTATING'
      a.secretTail = secret.slice(-4)
      a.secretExpiresOn = `${Number(today().slice(0, 4)) + 1}${today().slice(4)}`
      a.parallelUntil = addDays(today(), days)
      return { app: viewOf(a), secret }
    },
    examples: [
      { name: '默认并行 7 天', params: { appId: '7600000000000000011' }, body: {}, before: asDownstream },
      { name: '并行 3 天', params: { appId: '7600000000000000021' }, body: { parallelDays: 3 }, before: asDownstream },
      { name: '轮换中的不能再轮换', params: { appId: '7600000000000000012' }, body: {}, before: asDownstream, error: 3841 },
      { name: '并行期太长', params: { appId: '7600000000000000011' }, body: { parallelDays: 30 }, before: asDownstream, error: 3849 },
      { name: '没有这个应用', params: { appId: '7699999999999999999' }, body: {}, before: asDownstream, error: 3840 },
    ],
  })

  mocks.define('updateDownstreamAccessWhitelist', {
    handler({ params, body }) {
      requirePortal('downstream')
      const a = mine(params.appId)
      const entries = [...new Set(body.entries.map((e) => e.trim()))]
      if (entries.some((e) => !IP.test(e))) throw mockError(3850, '白名单里有不合规范的地址或网段')
      if (entries.length > MAX_WHITELIST) throw mockError(3851, '白名单的条数超过上限')
      if (body.enabled && entries.length === 0) throw mockError(3852, '开启白名单时至少要有一条地址或网段')
      a.whitelistEnabled = body.enabled
      a.whitelist = entries
      return viewOf(a)
    },
    examples: [
      { name: '加一个网段', params: { appId: '7600000000000000011' }, body: { enabled: true, entries: ['58.210.36.18', '58.210.36.19', '10.8.0.0/16'] }, before: asDownstream },
      { name: '关掉，名单留着', params: { appId: '7600000000000000011' }, body: { enabled: false, entries: ['58.210.36.18'] }, before: asDownstream },
      { name: '写法不对', params: { appId: '7600000000000000011' }, body: { enabled: true, entries: ['58.210.36'] }, before: asDownstream, error: 3850 },
      { name: '开启了却一条都没有', params: { appId: '7600000000000000012' }, body: { enabled: true, entries: [] }, before: asDownstream, error: 3852 },
    ],
  })

  mocks.define('disableDownstreamAccessApp', {
    handler({ params }) {
      requirePortal('downstream')
      const a = mine(params.appId)
      disable(a, 'ENTERPRISE')
      return viewOf(a)
    },
    examples: [
      { name: '停用', params: { appId: '7600000000000000011' }, before: asDownstream },
      { name: '轮换中的也能停用', params: { appId: '7600000000000000012' }, before: asDownstream },
      {
        name: '已经停用的不能再停用',
        params: { appId: '7600000000000000011' },
        before: () => {
          asDownstream()
          disable(mine('7600000000000000011'), 'ENTERPRISE')
        },
        error: 3841,
      },
    ],
  })

  mocks.define('enableDownstreamAccessApp', {
    handler({ params }) {
      requirePortal('downstream')
      const a = mine(params.appId)
      if (a.status !== 'DISABLED') throw mockError(3841, '应用当前的状态不允许这个操作', 409)
      if (a.disabledBy === 'OPERATOR') throw mockError(3854, '应用是平台停用的，须由平台重新启用', 409)
      enable(a)
      return viewOf(a)
    },
    examples: [
      {
        name: '重新启用自己停用的',
        params: { appId: '7600000000000000011' },
        before: () => {
          asDownstream()
          disable(mine('7600000000000000011'), 'ENTERPRISE')
        },
      },
      {
        name: '平台停用的企业启用不了',
        params: { appId: '7600000000000000011' },
        before: () => {
          asDownstream()
          disable(mine('7600000000000000011'), 'OPERATOR')
        },
        error: 3854,
      },
      { name: '没停用的不能启用', params: { appId: '7600000000000000011' }, before: asDownstream, error: 3841 },
    ],
  })

  mocks.define('listDownstreamAccessCallLogs', {
    handler({ params }) {
      requirePortal('downstream')
      const size = params.pageSize ?? 20
      if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '请求参数格式不正确：pageSize')
      const from = params.cursor === undefined ? 0 : Number(params.cursor)
      if (!Number.isInteger(from) || from < 0) throw mockError(2003, '分页游标无效')
      const rows = allLogs()[params.env].filter((l) => (!params.sourceSystem || l.sourceSystem === params.sourceSystem) && (params.success === undefined || l.success === params.success))
      const page: OperationTypes['listDownstreamAccessCallLogs']['data'] = { items: rows.slice(from, from + size) }
      if (from + size < rows.length) page.nextCursor = String(from + size)
      return page
    },
    examples: [
      { name: '正式环境全部', params: { env: 'PROD' }, before: asDownstream },
      { name: '正式环境每页 5 条的第二页', params: { env: 'PROD', pageSize: 5, cursor: '5' }, before: asDownstream },
      { name: '只看失败的', params: { env: 'PROD', success: false }, before: asDownstream },
      { name: '沙箱里总部的', params: { env: 'SANDBOX', sourceSystem: 'SRC-HQ' }, before: asDownstream },
      { name: '游标不对', params: { env: 'PROD', cursor: 'x' }, before: asDownstream, error: 2003 },
    ],
  })

  mocks.define('listEnterpriseAccessApps', {
    handler({ params }) {
      requirePortal('admin')
      return { items: appsOf(params.enterpriseId).map(opsViewOf) }
    },
    examples: [
      { name: '示例经销企业', params: { enterpriseId: 'E100000' }, before: asAdmin },
      { name: '列表里的第二家', params: { enterpriseId: 'E100001' }, before: asAdmin },
      { name: '下游经销端的人拿不到', params: { enterpriseId: 'E100000' }, before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  mocks.define('disableEnterpriseAccessApp', {
    handler({ params, body }) {
      requirePortal('admin')
      reasonOf(body.reason)
      const a = opsApp(params.enterpriseId, params.appId)
      disable(a, 'OPERATOR')
      return opsViewOf(a)
    },
    examples: [
      { name: '停用', params: { enterpriseId: 'E100000', appId: '7600000000000000011' }, body: { reason: '企业反馈密钥可能泄露，先停用' }, before: asAdmin },
      { name: '没写原因', params: { enterpriseId: 'E100000', appId: '7600000000000000011' }, body: { reason: ' ' }, before: asAdmin, error: 3853 },
      { name: '这家企业没有这个应用', params: { enterpriseId: 'E100001', appId: '7600000000000000011' }, body: { reason: '核实' }, before: asAdmin, error: 3840 },
    ],
  })

  mocks.define('enableEnterpriseAccessApp', {
    handler({ params, body }) {
      requirePortal('admin')
      reasonOf(body.reason)
      const a = opsApp(params.enterpriseId, params.appId)
      if (a.status !== 'DISABLED') throw mockError(3841, '应用当前的状态不允许这个操作', 409)
      if (a.disabledBy !== 'OPERATOR') throw mockError(3855, '应用是企业自己停用的，须由企业重新启用', 409)
      enable(a)
      return opsViewOf(a)
    },
    examples: [
      {
        name: '重新启用平台停用的',
        params: { enterpriseId: 'E100000', appId: '7600000000000000011' },
        body: { reason: '企业已更换密钥保管人' },
        before: () => {
          asAdmin()
          disable(opsApp('E100000', '7600000000000000011'), 'OPERATOR')
        },
      },
      {
        name: '企业自己停用的平台不替它启用',
        params: { enterpriseId: 'E100000', appId: '7600000000000000011' },
        body: { reason: '企业来电要求' },
        before: () => {
          asAdmin()
          disable(opsApp('E100000', '7600000000000000011'), 'ENTERPRISE')
        },
        error: 3855,
      },
    ],
  })
}
