/* “企业管理”页面上把接口的值写成页面文字的地方：板块状态、入驻来源、关联关系、准入审核、时间，
 * 以及现在没有接口的那些数据位各自等哪个任务。页面上的叫法照原型（“下游”“上游”“厂家”）。 */
import type {
  AdmissionApproveBlocker,
  AdmissionBusinessForm,
  AdmissionCertificationStatus,
  AdmissionListItem,
  BuyerAffiliationBasis,
  BuyerMember,
  BuyerMemberRole,
  BuyerType,
  EnterpriseIdentity,
  EnterpriseOpsStatus,
  EnterpriseOpsStatusAction,
  EnterpriseOpsStatusChange,
  EnterpriseSectorStatus,
  EnterpriseSource,
  EnterpriseType,
} from '@/api/sdp-biz-api'

/** 现在没有接口的数据位在页面上的写法 */
export const NO_DATA = '—'

/* 原型的列表只有“正常、暂停、退出”三种；后端的板块状态是 SM-04 的五种，原型没有的两种用状态机里的名字 */
export const STATUS_TEXT: Record<EnterpriseSectorStatus, string> = {
  ONBOARDING: '入驻中',
  NORMAL: '正常',
  PAUSED: '暂停',
  EXITING: '退出冷静期',
  EXITED: '退出',
}

export const STATUS_DOT: Record<EnterpriseSectorStatus, 'info' | 'ok' | 'warn' | 'err'> = {
  ONBOARDING: 'info',
  NORMAL: 'ok',
  PAUSED: 'warn',
  EXITING: 'err',
  EXITED: 'err',
}

export const STATUS_TAG: Record<EnterpriseSectorStatus, 'primary' | 'success' | 'warning' | 'danger'> = {
  ONBOARDING: 'primary',
  NORMAL: 'success',
  PAUSED: 'warning',
  EXITING: 'danger',
  EXITED: 'danger',
}

export const STATUS_OPTIONS = Object.entries(STATUS_TEXT).map(([value, label]) => ({ value: value as EnterpriseSectorStatus, label }))

export const SOURCE_TEXT: Record<EnterpriseSource, string> = {
  MILL_REFERRAL: '厂家带动',
  AGENT_REFERRAL: '一级代理带动',
  PLATFORM_INVITE: '平台运营邀请',
  SELF_REGISTERED: '自主注册',
}

export const SOURCE_OPTIONS = Object.entries(SOURCE_TEXT).map(([value, label]) => ({ value: value as EnterpriseSource, label }))

/** 列表里入驻来源那一行字的颜色，照原型 */
export function sourceColor(source: EnterpriseSource | undefined): string {
  return source === 'MILL_REFERRAL' ? '#2b6fd6' : source === 'AGENT_REFERRAL' ? '#1b7a47' : '#8a94a3'
}

/** 待审核列表里入驻来源标签的颜色，照原型 */
export function sourceTag(source: EnterpriseSource): 'primary' | 'success' | 'info' {
  return source === 'MILL_REFERRAL' ? 'primary' : source === 'AGENT_REFERRAL' ? 'success' : 'info'
}

const IDENTITY_TEXT: Record<EnterpriseIdentity, string> = { UPSTREAM: '上游', DOWNSTREAM: '下游' }

export function identitiesText(identities: EnterpriseIdentity[]): string {
  /* 上游在前，和原型“上游 / 下游”的写法一样 */
  const sorted = [...identities].sort((a, b) => (a === b ? 0 : a === 'UPSTREAM' ? -1 : 1))
  return sorted.map((i) => IDENTITY_TEXT[i]).join(' / ') || NO_DATA
}

export const ENTERPRISE_TYPE_TEXT: Record<EnterpriseType, string> = {
  UNDETERMINED: '企业类型尚未认定',
  MANUFACTURER: '生产厂家',
  AFFILIATED_TRADER: '厂家关联贸易公司',
  TRADER: '贸易企业',
}

export const BUYER_TYPE_TEXT: Record<BuyerType, string> = { SINGLE: '单一企业', GROUP: '关联集团' }

export const MEMBER_ROLE_TEXT: Record<BuyerMemberRole, string> = {
  PRINCIPAL: '购买主体（集团本部）',
  AFFILIATED_TRADER: '关联贸易公司',
  AFFILIATED_MILL: '关联生产企业',
}

/** 下游企业详情“关联企业维护”里“关系”一列的写法，照原型（“厂家关联的贸易公司”） */
export const AFFILIATE_RELATION_TEXT: Record<Exclude<BuyerMemberRole, 'PRINCIPAL'>, string> = {
  AFFILIATED_TRADER: '厂家关联的贸易公司',
  AFFILIATED_MILL: '厂家关联的生产企业',
}

export const BASIS_TEXT: Record<BuyerAffiliationBasis, string> = {
  EQUITY: '工商登记的股权关系（控股或同一母公司）',
  SAME_CONTROLLER: '同一实际控制人',
  SELF_DECLARED: '企业自行申报并提供证明',
  CONTRACT_CONTROL: '协议控制',
}

export const BASIS_OPTIONS = Object.entries(BASIS_TEXT).map(([value, label]) => ({ value, label }))

/** 购买主体详情里“板块身份”一列：身份后面带上原型的说明 */
export function memberSideText(m: Pick<BuyerMember, 'role' | 'identities'>): string {
  const side = identitiesText(m.identities)
  if (m.role === 'AFFILIATED_TRADER') return `${side}（名录标注“关联企业”）`
  if (m.role === 'AFFILIATED_MILL') return `${side}（归并）`
  return side
}

// ---------------------------------------------------------------- 状态管理

/** 三个状态操作在原型里的名字、变成什么状态、确认前的提示（照原型 setStatus 的文字） */
export const STATUS_ACTIONS: Record<EnterpriseOpsStatusAction, { button: string; to: string; tip: string }> = {
  PAUSE: { button: '暂停板块服务', to: '暂停', tip: '暂停后该企业的数据不再参与聚合，订阅其的名额将冻结，上游可免费替换或顺延。' },
  RESUME: { button: '恢复为正常', to: '正常', tip: '恢复后该企业的数据自恢复日起重新参与聚合，冻结名额解冻。' },
  COMPLETE_EXIT: { button: '办理退出', to: '退出', tip: '退出后名额释放，上游可免费替换；历史聚合结果不重算。此操作需企业已完成退出流程。' },
}

/** 这个操作现在为什么不能做。能做的时候返回空串 */
export function whyNotAvailable(status: EnterpriseOpsStatus, action: EnterpriseOpsStatusAction): string {
  if (status.availableActions.includes(action)) return ''
  if (action === 'PAUSE') {
    if (status.sectorStatus !== 'NORMAL') return '只有“正常”的企业可以暂停'
    if (!status.operatorPauseEnabled) return '运营暂停板块服务还没有启用（运营在什么情形下可以暂停一家企业还没有定）'
    return '现在不能暂停'
  }
  if (action === 'RESUME') {
    if (status.sectorStatus !== 'PAUSED') return '只有“暂停”的企业可以恢复'
    if (status.pausedBy !== 'OPERATOR') return '这家企业是企业管理员自己暂停的，只能由企业自己恢复'
    return '现在不能恢复'
  }
  if (status.sectorStatus === 'EXITED') return '企业已经退出'
  if (status.sectorStatus !== 'EXITING') return '企业自己申请退出、冷静期结束以后才能办理；运营不能替企业申请退出'
  return status.coolingOffEndsAt ? `退出冷静期到 ${timeText(status.coolingOffEndsAt)} 结束，结束以后才能办理` : '退出冷静期还没有结束'
}

const TRANSITION_TEXT: Record<EnterpriseOpsStatusChange['transition'], string> = {
  ADMIT: '准入通过',
  FIRST_VALID_REPORT: '首次有效报送',
  PAUSE: '暂停',
  RESUME: '恢复为正常',
  REQUEST_EXIT: '申请退出',
  WITHDRAW_EXIT: '冷静期内撤回退出',
  COMPLETE_EXIT: '退出完成',
  READMIT: '重新入驻',
}

const ACTOR_TEXT: Record<EnterpriseOpsStatusChange['actor'], string> = { ENTERPRISE: '企业管理员', OPERATOR: '运营', SYSTEM: '系统' }

/** 最近一次状态变化写成一句话：什么时候、谁、做了什么、依据是什么 */
export function statusChangeText(c: EnterpriseOpsStatusChange): string {
  return `${timeText(c.occurredAt)}，${ACTOR_TEXT[c.actor]}：${TRANSITION_TEXT[c.transition]}${c.reason ? `（依据：${c.reason}）` : ''}`
}

// ---------------------------------------------------------------- 准入审核

export const BUSINESS_FORM_TEXT: Record<AdmissionBusinessForm, string> = { TRADER: '贸易、经销企业', PROCESSOR: '加工企业', END_USER: '终端用户' }

export const CERTIFICATION_TEXT: Record<AdmissionCertificationStatus, string> = {
  NOT_SUBMITTED: '未提交认证',
  IN_REVIEW: '认证审核中',
  CERTIFIED: '已认证',
  INVALIDATED: '认证已失效',
  UNKNOWN: '查不到认证状态',
}

export const BLOCKER_TEXT: Record<AdmissionApproveBlocker, string> = {
  NO_ACCEPTED_CATEGORY: '申报的经营大类都不在受理范围内',
  FORM_NOT_ADMITTED: '这类企业（加工企业、终端用户）本版没有纳入接入范围',
  NOT_CERTIFIED: '货袋子企业认证没有通过',
  AGREEMENT_NOT_CONFIRMED: '没有确认现行的《数据授权协议》',
}

/** 待审核列表“申请内容”一列：原型是“申请开通数据板块；主营不锈钢”这样一句 */
export function admissionSummary(a: Pick<AdmissionListItem, 'categories' | 'businessForm'>): string {
  const main = a.categories.find((c) => c.main)
  const others = a.categories.filter((c) => !c.main).map((c) => c.name)
  const parts = ['申请开通数据板块']
  if (main) parts.push(`主营${main.name}`)
  if (others.length) parts.push(`另申报${others.join('、')}`)
  if (a.businessForm !== 'TRADER') parts.push(BUSINESS_FORM_TEXT[a.businessForm])
  return parts.join('；')
}

/** 提交以后等了多少小时（向下取整） */
export function waitHours(submittedAt: string, now: number = Date.now()): number {
  const t = Date.parse(submittedAt)
  return Number.isNaN(t) ? 0 : Math.max(0, Math.floor((now - t) / 3600000))
}

// ---------------------------------------------------------------- 时间

const TIME_FORMAT = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})

function parts(iso: string): Record<string, string> | null {
  const t = new Date(iso)
  if (Number.isNaN(t.getTime())) return null
  return Object.fromEntries(TIME_FORMAT.formatToParts(t).map((x) => [x.type, x.value]))
}

/** 接口里带时区的时间写成“2026-11-23 15:40”，一律按北京时间 */
export function timeText(iso: string): string {
  const p = parts(iso)
  return p ? `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}` : iso
}

/** 只要日期：“2026-11-23”，按北京时间 */
export function dateText(iso: string): string {
  const p = parts(iso)
  return p ? `${p.year}-${p.month}-${p.day}` : iso
}

// ---------------------------------------------------------------- 等接口的数据位

/* 页面照原型画出来、但现在契约里没有的数据，各自等哪个任务。页面上的说明都从这里取，改一处就够 */
export const WAITING = {
  stats: '指标卡里显示“—”的数现在没有接口：企业和购买主体的汇总数（入驻家数、暂停和退出家数、购买主体家数、涉及法人）还没有汇总统计的接口；上架方式的分布等“上架、画像与经营大类”（T-M1-11）；付费家数等 M3 的订单。',
  downstreamColumns:
    '所在地、上架方式和匿名编号等“上架、画像与经营大类”（T-M1-11）；上传粒度等“上传设置与粒度”（T-M2-03），价格上传等“价格上传与字段丢弃”（T-M2-05）；质量评级等“质量评分与断传监控”（T-M2-15）；接入进度在企业详情里看；带动方等“带动关系”（T-M6-03）。这几列和对应的筛选现在没有接口，显示“—”。',
  upstreamColumns: '资格品类等“厂家资格认证”（T-M1-08）；已购名额、数据池家数、订阅到期、状态等 M3 的名额、数据池、订单（T-M3-03、T-M3-06、T-M3-07）。这几列现在没有接口，显示“—”。',
  export: '企业清单的导出还没有接口',
  delist: '从名录下架等“上架、画像与经营大类”（T-M1-11）',
  profile: '画像、经营大类、规模档、代理品牌、覆盖声明等“上架、画像与经营大类”（T-M1-11）；价格上传等“价格上传与字段丢弃”（T-M2-05）；无库存经营等“无库存经营”（T-M6-08）。现在没有接口，显示“—”。',
  apps: '应用与密钥还没有上线（“应用、密钥与沙箱”，T-M2-01），上线以后这里列出各来源系统的应用、密钥状态和最近调用，并可以停用、启用。',
  gateway: '近 24 小时接口成功率、触发限流次数等“开放接入网关”（T-M2-02）。',
  auditKinds: {
    身份类型认定: '身份类型认定的审核还没有接口（还没有任务认领，见 T-M1-19 的汇报）。认定为生产厂家的，购买资格在“厂家资格审核”里办。',
    画像审核: '画像审核还没有接口，等“上架、画像与经营大类”（T-M1-11）。',
    上架审核: '上架审核和匿名编号还没有接口，等“上架、画像与经营大类”（T-M1-11）。',
  },
  noStock: '无库存经营的核实与复核还没有上线：申报、核实和持续核验信号等“无库存经营”（T-M6-08）、“持续核验信号”（T-M6-09），这个页签由 T-M6-20 做。核实只依据平台内的汇总信号，不打开明细；运营不能替企业申报。',
} as const

export type AuditKind = '准入审核' | '身份类型认定' | '画像审核' | '上架审核'
export const AUDIT_KINDS: AuditKind[] = ['准入审核', '身份类型认定', '画像审核', '上架审核']
