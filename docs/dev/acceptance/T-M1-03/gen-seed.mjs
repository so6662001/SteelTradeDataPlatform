// 生成材质牌号、生产厂家与品牌的初始数据。
// 用法：在仓库根目录执行  node docs/dev/acceptance/T-M1-03/gen-seed.mjs
// 写出两个文件：
//   deploy/migration/tidb/biz/V127__md_material_seed.sql   每个环境都要有的字典：材质牌号和别名、标准值“无品牌”；
//   deploy/seed/tidb/30-mill-brand.sql                     只给测试环境：原型里虚构的生产厂家和品牌。
// 迁移脚本执行过以后不能再改，这个文件留着是为了说明每一行数据是从哪里来的，也可以拿它重新生成一遍和已提交的脚本比对。
//
// 数据的出处：
//   A  原型 docs/prototype/assets/js/mock.js：各品名的材质（M.categories、M.nonSteel 的 materials）。这个脚本直接读，
//      用来核对“兼容性规则用到的牌号在牌号表里都有”。
//   B  原型页面 docs/prototype/admin/master-category.html 自己的脚本：牌号的钢种、别名和国标、美标、日标、欧标对照（STD），
//      生产厂家与品牌（brands）。页面的脚本读不进来，照着转写在下面的 PAGE_ 常量里。
//   C  原型和 PRD 里没有、开发时自己定的：各行的标识（固定的小数字）、大类编码（沿用 T-M1-01 的）。
import { readFileSync, writeFileSync } from 'node:fs'

const win = {}
new Function('window', readFileSync('docs/prototype/assets/js/mock.js', 'utf8'))(win)
const M = win.M

// ---- B：照页面脚本转写。每个牌号：[钢种, 别名, 国标, 美标, 日标, 欧标]，“—”是没有直接对应 ----
const PAGE_STD = {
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
  304: ['奥氏体不锈钢', ['SUS304', '06Cr19Ni10', '0Cr18Ni9', '304 2B', '1.4301'], '06Cr19Ni10', '304', 'SUS304', '1.4301'],
  201: ['奥氏体不锈钢（铬锰系）', ['SUS201', '12Cr17Mn6Ni5N', '201 J1', 'J4'], '12Cr17Mn6Ni5N', '201', 'SUS201', '1.4372'],
  '316L': ['奥氏体不锈钢（含钼）', ['SUS316L', '022Cr17Ni12Mo2', '00Cr17Ni14Mo2', '1.4404'], '022Cr17Ni12Mo2', '316L', 'SUS316L', '1.4404'],
}
// 页面上牌号的先后：对象的键是数字的（304、201）会被排到前面，这里照页面脚本里写的先后列出来
const PAGE_STD_ORDER = ['HRB400E', 'HRB500E', 'HPB300', 'Q195', 'Q235B', 'Q355B', 'Q390B', 'SPHC', 'DC01', 'SPCC', 'DX51D+Z', 'SGCC',
  'TDC51D+Z', '20#', '45#', '40Cr', '42CrMo', 'GCr15', '20CrMnTi', '304', '201', '316L']
// 生产厂家与品牌。entity 是原型里“关联的购买主体”，note 是没有关联的说明；企业名称均为虚构
const PAGE_BRANDS = [
  { id: 'b1', mill: '东岳钢铁', brand: '东岳', alias: ['东岳钢铁', 'DY', '东岳牌'], cats: ['建筑钢材', '热轧板卷', '中厚板'], entity: '东岳钢铁集团有限公司' },
  { id: 'b2', mill: '金江钢铁', brand: '金江', alias: ['金江钢铁', 'JJ'], cats: ['建筑钢材', '热轧板卷'], entity: '金江钢铁股份有限公司' },
  { id: 'b3', mill: '太行钢铁', brand: '太行', alias: ['太行钢铁', '太钢行'], cats: ['建筑钢材', '型钢'], entity: '', note: '厂家资格审核中' },
  { id: 'b4', mill: '海川特钢', brand: '海川', alias: ['海川特钢'], cats: ['优特钢'], entity: '', note: '该厂家尚未入驻' },
  { id: 'b5', mill: '华固连接件制造', brand: '华固', alias: ['华固牌', 'HG'], cats: ['配套辅材'], entity: '华固连接件制造有限公司' },
  { id: 'b6', mill: '华固连接件制造', brand: 'HG-LOCK', alias: ['HGLOCK', 'HG 锁扣'], cats: ['配套辅材'], entity: '华固连接件制造有限公司' },
  { id: 'b7', mill: '鲁中管件集团', brand: '鲁中', alias: ['鲁中管件', 'LZ'], cats: ['配套辅材'], entity: '鲁中管件集团有限公司' },
  { id: 'b8', mill: '鲁中钢铁', brand: '鲁中', alias: ['鲁中钢铁'], cats: ['建筑钢材'], entity: '', note: '该厂家尚未入驻；与配套辅材的“鲁中”不是同一个品牌' },
  { id: 'b0', fixed: true, mill: '', brand: '无品牌', alias: ['无', '/', '空', '杂牌', '散件'], cats: ['配套辅材'], entity: '' },
]

// ---- C：大类编码沿用 T-M1-01（V78） ----
const CATEGORY_CODE = {
  建筑钢材: 'CONSTRUCTION_STEEL', 热轧板卷: 'HOT_ROLLED_COIL', 中厚板: 'MEDIUM_PLATE', 冷轧及涂镀: 'COLD_ROLLED_COATED',
  管材: 'PIPE', 型钢: 'SECTION_STEEL', 优特钢: 'SPECIAL_STEEL', 不锈钢: 'STAINLESS_STEEL', 配套辅材: 'AUX_MATERIAL',
}
const FIRST_GRADE_ID = 720001
const NO_BRAND_ID = 730000
const FIRST_MILL_ID = 731001
/** 测试环境里原型的关联企业不存在，这些品牌先不关联 */
const NOT_IN_TEST_ENV = '测试环境里没有这家企业，没有关联'

// 归一：和后端 com.sdp.masterdata.material.MatchText.normalize 一样（全角转半角、去掉空白、转小写）
const norm = (s) => s.normalize('NFKC').replace(/[\s\u00a0\u2000-\u200a\u202f\u205f\u3000]+/g, '').toLowerCase()
const q = (v) => (v === null || v === undefined || v === '' ? 'NULL' : `'${String(v).replace(/'/g, "''")}'`)
const dash = (v) => (v === '—' ? null : v)
const insert = (out, head, rows) => out.push(`${head} VALUES\n${rows.map((r) => `    (${r.join(', ')})`).join(',\n')};\n`)
const fail = (msg) => { throw new Error(msg) }

// ---------------------------------------------------------------- 牌号和别名
const used = [...new Set([...M.categories, ...M.nonSteel].flatMap((c) => c.products.flatMap((p) => p.materials)))]
const extra = used.filter((m) => !PAGE_STD[m])
const gradeCodes = [...PAGE_STD_ORDER, ...extra]
PAGE_STD_ORDER.length === Object.keys(PAGE_STD).length || fail('PAGE_STD_ORDER 和 PAGE_STD 对不上')

const gradeRows = []
const gradeAliasRows = []
const seenWord = new Map()
gradeCodes.forEach((code, i) => {
  const id = FIRST_GRADE_ID + i
  const [family, aliases, gb, astm, jis, en] = PAGE_STD[code] ?? [null, [], null, null, null, null]
  gradeRows.push([id, q(code), q(family), 'NULL', q(dash(gb)), q(dash(astm)), q(dash(jis)), q(dash(en)), q('ENABLED'), 0, 0, 'NOW(3)', 0, 'NOW(3)'])
  ;[code, ...aliases].forEach((word, k) => {
    const key = norm(word)
    if (seenWord.has(key)) fail(`牌号的词重复：${word}（${code}）和 ${seenWord.get(key)}`)
    seenWord.set(key, `${word}（${code}）`)
    gradeAliasRows.push([id * 100 + k, id, q(word), q(key), q(k === 0 ? 'NAME' : 'ALIAS'), 0, 'NOW(3)'])
  })
})

// ---------------------------------------------------------------- 生产厂家与品牌
const mills = [...new Set(PAGE_BRANDS.filter((b) => !b.fixed).map((b) => b.mill))]
const millId = (name) => FIRST_MILL_ID + mills.indexOf(name)
const seenBrandWord = new Map()
function brandRows(brands) {
  const rows = { brand: [], category: [], alias: [] }
  brands.forEach((b) => {
    const id = b.fixed ? NO_BRAND_ID : NO_BRAND_ID + Number(b.id.slice(1))
    const note = b.fixed ? null : b.entity ? NOT_IN_TEST_ENV : b.note
    rows.brand.push([id, b.fixed ? 'NULL' : millId(b.mill), q(b.brand), b.fixed ? 1 : 0, 'NULL', 'NULL', q(note), q('ENABLED'), 0, 0, 'NOW(3)', 0, 'NOW(3)'])
    b.cats.forEach((cat, ci) => {
      const code = CATEGORY_CODE[cat] ?? fail(`没有这个大类：${cat}`)
      rows.category.push([id * 100 + ci + 1, id, q(code), 0, 'NOW(3)'])
      ;[b.brand, ...b.alias].forEach((word, k) => {
        const key = `${code}/${norm(word)}`
        if (seenBrandWord.has(key)) fail(`品牌的词在大类里重复：${word}（${b.id}）和 ${seenBrandWord.get(key)}`)
        seenBrandWord.set(key, `${word}（${b.id}）`)
        rows.alias.push([id * 1000 + (ci + 1) * 100 + k, id, q(code), q(word), q(norm(word)), q(k === 0 ? 'NAME' : 'ALIAS'), 0, 'NOW(3)'])
      })
    })
  })
  return rows
}
const BRAND_HEAD = 'md_brand (brand_id, mill_id, name, standard_value, owner_enterprise_id, owner_basis, link_note, status, row_version, created_by, created_at, updated_by, updated_at)'
const BRAND_CATEGORY_HEAD = 'md_brand_category (id, brand_id, category_code, created_by, created_at)'
const BRAND_ALIAS_HEAD = 'md_brand_alias (alias_id, brand_id, category_code, alias, alias_norm, kind, created_by, created_at)'

// ---------------------------------------------------------------- 迁移脚本
const noBrand = brandRows(PAGE_BRANDS.filter((b) => b.fixed))
const migration = [`-- 材质牌号、生产厂家与品牌的初始数据（T-M1-03）：${gradeRows.length} 个材质牌号和 ${gradeAliasRows.length - gradeRows.length} 个别名（连同标准牌号自己共 ${gradeAliasRows.length} 个匹配词），
-- 品牌的标准值“无品牌”和它的 ${noBrand.alias.length - 1} 个别名。
-- 放在迁移里而不放在 deploy/seed/：材质牌号是每个环境都要有的平台字典，品名与材质的兼容性规则（V78）用到的牌号在这里都要有；
-- “无品牌”是需求定下来的标准值（MD-31 第 5 点），不是示例。
-- 原型里的生产厂家和品牌是虚构的名称，不放在迁移里（免得进了生产环境的字典），在 deploy/seed/tidb/30-mill-brand.sql，只给测试环境。
-- 由 docs/dev/acceptance/T-M1-03/gen-seed.mjs 生成，每一部分的出处：
--   A 原型页面 docs/prototype/admin/master-category.html 自己的脚本（示例数据）：
--       ${PAGE_STD_ORDER.length} 个牌号的钢种（归并）、别名和国标、美标、日标、欧标的对照牌号（STD；原型标的是“近似对应”，“—”是没有直接对应，这里存成空）；
--       “无品牌”的别名（无、/、空、杂牌、散件）和适用的大类（配套辅材）（brands 里 fixed 的那一行）。
--   B 原型 docs/prototype/assets/js/mock.js（示例数据）：各品名的材质。其中 ${extra.length} 个牌号（${extra.join('、')}）原型的牌号表里没有，
--       只有名字：钢种、别名、对照都空着。
--   C 原型、PRD、需求文档里都没有，开发时定的：各行的标识（固定的小数字）；执行标准一列（PRD 05 第 3 节有这个属性，原型没有给值）全部空着。
-- 这些都是原型的示例，不是评审过的主数据，没有对照国家标准和各国标准的原文核对过：上线前要由主数据负责人评审牌号、别名和各标准的对照。
-- 别名归一以后（全角转半角、去掉空白、转小写）互相不重复，生成时核对过。
`]
insert(migration, 'INSERT INTO md_material_grade (grade_id, grade_code, steel_family, standard, gb_grade, astm_grade, jis_grade, en_grade, status, row_version, created_by, created_at, updated_by, updated_at)', gradeRows)
insert(migration, 'INSERT INTO md_material_alias (alias_id, grade_id, alias, alias_norm, kind, created_by, created_at)', gradeAliasRows)
insert(migration, `INSERT INTO ${BRAND_HEAD}`, noBrand.brand)
insert(migration, `INSERT INTO ${BRAND_CATEGORY_HEAD}`, noBrand.category)
insert(migration, `INSERT INTO ${BRAND_ALIAS_HEAD}`, noBrand.alias)
writeFileSync('deploy/migration/tidb/biz/V127__md_material_seed.sql', migration.join('\n'))

// ---------------------------------------------------------------- 测试环境的种子
const demo = brandRows(PAGE_BRANDS.filter((b) => !b.fixed))
const seed = [`-- 种子数据：原型里的生产厂家和品牌（T-M1-03）。
--
-- 只给测试环境用，不是迁移脚本，生产环境不执行。
-- ${mills.length} 个生产厂家、${demo.brand.length} 个品牌、${demo.category.length} 行适用的大类、${demo.alias.length} 行匹配词，照原型页面
-- docs/prototype/admin/master-category.html 的“生产厂家与品牌”页签抄的（页面脚本里的 brands；原型写明“企业名称均为虚构”）。
-- 由 docs/dev/acceptance/T-M1-03/gen-seed.mjs 生成。
--
-- 和原型不一样的地方：原型里有 5 个品牌关联了购买主体（东岳钢铁集团有限公司等），测试环境的种子企业里没有这些企业，
-- 这里一律不关联（owner_enterprise_id 为空），说明一栏写“${NOT_IN_TEST_ENV}”。要看“本厂品牌”的效果，
-- 用主数据变更的服务入口把品牌关联到一家有厂家资格的种子企业。
-- 标准值“无品牌”不在这里，在迁移 V127 里（每个环境都有）。
--
-- 用法（库名在命令行里给，脚本里的表名不带库名）：
--   cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/30-mill-brand.sql'
-- 要在迁移（V122 至 V125 建表）之后执行。可以重复执行：已经有的行不动（标识是固定的，测试时改过的不会被冲掉）。
`]
insert(seed, 'INSERT IGNORE INTO md_mill (mill_id, name, name_norm, group_name, row_version, created_by, created_at, updated_by, updated_at)',
  mills.map((name) => [millId(name), q(name), q(norm(name)), 'NULL', 0, 0, 'NOW(3)', 0, 'NOW(3)']))
insert(seed, `INSERT IGNORE INTO ${BRAND_HEAD}`, demo.brand)
insert(seed, `INSERT IGNORE INTO ${BRAND_CATEGORY_HEAD}`, demo.category)
insert(seed, `INSERT IGNORE INTO ${BRAND_ALIAS_HEAD}`, demo.alias)
writeFileSync('deploy/seed/tidb/30-mill-brand.sql', seed.join('\n'))

console.log(`牌号 ${gradeRows.length}，牌号的匹配词 ${gradeAliasRows.length}；无品牌的匹配词 ${noBrand.alias.length}；` +
  `种子：生产厂家 ${mills.length}，品牌 ${demo.brand.length}，适用的大类 ${demo.category.length}，匹配词 ${demo.alias.length}`)
