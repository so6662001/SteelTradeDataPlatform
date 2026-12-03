/* PG-O11 防反推参数：页面内容与原型（docs/prototype/admin/privacy-params.html）的并排比对。
 * 外壳（侧栏、页头、标题、页脚）由 ../pages.spec.ts 比，这里比内容区（标题区、指标卡、六个页签）和四个弹窗：
 *   1. 逐区块原样各截一张图（原型、工程），留作对照；
 *   2. 量两边每个元素的文字、位置、尺寸和计算样式，逐项对比（admin-privacy-params.measure.ts）；
 *   3. 把已知的、有意的差异一条一条抹平，看每一条造成了哪些不同（admin-privacy-params.known.ts）；
 *   4. 全部抹平以后还剩下的是没有解释的差异；这时把内容应该一模一样的区块和弹窗按像素再比一遍。
 * 没有解释的差异必须和 OPEN_DIFFERENCES 里登记的一模一样，否则不通过。
 * 办法和代码照“地区与仓库”的那一份（admin-master-region.spec.ts）。
 *
 * 两边都是“能操作的人”看到的样子：原型打开时的操作人是林若彤（运营主管，只读），先用标题区的下拉切到周明轩（超级管理员）；
 * 工程以超级管理员打开。只读、没有权限两种样子由 e2e/tests/privacy-params.spec.ts 和组件测试走，不在这里比。
 * “待生效变更”页签和“生效前撤销”弹窗要先有一条待生效的变更：两边都把那条待复核的示例变更复核通过。
 * 原型的“今天”正好是这张变更单的公告发出日，复核通过以后公告就算已发出；工程的 mock 给它多留了 3 天
 * （后端按时刻比，不多留就复核不了），所以工程这边复核通过以后把浏览器的时钟拨到公告发出那一天、重新打开页面，
 * 两边比的都是“已复核、待生效、公告已发出”的样子。“公告还没发出”的样子由 e2e/tests 和组件测试走。
 *
 * 结果写到 <PARITY_OUT>/admin-privacy-params/（默认 e2e/out/parity/admin-privacy-params/）。
 * 留作验收证据的那一份（只生成这一个页面的）：
 *   PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-privacy-params */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../../support/env'
import { devState, pagePath } from '../../support/registry'
import { RECT_TOLERANCE, diffId, diffShell, type Diff } from '../diff'
import type { Measured } from '../measure'
import { KNOWN_DIFFERENCES, NOT_MEASURED, OPEN_DIFFERENCES, PIXEL_REGIONS, type Scope } from './admin-privacy-params.known'
import { measureParamsDialog, measureParamsPage } from './admin-privacy-params.measure'
import { comparePixels } from './pixels'

const NAME = 'admin-privacy-params'
const OUT = join(PARITY_OUT, NAME)
const PROTO_FILE = 'docs/prototype/admin/privacy-params.html'
const PROJECT_PATH = pagePath('admin', 'privacy-params')

interface PixelRow {
  region: string
  protoSize: string
  projectSize: string
  differing: number
  clearlyDiffering: number
  maxDelta: number
  total: number
  box: string | null
  diffImage: string | null
}

interface PartResult {
  scope: Scope
  title: string
  /** 进入这个状态的办法（两边一样） */
  how: string
  screenshots: { block: string; proto: string; project: string }[]
  elements: { proto: number; project: number }
  compared: number
  /** 原样量出来的差异；step 是解释它的那一条已知差异的 id，null 表示全部抹平以后它还在 */
  diffs: (Diff & { step: string | null })[]
  /** 抹平过程中才冒出来、到最后还在的差异 */
  late: Diff[]
  pixels: PixelRow[]
}

const results: PartResult[] = []
let browserName = ''

mkdirSync(join(OUT, 'screenshots'), { recursive: true })

async function settle(page: Page): Promise<void> {
  await page.evaluate(async () => {
    await document.fonts.ready
    await new Promise<void>((r) => requestAnimationFrame(() => requestAnimationFrame(() => r())))
  })
}

const tabCard = (page: Page): Locator => page.locator('.stp-content > .card').first()
const paramRow = (page: Page, name: string): Locator => page.locator('#pane-params .el-table__body tr.el-table__row').filter({ has: page.locator(`.p-name b:text-is("${name}")`) })
const openDialog = (page: Page): Locator => page.locator('.el-overlay:visible .el-dialog').last()

/** 那条待复核的示例变更 */
const SEED_NO = 'CHG-20261123-01'
/** mock 给示例变更的生效时间多留的天数（frontend/src/mock/handlers/params.ts 的 MOCK_REVIEW_MARGIN_DAYS）：过了这么多天公告才发出 */
const MOCK_REVIEW_MARGIN_DAYS = 3
const DAY = 24 * 60 * 60 * 1000

/** 工程的页面每次打开以后：等数据出来，把只在开发模式出现的两个面板和吸顶的顶栏藏起来 */
async function projectReady(project: Page): Promise<void> {
  await expect(project.locator('#pane-params [data-table="vol"] .el-table__body tr.el-table__row')).toHaveCount(15)
  await expect(project.locator('#pane-params [data-table="grain"] .el-table__body tr.el-table__row').first()).toBeVisible()
  await expect(project.locator('.stp-page-head .actions button')).toHaveCount(2)
  await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; } .stp-header { visibility: hidden !important; }' })
}

/** 打开两边的页面：原型打开以后切到周明轩（超级管理员），停在“参数配置”页签；工程以超级管理员打开 */
async function openBoth(context: BrowserContext, project: Page): Promise<Page> {
  /* 超级管理员：修改、复核的按钮都看得到（原型画的是能操作的人看到的样子） */
  const state = devState({ portal: 'admin', role: 'OP_SUPER' })
  await project.addInitScript(
    ([s]) => {
      window.localStorage.setItem('stp-dev-session', s)
      /* 参数中心的 mock 按“mock 的会话”判断是不是运营后台的人 */
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
    },
    [JSON.stringify(state)] as const,
  )
  await project.goto(PROJECT_PATH, { waitUntil: 'networkidle' })
  /* 外壳的顶栏是吸在窗口顶上的：页签卡片比窗口高，截图时顶栏会盖住卡片的最上面一截（页签条）。
   * 顶栏由外壳的比对（../pages.spec.ts）比，这里两边都把它藏起来（位置还占着，不影响内容区的位置和尺寸）。 */
  await projectReady(project)

  const proto = await context.newPage()
  await proto.goto(`${PROTOTYPE_URL}/admin/privacy-params.html`, { waitUntil: 'networkidle' })
  await expect(proto.locator('#pane-params .el-table').first().locator('.el-table__body tr.el-table__row')).toHaveCount(15)
  /* 原型打开时的操作人是只读的林若彤：切到周明轩（超级管理员），“修改”“一起改”“通过”这些按钮才点得了 */
  const who = proto.locator('.stp-content .stp-page-head .actions .el-dropdown button')
  await who.click()
  await proto.locator('.el-dropdown-menu:visible .el-dropdown-menu__item', { hasText: '周明轩（超级管理员）' }).click()
  await expect(who).toContainText('当前操作人：周明轩（超级管理员）')
  await expect(proto.locator('.el-dropdown-menu:visible')).toHaveCount(0)
  await proto.addStyleTag({ content: '.stp-header { visibility: hidden !important; }' })
  await settle(proto)
  await settle(project)
  return proto
}

/** 两边都切到某个页签 */
async function switchTab(proto: Page, project: Page, name: string): Promise<void> {
  for (const p of [proto, project]) {
    await p.locator(`.stp-content #tab-${name}`).click()
    await expect(p.locator(`.stp-content #pane-${name}`)).toBeVisible()
  }
  /* 页签下面那条线滑过去有动画；屏蔽率页签里原型的图是页签第一次打开才画的 */
  await proto.waitForTimeout(700)
  await settle(proto)
  await settle(project)
}

/** 两边都把那条待复核的示例变更复核通过；工程这边再把时钟拨到公告发出那一天、重新打开页面（为什么见文件开头） */
async function approveSeed(proto: Page, project: Page): Promise<void> {
  for (const p of [proto, project]) {
    await p.locator('.stp-content #tab-pending').click()
    const row = p.locator('.stp-content #pane-pending .el-table__body tr.el-table__row').filter({ hasText: SEED_NO })
    await row.getByRole('button', { name: '通过', exact: true }).click()
    await p.locator('.el-message-box:visible button', { hasText: '确认通过' }).click()
    await expect(row).toHaveCount(0)
  }
  await project.clock.setFixedTime(Date.now() + MOCK_REVIEW_MARGIN_DAYS * DAY)
  await project.reload({ waitUntil: 'networkidle' })
  await projectReady(project)
  await switchTab(proto, project, 'queue')
  for (const p of [proto, project]) {
    const row = p.locator('.stp-content #pane-queue .el-table__body tr.el-table__row').filter({ hasText: SEED_NO })
    await expect(row).toContainText('已发出')
    /* 复核通过的提示条浮在页面最上面，等它收起来再截图 */
    await expect(p.locator('.el-message')).toHaveCount(0, { timeout: 15_000 })
  }
}

async function shoot(part: PartResult, block: string, file: string, proto: Locator, project: Locator): Promise<void> {
  const shot = { block, proto: `screenshots/${file}.prototype.png`, project: `screenshots/${file}.project.png` }
  await proto.screenshot({ path: join(OUT, shot.proto), animations: 'disabled' })
  await project.screenshot({ path: join(OUT, shot.project), animations: 'disabled' })
  part.screenshots.push(shot)
}

/** 原样量一遍，再一条一条抹平已知的差异，记下每一条解释了哪些 */
async function compare(part: PartResult, proto: Page, project: Page, measureFn: () => Measured[]): Promise<void> {
  const measure = async (): Promise<{ proto: Measured[]; project: Measured[] }> => {
    await settle(proto)
    await settle(project)
    return { proto: await proto.evaluate(measureFn), project: await project.evaluate(measureFn) }
  }
  /* 鼠标挪开，免得停在某一行、某个按钮上（悬停的底色不一样） */
  for (const p of [proto, project]) await p.mouse.move(2, 2)
  await proto.waitForTimeout(300)
  const m0 = await measure()
  const first = diffShell(m0.proto, m0.project)
  const original = new Map(first.diffs.map((d) => [diffId(d), d]))
  const explained = new Map<string, string>()
  let current = first.diffs
  for (const known of KNOWN_DIFFERENCES) {
    if (!known.scopes.includes(part.scope)) continue
    await known.apply(proto, project)
    const m = await measure()
    const next = diffShell(m.proto, m.project).diffs
    const still = new Set(next.map(diffId))
    for (const d of current) {
      const id = diffId(d)
      if (!still.has(id) && original.has(id) && !explained.has(id)) explained.set(id, known.id)
    }
    current = next
  }
  const remaining = new Set(current.map(diffId))
  part.elements = { proto: m0.proto.length, project: m0.project.length }
  part.compared = first.compared
  part.diffs = first.diffs.map((d) => ({ ...d, step: remaining.has(diffId(d)) ? null : (explained.get(diffId(d)) ?? '（被别的差异带出来的，抹平过程中消失）') }))
  part.late = current.filter((d) => !original.has(diffId(d)))
  /* 量得出来才算数 */
  expect(m0.proto.length, '原型量到的元素个数').toBeGreaterThan(10)
  expect(m0.project.length, '工程量到的元素个数').toBeGreaterThan(10)
}

async function pixels(part: PartResult, context: BrowserContext, regions: [string, string, Locator, Locator][]): Promise<void> {
  const helper = await context.newPage()
  for (const [region, file, a, b] of regions) {
    const r = await comparePixels(helper, await a.screenshot({ animations: 'disabled' }), await b.screenshot({ animations: 'disabled' }))
    const path = `pixel-diff/${file}.png`
    rmSync(join(OUT, path), { force: true })
    if (r.diff) {
      mkdirSync(join(OUT, 'pixel-diff'), { recursive: true })
      writeFileSync(join(OUT, path), Buffer.from(r.diff, 'base64'))
    }
    part.pixels.push({ region, protoSize: r.sizeA, projectSize: r.sizeB, differing: r.differing, clearlyDiffering: r.clearly, maxDelta: r.maxDelta, total: r.total, box: r.box, diffImage: r.diff ? path : null })
  }
  await helper.close()
}

const newPart = (scope: Scope, title: string, how: string): PartResult => ({ scope, title, how, screenshots: [], elements: { proto: 0, project: 0 }, compared: 0, diffs: [], late: [], pixels: [] })

test.describe.configure({ mode: 'serial' })

/** 抹平以后内容应该一模一样的区块，按像素再比（哪些区块在 known.ts 的 PIXEL_REGIONS 里，各自写了为什么别的不比） */
async function pixelsOf(part: PartResult, context: BrowserContext, proto: Page, project: Page, regions: [string, string, Locator, Locator][]): Promise<void> {
  /* 抹平是直接改画面里的文字。浏览器只重画它认为变了的那一块，字的边缘往外渗的一个像素（屏幕字体的彩色描边）不在里面，
   * 会留着改之前的样子：指标卡里把“12.4”换成“—”以后，“—”左边那一个像素原型是白的、工程带一点颜色（试过：强制重画以后两边一个像素都不差）。
   * 所以按像素比之前两边都把内容区整个重画一遍。 */
  for (const p of [proto, project]) {
    await p.evaluate(() => {
      for (const el of Array.from(document.querySelectorAll<HTMLElement>('.stp-content, .el-overlay .el-dialog'))) {
        if (el.getBoundingClientRect().width === 0) continue
        const top = document.scrollingElement?.scrollTop ?? 0
        el.style.display = 'none'
        void el.offsetHeight
        el.style.display = ''
        if (document.scrollingElement) document.scrollingElement.scrollTop = top
      }
    })
    await p.waitForTimeout(300)
  }
  await pixels(part, context, regions.filter(([block]) => PIXEL_REGIONS.includes(`${part.scope}:${block}`)))
}

test('页面内容：标题区、指标卡、“参数配置”页签', async ({ context, page: project, browser }) => {
  test.setTimeout(150_000)
  browserName = `${browser.browserType().name()} ${browser.version()}`
  const proto = await openBoth(context, project)
  const part = newPart('page', '页面内容：标题区、指标卡、“参数配置”页签', '原型：打开页面。工程：以超级管理员打开页面。')

  const blocks: [string, string, (p: Page) => Locator][] = [
    ['标题区', '01-page-head', (p) => p.locator('.stp-content .stp-page-head')],
    ['指标卡', '02-stat-cards', (p) => p.locator('.stp-content > .grid.c4')],
    ['参数配置', '03-tab-params', (p) => tabCard(p)],
  ]
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))

  await compare(part, proto, project, measureParamsPage)
  await pixelsOf(part, context, proto, project, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-page.json'), JSON.stringify(part, null, 1) + '\n')
})

const APPROVED_HOW = `两边都先把待复核的示例变更（${SEED_NO}）复核通过；工程这边再把浏览器的时钟拨到这张变更单的公告发出那一天（${MOCK_REVIEW_MARGIN_DAYS} 天后）、重新打开页面（原型的“今天”就是公告发出日，工程的 mock 多留了 ${MOCK_REVIEW_MARGIN_DAYS} 天）。`

const TABS: { scope: Scope; name: string; title: string; file: string; approved?: boolean }[] = [
  { scope: 'tab-pending', name: 'pending', title: '页签：待复核变更', file: '04-tab-pending' },
  { scope: 'tab-queue', name: 'queue', title: '页签：待生效变更', file: '11-tab-queue', approved: true },
  { scope: 'tab-history', name: 'history', title: '页签：变更历史', file: '05-tab-history' },
  { scope: 'tab-tests', name: 'tests', title: '页签：反推测试用例集', file: '06-tab-tests' },
  { scope: 'tab-mask', name: 'mask', title: '页签：屏蔽率监控', file: '07-tab-mask' },
]

for (const t of TABS) {
  test(t.title, async ({ context, page: project }) => {
    test.setTimeout(120_000)
    const proto = await openBoth(context, project)
    const part = newPart(t.scope, t.title, `${t.approved ? APPROVED_HOW : ''}两边都点“${t.title.replace('页签：', '')}”页签。`)
    if (t.approved) await approveSeed(proto, project)
    await switchTab(proto, project, t.name)
    await shoot(part, t.title, t.file, tabCard(proto), tabCard(project))
    await compare(part, proto, project, measureParamsPage)
    await pixelsOf(part, context, proto, project, [[t.title, t.file, tabCard(proto), tabCard(project)]])
    results.push(part)
    writeFileSync(join(OUT, `data-${t.scope}.json`), JSON.stringify(part, null, 1) + '\n')
  })
}

const DIALOGS: { scope: Scope; title: string; file: string; how: string; approved?: boolean; open(p: Page): Promise<void> }[] = [
  {
    scope: 'dialog-edit',
    title: '弹窗：修改参数',
    file: '08-dialog-edit',
    how: '点“价格单元格最小有价企业数”一行的“修改”。',
    open: (p) => paramRow(p, '价格单元格最小有价企业数').locator('button', { hasText: '修改' }).click(),
  },
  {
    scope: 'dialog-both',
    title: '弹窗：一起改',
    file: '09-dialog-both',
    how: '点“量指标参数”标题右边的“一起改：k、k_价、最小回补批量”。',
    open: (p) => p.locator('#pane-params .grp-title button', { hasText: '一起改' }).click(),
  },
  {
    scope: 'dialog-notice',
    title: '弹窗：参数变更公告预览',
    file: '10-dialog-notice',
    how: '点标题区的“参数变更公告预览”（看的是第一条待复核的变更）。',
    open: (p) => p.locator('.stp-page-head .actions button', { hasText: '参数变更公告预览' }).click(),
  },
  {
    scope: 'dialog-revoke',
    title: '弹窗：生效前撤销',
    file: '12-dialog-revoke',
    how: `${APPROVED_HOW}两边都在“待生效变更”页签点这张变更单的“生效前撤销”。`,
    approved: true,
    open: (p) => p.locator('.stp-content #pane-queue .el-table__body tr.el-table__row').filter({ hasText: SEED_NO }).getByRole('button', { name: '生效前撤销' }).click(),
  },
]

for (const d of DIALOGS) {
  test(d.title, async ({ context, page: project }) => {
    test.setTimeout(150_000)
    const proto = await openBoth(context, project)
    const part = newPart(d.scope, d.title, d.how)
    if (d.approved) await approveSeed(proto, project)
    for (const p of [proto, project]) {
      await d.open(p)
      await expect(openDialog(p)).toBeVisible()
      /* 等弹窗打开的动画走完，位置才是最终的 */
      await p.waitForTimeout(500)
    }
    await shoot(part, d.title, d.file, openDialog(proto), openDialog(project))
    await compare(part, proto, project, measureParamsDialog)
    /* 弹窗的高度不是整数，截图最下面一行透出后面的页面；页面内容在前面比过，这里把它藏起来只比弹窗 */
    for (const p of [proto, project]) await p.addStyleTag({ content: '.stp-shell { visibility: hidden !important; } .el-overlay { visibility: visible; }' })
    await pixelsOf(part, context, proto, project, [[d.title, d.file, openDialog(proto), openDialog(project)]])
    results.push(part)
    writeFileSync(join(OUT, `data-${d.scope}.json`), JSON.stringify(part, null, 1) + '\n')
  })
}

interface Unexplained {
  where: string
  key: string
  prop: string
  proto: string
  project: string
}

const cell = (v: string, max = 90): string => {
  const s = v.length > max ? v.slice(0, max) + '…' : v
  return s.replace(/\|/g, '\\|').replace(/\n/g, ' ') || '（空）'
}

function collectUnexplained(): Unexplained[] {
  const out: Unexplained[] = []
  for (const r of results) {
    const push = (where: string, d: Diff): void => void out.push({ where, key: d.key, prop: d.prop, proto: d.proto, project: d.project })
    for (const d of r.diffs) if (d.step === null) push(r.title, d)
    for (const d of r.late) push(r.title, d)
    for (const p of r.pixels) {
      if (p.protoSize !== p.projectSize) push(`${r.title} · 像素`, { key: p.region, prop: '截图尺寸', proto: p.protoSize, project: p.projectSize })
      else if (p.clearlyDiffering > 0) push(`${r.title} · 像素`, { key: p.region, prop: '明显不同的像素数', proto: '0', project: String(p.clearlyDiffering) })
    }
  }
  return out
}

function render(unexplained: Unexplained[]): string {
  const lines: string[] = []
  const w = (...s: string[]): void => void lines.push(...s)
  const total = results.reduce((n, r) => n + r.compared, 0)
  const raw = results.reduce((n, r) => n + r.diffs.length, 0)
  const explained = results.reduce((n, r) => n + r.diffs.filter((d) => d.step !== null).length, 0)

  w('# PG-O11 防反推参数：页面内容与原型的并排比对', '')
  w('这份清单由 `e2e/parity/content/admin-privacy-params.spec.ts` 生成，不要手改。重新生成（只生成这一个页面的）：', '')
  w('```bash', 'cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-privacy-params', '```', '')
  w(`- 原型：\`${PROTO_FILE}\`；工程：\`${PROJECT_PATH}\`（开发服务器，接口走前端的 mock，mock 的示例数据是原型页面上的那些）`)
  w(`- 浏览器：${browserName}，视口 1440×900；两边都是超级管理员看到的样子（能看到全部按钮）：原型先用标题区的下拉切到周明轩（超级管理员），工程以超级管理员打开。只读、没有权限两种样子不在这里比，由 \`e2e/tests/privacy-params.spec.ts\` 和组件测试走`)
  w(`- 位置和尺寸相差超过 ${RECT_TOLERANCE} 像素算不同；位置是相对于所在区块（弹窗）左上角的`)
  w('- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`', '')

  w('## 结论', '')
  w('| 比的部分 | 量到的元素（原型 / 工程） | 比了多少项 | 原样比不同的 | 已知差异解释掉的 | 没有解释的 |', '| --- | --- | --- | --- | --- | --- |')
  for (const r of results) {
    const left = r.diffs.filter((d) => d.step === null).length + r.late.length
    w(`| ${r.title} | ${r.elements.proto} / ${r.elements.project} | ${r.compared} | ${r.diffs.length} | ${r.diffs.length - r.diffs.filter((d) => d.step === null).length} | ${left} |`)
  }
  w(`| 合计 | | ${total} | ${raw} | ${explained} | ${unexplained.filter((u) => !u.where.includes('像素')).length} |`, '')
  w(
    unexplained.length === 0
      ? '**没有解释的差异：0 条。** 原样比出来的每一条不同都归到了下面“清单一”的某一条已知差异名下；抹平以后按像素比，没有明显不同的像素。'
      : `**没有解释的差异：${unexplained.length} 条**，见“清单二”。`,
    '',
  )

  w('## 逐区块截图对照', '', '原样截的图，没有做任何抹平。左边原型，右边工程。', '')
  for (const r of results) {
    w(`### ${r.title}`, '', `怎么到这个状态：${r.how}`, '')
    for (const s of r.screenshots) {
      if (r.screenshots.length > 1) w(`**${s.block}**`, '')
      w('| 原型 | 工程 |', '| --- | --- |', `| ![原型](${s.proto}) | ![工程](${s.project}) |`, '')
    }
  }
  w('## 清单一：已知的差异', '', '每一条是有意的，写明了原因和依据。“解释了几条”是把这一条抹平以后消失的不同的条数。', '')
  w('| 编号 | 差异 | 原因 | 依据 | 解释了几条 |', '| --- | --- | --- | --- | --- |')
  for (const k of KNOWN_DIFFERENCES) {
    const n = results.reduce((sum, r) => sum + r.diffs.filter((d) => d.step === k.id).length, 0)
    w(`| ${k.id} | ${cell(k.title, 400)} | ${cell(k.reason, 600)} | ${cell(k.ref, 300)} | ${n} |`)
  }
  const carried = results.reduce((sum, r) => sum + r.diffs.filter((d) => d.step !== null && !KNOWN_DIFFERENCES.some((k) => k.id === d.step)).length, 0)
  if (carried) w('', `另有 ${carried} 条是被上面的差异带出来的（抹平过程中先变了样、后来消失），逐条见各部分的数据文件。`)
  w('')
  for (const r of results) {
    const rows = r.diffs.filter((d) => d.step !== null)
    if (!rows.length) continue
    w(`<details><summary>${r.title}：已知差异解释掉的 ${rows.length} 条（点开看）</summary>`, '', '| 元素 | 哪一项 | 原型 | 工程 | 归到 |', '| --- | --- | --- | --- | --- |')
    for (const d of rows) w(`| ${cell(d.key, 60)} | ${d.prop} | ${cell(d.proto, 60)} | ${cell(d.project, 60)} | ${d.step} |`)
    w('', '</details>', '')
  }

  w('## 清单二：没有解释的差异', '')
  if (!unexplained.length) w('没有。', '')
  else {
    w('| 在哪里 | 元素 | 哪一项 | 原型 | 工程 | 登记的说明 |', '| --- | --- | --- | --- | --- | --- |')
    for (const u of unexplained) {
      const open = OPEN_DIFFERENCES.find((o) => o.where === u.where && o.key === u.key && o.prop === u.prop)
      w(`| ${u.where} | ${cell(u.key, 60)} | ${u.prop} | ${cell(u.proto)} | ${cell(u.project)} | ${open ? cell(open.note, 200) : '**没有登记**'} |`)
    }
    w('')
  }

  w('## 像素比对', '', '已知的差异抹平以后，把内容应该一模一样的区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列出，不算不同。', '')
  w('| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |', '| --- | --- | --- | --- | --- | --- | --- | --- |')
  for (const r of results) {
    for (const p of r.pixels) {
      w(`| ${r.title} | ${p.region} | ${p.protoSize} / ${p.projectSize} | ${p.differing} / ${p.total} | ${p.clearlyDiffering} | ${p.maxDelta} | ${p.box ?? '—'} | ${p.diffImage ? `[差异图](${p.diffImage})` : '—'} |`)
    }
  }
  w('', '三个区块、五个页签、四个弹窗都按像素比了。有示例数的地方（指标卡、参数表的几格、用例集的执行数据、屏蔽率的图和表）比的是抹平以后的样子：两边是同一份内容，比的是它周围的版面和样式有没有走样。', '')
  w('按像素比之前做了三件事，都只为了让截图比的是内容本身：', '')
  w('- 外壳的顶栏吸在窗口顶上，会盖住比窗口高的卡片的最上面一截；两边都把顶栏藏起来了（顶栏由外壳的比对比）。')
  w('- 抹平是直接改画面里的文字，浏览器只重画它认为变了的那一块，字的边缘渗出去的一个像素会留着改之前的样子；所以两边都把内容区整个重画了一遍再截图。')
  w('- 弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面；按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身。', '')

  w('## 没有放进比对的不同', '')
  for (const n of NOT_MEASURED) w(`- ${n.title}（${n.ref}）`)
  w('')
  return lines.join('\n')
}

test('汇总成差异清单：没有解释的差异必须和登记的一模一样', async () => {
  expect(results.map((r) => r.scope), '前面十部分都量过了').toEqual(['page', 'tab-pending', 'tab-queue', 'tab-history', 'tab-tests', 'tab-mask', 'dialog-edit', 'dialog-both', 'dialog-notice', 'dialog-revoke'])
  const unexplained = collectUnexplained()
  writeFileSync(join(OUT, 'content-parity.md'), render(unexplained))
  writeFileSync(
    join(OUT, 'content-parity.json'),
    JSON.stringify(
      {
        page: NAME,
        browser: browserName,
        viewport: { width: 1440, height: 900 },
        parts: results.map((r) => ({ scope: r.scope, title: r.title, elements: r.elements, compared: r.compared, rawDiffs: r.diffs.length, explained: r.diffs.filter((d) => d.step !== null).length, pixels: r.pixels })),
        known: KNOWN_DIFFERENCES.map((k) => ({ id: k.id, title: k.title, reason: k.reason, ref: k.ref, explained: results.reduce((n, r) => n + r.diffs.filter((d) => d.step === k.id).length, 0) })),
        unexplained,
        notMeasured: NOT_MEASURED,
      },
      null,
      1,
    ) + '\n',
  )

  const id = (d: { where: string; key: string; prop: string }): string => `${d.where} | ${d.key} | ${d.prop}`
  const got = unexplained.map(id).sort()
  const want = OPEN_DIFFERENCES.map(id).sort()
  expect(got, `没有解释的差异要和 admin-privacy-params.known.ts 的 OPEN_DIFFERENCES 一模一样。清单在 ${join(OUT, 'content-parity.md')}`).toEqual(want)
})
