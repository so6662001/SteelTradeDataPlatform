/* PG-D04 上传条件规则：页面内容与原型（docs/prototype/downstream/upload-rules.html）的并排比对。
 * 外壳（侧栏、页头、标题、页脚）由 ../pages.spec.ts 比，这里比内容区的各个区块、页面的另外四个状态和四个弹窗：
 *   1. 逐区块原样各截一张图（原型、工程），留作对照；
 *   2. 量两边每个元素的文字、位置、尺寸和计算样式，逐项对比（downstream-upload-rules.measure.ts）；
 *   3. 把已知的、有意的差异一条一条抹平，看每一条造成了哪些不同（downstream-upload-rules.known.ts）；
 *   4. 全部抹平以后还剩下的是没有解释的差异；这时把内容应该一模一样的区块和弹窗按像素再比一遍。
 * 没有解释的差异必须和 OPEN_DIFFERENCES 里登记的一模一样，否则不通过。
 *
 * 工程的接口走前端的 mock（示例数据是原型页面上的那些）；浏览器的时间固定在 mock 的“今天”，和原型写死的日期是同一天。
 * 这一页没有密钥一类的敏感内容，截图不用盖。
 *
 * 结果写到 <PARITY_OUT>/downstream-upload-rules/（默认 e2e/out/parity/downstream-upload-rules/）。
 * 留作验收证据的那一份：PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content downstream-upload-rules */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../../support/env'
import { devState, pagePath } from '../../support/registry'
import { RECT_TOLERANCE, diffId, diffShell, type Diff } from '../diff'
import type { Measured } from '../measure'
import { KNOWN_DIFFERENCES, NOT_MEASURED, OPEN_DIFFERENCES, type Scope } from './downstream-upload-rules.known'
import { measureRulesDialog, measureRulesPage } from './downstream-upload-rules.measure'
import { comparePixels } from './pixels'

const NAME = 'downstream-upload-rules'
const OUT = join(PARITY_OUT, NAME)
const PROTO_FILE = 'docs/prototype/downstream/upload-rules.html'
const PROJECT_PATH = pagePath('downstream', 'upload-rules')
/** mock 的“今天”（frontend/src/mock/data.ts 的 TODAY），也是原型写死的那些日期对应的今天 */
const NOW = '2026-11-24T10:00:00+08:00'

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

const card = (page: Page, title: string): Locator => page.locator('.stp-content .card').filter({ has: page.locator('.card-title > span', { hasText: title }) })
const rules = (page: Page): Locator => page.locator('.stp-content .grid.c-2-1 > .card')
const historyRows = (page: Page): Locator => card(page, '版本历史').locator('.el-table__body tr.el-table__row')
const openDialog = (page: Page): Locator => page.locator('.el-overlay:visible .el-dialog').last()
const headButton = (page: Page, text: string): Locator => page.locator('.stp-page-head .actions button', { hasText: text })

/** 打开两边的页面：销售数据规则、来源系统 SRC-HQ（原型打开时就是这样） */
async function openBoth(context: BrowserContext, project: Page): Promise<Page> {
  /* 企业管理员：能改规则的人看到的样子（原型画的是这一种） */
  const state = devState({ portal: 'downstream', role: 'DN_ADMIN' })
  await project.addInitScript(
    ([s]) => {
      window.localStorage.setItem('stp-dev-session', s)
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'downstream' }))
    },
    [JSON.stringify(state)] as const,
  )
  await project.clock.setFixedTime(new Date(NOW))
  await project.goto(PROJECT_PATH, { waitUntil: 'networkidle' })
  await expect(rules(project).locator('.natural-rule')).toHaveCount(5)
  await expect(historyRows(project)).toHaveCount(6)
  await expect(project.locator('.src-pick .option-card')).toHaveCount(2)
  /* 只在开发模式出现的两个面板，比对时隐藏 */
  await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; }' })

  const proto = await context.newPage()
  await proto.goto(`${PROTOTYPE_URL}/downstream/upload-rules.html`, { waitUntil: 'networkidle' })
  await expect(rules(proto).locator('.natural-rule')).toHaveCount(6)
  await expect(historyRows(proto)).toHaveCount(7)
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

/** 原样量一遍，再一条一条抹平已知的差异，记下每一条解释了哪些。only：这一部分只看名字以这些开头的元素 */
async function compare(part: PartResult, proto: Page, project: Page, measureFn: () => Measured[], only?: string[]): Promise<void> {
  const keep = (list: Measured[]): Measured[] => (only ? list.filter((m) => only.some((prefix) => m.key.startsWith(prefix))) : list)
  const measure = async (): Promise<{ proto: Measured[]; project: Measured[] }> => {
    await settle(proto)
    await settle(project)
    return { proto: keep(await proto.evaluate(measureFn)), project: keep(await project.evaluate(measureFn)) }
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
    /* 抹平以后两边页面的高度变了，滚动的位置不一定一样；区块滚到视口中间再截，免得一边被吸在顶上的页头挡住一截 */
    for (const l of [a, b]) await l.evaluate((el) => el.scrollIntoView({ block: 'center' }))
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

type Block = [block: string, file: string, of: (p: Page) => Locator]

const HEAD: Block = ['标题区', 'page-head', (p) => p.locator('.stp-content .stp-page-head')]
const TOP: Block = ['来源系统、当前生效版本、页签', 'overview', (p) => p.locator('.stp-content > .card').filter({ has: p.locator('.src-pick') })]
const RULES: Block = ['上传条件', 'rules', rules]
const MODES: Block = ['规则模式', 'modes', (p) => card(p, '规则模式')]
const LAYERS: Block = ['双层执行', 'layers', (p) => card(p, '双层执行')]
const TEMPLATES: Block = ['规则模板', 'templates', (p) => p.locator('#tpl-card')]
const HISTORY: Block = ['版本历史', 'history', (p) => card(p, '版本历史')]
const ALERT: Block = ['覆盖声明的提醒', 'cover-alert', (p) => p.locator('.stp-content > .el-alert')]

const numbered = (blocks: Block[], from: number, prefix = ''): Block[] => blocks.map(([block, file, of], i) => [block, `${String(from + i).padStart(2, '0')}-${prefix}${file}`, of])

// ---- 两边一样的操作

/** 添加一个“排除 大类 为 热轧板卷”的条件：打开窗口、选好，停在点“添加到规则”之前 */
async function fillAdd(p: Page): Promise<void> {
  await headButton(p, '添加条件').click()
  const dlg = openDialog(p)
  await expect(dlg).toBeVisible()
  await dlg.locator('.el-radio-button', { hasText: '排除（黑名单）' }).click()
  await dlg.locator('.el-form-item').filter({ has: p.locator('.el-form-item__label:text-is("取值")') }).locator('.el-select').click()
  await p.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: /^热轧板卷$/ }).click()
  /* 点一下标题把下拉收起来 */
  await dlg.locator('.el-dialog__title').click()
  await expect(p.locator('.el-select-dropdown:visible')).toHaveCount(0)
  await expect(dlg.locator('.preview-line')).toHaveText('排除：大类 为 热轧板卷')
}

/** 顶上弹出来的提示（“条件已添加到规则草稿……”）拿掉，免得盖在截图上 */
const dropMessages = (p: Page): Promise<void> => p.evaluate(() => document.querySelectorAll('.el-message').forEach((m) => m.remove()))

async function toDirty(p: Page): Promise<void> {
  await fillAdd(p)
  await openDialog(p).locator('.el-dialog__footer .el-button--primary').click()
  await expect(p.locator('.el-overlay:visible')).toHaveCount(0)
  await expect(rules(p).locator('.natural-rule.added')).toHaveCount(1)
  await dropMessages(p)
}

async function toTrial(p: Page): Promise<void> {
  await toDirty(p)
  await headButton(p, '试算并保存').click()
  await expect(openDialog(p).locator('.plain-table')).toHaveCount(2)
}

async function toEffective(p: Page): Promise<void> {
  await toTrial(p)
  await openDialog(p).locator('.el-dialog__footer .el-button--primary').click()
  await expect(openDialog(p).locator('textarea')).toBeVisible()
}

async function toDone(p: Page): Promise<void> {
  await toEffective(p)
  await openDialog(p).locator('.el-dialog__footer .el-button--primary').click()
  await expect(openDialog(p).locator('.el-result')).toBeVisible()
}

async function toPending(p: Page): Promise<void> {
  await toDone(p)
  await openDialog(p).locator('.el-result button').click()
  await expect(p.locator('.el-overlay:visible')).toHaveCount(0)
  await expect(p.locator('.ver-box > div')).toHaveCount(3)
  await dropMessages(p)
}

test.describe.configure({ mode: 'serial' })

test('页面内容：销售数据规则的各个区块', async ({ context, page: project, browser }) => {
  test.setTimeout(180_000)
  browserName = `${browser.browserType().name()} ${browser.version()}`
  const proto = await openBoth(context, project)
  const part = newPart('page', '页面内容（销售数据规则，SRC-HQ）', '原型：打开页面。工程：以企业管理员打开页面。两边都是“销售数据规则”页签、来源系统 SRC-HQ。')
  const blocks = numbered([HEAD, TOP, RULES, MODES, LAYERS, TEMPLATES, HISTORY], 1)
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project, measureRulesPage)
  /* 抹平以后内容应该一模一样的区块，按像素再比 */
  await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-page.json'), JSON.stringify(part, null, 1) + '\n')
})

test('库存数据规则页签：概览、上传条件、模板的标题', async ({ context, page: project }) => {
  test.setTimeout(120_000)
  const proto = await openBoth(context, project)
  const part = newPart('stock', '库存数据规则页签', '两边都点“库存数据规则”。')
  for (const p of [proto, project]) {
    await p.locator('.stp-content .el-radio-button', { hasText: '库存数据规则' }).click()
    await expect(rules(p).locator('.natural-rule')).toHaveCount(3)
  }
  const blocks = numbered([TOP, RULES], 8, 'stock-')
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project, measureRulesPage, ['概览', '上传条件', '规则模板/标题'])
  await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-stock.json'), JSON.stringify(part, null, 1) + '\n')
})

test('日汇总模式的来源系统：单笔吨位只在 ERP 端执行', async ({ context, page: project }) => {
  test.setTimeout(120_000)
  const proto = await openBoth(context, project)
  const part = newPart('daily', '来源系统 SRC-WX（日汇总模式）', '两边都点来源系统 SRC-WX（销售数据规则页签）。')
  for (const p of [proto, project]) {
    await p.locator('.src-pick .option-card', { hasText: 'SRC-WX' }).click()
    await expect(p.locator('.src-pick .option-card.on')).toContainText('SRC-WX')
    await expect(rules(p).locator('.natural-rule').filter({ hasText: '单笔吨位' }).locator('.exec-tag.erp')).toHaveCount(1)
  }
  const blocks = numbered([TOP, RULES], 10, 'daily-')
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project, measureRulesPage, ['概览', '上传条件'])
  await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-daily.json'), JSON.stringify(part, null, 1) + '\n')
})

test('有未保存的修改：添加了一个条件以后的标题区和上传条件', async ({ context, page: project }) => {
  test.setTimeout(120_000)
  const proto = await openBoth(context, project)
  const part = newPart('dirty', '有未保存的修改', '两边都点“添加条件”，选“排除（黑名单）”、维度“大类”、取值“热轧板卷”，点“添加到规则”。')
  for (const p of [proto, project]) await toDirty(p)
  const blocks = numbered([HEAD, RULES], 12, 'dirty-')
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project, measureRulesPage, ['标题区', '上传条件'])
  await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-dirty.json'), JSON.stringify(part, null, 1) + '\n')
})

test('保存成次日生效以后：有待生效的版本', async ({ context, page: project }) => {
  test.setTimeout(150_000)
  const proto = await openBoth(context, project)
  const part = newPart('pending', '有待生效的版本', '接着上一个状态：两边都点“试算并保存”→“下一步：选择生效时间”→（默认的“次日 00:00 生效”）“确认并生成新版本”→“完成”。')
  for (const p of [proto, project]) await toPending(p)
  const blocks = numbered([HEAD, TOP, ALERT, RULES, TEMPLATES, HISTORY], 14, 'pending-')
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project, measureRulesPage, ['标题区', '概览', '覆盖声明提醒', '上传条件', '规则模板', '版本历史'])
  await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-pending.json'), JSON.stringify(part, null, 1) + '\n')
})

const DIALOGS: { scope: Scope; title: string; file: string; how: string; open(p: Page): Promise<void> }[] = [
  {
    scope: 'dialog-add',
    title: '弹窗：添加条件',
    file: '20-dialog-add',
    how: '点标题区的“添加条件”，选“排除（黑名单）”、维度“大类”（默认）、取值“热轧板卷”。',
    open: fillAdd,
  },
  {
    scope: 'dialog-trial',
    title: '弹窗：试算预览与保存 · 试算预览',
    file: '21-dialog-trial',
    how: '添加“排除 大类 为 热轧板卷”以后，点标题区的“试算并保存”。销售规则的试算在 mock 里是算得出来的样子。',
    open: toTrial,
  },
  {
    scope: 'dialog-effective',
    title: '弹窗：试算预览与保存 · 生效时间',
    file: '22-dialog-effective',
    how: '接着上一个：点“下一步：选择生效时间”。',
    open: toEffective,
  },
  {
    scope: 'dialog-done',
    title: '弹窗：试算预览与保存 · 生成新版本',
    file: '23-dialog-done',
    how: '接着上一个：（默认的“次日 00:00 生效”）点“确认并生成新版本”。',
    open: toDone,
  },
]

for (const d of DIALOGS) {
  test(d.title, async ({ context, page: project }) => {
    test.setTimeout(120_000)
    const proto = await openBoth(context, project)
    const part = newPart(d.scope, d.title, d.how)
    for (const p of [proto, project]) {
      await d.open(p)
      await expect(openDialog(p)).toBeVisible()
      /* 等弹窗打开的动画走完，位置才是最终的 */
      await p.waitForTimeout(500)
    }
    await shoot(part, d.title, d.file, openDialog(proto), openDialog(project))
    await compare(part, proto, project, measureRulesDialog)
    /* 弹窗的高度不是整数，截图最下面一行透出后面的页面；页面内容在前面几部分比过，这里把它藏起来只比弹窗 */
    for (const p of [proto, project]) await p.addStyleTag({ content: '.stp-shell { visibility: hidden !important; } .el-overlay { visibility: visible; }' })
    await pixels(part, context, [[d.title, d.file, openDialog(proto), openDialog(project)]])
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

  w('# PG-D04 上传条件规则：页面内容与原型的并排比对', '')
  w('这份清单由 `e2e/parity/content/downstream-upload-rules.spec.ts` 生成，不要手改。重新生成：', '')
  w('```bash', 'cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content downstream-upload-rules', '```', '')
  w(`- 原型：\`${PROTO_FILE}\`；工程：\`${PROJECT_PATH}\`（开发服务器，接口走前端的 mock，mock 的示例数据是原型页面上的那些）`)
  w(`- 浏览器：${browserName}，视口 1440×900；工程用企业管理员（能改规则的人看到的样子）；工程的浏览器时间固定在 mock 的“今天”（${NOW}）`)
  w(`- 位置和尺寸相差超过 ${RECT_TOLERANCE} 像素算不同；位置是相对于所在区块（弹窗）左上角的`)
  w('- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`')
  w('- 这一页没有密钥一类的敏感内容，截图没有盖住的地方', '')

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
    w(`| ${k.id} | ${cell(k.title, 600)} | ${cell(k.reason, 800)} | ${cell(k.ref, 300)} | ${n} |`)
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
  w('', '弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身；页面在前面几部分比。', '')

  w('## 没有放进比对的不同', '')
  for (const n of NOT_MEASURED) w(`- ${n.title}（${n.ref}）`)
  w('')
  return lines.join('\n')
}

test('汇总成差异清单：没有解释的差异必须和登记的一模一样', async () => {
  expect(results.map((r) => r.scope), '前面九部分都量过了').toEqual(['page', 'stock', 'daily', 'dirty', 'pending', 'dialog-add', 'dialog-trial', 'dialog-effective', 'dialog-done'])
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
  expect(got, `没有解释的差异要和 downstream-upload-rules.known.ts 的 OPEN_DIFFERENCES 一模一样。清单在 ${join(OUT, 'content-parity.md')}`).toEqual(want)
})
