/* 这一页取数的几样公共做法：把分页的列表取完、所在地的名称。 */
import {
  listAdminAdmissions,
  listAdminDeclarationChecks,
  listRegions,
  type AdmissionListItem,
  type ListingCheck,
} from '@/api/sdp-biz-api'

/** 一页取多少（契约的上限） */
export const PAGE_SIZE = 100
/** 最多取几页。指标卡、页签上的数和“意向里出现最多的货物”都是拿取到的行算的，取不完时页面上写明 */
export const MAX_PAGES = 5

export interface Loaded<T> {
  items: T[]
  /** 后面还有没取的 */
  truncated: boolean
}

async function drain<T>(fetchPage: (cursor: string | undefined) => Promise<{ items: T[]; nextCursor?: string }>): Promise<Loaded<T>> {
  const items: T[] = []
  let cursor: string | undefined
  for (let i = 0; i < MAX_PAGES; i++) {
    const page = await fetchPage(cursor)
    items.push(...page.items)
    cursor = page.nextCursor
    if (!cursor) return { items, truncated: false }
  }
  return { items, truncated: true }
}

/** 全部状态的准入申请，新建的在前 */
export const loadAdmissions = (): Promise<Loaded<AdmissionListItem>> => drain((cursor) => listAdminAdmissions({ cursor, pageSize: PAGE_SIZE }))

/** 申报核对的全部结果 */
export const loadChecks = (): Promise<Loaded<ListingCheck>> => drain((cursor) => listAdminDeclarationChecks({ cursor, pageSize: PAGE_SIZE }))

/** 行政区划代码 → 带上级的全称（“江苏省 · 无锡市”）。只有省、地两级 */
export type RegionNames = Map<string, string>

/* 行政区划要“全品类主数据、地区与仓库”的查看权限，数据质量专员没有：静默地取，取不到页面上显示代码，不弹提示也不转无权限页 */
export async function loadRegionNames(): Promise<RegionNames> {
  try {
    const list = await listRegions({}, { silent: true })
    return new Map(list.items.map((r) => [r.regionCode, r.fullName]))
  } catch {
    return new Map()
  }
}

/** 所在地怎么写：有名称写名称（县级代码落到所在的地级），查不到写代码，没填写“—” */
export function regionText(code: string | undefined, names: RegionNames): string {
  if (!code) return '—'
  return names.get(code) ?? names.get(`${code.slice(0, 4)}00`) ?? code
}
