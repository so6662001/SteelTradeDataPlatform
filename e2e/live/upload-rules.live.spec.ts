/* PG-D04 上传条件规则：对着真实接口跑（联调）。前端不开 mock、用后端会话；这个页面的接口在 sdp-downstream-api 上，
 * 会话和替身登录页在 sdp-biz-api 上，所以要起两个应用：
 *   E2E_LIVE=<sdp-biz-api 的地址> DEV_PROXY_DOWNSTREAM=<sdp-downstream-api 的地址> pnpm exec playwright test --project=live upload-rules
 * 没有设 DEV_PROXY_DOWNSTREAM 时这一组整个跳过。
 *
 * 用哪家企业：替身登录的账号固定在种子企业上（dn_ 开头的四个账号都在 9200011），企业标识只取登录态，所以只能用这家企业。
 * 跑之前这家企业在规则版本表里不能有行（e2e/live/upload-rules.live.sh count 看；有就不要跑，先问是谁的），跑完 clean。
 * 后端自己的测试 DownstreamUploadRuleApiTest 也清这家企业的行，两边不能同时跑（都排在 /tmp/sdp-mvn.lock 上）。
 *
 * 会往数据库写什么：
 * - 业务库 upload_rule_version：企业 9200011 的销售规则 v1（撤销过的那一行，后来成了 v2）、v2、v3 和回滚、放弃修改留下的一份草稿，
 *   库存规则不写。保存时的变更说明以 E2E-T-M2-22- 开头。后端没有删除规则版本的接口，靠 upload-rules.live.sh clean 删。
 * - 审计库：每次登录、每次改草稿、保存、撤销、回滚各一条（审计只能追加，删不了）。
 * 这家企业没有通过的准入，第一次保存规则时后端不会去写入驻进度。
 *
 * 真的后端现在没有接上已上传数据的来源，试算一律是“算不了”（available=false，NO_DATA_SOURCE）：页面要写明现在算不了，
 * 不显示成 0，也不显示成通过；“算得出来”的那一半只在 mock 上看过（tests/upload-rules.spec.ts）。
 * 这一页没有密钥一类的敏感内容，截图和 trace 照常留。 */
import { test as base, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('downstream', 'upload-rules')
const NOTE_PREFIX = 'E2E-T-M2-22-'
/** 种子账号 dn_admin 的姓名（deploy/seed-accounts.txt） */
const ADMIN_NAME = '虚构用户11'

/* 和 support/fixtures.ts 一样盯着页面：脚本报错、控制台 error、失败的请求都算用例失败。
 * 预料中会被后端拒绝的请求，用例先登记进 expected，别的照样算失败。 */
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

type DataType = 'SALES' | 'INVENTORY'
interface ConditionDto {
  mode: 'INCLUDE' | 'EXCLUDE'
  dim: string
  op: string
  values: string[]
  labels?: string[]
}
interface VersionDto {
  versionId: string
  versionNo?: number
  status: 'DRAFT' | 'PENDING' | 'ACTIVE' | 'RETIRED'
  conditions: ConditionDto[]
  trialed: boolean
  rollbackOfVersionNo?: number
  changeSummary?: string
  changeNote?: string
  effectiveAt?: string
  editedByName?: string
}
interface OverviewDto {
  effective?: VersionDto
  pending?: VersionDto
  draft?: VersionDto
  draftAdded: ConditionDto[]
  draftRemoved: ConditionDto[]
}
interface DimensionsDto {
  nonSteelOnly: boolean
  items: { dim: string; label: string; options?: { value: string; label: string }[] }[]
}
interface TrialDto {
  added: ConditionDto[]
  removed: ConditionDto[]
  impact: Record<string, unknown>
  noData: Record<string, unknown>
}

/** 用页面现在的登录态直接问后端（走的是同一个开发服务器的转发） */
async function api<T>(page: Page, path: string): Promise<T> {
  const res = await page.request.get(path)
  expect(res.status(), `GET ${path}`).toBe(200)
  return ((await res.json()) as { data: T }).data
}
const overviewOf = (page: Page, t: DataType): Promise<OverviewDto> => api<OverviewDto>(page, `/api/downstream/upload-rules?dataType=${t}`)
const versionsOf = async (page: Page, t: DataType): Promise<VersionDto[]> => (await api<{ items: VersionDto[] }>(page, `/api/downstream/upload-rules/versions?dataType=${t}&pageSize=50`)).items
const dimensionsOf = (page: Page, t: DataType): Promise<DimensionsDto> => api<DimensionsDto>(page, `/api/downstream/upload-rules/dimensions?dataType=${t}`)
const plain = (list: ConditionDto[]): Pick<ConditionDto, 'mode' | 'dim' | 'op' | 'values'>[] => list.map(({ mode, dim, op, values }) => ({ mode, dim, op, values }))

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function login(page: Page, account: string): Promise<void> {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
}
async function openAs(page: Page, account: string): Promise<void> {
  await login(page, account)
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('上传条件规则')
  await expect(block(page, 'rules').locator('.el-loading-mask')).toHaveCount(0)
  await expect(block(page, 'history').locator('.el-loading-mask')).toHaveCount(0)
}

const block = (page: Page, name: string): Locator => page.locator(`[data-block="${name}"]`)
const role = (page: Page, name: string): Locator => page.locator(`[data-role="${name}"]`)
const conditions = (page: Page): Locator => block(page, 'rules').locator('[data-role="condition"]')
const historyRows = (page: Page): Locator => block(page, 'history').locator('.el-table__body tr.el-table__row')
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const headButton = (page: Page, name: string): Locator => page.locator('.stp-page-head .actions').getByRole('button', { name, exact: true })
const messageBox = (page: Page): Locator => page.locator('.el-message-box')
const typeTab = (page: Page, name: string): Locator => block(page, 'overview').locator('.el-radio-button', { hasText: name })
const dropdownItems = (page: Page): Locator => page.locator('.el-select-dropdown:visible .el-select-dropdown__item')

/** 页面上的时间写法：2026-12-04 00:00（东八区） */
const shown = (iso: string): string => `${iso.slice(0, 10)} ${iso.slice(11, 16)}`
/** 东八区的明天，YYYY-MM-DD */
function tomorrow(): string {
  const t = new Date(Date.now() + 8 * 3600_000 + 24 * 3600_000)
  return t.toISOString().slice(0, 10)
}

/** 打开“试算预览与保存”，等后端的试算结果回来；返回窗口和后端给的结果 */
async function openTrial(page: Page): Promise<{ dlg: Locator; trial: TrialDto }> {
  const answered = page.waitForResponse((r) => new URL(r.url()).pathname === '/api/downstream/upload-rules/draft/trial')
  await headButton(page, '试算并保存').click()
  const res = await answered
  expect(res.status(), '试算接口').toBe(200)
  const dlg = dialog(page, '试算预览与保存')
  await expect(dlg.locator('[data-role="changes"]')).toBeVisible()
  return { dlg, trial: ((await res.json()) as { data: TrialDto }).data }
}

/** 试算窗口上：写明现在算不了，一个数都不显示 */
async function expectUnavailable(dlg: Locator, trial: TrialDto): Promise<void> {
  expect(trial.impact.available, '后端：影响算不了').toBe(false)
  expect(trial.impact.unavailableReason).toBe('NO_DATA_SOURCE')
  expect(trial.impact.steel, '算不了时后端不给钢材的数').toBeUndefined()
  expect(trial.impact.nonSteel, '算不了时后端不给非钢材的数').toBeUndefined()
  expect(trial.noData.available, '后端：无数据日算不了').toBe(false)
  for (const key of ['salesDays', 'inventoryDays', 'bothDays', 'dueDays', 'bothDueDays']) expect(trial.noData[key], `算不了时后端不给 ${key}`).toBeUndefined()

  await expect(dlg.locator('[data-role="impact-unavailable"]')).toContainText('现在算不了')
  await expect(dlg.locator('[data-role="impact-unavailable"]')).toContainText('这不是“0 条”')
  await expect(dlg.locator('[data-role="impact-unavailable"]')).toContainText('规则照样可以保存')
  if (trial.noData.hidden !== true) await expect(dlg.locator('[data-role="no-data-unavailable"]')).toContainText('现在算不了')
  await expect(dlg.locator('[data-role="impact-stats"], [data-role="impact-text"], [data-role="steel-table"], [data-role="non-steel-table"], [data-role="no-data"], .big-num, table')).toHaveCount(0)
  /* 不显示成 0，也不显示成通过 */
  await expect(dlg.locator('.el-dialog__body')).not.toContainText(/0\s*条、|不影响报送达标/)
}

/** 第二步选生效时间、填变更说明、确认；返回“已生成新版本”那一步的窗口 */
async function saveAs(dlg: Locator, timing: '次日' | '立即', note: string): Promise<void> {
  await dlg.getByRole('button', { name: '下一步：选择生效时间' }).click()
  await expect(dlg.locator('.el-radio.is-checked')).toContainText('次日 00:00 生效')
  /* 算不了的时候不知道上传量减少多少：不提醒更新覆盖声明 */
  await expect(dlg.locator('[data-role="cover-tip"]')).toHaveCount(0)
  if (timing === '立即') await dlg.locator('.el-radio', { hasText: '立即生效' }).click()
  await dlg.locator('textarea').fill(note)
  await dlg.getByRole('button', { name: '确认并生成新版本' }).click()
}

test.describe.configure({ mode: 'serial' })

test.describe('上传条件规则 · 联调', () => {
  test('开始时这家企业没有规则：页面写明全量上传、没有版本；能用的条件、来源系统和后端给的一样', async ({ page }) => {
    await openAs(page, 'dn_admin')

    for (const t of ['SALES', 'INVENTORY'] as const) {
      const o = await overviewOf(page, t)
      expect([o.effective, o.pending, o.draft], `${t}：开始时后端不应该有这家企业的规则（有的话先 e2e/live/upload-rules.live.sh clean，或者是别人的数据）`).toEqual([undefined, undefined, undefined])
      expect(await versionsOf(page, t)).toEqual([])
    }

    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['规则模板', '添加条件', '试算并保存'])
    await expect(headButton(page, '试算并保存')).toBeDisabled()
    await expect(role(page, 'version')).toContainText('销售规则还没有保存过，现在是全量上传')
    await expect(role(page, 'pending')).toHaveCount(0)
    await expect(role(page, 'rules-empty')).toContainText('未设置任何条件：销售数据全量上传。')
    await expect(role(page, 'history-empty')).toContainText('销售规则还没有保存过版本')
    await expect(conditions(page)).toHaveCount(0)
    await expect(role(page, 'filtered')).toHaveText('—')

    /* 来源系统：后端有几个列几个；一个都没有时写明 */
    const grains = (await api<{ items: { sourceSystem: string }[] }>(page, '/api/downstream/upload-settings/grain?env=PROD')).items
    await expect(block(page, 'overview').locator('[data-source]')).toHaveCount(grains.length)
    await expect(role(page, 'no-sources')).toHaveCount(grains.length ? 0 : 1)

    /* 能用的条件是后端给的：销售 18 个，库存 14 个（没有流向地、客户类型、单笔吨位、单笔数量） */
    const sales = await dimensionsOf(page, 'SALES')
    expect(sales.items).toHaveLength(18)
    await headButton(page, '添加条件').click()
    const dlg = dialog(page, '添加条件')
    await dlg.locator('[data-role="dim"]').click()
    await expect(dropdownItems(page)).toHaveCount(sales.items.length)
    await page.keyboard.press('Escape')

    /* 窗口默认停在“只上传 · 大类”。大类的可选项来自企业画像的选项接口：取得到就和后端给的一样，取不到就改成自己填编码 */
    const listing = await page.request.get('/api/downstream/listing/options')
    if (listing.status() === 200) {
      const categories = ((await listing.json()) as { data: { categories: { name: string }[] } }).data.categories
      console.log(`企业画像的选项接口取得到：大类 ${categories.length} 个`)
      expect(categories.length).toBeGreaterThan(0)
      await dlg.locator('[data-role="values"]').click()
      await expect(dropdownItems(page)).toHaveText(categories.map((c) => c.name))
      await page.keyboard.press('Escape')
      await expect(dlg.locator('[data-role="free-entry"]')).toHaveCount(0)
    } else {
      console.log(`企业画像的选项接口取不到（${listing.status()}）：大类改成自己填编码`)
      await expect(dlg.locator('[data-role="free-entry"]')).toBeVisible()
    }
    await dlg.getByRole('button', { name: '取消' }).click()

    await typeTab(page, '库存数据规则').click()
    const stock = await dimensionsOf(page, 'INVENTORY')
    expect(stock.items).toHaveLength(14)
    await expect(role(page, 'version')).toContainText('库存规则还没有保存过，现在是全量上传')
    await headButton(page, '添加条件').click()
    await dlg.locator('[data-role="dim"]').click()
    await expect(dropdownItems(page)).toHaveCount(stock.items.length)
    await expect(dropdownItems(page).filter({ hasText: /流向地|客户类型|单笔/ })).toHaveCount(0)
  })

  test('添加两个条件：草稿存在后端，页面上列的和后端的一样；只上传的排在排除的前面', async ({ page }) => {
    await openAs(page, 'dn_admin')

    await headButton(page, '添加条件').click()
    const dlg = dialog(page, '添加条件')
    await dlg.locator('.el-radio-button', { hasText: '排除（黑名单）' }).click()
    await dlg.locator('[data-role="dim"]').click()
    await dropdownItems(page).filter({ hasText: /^单笔吨位上下限$/ }).click()
    await dlg.locator('.el-radio', { hasText: '大于' }).click()
    await dlg.locator('.el-input-number input').fill('500')
    await dlg.locator('.el-dialog__title').click()
    await expect(dlg.locator('[data-role="preview"]')).toHaveText('排除：单笔吨位 大于 500 吨')
    await dlg.getByRole('button', { name: '添加到规则' }).click()
    await expect(dlg).toBeHidden()
    await expect(page.locator('.el-message').first()).toContainText('条件已添加到规则草稿，保存前需试算')
    await expect(conditions(page)).toHaveCount(1)

    /* 客户类型的可选值是后端的上传条件接口自己给的 */
    const type = (await dimensionsOf(page, 'SALES')).items.find((d) => d.dim === 'CUSTOMER_TYPE')
    expect(type?.options?.length, '后端给了客户类型的可选值').toBeGreaterThan(0)
    const option = type!.options![0]!
    await headButton(page, '添加条件').click()
    await dlg.locator('[data-role="dim"]').click()
    await dropdownItems(page).filter({ hasText: /^客户类型$/ }).click()
    await dlg.locator('[data-role="values"]').click()
    await expect(dropdownItems(page)).toHaveText(type!.options!.map((o) => o.label))
    await dropdownItems(page).filter({ hasText: new RegExp(`^${option.label}$`) }).click()
    await page.keyboard.press('Escape')
    await expect(dlg.locator('[data-role="preview"]')).toContainText(`只上传：客户类型`)
    await expect(dlg.locator('[data-role="preview"]')).toContainText(option.label)
    await dlg.getByRole('button', { name: '添加到规则' }).click()
    await expect(dlg).toBeHidden()

    await expect(conditions(page)).toHaveCount(2)
    await expect(conditions(page).nth(0)).toContainText('只上传：')
    await expect(conditions(page).nth(0).locator('.chip')).toHaveText(['客户类型', option.label])
    await expect(conditions(page).nth(1)).toContainText('排除：')
    await expect(conditions(page).nth(1).locator('.chip')).toHaveText(['单笔吨位', '500 吨'])
    await expect(block(page, 'rules').locator('.natural-rule.added')).toHaveCount(2)
    await expect(role(page, 'dirty-tip')).toContainText('有未保存的修改：销售规则新增 2 个条件。')
    await expect(headButton(page, '试算并保存')).toBeEnabled()

    const o = await overviewOf(page, 'SALES')
    expect(o.draft?.status).toBe('DRAFT')
    expect(o.draft?.trialed, '还没有试算').toBe(false)
    expect(plain(o.draft!.conditions)).toEqual([
      { mode: 'INCLUDE', dim: 'CUSTOMER_TYPE', op: 'IN', values: [option.value] },
      { mode: 'EXCLUDE', dim: 'LINE_WEIGHT', op: 'GT', values: ['500'] },
    ])
    expect(o.draftAdded).toHaveLength(2)
    expect(o.effective).toBeUndefined()
  })

  test('试算：后端现在算不了，页面写明“现在算不了”和原因，不显示成 0，也不显示成通过', async ({ page }) => {
    await openAs(page, 'dn_admin')
    await expect(conditions(page)).toHaveCount(2)

    const { dlg, trial } = await openTrial(page)
    expect(trial.added).toHaveLength(2)
    await expect(dlg.locator('[data-role="changes"]')).toContainText('＋ 新增条件：排除 单笔吨位 大于 500 吨')
    await expectUnavailable(dlg, trial)
    await expect(dlg.getByRole('button', { name: '下一步：选择生效时间' })).toBeEnabled()
    await dlg.getByRole('button', { name: '取消' }).click()

    expect((await overviewOf(page, 'SALES')).draft?.trialed, '后端记下了“试算过”').toBe(true)
  })

  test('保存成次日 00:00 生效：生成待生效的 v1，生效前页面不让再改', async ({ page }) => {
    await openAs(page, 'dn_admin')
    const { dlg, trial } = await openTrial(page)
    await expectUnavailable(dlg, trial)
    await saveAs(dlg, '次日', `${NOTE_PREFIX}次日生效`)

    const at = `${tomorrow()} 00:00`
    await expect(dlg.locator('.el-result__title')).toHaveText('已生成新版本 v1')
    await expect(dlg.locator('.el-result__subtitle')).toHaveText(`新版本将于 ${at} 生效，在此之前仍是全量上传`)
    await dlg.getByRole('button', { name: '完成' }).click()

    const o = await overviewOf(page, 'SALES')
    expect([o.pending?.versionNo, o.pending?.status, o.draft, o.effective]).toEqual([1, 'PENDING', undefined, undefined])
    expect(shown(o.pending!.effectiveAt!)).toBe(at)
    expect(o.pending!.changeNote ?? o.pending!.changeSummary).toContain(`${NOTE_PREFIX}次日生效`)

    await expect(role(page, 'pending')).toContainText(`v1 待生效，将于 ${at} 生效`)
    await expect(role(page, 'version')).toContainText('销售规则还没有保存过，现在是全量上传')
    await expect(role(page, 'locked-tip')).toContainText('在此之前仍是全量上传。要再修改销售规则，先在版本历史里撤销它。')
    await expect(headButton(page, '添加条件')).toBeDisabled()
    await expect(headButton(page, '试算并保存')).toBeDisabled()
    await expect(role(page, 'remove').first()).toBeDisabled()
    /* 算不了的时候不知道覆盖范围变了多少：不出提醒 */
    await expect(role(page, 'cover-alert')).toHaveCount(0)
    await expect(conditions(page)).toHaveCount(2)
    await expect(historyRows(page)).toHaveCount(1)
    const cells = historyRows(page).nth(0).locator('td')
    await expect(cells.nth(0)).toHaveText('v1')
    await expect(cells.nth(1)).toContainText(ADMIN_NAME)
    await expect(cells.nth(3)).toHaveText(at)
    await expect(cells.nth(4)).toContainText(`${NOTE_PREFIX}次日生效`)
    await expect(cells.nth(5)).toHaveText('待生效')
    await expect(cells.nth(6)).toHaveText('撤销')
  })

  test('撤销待生效的版本：内容回到草稿，版本历史里没有它了', async ({ page }) => {
    await openAs(page, 'dn_admin')
    await historyRows(page).nth(0).getByRole('button', { name: '撤销' }).click()
    await expect(messageBox(page)).toContainText('撤销后 v1 不会生效，继续全量上传。')
    await messageBox(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(page.locator('.el-message').first()).toContainText('v1 已撤销')

    await expect(role(page, 'pending')).toHaveCount(0)
    await expect(role(page, 'locked-tip')).toHaveCount(0)
    await expect(role(page, 'history-empty')).toBeVisible()
    await expect(conditions(page)).toHaveCount(2)
    await expect(role(page, 'dirty-tip')).toContainText('销售规则新增 2 个条件')
    await expect(headButton(page, '添加条件')).toBeEnabled()

    const o = await overviewOf(page, 'SALES')
    expect([o.pending, o.draft?.status, o.draft?.conditions.length]).toEqual([undefined, 'DRAFT', 2])
    expect(await versionsOf(page, 'SALES')).toEqual([])
  })

  test('立即生效：成为当前生效版本；撤销过的版本号不重用', async ({ page }) => {
    await openAs(page, 'dn_admin')
    const { dlg, trial } = await openTrial(page)
    await expectUnavailable(dlg, trial)
    await saveAs(dlg, '立即', `${NOTE_PREFIX}立即生效`)
    await expect(dlg.locator('.el-result__title')).toHaveText('已生成新版本 v2')
    await expect(dlg.locator('.el-result__subtitle')).toHaveText('新版本已立即生效')
    await dlg.getByRole('button', { name: '完成' }).click()

    const o = await overviewOf(page, 'SALES')
    expect([o.effective?.versionNo, o.effective?.status, o.pending, o.draft]).toEqual([2, 'ACTIVE', undefined, undefined])
    await expect(role(page, 'version')).toContainText('v2')
    await expect(role(page, 'version')).toContainText(`生效时间 ${shown(o.effective!.effectiveAt!)} · 修改人 ${ADMIN_NAME}`)
    await expect(role(page, 'pending')).toHaveCount(0)
    await expect(role(page, 'dirty-tip')).toHaveCount(0)
    await expect(block(page, 'rules').locator('.natural-rule.added')).toHaveCount(0)
    await expect(historyRows(page)).toHaveCount(1)
    await expect(historyRows(page).nth(0).locator('td').nth(0)).toHaveText('v2')
    await expect(historyRows(page).nth(0).locator('td').nth(4)).toContainText(`${NOTE_PREFIX}立即生效`)
    await expect(historyRows(page).nth(0).locator('td').nth(5)).toHaveText('生效中')
    await expect(historyRows(page).nth(0).locator('td').nth(6)).toHaveText('—')
  })

  test('删掉一个条件再立即生效：上一版变成已失效；回滚只生成草稿，放弃修改以后和现在执行的一样', async ({ page }) => {
    await openAs(page, 'dn_admin')
    await conditions(page).nth(1).locator('[data-role="remove"]').click()
    await expect(conditions(page)).toHaveCount(1)
    await expect(role(page, 'dirty-tip')).toContainText('销售规则移除 1 个条件')

    const { dlg, trial } = await openTrial(page)
    expect([trial.added.length, trial.removed.length]).toEqual([0, 1])
    await expect(dlg.locator('[data-role="changes"]')).toContainText('－ 移除条件：排除 单笔吨位 大于 500 吨')
    await expect(dlg.locator('[data-role="removed-tip"]')).toContainText('移除条件会放宽上传范围')
    await expectUnavailable(dlg, trial)
    await saveAs(dlg, '立即', `${NOTE_PREFIX}去掉吨位`)
    await expect(dlg.locator('.el-result__title')).toHaveText('已生成新版本 v3')
    await dlg.getByRole('button', { name: '完成' }).click()

    await expect(role(page, 'version')).toContainText('v3')
    await expect(historyRows(page).locator('td:first-child')).toHaveText(['v3', 'v2'])
    await expect(historyRows(page).nth(0).locator('td').nth(5)).toHaveText('生效中')
    await expect(historyRows(page).nth(1).locator('td').nth(5)).toHaveText('已失效')
    expect((await versionsOf(page, 'SALES')).map((v) => [v.versionNo, v.status])).toEqual([[3, 'ACTIVE'], [2, 'RETIRED']])

    await historyRows(page).nth(1).getByRole('button', { name: '回滚到此版本' }).click()
    await expect(messageBox(page).locator('.el-message-box__title')).toHaveText('回滚到 v2')
    await expect(messageBox(page)).toContainText('草稿试算并保存以后才生成新版本、才会生效。')
    await messageBox(page).getByRole('button', { name: '确认回滚' }).click()
    await expect(page.locator('.el-message').first()).toContainText('已按 v2 的内容生成草稿，请试算后保存')
    await expect(conditions(page)).toHaveCount(2)
    await expect(role(page, 'dirty-tip')).toContainText('销售规则新增 1 个条件')
    await expect(role(page, 'version')).toContainText('v3')
    await expect(historyRows(page)).toHaveCount(2)
    let o = await overviewOf(page, 'SALES')
    expect([o.effective?.versionNo, o.draft?.status, o.draft?.rollbackOfVersionNo, o.draft?.conditions.length]).toEqual([3, 'DRAFT', 2, 2])

    await block(page, 'rules').getByRole('button', { name: '放弃修改' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已放弃未保存的修改')
    await expect(conditions(page)).toHaveCount(1)
    await expect(role(page, 'dirty-tip')).toHaveCount(0)
    await expect(headButton(page, '试算并保存')).toBeDisabled()
    o = await overviewOf(page, 'SALES')
    expect([o.effective?.versionNo, o.draftAdded.length, o.draftRemoved.length]).toEqual([3, 0, 0])
    expect((await versionsOf(page, 'SALES')).map((v) => v.versionNo)).toEqual([3, 2])
  })

  test('库存规则是单独的一套：销售规则保存了三次，库存规则还是没有保存过', async ({ page }) => {
    await openAs(page, 'dn_admin')
    await expect(role(page, 'version')).toContainText('v3')
    await typeTab(page, '库存数据规则').click()
    await expect(role(page, 'version')).toContainText('库存规则还没有保存过，现在是全量上传')
    await expect(role(page, 'rules-empty')).toContainText('未设置任何条件：库存数据全量上传。')
    await expect(role(page, 'history-empty')).toContainText('库存规则还没有保存过版本')
    const o = await overviewOf(page, 'INVENTORY')
    expect([o.effective, o.pending, o.draft]).toEqual([undefined, undefined, undefined])
  })

  test('数据管理员也能改；接口对接员只能看；只读成员没有这个页面的权限', async ({ page }) => {
    await openAs(page, 'dn_data')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['规则模板', '添加条件', '试算并保存'])
    await expect(headButton(page, '添加条件')).toBeEnabled()
    await expect(conditions(page)).toHaveCount(1)
    await expect(role(page, 'remove')).toHaveCount(1)
    await expect(historyRows(page).nth(1).getByRole('button', { name: '回滚到此版本' })).toBeEnabled()

    await page.context().clearCookies()
    await openAs(page, 'dn_integrator')
    await expect(role(page, 'version')).toContainText('v3')
    await expect(conditions(page)).toHaveCount(1)
    await expect(page.locator('.stp-page-head .actions button')).toHaveCount(0)
    await expect(role(page, 'readonly-tip')).toBeVisible()
    await expect(role(page, 'remove')).toHaveCount(0)
    await expect(block(page, 'templates')).toHaveCount(0)
    await expect(historyRows(page).locator('td:first-child')).toHaveText(['v3', 'v2'])
    await expect(block(page, 'history').locator('button')).toHaveCount(0)

    await page.context().clearCookies()
    await login(page, 'dn_readonly')
    await expectPath(page, '/403')
  })
})
