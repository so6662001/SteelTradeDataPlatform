/* 分品类披露粒度（T-M4-03）在本页上的写法：总览的“最细披露粒度”一列、“配置披露粒度”弹窗。
 * 原型弹窗里只有最细地区、最细时间、最细规格层级三项；接口一次要给五项，品名以下的两项原样带回去。 */
import type { DisclosureGranularityItem, DisclosureGranularityList, DisclosureGranularityValue, DisclosureSpecLevel } from '@/api/sdp-biz-api'
import { LEVELS, dateAfter } from './text'

/** 规格层级和标准化深度的对应（PV-63）；接口没有“单规格”这一档 */
export const SPEC_DEPTH: Record<DisclosureSpecLevel, number> = { PRODUCT: 2, MATERIAL: 3, SPEC_BAND: 4 }

export function specOfDepth(depth: number): DisclosureSpecLevel | null {
  return (Object.keys(SPEC_DEPTH) as DisclosureSpecLevel[]).find((k) => SPEC_DEPTH[k] === depth) ?? null
}

/** 没有权限时鼠标停上去的说明 */
export const GRAIN_FORBIDDEN = '披露粒度要有“防反推参数”的查看权限（运营、安全审计员、超级管理员），现在登录的角色没有'

const labelOf = (options: { value: string; label: string }[], value: string): string => options.find((o) => o.value === value)?.label ?? value

/** 总览一列的写法：地区 / 时间 / 规格 */
export function grainText(list: DisclosureGranularityList, v: DisclosureGranularityValue): string {
  return `${labelOf(list.options.finestRegion, v.finestRegion)} / ${labelOf(list.options.finestTime, v.finestTime)} / ${LEVELS[SPEC_DEPTH[v.specLevel] - 1].t}`
}

/** 在途的变更在总览里的标签 */
export function inFlightTag(item: DisclosureGranularityItem): string {
  if (!item.inFlight) return ''
  return item.inFlight.status === 'PENDING_EFFECTIVE' ? '变更待生效' : '变更待复核'
}

export interface GrainForm {
  geo: string
  time: string
  spec: number
  reason: string
}

export function grainForm(v: DisclosureGranularityValue): GrainForm {
  return { geo: v.finestRegion, time: v.finestTime, spec: SPEC_DEPTH[v.specLevel], reason: '' }
}

export function grainChanged(form: GrainForm, v: DisclosureGranularityValue): boolean {
  return form.geo !== v.finestRegion || form.time !== v.finestTime || form.spec !== SPEC_DEPTH[v.specLevel]
}

/** 有没有哪一项变细了（接口的选项从细到粗；规格层级数越大越细）。有就是放宽 */
export function grainLoosens(form: GrainForm, v: DisclosureGranularityValue, list: DisclosureGranularityList): boolean {
  const at = (options: { value: string }[], value: string): number => options.findIndex((o) => o.value === value)
  return (
    at(list.options.finestRegion, form.geo) < at(list.options.finestRegion, v.finestRegion) ||
    at(list.options.finestTime, form.time) < at(list.options.finestTime, v.finestTime) ||
    form.spec > SPEC_DEPTH[v.specLevel]
  )
}

/** 放宽的变更留给复核的天数：生效时间 = 今天 + 最少公告天数 + 这么多天，0 时 */
export const LOOSEN_REVIEW_DAYS = 3

/** 放宽的变更按哪一天 0 时生效提交、复核最晚到哪一天 0 时 */
export function loosenDates(minDays: number, now: Date = new Date()): { effective: string; reviewBy: string } {
  return { effective: dateAfter(minDays + LOOSEN_REVIEW_DAYS, now), reviewBy: dateAfter(LOOSEN_REVIEW_DAYS, now) }
}

/** 北京时间某日 0 时，写成接口要的时刻 */
export const startOfDay = (date: string): string => `${date}T00:00:00+08:00`

/** 为什么现在不能提交这个大类的变更；能提交是空串 */
export function cannotSubmit(item: DisclosureGranularityItem): string {
  if (item.canSubmit) return ''
  if (item.inFlight) return `这个大类已有一条在途的变更（${item.inFlight.changeNo}，${item.inFlight.status === 'PENDING_EFFECTIVE' ? '待生效' : '待复核'}），处理完才能再提交`
  if (!item.categoryEnabled) return '大类已停用，不能调整披露粒度'
  return '没有调整披露粒度的权限（要“防反推参数”的操作权限）'
}
