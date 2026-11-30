// 生成统计维度、分段与取值表的初始数据（V118），和“规格归一”的对照用例（norm-vectors.tsv）。
// 用法（在仓库根目录）：
//   node docs/dev/acceptance/T-M1-02/gen-seed.mjs > deploy/migration/tidb/biz/V118__md_dim_seed.sql
//   node docs/dev/acceptance/T-M1-02/gen-seed.mjs --vectors > docs/dev/acceptance/T-M1-02/norm-vectors.tsv
// 数据直接读原型的 mock.js（window.M），不另抄一份；原型没有导出的两样照抄成下面的 COPIED_ 常量。
// 迁移脚本执行以后不能再改：原型后来变了，要改初始数据就新加一个版本，不要重新生成 V118。
import { readFileSync } from 'node:fs'

const win = {}
new Function('window', readFileSync('docs/prototype/assets/js/mock.js', 'utf8'))(win)
const M = win.M

/** mock.js 里的 KG_CUT（没有导出）：公斤段的三个分界，实际单重 ÷ 理论单重 */
const COPIED_KG_CUT = [0.97, 0.95, 0.92]

const TEMPLATE_ID = { 建材: 7101, 板材: 7102, 管材: 7103, 型材: 7104, 其他: 7105 }
/** 各模板的维度标识，和 V78 里的一样 */
const DIM_ID = { 建材: [71011], 板材: [71021, 71022], 管材: [71031, 71032], 型材: [71041, 71042], 其他: [71051] }
const SQUARE = 'SQUARE_TUBE'

const q = (s) => (s === null || s === undefined ? 'NULL' : "'" + String(s).replace(/'/g, "''") + "'")
/** 匹配用的写法。和后端 SpecKeys.key 是同一个算法，改一边要改另一边 */
const key = (s) => String(s).trim().replace(/\s+/g, '').replace(/[×xX＊]/g, '*').replace(/φ|Ф|ф/g, 'Φ').toUpperCase()
const plain = (n) => String(Number(n))
const firstNum = (s) => { const m = /\d+(?:\.\d+)?/.exec(s); return m ? Number(m[0]) : null }

const cats = [...M.categories, ...M.nonSteel]
const products = []
cats.forEach((c, ci) => c.products.forEach((p, pi) => products.push({ id: (7001 + ci) * 100 + pi + 1, name: p.name, tpl: c.steel ? M.CAT_TPL[c.name] : '其他', bands: p.bands || [] })))
const byName = Object.fromEntries(products.map((p) => [p.name, p]))

const out = []
const insert = (head, rows) => {
  if (!rows.length) return
  out.push(head + ' VALUES\n' + rows.map((r) => '    (' + r.join(', ') + ')').join(',\n') + ';\n')
}
const count = {}

// ---- 维度的定义补充 ----
const defRows = [
  [71011, 0, q('BANDED'), q('SPEC_LIST'), q('EXACT'), 'NULL', 'NULL', 'NULL'],
  [71021, 0, q('ACTUAL'), q('VALUE_TABLE'), q('NUMERIC'), 2, q(M.otherOf('厚度')), 'NULL'],
  [71022, 0, q('ACTUAL'), q('VALUE_TABLE'), q('NUMERIC'), 0, q(M.otherOf('宽度')), q(M.blankOf('宽度'))],
  [71031, 0, q('ACTUAL'), q('SPEC_LIST'), q('OUTER_DIAMETER'), 'NULL', 'NULL', 'NULL'],
  ...M.DN_PRODS.map((n) => [71031, byName[n].id, q('ACTUAL'), q('SPEC_LIST'), q('NOMINAL_DN'), 'NULL', 'NULL', 'NULL']),
  ...M.SQ_PRODS.map((n) => [71031, byName[n].id, q('ACTUAL'), q('SPEC_LIST'), q(SQUARE), 'NULL', 'NULL', 'NULL']),
  [71032, 0, q('ACTUAL'), q('VALUE_TABLE'), q('NUMERIC'), 2, q(M.otherOf('壁厚')), q(M.blankOf('壁厚'))],
  [71041, 0, q('BANDED'), q('SPEC_LIST'), q('EXACT'), 'NULL', 'NULL', 'NULL'],
  [71042, 0, q('BANDED'), q('PRODUCT_DIM2'), q('NONE'), 'NULL', 'NULL', q(M.UNBANDED)],
  [71051, 0, q('BANDED'), q('SPEC_LIST'), q('EXACT'), 'NULL', 'NULL', 'NULL'],
].map((r) => [...r, 0, 'NOW(3)'])
insert('INSERT INTO md_dim_def (dim_id, product_id, disclose_mode, value_source, spec_norm, round_scale, other_label, blank_label, updated_by, updated_at)', defRows)
count.def = defRows.length

// ---- 披露层级路径：层级照 PRD 08 第 3.2 节，叫法取原型 M.DIM_TPL 的 path（型材取 valPath） ----
const T = M.DIM_TPL
const rollupRows = [
  [7101, 1, 1, T.建材.path[0], 'VALUE', 'NONE'], [7101, 2, 1, T.建材.path[1], 'BAND', 'NONE'], [7101, 3, 1, T.建材.path[2], 'ALL', 'NONE'],
  [7102, 1, 1, T.板材.path[0], 'VALUE', 'VALUE'], [7102, 2, 1, T.板材.path[1], 'VALUE', 'ALL'], [7102, 3, 1, T.板材.path[2], 'ALL', 'ALL'],
  [7103, 1, 1, T.管材.path[0], 'VALUE', 'VALUE'], [7103, 2, 1, T.管材.path[1], 'VALUE', 'ALL'], [7103, 3, 1, T.管材.path[2], 'ALL', 'ALL'],
  [7104, 1, 1, T.型材.valPath[0], 'VALUE', 'BAND'], [7104, 2, 1, '规格（不分段）', 'VALUE', 'ALL'], [7104, 2, 2, '规格段 × 段', 'BAND', 'BAND'],
  [7104, 3, 1, T.型材.valPath[2], 'BAND', 'ALL'], [7104, 4, 1, T.型材.valPath[3], 'ALL', 'ALL'],
  [7105, 1, 1, T.其他.path[0], 'VALUE', 'NONE'], [7105, 2, 1, T.其他.path[1], 'BAND', 'NONE'], [7105, 3, 1, T.其他.path[2], 'ALL', 'NONE'],
].map((r) => [r[0], r[1], r[2], q(r[3]), q(r[4]), q(r[5])])
if (T.型材.valPath[1] !== '【规格（不分段）、规格段 × 段】') throw new Error('原型里型材的并存层级写法变了，对一下 rollupRows')
insert('INSERT INTO md_dim_rollup (template_id, level_no, branch_no, label, dim1_grain, dim2_grain)', rollupRows)
count.rollup = rollupRows.length

// ---- 标准规格清单和标准取值表 ----
const valueRows = []
let valueSeq = 0
const addValues = (productId, dimId, items) => items.forEach((it, i) => {
  valueRows.push([7200000 + ++valueSeq, productId, dimId, q(it.code), q(key(it.code)), it.num === null ? 'NULL' : it.num, q(it.display), (i + 1) * 10, q('ENABLED'), 0, 0, 'NOW(3)', 0, 'NOW(3)'])
})
const specItem = (code) => ({ code, num: null, display: code })
const numItem = (v) => ({ code: plain(v), num: plain(v), display: M.fmtVal(v) })
products.forEach((p) => {
  const dims = DIM_ID[p.tpl]
  const flat = M.FLAT[p.name]
  if (flat) {
    if (p.tpl === '板材') {
      addValues(p.id, dims[0], flat.d1.map(numItem))
      addValues(p.id, dims[1], flat.d2.map(numItem))
    } else {
      addValues(p.id, dims[0], (flat.sq || flat.d1).map(specItem))
      addValues(p.id, dims[1], flat.d2.map(numItem))
    }
  } else if (M.FINE[p.name]) {
    addValues(p.id, dims[0], M.FINE[p.name].flat().map(specItem))
  }
})
insert('INSERT INTO md_dim_std_value (value_id, product_id, dim_id, code, match_key, num_value, display_name, sort_no, status, row_version, created_by, created_at, updated_by, updated_at)', valueRows)
count.value = valueRows.length

// ---- 分段字典 ----
const schemeRows = [], bandRows = [], memberRows = []
let schemeSeq = 0, bandSeq = 0
const eff = M.BAND_VER.eff
/** 分段点：除了第一段，每一段的下界取段名里的第一个数；上一段的上界就是它 */
const cutBands = (names, lows) => names.map((name, i) => ({ name, lower: lows[i], upper: null, members: [] }))
const tile = (bands) => {
  const asc = bands.filter((b) => b.lower !== null).map((b) => b.lower).sort((a, b) => a - b)
  bands.forEach((b) => { b.upper = b.lower === null ? asc[0] : (asc.find((x) => x > b.lower) ?? null) })
  return bands
}
const addScheme = (productId, dimId, kind, bands) => {
  const schemeId = 7300000 + ++schemeSeq
  schemeRows.push([schemeId, productId, dimId, q(kind), 1, q(eff), q('ACTIVE'), 0, 'NOW(3)'])
  bands.forEach((b, i) => {
    const bandId = 7310000 + ++bandSeq
    bandRows.push([bandId, schemeId, i + 1, q(b.name), b.lower === null ? 'NULL' : b.lower, b.upper === null ? 'NULL' : b.upper])
    b.members.forEach((m) => memberRows.push([schemeId, q(key(m)), q(m), bandId]))
  })
}
products.forEach((p) => {
  if (M.FLAT[p.name] || !p.bands.length) return
  const dim1 = DIM_ID[p.tpl][0]
  const fine = M.FINE[p.name]
  if (fine) {
    addScheme(p.id, dim1, 'GROUP', p.bands.map((name, i) => ({ name, lower: null, upper: null, members: fine[i] })))
  } else if (p.bands.every((b) => firstNum(b) !== null)) {
    addScheme(p.id, dim1, 'CUT', tile(cutBands(p.bands, p.bands.map((b, i) => (i === 0 ? null : firstNum(b))))))
  } else {
    // 段名不是数值范围、原型也没有给成员的（脚手架扣件的“型式”）：段名本身就是规格的取值
    addScheme(p.id, dim1, 'GROUP', p.bands.map((name) => ({ name, lower: null, upper: null, members: [name] })))
  }
  if (p.tpl !== '型材') return
  const [kind, names] = M.DIM2[p.name]
  if (kind === '负差') {
    addScheme(p.id, DIM_ID.型材[1], 'CUT', tile(cutBands(names, names.map((b, i) => (i === 0 ? null : firstNum(b))))))
  } else {
    if (names.length !== COPIED_KG_CUT.length + 1) throw new Error('公斤段的段数和分界对不上')
    // 原型的公斤段从高到低排：第 i 段的下界是第 i 个分界，最后一段没有下界
    addScheme(p.id, DIM_ID.型材[1], 'RATIO', tile(cutBands(names, names.map((_, i) => (i < COPIED_KG_CUT.length ? COPIED_KG_CUT[i] : null)))))
  }
})
insert('INSERT INTO md_dim_band_scheme (scheme_id, product_id, dim_id, band_kind, version_no, effective_date, status, created_by, created_at)', schemeRows)
insert('INSERT INTO md_dim_band (band_id, scheme_id, seq, name, lower_bound, upper_bound)', bandRows)
insert('INSERT INTO md_dim_band_member (scheme_id, match_key, spec_code, band_id)', memberRows)
count.scheme = schemeRows.length
count.band = bandRows.length
count.member = memberRows.length

// ---- 公称口径与外径对照表 ----
const dnRows = []
let dnSeq = 0
const inchKey = (s) => 'IN:' + key(s.replace(/英寸|吋/g, '寸').replace(/″|”/g, '"'))
M.PIPE_DN.forEach((x) => {
  x.ods.forEach((od, i) => dnRows.push([7500000 + ++dnSeq, q(x.dn), q(i === 0 ? 'STD_OD' : 'OD'), q('OD:' + plain(od)), q(plain(od)), plain(od), 0, 'NOW(3)']))
  x.names.forEach((nm) => dnRows.push([7500000 + ++dnSeq, q(x.dn), q('INCH'), q(inchKey(nm)), q(nm), 'NULL', 0, 'NOW(3)']))
})
insert('INSERT INTO md_dim_dn_map (map_id, dn_code, entry_kind, match_key, entry_text, num_value, created_by, created_at)', dnRows)
count.dn = dnRows.length

// ---- 规格合并组 ----
const groupRows = []
M.SQ_GROUPS.forEach((g, gi) => g.forEach((m) => groupRows.push([q(SQUARE), q(key(m)), q(m), 7600001 + gi, 0, 'NOW(3)'])))
insert('INSERT INTO md_dim_merge_group (spec_norm, match_key, spec_code, group_id, created_by, created_at)', groupRows)
count.group = M.SQ_GROUPS.length
count.groupMember = groupRows.length

// ---- 型材理论重量表 ----
const weightRows = []
let weightSeq = 0
Object.entries(M.THEO_KG).forEach(([model, kg]) => {
  // 原型的写法里，工字钢、槽钢的型号后面带着品名（“20a 工字钢”）：品名用来定是哪个品名，型号去掉它
  const owner = model.startsWith('∠') ? '角钢' : model.startsWith('H') ? 'H 型钢' : model.endsWith('工字钢') ? '工字钢' : model.endsWith('槽钢') ? '槽钢' : null
  if (!owner) throw new Error('理论重量表里的型号认不出是哪个品名：' + model)
  const code = model.replace(/\s*(工字钢|槽钢)$/, '')
  weightRows.push([7700000 + ++weightSeq, byName[owner].id, q(code), q(key(code)), kg, 'NULL', 0, 0, 'NOW(3)', 0, 'NOW(3)'])
})
insert('INSERT INTO md_dim_theory_weight (weight_id, product_id, model_code, match_key, kg_per_meter, standard, row_version, created_by, created_at, updated_by, updated_at)', weightRows)
count.weight = weightRows.length

if (process.argv.includes('--vectors')) {
  // 原型的 parseSpec 对一批写法的结果，后端的归一算法要和它一致（DimensionDirectoryIT 逐行比）
  const cases = {
    焊管: ['DN50*3.5', 'dn50*3.5', '60.3*3.5', '60*3.5', 'Φ60.3*3.5', '2寸*3.5', '2"*3.25', '1寸半*3.0', '1 1/2"*3', '4分*2.75', '20*2.5', '21*2.5', 'Φ20*2.5', '外径21.3*2.75', '15*2.75', '50*3.5', '114*4', '113.2*4.0', '100*4', '300*8', 'DN250*6', 'DN50', 'DN50*9.9', '2.5寸×3.0', 'OD48*3.5', '65*3'],
    镀锌管: ['DN200*4.0', 'DN150*4.0', '6寸*4', '219*4', '26.8*2.5', '3/4"*2.5'],
    无缝管: ['Φ108*4.5', '108*4.5', 'φ108×4.5', 'Φ110*4.5', '108', '108*7', 'Ф219*12', '外径273*10'],
    方矩管: ['50*100*2.75', '100*50*2.75', '60*60*2.75', '40x80x2.5', '80×40×2.5', '30*30', '20*40*1.5', '45*95*3.0', '50*100*9', '100*100*4.75', '200*200*5.75', '50', '150*100*3.75'],
    镀锌带方矩管: ['40*60*2.0', '50*50*2.5', '100*100*3.0', '100*150*3', '60*120*3.75', '30*30*1.5'],
    热镀锌方矩管: ['50*100*1.5', '50*100*2.0', '150*150*5.75', '40*80*2.75'],
    热轧卷板: ['2.0*1250*C', '5.75*1500*C', '2.75×1265×c', '3*1010', '6.0*1250*C', '2.5*1300*C', '2.5', '4.75*1800*6000', '*1250*C', 'C', '9.75*1010*C'],
    热轧带钢: ['2.5*355', '4.75*600', '4.0*232*C', '3.5*400'],
    普碳中厚板: ['20*2200*8000', '16*2000', '18*2000', '8*1800*C'],
    冷轧卷板: ['0.8*1250*C', '1.0*1219*C', '0.35*1000*C', '2.0*1500'],
    彩涂板卷: ['0.45*1200*C', '0.5*1000', '0.45*1250*C', '0.7*1000*C'],
  }
  const lines = ['# 品名\t上报的写法\t待归一(1)\t第一维度\t第二维度\t有不在取值表里的(1)']
  Object.entries(cases).forEach(([name, list]) => list.forEach((raw) => {
    const r = M.parseSpec(name, raw)
    if (!r) throw new Error('原型没有给出结果：' + name + ' ' + raw)
    lines.push([name, raw, r.fail ? 1 : 0, r.fail ? '' : r.d1, r.fail ? '' : r.d2, r.fail ? 0 : r.warn ? 1 : 0].join('\t'))
  }))
  process.stdout.write(lines.join('\n') + '\n')
} else {
  process.stdout.write(`-- 统计维度、分段与取值表的初始数据（T-M1-02）：${count.def} 行维度定义补充，${count.rollup} 行披露层级路径，
-- ${count.value} 个标准规格和标准取值，${count.scheme} 套分段（${count.band} 段，${count.member} 个按规格归组的成员），
-- 公称口径与外径对照表 ${count.dn} 行，${count.group} 个规格合并组（${count.groupMember} 个成员），${count.weight} 行理论重量。
-- 放在迁移里而不放在 deploy/seed/：这些是每个环境都要有的平台字典，不是测试用的虚构数据。
-- 由 docs/dev/acceptance/T-M1-02/gen-seed.mjs 生成，每一部分的出处：
--   A 原型 docs/prototype/assets/js/mock.js（示例数据，原型自己标的是“示例”“首批内容待主数据评审”）：
--       管材、板材各品名的标准规格和标准取值（M.FLAT：焊管、镀锌管的公称口径，无缝管的外径，三个方矩管品名的边长，
--       各品名的壁厚，板材各品名的厚度和宽度）；取值的显示写法（M.fmtVal）；
--       螺纹钢、H 型钢、角钢、钢筋连接套筒的标准规格和它们归到哪个规格段（M.FINE）；
--       建材、型材、其他品类各品名的规格段（各品名的 bands）、型材的负差段和公斤段（M.DIM2）、公斤段的三个分界（KG_CUT，没有导出，照抄）；
--       分段字典的生效日期（M.BAND_VER.eff）；公称口径与外径对照表（M.PIPE_DN：第一个外径是标准外径，其余是企业常报的写法；names 是英制和俗称）；
--       方矩管的规格合并组（M.SQ_GROUPS）；型材理论重量（M.THEO_KG，原型注“取自常用型号的国标理论重量”）；
--       哪些品名按公称口径、哪些按边长归一（M.DN_PRODS、M.SQ_PRODS）；“其他壁厚”“未填壁厚”“未分段”这些成员的叫法（M.otherOf、M.blankOf、M.UNBANDED）；
--       各模板披露层级的叫法（M.DIM_TPL 的 path，型材取 valPath）。
--   B PRD docs/prd/08-business-rules.md 第 3.2 节：各模板的披露层级路径有哪几级、型材哪一级是并存层级。
--   C 原型、PRD、需求文档里都没有，凭记忆写的，没有对照来源核对：
--       数值修约的小数位（厚度、壁厚 2 位，宽度 0 位；需求只说“按该维度的精度修约”，没有给位数）；
--       没有给成员的规格段怎么落到数值上（分段点取下一段段名里的第一个数，如“Φ12–14、Φ16–25、Φ28–40”的分段点是 16 和 28；
--       首段、末段按 PV-79 开口，所以“0.5–1.0mm”这样的首段实际包含 0.5 以下）；
--       脚手架扣件的三个段（直角、旋转、对接扣件）按“段名就是规格的取值”各放了一个同名的成员；
--       工字钢、槽钢理论重量的型号写法（原型是“20a 工字钢”，这里去掉后面的品名记成“20a”）；
--       各行的标识（固定的小数字）、排序号（照原型里出现的先后）；分段的版本号从 1 起。
--   理论重量的数值本身没有对照国标核对，只是照抄原型。
-- 这些都是原型的示例，不是评审过的主数据：上线前要由主数据负责人评审（需求 N-64、N-85）。
-- 没有放的：管材、板材第二维度的分段（V0.12 起不分段，原型里留着的 M.DIM2 是旧做法）；别名和等价写法（原型没有示例）；
-- 盘螺、高线、工字钢、槽钢、优特钢、不锈钢、法兰的标准规格清单（原型只给了规格段，没有给单规格）。
${out.join('\n')}`)
}
