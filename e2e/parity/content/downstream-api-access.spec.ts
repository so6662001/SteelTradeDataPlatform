/* PG-D02 ERP 接口接入：页面内容与原型（docs/prototype/downstream/api-access.html）的并排比对。
 * 外壳（侧栏、页头、标题、页脚）由 ../pages.spec.ts 比，这里比内容区的各个区块、另外两个状态（签名校验工具、沙箱环境）和四个弹窗：
 *   1. 逐区块原样各截一张图（原型、工程），留作对照；
 *   2. 量两边每个元素的文字、位置、尺寸和计算样式，逐项对比（downstream-api-access.measure.ts）；
 *   3. 把已知的、有意的差异一条一条抹平，看每一条造成了哪些不同（downstream-api-access.known.ts）；
 *   4. 全部抹平以后还剩下的是没有解释的差异；这时把内容应该一模一样的区块和弹窗按像素再比一遍。
 * 没有解释的差异必须和 OPEN_DIFFERENCES 里登记的一模一样，否则不通过。
 *
 * “请保存密钥”窗口里那一串完整的密钥：截图时盖住，比对时不量文字，按像素比之前两边换成同一串圆点。
 * 两边的密钥都是页面现编的假密钥，这样做是为了不让“密钥进了截图”成为习惯。出错时也不留页面截图和操作录像。
 * 签名校验工具的“密钥”一格同样处理：截图时盖住，按像素比之前两边显示的字换成同一串圆点。
 * 差异图会把相同的地方调淡画出来，不换的话那一格的字能从差异图里读出来。
 *
 * 结果写到 <PARITY_OUT>/downstream-api-access/（默认 e2e/out/parity/downstream-api-access/）。
 * 留作验收证据的那一份：PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content downstream-api-access */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type BrowserContext, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../../support/env'
import { devState, pagePath } from '../../support/registry'
import { RECT_TOLERANCE, diffId, diffShell, type Diff } from '../diff'
import type { Measured } from '../measure'
import { KNOWN_DIFFERENCES, NOT_MEASURED, OPEN_DIFFERENCES, type Scope } from './downstream-api-access.known'
import { measureAccessDialog, measureAccessPage } from './downstream-api-access.measure'
import { comparePixels } from './pixels'

const NAME = 'downstream-api-access'
const OUT = join(PARITY_OUT, NAME)
const PROTO_FILE = 'docs/prototype/downstream/api-access.html'
const PROJECT_PATH = pagePath('downstream', 'api-access')

test.use({ trace: 'off', screenshot: 'off' })
/* 用例失败时 Playwright 在收尾时会把页面快照写进 test-results（error-context.md，关掉截图和录像也照写）。
 * 这里有开着“请保存密钥”窗口的用例（密钥是 mock 和原型现编的）：失败了先把两边页面上的东西清空，快照里什么都没有。 */
test.afterEach(async ({ context }, testInfo) => {
  if (testInfo.status === testInfo.expectedStatus) return
  for (const p of context.pages()) await p.evaluate(() => document.body.replaceChildren()).catch(() => {})
})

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
const appRow = (page: Page, name: string): Locator => card(page, '应用管理').locator('.el-table__body tr.el-table__row').filter({ has: page.locator(`td b:text-is("${name}")`) })
const openDialog = (page: Page): Locator => page.locator('.el-overlay:visible .el-dialog').last()
/** 完整的密钥在页面上的位置：截图时盖住 */
const secretText = (page: Page): Locator => page.locator('.secret-box .mono')

/** 打开两边的页面：正式环境、“在线调试”页签（原型打开时就是这样） */
async function openBoth(context: BrowserContext, project: Page): Promise<Page> {
  /* 企业管理员：按钮都看得到，“去申报”是链接（原型画的是能操作的人看到的样子） */
  const state = devState({ portal: 'downstream', role: 'DN_ADMIN' })
  await project.addInitScript(
    ([s]) => {
      window.localStorage.setItem('stp-dev-session', s)
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'downstream' }))
    },
    [JSON.stringify(state)] as const,
  )
  await project.goto(PROJECT_PATH, { waitUntil: 'networkidle' })
  await expect(card(project, '应用管理').locator('.el-table__body tr.el-table__row')).toHaveCount(2)
  await expect(card(project, '接口调用日志').locator('.el-table__body tr.el-table__row')).toHaveCount(13)
  await expect(card(project, '联调状态清单').locator('.el-table__header th')).toHaveCount(4)
  /* 只在开发模式出现的两个面板，比对时隐藏 */
  await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; }' })

  const proto = await context.newPage()
  await proto.goto(`${PROTOTYPE_URL}/downstream/api-access.html`, { waitUntil: 'networkidle' })
  await expect(card(proto, '应用管理').locator('.el-table__body tr.el-table__row')).toHaveCount(2)
  await expect(card(proto, '接口调用日志').locator('.el-table__body tr.el-table__row')).toHaveCount(13)
  await settle(proto)
  await settle(project)
  return proto
}

async function shoot(part: PartResult, block: string, file: string, proto: Locator, project: Locator, mask?: (p: Page) => Locator): Promise<void> {
  const shot = { block, proto: `screenshots/${file}.prototype.png`, project: `screenshots/${file}.project.png` }
  await proto.screenshot({ path: join(OUT, shot.proto), animations: 'disabled', mask: mask ? [mask(proto.page())] : undefined })
  await project.screenshot({ path: join(OUT, shot.project), animations: 'disabled', mask: mask ? [mask(project.page())] : undefined })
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

const BLOCKS: Block[] = [
  ['标题区', '01-page-head', (p) => p.locator('.stp-content .stp-page-head')],
  ['环境条', '02-env-bar', (p) => p.locator('.stp-content > .card').filter({ has: p.locator('.env-bar') })],
  ['应用管理', '03-apps', (p) => card(p, '应用管理')],
  ['联调状态清单', '04-checklist', (p) => card(p, '联调状态清单')],
  ['接口文档中心', '05-docs', (p) => p.locator('.stp-content .card').filter({ has: p.locator('.doc-card') })],
  ['接入约定速查', '06-quick-ref', (p) => card(p, '接入约定速查')],
  ['在线调试（沙箱）', '07-debug', (p) => p.locator('#debug-card')],
  ['接口调用日志', '08-call-logs', (p) => card(p, '接口调用日志')],
]

test.describe.configure({ mode: 'serial' })

test('页面内容：正式环境的各个区块', async ({ context, page: project, browser }) => {
  test.setTimeout(180_000)
  browserName = `${browser.browserType().name()} ${browser.version()}`
  const proto = await openBoth(context, project)
  const part = newPart('page', '页面内容（正式环境）', '原型：打开页面。工程：以企业管理员打开页面。两边都是正式环境、“在线调试（沙箱）”页签。')
  for (const [block, file, of] of BLOCKS) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project, measureAccessPage)
  /* 抹平以后内容应该一模一样的区块，按像素再比 */
  await pixels(part, context, BLOCKS.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-page.json'), JSON.stringify(part, null, 1) + '\n')
})

test('签名校验工具：填好各项、算出签名、和 ERP 端的签名一致', async ({ context, page: project }) => {
  test.setTimeout(120_000)
  const proto = await openBoth(context, project)
  const part = newPart('sign', '签名校验工具', '两边都点“签名校验工具”页签，填同样的时间戳、随机串、请求体、密钥（原型预填的那一组示例值，工程不预填，由比对脚本填进去），点“计算签名”；再把算出来的签名填到“ERP 端签名”里，再点一次。')
  const tool = (p: Page): Locator => p.locator('#debug-card .el-tab-pane').filter({ has: p.getByRole('button', { name: '计算签名' }) })
  const field = (p: Page, label: string): Locator => tool(p).locator('.el-form-item').filter({ has: p.locator(`.el-form-item__label:text-is("${label}")`) }).locator('input, textarea')
  /* 原型预填的示例值。密钥是原型里写明“只用于演示”的那一个，分两段拼 */
  const sample = { 'X-Timestamp': '1795501800000', 'X-Nonce': '9f2c41d7a6b84e03', 请求体: '{"items":[{"docNo":"XS2611230158","lineNo":1}]}', 密钥: 'sk_test_' + 'demo_only_4d8a17c96e0b' }
  for (const p of [proto, project]) {
    await p.locator('#debug-card .el-tabs__item', { hasText: '签名校验工具' }).click()
    await expect(tool(p)).toBeVisible()
  }
  await shoot(part, '刚打开（密钥一格盖住了）', '09-sign-empty', proto.locator('#debug-card'), project.locator('#debug-card'), (p) => field(p, '密钥'))
  for (const [label, value] of Object.entries(sample)) await field(project, label).fill(value)
  for (const p of [proto, project]) {
    await p.getByRole('button', { name: '计算签名' }).click()
    const sig = (await tool(p).locator('pre.codeblock').nth(1).textContent())!.trim()
    await field(p, 'ERP 端签名').fill(sig)
    await p.getByRole('button', { name: '计算签名' }).click()
    await expect(tool(p).locator('.tip-box.green')).toBeVisible()
  }
  /* 两边各自算出来的签名串和签名要一个字不差：这是拿原型的算法核对工程的算法 */
  const outputs = async (p: Page): Promise<string[]> => tool(p).locator('pre.codeblock').allTextContents()
  expect(await outputs(project), '工程算出来的签名串、签名要和原型算出来的一样').toEqual(await outputs(proto))
  /* 密钥那一格虽然是原型写明只用于演示的值，截图里也盖住 */
  const keyField = (p: Page): Locator => field(p, '密钥')
  await shoot(part, '算出签名，和 ERP 端的一致（密钥一格盖住了）', '10-sign-result', proto.locator('#debug-card'), project.locator('#debug-card'), keyField)
  await compare(part, proto, project, measureAccessPage, ['调试和签名', '签名校验工具'])
  /* 只换显示的字，不触发输入事件：算出来的签名串和签名不变，上面已经比过。
   * 两边换之前是同一个值、换之后是同一串圆点，这一格的框、字号、位置照样按像素比 */
  for (const p of [proto, project]) {
    await keyField(p).evaluate((el) => {
      ;(el as HTMLInputElement).value = '•'.repeat(30)
    })
    await expect(keyField(p)).toHaveValue('•'.repeat(30))
  }
  await pixels(part, context, [['签名校验工具', '10-sign-result', proto.locator('#debug-card'), project.locator('#debug-card')]])
  results.push(part)
  writeFileSync(join(OUT, 'data-sign.json'), JSON.stringify(part, null, 1) + '\n')
})

test('沙箱环境：环境条、应用管理、接口调用日志', async ({ context, page: project }) => {
  test.setTimeout(120_000)
  const proto = await openBoth(context, project)
  const part = newPart('sandbox', '沙箱环境', '两边都在环境条上点“沙箱环境”。')
  for (const p of [proto, project]) {
    await p.locator('.env-bar .el-radio-button', { hasText: '沙箱环境' }).click()
    await expect(card(p, '接口调用日志').locator('.el-table__body tr.el-table__row')).toHaveCount(5)
    await expect(appRow(p, '总部 ERP 联调')).toBeVisible()
  }
  const files: Record<string, string> = { 环境条: '11-sandbox-env-bar', 应用管理: '12-sandbox-apps', 接口调用日志: '13-sandbox-call-logs' }
  const blocks = BLOCKS.filter(([block]) => block in files).map(([block, , of]) => [block, files[block], of] as Block)
  for (const [block, file, of] of blocks) await shoot(part, block, file, of(proto), of(project))
  await compare(part, proto, project, measureAccessPage, ['环境条', '应用管理', '调用日志'])
  await pixels(part, context, blocks.map(([block, file, of]) => [block, file, of(proto), of(project)]))
  results.push(part)
  writeFileSync(join(OUT, 'data-sandbox.json'), JSON.stringify(part, null, 1) + '\n')
})

const DIALOGS: { scope: Scope; title: string; file: string; how: string; open(p: Page): Promise<void> }[] = [
  {
    scope: 'dialog-create',
    title: '弹窗：创建应用',
    file: '20-dialog-create',
    how: '点标题区的“创建应用”，应用名称填“上海分公司上传”。工程的“来源系统”默认是“登记新的来源系统”，下面多出来的一行里填编码 SRC-SH、名称“上海分公司 ERP”（不填的话“创建并生成密钥”点不了）。',
    open: async (p) => {
      await p.locator('.stp-page-head .actions button', { hasText: '创建应用' }).click()
      const dlg = openDialog(p)
      await dlg.getByPlaceholder('例如：上海分公司 ERP 上传').fill('上海分公司上传')
      const extra = dlg.locator('[data-role="new-source"] input')
      if (await extra.count()) {
        await extra.nth(0).fill('SRC-SH')
        await extra.nth(1).fill('上海分公司 ERP')
      }
      /* 点一下标题，让光标离开输入框（两边最后填的不是同一个框，带光标的框边线是蓝的） */
      await dlg.locator('.el-dialog__title').click()
    },
  },
  {
    scope: 'dialog-rotate',
    title: '弹窗：轮换密钥',
    file: '21-dialog-rotate',
    how: '点“总部 ERP 上传”一行的“轮换密钥”。',
    open: (p) => appRow(p, '总部 ERP 上传').locator('button', { hasText: '轮换密钥' }).click(),
  },
  {
    scope: 'dialog-secret',
    title: '弹窗：密钥已轮换 · 请保存新密钥',
    file: '22-dialog-secret',
    how: '点“总部 ERP 上传”一行的“轮换密钥”，再点“确认轮换”。截图里完整的密钥盖住了。',
    open: async (p) => {
      await appRow(p, '总部 ERP 上传').locator('button', { hasText: '轮换密钥' }).click()
      await openDialog(p).getByRole('button', { name: '确认轮换' }).click()
      await expect(p.locator('.secret-box')).toBeVisible()
    },
  },
  {
    scope: 'dialog-whitelist',
    title: '弹窗：IP 白名单',
    file: '23-dialog-whitelist',
    how: '点“总部 ERP 上传”一行的“白名单”。',
    open: (p) => appRow(p, '总部 ERP 上传').locator('button', { hasText: '白名单' }).click(),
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
    await shoot(part, d.title, d.file, openDialog(proto), openDialog(project), d.scope === 'dialog-secret' ? secretText : undefined)
    await compare(part, proto, project, measureAccessDialog)
    /* 弹窗的高度不是整数，截图最下面一行透出后面的页面；页面内容在第一部分比过，这里把它藏起来只比弹窗 */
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

  w('# PG-D02 ERP 接口接入：页面内容与原型的并排比对', '')
  w('这份清单由 `e2e/parity/content/downstream-api-access.spec.ts` 生成，不要手改。重新生成：', '')
  w('```bash', 'cd e2e && PARITY_OUT=../docs/dev/acceptance/pages pnpm exec playwright test --project=parity-content downstream-api-access', '```', '')
  w(`- 原型：\`${PROTO_FILE}\`；工程：\`${PROJECT_PATH}\`（开发服务器，接口走前端的 mock，mock 的示例数据是原型页面上的那些）`)
  w(`- 浏览器：${browserName}，视口 1440×900；工程用企业管理员（能看到全部按钮，“去申报”是链接）`)
  w(`- 位置和尺寸相差超过 ${RECT_TOLERANCE} 像素算不同；位置是相对于所在区块（弹窗）左上角的`)
  w('- 外壳（侧栏、页头、标题、页脚）不在这里比，见同目录上一级的 `shell-parity.md`')
  w('- “请保存密钥”窗口里完整的密钥：截图里盖住了（粉色的一块），比对不量它的文字，按像素比之前两边换成了同一串圆点', '')
  w('- 签名校验工具的“密钥”一格：两边填的是同一个示例值，截图里盖住了；按像素比之前两边显示的字换成了同一串圆点，差异图里读不出这一格原来的字。算出来的签名串和签名在换之前已经比过', '')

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
  w('', '每个区块、每个弹窗都按像素比了。“请保存密钥”窗口比之前两边的密钥换成了同一串圆点；签名校验工具的“密钥”一格比之前两边显示的字也换成了同一串圆点。', '')
  w('弹窗的高度不是整数，截图最下面一行会透出弹窗后面的页面。按像素比弹窗之前把后面的页面藏起来了，只比弹窗本身；页面在“页面内容”那一部分比。', '')

  w('## 没有放进比对的不同', '')
  for (const n of NOT_MEASURED) w(`- ${n.title}（${n.ref}）`)
  w('')
  return lines.join('\n')
}

test('汇总成差异清单：没有解释的差异必须和登记的一模一样', async () => {
  expect(results.map((r) => r.scope), '前面七部分都量过了').toEqual(['page', 'sign', 'sandbox', 'dialog-create', 'dialog-rotate', 'dialog-secret', 'dialog-whitelist'])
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
  expect(got, `没有解释的差异要和 downstream-api-access.known.ts 的 OPEN_DIFFERENCES 一模一样。清单在 ${join(OUT, 'content-parity.md')}`).toEqual(want)
})
