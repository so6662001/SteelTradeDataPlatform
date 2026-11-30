/* 由契约生成，不要手改。
 * 来源：contracts/openapi/sdp-downstream-api.yaml
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。 */
import { request, type ApiCallOptions } from '@/request'

/**
 * 下游准入申请的状态（PRD 04 的 SM-03）。PENDING 待审核，RETURNED 退回补充，APPROVED 已通过，
 * INTENT 登记意向（经营大类全部不在受理范围内，暂不接入），DEFERRED 暂缓（企业类型还没有纳入）
 */
export type AdmissionStatus = 'PENDING' | 'RETURNED' | 'APPROVED' | 'INTENT' | 'DEFERRED'

/**
 * 企业申报的企业类型（AUTH-14）。TRADER 贸易、经销企业，PROCESSOR 加工企业，END_USER 终端用户。
 * 本版只纳入贸易、经销企业
 */
export type AdmissionBusinessForm = 'TRADER' | 'PROCESSOR' | 'END_USER'

/** 审核结论。APPROVE 通过，RETURN 退回补充，REGISTER_INTENT 登记意向，DEFER 暂缓 */
export type AdmissionConclusion = 'APPROVE' | 'RETURN' | 'REGISTER_INTENT' | 'DEFER'

/**
 * 退回补充时要企业补充的内容。CERTIFICATION 货袋子企业认证，AGREEMENT 签署《数据授权协议》，
 * CATEGORY_NOTE 经营大类的说明，OTHER 其他（写在说明里）
 */
export type AdmissionSupplementItem = 'CERTIFICATION' | 'AGREEMENT' | 'CATEGORY_NOTE' | 'OTHER'

/** 协议的种类。DATA_AUTHORIZATION 数据授权协议 */
export type AdmissionAgreementType = 'DATA_AUTHORIZATION'

/**
 * 入驻引导的步骤（DN-04）。REFERRAL_CONFIRM 确认带动关系（经厂家邀请入驻的才有），CERTIFICATION 企业认证，
 * AGREEMENT 签署《数据授权协议》，UPLOAD_SETTINGS 粒度与价格设置，APP_KEY 创建应用与密钥，SANDBOX 沙箱联调，
 * UPLOAD_RULES 设置上传条件规则，MAPPING 物料与仓库映射，FIRST_UPLOAD 首次上传
 */
export type AdmissionOnboardingStepCode = 'REFERRAL_CONFIRM' | 'CERTIFICATION' | 'AGREEMENT' | 'UPLOAD_SETTINGS' | 'APP_KEY' | 'SANDBOX' | 'UPLOAD_RULES' | 'MAPPING' | 'FIRST_UPLOAD'

/** 一个入驻步骤的状态。TODO 未开始，DOING 进行中，DONE 已完成 */
export type AdmissionOnboardingStepStatus = 'TODO' | 'DOING' | 'DONE'

/** 申请里申报的一个经营大类，加上它现在在不在受理范围内 */
export interface AdmissionCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称；品类里已经没有这个编码时就是编码本身 */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 现在在不在受理范围内（MD-16） */
  accepted: boolean
  /** 是不是主营大类 */
  main: boolean
}

/** 一条协议签署记录（在线确认） */
export interface AdmissionAgreementSigning {
  signingId: string
  agreementType: AdmissionAgreementType
  /** 确认的是哪个版本 */
  agreementVersion: string
  /** 确认人的姓名 */
  signerName: string
  /** 确认的时间，服务端记的 */
  signedAt: string
  /** 确认的是不是现行版本 */
  current: boolean
}

export interface AdmissionOnboardingStep {
  stepCode: AdmissionOnboardingStepCode
  /** 步骤的名称。只经营非钢材的企业“粒度与价格设置”一步显示为“粒度设置” */
  title: string
  status: AdmissionOnboardingStepStatus
  /** 是不是技术步骤（可以交给接口对接员办） */
  technical: boolean
  startedAt?: string
  completedAt?: string
}

export interface AdmissionCategoryOption {
  categoryCode: string
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 现在在不在受理范围内 */
  accepted: boolean
}

export interface AdmissionCategoryOptionList {
  items: AdmissionCategoryOption[]
}

/** 本企业的准入申请 */
export interface AdmissionApplication {
  applicationId: string
  status: AdmissionStatus
  businessForm: AdmissionBusinessForm
  /** 是不是只经营非钢材（申报的大类里没有钢材） */
  nonSteelOnly: boolean
  /** 最近一次提交申报的经营大类，主营的在最前 */
  categories: AdmissionCategory[]
  /** 所在地的行政区划代码 */
  regionCode?: string
  /** 规模档（钢材，按年销量）的档位编码 */
  steelScaleTier?: string
  /** 规模档（非钢材，按年销售额）的档位编码 */
  nonSteelScaleTier?: string
  /** 最近一次提交的时间 */
  submittedAt: string
  /** 一共提交了几次 */
  submitCount: number
  conclusion?: AdmissionConclusion
  /** 最近一次退回补充时要补充的内容 */
  supplementItems?: AdmissionSupplementItem[]
  /** 最近一次审核写的说明 */
  reviewNote?: string
  reviewedAt?: string
}

export interface AdmissionMine {
  /** 有没有提交过申请 */
  submitted: boolean
  /** 按现在的状态能不能提交（还没有提交过、退回补充、登记意向时是 true） */
  canSubmit: boolean
  application?: AdmissionApplication
}

export interface AdmissionDeclaredCategory {
  /** 大类编码：大写字母、数字、下划线 */
  categoryCode: string
  /** 是不是主营大类；一次申报里正好一个是 true */
  main: boolean
}

export interface AdmissionSubmitRequest {
  /** 申报的经营大类，1 到 50 个，不能重复 */
  categories: AdmissionDeclaredCategory[]
  businessForm: AdmissionBusinessForm
  /** 所在地的行政区划代码（数字） */
  regionCode?: string
  /** 规模档（钢材）的档位编码；申报的大类里有钢材才能填 */
  steelScaleTier?: string
  /** 规模档（非钢材）的档位编码；申报的大类里有非钢材才能填 */
  nonSteelScaleTier?: string
}

/** 一种协议现行的版本和本企业的确认情况 */
export interface AdmissionAgreement {
  agreementType: AdmissionAgreementType
  /** 现行版本的版本号 */
  version: string
  title: string
  /** 协议正文的地址 */
  contentUrl?: string
  /** 这个版本从什么时候起生效 */
  effectiveAt: string
  /** 本企业有没有确认过现行版本 */
  confirmed: boolean
  signing?: AdmissionAgreementSigning
}

export interface AdmissionAgreementConfirmRequest {
  agreementType: AdmissionAgreementType
  /** 读到的版本号，必须是现行版本 */
  version: string
  /** 已阅读并同意。必须由人主动勾选后传 true；页面不能默认勾选 */
  acknowledged: boolean
}

/** 本企业的入驻进度 */
export interface AdmissionOnboarding {
  admissionStatus?: AdmissionStatus
  /** 是不是只经营非钢材；还没有提交过申请时是 false */
  nonSteelOnly: boolean
  /** 已完成几步 */
  doneCount: number
  /** 一共几步 */
  totalCount: number
  /** 按引导的先后排 */
  steps: AdmissionOnboardingStep[]
}

/**
 * 上架状态（PRD 04 的 SM-05）。NOT_LISTED 未上架（还没有选上架方式，或者选了“不上架”），PENDING 待审核，
 * LISTED 已上架，DELISTED 已下架（企业改为不上架、退出，或运营下架）
 */
export type ListingStatus = 'NOT_LISTED' | 'PENDING' | 'LISTED' | 'DELISTED'

/**
 * 上架方式（DN-02）。REAL_NAME 实名，ANONYMOUS 匿名带编号，DESIGNATED 只对指定厂家可见，NONE 不上架。
 * “对指定厂家不可见”是二期的，本版没有
 */
export type ListingMode = 'REAL_NAME' | 'ANONYMOUS' | 'DESIGNATED' | 'NONE'

/**
 * 规模档（钢材），按年销售吨位分五档：BELOW_5 5 万吨以下，FROM_5_TO_20 5–20 万吨，FROM_20_TO_50 20–50 万吨，
 * FROM_50_TO_100 50–100 万吨，ABOVE_100 100 万吨以上。各档含下界、不含上界
 */
export type ListingSteelScaleBand = 'BELOW_5' | 'FROM_5_TO_20' | 'FROM_20_TO_50' | 'FROM_50_TO_100' | 'ABOVE_100'

/**
 * 数据覆盖声明（DN-03）。FULL 全量上传，MAIN_CATEGORY 部分上传：仅主营大类，DESIGNATED_WAREHOUSE 部分上传：指定仓库，
 * DESIGNATED_BRAND 部分上传：指定品牌，MAIN_CATEGORY_AND_WAREHOUSE 部分上传：仅主营大类、指定仓库，
 * MAIN_CATEGORY_AND_BRAND 部分上传：仅主营大类、指定品牌
 */
export type ListingCoverage = 'FULL' | 'MAIN_CATEGORY' | 'DESIGNATED_WAREHOUSE' | 'DESIGNATED_BRAND' | 'MAIN_CATEGORY_AND_WAREHOUSE' | 'MAIN_CATEGORY_AND_BRAND'

/** 一版画像的状态。PENDING 随上架申请等待审核，EFFECTIVE 现行，SUPERSEDED 已被后一版取代，REJECTED 审核没有通过 */
export type ListingProfileState = 'PENDING' | 'EFFECTIVE' | 'SUPERSEDED' | 'REJECTED'

/** 为什么下架。ENTERPRISE 企业自己改为不上架，OPERATOR 运营下架，EXIT 企业退出板块 */
export type ListingDelistReason = 'ENTERPRISE' | 'OPERATOR' | 'EXIT'

/** 变更记录的类型。STATUS 上架状态（申请、审核、下架），MODE 上架方式，PROFILE 企业画像 */
export type ListingChangeType = 'STATUS' | 'MODE' | 'PROFILE'

/** 谁做的。ENTERPRISE 企业自己，OPERATOR 平台运营，SYSTEM 系统（企业退出板块时自动下架） */
export type ListingActorType = 'ENTERPRISE' | 'OPERATOR' | 'SYSTEM'

/** 画像里申报的一个经营大类 */
export interface ListingCategory {
  categoryCode: string
  name: string
  /** 是不是钢材大类 */
  steel: boolean
  /** 是不是主营大类；一版画像里正好一个 */
  main: boolean
}

/** 已经从申报里去掉、但还没有到失效时间的经营大类（DN-129：去掉的自下一个数据池调整周期起生效） */
export interface ListingRetiringCategory {
  categoryCode: string
  name: string
  /** 到这个时间为止仍然算申报了 */
  effectiveTo: string
}

/**
 * 规模档（非钢材）的一档，按年销售额，单位万元，含下界、不含上界。分界值由运营在后台调整（须复核），
 * 所以一档用上下界表示，不用固定的编码
 */
export interface ListingNonSteelBand {
  /** 下界（万元），最低一档是 0 */
  lowerWan: number
  /** 上界（万元）；最高一档没有上界，不返回 */
  upperWan?: number
  /** 给人看的写法，例如“500–2000 万元” */
  label: string
  /**
   * 是不是现行分界值下的一档。画像里申报的档在分界值调整以后可能不再是现行的一档：
   * 整个落在现行某一档里的按那一档返回（current 为 true）；落不进去的原样返回，current 为 false，企业须重新选择
   */
  current: boolean
}

/** 所在地，到市（PV-71：名录里披露到市） */
export interface ListingRegion {
  provinceCode: string
  provinceName: string
  cityCode: string
  cityName: string
  /** 所在的大区，例如“华东”；匿名编号的开头用它 */
  area: string
}

/** 代理品牌。不在名录卡片上展示，只用于厂家按代理品牌筛选名录 */
export interface ListingBrand {
  brandCode: string
  name: string
}

/** 一版企业画像（DN-03）。每确认一次产生一版 */
export interface ListingProfile {
  /** 版本号，从 1 起 */
  version: number
  state: ListingProfileState
  region: ListingRegion
  /** 申报的经营大类，主营的排在最前面 */
  categories: ListingCategory[]
  brands: ListingBrand[]
  steelScaleBand?: ListingSteelScaleBand
  nonSteelScaleBand?: ListingNonSteelBand
  coverage: ListingCoverage
  /** 是否提供价格数据。跟着价格上传开关走，不由企业在画像里填；开关的来源还没有接上、或者企业只经营非钢材时不返回 */
  providesPrice?: boolean
  /** 企业确认这一版的时间 */
  confirmedAt: string
}

/** “只对指定厂家可见”名单里的一家 */
export interface ListingTarget {
  /** 购买主体的标识（一个集团是一个购买主体） */
  buyerId: string
  name: string
}

/** 上架方式、企业画像、上架状态的一条变更记录 */
export interface ListingChange {
  changeId: string
  changeType: ListingChangeType
  /** 变更的内容，例如“上架方式：实名 → 匿名带编号” */
  summary: string
  occurredAt: string
  /** 对厂家什么时候生效；等审核的（还没有生效时间）不返回 */
  effectiveAt?: string
  actorType: ListingActorType
  /** 操作人的姓名；系统做的不返回。给企业看的记录里运营人员不显示姓名 */
  actorName?: string
}

export interface ListingChangePage {
  /** 新的在前 */
  items: ListingChange[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

/** 本企业的上架情况 */
export interface ListingMine {
  status: ListingStatus
  /** 现在的上架方式；没有上架时是 NONE */
  mode: ListingMode
  /** 待审核时申请的上架方式 */
  requestedMode?: ListingMode
  /** 现在能不能申请上架（未上架或已下架，而且准入已经通过） */
  canApply: boolean
  /** 现在能不能变更上架方式、修改画像（已上架） */
  canChange: boolean
  /**
   * 匿名编号打码以后的样子，例如“华东·建材·*****”：开头是大区和主营大类的简称，后面的序号每家厂家看到的不一样，这里不给。
   * 已上架才有
   */
  anonymousCode?: string
  /** “只对指定厂家可见”的名单；别的上架方式是空的 */
  targets: ListingTarget[]
  /** 现行的画像；还没有通过过审核的没有 */
  profile?: ListingProfile
  /** 随上架申请等待审核的画像；只在待审核时有 */
  pendingProfile?: ListingProfile
  retiringCategories: ListingRetiringCategory[]
  /** 最近一次申请上架的时间 */
  appliedAt?: string
  /** 最近一次审核的时间 */
  reviewedAt?: string
  /** 最近一次审核的意见（不通过时是原因） */
  reviewNote?: string
  /** 最近一次上架（审核通过）的时间 */
  listedAt?: string
  delistedAt?: string
  delistReason?: ListingDelistReason
  /** 运营下架时写的原因 */
  delistNote?: string
}

export interface ListingCategoryOption {
  categoryCode: string
  name: string
  steel: boolean
}

export interface ListingSteelScaleBandOption {
  band: ListingSteelScaleBand
  /** 给人看的写法，例如“5–20 万吨” */
  label: string
}

export interface ListingCoverageOption {
  coverage: ListingCoverage
  label: string
}

export interface ListingOptions {
  /** 可以申报的经营大类：启用且在受理范围内的 */
  categories: ListingCategoryOption[]
  /** 规模档（钢材），申报了钢材大类才填 */
  steelScaleBands: ListingSteelScaleBandOption[]
  /** 规模档（非钢材）现行的各档，从低到高；申报了非钢材大类才填 */
  nonSteelScaleBands: ListingNonSteelBand[]
  coverages: ListingCoverageOption[]
  /** 可以选的代理品牌；品牌字典还没有接上时是空的 */
  brands: ListingBrand[]
  /** “只对指定厂家可见”的名单最多几家 */
  maxTargets: number
}

export interface ListingRegionOption {
  regionCode: string
  name: string
  /** 所在的大区；只有省级返回 */
  area?: string
}

export interface ListingRegionOptionList {
  /** 按代码升序 */
  items: ListingRegionOption[]
}

export interface ListingTargetOption {
  buyerId: string
  name: string
  /** 这家厂家的资格大类和本企业的经营大类有没有重合；来源没有接上时不返回 */
  categoryOverlap?: boolean
}

export interface ListingTargetOptionPage {
  items: ListingTargetOption[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

export interface ListingDeclaredCategory {
  categoryCode: string
  main: boolean
}

/** 选的规模档（非钢材）：上下界要和现行的某一档一模一样 */
export interface ListingNonSteelBandInput {
  lowerWan: number
  /** 最高一档不传 */
  upperWan?: number
}

/** 企业填的画像。“是否提供价格数据”不在这里填，跟着价格上传开关走 */
export interface ListingProfileInput {
  /** 所在地，地级的行政区划代码 */
  cityCode: string
  /** 经营大类，至少一个，正好一个主营；只能选启用且在受理范围内的 */
  categories: ListingDeclaredCategory[]
  /** 代理品牌，可以不选 */
  brandCodes?: string[]
  /** 申报了钢材大类必填，没有申报钢材大类不能填 */
  steelScaleBand?: ListingSteelScaleBand
  /** 申报了非钢材大类必填，没有申报非钢材大类不能填 */
  nonSteelScaleBand?: ListingNonSteelBandInput
  coverage: ListingCoverage
}

export interface ListingApplyRequest {
  /** 申请的上架方式，不能是 NONE */
  mode: ListingMode
  /** “只对指定厂家可见”的名单，这种方式必填、至少一家；别的方式不能给 */
  targetBuyerIds?: string[]
  profile: ListingProfileInput
  /** 勾选了“我已了解以上影响”，须为 true */
  acknowledged: boolean
  /** 勾选了“我确认以上信息真实、与实际上传范围一致”，须为 true */
  confirmed: boolean
}

export interface ListingModeRequest {
  mode: ListingMode
  /** “只对指定厂家可见”的名单，这种方式必填、至少一家；别的方式不能给 */
  targetBuyerIds?: string[]
  /** 勾选了“我已了解以上影响”，须为 true */
  acknowledged: boolean
}

export interface ListingProfileRequest {
  profile: ListingProfileInput
  /** 勾选了“我确认以上信息真实、与实际上传范围一致”，须为 true */
  confirmed: boolean
}

/**
 * 下游经销端 · 准入申请可以申报的经营大类。GET /api/downstream/admission/category-options
 *
 * 申报经营大类时的可选项（DN-129）：平台启用的大类，每个标出是不是钢材、现在在不在受理范围内。
 * 不在受理范围内的也可以申报；申报的大类全部不在受理范围内的，审核时登记意向，暂不接入（AUTH-14）。
 * 要“上架方式、企业画像、经营大类”的查看权限。
 */
export function listDownstreamAdmissionCategoryOptions(options?: ApiCallOptions): Promise<AdmissionCategoryOptionList> {
  return request<AdmissionCategoryOptionList>('/downstream/admission/category-options', { ...options, method: 'GET', operationId: 'listDownstreamAdmissionCategoryOptions' })
}

/**
 * 下游经销端 · 本企业的准入申请。GET /api/downstream/admission
 *
 * 本企业的准入申请（SM-03）现在的样子：有没有提交过、状态、最近一次申报的内容、最近一次审核的结论和要补充的内容。
 * 要“上架方式、企业画像、经营大类”的查看权限（企业管理员、数据管理员）。
 */
export function getDownstreamAdmission(options?: ApiCallOptions): Promise<AdmissionMine> {
  return request<AdmissionMine>('/downstream/admission', { ...options, method: 'GET', operationId: 'getDownstreamAdmission' })
}

/**
 * 下游经销端 · 提交准入申请。POST /api/downstream/admission/submit
 *
 * 提交或者重新提交本企业的准入申请，提交以后是“待审核”（SM-03）。只有企业管理员能提交。
 * 能提交的时候：还没有提交过；被退回补充；登记了意向而且申报的经营大类里已经有在受理范围内的。
 * 待审核、已通过、暂缓的不能提交。经营大类至少申报一个，并标出正好一个主营（DN-129）。
 * 企业名称取自货袋子的企业认证，不用填；认证还没有通过也能提交，但通过审核前须完成认证并确认《数据授权协议》。
 */
export function submitDownstreamAdmission(body: AdmissionSubmitRequest, options?: ApiCallOptions): Promise<AdmissionMine> {
  return request<AdmissionMine>('/downstream/admission/submit', { ...options, method: 'POST', operationId: 'submitDownstreamAdmission', body })
}

/** getDownstreamAgreement 的参数 */
export interface GetDownstreamAgreementParams {
  /** 哪一种协议 */
  agreementType: AdmissionAgreementType
}

/**
 * 下游经销端 · 现行的协议和本企业的确认情况。GET /api/downstream/agreements/current
 *
 * 某一种协议现行的版本，以及本企业有没有确认过这个版本。协议更新以后 confirmed 变回 false，须重新确认。
 * 要“签署《数据授权协议》”的查看权限（企业管理员）。
 */
export function getDownstreamAgreement(params: GetDownstreamAgreementParams, options?: ApiCallOptions): Promise<AdmissionAgreement> {
  return request<AdmissionAgreement>('/downstream/agreements/current', { ...options, method: 'GET', operationId: 'getDownstreamAgreement', query: { agreementType: params.agreementType } })
}

/**
 * 下游经销端 · 在线确认协议。POST /api/downstream/agreements/confirm
 *
 * 企业管理员本人在线确认协议（DN-01；一期用在线勾选确认代替电子签约）。请求里带上读到的版本号和“已阅读并同意”，
 * 版本号必须是现行版本；确认人和确认时间由服务端按登录态和服务器时间记，不取请求里的任何时间。
 * 同一个版本重复确认返回第一次的记录。确认留审计。
 */
export function confirmDownstreamAgreement(body: AdmissionAgreementConfirmRequest, options?: ApiCallOptions): Promise<AdmissionAgreement> {
  return request<AdmissionAgreement>('/downstream/agreements/confirm', { ...options, method: 'POST', operationId: 'confirmDownstreamAgreement', body })
}

/**
 * 下游经销端 · 本企业的入驻进度。GET /api/downstream/onboarding
 *
 * 工作台入驻引导的分步清单（DN-04）：每一步的状态和完成了几步。只经营非钢材的企业用同一份清单，
 * “粒度与价格设置”一步显示为“粒度设置”（DN-130）；经厂家邀请入驻的开头多一步“确认带动关系”。
 * 要“工作台”的查看权限，四种角色都能看；不含任何业务数值。
 */
export function getDownstreamOnboarding(options?: ApiCallOptions): Promise<AdmissionOnboarding> {
  return request<AdmissionOnboarding>('/downstream/onboarding', { ...options, method: 'GET', operationId: 'getDownstreamOnboarding' })
}

/**
 * 下游经销端 · 本企业的上架状态、上架方式和画像。GET /api/downstream/listing
 *
 * 本企业在名录里的上架情况（SM-05）：上架状态、上架方式、“只对指定厂家可见”的名单、现行的画像和等待审核的画像、
 * 已经去掉但还没有到失效时间的经营大类、最近一次审核和下架的情况。还没有选过上架方式的企业是“未上架”。
 * 匿名编号按生产厂家分别生成（PV-73），每家厂家看到的不一样，这里只返回打码以后的样子，不返回任何一个完整的编号。
 * 要“上架方式、企业画像、经营大类”的查看权限。
 */
export function getDownstreamListing(options?: ApiCallOptions): Promise<ListingMine> {
  return request<ListingMine>('/downstream/listing', { ...options, method: 'GET', operationId: 'getDownstreamListing' })
}

/**
 * 下游经销端 · 填写画像时的可选项。GET /api/downstream/listing/options
 *
 * 填写画像时的可选项：可以申报的经营大类（只有启用且在受理范围内的）、规模档（钢材）五档、规模档（非钢材）现行的各档、
 * 数据覆盖声明的选项、代理品牌、“只对指定厂家可见”名单最多几家。所在地的省、市另取。
 */
export function getDownstreamListingOptions(options?: ApiCallOptions): Promise<ListingOptions> {
  return request<ListingOptions>('/downstream/listing/options', { ...options, method: 'GET', operationId: 'getDownstreamListingOptions' })
}

/** listDownstreamListingRegions 的参数 */
export interface ListDownstreamListingRegionsParams {
  /** 省级的行政区划代码；不传是取全部省级 */
  provinceCode?: string
}

/**
 * 下游经销端 · 所在地的省、市。GET /api/downstream/listing/regions
 *
 * 所在地的选项：不带省的代码时返回全部省级，带了返回这个省下面的地级。只返回启用的。
 */
export function listDownstreamListingRegions(params: ListDownstreamListingRegionsParams = {}, options?: ApiCallOptions): Promise<ListingRegionOptionList> {
  return request<ListingRegionOptionList>('/downstream/listing/regions', { ...options, method: 'GET', operationId: 'listDownstreamListingRegions', query: { provinceCode: params.provinceCode } })
}

/** listDownstreamListingTargetOptions 的参数 */
export interface ListDownstreamListingTargetOptionsParams {
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 下游经销端 · “只对指定厂家可见”可以选的厂家。GET /api/downstream/listing/target-options
 *
 * 可以放进“只对指定厂家可见”名单的生产厂家（一个集团是一家）。只有名称和标识，不含厂家的任何经营数据。
 * categoryOverlap 是这家厂家的资格大类和本企业的经营大类有没有重合；没有重合的，即使放进名单它也看不到本企业。
 * 重合情况的来源还没有接上时不返回这个字段。只要 nextCursor 有值就还有下一页。
 */
export function listDownstreamListingTargetOptions(params: ListDownstreamListingTargetOptionsParams = {}, options?: ApiCallOptions): Promise<ListingTargetOptionPage> {
  return request<ListingTargetOptionPage>('/downstream/listing/target-options', { ...options, method: 'GET', operationId: 'listDownstreamListingTargetOptions', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 下游经销端 · 申请上架。POST /api/downstream/listing/apply
 *
 * 选择上架方式并确认画像，提交以后是“待审核”（SM-05 的“未上架 → 待审核”“已下架 → 待审核”）。只有企业管理员能做。
 * 上架方式是实名、匿名、只对指定厂家可见三者之一；选“只对指定厂家可见”要给名单。画像须勾选确认。
 * 准入通过以后才能申请；待审核期间不能再改、不能撤回，等运营审核。
 */
export function applyDownstreamListing(body: ListingApplyRequest, options?: ApiCallOptions): Promise<ListingMine> {
  return request<ListingMine>('/downstream/listing/apply', { ...options, method: 'POST', operationId: 'applyDownstreamListing', body })
}

/**
 * 下游经销端 · 变更上架方式。POST /api/downstream/listing/mode
 *
 * 已上架的企业变更上架方式或者“只对指定厂家可见”的名单，确认以后立即生效（SM-05 的“已上架 → 已上架”）；
 * 改为“不上架”就是下架（“已上架 → 已下架”）。须勾选“我已了解以上影响”。只有企业管理员能做。
 * 未上架、已下架的企业只能选“不上架”（只记下选择，状态不变）；要上架走“申请上架”。待审核期间不能改。
 * 匿名改实名、实名改匿名，各厂家那里的匿名编号都不变（PV-73）。
 */
export function changeDownstreamListingMode(body: ListingModeRequest, options?: ApiCallOptions): Promise<ListingMine> {
  return request<ListingMine>('/downstream/listing/mode', { ...options, method: 'POST', operationId: 'changeDownstreamListingMode', body })
}

/**
 * 下游经销端 · 修改并重新确认画像。POST /api/downstream/listing/profile
 *
 * 已上架的企业修改画像并重新确认，确认以后产生新的一版并立即生效（SM-05 的“已上架 → 已上架”，DN-03）。
 * 经营大类的变化（DN-129）：增加的大类确认后即在名录生效；去掉的大类自下一个数据池调整周期起才失效，在那之前仍算申报了。
 * 须勾选“我确认以上信息真实、与实际上传范围一致”。只有企业管理员能做。没有上架的企业改画像走“申请上架”。
 */
export function confirmDownstreamListingProfile(body: ListingProfileRequest, options?: ApiCallOptions): Promise<ListingMine> {
  return request<ListingMine>('/downstream/listing/profile', { ...options, method: 'POST', operationId: 'confirmDownstreamListingProfile', body })
}

/** listDownstreamListingChanges 的参数 */
export interface ListDownstreamListingChangesParams {
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 下游经销端 · 上架方式与画像的变更记录。GET /api/downstream/listing/changes
 *
 * 本企业上架方式、画像、上架状态的变更记录，新的在前。只要 nextCursor 有值就还有下一页。
 */
export function listDownstreamListingChanges(params: ListDownstreamListingChangesParams = {}, options?: ApiCallOptions): Promise<ListingChangePage> {
  return request<ListingChangePage>('/downstream/listing/changes', { ...options, method: 'GET', operationId: 'listDownstreamListingChanges', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  listDownstreamAdmissionCategoryOptions: { params: undefined; body: undefined; data: AdmissionCategoryOptionList }
  getDownstreamAdmission: { params: undefined; body: undefined; data: AdmissionMine }
  submitDownstreamAdmission: { params: undefined; body: AdmissionSubmitRequest; data: AdmissionMine }
  getDownstreamAgreement: { params: GetDownstreamAgreementParams; body: undefined; data: AdmissionAgreement }
  confirmDownstreamAgreement: { params: undefined; body: AdmissionAgreementConfirmRequest; data: AdmissionAgreement }
  getDownstreamOnboarding: { params: undefined; body: undefined; data: AdmissionOnboarding }
  getDownstreamListing: { params: undefined; body: undefined; data: ListingMine }
  getDownstreamListingOptions: { params: undefined; body: undefined; data: ListingOptions }
  listDownstreamListingRegions: { params: ListDownstreamListingRegionsParams; body: undefined; data: ListingRegionOptionList }
  listDownstreamListingTargetOptions: { params: ListDownstreamListingTargetOptionsParams; body: undefined; data: ListingTargetOptionPage }
  applyDownstreamListing: { params: undefined; body: ListingApplyRequest; data: ListingMine }
  changeDownstreamListingMode: { params: undefined; body: ListingModeRequest; data: ListingMine }
  confirmDownstreamListingProfile: { params: undefined; body: ListingProfileRequest; data: ListingMine }
  listDownstreamListingChanges: { params: ListDownstreamListingChangesParams; body: undefined; data: ListingChangePage }
}
