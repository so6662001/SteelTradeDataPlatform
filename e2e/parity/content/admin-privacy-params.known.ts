/* “防反推参数”页面内容和原型不一样的地方，一条一条登记在这里。办法和“地区与仓库”的那一份一样（admin-master-region.known.ts）：
 * 先原样量一遍两边，得到全部差异；然后按下面的顺序一条一条“抹平”（只改浏览器里的画面），每抹平一条重新量一遍，
 * 这一步里消失的差异记在这一条名下。全部抹平以后还剩下的，是没有解释的差异，必须是 OPEN_DIFFERENCES 里登记的那些，
 * 否则比对不通过。不能为了让比对通过往这里加东西：每一条都要写清楚为什么不算缺陷、依据是什么。
 *
 * 抹平的方向：工程没有的示例数，把原型的换成工程的写法（“—”）；原型多出来的演示用的东西，从原型里去掉；
 * 工程多出来的说明，从工程里去掉。只换文字或者整格的内容，不动样式。 */
import type { Page } from '@playwright/test'

export type Scope = 'page' | 'tab-pending' | 'tab-queue' | 'tab-history' | 'tab-tests' | 'tab-mask' | 'dialog-edit' | 'dialog-both' | 'dialog-notice' | 'dialog-revoke'

const PAGE_SCOPES: Scope[] = ['page', 'tab-pending', 'tab-queue', 'tab-history', 'tab-tests', 'tab-mask']

export interface KnownDifference {
  id: string
  /** 在哪里用：页面本身（哪个页签），还是某个弹窗 */
  scopes: Scope[]
  title: string
  /** 为什么不算缺陷 */
  reason: string
  /** 依据 */
  ref: string
  apply(proto: Page, project: Page): Promise<void>
}

/** 一张表里要抄的格子：哪个页签里的第几张表、按第几格的文字认行、抄哪几格（都从 1 数） */
interface CellPick {
  pane: string
  table: number
  keyCell: number
  cells: number[]
  /** 只抄这几行；不给就是全部行 */
  rows?: string[]
}

/** 读出一边表格里若干格的内容 */
async function readCells(page: Page, pick: CellPick): Promise<Record<string, string[]>> {
  return page.evaluate((p) => {
    const clean = (s: string | null | undefined): string => (s || '').replace(/\s+/g, ' ').trim()
    const table = document.querySelectorAll(`.stp-content #pane-${p.pane} .el-table`)[p.table]
    const out: Record<string, string[]> = {}
    for (const tr of Array.from(table ? table.querySelectorAll('.el-table__body tr.el-table__row') : [])) {
      const keyCell = tr.querySelector(`td:nth-child(${p.keyCell})`)
      const key = clean((keyCell?.querySelector('b') ?? keyCell)?.textContent)
      if (p.rows && !p.rows.includes(key)) continue
      out[key] = p.cells.map((n) => tr.querySelector(`td:nth-child(${n}) > .cell`)?.innerHTML ?? '')
    }
    return out
  }, pick)
}

/** 把读出来的内容写到另一边同一行的同一格 */
async function writeCells(page: Page, pick: CellPick, data: Record<string, string[]>): Promise<void> {
  await page.evaluate(
    ([p, d]) => {
      const clean = (s: string | null | undefined): string => (s || '').replace(/\s+/g, ' ').trim()
      const table = document.querySelectorAll(`.stp-content #pane-${p.pane} .el-table`)[p.table]
      for (const tr of Array.from(table ? table.querySelectorAll('.el-table__body tr.el-table__row') : [])) {
        const keyCell = tr.querySelector(`td:nth-child(${p.keyCell})`)
        const html = d[clean((keyCell?.querySelector('b') ?? keyCell)?.textContent)]
        if (!html) continue
        p.cells.forEach((n, i) => {
          const cell = tr.querySelector(`td:nth-child(${n}) > .cell`)
          if (cell) cell.innerHTML = html[i]
        })
      }
    },
    [pick, data] as const,
  )
}

/** 把工程表格里若干格的内容抄到原型的同一格 */
async function projectCellsToProto(proto: Page, project: Page, pick: CellPick): Promise<void> {
  await writeCells(proto, pick, await readCells(project, pick))
}

/** 去掉一张表里的若干行（按第一格的文字认） */
async function dropRows(page: Page, pane: string, table: number, rows: string[]): Promise<void> {
  await page.evaluate(
    ([p, t, names]) => {
      const clean = (s: string | null | undefined): string => (s || '').replace(/\s+/g, ' ').trim()
      const el = document.querySelectorAll(`.stp-content #pane-${p} .el-table`)[t]
      for (const tr of Array.from(el ? el.querySelectorAll('.el-table__body tr.el-table__row') : [])) {
        if (names.includes(clean(tr.querySelector('td')?.textContent))) tr.remove()
      }
    },
    [pane, table, rows] as const,
  )
}

/** 把一边某个元素的内容抄到另一边（两边用同一个选择器） */
async function copyHtml(from: Page, to: Page, selector: string): Promise<void> {
  const html = await from.evaluate((s) => document.querySelector(s)?.innerHTML ?? null, selector)
  if (html === null) return
  await to.evaluate(
    ([s, h]) => {
      const el = document.querySelector(s)
      if (el) el.innerHTML = h
    },
    [selector, html] as const,
  )
}

/** 把一个按钮改成不可点的样子（组件库自己的写法：加 is-disabled 和 disabled） */
async function disableButton(page: Page, selector: string): Promise<void> {
  await page.evaluate((s) => {
    const b = document.querySelector<HTMLButtonElement>(s)
    if (!b) return
    b.classList.add('is-disabled')
    b.setAttribute('disabled', '')
    b.setAttribute('aria-disabled', 'true')
  }, selector)
}

/** 现在开着的弹窗里，把文字按规则换掉（一段一段文字地换，不动元素） */
async function replaceDialogText(page: Page, within: string, pattern: string, to: string): Promise<void> {
  await page.evaluate(
    ([w, p, t]) => {
      const dialogs = Array.from(document.querySelectorAll<HTMLElement>('.el-overlay .el-dialog')).filter((d) => d.getBoundingClientRect().width > 0)
      const dialog = dialogs[dialogs.length - 1]
      for (const root of Array.from(dialog ? dialog.querySelectorAll(w) : [])) {
        const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
        for (let n = walker.nextNode(); n; n = walker.nextNode()) n.nodeValue = (n.nodeValue || '').replace(new RegExp(p), t)
      }
    },
    [within, pattern, to] as const,
  )
}

/** 把工程某一块里的日期（“2026-12-13”或带时分的“2026-12-02 16:42”）按先后抄到原型的同一块里：只换日期，别的字不动。
 * inDialog 为真时在现在开着的弹窗里找，否则在整个页面里找 */
async function projectDatesToProto(proto: Page, project: Page, selector: string, inDialog = false): Promise<void> {
  /* 在页面里执行：dates 是 null 时把找到的日期按先后收集起来，否则按先后换成 dates 里的 */
  const walk = ([sel, dialog, dates]: readonly [string, boolean, string[] | null]): string[] => {
    const pattern = /\d{4}-\d{2}-\d{2}(?: \d{2}:\d{2})?/g
    let scope: ParentNode | undefined = document
    if (dialog) {
      const dialogs = Array.from(document.querySelectorAll<HTMLElement>('.el-overlay .el-dialog')).filter((d) => d.getBoundingClientRect().width > 0)
      scope = dialogs[dialogs.length - 1]
    }
    const found: string[] = []
    let i = 0
    for (const root of Array.from(scope ? scope.querySelectorAll(sel) : [])) {
      const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
      for (let n = walker.nextNode(); n; n = walker.nextNode()) {
        const text = n.nodeValue || ''
        if (dates === null) found.push(...(text.match(pattern) ?? []))
        else if (pattern.test(text)) n.nodeValue = text.replace(pattern, (m) => dates[i++] ?? m)
        pattern.lastIndex = 0
      }
    }
    return found
  }
  const dates = await project.evaluate(walk, [selector, inDialog, null] as const)
  await proto.evaluate(walk, [selector, inDialog, dates] as const)
}

const STATS = '.stp-content > .grid.c4 > .stat'

export const KNOWN_DIFFERENCES: KnownDifference[] = [
  {
    id: 'demo-operator',
    scopes: PAGE_SCOPES,
    title: '原型标题区多一个下拉按钮“原型状态 · 当前操作人：某某（角色）”；“待复核变更”页签右上角、“待生效变更”页签最下面那行各多一句“可在页面右上角切换操作人”',
    reason: '这是原型用来演示“换一个人来看”的开关，工程不做：当前操作人就是登录的人。原型打开时的操作人是林若彤（运营主管，只读）；比对时先在原型里用这个下拉切到周明轩（超级管理员），两边都是能操作的人看到的样子（只读、没有权限两种样子由 e2e/tests/privacy-params.spec.ts 和组件测试走）。原型的按钮区因此宽出一截，把标题下面的说明挤成三行，标题区高 21 像素，下面的指标卡和页签卡片跟着下移。',
    ref: 'AGENTS.md“原型里带‘原型’‘演示’‘模拟’字样的是演示用的，不实现”；.cursor/rules/30-frontend-vue.mdc',
    async apply(proto) {
      await proto.evaluate(() => {
        document.querySelector('.stp-content .stp-page-head .actions .el-dropdown')?.remove()
        const strip = (el: Element | null | undefined, from: string, to: string): void => {
          const last = el?.lastChild
          if (last && last.nodeType === Node.TEXT_NODE) last.nodeValue = (last.nodeValue || '').replace(from, to)
        }
        strip(document.querySelector('.stp-content #pane-pending .row.between > span.small.muted'), '，可在页面右上角切换操作人。', '。')
        strip(document.querySelector('.stp-content #pane-queue > .small.muted'), '可在页面右上角切换操作人。', '')
      })
    },
  },
  {
    id: 'takedown-tab',
    scopes: PAGE_SCOPES,
    title: '原型的页签条多一个“导出文件下架”页签（排在最后，“屏蔽率监控”后面），工程没有。“屏蔽率监控”在原型里因此不是最后一个页签，右边多 20 像素的留白',
    reason: '另开任务 T-M4-26。“导出文件下架”（申请下架已生成的导出文件、另一人复核）的后端接口还没有，不在 T-M4-15 的范围。这一条只把原型页签条上的这一个页签、它的页签内容、它的弹窗“申请下架已生成的导出文件”（没打开时也在页面里占一个不显示的节点）拿掉，别的不动。',
    ref: 'docs/dev/tasks/M4.md 的 T-M4-26；需求 N-102（6）、docs/dev/progress/open-questions.md 的 OQ-417；7D2 线第三步的任务说明',
    async apply(proto) {
      await proto.evaluate(() => {
        document.querySelector('.stp-content #tab-takedown')?.remove()
        document.querySelector('.stp-content #pane-takedown')?.remove()
        document.querySelector('.stp-content > .el-overlay > [role="dialog"][aria-label="申请下架已生成的导出文件"]')?.parentElement?.remove()
      })
    },
  },
  {
    id: 'operator-who',
    scopes: ['tab-pending', 'tab-queue'],
    title: '“待复核变更”页签右上角、“待生效变更”页签最下面的“当前操作人”：原型是“周明轩（超级管理员）”，工程是比对时登录的“开发用户（超级管理员）”',
    reason: '工程显示的是登录的人的姓名和角色；比对用开发模式的身份打开，姓名是“开发用户”。两边都是“姓名（角色）”，角色相同，只是姓名不同。（变更单上的提交人、复核人是 mock 按角色给的原型示例人员：超级管理员是周明轩。）',
    ref: 'e2e/README.md“页面内容比对”：工程用开发模式的身份打开；frontend/src/views/admin/privacy-params/PendingTab.vue、QueueTab.vue',
    async apply(proto, project) {
      for (const sel of ['.stp-content #pane-pending .row.between > span.small.muted > b', '.stp-content #pane-queue > .small.muted > b']) await copyHtml(project, proto, sel)
    },
  },
  {
    id: 'stat-note',
    scopes: PAGE_SCOPES,
    title: '工程在指标卡下面多一行小字，说明指标卡里哪些数现在没有接口',
    reason: '指标卡里“反推测试用例集”“全平台屏蔽率”两张的数现在没有接口，工程显示“—”，并在下面写明等哪个任务。多的这一行让页签卡片下移 28.4 像素（和上一条合起来是下移 7.6 像素）。',
    ref: 'AGENTS.md“接口还没有的写明等哪个任务，不编数”；docs/dev/tasks 里 T-M4-13（反推测试用例集）、T-M4-14（多粒度一致性回归）',
    async apply(_proto, project) {
      await project.evaluate(() => document.querySelector('.stp-content > .stat-note')?.remove())
    },
  },
  {
    id: 'stats-no-api',
    scopes: ['page'],
    title: '指标卡“反推测试用例集”“全平台屏蔽率”：原型是示例数（通过的条数 / 用例总条数、上次执行 2026-11-24 10:05、12.4%、较上月 -0.9 个百分点、最高：不锈钢 41.2%），工程是“—”',
    reason: '用例集的执行结果由 T-M4-13 做，屏蔽率的统计还没有接口，也还没有任务认领（记在待确认问题里）。卡片、标签、图标、单位照原型画，数等接口。',
    ref: 'contracts/openapi/sdp-biz-api.yaml（没有用例集执行结果和屏蔽率统计的接口）；T-M4-15 汇报“没解决的问题”',
    async apply(proto, project) {
      for (const n of [3, 4]) {
        await copyHtml(project, proto, `${STATS}:nth-child(${n}) > .value`)
        await copyHtml(project, proto, `${STATS}:nth-child(${n}) > .foot`)
      }
    },
  },
  {
    id: 'regress-note',
    scopes: ['tab-queue'],
    title: '示例变更复核通过以后，原型“反推测试用例集”指标卡的脚注多一句红字“参数已变更，须回归”，脚注折成两行，指标卡高出一截，下面的页签卡片下移 20 像素；工程的指标卡没有这一句',
    reason: '这一句说的是“参数自上次执行用例集以后变过”，要有用例集执行记录的接口才知道（T-M4-13，现在没有），和这张卡上别的数一样等接口（见 stats-no-api）。工程在复核通过的提示里写了“请回归反推测试用例集”，“反推测试用例集”页签的验收规则里也写着复核通过后必须回归。',
    ref: 'contracts/openapi/sdp-biz-api.yaml（没有用例集执行结果的接口）；docs/dev/tasks 里 T-M4-13；frontend/src/views/admin/privacy-params.vue 的 approve',
    async apply(proto, project) {
      await copyHtml(project, proto, `${STATS}:nth-child(3) > .foot`)
    },
  },
  {
    id: 'run-no-api',
    scopes: ['page', 'tab-tests'],
    title: '“执行全部用例”（标题区和“反推测试用例集”页签各一个）：原型能点，工程不可点（鼠标停上去说明等哪个任务）',
    reason: '执行用例集的接口由 T-M4-13 做，现在没有。按钮照原型的位置和样子放着，置灰。原型点了以后的进度条是演示，不做。',
    ref: 'contracts/openapi/sdp-biz-api.yaml（没有执行用例集的接口）；docs/dev/tasks 里 T-M4-13',
    async apply(proto) {
      await disableButton(proto, '.stp-content .stp-page-head .actions .el-button--primary')
      await disableButton(proto, '.stp-content #pane-tests .run-bar .el-button--primary')
    },
  },
  {
    id: 'initial-config-date',
    scopes: ['page'],
    title: '参数表“最近修改”一格：没有改过的参数，原型写“初始配置（2025-07-01）”“初始配置（2026-06-01）”，工程只写“初始配置”',
    reason: '括号里是原型写死的两个上线日期。接口给的参数里没有“初始配置的日期”（参数是迁移脚本放进去的，没有对应的变更单），工程不编这个日期。',
    ref: 'contracts/openapi/sdp-biz-api.yaml 的 ParamItem（只有最近一次变更的时间和人）；T-M4-15 汇报“自行决定的事项”',
    async apply(proto) {
      await proto.evaluate(() => {
        document.querySelectorAll('.stp-content #pane-params .el-table__body td:nth-child(5) > .cell > span.muted').forEach((el) => {
          if ((el.textContent || '').startsWith('初始配置（')) el.textContent = '初始配置'
        })
      })
    },
  },
  {
    id: 'compound-history',
    scopes: ['page', 'tab-history'],
    title: '原型的变更历史里有三条“一次配好多项”的记录（CHG-20261116-01 新增三项量指标参数、CHG-20260520-01 价格类参数首次配置、CHG-20250620-01），工程没有；参数表里“回补生效周期”“最小回补批量”的“最近修改”，原型指向 CHG-20261116-01，工程是“初始配置”',
    reason: '接口里一张变更单改一项参数（或者 k 和 k_价、最小回补批量一起改），没有“一次新增多项参数”的变更单：这些参数是上线时迁移脚本放进去的初始配置。mock 照接口能表达的给了另外三条（CHG-20261013-01、CHG-20260922-01、CHG-20260918-02）。少三行，表格和卡片矮 327 像素。',
    ref: 'contracts/openapi/sdp-biz-api.yaml 的 ParamChange、submitParamChange、submitParamPairChange；frontend/src/mock/handlers/params.ts 开头的说明',
    async apply(proto, project) {
      await projectCellsToProto(proto, project, { pane: 'params', table: 0, keyCell: 1, cells: [5], rows: ['回补生效周期', '最小回补批量'] })
      await dropRows(proto, 'history', 0, ['CHG-20261116-01', 'CHG-20260520-01', 'CHG-20250620-01'])
    },
  },
  {
    id: 'per-category-rows',
    scopes: ['page'],
    title: '参数表“最细规格粒度”一行：原型当成能改的平台参数（取值“规格段”、建议默认值“规格段”），工程这一行的“修改”不可点，取值写“按大类配置，最细到规格段”、建议默认值“—”，“最近修改”是“—”',
    reason: '这一项在现在的接口里不是平台参数，是分品类披露粒度里按大类配置的（规格层级跟着标准化深度走），在全品类主数据工作台修改，那边有自己的复核。这一行的取值是下面“分品类披露粒度”那张表的汇总，按钮置灰并说明去哪里改。（T-M4-15 第二步时这一条连“品名以下查询的整周期”一行的后两格一起盖着；第三步把那一行整个挪到下面的 whole-default 名下，这一条只剩“最细规格粒度”一行。）',
    ref: 'contracts/openapi/sdp-biz-api.yaml 的 listParams（23 项里没有这一项）、listDisclosureGranularity；需求文档 PV-61、PV-63',
    async apply(proto, project) {
      await projectCellsToProto(proto, project, { pane: 'params', table: 0, keyCell: 1, cells: [2, 3, 5, 6], rows: ['最细规格粒度'] })
    },
  },
  {
    id: 'whole-default',
    scopes: ['page'],
    title: '“品名以下查询的整周期”这一块没有做。参数表里这一行：原型是全平台默认值（代号“全平台默认值”，取值和建议默认值“整旬”，说明写“这里定的是全平台默认值，改动走本页的变更单……”，“修改”能点），工程还是按大类配置的写法（代号“按大类配置”，取值“全部大类旬”，“修改”不可点，“最近修改”是“—”）。“分品类披露粒度”表“品名以下的整周期”一列：原型每格是“整旬”加“按默认值”或“单独设”的标签，工程是“整旬，不能配到日”。表下面原型多两段说明（“‘品名以下的整周期’两处都能改……”“默认值以后又改细时，随默认值变粗过的大类不跟着变细……”）',
    reason: '等 T-M4-25 的接口，第三步第二段。业务方已确认整周期是全平台默认值、在本页提交变更单、各大类可以单独设且不得比默认值更细（OQ-324）；后端在 T-M4-25，还没有合并进主干。在那以前工程维持原来的样子，不照着还没有的接口猜。这一条只盖这三处：参数表的这一行、粒度表的这一列、表下面的这两段话。原型这一行说明长、高 60 像素，粒度表每行的标签让表高出 11 像素，下面的“价格类参数”“分品类披露粒度”和页签卡片跟着下移，也记在这一条名下。',
    ref: 'docs/dev/progress/open-questions.md 的 OQ-324、OQ-350、OQ-351；docs/dev/tasks/M4.md 的 T-M4-25、T-M4-15“第三步分两段”；7D2 线第三步的任务说明',
    async apply(proto, project) {
      await projectCellsToProto(proto, project, { pane: 'params', table: 0, keyCell: 1, cells: [1, 2, 3, 4, 5, 6], rows: ['品名以下查询的整周期'] })
      await projectCellsToProto(proto, project, { pane: 'params', table: 2, keyCell: 1, cells: [5] })
      await proto.evaluate(() => {
        for (const el of Array.from(document.querySelectorAll('.stp-content #pane-params > .small'))) {
          const text = (el.textContent || '').trim()
          if (text.startsWith('“品名以下的整周期”两处都能改') || text.startsWith('默认值以后又改细时，随默认值变粗过的大类不跟着变细')) el.remove()
        }
      })
    },
  },
  {
    id: 'grain-mask-column',
    scopes: ['page'],
    title: '“分品类披露粒度”表最后一列“近 30 日量指标屏蔽率”：原型是示例数（6.8%……41.2%），工程是“—”；表下面工程多一行说明',
    reason: '屏蔽率的统计还没有接口（同“指标卡”那一条）。列照原型留着，数等接口；多的一行说明写的是这一列等接口、以及上面两行按大类配置的参数去哪里改。',
    ref: 'contracts/openapi/sdp-biz-api.yaml 的 DisclosureGranularity（没有屏蔽率）；T-M4-15 汇报“没解决的问题”',
    async apply(proto, project) {
      await projectCellsToProto(proto, project, { pane: 'params', table: 2, keyCell: 1, cells: [8] })
      await project.evaluate(() => document.querySelector('.stp-content #pane-params [data-role="grain-wait"]')?.remove())
    },
  },
  {
    id: 'grain-nine-categories',
    scopes: ['page'],
    title: '“分品类披露粒度”表工程多一行“配套辅材”：原型这张表只有 8 个钢材大类，工程是接口给的全部 9 个大类',
    reason: '分品类披露粒度的接口给出全部大类，配套辅材（非钢材，按数量统计）也有自己的披露粒度。“全品类主数据工作台”的比对里登记过同一件事。多一行，表格和卡片高 49 像素。',
    ref: 'e2e/parity/content/admin-master-category.known.ts 里“配套辅材”那一条；frontend/src/mock/handlers/disclosure.ts',
    async apply(_proto, project) {
      await dropRows(project, 'params', 2, ['配套辅材'])
    },
  },
  {
    id: 'history-name',
    scopes: ['tab-history'],
    title: '变更历史 CHG-20261013-01 的参数名：原型的示例写“价格单元格最小有价企业数（k_价）”，工程写“价格单元格最小有价企业数”',
    reason: '原型变更历史的参数名是示例数据里手写的，这一条带了代号；工程用的是参数表里的名称（和原型的参数表、待复核列表里的写法一样）。名称短了不折行，这一行矮 20 像素。',
    ref: 'docs/prototype/admin/privacy-params.html 的 history 示例数据和 params 的 name；frontend/src/views/admin/privacy-params/text.ts',
    async apply(proto, project) {
      const name = await project.evaluate(() => {
        const tr = Array.from(document.querySelectorAll('.stp-content #pane-history .el-table__body tr.el-table__row')).find((r) => (r.querySelector('td')?.textContent || '').trim() === 'CHG-20261013-01')
        return tr?.querySelector('td:nth-child(2) b')?.textContent ?? null
      })
      if (name === null) return
      await proto.evaluate((n) => {
        const tr = Array.from(document.querySelectorAll('.stp-content #pane-history .el-table__body tr.el-table__row')).find((r) => (r.querySelector('td')?.textContent || '').trim() === 'CHG-20261013-01')
        const b = tr?.querySelector('td:nth-child(2) b')
        if (b) b.textContent = n
      }, name)
    },
  },
  {
    id: 'tests-no-api',
    scopes: ['tab-tests'],
    title: '“反推测试用例集”页签里的执行数据：原型是示例（用例总条数、每类的用例数、上次执行时间、“通过 n / n”、后来增补的各类写“新增，未执行”、V0.26 修订了期望的“分组差分”写“期望已改，未执行”、四条执行记录、引擎版本 v1.8.2、参数版本 V1.3、闸口状态“未开放”），工程是“—”，执行记录写“还没有接口”，表下面多一行说明',
    reason: '用例集的执行由 T-M4-13、T-M4-14 做，现在没有接口；价格闸口的状态由价格数据管控那边的任务给。各类用例的类别、典型用例、期望结果是需求文档里的清单，照原型列出来了（原型多少类就多少类，两边一样，原样比过）。后来增补的、期望改过的各类工程也写“—”，不写“新增，未执行”“期望已改，未执行”：有没有执行过要等接口说。这一条抹的还是每一行的“用例数”“上次执行时间”“结果”三格，原型的清单从 28 类加到 39 类，盖住的格子跟着多了 11 行。',
    ref: 'contracts/openapi/sdp-biz-api.yaml（没有用例集的接口）；docs/dev/tasks 里 T-M4-13、T-M4-14；frontend/tests/views/privacy-params.units.test.ts 里用例清单和原型逐条对过',
    async apply(proto, project) {
      await copyHtml(project, proto, '.stp-content #pane-tests .run-bar > div > span.small.muted')
      await copyHtml(project, proto, '.stp-content #pane-tests .run-bar > span.small')
      await projectCellsToProto(proto, project, { pane: 'tests', table: 0, keyCell: 2, cells: [5, 6, 7] })
      await copyHtml(project, proto, '.stp-content #pane-tests table.plain-table > tbody')
      await project.evaluate(() => document.querySelector('.stp-content #pane-tests [data-role="tests-wait"]')?.remove())
      await proto.evaluate(() => {
        const bs = document.querySelectorAll('.stp-content #pane-tests .tip-box.small b')
        const gate = bs[bs.length - 1]
        if (gate) gate.textContent = '—'
      })
    },
  },
  {
    id: 'mask-no-api',
    scopes: ['tab-mask'],
    title: '“屏蔽率监控”页签：原型画了两张图（按大类的屏蔽单元格比例、全平台屏蔽率趋势）和一张 6 行的表（屏蔽率最高的“地区 × 大类”组合），工程在图的位置写“屏蔽率的统计还没有接口”，表是空的；右下“说明”里原型多一句“上游价格功能闸口当前未开放……”',
    reason: '屏蔽率的统计（按大类、按周、按“地区 × 大类”）还没有接口，也还没有任务认领（记在待确认问题里）。四个区块、标题、表头、说明照原型画出来了，图和行等接口。最后一句话要用价格闸口的状态，现在也没有接口，不写。表是空的，第二排矮 46 像素。',
    ref: 'contracts/openapi/sdp-biz-api.yaml（没有屏蔽率统计的接口）；T-M4-15 汇报“没解决的问题”',
    async apply(proto, project) {
      /* 两张图的位置：两边都换成一块一样大的空白（原型的图是画布，工程是一段说明，没有可以互相抄的内容） */
      const blank = (): void => {
        const cells = Array.from(document.querySelectorAll('.stp-content #pane-mask > .grid')).flatMap((g) => Array.from(g.children))
        for (const cell of cells.slice(0, 2)) {
          const box = Array.from(cell.children).find((el) => !el.classList.contains('grp-title')) as HTMLElement | undefined
          if (!box) continue
          const empty = document.createElement('div')
          empty.style.height = '300px'
          box.replaceWith(empty)
        }
      }
      await proto.evaluate(blank)
      await project.evaluate(blank)
      /* 表：两边都只留表头 */
      const headerOnly = (): void => {
        const table = document.querySelector<HTMLElement>('.stp-content #pane-mask .el-table')
        if (!table) return
        table.querySelectorAll('.el-table__body tr.el-table__row, .el-table__empty-block').forEach((el) => el.remove())
        const body = table.querySelector<HTMLElement>('.el-table__body-wrapper')
        if (body) body.style.display = 'none'
        for (const el of [table, table.querySelector<HTMLElement>('.el-table__inner-wrapper')]) if (el) el.style.height = 'auto'
      }
      await proto.evaluate(headerOnly)
      await project.evaluate(headerOnly)
      await proto.evaluate(() => {
        const tip = document.querySelector('.stp-content #pane-mask .tip-box.blue')
        const nodes = Array.from(tip ? tip.childNodes : [])
        const at = nodes.findIndex((n) => n.nodeType === Node.TEXT_NODE && (n.nodeValue || '').includes('上游价格功能闸口当前'))
        if (at < 0) return
        nodes[at].nodeValue = (nodes[at].nodeValue || '').replace(/上游价格功能闸口当前\s*$/, '')
        nodes.slice(at + 1).forEach((n) => n.remove())
      })
    },
  },
  {
    id: 'today',
    scopes: ['tab-pending', 'tab-queue', 'dialog-edit', 'dialog-both', 'dialog-notice', 'dialog-revoke'],
    title: '日期：原型把“今天”写死成 2026-11-24，工程用真实的今天。弹窗里默认的生效日期、日期下面说明里的两个日期、“系统将于某天发送公告”的日期，那条待复核的示例变更（CHG-20261123-01）的提交时间、生效时间、公告发出日、复核时间，两边不是同一天',
    reason: '两边的算法是一样的，只是“今天”不同：默认生效日期都是今天加提前公告天数再加 3 天、最早可选再加 1 天（关掉提前公告的提前天数按 0 算），公告日期都是生效时间减提前公告天数；示例变更原型写的是 2026-11-23 提交、2026-12-03 生效、2026-11-26 发公告，mock 把这几个日子换成离真实的今天同样远的（昨天提交、今天加 9 天生效、今天加 2 天发公告），不多留也不少留。只把原型里的日期换成工程的，别的字不动。',
    ref: 'frontend/src/views/admin/privacy-params/model.ts 的 newCommonForm、defaultDate、earliestDate、noticeDate；frontend/src/mock/handlers/params.ts 的 shifted；原型 admin/privacy-params.html 的 M.TODAY、effDef、effMin',
    async apply(proto, project) {
      /* 页签里的表 */
      await projectDatesToProto(proto, project, '.stp-content #pane-pending .el-table__body, .stp-content #pane-queue .el-table__body')
      /* 弹窗：日期输入框的值、各处文字里的日期 */
      const eff = await project.evaluate(() => {
        const dialogs = Array.from(document.querySelectorAll<HTMLElement>('.el-overlay .el-dialog')).filter((d) => d.getBoundingClientRect().width > 0)
        return dialogs[dialogs.length - 1]?.querySelector<HTMLInputElement>('.el-date-editor input')?.value ?? null
      })
      if (eff !== null) {
        await proto.evaluate((v) => {
          const dialogs = Array.from(document.querySelectorAll<HTMLElement>('.el-overlay .el-dialog')).filter((d) => d.getBoundingClientRect().width > 0)
          const input = dialogs[dialogs.length - 1]?.querySelector<HTMLInputElement>('.el-date-editor input')
          if (input) input.value = v
        }, eff)
      }
      await projectDatesToProto(proto, project, '.tip-box, .el-descriptions, .notice-paper', true)
      /* 生效日期下面那一行说明里的“默认某天、最早可选某天” */
      await projectDatesToProto(proto, project, '.el-form .el-form-item__content > .small.muted', true)
    },
  },
  {
    id: 'downstream-count',
    scopes: ['dialog-edit', 'dialog-both', 'dialog-notice', 'dialog-revoke'],
    title: '弹窗里“全部 21,386 家下游企业”“全部已入驻下游企业（21,386 家）”：原型是示例数，工程是“—”',
    reason: '已入驻下游企业的家数现在没有运营后台能用的统计接口，工程写“—”（鼠标停上去说明）。公告预览里这一格的字短了，四个格子的宽度跟着重新分。',
    ref: 'contracts/openapi/sdp-biz-api.yaml（参数中心的接口不带下游企业数）；T-M4-15 汇报“没解决的问题”',
    async apply(proto) {
      await replaceDialogText(proto, '.tip-box, .el-descriptions', '21,386', '—')
    },
  },
]

/** 没有解释的差异：现在没有。以后有了，一条一条写在这里，写清楚打算怎么办 */
export interface OpenDifference {
  where: string
  key: string
  prop: string
  note: string
}

export const OPEN_DIFFERENCES: OpenDifference[] = []

/** 抹平以后按像素再比一遍的区块（“部分:区块”）：全部十二个 */
export const PIXEL_REGIONS: string[] = [
  'page:标题区',
  'page:指标卡',
  'page:参数配置',
  'tab-pending:页签：待复核变更',
  'tab-queue:页签：待生效变更',
  'tab-history:页签：变更历史',
  'tab-tests:页签：反推测试用例集',
  'tab-mask:页签：屏蔽率监控',
  'dialog-edit:弹窗：修改参数',
  'dialog-both:弹窗：一起改',
  'dialog-notice:弹窗：参数变更公告预览',
  'dialog-revoke:弹窗：生效前撤销',
]

/** 没有放进比对的不同：现在没有。
 * （“修改参数”弹窗里变更既不算收紧也不算放宽时的那句提示，比的是调大 k 的弹窗，量不到；OQ-465 确认以后原型和工程写的是同一句话，
 *  frontend/tests/views/privacy-params.test.ts“修改参数”一组里对着原型逐字比。） */
export const NOT_MEASURED: { title: string; ref: string }[] = []
