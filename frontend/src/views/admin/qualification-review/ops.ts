/* “到期复核与资格状态”里几个“填一段依据再提交”的操作：恢复、确认撤销、不同意撤销。原型上“恢复”是点了就生效、
 * 撤销的另一人复核没有画入口；后端恢复要写依据、撤销要另一人确认（SM-01），所以这里用公共的操作弹窗接上。
 * 弹窗的 onOk 是同步的：点确认以后先不关弹窗，请求成功了再关；失败时请求层已经把后端的话提示出来，弹窗留着。 */
import { ElMessage } from 'element-plus'
import { decideAdminQualificationRevoke, resumeAdminQualification, type Qualification, type QualificationDetail } from '@/api/sdp-biz-api'
import { closeOp, openOp, type OpForm } from '@/components/op-dialog'
import { SUSPEND_REASON_TEXT, dateText, timeText } from './text'

/** 契约里依据的上限（后端 AdminQualificationViews 的 MAX_BASIS） */
export const MAX_BASIS = 500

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

function tooLong(value: string): boolean {
  if (value.length <= MAX_BASIS) return false
  ElMessage.warning(`依据最长 ${MAX_BASIS} 个字符`)
  return true
}

/** 恢复已暂停的资格：要写依据 */
export function openResume(q: Qualification, done: (detail: QualificationDetail) => void): void {
  openOp({
    title: '恢复厂家资格',
    info: [
      ['厂家', q.enterpriseName],
      ['当前状态', `已暂停${q.validTo ? ` · 有效期至 ${dateText(q.validTo)}` : ''}`],
      ...(q.reasonCode ? ([['暂停原因', SUSPEND_REASON_TEXT[q.reasonCode]]] as [string, string][]) : []),
    ],
    fields: [{ k: 'basis', label: '依据', type: 'textarea', rows: 2, required: true, placeholder: '写明依据（必填），留痕' }],
    tip: '恢复后该厂家可以继续浏览名录、下单和查看聚合数据。已经过了有效期的不能恢复，要走到期复核。',
    okText: '确认恢复',
    onOk: (f) => {
      const basis = text(f, 'basis')
      if (tooLong(basis)) return false
      return submit(
        () => resumeAdminQualification({ qualificationId: q.qualificationId }, { basis }),
        (detail) => {
          ElMessage.success('资格已恢复')
          done(detail)
        },
      )
    },
  })
}

/** 对别人提出的撤销做决定：确认（资格撤销）或者不同意（取消这次提出，要写依据）。提出的人自己不能确认，后端拦（3763） */
export function openRevokeDecision(q: Qualification, confirm: boolean, done: (detail: QualificationDetail) => void): void {
  const p = q.revokeProposal
  if (!p) return
  openOp({
    title: confirm ? '确认撤销厂家资格' : '不同意撤销',
    info: [
      ['厂家', q.enterpriseName],
      ['提出撤销', `${p.proposedByName} · ${timeText(p.proposedAt)}`],
      ['原因', SUSPEND_REASON_TEXT[p.reason]],
      ['依据', p.basis],
    ],
    fields: [{ k: 'basis', label: confirm ? '复核意见' : '依据', type: 'textarea', rows: 2, required: !confirm, placeholder: confirm ? '选填，留痕' : '写明不同意的依据（必填），留痕' }],
    tip: confirm ? '确认后资格撤销，停止访问数据，须重新申请资格；已付费用的处理按退款规则另行确定。撤销须由提出的人以外的另一人确认。' : '不同意后这次撤销作废，资格状态不变。',
    tipType: 'orange',
    okText: confirm ? '确认撤销' : '不同意撤销',
    danger: confirm,
    onOk: (f) => {
      const basis = text(f, 'basis')
      if (tooLong(basis)) return false
      return submit(
        () => decideAdminQualificationRevoke({ qualificationId: q.qualificationId }, { confirm, ...(basis ? { basis } : {}) }),
        (detail) => {
          ElMessage.success(confirm ? '资格已撤销，并通知企业' : '已取消这次撤销，资格状态不变')
          done(detail)
        },
      )
    },
  })
}
