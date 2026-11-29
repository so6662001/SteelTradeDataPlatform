/* 会话：Pinia 里的会话状态、会话来源的接口、默认的“尚未接入登录”的来源。 */
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/request'
import { getSessionSource, pendingSessionSource, resetSessionSource, setSessionSource } from '@/session/source'
import { useSessionStore } from '@/session/store'
import { goExternal, safeRedirect } from '@/utils/navigate'
import { fakeSource, sessionOf } from '../helpers/app'

vi.mock('@/utils/navigate', async (orig) => ({ ...(await orig<typeof import('@/utils/navigate')>()), goExternal: vi.fn() }))

beforeEach(() => {
  setActivePinia(createPinia())
  vi.mocked(goExternal).mockClear()
})

afterEach(() => {
  resetSessionSource()
  vi.useRealTimers()
})

describe('默认的会话来源（登录还没有接入）', () => {
  it('一律当作没有登录', async () => {
    expect(getSessionSource()).toBe(pendingSessionSource)
    expect(await pendingSessionSource.load()).toBeNull()
    expect(await pendingSessionSource.switchPortal('admin')).toBeNull()
  })

  it('没有配置登录地址时，去登录不跳转并返回 false', () => {
    expect(pendingSessionSource.login('/upstream/pool')).toBe(false)
    expect(goExternal).not.toHaveBeenCalled()
  })

  it('配置了登录地址（VITE_LOGIN_URL）时，带上登录后要回到的地址跳过去', () => {
    vi.stubEnv('VITE_LOGIN_URL', 'https://hdz.example/login')
    expect(pendingSessionSource.login('/upstream/query?cat=管材')).toBe(true)
    expect(goExternal).toHaveBeenCalledWith('https://hdz.example/login?redirect=' + encodeURIComponent('/upstream/query?cat=管材'))
    vi.stubEnv('VITE_LOGIN_URL', 'https://hdz.example/login?app=sdp')
    pendingSessionSource.login('/')
    expect(goExternal).toHaveBeenLastCalledWith('https://hdz.example/login?app=sdp&redirect=%2F')
  })

  it('生产构建不会用到开发会话：没有换过来源时，会话是空的', async () => {
    const s = useSessionStore()
    expect(await s.load()).toBeNull()
    expect(s.loggedIn).toBe(false)
  })
})

describe('会话状态', () => {
  it('没有会话时各项都是空的', () => {
    const s = useSessionStore()
    expect(s.loaded).toBe(false)
    expect(s.loggedIn).toBe(false)
    expect(s.portal).toBeNull()
    expect(s.portals).toEqual([])
    expect(s.roles).toEqual([])
    expect(s.userName).toBe('')
    expect(s.qualStatus).toBeNull()
    expect(s.noQual).toBe(false)
    expect(s.priceViewOn).toBe(false)
    expect(s.watermarkText).toBe('')
    expect(s.hasAnyRole(['UP_ADMIN'])).toBe(false)
  })

  it('已经登录但账号没有开通本板块的身份（会话接口返回 1102）：不算出错，记下原因，会话是空的，不再反复去取', async () => {
    const src = fakeSource(null)
    const base = src.load
    src.load = async () => {
      await base()
      throw new ApiError('forbidden', '这个账号还没有开通上下游数据板块的身份', { code: 1102, status: 403, requestId: 'req-00000000000000cd' })
    }
    setSessionSource(src)
    const s = useSessionStore()
    expect(await s.ensureLoaded()).toBeNull()
    expect(await s.ensureLoaded()).toBeNull()
    expect(src.loads).toBe(1)
    expect(s.loaded).toBe(true)
    expect(s.loggedIn).toBe(false)
    expect(s.denied).toEqual({ message: '这个账号还没有开通上下游数据板块的身份', requestId: 'req-00000000000000cd' })
    /* 之后换了账号、取到了会话，这个状态就没有了 */
    src.load = base
    src.current = sessionOf('downstream')
    await s.load()
    expect(s.denied).toBeNull()
    expect(s.loggedIn).toBe(true)
  })

  it('取会话时别的失败（后端不可用、网络不通）照样抛出，不当成“没有身份”', async () => {
    const src = fakeSource(sessionOf('upstream'))
    src.load = () => Promise.reject(new ApiError('server', '系统内部错误', { code: 5001, status: 500 }))
    setSessionSource(src)
    const s = useSessionStore()
    await expect(s.ensureLoaded()).rejects.toMatchObject({ kind: 'server' })
    expect(s.loaded).toBe(false)
    expect(s.denied).toBeNull()
  })

  it('从会话来源取会话；ensureLoaded 只取一次', async () => {
    const src = fakeSource(sessionOf('downstream', { roles: ['DN_DATA'] }))
    setSessionSource(src)
    const s = useSessionStore()
    await s.ensureLoaded()
    await s.ensureLoaded()
    expect(src.loads).toBe(1)
    expect(s.loggedIn).toBe(true)
    expect(s.portal).toBe('downstream')
    expect(s.roles).toEqual(['DN_DATA'])
    expect(s.userName).toBe('测试乙')
    expect(s.orgName).toBe('测试贸易有限公司')
    expect(s.hasAnyRole(['DN_ADMIN', 'DN_DATA'])).toBe(true)
    expect(s.hasAnyRole(['DN_ADMIN'])).toBe(false)
  })

  it('角色名称：会话里给了就用给的，没给按角色编码取中文名，多个用顿号连接，不认识的编码原样显示', () => {
    const s = useSessionStore()
    s.set(sessionOf('upstream', { roles: ['UP_ADMIN', 'UP_FINANCE'] }))
    expect(s.roleName).toBe('企业管理员、财务')
    s.set(sessionOf('upstream', { roles: ['UP_ADMIN'], roleName: '集团管理员' }))
    expect(s.roleName).toBe('集团管理员')
    s.set(sessionOf('upstream', { roles: ['X_NEW'] }))
    expect(s.roleName).toBe('X_NEW')
  })

  it('厂家资格：只有上游身份有；不是“已通过”就是没有资格；上游身份缺资格信息时按未申请', () => {
    const s = useSessionStore()
    s.set(sessionOf('upstream'))
    expect([s.qualStatus, s.noQual]).toEqual(['ok', false])
    s.set(sessionOf('upstream', { upstream: { qualStatus: 'paused', hasSteelQual: true, priceGateOpen: false } }))
    expect([s.qualStatus, s.noQual]).toEqual(['paused', true])
    s.set(sessionOf('upstream', { upstream: undefined }))
    expect([s.qualStatus, s.noQual]).toEqual(['none', true])
    s.set(sessionOf('downstream'))
    expect([s.qualStatus, s.noQual]).toEqual([null, false])
  })

  it('量价视图的入口：闸口开放并且资格大类里有钢材', () => {
    const s = useSessionStore()
    const up = (gate: boolean, steel: boolean) => sessionOf('upstream', { upstream: { qualStatus: 'ok', hasSteelQual: steel, priceGateOpen: gate } })
    s.set(up(true, true))
    expect(s.priceViewOn).toBe(true)
    s.set(up(false, true))
    expect(s.priceViewOn).toBe(false)
    s.set(up(true, false))
    expect(s.priceViewOn).toBe(false)
    s.set(sessionOf('downstream'))
    expect(s.priceViewOn).toBe(false)
  })

  it('水印文字：企业（有简称用简称）、账号、当天日期', () => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date(2026, 11, 3, 8, 0, 0) })
    const s = useSessionStore()
    s.set(sessionOf('upstream', { orgName: '某某钢铁集团有限公司', account: 'zhang.san' }))
    expect(s.watermarkText).toBe('某某钢铁集团有限公司 zhang.san 2026-12-03')
    s.set(sessionOf('upstream', { orgName: '某某钢铁集团有限公司', orgShortName: '某某钢铁', account: 'zhang.san' }))
    expect(s.watermarkText).toBe('某某钢铁 zhang.san 2026-12-03')
  })

  it('切换身份交给会话来源；登录失效时清掉本地会话', async () => {
    const src = fakeSource(sessionOf('upstream'))
    setSessionSource(src)
    const s = useSessionStore()
    await s.load()
    const next = await s.switchPortal('admin')
    expect(src.switched).toEqual(['admin'])
    expect(next?.portal).toBe('admin')
    expect(s.portal).toBe('admin')
    s.clear()
    expect(s.loggedIn).toBe(false)
    expect(s.loaded).toBe(true)
  })
})

describe('登录后回到哪里', () => {
  it('只接受站内地址', () => {
    expect(safeRedirect('/upstream/pool')).toBe('/upstream/pool')
    expect(safeRedirect('/upstream/query?cat=管材#x')).toBe('/upstream/query?cat=管材#x')
    for (const bad of ['https://evil.example/', '//evil.example', '/\\evil.example', 'javascript:alert(1)', 'upstream/pool', '', null, undefined, 3, ['/a'], '/login', '/login?redirect=/x']) {
      expect(safeRedirect(bad), String(bad)).toBeNull()
    }
  })
})
