/* 审核弹窗里不带画面的部分：把申请详情摆成弹窗要填的内容，判断现在为什么还不能提交，拼出初审、复核的请求。
 * 提交前的这些判断只是为了少发一次注定被拒绝的请求，规则以后端为准（初审通过的条件见 backend/README.md“厂家资格认证”）。 */
import type {
  QualificationApplicationDetail,
  QualificationCategoryDecision,
  QualificationFirstReviewRequest,
  QualificationMaterialVerdict,
  QualificationProduct,
  QualificationRecord,
  QualificationReviewResult,
  QualificationSecondReviewRequest,
} from '@/api/sdp-biz-api'
import { CHECKS, NO_DATA, brandDictionaryText, defaultValidTo, type CheckText } from './text'

/** 弹窗现在是哪一种：初审、复核，还是只能看 */
export type ReviewMode = 'first' | 'second' | 'view'

export interface MaterialRow {
  materialId: string
  title: string
  desc: string
  categoryCode?: string
  seen: boolean
  verdict: QualificationMaterialVerdict | ''
}

export interface CheckRow extends CheckText {
  value: 'y' | 'n' | ''
}

export interface CategoryRow {
  categoryCode: string
  name: string
  steel: boolean
  /** 已经登记着、这次不动的大类（只有资格变更的申请有） */
  keep: boolean
  /** 这个大类的自产证明是哪几种材料 */
  proof: string
  /** 这个大类的自产证明（证明材料里带这个大类的那几份） */
  materialIds: string[]
  options: QualificationProduct[]
  productIds: string[]
  decision: QualificationCategoryDecision | ''
}

export interface BrandRow {
  brandId: string
  name: string
  categoryCodes: string[]
  categoryText: string
  dictionary: string
  clash: boolean
  link: boolean
}

export interface ReviewForm {
  mats: MaterialRow[]
  checks: CheckRow[]
  cats: CategoryRow[]
  brands: BrandRow[]
  affiliates: string[]
  affiliateOptions: string[]
  validTo: string
  result: QualificationReviewResult
  basis: string
}

export function modeOf(detail: Pick<QualificationApplicationDetail, 'application'>, canOperate: boolean): ReviewMode {
  if (!canOperate) return 'view'
  const status = detail.application.status
  return status === 'PENDING_FIRST' ? 'first' : status === 'PENDING_SECOND' ? 'second' : 'view'
}

export const isChange = (detail: Pick<QualificationApplicationDetail, 'application'>): boolean => detail.application.type === 'CHANGE'

/** 把申请详情摆成弹窗要填的内容。已经有的结论（初审给过的）带出来；还没有的留空，等初审的人逐项给 */
export function buildForm(detail: QualificationApplicationDetail, today?: string): ReviewForm {
  const a = detail.application
  const itemOf = (itemId: string) => detail.items.find((i) => i.itemId === itemId)
  const nameOf = (code: string): string => a.categories.find((c) => c.categoryCode === code)?.name ?? detail.options.find((o) => o.categoryCode === code)?.name ?? code
  const reviewed = a.checks.length > 0

  const mats: MaterialRow[] = a.materials.map((m) => {
    const item = itemOf(m.itemId)
    const title = item?.name ?? '证明材料'
    return {
      materialId: m.materialId,
      title: m.categoryCode ? `${title}（${nameOf(m.categoryCode)}）` : title,
      desc: [m.fileName, item?.checkPoint].filter(Boolean).join(' · '),
      ...(m.categoryCode ? { categoryCode: m.categoryCode } : {}),
      seen: !!m.verdict,
      verdict: m.verdict ?? '',
    }
  })

  const checks: CheckRow[] = CHECKS.map((c) => {
    const given = a.checks.find((x) => x.check === c.check)
    return { ...c, value: given ? (given.satisfied ? 'y' : 'n') : '' }
  })

  const optionsOf = (code: string, selected: string[], known: QualificationProduct[]): QualificationProduct[] => {
    const all = detail.options.find((o) => o.categoryCode === code)?.products ?? []
    /* 停用的品名不给选；已经选着的（申报的、核实过的）即使停用了也要显示得出名字 */
    const shown = all.filter((p) => p.enabled || selected.includes(p.productId))
    const missing = known.filter((p) => selected.includes(p.productId) && !shown.some((s) => s.productId === p.productId))
    return [...shown, ...missing]
  }

  const kept: CategoryRow[] = isChange(detail)
    ? detail.qualification.categories.map((c) => ({
        categoryCode: c.categoryCode,
        name: c.name,
        steel: c.steel,
        keep: true,
        proof: '上次认定时已核实',
        materialIds: [],
        options: c.products,
        productIds: c.products.map((p) => p.productId),
        decision: 'REGISTER',
      }))
    : []
  const declared: CategoryRow[] = a.categories.map((c) => {
    const picked = (c.decision ? c.verifiedProducts : c.declaredProducts).map((p) => p.productId)
    const own = a.materials.filter((m) => m.categoryCode === c.categoryCode)
    const proofs = [...new Set(own.map((m) => itemOf(m.itemId)?.name ?? m.fileName))]
    return {
      categoryCode: c.categoryCode,
      name: c.name,
      steel: c.steel,
      keep: false,
      proof: proofs.join('、') || NO_DATA,
      materialIds: own.map((m) => m.materialId),
      options: optionsOf(c.categoryCode, picked, [...c.declaredProducts, ...c.verifiedProducts]),
      productIds: picked,
      decision: c.decision ?? '',
    }
  })

  const brands: BrandRow[] = a.brands.map((b) => ({
    brandId: b.brandId,
    name: b.name,
    categoryCodes: b.categoryCodes,
    categoryText: b.categoryCodes.map(nameOf).join('、') || NO_DATA,
    dictionary: brandDictionaryText(b),
    clash: !!b.clashWith,
    link: b.clashWith ? false : (b.linkDecision ?? true),
  }))

  return {
    mats,
    checks,
    cats: [...kept, ...declared],
    brands,
    affiliates: [...(reviewed ? a.registeredAffiliates : a.affiliates)],
    affiliateOptions: [...new Set([...a.affiliates, ...a.registeredAffiliates])],
    validTo: a.grantedValidTo ?? defaultValidTo(today),
    result: 'PASS',
    basis: '',
  }
}

/** 一个大类的自产证明都看过没有；这个大类没有单独的证明材料时不用看 */
export function categorySeen(form: Pick<ReviewForm, 'mats'>, cat: Pick<CategoryRow, 'keep' | 'materialIds'>): boolean {
  return cat.keep || cat.materialIds.every((id) => form.mats.find((m) => m.materialId === id)?.seen)
}

/** 通过以后登记哪些大类（已登记不变的加上这次选了登记的） */
export const registeredNames = (form: Pick<ReviewForm, 'cats'>): string[] => form.cats.filter((c) => c.decision === 'REGISTER').map((c) => c.name)
/** 这次选了不登记的大类 */
export const droppedNames = (form: Pick<ReviewForm, 'cats'>): string[] => form.cats.filter((c) => c.decision === 'NOT_REGISTER').map((c) => c.name)

/** 现在为什么还不能提交；能提交返回空串。顺序和文字照原型 */
export function blockReason(form: ReviewForm, mode: ReviewMode, change: boolean, today: string): string {
  if (mode === 'view') return ''
  const pass = form.result === 'PASS'
  if (!form.basis.trim()) return pass ? '请填写结论的依据' : '请填写原因'
  if (!pass || mode === 'second') return ''
  if (form.mats.some((m) => !m.seen || !m.verdict)) return '证明材料要逐项查看并给出结论'
  if (form.mats.some((m) => m.verdict === 'UNMATCHED')) return '有材料不符，不能通过'
  if (form.checks.some((c) => !c.value)) return '四项审核内容都要给出结论'
  if (form.checks.some((c) => c.value === 'n')) return '有审核内容不满足，不能通过'
  const declared = form.cats.filter((c) => !c.keep)
  if (declared.some((c) => !c.decision)) return '申报的每个大类都要查看自产证明并选择是否登记'
  const registered = declared.filter((c) => c.decision === 'REGISTER')
  if (!registered.length) return '至少登记一个资格品类'
  if (registered.some((c) => !c.productIds.length)) return '登记的每个大类都要记录自产的品名'
  /* 资格变更只增加大类：品牌、关联企业、有效期都不在这里定 */
  if (change) return ''
  if (form.brands.some((b) => b.clash)) return '有品牌已关联到其他购买主体，须先核实归属'
  const codes = registered.map((c) => c.categoryCode)
  const within = (b: BrandRow): boolean => b.categoryCodes.some((code) => codes.includes(code))
  if (!form.brands.some((b) => b.link && within(b))) return '至少关联一个品牌，且适用大类在登记的资格品类之内'
  const outside = form.brands.find((b) => b.link && !within(b))
  if (outside) return `关联的品牌“${outside.name}”适用的大类都不在登记的资格品类里`
  if (!form.validTo || form.validTo <= today) return '有效期至须晚于今天'
  return ''
}

/** 初审的请求。通过时各项给全；驳回、要求补充时把已经给出的结论一并带上（后端照单记下，不要求齐全） */
export function firstReviewBody(form: ReviewForm, change: boolean): QualificationFirstReviewRequest {
  const pass = form.result === 'PASS'
  const declared = form.cats.filter((c) => !c.keep)
  return {
    result: form.result,
    basis: form.basis.trim(),
    checks: form.checks.filter((c) => c.value).map((c) => ({ check: c.check, satisfied: c.value === 'y' })),
    materials: form.mats.filter((m) => m.verdict).map((m) => ({ materialId: m.materialId, verdict: m.verdict as QualificationMaterialVerdict })),
    categories: declared
      .filter((c) => c.decision)
      .map((c) => ({ categoryCode: c.categoryCode, decision: c.decision as QualificationCategoryDecision, ...(c.decision === 'REGISTER' ? { productIds: [...c.productIds] } : {}) })),
    ...(pass && !change ? { brands: form.brands.map((b) => ({ brandId: b.brandId, link: b.link })), affiliates: form.affiliates.map((n) => n.trim()).filter(Boolean), validTo: form.validTo } : {}),
  }
}

export function secondReviewBody(form: Pick<ReviewForm, 'result' | 'basis'>): QualificationSecondReviewRequest {
  return { result: form.result, basis: form.basis.trim() }
}

export interface Conclusions {
  /** 最近一次初审的记录 */
  first: QualificationRecord | null
  /** 最近一次复核的记录；它之后又初审过的不算 */
  second: QualificationRecord | null
}

/** 从这份资格的审核与变更记录（新的在前）里找出这份申请最近一次初审、复核的结论 */
export function conclusionsOf(detail: Pick<QualificationApplicationDetail, 'application' | 'records'>): Conclusions {
  const mine = detail.records.filter((r) => r.applicationId === detail.application.applicationId && (r.step === 'FIRST_REVIEW' || r.step === 'SECOND_REVIEW' || r.step === 'SUBMIT'))
  /* 重新提交（补充以后）之前的结论是上一轮的，不再显示 */
  const sinceSubmit = mine.findIndex((r) => r.step === 'SUBMIT')
  const round = sinceSubmit === -1 ? mine : mine.slice(0, sinceSubmit)
  const first = round.find((r) => r.step === 'FIRST_REVIEW') ?? null
  const latest = round[0]
  const second = latest?.step === 'SECOND_REVIEW' ? latest : null
  return { first, second }
}
