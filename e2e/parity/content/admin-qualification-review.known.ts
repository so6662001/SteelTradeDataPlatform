/* “厂家资格审核”页面内容和原型不一样的地方，一条一条登记在这里。办法和“企业管理”一样（admin-enterprises.known.ts）：
 * 先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”（只改浏览器里的画面），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。
 *
 * 这个页面和原型的不同主要是四类：
 *   1. 原型演示用的东西不做（“当前操作人”的切换、“原型展示 N 项示例”“示例数据”“示例”几个标记、“查看”只标记不打开的说明）；
 *   2. 示例数据不同：mock 的示例数据是后端任务按契约写的，企业、申请、日期、个数和原型不一样；
 *   3. 现在没有接口的数据位：照原型画出来，取值写“—”，旁边说明等什么（“等接口”）；
 *   4. 接口的规则和原型的演示不同（结论多“要求补充”“驳回”、资格列表按范围分页、材料的组名、品牌主数据的说法）。 */
import type { Page } from '@playwright/test'
import type { Scope } from './admin-qualification-review.measure'

export type { Scope }

export interface KnownDifference {
  id: string
  /** 在哪里用：页面本身、某个页签、抽屉，还是某个弹窗 */
  scopes: Scope[]
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  apply(proto: Page, project: Page): Promise<void>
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


/* ---------- 挑元素的几段代码（在页面里执行） ---------- */

const PAGE_HELPERS = `
  const clean = (s) => (s || '').replace(/\\s+/g, ' ').trim()
  const shown = (el) => !!el && el.getClientRects().length > 0
  const content = document.querySelector('.stp-content')
  const cards = Array.from(document.querySelectorAll('.stp-content > .card'))
  const card = cards[0]
  const records = cards[1]
  const stats = Array.from(document.querySelectorAll('.stp-content > .grid.c5 > .stat'))
  /* 页签栏下面的那几块：原型直接放在卡片里，工程放在选中的页签面板里 */
  const tabBlocks = (() => {
    if (!card) return []
    const direct = Array.from(card.children).filter((el) => !el.classList.contains('el-tabs') && shown(el))
    if (direct.length) return direct
    const pane = Array.from(card.querySelectorAll('.el-tab-pane')).find(shown)
    const root = pane && pane.firstElementChild
    return root ? Array.from(root.children).filter(shown) : []
  })()
  const tabBlock = (sel) => tabBlocks.find((el) => el.matches(sel))
  const overlays = Array.from(document.querySelectorAll('.el-overlay')).filter((o) => getComputedStyle(o).display !== 'none' && o.querySelector('.el-dialog'))
  const dialog = overlays.length ? overlays[overlays.length - 1].querySelector('.el-dialog') : null
  const cols = dialog ? Array.from(dialog.querySelectorAll('.rv > div')) : []
  const valueOf = (root, label) => {
    const l = root ? Array.from(root.querySelectorAll('.el-descriptions__label')).find((x) => clean(x.textContent) === label) : null
    return l ? l.nextElementSibling : null
  }
  const values = (root, labels) => labels.map((l) => [l, valueOf(root, l)]).filter(([, el]) => el)
  const own = (el) => clean(Array.from(el.childNodes).filter((n) => n.nodeType === 3).map((n) => n.textContent).join(' '))
  const section = (name) => dialog ? Array.from(dialog.querySelectorAll('.rv .sec-title')).find((s) => own(s) === name) : null
  /* 小节标题后面、下一个小节标题以前的那些元素 */
  const sectionBody = (name) => {
    const out = []
    for (let el = section(name)?.nextElementSibling; el && !el.classList.contains('sec-title'); el = el.nextElementSibling) out.push(el)
    return out
  }
`
const pick = (body: string): Picker => `${PAGE_HELPERS}\n${body}`

const ALL_TABS: Scope[] = ['page', 'tab-exp', 'tab-stat', 'tab-cfg']
const REVIEW: Scope[] = ['dialog-review', 'dialog-second']

/* 选中的页签里的那张 Element Plus 表（资格申请、资格列表） */
const TAB_TABLE = `tabBlock('.el-table')`
const RECORDS_TABLE = `(records ? records.querySelector('.el-table') : null)`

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
  pick(`const tr = ${tableExpr} ? ${tableExpr}.querySelectorAll('.el-table__body tr.el-table__row')[${row - 1}] : null
    return tr ? ${JSON.stringify(cols)}.map((c) => ['#' + c, tr.querySelector('td:nth-child(' + c + ') .cell')]).filter(([, el]) => el) : []`)

/** 审核弹窗里一个小节下面那张普通的表（逐个大类核实、关联品牌）的行 */
const CAT_ROWS = `(dialog ? Array.from(dialog.querySelectorAll('table.cat-rv tbody tr')) : [])`
const BRAND_ROWS = `(dialog ? Array.from(dialog.querySelectorAll('.el-form table.plain-table tbody tr')) : [])`

/** 原型的表里比工程多出来的行去掉 */
async function trimProtoRows(proto: Page, project: Page, rowsExpr: string): Promise<void> {
  const n = (await project.evaluate(`(() => { ${PAGE_HELPERS}; return ${rowsExpr}.length })()`)) as number
  await proto.evaluate(`(() => { ${PAGE_HELPERS}; ${rowsExpr}.forEach((tr, i) => { if (i >= ${n}) tr.remove() }) })()`)
}

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  /* ---------- 四个页签都有的 ---------- */
  {
    id: 'demo-operator',
    scopes: ALL_TABS,
    title: '标题区的“当前操作人”：原型有一组切换操作人的按钮，工程没有',
    reason: '原型自己写着“原型演示用：切换操作人，体验初审和复核须由两人完成”。工程里操作人就是登录的人，初审、复核是不是同一个人由后端判断。去掉以后标题下面那句说明的宽度两边一样。',
    ref: 'docs/prototype/admin/qualification-review.html 第 37–40 行的提示语；RULES-BATCH7“演示用的按钮不做”',
    async apply(proto) {
      await removeOn(proto, pick(`return Array.from(document.querySelectorAll('.stp-page-head .who-bar')).map((el) => ['当前操作人', el])`))
    },
  },
  {
    id: 'stat-card-numbers',
    scopes: ALL_TABS,
    title: '五张指标卡上的数：原型是示例数（4 项、等待 5 小时、512 家、钢材 468……、86.8%、45 小时），工程是 mock 接口给的数（3 项、24 小时、3 家、50.0%、7.5 小时）',
    reason: '数是总览接口算的，mock 的示例数据和原型不一样。原型第四张卡的脚注数字位数多，折成两行，五张卡跟着高了 28 像素，下面的区块位置也跟着变。抹平的办法是把原型的数值和脚注搬到工程的卡片上，卡片的名称、单位、图标、样式照样比。',
    ref: 'contracts 里 getAdminQualificationOverview；frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的数字是示例数据”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return stats.flatMap((s, i) => [[i + '/数值', s.querySelector('.value')], [i + '/脚注', s.querySelector('.foot')]]).filter(([, el]) => el)`))
    },
  },
  {
    id: 'badge-count',
    scopes: ALL_TABS,
    title: '“资格申请”页签上的角标：原型 5，工程 4',
    reason: '角标是待初审加待复核的个数，两边的示例数据不一样（原型 4 + 1，mock 3 + 1）。',
    ref: 'frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的数字是示例数据”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return Array.from(card.querySelectorAll('.el-tabs__item .el-badge__content')).map((el) => ['角标', el])`))
    },
  },

  /* ---------- 资格申请 ---------- */
  {
    id: 'demo-sample-count',
    scopes: ['page'],
    title: '筛选栏右边的小字“原型展示 7 项示例”：工程没有',
    reason: '这句话是原型对自己示例数据的说明。',
    ref: 'AGENTS.md“原型里带‘原型’字样的是演示用的”',
    async apply(proto) {
      await removeOn(proto, pick(`const bar = tabBlock('.filter-bar'); return bar ? Array.from(bar.querySelectorAll(':scope > span.small')).map((el) => ['小字', el]) : []`))
    },
  },
  {
    id: 'queue-sample-rows',
    scopes: ['page'],
    title: '资格申请列表的行：原型 7 份示例申请，mock 10 份，企业、品类、提交时间、系统提示、状态都不一样',
    reason: 'mock 的申请是后端任务按契约写的（frontend/src/mock/handlers/qualification.ts），和原型的示例对不上。两边第一行都是一份待初审的首次申请，结构一样：抹平的办法是两边只留第一行，再把原型这一行里的示例内容（企业和编号、品类、品牌、提交时间）搬到工程上；系统提示、状态、操作三格不搬，照样比。别的状态的行看截图和页面测试。',
    ref: 'AGENTS.md“原型里的企业名、数字、日期是示例数据”；T-M1-17 汇报“验证”',
    async apply(proto, project) {
      await keepRows(proto, project, TAB_TABLE, 1)
      await copyFromProto(proto, project, cells(TAB_TABLE, 1, [1, 2, 3, 4]))
    },
  },
  {
    id: 'records-keyset',
    scopes: ['page'],
    title: '操作记录下面：工程多一行“加载更多”',
    reason: '操作记录的接口按游标翻页，每次取 20 条，还有更多的时候下面出“加载更多”；原型只有 5 条示例，全部列出。',
    ref: 'contracts 里 listAdminQualificationRecords 的 cursor、pageSize 和返回的 nextCursor；docs/dev/03 分页约定',
    async apply(_proto, project) {
      await removeOn(project, pick(`return records ? Array.from(records.querySelectorAll('.more-row')).map((el) => ['加载更多', el]) : []`))
    },
  },
  {
    id: 'records-sample-rows',
    scopes: ['page'],
    title: '操作记录的行：原型 5 条示例，mock 第一页 20 条，时间、操作人、对象、操作与依据都不一样；“对象”一格原型写“企业 · 首次申请”，工程写“企业 · 资格申请”',
    reason: '记录是 mock 自己的示例。“对象”后半句：记录的接口只给对象的种类（申请、资格状态、到期复核），分不出是首次申请还是资格变更，写“资格申请”。抹平的办法是两边只留第一行，把原型这一行的内容搬到工程上；列宽、表头、行的样式照样比。',
    ref: 'contracts 里 QualificationRecord 的字段；AGENTS.md“原型里的企业名、日期是示例数据”',
    async apply(proto, project) {
      await keepRows(proto, project, RECORDS_TABLE, 1)
      await copyFromProto(proto, project, cells(RECORDS_TABLE, 1, [1, 2, 3, 4]))
    },
  },

  /* ---------- 到期复核与资格状态 ---------- */
  {
    id: 'expiry-scope-row',
    scopes: ['tab-exp'],
    title: '说明条下面：工程多一行范围的单选（快到期、全部有效、已暂停、已到期、已撤销）',
    reason: '原型把 5 家示例（快到期的、复核中的、已暂停的）列在一张表里。资格列表的接口按范围分页取，一次只能取一个范围，所以加了这一行来选；默认是“快到期”，和指标卡“60 天内到期”是同一批。〔自行决定〕',
    ref: 'contracts 里 listAdminQualifications 的 scope 参数；T-M1-17 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await removeOn(project, pick(`return Array.from((tabBlock('.filter-bar') ? [tabBlock('.filter-bar')] : [])).map((el) => ['范围', el])`))
    },
  },
  {
    id: 'expiry-paid-no-api',
    scopes: ['tab-exp'],
    title: '厂家名称下面的小字：原型写“付费中 · 在订名额 120 个”或“未付费”，工程写“付费与在订名额 —”',
    reason: '是否付费、在订名额现在没有接口（等 M3 的订单与名额）。位置照原型留着，取值写“—”，鼠标停上去说明等什么。',
    ref: 'contracts 里 AdminQualificationListItem 的字段；T-M1-17 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const tbl = ${TAB_TABLE}; return tbl ? Array.from(tbl.querySelectorAll('.el-table__body tr.el-table__row')).map((tr, i) => [String(i), tr.querySelector('td:nth-child(1) .cell > div.small')]).filter(([, el]) => el) : []`))
    },
  },
  {
    id: 'expiry-sample-rows',
    scopes: ['tab-exp'],
    title: '资格列表的行：原型 5 家示例，mock 的“快到期”范围里 1 家；厂家、资格品类、有效期不一样（原型第一行还有 15 天，红字；mock 还有 35 天，橙字）',
    reason: 'mock 的资格是后端任务按契约写的示例。两边第一行都是一家有效、没有异常信号的厂家，结构一样：抹平的办法是去掉原型后四行，把原型第一行的厂家、品类、有效期搬到工程上；复核信号、资格状态、操作三格照样比。剩余天数 30 天以内红字、以外橙字，两边规则一样（页面测试里有）。复核中、已暂停、撤销待确认的行看截图和页面测试。',
    ref: 'AGENTS.md“原型里的企业名、数字、日期是示例数据”；frontend/tests/views/qualification-review.tabs.test.ts',
    async apply(proto, project) {
      await keepRows(proto, project, TAB_TABLE, 1)
      await copyFromProto(proto, project, cells(TAB_TABLE, 1, [1, 2, 3]))
    },
  },

  /* ---------- 按资格品类统计 ---------- */
  {
    id: 'stat-sample-mark',
    scopes: ['tab-stat'],
    title: '表上面那句话后面的“示例数据”标记：工程没有',
    reason: '原型的统计数是写死的示例，所以标了“示例数据”；工程的数是统计接口算的。',
    ref: 'contracts 里 getAdminQualificationStats；AGENTS.md“原型里的数字是示例数据”',
    async apply(proto) {
      await removeOn(proto, pick(`const top = tabBlocks.find((el) => el.matches('div.small.muted')); return top ? Array.from(top.querySelectorAll('.ex-tag')).map((el) => ['标记', el]) : []`))
    },
  },
  {
    id: 'stat-qualified-column',
    scopes: ['tab-stat'],
    title: '统计表：工程在“驳回的主要原因”前面多一列“取得资格的厂家”',
    reason: 'PRD 07 写这个页签的内容是“各大类取得资格的厂家数”，原型的表里没有这个数；接口有（qualifiedMills），所以加了一列，原型的九列一列没少。〔自行决定〕多了一列，前面八列跟着窄一点。',
    ref: 'docs/prd/07-page-specs.md PG-O03“按资格品类统计｜各大类取得资格的厂家数”；contracts 里 QualificationCategoryStat.qualifiedMills；T-M1-17 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await removeOn(project, pick(`const tbl = tabBlocks.find((el) => el.matches('table.plain-table')); return tbl ? Array.from(tbl.querySelectorAll('tr > :nth-child(9)')).map((el, i) => [String(i), el]) : []`))
    },
  },
  {
    id: 'stat-reject-reasons',
    scopes: ['tab-stat'],
    title: '统计表“驳回的主要原因”一列：原型是示例的归类（“经营范围以销售为主”……），工程写“—”',
    reason: '驳回的依据是审核人自由填写的，接口没有归类，这一列现在没有接口。列照原型画出来，取值写“—”，表下面说明。',
    ref: 'contracts 里 QualificationCategoryStat 的字段；T-M1-17 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const tbl = tabBlocks.find((el) => el.matches('table.plain-table')); return tbl ? Array.from(tbl.querySelectorAll('tbody tr')).slice(0, 11).map((tr, i) => [String(i), tr.children[8]]).filter(([, el]) => el) : []`))
    },
  },
  {
    id: 'stat-grand-total',
    scopes: ['tab-stat'],
    title: '统计表最后一行“合计”：原型有数（按申请份数去重），工程每一格写“—”',
    reason: '统计接口给每个大类一行和钢材、非钢材两行小计，没有全部申请去重以后的合计；不拿各大类的数相加（一份申请报几个大类的会重复算）。这一行照原型画出来，取值写“—”，表下面说明；近期的通过率和平均在审时长在上面的指标卡里有。',
    ref: 'contracts 里 QualificationStats（categories、steelTotal、nonSteelTotal）；T-M1-17 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const tbl = tabBlocks.find((el) => el.matches('table.plain-table')); const tr = tbl ? Array.from(tbl.querySelectorAll('tbody tr'))[11] : null; return tr ? Array.from(tr.children).slice(2).map((td, i) => [String(i), td]) : []`))
    },
  },
  {
    id: 'stat-sample-numbers',
    scopes: ['tab-stat'],
    title: '统计表里的数：原型是示例数，工程是 mock 接口给的数',
    reason: '申请量、通过、驳回、在审、通过率、平均在审时长都是统计接口算的，mock 的示例数据和原型不一样。抹平的办法是把原型这六列的数搬到工程上；行（九个大类、两行小计）、计量一列、样式照样比。',
    ref: 'contracts 里 getAdminQualificationStats；frontend/src/mock/handlers/qualification.ts',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const tbl = tabBlocks.find((el) => el.matches('table.plain-table')); return tbl ? Array.from(tbl.querySelectorAll('tbody tr')).slice(0, 11).flatMap((tr, i) => [2, 3, 4, 5, 6, 7].map((c) => [i + '#' + c, tr.children[c]])).filter(([, el]) => el) : []`))
    },
  },
  {
    id: 'stat-foot-text',
    scopes: ['tab-stat'],
    title: '统计表下面的那句话：原型后半句是“非钢材品类的驳回率偏高，多为只做贸易的企业或没有生产场所的品牌方申请。”，工程后半句说明“取得资格的厂家”是什么数、“驳回的主要原因”和“合计”现在没有接口',
    reason: '原型后半句是对它自己示例数的点评，数换成真的以后不一定成立；工程换成这张表里要说明的三件事。前半句（小计按申请份数去重）两边一样。工程的话长，折成两行。',
    ref: 'T-M1-17 汇报“等接口的数据位”“自行决定的事项”',
    async apply(proto, project) {
      await copyTextToProto(proto, project, pick(`const notes = tabBlocks.filter((el) => el.matches('div.small.muted')); return notes[1] ? [['下面的说明', notes[1]]] : []`))
    },
  },

  /* ---------- 材料清单配置 ---------- */
  {
    id: 'checklist-group-name',
    scopes: ['tab-cfg'],
    title: '材料清单“要求”一格：“同组任选其一”下面工程多一行组名（“生产能力的证明”）',
    reason: '接口里“同组任选其一”的材料带着组名，可以有不止一组；只写“同组任选其一”看不出哪几项是一组，所以把组名写在下面。原型只有一组，没有写。〔自行决定〕',
    ref: 'contracts 里 QualificationMaterialItem.groupName；T-M1-17 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await removeOn(project, pick(`const list = tabBlocks.find((el) => el.querySelector(':scope > .cfg-li')); return list ? Array.from(list.querySelectorAll('.cfg-li > span:nth-child(3) > .small')).map((el, i) => [String(i), el]) : []`))
    },
  },
  {
    id: 'checklist-foot-text',
    scopes: ['tab-cfg'],
    title: '材料清单下面的那句话：原型最后是“修改记入下方的操作记录。”，工程是“修改记入审计日志。”',
    reason: '后端把材料清单的修改记在审计日志里（审计动作 QUALIFICATION_CHECKLIST_CHANGE），不进资格的审核与变更记录，所以页面下方的操作记录里看不到；照实写。',
    ref: 'backend/sdp-enterprise/…/qualification/QualificationChecklistService.java；contracts 里 listAdminQualificationRecords',
    async apply(proto, project) {
      await copyTextToProto(proto, project, pick(`const note = tabBlocks.filter((el) => el.matches('div.small.muted')).pop(); return note ? [['下面的说明', note]] : []`))
    },
  },

  /* ---------- 审核弹窗（初审、复核） ---------- */
  {
    id: 'demo-view-note',
    scopes: REVIEW,
    title: '证明材料下面的小字“原型里‘查看’只标记为已查看，不打开文件。”：工程没有',
    reason: '这句话是原型对自己的说明。工程里点“查看”向后端取这份材料的下载链接，在新窗口打开，再标记为已查看。去掉以后最后一项材料下面没有分隔线，两边一样。',
    ref: 'contracts 里 getAdminQualificationMaterialLink；AGENTS.md“原型里带‘原型’字样的是演示用的”',
    async apply(proto) {
      await removeOn(proto, pick(`return cols[0] ? Array.from(cols[0].querySelectorAll(':scope > div.small.muted')).filter((el) => clean(el.textContent).startsWith('原型里')).map((el) => ['说明', el]) : []`))
    },
  },
  {
    id: 'license-scope-no-api',
    scopes: REVIEW,
    title: '申报内容里“营业执照经营范围”：原型是示例文字，工程写“—”，后面说明现在没有接口',
    reason: '企业认证的资料在货袋子平台，营业执照的经营范围现在没有接口。这一行照原型留着，取值写“—”，后面一句小字请审核人到企业认证里核对。说明的话长，属性表的名称一列跟着窄了、有几行折成两行。',
    ref: 'contracts 里 QualificationApplicationDetail 的字段；T-M1-17 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return values(cols[0], ['营业执照经营范围'])`))
    },
  },
  {
    id: 'certification-row',
    scopes: REVIEW,
    title: '申报内容最后工程多一行“企业认证”',
    reason: '后端规定企业认证通过以后复核才能通过（首次申请、到期复核），详情接口带着认证状态；审核人在这里就能看到，不用等提交被拒。原型没有这一行。〔自行决定〕',
    ref: 'contracts 里 QualificationApplicationDetail.certificationStatus；backend/sdp-enterprise/…/QualificationReviewService.java 的 requireCertified；T-M1-17 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await removeOn(project, pick(`const v = valueOf(cols[0], '企业认证'); return v ? [['企业认证', v.closest('tr')]] : []`))
    },
  },
  {
    id: 'made-by-category',
    scopes: REVIEW,
    title: '申报内容里“自产的货物”：原型只列品名（“钢筋连接套筒、脚手架扣件”），工程前面带着大类（“配套辅材：钢筋连接套筒、脚手架扣件”）',
    reason: '接口按大类给自产的品名，一份申请报几个大类的时候要看得出哪些品名是哪个大类的，所以前面带上大类，大类之间用分号隔开。〔自行决定〕',
    ref: 'contracts 里 QualificationApplicationCategory.products；T-M1-17 汇报“自行决定的事项”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return values(cols[0], ['自产的货物'])`))
    },
  },
  {
    id: 'review-sample-application',
    scopes: REVIEW,
    title: '审核弹窗里申请本身的示例内容：标题上的企业、申请编号和提交时间、申请企业、申报的资格品类、申报的品牌、申报的关联企业；复核时初审结论那一块的初审人、时间、依据',
    reason: '原型打开的是它自己的示例申请（初审：冀南紧固件；复核：太行钢铁），工程打开的是 mock 里状态一样的申请（初审：南京凯达；复核：苏州博远）。抹平的办法是把原型这几处的内容搬到工程上。',
    ref: 'frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的企业名、日期是示例数据”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`return [
          ['标题', dialog.querySelector('.el-dialog__title')],
          ['编号', section('申报内容') && section('申报内容').querySelector('small')],
          ...values(cols[0], ['申请企业', '申报的资格品类', '申报的品牌', '申报的关联企业']),
          ...sectionBody('初审结论').filter((el) => el.matches('.tip-box')).map((el, i) => ['初审结论' + i, el]),
        ].filter(([, el]) => el)`),
      )
    },
  },
  {
    id: 'review-sample-materials',
    scopes: REVIEW,
    title: '证明材料每一项的名称和说明：品类专用的材料原型写“非钢材：产品检验报告或型式检验报告”，工程写“产品检验报告或型式检验报告（配套辅材）”；说明里的文件名、核对要点不一样',
    reason: '材料的名称和核对要点来自材料清单（后端预置的清单，和原型“材料清单配置”页签里的一样），原型审核弹窗里的示例写得短一些；品类专用的材料工程在后面带上是哪个大类的（一份申请报几个大类时每个大类各一份）。文件名是 mock 的示例。说明长的折成两行。抹平的办法是把原型每一项左边的名称和说明搬到工程上；“查看”和结论的单选照样比。',
    ref: 'deploy/migration/tidb/biz/V139__qualification_material_item_seed.sql；contracts 里 QualificationApplicationMaterial；frontend/src/mock/handlers/qualification.ts',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cols[0] ? Array.from(cols[0].querySelectorAll('.mat-li')).map((li, i) => [String(i), li.firstElementChild]) : []`))
    },
  },
  {
    id: 'second-review-readonly',
    scopes: ['dialog-second'],
    title: '复核时初审填的内容（材料的结论、四项审核内容、逐个大类核实、关联品牌的开关、关联企业、有效期）：原型可以改，工程只读；自产证明下面原型有“已查看”的链接，工程没有',
    reason: '复核的接口只收结论和依据，初审登记的内容改不了；要改就“退回初审”。所以复核时这些内容只读，不让人以为改了会生效。材料仍然可以点“查看”打开。〔自行决定〕抹平的办法是把工程里这些控件的不可用状态去掉、原型的“已查看”链接去掉，控件的位置、大小、选中的样子照样比。',
    ref: 'contracts 里 QualificationSecondReviewRequest（只有 result、basis）；T-M1-17 汇报“自行决定的事项”',
    async apply(proto, project) {
      await enable(project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.rv .el-radio-group, .rv .el-select, .rv .el-switch, .rv .el-date-editor')).filter((el) => !el.matches('[data-role=result]')).map((el, i) => [String(i), el]) : []`))
      await project.evaluate(`(() => { ${PAGE_HELPERS}
        if (!dialog) return
        dialog.querySelectorAll('.rv .el-radio-button, .rv .el-radio-button__inner, .rv .el-select__wrapper, .rv .el-input__wrapper, .rv .el-input').forEach((el) => el.classList.remove('is-disabled'))
      })()`)
      await removeOn(proto, pick(`return ${CAT_ROWS}.flatMap((tr, i) => Array.from(tr.querySelectorAll('td:nth-child(2) a')).map((a) => [String(i), a]))`))
    },
  },
  {
    id: 'review-sample-categories',
    scopes: REVIEW,
    title: '逐个大类核实的行和下面那句“通过后的可见范围”：复核的示例原型申报两个大类，mock 申报一个；大类、自产证明的名称不一样',
    reason: '两边的示例申请不一样。抹平的办法是去掉原型多出来的行，把原型前两格（大类、自产证明）、已经选上的品名和“通过后的可见范围”那一块的内容搬到工程上；品名的下拉框、是否登记一格照样比。',
    ref: 'frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的企业名、数字是示例数据”',
    async apply(proto, project) {
      await trimProtoRows(proto, project, CAT_ROWS)
      await copyFromProto(
        proto,
        project,
        pick(`return [
          ...${CAT_ROWS}.flatMap((tr, i) => [[i + '#1', tr.children[0]], [i + '#2', tr.children[1]], [i + '#3', tr.children[2].querySelector('.el-select__selection')]]),
          ...sectionBody('逐个大类核实').filter((el) => el.matches('.tip-box')).map((el, i) => ['范围' + i, el]),
        ].filter(([, el]) => el)`),
        true,
      )
    },
  },
  {
    id: 'brand-dictionary-text',
    scopes: REVIEW,
    title: '关联品牌表“品牌主数据”一格：原型写“没有记录，通过后新建”“已有记录，尚未关联”，工程写“复核通过时关联字典里的同名品牌”等',
    reason: '后端的做法和原型的演示不一样：复核通过时只把品牌关联到品牌字典里已有的同名品牌，字典里没有的不新建（要新建走主数据变更）。这一格照后端给的关联情况写。字多，折成两行，这一行跟着高。',
    ref: 'backend/sdp-biz-api/…/qualification/QualificationBrandLinker.java（OQ-130 暂定口径）；contracts 里 QualificationApplicationBrand.linkState',
    async apply(proto, project) {
      await trimProtoRows(proto, project, BRAND_ROWS)
      await copyFromProto(proto, project, pick(`return ${BRAND_ROWS}.map((tr, i) => [String(i), tr.children[2]]).filter(([, el]) => el)`))
    },
  },
  {
    id: 'review-sample-registration',
    scopes: REVIEW,
    title: '通过后登记里的示例内容：品牌的名称和适用大类、已经选上的关联企业、有效期的日期；复核的示例原型有两个品牌，mock 一个',
    reason: '两边的示例申请不一样（原型复核的示例申报了一家关联企业、两个品牌）。有效期两边都是从提交初审那天起一年，示例申请的日期差一天。原型有两个品牌开关时“关联品牌”四个字不是可点的标签，工程一个开关时是（Element Plus 的表单项只有一个控件时把名称做成它的标签），鼠标的样子跟着不同。抹平的办法是把原型的品牌、大类、选上的关联企业搬到工程上，有效期和鼠标的样子改成和原型一样。',
    ref: 'frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的企业名、日期是示例数据”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`return ${BRAND_ROWS}.flatMap((tr, i) => [[i + '#1', tr.children[0]], [i + '#2', tr.children[1]]]).filter(([, el]) => el)`),
      )
      /* 下拉框里选上了东西以后，放标签的那一块自己的类名也变（往左靠 8 像素），连类名一起搬 */
      await copyFromProto(
        proto,
        project,
        pick(`const form = dialog ? dialog.querySelector('.rv .el-form') : null
          const items = form ? Array.from(form.querySelectorAll(':scope > .el-form-item')) : []
          return [['关联企业', items[1] && items[1].querySelector('.el-select__selection')]].filter(([, el]) => el)`),
        true,
      )
      const read = `(() => { ${PAGE_HELPERS}
        const form = dialog ? dialog.querySelector('.rv .el-form') : null
        const items = form ? Array.from(form.querySelectorAll(':scope > .el-form-item')) : []
        const input = items[2] ? items[2].querySelector('.el-date-editor input') : null
        const label = items[0] ? items[0].querySelector('.el-form-item__label') : null
        return [input ? input.value : null, label ? getComputedStyle(label).cursor : null]
      })()`
      const [date, cursor] = (await proto.evaluate(read)) as [string | null, string | null]
      await project.evaluate(
        ([helpers, value, cur]) => {
          const dlg = new Function(`${helpers}; return dialog`)() as HTMLElement | null
          const items = dlg ? Array.from(dlg.querySelectorAll<HTMLElement>('.rv .el-form > .el-form-item')) : []
          const input = items[2]?.querySelector<HTMLInputElement>('.el-date-editor input')
          if (input && value !== null) input.value = value
          const label = items[0]?.querySelector<HTMLElement>('.el-form-item__label')
          if (label && cur !== null) label.style.cursor = cur
        },
        [PAGE_HELPERS, date, cursor] as const,
      )
    },
  },
  {
    id: 'result-options',
    scopes: REVIEW,
    title: '结论的单选：初审工程多一项“要求补充”，复核工程多一项“驳回”',
    reason: '原型初审只有“通过”“驳回”，复核只有“通过”“退回初审”。PRD 的状态机和接口里，初审还可以要求企业补充材料（资格变更除外），复核还可以直接驳回；页面不给这两项的话这两条路走不通。〔自行决定〕',
    ref: 'docs/prd/04-state-machines.md SM-01；contracts 里 QualificationFirstReviewRequest.result、QualificationSecondReviewRequest.result；T-M1-17 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await removeOn(project, pick(`const group = dialog ? dialog.querySelector('[data-role=result]') : null; return group ? Array.from(group.querySelectorAll('.el-radio')).filter((r) => ['要求补充', '驳回'].includes(clean(r.textContent)) && r !== group.querySelectorAll('.el-radio')[1]).map((r, i) => [String(i), r]) : []`))
    },
  },

  /* ---------- 暂停资格的弹窗 ---------- */
  {
    id: 'status-sample-row',
    scopes: ['dialog-status'],
    title: '暂停资格弹窗里的厂家和有效期：原型是“瀚阳钢铁集团有限公司”“2026-12-09”，工程是 mock 的“合肥盛达物贸有限公司”“2026-12-29”',
    reason: '两边点的都是资格列表的第一行，示例数据不一样。',
    ref: 'frontend/src/mock/handlers/qualification.ts；AGENTS.md“原型里的企业名、日期是示例数据”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return values(dialog, ['厂家', '当前状态'])`))
    },
  },
]

/** 已经报上去、还没有结论的差异。多一条、少一条比对都不通过 */
export interface OpenDifference {
  /** 页面，或者弹窗的名字 */
  where: string
  key: string
  prop: string
  note: string
}

export const OPEN_DIFFERENCES: OpenDifference[] = []

/* 量不出来、或者没有放进比对的不同，写在清单里备查 */
export const NOT_MEASURED: { title: string; ref: string }[] = [
  { title: '“全部状态”下拉框里的选项：工程比原型多一项“待补充”（下拉框是收起来比的，选项量不到）。接口的状态里有“待补充”，初审要求补充以后的申请要能筛出来。〔自行决定〕', ref: 'contracts 里 listAdminQualificationApplications 的 status；页面测试“筛选栏照原型四项”' },
  { title: '资格申请、资格列表、操作记录三张表只逐格比了第一行；待复核、已通过、已驳回、待补充、资格变更的行，复核中、已暂停、撤销待确认的行没有逐格比（两边的示例对不上），看截图 04、06、16、19 和页面测试、e2e 用例。', ref: 'frontend/tests/views/qualification-review*.test.ts；e2e/tests/qualification-review.spec.ts' },
  { title: '资格变更的审核弹窗（已登记的大类标“已登记，本次不变”、新增的标“本次新增”、不出品牌和有效期的表单，换成一段说明）：原型的示例里资格变更照样出品牌和有效期的表单，工程按后端的规则不出。没有逐格比，看截图 13。〔自行决定〕', ref: 'contracts 里 QualificationFirstReviewRequest（资格变更不收品牌、关联企业、有效期）；T-M1-17 汇报“自行决定的事项”' },
  { title: '恢复资格：原型点“恢复”直接恢复，工程弹出通用的操作确认框，要填依据（接口必填）。撤销资格：原型提交以后直接变成“已撤销”，工程提交以后是“撤销待确认”，由另一人在通用的操作确认框里同意或不同意。看截图 17 至 20。〔自行决定〕', ref: 'contracts 里 resumeAdminQualification、proposeAdminQualificationRevoke、decideAdminQualificationRevoke；T-M1-17 汇报“自行决定的事项”' },
  { title: '复核时操作人就是初审人的提醒：原型的话最后有“请在页面右上角切换操作人。”，工程没有这半句（没有切换操作人）；工程按姓名比对来提醒，是不是同一个人以后端为准。比对时两边都没有出这条提醒。', ref: 'docs/prototype/admin/qualification-review.html 第 225 行；页面测试“复核人就是初审人”' },
  { title: '材料清单的增加、编辑弹窗：选了“同组任选其一”以后工程多一个“组名”输入框（接口必填）。比的是“必传”的那一项，两边一样；看截图 21。〔自行决定〕', ref: 'contracts 里 QualificationMaterialItemRequest.groupName' },
  { title: '鼠标停在“—”、不可点的按钮上出来的说明（等哪个接口）、各种操作成功和失败的提示条、加载中的样子，没有放进比对。', ref: 'frontend/tests/views/qualification-review*.test.ts；e2e/tests/qualification-review.spec.ts' },
]
