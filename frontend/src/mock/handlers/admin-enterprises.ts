/* 平台运营后台“企业管理”页（PG-O02）基础部分的 mock：下游企业列表和详情、购买主体列表和详情。
 *
 * 示例数据和原型的企业管理页（docs/prototype/admin/enterprises.html）用的是同一份：那一页的下游企业是
 * 示例钢贸企业加 M.enterprises(59, 20261124)，上游购买主体是示例厂家和 M.MILLS 里的厂家。这些都在原型的公共脚本里，
 * 这里经 ../prototype 取（mock 读原型只走那一个文件），不读页面文件，也不另抄一份。
 * 页面自己的脚本里另有两类东西取不到，这里的处理是：
 *   - 算出来的（板块状态、入驻日期、入驻来源、关联集团）：页面是拿公共脚本里的 M.hash、M.rngOf 按固定的式子算的，
 *     这里用同样的函数、同样的式子再算一遍，得到的和页面上显示的一样；式子在 enterpriseOf 里，逐处写明；
 *   - 写死在页面脚本里的（示例钢贸企业的入驻日期、厂家的公司全称、除示例厂家以外各集团的关联企业）：
 *     不抄，改用公共脚本里已有的值，和页面有出入的地方逐处写明。
 * 原型里没有的字段（状态版本号、状态变化时间、认证时间、归并关系的标识和登记时间等）按已有的值推出来，也逐处写明。 */
import type {
  BuyerDetail,
  BuyerListItem,
  BuyerMember,
  BuyerMemberRole,
  EnterpriseDetail,
  EnterpriseIdentity,
  EnterpriseListItem,
  EnterpriseSectorStatus,
  EnterpriseSource,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

/** 原型公共脚本 M.enterprises 给出的一家企业（只列这里用到的字段） */
interface ProtoRawEnterprise {
  id: string
  name: string
  /** 入驻了几个月 */
  months: number
  /** 代理的品牌，写的是 M.MILLS 里的厂家简称 */
  brands: string[]
  /** 是不是厂家的关联企业 */
  related: boolean
}

/** 原型公共脚本 STP.MFRS 里的一个示例厂家（只列这里用到的字段） */
interface ProtoMfr {
  org: string
  short: string
  /** 归并在它名下的关联企业的名称 */
  members: string[]
  /** 哪些品种是关联的生产企业做的：品种对企业名称 */
  src: Record<string, string>
}

/** 列表里的一家下游企业 */
interface MockEnterprise {
  id: string
  name: string
  status: EnterpriseSectorStatus
  /** 入驻日期，2025-09-05 的样子 */
  joined: string
  source: EnterpriseSource
  /** 归并到的购买主体的编号；没有归并的没有 */
  groupId?: string
}

/** 购买主体下的一家企业 */
interface MockMember {
  enterpriseId: string
  name: string
  role: BuyerMemberRole
  identities: EnterpriseIdentity[]
  /** 归并关系的标识和登记日期；本部企业没有 */
  memberId?: string
  registered?: string
  /** 已登记、还没有复核的（./enterprise-ops 里登记的时候放进来；示例数据里原有的都已生效） */
  pending?: boolean
}

/** 一个上游购买主体 */
interface MockBuyer {
  id: string
  name: string
  members: MockMember[]
}

interface PageData {
  enterprises: MockEnterprise[]
  buyers: MockBuyer[]
}

/* 原型的企业管理页取下游企业时的两个参数：M.enterprises(59, 20261124) */
const LIST_SIZE = 59
const LIST_SEED = 20261124

let page: PageData | null = null

/** 原型的日期（2025-09-19）写成接口里的时间：当天零点，东八区 */
const atMidnight = (date: string): string => `${date}T00:00:00+08:00`

const today = (): string => proto<string>('M.TODAY')

/** 归并关系的标识：原型没有，用购买主体编号加企业编号 */
const memberIdOf = (buyerId: string, enterpriseId: string): string => `${buyerId}-${enterpriseId}`

/**
 * 一家下游企业在企业管理页上的样子。式子和原型页面脚本里的 enrich 一样（那一段在页面文件里，取不到，只能照着写）：
 * 用 M.hash(企业编号 + 'x') 做种子依次抽数，第二个数定板块状态；入驻日期是“今天”所在的月往前数 months 个月、
 * 日子是 1 加种子除以 27 的余数；入驻来源用 M.hash(企业编号 + 'src') 做种子抽一个数。
 */
function enterpriseOf(e: ProtoRawEnterprise, buyers: MockBuyer[]): MockEnterprise {
  const hash = proto<(s: string) => number>('M.hash')
  const rngOf = proto<(seed: number) => () => number>('M.rngOf')
  const dateStr = proto<(d: Date) => string>('STP.dateStr')
  const h = hash(`${e.id}x`)
  const r = rngOf(h)
  /* 第一个数页面用来定上架方式，这里用不到，但要抽掉，后面的数才对得上 */
  r()
  const s = r()
  /* 原型的列表里只有正常、暂停、退出三种，没有“入驻中”“退出冷静期”的示例 */
  const status: EnterpriseSectorStatus = s < 0.9 ? 'NORMAL' : s < 0.96 ? 'PAUSED' : 'EXITED'
  const [year, month] = today().split('-').map(Number)
  const joined = dateStr(new Date(year, month - 1 - e.months, 1 + (h % 27)))
  /* 比例和平台整体一致：厂家带动约 70%、一级代理带动约 11%、平台运营邀请约 15%、自主注册约 5% */
  const sr = rngOf(hash(`${e.id}src`))()
  const source: EnterpriseSource = sr < 0.695 ? 'MILL_REFERRAL' : sr < 0.803 ? 'AGENT_REFERRAL' : sr < 0.949 ? 'PLATFORM_INVITE' : 'SELF_REGISTERED'
  const enterprise: MockEnterprise = { id: e.id, name: e.name, status, joined, source }
  /* 页面上“关联集团”写的是第一个代理品牌加“集团”：对应那个厂家的购买主体 */
  const group = e.related ? buyers.find((b) => b.name.startsWith(e.brands[0])) : undefined
  if (group) enterprise.groupId = group.id
  return enterprise
}

function loadPage(): PageData {
  const steel = proto<ProtoMfr>('STP.MFRS.steel')
  const ns = proto<ProtoMfr>('STP.MFRS.ns')
  const producers = Object.values(steel.src)

  /* 上游购买主体：M.MILLS 里的十个厂家，加上非钢材的示例厂家。编号照页面的写法，U 加 20001 起的序号。
   * 页面上的公司全称（“金江钢铁股份有限公司”这样）只写在页面脚本里，这里只有示例厂家有全称，其余用公共脚本里的简称 */
  const mills = proto<string[]>('M.MILLS')
  const buyers: MockBuyer[] = [...mills.map((short) => (short === steel.short ? steel.org : short)), ns.org].map((name, i) => {
    const id = `U${20001 + i}`
    return { id, name, members: [{ enterpriseId: `${id}-0`, name, role: 'PRINCIPAL', identities: ['UPSTREAM'] }] }
  })
  /* 示例厂家归并的关联企业，和上游厂家端“购买主体”里的一致：出现在“哪些品种由关联企业生产”里的是关联生产企业，其余是关联贸易公司。
   * 原型的成员只有名称，没有企业编号和登记日期：编号用购买主体编号加序号，登记日期用原型的“今天” */
  const steelBuyer = buyers[0]
  steel.members.forEach((name, i) => {
    const isProducer = producers.includes(name)
    const enterpriseId = `${steelBuyer.id}-${i + 1}`
    steelBuyer.members.push({
      enterpriseId,
      name,
      role: isProducer ? 'AFFILIATED_MILL' : 'AFFILIATED_TRADER',
      identities: [isProducer ? 'UPSTREAM' : 'DOWNSTREAM'],
      memberId: memberIdOf(steelBuyer.id, enterpriseId),
      registered: today(),
    })
  })

  /* 下游企业：示例钢贸企业排第一，后面是 M.enterprises 的 59 家，和页面一样。
   * 示例钢贸企业的编号比 59 家里的第一家小 1（页面上是 E100000）；它是厂家带动来的（M.REF.hy 里有带动它的厂家），状态正常；
   * 页面上它的入驻日期 2025-09-19 只写在页面脚本里，这里用公共脚本里它确认带动关系的日期 */
  const raw = proto<(n: number, seed: number) => ProtoRawEnterprise[]>('M.enterprises')(LIST_SIZE, LIST_SEED)
  const example: MockEnterprise = {
    id: `E${Number(raw[0].id.slice(1)) - 1}`,
    name: proto<string>('STP.ENTS.steel.org'),
    status: 'NORMAL',
    joined: proto<string>('M.REF.hy.confirmedAt'),
    source: 'MILL_REFERRAL',
  }
  const enterprises = [example, ...raw.map((e) => enterpriseOf(e, buyers))]

  /* 页面上除示例厂家以外各集团的关联企业是页面脚本按家数编出来的名字，这里不编：
   * 标了“关联企业”的下游企业归到它“关联集团”对应的购买主体下，列表、企业详情、购买主体详情三处对得上 */
  for (const e of enterprises) {
    const group = buyers.find((b) => b.id === e.groupId)
    group?.members.push({ enterpriseId: e.id, name: e.name, role: 'AFFILIATED_TRADER', identities: ['DOWNSTREAM'], memberId: memberIdOf(group.id, e.id), registered: e.joined })
  }
  return { enterprises, buyers }
}

/** 企业管理页的示例数据 */
export function prototypeEnterprisePage(): PageData {
  return (page ??= loadPage())
}

/* 原型没有状态版本号：按“走到这个状态最少要变几次”给 */
const VERSION_OF: Record<EnterpriseSectorStatus, number> = { ONBOARDING: 1, NORMAL: 2, PAUSED: 3, EXITING: 3, EXITED: 4 }

const buyerById = (id: string | undefined): MockBuyer | undefined => prototypeEnterprisePage().buyers.find((b) => b.id === id)

function listItemOf(e: MockEnterprise): EnterpriseListItem {
  const item: EnterpriseListItem = {
    enterpriseId: e.id,
    name: e.name,
    sectorStatus: e.status,
    /* 原型没有状态变化的时间，用入驻日期 */
    statusChangedAt: atMidnight(e.joined),
    joinedAt: atMidnight(e.joined),
    source: e.source,
    /* 原型里标了“关联企业”的是厂家关联的贸易公司，其余是贸易企业 */
    enterpriseType: e.groupId ? 'AFFILIATED_TRADER' : 'TRADER',
    identities: ['DOWNSTREAM'],
  }
  const group = buyerById(e.groupId)
  if (group) item.group = { buyerId: group.id, name: group.name }
  return item
}

function detailOf(e: MockEnterprise): EnterpriseDetail {
  const item = listItemOf(e)
  const detail: EnterpriseDetail = {
    enterpriseId: item.enterpriseId,
    name: item.name,
    /* 原型详情里的统一社会信用代码是“9132”开头、中间盖住的示例；这里按接口的掩码规则写：18 位，留前 4 位和后 4 位 */
    creditCodeMasked: `9132${'*'.repeat(10)}${e.id.slice(-3)}X`,
    sectorStatus: item.sectorStatus,
    statusVersion: VERSION_OF[item.sectorStatus],
    statusChangedAt: item.statusChangedAt,
    uploadAccepted: item.sectorStatus === 'NORMAL' || item.sectorStatus === 'ONBOARDING',
    joinedAt: item.joinedAt,
    /* 原型只写了“已认证（货袋子平台）”，没有认证时间，用入驻日期 */
    certifiedAt: item.joinedAt,
    source: item.source,
    enterpriseType: item.enterpriseType,
    identities: item.identities,
  }
  if (item.sectorStatus === 'PAUSED') detail.pausedBy = 'ENTERPRISE'
  if (item.sectorStatus === 'EXITED') {
    /* 原型没有退出的时间：按冷静期 7 天，到今天结束 */
    const end = new Date(`${today()}T00:00:00+08:00`)
    detail.coolingOffEndsAt = atMidnight(today())
    detail.exitRequestedAt = atMidnight(new Date(end.getTime() - 7 * 86400000 + 8 * 3600000).toISOString().slice(0, 10))
  }
  const group = buyerById(e.groupId)
  if (group) {
    detail.affiliation = {
      memberId: memberIdOf(group.id, e.id),
      buyerId: group.id,
      buyerName: group.name,
      role: 'AFFILIATED_TRADER',
      /* 原型写的来源是“企业申报，运营核实” */
      basis: 'SELF_DECLARED',
      status: 'ACTIVE',
      registeredAt: item.joinedAt,
    }
  }
  return detail
}

function buyerItemOf(b: MockBuyer): BuyerListItem {
  return {
    buyerId: b.id,
    name: b.name,
    buyerType: b.members.filter((m) => !m.pending).length > 1 ? 'GROUP' : 'SINGLE',
    principalEnterpriseId: b.members[0].enterpriseId,
    /* 本部加已生效的关联企业；待复核的不算 */
    enterpriseCount: b.members.filter((m) => !m.pending).length,
  }
}

function buyerDetailOf(b: MockBuyer): BuyerDetail {
  /* 和后端一样：本部在最前，然后是已生效的，最后是待复核的 */
  const members = [...b.members.filter((m) => !m.pending), ...b.members.filter((m) => m.pending)].map((m): BuyerMember => {
    const member: BuyerMember = { enterpriseId: m.enterpriseId, name: m.name, role: m.role, status: m.pending ? 'PENDING_REVIEW' : 'ACTIVE', identities: m.identities }
    if (m.memberId && m.registered) {
      member.memberId = m.memberId
      /* 关联依据：下游企业详情里写的是“企业申报，运营核实”，两处用同一个 */
      member.basis = 'SELF_DECLARED'
      member.registeredAt = atMidnight(m.registered)
    }
    return member
  })
  return { ...buyerItemOf(b), members }
}

const NOT_LOGGED_IN = '未登录或登录已失效，请重新登录'
const FORBIDDEN = '没有权限执行该操作'

/** 和后端一样：没登录 1101；不是平台运营后台的人 1102（mock 的运营身份是原型的运营主管，有企业管理的权限） */
function requireOperator(): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== 'admin') throw mockError(1102, FORBIDDEN)
}

/** mock 的游标就是从第几条开始 */
function pageOf<T>(all: T[], cursor: string | undefined, pageSize: number | undefined): { items: T[]; nextCursor?: string } {
  const size = pageSize ?? 20
  if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '请求参数格式不正确：pageSize')
  const from = cursor === undefined ? 0 : Number(cursor)
  if (!Number.isInteger(from) || from < 0) throw mockError(2003, '分页游标无效')
  const items = all.slice(from, from + size)
  return from + size < all.length ? { items, nextCursor: String(from + size) } : { items }
}

const asAdmin = (): void => {
  writeMockSession({ loggedIn: true, portal: 'admin' })
}

export function adminEnterpriseMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listAdminEnterprises', {
    handler({ params }) {
      requireOperator()
      const kw = params.keyword?.trim()
      const rows = prototypeEnterprisePage()
        .enterprises.map(listItemOf)
        /* 和后端一样：关键字是企业编号时精确找，否则按名称的开头找 */
        .filter((e) => !kw || e.enterpriseId === kw || e.name.startsWith(kw))
        .filter((e) => !params.status || e.sectorStatus === params.status)
        .filter((e) => !params.source || e.source === params.source)
      return pageOf(rows, params.cursor, params.pageSize)
    },
    examples: [
      { name: '第一页', before: asAdmin },
      { name: '每页 10 家，第二页', params: { cursor: '10', pageSize: 10 }, before: asAdmin },
      { name: '筛已暂停', params: { status: 'PAUSED' }, before: asAdmin },
      { name: '筛厂家带动，按名称开头找', params: { source: 'MILL_REFERRAL', keyword: '苏州' }, before: asAdmin },
      { name: '按企业编号找', params: { keyword: 'E100000' }, before: asAdmin },
      { name: '游标不对', params: { cursor: 'x' }, before: asAdmin, error: 2003 },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '上游厂家端的人拿不到', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('getAdminEnterprise', {
    handler({ params }) {
      requireOperator()
      const found = prototypeEnterprisePage().enterprises.find((e) => e.id === params.enterpriseId)
      if (!found) throw mockError(3660, '企业不存在', 404)
      return detailOf(found)
    },
    examples: [
      { name: '示例钢贸企业', params: { enterpriseId: 'E100000' }, before: asAdmin },
      { name: '列表里的第二家', params: { enterpriseId: 'E100001' }, before: asAdmin },
      { name: '归并在集团下的关联企业', params: { enterpriseId: 'E100003' }, before: asAdmin },
      { name: '没有这家企业', params: { enterpriseId: 'E999999' }, before: asAdmin, error: 3660 },
      { name: '下游钢贸端的人拿不到', params: { enterpriseId: 'E100000' }, before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  mocks.define('listAdminBuyers', {
    handler({ params }) {
      requireOperator()
      return pageOf(prototypeEnterprisePage().buyers.map(buyerItemOf), params.cursor, params.pageSize)
    },
    examples: [
      { name: '第一页', before: asAdmin },
      { name: '每页 5 个，第二页', params: { cursor: '5', pageSize: 5 }, before: asAdmin },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('getAdminBuyer', {
    handler({ params }) {
      requireOperator()
      const found = prototypeEnterprisePage().buyers.find((b) => b.id === params.buyerId)
      if (!found) throw mockError(3670, '购买主体不存在', 404)
      return buyerDetailOf(found)
    },
    examples: [
      { name: '示例厂家所在的集团', params: { buyerId: 'U20001' }, before: asAdmin },
      { name: '只有本部的购买主体', params: { buyerId: 'U20002' }, before: asAdmin },
      { name: '名下有下游关联企业的集团', params: { buyerId: 'U20007' }, before: asAdmin },
      { name: '没有这个购买主体', params: { buyerId: 'U99999' }, before: asAdmin, error: 3670 },
      { name: '上游厂家端的人拿不到', params: { buyerId: 'U20001' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })
}
