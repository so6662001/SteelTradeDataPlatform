/* 比哪些页面，以及每个页面的结果长什么样。pages.spec.ts 量，report.spec.ts 汇总，两边都从这里取。 */
import { PORTALS, PORTAL_KEYS, pagesOf, type Portal } from '../support/registry'
import type { Diff } from './diff'

export interface PairResult {
  name: string
  browser: string
  viewport: { width: number; height: number }
  portal: Portal
  key: string
  title: string
  variant: 'normal' | 'locked'
  protoUrl: string
  projectPath: string
  screenshots: { proto: string; project: string } | null
  elements: { proto: number; project: number }
  /** 每个元素比多少个计算样式 */
  styleProps: number
  compared: number
  /** 原样量出来的差异；step 是解释它的那一条已知差异的 id，null 表示全部抹平以后它还在 */
  diffs: (Diff & { step: string | null })[]
  /** 抹平过程中才冒出来、到最后还在的差异（原样比的时候被别的差异盖住了） */
  late: Diff[]
  hover: { item: string; diffs: Diff[] } | null
  /** 两个下拉菜单。diffs：原样比；remaining：把原型独有的“返回原型入口”去掉以后再比 */
  dropdowns: { name: string; proto: string[]; project: string[]; diffs: Diff[]; remaining: Diff[] }[]
  /** 抹平以后按像素比的结果。differing：有任何色差的像素数；clearlyDiffering：某个通道差了 32 以上的像素数；maxDelta：最大的通道差（0–255） */
  pixels: { region: string; protoSize: string; projectSize: string; differing: number; clearlyDiffering: number; maxDelta: number; total: number; box: string | null; diffImage: string | null }[]
}

export interface Pair {
  portal: Portal
  key: string
  variant: 'normal' | 'locked'
  screenshot: boolean
}

/* 截图的页面：每个端取首页、菜单最后一项（高亮在侧栏最下面）、菜单名称最长的一项。其余页面只量不截图。 */
function screenshotKeys(portal: Portal): string[] {
  const items = PORTALS[portal].menu.flatMap((g) => g.items)
  const longest = items.filter((m) => m.key !== PORTALS[portal].home).reduce((a, b) => (b.title.length > a.title.length ? b : a))
  return [...new Set([PORTALS[portal].home, items[items.length - 1]!.key, longest.key])]
}

export const PAIRS: Pair[] = [
  ...PORTAL_KEYS.flatMap((portal) => {
    const shots = screenshotKeys(portal)
    return pagesOf(portal).map((p): Pair => ({ portal, key: p.key, variant: 'normal', screenshot: shots.includes(p.key) }))
  }),
  /* 没有厂家资格时的外壳：菜单上的锁、内容区的拦截卡片 */
  { portal: 'upstream', key: PORTALS.upstream.home, variant: 'locked', screenshot: true },
]

export const pairName = (p: Pair): string => `${p.portal}-${p.key}${p.variant === 'locked' ? '-locked' : ''}`
