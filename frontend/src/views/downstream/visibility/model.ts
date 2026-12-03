/* PG-D08 名称可见性设置：企业画像在页面上的表单、它和接口的画像之间的换算、“改了哪几项”的算法（照原型的 changes）。
 * 这里没有界面，只有算法，单独测（tests/views/visibility.units.test.ts）。 */
import type { ListingCoverage, ListingNonSteelBand, ListingNonSteelBandInput, ListingOptions, ListingProfile, ListingProfileInput, ListingSteelScaleBand, ListingTarget } from '@/api/sdp-downstream-api'
import { NO_DATA } from './text'

/** 页面上的画像表单。大类、品牌、规模档、覆盖声明都记编码，显示的名称另查 */
export interface ProfileForm {
  /** 所在地：[省的代码, 市的代码]；没有选是空的 */
  loc: string[]
  /** 经营大类的编码 */
  cats: string[]
  /** 主营大类的编码 */
  main: string
  /** 代理品牌的编码 */
  brands: string[]
  steelBand: ListingSteelScaleBand | ''
  /** 规模档（非钢材）：bandKey 的结果 */
  nsBand: string
  coverage: ListingCoverage | ''
}

export const blankForm = (): ProfileForm => ({ loc: [], cats: [], main: '', brands: [], steelBand: '', nsBand: '', coverage: '' })

export const cloneForm = (f: ProfileForm): ProfileForm => ({ ...f, loc: [...f.loc], cats: [...f.cats], brands: [...f.brands] })

/** 规模档（非钢材）的一档没有编码，用上下界拼一个 */
export const bandKey = (band: Pick<ListingNonSteelBand, 'lowerWan' | 'upperWan'>): string => `${band.lowerWan}-${band.upperWan ?? ''}`

/** 接口的画像换成表单。申报的规模档（非钢材）不再是现行的一档时不带过来，要重新选 */
export function formOf(profile: ListingProfile | undefined): ProfileForm {
  if (!profile) return blankForm()
  return {
    loc: [profile.region.provinceCode, profile.region.cityCode],
    cats: profile.categories.map((c) => c.categoryCode),
    main: profile.categories.find((c) => c.main)?.categoryCode ?? '',
    brands: profile.brands.map((b) => b.brandCode),
    steelBand: profile.steelScaleBand ?? '',
    nsBand: profile.nonSteelScaleBand?.current ? bandKey(profile.nonSteelScaleBand) : '',
    coverage: profile.coverage,
  }
}

const sameSet = (a: readonly string[], b: readonly string[]): boolean => a.length === b.length && a.every((x) => b.includes(x))

export function sameForm(a: ProfileForm, b: ProfileForm): boolean {
  return a.loc.join() === b.loc.join() && sameSet(a.cats, b.cats) && a.main === b.main && sameSet(a.brands, b.brands) && a.steelBand === b.steelBand && a.nsBand === b.nsBand && a.coverage === b.coverage
}

/** 各种编码对应的名称 */
export interface Names {
  category: Record<string, string>
  /** 大类是不是钢材 */
  steel: Record<string, boolean>
  brand: Record<string, string>
  steelBand: Record<string, string>
  nsBand: Record<string, string>
  coverage: Record<string, string>
}

/** 名称从可选项里取；画像里有、可选项里已经没有的（停用的大类、品牌，不再现行的档）从画像里补 */
export function namesOf(options: ListingOptions | null, profiles: (ListingProfile | undefined)[]): Names {
  const names: Names = { category: {}, steel: {}, brand: {}, steelBand: {}, nsBand: {}, coverage: {} }
  for (const p of profiles) {
    if (!p) continue
    for (const c of p.categories) {
      names.category[c.categoryCode] = c.name
      names.steel[c.categoryCode] = c.steel
    }
    for (const b of p.brands) names.brand[b.brandCode] = b.name
    if (p.nonSteelScaleBand) names.nsBand[bandKey(p.nonSteelScaleBand)] = p.nonSteelScaleBand.label
  }
  if (!options) return names
  for (const c of options.categories) {
    names.category[c.categoryCode] = c.name
    names.steel[c.categoryCode] = c.steel
  }
  for (const b of options.brands) names.brand[b.brandCode] = b.name
  for (const s of options.steelScaleBands) names.steelBand[s.band] = s.label
  for (const n of options.nonSteelScaleBands) names.nsBand[bandKey(n)] = n.label
  for (const c of options.coverages) names.coverage[c.coverage] = c.label
  return names
}

export const categoryName = (names: Names, code: string): string => names.category[code] ?? code
export const hasSteel = (form: Pick<ProfileForm, 'cats'>, names: Names): boolean => form.cats.some((c) => names.steel[c] === true)
export const hasNonSteel = (form: Pick<ProfileForm, 'cats'>, names: Names): boolean => form.cats.some((c) => names.steel[c] === false)

/** “年销量 50–100 万吨”；没有选是“未申报” */
export const steelText = (names: Names, band: string): string => (band ? `年销量 ${names.steelBand[band] ?? band}` : '未申报')
/** “年销售额 500 万元以下”；没有选是“未申报” */
export const nsText = (names: Names, key: string): string => (key ? `年销售额 ${names.nsBand[key] ?? key}` : '未申报')

/** 所在地写成“江苏 · 苏州市”；regionName 按代码查名称 */
export function locText(loc: readonly string[], regionName: (code: string) => string, sep = ' · '): string {
  return loc.length ? loc.map(regionName).join(sep) : NO_DATA
}

export interface Change {
  /** 项目 */
  k: string
  /** 修改前 */
  a: string
  /** 修改后 */
  b: string
}

const joined = (codes: readonly string[], name: (code: string) => string): string => codes.map(name).join('、') || NO_DATA

/** 画像改了哪几项（照原型的 changes）。大类、品牌只是选的先后不同不算改 */
export function changesOf(pub: ProfileForm, form: ProfileForm, names: Names, regionName: (code: string) => string): Change[] {
  const out: Change[] = []
  const add = (k: string, a: string, b: string, changed = a !== b): void => {
    if (changed) out.push({ k, a, b })
  }
  const cat = (code: string): string => categoryName(names, code)
  const brand = (code: string): string => names.brand[code] ?? code
  const steel = hasSteel(form, names)
  const ns = hasNonSteel(form, names)
  add('所在地', locText(pub.loc, regionName), locText(form.loc, regionName), pub.loc.join() !== form.loc.join())
  add('经营大类', joined(pub.cats, cat), joined(form.cats, cat), !sameSet(pub.cats, form.cats))
  add('主营大类', pub.main ? cat(pub.main) : NO_DATA, form.main ? cat(form.main) : NO_DATA, pub.main !== form.main)
  add('代理品牌', joined(pub.brands, brand), joined(form.brands, brand), !sameSet(pub.brands, form.brands))
  if (steel || pub.steelBand) add('规模档（钢材）', steelText(names, pub.steelBand), steelText(names, steel ? form.steelBand : ''))
  if (ns || pub.nsBand) add('规模档（非钢材）', nsText(names, pub.nsBand), nsText(names, ns ? form.nsBand : ''))
  add('数据覆盖声明', pub.coverage ? (names.coverage[pub.coverage] ?? pub.coverage) : NO_DATA, form.coverage ? (names.coverage[form.coverage] ?? form.coverage) : NO_DATA)
  return out
}

/** 申请上架时逐项列出申报的内容 */
export function rowsOf(form: ProfileForm, names: Names, regionName: (code: string) => string): { k: string; v: string }[] {
  const rows = [
    { k: '所在地', v: locText(form.loc, regionName) },
    { k: '经营大类', v: joined(form.cats, (c) => categoryName(names, c)) },
    { k: '主营大类', v: form.main ? categoryName(names, form.main) : NO_DATA },
    { k: '代理品牌', v: joined(form.brands, (b) => names.brand[b] ?? b) },
  ]
  if (hasSteel(form, names)) rows.push({ k: '规模档（钢材）', v: steelText(names, form.steelBand) })
  if (hasNonSteel(form, names)) rows.push({ k: '规模档（非钢材）', v: nsText(names, form.nsBand) })
  rows.push({ k: '数据覆盖声明', v: form.coverage ? (names.coverage[form.coverage] ?? form.coverage) : NO_DATA })
  return rows
}

/** 还缺哪几项没有填（后端会拒绝的那些：3777、3778、3779、3780） */
export function missingOf(form: ProfileForm, names: Names): string[] {
  const out: string[] = []
  if (form.loc.length < 2 || !form.loc[1]) out.push('所在地（要选到市）')
  if (!form.cats.length) out.push('经营大类（至少一个）')
  else if (!form.main || !form.cats.includes(form.main)) out.push('主营大类')
  if (hasSteel(form, names) && !form.steelBand) out.push('规模档（钢材）')
  if (hasNonSteel(form, names) && !form.nsBand) out.push('规模档（非钢材）')
  if (!form.coverage) out.push('数据覆盖声明')
  return out
}

function bandOfKey(key: string): ListingNonSteelBandInput {
  const [lower, upper] = key.split('-')
  return upper ? { lowerWan: Number(lower), upperWan: Number(upper) } : { lowerWan: Number(lower) }
}

/** 表单换成交给接口的画像。没有申报钢材（非钢材）大类时不带那一项规模档 */
export function inputOf(form: ProfileForm, names: Names): ListingProfileInput {
  const input: ListingProfileInput = {
    cityCode: form.loc[1] ?? '',
    categories: form.cats.map((categoryCode) => ({ categoryCode, main: categoryCode === form.main })),
    coverage: form.coverage as ListingCoverage,
  }
  if (form.brands.length) input.brandCodes = [...form.brands]
  if (hasSteel(form, names) && form.steelBand) input.steelScaleBand = form.steelBand
  if (hasNonSteel(form, names) && form.nsBand) input.nonSteelScaleBand = bandOfKey(form.nsBand)
  return input
}

/** 白名单和已经保存的名单是不是同一批厂家 */
export function sameTargets(white: readonly string[], saved: readonly Pick<ListingTarget, 'buyerId'>[]): boolean {
  return sameSet(white, saved.map((t) => t.buyerId))
}
