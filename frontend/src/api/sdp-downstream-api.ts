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
 * 下游钢贸端 · 准入申请可以申报的经营大类。GET /api/downstream/admission/category-options
 *
 * 申报经营大类时的可选项（DN-129）：平台启用的大类，每个标出是不是钢材、现在在不在受理范围内。
 * 不在受理范围内的也可以申报；申报的大类全部不在受理范围内的，审核时登记意向，暂不接入（AUTH-14）。
 * 要“上架方式、企业画像、经营大类”的查看权限。
 */
export function listDownstreamAdmissionCategoryOptions(options?: ApiCallOptions): Promise<AdmissionCategoryOptionList> {
  return request<AdmissionCategoryOptionList>('/downstream/admission/category-options', { ...options, method: 'GET', operationId: 'listDownstreamAdmissionCategoryOptions' })
}

/**
 * 下游钢贸端 · 本企业的准入申请。GET /api/downstream/admission
 *
 * 本企业的准入申请（SM-03）现在的样子：有没有提交过、状态、最近一次申报的内容、最近一次审核的结论和要补充的内容。
 * 要“上架方式、企业画像、经营大类”的查看权限（企业管理员、数据管理员）。
 */
export function getDownstreamAdmission(options?: ApiCallOptions): Promise<AdmissionMine> {
  return request<AdmissionMine>('/downstream/admission', { ...options, method: 'GET', operationId: 'getDownstreamAdmission' })
}

/**
 * 下游钢贸端 · 提交准入申请。POST /api/downstream/admission/submit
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
 * 下游钢贸端 · 现行的协议和本企业的确认情况。GET /api/downstream/agreements/current
 *
 * 某一种协议现行的版本，以及本企业有没有确认过这个版本。协议更新以后 confirmed 变回 false，须重新确认。
 * 要“签署《数据授权协议》”的查看权限（企业管理员）。
 */
export function getDownstreamAgreement(params: GetDownstreamAgreementParams, options?: ApiCallOptions): Promise<AdmissionAgreement> {
  return request<AdmissionAgreement>('/downstream/agreements/current', { ...options, method: 'GET', operationId: 'getDownstreamAgreement', query: { agreementType: params.agreementType } })
}

/**
 * 下游钢贸端 · 在线确认协议。POST /api/downstream/agreements/confirm
 *
 * 企业管理员本人在线确认协议（DN-01；一期用在线勾选确认代替电子签约）。请求里带上读到的版本号和“已阅读并同意”，
 * 版本号必须是现行版本；确认人和确认时间由服务端按登录态和服务器时间记，不取请求里的任何时间。
 * 同一个版本重复确认返回第一次的记录。确认留审计。
 */
export function confirmDownstreamAgreement(body: AdmissionAgreementConfirmRequest, options?: ApiCallOptions): Promise<AdmissionAgreement> {
  return request<AdmissionAgreement>('/downstream/agreements/confirm', { ...options, method: 'POST', operationId: 'confirmDownstreamAgreement', body })
}

/**
 * 下游钢贸端 · 本企业的入驻进度。GET /api/downstream/onboarding
 *
 * 工作台入驻引导的分步清单（DN-04）：每一步的状态和完成了几步。只经营非钢材的企业用同一份清单，
 * “粒度与价格设置”一步显示为“粒度设置”（DN-130）；经厂家邀请入驻的开头多一步“确认带动关系”。
 * 要“工作台”的查看权限，四种角色都能看；不含任何业务数值。
 */
export function getDownstreamOnboarding(options?: ApiCallOptions): Promise<AdmissionOnboarding> {
  return request<AdmissionOnboarding>('/downstream/onboarding', { ...options, method: 'GET', operationId: 'getDownstreamOnboarding' })
}

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  listDownstreamAdmissionCategoryOptions: { params: undefined; body: undefined; data: AdmissionCategoryOptionList }
  getDownstreamAdmission: { params: undefined; body: undefined; data: AdmissionMine }
  submitDownstreamAdmission: { params: undefined; body: AdmissionSubmitRequest; data: AdmissionMine }
  getDownstreamAgreement: { params: GetDownstreamAgreementParams; body: undefined; data: AdmissionAgreement }
  confirmDownstreamAgreement: { params: undefined; body: AdmissionAgreementConfirmRequest; data: AdmissionAgreement }
  getDownstreamOnboarding: { params: undefined; body: undefined; data: AdmissionOnboarding }
}
