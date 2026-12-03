/* PG-O05 非钢材下游准入与申报核对：页面内容与原型（docs/prototype/admin/ns-downstream.html）的并排比对。
 * 外壳（侧栏、页头、标题、页脚）由 ../pages.spec.ts 比，这里比内容区：标题区、指标卡、五个页签，
 * 六个弹窗（准入审核、通知一家、批量通知、提醒企业、记录说明、调整档位）。
 * 办法和“厂家资格审核”一样（admin-qualification-review.spec.ts）：
 *   1. 逐区块原样各截一张图（原型、工程），留作对照；
 *   2. 量两边每个元素的文字、位置、尺寸和计算样式，逐项对比（admin-ns-downstream.measure.ts）；
 *   3. 把已知的、有意的差异一条一条抹平，看每一条造成了哪些不同（admin-ns-downstream.known.ts）；
 *   4. 全部抹平以后还剩下的是没有解释的差异；这时把内容应该一模一样的区块和弹窗按像素再比一遍。
 * 没有解释的差异必须和 OPEN_DIFFERENCES 里登记的一模一样，否则不通过。
 *
 * 工程这边浏览器的钟定在 mock 示例数据的“今天”（2026-11-24 10:00），原型的“今天”是它自己写死的同一天。
 *
 * 结果写到 <PARITY_OUT>/admin-ns-downstream/（默认 e2e/out/parity/admin-ns-downstream/）。
 * 留作验收证据的那一份：PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-ns-downstream */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../../support/env'
import { devState, pagePath } from '../../support/registry'
import { RECT_TOLERANCE, diffId, diffShell, type Diff } from '../diff'
import { KNOWN_DIFFERENCES, NOT_MEASURED, OPEN_DIFFERENCES } from './admin-ns-downstream.known'
import { measureNsDownstream, type Scope } from './admin-ns-downstream.measure'
import { comparePixels } from './pixels'

const NAME = 'admin-ns-downstream'
const OUT = join(PARITY_OUT, NAME)
const PROTO_FILE = 'docs/prototype/admin/ns-downstream.html'
const PROJECT_PATH = pagePath('admin', 'ns-downstream')
/* mock 示例数据的“今天” */
const NOW = '2026-11-24T10:00:00+08:00'
/* 两边各自示例里第一份待审核的申请：都是认证通过、协议已签、大类都在受理范围内的贸易企业 */
const PROTO_FIRST = '无锡恒固紧固件销售有限公司'
const PROJECT_FIRST = '潍坊兴盛金属材料有限公司'
/* 两边都提交同一组分界值，看“待复核的调整”那一条 */
const BAND_CHANGE = { cuts: ['300', '1000', '5000'], eff: '2026-12-24', why: '第 1 档企业占比过高，区分度不够' }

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
  /** 进入这个状态的办法 */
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
const shotsOnly: { title: string; proto: string | null; project: string | null }[] = []
let browserName = ''

mkdirSync(join(OUT, 'screenshots'), { recursive: true })

async function settle(page: Page): Promise<void> {
  await page.evaluate(async () => {
    await document.fonts.ready
    await new Promise<void>((r) => requestAnimationFrame(() => requestAnimationFrame(() => r())))
  })
}

const tabsCard = (page: Page): Locator => page.locator('.stp-content > .card').first()
/* 没选中的页签面板还留在页面上（藏着），只看现在看得见的那张表 */
const tableRows = (root: Locator): Locator => root.locator('.el-table:visible .el-table__body tr.el-table__row')
const rowOf = (page: Page, name: string): Locator => tableRows(tabsCard(page)).filter({ has: page.locator(`td b:text-is("${name}")`) })
const openDialog = (page: Page): Locator => page.locator('.el-overlay:visible .el-dialog').last()

/** 打开两边的页面：都停在“准入审核”页签 */
async function openBoth(context: BrowserContext, project: Page): Promise<Page> {
  const state = devState({ portal: 'admin', role: 'OP_OPERATOR' })
  await project.addInitScript(
    ([s]) => {
      window.localStorage.setItem('stp-dev-session', s)
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
    },
    [JSON.stringify(state)] as const,
  )
  await project.clock.setFixedTime(new Date(NOW))
  await project.goto(PROJECT_PATH, { waitUntil: 'networkidle' })
  /* 机器上别的任务在跑构建的时候，开发服务器第一次编页面会慢，多等一会儿 */
  await expect(tableRows(tabsCard(project)).first()).toBeVisible({ timeout: 30_000 })
  await expect(project.locator('.grid.c5 > .stat .value').nth(1)).toHaveText('4家')
  await expect(project.locator('.grid.c5 > .stat .value').nth(3)).toHaveText('3家')
  /* 只在开发模式出现的两个面板，比对时隐藏 */
  await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; }' })

  const proto = await context.newPage()
  await proto.goto(`${PROTOTYPE_URL}/admin/ns-downstream.html`, { waitUntil: 'networkidle' })
  await expect(tableRows(tabsCard(proto)).first()).toBeVisible({ timeout: 30_000 })
  await settle(proto)
  await settle(project)
  return proto
}

async function gotoTab(p: Page, label: string): Promise<void> {
  await p.locator('.el-tabs__item', { hasText: label }).click()
  await expect(p.locator('.el-tabs__item.is-active')).toContainText(label)
  /* 页签下面的活动条滑过去有动画 */
  await p.waitForTimeout(500)
}

async function shoot(part: PartResult, block: string, file: string, proto: Locator, project: Locator): Promise<void> {
  const shot = { block, proto: `screenshots/${file}.prototype.png`, project: `screenshots/${file}.project.png` }
  await proto.screenshot({ path: join(OUT, shot.proto), animations: 'disabled' })
  await project.screenshot({ path: join(OUT, shot.project), animations: 'disabled' })
  part.screenshots.push(shot)
}

const measureOf = (page: Page, scope: Scope): Promise<ReturnType<typeof measureNsDownstream>> => page.evaluate(measureNsDownstream, scope)

/** 原样量一遍，再一条一条抹平已知的差异，记下每一条解释了哪些 */
async function compare(part: PartResult, proto: Page, project: Page): Promise<void> {
  const measure = async (): Promise<{ proto: Awaited<ReturnType<typeof measureOf>>; project: Awaited<ReturnType<typeof measureOf>> }> => {
    await settle(proto)
    await settle(project)
    return { proto: await measureOf(proto, part.scope), project: await measureOf(project, part.scope) }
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
    /* 两边先滚回最上面：抹平的时候原型的表少了几行，页面还停在原来滚到的地方，
     * 截出来会被吸顶的页头压住一截，文字落在半个像素上的地方也会和工程差一个像素 */
    for (const l of [a, b]) {
      await l.evaluate((el) => {
        for (let p: Element | null = el; p; p = p.parentElement) p.scrollTop = 0
        window.scrollTo(0, 0)
      })
      await settle(l.page())
    }
    const shotA = await a.screenshot({ animations: 'disabled' })
    const shotB = await b.screenshot({ animations: 'disabled' })
    const r = await comparePixels(helper, shotA, shotB)
    if (process.env.PARITY_DEBUG) {
      mkdirSync(join(OUT, 'debug'), { recursive: true })
      writeFileSync(join(OUT, `debug/${file}.prototype.png`), shotA)
      writeFileSync(join(OUT, `debug/${file}.project.png`), shotB)
    }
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
const save = (part: PartResult): void => {
  results.push(part)
  writeFileSync(join(OUT, `data-${part.scope}.json`), JSON.stringify(part, null, 1) + '\n')
}

/** “调整档位”弹窗两边是同一个公共弹窗，填法一样 */
async function submitBandChange(p: Page): Promise<void> {
  await tabsCard(p).getByRole('button', { name: '调整档位' }).click()
  const dlg = openDialog(p)
  await expect(dlg.locator('.el-form-item')).toHaveCount(5)
  for (const [i, v] of BAND_CHANGE.cuts.entries()) {
    const input = dlg.locator('.el-input-number input').nth(i)
    await input.fill(v)
    await input.blur()
  }
  const date = dlg.locator('.el-date-editor input')
  await date.fill(BAND_CHANGE.eff)
  await date.press('Enter')
  await dlg.locator('textarea').fill(BAND_CHANGE.why)
  await dlg.locator('.el-dialog__footer').getByRole('button', { name: '提交复核' }).click()
  await expect(tabsCard(p).locator('.tip-box.orange:visible')).toContainText('待复核的调整')
  await p.waitForTimeout(500)
}

test.describe.configure({ mode: 'serial' })

test('页面内容：标题区、指标卡、页签栏、“准入审核”页签', async ({ context, page: project, browser }) => {
  test.setTimeout(180_000)
  browserName = `${browser.browserType().name()} ${browser.version()}`
  const proto = await openBoth(context, project)
  const part = newPart('page', '页面：标题区、指标卡、“准入审核”页签', '两边都是打开页面的样子（“准入审核”页签）。')
  const blocks: [string, string, (p: Page) => Locator][] = [
    ['标题区', '01-page-head', (p) => p.locator('.stp-content .stp-page-head')],
    ['指标卡', '02-stat-cards', (p) => p.locator('.stp-content > .grid.c5')],
    ['页签栏和“准入审核”页签', '03-tab-admission', tabsCard],
  ]
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project)
  await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  save(part)
})

const TABS: { scope: Scope; label: string; file: string; ready(p: Page): Locator }[] = [
  { scope: 'tab-intent', label: '意向登记', file: '04-tab-intent', ready: (p) => tableRows(tabsCard(p)).first() },
  { scope: 'tab-mis', label: '申报核对', file: '05-tab-check', ready: (p) => tableRows(tabsCard(p)).nth(3) },
  { scope: 'tab-stat', label: '按大类统计', file: '06-tab-stat', ready: (p) => tabsCard(p).locator('table.plain-table:visible tbody tr').first() },
  { scope: 'tab-band', label: '非钢材规模档', file: '07-tab-band', ready: (p) => tabsCard(p).locator('.band-row:visible .box').nth(3) },
]

for (const t of TABS) {
  test(`“${t.label}”页签`, async ({ context, page: project }) => {
    test.setTimeout(120_000)
    const proto = await openBoth(context, project)
    const part = newPart(t.scope, `“${t.label}”页签`, `两边都点“${t.label}”页签。`)
    for (const p of [proto, project]) {
      await gotoTab(p, t.label)
      await expect(t.ready(p)).toBeVisible()
    }
    await shoot(part, `“${t.label}”页签`, t.file, tabsCard(proto), tabsCard(project))
    await compare(part, proto, project)
    await pixels(part, context, [[`“${t.label}”页签`, t.file, tabsCard(proto), tabsCard(project)]])
    save(part)
  })
}

test('“非钢材规模档”页签：有一条待复核的调整', async ({ context, page: project }) => {
  test.setTimeout(180_000)
  const proto = await openBoth(context, project)
  const part = newPart(
    'tab-band-pending',
    '“非钢材规模档”页签：有一条待复核的调整',
    `两边都点“非钢材规模档”页签，点“调整档位”，三个分界填 ${BAND_CHANGE.cuts.join('、')}，生效日期填 ${BAND_CHANGE.eff}，原因填“${BAND_CHANGE.why}”，点“提交复核”。`,
  )
  for (const p of [proto, project]) {
    await gotoTab(p, '非钢材规模档')
    await submitBandChange(p)
  }
  await shoot(part, part.title, '08-tab-band-pending', tabsCard(proto), tabsCard(project))
  await compare(part, proto, project)
  await pixels(part, context, [[part.title, '08-tab-band-pending', tabsCard(proto), tabsCard(project)]])
  save(part)
})

const firstRowButton = async (p: Page, tab: string, name: string): Promise<void> => {
  await gotoTab(p, tab)
  await tableRows(tabsCard(p)).first().getByRole('button', { name }).click()
}

const DIALOGS: { scope: Scope; title: string; file: string; how: string; open(p: Page, which: 'proto' | 'project'): Promise<void> }[] = [
  {
    scope: 'dialog-review',
    title: '弹窗：准入审核',
    file: '09-dialog-review',
    how: `点第一份待审核申请的“审核”（原型：${PROTO_FIRST}；工程：${PROJECT_FIRST}）。两边都是企业认证已通过、协议已签、申报的大类都在受理范围内的贸易企业。`,
    open: async (p, which) => {
      await rowOf(p, which === 'proto' ? PROTO_FIRST : PROJECT_FIRST).getByRole('button', { name: '审核', exact: true }).click()
      await expect(openDialog(p).locator('.el-form-item')).toHaveCount(2)
    },
  },
  {
    scope: 'dialog-notify-one',
    title: '弹窗：通知企业可以接入',
    file: '10-dialog-notify-one',
    how: '点“意向登记”页签，点第一家的“通知可以接入”。',
    open: async (p) => {
      await firstRowButton(p, '意向登记', '通知可以接入')
      await expect(openDialog(p).locator('.el-descriptions')).toBeVisible()
    },
  },
  {
    scope: 'dialog-notify-batch',
    title: '弹窗：受理范围扩大后批量通知',
    file: '11-dialog-notify-batch',
    how: '点“意向登记”页签，点“受理范围扩大后批量通知”。',
    open: async (p) => {
      await gotoTab(p, '意向登记')
      await tabsCard(p).getByRole('button', { name: '受理范围扩大后批量通知' }).click()
      await expect(openDialog(p).locator('.el-form-item').first()).toBeVisible()
    },
  },
  {
    scope: 'dialog-remind',
    title: '弹窗：提醒企业更正经营大类申报',
    file: '12-dialog-remind',
    how: '点“申报核对”页签，点第一家（昆山正大钢铁有限公司）的“提醒企业”。',
    open: async (p) => {
      await firstRowButton(p, '申报核对', '提醒企业')
      await expect(openDialog(p).locator('textarea')).toBeVisible()
    },
  },
  {
    scope: 'dialog-explain',
    title: '弹窗：记录企业的说明',
    file: '13-dialog-explain',
    how: '点“申报核对”页签，点第一家（昆山正大钢铁有限公司）的“记录说明”。',
    open: async (p) => {
      await firstRowButton(p, '申报核对', '记录说明')
      await expect(openDialog(p).locator('textarea')).toBeVisible()
    },
  },
  {
    scope: 'dialog-band',
    title: '弹窗：调整非钢材规模档',
    file: '14-dialog-band',
    how: '点“非钢材规模档”页签，点“调整档位”。两边都是刚打开、什么都没改的样子。',
    open: async (p) => {
      await gotoTab(p, '非钢材规模档')
      await tabsCard(p).getByRole('button', { name: '调整档位' }).click()
      await expect(openDialog(p).locator('.el-form-item')).toHaveCount(5)
    },
  },
]

for (const d of DIALOGS) {
  test(d.title, async ({ context, page: project }) => {
    test.setTimeout(180_000)
    const proto = await openBoth(context, project)
    const part = newPart(d.scope, d.title, d.how)
    for (const [which, p] of [['proto', proto], ['project', project]] as const) {
      await d.open(p, which)
      await expect(openDialog(p)).toBeVisible()
      /* 等弹窗打开的动画走完，位置才是最终的 */
      await p.waitForTimeout(500)
    }
    await shoot(part, d.title, d.file, openDialog(proto), openDialog(project))
    await compare(part, proto, project)
    /* 弹窗的高度不是整数，截图最下面一行透出后面的页面；页面内容在前面比过，这里把它藏起来只比弹窗 */
    for (const p of [proto, project]) await p.addStyleTag({ content: '.stp-shell { visibility: hidden !important; } .el-overlay { visibility: visible; }' })
    await pixels(part, context, [[d.title, d.file, openDialog(proto), openDialog(project)]])
    save(part)
  })
}

test('只截图留档的：两边对不上的几个弹窗和状态', async ({ context, page: project }) => {
  test.setTimeout(240_000)
  const proto = await openBoth(context, project)
  context.on('page', (popup) => void popup.close())

  const shot = async (title: string, file: string, target: Locator, side: 'proto' | 'project' = 'project'): Promise<void> => {
    await target.page().waitForTimeout(500)
    const path = `screenshots/${file}.${side === 'proto' ? 'prototype' : 'project'}.png`
    await target.screenshot({ path: join(OUT, path), animations: 'disabled' })
    const last = shotsOnly[shotsOnly.length - 1]
    if (last && last.title === title) last[side] = path
    else shotsOnly.push({ title, proto: side === 'proto' ? path : null, project: side === 'project' ? path : null })
  }
  const closeDialog = async (p: Page, name: string): Promise<void> => {
    await openDialog(p).locator('.el-dialog__footer').getByRole('button', { name }).click()
    await p.waitForTimeout(400)
  }

  /* 原型有、工程现在不能点的两个弹窗 */
  await proto.locator('.stp-page-head').getByRole('button', { name: '登记意向' }).click()
  await expect(openDialog(proto).locator('.el-form-item')).toHaveCount(5)
  await shot('原型的“登记意向”弹窗。工程没有登记意向的接口，页头的“登记意向”按钮灰着（鼠标停上去有说明），没有这个弹窗', '15-dialog-add-intent', openDialog(proto), 'proto')
  await closeDialog(proto, '取消')
  await shot('原型的“登记意向”弹窗。工程没有登记意向的接口，页头的“登记意向”按钮灰着（鼠标停上去有说明），没有这个弹窗', '15-dialog-add-intent', project.locator('.stp-content .stp-page-head'))

  for (const p of [proto, project]) await gotoTab(p, '申报核对')
  await tabsCard(proto).locator('.tip-box:visible a', { hasText: '调整核对参数' }).click()
  await expect(openDialog(proto).locator('.el-form-item')).toHaveCount(3)
  const editCheck = '原型的“调整申报核对的参数”弹窗。工程里“调整核对参数”灰着：原型要求调整须另一人复核，后端现在把这两个参数登记成不须复核（提交即生效），要不要复核等业务方确认'
  await shot(editCheck, '16-dialog-edit-check', openDialog(proto), 'proto')
  await closeDialog(proto, '取消')
  await shot(editCheck, '16-dialog-edit-check', tabsCard(project).locator('.tip-box:visible'))

  for (const p of [proto, project]) await gotoTab(p, '按大类统计')
  await tableRows(tabsCard(proto)).first().getByRole('button', { name: '排入字典建设' }).click()
  await expect(openDialog(proto).locator('.el-form-item')).toHaveCount(3)
  await shot('原型的“排入非钢材品名字典建设”弹窗。工程的“按大类统计”页签没有接口，表是空的，没有这个弹窗', '17-dialog-plan', openDialog(proto), 'proto')
  await proto.close()

  /* 工程按接口的规则多出来的几种弹窗和状态 */
  await gotoTab(project, '准入审核')
  const review = async (nth: number, button: string): Promise<void> => {
    await tableRows(tabsCard(project)).nth(nth).getByRole('button', { name: button, exact: true }).click()
    await expect(openDialog(project).locator('.el-descriptions')).toBeVisible()
  }
  await review(1, '审核')
  await shot('审核：申报的大类部分不在受理范围内（上面有一句说明）', '18-dialog-review-partial', openDialog(project))
  await closeDialog(project, '取消')
  await review(2, '审核')
  await shot('审核：申报的大类全部不在受理范围内，协议没签。结论是“登记意向（暂不接入）”或“退回补充”', '19-dialog-review-none', openDialog(project))
  await closeDialog(project, '取消')
  await review(3, '审核')
  await shot('审核：加工企业。结论是“暂缓（待业务方确认）”或“退回补充”', '20-dialog-review-processor', openDialog(project))
  await closeDialog(project, '提交结论')
  await expect(tableRows(tabsCard(project)).nth(3)).toContainText('暂缓')
  await shot('提交“暂缓”以后：这一行多一个“放回待审核”；不是待审核的行操作列是“查看”（原型是“重新审核”，接口不让改已经下过的结论）', '21-tab-admission-deferred', tabsCard(project))
  await tableRows(tabsCard(project)).nth(3).getByRole('button', { name: '放回待审核' }).click()
  await expect(openDialog(project).locator('textarea')).toBeVisible()
  await shot('放回待审核：要写原因（公共的操作弹窗）。原型没有画', '22-dialog-reopen', openDialog(project))
  await closeDialog(project, '取消')
  await review(4, '查看')
  await shot('查看已退回的申请：只能看，没有表单', '23-dialog-view-returned', openDialog(project))
  await closeDialog(project, '关闭')

  /* 别人提交的档位调整：由我复核 */
  await project.evaluate(async () => {
    const path = '/src/mock/handlers/ns-downstream.ts'
    const m = (await import(/* @vite-ignore */ path)) as { withNsBandMockChange(by?: string): void }
    m.withNsBandMockChange('赵启明')
  })
  await gotoTab(project, '非钢材规模档')
  await expect(tabsCard(project).locator('.tip-box.orange:visible')).toContainText('复核通过')
  await shot('别人提交的档位调整：复核人看到“复核通过”“驳回”。原型是“原型：模拟赵启明复核通过”', '24-tab-band-to-approve', tabsCard(project))
  await tabsCard(project).locator('.tip-box.orange:visible a', { hasText: '复核通过' }).click()
  await expect(openDialog(project)).toBeVisible()
  await shot('复核通过档位调整（公共的操作弹窗）。原型没有画', '25-dialog-band-approve', openDialog(project))
  await closeDialog(project, '取消')
  await tabsCard(project).locator('.tip-box.orange:visible a', { hasText: '驳回' }).click()
  await expect(openDialog(project).locator('textarea')).toBeVisible()
  await shot('驳回档位调整：要写原因（公共的操作弹窗）。原型没有画', '26-dialog-band-reject', openDialog(project))
  await closeDialog(project, '取消')

  /* 生效前撤销要另一人复核（原型没有、后端有的）。mock 里登录的人只有一个，“别人申请的”借 mock 把申请人改成赵启明 */
  const bandTip = tabsCard(project).locator('.tip-box.orange:visible')
  const seedBand = async (fn: 'withNsBandMockPendingEffective' | 'withNsBandMockCancelRequest', applicant?: string): Promise<void> => {
    await project.evaluate(
      async ([name, who]) => {
        const path = '/src/mock/handlers/ns-downstream.ts'
        const m = (await import(/* @vite-ignore */ path)) as Record<string, (applicant?: string) => void>
        m[name](who || undefined)
      },
      [fn, applicant ?? ''] as const,
    )
    /* 页签只在第一次点开时取数。在应用里走开再回来（不重新加载网页，mock 的数据在浏览器内存里），页面重新装一遍 */
    await project.locator('.stp-page-head').getByRole('button', { name: '品类受理范围' }).click()
    await expect(project).toHaveURL(new RegExp(pagePath('admin', 'master-category')), { timeout: 30_000 })
    await project.goBack()
    await expect(project.locator('.stp-page-head h1')).toHaveText('非钢材下游准入与申报核对', { timeout: 30_000 })
    await gotoTab(project, '非钢材规模档')
    await expect(bandTip).toBeVisible()
  }
  await seedBand('withNsBandMockPendingEffective')
  await expect(bandTip.locator('a')).toHaveText(['申请撤销'])
  await shot('档位调整复核通过以后“待生效”：后面是“申请撤销”（须复核的变更撤销只是申请）。原型没有画', '27-tab-band-pending-effective', tabsCard(project))
  await bandTip.locator('a', { hasText: '申请撤销' }).click()
  await expect(openDialog(project).locator('textarea')).toBeVisible()
  await shot('申请生效前撤销：原因必填，写明另一人复核通过才算撤销、复核以前仍按原定时间生效（公共的操作弹窗）。原型没有画', '28-dialog-band-cancel-request', openDialog(project))
  await openDialog(project).locator('textarea').fill('分界值还要再核一遍，先撤销。')
  await openDialog(project).locator('.el-dialog__footer').getByRole('button', { name: '申请撤销' }).click()
  await expect(bandTip).toContainText('撤销待复核的调整')
  await expect(bandTip.locator('a')).toHaveCount(0)
  await project.locator('.el-message').first().waitFor({ state: 'detached', timeout: 10_000 }).catch(() => undefined)
  await shot('申请以后“撤销待复核”：申请人自己没有复核的操作，“调整档位”灰着。原型没有画', '29-tab-band-cancel-review-applicant', tabsCard(project))

  await seedBand('withNsBandMockCancelRequest', '赵启明')
  await expect(bandTip.locator('a')).toHaveText(['复核通过撤销', '驳回撤销'])
  await shot('别人申请的撤销：另一人看到“复核通过撤销”“驳回撤销”。原型没有画', '30-tab-band-cancel-review', tabsCard(project))
  await bandTip.locator('a', { hasText: '复核通过撤销' }).click()
  await expect(openDialog(project).locator('textarea')).toBeVisible()
  await shot('复核通过撤销：通过以后变更才算撤销（公共的操作弹窗）。原型没有画', '31-dialog-band-cancel-approve', openDialog(project))
  await closeDialog(project, '取消')
  await bandTip.locator('a', { hasText: '驳回撤销' }).click()
  await expect(openDialog(project).locator('textarea')).toBeVisible()
  await shot('驳回撤销：意见必填（公共的操作弹窗）。原型没有画', '32-dialog-band-cancel-reject', openDialog(project))
  await openDialog(project).locator('textarea').fill('新档位已经和业务方对过，按原定时间生效。')
  await openDialog(project).locator('.el-dialog__footer').getByRole('button', { name: '驳回撤销' }).click()
  await expect(bandTip).toContainText('撤销申请已被')
  await project.locator('.el-message').first().waitFor({ state: 'detached', timeout: 10_000 }).catch(() => undefined)
  await shot('驳回撤销以后回到“待生效”：写明撤销申请被谁驳回、仍按原定时间生效，可以再申请。原型没有画', '33-tab-band-cancel-rejected', tabsCard(project))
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

  w('# PG-O05 非钢材下游准入与申报核对：页面内容与原型的并排比对', '')
  w('这份清单由 `e2e/parity/content/admin-ns-downstream.spec.ts` 生成，不要手改。重新生成：', '')
  w('```bash', 'cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-ns-downstream', '```', '')
  w(`- 原型：\`${PROTO_FILE}\`；工程：\`${PROJECT_PATH}\`（开发服务器，接口走前端的 mock）`)
  w(`- 浏览器：${browserName}，视口 1440×900；工程用运营角色（能看到全部按钮），浏览器的钟定在 mock 示例数据的“今天”（2026-11-24 10:00）`)
  w(`- 位置和尺寸相差超过 ${RECT_TOLERANCE} 像素算不同；位置是相对于所在区块（页签卡片、弹窗）左上角的`)
  w('- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`')
  w('')

  w('## 结论', '')
  w('| 比的部分 | 量到的元素（原型 / 工程） | 比了多少项 | 原样比不同的 | 已知差异解释掉的 | 没有解释的 |', '| --- | --- | --- | --- | --- | --- |')
  for (const r of results) {
    const left = r.diffs.filter((d) => d.step === null).length + r.late.length
    w(`| ${r.title} | ${r.elements.proto} / ${r.elements.project} | ${r.compared} | ${r.diffs.length} | ${r.diffs.length - r.diffs.filter((d) => d.step === null).length} | ${left} |`)
  }
  w(`| 合计 | | ${total} | ${raw} | ${explained} | ${unexplained.filter((u) => !u.where.includes('像素')).length} |`, '')
  const pixelOpen = unexplained.filter((u) => u.where.includes('像素')).length
  w(
    unexplained.length === 0
      ? '**没有解释的差异：0 条。** 原样比出来的每一条不同都归到了下面“清单一”的某一条已知差异名下；抹平以后按像素比，没有明显不同的像素。'
      : `**没有解释的差异：${unexplained.length} 条**（其中按像素比出来的 ${pixelOpen} 条），见“清单二”。`,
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
  if (shotsOnly.length) {
    w('### 只截图留档的（不比）', '')
    for (const p of shotsOnly) {
      w(`**${p.title}**`, '')
      if (p.proto && p.project) w('| 原型 | 工程 |', '| --- | --- |', `| ![原型](${p.proto}) | ![工程](${p.project}) |`, '')
      else if (p.proto) w(`![原型](${p.proto})`, '')
      else if (p.project) w(`![工程](${p.project})`, '')
    }
  }

  w('## 清单一：已知的差异', '', '每一条是有意的，写明了原因和依据。“解释了几条”是把这一条抹平以后消失的不同的条数。', '')
  w('| 编号 | 差异 | 原因 | 依据 | 解释了几条 |', '| --- | --- | --- | --- | --- |')
  for (const k of KNOWN_DIFFERENCES) {
    const n = results.reduce((sum, r) => sum + r.diffs.filter((d) => d.step === k.id).length, 0)
    w(`| ${k.id} | ${cell(k.title, 500)} | ${cell(k.reason, 800)} | ${cell(k.ref, 400)} | ${n} |`)
  }
  const carried = results.reduce((sum, r) => sum + r.diffs.filter((d) => d.step !== null && !KNOWN_DIFFERENCES.some((k) => k.id === d.step)).length, 0)
  if (carried) w('', `另有 ${carried} 条是被上面的差异带出来的（抹平过程中先变了样、后来消失），逐条见各部分的数据文件。`)
  w('')
  for (const r of results) {
    const list = r.diffs.filter((d) => d.step !== null)
    if (!list.length) continue
    w(`<details><summary>${r.title}：已知差异解释掉的 ${list.length} 条（点开看）</summary>`, '', '| 元素 | 哪一项 | 原型 | 工程 | 归到 |', '| --- | --- | --- | --- | --- |')
    for (const d of list) w(`| ${cell(d.key, 60)} | ${d.prop} | ${cell(d.proto, 60)} | ${cell(d.project, 60)} | ${d.step} |`)
    w('', '</details>', '')
  }

  w('## 清单二：没有解释的差异', '')
  if (!unexplained.length) w('没有。', '')
  else {
    w('| 在哪里 | 元素 | 哪一项 | 原型 | 工程 | 登记的说明 |', '| --- | --- | --- | --- | --- | --- |')
    for (const u of unexplained) {
      const open = OPEN_DIFFERENCES.find((o) => o.where === u.where && o.key === u.key && o.prop === u.prop)
      w(`| ${u.where} | ${cell(u.key, 60)} | ${u.prop} | ${cell(u.proto)} | ${cell(u.project)} | ${open ? cell(open.note, 300) : '**没有登记**'} |`)
    }
    w('')
  }

  w('## 像素比对', '', '已知的差异抹平以后，把各个区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列出，不算不同。', '')
  w('| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |', '| --- | --- | --- | --- | --- | --- | --- | --- |')
  for (const r of results) {
    for (const p of r.pixels) {
      w(`| ${r.title} | ${p.region} | ${p.protoSize} / ${p.projectSize} | ${p.differing} / ${p.total} | ${p.clearlyDiffering} | ${p.maxDelta} | ${p.box ?? '—'} | ${p.diffImage ? `[差异图](${p.diffImage})` : '—'} |`)
    }
  }
  w('', '弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身。', '')

  w('## 没有放进比对的不同', '')
  for (const n of NOT_MEASURED) w(`- ${n.title}（${n.ref}）`)
  w('')
  return lines.join('\n')
}

const SCOPES: Scope[] = ['page', 'tab-intent', 'tab-mis', 'tab-stat', 'tab-band', 'tab-band-pending', 'dialog-review', 'dialog-notify-one', 'dialog-notify-batch', 'dialog-remind', 'dialog-explain', 'dialog-band']

test('汇总成差异清单：没有解释的差异必须和登记的一模一样', async () => {
  expect(results.map((r) => r.scope), '前面十二部分都量过了').toEqual(SCOPES)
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
  expect(got, `没有解释的差异要和 admin-ns-downstream.known.ts 的 OPEN_DIFFERENCES 一模一样。清单在 ${join(OUT, 'content-parity.md')}`).toEqual(want)
})
