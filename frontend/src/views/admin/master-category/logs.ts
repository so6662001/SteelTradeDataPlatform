/* 主数据变更日志：品类树、统计维度（分段、规格归一）、材质与品牌三个接口各有一份，页面上合成一张表，按时间从新到旧。
 * 三份各自一页一页往后取。合并时只排到“还有下一页的那几份里最晚取到的那个时刻”为止：
 * 再往后的行可能被还没取的那一页里更新的记录插队，等“加载更多”取到了再排出来。 */
import type { CategoryChangeLog, DimensionChangeLog, MaterialChangeLog } from '@/api/sdp-biz-api'

export type LogSource = 'category' | 'dimension' | 'material'

export interface LogRow {
  key: string
  source: LogSource
  occurredAt: string
  operatorName: string
  object: string
  content: string
  impact: string | null
}

const DIMENSION_OBJECTS: Record<DimensionChangeLog['objectType'], string> = {
  std_value: '标准规格与取值',
  alias: '规格别名',
  dn_map: '公称口径对照',
  merge_group: '规格合并组',
  tolerance: '规格归一',
  band_scheme: '分段字典',
  theory_weight: '理论重量',
}

const MATERIAL_OBJECTS: Record<MaterialChangeLog['objectType'], string> = { grade: '牌号', mill: '生产厂家', brand: '品牌' }

export function categoryLogRow(l: CategoryChangeLog): LogRow {
  return { key: `category-${l.logId}`, source: 'category', occurredAt: l.occurredAt, operatorName: l.operatorName, object: l.objectName, content: l.content, impact: l.impact }
}

export function dimensionLogRow(l: DimensionChangeLog): LogRow {
  return { key: `dimension-${l.logId}`, source: 'dimension', occurredAt: l.occurredAt, operatorName: l.operatorName, object: `${DIMENSION_OBJECTS[l.objectType]} · ${l.objectName}`, content: l.content, impact: l.impact }
}

export function materialLogRow(l: MaterialChangeLog): LogRow {
  return { key: `material-${l.logId}`, source: 'material', occurredAt: l.occurredAt, operatorName: l.operatorName, object: `${MATERIAL_OBJECTS[l.objectType]} · ${l.objectName}`, content: l.content, impact: l.impact }
}

export interface LogFeed {
  rows: LogRow[]
  /** 这一份还有没有下一页 */
  more: boolean
}

const time = (iso: string): number => new Date(iso).getTime()

/** 把几份日志合成一张表。返回能确定顺序的那些行，和后面还有没有 */
export function mergeLogs(feeds: LogFeed[]): { rows: LogRow[]; more: boolean } {
  const all = feeds.flatMap((f) => f.rows).sort((a, b) => time(b.occurredAt) - time(a.occurredAt) || a.key.localeCompare(b.key))
  const open = feeds.filter((f) => f.more)
  if (!open.length) return { rows: all, more: false }
  /* 还有下一页的那一份里，已经取到的最旧的时刻；比它更旧的行先不排出来。一行都没取到的那一份挡住全部 */
  const floor = Math.max(...open.map((f) => (f.rows.length ? Math.min(...f.rows.map((r) => time(r.occurredAt))) : Number.POSITIVE_INFINITY)))
  return { rows: all.filter((r) => time(r.occurredAt) >= floor), more: true }
}
