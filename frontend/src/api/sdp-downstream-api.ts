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

/** 环境。PROD 正式环境，SANDBOX 沙箱环境。两个环境的应用和密钥互不通用 */
export type AccessEnv = 'PROD' | 'SANDBOX'

/** 应用的状态（PRD 04 的 SM-06）。ENABLED 启用，ROTATING 轮换中（新旧密钥在并行期内都有效），DISABLED 已停用（密钥失效，接口拒绝） */
export type AccessAppStatus = 'ENABLED' | 'ROTATING' | 'DISABLED'

/** 谁停用的。ENTERPRISE 企业自己，OPERATOR 平台运营。谁停用的由谁重新启用 */
export type AccessDisabledBy = 'ENTERPRISE' | 'OPERATOR'

/** 一个应用，和它现行的那把密钥能给人看的部分。没有完整的密钥 */
export interface AccessApp {
  /** 应用的标识，操作应用的接口用它 */
  appId: string
  env: AccessEnv
  /** 应用名称 */
  name: string
  /** 来源系统编码，例如 SRC-HQ */
  sourceSystem: string
  /** 来源系统的名称，例如“总部 ERP” */
  sourceSystemName: string
  /** 应用标识（AppKey），ERP 调用接口时放在 X-App-Key 里 */
  appKey: string
  status: AccessAppStatus
  /** 已停用时有 */
  disabledBy?: AccessDisabledBy
  /** 密钥的开头，正式环境是 sk_live_，沙箱环境是 sk_test_。页面上显示成“开头 + 圆点 + 末四位” */
  secretPrefix: string
  /** 现行密钥的末四位 */
  secretTail: string
  /** 现行密钥有效期的最后一天 */
  secretExpiresOn: string
  /** 轮换中时有：新旧密钥并行到这一天结束，之后旧密钥失效 */
  parallelUntil?: string
  /** IP 白名单开没开 */
  whitelistEnabled: boolean
  /** IP 白名单的条目（规范写法）；没开的时候也可以留着 */
  whitelist: string[]
  /** 近 30 天里最近一次调用的时间；没有调用过不返回 */
  lastCalledAt?: string
  createdAt: string
}

/** 本企业的限流配额。配额按企业定，不按应用定；超限返回 429 并带 Retry-After */
export interface AccessQuota {
  /** 每分钟调用上限 */
  ratePerMinute: number
  /** 单批最多多少行 */
  batchMaxRows: number
}

/** 一个环境里的应用，和页面上要用的几个数 */
export interface AccessAppList {
  env: AccessEnv
  /** 这个环境的密钥的开头 */
  secretPrefix: string
  quota: AccessQuota
  /** 轮换时并行期默认几天（平台参数“密钥轮换的并行期”） */
  defaultParallelDays: number
  /** 并行期最少几天 */
  minParallelDays: number
  /** 并行期最多几天 */
  maxParallelDays: number
  /** 一个环境里最多能有多少个应用 */
  maxApps: number
  /** 一个应用的白名单最多多少条 */
  maxWhitelistEntries: number
  /** 调用日志能看近多少天的 */
  logRetentionDays: number
  /** 按来源系统编码排 */
  items: AccessApp[]
}

/** 创建应用 */
export interface AccessAppCreateRequest {
  env: AccessEnv
  /** 应用名称，最长 20 个字 */
  name: string
  /** 来源系统编码：大写字母开头，由大写字母、数字、短横线组成，最长 32 位，例如 SRC-HQ */
  sourceSystem: string
  /** 来源系统的名称，最长 30 个字 */
  sourceSystemName: string
  /** 密钥有效期，1 年或 2 年 */
  validityYears: number
}

/** 轮换密钥 */
export interface AccessAppRotateRequest {
  /** 新旧密钥并行几天；不传用平台的默认天数。能选的范围见 listDownstreamAccessApps */
  parallelDays?: number
}

/** 保存 IP 白名单：整份替换 */
export interface AccessWhitelistRequest {
  /** 开不开白名单 */
  enabled: boolean
  /** 单个 IPv4、IPv6 地址或网段（CIDR，主机位是零），最多 20 条 */
  entries: string[]
}

/** 创建或者轮换的结果 */
export interface AccessAppIssued {
  app: AccessApp
  /** 密钥的完整内容。只在这一次返回，页面上提醒使用人立即复制保存；平台不保存明文 */
  secret: string
}

/** 一条调用日志。只有调用的技术信息，没有业务数值 */
export interface AccessCallLog {
  callId: string
  /** 调用时间 */
  calledAt: string
  /** 来源系统编码 */
  sourceSystem: string
  /** 接口，例如 POST /sales/batch */
  api: string
  /** 批次号；这次调用没有批次时不返回 */
  batchNo?: string
  /** 带了多少条；这次调用不带数据时不返回 */
  rowCount?: number
  httpStatus: number
  /** 返回的错误码，成功是 0 */
  resultCode: number
  /** 处理结果的说明，例如“已受理”“签名错误” */
  resultMessage: string
  success: boolean
  /** 提示码，例如 PRICE_DROPPED（价格字段没有接收） */
  hintCodes: string[]
  /** 耗时，毫秒 */
  durationMs: number
  /** 请求追踪号 */
  requestId: string
}

export interface AccessCallLogPage {
  /** 新的在前 */
  items: AccessCallLog[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

/**
 * 上传粒度（US-D08）。LINE 行级模式（按单据行上传），DAILY_SUMMARY 日汇总模式（按日汇总上传）。
 * 和开放接口“上传设置查询”返回的 grain 是同一套取值
 */
export type UploadSettingGrain = 'LINE' | 'DAILY_SUMMARY'

/** 一次粒度切换的状态（PRD 04 的 SM-10）。PENDING 待生效，ACTIVE 已生效（到了生效业务日期），CANCELLED 已取消（生效前撤销的） */
export type UploadSettingGrainSwitchStatus = 'PENDING' | 'ACTIVE' | 'CANCELLED'

/** 一个来源系统的一次粒度切换 */
export interface UploadSettingGrainSwitch {
  /** 切换的标识，撤销时用它 */
  switchId: string
  env: AccessEnv
  /** 来源系统编码，例如 SRC-HQ */
  sourceSystem: string
  /** 切换前的粒度 */
  fromGrain: UploadSettingGrain
  /** 切换后的粒度 */
  toGrain: UploadSettingGrain
  /** 生效业务日期：从这一天的业务日期起用切换后的粒度 */
  effectiveDate: string
  status: UploadSettingGrainSwitchStatus
  /** 现在还能不能撤销：待生效，而且还没有到生效业务日期 */
  cancellable: boolean
  /** 提交的时间 */
  submittedAt: string
  /** 提交人的姓名；账号上没有登记姓名时没有 */
  submittedByName?: string
  /** 已取消时有：撤销的时间 */
  cancelledAt?: string
  /** 已取消时有：撤销人的姓名；账号上没有登记姓名时没有 */
  cancelledByName?: string
}

/** 一个来源系统现在的上传粒度 */
export interface UploadSettingGrainSource {
  /** 来源系统编码，例如 SRC-HQ */
  sourceSystem: string
  /** 来源系统的名称，例如“总部 ERP” */
  sourceSystemName: string
  /** 今天的业务日期用的粒度 */
  grain: UploadSettingGrain
  /** 现在的粒度从哪个业务日期起用的。没有切换过的来源系统是登记这个来源系统（创建应用）的那一天 */
  grainEffectiveFrom: string
  /** 有待生效的切换时有 */
  pendingSwitch?: UploadSettingGrainSwitch
  /** 这个来源系统本月已经提交过几次切换（撤销了的也算） */
  switchesThisMonth: number
  /** 现在能不能提交切换：没有待生效的切换，而且本月的次数还没有到上限 */
  canSwitch: boolean
}

/** 一个环境里各来源系统的上传粒度，和页面上要用的两个数 */
export interface UploadSettingGrainList {
  env: AccessEnv
  /** 现在提交切换，生效业务日期最早能选哪一天（明天） */
  earliestEffectiveDate: string
  /** 同一个来源系统每个自然月最多能提交几次切换（平台参数“粒度切换频率”） */
  maxSwitchesPerMonth: number
  /** 按来源系统编码排 */
  items: UploadSettingGrainSource[]
}

/** 提交粒度切换 */
export interface UploadSettingGrainSwitchRequest {
  env: AccessEnv
  /** 给哪个来源系统切换，写来源系统编码 */
  sourceSystem: string
  /** 切换成哪种粒度，要和生效业务日期那天本来用的不一样 */
  toGrain: UploadSettingGrain
  /** 生效业务日期，不早于明天 */
  effectiveDate: string
}

export interface UploadSettingGrainSwitchPage {
  /** 新提交的在前 */
  items: UploadSettingGrainSwitch[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

/**
 * 焊管、镀锌管规格写法的声明（DN-131）：只写数值的规格报的是什么。AUTO 自动识别（默认，没有声明过就是它），
 * NOMINAL 公称口径，OUTER_DIAMETER 外径
 */
export type UploadSettingSpecWriting = 'AUTO' | 'NOMINAL' | 'OUTER_DIAMETER'

/** 一个品名现在的规格写法声明 */
export interface UploadSettingSpecWritingItem {
  /** 品名的标识（主数据的品名标识），修改声明时用它 */
  productId: string
  /** 品名：焊管、镀锌管 */
  productName: string
  /** 现在的声明 */
  writing: UploadSettingSpecWriting
  /** 现在的声明的生效时间（就是保存的时间）；没有声明过（按自动识别）时没有 */
  effectiveAt?: string
}

/** 一个环境里焊管、镀锌管现在的规格写法声明 */
export interface UploadSettingSpecWritingList {
  env: AccessEnv
  /** 焊管在前，镀锌管在后 */
  items: UploadSettingSpecWritingItem[]
  /**
   * 当前登录的人能不能改声明（有“规格写法声明”的操作权限）：企业管理员、数据管理员是 true，接口对接员是 false。
   * 页面按它决定给不给修改的入口；数据管理员对上传粒度只能看，对声明能改，两块不一样
   */
  canChange: boolean
}

/** 修改规格写法声明 */
export interface UploadSettingSpecWritingChangeRequest {
  env: AccessEnv
  /** 改哪些品名，写品名的标识；一个或者两个 */
  productIds: string[]
  /** 改成哪一种 */
  writing: UploadSettingSpecWriting
}

/** 一次声明变更的状态。只有 EFFECTIVE 已生效这一种：保存即生效（业务方 2026-12-01 确认） */
export type UploadSettingSpecWritingChangeStatus = 'EFFECTIVE'

/** 规格写法声明的一次变更 */
export interface UploadSettingSpecWritingChange {
  /** 这次变更的标识 */
  changeId: string
  env: AccessEnv
  /** 品名的标识 */
  productId: string
  /** 品名：焊管、镀锌管 */
  productName: string
  /** 变更前的声明 */
  fromWriting: UploadSettingSpecWriting
  /** 变更后的声明 */
  toWriting: UploadSettingSpecWriting
  /** 变更的时间，也就是生效时间 */
  effectiveAt: string
  /** 操作人的姓名；账号上没有登记姓名时没有 */
  operatorName?: string
  status: UploadSettingSpecWritingChangeStatus
}

export interface UploadSettingSpecWritingChangePage {
  items: UploadSettingSpecWritingChange[]
  /** 还有下一页时有，原样带回来取下一页 */
  nextCursor?: string
}

/** 规则管哪种数据（DN-20：销售和库存分别配置）。SALES 销售，INVENTORY 库存 */
export type UploadRuleDataType = 'SALES' | 'INVENTORY'

/** 条件类型（DN-22）。INCLUDE 只上传（白名单）：数据要符合全部“只上传”条件才上传；EXCLUDE 排除（黑名单）：命中任何一个“排除”条件就不上传。两种一起用时排除优先 */
export type UploadRuleMode = 'INCLUDE' | 'EXCLUDE'

/**
 * 条件的维度。CATEGORY 大类，PRODUCT 品名，MATERIAL 材质，MILL 品牌，WAREHOUSE 仓库，WAREHOUSE_REGION 仓库所在地，DEST_REGION 流向地，
 * CUSTOMER_TYPE 客户类型，BIZ_DATE_FROM 业务日期起点，LINE_WEIGHT 单笔吨位，LINE_QUANTITY 单笔数量，MEASURE_TYPE 计量类型，
 * DIAMETER 直径（建材），THICKNESS 厚度（板材），WIDTH 宽度（板材），WALL_THICKNESS 壁厚（管材），NEG_TOLERANCE_PCT 负差（型材），UNIT_WEIGHT_KG 公斤数（型材）
 */
export type UploadRuleDim = 'CATEGORY' | 'PRODUCT' | 'MATERIAL' | 'MILL' | 'WAREHOUSE' | 'WAREHOUSE_REGION' | 'DEST_REGION' | 'CUSTOMER_TYPE' | 'BIZ_DATE_FROM' | 'LINE_WEIGHT' | 'LINE_QUANTITY' | 'MEASURE_TYPE' | 'DIAMETER' | 'THICKNESS' | 'WIDTH' | 'WALL_THICKNESS' | 'NEG_TOLERANCE_PCT' | 'UNIT_WEIGHT_KG'

/** 运算。IN 属于（取值是一组编码），GTE 不早于（一个日期），GT 大于、LT 小于（一个数），BETWEEN 介于（两个数，下限含、上限不含） */
export type UploadRuleOp = 'IN' | 'GTE' | 'GT' | 'LT' | 'BETWEEN'

/**
 * 维度的取值是什么样的。VALUES 一组编码；REGIONS 一组 6 位行政区划代码（选省或市，下面的地区都算）；DATE 一个日期（yyyy-MM-dd）；
 * THRESHOLD 一个大于零的数；RANGE 两个数（下限、上限）
 */
export type UploadRuleDimKind = 'VALUES' | 'REGIONS' | 'DATE' | 'THRESHOLD' | 'RANGE'

/** 版本的状态（PRD 04 的 SM-09）。DRAFT 草稿，PENDING 待生效，ACTIVE 生效中，RETIRED 已失效 */
export type UploadRuleStatus = 'DRAFT' | 'PENDING' | 'ACTIVE' | 'RETIRED'

/** 一个上传条件 */
export interface UploadRuleCondition {
  mode: UploadRuleMode
  dim: UploadRuleDim
  op: UploadRuleOp
  /** 取值，都是字符串。编码类的维度是字典编码（大类编码、品名编码、标准牌号、品牌编码、行政区划代码）或企业自己的仓库编码；日期是 yyyy-MM-dd；数是十进制数字 */
  values: string[]
  /** 取值的名称，和 values 一一对应；没有名称的维度（仓库、日期、数）没有这个字段 */
  labels?: string[]
  /** 这个条件的自然语言写法（US-D11 第 4 条），例如“只上传 大类 属于 建筑钢材、热轧板卷” */
  text: string
}

/** 草稿里的一个条件 */
export interface UploadRuleConditionInput {
  mode: UploadRuleMode
  dim: UploadRuleDim
  op: UploadRuleOp
  /** 取值，写法见 UploadRuleCondition 的 values。同一个条件里最多 200 个，一个取值最多 64 个字 */
  values: string[]
  /** 取值的名称，和 values 一一对应，可以不传。平台核对得了的维度（大类、品牌、地区）用平台字典里的名称，传来的不用 */
  labels?: string[]
}

/** 规则的一个版本；草稿也用这个结构 */
export interface UploadRuleVersion {
  /** 版本的标识，取消、回滚时用它 */
  versionId: string
  dataType: UploadRuleDataType
  /** 版本号，每种数据类型各自从 1 起；保存以后才有，从来没有保存过的草稿没有 */
  versionNo?: number
  /** 现在的状态。待生效的到了生效时间就是生效中，原来生效中的同时是已失效 */
  status: UploadRuleStatus
  /** 条件，“只上传”的在前、“排除”的在后；一个都没有是全量上传 */
  conditions: UploadRuleCondition[]
  /** 整份规则的自然语言写法，例如“只上传：大类 属于 建筑钢材，且仓库 属于 WH01；排除：品牌 为 北辰”；没有条件是“全量上传” */
  text: string
  /** 现在这份内容试算过没有。草稿要试算过才能保存 */
  trialed: boolean
  /** 内容是从哪个历史版本回滚来的；不是回滚来的没有 */
  rollbackOfVersionNo?: number
  /** 变更摘要：相对保存时执行的那个版本增减了哪些条件。保存以后才有 */
  changeSummary?: string
  /** 保存时填的变更说明；没填没有 */
  changeNote?: string
  /** 生效时间。保存以后才有 */
  effectiveAt?: string
  /** 修改人的姓名：草稿是最近改它的人，版本是保存的人；账号上没有登记姓名时没有 */
  editedByName?: string
  /** 修改人当时的角色编码，例如 DN_DATA；有几个角色时用逗号隔开 */
  editedByRole?: string
  /** 修改时间：草稿是最近一次改动的时间，版本是保存的时间 */
  editedAt: string
  /** 现在能不能取消：待生效，而且还没有到生效时间 */
  cancellable: boolean
  /** 现在能不能回滚到它：已失效的版本可以 */
  canRollback: boolean
}

/** 一种数据类型的规则现在的样子 */
export interface UploadRuleOverview {
  dataType: UploadRuleDataType
  /** 现在执行的版本；从来没有设过规则时没有（全量上传） */
  effective?: UploadRuleVersion
  /** 待生效的版本；没有时没有这个字段 */
  pending?: UploadRuleVersion
  /** 还没有保存的草稿；没有时没有这个字段 */
  draft?: UploadRuleVersion
  /** 草稿相对现在执行的规则多出来的条件；没有草稿时为空 */
  draftAdded: UploadRuleCondition[]
  /** 草稿相对现在执行的规则少了的条件；没有草稿时为空 */
  draftRemoved: UploadRuleCondition[]
}

/** 取值固定的维度的一个可选值 */
export interface UploadRuleDimensionOption {
  value: string
  label: string
}

/** 一个能用的维度 */
export interface UploadRuleDimension {
  dim: UploadRuleDim
  /** 开放接口“生效规则拉取”里这个维度的写法，例如 category、lineWeight */
  apiName: string
  /** 维度的名称，例如“大类”“单笔吨位” */
  label: string
  kind: UploadRuleDimKind
  /** 能做哪几种条件。业务日期起点只能做“只上传” */
  modes: UploadRuleMode[]
  /** 能用哪几种运算 */
  ops: UploadRuleOp[]
  /** 数值的单位，例如 吨、mm、%、kg/m；没有单位的没有这个字段 */
  unit?: string
  /** 规格类的维度属于哪个统计维度模板（CONSTRUCTION 建材、PLATE 板材、PIPE 管材、SECTION 型材），条件只对这个模板的品名生效；别的维度没有这个字段 */
  template?: string
  /** 销售数据按日汇总上传时，这个条件是不是只在 ERP 端执行（DN-83）：单笔吨位、单笔数量是，平台入口不再过滤 */
  erpOnlyInDailySummary: boolean
  /** 保存草稿时平台会不会核对取值在不在字典里。会核对的维度，字典里没有的取值保存不了 */
  checked: boolean
  /** 取值固定的维度（客户类型、计量类型）的全部可选值；别的维度没有这个字段 */
  options?: UploadRuleDimensionOption[]
}

/** 一种数据类型的规则能用的维度和几个上限 */
export interface UploadRuleDimensions {
  dataType: UploadRuleDataType
  /** 本企业是不是只经营非钢材 */
  nonSteelOnly: boolean
  /** 一份规则最多多少个条件 */
  maxConditions: number
  /** 一个条件最多多少个取值 */
  maxValues: number
  /** 一个取值最多多少个字 */
  maxValueLength: number
  items: UploadRuleDimension[]
}

/** 保存草稿 */
export interface UploadRuleDraftRequest {
  dataType: UploadRuleDataType
  /** 整份条件，最多 50 个；空数组是全量上传 */
  conditions: UploadRuleConditionInput[]
}

/** 试算草稿 */
export interface UploadRuleTrialRequest {
  dataType: UploadRuleDataType
}

/** 什么时候生效（DN-25）。NOW 立即生效，NEXT_DAY 明天零点生效，AT 在 effectiveAt 指定的时刻生效 */
export type UploadRuleSaveTiming = 'NOW' | 'NEXT_DAY' | 'AT'

/** 把草稿保存成新版本 */
export interface UploadRuleSaveRequest {
  dataType: UploadRuleDataType
  timing: UploadRuleSaveTiming
  /** timing 是 AT 时必填：生效的时刻，要晚于现在，最晚一年以后；别的 timing 不传 */
  effectiveAt?: string
  /** 变更说明，可以不填 */
  note?: string
}

/** 试算的一项现在算不了的原因。NO_DATA_SOURCE 已上传数据的来源还没有接上 */
export type UploadRuleTrialUnavailableReason = 'NO_DATA_SOURCE'

/** 一个钢材品名在回看的这些天里的情况（按吨位） */
export interface UploadRuleTrialSteelItem {
  categoryName: string
  productName: string
  /** 已上传的条数 */
  uploadedRows: number
  /** 已上传的吨位；库存是日均库存 */
  uploadedTons: number
  /** 按新规则不再上传的条数 */
  droppedRows: number
  /** 按新规则不再上传的吨位 */
  droppedTons: number
}

/** 一个非钢材品名在回看的这些天里的情况（按数量，不同单位不合计） */
export interface UploadRuleTrialQuantityItem {
  categoryName: string
  productName: string
  /** 这个品名的标准数量单位 */
  unit: string
  uploadedRows: number
  uploadedQuantity: number
  droppedRows: number
  droppedQuantity: number
}

/** 按新规则，近几日已上传的数据里有多少不再上传（DN-24、DN-114） */
export interface UploadRuleTrialImpact {
  /** 算出来没有。false 是现在算不了，这时没有 steel、nonSteel；true 时它们才有，数是 0 就是 0 */
  available: boolean
  /** available 是 false 时有 */
  unavailableReason?: UploadRuleTrialUnavailableReason
  /** 回看几天（平台参数“规则试算的回看天数”） */
  lookbackDays: number
  /** 回看的第一天 */
  from: string
  /** 回看的最后一天（昨天） */
  to: string
  /** available 是 true 时有：钢材，按品名 */
  steel?: UploadRuleTrialSteelItem[]
  /** available 是 true 时有：非钢材，按品名和数量单位 */
  nonSteel?: UploadRuleTrialQuantityItem[]
}

/** 按新规则，近期有多少天没有可报送的数据（DN-119）。只有销售和库存都没有的日子才是缺报 */
export interface UploadRuleTrialNoData {
  /** 本企业已标记无库存经营，不显示这一项；这时别的字段不用看 */
  hidden: boolean
  /** 算出来没有。false 是现在算不了（或者不显示），这时没有后面五个天数 */
  available: boolean
  /** 现在算不了时有 */
  unavailableReason?: UploadRuleTrialUnavailableReason
  /** 估算窗口是几个自然日 */
  windowDays: number
  from: string
  to: string
  /** 没有可报送的销售数据的天数 */
  salesDays?: number
  /** 没有可报送的库存快照的天数 */
  inventoryDays?: number
  /** 两者都没有的天数 */
  bothDays?: number
  /** 窗口里的应报送日有几天 */
  dueDays?: number
  /** 两者都没有的日子里有几天是应报送日（这些日子将计为缺报） */
  bothDueDays?: number
}

/** 一次试算的结果 */
export interface UploadRuleTrial {
  dataType: UploadRuleDataType
  /** 试算的这份条件 */
  conditions: UploadRuleCondition[]
  /** 相对现在执行的规则多出来的条件 */
  added: UploadRuleCondition[]
  /** 相对现在执行的规则少了的条件。少了条件会放宽上传范围；原先被过滤的数据平台没有留存，算不出会多上传多少 */
  removed: UploadRuleCondition[]
  impact: UploadRuleTrialImpact
  noData: UploadRuleTrialNoData
  /** 这次试算的时间 */
  trialedAt: string
}

export interface UploadRuleVersionPage {
  /** 版本号大的在前 */
  items: UploadRuleVersion[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

/**
 * 价格上传的状态（PRD 04 的 SM-11）。OFF 关闭（默认），ON_SHARE 开启·参与对上游的聚合披露，
 * ON_SELF 开启·仅用于本企业自查与行业对标（本版暂未开放，不会出现）
 */
export type PriceUploadStatus = 'OFF' | 'ON_SHARE' | 'ON_SELF'

/** 价格的披露用途（US-D14 第 2 条）。SHARE 参与对上游的聚合披露；SELF 仅用于本企业自查与行业对标（本版暂未开放，选它返回 3973） */
export type PriceUploadUsage = 'SHARE' | 'SELF'

/**
 * 价格上传范围（US-D14 第 3 条）。四个维度之间是“并且”，一个维度里的多个取值是“或者”；空数组表示这个维度不限。
 * 用的编码和上传条件规则里的是同一套，也就是字典下发给 ERP 的写法
 */
export interface PriceUploadScope {
  /** 大类编码（例如 PIPE）；必须是受理范围内的钢材大类，否则 3975 */
  categories: string[]
  /** 品名编码（字典里品名的编码，一串数字）；只核对写法，不核对字典里有没有 */
  products: string[]
  /** 品牌（生产厂家）编码（字典里品牌的编码，一串数字）；字典里没有的拒绝（3975） */
  mills: string[]
  /** ERP 自己的仓库编码，和上传数据里的 warehouseCode 比；只核对写法 */
  warehouses: string[]
}

/** 价格条件。EX_WAREHOUSE 仓库自提价，DELIVERED 送到价 */
export type PriceUploadPriceTerm = 'EX_WAREHOUSE' | 'DELIVERED'

/** 计重方式。THEORETICAL 理计，SCALE 磅计 */
export type PriceUploadWeightMode = 'THEORETICAL' | 'SCALE'

/** 价格口径默认值（US-D14 第 4 条）：上传的行里没有写口径时按它算 */
export interface PriceUploadDefaults {
  /** 是否含税 */
  taxIncluded: boolean
  priceTerm: PriceUploadPriceTerm
  weightMode: PriceUploadWeightMode
}

/** 本企业价格上传现在的设置 */
export interface PriceUploadView {
  status: PriceUploadStatus
  /** 开没开（status 不是 OFF） */
  enabled: boolean
  /** 现在的披露用途；关闭着的时候没有 */
  usage?: PriceUploadUsage
  /** 上传范围；关闭着的时候是上次开启时的范围（再开启时带出来），从来没有设过的是四个维度都不限 */
  scope: PriceUploadScope
  /** 价格口径默认值；从来没有设过的是含税、仓库自提价、理计 */
  defaults: PriceUploadDefaults
  /** 最近一次开启时确认《价格数据授权条款》的时间；从来没有开启过时没有 */
  termsConfirmedAt?: string
  /** 最近一次开启的时间；从来没有开启过时没有 */
  openedAt?: string
  /** 最近一次开启的操作人的姓名；账号上没有登记姓名、或者从来没有开启过时没有 */
  openedByName?: string
  /** 最近一次关闭的时间；开启着、或者从来没有关闭过时没有 */
  closedAt?: string
  /** 本企业有没有价格上传这一块；只经营非钢材的企业是 false（US-D04），页面不展示这一块 */
  applicable: boolean
  /** “仅用于本企业自查与行业对标”这个用途现在能不能选；本版是 false */
  selfUsageAvailable: boolean
  /** 当前登录的人能不能改（有“价格上传开关、范围、清除”的操作权限）：企业管理员是 true */
  canOperate: boolean
}

/** 开启价格上传 */
export interface PriceUploadOpenRequest {
  /** 已阅读并确认《价格数据授权条款》；不是 true 就拒绝（3972） */
  termsConfirmed: boolean
  usage: PriceUploadUsage
  /** 上传范围；不写沿用上次的 */
  scope?: PriceUploadScope
  /** 价格口径默认值；不写沿用上次的 */
  defaults?: PriceUploadDefaults
}

/** 关闭价格上传 */
export interface PriceUploadCloseRequest {
  /** 是不是同时清除已上传数据中的价格与金额字段（全部）；不写是 false */
  purgeUploaded?: boolean
}

/** 修改披露用途 */
export interface PriceUploadUsageRequest {
  usage: PriceUploadUsage
}

/** 清除范围。ALL 全部已上传的，BEFORE_DATE 业务日期早于指定这一天的 */
export type PricePurgeRange = 'ALL' | 'BEFORE_DATE'

/** 清除请求走到了哪一步。REQUESTED 已登记，DISPATCHED 已交给数据处理服务，COMPLETED 已清除完 */
export type PricePurgeStatus = 'REQUESTED' | 'DISPATCHED' | 'COMPLETED'

/** 提交清除已上传的价格 */
export interface PricePurgeSubmitRequest {
  range: PricePurgeRange
  /** range 是 BEFORE_DATE 时必填：清业务日期早于这一天的，不能晚于今天；ALL 时不写 */
  beforeDate?: string
}

/** 一个清除已上传价格的请求 */
export interface PricePurge {
  /** 请求的标识 */
  requestId: string
  range: PricePurgeRange
  /** range 是 BEFORE_DATE 时有 */
  beforeDate?: string
  status: PricePurgeStatus
  /** 提交时间；清的是平台在这之前收到的数据 */
  requestedAt: string
  /** 提交的人的姓名；账号上没有登记姓名时没有 */
  requestedByName?: string
  /** 交给数据处理服务的时间；还没有交出去时没有 */
  dispatchedAt?: string
  /** 清除完成的时间；还没有清完时没有 */
  completedAt?: string
}

export interface PricePurgePage {
  items: PricePurge[]
  /** 还有下一页时有，原样带回来取下一页 */
  nextCursor?: string
}

/** 关闭以后的设置；一并提交了清除请求时带着这个请求 */
export interface PriceUploadCloseResult {
  setting: PriceUploadView
  /** 关闭时一并提交的清除请求；没有选清除时没有 */
  purge?: PricePurge
}

/** 变更的类型。SWITCH 开关，SCOPE 范围，USAGE 用途，DEFAULTS 口径默认值，PURGE 清除 */
export type PriceUploadChangeType = 'SWITCH' | 'SCOPE' | 'USAGE' | 'DEFAULTS' | 'PURGE'

/** 价格上传的一次变更 */
export interface PriceUploadChange {
  /** 这次变更的标识 */
  changeId: string
  type: PriceUploadChangeType
  /** 变更内容的一句话说明，例如“开启价格上传（参与对上游的聚合披露）” */
  summary: string
  /** 类型是 SCOPE 时有：改成了什么范围 */
  scope?: PriceUploadScope
  /** 类型是 DEFAULTS 时有：改成了什么口径默认值 */
  defaults?: PriceUploadDefaults
  /** 变更的时间 */
  changedAt: string
  /** 操作人的姓名；账号上没有登记姓名时没有 */
  operatorName?: string
}

export interface PriceUploadChangePage {
  items: PriceUploadChange[]
  /** 还有下一页时有，原样带回来取下一页 */
  nextCursor?: string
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

/** listDownstreamAccessApps 的参数 */
export interface ListDownstreamAccessAppsParams {
  /** 哪个环境 */
  env: AccessEnv
}

/**
 * 下游经销端 · 一个环境里的应用。GET /api/downstream/access/apps
 *
 * 本企业在正式环境或沙箱环境里的应用（DN-10、DN-12），按来源系统编码排。两个环境的应用、密钥互不通用，所以按环境分开看。
 * 一并返回页面上要用的几个数：限流配额、轮换时并行期默认几天和能选的范围、白名单和应用数量的上限。
 * 密钥只有开头和末四位，没有完整的密钥。要“ERP 接口接入”的查看权限（企业管理员、数据管理员、接口对接员）。
 */
export function listDownstreamAccessApps(params: ListDownstreamAccessAppsParams, options?: ApiCallOptions): Promise<AccessAppList> {
  return request<AccessAppList>('/downstream/access/apps', { ...options, method: 'GET', operationId: 'listDownstreamAccessApps', query: { env: params.env } })
}

/**
 * 下游经销端 · 创建应用并生成密钥。POST /api/downstream/access/apps
 *
 * 创建一个应用，同时生成它的第一把密钥（DN-10）。一个应用对应一个来源系统，同一个环境里一个来源系统只能有一个应用。
 * 返回里的 secret 是密钥的完整内容，只在这一次返回，以后任何接口都拿不到；遗失只能轮换。
 * 准入通过以后才能创建，正式环境和沙箱环境都一样。要“ERP 接口接入”的操作权限（企业管理员、接口对接员）。
 */
export function createDownstreamAccessApp(body: AccessAppCreateRequest, options?: ApiCallOptions): Promise<AccessAppIssued> {
  return request<AccessAppIssued>('/downstream/access/apps', { ...options, method: 'POST', operationId: 'createDownstreamAccessApp', body })
}

/** rotateDownstreamAccessSecret 的参数 */
export interface RotateDownstreamAccessSecretParams {
  /** 应用的标识（不是应用标识 appKey） */
  appId: string
}

/**
 * 下游经销端 · 轮换密钥。POST /api/downstream/access/apps/{appId}/rotate
 *
 * 立即生成一把新密钥，旧密钥在并行期里继续有效，并行期结束自动失效（DN-10，SM-06 的“发起轮换”）。
 * 并行期按天算，到 parallelUntil 那一天结束为止；不传 parallelDays 用平台的默认天数。新密钥的有效期是一年。
 * 返回里的 secret 是新密钥的完整内容，只在这一次返回。只有“启用”的应用能轮换；轮换中的要等并行期结束。
 */
export function rotateDownstreamAccessSecret(params: RotateDownstreamAccessSecretParams, body: AccessAppRotateRequest, options?: ApiCallOptions): Promise<AccessAppIssued> {
  return request<AccessAppIssued>(`/downstream/access/apps/${encodeURIComponent(String(params.appId))}/rotate`, { ...options, method: 'POST', operationId: 'rotateDownstreamAccessSecret', pathParams: { appId: String(params.appId) }, body })
}

/** updateDownstreamAccessWhitelist 的参数 */
export interface UpdateDownstreamAccessWhitelistParams {
  /** 应用的标识 */
  appId: string
}

/**
 * 下游经销端 · 保存 IP 白名单。PUT /api/downstream/access/apps/{appId}/whitelist
 *
 * 开启或关闭 IP 白名单，并整份替换白名单的条目（DN-11）。条目可以是单个 IPv4、IPv6 地址，也可以是网段（CIDR），最多 20 条；
 * 网段要写网络地址（主机位是零，例如 10.8.0.0/16），写成 10.8.3.7/16 这样的不收。返回的是规范写法（去掉前后的空白和重复的）。
 * 开启时至少要有一条；关闭时条目可以留着。保存后立即生效，已停用的应用也能改。
 */
export function updateDownstreamAccessWhitelist(params: UpdateDownstreamAccessWhitelistParams, body: AccessWhitelistRequest, options?: ApiCallOptions): Promise<AccessApp> {
  return request<AccessApp>(`/downstream/access/apps/${encodeURIComponent(String(params.appId))}/whitelist`, { ...options, method: 'PUT', operationId: 'updateDownstreamAccessWhitelist', pathParams: { appId: String(params.appId) }, body })
}

/** disableDownstreamAccessApp 的参数 */
export interface DisableDownstreamAccessAppParams {
  /** 应用的标识 */
  appId: string
}

/**
 * 下游经销端 · 停用应用。POST /api/downstream/access/apps/{appId}/disable
 *
 * 停用以后这个应用的密钥立即失效，这个来源系统的上传会被拒绝；已经上传的数据不受影响，可以再启用（SM-06 的“停用”）。
 * 在并行期里停用的，旧密钥当场作废，重新启用以后只有新密钥能用。
 */
export function disableDownstreamAccessApp(params: DisableDownstreamAccessAppParams, options?: ApiCallOptions): Promise<AccessApp> {
  return request<AccessApp>(`/downstream/access/apps/${encodeURIComponent(String(params.appId))}/disable`, { ...options, method: 'POST', operationId: 'disableDownstreamAccessApp', pathParams: { appId: String(params.appId) } })
}

/** enableDownstreamAccessApp 的参数 */
export interface EnableDownstreamAccessAppParams {
  /** 应用的标识 */
  appId: string
}

/**
 * 下游经销端 · 重新启用应用。POST /api/downstream/access/apps/{appId}/enable
 *
 * 把企业自己停用的应用重新启用，原来的密钥接着用（SM-06 的“重新启用”）。平台停用的应用企业自己启用不了，要联系平台。
 */
export function enableDownstreamAccessApp(params: EnableDownstreamAccessAppParams, options?: ApiCallOptions): Promise<AccessApp> {
  return request<AccessApp>(`/downstream/access/apps/${encodeURIComponent(String(params.appId))}/enable`, { ...options, method: 'POST', operationId: 'enableDownstreamAccessApp', pathParams: { appId: String(params.appId) } })
}

/** listDownstreamAccessCallLogs 的参数 */
export interface ListDownstreamAccessCallLogsParams {
  /** 哪个环境 */
  env: AccessEnv
  /** 只看这个来源系统的；不传是全部 */
  sourceSystem?: string
  /** 只看成功的（true）或失败的（false）；不传是全部 */
  success?: boolean
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 下游经销端 · 接口调用日志。GET /api/downstream/access/call-logs
 *
 * 本企业在一个环境里近 30 天的接口调用日志（DN-14），新的在前。只有调用的时间、接口、批次号、条数、处理结果这些，
 * 没有吨位、金额等业务数值。只要 nextCursor 有值就还有下一页。要“ERP 接口接入”的查看权限。
 */
export function listDownstreamAccessCallLogs(params: ListDownstreamAccessCallLogsParams, options?: ApiCallOptions): Promise<AccessCallLogPage> {
  return request<AccessCallLogPage>('/downstream/access/call-logs', { ...options, method: 'GET', operationId: 'listDownstreamAccessCallLogs', query: { env: params.env, sourceSystem: params.sourceSystem, success: params.success, cursor: params.cursor, pageSize: params.pageSize } })
}

/** listDownstreamUploadSettingGrains 的参数 */
export interface ListDownstreamUploadSettingGrainsParams {
  /** 哪个环境 */
  env: AccessEnv
}

/**
 * 下游经销端 · 各来源系统的上传粒度。GET /api/downstream/upload-settings/grain
 *
 * 本企业在一个环境里的每个来源系统现在用的上传粒度、从哪个业务日期起用的、有没有待生效的切换、现在还能不能提交切换（US-D08，PG-D05 的“上传粒度”）。
 * 来源系统就是这个环境里各个应用登记的来源系统（一个来源系统一个应用）；没有提交过切换的来源系统是行级模式。
 * 要“上传粒度”的查看权限（企业管理员、数据管理员、接口对接员）。
 */
export function listDownstreamUploadSettingGrains(params: ListDownstreamUploadSettingGrainsParams, options?: ApiCallOptions): Promise<UploadSettingGrainList> {
  return request<UploadSettingGrainList>('/downstream/upload-settings/grain', { ...options, method: 'GET', operationId: 'listDownstreamUploadSettingGrains', query: { env: params.env } })
}

/** listDownstreamUploadSettingGrainSwitches 的参数 */
export interface ListDownstreamUploadSettingGrainSwitchesParams {
  /** 哪个环境 */
  env: AccessEnv
  /** 只看这个来源系统的；不传是全部 */
  sourceSystem?: string
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 下游经销端 · 粒度切换记录。GET /api/downstream/upload-settings/grain/switches
 *
 * 本企业在一个环境里提交过的粒度切换（US-D08 第 5 条“切换记录留痕”），新提交的在前。只要 nextCursor 有值就还有下一页。
 * 要“上传粒度”的查看权限。
 */
export function listDownstreamUploadSettingGrainSwitches(params: ListDownstreamUploadSettingGrainSwitchesParams, options?: ApiCallOptions): Promise<UploadSettingGrainSwitchPage> {
  return request<UploadSettingGrainSwitchPage>('/downstream/upload-settings/grain/switches', { ...options, method: 'GET', operationId: 'listDownstreamUploadSettingGrainSwitches', query: { env: params.env, sourceSystem: params.sourceSystem, cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 下游经销端 · 提交粒度切换。POST /api/downstream/upload-settings/grain/switches
 *
 * 给一个来源系统提交一次粒度切换，指定从哪个业务日期起改用新粒度（PRD 04 的 SM-10：提交后是“待生效”）。
 * 生效业务日期不早于明天；到那一天自动生效，之前的业务日期保持原粒度，之后只接受新粒度。
 * 一个来源系统同时只能有一条待生效的切换；同一个来源系统每个自然月能提交的次数有上限（平台参数，撤销不恢复次数）。
 * 只有企业管理员能提交。
 */
export function submitDownstreamUploadSettingGrainSwitch(body: UploadSettingGrainSwitchRequest, options?: ApiCallOptions): Promise<UploadSettingGrainSwitch> {
  return request<UploadSettingGrainSwitch>('/downstream/upload-settings/grain/switches', { ...options, method: 'POST', operationId: 'submitDownstreamUploadSettingGrainSwitch', body })
}

/** cancelDownstreamUploadSettingGrainSwitch 的参数 */
export interface CancelDownstreamUploadSettingGrainSwitchParams {
  /** 切换的标识 */
  switchId: string
}

/**
 * 下游经销端 · 撤销待生效的粒度切换。POST /api/downstream/upload-settings/grain/switches/{switchId}/cancel
 *
 * 在生效业务日期到来以前撤销一条待生效的切换（SM-10 的“生效前取消”），来源系统继续用原来的粒度。
 * 撤销不恢复本月的切换次数。已经到了生效业务日期的、已经生效的、已经撤销的都不能再撤销。只有企业管理员能撤销。
 */
export function cancelDownstreamUploadSettingGrainSwitch(params: CancelDownstreamUploadSettingGrainSwitchParams, options?: ApiCallOptions): Promise<UploadSettingGrainSwitch> {
  return request<UploadSettingGrainSwitch>(`/downstream/upload-settings/grain/switches/${encodeURIComponent(String(params.switchId))}/cancel`, { ...options, method: 'POST', operationId: 'cancelDownstreamUploadSettingGrainSwitch', pathParams: { switchId: String(params.switchId) } })
}

/** listDownstreamUploadSettingSpecWritings 的参数 */
export interface ListDownstreamUploadSettingSpecWritingsParams {
  /** 哪个环境 */
  env: AccessEnv
}

/**
 * 下游经销端 · 焊管、镀锌管现在的规格写法声明。GET /api/downstream/upload-settings/spec-writing
 *
 * 本企业在一个环境里对焊管、镀锌管规格写法的声明（DN-131，PRD V1.3 的 US-D36，PG-D05 的“规格写法声明”）：
 * 只写数值的规格报的是公称口径还是外径。焊管、镀锌管各一条，焊管在前；没有声明过的是自动识别，没有生效时间。
 * 业务方 2026-12-01 确认（需求文档 V0.15 的 DN-131）：按企业设置、不分来源系统；正式、沙箱各设各的。
 * 要“规格写法声明”的查看权限：企业管理员、数据管理员、接口对接员能看；只读成员暂按看不到（OQ-261）。
 * 返回里的 canChange 说明当前登录的人能不能改（企业管理员、数据管理员能改，接口对接员只能看）。
 */
export function listDownstreamUploadSettingSpecWritings(params: ListDownstreamUploadSettingSpecWritingsParams, options?: ApiCallOptions): Promise<UploadSettingSpecWritingList> {
  return request<UploadSettingSpecWritingList>('/downstream/upload-settings/spec-writing', { ...options, method: 'GET', operationId: 'listDownstreamUploadSettingSpecWritings', query: { env: params.env } })
}

/** listDownstreamUploadSettingSpecWritingChanges 的参数 */
export interface ListDownstreamUploadSettingSpecWritingChangesParams {
  /** 只看这个环境的；不写两个环境的都看 */
  env?: AccessEnv
  /** 上一页返回的 nextCursor；第一页不写 */
  cursor?: string
  /** 一页多少条，不写是 20 */
  pageSize?: number
}

/**
 * 下游经销端 · 规格写法声明的变更记录。GET /api/downstream/upload-settings/spec-writing/changes
 *
 * 本企业改过的规格写法声明，新的在前（US-D36 第 7 条“每次变更留痕”）。一次变更一条，两个品名一起设的是两条。
 * 不写环境时两个环境的都返回。只要 nextCursor 有值就还有下一页。
 * 要“规格写法声明”的查看权限（企业管理员、数据管理员、接口对接员；只读成员暂按看不到，OQ-261）。
 */
export function listDownstreamUploadSettingSpecWritingChanges(params: ListDownstreamUploadSettingSpecWritingChangesParams = {}, options?: ApiCallOptions): Promise<UploadSettingSpecWritingChangePage> {
  return request<UploadSettingSpecWritingChangePage>('/downstream/upload-settings/spec-writing/changes', { ...options, method: 'GET', operationId: 'listDownstreamUploadSettingSpecWritingChanges', query: { env: params.env, cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 下游经销端 · 修改规格写法声明。POST /api/downstream/upload-settings/spec-writing/changes
 *
 * 把选的品名（焊管、镀锌管，可以两个一起）在一个环境里的声明改成同一种。没有状态机：保存即生效，每个改了的品名留一条变更记录。
 * 只对之后上传的数据生效，已经上传的数据不会重新归类（PV-131）；“之后上传”按平台收到这批数据的时间算，
 * 改声明以后再补传或更正的历史业务日期的数据按新声明归类（业务方 2026-12-01 确认）。
 * 选的品名里声明已经是这一种的不动；一个都不用改时拒绝（3951）。
 * 要“规格写法声明”的操作权限：企业管理员和数据管理员都能改，接口对接员不能改（1102）（业务方 2026-12-01 确认）。
 */
export function changeDownstreamUploadSettingSpecWriting(body: UploadSettingSpecWritingChangeRequest, options?: ApiCallOptions): Promise<UploadSettingSpecWritingList> {
  return request<UploadSettingSpecWritingList>('/downstream/upload-settings/spec-writing/changes', { ...options, method: 'POST', operationId: 'changeDownstreamUploadSettingSpecWriting', body })
}

/** getDownstreamUploadRule 的参数 */
export interface GetDownstreamUploadRuleParams {
  /** 看哪种数据的规则 */
  dataType: UploadRuleDataType
}

/**
 * 下游经销端 · 一种数据类型的上传条件规则现在的样子。GET /api/downstream/upload-rules
 *
 * 本企业销售或库存数据的上传条件规则（US-D11，PG-D04）：现在执行的版本、待生效的版本、还没有保存的草稿，以及草稿相对现在执行的规则增减了哪些条件。
 * 销售和库存各一套规则。从来没有设过规则的企业三样都没有，数据全量上传。
 * 规则对本企业的全部来源系统统一生效，不分正式环境和沙箱环境。
 * 要“上传条件规则”的查看权限（企业管理员、数据管理员、接口对接员）。
 */
export function getDownstreamUploadRule(params: GetDownstreamUploadRuleParams, options?: ApiCallOptions): Promise<UploadRuleOverview> {
  return request<UploadRuleOverview>('/downstream/upload-rules', { ...options, method: 'GET', operationId: 'getDownstreamUploadRule', query: { dataType: params.dataType } })
}

/** listDownstreamUploadRuleDimensions 的参数 */
export interface ListDownstreamUploadRuleDimensionsParams {
  /** 哪种数据的规则 */
  dataType: UploadRuleDataType
}

/**
 * 下游经销端 · 一种数据类型的规则能用哪些条件。GET /api/downstream/upload-rules/dimensions
 *
 * 添加条件时能选的维度（DN-21 的核心维度、DN-113 的品类统计维度），以及每个维度能做哪种条件、用哪种运算、取值是什么样的。
 * 库存规则没有流向地、客户类型、单笔吨位、单笔数量；只经营非钢材的企业没有按品类的规格条件和单笔吨位（US-D04）。
 * 要“上传条件规则”的查看权限。
 */
export function listDownstreamUploadRuleDimensions(params: ListDownstreamUploadRuleDimensionsParams, options?: ApiCallOptions): Promise<UploadRuleDimensions> {
  return request<UploadRuleDimensions>('/downstream/upload-rules/dimensions', { ...options, method: 'GET', operationId: 'listDownstreamUploadRuleDimensions', query: { dataType: params.dataType } })
}

/**
 * 下游经销端 · 保存草稿（整份换掉）。PUT /api/downstream/upload-rules/draft
 *
 * 把一种数据类型的规则草稿换成请求里的这一份条件（PRD 04 的 SM-09“编辑规则”）；还没有草稿就新建。草稿不执行，要试算、保存以后才成为版本。
 * 条件为空的草稿表示“全量上传”。内容和现有草稿一样时什么都不改；内容变了，以前的试算作废，要重新试算。
 * 页面上的“放弃修改”也用它：把现在执行的规则的条件原样传回来。
 * 有待生效的版本时不能改草稿，要先取消它。
 * 要“上传条件规则”的操作权限（企业管理员、数据管理员）。
 */
export function putDownstreamUploadRuleDraft(body: UploadRuleDraftRequest, options?: ApiCallOptions): Promise<UploadRuleVersion> {
  return request<UploadRuleVersion>('/downstream/upload-rules/draft', { ...options, method: 'PUT', operationId: 'putDownstreamUploadRuleDraft', body })
}

/**
 * 下游经销端 · 试算草稿。POST /api/downstream/upload-rules/draft/trial
 *
 * 保存前必须试算（US-D12，DN-24）。返回草稿相对现在执行的规则增减了哪些条件，以及两项估算：
 * 按新规则，近几日已上传的数据里有多少条、多少吨（非钢材是数量）不再上传，钢材和非钢材分列；近 30 个自然日里有多少天没有可报送的数据。
 * 两项估算各有一个 available：为 false 时是“现在算不了”（unavailableReason 写原因），这时没有数；为 true 时数才有意义，0 就是 0。
 * 已标记无库存经营的企业不显示第二项（hidden 为 true）。试算结果只有本企业看得到。
 * 试算过以后草稿才能保存；之后又改了草稿要重新试算。
 * 要“上传条件规则”的操作权限。
 */
export function trialDownstreamUploadRuleDraft(body: UploadRuleTrialRequest, options?: ApiCallOptions): Promise<UploadRuleTrial> {
  return request<UploadRuleTrial>('/downstream/upload-rules/draft/trial', { ...options, method: 'POST', operationId: 'trialDownstreamUploadRuleDraft', body })
}

/**
 * 下游经销端 · 把草稿保存成新版本。POST /api/downstream/upload-rules/draft/save
 *
 * 把试算过的草稿保存成一个新版本，并指定生效时间（US-D13，DN-25；SM-09 的“保存并立即生效”“保存并指定将来的生效时间”）。
 * 立即生效的，原来执行的版本同时失效；指定了将来时间的是“待生效”，到时间自动生效，在那以前可以取消。
 * 规则变更只影响生效后上传的数据（DN-26）。和现在执行的规则一模一样的草稿不能保存。
 * 要“上传条件规则”的操作权限。
 */
export function saveDownstreamUploadRuleDraft(body: UploadRuleSaveRequest, options?: ApiCallOptions): Promise<UploadRuleVersion> {
  return request<UploadRuleVersion>('/downstream/upload-rules/draft/save', { ...options, method: 'POST', operationId: 'saveDownstreamUploadRuleDraft', body })
}

/** listDownstreamUploadRuleVersions 的参数 */
export interface ListDownstreamUploadRuleVersionsParams {
  /** 哪种数据的规则 */
  dataType: UploadRuleDataType
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少个，不传是 20 */
  pageSize?: number
}

/**
 * 下游经销端 · 版本历史。GET /api/downstream/upload-rules/versions
 *
 * 一种数据类型的规则保存过的版本（US-D13 第 2 条），版本号大的在前，不含草稿。只要 nextCursor 有值就还有下一页。
 * 要“上传条件规则”的查看权限。
 */
export function listDownstreamUploadRuleVersions(params: ListDownstreamUploadRuleVersionsParams, options?: ApiCallOptions): Promise<UploadRuleVersionPage> {
  return request<UploadRuleVersionPage>('/downstream/upload-rules/versions', { ...options, method: 'GET', operationId: 'listDownstreamUploadRuleVersions', query: { dataType: params.dataType, cursor: params.cursor, pageSize: params.pageSize } })
}

/** getDownstreamUploadRuleVersion 的参数 */
export interface GetDownstreamUploadRuleVersionParams {
  /** 版本的标识 */
  versionId: string
}

/**
 * 下游经销端 · 一个版本的内容。GET /api/downstream/upload-rules/versions/{versionId}
 *
 * 本企业的一个版本（草稿也可以）的全部条件。要“上传条件规则”的查看权限。
 */
export function getDownstreamUploadRuleVersion(params: GetDownstreamUploadRuleVersionParams, options?: ApiCallOptions): Promise<UploadRuleVersion> {
  return request<UploadRuleVersion>(`/downstream/upload-rules/versions/${encodeURIComponent(String(params.versionId))}`, { ...options, method: 'GET', operationId: 'getDownstreamUploadRuleVersion', pathParams: { versionId: String(params.versionId) } })
}

/** cancelDownstreamUploadRuleVersion 的参数 */
export interface CancelDownstreamUploadRuleVersionParams {
  /** 版本的标识 */
  versionId: string
}

/**
 * 下游经销端 · 取消待生效的版本。POST /api/downstream/upload-rules/versions/{versionId}/cancel
 *
 * 在生效时间到来以前取消一个待生效的版本（SM-09 的“取消待生效”）：它变回草稿，试算的结果还算数，可以接着改或者重新保存；现在执行的规则不变。
 * 要“上传条件规则”的操作权限。
 */
export function cancelDownstreamUploadRuleVersion(params: CancelDownstreamUploadRuleVersionParams, options?: ApiCallOptions): Promise<UploadRuleVersion> {
  return request<UploadRuleVersion>(`/downstream/upload-rules/versions/${encodeURIComponent(String(params.versionId))}/cancel`, { ...options, method: 'POST', operationId: 'cancelDownstreamUploadRuleVersion', pathParams: { versionId: String(params.versionId) } })
}

/** rollbackDownstreamUploadRuleVersion 的参数 */
export interface RollbackDownstreamUploadRuleVersionParams {
  /** 版本的标识 */
  versionId: string
}

/**
 * 下游经销端 · 回滚到一个历史版本。POST /api/downstream/upload-rules/versions/{versionId}/rollback
 *
 * 拿一个已失效的历史版本的条件生成一份草稿（已经有草稿就换掉），试算、保存以后成为一个新版本（US-D13 第 3 条；SM-09：回滚是生成内容相同的新版本，不是把旧版本改回生效）。
 * 这一步只生成草稿，现在执行的规则不变。有待生效的版本时不能回滚，要先取消它。
 * 要“上传条件规则”的操作权限。
 */
export function rollbackDownstreamUploadRuleVersion(params: RollbackDownstreamUploadRuleVersionParams, options?: ApiCallOptions): Promise<UploadRuleVersion> {
  return request<UploadRuleVersion>(`/downstream/upload-rules/versions/${encodeURIComponent(String(params.versionId))}/rollback`, { ...options, method: 'POST', operationId: 'rollbackDownstreamUploadRuleVersion', pathParams: { versionId: String(params.versionId) } })
}

/**
 * 下游经销端 · 价格上传现在的设置。GET /api/downstream/upload-settings/price
 *
 * 本企业的价格上传设置（US-D14，PG-D05 的“价格上传”一块，状态机 SM-11）：开没开、披露用途、上传范围、价格口径默认值。
 * 价格上传默认关闭；从来没有设过的企业返回关闭、范围四个维度都不限、口径默认值是含税、仓库自提价、理计。
 * 设置是企业一级的，不分正式环境和沙箱环境，也不分来源系统（DN-70）。
 * 只经营非钢材的企业没有这一块：applicable 是 false，各个修改接口一律拒绝（3979）。
 * 要“价格上传开关、范围、清除”的查看权限：只有企业管理员（权限表里别的角色都看不到）。
 */
export function getDownstreamPriceUpload(options?: ApiCallOptions): Promise<PriceUploadView> {
  return request<PriceUploadView>('/downstream/upload-settings/price', { ...options, method: 'GET', operationId: 'getDownstreamPriceUpload' })
}

/**
 * 下游经销端 · 开启价格上传。POST /api/downstream/upload-settings/price/open
 *
 * 把价格上传从关闭改成开启（SM-11 的“关闭 → 开启·参与披露”“关闭 → 开启·仅自查与对标”）。
 * 必须带上“已阅读并确认《价格数据授权条款》”（termsConfirmed 是 true），否则拒绝（3972）；平台记下确认的时间。
 * usage 选披露用途：SHARE 参与对上游的聚合披露；SELF 仅用于本企业自查与行业对标，本版暂未开放（3973）。
 * scope、defaults 可以不写：不写范围时沿用上次的（从来没有设过的是四个维度都不限），不写口径默认值时沿用上次的。
 * 开启只对之后上传的数据生效；开启以前上传的数据没有价格，平台不会补。
 * 已经开启时再开启拒绝（3970）。成功以后留一条变更记录和操作审计，并通知本企业的企业管理员（站内信、邮件）。
 * 要“价格上传开关、范围、清除”的操作权限：只有企业管理员。
 */
export function openDownstreamPriceUpload(body: PriceUploadOpenRequest, options?: ApiCallOptions): Promise<PriceUploadView> {
  return request<PriceUploadView>('/downstream/upload-settings/price/open', { ...options, method: 'POST', operationId: 'openDownstreamPriceUpload', body })
}

/**
 * 下游经销端 · 关闭价格上传。POST /api/downstream/upload-settings/price/close
 *
 * 把价格上传从开启改成关闭（SM-11 的两条“开启 → 关闭”）。关闭即时生效：之后上传的数据里的价格和金额字段在平台入口就丢弃，
 * 不进消息队列、不进原始归档（US-D15）。范围和口径默认值留着，再开启时带出来。
 * purgeUploaded 是 true 时同时提交一个“清除已上传数据中的价格与金额字段（全部）”的请求（US-D15 第 2 条）；
 * 不写或者是 false 时已上传的价格保留。已披露的历史价格聚合不回溯（PV-58）。
 * 已经关闭时再关闭拒绝（3970）。成功以后留变更记录和操作审计，并通知本企业的企业管理员。
 * 要“价格上传开关、范围、清除”的操作权限：只有企业管理员。
 */
export function closeDownstreamPriceUpload(body: PriceUploadCloseRequest, options?: ApiCallOptions): Promise<PriceUploadCloseResult> {
  return request<PriceUploadCloseResult>('/downstream/upload-settings/price/close', { ...options, method: 'POST', operationId: 'closeDownstreamPriceUpload', body })
}

/**
 * 下游经销端 · 修改价格的披露用途。POST /api/downstream/upload-settings/price/usage
 *
 * 价格上传开着的时候在“参与披露”和“仅自查与对标”之间改（SM-11 的两条“开启 ⇄ 开启”）。
 * “仅用于本企业自查与行业对标”本版暂未开放（3973）。关闭着的时候不能改（3970）；改成现在的用途也拒绝（3970）。
 * 成功以后留变更记录和操作审计，并通知本企业的企业管理员。
 * 要“价格上传开关、范围、清除”的操作权限：只有企业管理员。
 */
export function changeDownstreamPriceUploadUsage(body: PriceUploadUsageRequest, options?: ApiCallOptions): Promise<PriceUploadView> {
  return request<PriceUploadView>('/downstream/upload-settings/price/usage', { ...options, method: 'POST', operationId: 'changeDownstreamPriceUploadUsage', body })
}

/**
 * 下游经销端 · 修改价格上传范围。PUT /api/downstream/upload-settings/price/scope
 *
 * 整个换掉上传范围（US-D14 第 3 条：按大类、品名、品牌、仓库限定）。四个维度之间是“并且”，一个维度里的多个取值是“或者”；
 * 哪个维度是空的就是这个维度不限。范围以外的行，价格和金额字段在平台入口丢弃，销量照收。
 * 只有开启着的时候能改（3974）。和现在的范围一样时拒绝（3976）。保存即生效，只对之后上传的数据生效。
 * 成功以后留变更记录（记下改成了什么）和操作审计，并通知本企业的企业管理员。
 * 要“价格上传开关、范围、清除”的操作权限：只有企业管理员。
 */
export function changeDownstreamPriceUploadScope(body: PriceUploadScope, options?: ApiCallOptions): Promise<PriceUploadView> {
  return request<PriceUploadView>('/downstream/upload-settings/price/scope', { ...options, method: 'PUT', operationId: 'changeDownstreamPriceUploadScope', body })
}

/**
 * 下游经销端 · 修改价格口径默认值。PUT /api/downstream/upload-settings/price/defaults
 *
 * 整个换掉价格口径默认值（US-D14 第 4 条：是否含税、价格条件、计重方式）。上传的行里没有写口径时按默认值算，行里写了的以行里的为准。
 * 只有开启着的时候能改（3974）。和现在的一样时拒绝（3976）。保存即生效，只对之后上传的数据生效。
 * 成功以后留变更记录和操作审计；改口径默认值不发通知（通知只有开关、范围、用途三种）。
 * 要“价格上传开关、范围、清除”的操作权限：只有企业管理员。
 */
export function changeDownstreamPriceUploadDefaults(body: PriceUploadDefaults, options?: ApiCallOptions): Promise<PriceUploadView> {
  return request<PriceUploadView>('/downstream/upload-settings/price/defaults', { ...options, method: 'PUT', operationId: 'changeDownstreamPriceUploadDefaults', body })
}

/** listDownstreamPriceUploadChanges 的参数 */
export interface ListDownstreamPriceUploadChangesParams {
  /** 上一页返回的 nextCursor；第一页不写 */
  cursor?: string
  /** 一页多少条，不写是 20 */
  pageSize?: number
}

/**
 * 下游经销端 · 价格上传的变更记录。GET /api/downstream/upload-settings/price/changes
 *
 * 本企业价格上传的变更记录，新的在前（US-D14 第 7 条，PG-D05 价格上传一块的“开关、范围、用途的变更记录”）。
 * 一次变更一条：开关、范围、用途、口径默认值、清除。只要 nextCursor 有值就还有下一页。
 * 要“价格上传开关、范围、清除”的查看权限：只有企业管理员。
 */
export function listDownstreamPriceUploadChanges(params: ListDownstreamPriceUploadChangesParams = {}, options?: ApiCallOptions): Promise<PriceUploadChangePage> {
  return request<PriceUploadChangePage>('/downstream/upload-settings/price/changes', { ...options, method: 'GET', operationId: 'listDownstreamPriceUploadChanges', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listDownstreamPricePurges 的参数 */
export interface ListDownstreamPricePurgesParams {
  /** 上一页返回的 nextCursor；第一页不写 */
  cursor?: string
  /** 一页多少条，不写是 20 */
  pageSize?: number
}

/**
 * 下游经销端 · 清除已上传价格的请求。GET /api/downstream/upload-settings/price/purges
 *
 * 本企业提交过的“清除已上传数据中的价格与金额字段”的请求和它们走到了哪一步，新的在前（US-D15 第 2 条）。
 * 只要 nextCursor 有值就还有下一页。不返回清了多少行。
 * 要“价格上传开关、范围、清除”的查看权限：只有企业管理员。
 */
export function listDownstreamPricePurges(params: ListDownstreamPricePurgesParams = {}, options?: ApiCallOptions): Promise<PricePurgePage> {
  return request<PricePurgePage>('/downstream/upload-settings/price/purges', { ...options, method: 'GET', operationId: 'listDownstreamPricePurges', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 下游经销端 · 提交清除已上传的价格。POST /api/downstream/upload-settings/price/purges
 *
 * 提交一个“清除已上传数据中的价格与金额字段”的请求（US-D15 第 2 条，DN-74）。只清价格、金额和它们的口径，销量保留；
 * 清的是平台在提交这一刻以前收到的数据；已披露的历史价格聚合不回溯（PV-58）。清除不可恢复，页面要二次确认。
 * range 是 ALL 清全部已上传的；BEFORE_DATE 清业务日期早于 beforeDate 的，这时 beforeDate 必填、不能晚于今天（3978）。
 * 价格上传开着、关着都可以提交。平台登记请求、留变更记录和操作审计以后，把请求交给数据处理服务去清；
 * 返回里的 status 是 REQUESTED（已登记，等着交出去）或者 DISPATCHED（已交给数据处理服务），清完以后是 COMPLETED。
 * 要“价格上传开关、范围、清除”的操作权限：只有企业管理员。
 */
export function submitDownstreamPricePurge(body: PricePurgeSubmitRequest, options?: ApiCallOptions): Promise<PricePurge> {
  return request<PricePurge>('/downstream/upload-settings/price/purges', { ...options, method: 'POST', operationId: 'submitDownstreamPricePurge', body })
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
  listDownstreamAccessApps: { params: ListDownstreamAccessAppsParams; body: undefined; data: AccessAppList }
  createDownstreamAccessApp: { params: undefined; body: AccessAppCreateRequest; data: AccessAppIssued }
  rotateDownstreamAccessSecret: { params: RotateDownstreamAccessSecretParams; body: AccessAppRotateRequest; data: AccessAppIssued }
  updateDownstreamAccessWhitelist: { params: UpdateDownstreamAccessWhitelistParams; body: AccessWhitelistRequest; data: AccessApp }
  disableDownstreamAccessApp: { params: DisableDownstreamAccessAppParams; body: undefined; data: AccessApp }
  enableDownstreamAccessApp: { params: EnableDownstreamAccessAppParams; body: undefined; data: AccessApp }
  listDownstreamAccessCallLogs: { params: ListDownstreamAccessCallLogsParams; body: undefined; data: AccessCallLogPage }
  listDownstreamUploadSettingGrains: { params: ListDownstreamUploadSettingGrainsParams; body: undefined; data: UploadSettingGrainList }
  listDownstreamUploadSettingGrainSwitches: { params: ListDownstreamUploadSettingGrainSwitchesParams; body: undefined; data: UploadSettingGrainSwitchPage }
  submitDownstreamUploadSettingGrainSwitch: { params: undefined; body: UploadSettingGrainSwitchRequest; data: UploadSettingGrainSwitch }
  cancelDownstreamUploadSettingGrainSwitch: { params: CancelDownstreamUploadSettingGrainSwitchParams; body: undefined; data: UploadSettingGrainSwitch }
  listDownstreamUploadSettingSpecWritings: { params: ListDownstreamUploadSettingSpecWritingsParams; body: undefined; data: UploadSettingSpecWritingList }
  listDownstreamUploadSettingSpecWritingChanges: { params: ListDownstreamUploadSettingSpecWritingChangesParams; body: undefined; data: UploadSettingSpecWritingChangePage }
  changeDownstreamUploadSettingSpecWriting: { params: undefined; body: UploadSettingSpecWritingChangeRequest; data: UploadSettingSpecWritingList }
  getDownstreamUploadRule: { params: GetDownstreamUploadRuleParams; body: undefined; data: UploadRuleOverview }
  listDownstreamUploadRuleDimensions: { params: ListDownstreamUploadRuleDimensionsParams; body: undefined; data: UploadRuleDimensions }
  putDownstreamUploadRuleDraft: { params: undefined; body: UploadRuleDraftRequest; data: UploadRuleVersion }
  trialDownstreamUploadRuleDraft: { params: undefined; body: UploadRuleTrialRequest; data: UploadRuleTrial }
  saveDownstreamUploadRuleDraft: { params: undefined; body: UploadRuleSaveRequest; data: UploadRuleVersion }
  listDownstreamUploadRuleVersions: { params: ListDownstreamUploadRuleVersionsParams; body: undefined; data: UploadRuleVersionPage }
  getDownstreamUploadRuleVersion: { params: GetDownstreamUploadRuleVersionParams; body: undefined; data: UploadRuleVersion }
  cancelDownstreamUploadRuleVersion: { params: CancelDownstreamUploadRuleVersionParams; body: undefined; data: UploadRuleVersion }
  rollbackDownstreamUploadRuleVersion: { params: RollbackDownstreamUploadRuleVersionParams; body: undefined; data: UploadRuleVersion }
  getDownstreamPriceUpload: { params: undefined; body: undefined; data: PriceUploadView }
  openDownstreamPriceUpload: { params: undefined; body: PriceUploadOpenRequest; data: PriceUploadView }
  closeDownstreamPriceUpload: { params: undefined; body: PriceUploadCloseRequest; data: PriceUploadCloseResult }
  changeDownstreamPriceUploadUsage: { params: undefined; body: PriceUploadUsageRequest; data: PriceUploadView }
  changeDownstreamPriceUploadScope: { params: undefined; body: PriceUploadScope; data: PriceUploadView }
  changeDownstreamPriceUploadDefaults: { params: undefined; body: PriceUploadDefaults; data: PriceUploadView }
  listDownstreamPriceUploadChanges: { params: ListDownstreamPriceUploadChangesParams; body: undefined; data: PriceUploadChangePage }
  listDownstreamPricePurges: { params: ListDownstreamPricePurgesParams; body: undefined; data: PricePurgePage }
  submitDownstreamPricePurge: { params: undefined; body: PricePurgeSubmitRequest; data: PricePurge }
}
