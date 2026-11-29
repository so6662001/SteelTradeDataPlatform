/* 调后端会话接口的会话来源（src/session/api-source.ts）：应用启动时装上的就是它，生产构建只有它。
 * 1101 当作没有登录；别的失败不当作没有登录；切换身份调切换接口；去登录跳 VITE_LOGIN_URL。
 * 后半部分把它和 mock 接起来：开了 mock 时不发后端，拿到的是原型的示例身份。 */
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import { mocks } from '@/mock/handlers'
import { writeMockSession } from '@/mock/session-state'
import { createMockTransport } from '@/mock/transport'
import { mockApplies, parseMockSwitch } from '@/mock/switch'
import { type ApiError, setApiErrorHandler, setRequestInterceptor } from '@/request'
import { createAppRouter } from '@/router'
import { apiSessionSource, loginUrl, toSessionInfo } from '@/session/api-source'
import { pendingSessionSource, resetSessionSource, setSessionSource } from '@/session/source'
import { useSessionStore } from '@/session/store'
import { goExternal } from '@/utils/navigate'
import { readSrc } from '../helpers/prototype'

vi.mock('@/utils/navigate', async (orig) => ({ ...(await orig<typeof import('@/utils/navigate')>()), goExternal: vi.fn() }))

const fetchMock = vi.fn<(url: string, init: RequestInit) => Promise<Response>>()
const handled: ApiError[] = []
const reply = (status: number, code: number, data: unknown, message = 'OK') =>
  fetchMock.mockImplementation(async () => new Response(JSON.stringify({ code, message, requestId: 'req-00000000000000aa', data }), { status, headers: { 'Content-Type': 'application/json' } }))

const DTO = {
  userName: '甲',
  account: 'jia',
  orgName: '某某钢铁有限公司',
  orgShortName: '某某钢铁',
  portal: 'upstream' as const,
  portals: ['upstream' as const, 'downstream' as const],
  roles: ['UP_ANALYST'],
  roleName: '数据分析员',
  upstream: { qualStatus: 'wait2' as const, hasSteelQual: false, priceGateOpen: true },
  unreadCount: 7,
}

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
  vi.mocked(goExternal).mockClear()
  handled.length = 0
  setApiErrorHandler((err) => void handled.push(err))
})

afterEach(() => {
  setApiErrorHandler(null)
  setRequestInterceptor(null)
  resetSessionSource()
})

describe('取会话', () => {
  it('调 GET /api/biz/session，只带同源的 Cookie，不带任何身份参数', async () => {
    reply(200, 0, DTO)
    expect(await apiSessionSource.load()).toEqual(DTO)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/biz/session')
    expect(init.method).toBe('GET')
    expect(init.credentials).toBe('same-origin')
    expect(init.body).toBeUndefined()
    expect(Object.keys(init.headers as object)).toEqual(['Accept'])
  })

  it('接口返回 1101：就是没有登录，返回 null，不弹提示', async () => {
    reply(401, 1101, null, '未登录或登录已失效')
    expect(await apiSessionSource.load()).toBeNull()
    expect(handled).toEqual([])
  })

  it('被网关拦下的 401（不是统一结构）也当作没有登录', async () => {
    fetchMock.mockImplementation(async () => new Response('Unauthorized', { status: 401 }))
    expect(await apiSessionSource.load()).toBeNull()
  })

  it('别的失败不当作没有登录：原样抛出，由进页面的地方提示', async () => {
    reply(500, 5001, null, '系统内部错误')
    await expect(apiSessionSource.load()).rejects.toMatchObject({ kind: 'server', code: 5001, handled: false })
    reply(403, 1102, null, '没有权限')
    await expect(apiSessionSource.load()).rejects.toMatchObject({ kind: 'forbidden' })
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    await expect(apiSessionSource.load()).rejects.toMatchObject({ kind: 'network' })
    expect(handled).toEqual([])
  })

  it('取会话的请求不会因为切换页面被取消', async () => {
    reply(200, 0, DTO)
    await apiSessionSource.load()
    const signal = fetchMock.mock.calls[0][1].signal as AbortSignal
    const { cancelPageRequests } = await import('@/request')
    cancelPageRequests()
    expect(signal.aborted).toBe(false)
  })

  it('接口的会话转成前端的会话：字段一一对应，没有的可选字段不出现', () => {
    expect(toSessionInfo(DTO)).toEqual(DTO)
    const min = toSessionInfo({ userName: '乙', account: 'yi', orgName: '运营部门', portal: 'admin', portals: ['admin'], roles: ['OP_AUDITOR'] })
    expect(min).toEqual({ userName: '乙', account: 'yi', orgName: '运营部门', portal: 'admin', portals: ['admin'], roles: ['OP_AUDITOR'], orgShortName: undefined, roleName: undefined, upstream: undefined, unreadCount: undefined })
    /* 转出来的是新的对象，改它不影响接口返回的那份 */
    toSessionInfo(DTO).portals.push('admin')
    expect(DTO.portals).toEqual(['upstream', 'downstream'])
  })
})

describe('切换身份', () => {
  it('调 POST /api/biz/session/switch-portal，请求体只有要切到的端', async () => {
    reply(200, 0, { ...DTO, portal: 'downstream', roles: ['DN_ADMIN'], upstream: undefined })
    const info = await apiSessionSource.switchPortal('downstream')
    expect(info).toMatchObject({ portal: 'downstream', roles: ['DN_ADMIN'] })
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/biz/session/switch-portal')
    expect(init.method).toBe('POST')
    expect(JSON.parse(init.body as string)).toEqual({ portal: 'downstream' })
  })

  it('没有这个身份（1102）：失败并按统一的方式提示，是“只提示”而不是转到无权限页', async () => {
    const ctxs: string[] = []
    setApiErrorHandler((err, ctx) => {
      handled.push(err)
      ctxs.push(ctx.onForbidden)
    })
    reply(403, 1102, null, '没有这个身份')
    await expect(apiSessionSource.switchPortal('admin')).rejects.toMatchObject({ kind: 'forbidden', code: 1102, message: '没有这个身份' })
    expect(ctxs).toEqual(['message'])
  })
})

describe('去登录', () => {
  it('没有配 VITE_LOGIN_URL：不跳转，返回 false', () => {
    expect(apiSessionSource.login('/upstream/dashboard')).toBe(false)
    expect(goExternal).not.toHaveBeenCalled()
  })

  it('配了 VITE_LOGIN_URL：跳过去，带上登录后要回到的地址', () => {
    vi.stubEnv('VITE_LOGIN_URL', '/stub/identity/login')
    expect(apiSessionSource.login('/upstream/query?cat=管材')).toBe(true)
    expect(goExternal).toHaveBeenCalledWith('/stub/identity/login?redirect=' + encodeURIComponent('/upstream/query?cat=管材'))
    expect(loginUrl('https://hdz.example/login?from=sdp', '/admin')).toBe('https://hdz.example/login?from=sdp&redirect=%2Fadmin')
  })
})

describe('应用启动时装上的是它', () => {
  const main = readSrc('src/main.ts')

  it('入口静态引入后端会话来源，并且无条件装上（不在开发模式的分支里）', () => {
    expect(main).toMatch(/^import \{ apiSessionSource \} from '\.\/session\/api-source'$/m)
    const devBlock = /if \(import\.meta\.env\.DEV\) \{([\s\S]*?)\n {2}\}/.exec(main)!
    expect(devBlock).not.toBeNull()
    const install = main.indexOf('setSessionSource(apiSessionSource)')
    expect(install).toBeGreaterThan(-1)
    expect(install).toBeLessThan(devBlock.index)
    expect(devBlock[1]).not.toContain('apiSessionSource')
    /* 装上的那一行在 bootstrap 的最外层（两个空格的缩进），不在任何条件里 */
    expect(main).toMatch(/\n {2}setSessionSource\(apiSessionSource\)\n/)
  })

  it('模块的初始值仍然是“一律没有登录”的空来源：入口没装来源时什么页面都进不去', async () => {
    resetSessionSource()
    const { getSessionSource } = await import('@/session/source')
    expect(getSessionSource()).toBe(pendingSessionSource)
    expect(await pendingSessionSource.load()).toBeNull()
  })

  it('后端会话来源不引入开发会话、mock、开发设置', () => {
    const code = readSrc('src/session/api-source.ts')
    expect(code).not.toMatch(/session\/dev|\.\/dev|@\/mock|@\/devtools/)
  })
})

describe('后端会话来源配合 mock', () => {
  /** 像应用启动那样：装上后端会话来源，建路由，走到某个地址 */
  async function start(path: string, sw = 'all') {
    setRequestInterceptor(createMockTransport({ registry: mocks, applies: (tags) => mockApplies(parseMockSwitch(sw), undefined, tags) }))
    setSessionSource(apiSessionSource)
    const pinia = createPinia()
    setActivePinia(pinia)
    const router = createAppRouter({ history: createMemoryHistory(), pinia })
    await router.push(path)
    await router.isReady()
    return { router, session: useSessionStore(pinia) }
  }

  it('开了 mock：会话接口不发后端，进来的是原型的示例厂家', async () => {
    const { router, session } = await start('/')
    expect(fetchMock).not.toHaveBeenCalled()
    expect(router.currentRoute.value.name).toBe('upstream-dashboard')
    expect(session.info).toMatchObject({ userName: '周立明', orgName: '东岳钢铁集团有限公司', account: 'zhoulm', portal: 'upstream', roles: ['UP_ADMIN'] })
    expect(session.watermarkText).toMatch(/^东岳钢铁 zhoulm \d{4}-\d{2}-\d{2}$/)
  })

  it('mock 会话是未登录：被拦到未登录页', async () => {
    writeMockSession({ loggedIn: false })
    const { router, session } = await start('/upstream/dashboard')
    expect(router.currentRoute.value.name).toBe('login-required')
    expect(router.currentRoute.value.query).toEqual({ redirect: '/upstream/dashboard' })
    expect(session.info).toBeNull()
    expect(handled).toEqual([])
  })

  it('切换身份：换成示例钢贸企业、运营人员', async () => {
    const { session } = await start('/')
    expect(await session.switchPortal('downstream')).toMatchObject({ portal: 'downstream', userName: '陈海峰', orgName: '苏州恒运钢铁贸易有限公司', roles: ['DN_ADMIN'] })
    expect(await session.switchPortal('admin')).toMatchObject({ portal: 'admin', userName: '林若彤', roles: ['OP_OPERATOR'], roleName: '运营主管' })
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('只开了某个页面的 mock、没有写 session：会话接口照常发给后端', async () => {
    reply(200, 0, DTO)
    const { session } = await start('/', 'upstream-dashboard')
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0][0]).toBe('/api/biz/session')
    expect(session.info).toMatchObject({ userName: '甲' })
  })

  it('清单里写了 session：会话接口走 mock', async () => {
    const { session } = await start('/', 'session')
    expect(fetchMock).not.toHaveBeenCalled()
    expect(session.info).toMatchObject({ userName: '周立明' })
  })
})
