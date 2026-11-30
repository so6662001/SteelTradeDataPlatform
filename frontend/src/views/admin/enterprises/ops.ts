/* 企业管理页上几个“填一段依据再提交”的操作：状态管理的三个按钮、关联关系的登记、复核不通过、解除。
 * 都用公共的操作弹窗（原型的 $op）。弹窗的 onOk 是同步的：这里点确认以后先不关弹窗，请求成功了再关；
 * 失败时请求层已经把后端的话提示出来，弹窗留着，填的内容不丢。 */
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  completeEnterpriseOpsExit,
  confirmEnterpriseOpsAffiliation,
  pauseEnterpriseOpsSector,
  registerEnterpriseOpsAffiliate,
  registerEnterpriseOpsAffiliation,
  rejectEnterpriseOpsAffiliation,
  removeEnterpriseOpsAffiliation,
  resumeEnterpriseOpsSector,
  type BuyerAffiliationBasis,
  type EnterpriseOpsAffiliateRole,
  type EnterpriseOpsAffiliation,
  type EnterpriseOpsStatus,
  type EnterpriseOpsStatusAction,
} from '@/api/sdp-biz-api'
import { closeOp, openOp, type OpForm } from '@/components/op-dialog'
import { BASIS_OPTIONS, STATUS_ACTIONS } from './text'

/** 契约里依据、说明的上限（EnterpriseOps 开头的请求体） */
const MAX_REASON = 500

let busy = false

/** 点确认：发请求，成功才关弹窗。连点只发一次 */
function submit<T>(run: () => Promise<T>, done: (result: T) => void): false {
  if (busy) return false
  busy = true
  run()
    .then((result) => {
      closeOp()
      done(result)
    })
    .catch(() => {
      /* 失败的提示由请求层统一给出 */
    })
    .finally(() => {
      busy = false
    })
  return false
}

const text = (f: OpForm, k: string): string => String(f[k] ?? '').trim()

function tooLong(value: string, label: string): boolean {
  if (value.length <= MAX_REASON) return false
  ElMessage.warning(`${label}最长 ${MAX_REASON} 个字符`)
  return true
}

const STATUS_CALL: Record<EnterpriseOpsStatusAction, typeof pauseEnterpriseOpsSector> = {
  PAUSE: pauseEnterpriseOpsSector,
  RESUME: resumeEnterpriseOpsSector,
  COMPLETE_EXIT: completeEnterpriseOpsExit,
}

/** 状态管理的一个操作：先写依据，再提交 */
export function openStatusOp(target: { enterpriseId: string; name: string }, action: EnterpriseOpsStatusAction, done: (status: EnterpriseOpsStatus) => void): void {
  const a = STATUS_ACTIONS[action]
  openOp({
    title: '状态变更',
    desc: `${a.tip}确认将「${target.name}」的板块状态改为“${a.to}”？`,
    fields: [{ k: 'reason', label: '依据', type: 'textarea', rows: 2, required: true, placeholder: '必填，记入审计和这家企业的状态变更记录' }],
    okText: '确认',
    danger: action !== 'RESUME',
    onOk: (f) => {
      const reason = text(f, 'reason')
      if (tooLong(reason, '依据')) return false
      return submit(
        () => STATUS_CALL[action]({ enterpriseId: target.enterpriseId }, { reason }),
        (status) => {
          ElMessage.success(`状态已变更为“${a.to}”，已留痕`)
          done(status)
        },
      )
    },
  })
}

/** 给一家下游企业登记所属集团（原型的“登记关联关系”）。登记以后待另一人复核 */
export function openRegisterAffiliation(target: { enterpriseId: string; name: string }, done: (a: EnterpriseOpsAffiliation) => void): void {
  openOp({
    title: '登记关联关系',
    desc: '请输入关联企业名称（同一集团或同一实际控制人）',
    info: [['企业', target.name]],
    fields: [
      { k: 'name', label: '所属集团本部', type: 'text', required: true, placeholder: '集团（厂家）本部企业的全称，与营业执照一致' },
      { k: 'basis', label: '关联依据', type: 'select', options: BASIS_OPTIONS, value: 'EQUITY', required: true },
      { k: 'note', label: '说明', type: 'textarea', rows: 2, placeholder: '持股比例、证明材料名称等' },
    ],
    tip: '登记后须另一人复核，复核通过才生效：这家企业登记为集团的关联贸易公司，名录将标注“关联企业”。',
    okText: '登记',
    onOk: (f) => {
      const note = text(f, 'note')
      if (tooLong(note, '说明')) return false
      return submit(
        () =>
          registerEnterpriseOpsAffiliation(
            { enterpriseId: target.enterpriseId },
            { groupEnterpriseName: text(f, 'name'), basis: f.basis as BuyerAffiliationBasis, ...(note ? { note } : {}) },
          ),
        (a) => {
          ElMessage.success('关联关系已登记，等待另一人复核')
          done(a)
        },
      )
    },
  })
}

const RELATION_BY_TEXT: Record<string, EnterpriseOpsAffiliateRole> = { 关联贸易公司: 'AFFILIATED_TRADER', 关联生产企业: 'AFFILIATED_MILL' }

/** 在一个购买主体下新增关联企业（原型的“新增关联企业”，字段和文字照原型） */
export function openRegisterAffiliate(buyer: { buyerId: string; name: string }, done: (a: EnterpriseOpsAffiliation) => void): void {
  openOp({
    title: `新增关联企业 · ${buyer.name}`,
    okText: '提交登记',
    width: '620px',
    labelWidth: '132px',
    fields: [
      { k: 'name', label: '企业名称', type: 'text', required: true, placeholder: '与营业执照一致的全称' },
      { k: 'code', label: '统一社会信用代码', type: 'text', required: true, placeholder: '18 位' },
      { k: 'role', label: '角色', type: 'radio', options: Object.keys(RELATION_BY_TEXT), value: '关联贸易公司', required: true },
      { k: 'basis', label: '关联依据', type: 'select', options: BASIS_OPTIONS, value: 'EQUITY', required: true },
      { k: 'note', label: '说明', type: 'textarea', rows: 2, placeholder: '持股比例、证明材料名称等' },
    ],
    tip: '登记后须另一人复核。归并生效后，这家企业与购买主体共用一个数据池和一套替换额度；是贸易公司的，在名录里标注“关联企业”。是生产企业的，它的资格大类要另走厂家资格审核，通过后合并进购买主体的可见范围，可见范围在“可见范围管理”里重算。',
    onOk: (f) => {
      const name = text(f, 'name')
      const creditCode = text(f, 'code').toUpperCase()
      const note = text(f, 'note')
      if (!/^[0-9A-Z]{18}$/.test(creditCode)) {
        ElMessage.warning('统一社会信用代码是 18 位数字或大写字母')
        return false
      }
      if (tooLong(note, '说明')) return false
      return submit(
        () =>
          registerEnterpriseOpsAffiliate(
            { buyerId: buyer.buyerId },
            { enterpriseName: name, creditCode, relation: RELATION_BY_TEXT[String(f.role)], basis: f.basis as BuyerAffiliationBasis, ...(note ? { note } : {}) },
          ),
        (a) => {
          ElMessage.success(`已登记关联企业“${name}”，等待另一人复核`)
          done(a)
        },
      )
    },
  })
}

/** 复核不通过：必须写依据 */
export function openRejectAffiliation(target: { memberId: string; enterpriseName: string; buyerName: string }, done: (a: EnterpriseOpsAffiliation) => void): void {
  openOp({
    title: '复核不通过',
    desc: `「${target.enterpriseName}」登记为「${target.buyerName}」的关联企业，复核不通过后这条登记作废，不归并。`,
    fields: [{ k: 'reason', label: '依据', type: 'textarea', rows: 2, required: true, placeholder: '必填，记入审计' }],
    okText: '复核不通过',
    danger: true,
    onOk: (f) => {
      const reason = text(f, 'reason')
      if (tooLong(reason, '依据')) return false
      return submit(
        () => rejectEnterpriseOpsAffiliation({ memberId: target.memberId }, { reason }),
        (a) => {
          ElMessage.success('已复核不通过，这条登记作废')
          done(a)
        },
      )
    },
  })
}

/** 解除已经生效的关联关系：必须写依据 */
export function openRemoveAffiliation(target: { memberId: string; enterpriseName: string; buyerName: string }, done: (a: EnterpriseOpsAffiliation) => void): void {
  openOp({
    title: '解除关联关系',
    desc: `解除后「${target.enterpriseName}」不再归并在「${target.buyerName}」下，名录不再标注“关联企业”。`,
    fields: [{ k: 'reason', label: '依据', type: 'textarea', rows: 2, required: true, placeholder: '必填，记入审计' }],
    okText: '解除',
    danger: true,
    onOk: (f) => {
      const reason = text(f, 'reason')
      if (tooLong(reason, '依据')) return false
      return submit(
        () => removeEnterpriseOpsAffiliation({ memberId: target.memberId }, { reason }),
        (a) => {
          ElMessage.success('已解除关联关系，变更已留痕')
          done(a)
        },
      )
    },
  })
}

/** 复核通过：先确认一遍。登记人自己不能复核（后端 3677），页面上登记人看到的按钮是不可点的 */
export async function confirmAffiliation(target: { memberId: string; enterpriseName: string; buyerName: string }, done: (a: EnterpriseOpsAffiliation) => void): Promise<void> {
  try {
    await ElMessageBox.confirm(`复核通过后，「${target.enterpriseName}」归并到「${target.buyerName}」下，按同一购买主体计算。确认通过？`, '复核关联关系', {
      type: 'warning',
      confirmButtonText: '复核通过',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    const a = await confirmEnterpriseOpsAffiliation({ memberId: target.memberId })
    ElMessage.success('复核通过，关联关系已生效')
    done(a)
  } catch {
    /* 失败的提示由请求层统一给出 */
  }
}

/** 登记人撤回还没有复核的登记：不用写依据 */
export async function withdrawAffiliation(memberId: string, done: (a: EnterpriseOpsAffiliation) => void): Promise<void> {
  try {
    const a = await removeEnterpriseOpsAffiliation({ memberId }, {})
    ElMessage.success('已撤回这条关联企业登记')
    done(a)
  } catch {
    /* 失败的提示由请求层统一给出 */
  }
}
