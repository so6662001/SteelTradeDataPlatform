/* 已知的、有意的差异，一条一条登记在这里。
 *
 * 比对的办法：先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”，每抹平一条重新量一遍，
 * 这一步里消失的差异就记在这一条名下。全部抹平以后还剩下的差异，才是没有解释的差异，要交给人处理。
 * 所以这里每一条都必须写清楚依据。不能为了让差异清单变短往这里加东西：加一条之前先确认它确实是有意的。
 *
 * “依据”里的“07 汇报 4.1 第 N 条”指 T-M0-07 的汇报《我的实现与原型不同的地方》那张表
 * （也记在 docs/dev/tasks/M0.md 里 T-M0-07 的“与原型不同的地方”）。 */
import type { Page } from '@playwright/test'

export interface KnownDifference {
  id: string
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  /** 只在“资格拦截”那一对上才用 */
  lockedOnly?: boolean
  /** 把这一条差异抹平：改原型页面或工程页面的画面（只改浏览器里的画面，不改任何文件） */
  apply(proto: Page, project: Page): Promise<void>
}

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  {
    id: 'page-content',
    title: '页面内容：原型有完整的页面内容、标题下面的说明和右上角的按钮，工程现在是占位视图',
    reason: '39 个页面的内容由各页面的任务实现，这次比的是外壳。内容区的高度不同，会带着页脚、侧栏、主区的位置和高度一起不同。',
    ref: 'T-M0-07 的交付范围；frontend/README.md“怎么新加页面”',
    async apply(proto, project) {
      const strip = (): void => {
        const content = document.querySelector('.stp-content')
        if (!content) return
        for (const el of Array.from(content.children)) {
          const keep =
            el.classList.contains('stp-watermark') ||
            el.classList.contains('stp-page-head') ||
            (el.classList.contains('card') && (el.textContent || '').includes('暂时不能使用'))
          if (!keep) el.remove()
        }
        content.querySelector('.stp-page-head p')?.remove()
        const actions = content.querySelector('.stp-page-head .actions')
        if (actions) actions.replaceChildren()
      }
      await proto.evaluate(strip)
      await project.evaluate(strip)
    },
  },
  {
    id: 'proto-header-tools',
    title: '页头里原型演示用的东西：价格闸口开关、示例厂家切换、示例企业切换、“原型导航”',
    reason: '演示用的开关不实现。去掉以后页头右边的几项不再被它们挤开。',
    ref: 'AGENTS.md“原型里带‘原型’‘演示’‘模拟’字样的按钮是演示用的，不实现”；07 汇报 4.1 第 4 条',
    async apply(proto) {
      await proto.evaluate(() => {
        document.querySelectorAll('.stp-header .proto-switch').forEach((el) => el.remove())
        document.querySelectorAll('.stp-header a.stp-header-tool').forEach((el) => {
          if ((el.textContent || '').includes('原型导航')) el.remove()
        })
      })
    },
  },
  {
    id: 'footer-text',
    title: '页脚的文字：原型多了“高保真原型 · 页面数据均为模拟数据，企业名称均为虚构”',
    reason: '那半句是原型的声明，工程的页脚只留“货袋子 · 钢贸上下游数据平台”。',
    ref: '07 汇报 4.1 第 4 条',
    async apply(proto, project) {
      const text = await project.locator('.stp-footer').textContent()
      await proto.evaluate((t) => {
        const footer = document.querySelector('.stp-footer')
        if (footer) footer.textContent = t
      }, text)
    },
  },
  {
    id: 'unread-count',
    title: '消息铃铛上的数字：原型是写死的（运营后台 12，其他 3），工程取会话里的未读数，为 0 时不显示',
    reason: '数字不写死。开发会话的未读数是 0。',
    ref: '07 汇报 4.1 第 6 条',
    async apply(proto, project) {
      const hide = (): void => document.querySelectorAll('.stp-header .el-badge__content').forEach((el) => el.remove())
      await proto.evaluate(hide)
      await project.evaluate(hide)
    },
  },
  {
    id: 'user-data',
    title: '页头用户区的姓名、角色、企业名称：原型是示例数据，工程是开发会话里的身份',
    reason: '这是数据，不是外壳。文字长短不同，用户区的宽度和它左边几项的位置跟着不同。',
    ref: 'AGENTS.md“原型里的企业名、数字、日期是示例数据，不要写死在代码里”',
    async apply(proto, project) {
      const data = await proto.evaluate(() => ({
        avatar: document.querySelector('.stp-user .el-avatar')?.textContent ?? '',
        name: document.querySelector('.stp-user .meta b')?.textContent ?? '',
        org: document.querySelector('.stp-user .meta > span')?.textContent ?? '',
      }))
      await project.evaluate((d) => {
        const set = (sel: string, text: string): void => {
          const el = document.querySelector(sel)
          if (el) el.textContent = text
        }
        set('.stp-user .el-avatar', d.avatar)
        set('.stp-user .meta b', d.name)
        set('.stp-user .meta > span', d.org)
      }, data)
    },
  },
  {
    id: 'watermark-text',
    title: '水印的文字：原型是示例企业名去掉“集团有限公司”加写死的账号和日期，工程取会话里的企业、账号和当天日期',
    reason: '水印的内容来自会话，不写死。抹平的办法是把两边水印图里的那行字换成同样的字，图的其余部分（格子大小、角度、字号、颜色、字体）不动，照样参加对比。',
    ref: '07 汇报 4.1 第 7 条；OQ-021',
    async apply(proto, project) {
      const sameText = (): void => {
        const wm = document.querySelector('.stp-watermark') as HTMLElement | null
        const m = wm && /^url\("data:image\/svg\+xml;utf8,(.*)"\)$/.exec(wm.style.backgroundImage)
        if (!wm || !m) return
        const svg = decodeURIComponent(m[1]!).replace(/>[^<>]*<\/text>/, '>水印文字</text>')
        wm.style.backgroundImage = 'url("data:image/svg+xml;utf8,' + encodeURIComponent(svg) + '")'
      }
      await proto.evaluate(sameText)
      await project.evaluate(sameText)
    },
  },
  {
    id: 'lock-card-demo-note',
    title: '资格拦截卡片最下面的一行“原型演示：资格状态在……切换。恢复为‘已通过’”',
    reason: '演示用的入口不实现。',
    ref: 'AGENTS.md 同上；07 汇报 4.1 第 4 条',
    lockedOnly: true,
    async apply(proto) {
      await proto.evaluate(() => {
        document.querySelectorAll('.stp-content > .card > div.small').forEach((el) => {
          if ((el.textContent || '').includes('原型演示')) el.remove()
        })
      })
    },
  },
]

/** 用户下拉菜单里原型独有的一项（07 汇报 4.1 第 4 条）。比下拉菜单时先原样比，再把它去掉比一遍 */
export const PROTO_ONLY_MENU_ITEM = '返回原型入口'

/* 不在比对范围里、但确实不同的地方。量不出来（不是位置、尺寸、样式、文字），写在报告里备查。 */
export const NOT_MEASURED: { title: string; ref: string }[] = [
  { title: '侧栏顶上的标志：原型点了回原型入口（index.html），悬停提示“返回原型入口”；工程点了回所在端的首页，没有悬停提示', ref: '07 汇报 4.1 第 4 条' },
  { title: '资格拦截：原型在原地址上把内容换成卡片；工程转到 /upstream/locked/<页面>，画面相同，地址不同', ref: '07 汇报 4.1 第 2 条' },
  { title: '侧栏只列出当前角色能进的页面（原型没有角色的概念，永远列出全部）。比对用的是能进全部页面的角色，所以两边的菜单一样', ref: '07 汇报 4.1 第 1 条' },
  { title: '“切换身份”的下拉：原型永远列出三个端；工程只列出这个账号有的身份（开发会话三个都有，所以比对里两边一样）', ref: '07 汇报 4.1 第 5 条' },
  { title: '只在开发模式出现的面板（右下角的“开发会话”，T-M0-08 合并以后还有左下角的“开发设置”）：生产构建里没有。截图和比对时把它们隐藏了', ref: 'frontend/README.md“会话从哪里来”' },
]
