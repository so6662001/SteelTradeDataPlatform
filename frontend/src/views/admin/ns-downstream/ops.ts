/* 这一页的弹窗。原型的弹窗全是公共的操作弹窗（$op），这里也用它（openOp），字段、顺序、文字照原型。
 * 弹窗的 onOk 是同步的：点确认以后先不关弹窗，请求成功了再关；失败时请求层已经把后端的话提示出来，弹窗留着。
 *
 * 和原型不一样的地方（都是因为接口）：
 * - 准入审核能下哪些结论由后端说了算（allowedConclusions）。企业认证没过或协议没签时原型还列着“通过”、点了再拦，
 *   这里直接不列；不在待审核的申请原型能“重新审核”，后端不能，这里只能看。
 * - “通知可以接入”“批量通知”原型要选通知方式，接口不收，通知经通知中心按模板发；单个通知原型要选开放了哪些，接口自己判断。
 * - 申报核对的两个阈值原型写“调整须另一人复核”，后端现在把它们登记成不须复核的参数（提交以后直接待生效）。
 *   要不要复核是业务上的事，没有定以前取保守的做法：接口说不须复核时不给调整的入口（CheckTab.vue），说须复核时照原型提交复核。
 * - 规模档分界值的上下限照后端（1 到 10000000 万元），原型每个分界各有一个示例范围。
 * - 须复核的变更“生效前撤销”后端只是申请撤销，另一人复核通过才算撤销。申请、复核通过撤销、驳回撤销的三个弹窗原型都没有画，
 *   照这一页“复核通过”“驳回变更”的样子做。 */
import { ElMessage } from 'element-plus'
import {
  approveParamChange,
  approveParamChangeCancel,
  cancelParamChange,
  explainAdminDeclarationCheck,
  notifyAdminAdmissionScopeOpened,
  notifyAdminAdmissionScopeOpenedByCategories,
  rejectParamChange,
  rejectParamChangeCancel,
  remindAdminDeclarationCheck,
  reopenAdminAdmission,
  reviewAdminAdmission,
  submitParamChange,
  type AdmissionConclusion,
  type AdmissionDetail,
  type AdmissionListItem,
  type AdmissionReviewRequest,
  type AdmissionSupplementItem,
  type ListingCheck,
  type ListingExplainOutcome,
  type ListingRemindChannel,
  type ParamChange,
  type ParamItem,
} from '@/api/sdp-biz-api'
import { closeOp, openOp, type OpField, type OpForm } from '@/components/op-dialog'
import {
  BAND_KEY,
  BAND_TYPE,
  BLOCKER_TEXT,
  CERTIFICATION_TEXT,
  CHANNEL_OPTIONS,
  CONCLUSION_TEXT,
  MAX_BOUNDARY_WAN,
  MAX_NOTE,
  NO_DATA,
  OUTCOME_OPTIONS,
  PLATFORM_PARAM,
  REVIEW_DONE_TEXT,
  STATUS_TEXT,
  SUPPLEMENT_OPTIONS,
  SUPPLEMENT_TEXT,
  WAITING,
  bandsLine,
  categoriesLine,
  dateText,
  defaultSupplements,
  intentWaiting,
  kindText,
  mismatchText,
  remindText,
  reviewDesc,
  reviewTip,
  scaleLines,
  timeText,
} from './text'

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

function tooLong(value: string, what: string): boolean {
  if (value.length <= MAX_NOTE) return false
  ElMessage.warning(`${what}最长 ${MAX_NOTE} 个字符`)
  return true
}

// ---------------------------------------------------------------- 准入审核

function admissionInfo(d: AdmissionDetail): [string, string][] {
  return [
    ['类型', kindText(d)],
    ['申报的经营大类', categoriesLine(d.categories)],
    ['规模档', scaleLines(d).join('；') || '—'],
    ['货袋子企业认证', CERTIFICATION_TEXT[d.certificationStatus]],
    ['《数据授权协议》', d.agreementConfirmed ? '已签署' : '未签署'],
  ]
}

/** 审核一份待审核的申请，或者只是看（不在待审核、或者当前角色只读）。结论的选项是后端说现在能下的那几个 */
export function openReview(d: AdmissionDetail, canOperate: boolean, done: (detail: AdmissionDetail) => void): void {
  const allowed = d.allowedConclusions
  if (d.status !== 'PENDING' || !canOperate || !allowed.length) {
    const info = admissionInfo(d)
    info.push(['状态', STATUS_TEXT[d.status]])
    if (d.status === 'PENDING' && d.approveBlockers.length) info.push(['现在不能通过的原因', d.approveBlockers.map((b) => BLOCKER_TEXT[b]).join('；')])
    if (d.conclusion && d.status !== 'PENDING') info.push(['审核结论', `${CONCLUSION_TEXT[d.conclusion]}${d.reviewedAt ? ` · ${timeText(d.reviewedAt)}` : ''}`])
    if (d.supplementItems?.length && d.status === 'RETURNED') info.push(['需要补充', d.supplementItems.map((s) => SUPPLEMENT_TEXT[s]).join('、')])
    if (d.reviewNote && d.status !== 'PENDING') info.push(['说明', d.reviewNote])
    openOp({
      title: `准入申请 · ${d.enterpriseName}`,
      width: '640px',
      desc: reviewDesc(d),
      info,
      tip: d.status !== 'PENDING' ? '这份申请不在待审核，不能再下结论。已退回、已登记意向的等企业重新提交；暂缓的由运营放回待审核。' : WAITING.readonly,
      okText: '关闭',
    })
    return
  }
  openOp({
    title: `准入审核 · ${d.enterpriseName}`,
    okText: '提交结论',
    width: '640px',
    labelWidth: '100px',
    info: admissionInfo(d),
    desc: reviewDesc(d),
    fields: [
      { k: 'concl', label: '结论', type: 'radio', options: allowed.map((value) => ({ value, label: CONCLUSION_TEXT[value] })), value: allowed[0], required: true },
      { k: 'lack', label: '需要补充', type: 'checks', options: SUPPLEMENT_OPTIONS, value: defaultSupplements(d), required: true, show: (f) => f.concl === 'RETURN' },
      { k: 'note', label: '说明', type: 'textarea', rows: 2, placeholder: '可不填', required: false },
    ],
    tip: reviewTip(d),
    onOk: (f) => {
      const conclusion = f.concl as AdmissionConclusion
      const note = text(f, 'note')
      if (tooLong(note, '说明')) return false
      const body: AdmissionReviewRequest = { conclusion }
      if (conclusion === 'RETURN') body.supplementItems = f.lack as AdmissionSupplementItem[]
      if (note) body.note = note
      return submit(
        () => reviewAdminAdmission({ applicationId: d.applicationId }, body),
        (detail) => {
          ElMessage.success(REVIEW_DONE_TEXT[conclusion])
          done(detail)
        },
      )
    },
  })
}

/** 暂缓的申请放回待审核：业务方确定纳入以后，由运营逐份放回，要写依据（后端 3652）。原型没有画这个入口 */
export function openReopen(a: AdmissionListItem, done: (detail: AdmissionDetail) => void): void {
  openOp({
    title: `放回待审核 · ${a.enterpriseName}`,
    okText: '放回待审核',
    width: '600px',
    info: [
      ['类型', kindText(a)],
      ['现在的状态', `暂缓${a.reviewedAt ? ` · ${dateText(a.reviewedAt)}` : ''}`],
    ],
    fields: [{ k: 'reason', label: '依据', type: 'textarea', rows: 2, required: true, placeholder: '业务方确定纳入的结论（必填），留痕' }],
    tip: '这类企业能不能以下游身份接入，业务方确定纳入以后才能放回（N-82）；还没有纳入的后端会拒绝。放回以后重新审核。',
    onOk: (f) => {
      const reason = text(f, 'reason')
      if (tooLong(reason, '依据')) return false
      return submit(
        () => reopenAdminAdmission({ applicationId: a.applicationId }, { reason }),
        (detail) => {
          ElMessage.success('已放回待审核')
          done(detail)
        },
      )
    },
  })
}

// ---------------------------------------------------------------- 意向登记

/** 通知一家登记了意向的企业可以接入。开放了哪些由后端按受理范围判断，一个都没开放的后端拒绝（3650） */
export function openNotifyOne(a: AdmissionListItem, done: () => void): void {
  const opened = a.categories.filter((c) => c.accepted).map((c) => c.name)
  openOp({
    title: '通知企业可以接入',
    okText: '发送通知',
    width: '600px',
    info: [
      ['企业', a.enterpriseName],
      ['经营的货物', a.categories.map((c) => c.name).join('、')],
      ['登记日期', dateText(a.reviewedAt ?? a.submittedAt)],
      ['已开放受理的', opened.length ? opened.join('、') : '现在还没有：它申报的大类都不在受理范围内，通知发不出去'],
    ],
    tip: '通知只说明“贵企业经营的货物已开放受理，可以提交准入申请”。企业仍要按正常流程认证、签协议、申报经营大类。通知经通知中心发给企业，这里不选通知方式。',
    onOk: () =>
      submit(
        () => notifyAdminAdmissionScopeOpened({ applicationId: a.applicationId }),
        () => {
          ElMessage.success('已通知企业可以提交准入申请')
          done()
        },
      ),
  })
}

/** 受理范围扩大后批量通知：选新开放受理的大类，通知登记过这些大类的企业 */
export function openNotifyBatch(intents: AdmissionListItem[], done: () => void): void {
  const waiting = intents.filter(intentWaiting)
  if (!waiting.length) {
    ElMessage.info('没有等待通知的意向')
    return
  }
  const options = new Map<string, string>()
  waiting.forEach((a) => a.categories.forEach((c) => options.set(c.categoryCode, c.name)))
  openOp({
    title: '受理范围扩大后批量通知',
    okText: '发送通知',
    width: '600px',
    desc: '受理范围新增了某类货物后，通知登记过这类货物的企业。受理范围在“全品类主数据工作台”维护，这里不改范围。',
    fields: [{ k: 'goods', label: '新开放受理的', type: 'select', multiple: true, options: Array.from(options, ([value, label]) => ({ value, label })), required: true }],
    tip: '只能选已经在受理范围内的大类，还没有开放的后端会拒绝。通知经通知中心发给企业，这里不选通知方式。',
    onOk: (f) =>
      submit(
        () => notifyAdminAdmissionScopeOpenedByCategories({ categoryCodes: f.goods as string[] }),
        (result) => {
          ElMessage.success(`已通知 ${result.noticedCount} 家登记意向的企业`)
          done()
        },
      ),
  })
}

// ---------------------------------------------------------------- 申报核对

export function openRemind(c: ListingCheck, done: (check: ListingCheck) => void): void {
  openOp({
    title: '提醒企业更正经营大类申报',
    okText: '发送提醒',
    width: '620px',
    info: [
      ['企业', c.enterpriseName],
      ['申报的经营大类', c.declared.map((d) => d.name).join('、')],
      ['不符的地方', mismatchText(c)],
      ['已提醒', remindText(c)],
    ],
    fields: [
      { k: 'via', label: '提醒方式', type: 'checks', options: CHANNEL_OPTIONS, value: ['SITE_MESSAGE'], required: true },
      { k: 'note', label: '附言', type: 'textarea', rows: 2, placeholder: '可不填' },
    ],
    tip: '提醒里请企业到“上架与可见性设置”自己核对经营大类。平台不代企业修改申报；企业不改，数据照常接收和聚合。',
    onOk: (f) => {
      const message = text(f, 'note')
      if (tooLong(message, '附言')) return false
      return submit(
        () => remindAdminDeclarationCheck({ enterpriseId: c.enterpriseId }, { channels: f.via as ListingRemindChannel[], ...(message ? { message } : {}) }),
        (check) => {
          ElMessage.success('已提醒企业核对经营大类申报')
          done(check)
        },
      )
    },
  })
}

export function openExplain(c: ListingCheck, done: (check: ListingCheck) => void): void {
  openOp({
    title: '记录企业的说明',
    okText: '保存',
    width: '600px',
    info: [
      ['企业', c.enterpriseName],
      ['不符的地方', mismatchText(c)],
    ],
    fields: [
      { k: 'res', label: '结果', type: 'radio', options: OUTCOME_OPTIONS, value: 'EXPLAINED', required: true },
      { k: 'note', label: '说明', type: 'textarea', rows: 2, required: true, placeholder: '如：管材业务是季节性的，12 月起恢复' },
    ],
    onOk: (f) => {
      const note = text(f, 'note')
      if (tooLong(note, '说明')) return false
      return submit(
        () => explainAdminDeclarationCheck({ enterpriseId: c.enterpriseId }, { outcome: f.res as ListingExplainOutcome, note }),
        (check) => {
          ElMessage.success('已记录')
          done(check)
        },
      )
    },
  })
}

const limit = (v: string | undefined, fallback: number): number => (v !== undefined && Number.isFinite(Number(v)) ? Number(v) : fallback)

/** 调整申报核对的两个阈值，照原型提交复核。一个参数一条变更，只提交改了的那个；两个都没改不提交。
 * 只在接口说这两个参数须复核时才开得出来（见 CheckTab.vue 的 editBlocked） */
export function openEditCheck(months: ParamItem, share: ParamItem, done: () => void): void {
  openOp({
    title: '调整申报核对的参数',
    okText: '提交复核',
    fields: [
      { k: 'months', label: '连续月数', type: 'number', value: Number(months.value), min: limit(months.min, 1), max: limit(months.max, 24), required: true, hint: '连续多少个月不符才列入跟进' },
      { k: 'pct', label: '占比下限（%）', type: 'number', value: Number(share.value), min: limit(share.min, 1), max: limit(share.max, 100), required: true, hint: '未申报大类的上传量占比不低于这个数才算' },
      { k: 'why', label: '原因', type: 'textarea', rows: 2, required: true },
    ],
    tip: '参数没有数据支持，是初始值。调整须另一人复核。',
    onOk: (f) => {
      const reason = text(f, 'why')
      if (tooLong(reason, '原因')) return false
      const changed = [
        { item: months, value: String(f.months) },
        { item: share, value: String(f.pct) },
      ].filter((x) => x.value !== x.item.value)
      if (!changed.length) {
        ElMessage.info('两个参数都没有改')
        return false
      }
      return submit(
        async () => {
          for (const x of changed) await submitParamChange({ paramType: PLATFORM_PARAM, objectKey: x.item.code, value: x.value, reason, effectiveMode: 'ON_APPROVAL' })
        },
        () => {
          ElMessage.success('核对参数的调整已提交复核')
          done()
        },
      )
    },
  })
}

// ---------------------------------------------------------------- 规模档

/** 从今天起若干天以后的日期（东八区），生效日期的初始值用 */
export function dayAfter(days: number): string {
  return new Date(Date.now() + days * 24 * 3600 * 1000 + 8 * 3600 * 1000).toISOString().slice(0, 10)
}

const COUNT_TEXT = ['', '一', '两', '三', '四', '五', '六', '七', '八', '九', '十']

/** 调整非钢材规模档：有几个分界值就填几个，档数不变。须另一人复核 */
export function openEditBand(cuts: number[], done: () => void): void {
  const cutFields: OpField[] = cuts.map((value, i) => ({ k: `cut${i}`, label: `第 ${i + 1}、${i + 2} 档的分界`, type: 'number', value, min: 1, max: MAX_BOUNDARY_WAN, required: true }))
  openOp({
    title: '调整非钢材规模档',
    okText: '提交复核',
    width: '600px',
    labelWidth: '150px',
    desc: `${COUNT_TEXT[cuts.length + 1]}档由${COUNT_TEXT[cuts.length]}个分界值决定，单位是万元（年销售额）。`,
    fields: [
      ...cutFields,
      { k: 'eff', label: '生效日期', type: 'date', value: dayAfter(7), required: true },
      { k: 'why', label: '原因', type: 'textarea', rows: 2, required: true, placeholder: '如：第 1 档企业占比过高，区分度不够' },
    ],
    tip: '调整后已申报的企业按新分界重新归档；无法自动归档的提示企业重新选择。上游名录的规模筛选项随之变化。',
    onOk: (f) => {
      const next = cuts.map((_, i) => Number(f[`cut${i}`]))
      if (next.some((n, i) => !Number.isInteger(n) || (i > 0 && n <= next[i - 1]))) {
        ElMessage.info(`${COUNT_TEXT[cuts.length]}个分界值要从小到大`)
        return false
      }
      if (next.every((n, i) => n === cuts[i])) {
        ElMessage.info('分界值没有改')
        return false
      }
      if (String(f.eff) <= dayAfter(0)) {
        ElMessage.info('生效日期要晚于今天')
        return false
      }
      const reason = text(f, 'why')
      if (tooLong(reason, '原因')) return false
      return submit(
        () => submitParamChange({ paramType: BAND_TYPE, objectKey: BAND_KEY, value: JSON.stringify(next), reason, effectiveMode: 'AT_TIME', effectiveAt: `${String(f.eff)}T00:00:00+08:00` }),
        () => {
          ElMessage.success('档位调整已提交复核')
          done()
        },
      )
    },
  })
}

// ---------------------------------------------------------------- 在途变更的复核、驳回、生效前撤销（申请、复核、驳回）

/** 变更改成什么：规模档写成各档，参数写接口给的写法 */
export const changeAfterText = (c: Pick<ParamChange, 'paramType' | 'afterLabel'>, afterValue?: string): string => (c.paramType === BAND_TYPE ? bandsLine(afterValue, c.afterLabel) : c.afterLabel)

function changeInfo(c: ParamChange, afterValue?: string): [string, string][] {
  return [
    ['变更', `${c.objectName}（${c.changeNo}）`],
    ['改成', changeAfterText(c, afterValue)],
    ['生效', c.effectiveMode === 'ON_APPROVAL' ? '复核通过后即生效' : `${dateText(c.effectiveAt)} 生效`],
    ['提交', `${c.submitterName} · ${timeText(c.submittedAt)}`],
    ['原因', c.reason],
  ]
}

/** 复核通过别人提交的变更。提交人自己不能复核，后端拦（1530） */
export function openApproveChange(c: ParamChange, afterValue: string | undefined, done: () => void): void {
  openOp({
    title: '复核通过',
    okText: '复核通过',
    width: '600px',
    info: changeInfo(c, afterValue),
    fields: [{ k: 'comment', label: '复核意见', type: 'textarea', rows: 2, placeholder: '可不填，留痕' }],
    tip: c.effectiveMode === 'ON_APPROVAL' ? '复核通过后即生效。复核须由提交人以外的另一人完成。' : '复核通过后等到生效日期启用，生效前可以撤销。复核须由提交人以外的另一人完成。',
    onOk: (f) => {
      const comment = text(f, 'comment')
      if (tooLong(comment, '复核意见')) return false
      return submit(
        () => approveParamChange({ changeId: c.changeId }, comment ? { comment } : {}),
        (detail) => {
          ElMessage.success(detail.change.status === 'EFFECTIVE' ? '复核通过，已生效' : '复核通过，新档位将按生效日期启用')
          done()
        },
      )
    },
  })
}

export function openRejectChange(c: ParamChange, afterValue: string | undefined, done: () => void): void {
  openOp({
    title: '驳回变更',
    okText: '驳回',
    danger: true,
    width: '600px',
    info: changeInfo(c, afterValue),
    fields: [{ k: 'comment', label: '驳回意见', type: 'textarea', rows: 2, required: true, placeholder: '写明驳回的原因（必填），提交人看得到' }],
    onOk: (f) => {
      const comment = text(f, 'comment')
      if (tooLong(comment, '驳回意见')) return false
      return submit(
        () => rejectParamChange({ changeId: c.changeId }, { comment }),
        () => {
          ElMessage.success('已驳回')
          done()
        },
      )
    },
  })
}

/** 上一次撤销申请被驳回了的，再申请时把它带出来 */
function lastCancelInfo(c: ParamChange): [string, string][] {
  if (c.cancelStatus !== 'REJECTED') return []
  return [['上次申请撤销', `${c.cancelApplicantName ?? NO_DATA} 申请，${c.cancelReviewerName ?? NO_DATA} 驳回${c.cancelReviewComment ? `：${c.cancelReviewComment}` : ''}`]]
}

function cancelInfo(c: ParamChange): [string, string][] {
  return [
    ['申请撤销', `${c.cancelApplicantName ?? NO_DATA} · ${timeText(c.cancelAppliedAt)}`],
    ['撤销原因', c.cancelReason ?? NO_DATA],
  ]
}

/** 生效前撤销。须复核的变更只是申请撤销：另一人复核通过才算撤销，复核以前仍按原定时间生效；不须复核的一个人就能撤销 */
export function openCancelChange(c: ParamChange, afterValue: string | undefined, done: () => void): void {
  const apply = c.reviewRequired
  openOp({
    title: apply ? '申请生效前撤销' : '生效前撤销',
    okText: apply ? '申请撤销' : '撤销',
    danger: true,
    width: '600px',
    info: [...changeInfo(c, afterValue), ...lastCancelInfo(c)],
    fields: [{ k: 'reason', label: '撤销原因', type: 'textarea', rows: 2, required: true, placeholder: apply ? '写明原因（必填），复核的人看得到' : '写明原因（必填），留痕' }],
    tip: apply ? '另一人复核通过才算撤销，复核以前仍按原定时间生效。撤销以后这条变更作废，现行的取值不变。' : '撤销以后这条变更作废，现行的取值不变。',
    tipType: 'orange',
    onOk: (f) => {
      const reason = text(f, 'reason')
      if (tooLong(reason, '撤销原因')) return false
      return submit(
        () => cancelParamChange({ changeId: c.changeId }, { reason }),
        (detail) => {
          /* 按后端回来的状态说话：没有真的撤销就不说“已撤销” */
          ElMessage.success(detail.change.status === 'CANCEL_REVIEW' ? '已申请撤销，等另一人复核；复核以前仍按原定时间生效' : '已撤销，现行的取值不变')
          done()
        },
      )
    },
  })
}

/** 复核通过别人提出的撤销申请，变更这才算撤销。申请撤销的人自己不能复核，后端拦（1530） */
export function openApproveCancel(c: ParamChange, afterValue: string | undefined, done: () => void): void {
  openOp({
    title: '复核通过撤销',
    okText: '复核通过撤销',
    danger: true,
    width: '600px',
    info: [...changeInfo(c, afterValue), ...cancelInfo(c)],
    fields: [{ k: 'comment', label: '复核意见', type: 'textarea', rows: 2, placeholder: '可不填，留痕' }],
    tip: '复核通过以后这条变更作废，现行的取值不变。复核须由申请撤销的人以外的另一人完成。',
    tipType: 'orange',
    onOk: (f) => {
      const comment = text(f, 'comment')
      if (tooLong(comment, '复核意见')) return false
      return submit(
        () => approveParamChangeCancel({ changeId: c.changeId }, comment ? { comment } : {}),
        () => {
          ElMessage.success('已复核通过撤销，现行的取值不变')
          done()
        },
      )
    },
  })
}

export function openRejectCancel(c: ParamChange, afterValue: string | undefined, done: () => void): void {
  openOp({
    title: '驳回撤销',
    okText: '驳回撤销',
    danger: true,
    width: '600px',
    info: [...changeInfo(c, afterValue), ...cancelInfo(c)],
    fields: [{ k: 'comment', label: '驳回意见', type: 'textarea', rows: 2, required: true, placeholder: '写明驳回的原因（必填），申请撤销的人看得到' }],
    tip: '驳回以后这条变更回到待生效，仍按原定时间生效；以后可以再次申请撤销。',
    onOk: (f) => {
      const comment = text(f, 'comment')
      if (tooLong(comment, '驳回意见')) return false
      return submit(
        () => rejectParamChangeCancel({ changeId: c.changeId }, { comment }),
        () => {
          ElMessage.success('已驳回撤销，变更仍按原定时间生效')
          done()
        },
      )
    },
  })
}
