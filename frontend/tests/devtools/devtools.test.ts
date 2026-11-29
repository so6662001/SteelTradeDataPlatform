/* 开发设置（src/devtools）：选会话从哪里来、mock 开不开；只在开发模式下可用，生产构建里不带。 */
import { mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, type Router } from 'vue-router'
import { getSession } from '@/api/sdp-biz-api'
import { installDevTools } from '@/devtools'
import DevToolsPanel from '@/devtools/DevToolsPanel.vue'
import { DEVTOOLS_KEY, createDevSettings } from '@/devtools/settings'
import { MOCK_SESSION_KEY } from '@/mock/session-state'
import { MOCK_SETTINGS_KEY, createMockSettings } from '@/mock/settings'
import { setRequestInterceptor } from '@/request'
import { createAppRouter } from '@/router'
import { resetSessionSource, setSessionSource } from '@/session/source'
import { goExternal, reloadPage } from '@/utils/navigate'
import { fakeSource, sessionOf } from '../helpers/app'
import { readSrc } from '../helpers/prototype'

vi.mock('@/utils/navigate', async (orig) => ({ ...(await orig<typeof import('@/utils/navigate')>()), goExternal: vi.fn(), reloadPage: vi.fn() }))

const fetchMock = vi.fn<(url: string, init: RequestInit) => Promise<Response>>()

async function routerAt(path: string): Promise<Router> {
  setSessionSource(fakeSource(sessionOf('upstream')))
  const router = createAppRouter({ history: createMemoryHistory(), pinia: createPinia() })
  await router.push(path)
  await router.isReady()
  return router
}

beforeEach(() => {
  vi.mocked(goExternal).mockClear()
  vi.mocked(reloadPage).mockClear()
  fetchMock.mockReset()
  fetchMock.mockImplementation(async () => new Response(JSON.stringify({ code: 1101, message: '未登录', requestId: 'r', data: null }), { status: 401 }))
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => {
  setRequestInterceptor(null)
  resetSessionSource()
})

describe('会话来源的选择', () => {
  it('默认是本地开发会话；环境变量 VITE_SESSION_SOURCE 可以改成后端会话', () => {
    expect(createDevSettings().sessionSource()).toBe('dev')
    expect(createDevSettings(window.localStorage, 'api').sessionSource()).toBe('api')
    vi.stubEnv('VITE_SESSION_SOURCE', 'api')
    expect(createDevSettings().sessionSource()).toBe('api')
  })

  it('环境变量写了不认识的值：按默认', () => {
    expect(createDevSettings(window.localStorage, 'backend').sessionSource()).toBe('dev')
    expect(createDevSettings(window.localStorage, '').sessionSource()).toBe('dev')
  })

  it('面板里改过以后以面板为准，存在浏览器的 localStorage 里', () => {
    const s = createDevSettings(window.localStorage, 'dev')
    s.setSessionSource('api')
    expect(JSON.parse(window.localStorage.getItem(DEVTOOLS_KEY)!)).toEqual({ sessionSource: 'api' })
    expect(createDevSettings(window.localStorage, 'dev').sessionSource()).toBe('api')
    s.reset()
    expect(s.sessionSource()).toBe('dev')
  })

  it('存下来的内容被改坏了也不出错', () => {
    window.localStorage.setItem(DEVTOOLS_KEY, '{不是 JSON')
    expect(createDevSettings().sessionSource()).toBe('dev')
    window.localStorage.setItem(DEVTOOLS_KEY, JSON.stringify({ sessionSource: 'root' }))
    expect(createDevSettings().sessionSource()).toBe('dev')
  })
})

describe('装上开发设置', () => {
  it('挂上面板，装上 mock 层，告诉入口这次用哪种会话来源', async () => {
    const router = await routerAt('/upstream/dashboard')
    expect(installDevTools(router)).toEqual({ sessionSource: 'dev' })
    expect(document.querySelector('#stp-devtools .stp-devtools-panel')).not.toBeNull()
    /* mock 默认是关的：请求照常发给后端 */
    await getSession({ silent: true }).catch(() => undefined)
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('VITE_MOCK=all：请求由 mock 回，不发后端', async () => {
    vi.stubEnv('VITE_MOCK', 'all')
    vi.stubEnv('VITE_SESSION_SOURCE', 'api')
    vi.spyOn(console, 'debug').mockImplementation(() => undefined)
    const router = await routerAt('/upstream/dashboard')
    expect(installDevTools(router)).toEqual({ sessionSource: 'api' })
    expect(await getSession()).toMatchObject({ userName: '周立明' })
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('只对当前页面开：按路由名判断', async () => {
    vi.stubEnv('VITE_MOCK', 'upstream-query,session')
    vi.spyOn(console, 'debug').mockImplementation(() => undefined)
    const router = await routerAt('/upstream/dashboard')
    installDevTools(router)
    /* 会话接口由 session 这一项决定，和在哪个页面无关 */
    expect(await getSession()).toMatchObject({ userName: '周立明' })
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('开关里写了工程里没有的页面名：在控制台提醒', async () => {
    vi.stubEnv('VITE_MOCK', 'upstream-dashbord')
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined)
    installDevTools(await routerAt('/upstream/dashboard'))
    expect(warn).toHaveBeenCalledWith(expect.stringContaining('upstream-dashbord'))
  })

  it('不是开发模式：直接报错，什么都不装', async () => {
    const router = await routerAt('/upstream/dashboard')
    vi.stubEnv('DEV', false)
    expect(() => installDevTools(router)).toThrow('开发设置只能在开发模式下使用')
    expect(document.getElementById('stp-devtools')).toBeNull()
  })
})

describe('开发设置面板', () => {
  async function panel(path = '/upstream/dashboard', env: { mock?: string; source?: string } = {}) {
    const router = await routerAt(path)
    const dev = createDevSettings(window.localStorage, env.source)
    const mock = createMockSettings(window.localStorage, env.mock)
    const pageNames = router.getRoutes().map((r) => String(r.name))
    const w = mount(DevToolsPanel, { props: { dev, mock, router, pageNames }, attachTo: document.body })
    await w.find('.stp-devtools-toggle').trigger('click')
    const select = (name: string) => w.find(`[data-devtools="${name}"]`)
    return { w, dev, mock, select }
  }

  it('默认收起；展开后说明这是仅开发模式可见的', async () => {
    const { w } = await panel()
    expect(w.text()).toContain('仅开发模式可见')
    expect(w.findAll('select').map((s) => s.attributes('data-devtools'))).toEqual(['sessionSource', 'mockMode'])
    await w.find('.stp-devtools-toggle').trigger('click')
    expect(w.find('.stp-devtools-body').exists()).toBe(false)
  })

  it('选后端会话：记下来，回到入口重新进', async () => {
    const { dev, select } = await panel()
    await select('sessionSource').setValue('api')
    expect(dev.sessionSource()).toBe('api')
    expect(goExternal).toHaveBeenCalledWith('/')
  })

  it('mock 选“全部”：记下来，重新加载页面；按钮上标出 mock 开着', async () => {
    const { w, mock, select } = await panel()
    await select('mockMode').setValue('all')
    expect(mock.get().switch).toBe('all')
    expect(mock.effectiveSwitch().mode).toBe('all')
    expect(reloadPage).toHaveBeenCalledTimes(1)
    expect(w.find('.stp-devtools-toggle').text()).toContain('mock')
    expect(w.find('[data-devtools="faultCode"]').exists()).toBe(true)
  })

  it('mock 选“只对下面的页面”：先把当前页面放进去，可以再改清单、打开或关掉当前页面', async () => {
    const { w, mock, select } = await panel('/upstream/dashboard')
    await select('mockMode').setValue('pages')
    expect(mock.get().switch).toBe('upstream-dashboard')
    await select('mockPages').setValue('upstream-dashboard, upstream-query, session, upstream-qurey')
    expect(mock.get().switch).toBe('upstream-dashboard,upstream-query,upstream-qurey')
    expect(w.find('.stp-devtools-warn').text()).toContain('upstream-qurey')
    await select('togglePage').trigger('click')
    expect(mock.get().switch).toBe('upstream-query,upstream-qurey')
    await select('mockSession').setValue('1')
    expect(mock.get().switch).toBe('upstream-query,upstream-qurey,session')
  })

  it('清单清空了就等于关掉', async () => {
    const { mock, select } = await panel('/upstream/dashboard', { mock: 'upstream-dashboard' })
    await select('togglePage').trigger('click')
    expect(mock.get().switch).toBe('off')
    expect(select('mockMode').element).toHaveProperty('value', 'off')
  })

  it('模拟出错和延迟', async () => {
    const { mock, select } = await panel('/upstream/dashboard', { mock: 'all' })
    await select('faultCode').setValue(1102)
    expect(mock.get().fault).toEqual({ code: 1102 })
    await select('faultOperation').setValue('switchPortal')
    expect(mock.get().fault).toEqual({ code: 1102, operationId: 'switchPortal' })
    await select('faultCode').setValue(0)
    expect(mock.get().fault).toBeNull()
    await select('delay').setValue('500')
    expect(mock.get().delay).toBe(500)
  })

  it('会话接口由 mock 回的时候，可以选 mock 的登录状态和身份（原型的三个示例身份）', async () => {
    const none = await panel('/upstream/dashboard', { mock: 'all', source: 'dev' })
    expect(none.select('sessionPortal').exists()).toBe(false)
    none.w.unmount()
    const { w, select } = await panel('/upstream/dashboard', { mock: 'all', source: 'api' })
    expect(select('sessionPortal').findAll('option').map((o) => o.text())).toEqual(['示例厂家（上游厂家端）', '示例钢贸企业（下游钢贸端）', '运营人员（平台运营后台）'])
    await select('sessionPortal').setValue('admin')
    await select('sessionLoggedIn').setValue('0')
    expect(JSON.parse(window.localStorage.getItem(MOCK_SESSION_KEY)!)).toEqual({ loggedIn: false, portal: 'admin' })
    expect(goExternal).toHaveBeenCalledTimes(2)
    w.unmount()
  })

  it('恢复默认：三处存下来的设置都清掉', async () => {
    const { w, select } = await panel('/upstream/dashboard', { mock: 'all', source: 'api' })
    await select('sessionPortal').setValue('downstream')
    await select('delay').setValue('200')
    await select('sessionSource').setValue('dev')
    await w.find('.stp-devtools-reset').trigger('click')
    expect([DEVTOOLS_KEY, MOCK_SETTINGS_KEY, MOCK_SESSION_KEY].map((k) => window.localStorage.getItem(k))).toEqual([null, null, null])
  })
})

describe('开发设置和 mock 只在开发模式下加载', () => {
  const files = import.meta.glob('/src/**/*.{ts,vue}', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
  /** 一个文件里引入了哪些模块（静态引入和动态引入都算） */
  const imports = (code: string): string[] => Array.from(code.matchAll(/(?:\bfrom|\bimport)\s*\(?\s*['"]([^'"]+)['"]/g)).map((m) => m[1])
  const dirOf = (file: string): string => file.slice(0, file.lastIndexOf('/'))
  /** 把引入的写法换成 /src/ 开头的路径 */
  function resolve(file: string, spec: string): string {
    if (spec.startsWith('@/')) return '/src/' + spec.slice(2)
    if (!spec.startsWith('.')) return spec
    const parts = dirOf(file).split('/')
    for (const seg of spec.split('/')) {
      if (seg === '..') parts.pop()
      else if (seg !== '.') parts.push(seg)
    }
    return parts.join('/')
  }
  const usersOf = (dir: string): string[] =>
    Object.entries(files)
      .filter(([file, code]) => !file.startsWith(dir + '/') && imports(code).some((spec) => (resolve(file, spec) + '/').startsWith(dir + '/')))
      .map(([file]) => file)
      .sort()

  it('入口只在 import.meta.env.DEV 为真时才动态加载 src/devtools', () => {
    const main = readSrc('src/main.ts')
    const m = /if \(import\.meta\.env\.DEV\) \{([\s\S]*?)\n {2}\}/.exec(main)
    expect(m).not.toBeNull()
    expect(m![1]).toContain("await import('./devtools')")
    expect(main).not.toMatch(/^import .*(devtools|mock)/m)
    expect(imports(main).filter((spec) => /devtools|mock/.test(spec))).toEqual(['./devtools'])
    /* 用不用本地开发会话，由开发设置决定 */
    expect(m![1]).toMatch(/sessionSource === 'dev'\) \{\s+const \{ installDevSession \} = await import\('\.\/session\/dev'\)/)
  })

  it('除了入口，没有别的地方引入 src/devtools', () => {
    expect(Object.keys(files).length).toBeGreaterThan(50)
    expect(usersOf('/src/devtools')).toEqual(['/src/main.ts'])
  })

  it('除了开发设置，没有别的地方引入 src/mock：页面、请求层、会话、生成的接口方法都不认识它', () => {
    expect(usersOf('/src/mock')).toEqual(['/src/devtools/DevToolsPanel.vue', '/src/devtools/index.ts'])
  })

  it('只有 src/mock 读原型的文件', () => {
    const readers = Object.entries(files)
      .filter(([, code]) => imports(code).some((spec) => spec.includes('docs/prototype')))
      .map(([file]) => file)
    expect(readers).toEqual(['/src/mock/prototype.ts'])
  })

  it('请求层的拦截器只有 mock 层在装', () => {
    const users = Object.entries(files)
      .filter(([file, code]) => file !== '/src/request/index.ts' && code.includes('setRequestInterceptor'))
      .map(([file]) => file)
    expect(users).toEqual(['/src/mock/index.ts'])
  })
})
