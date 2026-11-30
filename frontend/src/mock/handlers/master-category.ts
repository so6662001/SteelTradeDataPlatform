/* 运营后台“全品类主数据工作台”里品类树这一部分的 mock（4 个只读的操作）。
 *
 * 示例数据是原型页面 docs/prototype/admin/master-category.html 用的那些：
 * - 大类、品名、各品名的材质、统计维度模板和它的维度、大类归哪个模板、型材的第二维度、非钢材大类，
 *   都取自原型的 mock.js（M.categories、M.nonSteel、M.DIM_TPL、M.CAT_TPL、M.SEC_DIM2），用 proto() 取，不抄。
 * - 目标深度、映射率、待映射积压、“其他品名”占比、可换算的上传单位、兼容性规则里两条不合法的例子、变更日志，
 *   写在那个页面自己的脚本里，不在 mock.js 里；读原型文件只许经过 src/mock/prototype.ts，
 *   所以这几样是照页面的脚本转写在下面的（PROTO_ 开头的常量）。原型那一页改了，这里要跟着改。
 *
 * 和后端现在的行为对齐的地方：
 * - 品类树只读。新增品名、改归属和计量、提升深度、维护受理范围都要走主数据变更流程，这里没有改的操作。
 * - 映射率、待映射积压、“其他品名”占比：钢材大类照原型给，配套辅材给 null
 *   （后端在映射做出来以前一律给 null，页面两种都要能显示）。
 * - 大类编码、模板编码、维度编码原型里没有，和后端迁移脚本里的初始数据用同一套。
 * - 变更日志只有已经生效的品类树变更；原型那张表里的披露粒度、分段字典、牌号对照、字典版本、复核状态不在这个接口里。 */
import type {
  Category,
  CategoryChangeLog,
  CategoryCompatRule,
  CategoryDim2Type,
  CategoryProduct,
  CategoryProductDetail,
  CategoryTemplate,
  CategoryUnitConversion,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'

interface ProtoProduct {
  name: string
  materials: string[]
  unit?: string
}

interface ProtoCategory {
  name: string
  depth: string
  steel: boolean
  products: ProtoProduct[]
}

interface ProtoDim {
  name: string
  note?: string
  type: string
  unit: string
  key: string
}

interface ProtoTemplate {
  key: string
  name: string
  measure: string
  dims: ProtoDim[]
}

/* ---- 以下到 PROTO_LOGS 为止，照原型页面的脚本转写 ---- */

/** 页面脚本里的 META：目标深度、映射率、待映射积压、“其他品名”占比 */
const PROTO_META: Record<string, { target: number; map: number; backlog: number; other: number }> = {
  建筑钢材: { target: 5, map: 98.4, backlog: 38, other: 0.4 },
  热轧板卷: { target: 4, map: 97.8, backlog: 64, other: 0.9 },
  中厚板: { target: 4, map: 96.5, backlog: 92, other: 2.6 },
  冷轧及涂镀: { target: 4, map: 94.6, backlog: 148, other: 3.8 },
  管材: { target: 4, map: 92.1, backlog: 236, other: 6.4 },
  型钢: { target: 4, map: 95.8, backlog: 87, other: 2.9 },
  优特钢: { target: 3, map: 89.4, backlog: 342, other: 8.7 },
  不锈钢: { target: 3, map: 87.2, backlog: 239, other: 11.2 },
}

/** 页面脚本里非钢材品名可换算的上传单位：标准单位是“个”的有只、枚，是“套”的没有，其余的有块 */
function protoConversions(unit: string): CategoryUnitConversion[] {
  if (unit === '个') return [{ uploadUnit: '只', factor: 1 }, { uploadUnit: '枚', factor: 1 }]
  if (unit === '套') return []
  return [{ uploadUnit: '块', factor: 1 }]
}

/** 页面脚本里兼容性规则的不合法例子：每个大类拿一个别的大类的牌号 */
function protoBadMaterial(category: string): string {
  if (category === '建筑钢材') return 'Q355B'
  if (category === '不锈钢') return 'Q235B'
  return 'HRB400E'
}

const PROTO_LOGS: { time: string; by: string; cat: string; action: CategoryChangeLog['action']; what: string; impact: string }[] = [
  { time: '2026-11-25T10:20:00+08:00', by: '林若彤', cat: '管材', action: 'update', what: '标准化深度：L3 材质 → L4 规格段', impact: '2,731 家企业，39,400 万行，回补 5 小时' },
  { time: '2026-11-25T09:40:00+08:00', by: '赵启明', cat: '配套辅材', action: 'create', what: '新增非钢材大类“配套辅材”，按数量统计', impact: '全部下游企业' },
  { time: '2026-11-21T16:40:00+08:00', by: '赵启明', cat: '型钢', action: 'update', what: '标准化深度：L3 材质 → L4 规格段', impact: '2,514 家企业，34,500 万行，回补 4 小时' },
]

/* ---- 原型里没有、和后端初始数据用同一套的编码 ---- */

const CATEGORY_CODE: Record<string, string> = {
  建筑钢材: 'CONSTRUCTION_STEEL',
  热轧板卷: 'HOT_ROLLED_COIL',
  中厚板: 'MEDIUM_PLATE',
  冷轧及涂镀: 'COLD_ROLLED_COATED',
  管材: 'PIPE',
  型钢: 'SECTION_STEEL',
  优特钢: 'SPECIAL_STEEL',
  不锈钢: 'STAINLESS_STEEL',
  配套辅材: 'AUX_MATERIAL',
}

const TEMPLATE_CODE: Record<string, string> = { 建材: 'CONSTRUCTION', 板材: 'PLATE', 管材: 'PIPE', 型材: 'SECTION', 其他: 'OTHER' }

const DIM_CODE: Record<string, string[]> = {
  CONSTRUCTION: ['SPEC'],
  PLATE: ['THICKNESS', 'WIDTH'],
  PIPE: ['SPEC', 'WALL_THICKNESS'],
  SECTION: ['SPEC', 'DIM2'],
  OTHER: ['SPEC'],
}

const LONG_TAIL_NAME = '其他品名'
const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100

interface State {
  templates: CategoryTemplate[]
  categories: Category[]
  details: Map<string, CategoryProductDetail>
  logs: CategoryChangeLog[]
}

let state: State | null = null

function buildTemplates(): CategoryTemplate[] {
  const tpl = proto<Record<string, ProtoTemplate>>('M.DIM_TPL')
  return Object.values(tpl).map((t) => {
    const code = TEMPLATE_CODE[t.key]
    return {
      templateCode: code,
      name: t.name,
      measureTypes: t.measure.includes('数量') ? ['tonnage', 'quantity'] : ['tonnage'],
      dims: t.dims.map((d, i) => ({
        seq: i + 1,
        dimCode: DIM_CODE[code][i],
        name: d.name,
        valueKind: d.type === '连续' ? 'continuous' : 'discrete',
        unit: d.unit || null,
        apiField: d.key,
        required: true,
        note: d.note ?? null,
      })),
    }
  })
}

function build(): State {
  const templates = buildTemplates()
  const templateOf = (code: string): CategoryTemplate => templates.find((t) => t.templateCode === code) as CategoryTemplate
  const catTpl = proto<Record<string, string>>('M.CAT_TPL')
  const dim2 = proto<Record<string, string>>('M.SEC_DIM2')
  const protoCats: ProtoCategory[] = [...proto<ProtoCategory[]>('M.categories'), ...proto<ProtoCategory[]>('M.nonSteel')]
  const details = new Map<string, CategoryProductDetail>()
  let ruleSeq = 0

  const categories = protoCats.map((c, ci): Category => {
    const categoryId = String(7001 + ci)
    const categoryCode = CATEGORY_CODE[c.name]
    const measureType = c.steel ? 'tonnage' : 'quantity'
    const template = templateOf(TEMPLATE_CODE[c.steel ? catTpl[c.name] : '其他'])
    const depth = Number(c.depth.slice(1))
    const meta = PROTO_META[c.name]

    const toProduct = (p: ProtoProduct | null, pi: number): CategoryProduct => {
      const longTail = p === null
      const tpl = longTail ? templateOf('OTHER') : template
      const d2: CategoryDim2Type | null = longTail || tpl.templateCode !== 'SECTION' ? null : dim2[p.name] === '负差' ? 'neg_tolerance' : dim2[p.name] === '公斤' ? 'kg' : null
      const product: CategoryProduct = {
        productId: String((7001 + ci) * 100 + (longTail ? 99 : pi + 1)),
        name: longTail ? LONG_TAIL_NAME : p.name,
        longTail,
        templateCode: tpl.templateCode,
        templateName: tpl.name,
        measureType,
        quantityUnit: c.steel || longTail ? null : (p.unit ?? null),
        depth: longTail ? 1 : depth,
        dim2Type: d2,
        kgBasis: d2 === 'kg' ? 'per_meter' : null,
        status: 'enabled',
      }
      const rules: CategoryCompatRule[] = []
      if (p !== null) {
        for (const m of p.materials) rules.push({ ruleId: String(++ruleSeq), materialCode: m, specRange: null, verdict: 'legal', handling: 'none' })
        rules.push({ ruleId: String(++ruleSeq), materialCode: protoBadMaterial(c.name), specRange: null, verdict: 'illegal', handling: 'fail_row' })
        rules.push({ ruleId: String(++ruleSeq), materialCode: p.materials[0], specRange: '超出规格属性的取值范围', verdict: 'illegal', handling: 'to_mapping_queue' })
        rules.sort((a, b) => a.materialCode.localeCompare(b.materialCode) || a.verdict.localeCompare(b.verdict))
      }
      details.set(product.productId, {
        product,
        categoryId,
        categoryCode,
        categoryName: c.name,
        steel: c.steel,
        accepted: true,
        template: tpl,
        unitConversions: c.steel || longTail ? [] : protoConversions(p.unit ?? ''),
        compatRules: rules,
      })
      return product
    }

    return {
      categoryId,
      categoryCode,
      name: c.name,
      steel: c.steel,
      measureType,
      accepted: true,
      status: 'enabled',
      depth,
      targetDepth: meta ? meta.target : depth,
      templateCodes: [template.templateCode],
      products: [...c.products.map(toProduct), toProduct(null, c.products.length)],
      mappingRate: meta ? meta.map : null,
      mappingBacklog: meta ? meta.backlog : null,
      otherShare: meta ? meta.other : null,
    }
  })

  const logs = PROTO_LOGS.map((l, i): CategoryChangeLog => {
    const cat = categories.find((c) => c.name === l.cat) as Category
    return {
      logId: String(9000 - i),
      occurredAt: l.time,
      operatorName: l.by,
      objectType: 'category',
      objectId: cat.categoryId,
      objectName: cat.name,
      action: l.action,
      content: l.what,
      impact: l.impact,
      changeRef: null,
    }
  })
  return { templates, categories, details, logs }
}

function current(): State {
  return (state ??= build())
}

/** 回到原型的样子。测试里每个用例前调用 */
export function resetMasterCategoryMock(): void {
  state = null
}

function listLogs(params: { cursor?: string; pageSize?: number }): { items: CategoryChangeLog[]; nextCursor: string | null } {
  const size = params.pageSize ?? DEFAULT_PAGE_SIZE
  if (!Number.isInteger(size) || size < 1 || size > MAX_PAGE_SIZE) throw mockError(2003, '每页条数要在 1 到 100 之间')
  const all = current().logs
  let start = 0
  if (params.cursor !== undefined) {
    const at = all.findIndex((l) => l.logId === params.cursor)
    if (at < 0) throw mockError(2003, '游标不对')
    start = at + 1
  }
  const items = all.slice(start, start + size)
  const more = start + size < all.length
  return { items, nextCursor: more ? items[items.length - 1].logId : null }
}

export function masterCategoryMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listCategories', {
    handler: () => ({ categories: current().categories }),
    examples: [{ name: '原型的 8 个钢材大类和配套辅材', before: resetMasterCategoryMock }],
  })

  mocks.define('getCategoryProduct', {
    handler({ params }) {
      const detail = current().details.get(params.productId)
      if (!detail) throw mockError(3622, '品名不存在', 404)
      return detail
    },
    examples: [
      { name: '螺纹钢（建材模板，吨位）', params: { productId: '700101' }, before: resetMasterCategoryMock },
      { name: 'H 型钢（型材模板，第二维度是负差段）', params: { productId: '700601' } },
      { name: '工字钢（第二维度是公斤段，带口径）', params: { productId: '700602' } },
      { name: '钢筋连接套筒（按数量，有可换算的上传单位）', params: { productId: '700901' } },
      { name: '建筑钢材的“其他品名”归口', params: { productId: '700199' } },
      { name: '不存在', params: { productId: '404' }, error: 3622 },
    ],
  })

  mocks.define('listCategoryTemplates', {
    handler: () => ({ templates: current().templates }),
    examples: [{ name: '五个模板', before: resetMasterCategoryMock }],
  })

  mocks.define('listCategoryChangeLogs', {
    handler: ({ params }) => listLogs(params),
    examples: [
      { name: '第一页', before: resetMasterCategoryMock },
      { name: '一页两条', params: { pageSize: 2 } },
      { name: '接着取', params: { pageSize: 2, cursor: '8999' } },
      { name: '每页条数不对', params: { pageSize: 0 }, error: 2003 },
    ],
  })
}
