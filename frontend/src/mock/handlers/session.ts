/* 会话接口的 mock（getSession、switchPortal）。
 * 用的是原型里的三个示例身份：上游厂家端的示例厂家、下游钢贸端的示例钢贸企业、平台运营后台的运营人员。
 * 企业名称、姓名、角色名称、资格状态、价格闸口都直接取原型的数据，不在这里另写一份。
 * 和原型一样，这个示例账号三个端都能进（真实的账号一般只有一种或两种身份）。 */
import type { Portal, QualStatus, Session } from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { PORTAL_KEYS, ROLE, type RoleCode } from '@/config/roles'
import { proto, protoSourceMatch } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

interface ProtoPortal {
  org: string
  user: string
  role: string
}

interface ProtoOrg {
  org: string
  short: string
  steel?: boolean
}

/* 原型的示例身份在各端都是管理员一级的角色。原型运营人员的角色名是“运营主管”，对应的角色编码是运营 */
const MOCK_ROLE: Record<Portal, RoleCode> = { upstream: ROLE.UP_ADMIN, downstream: ROLE.DN_ADMIN, admin: ROLE.OP_OPERATOR }

/* 原型的资格状态只有四种，“审核中”对应契约里的“待初审” */
const QUAL_FROM_PROTO: Record<string, QualStatus> = { ok: 'ok', none: 'none', wait: 'wait1', rejected: 'rejected' }

/* 登录账号。原型只在水印里写了示例厂家的账号；另外两个身份原型没有账号，按同样的写法（姓的全拼加名的首字母）补的 */
const ACCOUNT_FALLBACK: Record<Portal, string> = { upstream: 'zhoulm', downstream: 'chenhf', admin: 'linrt' }

function accountOf(portal: Portal): string {
  if (portal === 'upstream') return protoSourceMatch(/' ([a-z]+) \d{4}-\d{2}-\d{2}'/)?.[0] ?? ACCOUNT_FALLBACK.upstream
  return ACCOUNT_FALLBACK[portal]
}

/** 原型右上角消息图标上的未读数：写在原型的页面框架里，运营后台一个数，另外两个端一个数 */
function unreadOf(portal: Portal): number | undefined {
  const m = protoSourceMatch(/portal==='admin'\?(\d+):(\d+)/)
  if (!m) return undefined
  return Number(portal === 'admin' ? m[0] : m[1])
}

export function mockSessionOf(portal: Portal): Session {
  const p = proto<Record<Portal, ProtoPortal>>('STP.PORTALS')[portal]
  const state = proto<Record<string, string>>('STP.state')
  const session: Session = {
    userName: p.user,
    account: accountOf(portal),
    orgName: p.org,
    portal,
    portals: [...PORTAL_KEYS],
    roles: [MOCK_ROLE[portal]],
    roleName: p.role,
  }
  if (portal === 'upstream') {
    const mfr = proto<Record<string, ProtoOrg>>('STP.MFRS')[state.mfr]
    session.orgShortName = mfr.short
    session.upstream = {
      qualStatus: QUAL_FROM_PROTO[state.qual] ?? 'none',
      hasSteelQual: mfr.steel === true,
      priceGateOpen: state.gate === 'open',
    }
  }
  if (portal === 'downstream') session.orgShortName = proto<Record<string, ProtoOrg>>('STP.ENTS')[state.ent].short
  const unread = unreadOf(portal)
  if (unread !== undefined) session.unreadCount = unread
  return session
}

const NOT_LOGGED_IN = '未登录或登录已失效，请重新登录'

export function sessionMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('getSession', {
    handler() {
      const s = readMockSession()
      if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
      return mockSessionOf(s.portal)
    },
    examples: [
      { name: '示例厂家（上游厂家端）', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }) },
      { name: '示例钢贸企业（下游钢贸端）', before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }) },
      { name: '运营人员（平台运营后台）', before: () => writeMockSession({ loggedIn: true, portal: 'admin' }) },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('switchPortal', {
    handler({ body }) {
      const s = readMockSession()
      if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
      if (!PORTAL_KEYS.includes(body.portal)) throw mockError(2002, '请求参数不正确：portal')
      return mockSessionOf(writeMockSession({ portal: body.portal }).portal)
    },
    examples: [
      { name: '切到下游钢贸端', body: { portal: 'downstream' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }) },
      { name: '切到平台运营后台', body: { portal: 'admin' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }) },
      { name: '切回上游厂家端', body: { portal: 'upstream' }, before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }) },
      { name: '没有登录时切换', body: { portal: 'downstream' }, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })
}
