/* “非钢材下游准入与申报核对”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。办法和“厂家资格审核”一样（admin-qualification-review.measure.ts）：
 * - 固定的文字（标题、表头、表单标签、说明、按钮）：文字、位置、尺寸、计算样式都比；
 * - 装数据的格子（指标卡的数、弹窗里的取值、列表的行）：文字和尺寸也比。两边的数据不一样的地方（示例数据不同、
 *   没有接口的写“—”）在 admin-ns-downstream.known.ts 里一条一条登记，抹平以后必须一样；
 * - 图标：比画的是不是同一个图形。
 * 位置是相对于它所在区块左上角的（区块自己的位置相对于内容区、页签卡片或弹窗），这样前面的区块高度不同，
 * 不会让后面的区块里每个元素都报一遍。
 *
 * 两边的五个页签都是页签面板（没选中的藏着），按“选中的面板里依次有哪几块”来量。
 * 这一页的弹窗全是公共的操作弹窗（说明、属性表、表单、提示、底栏），一个办法量。
 *
 * 这个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */
import type { Measured } from '../measure'

export type Scope = 'page' | 'tab-intent' | 'tab-mis' | 'tab-stat' | 'tab-band' | 'tab-band-pending' | 'dialog-review' | 'dialog-notify-one' | 'dialog-notify-batch' | 'dialog-remind' | 'dialog-explain' | 'dialog-band'

export function measureNsDownstream(scope: Scope): Measured[] {
  const PROPS = [
    'color', 'backgroundColor', 'fontFamily', 'fontSize', 'fontWeight', 'fontStyle', 'lineHeight', 'letterSpacing', 'textAlign', 'textDecorationLine', 'whiteSpace',
    'paddingTop', 'paddingRight', 'paddingBottom', 'paddingLeft', 'marginTop', 'marginRight', 'marginBottom', 'marginLeft',
    'borderTopWidth', 'borderRightWidth', 'borderBottomWidth', 'borderLeftWidth', 'borderTopStyle', 'borderRightStyle', 'borderBottomStyle', 'borderLeftStyle',
    'borderTopColor', 'borderRightColor', 'borderBottomColor', 'borderLeftColor', 'borderTopLeftRadius', 'borderTopRightRadius', 'borderBottomRightRadius', 'borderBottomLeftRadius',
    'display', 'position', 'flexDirection', 'flexWrap', 'alignItems', 'justifyContent', 'rowGap', 'columnGap', 'flexGrow', 'flexShrink', 'gridTemplateColumns',
    'opacity', 'boxShadow', 'cursor', 'overflowX', 'overflowY', 'boxSizing', 'verticalAlign', 'backgroundImage',
  ] as const
  type Mode = 'full' | 'size' | 'style'
  const out: Measured[] = []
  const seen = new Set<string>()
  const round = (n: number): number => Math.round(n * 100) / 100
  const clean = (s: string | null | undefined): string => (s || '').replace(/\s+/g, ' ').trim()
  const digest = (s: string): string => {
    let h = 2166136261
    for (let i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i)
      h = Math.imul(h, 16777619)
    }
    return '图形#' + (h >>> 0).toString(16)
  }
  const q = (root: ParentNode | null | undefined, sel: string): HTMLElement | null => (root ? root.querySelector<HTMLElement>(sel) : null)
  const qa = (root: ParentNode | null | undefined, sel: string): HTMLElement[] => (root ? Array.from(root.querySelectorAll<HTMLElement>(sel)) : [])
  const shown = (el: Element | null | undefined): el is HTMLElement => !!el && (el as HTMLElement).getClientRects().length > 0
  const ownText = (el: Element): string =>
    clean(
      Array.from(el.childNodes)
        .filter((n) => n.nodeType === Node.TEXT_NODE)
        .map((n) => n.textContent)
        .join(' '),
    )
  const text = (el: Element | null | undefined): string => clean(el?.textContent)

  let origin = { x: 0, y: 0 }
  function unique(key: string): string {
    let k = key
    for (let i = 2; seen.has(k); i++) k = `${key}#${i}`
    seen.add(k)
    return k
  }
  /** t：给了就比文字（null 是不比）；mode：full 比位置和尺寸，size 只比尺寸，style 只比样式 */
  function add(key: string, el: Element | null | undefined, t: string | null = null, mode: Mode = 'full'): void {
    if (!shown(el)) return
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
    out.push({ key: unique(key), text: t, rect, style })
  }
  /** 只有一个取值、没有位置和样式的一项（个数、能不能点） */
  function fact(key: string, value: string | number | boolean): void {
    out.push({ key: unique(key), text: String(value), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
  }
  function icon(key: string, el: Element | null | undefined): void {
    if (!shown(el)) return
    add(key, el, digest(el.querySelector('svg')?.innerHTML ?? el.innerHTML))
  }
  /** 一个区块：自己的位置相对于 base，里面的元素相对于它 */
  function block(key: string, el: Element | null | undefined, base: { x: number; y: number }): HTMLElement | null {
    if (!shown(el)) return null
    origin = base
    add(key, el)
    const r = el.getBoundingClientRect()
    origin = { x: r.x, y: r.y }
    return el
  }
  const topLeft = (el: Element): { x: number; y: number } => {
    const r = el.getBoundingClientRect()
    return { x: r.x, y: r.y }
  }
  const disabled = (el: Element | null | undefined): boolean => !!el && (el.hasAttribute('disabled') || el.classList.contains('is-disabled'))

  function button(key: string, b: Element | null | undefined, mode: Mode = 'full'): void {
    if (!shown(b)) return
    add(key, b, text(b), mode)
    fact(`${key}/不可点`, disabled(b))
    icon(`${key}/图标`, q(b, '.el-icon'))
  }

  /** 表格：表头逐格；行数；每一行每一格的文字和尺寸，格子里的名称、小字、标签、大类标签、按钮的样式 */
  function table(name: string, tbl: Element | null | undefined): void {
    if (!shown(tbl)) return
    add(`${name}/表`, tbl, null, 'size')
    qa(tbl, '.el-table__header th').forEach((th) => add(`${name}/表头[${text(th)}]`, th, text(th), 'size'))
    const rows = qa(tbl, '.el-table__body tr.el-table__row')
    fact(`${name}/行数`, rows.length)
    rows.forEach((tr, i) => {
      const row = `${name}/第${i + 1}行`
      add(row, tr, null, 'size')
      qa(tr, ':scope > td').forEach((td, c) => {
        const cellName = `${row}/第${c + 1}格`
        add(cellName, td, text(td), 'size')
        qa(td, '.ent-name > b').forEach((b) => add(`${cellName}/名称`, b, null, 'style'))
        qa(td, '.ent-name > span').forEach((s) => add(`${cellName}/名称下面的小字`, s, null, 'style'))
        qa(td, '.cell > .small, .cell > div.small').forEach((s) => add(`${cellName}/小字`, s, null, 'style'))
        qa(td, '.cell > .num').forEach((s) => add(`${cellName}/数字`, s, null, 'style'))
        qa(td, '.cell > .muted:not(.small)').forEach((s) => add(`${cellName}/灰字`, s, null, 'style'))
        qa(td, '.c-tag').forEach((p) => {
          add(`${cellName}/大类[${text(p)}]`, p, null, 'size')
          fact(`${cellName}/大类[${text(p)}]/主营`, p.classList.contains('main'))
        })
        qa(td, '.el-tag').forEach((tag) => add(`${cellName}/标签`, tag, null, 'style'))
        qa(td, 'button').forEach((b) => add(`${cellName}/按钮[${text(b)}]`, b, text(b), 'size'))
      })
    })
    const empty = q(tbl, '.el-table__empty-block')
    if (shown(empty)) add(`${name}/空状态`, empty, text(empty), 'size')
  }

  /** 手写的表（class="plain-table"）：表头、每一行每一格 */
  function plainTable(name: string, tbl: Element | null | undefined): void {
    if (!shown(tbl)) return
    add(`${name}/表`, tbl, null, 'size')
    qa(tbl, 'thead th').forEach((th) => add(`${name}/表头[${text(th)}]`, th, text(th), 'size'))
    const rows = qa(tbl, 'tbody tr')
    fact(`${name}/行数`, rows.length)
    rows.forEach((tr, i) => {
      const row = `${name}/第${i + 1}行`
      add(row, tr, null, 'size')
      qa(tr, ':scope > td').forEach((td, c) => {
        const cellName = `${row}/第${c + 1}格`
        add(cellName, td, text(td), 'size')
        fact(`${cellName}/跨几列`, (td as HTMLTableCellElement).colSpan)
        qa(td, '.unit-pill').forEach((p) => add(`${cellName}/计量`, p, null, 'style'))
        qa(td, '.bar').forEach((p) => add(`${cellName}/条`, p, null, 'size'))
      })
    })
  }

  function descriptions(name: string, desc: Element | null | undefined): void {
    if (!shown(desc)) return
    add(`${name}/属性表`, desc, null, 'size')
    for (const label of qa(desc, '.el-descriptions__label')) {
      const n = text(label)
      add(`${name}/属性[${n}]/名称`, label, n, 'size')
      const value = label.nextElementSibling
      add(`${name}/属性[${n}]/取值`, value, text(value), 'size')
    }
  }

  /** 一组单选或多选：每一项的文字、尺寸，选中没有 */
  function options(key: string, group: Element | null | undefined): void {
    if (!shown(group)) return
    add(key, group)
    for (const rb of qa(group, '.el-radio, .el-checkbox')) {
      const n = `${key}[${text(rb)}]`
      add(n, rb, text(rb), 'size')
      add(`${n}/文字`, q(rb, '.el-radio__label, .el-checkbox__label'), null, 'style')
      fact(`${n}/选中`, rb.classList.contains('is-checked'))
    }
  }

  function formItems(body: Element | null | undefined, prefix = '表单'): void {
    for (const item of qa(body, '.el-form-item')) {
      const label = text(q(item, '.el-form-item__label'))
      const n = `${prefix}[${label}]`
      add(n, item)
      fact(`${n}/必填`, item.classList.contains('is-required'))
      add(`${n}/标签`, q(item, '.el-form-item__label'), label)
      const contentEl = q(item, '.el-form-item__content')
      add(`${n}/内容`, contentEl)
      const sel = q(contentEl, ':scope > .el-select')
      if (sel) add(`${n}/下拉`, sel, `已选：${qa(sel, '.el-tag').map((t) => text(t)).join('、')}；提示语：${text(q(sel, '.el-select__placeholder'))}`)
      const num = q(contentEl, ':scope > .el-input-number')
      if (num) add(`${n}/数字框`, num, `取值：${(q(num, 'input') as HTMLInputElement | null)?.value ?? ''}`)
      const area = q(contentEl, 'textarea')
      if (area) add(`${n}/多行输入`, area, `提示语：${area.getAttribute('placeholder') ?? ''}；行数：${area.getAttribute('rows') ?? ''}；取值：${(area as HTMLTextAreaElement).value}`)
      const date = q(contentEl, '.el-date-editor')
      if (date) add(`${n}/日期`, date, `取值：${(q(date, 'input') as HTMLInputElement | null)?.value ?? ''}`)
      options(`${n}/选项`, q(contentEl, ':scope > .el-radio-group, :scope > .el-checkbox-group'))
      qa(contentEl, ':scope > div.small').forEach((s) => add(`${n}/下面的说明`, s, text(s)))
    }
  }

  const content = q(document, '.stp-content')
  const contentBase = (): { x: number; y: number } => topLeft(content!)
  const card = q(content, ':scope > .card')
  const cardBase = (): { x: number; y: number } => topLeft(card!)
  /** 选中的页签面板里的那几块 */
  const tabBlocks = (): HTMLElement[] => {
    const pane = qa(card, '.el-tab-pane').find((p) => shown(p))
    if (!pane) return []
    /* 工程的面板里可能还套着一层（组件的根），原型没有 */
    const kids = (Array.from(pane.children) as HTMLElement[]).filter((el) => shown(el))
    return kids.length === 1 && kids[0].matches('[data-role=band]') ? (Array.from(kids[0].children) as HTMLElement[]).filter((el) => shown(el)) : kids
  }

  function head(): void {
    const h = block('标题区', q(content, '.stp-page-head'), contentBase())
    add('标题区/说明', q(h, 'p'), text(q(h, 'p')))
    for (const b of qa(h, '.actions > button')) button(`标题区/按钮[${text(b)}]`, b)
  }

  function statCards(): void {
    const grid = block('指标卡', q(content, ':scope > .grid.c5'), contentBase())
    const gridBase = origin
    qa(grid, ':scope > .stat').forEach((stat, i) => {
      const label = q(stat, '.label')
      const name = `指标卡${i + 1}`
      origin = gridBase
      add(name, stat)
      origin = topLeft(stat)
      add(`${name}/名称`, label, label ? ownText(label) : '')
      icon(`${name}/名称/提示图标`, q(label, '.el-icon'))
      const value = q(stat, '.value')
      add(`${name}/数值`, value, text(value))
      add(`${name}/单位`, q(value, '.unit'), text(q(value, '.unit')))
      add(`${name}/图标框`, q(stat, '.ico'))
      icon(`${name}/图标`, q(stat, '.ico .el-icon') ?? q(stat, '.ico'))
      const foot = q(stat, '.foot')
      add(`${name}/脚注`, foot)
      qa(foot, ':scope > span').forEach((span, j) => {
        add(`${name}/脚注${j + 1}`, span, text(span))
        add(`${name}/脚注${j + 1}/数`, q(span, 'b'), null, 'style')
      })
    })
  }

  function tabsBar(): void {
    if (!card) return
    origin = contentBase()
    add('页签卡片', card, null, 'full')
    origin = cardBase()
    for (const item of qa(card, '.el-tabs__item')) {
      const name = `页签[${ownText(item)}]`
      add(name, item, ownText(item))
      fact(`${name}/选中`, item.classList.contains('is-active'))
      const badge = q(item, '.el-badge__content')
      add(`${name}/角标`, badge, text(badge))
    }
    add('页签/活动条', q(card, '.el-tabs__active-bar'))
  }

  /** 说明框：整段文字、加粗的、链接、列表 */
  function tipBox(name: string, tip: HTMLElement | null): void {
    if (!tip) return
    add(`${name}/文字`, tip, text(tip), 'style')
    qa(tip, ':scope > b').forEach((b) => add(`${name}/加粗[${text(b)}]`, b, text(b), 'style'))
    qa(tip, 'ol > li').forEach((li, i) => add(`${name}/第${i + 1}条`, li, text(li)))
    qa(tip, ':scope > a, :scope > [data-role=edit-check]').forEach((a) => {
      add(`${name}/链接[${text(a)}]`, a, text(a))
      fact(`${name}/链接[${text(a)}]/是链接`, a.tagName === 'A')
    })
  }

  function subHead(name: string, h: HTMLElement | null): void {
    if (!h) return
    add(`${name}/文字`, h, ownText(h), 'style')
    add(`${name}/小字`, q(h, 'small'), text(q(h, 'small')))
  }

  /* ============================== 页面：标题区、指标卡、页签栏、准入审核 ============================== */
  if (scope === 'page' && content && card) {
    head()
    statCards()
    tabsBar()
    const blocks = tabBlocks()
    tipBox('准入口径', block('准入口径', blocks.find((el) => el.matches('.tip-box')), cardBase()))
    table('申请表', block('申请表', blocks.find((el) => el.matches('.el-table')), cardBase()))
  }

  /* ============================== 意向登记 ============================== */
  if (scope === 'tab-intent' && card) {
    tabsBar()
    const blocks = tabBlocks()
    const top = block('上面一行', blocks.find((el) => el.matches('.row.between')), cardBase())
    add('上面一行/说明', q(top, ':scope > span'), text(q(top, ':scope > span')))
    button('上面一行/批量通知', q(top, 'button'))
    table('意向表', block('意向表', blocks.find((el) => el.matches('.el-table')), cardBase()))
    subHead('货物排行的标题', block('货物排行的标题', blocks.find((el) => el.matches('.sub-h')), cardBase()))
    plainTable('货物排行', block('货物排行', blocks.find((el) => el.matches('table.plain-table')), cardBase()))
  }

  /* ============================== 申报核对 ============================== */
  if (scope === 'tab-mis' && card) {
    tabsBar()
    const blocks = tabBlocks()
    tipBox('核对口径', block('核对口径', blocks.find((el) => el.matches('.tip-box')), cardBase()))
    const tbl = block('核对表', blocks.find((el) => el.matches('.el-table')), cardBase())
    table('核对表', tbl)
    qa(tbl, '.el-table__body tr.el-table__row').forEach((tr, i) => {
      qa(tr, 'td:nth-child(3) .cell > span').forEach((s, j) => {
        add(`核对表/第${i + 1}行/分布${j + 1}`, s, null, 'style')
        add(`核对表/第${i + 1}行/分布${j + 1}/大类`, q(s, 'span'), null, 'style')
        add(`核对表/第${i + 1}行/分布${j + 1}/占比`, q(s, 'b'), null, 'style')
      })
    })
  }

  /* ============================== 按大类统计 ============================== */
  if (scope === 'tab-stat' && card) {
    tabsBar()
    const blocks = tabBlocks()
    const top = block('上面的说明', blocks.find((el) => el.matches('div.small.muted')), cardBase())
    add('上面的说明/文字', top, text(top), 'style')
    plainTable('统计表', block('统计表', blocks.find((el) => el.matches('table.plain-table')), cardBase()))
    subHead('原文品名的标题', block('原文品名的标题', blocks.find((el) => el.matches('.sub-h')), cardBase()))
    table('原文品名表', block('原文品名表', blocks.find((el) => el.matches('.el-table')), cardBase()))
  }

  /* ============================== 非钢材规模档（有没有在途的调整都用这一段） ============================== */
  if ((scope === 'tab-band' || scope === 'tab-band-pending') && card) {
    tabsBar()
    const blocks = tabBlocks()
    const top = block('上面一行', blocks.find((el) => el.matches('.row.between')), cardBase())
    const left = q(top, ':scope > span')
    add('上面一行/左边', left, text(left))
    add('上面一行/当前档位', q(left, ':scope > b'), null, 'style')
    add('上面一行/待确认的标记', q(left, '.ex-tag'), text(q(left, '.ex-tag')))
    add('上面一行/版本', q(left, '.small'), text(q(left, '.small')))
    button('上面一行/调整档位', q(top, 'button'))
    const row = block('四档', blocks.find((el) => el.matches('.band-row')), cardBase())
    const rowBase = origin
    qa(row, ':scope > .box').forEach((box, i) => {
      const name = `四档/第${i + 1}档`
      origin = rowBase
      add(name, box)
      origin = topLeft(box)
      add(`${name}/第几档`, q(box, 'span'), text(q(box, 'span')))
      add(`${name}/档位`, q(box, 'b'), text(q(box, 'b')))
      add(`${name}/申报企业`, q(box, 'em'), text(q(box, 'em')))
    })
    const tips = blocks.filter((el) => el.matches('.tip-box'))
    const pend = tips.find((el) => el.matches('.orange'))
    if (pend) {
      block('在途的调整', pend, cardBase())
      add('在途的调整/文字', pend, text(pend), 'style')
      qa(pend, 'a').forEach((a) => add(`在途的调整/链接[${text(a)}]`, a, text(a), 'style'))
    }
    const note = block('说明', tips.find((el) => el.matches('.blue')), cardBase())
    add('说明/文字', note, text(note), 'style')
    qa(note, ':scope > b').forEach((b) => add(`说明/加粗[${text(b)}]`, b, text(b), 'style'))
    subHead('调整记录的标题', block('调整记录的标题', blocks.find((el) => el.matches('.sub-h')), cardBase()))
    plainTable('调整记录', block('调整记录', blocks.find((el) => el.matches('table.plain-table')), cardBase()))
  }

  /* ============================== 弹窗（公共的操作弹窗） ============================== */
  if (scope.startsWith('dialog-')) {
    const overlays = qa(document, '.el-overlay').filter((o) => getComputedStyle(o).display !== 'none' && !!q(o, '.el-dialog'))
    const dlg = q(overlays[overlays.length - 1], '.el-dialog')
    if (!dlg) return out
    const base = dlg.getBoundingClientRect()
    origin = { x: base.x, y: base.y }
    const vw = document.documentElement.clientWidth
    out.push({ key: '弹窗/水平居中', text: String(Math.abs(base.x + base.width / 2 - vw / 2) < 1), rect: { x: 0, y: round(base.y), w: round(base.width), h: round(base.height) }, style: {} })
    add('弹窗', dlg)
    add('弹窗/标题', q(dlg, '.el-dialog__title'), text(q(dlg, '.el-dialog__title')))
    add('弹窗/关闭', q(dlg, '.el-dialog__headerbtn'))
    const body = q(dlg, '.el-dialog__body')
    add('弹窗/内容', body)
    add('上面的说明', q(body, '.op-desc'), text(q(body, '.op-desc')))
    qa(body, '.el-descriptions').forEach((d) => {
      add('属性表/位置', d)
      descriptions('属性', d)
    })
    add('表单/位置', q(body, '.el-form'))
    formItems(body)
    qa(body, '.tip-box').forEach((tip, i) => add(`提示${i + 1}`, tip, text(tip)))
    const footer = q(dlg, '.el-dialog__footer')
    add('底栏', footer)
    add('底栏/提示', q(footer, ':scope > span.small'), text(q(footer, ':scope > span.small')))
    for (const b of qa(footer, 'button')) button(`底栏/按钮[${text(b)}]`, b)
  }

  return out
}
