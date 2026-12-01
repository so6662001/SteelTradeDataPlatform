/* PG-O07 全品类主数据工作台（T-M1-13、T-M1-14）：对着真实接口跑（联调）。前端不开 mock、用后端会话，接口转给一个已经起好的 sdp-biz-api。
 *
 * 怎么跑（要先自己把 sdp-biz-api 起好，连着测试环境的数据库，身份端口用本地替身，见 e2e/README.md“对着真实接口跑”；
 * 这一页还要关掉主数据变更的生效任务：SDP_MASTERDATA_CHANGE_ACTIVATION_ENABLED=false）：
 *   E2E_LIVE=http://127.0.0.1:19086 pnpm exec playwright test --project=live master-category
 * 不设 E2E_LIVE 时没有这一组用例，pnpm check 不会跑到它。
 *
 * 只读的部分（品类树、品名详情、模板、统计维度、牌号、生产厂家与品牌、三份变更日志、规格归一规则、归一回补批次、
 * 分品类披露粒度、还没生效的变更单）：页面上的数、行、顺序和后端给的一致（期望值是用同一个登录态直接问后端得到的，不写死），
 * 后端给不出来的数页面写“—”、不写 0。库里现在有多少大类、品名、牌号、品牌只在开头核对一次。
 *
 * 往业务库写的是两条用例里的三张主数据变更单：统计维度模板少归属一个大类（存草稿、影响评估、提交复核、撤回、放弃），
 * 标准取值表加一个取值（存草稿、影响评估、放弃），新建方矩管规格合并组（提交复核、撤回、放弃）。提交了的变更原因以
 * E2E-T-M1-14- 开头，生效日期是页面默认的提交后第 7 日。放弃就是后端把这张单子删掉；都不走到复核通过，更不会生效，
 * 品类树、模板、取值表、合并组不变。用例中途失败时收尾会把自己这一轮留下的单子撤回并放弃。
 * 披露粒度只看不提交。审计库里每次登录各一条、变更单的每一步后端也各记一条（审计只能追加，删不了；没有去审计库里数）。 */
import { test as base, type APIResponse, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('admin', 'master-category')

/** 主数据管理员没有“防反推参数”的查看权限，取分品类披露粒度得 403（业务码 1102，OQ-202）；页面写“没有权限查看” */
const GRAIN_FORBIDDEN = 'GET /api/biz/disclosure/granularity 403'

/* 和 support/fixtures.ts 一样盯着页面：脚本报错、控制台 error、失败的请求都算用例失败。
 * tolerate 里写的是这条用例预料之中的失败请求（“方法 路径 状态码”写全）：这些不算失败，但必须真的出现过，
 * 没有出现同样算用例失败，免得放行了一个其实没有发生的请求 */
const test = base.extend<{ tolerate: string[]; watch: void }>({
  tolerate: [[], { option: true }],
  watch: [
    async ({ page, tolerate }, use) => {
      const problems: string[] = []
      const tolerated = new Set<string>()
      page.on('pageerror', (e) => problems.push(`页面脚本报错：${e.message}`))
      page.on('console', (m) => {
        if (m.type() === 'error' && !m.text().startsWith('Failed to load resource')) problems.push(`控制台 error：${m.text()}`)
      })
      page.on('response', (r) => {
        const url = new URL(r.url())
        if (r.status() < 400 || url.pathname === '/favicon.ico') return
        const line = `${r.request().method()} ${url.pathname} ${r.status()}`
        if (tolerate.includes(line)) tolerated.add(line)
        else problems.push(line)
      })
      page.on('requestfailed', (r) => {
        if (r.failure()?.errorText !== 'net::ERR_ABORTED') problems.push(`请求没有发出去：${r.url()} ${r.failure()?.errorText}`)
      })
      await use()
      expect(problems, '页面上不应该有脚本报错、控制台 error 或预料之外的失败请求').toEqual([])
      expect([...tolerated].sort(), '预料之中的失败请求应该真的出现过').toEqual([...tolerate].sort())
    },
    { auto: true },
  ],
})

interface Envelope<T> {
  code: number
  message: string
  data: T
}
interface ProductDto {
  productId: string
  name: string
  longTail: boolean
  templateCode: string
  measureType: 'tonnage' | 'quantity'
  quantityUnit: string | null
  dim2Type: 'kg' | 'neg_tolerance' | null
}
interface CategoryDto {
  categoryId: string
  categoryCode: string
  name: string
  steel: boolean
  measureType: 'tonnage' | 'quantity'
  accepted: boolean
  depth: number | null
  targetDepth: number
  templateCodes: string[]
  products: ProductDto[]
  mappingRate: number | null
  mappingBacklog: number | null
  otherShare: number | null
}
interface DimTemplateDto {
  templateCode: string
  name: string
}
interface DimProductDto {
  templateName: string
  dims: { def: { seq: number; name: string; discloseMode: 'banded' | 'actual' }; bandKind: string | null; bandVersionNo: number | null; bands: { name: string }[] }[]
}
interface GradeDto {
  gradeId: string
  code: string
}
interface BrandDto {
  brandId: string
  name: string
  standardValue: boolean
  millName: string | null
  categoryCodes: string[]
}
interface PageOf<T> {
  items: T[]
  nextCursor: string | null
}
interface ChangeSummaryDto {
  changeId: string
  changeNo: string
  target: string
  status: string
  mine: boolean
}
interface ChangeDetailDto extends ChangeSummaryDto {
  reason: string | null
  effectiveDate: string | null
}
interface ValueProductDto {
  productName: string
  dims: { def: { name: string; valueSource: string }; values: { displayName: string; status: string }[] }[]
}
interface NormRulesDto {
  toleranceMm: number
  dnEntries: { dnCode: string; kind: string; text: string }[]
  mergeGroups: { name: string; family: string; members: string[] }[]
  families: { productId: string; specNorm: string }[]
}
interface BackfillDto {
  batch: { batchId: string } | null
  nextEffectiveDate: string
  minBackfillBatch: number
  itemCount: number
}
interface GrainValueDto {
  finestRegion: string
  finestTime: string
  specLevel: 'PRODUCT' | 'MATERIAL' | 'SPEC_BAND'
}
interface GrainListDto {
  items: { categoryCode: string; effective: GrainValueDto; inFlight: { status: string } | null }[]
  options: { finestRegion: { value: string; label: string }[]; finestTime: { value: string; label: string }[] }
}

/** 这一轮写进业务库的东西的记号：变更原因以它开头 */
const RUN = `E2E-T-M1-14-${Date.now().toString(36)}`
/** 还没有生效的变更单的六种状态（页面“草稿与待复核的变更”列的就是这些） */
const OPEN = ['draft', 'assessing', 'in_review', 'pending_effective', 'rejected', 'withdrawn']
/** 明天（上海时间）的日期 */
const tomorrow = (): string => new Date(Date.now() + 8 * 3600_000 + 86_400_000).toISOString().slice(0, 10)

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
/** 把一个按游标翻页的列表取完 */
async function all<T>(page: Page, path: string): Promise<T[]> {
  const out: T[] = []
  let cursor: string | null = null
  for (let i = 0; i < 50; i++) {
    const sep = path.includes('?') ? '&' : '?'
    const p: PageOf<T> = await api<PageOf<T>>(page, `${path}${sep}pageSize=100${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ''}`)
    out.push(...p.items)
    if (p.nextCursor === null) return out
    cursor = p.nextCursor
  }
  throw new Error(`${path} 翻了 50 页还没有完`)
}

/** 后端现在还没有生效的变更单 */
async function allOpen(page: Page): Promise<ChangeSummaryDto[]> {
  const pages = await Promise.all(OPEN.map((status) => api<PageOf<ChangeSummaryDto>>(page, `/api/biz/admin/master-changes?status=${status}&pageSize=50`)))
  return pages.flatMap((p) => p.items)
}
/** 现在登录的人起草的、对象是 target 的单子 */
async function mineByTarget(page: Page, target: string): Promise<ChangeSummaryDto[]> {
  return (await allOpen(page)).filter((c) => c.mine && c.target === target)
}
/** 这一轮留在后端的单子（变更原因带这一轮的记号）；还没填原因的草稿不算在里面，收尾时另外按起草人和对象找 */
async function openChanges(page: Page): Promise<string[]> {
  const out: string[] = []
  for (const c of (await allOpen(page)).filter((x) => x.mine)) {
    const d = await api<ChangeDetailDto>(page, `/api/biz/admin/master-changes/${c.changeId}`)
    if (d.reason?.startsWith('E2E-T-M1-14-')) out.push(`${c.changeNo} ${c.status}`)
  }
  return out
}

/** 收尾：把这一轮留在后端的单子一步步退回草稿再放弃（放弃就是删掉）。只动现在登录的人自己的、except 以外的、
 * 对象是 target 或者变更原因带这一轮记号的；别人（别的线也可能用同一个种子账号）的单子不碰 */
async function sweep(page: Page, target: string, except: string[]): Promise<void> {
  for (const c of (await allOpen(page)).filter((x) => x.mine && !except.includes(x.changeId))) {
    const detail = await api<ChangeDetailDto>(page, `/api/biz/admin/master-changes/${c.changeId}`)
    if (c.target !== target && !detail.reason?.startsWith(RUN)) continue
    const post = async (step: string): Promise<void> => {
      const res = await page.request.post(`/api/biz/admin/master-changes/${c.changeId}/${step}`, { data: {} })
      expect(res.status(), `收尾：${c.changeNo} ${step}`).toBe(200)
    }
    if (c.status === 'pending_effective') throw new Error(`${c.changeNo} 已经复核通过，用例不该走到这一步，要人来处理`)
    if (c.status === 'in_review') await post('withdraw')
    if (c.status === 'in_review' || c.status === 'withdrawn' || c.status === 'rejected') await post('reopen')
    if (c.status === 'assessing') await post('revise')
    await post('discard')
  }
}

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function login(page: Page, account: string): Promise<void> {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
}
async function openAs(page: Page, account: string): Promise<CategoryDto[]> {
  await login(page, account)
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('全品类主数据工作台')
  const tree = await api<{ categories: CategoryDto[] }>(page, '/api/biz/admin/categories')
  await expect(tableRows(block(page, 'overview'))).toHaveCount(tree.categories.length)
  return tree.categories
}

const block = (page: Page, name: string): Locator => page.locator(`.stp-content [data-block="${name}"]`)
const stat = (page: Page, label: string): Locator => block(page, 'stats').locator('.stat').filter({ has: page.locator('.label', { hasText: label }) })
const tableRows = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const tab = (root: Locator, label: string): Locator => root.locator('.el-tabs__item', { hasText: label })
const treeNode = (page: Page, name: string): Locator => page.locator('.md-tree .el-tree-node__content').filter({ has: page.locator(`.node > span:first-child:text-is("${name}")`) })
const options = (page: Page): Locator => page.locator('.el-select-dropdown:visible .el-select-dropdown__item')

const fmt = (n: number): string => n.toLocaleString('en-US')
const percent = (n: number | null): string => (n === null ? '—' : `${n.toFixed(1)}%`)
const real = (c: CategoryDto): ProductDto[] => c.products.filter((p) => !p.longTail)

test.describe('全品类主数据工作台 · 真实接口 · 主数据管理员', () => {
  test.use({ tolerate: [GRAIN_FORBIDDEN] })

  test('主数据管理员：指标卡、全品类总览、大类变更、受理范围和后端给的一致；后端给不出来的数写“—”；披露粒度一列是“没有权限查看”', async ({ page }) => {
    const categories = await openAs(page, 'op_master')

    /* 共用环境的初始数据：9 个大类 38 个品名（含每个大类的“其他品名”归口项）。别的线没有改品类树的任务，对不上先查库 */
    expect(categories.length, '库里的大类数').toBe(9)
    expect(categories.reduce((n, c) => n + c.products.length, 0), '库里的品名数（含归口项）').toBe(38)

    const grades = await all<GradeDto>(page, '/api/biz/admin/material-grades')
    expect(grades.length, '库里的牌号数').toBe(23)
    const productCount = categories.reduce((n, c) => n + real(c).length, 0)
    await expect(stat(page, '字典规模').locator('.value')).toHaveText(`${fmt(productCount)}个`)
    await expect(stat(page, '字典规模').locator('.foot')).toHaveText(`牌号 ${fmt(grades.length)}别名 —规格段方案 — 套`)

    /* 映射率、待映射积压、“其他品名”占比：后端现在有就照写，没有（null）就写“—”，不写 0 */
    const backlogs = categories.filter((c) => c.mappingBacklog !== null)
    await expect(stat(page, '待映射积压').locator('.value')).toHaveText(backlogs.length ? `${fmt(backlogs.reduce((n, c) => n + (c.mappingBacklog as number), 0))}项` : '—项')
    await expect(stat(page, '标准品类映射率').locator('.value')).toHaveText('—%')
    await expect(stat(page, '达到上线门槛的大类').locator('.value')).toHaveText(`—/ ${categories.filter((c) => c.steel).length} 个`)
    await expect(stat(page, '长尾归口').locator('.value')).toHaveText('—%')
    await expect(page.locator('.stp-page-head .actions span.small')).toHaveText('已发布 —')
    await expect(page.locator('.stp-page-head .actions button', { hasText: '导出字典' })).toBeDisabled()

    const overview = block(page, 'overview')
    const cells = (n: number): Locator => tableRows(overview).locator(`td:nth-child(${n})`)
    await expect(cells(1)).toHaveText(categories.map((c) => c.name))
    await expect(cells(4)).toHaveText(categories.map((c) => `L${c.targetDepth}`))
    /* 最细披露粒度：主数据管理员取不到（1102），写明没有权限，不写“—”，也不弹出错提示 */
    await expect(cells(5)).toHaveText(categories.map(() => '没有权限查看'))
    await expect(page.locator('.el-message')).toHaveCount(0)
    await expect(cells(6)).toHaveText(categories.map((c) => percent(c.mappingRate)))
    await expect(cells(7)).toHaveText(categories.map((c) => (c.mappingBacklog === null ? '—' : `${fmt(c.mappingBacklog)} 项`)))
    await expect(cells(8)).toHaveText(categories.map((c) => percent(c.otherShare)))
    await expect(cells(9)).toHaveText(categories.map(() => '—'))

    const change = block(page, 'catchg').locator('[data-table="catchg"] tbody tr')
    await expect(change.locator('td:nth-child(1)')).toHaveText(categories.map((c) => c.name))
    await expect(change.locator('td:nth-child(2)')).toHaveText(categories.map((c) => (c.measureType === 'tonnage' ? '吨' : '数量')))
    await expect(change.locator('td:nth-child(3)')).toHaveText(categories.map((c) => String(real(c).length)))
    await expect(change.locator('td:nth-child(4)')).toHaveText(categories.map(() => '—'))

    const accepted = categories.filter((c) => c.accepted)
    /* 受理的大类一条一条列出来，最后固定有一句“暂时无法归类的……归入各大类‘其他品名’” */
    const items = block(page, 'scope').locator('.scope-col').first().locator('li')
    await expect(items).toHaveCount(accepted.length + 1)
    for (const [i, c] of accepted.entries()) await expect(items.nth(i)).toContainText(c.name)
    for (const [i, c] of accepted.entries()) await expect(items.nth(i)).toContainText(real(c).map((p) => p.name).join('、'))
  })

  test('主数据管理员：统计维度模板、品名归属与计量单位、型材第二维度、分段字典和后端给的一致', async ({ page }) => {
    const categories = await openAs(page, 'op_master')
    const dim = block(page, 'dim')

    const templates = (await api<{ templates: DimTemplateDto[] }>(page, '/api/biz/admin/dimension-templates')).templates
    expect(templates.length, '库里的统计维度模板数').toBeGreaterThan(0)
    const tpl = dim.locator('[data-table="tpl"] tbody tr')
    await expect(tpl.locator('td:nth-child(1)')).toHaveText(templates.map((t) => t.name))
    await expect(tpl.locator('td:nth-child(4)')).toHaveText(templates.map((t) => categories.filter((c) => c.templateCodes.includes(t.templateCode)).map((c) => c.name).join('、')))
    await expect(tpl.locator('td:nth-child(6)')).toHaveText(templates.map(() => '—'))

    await tab(dim, '品名归属与计量单位').click()
    const unit = dim.locator('[data-table="unit"] tbody tr')
    await expect(unit.locator('td:nth-child(1) b')).toHaveText(categories.map((c) => c.name))
    await expect(unit.locator('td:nth-child(2)')).toHaveText(categories.map((c) => real(c).map((p) => p.name).join('、')))
    await expect(unit.locator('td:nth-child(4)')).toHaveText(categories.map((c) => (c.measureType === 'tonnage' ? '吨位' : '数量')))
    /* 非钢材品名的标准数量单位：品类树里按数量计的品名和它的单位 */
    const quantity = categories.filter((c) => c.measureType === 'quantity').flatMap(real)
    const ns = dim.locator('[data-table="ns-unit"] tbody tr')
    await expect(ns.locator('td:nth-child(1)')).toHaveText(quantity.map((p) => p.name))
    await expect(ns.locator('td:nth-child(2)')).toHaveText(quantity.map((p) => p.quantityUnit ?? '—'))

    /* 型材的第二维度：品类树里配置了公斤段或负差段的品名都在表里，下拉框里是它现在的配置 */
    const section = categories.flatMap(real).filter((p) => p.dim2Type !== null)
    expect(section.length, '库里配置了第二维度的品名数').toBeGreaterThan(0)
    const sec = dim.locator('[data-table="sec"] tbody tr')
    for (const p of section) {
      const row = sec.filter({ has: page.locator(`td:first-child b:text-is("${p.name}")`) })
      await expect(row).toHaveCount(1)
      await expect(row.locator('td:nth-child(2)')).toContainText(p.dim2Type === 'kg' ? '公斤段' : '负差段')
    }

    /* 分段字典：选一个配置了第二维度的品名，表里每个有分段的维度一行，段名和顺序照后端 */
    const product = section[0]!
    const detail = await api<DimProductDto>(page, `/api/biz/admin/dimension-products/${product.productId}`)
    await tab(dim, '分段字典').click()
    await dim.locator('[data-role="band-product"]').click()
    await options(page).filter({ has: page.locator(`span:text-is("${product.name}")`) }).click()
    const banded = detail.dims.filter((d) => d.bands.length > 0)
    expect(banded.length, `${product.name} 有分段的维度数`).toBeGreaterThan(0)
    const band = dim.locator('[data-table="band"] tbody tr')
    await expect(band).toHaveCount(banded.length)
    for (const [i, d] of banded.entries()) await expect(band.nth(i).locator('td:nth-child(3) .el-tag')).toHaveText(d.bands.map((b) => b.name))
    await expect(dim.locator('#pane-band .row.between > span.small.muted')).toContainText(banded[0]!.bandVersionNo === null ? '当前版本 —' : `当前版本 V${banded[0]!.bandVersionNo}`)
    await expect(dim.locator('#pane-band .row.between > span.small.muted')).toContainText('上一版本 —')

    /* 两个维度都按实际取值披露的品名（管材、板材）不分段：页面写明没有分段点可以维护 */
    const flat = await (async (): Promise<ProductDto | null> => {
      for (const p of categories.flatMap(real)) {
        const d = await api<DimProductDto>(page, `/api/biz/admin/dimension-products/${p.productId}`)
        if (d.dims.length > 0 && d.dims.every((x) => x.def.discloseMode === 'actual')) return p
      }
      return null
    })()
    expect(flat, '库里有不分段的品名').not.toBeNull()
    await dim.locator('[data-role="band-product"]').click()
    await options(page).filter({ has: page.locator(`span:text-is("${flat!.name}")`) }).click()
    await expect(dim.locator('[data-role="band-flat"]')).toContainText(`${flat!.name}不分段。`)
  })

  test('主数据管理员：主数据维护的品类树、牌号、兼容性规则，生产厂家与品牌，变更日志和后端给的一致', async ({ page }) => {
    const categories = await openAs(page, 'op_master')
    const maintain = block(page, 'maintain')

    /* 树：第一层是大类，顺序照后端；打开时选中第一个大类的第一个品名 */
    const first = categories[0]!
    const firstProduct = real(first)[0]!
    for (const c of categories) await expect(treeNode(page, c.name)).toBeVisible()
    await expect(maintain.locator('.card-title small')).toContainText(`当前：${first.name} › ${firstProduct.name}`)

    /* 牌号：选一个有牌号的品名，表里的牌号和顺序照后端 */
    const withGrades = await (async (): Promise<{ category: CategoryDto; product: ProductDto; grades: GradeDto[] }> => {
      for (const c of categories) {
        for (const p of real(c)) {
          const list = await api<{ items: GradeDto[] }>(page, `/api/biz/admin/category-products/${p.productId}/material-grades`)
          if (list.items.length > 0) return { category: c, product: p, grades: list.items }
        }
      }
      throw new Error('库里没有一个品名有牌号')
    })()
    if (withGrades.product.productId !== firstProduct.productId) {
      if (!(await treeNode(page, withGrades.product.name).isVisible())) await treeNode(page, withGrades.category.name).click()
      await treeNode(page, withGrades.product.name).click()
    }
    await expect(maintain.locator('.card-title small')).toContainText(`当前：${withGrades.category.name} › ${withGrades.product.name}`)
    await expect(tableRows(maintain.locator('[data-table="material"]')).locator('td:nth-child(1)')).toHaveText(withGrades.grades.map((g) => g.code))

    /* 兼容性规则：条数照后端 */
    const detail = await api<{ compatRules: unknown[] }>(page, `/api/biz/admin/category-products/${withGrades.product.productId}`)
    await tab(maintain, '兼容性规则').click()
    if (detail.compatRules.length === 0) await expect(maintain.locator('[data-table="compat"] .el-table__empty-text')).toBeVisible()
    else await expect(tableRows(maintain.locator('[data-table="compat"]'))).toHaveCount(detail.compatRules.length)
    /* 规格属性模板、质量规则集后端没有：表是空的，说明原因 */
    await tab(maintain, '规格属性模板与规格段方案').click()
    await expect(maintain.locator('[data-table="attrs"] .el-table__empty-text')).toContainText('规格属性模板')
    await tab(maintain, '分品类质量规则集').click()
    await expect(maintain.locator('[data-table="rules"] .el-table__empty-text')).toContainText('分品类质量规则集还没有接口')

    /* 生产厂家与品牌：共用环境的种子是 7 个生产厂家 9 个品牌（9 个里有一个是标准值“无品牌”，不对应厂家，页面把它排在最后） */
    const brands = await all<BrandDto>(page, '/api/biz/admin/mill-brands')
    const named = brands.filter((b) => !b.standardValue)
    expect(brands.length, '库里的品牌数').toBe(9)
    expect(new Set(brands.map((b) => b.millName).filter((x) => x !== null)).size, '库里的生产厂家数').toBe(7)
    const brand = block(page, 'brand')
    const ordered = [...named, ...brands.filter((b) => b.standardValue)]
    await expect(tableRows(brand)).toHaveCount(ordered.length)
    await expect(tableRows(brand).locator('td:nth-child(2) b')).toHaveText(ordered.map((b) => b.name))
    /* 按大类筛选：照后端按大类给的 */
    const code = named[0]!.categoryCodes[0]!
    const category = categories.find((c) => c.categoryCode === code)!
    const filtered = await all<BrandDto>(page, `/api/biz/admin/mill-brands?categoryCode=${code}`)
    await brand.locator('[data-role="brand-category"]').click()
    await options(page).filter({ hasText: category.name }).first().click()
    await expect(tableRows(brand)).toHaveCount(filtered.length)
    await expect(tableRows(brand).locator('td:nth-child(2) b')).toHaveText([...filtered.filter((b) => !b.standardValue), ...filtered.filter((b) => b.standardValue)].map((b) => b.name))

    /* 变更日志：三份日志第一页的条数加起来不为零时表里有行；“字典版本”一列写“—”，状态都是“已生效” */
    const counts = await Promise.all(['category', 'dimension', 'material'].map(async (s) => (await api<PageOf<unknown>>(page, `/api/biz/admin/${s}-change-logs?pageSize=20`)).items.length))
    const logs = block(page, 'logs')
    if (counts.reduce((a, b) => a + b, 0) === 0) await expect(logs.locator('.el-table__empty-text')).toBeVisible()
    else {
      await expect(tableRows(logs).first()).toBeVisible()
      const n = await tableRows(logs).count()
      expect(n, '日志的行数不超过三份第一页加起来的条数').toBeLessThanOrEqual(counts.reduce((a, b) => a + b, 0))
      await expect(tableRows(logs).locator('td:nth-child(6)')).toHaveText(Array.from({ length: n }, () => '—'))
      await expect(tableRows(logs).locator('td:nth-child(7)')).toHaveText(Array.from({ length: n }, () => '已生效'))
    }
  })

  test('主数据管理员：编辑弹窗里是后端的现值；一张变更单存草稿、影响评估、提交复核、撤回、放弃都落到后端，主数据不变', async ({ page }) => {
    /* 这一条要走完一张变更单的五步，每一步都等后端回来，比别的用例长 */
    test.setTimeout(120_000)
    const categories = await openAs(page, 'op_master')

    /* 按数量计的大类：编辑器要再取每个品名的详情（标准数量单位、可换算的上传单位），表单里是后端的现值；没有改动时存不了、也走不到下一步 */
    const target = categories.find((c) => c.measureType === 'quantity' && real(c).length > 0)!
    expect(target, '库里有按数量计的大类').toBeTruthy()
    const templates = (await api<{ templates: { templateCode: string; name: string }[] }>(page, '/api/biz/admin/category-templates')).templates
    const details = await Promise.all(real(target).map((p) => api<{ product: ProductDto; unitConversions: { uploadUnit: string; factor: number }[] }>(page, `/api/biz/admin/category-products/${p.productId}`)))

    const dim = block(page, 'dim')
    await tab(dim, '品名归属与计量单位').click()
    await dim.locator('[data-table="unit"] tbody tr').filter({ has: page.locator(`td:first-child b:text-is("${target.name}")`) }).locator('button', { hasText: '编辑' }).click()
    const unitEditor = page.locator('.el-dialog').filter({ has: page.locator('.el-steps') })
    await expect(unitEditor.locator('.el-dialog__title')).toContainText(target.name)
    await expect(unitEditor.locator('[data-role="unit-template"] .el-select__placeholder')).toContainText(templates.find((t) => t.templateCode === target.templateCodes[0])!.name)
    const convs = unitEditor.locator('[data-table="unit-convs"] tbody tr')
    await expect(convs.locator('td:nth-child(1)')).toHaveText(details.map((d) => d.product.name))
    await expect(convs.locator('td:nth-child(2) .el-select__placeholder')).toHaveText(details.map((d) => d.product.quantityUnit ?? ''))
    for (const [i, d] of details.entries()) await expect(convs.nth(i).locator('.conv-item')).toHaveCount(d.unitConversions.length)
    await expect(unitEditor.locator('[data-role="block"]')).toHaveText('还没有修改')
    await expect(unitEditor.locator('.el-dialog__footer button', { hasText: '保存草稿' })).toBeDisabled()
    await expect(unitEditor.locator('.el-dialog__footer button', { hasText: '下一步：影响评估' })).toBeDisabled()
    await unitEditor.locator('.el-dialog__footer button', { hasText: '放弃' }).click()
    await expect(unitEditor).toBeHidden()

    /* 变更单：统计维度模板少归属一个大类。挑一个归属了不止一个大类的模板，移出它的最后一个大类 */
    const dimTemplates = (await api<{ templates: DimTemplateDto[] }>(page, '/api/biz/admin/dimension-templates')).templates
    const owned = (t: DimTemplateDto): CategoryDto[] => categories.filter((c) => c.templateCodes.includes(t.templateCode))
    const tpl = dimTemplates.find((t) => t.templateCode !== 'OTHER' && owned(t).length > 1)!
    expect(tpl, '库里有归属了不止一个大类的统计维度模板').toBeTruthy()
    const moved = owned(tpl).at(-1)!
    const reason = `${RUN} 联调用例，提交后撤回并放弃，不会生效`
    expect(await openChanges(page), '开始时库里没有这一轮留下的变更单').toEqual([])
    const mineBefore = (await mineByTarget(page, `统计维度模板 · ${tpl.name}`)).map((c) => c.changeId)

    try {
      await tab(dim, '统计维度模板').click()
      await dim.locator('[data-table="tpl"] tbody tr').filter({ has: page.locator(`td:first-child b:text-is("${tpl.name}")`) }).locator('button', { hasText: '编辑' }).click()
      const editor = page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: `编辑统计维度模板 · ${tpl.name}` }) })
      await expect(editor.locator('[data-role="tpl-categories"] .el-tag')).toHaveText(owned(tpl).map((c) => c.name))
      await editor.locator('[data-role="tpl-categories"] .el-tag', { hasText: moved.name }).locator('.el-tag__close').click()
      await expect(editor.locator('[data-role="block"]')).toHaveText('')

      /* 下一步：页面先存草稿（createMasterChange）再评估（assessMasterChange），评估结果是后端算的 */
      await editor.locator('.el-dialog__footer button', { hasText: '下一步：影响评估' }).click()
      await expect(editor.locator('[data-role="diff"] li')).toHaveText([`归属的大类移出：${moved.name}（改归“其他品类”模板）`])
      await expect(editor.locator('[data-table="impact"] tbody tr').first()).toBeVisible()
      const drafted = await mineByTarget(page, `统计维度模板 · ${tpl.name}`)
      expect(drafted.map((c) => c.status), '评估以后后端有一张在影响评估的单子').toEqual(['assessing'])
      const changeId = drafted[0]!.changeId
      const changeNo = drafted[0]!.changeNo
      await expect(editor.locator('[data-role="saved"]')).toContainText(changeNo)

      /* 第三步：填原因，生效日期用页面默认的提交后第 7 日，提交复核 */
      await editor.locator('.el-dialog__footer button', { hasText: /^下一步$/ }).click()
      await expect(editor.locator('[data-role="block"]')).toHaveText('请填写变更原因')
      await editor.locator('textarea').fill(reason)
      await editor.locator('.el-dialog__footer button', { hasText: '提交复核' }).click()
      const box = page.locator('.el-message-box')
      await expect(box.locator('.el-message-box__title')).toHaveText('提交复核？')
      await box.getByRole('button', { name: '提交复核' }).click()
      await expect(page.locator('.el-message').last()).toContainText(`已提交复核（${changeNo}），须由另一人复核；复核前可以撤回`)
      await expect(editor).toBeHidden()

      const submitted = await api<ChangeDetailDto>(page, `/api/biz/admin/master-changes/${changeId}`)
      expect(submitted.status, '提交以后后端是待复核').toBe('in_review')
      expect(submitted.reason, '变更原因带着这一轮的记号').toBe(reason)
      expect(submitted.effectiveDate! > tomorrow(), '生效日期在明天以后').toBe(true)
      /* 页面上多了一张自己的待复核：自己不能复核，可以撤回；主数据没有变 */
      const item = block(page, 'pend').locator(`.pend-item[data-change="${changeId}"]`)
      await expect(item.locator('.el-tag').first()).toHaveText('待复核')
      await expect(item.locator('.bd b')).toHaveText(`统计维度模板 · ${tpl.name}`)
      await expect(item.locator('.bd')).toContainText(`生效日期 ${submitted.effectiveDate!}`)
      await expect(item.getByRole('button', { name: '复核', exact: true })).toBeDisabled()
      await expect(item.getByRole('button', { name: '复核通过' })).toHaveCount(0)
      await expect(dim.locator('[data-table="tpl"] tbody tr').filter({ has: page.locator(`td:first-child b:text-is("${tpl.name}")`) }).locator('td:nth-child(4)')).toHaveText(owned(tpl).map((c) => c.name).join('、'))

      /* 撤回：后端先到“已撤回”，页面接着退回草稿 */
      await item.getByRole('button', { name: '撤回' }).click()
      await expect(box.locator('.el-message-box__title')).toHaveText(`撤回 ${changeNo}？`)
      await box.getByRole('button', { name: '撤回', exact: true }).click()
      await expect(page.locator('.el-message').last()).toContainText('已撤回，变更单退回草稿，可以继续修改')
      await expect(item.locator('.el-tag').first()).toHaveText('草稿')
      expect((await api<ChangeDetailDto>(page, `/api/biz/admin/master-changes/${changeId}`)).status, '撤回以后后端是草稿').toBe('draft')

      /* 放弃：后端把这张单子删掉 */
      await item.getByRole('button', { name: '放弃' }).click()
      await expect(box.locator('.el-message-box__title')).toHaveText('放弃这份草稿？')
      await box.getByRole('button', { name: '放弃草稿' }).click()
      await expect(page.locator('.el-message').last()).toContainText(`已放弃草稿（${changeNo}）`)
      await expect(item).toHaveCount(0)
      expect((await page.request.get(`/api/biz/admin/master-changes/${changeId}`)).status(), '放弃以后后端没有这张单子').toBe(404)
    } finally {
      /* 中途失败时把这一轮建的单子收掉（走完的时候这里什么都找不到） */
      await sweep(page, `统计维度模板 · ${tpl.name}`, mineBefore)
    }
    expect(await openChanges(page), '结束时库里没有这一轮留下的变更单').toEqual([])

    /* 主数据没有变：这个模板归属的大类一个不少，被移出的那个大类开始时的品名还归原来的模板。
     * 只看这张单子会动到的东西：共用环境里别的线的后端测试会临时往品类树里加品名再删掉，整棵树逐字比会被它们碰红 */
    const after = (await api<{ categories: CategoryDto[] }>(page, '/api/biz/admin/categories')).categories
    expect(after.filter((c) => c.templateCodes.includes(tpl.templateCode)).map((c) => c.categoryCode)).toEqual(owned(tpl).map((c) => c.categoryCode))
    const movedAfter = after.find((c) => c.categoryCode === moved.categoryCode)!
    for (const p of moved.products) expect(movedAfter.products.find((x) => x.productId === p.productId)?.templateCode, `${moved.name} › ${p.name} 归属的模板`).toBe(p.templateCode)
  })

  test('主数据管理员：标准取值表和后端给的一致；加一个取值走到影响评估（后端存了草稿）再放弃；新建规格合并组提交复核后撤回、放弃', async ({ page }) => {
    test.setTimeout(120_000)
    const categories = await openAs(page, 'op_master')
    const dim = block(page, 'dim')
    const box = page.locator('.el-message-box')

    /* 标准取值表：品类树里的品名一个一个问后端，取值来源是取值表、已经有取值的维度各一行 */
    const tables: { product: string; dim: string; values: string[] }[] = []
    for (const p of categories.flatMap(real)) {
      const d = await api<ValueProductDto>(page, `/api/biz/admin/dimension-products/${p.productId}`)
      for (const x of d.dims.filter((y) => y.def.valueSource === 'value_table')) {
        const values = x.values.filter((v) => v.status !== 'candidate').map((v) => v.displayName)
        if (values.length > 0) tables.push({ product: d.productName, dim: x.def.name, values })
      }
    }
    expect(tables.length, '库里有标准取值表').toBeGreaterThan(0)
    await tab(dim, '标准取值表').click()
    const val = dim.locator('[data-table="val"] tbody tr')
    await expect(val).toHaveCount(tables.length)
    await expect(val.locator('td:nth-child(1) b')).toHaveText(tables.map((t) => t.product))
    const first = tables[0]!
    await expect(val.first().locator('td:nth-child(3) .el-tag')).toHaveText(first.values)
    await expect(val.first().locator('td:nth-child(4)')).toContainText(`共 ${first.values.length} 个取值`)

    /* 加一个表里没有的取值，走到影响评估：页面先存草稿再评估，后端有一张在影响评估的单子；不提交，放弃 */
    const target = `标准取值表 · ${first.product} · ${first.dim}`
    const fresh = ['9.99', '9.98', '9.97'].find((x) => !first.values.some((v) => Number(v) === Number(x)))!
    const mineBefore = (await mineByTarget(page, target)).map((c) => c.changeId)
    try {
      await val.first().getByRole('button', { name: '编辑取值表' }).click()
      const editor = page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: `编辑标准取值表 · ${first.product} · ${first.dim}` }) })
      await expect(editor.locator('[data-table="val-rows"] tbody tr')).toHaveCount(first.values.length)
      await editor.locator('[data-role="val-add"] input').fill(fresh)
      await editor.locator('[data-role="val-add-btn"]').click()
      await expect(editor.locator('[data-table="val-rows"] tbody tr')).toHaveCount(first.values.length + 1)
      await editor.locator('.el-dialog__footer button', { hasText: '下一步：影响评估' }).click()
      await expect(editor.locator('[data-role="diff"] li')).toHaveText([`${first.product} · ${first.dim} 新增取值：${fresh}`])
      await expect(editor.locator('[data-table="impact"] tbody tr').first()).toBeVisible()
      const drafted = (await mineByTarget(page, target)).filter((c) => !mineBefore.includes(c.changeId))
      expect(drafted.map((c) => c.status), '评估以后后端有一张在影响评估的单子').toEqual(['assessing'])
      const { changeId, changeNo } = drafted[0]!
      await editor.locator('.el-dialog__headerbtn').click()
      await expect(editor).toBeHidden()
      const item = block(page, 'pend').locator(`.pend-item[data-change="${changeId}"]`)
      await expect(item.locator('.bd b')).toHaveText(target)
      await item.getByRole('button', { name: '放弃' }).click()
      await expect(box.locator('.el-message-box__title')).toHaveText('放弃这份草稿？')
      await box.getByRole('button', { name: '放弃草稿' }).click()
      await expect(page.locator('.el-message').last()).toContainText(`已放弃草稿（${changeNo}）`)
      await expect(item).toHaveCount(0)
      expect((await page.request.get(`/api/biz/admin/master-changes/${changeId}`)).status(), '放弃以后后端没有这张单子').toBe(404)
    } finally {
      await sweep(page, target, mineBefore)
    }
    /* 取值表没有变 */
    await expect(val.first().locator('td:nth-child(3) .el-tag')).toHaveText(first.values)

    /* 规格归一：拿一个单独规格和另一个规格新建合并组，这个弹窗是直接提交复核的（存草稿、评估、提交一口气做完） */
    const rules = await api<NormRulesDto>(page, '/api/biz/admin/dimension-norm-rules')
    const groupsBefore = rules.mergeGroups.map((g) => g.name)
    const reason = `${RUN} 联调用例，提交后撤回并放弃，不会生效`
    const openBefore = (await allOpen(page)).filter((c) => c.mine).map((c) => c.changeId)
    await tab(dim, '规格归一').click()
    const norm = dim.locator('[data-block="norm"]')
    try {
      await norm.locator('[data-table="sq"] tbody tr').filter({ has: page.locator('td:nth-child(3)', { hasText: /^单独规格$/ }) }).first().getByRole('button', { name: '与其他规格合并' }).click()
      const group = page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: '新建规格合并组' }) })
      await expect(group.locator('[data-role="block"]')).toHaveText('至少选两个规格')
      await group.locator('[data-role="sg-members"]').click()
      await page.locator('.el-select-dropdown:visible .el-select-dropdown__item:not(.is-disabled):not(.is-selected)').first().click()
      await page.keyboard.press('Escape')
      await expect(group.locator('[data-role="block"]')).toHaveText('请填写调整原因')
      await group.locator('textarea').fill(reason)
      await group.getByRole('button', { name: '提交复核' }).click()
      await expect(box.locator('.el-message-box__message')).toContainText('新建规格合并组“')
      await box.getByRole('button', { name: '提交复核' }).click()
      await expect(page.locator('.el-message').last()).toContainText('须由另一人复核后生效')
      await expect(group).toBeHidden()

      const created = (await allOpen(page)).filter((c) => c.mine && !openBefore.includes(c.changeId))
      expect(created.map((c) => c.status), '提交以后后端多了一张待复核的单子').toEqual(['in_review'])
      const { changeId, changeNo } = created[0]!
      const detail = await api<ChangeDetailDto>(page, `/api/biz/admin/master-changes/${changeId}`)
      expect(detail.reason).toBe(reason)
      expect(detail.effectiveDate! > tomorrow(), '生效日期在明天以后').toBe(true)
      const item = block(page, 'pend').locator(`.pend-item[data-change="${changeId}"]`)
      await expect(item.locator('.el-tag').first()).toHaveText('待复核')
      await expect(item.locator('.bd')).toContainText('新建规格合并组“')
      /* 没有生效：后端的合并组还是原来那几个 */
      expect((await api<NormRulesDto>(page, '/api/biz/admin/dimension-norm-rules')).mergeGroups.map((g) => g.name)).toEqual(groupsBefore)

      await item.getByRole('button', { name: '撤回' }).click()
      await expect(box.locator('.el-message-box__title')).toHaveText(`撤回 ${changeNo}？`)
      await box.getByRole('button', { name: '撤回', exact: true }).click()
      await expect(page.locator('.el-message').last()).toContainText('已撤回，变更单退回草稿，可以继续修改')
      await expect(item.locator('.el-tag').first()).toHaveText('草稿')
      await item.getByRole('button', { name: '放弃' }).click()
      await box.getByRole('button', { name: '放弃草稿' }).click()
      await expect(page.locator('.el-message').last()).toContainText(`已放弃草稿（${changeNo}）`)
      expect((await page.request.get(`/api/biz/admin/master-changes/${changeId}`)).status(), '放弃以后后端没有这张单子').toBe(404)
    } finally {
      await sweep(page, '', openBefore)
    }
    expect(await openChanges(page), '结束时库里没有这一轮留下的变更单').toEqual([])
    expect((await api<NormRulesDto>(page, '/api/biz/admin/dimension-norm-rules')).mergeGroups.map((g) => g.name)).toEqual(groupsBefore)
  })

  test('主数据管理员：规格归一的合并组和公称口径对照、归一回补批次、还没生效的变更单和后端给的一致；回补只看不改', async ({ page }) => {
    await openAs(page, 'op_master')
    const dim = block(page, 'dim')
    const rules = await api<NormRulesDto>(page, '/api/biz/admin/dimension-norm-rules')
    const overview = await api<BackfillDto>(page, '/api/biz/admin/norm-backfill')
    expect(rules.dnEntries.length, '库里的公称口径对照条数').toBeGreaterThan(0)

    await tab(dim, '规格归一').click()
    const norm = dim.locator('[data-block="norm"]')
    /* 方矩管的合并组：名称照后端，一组一行 */
    const groups = rules.mergeGroups.filter((g) => g.family === 'square_tube')
    const sq = norm.locator('[data-table="sq"] tbody tr')
    await expect(sq.first()).toBeVisible()
    const merged = sq.filter({ has: page.locator('td:nth-child(3)', { hasText: /^合并组$/ }) })
    await expect(merged).toHaveCount(groups.length)
    expect((await merged.locator('td:nth-child(1)').allInnerTexts()).map((x) => x.trim()).sort()).toEqual(groups.map((g) => g.name).sort())
    /* 公称口径对照：一个公称口径一行，顺序照后端第一次出现的顺序 */
    const dns = [...new Set(rules.dnEntries.map((e) => e.dnCode))]
    const dn = norm.locator('[data-table="dn"] tbody tr')
    await expect(dn).toHaveCount(dns.length)
    await expect(dn.locator('td:nth-child(1)')).toHaveText(dns)
    /* 试一试：填了就问后端（按现在生效的规则算）；拿对照表里的一个标准外径问，回来的是它的公称口径 */
    const std = rules.dnEntries.find((e) => e.kind === 'std_od')!
    const welded = rules.families.find((f) => f.specNorm === 'nominal_dn')!
    const weldedName = (await api<{ categories: CategoryDto[] }>(page, '/api/biz/admin/categories')).categories.flatMap((c) => c.products).find((p) => p.productId === welded.productId)!.name
    await norm.locator('[data-role="try-product"]').click()
    await options(page).filter({ has: page.locator(`span:text-is("${weldedName}")`) }).click()
    await norm.locator('[data-role="try-text"] input, input[data-role="try-text"]').fill(`${std.text}*3.5`)
    await expect(norm.locator('[data-role="try-result"] .norm-big').first()).toHaveText(std.dnCode)

    /* 归一回补批次：三个数照后端；没有提前回补、强制回补的按钮 */
    const backfill = norm.locator('[data-block="backfill"]')
    await expect(backfill.locator('.bf-stat b').first()).toHaveText(overview.nextEffectiveDate)
    await expect(backfill.locator('.bf-stat b').nth(2)).toHaveText(`${overview.minBackfillBatch} 家`)
    await expect(backfill.locator('[data-role="bf-items-title"]')).toHaveText(`本批待回补项（回补生效日 ${overview.nextEffectiveDate}，共 ${overview.itemCount} 项）`)
    /* 本批的待回补项挂在总览给的那个批次下面；还没有批次就是没有待回补项 */
    const items = overview.batch ? (await api<PageOf<unknown>>(page, `/api/biz/admin/norm-backfill/batches/${overview.batch.batchId}/items?pageSize=100`)).items : []
    if (items.length === 0) await expect(backfill.locator('[data-table="bf-items"] tbody tr td')).toHaveText('本批暂无待回补项')
    else await expect(backfill.locator('[data-table="bf-items"] tbody tr')).toHaveCount(items.length)
    /* 历次批次：执行过的、正在执行的（还在等生效日的那一批不算） */
    const past = (await api<PageOf<{ status: string }>>(page, '/api/biz/admin/norm-backfill/batches?pageSize=20')).items.filter((x) => x.status !== 'pending')
    if (past.length === 0) await expect(backfill.locator('[data-table="bf-runs"] tbody tr td')).toHaveText('还没有执行过的批次')
    else await expect(backfill.locator('[data-table="bf-runs"] tbody tr.bf-run')).toHaveCount(past.length)
    await expect(backfill.getByRole('button')).toHaveCount(0)

    /* 草稿与待复核的变更：张数照后端（六种还没生效的状态加起来） */
    const open = await allOpen(page)
    const pend = block(page, 'pend')
    if (open.length === 0) await expect(pend.locator('.empty-block')).toHaveText('暂无待复核的变更')
    else await expect(pend.locator('.pend-item')).toHaveCount(open.length)

    /* 品名披露粒度页签里取自披露粒度的一列：主数据管理员同样是“没有权限查看” */
    await tab(dim, '品名披露粒度').click()
    await expect(dim.locator('[data-table="open"] tbody tr').first().locator('td').nth(4)).toHaveText('没有权限查看')
  })
})

test.describe('全品类主数据工作台 · 真实接口 · 别的角色', () => {
  test('运营专员：看得到数据（披露粒度一列是后端的现值），看不到改数据的按钮和“操作”列', async ({ page }) => {
    const categories = await openAs(page, 'op_operator')
    const overview = block(page, 'overview')
    await expect(tableRows(overview).locator('td:nth-child(1)')).toHaveText(categories.map((c) => c.name))
    /* 最细披露粒度：运营有查看权限，写的是后端给的、和全平台参数合并以后实际起作用的粒度 */
    const grain = await api<GrainListDto>(page, '/api/biz/disclosure/granularity')
    const label = (options: { value: string; label: string }[], value: string): string => options.find((o) => o.value === value)!.label
    const SPEC = { PRODUCT: '品名', MATERIAL: '材质', SPEC_BAND: '规格段' }
    await expect(tableRows(overview).locator('td:nth-child(5)')).toHaveText(
      categories.map((c) => {
        const item = grain.items.find((x) => x.categoryCode === c.categoryCode)!
        const text = `${label(grain.options.finestRegion, item.effective.finestRegion)} / ${label(grain.options.finestTime, item.effective.finestTime)} / ${SPEC[item.effective.specLevel]}`
        return item.inFlight ? `${text}${item.inFlight.status === 'PENDING_EFFECTIVE' ? '变更待生效' : '变更待复核'}` : text
      }),
    )
    await expect(overview.locator('.el-table__header th', { hasText: '操作' })).toHaveCount(0)
    await expect(page.locator('.stp-page-head .actions button', { hasText: '发布字典版本' })).toHaveCount(0)
    await expect(block(page, 'catchg').locator('.card-title button')).toHaveCount(0)
    await expect(block(page, 'maintain').locator('.card-title button', { hasText: '新增品名' })).toHaveCount(0)
    await expect(tableRows(block(page, 'brand')).first()).toBeVisible()
    await expect(block(page, 'brand').locator('.el-table__header th', { hasText: '操作' })).toHaveCount(0)
  })

  test('数据质量专员：没有这个页面的权限，进不来', async ({ page }) => {
    await login(page, 'op_quality')
    await expectPath(page, '/403')
  })
})
