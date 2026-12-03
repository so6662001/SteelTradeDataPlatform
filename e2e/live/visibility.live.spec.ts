/* PG-D08 名称可见性设置：对着真实接口跑（联调）。前端不开 mock、用后端会话；这个页面的接口在 sdp-downstream-api 上，
 * 会话、替身登录页和运营审核上架的接口在 sdp-biz-api 上，所以要起两个应用：
 *   E2E_LIVE=<sdp-biz-api 的地址> DEV_PROXY_DOWNSTREAM=<sdp-downstream-api 的地址> pnpm exec playwright test --project=live visibility
 * 没有设 DEV_PROXY_DOWNSTREAM 时这一组整个跳过：别的页面的联调只起 sdp-biz-api，不带这个文件名跑 --project=live 时不会被它拖红。
 * 跑之前先 e2e/live/visibility.live.sh seed（给种子企业 9200011 放一条已通过的准入；这家企业已经有上架的行时不往下做），跑完 clean。
 *
 * 走的是 PRD 04 的 SM-05 整个一圈，每一步页面上显示的都拿同一个登录态直接问后端得到的结果来对：
 *   未上架 →（页面：申请上架）→ 待审核 →（运营：通过）→ 已上架 →（页面：换方式、存白名单、确认画像）
 *   →（运营：下架；页面这时正开着“确认切换”的弹窗，点确认被后端拒绝，3774）→ 已下架 →（页面：重新申请）→ 待审核 →（运营：不通过）→ 未上架。
 * 运营那几步页面还没有（PG-O04 是别的任务），用运营的登录态直接调 sdp-biz-api 的接口。
 *
 * 会往数据库写什么：
 * - 业务库：种子企业 9200011 的上架各表（listing、listing_profile_version、listing_category_declaration、listing_target、
 *   listing_anonymous_code、listing_change_log）和通知发件箱里幂等键是 listing-9200011-… 的行。靠 visibility.live.sh clean 删。
 * - 审计库：每次登录、每次申请、审核、换方式、确认画像、下架各一条（审计只能追加，删不了）。
 *
 * 这一页上没有敏感的内容：匿名编号接口只给打码的，企业和厂家都是虚构的种子数据，没有密钥一类的东西；用例失败时的页面快照不用另外处理。 */
import { test as base, type Browser, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('downstream', 'visibility')
const ENTERPRISE_ID = '9200011'
const ORG = '虚构庚钢贸有限公司'
const PREFIX = 'E2E-T-M1-21-'
const DELIST_REASON = `${PREFIX}联调：运营下架`
const REJECT_NOTE = `${PREFIX}联调：审核不通过`

/* 和 support/fixtures.ts 一样盯着页面：脚本报错、控制台 error、失败的请求都算用例失败。
 * 这里有故意让后端拒绝的操作（已经被运营下架了还点“确认切换”），用例先把预料中的那一条登记进 expected，别的照样算失败。 */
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

test.skip(!process.env.DEV_PROXY_DOWNSTREAM, '没有设 DEV_PROXY_DOWNSTREAM（sdp-downstream-api 的地址），这个页面的联调不跑')

type Mode = 'REAL_NAME' | 'ANONYMOUS' | 'DESIGNATED' | 'NONE'
interface ProfileDto {
  region: { provinceCode: string; provinceName: string; cityCode: string; cityName: string }
  categories: { categoryCode: string; name: string; main: boolean }[]
  steelScaleBand?: string
  coverage: string
  providesPrice?: boolean
  confirmedAt: string
}
interface MineDto {
  status: 'NOT_LISTED' | 'PENDING' | 'LISTED' | 'DELISTED'
  mode: Mode
  requestedMode?: Mode
  canApply: boolean
  canChange: boolean
  anonymousCode?: string
  targets: { buyerId: string; name: string }[]
  profile?: ProfileDto
  pendingProfile?: ProfileDto
  appliedAt?: string
  reviewedAt?: string
  reviewNote?: string
  delistedAt?: string
  delistReason?: string
  delistNote?: string
}
interface OptionsDto {
  categories: { categoryCode: string; name: string; steel: boolean }[]
  steelScaleBands: { band: string; label: string }[]
  coverages: { coverage: string; label: string }[]
  maxTargets: number
}
interface RegionsDto {
  items: { regionCode: string; name: string }[]
}
interface TargetsDto {
  items: { buyerId: string; name: string; categoryOverlap?: boolean }[]
  nextCursor?: string
}
interface ChangeDto {
  changeType: 'MODE' | 'PROFILE' | 'STATUS'
  summary: string
  occurredAt: string
  effectiveAt?: string
  actorType: 'ENTERPRISE' | 'OPERATOR' | 'SYSTEM'
  actorName?: string
}
interface ChangesDto {
  items: ChangeDto[]
  nextCursor?: string
}

/** 用页面现在的登录态直接问后端（走的是同一个开发服务器的转发） */
async function api<T>(page: Page, path: string): Promise<T> {
  const res = await page.request.get(path)
  expect(res.status(), `GET ${path}`).toBe(200)
  return ((await res.json()) as { data: T }).data
}
const mineOf = (page: Page): Promise<MineDto> => api<MineDto>(page, '/api/downstream/listing')
const optionsOf = (page: Page): Promise<OptionsDto> => api<OptionsDto>(page, '/api/downstream/listing/options')
const changesOf = (page: Page): Promise<ChangesDto> => api<ChangesDto>(page, '/api/downstream/listing/changes?pageSize=20')

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function login(page: Page, account: string, redirect = PATH): Promise<void> {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(redirect)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
}
async function openAs(page: Page, account: string): Promise<void> {
  await login(page, account)
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('名称可见性设置')
  await expect(block(page, 'mode')).toBeVisible()
  await expect(block(page, 'changes').locator('.el-loading-mask')).toHaveCount(0)
}
async function reopen(page: Page): Promise<void> {
  await page.reload()
  await expect(block(page, 'mode')).toBeVisible()
  await expect(block(page, 'changes').locator('.el-loading-mask')).toHaveCount(0)
}

/** 运营的一步：另开一个浏览器上下文用运营登录，直接调业务后台的接口（这几步的页面是别的任务） */
async function asOperator(browser: Browser, baseURL: string, path: string, data: unknown): Promise<void> {
  const ctx = await browser.newContext({ baseURL })
  try {
    const p = await ctx.newPage()
    await login(p, 'op_operator', '/')
    await p.waitForURL((u) => !u.pathname.startsWith('/stub/'))
    const res = await ctx.request.post(path, { data })
    expect(res.status(), `运营 POST ${path}`).toBe(200)
  } finally {
    await ctx.close()
  }
}
const review = (browser: Browser, baseURL: string, conclusion: 'APPROVE' | 'REJECT', note?: string): Promise<void> =>
  asOperator(browser, baseURL, `/api/biz/admin/listings/${ENTERPRISE_ID}/review`, note ? { conclusion, note } : { conclusion })

const block = (page: Page, name: string): Locator => page.locator(`[data-block="${name}"]`)
const role = (page: Page, name: string): Locator => page.locator(`[data-role="${name}"]`)
const card = (page: Page, mode: string): Locator => block(page, 'mode').locator(`[data-mode="${mode}"]`)
/** 所在地的级联选择（Element Plus 的级联不把自定义属性带到根上，按类名找） */
const loc = (page: Page): Locator => block(page, 'profile').locator('.el-cascader')
const pickBar = (page: Page): Locator => role(page, 'pick-bar')
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const changeRows = (page: Page): Locator => block(page, 'changes').locator('.el-table__body tr.el-table__row')
const headButton = (page: Page, name: string): Locator => page.locator('.stp-page-head .actions').getByRole('button', { name, exact: true })
const statusSpans = (page: Page): Locator => block(page, 'status').locator(':scope > span')
const lastMessage = (page: Page): Locator => page.locator('.el-message').last()

/** 点开下拉，点一个选项（多选的再点一次是去掉），收起来 */
async function toggle(page: Page, select: Locator, label: string): Promise<void> {
  /* 点右边的箭头打开：多选的框中间是已选的标签，点上去会把标签去掉 */
  await select.locator('.el-select__suffix').click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ has: page.locator(`span:text-is("${label}")`) }).click()
  await page.keyboard.press('Escape')
  await expect(page.locator('.el-select-dropdown:visible')).toHaveCount(0)
}

const MINUTE = new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
/** 接口给的时间按北京时间写成“2026-12-03 16:05” */
function minute(iso: string | undefined): string {
  expect(iso, '后端应该给了这个时间').toBeTruthy()
  const p = Object.fromEntries(MINUTE.formatToParts(new Date(iso!)).map((x) => [x.type, x.value]))
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`
}
const day = (iso: string | undefined): string => minute(iso).slice(0, 10)
const CHANGE_TYPE = { MODE: '上架方式', PROFILE: '企业画像', STATUS: '上架状态' } as const
const ACTOR = { ENTERPRISE: '—', OPERATOR: '平台运营', SYSTEM: '平台' } as const

/** 变更记录：页面上的行和后端给的一条一条对 */
async function expectChanges(page: Page): Promise<ChangeDto[]> {
  const list = await changesOf(page)
  expect(list.nextCursor, '这个联调的记录不到一页').toBeUndefined()
  await expect(changeRows(page)).toHaveCount(list.items.length)
  for (const [i, c] of list.items.entries()) {
    await expect(changeRows(page).nth(i).locator('td')).toHaveText([minute(c.occurredAt), CHANGE_TYPE[c.changeType], c.summary, c.effectiveAt ? `${minute(c.effectiveAt)} 起` : '—', c.actorName || ACTOR[c.actorType]])
  }
  return list.items
}

/** 页面上没有任何能提交的入口（待审核、只读） */
async function expectLocked(page: Page, on: string): Promise<void> {
  for (const mode of ['REAL_NAME', 'ANONYMOUS', 'DESIGNATED', 'NONE']) await card(page, mode).click()
  await expect(block(page, 'mode').locator('.option-card.on')).toHaveCount(1)
  await expect(card(page, on)).toHaveClass(/\bon\b/)
  await expect(pickBar(page)).toHaveCount(0)
  await expect(role(page, 'white').locator('.el-select__wrapper')).toHaveClass(/is-disabled/)
  await expect(role(page, 'coverage').locator('.el-select__wrapper')).toHaveClass(/is-disabled/)
  await expect(loc(page).locator('input')).toBeDisabled()
  for (const name of ['确认并重新上架', '确认切换', '保存白名单', '提交申请']) await expect(page.getByRole('button', { name, exact: true }), `不应该有“${name}”按钮`).toHaveCount(0)
}

test.describe.configure({ mode: 'serial' })

test.describe('名称可见性设置 · 联调', () => {
  test('未上架：页面只给“申请上架”；填画像、选实名、两句话都勾上提交以后是待审核，待审核期间什么都改不了', async ({ page }) => {
    await openAs(page, 'dn_admin')
    const before = await mineOf(page)
    expect(before.status, '开始时这家企业应该是未上架（先跑 visibility.live.sh seed）').toBe('NOT_LISTED')
    expect(before.canApply, '准入已通过，后端应该说可以申请').toBe(true)
    await expect(role(page, 'status-tag')).toHaveText('未上架')
    await expect(block(page, 'state')).toContainText('还没有上架，现在不在任何厂家的名录中。选一种上架方式、填写企业画像，然后“申请上架”，由平台运营审核。')
    await expect(statusSpans(page)).toHaveText(['当前上架方式 不上架未上架', '匿名编号 —', '当前被 — 家厂家订阅（只显示家数，不显示厂家名称）', '画像最近确认 —', /仅企业管理员可修改/])
    await expect(card(page, 'REAL_NAME').locator('.eg')).toHaveText(`名录中显示：${ORG}`)
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['上游视角预览', '申请上架'])
    await expect(page.getByRole('button', { name: '确认并重新上架', exact: true })).toHaveCount(0)
    await expect(changeRows(page)).toHaveCount(0)
    await expect(block(page, 'changes').locator('.el-table__empty-text')).toHaveText('还没有变更记录')

    /* 画像：所在地、经营大类、规模档、覆盖声明，可选项都是后端给的 */
    const options = await optionsOf(page)
    const provinces = await api<RegionsDto>(page, '/api/downstream/listing/regions')
    const province = provinces.items.find((r) => r.regionCode === '320000')!
    const cities = await api<RegionsDto>(page, '/api/downstream/listing/regions?provinceCode=320000')
    const city = cities.items.find((r) => r.regionCode === '320500')!
    const category = options.categories.find((c) => c.categoryCode === 'CONSTRUCTION_STEEL')!
    expect(category.steel).toBe(true)
    const band = options.steelScaleBands[1]!
    const coverage = options.coverages[0]!

    await loc(page).click()
    await page.locator('.el-cascader-panel:visible .el-cascader-node').filter({ has: page.locator(`.el-cascader-node__label:text-is("${province.name}")`) }).click()
    await page.locator('.el-cascader-panel:visible .el-cascader-node').filter({ has: page.locator(`.el-cascader-node__label:text-is("${city.name}")`) }).click()
    await expect(loc(page).locator('input')).toHaveValue(`${province.name} / ${city.name}`)
    await toggle(page, role(page, 'cats'), category.name)
    await toggle(page, role(page, 'steel-band'), `年销量 ${band.label}`)
    await toggle(page, role(page, 'coverage'), coverage.label)

    await card(page, 'REAL_NAME').click()
    await expect(page.getByRole('button', { name: '确认切换', exact: true })).toHaveCount(0)
    await pickBar(page).getByRole('button', { name: '申请上架' }).click()
    const apply = dialog(page, '申请上架')
    await expect(apply.locator('.el-descriptions__content').first()).toHaveText('实名上架')
    await expect(apply.locator('[data-role="missing"]')).toHaveCount(0)
    await apply.getByText('我已了解以上影响').click()
    await expect(apply.getByRole('button', { name: '提交申请' })).toBeDisabled()
    await apply.getByText('我确认以上信息真实、与实际上传范围一致').click()
    await apply.getByRole('button', { name: '提交申请' }).click()
    await expect(lastMessage(page)).toContainText('上架申请已提交，等待平台运营审核')
    await expect(apply).toBeHidden()

    const after = await mineOf(page)
    expect({ status: after.status, requestedMode: after.requestedMode, canApply: after.canApply, canChange: after.canChange }).toEqual({ status: 'PENDING', requestedMode: 'REAL_NAME', canApply: false, canChange: false })
    expect(after.pendingProfile?.region.cityCode).toBe('320500')
    expect(after.pendingProfile?.categories).toEqual([expect.objectContaining({ categoryCode: 'CONSTRUCTION_STEEL', main: true })])
    expect(after.pendingProfile?.steelScaleBand).toBe(band.band)
    expect(after.pendingProfile?.coverage).toBe(coverage.coverage)
    await expect(role(page, 'status-tag')).toHaveText('待审核')
    await expect(block(page, 'state')).toContainText(`申请的上架方式：实名上架；提交时间 ${minute(after.appliedAt)}。平台运营审核通过以后才在名录中上架。`)
    await expect(block(page, 'state')).toContainText('审核期间不能修改上架方式和企业画像，也不能撤回申请。')
    await expect(card(page, 'REAL_NAME').locator('h4 .el-tag')).toHaveText(['审核中'])
    await expect(block(page, 'preview').locator('.card-title .el-tag')).toHaveText(['审核通过后生效'])
    await expect(headButton(page, '申请上架')).toBeDisabled()
    await expectLocked(page, 'REAL_NAME')
    const changes = await expectChanges(page)
    expect(changes.map((c) => c.changeType)).toEqual(['STATUS'])

    /* 页面没有给入口的那一步，后端也确实不让：待审核时再申请是 3771 */
    const again = await page.request.post('/api/downstream/listing/apply', {
      data: { mode: 'ANONYMOUS', profile: { cityCode: '320500', categories: [{ categoryCode: 'CONSTRUCTION_STEEL', main: true }], steelScaleBand: band.band, coverage: coverage.coverage }, acknowledged: true, confirmed: true },
    })
    expect([again.status(), ((await again.json()) as { code: number }).code]).toEqual([409, 3771])
  })

  test('运营审核通过以后是已上架：有了打码的匿名编号，画像是申请时填的那一版；接口没有的数据位还是“—”', async ({ page, browser, baseURL }) => {
    await review(browser, baseURL!, 'APPROVE')
    await openAs(page, 'dn_admin')
    const mine = await mineOf(page)
    expect({ status: mine.status, mode: mine.mode, canChange: mine.canChange }).toEqual({ status: 'LISTED', mode: 'REAL_NAME', canChange: true })
    expect(mine.anonymousCode, '企业自己只看得到打码的匿名编号').toMatch(/·\*{5}$/)
    await expect(role(page, 'status-tag')).toHaveCount(0)
    await expect(block(page, 'state')).toHaveCount(0)
    await expect(statusSpans(page)).toHaveText(['当前上架方式 实名上架', `匿名编号 ${mine.anonymousCode}`, '当前被 — 家厂家订阅（只显示家数，不显示厂家名称）', `画像最近确认 ${day(mine.profile?.confirmedAt)}`, /仅企业管理员可修改/])
    await expect(card(page, 'REAL_NAME').locator('h4 .el-tag')).toHaveText(['当前'])
    await expect(card(page, 'ANONYMOUS').locator('.eg')).toContainText(mine.anonymousCode!)
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['上游视角预览', '确认并重新上架'])
    await expect(headButton(page, '确认并重新上架')).toBeDisabled()
    await expect(loc(page).locator('input')).toHaveValue(`${mine.profile!.region.provinceName} / ${mine.profile!.region.cityName}`)
    await expect(block(page, 'preview').locator('.card-title .el-tag')).toHaveText(['与当前生效内容一致'])
    await expect(block(page, 'preview').locator('.dir-card .nm')).toHaveText(`${ORG}实名`)
    /* 价格：后端现在不返回这一项，页面写“—”；返回了就照它的 */
    const price = mine.profile!.providesPrice === undefined ? '—' : mine.profile!.providesPrice ? '提供' : '不提供'
    await expect(block(page, 'profile').locator('[data-role="price"] .el-form-item__content')).toContainText(price)
    await expect(block(page, 'preview').locator('dd[data-role="price"]')).toHaveText(`${price}企业确认`)
    await expect(role(page, 'cover-now')).toHaveText('—')
    await expect(block(page, 'profile').locator('.use-box')).toContainText('去掉的大类自下一个数据池调整周期（—）起生效。')
    await expect(page.locator('.el-switch')).toHaveCount(0)
    const changes = await expectChanges(page)
    expect(changes.length, '申请一条、审核通过至少一条').toBeGreaterThanOrEqual(2)
  })

  test('已上架：实名改匿名立即生效；再改成只对指定厂家可见，厂家是后端给的名单，资格大类有没有重合照后端说的提示', async ({ page }) => {
    await openAs(page, 'dn_admin')
    const before = await mineOf(page)
    const rows = (await changesOf(page)).items.length

    await card(page, 'ANONYMOUS').click()
    await expect(block(page, 'preview').locator('.dir-card .nm')).toHaveText(`${before.anonymousCode}匿名上架`)
    await pickBar(page).getByRole('button', { name: '确认切换' }).click()
    let dlg = dialog(page, '确认切换上架方式')
    await expect(dlg.locator('.el-descriptions__content')).toHaveText(['实名上架', '匿名上架', '确认后立即生效', '下一周期（—）起，其“数据来源企业名单”中的展示随之变化'])
    await expect(dlg.locator('[data-role="impacts"]')).toContainText(`只看到编号“${before.anonymousCode}”和画像`)
    await expect(dlg.getByRole('button', { name: '确认切换' })).toBeDisabled()
    await dlg.getByText('我已了解以上影响').click()
    await dlg.getByRole('button', { name: '确认切换' }).click()
    await expect(lastMessage(page)).toContainText('上架方式已切换为“匿名上架”')
    await expect(dlg).toBeHidden()
    expect((await mineOf(page)).mode).toBe('ANONYMOUS')
    await expect(card(page, 'ANONYMOUS').locator('h4 .el-tag')).toHaveText(['当前'])
    await expect(statusSpans(page).first()).toHaveText('当前上架方式 匿名上架')
    let changes = await expectChanges(page)
    expect(changes.length).toBe(rows + 1)
    expect(changes[0]!.changeType).toBe('MODE')

    /* 只对指定厂家可见 */
    const targets = await api<TargetsDto>(page, '/api/downstream/listing/target-options?pageSize=100')
    expect(targets.items.length, '测试环境里应该有可以指定的厂家（种子的购买主体）').toBeGreaterThan(0)
    const target = targets.items[0]!
    await card(page, 'DESIGNATED').click()
    await expect(pickBar(page).getByRole('button', { name: '确认切换' })).toBeDisabled()
    await toggle(page, role(page, 'white'), target.name)
    if (target.categoryOverlap === false) await expect(role(page, 'white-miss')).toContainText(`${target.name} 生产的大类与你申报的经营大类没有重合`)
    else if (target.categoryOverlap === true) await expect(role(page, 'white-ok')).toHaveText('所选厂家生产的大类与你申报的经营大类都有重合，它们可以在名录里看到你。')
    await expect(pickBar(page)).toContainText('已选择 只对指定厂家可见（1 家厂家），尚未生效。')
    await pickBar(page).getByRole('button', { name: '确认切换' }).click()
    dlg = dialog(page, '确认切换上架方式')
    await expect(dlg.locator('.el-descriptions__content').nth(1)).toHaveText(`只对指定厂家可见（${target.name}）`)
    await dlg.getByText('我已了解以上影响').click()
    await dlg.getByRole('button', { name: '确认切换' }).click()
    await expect(lastMessage(page)).toContainText('上架方式已切换为“只对指定厂家可见”')
    await expect(dlg).toBeHidden()
    const after = await mineOf(page)
    expect({ mode: after.mode, targets: after.targets }).toEqual({ mode: 'DESIGNATED', targets: [{ buyerId: target.buyerId, name: target.name }] })
    await expect(card(page, 'DESIGNATED').locator('h4 .el-tag')).toHaveText(['当前'])
    await expect(pickBar(page)).toHaveCount(0)
    changes = await expectChanges(page)
    expect(changes.length).toBe(rows + 2)
  })

  test('已上架：改了数据覆盖声明，“确认并重新上架”列出改了的那一项，勾选确认以后生效，画像最近确认换成后端给的时间', async ({ page }) => {
    await openAs(page, 'dn_admin')
    const before = await mineOf(page)
    const options = await optionsOf(page)
    const from = options.coverages.find((c) => c.coverage === before.profile!.coverage)!
    const to = options.coverages.find((c) => c.coverage !== before.profile!.coverage)!
    const rows = (await changesOf(page)).items.length

    await toggle(page, role(page, 'coverage'), to.label)
    await expect(role(page, 'profile-dirty')).toHaveText('画像已修改 1 项，尚未对厂家生效。点击“确认并重新上架”后，名录中的展示才会更新。')
    await headButton(page, '确认并重新上架').click()
    const dlg = dialog(page, '确认并重新上架')
    await expect(dlg.locator('.plain-table tbody tr')).toHaveText([`数据覆盖声明${from.label}${to.label}`])
    await expect(dlg.getByRole('button', { name: '确认并重新上架' })).toBeDisabled()
    await dlg.getByText('我确认以上信息真实、与实际上传范围一致').click()
    await dlg.getByRole('button', { name: '确认并重新上架' }).click()
    await expect(lastMessage(page)).toContainText('画像已确认并重新上架，名录展示已更新')
    await expect(dlg).toBeHidden()

    const after = await mineOf(page)
    expect(after.profile!.coverage).toBe(to.coverage)
    expect(after.mode, '确认画像不动上架方式').toBe('DESIGNATED')
    await expect(role(page, 'profile-dirty')).toHaveCount(0)
    await expect(statusSpans(page).nth(3)).toHaveText(`画像最近确认 ${day(after.profile!.confirmedAt)}`)
    await expect(headButton(page, '确认并重新上架')).toBeDisabled()
    const changes = await expectChanges(page)
    expect(changes.length).toBe(rows + 1)
    expect(changes[0]!.changeType).toBe('PROFILE')
  })

  test('后端拒绝：页面开着“确认切换”的弹窗时企业被运营下架，点确认后端报 3774（没有上架的只能选“不上架”）；页面提示后端的话、关掉弹窗、重新取，变成已下架，只剩“申请上架”', async ({ page, browser, baseURL, expected }) => {
    await openAs(page, 'dn_admin')
    await card(page, 'REAL_NAME').click()
    await pickBar(page).getByRole('button', { name: '确认切换' }).click()
    const dlg = dialog(page, '确认切换上架方式')
    await dlg.getByText('我已了解以上影响').click()

    await asOperator(browser, baseURL!, `/api/biz/admin/listings/${ENTERPRISE_ID}/delist`, { reason: DELIST_REASON })

    expected.push('POST /api/downstream/listing/mode 400')
    const refused = page.waitForResponse((r) => r.url().endsWith('/api/downstream/listing/mode') && r.request().method() === 'POST')
    await dlg.getByRole('button', { name: '确认切换' }).click()
    const body = (await (await refused).json()) as { code: number; message: string }
    expect(body.code, '已下架的企业换成实名，后端说上架方式不对').toBe(3774)
    await expect(lastMessage(page)).toContainText(body.message)
    await expect(dlg).toBeHidden()

    const mine = await mineOf(page)
    expect({ status: mine.status, mode: mine.mode, delistReason: mine.delistReason, delistNote: mine.delistNote, canApply: mine.canApply, canChange: mine.canChange }).toEqual({
      status: 'DELISTED',
      mode: 'NONE',
      delistReason: 'OPERATOR',
      delistNote: DELIST_REASON,
      canApply: true,
      canChange: false,
    })
    await expect(role(page, 'status-tag')).toHaveText('已下架')
    await expect(block(page, 'state')).toContainText(`下架时间 ${minute(mine.delistedAt)}；下架原因：平台运营下架（${DELIST_REASON}）。现在不在任何厂家的名录中。`)
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['上游视角预览', '申请上架'])
    for (const name of ['确认并重新上架', '确认切换', '保存白名单']) await expect(page.getByRole('button', { name, exact: true }), `已下架不应该有“${name}”`).toHaveCount(0)
    await expect(pickBar(page)).toHaveCount(0)
    const changes = await expectChanges(page)
    expect(changes[0]).toMatchObject({ changeType: 'STATUS', actorType: 'OPERATOR' })
  })

  test('已下架只能重新申请：选匿名、核对画像提交以后是待审核；运营不通过以后回到未上架，页面写出审核意见', async ({ page, browser, baseURL }) => {
    await openAs(page, 'dn_admin')
    await card(page, 'ANONYMOUS').click()
    await expect(pickBar(page)).toContainText('已选择 匿名上架，尚未生效。申请上架需要确认企业画像，并经平台运营审核。')
    await pickBar(page).getByRole('button', { name: '申请上架' }).click()
    const apply = dialog(page, '申请上架')
    await expect(apply.locator('.el-descriptions__content').first()).toHaveText('匿名上架')
    await apply.getByText('我已了解以上影响').click()
    await apply.getByText('我确认以上信息真实、与实际上传范围一致').click()
    await apply.getByRole('button', { name: '提交申请' }).click()
    await expect(lastMessage(page)).toContainText('上架申请已提交，等待平台运营审核')
    const pending = await mineOf(page)
    expect({ status: pending.status, requestedMode: pending.requestedMode }).toEqual({ status: 'PENDING', requestedMode: 'ANONYMOUS' })
    await expect(role(page, 'status-tag')).toHaveText('待审核')
    await expectLocked(page, 'ANONYMOUS')

    await review(browser, baseURL!, 'REJECT', REJECT_NOTE)
    await reopen(page)
    const mine = await mineOf(page)
    expect({ status: mine.status, reviewNote: mine.reviewNote, canApply: mine.canApply }).toEqual({ status: 'NOT_LISTED', reviewNote: REJECT_NOTE, canApply: true })
    await expect(role(page, 'status-tag')).toHaveText('未上架')
    await expect(block(page, 'state')).toContainText(`最近一次上架申请没有通过（${minute(mine.reviewedAt)}）：${REJECT_NOTE}`)
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['上游视角预览', '申请上架'])
    await expectChanges(page)
  })

  test('数据管理员只读：看得到上架情况和变更记录，没有任何提交的入口；后端也不让他写（1102）', async ({ page }) => {
    await openAs(page, 'dn_data')
    const mine = await mineOf(page)
    await expect(role(page, 'status-tag')).toHaveText('未上架')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['上游视角预览'])
    await expectLocked(page, mine.mode)
    for (const name of ['申请上架', '撤销修改']) await expect(page.getByRole('button', { name, exact: true }), `不应该有“${name}”按钮`).toHaveCount(0)
    await expectChanges(page)
    const write = await page.request.post('/api/downstream/listing/mode', { data: { mode: 'ANONYMOUS', acknowledged: true } })
    expect([write.status(), ((await write.json()) as { code: number }).code]).toEqual([403, 1102])
  })

  for (const account of ['dn_integrator', 'dn_readonly']) {
    test(`${account} 没有这个页面的权限：直接输地址是无权限页；后端的接口对他也是 1102`, async ({ page }) => {
      await login(page, account)
      await expectPath(page, '/403')
      await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
      await page.goto(pagePath('downstream', 'home'))
      await expect(page.locator('.stp-side .stp-menu-item').first()).toBeVisible()
      await expect(page.locator(`.stp-side a[href="${PATH}"]`)).toHaveCount(0)
      const read = await page.request.get('/api/downstream/listing')
      expect([read.status(), ((await read.json()) as { code: number }).code]).toEqual([403, 1102])
    })
  }
})
