// 生成品类树初始数据的迁移脚本（deploy/migration/tidb/biz/V78__md_category_seed.sql）。
// 用法：在仓库根目录执行  node docs/dev/acceptance/T-M1-01/gen-seed.mjs > deploy/migration/tidb/biz/V78__md_category_seed.sql
// 迁移脚本执行过以后不能再改，这个文件留着是为了说明每一行数据是从哪里来的，也可以拿它重新生成一遍和已提交的脚本比对。
//
// 数据的出处：
//   A  原型 docs/prototype/assets/js/mock.js：M.categories（8 个钢材大类、26 个品名、各品名的材质、标准化深度）、
//      M.nonSteel（配套辅材和 3 个品名、标准数量单位）、M.DIM_TPL（五个模板和维度）、M.CAT_TPL（大类归哪个模板）、
//      M.SEC_DIM2（型材四个品名的第二维度）。这个脚本直接读 mock.js，不抄。
//   B  原型页面 docs/prototype/admin/master-category.html 自己的脚本：目标深度（META）、可换算的上传单位（nsUnits）。
//      页面的脚本读不进来，照着转写在下面的 PAGE_ 常量里。
//   C  原型和 PRD 里没有、开发时自己定的：大类编码、模板编码、维度编码、排序号、标识的取值、配套辅材的目标深度。
import { readFileSync } from 'node:fs'

const win = {}
new Function('window', readFileSync('docs/prototype/assets/js/mock.js', 'utf8'))(win)
const M = win.M

// ---- B：照页面脚本转写 ----
const PAGE_TARGET = { 建筑钢材: 5, 热轧板卷: 4, 中厚板: 4, 冷轧及涂镀: 4, 管材: 4, 型钢: 4, 优特钢: 3, 不锈钢: 3 }
const pageConversions = (unit) => (unit === '个' ? [['只', 1], ['枚', 1]] : unit === '套' ? [] : [['块', 1]])

// ---- C：自己定的编码 ----
const CATEGORY_CODE = {
  建筑钢材: 'CONSTRUCTION_STEEL', 热轧板卷: 'HOT_ROLLED_COIL', 中厚板: 'MEDIUM_PLATE', 冷轧及涂镀: 'COLD_ROLLED_COATED',
  管材: 'PIPE', 型钢: 'SECTION_STEEL', 优特钢: 'SPECIAL_STEEL', 不锈钢: 'STAINLESS_STEEL', 配套辅材: 'AUX_MATERIAL',
}
const TEMPLATE_CODE = { 建材: 'CONSTRUCTION', 板材: 'PLATE', 管材: 'PIPE', 型材: 'SECTION', 其他: 'OTHER' }
const DIM_CODE = { CONSTRUCTION: ['SPEC'], PLATE: ['THICKNESS', 'WIDTH'], PIPE: ['SPEC', 'WALL_THICKNESS'], SECTION: ['SPEC', 'DIM2'], OTHER: ['SPEC'] }
const LONG_TAIL = '其他品名'

const q = (v) => (v === null || v === undefined || v === '' ? 'NULL' : `'${String(v).replace(/'/g, "''")}'`)
const out = []
const insert = (head, rows) => out.push(`${head} VALUES\n${rows.map((r) => `    (${r.join(', ')})`).join(',\n')};\n`)

// 模板和维度
const templates = Object.values(M.DIM_TPL).map((t, i) => ({ id: 7101 + i, code: TEMPLATE_CODE[t.key], name: t.name, quantity: t.measure.includes('数量') ? 1 : 0, sort: (i + 1) * 10, dims: t.dims }))
const templateId = (code) => templates.find((t) => t.code === code).id
insert('INSERT INTO md_dimension_template (template_id, template_code, name, allows_quantity, sort_no, created_at)',
  templates.map((t) => [t.id, q(t.code), q(t.name), t.quantity, t.sort, 'NOW(3)']))
insert('INSERT INTO md_dimension_template_dim (dim_id, template_id, seq, dim_code, name, value_kind, unit, api_field, required, note, created_at)',
  templates.flatMap((t) => t.dims.map((d, i) => [t.id * 10 + i + 1, t.id, i + 1, q(DIM_CODE[t.code][i]), q(d.name), q(d.type === '连续' ? 'CONTINUOUS' : 'DISCRETE'), q(d.unit), q(d.key), d.req === false ? 0 : 1, q(d.note), 'NOW(3)'])))

// 大类、品名、配置、换算、兼容性规则
const cats = [...M.categories, ...M.nonSteel]
const catRows = []
const prodRows = []
const cfgRows = []
const convRows = []
const compatRows = []
cats.forEach((c, ci) => {
  const catId = 7001 + ci
  const depth = Number(c.depth.slice(1))
  const tpl = TEMPLATE_CODE[c.steel ? M.CAT_TPL[c.name] : '其他']
  catRows.push([catId, q(CATEGORY_CODE[c.name]), q(c.name), c.steel ? 1 : 0, q(c.steel ? 'TONNAGE' : 'QUANTITY'), 1, PAGE_TARGET[c.name] ?? depth, (ci + 1) * 10, q('ENABLED'), 0, 0, 'NOW(3)', 0, 'NOW(3)'])
  c.products.forEach((p, pi) => {
    const id = catId * 100 + pi + 1
    const dim2 = tpl === 'SECTION' ? { 公斤: 'KG', 负差: 'NEG_TOLERANCE' }[M.SEC_DIM2[p.name]] ?? null : null
    prodRows.push([id, catId, q(p.name), q(p.name), templateId(tpl), q(c.steel ? null : p.unit), q(dim2), q(dim2 === 'KG' ? 'PER_METER' : null), 0, (pi + 1) * 10, q('ENABLED'), 0, 0, 'NOW(3)', 0, 'NOW(3)'])
    cfgRows.push([id, depth, 0, 'NOW(3)'])
    if (!c.steel) pageConversions(p.unit).forEach(([unit, factor], i) => convRows.push([id * 10 + i + 1, id, q(unit), factor, 0, 'NOW(3)']))
    p.materials.forEach((m, i) => compatRows.push([id * 100 + i + 1, id, q(m), q('LEGAL'), 'NULL', q('NONE'), 0, 'NOW(3)']))
  })
  const longTailId = catId * 100 + 99
  prodRows.push([longTailId, catId, q(LONG_TAIL), q('#' + catId), templateId('OTHER'), 'NULL', 'NULL', 'NULL', 1, 9990, q('ENABLED'), 0, 0, 'NOW(3)', 0, 'NOW(3)'])
  cfgRows.push([longTailId, 1, 0, 'NOW(3)'])
})
insert('INSERT INTO md_category (category_id, category_code, name, steel, measure_type, accepted, target_depth, sort_no, status, row_version, created_by, created_at, updated_by, updated_at)', catRows)
insert('INSERT INTO md_product (product_id, category_id, name, name_key, template_id, std_quantity_unit, dim2_type, kg_basis, long_tail, sort_no, status, row_version, created_by, created_at, updated_by, updated_at)', prodRows)
insert('INSERT INTO md_product_config (product_id, std_depth, updated_by, updated_at)', cfgRows)
insert('INSERT INTO md_product_unit_conv (conv_id, product_id, upload_unit, factor, created_by, created_at)', convRows)
insert('INSERT INTO md_product_compat (compat_id, product_id, material_code, verdict, spec_range, handling, created_by, created_at)', compatRows)

const normal = prodRows.length - cats.length
process.stdout.write(`-- 品类树的初始数据（T-M1-01）：${templates.length} 个统计维度模板和 ${templates.reduce((n, t) => n + t.dims.length, 0)} 个维度，${cats.length} 个大类，
-- ${normal} 个品名加每个大类一个“其他品名”归口（共 ${prodRows.length} 行），${convRows.length} 个可换算的上传单位，${compatRows.length} 条兼容性规则。
-- 放在迁移里而不放在 deploy/seed/：品类树是每个环境都要有的平台字典，不是测试用的虚构数据。
-- 由 docs/dev/acceptance/T-M1-01/gen-seed.mjs 生成，每一部分的出处：
--   A 原型 docs/prototype/assets/js/mock.js（示例数据）：
--       8 个钢材大类和 26 个品名、各品名当前的标准化深度（M.categories；8 个大类的名称和需求 10.2“品类树”一行的大类示例相同，品名比需求里举的例子多，以原型为准）；
--       非钢材大类“配套辅材”和 3 个品名、各自的标准数量单位（M.nonSteel；非钢材按产品门类划分，MD-32）；
--       五个模板、各模板的维度（名称、离散还是连续、单位、接口字段、说明）和能不能按数量（M.DIM_TPL）；
--       每个大类的品名归哪个模板（M.CAT_TPL；非钢材归“其他”）；
--       型材四个品名的第二维度（M.SEC_DIM2，原型标的是“示例，待主数据评审确定”），公斤数口径取原型的默认值“每米”；
--       兼容性规则：每个品名在原型里列出的材质各一条“合法组合”（各品名的 materials）。原型页面上演示用的两条不合法规则没有放。
--   B 原型页面 docs/prototype/admin/master-category.html 自己的脚本（示例数据）：
--       8 个钢材大类的目标深度（META）；非钢材品名可换算的上传单位（nsUnits：标准单位是“个”的有只、枚，“片”的有块，都是 1 比 1）。
--   C 原型、PRD、需求文档里都没有，凭经验写的，没有对照来源核对：
--       大类编码、模板编码、维度编码（英文写法是开发时起的）；排序号（照原型里出现的先后）；各行的标识（固定的小数字）；
--       配套辅材的目标深度（原型没给，取它当前的深度）；每个大类的“其他品名”归口挂“其他”模板、深度记 1、不设数量单位
--       （MD-15 只说每个大类有归口、只参与大类级聚合，没有说它的模板和计量细节）。
-- 这些都是原型的示例，不是评审过的主数据：上线前要由主数据负责人评审品类树、非钢材的划分（N-48）、型材的第二维度。
-- 受理范围：这 9 个大类都在受理范围内（原型“维护品类受理范围”的受理清单，需求 10.2、MD-16）。
-- 原型里“不受理”的几类（钢坯及原料、有色金属、深加工件）是说明文字，没有建成大类。
${out.join('\n')}`)
