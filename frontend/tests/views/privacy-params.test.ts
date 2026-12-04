/* PG-O11 防反推参数：页面的各个区块、全部操作和弹窗（修改参数、一起改、公告预览、复核通过、驳回、撤回、
 * 生效前撤销的申请、通过、驳回），以及空数据、加载中、出错、只读、没有权限几种状态。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路），mock 的示例数据是原型页面上的那些：
 * 待复核的那一条是吴靖（安全审计员）提交的；测试里默认是周明轩（超级管理员）在操作，换人用 as()。
 * 搭台、找东西的小工具借用全品类主数据工作台测试的那一套（master-category.kit.ts），只是挂的页面不同。 */
import { mount } from '@vue/test-utils'
import { ElConfigProvider, ElMessage } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import type { ParamChange, ParamChangePage } from '@/api/sdp-biz-api'
import type { RoleCode } from '@/config/roles'
import { PROTO_HISTORY, PROTO_PENDING, mockDayAfter, resetParamMocks, setParamMockOperator } from '@/mock/handlers/params'
import { prototypeGlobals } from '@/mock/prototype'
import type { InterceptedRequest } from '@/request'
import PrivacyParams from '@/views/admin/privacy-params.vue'
import { PARAM_COPY, TEST_CASES, WAITING, addDays, timeText, today } from '@/views/admin/privacy-params/text'
import { makeApp, sessionOf } from '../helpers/app'
import { readProto } from '../helpers/prototype'
import { all, bizError, box, button, click, dialog, emptyText, hasButton, headers, kit, messages, one, openTitles, plainHead, plainRows, requested, rowOf, rows, setValue, settle, switchTab, tabLabels, text, type, until, useKit, writes } from './master-category.kit'

useKit()
beforeEach(() => {
  resetParamMocks()
  lastData = null
})
/* 有的用例把日期往后拨（只换 Date，定时器照常走），用完拨回来 */
afterEach(() => void vi.useRealTimers())

const DAY = 24 * 3600 * 1000

const TODAY = today()
/** 表单默认的生效日期：今天 + 7 天公告 + 3 天留给复核 */
const DEFAULT_EFF = addDays(TODAY, 10)
/** 关掉提前公告以后默认的生效日期：提前天数按 0 算，今天加 3 天 */
const NO_NOTICE_EFF = addDays(TODAY, 3)
const P = PROTO_PENDING[0]
/** 那条待复核的示例变更几天以后发公告：原型里是生效日减提前天数，离原型的“今天”（M.TODAY）几天；mock 把它换成离真实的今天同样远 */
const SEED_NOTICE_AFTER = Math.round((Date.parse(PROTO_PENDING[0].eff) - Date.parse((prototypeGlobals().M as { TODAY: string }).TODAY)) / 86_400_000) - PROTO_PENDING[0].days
/* 那条待复核的示例变更的日子，mock 换成了离今天同样远的：昨天提交，生效时间再留 3 天给复核（见 mock 开头的说明） */
const P_T = `${mockDayAfter(-1).slice(0, 10)} ${P.t.slice(11)}`
const P_EFF = mockDayAfter(P.days + SEED_NOTICE_AFTER).slice(0, 10)
const P_NOTICE = mockDayAfter(SEED_NOTICE_AFTER).slice(0, 10)
const P_NO = P.id

const SUPER = '周明轩'
const AUDITOR = '吴靖'
const READER = '林若彤'
const ROLE: Record<string, RoleCode> = { [SUPER]: 'OP_SUPER', [AUDITOR]: 'OP_AUDITOR', [READER]: 'OP_OPERATOR' }
const WAIT = '等待另一位有这项权限的人（安全审计员或超级管理员）复核'

async function open(who: string = SUPER): Promise<void> {
  setParamMockOperator(who)
  const app = await makeApp(sessionOf('admin', { roles: [ROLE[who]], userName: who }), '/admin/privacy-params')
  kit.router = app.router
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(PrivacyParams)) })
  kit.wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await settle()
}

/** 换一个人重新进页面（另一个人来复核的时候用）。之前记下的请求清掉，后面查的是这个人发出去的 */
async function as(who: string): Promise<void> {
  kit.wrapper?.unmount()
  ElMessage.closeAll()
  kit.calls.length = 0
  await open(who)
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
const BOTH = '一起改：k、k_价、最小回补批量'
const BOTH_TITLE = '一起改：格子阈值 k、k_价、最小回补批量'

async function openEdit(name: string): Promise<HTMLElement> {
  await click(editButton(name))
  return dialog()
}

async function openBoth(): Promise<void> {
  await click(button(BOTH))
}

const reason = (dlg: HTMLElement): HTMLTextAreaElement => one<HTMLTextAreaElement>('textarea', dlg)
const tips = (dlg: HTMLElement): string[] => all('.tip-box', dlg).map((t) => text(t))
const descriptions = (root: ParentNode): Record<string, string> => Object.fromEntries(all('.el-descriptions__label', root).map((label) => [text(label), text(label.nextElementSibling)]))
const noNoticeReason = (dlg: HTMLElement): HTMLInputElement => one<HTMLInputElement>('[data-role="no-notice-reason"] input', dlg)

let lastData: unknown = null
/** 最近一次提交接口返回的变更（一起改返回的是主的那一条） */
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

/** 页面上提交一张一起改的变更单：k 和最小回补批量；给了 kPrice 就把 k_价也放进去 */
async function submitPair(k = 6, batch = 6, kPrice?: number): Promise<void> {
  await openBoth()
  const dlg = dialog()
  await setValue('ElInputNumber', k, dlg, 'k')
  await setValue('ElInputNumber', batch, dlg, 'batch')
  if (kPrice !== undefined) {
    await setValue('ElCheckbox', true, dlg, 'inc-p')
    await setValue('ElInputNumber', kPrice, dlg, 'k-price')
  }
  await type(reason(dlg), '样本变多了，一起调大')
  await click(button('提交复核', dlg))
}

/** 那条待复核的示例变更由当前的人复核通过 */
async function approveSeed(): Promise<void> {
  await switchTab(content(), 'pending')
  await click(button('通过', rowOf(table('pending'), P_NO)))
  await click(button('确认通过', box()))
}

/** 在“待生效变更”里对一张变更单申请撤销 */
async function applyRevoke(no: string, why: string): Promise<void> {
  await switchTab(content(), 'queue')
  await click(button('生效前撤销', rowOf(table('queue'), no)))
  await type(reason(dialog()), why)
  await click(button('提交撤销申请', dialog()))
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
    /* 能操作的人看不到“只读”的说明，也没有“没有权限”的卡片 */
    expect(all('[data-role="readonly"]')).toHaveLength(0)
    expect(all('[data-role="no-perm"]')).toHaveLength(0)
  })

  it('六个页签；指标卡点了切到对应的页签', async () => {
    await open()
    expect(tabLabels(content())).toEqual(['参数配置', '待复核变更1', '待生效变更', '变更历史', '反推测试用例集', '屏蔽率监控'])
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
    /* 顶上的提示和原型一字不差（含 OQ-465：既不算收紧也不算放宽的变更按放宽类） */
    expect(text(one('.tip-box.orange', p))).toBe(protoText(/<el-tab-pane label="参数配置" name="params">\s*<div class="tip-box orange small mb12">([\s\S]*?)<\/div>/))
    expect(text(one('.tip-box.orange', p))).toContain('既不算收紧也不算放宽的变更，提前公告按放宽类：至少提前 7 天，不能关闭公告（业务方 2026-12-03 15:56 UTC）。')
    expect(all('.grp-title', p).map((g) => text(g).replace(BOTH, ''))).toEqual([
      '量指标参数适用于销量、库存及其派生指标，共 15 项',
      '价格类参数价格单元格独立判定，量指标被屏蔽的单元格价格一并屏蔽；取值以法务意见为准，共 8 项',
      '分品类披露粒度各品类最细可查的地区、时间、规格层级可单独配置，样本稀疏的品类默认更粗（PV-61）；规格层级的开放与标准化深度挂钩（PV-63）去全品类主数据工作台配置 ›',
    ])
    expect(hasButton(BOTH, p)).toBe(true)
    expect(headers(table('vol'))).toEqual(['参数', '当前值', '建议默认值', '说明', '最近修改', '操作'])
    expect(headers(table('price'))).toEqual(['参数', '当前值', '建议默认值', '说明', '最近修改', '操作'])
    expect(rows(table('vol')).map((r) => r[0])).toEqual(PARAM_COPY.filter((c) => c.g === 'vol').map((c) => c.name + c.sub))
    expect(rows(table('price')).map((r) => r[0])).toEqual(PARAM_COPY.filter((c) => c.g === 'price').map((c) => c.name + c.sub))

    const desc = (id: string): string => PARAM_COPY.find((c) => c.id === id)!.desc
    expect(rows(table('vol'))[1]).toEqual(['单元格最小贡献企业数k', '5 家', '5 家', desc('k'), '初始配置', '修改'])
    expect(rows(table('vol'))[2]).toEqual(['优势度 1最大一家占比上限', '50%', '50%', desc('dom1'), '初始配置', '修改'])
    expect(rows(table('vol'))[10]).toEqual(['替换比例上限每周期，占在用名额', '20%', '20%', desc('replace'), '2026-09-22 16:40周明轩 提交 · 吴靖 复核', '修改'])
    expect(rows(table('vol'))[12]).toEqual(['品名以下查询的整周期按大类配置', '全部大类旬', '全部大类旬', desc('whole'), '—', '修改'])
    expect(rows(table('price'))[0]).toEqual(['价格单元格最小有价企业数k_价', '8 家', '8 家', desc('kPrice'), '2026-10-13 17:05吴靖 提交 · 周明轩 复核', '修改'])
    /* 有变更待复核的那一项：标出来，不能再改 */
    expect(rows(table('price'))[5]).toEqual(['价格最细时间粒度与延迟价格指标', '日，T+1待法务意见有 1 项变更待复核', '日，T+1', desc('pTime'), '初始配置', '修改'])
    expect(editButton('价格最细时间粒度与延迟').disabled).toBe(true)
    expect(editButton('价格最细时间粒度与延迟').title).toBe(WAITING.inReview)
    /* 按大类配置的两行不在这里改（“整周期”改成在本页提交变更单是第三步的事，接口还没有） */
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
    const geoNote = all('div.small.muted', pane('params')).find((d) => text(d).startsWith('“最细地区粒度”是品名这一级的。'))!
    expect(text(geoNote)).toBe(protoText(/<div class="small muted mt8">(“最细地区粒度”是品名这一级的。[\s\S]*?)<\/div>/))
    expect(text(geoNote)).toBe('“最细地区粒度”是品名这一级的。品名以下的层级地区只有全国：规格明细只提供全国的，分省、分市、销售大区只到品名（需求 21.21；省、市是临时限制，销售大区是定稿）。销售大区恢复出数以后怎么出，业务方 2026-12-03 15:55 UTC 已定（需求 21.26），见地区与仓库。')
    expect(all('a', geoNote).map((a) => [text(a), a.getAttribute('href')])).toEqual([['地区与仓库', '/admin/master-region']])
    expect(text(one('[data-role="grain-wait"]'))).toContain(WAITING.maskColumn)
    /* 表下面“分地区的数暂不向上游提供”的说明：和原型一字不差，带“待确认”的标签 */
    const hold = one('[data-role="geo-hold"]')
    expect(text(hold)).toBe(protoText(/<div class="tip-box orange small mt8" style="line-height:1.75">(<b>“最细地区粒度”这一列现在用不上[\s\S]*?)<\/div>\n/))
    expect(text(hold)).toMatch(/^“最细地区粒度”这一列现在用不上：在平台的整张表联立检查做完并通过反推测试以前，分省、分市、销售大区的数暂不向上游提供（需求 21\.24 第三部分）。.*披露门槛不变。 ?现在的限制是临时的。/)
    expect(all('.el-tag', hold).map((t) => text(t))).toEqual(['待确认'])
    expect(all('b', hold)).toHaveLength(1)
    expect(hasButton('修改', grain)).toBe(false)
  })

  it('待复核变更：流程、当前操作人、表格和说明', async () => {
    await open()
    await switchTab(content(), 'pending')
    const p = pane('pending')
    expect(all('.flow-mini span', p).map((s) => text(s))).toEqual(['1 提交变更', '2 另一人复核', '3 按生效时间生效', '4 写入变更历史并触发用例回归'])
    expect(text(one('[data-role="operator"]', p))).toBe('当前操作人：周明轩（超级管理员）。提交和复核须是安全审计员、超级管理员里不同的两个人。')
    expect(headers(table('pending'))).toEqual(['申请编号', '变更内容', '变更原因', '生效时间', '提前公告', '提交人', '操作'])
    const body = rows(table('pending'))
    expect(body).toHaveLength(1)
    expect(body[0]).toEqual([P_NO, `${P.name}${P.dir}${P.from} ${P.to}`, P.reason, P_EFF, `全部下游提前 ${P.days} 天`, `${P.by}${P_T}`, '公告预览通过驳回'])
    expect(text(one('.tip-box.blue', p))).toBe(protoText(/<div class="tip-box blue small mt12">(复核通过后，变更按设定的生效时间[\s\S]*?)<\/div>/))
  })

  it('待生效变更：说明、待确认的提示、表头；开始的时候没有待生效的', async () => {
    await open()
    await switchTab(content(), 'queue')
    const p = pane('queue')
    expect(text(one('.tip-box.blue', p))).toMatch(/^这里是已经复核通过、还没到生效时间的变更。待生效期间，变更涉及的参数不能再提交新变更，单项修改和一起改都会拦住；要改，先做生效前撤销，撤销后再重新提交。 一起改的变更单是一个申请编号，只能整单撤销，.*撤销后，已经发过公告的通知全部下游，说明原公告作废；没发过公告的不通知。$/)
    expect(text(one('.tip-box.orange', p))).toBe('待确认撤销申请被驳回以后怎样、申请人能不能撤回撤销申请，业务方尚未确认（需求 N-95）。页面照文档记的现在的做法画，不当成定稿：驳回后变更回到待生效、可以再次申请，不提供撤回。')
    expect(headers(table('queue'))).toEqual(['申请编号', '变更内容', '生效时间', '提前公告', '提交 / 复核', '状态', '操作'])
    expect(rows(table('queue'))).toEqual([])
    expect(text(one('.el-empty__description', p))).toBe('暂无待生效的参数变更')
    expect(text(one('[data-role="operator"]', p))).toBe('当前操作人：周明轩（超级管理员）。到了生效时间，变更自动生效并移出这个列表；撤销申请还在待复核的，自动关闭并记入审计，不通知下游。防反推参数只有安全审计员和超级管理员能改：提交变更、复核、发起和复核生效前撤销都是这两个角色，“运营”只读。')
  })

  it('变更历史：复核过的变更，状态和驳回意见', async () => {
    await open()
    await switchTab(content(), 'history')
    expect(headers(table('history'))).toEqual(['申请编号', '变更内容', '原因 / 复核意见', '提交', '复核', '生效时间', '公告', '状态'])
    const shown = PROTO_HISTORY.filter((x) => x.from)
    const body = rows(table('history'))
    expect(body).toEqual(
      shown.map((x) => [
        x.id,
        `${x.name!.replace('（k_价）', '')}${x.from} → ${x.to}`,
        x.reason +
          (x.rejectReason ? `驳回意见：${x.rejectReason}` : '') +
          (x.revokeClosed ? `生效前撤销申请：${x.revokeClosed.reason}（${x.revokeClosed.by} 申请，${x.revokeClosed.t}）。到生效时间还没有复核，变更照常生效，这张撤销申请自动关闭并记入审计，没有通知下游。` : ''),
        `${x.by}${x.t}`,
        `${x.rv}${x.rvT}`,
        x.status === '已驳回' ? '—' : x.eff,
        x.status === '已驳回' ? '—' : `提前 ${x.days} 天`,
        x.status + (x.revokeClosed ? '撤销申请已自动关闭' : ''),
      ]),
    )
    expect(shown.map((x) => x.status)).toEqual(['已生效', '已生效', '已驳回'])
    /* 原型示例里有一条撤销申请没等到复核就到了生效时间的（CHG-20260922-01）：原因下面多一行，状态下面写“撤销申请已自动关闭” */
    expect(shown.filter((x) => x.revokeClosed).map((x) => x.id)).toEqual(['CHG-20260922-01'])
    const closedRow = all('.el-table__body tbody tr', table('history'))[shown.findIndex((x) => x.revokeClosed)]
    expect(all('[data-role="status-note"]', table('history')).map((n) => [text(n), n.className])).toEqual([['撤销申请已自动关闭', 'small muted']])
    expect(one('[data-note="closed"]', closedRow).style.color).toBe('rgb(138, 90, 0)')
    expect(text(one('[data-role="closed-note"]', pane('history')))).toBe(protoText(/<div class="small muted mt8">(撤销申请还在待复核时到了生效时间的[\s\S]*?)<\/div>/))
    /* 生效前撤销不在这里做，在“待生效变更”里 */
    expect(all('button', table('history'))).toHaveLength(0)
    expect(hasButton('加载更多', pane('history'))).toBe(false)
    expect(text(pane('history'))).toContain('变更记录不可修改、不可删除，同步写入审计日志“后台参数变更”分类。')
  })

  it('反推测试用例集：清单照原型（现在 39 类），执行数据等接口，按钮点不了', async () => {
    await open()
    await switchTab(content(), 'tests')
    const p = pane('tests')
    expect(headers(table('tests'))).toEqual(['#', '类别', '典型用例', '期望结果', '用例数', '上次执行时间', '结果'])
    expect(rows(table('tests'))).toEqual(TEST_CASES.map((t, i) => [String(i + 1), t.cat + (t.tag ?? ''), t.ex, t.exp, '—', '—', '—']))
    expect(TEST_CASES).toHaveLength(39)
    expect(rows(table('tests'))[7].slice(0, 2)).toEqual(['8', '分组差分V0.26 修订'])
    expect(rows(table('tests'))[27].slice(0, 2)).toEqual(['28', '分组差分：改划分V0.26 修订'])
    expect(rows(table('tests')).at(-1)!.slice(0, 2)).toEqual([String(TEST_CASES.length), '改划分以后的历史V0.26'])
    const run = button('执行全部用例', p)
    expect(run.disabled).toBe(true)
    expect(run.title).toBe(WAITING.run)
    expect(text(one('.run-bar', p))).toBe(`执行全部用例共 ${TEST_CASES.length} 类 — 条用例。全部通过方可上线；参数或聚合引擎变更后须回归（PV-43、PV-59）。上次执行 — · 引擎版本 — · 参数版本 —`)
    expect(text(one('[data-role="tests-wait"]', p))).toBe(WAITING.tests)
    expect(plainHead(table('run-log'))).toEqual(['执行时间', '触发原因', '执行人', '用例数', '结果'])
    expect(plainRows(table('run-log'))).toEqual([[WAITING.runLog]])
    const rules = text(all('.tip-box', p).at(-1))
    expect(rules).toMatch(/^1\. 用例集是上线验收项：全部通过方可上线，任一类失败则阻断发布。.*当前闸口状态：—，见价格数据管控。$/)
    /* 八条规则（含 4a、4b、4c、4d）和原型一字不差；只有最后的闸口状态原型是示例，工程等接口写“—” */
    expect(rules).toBe(protoText(/<div class="grp-title"><i><\/i>验收规则<\/div>\s*<div class="tip-box small">([\s\S]*?)<\/div>/, '—'))
    expect(rules).toContain('4a. V0.21 新增 4 类 6 条')
    expect(rules).toContain('V0.24：品名这一级的联立已证实，“品名 × 省、市、销售大区”临时也不出数')
    expect(rules).toContain('4b. 销售大区（V0.26，需求 21.26，业务方 2026-12-03 15:55 UTC）：保存划分时不按数据拦，出数时逐格检查，通不过的格不出数；原来的“后创建的大区不可用”和“这次改动不能保存”作废。')
    expect(rules).toContain('4c. V0.25 照需求文档附录 C 增补 5 条')
    expect(rules).toContain('4d. V0.26 照需求文档附录 C 增补 6 条')
    expect(rules).not.toContain('现有的 6 条都是新建大区的情形')
  })

  it('屏蔽率监控：两张图和一张表的位置留着，写明等什么，不画编出来的数', async () => {
    await open()
    await switchTab(content(), 'mask')
    const p = pane('mask')
    expect(all('.grp-title', p).map((g) => text(g))).toEqual([
      '按大类的屏蔽单元格比例近 30 日，全部上游的查询命中单元格',
      '全平台屏蔽率趋势近 12 周，量指标',
      `屏蔽率最高的“地区 × 大类”组合${protoText(/屏蔽率最高的“地区 × 大类”组合<small>([\s\S]*?)<\/small>/)}`,
      '说明',
    ])
    expect(text(all('.grp-title small', p)[2])).toBe('供需匹配：样本不足导致上游“买了看不到”的位置。分地区的数暂不向上游提供（临时限制），这张表是限制以前的统计；限制期间怎么统计待确认（需求 N-103（6），OQ-451）')
    expect(all('.chart-wait', p).map((c) => text(c))).toEqual([WAITING.mask, WAITING.mask])
    expect(headers(table('mask-top'))).toEqual(['地区', '大类', '屏蔽率', '命中单元格', '已上架企业数', '建议动作'])
    expect(rows(table('mask-top'))).toEqual([])
    expect(emptyText(table('mask-top'))).toBe(WAITING.mask)
    expect(text(one('.tip-box.blue', p))).toContain('价格指标屏蔽率高于量指标是预期结果：k_价（8 家）高于 k（5 家），且只有已开启价格上传的企业参与。')
    expect(all('canvas', p)).toHaveLength(0)
  })
})

/** 原型那一页模板里的一段文字：取正则的第一组，去掉标签，“{{ … }}”换成 slot，空白并成一个空格（和 text() 读页面的办法一样） */
function protoText(pattern: RegExp, slot = ''): string {
  const m = pattern.exec(readProto('admin/privacy-params.html'))
  if (!m) throw new Error(`原型里没有找到：${pattern}`)
  return m[1].replace(/\{\{[\s\S]*?\}\}/g, slot).replace(/<[^>]+>/g, '').replace(/\s+/g, ' ').trim()
}

const EDIT_TIP = 'k 不得高于 k_价，最小回补批量不得小于 k。要把 k 调大到越过这两条约束，用 一起改：一张变更单把 k 和 k_价、最小回补批量一起调大，照常由另一人复核，同时生效。'
const NO_NOTICE_TIP = '下游端公示的披露规则要求“参数调整前通知全部下游”。收紧类变更默认在生效前提前 7 天公告并通知全部下游；可以关闭，关闭时必须填写原因，没填不能提交，原因随变更单给复核人看并留痕。关闭后不提前公告，生效时照常通知全部下游。'
/** 弹窗里生效日期的输入框现在的值 */
const effDate = (dlg: Element): string => one<HTMLInputElement>('.el-date-editor input', dlg).value
const blueTip = (date: string, pair = false): string => `提交后进入“待复核变更”列表，${pair ? '是一张变更单，' : ''}须由另一位有这项权限的人（安全审计员或超级管理员）复核通过后才会生效；系统将于 ${date} 向全部 — 家下游企业发送公告。`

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
    expect(text(one('[data-role="days-hint"]', dlg))).toBe('默认 7 天，天数由运营填写，最少 1 天，不填按 7 天，最多 60 天。')
    expect(all('.el-radio', dlg).map((r) => text(r))).toEqual(['指定日期', '复核通过后的下一发布批次'])
    expect(one<HTMLInputElement>('.el-date-editor input', dlg).value).toBe(DEFAULT_EFF)
    /* k、k_价、最小回补批量三项的弹窗里有“一起改”的说明 */
    expect(tips(dlg)).toEqual([EDIT_TIP, blueTip(addDays(DEFAULT_EFF, -7))])
    expect(all('.el-dialog__footer button', dlg).map((b) => text(b))).toEqual(['取消', '预览公告', '提交复核'])
    await click(button('取消', dlg))
    expect(openTitles()).toEqual([])
    expect(writes()).toEqual([])

    /* 别的参数没有“一起改”的说明 */
    expect(tips(await openEdit('优势度 1'))).toEqual([blueTip(addDays(DEFAULT_EFF, -7))])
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
    expect(lastMessage()).toBe(`已提交，${WAIT}。提交人不能复核自己的申请。`)
    expect(one('#tab-pending').className).toContain('is-active')
    expect(tabLabels(content())[1]).toBe('待复核变更2')
    expect(statCards()[1].value).toBe('2项')

    const mine = rows(table('pending')).find((r) => r[1].startsWith('价格单元格最小有价企业数'))!
    expect(mine.slice(1)).toEqual(['价格单元格最小有价企业数收紧8 家 9 家', '与法务意见对齐', DEFAULT_EFF, '全部下游提前 7 天', expect.stringMatching(/^周明轩\d{4}-/), '公告预览通过撤回'])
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
    expect(lastMessage()).toBe(`生效日期最早可选 ${addDays(TODAY, 8)}（今天加提前公告的 7 天再加 1 天）；默认是 ${DEFAULT_EFF}`)
    expect(openTitles()).toEqual(['修改参数：价格单元格最小有价企业数'])
    await click(button('取消', dlg))

    /* k 越过了哪几项就说哪几项，并提示可以一起改 */
    dlg = await openEdit('单元格最小贡献企业数')
    await setValue('ElInputNumber', 6, dlg, 'value')
    await type(reason(dlg), '原因')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('k 不得高于最小回补批量（当前 5 家）。可以用“一起改”，在一张变更单里把 k 和最小回补批量一起调大')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('k 不得高于 k_价（当前 8 家）、最小回补批量（当前 5 家）。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大')
    expect(writes()).toEqual([])
  })

  it('收紧的变更可以关闭提前公告，关闭必须填原因；发出去的是 announceOff 加原因，不带天数', async () => {
    await open()
    recordSubmits()
    const dlg = await openEdit('价格单元格最小有价企业数')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await type(reason(dlg), '监管要求，紧急收紧')
    expect(all('[data-role="no-notice-reason"]', dlg)).toHaveLength(0)
    expect(effDate(dlg)).toBe(DEFAULT_EFF)
    await setValue('ElSwitch', false, dlg)
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['新值', '变更原因', '提前公告', '不公告的原因', '生效时间'])
    /* 关掉提前公告，提前天数按 0 算：没手选过的生效日期改成今天加 3 天，最早可选今天加 1 天（OQ-325，照原型） */
    expect(effDate(dlg)).toBe(NO_NOTICE_EFF)
    expect(text(one('[data-role="eff-hint"]', dlg))).toBe(`默认 ${NO_NOTICE_EFF}（今天加 3 天），最早可选 ${addDays(TODAY, 1)}（今天加 1 天）；不提前公告的，提前天数按 0 算。`)
    await setValue('ElDatePicker', TODAY, dlg)
    await type(noNoticeReason(dlg), '监管要求')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe(`生效日期最早可选 ${addDays(TODAY, 1)}（今天加 1 天）`)
    /* 再打开提前公告：手选的今天不够早，改回默认值；再关掉，又是今天加 3 天 */
    await setValue('ElSwitch', true, dlg)
    expect(effDate(dlg)).toBe(DEFAULT_EFF)
    await setValue('ElSwitch', false, dlg)
    expect(effDate(dlg)).toBe(NO_NOTICE_EFF)
    await type(noNoticeReason(dlg), '')
    expect(text(one('[data-role="no-notice-reason"]', dlg))).toContain('只要求非空。有没有字数或固定选项的要求，待确认。')
    expect(tips(dlg).at(-1)).toBe(NO_NOTICE_TIP)
    expect(button('预览公告', dlg).disabled).toBe(true)
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('关闭提前公告须填写原因')
    await type(noNoticeReason(dlg), '   ')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('关闭提前公告须填写原因')
    expect(writes()).toEqual([])

    await type(noNoticeReason(dlg), ' 监管部门来函，要求立即收紧 ')
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toEqual({ paramType: 'PLATFORM_PARAM', objectKey: 'price.kPrice', value: '9', reason: '监管要求，紧急收紧', effectiveMode: 'AT_TIME', effectiveAt: `${NO_NOTICE_EFF}T00:00:00+08:00`, announceOff: true, announceOffReason: '监管部门来函，要求立即收紧' })
    /* 原因随变更单给复核人看 */
    expect(rows(table('pending')).find((r) => r[0] === submitted().changeNo)!.slice(3, 5)).toEqual([NO_NOTICE_EFF, '不提前公告，生效时通知原因：监管部门来函，要求立即收紧'])
  })

  it('提前公告的天数：不填按 7 天；默认的生效日期是今天加提前天数再加 3 天，最早可选再加 1 天；改天数时日期跟着走（OQ-325，照原型）', async () => {
    await open()
    let dlg = await openEdit('价格单元格最小有价企业数')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await type(reason(dlg), '原因')
    await setValue('ElInputNumber', undefined, dlg, 'days')
    expect(tips(dlg).at(-1)).toBe(blueTip(addDays(DEFAULT_EFF, -7)))
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toMatchObject({ announceDays: 7, effectiveAt: `${DEFAULT_EFF}T00:00:00+08:00` })

    await switchTab(content(), 'params')
    dlg = await openEdit('优势度 1')
    await setValue('ElInputNumber', 45, dlg, 'value')
    await type(reason(dlg), '原因')
    await setValue('ElInputNumber', 30, dlg, 'days')
    /* 没手选过的生效日期跟着默认值变：今天加 30 天再加 3 天；日期下面的说明跟着变 */
    expect(effDate(dlg)).toBe(addDays(TODAY, 33))
    expect(text(one('[data-role="eff-hint"]', dlg))).toBe(`默认 ${addDays(TODAY, 33)}（今天加提前公告的 30 天再加 3 天），最早可选 ${addDays(TODAY, 31)}（再加 1 天）。多出来的几天留给复核：复核通过的时刻已经过了公告发出时间（生效日 0 点减提前天数）的，不能通过。改了提前天数以后日期不够的，改回默认值。`)
    /* 日期选择里早于最早可选日期的是灰的 */
    const off = kit.wrapper!.findAllComponents({ name: 'ElDatePicker' }).at(-1)!.props('disabledDate') as (d: Date) => boolean
    const cell = (date: string): Date => new Date(`${date}T00:00:00`)
    expect([off(cell(addDays(TODAY, 30))), off(cell(addDays(TODAY, 31))), off(cell(addDays(TODAY, 33)))]).toEqual([true, false, false])
    /* 手选一个不够早的日子：提交时拦住，提示写最早可选哪一天、默认是哪一天 */
    await setValue('ElDatePicker', addDays(TODAY, 30), dlg)
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe(`生效日期最早可选 ${addDays(TODAY, 31)}（今天加提前公告的 30 天再加 1 天）；默认是 ${addDays(TODAY, 33)}`)
    await setValue('ElDatePicker', addDays(TODAY, 40), dlg)
    expect(tips(dlg).at(-1)).toBe(blueTip(addDays(TODAY, 10)))
    /* 手选过、还够早的：改提前天数不动它；改到不够早了，改回默认值 */
    await setValue('ElInputNumber', 35, dlg, 'days')
    expect(effDate(dlg)).toBe(addDays(TODAY, 40))
    await setValue('ElInputNumber', 45, dlg, 'days')
    expect(effDate(dlg)).toBe(addDays(TODAY, 48))
    await setValue('ElInputNumber', 30, dlg, 'days')
    expect(effDate(dlg)).toBe(addDays(TODAY, 33))
    await setValue('ElDatePicker', addDays(TODAY, 40), dlg)
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toMatchObject({ objectKey: 'disclosure.dominance1', announceDays: 30, effectiveAt: `${addDays(TODAY, 40)}T00:00:00+08:00` })
    /* 天数的输入框只让填 1 至 60 */
    const days = kit.wrapper!.findAllComponents({ name: 'ElInputNumber' }).filter((c) => c.attributes('data-role') === 'days')
    expect(days.length).toBeGreaterThan(0)
    expect(days.every((c) => c.props('max') === 60 && c.props('min') === 1)).toBe(true)
  })

  it('放宽的变更必须提前公告：开关锁住，天数不少于 7，红色提示', async () => {
    await open()
    const dlg = await openEdit('单元格最小贡献企业数')
    const sw = (): HTMLElement => one('.el-switch', dlg)
    expect(sw().className).not.toContain('is-disabled')
    await setValue('ElSwitch', false, dlg)
    expect(tips(dlg).at(-1)).toBe(NO_NOTICE_TIP)
    expect(button('预览公告', dlg).disabled).toBe(true)

    await setValue('ElInputNumber', 4, dlg, 'value')
    expect(text(one('[data-role="dir"]', dlg))).toBe('放宽')
    expect(sw().className).toContain('is-disabled')
    expect(sw().className).toContain('is-checked')
    expect(all('[data-role="no-notice-reason"]', dlg)).toHaveLength(0)
    expect(text(one('[data-role="days-hint"]', dlg))).toBe('放宽类最少 7 天，不能关闭，最多 60 天。')
    expect(kit.wrapper!.findAllComponents({ name: 'ElInputNumber' }).find((c) => c.attributes('data-role') === 'days' && dlg.contains(c.element))!.props('min')).toBe(7)
    expect(tips(dlg).at(-1)).toBe('本次为放宽类变更，会降低对下游企业数据的保护强度：必须提前不少于 7 天公告全部下游企业，下游可在生效前暂停上传或退出。')
    /* 开着提前公告，“复核通过后的下一发布批次”不能选 */
    expect(all('.el-radio', dlg)[1].className).toContain('is-disabled')
    await type(reason(dlg), '业务方决策')
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toMatchObject({ objectKey: 'disclosure.k', value: '4', effectiveMode: 'AT_TIME', announceDays: 7 })
    expect(requested('submitParamChange').at(-1)!.body).not.toHaveProperty('announceOff')
    expect(rows(table('pending')).some((r) => r[1] === '单元格最小贡献企业数放宽5 家 4 家')).toBe(true)
  })

  it('选项类的参数用下拉；区间类的既不算收紧也不算放宽，提前公告按放宽类锁住（OQ-465），提示照原型', async () => {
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
    expect(all('[data-role="adjust-tip"]', dlg)).toHaveLength(0)
    await type(one<HTMLInputElement>('.el-form-item input.el-input__inner', dlg), '5,10,20,50,100')
    expect(text(one('[data-role="dir"]', dlg))).toBe('调整')
    expect(one('.el-switch', dlg).className).toContain('is-disabled')
    expect(text(one('[data-role="days-hint"]', dlg))).toBe('既不算收紧也不算放宽的变更按放宽类：最少 7 天，不能关闭，最多 60 天。')
    /* OQ-465 已确认（业务方 2026-12-03 15:56 UTC：按放宽类）：红色的提示放在原来蓝色那句的位置，和原型一字不差，没有“待确认” */
    const tip = one('[data-role="adjust-tip"]', dlg)
    expect(tips(dlg).at(-1)).toBe(text(tip))
    expect(tip.className).toBe('tip-box red small')
    expect(text(tip)).toBe('本次变更既不算收紧也不算放宽。提前公告按放宽类：必须提前不少于 7 天公告全部下游企业，不能关闭公告（业务方 2026-12-03 15:56 UTC）。')
    expect(text(tip)).toBe(protoText(/<div v-else-if="formDir==='调整'" class="tip-box red small">([\s\S]*?)<\/div>/))
    expect(all('b', tip).map((b) => text(b))).toEqual(['既不算收紧也不算放宽', '按放宽类'])
    expect(all('.el-tag', tip)).toHaveLength(0)
    expect(text(dlg)).not.toContain('是否沿用尚未确认')
    /* 提交的时候带着提前 7 天的公告；公告预览里是“调整”那一段 */
    await type(reason(dlg), '展示区间细一档')
    await click(button('预览公告', dlg))
    const notice = dialog()
    expect(openTitles().at(-1)).toBe('参数变更公告预览（发给全部下游企业）')
    expect(plainRows(one('.notice-paper table', notice))[0].slice(0, 1).concat(plainRows(one('.notice-paper table', notice))[0].slice(3))).toEqual(['企业数展示区间', '展示方式调整'])
    expect(text(notice)).toContain('本次调整改的是展示方式，既不算收紧也不算放宽披露门槛；平台按放宽类的要求提前公告。如贵司不同意，可在生效日前到“数据安全中心 → 暂停与退出”暂停上传或申请退出；暂停期间平台不再接收贵司数据。')
    expect(text(notice)).not.toContain('贵司无需进行任何操作')
    await click(button('关闭预览', notice))
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toMatchObject({ objectKey: 'disclosure.contributorBands', value: '5,10,20,50,100', announceDays: 7 })
    expect((requested('submitParamChange').at(-1)!.body as { announceOff?: boolean }).announceOff ?? false).toBe(false)
  })

  it('不提前公告、复核通过后即生效：另一个人复核通过，参数随即更新（只在 mock 里走这条路）', async () => {
    await open()
    recordSubmits()
    const dlg = await openEdit('价格单元格最小有价企业数')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await type(reason(dlg), '监管要求，紧急收紧')
    await setValue('ElSwitch', false, dlg)
    await type(noNoticeReason(dlg), '监管要求')
    await setValue('ElRadioGroup', 'now', dlg)
    expect(all('.el-date-editor', dlg)).toHaveLength(0)
    await click(button('提交复核', dlg))
    expect(requested('submitParamChange').at(-1)!.body).toEqual({ paramType: 'PLATFORM_PARAM', objectKey: 'price.kPrice', value: '9', reason: '监管要求，紧急收紧', effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '监管要求' })
    const change = submitted()
    expect(rows(table('pending')).find((r) => r[0] === change.changeNo)!.slice(3, 5)).toEqual(['复核后下一发布批次', '不提前公告，生效时通知原因：监管要求'])

    await as(AUDITOR)
    await switchTab(content(), 'pending')
    await click(button('通过', rowOf(table('pending'), change.changeNo)))
    expect(text(one('.el-message-box__message', box()))).toBe('确认通过“价格单元格最小有价企业数：8 家 → 9 家”？通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。')
    await click(button('确认通过', box()))
    expect(requested('approveParamChange').map((c) => c.path)).toEqual([{ changeId: change.changeId }])
    expect(lastMessage()).toBe('复核通过。参数已更新，下一发布批次起适用。请回归反推测试用例集。')

    await switchTab(content(), 'params')
    expect(rows(table('price'))[0].slice(1, 3)).toEqual(['9 家偏离建议值', '8 家'])
    expect(rows(table('price'))[0][4]).toMatch(/周明轩 提交 · 吴靖 复核$/)
    expect(statCards()[0]).toMatchObject({ value: 'V1.4', foot: '共 23 项参数其中 1 项偏离建议值' })
    const first = rows(table('history'))[0]
    expect(first[2]).toBe('监管要求，紧急收紧不提前公告的原因：监管要求')
    expect(first.slice(5)).toEqual(['下一发布批次', '—', '已生效'])
    expect(rows(table('queue'))).toEqual([])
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

const APPROVED_MSG = `复核通过。将于 ${P_EFF} 生效，系统按期向全部下游发送公告。生效前这项参数不能再提交新变更，要改先做生效前撤销。请回归反推测试用例集。`

describe('防反推参数：复核、驳回、撤回', () => {
  it('通过：确认框的文字、提示；变更进“待生效变更”，参数表写“某日起改为”', async () => {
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
    expect(lastMessage()).toBe(APPROVED_MSG)
    expect(rows(table('pending'))).toEqual([])
    expect(text(one('.el-empty__description', pane('pending')))).toBe('暂无待复核的参数变更')
    expect(tabLabels(content()).slice(1, 3)).toEqual(['待复核变更', '待生效变更1'])
    expect(statCards()[1]).toMatchObject({ value: '0项', foot: '提交人不能复核自己的申请另有 1 张待生效' })

    expect(rows(table('queue'))).toEqual([
      [P_NO, `${P.name}${P.dir}${P.from} ${P.to}`, P_EFF, `全部下游提前 ${P.days} 天，${P_NOTICE} 发出`, expect.stringMatching(new RegExp(`^${P.by} 提交${P_T}周明轩 复核\\d{4}-`)), '待生效', '生效前撤销'],
    ])
    const first = rows(table('history'))[0]
    expect(first.slice(0, 3)).toEqual([P_NO, `${P.name}${P.from} → ${P.to}`, P.reason])
    expect(first.slice(5)).toEqual([P_EFF, `提前 ${P.days} 天`, '已复核，待生效'])

    /* 指标卡上的“另有 1 张待生效”点了去“待生效变更” */
    await switchTab(content(), 'params')
    await click(one('[data-role="queue-count"]'))
    expect(one('#tab-queue').className).toContain('is-active')
  })

  it('待生效的参数不能再提交：参数表标出来，点“修改”提示先做生效前撤销，不开弹窗', async () => {
    await open()
    await approveSeed()
    await switchTab(content(), 'params')
    expect(rows(table('price'))[5][1]).toBe(`日，T+1待法务意见${P_EFF} 起改为 ${P.to} 待生效`)
    /* 照原型：按钮点得了，点了给提示 */
    expect(editButton('价格最细时间粒度与延迟').disabled).toBe(false)
    ElMessage.closeAll()
    await click(editButton('价格最细时间粒度与延迟'))
    expect(openTitles()).toEqual([])
    expect(lastMessage()).toBe(`“价格最细时间粒度与延迟”有已复核、待生效的变更（${P_NO}，${P_EFF} 生效），不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交`)
    expect(writes()).toEqual(['approveParamChange'])

    await click(one('a', paramRow('价格最细时间粒度与延迟')))
    expect(one('#tab-queue').className).toContain('is-active')
  })

  it('复核时已经过了公告的发出时间（按时刻比）：不让通过，不发请求', async () => {
    await open()
    const at = Date.now() + (SEED_NOTICE_AFTER + 1) * DAY
    vi.useFakeTimers({ toFake: ['Date'], now: at })
    await switchTab(content(), 'pending')
    await click(button('通过', table('pending')))
    expect(all('.el-message-box')).toHaveLength(0)
    expect(lastMessage()).toBe(`这张变更单的公告发出时间（${P_NOTICE} 00:00，生效日 0 点减提前的 ${P.days} 天）已经过了，现在是 ${timeText(new Date(at).toISOString())}，不能复核通过。按时刻比，发出日当天也算已过。只能驳回，或由提交人撤回后重新提交；公告期不缩短`)
    expect(writes()).toEqual([])
    /* 驳回还是可以的 */
    await click(button('驳回', table('pending')))
    await type(one('.el-message-box__input input', box()), '公告发出日已过，请重新提交')
    await click(button('确认驳回', box()))
    expect(writes()).toEqual(['rejectParamChange'])
    expect(rows(table('pending'))).toEqual([])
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
    expect(first[2]).toBe(`${P.reason}驳回意见：等法务的正式意见`)
    expect(first.slice(5)).toEqual(['—', '—', '已驳回'])
    expect(rows(table('queue'))).toEqual([])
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
    /* 提交人自己撤回的不是生效前撤销 */
    expect(all('[data-role="status-note"]', rowOf(table('history'), no))).toHaveLength(0)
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

const queueLine = (no = P_NO): HTMLElement => rowOf(table('queue'), no)
const queueRow = (no = P_NO): string[] => rows(table('queue')).find((r) => r[0] === no)!

describe('防反推参数：生效前撤销（申请撤销，另一人复核）', () => {
  it('申请撤销：弹窗照原型，原因必填；提交的只是申请，变更仍是待生效，申请人自己不能复核', async () => {
    await open()
    await approveSeed()
    await switchTab(content(), 'queue')
    await click(button('生效前撤销', queueLine()))
    expect(openTitles()).toEqual(['生效前撤销'])
    const dlg = dialog()
    expect(descriptions(dlg)).toEqual({ 申请编号: P_NO, 原定生效时间: P_EFF, 变更内容: `${P.name}${P.from} → ${P.to}` })
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['撤销原因'])
    expect(tips(dlg)).toEqual([
      '撤销须由另一位有这项权限的人（安全审计员或超级管理员，申请撤销的人以外）复核通过才算撤销；复核前变更仍按原定时间生效；到了生效时间还没复核的，变更照常生效，这张撤销申请自动关闭并记入审计，不通知下游。撤销后，变更涉及的参数保持现行值，这张变更单记为“已撤回”；之后可以重新提交新的变更，照常走提交、复核、公告。',
      `这张变更单还没有发过公告（公告到生效日减提前天数那天，即 ${P_NOTICE} 才发出），撤销后不通知下游，原定的公告不再发出。`,
    ])
    expect(all('[data-role="notice-unsent"]', dlg)).toHaveLength(1)
    expect(all('[data-role="notice-sent"]', dlg)).toHaveLength(0)
    expect(all('.el-dialog__footer button', dlg).map((b) => text(b))).toEqual(['取消', '提交撤销申请'])

    ElMessage.closeAll()
    await click(button('提交撤销申请', dlg))
    expect(lastMessage()).toBe('请填写撤销原因')
    expect(requested('cancelParamChange')).toEqual([])
    await type(reason(dlg), ' 法务意见有调整 ')
    await click(button('提交撤销申请', dlg))
    expect(requested('cancelParamChange').map((c) => [c.path, c.body])).toEqual([[{ changeId: expect.any(String) }, { reason: '法务意见有调整' }]])
    expect(openTitles()).toEqual([])
    expect(lastMessage()).toBe(`已提交撤销申请，${WAIT}。复核通过前，原变更仍按原定时间生效；到了生效时间还没复核的，这张撤销申请自动关闭并记入审计。`)
    expect(one('#tab-queue').className).toContain('is-active')

    /* 还在“待生效变更”里，多了“撤销待复核”；申请人自己的“通过撤销”是灰的 */
    expect(queueRow()[5]).toMatch(/^待生效撤销待复核周明轩 申请撤销 \d{4}-\d\d-\d\d \d\d:\d\d撤销原因：法务意见有调整$/)
    expect(queueRow()[6]).toBe('通过撤销')
    expect(button('通过撤销', queueLine()).disabled).toBe(true)
    expect(hasButton('驳回撤销', queueLine())).toBe(false)
    expect(tabLabels(content())[2]).toBe('待生效变更1')

    /* 参数没有变，仍按原定时间生效；变更历史里仍是“已复核，待生效”，下面多一行“撤销待复核” */
    expect(rows(table('price'))[5][1]).toBe(`日，T+1待法务意见${P_EFF} 起改为 ${P.to} 待生效`)
    expect(rows(table('history'))[0][7]).toBe('已复核，待生效撤销待复核')
    ElMessage.closeAll()
    await switchTab(content(), 'params')
    await click(editButton('价格最细时间粒度与延迟'))
    expect(lastMessage()).toBe(`“价格最细时间粒度与延迟”有已复核、待生效的变更（${P_NO}，${P_EFF} 生效），它的撤销申请正在等另一人复核，现在不能再提交新变更。撤销复核通过以后才能重新提交；复核通过前这项变更仍按原定时间生效`)
  })

  it('另一个人通过撤销：变更记为已撤回，参数保持不变，可以再提交；没发过公告的不通知下游', async () => {
    await open()
    await approveSeed()
    await applyRevoke(P_NO, '法务意见有调整')

    await as(AUDITOR)
    await switchTab(content(), 'queue')
    expect(queueRow()[6]).toBe('通过撤销驳回撤销')
    await click(button('通过撤销', queueLine()))
    expect(text(one('.el-message-box__title', box()))).toBe('复核生效前撤销')
    expect(text(one('.el-message-box__message', box()))).toBe(`确认撤销“${P_NO} ${P.name}”？撤销后参数保持现行值。这张变更单没发过公告，不通知下游。`)
    await click(button('取消', box()))
    expect(writes()).toEqual([])
    await click(button('通过撤销', queueLine()))
    await click(button('确认撤销', box()))
    expect(requested('approveParamChangeCancel').map((c) => [c.path, c.body])).toEqual([[{ changeId: expect.any(String) }, {}]])
    expect(lastMessage()).toBe(`撤销已复核通过。${P_NO} 不再生效，参数保持现行值，可以重新提交变更。这张变更单没发过公告，不通知下游。`)

    expect(rows(table('queue'))).toEqual([])
    expect(tabLabels(content())[2]).toBe('待生效变更')
    const first = rows(table('history'))[0]
    expect(first[0]).toBe(P_NO)
    expect(first[2]).toMatch(new RegExp(`^${P.reason}生效前撤销：法务意见有调整（周明轩 申请，吴靖 复核，\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d）。没发过公告，不通知下游$`))
    expect(first.slice(5)).toEqual(['—', '未发出', '已撤回生效前撤销'])
    expect(rows(table('price'))[5][1]).toBe('日，T+1待法务意见')
    expect(editButton('价格最细时间粒度与延迟').disabled).toBe(false)
    await openEdit('价格最细时间粒度与延迟')
    expect(openTitles()).toEqual(['修改参数：价格最细时间粒度与延迟'])
  })

  it('另一个人驳回撤销：要写意见；变更回到待生效，仍按原定时间生效，可以再次申请', async () => {
    await open()
    await approveSeed()
    await applyRevoke(P_NO, '想再等等')

    await as(AUDITOR)
    await switchTab(content(), 'queue')
    await click(button('驳回撤销', queueLine()))
    expect(text(one('.el-message-box__title', box()))).toBe('驳回撤销申请')
    expect(text(one('.el-message-box__message', box()))).toBe('请填写驳回意见（申请撤销的人可见）')
    await click(button('确认驳回', box()))
    expect(text(one('.el-message-box__errormsg', box()))).toBe('请填写驳回意见')
    expect(writes()).toEqual([])
    await type(one('.el-message-box__input input', box()), ' 法务意见没有变 ')
    await click(button('确认驳回', box()))
    expect(requested('rejectParamChangeCancel').map((c) => c.body)).toEqual([{ comment: '法务意见没有变' }])
    expect(lastMessage()).toBe('已驳回撤销申请，变更回到待生效，仍按原定时间生效；可以再次申请撤销')

    expect(queueRow()[5]).toBe('待生效周明轩 的撤销申请被 吴靖 驳回：法务意见没有变')
    expect(text(one('[data-role="revoke-note"]', queueLine()))).toBe('周明轩 的撤销申请被 吴靖 驳回：法务意见没有变')
    expect(queueRow()[6]).toBe('生效前撤销')
    expect(rows(table('history'))[0][7]).toBe('已复核，待生效')
    expect(rows(table('price'))[5][1]).toBe(`日，T+1待法务意见${P_EFF} 起改为 ${P.to} 待生效`)
    /* 再次申请：这一回是吴靖申请，他自己不能复核 */
    await applyRevoke(P_NO, '第二次申请')
    expect(queueRow()[5]).toMatch(/^待生效撤销待复核吴靖 申请撤销 .*撤销原因：第二次申请$/)
    expect(button('通过撤销', queueLine()).disabled).toBe(true)
  })

  it('公告已经发出以后撤销：列表写“已发出”，弹窗和确认框写明要通知下游原公告作废', async () => {
    await open()
    await approveSeed()
    expect(queueRow()[3]).toBe(`全部下游提前 ${P.days} 天，${P_NOTICE} 发出`)

    /* 过了公告的发出日 */
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + (SEED_NOTICE_AFTER + 1) * DAY })
    await as(SUPER)
    await switchTab(content(), 'queue')
    expect(queueRow()[3]).toBe(`全部下游提前 ${P.days} 天，${P_NOTICE} 已发出`)
    await click(button('生效前撤销', queueLine()))
    const dlg = dialog()
    expect(all('[data-role="notice-unsent"]', dlg)).toHaveLength(0)
    expect(text(one('[data-role="notice-sent"]', dlg))).toBe(`这张变更单的公告已于 ${P_NOTICE} 发出。撤销后，系统通知全部 — 家下游企业，说明原公告作废。`)
    await type(reason(dlg), '监管口径有变')
    await click(button('提交撤销申请', dlg))

    await as(AUDITOR)
    await switchTab(content(), 'queue')
    await click(button('通过撤销', queueLine()))
    expect(text(one('.el-message-box__message', box()))).toBe(`确认撤销“${P_NO} ${P.name}”？撤销后参数保持现行值。公告已经发出，系统将通知全部下游原公告作废。`)
    await click(button('确认撤销', box()))
    expect(lastMessage()).toBe(`撤销已复核通过。${P_NO} 不再生效，参数保持现行值，可以重新提交变更。公告已经发出，系统通知全部下游原公告作废。`)
    const first = rows(table('history'))[0]
    expect(first[2]).toMatch(/^.*生效前撤销：监管口径有变（周明轩 申请，吴靖 复核，.*）。已发过公告，已通知全部下游原公告作废$/)
    expect(first.slice(5)).toEqual(['—', `提前 ${P.days} 天`, '已撤回生效前撤销'])
  })

  it('撤销申请还没复核就到了生效时间：变更照常生效，撤销申请自动关闭', async () => {
    await open()
    await approveSeed()
    await applyRevoke(P_NO, '想再等等')

    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + (P.days + SEED_NOTICE_AFTER + 1) * DAY })
    await as(AUDITOR)
    expect(rows(table('queue'))).toEqual([])
    expect(rows(table('price'))[5].slice(1, 3)).toEqual([`${P.to}偏离建议值待法务意见`, P.from])
    const first = rows(table('history'))[0]
    expect(first[0]).toBe(P_NO)
    expect(first[2]).toMatch(/^.*生效前撤销申请：想再等等（周明轩 申请，\d{4}-\d\d-\d\d \d\d:\d\d）。到生效时间还没有复核，变更照常生效，这张撤销申请自动关闭并记入审计，没有通知下游。$/)
    expect(first.slice(5)).toEqual([P_EFF, `提前 ${P.days} 天`, '已生效撤销申请已自动关闭'])
    expect(requested('approveParamChangeCancel')).toEqual([])
  })

  it('后端不收（比如申请人自己去复核、别人先处理了）：提示交给请求层，弹窗留着或列表重新取', async () => {
    await open()
    await approveSeed()
    await switchTab(content(), 'queue')
    kit.override = (req) => (req.operationId === 'cancelParamChange' ? bizError(3102, '这条变更现在不能撤销') : undefined)
    await click(button('生效前撤销', queueLine()))
    await type(reason(dialog()), '原因')
    ElMessage.closeAll()
    await click(button('提交撤销申请', dialog()))
    expect(kit.errors.map((e) => e.message)).toEqual(['这条变更现在不能撤销'])
    expect(openTitles()).toEqual(['生效前撤销'])
    expect(lastMessage()).not.toContain('已提交撤销申请')
    expect(queueRow()[5]).toBe('待生效')
    await click(button('取消', dialog()))

    kit.override = null
    kit.errors.length = 0
    await applyRevoke(P_NO, '原因')
    await as(AUDITOR)
    await switchTab(content(), 'queue')
    kit.override = (req) => (req.operationId === 'approveParamChangeCancel' ? bizError(1530, '申请撤销的人不能复核自己提出的撤销申请，要由另一人复核', 403) : undefined)
    const before = requested('listParamChanges').length
    await click(button('通过撤销', queueLine()))
    await click(button('确认撤销', box()))
    expect(kit.errors.map((e) => e.code)).toEqual([1530])
    expect(requested('listParamChanges').length).toBeGreaterThan(before)
    expect(queueRow()[5]).toMatch(/^待生效撤销待复核/)
  })
})

const pairTable = (dlg: HTMLElement): HTMLElement => one('[data-table="pair"]', dlg)
const ruleErrors = (dlg: HTMLElement): string[] => all('[data-role="rule-errors"] div', dlg).map((d) => text(d))

describe('防反推参数：一起改（k 加上 k_价、最小回补批量）', () => {
  it('弹窗照原型：三项的当前值和新值，默认放进现在就卡住 k 的那一项；约束随填随显', async () => {
    await open()
    await openBoth()
    expect(openTitles()).toEqual([BOTH_TITLE])
    const dlg = dialog()
    expect(tips(dlg)[0]).toBe(
      '一张变更单把格子阈值 k 和 k_价、最小回补批量一起调大：变更单里含 k，再加上 k_价、最小回补批量中的一项或两项。照常由另一人复核，放进变更单的各项同时生效，不会出现只生效一部分的中间状态。一张变更单是一个申请编号，整单一起复核、一起撤回，驳回和生效前撤销也都是整单，不能只对其中一项做。既有约束都保留：k 不得高于 k_价，最小回补批量不得小于 k，k 不得高于最小数据池企业数。提交后的组合要全部满足，不满足的不能提交。 只用于调大：放进变更单的每一项都必须比现行值大。调小，或只改一项，仍在参数表里各走各的变更单。',
    )
    const pair = pairTable(dlg)
    expect(plainHead(pair)).toEqual(['放进变更单', '参数', '当前值', '新值', '变化方向'])
    expect(plainRows(pair).map((r) => [r[0], r[1], r[2], r[4]])).toEqual([
      ['必含', '单元格最小贡献企业数 k', '5 家', '没有调大'],
      ['放进', '价格单元格最小有价企业数 k_价', '8 家', '不改'],
      ['放进', '最小回补批量 归一回补门槛', '5 家', '没有调大'],
    ])
    /* 最小回补批量现在等于 k，k 一调大就越过它：默认放进；k_价比 k 大，默认不放 */
    const checked = (role: string): boolean => one(`[data-role="${role}"]`, dlg).className.includes('is-checked')
    expect([checked('inc-p'), checked('inc-b')]).toEqual([false, true])
    expect(one<HTMLInputElement>('[data-role="k-price"] input', dlg).disabled).toBe(true)
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['变更原因', '提前公告', '生效时间'])
    expect(text(one('[data-role="eff-hint"]', dlg))).toBe(`放进变更单的各项用同一个生效时间。默认 ${DEFAULT_EFF}（今天加提前公告的 7 天再加 3 天），最早可选 ${addDays(TODAY, 8)}（再加 1 天）。多出来的几天留给复核：复核通过的时刻已经过了公告发出时间（生效日 0 点减提前天数）的，不能通过。改了提前天数以后日期不够的，改回默认值。`)
    expect(tips(dlg).at(-1)).toBe(blueTip(addDays(DEFAULT_EFF, -7), true))
    expect(all('[data-role="rule-errors"]', dlg)).toHaveLength(0)

    /* 新的最小回补批量小于新的 k：红色提示 */
    await setValue('ElInputNumber', 7, dlg, 'k')
    await setValue('ElInputNumber', 6, dlg, 'batch')
    expect(plainRows(pair).map((r) => r[4])).toEqual(['收紧', '不改', '收紧'])
    expect(ruleErrors(dlg)).toEqual(['最小回补批量不得小于 k：最小回补批量（新值 6 家）小于新的 k（7 家）', '不能提交。'])
    /* k 越过了没放进变更单的 k_价：提示可以把它也放进来 */
    await setValue('ElInputNumber', 9, dlg, 'k')
    await setValue('ElInputNumber', 9, dlg, 'batch')
    expect(ruleErrors(dlg)).toEqual(['k 不得高于 k_价：新的 k（9 家）高于 k_价（当前 8 家）。可以把 k_价也放进这张变更单一起调大', '不能提交。'])
    await setValue('ElCheckbox', true, dlg, 'inc-p')
    expect(one<HTMLInputElement>('[data-role="k-price"] input', dlg).disabled).toBe(false)
    await setValue('ElInputNumber', 10, dlg, 'k-price')
    expect(all('[data-role="rule-errors"]', dlg)).toHaveLength(0)
    expect(plainRows(pair).map((r) => r[4])).toEqual(['收紧', '收紧', '收紧'])
  })

  it('只用于调大：没调大的、只有 k 一项的、不满足约束的不让提交；关闭公告同样要填原因', async () => {
    await open()
    await openBoth()
    const dlg = dialog()
    await type(reason(dlg), '原因')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('k 的新值必须比现行值（5 家）大')
    await setValue('ElInputNumber', 6, dlg, 'k')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('最小回补批量的新值必须比现行值（5 家）大；不调大最小回补批量的，不要把它放进变更单')
    await setValue('ElCheckbox', false, dlg, 'inc-b')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('变更单里除了 k，还要放进 k_价、最小回补批量中的至少一项。只改 k 的，请在参数表里单项修改')
    await setValue('ElCheckbox', true, dlg, 'inc-b')
    await setValue('ElInputNumber', 7, dlg, 'k')
    await setValue('ElInputNumber', 6, dlg, 'batch')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('最小回补批量不得小于 k：最小回补批量（新值 6 家）小于新的 k（7 家）')
    await setValue('ElInputNumber', 6, dlg, 'k')
    await type(reason(dlg), '')
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('请填写变更原因')
    await type(reason(dlg), '原因')
    await setValue('ElSwitch', false, dlg)
    expect(tips(dlg).at(-1)).toBe(NO_NOTICE_TIP)
    await click(button('提交复核', dlg))
    expect(lastMessage()).toBe('关闭提前公告须填写原因')
    expect(writes()).toEqual([])
    expect(openTitles()).toEqual([BOTH_TITLE])

    await type(noNoticeReason(dlg), '监管要求')
    await click(button('提交复核', dlg))
    expect(requested('submitParamPairChange').map((c) => c.body)).toEqual([{ kValue: '6', minBackfillBatchValue: '6', reason: '原因', effectiveMode: 'AT_TIME', effectiveAt: `${NO_NOTICE_EFF}T00:00:00+08:00`, announceOff: true, announceOffReason: '监管要求' }])
  })

  it('提交两项：一张变更单一个申请编号，待复核里是一行；有在途的时候入口不让再进', async () => {
    await open()
    recordSubmits()
    await submitPair(6, 8)
    expect(requested('submitParamPairChange').map((c) => c.body)).toEqual([{ kValue: '6', minBackfillBatchValue: '8', reason: '样本变多了，一起调大', effectiveMode: 'AT_TIME', effectiveAt: `${DEFAULT_EFF}T00:00:00+08:00`, announceDays: 7 }])
    expect(writes()).toEqual(['submitParamPairChange'])
    expect(lastMessage()).toBe(`已提交一张变更单（一起改，2 项），${WAIT}。提交人不能复核自己的申请。`)
    expect(one('#tab-pending').className).toContain('is-active')
    expect(tabLabels(content())[1]).toBe('待复核变更2')

    const lead = submitted()
    const mine = rows(table('pending')).filter((r) => r[1].startsWith('一起改'))
    expect(mine).toHaveLength(1)
    expect(mine[0][0]).toBe(lead.pair!.pairNo)
    /* 一张单一个编号：各条变更的编号都是它 */
    expect(lead.changeNo).toBe(lead.pair!.pairNo)
    expect(mine[0].slice(1)).toEqual([
      '一起改：k、最小回补批量收紧一张变更单，2 项同时生效单元格最小贡献企业数（k） 5 家 6 家最小回补批量 5 家 8 家',
      '样本变多了，一起调大',
      DEFAULT_EFF,
      '全部下游提前 7 天',
      expect.stringMatching(/^周明轩\d{4}-/),
      '公告预览通过撤回',
    ])

    await switchTab(content(), 'params')
    expect(rows(table('vol'))[1][1]).toBe('5 家有 1 项变更待复核')
    expect(rows(table('vol'))[14][1]).toBe('5 家有 1 项变更待复核')
    expect(rows(table('price'))[0][1]).toBe('8 家')
    ElMessage.closeAll()
    await openBoth()
    expect(openTitles()).toEqual([])
    expect(lastMessage()).toBe(`k 有变更待复核（${lead.pair!.pairNo}），复核完成后才能再提交`)
  })

  it('提交三项：k、k_价、最小回补批量一张单；另一个人复核通过，三项同时待生效；生效前撤销是整单', async () => {
    await open()
    recordSubmits()
    await submitPair(9, 9, 10)
    expect(requested('submitParamPairChange').map((c) => c.body)).toEqual([{ kValue: '9', kPriceValue: '10', minBackfillBatchValue: '9', reason: '样本变多了，一起调大', effectiveMode: 'AT_TIME', effectiveAt: `${DEFAULT_EFF}T00:00:00+08:00`, announceDays: 7 }])
    expect(lastMessage()).toBe(`已提交一张变更单（一起改，3 项），${WAIT}。提交人不能复核自己的申请。`)
    const lead = submitted()
    const no = lead.pair!.pairNo
    expect(rows(table('pending')).filter((r) => r[0] === no)).toHaveLength(1)
    expect(rows(table('pending')).find((r) => r[0] === no)![1]).toBe('一起改：k、k_价、最小回补批量收紧一张变更单，3 项同时生效单元格最小贡献企业数（k） 5 家 9 家价格单元格最小有价企业数（k_价） 8 家 10 家最小回补批量 5 家 9 家')
    expect([rows(table('vol'))[1][1], rows(table('price'))[0][1], rows(table('vol'))[14][1]]).toEqual(['5 家有 1 项变更待复核', '8 家有 1 项变更待复核', '5 家有 1 项变更待复核'])

    await as(AUDITOR)
    await switchTab(content(), 'pending')
    await click(button('通过', rowOf(table('pending'), no)))
    expect(text(one('.el-message-box__message', box()))).toBe('确认通过“一起改：k、k_价、最小回补批量：k 5 家；k_价 8 家；最小回补批量 5 家 → k 9 家；k_价 10 家；最小回补批量 9 家”？3 项同时生效。通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。')
    await click(button('确认通过', box()))
    expect(requested('approveParamChange').map((c) => c.path)).toEqual([{ changeId: lead.pair!.pairId }])
    expect(lastMessage()).toBe(`复核通过。3 项将于 ${DEFAULT_EFF} 同时生效，系统按期向全部下游发送公告。生效前这几项参数不能再提交新变更，要改先做生效前撤销。请回归反推测试用例集。`)

    /* 待生效变更、变更历史里都是一行 */
    expect(rows(table('queue')).filter((r) => r[0] === no)).toHaveLength(1)
    expect(queueRow(no).slice(1, 4)).toEqual(['一起改：k、k_价、最小回补批量收紧一张变更单，3 项同时生效单元格最小贡献企业数（k） 5 家 9 家价格单元格最小有价企业数（k_价） 8 家 10 家最小回补批量 5 家 9 家', DEFAULT_EFF, `全部下游提前 7 天，${addDays(DEFAULT_EFF, -7)} 发出`])
    expect(rows(table('history')).filter((r) => r[0] === no)).toHaveLength(1)
    const first = rows(table('history'))[0]
    expect(first[1]).toBe('一起改：k、k_价、最小回补批量k 5 家；k_价 8 家；最小回补批量 5 家 → k 9 家；k_价 10 家；最小回补批量 9 家')
    expect(first.slice(5)).toEqual([DEFAULT_EFF, '提前 7 天', '已复核，待生效'])
    expect([rows(table('vol'))[1][1], rows(table('price'))[0][1], rows(table('vol'))[14][1]]).toEqual([`5 家${DEFAULT_EFF} 起改为 9 家 待生效`, `8 家${DEFAULT_EFF} 起改为 10 家 待生效`, `5 家${DEFAULT_EFF} 起改为 9 家 待生效`])

    /* 待生效的时候，一起改的入口和三项各自的“修改”都拦住，并说明只能整单撤销 */
    await switchTab(content(), 'params')
    ElMessage.closeAll()
    await openBoth()
    expect(openTitles()).toEqual([])
    const busy = (name: string): string => `${name}有已复核、待生效的变更（${no}，${DEFAULT_EFF} 生效），不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交；${no} 是一张一起改的变更单，只能整单撤销`
    expect(lastMessage()).toBe(busy('k '))
    await click(editButton('价格单元格最小有价企业数'))
    expect(lastMessage()).toBe(busy('k_价 '))
    await click(editButton('最小回补批量'))
    expect(lastMessage()).toBe(busy('“最小回补批量”'))
    expect(openTitles()).toEqual([])

    /* 申请撤销：整单 */
    await switchTab(content(), 'queue')
    await click(button('生效前撤销', queueLine(no)))
    const dlg = dialog()
    expect(descriptions(dlg).变更内容).toBe('一起改：k、k_价、最小回补批量单元格最小贡献企业数（k） 5 家 → 9 家价格单元格最小有价企业数（k_价） 8 家 → 10 家最小回补批量 5 家 → 9 家')
    expect(tips(dlg)[0]).toBe('这是一张一起改的变更单，只能整单撤销：3 项一起撤销，不能只撤其中一项。')
    await type(reason(dlg), '口径还要再核')
    await click(button('提交撤销申请', dlg))
    expect(requested('cancelParamChange').map((c) => [c.path, c.body])).toEqual([[{ changeId: lead.pair!.pairId }, { reason: '口径还要再核' }]])
    expect(button('通过撤销', queueLine(no)).disabled).toBe(true)

    await as(SUPER)
    await switchTab(content(), 'queue')
    await click(button('通过撤销', queueLine(no)))
    expect(text(one('.el-message-box__message', box()))).toBe(`确认撤销“${no} 一起改：k、k_价、最小回补批量”？这是一张一起改的变更单，3 项一起撤销。撤销后参数保持现行值。这张变更单没发过公告，不通知下游。`)
    await click(button('确认撤销', box()))
    expect(requested('approveParamChangeCancel').map((c) => c.path)).toEqual([{ changeId: lead.pair!.pairId }])
    expect(lastMessage()).toBe(`撤销已复核通过。${no} 整单不再生效，参数保持现行值，可以重新提交变更。这张变更单没发过公告，不通知下游。`)
    expect(rows(table('queue'))).toEqual([])
    expect(rows(table('history')).filter((r) => r[0] === no)).toHaveLength(1)
    expect(rows(table('history'))[0].slice(5)).toEqual(['—', '未发出', '已撤回生效前撤销'])
    expect([rows(table('vol'))[1][1], rows(table('price'))[0][1], rows(table('vol'))[14][1]]).toEqual(['5 家', '8 家', '5 家'])
  })

  it('k_价有在途的变更时不能放进变更单，弹窗里写明原因；两项都在途时入口直接拦住', async () => {
    await open()
    recordSubmits()
    await submitKPrice()
    await switchTab(content(), 'params')
    await openBoth()
    const dlg = dialog()
    expect(one('[data-role="inc-p"]', dlg).className).toContain('is-disabled')
    expect(plainRows(pairTable(dlg))[1][1]).toBe('价格单元格最小有价企业数 k_价有变更待复核，不能放进')
    /* 约束比的是 k_价在途的值和现行的值里更严的那个（现行 8 家） */
    await setValue('ElInputNumber', 9, dlg, 'k')
    await setValue('ElInputNumber', 9, dlg, 'batch')
    expect(ruleErrors(dlg)[0]).toBe('k 不得高于 k_价：新的 k（9 家）高于 k_价（当前 8 家）。可以把 k_价也放进这张变更单一起调大')
    await click(button('取消', dlg))

    const edit = await openEdit('最小回补批量')
    await setValue('ElInputNumber', 6, edit, 'value')
    await type(reason(edit), '原因')
    await click(button('提交复核', edit))
    await switchTab(content(), 'params')
    ElMessage.closeAll()
    await openBoth()
    expect(openTitles()).toEqual([])
    expect(lastMessage()).toBe('k_价和最小回补批量都有变更在途，现在不能一起改。待复核的等复核完成；待生效的先到“待生效变更”做生效前撤销，已经申请撤销的等撤销复核通过')
  })

  it('修改 k、k_价、最小回补批量的弹窗里有“一起改”的入口', async () => {
    await open()
    const dlg = await openEdit('最小回补批量')
    expect(tips(dlg)[0]).toBe(EDIT_TIP)
    await click(one('.tip-box a', dlg))
    expect(openTitles()).toEqual([BOTH_TITLE])
  })

  it('后端拦下来的时候弹窗留着', async () => {
    await open()
    kit.override = (req) => (req.operationId === 'submitParamPairChange' ? bizError(3535, '一起改只用于调大') : undefined)
    await submitPair(6, 6)
    expect(kit.errors.map((e) => e.code)).toEqual([3535])
    expect(openTitles()).toEqual([BOTH_TITLE])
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
      发送时间: `${P_NOTICE}（生效前 ${P.days} 天）`,
      发送条件: '变更经另一人复核通过后才会发送',
    })
    const paper = one('.notice-paper', dlg)
    expect(text(one('h3', paper))).toBe('关于调整数据披露规则参数的通知')
    expect(plainHead(one('table', paper))).toEqual(['参数', '调整前', '调整后', '变化方向'])
    expect(plainRows(one('table', paper))).toEqual([[P.name, P.from, P.to, '披露门槛收紧（保护更强）']])
    expect(all('p', paper).map((x) => text(x))).toEqual([
      `为持续保护贵司上传数据的安全，平台拟自 ${P_EFF} 起调整以下数据披露规则参数。披露规则决定厂家能看到什么：任何聚合数据都必须先满足这些门槛，才会对厂家展示。`,
      `调整原因：${P.reason}`,
      '本次调整不会降低对贵司数据的保护强度，贵司无需进行任何操作。',
      '无论参数如何调整，厂家在任何页面、导出文件和接口中都看不到单家企业的销量、库存和价格；已披露的历史聚合结果不回溯修改。当前生效的全部披露规则可随时在下游端“数据安全中心”查看。',
    ])
    expect(text(one('.sign', paper))).toBe(`货袋子平台 · 数据板块${P_NOTICE}`)
    await click(button('关闭预览', dlg))
    expect(openTitles()).toEqual([])
  })

  it('页头的按钮看第一条待复核的；没有待复核的看变更历史里最近的一条；都没有就提示', async () => {
    await open()
    await click(button('参数变更公告预览'))
    expect(plainRows(one('.notice-paper table', dialog()))[0][0]).toBe(P.name)
    await click(button('关闭预览', dialog()))

    kit.override = (req) => (req.operationId === 'listParamChanges' && (req.query as { status?: string }).status === 'IN_REVIEW' ? { items: [] } : undefined)
    await as(SUPER)
    await click(button('参数变更公告预览'))
    const h = PROTO_HISTORY.find((x) => x.from)!
    expect(plainRows(one('.notice-paper table', dialog()))).toEqual([[h.name!.replace('（k_价）', ''), h.from, h.to, '披露门槛收紧（保护更强）']])
    await click(button('关闭预览', dialog()))

    kit.override = (req) => (req.operationId === 'listParamChanges' ? { items: [] } : undefined)
    await as(SUPER)
    await click(button('参数变更公告预览'))
    expect(openTitles()).toEqual([])
    expect(lastMessage()).toBe('暂无可预览的参数变更')
  })

  it('不提前公告的变更：发送时间写“不提前公告，生效时发送”，落款是生效那天', async () => {
    await open()
    recordSubmits()
    const dlg = await openEdit('价格单元格最小有价企业数')
    await setValue('ElInputNumber', 9, dlg, 'value')
    await type(reason(dlg), '监管要求，紧急收紧')
    await setValue('ElSwitch', false, dlg)
    await type(noNoticeReason(dlg), '监管要求')
    await click(button('提交复核', dlg))
    await click(button('公告预览', rowOf(table('pending'), submitted().changeNo)))
    expect(descriptions(dialog()).发送时间).toBe('不提前公告，生效时发送')
    expect(text(one('.notice-paper .sign', dialog()))).toBe(`货袋子平台 · 数据板块${NO_NOTICE_EFF}`)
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

  it('一起改时预览公告：放进变更单的各项各一行', async () => {
    await open()
    await openBoth()
    const dlg = dialog()
    await setValue('ElInputNumber', 9, dlg, 'k')
    await setValue('ElInputNumber', 9, dlg, 'batch')
    await setValue('ElCheckbox', true, dlg, 'inc-p')
    await setValue('ElInputNumber', 10, dlg, 'k-price')
    await click(button('预览公告', dlg))
    const paper = one('.notice-paper', dialog())
    expect(plainRows(one('table', paper))).toEqual([
      ['单元格最小贡献企业数（k）', '5 家', '9 家', '披露门槛收紧（保护更强）'],
      ['价格单元格最小有价企业数（k_价）', '8 家', '10 家', '披露门槛收紧（保护更强）'],
      ['最小回补批量', '5 家', '9 家', '披露门槛收紧（保护更强）'],
    ])
    expect(all('p', paper).map((x) => text(x))[1]).toBe('调整原因：（未填写）')
  })
})

describe('防反推参数：空数据、加载中、出错、只读、没有权限', () => {
  it('没有变更：三张表各自的空提示', async () => {
    kit.override = (req) => (req.operationId === 'listParamChanges' ? { items: [] } : undefined)
    await open()
    expect(tabLabels(content()).slice(1, 3)).toEqual(['待复核变更', '待生效变更'])
    expect(text(one('.el-empty__description', pane('pending')))).toBe('暂无待复核的参数变更')
    expect(text(one('.el-empty__description', pane('queue')))).toBe('暂无待生效的参数变更')
    expect(emptyText(table('history'))).toBe('暂无变更记录')
    /* 没有改过的参数都是初始配置；改过、但那条变更不在取到的记录里的，只写什么时候起生效 */
    expect(rows(table('vol')).filter((r) => r[4] === '初始配置')).toHaveLength(12)
    expect(rows(table('vol'))[10][4]).toMatch(/^\d{4}-\d\d-\d\d \d\d:\d\d$/)
  })

  it('加载中：参数还没回来的时候卡片上是加载中的样子', async () => {
    /* 回得慢一些：机器忙的时候，进页面的那几步也要一两百毫秒 */
    kit.delay = 800
    await open()
    expect(all('.el-loading-mask', content()).length).toBeGreaterThan(0)
    expect(statCards()[0].value).toBe('—')
    expect(statCards()[1].value).toBe('—项')
    /* 还不知道有没有权限的时候，不先说“只读”“没有权限” */
    expect(all('[data-role="readonly"]')).toHaveLength(0)
    expect(all('[data-role="no-perm"]')).toHaveLength(0)
    await until(() => rows(table('vol')).length === 15, '参数表出来', 8000)
    /* 转圈的那一层过几百毫秒才拿掉 */
    await until(() => all('.el-loading-mask', content()).length === 0, '转圈的那一层拿掉', 8000)
    expect(statCards().slice(0, 2).map((c) => c.value)).toEqual(['V1.3', '1项'])
  })

  it('出错：各块写明没取到，可以重新加载', async () => {
    kit.fault = { code: 5001 }
    await open()
    expect(text(one('[data-role="params-failed"]'))).toBe('参数没有取到，请稍后重试。重新加载')
    expect(text(one('.el-empty__description', pane('pending')))).toBe('待复核的变更没有取到，请稍后重试')
    expect(text(one('.el-empty__description', pane('queue')))).toBe('待生效的变更没有取到，请稍后重试')
    expect(emptyText(table('history'))).toBe('变更记录没有取到，请稍后重试')
    expect(statCards().slice(0, 2).map((c) => c.value)).toEqual(['—', '—项'])
    /* 参数、三次变更记录各提示一次；分品类披露粒度是页面上的一小块，没取到只在那一块里说明 */
    expect(kit.errors).toHaveLength(4)
    expect(all('[data-role="no-perm"]')).toHaveLength(0)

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
    await as(SUPER)
    expect(emptyText(table('grain'))).toBe(WAITING.granularityFailed)
  })

  it('只读（运营）：顶上有只读的说明，能看参数、变更单、公告预览，各处操作的位置写“只读”', async () => {
    /* 先由能操作的人留下一张待生效的、一张撤销待复核的，再换运营来看 */
    await open()
    recordSubmits()
    await approveSeed()
    await switchTab(content(), 'params')
    await submitKPrice()
    const no = submitted().changeNo
    await as(AUDITOR)
    await switchTab(content(), 'pending')
    await click(button('通过', rowOf(table('pending'), no)))
    await click(button('确认通过', box()))
    await applyRevoke(no, '想再等等')
    kit.calls.length = 0

    await as(READER)
    expect(text(one('[data-role="readonly"]'))).toBe('只读 当前操作人 林若彤（运营）对防反推参数只读：能看参数、变更单、公告预览和用例结果，不能提交参数变更、不能复核、不能发起或复核生效前撤销，也不能执行用例。 防反推参数只有安全审计员和超级管理员能改，提交和复核须是其中不同的两个人。')
    const edits = all<HTMLButtonElement>('button', pane('params')).filter((b) => text(b) === '修改')
    expect(edits).toHaveLength(23)
    expect(edits.every((b) => b.disabled)).toBe(true)
    expect(editButton('单元格最小贡献企业数').title).toBe(WAITING.readonly)
    const both = button(BOTH)
    expect(both.disabled).toBe(true)
    expect(both.title).toBe(WAITING.readonly)

    expect(text(one('[data-role="operator"]', pane('pending')))).toBe('当前操作人：林若彤（运营）。提交和复核须是安全审计员、超级管理员里不同的两个人。')
    expect(rows(table('pending'))).toEqual([])
    expect(rows(table('queue')).map((r) => [r[0], r[5].slice(0, 10), r[6]])).toEqual([
      [no, '待生效撤销待复核吴靖', '只读'],
      [P_NO, '待生效', '只读'],
    ])
    expect(all('button', table('queue'))).toHaveLength(0)
    expect(rows(table('history')).length).toBeGreaterThan(0)
    /* 公告预览看得了 */
    await click(button('参数变更公告预览'))
    expect(openTitles()).toEqual(['参数变更公告预览（发给全部下游企业）'])
    expect(writes()).toEqual([])
  })

  it('只读的人看待复核的变更：只有“公告预览”，后面写“只读”', async () => {
    await open(READER)
    await switchTab(content(), 'pending')
    expect(rows(table('pending'))[0][6]).toBe('公告预览只读')
    expect(all('button', table('pending')).map((b) => text(b))).toEqual(['公告预览'])
  })

  it('没有权限：接口一项参数也不给的时候，只有一张“没有权限”的卡片', async () => {
    kit.override = (req) => (req.operationId === 'listParams' ? { revision: 3, items: [] } : req.operationId === 'listParamChanges' ? { items: [] } : undefined)
    await open()
    expect(text(one('[data-role="no-perm"]'))).toBe('周明轩（超级管理员）没有防反推参数的权限防反推参数只有安全审计员和超级管理员能改，“运营”只读，其余角色没有权限。')
    expect(all('.el-tabs', content())).toHaveLength(0)
    expect(all('.stp-content > .grid.c4')).toHaveLength(0)
    expect(button('参数变更公告预览').disabled).toBe(true)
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

  it('待复核、待生效的各自一页一页取完（最多 5 页）', async () => {
    const asked: Record<string, number> = { IN_REVIEW: 0, PENDING_EFFECTIVE: 0 }
    kit.override = (req) => {
      const status = (req.query as { status?: string } | undefined)?.status
      if (req.operationId !== 'listParamChanges' || !status) return undefined
      const n = ++asked[status]
      return kit.passthrough({ ...req, query: { status: 'IN_REVIEW', pageSize: 100 } } as InterceptedRequest).then((d) => ({ items: (d as ParamChangePage).items.map((c) => ({ ...c, changeId: `${c.changeId}-${status}-${n}`, changeNo: `${c.changeNo}-${n}`, status })), nextCursor: `c${n}` }))
    }
    await open()
    expect(asked).toEqual({ IN_REVIEW: 5, PENDING_EFFECTIVE: 5 })
    expect(requested('listParamChanges').filter((c) => c.query.status === 'IN_REVIEW').map((c) => c.query.cursor)).toEqual([undefined, 'c1', 'c2', 'c3', 'c4'])
    expect(requested('listParamChanges').filter((c) => c.query.status === 'PENDING_EFFECTIVE').map((c) => c.query.cursor)).toEqual([undefined, 'c1', 'c2', 'c3', 'c4'])
    expect(rows(table('pending'))).toHaveLength(5)
    expect(rows(table('queue'))).toHaveLength(5)
  })
})
