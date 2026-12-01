/* 参数中心的 mock（src/mock/handlers/params.ts）：返回的结构由 conformance.test.ts 按契约核对，这里看两件事。
 * 一是示例数据和原型对得上：那几样数据写在原型“防反推参数”页自己的脚本里，mock 里是照着转写的，
 * 这里每次读原型的那一页逐项比，原型改了就失败，回去照着改 mock 里 PROTO_ 开头的常量。
 * 二是几条和后端一样的规则在 mock 里也成立，页面照着 mock 做出来换到后端不用改。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type { ParamChangeDetail, ParamChangePage, ParamList, ParamVersion } from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import { PROTO_HISTORY, PROTO_ME, PROTO_PARAMS, PROTO_PENDING, PROTO_VERSION, mockDayAfter, resetParamMocks, setParamMockSubmitter } from '@/mock/handlers/params'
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
  /* 默认值上单独调大 k 和后端一样被“最小回补批量不能小于 k”拦住（OQ-287），所以拿 k_价从 8 调到 9 当例子；生效时间相对今天算 */
  const submit = { paramType: 'PLATFORM_PARAM', objectKey: 'price.kPrice', value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }
  const instant = { paramType: 'PLATFORM_PARAM', reason: '按法务意见收紧', effectiveMode: 'ON_APPROVAL' }
  const rejected = async (body: Record<string, unknown>, status: number, code: number, message?: string): Promise<void> => {
    const res = await callMock(mocks, 'submitParamChange', { body })
    expect(res, JSON.stringify(body)).toMatchObject({ status, body: message === undefined ? { code } : { code, message } })
  }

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

  it('单项提交也查参数之间的约束（3533），新值要同时满足对方现行的值和在途的值；k 被最小回补批量拦住时提示可以用两项一起改', async () => {
    const hint = '最小回补批量不能小于 k。可以用“两项一起改”，在一张变更单里同时调大 k 和最小回补批量'
    await rejected({ ...instant, objectKey: 'disclosure.k', value: '6' }, 409, 3533, hint)
    /* 别的约束先查，先拦住的提示不动：k 调到 9 先撞 k_价（8） */
    await rejected({ ...instant, objectKey: 'disclosure.k', value: '9' }, 409, 3533, '价格的最小有价企业数 k_价不能低于 k')
    await rejected({ ...instant, objectKey: 'disclosure.k', value: '21' }, 409, 3533, 'k 不能大于最小数据池企业数 N_min')
    await rejected({ ...submit, objectKey: 'disclosure.minBackfillBatch', value: '4' }, 409, 3533, '最小回补批量不能小于 k')
    await rejected({ ...submit, objectKey: 'price.kPrice', value: '4' }, 409, 3533, '价格的最小有价企业数 k_价不能低于 k')
    await rejected({ ...submit, objectKey: 'disclosure.dominance1', value: '85' }, 409, 3533, '优势度 1 不能大于优势度 2')
    await rejected({ ...submit, objectKey: 'price.dominance2', value: '45' }, 409, 3533, '价格优势度 1 不能大于价格优势度 2')
    expect((await data<ParamChangePage>('listParamChanges', { params: { status: 'IN_REVIEW' } })).items.map((c) => c.changeNo)).toEqual(['CHG-20261123-01'])

    /* 最小回补批量先提交调到 10（在途）：k 调到 6 还要满足它现行的 5，仍然拦住，这时不再指两项一起改（有在途的，一起改也提交不了） */
    expect((await data<ParamChangeDetail>('submitParamChange', { body: { ...instant, objectKey: 'disclosure.minBackfillBatch', value: '10' } })).change).toMatchObject({ status: 'IN_REVIEW', direction: 'TIGHTEN' })
    await rejected({ ...instant, objectKey: 'disclosure.k', value: '6' }, 409, 3533, '最小回补批量不能小于 k')
    /* k_价在途的值是 9 时，k 可以到 8（现行 8、在途 9 都满足）……但还有最小回补批量现行的 5 拦着，所以拿优势度看在途的值 */
    expect((await data<ParamChangeDetail>('submitParamChange', { body: { ...instant, objectKey: 'disclosure.dominance2', value: '60' } })).change.direction).toBe('TIGHTEN')
    await rejected({ ...submit, objectKey: 'disclosure.dominance1', value: '65' }, 409, 3533, '优势度 1 不能大于优势度 2')
  })

  it('单项提交的取值、方向、生效时间、公告天数和后端一样', async () => {
    await rejected({ ...instant, objectKey: 'price.kPrice', value: '51' }, 400, 2530)
    await rejected({ ...instant, objectKey: 'price.kPrice', value: '8.5' }, 400, 2530)
    await rejected({ ...instant, objectKey: 'price.finestTime', value: 'YEAR' }, 400, 2530)
    await rejected({ ...instant, objectKey: 'price.kPrice', value: '8' }, 409, 3532)
    /* 放宽的（k_价调小、优势度调大、选项往前）至少提前 7 天公告，并且要指定生效时间 */
    await rejected({ ...instant, objectKey: 'price.kPrice', value: '7' }, 400, 2531, '要提前公告的变更须指定生效时间')
    await rejected({ ...instant, objectKey: 'price.kPrice', value: '7', announceDays: 0 }, 400, 2532, '这条变更至少要提前 7 天公告')
    await rejected({ ...submit, objectKey: 'price.dominance1', value: '55', announceDays: 6 }, 400, 2532)
    await rejected({ ...submit, objectKey: 'price.kPrice', value: '7', effectiveAt: mockDayAfter(7) }, 400, 2531)
    /* 说不清方向的（一组整数）按放宽对待 */
    await rejected({ ...instant, objectKey: 'disclosure.contributorBands', value: '5,10,20,100', announceDays: 0 }, 400, 2532)
    /* 生效时间：指定时间的必填、要晚于现在、最晚 366 天；复核通过后即生效的不填 */
    await rejected({ ...submit, effectiveAt: undefined }, 400, 2531, '请填写生效时间')
    await rejected({ ...submit, effectiveAt: mockDayAfter(0) }, 400, 2531, '生效时间要晚于现在')
    await rejected({ ...submit, effectiveAt: mockDayAfter(368), announceDays: 0 }, 400, 2531)
    await rejected({ ...instant, objectKey: 'price.kPrice', value: '9', effectiveAt: mockDayAfter(14) }, 400, 2531)
    await rejected({ ...submit, announceDays: 15 }, 400, 2531)
    expect((await data<ParamChangePage>('listParamChanges', { params: { status: 'IN_REVIEW' } })).items).toHaveLength(1)

    const loosen = await data<ParamChangeDetail>('submitParamChange', { body: { ...submit, value: '7', effectiveAt: mockDayAfter(8) } })
    expect(loosen.change).toMatchObject({ direction: 'LOOSEN', announceDays: 7, beforeLabel: '8 家', afterLabel: '7 家' })
    const earlier = await data<ParamChangeDetail>('submitParamChange', { body: { ...submit, objectKey: 'disclosure.finestRegion', value: 'PROVINCE', announceDays: 0, effectiveAt: mockDayAfter(1) } })
    expect(earlier.change).toMatchObject({ direction: 'TIGHTEN', announceDays: 0, afterLabel: '省' })
  })

  it('复核通过后即生效的单项变更：别人复核通过的那一刻生效，参数的现行值换成新值，留一个版本', async () => {
    expect((await data<ParamList>('listParams')).revision).toBe(PROTO_VERSION)
    const created = await data<ParamChangeDetail>('submitParamChange', { body: { ...instant, objectKey: 'price.kPrice', value: '9' } })
    setParamMockSubmitter(created.change.changeId, '吴靖')
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: { changeId: created.change.changeId }, body: {} })
    expect(approved.change).toMatchObject({ status: 'EFFECTIVE', reviewerName: PROTO_ME, canCancel: false })
    expect((await data<ParamList>('listParams')).items.find((i) => i.code === 'price.kPrice')).toMatchObject({ value: '9', valueLabel: '9 家' })
    expect((await data<ParamList>('listParams')).items.find((i) => i.code === 'price.kPrice')?.inFlight).toBeUndefined()
    /* 有新版本生效，这一套参数的修订号变大 */
    expect((await data<ParamList>('listParams')).revision).toBe(PROTO_VERSION + 1)
  })

  it('不是运营后台的人一律 1102，没有登录 1101', async () => {
    writeMockSession({ loggedIn: true, portal: 'downstream' })
    expect(await callMock(mocks, 'listParams', {})).toMatchObject({ status: 403, body: { code: 1102 } })
    expect(await callMock(mocks, 'submitParamChange', { body: submit })).toMatchObject({ status: 403, body: { code: 1102 } })
    writeMockSession({ loggedIn: false })
    expect(await callMock(mocks, 'listParamChanges', {})).toMatchObject({ status: 401, body: { code: 1101 } })
  })
})

describe('两项一起改的 mock 和后端一样的规则', () => {
  const pair = { kValue: '8', minBackfillBatchValue: '8', reason: '样本增加以后收紧', effectiveMode: 'ON_APPROVAL' }
  /* mock 里登录的人只有一个。要演示“另一个人复核”，把这张变更单的提交人改成别人（mock 自己的示例也是这样做的） */
  const asOther = (changeId: string): void => setParamMockSubmitter(changeId, '吴靖')

  it('提交：一张变更单是两条待复核的变更，主的一条是 k，互相带着另一条；两个参数都显示有在途的变更', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    expect(created).toMatchObject({ beforeValue: '5', afterValue: '8' })
    expect(created.change).toMatchObject({ objectKey: 'disclosure.k', status: 'IN_REVIEW', direction: 'TIGHTEN', beforeLabel: '5 家', afterLabel: '8 家', reviewRequired: true, submittedByMe: true, canApprove: false, canWithdraw: true })
    expect(created.change.pair).toMatchObject({ pairId: created.change.changeId, pairNo: created.change.changeNo, lead: true, partner: { objectKey: 'disclosure.minBackfillBatch', status: 'IN_REVIEW', beforeLabel: '5 家', afterLabel: '8 家' } })
    const partner = await data<ParamChangeDetail>('getParamChange', { params: { changeId: created.change.pair!.partner.changeId } })
    expect(partner.change).toMatchObject({ objectKey: 'disclosure.minBackfillBatch', status: 'IN_REVIEW', direction: 'TIGHTEN', reason: pair.reason })
    expect(partner.change.pair).toMatchObject({ pairId: created.change.changeId, pairNo: created.change.changeNo, lead: false, partner: { changeId: created.change.changeId, objectKey: 'disclosure.k' } })
    const { items } = await data<ParamList>('listParams')
    for (const code of ['disclosure.k', 'disclosure.minBackfillBatch']) {
      expect(items.find((i) => i.code === code)).toMatchObject({ value: '5', inFlight: { status: 'IN_REVIEW', afterValue: '8', pair: { pairNo: created.change.changeNo } } })
    }
  })

  it('只用于收紧：k 没有调大 3535；最小回补批量没有变 3532、调小 3535；都不留下变更', async () => {
    const reject = async (body: object, status: number, code: number): Promise<void> => {
      expect(await callMock(mocks, 'submitParamPairChange', { body: { ...pair, ...body } })).toMatchObject({ status, body: { code } })
    }
    await reject({ kValue: '5' }, 409, 3535)
    await reject({ kValue: '4', minBackfillBatchValue: '9' }, 409, 3535)
    await reject({ kValue: '6', minBackfillBatchValue: '5' }, 409, 3532)
    await reject({ kValue: '6', minBackfillBatchValue: '4' }, 409, 3535)
    expect((await data<ParamChangePage>('listParamChanges')).items).toHaveLength(4)
  })

  it('生效后的一组取值仍要满足已有的约束：最小回补批量不小于新的 k、k 不大于 k_价（8）、取值范围，不满足的 3533 或 2530', async () => {
    expect(await callMock(mocks, 'submitParamPairChange', { body: { ...pair, kValue: '8', minBackfillBatchValue: '6' } })).toMatchObject({ status: 409, body: { code: 3533, message: '最小回补批量不能小于 k' } })
    expect(await callMock(mocks, 'submitParamPairChange', { body: { ...pair, kValue: '9', minBackfillBatchValue: '9' } })).toMatchObject({ status: 409, body: { code: 3533 } })
    expect(await callMock(mocks, 'submitParamPairChange', { body: { ...pair, kValue: '51', minBackfillBatchValue: '50' } })).toMatchObject({ status: 400, body: { code: 2530 } })
    expect(await callMock(mocks, 'submitParamPairChange', { body: { ...pair, kValue: '六' } })).toMatchObject({ status: 400, body: { code: 2530 } })
    expect(await callMock(mocks, 'submitParamPairChange', { body: { ...pair, effectiveMode: 'AT_TIME' } })).toMatchObject({ status: 400, body: { code: 2531 } })
    expect((await data<ParamChangeDetail>('submitParamPairChange', { body: { ...pair, kValue: '6', minBackfillBatchValue: '10' } })).change.status).toBe('IN_REVIEW')
  })

  it('在途互斥：变更单在途时两项都不能再提交别的变更；任一项有在途的单项变更时不能提交两项一起改（3531）', async () => {
    /* k 调到 4 是放宽：和后端一样要提前 7 天公告、指定生效时间，否则轮不到查在途互斥就先被 2531 拒绝 */
    const single = (objectKey: string, value: string): object => ({ paramType: 'PLATFORM_PARAM', objectKey, value, reason: '单项', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 })
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    expect(await callMock(mocks, 'submitParamPairChange', { body: { ...pair, kValue: '7', minBackfillBatchValue: '7' } })).toMatchObject({ status: 409, body: { code: 3531 } })
    expect(await callMock(mocks, 'submitParamChange', { body: single('disclosure.k', '4') })).toMatchObject({ status: 409, body: { code: 3531 } })
    expect(await callMock(mocks, 'submitParamChange', { body: single('disclosure.minBackfillBatch', '9') })).toMatchObject({ status: 409, body: { code: 3531 } })
    await data<ParamChangeDetail>('withdrawParamChange', { params: { changeId: created.change.changeId } })
    for (const [objectKey, value] of [['disclosure.minBackfillBatch', '9'], ['disclosure.k', '4']]) {
      const one = await data<ParamChangeDetail>('submitParamChange', { body: single(objectKey, value) })
      expect(await callMock(mocks, 'submitParamPairChange', { body: pair })).toMatchObject({ status: 409, body: { code: 3531 } })
      await data<ParamChangeDetail>('withdrawParamChange', { params: { changeId: one.change.changeId } })
    }
    expect((await data<ParamChangeDetail>('submitParamPairChange', { body: pair })).change.status).toBe('IN_REVIEW')
  })

  it('提交人不能复核自己的变更单（对哪一条做都是 1530）；撤回是两条一起撤回', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    const ids = [created.change.changeId, created.change.pair!.partner.changeId]
    for (const changeId of ids) {
      expect(await callMock(mocks, 'approveParamChange', { params: { changeId }, body: {} })).toMatchObject({ status: 403, body: { code: 1530 } })
      expect(await callMock(mocks, 'rejectParamChange', { params: { changeId }, body: { comment: '不同意' } })).toMatchObject({ status: 403, body: { code: 1530 } })
    }
    const withdrawn = await data<ParamChangeDetail>('withdrawParamChange', { params: { changeId: ids[1] } })
    expect(withdrawn.change).toMatchObject({ objectKey: 'disclosure.minBackfillBatch', status: 'WITHDRAWN', pair: { lead: false, partner: { changeId: ids[0], status: 'WITHDRAWN' } } })
    expect((await data<ParamChangeDetail>('getParamChange', { params: { changeId: ids[0] } })).change.status).toBe('WITHDRAWN')
  })

  it('别人复核通过：复核通过后即生效的两条一起生效，各留一个版本，两个参数的现行值都是新值；之后单独调大 k 仍受最小回补批量约束', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    const ids = [created.change.changeId, created.change.pair!.partner.changeId]
    asOther(ids[0])
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: { changeId: ids[1] }, body: { comment: '同意' } })
    expect(approved.change).toMatchObject({ objectKey: 'disclosure.minBackfillBatch', status: 'EFFECTIVE', versionNo: 1, reviewerName: PROTO_ME, canCancel: false, pair: { partner: { changeId: ids[0], status: 'EFFECTIVE', versionNo: 1 } } })
    const { items } = await data<ParamList>('listParams')
    for (const code of ['disclosure.k', 'disclosure.minBackfillBatch']) {
      const item = items.find((i) => i.code === code)!
      expect(item).toMatchObject({ value: '8', valueLabel: '8 家', usingDefault: false, versionNo: 1 })
      expect(item.inFlight).toBeUndefined()
      const versions = await data<ParamVersion[]>('listParamVersions', { params: { paramType: 'PLATFORM_PARAM', objectKey: code } })
      expect(versions).toMatchObject([{ versionNo: 1, value: '8', status: 'EFFECTIVE', pair: { pairNo: created.change.changeNo } }])
    }
    expect(await callMock(mocks, 'approveParamChange', { params: { changeId: ids[0] }, body: {} })).toMatchObject({ status: 409, body: { code: 3102 } })
  })

  it('指定生效时间的：复核通过以后两条都是待生效，生效前撤销是两条一起撤销；驳回也是两条一起', async () => {
    const timed = { ...pair, effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: timed })
    const ids = [created.change.changeId, created.change.pair!.partner.changeId]
    asOther(ids[0])
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: { changeId: ids[0] }, body: {} })
    expect(approved.change).toMatchObject({ status: 'PENDING_EFFECTIVE', effectiveAt: timed.effectiveAt, canCancel: true, pair: { partner: { status: 'PENDING_EFFECTIVE' } } })
    expect((await data<ParamList>('listParams')).items.find((i) => i.code === 'disclosure.k')).toMatchObject({ value: '5', inFlight: { status: 'PENDING_EFFECTIVE' } })
    const cancelled = await data<ParamChangeDetail>('cancelParamChange', { params: { changeId: ids[1] }, body: { reason: '先撤销' } })
    expect(cancelled.change).toMatchObject({ status: 'WITHDRAWN', withdrawReason: '先撤销', pair: { partner: { changeId: ids[0], status: 'WITHDRAWN' } } })

    const again = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    asOther(again.change.changeId)
    const rejected = await data<ParamChangeDetail>('rejectParamChange', { params: { changeId: again.change.changeId }, body: { comment: '先不调' } })
    expect(rejected.change).toMatchObject({ status: 'REJECTED', reviewComment: '先不调', pair: { partner: { status: 'REJECTED' } } })
    expect((await data<ParamChangeDetail>('getParamChange', { params: { changeId: again.change.pair!.partner.changeId } })).change).toMatchObject({ status: 'REJECTED', reviewComment: '先不调' })
  })
})
