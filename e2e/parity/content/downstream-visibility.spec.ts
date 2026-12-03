/* PG-D08 名称可见性设置：页面内容与原型（docs/prototype/downstream/visibility.html）的并排比对。
 * 外壳（侧栏、页头、标题、页脚）由 ../pages.spec.ts 比，这里比内容区的各个区块、另外四个状态（选了匿名、选了指定厂家、选了不上架、改了画像）和两个弹窗：
 *   1. 逐区块原样各截一张图（原型、工程），留作对照；
 *   2. 量两边每个元素的文字、位置、尺寸和计算样式，逐项对比（downstream-visibility.measure.ts）；
 *   3. 把已知的、有意的差异一条一条抹平，看每一条造成了哪些不同（downstream-visibility.known.ts）；
 *   4. 全部抹平以后还剩下的是没有解释的差异；这时把内容应该一模一样的区块和弹窗按像素再比一遍。
 * 没有解释的差异必须和 OPEN_DIFFERENCES 里登记的一模一样，否则不通过。
 *
 * 这一页上没有密钥、令牌一类的内容，截图不用盖。
 *
 * 结果写到 <PARITY_OUT>/downstream-visibility/（默认 e2e/out/parity/downstream-visibility/）。
 * 留作验收证据的那一份：PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content downstream-visibility */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../../support/env'
import { devState, pagePath } from '../../support/registry'
import { RECT_TOLERANCE, diffId, diffShell, type Diff } from '../diff'
import type { Measured } from '../measure'
import { KNOWN_DIFFERENCES, NOT_MEASURED, OPEN_DIFFERENCES, type Scope } from './downstream-visibility.known'
import { measureVisibilityDialog, measureVisibilityPage } from './downstream-visibility.measure'
import { comparePixels } from './pixels'

const NAME = 'downstream-visibility'
const OUT = join(PARITY_OUT, NAME)
const PROTO_FILE = 'docs/prototype/downstream/visibility.html'
const PROJECT_PATH = pagePath('downstream', 'visibility')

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

/** 按标题开头的字找卡片（“上架方式”和“画像与上架方式变更记录”要分得开） */
const card = (page: Page, title: string): Locator => page.locator('.stp-content .card').filter({ has: page.locator('.card-title > span', { hasText: new RegExp(`^\\s*${title}`) }) })
const modeCard = (page: Page, name: string): Locator => card(page, '上架方式').locator('.option-card').filter({ has: page.locator('h4', { hasText: name }) })
const formItem = (page: Page, label: string): Locator => card(page, '企业画像自主申报').locator('.el-form-item').filter({ has: page.locator(`.el-form-item__label:text-is("${label}")`) })
const openDialog = (page: Page): Locator => page.locator('.el-overlay:visible .el-dialog').last()
const option = (page: Page, name: string): Locator => page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: name })

/** 打开两边的页面 */
async function openBoth(context: BrowserContext, project: Page): Promise<Page> {
  /* 企业管理员：能改的人看到的样子（原型画的就是这个） */
  const state = devState({ portal: 'downstream', role: 'DN_ADMIN' })
  await project.addInitScript(
    ([s]) => {
      window.localStorage.setItem('stp-dev-session', s)
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'downstream' }))
    },
    [JSON.stringify(state)] as const,
  )
  await project.goto(PROJECT_PATH, { waitUntil: 'networkidle' })
  await expect(card(project, '上架方式').locator('.option-card')).toHaveCount(5)
  await expect(card(project, '画像与上架方式变更记录').locator('.el-table__body tr.el-table__row')).toHaveCount(7)
  await expect(card(project, '企业画像自主申报').locator('.el-cascader input')).not.toHaveValue('')
  /* 只在开发模式出现的两个面板，比对时隐藏 */
  await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; }' })

  const proto = await context.newPage()
  await proto.goto(`${PROTOTYPE_URL}/downstream/visibility.html`, { waitUntil: 'networkidle' })
  await expect(card(proto, '上架方式').locator('.option-card')).toHaveCount(5)
  await expect(card(proto, '画像与上架方式变更记录').locator('.el-table__body tr.el-table__row')).toHaveCount(7)
  await settle(proto)
  await settle(project)
  return proto
}

/* 截区块时页头不许粘在视口顶上：点过下面的卡片以后页面滚动了，粘着的页头会盖住区块的上沿（页头是外壳的，由 ../pages.spec.ts 比） */
const SNAP = { animations: 'disabled', style: '.stp-header { position: static !important; }' } as const

async function shoot(part: PartResult, block: string, file: string, proto: Locator, project: Locator): Promise<void> {
  const shot = { block, proto: `screenshots/${file}.prototype.png`, project: `screenshots/${file}.project.png` }
  await proto.screenshot({ path: join(OUT, shot.proto), ...SNAP })
  await project.screenshot({ path: join(OUT, shot.project), ...SNAP })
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
    const r = await comparePixels(helper, await a.screenshot(SNAP), await b.screenshot(SNAP))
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

const BLOCKS: Block[] = [
  ['标题区', 'page-head', (p) => p.locator('.stp-content .stp-page-head')],
  ['状态条', 'status-line', (p) => p.locator('.stp-content .status-line')],
  ['名录对谁可见', 'who', (p) => p.locator('.stp-content > .el-alert')],
  ['上架方式', 'mode', (p) => card(p, '上架方式')],
  ['企业画像', 'profile', (p) => card(p, '企业画像自主申报')],
  ['名录预览', 'preview', (p) => card(p, '厂家在名录中看到的你')],
  ['变更记录', 'changes', (p) => card(p, '画像与上架方式变更记录')],
]
const blocksOf = (names: string[], prefix: string): Block[] => BLOCKS.filter(([b]) => names.includes(b)).map(([b, file, of]) => [b, `${prefix}-${file}`, of])

/** 在一个多选的下拉里选上这几项（点开、逐个点、点标题收起来） */
async function pickMany(page: Page, select: Locator, names: string[]): Promise<void> {
  await select.locator('.el-select__suffix').click()
  for (const n of names) await option(page, n).click()
  await page.keyboard.press('Escape')
  await page.locator('.stp-page-head p').click()
}

/** 画像改两处：钢材的规模档换成“100 万吨以上”，经营大类里去掉“热轧板卷” */
async function editProfile(page: Page): Promise<void> {
  await formItem(page, '规模档（钢材）').locator('.el-select').click()
  await option(page, '100 万吨以上').click()
  const cats = formItem(page, '经营大类').locator('.el-form-item__content > .el-select')
  await cats.locator('.el-tag').filter({ hasText: '热轧板卷' }).locator('.el-tag__close').click()
  await page.locator('.stp-page-head p').click()
  await expect(card(page, '企业画像自主申报').locator(':scope > .tip-box')).toBeVisible()
}

test.describe.configure({ mode: 'serial' })

test('页面内容：打开时的各个区块', async ({ context, page: project, browser }) => {
  test.setTimeout(180_000)
  browserName = `${browser.browserType().name()} ${browser.version()}`
  const proto = await openBoth(context, project)
  const part = newPart('page', '页面内容（打开时）', '原型：打开页面。工程：以企业管理员打开页面。两边都是已上架、实名上架。')
  const blocks = blocksOf(BLOCKS.map(([b]) => b), '01')
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project, measureVisibilityPage)
  await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-page.json'), JSON.stringify(part, null, 1) + '\n')
})

const STATES: { scope: Scope; title: string; prefix: string; how: string; blocks: string[]; only: string[]; enter(p: Page, isProject: boolean): Promise<void> }[] = [
  {
    scope: 'anon',
    title: '选了“匿名上架”，还没有确认',
    prefix: '02-anon',
    how: '两边都点“匿名上架”卡片。',
    blocks: ['上架方式', '名录预览'],
    only: ['上架方式', '名录预览'],
    enter: async (p) => {
      await modeCard(p, '匿名上架').click()
      await expect(card(p, '上架方式').locator('.pick-bar')).toBeVisible()
    },
  },
  {
    scope: 'white',
    title: '选了“只对指定厂家可见”，白名单里是东岳钢铁、海川特钢',
    prefix: '03-white',
    how: '两边都点“只对指定厂家可见”卡片。原型的白名单里预先放着东岳钢铁、海川特钢；工程的是空的，在下拉里选上这两家。',
    blocks: ['上架方式', '名录预览'],
    only: ['上架方式', '名录预览'],
    enter: async (p, isProject) => {
      await modeCard(p, '只对指定厂家可见').click()
      if (isProject) await pickMany(p, modeCard(p, '只对指定厂家可见').locator('.el-select'), ['东岳钢铁', '海川特钢'])
      await expect(card(p, '上架方式').locator('.pick-bar')).toContainText('2 家厂家')
    },
  },
  {
    scope: 'none',
    title: '选了“不上架”，还没有确认',
    prefix: '04-none',
    how: '两边都点“不上架”卡片。',
    blocks: ['上架方式', '名录预览'],
    only: ['上架方式', '名录预览'],
    enter: async (p) => {
      await modeCard(p, '不上架').click()
      await expect(card(p, '厂家在名录中看到的你').locator('.empty-block')).toBeVisible()
    },
  },
  {
    scope: 'profile',
    title: '画像改了两处，还没有确认',
    prefix: '05-profile',
    how: '两边都把“规模档（钢材）”换成“100 万吨以上”，在“经营大类”里去掉“热轧板卷”。',
    blocks: ['标题区', '企业画像', '名录预览'],
    only: ['标题区', '画像和预览', '企业画像', '名录预览'],
    enter: (p) => editProfile(p),
  },
]

for (const s of STATES) {
  test(`页面的另一个状态：${s.title}`, async ({ context, page: project }) => {
    test.setTimeout(150_000)
    const proto = await openBoth(context, project)
    const part = newPart(s.scope, s.title, s.how)
    await s.enter(proto, false)
    await s.enter(project, true)
    const blocks = blocksOf(s.blocks, s.prefix)
    for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
    await compare(part, proto, project, measureVisibilityPage, s.only)
    await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
    results.push(part)
    writeFileSync(join(OUT, `data-${s.scope}.json`), JSON.stringify(part, null, 1) + '\n')
  })
}

const DIALOGS: { scope: Scope; title: string; file: string; how: string; open(p: Page): Promise<void> }[] = [
  {
    scope: 'dialog-switch',
    title: '弹窗：确认切换上架方式',
    file: '10-dialog-switch',
    how: '两边都点“匿名上架”卡片，再点提示条上的“确认切换”。',
    open: async (p) => {
      await modeCard(p, '匿名上架').click()
      await card(p, '上架方式').locator('.pick-bar button', { hasText: '确认切换' }).click()
    },
  },
  {
    scope: 'dialog-profile',
    title: '弹窗：确认并重新上架',
    file: '11-dialog-profile',
    how: '两边都把“规模档（钢材）”换成“100 万吨以上”，在“经营大类”里去掉“热轧板卷”，再点标题区的“确认并重新上架”。',
    open: async (p) => {
      await editProfile(p)
      await p.locator('.stp-page-head .actions button', { hasText: '确认并重新上架' }).click()
    },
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
    await compare(part, proto, project, measureVisibilityDialog)
    /* 弹窗的高度不是整数，截图最下面一行透出后面的页面；页面内容在前面比过，这里把它藏起来只比弹窗 */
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

  w('# PG-D08 名称可见性设置：页面内容与原型的并排比对', '')
  w('这份清单由 `e2e/parity/content/downstream-visibility.spec.ts` 生成，不要手改。重新生成：', '')
  w('```bash', 'cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content downstream-visibility', '```', '')
  w(`- 原型：\`${PROTO_FILE}\`；工程：\`${PROJECT_PATH}\`（开发服务器，接口走前端的 mock，mock 的示例数据是原型页面上的那些）`)
  w(`- 浏览器：${browserName}，视口 1440×900；工程用企业管理员（原型画的是能修改的人看到的样子）`)
  w(`- 位置和尺寸相差超过 ${RECT_TOLERANCE} 像素算不同；位置是相对于所在区块（弹窗）左上角的`)
  w('- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`')
  w('- 这一页上没有密钥、令牌一类的内容，截图没有盖住的地方', '')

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

  w('## 像素比对', '', '已知的差异抹平以后，把内容应该一模一样的区块和弹窗各截一张图按像素比。“明显不同”指某个颜色通道差了 32 以上；更轻微的色差是文字边缘的抗锯齿，如实列在表里。', '')
  w('| 部分 | 区块 | 截图尺寸（原型 / 工程） | 有色差的像素 | 明显不同的像素 | 最大通道差 | 差异的范围 | 差异图 |', '| --- | --- | --- | --- | --- | --- | --- | --- |')
  for (const r of results) {
    for (const p of r.pixels) {
      w(`| ${r.title} | ${p.region} | ${p.protoSize} / ${p.projectSize} | ${p.differing} / ${p.total} | ${p.clearlyDiffering} | ${p.maxDelta} | ${p.box ?? '—'} | ${p.diffImage ? `[差异图](${p.diffImage})` : '—'} |`)
    }
  }
  w('', '弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身；页面在前面几部分比。', '')
  w('截区块的图时（上面的逐区块截图和这里的按像素比都是），两边的页头都临时改成不粘在视口顶上：点过下面的卡片以后页面会滚动，粘着的页头会盖住区块的上沿。页头是外壳的，在 `shell-parity.md` 比。', '')
  w(
    '抹平“名录预览”卡片里的取值（把工程的“—”换成原型的示例值）以后，让浏览器把那几行整个重画了一遍（隐藏再显示，不改内容和样式）。不重画的话，工程的截图里会留下换字之前的残影：取值左边紧挨着的那一列像素还是原来“—”的，6 个像素有色差、其中 1 个明显不同（通道差 43）；两边的结构、位置、样式量出来是一样的，重画以后这一块 0 个像素明显不同。做法写在 `e2e/parity/content/downstream-visibility.known.ts` 的 `repaintDirCard`。',
    '',
  )

  w('## 没有放进比对的不同', '')
  for (const n of NOT_MEASURED) w(`- ${n.title}（${n.ref}）`)
  w('')
  return lines.join('\n')
}

test('汇总成差异清单：没有解释的差异必须和登记的一模一样', async () => {
  expect(results.map((r) => r.scope), '前面七部分都量过了').toEqual(['page', 'anon', 'white', 'none', 'profile', 'dialog-switch', 'dialog-profile'])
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
  expect(got, `没有解释的差异要和 downstream-visibility.known.ts 的 OPEN_DIFFERENCES 一模一样。清单在 ${join(OUT, 'content-parity.md')}`).toEqual(want)
})
