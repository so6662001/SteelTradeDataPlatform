/* “非钢材下游准入与申报核对”页面内容和原型不一样、但是有意的地方。
 * 比对的时候按这里的顺序一条一条“抹平”（只改浏览器里的画面，不改工程代码也不改原型文件），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。
 *
 * 这个页面和原型的不同主要是四类：
 *   1. 原型演示用的东西不做（“原型展示 N 条示例”“数字为示例”“原型：模拟赵启明复核通过”）；
 *   2. 示例数据不同：mock 的示例数据是后端任务按契约写的，企业、日期、家数和原型不一样；
 *   3. 现在没有接口的数据位：照原型画出来，取值写“—”或者整块说明等什么，按钮灰着；
 *   4. 接口的规则和原型的演示不同（下过结论的申请不能“重新审核”、通知没有通知方式、核对参数要不要复核没定）。 */
import type { Page } from '@playwright/test'
import type { Scope } from './admin-ns-downstream.measure'

export type { Scope }

export interface KnownDifference {
  id: string
  /** 在哪里用：页面本身、某个页签，还是某个弹窗 */
  scopes: Scope[]
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  apply(proto: Page, project: Page): Promise<void>
}

export interface OpenDifference {
  /** 页面，或者弹窗的名字 */
  where: string
  key: string
  prop: string
  note: string
}

export const KNOWN_DIFFERENCES: KnownDifference[] = []

export const OPEN_DIFFERENCES: OpenDifference[] = []

export const NOT_MEASURED: { title: string; ref: string }[] = []
