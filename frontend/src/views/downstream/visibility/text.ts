/* PG-D08 名称可见性设置：页面上的固定文字、枚举的中文名和几个小的格式化函数。
 * 文字照原型 docs/prototype/downstream/visibility.html，一个字不改；原型里的企业名、家数、日期是示例数据，不在这里。
 * 原型只画了“已上架”的样子。未上架、待审核、已下架时的说明（stateBanner）和只读的说明是照 PRD 04 的 SM-05 和后端的规则写的。 */
import type { ListingActorType, ListingChange, ListingChangeType, ListingDelistReason, ListingMine, ListingMode, ListingStatus } from '@/api/sdp-downstream-api'

/** 没有数据的位置写它 */
export const NO_DATA = '—'

/** 契约里现在没有的数据位：页面写“—”，鼠标停上去是这里的说明 */
export const WAITING = {
  subscribers: '被订阅家数现在没有接口（厂家选购、订阅的功能做完以后才有）',
  nextCycle: '下一个数据池调整周期的日期现在没有接口（数据池调整周期的功能做完以后才有）',
  uploadRule: '上传条件规则现行的内容现在没有接到这一页，请到“上传条件规则”页面查看',
  price: '“价格与金额上传”开关现在没有接到企业画像，接上以后这里显示“提供”或“不提供”',
  platform: '由平台记录、评定，现在没有接口',
  abbreviation: '主营大类改了以后编号里的简称要等确认以后由平台给出',
}

/** 页面最下面对“—”的说明 */
export const WAITING_NOTE =
  '页面上写“—”的地方现在没有接口：被订阅的厂家家数、下一个数据池调整周期的日期、上传条件规则现行的内容、是否提供价格数据、接入时长、数据质量评级、近 3 个月活跃等级。匿名编号接口只给打码以后的样子。'

export const MODE_NAME: Record<ListingMode, string> = { REAL_NAME: '实名上架', ANONYMOUS: '匿名上架', DESIGNATED: '只对指定厂家可见', NONE: '不上架' }
export const STATUS_NAME: Record<ListingStatus, string> = { NOT_LISTED: '未上架', PENDING: '待审核', LISTED: '已上架', DELISTED: '已下架' }

export interface ModeOption {
  mode: Exclude<ListingMode, 'NONE'>
  title: string
  icon: 'OfficeBuilding' | 'User' | 'Aim'
  bg: string
  color: string
  desc: string
  points: string[]
}

/** 三种上架方式的卡片（照原型的 mainOpts） */
export const MODE_OPTIONS: ModeOption[] = [
  { mode: 'REAL_NAME', title: '实名上架', icon: 'OfficeBuilding', bg: '#eef4fb', color: '#2b6fd6', desc: '名录中显示企业名称和画像，全部厂家可见、可订阅。', points: ['便于厂家识别并优先选购，被订阅机会最多', '厂家知道你在它的数据池里，但看不到你的任何单家数据'] },
  { mode: 'ANONYMOUS', title: '匿名上架', icon: 'User', bg: '#f4ecff', color: '#7044c4', desc: '名录中只显示编号和画像，不显示企业名称，全部厂家可订阅。', points: ['厂家只能按地区、经营大类、规模档等画像选购', '订阅后厂家的名单里也只显示编号'] },
  { mode: 'DESIGNATED', title: '只对指定厂家可见', icon: 'Aim', bg: '#e8f7ef', color: '#18a058', desc: '只有白名单内的厂家能在名录中看到并订阅你（实名展示），其他厂家看不到。', points: ['适合只愿意把数据提供给合作厂家的企业', '白名单可随时增减'] },
]

/** “无论哪种上架方式，厂家都看不到”的六项 */
export const CANTS = ['单家销量', '单家库存', '单家价格与金额', '上传的条数与数据量', '客户信息（平台本就不采集）', '上传粒度']

/** “切换的影响”，照原型的 impacts。anon 是打码的匿名编号，subs 是被订阅家数，cycle 是下一周期的日期；后两个现在没有接口，传“—” */
export function impactsOf(to: ListingMode, whiteCount: number, anon: string, subs: string = NO_DATA, cycle: string = NO_DATA): string[] {
  const out: string[] = []
  if (to === 'ANONYMOUS')
    out.push(
      `匿名后，厂家在名录和它的“数据来源企业名单”中都看不到企业名称，只看到编号“${anon}”和画像。`,
      `对已订阅你的厂家，下一周期（${cycle}）起名单中的展示由企业名称改为编号；此前已经看到过名称的厂家，平台无法让其不知情。`,
    )
  if (to === 'REAL_NAME') out.push('实名后，全部厂家都能在名录中看到企业名称和画像。', `对已订阅你的厂家，下一周期（${cycle}）起名单中的展示由编号改为企业名称。`)
  if (to === 'DESIGNATED')
    out.push(
      `只有所选的 ${whiteCount} 家厂家能在名录中看到并订阅你，对它们实名展示；其他厂家在名录中看不到你。`,
      `白名单以外、但当前已订阅你的厂家：本周期内不受影响，下一周期（${cycle}）起其名额释放，厂家可免费替换（具体处理规则待业务方确定），你无需操作。被订阅家数可能减少。`,
      '为保护订阅方，平台不显示白名单内哪些厂家已订阅你。',
    )
  if (to === 'NONE')
    out.push(
      '不上架后，你不再出现在任何厂家的名录中，不能被新订阅。',
      `当前 ${subs} 家订阅在本周期结束后（${cycle} 起）终止，厂家的名额释放并可免费替换（具体处理规则待业务方确定）。`,
      '不上架的企业可获得的行业对标数据范围可能少于上架企业。',
    )
  if (to !== 'NONE') out.push('实名、匿名、只对指定厂家可见三种方式享有的行业对标权益相同。')
  return out
}

/** 变更记录的类型。原型只有“上架方式”“企业画像”两种，接口多一种“上架状态”（申请、审核、下架） */
export const CHANGE_TYPE_NAME: Record<ListingChangeType, string> = { MODE: '上架方式', PROFILE: '企业画像', STATUS: '上架状态' }

const MINUTE_FORMAT = new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })

function parts(iso: string | undefined): Record<string, string> | null {
  if (!iso) return null
  const t = new Date(iso)
  if (Number.isNaN(t.getTime())) return null
  return Object.fromEntries(MINUTE_FORMAT.formatToParts(t).map((p) => [p.type, p.value]))
}

/** 接口里带时区的时间写成“2026-11-24 14:30”，一律按北京时间；没有或者不是时间写“—” */
export function minuteText(iso: string | undefined): string {
  const p = parts(iso)
  return p ? `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}` : NO_DATA
}

/** 只要日期：“2026-11-24” */
export function dayText(iso: string | undefined): string {
  const p = parts(iso)
  return p ? `${p.year}-${p.month}-${p.day}` : NO_DATA
}

/** “对厂家生效”一栏：接口给的是生效的时间，写成“2026-11-24 14:30 起”；等审核的没有生效时间，写“—” */
export function effectText(change: Pick<ListingChange, 'effectiveAt'>): string {
  return change.effectiveAt ? `${minuteText(change.effectiveAt)} 起` : NO_DATA
}

const ACTOR_NAME: Record<ListingActorType, string> = { ENTERPRISE: NO_DATA, OPERATOR: '平台运营', SYSTEM: '平台' }

/** “操作人”一栏：企业自己做的写姓名；平台运营和系统做的接口不给姓名 */
export function actorText(change: Pick<ListingChange, 'actorType' | 'actorName'>): string {
  return change.actorName || ACTOR_NAME[change.actorType]
}

const DELIST_REASON: Record<ListingDelistReason, string> = { ENTERPRISE: '企业改为不上架', OPERATOR: '平台运营下架', EXIT: '企业退出' }

export interface StateBanner {
  title: string
  lines: string[]
}

/** 不是“已上架”时页面上方的说明；已上架没有 */
export function stateBanner(mine: Pick<ListingMine, 'status' | 'requestedMode' | 'canApply' | 'appliedAt' | 'reviewedAt' | 'reviewNote' | 'delistedAt' | 'delistReason' | 'delistNote'>): StateBanner | null {
  if (mine.status === 'LISTED') return null
  const cannot = '现在还不能申请上架：准入通过以后才能申请，正在办理退出的企业不能申请。'
  if (mine.status === 'PENDING')
    return {
      title: '上架申请待审核',
      lines: [
        `申请的上架方式：${mine.requestedMode ? MODE_NAME[mine.requestedMode] : NO_DATA}；提交时间 ${minuteText(mine.appliedAt)}。平台运营审核通过以后才在名录中上架。`,
        '审核期间不能修改上架方式和企业画像，也不能撤回申请。',
      ],
    }
  if (mine.status === 'DELISTED') {
    const lines = [`下架时间 ${minuteText(mine.delistedAt)}；下架原因：${mine.delistReason ? DELIST_REASON[mine.delistReason] : NO_DATA}${mine.delistNote ? `（${mine.delistNote}）` : ''}。现在不在任何厂家的名录中。`]
    lines.push(mine.canApply ? '要重新上架：选一种上架方式、核对企业画像，然后“申请上架”，由平台运营审核。' : cannot)
    return { title: '已下架', lines }
  }
  const lines: string[] = []
  if (mine.reviewNote) lines.push(`最近一次上架申请没有通过（${minuteText(mine.reviewedAt)}）：${mine.reviewNote}`)
  lines.push(mine.canApply ? '还没有上架，现在不在任何厂家的名录中。选一种上架方式、填写企业画像，然后“申请上架”，由平台运营审核。' : `还没有上架，现在不在任何厂家的名录中。${cannot}`)
  return { title: '未上架', lines }
}

/** 数据管理员只读时的说明 */
export const READONLY_TIP = '数据管理员只能查看；上架方式和企业画像由企业管理员修改'
