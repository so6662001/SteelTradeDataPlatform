/* “全品类主数据工作台”页面内容和原型不一样的地方，一条一条登记在这里。办法和外壳比对一样（../known-differences.ts）：
 * 先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”（只改浏览器里的画面），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。
 *
 * 这个页面和原型的不同主要是三类：
 *   1. 现在没有接口的数据位：区块、列、字段照原型画出来，取值写“—”，旁边说明在等什么（“等接口”）；
 *      主数据变更流程（T-M1-05）、披露粒度（T-M4-03）、统计维度（T-M1-12）已经接上，这几样的已知差异 T-M1-14 删掉了；
 *   2. 示例数据不同：mock 的示例数据是各个后端任务按契约写的，大类、品名、品牌和原型一样，行数、版本号、日志、变更单不一样；
 *   3. 接口给的东西和原型的示例不是一回事的地方（大类里有非钢材、分段的类型、首段的起点、披露粒度的时间选项）。 */
import type { Page } from '@playwright/test'
import type { Scope } from './admin-master-category.measure'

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

/** 把一边的文字搬到另一边同名的元素上 */
async function copyText(from: Page, to: Page, pick: Picker): Promise<void> {
  const read = `(() => { const list = (() => { ${pick} })(); return list.map(([k, el]) => [k, el.textContent]) })()`
  const data = (await from.evaluate(read)) as [string, string][]
  await to.evaluate(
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

/** 把原型输入框、文本框里现在的取值（和文本框自己撑开的高度）搬到工程同名的框里。pick 挑的是 input、textarea */
async function copyValues(proto: Page, project: Page, pick: Picker): Promise<void> {
  const read = `(() => { const list = (() => { ${pick} })(); return list.map(([k, el]) => [k, el.value, el.tagName === 'TEXTAREA' ? el.style.height : '']) })()`
  const data = (await proto.evaluate(read)) as [string, string, string][]
  await project.evaluate(
    ([src, items]) => {
      const list = new Function(src)() as [string, HTMLInputElement][]
      const map = new Map(list)
      for (const [k, v, h] of items) {
        const dest = map.get(k)
        if (!dest) continue
        dest.value = v
        if (h) dest.style.height = h
      }
    },
    [pick, data] as const,
  )
}

async function removeOn(page: Page, pick: Picker): Promise<void> {
  await page.evaluate(`(() => { const list = (() => { ${pick} })(); list.forEach(([, el]) => el.remove()) })()`)
}

/** 把一张表收成只剩表头（两边都做）。tableExpr 是一段表达式，在页面里取到那张表 */
async function headerOnly(proto: Page, project: Page, tableExpr: string): Promise<void> {
  const strip = `(() => {
    ${PAGE_HELPERS}
    const tbl = ${tableExpr}
    if (!tbl) return
    rowsIn(tbl).forEach((tr) => tr.remove())
    if (!tbl.classList.contains('el-table')) return
    tbl.querySelectorAll('.el-table__empty-block').forEach((el) => el.remove())
    const body = tbl.querySelector('.el-table__body-wrapper')
    if (body) body.style.display = 'none'
    /* 表格的高度是组件按内容算好写在元素上的，收起表体以后让它跟着内容走 */
    for (const el of [tbl, tbl.querySelector('.el-table__inner-wrapper')]) if (el) el.style.height = 'auto'
  })()`
  await proto.evaluate(strip)
  await project.evaluate(strip)
}

/** 工程里不可点的按钮（或不可用的下拉框），原型同名的那个可点的话，让它看起来和可点的一样 */
async function enableLikeProto(proto: Page, project: Page, pick: Picker): Promise<void> {
  const read = `(() => { const list = (() => { ${pick} })(); return list.filter(([, el]) => !el.hasAttribute('disabled') && !el.classList.contains('is-disabled')).map(([k]) => k) })()`
  const live = (await proto.evaluate(read)) as string[]
  await project.evaluate(
    ([src, keys]) => {
      const list = new Function(src)() as [string, HTMLElement][]
      for (const [k, el] of list) {
        if (!keys.includes(k)) continue
        el.removeAttribute('disabled')
        el.removeAttribute('aria-disabled')
        el.removeAttribute('title')
        el.classList.remove('is-disabled')
        el.querySelectorAll('[disabled]').forEach((x) => x.removeAttribute('disabled'))
        el.querySelectorAll('.is-disabled').forEach((x) => x.classList.remove('is-disabled'))
      }
    },
    [pick, live] as const,
  )
}

/* ---------- 挑元素的几段代码（在页面里执行） ---------- */

const PAGE_HELPERS = `
  const clean = (s) => (s || '').replace(/\\s+/g, ' ').trim()
  const own = (el) => clean(Array.from(el.childNodes).filter((n) => n.nodeType === 3).map((n) => n.textContent).join(' '))
  const shown = (el) => el.getClientRects().length > 0
  const content = document.querySelector('.stp-content')
  const cardOf = (title) => Array.from(content.querySelectorAll('.card')).find((c) => clean(c.querySelector(':scope > .card-title > span')?.textContent).startsWith(title))
  const overlays = Array.from(document.querySelectorAll('.el-overlay')).filter(shown)
  const dialog = overlays.length ? overlays[overlays.length - 1].querySelector('.el-dialog') : null
  /* 一个区块里看得见的表（不算表里面套的表），和测量时的顺序一样 */
  const tablesIn = (root) => root ? Array.from(root.querySelectorAll('.el-table, table.plain-table')).filter(shown).filter((t) => { const up = t.parentElement.closest('.el-table, table.plain-table'); return !up || !root.contains(up) || up === root }) : []
  const rowsIn = (tb) => !tb ? [] : tb.classList.contains('el-table') ? Array.from(tb.querySelectorAll('.el-table__body tr.el-table__row')) : Array.from(tb.querySelectorAll(':scope > tbody > tr'))
  const firstOf = (tr) => clean(tr.querySelector('td')?.textContent)
  /* 一张表里第 cols 列的格子，名字是“这一行第一格的文字#列号”。Element Plus 的表取格子里面那一层 */
  const cellsOf = (tb, cols) => rowsIn(tb).flatMap((tr) => cols.map((c) => { const td = tr.children[c - 1]; return [firstOf(tr) + '#' + c, td && tb.classList.contains('el-table') ? td.querySelector('.cell') : td] })).filter(([, el]) => el)
  const stats = Array.from(content.querySelectorAll(':scope > .grid.c5 > .stat'))
  const statOf = (label) => stats.find((s) => own(s.querySelector('.label')) === label)
  const formItem = (root, label) => root ? Array.from(root.querySelectorAll('.el-form-item')).filter(shown).find((i) => clean(i.querySelector('.el-form-item__label')?.textContent) === label) : null
  const footButtons = dialog ? Array.from(dialog.querySelectorAll('.el-dialog__footer button')).map((b) => [clean(b.textContent), b]) : []
`
const pick = (body: string): Picker => `${PAGE_HELPERS}\n${body}`

const OVERVIEW = '全品类总览'
const DIM = '统计维度模板、计量单位与分段字典'
const CATCHG = '大类变更'
const SCOPE_CARD = '品类受理范围'
const MAINTAIN = '主数据维护'
const BRAND = '生产厂家与品牌'
const LOGS = '主数据变更日志'

/** 一张卡片里（现在看得见的）第 n 张表 */
const tableOf = (title: string, n = 1): string => `tablesIn(cardOf(${JSON.stringify(title)}))[${n - 1}]`
const DIALOG_TABLE = 'tablesIn(dialog.querySelector(".el-dialog__body"))[0]'

const PEND = '草稿与待复核的变更'
const QUEUE = '待映射队列'

const MAINTAIN_TABS: Scope[] = ['mt-spec', 'mt-compat', 'mt-unit', 'mt-rules']
const NEW_TABS: Scope[] = ['dim-val', 'dim-open', 'dim-norm']
const EDITORS: Scope[] = ['dlg-ed-tpl', 'dlg-ed-unit', 'dlg-ed-unit-ns', 'dlg-ed-sec', 'dlg-ed-band', 'dlg-ed-group', 'dlg-ed-brand']
const DIALOGS: Scope[] = ['dlg-grain', 'dlg-depth', 'dlg-split', 'dlg-cc', 'dlg-scope', 'dlg-np', ...EDITORS]

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  {
    id: 'waiting-notes',
    scopes: ['page', 'mt-unit', ...NEW_TABS, ...DIALOGS],
    title:
      '工程多出来的说明：指标卡下面一行；全品类总览、统计维度模板、品类受理范围、计量单位与理论重量换算、变更日志几张表下面各一行小字；标准取值表、品名披露粒度、规格归一三个页签里各一两行小字；弹窗里一段橙色的说明（“……现在没有接口……”）；弹窗底栏里按钮左边一句“还没有修改”“请填写……”',
    reason:
      '这些话说明哪些数据位现在没有接口、等哪个任务（“等接口”的做法：区块照原型画，取值写“—”，旁边说明等什么）；弹窗底栏那一句说的是表单现在缺什么。原型没有这些话（原型把缺什么放在“下一步”按钮的悬停提示里，要把鼠标停上去才看得到）。多了这几行，后面的区块跟着下移、弹窗跟着变高。',
    ref: 'RULES-BATCH5“页面要而接口没有的数据，按‘等接口’处理”；.cursor/rules/30-frontend-vue.mdc；T-M1-13 汇报“自行决定的事项”',
    async apply(proto, project) {
      /* 大类变更弹窗底栏的那一句（“请填好变更内容”）原型也有，留着照样比 */
      const protoHas = (await proto.evaluate(`(() => { ${PAGE_HELPERS}; return dialog ? Array.from(dialog.querySelectorAll('.el-dialog__footer span.small')).map((el) => clean(el.textContent)) : [] })()`)) as string[]
      await project.evaluate(
        ([src, keep]) => {
          const list = new Function(src)() as [string, HTMLElement][]
          for (const [text, el] of list) if (!keep.includes(text)) el.remove()
        },
        [
          pick(`return [
            ...Array.from(content.querySelectorAll('[data-role="wait-note"]')).map((el) => ['', el]),
            ...(dialog ? Array.from(dialog.querySelectorAll('[data-role="waiting"], [data-role="wait-note"]')).map((el) => ['', el]) : []),
            ...(dialog ? Array.from(dialog.querySelectorAll('.el-dialog__footer [data-role="block"]')).map((el) => [clean(el.textContent), el]) : []),
          ]`),
          protoHas.filter((t) => t !== ''),
        ] as const,
      )
    },
  },
  {
    id: 'dict-version-no-api',
    scopes: ['page'],
    title: '标题区：原型写“已发布 MD-2026.11.5 · 2026-11-25 10:20”，工程写“已发布 —”；“导出字典”原型可点，工程不可点',
    reason: '已发布的字典版本号和发布时间、导出字典现在没有接口（等“字典接口与缓存”T-M1-06；主数据变更流程 T-M1-05 交付的接口里没有字典版本）。版本号写“—”，按钮照原型画出来，不可点，鼠标停上去说明原因。版本号短了，左边的页面说明跟着变宽。',
    ref: 'contracts/openapi/sdp-biz-api.yaml 里没有字典版本和导出字典的操作；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return [['已发布', content.querySelector('.stp-page-head .actions > span')]].filter(([, el]) => el)`))
      await enableLikeProto(proto, project, pick(`return Array.from(content.querySelectorAll('.stp-page-head .actions button')).map((b) => [clean(b.textContent), b])`))
    },
  },
  {
    id: 'stat-no-api',
    scopes: ['page'],
    title: '指标卡里现在没有接口的数：标准品类映射率（96.3%、较上周 +0.4%）、高置信度可批量确认（11）、达到上线门槛的大类（7）、“其他品名”占比（2.1%），工程都写“—”',
    reason: '全品类的映射率和它的周变化、高置信度的个数、“其他品名”的全品类占比等映射做出来以后才有（“标准化与映射”T-M2-09）；上线门槛还没有定参数，达标的大类数算不出来。不写 0，也不编一个数。抹平的办法是把原型的数搬到工程的卡片上，卡片的结构、文字、样式照样比。',
    ref: 'contracts 里品类树（listCategories）只给每个大类的映射率、待映射积压、“其他品名”占比，没有全品类的数和门槛；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`return ['标准品类映射率', '待映射积压', '达到上线门槛的大类', '长尾归口“其他品名”占比'].flatMap((l) => { const s = statOf(l); return s ? [[l + '/数值', s.querySelector('.value')], [l + '/脚注', s.querySelector('.foot')]] : [] })`),
      )
    },
  },
  {
    id: 'stat-dict-size',
    scopes: ['page'],
    title: '“字典规模”指标卡：原型是标准品名 126 个、牌号 1,482、别名 18,640、规格段方案 41 套，工程是标准品名 29 个、牌号 23、别名和规格段方案写“—”',
    reason: '标准品名数、牌号数是数出来的：mock 的品类树里 9 个大类 29 个标准品名（不算“其他品名”归口项），牌号 23 个，原型是它自己的示例数。别名总数、规格段方案的套数现在没有接口。',
    ref: 'frontend/src/mock/handlers/master-category.ts、master-material.ts；AGENTS.md“原型里的数字是示例数据”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const s = statOf('字典规模：标准品名'); return s ? [['数值', s.querySelector('.value')], ['脚注', s.querySelector('.foot')]] : []`))
    },
  },
  {
    id: 'non-steel-category',
    scopes: ['page', ...MAINTAIN_TABS],
    title: '全品类总览多一行“配套辅材”，主数据维护左边的品类树多一个“配套辅材”节点：原型这两处只有 8 个钢材大类，工程是接口给的全部 9 个大类',
    reason: '品类树接口给出全部大类，配套辅材（非钢材，按数量统计）也有自己的标准化深度、映射率、牌号和品牌要维护；原型在“品名归属与计量单位”“大类变更”“生产厂家与品牌”里也列了它，只是总览和品类树的示例数据里没有。照接口全部列出，非钢材的那一行标着“非钢材”。这一条写进了 T-M1-13 的待确认问题。',
    ref: 'contracts 里 listCategories 返回的 Category.steel；docs/prd/07 PG-O07“全品类总览：每个大类一行”；T-M1-13 汇报“自行决定的事项”和待确认问题',
    async apply(_proto, project) {
      await project.evaluate(`(() => {
        ${PAGE_HELPERS}
        rowsIn(${tableOf(OVERVIEW)}).filter((tr) => firstOf(tr) === '配套辅材').forEach((tr) => tr.remove())
        const card = cardOf(${JSON.stringify(MAINTAIN)})
        Array.from(card ? card.querySelectorAll('.el-tree > .el-tree-node') : []).filter((n) => clean(n.querySelector('.node > span')?.textContent) === '配套辅材').forEach((n) => n.remove())
      })()`)
    },
  },
  {
    id: 'overview-no-api',
    scopes: ['page'],
    title: '全品类总览里“上线门槛”一列：原型是示例（达标 门槛 95%……），工程写“—”',
    reason: '上线门槛还没有定参数，也没有接口。这一列照原型画出来，取值写“—”。“最细披露粒度”一列 T-M1-14 接上了分品类披露粒度（T-M4-03），不再抹平，两边照样比。',
    ref: 'contracts 里 Category 没有上线门槛；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cellsOf(${tableOf(OVERVIEW)}, [9])`))
    },
  },
  {
    id: 'template-version',
    scopes: ['page'],
    title: '统计维度模板表的“版本”列：原型每行是“DT-V1　2026-11-01 生效”，工程写“—”',
    reason: '模板的版本号和生效日期现在没有接口（统计维度的接口不给模板的版本，主数据变更流程 T-M1-05 交付的接口里也没有）。这一列的内容短了，表是按内容分配列宽的，别的列跟着差零点几个像素。',
    ref: 'contracts 里 DimensionTemplate 只有 templateCode、name、dims、rollup；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cellsOf(${tableOf(DIM)}, [6])`), true)
    },
  },
  {
    id: 'template-path-note',
    scopes: ['page'],
    title:
      '统计维度模板表“披露层级路径”一列，路径下面的那句话：板材、管材原型多半句（“（业务方 2026-11-26 反馈）……样本不足的宽度并入……需求文档 V0.10 的 N-62 待修订”），型材原型多一句“未开放取值或未到单规格的品名只用‘规格段 × 段 → 规格段 → 品名’”',
    reason:
      '原型这句话是写死在示例数据里的，里面有需求修订过程的记录（哪天谁反馈、需求文档哪一条待修订），不是页面该有的内容；接口不给路径的备注，也不给型材未开放取值时走的那条路径。工程只写能由接口里的维度定义推出来的：只有一个维度的模板写“单维度模板，只有这一条路径”（和原型一样），两个维度都按实际取值披露的写“不分段：厂家直接看……”，有并存层级的写并存层级那一句。板材那一行原型的话长，多折一行，行更高。',
    ref: 'contracts 里 DimensionTemplate.rollup、DimensionDef.discloseMode；docs/prototype/admin/master-category.html 里 PATHS 的 note',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cellsOf(${tableOf(DIM)}, [3])`), true)
    },
  },
  {
    id: 'category-change-no-api',
    scopes: ['page'],
    title: '大类变更表的四列（以它为资格大类的厂家、申报经营它的下游企业、在用的导出文件、定时任务）：原型是示例数，工程写“—”；表下面的小字原型是“家数和文件数为示例。……”，工程是“……现在没有接口，写‘—’……”',
    reason: '这四个数现在没有接口：主数据变更流程（T-M1-05）的权限影响评估是针对一张变更单算受影响的厂家和下游企业，不给“每个大类现在有多少”的数；导出文件、定时任务的数它也不给。写“—”的格子用灰色。表下面那句话的后半句（“提交的大类变更出现在下面的‘草稿与待复核的变更’里。”）两边一样，前半句原型说的是它的示例数据。',
    ref: 'contracts 里没有按大类统计厂家数、下游企业数、导出文件数、定时任务数的操作；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cellsOf(${tableOf(CATCHG)}, [4, 5, 6, 7])`), true)
      await copyText(proto, project, pick(`const c = cardOf(${JSON.stringify(CATCHG)}); return c ? Array.from(c.querySelectorAll(':scope > div.small.muted.mt8')).map((el, i) => [String(i), el]) : []`))
    },
  },
  {
    id: 'scope-text',
    scopes: ['page', 'dlg-scope'],
    title:
      '品类受理范围：原型两栏是成段的文字（受理“钢材成品：建筑钢材、热轧板卷……”等 4 条，不受理“钢坯及原料……”等 3 条），工程“受理”一栏按大类逐个列出（9 条），“不受理”一栏写“品类树里没有不受理的大类”；下面的说明原型多一句“近 7 日范围外拒收 2.4 万行，涉及 318 家企业，主要为钢坯与废钢。”；“维护范围”弹窗里两个文本框的初始内容跟着不同',
    reason: '受理范围的那几段文字、范围外拒收的统计现在没有接口：品类树只给出每个大类在不在受理范围内。工程按品类树把已受理的大类和它的品名列出来，不编不受理的范围和拒收的数。工程“受理”一栏条目多，卡片更高。',
    ref: 'contracts 里 Category.accepted；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`const c = cardOf(${JSON.stringify(SCOPE_CARD)}); return c ? [...Array.from(c.querySelectorAll('.scope-col ul')).map((el, i) => ['栏' + i, el]), ...Array.from(c.querySelectorAll(':scope > .tip-box')).map((el, i) => ['说明' + i, el])] : []`),
      )
      await copyValues(proto, project, pick(`return dialog ? Array.from(dialog.querySelectorAll('textarea')).map((el, i) => [String(i), el]) : []`))
    },
  },
  {
    id: 'brand-note',
    scopes: ['page'],
    title: '生产厂家与品牌表下面的说明：原型在“不同大类的同名品牌互不相干”后面多一个括号“（如上表两个‘鲁中’）”',
    reason: '括号里的话指的是原型示例数据里的两行；表里的品牌是接口给的，不一定有同名的两行，这半句不写。',
    ref: 'AGENTS.md“原型里的企业名是示例数据，不要写死”；T-M1-13 汇报“自行决定的事项”',
    async apply(proto) {
      await proto.evaluate(`(() => {
        ${PAGE_HELPERS}
        const c = cardOf(${JSON.stringify(BRAND)})
        if (!c) return
        const walker = document.createTreeWalker(c, NodeFilter.SHOW_TEXT)
        for (let n = walker.nextNode(); n; n = walker.nextNode()) if (n.textContent.includes('（如上表两个“鲁中”）')) n.textContent = n.textContent.replace('（如上表两个“鲁中”）', '')
      })()`)
    },
  },
  {
    id: 'pend-sample',
    scopes: ['page'],
    title:
      '草稿与待复核的变更里的变更单：原型是一张示例（MDC-1124-002，披露粒度的调整，待复核），工程是 mock 里的两张（自己的草稿 MDC-1124-004，按钮是“继续编辑”“放弃”；别人提交的待复核 MDC-1124-003，按钮是“复核通过”“驳回”）；工程的变更单在提交以后多写“生效日期”和“查看影响评估”',
    reason:
      '原型的那一张示例是披露粒度的调整：披露粒度的变更在工程里走参数中心的复核（T-M4-03），不是主数据变更单，不会出现在这里。mock 的两张是照主数据变更流程的状态（SM-25）给的：草稿一张、待复核一张，单号接着原型的往下排。生效日期是变更单上有的字段；“查看影响评估”是复核的人要看的（影响评估随变更单保存，MD-29），原型的示例行上没有画这个入口，写进了 T-M1-14 汇报“自行决定的事项”。抹平的办法：工程去掉草稿那一张，待复核那一张里的文字换成原型的；状态标签、两个按钮和这一行的位置、尺寸照样比。',
    ref: 'frontend/src/mock/handlers/master-change.ts 头上的说明；contracts 里 MasterChangeSummary（effectiveDate、status）；docs/prd/07 PG-O07 规则（MD-29）',
    async apply(proto, project) {
      await project.evaluate(`(() => {
        ${PAGE_HELPERS}
        const c = cardOf(${JSON.stringify(PEND)})
        Array.from(c ? c.querySelectorAll('.pend-item') : []).filter((el) => clean(el.querySelector('.el-tag')?.textContent) !== '待复核').forEach((el) => el.remove())
      })()`)
      await copyFromProto(proto, project, pick(`const c = cardOf(${JSON.stringify(PEND)}); return c ? Array.from(c.querySelectorAll('.pend-item .bd')).map((el, i) => [String(i), el]) : []`))
    },
  },
  {
    id: 'queue-no-api',
    scopes: ['page'],
    title:
      '待映射队列：原型表里是 22 行示例（每行有选择框、“确认”“改选”），工程的表是空的，写着“待映射队列现在没有接口……”；“只看置信度不低于 90%”原型可勾，工程不可勾；表下面的说明原型开头多一句“原型展示 22 条示例（全平台积压 1,246 项）。”',
    reason:
      '待映射队列（企业上传的原文、出现企业数、影响行数、系统推荐的标准值和置信度，以及确认、改选、批量确认）等“标准化与映射”（T-M2-09），现在没有接口，不编示例行。标题栏、筛选、表头（连同选择框一列）照原型画出来，表里说明原因；没有行可筛，置信度的筛选不可勾。说明开头那一句说的是原型自己的示例数据。抹平的办法是两边的表都收成只剩表头，说明换成原型的文字。',
    ref: 'contracts/openapi/sdp-biz-api.yaml 里没有待映射队列的操作；docs/dev/tasks/M2.md T-M2-09；T-M1-14 汇报“等接口的缺口”',
    async apply(proto, project) {
      await headerOnly(proto, project, tableOf(QUEUE))
      await copyText(proto, project, pick(`const c = cardOf(${JSON.stringify(QUEUE)}); return c ? Array.from(c.querySelectorAll('.tbl-foot > span')).map((el, i) => [String(i), el]) : []`))
      await enableLikeProto(proto, project, pick(`const c = cardOf(${JSON.stringify(QUEUE)}); return c ? Array.from(c.querySelectorAll('.card-title .el-checkbox')).map((el) => [clean(el.textContent), el]) : []`))
    },
  },
  {
    id: 'log-rows',
    scopes: ['page'],
    title: '主数据变更日志的行：原型是 9 行示例（对象写“管材 · 标准化深度”、带字典版本号 MD-2026.11.x），工程也是 9 行，但内容是 mock 里品类、材质、统计维度三份日志合起来的，“字典版本”一列写“—”',
    reason: '日志的内容是 mock 自己的示例（三个后端任务各写了一份日志，页面按时间合在一起，取最近的）；字典版本号现在没有接口。两边的行对不上，抹平的办法是两边都收成只剩表头；行里每一格的样子看截图，列宽和表头一起比。',
    ref: 'contracts 里 listCategoryChangeLogs、listMaterialChangeLogs、listDimensionChangeLogs；frontend/src/mock/handlers/master-*.ts；T-M1-13 汇报“自行决定的事项”',
    async apply(proto, project) {
      await headerOnly(proto, project, tableOf(LOGS))
    },
  },

  /* ---------- “品名归属与计量单位”“分段字典”页签 ---------- */
  {
    id: 'second-dim-sample',
    scopes: ['dim-unit'],
    title: '型材第二维度表：原型多一行“T 型钢（新增品名，尚未配置）”；“版本”一列原型是“SD-2026.11”，工程是“V1”；公斤段的例子原型写“20a 工字钢 理重……”，工程写“20a 理重……”',
    reason: '都是示例数据不同：mock 的品类树里没有尚未配置第二维度的品名；版本号接口给的是一个整数，页面写成“V1”；理论重量表里的型号接口给的是“20a”，原型的示例把品名也写在型号里。',
    ref: 'contracts 里 DimensionProductDim.bandVersionNo、DimensionTheoryWeight.modelCode；frontend/src/mock/handlers/master-dimension.ts；AGENTS.md“原型里的数字、名称是示例数据”',
    async apply(proto, project) {
      await removeOn(proto, pick(`return rowsIn(${tableOf(DIM, 3)}).filter((tr) => firstOf(tr).startsWith('T 型钢')).map((tr) => ['行', tr])`))
      await copyFromProto(proto, project, pick(`return cellsOf(${tableOf(DIM, 3)}, [4, 6])`), true)
    },
  },
  {
    id: 'val-order',
    scopes: ['dim-val'],
    title: '标准取值表里行的先后：原型把“焊管 · 壁厚”排在第三行（热轧卷板两行的后面、热轧带钢的前面），工程按品类树的顺序，焊管和管材的其他品名排在一起（冷轧及涂镀各品名的后面）',
    reason:
      '原型这张表的先后是它的示例数据写出来的顺序：先写了热轧卷板、焊管两个品名的取值，其余品名是后来由另一段代码按品类补进去的，所以焊管排在了板材中间，没有业务上的含义。工程按品类树（大类、品名）的顺序列，同一个大类的品名排在一起。别的行两边的先后一样。抹平的办法是把原型的行按工程的先后重新排一遍，每一行的内容照样比。',
    ref: 'docs/prototype/assets/js/mock.js 里 VAL_TBL 先写两个品名、applyFlat 再补其余；contracts 里 listCategories 的顺序；T-M1-14 汇报“自行决定的事项”',
    async apply(proto, project) {
      const keyOf = `(tr) => clean(tr.children[0]?.textContent) + '/' + clean(tr.children[1]?.textContent)`
      const order = (await project.evaluate(`(() => { ${PAGE_HELPERS}; const k = ${keyOf}; return rowsIn(${tableOf(DIM)}).map(k) })()`)) as string[]
      await proto.evaluate(
        ([src, keys]) => {
          const rows = new Function(src)() as [string, HTMLElement][]
          const parent = rows[0]?.[1].parentElement
          if (!parent) return
          const at = (k: string): number => (keys.includes(k) ? keys.indexOf(k) : keys.length)
          for (const [, tr] of [...rows].sort((a, b) => at(a[0]) - at(b[0]))) parent.appendChild(tr)
        },
        [pick(`const k = ${keyOf}; return rowsIn(${tableOf(DIM)}).map((tr) => [k(tr), tr])`), order] as const,
      )
    },
  },
  {
    id: 'val-version',
    scopes: ['dim-val'],
    title: '标准取值表的“版本”一列：原型每行是“SV-2026.11　2026-11-01 生效 · 共 N 个取值”，工程是“—　共 N 个取值”',
    reason: '取值表的版本号和生效日期现在没有接口（统计维度的接口给取值，不给取值表的版本），写“—”；有几个取值是数出来的，两边一样。原型这一格折成三行，行更高。',
    ref: 'contracts 里 DimensionProduct.values 没有版本；T-M1-14 汇报“等接口的缺口”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return rowsIn(${tableOf(DIM)}).map((tr) => [clean(tr.children[0]?.textContent) + '/' + clean(tr.children[1]?.textContent), tr.children[3]]).filter(([, el]) => el)`), true)
    },
  },
  {
    id: 'val-example-tags',
    scopes: ['dim-val', 'dim-open'],
    title: '页签上面蓝色说明里的小标签：标准取值表原型多一个“取值为示例，最终内容由品类业务人员给出并评审”，品名披露粒度原型多一个“首批开放的品名为示例”',
    reason: '这两个标签说的是原型自己的示例数据。工程里取值表和各品名的披露方式是接口给的，不是示例，不带这个标签。',
    ref: 'AGENTS.md“原型里的数字是示例数据”；contracts 里 getDimensionProduct、listDimensionTemplates',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`const c = cardOf(${JSON.stringify(DIM)}); return c ? Array.from(c.querySelectorAll('.el-tab-pane')).filter(shown).flatMap((pane) => Array.from(pane.querySelectorAll(':scope > div > .tip-box, :scope > .tip-box')).map((el, i) => ['说明' + i, el])) : []`))
    },
  },
  {
    id: 'val-candidates',
    scopes: ['dim-val'],
    title:
      '候选取值清单：原型 8 行示例（有上传企业数、占比、建议，企业数不到门槛的“纳入取值表”不可点），工程 1 行（mock 里的候选取值 6.5，三列写“—”）；标题栏原型多“统计窗口：近 90 天”和右边的“纳入门槛：上传过该数值的企业不少于 8 家（示例参数）”',
    reason:
      '候选取值是接口给的（统计维度接口里状态是“候选”的取值），mock 里只有热轧卷板厚度 6.5 这一个。上传过某个数值的企业数、占该维度量的比例、建议、统计窗口和纳入门槛现在没有接口（要等上传数据的统计，“标准化与映射”T-M2-09）：三列写“—”，标题栏不写窗口和门槛；够不够纳入由后端在影响评估时判断，所以“纳入取值表”不按企业数置灰。两边的行对不上，抹平的办法是两边的表都收成只剩表头，标题栏换成原型的；行的样子看截图，三个按钮在 e2e/tests/master-category.spec.ts 里看。',
    ref: 'contracts 里 DimensionValue.status=candidate，没有企业数、占比、门槛；frontend/src/mock/handlers/master-dimension.ts；T-M1-14 汇报“等接口的缺口”',
    async apply(proto, project) {
      await headerOnly(proto, project, tableOf(DIM, 2))
      await copyFromProto(proto, project, pick(`const c = cardOf(${JSON.stringify(DIM)}); return c ? Array.from(c.querySelectorAll('.card-title')).filter(shown).filter((el) => clean(el.textContent).startsWith('候选取值清单')).map((el) => ['候选', el]) : []`))
    },
  },
  {
    id: 'open-fine-products',
    scopes: ['dim-open'],
    title: '品名披露粒度的表：原型多三行（螺纹钢、H 型钢、角钢，已配置单规格、带“配置”按钮），工程只有管材、板材的 13 个不分段的品名',
    reason:
      '表里除了不分段的品名，只列已经到单规格（L5）的品名。品类树接口给每个品名现在的标准化深度，mock 的品类树里没有到 L5 的品名（建筑钢材、型钢现在到 L4 规格段），所以没有这三行；原型的三行是它自己的示例。原型这三行的披露层级路径长，把那一列撑宽了。有到 L5 的品名时这一行怎么画（规格到实际取值、公斤数和负差率只到段、“配置”不可点）是组件测试在看。抹平的办法是原型去掉这三行。',
    ref: 'contracts 里 CategoryProduct.depth；frontend/src/mock/handlers/master-category.ts；frontend/tests/views/master-category.values.test.ts“已到单规格的其他品名也列出来”',
    async apply(proto) {
      await proto.evaluate(`(() => {
        ${PAGE_HELPERS}
        rowsIn(${tableOf(DIM)}).filter((tr) => ['螺纹钢', 'H 型钢', '角钢'].some((n) => firstOf(tr).startsWith(n))).forEach((tr) => tr.remove())
      })()`)
    },
  },
  {
    id: 'open-combo-text',
    scopes: ['dim-open'],
    title: '品名披露粒度“可组合的最细粒度”一列：原型写“地区到市、时间到旬　设了宽度条件时，示例参数”，工程写“地区到地级市、时间到旬　设了宽度条件时”',
    reason: '这一列是分品类披露粒度接口（T-M4-03）里品名以下层级可组合的最细地区和整周期，是现行的参数，不是示例，不写“示例参数”；地区的叫法用接口选项里的名称“地级市”（和全品类总览、配置披露粒度弹窗一致）。各大类的取值两边一样（mock 取自原型的 M.DIM_OPT.d2Combo）。',
    ref: 'contracts 里 DisclosureGranularityValue.subProductRegion、wholePeriod 和 options 的 label；frontend/src/mock/handlers/disclosure.ts',
    async apply(proto) {
      /* 只把原型这一列里的叫法和“示例参数”几个字改掉，取值不动：两边的取值照样比 */
      await proto.evaluate(`(() => {
        ${PAGE_HELPERS}
        for (const [, td] of cellsOf(${tableOf(DIM)}, [5])) {
          const walker = document.createTreeWalker(td, NodeFilter.SHOW_TEXT)
          for (let n = walker.nextNode(); n; n = walker.nextNode()) n.textContent = n.textContent.replace('地区到市', '地区到地级市').replace('，示例参数', '')
        }
      })()`)
    },
  },
  {
    id: 'norm-tolerance',
    scopes: ['dim-norm'],
    title: '规格归一里“调整容差”按钮：原型可点，工程不可点',
    reason: '外径匹配容差是平台参数（ingest.outerDiameterToleranceMm），不在主数据变更流程的操作里；页面显示现在生效的值，调整的入口没有接口，按钮照原型画出来，不可点，下面一行说明原因（说明那一行由“工程多出来的说明”抹平）。写进了 T-M1-14 的待确认问题。',
    ref: 'contracts 里 MasterChangeOpKind 的 28 种操作；getDimensionNormRules 返回的 tolerance；T-M1-14 汇报“等接口的缺口”',
    async apply(proto, project) {
      await enableLikeProto(proto, project, pick(`const c = cardOf(${JSON.stringify(DIM)}); return c ? Array.from(c.querySelectorAll('.card-title button')).filter(shown).map((b) => [clean(b.textContent), b]) : []`))
    },
  },
  {
    id: 'norm-queue-no-api',
    scopes: ['dim-norm'],
    title: '规格归一里“待归一的规格写法”：原型表里是 6 行示例（带“新增为标准规格”“确认按哪一种处理”“登记外径写法”“纳入取值表”“忽略”），工程的表是空的，写着“待归一的规格写法还没有接口……”',
    reason: '没有自动对上的规格写法、涉及的企业数等“标准化与映射”（T-M2-09）给出队列以后才有，现在没有接口，不编示例行；处理的入口跟着队列一起做（“新增标准规格”“新建合并组”“公称口径对照的编辑”这三个不靠队列的入口在上面两张表里，已经接上）。抹平的办法是两边的表都收成只剩表头。',
    ref: 'contracts/openapi/sdp-biz-api.yaml 里没有待归一队列的操作；docs/dev/tasks/M2.md T-M2-09；T-M1-14 汇报“等接口的缺口”',
    async apply(proto, project) {
      await headerOnly(proto, project, tableOf(DIM, 3))
    },
  },
  {
    id: 'band-kind',
    scopes: ['dim-band'],
    title: '分段字典里工字钢“规格段”一行的“类型”：原型写“规格归组”，工程写“连续分段”',
    reason: '原型的类型是按模板写死的（板材以外的第一维度一律写“规格归组”）；接口给出每个维度的分段是按数值切的还是按规格归组的，mock 里工字钢的规格段是按数值切的（10–16、18–25……），页面照接口写。',
    ref: 'contracts 里 DimensionProductDim.bandKind（cut、group、ratio）；docs/prototype/admin/master-category.html 第 1520 行',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cellsOf(${tableOf(DIM)}, [2])`), true)
    },
  },
  {
    id: 'band-version',
    scopes: ['dim-band', 'dlg-ed-band', 'dlg-ed-group'],
    title: '分段字典右上角的版本：原型是“当前版本 BD-2026.11（2026-11-01 生效）　上一版本 BD-2026.08　已失效版本保留最近 2 个用于历史数据回看”，工程是“当前版本 V1（2026-11-01 生效）　上一版本 —　已失效的版本保留着用于历史数据回看”；分段点编辑器上面一行的“当前版本”跟着不同',
    reason: '版本号接口给的是一个整数，页面写成“V1”，原型是它自己的示例编号；上一版本、已失效的版本保留几个现在没有接口，上一版本写“—”，保留几个不写数。',
    ref: 'contracts 里 DimensionProductDim.bandVersionNo、bandEffectiveDate；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`const pane = cardOf(${JSON.stringify(DIM)})?.querySelector('#pane-band'); return [
          ['页签里', dialog ? null : pane?.querySelector(':scope > .row > span:last-child')],
          ['编辑器里', dialog ? Array.from(dialog.querySelectorAll('.el-dialog__body .row')).find((el) => el.textContent.includes('当前版本')) : null],
        ].filter(([, el]) => el)`),
      )
    },
  },

  /* ---------- 主数据维护的另外四个页签 ---------- */
  {
    id: 'spec-attrs-no-api',
    scopes: ['mt-spec'],
    title: '规格属性模板：原型表里有两行（直径、长度），“编辑属性模板”可点；工程表是空的，写着“规格属性模板……还没有接口”，按钮不可点',
    reason: '规格属性模板（属性、单位、取值范围、文本解析）现在没有读的接口，也没有任务认领，写进了 T-M1-13 的待确认问题。表头照原型画出来，表里说明原因，按钮不可点。抹平的办法是两边都收成只剩表头。',
    ref: 'contracts 里没有规格属性模板的操作；T-M1-13 汇报“缺的接口”和待确认问题',
    async apply(proto, project) {
      await headerOnly(proto, project, tableOf(MAINTAIN))
      await enableLikeProto(proto, project, pick(`const c = cardOf(${JSON.stringify(MAINTAIN)}); return c ? Array.from(c.querySelectorAll('button')).filter(shown).map((b) => [clean(b.textContent), b]) : []`))
    },
  },
  {
    id: 'spec-scheme-values',
    scopes: ['mt-spec'],
    title: '规格段方案的两个取值：方案版本原型“V1.3（已启用）”，工程“V1（2026-11-01 生效）”；评审状态原型“已通过品类业务人员评审”，工程“—”',
    reason: '方案版本是接口给的版本号和生效日期（mock 里是 V1、2026-11-01）；评审状态现在没有接口。',
    ref: 'contracts 里 DimensionProductDim.bandVersionNo、bandEffectiveDate；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`const c = cardOf(${JSON.stringify(MAINTAIN)}); return c ? Array.from(c.querySelectorAll('.kv dt')).filter(shown).filter((dt) => ['方案版本', '评审状态'].includes(clean(dt.textContent))).map((dt) => [clean(dt.textContent), dt.nextElementSibling]) : []`),
        true,
      )
    },
  },
  {
    id: 'compat-rows',
    scopes: ['mt-compat'],
    title: '兼容性规则的行：原型 4 行（两个合法牌号各带规格范围“直径 6–50（枚举） mm；长度 6–12 m”，一个不合法牌号，一行“超出上述取值范围”），工程 4 行（一行“超出规格属性的取值范围”，两个合法牌号规格范围写“任意”，一个不合法牌号）',
    reason: '规则是接口给的（mock 里螺纹钢的四条），顺序按接口返回的；规格取值范围也是接口给的一句说明，不限规格的规则写“任意”（mock 里两条合法组合都不限规格，原型的示例写的是规格属性的取值范围）。两边的行对不上，抹平的办法是两边都收成只剩表头；行的样子看截图。',
    ref: 'contracts 里 getCategoryProduct 返回的 compatRules（CategoryCompatRule）；frontend/src/mock/handlers/master-category.ts',
    async apply(proto, project) {
      await headerOnly(proto, project, tableOf(MAINTAIN))
    },
  },
  {
    id: 'unit-formula-no-api',
    scopes: ['mt-unit'],
    title: '计量单位与理论重量换算表的两列：常用计量单位原型“吨、件（捆）”，工程“吨”；理论重量换算规则原型是公式的文字，工程写“—”',
    reason: '品名常用的计量单位（件、捆）和换算公式的文字现在没有接口；接口只给品名的计量类型和非钢材品名的数量单位，钢材按吨。原型第一行的公式长，折成两行，行更高。',
    ref: 'contracts 里 CategoryProduct.measureType、quantityUnit；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cellsOf(${tableOf(MAINTAIN)}, [2, 3])`))
    },
  },
  {
    id: 'quality-rules-no-api',
    scopes: ['mt-rules'],
    title: '分品类质量规则集：原型表里有 6 行示例，工程表是空的，写着“分品类质量规则集还没有接口”',
    reason: '质量规则集等“数据校验与隔离”（T-M2-10），现在没有接口。表头照原型画出来，表里说明原因。抹平的办法是两边都收成只剩表头。',
    ref: 'contracts 里没有质量规则集的操作；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await headerOnly(proto, project, tableOf(MAINTAIN))
    },
  },

  /* ---------- 弹窗 ---------- */
  {
    id: 'grain-interface-options',
    scopes: ['dlg-grain'],
    title: '配置披露粒度弹窗：“最细时间”工程多一个“周”（原型是日、旬、月）；下面工程多一行“品名以下层级可组合的最细地区、整周期不在这里改……现在的配置：……”',
    reason:
      '选项是分品类披露粒度接口（T-M4-03）给的：最细时间有日、周、旬、月四档，页面照接口列出，不自己去掉一档。一条披露粒度的配置有五项，这个弹窗（照原型）只改前三项，另外两项（品名以下层级可组合的最细地区、整周期）提交时原样带回，所以写一行说明它们现在的值和在哪里改。',
    ref: 'contracts 里 DisclosureGranularityOptions.finestTime、DisclosureGranularityValue 的五项；T-M1-14 汇报“自行决定的事项”',
    async apply(_proto, project) {
      await project.evaluate(`(() => {
        ${PAGE_HELPERS}
        if (!dialog) return
        Array.from(dialog.querySelectorAll('.el-radio-button')).filter((el) => clean(el.textContent) === '周').forEach((el) => el.remove())
        dialog.querySelectorAll('[data-role="grain-rest"]').forEach((el) => el.remove())
      })()`)
    },
  },
  {
    id: 'cc-notify-all',
    scopes: ['dlg-cc'],
    title: '大类变更弹窗“提前通知”里的“全部厂家公告”：原型可勾，工程不可勾',
    reason: '变更单的提交接口只有原因和生效日期，没有“公告范围”这一项；变更生效前通知受影响的厂家和下游企业是后端按权限影响评估的名单做的。这个选项照原型画出来，不可勾，鼠标停上去说明原因。',
    ref: 'contracts 里 MasterChangeSubmitRequest（reason、effectiveDate、recalcRequested、impactAcked）；T-M1-14 汇报“等接口的缺口”',
    async apply(proto, project) {
      await enableLikeProto(proto, project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-checkbox')).map((el) => [clean(el.textContent), el]) : []`))
    },
  },
  {
    id: 'np-alias',
    scopes: ['dlg-np'],
    title: '新增标准品名弹窗的“别名”输入框：原型可填，工程不可填',
    reason: '主数据变更流程的 28 种操作里，新增品名（product_add）没有别名这一项，也没有单独登记品名别名的操作。输入框照原型画出来，不可填，下面一行说明原因（说明那一行由“工程多出来的说明”抹平）。',
    ref: 'contracts 里 MasterChangeOpKind、product_add 的内容；T-M1-14 汇报“等接口的缺口”',
    async apply(proto, project) {
      await enableLikeProto(proto, project, pick(`const item = formItem(dialog, '别名'); return item ? Array.from(item.querySelectorAll('.el-input')).map((el, i) => [String(i), el]) : []`))
    },
  },
  {
    id: 'editor-save-unchanged',
    scopes: EDITORS,
    title: '主数据编辑器刚打开、还没有改动时，底栏的“保存草稿”：原型可点，工程不可点',
    reason: '后端的变更单至少要有一项操作（没有操作的草稿建不了，回 2002），没有改动就没有东西可存，按钮不可点，左边写“还没有修改”。改了以后“保存草稿”“下一步：影响评估”两边都可点（T-M1-14 接上了主数据变更流程，见 e2e/tests/master-category.spec.ts 和组件测试）。',
    ref: 'contracts 里 MasterChangeDraftRequest.ops（minItems 1）；frontend/src/mock/handlers/master-change.ts“没有操作”的例子',
    async apply(proto, project) {
      await enableLikeProto(proto, project, pick('return footButtons'))
    },
  },
  {
    id: 'depth-check-no-api',
    scopes: ['dlg-depth'],
    title: '提升标准化深度弹窗：前置条件表的“当前情况”“结果”两列原型是示例（“94.6%（门槛 92%，示例参数）”“满足”……），工程只有映射率、待映射积压两个接口给的数，其余写“—”；下面三个影响数原型是示例数，工程写“—”；“提交复核”原型可点，工程不可点',
    reason: '前置条件的检查结果、受影响的企业数、要回补的数据量和时长现在没有接口；门槛还没有定参数。提升深度的提交这一批没有接上：主数据变更流程（T-M1-05）里深度是逐个品名改的，这个弹窗是按大类提升，怎么对应要产品确认（见 T-M1-14 的待确认问题）。原型“结果”一列是标签，行比写“—”的高。',
    ref: 'contracts 里没有影响评估的操作；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cellsOf(${DIALOG_TABLE}, [2, 3])`), true)
      await copyFromProto(proto, project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.impact > div b')).map((el, i) => [String(i), el]) : []`))
      await enableLikeProto(proto, project, pick('return footButtons'))
    },
  },
  {
    id: 'split-candidates-no-api',
    scopes: ['dlg-split'],
    title: '拆分归口项弹窗：原型列出归口项里出现最多的 4 个原始品名，工程的表是空的，写着“……还没有接口”；“规格属性模板”一栏原型是“沿用‘焊管’的模板（外径、壁厚）”，工程是“沿用‘焊管’的模板”',
    reason: '归口项里的原始品名和它们的行数等“标准化与映射”（T-M2-09）；规格属性模板有哪些属性现在没有接口，括号里的属性名写不出来。抹平的办法是两边的表都收成只剩表头。',
    ref: 'contracts 里没有归口项明细和规格属性模板的操作；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await headerOnly(proto, project, DIALOG_TABLE)
      await copyFromProto(proto, project, pick(`const i = formItem(dialog, '规格属性模板'); return i ? Array.from(i.querySelectorAll('.el-select__selection')).map((el, n) => [String(n), el]) : []`))
    },
  },
  {
    id: 'template-editor-paths',
    scopes: ['dlg-ed-tpl'],
    title: '模板编辑器：模板名称下面原型写“模板键名 板材”，工程写的是接口里的模板编码；披露层级路径原型列出几条可选的合法路径（每条下面带备注），工程只列出现在用的一条',
    reason: '模板键名照接口的 templateCode 写；可以改选的其他合法路径和它们的备注现在没有接口（主数据变更流程的 28 种操作里没有改模板定义的），只列在用的一条，下面说明原因。',
    ref: 'contracts 里 DimensionTemplate.templateCode、rollup；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(
        proto,
        project,
        pick(`return [
          ...Array.from(formItem(dialog, '模板名称')?.querySelectorAll('.el-form-item__content > span, .el-form-item__content > div.small') ?? []).map((el, i) => ['键名' + i, el]),
          ['路径', formItem(dialog, '披露层级路径')?.querySelector('.el-form-item__content')],
        ].filter(([, el]) => el)`),
      )
    },
  },
  {
    id: 'second-dim-editor-entry',
    scopes: ['dlg-ed-sec'],
    title: '型材第二维度编辑器：原型开的是“T 型钢”，工程开的是“工字钢”',
    reason: '原型只有尚未配置的品名（示例里的 T 型钢）能点“去配置”打开编辑器，已配置的品名在表里改下拉框是直接提交；mock 里没有尚未配置的品名，工程在表里改下拉框是打开这个编辑器（提交要填原因和生效日期、经另一人复核，不在表里直接提交）。两边开出来的是同一个表单，品名不同。',
    ref: 'docs/prd/07 PG-O07 规则“全部对象的编辑流程统一为：保存草稿 → 影响评估 → 填写原因和生效日期后提交 → 另一人复核”（MD-29）；T-M1-13 汇报“自行决定的事项”和待确认问题',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return dialog ? [['标题', dialog.querySelector('.el-dialog__title')], ['品名', formItem(dialog, '品名')?.querySelector('.el-form-item__content')]].filter(([, el]) => el) : []`))
    },
  },
  {
    id: 'band-first-open',
    scopes: ['dlg-ed-band'],
    title: '分段点编辑器（碳结钢的规格段）：首段原型有起点（16），右边写“Φ16–50　大于等于 16，小于 55”“首段从 16 起”；工程首段写“不设起点（开口）”，右边写“小于 55”“首段开口”',
    reason: '接口里一个维度的各段首尾相接、盖住全部取值：第一段没有下界，最后一段没有上界（mock 的分段上下界照后端的口径补的）。原型的示例第一段有起点，比起点小的值没有段可归。',
    ref: 'contracts 里 DimensionBand.lower、upper（null 表示开口）；backend 里分段的首段下界为空；T-M1-13 汇报“自行决定的事项”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return cellsOf(${DIALOG_TABLE}, [2]).slice(0, 1)`), true)
      await copyValues(proto, project, pick(`return cellsOf(${DIALOG_TABLE}, [2]).slice(0, 1).flatMap(([, td]) => Array.from(td.querySelectorAll('input.el-input__inner')).map((el, i) => [String(i), el]))`))
      await copyFromProto(proto, project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.seg-line, .chk-line')).map((el, i) => [String(i), el]) : []`), true)
    },
  },
  {
    id: 'brand-owner-no-api',
    scopes: ['dlg-ed-brand'],
    title: '品牌编辑器“关联的购买主体”：原型是可以选的下拉框，工程不可改，下面多一行说明',
    reason: '可以关联的购买主体（已取得厂家资格的）现在没有可供选择的接口（主数据变更流程能提交“改品牌归属”，但没有列出可选购买主体的读接口），只显示已经关联的那一个，不可改。',
    ref: 'contracts 里 MillBrand.ownerName；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await enableLikeProto(proto, project, pick(`const i = formItem(dialog, '关联的购买主体'); return i ? Array.from(i.querySelectorAll('.el-select, .el-select__wrapper, .el-input, .el-input__wrapper, input')).map((el, n) => [String(n), el]) : []`))
    },
  },
  {
    id: 'brand-mill-placeholder',
    scopes: ['dlg-ed-brand'],
    title: '品牌编辑器“所属的生产厂家”输入框的占位文字：原型是“生产厂家的标准名，如 华固连接件制造”，工程是“生产厂家的标准名”',
    reason: '“华固连接件制造”是原型示例数据里的厂家名。示例数据不写死在页面里，前端的产物检查（frontend/scripts/check-dist.mjs）也不许示例企业名进正式产物，所以占位文字不带这个例子。',
    ref: 'AGENTS.md“示例数据不写死”；frontend/scripts/check-dist.mjs 的 SAMPLE_MARKERS',
    async apply(proto, project) {
      const input = pick(`const i = formItem(dialog, '所属的生产厂家'); return i ? i.querySelector('input') : null`)
      const text = (await project.evaluate(`(() => { const el = (() => { ${input} })(); return el ? el.getAttribute('placeholder') || '' : '' })()`)) as string
      await proto.evaluate(
        ([src, value]) => {
          const el = new Function(src)() as HTMLInputElement | null
          if (el) el.setAttribute('placeholder', value)
        },
        [input, text] as const,
      )
    },
  },
  {
    id: 'publish-no-api',
    scopes: ['dlg-publish'],
    title: '发布字典版本弹窗：上面三行（当前已发布、本次包含、不包含）原型是示例，工程写“—”；版本号、版本说明原型预先填好了，工程是空的；下面的说明工程多一句“……还没有接口……现在点‘发布并下发’不会发布”，底色是橙色（原型是蓝色）；“发布并下发”原型可点，工程不可点（左边写着“请填写：版本号、版本说明”）',
    reason: '已发布的版本、这次发布包含哪些变更、下一个版本号现在都没有接口（等“字典接口与缓存”T-M1-06），不编一个版本号替人填上。弹窗照原型画出来，说明里写清楚现在不会发布，所以用提醒的橙色。',
    ref: 'contracts 里没有字典版本和发布的操作；T-M1-13 汇报“缺的接口”',
    async apply(proto, project) {
      await copyFromProto(proto, project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-descriptions__content')).map((el, i) => ['属性' + i, el]) : []`))
      await copyFromProto(proto, project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-dialog__body .tip-box')).map((el, i) => ['说明' + i, el]) : []`), true)
      await copyValues(proto, project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-form-item input.el-input__inner, .el-form-item textarea')).map((el, i) => [String(i), el]) : []`))
      await removeOn(project, pick(`return dialog ? Array.from(dialog.querySelectorAll('.el-dialog__footer > span')).map((el) => ['请填写', el]) : []`))
      await enableLikeProto(proto, project, pick('return footButtons'))
    },
  },
]

/** 抹平以后还剩下的差异：现在没有。以后有了，要在这里逐条写明原因，比对才通过 */
export interface OpenDifference {
  where: string
  key: string
  prop: string
  note: string
}

export const OPEN_DIFFERENCES: OpenDifference[] = []

/** 没有放进逐元素比对的不同（量不到，或者两边根本不是一个东西），如实列在清单里 */
export const NOT_MEASURED: { title: string; ref: string }[] = [
  {
    title:
      '主数据编辑器的第二步（影响评估）、第三步（填写原因和生效日期，提交）和大类变更弹窗右边的权限影响评估：T-M1-14 接上了，但没有放进和原型的逐元素比对。原型这几处的数是它在浏览器里估算的示例（标着“数值为原型估算”），工程是后端评估的结果，评估项、行数都不一样，逐元素比只会比出数据不同。文字和行为在组件测试（frontend/tests/views/master-category.changes.test.ts）和端到端用例里看；编辑器的三步、大类变更弹窗比的是刚打开的样子',
    ref: 'contracts 里 MasterChangeImpact；docs/prototype/admin/master-category.html 第 948 行“数值为原型估算”；T-M1-14 汇报“没有验证的”',
  },
  {
    title:
      'T-M1-14 做的几个弹窗没有放进和原型的逐元素比对：取值表编辑器、新增标准规格、新建或编辑规格合并组、公称口径对照的编辑、为其他品名新建取值表、候选取值“忽略”的确认框、复核通过和驳回的确认框。它们的表单项、校验和提交在组件测试（master-category.norm.test.ts、master-category.values.test.ts、master-category.changes.test.ts）和端到端用例里看',
    ref: 'T-M1-14 汇报“没有验证的”',
  },
  {
    title: '草稿与待复核的变更里别的状态的变更单（影响评估中、待生效、已驳回、已撤回）和它们的按钮（“撤回”、不可点的“复核”）：原型的示例只有一张待复核的，比的是待复核那一张；别的状态在组件测试和端到端用例里看',
    ref: 'docs/prd/07 PG-O07 状态（SM-25）；frontend/tests/views/master-category.changes.test.ts',
  },
  {
    title: '披露粒度没有查看权限时（主数据管理员，后端回 1102）全品类总览那一列和弹窗写“没有权限查看”：原型没有画这个样子；比对用的是超级管理员',
    ref: 'docs/prd/01 第 3.4 节权限矩阵（防反推参数）；OQ-202；e2e/tests/master-category.spec.ts',
  },
  {
    title: '用哪一种分段编辑器：原型看分段的名称里有没有数字（有数字的按数值分段点编辑，没有的按规格归组编辑）；工程看接口给的分段类型，mock 里配置了单规格的品名（螺纹钢、焊管、H 型钢、角钢、钢筋连接套筒）都是按规格归组的。所以螺纹钢、焊管、角钢、钢筋连接套筒的规格段原型开出来是分段点，工程开出来是归组。两种编辑器各比了一个两边一致的品名（碳结钢、H 型钢）',
    ref: 'contracts 里 DimensionProductDim.bandKind；docs/prototype/admin/master-category.html 第 1957–1958 行；T-M1-13 汇报“自行决定的事项”',
  },
  {
    title: '型材第二维度表里改下拉框：原型是直接提交（提示“已提交复核”），工程是打开编辑器；从新增品名一行点“去配置”原型能走到，mock 里没有这样的品名',
    ref: 'docs/prd/07 PG-O07 规则（MD-29）；T-M1-13 待确认问题',
  },
  {
    title: '原型点了有提示、工程现在提交不了的操作：材质别名的“添加”和去掉、提升深度的“提交复核”、拆分归口的“提交复核”（这三样这一批没有接上提交）；拆分、合并、新增大类（接口要的字段原型的表单里没有）。按钮照原型画出来，点了（或不可点时鼠标停上去）说明原因。新增品名、受理范围、品名调到另一个大类的提交 T-M1-14 接上了',
    ref: 'T-M1-14 汇报“等接口的缺口”“自行决定的事项”',
  },
  {
    title: '原型里带“原型”“演示”“模拟”字样的按钮（如“原型：模拟赵启明复核”）是演示用的，工程没有',
    ref: 'AGENTS.md“原型里带‘原型’‘演示’‘模拟’字样的是演示用的”',
  },
  {
    title: '只读的样子：运营专员看不到改数据的按钮和“操作”列；没有这个页面权限的角色进不来（/403）；加载中、出错、空表的样子原型没有画，见 e2e/tests/master-category.spec.ts 和组件测试',
    ref: 'docs/prd/01 第 3.4 节权限矩阵；frontend/src/config/pages.ts',
  },
  {
    title: '只在开发模式出现的两个面板（右下角“开发会话”、左下角“开发设置”）截图和比对时隐藏了',
    ref: 'frontend/README.md“会话从哪里来”',
  },
]
