/* PG-O11 防反推参数（T-M4-15）：对着真实接口跑（联调）。前端不开 mock、用后端会话，接口转给一个已经起好的 sdp-biz-api。
 *
 * 怎么跑（要先自己把 sdp-biz-api 起好，连着测试环境的数据库，身份端口用本地替身，见 e2e/README.md“对着真实接口跑”；
 * 起的时候关掉通知投递、参数到时间生效、主数据变更生效三个定时任务）：
 *   E2E_LIVE=http://127.0.0.1:19087 pnpm exec playwright test --project=live privacy-params
 * 不设 E2E_LIVE 时没有这一组用例，pnpm check 不会跑到它。
 *
 * 这一组**不让任何参数变更生效**。只走三条路：
 *   提交 → 提交人撤回；提交 → 另一个人驳回；提交 → 另一个人复核通过（生效时间在 35 天以后）→ 生效前撤销。
 * 单项的（k_价 调大 1）和两项一起改的（k、最小回补批量各调大 1）各走一遍。“复核通过后即生效”不在真库上走，
 * 只在组件测试和 tests/privacy-params.spec.ts（mock）里走。
 *
 * 提交人是安全审计员（op_auditor），复核人是超级管理员（op_super），只读的是运营（op_operator），都是 deploy/seed-accounts.txt 里的种子账号。
 * 写进业务库的变更，原因都以 E2E-T-M4-15- 开头；每条用例收尾时把这一轮还在待复核、待生效的撤回或撤销掉。
 * 变更行本身后端没有删除的接口，跑完用 e2e/live/privacy-params.live.sh clean 删（应用自己的账号 sdp_biz，只删原因以 E2E-T-M4-15- 开头、
 * 已经撤回或驳回的行，和它们带出来的“参数变更待复核”通知）。审计库里每次登录、变更的每一步各有记录，审计只能追加，删不了。 */
import { test as base, type APIResponse, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('admin', 'privacy-params')

/* 和 support/fixtures.ts 一样盯着页面：脚本报错、控制台 error、失败的请求都算用例失败 */
const test = base.extend<{ watch: void }>({
  watch: [
    async ({ page }, use) => {
      const problems: string[] = []
      page.on('pageerror', (e) => problems.push(`页面脚本报错：${e.message}`))
      page.on('console', (m) => {
        if (m.type() === 'error' && !m.text().startsWith('Failed to load resource')) problems.push(`控制台 error：${m.text()}`)
      })
      page.on('response', (r) => {
        const url = new URL(r.url())
        if (r.status() >= 400 && url.pathname !== '/favicon.ico') problems.push(`${r.request().method()} ${url.pathname} ${r.status()}`)
      })
      page.on('requestfailed', (r) => {
        if (r.failure()?.errorText !== 'net::ERR_ABORTED') problems.push(`请求没有发出去：${r.url()} ${r.failure()?.errorText}`)
      })
      await use()
      expect(problems, '页面上不应该有脚本报错、控制台 error 或失败的请求').toEqual([])
    },
    { auto: true },
  ],
})

interface Envelope<T> {
  code: number
  message: string
  data: T
}
interface InFlightDto {
  changeId: string
  status: string
}
interface ParamItemDto {
  code: string
  value: string
  valueLabel: string
  usingDefault: boolean
  canSubmit: boolean
  inFlight?: InFlightDto | null
}
interface ParamListDto {
  revision: number
  items: ParamItemDto[]
}
interface ChangeDto {
  changeId: string
  changeNo: string
  paramType: string
  objectKey: string
  status: 'IN_REVIEW' | 'PENDING_EFFECTIVE' | 'EFFECTIVE' | 'REJECTED' | 'WITHDRAWN' | 'SUPERSEDED'
  direction: string
  beforeLabel?: string | null
  afterLabel: string
  reason: string
  effectiveMode: string
  effectiveAt?: string | null
  announceDays: number
  submitterName: string
  reviewerName?: string | null
  pair?: { pairId: string; pairNo: string; lead: boolean } | null
}
interface ChangePageDto {
  items: ChangeDto[]
  nextCursor?: string | null
}
interface GrainListDto {
  items: { categoryCode: string; categoryName: string }[]
}

const SUBMITTER = 'op_auditor'
const REVIEWER = 'op_super'
const READER = 'op_operator'

const K = 'disclosure.k'
const BATCH = 'disclosure.minBackfillBatch'
const K_PRICE = 'price.kPrice'

/** 这一轮写进业务库的变更的记号：变更原因以它开头 */
const PREFIX = 'E2E-T-M4-15-'
const RUN = `${PREFIX}${Date.now().toString(36)}`

/** 上海时间的今天往后几天 */
const dayAfter = (days: number): string => new Date(Date.now() + 8 * 3600_000 + days * 86_400_000).toISOString().slice(0, 10)
/** 要走到“复核通过”的变更用的生效日期：35 天以后（规则要求 30 天以后），跑完之前就撤销掉 */
const FAR = dayAfter(35)
const addDays = (date: string, days: number): string => new Date(Date.parse(`${date}T00:00:00Z`) + days * 86_400_000).toISOString().slice(0, 10)

async function body<T>(res: APIResponse): Promise<Envelope<T>> {
  return (await res.json()) as Envelope<T>
}
/** 用页面现在的登录态直接问后端（走的是同一个开发服务器的转发） */
async function api<T>(page: Page, path: string): Promise<T> {
  const res = await page.request.get(path)
  expect(res.status(), `GET ${path}`).toBe(200)
  const env = await body<T>(res)
  expect(env.code, `GET ${path} 的业务码`).toBe(0)
  return env.data
}
const params = (page: Page): Promise<ParamListDto> => api<ParamListDto>(page, '/api/biz/params')
async function param(page: Page, code: string): Promise<ParamItemDto> {
  const item = (await params(page)).items.find((i) => i.code === code)
  if (!item) throw new Error(`后端没有返回参数 ${code}`)
  return item
}
/** 某个状态的变更，翻页取完 */
async function changes(page: Page, status: ChangeDto['status']): Promise<ChangeDto[]> {
  const out: ChangeDto[] = []
  let cursor: string | null | undefined
  for (let i = 0; i < 50; i++) {
    const p: ChangePageDto = await api<ChangePageDto>(page, `/api/biz/param-changes?status=${status}&pageSize=100${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ''}`)
    out.push(...p.items)
    if (!p.nextCursor) return out
    cursor = p.nextCursor
  }
  throw new Error('变更记录翻了 50 页还没有完')
}
/** 这一轮写的、原因是 reason 的变更（两项一起改是两条） */
async function mine(page: Page, status: ChangeDto['status'], reason: string): Promise<ChangeDto[]> {
  return (await changes(page, status)).filter((c) => c.reason === reason)
}

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function login(page: Page, account: string): Promise<void> {
  await page.context().clearCookies()
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('防反推参数')
  /* 参数表出来了才算打开 */
  await expect(tableRows(page, 'vol')).toHaveCount(15)
}

/** 收尾：这一轮还在待复核、待生效的变更，撤回（提交人）或撤销掉。别人的变更不碰 */
async function sweep(page: Page): Promise<void> {
  await login(page, SUBMITTER)
  for (let i = 0; i < 10; i++) {
    const open = [...(await changes(page, 'IN_REVIEW')), ...(await changes(page, 'PENDING_EFFECTIVE'))].filter((c) => c.reason.startsWith(RUN))
    if (!open.length) return
    const c = open[0]
    const res = c.status === 'IN_REVIEW'
      ? await page.request.post(`/api/biz/param-changes/${c.changeId}/withdraw`, { data: {} })
      : await page.request.post(`/api/biz/param-changes/${c.changeId}/cancel`, { data: { reason: `${RUN} 收尾撤销` } })
    expect(res.status(), `收尾：${c.changeNo} ${c.status}`).toBe(200)
  }
  throw new Error('收尾 10 次以后这一轮还有没撤掉的变更，要人来处理')
}

const stat = (page: Page, label: string): Locator => page.locator('.grid.c4 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const tab = (page: Page, name: string): Locator => page.locator('.stp-content .el-tabs__item', { hasText: name })
const table = (page: Page, name: string): Locator => page.locator(`.stp-content [data-table="${name}"]`)
const tableRows = (page: Page, name: string): Locator => table(page, name).locator('.el-table__body tr.el-table__row')
const paramRow = (page: Page, name: string): Locator => page.locator('#pane-params .el-table__body tr.el-table__row').filter({ has: page.locator(`.p-name b:text-is("${name}")`) })
const rowWith = (page: Page, name: string, reason: string): Locator => tableRows(page, name).filter({ hasText: reason })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const box = (page: Page): Locator => page.locator('.el-message-box:visible')
const lastMessage = (page: Page): Locator => page.locator('.el-message').last()

async function fillNumber(input: Locator, value: number): Promise<void> {
  await input.fill(String(value))
  await input.blur()
}
/** 弹窗里把生效日期改成某一天，并确认页面认了（“系统将于某天发送公告”跟着变） */
async function setEffectiveDate(dlg: Locator, date: string, days = 7): Promise<void> {
  const input = dlg.locator('.el-date-editor input')
  await input.fill(date)
  await input.press('Enter')
  await expect(dlg.locator('.tip-box.blue').last()).toContainText(`系统将于 ${addDays(date, -days)} 向全部`)
}

/** 提交人提交一条 k_价调大 1 的变更（收紧，提前 7 天公告）；far 为真时生效日期改到 35 天以后 */
async function submitKPrice(page: Page, reason: string, far: boolean): Promise<{ before: ParamItemDto; change: ChangeDto; eff: string }> {
  const before = await param(page, K_PRICE)
  expect(before.inFlight ?? null, 'k_价现在不应该有在途的变更（别的线在用的话等它用完）').toBeNull()
  expect(before.canSubmit, '安全审计员应该能提交').toBe(true)
  await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
  const dlg = dialog(page, '修改参数：价格单元格最小有价企业数')
  await expect(dlg.locator('.el-descriptions')).toContainText(`当前值${before.valueLabel}`)
  await fillNumber(dlg.locator('[data-role="value"] input'), Number(before.value) + 1)
  await expect(dlg.locator('[data-role="dir"]')).toHaveText('收紧')
  await dlg.getByPlaceholder('请说明变更依据').fill(reason)
  const eff = far ? FAR : dayAfter(10)
  if (far) await setEffectiveDate(dlg, FAR)
  else await expect(dlg.locator('.el-date-editor input')).toHaveValue(eff)
  await dlg.getByRole('button', { name: '提交复核' }).click()
  await expect(lastMessage(page)).toHaveText('已提交，等待另一位平台人员复核。提交人不能复核自己的申请。')
  await expect(dlg).toBeHidden()
  await expect(tab(page, '待复核变更')).toHaveClass(/is-active/)
  const found = await mine(page, 'IN_REVIEW', reason)
  expect(found).toHaveLength(1)
  expect(found[0]).toMatchObject({ paramType: 'PLATFORM_PARAM', objectKey: K_PRICE, direction: 'TIGHTEN', effectiveMode: 'AT_TIME', announceDays: 7, beforeLabel: before.valueLabel })
  expect(Date.parse(found[0].effectiveAt ?? ''), `生效时间应该是 ${eff} 0 时（北京时间），后端记的是 ${found[0].effectiveAt}`).toBe(Date.parse(`${eff}T00:00:00+08:00`))
  return { before, change: found[0], eff }
}

/** 提交人提交一张两项一起改的变更单：k、最小回补批量各调大 1，生效日期 35 天以后 */
async function submitPair(page: Page, reason: string): Promise<{ k: ParamItemDto; batch: ParamItemDto; lead: ChangeDto; partner: ChangeDto }> {
  const k = await param(page, K)
  const batch = await param(page, BATCH)
  expect([k.inFlight ?? null, batch.inFlight ?? null], 'k、最小回补批量现在不应该有在途的变更').toEqual([null, null])
  await tab(page, '参数配置').click()
  await page.getByRole('button', { name: '两项一起改：k 和最小回补批量' }).click()
  const dlg = dialog(page, '两项一起改：格子阈值 k 和最小回补批量')
  await expect(dlg.locator('[data-table="pair"] tbody tr').nth(0)).toContainText(k.valueLabel)
  await expect(dlg.locator('[data-table="pair"] tbody tr').nth(1)).toContainText(batch.valueLabel)
  const newK = Number(k.value) + 1
  const newBatch = Math.max(Number(batch.value) + 1, newK)
  await fillNumber(dlg.locator('[data-role="k"] input'), newK)
  await fillNumber(dlg.locator('[data-role="batch"] input'), newBatch)
  await dlg.getByPlaceholder('请说明变更依据').fill(reason)
  await setEffectiveDate(dlg, FAR)
  await dlg.getByRole('button', { name: '提交复核' }).click()
  await expect(lastMessage(page)).toHaveText('已提交一张变更单（两项一起改），等待另一位平台人员复核。提交人不能复核自己的申请。')
  await expect(dlg).toBeHidden()
  const found = await mine(page, 'IN_REVIEW', reason)
  expect(found.map((c) => c.objectKey).sort()).toEqual([K, BATCH].sort())
  const lead = found.find((c) => c.objectKey === K)!
  const partner = found.find((c) => c.objectKey === BATCH)!
  expect(lead.pair?.pairId, '两条是同一张变更单').toBe(partner.pair?.pairId)
  expect(lead.pair?.pairNo).toBe(partner.pair?.pairNo)
  expect(found.every((c) => c.direction === 'TIGHTEN' && c.effectiveMode === 'AT_TIME' && c.announceDays === 7)).toBe(true)
  return { k, batch, lead, partner }
}

/** 参数现在的取值、有没有在途的变更，和修订号：用来确认一条用例走完以后什么都没有变 */
async function snapshot(page: Page): Promise<{ revision: number; values: Record<string, string>; flights: Record<string, string | null> }> {
  const list = await params(page)
  const pick = [K, BATCH, K_PRICE].map((code) => list.items.find((i) => i.code === code)!)
  return {
    revision: list.revision,
    values: Object.fromEntries(pick.map((i) => [i.code, `${i.value}|${i.usingDefault}`])),
    flights: Object.fromEntries(pick.map((i) => [i.code, i.inFlight?.status ?? null])),
  }
}

test.describe.configure({ mode: 'serial' })

test.describe('防反推参数 · 真实接口', () => {
  /* 开跑前的样子：每条用例走完都要回到它。第一条用例里记下来；单独跑后面某一条时在那一条开头记 */
  let start: Awaited<ReturnType<typeof snapshot>> | null = null
  async function baseline(page: Page): Promise<void> {
    start ??= await snapshot(page)
    expect(Object.values(start.flights), '开跑前 k、k_价、最小回补批量不应该有在途的变更').toEqual([null, null, null])
  }

  test.afterEach(async ({ page }) => {
    await sweep(page)
  })

  test('运营（只读）：参数表、指标卡、分品类披露粒度和后端给的一致；修改、两项一起改都点不了；没有接口的数写“—”', async ({ page }) => {
    await login(page, READER)
    const list = await params(page)
    await baseline(page)

    await expect(stat(page, '当前生效参数版本').locator('.value')).toHaveText(`V1.${list.revision}`)
    await expect(stat(page, '当前生效参数版本').locator('.foot')).toContainText('共 23 项参数')
    await expect(stat(page, '反推测试用例集').locator('.value')).toHaveText('— / —通过')
    await expect(stat(page, '全平台屏蔽率').locator('.value')).toHaveText('—%')

    const shown: [string, string][] = [
      ['最小数据池企业数', 'disclosure.nMin'],
      ['单元格最小贡献企业数', K],
      ['优势度 1', 'disclosure.dominance1'],
      ['优势度 2', 'disclosure.dominance2'],
      ['最细时间粒度', 'disclosure.finestTime'],
      ['最细地区粒度', 'disclosure.finestRegion'],
      ['吨位取整', 'disclosure.tonnageRounding'],
      ['企业数展示区间', 'disclosure.contributorBands'],
      ['池变更频率', 'disclosure.poolChangeFrequency'],
      ['替换比例上限', 'trade.replaceRatioMax'],
      ['最小变更批量', 'disclosure.minChangeBatch'],
      ['回补生效周期', 'disclosure.backfillFrequency'],
      ['最小回补批量', BATCH],
      ['价格单元格最小有价企业数', K_PRICE],
      ['价格优势度 1', 'price.dominance1'],
      ['价格优势度 2', 'price.dominance2'],
      ['“其他品牌”最少品牌数', 'price.otherBrandMinBrands'],
      ['“其他品牌”单一品牌占比上限', 'price.otherBrandMaxShare'],
      ['价格最细时间粒度与延迟', 'price.finestTime'],
      ['均价取整', 'price.rounding'],
      ['价格覆盖率区间', 'price.coverageBands'],
    ]
    for (const [name, code] of shown) {
      const item = list.items.find((i) => i.code === code)
      expect(item, `后端应该返回参数 ${code}`).toBeTruthy()
      await expect(paramRow(page, name).locator('.p-val'), name).toHaveText(item!.valueLabel)
      /* 运营对这一页的参数只能看（接口里别的页面的参数，运营有的能提交，不归这一页） */
      expect(item!.canSubmit, `运营不应该能提交 ${code}`).toBe(false)
    }
    /* 23 行的“修改”和“两项一起改”都点不了 */
    const edits = page.locator('#pane-params').getByRole('button', { name: '修改' })
    await expect(edits).toHaveCount(23)
    for (let i = 0; i < 23; i++) await expect(edits.nth(i)).toBeDisabled()
    await expect(page.getByRole('button', { name: '两项一起改：k 和最小回补批量' })).toBeDisabled()

    const grain = await api<GrainListDto>(page, '/api/biz/disclosure/granularity')
    await expect(tableRows(page, 'grain').locator('td:nth-child(1)')).toHaveText(grain.items.map((i) => i.categoryName))
    await expect(tableRows(page, 'grain').locator('td:nth-child(8)')).toHaveText(grain.items.map(() => '—'))

    await tab(page, '待复核变更').click()
    await expect(page.locator('[data-role="operator"]')).toContainText('（运营）')
    await expect(rowWith(page, 'pending', PREFIX)).toHaveCount(0)
    await tab(page, '反推测试用例集').click()
    await expect(tableRows(page, 'tests')).toHaveCount(23)
    await expect(page.locator('#pane-tests').getByRole('button', { name: '执行全部用例' })).toBeDisabled()
    await expect(page.locator('.el-message')).toHaveCount(0)
  })

  test('单项：提交 → 待复核里是自己的一条（通过点不了）→ 提交人撤回，参数不变', async ({ page }) => {
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 单项提交后撤回`
    const { before, change, eff } = await submitKPrice(page, reason, false)

    const row = rowWith(page, 'pending', reason)
    await expect(row).toHaveCount(1)
    await expect(row.locator('td').nth(0)).toHaveText(change.changeNo)
    await expect(row).toContainText(`价格单元格最小有价企业数收紧`)
    await expect(row).toContainText(before.valueLabel)
    await expect(row).toContainText(change.afterLabel)
    await expect(row.locator('td').nth(3)).toHaveText(eff)
    await expect(row.locator('td').nth(4)).toContainText('提前 7 天')
    await expect(row.getByRole('button', { name: '通过' })).toBeDisabled()
    await expect(row.getByRole('button', { name: '驳回' })).toHaveCount(0)
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数')).toContainText('有 1 项变更待复核')
    await expect(paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' })).toBeDisabled()

    await tab(page, '待复核变更').click()
    await row.getByRole('button', { name: '撤回' }).click()
    await expect(lastMessage(page)).toHaveText('已撤回申请')
    await expect(rowWith(page, 'pending', reason)).toHaveCount(0)
    await tab(page, '变更历史').click()
    await expect(rowWith(page, 'history', reason)).toContainText('已撤回')
    await expect(rowWith(page, 'history', reason).getByRole('button', { name: '生效前撤销' })).toHaveCount(0)

    expect((await mine(page, 'WITHDRAWN', reason)).map((c) => c.changeId)).toEqual([change.changeId])
    expect(await snapshot(page)).toEqual(start)
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数').locator('.p-val')).toHaveText(before.valueLabel)
    await expect(paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' })).toBeEnabled()
  })

  test('单项：提交 → 另一个人驳回（要写意见），参数不变', async ({ page }) => {
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 单项提交后驳回`
    const { change } = await submitKPrice(page, reason, true)

    await login(page, REVIEWER)
    await tab(page, '待复核变更').click()
    const row = rowWith(page, 'pending', reason)
    await expect(row.locator('td').nth(3)).toHaveText(FAR)
    await expect(row.getByRole('button', { name: '撤回' })).toHaveCount(0)
    await row.getByRole('button', { name: '驳回' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('驳回参数变更')
    await box(page).getByRole('button', { name: '确认驳回' }).click()
    await expect(box(page).locator('.el-message-box__errormsg')).toHaveText('请填写驳回意见')
    await box(page).locator('input').fill('联调：驳回这一条')
    await box(page).getByRole('button', { name: '确认驳回' }).click()
    await expect(lastMessage(page)).toHaveText('已驳回，参数保持不变')
    await expect(rowWith(page, 'pending', reason)).toHaveCount(0)
    await tab(page, '变更历史').click()
    await expect(rowWith(page, 'history', reason)).toContainText('已驳回')
    await expect(rowWith(page, 'history', reason)).toContainText('驳回意见：联调：驳回这一条')

    expect((await mine(page, 'REJECTED', reason)).map((c) => c.changeId)).toEqual([change.changeId])
    expect(await snapshot(page)).toEqual(start)
  })

  test('单项：提交 → 另一个人复核通过（生效时间在 35 天以后，已复核、待生效）→ 生效前撤销，参数不变、没有生效', async ({ page }) => {
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 单项复核通过后撤销`
    const { before, change } = await submitKPrice(page, reason, true)

    await login(page, REVIEWER)
    await tab(page, '待复核变更').click()
    await rowWith(page, 'pending', reason).getByRole('button', { name: '通过' }).click()
    await expect(box(page).locator('.el-message-box__message')).toHaveText(`确认通过“价格单元格最小有价企业数：${before.valueLabel} → ${change.afterLabel}”？通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。`)
    await box(page).getByRole('button', { name: '确认通过' }).click()
    await expect(lastMessage(page)).toHaveText(`复核通过。将于 ${FAR} 生效，系统按期向全部下游发送公告。请回归反推测试用例集。`)
    await expect(rowWith(page, 'pending', reason)).toHaveCount(0)

    /* 已复核、待生效：参数的现行值没有变，只是写明哪天起改 */
    const pending = await mine(page, 'PENDING_EFFECTIVE', reason)
    expect(pending.map((c) => c.changeId)).toEqual([change.changeId])
    const now = await param(page, K_PRICE)
    expect([now.value, now.usingDefault, now.inFlight?.status]).toEqual([before.value, before.usingDefault, 'PENDING_EFFECTIVE'])
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数').locator('.p-val')).toHaveText(before.valueLabel)
    await expect(paramRow(page, '价格单元格最小有价企业数')).toContainText(`${FAR} 起改为 ${change.afterLabel}`)
    /* 待生效的时候这一项不能再提交：“修改”点不了，鼠标停上去说明原因 */
    await expect(paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' })).toBeDisabled()
    await expect(paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' })).toHaveAttribute('title', '这项参数已有一条在途的变更，处理完才能再提交')

    await tab(page, '变更历史').click()
    const row = rowWith(page, 'history', reason)
    await expect(row).toContainText('已复核，待生效')
    await expect(row.locator('td').nth(5)).toHaveText(FAR)
    await row.getByRole('button', { name: '生效前撤销' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('生效前撤销')
    await box(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(box(page).locator('.el-message-box__errormsg')).toHaveText('请填写撤销原因')
    await box(page).locator('input').fill('联调：生效前撤销')
    await box(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(lastMessage(page)).toHaveText('已撤销，参数保持不变')
    await expect(row).toContainText('已撤回')
    await expect(row).toContainText('撤销原因：联调：生效前撤销')
    await expect(row.getByRole('button', { name: '生效前撤销' })).toHaveCount(0)

    expect((await mine(page, 'WITHDRAWN', reason)).map((c) => c.changeId)).toEqual([change.changeId])
    expect(await mine(page, 'EFFECTIVE', reason)).toEqual([])
    expect(await snapshot(page)).toEqual(start)
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' })).toBeEnabled()
  })

  test('两项一起改：提交是一张变更单，待复核里一行两项 → 有在途时入口不让再进 → 提交人撤回，两条一起撤回', async ({ page }) => {
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 两项一起改提交后撤回`
    const { k, batch, lead, partner } = await submitPair(page, reason)

    const row = rowWith(page, 'pending', reason)
    await expect(row).toHaveCount(1)
    await expect(row.locator('td').nth(0)).toHaveText(lead.pair!.pairNo)
    await expect(row).toContainText('两项一起改：格子阈值 k、最小回补批量')
    await expect(row).toContainText('一张变更单，两项同时生效')
    await expect(row).toContainText(`单元格最小贡献企业数（k）`)
    await expect(row).toContainText(k.valueLabel)
    await expect(row).toContainText(lead.afterLabel)
    await expect(row).toContainText(batch.valueLabel)
    await expect(row).toContainText(partner.afterLabel)
    await expect(row.locator('td').nth(3)).toHaveText(FAR)
    await expect(row.getByRole('button', { name: '通过' })).toBeDisabled()

    await tab(page, '参数配置').click()
    await expect(paramRow(page, '单元格最小贡献企业数')).toContainText('有 1 项变更待复核')
    await expect(paramRow(page, '最小回补批量')).toContainText('有 1 项变更待复核')
    await page.getByRole('button', { name: '两项一起改：k 和最小回补批量' }).click()
    await expect(lastMessage(page)).toHaveText('k 或最小回补批量有变更待复核，复核完成后才能再提交')
    await expect(dialog(page, '两项一起改：格子阈值 k 和最小回补批量')).toBeHidden()

    await tab(page, '待复核变更').click()
    await row.getByRole('button', { name: '撤回' }).click()
    await expect(lastMessage(page)).toHaveText('已撤回申请')
    await expect(rowWith(page, 'pending', reason)).toHaveCount(0)
    await tab(page, '变更历史').click()
    await expect(rowWith(page, 'history', reason)).toHaveCount(1)
    await expect(rowWith(page, 'history', reason)).toContainText('已撤回')

    expect((await mine(page, 'WITHDRAWN', reason)).map((c) => c.changeId).sort()).toEqual([lead.changeId, partner.changeId].sort())
    expect(await snapshot(page)).toEqual(start)
  })

  test('两项一起改：另一个人复核通过（生效时间在 35 天以后，两项都待生效）→ 生效前撤销，两条一起撤销，参数不变、没有生效', async ({ page }) => {
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 两项一起改复核通过后撤销`
    const { k, batch, lead, partner } = await submitPair(page, reason)

    await login(page, REVIEWER)
    await tab(page, '待复核变更').click()
    await rowWith(page, 'pending', reason).getByRole('button', { name: '通过' }).click()
    await expect(box(page).locator('.el-message-box__message')).toContainText('确认通过“两项一起改：格子阈值 k、最小回补批量：')
    await expect(box(page).locator('.el-message-box__message')).toContainText('两项同时生效。通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。')
    await box(page).getByRole('button', { name: '确认通过' }).click()
    await expect(lastMessage(page)).toHaveText(`复核通过。两项将于 ${FAR} 同时 生效，系统按期向全部下游发送公告。请回归反推测试用例集。`)

    expect((await mine(page, 'PENDING_EFFECTIVE', reason)).map((c) => c.changeId).sort()).toEqual([lead.changeId, partner.changeId].sort())
    const list = await params(page)
    const kNow = list.items.find((i) => i.code === K)!
    const batchNow = list.items.find((i) => i.code === BATCH)!
    expect([kNow.value, batchNow.value]).toEqual([k.value, batch.value])
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '单元格最小贡献企业数')).toContainText(`${FAR} 起改为 ${lead.afterLabel}`)
    await expect(paramRow(page, '最小回补批量')).toContainText(`${FAR} 起改为 ${partner.afterLabel}`)
    await expect(paramRow(page, '单元格最小贡献企业数').getByRole('button', { name: '修改' })).toBeDisabled()
    await expect(paramRow(page, '最小回补批量').getByRole('button', { name: '修改' })).toBeDisabled()
    await page.getByRole('button', { name: '两项一起改：k 和最小回补批量' }).click()
    await expect(lastMessage(page)).toHaveText('k 或最小回补批量有变更已复核、待生效，生效或撤销以后才能再提交')

    await tab(page, '变更历史').click()
    const row = rowWith(page, 'history', reason)
    await expect(row).toHaveCount(1)
    await expect(row.locator('td').nth(0)).toHaveText(lead.pair!.pairNo)
    await expect(row).toContainText('已复核，待生效')
    await row.getByRole('button', { name: '生效前撤销' }).click()
    await expect(box(page).locator('.el-message-box__message')).toContainText('两项一起撤销')
    await box(page).locator('input').fill('联调：两项一起撤销')
    await box(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(lastMessage(page)).toHaveText('已撤销，参数保持不变')
    await expect(row).toContainText('已撤回')

    expect((await mine(page, 'WITHDRAWN', reason)).map((c) => c.changeId).sort()).toEqual([lead.changeId, partner.changeId].sort())
    expect(await mine(page, 'EFFECTIVE', reason)).toEqual([])
    expect(await snapshot(page)).toEqual(start)
  })

  test('收尾：这一轮写的变更都已经撤回或驳回，没有待复核、待生效、已生效的；参数和开跑前一样', async ({ page }) => {
    await login(page, REVIEWER)
    for (const status of ['IN_REVIEW', 'PENDING_EFFECTIVE', 'EFFECTIVE', 'SUPERSEDED'] as const) {
      expect((await changes(page, status)).filter((c) => c.reason.startsWith(RUN)).map((c) => `${c.changeNo} ${c.status}`), status).toEqual([])
    }
    const done = [...(await changes(page, 'WITHDRAWN')), ...(await changes(page, 'REJECTED'))].filter((c) => c.reason.startsWith(RUN))
    /* 单项三条、两项一起改两张变更单各两条 */
    expect(done).toHaveLength(7)
    expect(done.filter((c) => c.status === 'REJECTED')).toHaveLength(1)
    if (start) expect(await snapshot(page)).toEqual(start)
  })
})
