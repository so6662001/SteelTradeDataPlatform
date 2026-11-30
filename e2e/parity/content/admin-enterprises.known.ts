/* “企业管理”页面内容和原型不一样的地方，一条一条登记在这里。办法和外壳比对一样（../known-differences.ts）：
 * 先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”（只改浏览器里的画面），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。
 *
 * 这个页面和原型的不同主要是三类：
 *   1. 现在没有接口的数据位：区块、列、字段照原型画出来，取值写“—”，旁边说明等哪个任务（“等接口”）；
 *   2. 示例数据不同：mock 的示例数据是各个后端任务按契约写的，企业名称大多和原型一样，日期、个数、简称不一样；
 *   3. 接口的规则和原型的演示不同（翻页的办法、办理退出的条件、取值的写法）。 */
import type { Page } from '@playwright/test'
import type { Scope } from './admin-enterprises.measure'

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

/** 把一张表收成只剩表头（两边都做）。root 是一段表达式，在页面里取到那张表 */
async function headerOnly(proto: Page, project: Page, tableExpr: string): Promise<void> {
  const strip = `(() => {
    const tbl = ${tableExpr}
    if (!tbl) return
    tbl.querySelectorAll('.el-table__body tr.el-table__row').forEach((tr) => tr.remove())
    const body = tbl.querySelector('.el-table__body-wrapper')
    if (body) body.style.display = 'none'
    /* 表格的高度是组件按内容算好写在元素上的，收起表体以后让它跟着内容走 */
    for (const el of [tbl, tbl.querySelector('.el-table__inner-wrapper')]) if (el) el.style.height = 'auto'
  })()`
  await proto.evaluate(strip)
  await project.evaluate(strip)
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
  const own = (el) => clean(Array.from(el.childNodes).filter((n) => n.nodeType === 3).map((n) => n.textContent).join(' '))
  const stats = Array.from(document.querySelectorAll('.stp-content > .grid.c5 > .stat'))
  const statOf = (label) => stats.find((s) => own(s.querySelector('.label')) === label)
  const dnRows = Array.from(document.querySelectorAll('#pane-dn .el-table__body tr.el-table__row'))
  const upRows = Array.from(document.querySelectorAll('#pane-up .el-table__body tr.el-table__row'))
  const drawer = Array.from(document.querySelectorAll('.el-drawer')).find((d) => d.getClientRects().length)
  const drawerRoot = drawer ? (drawer.querySelector('.el-drawer__body > .ent-drawer') || drawer.querySelector('.el-drawer__body')) : null
  const overlays = Array.from(document.querySelectorAll('.el-overlay')).filter((o) => getComputedStyle(o).display !== 'none' && o.querySelector('.el-dialog'))
  const dialog = overlays.length ? overlays[overlays.length - 1].querySelector('.el-dialog') : null
  const valueOf = (root, label) => {
    const l = root ? Array.from(root.querySelectorAll('.el-descriptions__label')).find((x) => clean(x.textContent) === label) : null
    return l ? l.nextElementSibling : null
  }
  const values = (root, labels) => labels.map((l) => [l, valueOf(root, l)]).filter(([, el]) => el)
  const section = (name) => drawerRoot ? Array.from(drawerRoot.querySelectorAll(':scope > .sec-title')).find((s) => clean(s.querySelector('span').textContent) === name) : null
  /* 小节标题后面、下一个小节标题以前的那些元素 */
  const sectionBody = (name) => {
    const out = []
    for (let el = section(name)?.nextElementSibling; el && !el.classList.contains('sec-title'); el = el.nextElementSibling) out.push(el)
    return out
  }
`
const pick = (body: string): Picker => `${PAGE_HELPERS}\n${body}`

/** 下游企业列表里第 cols 列的格子，名字是“企业名称#列号” */
const dnCells = (cols: number[]): Picker =>
  pick(`return dnRows.flatMap((tr) => ${JSON.stringify(cols)}.map((c) => [clean(tr.querySelector('.ent-name b').textContent) + '#' + c, tr.querySelector('td:nth-child(' + c + ') .cell')]))`)
const upCells = (cols: number[]): Picker => pick(`return upRows.flatMap((tr, i) => ${JSON.stringify(cols)}.map((c) => [i + '#' + c, tr.querySelector('td:nth-child(' + c + ') .cell')]))`)

const TABS: Scope[] = ['page', 'tab-up', 'tab-audit']

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  {
    id: 'waiting-notes',
    /* 指标卡下面那一行在三个页签里都在；它的高度不是整数，不去掉的话下面的页签卡片落在半个像素上，按像素比会差一个像素 */
    scopes: ['page', 'tab-up', 'tab-audit', 'drawer', 'dialog-buyer'],
    title: '工程多出来的几行小字说明：指标卡下面一行、详情抽屉里“认证信息”“自主申报画像”下面各一行、“状态管理”按钮下面几行、上游详情弹窗里属性表下面一行',
    reason: '这几行说明哪些数据位现在没有接口、等哪个任务（“等接口”的做法：区块照原型画，取值写“—”，旁边说明等什么）；“状态管理”下面那几行说明每个不可点的按钮为什么不可点和最近一次状态变化。原型没有这些话。多了这几行，后面的区块跟着下移。',
    ref: 'RULES-BATCH4“页面要而接口没有的数据，按‘等接口’处理”；.cursor/rules/30-frontend-vue.mdc；T-M1-19 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await removeOn(
        project,
        pick(`return [
          ...Array.from(document.querySelectorAll('.stp-content > .stat-note')),
          ...(drawerRoot ? Array.from(drawerRoot.querySelectorAll(':scope > div.small.muted.mt8:not(.quota-line)')) : []),
          ...(dialog ? Array.from(dialog.querySelectorAll('.buyer-body > div.small.muted.mt8')) : []),
        ].map((el, i) => [String(i), el])`),
      )
    },
  },
  {
    id: 'export-no-api',
    scopes: TABS,
    title: '标题区的“导出企业清单”：原型可点（点了提示“生成企业清单文件”），工程不可点',
    reason: '企业清单的导出现在没有接口，按钮照原型画出来，不可点，鼠标停上去说明原因。',
    ref: 'contracts/openapi/sdp-biz-api.yaml 里没有企业清单导出的接口；T-M1-19 汇报“等接口的数据位”',
    async apply(_proto, project) {
      await enable(project, pick(`return Array.from(document.querySelectorAll('.stp-page-head .actions button')).filter((b) => b.textContent.includes('导出企业清单')).map((b) => ['导出', b])`))
    },
  },
  {
    id: 'no-api-numbers',
    scopes: TABS,
    title: '前四张指标卡的数：原型是示例数（21,386 家、实名 10,384、486 家暂停、512 家……），工程全部写“—”',
    reason: '企业和购买主体的汇总数现在没有接口（列表接口按游标翻页，不给总数；上架方式的分布等 T-M1-11，付费家数等 M3 的订单）。不写 0，也不编一个数。抹平的办法是把原型的数搬到工程的卡片上，卡片的结构、文字、样式照样比。',
    ref: 'contracts 里 listAdminEnterprises、listAdminBuyers 的返回没有总数；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`return ['下游入驻企业', '上架方式分布', '板块状态：暂停 / 退出', '上游购买主体'].flatMap((l) => { const s = statOf(l); return s ? [[l + '/数值', s.querySelector('.value')], [l + '/脚注', s.querySelector('.foot')]] : [] })`),
      )
    },
  },
  {
    id: 'audit-counts',
    scopes: TABS,
    title: '待审核的个数（标题区的按钮、第五张指标卡、页签上的角标、审核类型的五个按钮）：原型 18 项（准入 6、身份 3、画像 4、上架 5），工程 4 项（准入 4，其余三种写“—”）',
    reason: '四种审核里现在只有准入审核有接口；身份类型认定、画像审核、上架审核没有接口，个数写“—”。准入的个数是 mock 里待审核的申请数（4 份），原型是它自己的示例数。数字的位数不同，按钮和卡片脚注的宽度跟着不同。',
    ref: 'contracts 里 listAdminAdmissions；T-M1-19 汇报“等接口的数据位”；AGENTS.md“原型里的数字是示例数据”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`const s = statOf('待审核'); return [
          ['按钮', Array.from(document.querySelectorAll('.stp-page-head .actions button')).find((b) => b.textContent.includes('待审核'))],
          ['卡片/数值', s && s.querySelector('.value')], ['卡片/脚注', s && s.querySelector('.foot')],
          ['角标', document.querySelector('#tab-audit .el-badge__content')],
          ...Array.from(document.querySelectorAll('#pane-audit .el-radio-button__inner')).map((el, i) => ['类型' + i, el]),
        ].filter(([, el]) => el)`),
      )
    },
  },
  {
    id: 'no-stock-later',
    scopes: TABS,
    title: '“无库存经营”页签上的角标：原型有（5），工程没有',
    reason: '无库存经营的核实与复核这一批不做（T-M6-20 做），页签留着，里面只有一段说明，没有待办的个数。',
    ref: 'docs/dev/tasks/M1.md T-M1-19“无库存经营的核实与复核留到 T-M6-20”',
    async apply(proto) {
      await removeOn(proto, pick(`return Array.from(document.querySelectorAll('#tab-ns .el-badge__content')).map((el) => ['角标', el])`))
    },
  },
  {
    id: 'filters-no-api',
    scopes: ['page'],
    title: '下游企业的筛选栏：搜索框的提示语原型是“企业名称 / 企业编号 / 匿名编号”，工程没有“匿名编号”；所在省份、上架方式、质量评级、上传粒度、价格上传五个下拉框工程不可用',
    reason: '列表接口现在只能按名称（开头匹配）或企业编号、板块状态、入驻来源筛选；匿名编号和另外五个条件没有接口（等 T-M1-11、T-M2-03、T-M2-05、T-M2-15）。下拉框照原型画出来，不可用，鼠标停上去说明原因。',
    ref: 'contracts 里 listAdminEnterprises 的查询参数（keyword、sectorStatus、source）；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      const ph = await project.locator('#pane-dn .filter-bar > .el-input input').getAttribute('placeholder')
      await proto.locator('#pane-dn .filter-bar > .el-input input').evaluate((el, t) => el.setAttribute('placeholder', t ?? ''), ph)
      await enable(project, pick(`return Array.from(document.querySelectorAll('#pane-dn .filter-bar > .el-select')).map((el, i) => [String(i), el])`))
    },
  },
  {
    id: 'dn-no-api-columns',
    scopes: ['page'],
    title: '下游企业列表里现在没有接口的列：企业名称下面的匿名编号、所在地、上架方式、接入进度、上传粒度、价格上传、质量评级，工程都写“—”',
    reason: '这几列的数据等别的任务：所在地、上架方式、匿名编号等 T-M1-11，上传粒度等 T-M2-03，价格上传等 T-M2-05，质量评级等 T-M2-15；接入进度列表接口不给，在企业详情里看。列照原型画出来，取值写“—”。抹平的办法是把原型这几格的内容搬到工程同一家企业的那一行，行高、列宽、样式照样比。',
    ref: 'contracts 里 AdminEnterpriseListItem 的字段；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(proto, project, dnCells([2, 3, 5, 6, 7, 8]))
      await copyFromProto(proto, project, pick(`return dnRows.map((tr) => [clean(tr.querySelector('.ent-name b').textContent), tr.querySelector('.ent-name span')])`))
    },
  },
  {
    id: 'dn-sample-data',
    scopes: ['page'],
    title: '下游企业列表里的示例数据：关联集团的叫法（原型“昆仑钢铁集团”，mock“昆仑钢铁”）、入驻日期不同；入驻来源后面原型带着带动方的简称（“厂家带动 · 东岳钢铁”），工程没有',
    reason: 'mock 的示例数据是后端任务按契约写的（frontend/src/mock/handlers/admin-enterprises.ts），60 家企业的名称、编号、顺序和原型一样，入驻日期和集团的叫法是它自己的示例；带动方现在没有接口（等“带动关系”T-M6-03）。带动方的简称长，原型有几行因此折成两行、行更高。',
    ref: 'AGENTS.md“原型里的企业名、数字、日期是示例数据”；contracts 里 AdminEnterpriseListItem（没有带动方）',
    async apply(proto, project) {
      await copyFromProto(proto, project, dnCells([9, 10]))
    },
  },
  {
    id: 'keyset-paging',
    scopes: ['page'],
    title: '下游企业列表下面：原型是页码（每页 10 家），工程是“加载更多”',
    reason: '列表接口按游标翻页，不给总数，画不出页码；每次取 10 家（和原型一页一样多），点“加载更多”接着取。',
    ref: 'contracts 里 listAdminEnterprises 的 cursor、pageSize 和返回的 nextCursor；docs/dev/03 分页约定',
    async apply(proto, project) {
      await removeOn(proto, pick(`return Array.from(document.querySelectorAll('#pane-dn .tbl-foot .el-pagination')).map((el) => ['页码', el])`))
      await removeOn(project, pick(`return Array.from(document.querySelectorAll('#pane-dn .tbl-foot > button')).map((el) => ['加载更多', el])`))
    },
  },
  {
    id: 'list-foot-text',
    scopes: ['page', 'tab-up'],
    title: '列表下面的那句话：原型是“全平台下游企业 21,386 家；原型展示其中 60 家示例，当前筛选命中 60 家。……”“全平台上游购买主体 512 家（付费 438 家）；原型展示 14 家示例。”，工程是“已列出 N 家……”加上哪几列现在没有接口的说明',
    reason: '原型那半句是对自己的示例数据的说明，全平台的家数现在也没有接口；工程写已经列出多少、名称怎么匹配、哪几列等哪个任务。“列表只含状态、入驻来源与质量评级，不含任何销量、库存、价格数值。”这一句两边都有。工程的话长，折成两行，这一行比原型高。',
    ref: 'AGENTS.md“原型里带‘原型’字样的是演示用的”；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyTextToProto(proto, project, pick(`return Array.from(document.querySelectorAll('#pane-dn .tbl-foot > span, #pane-up .tbl-foot > span')).filter((el) => el.getClientRects().length).map((el, i) => [String(i), el])`))
    },
  },
  {
    id: 'up-sample-rows',
    scopes: ['tab-up'],
    title: '上游企业列表的行数：原型 14 家示例，mock 11 个购买主体',
    reason: 'mock 的购买主体是后端任务按契约写的（frontend/src/mock/handlers/admin-enterprises.ts），个数是它自己的示例。抹平的办法是去掉原型多出来的后三行，前 11 行逐行比。',
    ref: 'AGENTS.md“原型里的企业名、数字是示例数据”',
    async apply(proto, project) {
      const n = await project.locator('#pane-up .el-table__body tr.el-table__row').count()
      await proto.evaluate((keep) => {
        const tbl = document.querySelector<HTMLElement>('#pane-up .el-table')
        tbl?.querySelectorAll('.el-table__body tr.el-table__row').forEach((tr, i) => {
          if (i >= keep) tr.remove()
        })
        for (const el of [tbl, tbl?.querySelector<HTMLElement>('.el-table__inner-wrapper')]) if (el) el.style.height = 'auto'
      }, n)
      await project.evaluate(() => {
        const tbl = document.querySelector<HTMLElement>('#pane-up .el-table')
        for (const el of [tbl, tbl?.querySelector<HTMLElement>('.el-table__inner-wrapper')]) if (el) el.style.height = 'auto'
      })
    },
  },
  {
    id: 'up-no-api-columns',
    scopes: ['tab-up'],
    title: '上游企业列表里现在没有接口的列：资格品类、已购名额、数据池家数、订阅到期、状态，工程都写“—”',
    reason: '资格品类等“厂家资格认证”（T-M1-08），已购名额、数据池家数、订阅到期、状态等 M3 的名额、数据池、订单。列照原型画出来，取值写“—”。原型第一行的资格品类有六个，折成三行，行更高。',
    ref: 'contracts 里 AdminBuyerListItem 的字段；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(proto, project, upCells([2, 4, 5, 6, 7]))
    },
  },
  {
    id: 'up-sample-data',
    scopes: ['tab-up'],
    title: '上游企业列表里的示例数据和编号后面的那个词：购买主体的名称（原型“金江钢铁股份有限公司”，mock“金江钢铁”）、关联企业数不同；编号后面原型写“生产厂家”，工程写“关联集团”或“单一企业”',
    reason: '名称和关联企业数是 mock 自己的示例。编号后面那个词：购买主体的接口给的是购买主体的类型（集团还是单一企业），不给企业类型；原型的示例里全是“生产厂家”。',
    ref: 'contracts 里 AdminBuyerListItem.buyerType（GROUP、SINGLE）；AGENTS.md“原型里的企业名、数字是示例数据”',
    async apply(proto, project) {
      await copyFromProto(proto, project, upCells([1, 3]))
    },
  },
  {
    id: 'audit-rows',
    scopes: ['tab-audit'],
    title: '待审核列表的行：原型 18 行（四种审核的示例），工程 4 行（都是准入审核）',
    reason: '只有准入审核有接口；mock 里待审核的准入申请是后端任务写的 4 份（企业、申请内容、提交时间都是它自己的示例）。两边的行对不上，抹平的办法是两边都收成只剩表头；行里每一格的样子看截图，行的列宽和表头一起比。',
    ref: 'contracts 里 listAdminAdmissions；frontend/src/mock/handlers/admission.ts；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await headerOnly(proto, project, `document.querySelector('#pane-audit .el-table')`)
    },
  },
  {
    id: 'drawer-onboarding',
    scopes: ['drawer'],
    title: '详情抽屉里工程多了“接入进度”一节（八步的进度条和每一步的名字）',
    reason: '原型把接入进度放在列表的一列里（四步），列表接口不给这个数；企业详情有接入进度的接口（八步，后端的口径），所以放进了详情，07 里“下游企业”页签的内容也列了接入进度。多了这一节，后面的小节跟着下移。',
    ref: 'contracts 里 getAdminEnterpriseOnboarding；docs/prd/07-page-specs.md PG-O02；T-M1-19 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await removeOn(project, pick(`return [section('接入进度'), ...sectionBody('接入进度')].filter(Boolean).map((el, i) => [String(i), el])`))
    },
  },
  {
    id: 'drawer-no-api-values',
    scopes: ['drawer'],
    title: '详情抽屉里现在没有接口的取值，工程都写“—”：顶上的上架方式、质量评级、被几家厂家订阅；认证信息里的所在地、带动方、匿名编号、企业管理员；自主申报画像的七项；近 90 天内工单次数',
    reason: '上架方式、匿名编号、所在地、画像等 T-M1-11，质量评级等 T-M2-15，订阅数等 M3，带动方等 T-M6-03，价格上传等 T-M2-05，无库存经营等 T-M6-08，工单次数等审计的工单；企业管理员和成员角色现在没有接口。字段照原型画出来，取值写“—”。抹平的办法是把原型的取值搬过来，表格的列宽、行高跟着内容走，照样比。',
    ref: 'contracts 里 AdminEnterpriseDetail、EnterpriseOpsPanel 的字段；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const tags = drawerRoot.querySelectorAll(':scope > .row:first-child > .el-tag'); return [['标签2', tags[1]], ['标签3', tags[2]]]`), true)
      await copyFromProto(
        proto,
        project,
        pick(`return [
          ['订阅数', drawerRoot.querySelector(':scope > .row:first-child > span.muted')],
          ['工单次数', drawerRoot.querySelector('.lock-block span.muted')],
          ...values(drawerRoot, ['所在地', '带动方', '匿名编号', '企业管理员', '经营大类', '规模档（申报区间）', '代理品牌', '覆盖声明', '价格上传', '画像审核', '无库存经营']),
        ]`),
      )
    },
  },
  {
    id: 'drawer-api-values',
    scopes: ['drawer'],
    title: '详情抽屉“认证信息”里有接口的五项，取值的写法和示例不同：统一社会信用代码的遮法、企业认证带认证日期、身份类型写成“下游（贸易企业）”、入驻时间没有“（接入 N 个月）”、入驻来源没有“（名单导入，日期）”',
    reason: '这五项显示接口给的值：信用代码是后端遮好的（前 4 位和后 4 位）；身份类型按接口的板块身份和企业类型两项拼；入驻了几个月、从哪种邀请方式来的接口不给（邀请方式等“带动关系”T-M6-03）。入驻日期是 mock 自己的示例。',
    ref: 'contracts 里 AdminEnterpriseDetail（creditCodeMasked、certifiedAt、identities、enterpriseType、joinedAt、source）',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return values(drawerRoot, ['企业编号', '统一社会信用代码', '企业认证', '身份类型', '入驻时间', '入驻来源'])`))
    },
  },
  {
    id: 'drawer-agreements',
    scopes: ['drawer'],
    title: '详情抽屉“协议签署记录”的行：原型 4 行（数据授权协议、板块服务协议、价格数据上传补充条款、带动关系与报送状态可见条款），工程 1 行（数据授权协议）',
    reason: '现在只有《数据授权协议》的签署记录有接口（入驻引导里签的那一份）；另外三份协议的签署还没有任务做出来。版本、时间、签署人是 mock 自己的示例。抹平的办法是两边都收成只剩表头。',
    ref: 'contracts 里 getAdminEnterpriseOnboarding 的 signings；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await headerOnly(proto, project, `(() => { ${PAGE_HELPERS}; return sectionBody('协议签署记录').find((el) => el.classList.contains('el-table')) })()`)
    },
  },
  {
    id: 'drawer-apps',
    scopes: ['drawer'],
    title: '详情抽屉“接入应用与密钥状态”的表：原型 2 行示例和每行的“停用”，工程的表是空的，写着“应用与密钥还没有上线……”',
    reason: '应用与密钥由 T-M2-01 做，现在没有接口。区块、表头照原型画出来，行和行上的“停用、启用”等接口。抹平的办法是两边都收成只剩表头。',
    ref: 'docs/dev/tasks/M2.md T-M2-01；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await headerOnly(proto, project, `(() => { ${PAGE_HELPERS}; return sectionBody('接入应用与密钥状态').find((el) => el.classList.contains('el-table')) })()`)
    },
  },
  {
    id: 'drawer-quota-line',
    scopes: ['drawer'],
    title: '详情抽屉里限流配额那一行字：原型有“近 24 小时接口成功率 99.8%，触发限流 0 次”，工程没有这两个数，多了“（跟随平台默认值）”或“（某时调整过）”',
    reason: '成功率和触发限流的次数等“开放接入网关”（T-M2-02），现在没有接口，工程在这里说明；配额是不是调整过是接口给的。配额的两个数、“密钥明文仅企业可见，平台只能查看状态与停用”两边都有。',
    ref: 'contracts 里 EnterpriseOpsQuota（rateCustomized、batchCustomized、updatedAt）；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyTextToProto(proto, project, pick(`return [['配额', sectionBody('接入应用与密钥状态').find((el) => el.classList.contains('small') && el.textContent.includes('限流配额'))]].filter(([, el]) => el)`))
    },
  },
  {
    id: 'drawer-exit-rule',
    scopes: ['drawer'],
    title: '详情抽屉“状态管理”的“办理退出”：原型只要没退出就可点，工程在企业自己申请退出、冷静期结束以前不可点',
    reason: '状态机 SM-04：退出由企业自己申请，冷静期结束以后运营才能办理；运营不能替企业申请退出。能不能点是后端按状态给的（availableActions），正常状态的企业这个按钮不可点，按钮下面写了原因。',
    ref: 'docs/prd/05-state-machines.md SM-04；contracts 里 EnterpriseOpsStatus.availableActions；docs/prd/07-page-specs.md PG-O02“规则”（运营强制暂停的情形待确认，见 PRD 09 第 6 节）',
    async apply(_proto, project) {
      await enable(project, pick(`return sectionBody('状态管理').flatMap((el) => Array.from(el.querySelectorAll('button'))).filter((b) => b.textContent.includes('办理退出')).map((b) => ['办理退出', b])`))
    },
  },
  {
    id: 'quota-default',
    scopes: ['dialog-quota'],
    title: '限流配额弹窗里“每分钟调用上限”后面的小字：原型“次/分钟，默认 600”，工程“次/分钟，默认 1,200”',
    reason: '平台默认值是接口给的（参数中心的取值，mock 里是 1,200），不写死；原型的 600 是示例，和它自己这家企业的配额（1200）也对不上。',
    ref: 'contracts 里 EnterpriseOpsQuota.defaultRatePerMinute；AGENTS.md“原型里的数字是示例数据，不要写死在代码里”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return Array.from(dialog.querySelectorAll('.el-form-item__content > span.muted')).map((el, i) => [String(i), el])`))
    },
  },
  {
    id: 'quota-current',
    scopes: ['dialog-quota'],
    title: '限流配额弹窗打开时“每分钟调用上限”输入框里的数：原型总是 600，工程是这家企业现在的配额（示例企业是 1,200）',
    reason: '原型的弹窗用的是写死的初始值（600、1000），不管打开的是哪家企业；它自己这家示例企业在详情里写的配额是 1200 次/分钟。工程打开时填的是接口给的这家企业现在的配额，改的是现在的值。输入框里的数量不出来（不是页面上的文字），这一条是按像素比出来的，抹平的办法是把工程的数填到原型的输入框里。',
    ref: 'contracts 里 EnterpriseOpsQuota.ratePerMinute、batchMaxRows；docs/prototype/admin/enterprises.html 里 quota: { qps: 600, batch: 1000 } 和示例企业的 qps: 1200',
    async apply(proto, project) {
      const read = (p: Page): Promise<string[]> => p.locator('.el-overlay:visible .el-dialog').last().locator('.el-input-number input').evaluateAll((list) => list.map((i) => (i as HTMLInputElement).value))
      const values = await read(project)
      await proto
        .locator('.el-overlay:visible .el-dialog')
        .last()
        .locator('.el-input-number input')
        .evaluateAll((list, vs) => list.forEach((i, n) => ((i as HTMLInputElement).value = vs[n] ?? (i as HTMLInputElement).value)), values)
    },
  },
  {
    id: 'buyer-values',
    scopes: ['dialog-buyer'],
    title: '上游详情弹窗的属性表：已购名额、数据池家数、订阅到期、状态工程写“—”；身份类型原型写“生产厂家”，工程写“上游（关联集团）”',
    reason: '名额、数据池、订阅、状态等 M3（T-M3-03、T-M3-06、T-M3-07），现在没有接口。身份类型：购买主体的接口给的是购买主体的类型（集团还是单一企业），不给企业类型。',
    ref: 'contracts 里 AdminBuyerDetail 的字段；T-M1-19 汇报“等接口的数据位”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return values(dialog, ['购买主体编号', '身份类型', '已购名额', '数据池家数', '订阅到期', '状态'])`))
    },
  },
  {
    id: 'buyer-remove-link',
    scopes: ['dialog-buyer'],
    title: '上游详情弹窗的成员表：已生效的关联企业后面工程多了“解除”',
    reason: '07 里“上游企业”页签的主要操作是“登记或解除关联关系”，原型的弹窗里只画了登记（新增关联企业）和待复核的“撤回”，已生效的没有画解除的入口；工程在“已生效”后面加了“解除”（集团本部那一行没有）。',
    ref: 'docs/prd/07-page-specs.md PG-O02“上游企业：登记或解除关联关系”；contracts 里 removeEnterpriseOpsAffiliation；T-M1-19 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await project.evaluate(() => {
        const dlgs = Array.from(document.querySelectorAll('.el-overlay')).filter((o) => getComputedStyle(o).display !== 'none' && o.querySelector('.el-dialog'))
        const dlg = dlgs[dlgs.length - 1]?.querySelector('.el-dialog')
        dlg?.querySelectorAll('.el-table__body tr.el-table__row td:nth-child(4) .cell').forEach((cell) => {
          if (!cell.querySelector('a')) return
          const muted = cell.querySelector('span.muted')
          if (muted) cell.replaceChildren(muted)
        })
      })
    },
  },
  {
    id: 'admission-sample',
    scopes: ['dialog-audit'],
    title: '准入审核弹窗里的示例数据：企业名称（标题和属性表）、提交时间、申请内容不同',
    reason: '两边打开的都是一份入驻来源是“自主注册”的准入申请，申请本身是各自的示例（原型：西安同创供应链管理有限公司；mock：潍坊兴盛金属材料有限公司）。工程的申请内容按接口的字段拼（主营哪一类、另申报哪几类），原型只写“申请开通数据板块”。属性表的列宽跟着内容走。',
    ref: 'frontend/src/mock/handlers/admission.ts；contracts 里 AdmissionDetail；AGENTS.md“原型里的企业名、数字、日期是示例数据”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return [['标题', dialog.querySelector('.el-dialog__title')], ...values(dialog, ['企业', '板块身份', '提交时间', '货袋子企业认证', '申请内容'])]`))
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
  {
    title: '“无库存经营”页签：原型是完整的核实与复核（规则说明、六个数、筛选、申报列表、两块监控、核实和复核的弹窗），工程这一批只有一段说明。只截图，不比',
    ref: 'docs/dev/tasks/M1.md T-M1-19“无库存经营的核实与复核留到 T-M6-20”',
  },
  {
    title: '待审核里的身份类型认定、画像审核、上架审核：原型各有示例行和各自的审核弹窗（认定结论、画像比对、匿名编号生成），工程没有行，选到这三种时表里写等哪个任务；三种弹窗没有做',
    ref: 'contracts 里只有准入审核的接口（listAdminAdmissions、reviewAdminAdmission）；T-M1-19 汇报“等接口的数据位”',
  },
  {
    title: '准入审核弹窗：入驻来源是厂家带动、一级代理带动的申请多一条核对项和一段说明，工程照原型做了，mock 的四份申请都是自主注册，比对里没有走到；mock 里有两份申请不在受理范围内，工程多一段橙色的说明（为什么不能通过、到哪里办），原型没有这种申请（截图 15）',
    ref: 'contracts 里 AdmissionDetail.approvable、approveBlockers；frontend/tests/views/enterprises.test.ts 里有带动来源的用例',
  },
  {
    title: '原型点了直接生效的几个操作，工程要先填表或写依据（公共的操作弹窗）：暂停、恢复、办理退出要写依据；登记关联关系、新增关联企业要填对方的名称、关联依据；解除关联关系要写依据；待复核的关联关系由另一人“通过、不通过”。原型没有画这些弹窗（截图 11 至 13）',
    ref: 'contracts 里 EnterpriseOpsStatusRequest.basis、EnterpriseOpsAffiliationRequest、EnterpriseOpsAffiliateRequest；后端要求两人复核（3668）',
  },
  {
    title: '板块状态下拉的选项：原型是“正常、暂停、退出”，工程是状态机的五种（入驻中、正常、暂停、退出冷静期、退出），列表里五种都会出现。下拉收起来的时候两边一样',
    ref: 'docs/prd/05-state-machines.md SM-04；contracts 里 EnterpriseSectorStatus',
  },
  {
    title: '下游企业列表每一行“更多”里的“从名录下架”：原型按上架方式判断能不能点，工程一律不可点（下架等 T-M1-11）。菜单收起来的时候两边一样',
    ref: 'T-M1-19 汇报“等接口的数据位”',
  },
  {
    title: '限流配额弹窗的取值范围：原型写死 60–6000、500–5000，工程用接口给的范围（mock 里正好也是这两段）；保存时工程要求写调整原因（后端 3665），原型不填也能保存',
    ref: 'contracts 里 EnterpriseOpsQuota 的 min、max；EnterpriseOpsQuotaRequest.reason',
  },
  {
    title: '待审核列表里“等待时长”：原型是写死的示例小时数，工程按提交时间和现在的时间算（mock 的提交时间是 2026-11-21 至 24，比对时算出来是一百多小时，超过 24 小时标红，和原型的规则一样）',
    ref: 'docs/prototype/admin/enterprises.html 里 row.wait > 24 标红',
  },
  {
    title: '只读的状态：没有这个页面权限的角色进不来（/403）；加载中、出错、空列表的样子原型没有画，见 e2e/tests/enterprises.spec.ts 和组件测试',
    ref: 'docs/prd/01 第 3.4 节权限矩阵；frontend/src/config/pages.ts',
  },
  {
    title: '只在开发模式出现的两个面板（右下角“开发会话”、左下角“开发设置”）截图和比对时隐藏了',
    ref: 'frontend/README.md“会话从哪里来”',
  },
]
