/* 由契约生成，不要手改。
 * 来源：contracts/openapi/sdp-upstream-api.yaml
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。 */
import { request, type ApiCallOptions } from '@/request'

/**
 * 厂家资格的状态（PRD 04 的 SM-01）。NONE 未申请，PENDING_FIRST 待初审，SUPPLEMENT 待补充，PENDING_SECOND 待复核，
 * REJECTED 已驳回，APPROVED 已通过，SUSPENDED 已暂停，EXPIRED 已到期，REVOKED 已撤销
 */
export type QualificationStatus = 'NONE' | 'PENDING_FIRST' | 'SUPPLEMENT' | 'PENDING_SECOND' | 'REJECTED' | 'APPROVED' | 'SUSPENDED' | 'EXPIRED' | 'REVOKED'

/**
 * 一份申请（首次申请或到期复核）的状态。PENDING_FIRST 待初审，SUPPLEMENT 待补充，PENDING_SECOND 待复核，
 * APPROVED 已通过，REJECTED 已驳回
 */
export type QualificationApplicationStatus = 'PENDING_FIRST' | 'SUPPLEMENT' | 'PENDING_SECOND' | 'APPROVED' | 'REJECTED'

/** 申请的种类。FIRST 首次申请（含驳回、撤销后重新申请），RENEWAL 到期复核，CHANGE 资格变更（增加资格大类，随可见范围变更单走） */
export type QualificationApplicationType = 'FIRST' | 'RENEWAL' | 'CHANGE'

/** 一个申报的大类的审核结论。REGISTER 登记，NOT_REGISTER 不登记 */
export type QualificationCategoryDecision = 'REGISTER' | 'NOT_REGISTER'

/** 一份证明材料核对的结论。MATCHED 相符，UNMATCHED 不符 */
export type QualificationMaterialVerdict = 'MATCHED' | 'UNMATCHED'

/**
 * 品牌归属证明的种类。TRADEMARK_CERTIFICATE 商标注册证，TRADEMARK_LICENSE 商标授权文件，
 * QUALITY_CERTIFICATE 质量证明书或合格证样本
 */
export type QualificationBrandProofType = 'TRADEMARK_CERTIFICATE' | 'TRADEMARK_LICENSE' | 'QUALITY_CERTIFICATE'

/**
 * 材料清单的一项适用于哪些大类。ALL 全部品类（一份申请交一份），STEEL_EACH 钢材各大类（每个申报的钢材大类各交一份），
 * NON_STEEL_EACH 非钢材各大类
 */
export type QualificationMaterialScope = 'ALL' | 'STEEL_EACH' | 'NON_STEEL_EACH'

/** 材料清单的一项要不要交。REQUIRED 必传，ANY_OF_GROUP 同组任选其一 */
export type QualificationMaterialRequirement = 'REQUIRED' | 'ANY_OF_GROUP'

/**
 * 审核与变更记录是哪一步。SUBMIT 提交，FIRST_REVIEW 初审，SECOND_REVIEW 复核，RENEWAL_START 发起到期复核，SUSPEND 暂停，
 * RESUME 恢复，EXPIRE 到期，REVOKE_PROPOSE 提出撤销，REVOKE_DECLINE 不同意撤销，REVOKE 撤销
 */
export type QualificationRecordStep = 'SUBMIT' | 'FIRST_REVIEW' | 'SECOND_REVIEW' | 'RENEWAL_START' | 'SUSPEND' | 'RESUME' | 'EXPIRE' | 'REVOKE_PROPOSE' | 'REVOKE_DECLINE' | 'REVOKE'

/** 审核的结论。PASS 通过，REJECT 驳回，SUPPLEMENT 要求补充，RETURN 退回初审（只有复核能用） */
export type QualificationReviewResult = 'PASS' | 'REJECT' | 'SUPPLEMENT' | 'RETURN'

/** 这一步是谁做的。ENTERPRISE_ADMIN 企业管理员，OPERATOR 运营，SCHEDULER 调度任务 */
export type QualificationActor = 'ENTERPRISE_ADMIN' | 'OPERATOR' | 'SCHEDULER'

/**
 * 暂停、撤销的原因。MATERIAL_EXPIRED 材料过期，PRODUCTION_STOPPED 已停产，FALSE_DECLARATION 申报不实，
 * SCOPE_CHANGED 经营范围变更不再生产，OTHER 其他
 */
export type QualificationSuspendReason = 'MATERIAL_EXPIRED' | 'PRODUCTION_STOPPED' | 'FALSE_DECLARATION' | 'SCOPE_CHANGED' | 'OTHER'

/**
 * 厂家现在按“提交”是在做什么。FIRST 第一次提交申请，SUPPLEMENT 补充以后重新提交，REAPPLY 驳回、撤销以后重新申请，
 * RENEWAL 提交到期复核的材料
 */
export type QualificationSubmitKind = 'FIRST' | 'SUPPLEMENT' | 'REAPPLY' | 'RENEWAL'

/** 一个品名 */
export interface QualificationProduct {
  /** 品名标识 */
  productId: string
  /** 品名；品类树里已经没有时就是标识本身 */
  name: string
  /** 现在是不是启用 */
  enabled: boolean
}

/** 可以申报的一个资格大类和它下面可以选的自产品名 */
export interface QualificationCategoryOption {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称 */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 现在在不在受理范围内 */
  accepted: boolean
  /** 这个大类下的品名 */
  products: QualificationProduct[]
}

/** 材料清单的一项（按资格品类配置的证明材料） */
export interface QualificationMaterialItem {
  /** 清单项标识 */
  itemId: string
  scope: QualificationMaterialScope
  /** 材料名称 */
  name: string
  /** 审核要点；没有写是空串 */
  checkPoint: string
  requirement: QualificationMaterialRequirement
  /** “同组任选其一”的组名；同一个适用范围里组名相同的项交一份就行 */
  groupName?: string
  /** 是不是启用 */
  enabled: boolean
  /** 排列的先后 */
  sortNo: number
  /** 行版本；修改时带回来，别人改过了就拒绝 */
  rowVersion: number
}

/** 登记着的一个资格大类 */
export interface QualificationRegisteredCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称；品类树里已经没有这个编码时就是编码本身 */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 核实的自产品名 */
  products: QualificationProduct[]
  /** 从哪天起有效 */
  validFrom: string
  /** 有效期至 */
  validTo: string
}

/** 申请里申报的一个资格大类和审核的结论 */
export interface QualificationDeclaredCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称；品类树里已经没有这个编码时就是编码本身 */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 现在在不在受理范围内 */
  accepted: boolean
  /** 申报的自产品名 */
  declaredProducts: QualificationProduct[]
  decision?: QualificationCategoryDecision
  /** 初审核实的自产品名；还没有初审时是空的 */
  verifiedProducts: QualificationProduct[]
}

/** 申报的一个自有品牌 */
export interface QualificationBrand {
  /** 品牌行标识 */
  brandId: string
  /** 品牌名称 */
  name: string
  /** 适用的资格大类的编码 */
  categoryCodes: string[]
  proofType: QualificationBrandProofType
  /** 品牌的别名、简称 */
  aliases: string[]
  /** 初审的结论：关联（true）还是不关联（false）；还没有初审时没有 */
  linkDecision?: boolean
  /** 现在是不是登记在这家厂家名下 */
  registered: boolean
}

/** 申请里的一份证明材料 */
export interface QualificationApplicationMaterial {
  /** 材料标识 */
  materialId: string
  /** 文件名 */
  fileName: string
  /** 文件类型 */
  contentType: string
  /** 大小，字节 */
  sizeBytes: number
  /** 上传的时间 */
  uploadedAt: string
  /** 对应材料清单的哪一项 */
  itemId: string
  /** 分大类的清单项对应哪个申报的大类 */
  categoryCode?: string
  verdict?: QualificationMaterialVerdict
}

/** 一份资格申请（首次申请或到期复核）连同最近一次提交申报的内容 */
export interface QualificationApplication {
  /** 申请标识 */
  applicationId: string
  /** 申请编号 */
  applicationNo: string
  type: QualificationApplicationType
  status: QualificationApplicationStatus
  /** 申报的大类里有没有钢材 */
  hasSteel: boolean
  /** 申报的大类里有没有非钢材 */
  hasNonSteel: boolean
  /** 这是第几次提交（补充以后重新提交加一） */
  submitSeq: number
  /** 最近一次提交的人 */
  submittedByName: string
  /** 第一次提交的时间 */
  firstSubmittedAt: string
  /** 最近一次提交的时间 */
  submittedAt: string
  /** 最近一次提交申报的资格大类 */
  categories: QualificationDeclaredCategory[]
  /** 最近一次提交申报的自有品牌 */
  brands: QualificationBrand[]
  /** 最近一次提交的证明材料 */
  materials: QualificationApplicationMaterial[]
  /** 申报的集团关联企业名称 */
  affiliates: string[]
  /** 最近一次审核写的依据（驳回的理由、要补充的内容） */
  reviewNote?: string
  /** 初审拟定、复核通过时生效的有效期至 */
  grantedValidTo?: string
  /** 有了结论（通过、驳回）的时间 */
  decidedAt?: string
}

/** 一条审核与变更记录 */
export interface QualificationRecord {
  /** 记录标识 */
  recordId: string
  step: QualificationRecordStep
  /** 是不是到期复核里的一步 */
  renewal: boolean
  result?: QualificationReviewResult
  fromStatus: QualificationStatus
  toStatus: QualificationStatus
  actor: QualificationActor
  reasonCode?: QualificationSuspendReason
  /** 依据、理由 */
  basis?: string
  /** 时间 */
  createdAt: string
}

/** 本企业的厂家资格现在的样子 */
export interface QualificationMine {
  status: QualificationStatus
  /** 按现在的状态企业管理员能不能提交 */
  canSubmit: boolean
  submitKind?: QualificationSubmitKind
  /** 资格标识；没有申请过时没有 */
  qualificationId?: string
  /** 登记的资格大类里有没有钢材 */
  hasSteel: boolean
  /** 登记的资格大类里有没有非钢材 */
  hasNonSteel: boolean
  /** 资格从哪天起有效 */
  validFrom?: string
  /** 有效期至 */
  validTo?: string
  /** 离有效期至还有几天，过了是负数；没有有效期时没有 */
  remainingDays?: number
  /** 到期前几天各提醒一次 */
  remindDays: number[]
  reasonCode?: QualificationSuspendReason
  /** 现在这个状态的说明（暂停、撤销的依据等） */
  statusNote?: string
  /** 登记的集团关联企业名称 */
  affiliates: string[]
  /** 现在登记着的资格大类；没有通过过是空的 */
  categories: QualificationRegisteredCategory[]
  /** 现在登记的品牌 */
  brands: QualificationBrand[]
  application?: QualificationApplication
  /** 审核与变更记录，新的在前 */
  records: QualificationRecord[]
}

/** 申报时的可选项 */
export interface QualificationOptions {
  /** 可以申报的资格大类 */
  categories: QualificationCategoryOption[]
  /** 材料清单里启用的项 */
  items: QualificationMaterialItem[]
  /** 一份材料最大多少字节 */
  materialMaxBytes: number
  /** 可以上传的文件类型 */
  materialContentTypes: string[]
}

/** 上传好的一份证明材料 */
export interface QualificationMaterialFile {
  /** 材料标识，提交申请时用 */
  materialId: string
  /** 文件名 */
  fileName: string
  /** 文件类型 */
  contentType: string
  /** 大小，字节 */
  sizeBytes: number
  /** 上传的时间 */
  uploadedAt: string
}

/** 上传一份证明材料。文件内容用 Base64 放在请求里 */
export interface QualificationMaterialUploadRequest {
  /** 文件名 */
  fileName: string
  /** 文件类型，例如 application/pdf */
  contentType: string
  /** 文件内容的 Base64 */
  contentBase64: string
}

/** 申报的一个资格大类 */
export interface QualificationSubmitCategory {
  /** 大类编码 */
  categoryCode: string
  /** 自产品名的标识 */
  productIds?: string[]
}

/** 申报的一个自有品牌 */
export interface QualificationSubmitBrand {
  /** 品牌名称 */
  name: string
  /** 适用的资格大类的编码 */
  categoryCodes?: string[]
  proofType?: QualificationBrandProofType
  /** 别名、简称 */
  aliases?: string[]
}

/** 一份证明材料用在哪里 */
export interface QualificationSubmitMaterial {
  /** 上传时拿到的材料标识 */
  materialId: string
  /** 对应材料清单的哪一项 */
  itemId: string
  /** 分大类的清单项要指明是哪个申报的大类 */
  categoryCode?: string
}

/** 提交资格申请（首次申请、补充、重新申请、到期复核都用它） */
export interface QualificationSubmitRequest {
  /** 申报的资格大类，至少一个 */
  categories: QualificationSubmitCategory[]
  /** 自有品牌 */
  brands?: QualificationSubmitBrand[]
  /** 证明材料 */
  materials?: QualificationSubmitMaterial[]
  /** 集团关联企业的名称，一家一项 */
  affiliates?: string[]
  /** 有没有勾选承诺；没有勾选不能提交 */
  committed: boolean
}

/** 可见范围变更单的状态（PRD 04 的 SM-02）。PENDING_QUALIFICATION 待资格审核，PENDING_REVIEW 待复核，PENDING_EFFECTIVE 待生效，EXECUTED 已执行，REJECTED 已驳回，WITHDRAWN 已撤回 */
export type ScopeChangeStatus = 'PENDING_QUALIFICATION' | 'PENDING_REVIEW' | 'PENDING_EFFECTIVE' | 'EXECUTED' | 'REJECTED' | 'WITHDRAWN'

/** 变更类型。ADD 增加资格大类，REDUCE 减少资格大类 */
export type ScopeChangeType = 'ADD' | 'REDUCE'

/** 谁发起的。MILL 厂家的企业管理员，OPERATOR 平台运营 */
export type ScopeChangeOrigin = 'MILL' | 'OPERATOR'

/** 受影响的内容（UP-117、OP-26）。数字按提交时的情况统计，随变更单保存；available 是 false 时四个数都是 null：数据池、导出、定时任务、查询方案的来源还没有接入 */
export interface ScopeChangeImpact {
  /** 四个数有没有来源 */
  available: boolean
  /** 只因这些大类进入数据池的企业数 */
  poolEnterprises: number | null
  /** 内容含这些大类的导出文件数 */
  exportFiles: number | null
  /** 含这些大类的定时发送和拉取任务数 */
  scheduledTasks: number | null
  /** 涉及这些大类的查询方案数 */
  queryPlans: number | null
}

/** 变更单涉及的一个资格大类 */
export interface ScopeChangeCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称 */
  categoryName: string
  /** 是不是钢材 */
  steel: boolean
  /** 自产的品名的标识。增加：资格审核通过以前是申报的，通过以后是核实的；减少：现在登记着的 */
  productIds: string[]
  /** 自产的品名的名称，和 productIds 一一对应 */
  productNames: string[]
  impact?: ScopeChangeImpact
}

/** 一张可见范围变更单（厂家看到的样子） */
export interface ScopeChangeView {
  /** 变更单标识 */
  changeId: string
  /** 给人看的变更单编号 */
  changeNo: string
  type: ScopeChangeType
  origin: ScopeChangeOrigin
  status: ScopeChangeStatus
  /** 涉及的资格大类 */
  categories: ScopeChangeCategory[]
  /** 发起时写的原因；没有写的不带 */
  reason?: string
  impact?: ScopeChangeImpact
  /** 生效日；还没有定的不带 */
  effectiveDate?: string
  /** 增加的变更单：对应的“资格变更”申请的编号 */
  applicationNo?: string
  /** 发起的时间 */
  submittedAt: string
  /** 发起的人；运营发起的不带 */
  submittedByName?: string
  /** 复核的时间 */
  reviewedAt?: string
  /** 驳回的原因 */
  reviewNote?: string
  /** 执行的时间 */
  executedAt?: string
  /** 现在能不能由本企业撤回（本企业发起、在待复核） */
  withdrawable: boolean
}

/** 本企业的变更单 */
export interface ScopeChangeMine {
  /** 新的在前，最多 50 张 */
  items: ScopeChangeView[]
}

/** 要去掉哪些资格大类 */
export interface ScopeChangeReducePreviewRequest {
  /** 要去掉的大类的编码 */
  categoryCodes: string[]
}

/** 减少资格大类受影响的内容 */
export interface ScopeChangeImpactPreview {
  /** 逐个大类，各带自己的 impact */
  categories: ScopeChangeCategory[]
  total: ScopeChangeImpact
}

/** 减少资格大类的变更 */
export interface ScopeChangeReduceRequest {
  /** 要去掉的大类的编码 */
  categoryCodes: string[]
  /** 原因，如“冷轧产线已停产” */
  reason?: string
  /** 已经看过受影响的内容并确认；不是 true 不能提交 */
  impactConfirmed: boolean
}

/** 要增加的一个资格大类 */
export interface ScopeChangeAddCategory {
  /** 大类编码 */
  categoryCode: string
  /** 这个大类里本厂自己生产的品名 */
  productIds: string[]
}

/** 一份自产证明用在哪里 */
export interface ScopeChangeAddMaterial {
  /** 上传材料时拿到的材料标识 */
  materialId: string
  /** 对应材料清单的哪一项（分大类的项） */
  itemId: string
  /** 证明的是哪个要增加的大类 */
  categoryCode: string
}

/** 增加资格大类的申请 */
export interface ScopeChangeAddRequest {
  /** 要增加的大类，不能是已经登记着的 */
  categories: ScopeChangeAddCategory[]
  /** 各大类的自产证明 */
  materials: ScopeChangeAddMaterial[]
  /** 说明 */
  reason?: string
  /** 承诺内容和材料真实有效；不是 true 不能提交 */
  committed: boolean
}

/**
 * 上游厂家端 · 本企业的厂家资格。GET /api/upstream/qualification
 *
 * 本企业的厂家资格（SM-01）现在的样子：状态、有效期、登记的资格大类和品牌、最近一份申请和申报的内容、审核与变更记录。
 * 没有申请过时 status 是 NONE。没有取得资格的企业也能调（资格认证不受资格前置的限制）。
 * 要“厂家资格认证”的查看权限（上游五种角色都有）。
 */
export function getUpstreamQualification(options?: ApiCallOptions): Promise<QualificationMine> {
  return request<QualificationMine>('/upstream/qualification', { ...options, method: 'GET', operationId: 'getUpstreamQualification' })
}

/**
 * 上游厂家端 · 申报厂家资格时的可选项。GET /api/upstream/qualification/options
 *
 * 可以申报的资格大类和各自可以选的自产品名（UP-113），材料清单里启用的项，上传材料的大小上限和可以用的文件类型。
 * 要“厂家资格认证”的查看权限。
 */
export function getUpstreamQualificationOptions(options?: ApiCallOptions): Promise<QualificationOptions> {
  return request<QualificationOptions>('/upstream/qualification/options', { ...options, method: 'GET', operationId: 'getUpstreamQualificationOptions' })
}

/**
 * 上游厂家端 · 上传一份证明材料。POST /api/upstream/qualification/materials
 *
 * 上传一份证明材料，拿到材料标识，提交申请时指明它对应材料清单的哪一项。文件内容用 Base64 放在请求里。
 * 只有企业管理员能上传。材料只有本企业和审核的运营能看。
 */
export function uploadUpstreamQualificationMaterial(body: QualificationMaterialUploadRequest, options?: ApiCallOptions): Promise<QualificationMaterialFile> {
  return request<QualificationMaterialFile>('/upstream/qualification/materials', { ...options, method: 'POST', operationId: 'uploadUpstreamQualificationMaterial', body })
}

/**
 * 上游厂家端 · 提交厂家资格申请。POST /api/upstream/qualification/submit
 *
 * 提交本企业的资格申请，提交以后是“待初审”（SM-01）。只有企业管理员能提交。
 * 能提交的时候：还没有申请过；运营要求补充（待补充）；被驳回、被撤销以后重新申请；运营发起了到期复核、等企业交材料。
 * 待初审、待复核、已暂停的不能提交。资格大类至少申报一个，每个大类至少选一个自产品名；
 * 材料清单里必传的项都要有材料；必须勾选承诺。企业名称取自货袋子的企业认证，不用填。
 */
export function submitUpstreamQualification(body: QualificationSubmitRequest, options?: ApiCallOptions): Promise<QualificationMine> {
  return request<QualificationMine>('/upstream/qualification/submit', { ...options, method: 'POST', operationId: 'submitUpstreamQualification', body })
}

/**
 * 上游厂家端 · 本企业的资格品类变更。GET /api/upstream/scope-changes
 *
 * 本企业提交过的增加、减少资格大类的变更单（SM-02），新的在前，最多 50 张。企业取自登录态。
 * 要“厂家资格认证”的查看权限。这一组五个接口都要本企业现在有有效的厂家资格，没有时报 3750。
 */
export function listUpstreamScopeChanges(options?: ApiCallOptions): Promise<ScopeChangeMine> {
  return request<ScopeChangeMine>('/upstream/scope-changes', { ...options, method: 'GET', operationId: 'listUpstreamScopeChanges' })
}

/**
 * 上游厂家端 · 减少资格大类之前看受影响的内容。POST /api/upstream/scope-changes/reduce-preview
 *
 * 提交减少资格大类的变更之前，先看受影响的内容（UP-117）：逐个大类给出只因它入池的企业数、含它的导出文件数、定时任务数、查询方案数。只算不存。只有企业管理员能调。
 */
export function previewUpstreamScopeReduce(body: ScopeChangeReducePreviewRequest, options?: ApiCallOptions): Promise<ScopeChangeImpactPreview> {
  return request<ScopeChangeImpactPreview>('/upstream/scope-changes/reduce-preview', { ...options, method: 'POST', operationId: 'previewUpstreamScopeReduce', body })
}

/**
 * 上游厂家端 · 提交减少资格大类的变更。POST /api/upstream/scope-changes/reduce
 *
 * 提交以后变更单是“待复核”（SM-02），由平台运营复核并确定生效日；生效以前按原来的资格继续使用。
 * 提交以前必须先看过受影响的内容并确认（impactConfirmed 为 true）。不能把资格大类全部去掉。只有企业管理员能提交。
 */
export function submitUpstreamScopeReduce(body: ScopeChangeReduceRequest, options?: ApiCallOptions): Promise<ScopeChangeView> {
  return request<ScopeChangeView>('/upstream/scope-changes/reduce', { ...options, method: 'POST', operationId: 'submitUpstreamScopeReduce', body })
}

/**
 * 上游厂家端 · 申请增加资格大类。POST /api/upstream/scope-changes/add
 *
 * 申请增加资格大类（UP-113、UP-117）：逐个大类选自产的品名、交自产证明（先用上传材料的接口拿到材料标识）。
 * 提交以后变更单是“待资格审核”（SM-02），同时生成一份“资格变更”的资格申请，由平台运营初审、复核；资格审核通过以后变更单进入“待复核”，复核通过并到生效日以后新大类才可以查看。只有企业管理员能提交。
 */
export function submitUpstreamScopeAdd(body: ScopeChangeAddRequest, options?: ApiCallOptions): Promise<ScopeChangeView> {
  return request<ScopeChangeView>('/upstream/scope-changes/add', { ...options, method: 'POST', operationId: 'submitUpstreamScopeAdd', body })
}

/** withdrawUpstreamScopeChange 的参数 */
export interface WithdrawUpstreamScopeChangeParams {
  /** 变更单标识 */
  changeId: string
}

/**
 * 上游厂家端 · 撤回变更。POST /api/upstream/scope-changes/{changeId}/withdraw
 *
 * 发起的企业在复核以前撤回变更单（SM-02“待复核 → 已撤回”），资格保持不变。只有企业管理员能撤回，只能撤回本企业自己发起的；待资格审核、待生效的不能撤回。
 */
export function withdrawUpstreamScopeChange(params: WithdrawUpstreamScopeChangeParams, options?: ApiCallOptions): Promise<ScopeChangeView> {
  return request<ScopeChangeView>(`/upstream/scope-changes/${encodeURIComponent(String(params.changeId))}/withdraw`, { ...options, method: 'POST', operationId: 'withdrawUpstreamScopeChange', pathParams: { changeId: String(params.changeId) } })
}

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  getUpstreamQualification: { params: undefined; body: undefined; data: QualificationMine }
  getUpstreamQualificationOptions: { params: undefined; body: undefined; data: QualificationOptions }
  uploadUpstreamQualificationMaterial: { params: undefined; body: QualificationMaterialUploadRequest; data: QualificationMaterialFile }
  submitUpstreamQualification: { params: undefined; body: QualificationSubmitRequest; data: QualificationMine }
  listUpstreamScopeChanges: { params: undefined; body: undefined; data: ScopeChangeMine }
  previewUpstreamScopeReduce: { params: undefined; body: ScopeChangeReducePreviewRequest; data: ScopeChangeImpactPreview }
  submitUpstreamScopeReduce: { params: undefined; body: ScopeChangeReduceRequest; data: ScopeChangeView }
  submitUpstreamScopeAdd: { params: undefined; body: ScopeChangeAddRequest; data: ScopeChangeView }
  withdrawUpstreamScopeChange: { params: WithdrawUpstreamScopeChangeParams; body: undefined; data: ScopeChangeView }
}
