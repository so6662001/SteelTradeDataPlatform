/* 运营后台“全品类主数据工作台”里材质（牌号）与别名库、生产厂家与品牌这两部分的 mock（4 个只读的操作）。
 *
 * 示例数据是原型页面 docs/prototype/admin/master-category.html 用的那些：
 * - 各品名的材质取自原型的 mock.js（M.categories、M.nonSteel），用 proto() 取，不抄。
 * - 牌号的钢种、别名和国标、美标、日标、欧标对照（页面脚本里的 STD），品牌表（页面脚本里的 brands），
 *   变更日志里和牌号有关的那一条，都写在那个页面自己的脚本里，不在 mock.js 里；读原型文件只许经过 src/mock/prototype.ts，
 *   所以这几样是照页面的脚本转写在下面的（PROTO_ 开头的常量）。原型那一页改了，这里要跟着改。
 *
 * 和后端现在的行为对齐的地方：
 * - 只读。新增牌号、改别名、新增品牌、改关联都要走主数据变更流程，这里没有改的操作。
 * - 原型里“—”的对照牌号这里给 null；原型的牌号表里没有的牌号（配套辅材的 KTH330-08）只有名字，别的都是 null。
 * - 品牌按标识从小到大给，标准值“无品牌”排在最前面（原型把它放在最后一行，页面要怎么排由页面定）。
 * - 原型里关联了购买主体的品牌，这里给出归属企业的名称和归属依据；后端在企业档案的名称查询接上以前名称是 null，
 *   版本在主数据变更流程做出来以前是 null，页面两种都要能显示。
 * - 大类编码、品名标识原型里没有，和品类树的 mock（master-category.ts）、后端的初始数据用同一套。
 * - 变更日志只有已经生效的牌号、生产厂家、品牌的变更；原型那张表里别的行不在这个接口里。 */
import type { MaterialChangeLog, MaterialGrade, MillBrand } from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'

interface ProtoProduct {
  name: string
  materials: string[]
}

interface ProtoCategory {
  name: string
  products: ProtoProduct[]
}

/* ---- 以下到 PROTO_LOGS 为止，照原型页面的脚本转写 ---- */

/** 页面脚本里的 STD：钢种、别名、国标、美标、日标、欧标（近似对应），“—”表示没有直接对应的牌号 */
const PROTO_STD: Record<string, [string, string[], string, string, string, string]> = {
  HRB400E: ['热轧带肋钢筋 400 级（抗震）', ['三级螺纹', '抗震螺纹', 'HRB400', 'Ⅲ级抗震', '400E'], 'HRB400E', 'A615 Gr.60', 'SD390', 'B500B'],
  HRB500E: ['热轧带肋钢筋 500 级（抗震）', ['四级螺纹', 'HRB500', '500E'], 'HRB500E', 'A615 Gr.75', 'SD490', 'B500C'],
  HPB300: ['热轧光圆钢筋', ['一级钢', '光圆', '圆钢 300'], 'HPB300', 'A615 Gr.40', 'SR295', '—'],
  Q195: ['碳素结构钢', ['Q195L', '195'], 'Q195', 'A283 Gr.B', 'SS330', 'S185'],
  Q235B: ['碳素结构钢', ['Q235', '普碳', 'A3', '235B'], 'Q235B', 'A36', 'SS400', 'S235JR'],
  Q355B: ['低合金高强度结构钢', ['Q345B', '16Mn', '低合金', '355B'], 'Q355B', 'A572 Gr.50', 'SM490A', 'S355JR'],
  Q390B: ['低合金高强度结构钢', ['Q390', '390B'], 'Q390B', 'A572 Gr.55', '—', '—'],
  SPHC: ['热轧低碳钢（冲压用）', ['SPHC-P', '酸洗基料', '热轧冲压'], 'Q195 / 08Al', 'A1011 CS', 'SPHC', 'DD11'],
  DC01: ['冷轧低碳钢', ['DC01-A', '冷板 01', 'St12'], 'DC01', 'A1008 CS', 'SPCC', 'DC01'],
  SPCC: ['冷轧低碳钢（与 DC01 归并）', ['SPCC-SD', 'SPCC-1B', '冷轧一般用'], 'DC01', 'A1008 CS', 'SPCC', 'DC01'],
  'DX51D+Z': ['热镀锌低碳钢', ['DX51D', '镀锌 51D', 'DX51D+Z80'], 'DX51D+Z', 'A653 CS', 'SGCC', 'DX51D+Z'],
  SGCC: ['热镀锌低碳钢（与 DX51D+Z 归并）', ['SGCC-Z', '白铁皮', 'SGCC-Z80'], 'DX51D+Z', 'A653 CS', 'SGCC', 'DX51D+Z'],
  'TDC51D+Z': ['彩涂板（热镀锌基板）', ['彩钢', 'CGCC', '彩涂 51D'], 'TDC51D+Z', 'A755', 'CGCC', '—'],
  '20#': ['优质碳素结构钢', ['20 号钢', '20', 'S20C', '1020'], '20', '1020', 'S20C', 'C22E'],
  '45#': ['优质碳素结构钢', ['45 号钢', '45', 'S45C', '1045', 'C45'], '45', '1045', 'S45C', 'C45E'],
  '40Cr': ['合金结构钢', ['40 铬', '5140', 'SCr440', '41Cr4'], '40Cr', '5140', 'SCr440', '41Cr4'],
  '42CrMo': ['合金结构钢', ['42 铬钼', '4140', 'SCM440', '42CrMo4', '42CrMoA'], '42CrMo', '4140', 'SCM440', '42CrMo4'],
  GCr15: ['高碳铬轴承钢', ['轴承钢 15', '52100', 'SUJ2', '100Cr6'], 'GCr15', '52100', 'SUJ2', '100Cr6'],
  '20CrMnTi': ['合金结构钢（渗碳齿轮钢）', ['20 铬锰钛', '20CrMnTiH', '18CrMnTi'], '20CrMnTi', '—', '—', '—'],
  '304': ['奥氏体不锈钢', ['SUS304', '06Cr19Ni10', '0Cr18Ni9', '304 2B', '1.4301'], '06Cr19Ni10', '304', 'SUS304', '1.4301'],
  '201': ['奥氏体不锈钢（铬锰系）', ['SUS201', '12Cr17Mn6Ni5N', '201 J1', 'J4'], '12Cr17Mn6Ni5N', '201', 'SUS201', '1.4372'],
  '316L': ['奥氏体不锈钢（含钼）', ['SUS316L', '022Cr17Ni12Mo2', '00Cr17Ni14Mo2', '1.4404'], '022Cr17Ni12Mo2', '316L', 'SUS316L', '1.4404'],
}

/** 页面脚本里 STD 的先后（对象里写成数字的键在脚本里会排到前面，这里按写的先后列出来） */
const PROTO_STD_ORDER = [
  'HRB400E', 'HRB500E', 'HPB300', 'Q195', 'Q235B', 'Q355B', 'Q390B', 'SPHC', 'DC01', 'SPCC', 'DX51D+Z', 'SGCC', 'TDC51D+Z',
  '20#', '45#', '40Cr', '42CrMo', 'GCr15', '20CrMnTi', '304', '201', '316L',
]

interface ProtoBrand {
  id: string
  fixed?: boolean
  mill: string
  brand: string
  alias: string[]
  cats: string[]
  entity: string
  note?: string
  ver: string
}

/** 页面脚本里的 brands（生产厂家与品牌，MD-31）。企业名称都是虚构的 */
const PROTO_BRANDS: ProtoBrand[] = [
  { id: 'b1', mill: '东岳钢铁', brand: '东岳', alias: ['东岳钢铁', 'DY', '东岳牌'], cats: ['建筑钢材', '热轧板卷', '中厚板'], entity: '东岳钢铁集团有限公司', ver: 'MB-2026.11' },
  { id: 'b2', mill: '金江钢铁', brand: '金江', alias: ['金江钢铁', 'JJ'], cats: ['建筑钢材', '热轧板卷'], entity: '金江钢铁股份有限公司', ver: 'MB-2026.11' },
  { id: 'b3', mill: '太行钢铁', brand: '太行', alias: ['太行钢铁', '太钢行'], cats: ['建筑钢材', '型钢'], entity: '', note: '厂家资格审核中', ver: 'MB-2026.11' },
  { id: 'b4', mill: '海川特钢', brand: '海川', alias: ['海川特钢'], cats: ['优特钢'], entity: '', note: '该厂家尚未入驻', ver: 'MB-2026.11' },
  { id: 'b5', mill: '华固连接件制造', brand: '华固', alias: ['华固牌', 'HG'], cats: ['配套辅材'], entity: '华固连接件制造有限公司', ver: 'MB-2026.11' },
  { id: 'b6', mill: '华固连接件制造', brand: 'HG-LOCK', alias: ['HGLOCK', 'HG 锁扣'], cats: ['配套辅材'], entity: '华固连接件制造有限公司', ver: 'MB-2026.11' },
  { id: 'b7', mill: '鲁中管件集团', brand: '鲁中', alias: ['鲁中管件', 'LZ'], cats: ['配套辅材'], entity: '鲁中管件集团有限公司', ver: 'MB-2026.11' },
  { id: 'b8', mill: '鲁中钢铁', brand: '鲁中', alias: ['鲁中钢铁'], cats: ['建筑钢材'], entity: '', note: '该厂家尚未入驻；与配套辅材的“鲁中”不是同一个品牌', ver: 'MB-2026.11' },
  { id: 'b0', fixed: true, mill: '', brand: '无品牌', alias: ['无', '/', '空', '杂牌', '散件'], cats: ['配套辅材'], entity: '', ver: 'MB-2026.11' },
]

/** 页面脚本里编辑品牌的表单上“归属依据”的示例写法 */
const PROTO_BASIS = '商标注册证 第 1234567 号（示例）'

/** 页面脚本的变更日志里和牌号有关的那一条 */
const PROTO_LOGS = [
  { time: '2026-11-15T14:30:00+08:00', by: '赵启明', obj: '优特钢 · 牌号对照', what: '新增 86 组国标、美标、日标、欧标牌号对照，别名 412 个', impact: '映射率 +1.8 个百分点', ver: 'MD-2026.11.1' },
]

/* ---- 原型里没有、和品类树的 mock、后端初始数据用同一套的编码 ---- */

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

const CATEGORY_CODE_PATTERN = /^[A-Z][A-Z0-9_]{0,31}$/
const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100

interface State {
  grades: MaterialGrade[]
  /** 品名标识 → 这个品名用到的牌号（按牌号标识从小到大）；归口项是空的 */
  byProduct: Map<string, MaterialGrade[]>
  brands: MillBrand[]
  logs: MaterialChangeLog[]
}

let state: State | null = null

function orNull(text: string): string | null {
  return text === '—' ? null : text
}

function buildGrades(protoCats: ProtoCategory[]): MaterialGrade[] {
  const codes = [...PROTO_STD_ORDER]
  for (const c of protoCats) for (const p of c.products) for (const m of p.materials) if (!codes.includes(m)) codes.push(m)
  return codes.map((code, i): MaterialGrade => {
    const std = PROTO_STD[code]
    return {
      gradeId: String(720001 + i),
      code,
      steelFamily: std ? std[0] : null,
      standard: null,
      gbGrade: std ? orNull(std[2]) : null,
      astmGrade: std ? orNull(std[3]) : null,
      jisGrade: std ? orNull(std[4]) : null,
      enGrade: std ? orNull(std[5]) : null,
      status: 'enabled',
      aliases: std ? [...std[1]] : [],
    }
  })
}

function buildBrands(): MillBrand[] {
  const millIds = new Map<string, string>()
  const ownerIds = new Map<string, string>()
  const idOf = (ids: Map<string, string>, name: string, base: number): string => {
    if (!ids.has(name)) ids.set(name, String(base + ids.size + 1))
    return ids.get(name) as string
  }
  return PROTO_BRANDS.map((b): MillBrand => {
    const linked = b.entity !== ''
    return {
      brandId: String(730000 + Number(b.id.slice(1))),
      name: b.brand,
      standardValue: b.fixed === true,
      millId: b.fixed ? null : idOf(millIds, b.mill, 731000),
      millName: b.fixed ? null : b.mill,
      groupName: null,
      aliases: [...b.alias],
      categoryCodes: b.cats.map((c) => CATEGORY_CODE[c]),
      ownerEnterpriseId: linked ? idOf(ownerIds, b.entity, 9300100) : null,
      ownerName: linked ? b.entity : null,
      ownerBasis: linked ? PROTO_BASIS : null,
      linkNote: linked ? null : (b.note ?? null),
      status: 'enabled',
      version: b.ver,
    }
  }).sort((a, b) => Number(a.brandId) - Number(b.brandId))
}

function build(): State {
  const protoCats: ProtoCategory[] = [...proto<ProtoCategory[]>('M.categories'), ...proto<ProtoCategory[]>('M.nonSteel')]
  const grades = buildGrades(protoCats)
  const byProduct = new Map<string, MaterialGrade[]>()
  protoCats.forEach((c, ci) => {
    /* 品名标识和品类树的 mock 是同一个算法：大类从 7001 起，品名在大类里从 01 起，归口项是 99 */
    c.products.forEach((p, pi) => {
      byProduct.set(String((7001 + ci) * 100 + pi + 1), grades.filter((g) => p.materials.includes(g.code)))
    })
    byProduct.set(String((7001 + ci) * 100 + 99), [])
  })
  const brands = buildBrands()
  const special = grades.find((g) => g.code === '20#') as MaterialGrade
  const hg = brands.find((b) => b.name === '华固') as MillBrand
  /* 第一条原型里没有：原型的变更日志没有品牌的行，这一条是照接口的字段写的一个例子（把“华固”关联到企业），好让页面看得到品牌这一种 */
  const logs: MaterialChangeLog[] = [
    {
      logId: '9100',
      occurredAt: '2026-11-25T09:40:00+08:00',
      operatorName: '赵启明',
      objectType: 'brand',
      objectId: hg.brandId,
      objectName: hg.name,
      action: 'link',
      content: `关联到企业 ${hg.ownerEnterpriseId}，归属依据：${PROTO_BASIS}`,
      impact: null,
      changeRef: hg.version,
    },
    ...PROTO_LOGS.map((l, i): MaterialChangeLog => ({
      logId: String(9099 - i),
      occurredAt: l.time,
      operatorName: l.by,
      objectType: 'grade',
      objectId: special.gradeId,
      objectName: l.obj,
      action: 'create',
      content: l.what,
      impact: l.impact,
      changeRef: l.ver,
    })),
  ]
  return { grades, byProduct, brands, logs }
}

function current(): State {
  return (state ??= build())
}

/** 回到原型的样子。测试里每个用例前调用 */
export function resetMasterMaterialMock(): void {
  state = null
}

function page<T>(all: T[], idOf: (item: T) => string, params: { cursor?: string; pageSize?: number }): { items: T[]; nextCursor: string | null } {
  const size = params.pageSize ?? DEFAULT_PAGE_SIZE
  if (!Number.isInteger(size) || size < 1 || size > MAX_PAGE_SIZE) throw mockError(2003, '每页条数要在 1 到 100 之间')
  let start = 0
  if (params.cursor !== undefined) {
    const at = all.findIndex((item) => idOf(item) === params.cursor)
    if (at < 0) throw mockError(2003, '游标不对')
    start = at + 1
  }
  const items = all.slice(start, start + size)
  const more = start + size < all.length
  return { items, nextCursor: more ? idOf(items[items.length - 1]) : null }
}

export function masterMaterialMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listMaterialGrades', {
    handler: ({ params }) => page(current().grades, (g) => g.gradeId, params),
    examples: [
      { name: '第一页（20 个）', before: resetMasterMaterialMock },
      { name: '接着取', params: { cursor: '720020' } },
      { name: '一页取完', params: { pageSize: 100 } },
      { name: '每页条数不对', params: { pageSize: 0 }, error: 2003 },
    ],
  })

  mocks.define('listProductMaterialGrades', {
    handler({ params }) {
      const items = current().byProduct.get(params.productId)
      if (!items) throw mockError(3622, '品名不存在', 404)
      return { items }
    },
    examples: [
      { name: '螺纹钢用到的牌号', params: { productId: '700101' }, before: resetMasterMaterialMock },
      { name: '脚手架扣件（配套辅材，牌号只有名字）', params: { productId: '700902' } },
      { name: '建筑钢材的“其他品名”归口，没有牌号', params: { productId: '700199' } },
      { name: '不存在', params: { productId: '404' }, error: 3622 },
    ],
  })

  mocks.define('listMillBrands', {
    handler({ params }) {
      const { categoryCode, ...rest } = params
      if (categoryCode !== undefined && !CATEGORY_CODE_PATTERN.test(categoryCode)) throw mockError(2003, '大类编码的写法不对')
      const all = current().brands.filter((b) => categoryCode === undefined || b.categoryCodes.includes(categoryCode))
      return page(all, (b) => b.brandId, rest)
    },
    examples: [
      { name: '全部品牌（原型的 8 个品牌和“无品牌”）', before: resetMasterMaterialMock },
      { name: '只看配套辅材的', params: { categoryCode: 'AUX_MATERIAL' } },
      { name: '只看建筑钢材的，一页两条', params: { categoryCode: 'CONSTRUCTION_STEEL', pageSize: 2 } },
      { name: '接着取', params: { categoryCode: 'CONSTRUCTION_STEEL', pageSize: 2, cursor: '730002' } },
      { name: '大类编码的写法不对', params: { categoryCode: '配套辅材' }, error: 2003 },
    ],
  })

  mocks.define('listMaterialChangeLogs', {
    handler: ({ params }) => page(current().logs, (l) => l.logId, params),
    examples: [
      { name: '第一页', before: resetMasterMaterialMock },
      { name: '一页一条', params: { pageSize: 1 } },
      { name: '接着取', params: { pageSize: 1, cursor: '9100' } },
      { name: '游标不对', params: { cursor: 'x' }, error: 2003 },
    ],
  })
}
