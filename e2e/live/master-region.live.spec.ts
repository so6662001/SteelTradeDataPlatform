/* PG-O08 地区与仓库：对着真实接口跑（联调）。前端不开 mock、用后端会话，接口转给一个已经起好的 sdp-biz-api。
 *
 * 怎么跑（要先自己把 sdp-biz-api 起好，连着测试环境的数据库，身份端口用本地替身）：
 *   E2E_LIVE=http://127.0.0.1:19081 pnpm exec playwright test --project=live
 * 不设 E2E_LIVE 时没有这一组用例，pnpm check 不会跑到它。
 *
 * 会往数据库写什么：
 * - 业务库里两个标准仓库（名称以 E2E-T-M1-15- 开头，放在三沙市 460300，后端自己的测试用的是别的市）、它们的别名和变更日志。
 *   没有删除仓库的接口：用例结束时把还启用着的停用掉；要删干净见 e2e/README.md“对着真实接口跑”。
 * - 审计库里每次登录、每次变更各一条（审计只能追加，删不了）。
 * 行政区划的同步只走到“比对”这一步，不点“确认生效”：生效会改全平台共用的行政区划字典。 */
import { test as base, type APIResponse, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('admin', 'master-region')
const PREFIX = 'E2E-T-M1-15-'
/* 每次跑用不同的名字：同一个地级市里名称和别名不能重复，停用、合并过的也占着 */
const RUN = Date.now().toString(36)
const CITY = { province: '海南省', name: '三沙市', code: '460300' }
const A = { name: `${PREFIX}甲库-${RUN}`, renamed: `${PREFIX}甲库改名-${RUN}`, address: `永兴岛联调路 1 号（${RUN}）`, alias: `${PREFIX}甲别名-${RUN}`, alias2: `${PREFIX}甲别名二-${RUN}` }
const B = { name: `${PREFIX}乙库-${RUN}`, address: `赵述岛测试大道 2 号（${RUN}）`, alias: `${PREFIX}乙别名-${RUN}` }

/* 和 support/fixtures.ts 一样盯着页面：脚本报错、控制台 error、失败的请求都算用例失败。
 * 不同的一点：这里有故意让后端拒绝的操作（同市重名），用例先把预料中的那一条登记进 expected，别的照样算失败。 */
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
interface WarehouseDto {
  warehouseId: string
  warehouseCode: string
  name: string
  address: string
  cityCode: string
  districtCode: string | null
  aliases: string[]
  status: string
  mergedIntoId?: string | null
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
/** 后端里名字带固定前缀的仓库（以前几次跑留下的也在里面）。不给状态时是启用和停用的，不含已合并的 */
const prefixed = async (page: Page, status?: string): Promise<WarehouseDto[]> =>
  (await api<{ items: WarehouseDto[] }>(page, `/api/biz/admin/warehouses?regionCode=${CITY.code}&keyword=${encodeURIComponent(PREFIX)}&pageSize=100${status ? `&status=${status}` : ''}`)).items
/** 这一次跑建的 */
const myWarehouses = async (page: Page, status?: string): Promise<WarehouseDto[]> => (await prefixed(page, status)).filter((w) => w.name.endsWith(`-${RUN}`))
const byName = async (page: Page, name: string, status?: string): Promise<WarehouseDto> => {
  const found = (await myWarehouses(page, status)).filter((w) => w.name === name)
  expect(found, `后端里名称是 ${name} 的仓库`).toHaveLength(1)
  return found[0]!
}

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function login(page: Page, account: string): Promise<void> {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
}
async function openAs(page: Page, account: string): Promise<void> {
  await login(page, account)
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('地区与仓库')
  await expect(page.locator('.rg-tree .el-tree-node').first()).toBeVisible()
}

const treeNode = (page: Page, name: string): Locator => page.locator('.rg-tree .el-tree-node__content').filter({ has: page.locator(`.node > span:text-is("${name}")`) })
const pane = (page: Page): Locator => page.locator('.rg-wrap > div').last()
const warehouseRow = (page: Page, name: string): Locator => pane(page).locator('.el-table__body tr.el-table__row').filter({ has: page.locator(`.wh-name b:text-is("${name}")`) })
const card = (page: Page, title: string): Locator => page.locator('.stp-content .card').filter({ has: page.locator('.card-title > span', { hasText: title }) })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const stat = (page: Page, label: string): Locator => page.locator('.grid.c5 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const description = (page: Page, label: string): Locator => pane(page).locator('.el-descriptions__label', { hasText: new RegExp(`^${label}$`) }).locator('xpath=following-sibling::td[1]')
const firstLog = (page: Page): Locator => card(page, '变更日志').locator('.el-table__body tr.el-table__row').first()

async function selectCity(page: Page): Promise<void> {
  await treeNode(page, CITY.province).click()
  await treeNode(page, CITY.name).click()
  await expect(pane(page).locator('.card-title > span').first()).toContainText(`${CITY.province} · ${CITY.name}`)
  await expect(description(page, '行政区划代码')).toHaveText(CITY.code)
}

async function pickCity(page: Page, dlg: Locator): Promise<void> {
  await dlg.locator('.el-cascader').click()
  const panel = page.locator('.el-cascader__dropdown:visible')
  await panel.locator('.el-cascader-menu').nth(0).locator('.el-cascader-node__label', { hasText: new RegExp(`^${CITY.province}$`) }).click()
  await panel.locator('.el-cascader-menu').nth(1).locator('.el-cascader-node').filter({ has: page.locator(`.el-cascader-node__label:text-is("${CITY.name}")`) }).locator('.el-radio').click()
  await dlg.locator('.el-dialog__title').click()
  await expect(panel).toBeHidden()
  await expect(dlg.locator('.el-cascader input')).toHaveValue(`${CITY.province} / ${CITY.name}`)
}

async function createWarehouse(page: Page, w: { name: string; address: string; alias: string }): Promise<void> {
  await pane(page).getByRole('button', { name: '新增' }).click()
  const dlg = dialog(page, '新增标准仓库')
  await dlg.getByPlaceholder('如：苏州望亭库').fill(w.name)
  await pickCity(page, dlg)
  await dlg.getByPlaceholder('街道、门牌').fill(w.address)
  const alias = dlg.getByPlaceholder('输入后回车添加')
  await alias.fill(w.alias)
  await alias.press('Enter')
  await dlg.getByRole('button', { name: '保存' }).click()
  await expect(page.locator('.el-message', { hasText: '标准仓库已新增' })).toBeVisible()
  await expect(dlg).toBeHidden()
}

/** 销售大区说明里的门槛 k 是从参数中心取的：这个人看得到披露参数就写真实的值，看不到就只写名称，不编一个数。
 * 后端现在给主数据管理员的参数清单里没有披露参数（只有“其他参数”一组），超级管理员有。 */
async function expectThreshold(page: Page): Promise<boolean> {
  const params = await api<{ items: { code: string; value: string }[] }>(page, '/api/biz/params')
  const k = params.items.find((p) => p.code === 'disclosure.k')
  await expect(card(page, '上游自定义销售大区').locator('.tip-box')).toContainText(k ? `k = ${k.value} 门槛` : '最小贡献企业数门槛')
  return k !== undefined
}

test.describe.configure({ mode: 'serial' })

test.describe('地区与仓库 · 真实接口', () => {
  test('主数据管理员：指标卡、行政区划树、地区详情、仓库列表和后端给的一致', async ({ page }) => {
    await openAs(page, 'op_master')

    const region = await api<{ provinceCount: number; cityCount: number; districtCount: number; version: string }>(page, '/api/biz/admin/region-summary')
    const wh = await api<{ total: number; enabledCount: number; suspectedCount: number; disabledCount: number; aliasCount: number; mappingRate: number | null; pendingMappingCount: number | null }>(page, '/api/biz/admin/warehouse-summary')
    const fmt = (n: number): string => n.toLocaleString('en-US')
    await expect(stat(page, '行政区划').locator('.value')).toHaveText(`${fmt(region.provinceCount)}省级`)
    await expect(stat(page, '行政区划').locator('.foot')).toHaveText(`地级 ${fmt(region.cityCount)}县级 ${fmt(region.districtCount)}版本 ${region.version}`)
    await expect(stat(page, '标准仓库').locator('.value')).toHaveText(`${fmt(wh.total)}个`)
    await expect(stat(page, '标准仓库').locator('.foot')).toHaveText(`启用 ${fmt(wh.enabledCount)}疑似重复 ${fmt(wh.suspectedCount)}停用 ${fmt(wh.disabledCount)}`)
    await expect(stat(page, '仓库别名').locator('.value')).toHaveText(`${fmt(wh.aliasCount)}个`)
    /* 后端这一批给 null 的数：页面不写 0 */
    expect(wh.mappingRate).toBeNull()
    expect(wh.pendingMappingCount).toBeNull()
    await expect(stat(page, '仓库别名').locator('.foot')).toHaveText('仓库映射率 暂无')
    await expect(stat(page, '仓库映射待确认').locator('.value')).toHaveText('—项')

    /* 树的第一层就是后端的省级，顺序也一样；打开时选中第一个 */
    const provinces = await api<{ items: { regionCode: string; name: string }[] }>(page, '/api/biz/admin/regions?maxLevel=1')
    expect(provinces.items.length).toBe(region.provinceCount)
    /* 第一个省级打开时是展开的，它下面的地级也在树里：按代码只挑省级的（后四位是 0） */
    const shownProvinces = (): Promise<string[]> =>
      page.locator('.rg-tree .el-tree-node__content .node').evaluateAll((nodes) => nodes.map((n) => (n.textContent || '').replace(/\s+/g, '')).filter((t) => /\d{2}0000$/.test(t)))
    await expect.poll(shownProvinces).toEqual(provinces.items.map((p) => `${p.name}${p.regionCode}`))
    await expect(description(page, '行政区划代码')).toHaveText(provinces.items[0]!.regionCode)

    await selectCity(page)
    const detail = await api<{ warehouseCount: number; enterpriseCount: number | null; level: string; parentName: string }>(page, `/api/biz/admin/regions/${CITY.code}`)
    await expect(description(page, '层级')).toHaveText('地级')
    await expect(description(page, '上级')).toHaveText(detail.parentName)
    await expect(description(page, '标准仓库数')).toHaveText(`${detail.warehouseCount} 个`)
    expect(detail.enterpriseCount).toBeNull()
    await expect(description(page, '在该地区有仓库的企业数')).toHaveText('暂无')

    const list = await api<{ items: WarehouseDto[] }>(page, `/api/biz/admin/warehouses?regionCode=${CITY.code}&pageSize=50`)
    const names = pane(page).locator('.el-table__body tr.el-table__row .wh-name b')
    if (list.items.length === 0) await expect(pane(page).locator('.empty-block')).toContainText('所选地区暂无标准仓库')
    else await expect(names).toHaveText(list.items.map((w) => w.name))

    /* 后端里现在没有的两块：表是空的，说明原因 */
    await expect(card(page, '仓库映射待确认队列')).toContainText('企业的仓库映射还没有上线')
    await expect(card(page, '上游自定义销售大区')).toContainText('上游的自定义销售大区还没有上线')
    await expectThreshold(page)
  })

  test('主数据管理员：新增两个仓库，落库', async ({ page, expected }) => {
    await openAs(page, 'op_master')
    await selectCity(page)
    const before = await api<{ total: number; aliasCount: number }>(page, '/api/biz/admin/warehouse-summary')

    await createWarehouse(page, A)
    await createWarehouse(page, B)

    const a = await byName(page, A.name)
    expect(a).toMatchObject({ cityCode: CITY.code, districtCode: null, address: A.address, status: 'enabled' })
    expect(a.aliases).toEqual([A.alias])
    expect(a.warehouseCode).toMatch(new RegExp(`^WH-${CITY.code}-\\d{3}$`))
    const b = await byName(page, B.name)
    expect(b).toMatchObject({ address: B.address, status: 'enabled', aliases: [B.alias] })

    /* 页面上：列表里有这两行，编码是后端给的；指标卡跟着后端变；变更日志第一行是刚才的新增 */
    await expect(warehouseRow(page, A.name).locator('td').first()).toHaveText(`${A.name}${a.warehouseCode}`)
    await expect(warehouseRow(page, B.name).locator('td').nth(1)).toHaveText(B.address)
    const after = await api<{ total: number; aliasCount: number }>(page, '/api/biz/admin/warehouse-summary')
    expect(after.total).toBe(before.total + 2)
    await expect(stat(page, '标准仓库').locator('.value')).toHaveText(`${after.total.toLocaleString('en-US')}个`)
    await expect(firstLog(page)).toContainText(B.name)
    await expect(firstLog(page)).toContainText('新增标准仓库')

    /* 同市重名：后端拒绝（3603），页面把后端的话原样提示出来，弹窗留着 */
    expected.push('POST /api/biz/admin/warehouses 409')
    await pane(page).getByRole('button', { name: '新增' }).click()
    const dlg = dialog(page, '新增标准仓库')
    await dlg.getByPlaceholder('如：苏州望亭库').fill(A.alias)
    await pickCity(page, dlg)
    const rejected = page.waitForResponse((r) => r.url().endsWith('/api/biz/admin/warehouses') && r.request().method() === 'POST')
    await dlg.getByRole('button', { name: '保存' }).click()
    expect((await body<null>(await rejected)).code).toBe(3603)
    await expect(page.locator('.el-message', { hasText: `同一个地级市里“${A.alias}”已经是“${A.name}”的别名` })).toBeVisible()
    await expect(dlg).toBeVisible()
    await dlg.getByRole('button', { name: '取消' }).click()
  })

  test('主数据管理员：改名、加别名、停用、再启用，落库', async ({ page }) => {
    await openAs(page, 'op_master')
    await selectCity(page)
    const a = await byName(page, A.name)

    await warehouseRow(page, A.name).getByRole('button', { name: '编辑' }).click()
    const dlg = dialog(page, `编辑标准仓库 · ${a.warehouseCode}`)
    await expect(dlg.locator('.el-cascader input')).toBeDisabled()
    await expect(dlg.locator('.el-cascader input')).toHaveValue(`${CITY.province} / ${CITY.name}`)
    await dlg.getByPlaceholder('如：苏州望亭库').fill(A.renamed)
    const alias = dlg.getByPlaceholder('输入后回车添加')
    await alias.fill(A.alias2)
    await alias.press('Enter')
    await dlg.getByText('停用', { exact: true }).click()
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(page.locator('.el-message', { hasText: '标准仓库已更新' })).toBeVisible()

    /* 后端：名称改了，旧名称留作别名，状态是停用 */
    const disabled = await byName(page, A.renamed, 'disabled')
    expect(disabled.warehouseId).toBe(a.warehouseId)
    expect(disabled.status).toBe('disabled')
    expect([...disabled.aliases].sort()).toEqual([A.alias, A.alias2, A.name].sort())
    const row = warehouseRow(page, A.renamed)
    await expect(row.locator('td').nth(3)).toHaveText('3')
    await expect(row.locator('.el-tag')).toHaveText('停用')
    await expect(warehouseRow(page, A.name)).toHaveCount(0)

    await row.getByRole('button', { name: '编辑' }).click()
    await dlg.getByText('启用', { exact: true }).click()
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(row.locator('.el-tag')).toHaveText('启用')
    expect((await byName(page, A.renamed)).status).toBe('enabled')
    await expect(firstLog(page)).toContainText(A.renamed)
  })

  test('主数据管理员：把乙库合并到甲库，落库', async ({ page }) => {
    await openAs(page, 'op_master')
    await selectCity(page)
    const a = await byName(page, A.renamed)
    const b = await byName(page, B.name)

    await warehouseRow(page, B.name).getByRole('button', { name: '合并' }).click()
    const dlg = dialog(page, '合并重复仓库')
    await expect(dlg.locator('.el-form-item').first()).toContainText(`${B.name}${b.warehouseCode}`)
    const confirm = dlg.getByRole('button', { name: '确认合并' })
    await expect(confirm).toBeDisabled()
    await dlg.locator('.el-select').click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item', { hasText: A.renamed }).click()
    /* 影响评估是后端算的：乙库的名称和一个别名迁过去，一共 2 个；后端给 null 的两个数写“暂无” */
    await expect(dlg.locator('.impact > div')).toHaveText(['受影响企业数暂无', '企业侧映射暂无', '历史数据量暂无', '别名迁移2 个'])
    await confirm.click()
    await expect(page.locator('.el-message', { hasText: '已合并，别名已迁移' })).toBeVisible()

    /* 后端：乙库是“已合并”，它的名称和别名到了甲库；默认的列表里没有它了 */
    /* 名称迁走以后按关键字搜不到它了，按标识查 */
    const merged = await api<WarehouseDto>(page, `/api/biz/admin/warehouses/${b.warehouseId}`)
    expect(merged).toMatchObject({ status: 'merged', mergedIntoId: a.warehouseId, aliases: [] })
    const target = await byName(page, A.renamed)
    expect(target.warehouseId).toBe(a.warehouseId)
    expect([...target.aliases].sort()).toEqual([A.alias, A.alias2, A.name, B.name, B.alias].sort())
    await expect(warehouseRow(page, B.name)).toHaveCount(0)
    await expect(warehouseRow(page, A.renamed).locator('td').nth(3)).toHaveText('5')
    await expect(firstLog(page)).toContainText('合并')
  })

  test('主数据管理员：同步行政区划只做到比对，不生效', async ({ page }) => {
    await openAs(page, 'op_master')
    const before = await api<{ provinceCount: number; cityCount: number; districtCount: number; version: string }>(page, '/api/biz/admin/region-summary')
    const syncsBefore = await api<{ items: { syncId: string }[] }>(page, '/api/biz/admin/region-syncs')

    await page.locator('.stp-page-head .actions button', { hasText: '同步行政区划' }).click()
    const dlg = dialog(page, '同步行政区划')
    await dlg.getByPlaceholder('如：2025').fill(`${PREFIX}${RUN}`)
    await dlg.getByPlaceholder('官方文件的名称和发布日期').fill('T-M1-15 联调，只比对，不生效')
    /* 一个字典里没有的县级代码，放在三沙市下面：比对结果应该是新增 1 个 */
    await dlg.locator('input[type=file]').setInputFiles({ name: 'regions.csv', mimeType: 'text/csv', buffer: Buffer.from(`代码,名称\n${CITY.code},${CITY.name}\n460321,联调用的县级\n`) })
    const compared = page.waitForResponse((r) => r.url().endsWith('/api/biz/admin/region-sync/preview'))
    await dlg.getByRole('button', { name: '比对' }).click()
    expect((await compared).status()).toBe(200)
    await expect(dlg.locator('.sync-counts')).toBeVisible()
    await expect(dlg.locator('.sync-counts > div').first()).toHaveText('新增1')
    await expect(dlg).toContainText('联调用的县级')
    await expect(dlg.getByRole('button', { name: '确认生效' })).toBeEnabled()
    /* 到这里为止：不点“确认生效” */
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(dlg).toBeHidden()

    expect(await api(page, '/api/biz/admin/region-summary')).toEqual(before)
    expect((await api<{ items: { syncId: string }[] }>(page, '/api/biz/admin/region-syncs')).items.map((s) => s.syncId)).toEqual(syncsBefore.items.map((s) => s.syncId))

    /* 区划变更记录：历次同步是后端里的那些批次 */
    await pane(page).getByRole('button', { name: '区划变更记录' }).click()
    await expect(dialog(page, '区划变更记录').locator('.el-table__body tr.el-table__row')).toHaveCount(syncsBefore.items.length)
  })

  test('超级管理员：也能操作', async ({ page }) => {
    await openAs(page, 'op_super')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['同步行政区划', '新增标准仓库'])
    expect(await expectThreshold(page), '超级管理员看得到披露门槛 k').toBe(true)
    await selectCity(page)
    await expect(warehouseRow(page, A.renamed).getByRole('button', { name: '编辑' })).toBeVisible()
  })

  test('运营专员：只读。页面没有改数据的按钮；直接调写接口被后端拒绝', async ({ page }) => {
    await openAs(page, 'op_operator')
    await expect(page.locator('.stp-page-head .actions button')).toHaveCount(0)
    await selectCity(page)
    await expect(warehouseRow(page, A.renamed)).toBeVisible()
    for (const name of ['新增', '编辑', '合并', '批量确认（0）']) await expect(page.locator('.stp-content').getByRole('button', { name, exact: true })).toHaveCount(0)

    const a = await byName(page, A.renamed)
    const denied: [string, APIResponse][] = [
      ['新增', await page.request.post('/api/biz/admin/warehouses', { data: { name: `${PREFIX}不该建出来-${RUN}`, cityCode: CITY.code, address: '' } })],
      ['修改', await page.request.post(`/api/biz/admin/warehouses/${a.warehouseId}`, { data: { name: a.name, address: a.address, aliases: a.aliases, status: 'disabled' } })],
      ['合并', await page.request.post(`/api/biz/admin/warehouses/${a.warehouseId}/merge`, { data: { targetId: a.warehouseId } })],
      ['比对', await page.request.post('/api/biz/admin/region-sync/preview', { data: { version: 'x', sourceNote: 'x', full: false, items: [] } })],
    ]
    for (const [what, res] of denied) {
      expect(res.status(), `${what}：HTTP 状态`).toBe(403)
      expect((await body<null>(res)).code, `${what}：错误码`).toBe(1102)
    }
    expect((await byName(page, A.renamed)).status).toBe('enabled')
    expect(await myWarehouses(page)).toHaveLength(1)
  })

  test('数据质量专员：没有这个页面的权限。进不来；读接口、写接口都被后端拒绝', async ({ page }) => {
    await login(page, 'op_quality')
    /* 前端按后端会话里的角色拦在外面：整页的“没有权限”，页面本身不加载，也不去调它的接口 */
    await expectPath(page, '/403')
    await expect(page.locator('body')).toContainText('没有权限')
    await expect(page.locator('body')).toContainText('当前身份不能访问这个页面')
    await expect(page.locator('.rg-wrap')).toHaveCount(0)

    for (const res of [
      await page.request.get('/api/biz/admin/warehouse-summary'),
      await page.request.get(`/api/biz/admin/warehouses?regionCode=${CITY.code}`),
      await page.request.get('/api/biz/admin/regions?maxLevel=1'),
      await page.request.post('/api/biz/admin/warehouses', { data: { name: `${PREFIX}不该建出来-${RUN}`, cityCode: CITY.code, address: '' } }),
    ]) {
      expect(res.status(), res.url()).toBe(403)
      expect((await body<null>(res)).code).toBe(1102)
    }
  })

  test('收尾：把名字带固定前缀、还启用着的仓库都停用', async ({ page }) => {
    await login(page, 'op_master')
    await expectPath(page, PATH)
    for (const w of await prefixed(page, 'enabled')) {
      const res = await page.request.post(`/api/biz/admin/warehouses/${w.warehouseId}`, { data: { name: w.name, address: w.address, aliases: w.aliases, status: 'disabled' } })
      expect(res.status(), `停用 ${w.name}`).toBe(200)
    }
    expect(await prefixed(page, 'enabled')).toHaveLength(0)
  })
})
