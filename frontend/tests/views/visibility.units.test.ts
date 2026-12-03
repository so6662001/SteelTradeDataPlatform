/* PG-D08 名称可见性设置：没有界面的那部分——画像表单和接口之间的换算、“改了哪几项”、缺哪几项、
 * 切换的影响、不是“已上架”时的说明、时间的写法。 */
import { describe, expect, it } from 'vitest'
import type { ListingOptions, ListingProfile } from '@/api/sdp-downstream-api'
import { bandKey, blankForm, changesOf, cloneForm, formOf, hasNonSteel, hasSteel, inputOf, missingOf, namesOf, rowsOf, sameForm, sameTargets, type ProfileForm } from '@/views/downstream/visibility/model'
import { actorText, dayText, effectText, impactsOf, minuteText, stateBanner } from '@/views/downstream/visibility/text'

const OPTIONS: ListingOptions = {
  categories: [
    { categoryCode: 'CS', name: '建筑钢材', steel: true },
    { categoryCode: 'HR', name: '热轧板卷', steel: true },
    { categoryCode: 'PIPE', name: '管材', steel: true },
    { categoryCode: 'AUX', name: '配套辅材', steel: false },
  ],
  steelScaleBands: [
    { band: 'FROM_20_TO_50', label: '20–50 万吨' },
    { band: 'FROM_50_TO_100', label: '50–100 万吨' },
  ],
  nonSteelScaleBands: [
    { lowerWan: 0, upperWan: 500, label: '500 万元以下', current: true },
    { lowerWan: 10000, label: '1 亿元以上', current: true },
  ],
  coverages: [
    { coverage: 'FULL', label: '全量上传' },
    { coverage: 'MAIN_CATEGORY', label: '部分上传：仅主营大类' },
  ],
  brands: [
    { brandCode: 'B1', name: '东岳' },
    { brandCode: 'B2', name: '金江' },
  ],
  maxTargets: 200,
}

const PROFILE: ListingProfile = {
  version: 3,
  state: 'EFFECTIVE',
  region: { provinceCode: '320000', provinceName: '江苏', cityCode: '320500', cityName: '苏州市', area: '华东' },
  categories: [
    { categoryCode: 'CS', name: '建筑钢材', steel: true, main: true },
    { categoryCode: 'HR', name: '热轧板卷', steel: true, main: false },
    { categoryCode: 'AUX', name: '配套辅材', steel: false, main: false },
  ],
  brands: [{ brandCode: 'B1', name: '东岳' }],
  steelScaleBand: 'FROM_50_TO_100',
  nonSteelScaleBand: { lowerWan: 0, upperWan: 500, label: '500 万元以下', current: true },
  coverage: 'FULL',
  confirmedAt: '2026-03-17T09:20:00+08:00',
}

const REGIONS: Record<string, string> = { '320000': '江苏', '320500': '苏州市', '330000': '浙江', '330100': '杭州市' }
const regionName = (code: string): string => REGIONS[code] ?? code
const names = namesOf(OPTIONS, [PROFILE])
const pub = formOf(PROFILE)
const edited = (change: Partial<ProfileForm>): ProfileForm => ({ ...cloneForm(pub), ...change })

describe('画像表单和接口的画像', () => {
  it('接口的画像换成表单：所在地是省和市的代码，主营大类单独记，规模档（非钢材）用上下界拼的键', () => {
    expect(pub).toEqual({ loc: ['320000', '320500'], cats: ['CS', 'HR', 'AUX'], main: 'CS', brands: ['B1'], steelBand: 'FROM_50_TO_100', nsBand: '0-500', coverage: 'FULL' })
    expect(formOf(undefined)).toEqual(blankForm())
    expect(bandKey({ lowerWan: 10000 })).toBe('10000-')
  })

  it('原来申报的规模档（非钢材）不是现行的一档：不带进表单，要重新选', () => {
    const stale = formOf({ ...PROFILE, nonSteelScaleBand: { lowerWan: 0, upperWan: 300, label: '300 万元以下', current: false } })
    expect(stale.nsBand).toBe('')
    expect(missingOf(stale, names)).toEqual(['规模档（非钢材）'])
  })

  it('名称先从画像里取、再用可选项的盖上：可选项里已经没有的大类和品牌也有名称', () => {
    const withOld = namesOf(OPTIONS, [{ ...PROFILE, categories: [...PROFILE.categories, { categoryCode: 'OLD', name: '停用的大类', steel: true, main: false }], brands: [{ brandCode: 'B9', name: '停用的品牌' }] }, undefined])
    expect(withOld.category.OLD).toBe('停用的大类')
    expect(withOld.steel.OLD).toBe(true)
    expect(withOld.brand.B9).toBe('停用的品牌')
    expect(withOld.category.PIPE).toBe('管材')
    expect(namesOf(null, [PROFILE]).category).toEqual({ CS: '建筑钢材', HR: '热轧板卷', AUX: '配套辅材' })
    expect(namesOf(null, [PROFILE]).coverage).toEqual({})
  })

  it('有没有钢材、非钢材大类', () => {
    expect([hasSteel(pub, names), hasNonSteel(pub, names)]).toEqual([true, true])
    expect([hasSteel({ cats: ['AUX'] }, names), hasNonSteel({ cats: ['AUX'] }, names)]).toEqual([false, true])
    expect([hasSteel({ cats: [] }, names), hasNonSteel({ cats: ['CS'] }, names)]).toEqual([false, false])
  })

  it('表单换成交给接口的画像：主营标在大类上；没有选品牌不带品牌；没有申报钢材（非钢材）大类不带那一项规模档', () => {
    expect(inputOf(pub, names)).toEqual({
      cityCode: '320500',
      categories: [{ categoryCode: 'CS', main: true }, { categoryCode: 'HR', main: false }, { categoryCode: 'AUX', main: false }],
      brandCodes: ['B1'],
      steelScaleBand: 'FROM_50_TO_100',
      nonSteelScaleBand: { lowerWan: 0, upperWan: 500 },
      coverage: 'FULL',
    })
    /* 只剩非钢材：表单里钢材的规模档还留着，交给接口时不带 */
    expect(inputOf(edited({ cats: ['AUX'], main: 'AUX', brands: [], nsBand: '10000-' }), names)).toEqual({ cityCode: '320500', categories: [{ categoryCode: 'AUX', main: true }], nonSteelScaleBand: { lowerWan: 10000 }, coverage: 'FULL' })
    expect(inputOf(edited({ cats: ['CS'] }), names).nonSteelScaleBand).toBeUndefined()
  })

  it('两份表单一样不一样：大类、品牌只是先后不同算一样', () => {
    expect(sameForm(pub, cloneForm(pub))).toBe(true)
    expect(sameForm(pub, edited({ cats: ['AUX', 'CS', 'HR'] }))).toBe(true)
    expect(sameForm(pub, edited({ main: 'HR' }))).toBe(false)
    expect(sameForm(pub, edited({ loc: ['330000', '330100'] }))).toBe(false)
    expect(sameForm(pub, edited({ coverage: 'MAIN_CATEGORY' }))).toBe(false)
  })

  it('白名单和已经保存的名单是不是同一批厂家，不看先后', () => {
    expect(sameTargets(['2', '1'], [{ buyerId: '1' }, { buyerId: '2' }])).toBe(true)
    expect(sameTargets(['1'], [{ buyerId: '1' }, { buyerId: '2' }])).toBe(false)
    expect(sameTargets(['1', '3'], [{ buyerId: '1' }, { buyerId: '2' }])).toBe(false)
    expect(sameTargets([], [])).toBe(true)
  })
})

describe('画像改了哪几项（照原型的 changes）', () => {
  it('没有改是空的；大类只是先后不同不算改', () => {
    expect(changesOf(pub, cloneForm(pub), names, regionName)).toEqual([])
    expect(changesOf(pub, edited({ cats: ['HR', 'CS', 'AUX'] }), names, regionName)).toEqual([])
  })

  it('每一项的写法：所在地用“ · ”连，大类和品牌用顿号连，规模档带“年销量”“年销售额”，没有的写“—”', () => {
    const form = edited({ loc: ['330000', '330100'], cats: ['CS', 'AUX', 'PIPE'], main: 'AUX', brands: [], steelBand: 'FROM_20_TO_50', nsBand: '10000-', coverage: 'MAIN_CATEGORY' })
    expect(changesOf(pub, form, names, regionName)).toEqual([
      { k: '所在地', a: '江苏 · 苏州市', b: '浙江 · 杭州市' },
      { k: '经营大类', a: '建筑钢材、热轧板卷、配套辅材', b: '建筑钢材、配套辅材、管材' },
      { k: '主营大类', a: '建筑钢材', b: '配套辅材' },
      { k: '代理品牌', a: '东岳', b: '—' },
      { k: '规模档（钢材）', a: '年销量 50–100 万吨', b: '年销量 20–50 万吨' },
      { k: '规模档（非钢材）', a: '年销售额 500 万元以下', b: '年销售额 1 亿元以上' },
      { k: '数据覆盖声明', a: '全量上传', b: '部分上传：仅主营大类' },
    ])
  })

  it('去掉了全部钢材大类：规模档（钢材）变成“未申报”；去掉非钢材同理', () => {
    expect(changesOf(pub, edited({ cats: ['AUX'], main: 'AUX' }), names, regionName).filter((c) => c.k.startsWith('规模档'))).toEqual([{ k: '规模档（钢材）', a: '年销量 50–100 万吨', b: '未申报' }])
    expect(changesOf(pub, edited({ cats: ['CS', 'HR'] }), names, regionName).filter((c) => c.k.startsWith('规模档'))).toEqual([{ k: '规模档（非钢材）', a: '年销售额 500 万元以下', b: '未申报' }])
  })

  it('原来没有、现在也没有非钢材大类：不列规模档（非钢材）这一行', () => {
    const steelOnly = edited({ cats: ['CS'], nsBand: '' })
    expect(changesOf(steelOnly, { ...cloneForm(steelOnly), coverage: 'MAIN_CATEGORY' }, names, regionName).map((c) => c.k)).toEqual(['数据覆盖声明'])
  })
})

describe('申请上架时逐项列出的内容、还缺哪几项', () => {
  it('逐项列出：有钢材才列规模档（钢材），有非钢材才列规模档（非钢材）', () => {
    expect(rowsOf(pub, names, regionName)).toEqual([
      { k: '所在地', v: '江苏 · 苏州市' },
      { k: '经营大类', v: '建筑钢材、热轧板卷、配套辅材' },
      { k: '主营大类', v: '建筑钢材' },
      { k: '代理品牌', v: '东岳' },
      { k: '规模档（钢材）', v: '年销量 50–100 万吨' },
      { k: '规模档（非钢材）', v: '年销售额 500 万元以下' },
      { k: '数据覆盖声明', v: '全量上传' },
    ])
    expect(rowsOf(blankForm(), names, regionName).map((r) => `${r.k}=${r.v}`)).toEqual(['所在地=—', '经营大类=—', '主营大类=—', '代理品牌=—', '数据覆盖声明=—'])
    expect(rowsOf(edited({ cats: ['CS'], steelBand: '' }), names, regionName).find((r) => r.k === '规模档（钢材）')?.v).toBe('未申报')
  })

  it('缺的项：所在地要选到市、至少一个大类、主营、对应的规模档、覆盖声明；填全了是空的', () => {
    expect(missingOf(pub, names)).toEqual([])
    expect(missingOf(blankForm(), names)).toEqual(['所在地（要选到市）', '经营大类（至少一个）', '数据覆盖声明'])
    expect(missingOf(edited({ loc: ['330000'] }), names)).toEqual(['所在地（要选到市）'])
    expect(missingOf(edited({ main: '' }), names)).toEqual(['主营大类'])
    expect(missingOf(edited({ main: 'PIPE' }), names)).toEqual(['主营大类'])
    expect(missingOf(edited({ steelBand: '', nsBand: '' }), names)).toEqual(['规模档（钢材）', '规模档（非钢材）'])
    expect(missingOf(edited({ cats: ['AUX'], main: 'AUX', steelBand: '' }), names)).toEqual([])
  })
})

describe('切换的影响（照原型的 impacts）', () => {
  it('改成匿名：编号用打码的那一个；下一周期的日期没有接口，写“—”', () => {
    expect(impactsOf('ANONYMOUS', 0, '华东·建材·*****')).toEqual([
      '匿名后，厂家在名录和它的“数据来源企业名单”中都看不到企业名称，只看到编号“华东·建材·*****”和画像。',
      '对已订阅你的厂家，下一周期（—）起名单中的展示由企业名称改为编号；此前已经看到过名称的厂家，平台无法让其不知情。',
      '实名、匿名、只对指定厂家可见三种方式享有的行业对标权益相同。',
    ])
  })

  it('改成实名、只对指定厂家可见：后一种写明选了几家', () => {
    expect(impactsOf('REAL_NAME', 0, '—')).toEqual(['实名后，全部厂家都能在名录中看到企业名称和画像。', '对已订阅你的厂家，下一周期（—）起名单中的展示由编号改为企业名称。', '实名、匿名、只对指定厂家可见三种方式享有的行业对标权益相同。'])
    const designated = impactsOf('DESIGNATED', 3, '—')
    expect(designated).toHaveLength(4)
    expect(designated[0]).toBe('只有所选的 3 家厂家能在名录中看到并订阅你，对它们实名展示；其他厂家在名录中看不到你。')
    expect(designated[1]).toBe('白名单以外、但当前已订阅你的厂家：本周期内不受影响，下一周期（—）起其名额释放，厂家可免费替换（具体处理规则待业务方确定），你无需操作。被订阅家数可能减少。')
    expect(designated[2]).toBe('为保护订阅方，平台不显示白名单内哪些厂家已订阅你。')
  })

  it('改成不上架：没有“权益相同”那一条；家数和日期有了接口以后填进去', () => {
    expect(impactsOf('NONE', 0, '—')).toEqual([
      '不上架后，你不再出现在任何厂家的名录中，不能被新订阅。',
      '当前 — 家订阅在本周期结束后（— 起）终止，厂家的名额释放并可免费替换（具体处理规则待业务方确定）。',
      '不上架的企业可获得的行业对标数据范围可能少于上架企业。',
    ])
    expect(impactsOf('NONE', 0, '—', '23', '2026-12-01')[1]).toBe('当前 23 家订阅在本周期结束后（2026-12-01 起）终止，厂家的名额释放并可免费替换（具体处理规则待业务方确定）。')
  })
})

describe('不是“已上架”时页面上方的说明', () => {
  const base = { requestedMode: undefined, canApply: true, appliedAt: undefined, reviewedAt: undefined, reviewNote: undefined, delistedAt: undefined, delistReason: undefined, delistNote: undefined }

  it('已上架没有说明', () => {
    expect(stateBanner({ ...base, status: 'LISTED', canApply: false })).toBeNull()
  })

  it('待审核：写明申请的方式、提交时间，不能改、不能撤回', () => {
    expect(stateBanner({ ...base, status: 'PENDING', canApply: false, requestedMode: 'ANONYMOUS', appliedAt: '2026-11-24T14:30:00+08:00' })).toEqual({
      title: '上架申请待审核',
      lines: ['申请的上架方式：匿名上架；提交时间 2026-11-24 14:30。平台运营审核通过以后才在名录中上架。', '审核期间不能修改上架方式和企业画像，也不能撤回申请。'],
    })
  })

  it('已下架：写明时间和原因（运营下架带上运营写的原因）；能不能再申请各有一句', () => {
    expect(stateBanner({ ...base, status: 'DELISTED', delistedAt: '2026-11-24T14:30:00+08:00', delistReason: 'ENTERPRISE' })).toEqual({
      title: '已下架',
      lines: ['下架时间 2026-11-24 14:30；下架原因：企业改为不上架。现在不在任何厂家的名录中。', '要重新上架：选一种上架方式、核对企业画像，然后“申请上架”，由平台运营审核。'],
    })
    const byOperator = stateBanner({ ...base, status: 'DELISTED', canApply: false, delistedAt: '2026-11-20T09:00:00+08:00', delistReason: 'OPERATOR', delistNote: '连续三个月没有上传数据' })!
    expect(byOperator.lines[0]).toBe('下架时间 2026-11-20 09:00；下架原因：平台运营下架（连续三个月没有上传数据）。现在不在任何厂家的名录中。')
    expect(byOperator.lines[1]).toBe('现在还不能申请上架：准入通过以后才能申请，正在办理退出的企业不能申请。')
    expect(stateBanner({ ...base, status: 'DELISTED', delistReason: 'EXIT' })!.lines[0]).toContain('下架原因：企业退出。')
  })

  it('未上架：上一次申请没有通过时带上原因；不能申请时说明', () => {
    expect(stateBanner({ ...base, status: 'NOT_LISTED' })).toEqual({ title: '未上架', lines: ['还没有上架，现在不在任何厂家的名录中。选一种上架方式、填写企业画像，然后“申请上架”，由平台运营审核。'] })
    expect(stateBanner({ ...base, status: 'NOT_LISTED', reviewedAt: '2026-11-23T10:00:00+08:00', reviewNote: '所在地和企业认证的不一致' })!.lines[0]).toBe('最近一次上架申请没有通过（2026-11-23 10:00）：所在地和企业认证的不一致')
    expect(stateBanner({ ...base, status: 'NOT_LISTED', canApply: false })!.lines).toEqual(['还没有上架，现在不在任何厂家的名录中。现在还不能申请上架：准入通过以后才能申请，正在办理退出的企业不能申请。'])
  })
})

describe('时间、生效、操作人的写法', () => {
  it('时间一律按北京时间写到分钟；没有或者不是时间写“—”', () => {
    expect(minuteText('2026-11-24T06:30:00Z')).toBe('2026-11-24 14:30')
    expect(minuteText('2026-11-23T23:52:05+08:00')).toBe('2026-11-23 23:52')
    expect(dayText('2026-03-16T17:20:00Z')).toBe('2026-03-17')
    expect([minuteText(undefined), minuteText('不是时间'), dayText(undefined)]).toEqual(['—', '—', '—'])
  })

  it('对厂家生效：有时间写“…… 起”，等审核的写“—”', () => {
    expect(effectText({ effectiveAt: '2026-11-24T14:30:00+08:00' })).toBe('2026-11-24 14:30 起')
    expect(effectText({})).toBe('—')
  })

  it('操作人：企业自己做的写姓名；平台运营、系统做的接口不给姓名', () => {
    expect(actorText({ actorType: 'ENTERPRISE', actorName: '陈海峰（企业管理员）' })).toBe('陈海峰（企业管理员）')
    expect(actorText({ actorType: 'OPERATOR' })).toBe('平台运营')
    expect(actorText({ actorType: 'SYSTEM' })).toBe('平台')
    expect(actorText({ actorType: 'ENTERPRISE' })).toBe('—')
  })
})
