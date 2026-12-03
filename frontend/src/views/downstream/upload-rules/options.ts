/* PG-D04 上传条件规则：添加条件时几个维度的可选项从哪来。
 *
 * 上传条件规则自己的接口只给了取值固定的两个维度（客户类型、计量类型）的可选项。别的维度用下游经销端已有的接口：
 *   - 大类、品牌：填企业画像时的可选项（getDownstreamListingOptions），大类编码、品牌编码和后端核对规则时用的是同一套；
 *   - 仓库所在地、流向地：企业画像“所在地”的省、市（listDownstreamListingRegions）；
 *   - “仅指定品牌”模板默认的品牌：本企业画像里的代理品牌（getDownstreamListing）。
 * 这三个接口要“上架方式、企业画像、经营大类”的查看权限，能改规则的两个角色（企业管理员、数据管理员）都有。
 * 取不到（没有权限、出错）时不提示、不拦：对应的维度改成自己填编码。
 * 品名、材质、仓库没有可选项的来源（品名、材质见 OQ-337），一律自己填编码，平台照存。 */
import { getDownstreamListing, getDownstreamListingOptions, listDownstreamListingRegions } from '@/api/sdp-downstream-api'

export interface ValueOption {
  value: string
  label: string
}

export interface RuleOptions {
  /** 大类；null 是没有取到 */
  categories: ValueOption[] | null
  /** 品牌；null 是没有取到 */
  brands: ValueOption[] | null
  /** 本企业画像里的代理品牌；null 是没有取到，空数组是画像里没有填 */
  profileBrands: ValueOption[] | null
}

export const NO_OPTIONS: RuleOptions = { categories: null, brands: null, profileBrands: null }

export async function loadRuleOptions(): Promise<RuleOptions> {
  const [options, mine] = await Promise.allSettled([getDownstreamListingOptions({ silent: true }), getDownstreamListing({ silent: true })])
  return {
    categories: options.status === 'fulfilled' ? options.value.categories.map((c) => ({ value: c.categoryCode, label: c.name })) : null,
    brands: options.status === 'fulfilled' ? options.value.brands.map((b) => ({ value: b.brandCode, label: b.name })) : null,
    profileBrands: mine.status === 'fulfilled' ? (mine.value.profile?.brands ?? []).map((b) => ({ value: b.brandCode, label: b.name })) : null,
  }
}

/** 全部省级；取不到返回 null */
export async function loadProvinces(): Promise<ValueOption[] | null> {
  try {
    return (await listDownstreamListingRegions({}, { silent: true })).items.map((r) => ({ value: r.regionCode, label: r.name }))
  } catch {
    return null
  }
}

/** 一个省和它下面的市。省自己排在最前（选了省，下面的市都算）；市的名称带上省，和后端存下来的写法一样 */
export async function loadRegionsOf(province: ValueOption): Promise<ValueOption[] | null> {
  try {
    const cities = (await listDownstreamListingRegions({ provinceCode: province.value }, { silent: true })).items
    return [province, ...cities.map((r) => ({ value: r.regionCode, label: `${province.label} · ${r.name}` }))]
  } catch {
    return null
  }
}
