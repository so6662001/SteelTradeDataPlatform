/* “ERP 接口接入”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。
 *
 * 每个元素量什么，按它是不是随数据变来定：
 * - 固定的文字（标题、表头、表单标签、说明、按钮）：文字、位置、尺寸、计算样式都比；
 * - 装数据的格子（表格的行）：按应用名称、按行号对应，比每一格的文字和尺寸；
 * - 图标：比画的是不是同一个图形。
 * 位置是相对于它所在区块左上角的（区块自己的位置相对于内容区），这样前面的区块高度不同，不会让后面的区块里每个元素都报一遍。
 *
 * 完整的密钥（“请保存密钥”窗口里那一串）不量文字：两边都是现生成的，量了也对不上，也不该进比对结果。
 *
 * 这两个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */
import type { Measured } from '../measure'

/** 页面内容区的各个区块 */
export function measureAccessPage(): Measured[] {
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
  /** 一张表的表头：逐格比文字、位置、样式 */
  function tableHead(name: string, root: HTMLElement | null): HTMLElement | null {
    const tb = q(root, '.el-table')
    if (!tb) return null
    add(`${name}/表格`, tb)
    qa(tb, '.el-table__header th').forEach((th, i) => {
      const label = clean(th.textContent) || `第${i + 1}列`
      add(`${name}/表头[${label}]`, th, clean(th.textContent))
      add(`${name}/表头[${label}]/字`, q(th, '.cell'))
    })
    return tb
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
  const byTitle = (title: string): HTMLElement | null => qa(content, '.card').find((c) => clean(q(c, '.card-title > span')?.textContent).startsWith(title)) ?? null

  /* ---------- 标题区 ---------- */
  const head = block('标题区', q(content, '.stp-page-head'))
  add('标题区/说明', q(head, 'p'), clean(q(head, 'p')?.textContent))
  for (const b of qa(head, '.actions button')) button(`标题区/按钮[${clean(b.textContent)}]`, b)

  /* ---------- 环境条 ---------- */
  const envBar = q(content, '.env-bar')
  const env = block('环境条', envBar ? (envBar.closest('.card') as HTMLElement | null) : null)
  add('环境条/一行', envBar)
  for (const rb of qa(envBar, '.el-radio-button')) {
    add(`环境条/环境[${clean(rb.textContent)}]`, rb, clean(rb.textContent))
    add(`环境条/环境[${clean(rb.textContent)}]/字`, q(rb, '.el-radio-button__inner'))
    fact(`环境条/环境[${clean(rb.textContent)}]/选中`, String(rb.classList.contains('is-active')))
  }
  const addr = q(envBar, '.addr')
  add('环境条/接口地址', addr, addr ? ownText(addr) : null)
  add('环境条/接口地址/地址', q(addr, '.code'), clean(q(addr, '.code')?.textContent))
  button('环境条/复制', q(envBar, 'button'))
  const proto = q(envBar, ':scope > .muted')
  add('环境条/协议和版本', proto, clean(proto?.textContent))
  const envTip = q(env, '.tip-box')
  add('环境条/说明', envTip, clean(envTip?.textContent))
  qa(envTip, 'b').forEach((b) => add(`环境条/说明/加粗[${clean(b.textContent)}]`, b, clean(b.textContent)))

  /* ---------- 非钢材接入引导（只经营非钢材的企业才有） ---------- */
  fact('非钢材接入引导/有没有', String(!!byTitle('非钢材接入引导')))

  /* ---------- 应用管理 ---------- */
  const apps = block('应用管理', byTitle('应用管理'))
  cardTitle('应用管理', apps)
  button('应用管理/创建应用', q(apps, '.card-title .right button'))
  const appTable = tableHead('应用管理', apps)
  icon('应用管理/表头[密钥]/提示图标', q(appTable, '.el-table__header th .el-icon'), 'size')
  fact('应用管理/行数', String(qa(appTable, '.el-table__body tr.el-table__row').length))
  /* 每个应用一行：按应用名称对应 */
  for (const tr of qa(appTable, '.el-table__body tr.el-table__row')) {
    const name = `应用管理/行[${clean(q(tr, 'td b')?.textContent)}]`
    add(name, tr)
    qa(tr, 'td').forEach((td, i) => add(`${name}/第${i + 1}格`, td, clean(td.textContent)))
    add(`${name}/名称`, q(tr, 'td b'), null, 'size')
    add(`${name}/来源系统`, q(tr, 'td .small.muted'), null, 'size')
    add(`${name}/来源系统/编码`, q(tr, 'td .small.muted .code'), null, 'size')
    add(`${name}/应用标识`, q(tr, 'td:nth-child(2) .mono'), null, 'size')
    add(`${name}/密钥掩码`, q(tr, 'td:nth-child(3) .mono'), null, 'size')
    add(`${name}/到期`, q(tr, 'td:nth-child(3) .small.muted'), null, 'size')
    add(`${name}/新旧并行`, q(tr, 'td:nth-child(3) .el-tag'), null, 'size')
    add(`${name}/状态`, q(tr, 'td:nth-child(4) .el-tag'), null, 'size')
    add(`${name}/白名单圆点`, q(tr, 'td:nth-child(5) .dot'), null, 'size')
    add(`${name}/最近调用`, q(tr, 'td:nth-child(7) .num'), null, 'size')
    for (const b of qa(tr, 'button')) {
      add(`${name}/按钮[${clean(b.textContent)}]`, b, clean(b.textContent), 'size')
      fact(`${name}/按钮[${clean(b.textContent)}]/不可点`, String(b.hasAttribute('disabled') || b.classList.contains('is-disabled')))
    }
  }
  const appFoot = q(apps, '.tbl-foot')
  add('应用管理/表下说明', appFoot)
  qa(appFoot, ':scope > span').forEach((s, i) => add(`应用管理/表下说明[${i + 1}]`, s, clean(s.textContent)))
  icon('应用管理/表下说明/锁', q(appFoot, '.el-icon'))
  add('应用管理/表下说明/加粗', q(appFoot, 'b'), clean(q(appFoot, 'b')?.textContent))

  /* ---------- 联调状态清单、接口文档中心、接入约定速查 ---------- */
  const grid = q(content, ':scope > .grid.c-2-1')
  block('联调和速查', grid)
  const check = block('联调状态清单', byTitle('联调状态清单'))
  cardTitle('联调状态清单', check)
  const passed = q(check, '.card-title .right')
  add('联调状态清单/已通过', passed, clean(passed?.textContent))
  const checkTable = tableHead('联调状态清单', check)
  qa(checkTable, '.el-table__body tr.el-table__row').forEach((tr, r) => {
    add(`联调状态清单/第${r + 1}行`, tr)
    qa(tr, 'td').forEach((td, i) => add(`联调状态清单/第${r + 1}行/第${i + 1}格`, td, clean(td.textContent)))
    add(`联调状态清单/第${r + 1}行/接口`, q(tr, 'td:nth-child(2) .mono'), null, 'size')
  })
  const checkTip = q(check, '.tip-box')
  add('联调状态清单/说明', checkTip, clean(checkTip?.textContent))
  fact('联调状态清单/说明/颜色', checkTip ? (['orange', 'green', 'blue', 'red'].find((c) => checkTip.classList.contains(c)) ?? '灰') : '')

  const docCard = q(grid, '.doc-card')
  const docs = block('接口文档中心', docCard ? (docCard.closest('.card') as HTMLElement | null) : null)
  add('接口文档中心/排版', docCard)
  add('接口文档中心/图标框', q(docCard, '.ic'))
  icon('接口文档中心/图标', q(docCard, '.ic .el-icon'))
  add('接口文档中心/标题', q(docs, '.card-title > span'), clean(q(docs, '.card-title > span')?.textContent))
  const docDesc = q(docCard, ':scope > div:last-child > .small.muted')
  add('接口文档中心/说明', docDesc, clean(docDesc?.textContent))
  button('接口文档中心/打开接口文档', q(docCard, 'button'))
  const updated = q(docCard, '.row > .small.muted')
  add('接口文档中心/最近更新', updated, clean(updated?.textContent))

  const ref = block('接入约定速查', byTitle('接入约定速查'))
  cardTitle('接入约定速查', ref)
  add('接入约定速查/列表', q(ref, 'dl.kv'))
  for (const dt of qa(ref, 'dl.kv > dt')) {
    const name = clean(dt.textContent)
    add(`接入约定速查[${name}]/名称`, dt, name)
    const dd = dt.nextElementSibling
    add(`接入约定速查[${name}]/内容`, dd, clean(dd?.textContent))
    add(`接入约定速查[${name}]/内容/代码`, q(dd as HTMLElement | null, '.code'), clean(q(dd as HTMLElement | null, '.code')?.textContent))
    add(`接入约定速查[${name}]/内容/加粗`, q(dd as HTMLElement | null, 'b'), clean(q(dd as HTMLElement | null, 'b')?.textContent))
  }
  /* “去申报”：能进那一页的人是链接。去哪个页面取最后一段比（原型 mill-relations.html，工程 /downstream/mill-relations） */
  const declare = q(ref, 'dl.kv a')
  add('接入约定速查/去申报', declare, clean(declare?.textContent))
  fact('接入约定速查/去申报/去向', (declare?.getAttribute('href') ?? '').replace(/^.*\//, '').replace(/\.html$/, ''))

  /* ---------- 在线调试、签名校验工具（现在开着的那一页） ---------- */
  const debug = block('调试和签名', q(content, '#debug-card'))
  for (const tab of qa(debug, '.el-tabs__item')) {
    add(`调试和签名/页签[${clean(tab.textContent)}]`, tab, clean(tab.textContent))
    fact(`调试和签名/页签[${clean(tab.textContent)}]/选中`, String(tab.classList.contains('is-active')))
  }
  const pane = qa(debug, '.el-tab-pane').find((p) => getComputedStyle(p).display !== 'none') ?? null
  const paneName = clean(q(debug, '.el-tabs__item.is-active')?.textContent)
  add(`${paneName}/两栏`, q(pane, '.grid.c2'))
  for (const item of qa(pane, '.el-form-item')) {
    const label = clean(q(item, '.el-form-item__label')?.textContent) || '（没有标签）'
    const name = `${paneName}/表单[${label}]`
    add(name, item)
    add(`${name}/标签`, q(item, '.el-form-item__label'), clean(q(item, '.el-form-item__label')?.textContent))
    add(`${name}/内容`, q(item, '.el-form-item__content'))
    qa(item, '.el-select').forEach((s) => add(`${name}/下拉`, s, clean(q(s, '.el-select__placeholder')?.textContent)))
    qa(item, '.el-input, .el-textarea').forEach((box) => {
      const input = box.querySelector<HTMLInputElement | HTMLTextAreaElement>('input, textarea')
      /* 签名校验工具里填的密钥不记进比对结果，只记填了没有 */
      const value = input && label === '密钥' ? (input.value ? '（填了）' : '') : (input?.value ?? '')
      add(`${name}/输入框`, box, input ? `提示语：${input.getAttribute('placeholder') ?? ''}；取值：${value}；不可改：${input.disabled}` : '')
    })
    qa(item, '.el-radio-button').forEach((rb) => {
      add(`${name}/选项[${clean(rb.textContent)}]`, rb, clean(rb.textContent))
      fact(`${name}/选项[${clean(rb.textContent)}]/选中`, String(rb.classList.contains('is-active')))
    })
    const note = q(item, '.el-form-item__content > .small.muted')
    add(`${name}/小字`, note, clean(note?.textContent))
    for (const b of qa(item, 'button')) button(`${name}/按钮[${clean(b.textContent)}]`, b)
  }
  const hdr = q(pane, '.hdr-table')
  add(`${paneName}/请求头表`, hdr)
  qa(hdr, 'tr').forEach((tr) => {
    const th = q(tr, 'th')
    const name = `${paneName}/请求头[${clean(th?.textContent)}]`
    add(`${name}/名称`, th, clean(th?.textContent))
    add(`${name}/取值`, q(tr, 'td'), clean(q(tr, 'td')?.textContent))
  })
  const left = q(pane, '.grid.c2 > :first-child')
  const right = q(pane, '.grid.c2 > :last-child')
  qa(left, ':scope > .small.muted').forEach((s, i) => add(`${paneName}/左栏小字${i + 1}`, s, clean(s.textContent)))
  qa(left, ':scope > .tip-box').forEach((s, i) => add(`${paneName}/左栏提示${i + 1}`, s, clean(s.textContent)))
  const bodyBox = q(left, ':scope > .el-textarea')
  const bodyInput = bodyBox ? bodyBox.querySelector<HTMLTextAreaElement>('textarea') : null
  add(`${paneName}/请求报文`, bodyBox, bodyInput ? `取值：${bodyInput.value}；不可改：${bodyInput.disabled}` : null)
  const actions = q(left, ':scope > .row')
  add(`${paneName}/按钮行`, actions)
  for (const b of qa(actions, 'button')) button(`${paneName}/按钮[${clean(b.textContent)}]`, b)
  add(`${paneName}/按钮行/小字`, q(actions, '.small.muted'), clean(q(actions, '.small.muted')?.textContent))
  const respHead = q(right, '.resp-head')
  add(`${paneName}/返回结果/标题栏`, respHead)
  add(`${paneName}/返回结果/标题`, q(respHead, 'b'), clean(q(respHead, 'b')?.textContent))
  const emptyResp = q(right, '.empty-block')
  add(`${paneName}/返回结果/空`, emptyResp, clean(emptyResp?.textContent))
  icon(`${paneName}/返回结果/空/图标`, q(emptyResp, '.big .el-icon'))
  qa(right, ':scope > .small.muted').forEach((s, i) => add(`${paneName}/右栏小字${i + 1}`, s, clean(s.textContent)))
  qa(right, ':scope > pre.codeblock').forEach((s, i) => add(`${paneName}/右栏代码${i + 1}`, s, s.textContent ?? ''))
  qa(right, ':scope > .tip-box').forEach((s, i) => add(`${paneName}/右栏提示${i + 1}`, s, clean(s.textContent)))

  /* ---------- 接口调用日志 ---------- */
  const logs = block('调用日志', byTitle('接口调用日志'))
  cardTitle('调用日志', logs)
  qa(logs, '.card-title .right .el-select').forEach((s, i) => add(`调用日志/筛选${i + 1}`, s, clean(q(s, '.el-select__placeholder')?.textContent)))
  button('调用日志/刷新', q(logs, '.card-title .right button'))
  const logTable = tableHead('调用日志', logs)
  fact('调用日志/行数', String(qa(logTable, '.el-table__body tr.el-table__row').length))
  qa(logTable, '.el-table__body tr.el-table__row').forEach((tr, r) => {
    add(`调用日志/第${r + 1}行`, tr)
    qa(tr, 'td').forEach((td, i) => add(`调用日志/第${r + 1}行/第${i + 1}格`, td, clean(td.textContent)))
    add(`调用日志/第${r + 1}行/来源系统`, q(tr, 'td:nth-child(2) .code'), null, 'size')
    add(`调用日志/第${r + 1}行/接口`, q(tr, 'td:nth-child(3) .mono'), null, 'size')
    const batch = q(tr, 'td:nth-child(4) .cell > *')
    add(`调用日志/第${r + 1}行/批次号`, batch, null, 'size')
    fact(`调用日志/第${r + 1}行/批次号/能点开`, String(!!batch && batch.tagName === 'A'))
    add(`调用日志/第${r + 1}行/结果圆点`, q(tr, 'td:nth-child(6) .dot'), null, 'size')
    qa(tr, 'td:nth-child(7) .el-tag').forEach((tag) => add(`调用日志/第${r + 1}行/提示[${clean(tag.textContent)}]`, tag, clean(tag.textContent), 'size'))
  })
  const logFoot = q(logs, '.tbl-foot')
  add('调用日志/表下说明', logFoot)
  qa(logFoot, ':scope > span').forEach((s, i) => add(`调用日志/表下说明[${i + 1}]`, s, clean(s.textContent)))

  return out
}

/** 现在开着的弹窗（创建应用、轮换密钥、请保存密钥、IP 白名单） */
export function measureAccessDialog(): Measured[] {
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
  fact('弹窗/有关闭按钮', String(!!q(dlg, '.el-dialog__headerbtn')))
  add('弹窗/关闭', q(dlg, '.el-dialog__headerbtn'))
  add('弹窗/内容', q(dlg, '.el-dialog__body'))

  for (const item of qa(dlg, '.el-form-item')) {
    const label = clean(q(item, '.el-form-item__label')?.textContent)
    const name = `表单[${label}]`
    add(name, item)
    add(`${name}/标签`, q(item, '.el-form-item__label'), label)
    add(`${name}/内容`, q(item, '.el-form-item__content'))
    qa(item, '.el-select').forEach((s) => add(`${name}/下拉`, s, clean(q(s, '.el-select__placeholder')?.textContent)))
    qa(item, '.el-input').forEach((box, i) => {
      const input = box.querySelector<HTMLInputElement>('input')
      add(`${name}/输入框${i + 1}`, box, input ? `提示语：${input.getAttribute('placeholder') ?? ''}；取值：${input.value}；不可改：${input.disabled}` : '')
      add(`${name}/输入框${i + 1}/字数`, q(box, '.el-input__count'), clean(q(box, '.el-input__count')?.textContent))
    })
    qa(item, '.el-tag').forEach((tag) => add(`${name}/标签项[${clean(tag.textContent)}]`, tag, clean(tag.textContent)))
    qa(item, '.el-radio').forEach((radio) => {
      add(`${name}/单选[${clean(radio.textContent)}]`, radio, clean(radio.textContent))
      fact(`${name}/单选[${clean(radio.textContent)}]/选中`, String(radio.classList.contains('is-checked')))
    })
    const note = q(item, '.el-form-item__content > .small.muted')
    add(`${name}/小字`, note, clean(note?.textContent))
  }

  /* 轮换密钥：属性表 */
  const desc = q(dlg, '.el-descriptions')
  add('属性表', desc)
  for (const label of qa(desc, '.el-descriptions__label')) {
    const name = clean(label.textContent)
    add(`属性[${name}]/名称`, label, name)
    const value = label.nextElementSibling as HTMLElement | null
    add(`属性[${name}]/取值`, value, q(value, '.el-select') ? clean(q(value, '.el-select__placeholder')?.textContent) + ' ' + clean(q(value, '.small.muted')?.textContent) : clean(value?.textContent))
    add(`属性[${name}]/取值/下拉`, q(value, '.el-select'))
    add(`属性[${name}]/取值/小字`, q(value, '.small.muted'), clean(q(value, '.small.muted')?.textContent))
  }

  /* 请保存密钥：提醒条、应用和应用标识、密钥框、勾选 */
  const alert = q(dlg, '.el-alert')
  add('提醒条', alert, clean(q(alert, '.el-alert__title')?.textContent))
  const kv = q(dlg, 'dl.kv')
  add('应用信息', kv)
  for (const dt of qa(kv, ':scope > dt')) {
    add(`应用信息[${clean(dt.textContent)}]/名称`, dt, clean(dt.textContent))
    /* 应用标识是数据（工程轮换的是同一个应用，文字照样比；创建出来的两边不同，在已知差异里说明） */
    add(`应用信息[${clean(dt.textContent)}]/取值`, dt.nextElementSibling, clean(dt.nextElementSibling?.textContent))
  }
  const secretBox = q(dlg, '.secret-box')
  add('密钥框', secretBox)
  /* 完整的密钥不量文字，只量它占多大、什么样子 */
  add('密钥框/密钥', q(secretBox, '.mono'), null)
  fact('密钥框/密钥/长度', String(clean(q(secretBox, '.mono')?.textContent).length))
  const copy = q(secretBox, 'button')
  add('密钥框/复制', copy, clean(copy?.textContent))
  const saved = q(dlg, '.el-dialog__body .el-checkbox')
  add('已保存勾选', saved, clean(saved?.textContent))
  fact('已保存勾选/勾上', String(!!saved?.classList.contains('is-checked')))

  /* IP 白名单：应用和开关、说明、条目、添加 */
  const between = q(dlg, '.el-dialog__body .row.between')
  add('应用和开关', between)
  add('应用和开关/应用', q(between, ':scope > span'), clean(q(between, ':scope > span')?.textContent))
  const sw = q(between, '.el-switch')
  add('应用和开关/开关', sw, clean(sw?.textContent))
  fact('应用和开关/开关/打开', String(!!sw?.classList.contains('is-checked')))
  qa(dlg, '.el-dialog__body > .small.muted').forEach((s, i) => add(`说明${i + 1}`, s, clean(s.textContent)))
  const ipList = q(dlg, '.ip-list')
  add('白名单条目', ipList)
  qa(ipList, '.el-tag').forEach((tag) => add(`白名单条目[${clean(tag.textContent)}]`, tag, clean(tag.textContent)))
  const addRow = ipList ? (ipList.nextElementSibling as HTMLElement | null) : null
  if (addRow && addRow.classList.contains('row')) {
    add('添加一行', addRow)
    const input = addRow.querySelector<HTMLInputElement>('input')
    add('添加一行/输入框', q(addRow, '.el-input'), input ? `提示语：${input.getAttribute('placeholder') ?? ''}；取值：${input.value}；不可改：${input.disabled}` : '')
    const b = q(addRow, 'button')
    add('添加一行/添加', b, clean(b?.textContent))
    fact('添加一行/添加/不可点', String(!!b?.hasAttribute('disabled')))
  }

  qa(dlg, '.tip-box').forEach((tip, i) => {
    add(`提示${i + 1}`, tip, clean(tip.textContent))
    qa(tip, 'b').forEach((b) => add(`提示${i + 1}/加粗[${clean(b.textContent)}]`, b, clean(b.textContent)))
  })

  add('底栏', q(dlg, '.el-dialog__footer'))
  for (const b of qa(dlg, '.el-dialog__footer button')) {
    add(`底栏/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
    fact(`底栏/按钮[${clean(b.textContent)}]/不可点`, String(b.hasAttribute('disabled')))
  }
  return out
}
