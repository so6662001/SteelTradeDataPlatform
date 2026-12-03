/* PG-D04 上传条件规则：页面的各个区块、页签、条件的增删改、试算、保存（三种生效时间）、版本历史、撤销待生效的版本、回滚、
 * 规则模板，以及按角色、加载中、空数据、出错几种状态，还有只经营非钢材的企业看不到钢材的规格维度和单笔吨位。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路），mock 的示例数据是原型页面上的那些。
 * 试算：销售规则在 mock 里是“算得出来”的样子，库存规则是后端现在真实的样子（算不了）。算不了时页面不许出现数。 */
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElConfigProvider, ElDatePicker, ElDialog, ElInput, ElInputNumber, ElMessage, ElMessageBox, ElRadioGroup, ElSelect } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import type { ListingMine, UploadRuleConditionInput, UploadRuleDimensions, UploadRuleOverview, UploadRuleTrial, UploadRuleVersionPage } from '@/api/sdp-downstream-api'
import type { RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetUploadRuleMock } from '@/mock/handlers/upload-rule'
import { resetUploadSettingMock } from '@/mock/handlers/upload-setting'
import { writeMockSession } from '@/mock/session-state'
import type { MockFault } from '@/mock/settings'
import { callMock, createMockTransport } from '@/mock/transport'
import { type ApiError, type InterceptedRequest, setApiErrorHandler, setRequestInterceptor } from '@/request'
import UploadRules from '@/views/downstream/upload-rules.vue'
import AddDialog from '@/views/downstream/upload-rules/AddDialog.vue'
import TrialDialog from '@/views/downstream/upload-rules/TrialDialog.vue'
import { NO_DATA_UNAVAILABLE, READONLY_TIP, TRIAL_UNAVAILABLE, WAITING, dayAfter } from '@/views/downstream/upload-rules/text'
import { makeApp, resetApp, sessionOf } from '../helpers/app'

/** 发出去的请求：操作标识、路径参数、查询参数、请求体 */
const calls: { id: string; path: Record<string, unknown>; query: Record<string, unknown>; body: unknown }[] = []
/** 请求层交给统一错误处理的错误（应用里是在这里弹提示、转无权限页的） */
const errors: ApiError[] = []
let fault: MockFault | null = null
let delay = 0
/** 给了就由它先回；返回 undefined 的交给 mock */
let override: ((req: InterceptedRequest) => unknown) | null = null
let wrapper: VueWrapper | null = null

function ok(data: unknown): Response {
  return new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-test', data }), { status: 200 })
}

beforeEach(() => {
  resetUploadRuleMock()
  resetUploadSettingMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
  calls.length = 0
  errors.length = 0
  fault = null
  delay = 0
  override = null
  const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => fault, delay: () => delay })
  setRequestInterceptor((req) => {
    calls.push({ id: req.operationId ?? '', path: { ...(req.pathParams as Record<string, unknown> | undefined) }, query: { ...(req.query as Record<string, unknown> | undefined) }, body: req.body })
    const mine = override?.(req)
    return mine === undefined ? transport(req)! : Promise.resolve(ok(mine))
  })
  setApiErrorHandler((err) => void errors.push(err))
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  ElMessage.closeAll()
  ElMessageBox.close()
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

const sleep = (ms: number): Promise<void> => new Promise((r) => setTimeout(r, ms))

async function open(roles: RoleCode[] = ['DN_ADMIN']): Promise<VueWrapper> {
  const app = await makeApp(sessionOf('downstream', { roles }), '/downstream/upload-rules')
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(UploadRules)) })
  wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await settle()
  return wrapper
}

const text = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim()
/** 去掉全部空白再比：小方块之间有没有空格取决于模板怎么换行，不是要查的内容 */
const flat = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, '')
const squash = (s: string): string => s.replace(/\s+/g, '')
const all = <T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T[] => Array.from(root.querySelectorAll<T>(selector))
const role = (name: string, root: ParentNode = document.body): HTMLElement | null => root.querySelector<HTMLElement>(`[data-role="${name}"]`)

function block(name: string): HTMLElement {
  const found = document.body.querySelector<HTMLElement>(`[data-block="${name}"]`)
  if (!found) throw new Error(`页面上没有“${name}”这一块`)
  return found
}
const hasBlock = (name: string): boolean => document.body.querySelector(`[data-block="${name}"]`) !== null
const head = (): HTMLElement => document.querySelector<HTMLElement>('.stp-page-head')!

function button(label: string, root: ParentNode = document.body): HTMLButtonElement {
  const found = all('button', root).filter((b) => text(b) === label)
  if (!found.length) throw new Error(`没有找到按钮“${label}”`)
  return found[found.length - 1] as HTMLButtonElement
}
const hasButton = (label: string, root: ParentNode = document.body): boolean => all('button', root).some((b) => text(b) === label)

async function click(el: Element): Promise<void> {
  await new DOMWrapper(el).trigger('click')
  await settle()
}

const headers = (root: ParentNode): string[] => all('.el-table__header th', root).map((th) => text(th))
const rows = (root: ParentNode): string[][] => all('.el-table__body tr.el-table__row', root).map((tr) => all('td', tr).map((td) => text(td)))
const conditions = (): string[] => all('[data-role="condition"] .body', block('rules')).map((c) => flat(c))
const execTags = (): string[] => all('[data-role="condition"] .exec-tag', block('rules')).map((c) => text(c))
const messages = (): string[] => all('.el-message').map((m) => text(m))
const box = (): HTMLElement => document.body.querySelector<HTMLElement>('.el-message-box')!
const callsOf = (id: string): (typeof calls)[number][] => calls.filter((c) => c.id === id)
const lastBody = <T>(id: string): T => callsOf(id).at(-1)!.body as T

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

async function switchType(type: 'SALES' | 'INVENTORY'): Promise<void> {
  const group = wrapper!.findAllComponents(ElRadioGroup).find((g) => block('overview').contains(g.element))!
  group.vm.$emit('update:modelValue', type)
  await settle()
}

// ---- 添加条件的窗口

const addDlg = (): VueWrapper => wrapper!.findComponent(AddDialog) as unknown as VueWrapper

/** 只读属性、替组件发事件用得到的那几样；具体组件的属性类型这里用不上 */
interface Part {
  props(name: string): unknown
  vm: { $emit: (event: string, ...args: unknown[]) => void }
  findAllComponents: VueWrapper['findAllComponents']
}

/** 添加条件的窗口里的下拉：dim 维度、province 省、values 取值 */
function selectOf(name: 'dim' | 'province' | 'values'): Part {
  const found = addDlg()
    .findAllComponents(ElSelect)
    .find((s) => (s.element as HTMLElement).dataset?.role === name || (s.element as HTMLElement).closest?.(`[data-role="${name}"]`) !== null || (s.element as HTMLElement).querySelector?.(`[data-role="${name}"]`) !== null)
  if (!found) throw new Error(`添加条件的窗口里没有“${name}”这个下拉`)
  return found as unknown as Part
}

async function choose(name: 'dim' | 'province' | 'values', value: unknown): Promise<void> {
  const select = selectOf(name)
  select.vm.$emit('update:modelValue', value)
  select.vm.$emit('change', value)
  await settle()
}

const optionLabels = (name: 'dim' | 'province' | 'values'): string[] => selectOf(name).findAllComponents({ name: 'ElOption' }).map((o) => String(o.props('label')))

/** 窗口里的单选组：0 是条件类型，1 是运算（有两种运算时才有） */
async function setRadio(root: VueWrapper, index: number, value: string): Promise<void> {
  root.findAllComponents(ElRadioGroup)[index].vm.$emit('update:modelValue', value)
  await settle()
}

async function openAdd(): Promise<void> {
  await click(button('添加条件', head()))
}

async function addCondition(mode: 'INCLUDE' | 'EXCLUDE', dim: string, values: string[]): Promise<void> {
  await openAdd()
  await choose('dim', dim)
  await setRadio(addDlg(), 0, mode)
  await choose('values', values)
  await click(dialog().querySelector('.el-dialog__footer .el-button--primary')!)
}

// ---- 试算的窗口

const trialDlg = (): VueWrapper => wrapper!.findComponent(TrialDialog) as unknown as VueWrapper

const noteInput = (): Part => trialDlg().findAllComponents(ElInput).find((i) => i.props('type') === 'textarea')! as unknown as Part

async function openTrial(): Promise<HTMLElement> {
  await click(button('试算并保存', head()))
  return dialog()
}

async function confirmBox(label: string): Promise<void> {
  await click(button(label, box()))
}

async function mockData<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await callMock(mocks, operationId, req)
  return (res.body as { data: T }).data
}

const SALES_V6 = [
  '只上传：大类属于配套辅材建筑钢材热轧板卷',
  '且仓库属于苏州望亭库上海宝山库无锡惠山库',
  '且业务日期不早于2025-10-01',
  '排除：品牌为北辰',
  '排除：单笔吨位大于500吨',
]
const STOCK_V4 = ['只上传：大类属于配套辅材建筑钢材热轧板卷', '且仓库属于苏州望亭库上海宝山库无锡惠山库', '排除：品牌为北辰']
const NO_COIL: UploadRuleConditionInput = { mode: 'EXCLUDE', dim: 'CATEGORY', op: 'IN', values: ['HOT_ROLLED_COIL'], labels: ['热轧板卷'] }
const SALES_DIM_NAMES = [
  '大类', '品名', '材质', '直径范围（建材）', '厚度范围（板材）', '宽度范围（板材）', '壁厚范围（管材）', '负差范围（型材）', '公斤数范围（型材）',
  '计量类型', '品牌', '仓库', '仓库所在地', '流向地', '客户类型', '业务日期起点', '单笔吨位上下限', '单笔数量上下限（非钢材）',
]

// ---------------------------------------------------------------- 区块

describe('上传条件规则：页面的区块', () => {
  it('标题区、来源系统、当前生效版本、页签：文字照原型；版本是销售规则自己的版本号', async () => {
    await open()
    expect(text(document.querySelector('.stp-page-head p'))).toBe('由本企业决定哪些数据上传。规则在 ERP 端和平台入口各执行一次：不符合规则的数据不落盘，平台只记录被过滤的条数。每次修改都要先试算，再生成新版本。')
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['规则模板', '添加条件', '试算并保存'])
    expect(button('试算并保存', head()).disabled).toBe(true)

    const top = block('overview')
    expect(all('[data-source]', top).map((s) => flat(s))).toEqual(['SRC-HQ总部ERP行级模式', 'SRC-WX无锡分公司进销存日汇总模式（自2026-10-01业务日期起）'])
    expect(top.querySelector('[data-source="SRC-HQ"]')!.className).toContain('on')
    expect(flat(role('version', top))).toBe(squash('当前生效版本 v6 生效时间 2026-11-10 00:00 · 修改人 陈海峰'))
    expect(role('pending', top)).toBeNull()
    expect(all('.el-radio-button', top).map((b) => text(b))).toEqual(['销售数据规则', '库存数据规则'])
    expect(text(top.querySelector('.row.between > .muted'))).toBe('规则按数据类型分别配置，对本企业全部来源系统统一生效；选择来源系统可查看该粒度下每个条件在哪里执行。')
    expect(role('cover-alert')).toBeNull()
  })

  it('销售数据上传条件：自然语言写的五个条件，行级模式下全部双重执行，下面有执行位置和去别的页面的说明', async () => {
    await open()
    const card = block('rules')
    expect(text(card.querySelector('.card-title > span'))).toBe('销售数据上传条件SRC-HQ · 行级模式 · 共 5 个条件')
    expect(conditions()).toEqual(SALES_V6)
    expect(all('[data-role="condition"] .chip.ex', card).map((c) => text(c))).toEqual(['品牌', '北辰', '单笔吨位', '500 吨'])
    expect(execTags()).toEqual(Array(5).fill('ERP 端与平台双重执行'))
    expect(all('[data-role="remove"]', card)).toHaveLength(5)
    expect(role('exec-tip', card)!.className).toContain('green')
    expect(text(role('exec-tip', card))).toBe('行级模式下全部条件为“ERP 端与平台双重执行”：ERP 拉取规则后在本地先过滤，平台入口按同一规则再过滤一次作为兜底。')
    expect(all('a', card).map((a) => [text(a), a.getAttribute('href')])).toEqual([
      ['上传设置 · 价格与金额上传', '/downstream/upload-settings'],
      ['已上传数据自查', '/downstream/data-check'],
    ])
    expect([role('dirty-tip', card), role('locked-tip', card), role('readonly-tip', card)]).toEqual([null, null, null])
  })

  it('规则模式、双层执行：固定的说明；昨日被规则过滤的条数现在没有接口，写“—”并说明，不编数', async () => {
    await open()
    expect(all('dt', block('modes')).map((d) => text(d))).toEqual(['白名单', '黑名单', '优先级', '未设条件'])
    expect(text(block('modes').querySelector('dd:last-child'))).toBe('视为全量上传')
    const layers = block('layers')
    expect(all('.flow .node b', layers).map((b) => text(b))).toEqual(['ERP 源头过滤', '平台入口二次过滤'])
    expect(text(role('filtered', layers))).toBe('—')
    expect(role('filtered', layers)!.title).toBe(WAITING.filtered)
    expect(text(layers.querySelector('.tip-box'))).toBe('被过滤的数据不落盘，平台只记录被过滤的条数，用于每日汇总展示。昨日规则过滤 — 条。查看每日汇总 ›')
    expect(layers.querySelector('.tip-box a')!.getAttribute('href')).toBe('/downstream/daily-summary')
  })

  it('规则模板：四个模板；版本历史：列照原型，销售规则的六个版本从新到旧，已失效的能回滚', async () => {
    await open()
    const mine = await mockData<ListingMine>('getDownstreamListing')
    const brands = (mine.profile?.brands ?? []).map((b) => b.name)
    expect(brands.length).toBeGreaterThan(0)
    expect(text(block('templates').querySelector('.card-title > span'))).toBe('规则模板套用后替换当前销售规则草稿，仍需试算后才能保存')
    expect(all('[data-template]', block('templates')).map((t) => [text(t.querySelector('h4')), text(t.querySelector('p'))])).toEqual([
      ['全量上传', '不设任何条件，全部销售与库存数据上传。数据最完整，可获得的行业对标数据范围最大。'],
      ['仅建材', '只上传大类为建筑钢材的数据（螺纹钢、盘螺、高线）。'],
      ['仅指定品牌', `只上传指定品牌的数据。套用后默认为本企业代理品牌：${brands.join('、')}。`],
      ['仅指定仓库', '只上传指定仓库的数据。套用时填写仓库编码，可再调整。'],
    ])

    const history = block('history')
    expect(text(history.querySelector('.card-title > span'))).toBe('版本历史每次修改生成新版本，可查、可回滚')
    expect(headers(history)).toEqual(['版本', '修改人', '修改时间', '生效时间', '变更摘要', '状态', '操作'])
    expect(rows(history).map((r) => [r[0], r[1], r[2], r[3], r[5], r[6]])).toEqual([
      ['v6', '陈海峰 企业管理员', '2026-11-09 16:42', '2026-11-10 00:00', '生效中', '—'],
      ['v5', '刘雯 数据管理员', '2026-06-22 09:30', '2026-06-23 00:00', '已失效', '回滚到此版本'],
      ['v4', '陈海峰 企业管理员', '2026-03-16 14:08', '2026-03-17 00:00', '已失效', '回滚到此版本'],
      ['v3', '陈海峰 企业管理员', '2025-12-02 11:20', '2025-12-03 00:00', '已失效', '回滚到此版本'],
      ['v2', '陈海峰 企业管理员', '2025-10-08 15:46', '2025-10-09 00:00', '已失效', '回滚到此版本'],
      ['v1', '陈海峰 企业管理员', '2025-09-25 16:02', '2025-09-25 16:02', '已失效', '回滚到此版本'],
    ])
    expect(rows(history)[0][4]).toBe('新增排除“单笔吨位 大于 500 吨”')
    expect(role('history-more', history)).toBeNull()
  })

  it('切到库存数据规则：条件、当前生效版本、版本历史、模板的说明都换成库存的（销售、库存各排各的版本号，OQ-332）', async () => {
    await open()
    await switchType('INVENTORY')

    expect(flat(role('version'))).toBe(squash('当前生效版本 v4 生效时间 2026-06-23 00:00 · 修改人 刘雯'))
    expect(text(block('rules').querySelector('.card-title > span'))).toBe('库存数据上传条件SRC-HQ · 行级模式 · 共 3 个条件')
    expect(conditions()).toEqual(STOCK_V4)
    expect(text(role('exec-tip'))).toBe('库存为日末快照，两种粒度使用同一接口，全部条件为“ERP 端与平台双重执行”。库存规则没有单笔吨位、流向地、客户类型等只属于销售单据的条件。')
    expect(text(block('templates').querySelector('.card-title small'))).toBe('套用后替换当前库存规则草稿，仍需试算后才能保存')
    expect(rows(block('history')).map((r) => r[0])).toEqual(['v4', 'v3', 'v2', 'v1'])
    /* 两种数据类型的规则、能用的条件、版本历史一进页面就各取了一遍，切页签不再发请求 */
    for (const id of ['getDownstreamUploadRule', 'listDownstreamUploadRuleDimensions', 'listDownstreamUploadRuleVersions']) {
      expect(callsOf(id).map((c) => c.query.dataType), id).toEqual(['SALES', 'INVENTORY'])
    }
  })

  it('选日汇总模式的来源系统：单笔吨位的条件标成“仅 ERP 端执行”，下面说明原因；库存规则不受影响', async () => {
    await open()
    await click(block('overview').querySelector('[data-source="SRC-WX"]')!)

    expect(block('overview').querySelector('[data-source="SRC-WX"]')!.className).toContain('on')
    expect(text(block('rules').querySelector('.card-title small'))).toBe('SRC-WX · 日汇总模式 · 共 5 个条件')
    expect(execTags()).toEqual([...Array(4).fill('ERP 端与平台双重执行'), '仅 ERP 端执行'])
    expect(role('exec-tip')!.className).toContain('orange')
    expect(text(role('exec-tip'))).toContain('日汇总模式下的执行位置：“单笔吨位上下限”“单笔数量上下限”标为仅 ERP 端执行。')

    await switchType('INVENTORY')
    expect(execTags()).toEqual(Array(3).fill('ERP 端与平台双重执行'))
    expect(role('exec-tip')!.className).toContain('green')
  })

  it('整页只调上传条件规则自己的接口、上传粒度和企业画像的可选项，不取任何业务数值', async () => {
    await open()
    expect([...new Set(calls.map((c) => c.id))].sort()).toEqual(
      ['getDownstreamListing', 'getDownstreamListingOptions', 'getDownstreamUploadRule', 'listDownstreamUploadRuleDimensions', 'listDownstreamUploadRuleVersions', 'listDownstreamUploadSettingGrains'].sort(),
    )
    expect(callsOf('listDownstreamUploadSettingGrains').map((c) => c.query)).toEqual([{ env: 'PROD' }])
  })
})

// ---------------------------------------------------------------- 添加、替换、删除、放弃

describe('上传条件规则：改条件', () => {
  it('添加条件：维度照原型的顺序；选了取值才有预览、才能点；确认后整份条件存成草稿，新条件标“新增，未保存”', async () => {
    await open()
    await openAdd()
    expect(openTitles()).toEqual(['添加条件'])
    expect(optionLabels('dim')).toEqual(SALES_DIM_NAMES)
    await choose('dim', 'CUSTOMER_TYPE')
    expect(text(role('preview', dialog()))).toBe('请选择取值')
    expect(button('添加到规则', dialog()).disabled).toBe(true)

    await setRadio(addDlg(), 0, 'EXCLUDE')
    await choose('values', ['贸易商'])
    expect(text(role('preview', dialog()))).toBe('排除：客户类型 为 贸易商')
    expect(role('replace-tip', dialog())).toBeNull()
    await click(button('添加到规则', dialog()))

    const body = lastBody<{ dataType: string; conditions: UploadRuleConditionInput[] }>('putDownstreamUploadRuleDraft')
    expect(body.dataType).toBe('SALES')
    expect(body.conditions).toHaveLength(6)
    expect(body.conditions.at(-1)).toEqual({ mode: 'EXCLUDE', dim: 'CUSTOMER_TYPE', op: 'IN', values: ['贸易商'], labels: ['贸易商'] })
    expect(body.conditions.every((c) => !('text' in c))).toBe(true)
    expect(openTitles()).toEqual([])
    expect(messages()).toContain('条件已添加到规则草稿，保存前需试算')
    expect(conditions()).toEqual([...SALES_V6, '排除：客户类型为贸易商新增，未保存'])
    expect(all('.natural-rule.added', block('rules'))).toHaveLength(1)
    expect(text(role('dirty-tip'))).toBe('有未保存的修改：销售规则新增 1 个条件。修改尚未生效，保存前必须经过试算预览。放弃修改')
    expect(button('试算并保存', head()).disabled).toBe(false)
    /* 还没有保存，现在执行的还是 v6 */
    expect(text(role('version'))).toContain('当前生效版本 v6')
  })

  it('选到规则里已经有的那一格：带出原来的取值，说明确认后是替换；后端规定同一格只能有一条', async () => {
    await open()
    await openAdd()

    /* 打开默认是“只上传 · 大类”，规则里已经有 */
    expect(text(role('replace-tip', dialog()))).toBe('规则里已经有一条“只上传 大类 属于 配套辅材、建筑钢材、热轧板卷”。同一种条件类型下，同一个维度的同一种运算只能有一条：这里带出了它的取值，确认后替换它。')
    expect(selectOf('values').props('modelValue')).toEqual(['AUX_MATERIAL', 'CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL'])
    expect(hasButton('替换原条件', dialog())).toBe(true)

    /* 换成排除：那一格是空的，带出来没动过的取值清掉，不带过去 */
    await setRadio(addDlg(), 0, 'EXCLUDE')
    expect(selectOf('values').props('modelValue')).toEqual([])
    expect(role('replace-tip', dialog())).toBeNull()
    await setRadio(addDlg(), 0, 'INCLUDE')
    expect(selectOf('values').props('modelValue')).toEqual(['AUX_MATERIAL', 'CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL'])

    await choose('values', ['CONSTRUCTION_STEEL'])
    expect(text(role('preview', dialog()))).toBe('只上传：大类 属于 建筑钢材')
    await click(button('替换原条件', dialog()))

    const body = lastBody<{ conditions: UploadRuleConditionInput[] }>('putDownstreamUploadRuleDraft')
    expect(body.conditions).toHaveLength(5)
    expect(body.conditions.filter((c) => c.dim === 'CATEGORY')).toEqual([{ mode: 'INCLUDE', dim: 'CATEGORY', op: 'IN', values: ['CONSTRUCTION_STEEL'], labels: ['建筑钢材'] }])
    expect(messages()).toContain('条件已替换，保存前需试算')
    expect(conditions()[0]).toBe('只上传：大类属于建筑钢材新增，未保存')
    expect(text(role('dirty-tip'))).toContain('销售规则新增 1 个条件、移除 1 个条件')
  })

  it('大类、品牌的可选项来自企业画像的选项；品名、材质、仓库没有可选项的来源，自己填编码，照存不带名称（OQ-337）', async () => {
    await open()
    await openAdd()
    const options = await mockData<{ categories: { name: string }[]; brands: { name: string }[] }>('getDownstreamListingOptions')

    expect(optionLabels('values')).toEqual(options.categories.map((c) => c.name))
    expect(selectOf('values').props('allowCreate')).toBe(false)
    await choose('dim', 'MILL')
    expect(optionLabels('values')).toEqual(options.brands.map((b) => b.name))

    for (const [dim, hint] of [['PRODUCT', '填品名编码'], ['MATERIAL', '填标准牌号'], ['WAREHOUSE', '填 ERP 上传时用的仓库编码']] as const) {
      await choose('dim', dim)
      await setRadio(addDlg(), 0, 'EXCLUDE')
      expect(selectOf('values').props('allowCreate'), dim).toBe(true)
      expect(optionLabels('values'), dim).toEqual([])
      expect(text(role('free-entry', dialog())), dim).toContain(hint)
    }

    await choose('dim', 'PRODUCT')
    await choose('values', ['REBAR', ' WIRE_ROD '])
    expect(text(role('preview', dialog()))).toBe('排除：品名 属于 REBAR、WIRE_ROD')
    await click(button('添加到规则', dialog()))
    expect(lastBody<{ conditions: UploadRuleConditionInput[] }>('putDownstreamUploadRuleDraft').conditions.at(-1)).toEqual({ mode: 'EXCLUDE', dim: 'PRODUCT', op: 'IN', values: ['REBAR', 'WIRE_ROD'] })
  })

  it('企业画像的选项没有取到：大类、品牌也改成自己填编码，不拦着，不另外提示', async () => {
    fault = { code: 5001, operationId: 'getDownstreamListingOptions' }
    await open()
    await openAdd()
    await choose('dim', 'MILL')
    await setRadio(addDlg(), 0, 'INCLUDE')

    expect(selectOf('values').props('allowCreate')).toBe(true)
    expect(text(role('free-entry', dialog()))).toBe('这一项的可选项没有取到，可以直接填编码，输入后回车。')
    expect(errors).toEqual([])
  })

  it('流向地：先选省，再选省或市；名称带上省，取值是 6 位行政区划代码', async () => {
    await open()
    await openAdd()
    await choose('dim', 'DEST_REGION')
    const provinces = await mockData<{ items: { regionCode: string; name: string }[] }>('listDownstreamListingRegions', { params: {} })
    const province = provinces.items[0]
    const cities = await mockData<{ items: { regionCode: string; name: string }[] }>('listDownstreamListingRegions', { params: { provinceCode: province.regionCode } })

    expect(optionLabels('province')).toEqual(provinces.items.map((p) => p.name))
    await choose('province', province.regionCode)
    expect(callsOf('listDownstreamListingRegions').map((c) => c.query)).toEqual([{}, { provinceCode: province.regionCode }])
    expect(optionLabels('values')).toEqual([province.name, ...cities.items.map((c) => `${province.name} · ${c.name}`)])

    await choose('values', [cities.items[0].regionCode])
    expect(text(role('preview', dialog()))).toBe(`只上传：流向地 属于 ${province.name} · ${cities.items[0].name}`)
    await click(button('添加到规则', dialog()))
    expect(lastBody<{ conditions: UploadRuleConditionInput[] }>('putDownstreamUploadRuleDraft').conditions).toContainEqual({
      mode: 'INCLUDE', dim: 'DEST_REGION', op: 'IN', values: [cities.items[0].regionCode], labels: [`${province.name} · ${cities.items[0].name}`],
    })
  })

  it('数值类的条件：单笔吨位默认做排除、有大于和小于；规格范围说明只对哪个模板生效；业务日期只能做“只上传”', async () => {
    await open()
    await click(block('overview').querySelector('[data-source="SRC-WX"]')!)
    await openAdd()

    await choose('dim', 'LINE_WEIGHT')
    /* 规则里已经有“排除 单笔吨位 大于 500”：带出 500；换成“小于”是空着的一格，回到默认的 300 */
    expect(addDlg().findComponent(ElInputNumber).props('modelValue')).toBe(500)
    expect(text(role('erp-only-tip', dialog()))).toContain('SRC-WX 为日汇总模式，该条件仅 ERP 端执行')
    await setRadio(addDlg(), 1, 'LT')
    expect(addDlg().findComponent(ElInputNumber).props('modelValue')).toBe(300)
    expect(text(role('preview', dialog()))).toBe('排除：单笔吨位 小于 300 吨')

    await choose('dim', 'THICKNESS')
    expect(role('erp-only-tip', dialog())).toBeNull()
    expect(addDlg().findAllComponents(ElInputNumber).map((n) => n.props('modelValue'))).toEqual([2, 6])
    expect(text(role('preview', dialog()))).toBe('排除：厚度 介于 2–6 mm（只对板材生效）')
    expect(text(dialog())).toContain('只对板材模板的品名生效，其他品类不受这个条件影响。按原始值判断（左闭右开），与平台的分段无关。')
    addDlg().findAllComponents(ElInputNumber)[1].vm.$emit('update:modelValue', 1)
    await settle()
    expect(button('添加到规则', dialog()).disabled).toBe(true)

    await choose('dim', 'NEG_TOLERANCE_PCT')
    expect(text(dialog())).toContain('型材的第二维度按品名固定，这个条件只对配置为负差段的品名生效。')

    await choose('dim', 'BIZ_DATE_FROM')
    expect(all('.el-radio-button', dialog()).map((b) => [text(b), b.querySelector('input')!.disabled])).toEqual([['只上传（白名单）', false], ['排除（黑名单）', true]])
    expect(addDlg().findComponent(ElDatePicker).props('modelValue')).toBe('2025-10-01')
    expect(hasButton('替换原条件', dialog())).toBe(true)
  })

  it('库存规则能用的条件里没有流向地、客户类型、单笔吨位、单笔数量', async () => {
    await open()
    await switchType('INVENTORY')
    await openAdd()

    const names = optionLabels('dim')
    expect(names).toHaveLength(14)
    expect(names.filter((n) => /流向地|客户类型|单笔/.test(n))).toEqual([])
  })

  it('删除条件、放弃修改：都是把整份条件交给存草稿的接口；放弃是换回现在执行的条件', async () => {
    await open()
    await click(all('[data-role="remove"]', block('rules'))[3])

    expect(lastBody<{ conditions: UploadRuleConditionInput[] }>('putDownstreamUploadRuleDraft').conditions.map((c) => c.dim)).toEqual(['CATEGORY', 'WAREHOUSE', 'BIZ_DATE_FROM', 'LINE_WEIGHT'])
    expect(conditions()).toEqual(SALES_V6.filter((c) => !c.includes('品牌')))
    expect(text(role('dirty-tip'))).toContain('销售规则移除 1 个条件')

    await click(button('放弃修改', block('rules')))

    expect(lastBody<{ conditions: UploadRuleConditionInput[] }>('putDownstreamUploadRuleDraft').conditions.map((c) => c.dim)).toEqual(['CATEGORY', 'WAREHOUSE', 'BIZ_DATE_FROM', 'MILL', 'LINE_WEIGHT'])
    expect(conditions()).toEqual(SALES_V6)
    expect(role('dirty-tip')).toBeNull()
    expect(messages()).toContain('已放弃未保存的修改')
    expect(button('试算并保存', head()).disabled).toBe(true)
  })

  it('存草稿被后端拒绝：提示由请求层统一给，窗口留着，条件不变', async () => {
    await open()
    await openAdd()
    await choose('dim', 'CUSTOMER_TYPE')
    await choose('values', ['终端'])
    fault = { code: 5001, operationId: 'putDownstreamUploadRuleDraft' }
    await click(button('添加到规则', dialog()))

    expect(errors.map((e) => e.code)).toEqual([5001])
    expect(openTitles()).toEqual(['添加条件'])
    expect(conditions()).toEqual(SALES_V6)
  })
})

// ---------------------------------------------------------------- 规则模板

describe('上传条件规则：规则模板', () => {
  const tpl = (key: string): HTMLButtonElement => button('套用模板', block('templates').querySelector(`[data-template="${key}"]`)!)

  it('套用前先确认，说明会替换草稿、不会立即生效；取消不发请求', async () => {
    await open()
    await click(tpl('all'))

    expect(text(box().querySelector('.el-message-box__title'))).toBe('套用规则模板')
    expect(text(box().querySelector('.el-message-box__message'))).toBe('套用模板“全量上传”将替换当前销售规则草稿中的全部条件。套用后不会立即生效，仍需试算并保存。')
    await confirmBox('取消')
    expect(callsOf('putDownstreamUploadRuleDraft')).toEqual([])
  })

  it('全量上传：草稿里一个条件都没有，页面写“未设置任何条件”', async () => {
    await open()
    await click(tpl('all'))
    await confirmBox('套用')

    expect(lastBody('putDownstreamUploadRuleDraft')).toEqual({ dataType: 'SALES', conditions: [] })
    expect(text(role('rules-empty'))).toBe('未设置任何条件：销售数据全量上传。添加条件')
    expect(text(block('rules').querySelector('.card-title small'))).toBe('SRC-HQ · 行级模式 · 全量上传')
    expect(text(role('dirty-tip'))).toContain('销售规则移除 5 个条件')
    expect(messages()).toContain('已套用模板“全量上传”，请试算后保存')
  })

  it('仅建材：只上传大类为建筑钢材；仅指定品牌：默认是本企业画像里的代理品牌', async () => {
    await open()
    await click(tpl('build'))
    await confirmBox('套用')
    expect(lastBody('putDownstreamUploadRuleDraft')).toEqual({ dataType: 'SALES', conditions: [{ mode: 'INCLUDE', dim: 'CATEGORY', op: 'IN', values: ['CONSTRUCTION_STEEL'], labels: ['建筑钢材'] }] })
    expect(conditions()).toEqual(['只上传：大类属于建筑钢材新增，未保存'])

    const mine = await mockData<ListingMine>('getDownstreamListing')
    const brands = mine.profile!.brands
    await click(tpl('brand'))
    await confirmBox('套用')
    expect(lastBody('putDownstreamUploadRuleDraft')).toEqual({ dataType: 'SALES', conditions: [{ mode: 'INCLUDE', dim: 'MILL', op: 'IN', values: brands.map((b) => b.brandCode), labels: brands.map((b) => b.name) }] })
  })

  it('仅指定仓库：仓库是企业自己的编码，没有清单可以默认——打开窗口填，确认后整份替换', async () => {
    await open()
    await click(tpl('wh'))
    await confirmBox('套用')

    expect(openTitles()).toEqual(['套用模板：仅指定仓库'])
    expect(selectOf('dim').props('modelValue')).toBe('WAREHOUSE')
    /* 整份替换：规则里原来的仓库条件不带出来 */
    expect(selectOf('values').props('modelValue')).toEqual([])
    expect(role('replace-tip', dialog())).toBeNull()
    await choose('values', ['WH01'])
    await click(button('套用', dialog()))

    expect(lastBody('putDownstreamUploadRuleDraft')).toEqual({ dataType: 'SALES', conditions: [{ mode: 'INCLUDE', dim: 'WAREHOUSE', op: 'IN', values: ['WH01'] }] })
    expect(messages()).toContain('已套用模板，请试算后保存')
  })

  it('画像里没有代理品牌：仅指定品牌也是打开窗口选', async () => {
    const mine = await mockData<ListingMine>('getDownstreamListing')
    override = (req) => (req.operationId === 'getDownstreamListing' ? { ...mine, profile: { ...mine.profile!, brands: [] } } : undefined)
    await open()

    expect(text(block('templates').querySelector('[data-template="brand"] p'))).toBe('只上传指定品牌的数据。套用时选择品牌。')
    await click(tpl('brand'))
    await confirmBox('套用')
    expect(openTitles()).toEqual(['套用模板：仅指定品牌'])
    expect(callsOf('putDownstreamUploadRuleDraft')).toEqual([])
  })
})

// ---------------------------------------------------------------- 试算并保存

describe('上传条件规则：试算并保存', () => {
  it('销售规则（mock 里算得出来的样子）：本次修改、三个指标、钢材和非钢材分列的明细、对报送达标的影响', async () => {
    await open()
    await addCondition('EXCLUDE', 'CATEGORY', ['HOT_ROLLED_COIL'])
    const dlg = await openTrial()

    expect(openTitles()).toEqual(['试算预览与保存'])
    expect(callsOf('trialDownstreamUploadRuleDraft').map((c) => c.body)).toEqual([{ dataType: 'SALES' }])
    expect(text(role('changes', dlg))).toBe('本次修改（销售规则）＋ 新增条件：排除 大类 为 热轧板卷')
    expect(all('.stat', role('impact-stats', dlg)!).map((s) => text(s))).toEqual(['将不再上传的条数355条', '将不再上传的吨位2,191吨', '占近 7 日已上传18.6%'])
    expect(text(role('impact-text', dlg))).toBe('按新规则，近 7 日（2026-11-17 至 2026-11-23）已上传数据中：钢材 · 吨 将有 355 条、2,191 吨不再上传；非钢材 · 数量 将有 0 条、0 个不再上传。两者分列，不合并。')
    const steel = all('tr', role('steel-table', dlg)!).map((tr) => all('th,td', tr).map((c) => text(c)))
    expect(steel[0]).toEqual(['大类', '品名', '近 7 日已上传（条）', '近 7 日已上传（吨）', '不再上传（条）', '不再上传（吨）'])
    expect(steel.slice(1)).toEqual([
      ['建筑钢材', '螺纹钢', '1,190', '7,350', '0', '0'],
      ['建筑钢材', '盘螺', '263', '1,624', '0', '0'],
      ['建筑钢材', '高线', '95', '587', '0', '0'],
      ['热轧板卷', '热轧卷板', '254', '1,567', '254', '1,567'],
      ['热轧板卷', '热轧带钢', '101', '624', '101', '624'],
      ['钢材合计', '1,903', '11,752', '355', '2,191'],
    ])
    expect(all('tbody tr', role('non-steel-table', dlg)!).map((tr) => all('td', tr).map((c) => text(c)))).toEqual([['配套辅材', '钢筋连接套筒', '个', '32', '10,500', '0', '0']])
    expect(role('no-data', dlg)!.className).toContain('green')
    expect(text(role('no-data', dlg))).toBe('对报送达标的影响：此规则下有多少天没有可报送的数据估算 只有本企业可见 按新规则估算，近 30 日（2026-10-25 至 2026-11-23）中：没有可报送的销售数据 0 天；没有可报送的库存快照 0 天；两者都没有的有 0 天。这 30 日里有 22 个应报送日。每天都有可报送的数据，本次修改不影响报送达标。')
    expect([role('impact-unavailable', dlg), role('no-data-unavailable', dlg), role('removed-tip', dlg), role('erp-only-tip', dlg)]).toEqual([null, null, null, null])
    /* 上传样例文件试算还没有做：写出来但不是链接，停上去有说明 */
    expect(role('file-trial', dlg)!.tagName).toBe('SPAN')
    expect(role('file-trial', dlg)!.title).toBe(WAITING.fileTrial)
  })

  it('对报送达标的影响：只有一类数据有空日是蓝色的说明；两类都没有的日子大于 0 是橙色的，写明其中多少天是应报送日、将计为缺报；企业标了无库存经营时不显示', async () => {
    await open()
    await addCondition('EXCLUDE', 'CATEGORY', ['HOT_ROLLED_COIL'])
    const real = await mockData<UploadRuleTrial>('trialDownstreamUploadRuleDraft', { body: { dataType: 'SALES' } })
    let noData: UploadRuleTrial['noData'] = { ...real.noData, salesDays: 4 }
    override = (req) => (req.operationId === 'trialDownstreamUploadRuleDraft' ? { ...real, noData } : undefined)

    let dlg = await openTrial()
    expect(role('no-data', dlg)!.className).toContain('blue')
    expect(text(role('no-data', dlg))).toContain('没有可报送的销售数据 4 天；没有可报送的库存快照 0 天；两者都没有的有 0 天。这 30 日里有 22 个应报送日。另一类数据每天仍有可报送的内容，这些日子仍算报送（库存快照或销售数据任一即可）。')
    await click(button('取消', dlg))

    noData = { ...real.noData, salesDays: 9, inventoryDays: 30, bothDays: 9, bothDueDays: 7 }
    dlg = await openTrial()
    expect(role('no-data', dlg)!.className).toContain('orange')
    expect(text(role('no-data', dlg))).toContain('没有可报送的销售数据 9 天；没有可报送的库存快照 30 天；两者都没有的有 9 天，其中约 7 天是应报送日、将计为缺报。这 30 日里有 22 个应报送日。可能影响报送达标。当日有实际数据才算报送，被上传条件全部过滤掉的日子计为缺报，不能用申报代替。与你有带动关系的厂家只看到达标或未达标，看不到原因，也看不到你设了什么条件。')
    await click(button('取消', dlg))

    noData = { ...real.noData, hidden: true }
    dlg = await openTrial()
    expect([role('no-data', dlg), role('no-data-unavailable', dlg)]).toEqual([null, null])
    expect(role('impact-stats', dlg)).not.toBeNull()
  })

  it('库存规则（后端现在真实的样子）：两项都写“现在算不了”和原因，一个数都不显示，不显示 0', async () => {
    await open()
    await switchType('INVENTORY')
    await addCondition('EXCLUDE', 'CATEGORY', ['HOT_ROLLED_COIL'])
    const dlg = await openTrial()

    expect(text(role('changes', dlg))).toBe('本次修改（库存规则）＋ 新增条件：排除 大类 为 热轧板卷')
    expect(text(role('impact-unavailable', dlg))).toBe(`近 7 日已上传的库存快照里有多少不再上传：${TRIAL_UNAVAILABLE}`)
    expect(text(role('no-data-unavailable', dlg))).toBe(`对报送达标的影响：此规则下有多少天没有可报送的数据 只有本企业可见${NO_DATA_UNAVAILABLE}`)
    expect([role('impact-stats', dlg), role('impact-text', dlg), role('steel-table', dlg), role('non-steel-table', dlg), role('no-data', dlg)]).toEqual([null, null, null, null, null])
    expect(all('.big-num, .stat, .num, table', dlg.querySelector('.el-dialog__body')!)).toEqual([])
    /* 窗口里除了“近 7 日”和说明里引的“0 条”，没有别的数 */
    const shown = text(dlg.querySelector('.el-dialog__body')).replace(TRIAL_UNAVAILABLE, '').replace(NO_DATA_UNAVAILABLE, '')
    expect(shown.match(/\d[\d,.]*/g)).toEqual(['7'])
    /* 算不了也能往下走 */
    expect(button('下一步：选择生效时间', dlg).disabled).toBe(false)
  })

  it('次日 00:00 生效（默认）：生成待生效的版本；回到页面有待生效的说明、不能再改、版本历史里可以撤销；上传量减少得多时提醒更新覆盖声明', async () => {
    await open()
    await addCondition('EXCLUDE', 'CATEGORY', ['HOT_ROLLED_COIL'])
    const dlg = await openTrial()
    await click(button('下一步：选择生效时间', dlg))

    expect(all('.el-radio', dlg).map((r) => text(r))).toEqual([`次日 00:00 生效（${dayAfter(1)} 00:00，推荐）`, '立即生效', '指定时间'])
    expect(trialDlg().findComponent(ElRadioGroup).props('modelValue')).toBe('NEXT_DAY')
    expect(trialDlg().findComponent(ElDatePicker).props('disabled')).toBe(true)
    expect(noteInput().props('modelValue')).toBe('')
    expect(text(role('cover-tip', dlg))).toBe('本次变更将使上传量减少约 18.6%，覆盖范围明显变化。保存后请同步更新名录中的“数据覆盖声明”，让厂家知情。名称可见性设置 ›')
    expect(text(dlg.querySelector('.tip-box.blue'))).toContain('规则变更只影响生效后上传的数据')

    await click(button('确认并生成新版本', dlg))

    expect(lastBody('saveDownstreamUploadRuleDraft')).toEqual({ dataType: 'SALES', timing: 'NEXT_DAY' })
    expect(text(dlg.querySelector('.el-result__title'))).toBe('已生成新版本 v7')
    expect(text(dlg.querySelector('.el-result__subtitle'))).toBe('新版本将于 2026-11-25 00:00 生效，在此之前仍按 v6 执行')
    await click(button('完成', dlg))
    expect(openTitles()).toEqual([])

    expect(flat(role('version'))).toBe(squash('当前生效版本 v6 生效时间 2026-11-10 00:00 · 修改人 陈海峰 v7 待生效，将于 2026-11-25 00:00 生效'))
    expect(text(role('locked-tip'))).toBe('v7 待生效，将于 2026-11-25 00:00 生效，在此之前仍按 v6 执行。要再修改销售规则，先在版本历史里撤销它。')
    expect(role('dirty-tip')).toBeNull()
    /* 页面上列的是待生效的那一版的条件 */
    expect(conditions()).toHaveLength(6)
    expect(conditions()).toContain('排除：大类为热轧板卷')
    expect(all('.natural-rule.added', block('rules'))).toHaveLength(0)
    expect(all<HTMLButtonElement>('button', head()).map((b) => [text(b), b.disabled])).toEqual([['规则模板', false], ['添加条件', true], ['试算并保存', true]])
    expect(all<HTMLButtonElement>('[data-role="remove"]', block('rules')).every((b) => b.disabled)).toBe(true)
    expect(all<HTMLButtonElement>('button', block('templates')).every((b) => b.disabled)).toBe(true)
    const history = rows(block('history'))
    expect([history[0][0], history[0][5], history[0][6]]).toEqual(['v7', '待生效', '撤销'])
    expect(history[0][4]).toBe('新增排除“大类 为 热轧板卷”')
    expect(all<HTMLButtonElement>('button', block('history')).filter((b) => text(b) === '回滚到此版本').every((b) => b.disabled)).toBe(true)
    expect(text(role('cover-alert'))).toContain('本次规则变更使上传覆盖范围明显变化。厂家在名录中看到的“数据覆盖声明”应与实际一致，请同步更新。去更新覆盖声明 ›')
    /* 库存规则不受影响，照样能改 */
    await switchType('INVENTORY')
    expect(role('locked-tip')).toBeNull()
    expect(button('添加条件', head()).disabled).toBe(false)
  })

  it('立即生效、带变更说明：新版本马上生效，版本历史里说明接在摘要后面；试算算不了时不提醒覆盖声明', async () => {
    await open()
    await switchType('INVENTORY')
    await addCondition('EXCLUDE', 'CATEGORY', ['HOT_ROLLED_COIL'])
    const dlg = await openTrial()
    await click(button('下一步：选择生效时间', dlg))
    expect(role('cover-tip', dlg)).toBeNull()
    await setRadio(trialDlg(), 0, 'NOW')
    noteInput().vm.$emit('update:modelValue', '  热轧板卷改由分公司上传  ')
    await settle()
    await click(button('确认并生成新版本', dlg))

    expect(lastBody('saveDownstreamUploadRuleDraft')).toEqual({ dataType: 'INVENTORY', timing: 'NOW', note: '热轧板卷改由分公司上传' })
    expect(text(dlg.querySelector('.el-result__title'))).toBe('已生成新版本 v5')
    expect(text(dlg.querySelector('.el-result__subtitle'))).toBe('新版本已立即生效')
    await click(button('完成', dlg))
    expect(text(role('version'))).toContain('当前生效版本 v5')
    expect(role('pending')).toBeNull()
    expect(role('locked-tip')).toBeNull()
    expect(rows(block('history')).slice(0, 2).map((r) => [r[0], r[4], r[5], r[6]])).toEqual([
      ['v5', '新增排除“大类 为 热轧板卷”（说明：热轧板卷改由分公司上传）', '生效中', '—'],
      ['v4', '新增排除“品牌 为 北辰”', '已失效', '回滚到此版本'],
    ])
    expect(role('cover-alert')).toBeNull()
  })

  it('指定时间生效：默认是后天零点，选的时间按北京时间交给后端', async () => {
    await open()
    await addCondition('EXCLUDE', 'CUSTOMER_TYPE', ['贸易商'])
    const dlg = await openTrial()
    await click(button('下一步：选择生效时间', dlg))
    /* 排除贸易商在 mock 里按不影响算：减少 0%，不提醒覆盖声明 */
    expect(role('cover-tip', dlg)).toBeNull()
    await setRadio(trialDlg(), 0, 'AT')
    const picker = trialDlg().findComponent(ElDatePicker)
    expect(picker.props('modelValue')).toBe(`${dayAfter(2)} 00:00`)
    expect(picker.props('disabled')).toBe(false)
    picker.vm.$emit('update:modelValue', '2026-12-20 08:30')
    await settle()
    await click(button('确认并生成新版本', dlg))

    expect(lastBody('saveDownstreamUploadRuleDraft')).toEqual({ dataType: 'SALES', timing: 'AT', effectiveAt: '2026-12-20T08:30:00+08:00' })
    expect(text(dlg.querySelector('.el-result__subtitle'))).toBe('新版本将于 2026-12-20 08:30 生效，在此之前仍按 v6 执行')
    await click(button('完成', dlg))
    expect(role('cover-alert')).toBeNull()
  })

  it('移除了条件：说明放宽的部分试算不出来；日汇总的来源系统下新增单笔吨位的条件：说明只在 ERP 端执行', async () => {
    await open()
    await click(all('[data-role="remove"]', block('rules'))[4])
    await openAdd()
    await choose('dim', 'LINE_WEIGHT')
    await setRadio(addDlg(), 1, 'LT')
    await click(button('添加到规则', dialog()))
    const dlg = await openTrial()

    expect(text(role('changes', dlg))).toBe('本次修改（销售规则）＋ 新增条件：排除 单笔吨位 小于 300 吨－ 移除条件：排除 单笔吨位 大于 500 吨')
    expect(text(role('removed-tip', dlg))).toBe('移除条件会放宽上传范围：原先被过滤的数据平台没有留存，无法试算将新增多少，生效后可在每日汇总中查看实际变化。')
    expect(text(role('erp-only-tip', dlg))).toBe('本次新增的条件中有“仅 ERP 端执行”的条件（日汇总模式的 SRC-WX）。试算按平台已入库数据估算，实际效果取决于 ERP 端是否在汇总前执行。')
  })

  it('试算没有成功：说明并可以重新试算，不能往下走；保存被后端拒绝：提示，窗口留在选生效时间那一步', async () => {
    await open()
    await addCondition('EXCLUDE', 'CATEGORY', ['HOT_ROLLED_COIL'])
    fault = { code: 5002, operationId: 'trialDownstreamUploadRuleDraft' }
    const dlg = await openTrial()

    expect(text(role('trial-failed', dlg))).toBe('试算没有成功。重新试算')
    expect(button('下一步：选择生效时间', dlg).disabled).toBe(true)
    fault = null
    await click(button('重新试算', dlg))
    expect(role('impact-stats', dlg)).not.toBeNull()

    await click(button('下一步：选择生效时间', dlg))
    fault = { code: 5001, operationId: 'saveDownstreamUploadRuleDraft' }
    await click(button('确认并生成新版本', dlg))
    expect(errors.map((e) => e.code)).toEqual([5002, 5001])
    expect(dlg.querySelector('.el-result')).toBeNull()
    expect(hasButton('确认并生成新版本', dlg)).toBe(true)
    expect(flat(role('version'))).toBe(squash('当前生效版本 v6 生效时间 2026-11-10 00:00 · 修改人 陈海峰'))
  })

  it('试算要等的时候：窗口里写“正在试算…”，不能往下走', async () => {
    await open()
    await addCondition('EXCLUDE', 'CATEGORY', ['HOT_ROLLED_COIL'])
    delay = 150
    await click(button('试算并保存', head()))

    expect(text(role('trial-loading', dialog()))).toContain('正在试算…')
    expect(button('下一步：选择生效时间', dialog()).disabled).toBe(true)
    await sleep(200)
    await settle()
    expect(role('trial-loading', dialog())).toBeNull()
  })

  it('两种规则都改了：提示里两种都写；在没有改的页签上点试算并保存，换到改过的那个页签去试算', async () => {
    await open()
    await addCondition('EXCLUDE', 'CUSTOMER_TYPE', ['贸易商'])
    await switchType('INVENTORY')
    expect(text(role('dirty-tip'))).toContain('有未保存的修改：销售规则新增 1 个条件。')
    const dlg = await openTrial()
    expect(text(role('changes', dlg))).toContain('本次修改（销售规则）')
    expect(text(block('rules').querySelector('.card-title > span'))).toContain('销售数据上传条件')
    await click(button('取消', dlg))

    await switchType('INVENTORY')
    await click(all('[data-role="remove"]', block('rules'))[2])
    expect(text(role('dirty-tip'))).toContain('有未保存的修改：销售规则新增 1 个条件；库存规则移除 1 个条件。')
    await click(button('放弃修改', block('rules')))
    expect(callsOf('putDownstreamUploadRuleDraft').slice(-2).map((c) => (c.body as { dataType: string }).dataType)).toEqual(['SALES', 'INVENTORY'])
    expect(role('dirty-tip')).toBeNull()
  })
})

// ---------------------------------------------------------------- 版本历史：撤销、回滚

describe('上传条件规则：撤销待生效的版本、回滚', () => {
  async function withPending(): Promise<void> {
    const current = (await mockData<UploadRuleOverview>('getDownstreamUploadRule', { params: { dataType: 'SALES' } })).effective!.conditions.map(({ text: _t, ...c }) => c)
    await callMock(mocks, 'putDownstreamUploadRuleDraft', { body: { dataType: 'SALES', conditions: [...current, NO_COIL] } })
    await callMock(mocks, 'trialDownstreamUploadRuleDraft', { body: { dataType: 'SALES' } })
    await callMock(mocks, 'saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'NEXT_DAY' } })
  }

  it('撤销：先确认，说明撤销后继续按哪一版执行、内容留在草稿里；取消不发请求', async () => {
    await withPending()
    await open()
    expect(text(role('pending'))).toBe('v7 待生效，将于 2026-11-25 00:00 生效')
    await click(button('撤销', block('history')))

    expect(text(box().querySelector('.el-message-box__title'))).toBe('撤销待生效版本')
    expect(text(box().querySelector('.el-message-box__message'))).toBe('撤销后 v7 不会生效，继续按 v6 执行。它的内容会留在草稿里，可以接着改，也可以放弃修改。')
    await confirmBox('取消')
    expect(callsOf('cancelDownstreamUploadRuleVersion')).toEqual([])
    expect(role('pending')).not.toBeNull()
  })

  it('确认撤销：待生效的版本没有了，它的内容变回草稿（有未保存的修改），又可以改了', async () => {
    await withPending()
    await open()
    const pendingId = (await mockData<UploadRuleOverview>('getDownstreamUploadRule', { params: { dataType: 'SALES' } })).pending!.versionId
    await click(button('撤销', block('history')))
    await confirmBox('确认撤销')

    expect(callsOf('cancelDownstreamUploadRuleVersion').map((c) => c.path)).toEqual([{ versionId: pendingId }])
    expect(messages()).toContain('v7 已撤销')
    expect([role('pending'), role('locked-tip')]).toEqual([null, null])
    expect(text(role('dirty-tip'))).toContain('销售规则新增 1 个条件')
    expect(conditions()).toContain('排除：大类为热轧板卷新增，未保存')
    expect(rows(block('history')).map((r) => r[0])).toEqual(['v6', 'v5', 'v4', 'v3', 'v2', 'v1'])
    expect(button('添加条件', head()).disabled).toBe(false)
    expect(button('试算并保存', head()).disabled).toBe(false)
  })

  it('撤销被后端拒绝（刚好已经生效）：提示，重新取一遍', async () => {
    await withPending()
    await open()
    fault = { code: 5001, operationId: 'cancelDownstreamUploadRuleVersion' }
    const before = callsOf('getDownstreamUploadRule').length
    await click(button('撤销', block('history')))
    await confirmBox('确认撤销')

    expect(errors.map((e) => e.code)).toEqual([5001])
    expect(callsOf('getDownstreamUploadRule').length).toBe(before + 1)
    expect(role('pending')).not.toBeNull()
  })

  it('回滚：先确认，说明是生成草稿、试算保存以后才生效；确认后页面上是那个版本的条件，等着试算', async () => {
    await open()
    const v4 = (await mockData<UploadRuleVersionPage>('listDownstreamUploadRuleVersions', { params: { dataType: 'SALES' } })).items.find((v) => v.versionNo === 4)!
    await click(all<HTMLButtonElement>('button', block('history')).filter((b) => text(b) === '回滚到此版本')[1])

    expect(text(box().querySelector('.el-message-box__title'))).toBe('回滚到 v4')
    expect(text(box().querySelector('.el-message-box__message'))).toBe('将以 v4 的规则内容生成销售规则的草稿。草稿试算并保存以后才生成新版本、才会生效。回滚只影响生效后上传的数据，已上传的历史数据不变。')
    await confirmBox('确认回滚')

    expect(callsOf('rollbackDownstreamUploadRuleVersion').map((c) => c.path)).toEqual([{ versionId: v4.versionId }])
    expect(messages()).toContain('已按 v4 的内容生成草稿，请试算后保存')
    expect(conditions()).toEqual(SALES_V6.slice(0, 3))
    expect(text(role('dirty-tip'))).toContain('销售规则移除 2 个条件')
    /* 还没有生成新版本 */
    expect(text(role('version'))).toContain('当前生效版本 v6')
    expect(rows(block('history'))).toHaveLength(6)

    const dlg = await openTrial()
    await click(button('下一步：选择生效时间', dlg))
    await setRadio(trialDlg(), 0, 'NOW')
    await click(button('确认并生成新版本', dlg))
    await click(button('完成', dlg))
    const newest = rows(block('history'))[0]
    expect([newest[0], newest[4]]).toEqual(['v7', '回滚到 v4：移除排除“品牌 为 北辰”；移除排除“单笔吨位 大于 500 吨”'])
  })

  it('有没保存的修改时回滚：确认的话里说明现在的修改会被替换；取消不发请求', async () => {
    await open()
    await addCondition('EXCLUDE', 'CUSTOMER_TYPE', ['贸易商'])
    await click(all<HTMLButtonElement>('button', block('history')).filter((b) => text(b) === '回滚到此版本')[0])

    expect(text(box().querySelector('.el-message-box__message'))).toContain('将以 v5 的规则内容生成销售规则的草稿，现在没有保存的修改会被替换。')
    await confirmBox('取消')
    expect(callsOf('rollbackDownstreamUploadRuleVersion')).toEqual([])
  })

  it('版本历史一页一页取：还有下一页时给“加载更多”，带上游标接着取，取完按钮消失', async () => {
    const full = await mockData<UploadRuleVersionPage>('listDownstreamUploadRuleVersions', { params: { dataType: 'SALES' } })
    override = (req) => {
      if (req.operationId !== 'listDownstreamUploadRuleVersions' || (req.query as { dataType: string }).dataType !== 'SALES') return undefined
      return (req.query as { cursor?: string }).cursor === 'next-1' ? { items: full.items.slice(4) } : { items: full.items.slice(0, 4), nextCursor: 'next-1' }
    }
    await open()

    expect(rows(block('history')).map((r) => r[0])).toEqual(['v6', 'v5', 'v4', 'v3'])
    await click(role('history-more')!)
    expect(callsOf('listDownstreamUploadRuleVersions').at(-1)!.query).toEqual({ dataType: 'SALES', pageSize: 20, cursor: 'next-1' })
    expect(rows(block('history')).map((r) => r[0])).toEqual(['v6', 'v5', 'v4', 'v3', 'v2', 'v1'])
    expect(role('history-more')).toBeNull()
  })
})

// ---------------------------------------------------------------- 角色

describe('上传条件规则：按角色', () => {
  it('数据管理员和企业管理员一样能改', async () => {
    await open(['DN_DATA'])
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['规则模板', '添加条件', '试算并保存'])
    expect(all('[data-role="remove"]', block('rules'))).toHaveLength(5)
    expect(hasBlock('templates')).toBe(true)
    expect(role('readonly-tip')).toBeNull()
  })

  it('接口对接员只能看：没有添加、试算、删除、模板、回滚的入口，说明由谁来改；不去取改规则才用的可选项', async () => {
    await open(['DN_INTEGRATOR'])

    expect(all('.stp-page-head .actions button')).toEqual([])
    expect(all('button', block('rules'))).toEqual([])
    expect(text(role('readonly-tip'))).toBe(`${READONLY_TIP}。`)
    expect(conditions()).toEqual(SALES_V6)
    expect(hasBlock('templates')).toBe(false)
    expect(rows(block('history')).map((r) => r[6])).toEqual(Array(6).fill('—'))
    expect(all('button', block('history'))).toEqual([])
    expect(callsOf('getDownstreamListingOptions').length + callsOf('getDownstreamListing').length).toBe(0)
    /* 接口对接员进不了“已上传数据自查”“每日上传汇总”，那两处只写字不给链接；“上传设置”进得去 */
    expect(all('a', block('rules')).map((a) => text(a))).toEqual(['上传设置 · 价格与金额上传'])
    expect(all('a', block('layers'))).toEqual([])
  })

  it('接口对接员看有待生效的版本、有草稿的规则：看得到说明，没有撤销、放弃修改的入口', async () => {
    const current = (await mockData<UploadRuleOverview>('getDownstreamUploadRule', { params: { dataType: 'SALES' } })).effective!.conditions.map(({ text: _t, ...c }) => c)
    await callMock(mocks, 'putDownstreamUploadRuleDraft', { body: { dataType: 'INVENTORY', conditions: [] } })
    await callMock(mocks, 'putDownstreamUploadRuleDraft', { body: { dataType: 'SALES', conditions: [...current, NO_COIL] } })
    await callMock(mocks, 'trialDownstreamUploadRuleDraft', { body: { dataType: 'SALES' } })
    await callMock(mocks, 'saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'NEXT_DAY' } })
    await open(['DN_INTEGRATOR'])

    expect(role('locked-tip')).not.toBeNull()
    expect(rows(block('history'))[0].slice(5)).toEqual(['待生效', '—'])
    expect(text(role('dirty-tip'))).toBe('有未保存的修改：库存规则移除 3 个条件。修改尚未生效，保存前必须经过试算预览。')
    expect(all('button', block('rules'))).toEqual([])
  })

  it('后端说没有权限（1102）：交给请求层照统一的办法处理（转到无权限页），页面不自己另弹', async () => {
    fault = { code: 1102, operationId: 'getDownstreamUploadRule' }
    await open()

    expect(errors.map((e) => [e.code, e.kind])).toEqual([[1102, 'forbidden'], [1102, 'forbidden']])
    expect(role('rules-failed')).not.toBeNull()
  })
})

// ---------------------------------------------------------------- 只经营非钢材的企业

describe('上传条件规则：只经营非钢材的企业', () => {
  it('能用的条件里没有钢材的规格维度和单笔吨位；模板里没有“仅建材”', async () => {
    const STEEL_ONLY = ['DIAMETER', 'THICKNESS', 'WIDTH', 'WALL_THICKNESS', 'NEG_TOLERANCE_PCT', 'UNIT_WEIGHT_KG', 'LINE_WEIGHT']
    const sales = await mockData<UploadRuleDimensions>('listDownstreamUploadRuleDimensions', { params: { dataType: 'SALES' } })
    const stock = await mockData<UploadRuleDimensions>('listDownstreamUploadRuleDimensions', { params: { dataType: 'INVENTORY' } })
    const strip = (d: UploadRuleDimensions): UploadRuleDimensions => ({ ...d, nonSteelOnly: true, items: d.items.filter((i) => !STEEL_ONLY.includes(i.dim)) })
    override = (req) => (req.operationId === 'listDownstreamUploadRuleDimensions' ? strip((req.query as { dataType: string }).dataType === 'SALES' ? sales : stock) : undefined)
    await open()

    expect(all('[data-template]', block('templates')).map((t) => text(t.querySelector('h4')))).toEqual(['全量上传', '仅指定品牌', '仅指定仓库'])
    await openAdd()
    expect(optionLabels('dim')).toEqual(['大类', '品名', '材质', '计量类型', '品牌', '仓库', '仓库所在地', '流向地', '客户类型', '业务日期起点', '单笔数量上下限（非钢材）'])
    /* 规则里原来就有的“单笔吨位”条件（以前经营钢材时设的）照样读得出来 */
    expect(conditions()).toEqual(SALES_V6)
  })
})

// ---------------------------------------------------------------- 加载中、空数据、出错

describe('上传条件规则：加载中、空数据、出错', () => {
  it('加载中：条件卡片和版本历史各有加载的遮罩，取到以后消失', async () => {
    delay = 150
    await open()

    expect(block('rules').querySelector('.el-loading-mask')).not.toBeNull()
    expect(block('history').querySelector('.el-loading-mask')).not.toBeNull()
    expect(role('rules-empty')).toBeNull()
    expect(flat(role('version'))).toBe(squash('当前生效版本 —'))
    await sleep(250)
    await settle()
    expect(block('rules').querySelector('.el-loading-mask')).toBeNull()
    expect(block('history').querySelector('.el-loading-mask')).toBeNull()
    expect(conditions()).toEqual(SALES_V6)
  })

  it('从来没有设过规则：写明现在是全量上传，版本是“—”，版本历史是空的并说明；能直接添加条件', async () => {
    override = (req) => {
      if (req.operationId === 'getDownstreamUploadRule') return { dataType: (req.query as { dataType: string }).dataType, draftAdded: [], draftRemoved: [] }
      if (req.operationId === 'listDownstreamUploadRuleVersions') return { items: [] }
      return undefined
    }
    await open()

    expect(flat(role('version'))).toBe(squash('当前生效版本 — 销售规则还没有保存过，现在是全量上传'))
    expect(text(role('rules-empty'))).toBe('未设置任何条件：销售数据全量上传。添加条件')
    expect(text(role('history-empty'))).toBe('销售规则还没有保存过版本：没有设过规则时全量上传。')
    expect(button('试算并保存', head()).disabled).toBe(true)
    await click(role('rules-empty')!.querySelector('a')!)
    expect(openTitles()).toEqual(['添加条件'])
  })

  it('一个来源系统都没有（或上传粒度没有取到）：不列来源系统并说明，规则照常', async () => {
    fault = { code: 5001, operationId: 'listDownstreamUploadSettingGrains' }
    await open()

    expect(all('[data-source]')).toEqual([])
    expect(text(role('no-sources'))).toContain('还没有来源系统（或上传粒度没有取到）')
    expect(text(block('rules').querySelector('.card-title small'))).toBe('共 5 个条件')
    expect(conditions()).toEqual(SALES_V6)
    expect(errors).toEqual([])
  })

  it('出错：规则、版本历史各自说明没有取到，可以重新加载；改规则的入口点不了', async () => {
    fault = { code: 5002 }
    await open()

    expect(text(role('rules-failed'))).toBe('销售规则没有取到。重新加载')
    expect(text(role('history-failed'))).toBe('版本历史没有取到。重新加载')
    expect(button('添加条件', head()).disabled).toBe(true)
    expect(all<HTMLButtonElement>('button', block('templates')).every((b) => b.disabled)).toBe(true)
    expect(flat(role('version'))).toBe(squash('当前生效版本 —'))
    /* 固定的说明照常 */
    expect(hasBlock('modes')).toBe(true)

    fault = null
    await click(button('重新加载', block('rules')))
    expect(role('rules-failed')).toBeNull()
    expect(conditions()).toEqual(SALES_V6)
    expect(rows(block('history'))).toHaveLength(6)
  })

  it('能用的条件没有取到：规则照样读得出来；添加条件的窗口说明取不到', async () => {
    fault = { code: 5001, operationId: 'listDownstreamUploadRuleDimensions' }
    await open()

    expect(conditions()).toEqual(SALES_V6)
    await openAdd()
    expect(text(role('no-dims', dialog()))).toBe('能用的条件没有取到，关掉窗口后刷新页面再试。')
    expect(button('添加到规则', dialog()).disabled).toBe(true)
  })
})
