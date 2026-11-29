/* mock 的开关：整体开、整体关，或者只对某几个页面开。
 * 写法（环境变量 VITE_MOCK 和开发设置面板用同一种）：
 *   off                          不用 mock，请求都发给后端（默认）
 *   all                          全部走 mock，包括会话接口
 *   upstream-dashboard,session   逗号分隔的清单：页面的路由名（“端-页面标识”，见 src/router/routes.ts），
 *                                这些页面发出的请求走 mock；session 表示会话接口也走 mock
 * “页面发出的请求”按发请求时所在的页面算。会话接口（契约里带 session 标签的操作）不属于哪个页面，
 * 只由清单里有没有 session 决定。 */

export interface MockSwitch {
  mode: 'off' | 'all' | 'pages'
  /** mode 是 pages 时：哪些页面开 */
  pages: string[]
  /** mode 是 pages 时：会话接口开不开 */
  session: boolean
}

export const MOCK_OFF: MockSwitch = { mode: 'off', pages: [], session: false }

const OFF_WORDS = ['', 'off', 'false', '0', 'no']
const ALL_WORDS = ['all', 'on', 'true', '1']
export const SESSION_ITEM = 'session'
export const SESSION_TAG = 'session'

export function parseMockSwitch(raw: string | undefined | null): MockSwitch {
  const items = (raw ?? '')
    .split(',')
    .map((x) => x.trim())
    .filter((x) => x)
  if (items.length <= 1) {
    const word = (items[0] ?? '').toLowerCase()
    if (OFF_WORDS.includes(word)) return { ...MOCK_OFF }
    if (ALL_WORDS.includes(word)) return { mode: 'all', pages: [], session: true }
  }
  const pages = Array.from(new Set(items.filter((x) => x !== SESSION_ITEM)))
  return { mode: 'pages', pages, session: items.includes(SESSION_ITEM) }
}

export function formatMockSwitch(sw: MockSwitch): string {
  if (sw.mode === 'off') return 'off'
  if (sw.mode === 'all') return 'all'
  const items = [...sw.pages, ...(sw.session ? [SESSION_ITEM] : [])]
  return items.length ? items.join(',') : 'off'
}

/** 一个请求走不走 mock。page 是发请求时所在页面的路由名，tags 是这个操作在契约里的标签 */
export function mockApplies(sw: MockSwitch, page: string | undefined, tags: readonly string[]): boolean {
  if (sw.mode === 'off') return false
  if (sw.mode === 'all') return true
  if (tags.includes(SESSION_TAG)) return sw.session
  return page !== undefined && sw.pages.includes(page)
}

/** 清单里写了、但工程里没有的页面名（多半是写错了） */
export function unknownPages(sw: MockSwitch, known: readonly string[]): string[] {
  return sw.pages.filter((p) => !known.includes(p))
}
