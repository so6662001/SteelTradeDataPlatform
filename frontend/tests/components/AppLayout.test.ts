/* 页面布局：与原型的 app-layout 整体对照，再逐条验证菜单、页头、水印、资格前置拦截的规则。
 * 对照时把原型里演示用的东西先去掉（原型导航、价格闸口和示例厂家、示例企业的开关、“原型演示”一行、返回原型入口），
 * 把原型的页面链接换成路由地址，其余的结构、类名、文字必须一样。 */
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElConfigProvider, ElDropdown } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import App from '@/App.vue'
import AppLayout from '@/components/AppLayout.vue'
import { op, openOp } from '@/components/op-dialog'
import { PORTALS } from '@/config/menus'
import { PAGES } from '@/config/pages'
import { ROLE_NAMES, type Portal } from '@/config/roles'
import type { QualStatus, SessionInfo } from '@/session/types'
import { goExternal } from '@/utils/navigate'
import { watermarkSvg } from '@/utils/watermark'
import { makeApp, resetApp, sessionOf, settle, type TestApp } from '../helpers/app'
import { loadPrototype, normalizeHtml, protoPageTag, renderProto } from '../helpers/prototype'

vi.mock('@/utils/navigate', async (orig) => ({ ...(await orig<typeof import('@/utils/navigate')>()), goExternal: vi.fn() }))

const { STP } = loadPrototype()

const PROTO_DEFAULT: Record<string, string> = { gate: 'closed', mfr: 'steel', qual: 'ok', ent: 'steel' }
const ADMIN_ROLE: Record<Portal, string> = { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: 'OP_SUPER' }
const SLOTS = { actions: '<button class="act">导出</button>', default: '<div class="page-body">页面内容</div>' }

let app: TestApp
let wrapper: VueWrapper | null = null

beforeEach(() => {
  /* 原型的水印日期写的是 2026-11-24，对照时把“今天”定在这一天 */
  vi.useFakeTimers({ toFake: ['Date'], now: new Date(2026, 10, 24, 10, 0, 0) })
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  op.show = false
  op.cfg = null
  resetApp()
  vi.useRealTimers()
  Object.entries(PROTO_DEFAULT).forEach(([k, v]) => STP.setState(k, v))
})

interface Scene {
  portal: Portal
  active: string
  title: string
  desc?: string
  watermark?: boolean
  gate?: 'open' | 'closed'
  qual?: 'ok' | 'none' | 'wait' | 'rejected'
  mfr?: 'steel' | 'ns' | 'both'
}

/** 把原型渲染出来的布局里演示用的部分去掉，链接换成路由地址 */
function cleanProto(html: string, s: Scene, home: string): string {
  const box = document.createElement('div')
  box.innerHTML = html
  box.querySelectorAll('.proto-switch').forEach((n) => n.remove())
  box.querySelectorAll('a.stp-header-tool').forEach((n) => n.remove())
  const logo = box.querySelector('a.stp-logo')!
  expect(logo.getAttribute('href')).toBe('../index.html')
  logo.removeAttribute('title')
  logo.setAttribute('href', home)
  box.querySelectorAll('a[href]').forEach((a) => {
    const m = /^([\w-]+)\.html$/.exec(a.getAttribute('href') || '')
    if (m) a.setAttribute('href', `/${s.portal}/${m[1]}`)
  })
  const demoLine = Array.from(box.querySelectorAll('.card .small.muted')).find((n) => (n.textContent || '').startsWith('原型演示'))
  demoLine?.remove()
  const footer = box.querySelector('.stp-footer')!
  expect(footer.textContent).toBe('货袋子 · 钢贸上下游数据平台 高保真原型 · 页面数据均为模拟数据，企业名称均为虚构')
  footer.textContent = '货袋子 · 钢贸上下游数据平台'
  return normalizeHtml(box.innerHTML)
}

const QUAL_OF: Record<string, QualStatus> = { ok: 'ok', none: 'none', wait: 'wait1', rejected: 'rejected' }

/** 按原型当前的示例身份造一个一样的会话：姓名、角色、企业取自原型，水印里的账号是原型写的 zhoulm */
function sessionLikeProto(s: Scene): SessionInfo {
  const P = STP.PORTALS[s.portal] as unknown as { user: string; role: string; org: string }
  const mfr = STP.mfrNow()
  const org: string = s.portal === 'upstream' ? mfr.org : s.portal === 'downstream' ? STP.entNow().org : P.org
  return sessionOf(s.portal, {
    userName: P.user,
    roleName: P.role,
    orgName: org,
    orgShortName: org.replace('集团有限公司', ''),
    account: 'zhoulm',
    roles: [ADMIN_ROLE[s.portal]],
    unreadCount: s.portal === 'admin' ? 12 : 3,
    upstream:
      s.portal === 'upstream'
        ? { qualStatus: QUAL_OF[s.qual ?? 'ok'], hasSteelQual: !mfr.quals.every((c: string) => c === STP.NS_CAT), priceGateOpen: (s.gate ?? 'closed') === 'open' }
        : undefined,
  })
}

async function mountMine(props: Record<string, unknown>, info: SessionInfo | null, opts: { start?: string; slots?: Record<string, string> } = {}): Promise<VueWrapper> {
  app = await makeApp(info, opts.start ?? '/')
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(AppLayout, props, slotFns(opts.slots ?? SLOTS))) })
  wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await nextTick()
  return wrapper
}

function slotFns(slots: Record<string, string>): Record<string, () => unknown> {
  const out: Record<string, () => unknown> = {}
  for (const [k, html] of Object.entries(slots)) {
    const m = /^<(\w+) class="([\w-]+)">(.*)<\/\w+>$/.exec(html)!
    out[k] = () => h(m[1], { class: m[2] }, m[3])
  }
  return out
}

async function compare(s: Scene): Promise<void> {
  STP.setState('gate', s.gate ?? 'closed')
  STP.setState('qual', s.qual ?? 'ok')
  STP.setState('mfr', s.mfr ?? 'steel')
  const attrs = [`portal="${s.portal}"`, `active="${s.active}"`, `title="${s.title}"`, s.desc ? `desc="${s.desc}"` : '', s.watermark ? 'watermark' : ''].join(' ')
  const proto = await renderProto(`<app-layout ${attrs}><template #actions>${SLOTS.actions}</template>${SLOTS.default}</app-layout>`)
  const info = sessionLikeProto(s)
  const w = await mountMine({ portal: s.portal, active: s.active, title: s.title, desc: s.desc, watermark: !!s.watermark }, info)
  const home = app.router.resolve({ name: `${s.portal}-${info.upstream && info.upstream.qualStatus !== 'ok' ? 'qualification' : PORTALS[s.portal].home}` }).href
  const mine = normalizeHtml(w.find('.stp-shell').element.outerHTML)
  expect(mine, JSON.stringify(s)).toBe(cleanProto(proto.html, s, home))
  w.unmount()
  wrapper = null
  resetApp()
  document.body.innerHTML = ''
}

/** 把整个应用开到某个页面的地址上（被拦截时守卫会把它转到拦截页），实际显示出来的布局与原型里这个页面的布局比。
 * 原型那边按原型页面里 <app-layout> 的原样写法渲染（端、页面标识、标题、是否带水印都取自原型的页面文件），
 * 工程这边什么参数都不给，显示什么全由路由和视图决定。 */
async function compareLockedRoute(key: string, qual: 'none' | 'wait' | 'rejected'): Promise<boolean> {
  const tag = protoPageTag(`upstream/${key}.html`)!
  const s: Scene = { portal: 'upstream', active: tag.active, title: tag.title, watermark: tag.watermark, qual }
  STP.setState('gate', 'closed')
  STP.setState('qual', qual)
  STP.setState('mfr', 'steel')
  const proto = await renderProto(`<app-layout portal="upstream" active="${tag.active}" title="${tag.title}"${tag.watermark ? ' watermark' : ''}><template #actions>${SLOTS.actions}</template>${SLOTS.default}</app-layout>`)
  app = await makeApp(sessionLikeProto(s), `/upstream/${key}`)
  wrapper = mount(App, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await flushPromises()
  expect(app.router.currentRoute.value.fullPath, `${key} ${qual}`).toBe(`/upstream/locked/${key}`)
  const home = app.router.resolve({ name: 'upstream-qualification' }).href
  const mine = normalizeHtml(wrapper.find('.stp-shell').element.outerHTML)
  expect(mine, `${key} ${qual}`).toBe(cleanProto(proto.html, s, home))
  const marked = wrapper.find('.stp-watermark').exists()
  wrapper.unmount()
  wrapper = null
  resetApp()
  document.body.innerHTML = ''
  return marked
}

describe('AppLayout 与原型整体对照', () => {
  it('39 个页面：侧栏、页头、标题区、水印、内容区、页脚与原型一致', async () => {
    expect(PAGES).toHaveLength(39)
    for (const p of PAGES) {
      const tag = protoPageTag(`${p.portal}/${p.key}.html`)!
      await compare({ portal: p.portal, active: p.key, title: tag.title, desc: '这一页的说明文字', watermark: tag.watermark })
    }
  }, 120_000)

  it('上游：价格闸口开放后出现“量价视图”；资格大类全是非钢材的厂家没有量价视图', async () => {
    await compare({ portal: 'upstream', active: 'dashboard', title: '聚合看板', gate: 'open', watermark: true })
    await compare({ portal: 'upstream', active: 'price', title: '量价视图', gate: 'open', watermark: true })
    await compare({ portal: 'upstream', active: 'dashboard', title: '聚合看板', gate: 'open', mfr: 'ns', watermark: true })
    await compare({ portal: 'upstream', active: 'dashboard', title: '聚合看板', gate: 'open', mfr: 'both', watermark: true })
    await compare({ portal: 'upstream', active: 'dashboard', title: '聚合看板', gate: 'closed', mfr: 'ns' })
  }, 60_000)

  it('上游：没有取得厂家资格时（未申请、审核中、已驳回），需要资格的页面换成拦截卡片，菜单带锁', async () => {
    for (const qual of ['none', 'wait', 'rejected'] as const) {
      for (const p of PAGES.filter((x) => x.portal === 'upstream')) {
        const tag = protoPageTag(`upstream/${p.key}.html`)!
        await compare({ portal: 'upstream', active: p.key, title: tag.title, desc: '说明', watermark: tag.watermark, qual })
      }
      await compare({ portal: 'upstream', active: 'price', title: '量价视图', qual, gate: 'open' })
    }
  }, 120_000)

  /* 上面几条是把端、页面、标题、要不要水印当参数交给布局组件来比的，证明的是“参数给对了，布局就和原型一样”。
   * 参数给得对不对，要走真的地址才知道：资格拦截页原来写死了不要水印，上面几条都发现不了。
   * 这一条补上这个缺口。标题下面的说明文字属于页面内容，登记表里没有，不在这里比。 */
  it('上游：没有取得厂家资格时直接打开各个页面的地址，实际显示的拦截页与原型里被拦截的页面一致，水印也一致', async () => {
    const free = PORTALS.upstream.menu.flatMap((g) => g.items).filter((m) => m.free).map((m) => m.key)
    const pages = PAGES.filter((p) => p.portal === 'upstream' && !free.includes(p.key))
    const marked = new Set<string>()
    for (const qual of ['none', 'wait', 'rejected'] as const) {
      for (const p of pages) if (await compareLockedRoute(p.key, qual)) marked.add(p.key)
    }
    /* 确实比到了带水印的和不带水印的两种拦截页 */
    expect([...marked].sort()).toEqual(pages.filter((p) => p.watermark).map((p) => p.key).sort())
    expect(marked.size).toBeGreaterThan(0)
    expect(marked.size).toBeLessThan(pages.length)
  }, 120_000)

  it('没有说明文字、没有操作区和内容时也一致', async () => {
    await compare({ portal: 'downstream', active: 'home', title: '工作台' })
    await compare({ portal: 'admin', active: 'workbench', title: '运营工作台' })
  })
})

describe('AppLayout 不带原型里演示用的东西', () => {
  it('没有原型导航、价格闸口和示例厂家（企业）的开关、返回原型入口、“高保真原型”字样', async () => {
    for (const portal of ['upstream', 'downstream', 'admin'] as Portal[]) {
      const w = await mountMine({ portal, active: PORTALS[portal].home, title: '标题' }, sessionOf(portal))
      const text = w.text() + document.body.textContent
      for (const word of ['原型', '演示用', '价格闸口', '示例厂家', '示例企业', '模拟运营后台']) expect(text, portal + ' ' + word).not.toContain(word)
      expect(w.find('.proto-switch').exists()).toBe(false)
      expect(w.find('.stp-footer').text()).toBe('货袋子 · 钢贸上下游数据平台')
      w.unmount()
      wrapper = null
    }
  })

  it('“模拟数据演示看板”是正式页面，菜单里保留', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'demo', title: '模拟数据演示看板' }, sessionOf('upstream'))
    expect(w.findAll('.stp-menu-item').map((x) => x.text())).toContain('模拟数据演示看板')
  })
})

describe('AppLayout 菜单', () => {
  const menuTitles = (w: VueWrapper): string[] => w.findAll('.stp-menu-item span:first-of-type').map((x) => x.text())

  it('当前页面的菜单项高亮，其余不高亮', async () => {
    const w = await mountMine({ portal: 'downstream', active: 'ledger', title: '数据使用透明账本' }, sessionOf('downstream'))
    const active = w.findAll('.stp-menu-item.active')
    expect(active).toHaveLength(1)
    expect(active[0].text()).toContain('数据使用透明账本')
  })

  it('菜单项的链接是路由地址，点了走路由', async () => {
    const w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream'), { start: '/downstream/home' })
    const item = w.findAll('.stp-menu-item').find((x) => x.text().includes('每日上传汇总'))!
    expect(item.attributes('href')).toBe('/downstream/daily-summary')
    await item.trigger('click')
    await vi.waitFor(() => expect(app.router.currentRoute.value.name).toBe('downstream-daily-summary'))
  })

  it('二期的菜单项带“二期”标记', async () => {
    const w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream'))
    const invite = w.findAll('.stp-menu-item').find((x) => x.text().includes('邀请下级经销商'))!
    expect(invite.find('.stp-menu-phase').text()).toBe('二期')
    expect(w.findAll('.stp-menu-phase')).toHaveLength(1)
  })

  it('量价视图：闸口没开放不显示；开放且资格大类里有钢材才显示', async () => {
    const up = (gate: boolean, steel: boolean): SessionInfo => sessionOf('upstream', { upstream: { qualStatus: 'ok', hasSteelQual: steel, priceGateOpen: gate } })
    let w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, up(false, true))
    expect(menuTitles(w)).not.toContain('量价视图')
    w.unmount()
    w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, up(true, false))
    expect(menuTitles(w)).not.toContain('量价视图')
    w.unmount()
    w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, up(true, true))
    expect(menuTitles(w)).toContain('量价视图')
  })

  it('只列出当前角色能进的页面；一个分组里一项都没有时，分组标题也不显示', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'orders', title: '订单与订阅' }, sessionOf('upstream', { roles: ['UP_FINANCE'] }))
    const allowed = PAGES.filter((p) => p.portal === 'upstream' && p.roles.includes('UP_FINANCE') && p.key !== 'price').map((p) => p.title)
    expect(menuTitles(w).sort()).toEqual(allowed.sort())
    expect(menuTitles(w)).not.toContain('聚合看板')
    const groups = w.findAll('.stp-menu-group').map((x) => x.text())
    expect(groups).not.toContain('数据洞察')
    expect(groups.length).toBeGreaterThan(0)
  })

  it('没有取得厂家资格时，除了厂家资格认证和演示看板，其余菜单项都带锁', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'qualification', title: '厂家资格认证' }, sessionOf('upstream', { upstream: { qualStatus: 'none', hasSteelQual: true, priceGateOpen: false } }))
    const items = w.findAll('.stp-menu-item')
    const unlocked = items.filter((x) => x.findAll('.el-icon').length === 1).map((x) => x.find('span').text())
    expect(unlocked.sort()).toEqual(['厂家资格认证', '模拟数据演示看板'].sort())
    expect(items.length - unlocked.length).toBeGreaterThan(5)
    w.unmount()
    const ok = await mountMine({ portal: 'upstream', active: 'qualification', title: '厂家资格认证' }, sessionOf('upstream'))
    expect(ok.findAll('.stp-menu-item').every((x) => x.findAll('.el-icon').length === 1)).toBe(true)
  })
})

/** 页头有两个下拉菜单（切换身份、用户），弹出层都渲染在 body 上；按内容区分开 */
function menuItems(which: '身份' | '用户'): Element[] {
  const menus = Array.from(document.body.querySelectorAll('.el-dropdown-menu'))
  const menu = menus.find((m) => (m.textContent || '').includes('成员与角色') === (which === '用户'))
  return menu ? Array.from(menu.querySelectorAll('.el-dropdown-menu__item')) : []
}

describe('AppLayout 页头', () => {
  it('面包屑：货袋子 / 数据板块 / 端的名称 / 页面标题', async () => {
    const w = await mountMine({ portal: 'admin', active: 'audit', title: '审计日志' }, sessionOf('admin'))
    expect(w.findAll('.el-breadcrumb__inner').map((x) => x.text())).toEqual(['货袋子', '数据板块', '平台运营后台', '审计日志'])
  })

  it('用户区显示会话里的姓名、角色和企业，头像是姓名的第一个字；角色没有名称时按角色编码取中文名', async () => {
    const w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream', { userName: '王小明', orgName: '某某贸易有限公司', roles: ['DN_DATA'] }))
    expect(w.find('.stp-user .meta b').text()).toBe('王小明 · ' + ROLE_NAMES.DN_DATA)
    expect(ROLE_NAMES.DN_DATA.length).toBeGreaterThan(0)
    expect(w.find('.stp-user .meta span').text()).toBe('某某贸易有限公司')
    expect(w.find('.stp-user .el-avatar').text()).toBe('王')
  })

  it('user、role 属性可以盖过会话里的姓名和角色（运营后台的页面按当前操作人显示）', async () => {
    const w = await mountMine({ portal: 'admin', active: 'workbench', title: '运营工作台', user: '李四', role: '审计员' }, sessionOf('admin'))
    expect(w.find('.stp-user .meta b').text()).toBe('李四 · 审计员')
  })

  it('未读消息数来自会话；为 0 时不显示数字', async () => {
    let w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream', { unreadCount: 7 }))
    expect(w.find('.el-badge__content').text()).toBe('7')
    w.unmount()
    w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream', { unreadCount: 0 }))
    expect(w.find('.el-badge__content').exists()).toBe(false)
    w.unmount()
    w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream', { unreadCount: 250 }))
    expect(w.find('.el-badge__content').text()).toBe('99+')
  })

  it('切换身份：只列出这个账号有的身份，当前身份不能点', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, sessionOf('upstream', { portals: ['upstream', 'downstream'] }))
    const dd = w.findAllComponents(ElDropdown)[0]
    ;(dd.vm as unknown as { handleOpen: () => void }).handleOpen()
    await vi.waitFor(() => expect(menuItems('身份').length).toBe(2))
    const items = menuItems('身份')
    expect(items.map((x) => x.textContent?.trim())).toEqual(['上游厂家端（当前）', '下游经销端'])
    expect(items[0].classList.contains('is-disabled')).toBe(true)
    expect(items[1].classList.contains('is-disabled')).toBe(false)
  })

  it('切换身份是显式操作：交给会话来源切换，然后进入新身份的首页', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, sessionOf('upstream'), { start: '/upstream/dashboard' })
    w.findAllComponents(ElDropdown)[0].vm.$emit('command', 'downstream')
    await vi.waitFor(() => expect(app.router.currentRoute.value.name).toBe('downstream-home'))
    expect(app.source.switched).toEqual(['downstream'])
    expect(app.session.portal).toBe('downstream')
  })

  it('用户菜单：上游是“厂家资格认证”（进本系统的页面），下游和运营后台是“企业认证信息”', async () => {
    const open = async (portal: Portal): Promise<string[]> => {
      const w = await mountMine({ portal, active: PORTALS[portal].home, title: '标题' }, sessionOf(portal), { start: `/${portal}/${PORTALS[portal].home}` })
      ;(w.findAllComponents(ElDropdown)[1].vm as unknown as { handleOpen: () => void }).handleOpen()
      await vi.waitFor(() => expect(menuItems('用户').length).toBe(2))
      const texts = menuItems('用户').map((x) => x.textContent!.trim())
      w.unmount()
      wrapper = null
      document.body.innerHTML = ''
      return texts
    }
    expect(await open('upstream')).toEqual(['成员与角色', '厂家资格认证'])
    expect(await open('downstream')).toEqual(['成员与角色', '企业认证信息'])
    expect(await open('admin')).toEqual(['成员与角色', '企业认证信息'])

    const w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, sessionOf('upstream'), { start: '/upstream/dashboard' })
    w.findAllComponents(ElDropdown)[1].vm.$emit('command', 'profile')
    await vi.waitFor(() => expect(app.router.currentRoute.value.name).toBe('upstream-qualification'))
  })

  it('消息中心、成员与角色、企业认证信息是货袋子平台的功能：配置了地址就跳过去，没配置就提示入口尚未接入', async () => {
    const w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream'), { start: '/downstream/home' })
    const user = w.findAllComponents(ElDropdown)[1]
    user.vm.$emit('command', 'member')
    await settle()
    expect(goExternal).not.toHaveBeenCalled()
    expect(document.body.querySelector('.el-message')?.textContent).toBe('“成员与角色”由货袋子平台提供，入口尚未接入。')

    vi.stubEnv('VITE_HDZ_MEMBER_URL', 'https://hdz.example/member')
    vi.stubEnv('VITE_HDZ_MSG_URL', 'https://hdz.example/msg')
    w.unmount()
    const w2 = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream'), { start: '/downstream/home' })
    w2.findAllComponents(ElDropdown)[1].vm.$emit('command', 'member')
    await w2.find('.el-badge .el-icon').trigger('click')
    await settle()
    expect(vi.mocked(goExternal).mock.calls).toEqual([['https://hdz.example/member'], ['https://hdz.example/msg']])
  })
})

describe('AppLayout 页面标题区和内容', () => {
  it('标题、说明、操作区、内容区', async () => {
    const w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台', desc: '今天的上传情况' }, sessionOf('downstream'))
    expect(w.find('.stp-page-head h1').text()).toBe('工作台')
    expect(w.find('.stp-page-head p').text()).toBe('今天的上传情况')
    expect(w.find('.stp-page-head .actions .act').text()).toBe('导出')
    expect(w.find('.stp-content .page-body').text()).toBe('页面内容')
  })

  it('没有说明时不出现说明那一行', async () => {
    const w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream'))
    expect(w.find('.stp-page-head p').exists()).toBe(false)
  })

  it('不传 portal、active、title、watermark 时，取当前路由登记的内容', async () => {
    const w = await mountMine({}, sessionOf('upstream'), { start: '/upstream/pool' })
    expect(w.find('.stp-page-head h1').text()).toBe('数据来源企业名单')
    expect(w.find('.stp-menu-item.active').text()).toContain('数据来源企业名单')
    expect(w.find('.stp-portal-badge').text()).toBe('上游厂家端')
    expect(w.find('.stp-watermark').exists()).toBe(true)
    w.unmount()
    const w2 = await mountMine({}, sessionOf('upstream'), { start: '/upstream/qualification' })
    expect(w2.find('.stp-page-head h1').text()).toBe('厂家资格认证')
    expect(w2.find('.stp-watermark').exists()).toBe(false)
  })

  it('操作弹窗用到时才出现：页面调用 openOp 后弹窗显示', async () => {
    await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream'))
    expect(document.body.querySelector('.el-dialog')).toBeNull()
    openOp({ title: '作废订单', desc: '作废后不能恢复。' })
    await vi.waitFor(() => expect(document.body.querySelector('.el-dialog .el-dialog__title')?.textContent).toBe('作废订单'))
    expect(document.body.querySelector('.el-dialog .op-desc')?.textContent).toBe('作废后不能恢复。')
  })
})

describe('AppLayout 页面水印', () => {
  const wmText = (w: VueWrapper): string => {
    const style = w.find('.stp-watermark').attributes('style') || ''
    const m = /url\("data:image\/svg\+xml;utf8,([^"]+)"\)/.exec(style)!
    return decodeURIComponent(m[1])
  }

  it('水印的文字来自会话：企业、账号、当天日期', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板', watermark: true }, sessionOf('upstream', { orgName: '某某钢铁集团有限公司', orgShortName: '某某钢铁', account: 'li.si' }))
    expect(wmText(w)).toBe(watermarkSvg('某某钢铁 li.si 2026-11-24'))
    expect(wmText(w)).toContain('>某某钢铁 li.si 2026-11-24</text>')
    w.unmount()
    vi.setSystemTime(new Date(2027, 0, 5, 9, 0, 0))
    const w2 = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板', watermark: true }, sessionOf('upstream', { orgName: '另一家厂家有限公司', account: 'wang.wu' }))
    expect(wmText(w2)).toContain('>另一家厂家有限公司 wang.wu 2027-01-05</text>')
  })

  it('水印的样子与原型一致：320×200 的格子、逆时针转 22 度、13 号字、淡蓝灰色', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板', watermark: true }, sessionOf('upstream'))
    const svg = wmText(w)
    expect(svg).toContain("width='320' height='200'")
    expect(svg).toContain("transform='rotate(-22 160 100)'")
    expect(svg).toContain("font-size='13'")
    expect(svg).toContain("fill='rgba(60,80,110,0.13)'")
  })

  it('企业名称里有特殊字符时不破坏水印', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板', watermark: true }, sessionOf('upstream', { orgName: "A&B <钢铁> '厂'" }))
    expect(wmText(w)).toContain('A&amp;B &lt;钢铁&gt; &apos;厂&apos; tester-a 2026-11-24')
  })

  it('不带水印的页面没有水印层；带不带水印照原型各页的写法', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'qualification', title: '厂家资格认证', watermark: false }, sessionOf('upstream'))
    expect(w.find('.stp-watermark').exists()).toBe(false)
    const marked = PAGES.filter((p) => p.watermark).map((p) => `${p.portal}/${p.key}`).sort()
    expect(marked).toEqual(['upstream/dashboard', 'upstream/directory', 'upstream/export', 'upstream/orders', 'upstream/pool', 'upstream/price', 'upstream/query', 'upstream/quota-package'])
  })
})

describe('AppLayout 资格前置拦截', () => {
  const upWith = (qualStatus: QualStatus): SessionInfo => sessionOf('upstream', { upstream: { qualStatus, hasSteelQual: true, priceGateOpen: false } })
  const card = (w: VueWrapper) => w.find('.stp-content > .card')

  it.each([
    ['none', '尚未申请厂家资格', '去申请厂家资格'],
    ['wait1', '厂家资格正在审核', '查看审核进度'],
    ['wait2', '厂家资格正在审核', '查看审核进度'],
    ['more', '厂家资格申请待补充材料', '查看审核进度'],
    ['rejected', '厂家资格申请已被驳回', '去申请厂家资格'],
    ['paused', '厂家资格已暂停', '查看资格状态'],
    ['expired', '厂家资格已到期', '查看资格状态'],
    ['revoked', '厂家资格已撤销', '去申请厂家资格'],
  ] as [QualStatus, string, string][])('资格状态 %s：标题“%s”，按钮“%s”，不显示页面内容和操作区', async (status, text, action) => {
    const w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, upWith(status))
    expect(card(w).find('h3').text()).toBe(`${text}，暂时不能使用“聚合看板”`)
    const buttons = card(w).findAll('a')
    expect(buttons.map((b) => b.text())).toEqual([action, '看演示看板'])
    expect(buttons.map((b) => b.attributes('href'))).toEqual(['/upstream/qualification', '/upstream/demo'])
    expect(w.find('.page-body').exists()).toBe(false)
    expect(w.find('.stp-page-head .actions').exists()).toBe(false)
    expect(card(w).find('p').text().length).toBeGreaterThan(20)
  })

  it('厂家资格认证、演示看板不拦截', async () => {
    for (const [active, title] of [['qualification', '厂家资格认证'], ['demo', '模拟数据演示看板']]) {
      const w = await mountMine({ portal: 'upstream', active, title }, upWith('none'))
      expect(w.find('.page-body').exists()).toBe(true)
      expect(w.find('.stp-content > .card').exists()).toBe(false)
      w.unmount()
      wrapper = null
    }
  })

  it('资格已通过时不拦截；下游和运营后台没有资格拦截', async () => {
    let w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, upWith('ok'))
    expect(w.find('.page-body').exists()).toBe(true)
    w.unmount()
    w = await mountMine({ portal: 'downstream', active: 'home', title: '工作台' }, sessionOf('downstream'))
    expect(w.find('.page-body').exists()).toBe(true)
  })

  it('点“看演示看板”走路由到演示看板', async () => {
    const w = await mountMine({ portal: 'upstream', active: 'dashboard', title: '聚合看板' }, upWith('none'), { start: '/upstream/qualification' })
    await card(w).findAll('a')[1].trigger('click')
    await vi.waitFor(() => expect(app.router.currentRoute.value.name).toBe('upstream-demo'))
  })
})
