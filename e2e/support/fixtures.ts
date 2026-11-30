/* 用例共用的东西：按身份打开页面、读侧栏、盯住页面上的报错。
 *
 * 现在登录还没有接入，生产构建打开只有“未登录”页。所以用例对着前端的开发服务器跑，
 * 身份用开发模式才有的本地开发会话（frontend/src/session/dev/）：它把身份存在浏览器的 localStorage 里。
 * 登录接入以后，把 signInAs 换成走替身登录页，用例本身不用改。 */
import { test as base, expect, type Locator, type Page } from '@playwright/test'
import { devState, type DevState, type Identity } from './registry'

/** 开发会话在 localStorage 里的键，见 frontend/src/session/dev/dev-source.ts 的 DEV_SESSION_KEY */
const DEV_SESSION_KEY = 'stp-dev-session'

/** 前端 mock 的会话在 localStorage 里的键，见 frontend/src/mock/session-state.ts 的 MOCK_SESSION_KEY。
 * 有的页面的 mock 和后端一样按“谁在调”回答（不是这个端的人给 1102），所以 mock 的会话要和开发会话是同一个端 */
const MOCK_SESSION_KEY = 'stp-mock-session'

/* 已知缺的文件：前端工程还没有站点图标，浏览器自己去取 /favicon.ico 会得到 404。补上图标以后把这一项删掉。 */
const KNOWN_MISSING = ['/favicon.ico']

export interface Shell {
  /** 以某个身份开始：在页面的脚本运行之前把开发会话写好。传 null 表示没有登录。
   * 只在这个标签页第一次打开页面时写一次，之后用例里通过面板做的切换不会被盖掉。 */
  signInAs(id: Identity | null): Promise<void>
  /** 侧栏现在的样子：分组和每组里的菜单名称 */
  sidebar(): Promise<{ group: string; items: string[] }[]>
  menuItem(title: string): Locator
  /** 通过页面右下角的开发会话面板改一项（会重新加载页面） */
  setInPanel(field: keyof DevState | 'role', value: string): Promise<void>
}

export const test = base.extend<{ shell: Shell; pageProblems: string[] }>({
  /* 页面脚本报错、控制台的 error、请求失败一律算用例失败：外壳能点开但控制台在报错，不算好的 */
  pageProblems: [
    async ({ page }, use) => {
      const problems: string[] = []
      page.on('pageerror', (e) => problems.push(`页面脚本报错：${e.message}`))
      page.on('console', (m) => {
        /* 资源加载失败在下面按地址记，这里不重复记那句不带地址的话 */
        if (m.type() === 'error' && !m.text().startsWith('Failed to load resource')) problems.push(`控制台 error：${m.text()}`)
      })
      page.on('response', (r) => {
        if (r.status() >= 400 && !KNOWN_MISSING.includes(new URL(r.url()).pathname)) problems.push(`请求失败：${r.status()} ${r.url()}`)
      })
      page.on('requestfailed', (r) => {
        /* 切换页面时被取消的请求不算 */
        if (r.failure()?.errorText !== 'net::ERR_ABORTED') problems.push(`请求没有发出去：${r.url()} ${r.failure()?.errorText}`)
      })
      await use(problems)
      expect(problems, '页面上不应该有脚本报错、控制台 error 或失败的请求').toEqual([])
    },
    { auto: true },
  ],

  shell: async ({ page }, use) => {
    await use({
      async signInAs(id) {
        await page.addInitScript(
          ([key, state, mockKey, mockState]) => {
            if (window.sessionStorage.getItem('e2e-seeded')) return
            window.sessionStorage.setItem('e2e-seeded', '1')
            window.localStorage.setItem(key, state)
            window.localStorage.setItem(mockKey, mockState)
          },
          [DEV_SESSION_KEY, JSON.stringify(devState(id)), MOCK_SESSION_KEY, JSON.stringify({ loggedIn: id !== null, portal: id?.portal ?? 'upstream' })] as const,
        )
      },
      async sidebar() {
        return page.locator('.stp-side').evaluate((side) => {
          const out: { group: string; items: string[] }[] = []
          for (const el of Array.from(side.children)) {
            if (el.classList.contains('stp-menu-group')) out.push({ group: (el.textContent || '').trim(), items: [] })
            else if (el.classList.contains('stp-menu-item')) {
              /* 菜单名称是图标后面的第一个 span；“二期”角标在另一个 span 里 */
              const title = el.querySelector(':scope > span:not(.stp-menu-phase)')
              out[out.length - 1]?.items.push((title?.textContent || '').trim())
            }
          }
          return out
        })
      },
      menuItem(title) {
        return page.locator('.stp-side .stp-menu-item').filter({ has: page.locator('span', { hasText: new RegExp(`^${escapeRegExp(title)}$`) }) })
      },
      async setInPanel(field, value) {
        const panel = page.locator('.stp-dev-panel')
        if (!(await panel.locator('.stp-dev-body').isVisible())) await panel.locator('.stp-dev-toggle').click()
        await Promise.all([page.waitForEvent('load'), panel.locator(`select[data-dev="${field}"]`).selectOption(value)])
      },
    })
  },
})

export { expect }

export function escapeRegExp(s: string): string {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

/** 当前地址的路径部分 */
export function pathOf(page: Page): string {
  return new URL(page.url()).pathname
}

/** 等路由停在某个路径上 */
export async function expectPath(page: Page, path: string): Promise<void> {
  await expect.poll(() => pathOf(page), { message: `地址应该是 ${path}` }).toBe(path)
}

/** 资格拦截页内容区里的那张拦截卡片（占位视图也是一张卡片，按卡片上的话区分） */
export function lockCard(page: Page): Locator {
  return page.locator('.stp-content > .card', { hasText: '暂时不能使用' })
}
