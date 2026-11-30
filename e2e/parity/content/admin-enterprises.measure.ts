/* “企业管理”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。办法和“地区与仓库”一样（admin-master-region.measure.ts）：
 * - 固定的文字（标题、表头、表单标签、说明、按钮）：文字、位置、尺寸、计算样式都比；
 * - 装数据的格子（指标卡的数、详情的取值、表格的行）：文字和尺寸也比。两边的数据不一样的地方（没有接口的写“—”、
 *   示例数据不同）在 admin-enterprises.known.ts 里一条一条登记，抹平以后必须一样；
 * - 图标：比画的是不是同一个图形。
 * 位置是相对于它所在区块左上角的（区块自己的位置相对于内容区、抽屉的内容区或弹窗），这样前面的区块高度不同，
 * 不会让后面的区块里每个元素都报一遍。
 *
 * 这个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */
import type { Measured } from '../measure'

export type Scope = 'page' | 'tab-up' | 'tab-audit' | 'drawer' | 'dialog-quota' | 'dialog-buyer' | 'dialog-audit'

export function measureEnterprises(scope: Scope): Measured[] {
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
  const disabled = (el: Element | null | undefined): boolean => !!el && (el.hasAttribute('disabled') || el.classList.contains('is-disabled'))
  /** 括号里的个数是数据，名字里不带它 */
  const noCount = (s: string): string => s.replace(/（[^（）]*）/g, '').trim()

  function button(key: string, b: Element | null | undefined, mode: Mode = 'full'): void {
    if (!shown(b)) return
    add(key, b, text(b), mode)
    fact(`${key}/不可点`, disabled(b))
    icon(`${key}/图标`, q(b, '.el-icon'))
  }

  /** 表格：表头逐格，行按 rowName 起名字，每一格比文字和尺寸 */
  function table(name: string, tbl: Element | null | undefined, rowName: (tr: HTMLElement, i: number) => string): void {
    if (!shown(tbl)) return
    add(`${name}/表`, tbl, null, 'size')
    qa(tbl, '.el-table__header th').forEach((th) => add(`${name}/表头[${text(th)}]`, th, text(th), 'size'))
    const rows = qa(tbl, '.el-table__body tr.el-table__row')
    fact(`${name}/行数`, rows.length)
    rows.forEach((tr, i) => {
      const row = `${name}/行[${rowName(tr, i)}]`
      add(row, tr, null, 'size')
      qa(tr, ':scope > td').forEach((td, c) => {
        add(`${row}/第${c + 1}格`, td, text(td), 'size')
        qa(td, '.el-tag').forEach((tag) => add(`${row}/第${c + 1}格/标签`, tag, null, 'style'))
        qa(td, 'button').forEach((b) => add(`${row}/第${c + 1}格/按钮[${text(b)}]`, b, text(b), 'size'))
      })
    })
    const empty = q(tbl, '.el-table__empty-block')
    if (shown(empty)) add(`${name}/空状态`, empty, text(empty), 'size')
  }

  function descriptions(name: string, desc: Element | null | undefined): void {
    if (!shown(desc)) return
    add(`${name}/属性表`, desc, null, 'size')
    for (const label of qa(desc, '.el-descriptions__label')) {
      const n = text(label)
      add(`${name}/属性[${n}]/名称`, label, n, 'size')
      const value = label.nextElementSibling
      add(`${name}/属性[${n}]/取值`, value, text(value), 'size')
      qa(value, '.el-tag').forEach((tag) => add(`${name}/属性[${n}]/取值/标签`, tag, text(tag), 'size'))
    }
  }

  /** 小节标题：左边的名字、右边的小字或按钮或标签 */
  function secTitle(name: string, sec: HTMLElement): void {
    add(name, sec)
    const first = q(sec, ':scope > span:first-child')
    add(`${name}/标题`, first, text(first))
    const rest = Array.from(sec.children).slice(1) as HTMLElement[]
    for (const el of rest) {
      if (el.tagName === 'BUTTON') button(`${name}/按钮[${text(el)}]`, el)
      else if (el.classList.contains('el-tag')) add(`${name}/标签`, el, text(el))
      else add(`${name}/右边的小字`, el, text(el))
    }
  }

  const content = q(document, '.stp-content')
  const contentBase = (): { x: number; y: number } => {
    const r = content!.getBoundingClientRect()
    return { x: r.x, y: r.y }
  }
  const pane = (name: string): HTMLElement | null => q(document, `#pane-${name}`)

  /* ============================== 页面：标题区、指标卡、页签、下游企业 ============================== */
  if (scope === 'page' && content) {
    const head = block('标题区', q(content, '.stp-page-head'), contentBase())
    add('标题区/说明', q(head, 'p'), text(q(head, 'p')))
    for (const b of qa(head, '.actions button')) button(`标题区/按钮[${noCount(text(b))}]`, b)

    const grid = block('指标卡', q(content, ':scope > .grid.c5'), contentBase())
    const gridBase = origin
    for (const stat of qa(grid, ':scope > .stat')) {
      const label = q(stat, '.label')
      const name = `指标卡[${label ? ownText(label) : ''}]`
      origin = gridBase
      add(name, stat)
      const r = stat.getBoundingClientRect()
      origin = { x: r.x, y: r.y }
      add(`${name}/名称`, label, label ? ownText(label) : '')
      icon(`${name}/名称/提示图标`, q(label, '.el-icon'))
      const value = q(stat, '.value')
      add(`${name}/数值`, value, text(value))
      add(`${name}/单位`, q(value, '.unit'), text(q(value, '.unit')))
      add(`${name}/图标框`, q(stat, '.icon'))
      icon(`${name}/图标`, q(stat, '.icon .el-icon') ?? q(stat, '.icon'))
      const foot = q(stat, '.foot')
      add(`${name}/脚注`, foot)
      for (const span of qa(foot, ':scope > span')) {
        add(`${name}/脚注[${ownText(span)}]`, span, text(span))
        add(`${name}/脚注[${ownText(span)}]/数`, q(span, 'b'), null, 'style')
      }
    }
    /* 指标卡和页签卡片之间工程多的那一行说明 */
    origin = contentBase()
    add('指标卡下面的说明', q(content, ':scope > .stat-note'), text(q(content, ':scope > .stat-note')))

    const card = block('页签卡片', q(content, ':scope > .card'), contentBase())
    for (const item of qa(card, '.el-tabs__item')) {
      const name = `页签[${ownText(item)}]`
      add(name, item, ownText(item))
      fact(`${name}/选中`, item.classList.contains('is-active'))
      const badge = q(item, '.el-badge__content')
      add(`${name}/角标`, badge, text(badge))
    }
    add('页签/活动条', q(card, '.el-tabs__active-bar'))

    const dn = pane('dn')
    const cardBase = origin
    const bar = block('筛选栏', q(dn, '.filter-bar'), cardBase)
    const search = q(bar, ':scope > .el-input')
    add('筛选栏/搜索框', search, q(search, 'input')?.getAttribute('placeholder') ?? '')
    icon('筛选栏/搜索框/图标', q(search, '.el-input__prefix .el-icon'))
    for (const sel of qa(bar, ':scope > .el-select')) {
      const ph = text(q(sel, '.el-select__placeholder'))
      add(`筛选栏/下拉[${ph}]`, sel, ph)
      add(`筛选栏/下拉[${ph}]/框`, q(sel, '.el-select__wrapper'))
      fact(`筛选栏/下拉[${ph}]/不可用`, disabled(q(sel, '.el-select__wrapper')))
    }
    button('筛选栏/重置', q(bar, ':scope > button'))

    const tbl = block('企业表', q(dn, '.el-table'), cardBase)
    table('企业表', tbl, (tr) => text(q(tr, '.ent-name b')))
    for (const tr of qa(tbl, '.el-table__body tr.el-table__row')) {
      const row = `企业表/行[${text(q(tr, '.ent-name b'))}]`
      add(`${row}/企业名称`, q(tr, '.ent-name b'), null, 'style')
      add(`${row}/编号一行`, q(tr, '.ent-name span'), null, 'style')
      add(`${row}/状态圆点`, q(tr, 'td:nth-child(4) .dot'), null, 'size')
      add(`${row}/入驻时间`, q(tr, 'td:nth-child(10) .num'), null, 'style')
      add(`${row}/入驻来源`, q(tr, 'td:nth-child(10) .small'), null, 'style')
      icon(`${row}/更多的箭头`, q(tr, 'td:nth-child(11) .el-dropdown .el-icon'))
    }
    const foot = block('表下一行', q(dn, '.tbl-foot'), cardBase)
    add('表下一行/说明', q(foot, ':scope > span'), text(q(foot, ':scope > span')))
    add('表下一行/页码', q(foot, '.el-pagination'))
    button('表下一行/加载更多', q(foot, ':scope > button'))
  }

  /* ============================== 上游企业页签 ============================== */
  if (scope === 'tab-up' && content) {
    const up = pane('up')
    const base = (): { x: number; y: number } => {
      const r = up!.getBoundingClientRect()
      return { x: r.x, y: r.y }
    }
    const alert = block('说明条', q(up, '.el-alert'), base())
    add('说明条/文字', q(alert, '.el-alert__title'), text(q(alert, '.el-alert__title')))
    icon('说明条/图标', q(alert, '.el-alert__icon'))
    const tbl = block('购买主体表', q(up, '.el-table'), base())
    table('购买主体表', tbl, (_tr, i) => `第${i + 1}行`)
    qa(tbl, '.el-table__body tr.el-table__row').forEach((tr, i) => {
      add(`购买主体表/行[第${i + 1}行]/名称`, q(tr, '.ent-name b'), null, 'style')
      add(`购买主体表/行[第${i + 1}行]/编号一行`, q(tr, '.ent-name span'), null, 'style')
    })
    const foot = block('表下一行', q(up, '.tbl-foot'), base())
    add('表下一行/说明', q(foot, ':scope > span'), text(q(foot, ':scope > span')))
  }

  /* ============================== 待审核页签 ============================== */
  if (scope === 'tab-audit' && content) {
    const audit = pane('audit')
    const base = (): { x: number; y: number } => {
      const r = audit!.getBoundingClientRect()
      return { x: r.x, y: r.y }
    }
    const bar = block('审核类型', q(audit, '.filter-bar'), base())
    for (const rb of qa(bar, '.el-radio-button')) {
      const name = `审核类型[${noCount(text(rb))}]`
      add(name, rb, text(rb))
      add(`${name}/按钮面`, q(rb, '.el-radio-button__inner'))
      fact(`${name}/选中`, rb.classList.contains('is-active'))
    }
    const tbl = block('待审核表', q(audit, '.el-table'), base())
    table('待审核表', tbl, (_tr, i) => `第${i + 1}行`)
    const foot = block('表下一行', q(audit, '.tbl-foot'), base())
    add('表下一行/说明', q(foot, ':scope > span'), text(q(foot, ':scope > span')))
  }

  /* ============================== 下游企业详情抽屉 ============================== */
  if (scope === 'drawer') {
    const drawer = qa(document, '.el-drawer').find((d) => shown(d)) ?? null
    if (!drawer) return out
    const dr = drawer.getBoundingClientRect()
    origin = { x: dr.x, y: dr.y }
    fact('抽屉/贴着右边', Math.abs(dr.right - document.documentElement.clientWidth) < 1)
    add('抽屉', drawer)
    add('抽屉/标题栏', q(drawer, '.el-drawer__header'))
    add('抽屉/标题', q(drawer, '.el-drawer__title'), text(q(drawer, '.el-drawer__title')))
    add('抽屉/关闭', q(drawer, '.el-drawer__close-btn'))
    const body = q(drawer, '.el-drawer__body')
    add('抽屉/内容区', body)
    /* 工程的内容外面多套了一层（放“加载中”），里面的结构和原型一样 */
    const root = q(body, ':scope > .ent-drawer') ?? body
    if (!root) return out
    const rr = root.getBoundingClientRect()
    /* 原型的内容直接放在抽屉的内容区里，位置从内容区的内边距里面算起 */
    const pad = root === body ? { x: parseFloat(getComputedStyle(root).paddingLeft), y: parseFloat(getComputedStyle(root).paddingTop) } : { x: 0, y: 0 }
    const rootBase = { x: rr.x + pad.x, y: rr.y + pad.y }
    origin = rootBase

    const tags = q(root, ':scope > .row')
    add('标签行', tags)
    qa(tags, ':scope > .el-tag').forEach((tag, i) => add(`标签行/第${i + 1}个标签`, tag, text(tag)))
    add('标签行/订阅数', q(tags, ':scope > span.muted'), text(q(tags, ':scope > span.muted')))

    let name = ''
    let n = 0
    for (const el of Array.from(root.children) as HTMLElement[]) {
      if (!shown(el)) continue
      if (el.classList.contains('sec-title')) {
        name = `小节[${text(q(el, ':scope > span:first-child'))}]`
        n = 0
        origin = rootBase
        secTitle(name, el)
        continue
      }
      if (!name) continue
      n++
      if (el.classList.contains('el-descriptions')) descriptions(name, el)
      else if (el.classList.contains('el-table')) table(name, el, (_tr, i) => `第${i + 1}行`)
      else if (el.classList.contains('tip-box')) {
        add(`${name}/提示`, el, text(el), 'size')
        qa(el, 'a').forEach((a) => add(`${name}/提示/链接`, a, text(a), 'style'))
      } else if (el.classList.contains('lock-block')) {
        add(`${name}/锁定块`, el, null, 'size')
        add(`${name}/锁定块/图标框`, q(el, '.ic'), null, 'size')
        icon(`${name}/锁定块/图标`, q(el, '.ic .el-icon'))
        add(`${name}/锁定块/标题`, q(el, 'h4'), text(q(el, 'h4')), 'size')
        add(`${name}/锁定块/说明`, q(el, 'p'), text(q(el, 'p')), 'size')
        qa(el, 'p b').forEach((b) => add(`${name}/锁定块/说明/加粗[${text(b)}]`, b, text(b), 'style'))
        button(`${name}/锁定块/按钮`, q(el, 'button'), 'size')
        add(`${name}/锁定块/工单次数`, q(el, 'span.muted'), text(q(el, 'span.muted')), 'size')
      } else if (el.classList.contains('row')) {
        add(`${name}/按钮行`, el, null, 'size')
        for (const b of qa(el, ':scope > button')) button(`${name}/按钮[${text(b)}]`, b, 'size')
        const tail = q(el, ':scope > span')
        add(`${name}/按钮行/说明`, tail, text(tail), 'size')
        add(`${name}/按钮行/说明/链接`, q(tail, 'a'), text(q(tail, 'a')), 'style')
      } else if (el.classList.contains('prog-steps')) {
        add(`${name}/进度条`, el, null, 'size')
        fact(`${name}/进度条/格数`, el.children.length)
      } else add(`${name}/第${n}块小字`, el, text(el), 'size')
    }
  }

  /* ============================== 弹窗：限流配额、上游详情、准入审核 ============================== */
  if (scope === 'dialog-quota' || scope === 'dialog-buyer' || scope === 'dialog-audit') {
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

    qa(body, '.el-descriptions').forEach((d) => {
      add('属性表/位置', d)
      descriptions('属性', d)
    })
    for (const sec of qa(body, '.sec-title')) secTitle(`小节[${noCount(text(q(sec, ':scope > span:first-child')))}]`, sec)
    qa(body, '.el-table').forEach((t) => {
      add('成员表/位置', t)
      table('成员表', t, (_tr, i) => `第${i + 1}行`)
    })
    qa(body, '.el-checkbox').forEach((c, i) => {
      add(`核对项${i + 1}`, c, text(c))
      fact(`核对项${i + 1}/勾上`, c.classList.contains('is-checked'))
      fact(`核对项${i + 1}/不可勾`, c.classList.contains('is-disabled'))
    })
    for (const item of qa(body, '.el-form-item')) {
      const label = text(q(item, '.el-form-item__label'))
      const n = `表单[${label}]`
      add(n, item)
      add(`${n}/标签`, q(item, '.el-form-item__label'), label)
      const contentEl = q(item, '.el-form-item__content')
      add(`${n}/内容`, contentEl, contentEl && !contentEl.children.length ? text(contentEl) : null)
      const number = q(item, '.el-input-number')
      if (number) {
        add(`${n}/数字框`, number)
        add(`${n}/数字框/减`, q(number, '.el-input-number__decrease'))
        add(`${n}/数字框/加`, q(number, '.el-input-number__increase'))
      }
      const area = q(item, 'textarea')
      if (area) add(`${n}/多行输入`, area, `提示语：${area.getAttribute('placeholder') ?? ''}；行数：${area.getAttribute('rows') ?? ''}；不可改：${(area as HTMLTextAreaElement).disabled}`)
      qa(contentEl, ':scope > span.muted').forEach((s) => add(`${n}/后面的小字`, s, text(s)))
    }
    qa(body, '.tip-box').forEach((tip, i) => add(`提示${i + 1}`, tip, text(tip)))
    qa(body, 'div.small.muted').forEach((note, i) => add(`小字${i + 1}`, note, text(note)))

    add('底栏', q(dlg, '.el-dialog__footer'))
    for (const b of qa(dlg, '.el-dialog__footer button')) button(`底栏/按钮[${text(b)}]`, b)
  }

  return out
}
