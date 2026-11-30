/* “地区与仓库”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。
 *
 * 每个元素量什么，按它是不是随数据变来定：
 * - 固定的文字（标题、表头、表单标签、说明、按钮）：文字、位置、尺寸、计算样式都比；
 * - 装数据的格子（指标卡的数值、详情的取值、表格的行）：只比尺寸和样式，或者只比样式——里面的字是数据，不在这里比；
 * - 图标：比画的是不是同一个图形。
 * 位置是相对于它所在区块左上角的（区块自己的位置相对于内容区），这样前面的区块高度不同，不会让后面的区块里每个元素都报一遍。
 *
 * 这两个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */
import type { Measured } from '../measure'

/** 页面内容区的七个区块 */
export function measureRegionPage(): Measured[] {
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
  /** 一张表：表头逐格比文字、位置、样式；第一行数据逐格比尺寸和样式 */
  function table(name: string, root: HTMLElement | null): void {
    const tb = q(root, '.el-table')
    if (!tb) return
    add(`${name}/表格`, tb)
    qa(tb, '.el-table__header th').forEach((th, i) => {
      const label = clean(th.textContent) || (q(th, '.el-checkbox') ? '选择框' : `第${i + 1}列`)
      add(`${name}/表头[${label}]`, th, clean(th.textContent))
      add(`${name}/表头[${label}]/字`, q(th, '.cell'))
    })
    const first = q(tb, '.el-table__body tr.el-table__row')
    qa(first, 'td').forEach((td, i) => {
      add(`${name}/第一行/第${i + 1}格`, td, null, 'size')
      add(`${name}/第一行/第${i + 1}格/字`, q(td, '.cell'), null, 'size')
    })
  }
  const cardTitle = (name: string, card: HTMLElement | null): void => {
    const title = q(card, '.card-title')
    add(`${name}/标题栏`, title)
    const main = q(title, ':scope > span')
    add(`${name}/标题`, main, main ? ownText(main) : null)
    add(`${name}/标题/小字`, q(main, 'small'), clean(q(main, 'small')?.textContent))
  }

  const content = q(document, '.stp-content')
  if (!content) return out
  const cards = qa(content, ':scope > .card')
  const byTitle = (title: string): HTMLElement | null => qa(content, '.card').find((c) => clean(q(c, '.card-title > span')?.textContent).startsWith(title)) ?? null

  /* ---------- 标题区 ---------- */
  const head = block('标题区', q(content, '.stp-page-head'))
  add('标题区/说明', q(head, 'p'), clean(q(head, 'p')?.textContent))
  for (const b of qa(head, '.actions button')) {
    add(`标题区/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
    icon(`标题区/按钮[${clean(b.textContent)}]/图标`, q(b, '.el-icon'))
  }

  /* ---------- 指标卡 ---------- */
  const grid = block('指标卡', q(content, ':scope > .grid.c5'))
  for (const stat of qa(grid, ':scope > .stat')) {
    const label = q(stat, '.label')
    const name = `指标卡[${label ? ownText(label) : ''}]`
    add(name, stat)
    add(`${name}/名称`, label, label ? ownText(label) : null)
    icon(`${name}/名称/提示图标`, q(label, '.el-icon'), 'size')
    add(`${name}/数值`, q(stat, '.value'))
    add(`${name}/单位`, q(stat, '.value .unit'), clean(q(stat, '.value .unit')?.textContent), 'size')
    add(`${name}/脚注`, q(stat, '.foot'))
    /* 脚注每一项：前面的字是固定的（比），数字是数据（只比样式） */
    qa(stat, '.foot > span').forEach((s, i) => {
      add(`${name}/脚注[${i + 1}]`, s, ownText(s).replace(/[0-9]+$/, '').trim(), 'style')
      add(`${name}/脚注[${i + 1}]/数`, q(s, 'b'), null, 'style')
    })
    add(`${name}/图标框`, q(stat, '.ico'))
    icon(`${name}/图标`, q(stat, '.ico .el-icon'))
  }

  /* ---------- 行政区划、地区详情、标准仓库库 ---------- */
  const main = block('地区与仓库', cards[0] ?? null)
  const wrap = q(main, '.rg-wrap')
  add('地区与仓库/两栏', wrap)
  const left = q(wrap, ':scope > div:first-child')
  const right = q(wrap, ':scope > div:last-child')
  add('行政区划', left)
  cardTitle('行政区划', left)
  const treeSearch = q(left, '.el-input')
  add('行政区划/搜索框', treeSearch, q(treeSearch, 'input')?.getAttribute('placeholder') ?? '')
  add('行政区划/搜索框/输入', q(treeSearch, '.el-input__wrapper'))
  icon('行政区划/搜索框/图标', q(treeSearch, '.el-input__prefix .el-icon'))
  add('行政区划/树', q(left, '.rg-tree'))
  /* 树里的节点是数据，顺序两边不同；这里量样式：一个省级、选中的那个地级、一个区县 */
  const nodeOf = (name: string): HTMLElement | null => qa(left, '.el-tree-node__content').find((n) => clean(q(n, '.node > span')?.textContent) === name) ?? null
  for (const [label, text] of [
    ['省级', '江苏省'],
    ['选中的地级', '苏州市'],
    ['区县', '相城区'],
  ] as const) {
    const n = nodeOf(text)
    add(`行政区划/节点[${label}]`, n, null, 'size')
    add(`行政区划/节点[${label}]/展开箭头`, q(n, '.el-tree-node__expand-icon'), null, 'size')
    add(`行政区划/节点[${label}]/名称`, q(n, '.node > span'), text, 'size')
    add(`行政区划/节点[${label}]/代码`, q(n, '.node .cd'), clean(q(n, '.node .cd')?.textContent), 'size')
  }
  const current = qa(left, '.el-tree-node.is-current > .el-tree-node__content')
  out.push({ key: '行政区划/选中的节点', text: current.map((n) => clean(q(n, '.node > span')?.textContent)).join('、') || '（没有）', rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })

  add('地区详情', right)
  const title = q(right, '.card-title')
  add('地区详情/标题栏', title)
  const titleMain = q(title, ':scope > span')
  add('地区详情/标题', titleMain, titleMain ? ownText(titleMain) : null)
  add('地区详情/标题/小字', q(titleMain, 'small'), clean(q(titleMain, 'small')?.textContent))
  add('地区详情/状态', q(title, '.right .el-tag'), clean(q(title, '.right .el-tag')?.textContent))
  add('地区详情/区划变更记录', q(title, '.right button'), clean(q(title, '.right button')?.textContent))
  const desc = q(right, '.el-descriptions')
  add('地区详情/属性表', desc)
  for (const label of qa(desc, '.el-descriptions__label')) {
    const name = clean(label.textContent)
    add(`地区详情/属性[${name}]/名称`, label, name)
    const value = label.nextElementSibling
    add(`地区详情/属性[${name}]/取值`, value, clean(value?.textContent))
  }
  const sec = q(right, '.sec-title')
  add('标准仓库库/标题栏', sec)
  const secMain = q(sec, ':scope > span')
  add('标准仓库库/标题', secMain, secMain ? ownText(secMain) : null)
  add('标准仓库库/标题/范围和个数', q(secMain, 'small'), clean(q(secMain, 'small')?.textContent))
  add('标准仓库库/只看所选地区', q(sec, '.el-checkbox'), clean(q(sec, '.el-checkbox')?.textContent))
  out.push({ key: '标准仓库库/只看所选地区/勾上', text: String(!!q(sec, '.el-checkbox.is-checked')), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
  const whSearch = q(sec, '.el-input')
  add('标准仓库库/搜索框', whSearch, q(whSearch, 'input')?.getAttribute('placeholder') ?? '')
  icon('标准仓库库/搜索框/图标', q(whSearch, '.el-input__prefix .el-icon'))
  const addBtn = q(sec, 'button')
  add('标准仓库库/新增', addBtn, clean(addBtn?.textContent))
  icon('标准仓库库/新增/图标', q(addBtn, '.el-icon'))
  table('标准仓库库', right)
  /* 每个仓库一行：按仓库名称对应（两边的顺序不同），比每一格的文字和尺寸 */
  for (const tr of qa(right, '.el-table__body tr.el-table__row')) {
    const name = `标准仓库库/行[${clean(q(tr, '.wh-name b')?.textContent)}]`
    add(name, tr, null, 'size')
    qa(tr, 'td').forEach((td, i) => add(`${name}/第${i + 1}格`, td, clean(td.textContent), 'size'))
    add(`${name}/名称`, q(tr, '.wh-name b'), null, 'style')
    add(`${name}/编码`, q(tr, '.wh-name span'), null, 'style')
    add(`${name}/别名数`, q(tr, 'td:nth-child(4) span.num'), null, 'size')
    add(`${name}/状态`, q(tr, '.el-tag'), null, 'size')
    for (const b of qa(tr, 'button')) add(`${name}/按钮[${clean(b.textContent)}]`, b, clean(b.textContent), 'size')
  }
  const note = right ? (right.lastElementChild as HTMLElement | null) : null
  add('标准仓库库/口径说明', note, clean(note?.textContent))

  /* ---------- 仓库映射待确认队列 ---------- */
  const queue = block('待确认队列', byTitle('仓库映射待确认队列'))
  cardTitle('待确认队列', queue)
  const batch = q(queue, '.card-title .right button')
  add('待确认队列/批量确认', batch, clean(batch?.textContent))
  out.push({ key: '待确认队列/批量确认/不可点', text: String(!!batch?.hasAttribute('disabled')), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
  icon('待确认队列/批量确认/图标', q(batch, '.el-icon'))
  table('待确认队列', queue)
  out.push({ key: '待确认队列/行数', text: String(qa(queue, '.el-table__body tr.el-table__row').length), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
  add('待确认队列/表下说明', q(queue, '.tbl-foot'), clean(q(queue, '.tbl-foot')?.textContent))

  /* ---------- 上游自定义销售大区 ---------- */
  const zones = block('销售大区', byTitle('上游自定义销售大区'))
  cardTitle('销售大区', zones)
  const readonly = q(zones, '.card-title .right .el-tag')
  add('销售大区/只读', readonly, clean(readonly?.textContent))
  icon('销售大区/只读/图标', q(readonly, '.el-icon'))
  table('销售大区', zones)
  out.push({ key: '销售大区/行数', text: String(qa(zones, '.el-table__body tr.el-table__row').length), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
  add('销售大区/说明', q(zones, '.tip-box'), clean(q(zones, '.tip-box')?.textContent))
  add('销售大区/说明/加粗', q(zones, '.tip-box b'), clean(q(zones, '.tip-box b')?.textContent))

  /* ---------- 地区口径说明 ---------- */
  const cal = block('口径说明', byTitle('地区口径说明'))
  cardTitle('口径说明', cal)
  add('口径说明/列表', q(cal, '.cal-list'))
  qa(cal, '.cal-list li').forEach((li, i) => {
    add(`口径说明/第${i + 1}条`, li, clean(li.textContent))
    qa(li, 'b').forEach((b) => add(`口径说明/第${i + 1}条/加粗[${clean(b.textContent)}]`, b, clean(b.textContent)))
  })
  const link = q(cal, '.cal-list a')
  add('口径说明/链接', link, clean(link?.textContent))
  /* 链接去哪个页面：原型是 master-category.html，工程是 /admin/master-category，取最后一段比 */
  out.push({ key: '口径说明/链接/去向', text: (link?.getAttribute('href') ?? '').replace(/^.*\//, '').replace(/\.html$/, ''), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
  add('口径说明/提示', q(cal, '.tip-box'), clean(q(cal, '.tip-box')?.textContent))

  /* ---------- 变更日志 ---------- */
  const logs = block('变更日志', byTitle('变更日志'))
  cardTitle('变更日志', logs)
  table('变更日志', logs)
  qa(logs, '.el-table__body tr.el-table__row').forEach((tr, r) => {
    add(`变更日志/第${r + 1}行`, tr)
    qa(tr, 'td').forEach((td, i) => add(`变更日志/第${r + 1}行/第${i + 1}格`, td, clean(td.textContent)))
  })

  return out
}

/** 现在开着的弹窗（新增、编辑、合并） */
export function measureRegionDialog(): Measured[] {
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

  for (const item of qa(dlg, '.el-form-item')) {
    const label = clean(q(item, '.el-form-item__label')?.textContent)
    const name = `表单[${label}]`
    add(name, item)
    add(`${name}/标签`, q(item, '.el-form-item__label'), label)
    add(`${name}/内容`, q(item, '.el-form-item__content'))
    qa(item, '.el-input, .el-cascader, .el-select').forEach((box, i) => {
      /* 级联选择器里面还套着一个输入框，只量外面那一层 */
      if (box.classList.contains('el-input') && box.closest('.el-cascader, .el-select')) return
      const input = box.querySelector<HTMLInputElement>('input')
      const kind = box.classList.contains('el-cascader') ? '级联' : box.classList.contains('el-select') ? '下拉' : '输入框'
      add(`${name}/${kind}${i + 1}`, box, input ? `提示语：${input.getAttribute('placeholder') ?? ''}；取值：${input.value}；不可改：${input.disabled}` : clean(box.textContent))
    })
    qa(item, '.el-tag').forEach((tag) => add(`${name}/标签项[${clean(tag.textContent)}]`, tag, clean(tag.textContent)))
    qa(item, '.el-radio').forEach((radio) => {
      add(`${name}/单选[${clean(radio.textContent)}]`, radio, clean(radio.textContent))
      out.push({ key: `${name}/单选[${clean(radio.textContent)}]/选中`, text: String(radio.classList.contains('is-checked')), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
    })
    /* 合并弹窗里“被合并仓库”一行：名称和后面的编码、地址 */
    add(`${name}/加粗`, q(item, '.el-form-item__content > b'), clean(q(item, '.el-form-item__content > b')?.textContent))
    add(`${name}/小字`, q(item, '.el-form-item__content > span.muted'), clean(q(item, '.el-form-item__content > span.muted')?.textContent))
  }

  /* 合并弹窗：影响评估 */
  const impact = q(dlg, '.impact')
  if (impact) {
    const caption = impact.previousElementSibling
    add('影响评估/小标题', caption, clean(caption?.textContent))
    add('影响评估', impact)
    for (const cell of qa(impact, ':scope > div')) {
      const label = clean(q(cell, 'span')?.textContent)
      add(`影响评估[${label}]`, cell)
      add(`影响评估[${label}]/名称`, q(cell, 'span'), label)
      add(`影响评估[${label}]/数`, q(cell, 'b'), clean(q(cell, 'b')?.textContent))
    }
  }
  const plain = q(dlg, '.plain-table')
  if (plain) {
    add('影响说明', plain)
    qa(plain, 'tr').forEach((tr, i) => {
      const cells = qa(tr, 'td')
      add(`影响说明/第${i + 1}行/名称`, cells[0], clean(cells[0]?.textContent))
      add(`影响说明/第${i + 1}行/内容`, cells[1], clean(cells[1]?.textContent))
    })
  }
  qa(dlg, '.tip-box').forEach((tip, i) => add(`提示${i + 1}`, tip, clean(tip.textContent)))

  add('底栏', q(dlg, '.el-dialog__footer'))
  for (const b of qa(dlg, '.el-dialog__footer button')) {
    add(`底栏/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
    out.push({ key: `底栏/按钮[${clean(b.textContent)}]/不可点`, text: String(b.hasAttribute('disabled')), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })
  }
  return out
}
