/* “全品类主数据工作台”页面里不带画面的三块：把接口的值写成页面文字、三份变更日志合成一张表、分段点编辑器的计算。 */
import { describe, expect, it } from 'vitest'
import type { CategoryTemplateDim, DimensionBand, DimensionBandKind, DimensionProductDim, DimensionRollupLevel } from '@/api/sdp-biz-api'
import {
  FIRST_ID,
  NEST_TEXT,
  bandChanged,
  bandResult,
  buildBandForm,
  dropGroup,
  nextCut,
  takeMembers,
  type CutBandForm,
  type GroupBandForm,
} from '@/views/admin/master-category/bands'
import { categoryLogRow, dimensionLogRow, materialLogRow, mergeLogs, type LogRow } from '@/views/admin/master-category/logs'
import {
  NO_DATA,
  bandDimName,
  beforeDate,
  cardValue,
  categoryUnit,
  conversionText,
  countText,
  dateAfter,
  dimMetaText,
  kgRangeText,
  levelName,
  percentText,
  rollupHasBranch,
  rollupNote,
  rollupText,
  timeText,
} from '@/views/admin/master-category/text'

const level = (levelNo: number, branchNo: number, label: string): DimensionRollupLevel => ({ levelNo, branchNo, label, dim1Grain: 'value', dim2Grain: 'none' })

describe('把接口的值写成页面文字', () => {
  it('没有的数写“—”，不写 0；有的数带千分位、百分数一位小数', () => {
    expect([countText(null), countText(undefined), countText(0), countText(12345)]).toEqual([NO_DATA, NO_DATA, '0', '12,345'])
    expect([percentText(null), percentText(0), percentText(96.84)]).toEqual([NO_DATA, '0.0%', '96.8%'])
    /* 指标卡：没有数给空串（指标卡自己显示“—”），0 是 0 */
    expect([cardValue(null), cardValue(undefined), cardValue(0), cardValue(38)]).toEqual(['', '', 0, 38])
  })

  it('标准化深度的叫法；超出五级和没有深度的写“—”', () => {
    expect([1, 2, 3, 4, 5].map(levelName)).toEqual(['大类', '品名', '材质', '规格段', '单规格'])
    expect([levelName(null), levelName(undefined), levelName(0), levelName(6)]).toEqual([NO_DATA, NO_DATA, NO_DATA, NO_DATA])
  })

  it('披露层级路径：从细到粗，同一级并列的两条写在【】里', () => {
    const plain = [level(3, 1, '全部'), level(1, 1, '规格'), level(2, 1, '规格段')]
    expect(rollupText(plain)).toBe('规格 → 规格段 → 全部')
    expect(rollupHasBranch(plain)).toBe(false)

    const section = [level(1, 1, '规格 × 段'), level(2, 2, '规格段 × 段'), level(2, 1, '规格（不分段）'), level(3, 1, '规格段'), level(4, 1, '全部')]
    expect(rollupText(section)).toBe('规格 × 段 → 【规格（不分段）、规格段 × 段】 → 规格段 → 全部')
    expect(rollupHasBranch(section)).toBe(true)
    expect(rollupText([])).toBe('')
  })

  it('路径下面的一句话：一个维度的写“单维度模板”，两个维度都按实际取值披露的写“不分段”，别的不写', () => {
    const dim = (seq: number, name: string, valueKind: CategoryTemplateDim['valueKind']): CategoryTemplateDim => ({ seq, dimCode: `D${seq}`, name, valueKind, unit: 'mm', apiField: 'f', required: true, note: null })
    const actual = { discloseMode: 'actual' }
    const band = { discloseMode: 'banded' }
    expect(rollupNote([dim(1, '规格', 'discrete')], [band])).toBe('单维度模板，只有这一条路径')
    expect(rollupNote([dim(1, '厚度', 'continuous'), dim(2, '宽度', 'continuous')], [actual, actual])).toBe('不分段：厂家直接看实际厚度 × 实际宽度，没有厚度段、宽度段一层')
    /* 维度的先后按 seq，不按给的顺序；离散的第一维度叫“单一规格” */
    expect(rollupNote([dim(2, '壁厚', 'continuous'), dim(1, '规格', 'discrete')], [actual, actual])).toBe('不分段：厂家直接看单一规格 × 实际壁厚，没有规格段、壁厚段一层')
    expect(rollupNote([dim(1, '规格', 'discrete'), dim(2, '段', 'continuous')], [actual, band])).toBe('')
    /* 维度的披露方式还没取到的时候不写“不分段” */
    expect(rollupNote([dim(1, '厚度', 'continuous'), dim(2, '宽度', 'continuous')], [])).toBe('')
    expect(rollupNote([], [])).toBe('')
  })

  it('模板维度那一行灰字：取值类型、单位、接口字段、说明、必填；没有的不留空位', () => {
    const dim: CategoryTemplateDim = { seq: 2, dimCode: 'WIDTH', name: '宽度', valueKind: 'continuous', unit: 'mm', apiField: 'widthMm', required: false, note: '卷板可以不传' }
    expect(dimMetaText(dim)).toEqual({ before: ' · 连续 · mm · ', field: 'widthMm', after: ' · 卷板可以不传 · 选填' })
    expect(dimMetaText({ ...dim, valueKind: 'discrete', unit: null, note: null, required: true })).toEqual({ before: ' · 离散 · ', field: 'widthMm', after: ' · 必填' })
  })

  it('可换算的上传单位；没有维护的写明其他单位拒收', () => {
    expect(conversionText([{ uploadUnit: '只', factor: 1 }, { uploadUnit: '箱', factor: 50 }])).toBe('“只”按 1:1 换算，“箱”按 1:50 换算')
    expect(conversionText([])).toBe('未维护换算关系，其他单位拒收')
  })

  it('公斤段各段的每米公斤数：比值乘理论重量；段没有上下界时不给', () => {
    const bands = [
      { lower: 0.97, upper: null },
      { lower: 0.95, upper: 0.97 },
      { lower: 0.92, upper: 0.95 },
      { lower: null, upper: 0.92 },
    ]
    expect(kgRangeText(bands, 27.929)).toEqual(['27.09 以上', '26.53–27.09', '25.69–26.53', '25.69 以下'])
    expect(kgRangeText([{ lower: null, upper: null }], 27.929)).toEqual([])
    expect(kgRangeText([], 27.929)).toEqual([])
  })

  it('分段叫什么：第一维度是“某某段”，型材第二维度按品名配置的那一种叫', () => {
    expect(bandDimName({ seq: 1, name: '规格' }, null)).toBe('规格段')
    expect(bandDimName({ seq: 1, name: '厚度' }, 'kg')).toBe('厚度段')
    expect(bandDimName({ seq: 2, name: '第二维度' }, 'kg')).toBe('公斤段')
    expect(bandDimName({ seq: 2, name: '第二维度' }, 'neg_tolerance')).toBe('负差段')
    expect(bandDimName({ seq: 2, name: '壁厚' }, null)).toBe('壁厚')
  })

  it('计量单位、时间（一律北京时间）', () => {
    expect([categoryUnit({ measureType: 'tonnage' }), categoryUnit({ measureType: 'quantity' })]).toEqual(['吨', '数量'])
    expect(timeText('2026-11-25T09:40:00+08:00')).toBe('2026-11-25 09:40')
    expect(timeText('2026-11-25T18:05:00Z')).toBe('2026-11-26 02:05')
    expect(timeText('不是时间')).toBe('不是时间')
  })

  it('最早的生效日期：北京时间的今天往后数；更早的日期不给选', () => {
    /* 协调世界时 11 月 30 日 17 点，北京时间已经是 12 月 1 日 */
    const now = new Date('2026-11-30T17:00:00Z')
    expect([dateAfter(0, now), dateAfter(7, now), dateAfter(30, now)]).toEqual(['2026-12-01', '2026-12-08', '2026-12-31'])
    const disabled = beforeDate('2026-12-08')
    expect([disabled(new Date('2026-12-07T00:00:00')), disabled(new Date('2026-12-08T00:00:00')), disabled(new Date('2026-12-09T00:00:00'))]).toEqual([true, false, false])
  })
})

describe('三份变更日志合成一张表', () => {
  const row = (key: string, occurredAt: string): LogRow => ({ key, source: 'category', occurredAt, operatorName: '赵启明', object: key, content: '', impact: null })

  it('各接口的记录写成同一种行：统计维度和材质品牌的对象前面带上是哪一种', () => {
    const base = { occurredAt: '2026-11-25T09:40:00+08:00', operatorName: '赵启明', objectName: '分段字典 BD-2026.11', content: '启用', impact: '全部品名' }
    expect(categoryLogRow({ ...base, logId: '9', objectType: 'category', action: 'update' } as never)).toMatchObject({ key: 'category-9', source: 'category', object: '分段字典 BD-2026.11', impact: '全部品名' })
    expect(dimensionLogRow({ ...base, logId: '9', objectType: 'band_scheme' } as never)).toMatchObject({ key: 'dimension-9', object: '分段字典 · 分段字典 BD-2026.11' })
    expect(materialLogRow({ ...base, logId: '9', objectType: 'brand', objectName: '鲁中' } as never)).toMatchObject({ key: 'material-9', object: '品牌 · 鲁中' })
  })

  it('都取完了：全部按时间从新到旧；同一时刻的按标识排，顺序稳定', () => {
    const merged = mergeLogs([
      { rows: [row('a2', '2026-11-25T09:00:00+08:00'), row('a1', '2026-11-20T09:00:00+08:00')], more: false },
      { rows: [row('b1', '2026-11-25T09:00:00+08:00'), row('b2', '2026-11-27T09:00:00+08:00')], more: false },
    ])
    expect(merged.more).toBe(false)
    expect(merged.rows.map((r) => r.key)).toEqual(['b2', 'a2', 'b1', 'a1'])
  })

  it('有一份还有下一页：只排到它已取到的最旧时刻，再旧的等取到了再排', () => {
    const merged = mergeLogs([
      { rows: [row('a1', '2026-11-27T09:00:00+08:00'), row('a2', '2026-11-24T09:00:00+08:00')], more: true },
      { rows: [row('b1', '2026-11-26T09:00:00+08:00'), row('b2', '2026-11-20T09:00:00+08:00')], more: false },
    ])
    /* b2 比 a 这一份已取到的最旧一条还旧：a 的下一页里可能有排在它前面的 */
    expect(merged).toMatchObject({ more: true })
    expect(merged.rows.map((r) => r.key)).toEqual(['a1', 'b1', 'a2'])
  })

  it('两份都还有下一页：以取得较浅的那一份为准；一行都没取到的那一份挡住全部', () => {
    const merged = mergeLogs([
      { rows: [row('a1', '2026-11-27T09:00:00+08:00'), row('a2', '2026-11-22T09:00:00+08:00')], more: true },
      { rows: [row('b1', '2026-11-26T09:00:00+08:00'), row('b2', '2026-11-25T09:00:00+08:00')], more: true },
    ])
    expect(merged.rows.map((r) => r.key)).toEqual(['a1', 'b1', 'b2'])
    expect(mergeLogs([{ rows: [row('a1', '2026-11-27T09:00:00+08:00')], more: false }, { rows: [], more: true }])).toEqual({ rows: [], more: true })
    expect(mergeLogs([])).toEqual({ rows: [], more: false })
  })
})

/* ---- 分段点编辑器 ---- */

const band = (seq: number, name: string, lower: number | null, upper: number | null, members: string[] = []): DimensionBand => ({ bandId: `b${seq}`, seq, name, lower, upper, members })

function dimOf(kind: DimensionBandKind | null, bands: DimensionBand[], over: { seq?: number; valueSource?: string; values?: string[] } = {}): DimensionProductDim {
  return {
    def: { dimId: '1', seq: over.seq ?? 1, dimCode: 'SPEC', name: '规格', unit: null, productId: null, discloseMode: 'banded', valueSource: over.valueSource ?? 'spec_list', specNorm: 'numeric', roundScale: null, otherLabel: null, blankLabel: null },
    values: (over.values ?? []).map((code, i) => ({ valueId: `v${i}`, code, displayName: code, numValue: null, sortNo: i, status: 'enabled', bandName: null })),
    aliases: [],
    bandKind: kind,
    bandVersionNo: kind ? 1 : null,
    bandEffectiveDate: kind ? '2026-11-01' : null,
    bands,
  } as DimensionProductDim
}

/** 优特钢的规格段：Φ16–50、Φ55–120、Φ130 以上（后端的口径：最小一段不设下界） */
const roundBar = (): CutBandForm => buildBandForm(dimOf('cut', [band(1, 'Φ16–50', null, 55), band(2, 'Φ55–120', 55, 130), band(3, 'Φ130 以上', 130, null)])) as CutBandForm

/** 壁厚段：带小数和单位 */
const wall = (): CutBandForm =>
  buildBandForm(dimOf('cut', [band(1, '2.0mm 以下', null, 2), band(2, '2.0–3.0mm', 2, 3), band(3, '3.0–4.5mm', 3, 4.5), band(4, '4.5mm 以上', 4.5, null)], { seq: 2, valueSource: 'value_table' })) as CutBandForm

/** 公斤段：按比值存，从大到小排 */
const kg = (): CutBandForm =>
  buildBandForm(
    dimOf('ratio', [band(1, '理重 97% 以上', 0.97, null), band(2, '理重 95%–97%', 0.95, 0.97), band(3, '理重 92%–95%', 0.92, 0.95), band(4, '理重 92% 以下', null, 0.92)], { seq: 2, valueSource: 'product_dim2' }),
  ) as CutBandForm

/** 螺纹钢的规格段：按规格归组 */
const rebar = (): GroupBandForm =>
  buildBandForm(
    dimOf('group', [band(1, 'Φ12–14', null, null, ['Φ12', 'Φ14']), band(2, 'Φ16–25', null, null, ['Φ16', 'Φ18', 'Φ20']), band(3, 'Φ28–40', null, null, ['Φ28', 'Φ32'])], {
      values: ['Φ12', 'Φ14', 'Φ16', 'Φ18', 'Φ20', 'Φ28', 'Φ32'],
    }),
  ) as GroupBandForm

const copy = <T,>(x: T): T => JSON.parse(JSON.stringify(x)) as T

describe('分段点编辑器：由接口的一套分段建出可以编辑的内容', () => {
  it('数值段：分段点是除最小一段以外各段的起点；最小一段没有下界就是开口', () => {
    const f = roundBar()
    expect(f).toMatchObject({ mode: 'cut', first: null, unit: '', dec: 0, step: 1, prefix: 'Φ', discrete: true, desc: false, scale: 1, asc: ['Φ16–50', 'Φ55–120', 'Φ130 以上'] })
    expect(f.cuts).toEqual([{ id: 'c1', v: 55 }, { id: 'c2', v: 130 }])
    expect(f.names).toEqual({})
  })

  it('带小数的段：保留的小数位、步长跟着来；单位从段名里认', () => {
    const f = wall()
    expect(f).toMatchObject({ first: null, unit: 'mm', dec: 1, step: 0.5, prefix: '', discrete: false, desc: false })
    expect(f.cuts.map((c) => c.v)).toEqual([2, 3, 4.5])
  })

  it('宽度段这样几百上千毫米的：步长 50', () => {
    const f = buildBandForm(dimOf('cut', [band(1, '1250mm 以下', null, 1250), band(2, '1250–1500mm', 1250, 1500), band(3, '1500mm 及以上', 1500, null)], { seq: 2, valueSource: 'value_table' })) as CutBandForm
    expect(f).toMatchObject({ unit: 'mm', dec: 0, step: 50 })
  })

  it('最小一段有下界的：首段带起点', () => {
    const f = buildBandForm(dimOf('cut', [band(1, 'DN15–50', 15, 65), band(2, 'DN65–150', 65, 200), band(3, 'DN200 以上', 200, null)])) as CutBandForm
    expect(f.first).toBe(15)
    expect(f.cuts.map((c) => c.v)).toEqual([65, 200])
  })

  it('公斤段：接口里是比值，编辑器里是百分数；从大到小排的倒过来编辑', () => {
    const f = kg()
    expect(f).toMatchObject({ mode: 'cut', first: null, unit: '%', dec: 0, step: 1, prefix: '理重 ', desc: true, scale: 100, discrete: false })
    expect(f.cuts.map((c) => c.v)).toEqual([92, 95, 97])
    expect(f.asc).toEqual(['理重 92% 以下', '理重 92%–95%', '理重 95%–97%', '理重 97% 以上'])
  })

  it('按规格归组的段：每段是一组规格，可选的规格是这个品名启用的标准规格', () => {
    const f = rebar()
    expect(f.mode).toBe('group')
    expect(f.all).toEqual(['Φ12', 'Φ14', 'Φ16', 'Φ18', 'Φ20', 'Φ28', 'Φ32'])
    expect(f.groups).toEqual([
      { id: 'g0', name: 'Φ12–14', members: ['Φ12', 'Φ14'] },
      { id: 'g1', name: 'Φ16–25', members: ['Φ16', 'Φ18', 'Φ20'] },
      { id: 'g2', name: 'Φ28–40', members: ['Φ28', 'Φ32'] },
    ])
  })

  it('没有配置单规格的：可选的规格取各段里已有的；标成数值段却一个上下界都没有的也按归组处理', () => {
    const noValues = buildBandForm(dimOf('group', [band(1, 'HW 系列', null, null, ['HW200×200']), band(2, 'HN 系列', null, null, ['HN300×150', 'HW200×200'])])) as GroupBandForm
    expect(noValues.all).toEqual(['HW200×200', 'HN300×150'])

    const named = buildBandForm(dimOf('cut', [band(1, '直角扣件', null, null), band(2, '旋转扣件', null, null)])) as GroupBandForm
    expect(named).toMatchObject({ mode: 'group', all: [] })
    expect(named.groups.map((g) => g.name)).toEqual(['直角扣件', '旋转扣件'])
  })

  it('没有分段的维度建不出来', () => {
    expect(buildBandForm(dimOf(null, []))).toBeNull()
    expect(buildBandForm(dimOf('cut', []))).toBeNull()
  })

  it('接口给的段不按序号排也没关系', () => {
    const f = buildBandForm(dimOf('cut', [band(3, 'Φ130 以上', 130, null), band(1, 'Φ16–50', null, 55), band(2, 'Φ55–120', 55, 130)])) as CutBandForm
    expect(f.asc).toEqual(['Φ16–50', 'Φ55–120', 'Φ130 以上'])
  })
})

describe('分段点编辑器：数值段的实时结果和校验', () => {
  it('没有改动：各段还是现行的名称，校验都过，变更类型是“只改显示名称”', () => {
    const base = roundBar()
    const r = bandResult(copy(base), base)
    expect(r.segs).toEqual([
      { label: 'Φ16–50', auto: 'Φ16–50', range: '小于 55', chg: false },
      { label: 'Φ55–120', auto: 'Φ55–120', range: '大于等于 55，小于 130', chg: false },
      { label: 'Φ130 以上', auto: 'Φ130 以上', range: '大于等于 130', chg: false },
    ])
    expect(r.checks.map((c) => [c.t, c.ok])).toEqual([
      ['分段点从小到大排列，没有重复', true],
      ['各段互不重叠', true],
      ['覆盖全部取值（末段开口，首段开口）', true],
      ['显示名称不重复', true],
    ])
    expect(r.nest).toBe('same')
    expect(r.bad).toEqual([false, false])
    expect(r.labels).toEqual(['Φ16–50', 'Φ55–120', 'Φ130 以上'])
    expect(bandChanged(copy(base), base)).toBe(false)
  })

  it('新增一个分段点：一段拆成两段，新的两段自动起名并标“有变化”，变更类型是在既有边界内拆分', () => {
    const base = roundBar()
    const f = copy(base)
    f.cuts.splice(1, 0, { id: 'n1', v: 80 })
    const r = bandResult(f, base)
    expect(r.segs.map((s) => [s.label, s.range, s.chg])).toEqual([
      ['Φ16–50', '小于 55', false],
      ['Φ55 至 Φ80 之前', '大于等于 55，小于 80', true],
      ['Φ80 至 Φ130 之前', '大于等于 80，小于 130', true],
      ['Φ130 以上', '大于等于 130', false],
    ])
    expect(r.auto).toMatchObject({ c1: 'Φ55 至 Φ80 之前', n1: 'Φ80 至 Φ130 之前' })
    expect(r.nest).toBe('split')
    expect(NEST_TEXT[r.nest]).toContain('可以申请重算历史数据')
    expect(bandChanged(f, base)).toBe(true)
  })

  it('删除一个分段点：相邻两段合并，变更类型是合并相邻段', () => {
    const base = roundBar()
    const f = copy(base)
    f.cuts.splice(0, 1)
    const r = bandResult(f, base)
    expect(r.segs.map((s) => [s.label, s.chg])).toEqual([['Φ130 以下', true], ['Φ130 以上', false]])
    expect(r.nest).toBe('merge')
  })

  it('改分段点的数值：移动了边界，新旧分段不嵌套，历史数据不重算', () => {
    const base = roundBar()
    const f = copy(base)
    f.cuts[0].v = 60
    const r = bandResult(f, base)
    expect(r.nest).toBe('none')
    expect(NEST_TEXT[r.nest]).toBe('移动了边界（新旧分段不嵌套），历史数据不重算，按当时生效的版本展示')
    expect(r.segs.map((s) => s.chg)).toEqual([true, true, false])
  })

  it('既加又减：不嵌套', () => {
    const base = roundBar()
    const f = copy(base)
    f.cuts = [{ id: 'c2', v: 130 }, { id: 'n1', v: 200 }]
    expect(bandResult(f, base).nest).toBe('none')
  })

  it('分段点没有按从小到大排、有重复、没有填：那几行标红，前两条校验不过', () => {
    const base = roundBar()
    const f = copy(base)
    f.cuts = [{ id: 'c1', v: 130 }, { id: 'c2', v: 55 }, { id: 'n1', v: 130 }, { id: 'n2', v: null }]
    const r = bandResult(f, base)
    expect(r.bad).toEqual([false, true, true, true])
    expect(r.checks.slice(0, 2).map((c) => c.ok)).toEqual([false, false])
    expect(r.checks[0].why).toBe('标红的行需要修改，或点“按数值排序”')
    /* 没填的分段点在段的范围里写成“?” */
    expect(r.segs.at(-1)?.range).toBe('大于等于 ?')
  })

  it('首段有起点时：第一个分段点不能小于等于起点；起点改了算移动边界，说明里带上起点', () => {
    const base = buildBandForm(dimOf('cut', [band(1, 'DN15–50', 15, 65), band(2, 'DN65–150', 65, 200), band(3, 'DN200 以上', 200, null)])) as CutBandForm
    const f = copy(base)
    expect(bandResult(f, base).checks[2].t).toBe('覆盖全部取值（末段开口，首段从 15 起，小于它的数据进入待映射）')
    expect(bandResult(f, base).segs[0]).toMatchObject({ label: 'DN15–50', range: '大于等于 15，小于 65', chg: false })

    f.first = 65
    expect(bandResult(f, base).bad).toEqual([true, false])
    f.first = 20
    expect(bandResult(f, base)).toMatchObject({ nest: 'none', bad: [false, false] })
    expect(bandResult(f, base).segs[0]).toMatchObject({ label: 'DN20 至 DN65 之前', chg: true })
  })

  it('另起显示名称：这一段标“有变化”；和别的段重名时校验不过；只改名称算有改动但分段点没变', () => {
    const base = roundBar()
    const f = copy(base)
    f.names[FIRST_ID] = ' 小规格 '
    let r = bandResult(f, base)
    expect(r.segs[0]).toMatchObject({ label: '小规格', auto: 'Φ16–50', chg: true })
    expect(r.nest).toBe('same')
    expect(bandChanged(f, base)).toBe(true)

    f.names.c1 = '小规格'
    r = bandResult(f, base)
    expect(r.checks[3]).toMatchObject({ t: '显示名称不重复', ok: false })
  })

  it('自动起的段名：带单位的连续取值写成“a–b单位”，百分数写成“a%–b%”，保留小数位', () => {
    const w = wall()
    const fw = copy(w)
    fw.cuts.splice(1, 0, { id: 'n1', v: 2.5 })
    expect(bandResult(fw, w).segs.map((s) => s.label)).toEqual(['2.0mm 以下', '2.0–2.5mm', '2.5–3.0mm', '3.0–4.5mm', '4.5mm 以上'])
    expect(bandResult(fw, w).segs[1].range).toBe('大于等于 2.0，小于 2.5')

    const k = kg()
    const fk = copy(k)
    fk.cuts.splice(1, 0, { id: 'n1', v: 93 })
    const r = bandResult(fk, k)
    expect(r.segs.map((s) => s.label)).toEqual(['理重 92% 以下', '理重 92%–93%', '理重 93%–95%', '理重 95%–97%', '理重 97% 以上'])
    /* 现行的是从大到小排的：给出去的段名顺序跟着倒过来 */
    expect(r.labels).toEqual(['理重 97% 以上', '理重 95%–97%', '理重 93%–95%', '理重 92%–93%', '理重 92% 以下'])
    expect(r.nest).toBe('split')
  })

  it('新增分段点放在最后一个后面：整数的隔 10 个步长，带小数的隔 3 个，步长 50 的隔 5 个', () => {
    expect(nextCut(roundBar())).toBe(140)
    expect(nextCut(wall())).toBe(6)
    expect(nextCut({ ...roundBar(), step: 50, cuts: [{ id: 'c1', v: 1500 }] })).toBe(1750)
    expect(nextCut({ ...roundBar(), cuts: [], first: 15 })).toBe(25)
    expect(nextCut({ ...roundBar(), cuts: [], first: null })).toBe(10)
  })
})

describe('分段点编辑器：按规格归组的段', () => {
  it('没有改动：各段写明几个规格，校验都过', () => {
    const base = rebar()
    const r = bandResult(copy(base), base)
    expect(r.segs).toEqual([
      { label: 'Φ12–14', auto: '', range: '2 个规格', chg: false },
      { label: 'Φ16–25', auto: '', range: '3 个规格', chg: false },
      { label: 'Φ28–40', auto: '', range: '2 个规格', chg: false },
    ])
    expect(r.checks.map((c) => [c.t, c.ok])).toEqual([['各段都有名称，且不重复', true], ['每个规格只属于一个段', true], ['覆盖全部规格', true]])
    expect(r.nest).toBe('same')
    expect(bandChanged(copy(base), base)).toBe(false)
  })

  it('把规格选进另一段：自动从原来的段移出；两段的边界动了，不嵌套', () => {
    const base = rebar()
    const f = copy(base)
    f.groups[0].members = ['Φ12', 'Φ14', 'Φ16']
    takeMembers(f, f.groups[0], f.groups[0].members)
    expect(f.groups[1].members).toEqual(['Φ18', 'Φ20'])
    const r = bandResult(f, base)
    expect(r.checks.every((c) => c.ok)).toBe(true)
    expect(r.nest).toBe('none')
    expect(r.segs.map((s) => s.chg)).toEqual([true, true, false])
  })

  it('删除一段：它的规格并入上一段（删第一段并入下一段），算合并；只剩一段时不给删', () => {
    const base = rebar()
    const f = copy(base)
    dropGroup(f, 2)
    expect(f.groups.map((g) => [g.name, g.members])).toEqual([['Φ12–14', ['Φ12', 'Φ14']], ['Φ16–25', ['Φ16', 'Φ18', 'Φ20', 'Φ28', 'Φ32']]])
    expect(bandResult(f, base).nest).toBe('merge')

    const g = copy(base)
    dropGroup(g, 0)
    expect(g.groups[0]).toMatchObject({ name: 'Φ16–25', members: ['Φ16', 'Φ18', 'Φ20', 'Φ12', 'Φ14'] })
    dropGroup(g, 0)
    dropGroup(g, 0)
    expect(g.groups).toHaveLength(1)
  })

  it('把一段拆成两段：在既有的段里拆，算拆分', () => {
    const base = rebar()
    const f = copy(base)
    f.groups[1].members = ['Φ16']
    f.groups.splice(2, 0, { id: 'n1', name: 'Φ18–25', members: ['Φ18', 'Φ20'] })
    const r = bandResult(f, base)
    expect(r.nest).toBe('split')
    expect(r.checks.every((c) => c.ok)).toBe(true)
  })

  it('段没有名称或重名、规格落在两个段里、有规格没归进任何段：各自的校验不过，写明是哪些', () => {
    const base = rebar()
    const f = copy(base)
    f.groups[0].name = ''
    f.groups[2].name = 'Φ16–25'
    f.groups[0].members = ['Φ12', 'Φ16']
    const r = bandResult(f, base)
    expect(r.segs[0].label).toBe('（未命名）')
    expect(r.bad).toEqual([true, false, true])
    expect(r.checks.map((c) => [c.t, c.ok, c.ok ? '' : c.why])).toEqual([
      ['各段都有名称，且不重复', false, undefined],
      ['每个规格只属于一个段', false, 'Φ16'],
      ['覆盖全部规格', false, '未归入任何段：Φ14'],
    ])
  })

  it('只改段的名称：分段没变，但算有改动', () => {
    const base = rebar()
    const f = copy(base)
    f.groups[0].name = '小规格'
    expect(bandResult(f, base)).toMatchObject({ nest: 'same', labels: ['小规格', 'Φ16–25', 'Φ28–40'] })
    expect(bandChanged(f, base)).toBe(true)
  })

  it('没有配置单规格的品名：按段数的增减判断；段里不写几个规格', () => {
    const base = buildBandForm(dimOf('cut', [band(1, '直角扣件', null, null), band(2, '旋转扣件', null, null), band(3, '对接扣件', null, null)])) as GroupBandForm
    const f = copy(base)
    expect(bandResult(f, base).segs[0].range).toBe('')
    f.groups.pop()
    expect(bandResult(f, base).nest).toBe('merge')
    f.groups.push({ id: 'n1', name: '碗扣', members: [] }, { id: 'n2', name: '盘扣', members: [] })
    expect(bandResult(f, base).nest).toBe('none')
  })

  it('两种编辑方式对不上时不给结果', () => {
    expect(bandResult(rebar(), roundBar())).toEqual({ segs: [], checks: [], bad: [], auto: {}, nest: 'same', labels: [] })
  })
})
