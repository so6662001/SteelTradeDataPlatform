/* 全部 mock 的登记处。新做一个页面的 mock：在这个目录下加一个文件（按页面或按业务分），
 * 写一个“把 mock 登记进去”的函数，再在这里调用它。做法见 frontend/README.md“接口契约、生成和 mock”。 */
import { OPERATIONS, type OperationTypes } from '@/api/operations'
import { createMockRegistry } from '../registry'
import { adminEnterpriseMocks } from './admin-enterprises'
import { admissionMocks } from './admission'
import { masterCategoryMocks } from './master-category'
import { masterRegionMocks } from './master-region'
import { notifyMocks } from './notify'
import { paramsMocks } from './params'
import { sessionMocks } from './session'

export const mocks = createMockRegistry<OperationTypes>(OPERATIONS)

sessionMocks(mocks)
masterRegionMocks(mocks)
notifyMocks(mocks)
paramsMocks(mocks)
adminEnterpriseMocks(mocks)
masterCategoryMocks(mocks)

/* T-M1-12 企业状态管理（运营侧） */
import { enterpriseOpsMocks } from './enterprise-ops'

enterpriseOpsMocks(mocks)
admissionMocks(mocks)

/* T-M1-02 统计维度、分段与取值表 */
import { masterDimensionMocks } from './master-dimension'

masterDimensionMocks(mocks)

/* T-M1-03 材质牌号、生产厂家与品牌 */
import { masterMaterialMocks } from './master-material'

masterMaterialMocks(mocks)

/* T-M1-11 上架、画像与经营大类 */
import { listingMocks } from './listing'

listingMocks(mocks)

/* T-M1-08 厂家资格认证（运营后台的厂家资格审核、上游厂家端的厂家资格认证） */
import { qualificationMocks } from './qualification'

qualificationMocks(mocks)

/* T-M4-03 披露参数与分品类披露粒度 */
import { disclosureMocks } from './disclosure'

disclosureMocks(mocks)

/* T-M2-01 应用、密钥与沙箱（下游经销端的 ERP 接口接入、运营后台企业详情里的接入应用与密钥状态） */
import { accessMocks } from './access'

accessMocks(mocks)

/* T-M1-05 主数据变更流程、归一回补批次 */
import { masterChangeMocks } from './master-change'

masterChangeMocks(mocks)

/* T-M2-03 上传设置与粒度（下游经销端“上传设置”页的上传粒度） */
import { uploadSettingMocks } from './upload-setting'

uploadSettingMocks(mocks)

/* T-M1-09 可见范围变更（运营后台的可见范围管理、上游厂家端厂家资格认证里的提交变更） */
import { scopeChangeMocks } from './scope-change'

scopeChangeMocks(mocks)

/* T-M2-04 上传条件规则（下游经销端“上传条件规则”页的九个接口；页面是 T-M2-22 的） */
import { uploadRuleMocks } from './upload-rule'

uploadRuleMocks(mocks)

/* T-M1-20 非钢材下游准入与申报核对：参数中心里规模档（非钢材）和申报核对两个阈值的那一部分。要排在 paramsMocks 后面 */
import { nsDownstreamMocks } from './ns-downstream'

nsDownstreamMocks(mocks)

/* T-M2-05 价格上传开关、范围、清除（下游经销端“上传设置”页的“价格与金额上传”区块的九个接口；页面是 T-M2-23 的） */
import { priceUploadMocks } from './price-upload'

priceUploadMocks(mocks)
