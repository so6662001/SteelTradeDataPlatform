/* PG-O07 全品类主数据工作台（T-M1-13、T-M1-14）：页面内容与原型（docs/prototype/admin/master-category.html）的并排比对。
 * 外壳（侧栏、页头、标题、页脚）由 ../pages.spec.ts 比，这里比内容区和弹窗：
 *   1. 逐区块、逐页签、逐弹窗原样各截一张图（原型、工程），留作对照；
 *   2. 量两边每个元素的文字、位置、尺寸和计算样式，逐项对比（admin-master-category.measure.ts）；
 *   3. 把已知的、有意的差异一条一条抹平，看每一条造成了哪些不同（admin-master-category.known.ts）；
 *   4. 全部抹平以后还剩下的是没有解释的差异；这时把内容应该一模一样的区块和弹窗按像素再比一遍。
 * 没有解释的差异必须和 OPEN_DIFFERENCES 里登记的一模一样，否则不通过。
 * T-M1-14 做的三个页签（标准取值表、品名披露粒度、规格归一）和两个区块（草稿与待复核的变更、待映射队列）同样逐元素比；
 * T-M1-14 做的几个弹窗和编辑器的第二、三步没有放进比对（哪些、为什么、在哪里看，见 known.ts 的 NOT_MEASURED）。
 *
 * 结果写到 <PARITY_OUT>/admin-master-category/（默认 e2e/out/parity/admin-master-category/）。
 * 留作验收证据的那一份：
 *   PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content parity/content/admin-master-category.spec.ts */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../../support/env'
import { devState, pagePath } from '../../support/registry'
import { RECT_TOLERANCE, diffId, diffShell, type Diff } from '../diff'
import type { Measured } from '../measure'
import { KNOWN_DIFFERENCES, NOT_MEASURED, OPEN_DIFFERENCES, type Scope } from './admin-master-category.known'
import { measureCategory } from './admin-master-category.measure'
import { comparePixels } from './pixels'

const NAME = 'admin-master-category'
const OUT = join(PARITY_OUT, NAME)
const PROTO_FILE = 'docs/prototype/admin/master-category.html'
const PROJECT_PATH = pagePath('admin', 'master-category')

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
const shotsOnly: { title: string; proto: string | null; project: string | null }[] = []
let browserName = ''

mkdirSync(join(OUT, 'screenshots'), { recursive: true })

async function settle(page: Page): Promise<void> {
  await page.evaluate(async () => {
    await document.fonts.ready
    await new Promise<void>((r) => requestAnimationFrame(() => requestAnimationFrame(() => r())))
  })
}

const PROTO_TODAY = '2026-11-24'

const OVERVIEW = '全品类总览'
const DIM = '统计维度模板、计量单位与分段字典'
const CATCHG = '大类变更'
const SCOPE = '品类受理范围'
const PEND = '草稿与待复核的变更'
const MAINTAIN = '主数据维护'
const BRAND = '生产厂家与品牌'
const QUEUE = '待映射队列'
const LOGS = '主数据变更日志'

/** 内容区里按标题找一张卡片（只看卡片自己的标题栏，不看里面小节的） */
const card = (page: Page, title: string): Locator => page.locator(`.stp-content .card:has(> .card-title > span:has-text("${title}"))`)
const rows = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const rowOf = (root: Locator, name: string): Locator => root.locator('.el-table__body tr.el-table__row, table.plain-table > tbody > tr').filter({ has: root.page().locator(`td:first-child b:text-is("${name}")`) })
const openDialog = (page: Page): Locator => page.locator('.el-overlay:visible .el-dialog').last()

/** 在下拉框里选一项（两边的下拉框都是 Element Plus 的） */
async function pick(page: Page, select: Locator, label: string): Promise<void> {
  await select.click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ has: page.locator(`span:text-is("${label}")`) }).first().click()
}

/** 打开两边的页面：都是打开时的样子（选中螺纹钢，“统计维度模板”页签、“材质（牌号）与别名库”页签） */
async function openBoth(context: BrowserContext, project: Page): Promise<Page> {
  /* 超级管理员：改数据的按钮都看得到，“格子达标与上卷率监控”也进得去（原型画的是能操作的人看到的样子） */
  const state = devState({ portal: 'admin', role: 'OP_SUPER' })
  await project.addInitScript(
    ([s]) => {
      window.localStorage.setItem('stp-dev-session', s)
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
    },
    [JSON.stringify(state)] as const,
  )
  /* 原型的“今天”是写死的（docs/prototype/assets/js/mock.js 里的 TODAY），弹窗里生效日期的默认值、最早日期都从它算。
   * 工程用的是真的今天，所以把工程这一页的时钟拨到同一天，两边才比得了 */
  await project.clock.setFixedTime(new Date(`${PROTO_TODAY}T10:00:00+08:00`))
  await project.goto(PROJECT_PATH, { waitUntil: 'networkidle' })
  /* 机器上别的任务在跑构建的时候，开发服务器第一次编页面会慢，多等一会儿 */
  await expect(rows(card(project, OVERVIEW))).toHaveCount(9, { timeout: 30_000 })
  await expect(rows(card(project, BRAND))).toHaveCount(9)
  await expect(rows(card(project, LOGS))).toHaveCount(9)
  await expect(rows(card(project, MAINTAIN)).first()).toBeVisible()
  /* 只在开发模式出现的两个面板，比对时隐藏 */
  await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; }' })

  const proto = await context.newPage()
  await proto.goto(`${PROTOTYPE_URL}/admin/master-category.html`, { waitUntil: 'networkidle' })
  await expect(rows(card(proto, OVERVIEW)).first()).toBeVisible({ timeout: 30_000 })
  await expect(rows(card(proto, MAINTAIN)).first()).toBeVisible()
  await settle(proto)
  await settle(project)
  return proto
}

/** 截一个区块。页头是吸顶的，区块滚到最上面的时候会被它压住一截；截图的时候让它不吸顶（它占的位置不变，页面不会动） */
const SNAP = { animations: 'disabled', style: '.stp-header { position: static !important; }' } as const
const snap = (target: Locator, path?: string): Promise<Buffer> => target.screenshot({ ...SNAP, path })

async function shoot(part: PartResult, block: string, file: string, proto: Locator, project: Locator): Promise<void> {
  const shot = { block, proto: `screenshots/${file}.prototype.png`, project: `screenshots/${file}.project.png` }
  await snap(proto, join(OUT, shot.proto))
  await snap(project, join(OUT, shot.project))
  part.screenshots.push(shot)
}

const measureOf = (page: Page, scope: Scope): Promise<Measured[]> => page.evaluate(measureCategory, scope)

/** 原样量一遍，再一条一条抹平已知的差异，记下每一条解释了哪些 */
async function compare(part: PartResult, proto: Page, project: Page): Promise<void> {
  const measure = async (): Promise<{ proto: Measured[]; project: Measured[] }> => {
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
  if (process.env.PARITY_DEBUG) {
    /* 抹平以后还剩下的不同，取值是抹平以后的（清单里写的是原样的取值），查原因用 */
    mkdirSync(join(OUT, 'debug'), { recursive: true })
    writeFileSync(join(OUT, `debug/remaining-${part.scope}.json`), JSON.stringify(current, null, 1) + '\n')
  }
  /* 量得出来才算数 */
  expect(m0.proto.length, '原型量到的元素个数').toBeGreaterThan(10)
  expect(m0.project.length, '工程量到的元素个数').toBeGreaterThan(10)
}

async function pixels(part: PartResult, context: BrowserContext, regions: [string, string, Locator, Locator][]): Promise<void> {
  const helper = await context.newPage()
  for (const [region, file, a, b] of regions) {
    /* 两边先滚回最上面：抹平以后页面的高度变了，还停在原来滚到的地方，截出来会被吸顶的页头压住一截 */
    for (const l of [a, b]) {
      await l.evaluate((el) => {
        for (let p: Element | null = el; p; p = p.parentElement) p.scrollTop = 0
        window.scrollTo(0, 0)
      })
      await settle(l.page())
    }
    const shotA = await snap(a)
    const shotB = await snap(b)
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

test('页面内容：标题区、指标卡和九张卡片（打开页面的样子）', async ({ context, page: project, browser }) => {
  test.setTimeout(240_000)
  browserName = `${browser.browserType().name()} ${browser.version()}`
  const proto = await openBoth(context, project)
  const part = newPart('page', '页面：标题区、指标卡和九张卡片', '两边都是打开页面的样子（主数据维护里选中螺纹钢）。')
  const blocks: [string, string, (p: Page) => Locator][] = [
    ['标题区', '01-page-head', (p) => p.locator('.stp-content .stp-page-head')],
    ['指标卡', '02-stat-cards', (p) => p.locator('.stp-content > .grid.c5')],
    ['全品类总览', '03-overview', (p) => card(p, OVERVIEW)],
    ['统计维度模板、计量单位与分段字典（“统计维度模板”页签）', '04-dim-templates', (p) => card(p, DIM)],
    ['大类变更', '05-category-change', (p) => card(p, CATCHG)],
    ['品类受理范围', '06-scope', (p) => card(p, SCOPE)],
    ['主数据维护（“材质（牌号）与别名库”页签）', '07-maintain-material', (p) => card(p, MAINTAIN)],
    ['生产厂家与品牌', '08-brand', (p) => card(p, BRAND)],
    ['主数据变更日志', '09-change-log', (p) => card(p, LOGS)],
    ['草稿与待复核的变更', '43-pending', (p) => card(p, PEND)],
    ['待映射队列', '44-queue', (p) => card(p, QUEUE)],
  ]
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project)
  await pixels(part, context, PIXEL_BLOCKS.page.map((i) => [blocks[i]![0], blocks[i]![1], blocks[i]![2](proto), blocks[i]![2](project)]))
  save(part)
})

/* 抹平以后内容应该一模一样、按像素再比的区块（下标对应上面 blocks 的顺序）。
 * 别的区块里是数据（两边的数、行不同），不按像素比，看截图和逐元素的比对。 */
const PIXEL_BLOCKS = { page: [0, 1, 4, 5, 7] }

const TABS: { scope: Scope; title: string; file: string; how: string; block: string; open(p: Page): Promise<void>; pixels: boolean }[] = [
  {
    scope: 'dim-unit',
    title: '“品名归属与计量单位”页签',
    file: '10-dim-unit',
    how: '两边都点“品名归属与计量单位”页签。',
    block: DIM,
    open: async (p) => {
      await card(p, DIM).locator('#tab-unit').click()
      await expect(card(p, DIM).locator('#pane-unit table.plain-table').first()).toBeVisible()
    },
    pixels: true,
  },
  {
    scope: 'dim-band',
    title: '“分段字典”页签',
    file: '11-dim-band',
    how: '两边都点“分段字典”页签，品名选“工字钢”（型材，两个维度都有分段）。',
    block: DIM,
    open: async (p) => {
      await card(p, DIM).locator('#tab-band').click()
      await pick(p, card(p, DIM).locator('#pane-band .el-select').first(), '工字钢')
      await expect(card(p, DIM).locator('#pane-band table.plain-table > tbody > tr')).toHaveCount(2)
    },
    pixels: true,
  },
  {
    scope: 'dim-val',
    title: '“标准取值表”页签',
    file: '40-dim-value-table',
    how: '两边都点“标准取值表”页签。',
    block: DIM,
    open: async (p) => {
      await card(p, DIM).locator('#tab-val').click()
      await expect(card(p, DIM).locator('#pane-val table.plain-table').first().locator('> tbody > tr')).toHaveCount(20)
    },
    pixels: false,
  },
  {
    scope: 'dim-open',
    title: '“品名披露粒度”页签',
    file: '41-dim-open-grain',
    how: '两边都点“品名披露粒度”页签。',
    block: DIM,
    open: async (p) => {
      await card(p, DIM).locator('#tab-open').click()
      await expect(card(p, DIM).locator('#pane-open table.plain-table > tbody > tr').first()).toBeVisible()
    },
    pixels: false,
  },
  {
    scope: 'dim-norm',
    title: '“规格归一”页签（含归一回补批次）',
    file: '42-dim-norm',
    how: '两边都点“规格归一”页签（“试一试”里是默认的方矩管和 100*50*2.75）。',
    block: DIM,
    open: async (p) => {
      await card(p, DIM).locator('#tab-norm').click()
      await expect(card(p, DIM).locator('#pane-norm .norm-res')).toBeVisible()
      await expect(card(p, DIM).locator('#pane-norm .bf-stat')).toHaveCount(3)
    },
    pixels: false,
  },
  {
    scope: 'mt-spec',
    title: '主数据维护：“规格属性模板与规格段方案”页签',
    file: '12-maintain-spec',
    how: '两边都点“规格属性模板与规格段方案”页签（选中的品名是螺纹钢）。',
    block: MAINTAIN,
    open: async (p) => {
      await card(p, MAINTAIN).locator('#tab-spec').click()
      await expect(card(p, MAINTAIN).locator('#pane-spec .kv')).toBeVisible()
    },
    pixels: false,
  },
  {
    scope: 'mt-compat',
    title: '主数据维护：“兼容性规则”页签',
    file: '13-maintain-compat',
    how: '两边都点“兼容性规则”页签。',
    block: MAINTAIN,
    open: async (p) => {
      await card(p, MAINTAIN).locator('#tab-compat').click()
      await expect(rows(card(p, MAINTAIN).locator('#pane-compat')).first()).toBeVisible()
    },
    pixels: false,
  },
  {
    scope: 'mt-unit',
    title: '主数据维护：“计量单位与理论重量换算”页签',
    file: '14-maintain-unit',
    how: '两边都点“计量单位与理论重量换算”页签。',
    block: MAINTAIN,
    open: async (p) => {
      await card(p, MAINTAIN).locator('#tab-unit').click()
      await expect(rows(card(p, MAINTAIN).locator('#pane-unit')).first()).toBeVisible()
    },
    pixels: false,
  },
  {
    scope: 'mt-rules',
    title: '主数据维护：“分品类质量规则集”页签',
    file: '15-maintain-rules',
    how: '两边都点“分品类质量规则集”页签。',
    block: MAINTAIN,
    open: async (p) => {
      await card(p, MAINTAIN).locator('#tab-rules').click()
      await expect(card(p, MAINTAIN).locator('#pane-rules .el-table')).toBeVisible()
    },
    pixels: false,
  },
]

for (const t of TABS) {
  test(t.title, async ({ context, page: project }) => {
    test.setTimeout(150_000)
    const proto = await openBoth(context, project)
    const part = newPart(t.scope, t.title, t.how)
    for (const p of [proto, project]) {
      await t.open(p)
      /* 页签切换有动画 */
      await p.waitForTimeout(400)
    }
    await shoot(part, t.title, t.file, card(proto, t.block), card(project, t.block))
    await compare(part, proto, project)
    if (t.pixels) {
      /* 卡片上面的区块两边不一样高（这一部分没有抹平它们），卡片落在页面上不同的小数位置，文字会差一个像素。
       * 按像素比以前把卡片上面的区块都藏起来，两边的卡片就落在同一个位置 */
      for (const p of [proto, project]) {
        await card(p, t.block).evaluate((el) => {
          for (let prev = el.previousElementSibling; prev; prev = prev.previousElementSibling) (prev as HTMLElement).style.display = 'none'
        })
      }
      await pixels(part, context, [[t.title, t.file, card(proto, t.block), card(project, t.block)]])
    }
    save(part)
  })
}

const dimRow = (p: Page, pane: string, name: string): Locator => card(p, DIM).locator(`#pane-${pane} table.plain-table > tbody > tr`).filter({ has: p.locator(`td:first-child b:text-is("${name}")`) })

const DIALOGS: { scope: Scope; title: string; file: string; how: string; open(p: Page, which: 'proto' | 'project'): Promise<void>; pixels: boolean }[] = [
  {
    scope: 'dlg-grain',
    title: '弹窗：配置披露粒度',
    file: '20-dialog-grain',
    how: '点全品类总览里“冷轧及涂镀”一行的“披露粒度”。',
    open: (p) => rowOf(card(p, OVERVIEW), '冷轧及涂镀').locator('button', { hasText: '披露粒度' }).click(),
    pixels: true,
  },
  {
    scope: 'dlg-depth',
    title: '弹窗：提升标准化深度',
    file: '21-dialog-depth',
    how: '点全品类总览里“冷轧及涂镀”一行的“提升深度”。',
    open: (p) => rowOf(card(p, OVERVIEW), '冷轧及涂镀').locator('button', { hasText: '提升深度' }).click(),
    pixels: true,
  },
  {
    scope: 'dlg-split',
    title: '弹窗：拆分归口项',
    file: '22-dialog-split',
    how: '点全品类总览里“管材”一行的“拆分归口”。',
    open: (p) => rowOf(card(p, OVERVIEW), '管材').locator('button', { hasText: '拆分归口' }).click(),
    pixels: false,
  },
  {
    scope: 'dlg-cc',
    title: '弹窗：大类变更（品名调到另一个大类）',
    file: '23-dialog-category-change',
    how: '点大类变更卡片的“品名调到另一个大类”，表单还没有填。',
    open: (p) => card(p, CATCHG).locator('.card-title button', { hasText: '品名调到另一个大类' }).click(),
    pixels: true,
  },
  {
    scope: 'dlg-scope',
    title: '弹窗：维护品类受理范围',
    file: '24-dialog-scope',
    how: '点品类受理范围卡片的“维护范围”。',
    open: (p) => card(p, SCOPE).locator('.card-title button', { hasText: '维护范围' }).click(),
    pixels: true,
  },
  {
    scope: 'dlg-np',
    title: '弹窗：新增标准品名',
    file: '25-dialog-new-product',
    how: '点主数据维护卡片的“新增品名”（选中的品名是螺纹钢）。',
    open: (p) => card(p, MAINTAIN).locator('.card-title button', { hasText: '新增品名' }).click(),
    pixels: true,
  },
  {
    scope: 'dlg-ed-tpl',
    title: '主数据编辑器：统计维度模板',
    file: '26-editor-template',
    how: '点统计维度模板里“板材”一行的“编辑”。',
    open: (p) => dimRow(p, 'tpl', '板材').locator('button', { hasText: '编辑' }).click(),
    pixels: true,
  },
  {
    scope: 'dlg-ed-unit',
    title: '主数据编辑器：品名归属与计量单位（钢材大类）',
    file: '27-editor-unit-steel',
    how: '点“品名归属与计量单位”页签，再点“管材”一行的“编辑”。',
    open: async (p) => {
      await card(p, DIM).locator('#tab-unit').click()
      await dimRow(p, 'unit', '管材').locator('button', { hasText: '编辑' }).click()
    },
    pixels: true,
  },
  {
    scope: 'dlg-ed-unit-ns',
    title: '主数据编辑器：品名归属与计量单位（非钢材大类）',
    file: '28-editor-unit-quantity',
    how: '点“品名归属与计量单位”页签，再点“配套辅材”一行的“编辑”。',
    open: async (p) => {
      await card(p, DIM).locator('#tab-unit').click()
      await dimRow(p, 'unit', '配套辅材').locator('button', { hasText: '编辑' }).click()
      await expect(openDialog(p).locator('table.plain-table > tbody > tr').first()).toBeVisible()
    },
    pixels: true,
  },
  {
    scope: 'dlg-ed-sec',
    title: '主数据编辑器：型材第二维度',
    file: '29-editor-second-dim',
    how: '点“品名归属与计量单位”页签。原型：点“T 型钢”（新增品名，尚未配置）一行的“去配置”，再选“负差段”；工程：把“工字钢”的第二维度改选成“负差段”（mock 里没有尚未配置的品名；原型在表里改下拉框是直接提交，不开编辑器）。',
    open: async (p, which) => {
      await card(p, DIM).locator('#tab-unit').click()
      const row = (name: string): Locator => card(p, DIM).locator('#pane-unit table.plain-table > tbody > tr').filter({ has: p.locator(`td:first-child b:text-is("${name}")`) }).last()
      if (which === 'proto') {
        await row('T 型钢').locator('button', { hasText: '去配置' }).click()
        await openDialog(p).locator('.el-radio', { hasText: '负差段' }).click()
      } else await pick(p, row('工字钢').locator('.el-select').first(), '负差段')
    },
    pixels: true,
  },
  {
    scope: 'dlg-ed-band',
    title: '主数据编辑器：分段字典（数值段）',
    file: '30-editor-band-cuts',
    how: '点“分段字典”页签，品名选“碳结钢”，点“规格段”一行的“编辑分段点”。',
    open: async (p) => {
      await card(p, DIM).locator('#tab-band').click()
      await pick(p, card(p, DIM).locator('#pane-band .el-select').first(), '碳结钢')
      await card(p, DIM).locator('#pane-band table.plain-table > tbody > tr').first().locator('button', { hasText: '编辑分段点' }).click()
      await expect(openDialog(p).locator('.seg-line').first()).toBeVisible()
    },
    pixels: true,
  },
  {
    scope: 'dlg-ed-group',
    title: '主数据编辑器：分段字典（按规格归组）',
    file: '31-editor-band-groups',
    how: '点“分段字典”页签，品名选“H 型钢”，点“规格段”一行的“编辑分段点”（H 型钢的规格段是按系列归组的：HW、HM、HN）。',
    open: async (p) => {
      await card(p, DIM).locator('#tab-band').click()
      await pick(p, card(p, DIM).locator('#pane-band .el-select').first(), 'H 型钢')
      await card(p, DIM).locator('#pane-band table.plain-table > tbody > tr').first().locator('button', { hasText: '编辑分段点' }).click()
      await expect(openDialog(p).locator('.seg-line').first()).toBeVisible()
    },
    pixels: true,
  },
  {
    scope: 'dlg-ed-brand',
    title: '主数据编辑器：生产厂家与品牌',
    file: '32-editor-brand',
    how: '点生产厂家与品牌里“东岳钢铁”一行的“编辑”。',
    open: (p) => rowOf(card(p, BRAND), '东岳钢铁').locator('button', { hasText: '编辑' }).click(),
    pixels: true,
  },
  {
    scope: 'dlg-publish',
    title: '弹窗：发布字典版本',
    file: '33-dialog-publish',
    how: '点标题区的“发布字典版本”。',
    open: (p) => p.locator('.stp-page-head .actions button', { hasText: '发布字典版本' }).click(),
    pixels: true,
  },
]

for (const d of DIALOGS) {
  test(d.title, async ({ context, page: project }) => {
    test.setTimeout(150_000)
    const proto = await openBoth(context, project)
    const part = newPart(d.scope, d.title, d.how)
    for (const [which, p] of [['proto', proto], ['project', project]] as const) {
      await d.open(p, which)
      await expect(openDialog(p)).toBeVisible()
      /* 等弹窗打开的动画走完，位置才是最终的 */
      await p.waitForTimeout(600)
    }
    await shoot(part, d.title, d.file, openDialog(proto), openDialog(project))
    await compare(part, proto, project)
    if (d.pixels) {
      /* 弹窗的高度不是整数，截图最下面一行透出后面的页面；页面内容在前面比过，这里把它藏起来只比弹窗 */
      for (const p of [proto, project]) await p.addStyleTag({ content: '.stp-shell { visibility: hidden !important; } .el-overlay { visibility: visible; }' })
      await pixels(part, context, [[d.title, d.file, openDialog(proto), openDialog(project)]])
    }
    save(part)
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

  w('# PG-O07 全品类主数据工作台（T-M1-13、T-M1-14）：页面内容与原型的并排比对', '')
  w('这份清单由 `e2e/parity/content/admin-master-category.spec.ts` 生成，不要手改。重新生成：', '')
  w('```bash', 'cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content parity/content/admin-master-category.spec.ts', '```', '')
  w(`- 原型：\`${PROTO_FILE}\`；工程：\`${PROJECT_PATH}\`（开发服务器，接口走前端的 mock；mock 的示例数据是各个后端任务按契约写的，和原型的示例不全一样）`)
  w(`- 浏览器：${browserName}，视口 1440×900；工程用超级管理员（能看到全部按钮）`)
  w(`- 位置和尺寸相差超过 ${RECT_TOLERANCE} 像素算不同；位置是相对于所在区块（弹窗）左上角的`)
  w(`- 原型的“今天”是写死的 ${PROTO_TODAY}，比对时把工程页面的时钟拨到同一天（弹窗里生效日期的默认值、最早日期从今天算）`)
  w('- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`')
  w('- T-M1-14 做的三个页签（标准取值表、品名披露粒度、规格归一和归一回补批次）和两个区块（草稿与待复核的变更、待映射队列）同样逐元素比；没有放进比对的见最后一节', '')

  w('## 结论', '')
  w('| 比的部分 | 量到的元素（原型 / 工程） | 比了多少项 | 原样比不同的 | 已知差异解释掉的 | 没有解释的 |', '| --- | --- | --- | --- | --- | --- |')
  for (const r of results) {
    const left = r.diffs.filter((d) => d.step === null).length + r.late.length
    w(`| ${r.title} | ${r.elements.proto} / ${r.elements.project} | ${r.compared} | ${r.diffs.length} | ${r.diffs.length - r.diffs.filter((d) => d.step === null).length} | ${left} |`)
  }
  w(`| 合计 | | ${total} | ${raw} | ${explained} | ${unexplained.filter((u) => !u.where.includes('像素')).length} |`, '')
  w(
    unexplained.length === 0
      ? '**没有解释的差异：0 条。** 原样比出来的每一条不同都归到了下面“清单一”的某一条已知差异名下；抹平以后按像素比的区块，没有明显不同的像素。'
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
    w('### 只截图、不比的', '')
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
    w(`| ${k.id} | ${cell(k.title, 400)} | ${cell(k.reason, 700)} | ${cell(k.ref, 300)} | ${n} |`)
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

  w('## 像素比对', '', '已知的差异抹平以后，把内容应该一模一样的区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列出，不算不同。', '')
  w('| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |', '| --- | --- | --- | --- | --- | --- | --- | --- |')
  for (const r of results) {
    for (const p of r.pixels) {
      w(`| ${r.title} | ${p.region} | ${p.protoSize} / ${p.projectSize} | ${p.differing} / ${p.total} | ${p.clearlyDiffering} | ${p.maxDelta} | ${p.box ?? '—'} | ${p.diffImage ? `[差异图](${p.diffImage})` : '—'} |`)
    }
  }
  w('', PIXEL_NOTE, '')

  w('## 没有放进比对的不同', '')
  for (const n of NOT_MEASURED) w(`- ${n.title}（${n.ref}）`)
  w('')
  return lines.join('\n')
}

const PIXEL_NOTE = '没有列在上面的区块和弹窗里有数据（数、行、取值两边不同，抹平是把一边的格子换成另一边的，换过以后再按像素比没有意义），不按像素比，看上面的截图和逐元素的比对。'

test('汇总成差异清单：没有解释的差异必须和登记的一模一样', async () => {
  expect(results.map((r) => r.scope), '前面各部分都量过了').toEqual(['page', ...TABS.map((t) => t.scope), ...DIALOGS.map((d) => d.scope)])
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
        shotsOnly,
        notMeasured: NOT_MEASURED,
      },
      null,
      1,
    ) + '\n',
  )

  const id = (d: { where: string; key: string; prop: string }): string => `${d.where} | ${d.key} | ${d.prop}`
  const got = unexplained.map(id).sort()
  const want = OPEN_DIFFERENCES.map(id).sort()
  expect(got, `没有解释的差异要和 admin-master-category.known.ts 的 OPEN_DIFFERENCES 一模一样。清单在 ${join(OUT, 'content-parity.md')}`).toEqual(want)
})
