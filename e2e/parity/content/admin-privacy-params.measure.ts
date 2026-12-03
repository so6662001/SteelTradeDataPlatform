/* “防反推参数”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。办法和“地区与仓库”的一样（admin-master-region.measure.ts）。
 *
 * 每个元素量什么，按它是不是随数据变来定：
 * - 固定的文字（标题、表头、表单标签、说明、按钮）：文字、位置、尺寸、计算样式都比；
 * - 表格里的行：按这一行的名字（参数名、申请编号、类别）对应，逐格比文字和尺寸；
 * - 图标：比画的是不是同一个图形。
 * 位置是相对于它所在区块左上角的（区块自己的位置相对于内容区）。
 *
 * “待生效变更”页签是两边各把那条待复核的示例变更复核通过以后量的。
 * 这两个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */
import type { Measured } from '../measure'

/** 标题区、指标卡、页签条，和现在开着的那个页签里的内容 */
export function measureParamsPage(): Measured[] {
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
  const ownText = (el: Element): string =>
    clean(
      Array.from(el.childNodes)
        .filter((n) => n.nodeType === Node.TEXT_NODE)
        .map((n) => n.textContent)
        .join(' '),
    )
  const fact = (key: string, text: string): void => void out.push({ key, text, rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })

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
  const icon = (key: string, el: Element | null | undefined, mode: Mode = 'full'): void => {
    if (el) add(key, el, digest((el.querySelector('svg') || el).innerHTML.replace(/\s+/g, ' ').replace(/ data-v-[0-9a-f]+=""/g, '')), mode)
  }
  /** 开始量一个区块：区块自己的位置相对于内容区，里面的元素相对于区块 */
  function block(name: string, el: HTMLElement | null): HTMLElement | null {
    if (!el) return null
    const c = content!.getBoundingClientRect()
    origin = { x: c.x, y: c.y }
    add(name, el)
    const r = el.getBoundingClientRect()
    origin = { x: r.x, y: r.y }
    return el
  }
  const button = (key: string, b: HTMLElement | null): void => {
    if (!b) return
    add(key, b, clean(b.textContent))
    fact(`${key}/不可点`, String(b.hasAttribute('disabled')))
    icon(`${key}/图标`, q(b, '.el-icon'))
  }
  /** 链接去哪个页面：原型是 xxx.html，工程是 /admin/xxx，取最后一段比 */
  const link = (key: string, a: HTMLElement | null): void => {
    if (!a) return
    add(key, a, clean(a.textContent))
    fact(`${key}/去向`, (a.getAttribute('href') ?? '').replace(/^.*\//, '').replace(/\.html$/, ''))
  }
  const groupTitle = (key: string, el: HTMLElement | null): void => {
    add(key, el, el ? ownText(el) : null)
    add(`${key}/色条`, q(el, 'i'))
    add(`${key}/小字`, q(el, 'small'), clean(q(el, 'small')?.textContent))
  }
  const tipBox = (key: string, el: HTMLElement | null): void => {
    add(key, el, clean(el?.textContent))
    qa(el, 'b').forEach((b) => add(`${key}/加粗[${clean(b.textContent).slice(0, 12)}]`, b, clean(b.textContent)))
    qa(el, 'a').forEach((a) => link(`${key}/链接[${clean(a.textContent)}]`, a))
  }
  /** 一张 Element Plus 的表：表头逐格比；每一行按 rowKey 给的名字对应，逐格比文字和尺寸，格子里的标签、按钮、小字也比 */
  function table(name: string, tb: HTMLElement | null, rowKey: (tr: HTMLElement, i: number) => string): void {
    if (!tb) return
    add(`${name}/表格`, tb)
    qa(tb, '.el-table__header th').forEach((th, i) => {
      const label = clean(th.textContent) || `第${i + 1}列`
      add(`${name}/表头[${label}]`, th, clean(th.textContent))
      add(`${name}/表头[${label}]/字`, q(th, '.cell'))
      add(`${name}/表头[${label}]/标记`, q(th, '.level-tag'), clean(q(th, '.level-tag')?.textContent))
    })
    const trs = qa(tb, '.el-table__body tr.el-table__row')
    fact(`${name}/行数`, String(trs.length))
    trs.forEach((tr, r) => {
      const row = `${name}/行[${rowKey(tr, r)}]`
      add(row, tr, null, 'size')
      qa(tr, 'td').forEach((td, i) => {
        const cellKey = `${row}/第${i + 1}格`
        add(cellKey, td, clean(td.textContent), 'size')
        add(`${cellKey}/字`, q(td, '.cell'), null, 'size')
        qa(td, '.el-tag').forEach((t) => add(`${cellKey}/标签[${clean(t.textContent)}]`, t, clean(t.textContent), 'size'))
        qa(td, 'button').forEach((b) => {
          add(`${cellKey}/按钮[${clean(b.textContent)}]`, b, clean(b.textContent), 'size')
          fact(`${cellKey}/按钮[${clean(b.textContent)}]/不可点`, String(b.hasAttribute('disabled')))
        })
        qa(td, '.p-name b, .p-name span, .p-val, .code, .level-tag, .dot, .num, .small').forEach((x, n) => add(`${cellKey}/小件${n + 1}`, x, null, 'size'))
      })
    })
    const empty = q(tb, '.el-table__empty-block')
    if (empty && !trs.length) add(`${name}/空表`, empty, clean(empty.textContent), 'size')
  }
  /** 一张普通的表（plain-table）：表头、每一格的文字和尺寸 */
  function plain(name: string, tb: HTMLElement | null): void {
    if (!tb) return
    add(`${name}/表格`, tb)
    qa(tb, 'thead th').forEach((th) => add(`${name}/表头[${clean(th.textContent)}]`, th, clean(th.textContent)))
    const trs = qa(tb, 'tbody tr')
    fact(`${name}/行数`, String(trs.length))
    trs.forEach((tr, r) => qa(tr, 'td').forEach((td, i) => add(`${name}/第${r + 1}行/第${i + 1}格`, td, clean(td.textContent))))
  }
  const firstCell = (tr: HTMLElement): string => clean(q(tr, 'td')?.textContent)

  const content = q(document, '.stp-content')
  if (!content) return out
  const tabs = q(content, ':scope > .card .el-tabs')
  const activeName = (q(tabs, '.el-tabs__item.is-active')?.id ?? '').replace(/^tab-/, '')

  /* ---------- 标题区、指标卡：只在“参数配置”页签开着的时候量（别的页签那一部分只比页签里面） ---------- */
  if (activeName === 'params') {
    const head = block('标题区', q(content, '.stp-page-head'))
    add('标题区/说明', q(head, 'p'), clean(q(head, 'p')?.textContent))
    add('标题区/按钮区', q(head, '.actions'))
    for (const b of qa(head, '.actions button')) button(`标题区/按钮[${clean(b.textContent)}]`, b)

    const grid = block('指标卡', q(content, ':scope > .grid.c4'))
    for (const stat of qa(grid, ':scope > .stat')) {
      const label = q(stat, '.label')
      const name = `指标卡[${label ? ownText(label) : ''}]`
      add(name, stat)
      add(`${name}/名称`, label, label ? ownText(label) : null)
      icon(`${name}/名称/提示图标`, q(label, '.el-icon'), 'size')
      add(`${name}/数值`, q(stat, '.value'), clean(q(stat, '.value')?.textContent))
      add(`${name}/单位`, q(stat, '.value .unit'), clean(q(stat, '.value .unit')?.textContent), 'size')
      add(`${name}/脚注`, q(stat, '.foot'), clean(q(stat, '.foot')?.textContent))
      qa(stat, '.foot > *').forEach((s, i) => add(`${name}/脚注[${i + 1}]`, s, null, 'style'))
      add(`${name}/图标框`, q(stat, '.ico'))
      icon(`${name}/图标`, q(stat, '.ico .el-icon'))
    }
    /* 指标卡和页签卡片之间的东西（工程在这里有一行说明） */
    const between = Array.from(content.children).filter((el) => !el.matches('.stp-page-head, .grid.c4, .card, .stp-footer, footer'))
    fact('指标卡下面多出来的行', between.map((el) => clean(el.textContent)).join(' / ') || '（没有）')
  }

  /* ---------- 页签条 ---------- */
  const card = block('页签卡片', q(content, ':scope > .card'))
  add('页签条', q(card, '.el-tabs__header'))
  for (const item of qa(card, '.el-tabs__item')) {
    const name = clean(ownText(item)) || clean(item.textContent)
    add(`页签[${name}]`, item, clean(item.textContent))
    add(`页签[${name}]/角标`, q(item, '.el-badge__content'), clean(q(item, '.el-badge__content')?.textContent))
  }
  fact('当前页签', activeName)
  add('当前页签的下划线', q(card, '.el-tabs__active-bar'), null, 'size')

  const pane = q(card, `#pane-${activeName}`)
  if (!pane) return out
  const p = pane.getBoundingClientRect()
  origin = { x: p.x, y: p.y }
  fact('页签内容/高度', String(Math.round(p.height)))

  if (activeName === 'params') {
    tipBox('参数配置/说明', q(pane, ':scope > .tip-box'))
    const titles = qa(pane, ':scope > .grp-title')
    const tables = qa(pane, ':scope > .el-table')
    ;['量指标参数', '价格类参数'].forEach((g, i) => {
      groupTitle(`${g}/标题`, titles[i] ?? null)
      button(`${g}/标题/按钮`, q(titles[i], 'button'))
      table(g, tables[i] ?? null, (tr) => clean(q(tr, '.p-name b')?.textContent))
    })
    groupTitle('分品类披露粒度/标题', titles[2] ?? null)
    link('分品类披露粒度/标题/链接', q(titles[2], 'a'))
    table('分品类披露粒度', tables[2] ?? null, firstCell)
    /* 表下面的几行小字：逐行比（带不带“待确认”的标签也比） */
    const notes = qa(pane, ':scope > .small')
    notes.forEach((n, i) => {
      add(`分品类披露粒度/表下说明${i + 1}`, n, clean(n.textContent))
      add(`分品类披露粒度/表下说明${i + 1}/标签`, q(n, '.el-tag'), clean(q(n, '.el-tag')?.textContent), 'size')
    })
    fact('分品类披露粒度/表下说明/条数', String(notes.length))
  }

  if (activeName === 'pending') {
    const bar = q(pane, ':scope > .row')
    add('待复核/流程条', bar)
    add('待复核/流程', q(bar, '.flow-mini'))
    qa(bar, '.flow-mini > span').forEach((s) => add(`待复核/流程[${clean(s.textContent)}]`, s, clean(s.textContent)))
    qa(bar, '.flow-mini > .el-icon').forEach((s, i) => icon(`待复核/流程/箭头${i + 1}`, s))
    const who = q(bar, ':scope > span')
    add('待复核/当前操作人', who, clean(who?.textContent))
    add('待复核/当前操作人/姓名', q(who, 'b'), null, 'style')
    table('待复核', q(pane, ':scope > .el-table'), firstCell)
    tipBox('待复核/说明', q(pane, ':scope > .tip-box'))
  }

  if (activeName === 'queue') {
    const tips = qa(pane, ':scope > .tip-box')
    tipBox('待生效/说明', tips[0] ?? null)
    tipBox('待生效/待确认', tips[1] ?? null)
    add('待生效/待确认/标签', q(tips[1], '.el-tag'), clean(q(tips[1], '.el-tag')?.textContent))
    fact('待生效/提示框个数', String(tips.length))
    table('待生效', q(pane, ':scope > .el-table'), firstCell)
    const who = q(pane, ':scope > .small.muted')
    add('待生效/当前操作人', who, clean(who?.textContent))
    add('待生效/当前操作人/姓名', q(who, 'b'), null, 'style')
  }

  if (activeName === 'history') {
    table('变更历史', q(pane, ':scope > .el-table'), firstCell)
    const note = q(pane, ':scope > .small.muted')
    add('变更历史/表下说明', note, clean(note?.textContent))
    icon('变更历史/表下说明/图标', q(note, '.el-icon'))
    link('变更历史/表下说明/链接', q(note, 'a'))
    fact('变更历史/加载更多', String(qa(pane, 'button').some((b) => clean(b.textContent) === '加载更多')))
  }

  if (activeName === 'tests') {
    const bar = q(pane, ':scope > .run-bar')
    add('用例集/执行条', bar)
    button('用例集/执行条/按钮', q(bar, 'button'))
    const mid = q(bar, ':scope > div')
    add('用例集/执行条/说明', q(mid, 'span'), clean(q(mid, 'span')?.textContent))
    const last = q(bar, ':scope > span')
    add('用例集/执行条/上次执行', last, clean(last?.textContent))
    table('用例集', q(pane, ':scope > .el-table'), (tr) => clean(q(tr, 'td:nth-child(2) b')?.textContent))
    const notes = qa(pane, ':scope > .small')
    fact('用例集/表下说明', notes.map((n) => clean(n.textContent)).join(' / ') || '（没有）')
    const grid = q(pane, ':scope > .grid.c2')
    add('用例集/下面两栏', grid)
    const cols = qa(grid, ':scope > div')
    groupTitle('执行记录/标题', q(cols[0], '.grp-title'))
    plain('执行记录', q(cols[0], '.plain-table'))
    groupTitle('验收规则/标题', q(cols[1], '.grp-title'))
    tipBox('验收规则', q(cols[1], '.tip-box'))
  }

  if (activeName === 'mask') {
    const grids = qa(pane, ':scope > .grid')
    const cells = grids.flatMap((g) => qa(g, ':scope > div'))
    const names = ['按大类', '趋势', '组合', '说明']
    grids.forEach((g, i) => add(`屏蔽率/第${i + 1}排`, g))
    cells.forEach((c, i) => {
      add(`屏蔽率/${names[i]}`, c)
      groupTitle(`屏蔽率/${names[i]}/标题`, q(c, '.grp-title'))
    })
    /* 两张图的位置：原型是画出来的图，工程是一块说明 */
    for (const i of [0, 1]) {
      const box = cells[i] ? (Array.from(cells[i].children).find((el) => !el.classList.contains('grp-title')) as HTMLElement | undefined) : undefined
      add(`屏蔽率/${names[i]}/图`, box ?? null, null, 'size')
      fact(`屏蔽率/${names[i]}/图/画的是`, box && q(box, 'canvas') ? '图' : `说明：${clean(box?.textContent)}`)
    }
    table('屏蔽率/组合', q(cells[2], '.el-table'), firstCell)
    tipBox('屏蔽率/说明/内容', q(cells[3], '.tip-box'))
  }

  return out
}

/** 现在开着的弹窗（修改参数、一起改、公告预览、生效前撤销） */
export function measureParamsDialog(): Measured[] {
  const PROPS = [
    'color', 'backgroundColor', 'fontFamily', 'fontSize', 'fontWeight', 'lineHeight', 'textAlign', 'whiteSpace',
    'paddingTop', 'paddingRight', 'paddingBottom', 'paddingLeft', 'marginTop', 'marginRight', 'marginBottom', 'marginLeft',
    'borderTopWidth', 'borderRightWidth', 'borderBottomWidth', 'borderLeftWidth', 'borderTopStyle', 'borderLeftStyle', 'borderTopColor', 'borderLeftColor',
    'borderTopLeftRadius', 'borderTopRightRadius', 'borderBottomRightRadius', 'borderBottomLeftRadius',
    'display', 'position', 'alignItems', 'justifyContent', 'gridTemplateColumns', 'columnGap', 'rowGap', 'opacity', 'boxShadow', 'cursor', 'boxSizing', 'verticalAlign',
  ] as const
  type Mode = 'full' | 'size' | 'style'
  const out: Measured[] = []
  const seen = new Set<string>()
  const round = (n: number): number => Math.round(n * 100) / 100
  const clean = (s: string | null | undefined): string => (s || '').replace(/\s+/g, ' ').trim()
  const q = (root: ParentNode | null | undefined, sel: string): HTMLElement | null => (root ? root.querySelector<HTMLElement>(sel) : null)
  const qa = (root: ParentNode | null | undefined, sel: string): HTMLElement[] => (root ? Array.from(root.querySelectorAll<HTMLElement>(sel)) : [])
  const fact = (key: string, text: string): void => void out.push({ key, text, rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })

  const overlays = qa(document, '.el-overlay').filter((o) => getComputedStyle(o).display !== 'none')
  const dlg = q(overlays[overlays.length - 1], '.el-dialog')
  if (!dlg) return out
  const base = dlg.getBoundingClientRect()
  const vw = document.documentElement.clientWidth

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
          : { x: round(r.x - base.x), y: round(r.y - base.y), w: round(r.width), h: round(r.height) }
    out.push({ key: k, text, rect, style })
  }

  /* 弹窗自己：左右居中没有（相对于视口），离顶多远、多宽多高 */
  out.push({ key: '弹窗/水平居中', text: String(Math.abs(base.x + base.width / 2 - vw / 2) < 1), rect: { x: 0, y: round(base.y), w: round(base.width), h: round(base.height) }, style: {} })
  add('弹窗', dlg)
  add('弹窗/标题', q(dlg, '.el-dialog__title'), clean(q(dlg, '.el-dialog__title')?.textContent))
  add('弹窗/关闭', q(dlg, '.el-dialog__headerbtn'))
  add('弹窗/内容', q(dlg, '.el-dialog__body'))

  /* 上面的属性表（修改参数：当前值、建议默认值、说明；公告预览：发送对象、渠道、时间、条件） */
  const desc = q(dlg, '.el-descriptions')
  add('属性表', desc)
  for (const label of qa(desc, '.el-descriptions__label')) {
    const name = clean(label.textContent)
    add(`属性[${name}]/名称`, label, name)
    add(`属性[${name}]/取值`, label.nextElementSibling, clean(label.nextElementSibling?.textContent))
  }

  /* 提示框：按它的颜色和先后 */
  qa(dlg, '.tip-box').forEach((tip, i) => {
    const kind = ['red', 'orange', 'blue'].find((c) => tip.classList.contains(c)) ?? 'plain'
    add(`提示${i + 1}[${kind}]`, tip, clean(tip.textContent))
    qa(tip, 'b').forEach((b) => add(`提示${i + 1}/加粗[${clean(b.textContent).slice(0, 12)}]`, b, clean(b.textContent)))
    qa(tip, 'a').forEach((a) => add(`提示${i + 1}/链接[${clean(a.textContent)}]`, a, clean(a.textContent)))
  })

  /* 一起改：三项放不放进变更单、当前值和新值；公告预览：参数的调整前后 */
  qa(dlg, '.plain-table').forEach((tb, t) => {
    const name = `表${t + 1}`
    add(name, tb)
    qa(tb, 'thead th').forEach((th) => add(`${name}/表头[${clean(th.textContent)}]`, th, clean(th.textContent)))
    qa(tb, 'tbody tr').forEach((tr, r) =>
      qa(tr, 'td').forEach((td, i) => {
        const input = td.querySelector<HTMLInputElement>('input')
        add(`${name}/第${r + 1}行/第${i + 1}格`, td, input ? `取值：${input.value}；${clean(td.textContent)}` : clean(td.textContent))
        add(`${name}/第${r + 1}行/第${i + 1}格/数字输入框`, q(td, '.el-input-number'))
        add(`${name}/第${r + 1}行/第${i + 1}格/标签`, q(td, '.el-tag'), clean(q(td, '.el-tag')?.textContent))
        const box = q(td, '.el-checkbox')
        add(`${name}/第${r + 1}行/第${i + 1}格/复选框`, box)
        if (box) fact(`${name}/第${r + 1}行/第${i + 1}格/复选框/状态`, `勾着：${box.classList.contains('is-checked')}；锁住：${box.classList.contains('is-disabled')}`)
        const number = td.querySelector<HTMLInputElement>('.el-input-number input')
        if (number) fact(`${name}/第${r + 1}行/第${i + 1}格/数字输入框/不可改`, String(number.disabled))
      }),
    )
  })

  for (const item of qa(dlg, '.el-form-item')) {
    const label = clean(q(item, '.el-form-item__label')?.textContent)
    const name = `表单[${label}]`
    add(name, item)
    add(`${name}/标签`, q(item, '.el-form-item__label'), label)
    fact(`${name}/必填`, String(item.classList.contains('is-required')))
    add(`${name}/内容`, q(item, '.el-form-item__content'), clean(q(item, '.el-form-item__content')?.textContent))
    qa(item, '.el-input-number, .el-select, .el-textarea, .el-date-editor, .el-form-item__content > .el-input').forEach((box, i) => {
      const input = box.querySelector<HTMLInputElement | HTMLTextAreaElement>('input, textarea')
      const kind = box.classList.contains('el-input-number') ? '数字' : box.classList.contains('el-select') ? '下拉' : box.classList.contains('el-textarea') ? '多行' : box.classList.contains('el-date-editor') ? '日期' : '输入框'
      add(`${name}/${kind}${i + 1}`, box, input ? `提示语：${input.getAttribute('placeholder') ?? ''}；取值：${input.value}；不可改：${input.disabled}` : clean(box.textContent))
    })
    const sw = q(item, '.el-switch')
    add(`${name}/开关`, sw)
    if (sw) fact(`${name}/开关/状态`, `开着：${sw.classList.contains('is-checked')}；锁住：${sw.classList.contains('is-disabled')}`)
    qa(item, '.el-radio').forEach((radio) => {
      add(`${name}/单选[${clean(radio.textContent)}]`, radio, clean(radio.textContent))
      fact(`${name}/单选[${clean(radio.textContent)}]/状态`, `选中：${radio.classList.contains('is-checked')}；不可选：${radio.classList.contains('is-disabled')}`)
    })
    qa(item, '.el-tag').forEach((tag) => add(`${name}/方向[${clean(tag.textContent)}]`, tag, clean(tag.textContent)))
    qa(item, '.el-form-item__content > span, .el-form-item__content > .small').forEach((s, i) => add(`${name}/文字${i + 1}`, s, clean(s.textContent)))
  }

  /* 公告预览的正文 */
  const paper = q(dlg, '.notice-paper')
  if (paper) {
    add('公告', paper)
    add('公告/标题', q(paper, 'h3'), clean(q(paper, 'h3')?.textContent))
    add('公告/称呼', q(paper, ':scope > div:not(.sign)'), clean(q(paper, ':scope > div:not(.sign)')?.textContent))
    qa(paper, ':scope > p').forEach((x, i) => add(`公告/第${i + 1}段`, x, clean(x.textContent)))
    add('公告/落款', q(paper, '.sign'), clean(q(paper, '.sign')?.textContent))
  }

  add('底栏', q(dlg, '.el-dialog__footer'))
  for (const b of qa(dlg, '.el-dialog__footer button')) {
    add(`底栏/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
    fact(`底栏/按钮[${clean(b.textContent)}]/不可点`, String(b.hasAttribute('disabled')))
  }
  return out
}
