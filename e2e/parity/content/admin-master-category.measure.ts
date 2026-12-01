/* “全品类主数据工作台”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。
 *
 * 这个页面区块多、弹窗多，所以不是一个元素一个元素地点名，而是按种类量：一个区块（或弹窗）里的
 * 标题栏、页签、表格（表头、每一行每一格）、说明文字、按钮、输入框、标签、属性表、表单项、单选和多选、步骤条、树，
 * 看得见的都量。元素的名字用它自己的文字（表格的行用第一格的文字），两边按名字对应，不靠先后顺序。
 * - 固定的文字（标题、表头、表单标签、说明、按钮）：文字、位置、尺寸、计算样式都比；
 * - 表格的格子：比文字、尺寸和样式（位置跟着行走，不单独比）；
 * - 图标：比画的是不是同一个图形。
 * 另外每个区块（弹窗）里看得见的全部文字连起来再比一次，免得按种类量的时候漏了哪一处。
 * 位置是相对于它所在区块（弹窗）左上角的，区块自己的位置相对于内容区（只比一张卡片的那几部分不比卡片自己的位置）。
 *
 * T-M1-14 做的三个页签（标准取值表、品名披露粒度、规格归一和归一回补批次）和两个区块（草稿与待复核的变更、待映射队列）一样量。
 *
 * 这个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。scope 是比哪一部分：
 *   page                      打开页面的样子（“统计维度模板”页签、“材质（牌号）与别名库”页签）
 *   dim-unit、dim-band、dim-val、dim-open、dim-norm   “统计维度模板、计量单位与分段字典”卡片切到另外五个页签
 *   mt-spec、mt-compat、mt-unit、mt-rules   “主数据维护”卡片切到另外四个页签
 *   dlg-*                     现在开着的弹窗 */
import type { Measured } from '../measure'

export type Scope =
  | 'page'
  | 'dim-unit'
  | 'dim-band'
  | 'dim-val'
  | 'dim-open'
  | 'dim-norm'
  | 'mt-spec'
  | 'mt-compat'
  | 'mt-unit'
  | 'mt-rules'
  | 'dlg-grain'
  | 'dlg-depth'
  | 'dlg-split'
  | 'dlg-cc'
  | 'dlg-scope'
  | 'dlg-np'
  | 'dlg-ed-tpl'
  | 'dlg-ed-unit'
  | 'dlg-ed-unit-ns'
  | 'dlg-ed-sec'
  | 'dlg-ed-band'
  | 'dlg-ed-group'
  | 'dlg-ed-brand'
  | 'dlg-publish'

export function measureCategory(scope: Scope): Measured[] {
  const PROPS = [
    'color', 'backgroundColor', 'fontFamily', 'fontSize', 'fontWeight', 'fontStyle', 'lineHeight', 'letterSpacing', 'textAlign', 'textDecorationLine', 'whiteSpace',
    'paddingTop', 'paddingRight', 'paddingBottom', 'paddingLeft', 'marginTop', 'marginRight', 'marginBottom', 'marginLeft',
    'borderTopWidth', 'borderRightWidth', 'borderBottomWidth', 'borderLeftWidth', 'borderTopStyle', 'borderRightStyle', 'borderBottomStyle', 'borderLeftStyle',
    'borderTopColor', 'borderRightColor', 'borderBottomColor', 'borderLeftColor', 'borderTopLeftRadius', 'borderTopRightRadius', 'borderBottomRightRadius', 'borderBottomLeftRadius',
    'display', 'position', 'flexDirection', 'alignItems', 'justifyContent', 'rowGap', 'columnGap', 'flexGrow', 'flexShrink', 'gridTemplateColumns',
    'opacity', 'boxShadow', 'cursor', 'overflowX', 'overflowY', 'boxSizing', 'verticalAlign',
  ] as const
  type Mode = 'full' | 'size' | 'style'
  const out: Measured[] = []
  const seen = new Set<string>()
  const round = (n: number): number => Math.round(n * 100) / 100
  const clean = (s: string | null | undefined): string => (s || '').replace(/\s+/g, ' ').trim()
  const short = (s: string, n = 14): string => (s.length > n ? s.slice(0, n) + '…' : s)
  const digest = (s: string): string => {
    let h = 2166136261
    for (let i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i)
      h = Math.imul(h, 16777619)
    }
    return '图形#' + (h >>> 0).toString(16)
  }
  const q = (root: ParentNode | null | undefined, sel: string): HTMLElement | null => (root ? root.querySelector<HTMLElement>(sel) : null)
  const shown = (el: Element): boolean => el.getClientRects().length > 0 && getComputedStyle(el).visibility !== 'hidden'
  /** 看得见的（没被收起的页签、没关掉的弹窗里的） */
  const qa = (root: ParentNode | null | undefined, sel: string): HTMLElement[] => (root ? Array.from(root.querySelectorAll<HTMLElement>(sel)).filter(shown) : [])
  const ownText = (el: Element): string =>
    clean(
      Array.from(el.childNodes)
        .filter((n) => n.nodeType === Node.TEXT_NODE)
        .map((n) => n.textContent)
        .join(' '),
    )
  const flag = (key: string, value: unknown): void => {
    let k = key
    for (let i = 2; seen.has(k); i++) k = `${key}#${i}`
    seen.add(k)
    out.push({ key: k, text: String(value), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
  }

  let origin = { x: 0, y: 0 }
  /** text：给了就比文字（null 是不比）；mode：full 比位置和尺寸，size 只比尺寸，style 只比样式 */
  function add(key: string, el: Element | null | undefined, text: string | null = null, mode: Mode = 'full'): void {
    if (!el) return
    let k = key
    for (let i = 2; seen.has(k); i++) k = `${key}#${i}`
    seen.add(k)
    const r = el.getBoundingClientRect()
    const cs = getComputedStyle(el)
    const style: Record<string, string> = {}
    for (const p of PROPS) style[p] = cs[p]
    const rect =
      mode === 'style'
        ? { x: 0, y: 0, w: 0, h: 0 }
        : mode === 'size'
          ? { x: 0, y: 0, w: round(r.width), h: round(r.height) }
          : { x: round(r.x - origin.x), y: round(r.y - origin.y), w: round(r.width), h: round(r.height) }
    out.push({ key: k, text, rect, style })
  }
  const icon = (key: string, el: Element | null | undefined, mode: Mode = 'size'): void => {
    if (el) add(key, el, digest((el.querySelector('svg') || el).innerHTML.replace(/\s+/g, ' ').replace(/ data-v-[0-9a-f]+=""/g, '')), mode)
  }

  /** 输入框、下拉框里现在的样子 */
  const fieldText = (box: HTMLElement): string => {
    const input = box.querySelector<HTMLInputElement | HTMLTextAreaElement>('input, textarea')
    const picked = clean(box.querySelector('.el-select__selected-item:not(.el-select__input-wrapper):not(.is-hidden)')?.textContent)
    const chosen = Array.from(box.querySelectorAll('.el-select__selection .el-tag')).map((t) => clean(t.textContent))
    const holder = input?.getAttribute('placeholder') || clean(box.querySelector('.el-select__placeholder.is-transparent')?.textContent)
    const value = chosen.length ? chosen.join('、') : input && input.value ? input.value : box.querySelector('.el-select__placeholder.is-transparent') ? '' : picked
    return `提示语：${holder || ''}；取值：${value}；不可改：${!!input?.disabled || box.classList.contains('is-disabled')}`
  }

  /** 表格一格里的文字；格子里有输入框的，把框里现在的取值也带上 */
  const cellText = (td: HTMLElement): string => {
    const values = Array.from(td.querySelectorAll<HTMLInputElement>('input.el-input__inner, textarea')).map((i) => i.value)
    return clean(td.textContent) + (values.length ? ` 〔${values.join('｜')}〕` : '')
  }

  /** 一个区块（或弹窗）里看得见的东西，按种类量 */
  function inside(name: string, root: HTMLElement | null): void {
    if (!root) return
    const within = (el: Element, sel: string): boolean => {
      const hit = el.parentElement?.closest(sel)
      return !!hit && root.contains(hit) && hit !== root
    }

    /* 标题栏：卡片的，和卡片里面小节的 */
    for (const bar of qa(root, '.card-title')) {
      const main = q(bar, ':scope > span')
      const title = main ? ownText(main) : ''
      const key = `${name}/标题栏[${title}]`
      add(key, bar)
      add(`${key}/标题`, main, title)
      add(`${key}/小字`, q(main, 'small'), clean(q(main, 'small')?.textContent))
      const right = q(bar, ':scope > .right')
      if (right) {
        add(`${key}/右边`, right, ownText(right))
        for (const b of qa(right, 'button')) {
          add(`${key}/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
          flag(`${key}/按钮[${clean(b.textContent)}]/不可点`, b.hasAttribute('disabled'))
          icon(`${key}/按钮[${clean(b.textContent)}]/图标`, q(b, '.el-icon'))
        }
        for (const t of qa(right, '.el-tag, .ex-tag, .level-tag')) add(`${key}/标签[${clean(t.textContent)}]`, t, clean(t.textContent))
        for (const s of qa(right, '.el-select')) add(`${key}/下拉`, s, fieldText(s))
      }
    }

    /* 页签 */
    for (const item of qa(root, '.el-tabs__item')) {
      add(`${name}/页签[${clean(item.textContent)}]`, item, clean(item.textContent))
      flag(`${name}/页签[${clean(item.textContent)}]/选中`, item.classList.contains('is-active'))
    }

    /* 表格：Element Plus 的和普通的。表头逐格比；每一行按第一格的文字对应，逐格比文字和尺寸 */
    const tables = qa(root, '.el-table, table.plain-table').filter((t) => !within(t, '.el-table, table.plain-table'))
    tables.forEach((tb, n) => {
      const tname = `${name}/表${n + 1}`
      const el = tb.classList.contains('el-table')
      add(tname, tb)
      const heads = el ? qa(tb, '.el-table__header th') : qa(tb, ':scope > thead th')
      heads.forEach((th, i) => add(`${tname}/表头[${clean(th.textContent) || (q(th, '.el-checkbox') ? '选择框' : `第${i + 1}列`)}]`, th, clean(th.textContent)))
      const rows = el ? qa(tb, '.el-table__body tr.el-table__row') : qa(tb, ':scope > tbody > tr')
      flag(`${tname}/行数`, rows.length)
      for (const tr of rows) {
        const cells = qa(tr, ':scope > td')
        const rname = `${tname}/行[${short(clean(cells[0]?.textContent))}]`
        add(rname, tr, null, 'size')
        cells.forEach((td, i) => add(`${rname}/第${i + 1}格`, td, cellText(td), 'size'))
      }
      const empty = q(tb, '.el-table__empty-text')
      if (empty) add(`${tname}/空表说明`, empty, clean(empty.textContent), 'size')
    })

    /* 说明文字：提示框、表下面的说明、成段的小字 */
    for (const note of qa(root, '.tip-box, .tbl-foot, div.small, .empty-block')) {
      if (within(note, 'td, th, .card-title, .tip-box, .el-form-item, .seg-line, .chk-line')) continue
      const text = clean(note.textContent)
      add(`${name}/说明[${short(text, 12)}]`, note, text)
      /* 说明里哪几处是粗体 */
      const bold = Array.from(note.querySelectorAll('b, strong')).map((b) => clean(b.textContent))
      if (bold.length) flag(`${name}/说明[${short(text, 12)}]/粗体`, bold.join('｜'))
    }

    /* 横着排的一行（“品名 … 模板 … 当前版本 …”这样的），不算表格、标题栏、表单、弹窗底栏里的 */
    for (const line of qa(root, '.row')) {
      if (within(line, 'td, th, .card-title, .el-form-item, .el-dialog__footer, .row, .tip-box')) continue
      const text = clean(line.textContent)
      add(`${name}/横排[${short(text, 12)}]`, line, text)
    }

    /* 按钮（表格里的在格子的文字里，标题栏里的上面量过） */
    for (const b of qa(root, 'button')) {
      if (within(b, 'td, th, .card-title, .el-dialog__header, .el-input-number, .el-dialog__footer') || b.classList.contains('el-dialog__headerbtn')) continue
      const text = clean(b.textContent)
      add(`${name}/按钮[${text}]`, b, text)
      flag(`${name}/按钮[${text}]/不可点`, b.hasAttribute('disabled'))
      icon(`${name}/按钮[${text}]/图标`, q(b, '.el-icon'))
    }

    /* 输入框、下拉框、级联、日期、数字框（表格里的不单独量） */
    let fields = 0
    for (const box of qa(root, '.el-input, .el-textarea, .el-select, .el-cascader, .el-input-number, .el-date-editor')) {
      if (within(box, 'td, th, .card-title, .el-select, .el-cascader, .el-input-number, .el-date-editor')) continue
      const label = clean(box.closest('.el-form-item')?.querySelector('.el-form-item__label')?.textContent)
      add(`${name}/输入[${label || `第${++fields}个`}]`, box, fieldText(box))
    }

    /* 标签、单位小牌、维度小牌 */
    for (const t of qa(root, '.el-tag, .unit-pill, .dim-chip, .ex-tag, .level-tag')) {
      if (within(t, 'td, th, .card-title, .el-tabs__item, .el-select, .tip-box, .seg-line, .el-tree')) continue
      add(`${name}/标签[${clean(t.textContent)}]`, t, clean(t.textContent), 'size')
    }

    /* 属性表（dt、dd） */
    for (const dt of qa(root, '.kv dt')) {
      add(`${name}/属性[${clean(dt.textContent)}]/名称`, dt, clean(dt.textContent))
      add(`${name}/属性[${clean(dt.textContent)}]/取值`, dt.nextElementSibling, clean(dt.nextElementSibling?.textContent))
    }

    /* 公共操作弹窗里的属性表 */
    for (const l of qa(root, '.el-descriptions__label')) {
      const label = clean(l.textContent)
      add(`${name}/属性[${label}]/名称`, l, label)
      add(`${name}/属性[${label}]/取值`, l.nextElementSibling, clean(l.nextElementSibling?.textContent))
    }

    /* 表单项、单选、多选、步骤条 */
    for (const item of qa(root, '.el-form-item')) {
      const label = clean(q(item, '.el-form-item__label')?.textContent)
      add(`${name}/表单[${label}]`, item)
      add(`${name}/表单[${label}]/标签`, q(item, '.el-form-item__label'), label)
      const content = q(item, '.el-form-item__content')
      add(`${name}/表单[${label}]/内容`, content, content ? ownText(content) : null)
      for (const s of qa(content, ':scope > span, :scope > div.small, :scope > b')) add(`${name}/表单[${label}]/文字[${short(clean(s.textContent), 10)}]`, s, clean(s.textContent))
    }
    for (const r of qa(root, '.el-radio, .el-radio-button, .el-checkbox')) {
      if (within(r, 'td, th')) continue
      const text = clean(r.textContent)
      add(`${name}/选项[${text}]`, r, text)
      flag(`${name}/选项[${text}]/选中`, r.classList.contains('is-checked') || r.classList.contains('is-active'))
      flag(`${name}/选项[${text}]/不可选`, r.classList.contains('is-disabled'))
    }
    for (const s of qa(root, '.el-step')) {
      const title = clean(q(s, '.el-step__title')?.textContent)
      add(`${name}/步骤[${title}]`, s, title)
      flag(`${name}/步骤[${title}]/状态`, (q(s, '.el-step__head')?.className ?? '').replace(/el-step__head/g, '').trim())
    }

    /* 影响评估的格子、受理范围的两栏、分段点编辑器右边的各段和校验 */
    for (const cell of qa(root, '.impact > div')) {
      const label = clean(q(cell, 'span')?.textContent)
      add(`${name}/影响[${label}]`, cell)
      add(`${name}/影响[${label}]/数`, q(cell, 'b'), clean(q(cell, 'b')?.textContent))
    }
    qa(root, '.scope-col').forEach((col) => {
      const head = clean(q(col, 'h4')?.textContent)
      add(`${name}/范围[${head}]`, col)
      add(`${name}/范围[${head}]/标题`, q(col, 'h4'), head)
      icon(`${name}/范围[${head}]/图标`, q(col, 'h4 .el-icon'))
      for (const li of qa(col, 'li')) add(`${name}/范围[${head}]/项[${short(clean(li.textContent), 12)}]`, li, clean(li.textContent))
    })
    for (const line of qa(root, '.seg-line, .chk-line, .side-panel-title')) add(`${name}/行文[${short(clean(line.textContent), 16)}]`, line, clean(line.textContent))

    /* 草稿与待复核的变更的一张张变更单、归一回补批次的三格、规格归一“试一试”的结果 */
    qa(root, '.pend-item').forEach((item, i) => {
      add(`${name}/变更单${i + 1}`, item, clean(item.textContent))
      add(`${name}/变更单${i + 1}/内容`, q(item, '.bd'), clean(q(item, '.bd')?.textContent))
    })
    flag(`${name}/变更单数`, qa(root, '.pend-item').length)
    for (const st of qa(root, '.bf-stat')) {
      const label = clean(st.firstElementChild?.textContent)
      add(`${name}/回补[${label}]`, st, clean(st.textContent))
    }
    for (const res of qa(root, '.norm-res')) {
      add(`${name}/试算结果`, res, clean(res.textContent))
      flag(`${name}/试算结果/样子`, res.className.replace(/\s+/g, ' ').trim())
      for (const li of qa(res, '.norm-steps li')) add(`${name}/试算结果/步骤[${short(clean(li.textContent), 14)}]`, li, clean(li.textContent))
    }

    /* 这一块里看得见的全部文字连起来：上面按种类量的万一漏了哪一处，文字不一样的话这里比得出来 */
    flag(`${name}/全部文字`, clean(root.innerText))

    /* 树：看得见的节点 */
    const tree = q(root, '.el-tree')
    if (tree) {
      add(`${name}/树`, tree.parentElement)
      const nodes = qa(tree, '.el-tree-node__content')
      flag(`${name}/树/节点数`, nodes.length)
      for (const n of nodes) {
        const label = clean(q(n, '.node > span')?.textContent)
        add(`${name}/树/节点[${label}]`, n, clean(n.textContent), 'size')
      }
      flag(`${name}/树/选中的节点`, qa(tree, '.el-tree-node.is-current > .el-tree-node__content').map((n) => clean(q(n, '.node > span')?.textContent)).join('、') || '（没有）')
    }
  }

  /* ================= 弹窗 ================= */
  if (scope.startsWith('dlg-')) {
    const overlays = qa(document, '.el-overlay')
    const dlg = q(overlays[overlays.length - 1], '.el-dialog')
    if (!dlg) return out
    const base = dlg.getBoundingClientRect()
    origin = { x: base.x, y: base.y }
    const vw = document.documentElement.clientWidth
    out.push({ key: '弹窗/水平居中', text: String(Math.abs(base.x + base.width / 2 - vw / 2) < 1), rect: { x: 0, y: round(base.y), w: round(base.width), h: 0 }, style: {} })
    add('弹窗', dlg, null, 'size')
    add('弹窗/标题', q(dlg, '.el-dialog__title'), clean(q(dlg, '.el-dialog__title')?.textContent))
    add('弹窗/关闭', q(dlg, '.el-dialog__headerbtn'))
    add('弹窗/内容', q(dlg, '.el-dialog__body'))
    inside('弹窗', q(dlg, '.el-dialog__body'))
    const foot = q(dlg, '.el-dialog__footer')
    add('底栏', foot)
    for (const s of qa(foot, 'span.small, span.muted')) add(`底栏/文字[${short(clean(s.textContent), 12)}]`, s, clean(s.textContent))
    for (const b of qa(foot, 'button')) {
      add(`底栏/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
      flag(`底栏/按钮[${clean(b.textContent)}]/不可点`, b.hasAttribute('disabled'))
    }
    return out
  }

  /* ================= 页面 ================= */
  const content = q(document, '.stp-content')
  if (!content) return out
  const byTitle = (title: string): HTMLElement | null => qa(content, '.card').find((c) => clean(q(c, ':scope > .card-title > span')?.textContent).startsWith(title)) ?? null
  /** 开始量一个区块：区块自己的位置相对于内容区，里面的元素相对于区块。
   * 只比一张卡片的时候（切到别的页签），卡片在页面上的位置不比：它跟着上面的区块走，上面的区块在 page 那一部分比过 */
  const alone = scope !== 'page'
  function block(name: string, el: HTMLElement | null): HTMLElement | null {
    if (!el) return null
    const c = content!.getBoundingClientRect()
    origin = { x: c.x, y: c.y }
    add(name, el, null, alone ? 'size' : 'full')
    const r = el.getBoundingClientRect()
    origin = { x: r.x, y: r.y }
    return el
  }
  const dim = (): void => inside('统计维度', block('统计维度', byTitle('统计维度模板、计量单位与分段字典')))
  const maintain = (): void => {
    const card = block('主数据维护', byTitle('主数据维护'))
    add('主数据维护/两栏', q(card, '.md-wrap'))
    inside('主数据维护', card)
  }

  if (scope.startsWith('dim-')) {
    dim()
    return out
  }
  if (scope.startsWith('mt-')) {
    maintain()
    return out
  }

  /* ---------- 标题区 ---------- */
  const head = block('标题区', q(content, '.stp-page-head'))
  add('标题区/说明', q(head, 'p'), clean(q(head, 'p')?.textContent))
  const pub = q(head, '.actions > span')
  add('标题区/已发布', pub, clean(pub?.textContent))
  for (const b of qa(head, '.actions button')) {
    add(`标题区/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
    flag(`标题区/按钮[${clean(b.textContent)}]/不可点`, b.hasAttribute('disabled'))
    icon(`标题区/按钮[${clean(b.textContent)}]/图标`, q(b, '.el-icon'), 'full')
  }

  /* ---------- 指标卡 ---------- */
  const grid = block('指标卡', q(content, ':scope > .grid.c5'))
  for (const stat of qa(grid, ':scope > .stat')) {
    const label = q(stat, '.label')
    const name = `指标卡[${label ? ownText(label) : ''}]`
    add(name, stat)
    add(`${name}/名称`, label, label ? ownText(label) : null)
    icon(`${name}/名称/提示图标`, q(label, '.el-icon'))
    const value = q(stat, '.value')
    add(`${name}/数值`, value, clean(value?.textContent))
    add(`${name}/单位`, q(value, '.unit'), clean(q(value, '.unit')?.textContent), 'size')
    add(`${name}/脚注`, q(stat, '.foot'), clean(q(stat, '.foot')?.textContent))
    add(`${name}/图标框`, q(stat, '.ico'))
    icon(`${name}/图标`, q(stat, '.ico .el-icon'), 'full')
  }

  inside('全品类总览', block('全品类总览', byTitle('全品类总览')))
  dim()
  inside('大类变更', block('大类变更', byTitle('大类变更')))
  inside('受理范围', block('受理范围', byTitle('品类受理范围')))
  inside('待复核的变更', block('待复核的变更', byTitle('草稿与待复核的变更')))
  maintain()
  inside('品牌', block('品牌', byTitle('生产厂家与品牌')))
  inside('待映射队列', block('待映射队列', byTitle('待映射队列')))
  inside('变更日志', block('变更日志', byTitle('主数据变更日志')))
  return out
}
