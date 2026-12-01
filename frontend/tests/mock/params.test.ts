/* 参数中心的 mock（src/mock/handlers/params.ts）：返回的结构由 conformance.test.ts 按契约核对，这里看两件事。
 * 一是示例数据和原型对得上：那几样数据写在原型“防反推参数”页自己的脚本里，mock 里是照着转写的，
 * 这里每次读原型的那一页逐项比，原型改了就失败，回去照着改 mock 里 PROTO_ 开头的常量。
 * 二是几条和后端一样的规则在 mock 里也成立，页面照着 mock 做出来换到后端不用改。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type { ParamChangeDetail, ParamChangePage, ParamList } from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import { PROTO_HISTORY, PROTO_ME, PROTO_PARAMS, PROTO_PENDING, PROTO_VERSION, resetParamMocks } from '@/mock/handlers/params'
import { prototypeGlobals } from '@/mock/prototype'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'
import { readProto } from '../helpers/prototype'

const page = readProto('admin/privacy-params.html')

/* “品名以下查询的整周期”“回补生效周期”“最小回补批量”三项的取值，页面是由 mock.js 里的示例数据配置（M.DIM_OPT、M.BACKFILL）
 * 算出来的：先算出四个常量（WHOLE_LV、WHOLE_V、BF_V、BF_OPTS），参数清单和变更记录里再引用它们。
 * 这里把页面脚本里这四行原样取出来，和原型的示例数据（M）一起交给下面的 evaluate 执行。 */
const PROTO_M = prototypeGlobals().M as { BACKFILL: { minBatch: number; cycle: string } }
const PAGE_CONSTS = ['WHOLE_LV', 'WHOLE_V', 'BF_V', 'BF_OPTS'].map((name) => {
  const m = new RegExp(`^\\s*(const ${name} = .*;)\\s*$`, 'm').exec(page)
  if (!m) throw new Error(`原型的防反推参数页里找不到常量 ${name}，页面的结构可能变了`)
  return m[1]
})

/* 原型页面的脚本是普通的对象字面量，只能这样取值；内容来自仓库里的文件，不是外来输入 */
function evaluate<T>(literal: string): T {
  return new Function('M', `${PAGE_CONSTS.join('\n')}\nreturn (${literal})`)(PROTO_M) as T
}

function section(pattern: RegExp): string {
  const m = pattern.exec(page)
  expect(m, `原型的防反推参数页里找不到 ${pattern}，页面的结构可能变了`).not.toBeNull()
  return m![1]
}

async function data<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await callMock(mocks, operationId, req)
  expect(res.status, JSON.stringify(res.body)).toBe(200)
  return (res.body as { data: T }).data
}

beforeEach(() => {
  resetParamMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
})

describe('参数中心的 mock 用的是原型页面的示例数据', () => {
  it('参数清单和原型页面脚本里的一字不差', () => {
    const rows = Array.from(page.matchAll(/^\s*P\((\{.*\})\),?\s*$/gm), (m) => evaluate<unknown>(m[1]))
    /* 业务方 2026-12-01 确认的取值：每旬 1 次、5 家（需求文档 V0.14） */
    expect(PROTO_M.BACKFILL).toMatchObject({ cycle: '旬', minBatch: 5 })
    expect(rows).toHaveLength(23)
    expect(PROTO_PARAMS).toEqual(rows)
  })

  it('待复核的变更、变更记录、当前操作人、参数版本和原型页面脚本里的一字不差', () => {
    expect(PROTO_PENDING).toEqual(evaluate(`[${section(/pending: \[\n([\s\S]*?)\],\n\s*history: \[/)}]`))
    expect(PROTO_HISTORY).toEqual(evaluate(`[${section(/history: \[\n([\s\S]*?)\],\n\s*both:/)}]`))
    expect(PROTO_ME).toBe(section(/\bme: '([^']+)'/))
    expect(PROTO_VERSION).toBe(Number(section(/\bver: (\d+)/)))
  })

  it('参数列表：原型的 23 项里后端登记了的 21 项，取值是原型页面上的现行值', async () => {
    const list = await data<ParamList>('listParams')
    expect(list.revision).toBe(PROTO_VERSION)
    expect(list.items).toHaveLength(21)
    expect(list.items.map((i) => i.name)).toEqual(PROTO_PARAMS.filter((p) => p.id !== 'spec' && p.id !== 'whole').map((p) => p.name))
    expect(list.items.find((i) => i.code === 'disclosure.k')).toMatchObject({ value: '5', valueLabel: '5 家', min: '3', max: '50', usingDefault: true, versionNo: 0 })
    expect(list.items.find((i) => i.code === 'price.finestTime')).toMatchObject({ value: 'DAY_T1', valueLabel: '日，T+1', inFlight: { changeNo: 'CHG-20261123-01', status: 'IN_REVIEW', afterValue: 'DAY_T3' } })
  })

  it('变更记录：原型里一条变更改一个参数的四条；一次配置很多项的三条不返回', async () => {
    const { items } = await data<ParamChangePage>('listParamChanges')
    expect(items.map((c) => [c.changeNo, c.objectKey, c.status])).toEqual([
      ['CHG-20261123-01', 'price.finestTime', 'IN_REVIEW'],
      ['CHG-20261013-01', 'price.kPrice', 'EFFECTIVE'],
      ['CHG-20260922-01', 'trade.replaceRatioMax', 'EFFECTIVE'],
      ['CHG-20260918-02', 'disclosure.dominance2', 'REJECTED'],
    ])
  })
})

describe('参数变更的 mock 和后端一样的规则', () => {
  const submit = { paramType: 'PLATFORM_PARAM', objectKey: 'disclosure.k', value: '6', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: '2026-12-15T00:00:00+08:00', announceDays: 7 }

  it('提交人不能复核自己提交的变更（1530），可以撤回；撤回以后同一个参数可以再提交', async () => {
    const created = await data<ParamChangeDetail>('submitParamChange', { body: submit })
    expect(created.change).toMatchObject({ status: 'IN_REVIEW', submittedByMe: true, canApprove: false, canWithdraw: true })
    const id = { changeId: created.change.changeId }
    expect(await callMock(mocks, 'approveParamChange', { params: id, body: {} })).toMatchObject({ status: 403, body: { code: 1530 } })
    expect(await callMock(mocks, 'rejectParamChange', { params: id, body: { comment: '不同意' } })).toMatchObject({ status: 403, body: { code: 1530 } })
    expect(await callMock(mocks, 'submitParamChange', { body: submit })).toMatchObject({ status: 409, body: { code: 3531 } })
    expect((await data<ParamChangeDetail>('withdrawParamChange', { params: id })).change.status).toBe('WITHDRAWN')
    expect((await data<ParamChangeDetail>('submitParamChange', { body: submit })).change.status).toBe('IN_REVIEW')
  })

  it('别人提交的变更：复核通过以后是待生效，不能再复核，可以在生效前撤销', async () => {
    const { items } = await data<ParamChangePage>('listParamChanges', { params: { scope: 'TO_REVIEW' } })
    expect(items.map((c) => c.changeNo)).toEqual(['CHG-20261123-01'])
    const id = { changeId: items[0].changeId }
    expect(await callMock(mocks, 'withdrawParamChange', { params: id })).toMatchObject({ status: 403, body: { code: 1102 } })
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: id, body: {} })
    expect(approved.change).toMatchObject({ status: 'PENDING_EFFECTIVE', reviewerName: PROTO_ME, canApprove: false, canCancel: true })
    expect(await callMock(mocks, 'approveParamChange', { params: id, body: {} })).toMatchObject({ status: 409, body: { code: 3102 } })
    expect(await callMock(mocks, 'cancelParamChange', { params: id, body: { reason: ' ' } })).toMatchObject({ status: 400, body: { code: 2002 } })
    expect((await data<ParamChangeDetail>('cancelParamChange', { params: id, body: { reason: '法务意见有调整' } })).change.status).toBe('WITHDRAWN')
  })

  it('不是运营后台的人一律 1102，没有登录 1101', async () => {
    writeMockSession({ loggedIn: true, portal: 'downstream' })
    expect(await callMock(mocks, 'listParams', {})).toMatchObject({ status: 403, body: { code: 1102 } })
    expect(await callMock(mocks, 'submitParamChange', { body: submit })).toMatchObject({ status: 403, body: { code: 1102 } })
    writeMockSession({ loggedIn: false })
    expect(await callMock(mocks, 'listParamChanges', {})).toMatchObject({ status: 401, body: { code: 1101 } })
  })
})
