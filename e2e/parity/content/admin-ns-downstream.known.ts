/* “非钢材下游准入与申报核对”页面内容和原型不一样、但是有意的地方。
 * 比对的时候按这里的顺序一条一条“抹平”（只改浏览器里的画面，不改工程代码也不改原型文件），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。
 *
 * 这个页面和原型的不同主要是五类：
 *   1. 原型演示用的东西不做（“原型展示 N 条示例”“数字为示例”“原型：模拟赵启明复核通过”）；
 *   2. 示例数据不同：mock 的示例数据是后端任务按契约写的，企业、日期、家数和原型不一样；
 *   3. 现在没有接口的数据位：照原型画出来，取值写“—”或者整块说明等什么，按钮灰着；
 *   4. 接口的规则和原型的演示不同（下过结论的申请不能“重新审核”、通知没有通知方式、核对参数要不要复核没定）；
 *   5. 原型没有、后端有的：档位调整的复核、驳回、生效前撤销（须复核的变更撤销只是申请，另一人复核通过才算撤销）。
 *      原型连复核都只是一个演示链接，这些状态和弹窗原型没有画，没有可比的东西，也就没有能“抹平”的差异：
 *      不放进下面的 KNOWN_DIFFERENCES（那里只放量得出来、抹得平的），写在 NOT_MEASURED 里，样子留截图（24 至 33）。 */
import type { Page } from '@playwright/test'
import type { Scope } from './admin-ns-downstream.measure'

export type { Scope }

export interface KnownDifference {
  id: string
  /** 在哪里用：页面本身、某个页签，还是某个弹窗 */
  scopes: Scope[]
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  apply(proto: Page, project: Page): Promise<void>
}

export interface OpenDifference {
  /** 页面，或者弹窗的名字 */
  where: string
  key: string
  prop: string
  note: string
}

/* ---------- 抹平用的几个办法。都只改浏览器里的画面 ---------- */

/** 工程的页面用了带作用域的样式：从原型搬过来的元素要带上同一个作用域标记，样式才和工程自己画的一样 */
const SCOPE_FIX = `
  const scopeAttrs = (el) => {
    for (let p = el; p; p = p.parentElement) {
      const names = p.getAttributeNames().filter((n) => n.startsWith('data-v-'))
      if (names.length) return names
    }
    return []
  }
  const adopt = (dest) => {
    const names = scopeAttrs(dest)
    dest.querySelectorAll('*').forEach((el) => {
      /* 图标里面的图形是图标组件自己画的，不带页面的作用域标记 */
      if (el.closest('svg') && el.tagName.toLowerCase() !== 'svg') return
      names.forEach((n) => el.setAttribute(n, ''))
    })
  }
`

type Picker = string

/** 两边各用同一段代码挑出一组“名字 → 元素”，把原型那边每个元素里面的内容原样搬到工程同名的元素里。
 * pick 是一段函数体，在页面里执行，返回 [名字, 元素][]。whole 为 true 时连元素自己的类名一起搬 */
async function copyFromProto(proto: Page, project: Page, pick: Picker, whole = false): Promise<void> {
  const read = `(() => { const list = (() => { ${pick} })(); return list.map(([k, el]) => [k, el.innerHTML, el.className]) })()`
  const data = (await proto.evaluate(read)) as [string, string, string][]
  await project.evaluate(
    ([src, items, fix, all]) => {
      const list = new Function(src)() as [string, HTMLElement][]
      const adopt = new Function('dest', `${fix}; adopt(dest)`) as (dest: HTMLElement) => void
      const map = new Map(list)
      for (const [k, html, cls] of items) {
        const dest = map.get(k)
        if (!dest) continue
        dest.innerHTML = html
        if (all) dest.className = cls
        adopt(dest)
      }
    },
    [pick, data, SCOPE_FIX, whole] as const,
  )
}

/** 把工程那边的文字搬到原型同名的元素上（工程多写了说明、少了没有接口的半句的地方） */
async function copyTextToProto(proto: Page, project: Page, pick: Picker): Promise<void> {
  const read = `(() => { const list = (() => { ${pick} })(); return list.map(([k, el]) => [k, el.textContent]) })()`
  const data = (await project.evaluate(read)) as [string, string][]
  await proto.evaluate(
    ([src, items]) => {
      const list = new Function(src)() as [string, HTMLElement][]
      const map = new Map(list)
      for (const [k, t] of items) {
        const dest = map.get(k)
        if (dest) dest.textContent = t
      }
    },
    [pick, data] as const,
  )
}

async function removeOn(page: Page, pick: Picker): Promise<void> {
  await page.evaluate(`(() => { const list = (() => { ${pick} })(); list.forEach(([, el]) => el.remove()) })()`)
}

/** 让工程里一个不可点的按钮（或下拉框）看起来和可点的一样 */
async function enable(project: Page, pick: Picker): Promise<void> {
  await project.evaluate(`(() => { const list = (() => { ${pick} })(); list.forEach(([, el]) => {
    el.removeAttribute('disabled'); el.removeAttribute('aria-disabled'); el.classList.remove('is-disabled')
    el.querySelectorAll('[disabled]').forEach((x) => x.removeAttribute('disabled'))
    el.querySelectorAll('.is-disabled').forEach((x) => x.classList.remove('is-disabled'))
  }) })()`)
}

/** 把工程那边元素里面的内容原样搬到原型同名的元素里（原型写的是演示用的话、工程写的是接口给的数的地方） */
async function copyToProto(proto: Page, project: Page, pick: Picker): Promise<void> {
  const read = `(() => { const list = (() => { ${pick} })(); return list.map(([k, el]) => [k, el.innerHTML]) })()`
  const data = (await project.evaluate(read)) as [string, string][]
  await proto.evaluate(
    ([src, items]) => {
      const list = new Function(src)() as [string, HTMLElement][]
      const map = new Map(list)
      for (const [k, html] of items) {
        const dest = map.get(k)
        if (dest) dest.innerHTML = html
      }
    },
    [pick, data] as const,
  )
}

/* ---------- 挑元素的几段代码（在页面里执行） ---------- */

const PAGE_HELPERS = `
  const clean = (s) => (s || '').replace(/\\s+/g, ' ').trim()
  const shown = (el) => !!el && el.getClientRects().length > 0
  const content = document.querySelector('.stp-content')
  const head = document.querySelector('.stp-content .stp-page-head')
  const card = document.querySelector('.stp-content > .card')
  const stats = Array.from(document.querySelectorAll('.stp-content > .grid.c5 > .stat'))
  /* 选中的页签面板里的那几块（工程的“非钢材规模档”外面多套了一层） */
  const tabBlocks = (() => {
    const pane = card ? Array.from(card.querySelectorAll('.el-tab-pane')).find(shown) : null
    if (!pane) return []
    const kids = Array.from(pane.children).filter(shown)
    return kids.length === 1 && kids[0].matches('[data-role=band]') ? Array.from(kids[0].children).filter(shown) : kids
  })()
  const tabBlock = (sel) => tabBlocks.find((el) => el.matches(sel))
  const rowsOf = (tbl) => (tbl ? Array.from(tbl.querySelectorAll('.el-table__body tr.el-table__row')) : [])
  const cellOf = (tr, n) => tr.querySelector('td:nth-child(' + n + ') .cell')
  const overlays = Array.from(document.querySelectorAll('.el-overlay')).filter((o) => getComputedStyle(o).display !== 'none' && o.querySelector('.el-dialog'))
  const dialog = overlays.length ? overlays[overlays.length - 1].querySelector('.el-dialog') : null
  const valueOf = (label) => {
    const l = dialog ? Array.from(dialog.querySelectorAll('.el-descriptions__label')).find((x) => clean(x.textContent) === label) : null
    return l ? l.nextElementSibling : null
  }
  const values = (labels) => labels.map((l) => [l, valueOf(l)]).filter(([, el]) => el);
`
const pick = (body: string): Picker => `${PAGE_HELPERS}\n${body}`

const ALL_TABS: Scope[] = ['page', 'tab-intent', 'tab-mis', 'tab-stat', 'tab-band', 'tab-band-pending']
const BAND: Scope[] = ['tab-band', 'tab-band-pending']

/* 选中的页签里的那张 Element Plus 表 */
const TAB_TABLE = `tabBlock('.el-table')`
const PLAIN_ROWS = `(tabBlock('table.plain-table') ? Array.from(tabBlock('table.plain-table').querySelectorAll('tbody tr')) : [])`

/** 两边的表都只留前 keep 行，表的高度跟着内容走 */
async function keepRows(proto: Page, project: Page, tableExpr: string, keep: number): Promise<void> {
  const trim = `(() => { ${PAGE_HELPERS}
    const tbl = ${tableExpr}
    if (!tbl) return
    tbl.querySelectorAll('.el-table__body tr.el-table__row').forEach((tr, i) => { if (i >= ${keep}) tr.remove() })
    for (const el of [tbl, tbl.querySelector('.el-table__inner-wrapper')]) if (el) el.style.height = 'auto'
  })()`
  await proto.evaluate(trim)
  await project.evaluate(trim)
}

/** 表里第 row 行的几格（从 1 数） */
const cells = (tableExpr: string, row: number, cols: number[]): Picker =>
  pick(`const tr = rowsOf(${tableExpr})[${row - 1}]
    return tr ? ${JSON.stringify(cols)}.map((c) => ['#' + c, cellOf(tr, c)]).filter(([, el]) => el) : []`)

/** 表里每一行的某一格（或者格子里的某个元素） */
const column = (tableExpr: string, col: number, inner = ''): Picker =>
  pick(`return rowsOf(${tableExpr}).map((tr, i) => [String(i), ${inner ? `cellOf(tr, ${col})?.querySelector(${JSON.stringify(inner)})` : `cellOf(tr, ${col})`}]).filter(([, el]) => el)`)

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  /* ---------- 标题区和指标卡（五个页签上面都有） ---------- */
  {
    id: 'add-intent-no-api',
    scopes: ['page'],
    title: '标题区的“登记意向”按钮：原型能点（弹出登记意向的表单），工程灰着不能点',
    reason: '运营手工登记一家意向企业现在没有接口：意向只能由准入申请审核时“登记意向”转入。按钮照原型留着，灰着，鼠标停上去说明等什么。原型的弹窗见“只截图留档的”第 15 张。',
    ref: 'contracts 里 /api/biz/admin/admissions 一组接口（没有新建意向的操作）；OQ-353；第七批规则“页面线不改接口契约”',
    async apply(_proto, project) {
      await enable(project, pick(`return head ? Array.from(head.querySelectorAll('.actions > button')).filter((b) => clean(b.textContent) === '登记意向').map((b) => ['登记意向', b]) : []`))
    },
  },
  {
    id: 'stat-ns-enterprises-no-api',
    scopes: ALL_TABS,
    title: '指标卡“经营非钢材的下游企业”：原型是示例数（1,260 家，只经营非钢材 412、两类都经营 848），工程写“—”',
    reason: '已接入企业里经营非钢材的有多少家，现在没有接口（准入申请的接口只有申请，没有已接入企业按经营大类的统计）。卡片照原型画出来，取值写“—”，鼠标停在名称旁的提示上说明等什么。原型这张卡的脚注数字位数多、折成两行，五张卡跟着高了 28 像素，下面的页签卡片位置也跟着变。',
    ref: 'contracts 里没有这个统计；OQ-354',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const s = stats[0]; return s ? [['数值', s.querySelector('.value')], ['脚注', s.querySelector('.foot')]].filter(([, el]) => el) : []`))
    },
  },
  {
    id: 'stat-backlog-no-api',
    scopes: ALL_TABS,
    title: '指标卡“非钢材待映射积压”：原型是示例数（14.7 万行，“原型展示前 6 个原文品名，共 12.4 万行”），工程写“—”，脚注写“等数据接入以后才有”',
    reason: '待映射积压要等数据接入（M2）有了上传数据才有，现在没有接口。卡片照原型画出来，取值写“—”。原型的脚注是对自己示例数据的说明。',
    ref: 'contracts 里没有这个统计；OQ-354；AGENTS.md“原型里带‘原型’字样的是演示用的”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const s = stats[4]; return s ? [['数值', s.querySelector('.value')], ['脚注', s.querySelector('.foot')]].filter(([, el]) => el) : []`))
    },
  },
  {
    id: 'stat-demo-footnote',
    scopes: ALL_TABS,
    title: '指标卡“待审核的准入申请”的脚注：原型写“原型展示 6 条示例”，工程写“全部申请 6 份”',
    reason: '原型这句话是对自己示例数据的说明。工程在这个位置写接口取到的申请总数。〔自行决定〕',
    ref: 'AGENTS.md“原型里带‘原型’字样的是演示用的”；contracts 里 listAdminAdmissions',
    async apply(proto, project) {
      await copyToProto(proto, project, pick(`const s = stats[1]; return s && s.querySelector('.foot') ? [['脚注', s.querySelector('.foot')]] : []`))
    },
  },
  {
    id: 'stat-card-numbers',
    scopes: ALL_TABS,
    title: '指标卡“待审核的准入申请”“登记意向”上的数和“准入审核”页签上的角标：原型 5 家、3 家（已通知 1）、角标 5，工程 4 家、1 家（已通知 0）、角标 4',
    reason: '数是从接口取到的申请里数出来的，mock 的示例申请（frontend/src/mock/handlers/admission.ts，后端任务按契约写的）和原型的示例不一样：mock 是 4 份待审核、1 份已退回、1 份登记意向。',
    ref: 'frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的数字是示例数据”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`return [['卡2/数值', stats[1]?.querySelector('.value')], ['卡3/数值', stats[2]?.querySelector('.value')], ['卡3/脚注', stats[2]?.querySelector('.foot')],
          ['角标', card ? card.querySelector('.el-tabs__item .el-badge__content') : null]].filter(([, el]) => el)`),
      )
    },
  },

  /* ---------- 准入审核 ---------- */
  {
    id: 'application-no',
    scopes: ['page'],
    title: '申请列表的“申请”一格：原型是申请编号（NA-20261124-006），工程是申请标识（19 位数字），一行放不下折成两行，这一行高 69 像素（原型 58）',
    reason: '接口没有给人看的申请编号，只有申请标识（雪花号）。列宽照原型的 138 像素没有改，19 位数字放不下。要不要出申请编号等后端和业务方定。',
    ref: 'contracts 里 AdmissionListItem（只有 applicationId）；OQ-358',
    async apply(proto, project) {
      await copyFromProto(proto, project, column(TAB_TABLE, 1))
    },
  },
  {
    id: 'admission-view-not-rereview',
    scopes: ['page'],
    title: '申请列表的操作：不是待审核的申请，原型是“重新审核”，工程是“查看”',
    reason: '接口的状态机不让改已经下过的结论：已通过、已退回、已登记意向的申请运营不能再审（退回、登记意向以后由企业重新提交，才回到待审核）；暂缓的可以“放回待审核”（另有按钮，见“只截图留档的”第 21、22 张）。所以这里只能看。',
    ref: 'contracts 里 reviewAdminAdmission 的说明（申请不在待审核报 3641）、reopenAdminAdmission；PRD 04 的 SM-03；OQ-356',
    async apply(proto, project) {
      await copyToProto(proto, project, pick(`const tr = rowsOf(${TAB_TABLE})[5]; const b = tr ? cellOf(tr, 8).querySelector('button') : null; return b ? [['按钮', b]] : []`))
    },
  },
  {
    id: 'admission-sample-rows',
    scopes: ['page'],
    title: '申请列表的行：两边都是 6 份示例申请，企业、所在地、申报的大类、规模档、状态都不一样；mock 的申请没有所在地（写“—”）和规模档（空着）',
    reason: 'mock 的申请是后端任务按契约写的（frontend/src/mock/handlers/admission.ts），和原型的示例对不上，其中没有填所在地和规模档。两边第一行都是一份待审核、认证已通过、协议已签的申请，结构一样：抹平的办法是两边只留第一行，再把原型这一行里的示例内容（企业、大类、规模档）搬到工程上；企业认证、授权协议、状态、操作四格不搬，照样比。别的状态的行看截图和页面测试。',
    ref: 'frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的企业名、数字、日期是示例数据”；frontend/tests/views/ns-downstream.test.ts',
    async apply(proto, project) {
      await keepRows(proto, project, TAB_TABLE, 1)
      await copyFromProto(proto, project, cells(TAB_TABLE, 1, [2, 3, 4]))
    },
  },

  /* ---------- 意向登记 ---------- */
  {
    id: 'intent-source-line',
    scopes: ['tab-intent'],
    title: '意向列表的“来源”一格：原型是“准入申请转入”“厂家邀请”“自行登记”几种，工程都是“准入申请转入”，下面多一行小字“企业来源：自行登记”',
    reason: '接口里的意向只有一种来路：准入申请审核时登记意向（没有运营手工登记、企业自行登记意向的接口）。申请上带的是企业的入驻来源（厂家带动、自主注册……），不是意向的来源，另写一行小字。〔自行决定〕',
    ref: 'contracts 里 AdmissionListItem.source 的说明；OQ-353、OQ-355',
    async apply(_proto, project) {
      await removeOn(project, column(TAB_TABLE, 3, 'div.small'))
    },
  },
  {
    id: 'intent-contact-phone',
    scopes: ['tab-intent'],
    title: '意向列表的“联系人”一格：原型是姓名加打了码的手机号（郑经理 138****2207），工程只有姓名',
    reason: '接口只给申请提交人的姓名（contactName），没有手机号。',
    ref: 'contracts 里 AdmissionListItem.contactName；OQ-355',
    async apply(proto, project) {
      await copyFromProto(proto, project, cells(TAB_TABLE, 1, [5]))
    },
  },
  {
    id: 'intent-sample-rows',
    scopes: ['tab-intent'],
    title: '意向列表的行：原型 4 家示例（3 家等待、1 家已通知），mock 1 家（等待）；企业、所在地、登记日期不一样',
    reason: 'mock 的示例申请里只有一份登记了意向（frontend/src/mock/handlers/admission.ts），没有所在地。两边第一行都是一家等待受理范围扩大的企业，结构一样：抹平的办法是去掉原型后三行，把原型第一行的企业、登记日期搬到工程上；经营的货物、来源、状态、操作四格照样比。已通知的行看页面测试。',
    ref: 'frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的企业名、日期是示例数据”；frontend/tests/views/ns-downstream.test.ts“通知以后”',
    async apply(proto, project) {
      await keepRows(proto, project, TAB_TABLE, 1)
      await copyFromProto(proto, project, cells(TAB_TABLE, 1, [1, 4]))
    },
  },
  {
    id: 'intent-rank-sample',
    scopes: ['tab-intent'],
    title: '“意向里出现最多的货物”：原型 5 行（水泥 52 家……），工程 1 行（电线电缆 1 家）',
    reason: '原型的家数是在示例意向上加了一组写死的底数（水泥 52、五金工具 44……）算出来的演示数。工程按接口取到的、还在等的意向数出来；mock 里只有一家。抹平的办法是去掉原型后四行，把原型第一行的货物和家数搬到工程上。',
    ref: 'docs/prototype/admin/ns-downstream.html 的 goodsRank（base 那一组数）；AGENTS.md“原型里的数字是示例数据”',
    async apply(proto, project) {
      const n = (await project.evaluate(`(() => { ${PAGE_HELPERS}; return ${PLAIN_ROWS}.length })()`)) as number
      await proto.evaluate(`(() => { ${PAGE_HELPERS}; ${PLAIN_ROWS}.forEach((tr, i) => { if (i >= ${n}) tr.remove() }) })()`)
      await copyFromProto(proto, project, pick(`const tr = ${PLAIN_ROWS}[0]; return tr ? [['货物', tr.children[0]], ['家数', tr.children[1]]] : []`))
    },
  },

  /* ---------- 申报核对 ---------- */
  {
    id: 'check-edit-blocked',
    scopes: ['tab-mis'],
    title: '说明框里的“调整核对参数”：原型是能点的链接（弹出调整的表单，提交复核），工程是灰字，不能点',
    reason: '原型写“调整须另一人复核”；后端现在把这两个参数（连续月数、占比下限）登记成不须复核，提交就生效。要不要复核是业务问题，没有定以前取最保守的做法：不让从这里提交，灰着，鼠标停上去说明原因。接口改成须复核以后，页面照原型弹出表单、提交复核（页面测试里走过这条路）。原型的弹窗见“只截图留档的”第 16 张。',
    ref: 'contracts 里 listParams 返回的 reviewRequired；后端 sdp-common 的 PlatformParams 里 OTHER_DECLARATION_CHECK_MONTHS、OTHER_DECLARATION_CHECK_SHARE_PERCENT 的登记（没有写 reviewRequired）；OQ-352；frontend/tests/views/ns-downstream.tabs.test.ts“调整核对参数”',
    async apply(_proto, project) {
      await project.evaluate(`(() => { ${PAGE_HELPERS}
        const tip = tabBlock('.tip-box')
        const off = tip ? tip.querySelector('span[data-role=edit-check]') : null
        if (!off) return
        const a = document.createElement('a')
        a.setAttribute('href', 'javascript:;')
        a.textContent = off.textContent
        off.getAttributeNames().filter((n) => n.startsWith('data-v-')).forEach((n) => a.setAttribute(n, ''))
        off.replaceWith(a)
      })()`)
    },
  },
  {
    id: 'check-city-name',
    scopes: ['tab-mis'],
    title: '核对列表里企业名称下面的所在地：原型是“江苏 · 苏州”，工程是“苏州市”',
    reason: '接口只给所在城市的名称（cityName），没有省。',
    ref: 'contracts 里 ListingCheck.cityName；OQ-358',
    async apply(proto, project) {
      await copyFromProto(proto, project, column(TAB_TABLE, 1, '.ent-name > span'))
    },
  },
  {
    id: 'check-ns-colour',
    scopes: ['tab-mis'],
    title: '核对列表“申报的经营大类”里的非钢材大类（配套辅材）：原型是绿色的标签，工程是蓝色的（和钢材的一样）',
    reason: '核对结果的接口只给大类的编码、名称和“有没有数据”，没有给这个大类是不是钢材，页面分不出来，不猜。申报了没有数据的大类标红，两边一样。',
    ref: 'contracts 里 ListingCheckCategory（categoryCode、name、noData）；OQ-359',
    async apply(proto, project) {
      await copyFromProto(proto, project, column(TAB_TABLE, 2))
    },
  },
  {
    id: 'check-mismatch-text',
    scopes: ['tab-mis', 'dialog-remind', 'dialog-explain'],
    title: '“不符的地方”的写法：原型是示例的句子（“连续 4 个月上传了没有申报的‘配套辅材’（钢筋连接套筒）”“原来只申报……，上传里有……”），工程按接口的字段拼（“连续 3 个月上传了没有申报的‘配套辅材’”），已更正的那一家写“—”',
    reason: '接口给的是：看的是连续几个月、哪些大类上传了没有申报、哪些申报了没有数据；没有品名（括号里的“钢筋连接套筒”），也没有“原来申报的是什么”。月数用的是接口给的这一家自己的月数，mock 的四家都是 3 个月。已更正的企业现在已经对得上，接口里没有不符的大类，写“—”，更正的经过在状态下面的说明里。',
    ref: 'contracts 里 ListingCheck（months、declared[].noData、distribution[].declared、note）；OQ-359；frontend/tests/views/ns-downstream.units.test.ts“不符的地方”',
    async apply(proto, project) {
      await copyFromProto(proto, project, column(TAB_TABLE, 4))
      await copyFromProto(proto, project, pick(`return values(['不符的地方'])`))
    },
  },

  /* ---------- 按大类统计 ---------- */
  {
    id: 'stat-demo-mark',
    scopes: ['tab-stat'],
    title: '表上面那句话最后的“数字为示例。”：工程没有',
    reason: '这半句是原型对自己示例数据的说明。',
    ref: 'AGENTS.md“原型里的数字是示例数据”',
    async apply(proto, project) {
      await copyTextToProto(proto, project, pick(`const top = tabBlock('div.small.muted'); return top ? [['说明', top]] : []`))
    },
  },
  {
    id: 'stat-tab-no-api',
    scopes: ['tab-stat'],
    title: '“按大类统计”整个页签：原型是 9 个大类的示例数（申报企业、在传企业、待映射积压）和 6 个待映射的原文品名（可以“排入字典建设”），工程两张表都只有表头，表里说明等什么',
    reason: '各大类的申报企业数、在传企业数、待映射积压和待映射的原文品名，都要等数据接入（M2）有了上传数据才有，现在没有接口；“排入字典建设”也没有接口。两张表的表头照原型画出来，表里写明等什么，不编数。抹平的办法是把原型两张表的行去掉，工程的说明也去掉，比表头和上下的文字。原型的“排入字典建设”弹窗见“只截图留档的”第 17 张。',
    ref: 'contracts 里没有这些统计；docs/dev/tasks/M1.md 的 T-M1-20；OQ-354',
    async apply(proto, project) {
      const strip = `(() => { ${PAGE_HELPERS}
        ${PLAIN_ROWS}.forEach((tr) => tr.remove())
        const tbl = ${TAB_TABLE}
        if (!tbl) return
        rowsOf(tbl).forEach((tr) => tr.remove())
        tbl.querySelectorAll('.el-table__empty-block').forEach((el) => el.remove())
        for (const el of [tbl, tbl.querySelector('.el-table__inner-wrapper'), tbl.querySelector('.el-table__body-wrapper'), tbl.querySelector('.el-scrollbar__view')]) if (el) el.style.height = 'auto'
        tbl.querySelectorAll('.el-table__body').forEach((el) => { el.style.height = '0px' })
      })()`
      await proto.evaluate(strip)
      await project.evaluate(strip)
    },
  },

  /* ---------- 非钢材规模档 ---------- */
  {
    id: 'band-count-no-api',
    scopes: BAND,
    title: '四档下面的“申报企业 486 家（39%）”：工程写“申报企业 — 家”',
    reason: '每一档有多少家企业申报，现在没有接口。位置照原型留着，取值写“—”，鼠标停上去说明等什么。',
    ref: 'contracts 里没有这个统计；OQ-354',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const row = tabBlock('.band-row'); return row ? Array.from(row.querySelectorAll('.box > em')).map((el, i) => [String(i), el]) : []`))
    },
  },
  {
    id: 'band-demo-approve',
    scopes: ['tab-band-pending'],
    title: '待复核的调整后面：原型有一个“原型：模拟赵启明复核通过”的链接，工程没有',
    reason: '这个链接是原型演示用的（自己写着“原型：模拟……”）。工程里复核由另一个登录的人做：提交人自己只看到“撤回”，别人看到“复核通过”“驳回”（见“只截图留档的”第 24 至 26 张）。链接后面那个全角空格是它和“撤回”之间的分隔，一起去掉。',
    ref: 'AGENTS.md“原型里带‘原型’字样的是演示用的”；contracts 里 ParamChange 的 canApprove、canWithdraw',
    async apply(proto) {
      await proto.evaluate(`(() => { ${PAGE_HELPERS}
        const tip = tabBlocks.find((el) => el.matches('.tip-box.orange'))
        const demo = tip ? Array.from(tip.querySelectorAll('a')).find((a) => a.textContent.includes('原型')) : null
        if (!demo) return
        const sep = demo.nextSibling
        if (sep && sep.nodeType === 3) sep.textContent = ' '
        const before = demo.previousSibling
        demo.remove()
        if (before && before.nodeType === 3 && sep && sep.nodeType === 3) { before.textContent = before.textContent + sep.textContent; sep.remove() }
      })()`)
    },
  },
  {
    id: 'band-label-format',
    scopes: ['tab-band-pending'],
    title: '待复核的调整里第 3 档的写法：原型“1000 万–5000 万元”，工程“1000–5000 万元”',
    reason: '档位的写法按后端的规则（NonSteelBand.label：两头都不到 1 亿元时只在后面写一次“万元”），和接口返回的写法、上游名录里的筛选项一致。原型自己的写法前后不一样：第 2 档“300–1000 万元”，第 3 档“1000 万–5000 万元”。用原型现行的分界值（500、2000、10000）时两边一字不差（见“非钢材规模档”页签的比对）。〔自行决定〕',
    ref: '后端 sdp-enterprise 的 NonSteelBand.label；frontend/tests/views/ns-downstream.units.test.ts“一档的写法和后端 NonSteelBand.label 的六个例子一样”',
    async apply(proto) {
      await proto.evaluate(`(() => { ${PAGE_HELPERS}
        const tip = tabBlocks.find((el) => el.matches('.tip-box.orange'))
        if (!tip) return
        for (const n of Array.from(tip.childNodes)) if (n.nodeType === 3) n.textContent = n.textContent.replace('1000 万–5000 万元', '1000–5000 万元')
      })()`)
    },
  },
  {
    id: 'band-edit-blocked-inflight',
    scopes: ['tab-band-pending'],
    title: '有一条待复核的调整时，“调整档位”按钮：原型还能点，工程灰着',
    reason: '后端规定同一个对象同时只能有一条在途的变更（再提交报 3531）。所以有在途的调整时按钮灰着，鼠标停上去说明“已有一条在途的调整，处理完才能再提交”。原型里再提交一次会把前一条直接盖掉。',
    ref: 'contracts 里 submitParamChange 的 409（3531 已有在途的变更）；ParamObject.inFlight',
    async apply(_proto, project) {
      await enable(project, pick(`const top = tabBlock('.row.between'); return top ? Array.from(top.querySelectorAll('button')).map((b) => ['调整档位', b]) : []`))
    },
  },

  /* ---------- 弹窗 ---------- */
  {
    id: 'review-sample',
    scopes: ['dialog-review'],
    title: '准入审核弹窗里的企业：原型是“无锡恒固紧固件销售有限公司”（只经营非钢材，配套辅材，规模档“非钢材 500–2000 万元”），工程是“潍坊兴盛金属材料有限公司”（钢材和非钢材都经营，建筑钢材、配套辅材，规模档“—”）',
    reason: '两边各自示例里第一份待审核的申请，企业不一样；mock 的申请没有填规模档。属性表的列宽跟着内容变。抹平的办法是把原型的标题和这三项取值搬到工程上；结论、说明、提示、按钮照样比。',
    ref: 'frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的企业名是示例数据”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return dialog ? [['标题', dialog.querySelector('.el-dialog__title')]].concat(values(['类型', '申报的经营大类', '规模档'])) : []`))
    },
  },
  {
    id: 'notify-one-no-fields',
    scopes: ['dialog-notify-one'],
    title: '“通知企业可以接入”弹窗：原型有两项要填（“已开放受理的”多选、“通知方式”多选），工程没有表单；“已开放受理的”是属性表里的一行（后端算出来的），提示多一句“通知经通知中心发给企业，这里不选通知方式。”',
    reason: '接口不带参数：它申报的大类里哪些已经在受理范围内由后端判断（都不在的报 3650，通知发不出去），不由运营选；通知走通知中心，按事件配置的渠道发，接口没有通知方式。所以这两项不让填，把后端的判断结果写在属性表里。抹平的办法是去掉原型的两项、去掉工程属性表里多的一行，提示用工程的文字。',
    ref: 'contracts 里 notifyAdminAdmissionScopeOpened（没有请求体，3650）；OQ-355',
    async apply(proto, project) {
      await removeOn(proto, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-form > .el-form-item')).map((el, i) => [String(i), el]) : []`))
      await removeOn(project, pick(`const v = valueOf('已开放受理的'); return v ? [['行', v.closest('tr')]] : []`))
      await copyTextToProto(proto, project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-dialog__body .tip-box')).map((el, i) => [String(i), el]) : []`))
    },
  },
  {
    id: 'notify-one-sample',
    scopes: ['dialog-notify-one'],
    title: '“通知企业可以接入”弹窗里的企业和登记日期：两边各自示例里的第一家意向企业',
    reason: '示例数据不同（原型：宁波海曙电缆销售有限公司，2026-11-19；mock：邯郸盛达钢铁贸易有限公司，2026-11-24）。属性表的列宽跟着内容变。',
    ref: 'frontend/src/mock/handlers/admission.ts；AGENTS.md“原型里的企业名、日期是示例数据”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return values(['企业', '登记日期'])`))
    },
  },
  {
    id: 'notify-batch-no-channel',
    scopes: ['dialog-notify-batch'],
    title: '“受理范围扩大后批量通知”弹窗：原型有“通知方式”（短信、邮件），工程没有，多一段提示“只能选已经在受理范围内的大类，还没有开放的后端会拒绝。通知经通知中心发给企业，这里不选通知方式。”',
    reason: '接口只收大类的编码：通知走通知中心，按事件配置的渠道发，没有通知方式；选的大类还不在受理范围内的后端拒绝（3650），所以加一段提示。',
    ref: 'contracts 里 notifyAdminAdmissionScopeOpenedByCategories（categoryCodes，3650）；OQ-355',
    async apply(proto, project) {
      await removeOn(proto, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-form > .el-form-item')).slice(1).map((el, i) => [String(i), el]) : []`))
      await removeOn(project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-dialog__body .tip-box')).map((el, i) => [String(i), el]) : []`))
    },
  },
]

/* 全部抹平以后还剩下的、现在解释不了的差异。每一条都要写明是什么、打算怎么办 */
export const OPEN_DIFFERENCES: OpenDifference[] = []

/* 量不出来、或者没有放进比对的不同，写在清单里备查 */
export const NOT_MEASURED: { title: string; ref: string }[] = [
  { title: '原型的三个弹窗工程没有：“登记意向”（没有接口，按钮灰着）、“调整申报核对的参数”（要不要复核没定，入口灰着）、“排入非钢材品名字典建设”（没有接口）。原型的样子留了截图（15、16、17），没有可比的。', ref: 'OQ-352、OQ-353、OQ-354' },
  { title: '准入审核弹窗只逐项比了“认证通过、协议已签、大类都在受理范围内的贸易企业”这一种。部分不受理（上面多一句说明）、全部不受理（结论是“登记意向（暂不接入）”“退回补充”）、加工企业（“暂缓（待业务方确认）”“退回补充”）、认证没过或协议没签（只能“退回补充”）这几种的文字和原型一样，结论有哪几项听接口的（allowedConclusions），没有逐项比，看截图 18 至 20 和页面测试。', ref: 'frontend/tests/views/ns-downstream.test.ts“审核弹窗”一组；contracts 里 AdmissionDetail.allowedConclusions、approveBlockers' },
  { title: '工程多出来的弹窗和状态原型没有画：暂缓的申请“放回待审核”（要写依据）、不是待审核的申请“查看”（只读，写明结论、要补充什么）、档位调整的“复核通过”“驳回”（公共的操作弹窗）。看截图 21 至 26 和页面测试。〔自行决定〕', ref: 'contracts 里 reopenAdminAdmission、approveParamChange、rejectParamChange；frontend/tests/views/ns-downstream.tabs.test.ts' },
  { title: '原型没有、后端有的：档位调整生效前撤销要另一人复核。调整复核通过以后“待生效”，后面是“申请撤销”（弹窗“申请生效前撤销”，原因必填，写明“另一人复核通过才算撤销，复核以前仍按原定时间生效”）；申请以后是“撤销待复核”，那句话后面写明谁申请的、“等另一人复核；复核以前仍按原定时间生效”，申请人自己没有操作，别人（接口给的 canReviewCancel）看到“复核通过撤销”“驳回撤销”（两个弹窗，驳回意见必填）；驳回以后回到“待生效”，写明撤销申请被谁驳回、仍按原定时间生效，可以再申请；撤销待复核期间“调整档位”灰着。不须复核的变更（现在是申报核对的两个阈值）还是一个人“生效前撤销”。原型连复核都只是演示链接，这些都没有画，没有可比的；样子是照这一页“复核通过”“驳回变更”定的。看截图 27 至 33 和页面测试。〔自行决定〕', ref: 'backend/README.md“参数中心与双人复核”；contracts 里 cancelParamChange、approveParamChangeCancel、rejectParamChangeCancel、ParamChange 的 canReviewCancel 和 cancel 开头的几个字段；frontend/tests/views/ns-downstream.tabs.test.ts；e2e/tests/ns-downstream.spec.ts' },
  { title: '申请列表、意向列表只逐格比了第一行；核对列表四行都比了。申请的所在地：原型写“江苏 · 无锡”，工程按行政区划代码查行政区划的全称（真实环境里是“江苏省 · 苏州市”，省的写法比原型多一个“省”字）；mock 的申请没有所在地，比对里看不到这一处，页面测试里有。规模档：接口给的是档位编码，钢材的档位页面写成文字，非钢材的档位现在没有名称的接口，原样显示编码；mock 的申请没有规模档，比对里看不到，页面测试里有。', ref: 'frontend/tests/views/ns-downstream.test.ts“所在地写行政区划的名称”；OQ-357、OQ-358' },
  { title: '意向列表“已通知”的行：原型下面的小字是“2026-11-18 ‘配套辅材’开放受理后通知，已提交准入申请”，工程是“2026-11-24 通知可以接入，等企业重新提交”（接口只有最近一次通知的时间，没有通知的是哪些大类）。mock 的示例里没有已通知的行，没有比，页面测试里有。', ref: 'contracts 里 AdmissionListItem.scopeNoticedAt；frontend/tests/views/ns-downstream.test.ts' },
  { title: '申报核对的说明框里参数有在途调整时后面的那句话（原型：“待复核：连续 4 个月、占比不低于 10%（提交人 林若彤）”；工程：两个参数各一句，带“撤回”或“复核通过”“驳回”）。入口现在灰着，走不到，没有比；页面测试里用“接口说须复核”的 mock 走过。', ref: 'frontend/tests/views/ns-downstream.tabs.test.ts“调整核对参数（接口说须复核时）”' },
  { title: '档位调整记录：两边都是一行（NSB-2026.11，林若彤 / 赵启明），逐格比过，一样。工程的记录来自参数中心的生效版本，编号是后端发的（NSB-年月日-序号），mock 里特意写成和原型一样的编号。', ref: 'frontend/src/mock/handlers/ns-downstream.ts 的 PROTO_BAND' },
  { title: '鼠标停在“—”、灰着的按钮和链接上出来的说明（等哪个接口）、各种操作成功和失败的提示条、加载中和取不到的样子、只读角色的样子，没有放进比对。', ref: 'frontend/tests/views/ns-downstream*.test.ts；e2e/tests/ns-downstream.spec.ts' },
]
