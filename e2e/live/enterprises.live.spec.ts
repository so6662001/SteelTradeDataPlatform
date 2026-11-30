/* PG-O02 企业管理（基础部分）：对着真实接口跑（联调）。前端不开 mock、用后端会话，接口转给一个已经起好的 sdp-biz-api。
 *
 * 怎么跑（先自己把 sdp-biz-api 起好，办法见 e2e/README.md“对着真实接口跑”）：
 *   e2e/live/enterprises.live.sh seed
 *   E2E_LIVE=http://127.0.0.1:19096 pnpm exec playwright test --project=live enterprises
 *   e2e/live/enterprises.live.sh clean
 * 后端没有“新建一家企业”的接口，所以用到的四家测试企业是预置脚本直接写进业务库的（enterprises.live.seed.sql）：
 * 名称以 E2E-T-M1-19- 开头，企业标识 9596001 至 9596004（R 线专用段）。用例会改它们的状态、配额、关联关系和准入申请，
 * 所以每跑一次之前都要重新 seed，跑完 clean。别的企业（种子企业、造数企业）只读，不改。
 *
 * 清不掉的：审计库里每次登录、每次变更各一条（审计只能追加）。
 * 没有走的：“暂停板块服务”（后端的开关默认关着，页面上按钮不可点，这里只看不可点和原因）；“办理退出”（要企业自己先申请退出、
 * 冷静期结束）；准入“审核通过”（要企业认证通过并确认了协议，替身里没有这家企业）。这三样在组件测试和 mock 的端到端用例里走过。 */
import { test as base, type APIResponse, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('admin', 'enterprises')
const PREFIX = 'E2E-T-M1-19-'
const A = { id: '9596001', name: `${PREFIX}甲钢贸有限公司` }
const B = { id: '9596002', name: `${PREFIX}乙钢贸有限公司` }
const MILL = { id: '9596003', name: `${PREFIX}丙钢铁有限公司` }
const APPLICANT = { id: '9596004', name: `${PREFIX}丁商贸有限公司` }
const RUN = Date.now().toString(36)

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
interface EnterpriseDto {
  enterpriseId: string
  name: string
  sectorStatus: string
  source?: string
  joinedAt: string
  creditCodeMasked?: string
  certifiedAt?: string
}
interface OpsDto {
  status: { sectorStatus: string; statusVersion: number; pausedBy?: string; availableActions: string[]; operatorPauseEnabled: boolean }
  quota: { ratePerMinute: number; batchMaxRows: number; rateCustomized: boolean; batchCustomized: boolean; defaultRatePerMinute: number }
  affiliation?: { memberId: string; buyerId: string; buyerName: string; status: string; basis: string }
}
interface BuyerDto {
  buyerId: string
  name: string
  buyerType: string
  enterpriseCount: number
  members?: { enterpriseId: string; name: string; role: string; status: string }[]
}
interface AdmissionDto {
  applicationId: string
  enterpriseName: string
  status: string
  reviewNote?: string
  conclusion?: string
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
const ops = (page: Page, id: string): Promise<OpsDto> => api<OpsDto>(page, `/api/biz/admin/enterprises/${id}/ops`)

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function login(page: Page, account: string): Promise<void> {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
}
async function openAs(page: Page, account: string): Promise<void> {
  await login(page, account)
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('企业管理')
  await expect(rowsOf(pane(page, 'dn')).first()).toBeVisible({ timeout: 30_000 })
}

const tab = (page: Page, name: 'dn' | 'up' | 'audit'): Locator => page.locator(`#tab-${name}`)
const pane = (page: Page, name: 'dn' | 'up' | 'audit'): Locator => page.locator(`#pane-${name}`)
const rowsOf = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const enterpriseRow = (page: Page, name: string): Locator => rowsOf(pane(page, 'dn')).filter({ has: page.locator(`.ent-name b:text-is("${name}")`) })
const buyerRow = (page: Page, name: string): Locator => rowsOf(pane(page, 'up')).filter({ has: page.locator(`.ent-name b:text-is("${name}")`) })
const drawer = (page: Page): Locator => page.locator('.el-drawer')
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const secTitle = (page: Page, title: string): Locator => drawer(page).locator('.sec-title').filter({ has: page.locator(`span:text-is("${title}")`) })
const afterSec = (page: Page, title: string, n = 1): Locator => secTitle(page, title).locator(`xpath=following-sibling::*[${n}]`)
const statusTag = (page: Page): Locator => drawer(page).locator('.el-drawer__body .row').first().locator('.el-tag').first()
const message = (page: Page, text: string): Locator => page.locator('.el-message', { hasText: text })
const field = (root: Locator, label: string): Locator => root.locator('.el-descriptions__label', { hasText: new RegExp(`^${label}$`) }).locator('xpath=following-sibling::td[1]')

/** 在下游企业列表里只留下这次联调的企业 */
async function searchMine(page: Page): Promise<void> {
  await pane(page, 'dn').getByPlaceholder('企业名称 / 企业编号').fill(PREFIX)
  await expect(rowsOf(pane(page, 'dn'))).toHaveCount(2)
}
async function openDrawer(page: Page, name: string): Promise<void> {
  await enterpriseRow(page, name).locator('.ent-name a').click()
  await expect(drawer(page).locator('.el-drawer__header')).toContainText(name)
  await expect(secTitle(page, '状态管理')).toBeVisible()
}
const closeDrawer = async (page: Page): Promise<void> => {
  await drawer(page).locator('.el-drawer__close-btn').click()
  await expect(drawer(page)).toBeHidden()
}

test.describe.configure({ mode: 'serial' })

test('预置数据在：没有的话先执行 e2e/live/enterprises.live.sh seed', async ({ page }) => {
  await openAs(page, 'op_operator')
  const mine = (await api<{ items: EnterpriseDto[] }>(page, `/api/biz/admin/enterprises?keyword=${encodeURIComponent(PREFIX)}&pageSize=10`)).items
  expect(mine.map((e) => `${e.enterpriseId} ${e.sectorStatus}`).sort(), '甲是正常、乙是运营暂停的（跑过一次以后要重新 seed）').toEqual([`${A.id} NORMAL`, `${B.id} PAUSED`])
  expect((await ops(page, A.id)).affiliation, '甲还没有登记关联关系').toBeUndefined()
  expect((await api<AdmissionDto>(page, `/api/biz/admin/admissions/${APPLICANT.id}`)).status).toBe('PENDING')
})

test('下游企业列表和后端一致：前 10 家逐行对；按名称筛出这次联调的两家', async ({ page }) => {
  await openAs(page, 'op_operator')
  const first = (await api<{ items: EnterpriseDto[] }>(page, '/api/biz/admin/enterprises?pageSize=10')).items
  await expect(rowsOf(pane(page, 'dn'))).toHaveCount(first.length)
  await expect(rowsOf(pane(page, 'dn')).locator('.ent-name b')).toHaveText(first.map((e) => e.name))
  await expect(rowsOf(pane(page, 'dn')).locator('.ent-name span')).toHaveText(first.map((e) => new RegExp(`^${e.enterpriseId}`)))

  await searchMine(page)
  /* 第 4 列板块状态、第 10 列入驻时间与来源 */
  await expect(enterpriseRow(page, A.name).locator('td').nth(3)).toHaveText('正常')
  await expect(enterpriseRow(page, B.name).locator('td').nth(3)).toHaveText('暂停')
  await expect(enterpriseRow(page, A.name).locator('td').nth(9)).toContainText('2026-10-01')
  await expect(enterpriseRow(page, A.name).locator('td').nth(9)).toContainText('自主注册')
  await expect(enterpriseRow(page, B.name).locator('td').nth(9)).toContainText('厂家带动')
  /* 按板块状态筛：只剩乙 */
  await pane(page, 'dn').locator('.filter-bar .el-select').filter({ has: page.locator('input[placeholder="板块状态"], .el-select__placeholder:text-is("板块状态")') }).click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item', { hasText: /^暂停$/ }).click()
  await expect(rowsOf(pane(page, 'dn')).locator('.ent-name b')).toHaveText([B.name])
})

test('企业详情和后端一致；开关关着时“暂停板块服务”不可点并写明原因；没有任何销量、库存、价格', async ({ page }) => {
  await openAs(page, 'op_operator')
  await searchMine(page)
  await openDrawer(page, A.name)
  const detail = await api<EnterpriseDto>(page, `/api/biz/admin/enterprises/${A.id}`)
  const info = afterSec(page, '认证信息')
  await expect(field(info, '企业编号')).toHaveText(A.id)
  await expect(field(info, '统一社会信用代码')).toHaveText(detail.creditCodeMasked!)
  await expect(field(info, '企业认证')).toHaveText('已认证（货袋子平台，2026-09-15）')
  await expect(field(info, '身份类型')).toHaveText('下游（贸易企业）')
  await expect(field(info, '入驻时间')).toHaveText('2026-10-01')
  await expect(field(info, '入驻来源')).toHaveText('自主注册')
  await expect(statusTag(page)).toHaveText('板块状态：正常')
  await expect(secTitle(page, '接入进度')).toContainText('已完成 0 / 8 步')

  const panel = await ops(page, A.id)
  expect(panel.status.operatorPauseEnabled, '后端的运营暂停开关默认关着').toBe(false)
  const buttons = afterSec(page, '状态管理')
  await expect(buttons.getByRole('button', { name: '暂停板块服务' })).toBeDisabled()
  await expect(buttons.getByRole('button', { name: '恢复为正常' })).toBeDisabled()
  await expect(buttons.getByRole('button', { name: '办理退出' })).toBeDisabled()
  await expect(drawer(page)).toContainText('运营暂停板块服务还没有启用')
  await expect(afterSec(page, '接入应用与密钥状态', 2)).toContainText(`限流配额：${panel.quota.ratePerMinute.toLocaleString('en-US')} 次/分钟，单批最多 ${panel.quota.batchMaxRows.toLocaleString('en-US')} 行`)
  await expect(drawer(page)).not.toContainText(/销量|库存量|单价|金额：/)
})

test('调整限流配额：保存以后后端的配额变了，抽屉里跟着变', async ({ page }) => {
  await openAs(page, 'op_operator')
  await searchMine(page)
  await openDrawer(page, A.name)
  const before = await ops(page, A.id)
  await drawer(page).getByRole('button', { name: '调整限流配额' }).click()
  const dlg = dialog(page, '调整限流配额')
  await expect(dlg).toContainText(`次/分钟，默认 ${before.quota.defaultRatePerMinute.toLocaleString('en-US')}`)
  const [rate, batch] = [dlg.locator('.el-input-number input').nth(0), dlg.locator('.el-input-number input').nth(1)]
  await expect(rate).toHaveValue(String(before.quota.ratePerMinute))
  await rate.fill('2400')
  await rate.blur()
  await batch.fill('2000')
  await batch.blur()
  await dlg.getByPlaceholder('如：历史数据集中补传').fill(`联调 ${RUN}：历史数据集中补传`)
  await dlg.getByRole('button', { name: '保存' }).click()
  await expect(message(page, '限流配额已调整，立即生效并留痕')).toBeVisible()
  await expect(dlg).toBeHidden()

  const after = await ops(page, A.id)
  expect([after.quota.ratePerMinute, after.quota.batchMaxRows, after.quota.rateCustomized, after.quota.batchCustomized]).toEqual([2400, 2000, true, true])
  await expect(afterSec(page, '接入应用与密钥状态', 2)).toContainText('限流配额：2,400 次/分钟，单批最多 2,000 行')
})

test('恢复为正常：写了依据才提交；后端的状态、状态变更记录、列表都变了', async ({ page }) => {
  await openAs(page, 'op_operator')
  await searchMine(page)
  await openDrawer(page, B.name)
  await expect(statusTag(page)).toHaveText('板块状态：暂停')
  await expect(afterSec(page, '状态管理', 2)).toContainText('运营：暂停（依据：联调预置：运营暂停）')

  await afterSec(page, '状态管理').getByRole('button', { name: '恢复为正常' }).click()
  const op = dialog(page, '状态变更')
  await expect(op.locator('.el-dialog__footer')).toContainText('请填写：依据')
  const basis = `联调 ${RUN}：核查完毕`
  await op.locator('textarea').fill(basis)
  await op.getByRole('button', { name: '确认' }).click()
  await expect(message(page, '状态已变更为“正常”，已留痕')).toBeVisible()
  await expect(op).toBeHidden()
  await expect(statusTag(page)).toHaveText('板块状态：正常')
  await expect(afterSec(page, '状态管理', 2)).toContainText(`运营：恢复为正常（依据：${basis}）`)

  const panel = await ops(page, B.id)
  expect([panel.status.sectorStatus, panel.status.statusVersion, panel.status.availableActions]).toEqual(['NORMAL', 4, []])
  const changes = (await api<{ items: { transition: string; reason?: string; actor: string }[] }>(page, `/api/biz/admin/enterprises/${B.id}/status-changes`)).items
  expect(changes[0]).toMatchObject({ transition: 'RESUME', actor: 'OPERATOR', reason: basis })
  await closeDrawer(page)
  await expect(enterpriseRow(page, B.name).locator('td').nth(3)).toHaveText('正常')
})

test('关联关系：运营登记以后待复核，自己不能复核；另一人复核通过才生效，两个列表跟着变；解除要写依据', async ({ page, browser }) => {
  await openAs(page, 'op_operator')
  await searchMine(page)
  await openDrawer(page, A.name)
  await drawer(page).getByRole('button', { name: '登记关联关系' }).click()
  const reg = dialog(page, '登记关联关系')
  await reg.getByPlaceholder('集团（厂家）本部企业的全称，与营业执照一致').fill(MILL.name)
  await reg.locator('.el-select').click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: '同一实际控制人' }).click()
  await reg.getByRole('button', { name: '登记' }).click()
  await expect(message(page, '关联关系已登记，等待另一人复核')).toBeVisible()
  const rel = afterSec(page, '关联企业维护')
  await expect(rowsOf(rel).locator('td').first()).toHaveText(MILL.name)
  await expect(rel).toContainText('待复核')
  await expect(rel.getByRole('button', { name: '复核' })).toBeDisabled()
  const pending = await ops(page, A.id)
  expect(pending.affiliation).toMatchObject({ buyerId: MILL.id, status: 'PENDING_REVIEW', basis: 'SAME_CONTROLLER' })
  /* 待复核的不算归并 */
  expect((await api<BuyerDto>(page, `/api/biz/admin/buyers/${MILL.id}`)).enterpriseCount).toBe(1)

  /* 另一个人（超级管理员）复核 */
  const other = await browser.newContext()
  const second = await other.newPage()
  await openAs(second, 'op_super')
  await searchMine(second)
  await openDrawer(second, A.name)
  await afterSec(second, '关联企业维护').getByRole('button', { name: '通过', exact: true }).click()
  await second.locator('.el-message-box').getByRole('button', { name: /确认|确定|通过/ }).click()
  await expect(message(second, '复核通过，关联关系已生效')).toBeVisible()
  expect((await ops(second, A.id)).affiliation).toMatchObject({ status: 'ACTIVE' })
  const buyer = await api<BuyerDto>(second, `/api/biz/admin/buyers/${MILL.id}`)
  expect([buyer.buyerType, buyer.enterpriseCount]).toEqual(['GROUP', 2])
  expect(buyer.members!.map((m) => `${m.name} ${m.role} ${m.status}`)).toEqual([`${MILL.name} PRINCIPAL ACTIVE`, `${A.name} AFFILIATED_TRADER ACTIVE`])
  await closeDrawer(second)
  /* 第 9 列关联集团 */
  await expect(enterpriseRow(second, A.name).locator('td').nth(8)).toContainText(MILL.name)

  /* 上游企业页签：归并的企业数、详情里的成员 */
  await tab(second, 'up').click()
  await expect(buyerRow(second, MILL.name).locator('td').nth(2)).toHaveText('2 家')
  await expect(buyerRow(second, MILL.name).locator('.ent-name span')).toHaveText(`${MILL.id} · 关联集团`)
  await buyerRow(second, MILL.name).locator('.ent-name a').click()
  const dlg = dialog(second, MILL.name)
  await expect(rowsOf(dlg).locator('td:first-child')).toHaveText([MILL.name, A.name])

  /* 解除：在购买主体详情里，要写依据 */
  await rowsOf(dlg).nth(1).getByText('解除', { exact: true }).click()
  const remove = dialog(second, '解除关联关系')
  await expect(remove.getByRole('button', { name: '解除' })).toBeDisabled()
  await remove.locator('textarea').fill(`联调 ${RUN}：股权已转让`)
  await remove.getByRole('button', { name: '解除' }).click()
  await expect(message(second, '已解除关联关系，变更已留痕')).toBeVisible()
  expect((await ops(second, A.id)).affiliation).toBeUndefined()
  const back = await api<BuyerDto>(second, `/api/biz/admin/buyers/${MILL.id}`)
  expect([back.buyerType, back.enterpriseCount]).toEqual(['SINGLE', 1])
  await other.close()
})

test('待审核和后端一致；企业认证没有通过的申请不能通过并写明原因；驳回以后后端是“退回补充”，带着审核意见', async ({ page }) => {
  await openAs(page, 'op_operator')
  const pendingBefore = (await api<{ items: AdmissionDto[] }>(page, '/api/biz/admin/admissions?status=PENDING&pageSize=100')).items
  await expect(page.locator('.stp-page-head .actions button').last()).toHaveText(`待审核（${pendingBefore.length}）`)
  await tab(page, 'audit').click()
  const audit = pane(page, 'audit')
  await expect(rowsOf(audit)).toHaveCount(pendingBefore.length)
  const row = rowsOf(audit).filter({ hasText: APPLICANT.name })
  await expect(row.locator('td').nth(3)).toHaveText('申请开通数据板块；主营建筑钢材；另申报管材')
  await expect(row.locator('td').nth(4)).toHaveText('自主注册')
  await expect(row.locator('td').nth(5)).toHaveText('2026-11-28 09:30')

  await row.getByRole('button', { name: '审核' }).click()
  const dlg = dialog(page, `准入审核 · ${APPLICANT.name}`)
  await expect(dlg.locator('.tip-box.orange')).toContainText('现在不能通过')
  await expect(dlg.locator('.tip-box.orange')).toContainText('没有确认现行的《数据授权协议》')
  for (const box of await dlg.locator('.el-checkbox').all()) await box.click()
  await expect(dlg.getByRole('button', { name: '审核通过' })).toBeDisabled()
  const note = `联调 ${RUN}：请补充企业认证`
  await dlg.getByPlaceholder('通过可不填；驳回须填写原因，将通知企业').fill(note)
  await dlg.getByRole('button', { name: '驳回' }).click()
  await expect(message(page, `已驳回并通知企业：${APPLICANT.name}`)).toBeVisible()
  await expect(audit).not.toContainText(APPLICANT.name)
  await expect(page.locator('.stp-page-head .actions button').last()).toHaveText(`待审核（${pendingBefore.length - 1}）`)

  const after = await api<AdmissionDto>(page, `/api/biz/admin/admissions/${APPLICANT.id}`)
  expect(after).toMatchObject({ status: 'RETURNED', conclusion: 'RETURN', reviewNote: note })
})

test('没有这个页面权限的角色：进不来；直接调写接口，后端拒绝（403，1102）', async ({ page }) => {
  await login(page, 'op_master')
  await expectPath(page, '/403')
  const res = await page.request.post(`/api/biz/admin/enterprises/${A.id}/ingest-quota`, { data: { ratePerMinute: 600, batchMaxRows: 1000, reason: '不该成功' } })
  expect(res.status()).toBe(403)
  expect((await body<unknown>(res)).code).toBe(1102)
  const read = await page.request.get(`/api/biz/admin/enterprises/${A.id}/ops`)
  expect(read.status(), '读这家企业的状态管理面板也不行').toBe(403)
})
