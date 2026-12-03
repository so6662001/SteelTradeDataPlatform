/* “名称可见性设置”页面内容和原型不一样的地方，一条一条登记在这里。办法和外壳比对一样（../known-differences.ts）：
 * 先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”（只改浏览器里的画面），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。 */
import type { Page } from '@playwright/test'

export type Scope = 'page' | 'anon' | 'white' | 'none' | 'profile' | 'dialog-switch' | 'dialog-profile'

/** 页面本身和它的几个状态（不是弹窗） */
const PAGES: Scope[] = ['page', 'anon', 'white', 'none', 'profile']
const ALL: Scope[] = [...PAGES, 'dialog-switch', 'dialog-profile']

export interface KnownDifference {
  id: string
  /** 在哪里用：页面本身、页面的另外几个状态，还是某个弹窗 */
  scopes: Scope[]
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  apply(proto: Page, project: Page): Promise<void>
}

/** 把工程页面上这些位置的字换成原型同一位置的字（两边按顺序一一对应；哪边没有就不动） */
async function copyText(proto: Page, project: Page, selector: string): Promise<void> {
  const texts = await proto.evaluate((sel) => Array.from(document.querySelectorAll(sel)).map((el) => el.textContent ?? ''), selector)
  await project.evaluate(
    ([sel, list]) => {
      Array.from(document.querySelectorAll(sel)).forEach((el, i) => {
        if (list[i] !== undefined) el.textContent = list[i]
      })
    },
    [selector, texts] as const,
  )
}

/** 在工程页面的这些元素里，把文字里的 from 换成 to（只动文字，不动结构） */
async function replaceInText(project: Page, selector: string, from: string, to: string): Promise<void> {
  await project.evaluate(
    ([sel, a, b]) => {
      for (const root of Array.from(document.querySelectorAll(sel))) {
        const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
        for (let n = walker.nextNode(); n; n = walker.nextNode()) if (n.nodeValue?.includes(a)) n.nodeValue = n.nodeValue.split(a).join(b)
      }
    },
    [selector, from, to] as const,
  )
}

/** 换掉名录卡片里的字以后，让浏览器把这一块整个重画一遍。
 * 不这样做的话截图里会留下换字之前的残影：“—”这个字的墨迹比它的格子往左多出不到 1 像素，换成别的字以后浏览器只重画格子以内的部分，
 * 格子左边那一列像素还是原来“—”的（新换上的“A”往左多出的那一点也画不出来）。这是在页面上直接改字带来的，不是两边的页面有差别：
 * 两边的结构、位置、样式量出来完全一样，重画以后那一列像素也一样。重画只是把这一块隐藏再显示，不改任何内容和样式 */
async function repaintDirCard(project: Page): Promise<void> {
  await project.evaluate(() => {
    const dl = document.querySelector<HTMLElement>('.dir-card dl')
    if (!dl) return
    dl.style.display = 'none'
    void dl.offsetHeight
    dl.style.display = ''
    if (!dl.getAttribute('style')) dl.removeAttribute('style')
  })
}

/** 原型页面上写的“下一个数据池调整周期”的日期（原型是写死的示例日期） */
const protoCycle = (proto: Page): Promise<string> => proto.evaluate(() => /调整周期（(\d{4}-\d{2}-\d{2})）/.exec(document.querySelector('.use-box')?.textContent ?? '')?.[1] ?? '')
/** 两边状态条上的匿名编号（弹窗开着时它还在后面的页面上） */
const anonOf = (page: Page): Promise<string> => page.evaluate(() => (document.querySelector('.status-line .anon-name')?.textContent ?? '').trim())

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  {
    id: 'org-name-from-session',
    scopes: PAGES,
    title: '企业名称（“实名上架”卡片上的“名录中显示”、名录预览卡片上的名称）：原型是示例企业“苏州恒运钢铁贸易有限公司”，工程是登录的那家企业的名称（比对时是开发会话里的“开发示例贸易有限公司”）',
    reason: '企业名称是数据，取登录会话里的企业名称；原型的是示例数据，不写死在页面里。',
    ref: 'AGENTS.md“原型里的企业名、数字、日期是示例数据，不要写死在代码里”；frontend/src/session/dev/dev-source.ts',
    async apply(proto, project) {
      await copyText(proto, project, '.option-card .eg > b')
      await copyText(proto, project, '.dir-card .nm > span:not(.anon-name)')
    },
  },
  {
    id: 'anon-code-masked',
    scopes: [...PAGES, 'dialog-switch'],
    title: '匿名编号：原型显示一个完整的编号（示例“华东·建材·A0321”），工程显示打码的“华东·建材·*****”（状态条、“匿名上架”卡片、名录预览、切换影响的第一条）',
    reason: '匿名编号是按生产厂家分别生成的，每家厂家看到的序号不一样（PV-73），接口只给打码以后的样子，不给任何一个完整的编号；原型的是示例数据。',
    ref: 'contracts 里 ListingMine.anonymousCode；backend/README.md“上架、画像与经营大类”；T-M1-21 汇报“没有接口的数据位”',
    async apply(proto, project) {
      const [a, b] = [await anonOf(proto), await anonOf(project)]
      await copyText(proto, project, '.status-line .anon-name')
      await copyText(proto, project, '.option-card .eg .anon-name')
      await copyText(proto, project, '.dir-card .nm > .anon-name')
      if (a && b) await replaceInText(project, '.el-overlay .tip-box.orange', b, a)
    },
  },
  {
    id: 'subscribers-no-api',
    scopes: PAGES,
    title: '状态条“当前被 N 家厂家订阅”：原型写 23，工程写“—”',
    reason: '被订阅的厂家家数现在没有接口（厂家选购、订阅是 M3 的功能）。写“—”，鼠标停上去说明，不编数。',
    ref: 'RULES-BATCH7“接口没有或不够用的地方照实写，页面上按规则处理”；T-M1-21 汇报“没有接口的数据位”；T-M1-21.oq.md',
    async apply(proto, project) {
      await copyText(proto, project, '.status-line > span:nth-child(3) > b')
    },
  },
  {
    id: 'next-cycle-no-api',
    scopes: ALL,
    title: '“下一个数据池调整周期”的日期：原型写 2026-12-01，工程写“—”（经营大类的用途框、切换弹窗的“已订阅你的厂家”和影响第二条、去掉经营大类的说明）',
    reason: '下一个数据池调整周期从哪一天起现在没有接口（数据池调整周期是 M3 的功能）；原型的日期是示例。写“—”，不编日期。',
    ref: 'T-M1-21 汇报“没有接口的数据位”；T-M1-21.oq.md',
    async apply(proto, project) {
      const date = await protoCycle(proto)
      if (!date) return
      await project.evaluate((d) => {
        for (const el of Array.from(document.querySelectorAll('[data-role="next-cycle"]'))) el.textContent = d
      }, date)
      await replaceInText(project, '.el-overlay .el-dialog__body', '（—）', `（${date}）`)
    },
  },
  {
    id: 'upload-rule-no-api',
    scopes: PAGES,
    title: '数据覆盖声明下面“应与上传条件规则一致：”后面：原型写着现行规则的内容（“当前 v7 为……”），工程写“—”',
    reason: '上传条件规则现行的内容是“上传条件规则”页面的数据（那一页是另一条线在做的 T-M2-22），这一页没有接它；原型的是示例。写“—”，旁边的链接能到那一页。',
    ref: 'T-M1-21 汇报“没有接口的数据位”；T-M1-21.oq.md',
    async apply(proto, project) {
      const now = await proto.evaluate(() => {
        const smalls = Array.from(document.querySelectorAll('.el-form-item__content > .small.muted'))
        const hit = smalls.find((s) => (s.textContent ?? '').includes('一致：'))
        return (hit?.textContent ?? '').split('一致：')[1] ?? ''
      })
      await project.evaluate((text) => {
        const el = document.querySelector('[data-role="cover-now"]')
        if (el && text) el.textContent = text
      }, now)
    },
  },
  {
    id: 'price-no-api',
    scopes: PAGES,
    title: '“是否提供价格数据”和名录预览里的“价格数据”：原型显示“不提供”，工程显示“—”',
    reason: '这一项跟着“价格与金额上传”开关走，不由企业在画像里填。后端现在不返回它（价格上传开关是另一条线在做的 T-M2-05，还没有接到画像上），页面显示后端返回的：没有返回就写“—”，不替它说“不提供”。后端返回以后这里自动显示“提供”或“不提供”。',
    ref: 'contracts 里 ListingProfile.providesPrice“开关的来源还没有接上……不返回”；任务说明“不要在这页做价格开关，显示后端现在返回的”',
    async apply(proto, project) {
      const tag = await proto.evaluate(() => {
        const item = Array.from(document.querySelectorAll('.el-form-item')).find((i) => (i.querySelector('.el-form-item__label')?.textContent ?? '').trim() === '是否提供价格数据')
        return item?.querySelector('.el-form-item__content > .el-tag')?.outerHTML ?? ''
      })
      const dd = await proto.evaluate(() => {
        const dt = Array.from(document.querySelectorAll('.dir-card dt')).find((d) => (d.textContent ?? '').trim() === '价格数据')
        return dt?.nextElementSibling?.firstChild?.textContent ?? ''
      })
      await project.evaluate(
        ([html, text]) => {
          const holder = document.querySelector('[data-role="price"] .el-form-item__content > span:not(.small)')
          if (holder && html) holder.outerHTML = html
          /* 工程在“—”外面包了一层带说明的 span（鼠标停上去说明为什么是“—”）；原型的取值直接是文字。换成一样的文字节点 */
          const shown = document.querySelector('.dir-card [data-role="price"] > span:not(.src)')
          if (shown && text) shown.replaceWith(document.createTextNode(text))
        },
        [tag, dd] as const,
      )
      await repaintDirCard(project)
    },
  },
  {
    id: 'platform-rating-no-api',
    scopes: PAGES,
    title: '名录预览里平台记录、评定的三项：原型写“质量评级 A”“活跃”“接入时长 14 个月”，工程两个标签写“质量评级 —”“活跃等级 —”，三项取值写“—”',
    reason: '接入时长、数据质量评级、近 3 个月活跃等级由平台记录和评定，现在没有接口（质量评级、活跃等级是 M2、M3 的功能）；原型的是示例。写“—”，不编。第二个标签原型只写取值“活跃”，取值没有了以后只剩一个“—”看不出是什么，所以写成“活跃等级 —”。',
    ref: 'T-M1-21 汇报“没有接口的数据位”；T-M1-21.oq.md',
    async apply(proto, project) {
      const read = (): { tags: string[]; values: string[] } => {
        const tags = Array.from(document.querySelectorAll('.dir-card .tags .el-tag'))
        const value = (name: string): string => {
          const dt = Array.from(document.querySelectorAll('.dir-card dt')).find((d) => (d.textContent ?? '').trim() === name)
          return dt?.nextElementSibling?.firstChild?.textContent ?? ''
        }
        return { tags: tags.slice(-2).map((t) => (t.textContent ?? '').trim()), values: ['接入时长', '数据质量评级', '近 3 个月活跃等级'].map(value) }
      }
      const v = await proto.evaluate(read)
      await project.evaluate((x) => {
        const tags = Array.from(document.querySelectorAll('.dir-card .tags .el-tag')).slice(-2)
        tags.forEach((t, i) => {
          const inner = t.querySelector('.el-tag__content') ?? t
          if (x.tags[i]) inner.textContent = x.tags[i]
        })
        ;['接入时长', '数据质量评级', '近 3 个月活跃等级'].forEach((name, i) => {
          const dt = Array.from(document.querySelectorAll('.dir-card dt')).find((d) => (d.textContent ?? '').trim() === name)
          /* 同上：“—”外面带说明的那一层 span 换成和原型一样的文字节点 */
          const shown = dt?.nextElementSibling?.querySelector('span:not(.src)')
          if (shown && x.values[i]) shown.replaceWith(document.createTextNode(x.values[i]))
        })
      }, v)
      await repaintDirCard(project)
    },
  },
  {
    id: 'white-not-prefilled',
    scopes: ['page', 'anon', 'none', 'profile'],
    title: '“只对指定厂家可见”卡片上的白名单：原型没有选这种方式时框里也预先放了两家厂家（东岳钢铁、海川特钢），工程是空的（提示语“请选择厂家”）',
    reason: '白名单是数据：工程的框里是后端保存的名单，没有选过“只对指定厂家可见”的企业名单是空的。原型预放的两家是演示用的示例。',
    ref: 'contracts 里 ListingMine.targets“别的上架方式是空的”；AGENTS.md“原型里的……示例数据，不要写死在代码里”',
    async apply(proto, project) {
      const html = await proto.evaluate(() => document.querySelector('.option-card .eg .el-select')?.innerHTML ?? '')
      await project.evaluate((h) => {
        const el = document.querySelector('.option-card .eg .el-select')
        if (el && h) el.innerHTML = h
      }, html)
    },
  },
  {
    id: 'changes-effect-is-time',
    scopes: PAGES,
    title: '变更记录的“对厂家生效”一栏：原型是一句话（“确认后立即”“迁移后立即”“上架后”“2025-09-26 起”），工程是生效的时间（“2026-03-17 09:20 起”），还没有生效时间的写“—”',
    reason: '这一栏接口给的是生效的时间（effectiveAt），不是一句话；等审核的没有生效时间。原型的七条记录是示例，mock 把它们转成了带时间的记录。',
    ref: 'contracts 里 ListingChange.effectiveAt；frontend/src/mock/handlers/listing.ts 的 PROTO_LOGS',
    async apply(proto, project) {
      await copyText(proto, project, '.el-table__body tr.el-table__row td:nth-child(4) .cell')
    },
  },
  {
    id: 'dialog-dash-note',
    scopes: ['dialog-switch'],
    title: '“确认切换上架方式”弹窗：工程在勾选框上面多一行小字，说明写“—”的地方是什么（被订阅家数、下一周期的日期现在没有接口）；原型没有这一行',
    reason: '弹窗里的影响是让企业确认的内容，其中的日期和家数写成了“—”，要在同一个弹窗里说明它是什么，不然企业不知道自己确认的是什么。接口有了以后这一行连同“—”一起去掉。',
    ref: 'RULES-BATCH7“接口没有或不够用的地方照实写，页面上按规则处理”；清单一的 next-cycle-no-api、subscribers-no-api',
    async apply(_proto, project) {
      await project.evaluate(() => document.querySelector('.el-overlay .el-dialog__body > [data-role="waiting"]')?.remove())
    },
  },
]

/** 已经报上去、还没有结论的差异。多一条、少一条比对都不通过 */
export interface OpenDifference {
  /** 页面，或者弹窗的名字 */
  where: string
  key: string
  prop: string
  note: string
}

export const OPEN_DIFFERENCES: OpenDifference[] = []

/* 量不出来、或者没有放进比对的不同，写在清单里备查 */
export const NOT_MEASURED: { title: string; ref: string }[] = [
  {
    title: '原型只画了“已上架”的企业。未上架、待审核、已下架三种状态下页面上方的说明、状态条上的状态标签、“申请上架”的按钮和弹窗、卡片上的“审核中”标签、预览上的“审核通过后生效”，原型都没有，是照 PRD 04 的 SM-05 和后端的规则补的，没有可以比的',
    ref: 'docs/prd/04 的 SM-05；backend/README.md“上架、画像与经营大类”；e2e/tests/visibility.spec.ts“状态机”',
  },
  {
    title: '数据管理员只读的样子（没有修改的按钮、卡片点不动、画像改不了）：原型没有，比对用的是企业管理员',
    ref: 'docs/prd/01 第 3.4 节权限矩阵“上架方式、企业画像、经营大类”',
  },
  {
    title: '页面最下面工程多一行小字，说明页面上写“—”的地方是什么。它在最后一个区块下面，不影响别的区块的位置',
    ref: 'frontend/src/views/downstream/visibility/text.ts 的 WAITING_NOTE',
  },
  {
    title: '下拉点开以后的选项：所在地、经营大类、代理品牌、规模档、覆盖声明、可选的厂家，工程都取自接口（mock 的示例数据和原型的名单一样）。所在地工程是点开一个省才取它下面的市。收起来的样子比了',
    ref: 'contracts 里 getDownstreamListingOptions、listDownstreamListingRegions、listDownstreamListingTargetOptions',
  },
  {
    title: '白名单里厂家和本企业的经营大类有没有重合：原型按页面上正在改的画像现算，工程用接口给的（按后端已经确认的画像算），改了经营大类要确认以后提示才跟着变',
    ref: 'contracts 里 ListingTargetOption.categoryOverlap',
  },
  {
    title: '“保存可见厂家白名单”弹窗（已经是“只对指定厂家可见”时只改名单）：和“确认切换上架方式”是同一个弹窗，只是标题和按钮上的字不同；比的是切换的那一个，这一个的文字在端到端用例里核对过',
    ref: 'e2e/tests/visibility.spec.ts“保存白名单”',
  },
  {
    title: '切换成功、确认画像成功以后的样子：原型在变更记录最上面加一条自己拼的话（“名录立即；已订阅厂家 2026-12-01 起”），工程显示后端写的那一条和它的生效时间；成功的提示语两边一样，在端到端用例里核对过',
    ref: 'contracts 里 ListingChange；e2e/tests/visibility.spec.ts',
  },
  {
    title: '变更记录多于 20 条时表下面出现“加载更多”（接口是一页一页给的）；原型的示例只有 7 条。比对的状态里两边都没有这个按钮',
    ref: 'contracts 里 listDownstreamListingChanges（cursor、pageSize）',
  },
  {
    title: '只在开发模式出现的两个面板（右下角“开发会话”、左下角“开发设置”）截图和比对时隐藏了',
    ref: 'frontend/README.md“会话从哪里来”',
  },
]
