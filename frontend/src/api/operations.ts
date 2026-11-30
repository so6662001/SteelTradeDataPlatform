/* 由契约生成，不要手改。
 * 来源：正式契约（contracts/openapi/sdp-biz-api.yaml、contracts/openapi/sdp-downstream-api.yaml、contracts/openapi/sdp-upstream-api.yaml）
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。
 * 这里是全部操作的清单，mock 层和测试用；页面发请求用各应用文件里的请求方法。 */
import type { Operations as SdpBizApi } from './sdp-biz-api'
import type { Operations as SdpDownstreamApi } from './sdp-downstream-api'
import type { Operations as SdpUpstreamApi } from './sdp-upstream-api'

/** 每个操作的参数、请求体、成功时返回的 data，键是 operationId */
export type OperationTypes = SdpBizApi & SdpDownstreamApi & SdpUpstreamApi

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
  listAdminQualificationApplications: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualification-applications', status: 200, tags: [], summary: '平台运营后台 · 厂家资格申请列表' },
  getAdminQualificationApplication: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualification-applications/{applicationId}', status: 200, tags: [], summary: '平台运营后台 · 厂家资格申请详情' },
  getAdminQualificationMaterialLink: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualification-applications/{applicationId}/materials/{materialId}/link', status: 200, tags: [], summary: '平台运营后台 · 看一份证明材料' },
  firstReviewAdminQualificationApplication: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualification-applications/{applicationId}/first-review', status: 200, tags: [], summary: '平台运营后台 · 初审厂家资格申请' },
  secondReviewAdminQualificationApplication: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualification-applications/{applicationId}/second-review', status: 200, tags: [], summary: '平台运营后台 · 复核厂家资格申请' },
  listAdminQualifications: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualifications', status: 200, tags: [], summary: '平台运营后台 · 到期复核与资格状态' },
  getAdminQualification: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualifications/{qualificationId}', status: 200, tags: [], summary: '平台运营后台 · 一份厂家资格' },
  startAdminQualificationRenewal: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualifications/{qualificationId}/renewal', status: 200, tags: [], summary: '平台运营后台 · 发起到期复核' },
  suspendAdminQualification: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualifications/{qualificationId}/suspend', status: 200, tags: [], summary: '平台运营后台 · 暂停厂家资格' },
  resumeAdminQualification: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualifications/{qualificationId}/resume', status: 200, tags: [], summary: '平台运营后台 · 恢复厂家资格' },
  proposeAdminQualificationRevoke: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualifications/{qualificationId}/revoke-proposal', status: 200, tags: [], summary: '平台运营后台 · 提出撤销厂家资格' },
  decideAdminQualificationRevoke: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualifications/{qualificationId}/revoke-decision', status: 200, tags: [], summary: '平台运营后台 · 确认或者不同意撤销厂家资格' },
  listAdminQualificationRecords: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualification-records', status: 200, tags: [], summary: '平台运营后台 · 厂家资格的审核记录' },
  getAdminQualificationOverview: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualification-overview', status: 200, tags: [], summary: '平台运营后台 · 厂家资格审核的指标卡' },
  getAdminQualificationStats: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualification-stats', status: 200, tags: [], summary: '平台运营后台 · 按资格品类的统计' },
  listAdminQualificationMaterialItems: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/qualification-material-items', status: 200, tags: [], summary: '平台运营后台 · 资格材料清单' },
  createAdminQualificationMaterialItem: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualification-material-items', status: 200, tags: [], summary: '平台运营后台 · 新增一项资格材料' },
  updateAdminQualificationMaterialItem: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/qualification-material-items/{itemId}', status: 200, tags: [], summary: '平台运营后台 · 修改一项资格材料' },
  listDownstreamAdmissionCategoryOptions: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/admission/category-options', status: 200, tags: [], summary: '下游经销端 · 准入申请可以申报的经营大类' },
  getDownstreamAdmission: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/admission', status: 200, tags: [], summary: '下游经销端 · 本企业的准入申请' },
  submitDownstreamAdmission: { app: 'sdp-downstream-api', method: 'POST', path: '/api/downstream/admission/submit', status: 200, tags: [], summary: '下游经销端 · 提交准入申请' },
  getDownstreamAgreement: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/agreements/current', status: 200, tags: [], summary: '下游经销端 · 现行的协议和本企业的确认情况' },
  confirmDownstreamAgreement: { app: 'sdp-downstream-api', method: 'POST', path: '/api/downstream/agreements/confirm', status: 200, tags: [], summary: '下游经销端 · 在线确认协议' },
  getDownstreamOnboarding: { app: 'sdp-downstream-api', method: 'GET', path: '/api/downstream/onboarding', status: 200, tags: [], summary: '下游经销端 · 本企业的入驻进度' },
  getUpstreamQualification: { app: 'sdp-upstream-api', method: 'GET', path: '/api/upstream/qualification', status: 200, tags: [], summary: '上游厂家端 · 本企业的厂家资格' },
  getUpstreamQualificationOptions: { app: 'sdp-upstream-api', method: 'GET', path: '/api/upstream/qualification/options', status: 200, tags: [], summary: '上游厂家端 · 申报厂家资格时的可选项' },
  uploadUpstreamQualificationMaterial: { app: 'sdp-upstream-api', method: 'POST', path: '/api/upstream/qualification/materials', status: 200, tags: [], summary: '上游厂家端 · 上传一份证明材料' },
  submitUpstreamQualification: { app: 'sdp-upstream-api', method: 'POST', path: '/api/upstream/qualification/submit', status: 200, tags: [], summary: '上游厂家端 · 提交厂家资格申请' },
}
