/* PG-D02 ERP 接口接入：页面上的固定文字、枚举的中文名和几个小的格式化函数。
 * 文字照原型 docs/prototype/downstream/api-access.html；原型里的企业名、应用、日志是示例数据，不在这里。 */
import type { AccessApp, AccessCallLog, AccessEnv, UploadSettingGrain } from '@/api/sdp-downstream-api'

/** 没有数据的位置写它 */
export const NO_DATA = '—'

export const ENVS: AccessEnv[] = ['PROD', 'SANDBOX']
export const ENV_NAME: Record<AccessEnv, string> = { PROD: '正式环境', SANDBOX: '沙箱环境' }

export const GRAIN_TEXT: Record<UploadSettingGrain, string> = { LINE: '行级模式', DAILY_SUMMARY: '日汇总模式' }

/** 一个环境里各来源系统现在的上传粒度；null 是没有取到 */
export type GrainMap = Record<string, UploadSettingGrain> | null

/** 来源系统的上传粒度的中文名；没有取到写“—” */
export function grainText(grains: GrainMap, sourceSystem: string): string {
  const g = grains?.[sourceSystem]
  return g ? GRAIN_TEXT[g] : NO_DATA
}

/** 密钥只显示成“开头 + 圆点 + 末四位” */
export function secretMask(app: Pick<AccessApp, 'secretPrefix' | 'secretTail'>, dots = 8): string {
  return `${app.secretPrefix}${'•'.repeat(dots)}${app.secretTail}`
}

/** 状态一栏只分启用和已停用：轮换中的应用仍在启用，另有“新旧并行至”的标签 */
export function statusText(app: Pick<AccessApp, 'status'>): string {
  return app.status === 'DISABLED' ? '已停用' : '启用'
}

/** “轮换密钥”点不了时的原因；能点返回空串 */
export function rotateBlocked(app: Pick<AccessApp, 'status'>): string {
  if (app.status === 'ROTATING') return '新旧密钥还在并行期内，并行期结束后才能再次轮换'
  if (app.status === 'DISABLED') return '应用已停用，重新启用后才能轮换密钥'
  return ''
}

/** “启用”点不了时的原因（平台停用的应用须由平台重新启用）；能点返回空串 */
export function enableBlocked(app: Pick<AccessApp, 'status' | 'disabledBy'>): string {
  return app.status === 'DISABLED' && app.disabledBy === 'OPERATOR' ? '应用是平台停用的，须由平台重新启用' : ''
}

// ---------------------------------------------------------------- 时间

const TIME_FORMAT = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hourCycle: 'h23',
})

/** 接口里带时区的时间写成“2026-11-23 23:52:05”，一律按北京时间 */
export function timeText(iso: string): string {
  const t = new Date(iso)
  if (Number.isNaN(t.getTime())) return iso
  const p = Object.fromEntries(TIME_FORMAT.formatToParts(t).map((x) => [x.type, x.value]))
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}:${p.second}`
}

// ---------------------------------------------------------------- 调用日志

/** 结果一栏：成功的只写说明，失败的把错误码写在说明前面（原型的写法：“3004 上传粒度与当前设置不符”） */
export function resultText(log: Pick<AccessCallLog, 'httpStatus' | 'resultCode' | 'resultMessage' | 'success'>): string {
  return `HTTP ${log.httpStatus} · ${log.success ? log.resultMessage : `${log.resultCode} ${log.resultMessage}`}`
}

/** 提示码的说明。接口只给提示码，不给条数和原因的细分，所以说明只写到这一层 */
export function hintTip(code: string): string {
  return code === 'PRICE_DROPPED' ? 'PRICE_DROPPED：价格字段未接收。销量照常入库' : code
}

// ---------------------------------------------------------------- 开放接口的清单

export interface OpenApiItem {
  k: string
  m: 'GET' | 'POST'
  p: string
  t: string
}

/** 在线调试能选的接口（原型页面脚本里的 APIS；批次结果查询的批次号原型写的是一个示例，这里写成占位） */
export const OPEN_APIS: OpenApiItem[] = [
  { k: 'ping', m: 'GET', p: '/ping', t: '连通性与鉴权检查' },
  { k: 'sales', m: 'POST', p: '/sales/batch', t: '销售出库批量上传（行级）' },
  { k: 'daily', m: 'POST', p: '/sales/daily-summary', t: '销售日汇总上传' },
  { k: 'inv', m: 'POST', p: '/inventory/snapshot', t: '库存快照上传' },
  { k: 'batch', m: 'GET', p: '/batches/{batchId}', t: '批次结果查询' },
  { k: 'rules', m: 'GET', p: '/rules/effective', t: '生效规则拉取' },
  { k: 'settings', m: 'GET', p: '/settings', t: '上传设置查询' },
  { k: 'dicts', m: 'GET', p: '/dicts/category', t: '字典同步' },
  { k: 'recon', m: 'POST', p: '/reconcile/daily', t: '每日对账申报' },
]

/** 联调状态清单的联调项（原型页面脚本里的 checks） */
export const CHECK_ITEMS: { k: string; name: string; path: string }[] = [
  { k: 'ping', name: '连通性与鉴权', path: 'GET /ping' },
  { k: 'sign', name: '签名校验', path: 'HMAC-SHA256 · 防重放' },
  { k: 'sales', name: '销售出库批量上传', path: 'POST /sales/batch' },
  { k: 'daily', name: '销售日汇总上传', path: 'POST /sales/daily-summary' },
  { k: 'inv', name: '库存快照上传', path: 'POST /inventory/snapshot' },
  { k: 'batch', name: '批次结果查询', path: 'GET /batches/{batchId}' },
  { k: 'rules', name: '生效规则拉取', path: 'GET /rules/effective' },
  { k: 'settings', name: '上传设置查询', path: 'GET /settings' },
  { k: 'dicts', name: '字典同步', path: 'GET /dicts/{type}' },
  { k: 'recon', name: '每日对账申报', path: 'POST /reconcile/daily' },
]

/** 签名校验工具里“请求路径”默认填的：开放接口的地址前缀加销售出库批量上传 */
export const SIGN_DEFAULT_PATH = '/openapi/v1/sales/batch'

// ---------------------------------------------------------------- IP 白名单

/* 只拦明显写错的：IPv4 或 IPv6 地址，后面可以带网段长度。网段的主机位是不是零、放没放开全部这些由后端判断（3850） */
const IPV4 = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(\/(\d{1,2}))?$/
const IPV6 = /^[0-9a-fA-F:]*:[0-9a-fA-F:.]*(\/\d{1,3})?$/

export function looksLikeIp(value: string): boolean {
  const m = IPV4.exec(value)
  if (m) return [m[1], m[2], m[3], m[4]].every((x) => Number(x) <= 255) && (m[6] === undefined || Number(m[6]) <= 32)
  return IPV6.test(value)
}

// ---------------------------------------------------------------- 创建应用

/** 来源系统编码的规范，和后端一样（3845）：大写字母开头，由大写字母、数字、短横线组成，最长 32 位 */
export const SOURCE_CODE = /^[A-Z][A-Z0-9-]{0,31}$/
export const APP_NAME_MAX = 20
export const SOURCE_NAME_MAX = 30

/** 轮换时并行期能选的天数：原型的 1、3、7、14，再加平台的默认天数，去掉不在允许范围里的 */
export function parallelOptions(min: number, max: number, def: number): number[] {
  return [...new Set([1, 3, 7, 14, def])].filter((d) => d >= min && d <= max).sort((a, b) => a - b)
}

// ---------------------------------------------------------------- 等接口的数据位

/* 页面照原型画出来、但现在契约里没有的数据，各自等哪个任务。页面上的说明都从这里取，改一处就够 */
export const WAITING = {
  address: '接口地址和接口版本号还没有接口：正式环境和沙箱环境各用什么地址要等部署定下来（OQ-188、OQ-228），定下来以前写“—”。',
  handover: '转交给接口对接员还没有接口：成员和角色在货袋子平台的“成员与角色”里管理，转交记录和通知还没有任务认领，见 T-M2-20 的汇报。',
  checklist: '联调状态还没有接口：逐项是否通过要等开放接入网关按调用结果给出（OQ-188），现在各项写“—”。在沙箱环境调通以后再切换到正式环境。',
  debug: '在线调试还没有接口：调试请求要由平台用沙箱密钥签名后发出（OQ-188），示例报文跟着上传接口（T-M2-06 起）一起给。现在可以用“签名校验工具”核对签名，用 ERP 直接调用沙箱环境。',
  docVersion: '接口文档的版本和更新日期还没有接口，等“接口文档中心”（T-M2-21）。',
  batch: '批次的逐行处理结果还没有接口，等上传接口有了批次（T-M2-06 起）、“自查查询”（T-M2-14）给出批次结果以后才能点开看。',
} as const
