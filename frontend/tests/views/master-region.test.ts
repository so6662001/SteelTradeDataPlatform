/* PG-O08 地区与仓库：页面的各个区块、全部操作和弹窗，以及空数据、加载中、出错、只读角色几种状态。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路），mock 的示例数据是原型页面上的那些。 */
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElCascader, ElConfigProvider, ElDialog, ElMessage, ElSelect } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import type { RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetMasterRegionMock } from '@/mock/handlers/master-region'
import { resetParamMocks } from '@/mock/handlers/params'
import { writeMockSession } from '@/mock/session-state'
import type { MockFault } from '@/mock/settings'
import { callMock, createMockTransport } from '@/mock/transport'
import { type ApiError, type InterceptedRequest, setApiErrorHandler, setRequestInterceptor } from '@/request'
import MasterRegion from '@/views/admin/master-region.vue'
import { makeApp, resetApp, sessionOf } from '../helpers/app'

/** 发出去的请求：操作标识、查询参数、请求体 */
const calls: { id: string; query: Record<string, unknown>; body: unknown }[] = []
/** 请求层交给统一错误处理的错误（应用里是在这里弹提示的） */
const errors: ApiError[] = []
let fault: MockFault | null = null
let delay = 0
/** 给了就由它先回；返回 undefined 的交给 mock */
let override: ((req: InterceptedRequest) => unknown) | null = null
let wrapper: VueWrapper | null = null

function ok(data: unknown): Response {
  return new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-test', data }), { status: 200 })
}

/* 参数的 mock 按开发会话里的运营后台角色认人：和页面打开时用的角色保持一致（默认主数据管理员） */
const devRole = (role: string): void =>
  window.localStorage.setItem('stp-dev-session', JSON.stringify({ loggedIn: true, portal: 'admin', role: { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: role } }))

beforeEach(() => {
  resetMasterRegionMock()
  resetParamMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
  devRole('OP_MASTER')
  calls.length = 0
  errors.length = 0
  fault = null
  delay = 0
  override = null
  const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => fault, delay: () => delay })
  setRequestInterceptor((req) => {
    calls.push({ id: req.operationId ?? '', query: { ...(req.query as Record<string, unknown> | undefined) }, body: req.body })
    const mine = override?.(req)
    return mine === undefined ? transport(req) : Promise.resolve(ok(mine))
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
  const app = await makeApp(sessionOf('admin', { roles }), '/admin/master-region')
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(MasterRegion)) })
  wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await settle()
  return wrapper
}

const text = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim()
const all = <T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T[] => Array.from(root.querySelectorAll<T>(selector))

/** 内容区里的一张卡片，按标题找 */
function card(title: string): HTMLElement {
  const found = all('.stp-content > .card, .stp-content > .grid > .card').find((c) => text(c.querySelector('.card-title')).startsWith(title))
  if (!found) throw new Error(`页面上没有“${title}”这张卡片`)
  return found
}

/** 主卡片右半边（地区详情和标准仓库库） */
const detailPane = (): HTMLElement => document.body.querySelector<HTMLElement>('.rg-wrap > div:last-child')!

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

async function type(el: Element, value: string): Promise<void> {
  await new DOMWrapper(el).setValue(value)
  await settle(2)
}

/* 弹窗关掉以后它的外层还留在页面上（jsdom 里收起的动画不会走完），所以开没开看组件的状态，再按标题找到它 */
const openTitles = (): string[] =>
  wrapper!
    .findAllComponents(ElDialog)
    .filter((d) => d.props('modelValue'))
    .map((d) => String(d.props('title')))

const dialogOpen = (): boolean => openTitles().length > 0

/** 现在开着的弹窗 */
function dialog(): HTMLElement {
  const title = openTitles().at(-1)
  const found = all('.el-dialog').filter((d) => text(d.querySelector('.el-dialog__title')) === title)
  if (title === undefined || !found.length) throw new Error('没有开着的弹窗')
  return found[found.length - 1]
}

const messages = (): string[] => all('.el-message').map((m) => text(m))

function treeNode(name: string): HTMLElement {
  const found = all('.rg-tree .el-tree-node__content').find((n) => text(n.querySelector('.node > span')) === name)
  if (!found) throw new Error(`行政区划树里没有“${name}”`)
  return found
}

const treeNames = (): string[] => all('.rg-tree .el-tree-node__content').map((n) => text(n.querySelector('.node > span')))

/** 表头的文字 */
const headers = (root: ParentNode): string[] => all('.el-table__header th', root).map((th) => text(th))

/** 表格里的行，每行是各个单元格的文字 */
const rows = (root: ParentNode): string[][] => all('.el-table__body tr.el-table__row', root).map((tr) => all('td', tr).map((td) => text(td)))

function row(name: string, root: ParentNode = detailPane()): HTMLElement {
  const found = all('.el-table__body tr.el-table__row', root).find((tr) => text(tr.querySelector('.wh-name b')) === name)
  if (!found) throw new Error(`表里没有“${name}”这一行`)
  return found
}

const warehouseNames = (): string[] => all('.el-table__body tr.el-table__row .wh-name b', detailPane()).map((b) => text(b))

/** 展开江苏省，选中苏州市（原型页面打开时的样子） */
async function selectSuzhou(): Promise<void> {
  await click(treeNode('江苏省'))
  await click(treeNode('苏州市'))
}

const statCards = (): { label: string; value: string; foot: string }[] =>
  all('.stp-content > .grid.c5 > .stat').map((s) => ({ label: text(s.querySelector('.label')), value: text(s.querySelector('.value')), foot: text(s.querySelector('.foot')) }))

const descriptions = (): Record<string, string> =>
  Object.fromEntries(all('.el-descriptions__label', detailPane()).map((label) => [text(label), text(label.nextElementSibling)]))

describe('地区与仓库：页面的区块', () => {
  it('标题区的说明和两个按钮、五张指标卡', async () => {
    await open()
    expect(text(document.querySelector('.stp-page-head p'))).toBe(
      '地区采用国家行政区划代码（省 → 市 → 区县）；钢贸多用第三方仓库，多家企业共用同一仓库，因此维护平台级标准仓库库，并把企业上传的仓库原文映射到标准仓库。',
    )
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['同步行政区划', '新增标准仓库'])

    expect(statCards()).toEqual([
      { label: '行政区划（国家标准代码）', value: '18省级', foot: '地级 45县级 41版本 2025' },
      { label: '标准仓库', value: '17个', foot: '启用 17疑似重复 1停用 0' },
      { label: '仓库别名', value: '77个', foot: '仓库映射率 暂无' },
      /* 这两张卡片的数现在没有接口：不写 0，写“—”和“暂无” */
      { label: '仓库映射待确认', value: '—项', foot: '企业的仓库映射上线后才有' },
      { label: '上游自定义销售大区', value: '—个', foot: '涉及购买主体 暂无不可用 暂无' },
    ])
  })

  it('行政区划树：先列出省级并展开第一个；选中的地区在右边显示详情', async () => {
    await open()
    expect(treeNames().slice(0, 3)).toEqual(['天津市', '市辖区', '河北省'])
    expect(all('.rg-tree .el-tree-node.is-current > .el-tree-node__content').map((n) => text(n.querySelector('.node > span')))).toEqual(['天津市'])
    expect(all('.rg-tree .node .cd').slice(0, 2).map((n) => text(n))).toEqual(['120000', '120100'])

    const title = detailPane().querySelector('.card-title')!
    expect(text(title.querySelector('span'))).toBe('天津市所选地区详情')
    expect(text(title.querySelector('.right .el-tag'))).toBe('启用')
    expect(hasButton('区划变更记录', title)).toBe(true)
    expect(descriptions()).toEqual({
      行政区划代码: '120000',
      层级: '省级',
      上级: '—',
      在该地区有仓库的企业数: '1,144 家',
      标准仓库数: '1 个',
      对上游披露: '可披露',
    })
  })

  it('点地级市：详情和标准仓库跟着换；点开地级市才去取它的区县', async () => {
    await open()
    expect(calls.filter((c) => c.id === 'listRegions').map((c) => c.query)).toEqual([{}])
    await selectSuzhou()

    expect(calls.filter((c) => c.id === 'listRegions').map((c) => c.query)).toEqual([{}, { parentCode: '320500' }])
    expect(treeNames()).toEqual(expect.arrayContaining(['虎丘区', '相城区', '张家港市']))
    expect(text(detailPane().querySelector('.card-title span'))).toBe('江苏省 · 苏州市所选地区详情')
    expect(descriptions()).toMatchObject({ 行政区划代码: '320500', 层级: '地级', 上级: '江苏省', 标准仓库数: '4 个', 对上游披露: '可披露（最细地区粒度）' })
    expect(text(detailPane().querySelector('.sec-title > span'))).toBe('标准仓库库苏州市范围内 4 个')
    expect(warehouseNames()).toEqual(['苏州望亭库', '苏州浒关钢材库', '张家港金港物流 3 号库', '苏州望亭物流园库'])

    /* 区县：只用于仓库地址归属，不对上游披露 */
    await click(treeNode('相城区'))
    expect(descriptions()).toMatchObject({ 行政区划代码: '320507', 层级: '县级', 上级: '苏州市', 对上游披露: '不披露，仅用于仓库地址归属' })
    expect(warehouseNames()).toEqual(['苏州望亭库', '苏州望亭物流园库'])
  })

  it('标准仓库库：列和原型一样，别名数带提示，疑似重复有标记，表下面有口径说明', async () => {
    await open()
    await selectSuzhou()
    const pane = detailPane()
    expect(headers(pane)).toEqual(['仓库名称', '地址', '所在市', '别名数', '使用企业数', '状态', '操作'])
    expect(rows(pane)[0]).toEqual(['苏州望亭库WH-320500-001', '相城区望亭镇迎湖路 88 号', '苏州市', '6', '84 家', '启用', '编辑合并'])
    expect(rows(pane)[3].slice(4, 6)).toEqual(['9 家', '疑似重复'])
    expect(all('.el-tag', row('苏州望亭物流园库')).map((t) => t.className)).toEqual([expect.stringContaining('el-tag--warning')])
    expect(pane.querySelector<HTMLInputElement>('.sec-title input.el-input__inner')!.placeholder).toBe('仓库名称 / 编码 / 别名')
    expect(text(pane.querySelector('.sec-title .el-checkbox'))).toBe('只看所选地区')
    expect(text(pane.lastElementChild)).toBe('“使用企业数”为在该仓库有库存或出库记录的企业计数。后台不展示任何企业在各仓库的库存量、出库量。')
  })

  it('只看所选地区可以去掉；按名称、编码、别名查找走接口', async () => {
    await open()
    await selectSuzhou()
    const pane = detailPane()
    await click(pane.querySelector('.sec-title .el-checkbox__original')!)
    expect(text(pane.querySelector('.sec-title > span'))).toBe('标准仓库库全部 17 个')
    expect(calls.filter((c) => c.id === 'listWarehouses').at(-1)!.query).toEqual({ pageSize: 50 })

    await type(pane.querySelector('.sec-title input.el-input__inner')!, ' 钱桥 ')
    await sleep(350)
    await settle()
    expect(calls.filter((c) => c.id === 'listWarehouses').at(-1)!.query).toEqual({ keyword: '钱桥', pageSize: 50 })
    expect(warehouseNames()).toEqual(['无锡惠山库'])

    await type(pane.querySelector('.sec-title input.el-input__inner')!, '没有这个仓库')
    await sleep(350)
    await settle()
    expect(text(pane.querySelector('.el-table__empty-block'))).toBe('没有名称、编码或别名对得上的标准仓库')
  })

  it('所选地区没有仓库：说明，并给“查看全部”', async () => {
    await open()
    await click(treeNode('河北省'))
    await click(treeNode('石家庄市'))
    const pane = detailPane()
    expect(text(pane.querySelector('.el-table__empty-block'))).toBe('所选地区暂无标准仓库查看全部')
    await click(button('查看全部', pane))
    expect(pane.querySelector<HTMLInputElement>('.sec-title .el-checkbox__original')!.checked).toBe(false)
    expect(warehouseNames()).toHaveLength(17)
  })

  it('仓库映射待确认队列、上游自定义销售大区：区块、表头、说明照原型，现在没有接口，表里说明原因', async () => {
    await open()
    const queue = card('仓库映射待确认队列')
    expect(text(queue.querySelector('.card-title small'))).toBe('企业上传的仓库原文无法高置信度匹配到标准仓库；待确认期间该仓库的数据不参与聚合')
    expect(headers(queue).slice(1)).toEqual(['企业上传的仓库原文', '企业填报的所在市', '出现企业数', '推荐标准仓库', '置信度', '操作'])
    expect(text(queue.querySelector('.el-table__empty-block'))).toBe('企业的仓库映射还没有上线。上线以后，匹配不上标准仓库的仓库原文会列在这里等待确认。')
    expect(button('批量确认（0）', queue).disabled).toBe(true)
    expect(text(queue.querySelector('.tbl-foot'))).toBe(
      '确认后原文写入该标准仓库的别名库，相关数据自动回补并参与聚合。日汇总模式的企业可只报仓库所在市、不报仓库名称，这类数据直接按行政区划代码归属，不进入本队列。',
    )

    const zones = card('上游自定义销售大区')
    expect(text(zones.querySelector('.card-title small'))).toBe('由各上游维护，平台只读')
    expect(text(zones.querySelector('.card-title .el-tag'))).toBe('只读')
    expect(headers(zones)).toEqual(['购买主体', '大区名称', '包含的省、市', '状态'])
    expect(text(zones.querySelector('.el-table__empty-block'))).toBe('上游的自定义销售大区还没有上线。上线以后，各厂家建的大区会列在这里。')
    /* k 是已向下游公示的当前值，不算秘密：主数据管理员没有防反推参数的权限也看得到数值（业务方 2026-12-04 确认，修订 OQ-466）；
     * 数值从公示值接口取，不写死，见下面单独的一条 */
    expect(text(zones.querySelector('.tip-box'))).toBe(
      '各厂家的大区划分不同，自定义销售大区（省、市的分组）由上游自行创建和维护，平台不代为修改。销售大区只出到品名，品名以下（规格、壁厚、材质等）不按大区出数；大区怎么划不加限制，可以含整省，也可以含个别地级市，可以改（业务方 2026-12-01 定稿；以后放开分省、分市的规格明细，销售大区仍只到品名）。品名这一级：大区视为新的层级成员，按分组整体做披露判定：大区内贡献企业数仍受 k = 5 门槛与优势度约束；同一上游的两个大区若只相差少量成员，差集须同样满足门槛，否则后创建的大区不可用。',
    )
    expect(all('button', zones)).toHaveLength(0)
  })

  it('取不到门槛 k 时，说明里不写数字，也不打扰人', async () => {
    writeMockSession({ loggedIn: true, portal: 'upstream' })
    await open()
    expect(text(card('上游自定义销售大区').querySelector('.tip-box'))).toContain('大区内贡献企业数仍受 最小贡献企业数门槛与优势度约束')
    expect(errors).toEqual([])
  })

  it('门槛 k 从公示值接口取、不经参数列表：没有防反推参数权限的主数据管理员和财务都看得到数值，取的是此刻生效的值', async () => {
    await open()
    expect(text(card('上游自定义销售大区').querySelector('.tip-box'))).toContain('大区内贡献企业数仍受 k = 5 门槛与优势度约束')
    expect(calls.some((c) => c.id === 'getDisclosureNotice')).toBe(true)
    expect(calls.some((c) => c.id === 'listParams')).toBe(false)
    expect(errors).toEqual([])
    wrapper?.unmount()

    devRole('OP_FINANCE')
    await open(['OP_FINANCE'])
    expect(text(card('上游自定义销售大区').querySelector('.tip-box'))).toContain('大区内贡献企业数仍受 k = 5 门槛与优势度约束')
    expect(errors).toEqual([])
  })

  it('地区口径说明：五条口径和一段提示，带到全品类主数据工作台的链接', async () => {
    await open()
    const note = card('地区口径说明')
    expect(all('.cal-list li', note).map((li) => text(li))).toEqual([
      '销量：默认按出库仓库所在地统计（必填、最可靠），上游可切换为按流向地统计（选填，填报率计入质量评分）。',
      '库存：按仓库所在地统计。',
      '最细粒度：对上游最细到地级市；区县只用于仓库地址归属。样本稀疏的品类可配置为到省，见 全品类主数据工作台。',
      '企业注册地不作为统计口径，仅用于名录展示。',
      '行政区划采用国家标准代码；直辖市按“省级 + 市辖区”处理。',
    ])
    expect(note.querySelector('.cal-list a')!.getAttribute('href')).toBe('/admin/master-category')
    expect(text(note.querySelector('.tip-box'))).toBe('仓库所在地反映渠道库存分布，流向地反映终端需求分布。钢材跨市、跨省销售普遍，两种口径的结果差异可能很大，上游厂家端页面固定显示当前口径。')
  })

  it('变更日志：时间按北京时间写到分钟，没有影响的写“无”', async () => {
    await open()
    const log = card('变更日志')
    expect(text(log.querySelector('.card-title small'))).toBe('地区与仓库主数据的增删改、合并、启停全部留痕')
    expect(headers(log)).toEqual(['时间', '操作人', '对象', '变更内容', '影响评估'])
    expect(rows(log)).toHaveLength(5)
    expect(rows(log)[0]).toEqual(['2026-11-23 15:40', '赵启明', '仓库 · 无锡惠山库', '新增别名“钱桥钢材市场”', '7 家企业的待映射数据自动回补'])
    expect(rows(log)[3]).toEqual(['2026-11-12 14:05', '系统', '行政区划', '与国家标准 2025 版比对，无新增、撤并', '无'])
  })
})

describe('地区与仓库：新增、编辑标准仓库', () => {
  it('新增：名称和所在地区（至少到地级）都有了才能保存；保存以后列表、指标卡、详情、变更日志都跟着变', async () => {
    const page = await open()
    await selectSuzhou()
    await click(button('新增标准仓库'))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('新增标准仓库')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['仓库名称', '所在地区', '详细地址', '别名', '状态'])
    expect(text(dlg.querySelector('.tip-box'))).toBe('新增前请先搜索是否已存在同一仓库，避免重复建档。')
    expect(button('保存', dlg).disabled).toBe(true)

    const [name, , address, alias] = all('input.el-input__inner', dlg)
    await type(name, '苏州吴江盛泽库')
    expect(button('保存', dlg).disabled).toBe(true)
    /* 只选到省级不行 */
    const cascader = page.findComponent(ElCascader)
    cascader.vm.$emit('update:modelValue', ['320000'])
    await settle(2)
    expect(text(dlg)).toContain('至少要选到地级（市），区县可以不选。')
    expect(button('保存', dlg).disabled).toBe(true)
    cascader.vm.$emit('update:modelValue', ['320000', '320500', '320509'])
    await settle(2)
    expect(button('保存', dlg).disabled).toBe(false)

    await type(address, '吴江区盛泽镇舜湖西路 1 号')
    /* 别名：回车添加，同样的不重复加；没回车的在保存时也带上 */
    await type(alias, '盛泽库')
    await new DOMWrapper(alias).trigger('keyup.enter')
    await type(alias, ' 盛泽库 ')
    await new DOMWrapper(alias).trigger('keyup.enter')
    await settle(2)
    expect(all('.el-tag', dlg).map((t) => text(t))).toEqual(['盛泽库'])
    await type(alias, '盛泽仓')

    await click(button('保存', dlg))
    expect(calls.find((c) => c.id === 'createWarehouse')!.body).toEqual({
      name: '苏州吴江盛泽库',
      cityCode: '320500',
      districtCode: '320509',
      address: '吴江区盛泽镇舜湖西路 1 号',
      aliases: ['盛泽库', '盛泽仓'],
      status: 'enabled',
    })
    expect(dialogOpen()).toBe(false)
    expect(messages()).toEqual(['标准仓库已新增'])
    expect(warehouseNames()).toContain('苏州吴江盛泽库')
    /* 新建的仓库还没有使用企业数：写“暂无”，不写 0 */
    expect(all('td', row('苏州吴江盛泽库')).map((td) => text(td)).slice(3, 6)).toEqual(['2', '暂无', '启用'])
    expect(statCards()[1]).toMatchObject({ value: '18个', foot: '启用 18疑似重复 1停用 0' })
    expect(statCards()[2].value).toBe('79个')
    expect(descriptions()['标准仓库数']).toBe('5 个')
    expect(rows(card('变更日志'))[0].slice(2, 4)).toEqual(['仓库 · 苏州吴江盛泽库', '新增标准仓库（WH-320500-005，江苏省 · 苏州市 · 吴江区）'])
  })

  it('新增到别的地区：建完改成看全部，免得在表里找不到；区县可以不选', async () => {
    const page = await open()
    await selectSuzhou()
    await click(button('新增', detailPane()))
    const dlg = dialog()
    await type(all('input.el-input__inner', dlg)[0], '南京江宁库')
    page.findComponent(ElCascader).vm.$emit('update:modelValue', ['320000', '320100'])
    await settle(2)
    await click(button('保存', dlg))
    expect(calls.find((c) => c.id === 'createWarehouse')!.body).toEqual({ name: '南京江宁库', cityCode: '320100', address: '', aliases: [], status: 'enabled' })
    expect(detailPane().querySelector<HTMLInputElement>('.sec-title .el-checkbox__original')!.checked).toBe(false)
    expect(warehouseNames()).toContain('南京江宁库')
  })

  it('新增的仓库地址和同市另一个仓库基本一样：建得成，标成疑似重复并提醒合并', async () => {
    const page = await open()
    await selectSuzhou()
    await click(button('新增标准仓库'))
    const dlg = dialog()
    await type(all('input.el-input__inner', dlg)[0], '浒关兴贤路库')
    page.findComponent(ElCascader).vm.$emit('update:modelValue', ['320000', '320500'])
    await type(all('input.el-input__inner', dlg)[2], '虎丘区浒墅关镇兴贤路 16 号北门')
    await click(button('保存', dlg))
    expect(messages()).toEqual(['标准仓库已新增。它的地址和同市另一个仓库基本一样，已标成“疑似重复”，确实是同一个仓库的请合并'])
    expect(text(row('浒关兴贤路库').querySelector('.el-tag'))).toBe('疑似重复')
  })

  it('同市已经有同名的仓库或别名：保存不了，弹窗留着，错误交给统一处理去提示', async () => {
    const page = await open()
    await selectSuzhou()
    await click(button('新增标准仓库'))
    const dlg = dialog()
    await type(all('input.el-input__inner', dlg)[0], '望亭库')
    page.findComponent(ElCascader).vm.$emit('update:modelValue', ['320000', '320500'])
    await settle(2)
    await click(button('保存', dlg))
    expect(errors.map((e) => [e.code, e.message])).toEqual([[3603, '同一个地级市里已经有同名的标准仓库或别名：苏州望亭库']])
    expect(dialogOpen()).toBe(true)
    expect(button('保存', dialog()).disabled).toBe(false)
    expect(messages()).toEqual([])
    expect(warehouseNames()).toHaveLength(4)
  })

  it('编辑：所在地区不能改；改名、加别名、去别名、停用一次保存', async () => {
    const page = await open()
    await selectSuzhou()
    await click(button('编辑', row('苏州浒关钢材库')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑标准仓库 · WH-320500-002')
    expect(text(dlg.querySelector('.tip-box'))).toBe('已有数据的仓库不可修改所在市（会改变历史地区口径）；确需调整请走“合并”或新建。')
    const cascader = page.findComponent(ElCascader)
    expect(cascader.props('disabled')).toBe(true)
    expect(cascader.props('modelValue')).toEqual(['320000', '320500', '320505'])
    const [name, , address, alias] = all<HTMLInputElement>('input.el-input__inner', dlg)
    expect([name.value, address.value]).toEqual(['苏州浒关钢材库', '虎丘区浒墅关镇兴贤路 16 号'])
    expect(all('.el-tag', dlg).map((t) => text(t))).toEqual(['浒关库', '浒墅关库', '新区浒关', '浒关钢材市场库', '浒关仓'])

    await type(name, '苏州浒墅关钢材库')
    await click(all('.el-tag .el-tag__close', dlg)[4])
    await type(alias, '兴贤路库')
    await new DOMWrapper(alias).trigger('keyup.enter')
    await click(all('.el-radio__original', dlg)[1])
    await click(button('保存', dlg))

    expect(calls.find((c) => c.id === 'updateWarehouse')!.body).toEqual({
      name: '苏州浒墅关钢材库',
      address: '虎丘区浒墅关镇兴贤路 16 号',
      aliases: ['浒关库', '浒墅关库', '新区浒关', '浒关钢材市场库', '兴贤路库'],
      status: 'disabled',
    })
    expect(messages()).toEqual(['标准仓库已更新'])
    /* 旧名称由后端留作别名，所以别名是 6 个 */
    expect(all('td', row('苏州浒墅关钢材库')).map((td) => text(td)).slice(3, 6)).toEqual(['6', '61 家', '停用'])
    expect(statCards()[1].foot).toBe('启用 16疑似重复 1停用 1')
    expect(rows(card('变更日志'))[0][3]).toBe('名称由“苏州浒关钢材库”改为“苏州浒墅关钢材库”；别名由 5 个改为 6 个；停用')

    /* 再点开：是改过以后的内容；重新启用 */
    await click(button('编辑', row('苏州浒墅关钢材库')))
    expect(all('.el-tag', dialog()).map((t) => text(t))).toEqual(['浒关库', '浒墅关库', '新区浒关', '浒关钢材市场库', '兴贤路库', '苏州浒关钢材库'])
    await click(all('.el-radio__original', dialog())[0])
    await click(button('保存', dialog()))
    expect(text(row('苏州浒墅关钢材库').querySelector('.el-tag'))).toBe('启用')
    expect(rows(card('变更日志'))[0].slice(3)).toEqual(['重新启用', '重新作为自动匹配的候选'])
  })

  it('取消：不发请求，下次打开是干净的', async () => {
    await open()
    await click(button('新增标准仓库'))
    await type(all('input.el-input__inner', dialog())[0], '写了一半')
    await click(button('取消', dialog()))
    expect(dialogOpen()).toBe(false)
    expect(calls.some((c) => c.id === 'createWarehouse')).toBe(false)
    await click(button('新增标准仓库'))
    expect(all<HTMLInputElement>('input.el-input__inner', dialog())[0].value).toBe('')
  })
})

describe('地区与仓库：合并重复仓库', () => {
  it('疑似重复的默认选中它疑似重复的那一个；看过影响评估才能确认；合并以后被合并的不再列出', async () => {
    await open()
    await selectSuzhou()
    await click(button('合并', row('苏州望亭物流园库')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('合并重复仓库')
    expect(all('.el-form-item', dlg).map((f) => text(f))[0]).toBe('被合并仓库苏州望亭物流园库WH-320500-004 · 相城区望亭镇迎湖路 88 号东门')
    /* 目标只在同一个地级市里启用的仓库里选 */
    expect(calls.filter((c) => c.id === 'listWarehouses').at(-1)!.query).toEqual({ regionCode: '320500', status: 'enabled', pageSize: 100 })
    expect(calls.filter((c) => c.id === 'previewWarehouseMerge').map((c) => c.query)).toEqual([{ targetId: '1001' }])

    expect(all('.impact > div', dlg).map((d) => text(d))).toEqual(['受影响企业数9 家', '企业侧映射暂无', '历史数据量暂无', '别名迁移3 个'])
    expect(all('.plain-table tr', dlg).map((tr) => text(tr))).toEqual([
      '地区口径是否变化不变 两个仓库同属苏州市，省、市层级聚合结果不受影响',
      '是否触发重算仓库级自查汇总重算；对上游的省、市层级聚合无需重算',
      '企业侧可见变化企业自查页中仓库标准名称变更',
    ])
    expect(text(dlg.querySelector('.tip-box'))).toBe(
      '仅允许同一地级市内的仓库合并。跨市合并会改变历史数据的地区归属，不提供此操作。合并后被合并仓库的名称与别名全部迁入目标仓库的别名库，操作留痕且不可撤销。',
    )

    await click(button('确认合并', dlg))
    expect(calls.find((c) => c.id === 'mergeWarehouse')!.body).toEqual({ targetId: '1001' })
    expect(messages()).toEqual(['已合并，别名已迁移'])
    expect(dialogOpen()).toBe(false)
    expect(warehouseNames()).toEqual(['苏州望亭库', '苏州浒关钢材库', '张家港金港物流 3 号库'])
    expect(all('td', row('苏州望亭库')).map((td) => text(td)).slice(3, 6)).toEqual(['9', '93 家', '启用'])
    expect(statCards()[1]).toMatchObject({ value: '16个', foot: '启用 16疑似重复 0停用 0' })
    expect(rows(card('变更日志'))[0].slice(2)).toEqual(['仓库 · 苏州望亭库', '合并“苏州望亭物流园库”到“苏州望亭库”（同属苏州市）', '别名迁移 3 个；省、市层级聚合不变'])
  })

  it('不是疑似重复的：先选目标，选了才出影响评估，没选不能确认', async () => {
    const page = await open()
    await selectSuzhou()
    await click(button('合并', row('张家港金港物流 3 号库')))
    const dlg = dialog()
    expect(button('确认合并', dlg).disabled).toBe(true)
    expect(dlg.querySelector('.impact')).toBeNull()
    expect(calls.some((c) => c.id === 'previewWarehouseMerge')).toBe(false)
    const select = page.findComponent(ElSelect)
    expect(select.props('placeholder')).toBe('选择同一地级市内的标准仓库')

    select.vm.$emit('update:modelValue', '1003')
    await settle()
    expect(all('.impact > div', dlg).map((d) => text(d))).toEqual(['受影响企业数37 家', '企业侧映射暂无', '历史数据量暂无', '别名迁移4 个'])
    expect(button('确认合并', dlg).disabled).toBe(false)
  })

  it('后端不让合并（目标刚被别人停用）：提示交给统一处理，选择清掉，不能确认', async () => {
    const page = await open()
    await selectSuzhou()
    await click(button('合并', row('张家港金港物流 3 号库')))
    /* 弹窗开着的时候，别人把目标停用了 */
    const stopped = await callMock(mocks, 'updateWarehouse', { params: { warehouseId: '1003' }, body: { name: '苏州浒关钢材库', address: '虎丘区浒墅关镇兴贤路 16 号', aliases: [], status: 'disabled' } })
    expect(stopped.status).toBe(200)
    page.findComponent(ElSelect).vm.$emit('update:modelValue', '1003')
    await settle()
    expect(errors.map((e) => [e.code, e.message])).toEqual([[3607, '合并的目标要是另一个启用的仓库']])
    expect(page.findComponent(ElSelect).props('modelValue')).toBe('')
    expect(button('确认合并', dialog()).disabled).toBe(true)
    expect(calls.some((c) => c.id === 'mergeWarehouse')).toBe(false)
  })
})

describe('地区与仓库：同步行政区划、区划变更记录', () => {
  async function pickFile(dlg: HTMLElement, name: string, content: string): Promise<void> {
    const input = dlg.querySelector<HTMLInputElement>('input[type=file]')!
    Object.defineProperty(input, 'files', { configurable: true, value: [new File([content], name)] })
    await new DOMWrapper(input).trigger('change')
    await settle()
  }

  it('先比对再生效：三项都填了才能比对；比对只列差异不改数据；确认以后字典、指标卡、变更日志跟着变', async () => {
    await open()
    await click(button('同步行政区划'))
    let dlg = dialog()
    expect(text(dlg.querySelector('.op-desc'))).toBe('与国家标准的最新版本比对，有撤并或更名的列出差异，确认后生效。')
    expect(button('比对', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：版本、数据来源、清单文件')

    const [version, source] = all('input.el-input__inner', dlg)
    await type(version, '2026')
    await type(source, '民政部 2026 年县级以上行政区划代码')
    await pickFile(dlg, 'regions.csv', '代码,名称\n320500,苏州市\n320571,苏州工业园区\n120000,天津\n')
    expect(text(dlg.querySelector('.op-file .nm'))).toBe('regions.csv移除')
    expect(text(dlg)).toContain('读到 3 个代码。')
    expect(button('比对', dlg).disabled).toBe(false)

    await click(button('比对', dlg))
    expect(calls.find((c) => c.id === 'previewRegionSync')!.body).toEqual({
      version: '2026',
      sourceNote: '民政部 2026 年县级以上行政区划代码',
      full: false,
      items: [
        { regionCode: '320500', name: '苏州市', level: 'city', parentCode: '320000' },
        { regionCode: '320571', name: '苏州工业园区', level: 'district', parentCode: '320500' },
        { regionCode: '120000', name: '天津', level: 'province' },
      ],
    })
    dlg = dialog()
    expect(text(dlg.querySelector('.op-desc'))).toBe('版本 2026 和字典比对的结果。还没有生效，确认以后才写进字典。')
    expect(all('.sync-counts > div', dlg).map((d) => text(d))).toEqual(['新增1', '更名1', '调整上级0', '停用0', '重新启用0'])
    expect(rows(dlg)).toEqual([
      ['320571', '新增', '县级', '苏州工业园区', '320500', '—', '—'],
      ['120000', '更名', '省级', '天津市 → 天津', '—', '—', '—'],
    ])
    /* 到这里什么都没有改 */
    expect(calls.some((c) => c.id === 'applyRegionSync')).toBe(false)
    expect(statCards()[0].foot).toBe('地级 45县级 41版本 2025')

    await click(button('确认生效', dlg))
    expect(calls.find((c) => c.id === 'applyRegionSync')!.body).toMatchObject({ version: '2026', baseSyncId: '1', full: false })
    expect(messages()).toEqual(['行政区划已同步到版本 2026'])
    expect(dialogOpen()).toBe(false)
    expect(statCards()[0].foot).toBe('地级 45县级 42版本 2026')
    expect(treeNames()[0]).toBe('天津')
    expect(text(detailPane().querySelector('.card-title span'))).toBe('天津所选地区详情')
    expect(rows(card('变更日志'))[0].slice(2, 4)).toEqual(['行政区划', '同步行政区划（2026）：新增 1、更名 1、调整上级 0、停用 0、重新启用 0'])
  })

  it('清单和字典一样：没有可以生效的变化，不能确认；可以返回修改', async () => {
    await open()
    await click(button('同步行政区划'))
    const dlg = dialog()
    await type(all('input.el-input__inner', dlg)[0], '2026')
    await type(all('input.el-input__inner', dlg)[1], '同一份清单')
    await pickFile(dlg, 'same.json', JSON.stringify([{ regionCode: '320500', name: '苏州市' }]))
    await click(button('比对', dlg))
    expect(text(dialog().querySelector('.el-table__empty-block'))).toBe('清单和字典一致，没有需要生效的变化')
    expect(button('确认生效', dialog()).disabled).toBe(true)
    await click(button('返回修改', dialog()))
    expect(all<HTMLInputElement>('input.el-input__inner', dialog())[0].value).toBe('2026')
    expect(text(dialog().querySelector('.op-file .nm'))).toBe('same.json移除')
  })

  it('清单文件读不出来：当场说明哪里不对，不能比对', async () => {
    await open()
    await click(button('同步行政区划'))
    const dlg = dialog()
    await type(all('input.el-input__inner', dlg)[0], '2026')
    await type(all('input.el-input__inner', dlg)[1], '写错的清单')
    await pickFile(dlg, 'bad.csv', '320500,苏州市\n3205,苏州')
    expect(text(dlg)).toContain('第 2 行：行政区划代码要是 6 位数字')
    expect(button('比对', dlg).disabled).toBe(true)
    await click(dlg.querySelector('.op-file .nm a')!)
    expect(text(dlg.querySelector('.op-file'))).toBe('选择文件尚未选择')
  })

  it('勾了“清单是完整的”并带明确停用的代码：停用的列出并入了哪个代码、那里有几个标准仓库', async () => {
    await open()
    await click(button('同步行政区划'))
    const dlg = dialog()
    await type(all('input.el-input__inner', dlg)[0], '2026')
    await type(all('input.el-input__inner', dlg)[1], '撤并')
    await pickFile(dlg, 'merge.json', JSON.stringify({ items: [{ regionCode: '320508', name: '姑苏区' }], retired: [{ regionCode: '320507', successorCode: '320508' }] }))
    expect(text(dlg)).toContain('读到 1 个代码，另有 1 个要停用的代码。')
    await click(dlg.querySelector('.el-checkbox__original')!)
    await click(button('比对', dlg))
    expect(calls.find((c) => c.id === 'previewRegionSync')!.body).toMatchObject({ full: true, retired: [{ regionCode: '320507', successorCode: '320508' }] })
    expect(rows(dialog())).toEqual([['320507', '停用', '县级', '相城区', '320500', '320508', '2 个']])
  })

  it('比对以后字典被别人更新过：生效被拒绝，回到上一步重新比对', async () => {
    await open()
    await click(button('同步行政区划'))
    const dlg = dialog()
    await type(all('input.el-input__inner', dlg)[0], '2026')
    await type(all('input.el-input__inner', dlg)[1], '晚了一步')
    await pickFile(dlg, 'a.csv', '320571,苏州工业园区')
    await click(button('比对', dlg))
    /* 别人先生效了一批 */
    const other = await callMock(mocks, 'previewRegionSync', { body: { version: '2026a', sourceNote: '别人的清单', full: false, items: [{ regionCode: '120000', name: '天津', level: 'province' }] } })
    const applied = await callMock(mocks, 'applyRegionSync', {
      body: { version: '2026a', sourceNote: '别人的清单', full: false, items: [{ regionCode: '120000', name: '天津', level: 'province' }], baseSyncId: (other.body as { data: { baseSyncId: string } }).data.baseSyncId },
    })
    expect(applied.status).toBe(200)
    await click(button('确认生效', dialog()))
    expect(errors.map((e) => [e.code, e.message])).toEqual([[3609, '行政区划已经被更新过，请重新比对']])
    expect(dialogOpen()).toBe(true)
    expect(hasButton('比对', dialog())).toBe(true)
    expect(calls.filter((c) => c.id === 'applyRegionSync')).toHaveLength(1)
  })

  it('区划变更记录：列出历次同步；初始数据那一批标明没有对照官方文件核对过，点开没有逐条的记录', async () => {
    await open()
    await click(button('区划变更记录'))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('区划变更记录')
    expect(headers(dlg).slice(1)).toEqual(['生效时间', '版本', '来历', '新增', '更名', '调整上级', '停用', '重新启用', '操作人'])
    expect(rows(dlg)).toEqual([['', '2026-11-12 14:05', '2025', '初始数据（没有对照官方文件核对过）原型的示例数据，只有原型页面上出现的省、市、区县', '104', '0', '0', '0', '0', '系统']])
    await click(dlg.querySelector('.el-table__expand-icon')!)
    expect(calls.filter((c) => c.id === 'listRegionSyncChanges').map((c) => c.query)).toEqual([{ pageSize: 20 }])
    expect(text(dlg.querySelector('.sync-changes'))).toBe('初始数据这一批没有逐条的记录。')
    await click(button('关闭', dlg))
    expect(dialogOpen()).toBe(false)
  })

  it('区划变更记录：同步过的那一批点开是逐条的变化', async () => {
    await open()
    await click(button('同步行政区划'))
    const dlg = dialog()
    await type(all('input.el-input__inner', dlg)[0], '2026')
    await type(all('input.el-input__inner', dlg)[1], '民政部')
    await pickFile(dlg, 'a.csv', '320571,苏州工业园区\n120000,天津')
    await click(button('比对', dlg))
    await click(button('确认生效', dialog()))

    await click(button('区划变更记录'))
    const history = dialog()
    expect(rows(history).map((r) => r.slice(1, 4))).toEqual([
      [expect.stringMatching(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/), '2026', '用官方清单同步民政部'],
      ['2026-11-12 14:05', '2025', expect.stringContaining('初始数据')],
    ])
    await click(history.querySelector('.el-table__expand-icon')!)
    expect(all('.sync-changes .plain-table tbody tr', history).map((tr) => all('td', tr).map((td) => text(td)))).toEqual([
      ['320571', '新增', '县级', '苏州工业园区', '320500', '—'],
      ['120000', '更名', '省级', '天津市 → 天津', '—', '—'],
    ])
  })
})

describe('地区与仓库：只读、加载中、出错、数据多', () => {
  it('运营专员只读：看得到全部内容，没有任何改数据的按钮，也没有“操作”一列', async () => {
    await open(['OP_OPERATOR'])
    await selectSuzhou()
    expect(document.querySelector('.stp-page-head .actions')?.children.length ?? 0).toBe(0)
    for (const label of ['同步行政区划', '新增标准仓库', '新增', '编辑', '合并', '批量确认（0）']) expect(hasButton(label), label).toBe(false)
    expect(headers(detailPane())).toEqual(['仓库名称', '地址', '所在市', '别名数', '使用企业数', '状态'])
    expect(warehouseNames()).toHaveLength(4)
    /* 只读的人照样能看区划变更记录 */
    await click(button('区划变更记录'))
    expect(rows(dialog())).toHaveLength(1)
  })

  it('超级管理员和主数据管理员一样可以操作', async () => {
    await open(['OP_SUPER'])
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['同步行政区划', '新增标准仓库'])
    expect(headers(detailPane())).toContain('操作')
  })

  it('加载中：数据没回来以前各块显示加载中，不显示“没有数据”', async () => {
    delay = 150
    const app = await makeApp(sessionOf('admin', { roles: ['OP_MASTER'] }), '/admin/master-region')
    const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(MasterRegion)) })
    wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
    await settle(3)
    expect(document.querySelector('.rg-tree .el-loading-mask')).not.toBeNull()
    expect(card('变更日志').querySelector('.el-loading-mask')).not.toBeNull()
    expect(text(document.querySelector('.rg-tree'))).not.toContain('还没有数据')
    expect(text(card('变更日志').querySelector('.el-table__empty-block'))).toBe('')
    expect(statCards()[0].value).toBe('—省级')
    await sleep(700)
    await settle()
    expect(document.querySelector('.rg-tree .el-loading-mask')).toBeNull()
    expect(treeNames()[0]).toBe('天津市')
    expect(statCards()[0].value).toBe('18省级')
  })

  it('出错：每一块各自说明没有取到并给“重试”，重试成功以后恢复', async () => {
    fault = { code: 5002 }
    await open()
    expect(text(document.querySelector('.rg-tree'))).toBe('行政区划没有取到重试')
    expect(text(card('变更日志').querySelector('.el-table__empty-block'))).toBe('变更日志没有取到重试')
    expect(text(document.querySelector('.stp-content'))).toContain('上面有指标没有取到。')
    expect(statCards().map((s) => s.value)).toEqual(['—省级', '—个', '—个', '—项', '—个'])
    expect(errors.length).toBeGreaterThan(0)
    expect(errors.every((e) => e.code === 5002)).toBe(true)

    fault = null
    await click(button('重试', document.querySelector('.rg-tree')!))
    expect(treeNames()[0]).toBe('天津市')
    expect(descriptions()['行政区划代码']).toBe('120000')
    await click(button('重试', card('变更日志')))
    expect(rows(card('变更日志'))).toHaveLength(5)
    await click(all('button').find((b) => text(b) === '重试')!)
    expect(statCards()[1].value).toBe('17个')
    expect(text(document.querySelector('.stp-content'))).not.toContain('上面有指标没有取到。')
  })

  it('标准仓库取不到、所选地区的详情取不到：各自说明并给“重试”', async () => {
    await open()
    fault = { code: 5001, operationId: 'listWarehouses' }
    await click(treeNode('江苏省'))
    expect(text(detailPane().querySelector('.el-table__empty-block'))).toBe('标准仓库没有取到重试')
    fault = { code: 5001, operationId: 'getRegion' }
    await click(treeNode('苏州市'))
    expect(text(detailPane())).toContain('所选地区的详情没有取到。')
    expect(descriptions()['行政区划代码']).toBe('—')
    fault = null
    await click(button('重试', detailPane().querySelector('.el-descriptions')!.parentElement!.nextElementSibling!))
    expect(descriptions()['行政区划代码']).toBe('320500')
  })

  it('空数据：字典、仓库、变更日志都没有时各自说明', async () => {
    override = (req) => {
      if (req.operationId === 'listRegions') return { items: [] }
      if (req.operationId === 'listWarehouses') return { items: [], nextCursor: null, keywordTruncated: false }
      if (req.operationId === 'listRegionChangeLogs') return { items: [], nextCursor: null }
      return undefined
    }
    await open()
    expect(text(document.querySelector('.rg-tree'))).toBe('行政区划字典里还没有数据')
    expect(text(detailPane().querySelector('.card-title span'))).toBe('—所选地区详情')
    expect(text(card('变更日志').querySelector('.el-table__empty-block'))).toBe('还没有变更记录')
    await click(detailPane().querySelector('.sec-title .el-checkbox__original')!)
    expect(text(detailPane().querySelector('.el-table__empty-block'))).toBe('还没有标准仓库')
  })

  it('数据多：仓库和变更日志一页一页取，“加载更多”带上一页给的游标；关键字太宽时提醒写具体些', async () => {
    const warehouse = (i: number): Record<string, unknown> => ({
      warehouseId: String(5000 + i),
      warehouseCode: `WH-120100-${String(i).padStart(3, '0')}`,
      name: `天津测试库 ${i}`,
      address: '',
      provinceCode: '120000',
      provinceName: '天津市',
      cityCode: '120100',
      cityName: '天津市',
      districtCode: null,
      districtName: null,
      regionName: '天津市',
      aliases: [],
      aliasCount: 0,
      enterpriseCount: null,
      status: 'enabled',
      suspectedDuplicate: false,
      duplicateOfId: null,
      mergedIntoId: null,
      updatedAt: '2026-11-01T09:00:00+08:00',
    })
    const log = (i: number): Record<string, unknown> => ({ logId: String(i), occurredAt: '2026-11-01T09:00:00+08:00', operatorName: '测试', objectType: 'warehouse', objectId: '1', objectName: `库 ${i}`, action: 'update', content: '改了地址', impact: null })
    override = (req) => {
      const cursor = (req.query as Record<string, unknown> | undefined)?.cursor
      if (req.operationId === 'listWarehouses') {
        return cursor === 'w2' ? { items: [warehouse(51)], nextCursor: null, keywordTruncated: false } : { items: Array.from({ length: 50 }, (_, i) => warehouse(i + 1)), nextCursor: 'w2', keywordTruncated: true }
      }
      if (req.operationId === 'listRegionChangeLogs') {
        return cursor === 'l2' ? { items: [log(21)], nextCursor: null } : { items: Array.from({ length: 20 }, (_, i) => log(i + 1)), nextCursor: 'l2' }
      }
      return undefined
    }
    await open()
    const pane = detailPane()
    expect(text(pane.querySelector('.sec-title > span'))).toBe('标准仓库库天津市范围内 已显示 50 个')
    expect(text(pane.querySelector('.tbl-foot'))).toBe('对得上的仓库太多，只在前一部分里查找；请把关键字写得更具体，或者勾上“只看所选地区”。加载更多')
    await click(button('加载更多', pane))
    expect(calls.filter((c) => c.id === 'listWarehouses').at(-1)!.query).toEqual({ regionCode: '120000', cursor: 'w2', pageSize: 50 })
    expect(warehouseNames()).toHaveLength(51)
    expect(text(pane.querySelector('.sec-title > span'))).toBe('标准仓库库天津市范围内 51 个')
    expect(hasButton('加载更多', pane)).toBe(false)

    const logs = card('变更日志')
    expect(rows(logs)).toHaveLength(20)
    await click(button('加载更多', logs))
    expect(calls.filter((c) => c.id === 'listRegionChangeLogs').at(-1)!.query).toEqual({ pageSize: 20, cursor: 'l2' })
    expect(rows(logs)).toHaveLength(21)
    expect(hasButton('加载更多', logs)).toBe(false)
  })

  it('行政区划的查找：走接口，结果连同上级画成展开的树；清空以后回到整棵树', async () => {
    await open()
    const input = document.querySelector<HTMLInputElement>('.rg-wrap > div:first-child input.el-input__inner')!
    expect(input.placeholder).toBe('搜索名称或代码')
    await type(input, '相城')
    await sleep(350)
    await settle()
    expect(calls.filter((c) => c.id === 'listRegions').at(-1)!.query).toEqual({ keyword: '相城', maxLevel: 3 })
    expect(treeNames()).toEqual(['江苏省', '苏州市', '相城区'])
    await click(treeNode('相城区'))
    expect(descriptions()['行政区划代码']).toBe('320507')

    await type(input, '没有这个地方')
    await sleep(350)
    await settle()
    expect(text(document.querySelector('.rg-tree'))).toBe('没有名称或代码对得上的地区')

    await type(input, '')
    await settle()
    expect(treeNames()[0]).toBe('天津市')
  })
})
