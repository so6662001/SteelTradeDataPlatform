/* PG-O11 防反推参数：页面的各个区块、全部操作和弹窗（修改参数、两项一起改、公告预览、复核通过、驳回、撤回、生效前撤销），
 * 以及空数据、加载中、出错、只读角色几种状态。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路），mock 的示例数据是原型页面上的那些：登录的人是林若彤，
 * 待复核的那一条是吴靖提交的。搭台、找东西的小工具借用全品类主数据工作台测试的那一套（master-category.kit.ts），只是挂的页面不同。 */
import { mount } from '@vue/test-utils'
import { ElConfigProvider, ElMessage } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import type { ParamChange, ParamChangePage, ParamList } from '@/api/sdp-biz-api'
import type { RoleCode } from '@/config/roles'
import { PROTO_HISTORY, PROTO_PENDING, resetParamMocks, setParamMockSubmitter } from '@/mock/handlers/params'
import type { InterceptedRequest } from '@/request'
import PrivacyParams from '@/views/admin/privacy-params.vue'
import { PARAM_COPY, TEST_CASES, WAITING, addDays, today } from '@/views/admin/privacy-params/text'
import { makeApp, sessionOf } from '../helpers/app'
import { all, bizError, box, button, click, dialog, emptyText, hasButton, headers, kit, messages, one, openTitles, plainHead, plainRows, requested, rowOf, rows, setValue, settle, sleep, switchTab, tabLabels, text, type, until, useKit, writes } from './master-category.kit'

useKit()
beforeEach(() => {
  resetParamMocks()
  lastData = null
})

const TODAY = today()
/** 表单默认的生效日期：今天 + 7 天公告 + 3 天留给复核 */
const DEFAULT_EFF = addDays(TODAY, 10)
const P = PROTO_PENDING[0]

async function open(roles: RoleCode[] = ['OP_SUPER']): Promise<void> {
  const app = await makeApp(sessionOf('admin', { roles, userName: '林若彤' }), '/admin/privacy-params')
  kit.router = app.router
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(PrivacyParams)) })
  kit.wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await settle()
}

/** 重新进一次页面（换了一个人来看的时候用） */
async function reopen(roles: RoleCode[] = ['OP_SUPER']): Promise<void> {
  kit.wrapper?.unmount()
  ElMessage.closeAll()
  await open(roles)
}

const content = (): HTMLElement => one('.stp-content')
const table = (name: string): HTMLElement => one(`.stp-content [data-table="${name}"]`)
const pane = (name: string): HTMLElement => one(`#pane-${name}`)
const lastMessage = (): string => messages().at(-1) ?? ''
const statCards = (): { label: string; value: string; foot: string }[] =>
  all('.stp-content > .grid.c4 > .stat').map((s) => ({ label: text(s.querySelector('.label')), value: text(s.querySelector('.value')), foot: text(s.querySelector('.foot')) }))

/** 参数表里的一行，按参数名找 */
const paramRow = (name: string): HTMLElement => rowOf(one('#pane-params'), name)
const editButton = (name: string): HTMLButtonElement => button('修改', paramRow(name))

async function openEdit(name: string): Promise<HTMLElement> {
  await click(editButton(name))
  return dialog()
}

async function openBoth(): Promise<void> {
  await click(button('两项一起改：k 和最小回补批量'))
}

const reason = (dlg: HTMLElement): HTMLTextAreaElement => one<HTMLTextAreaElement>('textarea', dlg)
const tips = (dlg: HTMLElement): string[] => all('.tip-box', dlg).map((t) => text(t))
const descriptions = (root: ParentNode): Record<string, string> => Object.fromEntries(all('.el-descriptions__label', root).map((label) => [text(label), text(label.nextElementSibling)]))

/** 把一条变更（或它所在的变更单）改成别人提交的，再重新进页面：mock 里登录的人只有一个 */
async function asSubmittedByOther(changeId: string): Promise<void> {
  setParamMockSubmitter(changeId, '吴靖')
  await reopen()
}

let lastData: unknown = null
/** 最近一次提交接口返回的变更（两项一起改返回的是领头的那一条） */
const submitted = (): ParamChange => (lastData as { change: ParamChange }).change

/** 提交接口返回的变更：从 mock 的回话里记下来 */
function recordSubmits(): void {
  kit.override = (req: InterceptedRequest) => {
    if (req.operationId !== 'submitParamChange' && req.operationId !== 'submitParamPairChange') return undefined
    return kit.passthrough(req).then((d) => (lastData = d))
  }
}

/** 页面上提交一条 k_价 8 → 9 的变更（收紧，默认提前 7 天公告） */
async function submitKPrice(): Promise<void> {
  const dlg = await openEdit('价格单元格最小有价企业数')
  await setValue('ElInputNumber', 9, dlg, 'value')
  await type(reason(dlg), '与法务意见对齐')
  await click(button('提交复核', dlg))
}

async function submitPair(k = 6, batch = 6): Promise<void> {
  await openBoth()
  const dlg = dialog()
  await setValue('ElInputNumber', k, dlg, 'k')
  await setValue('ElInputNumber', batch, dlg, 'batch')
  await type(reason(dlg), '样本变多了，两项一起调大')
  await click(button('提交复核', dlg))
}

describe('防反推参数：页面的区块', () => {
  it('标题区的说明和两个按钮（没有原型的演示用下拉）、四张指标卡', async () => {
    await open()
    expect(text(document.querySelector('.stp-page-head p'))).toBe('面向上游的全部数据出口（看板、多维查询、导出、定时发送、拉取接口）都经过同一个聚合引擎，引擎按本页参数做披露判定。参数修改须经“提交 → 另一人复核 → 生效”，并在调整前通知全部下游企业。')
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['参数变更公告预览', '执行全部用例'])
    const run = button('执行全部用例', one('.stp-page-head .actions'))
    expect(run.disabled).toBe(true)
    expect(run.title).toBe(WAITING.run)

    expect(statCards()).toEqual([
      { label: '当前生效参数版本', value: 'V1.3', foot: '共 23 项参数全部等于建议默认值' },
      { label: '待复核变更', value: '1项', foot: '提交人不能复核自己的申请' },
      /* 这两张卡片的数现在没有接口：不写 0，写“—” */
      { label: '反推测试用例集', value: '— / —通过', foot: '上次执行 —' },
      { label: '全平台屏蔽率（近 30 日，量指标）', value: '—%', foot: '较上月 —最高：—' },
    ])
    expect(text(one('.stat-note', content()))).toBe(WAITING.stats)
  })

  it('五个页签；指标卡点了切到对应的页签', async () => {
    await open()
    expect(tabLabels(content())).toEqual(['参数配置', '待复核变更1', '变更历史', '反推测试用例集', '屏蔽率监控'])
    expect(one('#tab-params').className).toContain('is-active')
    const cards = all('.stp-content > .grid.c4 > .stat')
    await click(cards[1])
    expect(one('#tab-pending').className).toContain('is-active')
    await click(cards[2])
    expect(one('#tab-tests').className).toContain('is-active')
    await click(cards[3])
    expect(one('#tab-mask').className).toContain('is-active')
  })

  it('参数配置：两组参数表照原型的 23 行，取值来自接口', async () => {
    await open()
    const p = pane('params')
    expect(text(one('.tip-box.orange', p))).toMatch(/^以下取值均为需求文档建议默认值，示例参数，待业务方确定/)
    expect(all('.grp-title', p).map((g) => text(g).replace('两项一起改：k 和最小回补批量', ''))).toEqual([
      '量指标参数适用于销量、库存及其派生指标，共 15 项',
      '价格类参数价格单元格独立判定，量指标被屏蔽的单元格价格一并屏蔽；取值以法务意见为准，共 8 项',
      '分品类披露粒度各品类最细可查的地区、时间、规格层级可单独配置，样本稀疏的品类默认更粗（PV-61）；规格层级的开放与标准化深度挂钩（PV-63）去全品类主数据工作台配置 ›',
    ])
    expect(headers(table('vol'))).toEqual(['参数', '当前值', '建议默认值', '说明', '最近修改', '操作'])
    expect(headers(table('price'))).toEqual(['参数', '当前值', '建议默认值', '说明', '最近修改', '操作'])
    expect(rows(table('vol')).map((r) => r[0])).toEqual(PARAM_COPY.filter((c) => c.g === 'vol').map((c) => c.name + c.sub))
    expect(rows(table('price')).map((r) => r[0])).toEqual(PARAM_COPY.filter((c) => c.g === 'price').map((c) => c.name + c.sub))

    const desc = (id: string): string => PARAM_COPY.find((c) => c.id === id)!.desc
    expect(rows(table('vol'))[1]).toEqual(['单元格最小贡献企业数k', '5 家', '5 家', desc('k'), '初始配置', '修改'])
    expect(rows(table('vol'))[2]).toEqual(['优势度 1最大一家占比上限', '50%', '50%', desc('dom1'), '初始配置', '修改'])
    expect(rows(table('vol'))[10]).toEqual(['替换比例上限每周期，占在用名额', '20%', '20%', desc('replace'), '2026-09-22 16:40林若彤 提交 · 吴靖 复核', '修改'])
    expect(rows(table('vol'))[12]).toEqual(['品名以下查询的整周期按大类配置', '全部大类旬', '全部大类旬', desc('whole'), '—', '修改'])
    expect(rows(table('price'))[0]).toEqual(['价格单元格最小有价企业数k_价', '8 家', '8 家', desc('kPrice'), '2026-10-13 17:05吴靖 提交 · 林若彤 复核', '修改'])
    /* 有变更待复核的那一项：标出来，不能再改 */
    expect(rows(table('price'))[5]).toEqual(['价格最细时间粒度与延迟价格指标', '日，T+1待法务意见有 1 项变更待复核', '日，T+1', desc('pTime'), '初始配置', '修改'])
    expect(editButton('价格最细时间粒度与延迟').disabled).toBe(true)
    expect(editButton('价格最细时间粒度与延迟').title).toBe(WAITING.inFlight)
    /* 按大类配置的两行不在这里改 */
    expect(editButton('品名以下查询的整周期').disabled).toBe(true)
    expect(editButton('品名以下查询的整周期').title).toBe(WAITING.wholeByCategory)
    expect(editButton('最细规格粒度').title).toBe(WAITING.noSpecParam)
    expect(all('button', p).filter((b) => text(b) === '修改' && !(b as HTMLButtonElement).disabled)).toHaveLength(20)
  })

  it('参数配置：分品类披露粒度是只读的表，屏蔽率那一列等接口', async () => {
    await open()
    const grain = table('grain')
    expect(headers(grain)).toEqual(['大类', '标准化深度', '最细地区粒度', '最细时间粒度', '品名以下的整周期V0.13', '规格段下钻', '上游下钻到未开放层级时', '近 30 日量指标屏蔽率'])
    const body = rows(grain)
    expect(body.length).toBeGreaterThan(5)
    expect(body.every((r) => r[7] === '—')).toBe(true)
    expect(body.every((r) => r[4] === '整旬，不能配到日')).toBe(true)
    expect(body[0]).toEqual(['建筑钢材', 'L4 · 规格段', '地级市', '日（T+1）', '整旬，不能配到日', '已开放', '—', '—'])
    expect(body.some((r) => r[5] === '未开放' && r[6] === '提示“该品类暂不提供此粒度”，不返回任何数值')).toBe(true)
    expect(text(one('[data-role="grain-wait"]'))).toContain(WAITING.maskColumn)
    expect(hasButton('修改', grain)).toBe(false)
  })

  it('待复核变更：流程、当前操作人、表格和说明', async () => {
    await open()
    await switchTab(content(), 'pending')
    const p = pane('pending')
    expect(all('.flow-mini span', p).map((s) => text(s))).toEqual(['1 提交变更', '2 另一人复核', '3 按生效时间生效', '4 写入变更历史并触发用例回归'])
    expect(text(one('[data-role="operator"]', p))).toBe('当前操作人：林若彤（超级管理员）。')
    expect(headers(table('pending'))).toEqual(['申请编号', '变更内容', '变更原因', '生效时间', '提前公告', '提交人', '操作'])
    const body = rows(table('pending'))
    expect(body).toHaveLength(1)
    expect(body[0].slice(1)).toEqual([`${P.name}${P.dir}${P.from} ${P.to}`, P.reason, P.eff, `全部下游提前 ${P.days} 天`, `${P.by}${P.t}`, '公告预览通过驳回'])
    expect(body[0][0]).toMatch(/\S/)
    expect(text(one('.tip-box.blue', p))).toMatch(/^复核通过后，变更按设定的生效时间进入聚合引擎的下一发布批次；.*须重新执行反推测试用例集并全部通过。$/)
  })

  it('变更历史：复核过的变更，状态和驳回意见', async () => {
    await open()
    await switchTab(content(), 'history')
    expect(headers(table('history'))).toEqual(['申请编号', '变更内容', '原因 / 复核意见', '提交', '复核', '生效时间', '公告', '状态'])
    const shown = PROTO_HISTORY.filter((x) => x.from)
    const body = rows(table('history'))
    expect(body.map((r) => r.slice(1))).toEqual(
      shown.map((x) => [
        `${x.name!.replace('（k_价）', '')}${x.from} → ${x.to}`,
        x.reason + (x.rejectReason ? ` 驳回意见：${x.rejectReason}` : ''),
        `${x.by}${x.t}`,
        `${x.rv}${x.rvT}`,
        x.status === '已驳回' ? '—' : x.eff,
        x.status === '已驳回' ? '—' : `提前 ${x.days} 天`,
        x.status,
      ]),
    )
    expect(shown.map((x) => x.status)).toEqual(['已生效', '已生效', '已驳回'])
    expect(hasButton('生效前撤销', table('history'))).toBe(false)
    expect(hasButton('加载更多', pane('history'))).toBe(false)
    expect(text(pane('history'))).toContain('变更记录不可修改、不可删除，同步写入审计日志“后台参数变更”分类。')
  })

  it('反推测试用例集：清单照原型，执行数据等接口，按钮点不了', async () => {
    await open()
    await switchTab(content(), 'tests')
    const p = pane('tests')
    expect(headers(table('tests'))).toEqual(['#', '类别', '典型用例', '期望结果', '用例数', '上次执行时间', '结果'])
    expect(rows(table('tests'))).toEqual(TEST_CASES.map((t, i) => [String(i + 1), t.cat + (t.tag ?? ''), t.ex, t.exp, '—', '—', '—']))
    const run = button('执行全部用例', p)
    expect(run.disabled).toBe(true)
    expect(run.title).toBe(WAITING.run)
    expect(text(one('.run-bar', p))).toBe('执行全部用例共 23 类 — 条用例。全部通过方可上线；参数或聚合引擎变更后须回归（PV-43、PV-59）。上次执行 — · 引擎版本 — · 参数版本 —')
    expect(text(one('[data-role="tests-wait"]', p))).toBe(WAITING.tests)
    expect(plainHead(table('run-log'))).toEqual(['执行时间', '触发原因', '执行人', '用例数', '结果'])
    expect(plainRows(table('run-log'))).toEqual([[WAITING.runLog]])
    expect(text(all('.tip-box', p).at(-1))).toMatch(/^1\. 用例集是上线验收项：全部通过方可上线，任一类失败则阻断发布。.*当前闸口状态：—，见价格数据管控。$/)
  })

  it('屏蔽率监控：两张图和一张表的位置留着，写明等什么，不画编出来的数', async () => {
    await open()
    await switchTab(content(), 'mask')
    const p = pane('mask')
    expect(all('.grp-title', p).map((g) => text(g))).toEqual([
      '按大类的屏蔽单元格比例近 30 日，全部上游的查询命中单元格',
      '全平台屏蔽率趋势近 12 周，量指标',
      '屏蔽率最高的“地区 × 大类”组合供需匹配：样本不足导致上游“买了看不到”的位置',
      '说明',
    ])
    expect(all('.chart-wait', p).map((c) => text(c))).toEqual([WAITING.mask, WAITING.mask])
    expect(headers(table('mask-top'))).toEqual(['地区', '大类', '屏蔽率', '命中单元格', '已上架企业数', '建议动作'])
    expect(rows(table('mask-top'))).toEqual([])
    expect(emptyText(table('mask-top'))).toBe(WAITING.mask)
    expect(text(one('.tip-box.blue', p))).toContain('价格指标屏蔽率高于量指标是预期结果：k_价（8 家）高于 k（5 家），且只有已开启价格上传的企业参与。')
    expect(all('canvas', p)).toHaveLength(0)
  })
})

describe('防反推参数：修改参数', () => {
  it('弹窗照原型：当前值、建议默认值、说明，默认提前 7 天公告、指定日期', async () => {
    await open()
    const dlg = await openEdit('价格单元格最小有价企业数')
    expect(openTitles()).toEqual(['修改参数：价格单元格最小有价企业数'])
    expect(descriptions(dlg)).toEqual({ 当前值: '8 家', 建议默认值: '8 家', 说明: PARAM_COPY.find((c) => c.id === 'kPrice')!.desc })
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['新值', '变更原因', '提前公告', '生效时间'])
    expect(one<HTMLInputElement>('[data-role="value"] input', dlg).value).toBe('8')
    expect(all('[data-role="dir"]', dlg)).toHaveLength(0)
    expect(one<HTMLInputElement>('[data-role="days"] input', dlg).value).toBe('7')
    expect(all('.el-radio', dlg).map((r) => text(r))).toEqual(['指定日期', '复核通过后的下一发布批次'])
    expect(one<HTMLInputElement>('.el-date-editor input', dlg).value).toBe(DEFAULT_EFF)
    expect(tips(dlg)).toEqual([`提交后进入“待复核变更”列表，须由另一位平台人员复核通过后才会生效；系统将于 ${addDays(DEFAULT_EFF, -7)} 向全部 — 家下游企业发送公告。`])
    expect(all('.el-dialog__footer button', dlg).map((b) => text(b))).toEqual(['取消', '预览公告', '提交复核'])
    /* k_价不在“两项一起改”里 */
    expect(text(dlg)).not.toContain('两项一起改')
    await click(button('取消', dlg))
    expect(openTitles()).toEqual([])
    expect(writes()).toEqual([])
  })

  it('提交：发出去的内容、提示、切到待复核、参数表标出待复核', async () => {
    await open()
    recordSubmits()
    const dlg = await openEdit('价格单元格最小有价企业数')
    await setValue('ElInputNumber', 9, dlg, 'value')
    expect(text(one('[data-role="dir"]', dlg))).toBe('收紧')
    await type(reason(dlg), '  与法务意见对齐  ')
    await click(button('提交复核', dlg))

    expect(requested('submitParamChange').map((c) => c.body)).toEqual([
      { paramType: 'PLATFORM_PARAM', objectKey: 'price.kPrice', value: '9', reason: '与法务意见对齐', effectiveMode: 'AT_TIME', effectiveAt: `${DEFAULT_EFF}T00:00:00+08:00`, announceDays: 7 },
    ])
    expect(openTitles()).toEqual([])
    expect(lastMessage()).toBe('已提交，等待另一位平台人员复核。提交人不能复核自己的申请。')
    expect(one('#tab-pending').className).toContain('is-active')
    expect(tabLabels(content())[1]).toBe('待复核变更2')
    expect(statCards()[1].value).toBe('2项')

    const mine = rows(table('pending')).find((r) => r[1].startsWith('价格单元格最小有价企业数'))!
    expect(mine.slice(1)).toEqual(['价格单元格最小有价企业数收紧8 家 9 家', '与法务意见对齐', DEFAULT_EFF, '全部下游提前 7 天', expect.stringMatching(/^林若彤\d{4}-/), '公告预览通过撤回'])
    expect(mine[0]).toBe(submitted().changeNo)
    /* 自己提交的：通过是灰的，没有驳回 */
    const line = rowOf(table('pending'), mine[0])
    expect(button('通过', line).disabled).toBe(true)
    expect(hasButton('驳回', line)).toBe(false)

    await switchTab(content(), 'params')
    expect(rows(table('price'))[0][1]).toBe('8 家有 1 项变更待复核')
    expect(editButton('价格单元格最小有价企业数').disabled).toBe(true)
  })

  it('提交前照原型的写法校验，不合格不发请求', async () => {
    await open()
    let dlg = await openEdit('价格单元格最小有价企业数')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('新值与当前值相同，无需提交')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('请填写变更原因')
    await type(reason(dlg), '原因')
    await setValue('ElInputNumber', 4, dlg, 'value')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('k_价不得低于 k（当前 5 家）')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await setValue('ElDatePicker', addDays(TODAY, 7), dlg)
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe(`生效日期须不早于 ${addDays(TODAY, 8)}（今天起满 7 天公告期）`)
    expect(openTitles()).toEqual(['修改参数：价格单元格最小有价企业数'])
    await click(button('取消', dlg))

    dlg = await openEdit('单元格最小贡献企业数')
    await setValue('ElInputNumber', 6, dlg, 'value')
    await type(reason(dlg), '原因')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('k 不得高于最小回补批量（当前 5 家）。可以用“两项一起改”，在一张变更单里同时调大 k 和最小回补批量')
    expect(writes()).toEqual([])
  })

  it('放宽的变更必须提前公告：开关锁住，天数不少于 7，红色提示', async () => {
    await open()
    const dlg = await openEdit('单元格最小贡献企业数')
    const sw = (): HTMLElement => one('.el-switch', dlg)
    expect(sw().className).not.toContain('is-disabled')
    await setValue('ElSwitch', false, dlg)
    expect(tips(dlg).at(-1)).toBe('下游端公示的披露规则要求“参数调整前通知全部下游”。仅在监管要求或紧急收紧时可不提前公告，生效后系统仍会补发通知。')
    expect(button('预览公告', dlg).disabled).toBe(true)

    await setValue('ElInputNumber', 4, dlg, 'value')
    expect(text(one('[data-role="dir"]', dlg))).toBe('放宽')
    expect(sw().className).toContain('is-disabled')
    expect(sw().className).toContain('is-checked')
    expect(tips(dlg).at(-1)).toBe('本次为放宽类变更，会降低对下游企业数据的保护强度：必须提前不少于 7 天公告全部下游企业，下游可在生效前暂停上传或退出。')
    /* 开着提前公告，“复核通过后的下一发布批次”不能选 */
    expect(all('.el-radio', dlg)[1].className).toContain('is-disabled')
    await type(reason(dlg), '业务方决策')
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toMatchObject({ objectKey: 'disclosure.k', value: '4', effectiveMode: 'AT_TIME', announceDays: 7 })
    expect(rows(table('pending')).some((r) => r[1] === '单元格最小贡献企业数放宽5 家 4 家')).toBe(true)
  })

  it('选项类的参数用下拉；区间类的说不清方向，也锁住提前公告', async () => {
    await open()
    let dlg = await openEdit('最细地区粒度')
    await setValue('ElSelect', 'PROVINCE', dlg)
    expect(text(one('[data-role="dir"]', dlg))).toBe('收紧')
    await type(reason(dlg), '样本稀疏')
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toMatchObject({ objectKey: 'disclosure.finestRegion', value: 'PROVINCE' })
    expect(rows(table('pending')).some((r) => r[1] === '最细地区粒度收紧地级市 省')).toBe(true)

    await switchTab(content(), 'params')
    dlg = await openEdit('企业数展示区间')
    await type(one<HTMLInputElement>('.el-form-item input.el-input__inner', dlg), '5,10,20,50,100')
    expect(text(one('[data-role="dir"]', dlg))).toBe('调整')
    expect(one('.el-switch', dlg).className).toContain('is-disabled')
    expect(tips(dlg).at(-1)).toMatch(/^提交后进入“待复核变更”列表/)
  })

  it('不提前公告、复核通过后即生效：另一个人复核通过，参数随即更新（只在 mock 里走这条路）', async () => {
    await open()
    recordSubmits()
    const dlg = await openEdit('价格单元格最小有价企业数')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await type(reason(dlg), '监管要求，紧急收紧')
    await setValue('ElSwitch', false, dlg)
    await setValue('ElRadioGroup', 'now', dlg)
    expect(all('.el-date-editor', dlg)).toHaveLength(0)
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toEqual({ paramType: 'PLATFORM_PARAM', objectKey: 'price.kPrice', value: '9', reason: '监管要求，紧急收紧', effectiveMode: 'ON_APPROVAL', announceDays: 0 })
    const change = submitted()
    expect(rows(table('pending')).find((r) => r[0] === change.changeNo)!.slice(3, 5)).toEqual(['复核后下一发布批次', '不提前公告'])

    await asSubmittedByOther(change.changeId)
    await switchTab(content(), 'pending')
    await click(button('通过', rowOf(table('pending'), change.changeNo)))
    expect(text(one('.el-message-box__message', box()))).toBe('确认通过“价格单元格最小有价企业数：8 家 → 9 家”？通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。')
    await click(button('确认通过', box()))
    expect(requested('approveParamChange').map((c) => c.path)).toEqual([{ changeId: change.changeId }])
    expect(lastMessage()).toBe('复核通过。参数已更新，下一发布批次起适用。请回归反推测试用例集。')

    await switchTab(content(), 'params')
    expect(rows(table('price'))[0].slice(1, 3)).toEqual(['9 家偏离建议值', '8 家'])
    expect(rows(table('price'))[0][4]).toMatch(/吴靖 提交 · 林若彤 复核$/)
    expect(statCards()[0]).toMatchObject({ value: 'V1.4', foot: '共 23 项参数其中 1 项偏离建议值' })
    expect(rows(table('history'))[0].slice(5)).toEqual(['下一发布批次', '—', '已生效'])
  })

  it('后端不收的时候弹窗留着，提示交给请求层', async () => {
    await open()
    kit.override = (req) => (req.operationId === 'submitParamChange' ? bizError(3531, '这项参数已有一条在途的变更') : undefined)
    const dlg = await openEdit('价格单元格最小有价企业数')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await type(reason(dlg), '原因')
    await click(button('提交复核', dlg))
    expect(kit.errors.map((e) => e.message)).toEqual(['这项参数已有一条在途的变更'])
    expect(openTitles()).toEqual(['修改参数：价格单元格最小有价企业数'])
    expect(one('#tab-params').className).toContain('is-active')
    expect(messages()).toEqual([])
  })
})

describe('防反推参数：复核、驳回、撤回、生效前撤销', () => {
  it('通过：确认框的文字、提示，变更进历史（已复核，待生效），参数表写“某日起改为”', async () => {
    await open()
    await switchTab(content(), 'pending')
    await click(button('通过', table('pending')))
    expect(text(one('.el-message-box__title', box()))).toBe('复核参数变更')
    expect(text(one('.el-message-box__message', box()))).toBe(`确认通过“${P.name}：${P.from} → ${P.to}”？通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。`)
    await click(button('取消', box()))
    expect(writes()).toEqual([])

    await click(button('通过', table('pending')))
    await click(button('确认通过', box()))
    expect(writes()).toEqual(['approveParamChange'])
    expect(requested('approveParamChange')[0].body).toEqual({})
    expect(lastMessage()).toBe(`复核通过。将于 ${P.eff} 生效，系统按期向全部下游发送公告。请回归反推测试用例集。`)
    expect(rows(table('pending'))).toEqual([])
    expect(text(one('.el-empty__description', pane('pending')))).toBe('暂无待复核的参数变更')
    expect(tabLabels(content())[1]).toBe('待复核变更')
    expect(statCards()[1].value).toBe('0项')

    const first = rows(table('history'))[0]
    expect(first.slice(1)).toEqual([`${P.name}${P.from} → ${P.to}`, P.reason, `${P.by}${P.t}`, expect.stringMatching(/^林若彤\d{4}-/), P.eff, `提前 ${P.days} 天`, '已复核，待生效生效前撤销'])
    expect(rows(table('price'))[5][1]).toBe(`日，T+1待法务意见${P.eff} 起改为 ${P.to}`)
    expect(editButton('价格最细时间粒度与延迟').disabled).toBe(true)
  })

  it('生效前撤销：要写原因；撤销以后参数保持不变，可以再提交', async () => {
    await open()
    await switchTab(content(), 'pending')
    await click(button('通过', table('pending')))
    await click(button('确认通过', box()))
    await switchTab(content(), 'history')
    await click(button('生效前撤销', table('history')))
    expect(text(one('.el-message-box__title', box()))).toBe('生效前撤销')
    expect(text(one('.el-message-box__message', box()))).toBe('请填写撤销原因（写入变更历史）。撤销以后这条变更不再生效，参数保持现行的取值。')
    await click(button('确认撤销', box()))
    expect(text(one('.el-message-box__errormsg', box()))).toBe('请填写撤销原因')
    expect(requested('cancelParamChange')).toEqual([])
    await type(one('.el-message-box__input input', box()), ' 法务意见有调整 ')
    await click(button('确认撤销', box()))
    expect(requested('cancelParamChange').map((c) => c.body)).toEqual([{ reason: '法务意见有调整' }])
    expect(lastMessage()).toBe('已撤销，参数保持不变')
    const first = rows(table('history'))[0]
    expect(first[2]).toBe(`${P.reason} 撤销原因：法务意见有调整`)
    expect(first.slice(5)).toEqual(['—', '—', '已撤回'])
    expect(rows(table('price'))[5][1]).toBe('日，T+1待法务意见')
    expect(editButton('价格最细时间粒度与延迟').disabled).toBe(false)
  })

  it('驳回：要写驳回意见；驳回以后参数保持不变', async () => {
    await open()
    await switchTab(content(), 'pending')
    await click(button('驳回', table('pending')))
    expect(text(one('.el-message-box__title', box()))).toBe('驳回参数变更')
    expect(text(one('.el-message-box__message', box()))).toBe('请填写驳回意见（提交人可见，写入变更历史）')
    await click(button('确认驳回', box()))
    expect(text(one('.el-message-box__errormsg', box()))).toBe('请填写驳回意见')
    expect(writes()).toEqual([])
    await type(one('.el-message-box__input input', box()), '等法务的正式意见')
    await click(button('确认驳回', box()))
    expect(requested('rejectParamChange').map((c) => c.body)).toEqual([{ comment: '等法务的正式意见' }])
    expect(lastMessage()).toBe('已驳回，参数保持不变')
    expect(rows(table('pending'))).toEqual([])
    const first = rows(table('history'))[0]
    expect(first[2]).toBe(`${P.reason} 驳回意见：等法务的正式意见`)
    expect(first.slice(5)).toEqual(['—', '—', '已驳回'])
    expect(editButton('价格最细时间粒度与延迟').disabled).toBe(false)
  })

  it('撤回自己提交的：不用确认，变更进历史（已撤回）', async () => {
    await open()
    recordSubmits()
    await submitKPrice()
    const no = submitted().changeNo
    await click(button('撤回', rowOf(table('pending'), no)))
    expect(requested('withdrawParamChange').map((c) => c.path)).toEqual([{ changeId: submitted().changeId }])
    expect(lastMessage()).toBe('已撤回申请')
    expect(rows(table('pending')).map((r) => r[0])).not.toContain(no)
    const first = rows(table('history'))[0]
    expect(first[0]).toBe(no)
    expect(first.slice(4)).toEqual(['—', '—', '—', '已撤回'])
    expect(editButton('价格单元格最小有价企业数').disabled).toBe(false)
  })

  it('后端不收（比如别人先处理了）：提示交给请求层，列表重新取', async () => {
    await open()
    await switchTab(content(), 'pending')
    kit.override = (req) => (req.operationId === 'approveParamChange' ? bizError(3102, '这条变更已经处理过了') : undefined)
    const before = requested('listParamChanges').length
    await click(button('通过', table('pending')))
    await click(button('确认通过', box()))
    expect(kit.errors.map((e) => e.message)).toEqual(['这条变更已经处理过了'])
    expect(messages()).toEqual([])
    expect(requested('listParamChanges').length).toBeGreaterThan(before)
  })
})

describe('防反推参数：两项一起改', () => {
  it('弹窗照原型：两项的当前值和新值，约束的说明', async () => {
    await open()
    await openBoth()
    expect(openTitles()).toEqual(['两项一起改：格子阈值 k 和最小回补批量'])
    const dlg = dialog()
    expect(tips(dlg)[0]).toBe('一张变更单同时调大格子阈值 k 和最小回补批量，照常由另一人复核，两项同时生效，不会出现只生效一项的中间状态。“最小回补批量不得小于 k”的约束保留：生效后的结果仍要满足，新的最小回补批量小于新的 k 时不能提交。 只用于调大。k 调小、最小回补批量调小，或只改其中一项，仍在参数表里各走各的变更单。')
    const pair = one('[data-table="pair"]', dlg)
    expect(plainHead(pair)).toEqual(['参数', '当前值', '新值', '变化方向'])
    expect(plainRows(pair).map((r) => [r[0], r[1], r[3]])).toEqual([
      ['单元格最小贡献企业数 k', '5 家', '没有调大'],
      ['最小回补批量 归一回补门槛', '5 家', '没有调大'],
    ])
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['变更原因', '提前公告', '生效时间'])
    expect(text(dlg)).toContain('两项用同一个生效时间。')
    expect(tips(dlg).at(-1)).toBe(`提交后进入“待复核变更”列表，是一张变更单，须由另一位平台人员复核通过后才会生效；系统将于 ${addDays(DEFAULT_EFF, -7)} 向全部 — 家下游企业发送公告。`)

    /* 新的最小回补批量小于新的 k：红色提示 */
    await setValue('ElInputNumber', 7, dlg, 'k')
    await setValue('ElInputNumber', 6, dlg, 'batch')
    expect(plainRows(pair).map((r) => r[3])).toEqual(['收紧', '收紧'])
    expect(tips(dlg)[1]).toBe('新的最小回补批量（6 家）小于新的 k（7 家），不满足“最小回补批量不得小于 k”，不能提交。')
  })

  it('只用于同时调大：只改一项的、最小回补批量小于 k 的不让提交', async () => {
    await open()
    await openBoth()
    const dlg = dialog()
    await type(reason(dlg), '原因')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('两项一起改用于同时调大这两项。只改其中一项或要调小的，请在参数表里分别修改')
    await setValue('ElInputNumber', 6, dlg, 'k')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('两项一起改用于同时调大这两项。只改其中一项或要调小的，请在参数表里分别修改')
    await setValue('ElInputNumber', 7, dlg, 'k')
    await setValue('ElInputNumber', 6, dlg, 'batch')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('最小回补批量不得小于 k：新的最小回补批量（6 家）小于新的 k（7 家）')
    await setValue('ElInputNumber', 6, dlg, 'k')
    await type(reason(dlg), '')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('请填写变更原因')
    expect(writes()).toEqual([])
    expect(openTitles()).toEqual(['两项一起改：格子阈值 k 和最小回补批量'])
  })

  it('提交：一张变更单，待复核里是一行，两项各列前后值；有在途的时候入口不让再进', async () => {
    await open()
    recordSubmits()
    await submitPair(6, 8)
    expect(requested('submitParamPairChange').map((c) => c.body)).toEqual([{ kValue: '6', minBackfillBatchValue: '8', reason: '样本变多了，两项一起调大', effectiveMode: 'AT_TIME', effectiveAt: `${DEFAULT_EFF}T00:00:00+08:00`, announceDays: 7 }])
    expect(writes()).toEqual(['submitParamPairChange'])
    expect(lastMessage()).toBe('已提交一张变更单（两项一起改），等待另一位平台人员复核。提交人不能复核自己的申请。')
    expect(one('#tab-pending').className).toContain('is-active')
    expect(tabLabels(content())[1]).toBe('待复核变更2')

    const lead = submitted()
    const mine = rows(table('pending')).filter((r) => r[1].startsWith('两项一起改'))
    expect(mine).toHaveLength(1)
    expect(mine[0][0]).toBe(lead.pair!.pairNo)
    expect(mine[0].slice(1)).toEqual([
      '两项一起改：格子阈值 k、最小回补批量收紧一张变更单，两项同时生效单元格最小贡献企业数（k） 5 家 6 家最小回补批量 5 家 8 家',
      '样本变多了，两项一起调大',
      DEFAULT_EFF,
      '全部下游提前 7 天',
      expect.stringMatching(/^林若彤\d{4}-/),
      '公告预览通过撤回',
    ])

    await switchTab(content(), 'params')
    expect(rows(table('vol'))[1][1]).toBe('5 家有 1 项变更待复核')
    expect(rows(table('vol'))[14][1]).toBe('5 家有 1 项变更待复核')
    ElMessage.closeAll()
    await openBoth()
    expect(openTitles()).toEqual([])
    expect(lastMessage()).toBe('k 或最小回补批量有变更待复核，复核完成后才能再提交')
  })

  it('另一个人复核通过：两项同时生效；生效前撤销是整张变更单一起', async () => {
    await open()
    recordSubmits()
    await submitPair(6, 8)
    const lead = submitted()
    await asSubmittedByOther(lead.changeId)
    await switchTab(content(), 'pending')
    const line = rowOf(table('pending'), lead.pair!.pairNo)
    await click(button('通过', line))
    expect(text(one('.el-message-box__message', box()))).toBe('确认通过“两项一起改：格子阈值 k、最小回补批量：k 5 家；最小回补批量 5 家 → k 6 家；最小回补批量 8 家”？两项同时生效。通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。')
    await click(button('确认通过', box()))
    expect(requested('approveParamChange').map((c) => c.path)).toEqual([{ changeId: lead.pair!.pairId }])
    expect(lastMessage()).toBe(`复核通过。两项将于 ${DEFAULT_EFF} 同时 生效，系统按期向全部下游发送公告。请回归反推测试用例集。`)

    const first = rows(table('history'))[0]
    expect(first[0]).toBe(lead.pair!.pairNo)
    expect(first[1]).toBe('两项一起改：格子阈值 k、最小回补批量k 5 家；最小回补批量 5 家 → k 6 家；最小回补批量 8 家')
    expect(first.slice(5)).toEqual([DEFAULT_EFF, '提前 7 天', '已复核，待生效生效前撤销'])
    expect(rows(table('history')).filter((r) => r[0] === lead.pair!.pairNo)).toHaveLength(1)
    expect(rows(table('vol'))[1][1]).toBe(`5 家${DEFAULT_EFF} 起改为 6 家`)
    expect(rows(table('vol'))[14][1]).toBe(`5 家${DEFAULT_EFF} 起改为 8 家`)

    await switchTab(content(), 'params')
    ElMessage.closeAll()
    await openBoth()
    expect(lastMessage()).toBe('k 或最小回补批量有变更已复核、待生效，生效或撤销以后才能再提交')

    await switchTab(content(), 'history')
    await click(button('生效前撤销', table('history')))
    expect(text(one('.el-message-box__message', box()))).toBe('请填写撤销原因（写入变更历史）。撤销以后这条变更不再生效，两项一起撤销，参数保持现行的取值。')
    await type(one('.el-message-box__input input', box()), '口径还要再核')
    await click(button('确认撤销', box()))
    expect(requested('cancelParamChange').map((c) => [c.path, c.body])).toEqual([[{ changeId: lead.pair!.pairId }, { reason: '口径还要再核' }]])
    expect(rows(table('history'))[0].slice(5)).toEqual(['—', '—', '已撤回'])
    expect(rows(table('vol'))[1][1]).toBe('5 家')
    expect(rows(table('vol'))[14][1]).toBe('5 家')
  })

  it('修改 k、最小回补批量的弹窗里有“两项一起改”的入口', async () => {
    await open()
    const dlg = await openEdit('最小回补批量')
    expect(tips(dlg)[0]).toBe('最小回补批量不得小于 k。要把 k 调大到超过最小回补批量，用 两项一起改：一张变更单同时调大这两项，照常由另一人复核，两项同时生效。')
    await click(one('.tip-box a', dlg))
    expect(openTitles()).toEqual(['两项一起改：格子阈值 k 和最小回补批量'])
  })

  it('后端按“没有调大”“只改了一项”拦下来的时候弹窗留着', async () => {
    await open()
    kit.override = (req) => (req.operationId === 'submitParamPairChange' ? bizError(3535, '两项一起改只用于同时调大 k 和最小回补批量') : undefined)
    await submitPair(6, 6)
    expect(kit.errors.map((e) => e.code)).toEqual([3535])
    expect(openTitles()).toEqual(['两项一起改：格子阈值 k 和最小回补批量'])
  })
})

describe('防反推参数：公告预览', () => {
  it('待复核那一行的公告预览：发送安排和公告正文', async () => {
    await open()
    await switchTab(content(), 'pending')
    await click(button('公告预览', table('pending')))
    expect(openTitles()).toEqual(['参数变更公告预览（发给全部下游企业）'])
    const dlg = dialog()
    expect(descriptions(dlg)).toEqual({
      发送对象: '全部已入驻下游企业（— 家）的企业管理员',
      发送渠道: '站内信、短信、邮件；下游端工作台置顶',
      发送时间: `${addDays(P.eff!, -P.days!)}（生效前 ${P.days} 天）`,
      发送条件: '变更经另一人复核通过后才会发送',
    })
    const paper = one('.notice-paper', dlg)
    expect(text(one('h3', paper))).toBe('关于调整数据披露规则参数的通知')
    expect(plainHead(one('table', paper))).toEqual(['参数', '调整前', '调整后', '变化方向'])
    expect(plainRows(one('table', paper))).toEqual([[P.name, P.from, P.to, '披露门槛收紧（保护更强）']])
    expect(all('p', paper).map((x) => text(x))).toEqual([
      `为持续保护贵司上传数据的安全，平台拟自 ${P.eff} 起调整以下数据披露规则参数。披露规则决定厂家能看到什么：任何聚合数据都必须先满足这些门槛，才会对厂家展示。`,
      `调整原因：${P.reason}`,
      '本次调整不会降低对贵司数据的保护强度，贵司无需进行任何操作。',
      '无论参数如何调整，厂家在任何页面、导出文件和接口中都看不到单家企业的销量、库存和价格；已披露的历史聚合结果不回溯修改。当前生效的全部披露规则可随时在下游端“数据安全中心”查看。',
    ])
    expect(text(one('.sign', paper))).toBe(`货袋子平台 · 数据板块${addDays(P.eff!, -P.days!)}`)
    await click(button('关闭预览', dlg))
    expect(openTitles()).toEqual([])
  })

  it('页头的按钮看第一条待复核的；没有待复核的看变更历史里最近的一条；都没有就提示', async () => {
    await open()
    await click(button('参数变更公告预览'))
    expect(plainRows(one('.notice-paper table', dialog()))[0][0]).toBe(P.name)
    await click(button('关闭预览', dialog()))

    kit.override = (req) => (req.operationId === 'listParamChanges' && (req.query as { status?: string }).status === 'IN_REVIEW' ? { items: [] } : undefined)
    await reopen()
    await click(button('参数变更公告预览'))
    const h = PROTO_HISTORY.find((x) => x.from)!
    expect(plainRows(one('.notice-paper table', dialog()))).toEqual([[h.name!.replace('（k_价）', ''), h.from, h.to, '披露门槛收紧（保护更强）']])
    await click(button('关闭预览', dialog()))

    kit.override = (req) => (req.operationId === 'listParamChanges' ? { items: [] } : undefined)
    await reopen()
    await click(button('参数变更公告预览'))
    expect(openTitles()).toEqual([])
    expect(lastMessage()).toBe('暂无可预览的参数变更')
  })

  it('修改参数时预览公告：放宽的写明下游可以暂停或退出', async () => {
    await open()
    const dlg = await openEdit('单元格最小贡献企业数')
    await setValue('ElInputNumber', 4, dlg, 'value')
    await type(reason(dlg), '业务方决策 2026-031 号')
    await click(button('预览公告', dlg))
    expect(openTitles()).toEqual(['修改参数：单元格最小贡献企业数', '参数变更公告预览（发给全部下游企业）'])
    const paper = one('.notice-paper', dialog())
    expect(plainRows(one('table', paper))).toEqual([['单元格最小贡献企业数（k）', '5 家', '4 家', '披露门槛放宽']])
    expect(all('p', paper).map((x) => text(x)).slice(1, 3)).toEqual([
      '调整原因：业务方决策 2026-031 号',
      '本次调整会放宽披露门槛。如贵司不同意，可在生效日前到“数据安全中心 → 暂停与退出”暂停上传或申请退出；暂停期间平台不再接收贵司数据。',
    ])
    expect(descriptions(dialog()).发送时间).toBe(`${addDays(DEFAULT_EFF, -7)}（生效前 7 天）`)
    expect(writes()).toEqual([])
  })

  it('两项一起改时预览公告：两项各一行', async () => {
    await open()
    await openBoth()
    const dlg = dialog()
    await setValue('ElInputNumber', 6, dlg, 'k')
    await setValue('ElInputNumber', 8, dlg, 'batch')
    await click(button('预览公告', dlg))
    const paper = one('.notice-paper', dialog())
    expect(plainRows(one('table', paper))).toEqual([
      ['单元格最小贡献企业数（k）', '5 家', '6 家', '披露门槛收紧（保护更强）'],
      ['最小回补批量', '5 家', '8 家', '披露门槛收紧（保护更强）'],
    ])
    expect(all('p', paper).map((x) => text(x))[1]).toBe('调整原因：（未填写）')
  })
})

describe('防反推参数：空数据、加载中、出错、只读', () => {
  it('没有变更：两张表各自的空提示', async () => {
    kit.override = (req) => (req.operationId === 'listParamChanges' ? { items: [] } : undefined)
    await open()
    expect(tabLabels(content())[1]).toBe('待复核变更')
    expect(text(one('.el-empty__description', pane('pending')))).toBe('暂无待复核的参数变更')
    expect(emptyText(table('history'))).toBe('暂无变更记录')
    /* 没有改过的参数都是初始配置；改过、但那条变更不在取到的记录里的，只写什么时候起生效 */
    expect(rows(table('vol')).filter((r) => r[4] === '初始配置')).toHaveLength(12)
    expect(rows(table('vol'))[10][4]).toMatch(/^\d{4}-\d\d-\d\d \d\d:\d\d$/)
  })

  it('加载中：参数还没回来的时候卡片上是加载中的样子', async () => {
    kit.delay = 200
    await open()
    expect(all('.el-loading-mask', content()).length).toBeGreaterThan(0)
    expect(statCards()[0].value).toBe('—')
    expect(statCards()[1].value).toBe('—项')
    await until(() => rows(table('vol')).length === 15, '参数表出来')
    /* 转圈的那一层过几百毫秒才拿掉 */
    await sleep(700)
    await settle()
    expect(all('.el-loading-mask', content())).toHaveLength(0)
    expect(statCards().slice(0, 2).map((c) => c.value)).toEqual(['V1.3', '1项'])
  })

  it('出错：各块写明没取到，可以重新加载', async () => {
    kit.fault = { code: 5001 }
    await open()
    expect(text(one('[data-role="params-failed"]'))).toBe('参数没有取到，请稍后重试。重新加载')
    expect(text(one('.el-empty__description', pane('pending')))).toBe('待复核的变更没有取到，请稍后重试')
    expect(emptyText(table('history'))).toBe('变更记录没有取到，请稍后重试')
    expect(statCards().slice(0, 2).map((c) => c.value)).toEqual(['—', '—项'])
    /* 参数、两次变更记录各提示一次；分品类披露粒度是页面上的一小块，没取到只在那一块里说明 */
    expect(kit.errors).toHaveLength(3)

    kit.fault = null
    await click(button('重新加载'))
    expect(rows(table('vol'))).toHaveLength(15)
    expect(rows(table('pending'))).toHaveLength(1)
    expect(all('[data-role="params-failed"]')).toHaveLength(0)
  })

  it('分品类披露粒度没取到：那张表写明原因，从它汇总的两行写“—”，不弹提示', async () => {
    kit.fault = { code: 1102, operationId: 'listDisclosureGranularity' }
    await open()
    expect(kit.errors).toEqual([])
    expect(emptyText(table('grain'))).toBe(WAITING.granularityForbidden)
    expect(rows(table('vol'))[12].slice(1, 3)).toEqual(['—', '全部大类旬'])
    expect(rows(table('vol'))[6].slice(1, 3)).toEqual(['—', '—'])

    kit.fault = { code: 5001, operationId: 'listDisclosureGranularity' }
    await reopen()
    expect(emptyText(table('grain'))).toBe(WAITING.granularityFailed)
  })

  it('只读角色（运营）：能看，修改、两项一起改、通过、驳回都没有', async () => {
    kit.override = (req) => {
      if (req.operationId === 'listParams') return kit.passthrough(req).then((d) => ({ ...(d as ParamList), items: (d as ParamList).items.map((i) => ({ ...i, canSubmit: false })) }))
      if (req.operationId === 'listParamChanges') return kit.passthrough(req).then((d) => ({ ...(d as ParamChangePage), items: (d as ParamChangePage).items.map((c) => ({ ...c, canApprove: false, canWithdraw: false, canCancel: false })) }))
      return undefined
    }
    await open(['OP_OPERATOR'])
    const edits = all<HTMLButtonElement>('button', pane('params')).filter((b) => text(b) === '修改')
    expect(edits).toHaveLength(23)
    expect(edits.every((b) => b.disabled)).toBe(true)
    expect(editButton('单元格最小贡献企业数').title).toBe(WAITING.readonly)
    const both = button('两项一起改：k 和最小回补批量')
    expect(both.disabled).toBe(true)
    expect(both.title).toBe(WAITING.readonly)
    expect(text(one('[data-role="operator"]'))).toBe('当前操作人：林若彤（运营）。')
    expect(rows(table('pending'))[0][6]).toBe('公告预览')
    expect(rows(table('pending'))).toHaveLength(1)
    expect(rows(table('history')).length).toBeGreaterThan(0)
  })

  it('别的页面的参数的变更不列在这一页；分品类披露粒度的变更列出来', async () => {
    kit.override = (req) => {
      if (req.operationId !== 'listParamChanges') return undefined
      return kit.passthrough(req).then((d) => {
        const list = d as ParamChangePage
        if (!list.items.length) return list
        const base = list.items[0]
        return { ...list, items: [...list.items, { ...base, changeId: '900', changeNo: 'PC-OTHER', objectKey: 'compliance.minDays', objectName: '达标天数' }, { ...base, changeId: '901', changeNo: 'PC-GRAIN', paramType: 'DISCLOSURE_GRANULARITY', objectKey: 'C03', objectName: '焊管', beforeLabel: '到市、到旬', afterLabel: '到省、到月' }] }
      })
    }
    await open()
    const nos = rows(table('pending')).map((r) => r[0])
    expect(nos).not.toContain('PC-OTHER')
    expect(nos).toContain('PC-GRAIN')
    expect(rows(table('pending')).find((r) => r[0] === 'PC-GRAIN')![1]).toBe(`分品类披露粒度：焊管${P.dir}到市、到旬 到省、到月`)
    expect(tabLabels(content())[1]).toBe('待复核变更2')
  })

  it('变更历史一次取 100 条，还有的时候可以加载更多', async () => {
    kit.override = (req) => {
      if (req.operationId !== 'listParamChanges' || (req.query as { status?: string }).status) return undefined
      const cursor = (req.query as { cursor?: string }).cursor
      return kit.passthrough({ ...req, query: { pageSize: 100 } } as InterceptedRequest).then((d) => {
        const all = (d as ParamChangePage).items.filter((c) => c.status !== 'IN_REVIEW')
        return cursor ? { items: all.slice(1) } : { items: all.slice(0, 1), nextCursor: 'next-1' }
      })
    }
    await open()
    await switchTab(content(), 'history')
    expect(requested('listParamChanges').filter((c) => !c.query.status).map((c) => c.query)).toEqual([{ pageSize: 100 }])
    expect(rows(table('history'))).toHaveLength(1)
    await click(button('加载更多', pane('history')))
    expect(requested('listParamChanges').filter((c) => !c.query.status).at(-1)!.query).toEqual({ cursor: 'next-1', pageSize: 100 })
    expect(rows(table('history'))).toHaveLength(PROTO_HISTORY.filter((x) => x.from).length)
    expect(hasButton('加载更多', pane('history'))).toBe(false)
  })

  it('待复核的一页一页取完（最多 5 页）', async () => {
    let asked = 0
    kit.override = (req) => {
      if (req.operationId !== 'listParamChanges' || (req.query as { status?: string }).status !== 'IN_REVIEW') return undefined
      asked++
      return kit.passthrough(req).then((d) => ({ items: (d as ParamChangePage).items.map((c) => ({ ...c, changeId: `${c.changeId}-${asked}`, changeNo: `${c.changeNo}-${asked}` })), nextCursor: `c${asked}` }))
    }
    await open()
    expect(asked).toBe(5)
    expect(requested('listParamChanges').filter((c) => c.query.status === 'IN_REVIEW').map((c) => c.query.cursor)).toEqual([undefined, 'c1', 'c2', 'c3', 'c4'])
    expect(rows(table('pending'))).toHaveLength(5)
  })
})
