/* PG-O11 防反推参数（T-M4-15）：对着真实接口跑（联调）。前端不开 mock、用后端会话，接口转给一个已经起好的 sdp-biz-api。
 *
 * 怎么跑（要先自己把 sdp-biz-api 起好，连着测试环境的数据库，身份端口用本地替身，见 e2e/README.md“对着真实接口跑”；
 * 起的时候关掉通知投递、参数到时间生效、主数据变更生效三个定时任务）：
 *   E2E_LIVE=http://127.0.0.1:19091 pnpm exec playwright test --project=live privacy-params
 * 不设 E2E_LIVE 时没有这一组用例，pnpm check 不会跑到它。
 *
 * 这一组**不让任何参数变更生效**。只走这几条路：
 *   提交 → 提交人撤回；提交 → 另一个人驳回；
 *   提交 → 另一个人复核通过（生效时间在 35 天以后）→ 申请撤销 → 另一个人驳回撤销 → 再申请 → 另一个人通过撤销。
 * 单项的（k_价 调大 1）、一起改两项的（k、最小回补批量）、一起改三项的（k、k_价、最小回补批量）各走一遍；
 * 关闭提前公告须填原因走“提交 → 撤回”。“复核通过后即生效”、公告已经发出以后的撤销不在真库上走
 * （要等到公告发出日，或者让变更生效），只在组件测试和 tests/privacy-params.spec.ts（mock）里走。
 *
 * 生效前撤销只是申请：`…/cancel` 以后变更是“撤销待复核”，要申请人以外的另一个人调 `…/cancel/approve` 才算撤销，
 * 复核以前仍按原定时间生效。所以收尾（sweep）对待生效的变更是“一个账号申请撤销 + 另一个账号复核通过”，
 * 最后核对这一轮写的变更没有在途的（待复核、待生效、撤销待复核都没有）。
 *
 * 提交人是安全审计员（op_auditor），复核人是超级管理员（op_super），只读的是运营（op_operator），都是 deploy/seed-accounts.txt 里的种子账号。
 * 写进业务库的变更，原因都以 E2E-T-M4-15- 开头。变更行本身后端没有删除的接口，跑完用 e2e/live/privacy-params.live.sh clean 删
 * （应用自己的账号 sdp_biz，只删原因以 E2E-T-M4-15- 开头、已经撤回或驳回的行，和它们带出来的通知：给平台人员的“参数变更待复核”
 * “撤销申请待复核”等，企业标识记 0）。审计库里每次登录、变更的每一步各有记录，审计只能追加，删不了。 */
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
  changeNo: string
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
type ChangeStatus = 'IN_REVIEW' | 'PENDING_EFFECTIVE' | 'CANCEL_REVIEW' | 'EFFECTIVE' | 'REJECTED' | 'WITHDRAWN' | 'SUPERSEDED'
interface ChangeDto {
  changeId: string
  changeNo: string
  paramType: string
  objectKey: string
  status: ChangeStatus
  direction: string
  beforeLabel?: string | null
  afterLabel: string
  reason: string
  effectiveMode: string
  effectiveAt?: string | null
  announceDays: number
  announceOff?: boolean | null
  announceOffReason?: string | null
  announced?: boolean | null
  submitterName: string
  reviewerName?: string | null
  cancelStatus?: 'APPLIED' | 'APPROVED' | 'REJECTED' | 'CLOSED' | null
  cancelApplicantName?: string | null
  cancelReason?: string | null
  cancelReviewerName?: string | null
  cancelReviewComment?: string | null
  canReviewCancel?: boolean | null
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

const WAIT = '等待另一位有这项权限的人（安全审计员或超级管理员）复核'
const BOTH = '一起改：k、k_价、最小回补批量'
const BOTH_TITLE = '一起改：格子阈值 k、k_价、最小回补批量'
/** 在途的三种状态；按“待生效”筛的时候后端把撤销待复核的一起带出来 */
const OPEN: ChangeStatus[] = ['IN_REVIEW', 'PENDING_EFFECTIVE']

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
async function changes(page: Page, status: ChangeStatus): Promise<ChangeDto[]> {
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
/** 这一轮写的、原因是 reason 的变更（一起改的一张变更单是几条） */
async function mine(page: Page, status: ChangeStatus, reason: string): Promise<ChangeDto[]> {
  return (await changes(page, status)).filter((c) => c.reason === reason)
}
/** 这一轮写的、还在途的变更（待复核、待生效、撤销待复核） */
async function openOnes(page: Page): Promise<ChangeDto[]> {
  const all: ChangeDto[] = []
  for (const status of OPEN) all.push(...(await changes(page, status)))
  return all.filter((c) => c.reason.startsWith(RUN))
}
const post = (page: Page, changeId: string, action: string, data: Record<string, string> = {}): Promise<APIResponse> => page.request.post(`/api/biz/param-changes/${changeId}/${action}`, { data })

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

/** 收尾：这一轮还在途的变更全部撤掉，别人的变更不碰。
 * 待复核的由提交人撤回。待生效的只调 `…/cancel` 不算撤掉（那只是申请，复核以前仍按原定时间生效）：
 * 一个账号申请撤销，再换另一个账号复核通过。两个账号轮着来，每个账号做它能做的那一步；最后核对没有在途的。 */
async function sweep(page: Page): Promise<void> {
  for (const account of [SUBMITTER, REVIEWER, SUBMITTER, REVIEWER]) {
    await login(page, account)
    for (let i = 0; i < 20; i++) {
      const open = await openOnes(page)
      if (!open.length) return
      /* 这个账号现在能做的一步：撤回自己提交的；申请撤销待生效的；复核通过别人提出的撤销申请 */
      const c = open.find((x) => (x.status === 'IN_REVIEW' ? account === SUBMITTER : x.status === 'PENDING_EFFECTIVE' || x.canReviewCancel === true))
      if (!c) break
      const res = c.status === 'IN_REVIEW' ? await post(page, c.changeId, 'withdraw') : c.status === 'PENDING_EFFECTIVE' ? await post(page, c.changeId, 'cancel', { reason: `${RUN} 收尾撤销` }) : await post(page, c.changeId, 'cancel/approve', { comment: `${RUN} 收尾：复核通过撤销` })
      expect(res.status(), `收尾：${account} 处理 ${c.changeNo}（${c.status}）`).toBe(200)
    }
  }
  expect((await openOnes(page)).map((c) => `${c.changeNo} ${c.status}`), '收尾以后这一轮不应该还有在途的变更，要人来处理').toEqual([])
}

const stat = (page: Page, label: string): Locator => page.locator('.grid.c4 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const tab = (page: Page, name: string): Locator => page.locator('.stp-content .el-tabs__item', { hasText: name })
const table = (page: Page, name: string): Locator => page.locator(`.stp-content [data-table="${name}"]`)
const tableRows = (page: Page, name: string): Locator => table(page, name).locator('.el-table__body tr.el-table__row')
const paramRow = (page: Page, name: string): Locator => page.locator('#pane-params .el-table__body tr.el-table__row').filter({ has: page.locator(`.p-name b:text-is("${name}")`) })
/** 某张表里带着这段字的那一行：待复核、变更历史按变更原因找，待生效变更按申请编号找（那张表没有原因一列） */
const rowWith = (page: Page, name: string, text: string): Locator => tableRows(page, name).filter({ hasText: text })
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
/** 一起改的弹窗里，某一项放进或不放进变更单 */
async function include(dlg: Locator, role: 'inc-p' | 'inc-b', on: boolean): Promise<void> {
  const boxEl = dlg.locator(`[data-role="${role}"]`)
  const checked = ((await boxEl.getAttribute('class')) ?? '').includes('is-checked')
  if (checked !== on) await boxEl.click()
  if (on) await expect(boxEl).toHaveClass(/is-checked/)
  else await expect(boxEl).not.toHaveClass(/is-checked/)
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
  await expect(dlg.locator('[data-role="days"] input')).toHaveValue('7')
  await dlg.getByPlaceholder('请说明变更依据').fill(reason)
  const eff = far ? FAR : dayAfter(10)
  if (far) await setEffectiveDate(dlg, FAR)
  else await expect(dlg.locator('.el-date-editor input')).toHaveValue(eff)
  await dlg.getByRole('button', { name: '提交复核' }).click()
  await expect(lastMessage(page)).toHaveText(`已提交，${WAIT}。提交人不能复核自己的申请。`)
  await expect(dlg).toBeHidden()
  await expect(tab(page, '待复核变更')).toHaveClass(/is-active/)
  const found = await mine(page, 'IN_REVIEW', reason)
  expect(found).toHaveLength(1)
  expect(found[0]).toMatchObject({ paramType: 'PLATFORM_PARAM', objectKey: K_PRICE, direction: 'TIGHTEN', effectiveMode: 'AT_TIME', announceDays: 7, beforeLabel: before.valueLabel })
  expect(Date.parse(found[0].effectiveAt ?? ''), `生效时间应该是 ${eff} 0 时（北京时间），后端记的是 ${found[0].effectiveAt}`).toBe(Date.parse(`${eff}T00:00:00+08:00`))
  return { before, change: found[0], eff }
}

interface PairSubmitted {
  k: ParamItemDto
  price: ParamItemDto
  batch: ParamItemDto
  /** 这张变更单上的几条，k 的那一条在最前 */
  rows: ChangeDto[]
  no: string
}

/** 提交人提交一张一起改的变更单，生效日期 35 天以后：k 调大 1，最小回补批量跟着调大；withPrice 为真时 k_价也放进去调大 1（三项） */
async function submitPair(page: Page, reason: string, withPrice: boolean): Promise<PairSubmitted> {
  const k = await param(page, K)
  const price = await param(page, K_PRICE)
  const batch = await param(page, BATCH)
  expect([k.inFlight ?? null, price.inFlight ?? null, batch.inFlight ?? null], 'k、k_价、最小回补批量现在不应该有在途的变更').toEqual([null, null, null])
  const newK = Number(k.value) + 1
  const newBatch = Math.max(Number(batch.value) + 1, newK)
  expect(newK, '两项的那一张不放 k_价：k 调大 1 以后不能高过现行的 k_价').toBeLessThanOrEqual(Number(price.value))
  await tab(page, '参数配置').click()
  await page.getByRole('button', { name: BOTH }).click()
  const dlg = dialog(page, BOTH_TITLE)
  const lines = dlg.locator('[data-table="pair"] tbody tr')
  await expect(lines.nth(0)).toContainText(k.valueLabel)
  await expect(lines.nth(1)).toContainText(price.valueLabel)
  await expect(lines.nth(2)).toContainText(batch.valueLabel)
  await fillNumber(dlg.locator('[data-role="k"] input'), newK)
  await include(dlg, 'inc-b', true)
  await fillNumber(dlg.locator('[data-role="batch"] input'), newBatch)
  await include(dlg, 'inc-p', withPrice)
  if (withPrice) await fillNumber(dlg.locator('[data-role="k-price"] input'), Number(price.value) + 1)
  else await expect(dlg.locator('[data-role="k-price"] input')).toBeDisabled()
  await expect(dlg.locator('[data-role="rule-errors"]')).toHaveCount(0)
  await dlg.getByPlaceholder('请说明变更依据').fill(reason)
  await setEffectiveDate(dlg, FAR)
  await dlg.getByRole('button', { name: '提交复核' }).click()
  const codes = withPrice ? [K, K_PRICE, BATCH] : [K, BATCH]
  await expect(lastMessage(page)).toHaveText(`已提交一张变更单（一起改，${codes.length} 项），${WAIT}。提交人不能复核自己的申请。`)
  await expect(dlg).toBeHidden()
  const found = await mine(page, 'IN_REVIEW', reason)
  expect(found.map((c) => c.objectKey).sort()).toEqual([...codes].sort())
  const rows = codes.map((code) => found.find((c) => c.objectKey === code)!)
  expect(new Set(rows.map((c) => c.pair?.pairId)).size, '几条是同一张变更单').toBe(1)
  /* 一张变更单一个申请编号：几条的编号都是它 */
  const no = rows[0].pair!.pairNo
  expect(rows.map((c) => c.pair?.pairNo)).toEqual(codes.map(() => no))
  expect(rows.map((c) => c.changeNo)).toEqual(codes.map(() => no))
  expect(found.every((c) => c.direction === 'TIGHTEN' && c.effectiveMode === 'AT_TIME' && c.announceDays === 7)).toBe(true)
  return { k, price, batch, rows, no }
}

/** 复核人把待复核里原因是 reason 的那一条复核通过 */
async function approve(page: Page, reason: string): Promise<void> {
  await tab(page, '待复核变更').click()
  await rowWith(page, 'pending', reason).getByRole('button', { name: '通过', exact: true }).click()
  await expect(box(page).locator('.el-message-box__title')).toHaveText('复核参数变更')
}

/** 在“待生效变更”里对申请编号是 no 的变更单申请撤销；页面上这一行变成“撤销待复核” */
async function applyRevoke(page: Page, no: string, why: string): Promise<Locator> {
  await tab(page, '待生效变更').click()
  const row = rowWith(page, 'queue', no)
  await row.getByRole('button', { name: '生效前撤销' }).click()
  const dlg = dialog(page, '生效前撤销')
  await expect(dlg.locator('.el-descriptions')).toContainText(no)
  await expect(dlg.locator('.el-descriptions')).toContainText(`原定生效时间${FAR}`)
  /* 公告要到生效日减 7 天那天才发出，现在还没有发过 */
  await expect(dlg.locator('[data-role="notice-unsent"]')).toHaveText(`这张变更单还没有发过公告（公告到生效日减提前天数那天，即 ${addDays(FAR, -7)} 才发出），撤销后不通知下游，原定的公告不再发出。`)
  await expect(dlg.locator('[data-role="notice-sent"]')).toHaveCount(0)
  await dlg.getByRole('button', { name: '提交撤销申请' }).click()
  await expect(lastMessage(page)).toHaveText('请填写撤销原因')
  await dlg.getByPlaceholder('请说明为什么在生效前撤销').fill(why)
  await dlg.getByRole('button', { name: '提交撤销申请' }).click()
  await expect(lastMessage(page)).toHaveText(`已提交撤销申请，${WAIT}。复核通过前，原变更仍按原定时间生效；到了生效时间还没复核的，这张撤销申请自动关闭并记入审计。`)
  await expect(dlg).toBeHidden()
  await expect(row).toContainText('撤销待复核')
  await expect(row).toContainText(`撤销原因：${why}`)
  return row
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

  test('运营（只读）：参数表、指标卡、分品类披露粒度和后端给的一致；修改、一起改都点不了；没有接口的数写“—”', async ({ page }) => {
    await login(page, READER)
    const list = await params(page)
    await baseline(page)

    await expect(page.locator('[data-role="readonly"]')).toContainText('只读')
    await expect(stat(page, '当前生效参数版本').locator('.value')).toHaveText(`V1.${list.revision}`)
    await expect(stat(page, '当前生效参数版本').locator('.foot')).toContainText('共 23 项参数')
    await expect(stat(page, '反推测试用例集').locator('.value')).toHaveText('— / —通过')
    await expect(stat(page, '全平台屏蔽率').locator('.value')).toHaveText('—%')
    await expect(page.locator('.stp-content .el-tabs__item')).toHaveText([/^参数配置/, /^待复核变更/, /^待生效变更/, /^变更历史/, /^反推测试用例集/, /^屏蔽率监控/])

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
    /* 23 行的“修改”和“一起改”都点不了 */
    const edits = page.locator('#pane-params').getByRole('button', { name: '修改' })
    await expect(edits).toHaveCount(23)
    for (let i = 0; i < 23; i++) await expect(edits.nth(i)).toBeDisabled()
    await expect(page.getByRole('button', { name: BOTH })).toBeDisabled()

    const grain = await api<GrainListDto>(page, '/api/biz/disclosure/granularity')
    await expect(tableRows(page, 'grain').locator('td:nth-child(1)')).toHaveText(grain.items.map((i) => i.categoryName))
    await expect(tableRows(page, 'grain').locator('td:nth-child(8)')).toHaveText(grain.items.map(() => '—'))

    await tab(page, '待复核变更').click()
    await expect(page.locator('#pane-pending [data-role="operator"]')).toContainText('（运营）')
    await expect(rowWith(page, 'pending', PREFIX)).toHaveCount(0)
    await tab(page, '待生效变更').click()
    await expect(page.locator('#pane-queue [data-role="operator"]')).toContainText('（运营）')
    await expect(page.locator('#pane-queue').getByRole('button')).toHaveCount(0)
    await tab(page, '反推测试用例集').click()
    await expect(tableRows(page, 'tests')).toHaveCount(27)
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
    await expect(row.getByRole('button', { name: '通过', exact: true })).toBeDisabled()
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

    expect((await mine(page, 'WITHDRAWN', reason)).map((c) => c.changeId)).toEqual([change.changeId])
    expect(await snapshot(page)).toEqual(start)
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数').locator('.p-val')).toHaveText(before.valueLabel)
    await expect(paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' })).toBeEnabled()
  })

  test('单项：收紧类关闭提前公告须填原因，原因记在变更单上 → 提交人撤回', async ({ page }) => {
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 关闭提前公告后撤回`
    const before = await param(page, K_PRICE)
    await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
    const dlg = dialog(page, '修改参数：价格单元格最小有价企业数')
    await fillNumber(dlg.locator('[data-role="value"] input'), Number(before.value) + 1)
    await expect(dlg.locator('[data-role="dir"]')).toHaveText('收紧')
    await dlg.getByPlaceholder('请说明变更依据').fill(reason)
    /* 收紧类可以关闭提前公告，关了以后原因必填；生效时间仍用指定日期（35 天以后），不走“复核通过后即生效” */
    await expect(dlg.locator('[data-role="no-notice-reason"]')).toHaveCount(0)
    await dlg.locator('.el-switch').click()
    await expect(dlg.locator('.el-switch')).not.toHaveClass(/is-checked/)
    await expect(dlg.locator('[data-role="no-notice-reason"]')).toBeVisible()
    const date = dlg.locator('.el-date-editor input')
    await date.fill(FAR)
    await date.press('Enter')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('关闭提前公告须填写原因')
    await expect(dlg).toBeVisible()
    expect(await mine(page, 'IN_REVIEW', reason)).toEqual([])
    await dlg.getByPlaceholder('关闭提前公告须填写原因').fill('联调：监管要求尽快收紧')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText(`已提交，${WAIT}。提交人不能复核自己的申请。`)

    const found = await mine(page, 'IN_REVIEW', reason)
    expect(found).toHaveLength(1)
    expect(found[0]).toMatchObject({ objectKey: K_PRICE, direction: 'TIGHTEN', effectiveMode: 'AT_TIME', announceOff: true, announceOffReason: '联调：监管要求尽快收紧' })
    expect(Date.parse(found[0].effectiveAt ?? '')).toBe(Date.parse(`${FAR}T00:00:00+08:00`))
    const row = rowWith(page, 'pending', reason)
    await expect(row.locator('td').nth(4)).toContainText('不提前公告，生效时通知')
    await expect(row.locator('td').nth(4)).toContainText('联调：监管要求尽快收紧')

    await row.getByRole('button', { name: '撤回' }).click()
    await expect(lastMessage(page)).toHaveText('已撤回申请')
    expect((await mine(page, 'WITHDRAWN', reason)).map((c) => c.changeId)).toEqual([found[0].changeId])
    expect(await snapshot(page)).toEqual(start)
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

  test('单项：复核通过（35 天以后生效）→ 待生效时不能再提交 → 申请撤销只是申请，申请人自己不能复核 → 另一个人驳回撤销 → 再申请 → 另一个人通过撤销，参数不变、没有生效', async ({ page }) => {
    test.setTimeout(120_000)
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 单项复核通过后撤销`
    const { before, change } = await submitKPrice(page, reason, true)
    const no = change.changeNo

    await login(page, REVIEWER)
    await approve(page, reason)
    await expect(box(page).locator('.el-message-box__message')).toHaveText(`确认通过“价格单元格最小有价企业数：${before.valueLabel} → ${change.afterLabel}”？通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。`)
    await box(page).getByRole('button', { name: '确认通过' }).click()
    await expect(lastMessage(page)).toHaveText(`复核通过。将于 ${FAR} 生效，系统按期向全部下游发送公告。生效前这项参数不能再提交新变更，要改先做生效前撤销。请回归反推测试用例集。`)
    await expect(rowWith(page, 'pending', reason)).toHaveCount(0)

    /* 已复核、待生效：参数的现行值没有变，只是写明哪天起改 */
    const pending = await mine(page, 'PENDING_EFFECTIVE', reason)
    expect(pending.map((c) => [c.changeId, c.status])).toEqual([[change.changeId, 'PENDING_EFFECTIVE']])
    const now = await param(page, K_PRICE)
    expect([now.value, now.usingDefault, now.inFlight?.status]).toEqual([before.value, before.usingDefault, 'PENDING_EFFECTIVE'])
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数').locator('.p-val')).toHaveText(before.valueLabel)
    await expect(paramRow(page, '价格单元格最小有价企业数')).toContainText(`${FAR} 起改为 ${change.afterLabel}`)
    /* 待生效的时候这一项不能再提交：点“修改”不开弹窗，提示先做生效前撤销 */
    await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
    await expect(lastMessage(page)).toContainText(`有已复核、待生效的变更（${no}，${FAR} 生效），不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交`)
    await expect(page.locator('.el-dialog:visible')).toHaveCount(0)

    /* 待生效变更里有它一行；公告要到生效日减 7 天才发出 */
    await tab(page, '待生效变更').click()
    const row = rowWith(page, 'queue', no)
    await expect(row).toHaveCount(1)
    await expect(row.locator('td').nth(2)).toHaveText(FAR)
    await expect(row.locator('[data-role="notice"]')).toContainText(`提前 7 天，${addDays(FAR, -7)} 发出`)
    await expect(row.locator('[data-role="notice"]')).not.toContainText('已发出')
    await tab(page, '变更历史').click()
    await expect(rowWith(page, 'history', reason)).toContainText('已复核，待生效')

    /* 复核人申请撤销（有提交权限的人都可以申请，不限原提交人）：只是申请，变更还在途，复核以前仍按原定时间生效 */
    await applyRevoke(page, no, '联调：生效前撤销（第一次）')
    const applied = await mine(page, 'PENDING_EFFECTIVE', reason)
    expect(applied.map((c) => [c.changeId, c.status, c.cancelStatus, c.cancelReason, c.canReviewCancel])).toEqual([[change.changeId, 'CANCEL_REVIEW', 'APPLIED', '联调：生效前撤销（第一次）', false]])
    await expect(row).toContainText(`${applied[0].cancelApplicantName} 申请撤销`)
    const waiting = await param(page, K_PRICE)
    expect([waiting.value, waiting.usingDefault, waiting.inFlight?.status]).toEqual([before.value, before.usingDefault, 'CANCEL_REVIEW'])
    /* 申请撤销的人不能复核自己的撤销申请：页面上“通过撤销”点不了、没有“驳回撤销”；直接调接口后端也不收（1530） */
    await expect(row.getByRole('button', { name: '通过撤销' })).toBeDisabled()
    await expect(row.getByRole('button', { name: '驳回撤销' })).toHaveCount(0)
    const self = await post(page, change.changeId, 'cancel/approve')
    expect([self.status(), (await body<unknown>(self)).code]).toEqual([403, 1530])
    expect((await mine(page, 'PENDING_EFFECTIVE', reason)).map((c) => c.status)).toEqual(['CANCEL_REVIEW'])
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数')).toContainText(`${FAR} 起改为 ${change.afterLabel}`)
    await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
    await expect(lastMessage(page)).toContainText('它的撤销申请正在等另一人复核，撤销复核通过以后才能重新提交')

    /* 另一个人（原提交人也可以，只要不是申请撤销的人）驳回撤销：要写意见；变更回到待生效，生效时间不变 */
    await login(page, SUBMITTER)
    await tab(page, '待生效变更').click()
    await row.getByRole('button', { name: '驳回撤销' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('驳回撤销申请')
    await box(page).getByRole('button', { name: '确认驳回' }).click()
    await expect(box(page).locator('.el-message-box__errormsg')).toHaveText('请填写驳回意见')
    await box(page).locator('input').fill('联调：先不撤')
    await box(page).getByRole('button', { name: '确认驳回' }).click()
    await expect(lastMessage(page)).toHaveText('已驳回撤销申请，变更回到待生效，仍按原定时间生效；可以再次申请撤销')
    await expect(row).not.toContainText('撤销待复核')
    await expect(row.locator('[data-role="revoke-note"]')).toContainText('联调：先不撤')
    const rejected = await mine(page, 'PENDING_EFFECTIVE', reason)
    expect(rejected.map((c) => [c.status, c.cancelStatus, c.cancelReviewComment])).toEqual([['PENDING_EFFECTIVE', 'REJECTED', '联调：先不撤']])
    expect(Date.parse(rejected[0].effectiveAt ?? '')).toBe(Date.parse(`${FAR}T00:00:00+08:00`))

    /* 可以再次申请；这一次由提交人申请、复核人通过 */
    await applyRevoke(page, no, '联调：生效前撤销（第二次）')
    await expect(row.getByRole('button', { name: '通过撤销' })).toBeDisabled()
    await login(page, REVIEWER)
    await tab(page, '待生效变更').click()
    await row.getByRole('button', { name: '通过撤销' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('复核生效前撤销')
    await expect(box(page).locator('.el-message-box__message')).toHaveText(`确认撤销“${no} 价格单元格最小有价企业数”？撤销后参数保持现行值。这张变更单没发过公告，不通知下游。`)
    await box(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(lastMessage(page)).toHaveText(`撤销已复核通过。${no} 不再生效，参数保持现行值，可以重新提交变更。这张变更单没发过公告，不通知下游。`)
    await expect(rowWith(page, 'queue', no)).toHaveCount(0)
    await tab(page, '变更历史').click()
    const done = rowWith(page, 'history', reason)
    await expect(done).toContainText('已撤回')
    await expect(done.locator('[data-role="status-note"]')).toHaveText('生效前撤销')
    await expect(done.locator('[data-note="revoked"]')).toContainText('生效前撤销：联调：生效前撤销（第二次）')
    await expect(done.locator('[data-note="revoked"]')).toContainText('没发过公告，不通知下游')

    const withdrawn = await mine(page, 'WITHDRAWN', reason)
    expect(withdrawn.map((c) => [c.changeId, c.cancelStatus, c.announced ?? false])).toEqual([[change.changeId, 'APPROVED', false]])
    expect(await mine(page, 'EFFECTIVE', reason)).toEqual([])
    expect(await mine(page, 'PENDING_EFFECTIVE', reason)).toEqual([])
    expect(await snapshot(page)).toEqual(start)
    await tab(page, '参数配置').click()
    await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
    await expect(dialog(page, '修改参数：价格单元格最小有价企业数')).toBeVisible()
  })

  test('一起改（两项）：一张变更单一个申请编号，待复核里一行 → 有在途时入口不让再进 → 提交人撤回是整单', async ({ page }) => {
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 一起改两项提交后撤回`
    const { k, batch, rows, no } = await submitPair(page, reason, false)

    const row = rowWith(page, 'pending', reason)
    await expect(row).toHaveCount(1)
    await expect(row.locator('td').nth(0)).toHaveText(no)
    await expect(row).toContainText('一起改：k、最小回补批量')
    await expect(row).toContainText('一张变更单，2 项同时生效')
    await expect(row).toContainText(`单元格最小贡献企业数（k）`)
    await expect(row).toContainText(k.valueLabel)
    await expect(row).toContainText(rows[0].afterLabel)
    await expect(row).toContainText(batch.valueLabel)
    await expect(row).toContainText(rows[1].afterLabel)
    await expect(row.locator('td').nth(3)).toHaveText(FAR)
    await expect(row.getByRole('button', { name: '通过', exact: true })).toBeDisabled()

    await tab(page, '参数配置').click()
    await expect(paramRow(page, '单元格最小贡献企业数')).toContainText('有 1 项变更待复核')
    await expect(paramRow(page, '最小回补批量')).toContainText('有 1 项变更待复核')
    await expect(paramRow(page, '价格单元格最小有价企业数')).not.toContainText('变更待复核')
    await page.getByRole('button', { name: BOTH }).click()
    await expect(lastMessage(page)).toHaveText(`k 有变更待复核（${no}），复核完成后才能再提交`)
    await expect(dialog(page, BOTH_TITLE)).toBeHidden()

    await tab(page, '待复核变更').click()
    await row.getByRole('button', { name: '撤回' }).click()
    await expect(lastMessage(page)).toHaveText('已撤回申请')
    await expect(rowWith(page, 'pending', reason)).toHaveCount(0)
    await tab(page, '变更历史').click()
    await expect(rowWith(page, 'history', reason)).toHaveCount(1)
    await expect(rowWith(page, 'history', reason)).toContainText('已撤回')

    expect((await mine(page, 'WITHDRAWN', reason)).map((c) => c.changeId).sort()).toEqual(rows.map((c) => c.changeId).sort())
    expect(await snapshot(page)).toEqual(start)
  })

  test('一起改（三项，含 k_价）：另一个人复核通过（35 天以后，三项都待生效）→ 申请撤销是整单 → 另一个人通过撤销，三条一起撤销，参数不变、没有生效', async ({ page }) => {
    test.setTimeout(120_000)
    await login(page, SUBMITTER)
    await baseline(page)
    const reason = `${RUN} 一起改三项复核通过后撤销`
    const { k, price, batch, rows, no } = await submitPair(page, reason, true)
    const ids = rows.map((c) => c.changeId).sort()

    await login(page, REVIEWER)
    await approve(page, reason)
    await expect(box(page).locator('.el-message-box__message')).toContainText('确认通过“一起改：k、k_价、最小回补批量：')
    await expect(box(page).locator('.el-message-box__message')).toContainText('3 项同时生效。通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。')
    await box(page).getByRole('button', { name: '确认通过' }).click()
    await expect(lastMessage(page)).toHaveText(`复核通过。3 项将于 ${FAR} 同时生效，系统按期向全部下游发送公告。生效前这几项参数不能再提交新变更，要改先做生效前撤销。请回归反推测试用例集。`)

    expect((await mine(page, 'PENDING_EFFECTIVE', reason)).map((c) => c.changeId).sort()).toEqual(ids)
    const list = await params(page)
    const valueOf = (code: string): string => list.items.find((i) => i.code === code)!.value
    expect([valueOf(K), valueOf(K_PRICE), valueOf(BATCH)]).toEqual([k.value, price.value, batch.value])
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '单元格最小贡献企业数')).toContainText(`${FAR} 起改为 ${rows[0].afterLabel}`)
    await expect(paramRow(page, '价格单元格最小有价企业数')).toContainText(`${FAR} 起改为 ${rows[1].afterLabel}`)
    await expect(paramRow(page, '最小回补批量')).toContainText(`${FAR} 起改为 ${rows[2].afterLabel}`)
    await page.getByRole('button', { name: BOTH }).click()
    await expect(lastMessage(page)).toHaveText(`k 有已复核、待生效的变更（${no}，${FAR} 生效），不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交；${no} 是一张一起改的变更单，只能整单撤销`)
    await expect(dialog(page, BOTH_TITLE)).toBeHidden()

    /* 待生效变更里是一行三项；申请撤销是整张变更单 */
    await tab(page, '待生效变更').click()
    const row = rowWith(page, 'queue', no)
    await expect(row).toHaveCount(1)
    await expect(row).toContainText('一张变更单，3 项同时生效')
    await row.getByRole('button', { name: '生效前撤销' }).click()
    await expect(dialog(page, '生效前撤销')).toContainText('这是一张一起改的变更单，只能整单撤销：3 项一起撤销，不能只撤其中一项。')
    await dialog(page, '生效前撤销').getByRole('button', { name: '取消' }).click()
    await applyRevoke(page, no, '联调：三项一起撤销')
    const applied = await mine(page, 'PENDING_EFFECTIVE', reason)
    expect(applied.map((c) => c.changeId).sort()).toEqual(ids)
    expect(applied.map((c) => `${c.status} ${c.cancelStatus}`)).toEqual(['CANCEL_REVIEW APPLIED', 'CANCEL_REVIEW APPLIED', 'CANCEL_REVIEW APPLIED'])
    await expect(row.getByRole('button', { name: '通过撤销' })).toBeDisabled()

    await login(page, SUBMITTER)
    await tab(page, '待生效变更').click()
    await row.getByRole('button', { name: '通过撤销' }).click()
    await expect(box(page).locator('.el-message-box__message')).toHaveText(`确认撤销“${no} 一起改：k、k_价、最小回补批量”？这是一张一起改的变更单，3 项一起撤销。撤销后参数保持现行值。这张变更单没发过公告，不通知下游。`)
    await box(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(lastMessage(page)).toHaveText(`撤销已复核通过。${no} 整单不再生效，参数保持现行值，可以重新提交变更。这张变更单没发过公告，不通知下游。`)
    await expect(rowWith(page, 'queue', no)).toHaveCount(0)
    await tab(page, '变更历史').click()
    await expect(rowWith(page, 'history', reason)).toHaveCount(1)
    await expect(rowWith(page, 'history', reason).locator('td').nth(0)).toHaveText(no)
    await expect(rowWith(page, 'history', reason)).toContainText('已撤回')

    expect((await mine(page, 'WITHDRAWN', reason)).map((c) => c.changeId).sort()).toEqual(ids)
    expect(await mine(page, 'EFFECTIVE', reason)).toEqual([])
    expect(await mine(page, 'PENDING_EFFECTIVE', reason)).toEqual([])
    expect(await snapshot(page)).toEqual(start)
  })

  test('收尾：这一轮写的变更都已经撤回或驳回，没有待复核、待生效、撤销待复核、已生效的；参数和开跑前一样', async ({ page }) => {
    await login(page, REVIEWER)
    for (const status of ['IN_REVIEW', 'PENDING_EFFECTIVE', 'CANCEL_REVIEW', 'EFFECTIVE', 'SUPERSEDED'] as const) {
      expect((await changes(page, status)).filter((c) => c.reason.startsWith(RUN)).map((c) => `${c.changeNo} ${c.status}`), status).toEqual([])
    }
    const done = [...(await changes(page, 'WITHDRAWN')), ...(await changes(page, 'REJECTED'))].filter((c) => c.reason.startsWith(RUN))
    /* 单项四条（撤回、关闭公告后撤回、驳回、生效前撤销），一起改两项的两条、三项的三条 */
    expect(done).toHaveLength(9)
    expect(done.filter((c) => c.status === 'REJECTED')).toHaveLength(1)
    /* 生效前撤销的四条（单项一条、三项的三条）都是另一个人复核通过才撤掉的 */
    expect(done.filter((c) => c.cancelStatus === 'APPROVED')).toHaveLength(4)
    for (const c of done.filter((x) => x.cancelStatus === 'APPROVED')) expect(c.cancelReviewerName, `${c.changeNo} 的撤销复核人不能是申请人`).not.toBe(c.cancelApplicantName)
    if (start) expect(await snapshot(page)).toEqual(start)
  })
})
