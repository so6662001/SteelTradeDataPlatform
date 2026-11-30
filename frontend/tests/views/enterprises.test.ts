/* PG-O02 企业管理（基础部分）：四个页签、指标卡、企业详情抽屉、几个弹窗和全部操作，以及空数据、加载中、出错几种状态。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路），mock 的示例数据是原型页面上的那些。 */
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElConfigProvider, ElDialog, ElDrawer, ElDropdown, ElInputNumber, ElMessage, ElMessageBox, ElSelect } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { getAdminAdmission } from '@/api/sdp-biz-api'
import { closeOp, op } from '@/components/op-dialog'
import type { RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetAdmissionMock } from '@/mock/handlers/admission'
import { enterpriseOpsMockSeeds, resetEnterpriseOpsMock } from '@/mock/handlers/enterprise-ops'
import { writeMockSession } from '@/mock/session-state'
import type { MockFault } from '@/mock/settings'
import { createMockTransport } from '@/mock/transport'
import { type ApiError, type InterceptedRequest, setApiErrorHandler, setRequestInterceptor } from '@/request'
import Enterprises from '@/views/admin/enterprises.vue'
import { makeApp, resetApp, sessionOf, type TestApp } from '../helpers/app'

/** 发出去的请求：操作标识、路径参数、查询参数、请求体 */
const calls: { id: string; path: Record<string, unknown>; query: Record<string, unknown>; body: unknown }[] = []
/** 请求层交给统一错误处理的错误（应用里是在这里弹提示的） */
const errors: ApiError[] = []
let fault: MockFault | null = null
let delay = 0
/** 给了就由它先回；返回 undefined 的交给 mock */
let override: ((req: InterceptedRequest) => unknown) | null = null
let wrapper: VueWrapper | null = null
let app: TestApp

function ok(data: unknown): Response {
  return new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-test', data }), { status: 200 })
}

/* 等待时长是拿现在的时间算的：把“现在”定在示例数据的“今天”下午（只换掉 Date，定时器照常走） */
const NOW = '2026-11-24T14:20:00+08:00'

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(NOW))
  resetEnterpriseOpsMock()
  resetAdmissionMock()
  writeMockSession({ loggedIn: true, portal: 'admin' })
  calls.length = 0
  errors.length = 0
  fault = null
  delay = 0
  override = null
  const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => fault, delay: () => delay })
  setRequestInterceptor((req) => {
    calls.push({
      id: req.operationId ?? '',
      path: { ...req.pathParams },
      query: { ...(req.query as Record<string, unknown> | undefined) },
      body: req.body,
    })
    const mine = override?.(req)
    return mine === undefined ? transport(req) : Promise.resolve(ok(mine))
  })
  setApiErrorHandler((err) => void errors.push(err))
})

afterEach(() => {
  closeOp()
  ElMessageBox.close()
  wrapper?.unmount()
  wrapper = null
  ElMessage.closeAll()
  setRequestInterceptor(null)
  setApiErrorHandler(null)
  resetApp()
  document.body.innerHTML = ''
  vi.useRealTimers()
})

async function settle(times = 8): Promise<void> {
  for (let i = 0; i < times; i++) {
    await flushPromises()
    await nextTick()
    await new Promise((r) => setTimeout(r, 0))
  }
}

const sleep = (ms: number): Promise<void> => new Promise((r) => setTimeout(r, ms))

async function open(roles: RoleCode[] = ['OP_OPERATOR'], path = '/admin/enterprises', wait = true): Promise<VueWrapper> {
  app = await makeApp(sessionOf('admin', { roles }), path)
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(Enterprises)) })
  wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  if (wait) await settle()
  return wrapper
}

const text = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim()
const all = <T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T[] => Array.from(root.querySelectorAll<T>(selector))

function button(label: string, root: ParentNode = document.body): HTMLButtonElement {
  const found = all('button', root).filter((b) => text(b) === label)
  if (!found.length) throw new Error(`没有找到按钮“${label}”`)
  return found[found.length - 1] as HTMLButtonElement
}

const hasButton = (label: string, root: ParentNode = document.body): boolean => all('button', root).some((b) => text(b) === label)

function linkOf(label: string, root: ParentNode): HTMLElement {
  const found = all('a', root).find((a) => text(a) === label)
  if (!found) throw new Error(`没有找到链接“${label}”`)
  return found
}

async function click(el: Element): Promise<void> {
  await new DOMWrapper(el).trigger('click')
  await settle()
}

async function type(el: Element, value: string): Promise<void> {
  await new DOMWrapper(el).setValue(value)
  await settle(2)
}

const messages = (): string[] => all('.el-message').map((m) => text(m))

/** 表头的文字 */
const headers = (root: ParentNode): string[] => all('.el-table__header th', root).map((th) => text(th))
/** 表格里的行，每行是各个单元格的文字 */
const rows = (root: ParentNode): string[][] => all('.el-table__body tr.el-table__row', root).map((tr) => all('td', tr).map((td) => text(td)))
const emptyText = (root: ParentNode): string => text(root.querySelector('.el-table__empty-block'))

/** 四个页签各自的内容区 */
const pane = (name: 'dn' | 'up' | 'audit' | 'ns'): HTMLElement => document.querySelector<HTMLElement>(`#pane-${name}`)!

async function toTab(name: 'dn' | 'up' | 'audit' | 'ns'): Promise<HTMLElement> {
  await click(document.querySelector(`#tab-${name}`)!)
  return pane(name)
}

const statCards = (): { label: string; value: string; foot: string }[] =>
  all('.stp-content > .grid.c5 > .stat').map((s) => ({ label: text(s.querySelector('.label')), value: text(s.querySelector('.value')), foot: text(s.querySelector('.foot')) }))

/** 下游企业列表里的一行，按企业名称找 */
function enterpriseRow(name: string): HTMLElement {
  const found = all('.el-table__body tr.el-table__row', pane('dn')).find((tr) => text(tr.querySelector('.ent-name b')) === name)
  if (!found) throw new Error(`下游企业列表里没有“${name}”`)
  return found
}

const enterpriseNames = (): string[] => all('.el-table__body tr.el-table__row .ent-name b', pane('dn')).map((b) => text(b))

// ---------------------------------------------------------------- 抽屉和弹窗

const drawerOpen = (): boolean => wrapper!.findComponent(ElDrawer).props('modelValue') === true
const drawer = (): HTMLElement => document.querySelector<HTMLElement>('.el-drawer')!
const drawerTitle = (): string => text(drawer().querySelector('.el-drawer__header'))

/** 抽屉里的一个小节：从这个标题到下一个标题之间的元素 */
function section(title: string): HTMLElement[] {
  const head = all('.sec-title', drawer()).find((s) => text(s.querySelector('span')) === title)
  if (!head) throw new Error(`抽屉里没有“${title}”这一节`)
  const out: HTMLElement[] = [head]
  for (let el = head.nextElementSibling; el && !el.classList.contains('sec-title'); el = el.nextElementSibling) out.push(el as HTMLElement)
  return out
}

const sectionText = (title: string): string => section(title).map((el) => text(el)).join(' | ')

function descriptionsOf(root: ParentNode): Record<string, string> {
  return Object.fromEntries(all('.el-descriptions__label', root).map((label) => [text(label), text(label.nextElementSibling)]))
}

/* 弹窗关掉以后它的外层还留在页面上（jsdom 里收起的动画不会走完），所以开没开看组件的状态，再按标题找到它 */
const openTitles = (): string[] =>
  wrapper!
    .findAllComponents(ElDialog)
    .filter((d) => d.props('modelValue'))
    .map((d) => String(d.props('title')))

function dialog(title?: string): HTMLElement {
  const want = title ?? openTitles().at(-1)
  const found = all('.el-dialog').filter((d) => text(d.querySelector('.el-dialog__title')) === want)
  if (want === undefined || !found.length) throw new Error(`没有开着的弹窗${title ? `“${title}”` : ''}`)
  return found[found.length - 1]
}

/** 公共的操作弹窗（填依据的那种）。它由 AppLayout 挂载 */
const opDialog = (): HTMLElement => {
  if (!op.show || !op.cfg) throw new Error('操作弹窗没有开')
  return dialog(op.cfg.title)
}

const messageBox = (): HTMLElement | null => document.querySelector<HTMLElement>('.el-message-box')

async function openDrawer(name: string): Promise<HTMLElement> {
  await click(linkOf(name, enterpriseRow(name)))
  return drawer()
}

const last = (id: string): (typeof calls)[number] => {
  const found = calls.filter((c) => c.id === id).at(-1)
  if (!found) throw new Error(`没有发过 ${id}`)
  return found
}
const count = (id: string): number => calls.filter((c) => c.id === id).length

/** 往公共的操作弹窗里的多行输入框写字 */
async function typeReason(value: string, root: ParentNode = opDialog()): Promise<void> {
  await type(root.querySelector('textarea')!, value)
}

/** 下游企业列表里第几行的“更多”菜单选了哪一项（jsdom 里下拉菜单弹不出来，直接发它的选择事件；菜单里有哪几项由端到端用例看） */
async function rowCommand(index: number, command: string): Promise<void> {
  const menus = wrapper!.findAllComponents(ElDropdown).filter((d) => pane('dn').contains(d.element))
  menus[index].vm.$emit('command', command)
  await settle()
}

const HY = '苏州恒运钢铁贸易有限公司'
/* 示例数据里归并在集团下的一家 */
const GROUPED = '上海双赢实业有限公司'

describe('企业管理：页面的区块', () => {
  it('标题区的说明和两个按钮、五张指标卡：没有接口的数写“—”，并说明等什么', async () => {
    await open()
    expect(text(document.querySelector('.stp-page-head p'))).toBe(
      '上游、下游企业的板块准入审核、身份类型认定、画像与上架审核、接入管理、关联企业维护与状态管理。平台人员默认不可查看下游企业上传明细。',
    )
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['导出企业清单', '待审核（4）'])
    /* 导出没有接口：按钮照画，不可点 */
    expect(button('导出企业清单').disabled).toBe(true)
    expect(button('导出企业清单').title).toBe('企业清单的导出还没有接口')

    expect(statCards()).toEqual([
      { label: '下游入驻企业', value: '—家', foot: '已上架 —厂家带动 —' },
      { label: '上架方式分布', value: '实名 —家', foot: '匿名带编号 —指定厂家可见 —不上架 —' },
      { label: '板块状态：暂停 / 退出', value: '—家暂停', foot: '退出流程中 —本月已退出 —' },
      { label: '上游购买主体', value: '—家', foot: '付费 —涉及法人 —' },
      /* 只有待审核的准入申请有接口 */
      { label: '待审核', value: '4项', foot: '准入 4身份 —画像 —上架 —' },
    ])
    expect(text(document.querySelector('.stat-note'))).toBe(
      '指标卡里显示“—”的数现在没有接口：企业和购买主体的汇总数（入驻家数、暂停和退出家数、购买主体家数、涉及法人）还没有汇总统计的接口；上架方式的分布等“上架、画像与经营大类”（T-M1-11）；付费家数等 M3 的订单。企业清单的导出还没有接口。',
    )
  })

  it('四个页签；点标题区的“待审核”切到待审核页签', async () => {
    await open()
    expect(all('.el-tabs__item').map((t) => text(t))).toEqual(['下游企业', '上游企业', '待审核 4', '无库存经营'])
    expect(document.querySelector('.el-tabs__item.is-active')!.id).toBe('tab-dn')
    await click(button('待审核（4）'))
    expect(document.querySelector('.el-tabs__item.is-active')!.id).toBe('tab-audit')
  })

  it.each([
    ['ns', 'tab-ns'],
    ['up', 'tab-up'],
    ['audit', 'tab-audit'],
    ['nope', 'tab-dn'],
  ])('地址里带 ?tab=%s 时打开的页签是 %s', async (query, id) => {
    await open(['OP_OPERATOR'], `/admin/enterprises?tab=${query}`)
    expect(document.querySelector('.el-tabs__item.is-active')!.id).toBe(id)
  })

  it('无库存经营页签：只有一段说明，核实与复核由后面的任务做', async () => {
    await open()
    const ns = await toTab('ns')
    expect(text(ns)).toBe(
      '无库存经营的核实与复核还没有上线：申报、核实和持续核验信号等“无库存经营”（T-M6-08）、“持续核验信号”（T-M6-09），这个页签由 T-M6-20 做。核实只依据平台内的汇总信号，不打开明细；运营不能替企业申报。',
    )
    expect(all('button', ns)).toHaveLength(0)
  })

  it('超级管理员和运营一样可以操作', async () => {
    await open(['OP_SUPER'])
    await openDrawer(HY)
    expect(hasButton('调整限流配额', drawer())).toBe(true)
    expect(hasButton('登记关联关系', drawer())).toBe(true)
    expect(button('暂停板块服务', drawer()).disabled).toBe(false)
  })
})

describe('企业管理：下游企业', () => {
  it('筛选栏照原型：没有接口的几个筛选框照画但不可用', async () => {
    await open()
    const bar = pane('dn').querySelector('.filter-bar')!
    expect(bar.querySelector<HTMLInputElement>('.el-input__inner')!.placeholder).toBe('企业名称 / 企业编号')
    const selects = wrapper!.findAllComponents(ElSelect).filter((s) => bar.contains(s.element))
    expect(selects.map((s) => [s.props('placeholder'), !!s.props('disabled')])).toEqual([
      ['所在省份', true],
      ['上架方式', true],
      ['板块状态', false],
      ['质量评级', true],
      ['上传粒度', true],
      ['价格上传', true],
      ['入驻来源', false],
    ])
    expect(hasButton('重置', bar)).toBe(true)
  })

  it('列表：列和原型一样，一页 10 家；没有接口的列写“—”；表下面说明各列等哪个任务', async () => {
    await open()
    const dn = pane('dn')
    expect(last('listAdminEnterprises').query).toEqual({ pageSize: 10 })
    expect(headers(dn)).toEqual(['企业', '所在地', '上架方式', '板块状态', '接入进度', '上传粒度', '价格上传', '质量评级', '关联集团', '入驻时间与来源', '操作'])
    expect(rows(dn)).toHaveLength(10)
    expect(rows(dn)[0]).toEqual([`${HY}E100000 · 编号 —`, '—', '—', '正常', '—', '—', '—', '—', '—', '2025-09-05厂家带动', '详情更多'])
    /* 归并在集团下的：关联集团一列是购买主体的名称 */
    expect(all('td', enterpriseRow(GROUPED)).map((td) => text(td))[8]).toBe('昆仑钢铁')
    /* 板块状态前面的圆点、入驻来源的颜色照原型 */
    expect(enterpriseRow(HY).querySelector('.dot')!.className).toBe('dot ok')
    expect(enterpriseRow(HY).querySelector<HTMLElement>('td:nth-child(10) .small')!.style.color).toBe('rgb(43, 111, 214)')
    expect(text(dn.querySelector('.tbl-foot'))).toBe(
      '已列出 10 家，后面还有；企业名称按开头匹配。所在地、上架方式和匿名编号等“上架、画像与经营大类”（T-M1-11）；上传粒度等“上传设置与粒度”（T-M2-03），价格上传等“价格上传与字段丢弃”（T-M2-05）；质量评级等“质量评分与断传监控”（T-M2-15）；接入进度在企业详情里看；带动方等“带动关系”（T-M6-03）。这几列和对应的筛选现在没有接口，显示“—”。列表只含状态、入驻来源与质量评级，不含任何销量、库存、价格数值。加载更多',
    )
  })

  it('五种板块状态各自的写法和圆点', async () => {
    const item = (i: number, sectorStatus: string): Record<string, unknown> => ({
      enterpriseId: `E90000${i}`,
      name: `测试企业 ${i}`,
      sectorStatus,
      statusChangedAt: '2026-11-01T09:00:00+08:00',
      joinedAt: '2026-11-01T09:00:00+08:00',
      enterpriseType: 'TRADER',
      identities: ['DOWNSTREAM'],
    })
    override = (req) => (req.operationId === 'listAdminEnterprises' ? { items: ['ONBOARDING', 'NORMAL', 'PAUSED', 'EXITING', 'EXITED'].map((s, i) => item(i, s)) } : undefined)
    await open()
    const dn = pane('dn')
    expect(rows(dn).map((r) => r[3])).toEqual(['入驻中', '正常', '暂停', '退出冷静期', '退出'])
    expect(all('.el-table__body .dot', dn).map((d) => d.className)).toEqual(['dot info', 'dot ok', 'dot warn', 'dot err', 'dot err'])
    /* 没有入驻来源的（老数据）写“—” */
    expect(rows(dn)[0][9]).toBe('2026-11-01—')
    expect(text(dn.querySelector('.tbl-foot'))).toContain('已列出 5 家；企业名称按开头匹配。')
    expect(hasButton('加载更多', dn)).toBe(false)
  })

  it('加载更多：带上一页给的游标，接在后面；取完就没有这个按钮', async () => {
    await open()
    const dn = pane('dn')
    await click(button('加载更多', dn))
    expect(last('listAdminEnterprises').query).toEqual({ cursor: '10', pageSize: 10 })
    expect(rows(dn)).toHaveLength(20)
    expect(enterpriseNames()[0]).toBe(HY)
    for (let i = 0; i < 4; i++) await click(button('加载更多', dn))
    expect(rows(dn)).toHaveLength(60)
    expect(hasButton('加载更多', dn)).toBe(false)
    expect(text(dn.querySelector('.tbl-foot'))).toContain('已列出 60 家；企业名称按开头匹配。')
  })

  it('筛选：关键字去掉两头空格、停一下再查；板块状态、入驻来源一选就查；重置', async () => {
    await open()
    const dn = pane('dn')
    const before = count('listAdminEnterprises')
    await type(dn.querySelector('.filter-bar .el-input__inner')!, ' 苏州 ')
    expect(count('listAdminEnterprises')).toBe(before)
    await sleep(350)
    await settle()
    expect(last('listAdminEnterprises').query).toEqual({ keyword: '苏州', pageSize: 10 })
    expect(enterpriseNames().every((n) => n.startsWith('苏州'))).toBe(true)
    expect(enterpriseNames()).toContain(HY)

    const [, , status, , , , source] = wrapper!.findAllComponents(ElSelect).filter((s) => dn.contains(s.element))
    status.vm.$emit('update:modelValue', 'PAUSED')
    await settle()
    expect(last('listAdminEnterprises').query).toEqual({ keyword: '苏州', status: 'PAUSED', pageSize: 10 })
    source.vm.$emit('update:modelValue', 'MILL_REFERRAL')
    await settle()
    expect(last('listAdminEnterprises').query).toEqual({ keyword: '苏州', status: 'PAUSED', source: 'MILL_REFERRAL', pageSize: 10 })

    await click(button('重置', dn))
    await sleep(350)
    await settle()
    expect(last('listAdminEnterprises').query).toEqual({ pageSize: 10 })
    expect(dn.querySelector<HTMLInputElement>('.filter-bar .el-input__inner')!.value).toBe('')
    expect(rows(dn)).toHaveLength(10)
  })

  it('按企业编号找；找不到时说明', async () => {
    await open()
    const dn = pane('dn')
    await type(dn.querySelector('.filter-bar .el-input__inner')!, 'E100003')
    await sleep(350)
    await settle()
    expect(enterpriseNames()).toEqual([GROUPED])
    await type(dn.querySelector('.filter-bar .el-input__inner')!, '没有这家企业')
    await sleep(350)
    await settle()
    expect(emptyText(dn)).toBe('没有符合条件的企业，请调整筛选条件')
  })

  it('这一批是空的但后面还有：说明可以继续找', async () => {
    override = (req) => (req.operationId === 'listAdminEnterprises' ? { items: [], nextCursor: 'c2' } : undefined)
    await open()
    expect(emptyText(pane('dn'))).toBe('这一批里没有符合条件的企业，点下面的“加载更多”继续找')
    expect(hasButton('加载更多', pane('dn'))).toBe(true)
  })

  it('“更多”里发起明细访问工单：去审计与访问工单页', async () => {
    await open()
    await rowCommand(0, 'ticket')
    await vi.waitFor(() => expect(app.router.currentRoute.value.path).toBe('/admin/audit'))
  })

  it('“更多”里暂停板块服务：先看这家企业现在能不能暂停，再填依据；成功以后这一行的状态跟着变', async () => {
    await open()
    await rowCommand(0, 'PAUSE')
    expect(last('getEnterpriseOpsPanel').path).toEqual({ enterpriseId: 'E100000' })
    const dlg = opDialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('状态变更')
    expect(text(dlg.querySelector('.op-desc'))).toBe(`暂停后该企业的数据不再参与聚合，订阅其的名额将冻结，上游可免费替换或顺延。确认将「${HY}」的板块状态改为“暂停”？`)
    expect(button('确认', dlg).disabled).toBe(true)
    await typeReason('企业来函申请暂停')
    await click(button('确认', dlg))
    expect(last('pauseEnterpriseOpsSector')).toMatchObject({ path: { enterpriseId: 'E100000' }, body: { reason: '企业来函申请暂停' } })
    expect(op.show).toBe(false)
    expect(messages()).toEqual(['状态已变更为“暂停”，已留痕'])
    expect(all('td', enterpriseRow(HY)).map((td) => text(td))[3]).toBe('暂停')

    /* 运营暂停的可以恢复 */
    await rowCommand(0, 'RESUME')
    expect(text(opDialog().querySelector('.op-desc'))).toBe(`恢复后该企业的数据自恢复日起重新参与聚合，冻结名额解冻。确认将「${HY}」的板块状态改为“正常”？`)
    await typeReason('情况已核实')
    await click(button('确认', opDialog()))
    expect(last('resumeEnterpriseOpsSector').body).toEqual({ reason: '情况已核实' })
    expect(all('td', enterpriseRow(HY)).map((td) => text(td))[3]).toBe('正常')
  })

  it('“更多”里的操作现在做不了（企业自己暂停的不能由运营恢复）：说明原因，不打开弹窗', async () => {
    enterpriseOpsMockSeeds.pausedByEnterprise('E100000')
    await open()
    expect(all('td', enterpriseRow(HY)).map((td) => text(td))[3]).toBe('暂停')
    await rowCommand(0, 'RESUME')
    expect(op.show).toBe(false)
    expect(messages()).toEqual(['现在不能恢复为正常：这家企业是企业管理员自己暂停的，只能由企业自己恢复'])
    expect(count('resumeEnterpriseOpsSector')).toBe(0)
  })
})

describe('企业管理：下游企业详情', () => {
  it('抽屉的各个小节照原型；数据来自企业资料、操作面板、入驻进度、最近一次状态变化四个接口', async () => {
    await open()
    await openDrawer(HY)
    expect(drawerOpen()).toBe(true)
    expect(drawerTitle()).toBe(HY)
    for (const id of ['getAdminEnterprise', 'getEnterpriseOpsPanel', 'getAdminEnterpriseOnboarding', 'listEnterpriseOpsStatusChanges']) expect(last(id).path).toEqual({ enterpriseId: 'E100000' })
    expect(last('listEnterpriseOpsStatusChanges').query).toEqual({ pageSize: 1 })

    expect(all('.sec-title', drawer()).map((s) => text(s.querySelector('span')))).toEqual(['认证信息', '协议签署记录', '接入进度', '自主申报画像', '接入应用与密钥状态', '关联企业维护', '状态管理', '上传数据明细'])
    expect(text(drawer().querySelector('.el-drawer__body .row'))).toBe('板块状态：正常上架方式 —质量评级 —当前被 — 家厂家订阅')

    expect(descriptionsOf(section('认证信息')[1])).toEqual({
      企业编号: 'E100000',
      统一社会信用代码: '9132**********000X',
      所在地: '—',
      企业认证: '已认证（货袋子平台，2025-09-05）',
      身份类型: '下游（贸易企业）',
      入驻时间: '2025-09-05',
      入驻来源: '厂家带动',
      带动方: '—',
      匿名编号: '—',
      企业管理员: '—',
    })
    expect(sectionText('认证信息')).toContain('带动关系由该企业的企业管理员确认后成立。带动厂家只能看到该企业是否已接入')

    const signings = section('协议签署记录')[1]
    expect(headers(signings)).toEqual(['协议', '版本', '签署时间', '签署人', '状态'])
    expect(rows(signings)).toEqual([['《数据授权协议》', 'V1.0', '2025-09-05 09:00', '企业管理员', '已签署']])

    expect(text(section('接入进度')[0])).toBe('接入进度已完成 7 / 8 步')
    expect(all('.prog-steps i', drawer()).map((i) => i.className)).toEqual(['on', 'on', 'on', 'on', 'on', 'on', '', 'on'])
    expect(all('.onboard-steps > span', drawer()).map((s) => text(s))).toEqual(['企业认证', '签署《数据授权协议》', '粒度与价格设置', '创建应用与密钥', '沙箱联调', '设置上传条件规则', '物料与仓库映射（进行中）', '首次上传'])

    expect(descriptionsOf(section('自主申报画像')[1])).toEqual({
      经营大类: '—',
      '规模档（申报区间）': '—',
      代理品牌: '—',
      覆盖声明: '—',
      价格上传: '—',
      画像审核: '—',
      无库存经营: '—（企业一级的属性，由企业申报、运营核实；见“无库存经营”页签）',
    })

    const apps = section('接入应用与密钥状态')
    expect(headers(apps[1])).toEqual(['来源系统', '应用标识', '上传粒度', '密钥状态', '最近调用', '操作'])
    expect(emptyText(apps[1])).toBe('应用与密钥还没有上线（“应用、密钥与沙箱”，T-M2-01），上线以后这里列出各来源系统的应用、密钥状态和最近调用，并可以停用、启用。')
    expect(text(apps[2])).toBe(
      '限流配额：1,200 次/分钟，单批最多 1,000 行（跟随平台默认值）；近 24 小时接口成功率、触发限流次数等“开放接入网关”（T-M2-02）。密钥明文仅企业可见，平台只能查看状态与停用。',
    )

    expect(text(section('关联企业维护')[1])).toBe('未登记关联企业。厂家关联的贸易公司在名录中标注“关联企业”；厂家的关联方企业不计入该厂家带动奖励的有效带动户（示例参数，待业务方确定）。')

    const status = section('状态管理')
    expect(all<HTMLButtonElement>('button', status[1]).map((b) => [text(b), b.disabled])).toEqual([
      ['暂停板块服务', false],
      ['恢复为正常', true],
      ['办理退出', true],
    ])
    expect(all('div', status[2]).map((d) => text(d))).toEqual([
      '恢复为正常：只有“暂停”的企业可以恢复',
      '办理退出：企业自己申请退出、冷静期结束以后才能办理；运营不能替企业申请退出',
      '最近一次状态变化：2025-09-05 00:00，系统：首次有效报送',
    ])

    const lock = section('上传数据明细')
    expect(text(lock[0])).toBe('上传数据明细 不可见')
    expect(text(lock[1].querySelector('h4'))).toBe('平台人员默认不可查看下游企业上传明细')
    expect(text(lock[1].querySelector('p'))).toBe(
      '销售出库明细、库存快照、价格与金额均不在后台展示。排障确需查看时，须发起明细访问工单：经企业授权后限时开放指定范围，访问全程留痕，并在企业侧“数据使用透明账本”中对企业可见。',
    )
    expect(text(lock[1])).toContain('该企业近 90 天内工单 — 次')
    await click(button('发起明细访问工单', lock[1]))
    expect(app.router.currentRoute.value.path).toBe('/admin/audit')
  })

  it('抽屉里没有任何销量、库存、价格的数：只请求了资料、面板、入驻进度、状态变更记录', async () => {
    await open()
    calls.length = 0
    await openDrawer(HY)
    expect([...new Set(calls.map((c) => c.id))].sort()).toEqual(['getAdminEnterprise', 'getAdminEnterpriseOnboarding', 'getEnterpriseOpsPanel', 'listEnterpriseOpsStatusChanges'])
  })

  it('归并在集团下的企业：有“关联企业”的标签和一行关联关系，不能再登记；解除要写依据，解除以后列表上的关联集团也没了', async () => {
    await open()
    await openDrawer(GROUPED)
    expect(text(drawer().querySelector('.el-drawer__body .row'))).toContain('关联企业 · 昆仑钢铁')
    expect(descriptionsOf(section('认证信息')[1])['身份类型']).toBe('下游（厂家关联贸易公司）')
    const rel = section('关联企业维护')
    expect(button('登记关联关系', rel[0]).disabled).toBe(true)
    expect(headers(rel[1])).toEqual(['关联企业', '关系', '来源', '操作'])
    expect(rows(rel[1])).toEqual([['昆仑钢铁', '厂家关联的贸易公司', '企业自行申报并提供证明', '解除']])

    await click(button('解除', rel[1]))
    const dlg = opDialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('解除关联关系')
    expect(text(dlg.querySelector('.op-desc'))).toBe(`解除后「${GROUPED}」不再归并在「昆仑钢铁」下，名录不再标注“关联企业”。`)
    expect(button('解除', dlg).disabled).toBe(true)
    await typeReason('股权已转让')
    await click(button('解除', dlg))
    expect(last('removeEnterpriseOpsAffiliation')).toMatchObject({ path: { memberId: 'U20007-E100003' }, body: { reason: '股权已转让' } })
    expect(messages()).toEqual(['已解除关联关系，变更已留痕'])
    expect(text(section('关联企业维护')[1])).toContain('未登记关联企业。')
    /* 标签收起有一小段动画 */
    await vi.waitFor(() => expect(text(drawer().querySelector('.el-drawer__body .row'))).not.toContain('关联企业 ·'))
    expect(button('登记关联关系', section('关联企业维护')[0]).disabled).toBe(false)
    expect(all('td', enterpriseRow(GROUPED)).map((td) => text(td))[8]).toBe('—')
  })

  it('状态管理：暂停要写依据；暂停以后可以恢复；抽屉和列表上的状态都跟着变', async () => {
    await open()
    await openDrawer(HY)
    await click(button('暂停板块服务', drawer()))
    const dlg = opDialog()
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['依据'])
    expect(dlg.querySelector('textarea')!.placeholder).toBe('必填，记入审计和这家企业的状态变更记录')
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：依据')
    await typeReason('  经营异常，暂停核查  ')
    await click(button('确认', dlg))
    expect(last('pauseEnterpriseOpsSector').body).toEqual({ reason: '经营异常，暂停核查' })
    expect(text(drawer().querySelector('.el-drawer__body .row .el-tag'))).toBe('板块状态：暂停')
    const status = section('状态管理')
    expect(all<HTMLButtonElement>('button', status[1]).map((b) => [text(b), b.disabled])).toEqual([
      ['暂停板块服务', true],
      ['恢复为正常', false],
      ['办理退出', true],
    ])
    expect(all('div', status[2]).map((d) => text(d))).toEqual([
      '暂停板块服务：只有“正常”的企业可以暂停',
      '办理退出：企业自己申请退出、冷静期结束以后才能办理；运营不能替企业申请退出',
      '最近一次状态变化：2026-11-24 10:00，运营：暂停（依据：经营异常，暂停核查）',
    ])
    expect(all('td', enterpriseRow(HY)).map((td) => text(td))[3]).toBe('暂停')

    await click(button('恢复为正常', drawer()))
    await typeReason('核查完毕')
    await click(button('确认', opDialog()))
    expect(last('resumeEnterpriseOpsSector').body).toEqual({ reason: '核查完毕' })
    expect(messages().at(-1)).toBe('状态已变更为“正常”，已留痕')
    expect(text(drawer().querySelector('.el-drawer__body .row .el-tag'))).toBe('板块状态：正常')
    expect(all('td', enterpriseRow(HY)).map((td) => text(td))[3]).toBe('正常')
  })

  it('依据太长：提醒，不发请求，弹窗留着', async () => {
    await open()
    await openDrawer(HY)
    await click(button('暂停板块服务', drawer()))
    await typeReason('长'.repeat(501))
    await click(button('确认', opDialog()))
    expect(messages()).toEqual(['依据最长 500 个字符'])
    expect(count('pauseEnterpriseOpsSector')).toBe(0)
    expect(op.show).toBe(true)
  })

  it('后端不让做（运营暂停没有启用）：弹窗留着，填的依据不丢，错误交给统一处理去提示', async () => {
    await open()
    await openDrawer(HY)
    await click(button('暂停板块服务', drawer()))
    await typeReason('经营异常')
    fault = { code: 5001, operationId: 'pauseEnterpriseOpsSector' }
    await click(button('确认', opDialog()))
    expect(errors.map((e) => e.code)).toEqual([5001])
    expect(op.show).toBe(true)
    expect(opDialog().querySelector('textarea')!.value).toBe('经营异常')
    expect(text(drawer().querySelector('.el-drawer__body .row .el-tag'))).toBe('板块状态：正常')
    /* 再点一次能发出去 */
    fault = null
    await click(button('确认', opDialog()))
    expect(count('pauseEnterpriseOpsSector')).toBe(2)
    expect(op.show).toBe(false)
  })

  it('运营暂停还没有启用时：暂停按钮不可点，并说明原因', async () => {
    override = (req) => {
      if (req.operationId !== 'getEnterpriseOpsPanel') return undefined
      return {
        enterpriseId: 'E100000',
        name: HY,
        status: { sectorStatus: 'NORMAL', statusVersion: 2, statusChangedAt: '2025-09-05T00:00:00+08:00', availableActions: [], operatorPauseEnabled: false },
        quota: { ratePerMinute: 1200, batchMaxRows: 1000, rateCustomized: false, batchCustomized: false, defaultRatePerMinute: 1200, defaultBatchMaxRows: 1000, minRatePerMinute: 60, maxRatePerMinute: 6000, minBatchMaxRows: 500, maxBatchMaxRows: 5000, quotaVersion: 0 },
      }
    }
    await open()
    await openDrawer(HY)
    const status = section('状态管理')
    expect(all<HTMLButtonElement>('button', status[1]).every((b) => b.disabled)).toBe(true)
    expect(text(status[2])).toContain('暂停板块服务：运营暂停板块服务还没有启用（运营在什么情形下可以暂停一家企业还没有定）')
  })

  it('企业自己暂停的：运营不能恢复，说明原因', async () => {
    enterpriseOpsMockSeeds.pausedByEnterprise('E100000')
    await open()
    await openDrawer(HY)
    const status = section('状态管理')
    expect(all<HTMLButtonElement>('button', status[1]).every((b) => b.disabled)).toBe(true)
    expect(text(status[2])).toContain('恢复为正常：这家企业是企业管理员自己暂停的，只能由企业自己恢复')
    expect(text(status[2])).toContain('最近一次状态变化：2026-11-23 00:00，企业管理员：暂停')
  })

  it('退出冷静期没有满：不能办理退出，写明到哪天结束', async () => {
    enterpriseOpsMockSeeds.exiting('E100000', false)
    await open()
    expect(all('td', enterpriseRow(HY)).map((td) => text(td))[3]).toBe('退出冷静期')
    await openDrawer(HY)
    expect(text(drawer().querySelector('.el-drawer__body .row .el-tag'))).toBe('板块状态：退出冷静期')
    const status = section('状态管理')
    expect(button('办理退出', status[1]).disabled).toBe(true)
    expect(text(status[2])).toContain('办理退出：退出冷静期到 2026-11-30 00:00 结束，结束以后才能办理')
  })

  it('退出冷静期满了：可以办理退出，要写依据；办完状态是“退出”', async () => {
    enterpriseOpsMockSeeds.exiting('E100000', true)
    await open()
    await openDrawer(HY)
    await click(button('办理退出', drawer()))
    expect(text(opDialog().querySelector('.op-desc'))).toBe(`退出后名额释放，上游可免费替换；历史聚合结果不重算。此操作需企业已完成退出流程。确认将「${HY}」的板块状态改为“退出”？`)
    await typeReason('冷静期已满，企业确认退出')
    await click(button('确认', opDialog()))
    expect(last('completeEnterpriseOpsExit')).toMatchObject({ path: { enterpriseId: 'E100000' }, body: { reason: '冷静期已满，企业确认退出' } })
    expect(messages()).toEqual(['状态已变更为“退出”，已留痕'])
    expect(text(drawer().querySelector('.el-drawer__body .row .el-tag'))).toBe('板块状态：退出')
    const status = section('状态管理')
    expect(all<HTMLButtonElement>('button', status[1]).every((b) => b.disabled)).toBe(true)
    expect(text(status[2])).toContain('办理退出：企业已经退出')
    expect(all('td', enterpriseRow(HY)).map((td) => text(td))[3]).toBe('退出')
  })
})

describe('企业管理：限流配额', () => {
  it('弹窗照原型；范围和默认值是接口给的；保存以后抽屉里的配额跟着变', async () => {
    const page = await open()
    await openDrawer(HY)
    await click(button('调整限流配额', drawer()))
    const dlg = dialog('调整限流配额')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['企业', '每分钟调用上限', '单批最大行数', '调整原因'])
    expect(all('.el-form-item__content', dlg).map((c) => text(c))).toEqual([HY, '次/分钟，默认 1,200', '行', ''])
    expect(dlg.querySelector('textarea')!.placeholder).toBe('如：历史数据集中补传')
    const [rate, batch] = page.findAllComponents(ElInputNumber)
    expect([rate.props('modelValue'), rate.props('min'), rate.props('max'), rate.props('step')]).toEqual([1200, 60, 6000, 60])
    expect([batch.props('modelValue'), batch.props('min'), batch.props('max'), batch.props('step')]).toEqual([1000, 500, 5000, 500])

    rate.vm.$emit('update:modelValue', 2400)
    batch.vm.$emit('update:modelValue', 2000)
    await type(dlg.querySelector('textarea')!, ' 历史数据集中补传 ')
    await click(button('保存', dlg))
    expect(last('adjustEnterpriseOpsQuota')).toMatchObject({ path: { enterpriseId: 'E100000' }, body: { ratePerMinute: 2400, batchMaxRows: 2000, reason: '历史数据集中补传' } })
    expect(openTitles()).not.toContain('调整限流配额')
    expect(messages()).toEqual(['限流配额已调整，立即生效并留痕'])
    expect(text(section('接入应用与密钥状态')[2])).toContain('限流配额：2,400 次/分钟，单批最多 2,000 行（2026-11-24 10:00 调整过）；')

    /* 再打开：是调过以后的值，原因是空的 */
    await click(button('调整限流配额', drawer()))
    expect(page.findAllComponents(ElInputNumber).map((n) => n.props('modelValue'))).toEqual([2400, 2000])
    expect(dialog('调整限流配额').querySelector('textarea')!.value).toBe('')
  })

  it('没写原因、没有变化、清空了数：都不发请求，各自提醒', async () => {
    const page = await open()
    await openDrawer(HY)
    await click(button('调整限流配额', drawer()))
    const dlg = dialog('调整限流配额')
    const [rate] = page.findAllComponents(ElInputNumber)
    rate.vm.$emit('update:modelValue', 2400)
    await settle(2)
    await click(button('保存', dlg))
    expect(messages()).toEqual(['请填写调整原因'])

    ElMessage.closeAll()
    rate.vm.$emit('update:modelValue', 1200)
    await type(dlg.querySelector('textarea')!, '补传')
    await click(button('保存', dlg))
    expect(messages().at(-1)).toBe('限流配额和现在的取值一样，没有变化')

    rate.vm.$emit('update:modelValue', null)
    await settle(2)
    await click(button('保存', dlg))
    expect(messages().at(-1)).toBe('每分钟调用上限和单批最大行数都要填整数')

    rate.vm.$emit('update:modelValue', 2400)
    await type(dlg.querySelector('textarea')!, '长'.repeat(501))
    await click(button('保存', dlg))
    expect(messages().at(-1)).toBe('调整原因最长 500 个字符')
    expect(count('adjustEnterpriseOpsQuota')).toBe(0)
    expect(openTitles()).toContain('调整限流配额')

    /* 取消：不发请求 */
    await click(button('取消', dlg))
    expect(openTitles()).not.toContain('调整限流配额')
    expect(count('adjustEnterpriseOpsQuota')).toBe(0)
  })

  it('保存失败：弹窗留着，错误交给统一处理去提示', async () => {
    const page = await open()
    await openDrawer(HY)
    await click(button('调整限流配额', drawer()))
    const dlg = dialog('调整限流配额')
    page.findAllComponents(ElInputNumber)[0].vm.$emit('update:modelValue', 2400)
    await type(dlg.querySelector('textarea')!, '补传')
    fault = { code: 5001, operationId: 'adjustEnterpriseOpsQuota' }
    await click(button('保存', dlg))
    expect(errors.map((e) => e.code)).toEqual([5001])
    expect(openTitles()).toContain('调整限流配额')
    expect(messages()).toEqual([])
    expect(text(section('接入应用与密钥状态')[2])).toContain('限流配额：1,200 次/分钟')
  })
})

describe('企业管理：下游企业的关联关系', () => {
  it('登记关联关系：写集团本部的全称和依据；登记以后是待复核，自己登记的不能复核、可以撤回', async () => {
    const page = await open()
    await openDrawer(HY)
    await click(button('登记关联关系', drawer()))
    const dlg = opDialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('登记关联关系')
    expect(text(dlg.querySelector('.op-desc'))).toBe('请输入关联企业名称（同一集团或同一实际控制人）')
    expect(descriptionsOf(dlg)).toEqual({ 企业: HY })
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['所属集团本部', '关联依据', '说明'])
    expect(text(dlg.querySelector('.tip-box'))).toBe('登记后须另一人复核，复核通过才生效：这家企业登记为集团的关联贸易公司，名录将标注“关联企业”。')
    expect(button('登记', dlg).disabled).toBe(true)
    /* 关联依据的四种，默认是股权关系 */
    const basis = page.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!
    expect(basis.props('modelValue')).toBe('EQUITY')

    await type(dlg.querySelector('input.el-input__inner')!, ' 东岳钢铁集团有限公司 ')
    basis.vm.$emit('update:modelValue', 'SAME_CONTROLLER')
    await type(dlg.querySelector('textarea')!, '同一实际控制人，见工商登记')
    await click(button('登记', dlg))
    expect(last('registerEnterpriseOpsAffiliation')).toMatchObject({
      path: { enterpriseId: 'E100000' },
      body: { groupEnterpriseName: '东岳钢铁集团有限公司', basis: 'SAME_CONTROLLER', note: '同一实际控制人，见工商登记' },
    })
    expect(messages()).toEqual(['关联关系已登记，等待另一人复核'])

    const rel = section('关联企业维护')
    expect(button('登记关联关系', rel[0]).disabled).toBe(true)
    expect(rows(rel[1])).toEqual([['东岳钢铁集团有限公司', '厂家关联的贸易公司', '同一实际控制人待复核', '复核撤回']])
    expect(button('复核', rel[1]).disabled).toBe(true)
    expect(button('复核', rel[1]).title).toBe('登记人不能复核自己登记的关联关系，须另一人复核')
    expect(text(rel[2])).toBe('2026-11-24 10:00 登记，待另一人复核，复核通过才生效。这条是你登记的，你不能复核，可以撤回。')
    /* 待复核的不算归并：没有“关联企业”的标签 */
    expect(text(drawer().querySelector('.el-drawer__body .row'))).not.toContain('关联企业 ·')

    await click(button('撤回', rel[1]))
    expect(last('removeEnterpriseOpsAffiliation')).toMatchObject({ path: { memberId: 'M1' }, body: {} })
    expect(messages().at(-1)).toBe('已撤回这条关联企业登记')
    expect(text(section('关联企业维护')[1])).toContain('未登记关联企业。')
  })

  it('不写说明也能登记；集团本部找不到时弹窗留着', async () => {
    await open()
    await openDrawer(HY)
    await click(button('登记关联关系', drawer()))
    await type(opDialog().querySelector('input.el-input__inner')!, '没有这家集团')
    await click(button('登记', opDialog()))
    expect(last('registerEnterpriseOpsAffiliation').body).toEqual({ groupEnterpriseName: '没有这家集团', basis: 'EQUITY' })
    expect(errors).toHaveLength(1)
    expect(op.show).toBe(true)
    expect(text(section('关联企业维护')[1])).toContain('未登记关联企业。')
  })

  it('别人登记的待复核：可以复核通过（先确认一遍），通过以后生效', async () => {
    enterpriseOpsMockSeeds.pendingAffiliation(false)
    await open()
    await openDrawer(HY)
    const rel = section('关联企业维护')
    expect(rows(rel[1])).toEqual([['东岳钢铁集团有限公司', '厂家关联的贸易公司', '工商登记的股权关系（控股或同一母公司）待复核', '通过不通过']])
    expect(text(rel[2])).toBe('2026-11-24 10:00 登记，待另一人复核，复核通过才生效。')

    await click(button('通过', rel[1]))
    expect(text(messageBox()!.querySelector('.el-message-box__title'))).toBe('复核关联关系')
    expect(text(messageBox()!.querySelector('.el-message-box__message'))).toBe(`复核通过后，「${HY}」归并到「东岳钢铁集团有限公司」下，按同一购买主体计算。确认通过？`)
    expect(count('confirmEnterpriseOpsAffiliation')).toBe(0)
    await click(button('复核通过', messageBox()!))
    expect(last('confirmEnterpriseOpsAffiliation').path).toEqual({ memberId: 'M1' })
    expect(messages()).toEqual(['复核通过，关联关系已生效'])
    /* “待复核”的标签收起有一小段动画 */
    await vi.waitFor(() => expect(rows(section('关联企业维护')[1])).toEqual([['东岳钢铁集团有限公司', '厂家关联的贸易公司', '工商登记的股权关系（控股或同一母公司）', '解除']]))
    expect(text(drawer().querySelector('.el-drawer__body .row'))).toContain('关联企业 · 东岳钢铁集团有限公司')
    expect(all('td', enterpriseRow(HY)).map((td) => text(td))[8]).toBe('东岳钢铁集团有限公司')
  })

  it('复核时点了取消：不发请求', async () => {
    enterpriseOpsMockSeeds.pendingAffiliation(false)
    await open()
    await openDrawer(HY)
    await click(button('通过', section('关联企业维护')[1]))
    await click(button('取消', messageBox()!))
    expect(count('confirmEnterpriseOpsAffiliation')).toBe(0)
    expect(rows(section('关联企业维护')[1])[0][3]).toBe('通过不通过')
  })

  it('别人登记的待复核：复核不通过要写依据，之后这条登记作废', async () => {
    enterpriseOpsMockSeeds.pendingAffiliation(false)
    await open()
    await openDrawer(HY)
    await click(button('不通过', section('关联企业维护')[1]))
    const dlg = opDialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('复核不通过')
    expect(text(dlg.querySelector('.op-desc'))).toBe(`「${HY}」登记为「东岳钢铁集团有限公司」的关联企业，复核不通过后这条登记作废，不归并。`)
    expect(button('复核不通过', dlg).disabled).toBe(true)
    await typeReason('股权关系查不到')
    await click(button('复核不通过', dlg))
    expect(last('rejectEnterpriseOpsAffiliation')).toMatchObject({ path: { memberId: 'M1' }, body: { reason: '股权关系查不到' } })
    expect(messages()).toEqual(['已复核不通过，这条登记作废'])
    expect(text(section('关联企业维护')[1])).toContain('未登记关联企业。')
  })
})

describe('企业管理：下游企业详情取不到的时候', () => {
  it('资料和操作面板都取不到：说明并给“重新加载”，重新加载以后恢复', async () => {
    await open()
    fault = { code: 5002 }
    await openDrawer(HY)
    expect(drawerTitle()).toBe(HY)
    expect(text(drawer().querySelector('.ent-drawer'))).toBe('企业详情没有取到，请稍后重试。重新加载')
    fault = null
    await click(button('重新加载', drawer()))
    expect(descriptionsOf(section('认证信息')[1])['企业编号']).toBe('E100000')
  })

  it('只有入驻进度取不到：协议和接入进度两块各自说明，别的照常', async () => {
    await open()
    fault = { code: 5001, operationId: 'getAdminEnterpriseOnboarding' }
    await openDrawer(HY)
    expect(emptyText(section('协议签署记录')[1])).toBe('协议签署记录没有取到，请稍后重试')
    expect(text(section('接入进度')[1])).toBe('接入进度没有取到，请稍后重试。')
    expect(button('暂停板块服务', drawer()).disabled).toBe(false)
  })

  it('只有操作面板取不到：配额、关联关系、状态管理三块说明没取到，按钮不可点', async () => {
    await open()
    fault = { code: 5001, operationId: 'getEnterpriseOpsPanel' }
    await openDrawer(HY)
    expect(descriptionsOf(section('认证信息')[1])['企业编号']).toBe('E100000')
    /* 板块状态这时用企业资料里的 */
    expect(text(drawer().querySelector('.el-drawer__body .row .el-tag'))).toBe('板块状态：正常')
    expect(button('调整限流配额', drawer()).disabled).toBe(true)
    expect(text(section('接入应用与密钥状态')[2])).toBe('限流配额没有取到，请稍后重试。')
    expect(button('登记关联关系', drawer()).disabled).toBe(true)
    expect(text(section('关联企业维护')[1])).toBe('关联关系没有取到，请稍后重试。')
    expect(all<HTMLButtonElement>('button', section('状态管理')[1]).every((b) => b.disabled)).toBe(true)
    expect(text(section('状态管理')[2])).toBe('现在的状态和能做的操作没有取到，请稍后重试。')
  })

  it('只有企业资料取不到：认证信息说明没取到，状态管理照常', async () => {
    await open()
    fault = { code: 5001, operationId: 'getAdminEnterprise' }
    await openDrawer(HY)
    expect(text(section('认证信息')[1])).toBe('企业资料没有取到。重新加载')
    expect(button('暂停板块服务', drawer()).disabled).toBe(false)
  })

  it('还没有签过协议的企业：协议签署记录说明还没有', async () => {
    override = (req) =>
      req.operationId === 'getAdminEnterpriseOnboarding' ? { enterpriseId: 'E100000', steps: [], doneCount: 0, totalCount: 0, signings: [] } : undefined
    await open()
    await openDrawer(HY)
    expect(emptyText(section('协议签署记录')[1])).toBe('这家企业还没有协议签署记录')
    expect(text(section('接入进度')[0])).toBe('接入进度已完成 0 / 0 步')
  })

  it('换一家企业打开：内容是新的那一家', async () => {
    await open()
    await openDrawer(HY)
    await click(drawer().querySelector('.el-drawer__close-btn')!)
    await vi.waitFor(() => expect(drawerOpen()).toBe(false))
    await openDrawer(GROUPED)
    expect(drawerTitle()).toBe(GROUPED)
    expect(descriptionsOf(section('认证信息')[1])['企业编号']).toBe('E100003')
  })
})

describe('企业管理：上游企业', () => {
  it('没点开这个页签以前不取购买主体；点开以后是说明、列表和表下说明', async () => {
    await open()
    expect(count('listAdminBuyers')).toBe(0)
    const up = await toTab('up')
    expect(last('listAdminBuyers').query).toEqual({ pageSize: 20 })
    expect(text(up.querySelector('.el-alert__title'))).toBe(
      '具备购买资格的是经平台认证的生产厂家，钢材和非钢材品类都可以；资格在“厂家资格审核”里认定，并登记资格品类。同一集团的关联企业归并为一个购买主体（集团内的钢材厂家和非钢材厂家同样归并）：同一时间只有一个生效数据池，名额与替换额度按购买主体合并计算。',
    )
    expect(headers(up)).toEqual(['购买主体', '资格品类', '集团归并的关联企业数', '已购名额', '数据池家数', '订阅到期', '状态', '操作'])
    expect(rows(up)).toHaveLength(11)
    expect(rows(up)[0]).toEqual(['东岳钢铁集团有限公司U20001 · 关联集团', '—', '3 家', '—', '—', '—', '—', '详情数据池订单'])
    expect(rows(up)[1]).toEqual(['金江钢铁U20002 · 单一企业', '—', '1 家', '—', '—', '—', '—', '详情数据池订单'])
    expect(text(up.querySelector('.tbl-foot'))).toBe(
      '已列出 11 个购买主体。资格品类等“厂家资格认证”（T-M1-08）；已购名额、数据池家数、订阅到期、状态等 M3 的名额、数据池、订单（T-M3-03、T-M3-06、T-M3-07）。这几列现在没有接口，显示“—”。',
    )
  })

  it('“数据池”“订单”去那两个页面', async () => {
    await open()
    const up = await toTab('up')
    await click(button('数据池', up.querySelector('.el-table__row')!))
    await vi.waitFor(() => expect(app.router.currentRoute.value.path).toBe('/admin/pools'))
    await click(button('订单', up.querySelector('.el-table__row')!))
    await vi.waitFor(() => expect(app.router.currentRoute.value.path).toBe('/admin/billing'))
  })

  it('购买主体多：加载更多带游标；取不到时说明并给“重新加载”；没有购买主体时说明', async () => {
    const buyer = (i: number): Record<string, unknown> => ({ buyerId: `U3${String(i).padStart(4, '0')}`, name: `测试厂家 ${i}`, buyerType: 'SINGLE', principalEnterpriseId: `E3${i}`, enterpriseCount: 1 })
    override = (req) => {
      if (req.operationId !== 'listAdminBuyers') return undefined
      return (req.query as Record<string, unknown> | undefined)?.cursor === 'b2' ? { items: [buyer(21)] } : { items: Array.from({ length: 20 }, (_, i) => buyer(i + 1)), nextCursor: 'b2' }
    }
    await open()
    const up = await toTab('up')
    expect(text(up.querySelector('.tbl-foot'))).toContain('已列出 20 个购买主体，后面还有。')
    await click(button('加载更多', up))
    expect(last('listAdminBuyers').query).toEqual({ cursor: 'b2', pageSize: 20 })
    expect(rows(up)).toHaveLength(21)
    expect(hasButton('加载更多', up)).toBe(false)

    wrapper!.unmount()
    override = null
    fault = { code: 5002, operationId: 'listAdminBuyers' }
    await open(['OP_OPERATOR'], '/admin/enterprises?tab=up')
    expect(emptyText(pane('up'))).toBe('购买主体列表没有取到，请稍后重试。重新加载')
    fault = null
    await click(button('重新加载', pane('up')))
    expect(rows(pane('up'))).toHaveLength(11)

    wrapper!.unmount()
    override = (req) => (req.operationId === 'listAdminBuyers' ? { items: [] } : undefined)
    await open(['OP_OPERATOR'], '/admin/enterprises?tab=up')
    expect(emptyText(pane('up'))).toBe('还没有上游购买主体')
  })

  it('购买主体详情：基本信息、集团归并的关联企业、说明，照原型；已生效的可以解除', async () => {
    await open()
    const up = await toTab('up')
    await click(linkOf('东岳钢铁集团有限公司', up))
    const dlg = dialog('东岳钢铁集团有限公司')
    expect(last('getAdminBuyer').path).toEqual({ buyerId: 'U20001' })
    expect(descriptionsOf(dlg)).toEqual({ 购买主体编号: 'U20001', 身份类型: '上游（关联集团）', 已购名额: '—', 数据池家数: '—', 订阅到期: '—', 状态: '—' })
    expect(text(dlg.querySelector('.sec-title'))).toBe('集团归并的关联企业（3 家）新增关联企业')
    expect(headers(dlg)).toEqual(['企业', '角色', '板块身份', '状态'])
    expect(rows(dlg)).toEqual([
      ['东岳钢铁集团有限公司', '购买主体（集团本部）', '上游', '已生效'],
      ['东岳钢铁集团国际贸易有限公司', '关联贸易公司', '下游（名录标注“关联企业”）', '已生效 解除'],
      ['东岳特钢有限公司', '关联生产企业', '上游（归并）', '已生效 解除'],
    ])
    expect(text(dlg.querySelector('.tip-box'))).toBe('关联企业共用一个数据池与一套替换额度，防止集团内多个法人分别购买不同数据池后互相差分。厂家关联的贸易公司在名录中标注“关联企业”。')

    /* 点“集团归并的关联企业数”也是打开详情 */
    await click(button('关闭', dlg))
    await click(linkOf('2 家', all('.el-table__row', up)[6]))
    expect(last('getAdminBuyer').path).toEqual({ buyerId: 'U20007' })
    const kunlun = dialog('昆仑钢铁')
    expect(rows(kunlun)).toEqual([
      ['昆仑钢铁', '购买主体（集团本部）', '上游', '已生效'],
      [GROUPED, '关联贸易公司', '下游（名录标注“关联企业”）', '已生效 解除'],
    ])
    await click(linkOf('解除', kunlun))
    expect(text(opDialog().querySelector('.op-desc'))).toBe(`解除后「${GROUPED}」不再归并在「昆仑钢铁」下，名录不再标注“关联企业”。`)
    await typeReason('股权已转让')
    await click(button('解除', opDialog()))
    expect(last('removeEnterpriseOpsAffiliation')).toMatchObject({ path: { memberId: 'U20007-E100003' }, body: { reason: '股权已转让' } })
    expect(rows(dialog('昆仑钢铁'))).toEqual([['昆仑钢铁', '购买主体（集团本部）', '上游', '已生效']])
    expect(text(dialog('昆仑钢铁').querySelector('.sec-title'))).toContain('集团归并的关联企业（1 家）')
    /* 两个列表都跟着变 */
    expect(rows(up)[6][2]).toBe('1 家')
    expect(all('td', enterpriseRow(GROUPED)).map((td) => text(td))[8]).toBe('—')
  })

  it('新增关联企业：字段和说明照原型；统一社会信用代码要 18 位；登记以后是待复核，自己登记的只能撤回', async () => {
    const page = await open()
    const up = await toTab('up')
    await click(linkOf('东岳钢铁集团有限公司', up))
    await click(button('新增关联企业', dialog('东岳钢铁集团有限公司')))
    const dlg = opDialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('新增关联企业 · 东岳钢铁集团有限公司')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['企业名称', '统一社会信用代码', '角色', '关联依据', '说明'])
    expect(all<HTMLInputElement>('input.el-input__inner', dlg).slice(0, 2).map((i) => i.placeholder)).toEqual(['与营业执照一致的全称', '18 位'])
    expect(all('.el-radio', dlg).map((r) => text(r))).toEqual(['关联贸易公司', '关联生产企业'])
    expect(text(dlg.querySelector('.tip-box'))).toBe(
      '登记后须另一人复核。归并生效后，这家企业与购买主体共用一个数据池和一套替换额度；是贸易公司的，在名录里标注“关联企业”。是生产企业的，它的资格大类要另走厂家资格审核，通过后合并进购买主体的可见范围，可见范围在“可见范围管理”里重算。',
    )
    expect(button('提交登记', dlg).disabled).toBe(true)
    expect(page.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!.props('modelValue')).toBe('EQUITY')

    const [name, code] = all('input.el-input__inner', dlg)
    await type(name, ` ${HY} `)
    await type(code, '9132')
    await click(button('提交登记', dlg))
    expect(messages()).toEqual(['统一社会信用代码是 18 位数字或大写字母'])
    expect(count('registerEnterpriseOpsAffiliate')).toBe(0)

    /* 小写的字母替它转成大写 */
    await type(code, '91320000000000000x')
    await click(button('提交登记', dlg))
    expect(last('registerEnterpriseOpsAffiliate')).toMatchObject({
      path: { buyerId: 'U20001' },
      body: { enterpriseName: HY, creditCode: '91320000000000000X', relation: 'AFFILIATED_TRADER', basis: 'EQUITY' },
    })
    expect(messages().at(-1)).toBe(`已登记关联企业“${HY}”，等待另一人复核`)

    const buyer = dialog('东岳钢铁集团有限公司')
    /* 待复核的排在最后，不算进归并的家数 */
    expect(text(buyer.querySelector('.sec-title'))).toContain('集团归并的关联企业（3 家）')
    expect(rows(buyer).at(-1)).toEqual([HY, '关联贸易公司', '下游（名录标注“关联企业”）', '待复核 撤回'])
    expect(text(buyer)).toContain('待复核的登记须另一人复核，复核通过才归并；登记人不能复核自己登记的，只能撤回。')

    await click(linkOf('撤回', buyer))
    expect(last('removeEnterpriseOpsAffiliation')).toMatchObject({ path: { memberId: 'M1' }, body: {} })
    expect(messages().at(-1)).toBe('已撤回这条关联企业登记')
    expect(rows(dialog('东岳钢铁集团有限公司'))).toHaveLength(3)
  })

  it('新增关联生产企业：角色传的是关联生产企业', async () => {
    await open()
    const up = await toTab('up')
    await click(linkOf('东岳钢铁集团有限公司', up))
    await click(button('新增关联企业', dialog('东岳钢铁集团有限公司')))
    const dlg = opDialog()
    const [name, code] = all('input.el-input__inner', dlg)
    await type(name, HY)
    await type(code, '91320000000000000X')
    await click(all('.el-radio__original', dlg)[1])
    await type(dlg.querySelector('textarea')!, '持股 60%')
    await click(button('提交登记', dlg))
    expect(last('registerEnterpriseOpsAffiliate').body).toEqual({ enterpriseName: HY, creditCode: '91320000000000000X', relation: 'AFFILIATED_MILL', basis: 'EQUITY', note: '持股 60%' })
  })

  it('别人登记的待复核成员：可以通过、不通过，不能撤回', async () => {
    enterpriseOpsMockSeeds.pendingAffiliation(false)
    await open()
    const up = await toTab('up')
    await click(linkOf('东岳钢铁集团有限公司', up))
    const buyer = dialog('东岳钢铁集团有限公司')
    expect(rows(buyer).at(-1)).toEqual([HY, '关联贸易公司', '下游（名录标注“关联企业”）', '待复核 通过 不通过'])
    await click(linkOf('通过', buyer))
    await click(button('复核通过', messageBox()!))
    expect(last('confirmEnterpriseOpsAffiliation').path).toEqual({ memberId: 'M1' })
    await vi.waitFor(() => expect(rows(dialog('东岳钢铁集团有限公司')).at(-1)).toEqual([HY, '关联贸易公司', '下游（名录标注“关联企业”）', '已生效 解除']))
    expect(text(dialog('东岳钢铁集团有限公司').querySelector('.sec-title'))).toContain('集团归并的关联企业（4 家）')
    expect(rows(up)[0][2]).toBe('4 家')
  })

  it('别人登记的待复核成员：不通过要写依据', async () => {
    enterpriseOpsMockSeeds.pendingAffiliation(false)
    await open()
    const up = await toTab('up')
    await click(linkOf('东岳钢铁集团有限公司', up))
    await click(linkOf('不通过', dialog('东岳钢铁集团有限公司')))
    await typeReason('材料不全')
    await click(button('复核不通过', opDialog()))
    expect(last('rejectEnterpriseOpsAffiliation')).toMatchObject({ path: { memberId: 'M1' }, body: { reason: '材料不全' } })
    expect(rows(dialog('东岳钢铁集团有限公司'))).toHaveLength(3)
  })

  it('不知道是谁登记的（那家企业的操作面板取不到）：复核和撤回都给出来，由后端来拒', async () => {
    enterpriseOpsMockSeeds.pendingAffiliation(false)
    fault = { code: 5001, operationId: 'getEnterpriseOpsPanel' }
    await open()
    const up = await toTab('up')
    await click(linkOf('东岳钢铁集团有限公司', up))
    expect(rows(dialog('东岳钢铁集团有限公司')).at(-1)![3]).toBe('待复核 通过 不通过 撤回')
    /* 悄悄取的，取不到不打扰人 */
    expect(errors).toEqual([])
  })

  it('购买主体的详情取不到：说明并给“重新加载”', async () => {
    await open()
    const up = await toTab('up')
    fault = { code: 5002, operationId: 'getAdminBuyer' }
    await click(linkOf('东岳钢铁集团有限公司', up))
    const dlg = dialog('东岳钢铁集团有限公司')
    expect(text(dlg.querySelector('.buyer-body'))).toBe('购买主体的详情没有取到，请稍后重试。重新加载')
    fault = null
    await click(button('重新加载', dlg))
    expect(rows(dialog('东岳钢铁集团有限公司'))).toHaveLength(3)
  })
})

describe('企业管理：待审核', () => {
  it('审核类型的切换、列表、表下说明照原型；只有准入审核有接口，别的三种个数写“—”', async () => {
    await open()
    expect(last('listAdminAdmissions').query).toEqual({ status: 'PENDING', pageSize: 100 })
    const audit = await toTab('audit')
    expect(all('.el-radio-button', audit).map((b) => text(b))).toEqual(['全部（4）', '准入审核（4）', '身份类型认定（—）', '画像审核（—）', '上架审核（—）'])
    expect(headers(audit)).toEqual(['审核类型', '企业', '身份', '申请内容', '入驻来源', '提交时间', '等待时长', '操作'])
    expect(rows(audit)).toEqual([
      ['准入审核', '潍坊兴盛金属材料有限公司', '下游', '申请开通数据板块；主营建筑钢材；另申报配套辅材', '自主注册', '2026-11-24 09:30', '4 小时', '审核'],
      ['准入审核', '南京鼎力实业有限公司', '下游', '申请开通数据板块；主营配套辅材；另申报五金工具', '自主注册', '2026-11-23 09:30', '28 小时', '审核'],
      ['准入审核', '南京广源金属材料有限公司', '下游', '申请开通数据板块；主营水泥；另申报砂石', '自主注册', '2026-11-22 09:30', '52 小时', '审核'],
      ['准入审核', '成都裕丰实业有限公司', '下游', '申请开通数据板块；主营中厚板；加工企业', '自主注册', '2026-11-21 09:30', '76 小时', '审核'],
    ])
    /* 等了超过 24 小时的标红 */
    expect(all<HTMLElement>('.el-table__row td:nth-child(7) span', audit).map((s) => s.style.color)).toEqual(['', 'rgb(229, 72, 77)', 'rgb(229, 72, 77)', 'rgb(229, 72, 77)'])
    expect(text(audit.querySelector('.tbl-foot'))).toBe(
      '审核时限：准入与身份认定 1 个工作日，画像与上架 2 个工作日。审核结论与意见全部留痕，并通知企业；厂家带动、一级代理带动来源的企业，准入结果不单独通知邀请它的厂家或代理：对方确认带动关系前，厂家看到的邀请状态一律是“已发送”。',
    )
  })

  it.each([
    ['身份类型认定', '身份类型认定的审核还没有接口（还没有任务认领，见 T-M1-19 的汇报）。认定为生产厂家的，购买资格在“厂家资格审核”里办。'],
    ['画像审核', '画像审核还没有接口，等“上架、画像与经营大类”（T-M1-11）。'],
    ['上架审核', '上架审核和匿名编号还没有接口，等“上架、画像与经营大类”（T-M1-11）。'],
  ])('选“%s”：表是空的，说明等什么', async (kind, note) => {
    await open()
    const audit = await toTab('audit')
    await click(all('.el-radio-button__original-radio', audit)[['准入审核', '身份类型认定', '画像审核', '上架审核'].indexOf(kind) + 1])
    expect(rows(audit)).toHaveLength(0)
    expect(emptyText(audit)).toBe(note)
    /* 选回准入审核：四份都在 */
    await click(all('.el-radio-button__original-radio', audit)[1])
    expect(rows(audit)).toHaveLength(4)
  })

  it('准入审核弹窗：申请信息、核对项、审核意见照原型；核对项全勾上才能通过；通过以后各处的个数少一份', async () => {
    await open()
    const audit = await toTab('audit')
    const reloads = count('listAdminEnterprises')
    await click(button('审核', all('.el-table__row', audit)[0]))
    const dlg = dialog('准入审核 · 潍坊兴盛金属材料有限公司')
    expect(last('getAdminAdmission').path).toEqual({ applicationId: '7400000000000000001' })
    expect(descriptionsOf(dlg)).toEqual({
      企业: '潍坊兴盛金属材料有限公司',
      板块身份: '下游',
      提交时间: '2026-11-24 09:30',
      货袋子企业认证: '已认证',
      申请内容: '申请开通数据板块；主营建筑钢材；另申报配套辅材',
    })
    expect(text(dlg.querySelector('.sec-title'))).toBe('准入核对项')
    expect(all('.el-checkbox', dlg).map((c) => text(c))).toEqual(['企业主体认证有效，经营范围含钢材销售', '已签署《数据授权协议》《板块服务协议》', '企业管理员已实名并完成二次验证绑定', '不在平台风险名单内'])
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['审核意见'])
    expect(dlg.querySelector('textarea')!.placeholder).toBe('通过可不填；驳回须填写原因，将通知企业')
    expect(all<HTMLButtonElement>('.el-dialog__footer button', dlg).map((b) => [text(b), b.disabled])).toEqual([
      ['取消', false],
      ['驳回', true],
      ['审核通过', true],
    ])

    const boxes = all('.el-checkbox__original', dlg)
    for (const box of boxes.slice(0, 3)) await click(box)
    expect(button('审核通过', dlg).disabled).toBe(true)
    await click(boxes[3])
    expect(button('审核通过', dlg).disabled).toBe(false)
    await click(button('审核通过', dlg))
    /* 核对项是给审核人自己核对用的，不传给后端；意见没写就不带 */
    expect(last('reviewAdminAdmission')).toMatchObject({ path: { applicationId: '7400000000000000001' }, body: { conclusion: 'APPROVE' } })
    expect(messages()).toEqual(['准入审核已通过：潍坊兴盛金属材料有限公司'])
    expect(openTitles()).toEqual([])

    expect(rows(audit)).toHaveLength(3)
    expect(all('.el-radio-button', audit).slice(0, 2).map((b) => text(b))).toEqual(['全部（3）', '准入审核（3）'])
    expect(text(button('待审核（3）'))).toBe('待审核（3）')
    expect(statCards()[4]).toEqual({ label: '待审核', value: '3项', foot: '准入 3身份 —画像 —上架 —' })
    expect(text(document.querySelector('#tab-audit'))).toBe('待审核 3')
    /* 通过的企业进了板块：下游企业的列表重新取一次 */
    expect(count('listAdminEnterprises')).toBe(reloads + 1)
  })

  it('通过时写了意见就带上', async () => {
    await open()
    const audit = await toTab('audit')
    await click(button('审核', all('.el-table__row', audit)[0]))
    const dlg = dialog('准入审核 · 潍坊兴盛金属材料有限公司')
    for (const box of all('.el-checkbox__original', dlg)) await click(box)
    await type(dlg.querySelector('textarea')!, ' 材料齐全 ')
    await click(button('审核通过', dlg))
    expect(last('reviewAdminAdmission').body).toEqual({ conclusion: 'APPROVE', note: '材料齐全' })
  })

  it('驳回：必须写意见；对后端是“退回补充”，意见就是说明', async () => {
    await open()
    const audit = await toTab('audit')
    await click(button('审核', all('.el-table__row', audit)[1]))
    const dlg = dialog('准入审核 · 南京鼎力实业有限公司')
    /* 只经营非钢材的：第一条核对项不写“钢材销售” */
    expect(text(all('.el-checkbox', dlg)[0])).toBe('企业主体认证有效，经营范围含所申报大类的销售')
    expect(button('驳回', dlg).disabled).toBe(true)
    await type(dlg.querySelector('textarea')!, '   ')
    expect(button('驳回', dlg).disabled).toBe(true)
    await type(dlg.querySelector('textarea')!, '请说明五金工具的具体品类')
    await click(button('驳回', dlg))
    expect(last('reviewAdminAdmission')).toMatchObject({
      path: { applicationId: '7400000000000000002' },
      body: { conclusion: 'RETURN', supplementItems: ['OTHER'], note: '请说明五金工具的具体品类' },
    })
    expect(messages()).toEqual(['已驳回并通知企业：南京鼎力实业有限公司'])
    expect(rows(audit).map((r) => r[1])).not.toContain('南京鼎力实业有限公司')
  })

  it('意见太长：提醒，不发请求', async () => {
    await open()
    const audit = await toTab('audit')
    await click(button('审核', all('.el-table__row', audit)[0]))
    const dlg = dialog('准入审核 · 潍坊兴盛金属材料有限公司')
    await type(dlg.querySelector('textarea')!, '长'.repeat(501))
    await click(button('驳回', dlg))
    expect(messages()).toEqual(['审核意见最长 500 个字符'])
    expect(count('reviewAdminAdmission')).toBe(0)
  })

  it('申报的大类都不在受理范围内、协议也没确认：不能通过，写明原因，登记意向到另一页办', async () => {
    await open()
    const audit = await toTab('audit')
    await click(button('审核', all('.el-table__row', audit)[2]))
    const dlg = dialog('准入审核 · 南京广源金属材料有限公司')
    const tip = dlg.querySelector('.tip-box.orange')!
    expect(text(tip)).toBe('现在不能通过：申报的经营大类都不在受理范围内；没有确认现行的《数据授权协议》。这份申请只能登记意向（暂不接入）或驳回。登记意向在非钢材下游准入与申报核对 › 里办。')
    expect(tip.querySelector('a')!.getAttribute('href')).toBe('/admin/ns-downstream')
    for (const box of all('.el-checkbox__original', dlg)) await click(box)
    expect(button('审核通过', dlg).disabled).toBe(true)
  })

  it('加工企业：不能通过，只能暂缓或驳回', async () => {
    await open()
    const audit = await toTab('audit')
    await click(button('审核', all('.el-table__row', audit)[3]))
    const dlg = dialog('准入审核 · 成都裕丰实业有限公司')
    expect(text(dlg.querySelector('.tip-box.orange'))).toBe(
      '现在不能通过：这类企业（加工企业、终端用户）本版没有纳入接入范围。这份申请只能暂缓（等业务方确定是否纳入）或驳回。暂缓在非钢材下游准入与申报核对 › 里办。',
    )
    expect(button('审核通过', dlg).disabled).toBe(true)
  })

  it('厂家带动来的申请：多一条“入驻来源已记录”的核对项和一段提示；重新提交的写明是第几次', async () => {
    await open()
    /* 示例数据里的申请都是自主注册的：拿 mock 的详情改成厂家带动、第 2 次提交 */
    const base = await getAdminAdmission({ applicationId: '7400000000000000001' })
    override = (req) => (req.operationId === 'getAdminAdmission' ? { ...base, source: 'MILL_REFERRAL', submitCount: 2 } : undefined)

    const audit = await toTab('audit')
    await click(button('审核', all('.el-table__row', audit)[0]))
    const dlg = dialog('准入审核 · 潍坊兴盛金属材料有限公司')
    expect(descriptionsOf(dlg)['提交时间']).toBe('2026-11-24 09:30（第 2 次提交）')
    expect(all('.el-checkbox', dlg).map((c) => text(c)).at(-1)).toBe('入驻来源已记录：厂家带动。带动关系不在准入时认定，由该企业的企业管理员自行确认')
    expect(text(dlg.querySelector('.tip-box'))).toBe(
      '准入审核标准不因来源不同而放宽。平台运营不能代企业确认带动关系；企业管理员确认之前，邀请它的厂家看到的状态一律是“已发送”，不会得知它是否已入驻、是否通过准入。确认并接入后，考核期内 2 个周期达标才计为有效带动户。',
    )
    /* 五条都勾上才能通过 */
    const boxes = all('.el-checkbox__original', dlg)
    expect(boxes).toHaveLength(5)
    for (const box of boxes.slice(0, 4)) await click(box)
    expect(button('审核通过', dlg).disabled).toBe(true)
    await click(boxes[4])
    expect(button('审核通过', dlg).disabled).toBe(false)
  })

  it('别人已经审过了（不在待审核）：说明，不能再下结论', async () => {
    await open()
    const audit = await toTab('audit')
    const base = await getAdminAdmission({ applicationId: '7400000000000000001' })
    override = (req) => (req.operationId === 'getAdminAdmission' ? { ...base, status: 'APPROVED', allowedConclusions: [], approveBlockers: [] } : undefined)
    await click(button('审核', all('.el-table__row', audit)[0]))
    const dlg = dialog('准入审核 · 潍坊兴盛金属材料有限公司')
    expect(text(dlg.querySelector('.tip-box.orange'))).toBe('这份申请已经不在待审核，不能再下结论。请关闭后刷新列表。')
    expect(all<HTMLInputElement>('.el-checkbox__original', dlg).every((c) => c.disabled)).toBe(true)
    expect(dlg.querySelector('textarea')!.disabled).toBe(true)
    expect(button('驳回', dlg).disabled).toBe(true)
    expect(button('审核通过', dlg).disabled).toBe(true)
  })

  it('审核失败：弹窗留着，错误交给统一处理；申请的详情取不到：说明并给“重新加载”', async () => {
    await open()
    const audit = await toTab('audit')
    await click(button('审核', all('.el-table__row', audit)[0]))
    const dlg = dialog('准入审核 · 潍坊兴盛金属材料有限公司')
    await type(dlg.querySelector('textarea')!, '材料不全')
    fault = { code: 5001, operationId: 'reviewAdminAdmission' }
    await click(button('驳回', dlg))
    expect(errors.map((e) => e.code)).toEqual([5001])
    expect(openTitles()).toEqual(['准入审核 · 潍坊兴盛金属材料有限公司'])
    expect(rows(audit)).toHaveLength(4)
    await click(button('取消', dlg))

    fault = { code: 5002, operationId: 'getAdminAdmission' }
    await click(button('审核', all('.el-table__row', audit)[1]))
    const second = dialog('准入审核 · 南京鼎力实业有限公司')
    expect(text(second.querySelector('.admission-body'))).toBe('申请的详情没有取到，请稍后重试。重新加载')
    fault = null
    await click(button('重新加载', second))
    expect(descriptionsOf(dialog('准入审核 · 南京鼎力实业有限公司'))['企业']).toBe('南京鼎力实业有限公司')
  })

  it('没有待审核的：按钮和指标卡是 0，页签上没有角标，表里说明', async () => {
    override = (req) => (req.operationId === 'listAdminAdmissions' ? { items: [] } : undefined)
    await open()
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['导出企业清单', '待审核（0）'])
    expect(statCards()[4]).toEqual({ label: '待审核', value: '0项', foot: '准入 0身份 —画像 —上架 —' })
    expect(document.querySelector('#tab-audit .el-badge__content')).toBeNull()
    const audit = await toTab('audit')
    expect(emptyText(audit)).toBe('当前没有待审核事项')
  })

  it('待审核的取不到：个数写“—”，表里说明并给“重新加载”', async () => {
    fault = { code: 5002, operationId: 'listAdminAdmissions' }
    await open()
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['导出企业清单', '待审核（—）'])
    expect(statCards()[4]).toEqual({ label: '待审核', value: '—项', foot: '准入 —身份 —画像 —上架 —' })
    const audit = await toTab('audit')
    expect(emptyText(audit)).toBe('待审核的申请没有取到，请稍后重试。重新加载')
    fault = null
    await click(button('重新加载', audit))
    expect(rows(audit)).toHaveLength(4)
    expect(statCards()[4].value).toBe('4项')
  })

  it('待审核的很多：一次取 100 份、最多取 5 次，没取完时个数带“+”，指标卡不写不准的数', async () => {
    const one = (i: number): Record<string, unknown> => ({
      applicationId: String(7500000000000000000n + BigInt(i)),
      enterpriseId: `E4${i}`,
      enterpriseName: `测试申请企业 ${i}`,
      status: 'PENDING',
      businessForm: 'TRADER',
      nonSteelOnly: false,
      categories: [{ categoryCode: 'CONSTRUCTION_STEEL', name: '建筑钢材', steel: true, accepted: true, main: true }],
      source: 'SELF_REGISTERED',
      submittedAt: '2026-11-24T09:30:00+08:00',
      submitCount: 1,
    })
    override = (req) => {
      if (req.operationId !== 'listAdminAdmissions') return undefined
      const from = Number((req.query as Record<string, unknown> | undefined)?.cursor ?? 0)
      return { items: Array.from({ length: 100 }, (_, i) => one(from + i)), nextCursor: String(from + 100) }
    }
    await open()
    expect(calls.filter((c) => c.id === 'listAdminAdmissions').map((c) => c.query.cursor)).toEqual([undefined, '100', '200', '300', '400'])
    expect(text(button('待审核（500+）'))).toBe('待审核（500+）')
    expect(statCards()[4]).toEqual({ label: '待审核', value: '—项', foot: '准入 500+身份 —画像 —上架 —' })
    const audit = await toTab('audit')
    expect(all('.el-radio-button', audit).slice(0, 2).map((b) => text(b))).toEqual(['全部（500+）', '准入审核（500+）'])
    expect(text(audit.querySelector('.tbl-foot'))).toContain('待审核的申请很多，这里只列出最早取到的 500 份，处理完再刷新。')
  })
})

describe('企业管理：加载中、出错', () => {
  it('加载中：数据没回来以前列表显示加载中，不显示“没有符合条件的企业”', async () => {
    delay = 150
    await open(['OP_OPERATOR'], '/admin/enterprises', false)
    await settle(3)
    const dn = pane('dn')
    expect(dn.querySelector('.el-loading-mask')).not.toBeNull()
    expect(emptyText(dn)).toBe('')
    /* 待审核的个数还不知道：写“—”，不写 0 */
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['导出企业清单', '待审核（—）'])
    expect(statCards()[4]).toEqual({ label: '待审核', value: '—项', foot: '准入 —身份 —画像 —上架 —' })
    await sleep(500)
    await settle()
    expect(dn.querySelector('.el-loading-mask')).toBeNull()
    expect(rows(dn)).toHaveLength(10)
    expect(statCards()[4].value).toBe('4项')
  })

  it('下游企业列表取不到：说明并给“重新加载”，重新加载以后恢复', async () => {
    fault = { code: 5002, operationId: 'listAdminEnterprises' }
    await open()
    const dn = pane('dn')
    expect(emptyText(dn)).toBe('企业列表没有取到，请稍后重试。重新加载')
    expect(errors.map((e) => e.code)).toEqual([5002])
    fault = null
    await click(button('重新加载', dn))
    expect(rows(dn)).toHaveLength(10)
  })

  it('“加载更多”失败：已经列出的留着，还可以再点', async () => {
    await open()
    const dn = pane('dn')
    fault = { code: 5002, operationId: 'listAdminEnterprises' }
    await click(button('加载更多', dn))
    expect(rows(dn)).toHaveLength(10)
    fault = null
    await click(button('加载更多', dn))
    expect(rows(dn)).toHaveLength(20)
  })
})
