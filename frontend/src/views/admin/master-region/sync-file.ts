/* 把“同步行政区划”时选的清单文件读成接口要的清单（契约里的 RegionSyncRequest 的 items 和 retired）。
 *
 * 官方文件是什么格式还没有定（OQ-069），这里认两种写法：
 * 1. JSON：{ "items": [{ "regionCode", "name", "level", "parentCode" }], "retired": [{ "regionCode", "successorCode" }] }，
 *    或者直接是 items 那个数组。level、parentCode 可以不写，按代码推出来。
 * 2. 文本（.csv、.txt）：一行一个代码，“代码,名称”或“代码,名称,上级代码”，逗号、制表符、空格分隔都行；第一行可以是表头。
 *    文本写不了“明确停用哪个代码”，要停用用 JSON，或者勾“清单是完整的”。
 *
 * 层级和上级按国家标准代码的结构推：后四位是 0000 的是省级；后两位是 00 的是地级，上级是前两位加 0000；
 * 其余是县级，上级是前四位加 00。清单里写了的以写的为准。
 * 这里只把文件读对；清单合不合规则（上级在不在、层级变没变）由后端比对时判断（2601）。 */
import type { RegionLevel, RegionSyncEntry, RegionSyncRetire } from '@/api/sdp-biz-api'

export interface SyncList {
  items: RegionSyncEntry[]
  retired: RegionSyncRetire[]
}

/** 契约里 RegionSyncRequest 的上限 */
export const MAX_SYNC_ITEMS = 6000
export const MAX_SYNC_RETIRED = 1000
const MAX_NAME_LENGTH = 64

const CODE = /^[0-9]{6}$/
const LEVELS: readonly RegionLevel[] = ['province', 'city', 'district']

export class SyncFileError extends Error {
  constructor(message: string) {
    super(message)
    this.name = 'SyncFileError'
  }
}

export function levelOfCode(code: string): RegionLevel {
  if (code.endsWith('0000')) return 'province'
  return code.endsWith('00') ? 'city' : 'district'
}

export function parentOfCode(code: string): string | undefined {
  const level = levelOfCode(code)
  if (level === 'province') return undefined
  return level === 'city' ? `${code.slice(0, 2)}0000` : `${code.slice(0, 4)}00`
}

function entry(where: string, code: unknown, name: unknown, level: unknown, parentCode: unknown): RegionSyncEntry {
  if (typeof code !== 'string' || !CODE.test(code)) throw new SyncFileError(`${where}：行政区划代码要是 6 位数字`)
  if (typeof name !== 'string' || !name.trim()) throw new SyncFileError(`${where}：${code} 没有名称`)
  if (name.trim().length > MAX_NAME_LENGTH) throw new SyncFileError(`${where}：${code} 的名称超过 ${MAX_NAME_LENGTH} 个字`)
  if (level !== undefined && level !== null && level !== '' && !LEVELS.includes(level as RegionLevel)) {
    throw new SyncFileError(`${where}：${code} 的层级只能是 province、city、district`)
  }
  if (parentCode !== undefined && parentCode !== null && parentCode !== '' && (typeof parentCode !== 'string' || !CODE.test(parentCode))) {
    throw new SyncFileError(`${where}：${code} 的上级代码要是 6 位数字`)
  }
  const resolvedLevel = (level || levelOfCode(code)) as RegionLevel
  const resolvedParent = (parentCode as string | undefined | null) || (resolvedLevel === 'province' ? undefined : parentOfCode(code))
  return { regionCode: code, name: name.trim(), level: resolvedLevel, ...(resolvedParent ? { parentCode: resolvedParent } : {}) }
}

function finish(items: RegionSyncEntry[], retired: RegionSyncRetire[]): SyncList {
  const seen = new Set<string>()
  for (const item of items) {
    if (seen.has(item.regionCode)) throw new SyncFileError(`清单里 ${item.regionCode} 出现了两次`)
    seen.add(item.regionCode)
  }
  const retiredSeen = new Set<string>()
  for (const r of retired) {
    if (seen.has(r.regionCode)) throw new SyncFileError(`${r.regionCode} 既在清单里又在要停用的代码里`)
    if (retiredSeen.has(r.regionCode)) throw new SyncFileError(`要停用的代码里 ${r.regionCode} 出现了两次`)
    retiredSeen.add(r.regionCode)
  }
  if (!items.length && !retired.length) throw new SyncFileError('文件里没有读到任何行政区划代码')
  if (items.length > MAX_SYNC_ITEMS) throw new SyncFileError(`一份清单最多 ${MAX_SYNC_ITEMS} 个代码，这份有 ${items.length} 个，请分几次同步`)
  if (retired.length > MAX_SYNC_RETIRED) throw new SyncFileError(`一份清单最多停用 ${MAX_SYNC_RETIRED} 个代码，这份有 ${retired.length} 个`)
  return { items, retired }
}

function parseJson(text: string): SyncList {
  let raw: unknown
  try {
    raw = JSON.parse(text)
  } catch {
    throw new SyncFileError('文件不是合法的 JSON')
  }
  const root = (Array.isArray(raw) ? { items: raw } : raw) as { items?: unknown; retired?: unknown } | null
  if (!root || typeof root !== 'object' || (root.items !== undefined && !Array.isArray(root.items)) || (root.retired !== undefined && !Array.isArray(root.retired))) {
    throw new SyncFileError('JSON 的最外层要是清单数组，或者 { "items": […], "retired": […] }')
  }
  const items = ((root.items as unknown[] | undefined) ?? []).map((x, i) => {
    const o = (x && typeof x === 'object' ? x : {}) as Record<string, unknown>
    return entry(`第 ${i + 1} 项`, o.regionCode, o.name, o.level, o.parentCode)
  })
  const retired = ((root.retired as unknown[] | undefined) ?? []).map((x, i): RegionSyncRetire => {
    const o = (x && typeof x === 'object' ? x : {}) as Record<string, unknown>
    const where = `要停用的第 ${i + 1} 项`
    if (typeof o.regionCode !== 'string' || !CODE.test(o.regionCode)) throw new SyncFileError(`${where}：行政区划代码要是 6 位数字`)
    const successor = o.successorCode
    if (successor !== undefined && successor !== null && successor !== '' && (typeof successor !== 'string' || !CODE.test(successor))) {
      throw new SyncFileError(`${where}：并入的代码要是 6 位数字`)
    }
    return { regionCode: o.regionCode, ...(successor ? { successorCode: successor as string } : {}) }
  })
  return finish(items, retired)
}

function parseLines(text: string): SyncList {
  const items: RegionSyncEntry[] = []
  const lines = text.split(/\r?\n/)
  let first = true
  lines.forEach((line, index) => {
    const cells = line
      .split(/[,，\t]|\s+/)
      .map((c) => c.trim().replace(/^"(.*)"$/, '$1'))
      .filter((c) => c)
    if (!cells.length) return
    const isHeader = first && !CODE.test(cells[0])
    first = false
    if (isHeader) return
    if (cells.length < 2 || cells.length > 3) throw new SyncFileError(`第 ${index + 1} 行：要写成“代码,名称”或“代码,名称,上级代码”`)
    items.push(entry(`第 ${index + 1} 行`, cells[0], cells[1], undefined, cells[2]))
  })
  return finish(items, [])
}

/** 读清单文件的内容。fileName 只用来判断是不是 JSON；内容以 { 或 [ 开头的也按 JSON 读 */
export function parseSyncFile(text: string, fileName = ''): SyncList {
  const body = text.replace(/^\uFEFF/, '')
  if (!body.trim()) throw new SyncFileError('文件是空的')
  return /\.json$/i.test(fileName) || /^\s*[[{]/.test(body) ? parseJson(body) : parseLines(body)
}
