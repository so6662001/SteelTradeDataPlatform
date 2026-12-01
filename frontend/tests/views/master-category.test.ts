/* PG-O07 全品类主数据工作台（T-M1-13 的部分）：标题区、指标卡、全品类总览、统计维度模板、品名归属与计量单位、分段字典、
 * 大类变更、品类受理范围、主数据维护、生产厂家与品牌、变更日志，各个编辑弹窗的表单和校验，
 * 以及只读角色、加载中、出错、空数据几种状态。
 * T-M1-14 接上的部分（变更单、编辑器第二三步、规格归一、取值表、披露粒度、回补批次）在 master-category.*.test.ts 几个文件里。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路），mock 的示例数据是原型页面上的那些。 */
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElConfigProvider, ElDialog, ElMessage, ElMessageBox, ElSelect } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { closeOp } from '@/components/op-dialog'
import type { RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetMasterCategoryMock } from '@/mock/handlers/master-category'
import { resetMasterChangeMock } from '@/mock/handlers/master-change'
import { resetMasterDimensionMock } from '@/mock/handlers/master-dimension'
import { resetMasterMaterialMock } from '@/mock/handlers/master-material'
import { writeMockSession } from '@/mock/session-state'
import type { MockFault } from '@/mock/settings'
import { createMockTransport } from '@/mock/transport'
import { type ApiError, type InterceptedRequest, setApiErrorHandler, setRequestInterceptor } from '@/request'
import MasterCategory from '@/views/admin/master-category.vue'
import BandEditor from '@/views/admin/master-category/BandEditor.vue'
import EditorDialog from '@/views/admin/master-category/EditorDialog.vue'
import { WAITING, dateAfter } from '@/views/admin/master-category/text'
import { makeApp, resetApp, sessionOf } from '../helpers/app'
import { until } from './master-category.kit'

/** 发出去的请求：操作标识、路径和查询参数 */
const calls: { id: string; query: Record<string, unknown>; path: Record<string, unknown> }[] = []
/** 请求层交给统一错误处理的错误（应用里是在这里弹提示的） */
const errors: ApiError[] = []
let fault: MockFault | null = null
let delay = 0
/** 给了就由它先回；返回 undefined 的交给 mock */
let override: ((req: InterceptedRequest) => unknown) | null = null
let wrapper: VueWrapper | null = null
let router: Awaited<ReturnType<typeof makeApp>>['router'] | null = null

function ok(data: unknown): Response {
  return new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-test', data }), { status: 200 })
}

beforeEach(() => {
  resetMasterCategoryMock()
  resetMasterChangeMock()
  resetMasterDimensionMock()
  resetMasterMaterialMock()
  writeMockSession({ loggedIn: true, portal: 'admin' })
  calls.length = 0
  errors.length = 0
  fault = null
  delay = 0
  override = null
  const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => fault, delay: () => delay })
  setRequestInterceptor((req) => {
    calls.push({ id: req.operationId ?? '', query: { ...(req.query as Record<string, unknown> | undefined) }, path: { ...(req.pathParams as Record<string, unknown> | undefined) } })
    const mine = override?.(req)
    return mine === undefined ? transport(req) : Promise.resolve(ok(mine))
  })
  setApiErrorHandler((err) => void errors.push(err))
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  router = null
  closeOp()
  ElMessage.closeAll()
  ElMessageBox.close()
  setRequestInterceptor(null)
  setApiErrorHandler(null)
  resetApp()
})

async function settle(times = 8): Promise<void> {
  for (let i = 0; i < times; i++) {
    await flushPromises()
    await nextTick()
    await new Promise((r) => setTimeout(r, 0))
  }
}

const sleep = (ms: number): Promise<void> => new Promise((r) => setTimeout(r, ms))

async function open(roles: RoleCode[] = ['OP_MASTER']): Promise<VueWrapper> {
  const app = await makeApp(sessionOf('admin', { roles }), '/admin/master-category')
  router = app.router
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(MasterCategory)) })
  wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await settle()
  return wrapper
}

const text = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim()

/* jsdom 里离场动画走不完，v-if 去掉的标签还留在页面上（带着 leave 的样式类）。数标签、读一行的文字时不算它们 */
const leaving = (el: Element): boolean => /-leave-(active|to)\b/.test(el.className)
const tags = (root: ParentNode, selector = '.el-tag'): string[] => all(selector, root).filter((t) => !leaving(t)).map((t) => text(t))
function liveText(el: Element): string {
  const copy = el.cloneNode(true) as Element
  Array.from(copy.querySelectorAll('*')).filter(leaving).forEach((x) => x.remove())
  return text(copy)
}
const all = <T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T[] => Array.from(root.querySelectorAll<T>(selector))

function one<T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T {
  const found = root.querySelector<T>(selector)
  if (!found) throw new Error(`页面上没有 ${selector}`)
  return found
}

/** 页面上的一块，按 data-block 找 */
const block = (name: string): HTMLElement => one(`.stp-content [data-block="${name}"]`)

function button(label: string, root: ParentNode = document.body): HTMLButtonElement {
  const found = all<HTMLButtonElement>('button', root).filter((b) => text(b) === label)
  if (!found.length) throw new Error(`没有找到按钮“${label}”`)
  return found[found.length - 1]
}

const hasButton = (label: string, root: ParentNode = document.body): boolean => all('button', root).some((b) => text(b) === label)

async function click(el: Element): Promise<void> {
  await new DOMWrapper(el).trigger('click')
  await settle()
}

async function type(el: Element, value: string): Promise<void> {
  await new DOMWrapper(el).setValue(value)
  await settle(2)
}

/* 弹窗关掉以后它的外层还留在页面上（jsdom 里收起的动画不会走完），所以开没开看组件的状态，再按 data-dialog 或标题找到它 */
const openTitles = (): string[] =>
  wrapper!
    .findAllComponents(ElDialog)
    .filter((d) => d.props('modelValue'))
    .map((d) => String(d.props('title')))

/** 现在开着的弹窗 */
function dialog(): HTMLElement {
  const title = openTitles().at(-1)
  const found = all('.el-dialog').filter((d) => text(d.querySelector('.el-dialog__title')) === title)
  if (title === undefined || !found.length) throw new Error('没有开着的弹窗')
  return found[found.length - 1]
}

const messages = (): string[] => all('.el-message').map((m) => text(m))

/** 普通表格（plain-table）的表头和各行 */
const plainHead = (table: Element): string[] => all('thead th', table).map((th) => text(th))
const plainRows = (table: Element): string[][] => all('tbody tr', table).map((tr) => all('td', tr).map((td) => text(td)))

/** Element Plus 表格的表头和各行 */
const headers = (root: ParentNode): string[] => all('.el-table__header th', root).map((th) => text(th))
const rows = (root: ParentNode): string[][] => all('.el-table__body tr.el-table__row', root).map((tr) => all('td', tr).map((td) => text(td)))
const emptyText = (root: ParentNode): string => text(root.querySelector('.el-table__empty-text'))

function rowOf(root: ParentNode, name: string): HTMLElement {
  const found = all('.el-table__body tr.el-table__row, tbody tr', root).find((tr) => text(tr.querySelector('td')).startsWith(name))
  if (!found) throw new Error(`表里没有“${name}”这一行`)
  return found
}

/** 页签条上的名称（带角标的连角标一起） */
const tabLabels = (root: ParentNode): string[] => all('.el-tabs__item', root).map((t) => text(t))

async function switchTab(root: ParentNode, name: string): Promise<void> {
  await click(one(`#tab-${name}`, root))
}

/** 下拉框：按 data-role 找到组件，直接给它选一个值（jsdom 里下拉面板不好点） */
async function choose(role: string, value: unknown): Promise<void> {
  const select = wrapper!.findAllComponents(ElSelect).find((s) => s.attributes('data-role') === role)
  if (!select) throw new Error(`没有 data-role="${role}" 的下拉框`)
  select.vm.$emit('update:modelValue', value)
  select.vm.$emit('change', value)
  await settle()
}

const statCards = (): { label: string; value: string; foot: string }[] =>
  all('[data-block="stats"] > .stat').map((s) => ({ label: text(s.querySelector('.label')), value: text(s.querySelector('.value')), foot: text(s.querySelector('.foot')) }))

function treeNode(name: string): HTMLElement {
  const found = all('.md-tree .el-tree-node__content').find((n) => text(n.querySelector('.node > span')) === name)
  if (!found) throw new Error(`品类树里没有“${name}”`)
  return found
}

const requested = (id: string): typeof calls => calls.filter((c) => c.id === id)

describe('全品类主数据工作台：标题区和指标卡', () => {
  it('标题区：说明、已发布的版本（没有接口，写“—”）、导出字典点不了、发布字典版本', async () => {
    await open()
    expect(text(one('.stp-page-head p'))).toBe(
      '全品类接入、分级标准化：各大类的标准化深度决定该品类可聚合和可下钻的层级；披露粒度按品类单独配置。这里维护品类树、牌号与别名库、规格模板、兼容性规则、计量换算，并处理待映射队列。',
    )
    const actions = one('.stp-page-head .actions')
    expect(text(actions.querySelector('span.small'))).toBe('已发布 —')
    expect(all('button', actions).map((b) => text(b))).toEqual(['导出字典', '发布字典版本'])
    expect(button('导出字典', actions).disabled).toBe(true)
    expect(button('导出字典', actions).title).toBe(WAITING.dict)
  })

  it('五张指标卡：接口里有的数照实写，没有接口的写“—”，不写 0', async () => {
    await open()
    expect(statCards()).toEqual([
      { label: '标准品类映射率', value: '—%', foot: '较上周 —' },
      /* 八个钢材大类的待映射积压加起来；配套辅材没有这个数，不算进去 */
      { label: '待映射积压', value: '1,246项', foot: '高置信度可批量确认 —' },
      { label: '达到上线门槛的大类', value: '—/ 8 个', foot: '门槛为示例参数，待业务方确定' },
      /* 标准品名不算各大类的“其他品名”归口项；牌号是把牌号一页一页取完数出来的 */
      { label: '字典规模：标准品名', value: '29个', foot: '牌号 23别名 —规格段方案 — 套' },
      { label: '长尾归口“其他品名”占比', value: '—%', foot: '最高：不锈钢 11.2%' },
    ])
    expect(text(one('.stat-note'))).toBe(`${WAITING.stats}${WAITING.dict}。`)
    expect(requested('listMaterialGrades').map((c) => c.query)).toEqual([{ pageSize: 100 }])
  })

  it('牌号多于一页：接着往后取，把各页加起来', async () => {
    let page = 0
    override = (req) => {
      if (req.operationId !== 'listMaterialGrades') return undefined
      page++
      return { items: Array.from({ length: page === 1 ? 100 : 7 }, () => ({})), nextCursor: page === 1 ? 'c2' : null }
    }
    await open()
    expect(statCards()[3].foot).toBe('牌号 107别名 —规格段方案 — 套')
    expect(requested('listMaterialGrades').map((c) => c.query)).toEqual([{ pageSize: 100 }, { cursor: 'c2', pageSize: 100 }])
  })

  it('牌号取了十页还没完：写成“1,000+”；取不到写“—”，不弹出错提示', async () => {
    override = (req) => (req.operationId === 'listMaterialGrades' ? { items: Array.from({ length: 100 }, () => ({})), nextCursor: 'next' } : undefined)
    await open()
    expect(statCards()[3].foot).toBe('牌号 1,000+别名 —规格段方案 — 套')
    expect(requested('listMaterialGrades')).toHaveLength(10)
    wrapper?.unmount()
    wrapper = null

    override = (req) => {
      if (req.operationId === 'listMaterialGrades') throw new Error('断了')
      return undefined
    }
    errors.length = 0
    await open()
    expect(statCards()[3].foot).toBe('牌号 —别名 —规格段方案 — 套')
    expect(errors).toEqual([])
  })

  it('发布字典版本：弹窗照原型，没有接口的三项写“—”；点“发布并下发”只提示在等接口，弹窗不关', async () => {
    await open()
    await click(button('发布字典版本'))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('发布字典版本')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['版本号', '下发时间', '版本说明', '通知'])
    expect(text(dlg)).toContain('当前已发布')
    expect(text(dlg.querySelector('.tip-box'))).toContain(WAITING.dict)

    await type(one('.el-form-item input[type="text"]', dlg), 'DICT-2026.12')
    await type(one('textarea', dlg), '新增品名')
    await click(button('发布并下发', dlg))
    expect(messages()).toEqual([`${WAITING.dict}，没有发布`])
    expect(openTitles()).toEqual(['发布字典版本'])
    /* 页面上没有发出任何写请求 */
    expect(calls.every((c) => /^(list|get)/.test(c.id))).toBe(true)
  })
})

describe('全品类主数据工作台：全品类总览', () => {
  const overview = (): HTMLElement => block('overview')

  it('每个大类一行，接口返回的都列出来；没有接口的列写“—”', async () => {
    await open()
    expect(text(overview().querySelector('.card-title > span'))).toBe('全品类总览每个大类一行；深度分级：L1 大类、L2 品名、L3 材质、L4 规格段、L5 单规格')
    expect(headers(overview())).toEqual(['大类', '当前标准化深度', '统计维度模板 / 计量', '目标深度', '最细披露粒度（地区 / 时间 / 规格）', '映射率', '待映射积压', '“其他品名”占比', '上线门槛', '操作'])
    const body = rows(overview())
    expect(body.map((r) => r[0])).toEqual(['建筑钢材', '热轧板卷', '中厚板', '冷轧及涂镀', '管材', '型钢', '优特钢', '不锈钢', '配套辅材'])
    expect(body[0]).toEqual(['建筑钢材', 'L1L2L3L4L5到规格段', '建材吨规格', 'L5', '—', '98.4%', '38 项', '0.4%', '—', '披露粒度提升深度拆分归口'])
    /* 深度没到 L4 的：模板的维度先采集、暂不披露 */
    expect(body[3].slice(0, 4)).toEqual(['冷轧及涂镀', 'L1L2L3L4L5到材质', '板材吨厚度 + 宽度 · 采集中，未披露', 'L4'])
    expect(body[5][2]).toBe('型材吨规格 + 公斤段或负差段')
    /* 非钢材大类：按数量；映射率、积压、占比接口给的是空，写“—” */
    expect(body[8]).toEqual(['配套辅材', 'L1L2L3L4L5到规格段', '其他品类数量规格', 'L4', '—', '—', '—', '—', '—', '披露粒度提升深度拆分归口'])
  })

  it('深度的小标签：达到的是实的，没达到的是灰的', async () => {
    await open()
    const tags = all('.lv-row .level-tag', rowOf(overview(), '不锈钢'))
    expect(tags.map((t) => [text(t), t.classList.contains('lock')])).toEqual([['L1', false], ['L2', false], ['L3', true], ['L4', true], ['L5', true]])
  })

  it('“其他品名”占比到 5% 的标成橙色', async () => {
    await open()
    const color = (name: string): string => (all('td', rowOf(overview(), name))[7].querySelector('span.num') as HTMLElement).style.color
    expect([color('建筑钢材'), color('管材'), color('不锈钢')]).toEqual(['', 'rgb(178, 106, 0)', 'rgb(178, 106, 0)'])
  })

  it('表下面的说明：原型那一段，加一句哪几列在等接口', async () => {
    await open()
    expect(text(overview().querySelector('.tbl-foot'))).toContain('规格层级的开放与该品类的标准化深度挂钩')
    expect(text(overview().querySelector('.tbl-foot + .small'))).toBe(WAITING.overview)
  })

  it('配置披露粒度：三项现值没有接口，都空着；高于当前深度的规格层级不可选；提交点不了', async () => {
    await open()
    await click(button('披露粒度', rowOf(overview(), '冷轧及涂镀')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('配置披露粒度 · 冷轧及涂镀')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['最细地区', '最细时间', '最细规格层级', '变更原因'])
    const radios = all<HTMLInputElement>('.el-radio-button input', dlg)
    expect(all('.el-radio-button', dlg).map((r) => text(r))).toEqual(['地级市', '省', '日', '旬', '月', '品名', '材质', '规格段', '单规格'])
    expect(radios.some((r) => r.checked)).toBe(false)
    /* 冷轧及涂镀现在到 L3：规格段、单规格不可选 */
    expect(radios.slice(5).map((r) => r.disabled)).toEqual([false, false, true, true])
    expect(text(dlg)).toContain('受标准化深度约束：冷轧及涂镀当前为 L3，高于该深度的层级不可选。单规格仅在满足披露门槛时展示。')
    expect(text(one('[data-role="waiting"]', dlg))).toBe(`${WAITING.grain}现在的披露粒度这里看不到，三项先空着。`)
    expect(button('提交复核', dlg).disabled).toBe(true)

    await click(button('取消', dlg))
    expect(openTitles()).toEqual([])
  })

  it('提升标准化深度：从当前深度到下一级；影响和前置条件的结果等接口，接口里有的现值写出来', async () => {
    await open()
    await click(button('提升深度', rowOf(overview(), '冷轧及涂镀')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('提升标准化深度 · 冷轧及涂镀')
    expect(all('.row .level-tag', dlg).map((t) => text(t))).toEqual(['L3 材质', 'L4 规格段'])
    expect(text(dlg)).toContain('提升后，上游可在该大类下钻到规格段（仍受披露粒度配置与披露门槛约束）')
    expect(all('.impact > div', dlg).map((d) => text(d))).toEqual(['受影响企业数—', '需回补重算的历史数据量—', '预计回补重算时长—'])
    const checks = one('[data-table="depth-checks"]', dlg)
    expect(plainHead(checks)).toEqual(['前置条件', '当前情况', '结果'])
    expect(plainRows(checks)).toEqual([
      ['映射率达到该大类门槛', '94.6%', '—'],
      ['规格段字典与方案已通过品类评审', '—', '—'],
      ['兼容性规则已配置', '—', '—'],
      ['待映射积压不超过 200 项', '148 项', '—'],
    ])
    expect(text(one('[data-role="waiting"]', dlg))).toBe(WAITING.depth)
    expect(button('提交复核', dlg).disabled).toBe(true)
  })

  it('已经到 L5 的大类不能再提升', async () => {
    override = (req) => {
      if (req.operationId !== 'listCategories') return undefined
      return { categories: [{ categoryId: '1', categoryCode: 'A', name: '甲类', steel: true, measureType: 'tonnage', accepted: true, status: 'enabled', depth: 5, targetDepth: 5, templateCodes: [], products: [], mappingRate: null, mappingBacklog: null, otherShare: null }] }
    }
    await open()
    expect(button('提升深度', rowOf(overview(), '甲类')).disabled).toBe(true)
    /* 没有归属模板的大类：模板那一格写“—” */
    expect(rows(overview())[0][2]).toBe('—吨')
  })

  it('拆分归口项：归口项里的原始品名等映射做出来，候选表是空的并写明在等谁；新品名可以先填，提交点不了', async () => {
    await open()
    await click(button('拆分归口', rowOf(overview(), '管材')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('拆分归口项 · 管材 › 其他品名')
    expect(text(dlg)).toContain('“其他品名”占管材入库行数的 6.4%。下列为归口项中出现最多的原始品名，选择一项拆出为新的标准品名：')
    const cands = one('[data-table="split-cands"]', dlg)
    expect(headers(cands)).toEqual(['', '归口项中的原始品名', '出现企业数', '占该大类行数', '相近写法'])
    expect(emptyText(cands)).toBe(WAITING.split)
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['新标准品名', '规格属性模板'])
    await type(one('.el-form-item input[placeholder]', dlg), '螺旋管')
    expect(button('提交复核', dlg).disabled).toBe(true)
  })

  it('点待映射积压的数：滚到页面下面的待映射队列', async () => {
    await open()
    let scrolled = ''
    const queue = one('#queue')
    queue.scrollIntoView = () => {
      scrolled = queue.id
    }
    await click(one('a.num', rowOf(overview(), '管材')))
    expect(scrolled).toBe('queue')
  })
})

describe('全品类主数据工作台：统计维度模板、计量单位与分段字典', () => {
  const dim = (): HTMLElement => block('dim')

  it('六个页签；没点开后三个以前不取它们的数', async () => {
    await open()
    expect(text(dim().querySelector('.card-title > span'))).toBe('统计维度模板、计量单位与分段字典决定各品类的销量、库存按什么维度统计、用什么单位；对上游的筛选项和表格列随之变化')
    expect(tabLabels(dim())).toEqual(['统计维度模板', '品名归属与计量单位', '分段字典', '标准取值表V0.8', '品名披露粒度V0.8', '规格归一新'])
    for (const [name, note] of [['val', WAITING.valueTable], ['open', WAITING.openGrain]] as const) {
      await switchTab(dim(), name)
      expect(text(one(`[data-role="waiting-${name}"]`, dim()))).toBe(note)
      expect(one(`[data-role="waiting-${name}"]`, dim()).className).toContain('tip-box blue')
    }
    /* 规格归一的内容在 master-category.norm.test.ts；没点开以前不发它的请求 */
    expect(calls.some((c) => c.id === 'getDimensionNormRules' || c.id === 'tryDimensionNorm' || c.id === 'getNormBackfillOverview')).toBe(false)
  })

  it('统计维度模板：五个模板，维度定义、披露层级路径、归属的大类、计量类型；版本没有接口写“—”', async () => {
    await open()
    const table = one('[data-table="tpl"]', dim())
    expect(plainHead(table)).toEqual(['模板', '维度定义（名称 · 取值类型 · 单位 · 接口字段）', '披露层级路径（最细 → 最粗，格子不足时依次上卷）', '归属的大类', '计量类型', '版本', '操作'])
    expect(plainRows(table)).toEqual([
      ['建材', '第一维度 规格 · 离散 · mm · diameter · 公称直径 · 必填', '规格 → 规格段 → 品名单维度模板，只有这一条路径', '建筑钢材', '吨位', '—', '编辑'],
      ['板材', '第一维度 厚度 · 连续 · mm · thickness · 必填第二维度 宽度 · 连续 · mm · width · 必填', '厚度 × 宽度 → 厚度（不分宽度） → 品名不分段：厂家直接看实际厚度 × 实际宽度，没有厚度段、宽度段一层', '热轧板卷、中厚板、冷轧及涂镀', '吨位', '—', '编辑'],
      ['管材', '第一维度 规格 · 离散 · mm · outerDiameter / nominalSize · 外径或公称口径；方矩管为截面边长 · 必填第二维度 壁厚 · 连续 · mm · wallThickness · 必填', '规格 × 壁厚 → 规格（不分壁厚） → 品名不分段：厂家直接看单一规格 × 实际壁厚，没有规格段、壁厚段一层', '管材', '吨位', '—', '编辑'],
      [
        '型材',
        '第一维度 规格 · 离散 · sectionModel · 型号 · 必填第二维度 公斤段或负差段 · 连续 · kg/m 或 % · unitWeightKg / negTolerancePct · 按品名固定其一，在主数据逐个品名配置 · 必填',
        '规格 × 段 → 【规格（不分段）、规格段 × 段】 → 规格段（型号系列） → 品名并存层级 【】内的两层并存，各自判定、各自披露（PV-113）。',
        '型钢',
        '吨位',
        '—',
        '编辑',
      ],
      ['其他品类', '第一维度 规格 · 离散 · spec · 必填', '规格 → 规格段（如已定义） → 品名单维度模板，只有这一条路径', '优特钢、不锈钢、配套辅材', '吨位 数量', '—', '编辑'],
    ])
    expect(text(dim().querySelector('.el-tab-pane .tip-box'))).toContain('模板决定三件事')
  })

  it('品名归属与计量单位：每个大类一行；非钢材品名的标准数量单位和可换算的上传单位在右边', async () => {
    await open()
    await switchTab(dim(), 'unit')
    const table = one('[data-table="unit"]', dim())
    expect(plainHead(table)).toEqual(['大类', '品名', '统计维度模板', '计量类型', '数量单位', '操作'])
    const body = plainRows(table)
    expect(body).toHaveLength(9)
    expect(body[0]).toEqual(['建筑钢材', '螺纹钢、盘螺、高线', '建材', '吨位', '—', '编辑'])
    expect(body[4]).toEqual(['管材', '焊管、镀锌管、无缝管、方矩管、镀锌带方矩管、热镀锌方矩管', '管材', '吨位', '—', '编辑'])
    expect(body[8]).toEqual(['配套辅材非钢材', '钢筋连接套筒、脚手架扣件、法兰', '其他品类', '数量', '按品名设置，见右侧', '编辑'])

    const units = one('[data-table="ns-unit"]', dim())
    expect(plainHead(units)).toEqual(['品名', '标准数量单位', '可换算的上传单位'])
    expect(plainRows(units)).toEqual([
      ['钢筋连接套筒', '个', '“只”按 1:1 换算，“枚”按 1:1 换算'],
      ['脚手架扣件', '套', '未维护换算关系，其他单位拒收'],
      ['法兰', '片', '“块”按 1:1 换算'],
    ])
    /* 可换算的上传单位在品名详情里：点开这个页签才取，只取按数量计量的三个品名 */
    expect(requested('getCategoryProduct').map((c) => c.path.productId).sort()).toEqual(['700901', '700902', '700903'])
    expect(text(dim())).toContain('吨位与数量分列存储，不互相换算，不合并相加。')
  })

  it('型材的第二维度：按品名配置公斤段还是负差段；公斤段给出按理论重量换算的例子', async () => {
    await open()
    await switchTab(dim(), 'unit')
    const table = one('[data-table="sec"]', dim())
    expect(plainHead(table)).toEqual(['品名', '第二维度', '公斤数口径', '分段（示例参数）', '下游必填字段', '配置版本'])
    const body = plainRows(table)
    expect(body.map((r) => r[0])).toEqual(['H 型钢', '工字钢', '槽钢', '角钢'])
    expect(body[0].slice(2)).toEqual(['—', '3% 以内3%–5%5%–8%8% 以上', 'negTolerancePct', 'V12026-11-01 生效'])
    expect(body[1].slice(3)).toEqual(['理重 97% 以上理重 95%–97%理重 92%–95%理重 92% 以下例：20a 理重 27.929 kg/m，四段为 27.09 以上、26.53–27.09、25.69–26.53、25.69 以下 kg/m', 'unitWeightKg', 'V12026-11-01 生效'])
    /* 两个下拉框现在选的值 */
    const selects = wrapper!.findAllComponents(ElSelect).filter((s) => table.contains(s.element))
    expect(selects.map((s) => s.props('modelValue'))).toEqual(['neg_tolerance', 'kg', 'per_meter', 'kg', 'per_meter', 'kg', 'per_meter'])
    expect(requested('getDimensionProduct').map((c) => c.path.productId).sort()).toEqual(['700601', '700602', '700603', '700604'])
  })

  it('型材里还没配置第二维度的品名：写“尚未配置”，可以“去配置”', async () => {
    const patch = (list: { categories: { products: { productId: string; dim2Type: string | null; kgBasis: string | null }[] }[] }): unknown => {
      for (const c of list.categories) for (const p of c.products) if (p.productId === '700603') Object.assign(p, { dim2Type: null, kgBasis: null })
      return list
    }
    const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => null, delay: () => 0 })
    let tree: unknown = null
    setRequestInterceptor(async (req) => {
      calls.push({ id: req.operationId ?? '', query: {}, path: { ...(req.pathParams as Record<string, unknown> | undefined) } })
      const res = await transport(req)
      if (!res) throw new Error(`mock 没有接住 ${req.operationId ?? ''}`)
      if (req.operationId !== 'listCategories') return res
      const body = (await res.json()) as { data: Parameters<typeof patch>[0] }
      tree = patch(body.data)
      return ok(tree)
    })
    await open()
    await switchTab(dim(), 'unit')
    const row = plainRows(one('[data-table="sec"]', dim()))[2]
    expect(row).toEqual(['槽钢', '尚未配置', '—', '不开放第二维度，只披露到规格', 'sectionModel', '去配置'])

    await click(button('去配置', one('[data-table="sec"]', dim())))
    expect(openTitles()).toEqual(['编辑型材第二维度 · 槽钢'])
    const editor = wrapper!.findComponent(EditorDialog)
    expect(editor.vm.form).toMatchObject({ kind: 'sec', dim: '' })
    /* 现在就是没配置：还没有修改 */
    expect(text(one('[data-role="block"]', dialog()))).toBe('还没有修改')
  })

  it('分段字典：选一个品名看它各维度的分段；品名的分段点了页签才取', async () => {
    await open()
    expect(requested('getDimensionProduct')).toEqual([])
    await switchTab(dim(), 'band')
    /* 默认是第一个品名 */
    expect(requested('getDimensionProduct').map((c) => c.path.productId)).toEqual(['700101'])
    const pane = one('#pane-band', dim())
    expect(text(pane)).toContain('模板 建材 计量 吨')
    expect(text(pane)).toContain('当前版本 V1（2026-11-01 生效） 上一版本 — 已失效的版本保留着用于历史数据回看')
    const table = one('[data-table="band"]', dim())
    expect(plainHead(table)).toEqual(['维度', '分段类型', '分段（左闭右开）', '对上游的开放状态', '操作'])
    expect(plainRows(table)).toEqual([['规格段第一维度（单规格之上的一层）', '规格归组', 'Φ12–14Φ16–25Φ28–40已配置单规格 11 个，单规格不足阈值时上卷到这一层', '已开放', '编辑分段点']])

    /* 型材：两个维度各一行；第二维度是这个品名配置的那一种 */
    await choose('band-product', '700602')
    expect(plainRows(one('[data-table="band"]', dim()))).toEqual([
      ['规格段第一维度', '连续分段', '10#–25#28#–63#未配置单规格，第一维度以这一层为最细', '已开放', '编辑分段点'],
      ['公斤段第二维度', '连续分段', '理重 97% 以上理重 95%–97%理重 92%–95%理重 92% 以下缺少该维度的数据归入“未分段”，只参与更粗层级的聚合；该品名固定用公斤段，在“品名归属与计量单位”页签里配置', '已开放', '编辑分段点'],
    ])

    /* 深度没到 L4 的大类：分段先采集，暂不披露 */
    await choose('band-product', '700701')
    expect(plainRows(one('[data-table="band"]', dim()))[0].slice(2, 4)).toEqual(['Φ16–50Φ55–120Φ130 以上未配置单规格，第一维度以这一层为最细', '未达 L4，暂不披露'])
  })

  it('分段字典：管材、板材不分段，列出单一规格和实际取值，给出去另外两个页签的入口', async () => {
    await open()
    await switchTab(dim(), 'band')
    await choose('band-product', '700201')
    const flat = one('[data-role="band-flat"]', dim())
    expect(text(flat)).toContain('热轧卷板不分段。厂家看到的是单一厚度 × 实际宽度，没有厚度段、宽度段，这里没有分段点可以维护。')
    expect(text(flat)).toContain('厚度（16 项）')
    expect(text(flat)).toContain('宽度（7 项）')
    expect(dim().querySelector('[data-table="band"]')).toBeNull()

    await click(button('到“规格归一”维护标准规格和合并组', flat))
    expect(one('#tab-norm', dim()).classList.contains('is-active')).toBe(true)
    await switchTab(dim(), 'band')
    await click(button('到“标准取值表”维护宽度取值', one('[data-role="band-flat"]', dim())))
    expect(one('#tab-val', dim()).classList.contains('is-active')).toBe(true)
  })

  it('分段取不到：这一块显示“加载失败”和“重试”，重试以后出来', async () => {
    await open()
    fault = { code: 5001, operationId: 'getDimensionProduct' }
    await switchTab(dim(), 'band')
    const pane = one('#pane-band', dim())
    expect(text(pane.querySelector('.empty-block'))).toBe('加载失败 重试')
    expect(errors.map((e) => e.code)).toEqual([5001])
    fault = null
    await click(button('重试', pane))
    expect(plainRows(one('[data-table="band"]', dim()))).toHaveLength(1)
  })

  it('“格子达标与上卷率监控”：主数据管理员进不去那个页面，按钮点不了并写明；超级管理员点了跳过去', async () => {
    await open(['OP_MASTER'])
    const btn = button('格子达标与上卷率监控', dim())
    expect(btn.disabled).toBe(true)
    expect(btn.title).toBe('当前角色不能进入“上传粒度监控”')
    wrapper?.unmount()
    wrapper = null

    await open(['OP_SUPER'])
    expect(button('格子达标与上卷率监控', dim()).disabled).toBe(false)
    await click(button('格子达标与上卷率监控', dim()))
    expect(router?.currentRoute.value.path).toBe('/admin/grain-monitor')
  })
})

describe('全品类主数据工作台：大类变更和品类受理范围', () => {
  it('大类变更：每个大类一行，品名数是接口里数出来的；厂家数、下游企业数、导出文件、定时任务没有接口写“—”', async () => {
    await open()
    const card = block('catchg')
    expect(all('.card-title button', card).map((b) => text(b))).toEqual(['品名调到另一个大类', '拆分大类', '合并大类', '新增大类'])
    expect(text(card.querySelector('.tip-box'))).toContain('这四类变更必须先做权限影响评估')
    const table = one('[data-table="catchg"]', card)
    expect(plainHead(table)).toEqual(['大类', '计量', '品名数', '以它为资格大类的厂家', '申报经营它的下游企业', '在用的导出文件', '定时任务', '待生效的变更'])
    const body = plainRows(table)
    expect(body.map((r) => r.slice(0, 3))).toEqual([
      ['建筑钢材', '吨', '3'],
      ['热轧板卷', '吨', '2'],
      ['中厚板', '吨', '2'],
      ['冷轧及涂镀', '吨', '3'],
      ['管材', '吨', '6'],
      ['型钢', '吨', '4'],
      ['优特钢', '吨', '4'],
      ['不锈钢', '吨', '2'],
      ['配套辅材', '数量', '3'],
    ])
    expect(body.every((r) => r.slice(3).every((x) => x === '—'))).toBe(true)
    expect(text(card.querySelector('table + .small'))).toBe(`${WAITING.categoryStats}提交的大类变更出现在下面的“草稿与待复核的变更”里。`)
  })

  it('品名调到另一个大类：填好变更内容以前右边提示先填；填好以后右边出权限影响评估；核对并勾选以后才能提交', async () => {
    await open()
    await click(button('品名调到另一个大类', block('catchg')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('大类变更 · 品名调到另一个大类')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['品名', '调到大类', '生效日期', '提前通知', '变更原因'])
    expect(text(dlg.querySelector('.empty-block'))).toBe('先在左边填好变更内容')
    expect(text(one('[data-role="block"]', dlg))).toBe('请填好变更内容')
    /* 生效日期默认留出 30 天通知期 */
    expect(one<HTMLInputElement>('.el-date-editor input', dlg).value).toBe(dateAfter(30))
    expect(text(dlg)).toContain('已留出 30 天通知期')
    /* 受影响的厂家和下游企业必须通知，不能取消；“全部厂家公告”没有接口，勾不了并写明 */
    expect(all<HTMLInputElement>('.el-checkbox input', dlg).map((c) => [c.checked, c.disabled])).toEqual([[true, true], [true, true], [false, true]])
    expect(all<HTMLElement>('.el-checkbox', dlg)[2].title).toBe(WAITING.notifyAll)
    expect(text(dlg.querySelector('.tip-box.blue'))).toContain('迁移规则：厂家的资格大类按登记的自产品名迁移。')

    const cascader = wrapper!.findAllComponents({ name: 'ElCascader' }).find((c) => dlg.contains(c.element))!
    cascader.vm.$emit('update:modelValue', ['7005', '700504'])
    await settle()
    await choose('cc-to', '7006')
    /* 评估是后端做的：页面建一张草稿去评估，结果出来以前不能提交 */
    await until(() => !!dlg.querySelector('[data-table="perm-objects"]'), '权限影响评估')
    expect(dlg.querySelector('.empty-block')).toBeNull()
    expect(text(one('[data-role="block"]', dlg))).toBe('请填写变更原因')
    await type(one('textarea', dlg), '方矩管按型材管理')
    expect(text(one('[data-role="block"]', dlg))).toBe('请核对权限影响评估并勾选确认')
    expect(button('提交复核', dlg).disabled).toBe(true)
    await click(one('[data-role="ack"] input', dlg))
    expect(text(one('[data-role="block"]', dlg))).toBe('')
    expect(button('提交复核', dlg).disabled).toBe(false)
  })

  it('拆分大类：不能把全部品名都拆出去；合并大类要选两个并起名；新增大类只要名称', async () => {
    await open()
    await click(button('拆分大类', block('catchg')))
    let dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('大类变更 · 拆分大类')
    expect(all('.el-form-item__label', dlg).slice(0, 3).map((l) => text(l))).toEqual(['拆分大类', '拆出的品名', '新大类名称'])
    await choose('cc-from', '7002')
    await choose('cc-prods', ['700201', '700202'])
    await type(one('input[placeholder="如：紧固连接件"]', dlg), '带钢')
    expect(text(one('[data-role="block"]', dlg))).toBe('不能把全部品名都拆出去')
    await choose('cc-prods', ['700202'])
    expect(text(one('[data-role="block"]', dlg))).toBe('请填写变更原因')
    await click(button('取消', dlg))

    await click(button('合并大类', block('catchg')))
    dlg = dialog()
    expect(all('.el-form-item__label', dlg).slice(0, 2).map((l) => text(l))).toEqual(['合并的大类', '合并后名称'])
    await choose('cc-srcs', ['7002'])
    await type(one('input[placeholder="如：板材"]', dlg), '板材')
    expect(text(one('[data-role="block"]', dlg))).toBe('请填好变更内容')
    await choose('cc-srcs', ['7002', '7003'])
    expect(text(one('[data-role="block"]', dlg))).toBe('请填写变更原因')
    await click(button('取消', dlg))

    await click(button('新增大类', block('catchg')))
    dlg = dialog()
    expect(all('.el-form-item__label', dlg).slice(0, 3).map((l) => text(l))).toEqual(['大类名称', '计量', '首批品名'])
    expect(all('.el-radio', dlg).map((r) => text(r))).toEqual(['钢材 · 按吨位', '非钢材 · 按数量'])
    await type(one('input[placeholder="如：建筑五金"]', dlg), '建筑五金')
    expect(text(one('[data-role="block"]', dlg))).toBe('请填写变更原因')
  })

  it('大类变更的生效日期早于通知期：写明最早哪一天', async () => {
    await open()
    await click(button('新增大类', block('catchg')))
    const dlg = dialog()
    await type(one('input[placeholder="如：建筑五金"]', dlg), '建筑五金')
    await type(one('textarea', dlg), '新业务')
    const picker = wrapper!.findAllComponents({ name: 'ElDatePicker' }).find((c) => dlg.contains(c.element))!
    picker.vm.$emit('update:modelValue', dateAfter(3))
    await settle()
    expect(text(dlg)).toContain(`须在 ${dateAfter(30)} 或之后（提前通知 30 天，示例）`)
    expect(text(one('[data-role="block"]', dlg))).toBe('生效日期要留出提前通知期')
  })

  it('品类受理范围：受理的大类和它的品名照品类树列；不受理的范围没有接口，写明', async () => {
    await open()
    const card = block('scope')
    expect(text(card.querySelector('.card-title'))).toBe('品类受理范围边界待确认维护范围')
    const cols = all('.scope-col', card)
    expect(text(cols[0].querySelector('h4'))).toBe('受理')
    expect(all('li', cols[0]).map((li) => text(li))).toEqual([
      '建筑钢材：螺纹钢、盘螺、高线',
      '热轧板卷：热轧卷板、热轧带钢',
      '中厚板：普碳中厚板、低合金中厚板',
      '冷轧及涂镀：冷轧卷板、镀锌板卷、彩涂板卷',
      '管材：焊管、镀锌管、无缝管、方矩管、镀锌带方矩管、热镀锌方矩管',
      '型钢：H 型钢、工字钢、槽钢、角钢',
      '优特钢：碳结钢、合结钢、轴承钢、齿轮钢',
      '不锈钢：不锈钢冷轧卷板、不锈钢热轧卷板',
      '配套辅材（非钢材，按数量统计，不折算吨位）：钢筋连接套筒、脚手架扣件、法兰',
      '暂时无法归类的钢材成品归入各大类“其他品名”',
    ])
    expect(text(cols[1].querySelector('h4'))).toBe('不受理')
    expect(all('li', cols[1]).map((li) => text(li))).toEqual(['品类树里没有不受理的大类'])
    expect(text(card.querySelector('.tip-box'))).toBe('范围外商品拒收并提示：逐行返回 REJECTED，批次返回业务状态类错误码“商品不在受理范围内”。受理边界为建议方案，待业务方确认。')
    expect(text(card.querySelector('.tip-box + .small'))).toBe(WAITING.scope)
  })

  it('品类树里有不受理的大类：列在不受理一栏', async () => {
    const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => null, delay: () => 0 })
    setRequestInterceptor(async (req) => {
      const res = await transport(req)
      if (!res) throw new Error(`mock 没有接住 ${req.operationId ?? ''}`)
      if (req.operationId !== 'listCategories') return res
      const body = (await res.json()) as { data: { categories: { name: string; accepted: boolean }[] } }
      body.data.categories.find((c) => c.name === '不锈钢')!.accepted = false
      return ok(body.data)
    })
    await open()
    const cols = all('.scope-col', block('scope'))
    expect(all('li', cols[0]).map((li) => text(li))).not.toContain('不锈钢：不锈钢冷轧卷板、不锈钢热轧卷板')
    expect(all('li', cols[1]).map((li) => text(li))).toEqual(['不锈钢：不锈钢冷轧卷板、不锈钢热轧卷板'])
  })

  it('维护品类受理范围：两栏的初始内容是品类树里受理和不受理的大类；改了并填了原因才算填好', async () => {
    await open()
    await click(button('维护范围', block('scope')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('维护品类受理范围')
    const yes = one<HTMLTextAreaElement>('textarea[data-role="scope-yes"]', dlg)
    const no = one<HTMLTextAreaElement>('textarea[data-role="scope-no"]', dlg)
    expect(yes.value.split('\n')).toEqual(['建筑钢材', '热轧板卷', '中厚板', '冷轧及涂镀', '管材', '型钢', '优特钢', '不锈钢', '配套辅材'])
    expect(no.value).toBe('')
    expect(one<HTMLInputElement>('.el-date-editor input', dlg).value).toBe(dateAfter(7))
    /* 后端只要求不早于今天；默认填的还是提交后第 7 日 */
    expect(text(dlg)).toContain(`不早于 ${dateAfter(0)}`)
    expect(text(one('[data-role="block"]', dlg))).toBe('还没有修改')

    /* 只多了空行、行尾空格不算修改 */
    await type(no, '  \n')
    expect(text(one('[data-role="block"]', dlg))).toBe('还没有修改')
    /* 接口只能调整品类树里已有的大类受理不受理 */
    await type(no, '废钢')
    expect(text(one('[data-role="block"]', dlg))).toBe('品类树里没有“废钢”这个大类；新增大类请用“大类变更”')
    await type(no, '不锈钢')
    expect(text(one('[data-role="block"]', dlg))).toBe('“不锈钢”两栏里都有')
    await type(yes, yes.value.replace('\n不锈钢', ''))
    expect(text(one('[data-role="block"]', dlg))).toBe('请填写调整原因')
    await type(all<HTMLTextAreaElement>('textarea', dlg)[2], '业务方确认')
    expect(text(one('[data-role="block"]', dlg))).toBe('')
    expect(button('提交复核', dlg).disabled).toBe(false)
  })

  it('“草稿与待复核的变更”“待映射队列”两块的标题', async () => {
    await open()
    expect(text(block('pend').querySelector('.card-title'))).toBe('草稿与待复核的变更保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效；提交前可修改和放弃，复核前可撤回')
    expect(text(block('queue').querySelector('.card-title'))).toBe('待映射队列按大类分组；待映射数据不参与聚合，确认后写入别名库并自动回补')
  })
})

describe('全品类主数据工作台：主数据维护', () => {
  const maintain = (): HTMLElement => block('maintain')
  const pane = (name: string): HTMLElement => one(`#pane-${name}`, maintain())

  it('品类树：先展开第一个大类并选中它的第一个品名；五个页签', async () => {
    await open()
    expect(text(maintain().querySelector('.card-title > span'))).toBe('主数据维护当前：建筑钢材 › 螺纹钢（建筑钢材当前深度 L4）')
    expect(all('.md-tree > .el-tree > .el-tree-node > .el-tree-node__content').map((n) => text(n))).toEqual(['建筑钢材L4', '热轧板卷L4', '中厚板L4', '冷轧及涂镀L3', '管材L4', '型钢L4', '优特钢L3', '不锈钢L2', '配套辅材L4'])
    expect(all('.md-tree .el-tree-node.is-current > .el-tree-node__content').map((n) => text(n))).toEqual(['螺纹钢'])
    expect(text(treeNode('其他品名'))).toBe('其他品名长尾归口')
    expect(tabLabels(maintain())).toEqual(['材质（牌号）与别名库', '规格属性模板与规格段方案', '兼容性规则', '计量单位与理论重量换算', '分品类质量规则集'])
  })

  it('材质与别名库：选中品名的牌号、钢种、别名、多标准对照；没有对应牌号的写“—”', async () => {
    await open()
    const table = one('[data-table="material"]', maintain())
    expect(headers(table)).toEqual(['标准牌号', '钢种（归并）', '别名（用于自动匹配）', '国标', '美标', '日标', '欧标'])
    expect(requested('listProductMaterialGrades').map((c) => c.path.productId)).toEqual(['700101'])
    const body = rows(table)
    expect(body.map((r) => r[0])).toEqual(['HRB400E', 'HRB500E'])
    expect(body[0][1]).not.toBe('')
    expect(text(pane('material').querySelector('.tip-box'))).toContain('多标准牌号对照用于把国标、美标、日标、欧标的不同写法归并到统一钢种')
  })

  it('点另一个品名：标题跟着换，去取它的牌号；点大类选中它的第一个品名', async () => {
    await open()
    await click(treeNode('管材'))
    expect(text(maintain().querySelector('.card-title small'))).toBe('当前：管材 › 焊管（管材当前深度 L4）')
    await click(treeNode('无缝管'))
    expect(text(maintain().querySelector('.card-title small'))).toBe('当前：管材 › 无缝管（管材当前深度 L4）')
    expect(requested('listProductMaterialGrades').map((c) => c.path.productId)).toEqual(['700101', '700501', '700503'])
    expect(rows(one('[data-table="material"]', maintain())).map((r) => r[0])).toEqual(['Q355B', '20#', '45#'])

    /* 回到看过的品名：不重新取 */
    await click(treeNode('螺纹钢'))
    expect(requested('listProductMaterialGrades')).toHaveLength(3)
  })

  it('点“其他品名”归口项：打开拆分归口的弹窗，选中的品名不变', async () => {
    await open()
    await click(treeNode('其他品名'))
    expect(openTitles()).toEqual(['拆分归口项 · 建筑钢材 › 其他品名'])
    expect(text(maintain().querySelector('.card-title small'))).toBe('当前：建筑钢材 › 螺纹钢（建筑钢材当前深度 L4）')
  })

  it('搜索品名：树里只留下对得上的', async () => {
    await open()
    await type(one('input[placeholder="搜索品名"]', maintain()), '方矩')
    const visible = all('.md-tree .el-tree-node')
      .filter((n) => !n.classList.contains('is-hidden') && n.style.display !== 'none')
      .map((n) => text(n.querySelector(':scope > .el-tree-node__content .node > span')))
    expect(visible).toEqual(['管材', '方矩管', '镀锌带方矩管', '热镀锌方矩管'])
  })

  it('别名的增加和去掉要走变更流程：点了只提示在等接口，表里不变', async () => {
    await open()
    const table = one('[data-table="material"]', maintain())
    const before = rows(table)[0][2]
    await click(button('别名', all('.el-table__body tr.el-table__row', table)[0]))
    const box = one('.el-message-box')
    expect(text(box.querySelector('.el-message-box__title'))).toBe('添加别名')
    expect(text(box.querySelector('.el-message-box__message'))).toBe('为标准牌号 HRB400E 添加别名')
    await type(one('input', box), 'HRB400抗震')
    await click(button('添加', box))
    expect(messages().at(-1)).toBe(`${WAITING.alias}，“HRB400抗震”没有保存`)
    expect(rows(table)[0][2]).toBe(before)

    ElMessage.closeAll()
    const tag = one('.alias-tags .el-tag', table)
    const alias = text(tag)
    await click(one('.el-tag__close', tag))
    expect(messages().at(-1)).toBe(`${WAITING.alias}，HRB400E 的别名“${alias}”没有去掉`)
    expect(rows(table)[0][2]).toBe(before)
    expect(calls.every((c) => /^(list|get)/.test(c.id))).toBe(true)
  })

  it('规格属性模板没有接口：表是空的并写明；规格段方案是选中品名第一维度的分段', async () => {
    await open()
    await switchTab(maintain(), 'spec')
    expect(text(pane('spec'))).toContain('规格属性模板（螺纹钢）：接口优先采用结构化规格属性，否则从规格文本解析')
    const attrs = one('[data-table="attrs"]', maintain())
    expect(headers(attrs)).toEqual(['属性', '单位', '取值范围', '必填', '文本解析示例'])
    expect(emptyText(attrs)).toBe(WAITING.attrs)
    expect(button('编辑属性模板', pane('spec')).disabled).toBe(true)

    const scheme = one('[data-role="scheme"]', maintain())
    expect(all('.el-tag', scheme).map((t) => text(t))).toEqual(['Φ12–14', 'Φ16–25', 'Φ28–40'])
    expect(text(scheme.querySelector('.kv'))).toBe('方案版本V1（2026-11-01 生效）评审状态—下钻开放已对上游开放规格段下钻')
    expect(button('编辑分段点', scheme).disabled).toBe(false)

    /* 深度没到 L4 的大类：不开放 */
    await click(treeNode('优特钢'))
    await click(treeNode('碳结钢'))
    expect(text(one('[data-role="scheme"] .kv', maintain()))).toContain('下钻开放不开放：该大类当前深度 L3')

    /* 不分段的品名：没有规格段方案，不能编辑分段点 */
    await click(treeNode('管材'))
    await click(treeNode('焊管'))
    expect(text(one('[data-role="scheme"]', maintain()))).toContain('这个品名不分段，没有规格段方案')
    expect(button('编辑分段点', one('[data-role="scheme"]', maintain())).disabled).toBe(true)
  })

  it('规格段方案的“编辑分段点”和分段字典页签打开的是同一个编辑器', async () => {
    await open()
    await switchTab(maintain(), 'spec')
    await click(button('编辑分段点', one('[data-role="scheme"]', maintain())))
    expect(openTitles()).toEqual(['编辑分段字典 · 螺纹钢 · 规格段'])
  })

  it('兼容性规则：选中品名的规则；规格范围没写的是“任意”', async () => {
    await open()
    await switchTab(maintain(), 'compat')
    const table = one('[data-table="compat"]', maintain())
    expect(headers(table)).toEqual(['品名', '材质', '规格取值范围', '判定', '不符合时的处理'])
    const body = rows(table)
    expect(body.length).toBeGreaterThan(0)
    expect(body.every((r) => r[0] === '螺纹钢')).toBe(true)
    expect(new Set(body.map((r) => r[2]))).toEqual(new Set(['任意', '超出规格属性的取值范围']))
    expect(new Set(body.map((r) => r[3]))).toEqual(new Set(['合法组合', '不合法组合']))
    expect(text(pane('compat').querySelector('.tip-box'))).toContain('兼容性规则维护品名、材质、规格属性之间的合法组合')
  })

  it('计量单位与理论重量换算：换算规则的文字没有接口写“—”；型材的理论重量表列在下面', async () => {
    await open()
    await click(treeNode('型钢'))
    await click(treeNode('工字钢'))
    await switchTab(maintain(), 'unit')
    const table = one('[data-table="unit-formula"]', maintain())
    expect(headers(table)).toEqual(['品名', '常用计量单位', '理论重量换算规则', '换算启用'])
    /* 列的是选中品名所在大类的各个品名 */
    expect(rows(table)).toEqual(['H 型钢', '工字钢', '槽钢', '角钢'].map((name) => [name, '吨', '—', '一期未启用']))
    expect(text(pane('unit').querySelector('table ~ .small, .el-table + .small'))).toBe(`${WAITING.formula}工字钢的理论重量表：20a 27.929 kg/m、25a 38.105 kg/m。`)
    expect(text(pane('unit').querySelector('.tip-box'))).toContain('钢材聚合统一用吨；非钢材按数量聚合，不换算为吨')
  })

  it('分品类质量规则集没有接口：表是空的并写明；两个链接去数据质量监控和价格数据管控', async () => {
    await open()
    await switchTab(maintain(), 'rules')
    const table = one('[data-table="rules"]', maintain())
    expect(headers(table)).toEqual(['规则', '建筑钢材默认值', '螺纹钢取值', '不通过的处理'])
    expect(emptyText(table)).toBe(WAITING.rules)
    expect(all<HTMLAnchorElement>('a', pane('rules')).map((a) => [text(a), a.getAttribute('href')])).toEqual([
      ['数据质量监控 › 校验规则配置', '/admin/quality'],
      ['价格数据管控', '/admin/price-control'],
    ])
  })

  it('牌号取不到：表里显示“加载失败”和“重试”', async () => {
    fault = { code: 5001, operationId: 'listProductMaterialGrades' }
    await open()
    const table = one('[data-table="material"]', maintain())
    expect(emptyText(table)).toBe('加载失败 重试')
    fault = null
    await click(button('重试', table))
    expect(rows(table).map((r) => r[0])).toEqual(['HRB400E', 'HRB500E'])
  })

  it('新增标准品名：所属大类默认是选中品名的大类；必填项、重名逐个提示；别名没有接口，填不了', async () => {
    await open()
    await click(button('新增品名', maintain()))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('新增标准品名')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['所属大类', '标准品名', '别名', '参照品名', '计量单位', '生效日期', '新增原因'])
    expect(text(dlg)).toContain('统计维度模板：建材')
    expect(text(dlg)).toContain('吨（钢材按重量统计）')
    /* 后端只要求不早于今天；默认填的还是提交后第 7 日 */
    expect(text(dlg)).toContain(`不早于 ${dateAfter(0)}，须提前经字典接口下发`)
    expect(one<HTMLInputElement>('.el-date-editor input', dlg).value).toBe(dateAfter(7))
    const block = (): string => text(one('[data-role="block"]', dlg))
    expect(block()).toBe('请填写标准品名')

    const name = one('input[placeholder="如 耐候卷板"]', dlg)
    await type(name, '盘螺')
    expect(block()).toBe('已有同名的标准品名')
    expect(text(dlg)).toContain('已有同名的标准品名')
    /* 和别的大类的品名重名也不行 */
    await type(name, '焊管')
    expect(block()).toBe('已有同名的标准品名')
    await type(name, '精轧螺纹钢')
    expect(block()).toBe('请选择参照品名')
    await choose('np-ref', '700101')
    expect(block()).toBe('请填写新增原因')
    await type(one('textarea', dlg), '待映射里出现的企业多')
    expect(block()).toBe('')
    expect(button('提交复核', dlg).disabled).toBe(false)
    const alias = one<HTMLInputElement>('input[placeholder^="选填，多个用顿号分隔"]', dlg)
    expect(alias.disabled).toBe(true)
    expect(text(one('[data-role="wait-note"]', dlg))).toBe(WAITING.productAlias)
  })

  it('新增标准品名：换成非钢材大类，计量单位随参照品名，参照品名清空重选', async () => {
    await open()
    await click(button('新增品名', maintain()))
    const dlg = dialog()
    await choose('np-ref', '700101')
    await choose('np-category', '7009')
    expect(text(dlg)).toContain('统计维度模板：其他品类')
    expect(text(one('[data-role="block"]', dlg))).toBe('请填写标准品名')
    expect(text(dlg)).toContain('数量，单位随参照品名（个），不折算吨位')
    await choose('np-ref', '700903')
    expect(text(dlg)).toContain('数量，单位随参照品名（片），不折算吨位')
  })
})

describe('全品类主数据工作台：生产厂家与品牌', () => {
  const brand = (): HTMLElement => block('brand')

  it('每个品牌一行；标准值“无品牌”排在最后；没关联购买主体的写明原因', async () => {
    await open()
    expect(text(brand().querySelector('.card-title > span'))).toBe('生产厂家与品牌货物的生产厂家和品牌，用于识别各厂家的“本厂品牌”；已扩展到非钢材品类的生产厂家和品牌')
    expect(headers(brand())).toEqual(['所属的生产厂家', '品牌', '简称、别名（用于自动匹配）', '适用的大类', '关联的购买主体', '版本', '操作'])
    expect(requested('listMillBrands').map((c) => c.query)).toEqual([{ pageSize: 50 }])
    const body = rows(brand())
    expect(body.map((r) => r.slice(0, 2))).toEqual([
      ['东岳钢铁', '东岳'],
      ['金江钢铁', '金江'],
      ['太行钢铁', '太行'],
      ['海川特钢', '海川'],
      ['华固连接件制造', '华固'],
      ['华固连接件制造', 'HG-LOCK'],
      ['鲁中管件集团', '鲁中'],
      ['鲁中钢铁', '鲁中'],
      ['不对应具体厂家', '无品牌标准值'],
    ])
    expect(body[0].slice(2)).toEqual(['东岳钢铁DY东岳牌', '建筑钢材热轧板卷中厚板', '东岳钢铁集团有限公司', 'MB-2026.11', '编辑'])
    expect(body[2][4]).toBe('未关联（厂家资格审核中）')
    expect(body[8].slice(2, 5)).toEqual(['无/空杂牌散件', '配套辅材', '不关联，计入“其他品牌”'])
  })

  it('按大类筛选：带上大类编码重新取；这个大类没有品牌时写明', async () => {
    await open()
    await choose('brand-category', 'AUX_MATERIAL')
    expect(requested('listMillBrands').at(-1)?.query).toEqual({ categoryCode: 'AUX_MATERIAL', pageSize: 50 })
    expect(rows(brand()).map((r) => r[1])).toEqual(['华固', 'HG-LOCK', '鲁中', '无品牌标准值'])

    await choose('brand-category', 'PIPE')
    expect(rows(brand())).toEqual([])
    expect(emptyText(brand())).toBe('这个大类还没有登记品牌')
  })

  it('品牌多于一页：出现“加载更多”，点了接着往后取', async () => {
    const item = (i: number): unknown => ({ brandId: String(i), name: `品牌${i}`, standardValue: false, millId: '1', millName: '某厂', groupName: null, aliases: [], categoryCodes: [], ownerEnterpriseId: null, ownerName: null, ownerBasis: null, linkNote: null, status: 'enabled', version: null })
    override = (req) => {
      if (req.operationId !== 'listMillBrands') return undefined
      const cursor = (req.query as { cursor?: string } | undefined)?.cursor
      return cursor ? { items: [item(3)], nextCursor: null } : { items: [item(1), item(2)], nextCursor: 'p2' }
    }
    await open()
    expect(rows(brand()).map((r) => r[1])).toEqual(['品牌1', '品牌2'])
    await click(button('加载更多', brand()))
    expect(requested('listMillBrands').at(-1)?.query).toEqual({ cursor: 'p2', pageSize: 50 })
    expect(rows(brand()).map((r) => r[1])).toEqual(['品牌1', '品牌2', '品牌3'])
    expect(hasButton('加载更多', brand())).toBe(false)
  })

  it('品牌取不到：表里显示“加载失败”和“重试”', async () => {
    fault = { code: 5001, operationId: 'listMillBrands' }
    await open()
    expect(emptyText(brand())).toBe('加载失败 重试')
    fault = null
    await click(button('重试', brand()))
    expect(rows(brand())).toHaveLength(9)
  })
})

describe('全品类主数据工作台：变更日志', () => {
  const logs = (): HTMLElement => block('logs')

  it('品类树、统计维度、材质与品牌三份日志合成一张表，按时间从新到旧；字典版本没有接口写“—”', async () => {
    await open()
    expect(headers(logs())).toEqual(['时间', '操作人', '对象', '变更内容', '影响评估', '字典版本', '状态'])
    expect(['listCategoryChangeLogs', 'listDimensionChangeLogs', 'listMaterialChangeLogs'].map((id) => requested(id).map((c) => c.query))).toEqual([[{ pageSize: 20 }], [{ pageSize: 20 }], [{ pageSize: 20 }]])
    const body = rows(logs())
    expect(body.map((r) => [r[0], r[1], r[2]])).toEqual([
      ['2026-11-27 15:20', '林若彤', '规格合并组 · 40*80/60*60'],
      ['2026-11-27 10:05', '林若彤', '规格别名 · 二寸管'],
      ['2026-11-26 16:30', '赵启明', '规格归一 · 外径匹配容差'],
      ['2026-11-25 10:20', '林若彤', '管材'],
      ['2026-11-25 09:40', '赵启明', '配套辅材'],
      ['2026-11-25 09:40', '赵启明', '分段字典 · 分段字典 BD-2026.11'],
      ['2026-11-25 09:40', '赵启明', '品牌 · 华固'],
      ['2026-11-21 16:40', '赵启明', '型钢'],
      ['2026-11-15 14:30', '赵启明', '牌号 · 优特钢 · 牌号对照'],
    ])
    expect(body[3].slice(3)).toEqual(['标准化深度：L3 材质 → L4 规格段', '2,731 家企业，39,400 万行，回补 5 小时', '—', '已生效'])
    /* 没有影响评估的写“—” */
    expect(body[6][4]).toBe('—')
    expect(hasButton('加载更多', logs())).toBe(false)
    expect(text(logs().querySelector('.el-table ~ .small.muted'))).toBe(WAITING.logColumns)
  })

  it('有一份取不到：表里先列出另外两份，下面写明哪一份没取到，重试以后补上；不弹出错提示', async () => {
    fault = { code: 5001, operationId: 'listDimensionChangeLogs' }
    await open()
    expect(rows(logs())).toHaveLength(5)
    expect(text(one('[data-role="log-failed"]', logs()))).toBe('统计维度与分段的变更日志加载失败，表里暂时没有这部分。重试')
    expect(errors).toEqual([])
    fault = null
    await click(button('重试', one('[data-role="log-failed"]', logs())))
    expect(rows(logs())).toHaveLength(9)
    expect(logs().querySelector('[data-role="log-failed"]')).toBeNull()
  })

  it('三份都取不到：表里显示“加载失败”和“重试”', async () => {
    override = (req) => {
      if (/ChangeLogs$/.test(req.operationId ?? '')) throw new Error('断了')
      return undefined
    }
    await open()
    expect(emptyText(logs())).toBe('加载失败 重试')
    override = null
    await click(button('重试', logs()))
    expect(rows(logs())).toHaveLength(9)
  })

  it('有一份还有下一页：只排到它已取到的最旧一条，出现“加载更多”；点了只取还有下一页的那一份', async () => {
    const log = (id: number, at: string): unknown => ({ logId: String(id), occurredAt: at, operatorName: '赵启明', objectType: 'category', objectName: `记录${id}`, action: 'update', content: '改了', impact: null })
    override = (req) => {
      if (req.operationId !== 'listCategoryChangeLogs') return undefined
      const cursor = (req.query as { cursor?: string } | undefined)?.cursor
      return cursor ? { items: [log(2, '2026-11-01T09:00:00+08:00')], nextCursor: null } : { items: [log(1, '2026-11-26T09:00:00+08:00')], nextCursor: 'p2' }
    }
    await open()
    /* 比“记录1”更旧的先不排出来：下一页里可能有排在它们前面的 */
    expect(rows(logs()).map((r) => r[2])).toEqual(['规格合并组 · 40*80/60*60', '规格别名 · 二寸管', '规格归一 · 外径匹配容差', '记录1'])
    await click(button('加载更多', logs()))
    expect(requested('listCategoryChangeLogs').map((c) => c.query)).toEqual([{ pageSize: 20 }, { cursor: 'p2', pageSize: 20 }])
    expect(requested('listDimensionChangeLogs')).toHaveLength(1)
    expect(rows(logs()).map((r) => r[2])).toEqual(['规格合并组 · 40*80/60*60', '规格别名 · 二寸管', '规格归一 · 外径匹配容差', '记录1', '分段字典 · 分段字典 BD-2026.11', '品牌 · 华固', '牌号 · 优特钢 · 牌号对照', '记录2'])
    expect(hasButton('加载更多', logs())).toBe(false)
  })
})

describe('全品类主数据工作台：主数据编辑器', () => {
  const dim = (): HTMLElement => block('dim')
  const editor = (): VueWrapper => wrapper!.findComponent(EditorDialog) as unknown as VueWrapper
  const state = (): { form: Record<string, unknown> | null; changed: boolean; invalid: string } => editor().vm as unknown as { form: Record<string, unknown> | null; changed: boolean; invalid: string }
  const blockText = (): string => text(one('[data-role="block"]', dialog()))

  async function openTemplate(name: string): Promise<HTMLElement> {
    await click(button('编辑', rowOf(one('[data-table="tpl"]', dim()), name)))
    return dialog()
  }

  it('三步：编辑、影响评估、提交；没有修改以前底部“保存草稿”“下一步：影响评估”点不了', async () => {
    await open()
    const dlg = await openTemplate('板材')
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑统计维度模板 · 板材')
    expect(all('.el-step__title', dlg).map((s) => text(s))).toEqual(['编辑', '影响评估', '填写原因和生效日期，提交'])
    expect(text(one('[data-role="waiting"]', dlg))).toBe(WAITING.template)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('尚未保存草稿')
    expect(all('.el-dialog__footer button', dlg).map((b) => [text(b), (b as HTMLButtonElement).disabled])).toEqual([['放弃', false], ['保存草稿', true], ['下一步：影响评估', true]])
    expect(blockText()).toBe('还没有修改')
  })

  it('统计维度模板：名称、维度定义、披露层级路径、归属的大类；取值类型和接口字段锁着不能改', async () => {
    await open()
    const dlg = await openTemplate('型材')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['模板名称', '维度定义', '披露层级路径', '归属的大类'])
    expect(text(dlg)).toContain('模板键名 SECTION 发布后不能改')
    const table = one('[data-table="tpl-dims"]', dlg)
    expect(plainHead(table)).toEqual(['维度', '名称', '取值类型', '单位', '接口字段', '必填', '说明'])
    expect(all('tbody tr', table).map((tr) => [text(all('td', tr)[0]), text(all('td', tr)[2]), text(all('td', tr)[4])])).toEqual([
      ['第一维度', '离散', 'sectionModel'],
      ['第二维度', '连续', 'unitWeightKg / negTolerancePct'],
    ])
    expect(all<HTMLInputElement>('tbody tr td:nth-child(2) input', table).map((i) => i.value)).toEqual(['规格', '公斤段或负差段'])
    /* 现在用的路径；可以改选的其他路径等接口 */
    expect(all('.path-radio .el-radio', dlg).map((r) => text(r))).toEqual(['规格 × 段 → 【规格（不分段）、规格段 × 段】 → 规格段（型号系列） → 品名并存层级，系统给出现在用的路径'])
    expect(text(dlg)).toContain(WAITING.paths)
    expect(state().form).toMatchObject({ kind: 'tpl', code: 'SECTION', categoryIds: ['7006'] })
  })

  it('统计维度模板：名称或维度名称空着时提示；改了内容以后不再说“还没有修改”', async () => {
    await open()
    const dlg = await openTemplate('板材')
    const name = one('input[data-role="tpl-name"]', dlg)
    await type(name, '')
    expect(blockText()).toBe('模板名称和维度名称不能为空')
    await type(name, '板材')
    expect(blockText()).toBe('还没有修改')
    await type(all('[data-table="tpl-dims"] tbody tr td:nth-child(2) input', dlg)[1], ' ')
    expect(blockText()).toBe('模板名称和维度名称不能为空')
    await type(all('[data-table="tpl-dims"] tbody tr td:nth-child(2) input', dlg)[1], '板宽')
    expect(blockText()).toBe('')
    expect(state().changed).toBe(true)
    await choose('tpl-categories', ['7002', '7003'])
    expect(blockText()).toBe('')
  })

  it('有改动时点“放弃”先问一句；没改动直接关', async () => {
    await open()
    let dlg = await openTemplate('板材')
    await click(button('放弃', dlg))
    expect(openTitles()).toEqual([])

    dlg = await openTemplate('板材')
    await type(one('input[data-role="tpl-name"]', dlg), '板带')
    await click(button('放弃', dlg))
    const box = one('.el-message-box')
    expect(text(box.querySelector('.el-message-box__title'))).toBe('放弃本次修改？')
    await click(button('再想想', box))
    expect(openTitles()).toEqual(['编辑统计维度模板 · 板材'])
    await click(button('放弃', dlg))
    await click(button('放弃', one('.el-message-box')))
    expect(openTitles()).toEqual([])

    /* 再打开是接口里的内容，上次改的不留 */
    dlg = await openTemplate('板材')
    expect(one<HTMLInputElement>('input[data-role="tpl-name"]', dlg).value).toBe('板材')
  })

  it('品名归属与计量单位（钢材大类）：改归模板时可得率没有接口写“—”；计量类型锁着', async () => {
    await open()
    await switchTab(dim(), 'unit')
    await click(button('编辑', rowOf(one('[data-table="unit"]', dim()), '管材')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑品名归属与计量单位 · 管材')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['大类', '统计维度模板', '计量类型'])
    expect(text(dlg)).toContain('管材焊管、镀锌管、无缝管、方矩管、镀锌带方矩管、热镀锌方矩管')
    expect(text(dlg)).toContain('吨位该大类的品名已有数据，计量类型不能改；要改须新建品名并迁移映射')
    expect(dlg.querySelector('[data-role="unit-avail"]')).toBeNull()
    expect(blockText()).toBe('还没有修改')

    await choose('unit-template', 'PLATE')
    expect(text(one('[data-role="unit-avail"]', dlg))).toBe(`新模板的必备维度在近 90 天历史数据中的可得率：—。可得率低的维度，改归后大量数据会归入“未分段”或进入待映射。（${WAITING.avail}）`)
    expect(blockText()).toBe('')
  })

  it('品名归属与计量单位（非钢材大类）：各品名的标准数量单位和换算关系可以改；换算关系没填全时提示', async () => {
    await open()
    await switchTab(dim(), 'unit')
    await click(button('编辑数量单位', dim()))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑品名归属与计量单位 · 配套辅材')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['大类', '统计维度模板', '计量类型', '数量单位'])
    const table = one('[data-table="unit-convs"]', dlg)
    expect(plainHead(table)).toEqual(['品名', '标准数量单位', '可换算的上传单位（写法 = 换算成多少个标准单位）'])
    expect(state().form).toMatchObject({
      kind: 'unit',
      steel: false,
      units: [
        { name: '钢筋连接套筒', unit: '个', convs: [{ from: '只', k: 1 }, { from: '枚', k: 1 }] },
        { name: '脚手架扣件', unit: '套', convs: [] },
        { name: '法兰', unit: '片', convs: [{ from: '块', k: 1 }] },
      ],
    })

    await click(all('[data-role="add-conv"]', table)[1])
    expect(blockText()).toBe('换算关系要填写上传写法和大于 0 的换算比例')
    await type(one('tbody tr:nth-child(2) .conv-item input[placeholder="写法"]', table), '箱')
    expect(blockText()).toBe('')
    /* 去掉一个换算关系 */
    await click(one('tbody tr:nth-child(1) .conv-item .x', table))
    expect((state().form as { units: { convs: unknown[] }[] }).units[0].convs).toEqual([{ from: '枚', k: 1 }])
  })

  it('型材第二维度：在表里把下拉框改了就打开编辑器，表单里是改过的值，表里的不变', async () => {
    await open()
    await switchTab(dim(), 'unit')
    const table = one('[data-table="sec"]', dim())
    const selects = wrapper!.findAllComponents(ElSelect).filter((s) => table.contains(s.element))
    selects[0].vm.$emit('change', 'kg')
    await settle()
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑型材第二维度 · H 型钢')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['品名', '第二维度', '公斤数口径', '采用的分段', '下游必填字段'])
    expect(all('.el-radio', dlg).map((r) => [text(r), (r.querySelector('input') as HTMLInputElement).checked])).toEqual([
      ['公斤段', true],
      ['负差段', false],
      ['暂不配置（只披露到规格）', false],
      ['每米重量', true],
      ['单支重量（须同时有长度）', false],
    ])
    /* 公斤段用的哪几段：从已经配了公斤段的品名取 */
    expect(tags(dlg, '.el-form-item .el-tag')).toEqual(['理重 97% 以上', '理重 95%–97%', '理重 92%–95%', '理重 92% 以下'])
    expect(text(dlg)).toContain('unitWeightKg、unitWeightBasis')
    expect(blockText()).toBe('')
    expect(selects[0].props('modelValue')).toBe('neg_tolerance')

    /* 改回现在的配置：又是“还没有修改” */
    const group = wrapper!.findAllComponents({ name: 'ElRadioGroup' }).find((g) => g.attributes('data-role') === 'sec-dim')!
    group.vm.$emit('update:modelValue', 'neg_tolerance')
    await settle()
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['品名', '第二维度', '采用的分段', '下游必填字段'])
    expect(tags(dlg, '.el-form-item .el-tag')).toEqual(['3% 以内', '3%–5%', '5%–8%', '8% 以上'])
    expect(text(dlg)).toContain('negTolerancePct')
    expect(blockText()).toBe('还没有修改')

    group.vm.$emit('update:modelValue', '')
    await settle()
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['品名', '第二维度'])
    expect(blockText()).toBe('')
  })

  it('型材第二维度：只改公斤数口径也算修改', async () => {
    await open()
    await switchTab(dim(), 'unit')
    const table = one('[data-table="sec"]', dim())
    const selects = wrapper!.findAllComponents(ElSelect).filter((s) => table.contains(s.element))
    selects[2].vm.$emit('change', 'per_piece')
    await settle()
    expect(openTitles()).toEqual(['编辑型材第二维度 · 工字钢'])
    expect(state().form).toMatchObject({ kind: 'sec', dim: 'kg', basis: 'per_piece' })
    expect(blockText()).toBe('')
    /* 选的和现在一样：不打开编辑器 */
    await click(button('放弃', dialog()))
    await click(button('放弃', one('.el-message-box')))
    selects[2].vm.$emit('change', 'per_meter')
    await settle()
    expect(openTitles()).toEqual([])
  })

  async function openBand(productId: string, index = 0): Promise<HTMLElement> {
    await switchTab(dim(), 'band')
    if (productId !== '700101') await choose('band-product', productId)
    await click(all<HTMLButtonElement>('button', one('[data-table="band"]', dim())).filter((b) => text(b) === '编辑分段点')[index])
    return dialog()
  }

  it('分段字典（数值段）：一行一个分段点，右边实时列出各段、校验和变更类型', async () => {
    await open()
    const dlg = await openBand('700701')
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑分段字典 · 碳结钢 · 规格段')
    expect(text(one('[data-role="band-editor"] > .row', dlg))).toBe('品名 碳结钢维度 规格段（第一维度，即规格段方案）当前版本 V1：Φ16–50Φ55–120Φ130 以上')
    const cuts = one('[data-table="cuts"]', dlg)
    expect(plainHead(cuts)).toEqual(['序号', '分段点', '从这个点起的一段，显示名称', '操作'])
    expect(all('tbody tr', cuts).map((tr) => text(all('td', tr)[0]))).toEqual(['首段', '1', '2'])
    expect(text(all('tbody tr td', cuts)[1])).toBe('不设起点（开口）')
    expect(all<HTMLInputElement>('tbody .el-input-number input', cuts).map((i) => i.value)).toEqual(['55', '130'])
    /* 显示名称留空，灰字是自动生成的名称 */
    expect(all<HTMLInputElement>('tbody td:nth-child(3) input', cuts).map((i) => [i.value, i.placeholder])).toEqual([['', 'Φ16–50'], ['', 'Φ55–120'], ['', 'Φ130 以上']])

    const result = one('[data-role="band-result"]', dlg)
    expect(all('.seg-line', result).map((s) => liveText(s))).toEqual(['1Φ16–50小于 55', '2Φ55–120大于等于 55，小于 130', '3Φ130 以上大于等于 130'])
    expect(all('.chk-line', result).map((c) => [text(c), c.classList.contains('ok')])).toEqual([
      ['分段点从小到大排列，没有重复', true],
      ['各段互不重叠', true],
      ['覆盖全部取值（末段开口，首段开口）', true],
      ['显示名称不重复', true],
    ])
    expect(text(one('[data-role="nest"]', result))).toBe('变更类型：只改显示名称，分段点没有变化')
    expect(blockText()).toBe('还没有修改')
  })

  it('分段字典（数值段）：新增、改数值、排序、删除、恢复，各段和变更类型跟着变；校验不过时写明是哪一条', async () => {
    await open()
    const dlg = await openBand('700701')
    const result = (): HTMLElement => one('[data-role="band-result"]', dlg)
    const nest = (): string => text(one('[data-role="nest"]', result()))
    const band = (): { cuts: { id: string; v: number | null }[] } => (state().form as { bands: { cuts: { id: string; v: number | null }[] } }).bands

    /* 新增分段点：加在最后，比最后一个大 10 */
    await click(one('[data-role="add-cut"]', dlg))
    expect(band().cuts.map((c) => c.v)).toEqual([55, 130, 140])
    expect(all('.seg-line', result()).map((s) => liveText(s))).toEqual(['1Φ16–50小于 55', '2Φ55–120大于等于 55，小于 130', '3Φ130 至 Φ140 之前大于等于 130，小于 140有变化', '4Φ140 以上大于等于 140有变化'])
    expect(nest()).toBe('变更类型：只在既有边界内拆分（新旧分段互相嵌套），可以申请重算历史数据')
    expect(blockText()).toBe('')

    /* 把新加的改成比前面小：那一行标红，校验不过 */
    band().cuts[2].v = 80
    await settle()
    expect(all('[data-table="cuts"] tbody tr', dlg).map((tr) => tr.classList.contains('bad'))).toEqual([false, false, false, true])
    expect(all('.chk-line', result()).slice(0, 2).map((c) => [text(c), c.classList.contains('ok')])).toEqual([
      ['分段点从小到大排列，没有重复：标红的行需要修改，或点“按数值排序”', false],
      ['各段互不重叠', false],
    ])
    expect(blockText()).toBe('校验未通过：分段点从小到大排列，没有重复')

    await click(button('按数值排序', dlg))
    expect(band().cuts.map((c) => c.v)).toEqual([55, 80, 130])
    expect(blockText()).toBe('')
    expect(all('.seg-line', result()).map((s) => liveText(s))).toEqual(['1Φ16–50小于 55', '2Φ55 至 Φ80 之前大于等于 55，小于 80有变化', '3Φ80 至 Φ130 之前大于等于 80，小于 130有变化', '4Φ130 以上大于等于 130'])

    /* 删除分段点：两侧的两段合并 */
    await click(all<HTMLButtonElement>('[data-table="cuts"] button', dlg).filter((b) => text(b) === '删除')[0])
    await click(all<HTMLButtonElement>('[data-table="cuts"] button', dlg).filter((b) => text(b) === '删除')[0])
    expect(band().cuts.map((c) => c.v)).toEqual([130])
    expect(nest()).toBe('变更类型：只合并相邻段（新旧分段互相嵌套），可以申请重算历史数据')
    /* 只剩一个分段点时不给删 */
    expect(all<HTMLButtonElement>('[data-table="cuts"] button', dlg).filter((b) => text(b) === '删除').map((b) => b.disabled)).toEqual([true])

    await click(button('恢复为当前版本', dlg))
    expect(band().cuts.map((c) => c.v)).toEqual([55, 130])
    expect(nest()).toBe('变更类型：只改显示名称，分段点没有变化')
    expect(blockText()).toBe('还没有修改')

    /* 直接改数值：移动了边界 */
    band().cuts[0].v = 60
    await settle()
    expect(nest()).toBe('变更类型：移动了边界（新旧分段不嵌套），历史数据不重算，按当时生效的版本展示')
    expect(one('[data-role="nest"]', result()).style.color).toBe('rgb(154, 100, 0)')
  })

  it('分段字典（数值段）：另起显示名称；和别的段重名时校验不过', async () => {
    await open()
    const dlg = await openBand('700701')
    const names = all<HTMLInputElement>('[data-table="cuts"] tbody td:nth-child(3) input', dlg)
    await type(names[0], '小规格')
    expect(text(all('.seg-line', one('[data-role="band-result"]', dlg))[0])).toBe('1小规格小于 55有变化')
    expect(blockText()).toBe('')
    await type(names[1], '小规格')
    expect(blockText()).toBe('校验未通过：显示名称不重复')
  })

  it('分段字典（型材第二维度的公斤段）：分段点是百分数，从小到大编辑；固定多一个“未分段”', async () => {
    await open()
    const dlg = await openBand('700602', 1)
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑分段字典 · 工字钢 · 公斤段')
    expect(text(one('[data-role="band-editor"] > .row', dlg))).toBe('品名 工字钢维度 公斤段（第二维度）当前版本 V1：理重 97% 以上理重 95%–97%理重 92%–95%理重 92% 以下')
    expect(plainHead(one('[data-table="cuts"]', dlg))[1]).toBe('分段点（%）')
    expect(all<HTMLInputElement>('[data-table="cuts"] tbody .el-input-number input', dlg).map((i) => i.value)).toEqual(['92', '95', '97'])
    expect(all('.seg-line', one('[data-role="band-result"]', dlg)).map((s) => text(s))).toEqual([
      '1理重 92% 以下小于 92',
      '2理重 92%–95%大于等于 92，小于 95',
      '3理重 95%–97%大于等于 95，小于 97',
      '4理重 97% 以上大于等于 97',
      '—未分段缺少该维度的数据，系统固定保留',
    ])
  })

  it('分段字典（按规格归组）：每段一组规格；新增一段没有名称、有规格没归进去时校验不过', async () => {
    await open()
    const dlg = await openBand('700101')
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑分段字典 · 螺纹钢 · 规格段')
    const groups = one('[data-table="groups"]', dlg)
    expect(plainHead(groups)).toEqual(['序号', '段的显示名称', '包含的规格', '操作'])
    expect(all<HTMLInputElement>('tbody td:nth-child(2) input', groups).map((i) => i.value)).toEqual(['Φ12–14', 'Φ16–25', 'Φ28–40'])
    const result = (): HTMLElement => one('[data-role="band-result"]', dlg)
    expect(all('.seg-line', result()).map((s) => liveText(s))).toEqual(['1Φ12–142 个规格', '2Φ16–255 个规格', '3Φ28–404 个规格'])
    expect(all('.chk-line', result()).map((c) => [text(c), c.classList.contains('ok')])).toEqual([['各段都有名称，且不重复', true], ['每个规格只属于一个段', true], ['覆盖全部规格', true]])

    await click(one('[data-role="add-group"]', dlg))
    expect(all('.seg-line', result()).at(-1) && text(all('.seg-line', result()).at(-1))).toBe('4（未命名）0 个规格有变化')
    expect(blockText()).toBe('校验未通过：各段都有名称，且不重复')

    /* 把 Φ12 选进新的一段：自动从原来的段移出 */
    const band = wrapper!.findComponent(BandEditor)
    const selects = band.findAllComponents(ElSelect)
    selects[3].vm.$emit('update:modelValue', ['Φ12'])
    selects[3].vm.$emit('change', ['Φ12'])
    await settle()
    await type(all('tbody td:nth-child(2) input', groups)[3], 'Φ12')
    expect(all('.seg-line', result()).map((s) => liveText(s))).toEqual(['1Φ12–141 个规格有变化', '2Φ16–255 个规格', '3Φ28–404 个规格', '4Φ121 个规格有变化'])
    expect(text(one('[data-role="nest"]', result()))).toBe('变更类型：只在既有边界内拆分（新旧分段互相嵌套），可以申请重算历史数据')
    expect(blockText()).toBe('')

    /* 删掉第一段：它的规格并入下一段 */
    await click(all<HTMLButtonElement>('button', groups).filter((b) => text(b) === '删除')[0])
    expect(all('.seg-line', result()).map((s) => liveText(s))).toEqual(['1Φ16–256 个规格有变化', '2Φ28–404 个规格有变化', '3Φ121 个规格有变化'])

    await click(button('恢复为当前版本', dlg))
    expect(blockText()).toBe('还没有修改')
  })

  it('分段字典（没有配置单规格、按型式归的段）：只能改段名和增减段', async () => {
    await open()
    const dlg = await openBand('700902')
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑分段字典 · 脚手架扣件 · 规格段')
    const groups = one('[data-table="groups"]', dlg)
    expect(all<HTMLInputElement>('tbody td:nth-child(2) input', groups).map((i) => i.value)).toEqual(['直角扣件', '旋转扣件', '对接扣件'])
    expect(all('tbody td:nth-child(3)', groups).map((td) => text(td))).toEqual(Array(3).fill('该品名尚未配置单规格，按上传的规格文本归组'))
    expect(all('.seg-line', one('[data-role="band-result"]', dlg)).map((s) => text(s))).toEqual(['1直角扣件', '2旋转扣件', '3对接扣件'])
  })

  it('分段取不到：编辑器里显示“加载失败”和“重试”，底部不给出校验结果', async () => {
    await open()
    await switchTab(dim(), 'band')
    /* 页签里已经取到了；编辑器打开前把缓存清掉的办法是重新加载页面数据，这里直接让下一个品名的请求失败 */
    fault = { code: 5001, operationId: 'getDimensionProduct' }
    await switchTab(block('maintain'), 'spec')
    await click(treeNode('优特钢'))
    await click(treeNode('碳结钢'))
    fault = null
    /* 规格段方案那一块失败了，重试以后出来，再打开编辑器 */
    await click(button('重试', one('[data-role="scheme"]')))
    await click(button('编辑分段点', one('[data-role="scheme"]')))
    expect(openTitles()).toEqual(['编辑分段字典 · 碳结钢 · 规格段'])
    await click(button('放弃', dialog()))

    fault = { code: 5001, operationId: 'listMillBrands' }
    await click(button('新增品牌', block('brand')))
    fault = null
    /* 品牌重名校验要的全部品牌取不到：不拦着编辑，由后端把关 */
    expect(openTitles()).toEqual(['编辑生产厂家与品牌 · 新增品牌'])
    expect(dialog().querySelector('[data-role="brand-name"]')).not.toBeNull()
  })

  it('生产厂家与品牌（已有的品牌）：品牌名称不能改；可关联的购买主体没有可选的接口，只显示已经关联的', async () => {
    await open()
    await click(button('编辑', rowOf(block('brand'), '东岳钢铁')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑生产厂家与品牌 · 东岳钢铁 · 东岳')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['所属的生产厂家', '品牌名称', '简称、别名', '适用的大类', '关联的购买主体', '归属依据'])
    expect(one<HTMLInputElement>('input[data-role="brand-mill"]', dlg).value).toBe('东岳钢铁')
    const name = one<HTMLInputElement>('input[data-role="brand-name"]', dlg)
    expect([name.value, name.disabled]).toEqual(['东岳', true])
    expect(text(dlg)).toContain('已启用的品牌不能改名；改名请新增品牌并把旧名登记为别名')
    expect(tags(dlg, '.alias-tags .el-tag')).toEqual(['东岳钢铁', 'DY', '东岳牌'])
    expect(state().form).toMatchObject({ kind: 'brand', id: '730001', categoryCodes: ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL', 'MEDIUM_PLATE'], ownerName: '东岳钢铁集团有限公司' })
    expect(text(dlg)).toContain(WAITING.owner)
    expect(text(dlg.querySelector('.tip-box.orange:not([data-role])'))).toContain('品牌与购买主体的关联错误，会让一家厂家把别家的品牌看成本厂，属于披露事故。')
    expect(blockText()).toBe('还没有修改')

    /* 加一个别名：回车或点“加入”；重复的不加 */
    const alias = one('input[data-role="brand-alias"]', dlg)
    await type(alias, '东岳特钢')
    await click(button('加入', dlg))
    await type(alias, 'DY')
    await new DOMWrapper(alias).trigger('keyup.enter')
    await settle()
    expect(tags(dlg, '.alias-tags .el-tag')).toEqual(['东岳钢铁', 'DY', '东岳牌', '东岳特钢'])
    expect(blockText()).toBe('')
    /* 去掉一个别名 */
    await click(one('.alias-tags .el-tag .el-tag__close', dlg))
    expect(tags(dlg, '.alias-tags .el-tag')).toEqual(['DY', '东岳牌', '东岳特钢'])

    await choose('brand-categories', [])
    expect(blockText()).toBe('至少选择一个适用的大类')
  })

  it('生产厂家与品牌（标准值“无品牌”）：不对应厂家、不关联购买主体，只维护别名和适用的大类', async () => {
    await open()
    await click(button('编辑', rowOf(block('brand'), '不对应具体厂家')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑生产厂家与品牌 · 无品牌')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['所属的生产厂家', '品牌名称', '简称、别名', '适用的大类'])
    expect(text(dlg)).toContain('标准值“无品牌”不对应具体厂家')
    expect(one<HTMLInputElement>('input[data-role="brand-name"]', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.tip-box:not([data-role])'))).toContain('“无品牌”是标准值')
  })

  it('新增品牌：适用的大类默认是筛选着的大类；厂家和品牌必填；同一大类里不能和已有的品牌重名', async () => {
    await open()
    await choose('brand-category', 'CONSTRUCTION_STEEL')
    await click(button('新增品牌', block('brand')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑生产厂家与品牌 · 新增品牌')
    expect(state().form).toMatchObject({ kind: 'brand', id: '', categoryCodes: ['CONSTRUCTION_STEEL'] })
    /* 重名校验用的是全部品牌，不是表里筛选出来的那几个 */
    expect(requested('listMillBrands').at(-1)?.query).toEqual({ pageSize: 100 })
    expect(blockText()).toBe('生产厂家和品牌名称不能为空')

    const name = one<HTMLInputElement>('input[data-role="brand-name"]', dlg)
    expect(name.disabled).toBe(false)
    await type(name, '鲁中')
    expect(blockText()).toBe('生产厂家和品牌名称不能为空')
    await type(one('input[data-role="brand-mill"]', dlg), '鲁中新材')
    expect(blockText()).toBe('“建筑钢材”大类里已有同名品牌（鲁中钢铁），同一大类内品牌不能重名')

    /* 换到没有同名品牌的大类就可以 */
    await choose('brand-categories', ['PIPE'])
    expect(blockText()).toBe('')
    /* 配套辅材里也有一个“鲁中” */
    await choose('brand-categories', ['PIPE', 'AUX_MATERIAL'])
    expect(blockText()).toBe('“配套辅材”大类里已有同名品牌（鲁中管件集团），同一大类内品牌不能重名')
    await type(name, '鲁中新材')
    expect(blockText()).toBe('')
  })

  it('没有保存草稿就放弃：不发写请求', async () => {
    await open()
    const dlg = await openTemplate('板材')
    await type(one('input[data-role="tpl-name"]', dlg), '板带')
    await click(button('放弃', dlg))
    await click(button('放弃', one('.el-message-box')))
    expect(calls.every((c) => /^(list|get)/.test(c.id))).toBe(true)
  })
})

describe('全品类主数据工作台：只读角色和几种状态', () => {
  it('运营专员只读：没有发布字典版本、各表没有操作列、没有新增和编辑的按钮；数据照常看', async () => {
    await open(['OP_OPERATOR'])
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['导出字典'])
    expect(headers(block('overview')).at(-1)).toBe('上线门槛')
    expect(rows(block('overview'))).toHaveLength(9)
    expect(plainHead(one('[data-table="tpl"]')).at(-1)).toBe('版本')
    expect(block('catchg').querySelectorAll('.card-title button')).toHaveLength(0)
    expect(hasButton('维护范围', block('scope'))).toBe(false)
    expect(hasButton('新增品名', block('maintain'))).toBe(false)
    expect(hasButton('新增品牌', block('brand'))).toBe(false)
    expect(headers(block('brand')).at(-1)).toBe('版本')
    /* 别名不能加也不能去掉 */
    const material = one('[data-table="material"]')
    expect(hasButton('别名', material)).toBe(false)
    expect(material.querySelectorAll('.el-tag__close')).toHaveLength(0)

    const dim = block('dim')
    await switchTab(dim, 'unit')
    expect(plainHead(one('[data-table="unit"]', dim)).at(-1)).toBe('数量单位')
    expect(hasButton('编辑数量单位', dim)).toBe(false)
    /* 型材第二维度：是文字，不是下拉框 */
    const sec = one('[data-table="sec"]', dim)
    expect(sec.querySelectorAll('.el-select')).toHaveLength(0)
    expect(plainRows(sec).map((r) => r.slice(0, 3))).toEqual([['H 型钢', '负差段', '—'], ['工字钢', '公斤段', '每米重量'], ['槽钢', '公斤段', '每米重量'], ['角钢', '公斤段', '每米重量']])
    await switchTab(dim, 'band')
    expect(plainHead(one('[data-table="band"]', dim)).at(-1)).toBe('对上游的开放状态')

    await switchTab(block('maintain'), 'spec')
    expect(hasButton('编辑属性模板', block('maintain'))).toBe(false)
    expect(hasButton('编辑分段点', block('maintain'))).toBe(false)
    expect(document.body.querySelectorAll('.stp-content button.el-button--primary:not(.is-link):not(.is-plain)')).toHaveLength(0)
  })

  it('超级管理员和主数据管理员一样可以改', async () => {
    await open(['OP_SUPER'])
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['导出字典', '发布字典版本'])
    expect(headers(block('overview')).at(-1)).toBe('操作')
    expect(hasButton('新增品牌', block('brand'))).toBe(true)
  })

  it('加载中：各块转圈，不显示“还没有”', async () => {
    delay = 300
    const app = await makeApp(sessionOf('admin', { roles: ['OP_MASTER'] }), '/admin/master-category')
    const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(MasterCategory)) })
    wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
    await settle(2)
    expect(block('overview').querySelector('.el-loading-mask')).not.toBeNull()
    expect(text(block('overview'))).not.toContain('还没有大类')
    expect(text(block('scope'))).toContain('加载中')
    expect(block('brand').querySelector('.el-loading-mask')).not.toBeNull()
    expect(block('logs').querySelector('.el-loading-mask')).not.toBeNull()
    expect(statCards()[1].value).toBe('—项')
    await sleep(700)
    await settle()
    expect(block('overview').querySelector('.el-loading-mask')).toBeNull()
    expect(rows(block('overview'))).toHaveLength(9)
  })

  it('品类树取不到：统一提示一次；总览、模板、大类变更、受理范围、品类树各自显示“加载失败”，重试以后都出来', async () => {
    fault = { code: 5001, operationId: 'listCategories' }
    await open()
    expect(errors.map((e) => e.code)).toEqual([5001])
    expect(emptyText(block('overview'))).toBe('加载失败 重试')
    expect(text(one('[data-table="tpl"] tbody'))).toBe('加载失败 重试')
    expect(text(one('[data-table="catchg"] tbody'))).toBe('加载失败 重试')
    expect(all('.scope-col li', block('scope')).map((li) => text(li))).toEqual(['加载失败', '品类树里没有不受理的大类'])
    expect(text(one('.md-tree'))).toBe('加载失败 重试')
    expect(statCards().map((s) => s.value)).toEqual(['—%', '—项', '—/ — 个', '—个', '—%'])
    expect(statCards()[4].foot).toBe('最高：—')
    /* 不依赖品类树的两块照常 */
    expect(rows(block('brand'))).toHaveLength(9)
    expect(rows(block('logs'))).toHaveLength(9)

    fault = null
    await click(button('重试', block('overview')))
    expect(rows(block('overview'))).toHaveLength(9)
    expect(plainRows(one('[data-table="tpl"]'))).toHaveLength(5)
    expect(plainRows(one('[data-table="catchg"]'))).toHaveLength(9)
    expect(statCards()[3].value).toBe('29个')
  })

  it('没有权限（1102）：交给请求层转到无权限页，页面自己不另外弹提示', async () => {
    fault = { code: 1102 }
    await open()
    expect(errors.every((e) => e.code === 1102)).toBe(true)
    expect(errors.length).toBeGreaterThan(0)
    expect(messages()).toEqual([])
  })

  it('空数据：一个大类都没有时各块写明，不留空白；指标卡写“—”，不写 0', async () => {
    override = (req) => {
      switch (req.operationId) {
        case 'listCategories':
          return { categories: [] }
        case 'listCategoryTemplates':
        case 'listDimensionTemplates':
          return { templates: [] }
        case 'listMillBrands':
        case 'listMaterialGrades':
        case 'listCategoryChangeLogs':
        case 'listDimensionChangeLogs':
        case 'listMaterialChangeLogs':
          return { items: [], nextCursor: null }
        default:
          return undefined
      }
    }
    await open()
    expect(statCards()).toEqual([
      { label: '标准品类映射率', value: '—%', foot: '较上周 —' },
      { label: '待映射积压', value: '—项', foot: '高置信度可批量确认 —' },
      { label: '达到上线门槛的大类', value: '—/ — 个', foot: '门槛为示例参数，待业务方确定' },
      { label: '字典规模：标准品名', value: '—个', foot: '牌号 0别名 —规格段方案 — 套' },
      { label: '长尾归口“其他品名”占比', value: '—%', foot: '最高：—' },
    ])
    expect(emptyText(block('overview'))).toBe('还没有大类')
    expect(text(one('[data-table="tpl"] tbody'))).toBe('还没有统计维度模板')
    expect(text(one('[data-table="catchg"] tbody'))).toBe('还没有大类')
    expect(all('.scope-col li', block('scope')).map((li) => text(li))).toEqual(['还没有受理的大类', '品类树里没有不受理的大类'])
    expect(text(one('.md-tree'))).toBe('还没有品名')
    expect(text(block('maintain').querySelector('.card-title > span'))).toBe('主数据维护')
    expect(emptyText(one('[data-table="material"]'))).toBe('还没有品名')
    expect(emptyText(block('brand'))).toBe('还没有登记品牌')
    expect(emptyText(block('logs'))).toBe('还没有变更记录')

    const dim = block('dim')
    await switchTab(dim, 'unit')
    expect(plainRows(one('[data-table="unit"]', dim))).toEqual([])
    expect(text(one('[data-table="ns-unit"] tbody', dim))).toBe('还没有按数量计量的品名')
    expect(text(one('[data-table="sec"] tbody', dim))).toBe('还没有第二维度按品名配置的品名')
    expect(requested('getDimensionProduct')).toEqual([])
    expect(requested('getCategoryProduct')).toEqual([])
    expect(errors).toEqual([])
  })
})
