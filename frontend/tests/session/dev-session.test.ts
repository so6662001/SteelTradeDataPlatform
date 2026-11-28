/* 仅开发用的本地会话：只在开发模式可用，可以切换端、角色、资格状态；生产构建里不带、也不能生效。 */
import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { PORTAL_ROLES, ROLE_NAMES } from '@/config/roles'
import DevSessionPanel from '@/session/dev/DevSessionPanel.vue'
import { DEV_SESSION_KEY, DEV_STATE_DEFAULT, QUAL_STATUS_NAMES, createDevSessionSource, toSessionInfo } from '@/session/dev/dev-source'
import { installDevSession } from '@/session/dev'
import { getSessionSource, pendingSessionSource, resetSessionSource } from '@/session/source'
import { goExternal, reloadPage } from '@/utils/navigate'
import { readSrc } from '../helpers/prototype'

vi.mock('@/utils/navigate', async (orig) => ({ ...(await orig<typeof import('@/utils/navigate')>()), goExternal: vi.fn(), reloadPage: vi.fn() }))

beforeEach(() => {
  vi.mocked(goExternal).mockClear()
  vi.mocked(reloadPage).mockClear()
})

afterEach(() => resetSessionSource())

describe('开发会话来源', () => {
  it('测试环境是开发模式（下面的检查以此为前提）', () => {
    expect(import.meta.env.DEV).toBe(true)
  })

  it('默认是已登录的上游企业管理员，资格已通过，价格闸口没开放', async () => {
    const src = createDevSessionSource()
    const info = await src.load()
    expect(info).toMatchObject({ portal: 'upstream', roles: ['UP_ADMIN'], roleName: '企业管理员', portals: ['upstream', 'downstream', 'admin'] })
    expect(info!.upstream).toEqual({ qualStatus: 'ok', hasSteelQual: true, priceGateOpen: false })
    expect(src.state()).toEqual(DEV_STATE_DEFAULT)
  })

  it('开发身份用的是中性的名字，不是原型里的示例企业', async () => {
    const info = await createDevSessionSource().load()
    expect(info!.userName).toBe('开发用户')
    expect(info!.account).toBe('dev')
    expect(info!.orgName).toContain('开发示例')
  })

  it('可以切换端、角色、资格状态、价格闸口、资格大类，存在浏览器的 localStorage 里', async () => {
    const src = createDevSessionSource()
    src.update({ portal: 'admin', role: { ...src.state().role, admin: 'OP_AUDITOR' } })
    expect(await src.load()).toMatchObject({ portal: 'admin', roles: ['OP_AUDITOR'], roleName: ROLE_NAMES.OP_AUDITOR, upstream: undefined })
    src.update({ portal: 'upstream', qualStatus: 'rejected', priceGateOpen: true, hasSteelQual: false })
    expect((await src.load())!.upstream).toEqual({ qualStatus: 'rejected', hasSteelQual: false, priceGateOpen: true })
    expect(JSON.parse(window.localStorage.getItem(DEV_SESSION_KEY)!)).toMatchObject({ portal: 'upstream', qualStatus: 'rejected' })
    /* 另建一个来源，读到的是存下来的状态 */
    expect(createDevSessionSource().state().qualStatus).toBe('rejected')
  })

  it('切换身份：换到另一个端，用那个端上次选的角色', async () => {
    const src = createDevSessionSource()
    src.update({ role: { ...src.state().role, downstream: 'DN_READONLY' } })
    const info = await src.switchPortal('downstream')
    expect(info).toMatchObject({ portal: 'downstream', roles: ['DN_READONLY'] })
    expect(src.state().portal).toBe('downstream')
  })

  it('未登录状态：取不到会话；点“去登录”后变成已登录并回到原来的地址', async () => {
    const go = vi.fn()
    const src = createDevSessionSource(window.localStorage, go)
    src.update({ loggedIn: false })
    expect(await src.load()).toBeNull()
    expect(src.login('/admin/audit')).toBe(true)
    expect(go).toHaveBeenCalledWith('/admin/audit')
    expect(await src.load()).not.toBeNull()
  })

  it('存下来的内容被改坏了也不出错：不认识的值回到默认', async () => {
    window.localStorage.setItem(DEV_SESSION_KEY, '{不是 JSON')
    expect(createDevSessionSource().state()).toEqual(DEV_STATE_DEFAULT)
    window.localStorage.setItem(DEV_SESSION_KEY, JSON.stringify({ portal: 'root', role: { upstream: 'OP_SUPER', admin: 'nobody' }, qualStatus: 'vip', loggedIn: 'yes', priceGateOpen: 1 }))
    expect(createDevSessionSource().state()).toEqual(DEV_STATE_DEFAULT)
  })

  it('每个端只能选这个端的角色', () => {
    const src = createDevSessionSource()
    src.update({ role: { upstream: 'OP_SUPER', downstream: 'UP_ADMIN', admin: 'DN_ADMIN' } as never })
    expect(src.state().role).toEqual(DEV_STATE_DEFAULT.role)
    expect(toSessionInfo({ ...DEV_STATE_DEFAULT, loggedIn: false })).toBeNull()
  })

  it('reset 回到默认', () => {
    const src = createDevSessionSource()
    src.update({ portal: 'admin', qualStatus: 'none' })
    expect(src.reset()).toEqual(DEV_STATE_DEFAULT)
    expect(window.localStorage.getItem(DEV_SESSION_KEY)).toBeNull()
  })
})

describe('开发会话只在开发模式下可用', () => {
  it('不是开发模式时，建开发会话来源直接报错', () => {
    vi.stubEnv('DEV', false)
    expect(import.meta.env.DEV).toBe(false)
    expect(() => createDevSessionSource()).toThrow('开发会话只能在开发模式下使用')
    expect(() => installDevSession()).toThrow('开发会话只能在开发模式下使用')
    expect(getSessionSource()).toBe(pendingSessionSource)
    expect(document.getElementById('stp-dev-session')).toBeNull()
  })

  /** 一个文件里引入了哪些模块（静态引入和动态引入都算） */
  const imports = (code: string): string[] => Array.from(code.matchAll(/(?:\bfrom|\bimport)\s*\(?\s*['"]([^'"]+)['"]/g)).map((m) => m[1])
  const isDev = (file: string, spec: string): boolean => /session\/dev(\/|$)/.test(spec) || (file.startsWith('/src/session/') && /^\.\/dev(\/|$)/.test(spec))

  it('入口只在 import.meta.env.DEV 为真时才动态加载 src/session/dev', () => {
    const main = readSrc('src/main.ts')
    const m = /if \(import\.meta\.env\.DEV\) \{([\s\S]*?)\n {2}\}/.exec(main)
    expect(m).not.toBeNull()
    expect(m![1]).toContain("await import('./session/dev')")
    expect(imports(main).filter((spec) => isDev('/src/main.ts', spec))).toEqual(['./session/dev'])
    expect(main).not.toMatch(/^import .*session\/dev/m)
  })

  it('除了入口，工程里没有别的地方引入 src/session/dev（它自己内部除外）', () => {
    const files = import.meta.glob('/src/**/*.{ts,vue}', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
    expect(Object.keys(files).length).toBeGreaterThan(40)
    const users = Object.entries(files)
      .filter(([file, code]) => !file.startsWith('/src/session/dev/') && imports(code).some((spec) => isDev(file, spec)))
      .map(([file]) => file)
    expect(users).toEqual(['/src/main.ts'])
  })
})

describe('开发会话面板', () => {
  it('installDevSession：把会话来源换成开发会话，并在 body 上挂一个面板（不放进应用的布局里）', () => {
    installDevSession()
    expect(getSessionSource()).not.toBe(pendingSessionSource)
    const host = document.getElementById('stp-dev-session')
    expect(host).not.toBeNull()
    expect(host!.parentElement).toBe(document.body)
    expect(host!.querySelector('.stp-dev-panel')).not.toBeNull()
  })

  it('面板默认收起；展开后可以选登录状态、所在端、角色，上游还可以选厂家资格、价格闸口、资格大类', async () => {
    const src = createDevSessionSource()
    const w = mount(DevSessionPanel, { props: { source: src } })
    expect(w.find('.stp-dev-body').exists()).toBe(false)
    await w.find('.stp-dev-toggle').trigger('click')
    expect(w.find('.stp-dev-tip').text()).toContain('仅开发模式可见')
    expect(w.findAll('select').map((s) => s.attributes('data-dev'))).toEqual(['loggedIn', 'portal', 'role', 'qualStatus', 'priceGateOpen', 'hasSteelQual'])
    expect(w.find('select[data-dev="role"]').findAll('option').map((o) => o.text())).toEqual(PORTAL_ROLES.upstream.map((r) => ROLE_NAMES[r]))
    expect(w.find('select[data-dev="qualStatus"]').findAll('option').map((o) => o.text())).toEqual(Object.values(QUAL_STATUS_NAMES))
    expect(Object.values(QUAL_STATUS_NAMES)).toEqual(['未申请', '待初审', '待补充', '待复核', '已驳回', '已通过', '已暂停', '已到期', '已撤销'])
  })

  it('下游、运营后台没有厂家资格这几项', async () => {
    const src = createDevSessionSource()
    src.update({ portal: 'admin' })
    const w = mount(DevSessionPanel, { props: { source: src } })
    await w.find('.stp-dev-toggle').trigger('click')
    expect(w.findAll('select').map((s) => s.attributes('data-dev'))).toEqual(['loggedIn', 'portal', 'role'])
  })

  it('改角色、资格状态后重新加载页面；换端、换登录状态后回到入口', async () => {
    const src = createDevSessionSource()
    const w = mount(DevSessionPanel, { props: { source: src } })
    await w.find('.stp-dev-toggle').trigger('click')
    await w.find('select[data-dev="qualStatus"]').setValue('wait1')
    expect(src.state().qualStatus).toBe('wait1')
    expect(reloadPage).toHaveBeenCalledTimes(1)
    await w.find('select[data-dev="role"]').setValue('UP_FINANCE')
    expect(src.state().role.upstream).toBe('UP_FINANCE')
    expect(reloadPage).toHaveBeenCalledTimes(2)
    expect(goExternal).not.toHaveBeenCalled()
    await w.find('select[data-dev="portal"]').setValue('downstream')
    expect(src.state().portal).toBe('downstream')
    expect(goExternal).toHaveBeenCalledWith('/')
    await w.find('select[data-dev="loggedIn"]').setValue('0')
    expect(src.state().loggedIn).toBe(false)
    expect(goExternal).toHaveBeenCalledTimes(2)
  })
})
