/* 正式契约的 mock（src/mock/handlers/）：每个 mock 的返回符合契约里这个操作的响应结构。
 * 契约改了而 mock 没跟上，这里就失败。检查的办法和夹具契约的一样（tests/helpers/mock-conformance.ts），
 * 那一套办法拦不拦得住，由 tests/mock/mechanism.test.ts 用故意改坏的契约证明。 */
import { describe, expect, it } from 'vitest'
import { OPERATIONS } from '@/api/operations'
import { mocks } from '@/mock/handlers'
import { mockSessionOf } from '@/mock/handlers/session'
import { readMockSession, writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'
import { mainContracts } from '../helpers/contracts'
import { alteredContracts, checkMocks } from '../helpers/mock-conformance'

/* 契约里有、但暂时还没有 mock 的操作，连同原因。没有特别的原因就应该是空的：
 * 新接口进了契约，就给它登记一个 mock，前端才能不等后端先把页面做起来。 */
const PENDING: Record<string, string> = {
  approveParamChangeCancel:
    'T-M0-12 返工（生效前撤销要另一人复核）只做了后端和契约；参数中心的 mock 还是老流程，没有“撤销待复核”，归做防反推参数页的任务（T-M4-15）连同页面一起补',
  rejectParamChangeCancel: '同 approveParamChangeCancel',
}

const contracts = mainContracts()

/* 会话的结构只在业务后台的契约里；别的应用的契约文件原样不动 */
const alteredSessionContracts = (change: Parameters<typeof alteredContracts>[1]): ReturnType<typeof alteredContracts> =>
  alteredContracts(contracts, (d) => {
    if (d.components.schemas.Session) change(d)
  })

describe('正式契约的 mock', () => {
  it('每个 mock 的示例请求和返回都符合契约', async () => {
    expect(await checkMocks(mocks, contracts)).toEqual([])
  })

  it('契约里的每个操作都有 mock（暂时没有的要写在 PENDING 里并说明原因）', () => {
    const mocked = mocks.ids()
    const missing = Object.keys(OPERATIONS).filter((id) => !mocked.includes(id) && !(id in PENDING))
    expect(missing, '这些操作还没有 mock：在 src/mock/handlers/ 里登记').toEqual([])
    expect(Object.keys(PENDING).filter((id) => mocked.includes(id) || !(id in OPERATIONS)), 'PENDING 里这些已经有 mock 或已经不在契约里，可以删掉').toEqual([])
  })

  it('会话契约改了而 mock 没跟上会被查出来', async () => {
    const more = await checkMocks(mocks, alteredSessionContracts((d) => { d.components.schemas.Session.properties.tenantName = { type: 'string' }; d.components.schemas.Session.required.push('tenantName') }))
    expect(more.join('\n')).toContain('getSession「示例厂家（上游厂家端）」 的返回：响应 200.data.tenantName：契约里是必有的，现在没有')
    const less = await checkMocks(mocks, alteredSessionContracts((d) => delete d.components.schemas.UpstreamContext.properties.priceGateOpen))
    expect(less.join('\n')).toContain('data.upstream.priceGateOpen：契约里没有这个字段')
    const body = await checkMocks(mocks, alteredSessionContracts((d) => (d.components.schemas.Portal.enum = ['upstream', 'downstream'])))
    expect(body.join('\n')).toContain('switchPortal「切到平台运营后台」 的示例请求：请求体.portal：值 "admin" 不在契约的枚举里')
  })
})

describe('会话的 mock 用的是原型的示例身份', () => {
  it('示例厂家、示例经销企业、运营人员', () => {
    expect(mockSessionOf('upstream')).toEqual({
      userName: '周立明',
      account: 'zhoulm',
      orgName: '东岳钢铁集团有限公司',
      orgShortName: '东岳钢铁',
      portal: 'upstream',
      portals: ['upstream', 'downstream', 'admin'],
      roles: ['UP_ADMIN'],
      roleName: '企业管理员',
      upstream: { qualStatus: 'ok', hasSteelQual: true, priceGateOpen: false },
      unreadCount: 3,
    })
    expect(mockSessionOf('downstream')).toMatchObject({ userName: '陈海峰', orgName: '苏州恒运钢铁贸易有限公司', orgShortName: '苏州恒运', roles: ['DN_ADMIN'], roleName: '企业管理员', unreadCount: 3 })
    expect(mockSessionOf('downstream').upstream).toBeUndefined()
    expect(mockSessionOf('admin')).toMatchObject({ userName: '林若彤', orgName: '货袋子平台 · 数据板块', roles: ['OP_OPERATOR'], roleName: '运营主管', unreadCount: 12 })
    expect(mockSessionOf('admin').orgShortName).toBeUndefined()
  })

  it('取会话：按 mock 会话的状态返回；没有登录是 1101', async () => {
    expect(readMockSession()).toEqual({ loggedIn: true, portal: 'upstream' })
    expect(await callMock(mocks, 'getSession', {})).toMatchObject({ status: 200, body: { code: 0, data: { userName: '周立明', portal: 'upstream' } } })
    writeMockSession({ portal: 'admin' })
    expect(await callMock(mocks, 'getSession', {})).toMatchObject({ body: { data: { userName: '林若彤', portal: 'admin' } } })
    writeMockSession({ loggedIn: false })
    expect(await callMock(mocks, 'getSession', {})).toMatchObject({ status: 401, body: { code: 1101, data: null } })
  })

  it('切换身份：之后取会话就是新的身份', async () => {
    expect(await callMock(mocks, 'switchPortal', { body: { portal: 'downstream' } })).toMatchObject({ status: 200, body: { code: 0, data: { portal: 'downstream', userName: '陈海峰' } } })
    expect(readMockSession().portal).toBe('downstream')
    expect(await callMock(mocks, 'getSession', {})).toMatchObject({ body: { data: { portal: 'downstream' } } })
    expect(await callMock(mocks, 'switchPortal', { body: { portal: 'root' } })).toMatchObject({ status: 400, body: { code: 2002 } })
    writeMockSession({ loggedIn: false })
    expect(await callMock(mocks, 'switchPortal', { body: { portal: 'admin' } })).toMatchObject({ status: 401, body: { code: 1101 } })
  })

  it('存下来的状态被改坏了也不出错', () => {
    window.localStorage.setItem('stp-mock-session', '{不是 JSON')
    expect(readMockSession()).toEqual({ loggedIn: true, portal: 'upstream' })
    window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: 'no', portal: 'root' }))
    expect(readMockSession()).toEqual({ loggedIn: true, portal: 'upstream' })
  })
})
