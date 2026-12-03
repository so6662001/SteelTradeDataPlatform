/* PG-D08 名称可见性设置：页面的各个区块、全部操作和弹窗，SM-05 各个状态下给不给入口，
 * 只读角色、没有权限的角色，以及加载中、出错、后端拒绝几种情况。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路），mock 的示例数据是原型页面上的那些（已经实名上架的示例经销企业）。 */
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElCascader, ElCheckbox, ElConfigProvider, ElDialog, ElMessage, ElRadioGroup, ElSelect } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import type { ListingChangePage, ListingMine, ListingProfileInput, ListingTargetOptionPage } from '@/api/sdp-downstream-api'
import type { RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetListingMock } from '@/mock/handlers/listing'
import { writeMockSession } from '@/mock/session-state'
import type { MockFault } from '@/mock/settings'
import { callMock, createMockTransport } from '@/mock/transport'
import { type ApiError, type InterceptedRequest, setApiErrorHandler, setRequestInterceptor } from '@/request'
import Visibility from '@/views/downstream/visibility.vue'
import { WAITING, WAITING_NOTE } from '@/views/downstream/visibility/text'
import { makeApp, resetApp, sessionOf, type TestApp } from '../helpers/app'

/** 测试会话里的企业名称（tests/helpers/app.ts） */
const ORG = '测试贸易有限公司'
const ANON = '华东·建材·*****'

/** 发出去的请求：操作标识、查询参数、请求体 */
const calls: { id: string; query: Record<string, unknown>; body: unknown }[] = []
/** 请求层交给统一错误处理的错误（应用里是在这里弹提示的） */
const errors: ApiError[] = []
let fault: MockFault | null = null
let delay = 0
/** 给了就由它先回：返回 Response 原样用，返回别的当成成功的数据；返回 undefined 的交给 mock */
let override: ((req: InterceptedRequest) => unknown) | null = null
let wrapper: VueWrapper | null = null
let app: TestApp

function ok(data: unknown): Response {
  return new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-test', data }), { status: 200 })
}

/** 后端拒绝时的返回 */
function refused(code: number, message: string, status = 409): Response {
  return new Response(JSON.stringify({ code, message, requestId: 'req-test', data: null }), { status })
}

beforeEach(() => {
  resetListingMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
  calls.length = 0
  errors.length = 0
  fault = null
  delay = 0
  override = null
  const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => fault, delay: () => delay })
  setRequestInterceptor((req) => {
    calls.push({ id: req.operationId ?? '', query: { ...(req.query as Record<string, unknown> | undefined) }, body: req.body })
    const mine = override?.(req)
    if (mine === undefined) return transport(req)!
    return Promise.resolve(mine instanceof Response ? mine : ok(mine))
  })
  setApiErrorHandler((err) => void errors.push(err))
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  ElMessage.closeAll()
  setRequestInterceptor(null)
  setApiErrorHandler(null)
  resetApp()
  window.sessionStorage.clear()
})

async function settle(times = 8): Promise<void> {
  for (let i = 0; i < times; i++) {
    await flushPromises()
    await nextTick()
    await new Promise((r) => setTimeout(r, 0))
  }
}

async function open(roles: RoleCode[] = ['DN_ADMIN'], wait = true): Promise<VueWrapper> {
  app = await makeApp(sessionOf('downstream', { roles }), '/downstream/visibility')
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(Visibility)) })
  wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  if (wait) await settle()
  return wrapper
}

const text = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim()
const all = <T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T[] => Array.from(root.querySelectorAll<T>(selector))
const has = (selector: string, root: ParentNode = document.body): boolean => root.querySelector(selector) !== null

function block(name: string): HTMLElement {
  const found = document.body.querySelector<HTMLElement>(`[data-block="${name}"]`)
  if (!found) throw new Error(`页面上没有“${name}”这一块`)
  return found
}

function role(name: string, root: ParentNode = document.body): HTMLElement {
  const found = root.querySelector<HTMLElement>(`[data-role="${name}"]`)
  if (!found) throw new Error(`没有找到 data-role="${name}"`)
  return found
}
const hasRole = (name: string, root: ParentNode = document.body): boolean => has(`[data-role="${name}"]`, root)

function button(label: string, root: ParentNode = document.body): HTMLButtonElement {
  const found = all('button', root).filter((b) => text(b) === label)
  if (!found.length) throw new Error(`没有找到按钮“${label}”`)
  return found[found.length - 1] as HTMLButtonElement
}
const hasButton = (label: string, root: ParentNode = document.body): boolean => all('button', root).some((b) => text(b) === label)
const headButtons = (): string[] => all('.stp-page-head .actions button').map(text)
const headButton = (label: string): HTMLButtonElement => button(label, document.body.querySelector('.stp-page-head .actions')!)

async function click(el: Element): Promise<void> {
  await new DOMWrapper(el).trigger('click')
  await settle()
}

const card = (mode: string): HTMLElement => block('mode').querySelector<HTMLElement>(`[data-mode="${mode}"]`)!
const cardOn = (): string[] => all('.option-card.on', block('mode')).map((c) => c.dataset.mode ?? '')
const tagsOf = (el: Element): string[] => all('.el-tag', el).map(text)
const pickBar = (): HTMLElement => role('pick-bar')
const statusLine = (): string[] => all(':scope > span', block('status')).map(text)
const changeRows = (): string[][] => all('.el-table__body tr.el-table__row', block('changes')).map((tr) => all('td', tr).map(text))
const formLabels = (): string[] => all('.el-form-item__label', block('profile')).map(text)
const preview = (): Record<string, string> => {
  const out: Record<string, string> = {}
  for (const dt of all('.dir-card dt', block('preview'))) out[text(dt)] = text(dt.nextElementSibling)
  return out
}

/* 弹窗关掉以后它的外层还留在页面上（jsdom 里收起的动画不会走完），所以开没开看组件的状态，再按标题找到它 */
const openTitles = (): string[] =>
  wrapper!
    .findAllComponents(ElDialog)
    .filter((d) => d.props('modelValue'))
    .map((d) => String(d.props('title')))

function dialog(): HTMLElement {
  const title = openTitles().at(-1)
  const found = all('.el-dialog').filter((d) => text(d.querySelector('.el-dialog__title')) === title)
  if (title === undefined || !found.length) throw new Error('没有开着的弹窗')
  return found[found.length - 1]
}
const descriptions = (root: ParentNode): string[] => all('.el-descriptions__label', root).map((l) => `${text(l)}：${text(l.nextElementSibling)}`)
const tableRows = (root: ParentNode): string[] => all('.plain-table tbody tr', root).map((tr) => all('td', tr).map(text).join(' | '))

/** 勾上弹窗里的一句话 */
async function tick(label: string): Promise<void> {
  const box = wrapper!.findAllComponents(ElCheckbox).find((c) => text(c.element) === label && dialog().contains(c.element))
  if (!box) throw new Error(`弹窗里没有“${label}”`)
  box.vm.$emit('update:modelValue', true)
  await settle(2)
}

/** 按 data-role 找到下拉，选一个值（多选的给整个数组） */
async function choose(dataRole: string, value: unknown): Promise<void> {
  const select = wrapper!.findAllComponents(ElSelect).find((s) => (s.element as HTMLElement).closest?.(`[data-role="${dataRole}"]`))
  if (!select) throw new Error(`没有找到下拉 ${dataRole}`)
  select.vm.$emit('update:modelValue', value)
  await settle()
}
const selectDisabled = (dataRole: string): boolean => {
  const select = wrapper!.findAllComponents(ElSelect).find((s) => (s.element as HTMLElement).closest?.(`[data-role="${dataRole}"]`))
  if (!select) throw new Error(`没有找到下拉 ${dataRole}`)
  return has('.el-select__wrapper.is-disabled', select.element)
}
const cascader = (): VueWrapper => wrapper!.findComponent(ElCascader) as unknown as VueWrapper
async function setLoc(value: string[]): Promise<void> {
  cascader().vm.$emit('update:modelValue', value)
  await settle()
}

const messages = (): string[] => all('.el-message').map((m) => text(m))
const callsOf = (id: string): (typeof calls)[number][] => calls.filter((c) => c.id === id)
const WRITES = ['applyDownstreamListing', 'changeDownstreamListingMode', 'confirmDownstreamListingProfile']
const writes = (): string[] => calls.filter((c) => WRITES.includes(c.id)).map((c) => c.id)

async function mock<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await callMock(mocks, operationId, req)
  return (res.body as { data: T }).data
}
const mineNow = (): Promise<ListingMine> => mock<ListingMine>('getDownstreamListing')

/** 示例经销企业现在的画像，原样再交一遍 */
async function profileInput(): Promise<ListingProfileInput> {
  const p = (await mineNow()).profile!
  return {
    cityCode: p.region.cityCode,
    categories: p.categories.map((c) => ({ categoryCode: c.categoryCode, main: c.main })),
    brandCodes: p.brands.map((b) => b.brandCode),
    steelScaleBand: p.steelScaleBand,
    nonSteelScaleBand: { lowerWan: p.nonSteelScaleBand!.lowerWan, upperWan: p.nonSteelScaleBand!.upperWan },
    coverage: p.coverage,
  }
}

/** 示例经销企业自己改为不上架（已下架） */
async function delisted(): Promise<void> {
  await mock('changeDownstreamListingMode', { body: { mode: 'NONE', acknowledged: true } })
}
/** 已下架以后又申请匿名上架（待审核） */
async function pending(): Promise<void> {
  const profile = await profileInput()
  await delisted()
  await mock('applyDownstreamListing', { body: { mode: 'ANONYMOUS', profile, acknowledged: true, confirmed: true } })
}
/** 还没有上架过（mock 里“还没有上架”那个示例的准备动作） */
function notListed(): void {
  mocks.get('getDownstreamListing')!.examples.find((e) => e.name === '还没有上架')!.before!()
}

describe('页面的区块（已上架的企业，企业管理员）', () => {
  it('页头的按钮、状态条、“名录对谁可见”；已上架没有状态说明；没有接口的家数写“—”并说明', async () => {
    await open()
    expect(headButtons()).toEqual(['上游视角预览', '确认并重新上架'])
    expect(headButton('确认并重新上架').disabled).toBe(true)
    expect(statusLine()).toEqual(['当前上架方式 实名上架', `匿名编号 ${ANON}`, '当前被 — 家厂家订阅（只显示家数，不显示厂家名称）', '画像最近确认 2026-03-17', '仅企业管理员可修改'])
    expect(has('.dot.ok', block('status'))).toBe(true)
    expect(hasRole('status-tag')).toBe(false)
    expect(role('subscribers').title).toBe(WAITING.subscribers)
    expect(text(block('who'))).toBe(
      '名录对谁可见：平台认证的生产厂家，包括非钢材品类的生产厂家。只做贸易的企业、资讯机构不能购买，看不到名录。厂家只能看到经营其自产大类的企业，也只能查看其自产大类的聚合数据：你申报的经营大类与某家厂家的资格大类有重合，它才能在名录里看到并选入你；你某个大类的数据，只进入“生产该大类、并且选了你”的厂家的聚合结果。购买方范围再有变化时，平台会提前通知你，你可以调整上架方式或退出。',
    )
    expect(has('[data-block="state"]')).toBe(false)
    expect(text(block('waiting'))).toBe(WAITING_NOTE)
  })

  it('上架方式：三种方式加“不上架”和二期的黑名单，文字照原型；现在的方式标“当前”并选中；没有改动时没有提示条', async () => {
    await open()
    const mode = block('mode')
    expect(text(mode.querySelector('.card-title'))).toBe('上架方式三种方式由企业自选，可随时切换')
    expect(all('.grid.c3 .option-card', mode).map((c) => text(c.querySelector('h4')))).toEqual(['实名上架当前', '匿名上架', '只对指定厂家可见'])
    expect(all('.grid.c3 .option-card p', mode).map(text)).toEqual([
      '名录中显示企业名称和画像，全部厂家可见、可订阅。',
      '名录中只显示编号和画像，不显示企业名称，全部厂家可订阅。',
      '只有白名单内的厂家能在名录中看到并订阅你（实名展示），其他厂家看不到。',
    ])
    expect(all('.grid.c3 .option-card li', mode).map(text)).toEqual([
      '便于厂家识别并优先选购，被订阅机会最多',
      '厂家知道你在它的数据池里，但看不到你的任何单家数据',
      '厂家只能按地区、经营大类、规模档等画像选购',
      '订阅后厂家的名单里也只显示编号',
      '适合只愿意把数据提供给合作厂家的企业',
      '白名单可随时增减',
    ])
    expect(text(card('REAL_NAME').querySelector('.eg'))).toBe(`名录中显示：${ORG}`)
    expect(text(card('ANONYMOUS').querySelector('.eg'))).toBe(`名录中显示：${ANON}`)
    expect(text(card('DESIGNATED').querySelector('.eg .mb8'))).toBe('选择可见的厂家（白名单，可多选；可选对象是全部具备资格的厂家，含非钢材品类的厂家）：')
    expect(selectDisabled('white')).toBe(true)
    expect(text(card('NONE'))).toBe('不上架是否保留待确认只上传，用于自身行业对标，不出现在名录中，厂家不能订阅。可获得的对标数据范围可能少于上架企业。')
    expect(text(card('BLACKLIST'))).toBe('对指定厂家不可见（黑名单）二期对除所选厂家以外的全部厂家可见。一期暂不提供；如需屏蔽个别厂家，可先使用“只对指定厂家可见”。')
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(hasRole('pick-bar')).toBe(false)
    /* 二期的黑名单点了没有反应 */
    await click(card('BLACKLIST'))
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(writes()).toEqual([])
  })

  it('企业画像：各项和现在的取值；经营大类的用途、不是数据范围的开关、什么时候生效三句话照原型；没有接口的写“—”', async () => {
    await open()
    const profile = block('profile')
    expect(text(profile.querySelector('.card-title > span'))).toBe('企业画像自主申报修改后需重新确认才对外生效')
    expect(all('.card-title button', profile).map((b) => `${text(b)}:${(b as HTMLButtonElement).disabled}`)).toEqual(['撤销修改:true', '确认并重新上架:true'])
    expect(formLabels()).toEqual(['所在地', '经营大类', '代理品牌', '规模档（钢材）', '规模档（非钢材）', '数据覆盖声明', '是否提供价格数据'])
    expect((cascader().element.querySelector('input') as HTMLInputElement).value).toBe('江苏 / 苏州市')
    expect(all('[data-role="cats"] .el-tag', profile).map(text)).toEqual(['建筑钢材', '热轧板卷', '配套辅材（非钢材）'])
    expect(text(role('main', profile).querySelector('.el-select__placeholder'))).toBe('建筑钢材')
    expect(all('[data-role="brands"] .el-tag', profile).map(text)).toEqual(['东岳', '金江'])
    expect(text(role('steel-band', profile).querySelector('.el-select__placeholder'))).toBe('年销量 50–100 万吨')
    expect(text(role('ns-band', profile).querySelector('.el-select__placeholder'))).toMatch(/^年销售额 /)
    expect(text(role('coverage', profile).querySelector('.el-select__placeholder'))).toBe('部分上传：仅主营大类、指定仓库')
    expect(all('.use-box > div', profile).map(text)).toEqual([
      '用途：生产这些大类的厂家，可以在企业名录里看到并选入你。厂家只看到与它的资格大类重合的那几项，看不到你经营的其他大类。',
      '不是数据范围的开关：你上传的数据里，属于订阅厂家资格大类的部分都会进入它的聚合，不看这里是否申报。不想提供某个大类的数据，请在 上传条件规则 里排除。',
      '生效：增加的大类确认后立即在名录中生效；去掉的大类自下一个数据池调整周期（—）起生效。平台会按月把申报与上传数据做内部核对，不一致时提醒你更正，不代你修改，也不向厂家展示核对结果。',
    ])
    expect(role('next-cycle', profile).title).toBe(WAITING.nextCycle)
    expect(text(role('cover-now', profile).parentElement)).toBe('让厂家知道你上传的是全部还是部分数据。应与 上传条件规则 一致：—')
    expect(role('cover-now', profile).title).toBe(WAITING.uploadRule)
    /* 是否提供价格数据：后端现在不返回，写“—”，不显示“提供”也不显示“不提供” */
    expect(text(role('price', profile).querySelector('.el-form-item__content'))).toBe('—随“价格与金额上传”开关确定，去上传设置。名录只显示是否提供，不显示任何价格')
    expect(tagsOf(role('price', profile))).toEqual([])
    expect(all('a', profile).map((a) => `${text(a)}→${a.getAttribute('href')}`)).toEqual(['上传条件规则→/downstream/upload-rules', '上传条件规则→/downstream/upload-rules', '去上传设置→/downstream/upload-settings'])
    expect(hasRole('profile-dirty')).toBe(false)
    expect(hasRole('retiring')).toBe(false)
    expect(hasRole('stale-band')).toBe(false)
  })

  it('厂家在名录中看到的你：实名卡片上是企业名称和画像；平台评定的三项和价格数据没有接口，写“—”；六项看不到的照原型', async () => {
    await open()
    const p = block('preview')
    expect(tagsOf(p.querySelector('.card-title')!)).toEqual(['与当前生效内容一致'])
    expect(has('.viewer', p)).toBe(false)
    expect(text(p.querySelector('.dir-card .nm'))).toBe(`${ORG}实名`)
    expect(tagsOf(p.querySelector('.dir-card .tags')!)).toEqual(['江苏 · 苏州市', '建筑钢材 · 主营', '热轧板卷', '配套辅材', '质量评级 —', '活跃等级 —'])
    const dl = preview()
    expect(Object.keys(dl)).toEqual(['所在省市', '经营大类', '规模档（钢材）', '规模档（非钢材）', '数据覆盖声明', '价格数据', '接入时长', '数据质量评级', '近 3 个月活跃等级'])
    expect(dl['所在省市']).toBe('江苏 · 苏州市自主申报')
    expect(dl['经营大类']).toBe('建筑钢材、热轧板卷、配套辅材自主申报；每家厂家只看到与它的资格大类重合的部分')
    expect(dl['规模档（钢材）']).toBe('年销量 50–100 万吨自主申报')
    expect(dl['数据覆盖声明']).toBe('部分上传：仅主营大类、指定仓库自主申报')
    expect(dl['价格数据']).toBe('—企业确认')
    expect(dl['接入时长']).toBe('—平台记录')
    expect(dl['数据质量评级']).toBe('—平台评定')
    expect(dl['近 3 个月活跃等级']).toBe('—平台评定，只分 活跃 / 一般 / 停更')
    expect(text(p.querySelector('.dir-card .foot'))).toBe('厂家按名额订阅，订阅后只能看到包含你在内的聚合数据加入购物清单')
    expect((p.querySelector('.dir-card .foot button') as HTMLButtonElement).disabled).toBe(true)
    expect(text(p.querySelector('.tip-box.red b'))).toBe('无论哪种上架方式，厂家都看不到：')
    expect(all('.cant span', p).map(text)).toEqual(['单家销量', '单家库存', '单家价格与金额', '上传的条数与数据量', '客户信息（平台本就不采集）', '上传粒度'])
    expect(text(p.querySelector('.tip-box.red')!.nextElementSibling)).toBe('想看厂家订阅后看到的聚合数据长什么样，可以打开 上游视角预览。')
  })

  it('变更记录：五列，新的在前；时间按北京时间，平台做的操作人写“平台”，还没有生效时间的写“—”', async () => {
    await open()
    const c = block('changes')
    expect(text(c.querySelector('.card-title'))).toBe('画像与上架方式变更记录每次变更写入审计日志')
    expect(all('.el-table__header th', c).map(text)).toEqual(['时间', '类型', '变更内容', '对厂家生效', '操作人'])
    const rows = changeRows()
    expect(rows).toHaveLength(7)
    expect(rows[0]).toEqual(['2026-03-18 02:00', '企业画像', '平台迁移：原“主营大类”迁移为可多选的“经营大类”（建筑钢材、热轧板卷、配套辅材），主营标为建筑钢材；已请企业确认', '2026-03-18 02:00 起', '平台'])
    expect(rows[5]).toEqual(['2025-09-26 08:40', '上架方式', '首次上架：实名上架', '2025-09-26 00:00 起', '陈海峰（企业管理员）'])
    expect(rows[6].slice(3)).toEqual(['—', '陈海峰（企业管理员）'])
    expect(hasRole('changes-more')).toBe(false)
  })

  it('打开页面发的请求：上架情况、可选项、省、现在这个省的市、可选的厂家、变更记录各一次，没有写操作', async () => {
    await open()
    const province = (await mineNow()).profile!.region.provinceCode
    expect(calls.map((c) => c.id).sort()).toEqual(['getDownstreamListing', 'getDownstreamListingOptions', 'listDownstreamListingChanges', 'listDownstreamListingRegions', 'listDownstreamListingRegions', 'listDownstreamListingTargetOptions'])
    expect(callsOf('listDownstreamListingRegions').map((c) => c.query.provinceCode)).toEqual([undefined, province])
    expect(callsOf('listDownstreamListingTargetOptions')[0].query).toEqual({ cursor: undefined, pageSize: 100 })
    expect(callsOf('listDownstreamListingChanges')[0].query).toEqual({ cursor: undefined, pageSize: 20 })
    expect(errors).toEqual([])
  })

  it('“上游视角预览”到数据使用透明账本', async () => {
    await open()
    await click(headButton('上游视角预览'))
    await vi.waitFor(() => expect(app.router.currentRoute.value.path).toBe('/downstream/ledger'))
    expect(block('preview').querySelector('.tip-box.red')!.nextElementSibling!.querySelector('a')!.getAttribute('href')).toBe('/downstream/ledger')
  })
})

describe('换上架方式（已上架）', () => {
  it('点另一种方式只是选中，不发请求：出现提示条，预览标“尚未生效”；“取消”回到原来的', async () => {
    await open()
    await click(card('ANONYMOUS'))
    expect(cardOn()).toEqual(['ANONYMOUS'])
    expect(tagsOf(card('REAL_NAME').querySelector('h4')!)).toEqual(['当前'])
    expect(text(pickBar().querySelector('span'))).toBe('已选择 匿名上架，尚未生效。切换需要确认影响。')
    expect(all('button', pickBar()).map(text)).toEqual(['取消', '确认切换'])
    expect(tagsOf(block('preview').querySelector('.card-title')!)).toEqual(['预览 · 尚未生效'])
    expect(text(block('preview').querySelector('.dir-card .nm'))).toBe(`${ANON}匿名上架`)
    expect(writes()).toEqual([])
    await click(button('取消', pickBar()))
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(hasRole('pick-bar')).toBe(false)
    expect(tagsOf(block('preview').querySelector('.card-title')!)).toEqual(['与当前生效内容一致'])
  })

  it('实名改匿名：弹窗列出当前方式、切换为、什么时候生效和影响，勾选以后才能确认；确认后立即生效，变更记录多一条', async () => {
    await open()
    await click(card('ANONYMOUS'))
    await click(button('确认切换', pickBar()))
    expect(openTitles()).toEqual(['确认切换上架方式'])
    const dlg = dialog()
    expect(descriptions(dlg)).toEqual(['当前方式：实名上架', '切换为：匿名上架', '名录展示：确认后立即生效', '已订阅你的厂家：下一周期（—）起，其“数据来源企业名单”中的展示随之变化'])
    expect(all('[data-role="impacts"] > *', dlg).map(text)).toEqual([
      '切换的影响',
      `1. 匿名后，厂家在名录和它的“数据来源企业名单”中都看不到企业名称，只看到编号“${ANON}”和画像。`,
      '2. 对已订阅你的厂家，下一周期（—）起名单中的展示由企业名称改为编号；此前已经看到过名称的厂家，平台无法让其不知情。',
      '3. 实名、匿名、只对指定厂家可见三种方式享有的行业对标权益相同。',
    ])
    expect(text(dlg.querySelector('.tip-box.green'))).toBe(
      '不变的是：无论哪种方式，厂家都只能看到聚合数据，看不到你的销量、库存和价格；你这里也只显示订阅的厂家家数。与你有带动关系的厂家另外能看到接入状态和各达标周期的结果，与这里的选择无关；你匿名上架时，平台不向它显示匿名编号与协议户身份的对应。带动厂家能看到什么 ›',
    )
    expect(dlg.querySelector('.tip-box.green a')!.getAttribute('href')).toBe('/downstream/mill-relations')
    expect(text(role('waiting', dlg))).toBe('写“—”的地方是被订阅的厂家家数和下一周期的日期，现在没有接口。')
    expect(all('.el-dialog__footer button', dlg).map(text)).toEqual(['取消', '确认切换'])
    expect(button('确认切换', dlg).disabled).toBe(true)
    await tick('我已了解以上影响')
    expect(button('确认切换', dlg).disabled).toBe(false)
    await click(button('确认切换', dlg))

    expect(callsOf('changeDownstreamListingMode').map((c) => c.body)).toEqual([{ mode: 'ANONYMOUS', acknowledged: true }])
    expect(openTitles()).toEqual([])
    expect(messages()).toEqual(['上架方式已切换为“匿名上架”'])
    expect(statusLine()[0]).toBe('当前上架方式 匿名上架')
    expect(tagsOf(card('ANONYMOUS').querySelector('h4')!)).toEqual(['当前'])
    expect(tagsOf(card('REAL_NAME').querySelector('h4')!)).toEqual([])
    expect(hasRole('pick-bar')).toBe(false)
    expect(tagsOf(block('preview').querySelector('.card-title')!)).toEqual(['与当前生效内容一致'])
    expect(changeRows()).toHaveLength(8)
    expect(changeRows()[0]).toEqual(['2026-11-24 14:30', '上架方式', '实名上架 → 匿名上架', '2026-11-24 14:30 起', '陈海峰（企业管理员）'])
    expect((await mineNow()).mode).toBe('ANONYMOUS')
  })

  it('只对指定厂家可见：没有选厂家不能确认；资格大类没有重合的厂家有提示；预览分白名单内外；确认时带上名单', async () => {
    await open()
    await click(card('DESIGNATED'))
    expect(selectDisabled('white')).toBe(false)
    expect(button('确认切换', pickBar()).disabled).toBe(true)
    expect(text(pickBar().querySelector('span'))).toBe('已选择 只对指定厂家可见（0 家厂家），尚未生效。切换需要确认影响。')
    /* 东岳钢铁（钢材都生产）、瀚阳钢铁（只生产管材，和示例企业申报的大类没有重合） */
    await choose('white', ['9300001', '9300006'])
    expect(text(role('white-miss'))).toBe('瀚阳钢铁 生产的大类与你申报的经营大类没有重合：即使在白名单里，它在名录里也看不到你。要让它看到，需要在下面的企业画像里申报经营相应的大类。')
    expect(hasRole('white-ok')).toBe(false)
    expect(text(pickBar().querySelector('span'))).toBe('已选择 只对指定厂家可见（2 家厂家），尚未生效。切换需要确认影响。')
    expect(button('确认切换', pickBar()).disabled).toBe(false)

    const p = block('preview')
    expect(all('.viewer .el-radio-button', p).map(text)).toEqual(['白名单内的厂家', '其他厂家'])
    expect(text(p.querySelector('.dir-card .nm'))).toBe(`${ORG}仅对指定厂家可见`)
    wrapper!.findComponent(ElRadioGroup).vm.$emit('update:modelValue', 'out')
    await settle()
    expect(has('.dir-card', p)).toBe(false)
    expect(text(role('hidden', p))).toBe('白名单以外的厂家在企业名录中看不到你，也搜索不到')

    await click(button('确认切换', pickBar()))
    const dlg = dialog()
    expect(descriptions(dlg).slice(0, 2)).toEqual(['当前方式：实名上架', '切换为：只对指定厂家可见（东岳钢铁、瀚阳钢铁）'])
    expect(all('[data-role="impacts"] > div', dlg).map(text)).toEqual([
      '1. 只有所选的 2 家厂家能在名录中看到并订阅你，对它们实名展示；其他厂家在名录中看不到你。',
      '2. 白名单以外、但当前已订阅你的厂家：本周期内不受影响，下一周期（—）起其名额释放，厂家可免费替换（具体处理规则待业务方确定），你无需操作。被订阅家数可能减少。',
      '3. 为保护订阅方，平台不显示白名单内哪些厂家已订阅你。',
      '4. 实名、匿名、只对指定厂家可见三种方式享有的行业对标权益相同。',
    ])
    await tick('我已了解以上影响')
    await click(button('确认切换', dlg))
    expect(callsOf('changeDownstreamListingMode').map((c) => c.body)).toEqual([{ mode: 'DESIGNATED', targetBuyerIds: ['9300001', '9300006'], acknowledged: true }])
    expect(messages()).toEqual(['上架方式已切换为“只对指定厂家可见”'])
    expect(tagsOf(card('DESIGNATED').querySelector('h4')!)).toEqual(['当前'])
    expect(hasRole('pick-bar')).toBe(false)
    expect((await mineNow()).targets.map((t) => t.name)).toEqual(['东岳钢铁', '瀚阳钢铁'])
  })

  it('已经是“只对指定厂家可见”时只改名单：按钮是“保存白名单”，弹窗是“保存可见厂家白名单”，写明原来和现在的名单', async () => {
    await mock('changeDownstreamListingMode', { body: { mode: 'DESIGNATED', targetBuyerIds: ['9300001', '9300006'], acknowledged: true } })
    await open()
    expect(cardOn()).toEqual(['DESIGNATED'])
    expect(selectDisabled('white')).toBe(false)
    expect(hasRole('pick-bar')).toBe(false)
    await choose('white', ['9300001', '9300002'])
    expect(text(role('white-ok'))).toBe('所选厂家生产的大类与你申报的经营大类都有重合，它们可以在名录里看到你。')
    expect(hasRole('white-miss')).toBe(false)
    expect(all('button', pickBar()).map(text)).toEqual(['取消', '保存白名单'])
    await click(button('保存白名单', pickBar()))
    expect(openTitles()).toEqual(['保存可见厂家白名单'])
    const dlg = dialog()
    expect(descriptions(dlg).slice(0, 2)).toEqual(['当前方式：只对指定厂家可见（东岳钢铁、瀚阳钢铁）', '切换为：只对指定厂家可见（东岳钢铁、金江钢铁）'])
    expect(all('.el-dialog__footer button', dlg).map(text)).toEqual(['取消', '确认保存'])
    await tick('我已了解以上影响')
    await click(button('确认保存', dlg))
    expect(callsOf('changeDownstreamListingMode').map((c) => c.body)).toEqual([{ mode: 'DESIGNATED', targetBuyerIds: ['9300001', '9300002'], acknowledged: true }])
    expect(hasRole('pick-bar')).toBe(false)
    /* “取消”回到保存过的名单 */
    await choose('white', ['9300001'])
    await click(button('取消', pickBar()))
    expect((await mineNow()).targets.map((t) => t.buyerId)).toEqual(['9300001', '9300002'])
    expect(hasRole('pick-bar')).toBe(false)
  })

  it('改为不上架就是下架：影响里的家数和日期没有接口，写“—”；确认以后页面变成已下架的样子', async () => {
    await open()
    await click(card('NONE'))
    expect(text(role('hidden', block('preview')))).toBe('不上架：你不会出现在任何厂家的企业名录中')
    await click(button('确认切换', pickBar()))
    const dlg = dialog()
    expect(all('[data-role="impacts"] > div', dlg).map(text)).toEqual([
      '1. 不上架后，你不再出现在任何厂家的名录中，不能被新订阅。',
      '2. 当前 — 家订阅在本周期结束后（— 起）终止，厂家的名额释放并可免费替换（具体处理规则待业务方确定）。',
      '3. 不上架的企业可获得的行业对标数据范围可能少于上架企业。',
    ])
    await tick('我已了解以上影响')
    await click(button('确认切换', dlg))
    expect(callsOf('changeDownstreamListingMode').map((c) => c.body)).toEqual([{ mode: 'NONE', acknowledged: true }])
    expect(messages()).toEqual(['上架方式已切换为“不上架”'])
    expect(text(role('status-tag'))).toBe('已下架')
    expect(text(block('state'))).toContain('下架原因：企业改为不上架')
    expect(headButtons()).toEqual(['上游视角预览', '申请上架'])
    expect(hasRole('pick-bar')).toBe(false)
  })

  it('画像上没有确认的修改，换上架方式以后还在', async () => {
    await open()
    await choose('coverage', 'FULL')
    await click(card('ANONYMOUS'))
    await click(button('确认切换', pickBar()))
    await tick('我已了解以上影响')
    await click(button('确认切换', dialog()))
    expect(statusLine()[0]).toBe('当前上架方式 匿名上架')
    expect(text(role('profile-dirty'))).toBe('画像已修改 1 项，尚未对厂家生效。点击“确认并重新上架”后，名录中的展示才会更新。')
    expect(tagsOf(block('preview').querySelector('.card-title')!)).toEqual(['预览 · 尚未生效'])
  })
})

describe('改画像后“确认并重新上架”（已上架）', () => {
  it('改了一项：出现“尚未对厂家生效”的提示，两处“确认并重新上架”都能点；“撤销修改”回到原来的', async () => {
    await open()
    await choose('coverage', 'FULL')
    expect(text(role('profile-dirty'))).toBe('画像已修改 1 项，尚未对厂家生效。点击“确认并重新上架”后，名录中的展示才会更新。')
    expect(headButton('确认并重新上架').disabled).toBe(false)
    expect(button('确认并重新上架', block('profile')).disabled).toBe(false)
    expect(preview()['数据覆盖声明']).toBe('全量上传自主申报')
    expect(tagsOf(block('preview').querySelector('.card-title')!)).toEqual(['预览 · 尚未生效'])
    await click(button('撤销修改', block('profile')))
    expect(hasRole('profile-dirty')).toBe(false)
    expect(headButton('确认并重新上架').disabled).toBe(true)
    expect(button('撤销修改', block('profile')).disabled).toBe(true)
    expect(preview()['数据覆盖声明']).toBe('部分上传：仅主营大类、指定仓库自主申报')
    expect(writes()).toEqual([])
  })

  it('所在地、经营大类、规模档、覆盖声明都改：弹窗逐项列出修改前后，去掉和增加的大类各有说明；勾选确认以后提交，立即生效', async () => {
    await open()
    const zhejiang = (await mock<{ items: { regionCode: string; name: string }[] }>('listDownstreamListingRegions')).items.find((p) => p.name === '浙江')!
    const hangzhou = (await mock<{ items: { regionCode: string; name: string }[] }>('listDownstreamListingRegions', { params: { provinceCode: zhejiang.regionCode } })).items.find((c) => c.name === '杭州市')!
    /* 点开浙江才去取它下面的市（这里直接调页面交给选择框的取数函数，和点开是同一个） */
    const lazy = wrapper!.findComponent(ElCascader).props('props') as unknown as { lazyLoad(node: unknown, resolve: (nodes: { label: string }[]) => void): void }
    const loaded = await new Promise<{ label: string }[]>((resolve) => lazy.lazyLoad({ level: 1, value: zhejiang.regionCode }, resolve))
    expect(loaded.map((n) => n.label)).toContain('杭州市')
    expect(callsOf('listDownstreamListingRegions').at(-1)!.query.provinceCode).toBe(zhejiang.regionCode)
    await setLoc([zhejiang.regionCode, hangzhou.regionCode])
    /* 去掉热轧板卷，加上管材 */
    await choose('cats', ['CONSTRUCTION_STEEL', 'AUX_MATERIAL', 'PIPE'])
    await choose('steel-band', 'ABOVE_100')
    await choose('coverage', 'FULL')
    expect(text(role('profile-dirty'))).toContain('画像已修改 4 项')
    expect(tagsOf(block('preview').querySelector('.dir-card .tags')!)).toEqual(['浙江 · 杭州市', '建筑钢材 · 主营', '配套辅材', '管材', '质量评级 —', '活跃等级 —'])

    await click(headButton('确认并重新上架'))
    expect(openTitles()).toEqual(['确认并重新上架'])
    const dlg = dialog()
    expect(text(dlg.querySelector('p'))).toBe('以下画像信息由本企业自主申报，确认后在企业名录中对厂家展示。请核对修改内容：')
    expect(all('.plain-table th', dlg).map(text)).toEqual(['项目', '修改前', '修改后'])
    expect(tableRows(dlg)).toEqual([
      '所在地 | 江苏 · 苏州市 | 浙江 · 杭州市',
      '经营大类 | 建筑钢材、热轧板卷、配套辅材 | 建筑钢材、配套辅材、管材',
      '规模档（钢材） | 年销量 50–100 万吨 | 年销量 100 万吨以上',
      '数据覆盖声明 | 部分上传：仅主营大类、指定仓库 | 全量上传',
    ])
    expect(text(dlg.querySelector('.tip-box.blue'))).toBe('确认后名录立即按新画像展示；已订阅你的厂家在其名单中同步看到新画像。画像只含申报的区间与文字说明，不含任何由上传数据计算出的数值。')
    expect(text(role('cat-cut', dlg))).toBe(
      '去掉了经营大类 热轧板卷：自下一个数据池调整周期（—）起生效。届时只因这个大类把你选入数据池的厂家，会把你移出它的数据池。经营大类不是数据范围的开关：在那之前和之后，你上传的热轧板卷数据是否进入聚合，都由上传条件规则决定。',
    )
    expect(text(role('cat-add', dlg))).toBe('增加了经营大类 管材：确认后立即生效，生产这个大类的厂家可以在名录里看到并选入你。')
    expect(hasRole('missing', dlg)).toBe(false)
    expect(button('确认并重新上架', dlg).disabled).toBe(true)
    await tick('我确认以上信息真实、与实际上传范围一致')
    await click(button('确认并重新上架', dlg))

    const sent = callsOf('confirmDownstreamListingProfile').map((c) => c.body as { profile: ListingProfileInput; confirmed: boolean })
    expect(sent).toHaveLength(1)
    expect(sent[0].confirmed).toBe(true)
    expect(sent[0].profile).toEqual({
      cityCode: hangzhou.regionCode,
      categories: [{ categoryCode: 'CONSTRUCTION_STEEL', main: true }, { categoryCode: 'AUX_MATERIAL', main: false }, { categoryCode: 'PIPE', main: false }],
      brandCodes: ['BR_01', 'BR_02'],
      steelScaleBand: 'ABOVE_100',
      nonSteelScaleBand: { lowerWan: 0, upperWan: 500 },
      coverage: 'FULL',
    })
    expect(openTitles()).toEqual([])
    expect(messages()).toEqual(['画像已确认并重新上架，名录展示已更新'])
    expect(hasRole('profile-dirty')).toBe(false)
    expect(statusLine()[3]).toBe('画像最近确认 2026-11-24')
    expect(tagsOf(block('preview').querySelector('.card-title')!)).toEqual(['与当前生效内容一致'])
    expect((cascader().element.querySelector('input') as HTMLInputElement).value).toBe('浙江 / 杭州市')
    expect(changeRows()).toHaveLength(8)
    expect(changeRows()[0].slice(0, 2)).toEqual(['2026-11-24 14:30', '企业画像'])
    /* 画像改了以后可选的厂家重新取（各厂家和本企业的经营大类有没有重合会变） */
    expect(callsOf('listDownstreamListingTargetOptions')).toHaveLength(2)
  })

  it('去掉了主营的那个大类：主营换成剩下的第一个；改主营、改品牌各算一项', async () => {
    await open()
    await choose('cats', ['HOT_ROLLED_COIL', 'AUX_MATERIAL'])
    expect(text(role('main').querySelector('.el-select__placeholder'))).toBe('热轧板卷')
    await choose('brands', ['BR_01'])
    await click(headButton('确认并重新上架'))
    expect(tableRows(dialog())).toEqual(['经营大类 | 建筑钢材、热轧板卷、配套辅材 | 热轧板卷、配套辅材', '主营大类 | 建筑钢材 | 热轧板卷', '代理品牌 | 东岳、金江 | 东岳'])
    expect(text(role('cat-cut', dialog()))).toContain('去掉了经营大类 建筑钢材：')
    expect(hasRole('cat-add', dialog())).toBe(false)
  })

  it('一个大类都不选：提示至少选一个，弹窗写明缺什么，勾选了也不能确认', async () => {
    await open()
    await choose('cats', [])
    expect(text(role('cats').parentElement)).toContain('至少选择一个经营大类')
    /* 没有钢材、非钢材大类了：两项规模档和“是否提供价格数据”都不显示 */
    expect(formLabels()).toEqual(['所在地', '经营大类', '代理品牌', '数据覆盖声明'])
    await click(headButton('确认并重新上架'))
    const dlg = dialog()
    expect(text(role('missing', dlg))).toBe('还有没有填的：经营大类（至少一个）。填好以后才能确认。')
    await tick('我确认以上信息真实、与实际上传范围一致')
    expect(button('确认并重新上架', dlg).disabled).toBe(true)
    expect(writes()).toEqual([])
  })

  it('只留非钢材大类：规模档（钢材）和价格数据不显示，提交时不带钢材的规模档', async () => {
    await open()
    await choose('cats', ['AUX_MATERIAL'])
    expect(formLabels()).toEqual(['所在地', '经营大类', '代理品牌', '规模档（非钢材）', '数据覆盖声明'])
    expect(Object.keys(preview())).toEqual(['所在省市', '经营大类', '规模档（非钢材）', '数据覆盖声明', '接入时长', '数据质量评级', '近 3 个月活跃等级'])
    await click(headButton('确认并重新上架'))
    expect(tableRows(dialog()).filter((r) => r.startsWith('规模档'))).toEqual(['规模档（钢材） | 年销量 50–100 万吨 | 未申报'])
    await tick('我确认以上信息真实、与实际上传范围一致')
    await click(button('确认并重新上架', dialog()))
    const sent = callsOf('confirmDownstreamListingProfile')[0].body as { profile: ListingProfileInput }
    expect(sent.profile.steelScaleBand).toBeUndefined()
    expect(sent.profile.categories).toEqual([{ categoryCode: 'AUX_MATERIAL', main: true }])
    expect(messages()).toEqual(['画像已确认并重新上架，名录展示已更新'])
  })
})

describe('SM-05 的另外三种状态：未上架、已下架、待审核', () => {
  it('已下架：只有“申请上架”的入口，没有“确认切换”“确认并重新上架”；说明里写下架时间和原因', async () => {
    await delisted()
    await open()
    expect(statusLine()[0]).toBe('当前上架方式 不上架已下架')
    expect(has('.dot.warn', block('status'))).toBe(true)
    expect(statusLine()[1]).toBe('匿名编号 —')
    expect(all('[data-block="state"] > b, [data-block="state"] .lines > div').map(text)).toEqual([
      '已下架',
      '下架时间 2026-11-24 14:30；下架原因：企业改为不上架。现在不在任何厂家的名录中。',
      '要重新上架：选一种上架方式、核对企业画像，然后“申请上架”，由平台运营审核。',
    ])
    expect(headButtons()).toEqual(['上游视角预览', '申请上架'])
    expect(headButton('申请上架').disabled).toBe(true)
    expect(all('.card-title button', block('profile')).map(text)).toEqual(['撤销修改', '申请上架'])
    expect(tagsOf(card('NONE').querySelector('h4')!)).toEqual(['是否保留待确认', '当前'])
    expect(cardOn()).toEqual(['NONE'])
    expect(text(role('hidden', block('preview')))).toBe('不上架：你不会出现在任何厂家的企业名录中')
    /* 画像还是下架以前的那一版，可以改，但改了不出现“确认并重新上架”的提示 */
    await choose('coverage', 'FULL')
    expect(hasRole('profile-dirty')).toBe(false)
    expect(headButton('申请上架').disabled).toBe(true)
    for (const label of ['确认并重新上架', '确认切换', '保存白名单']) expect(hasButton(label), `不应该有“${label}”`).toBe(false)
  })

  it('已下架的企业申请上架：选方式、核对画像、两句话都勾上才能提交；提交以后是待审核', async () => {
    await delisted()
    await open()
    await click(card('ANONYMOUS'))
    expect(text(pickBar().querySelector('span'))).toBe('已选择 匿名上架，尚未生效。申请上架需要确认企业画像，并经平台运营审核。')
    expect(all('button', pickBar()).map(text)).toEqual(['取消', '申请上架'])
    expect(headButton('申请上架').disabled).toBe(false)
    expect(text(block('preview').querySelector('.dir-card .nm'))).toBe('审核通过后生成编号匿名上架')
    await click(button('申请上架', pickBar()))
    expect(openTitles()).toEqual(['申请上架'])
    const dlg = dialog()
    expect(descriptions(dlg)).toEqual(['申请的上架方式：匿名上架', '审核：提交后由平台运营审核，审核通过以后才在名录中上架。审核期间不能修改上架方式和企业画像，也不能撤回申请'])
    expect(all('[data-role="impacts"] > *', dlg).map(text)).toEqual(['匿名上架', '名录中只显示编号和画像，不显示企业名称，全部厂家可订阅。', '1. 厂家只能按地区、经营大类、规模档等画像选购', '2. 订阅后厂家的名单里也只显示编号'])
    expect(tableRows(dlg).map((r) => r.split(' | ')[0])).toEqual(['所在地', '经营大类', '主营大类', '代理品牌', '规模档（钢材）', '规模档（非钢材）', '数据覆盖声明'])
    expect(tableRows(dlg)[0]).toBe('所在地 | 江苏 · 苏州市')
    expect(all('.el-checkbox', dlg).map(text)).toEqual(['我已了解以上影响', '我确认以上信息真实、与实际上传范围一致'])
    await tick('我已了解以上影响')
    expect(button('提交申请', dlg).disabled).toBe(true)
    await tick('我确认以上信息真实、与实际上传范围一致')
    expect(button('提交申请', dlg).disabled).toBe(false)
    await click(button('提交申请', dlg))

    const sent = callsOf('applyDownstreamListing').map((c) => c.body as Record<string, unknown>)
    expect(sent).toHaveLength(1)
    expect(sent[0]).toMatchObject({ mode: 'ANONYMOUS', acknowledged: true, confirmed: true, profile: await profileInput() })
    expect('targetBuyerIds' in sent[0]).toBe(false)
    expect(messages()).toEqual(['上架申请已提交，等待平台运营审核'])
    expect(openTitles()).toEqual([])
    expect(text(role('status-tag'))).toBe('待审核')
    expect(hasRole('pick-bar')).toBe(false)
    expect(changeRows()[0].slice(1)).toEqual(['上架状态', '申请上架：匿名上架', '—', '陈海峰（企业管理员）'])
    expect((await mineNow()).status).toBe('PENDING')
  })

  it('已下架时页头的“申请上架”：没有选方式点不了；选了“只对指定厂家可见”还要选厂家，提交时带上名单', async () => {
    await delisted()
    await open()
    await click(card('DESIGNATED'))
    expect(headButton('申请上架').disabled).toBe(true)
    expect(button('申请上架', pickBar()).disabled).toBe(true)
    await choose('white', ['9300001', '9300002'])
    await click(headButton('申请上架'))
    const dlg = dialog()
    expect(descriptions(dlg)[0]).toBe('申请的上架方式：只对指定厂家可见（东岳钢铁、金江钢铁）')
    await tick('我已了解以上影响')
    await tick('我确认以上信息真实、与实际上传范围一致')
    await click(button('提交申请', dlg))
    expect((callsOf('applyDownstreamListing')[0].body as { targetBuyerIds: string[] }).targetBuyerIds).toEqual(['9300001', '9300002'])
    expect((await mineNow()).requestedMode).toBe('DESIGNATED')
  })

  it('待审核：卡片点不动，画像改不了，白名单选不了，没有任何提交的入口；预览标“审核通过后生效”', async () => {
    await pending()
    await open()
    expect(statusLine()[0]).toBe('当前上架方式 不上架待审核')
    expect(all('[data-block="state"] > b, [data-block="state"] .lines > div').map(text)).toEqual([
      '上架申请待审核',
      '申请的上架方式：匿名上架；提交时间 2026-11-24 14:30。平台运营审核通过以后才在名录中上架。',
      '审核期间不能修改上架方式和企业画像，也不能撤回申请。',
    ])
    expect(tagsOf(card('ANONYMOUS').querySelector('h4')!)).toEqual(['审核中'])
    expect(cardOn()).toEqual(['ANONYMOUS'])
    for (const mode of ['REAL_NAME', 'DESIGNATED', 'NONE']) await click(card(mode))
    expect(cardOn()).toEqual(['ANONYMOUS'])
    expect(hasRole('pick-bar')).toBe(false)
    expect(headButtons()).toEqual(['上游视角预览', '申请上架'])
    expect(headButton('申请上架').disabled).toBe(true)
    expect(all('.card-title button', block('profile')).map((b) => `${text(b)}:${(b as HTMLButtonElement).disabled}`)).toEqual(['撤销修改:true', '申请上架:true'])
    for (const name of ['white', 'cats', 'main', 'brands', 'steel-band', 'ns-band', 'coverage']) expect(selectDisabled(name), `${name} 应该选不了`).toBe(true)
    expect((cascader().element.querySelector('input') as HTMLInputElement).disabled).toBe(true)
    expect(tagsOf(block('preview').querySelector('.card-title')!)).toEqual(['审核通过后生效'])
    /* 显示的是随申请等审核的那一版画像 */
    expect(preview()['所在省市']).toBe('江苏 · 苏州市自主申报')
    for (const label of ['确认并重新上架', '确认切换', '保存白名单', '提交申请']) expect(hasButton(label), `不应该有“${label}”`).toBe(false)
    expect(writes()).toEqual([])
  })

  it('待审核时就算后端说“能申请”“能改”，页面也不给入口：待审核没有可以走的转换（SM-05）', async () => {
    await pending()
    const now = await mineNow()
    override = (req) => (req.operationId === 'getDownstreamListing' ? { ...now, canApply: true, canChange: true } : undefined)
    await open()
    expect(text(role('status-tag'))).toBe('待审核')
    for (const mode of ['REAL_NAME', 'DESIGNATED', 'NONE']) await click(card(mode))
    expect(cardOn()).toEqual(['ANONYMOUS'])
    expect(hasRole('pick-bar')).toBe(false)
    expect(headButton('申请上架').disabled).toBe(true)
    for (const name of ['white', 'cats', 'main', 'brands', 'steel-band', 'ns-band', 'coverage']) expect(selectDisabled(name), `${name} 应该选不了`).toBe(true)
    expect((cascader().element.querySelector('input') as HTMLInputElement).disabled).toBe(true)
    expect(writes()).toEqual([])
  })

  it('还没有上架过的企业：画像是空的，选了方式点“申请上架”，弹窗写明还缺哪几项，填全了才能提交', async () => {
    notListed()
    await open()
    expect(statusLine()).toEqual(['当前上架方式 不上架未上架', '匿名编号 —', '当前被 — 家厂家订阅（只显示家数，不显示厂家名称）', '画像最近确认 —', '仅企业管理员可修改'])
    expect(text(block('state'))).toBe('未上架还没有上架，现在不在任何厂家的名录中。选一种上架方式、填写企业画像，然后“申请上架”，由平台运营审核。')
    expect(formLabels()).toEqual(['所在地', '经营大类', '代理品牌', '数据覆盖声明'])
    expect(text(block('changes').querySelector('.el-table__empty-text'))).toBe('还没有变更记录')
    await click(card('REAL_NAME'))
    await click(button('申请上架', pickBar()))
    const dlg = dialog()
    expect(text(role('missing', dlg))).toBe('还有没有填的：所在地（要选到市）、经营大类（至少一个）、数据覆盖声明。填好以后才能提交。')
    await tick('我已了解以上影响')
    await tick('我确认以上信息真实、与实际上传范围一致')
    expect(button('提交申请', dlg).disabled).toBe(true)
    await click(button('取消', dlg))

    const input = { cityCode: '', loc: [] as string[] }
    const provinces = (await mock<{ items: { regionCode: string }[] }>('listDownstreamListingRegions')).items
    const cities = (await mock<{ items: { regionCode: string }[] }>('listDownstreamListingRegions', { params: { provinceCode: provinces[0].regionCode } })).items
    input.loc = [provinces[0].regionCode, cities[0].regionCode]
    input.cityCode = cities[0].regionCode
    await setLoc(input.loc)
    await choose('cats', ['PIPE'])
    await choose('steel-band', 'BELOW_5')
    await choose('coverage', 'FULL')
    await click(headButton('申请上架'))
    expect(hasRole('missing', dialog())).toBe(false)
    await tick('我已了解以上影响')
    await tick('我确认以上信息真实、与实际上传范围一致')
    await click(button('提交申请', dialog()))
    expect(callsOf('applyDownstreamListing').map((c) => c.body)).toEqual([
      { mode: 'REAL_NAME', profile: { cityCode: input.cityCode, categories: [{ categoryCode: 'PIPE', main: true }], steelScaleBand: 'BELOW_5', coverage: 'FULL' }, acknowledged: true, confirmed: true },
    ])
    expect(text(role('status-tag'))).toBe('待审核')
  })

  it('后端说现在不能申请（准入没有通过，或者正在退出）：说明原因，页面上什么都改不了', async () => {
    await delisted()
    const now = await mineNow()
    override = (req) => (req.operationId === 'getDownstreamListing' ? { ...now, canApply: false } : undefined)
    await open()
    expect(all('[data-block="state"] .lines > div').map(text)[1]).toBe('现在还不能申请上架：准入通过以后才能申请，正在办理退出的企业不能申请。')
    await click(card('REAL_NAME'))
    expect(cardOn()).toEqual(['NONE'])
    expect(hasRole('pick-bar')).toBe(false)
    expect(headButton('申请上架').disabled).toBe(true)
    expect(selectDisabled('coverage')).toBe(true)
  })

  it('上一次申请没有通过、运营下架：把后端给的原因写出来', async () => {
    notListed()
    const now = await mineNow()
    override = (req) => (req.operationId === 'getDownstreamListing' ? { ...now, reviewedAt: '2026-11-23T10:00:00+08:00', reviewNote: '画像里的所在地和企业认证的不一致' } : undefined)
    await open()
    expect(all('[data-block="state"] .lines > div').map(text)[0]).toBe('最近一次上架申请没有通过（2026-11-23 10:00）：画像里的所在地和企业认证的不一致')
    wrapper!.unmount()
    override = (req) => (req.operationId === 'getDownstreamListing' ? { ...now, status: 'DELISTED', delistedAt: '2026-11-20T09:00:00+08:00', delistReason: 'OPERATOR', delistNote: '连续三个月没有上传数据' } : undefined)
    await open()
    expect(all('[data-block="state"] .lines > div').map(text)[0]).toBe('下架时间 2026-11-20 09:00；下架原因：平台运营下架（连续三个月没有上传数据）。现在不在任何厂家的名录中。')
  })
})

describe('后端返回什么就显示什么', () => {
  async function openWith(change: (mine: ListingMine) => ListingMine): Promise<void> {
    const now = await mineNow()
    override = (req) => (req.operationId === 'getDownstreamListing' ? change(structuredClone(now)) : undefined)
    await open()
  }

  it('是否提供价格数据：后端返回“提供”就显示提供，返回“不提供”就显示不提供；这一页上没有价格开关', async () => {
    await openWith((m) => ({ ...m, profile: { ...m.profile!, providesPrice: true } }))
    expect(tagsOf(role('price', block('profile')))).toEqual(['提供'])
    expect(preview()['价格数据']).toBe('提供企业确认')
    expect(has('.el-switch')).toBe(false)
    wrapper!.unmount()
    await openWith((m) => ({ ...m, profile: { ...m.profile!, providesPrice: false } }))
    expect(tagsOf(role('price', block('profile')))).toEqual(['不提供'])
    expect(preview()['价格数据']).toBe('不提供企业确认')
    expect(has('.el-switch')).toBe(false)
  })

  it('已经去掉、还没有到失效时间的经营大类：写出名称和到哪一天为止', async () => {
    await openWith((m) => ({ ...m, retiringCategories: [{ categoryCode: 'PIPE', name: '管材', effectiveTo: '2026-12-01T00:00:00+08:00' }] }))
    expect(text(role('retiring'))).toBe('已经去掉、还没有到失效时间的经营大类：管材（到 2026-12-01 为止仍算申报）')
  })

  it('原来申报的规模档（非钢材）不再是现行的档位：提示重新选，没有选以前不能确认', async () => {
    await openWith((m) => ({ ...m, profile: { ...m.profile!, nonSteelScaleBand: { lowerWan: 0, upperWan: 300, label: '300 万元以下', current: false } } }))
    expect(text(role('stale-band'))).toBe('原来申报的“年销售额 300 万元以下”已经不是现行的档位，请重新选择。')
    await choose('coverage', 'FULL')
    await click(headButton('确认并重新上架'))
    expect(text(role('missing', dialog()))).toBe('还有没有填的：规模档（非钢材）。填好以后才能确认。')
  })

  it('后端说现在不能改（canChange 是 false）：已上架也什么都改不了', async () => {
    await openWith((m) => ({ ...m, canChange: false }))
    await click(card('ANONYMOUS'))
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(selectDisabled('coverage')).toBe(true)
    expect(headButton('确认并重新上架').disabled).toBe(true)
  })

  it('可选的厂家没有给“有没有重合”：两种提示都不显示；名单里有、可选的厂家里没有的照样显示名称', async () => {
    const now = await mineNow()
    const page: ListingTargetOptionPage = { items: [{ buyerId: '9300001', name: '东岳钢铁' }] }
    override = (req) => {
      if (req.operationId === 'listDownstreamListingTargetOptions') return page
      if (req.operationId === 'getDownstreamListing') return { ...now, mode: 'DESIGNATED', targets: [{ buyerId: '9300001', name: '东岳钢铁' }, { buyerId: '9399999', name: '已经不能选的厂家' }] }
      return undefined
    }
    await open()
    expect(hasRole('white-miss')).toBe(false)
    expect(hasRole('white-ok')).toBe(false)
    expect(all('[data-role="white"] .el-tag', block('mode')).map(text)).toEqual(['东岳钢铁', '已经不能选的厂家'])
  })

  it('可选的厂家一页取不完：接着取下一页', async () => {
    const all12 = (await mock<ListingTargetOptionPage>('listDownstreamListingTargetOptions', { params: { pageSize: 100 } })).items
    override = (req) => {
      if (req.operationId !== 'listDownstreamListingTargetOptions') return undefined
      return req.query?.cursor === undefined ? { items: all12.slice(0, 5), nextCursor: 'p2' } : { items: all12.slice(5) }
    }
    await open()
    expect(callsOf('listDownstreamListingTargetOptions').map((c) => c.query.cursor)).toEqual([undefined, 'p2'])
    await click(card('DESIGNATED'))
    await choose('white', [all12[11].buyerId])
    expect(all('[data-role="white"] .el-tag', block('mode')).map(text)).toEqual([all12[11].name])
  })

  it('变更记录多于一页：出现“加载更多”，点了接着取', async () => {
    const seven = (await mock<ListingChangePage>('listDownstreamListingChanges')).items
    override = (req) => {
      if (req.operationId !== 'listDownstreamListingChanges') return undefined
      return req.query?.cursor === undefined ? { items: seven.slice(0, 3), nextCursor: 'next' } : { items: seven.slice(3) }
    }
    await open()
    expect(changeRows()).toHaveLength(3)
    await click(role('changes-more'))
    expect(callsOf('listDownstreamListingChanges').map((c) => c.query.cursor)).toEqual([undefined, 'next'])
    expect(changeRows()).toHaveLength(7)
    expect(hasRole('changes-more')).toBe(false)
  })
})

describe('角色', () => {
  it('数据管理员只读：内容都看得到，没有任何修改的按钮，卡片点不动，画像改不了', async () => {
    await open(['DN_DATA'])
    expect(headButtons()).toEqual(['上游视角预览'])
    expect(statusLine()[0]).toBe('当前上架方式 实名上架')
    expect(all(':scope > span', block('status')).at(-1)!.title).toBe('数据管理员只能查看；上架方式和企业画像由企业管理员修改')
    expect(changeRows()).toHaveLength(7)
    expect(text(block('preview').querySelector('.dir-card .nm'))).toBe(`${ORG}实名`)
    expect(all('.card-title button', block('profile'))).toEqual([])
    for (const mode of ['ANONYMOUS', 'DESIGNATED', 'NONE']) await click(card(mode))
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(hasRole('pick-bar')).toBe(false)
    for (const name of ['white', 'cats', 'main', 'brands', 'steel-band', 'ns-band', 'coverage']) expect(selectDisabled(name), `${name} 应该选不了`).toBe(true)
    expect((cascader().element.querySelector('input') as HTMLInputElement).disabled).toBe(true)
    for (const label of ['确认并重新上架', '撤销修改', '申请上架', '确认切换', '保存白名单']) expect(hasButton(label), `不应该有“${label}”`).toBe(false)
    expect(writes()).toEqual([])
  })

  it('数据管理员看已下架的企业：看得到说明，没有“申请上架”', async () => {
    await delisted()
    await open(['DN_DATA'])
    expect(text(role('status-tag'))).toBe('已下架')
    await click(card('REAL_NAME'))
    expect(cardOn()).toEqual(['NONE'])
    expect(hasButton('申请上架')).toBe(false)
    expect(writes()).toEqual([])
  })

  it.each<[string, RoleCode]>([['接口对接员', 'DN_INTEGRATOR'], ['只读查看员', 'DN_READONLY']])('%s没有这个页面的权限：进不来，到无权限页，不发这一页的请求', async (_name, code) => {
    app = await makeApp(sessionOf('downstream', { roles: [code] }), '/downstream/visibility')
    await settle(2)
    expect(app.router.currentRoute.value.name).toBe('forbidden')
    expect(calls).toEqual([])
  })
})

describe('加载中、出错、后端拒绝', () => {
  it('加载中：数据回来以前只显示加载中，不显示上架方式和画像，按钮点不了', async () => {
    delay = 150
    await open(['DN_ADMIN'], false)
    await settle(2)
    expect(has('[data-block="loading"] .el-loading-mask')).toBe(true)
    expect(has('[data-block="mode"]')).toBe(false)
    expect(has('[data-block="failed"]')).toBe(false)
    expect(headButton('确认并重新上架').disabled).toBe(true)
    /* 上架情况、可选项、省一起取，再取现在这个省的市：这以后页面才画出来，变更记录再晚一步 */
    await vi.waitFor(() => expect(has('[data-block="mode"]')).toBe(true), { timeout: 2000 })
    expect(has('[data-block="loading"]')).toBe(false)
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(has('.el-loading-mask', block('changes'))).toBe(true)
    expect(text(block('changes').querySelector('.el-table__empty-text'))).toBe('')
    await vi.waitFor(() => expect(changeRows()).toHaveLength(7), { timeout: 2000 })
  })

  it('出错：只提示一次，页面写明上架情况没有取到；“重新加载”以后恢复', async () => {
    fault = { code: 5002 }
    await open()
    expect(errors.map((e) => e.code)).toEqual([5002])
    expect(text(role('load-failed'))).toBe('上架情况没有取到。重新加载')
    expect(has('[data-block="mode"]')).toBe(false)
    expect(headButton('确认并重新上架').disabled).toBe(true)
    fault = null
    await click(button('重新加载', role('load-failed')))
    expect(has('[data-block="failed"]')).toBe(false)
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(statusLine()[0]).toBe('当前上架方式 实名上架')
  })

  it('可选项没有取到：页面画不出来，同样写明没有取到', async () => {
    fault = { code: 5001, operationId: 'getDownstreamListingOptions' }
    await open()
    expect(text(role('load-failed'))).toBe('上架情况没有取到。重新加载')
    expect(has('[data-block="mode"]')).toBe(false)
  })

  it('可选的厂家没有取到：白名单下面写明并给“重新加载”，别的照常', async () => {
    fault = { code: 5001, operationId: 'listDownstreamListingTargetOptions' }
    await open()
    expect(errors).toEqual([])
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(text(role('targets-failed'))).toBe('可选的厂家没有取到。重新加载')
    fault = null
    await click(button('重新加载', role('targets-failed')))
    expect(hasRole('targets-failed')).toBe(false)
    expect(callsOf('listDownstreamListingTargetOptions')).toHaveLength(2)
  })

  it('可选的厂家很多（接口一直说还有下一页）：一页 100 家取到第 30 页为止，白名单下面写明只列出了前多少家', async () => {
    let n = 0
    override = (req) => {
      if (req.operationId !== 'listDownstreamListingTargetOptions') return undefined
      n++
      return { items: [{ buyerId: `B${n}`, name: `厂家${n}`, categoryOverlap: true }], nextCursor: `c${n}` }
    }
    await open()
    await settle(40)
    const asked = callsOf('listDownstreamListingTargetOptions')
    expect(asked).toHaveLength(30)
    expect(asked.map((c) => c.query.pageSize)).toEqual(Array(30).fill(100))
    expect(asked.slice(0, 3).map((c) => c.query.cursor)).toEqual([undefined, 'c1', 'c2'])
    expect(text(role('targets-truncated'))).toBe('可选的厂家很多，这里只列出了前 30 家。')
    expect(errors).toEqual([])
  })

  it('可选的厂家一次取完时（示例数据）没有“只列出了前多少家”这句话', async () => {
    await open()
    expect(callsOf('listDownstreamListingTargetOptions')).toHaveLength(1)
    expect(hasRole('targets-truncated')).toBe(false)
  })

  it('白名单最多能选几家照后端给的（maxTargets），交给下拉去限制', async () => {
    const options = await mock<Record<string, unknown>>('getDownstreamListingOptions')
    override = (req) => (req.operationId === 'getDownstreamListingOptions' ? { ...options, maxTargets: 2 } : undefined)
    await open()
    const white = wrapper!.findAllComponents(ElSelect).find((s) => (s.element as HTMLElement).closest?.('[data-role="white"]'))
    expect(white?.props('multipleLimit')).toBe(2)
  })

  it('变更记录没有取到：表格下面写明并给“重新加载”，别的照常', async () => {
    fault = { code: 5001, operationId: 'listDownstreamListingChanges' }
    await open()
    expect(cardOn()).toEqual(['REAL_NAME'])
    expect(text(role('changes-failed'))).toBe('变更记录没有取到。重新加载')
    expect(changeRows()).toEqual([])
    fault = null
    await click(button('重新加载', role('changes-failed')))
    expect(changeRows()).toHaveLength(7)
  })

  it('换了上架方式以后变更记录重新取没有取到：不留着换之前的那几条（少了刚做的这一条），写明没有取到', async () => {
    await open()
    expect(changeRows()).toHaveLength(7)
    fault = { code: 5001, operationId: 'listDownstreamListingChanges' }
    await click(card('ANONYMOUS'))
    await click(button('确认切换', pickBar()))
    await tick('我已了解以上影响')
    await click(button('确认切换', dialog()))
    expect(cardOn()).toEqual(['ANONYMOUS'])
    expect(changeRows()).toEqual([])
    expect(text(role('changes-failed'))).toBe('变更记录没有取到。重新加载')
    fault = null
    await click(button('重新加载', role('changes-failed')))
    expect(changeRows()).toHaveLength(8)
  })

  it('换上架方式时企业刚被下架：后端说“上架方式不对”（3774，没有上架的只能选不上架）；提示，关掉弹窗，重新取，页面是已下架', async () => {
    await open()
    await click(card('ANONYMOUS'))
    await click(button('确认切换', pickBar()))
    await tick('我已了解以上影响')
    /* 这时候企业被下架了：换方式被 mock 照后端的规则拒绝（联调时真实后端也是 3774），再取到的是已下架 */
    await delisted()
    await click(button('确认切换', dialog()))
    expect(errors.map((e) => `${e.code} ${e.message}`)).toEqual(['3774 上架方式不对'])
    expect(openTitles()).toEqual([])
    expect(callsOf('getDownstreamListing')).toHaveLength(2)
    expect(text(role('status-tag'))).toBe('已下架')
    expect(cardOn()).toEqual(['NONE'])
    expect(hasRole('pick-bar')).toBe(false)
    expect(hasButton('确认切换')).toBe(false)
  })

  it('换上架方式时后端说状态不允许（3771，比如下架以后又有人提交了申请）：提示，关掉弹窗，重新取，页面是待审核', async () => {
    await open()
    await click(card('ANONYMOUS'))
    await click(button('确认切换', pickBar()))
    await tick('我已了解以上影响')
    await pending()
    await click(button('确认切换', dialog()))
    expect(errors.map((e) => e.code)).toEqual([3771])
    expect(openTitles()).toEqual([])
    expect(callsOf('getDownstreamListing')).toHaveLength(2)
    expect(text(role('status-tag'))).toBe('待审核')
    expect(hasRole('pick-bar')).toBe(false)
  })

  it('确认画像时的“上架方式不对”（3774）不算状态过时：只提示，弹窗留着', async () => {
    await open()
    await choose('coverage', 'FULL')
    await click(headButton('确认并重新上架'))
    await tick('我确认以上信息真实、与实际上传范围一致')
    override = (req) => (req.operationId === 'confirmDownstreamListingProfile' ? refused(3774, '上架方式不对', 400) : undefined)
    await click(button('确认并重新上架', dialog()))
    expect(errors.map((e) => e.code)).toEqual([3774])
    expect(openTitles()).toEqual(['确认并重新上架'])
    expect(callsOf('getDownstreamListing')).toHaveLength(1)
  })

  it('确认画像时后端说别人先改了（3772）：提示，关掉弹窗，重新取，页面上是别人改过以后的', async () => {
    await open()
    await choose('coverage', 'FULL')
    await click(headButton('确认并重新上架'))
    await tick('我确认以上信息真实、与实际上传范围一致')
    await mock('confirmDownstreamListingProfile', { body: { profile: { ...(await profileInput()), coverage: 'MAIN_CATEGORY' }, confirmed: true } })
    override = (req) => (req.operationId === 'confirmDownstreamListingProfile' ? refused(3772, '上架情况刚被别人改过，请刷新后重试') : undefined)
    await click(button('确认并重新上架', dialog()))
    expect(errors.map((e) => e.code)).toEqual([3772])
    expect(openTitles()).toEqual([])
    expect(callsOf('getDownstreamListing')).toHaveLength(2)
    expect(preview()['数据覆盖声明']).toBe('部分上传：仅主营大类自主申报')
    expect(hasRole('profile-dirty')).toBe(false)
    expect(changeRows()).toHaveLength(8)
  })

  it('申请上架时后端说状态不允许（3771，比如别人已经提交了申请）：关掉弹窗，重新取，页面是待审核', async () => {
    await delisted()
    const profile = await profileInput()
    await open()
    await click(card('REAL_NAME'))
    await click(headButton('申请上架'))
    await tick('我已了解以上影响')
    await tick('我确认以上信息真实、与实际上传范围一致')
    await mock('applyDownstreamListing', { body: { mode: 'ANONYMOUS', profile, acknowledged: true, confirmed: true } })
    override = (req) => (req.operationId === 'applyDownstreamListing' ? refused(3771, '当前的上架状态不允许这个操作') : undefined)
    await click(button('提交申请', dialog()))
    expect(openTitles()).toEqual([])
    expect(text(role('status-tag'))).toBe('待审核')
    expect(cardOn()).toEqual(['ANONYMOUS'])
    expect(headButton('申请上架').disabled).toBe(true)
  })

  it('别的拒绝（没有权限 1102、名单不对 3775）：只提示，弹窗留着，页面不变，不重新取', async () => {
    await open()
    await click(card('ANONYMOUS'))
    await click(button('确认切换', pickBar()))
    await tick('我已了解以上影响')
    fault = { code: 1102, operationId: 'changeDownstreamListingMode' }
    await click(button('确认切换', dialog()))
    expect(errors.map((e) => e.code)).toEqual([1102])
    expect(openTitles()).toEqual(['确认切换上架方式'])
    expect(app.router.currentRoute.value.path).toBe('/downstream/visibility')
    fault = null
    override = (req) => (req.operationId === 'changeDownstreamListingMode' ? refused(3775, '指定厂家的名单不对', 400) : undefined)
    await click(button('确认切换', dialog()))
    expect(errors.map((e) => e.code)).toEqual([1102, 3775])
    expect(openTitles()).toEqual(['确认切换上架方式'])
    expect(callsOf('getDownstreamListing')).toHaveLength(1)
    expect(messages()).toEqual([])
    await click(button('取消', dialog()))
    expect(tagsOf(card('REAL_NAME').querySelector('h4')!)).toEqual(['当前'])
    expect((await mineNow()).mode).toBe('REAL_NAME')
    expect(changeRows()).toHaveLength(7)
  })
})
