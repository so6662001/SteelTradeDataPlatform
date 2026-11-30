/* “地区与仓库”页面上把接口的值写成页面文字的地方：层级、披露、状态、时间、暂时没有的数。 */
import type { RegionChangeLog, RegionDisclosure, RegionLevel, RegionSyncChangeType, RegionSyncOrigin, Warehouse } from '@/api/sdp-biz-api'
import { fmt } from '@/utils/format'

/** 接口给 null 的数（使用企业数、映射率等，要等企业的仓库映射做出来以后才有）在页面上的写法，不写成 0 */
export const NO_DATA = '暂无'

export const LEVEL_NAMES: Record<RegionLevel, string> = { province: '省级', city: '地级', district: '县级' }

export const DISCLOSURE_TEXT: Record<RegionDisclosure, string> = {
  disclosed: '可披露',
  finest: '可披露（最细地区粒度）',
  hidden: '不披露，仅用于仓库地址归属',
}

export const SYNC_CHANGE_NAMES: Record<RegionSyncChangeType, string> = {
  added: '新增',
  renamed: '更名',
  moved: '调整上级',
  disabled: '停用',
  reenabled: '重新启用',
}

export const SYNC_ORIGIN_NAMES: Record<RegionSyncOrigin, string> = {
  seed: '初始数据（没有对照官方文件核对过）',
  import: '用官方清单同步',
}

export interface StatusTag {
  text: string
  type: 'success' | 'warning' | 'info'
}

/** 仓库的状态标签。疑似重复不是单独的状态，是启用的仓库上的一个标记 */
export function warehouseStatusTag(w: Pick<Warehouse, 'status' | 'suspectedDuplicate'>): StatusTag {
  if (w.status === 'merged') return { text: '已合并', type: 'info' }
  if (w.status === 'disabled') return { text: '停用', type: 'info' }
  return w.suspectedDuplicate ? { text: '疑似重复', type: 'warning' } : { text: '启用', type: 'success' }
}

/** 可能还没有的数：有就写成千分位，没有写“暂无” */
export function countText(n: number | null | undefined): string {
  return n === null || n === undefined ? NO_DATA : fmt(n)
}

/** 历史数据量：一万行以上按“万行”写 */
export function rowCountText(n: number | null | undefined): string {
  if (n === null || n === undefined) return NO_DATA
  return n >= 10000 ? `${fmt(n / 10000, n % 10000 === 0 ? 0 : 1)} 万行` : `${fmt(n)} 行`
}

/** 映射率：接口给的是 0 到 1 之间的小数 */
export function rateText(r: number | null | undefined): string {
  return r === null || r === undefined ? NO_DATA : `${(r * 100).toFixed(1)}%`
}

const TIME_FORMAT = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})

/** 接口里带时区的时间写成“2026-11-23 15:40”，一律按北京时间 */
export function timeText(iso: string): string {
  const t = new Date(iso)
  if (Number.isNaN(t.getTime())) return iso
  const p = Object.fromEntries(TIME_FORMAT.formatToParts(t).map((x) => [x.type, x.value]))
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`
}

/** 变更日志“对象”一列：仓库写成“仓库 · 名称” */
export function logObjectText(log: Pick<RegionChangeLog, 'objectType' | 'objectName'>): string {
  return log.objectType === 'warehouse' ? `仓库 · ${log.objectName}` : log.objectName
}
