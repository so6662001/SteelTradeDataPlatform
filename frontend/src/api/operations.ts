/* 由契约生成，不要手改。
 * 来源：正式契约（contracts/openapi/sdp-biz-api.yaml、contracts/openapi/sdp-downstream-api.yaml）
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。
 * 这里是全部操作的清单，mock 层和测试用；页面发请求用各应用文件里的请求方法。 */
import type { Operations as SdpBizApi } from './sdp-biz-api'
import type { Operations as SdpDownstreamApi } from './sdp-downstream-api'

/** 每个操作的参数、请求体、成功时返回的 data，键是 operationId */
export type OperationTypes = SdpBizApi & SdpDownstreamApi

export type OperationId = keyof OperationTypes

export interface OperationMeta {
  /** 哪个后端应用的接口 */
  app: string
  method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  /** 契约里的完整地址 */
  path: string
  /** 成功时的 HTTP 状态 */
  status: number
  tags: readonly string[]
  summary: string
}

export const OPERATIONS: { readonly [K in OperationId]: OperationMeta } = {
  getSession: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/session', status: 200, tags: ['session'], summary: '取当前会话' },
  switchPortal: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/session/switch-portal', status: 200, tags: ['session'], summary: '显式切换身份' },
  listRegions: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/regions', status: 200, tags: [], summary: '行政区划列表' },
  getRegion: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/regions/{regionCode}', status: 200, tags: [], summary: '行政区划详情' },
  getRegionSummary: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/region-summary', status: 200, tags: [], summary: '行政区划概况' },
  previewRegionSync: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/region-sync/preview', status: 200, tags: [], summary: '同步行政区划：比对' },
  applyRegionSync: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/region-sync/apply', status: 200, tags: [], summary: '同步行政区划：生效' },
  listRegionSyncs: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/region-syncs', status: 200, tags: [], summary: '区划变更记录：同步批次' },
  listRegionSyncChanges: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/region-syncs/{syncId}/changes', status: 200, tags: [], summary: '区划变更记录：一个批次里的逐条变化' },
  listRegionChangeLogs: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/region-change-logs', status: 200, tags: [], summary: '地区与标准仓库的变更日志' },
  getWarehouseSummary: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/warehouse-summary', status: 200, tags: [], summary: '标准仓库概况' },
  listWarehouses: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/warehouses', status: 200, tags: [], summary: '标准仓库列表' },
  createWarehouse: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/warehouses', status: 200, tags: [], summary: '新增标准仓库' },
  getWarehouse: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/warehouses/{warehouseId}', status: 200, tags: [], summary: '标准仓库详情' },
  updateWarehouse: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/warehouses/{warehouseId}', status: 200, tags: [], summary: '修改标准仓库' },
  previewWarehouseMerge: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/warehouses/{warehouseId}/merge-preview', status: 200, tags: [], summary: '合并标准仓库：影响评估' },
  mergeWarehouse: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/warehouses/{warehouseId}/merge', status: 200, tags: [], summary: '合并标准仓库' },
  listNotifyEvents: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/notify/events', status: 200, tags: ['notify'], summary: '通知事件和它们的模板、通道设置' },
  saveNotifyTemplate: { app: 'sdp-biz-api', method: 'PUT', path: '/api/biz/admin/notify/events/{eventCode}/channels/{channel}', status: 200, tags: ['notify'], summary: '保存一个通知事件在一个通道上的模板和开关' },
  resetNotifyTemplate: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/notify/events/{eventCode}/channels/{channel}/reset', status: 200, tags: ['notify'], summary: '把一个通知事件在一个通道上的设置恢复成默认' },
  listNotifyInbox: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/notify/inbox', status: 200, tags: ['notify'], summary: '我的站内信' },
  getNotifyInboxUnreadCount: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/notify/inbox/unread-count', status: 200, tags: ['notify'], summary: '我有多少条未读的站内信' },
  markNotifyInboxRead: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/notify/inbox/read', status: 200, tags: ['notify'], summary: '把几条站内信标成已读' },
  markAllNotifyInboxRead: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/notify/inbox/read-all', status: 200, tags: ['notify'], summary: '把我的站内信全部标成已读' },
  listParamChangeTypes: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-change-types', status: 200, tags: ['params'], summary: '可复核的变更类型' },
  listParams: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/params', status: 200, tags: ['params'], summary: '平台参数和此刻生效的取值' },
  getParamObject: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-objects/current', status: 200, tags: ['params'], summary: '一个对象此刻生效的内容' },
  listParamVersions: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-objects/versions', status: 200, tags: ['params'], summary: '一个对象的历史版本' },
  listParamChanges: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-changes', status: 200, tags: ['params'], summary: '变更记录' },
  submitParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes', status: 200, tags: ['params'], summary: '提交变更' },
  getParamChange: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-changes/{changeId}', status: 200, tags: ['params'], summary: '一条变更的详情' },
  approveParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes/{changeId}/approve', status: 200, tags: ['params'], summary: '复核通过' },
  rejectParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes/{changeId}/reject', status: 200, tags: ['params'], summary: '复核驳回' },
  withdrawParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes/{changeId}/withdraw', status: 200, tags: ['params'], summary: '提交人撤回' },
  cancelParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes/{changeId}/cancel', status: 200, tags: ['params'], summary: '生效前撤销' },
  listAdminEnterprises: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/enterprises', status: 200, tags: [], summary: '平台运营后台 · 下游企业列表' },
  getAdminEnterprise: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/enterprises/{enterpriseId}', status: 200, tags: [], summary: '平台运营后台 · 下游企业详情' },
  listAdminBuyers: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/buyers', status: 200, tags: [], summary: '平台运营后台 · 购买主体列表' },
  getAdminBuyer: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/buyers/{buyerId}', status: 200, tags: [], summary: '平台运营后台 · 购买主体详情' },
  listCategories: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/categories', status: 200, tags: [], summary: '品类树：全部大类和品名' },
  getCategoryProduct: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/category-products/{productId}', status: 200, tags: [], summary: '一个品名的归属、计量和兼容性规则' },
  listCategoryTemplates: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/category-templates', status: 200, tags: [], summary: '统计维度模板' },
  listCategoryChangeLogs: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/category-change-logs', status: 200, tags: [], summary: '品类树的变更日志' },
  getEnterpriseOpsPanel: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/enterprises/{enterpriseId}/ops', status: 200, tags: [], summary: '平台运营后台 · 下游企业的状态管理、限流配额和关联企业' },
  listEnterpriseOpsStatusChanges: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/enterprises/{enterpriseId}/status-changes', status: 200, tags: [], summary: '平台运营后台 · 下游企业的板块状态变更记录' },
  pauseEnterpriseOpsSector: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/enterprises/{enterpriseId}/sector-status/pause', status: 200, tags: [], summary: '平台运营后台 · 暂停板块服务' },
  resumeEnterpriseOpsSector: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/enterprises/{enterpriseId}/sector-status/resume', status: 200, tags: [], summary: '平台运营后台 · 恢复为正常' },
  completeEnterpriseOpsExit: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/enterprises/{enterpriseId}/sector-status/complete-exit', status: 200, tags: [], summary: '平台运营后台 · 办理退出' },
  adjustEnterpriseOpsQuota: { app: 'sdp-biz-api', method: 'PUT', path: '/api/biz/admin/enterprises/{enterpriseId}/ingest-quota', status: 200, tags: [], summary: '平台运营后台 · 调整限流配额' },
  registerEnterpriseOpsAffiliation: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/enterprises/{enterpriseId}/affiliation', status: 200, tags: [], summary: '平台运营后台 · 给一家下游企业登记关联关系' },
  registerEnterpriseOpsAffiliate: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/buyers/{buyerId}/affiliates', status: 200, tags: [], summary: '平台运营后台 · 给一个购买主体新增关联企业' },
  confirmEnterpriseOpsAffiliation: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/affiliations/{memberId}/confirm', status: 200, tags: [], summary: '平台运营后台 · 复核通过关联企业登记' },
  rejectEnterpriseOpsAffiliation: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/affiliations/{memberId}/reject', status: 200, tags: [], summary: '平台运营后台 · 复核不通过关联企业登记' },
  removeEnterpriseOpsAffiliation: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/affiliations/{memberId}/remove', status: 200, tags: [], summary: '平台运营后台 · 解除关联关系' },
  listAdminAdmissions: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/admissions', status: 200, tags: [], summary: '平台运营后台 · 下游准入申请列表' },
  getAdminAdmission: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/admissions/{applicationId}', status: 200, tags: [], summary: '平台运营后台 · 下游准入申请详情' },
  reviewAdminAdmission: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/admissions/{applicationId}/review', status: 200, tags: [], summary: '平台运营后台 · 审核下游准入申请' },
  reopenAdminAdmission: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/admissions/{applicationId}/reopen', status: 200, tags: [], summary: '平台运营后台 · 把暂缓的准入申请放回待审核' },
  notifyAdminAdmissionScopeOpened: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/admissions/{applicationId}/scope-notice', status: 200, tags: [], summary: '平台运营后台 · 通知一家登记意向的企业可以接入' },
  notifyAdminAdmissionScopeOpenedByCategories: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/admission-scope-notices', status: 200, tags: [], summary: '平台运营后台 · 受理范围扩大后批量通知' },
  getAdminEnterpriseOnboarding: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/enterprises/{enterpriseId}/onboarding', status: 200, tags: [], summary: '平台运营后台 · 一家下游企业的入驻进度和协议签署记录' },
  listDimensionTemplates: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/dimension-templates', status: 200, tags: [], summary: '五个统计维度模板的维度定义和披露层级路径' },
  getDimensionProduct: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/dimension-products/{productId}', status: 200, tags: [], summary: '一个品名各维度的标准取值、别名、分段和理论重量' },
  getDimensionNormRules: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/dimension-norm-rules', status: 200, tags: [], summary: '规格归一的规则' },
  tryDimensionNorm: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/dimension-trial', status: 200, tags: [], summary: '归一试算' },
  listDimensionChangeLogs: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/dimension-change-logs', status: 200, tags: [], summary: '取值表、分段和归一规则的变更日志' },
  listMaterialGrades: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/material-grades', status: 200, tags: [], summary: '材质牌号与别名：全部牌号' },
  listProductMaterialGrades: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/category-products/{productId}/material-grades', status: 200, tags: [], summary: '材质牌号与别名：一个品名用到的牌号' },
  listMillBrands: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/mill-brands', status: 200, tags: [], summary: '生产厂家与品牌：品牌列表' },
  listMaterialChangeLogs: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/material-change-logs', status: 200, tags: [], summary: '材质牌号、生产厂家与品牌的变更日志' },
  listAdminListings: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/listings', status: 200, tags: [], summary: '平台运营后台 · 下游企业的上架情况列表' },
  getAdminListing: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/listings/{enterpriseId}', status: 200, tags: [], summary: '平台运营后台 · 一家下游企业的上架情况' },
  reviewAdminListing: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/listings/{enterpriseId}/review', status: 200, tags: [], summary: '平台运营后台 · 上架审核' },
  delistAdminListing: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/listings/{enterpriseId}/delist', status: 200, tags: [], summary: '平台运营后台 · 从名录下架' },
  listAdminListingChanges: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/listings/{enterpriseId}/changes', status: 200, tags: [], summary: '平台运营后台 · 一家下游企业上架方式与画像的变更记录' },
  listAdminListingAnonymousCodes: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/listings/{enterpriseId}/anonymous-codes', status: 200, tags: [], summary: '平台运营后台 · 一家下游企业在各生产厂家那里的匿名编号' },
  listAdminDeclarationChecks: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/declaration-checks', status: 200, tags: [], summary: '平台运营后台 · 经营大类申报核对的结果' },
  remindAdminDeclarationCheck: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/declaration-checks/{enterpriseId}/remind', status: 200, tags: [], summary: '平台运营后台 · 提醒企业核对经营大类申报' },
  explainAdminDeclarationCheck: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/declaration-checks/{enterpriseId}/explain', status: 200, tags: [], summary: '平台运营后台 · 记录企业对申报不符的说明' },
  listDownstreamAdmissionCategoryOptions: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/admission/category-options', status: 200, tags: [], summary: '下游经销端 · 准入申请可以申报的经营大类' },
  getDownstreamAdmission: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/admission', status: 200, tags: [], summary: '下游经销端 · 本企业的准入申请' },
  submitDownstreamAdmission: { app: 'sdp-downstream-api', method: 'POST', path: '/api/downstream/admission/submit', status: 200, tags: [], summary: '下游经销端 · 提交准入申请' },
  getDownstreamAgreement: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/agreements/current', status: 200, tags: [], summary: '下游经销端 · 现行的协议和本企业的确认情况' },
  confirmDownstreamAgreement: { app: 'sdp-downstream-api', method: 'POST', path: '/api/downstream/agreements/confirm', status: 200, tags: [], summary: '下游经销端 · 在线确认协议' },
  getDownstreamOnboarding: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/onboarding', status: 200, tags: [], summary: '下游经销端 · 本企业的入驻进度' },
  getDownstreamListing: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/listing', status: 200, tags: [], summary: '下游经销端 · 本企业的上架状态、上架方式和画像' },
  getDownstreamListingOptions: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/listing/options', status: 200, tags: [], summary: '下游经销端 · 填写画像时的可选项' },
  listDownstreamListingRegions: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/listing/regions', status: 200, tags: [], summary: '下游经销端 · 所在地的省、市' },
  listDownstreamListingTargetOptions: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/listing/target-options', status: 200, tags: [], summary: '下游经销端 · “只对指定厂家可见”可以选的厂家' },
  applyDownstreamListing: { app: 'sdp-downstream-api', method: 'POST', path: '/api/downstream/listing/apply', status: 200, tags: [], summary: '下游经销端 · 申请上架' },
  changeDownstreamListingMode: { app: 'sdp-downstream-api', method: 'POST', path: '/api/downstream/listing/mode', status: 200, tags: [], summary: '下游经销端 · 变更上架方式' },
  confirmDownstreamListingProfile: { app: 'sdp-downstream-api', method: 'POST', path: '/api/downstream/listing/profile', status: 200, tags: [], summary: '下游经销端 · 修改并重新确认画像' },
  listDownstreamListingChanges: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/listing/changes', status: 200, tags: [], summary: '下游经销端 · 上架方式与画像的变更记录' },
}
