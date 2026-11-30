/* PG-O02 企业管理（基础部分）：页面内容与原型（docs/prototype/admin/enterprises.html）的并排比对。
 * 外壳（侧栏、页头、标题、页脚）由 ../pages.spec.ts 比，这里比内容区：标题区、指标卡、三个页签、下游企业详情抽屉和三个弹窗。
 * 办法和“地区与仓库”一样（admin-master-region.spec.ts）：
 *   1. 逐区块原样各截一张图（原型、工程），留作对照；
 *   2. 量两边每个元素的文字、位置、尺寸和计算样式，逐项对比（admin-enterprises.measure.ts）；
 *   3. 把已知的、有意的差异一条一条抹平，看每一条造成了哪些不同（admin-enterprises.known.ts）；
 *   4. 全部抹平以后还剩下的是没有解释的差异；这时把内容应该一模一样的区块和弹窗按像素再比一遍。
 * 没有解释的差异必须和 OPEN_DIFFERENCES 里登记的一模一样，否则不通过。
 * “无库存经营”页签这一批不做（T-M6-20），只截图留档，不比。
 *
 * 结果写到 <PARITY_OUT>/admin-enterprises/（默认 e2e/out/parity/admin-enterprises/）。
 * 留作验收证据的那一份：PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-enterprises */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../../support/env'
import { devState, pagePath } from '../../support/registry'
import { RECT_TOLERANCE, diffId, diffShell, type Diff } from '../diff'
import { KNOWN_DIFFERENCES, NOT_MEASURED, OPEN_DIFFERENCES } from './admin-enterprises.known'
import { measureEnterprises, type Scope } from './admin-enterprises.measure'
import { comparePixels } from './pixels'

const NAME = 'admin-enterprises'
const OUT = join(PARITY_OUT, NAME)
const PROTO_FILE = 'docs/prototype/admin/enterprises.html'
const PROJECT_PATH = pagePath('admin', 'enterprises')
/* 两边的示例数据里都有、都排在第一行的那家下游企业，和第一个购买主体 */
const HY = '苏州恒运钢铁贸易有限公司'
const BUYER = '东岳钢铁集团有限公司'
/* 原型的待审核里入驻来源是“自主注册”的那一份准入申请（工程 mock 的四份都是自主注册） */
const PROTO_ADMISSION = '西安同创供应链管理有限公司'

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
const shotsOnly: { title: string; proto: string | null; project: string }[] = []
let browserName = ''

mkdirSync(join(OUT, 'screenshots'), { recursive: true })

async function settle(page: Page): Promise<void> {
  await page.evaluate(async () => {
    await document.fonts.ready
    await new Promise<void>((r) => requestAnimationFrame(() => requestAnimationFrame(() => r())))
  })
}

const rows = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const openDialog = (page: Page): Locator => page.locator('.el-overlay:visible .el-dialog').last()
const drawer = (page: Page): Locator => page.locator('.el-drawer')
const tabsCard = (page: Page): Locator => page.locator('.stp-content > .card')

/** 打开两边的页面：都停在“下游企业”页签，列表是前 10 家 */
async function openBoth(context: BrowserContext, project: Page): Promise<Page> {
  /* 超级管理员：改数据的按钮都看得到（原型画的是能操作的人看到的样子） */
  const state = devState({ portal: 'admin', role: 'OP_SUPER' })
  await project.addInitScript(
    ([s]) => {
      window.localStorage.setItem('stp-dev-session', s)
      /* 企业管理的 mock 按“mock 的会话”判断是不是运营后台的人 */
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
    },
    [JSON.stringify(state)] as const,
  )
  await project.goto(PROJECT_PATH, { waitUntil: 'networkidle' })
  /* 机器上别的任务在跑构建的时候，开发服务器第一次编页面会慢，多等一会儿 */
  await expect(rows(project.locator('#pane-dn'))).toHaveCount(10, { timeout: 30_000 })
  await expect(project.locator('.stp-page-head .actions button').last()).toHaveText('待审核（4）')
  /* 只在开发模式出现的两个面板，比对时隐藏 */
  await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; }' })

  const proto = await context.newPage()
  await proto.goto(`${PROTOTYPE_URL}/admin/enterprises.html`, { waitUntil: 'networkidle' })
  await expect(rows(proto.locator('#pane-dn'))).toHaveCount(10, { timeout: 30_000 })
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

const measureOf = (page: Page, scope: Scope): Promise<ReturnType<typeof measureEnterprises>> => page.evaluate(measureEnterprises, scope)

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

test.describe.configure({ mode: 'serial' })

test('页面内容：标题区、指标卡、页签、下游企业', async ({ context, page: project, browser }) => {
  test.setTimeout(180_000)
  browserName = `${browser.browserType().name()} ${browser.version()}`
  const proto = await openBoth(context, project)
  const part = newPart('page', '页面：标题区、指标卡、下游企业页签', '两边都是打开页面的样子（“下游企业”页签，前 10 家）。')
  const blocks: [string, string, (p: Page) => Locator][] = [
    ['标题区', '01-page-head', (p) => p.locator('.stp-content .stp-page-head')],
    ['指标卡', '02-stat-cards', (p) => p.locator('.stp-content > .grid.c5')],
    ['页签栏和“下游企业”页签', '03-tab-downstream', tabsCard],
  ]
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project)
  await pixels(part, context, [
    ['标题区', '01-page-head', blocks[0]![2](proto), blocks[0]![2](project)],
    ['指标卡', '02-stat-cards', blocks[1]![2](proto), blocks[1]![2](project)],
    ['页签栏和“下游企业”页签', '03-tab-downstream', tabsCard(proto), tabsCard(project)],
  ])
  save(part)
})

test('“上游企业”页签', async ({ context, page: project }) => {
  test.setTimeout(120_000)
  const proto = await openBoth(context, project)
  const part = newPart('tab-up', '“上游企业”页签', '两边都点“上游企业”页签。')
  for (const p of [proto, project]) {
    await p.locator('#tab-up').click()
    await expect(rows(p.locator('#pane-up')).first()).toBeVisible()
    await p.waitForTimeout(400)
  }
  await shoot(part, '“上游企业”页签', '04-tab-upstream', tabsCard(proto), tabsCard(project))
  await compare(part, proto, project)
  await pixels(part, context, [['“上游企业”页签', '04-tab-upstream', tabsCard(proto), tabsCard(project)]])
  save(part)
})

test('“待审核”页签', async ({ context, page: project }) => {
  test.setTimeout(120_000)
  const proto = await openBoth(context, project)
  const part = newPart('tab-audit', '“待审核”页签', '两边都点“待审核”页签（审核类型停在“全部”）。')
  for (const p of [proto, project]) {
    await p.locator('#tab-audit').click()
    await expect(rows(p.locator('#pane-audit')).first()).toBeVisible()
    await p.waitForTimeout(400)
  }
  await shoot(part, '“待审核”页签', '05-tab-audit', tabsCard(proto), tabsCard(project))
  await compare(part, proto, project)
  await pixels(part, context, [['“待审核”页签', '05-tab-audit', tabsCard(proto), tabsCard(project)]])
  save(part)
})

async function openDrawerOn(p: Page): Promise<void> {
  await rows(p.locator('#pane-dn')).filter({ has: p.locator(`.ent-name b:text-is("${HY}")`) }).locator('.ent-name a').click()
  await expect(drawer(p).locator('.sec-title').last()).toBeVisible()
  await expect(drawer(p).locator('.lock-block')).toBeVisible()
  /* 抽屉滑出来有动画 */
  await p.waitForTimeout(600)
}

test('下游企业详情抽屉', async ({ context, page: project }) => {
  test.setTimeout(180_000)
  const proto = await openBoth(context, project)
  const part = newPart('drawer', '下游企业详情抽屉', `两边都点“${HY}”的名称。`)
  for (const p of [proto, project]) await openDrawerOn(p)
  /* 抽屉比一屏长：从上到下截三张 */
  for (const [i, label] of ['上', '中', '下'].entries()) {
    for (const p of [proto, project]) {
      await drawer(p).locator('.el-drawer__body').evaluate((el, n) => el.scrollTo(0, n === 2 ? el.scrollHeight : n * 720), i)
      await p.waitForTimeout(200)
    }
    await shoot(part, `抽屉（${label}）`, `06-drawer-${i + 1}`, drawer(proto), drawer(project))
  }
  for (const p of [proto, project]) await drawer(p).locator('.el-drawer__body').evaluate((el) => el.scrollTo(0, 0))
  await compare(part, proto, project)
  const lock = (p: Page): Locator => drawer(p).locator('.lock-block')
  for (const p of [proto, project]) await lock(p).scrollIntoViewIfNeeded()
  await pixels(part, context, [['上传数据明细（锁定块）', '06-drawer-lock', lock(proto), lock(project)]])
  save(part)
})

const DIALOGS: { scope: Scope; title: string; file: string; how: string; open(p: Page, which: 'proto' | 'project'): Promise<void> }[] = [
  {
    scope: 'dialog-quota',
    title: '弹窗：调整限流配额',
    file: '07-dialog-quota',
    how: `打开“${HY}”的详情，点“调整限流配额”。`,
    open: async (p) => {
      await openDrawerOn(p)
      await drawer(p).locator('button', { hasText: '调整限流配额' }).click()
    },
  },
  {
    scope: 'dialog-buyer',
    title: '弹窗：上游购买主体详情',
    file: '08-dialog-buyer',
    how: `点“上游企业”页签，再点“${BUYER}”的名称。`,
    open: async (p) => {
      await p.locator('#tab-up').click()
      await rows(p.locator('#pane-up')).filter({ has: p.locator(`.ent-name b:text-is("${BUYER}")`) }).locator('.ent-name a').click()
      await expect(openDialog(p).locator('.el-table__body tr.el-table__row').first()).toBeVisible()
    },
  },
  {
    scope: 'dialog-audit',
    title: '弹窗：准入审核',
    file: '09-dialog-admission',
    how: `点“待审核”页签，点一份入驻来源是“自主注册”的准入申请的“审核”（原型：${PROTO_ADMISSION}；工程：第一份）。`,
    open: async (p, which) => {
      await p.locator('#tab-audit').click()
      const list = rows(p.locator('#pane-audit'))
      const row = which === 'proto' ? list.filter({ hasText: PROTO_ADMISSION }) : list.first()
      await row.locator('button', { hasText: '审核' }).click()
      await expect(openDialog(p).locator('.el-checkbox')).toHaveCount(4)
    },
  },
]

for (const d of DIALOGS) {
  test(d.title, async ({ context, page: project }) => {
    test.setTimeout(120_000)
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
    for (const p of [proto, project]) await p.addStyleTag({ content: '.stp-shell, .el-drawer { visibility: hidden !important; } .el-overlay { visibility: visible; }' })
    await pixels(part, context, [[d.title, d.file, openDialog(proto), openDialog(project)]])
    save(part)
  })
}

test('只截图留档的：“无库存经营”页签（这一批不做），工程多出来的几个弹窗和状态（原型没有画）', async ({ context, page: project }) => {
  test.setTimeout(120_000)
  const proto = await openBoth(context, project)
  for (const p of [proto, project]) {
    await p.locator('#tab-ns').click()
    await p.waitForTimeout(400)
  }
  await tabsCard(proto).screenshot({ path: join(OUT, 'screenshots/10-tab-no-stock.prototype.png'), animations: 'disabled' })
  await tabsCard(project).screenshot({ path: join(OUT, 'screenshots/10-tab-no-stock.project.png'), animations: 'disabled' })
  shotsOnly.push({ title: '“无库存经营”页签：原型是完整的核实与复核，工程这一批只有一段说明（T-M6-20 做）', proto: 'screenshots/10-tab-no-stock.prototype.png', project: 'screenshots/10-tab-no-stock.project.png' })
  await proto.close()

  const shot = async (title: string, file: string, target: Locator): Promise<void> => {
    await project.waitForTimeout(500)
    await target.screenshot({ path: join(OUT, `screenshots/${file}.project.png`), animations: 'disabled' })
    shotsOnly.push({ title, proto: null, project: `screenshots/${file}.project.png` })
  }
  await project.locator('#tab-dn').click()
  await openDrawerOn(project)
  await drawer(project).locator('.sec-title', { hasText: '状态管理' }).scrollIntoViewIfNeeded()
  await drawer(project).locator('button', { hasText: '暂停板块服务' }).click()
  await shot('状态变更（暂停板块服务）：要写依据才能确认。原型点了直接变，没有弹窗', '11-dialog-status', openDialog(project))
  await openDialog(project).getByRole('button', { name: '取消' }).click()
  await drawer(project).locator('button', { hasText: '登记关联关系' }).click()
  await shot('登记关联关系：原型点了直接加一行示例，没有画表单', '12-dialog-affiliation', openDialog(project))
  await openDialog(project).getByRole('button', { name: '取消' }).click()
  await drawer(project).locator('.el-drawer__close-btn').click()

  await project.locator('#tab-up').click()
  await rows(project.locator('#pane-up')).first().locator('.ent-name a').click()
  await openDialog(project).locator('button', { hasText: '新增关联企业' }).click()
  await shot('新增关联企业：原型点了直接加一行示例，没有画表单', '13-dialog-affiliate', openDialog(project))
  await openDialog(project).getByRole('button', { name: '取消' }).click()
  await project.locator('.el-dialog').filter({ hasText: '集团归并的关联企业' }).locator('.el-dialog__footer button').click()

  await project.locator('#tab-audit').click()
  await project.locator('#pane-audit .el-radio-button', { hasText: '上架审核' }).click()
  await shot('待审核里现在没有接口的审核类型（上架审核）：表是空的，说明等哪个任务', '14-audit-waiting', tabsCard(project))
  await project.locator('#pane-audit .el-radio-button', { hasText: '全部' }).click()
  await rows(project.locator('#pane-audit')).nth(2).locator('button', { hasText: '审核' }).click()
  await expect(openDialog(project).locator('.tip-box.orange')).toBeVisible()
  await shot('准入审核：申报的经营大类不在受理范围内的申请，说明为什么不能通过、到哪里办', '15-dialog-admission-blocked', openDialog(project))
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

  w('# PG-O02 企业管理（基础部分）：页面内容与原型的并排比对', '')
  w('这份清单由 `e2e/parity/content/admin-enterprises.spec.ts` 生成，不要手改。重新生成：', '')
  w('```bash', 'cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content admin-enterprises', '```', '')
  w(`- 原型：\`${PROTO_FILE}\`；工程：\`${PROJECT_PATH}\`（开发服务器，接口走前端的 mock）`)
  w(`- 浏览器：${browserName}，视口 1440×900；工程用超级管理员（能看到全部按钮）`)
  w(`- 位置和尺寸相差超过 ${RECT_TOLERANCE} 像素算不同；位置是相对于所在区块（抽屉的内容区、弹窗）左上角的`)
  w('- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`')
  w('- “无库存经营”页签这一批不做（T-M6-20），只截图，不比', '')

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
  if (shotsOnly.length) {
    w('### 只截图留档的（不比）', '')
    for (const p of shotsOnly) {
      w(`**${p.title}**`, '')
      if (p.proto) w('| 原型 | 工程 |', '| --- | --- |', `| ![原型](${p.proto}) | ![工程](${p.project}) |`, '')
      else w(`![工程](${p.project})`, '')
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
      w(`| ${u.where} | ${cell(u.key, 60)} | ${u.prop} | ${cell(u.proto)} | ${cell(u.project)} | ${open ? cell(open.note, 200) : '**没有登记**'} |`)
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

test('汇总成差异清单：没有解释的差异必须和登记的一模一样', async () => {
  expect(results.map((r) => r.scope), '前面七部分都量过了').toEqual(['page', 'tab-up', 'tab-audit', 'drawer', 'dialog-quota', 'dialog-buyer', 'dialog-audit'])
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
  expect(got, `没有解释的差异要和 admin-enterprises.known.ts 的 OPEN_DIFFERENCES 一模一样。清单在 ${join(OUT, 'content-parity.md')}`).toEqual(want)
})
