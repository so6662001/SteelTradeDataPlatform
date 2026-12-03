/* PG-O05 非钢材下游准入与申报核对：对着真实接口跑（联调）。前端不开 mock、用后端会话，接口转给一个已经起好的 sdp-biz-api。
 *
 * 怎么跑（先自己把 sdp-biz-api 起好，办法见 e2e/README.md“对着真实接口跑”；定时线程都关掉）：
 *   e2e/live/ns-downstream.live.sh seed
 *   E2E_LIVE=http://127.0.0.1:19088 pnpm exec playwright test --project=live ns-downstream
 *   e2e/live/ns-downstream.live.sh clean
 * 后端没有“替企业提交准入申请”“写核对结果”的运营接口，用到的六家测试企业是预置脚本直接写进业务库的
 * （ns-downstream.live.seed.sql）：名称以 E2E-T-M1-20- 开头，企业标识 9676001 至 9676006（7I 线专用段）。
 * 用例会改它们的申请状态和核对的跟进状态，所以每跑一次之前都要重新 seed，跑完 clean。别的企业只读，不改。
 *
 * 平台参数一条都不让它生效：规模档的调整只走“提交（生效日期 30 天以后）→ 撤回”和
 * “提交 → 另一人复核通过 → 申请撤销 → 另一个账号复核通过撤销”（须复核的变更只调“生效前撤销”不算撤掉，
 * 变更还在途，会留在共用库里；所以用例最后核对后端没有这条线留下的在途变更）。
 * 提交的原因都以 E2E-T-M1-20- 开头，清理脚本按这个删；申报核对的两个阈值不提交（页面上入口也灰着）。
 *
 * 清不掉的：审计库里每次登录、每次查看申请、每次变更各一条，加上“申请撤销的人复核自己的撤销申请，已拒绝”一条（审计只能追加）。
 * 没有走的：
 *   - 准入“通过”：测试环境没接企业认证（后端报 5660），通过以后还会建企业档案和板块状态，共用库里收拾不干净；
 *   - “登记意向”和后面的“通知可以接入”“批量通知”：业务库里现在没有不在受理范围内的大类，真实环境里造不出
 *     “申报的大类全部不在受理范围内”的申请；
 *   - 暂缓以后“放回待审核”成功：加工企业现在没有纳入，后端拒绝（3646），这里看的就是被拒绝。
 * 这几样在视图测试和 mock 的端到端用例里走过。 */
import { test as base, type APIResponse, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('admin', 'ns-downstream')
const PREFIX = 'E2E-T-M1-20-'
const A = { id: '9676001', name: `${PREFIX}甲建材有限公司` }
const B = { id: '9676002', name: `${PREFIX}乙辅材经营部` }
const C = { id: '9676003', name: `${PREFIX}丙金属加工厂` }
const D = { id: '9676004', name: `${PREFIX}丁钢贸有限公司` }
const E = { id: '9676005', name: `${PREFIX}戊五金有限公司` }
/* 己没有画像。对没有画像的企业记录说明，后端以前改了状态却返回 5001（OQ-361），主干已经修了，这里操作一次核对 */
const F = { id: '9676006', name: `${PREFIX}己建材经营部` }
const BAND_TYPE = 'NS_SCALE_BAND'
const BANDS_NOW = ['500 万元以下', '500–2000 万元', '2000 万–1 亿元', '1 亿元以上']
const BANDS_NEXT = '300 万元以下 / 300–1000 万元 / 1000–5000 万元 / 5000 万元以上'

/* 和 support/fixtures.ts 一样盯着页面：脚本报错、控制台 error、失败的请求都算用例失败。
 * 故意让后端拒绝的操作，用例先把预料中的那一条登记进 expected。 */
const test = base.extend<{ expected: string[]; watch: void }>({
  expected: async ({}, use) => {
    await use([])
  },
  watch: [
    async ({ page, expected }, use) => {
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
      expect(problems, '除了登记过的，页面上不应该有脚本报错、控制台 error 或失败的请求').toEqual(expected)
    },
    { auto: true },
  ],
})

interface Envelope<T> {
  code: number
  message: string
  data: T
}
interface CategoryDto {
  categoryCode: string
  name: string
  steel: boolean
  accepted: boolean
  main: boolean
}
interface AdmissionDto {
  applicationId: string
  enterpriseName: string
  status: string
  businessForm: string
  categories: CategoryDto[]
  regionCode?: string
  certifiedAtSubmit?: boolean
  agreementConfirmed: boolean
  conclusion?: string
  reviewNote?: string
  supplementItems?: string[]
  allowedConclusions?: string[]
  approveBlockers?: string[]
  certificationStatus?: string
}
interface CheckDto {
  enterpriseId: string
  enterpriseName: string
  cityName?: string
  months: number
  status: string
  remindCount: number
  lastRemindChannels?: string[]
  note?: string
}
interface ParamDto {
  code: string
  value: string
  reviewRequired: boolean
}
interface ChangeDto {
  changeId: string
  status: string
  reason: string
  cancelStatus?: string
  cancelApplicantName?: string
  cancelReviewerName?: string
  withdrawnByName?: string
  withdrawReason?: string
  canCancel: boolean
  canReviewCancel?: boolean
}
interface InFlightDto {
  changeId: string
  status: string
  afterValue: string
}
interface BandDto {
  versionNo: number
  value: string
  inFlight?: InFlightDto
}

async function body<T>(res: APIResponse): Promise<Envelope<T>> {
  return (await res.json()) as Envelope<T>
}
/** 用页面现在的登录态直接问后端（走的是同一个开发服务器的转发） */
async function api<T>(page: Page, path: string): Promise<T> {
  const res = await page.request.get(path)
  expect(res.status(), `GET ${path}`).toBe(200)
  return (await body<T>(res)).data
}
const admissions = async (page: Page): Promise<AdmissionDto[]> => (await api<{ items: AdmissionDto[] }>(page, '/api/biz/admin/admissions?pageSize=100')).items
const admission = (page: Page, id: string): Promise<AdmissionDto> => api<AdmissionDto>(page, `/api/biz/admin/admissions/${id}`)
const checks = async (page: Page): Promise<CheckDto[]> => (await api<{ items: CheckDto[] }>(page, '/api/biz/admin/declaration-checks?pageSize=100')).items
const bandChanges = async (page: Page): Promise<ChangeDto[]> => (await api<{ items: ChangeDto[] }>(page, `/api/biz/param-changes?paramType=${BAND_TYPE}&objectKey=default&pageSize=100`)).items
const bandChange = async (page: Page, changeId: string): Promise<ChangeDto> => (await api<{ change: ChangeDto }>(page, `/api/biz/param-changes/${changeId}`)).change
const IN_FLIGHT = ['IN_REVIEW', 'PENDING_EFFECTIVE', 'CANCEL_REVIEW']
const bandObject = (page: Page): Promise<BandDto> => api<BandDto>(page, `/api/biz/param-objects/current?paramType=${BAND_TYPE}&objectKey=default`)

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function login(page: Page, account: string): Promise<void> {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
}
async function openAs(page: Page, account: string): Promise<void> {
  await login(page, account)
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('非钢材下游准入与申报核对')
  await expect(rowOf(pane(page, 'app'), A.name)).toBeVisible({ timeout: 30_000 })
}

type TabName = 'app' | 'intent' | 'mis' | 'stat' | 'band'
const tab = (page: Page, name: TabName): Locator => page.locator(`#tab-${name}`)
const pane = (page: Page, name: TabName): Locator => page.locator(`#pane-${name}`)
const stat = (page: Page, label: string): Locator => page.locator('.grid.c5 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const rowsOf = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const rowOf = (root: Locator, name: string): Locator => rowsOf(root).filter({ has: root.page().locator(`td b:text-is("${name}")`) })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const message = (page: Page, text: string): Locator => page.locator('.el-message', { hasText: text })
const radio = (root: Locator, label: string): Locator => root.locator('.el-radio').filter({ hasText: new RegExp(`^${label.replace(/[()（）]/g, '\\$&')}$`) })
const checkbox = (root: Locator, label: string): Locator => root.locator('.el-checkbox').filter({ hasText: new RegExp(`^${label}$`) })
const info = (dlg: Locator, label: string): Locator => dlg.locator('.el-descriptions__label', { hasText: new RegExp(`^${label}$`) }).locator('xpath=following-sibling::*[1]')
const band = (page: Page): Locator => pane(page, 'band').locator('[data-role=band]')
const pending = (page: Page): Locator => band(page).locator('[data-role=pending-change]')

async function openBand(page: Page): Promise<void> {
  await tab(page, 'band').click()
  await expect(band(page).locator('.band-row .box')).toHaveCount(4)
}

/** 今天之后第 n 天，按浏览器所在的时区（和页面算“晚于今天”用的是同一个钟） */
const dayAfter = (page: Page, n: number): Promise<string> =>
  page.evaluate((days) => {
    const d = new Date(Date.now() + days * 86_400_000)
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
  }, n)

/** 提交一条规模档的调整：分界值 300、1000、5000，生效日期 30 天以后 */
async function submitBandChange(page: Page, reason: string): Promise<string> {
  const eff = await dayAfter(page, 30)
  await band(page).getByRole('button', { name: '调整档位' }).click()
  const dlg = dialog(page, '调整非钢材规模档')
  await expect(dlg.locator('.el-form-item')).toHaveCount(5)
  for (const [i, v] of [[0, '300'], [1, '1000'], [2, '5000']] as const) {
    const input = dlg.locator('.el-input-number input').nth(i)
    await input.fill(v)
    await input.blur()
  }
  const date = dlg.locator('.el-date-editor input')
  await date.fill(eff)
  await date.press('Enter')
  await dlg.locator('textarea').fill(reason)
  await dlg.getByRole('button', { name: '提交复核' }).click()
  await expect(message(page, '档位调整已提交复核')).toBeVisible()
  await expect(dlg).toBeHidden()
  return eff
}

test.describe.configure({ mode: 'serial' })

test('预置数据在：没有的话先执行 e2e/live/ns-downstream.live.sh seed', async ({ page }) => {
  await openAs(page, 'op_operator')
  const mine = (await admissions(page)).filter((a) => a.enterpriseName.startsWith(PREFIX))
  expect(mine.map((a) => `${a.applicationId} ${a.status}`).sort(), '甲、乙、丙三份都在待审核（跑过一次以后要重新 seed）').toEqual([`${A.id} PENDING`, `${B.id} PENDING`, `${C.id} PENDING`])
  const mineChecks = (await checks(page)).filter((c) => c.enterpriseName.startsWith(PREFIX))
  expect(mineChecks.map((c) => `${c.enterpriseId} ${c.status} ${c.remindCount}`).sort(), '丁、戊、己三条核对结果都在待跟进').toEqual([`${D.id} FOLLOW_UP 0`, `${E.id} FOLLOW_UP 0`, `${F.id} FOLLOW_UP 0`])
  const object = await bandObject(page)
  expect(object.inFlight, '规模档没有在途的调整').toBeUndefined()
  expect(object.value, '规模档现行的分界值是初始值').toBe('[500,2000,10000]')
})

test('准入审核的列表、指标卡、页签上的数和后端一致；所在地写行政区划的全称', async ({ page }) => {
  await openAs(page, 'op_operator')
  const all = await admissions(page)
  const waiting = all.filter((a) => a.status === 'PENDING').length
  await expect(rowsOf(pane(page, 'app'))).toHaveCount(all.length)
  await expect(rowsOf(pane(page, 'app')).locator('.ent-name b')).toHaveText(all.map((a) => a.enterpriseName))
  await expect(stat(page, '待审核的准入申请').locator('.value')).toHaveText(`${waiting}家`)
  await expect(stat(page, '待审核的准入申请').locator('.foot')).toHaveText(`全部申请 ${all.length} 份`)
  await expect(tab(page, 'app')).toHaveText(`准入审核${waiting}`)
  /* 没有接口的两张卡写“—” */
  await expect(stat(page, '经营非钢材的下游企业').locator('.value')).toHaveText('—家')
  await expect(stat(page, '非钢材待映射积压').locator('.value')).toHaveText('—万行')

  const a = rowOf(pane(page, 'app'), A.name).locator('td')
  await expect(a.nth(0)).toHaveText(`${A.id}2026-11-28 09:30`)
  await expect(a.nth(1)).toHaveText(`${A.name}江苏省 · 苏州市 · 钢材和非钢材都经营`)
  await expect(a.nth(2)).toHaveText('建筑钢材配套辅材全部在受理范围内')
  await expect(a.nth(2).locator('.c-tag.main')).toHaveText('建筑钢材')
  await expect(a.nth(4)).toHaveText('已通过')
  await expect(a.nth(5)).toHaveText('未签署')
  await expect(a.nth(6)).toHaveText('待审核')
  await expect(a.nth(7)).toHaveText('审核')
  const b = rowOf(pane(page, 'app'), B.name).locator('td')
  await expect(b.nth(1)).toHaveText(`${B.name}— · 只经营非钢材`)
  await expect(b.nth(4)).toHaveText('未通过')
  const c = rowOf(pane(page, 'app'), C.name).locator('td')
  await expect(c.nth(1)).toHaveText(`${C.name}江苏省 · 苏州市 · 加工企业`)
  await expect(c.nth(2).locator('.c-tag.main')).toHaveText('管材')
})

test('甲：协议没有确认，后端只让退回补充；退回以后列表和后端都变成已退回，只能看', async ({ page }) => {
  await openAs(page, 'op_operator')
  const before = await admission(page, A.id)
  expect(before.allowedConclusions, '后端说只能退回补充').toEqual(['RETURN'])
  await rowOf(pane(page, 'app'), A.name).getByRole('button', { name: '审核', exact: true }).click()
  const dlg = dialog(page, `准入审核 · ${A.name}`)
  await expect(info(dlg, '类型')).toHaveText('钢材和非钢材都经营')
  await expect(info(dlg, '申报的经营大类')).toHaveText('建筑钢材、配套辅材；主营 建筑钢材')
  await expect(info(dlg, '《数据授权协议》')).toHaveText('未签署')
  await expect(dlg.locator('.el-radio')).toHaveText(['退回补充'])
  await expect(dlg.locator('.el-dialog__body .tip-box')).toHaveText('企业认证没有通过或协议没有签署的，不能通过。')
  /* 默认勾上缺的：后端说认证状态查不到（测试环境没接企业认证）、协议没有确认 */
  expect(before.approveBlockers).toEqual(['NOT_CERTIFIED', 'AGREEMENT_NOT_CONFIRMED'])
  await expect(checkbox(dlg, '货袋子企业认证')).toHaveClass(/is-checked/)
  await expect(checkbox(dlg, '签署《数据授权协议》')).toHaveClass(/is-checked/)
  await dlg.locator('textarea').fill(`${PREFIX}联调：请先签署协议`)
  await dlg.getByRole('button', { name: '提交结论' }).click()
  await expect(message(page, '已退回，并通知企业补充')).toBeVisible()
  await expect(dlg).toBeHidden()

  const after = await admission(page, A.id)
  expect(after.status).toBe('RETURNED')
  expect(after.conclusion).toBe('RETURN')
  expect(after.supplementItems?.slice().sort()).toEqual(['AGREEMENT', 'CERTIFICATION'])
  expect(after.reviewNote).toBe(`${PREFIX}联调：请先签署协议`)
  const row = rowOf(pane(page, 'app'), A.name).locator('td')
  await expect(row.nth(6)).toContainText('已退回')
  await expect(row.nth(6)).toContainText('退回，等企业补充')
  await expect(row.nth(7)).toHaveText('查看')
  await row.nth(7).getByRole('button', { name: '查看' }).click()
  const view = dialog(page, `准入申请 · ${A.name}`)
  await expect(info(view, '状态')).toHaveText('已退回')
  await expect(info(view, '需要补充')).toHaveText('货袋子企业认证、签署《数据授权协议》')
  await expect(info(view, '说明')).toHaveText(`${PREFIX}联调：请先签署协议`)
  await expect(view.locator('.el-form-item')).toHaveCount(0)
  await view.getByRole('button', { name: '关闭', exact: true }).click()
})

test('丙：加工企业只能暂缓或退回补充；暂缓以后“放回待审核”被后端拒绝（还没有纳入），弹窗留着', async ({ page, expected }) => {
  await openAs(page, 'op_operator')
  const before = await admission(page, C.id)
  expect(before.allowedConclusions).toEqual(['DEFER', 'RETURN'])
  await rowOf(pane(page, 'app'), C.name).getByRole('button', { name: '审核', exact: true }).click()
  const dlg = dialog(page, `准入审核 · ${C.name}`)
  await expect(dlg.locator('.op-desc')).toHaveText('加工企业能不能以下游身份接入，业务方还没有说（N-82）。这里先不通过。')
  await expect(dlg.locator('.el-radio')).toHaveText(['暂缓（待业务方确认）', '退回补充'])
  await expect(radio(dlg, '暂缓（待业务方确认）')).toHaveClass(/is-checked/)
  await dlg.locator('textarea').fill(`${PREFIX}联调：等业务方确认`)
  await dlg.getByRole('button', { name: '提交结论' }).click()
  await expect(message(page, '已标为暂缓')).toBeVisible()
  expect((await admission(page, C.id)).status).toBe('DEFERRED')

  const row = rowOf(pane(page, 'app'), C.name)
  await expect(row.locator('td').nth(6)).toContainText('暂缓')
  expected.push(`POST /api/biz/admin/admissions/${C.id}/reopen 409`)
  await row.getByRole('button', { name: '放回待审核' }).click()
  const reopen = dialog(page, `放回待审核 · ${C.name}`)
  await expect(reopen.getByRole('button', { name: '放回待审核' })).toBeDisabled()
  await reopen.locator('textarea').fill(`${PREFIX}联调：试一下放回`)
  await reopen.getByRole('button', { name: '放回待审核' }).click()
  await expect(page.locator('.el-message--error')).toBeVisible()
  await expect(reopen).toBeVisible()
  expect((await admission(page, C.id)).status, '后端拒绝了，还是暂缓').toBe('DEFERRED')
  await reopen.getByRole('button', { name: '取消' }).click()
})

test('意向登记：后端没有登记意向的申请时是空的；“登记意向”灰着', async ({ page }) => {
  await openAs(page, 'op_operator')
  const intents = (await admissions(page)).filter((a) => a.status === 'INTENT')
  await tab(page, 'intent').click()
  await expect(rowsOf(pane(page, 'intent'))).toHaveCount(intents.length)
  await expect(stat(page, '登记意向').locator('.value')).toHaveText(`${intents.length}家`)
  if (!intents.length) {
    await expect(pane(page, 'intent').locator('.el-table__empty-text')).toHaveText('还没有登记意向的企业')
    await expect(pane(page, 'intent').locator('[data-role=goods-rank] tbody')).toHaveText('没有等待受理范围扩大的意向')
    await pane(page, 'intent').getByRole('button', { name: '受理范围扩大后批量通知' }).click()
    await expect(message(page, '没有等待通知的意向')).toBeVisible()
  }
  await expect(page.locator('.stp-page-head').getByRole('button', { name: '登记意向' })).toBeDisabled()
})

test('申报核对：列表、说明里的两个阈值和后端一致；“调整核对参数”灰着（后端登记成不须复核）', async ({ page }) => {
  await openAs(page, 'op_operator')
  const all = await checks(page)
  const params = (await api<{ items: ParamDto[] }>(page, '/api/biz/params?group=OTHER')).items
  const months = params.find((p) => p.code === 'other.declarationCheckMonths')!
  const share = params.find((p) => p.code === 'other.declarationCheckSharePercent')!
  await tab(page, 'mis').click()
  await expect(rowsOf(pane(page, 'mis'))).toHaveCount(all.length)
  await expect(rowsOf(pane(page, 'mis')).locator('.ent-name b')).toHaveText(all.map((c) => c.enterpriseName))
  const open = all.filter((c) => c.status === 'FOLLOW_UP' || c.status === 'REMINDED').length
  await expect(stat(page, '申报与上传不符').locator('.value')).toHaveText(`${open}家`)
  const rule = pane(page, 'mis').locator('[data-role=check-rule]')
  await expect(rule.locator('b.num')).toHaveText([months.value, `${share.value}%`, months.value])
  await expect(pane(page, 'mis').locator('.el-table__header th').nth(2)).toHaveText(`近 ${months.value} 个月上传数据的大类分布`)
  expect([months.reviewRequired, share.reviewRequired], '后端现在把两个阈值登记成不须复核').toEqual([false, false])
  const edit = rule.locator('[data-role=edit-check]')
  await expect(edit).toHaveClass(/link-off/)
  await expect(edit).toHaveAttribute('title', /后端现在把这两个参数登记成不须复核/)
  await edit.click()
  await expect(page.locator('.el-dialog:visible')).toHaveCount(0)

  const d = rowOf(pane(page, 'mis'), D.name).locator('td')
  await expect(d.nth(0)).toHaveText(`${D.name}苏州市`)
  await expect(d.nth(1)).toHaveText('建筑钢材')
  await expect(d.nth(2)).toHaveText('建筑钢材 82%配套辅材 18%')
  await expect(d.nth(3)).toHaveText('连续 3 个月上传了没有申报的“配套辅材”')
  await expect(d.nth(4)).toHaveText('没有提醒过')
  await expect(d.nth(5)).toHaveText('待跟进')
  const e = rowOf(pane(page, 'mis'), E.name).locator('td')
  await expect(e.nth(0)).toHaveText(`${E.name}无锡市`)
  await expect(e.nth(1).locator('.c-tag.bad')).toHaveText('管材')
  await expect(e.nth(3)).toHaveText('申报的“管材”连续 3 个月没有任何数据')
  /* 己没有画像，接口不返回所在的城市 */
  expect(all.find((c) => c.enterpriseId === F.id)?.cityName).toBeUndefined()
  await expect(rowOf(pane(page, 'mis'), F.name).locator('td').nth(0)).toHaveText(`${F.name}—`)
})

test('丁：提醒企业（站内信加电话回访，带附言）以后，后端和列表都是已提醒 1 次', async ({ page }) => {
  await openAs(page, 'op_operator')
  await tab(page, 'mis').click()
  await rowOf(pane(page, 'mis'), D.name).getByRole('button', { name: '提醒企业' }).click()
  const dlg = dialog(page, '提醒企业更正经营大类申报')
  await expect(info(dlg, '企业')).toHaveText(D.name)
  await expect(info(dlg, '已提醒')).toHaveText('没有提醒过')
  await expect(checkbox(dlg, '站内信')).toHaveClass(/is-checked/)
  await checkbox(dlg, '电话回访').click()
  await dlg.locator('textarea').fill(`${PREFIX}联调：请核对经营大类`)
  await dlg.getByRole('button', { name: '发送提醒' }).click()
  await expect(message(page, '已提醒企业核对经营大类申报')).toBeVisible()
  await expect(dlg).toBeHidden()

  const after = (await checks(page)).find((c) => c.enterpriseId === D.id)!
  expect(after.status).toBe('REMINDED')
  expect(after.remindCount).toBe(1)
  expect(after.lastRemindChannels).toEqual(['SITE_MESSAGE', 'PHONE'])
  expect(after.note).toBe(`${PREFIX}联调：请核对经营大类`)
  const row = rowOf(pane(page, 'mis'), D.name).locator('td')
  await expect(row.nth(4)).toHaveText(/^1 次，最近 \d\d-\d\d$/)
  await expect(row.nth(5)).toContainText('已提醒')
  await expect(row.nth(6)).toHaveText('提醒企业记录说明')
})

test('戊：记录说明“企业说明了原因，申报不用改”以后，后端和列表都是已说明，不再有操作', async ({ page }) => {
  await openAs(page, 'op_operator')
  await tab(page, 'mis').click()
  await rowOf(pane(page, 'mis'), E.name).getByRole('button', { name: '记录说明' }).click()
  const dlg = dialog(page, '记录企业的说明')
  await expect(radio(dlg, '企业说明了原因，申报不用改')).toHaveClass(/is-checked/)
  await expect(dlg.getByRole('button', { name: '保存' })).toBeDisabled()
  await dlg.locator('textarea').fill(`${PREFIX}联调：管材业务是季节性的`)
  await dlg.getByRole('button', { name: '保存' }).click()
  await expect(message(page, '已记录')).toBeVisible()

  const after = (await checks(page)).find((c) => c.enterpriseId === E.id)!
  expect(after.status).toBe('EXPLAINED')
  expect(after.note).toBe(`${PREFIX}联调：管材业务是季节性的`)
  const row = rowOf(pane(page, 'mis'), E.name).locator('td')
  await expect(row.nth(5)).toContainText('已说明')
  await expect(row.nth(5)).toContainText(`${PREFIX}联调：管材业务是季节性的`)
  await expect(row.nth(6)).toHaveText('—')
})

test('己：没有画像的企业也能记录说明（OQ-361 修了以后）：后端返回成功，列表是已说明，所在地还是“—”', async ({ page }) => {
  await openAs(page, 'op_operator')
  await tab(page, 'mis').click()
  await expect(rowOf(pane(page, 'mis'), F.name).locator('td').nth(0)).toHaveText(`${F.name}—`)
  await rowOf(pane(page, 'mis'), F.name).getByRole('button', { name: '记录说明' }).click()
  const dlg = dialog(page, '记录企业的说明')
  await dlg.locator('textarea').fill(`${PREFIX}联调：没有画像的企业记录说明`)
  /* 后端要是还返回 5001，这里等不到“已记录”，用例最后还会因为那个失败的请求不通过 */
  await dlg.getByRole('button', { name: '保存' }).click()
  await expect(message(page, '已记录')).toBeVisible()
  await expect(dlg).toBeHidden()

  const after = (await checks(page)).find((c) => c.enterpriseId === F.id)!
  expect(after.status).toBe('EXPLAINED')
  expect(after.note).toBe(`${PREFIX}联调：没有画像的企业记录说明`)
  expect(after.cityName).toBeUndefined()
  const row = rowOf(pane(page, 'mis'), F.name).locator('td')
  await expect(row.nth(0)).toHaveText(`${F.name}—`)
  await expect(row.nth(5)).toContainText('已说明')
  await expect(row.nth(6)).toHaveText('—')
})

test('按大类统计：没有接口，两张表都只有说明', async ({ page }) => {
  await openAs(page, 'op_operator')
  await tab(page, 'stat').click()
  await expect(pane(page, 'stat').locator('[data-role=category-stats] tbody tr')).toHaveCount(1)
  await expect(pane(page, 'stat').locator('[data-role=category-stats] tbody')).toContainText('接口还没有')
  await expect(rowsOf(pane(page, 'stat'))).toHaveCount(0)
})

test('规模档：现行的四档和后端一致；提交调整（30 天以后生效）以后待复核，自己撤回，现行值不变', async ({ page }) => {
  await openAs(page, 'op_operator')
  await openBand(page)
  const before = await bandObject(page)
  expect(before.value).toBe('[500,2000,10000]')
  await expect(band(page).locator('.band-row .box b')).toHaveText(BANDS_NOW)
  await expect(band(page).locator('.row.between .small.muted')).toHaveText(before.versionNo ? /^版本 / : '初始值，还没有调整过')
  await expect(band(page).locator('.band-row .box em').first()).toHaveText('申报企业 — 家')

  const eff = await submitBandChange(page, `${PREFIX}联调：提交以后马上撤回，不生效`)
  const flight = (await bandObject(page)).inFlight
  expect(flight?.status).toBe('IN_REVIEW')
  expect(flight?.afterValue).toBe('[300,1000,5000]')
  await expect(pending(page)).toHaveText(`待复核的调整：${BANDS_NEXT}，${eff} 生效（提交人 虚构用户31）。 撤回`)
  await expect(band(page).getByRole('button', { name: '调整档位' })).toBeDisabled()

  await pending(page).locator('a', { hasText: '撤回' }).click()
  await expect(message(page, '已撤回档位调整')).toBeVisible()
  await expect(pending(page)).toHaveCount(0)
  const after = await bandObject(page)
  expect(after.inFlight).toBeUndefined()
  expect(after.value).toBe('[500,2000,10000]')
  expect(after.versionNo).toBe(before.versionNo)
  await expect(band(page).getByRole('button', { name: '调整档位' })).toBeEnabled()
})

test('规模档：运营提交、超管复核通过以后待生效；生效前撤销只是申请，申请人自己不能复核，另一个账号驳回以后回到待生效，再申请、另一个账号复核通过才算撤销；现行值始终不变', async ({ page, browser }) => {
  test.setTimeout(120_000)
  await openAs(page, 'op_operator')
  await openBand(page)
  const eff = await submitBandChange(page, `${PREFIX}联调：复核以后申请撤销，另一人复核通过撤销，不生效`)
  /* 提交人自己只有“撤回” */
  await expect(pending(page).locator('a')).toHaveText(['撤回'])
  const changeId = (await bandObject(page)).inFlight!.changeId
  const who = '提交人 虚构用户31，复核人 虚构用户36'
  const reopenBand = async (p: Page): Promise<void> => {
    await p.reload()
    await expect(p.locator('.stp-page-head h1')).toHaveText('非钢材下游准入与申报核对')
    await openBand(p)
  }

  const context = await browser.newContext({ baseURL: new URL(page.url()).origin })
  const other = await context.newPage()
  try {
    await openAs(other, 'op_super')
    await openBand(other)
    await expect(pending(other)).toHaveText(`待复核的调整：${BANDS_NEXT}，${eff} 生效（提交人 虚构用户31）。 复核通过 驳回`)
    await pending(other).locator('a', { hasText: '复核通过' }).click()
    const approve = dialog(other, '复核通过')
    await expect(info(approve, '改成')).toHaveText(BANDS_NEXT)
    await expect(info(approve, '生效')).toHaveText(`${eff} 生效`)
    await approve.getByRole('button', { name: '复核通过' }).click()
    await expect(message(other, '复核通过，新档位将按生效日期启用')).toBeVisible()
    await expect(pending(other)).toHaveText(`待生效的调整：${BANDS_NEXT}，${eff} 生效（${who}）。 申请撤销`)
    const approved = await bandObject(other)
    expect(approved.inFlight?.status).toBe('PENDING_EFFECTIVE')
    expect(approved.value, '复核通过了也还没有生效').toBe('[500,2000,10000]')
    await expect(band(other).locator('.band-row .box b')).toHaveText(BANDS_NOW)

    /* 超管申请撤销：只是申请，变更还在途 */
    await pending(other).locator('a', { hasText: '申请撤销' }).click()
    const request = dialog(other, '申请生效前撤销')
    await expect(request.locator('.el-dialog__body .tip-box')).toHaveText('另一人复核通过才算撤销，复核以前仍按原定时间生效。撤销以后这条变更作废，现行的取值不变。')
    await expect(request.getByRole('button', { name: '申请撤销' })).toBeDisabled()
    await request.locator('textarea').fill(`${PREFIX}联调：第一次申请撤销，等运营驳回`)
    await request.getByRole('button', { name: '申请撤销' }).click()
    await expect(message(other, '已申请撤销，等另一人复核；复核以前仍按原定时间生效')).toBeVisible()
    await expect(pending(other)).toHaveText(`撤销待复核的调整：${BANDS_NEXT}，${eff} 生效（${who}）。虚构用户36 已申请撤销，等另一人复核；复核以前仍按原定时间生效。`)
    await expect(pending(other).locator('a'), '申请人自己没有复核撤销的操作').toHaveCount(0)
    await expect(band(other).getByRole('button', { name: '调整档位' })).toBeDisabled()
    const applied = await bandObject(other)
    expect(applied.inFlight?.status, '申请了撤销，变更还在途').toBe('CANCEL_REVIEW')
    expect(applied.value).toBe('[500,2000,10000]')
    const mine = await bandChange(other, changeId)
    expect([mine.status, mine.cancelStatus, mine.cancelApplicantName, mine.canReviewCancel, mine.canCancel]).toEqual(['CANCEL_REVIEW', 'APPLIED', '虚构用户36', false, false])
    /* 页面上不给入口；申请人绕过页面直接调接口，后端也拒绝（1530） */
    const self = await other.request.post(`/api/biz/param-changes/${changeId}/cancel/approve`, { data: {} })
    expect([self.status(), (await body<null>(self)).code], '申请撤销的人复核自己的撤销申请').toEqual([403, 1530])
    expect((await bandObject(other)).inFlight?.status).toBe('CANCEL_REVIEW')

    /* 运营（不是申请人）看到“复核通过撤销”“驳回撤销”；先驳回：回到待生效，生效时间不变 */
    await reopenBand(page)
    await expect(pending(page)).toHaveText(`撤销待复核的调整：${BANDS_NEXT}，${eff} 生效（${who}）。虚构用户36 已申请撤销，等另一人复核；复核以前仍按原定时间生效。 复核通过撤销 驳回撤销`)
    expect((await bandChange(page, changeId)).canReviewCancel).toBe(true)
    await expect(band(page).getByRole('button', { name: '调整档位' })).toBeDisabled()
    await pending(page).locator('a', { hasText: '驳回撤销' }).click()
    const reject = dialog(page, '驳回撤销')
    await expect(info(reject, '申请撤销')).toHaveText(/^虚构用户36 · \d{4}-\d\d-\d\d \d\d:\d\d$/)
    await expect(info(reject, '撤销原因')).toHaveText(`${PREFIX}联调：第一次申请撤销，等运营驳回`)
    await expect(reject.getByRole('button', { name: '驳回撤销' })).toBeDisabled()
    await reject.locator('textarea').fill(`${PREFIX}联调：驳回撤销，回到待生效`)
    await reject.getByRole('button', { name: '驳回撤销' }).click()
    await expect(message(page, '已驳回撤销，变更仍按原定时间生效')).toBeVisible()
    await expect(pending(page)).toHaveText(`待生效的调整：${BANDS_NEXT}，${eff} 生效（${who}）。撤销申请已被 虚构用户31 驳回，仍按原定时间生效。 申请撤销`)
    const back = await bandChange(page, changeId)
    expect([back.status, back.cancelStatus, back.cancelReviewerName, back.canCancel]).toEqual(['PENDING_EFFECTIVE', 'REJECTED', '虚构用户31', true])
    expect((await bandObject(page)).inFlight?.status, '驳回以后还在途').toBe('PENDING_EFFECTIVE')
    await expect(band(page).getByRole('button', { name: '调整档位' })).toBeDisabled()

    /* 运营再申请（申请人不限原来那个人），这一次由超管复核通过：变更这才算撤销 */
    await pending(page).locator('a', { hasText: '申请撤销' }).click()
    const again = dialog(page, '申请生效前撤销')
    await expect(info(again, '上次申请撤销')).toHaveText(`虚构用户36 申请，虚构用户31 驳回：${PREFIX}联调：驳回撤销，回到待生效`)
    await again.locator('textarea').fill(`${PREFIX}联调：再申请撤销，不让它生效`)
    await again.getByRole('button', { name: '申请撤销' }).click()
    await expect(message(page, '已申请撤销，等另一人复核；复核以前仍按原定时间生效')).toBeVisible()
    await expect(pending(page)).toHaveText(`撤销待复核的调整：${BANDS_NEXT}，${eff} 生效（${who}）。虚构用户31 已申请撤销，等另一人复核；复核以前仍按原定时间生效。`)
    await expect(pending(page).locator('a')).toHaveCount(0)

    await reopenBand(other)
    await expect(pending(other).locator('a')).toHaveText(['复核通过撤销', '驳回撤销'])
    await pending(other).locator('a', { hasText: '复核通过撤销' }).click()
    const pass = dialog(other, '复核通过撤销')
    await expect(info(pass, '撤销原因')).toHaveText(`${PREFIX}联调：再申请撤销，不让它生效`)
    await pass.getByRole('button', { name: '复核通过撤销' }).click()
    await expect(message(other, '已复核通过撤销，现行的取值不变')).toBeVisible()
    await expect(pending(other)).toHaveCount(0)
    const after = await bandObject(other)
    expect(after.inFlight).toBeUndefined()
    expect(after.value).toBe('[500,2000,10000]')
    expect(after.versionNo, '没有生效过，版本号没有变').toBe(0)
    const done = await bandChange(other, changeId)
    expect([done.status, done.cancelStatus, done.cancelReviewerName, done.withdrawnByName, done.withdrawReason]).toEqual(['WITHDRAWN', 'APPROVED', '虚构用户36', '虚构用户31', `${PREFIX}联调：再申请撤销，不让它生效`])
    await expect(band(other).locator('[data-role=band-history] tbody')).toHaveText('还没有调整过，用的是初始值')
    await expect(band(other).getByRole('button', { name: '调整档位' })).toBeEnabled()

    /* 这条线提交过的规模档变更后端里一条在途的都没有（留下在途的变更会挡住别的线提交） */
    const left = (await bandChanges(other)).filter((c) => c.reason.startsWith(PREFIX) && IN_FLIGHT.includes(c.status))
    expect(left.map((c) => `${c.changeId} ${c.status}`), '这条线留在后端的在途变更').toEqual([])
  } finally {
    await context.close()
  }
})

test('主数据管理员只能看：没有审核、提醒、调整这些操作', async ({ page }) => {
  await openAs(page, 'op_master')
  await expect(rowOf(pane(page, 'app'), B.name).locator('td').nth(7)).toHaveText('查看')
  await tab(page, 'mis').click()
  await expect(rowOf(pane(page, 'mis'), D.name).locator('td').nth(6)).toHaveText('—')
  await openBand(page)
  await expect(band(page).getByRole('button', { name: '调整档位' })).toBeDisabled()
})

test('财务没有这个页面的权限：直接输地址是无权限页', async ({ page }) => {
  await login(page, 'op_finance')
  await expectPath(page, '/403')
})
