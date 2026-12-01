/* “厂家资格审核”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。办法和“企业管理”一样（admin-enterprises.measure.ts）：
 * - 固定的文字（标题、表头、表单标签、说明、按钮）：文字、位置、尺寸、计算样式都比；
 * - 装数据的格子（指标卡的数、详情的取值、列表的行）：文字和尺寸也比。两边的数据不一样的地方（示例数据不同、
 *   没有接口的写“—”）在 admin-qualification-review.known.ts 里一条一条登记，抹平以后必须一样；
 * - 图标：比画的是不是同一个图形。
 * 位置是相对于它所在区块左上角的（区块自己的位置相对于内容区、页签卡片或弹窗），这样前面的区块高度不同，
 * 不会让后面的区块里每个元素都报一遍。
 *
 * 原型的四个页签的内容直接放在卡片里（页签栏下面），工程的放在各自的页签面板里；两边都按“页签栏下面依次有哪几块”来量。
 *
 * 这个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */
import type { Measured } from '../measure'

export type Scope = 'page' | 'tab-exp' | 'tab-stat' | 'tab-cfg' | 'dialog-review' | 'dialog-second' | 'dialog-status' | 'dialog-cfg'

export function measureQualificationReview(scope: Scope): Measured[] {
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

  /** 一组单选按钮（相符、不符这一类）：每个按钮的文字、尺寸，选中没有、能不能点 */
  function radios(key: string, group: Element | null | undefined, mode: Mode = 'size'): void {
    if (!shown(group)) return
    add(key, group, null, mode)
    for (const rb of qa(group, '.el-radio-button, .el-radio')) {
      const n = `${key}[${text(rb)}]`
      add(n, rb, text(rb), 'size')
      add(`${n}/按钮面`, q(rb, '.el-radio-button__inner') ?? q(rb, '.el-radio__label'), null, 'style')
      fact(`${n}/选中`, rb.classList.contains('is-active') || rb.classList.contains('is-checked'))
      fact(`${n}/不可点`, rb.classList.contains('is-disabled'))
    }
  }

  /** 表格：表头逐格；行数；每一行每一格的文字和尺寸，格子里的小字、标签、圆角标、按钮的样式 */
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
        qa(td, '.cell > b').forEach((b) => add(`${cellName}/名称`, b, null, 'style'))
        qa(td, '.cell > .small, .cell > .flag').forEach((s) => add(`${cellName}/小字`, s, null, 'style'))
        qa(td, '.cell > .num').forEach((s) => add(`${cellName}/数字`, s, null, 'style'))
        qa(td, '.cell > .muted:not(.small)').forEach((s) => add(`${cellName}/灰字`, s, null, 'style'))
        qa(td, '.unit-pill').forEach((p) => add(`${cellName}/品类[${text(p)}]`, p, null, 'style'))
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
      fact(`${row}/是小计`, tr.classList.contains('total'))
      fact(`${row}/变灰`, tr.classList.contains('off'))
      qa(tr, ':scope > td').forEach((td, c) => {
        const cellName = `${row}/第${c + 1}格`
        /* 格子里是下拉框、单选按钮的，文字是它们的取值，下面单独量 */
        add(cellName, td, q(td, '.el-select, .el-radio-group, .el-switch') ? null : text(td), 'size')
        qa(td, '.unit-pill').forEach((p) => add(`${cellName}/品类`, p, null, 'style'))
        qa(td, ':scope > .small').forEach((s) => add(`${cellName}/小字`, s, text(s), 'size'))
        qa(td, ':scope > a').forEach((a) => add(`${cellName}/链接`, a, text(a), 'style'))
        qa(td, ':scope > .el-tag').forEach((tag) => add(`${cellName}/标签`, tag, text(tag), 'size'))
        const sel = q(td, '.el-select')
        if (sel) {
          add(`${cellName}/下拉`, sel, null, 'size')
          fact(`${cellName}/下拉/不可用`, disabled(q(sel, '.el-select__wrapper')))
        }
        radios(`${cellName}/单选`, q(td, '.el-radio-group'))
        const sw = q(td, '.el-switch')
        if (sw) {
          add(`${cellName}/开关`, sw, null, 'size')
          fact(`${cellName}/开关/开着`, sw.classList.contains('is-checked'))
          fact(`${cellName}/开关/不可用`, sw.classList.contains('is-disabled'))
        }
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
      qa(value, '.unit-pill').forEach((p) => add(`${name}/属性[${n}]/取值/品类`, p, null, 'style'))
    }
  }

  /** 小节标题：名字和后面的小字 */
  function secTitle(name: string, sec: HTMLElement): void {
    add(name, sec)
    add(`${name}/标题`, sec, ownText(sec), 'style')
    add(`${name}/小字`, q(sec, 'small'), text(q(sec, 'small')))
  }

  function formItems(body: Element | null | undefined, prefix = '表单'): void {
    for (const item of qa(body, '.el-form-item')) {
      const label = text(q(item, '.el-form-item__label'))
      const n = `${prefix}[${label}]`
      add(n, item)
      add(`${n}/标签`, q(item, '.el-form-item__label'), label)
      const contentEl = q(item, '.el-form-item__content')
      add(`${n}/内容`, contentEl)
      const sel = q(contentEl, ':scope > .el-select')
      if (sel) {
        add(`${n}/下拉`, sel, text(q(sel, '.el-select__placeholder')))
        fact(`${n}/下拉/不可用`, disabled(q(sel, '.el-select__wrapper')))
      }
      const input = q(contentEl, ':scope > .el-input')
      if (input) add(`${n}/输入框`, input, `取值：${(q(input, 'input') as HTMLInputElement | null)?.value ?? ''}`)
      const area = q(contentEl, 'textarea')
      if (area) add(`${n}/多行输入`, area, `提示语：${area.getAttribute('placeholder') ?? ''}；行数：${area.getAttribute('rows') ?? ''}；取值：${(area as HTMLTextAreaElement).value}`)
      const date = q(contentEl, '.el-date-editor')
      if (date) {
        add(`${n}/日期`, date, `取值：${(q(date, 'input') as HTMLInputElement | null)?.value ?? ''}`)
        fact(`${n}/日期/不可用`, date.classList.contains('is-disabled'))
      }
      const group = q(contentEl, ':scope > .el-radio-group')
      if (group) radios(`${n}/单选`, group, 'full')
      qa(contentEl, ':scope > span.small').forEach((s) => add(`${n}/后面的小字`, s, text(s)))
      qa(contentEl, ':scope > div.small').forEach((s) => add(`${n}/下面的说明`, s, text(s)))
      qa(contentEl, ':scope > div.small a').forEach((a) => add(`${n}/下面的说明/链接`, a, text(a), 'style'))
      qa(contentEl, ':scope > .plain-table').forEach((t) => {
        add(`${n}/品牌表/位置`, t)
        plainTable(`${n}/品牌表`, t)
      })
    }
  }

  const content = q(document, '.stp-content')
  const contentBase = (): { x: number; y: number } => topLeft(content!)
  const card = q(content, ':scope > .card')
  /** 页签栏下面的那几块：原型直接放在卡片里，工程放在选中的页签面板里（外面套了一层） */
  const tabBlocks = (): HTMLElement[] => {
    if (!card) return []
    const direct = (Array.from(card.children) as HTMLElement[]).filter((el) => !el.classList.contains('el-tabs') && shown(el))
    if (direct.length) return direct
    const pane = qa(card, '.el-tab-pane').find((p) => shown(p))
    const root = pane?.firstElementChild
    return root ? (Array.from(root.children) as HTMLElement[]).filter((el) => shown(el)) : []
  }
  const tabBlock = (sel: string): HTMLElement | null => tabBlocks().find((el) => el.matches(sel)) ?? null
  const cardBase = (): { x: number; y: number } => topLeft(card!)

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

  /* ============================== 页面：标题区、提醒条、指标卡、资格申请、操作记录 ============================== */
  if (scope === 'page' && content && card) {
    const head = block('标题区', q(content, '.stp-page-head'), contentBase())
    add('标题区/说明', q(head, 'p'), text(q(head, 'p')))
    add('标题区/当前操作人', q(head, '.who-bar'), text(q(head, '.who-bar')))
    for (const b of qa(head, '.actions > button')) button(`标题区/按钮[${text(b)}]`, b)

    const alert = block('提醒条', q(content, ':scope > .el-alert'), contentBase())
    add('提醒条/文字', q(alert, '.el-alert__title'), text(q(alert, '.el-alert__title')))
    add('提醒条/加粗', q(alert, '.el-alert__title b'), text(q(alert, '.el-alert__title b')), 'style')
    add('提醒条/链接', q(alert, '.el-alert__title a'), text(q(alert, '.el-alert__title a')), 'style')
    icon('提醒条/图标', q(alert, '.el-alert__icon'))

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
      add(`${name}/图标框`, q(stat, '.icon'))
      icon(`${name}/图标`, q(stat, '.icon .el-icon') ?? q(stat, '.icon'))
      const foot = q(stat, '.foot')
      add(`${name}/脚注`, foot)
      qa(foot, ':scope > span').forEach((span, j) => {
        add(`${name}/脚注${j + 1}`, span, text(span))
        add(`${name}/脚注${j + 1}/数`, q(span, 'b'), null, 'style')
      })
    })

    tabsBar()
    const bar = block('筛选栏', tabBlock('.filter-bar'), cardBase())
    for (const sel of qa(bar, ':scope > .el-select')) {
      const ph = text(q(sel, '.el-select__placeholder'))
      add(`筛选栏/下拉[${ph}]`, sel, ph)
      add(`筛选栏/下拉[${ph}]/框`, q(sel, '.el-select__wrapper'))
    }
    const search = q(bar, ':scope > .el-input')
    add('筛选栏/搜索框', search, q(search, 'input')?.getAttribute('placeholder') ?? '')
    add('筛选栏/右边的小字', q(bar, ':scope > span.small'), text(q(bar, ':scope > span.small')))

    const tbl = block('申请表', tabBlock('.el-table'), cardBase())
    table('申请表', tbl)
    for (const tr of qa(tbl, '.el-table__body tr.el-table__row').slice(0, 1)) icon('申请表/第1行/系统提示的图标', q(tr, '.flag .el-icon'))
    const more = block('加载更多一行', tabBlock('.more-row'), cardBase())
    button('加载更多一行/按钮', q(more, 'button'))
    const note = block('表下面的说明', tabBlock('div.small.muted'), cardBase())
    add('表下面的说明/文字', note, note ? ownText(note) : '', 'style')
    add('表下面的说明/待确认的标记', q(note, '.ex-tag'), text(q(note, '.ex-tag')))

    const rec = block('操作记录', qa(content, ':scope > .card')[1], contentBase())
    const recBase = origin
    add('操作记录/标题', q(rec, '.card-title > span'), rec ? ownText(q(rec, '.card-title > span')!) : '')
    add('操作记录/标题/小字', q(rec, '.card-title small'), text(q(rec, '.card-title small')))
    block('操作记录/表的位置', q(rec, '.el-table'), recBase)
    table('操作记录', q(rec, '.el-table'))
    origin = recBase
    const recMore = q(rec, '.more-row')
    add('操作记录/加载更多一行', recMore)
    button('操作记录/加载更多', q(recMore, 'button'), 'size')
  }

  /* ============================== 到期复核与资格状态 ============================== */
  if (scope === 'tab-exp' && card) {
    tabsBar()
    const alert = block('说明条', tabBlock('.el-alert'), cardBase())
    add('说明条/文字', q(alert, '.el-alert__title'), text(q(alert, '.el-alert__title')))
    icon('说明条/图标', q(alert, '.el-alert__icon'))
    const bar = block('范围一行', tabBlock('.filter-bar'), cardBase())
    radios('范围', q(bar, '.el-radio-group'), 'full')
    const tbl = block('资格表', tabBlock('.el-table'), cardBase())
    table('资格表', tbl)
    const note = block('表下面的说明', tabBlock('div.small.muted'), cardBase())
    add('表下面的说明/文字', note, text(note), 'style')
  }

  /* ============================== 按资格品类统计 ============================== */
  if (scope === 'tab-stat' && card) {
    tabsBar()
    const blocks = tabBlocks()
    const notes = blocks.filter((el) => el.matches('div.small.muted'))
    const top = block('上面的说明', notes[0], cardBase())
    add('上面的说明/文字', top, top ? ownText(top) : '', 'style')
    add('上面的说明/示例数据的标记', q(top, '.ex-tag'), text(q(top, '.ex-tag')))
    const tbl = block('统计表', blocks.find((el) => el.matches('table.plain-table')), cardBase())
    plainTable('统计表', tbl)
    const bottom = block('下面的说明', notes[1], cardBase())
    add('下面的说明/文字', bottom, text(bottom), 'style')
  }

  /* ============================== 材料清单配置 ============================== */
  if (scope === 'tab-cfg' && card) {
    tabsBar()
    const blocks = tabBlocks()
    const top = block('上面一行', blocks.find((el) => el.matches('.row.between')), cardBase())
    const topNote = q(top, ':scope > span')
    add('上面一行/说明', topNote, topNote ? ownText(topNote) : '')
    add('上面一行/待确认的标记', q(topNote, '.ex-tag'), text(q(topNote, '.ex-tag')))
    button('上面一行/增加材料', q(top, 'button'))
    const list = block('清单', blocks.find((el) => !!q(el, ':scope > .cfg-li')), cardBase())
    const listBase = origin
    const lines = qa(list, ':scope > .cfg-li')
    fact('清单/行数', lines.length - 1)
    lines.forEach((li, i) => {
      const name = i === 0 ? '清单/表头' : `清单/第${i}行`
      origin = listBase
      add(name, li)
      origin = topLeft(li)
      qa(li, ':scope > span').forEach((span, c) => {
        const cellName = `${name}/第${c + 1}格`
        add(cellName, span, q(span, '.el-switch') ? null : text(span))
        add(`${cellName}/名称`, q(span, ':scope > b'), null, 'style')
        add(`${cellName}/小字`, q(span, ':scope > .small'), null, 'style')
        const sw = q(span, '.el-switch')
        if (sw) {
          add(`${cellName}/开关`, sw)
          fact(`${cellName}/开关/开着`, sw.classList.contains('is-checked'))
        }
        button(`${cellName}/按钮`, q(span, 'button'))
      })
    })
    const note = block('下面的说明', blocks.filter((el) => el.matches('div.small.muted')).pop(), cardBase())
    add('下面的说明/文字', note, text(note), 'style')
  }

  /* ============================== 弹窗 ============================== */
  if (scope === 'dialog-review' || scope === 'dialog-second' || scope === 'dialog-status' || scope === 'dialog-cfg') {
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

    if (scope === 'dialog-status' || scope === 'dialog-cfg') {
      qa(body, '.el-descriptions').forEach((d) => {
        add('属性表/位置', d)
        descriptions('属性', d)
      })
      formItems(body)
      qa(body, '.tip-box').forEach((tip, i) => add(`提示${i + 1}`, tip, text(tip)))
    } else {
      const rv = q(body, '.rv')
      add('两栏', rv)
      const cols = rv ? (Array.from(rv.children) as HTMLElement[]) : []
      cols.forEach((col, ci) => {
        const colName = ci === 0 ? '左栏' : '右栏'
        origin = { x: base.x, y: base.y }
        add(colName, col)
        const colBase = topLeft(col)
        let name = ''
        let n = 0
        for (const el of Array.from(col.children) as HTMLElement[]) {
          if (!shown(el)) continue
          origin = colBase
          if (el.classList.contains('sec-title')) {
            name = `小节[${ownText(el)}]`
            n = 0
            secTitle(name, el)
            continue
          }
          n++
          if (el.classList.contains('el-descriptions')) {
            add(`${name}/属性表/位置`, el)
            descriptions(name, el)
          } else if (el.classList.contains('mat-li')) {
            const li = `${name}/材料${n}`
            add(li, el)
            origin = topLeft(el)
            add(`${li}/名称`, q(el, ':scope > div > b'), text(q(el, ':scope > div > b')))
            add(`${li}/说明`, q(el, ':scope > div > .d'), text(q(el, ':scope > div > .d')))
            button(`${li}/查看`, q(el, ':scope > button'))
            radios(`${li}/结论`, q(el, '.el-radio-group'), 'full')
          } else if (el.classList.contains('chk-li')) {
            const li = `${name}/第${n}项`
            add(li, el)
            origin = topLeft(el)
            add(`${li}/名称`, q(el, ':scope > div > b'), text(q(el, ':scope > div > b')))
            add(`${li}/说明`, q(el, ':scope > div > .d'), text(q(el, ':scope > div > .d')))
            radios(`${li}/结论`, q(el, '.el-radio-group'), 'full')
          } else if (el.classList.contains('plain-table')) {
            add(`${name}/大类表/位置`, el)
            plainTable(`${name}/大类表`, el)
          } else if (el.classList.contains('tip-box')) {
            add(`${name}/提示${n}`, el, text(el))
            qa(el, 'b').forEach((b) => add(`${name}/提示${n}/加粗`, b, text(b), 'style'))
          } else if (el.classList.contains('el-form')) {
            add(`${name}/表单`, el)
            origin = topLeft(el)
            formItems(el, `${name}/表单`)
          } else if (el.classList.contains('el-radio-group')) {
            radios(`${name}/结论`, el, 'full')
          } else if (el.classList.contains('el-textarea')) {
            const area = q(el, 'textarea')
            add(`${name}/依据`, el, `提示语：${area?.getAttribute('placeholder') ?? ''}；行数：${area?.getAttribute('rows') ?? ''}`)
          } else if (el.classList.contains('el-alert')) {
            add(`${name}/提醒`, el, text(el))
          } else add(`${name}/第${n}块小字`, el, text(el))
        }
      })
    }

    origin = { x: base.x, y: base.y }
    const footer = q(dlg, '.el-dialog__footer')
    add('底栏', footer)
    add('底栏/提示', q(footer, ':scope > span.small'), text(q(footer, ':scope > span.small')))
    for (const b of qa(footer, 'button')) button(`底栏/按钮[${text(b)}]`, b)
  }

  return out
}
