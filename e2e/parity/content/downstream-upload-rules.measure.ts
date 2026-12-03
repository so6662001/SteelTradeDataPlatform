/* “上传条件规则”页面内容的测量：原型的页面和工程的页面用同一个函数量（工程的页面是照原型的结构和类名做的），
 * 量出来的结果按元素的名字对应起来比。
 *
 * 每个元素量什么，按它是不是随数据变来定：
 * - 固定的文字（标题、表头、表单标签、说明、按钮）：文字、位置、尺寸、计算样式都比；
 * - 装数据的格子（条件的每一行、版本历史的每一行）：按行号对应，比每一格的文字、位置和尺寸；
 * - 图标：比画的是不是同一个图形。
 * 位置是相对于它所在区块左上角的（区块自己的位置相对于内容区），这样前面的区块高度不同，不会让后面的区块里每个元素都报一遍。
 *
 * 这两个函数会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */
import type { Measured } from '../measure'

/** 页面内容区的各个区块 */
export function measureRulesPage(): Measured[] {
  const PROPS = [
    'color', 'backgroundColor', 'fontFamily', 'fontSize', 'fontWeight', 'fontStyle', 'lineHeight', 'letterSpacing', 'textAlign', 'textDecorationLine', 'whiteSpace',
    'paddingTop', 'paddingRight', 'paddingBottom', 'paddingLeft', 'marginTop', 'marginRight', 'marginBottom', 'marginLeft',
    'borderTopWidth', 'borderRightWidth', 'borderBottomWidth', 'borderLeftWidth', 'borderTopStyle', 'borderRightStyle', 'borderBottomStyle', 'borderLeftStyle',
    'borderTopColor', 'borderRightColor', 'borderBottomColor', 'borderLeftColor', 'borderTopLeftRadius', 'borderTopRightRadius', 'borderBottomRightRadius', 'borderBottomLeftRadius',
    'display', 'position', 'flexDirection', 'flexWrap', 'alignItems', 'justifyContent', 'rowGap', 'columnGap', 'flexGrow', 'flexShrink', 'gridTemplateColumns',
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
  const disabled = (b: HTMLElement): boolean => b.hasAttribute('disabled') || b.classList.contains('is-disabled')
  const button = (key: string, b: HTMLElement | null): void => {
    if (!b) return
    add(key, b, clean(b.textContent))
    fact(`${key}/不可点`, String(disabled(b)))
    icon(`${key}/图标`, q(b, '.el-icon'))
  }
  const tipColor = (tip: HTMLElement | null): string => (tip ? (['orange', 'green', 'blue', 'red'].find((c) => tip.classList.contains(c)) ?? '灰') : '')
  /** 一段带加粗、带链接的说明：整段的文字，里面每个加粗、每个链接（原型是 a，工程是路由链接，画出来都是 a） */
  const prose = (key: string, el: HTMLElement | null): void => {
    if (!el) return
    add(key, el, clean(el.textContent))
    qa(el, 'b').forEach((b) => add(`${key}/加粗[${clean(b.textContent)}]`, b, clean(b.textContent)))
    qa(el, 'a').forEach((a) => add(`${key}/链接[${clean(a.textContent)}]`, a, clean(a.textContent)))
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

  const content = q(document, '.stp-content')
  if (!content) return out
  const byTitle = (title: string): HTMLElement | null => qa(content, '.card').find((c) => clean(q(c, '.card-title > span')?.textContent).startsWith(title)) ?? null

  /* ---------- 标题区 ---------- */
  const head = block('标题区', q(content, '.stp-page-head'))
  add('标题区/说明', q(head, 'p'), clean(q(head, 'p')?.textContent))
  for (const b of qa(head, '.actions button')) button(`标题区/按钮[${clean(b.textContent)}]`, b)

  /* ---------- 来源系统、当前生效版本、页签 ---------- */
  const pick = q(content, '.src-pick')
  const top = block('概览', pick ? (pick.closest('.card') as HTMLElement | null) : null)
  add('概览/来源系统一排', pick)
  fact('概览/来源系统个数', String(qa(pick, '.option-card').length))
  for (const c of qa(pick, '.option-card')) {
    const code = clean(q(c, '.code')?.textContent)
    const name = `概览/来源[${code}]`
    add(name, c)
    add(`${name}/名称`, q(c, 'b'), clean(q(c, 'b')?.textContent))
    add(`${name}/编码`, q(c, '.code'))
    add(`${name}/粒度`, q(c, ':scope > span'), clean(q(c, ':scope > span')?.textContent))
    fact(`${name}/选中`, String(c.classList.contains('on')))
    icon(`${name}/勾`, q(c, '.check'))
  }
  const ver = q(top, '.ver-box')
  add('概览/版本', ver)
  qa(ver, ':scope > div').forEach((d, i) => add(`概览/版本/第${i + 1}行`, d, clean(d.textContent)))
  add('概览/版本/版本号', q(ver, '.v'), clean(q(ver, '.v')?.textContent))
  const tabs = q(top, ':scope > .row.between')
  add('概览/页签一行', tabs)
  for (const rb of qa(tabs, '.el-radio-button')) {
    add(`概览/页签[${clean(rb.textContent)}]`, rb, clean(rb.textContent))
    add(`概览/页签[${clean(rb.textContent)}]/字`, q(rb, '.el-radio-button__inner'))
    fact(`概览/页签[${clean(rb.textContent)}]/选中`, String(rb.classList.contains('is-active')))
  }
  add('概览/页签说明', q(tabs, ':scope > span'), clean(q(tabs, ':scope > span')?.textContent))

  /* ---------- 覆盖声明的提醒（保存了上传量明显减少的规则以后才有） ---------- */
  const alert = q(content, ':scope > .el-alert')
  fact('覆盖声明提醒/有没有', String(!!alert))
  if (alert) {
    block('覆盖声明提醒', alert)
    prose('覆盖声明提醒/文字', q(alert, '.el-alert__title'))
    icon('覆盖声明提醒/图标', q(alert, '.el-alert__icon'))
  }

  /* ---------- 上传条件 ---------- */
  const grid = q(content, ':scope > .grid.c-2-1')
  block('条件和说明', grid)
  const rules = block('上传条件', q(grid, ':scope > .card'))
  cardTitle('上传条件', rules)
  for (const b of qa(rules, '.card-title .right button')) button(`上传条件/按钮[${clean(b.textContent)}]`, b)
  /* 条件上面的提示：有未保存的修改（原型和工程都有）；工程另有“待生效”“只读”的说明 */
  qa(rules, ':scope > .tip-box.mb12').forEach((tip, i) => {
    add(`上传条件/上方提示${i + 1}`, tip, clean(tip.textContent))
    fact(`上传条件/上方提示${i + 1}/颜色`, tipColor(tip))
    for (const b of qa(tip, 'button')) button(`上传条件/上方提示${i + 1}/按钮[${clean(b.textContent)}]`, b)
  })
  const rows = qa(rules, ':scope > .natural-rule')
  fact('上传条件/条数', String(rows.length))
  rows.forEach((row, i) => {
    const name = `上传条件/第${i + 1}条`
    add(name, row)
    fact(`${name}/新增`, String(row.classList.contains('added')))
    const body = q(row, '.body')
    add(`${name}/内容`, body, clean(body?.textContent))
    add(`${name}/开头`, q(body, '.pre'), clean(q(body, '.pre')?.textContent))
    qa(body, '.chip').forEach((c, j) => add(`${name}/方块${j + 1}`, c, clean(c.textContent)))
    qa(body, ':scope > span:not(.pre):not(.chip):not(.el-tag)').forEach((s, j) => add(`${name}/字${j + 1}`, s, clean(s.textContent)))
    add(`${name}/新增标记`, q(body, '.el-tag'), clean(q(body, '.el-tag')?.textContent))
    const tag = q(row, '.exec-tag')
    add(`${name}/执行位置`, tag, clean(tag?.textContent))
    icon(`${name}/执行位置/图标`, q(tag, '.el-icon'))
    const del = q(row, '.side button')
    add(`${name}/删除`, del)
    fact(`${name}/删除/不可点`, del ? String(disabled(del)) : '没有')
    icon(`${name}/删除/图标`, q(del, '.el-icon'))
  })
  const empty = q(rules, ':scope > .empty-block')
  add('上传条件/空', empty, clean(empty?.textContent))
  const execTip = q(rules, ':scope > .tip-box.mt12')
  prose('上传条件/执行位置说明', execTip)
  fact('上传条件/执行位置说明/颜色', tipColor(execTip))
  prose('上传条件/去别处设置', q(rules, ':scope > .small.muted.mt12'))

  /* ---------- 规则模式、双层执行 ---------- */
  const mode = block('规则模式', byTitle('规则模式'))
  cardTitle('规则模式', mode)
  add('规则模式/列表', q(mode, 'dl.kv'))
  for (const dt of qa(mode, 'dl.kv > dt')) {
    add(`规则模式[${clean(dt.textContent)}]/名称`, dt, clean(dt.textContent))
    prose(`规则模式[${clean(dt.textContent)}]/说明`, dt.nextElementSibling as HTMLElement | null)
  }
  const layers = block('双层执行', byTitle('双层执行'))
  cardTitle('双层执行', layers)
  add('双层执行/流程', q(layers, '.flow'))
  qa(layers, '.flow .node').forEach((n, i) => {
    add(`双层执行/第${i + 1}步`, n, clean(n.textContent))
    add(`双层执行/第${i + 1}步/名称`, q(n, 'b'), clean(q(n, 'b')?.textContent))
  })
  add('双层执行/箭头', q(layers, '.flow .arr'))
  icon('双层执行/箭头/图标', q(layers, '.flow .arr .el-icon'))
  prose('双层执行/说明', q(layers, '.tip-box'))
  const audit = q(layers, ':scope > .small.muted')
  add('双层执行/审计', audit, clean(audit?.textContent))
  icon('双层执行/审计/锁', q(audit, '.el-icon'))

  /* ---------- 规则模板 ---------- */
  const tpl = block('规则模板', q(content, '#tpl-card'))
  cardTitle('规则模板', tpl)
  add('规则模板/一排', q(tpl, '.tpl'))
  fact('规则模板/个数', String(qa(tpl, '.tpl .option-card').length))
  for (const c of qa(tpl, '.tpl .option-card')) {
    const name = `规则模板[${clean(q(c, 'h4')?.textContent)}]`
    add(name, c)
    add(`${name}/名称`, q(c, 'h4'), clean(q(c, 'h4')?.textContent))
    add(`${name}/说明`, q(c, 'p'), clean(q(c, 'p')?.textContent))
    button(`${name}/套用`, q(c, 'button'))
  }

  /* ---------- 版本历史 ---------- */
  const history = block('版本历史', byTitle('版本历史'))
  cardTitle('版本历史', history)
  const table = q(history, '.el-table')
  add('版本历史/表格', table)
  qa(table, '.el-table__header th').forEach((th, i) => {
    const label = clean(th.textContent) || `第${i + 1}列`
    add(`版本历史/表头[${label}]`, th, clean(th.textContent))
    add(`版本历史/表头[${label}]/字`, q(th, '.cell'))
  })
  const trs = qa(table, '.el-table__body tr.el-table__row')
  fact('版本历史/行数', String(trs.length))
  trs.forEach((tr, r) => {
    const name = `版本历史/第${r + 1}行`
    add(name, tr)
    qa(tr, 'td').forEach((td, i) => add(`${name}/第${i + 1}格`, td, clean(td.textContent)))
    add(`${name}/版本号`, q(tr, 'td:nth-child(1) b'), null, 'size')
    add(`${name}/角色`, q(tr, 'td:nth-child(2) .muted'), null, 'size')
    const tag = q(tr, 'td:nth-child(6) .el-tag')
    add(`${name}/状态`, tag, clean(tag?.textContent), 'size')
    const op = q(tr, 'td:nth-child(7) button')
    add(`${name}/操作`, op, clean(op?.textContent), 'size')
    fact(`${name}/操作/不可点`, op ? String(disabled(op)) : '没有按钮')
  })
  return out
}

/** 现在开着的弹窗（添加条件、试算预览与保存的三步） */
export function measureRulesDialog(): Measured[] {
  const PROPS = [
    'color', 'backgroundColor', 'fontFamily', 'fontSize', 'fontWeight', 'lineHeight', 'textAlign', 'whiteSpace',
    'paddingTop', 'paddingRight', 'paddingBottom', 'paddingLeft', 'marginTop', 'marginRight', 'marginBottom', 'marginLeft',
    'borderTopWidth', 'borderRightWidth', 'borderBottomWidth', 'borderLeftWidth', 'borderTopStyle', 'borderLeftStyle', 'borderTopColor', 'borderLeftColor',
    'borderTopLeftRadius', 'borderTopRightRadius', 'borderBottomRightRadius', 'borderBottomLeftRadius',
    'display', 'position', 'flexDirection', 'alignItems', 'justifyContent', 'gridTemplateColumns', 'columnGap', 'rowGap', 'opacity', 'boxShadow', 'cursor', 'boxSizing', 'verticalAlign',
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
  const tipColor = (tip: HTMLElement): string => ['orange', 'green', 'blue', 'red'].find((c) => tip.classList.contains(c)) ?? '灰'

  /* 弹窗自己：左右居中没有（相对于视口），离顶多远、多宽多高 */
  out.push({ key: '弹窗/水平居中', text: String(Math.abs(base.x + base.width / 2 - vw / 2) < 1), rect: { x: 0, y: round(base.y), w: round(base.width), h: round(base.height) }, style: {} })
  add('弹窗', dlg)
  add('弹窗/标题', q(dlg, '.el-dialog__title'), clean(q(dlg, '.el-dialog__title')?.textContent))
  fact('弹窗/有关闭按钮', String(!!q(dlg, '.el-dialog__headerbtn')))
  add('弹窗/关闭', q(dlg, '.el-dialog__headerbtn'))
  const body = q(dlg, '.el-dialog__body')
  add('弹窗/内容', body)

  /* 试算窗口上面的三步 */
  const steps = q(dlg, '.el-steps')
  add('步骤', steps)
  qa(steps, '.el-step').forEach((s, i) => {
    add(`步骤/第${i + 1}步`, s, clean(q(s, '.el-step__title')?.textContent))
    fact(`步骤/第${i + 1}步/状态`, ['is-process', 'is-finish', 'is-success', 'is-wait'].find((c) => q(s, '.el-step__title')?.classList.contains(c)) ?? '')
  })

  for (const item of qa(dlg, '.el-form-item')) {
    const label = clean(q(item, '.el-form-item__label')?.textContent)
    const name = `表单[${label}]`
    add(name, item)
    add(`${name}/标签`, q(item, '.el-form-item__label'), label)
    add(`${name}/内容`, q(item, '.el-form-item__content'))
    qa(item, '.el-radio-button').forEach((rb) => {
      add(`${name}/选项[${clean(rb.textContent)}]`, rb, clean(rb.textContent))
      fact(`${name}/选项[${clean(rb.textContent)}]/选中`, String(rb.classList.contains('is-active')))
      fact(`${name}/选项[${clean(rb.textContent)}]/不可选`, String(rb.classList.contains('is-disabled')))
    })
    qa(item, '.el-select').forEach((s, i) => {
      add(`${name}/下拉${i + 1}`, s, clean(q(s, '.el-select__placeholder')?.textContent))
      qa(s, '.el-tag').forEach((tag) => add(`${name}/下拉${i + 1}/已选[${clean(tag.textContent)}]`, tag, clean(tag.textContent)))
    })
    qa(item, '.el-input, .el-textarea').forEach((box, i) => {
      const input = box.querySelector<HTMLInputElement | HTMLTextAreaElement>('input, textarea')
      add(`${name}/输入框${i + 1}`, box, input ? `提示语：${input.getAttribute('placeholder') ?? ''}；取值：${input.value}；不可改：${input.disabled}` : '')
      add(`${name}/输入框${i + 1}/字数`, q(box, '.el-input__count'), clean(q(box, '.el-input__count')?.textContent))
    })
    qa(item, '.el-radio').forEach((radio) => {
      const text = clean(radio.textContent)
      add(`${name}/单选[${text}]`, radio, text)
      fact(`${name}/单选[${text}]/选中`, String(radio.classList.contains('is-checked')))
    })
    qa(item, '.el-form-item__content > span').forEach((s, i) => add(`${name}/字${i + 1}`, s, clean(s.textContent)))
    qa(item, '.el-form-item__content > .small.muted').forEach((s, i) => add(`${name}/小字${i + 1}`, s, clean(s.textContent)))
  }

  /* 添加条件：自然语言预览 */
  const preview = q(dlg, '.preview-line')
  add('预览', preview, clean(preview?.textContent))
  add('预览/开头', q(preview, 'b'), clean(q(preview, 'b')?.textContent))

  /* 说明、提示：按在窗口里出现的先后 */
  qa(body, ':scope > .small.muted').forEach((s, i) => {
    add(`小字${i + 1}`, s, clean(s.textContent))
    const link = q(s, 'a, [data-role="file-trial"]')
    add(`小字${i + 1}/入口`, link, clean(link?.textContent), 'size')
    if (link) fact(`小字${i + 1}/入口/能点`, String(link.tagName === 'A'))
  })
  qa(body, ':scope > .tip-box').forEach((tip, i) => {
    add(`提示${i + 1}`, tip, clean(tip.textContent))
    fact(`提示${i + 1}/颜色`, tipColor(tip))
    qa(tip, 'b').forEach((b, j) => add(`提示${i + 1}/加粗${j + 1}`, b, clean(b.textContent)))
    qa(tip, 'a').forEach((a) => add(`提示${i + 1}/链接[${clean(a.textContent)}]`, a, clean(a.textContent)))
    add(`提示${i + 1}/估算标记`, q(tip, '.ex-tag'), clean(q(tip, '.ex-tag')?.textContent))
  })

  /* 试算：三个指标、一句话、钢材和非钢材的明细 */
  const stats = qa(body, ':scope > .grid > .stat')
  fact('指标/个数', String(stats.length))
  stats.forEach((s, i) => {
    add(`指标${i + 1}`, s)
    add(`指标${i + 1}/名称`, q(s, '.label'), clean(q(s, '.label')?.textContent))
    add(`指标${i + 1}/数`, q(s, '.big-num'), clean(q(s, '.big-num')?.textContent))
  })
  const sentence = q(body, ':scope > p')
  add('一句话', sentence, clean(sentence?.textContent))
  qa(sentence, '.unit-pill').forEach((p) => add(`一句话/单位[${clean(p.textContent)}]`, p, clean(p.textContent)))
  qa(body, ':scope > table.plain-table').forEach((t, n) => {
    const name = `明细表${n + 1}`
    add(name, t)
    qa(t, 'thead th').forEach((th, i) => add(`${name}/表头${i + 1}`, th, clean(th.textContent)))
    qa(t, 'tbody tr').forEach((tr, r) => {
      add(`${name}/第${r + 1}行`, tr)
      qa(tr, 'td').forEach((td, i) => add(`${name}/第${r + 1}行/第${i + 1}格`, td, clean(td.textContent)))
    })
  })

  /* 生成新版本以后的结果 */
  const result = q(dlg, '.el-result')
  add('结果', result)
  add('结果/标题', q(result, '.el-result__title'), clean(q(result, '.el-result__title')?.textContent))
  add('结果/说明', q(result, '.el-result__subtitle'), clean(q(result, '.el-result__subtitle')?.textContent))
  const done = q(result, '.el-result__extra button')
  add('结果/按钮', done, clean(done?.textContent))

  fact('底栏/有没有', String(!!q(dlg, '.el-dialog__footer')))
  add('底栏', q(dlg, '.el-dialog__footer'))
  for (const b of qa(dlg, '.el-dialog__footer button')) {
    add(`底栏/按钮[${clean(b.textContent)}]`, b, clean(b.textContent))
    fact(`底栏/按钮[${clean(b.textContent)}]/不可点`, String(b.hasAttribute('disabled')))
  }
  return out
}
