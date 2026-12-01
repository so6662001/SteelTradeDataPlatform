/* PG-O03 厂家资格审核：对着真实接口跑（联调）。前端不开 mock、用后端会话，接口转给一个已经起好的 sdp-biz-api。
 *
 * 怎么跑（先自己把 sdp-biz-api 起好，办法见 e2e/README.md“对着真实接口跑”；到期生效的几个定时任务都关掉）：
 *   e2e/live/qualification-review.live.sh seed
 *   E2E_LIVE=http://127.0.0.1:19088 pnpm exec playwright test --project=live qualification-review
 *   e2e/live/qualification-review.live.sh clean
 * 资格申请要企业管理员自己提交，登录替身里没有联调专用的企业，所以用到的三家企业的申请和资格是预置脚本直接写进业务库的
 * （qualification-review.live.seed.sql）：名称以 E2E-T-M1-17- 开头，企业标识 9675001 至 9675003（7E 线专用段）。
 * 用例会改它们的状态，所以每跑一次之前都要重新 seed，跑完 clean。种子企业（9200001 等五家）的申请和资格只读，不改。
 * 用例还会在“材料清单配置”里增加一项名称以 E2E-T-M1-17- 开头的材料，增加以后马上停用（后端没有删除的接口），clean 时删掉。
 *
 * 清不掉的：审计库里每次登录、每次查看详情和证明材料、每次变更各一条（审计只能追加）。
 * 没有走的：复核“通过，资格生效”。资格生效时后端要核对企业认证，还会给这家企业建档案、建购买主体、发名录的匿名编号
 *（购买主体的标识是后端发的号，不在 7E 线的号段里），在共用的测试库里收拾不干净，所以联调时不接企业认证：
 * 这里看“复核通过”一路过了后端别的检查、到核对企业认证这一步被拒绝（5660，503）、页面照实提示、状态不变。
 * 资格生效在组件测试和 mock 的端到端用例里走过，后端自己的接口测试里也有。
 * 证明材料：后端要对象存储里有这份文件才给下载地址。起应用时把对象存储换成替身、指到一个自己的目录
 *（java -Dsdp.ports.object-storage.provider=stub -Dsdp.ports.object-storage.stub.directory=<目录>；
 * 只指目录、不把 provider 设成 stub 不够，要不到下载地址），先用 qualification-review.live.sh objects <目录>
 * 往里放 12 份占位文件。“板块状态变更事件补发”也要关（-Dsdp.enterprise.status-event.redispatch-interval=0）。
 * 替身给的下载地址浏览器打不开，这里只看“查看”向后端要到了下载地址。 */
import { test as base, type APIResponse, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('admin', 'qualification-review')
const PREFIX = 'E2E-T-M1-17-'
const A = { id: '9675001', application: '9675111', name: `${PREFIX}甲五金制造有限公司`, no: 'QA-20261130-675111' }
const B = { id: '9675002', application: '9675112', name: `${PREFIX}乙五金制造有限公司` }
const C = { id: '9675003', qualification: '9675103', name: `${PREFIX}丙钢管有限公司` }
/* 种子账号的姓名（deploy/seed-accounts.txt）：op_operator 是 9100031，op_super 是 9100036 */
const OPERATOR = '虚构用户31'
const SUPER = '虚构用户36'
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
interface ApplicationDto {
  applicationId: string
  applicationNo: string
  enterpriseName: string
  type: string
  status: string
  firstReviewerName?: string
  secondReviewerName?: string
  categories: { categoryCode: string; name: string; decision?: string }[]
  materials: { materialId: string; fileName: string; verdict?: string }[]
}
interface ApplicationItemDto {
  application: ApplicationDto
  hints: string[]
}
interface ApplicationDetailDto {
  application: ApplicationDto
}
interface QualificationDto {
  qualificationId: string
  enterpriseName: string
  status: string
  validTo?: string
  remainingDays?: number
  revokeProposal?: { proposedByName: string }
}
interface QualificationItemDto {
  qualification: QualificationDto
  openRenewalId?: string
}
interface OverviewDto {
  pendingFirst: number
  pendingSecond: number
  expiringSoon: number
  expiringWindowDays: number
  renewalInProgress: number
  grantedSteelOnly: number
  grantedNonSteelOnly: number
  grantedBoth: number
  recentDays: number
}
interface StatsDto {
  days: number
  categories: { name: string; applied: number; passed: number; rejected: number; inReview: number; qualifiedMills: number }[]
}
interface MaterialItemDto {
  itemId: string
  name: string
  enabled: boolean
  requirement: string
  groupName?: string
}
interface RecordDto {
  enterpriseName: string
  step: string
  result?: string
  basis?: string
  operatorName?: string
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
const applicationOf = async (page: Page, id: string): Promise<ApplicationDto> => (await api<ApplicationDetailDto>(page, `/api/biz/admin/qualification-applications/${id}`)).application
const qualificationOf = async (page: Page, id: string): Promise<QualificationDto> => (await api<{ qualification: QualificationDto }>(page, `/api/biz/admin/qualifications/${id}`)).qualification

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function openAs(page: Page, account: string): Promise<void> {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('厂家资格审核')
  await expect(rowsOf(pane(page, 'queue')).first()).toBeVisible({ timeout: 30_000 })
}

type TabName = 'queue' | 'exp' | 'stat' | 'cfg'
const tab = (page: Page, name: TabName): Locator => page.locator(`#tab-${name}`)
const pane = (page: Page, name: TabName): Locator => page.locator(`#pane-${name}`)
const stat = (page: Page, n: number): Locator => page.locator('.grid.c5 > .stat').nth(n)
const rowsOf = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const rowOf = (root: Locator, name: string): Locator => rowsOf(root).filter({ has: root.page().locator(`td b:text-is("${name}")`) })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const message = (page: Page, text: string): Locator => page.locator('.el-message', { hasText: text })
const records = (page: Page): Locator => page.locator('[data-role=records]')
const radio = (root: Locator, label: string): Locator => root.locator('.el-radio-button, .el-radio').filter({ hasText: new RegExp(`^${label}$`) })

/** 在资格申请列表里只留下这次联调的企业 */
async function searchMine(page: Page): Promise<void> {
  await pane(page, 'queue').getByPlaceholder('企业名称').fill(PREFIX)
  await expect.poll(async () => (await rowsOf(pane(page, 'queue')).locator('td b').allTextContents()).every((n) => n.startsWith(PREFIX))).toBe(true)
  await expect(rowOf(pane(page, 'queue'), A.name).first()).toBeVisible()
}
async function openApplication(page: Page, name: string, title: string): Promise<Locator> {
  await rowOf(pane(page, 'queue'), name).first().locator('td').last().getByRole('button').click()
  const dlg = dialog(page, `${title} · ${name}`)
  await expect(dlg.locator('.sec-title').first()).toBeVisible()
  return dlg
}
async function scope(page: Page, label: string): Promise<void> {
  await radio(pane(page, 'exp').locator('[data-role=scope]'), label).click()
}

test.describe.configure({ mode: 'serial' })

test('预置数据在：没有的话先执行 e2e/live/qualification-review.live.sh seed', async ({ page }) => {
  await openAs(page, 'op_operator')
  expect((await applicationOf(page, A.application)).status, '甲的申请待初审（跑过一次以后要重新 seed）').toBe('PENDING_FIRST')
  expect((await applicationOf(page, B.application)).status, '乙的申请待初审').toBe('PENDING_FIRST')
  expect((await qualificationOf(page, C.qualification)).status, '丙的资格有效').toBe('APPROVED')
})

test('指标卡、资格申请列表、操作记录和后端一致', async ({ page }) => {
  await openAs(page, 'op_operator')
  const o = await api<OverviewDto>(page, '/api/biz/admin/qualification-overview')
  await expect(page.locator('.grid.c5 > .stat .label')).toHaveText(['待初审', '待复核', `${o.expiringWindowDays} 天内到期`, '已取得资格的厂家', `近 ${o.recentDays} 天通过率`])
  await expect(stat(page, 0).locator('.value')).toHaveText(`${o.pendingFirst}项`)
  await expect(stat(page, 1).locator('.value')).toHaveText(`${o.pendingSecond}项`)
  await expect(stat(page, 2).locator('.value')).toHaveText(`${o.expiringSoon}家`)
  await expect(stat(page, 2).locator('.foot')).toHaveText(`已发起复核 ${o.renewalInProgress}`)
  await expect(stat(page, 3).locator('.value')).toHaveText(`${o.grantedSteelOnly + o.grantedNonSteelOnly + o.grantedBoth}家`)
  expect(o.pendingFirst, '甲、乙两份待初审的算在里面').toBeGreaterThanOrEqual(2)
  expect(o.expiringSoon, '丙的资格快到期，算在里面').toBeGreaterThanOrEqual(1)

  const first = (await api<{ items: ApplicationItemDto[] }>(page, '/api/biz/admin/qualification-applications?pageSize=20')).items
  await expect(rowsOf(pane(page, 'queue'))).toHaveCount(first.length)
  await expect(rowsOf(pane(page, 'queue')).locator('td:first-child b')).toHaveText(first.map((i) => i.application.enterpriseName))

  await searchMine(page)
  const row = rowOf(pane(page, 'queue'), A.name)
  await expect(row.locator('td').nth(0)).toContainText(`${A.no} · 首次申请`)
  await expect(row.locator('td').nth(1)).toHaveText('配套辅材')
  await expect(row.locator('td').nth(2)).toHaveText(`${PREFIX}甲牌`)
  await expect(row.locator('td').nth(3)).toContainText('2026-11-30 09:30')
  await expect(row.locator('td').nth(5)).toHaveText('待初审')
  await expect(row.locator('td').nth(6)).toHaveText('初审')
  /* 丙的申请已经通过，只能看 */
  await expect(rowOf(pane(page, 'queue'), C.name).locator('td').nth(5)).toHaveText(`已通过初审 ${OPERATOR} · 复核 ${SUPER}`)
  await expect(rowOf(pane(page, 'queue'), C.name).locator('td').nth(6)).toHaveText('查看')

  const recs = (await api<{ items: RecordDto[] }>(page, '/api/biz/admin/qualification-records?pageSize=20')).items
  await expect(rowsOf(records(page))).toHaveCount(recs.length)
  await expect(rowsOf(records(page)).locator('td:nth-child(3)')).toHaveText(recs.map((r) => new RegExp(`^${r.enterpriseName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')} · `)))
})

test('初审通过：看材料要到下载地址，四项、大类、品牌、有效期照后端的要求给全；自己复核被后端拒绝', async ({ page, context, expected }) => {
  await openAs(page, 'op_operator')
  await searchMine(page)
  const dlg = await openApplication(page, A.name, '初审')
  const detail = await api<ApplicationDetailDto>(page, `/api/biz/admin/qualification-applications/${A.application}`)
  await expect(dlg.locator('[data-role=mat] b')).toHaveText(['营业执照', '排污许可证或排污登记回执', '商标注册证或授权文件', '产品检验报告或型式检验报告（配套辅材）'])
  expect(detail.application.materials.map((m) => m.fileName)).toEqual(['营业执照.pdf', '排污许可证.pdf', '商标注册证.pdf', '产品检验报告-配套辅材.pdf'])

  /* 测试环境的对象存储是本地替身，给的下载地址是 sdp-stub-storage:// 开头的，浏览器打不开；新窗口开了就关，这里看后端给了下载地址 */
  context.on('page', (popup) => void popup.close())
  const mats = dlg.locator('[data-role=mat]')
  for (let i = 0; i < 4; i++) {
    const [link] = await Promise.all([
      page.waitForResponse((r) => r.url().includes(`/qualification-applications/${A.application}/materials/`) && r.url().endsWith('/link')),
      mats.nth(i).getByRole('button', { name: '查看' }).click(),
    ])
    expect((await body<{ url: string }>(link)).data.url, '下载地址').toMatch(/^[a-z][a-z0-9+.-]*:\/\/\S+$/)
    await expect(mats.nth(i).getByRole('button', { name: '已查看' })).toBeVisible()
    await radio(mats.nth(i), '相符').click()
  }
  const checks = dlg.locator('[data-role=check]')
  await expect(checks).toHaveCount(4)
  for (let i = 0; i < 4; i++) await checks.nth(i).locator('.el-radio-button').first().click()
  const cat = dlg.locator('[data-role=cat]')
  await expect(cat).toHaveCount(1)
  await radio(cat, '登记').click()
  await expect(dlg.locator('[data-role=brand]')).toHaveCount(1)
  await expect(dlg.locator('[data-role=brand] td').first()).toHaveText(`${PREFIX}甲牌`)
  await dlg.locator('textarea').fill(`${PREFIX}${RUN} 材料齐全`)
  await expect(dlg.locator('[data-role=block]')).toHaveCount(0)
  await dlg.getByRole('button', { name: '提交初审结论' }).click()
  await expect(message(page, '初审结论已提交，等待另一人复核')).toBeVisible()

  const after = await applicationOf(page, A.application)
  expect(after.status).toBe('PENDING_SECOND')
  expect(after.firstReviewerName).toBe(OPERATOR)
  expect(after.categories.map((c) => c.decision)).toEqual(['REGISTER'])
  const row = rowOf(pane(page, 'queue'), A.name)
  await expect(row.locator('td').nth(5)).toHaveText(`待复核初审 ${OPERATOR}`)
  await expect(rowsOf(records(page)).first().locator('td')).toContainText([OPERATOR, `${A.name} · 资格申请`, `初审通过，转复核。依据：${PREFIX}${RUN} 材料齐全`])

  /* 自己初审的自己复核：页面提醒，硬要提交后端拒绝（3763），弹窗留着 */
  const second = await openApplication(page, A.name, '复核')
  await expect(second.locator('.el-alert')).toHaveText(`初审人是 ${OPERATOR}，复核须由另一人完成。`)
  await second.locator('textarea').fill(`${PREFIX}${RUN} 自己复核`)
  expected.push(`POST /api/biz/admin/qualification-applications/${A.application}/second-review 409`)
  await second.getByRole('button', { name: '提交复核结论' }).click()
  await expect(page.locator('.el-message--error').first()).toBeVisible()
  await expect(second).toBeVisible()
  expect((await applicationOf(page, A.application)).status).toBe('PENDING_SECOND')
})

test('另一人复核：企业认证没有接入时“复核通过”后端拒绝；退回初审以后申请回到待初审', async ({ page, expected }) => {
  await openAs(page, 'op_super')
  await searchMine(page)
  const dlg = await openApplication(page, A.name, '复核')
  await expect(dlg.locator('[data-role=first-conclusion]')).toContainText(`初审通过 ${OPERATOR}`)
  await expect(dlg.locator('[data-role=first-conclusion]')).toContainText(`${PREFIX}${RUN} 材料齐全`)
  await expect(dlg.locator('.el-alert')).toHaveCount(0)
  /* 初审填的内容只能看 */
  await expect(dlg.locator('[data-role=cat] .el-radio-button').first()).toHaveClass(/is-active/)
  await expect(dlg.locator('[data-role=cat] .el-radio-button').first()).toHaveClass(/is-disabled/)

  await dlg.locator('textarea').fill(`${PREFIX}${RUN} 复核通过`)
  const [refused] = await Promise.all([
    page.waitForResponse((r) => r.url().endsWith(`/qualification-applications/${A.application}/second-review`)),
    dlg.getByRole('button', { name: '提交复核结论' }).click(),
  ])
  expected.push(`POST /api/biz/admin/qualification-applications/${A.application}/second-review 503`)
  expect(refused.status(), '联调的应用没有接企业认证，后端不让资格生效').toBe(503)
  expect((await body<null>(refused)).code).toBe(5660)
  await expect(page.locator('.el-message--error').first()).toContainText('企业认证服务没有接入，暂时不能办理')
  await expect(dlg).toBeVisible()
  expect((await applicationOf(page, A.application)).status).toBe('PENDING_SECOND')

  await radio(dlg.locator('[data-role=result]'), '退回初审').click()
  await dlg.locator('textarea').fill(`${PREFIX}${RUN} 有效期再核一下`)
  await dlg.getByRole('button', { name: '提交复核结论' }).click()
  await expect(message(page, '已退回初审')).toBeVisible()
  expect((await applicationOf(page, A.application)).status).toBe('PENDING_FIRST')
  await expect(rowOf(pane(page, 'queue'), A.name).locator('td').nth(5)).toContainText('待初审')

  /* 退回以后再初审：驳回 */
  const again = await openApplication(page, A.name, '初审')
  await expect(again.locator('[data-role=second-conclusion]')).toContainText(`复核退回 ${SUPER}`)
  await radio(again.locator('[data-role=result]'), '驳回').click()
  await again.locator('textarea').fill(`${PREFIX}${RUN} 没有生产场所`)
  await again.getByRole('button', { name: '提交初审结论' }).click()
  await expect(message(page, '已驳回，原因已通知企业')).toBeVisible()
  expect((await applicationOf(page, A.application)).status).toBe('REJECTED')
  await expect(rowOf(pane(page, 'queue'), A.name).locator('td').nth(5)).toContainText('已驳回')
  await expect(rowOf(pane(page, 'queue'), A.name).locator('td').nth(6)).toHaveText('查看')
})

test('要求补充：申请变成待补充，只能看', async ({ page }) => {
  await openAs(page, 'op_operator')
  await searchMine(page)
  const dlg = await openApplication(page, B.name, '初审')
  await radio(dlg.locator('[data-role=result]'), '要求补充').click()
  await dlg.locator('textarea').fill(`${PREFIX}${RUN} 请补充检验报告`)
  await dlg.getByRole('button', { name: '提交初审结论' }).click()
  await expect(message(page, '已要求补充，要补充的内容已通知企业')).toBeVisible()
  expect((await applicationOf(page, B.application)).status).toBe('SUPPLEMENT')
  await expect(rowOf(pane(page, 'queue'), B.name).locator('td').nth(5)).toHaveText(`待补充初审 ${OPERATOR}`)
  const view = await openApplication(page, B.name, '查看')
  await expect(view.locator('[data-role=first-conclusion]')).toContainText('初审要求补充')
  await expect(view.locator('[data-role=first-conclusion]')).toContainText(`${PREFIX}${RUN} 请补充检验报告`)
  await expect(view.locator('.el-dialog__footer button')).toHaveText(['关闭'])
})

test('到期复核与资格状态：发起复核、暂停、提出撤销；提出的人自己确认被后端拒绝', async ({ page, expected }) => {
  await openAs(page, 'op_operator')
  await tab(page, 'exp').click()
  const exp = pane(page, 'exp')
  const expiring = (await api<{ items: QualificationItemDto[] }>(page, '/api/biz/admin/qualifications?scope=EXPIRING&pageSize=20')).items
  await expect(rowsOf(exp)).toHaveCount(expiring.length)
  const mine = expiring.find((i) => i.qualification.qualificationId === C.qualification)!
  expect(mine, '丙在快到期的里面').toBeTruthy()
  const row = rowOf(exp, C.name)
  await expect(row.locator('td').nth(0)).toHaveText(`${C.name}付费与在订名额 —`)
  await expect(row.locator('td').nth(1)).toHaveText('管材')
  await expect(row.locator('td').nth(2)).toHaveText(`2026-12-20还有 ${mine.qualification.remainingDays} 天`)
  await expect(row.locator('td').nth(4)).toHaveText('有效')

  await row.getByRole('button', { name: '发起复核' }).click()
  await expect(message(page, '已发起到期复核，申请进入“资格申请”列表')).toBeVisible()
  await expect(row.locator('td').nth(4)).toHaveText('复核中')
  const renewing = (await api<{ items: QualificationItemDto[] }>(page, '/api/biz/admin/qualifications?scope=EXPIRING&pageSize=20')).items.find((i) => i.qualification.qualificationId === C.qualification)!
  expect(renewing.openRenewalId, '后端多了一份到期复核的申请').toBeTruthy()
  await row.getByRole('button', { name: '去复核' }).click()
  const review = dialog(page, `初审 · ${C.name}`)
  await expect(review.locator('.sec-title').first()).toContainText('到期复核')
  await expect(review.locator('[data-role=cat]')).toHaveCount(1)
  await review.getByRole('button', { name: '取消' }).click()
  await expect(tab(page, 'queue')).toHaveClass(/is-active/)

  await tab(page, 'exp').click()
  await row.getByRole('button', { name: '暂停资格' }).click()
  const suspend = dialog(page, '暂停厂家资格')
  await suspend.locator('textarea').fill(`${PREFIX}${RUN} 联调暂停`)
  await suspend.getByRole('button', { name: '确认暂停' }).click()
  await expect(message(page, '资格已暂停，并通知企业')).toBeVisible()
  expect((await qualificationOf(page, C.qualification)).status).toBe('SUSPENDED')
  await scope(page, '已暂停')
  await expect(row.locator('td').nth(4)).toContainText('已暂停')
  await expect(row.locator('td').nth(4)).toContainText('暂停：材料过期')

  await row.getByRole('button', { name: '撤销资格' }).click()
  const revoke = dialog(page, '撤销厂家资格')
  await revoke.locator('textarea').fill(`${PREFIX}${RUN} 联调提出撤销`)
  await revoke.getByRole('button', { name: '确认撤销' }).click()
  await expect(message(page, '已提交撤销，须另一人复核后生效')).toBeVisible()
  expect((await qualificationOf(page, C.qualification)).revokeProposal?.proposedByName).toBe(OPERATOR)
  await expect(row.locator('td').nth(4)).toHaveText(`撤销待复核${OPERATOR} 提交撤销，待另一人复核`)

  await row.getByRole('button', { name: '确认撤销' }).click()
  const confirm = dialog(page, '确认撤销厂家资格')
  expected.push(`POST /api/biz/admin/qualifications/${C.qualification}/revoke-decision 409`)
  await confirm.getByRole('button', { name: '确认撤销' }).click()
  await expect(page.locator('.el-message--error').first()).toBeVisible()
  await expect(confirm).toBeVisible()
  expect((await qualificationOf(page, C.qualification)).status, '没有撤销').toBe('SUSPENDED')
})

test('另一人不同意撤销，再恢复资格：资格回到有效', async ({ page }) => {
  await openAs(page, 'op_super')
  await tab(page, 'exp').click()
  const exp = pane(page, 'exp')
  await scope(page, '已暂停')
  const row = rowOf(exp, C.name)
  await expect(row.locator('td').nth(4)).toContainText('撤销待复核')
  await row.getByRole('button', { name: '不同意' }).click()
  const decline = dialog(page, '不同意撤销')
  await expect(decline.getByRole('button', { name: '不同意撤销' })).toBeDisabled()
  await decline.locator('textarea').fill(`${PREFIX}${RUN} 企业已补材料`)
  await decline.getByRole('button', { name: '不同意撤销' }).click()
  await expect(message(page, '已取消这次撤销，资格状态不变')).toBeVisible()
  const kept = await qualificationOf(page, C.qualification)
  expect(kept.status).toBe('SUSPENDED')
  expect(kept.revokeProposal).toBeUndefined()
  await expect(row.locator('td').nth(4)).toContainText('已暂停')

  await row.getByRole('button', { name: '恢复' }).click()
  const resume = dialog(page, '恢复厂家资格')
  await resume.locator('textarea').fill(`${PREFIX}${RUN} 联调恢复`)
  await resume.getByRole('button', { name: '确认恢复' }).click()
  await expect(message(page, '资格已恢复')).toBeVisible()
  expect((await qualificationOf(page, C.qualification)).status).toBe('APPROVED')
  await expect(rowsOf(records(page)).first().locator('td')).toContainText([SUPER, `${C.name} · 资格状态`, `恢复资格。依据：${PREFIX}${RUN} 联调恢复`])
})

test('按资格品类统计、材料清单和后端一致；增加一项材料再停用', async ({ page }) => {
  await openAs(page, 'op_operator')
  await tab(page, 'stat').click()
  const stats = await api<StatsDto>(page, '/api/biz/admin/qualification-stats')
  const lines = pane(page, 'stat').locator('.plain-table tbody tr')
  await expect(lines).toHaveCount(stats.categories.length + 3)
  await expect(lines.locator('td:first-child')).toHaveText([...stats.categories.map((c) => c.name), '钢材小计', '非钢材小计', '合计'])
  const aux = stats.categories.findIndex((c) => c.name === '配套辅材')
  const auxRow = stats.categories[aux]!
  await expect(lines.nth(aux).locator('td').nth(2)).toHaveText(String(auxRow.applied))
  await expect(lines.nth(aux).locator('td').nth(3)).toHaveText(String(auxRow.passed))
  await expect(lines.nth(aux).locator('td').nth(4)).toHaveText(String(auxRow.rejected))
  await expect(lines.nth(aux).locator('td').nth(5)).toHaveText(String(auxRow.inReview))
  await expect(lines.nth(aux).locator('td').nth(8)).toHaveText(String(auxRow.qualifiedMills))
  await expect(lines.nth(aux).locator('td').nth(9)).toHaveText('—')

  await tab(page, 'cfg').click()
  const cfg = pane(page, 'cfg')
  const before = (await api<{ items: MaterialItemDto[] }>(page, '/api/biz/admin/qualification-material-items')).items
  const items = cfg.locator('[data-role=item]')
  await expect(items).toHaveCount(before.length)
  await expect(items.locator('b')).toHaveText(before.map((i) => i.name))

  const name = `${PREFIX}${RUN}`
  await cfg.getByRole('button', { name: '增加材料' }).click()
  const add = dialog(page, '增加材料')
  await add.locator('input.el-input__inner').first().fill(name)
  await add.locator('.el-radio', { hasText: '同组任选其一' }).click()
  await add.locator('[data-role=group] .el-select').click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').first().click()
  await add.getByRole('button', { name: '保存' }).click()
  await expect(message(page, '材料已增加，对以后提交的申请生效')).toBeVisible()
  await expect(items).toHaveCount(before.length + 1)
  const mine = items.filter({ hasText: name })
  /* 马上停用：停用的材料不向申请的企业要 */
  await mine.locator('.el-switch').click()
  await expect(message(page, `已停用“${name}”`)).toBeVisible()
  await expect(mine.locator('.el-switch')).not.toHaveClass(/is-checked/)
  const after = (await api<{ items: MaterialItemDto[] }>(page, '/api/biz/admin/qualification-material-items')).items
  const saved = after.find((i) => i.name === name)!
  expect(saved.enabled).toBe(false)
  expect(saved.requirement).toBe('ANY_OF_GROUP')
  expect(after.filter((i) => i.name !== name).map((i) => `${i.itemId} ${i.enabled}`), '别的材料没有变').toEqual(before.map((i) => `${i.itemId} ${i.enabled}`))
})

test('没有这个页面权限的角色（主数据管理员）进不来', async ({ page }) => {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator('td:text-is("op_master")') }).getByRole('button', { name: '以它登录' }).click()
  await expectPath(page, '/403')
})
