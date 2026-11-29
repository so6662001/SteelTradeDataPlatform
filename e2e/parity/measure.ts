/* 在页面里量外壳：每个要比的元素取位置、尺寸、文字和一组计算样式。
 * 原型和工程用同一个函数量（两边的类名相同：工程的外壳是照原型的结构搬的），量出来的结果按元素的名字对应起来比。
 * measureShell 会被原样送进浏览器执行，里面不能引用这个文件里别的东西。 */

export interface Measured {
  /** 元素的名字，两边用它对应。例如 侧栏/菜单项[聚合看板]/图标 */
  key: string
  /** 文字内容（只对文字类的元素取；图标取的是图形内容的摘要） */
  text: string | null
  rect: { x: number; y: number; w: number; h: number }
  style: Record<string, string>
}

export function measureShell(): Measured[] {
  const PROPS = [
    'color',
    'backgroundColor',
    'backgroundImage',
    'backgroundSize',
    'backgroundRepeat',
    'fontFamily',
    'fontSize',
    'fontWeight',
    'fontStyle',
    'lineHeight',
    'letterSpacing',
    'textAlign',
    'textDecorationLine',
    'whiteSpace',
    'paddingTop',
    'paddingRight',
    'paddingBottom',
    'paddingLeft',
    'marginTop',
    'marginRight',
    'marginBottom',
    'marginLeft',
    'borderTopWidth',
    'borderRightWidth',
    'borderBottomWidth',
    'borderLeftWidth',
    'borderTopStyle',
    'borderRightStyle',
    'borderBottomStyle',
    'borderLeftStyle',
    'borderTopColor',
    'borderRightColor',
    'borderBottomColor',
    'borderLeftColor',
    'borderTopLeftRadius',
    'borderTopRightRadius',
    'borderBottomRightRadius',
    'borderBottomLeftRadius',
    'display',
    'position',
    'flexDirection',
    'alignItems',
    'justifyContent',
    'rowGap',
    'columnGap',
    'flexGrow',
    'flexShrink',
    'flexBasis',
    'opacity',
    'boxShadow',
    'cursor',
    'overflowX',
    'overflowY',
    'zIndex',
    'boxSizing',
    'verticalAlign',
  ] as const

  const out: Measured[] = []
  const seen = new Set<string>()
  const round = (n: number): number => Math.round(n * 100) / 100
  const clean = (s: string | null | undefined): string => (s || '').replace(/\s+/g, ' ').trim()
  /* 图标画的是不是同一个图形：取图形内容的一个短摘要 */
  const digest = (s: string): string => {
    let h = 2166136261
    for (let i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i)
      h = Math.imul(h, 16777619)
    }
    return '图形#' + (h >>> 0).toString(16)
  }

  function add(key: string, el: Element | null | undefined, kind: 'box' | 'text' | 'icon' = 'box'): void {
    if (!el) return
    let k = key
    for (let i = 2; seen.has(k); i++) k = `${key}#${i}`
    seen.add(k)
    const r = el.getBoundingClientRect()
    const cs = getComputedStyle(el)
    const style: Record<string, string> = {}
    for (const p of PROPS) style[p] = cs[p]
    let text: string | null = null
    if (kind === 'text') text = clean(el.textContent)
    else if (kind === 'icon') text = digest((el.querySelector('svg') || el).innerHTML.replace(/\s+/g, ' ').replace(/ data-v-[0-9a-f]+=""/g, ''))
    out.push({ key: k, text, rect: { x: round(r.x), y: round(r.y), w: round(r.width), h: round(r.height) }, style })
  }
  const q = (root: ParentNode | null | undefined, sel: string): Element | null => (root ? root.querySelector(sel) : null)
  const qa = (root: ParentNode | null | undefined, sel: string): Element[] => (root ? Array.from(root.querySelectorAll(sel)) : [])
  /* 直接写在元素里的文字（不含子元素的） */
  const ownText = (el: Element): string =>
    clean(
      Array.from(el.childNodes)
        .filter((n) => n.nodeType === Node.TEXT_NODE)
        .map((n) => n.textContent)
        .join(' '),
    )

  out.push({ key: '浏览器标题', text: clean(document.title), rect: { x: 0, y: 0, w: 0, h: 0 }, style: {} })

  const shell = q(document, '.stp-shell')
  add('外壳', shell)

  /* ---------- 侧栏 ---------- */
  const side = q(shell, '.stp-side')
  add('侧栏', side)
  add('侧栏/标志', q(side, '.stp-logo'))
  add('侧栏/标志/图形', q(side, '.stp-logo-mark'), 'text')
  add('侧栏/标志/名称', q(side, '.stp-logo-text b'), 'text')
  add('侧栏/标志/副标题', q(side, '.stp-logo-text > span'), 'text')
  add('侧栏/端名称', q(side, '.stp-portal-badge'), 'text')
  add('侧栏/端名称/色点', q(side, '.stp-portal-badge i'))
  for (const g of qa(side, '.stp-menu-group')) add(`侧栏/分组[${clean(g.textContent)}]`, g, 'text')
  for (const item of qa(side, '.stp-menu-item')) {
    const title = q(item, ':scope > span:not(.stp-menu-phase)')
    const name = `侧栏/菜单项[${clean(title?.textContent)}]`
    add(name, item)
    const icons = qa(item, ':scope > .el-icon')
    add(`${name}/图标`, icons[0], 'icon')
    add(`${name}/名称`, title, 'text')
    add(`${name}/分期角标`, q(item, '.stp-menu-phase'), 'text')
    add(`${name}/锁`, icons[1], 'icon')
  }
  const active = qa(side, '.stp-menu-item.active')
  out.push({
    key: '侧栏/当前项',
    text: active.map((a) => clean(q(a, ':scope > span:not(.stp-menu-phase)')?.textContent)).join('、') || '（没有）',
    rect: { x: 0, y: 0, w: 0, h: 0 },
    style: {},
  })

  /* ---------- 页头 ---------- */
  const main = q(shell, '.stp-main')
  add('主区', main)
  const header = q(main, '.stp-header')
  add('页头', header)
  add('页头/面包屑', q(header, '.el-breadcrumb'))
  qa(header, '.el-breadcrumb__item').forEach((it, i) => {
    add(`页头/面包屑[${i + 1}]`, q(it, '.el-breadcrumb__inner'), 'text')
    add(`页头/面包屑[${i + 1}]/分隔符`, q(it, '.el-breadcrumb__separator'), 'text')
  })
  add('页头/空白', q(header, '.spacer'))
  for (const sw of qa(header, '.proto-switch')) add(`页头/原型开关[${ownText(sw) || clean(sw.textContent)}]`, sw)
  for (const tool of qa(header, '.stp-header-tool')) {
    const label = ownText(tool)
    const name = `页头/工具[${label}]`
    add(name, tool, 'text')
    qa(tool, '.el-icon').forEach((ic, i) => add(`${name}/图标${i + 1}`, ic, 'icon'))
  }
  const badge = q(header, '.el-badge')
  add('页头/消息', badge)
  add('页头/消息/图标', q(badge, '.el-icon'), 'icon')
  const count = q(badge, '.el-badge__content')
  if (count && getComputedStyle(count).display !== 'none') add('页头/消息/数字', count, 'text')
  const user = q(header, '.stp-user')
  add('页头/用户', user)
  add('页头/用户/头像', q(user, '.el-avatar'), 'text')
  add('页头/用户/姓名和角色', q(user, '.meta b'), 'text')
  add('页头/用户/企业', q(user, '.meta > span'), 'text')

  /* ---------- 内容区、标题区、页脚 ---------- */
  const content = q(main, '.stp-content')
  add('内容区', content)
  add('内容区/水印', q(content, '.stp-watermark'))
  const head = q(content, '.stp-page-head')
  add('标题区', head)
  add('标题区/标题', q(head, 'h1'), 'text')
  add('标题区/说明', q(head, 'p'), 'text')
  add('标题区/操作区', q(head, '.actions'))
  add('页脚', q(main, '.stp-footer'), 'text')

  /* ---------- 资格拦截卡片（只有被拦截时才有） ---------- */
  const card = qa(content, ':scope > .card').find((c) => (c.textContent || '').includes('暂时不能使用'))
  if (card) {
    add('拦截卡片', card)
    add('拦截卡片/图标', q(card, ':scope > .el-icon'), 'icon')
    add('拦截卡片/标题', q(card, 'h3'), 'text')
    add('拦截卡片/说明', q(card, 'p.muted'), 'text')
    const buttons = qa(card, '.el-button')
    add('拦截卡片/主按钮', buttons[0], 'text')
    add('拦截卡片/次按钮', buttons[1], 'text')
    add('拦截卡片/演示说明', q(card, ':scope > div.small'), 'text')
  }

  return out
}
