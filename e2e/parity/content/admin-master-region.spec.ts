/* PG-O08 地区与仓库：页面内容与原型（docs/prototype/admin/master-region.html）的并排比对。
 * 外壳（侧栏、页头、标题、页脚）由 ../pages.spec.ts 比，这里比内容区的七个区块和三个弹窗：
 *   1. 逐区块原样各截一张图（原型、工程），留作对照；
 *   2. 量两边每个元素的文字、位置、尺寸和计算样式，逐项对比（admin-master-region.measure.ts）；
 *   3. 把已知的、有意的差异一条一条抹平，看每一条造成了哪些不同（admin-master-region.known.ts）；
 *   4. 全部抹平以后还剩下的是没有解释的差异；这时把内容应该一模一样的区块和弹窗按像素再比一遍。
 * 没有解释的差异必须和 OPEN_DIFFERENCES 里登记的一模一样，否则不通过。
 *
 * 结果写到 <PARITY_OUT>/admin-master-region/（默认 e2e/out/parity/admin-master-region/）。
 * 留作验收证据的那一份：PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../../support/env'
import { devState, pagePath } from '../../support/registry'
import { RECT_TOLERANCE, diffId, diffShell, type Diff } from '../diff'
import type { Measured } from '../measure'
import { KNOWN_DIFFERENCES, NOT_MEASURED, OPEN_DIFFERENCES, type Scope } from './admin-master-region.known'
import { measureRegionDialog, measureRegionPage } from './admin-master-region.measure'
import { comparePixels } from './pixels'

const NAME = 'admin-master-region'
const OUT = join(PARITY_OUT, NAME)
const PROTO_FILE = 'docs/prototype/admin/master-region.html'
const PROJECT_PATH = pagePath('admin', 'master-region')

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
const projectOnly: { title: string; file: string }[] = []
let browserName = ''

mkdirSync(join(OUT, 'screenshots'), { recursive: true })

async function settle(page: Page): Promise<void> {
  await page.evaluate(async () => {
    await document.fonts.ready
    await new Promise<void>((r) => requestAnimationFrame(() => requestAnimationFrame(() => r())))
  })
}

const card = (page: Page, title: string): Locator => page.locator('.stp-content .card').filter({ has: page.locator('.card-title > span', { hasText: title }) })
const warehouseRow = (page: Page, name: string): Locator => page.locator('.rg-wrap .el-table__body tr.el-table__row').filter({ has: page.locator(`.wh-name b:text-is("${name}")`) })
const openDialog = (page: Page): Locator => page.locator('.el-overlay:visible .el-dialog').last()

/** 打开两边的页面，走到同一个状态：江苏省展开、选中苏州市（原型打开时就是这样） */
async function openBoth(context: BrowserContext, project: Page): Promise<Page> {
  /* 超级管理员：改数据的按钮都看得到（原型画的是能操作的人看到的样子） */
  const state = devState({ portal: 'admin', role: 'OP_SUPER' })
  await project.addInitScript(
    ([s]) => {
      window.localStorage.setItem('stp-dev-session', s)
      /* 参数中心的 mock 按“mock 的会话”判断是不是运营后台的人（销售大区说明里的 k 从它那里取） */
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
    },
    [JSON.stringify(state)] as const,
  )
  await project.goto(PROJECT_PATH, { waitUntil: 'networkidle' })
  await expect(project.locator('.rg-tree .el-tree-node').first()).toBeVisible()
  await expect(project.locator('.stp-page-head .actions button')).toHaveCount(2)
  /* 只在开发模式出现的两个面板，比对时隐藏 */
  await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; }' })
  const node = (name: string): Locator => project.locator('.rg-tree .el-tree-node__content').filter({ has: project.locator(`.node > span:text-is("${name}")`) })
  await node('江苏省').click()
  await node('苏州市').click()
  await expect(node('相城区')).toBeVisible()
  await expect(project.locator('.rg-wrap .el-table__body tr.el-table__row')).toHaveCount(4)
  await expect(project.locator('.rg-wrap .card-title > span').nth(1)).toContainText('苏州市')

  const proto = await context.newPage()
  await proto.goto(`${PROTOTYPE_URL}/admin/master-region.html`, { waitUntil: 'networkidle' })
  await expect(proto.locator('.rg-wrap .el-table__body tr.el-table__row')).toHaveCount(4)
  /* 树展开有动画，等它走完 */
  await project.waitForTimeout(500)
  await settle(proto)
  await settle(project)
  return proto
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

test('页面内容：七个区块', async ({ context, page: project, browser }) => {
  test.setTimeout(120_000)
  browserName = `${browser.browserType().name()} ${browser.version()}`
  const proto = await openBoth(context, project)
  const part = newPart('page', '页面内容', '原型：打开页面（江苏省展开、选中苏州市）。工程：以超级管理员打开页面，点开江苏省、选中苏州市。')

  const blocks: [string, string, (p: Page) => Locator][] = [
    ['标题区', '01-page-head', (p) => p.locator('.stp-content .stp-page-head')],
    ['指标卡', '02-stat-cards', (p) => p.locator('.stp-content > .grid.c5')],
    ['行政区划、地区详情、标准仓库库', '03-region-warehouse', (p) => p.locator('.stp-content > .card').filter({ has: p.locator('.rg-wrap') })],
    ['仓库映射待确认队列', '04-mapping-queue', (p) => card(p, '仓库映射待确认队列')],
    ['上游自定义销售大区', '05-sales-zones', (p) => card(p, '上游自定义销售大区')],
    ['地区口径说明', '06-notes', (p) => card(p, '地区口径说明')],
    ['变更日志', '07-change-log', (p) => card(p, '变更日志')],
  ]
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))

  await compare(part, proto, project, measureRegionPage)
  /* 抹平以后内容应该一模一样的区块，按像素再比 */
  await pixels(
    part,
    context,
    blocks.filter(([block]) => block !== '指标卡' && block !== '行政区划、地区详情、标准仓库库').map(([block, file, of]) => [block, file, of(proto), of(project)]),
  )
  results.push(part)
  writeFileSync(join(OUT, 'data-page.json'), JSON.stringify(part, null, 1) + '\n')
})

const DIALOGS: { scope: Scope; title: string; file: string; how: string; open(p: Page): Promise<void> }[] = [
  {
    scope: 'dialog-new',
    title: '弹窗：新增标准仓库',
    file: '08-dialog-new',
    how: '点标题区的“新增标准仓库”。',
    open: (p) => p.locator('.stp-page-head .actions button', { hasText: '新增标准仓库' }).click(),
  },
  {
    scope: 'dialog-edit',
    title: '弹窗：编辑标准仓库',
    file: '09-dialog-edit',
    how: '点“苏州望亭库”一行的“编辑”。',
    open: (p) => warehouseRow(p, '苏州望亭库').locator('button', { hasText: '编辑' }).click(),
  },
  {
    scope: 'dialog-merge',
    title: '弹窗：合并重复仓库',
    file: '10-dialog-merge',
    how: '点“苏州望亭物流园库”（疑似重复）一行的“合并”，默认选中“苏州望亭库”。',
    open: async (p) => {
      await warehouseRow(p, '苏州望亭物流园库').locator('button', { hasText: '合并' }).click()
      await expect(openDialog(p).locator('.impact')).toBeVisible()
    },
  },
]

for (const d of DIALOGS) {
  test(d.title, async ({ context, page: project }) => {
    test.setTimeout(90_000)
    const proto = await openBoth(context, project)
    const part = newPart(d.scope, d.title, d.how)
    for (const p of [proto, project]) {
      await d.open(p)
      await expect(openDialog(p)).toBeVisible()
      /* 等弹窗打开的动画走完，位置才是最终的 */
      await p.waitForTimeout(500)
    }
    await shoot(part, d.title, d.file, openDialog(proto), openDialog(project))
    await compare(part, proto, project, measureRegionDialog)
    /* 弹窗的高度不是整数，截图最下面一行透出后面的页面；页面内容在第一部分比过，这里把它藏起来只比弹窗 */
    for (const p of [proto, project]) await p.addStyleTag({ content: '.stp-shell { visibility: hidden !important; } .el-overlay { visibility: visible; }' })
    await pixels(part, context, [[d.title, d.file, openDialog(proto), openDialog(project)]])
    results.push(part)
    writeFileSync(join(OUT, `data-${d.scope}.json`), JSON.stringify(part, null, 1) + '\n')
  })
}

test('工程自己设计的两个弹窗：截图留档（原型没有画，没有可比的）', async ({ context, page: project }) => {
  const proto = await openBoth(context, project)
  await proto.close()
  const shot = async (title: string, file: string): Promise<void> => {
    await project.waitForTimeout(500)
    await openDialog(project).screenshot({ path: join(OUT, `screenshots/${file}.project.png`), animations: 'disabled' })
    projectOnly.push({ title, file: `screenshots/${file}.project.png` })
  }
  await project.locator('.stp-page-head .actions button', { hasText: '同步行政区划' }).click()
  const sync = openDialog(project)
  await shot('同步行政区划：第一步，填版本、数据来源，选清单文件', '11-dialog-sync')
  await sync.getByPlaceholder('如：2025').fill('2026')
  await sync.getByPlaceholder('官方文件的名称和发布日期').fill('民政部 2026 年县级以上行政区划代码')
  await sync.locator('input[type=file]').setInputFiles({ name: 'regions.csv', mimeType: 'text/csv', buffer: Buffer.from('代码,名称\n320500,苏州市\n320571,苏州工业园区\n120000,天津\n') })
  await sync.getByRole('button', { name: '比对' }).click()
  await expect(sync.locator('.sync-counts')).toBeVisible()
  await shot('同步行政区划：第二步，比对结果，确认以后才生效', '12-dialog-sync-diff')
  await sync.getByRole('button', { name: '确认生效' }).click()
  await expect(sync).toBeHidden()

  await project.locator('.rg-wrap button', { hasText: '区划变更记录' }).click()
  const history = openDialog(project)
  await history.locator('.el-table__expand-icon').first().click()
  await expect(history.locator('.sync-changes .plain-table')).toBeVisible()
  await shot('区划变更记录：历次同步，点开一批看逐条的变化', '13-dialog-history')
})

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

  w('# PG-O08 地区与仓库：页面内容与原型的并排比对', '')
  w('这份清单由 `e2e/parity/content/admin-master-region.spec.ts` 生成，不要手改。重新生成：', '')
  w('```bash', 'cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content', '```', '')
  w(`- 原型：\`${PROTO_FILE}\`；工程：\`${PROJECT_PATH}\`（开发服务器，接口走前端的 mock，mock 的示例数据是原型页面上的那些）`)
  w(`- 浏览器：${browserName}，视口 1440×900；工程用超级管理员（能看到全部按钮）`)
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
  if (projectOnly.length) {
    w('### 工程自己设计的弹窗（原型没有画）', '')
    for (const p of projectOnly) w(`**${p.title}**`, '', `![工程](${p.file})`, '')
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
  w('', '“指标卡”和“行政区划、地区详情、标准仓库库”两个区块里是数据（数字、树的顺序、行的顺序两边不同），不按像素比，看上面的截图和逐元素的比对。', '')
  w('弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面（两边页面上的数据不同）。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身；页面在“页面内容”那一部分比。', '')

  w('## 没有放进比对的不同', '')
  for (const n of NOT_MEASURED) w(`- ${n.title}（${n.ref}）`)
  w('')
  return lines.join('\n')
}

test('汇总成差异清单：没有解释的差异必须和登记的一模一样', async () => {
  expect(results.map((r) => r.scope), '前面四部分都量过了').toEqual(['page', 'dialog-new', 'dialog-edit', 'dialog-merge'])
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
  expect(got, `没有解释的差异要和 admin-master-region.known.ts 的 OPEN_DIFFERENCES 一模一样。清单在 ${join(OUT, 'content-parity.md')}`).toEqual(want)
})
