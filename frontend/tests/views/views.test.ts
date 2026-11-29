/* 占位视图和系统页面：整个应用（App.vue + 路由）跑起来，走到各个地址看显示什么。 */
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from '@/App.vue'
import { PAGES } from '@/config/pages'
import { ApiError } from '@/request'
import type { SessionInfo } from '@/session/types'
import { makeApp, resetApp, sessionOf, type TestApp } from '../helpers/app'

let app: TestApp
let wrapper: VueWrapper | null = null

async function open(info: SessionInfo | null, path: string): Promise<VueWrapper> {
  app = await makeApp(info, path)
  wrapper = mount(App, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await flushPromises()
  return wrapper
}

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  resetApp()
})

const ADMIN = { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: 'OP_SUPER' } as const

const viewFiles = import.meta.glob('/src/views/{upstream,downstream,admin}/*.vue', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
const viewCode = (p: { portal: string; key: string }): string => viewFiles[`/src/views/${p.portal}/${p.key}.vue`] ?? ''
/* 还没有开发、仍然用占位视图的页面。页面做好以后（不再用 PagePlaceholder）自动不在这里，改由页面自己的测试覆盖 */
const placeholders = PAGES.filter((p) => viewCode(p).includes('<PagePlaceholder />'))

describe('占位视图', () => {
  it('每个页面要么还是占位视图，要么已经换成用 AppLayout 的正式页面', () => {
    expect(Object.keys(viewFiles)).toHaveLength(PAGES.length)
    for (const p of PAGES) {
      const code = viewCode(p)
      expect(code.includes('<PagePlaceholder />') || code.includes('<AppLayout'), p.pageId).toBe(true)
    }
  })

  it.each(placeholders.map((p) => [p.pageId, p.portal, p.key, p.title] as const))('%s /%s/%s：显示页面名称“%s”、“页面待开发”和由哪个页面编号实现', async (pageId, portal, key, title) => {
    const info = sessionOf(portal, { roles: [ADMIN[portal]], upstream: portal === 'upstream' ? { qualStatus: 'ok', hasSteelQual: true, priceGateOpen: true } : undefined })
    const w = await open(info, `/${portal}/${key}`)
    expect(app.router.currentRoute.value.name).toBe(`${portal}-${key}`)
    const box = w.find('.stp-placeholder')
    expect(box.find('h3').text()).toBe(title)
    expect(box.text()).toContain('页面待开发')
    expect(box.find('.stp-placeholder-id').text()).toBe(pageId)
    expect(box.text()).toContain(`由 ${pageId} 实现`)
    expect(box.text()).toContain(`docs/prototype/${portal}/${key}.html`)
    /* 外面是统一的布局：标题、当前菜单项 */
    expect(w.find('.stp-page-head h1').text()).toBe(title)
    expect(w.find('.stp-menu-item.active').attributes('href')).toBe(`/${portal}/${key}`)
  })

  it('每个页面的视图文件里注明了页面编号和原型文件', () => {
    for (const p of PAGES) {
      const code = viewCode(p)
      expect(code, p.pageId).toContain(p.pageId)
      expect(code).toContain(`docs/prototype/${p.portal}/${p.key}.html`)
    }
  })
})

describe('整个应用', () => {
  it('界面语言是中文（Element Plus 的中文语言包）', async () => {
    const w = await open(sessionOf('downstream'), '/downstream/home')
    expect(w.find('.el-breadcrumb').attributes('aria-label')).toBe('面包屑')
  })

  it('三端入口各自进到首页', async () => {
    for (const [portal, path, title] of [['upstream', '/upstream', '聚合看板'], ['downstream', '/downstream', '工作台'], ['admin', '/admin', '运营工作台']] as const) {
      const w = await open(sessionOf(portal), path)
      expect(w.find('.stp-page-head h1').text()).toBe(title)
      w.unmount()
      wrapper = null
      resetApp()
    }
  })
})

describe('未登录页', () => {
  it('没有登录时显示“尚未登录或登录已失效”；点“去登录”交给会话来源，带上原来要去的地址', async () => {
    const w = await open(null, '/upstream/pool?x=1')
    expect(app.router.currentRoute.value.name).toBe('login-required')
    expect(w.find('.el-result__title').text()).toBe('尚未登录或登录已失效')
    expect(w.find('.stp-shell').exists()).toBe(false)
    await w.find('button').trigger('click')
    expect(app.source.logins).toEqual(['/upstream/pool?x=1'])
  })

  it('要回到的地址不是站内地址时，登录后回首页', async () => {
    const w = await open(null, '/login?redirect=' + encodeURIComponent('https://evil.example/'))
    await w.find('button').trigger('click')
    expect(app.source.logins).toEqual(['/'])
  })

  it('登录入口还没接入时（会话来源返回 false），提示“登录入口尚未接入”', async () => {
    const w = await open(null, '/login')
    app.source.login = () => false
    await w.find('button').trigger('click')
    await vi.waitFor(() => expect(document.body.querySelector('.el-message')?.textContent).toBe('登录由货袋子平台统一提供，登录入口尚未接入。'))
  })
})

describe('无权限页', () => {
  it('换一个端的身份访问时显示“没有权限”，可以回首页', async () => {
    const w = await open(sessionOf('downstream'), '/admin/audit')
    expect(app.router.currentRoute.value.name).toBe('forbidden')
    expect(w.find('.el-result__title').text()).toBe('没有权限')
    expect(w.find('.stp-request-id').exists()).toBe(false)
    /* 不显示另一个端的任何内容 */
    expect(w.text()).not.toContain('审计日志')
    await w.find('button').trigger('click')
    await vi.waitFor(() => expect(app.router.currentRoute.value.name).toBe('downstream-home'))
  })

  it('由接口的 1102 转过来时，显示请求追踪号', async () => {
    const w = await open(sessionOf('downstream'), '/403?from=/downstream/ledger&rid=req-0123456789abcdef')
    expect(w.find('.stp-request-id').text()).toBe('请求追踪号：req-0123456789abcdef')
  })
})

describe('无权限页：已经登录，但账号没有开通本板块的任何身份', () => {
  async function openDenied(): Promise<VueWrapper> {
    app = await makeApp(null)
    app.source.load = () => Promise.reject(new ApiError('forbidden', '这个账号还没有开通上下游数据板块的身份', { code: 1102, status: 403, requestId: 'req-00000000000000ef' }))
    await app.router.push('/upstream/dashboard')
    wrapper = mount(App, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
    await flushPromises()
    return wrapper
  }

  it('显示后端给的原因和请求追踪号，去向是“换一个账号登录”，没有“回到首页”', async () => {
    const w = await openDenied()
    expect(app.router.currentRoute.value.name).toBe('forbidden')
    expect(w.find('.el-result__title').text()).toBe('没有权限')
    expect(w.find('.el-result__subtitle').text()).toBe('这个账号还没有开通上下游数据板块的身份。需要使用的话，请联系企业管理员或平台运营开通；也可以换一个账号登录。')
    expect(w.find('.stp-request-id').text()).toBe('请求追踪号：req-00000000000000ef')
    expect(w.findAll('button').map((b) => b.text())).toEqual(['换一个账号登录'])
    /* 外壳、菜单都不显示 */
    expect(w.find('.stp-shell').exists()).toBe(false)
  })

  it('点“换一个账号登录”交给会话来源去登录，登录后回到入口', async () => {
    const w = await openDenied()
    await w.find('button').trigger('click')
    expect(app.source.logins).toEqual(['/'])
  })

  it('登录入口还没接入时，点了只提示', async () => {
    const w = await openDenied()
    app.source.login = () => false
    await w.find('button').trigger('click')
    await vi.waitFor(() => expect(document.body.querySelector('.el-message')?.textContent).toBe('登录由货袋子平台统一提供，登录入口尚未接入。'))
  })
})

describe('页面不存在', () => {
  it('地址不对应任何页面时显示“页面不存在”', async () => {
    const w = await open(sessionOf('upstream'), '/upstream/no-such-page')
    expect(w.find('.el-result__title').text()).toBe('页面不存在')
  })
})

describe('资格拦截页', () => {
  it('上游没有取得厂家资格时进“聚合看板”：布局照常，内容区是拦截卡片，没有页面内容；聚合看板登记了水印，拦截页也有水印', async () => {
    const w = await open(sessionOf('upstream', { upstream: { qualStatus: 'none', hasSteelQual: true, priceGateOpen: false } }), '/upstream/dashboard')
    expect(app.router.currentRoute.value.fullPath).toBe('/upstream/locked/dashboard')
    expect(w.find('.stp-page-head h1').text()).toBe('聚合看板')
    expect(w.find('.stp-menu-item.active').text()).toContain('聚合看板')
    expect(w.find('.stp-content > .card h3').text()).toBe('尚未申请厂家资格，暂时不能使用“聚合看板”')
    expect(w.find('.stp-placeholder').exists()).toBe(false)
    /* 与原型一致：被拦截的页面本来带水印的话，拦截页照样铺水印，文字还是企业、账号、当天日期 */
    const style = w.find('.stp-watermark').attributes('style') || ''
    expect(decodeURIComponent(style)).toContain(`>${app.session.watermarkText}<`)
    expect(app.session.watermarkText).toContain('测试厂家有限公司 tester-a ')
    const links = w.findAll('.stp-content > .card a')
    expect(links.map((a) => a.text())).toEqual(['去申请厂家资格', '看演示看板'])
    await links[0].trigger('click')
    await vi.waitFor(() => expect(app.router.currentRoute.value.name).toBe('upstream-qualification'))
    await flushPromises()
    expect(w.find('.stp-placeholder h3').text()).toBe('厂家资格认证')
  })

  it('要去的页面没有登记水印时（协议户邀请与接入），拦截页也没有水印', async () => {
    const w = await open(sessionOf('upstream', { upstream: { qualStatus: 'rejected', hasSteelQual: true, priceGateOpen: false } }), '/upstream/dealer-invite')
    expect(app.router.currentRoute.value.fullPath).toBe('/upstream/locked/dealer-invite')
    expect(w.find('.stp-content > .card h3').text()).toContain('暂时不能使用“协议户邀请与接入”')
    expect(w.find('.stp-watermark').exists()).toBe(false)
  })

  it('每个登记了水印的上游页面被拦截时都有水印，没登记的都没有', async () => {
    const info = sessionOf('upstream', { upstream: { qualStatus: 'wait1', hasSteelQual: true, priceGateOpen: true } })
    for (const p of PAGES.filter((x) => x.portal === 'upstream' && !['qualification', 'demo'].includes(x.key))) {
      const w = await open(info, `/upstream/${p.key}`)
      expect(app.router.currentRoute.value.fullPath, p.key).toBe(`/upstream/locked/${p.key}`)
      expect(w.find('.stp-watermark').exists(), p.key).toBe(!!p.watermark)
      w.unmount()
      wrapper = null
      resetApp()
    }
  })
})
