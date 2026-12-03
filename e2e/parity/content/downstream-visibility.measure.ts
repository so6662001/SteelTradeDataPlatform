/* “名称可见性设置”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。
 *
 * 每个元素量什么，按它是不是随数据变来定：
 * - 固定的文字（标题、卡片上的说明、表头、表单标签、按钮）：文字、位置、尺寸、计算样式都比；
 * - 装数据的格子（变更记录的行、名录卡片上的各项）：按行号、按名称对应，比文字和尺寸；
 * - 图标：比画的是不是同一个图形。
 * 位置是相对于它所在区块左上角的（区块自己的位置相对于内容区），这样前面的区块高度不同，不会让后面的区块里每个元素都报一遍。
 *
 * 这两个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */
import type { Measured } from '../measure'

/** 页面内容区的各个区块 */
export function measureVisibilityPage(): Measured[] {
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
  const button = (key: string, b: HTMLElement | null): void => {
    if (!b) return
    add(key, b, clean(b.textContent))
    fact(`${key}/不可点`, String(b.hasAttribute('disabled') || b.classList.contains('is-disabled')))
    icon(`${key}/图标`, q(b, '.el-icon'))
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
  const cardTitle = (name: string, card: HTMLElement | null): void => {
    const title = q(card, '.card-title')
    add(`${name}/标题栏`, title)
    const main = q(title, ':scope > span')
    add(`${name}/标题`, main, main ? ownText(main) : null)
    add(`${name}/标题/小字`, q(main, 'small'), clean(q(main, 'small')?.textContent))
  }
  const tags = (name: string, root: HTMLElement | null, sel = '.el-tag'): void => {
    fact(`${name}/标签`, qa(root, sel).map((t) => clean(t.textContent)).join('｜'))
    for (const t of qa(root, sel)) add(`${name}/标签[${clean(t.textContent)}]`, t, clean(t.textContent))
  }
  /** 一个下拉：选了什么（多选的是各个标签，单选的是框里的字）、能不能选、多大 */
  const select = (name: string, s: HTMLElement | null): void => {
    if (!s) return
    add(name, s)
    const chosen = qa(s, '.el-select__selected-item .el-tag').map((t) => clean(t.textContent))
    fact(`${name}/取值`, chosen.length ? chosen.join('｜') : clean(q(s, '.el-select__placeholder')?.textContent))
    fact(`${name}/不可选`, String(!!q(s, '.el-select__wrapper.is-disabled')))
    add(`${name}/框`, q(s, '.el-select__wrapper'))
  }

  const content = q(document, '.stp-content')
  if (!content) return out
  const byTitle = (title: string): HTMLElement | null => qa(content, '.card').find((c) => clean(q(c, '.card-title > span')?.textContent).startsWith(title)) ?? null

  /* ---------- 标题区 ---------- */
  const head = block('标题区', q(content, '.stp-page-head'))
  add('标题区/说明', q(head, 'p'), clean(q(head, 'p')?.textContent))
  fact('标题区/按钮', qa(head, '.actions button').map((b) => clean(b.textContent)).join('｜'))
  for (const b of qa(head, '.actions button')) button(`标题区/按钮[${clean(b.textContent)}]`, b)

  /* ---------- 状态条 ---------- */
  const line = block('状态条', q(content, '.status-line'))
  qa(line, ':scope > span').forEach((s, i) => {
    add(`状态条/第${i + 1}项`, s, clean(s.textContent))
    qa(s, 'b').forEach((b) => add(`状态条/第${i + 1}项/加粗`, b, clean(b.textContent)))
    add(`状态条/第${i + 1}项/小字`, q(s, '.muted.small'), clean(q(s, '.muted.small')?.textContent))
  })
  const dot = q(line, '.dot')
  add('状态条/圆点', dot)
  fact('状态条/圆点/颜色', dot ? (['ok', 'warn', 'err', 'info'].find((c) => dot.classList.contains(c)) ?? '灰') : '')
  add('状态条/匿名编号', q(line, '.anon-name'), clean(q(line, '.anon-name')?.textContent))
  icon('状态条/锁', q(line, '.el-icon'))

  /* ---------- 名录对谁可见 ---------- */
  const who = block('名录对谁可见', q(content, ':scope > .el-alert'))
  add('名录对谁可见/文字', q(who, '.el-alert__title'), clean(q(who, '.el-alert__title')?.textContent))
  qa(who, '.el-alert__title b').forEach((b, i) => add(`名录对谁可见/加粗${i + 1}`, b, clean(b.textContent)))
  icon('名录对谁可见/图标', q(who, '.el-alert__icon'))

  /* ---------- 上架方式 ---------- */
  const mode = block('上架方式', byTitle('上架方式'))
  cardTitle('上架方式', mode)
  add('上架方式/三种方式', q(mode, '.grid.c3'))
  add('上架方式/不上架和黑名单', q(mode, '.grid.c2'))
  fact('上架方式/选中的', qa(mode, '.option-card.on').map((c) => ownText(q(c, 'h4')!)).join('｜'))
  for (const card of qa(mode, '.option-card')) {
    const h4 = q(card, 'h4')
    const name = `上架方式/卡片[${h4 ? ownText(h4) : ''}]`
    add(name, card)
    fact(`${name}/选中`, String(card.classList.contains('on')))
    add(`${name}/图标框`, q(card, '.ic'))
    icon(`${name}/图标`, q(card, '.ic .el-icon'))
    add(`${name}/名称`, h4, h4 ? ownText(h4) : null)
    tags(name, h4)
    add(`${name}/二期`, q(h4, '.level-tag'), clean(q(h4, '.level-tag')?.textContent))
    add(`${name}/说明`, q(card, 'p'), clean(q(card, 'p')?.textContent))
    qa(card, 'li').forEach((li, i) => add(`${name}/要点${i + 1}`, li, clean(li.textContent)))
    const eg = q(card, '.eg')
    add(`${name}/名录中显示`, eg, q(eg, '.el-select') ? null : clean(eg?.textContent))
    add(`${name}/名录中显示/名称`, q(eg, ':scope > b, :scope > .anon-name'), clean(q(eg, ':scope > b, :scope > .anon-name')?.textContent))
    add(`${name}/白名单说明`, q(eg, '.mb8'), clean(q(eg, '.mb8')?.textContent))
    select(`${name}/白名单`, q(eg, '.el-select'))
    qa(eg, ':scope > .small').forEach((s) => add(`${name}/白名单提示`, s, clean(s.textContent)))
    fact(`${name}/白名单提示/有几条`, String(qa(eg, ':scope > .small').length))
    icon(`${name}/选中的勾`, q(card, ':scope > .check'))
  }
  const bar = q(mode, '.pick-bar')
  fact('上架方式/提示条/有没有', String(!!bar))
  add('上架方式/提示条', bar)
  icon('上架方式/提示条/图标', q(bar, ':scope > .el-icon'))
  add('上架方式/提示条/文字', q(bar, ':scope > span'), clean(q(bar, ':scope > span')?.textContent))
  for (const b of qa(bar, 'button')) button(`上架方式/提示条/按钮[${clean(b.textContent)}]`, b)

  /* ---------- 企业画像、名录预览 ---------- */
  const grid = q(content, ':scope > .grid.c-3-2')
  block('画像和预览', grid)
  const profile = block('企业画像', byTitle('企业画像自主申报'))
  cardTitle('企业画像', profile)
  fact('企业画像/按钮', qa(profile, '.card-title .right button').map((b) => clean(b.textContent)).join('｜'))
  for (const b of qa(profile, '.card-title .right button')) button(`企业画像/按钮[${clean(b.textContent)}]`, b)
  const dirty = q(profile, ':scope > .tip-box')
  fact('企业画像/尚未生效的提示/有没有', String(!!dirty))
  add('企业画像/尚未生效的提示', dirty, clean(dirty?.textContent))
  add('企业画像/表单', q(profile, '.el-form'))
  fact('企业画像/表单项', qa(profile, '.el-form-item__label').map((l) => clean(l.textContent)).join('｜'))
  for (const item of qa(profile, '.el-form-item')) {
    const label = clean(q(item, '.el-form-item__label')?.textContent)
    const name = `企业画像/${label}`
    add(name, item)
    add(`${name}/标签`, q(item, '.el-form-item__label'), label)
    add(`${name}/内容`, q(item, '.el-form-item__content'))
    const cascader = q(item, '.el-cascader')
    add(`${name}/选择框`, cascader, cascader ? `取值：${cascader.querySelector('input')?.value ?? ''}` : null)
    qa(item, '.el-form-item__content > .el-select').forEach((s) => select(`${name}/下拉`, s))
    const mainRow = q(item, '.el-form-item__content > .row')
    add(`${name}/主营一行`, mainRow)
    add(`${name}/主营一行/文字`, q(mainRow, ':scope > .small'), clean(q(mainRow, ':scope > .small')?.textContent))
    select(`${name}/主营一行/下拉`, q(mainRow, '.el-select'))
    const use = q(item, '.use-box')
    add(`${name}/用途框`, use)
    qa(use, ':scope > div').forEach((d, i) => {
      add(`${name}/用途框/第${i + 1}句`, d, clean(d.textContent))
      add(`${name}/用途框/第${i + 1}句/加粗`, q(d, 'b'), clean(q(d, 'b')?.textContent))
      add(`${name}/用途框/第${i + 1}句/链接`, q(d, 'a'), clean(q(d, 'a')?.textContent))
    })
    qa(item, '.el-form-item__content > .small.muted').forEach((s, i) => {
      add(`${name}/小字${i + 1}`, s, clean(s.textContent))
      add(`${name}/小字${i + 1}/链接`, q(s, 'a'), clean(q(s, 'a')?.textContent))
      add(`${name}/小字${i + 1}/示例标`, q(s, '.ex-tag'), clean(q(s, '.ex-tag')?.textContent))
    })
    const price = qa(item, '.el-form-item__content > .el-tag')
    if (label === '是否提供价格数据') fact(`${name}/取值`, price.length ? clean(price[0].textContent) : ownText(q(item, '.el-form-item__content')!) || clean(q(item, '.el-form-item__content > span:not(.small)')?.textContent))
    price.forEach((t) => add(`${name}/取值/标签`, t))
  }
  const both = qa(profile, '.el-form > .small.muted')
  both.forEach((s) => add('企业画像/两项都申报的说明', s, clean(s.textContent)))
  /* 链接去哪个页面取最后一段比（原型 upload-rules.html，工程 /downstream/upload-rules） */
  fact('企业画像/链接去向', qa(profile, 'a').map((a) => (a.getAttribute('href') ?? '').replace(/^.*\//, '').replace(/\.html$/, '')).join('｜'))

  const preview = block('名录预览', byTitle('厂家在名录中看到的你'))
  cardTitle('名录预览', preview)
  tags('名录预览/标题', q(preview, '.card-title .right'))
  const viewer = q(preview, '.viewer')
  fact('名录预览/查看身份/有没有', String(!!viewer))
  add('名录预览/查看身份', viewer, viewer ? ownText(viewer) : null)
  for (const rb of qa(viewer, '.el-radio-button')) {
    add(`名录预览/查看身份[${clean(rb.textContent)}]`, rb, clean(rb.textContent))
    fact(`名录预览/查看身份[${clean(rb.textContent)}]/选中`, String(rb.classList.contains('is-active')))
  }
  const hidden = q(preview, '.empty-block')
  fact('名录预览/看不到/有没有', String(!!hidden))
  add('名录预览/看不到', hidden, clean(hidden?.textContent))
  icon('名录预览/看不到/图标', q(hidden, '.big .el-icon'))
  const dir = q(preview, '.dir-card')
  fact('名录预览/名录卡片/有没有', String(!!dir))
  add('名录预览/名录卡片', dir)
  const nm = q(dir, '.nm')
  add('名录预览/名录卡片/名称一行', nm)
  add('名录预览/名录卡片/名称', q(nm, ':scope > span'), clean(q(nm, ':scope > span')?.textContent))
  fact('名录预览/名录卡片/名称/是匿名编号', String(!!q(nm, ':scope > .anon-name')))
  tags('名录预览/名录卡片/名称一行', nm)
  add('名录预览/名录卡片/标签一行', q(dir, '.tags'))
  tags('名录预览/名录卡片/标签一行', q(dir, '.tags'))
  add('名录预览/名录卡片/各项', q(dir, 'dl'))
  fact('名录预览/名录卡片/各项/有哪些', qa(dir, 'dt').map((d) => clean(d.textContent)).join('｜'))
  for (const dt of qa(dir, 'dt')) {
    const name = `名录预览/名录卡片[${clean(dt.textContent)}]`
    add(`${name}/名称`, dt, clean(dt.textContent))
    const dd = dt.nextElementSibling as HTMLElement | null
    add(`${name}/取值`, dd, clean(dd?.textContent))
    add(`${name}/取值/来源`, q(dd, '.src'), clean(q(dd, '.src')?.textContent))
  }
  const foot = q(dir, '.foot')
  add('名录预览/名录卡片/底部', foot)
  add('名录预览/名录卡片/底部/文字', q(foot, 'span'), clean(q(foot, 'span')?.textContent))
  button('名录预览/名录卡片/底部/加入购物清单', q(foot, 'button'))
  const cant = q(preview, '.tip-box.red')
  add('名录预览/看不到的', cant)
  add('名录预览/看不到的/标题', q(cant, ':scope > b'), clean(q(cant, ':scope > b')?.textContent))
  add('名录预览/看不到的/各项', q(cant, '.cant'))
  qa(cant, '.cant span').forEach((s) => {
    add(`名录预览/看不到的[${clean(s.textContent)}]`, s, clean(s.textContent))
    icon(`名录预览/看不到的[${clean(s.textContent)}]/图标`, q(s, '.el-icon'))
  })
  const tail = cant ? (cant.nextElementSibling as HTMLElement | null) : null
  add('名录预览/最下面一句', tail, clean(tail?.textContent))
  add('名录预览/最下面一句/链接', q(tail, 'a'), clean(q(tail, 'a')?.textContent))
  fact('名录预览/最下面一句/链接去向', (q(tail, 'a')?.getAttribute('href') ?? '').replace(/^.*\//, '').replace(/\.html$/, ''))

  /* ---------- 变更记录 ---------- */
  const changes = block('变更记录', byTitle('画像与上架方式变更记录'))
  cardTitle('变更记录', changes)
  add('变更记录/标题右边', q(changes, '.card-title .right'), clean(q(changes, '.card-title .right')?.textContent))
  const table = q(changes, '.el-table')
  add('变更记录/表格', table)
  qa(table, '.el-table__header th').forEach((th, i) => {
    const label = clean(th.textContent) || `第${i + 1}列`
    add(`变更记录/表头[${label}]`, th, clean(th.textContent))
    add(`变更记录/表头[${label}]/字`, q(th, '.cell'))
  })
  fact('变更记录/行数', String(qa(table, '.el-table__body tr.el-table__row').length))
  qa(table, '.el-table__body tr.el-table__row').forEach((tr, r) => {
    const name = `变更记录/第${r + 1}行`
    add(name, tr)
    qa(tr, 'td').forEach((td, i) => add(`${name}/第${i + 1}格`, td, clean(td.textContent)))
    add(`${name}/时间`, q(tr, 'td:nth-child(1) .num'), null, 'size')
    add(`${name}/类型`, q(tr, 'td:nth-child(2) .el-tag'), null, 'size')
  })

  return out
}

/** 现在开着的弹窗（确认切换上架方式、确认并重新上架） */
export function measureVisibilityDialog(): Measured[] {
  const PROPS = [
    'color', 'backgroundColor', 'fontFamily', 'fontSize', 'fontWeight', 'lineHeight', 'textAlign', 'textDecorationLine', 'whiteSpace',
    'paddingTop', 'paddingRight', 'paddingBottom', 'paddingLeft', 'marginTop', 'marginRight', 'marginBottom', 'marginLeft',
    'borderTopWidth', 'borderRightWidth', 'borderBottomWidth', 'borderLeftWidth', 'borderTopStyle', 'borderLeftStyle', 'borderTopColor', 'borderLeftColor',
    'borderTopLeftRadius', 'borderTopRightRadius', 'borderBottomRightRadius', 'borderBottomLeftRadius',
    'display', 'position', 'alignItems', 'justifyContent', 'gridTemplateColumns', 'columnGap', 'rowGap', 'opacity', 'boxShadow', 'cursor', 'boxSizing', 'verticalAlign',
  ] as const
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

  function add(key: string, el: Element | null | undefined, text: string | null = null): void {
    if (!el) return
    let k = key
    for (let i = 2; seen.has(k); i++) k = `${key}#${i}`
    seen.add(k)
    const r = el.getBoundingClientRect()
    const cs = getComputedStyle(el)
    const style: Record<string, string> = {}
    for (const p of PROPS) style[p] = cs[p]
    out.push({ key: k, text, rect: { x: round(r.x - base.x), y: round(r.y - base.y), w: round(r.width), h: round(r.height) }, style })
  }

  /* 弹窗自己：左右居中没有（相对于视口），离顶多远、多宽多高 */
  out.push({ key: '弹窗/水平居中', text: String(Math.abs(base.x + base.width / 2 - vw / 2) < 1), rect: { x: 0, y: round(base.y), w: round(base.width), h: round(base.height) }, style: {} })
  add('弹窗', dlg)
  add('弹窗/标题', q(dlg, '.el-dialog__title'), clean(q(dlg, '.el-dialog__title')?.textContent))
  fact('弹窗/有关闭按钮', String(!!q(dlg, '.el-dialog__headerbtn')))
  add('弹窗/关闭', q(dlg, '.el-dialog__headerbtn'))
  const body = q(dlg, '.el-dialog__body')
  add('弹窗/内容', body)

  /* 确认切换上架方式：属性表 */
  const desc = q(body, '.el-descriptions')
  add('属性表', desc)
  for (const label of qa(desc, '.el-descriptions__label')) {
    const name = clean(label.textContent)
    add(`属性[${name}]/名称`, label, name)
    const value = label.nextElementSibling as HTMLElement | null
    add(`属性[${name}]/取值`, value, clean(value?.textContent))
    add(`属性[${name}]/取值/加粗`, q(value, 'b'), clean(q(value, 'b')?.textContent))
  }

  /* 确认并重新上架：开头一句、修改前后的表 */
  const lead = q(body, ':scope > p')
  add('开头一句', lead, clean(lead?.textContent))
  const table = q(body, 'table.plain-table')
  add('修改表', table)
  qa(table, 'thead th').forEach((th) => add(`修改表/表头[${clean(th.textContent)}]`, th, clean(th.textContent)))
  fact('修改表/行数', String(qa(table, 'tbody tr').length))
  for (const tr of qa(table, 'tbody tr')) {
    const name = `修改表[${clean(q(tr, 'td')?.textContent)}]`
    add(name, tr)
    qa(tr, 'td').forEach((td, i) => add(`${name}/第${i + 1}格`, td, clean(td.textContent)))
    add(`${name}/修改后/加粗`, q(tr, 'td:nth-child(3) b'))
  }

  /* 提示框：按颜色对应（一个弹窗里一种颜色只有一个） */
  for (const tip of qa(body, ':scope > .tip-box')) {
    const color = ['orange', 'green', 'blue', 'red'].find((c) => tip.classList.contains(c)) ?? '灰'
    const name = `提示[${color}]`
    add(name, tip, clean(tip.textContent))
    add(`${name}/加粗`, q(tip, ':scope > b'), clean(q(tip, ':scope > b')?.textContent))
    qa(tip, ':scope > div').forEach((d, i) => add(`${name}/第${i + 1}条`, d, clean(d.textContent)))
    add(`${name}/链接`, q(tip, 'a'), clean(q(tip, 'a')?.textContent))
    if (q(tip, 'a')) fact(`${name}/链接去向`, (q(tip, 'a')!.getAttribute('href') ?? '').replace(/^.*\//, '').replace(/\.html$/, ''))
  }
  fact('提示/有哪几个', qa(body, ':scope > .tip-box').map((tip) => ['orange', 'green', 'blue', 'red'].find((c) => tip.classList.contains(c)) ?? '灰').join('｜'))
  /* 工程多出来的、说明“—”是什么的那一行（原型没有） */
  fact('对“—”的说明/有没有', String(!!q(body, ':scope > .small.muted')))

  const box = q(body, '.el-checkbox')
  add('勾选', box, clean(box?.textContent))
  fact('勾选/勾上', String(!!box?.classList.contains('is-checked')))
  add('勾选/方框', q(box, '.el-checkbox__inner'))
  add('勾选/文字', q(box, '.el-checkbox__label'))

  add('底栏', q(dlg, '.el-dialog__footer'))
  fact('底栏/按钮', qa(dlg, '.el-dialog__footer button').map((b) => clean(b.textContent)).join('｜'))
  for (const b of qa(dlg, '.el-dialog__footer button')) {
    add(`底栏/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
    fact(`底栏/按钮[${clean(b.textContent)}]/不可点`, String(b.hasAttribute('disabled')))
  }
  return out
}
