/* PG-O07 全品类主数据工作台（T-M1-13 做的部分）：对着真实接口跑（联调）。前端不开 mock、用后端会话，接口转给一个已经起好的 sdp-biz-api。
 *
 * 怎么跑（要先自己把 sdp-biz-api 起好，连着测试环境的数据库，身份端口用本地替身，见 e2e/README.md“对着真实接口跑”）：
 *   E2E_LIVE=http://127.0.0.1:19097 pnpm exec playwright test --project=live master-category
 * 不设 E2E_LIVE 时没有这一组用例，pnpm check 不会跑到它。
 *
 * 这个页面这一批只用只读接口（品类树、品名详情、模板、统计维度、牌号、生产厂家与品牌、三份变更日志），
 * 用例不往业务库写任何东西；审计库里每次登录各一条（审计只能追加，删不了）。
 * 看的是：页面上的数、行、顺序和后端给的一致（期望值是用同一个登录态直接问后端得到的，不写死），
 * 以及后端这一批给不出来的数页面写“—”、不写 0。库里现在有多少大类、品名、牌号、品牌只在开头核对一次。 */
import { test as base, type APIResponse, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('admin', 'master-category')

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

test.describe('全品类主数据工作台 · 真实接口', () => {
  test('主数据管理员：指标卡、全品类总览、大类变更、受理范围和后端给的一致；后端给不出来的数写“—”', async ({ page }) => {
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
    await expect(cells(5)).toHaveText(categories.map(() => '—'))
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

  test('主数据管理员：编辑弹窗打得开，表单里是后端的现值；保存草稿、下一步点不了（等主数据变更流程的接口），不发写请求', async ({ page }) => {
    const categories = await openAs(page, 'op_master')
    const writes: string[] = []
    page.on('request', (r) => {
      if (r.method() !== 'GET' && new URL(r.url()).pathname.startsWith('/api/')) writes.push(`${r.method()} ${new URL(r.url()).pathname}`)
    })

    /* 按数量计的大类：编辑器要再取每个品名的详情（标准数量单位、可换算的上传单位），表单里是后端的现值 */
    const target = categories.find((c) => c.measureType === 'quantity' && real(c).length > 0)!
    expect(target, '库里有按数量计的大类').toBeTruthy()
    const templates = (await api<{ templates: { templateCode: string; name: string }[] }>(page, '/api/biz/admin/category-templates')).templates
    const details = await Promise.all(real(target).map((p) => api<{ product: ProductDto; unitConversions: { uploadUnit: string; factor: number }[] }>(page, `/api/biz/admin/category-products/${p.productId}`)))

    const dim = block(page, 'dim')
    await tab(dim, '品名归属与计量单位').click()
    await dim.locator('[data-table="unit"] tbody tr').filter({ has: page.locator(`td:first-child b:text-is("${target.name}")`) }).locator('button', { hasText: '编辑' }).click()
    const editor = page.locator('.el-dialog').filter({ has: page.locator('.el-steps') })
    await expect(editor.locator('.el-dialog__title')).toContainText(target.name)
    await expect(editor.locator('[data-role="unit-template"] .el-select__placeholder')).toContainText(templates.find((t) => t.templateCode === target.templateCodes[0])!.name)
    const convs = editor.locator('[data-table="unit-convs"] tbody tr')
    await expect(convs.locator('td:nth-child(1)')).toHaveText(details.map((d) => d.product.name))
    await expect(convs.locator('td:nth-child(2) .el-select__placeholder')).toHaveText(details.map((d) => d.product.quantityUnit ?? ''))
    for (const [i, d] of details.entries()) await expect(convs.nth(i).locator('.conv-item')).toHaveCount(d.unitConversions.length)
    await expect(editor.locator('[data-role="waiting"]')).toContainText('保存草稿、影响评估、提交复核还没有接口')
    await expect(editor.locator('.el-dialog__footer button', { hasText: '保存草稿' })).toBeDisabled()
    await expect(editor.locator('.el-dialog__footer button', { hasText: '下一步：影响评估' })).toBeDisabled()
    await editor.locator('.el-dialog__footer button', { hasText: '放弃' }).click()
    await expect(editor).toBeHidden()

    expect(writes, '这个页面这一批不发写请求').toEqual([])
  })

  test('运营专员：看得到数据，看不到改数据的按钮和“操作”列', async ({ page }) => {
    const categories = await openAs(page, 'op_operator')
    const overview = block(page, 'overview')
    await expect(tableRows(overview).locator('td:nth-child(1)')).toHaveText(categories.map((c) => c.name))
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
