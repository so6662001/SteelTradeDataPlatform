/* 运营后台“全品类主数据工作台”里统计维度模板、分段字典、标准取值表、规格归一这一部分的 mock（5 个只读的操作）。
 *
 * 示例数据是原型页面 docs/prototype/admin/master-category.html 用的那些，都取自原型的 mock.js，用 proto() 取，不抄：
 * - 各模板披露层级的叫法（M.DIM_TPL 的 path，型材取 valPath）；
 * - 管材、板材各品名的标准规格和标准取值（M.FLAT）、取值的显示写法（M.fmtVal）；
 * - 螺纹钢、H 型钢、角钢、钢筋连接套筒的标准规格和它们归到哪个规格段（M.FINE），各品名的规格段（品名的 bands）；
 * - 型材的公斤段和负差段（M.DIM2）、分段字典的生效日期（M.BAND_VER）；
 * - 公称口径与外径对照表（M.PIPE_DN）、外径匹配容差（M.DN_TOL）、方矩管的规格合并组（M.SQ_GROUPS）、
 *   哪些品名按公称口径、按边长归一（M.DN_PRODS、M.SQ_PRODS）、型材理论重量（M.THEO_KG）；
 * - “试一试”直接调原型的归一函数（M.parseSpec），管材、板材的品名和原型算出来的一样。
 *
 * 和后端现在的行为对齐的地方：
 * - 只读。新增标准规格、建合并组、调容差、编辑分段点都要走主数据变更流程，这里没有改的操作。
 * - 品名标识、模板编码、维度标识和后端迁移脚本里的初始数据用同一套（品名标识的算法和品类树的 mock 一样）。
 * - 数值段的上下界：原型只有段名，这里照后端初始数据的口径从段名里的数字补出来（见 withBounds；T-M1-13 加的，
 *   分段点编辑器要用）：分界点是除最小一段以外各段的起点，最小一段不设下界、最大一段不设上界；公斤段按比值存（97% 是 0.97）。
 *   段名里没有数字的（按系列、型式归的段）上下界仍然是 null。
 * - 原型没有别名和候选取值的示例数据，这里各放一个，页面两种都要能显示（写在下面的 EXTRA_ 常量里）。
 * - 变更日志：原型那张表混着品类树、披露粒度的记录，属于这个接口的只有“启用分段字典”一条，照页面的脚本转写（PROTO_LOG）。
 *   合并组、别名、容差的记录在原型里是操作以后才生成的，没有现成的示例；这里照页面脚本生成内容的写法各编了一条
 *   （EXTRA_LOGS，人名用原型里的两位主数据管理员，时间是编的），让页面能显示各种“历史数据怎么办”。 */
import type {
  DimensionBand,
  DimensionBandKind,
  DimensionChangeLog,
  DimensionDef,
  DimensionDnEntry,
  DimensionMergeGroup,
  DimensionNormRules,
  DimensionProduct,
  DimensionProductDim,
  DimensionRollupLevel,
  DimensionSpecNorm,
  DimensionStdValue,
  DimensionTemplate,
  DimensionTrial,
  DimensionTrialValue,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'

interface ProtoProduct {
  name: string
  bands?: string[]
}

interface ProtoCategory {
  name: string
  steel: boolean
  products: ProtoProduct[]
}

interface ProtoDim {
  name: string
  unit: string
}

interface ProtoTemplate {
  key: string
  name: string
  dims: ProtoDim[]
  path: string[]
  valPath?: string[]
}

interface ProtoFlat {
  d1: (string | number)[]
  d2: number[]
  sq?: string[]
}

interface ProtoParsed {
  fail?: string
  d1Name?: string
  d2Name?: string
  d1?: string
  d2?: string
  warn?: boolean
  extra?: string
  steps?: string[]
}

/* ---- 原型里没有、和后端初始数据用同一套的编码 ---- */

const TEMPLATE_CODE: Record<string, string> = { 建材: 'CONSTRUCTION', 板材: 'PLATE', 管材: 'PIPE', 型材: 'SECTION', 其他: 'OTHER' }
const DIM_ID: Record<string, string[]> = { 建材: ['71011'], 板材: ['71021', '71022'], 管材: ['71031', '71032'], 型材: ['71041', '71042'], 其他: ['71051'] }
const DIM_CODE: Record<string, string[]> = { 建材: ['SPEC'], 板材: ['THICKNESS', 'WIDTH'], 管材: ['SPEC', 'WALL_THICKNESS'], 型材: ['SPEC', 'DIM2'], 其他: ['SPEC'] }
/** 披露层级路径各级到多细，PRD 08 第 3.2 节。型材第二级是两条并列的走法 */
const GRAINS: Record<string, [number, number, DimensionRollupLevel['dim1Grain'], DimensionRollupLevel['dim2Grain']][]> = {
  建材: [[1, 1, 'value', 'none'], [2, 1, 'band', 'none'], [3, 1, 'all', 'none']],
  板材: [[1, 1, 'value', 'value'], [2, 1, 'value', 'all'], [3, 1, 'all', 'all']],
  管材: [[1, 1, 'value', 'value'], [2, 1, 'value', 'all'], [3, 1, 'all', 'all']],
  型材: [[1, 1, 'value', 'band'], [2, 1, 'value', 'all'], [2, 2, 'band', 'band'], [3, 1, 'band', 'all'], [4, 1, 'all', 'all']],
  其他: [[1, 1, 'value', 'none'], [2, 1, 'band', 'none'], [3, 1, 'all', 'none']],
}
const SECTION_BRANCH_LABELS = ['规格（不分段）', '规格段 × 段']

/* ---- 原型没有示例、为了让页面两种都能显示而放的 ---- */

const EXTRA_CANDIDATE = { product: '热轧卷板', value: 6.5 }
const EXTRA_ALIAS = { product: '焊管', spec: 'DN50', text: '二寸管', enterpriseId: null }

type LogSample = Pick<DimensionChangeLog, 'occurredAt' | 'operatorName' | 'changeType' | 'objectType' | 'objectName' | 'content' | 'impact' | 'historyHandling' | 'targetCode' | 'rawText' | 'fromPending'>

/* ---- 照原型页面脚本里的变更日志转写（属于这个接口的那一条） ---- */

const PROTO_LOG: LogSample = { occurredAt: '2026-11-25T09:40:00+08:00', operatorName: '赵启明', changeType: 'band_publish', objectType: 'band_scheme', objectName: '分段字典 BD-2026.11', content: '启用模板 DT-V1 与分段字典 BD-2026.11（壁厚段、厚度段、宽度段、公斤段、负差段；型材第二维度按品名配置：H 型钢用负差段，工字钢、槽钢、角钢用公斤段；复核人 林若彤）', impact: '全部品名', historyHandling: 'recalc', targetCode: null, rawText: null, fromPending: false }

/* ---- 原型里操作以后才生成、没有现成示例的三种记录：内容照页面脚本生成的写法，人名取原型的，时间是编的 ---- */

const EXTRA_LOGS: LogSample[] = [
  { occurredAt: '2026-11-27T15:20:00+08:00', operatorName: '林若彤', changeType: 'merge_group_save', objectType: 'merge_group', objectName: '40*80/60*60', content: '新建规格合并组“40*80/60*60”', impact: '方矩管、镀锌带方矩管、热镀锌方矩管在厂家端的行随之变化；历史数据默认不重算，趋势图标注口径变更', historyHandling: 'recalc', targetCode: '40*80/60*60', rawText: null, fromPending: false },
  { occurredAt: '2026-11-27T10:05:00+08:00', operatorName: '林若彤', changeType: 'alias_add', objectType: 'alias', objectName: '二寸管', content: '“二寸管”登记为 DN50 的别名', impact: '已经入库的待归一数据进入归一回补批次', historyHandling: 'backfill', targetCode: 'DN50', rawText: '二寸管', fromPending: true },
  { occurredAt: '2026-11-26T16:30:00+08:00', operatorName: '赵启明', changeType: 'tolerance_adjust', objectType: 'tolerance', objectName: '外径匹配容差', content: '外径匹配容差由 ±1 mm 改为 ±0.5 mm', impact: '焊管、镀锌管的外径写法按新容差归一；已经入库的数据不移出', historyHandling: 'keep', targetCode: null, rawText: null, fromPending: false },
]

const DEFAULT_PAGE_SIZE = 20
const MAX_PAGE_SIZE = 100
const MAX_SPEC_LENGTH = 100

interface ProductInfo {
  productId: string
  name: string
  tpl: string
  bands: string[]
}

interface State {
  templates: DimensionTemplate[]
  products: Map<string, ProductInfo>
  rules: DimensionNormRules
  logs: DimensionChangeLog[]
}

let state: State | null = null
let idSeq = 0

function nextId(): string {
  return String(7_200_000 + ++idSeq)
}

function specNormOf(tpl: string, product: string | null): DimensionSpecNorm {
  if (tpl !== '管材') return 'exact'
  if (product !== null && proto<string[]>('M.SQ_PRODS').includes(product)) return 'square_tube'
  if (product !== null && proto<string[]>('M.DN_PRODS').includes(product)) return 'nominal_dn'
  return 'outer_diameter'
}

/** 一个模板第 seq 个维度的定义。productId 不是 null 时是这个品名另有的定义（只有管材的规格有） */
function defOf(tpl: string, seq: number, productId: string | null, productName: string | null): DimensionDef {
  const t = proto<Record<string, ProtoTemplate>>('M.DIM_TPL')[tpl]
  const dim = t.dims[seq - 1]
  const flat = tpl === '管材' || tpl === '板材'
  const spec = DIM_CODE[tpl][seq - 1] === 'SPEC'
  const numeric = flat && !spec
  const otherOf = proto<(n: string) => string>('M.otherOf')
  const blankOf = proto<(n: string) => string>('M.blankOf')
  return {
    dimId: DIM_ID[tpl][seq - 1],
    seq,
    dimCode: DIM_CODE[tpl][seq - 1],
    name: dim.name,
    unit: dim.unit || null,
    productId,
    discloseMode: flat ? 'actual' : 'banded',
    valueSource: numeric ? 'value_table' : DIM_CODE[tpl][seq - 1] === 'DIM2' ? 'product_dim2' : 'spec_list',
    specNorm: numeric ? 'numeric' : DIM_CODE[tpl][seq - 1] === 'DIM2' ? 'none' : specNormOf(tpl, productName),
    roundScale: numeric ? (dim.name === '宽度' ? 0 : 2) : null,
    otherLabel: numeric ? otherOf(dim.name) : null,
    blankLabel: DIM_CODE[tpl][seq - 1] === 'DIM2' ? proto<string>('M.UNBANDED') : numeric && dim.name !== '厚度' ? blankOf(dim.name) : null,
  }
}

function buildProducts(): Map<string, ProductInfo> {
  const catTpl = proto<Record<string, string>>('M.CAT_TPL')
  const cats: ProtoCategory[] = [...proto<ProtoCategory[]>('M.categories'), ...proto<ProtoCategory[]>('M.nonSteel')]
  const products = new Map<string, ProductInfo>()
  cats.forEach((c, ci) => {
    const tpl = c.steel ? catTpl[c.name] : '其他'
    c.products.forEach((p, pi) => {
      const productId = String((7001 + ci) * 100 + pi + 1)
      products.set(productId, { productId, name: p.name, tpl, bands: p.bands ?? [] })
    })
    products.set(String((7001 + ci) * 100 + 99), { productId: String((7001 + ci) * 100 + 99), name: '其他品名', tpl: '其他', bands: [] })
  })
  return products
}

function buildTemplates(products: Map<string, ProductInfo>): DimensionTemplate[] {
  const tpls = proto<Record<string, ProtoTemplate>>('M.DIM_TPL')
  return Object.values(tpls).map((t): DimensionTemplate => {
    const dims: DimensionDef[] = []
    t.dims.forEach((_, i) => {
      dims.push(defOf(t.key, i + 1, null, null))
      if (t.key === '管材' && i === 0) {
        for (const p of products.values()) {
          const norm = p.tpl === '管材' ? specNormOf('管材', p.name) : 'outer_diameter'
          if (norm !== 'outer_diameter') dims.push(defOf('管材', 1, p.productId, p.name))
        }
      }
    })
    /* 型材取 valPath：第二级是“【规格（不分段）、规格段 × 段】”两条并列的走法，拆成两行 */
    const path = t.valPath ?? t.path
    const labels = t.key === '型材' ? [path[0], ...SECTION_BRANCH_LABELS, path[2], path[3]] : path
    const rollup = GRAINS[t.key].map(([levelNo, branchNo, dim1Grain, dim2Grain], i): DimensionRollupLevel => ({ levelNo, branchNo, label: labels[i], dim1Grain, dim2Grain }))
    return { templateCode: TEMPLATE_CODE[t.key], name: t.name, dims, rollup }
  })
}

function mergeGroups(): DimensionMergeGroup[] {
  return proto<string[][]>('M.SQ_GROUPS').map((members, i) => ({ groupId: String(7_600_001 + i), name: members.join('/'), family: 'square_tube', members: [...members] }))
}

function buildRules(products: Map<string, ProductInfo>): DimensionNormRules {
  const dnEntries: DimensionDnEntry[] = []
  let seq = 0
  for (const x of proto<{ dn: string; ods: number[]; names: string[] }[]>('M.PIPE_DN')) {
    x.ods.forEach((od, i) => dnEntries.push({ mapId: String(7_500_000 + ++seq), dnCode: x.dn, kind: i === 0 ? 'std_od' : 'od', text: String(od), numValue: od }))
    x.names.forEach((name) => dnEntries.push({ mapId: String(7_500_000 + ++seq), dnCode: x.dn, kind: 'inch', text: name, numValue: null }))
  }
  const families = [...products.values()]
    .filter((p) => p.tpl === '管材' && specNormOf('管材', p.name) !== 'outer_diameter')
    .map((p) => ({ productId: p.productId, dimId: DIM_ID.管材[0], specNorm: specNormOf('管材', p.name) }))
  return { toleranceMm: proto<{ v: number }>('M.DN_TOL').v, dnEntries, mergeGroups: mergeGroups(), families }
}

function buildLogs(products: Map<string, ProductInfo>): DimensionChangeLog[] {
  const pipe = [...products.values()].find((p) => p.name === EXTRA_ALIAS.product) as ProductInfo
  return [...EXTRA_LOGS, PROTO_LOG].map((l, i): DimensionChangeLog => ({
    ...l,
    logId: String(9300 - i),
    reviewedAt: l.occurredAt,
    objectId: String(7_600_003 - i),
    productId: l.objectType === 'alias' ? pipe.productId : null,
    dimId: l.objectType === 'alias' ? DIM_ID.管材[0] : null,
    enterpriseId: null,
    changeRef: null,
  }))
}

function current(): State {
  if (state === null) {
    idSeq = 0
    const products = buildProducts()
    state = { templates: buildTemplates(products), products, rules: buildRules(products), logs: buildLogs(products) }
  }
  return state
}

/** 回到原型的样子。测试里每个用例前调用 */
export function resetMasterDimensionMock(): void {
  state = null
}

function specValue(code: string, sortNo: number, bandName: string | null): DimensionStdValue {
  return { valueId: nextId(), code, displayName: code, numValue: null, sortNo, status: 'enabled', bandName }
}

function numValue(v: number, sortNo: number, status: DimensionStdValue['status'] = 'enabled'): DimensionStdValue {
  return { valueId: nextId(), code: String(v), displayName: proto<(n: number) => string>('M.fmtVal')(v), numValue: v, sortNo, status, bandName: null }
}

function namedBands(names: string[], members: string[][] | null): DimensionBand[] {
  return names.map((name, i) => ({ bandId: nextId(), seq: i + 1, name, lower: null, upper: null, members: members ? members[i] : [] }))
}

function noBands(): Pick<DimensionProductDim, 'bandKind' | 'bandVersionNo' | 'bandEffectiveDate' | 'bands'> {
  return { bandKind: null, bandVersionNo: null, bandEffectiveDate: null, bands: [] }
}

/** 给数值段补上下界（T-M1-13 加的）：口径和后端的初始数据一样，见文件头的说明。段名里有一个没有数字的就都不补 */
function withBounds(kind: DimensionBandKind, bands: DimensionBand[]): DimensionBand[] {
  if (kind === 'group' || bands.length < 2) return bands
  const starts = bands.map((b) => Number((b.name.match(/\d+(?:\.\d+)?/) ?? [NaN])[0]) / (kind === 'ratio' ? 100 : 1))
  if (starts.some((v) => Number.isNaN(v))) return bands
  /* 从大到小排的（公斤段）先倒过来算 */
  const order = bands.map((_, i) => i)
  if (/以上/.test(bands[0].name)) order.reverse()
  return bands.map((b, i) => {
    const at = order.indexOf(i)
    return { ...b, lower: at === 0 ? null : starts[i], upper: at === order.length - 1 ? null : starts[order[at + 1]] }
  })
}

function withBands(kind: DimensionBandKind, bands: DimensionBand[]): Pick<DimensionProductDim, 'bandKind' | 'bandVersionNo' | 'bandEffectiveDate' | 'bands'> {
  return { bandKind: kind, bandVersionNo: 1, bandEffectiveDate: proto<{ eff: string }>('M.BAND_VER').eff, bands: withBounds(kind, bands) }
}

function productOf(productId: string): DimensionProduct {
  const p = current().products.get(productId)
  if (!p) throw mockError(3622, '品名不存在', 404)
  const tplName = proto<Record<string, ProtoTemplate>>('M.DIM_TPL')[p.tpl].name
  const flat = proto<Record<string, ProtoFlat>>('M.FLAT')[p.name]
  const fine = proto<Record<string, string[][]>>('M.FINE')[p.name]
  const dims: DimensionProductDim[] = []

  if (flat) {
    const own = p.tpl === '管材' && specNormOf('管材', p.name) !== 'outer_diameter'
    const first: DimensionStdValue[] = p.tpl === '板材'
      ? (flat.d1 as number[]).map((v, i) => numValue(v, (i + 1) * 10))
      : (flat.sq ?? (flat.d1 as string[])).map((code, i) => specValue(code, (i + 1) * 10, null))
    if (p.name === EXTRA_CANDIDATE.product) first.push(numValue(EXTRA_CANDIDATE.value, (first.length + 1) * 10, 'candidate'))
    const alias = p.name === EXTRA_ALIAS.product ? first.find((v) => v.code === EXTRA_ALIAS.spec) : undefined
    dims.push({
      def: defOf(p.tpl, 1, own ? p.productId : null, p.name),
      values: first,
      aliases: alias ? [{ aliasId: nextId(), aliasText: EXTRA_ALIAS.text, valueId: alias.valueId, enterpriseId: EXTRA_ALIAS.enterpriseId }] : [],
      ...noBands(),
    })
    dims.push({ def: defOf(p.tpl, 2, null, p.name), values: flat.d2.map((v, i) => numValue(v, (i + 1) * 10)), aliases: [], ...noBands() })
  } else {
    const values = fine ? fine.flatMap((group, gi) => group.map((code) => ({ code, band: p.bands[gi] }))).map((x, i) => specValue(x.code, (i + 1) * 10, x.band)) : []
    dims.push({
      def: defOf(p.tpl, 1, null, p.name),
      values,
      aliases: [],
      ...(p.bands.length ? withBands(fine ? 'group' : 'cut', namedBands(p.bands, fine ?? null)) : noBands()),
    })
    if (p.tpl === '型材') {
      const dim2 = proto<Record<string, [string, string[]]>>('M.DIM2')[p.name]
      dims.push({
        def: defOf('型材', 2, null, p.name),
        values: [],
        aliases: [],
        ...(dim2 ? withBands(dim2[0] === '公斤' ? 'ratio' : 'cut', namedBands(dim2[1], null)) : noBands()),
      })
    }
  }

  const theory = p.tpl === '型材'
    ? Object.entries(proto<Record<string, number>>('M.THEO_KG'))
      .filter(([model]) => (p.name === '角钢' && model.startsWith('∠')) || (p.name === 'H 型钢' && model.startsWith('H')) || ((p.name === '工字钢' || p.name === '槽钢') && model.endsWith(p.name)))
      .map(([model, kg]) => ({ weightId: nextId(), modelCode: model.replace(/\s*(工字钢|槽钢)$/, ''), kgPerMeter: kg, standard: null }))
    : []

  return {
    productId: p.productId,
    productName: p.name,
    templateCode: TEMPLATE_CODE[p.tpl],
    templateName: tplName,
    dims,
    mergeGroups: specNormOf(p.tpl, p.name) === 'square_tube' ? mergeGroups() : [],
    theoryWeights: theory,
  }
}

/** 原型归一出来的一个维度：对上了取值表里的一个取值，或者是“其他壁厚”“未填宽度”这样的成员。合并组的组名由调用的一方再对到成员上 */
function trialValue(seq: number, dim: DimensionProductDim, label: string): DimensionTrialValue {
  const hit = dim.values.find((v) => v.status === 'enabled' && (v.displayName === label || v.code === label))
  const other = !hit && label === dim.def.otherLabel
  const blank = !hit && label === dim.def.blankLabel
  return {
    seq,
    dimId: dim.def.dimId,
    dimName: dim.def.name,
    kind: other ? 'other' : blank ? 'blank' : 'matched',
    valueId: hit ? hit.valueId : null,
    code: hit ? hit.code : null,
    label,
    bandName: hit ? hit.bandName : null,
    hint: other ? 'DIM_VALUE_UNLISTED' : null,
  }
}

function trial(productId: string, spec: string): DimensionTrial {
  if (!productId || typeof spec !== 'string' || !spec.trim()) throw mockError(2002, '品名和规格写法都要给')
  if (spec.length > MAX_SPEC_LENGTH) throw mockError(2003, '规格写法不超过一百个字')
  const product = productOf(productId)
  const text = spec.trim().replace(/[×xX＊]/g, '*').replace(/φ|Ф|ф/g, 'Φ')
  const base = { productId, text, specCode: null, mergeGroup: null, stdOuterDiameter: null, extra: null }
  const parsed = proto<(name: string, raw: string) => ProtoParsed | null | undefined>('M.parseSpec')(product.productName, spec)

  if (!parsed) {
    /* 建材、型材、其他品类：原型没有归一的函数。清单里有的对上，没有的按原写法保留 */
    const dim = product.dims[0]
    const hit = dim.values.find((v) => v.code === text)
    const value: DimensionTrialValue = hit
      ? { seq: 1, dimId: dim.def.dimId, dimName: dim.def.name, kind: 'matched', valueId: hit.valueId, code: hit.code, label: hit.displayName, bandName: hit.bandName, hint: null }
      : { seq: 1, dimId: dim.def.dimId, dimName: dim.def.name, kind: 'unlisted', valueId: null, code: null, label: text, bandName: null, hint: null }
    return { ...base, pending: false, pendingReason: null, dims: [value], specCode: hit ? hit.code : null, steps: [hit ? text + ' 在标准规格清单内' : text + ' 不在标准规格清单内，按原写法保留'] }
  }
  if (parsed.fail) return { ...base, pending: true, pendingReason: parsed.fail, dims: [], steps: parsed.steps ?? [] }

  const d1 = trialValue(1, product.dims[0], parsed.d1 as string)
  const d2 = trialValue(2, product.dims[1], parsed.d2 as string)
  /* 合并组：原型给的第一维度是“40*80/60*60”这样的组名，归到的是组里写法对得上的那个规格 */
  const group = product.mergeGroups.find((g) => g.name === parsed.d1)
  let specCode = d1.code
  if (group) {
    const sides = (text.match(/\d+(?:\.\d+)?/g) ?? []).slice(0, 2).map(Number).sort((a, b) => a - b).join('*')
    const member = product.dims[0].values.find((v) => v.code === sides) ?? product.dims[0].values.find((v) => group.members.includes(v.code))
    if (member) {
      specCode = member.code
      d1.kind = 'matched'
      d1.valueId = member.valueId
      d1.code = member.code
    }
  }
  const dn = product.dims[0].def.specNorm === 'nominal_dn' ? current().rules.dnEntries.find((e) => e.dnCode === specCode && e.kind === 'std_od') : undefined
  return {
    ...base,
    pending: false,
    pendingReason: null,
    dims: [d1, d2],
    specCode: product.dims[0].def.valueSource === 'spec_list' ? specCode : null,
    mergeGroup: group ? group.name : null,
    stdOuterDiameter: dn ? dn.numValue : null,
    extra: parsed.extra ? parsed.extra : null,
    steps: parsed.steps ?? [],
  }
}

function listLogs(params: { cursor?: string; pageSize?: number }): { items: DimensionChangeLog[]; nextCursor: string | null } {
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

export function masterDimensionMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listDimensionTemplates', {
    handler: () => ({ templates: current().templates }),
    examples: [{ name: '五个模板的维度定义和披露层级路径', before: resetMasterDimensionMock }],
  })

  mocks.define('getDimensionProduct', {
    handler: ({ params }) => productOf(params.productId),
    examples: [
      { name: '方矩管（不分段，按边长归一，有规格合并组）', params: { productId: '700504' }, before: resetMasterDimensionMock },
      { name: '焊管（按公称口径归一，有一个别名）', params: { productId: '700501' } },
      { name: '热轧卷板（厚度、宽度两张取值表，有一个候选取值）', params: { productId: '700201' } },
      { name: '螺纹钢（规格逐个归到规格段）', params: { productId: '700101' } },
      { name: 'H 型钢（负差段，有理论重量）', params: { productId: '700601' } },
      { name: '工字钢（公斤段）', params: { productId: '700602' } },
      { name: '建筑钢材的“其他品名”归口', params: { productId: '700199' } },
      { name: '不存在', params: { productId: '404' }, error: 3622 },
    ],
  })

  mocks.define('getDimensionNormRules', {
    handler: () => current().rules,
    examples: [{ name: '容差、公称口径与外径对照表、合并组', before: resetMasterDimensionMock }],
  })

  mocks.define('tryDimensionNorm', {
    handler: ({ params }) => trial(params.productId, params.spec),
    examples: [
      { name: '方矩管 100*50*2.75：小边在前', params: { productId: '700504', spec: '100*50*2.75' }, before: resetMasterDimensionMock },
      { name: '方矩管 80×40×2.5：归到合并组', params: { productId: '700504', spec: '80×40×2.5' } },
      { name: '焊管 60*3.5：外径归到公称口径', params: { productId: '700501', spec: '60*3.5' } },
      { name: '焊管 20*2.5：两边都对得上，不自动归一', params: { productId: '700501', spec: '20*2.5' } },
      { name: '热轧卷板 2.75*1265*C：宽度不在取值表里', params: { productId: '700201', spec: '2.75*1265*C' } },
      { name: '螺纹钢 Φ16：清单里有', params: { productId: '700101', spec: 'Φ16' } },
      { name: '螺纹钢 Φ50：清单里没有，按原写法保留', params: { productId: '700101', spec: 'Φ50' } },
      { name: '品名不存在', params: { productId: '404', spec: '100*50' }, error: 3622 },
      { name: '规格写法是空白', params: { productId: '700504', spec: ' ' }, error: 2002 },
      { name: '规格写法太长', params: { productId: '700504', spec: '1'.repeat(101) }, error: 2003 },
    ],
  })

  mocks.define('listDimensionChangeLogs', {
    handler: ({ params }) => listLogs(params),
    examples: [
      { name: '第一页', before: resetMasterDimensionMock },
      { name: '一页两条', params: { pageSize: 2 } },
      { name: '接着取', params: { pageSize: 2, cursor: '9299' } },
      { name: '每页条数不对', params: { pageSize: 0 }, error: 2003 },
    ],
  })
}
