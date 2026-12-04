/* 参数中心的 mock（src/mock/handlers/params.ts）：返回的结构由 conformance.test.ts 按契约核对，这里看两件事。
 * 一是示例数据和原型对得上：那几样数据写在原型“防反推参数”页自己的脚本里，mock 里是照着转写的，
 * 这里每次读原型的那一页逐项比，原型改了就失败，回去照着改 mock 里 PROTO_ 开头的常量。
 * 二是几条和后端一样的规则在 mock 里也成立（backend/README.md“参数中心与双人复核”），页面照着 mock 做出来换到后端不用改：
 * 谁能做什么、提前公告、在途互斥、生效前撤销要另一人复核、一起改、到了时间的事。 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { DisclosureNotice, ParamChangeDetail, ParamChangePage, ParamList, ParamVersion } from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import { PARAM_MOCK_STORE_KEY, PROTO_HISTORY, PROTO_ME, PROTO_PARAMS, PROTO_PENDING, PROTO_STAFF, PROTO_VERSION, mockDayAfter, resetParamMocks, setParamMockOperator } from '@/mock/handlers/params'
import { prototypeGlobals } from '@/mock/prototype'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'
import { readProto } from '../helpers/prototype'

const page = readProto('admin/privacy-params.html')

/* “品名以下查询的整周期”“回补生效周期”“最小回补批量”三项的取值，页面是由 mock.js 里的示例数据配置（M.DIM_OPT、M.BACKFILL）
 * 算出来的：先算出几个常量（WHOLE_LV、WHOLE_V，整周期的全平台默认值 WHOLE_DEF 和 WHOLE_DEF_V，BF_V、BF_OPTS），参数清单和变更记录里再引用它们。
 * 这里把页面脚本里这几行原样取出来，和原型的示例数据（M）一起交给下面的 evaluate 执行。 */
const PROTO_M = prototypeGlobals().M as { TODAY: string; BACKFILL: { minBatch: number; cycle: string } }
/** 那条待复核的示例变更几天以后发公告：原型里是生效日减提前天数，离原型的“今天”（M.TODAY）几天；mock 把它换成离真实的今天同样远 */
const SEED_NOTICE_AFTER = Math.round((Date.parse(PROTO_PENDING[0].eff) - Date.parse(PROTO_M.TODAY)) / 86_400_000) - PROTO_PENDING[0].days
const PAGE_CONSTS = ['WHOLE_LV', 'WHOLE_V', 'WHOLE_DEF', 'BF_V', 'BF_OPTS'].map((name) => {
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

const SUPER = '周明轩'
const AUDITOR = '吴靖'
const READER = '林若彤'
const DAY = 24 * 3600 * 1000
/** 换一个人来操作（原型右上角的“当前操作人”） */
const as = (name: string): void => setParamMockOperator(name)

async function refused(operationId: string, req: { params?: unknown; body?: unknown }, status: number, code: number, message?: string): Promise<void> {
  const res = await callMock(mocks, operationId, req)
  expect(res, `${operationId} ${JSON.stringify(req)}`).toMatchObject({ status, body: message === undefined ? { code } : { code, message } })
}

const changes = async (params: Record<string, unknown> = {}): Promise<ParamChangePage['items']> => (await data<ParamChangePage>('listParamChanges', { params })).items
const changeOf = async (changeId: string): Promise<ParamChangeDetail['change']> => (await data<ParamChangeDetail>('getParamChange', { params: { changeId } })).change
const itemOf = async (code: string): Promise<ParamList['items'][number]> => (await data<ParamList>('listParams')).items.find((i) => i.code === code)!

/** 把时间拨到若干天以后（只换掉 Date，别的计时器照常） */
function jumpDays(days: number): void {
  vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + days * DAY })
}

beforeEach(() => {
  resetParamMocks()
  window.localStorage.clear()
  writeMockSession({ loggedIn: true, portal: 'admin' })
  as(SUPER)
})
afterEach(() => {
  vi.useRealTimers()
})

describe('参数中心的 mock 用的是原型页面的示例数据', () => {
  it('参数清单和原型页面脚本里的一字不差', () => {
    const rows = Array.from(page.matchAll(/^\s*P\((\{.*\})\),?\s*$/gm), (m) => evaluate<unknown>(m[1]))
    /* 业务方 2026-12-01 确认的取值：每旬 1 次、5 家（需求文档 V0.14） */
    expect(PROTO_M.BACKFILL).toMatchObject({ cycle: '旬', minBatch: 5 })
    expect(rows).toHaveLength(23)
    expect(PROTO_PARAMS).toEqual(rows)
  })

  it('待复核的变更、变更记录、示例人员、当前操作人、参数版本和原型页面脚本里的一字不差', () => {
    expect(PROTO_PENDING).toEqual(evaluate(`[${section(/pending: \[\n([\s\S]*?)\],\n\s*history: \[/)}]`))
    expect(PROTO_HISTORY).toEqual(evaluate(`[${section(/history: \[\n([\s\S]*?)\],\n\s*both:/)}]`))
    expect(PROTO_STAFF).toEqual(evaluate(section(/const STAFF = (\[[\s\S]*?\]);\n/)))
    expect(PROTO_ME).toBe(section(/\bme: '([^']+)'/))
    expect(PROTO_VERSION).toBe(Number(section(/\bver: (\d+)/)))
    /* 示例里提交、复核的人都是能操作的两个人（安全审计员吴靖、超级管理员周明轩） */
    const operators = PROTO_STAFF.filter((s) => s.perm === 'op').map((s) => s.n)
    expect(operators).toEqual([AUDITOR, SUPER])
    for (const c of [...PROTO_PENDING, ...PROTO_HISTORY]) expect(operators, c.id).toEqual(expect.arrayContaining([c.by, ...(c.rv ? [c.rv] : [])]))
  })

  it('参数列表：原型的 23 项里后端登记了的 21 项，取值是原型页面上的现行值', async () => {
    const list = await data<ParamList>('listParams')
    expect(list.revision).toBe(PROTO_VERSION)
    expect(list.items).toHaveLength(21)
    expect(list.items.map((i) => i.name)).toEqual(PROTO_PARAMS.filter((p) => p.id !== 'spec' && p.id !== 'whole').map((p) => p.name))
    expect(list.items.find((i) => i.code === 'disclosure.k')).toMatchObject({ value: '5', valueLabel: '5 家', min: '3', max: '50', usingDefault: true, versionNo: 0 })
    expect(list.items.find((i) => i.code === 'disclosure.minBackfillBatch')).toMatchObject({ value: '5', min: '5', max: '50' })
    expect(list.items.find((i) => i.code === 'price.finestTime')).toMatchObject({ value: 'DAY_T1', valueLabel: '日，T+1', inFlight: { changeNo: 'CHG-20261123-01', status: 'IN_REVIEW', afterValue: 'DAY_T3' } })
  })

  it('变更记录：原型里一条变更改一个参数的四条；一次配置很多项的三条不返回', async () => {
    const items = await changes()
    expect(items.map((c) => [c.changeNo, c.objectKey, c.status, c.submitterName, c.reviewerName])).toEqual([
      ['CHG-20261123-01', 'price.finestTime', 'IN_REVIEW', AUDITOR, undefined],
      ['CHG-20261013-01', 'price.kPrice', 'EFFECTIVE', AUDITOR, SUPER],
      ['CHG-20260922-01', 'trade.replaceRatioMax', 'EFFECTIVE', SUPER, AUDITOR],
      ['CHG-20260918-02', 'disclosure.dominance2', 'REJECTED', SUPER, AUDITOR],
    ])
    /* 生效过的两条公告早就发出了；驳回的那一条没有生效时间，也就没有公告的发出日 */
    expect(items[1]).toMatchObject({ announceDays: 7, announceOff: false, announcePlannedAt: '2026-10-14T00:00:00+08:00', announced: true, announcedAt: '2026-10-14T00:00:00+08:00' })
    expect(items[3].announcePlannedAt).toBeUndefined()
  })

  it('那条待复核的示例变更的日子换成离今天同样远的：昨天提交，今天加 9 天生效（提前 7 天再加 3 天，原型的默认生效日期），公告两天以后才发出', async () => {
    const p = PROTO_PENDING[0]
    expect([p.t, p.eff, p.days, PROTO_M.TODAY]).toEqual(['2026-11-23 16:42', '2026-12-03', 7, '2026-11-24'])
    const [c] = await changes({ status: 'IN_REVIEW' })
    expect(SEED_NOTICE_AFTER).toBe(2)
    expect(c).toMatchObject({
      submittedAt: `${mockDayAfter(-1).slice(0, 10)}T16:42:00+08:00`,
      effectiveAt: mockDayAfter(9),
      announceDays: 7,
      announcePlannedAt: mockDayAfter(2),
      announced: false,
    })
  })
})

describe('谁在操作：按开发会话的角色对到原型的示例人员，能做什么照权限表', () => {
  const submit = { paramType: 'PLATFORM_PARAM', objectKey: 'price.kPrice', value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }
  const devRole = (role: string): void => {
    setParamMockOperator(null)
    window.localStorage.setItem('stp-dev-session', JSON.stringify({ loggedIn: true, portal: 'admin', role: { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: role } }))
  }

  it('超级管理员是周明轩、安全审计员是吴靖：能提交，能复核别人的；运营是林若彤，只读；没有开发会话时按它默认的角色（运营）', async () => {
    devRole('OP_SUPER')
    expect((await itemOf('price.kPrice')).canSubmit).toBe(true)
    expect((await changes({ status: 'IN_REVIEW' }))[0]).toMatchObject({ submitterName: AUDITOR, submittedByMe: false, canApprove: true, canWithdraw: false })
    expect((await data<ParamChangeDetail>('submitParamChange', { body: submit })).change).toMatchObject({ submitterName: SUPER, submittedByMe: true })

    devRole('OP_AUDITOR')
    expect((await itemOf('price.kPrice')).canSubmit).toBe(true)
    expect((await changes({ status: 'IN_REVIEW' })).map((c) => [c.submitterName, c.submittedByMe, c.canApprove, c.canWithdraw])).toEqual([
      [SUPER, false, true, false],
      [AUDITOR, true, false, true],
    ])

    for (const role of ['OP_OPERATOR', null]) {
      if (role) devRole(role)
      else window.localStorage.removeItem('stp-dev-session')
      const list = await data<ParamList>('listParams')
      expect(list.items).toHaveLength(21)
      expect(list.items.some((i) => i.canSubmit)).toBe(false)
      const all = await changes()
      expect(all).toHaveLength(5)
      expect(all.some((c) => c.submittedByMe || c.canApprove || c.canWithdraw || c.canCancel || c.canReviewCancel)).toBe(false)
      expect((await data<{ paramType: string }[]>('listParamChangeTypes')).find((t) => t.paramType === 'PLATFORM_PARAM')).toEqual({ paramType: 'PLATFORM_PARAM', name: '平台参数', kind: 'KEY_VALUE', canSubmit: false, canReview: false })
    }
  })

  it('只读的人提交、复核、撤回、申请撤销、复核撤销一律 1102，数据不动', async () => {
    const [pending] = await changes({ status: 'IN_REVIEW' })
    const id = { changeId: pending.changeId }
    as(READER)
    await refused('submitParamChange', { body: submit }, 403, 1102)
    await refused('submitParamPairChange', { body: { kValue: '6', minBackfillBatchValue: '6', reason: '一起调大', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) } }, 403, 1102)
    for (const op of ['approveParamChange', 'withdrawParamChange', 'approveParamChangeCancel']) await refused(op, { params: id, body: {} }, 403, 1102)
    await refused('rejectParamChange', { params: id, body: { comment: '不同意' } }, 403, 1102)
    await refused('cancelParamChange', { params: id, body: { reason: '先撤销' } }, 403, 1102)
    await refused('rejectParamChangeCancel', { params: id, body: { comment: '不同意' } }, 403, 1102)
    expect((await changes()).map((c) => c.status)).toEqual(['IN_REVIEW', 'EFFECTIVE', 'EFFECTIVE', 'REJECTED'])
    /* 看是可以的 */
    expect((await changeOf(pending.changeId)).status).toBe('IN_REVIEW')
  })

  it('没有防反推参数权限的角色：参数列表里一项也没有（看不到 k 的数值，照后端按功能过滤），变更记录是空的，看一个对象、做任何操作都是 1102', async () => {
    for (const role of ['OP_MASTER', 'OP_QUALITY', 'OP_FINANCE']) {
      devRole(role)
      expect((await data<ParamList>('listParams')).items, role).toEqual([])
      expect((await data<ParamList>('listParams', { params: { group: 'DISCLOSURE' } })).items, role).toEqual([])
    }
    for (const role of ['OP_OPERATOR', 'OP_AUDITOR', 'OP_SUPER']) {
      devRole(role)
      expect((await data<ParamList>('listParams')).items.find((i) => i.code === 'disclosure.k')?.value, role).toBe('5')
    }
    devRole('OP_MASTER')
    expect(await changes()).toEqual([])
    await refused('getParamObject', { params: { paramType: 'PLATFORM_PARAM', objectKey: 'disclosure.k' } }, 403, 1102)
    await refused('getParamChange', { params: { changeId: '7410000000000000001' } }, 403, 1102)
    await refused('submitParamChange', { body: submit }, 403, 1102)
  })

  it('已向下游公示的二十项（DN-52 V0.28 修订，透明账本画着的参数项都算）的当前值：没有防反推参数权限的角色也拿得到，只有编码、名称和当前值；清单以外的不给；没登录 1101', async () => {
    for (const role of ['OP_MASTER', 'OP_QUALITY', 'OP_FINANCE', 'OP_OPERATOR', 'OP_AUDITOR', 'OP_SUPER']) {
      devRole(role)
      const notice = await data<DisclosureNotice>('getDisclosureNotice')
      expect(notice.items.map((i) => i.code), role).toEqual([
        'disclosure.nMin', 'disclosure.k', 'disclosure.dominance1', 'disclosure.dominance2',
        'disclosure.contributorBands', 'disclosure.tonnageRounding', 'disclosure.finestRegion', 'disclosure.finestTime', 'disclosure.poolChangeFrequency', 'trade.replaceRatioMax',
        'disclosure.backfillFrequency', 'disclosure.minBackfillBatch',
        'price.kPrice', 'price.dominance1', 'price.dominance2', 'price.otherBrandMinBrands', 'price.otherBrandMaxShare',
        'price.rounding', 'price.coverageBands', 'price.finestTime',
      ])
      expect(notice.items.map((i) => [i.value, i.valueLabel]), role).toEqual([
        ['20', '20 家'],
        ['5', '5 家'],
        ['50', '50%'],
        ['80', '80%'],
        ['5,10,20,50', '5–9、10–19、20–49、50+'],
        ['1', '取整到 1 吨'],
        ['CITY', '地级市'],
        ['DAY_T1', '日（T+1）'],
        ['MONTHLY', '每自然月 1 次，下一周期生效'],
        ['20', '20%'],
        ['TEN_DAY', '每旬 1 次，每旬首日（1 日、11 日、21 日）'],
        ['5', '5 家'],
        ['8', '8 家'],
        ['50', '50%'],
        ['80', '80%'],
        ['3', '3 个'],
        ['50', '50%'],
        ['10', '取整到 10 元/吨'],
        ['30,60', '低于 30%、30%–60%、高于 60%'],
        ['DAY_T1', '日，T+1'],
      ])
      for (const item of notice.items) {
        const keys = Object.keys(item).sort()
        expect(keys, role + ' ' + item.code).toEqual(expect.arrayContaining(['code', 'name', 'value', 'valueLabel']))
        expect(keys.filter((k) => !['code', 'name', 'unit', 'value', 'valueLabel', 'effectiveFrom'].includes(k)), role + ' ' + item.code).toEqual([])
      }
      /* 没有公示的不经这里出去 */
      expect(notice.items.map((i) => i.code), role).not.toContain('disclosure.minChangeBatch')
    }
    writeMockSession({ loggedIn: false })
    await refused('getDisclosureNotice', {}, 401, 1101)
    writeMockSession({ loggedIn: true, portal: 'downstream' })
    await refused('getDisclosureNotice', {}, 403, 1102)
  })

  it('按变更标识进来的操作照后端的次序：先找这条变更（没有就是 3101），再判权限（1102）', async () => {
    devRole('OP_MASTER')
    await refused('getParamChange', { params: { changeId: '1' } }, 404, 3101)
    await refused('approveParamChange', { params: { changeId: '1' }, body: {} }, 404, 3101)
    await refused('withdrawParamChange', { params: { changeId: '1' } }, 404, 3101)
    await refused('cancelParamChange', { params: { changeId: '1' }, body: { reason: '先撤销' } }, 404, 3101)
    await refused('approveParamChangeCancel', { params: { changeId: '1' }, body: {} }, 404, 3101)
    await refused('rejectParamChangeCancel', { params: { changeId: '1' }, body: { comment: '不同意' } }, 404, 3101)
    await refused('approveParamChangeCancel', { params: { changeId: '7410000000000000001' }, body: {} }, 403, 1102)
    await refused('rejectParamChangeCancel', { params: { changeId: '7410000000000000001' }, body: { comment: '不同意' } }, 403, 1102)
  })

  it('不是运营后台的人一律 1102，没有登录 1101', async () => {
    writeMockSession({ loggedIn: true, portal: 'downstream' })
    await refused('listParams', {}, 403, 1102)
    await refused('submitParamChange', { body: submit }, 403, 1102)
    writeMockSession({ loggedIn: false })
    await refused('listParamChanges', {}, 401, 1101)
  })

  it('改过的数据存在 sessionStorage 里：换一个人来看还在；恢复示例数据以后清掉', async () => {
    const created = await data<ParamChangeDetail>('submitParamChange', { body: submit })
    expect(window.sessionStorage.getItem(PARAM_MOCK_STORE_KEY)).toContain(created.change.changeId)
    as(AUDITOR)
    expect((await changeOf(created.change.changeId)).canApprove).toBe(true)
    resetParamMocks()
    expect(window.sessionStorage.getItem(PARAM_MOCK_STORE_KEY)).toBeNull()
    as(SUPER)
    expect(await changes()).toHaveLength(4)
  })
})

describe('参数变更的 mock 和后端一样的规则', () => {
  /* 默认值上单独调大 k 和后端一样被“最小回补批量不能小于 k”拦住（OQ-287），所以拿 k_价从 8 调到 9 当例子；生效时间相对今天算 */
  const submit = { paramType: 'PLATFORM_PARAM', objectKey: 'price.kPrice', value: '9', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 }
  /* 关闭了提前公告的才可以复核通过后即生效 */
  const instant = { paramType: 'PLATFORM_PARAM', reason: '监管要求，紧急收紧', effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '监管要求，来不及提前公告' }
  const timed = { paramType: 'PLATFORM_PARAM', reason: '按法务意见收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) }
  const rejected = (body: Record<string, unknown>, status: number, code: number, message?: string): Promise<void> => refused('submitParamChange', { body }, status, code, message)

  it('提交人不能复核自己提交的变更（1530），可以撤回；撤回以后同一个参数可以再提交；编号按当日序号往后排', async () => {
    const created = await data<ParamChangeDetail>('submitParamChange', { body: submit })
    const today = mockDayAfter(0).slice(0, 10).replaceAll('-', '')
    expect(created.change).toMatchObject({ changeNo: `CHG-${today}-01`, status: 'IN_REVIEW', submittedByMe: true, canApprove: false, canWithdraw: true })
    const id = { changeId: created.change.changeId }
    await refused('approveParamChange', { params: id, body: {} }, 403, 1530)
    await refused('rejectParamChange', { params: id, body: { comment: '不同意' } }, 403, 1530)
    await rejected(submit, 409, 3531, '这个对象已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的')
    as(AUDITOR)
    await refused('withdrawParamChange', { params: id }, 403, 1102)
    as(SUPER)
    expect((await data<ParamChangeDetail>('withdrawParamChange', { params: id })).change).toMatchObject({ status: 'WITHDRAWN', withdrawnByName: SUPER })
    expect((await data<ParamChangeDetail>('submitParamChange', { body: submit })).change).toMatchObject({ status: 'IN_REVIEW', changeNo: `CHG-${today}-02` })
  })

  it('别人提交的变更：复核通过以后是待生效，不能再复核；待生效时这个参数不能再提交，提示要先撤销', async () => {
    const items = await changes({ scope: 'TO_REVIEW' })
    expect(items.map((c) => c.changeNo)).toEqual(['CHG-20261123-01'])
    const id = { changeId: items[0].changeId }
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: id, body: { comment: '同意' } })
    expect(approved.change).toMatchObject({ status: 'PENDING_EFFECTIVE', reviewerName: SUPER, reviewComment: '同意', canApprove: false, canCancel: true, canReviewCancel: false, announced: false })
    await refused('approveParamChange', { params: id, body: {} }, 409, 3102)
    await refused('rejectParamChange', { params: id, body: { comment: '不同意' } }, 409, 3102)
    as(AUDITOR)
    await refused('withdrawParamChange', { params: id }, 409, 3102)
    expect((await itemOf('price.finestTime')).inFlight).toMatchObject({ status: 'PENDING_EFFECTIVE', effectiveAt: approved.change.effectiveAt })
    await rejected({ ...timed, objectKey: 'price.finestTime', value: 'WEEK' }, 409, 3531, '这个对象已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交')
  })

  it('单项提交也查参数之间的约束（3533），新值要同时满足对方现行的值和在途的值；k 被 k_价、最小回补批量拦住时提示可以用一起改', async () => {
    const hint = '。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大'
    await rejected({ ...timed, objectKey: 'disclosure.k', value: '6' }, 409, 3533, `最小回补批量不能小于 k${hint}`)
    /* 约束按后端的先后查，先撞上的先报：k 调到 9 先撞 k_价（8） */
    await rejected({ ...timed, objectKey: 'disclosure.k', value: '9' }, 409, 3533, `价格的最小有价企业数 k_价不能低于 k${hint}`)
    await rejected({ ...timed, objectKey: 'disclosure.k', value: '21' }, 409, 3533, 'k 不能大于最小数据池企业数 N_min')
    await rejected({ ...submit, objectKey: 'price.kPrice', value: '4' }, 409, 3533, '价格的最小有价企业数 k_价不能低于 k')
    await rejected({ ...submit, objectKey: 'disclosure.dominance1', value: '85' }, 409, 3533, '优势度 1 不能大于优势度 2')
    await rejected({ ...submit, objectKey: 'price.dominance2', value: '45' }, 409, 3533, '价格优势度 1 不能大于价格优势度 2')
    /* 最小回补批量的取值下限是 5（等于 k），比 k 小的值先被取值范围拦住 */
    await rejected({ ...submit, objectKey: 'disclosure.minBackfillBatch', value: '4' }, 400, 2530)
    expect((await changes({ status: 'IN_REVIEW' })).map((c) => c.changeNo)).toEqual(['CHG-20261123-01'])

    /* 最小回补批量先提交调到 10（在途）：k 调到 6 还要满足它现行的 5，仍然拦住，这时不再指一起改（有在途的，一起改也提交不了） */
    expect((await data<ParamChangeDetail>('submitParamChange', { body: { ...timed, objectKey: 'disclosure.minBackfillBatch', value: '10' } })).change).toMatchObject({ status: 'IN_REVIEW', direction: 'TIGHTEN', announceDays: 7 })
    await rejected({ ...timed, objectKey: 'disclosure.k', value: '6' }, 409, 3533, '最小回补批量不能小于 k')
    /* 优势度 2 在途的值是 60 时，优势度 1 调到 65 满足现行的 80、不满足在途的 60 */
    expect((await data<ParamChangeDetail>('submitParamChange', { body: { ...timed, objectKey: 'disclosure.dominance2', value: '60' } })).change.direction).toBe('TIGHTEN')
    await rejected({ ...submit, objectKey: 'disclosure.dominance1', value: '65' }, 409, 3533, '优势度 1 不能大于优势度 2')
  })

  it('单项提交的取值、方向、生效时间和后端一样', async () => {
    await rejected({ ...timed, objectKey: 'price.kPrice', value: '51' }, 400, 2530)
    await rejected({ ...timed, objectKey: 'price.kPrice', value: '8.5' }, 400, 2530)
    await rejected({ ...timed, objectKey: 'price.finestTime', value: 'YEAR' }, 400, 2530)
    await rejected({ ...timed, objectKey: 'price.kPrice', value: '8' }, 409, 3532)
    await rejected({ ...timed, objectKey: 'price.kPrice', value: '9', reason: ' ' }, 400, 2002)
    /* 生效时间：指定时间的必填、要晚于现在、最晚 366 天；复核通过后即生效的不填 */
    await rejected({ ...submit, effectiveAt: undefined }, 400, 2531, '请填写生效时间')
    await rejected({ ...submit, effectiveAt: mockDayAfter(0) }, 400, 2531, '生效时间要晚于现在')
    await rejected({ ...submit, effectiveAt: mockDayAfter(368) }, 400, 2531)
    await rejected({ ...instant, objectKey: 'price.kPrice', value: '9', effectiveAt: mockDayAfter(14) }, 400, 2531, '复核通过后即生效的变更不填生效时间')
    expect(await changes({ status: 'IN_REVIEW' })).toHaveLength(1)
  })

  it('提前公告：收紧类默认 7 天、可以关闭、关闭必须填原因；放宽类和说不清方向的至少 7 天、不能关闭；天数 1 到 60', async () => {
    const kPrice = { ...timed, objectKey: 'price.kPrice', value: '9' }
    /* 收紧类：不填按 7 天，开着公告就要指定生效时间，并且离现在不少于这么多天 */
    await rejected({ ...kPrice, effectiveMode: 'ON_APPROVAL', effectiveAt: undefined }, 400, 2531, '要提前公告的变更须指定生效时间')
    await rejected({ ...kPrice, effectiveAt: mockDayAfter(7) }, 400, 2531, '生效时间要在 7 天的公告期之后')
    await rejected({ ...kPrice, announceDays: 15 }, 400, 2531, '生效时间要在 15 天的公告期之后')
    /* 天数 1 到 60；填 0、填 61、填小数都是格式不对：不提前公告的唯一填法是关闭并填原因 */
    for (const announceDays of [0, 61, -1, 1.5]) await rejected({ ...kPrice, effectiveAt: mockDayAfter(90), announceDays }, 400, 2003)
    /* 关闭：没填原因 2533；关了又填天数、没关却填了原因 2003 */
    await rejected({ ...kPrice, announceOff: true }, 400, 2533, '关闭提前公告要填写原因')
    await rejected({ ...kPrice, announceOff: true, announceOffReason: '  ' }, 400, 2533)
    await rejected({ ...kPrice, announceOff: true, announceOffReason: '监管要求', announceDays: 7 }, 400, 2003, '关闭了提前公告，公告天数不用填')
    await rejected({ ...kPrice, announceOffReason: '监管要求' }, 400, 2003, '提前公告没有关闭，关闭公告的原因不用填')
    /* 放宽的（k_价调小、优势度调大）、说不清方向的（一组整数）：不能关闭，至少 7 天 */
    await rejected({ ...kPrice, value: '7', announceOff: true, announceOffReason: '来不及' }, 400, 2532, '只有收紧类的变更可以关闭提前公告，这条变更至少要提前 7 天公告')
    await rejected({ ...timed, objectKey: 'price.dominance1', value: '55', announceDays: 6 }, 400, 2532, '这条变更至少要提前 7 天公告')
    await rejected({ ...timed, objectKey: 'disclosure.contributorBands', value: '5,10,20,100', announceOff: true, announceOffReason: '只是展示方式' }, 400, 2532)
    await rejected({ ...kPrice, value: '7', effectiveMode: 'ON_APPROVAL', effectiveAt: undefined }, 400, 2531)
    expect(await changes({ status: 'IN_REVIEW' })).toHaveLength(1)

    const loosen = await data<ParamChangeDetail>('submitParamChange', { body: { ...kPrice, value: '7', effectiveAt: mockDayAfter(8) } })
    expect(loosen.change).toMatchObject({ direction: 'LOOSEN', announceDays: 7, announceOff: false, announcePlannedAt: mockDayAfter(1), announced: false, beforeLabel: '8 家', afterLabel: '7 家' })
    const short = await data<ParamChangeDetail>('submitParamChange', { body: { ...timed, objectKey: 'disclosure.finestRegion', value: 'PROVINCE', announceDays: 1, effectiveAt: mockDayAfter(2) } })
    expect(short.change).toMatchObject({ direction: 'TIGHTEN', announceDays: 1, announcePlannedAt: mockDayAfter(1), afterLabel: '省' })
    const long = await data<ParamChangeDetail>('submitParamChange', { body: { ...timed, objectKey: 'disclosure.tonnageRounding', value: '10', announceDays: 60, effectiveAt: mockDayAfter(61) } })
    expect(long.change).toMatchObject({ announceDays: 60, announcePlannedAt: mockDayAfter(1) })
    const off = await data<ParamChangeDetail>('submitParamChange', { body: { ...timed, objectKey: 'price.rounding', value: '50', announceOff: true, announceOffReason: ' 监管要求，紧急收紧 ', effectiveAt: mockDayAfter(1) } })
    expect(off.change).toMatchObject({ direction: 'TIGHTEN', announceDays: 0, announceOff: true, announceOffReason: '监管要求，紧急收紧' })
    expect(off.change.announcePlannedAt).toBeUndefined()
    expect(off.change.announced).toBeUndefined()
  })

  it('复核拖过了公告发出日的不能通过（3534），只能驳回或由提交人撤回；关闭了公告的在生效时间以前都可以通过', async () => {
    const withNotice = await data<ParamChangeDetail>('submitParamChange', { body: { ...submit, effectiveAt: mockDayAfter(8) } })
    const noNotice = await data<ParamChangeDetail>('submitParamChange', { body: { ...timed, objectKey: 'price.rounding', value: '50', announceOff: true, announceOffReason: '监管要求', effectiveAt: mockDayAfter(8) } })
    as(AUDITOR)
    /* 公告发出日是明天 0 时：拨到两天以后，已经过了 */
    jumpDays(2)
    await refused('approveParamChange', { params: { changeId: withNotice.change.changeId }, body: {} }, 409, 3534, '生效时间已过或者不够提前公告的天数，请驳回后重新提交')
    expect((await changeOf(withNotice.change.changeId)).status).toBe('IN_REVIEW')
    expect((await data<ParamChangeDetail>('approveParamChange', { params: { changeId: noNotice.change.changeId }, body: {} })).change.status).toBe('PENDING_EFFECTIVE')
    expect((await data<ParamChangeDetail>('rejectParamChange', { params: { changeId: withNotice.change.changeId }, body: { comment: '公告期不够了，请重新提交' } })).change.status).toBe('REJECTED')
    /* 过了生效时间的，关没关公告都不能通过 */
    vi.useRealTimers()
    as(SUPER)
    const late = await data<ParamChangeDetail>('submitParamChange', { body: { ...timed, objectKey: 'disclosure.tonnageRounding', value: '10', announceOff: true, announceOffReason: '监管要求', effectiveAt: mockDayAfter(1) } })
    as(AUDITOR)
    jumpDays(2)
    await refused('approveParamChange', { params: { changeId: late.change.changeId }, body: {} }, 409, 3534)
  })

  it('复核时再查一遍参数之间的约束：两条各自提交时都合规，先后通过以后会冲突的，后一条通不过（3533）', async () => {
    /* 优势度 1 调到 75（现行的优势度 2 是 80，合规）在途时，优势度 2 调到 70 提交不了；反过来先提交优势度 2 调到 70 再提交优势度 1 也一样 */
    const dom1 = await data<ParamChangeDetail>('submitParamChange', { body: { ...timed, objectKey: 'disclosure.dominance1', value: '75', announceDays: 7 } })
    expect(dom1.change.direction).toBe('LOOSEN')
    await rejected({ ...timed, objectKey: 'disclosure.dominance2', value: '70' }, 409, 3533, '优势度 1 不能大于优势度 2')
    as(AUDITOR)
    expect((await data<ParamChangeDetail>('approveParamChange', { params: { changeId: dom1.change.changeId }, body: {} })).change.status).toBe('PENDING_EFFECTIVE')
  })

  it('复核通过后即生效的单项变更（关闭了提前公告的）：别人复核通过的那一刻生效，参数的现行值换成新值，留一个版本', async () => {
    expect((await data<ParamList>('listParams')).revision).toBe(PROTO_VERSION)
    const created = await data<ParamChangeDetail>('submitParamChange', { body: { ...instant, objectKey: 'price.kPrice', value: '9' } })
    as(AUDITOR)
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: { changeId: created.change.changeId }, body: {} })
    expect(approved.change).toMatchObject({ status: 'EFFECTIVE', reviewerName: AUDITOR, canCancel: false, versionNo: 2 })
    expect(await itemOf('price.kPrice')).toMatchObject({ value: '9', valueLabel: '9 家' })
    expect((await itemOf('price.kPrice')).inFlight).toBeUndefined()
    const versions = await data<ParamVersion[]>('listParamVersions', { params: { paramType: 'PLATFORM_PARAM', objectKey: 'price.kPrice' } })
    expect(versions.map((v) => [v.versionNo, v.value, v.status])).toEqual([[2, '9', 'EFFECTIVE'], [1, '8', 'SUPERSEDED']])
    /* 有新版本生效，这一套参数的修订号变大 */
    expect((await data<ParamList>('listParams')).revision).toBe(PROTO_VERSION + 1)
  })
})

describe('生效前撤销要另一人复核（SM-26 的撤销待复核）', () => {
  const FIRST = '7410000000000000001'
  const id = { changeId: FIRST }
  /** 那条待复核的示例变更（吴靖提交）由周明轩复核通过 */
  async function approved(): Promise<void> {
    as(SUPER)
    await data('approveParamChange', { params: id, body: {} })
  }

  it('申请撤销：原因必填，变更进入撤销待复核，记下谁、什么时候、为什么；有修改权限的人都可以申请，不限原提交人', async () => {
    await refused('cancelParamChange', { params: id, body: { reason: '先撤销' } }, 409, 3102)
    await approved()
    await refused('cancelParamChange', { params: id, body: { reason: ' ' } }, 400, 2002)
    /* 周明轩是这条变更的复核人，不是提交人，也可以申请撤销 */
    const applied = await data<ParamChangeDetail>('cancelParamChange', { params: id, body: { reason: ' 法务意见有调整 ' } })
    expect(applied.change).toMatchObject({ status: 'CANCEL_REVIEW', cancelStatus: 'APPLIED', cancelApplicantName: SUPER, cancelReason: '法务意见有调整', canCancel: false, canReviewCancel: false })
    expect(applied.change.cancelAppliedAt).toBeTruthy()
    expect(applied.change.withdrawnAt).toBeUndefined()
    /* 已经有申请在等复核的不能再申请 */
    await refused('cancelParamChange', { params: id, body: { reason: '再申请一次' } }, 409, 3102)
  })

  it('撤销待复核仍是在途：参数不能再提交（提示等撤销复核通过），按“待生效”筛带得出来，按“撤销待复核”筛只出它自己', async () => {
    await approved()
    await data('cancelParamChange', { params: id, body: { reason: '法务意见有调整' } })
    expect((await itemOf('price.finestTime')).inFlight).toMatchObject({ status: 'CANCEL_REVIEW' })
    await refused('submitParamChange', { body: { paramType: 'PLATFORM_PARAM', objectKey: 'price.finestTime', value: 'WEEK', reason: '再收紧一档', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) } }, 409, 3531, '这个对象已有一条复核通过、还没有生效的变更，它的撤销申请正在等另一人复核，撤销复核通过以后才能重新提交')
    expect((await changes({ status: 'PENDING_EFFECTIVE' })).map((c) => [c.changeNo, c.status])).toEqual([['CHG-20261123-01', 'CANCEL_REVIEW']])
    expect((await changes({ status: 'CANCEL_REVIEW' })).map((c) => c.changeNo)).toEqual(['CHG-20261123-01'])
    /* “待我复核”里：申请人自己看不到这张撤销申请，另一人看得到 */
    expect(await changes({ scope: 'TO_REVIEW' })).toEqual([])
    as(AUDITOR)
    expect((await changes({ scope: 'TO_REVIEW' })).map((c) => [c.changeNo, c.canApprove, c.canReviewCancel])).toEqual([['CHG-20261123-01', false, true]])
  })

  it('申请撤销的人不能复核自己的撤销申请（通过、驳回都是 1530）；另一人复核通过才算撤销，哪怕他是原变更的提交人', async () => {
    await approved()
    await data('cancelParamChange', { params: id, body: { reason: '法务意见有调整' } })
    await refused('approveParamChangeCancel', { params: id, body: {} }, 403, 1530, '申请撤销的人不能复核自己提出的撤销申请，要由另一人复核')
    await refused('rejectParamChangeCancel', { params: id, body: { comment: '不撤了' } }, 403, 1530)
    expect((await changeOf(FIRST)).status).toBe('CANCEL_REVIEW')
    /* 吴靖是原变更的提交人：只排除申请撤销的人 */
    as(AUDITOR)
    const cancelled = await data<ParamChangeDetail>('approveParamChangeCancel', { params: id, body: { comment: '同意撤销' } })
    expect(cancelled.change).toMatchObject({ status: 'WITHDRAWN', cancelStatus: 'APPROVED', cancelReviewerName: AUDITOR, cancelReviewComment: '同意撤销', withdrawnByName: SUPER, withdrawReason: '法务意见有调整', announced: false, canCancel: false, canReviewCancel: false })
    expect(cancelled.change.withdrawnAt).toBe(cancelled.change.cancelReviewedAt)
    await refused('approveParamChangeCancel', { params: id, body: {} }, 409, 3102)
    /* 撤销以后参数保持现行值，可以重新提交 */
    expect(await itemOf('price.finestTime')).toMatchObject({ value: 'DAY_T1' })
    expect((await itemOf('price.finestTime')).inFlight).toBeUndefined()
    expect((await data<ParamChangeDetail>('submitParamChange', { body: { paramType: 'PLATFORM_PARAM', objectKey: 'price.finestTime', value: 'WEEK', reason: '再收紧一档', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) } })).change.status).toBe('IN_REVIEW')
  })

  it('驳回撤销：意见必填，变更回到待生效、生效时间不变，可以再次申请；变更单上只留最近一次申请', async () => {
    await approved()
    const before = await changeOf(FIRST)
    await data('cancelParamChange', { params: id, body: { reason: '法务意见有调整' } })
    as(AUDITOR)
    await refused('rejectParamChangeCancel', { params: id, body: { comment: ' ' } }, 400, 2002, '请填写驳回撤销的意见')
    const back = await data<ParamChangeDetail>('rejectParamChangeCancel', { params: id, body: { comment: '法务已经确认，按原定时间生效' } })
    expect(back.change).toMatchObject({ status: 'PENDING_EFFECTIVE', effectiveAt: before.effectiveAt, cancelStatus: 'REJECTED', cancelApplicantName: SUPER, cancelReviewerName: AUDITOR, cancelReviewComment: '法务已经确认，按原定时间生效', canCancel: true, canReviewCancel: false })
    await refused('rejectParamChangeCancel', { params: id, body: { comment: '再驳回一次' } }, 409, 3102)
    /* 再次申请（这次是吴靖）：上一次的复核结果清掉 */
    const again = await data<ParamChangeDetail>('cancelParamChange', { params: id, body: { reason: '还是要撤' } })
    expect(again.change).toMatchObject({ status: 'CANCEL_REVIEW', cancelStatus: 'APPLIED', cancelApplicantName: AUDITOR, cancelReason: '还是要撤' })
    expect([again.change.cancelReviewerName, again.change.cancelReviewedAt, again.change.cancelReviewComment]).toEqual([undefined, undefined, undefined])
  })

  it('公告到了“生效时间减提前天数”那天才算发出；复核撤销以后发没发照当时的样子留着', async () => {
    await approved()
    expect(await changeOf(FIRST)).toMatchObject({ announced: false, announcePlannedAt: mockDayAfter(SEED_NOTICE_AFTER) })
    jumpDays(SEED_NOTICE_AFTER + 1)
    const sent = await changeOf(FIRST)
    expect(sent).toMatchObject({ status: 'PENDING_EFFECTIVE', announced: true, announcedAt: sent.announcePlannedAt })
    await data('cancelParamChange', { params: id, body: { reason: '法务意见有调整' } })
    as(AUDITOR)
    expect((await data<ParamChangeDetail>('approveParamChangeCancel', { params: id, body: {} })).change).toMatchObject({ status: 'WITHDRAWN', announced: true })
  })

  it('撤销待复核的到了原定的生效时间照常生效，撤销申请自动关闭；之后再去复核撤销是 3102', async () => {
    await approved()
    const { effectiveAt } = await changeOf(FIRST)
    await data('cancelParamChange', { params: id, body: { reason: '法务意见有调整' } })
    jumpDays(7 + SEED_NOTICE_AFTER + 1)
    const done = await changeOf(FIRST)
    expect(done).toMatchObject({ status: 'EFFECTIVE', activatedAt: effectiveAt, cancelStatus: 'CLOSED', cancelApplicantName: SUPER, cancelReviewedAt: effectiveAt, cancelReviewComment: '变更已按原定时间生效，撤销申请关闭', canReviewCancel: false })
    expect(done.cancelReviewerName).toBeUndefined()
    expect(await itemOf('price.finestTime')).toMatchObject({ value: 'DAY_T3', valueLabel: '日，T+3' })
    expect((await data<ParamList>('listParams')).revision).toBe(PROTO_VERSION + 1)
    as(AUDITOR)
    await refused('approveParamChangeCancel', { params: id, body: {} }, 409, 3102)
    await refused('rejectParamChangeCancel', { params: id, body: { comment: '晚了' } }, 409, 3102)
  })

  it('待生效的到了生效时间自己生效（后端是生效任务）', async () => {
    await approved()
    jumpDays(7 + SEED_NOTICE_AFTER + 1)
    expect(await changeOf(FIRST)).toMatchObject({ status: 'EFFECTIVE', versionNo: 1, announced: true })
    expect((await itemOf('price.finestTime')).inFlight).toBeUndefined()
  })
})

describe('一起改的 mock 和后端一样的规则', () => {
  const pair = { kValue: '8', minBackfillBatchValue: '8', reason: '样本增加以后收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) }
  const instant = { kValue: '8', minBackfillBatchValue: '8', reason: '监管要求，紧急收紧', effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '监管要求，来不及提前公告' }
  const reject = (body: object, status: number, code: number, message?: string): Promise<void> => refused('submitParamPairChange', { body: { ...pair, ...body } }, status, code, message)

  it('提交：一张变更单是连在一起的几条待复核的变更，一个申请编号，主的一条是 k，互相带着别的各条；单上的参数都显示有在途的变更', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    expect(created).toMatchObject({ beforeValue: '5', afterValue: '8' })
    expect(created.change).toMatchObject({ objectKey: 'disclosure.k', status: 'IN_REVIEW', direction: 'TIGHTEN', beforeLabel: '5 家', afterLabel: '8 家', announceDays: 7, announcePlannedAt: mockDayAfter(7), reviewRequired: true, submittedByMe: true, canApprove: false, canWithdraw: true })
    expect(created.change.pair).toMatchObject({ pairId: created.change.changeId, pairNo: created.change.changeNo, lead: true, partner: { objectKey: 'disclosure.minBackfillBatch', status: 'IN_REVIEW', beforeLabel: '5 家', afterLabel: '8 家' } })
    expect(created.change.pair!.partners).toEqual([created.change.pair!.partner])
    const partner = await changeOf(created.change.pair!.partner.changeId)
    expect(partner).toMatchObject({ changeNo: created.change.changeNo, objectKey: 'disclosure.minBackfillBatch', status: 'IN_REVIEW', direction: 'TIGHTEN', reason: pair.reason, announceDays: 7 })
    expect(partner.pair).toMatchObject({ pairId: created.change.changeId, pairNo: created.change.changeNo, lead: false, partner: { changeId: created.change.changeId, objectKey: 'disclosure.k' } })
    const { items } = await data<ParamList>('listParams')
    for (const code of ['disclosure.k', 'disclosure.minBackfillBatch']) {
      expect(items.find((i) => i.code === code)).toMatchObject({ value: '5', inFlight: { status: 'IN_REVIEW', afterValue: '8', changeNo: created.change.changeNo, pair: { pairNo: created.change.changeNo } } })
    }
    expect(items.find((i) => i.code === 'price.kPrice')!.inFlight).toBeUndefined()
  })

  it('三项一起改：k、k_价、最小回补批量三条共用一个申请编号，别的各条按“主的一条在前，其余 k_价、最小回补批量”排；只占一个当日序号', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: { ...pair, kValue: '9', kPriceValue: '10', minBackfillBatchValue: '9' } })
    const all = (await changes({ status: 'IN_REVIEW' })).filter((c) => c.pair)
    expect(all.map((c) => [c.objectKey, c.changeNo, c.beforeLabel, c.afterLabel, c.pair!.lead])).toEqual([
      ['disclosure.k', created.change.changeNo, '5 家', '9 家', true],
      ['price.kPrice', created.change.changeNo, '8 家', '10 家', false],
      ['disclosure.minBackfillBatch', created.change.changeNo, '5 家', '9 家', false],
    ])
    expect(new Set(all.map((c) => c.changeId)).size).toBe(3)
    expect(all[0].pair!.partners!.map((p) => p.objectKey)).toEqual(['price.kPrice', 'disclosure.minBackfillBatch'])
    expect(all[1].pair!.partners!.map((p) => p.objectKey)).toEqual(['disclosure.k', 'disclosure.minBackfillBatch'])
    expect(all[2].pair!.partners!.map((p) => p.objectKey)).toEqual(['disclosure.k', 'price.kPrice'])
    expect(all[2].pair!.partner.objectKey).toBe('disclosure.k')
    /* 下一张变更单的序号紧接着：三条只占了一个 */
    as(AUDITOR)
    await data('rejectParamChange', { params: { changeId: all[1].changeId }, body: { comment: '先不调' } })
    /* 最小回补批量先单独调到 10 并生效，之后只放 k 和 k_价两项的变更单才提交得了（最小回补批量不能小于 k） */
    as(SUPER)
    const batch = await data<ParamChangeDetail>('submitParamChange', { body: { paramType: 'PLATFORM_PARAM', objectKey: 'disclosure.minBackfillBatch', value: '10', reason: '先调大回补批量', effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '监管要求' } })
    as(AUDITOR)
    await data('approveParamChange', { params: { changeId: batch.change.changeId }, body: {} })
    as(SUPER)
    const next = await data<ParamChangeDetail>('submitParamPairChange', { body: { ...pair, kValue: '6', kPriceValue: '9', minBackfillBatchValue: undefined } })
    expect([created.change.changeNo.slice(-2), batch.change.changeNo.slice(-2), next.change.changeNo.slice(-2)]).toEqual(['01', '02', '03'])
    expect(next.change.pair!.partners!.map((p) => p.objectKey)).toEqual(['price.kPrice'])
    expect(next.change.pair!.partner.objectKey).toBe('price.kPrice')
  })

  it('只用于调大：k 没有调大 3535；放进来的 k_价、最小回补批量没有变 3532、调小 3535；一项都没放进 2002；都不留下变更', async () => {
    await reject({ kValue: '5' }, 409, 3535, '一起改只用于调大格子阈值 k：k 的新值要大于现行的值。调小 k 请提交 k 的单项变更')
    await reject({ kValue: '4', minBackfillBatchValue: '9' }, 409, 3535)
    await reject({ kValue: '6', minBackfillBatchValue: '5' }, 409, 3532, '最小回补批量的新值和现行的值一样：放进一起改的每一项都要调大，不调的这一项不要放进变更单')
    await reject({ kValue: '6', kPriceValue: '8' }, 409, 3532, 'k_价的新值和现行的值一样：放进一起改的每一项都要调大，不调的这一项不要放进变更单')
    await reject({ kValue: '6', kPriceValue: '7' }, 409, 3535, '一起改里k_价的新值不能小于现行的值。调小k_价请提交它的单项变更')
    await reject({ kValue: '6', minBackfillBatchValue: undefined }, 400, 2002, '一起改除了格子阈值 k，还要放进 k_价、最小回补批量里的至少一项；只调大 k 请提交 k 的单项变更')
    /* k 没填：只放了它一项时和放了别的项时，后端的提示差一个空格，照它的原样 */
    await reject({ kValue: undefined, minBackfillBatchValue: undefined }, 400, 2002, '请填写格子阈值 k 的新值')
    await reject({ kValue: undefined }, 400, 2002, '请填写格子阈值 k的新值')
    await reject({ reason: ' ' }, 400, 2002, '请填写变更原因')
    expect(await changes()).toHaveLength(4)
  })

  it('生效后的一组取值仍要满足已有的约束：放进来的互相用新值比，没放进来的按现行值和在途值比；取值范围', async () => {
    await reject({ kValue: '8', minBackfillBatchValue: '6' }, 409, 3533, '最小回补批量不能小于 k')
    /* k_价是 8、没放进变更单时，k 和最小回补批量都改成 9 不行；把 k_价也放进来调到 9 就可以 */
    await reject({ kValue: '9', minBackfillBatchValue: '9' }, 409, 3533, '价格的最小有价企业数 k_价不能低于 k')
    /* 只放 k_价：最小回补批量现行的 5 小于新的 k */
    await reject({ kValue: '6', kPriceValue: '9', minBackfillBatchValue: undefined }, 409, 3533, '最小回补批量不能小于 k')
    await reject({ kValue: '21', kPriceValue: '21', minBackfillBatchValue: '21' }, 409, 3533, 'k 不能大于最小数据池企业数 N_min')
    await reject({ kValue: '51', minBackfillBatchValue: '50' }, 400, 2530)
    await reject({ kValue: '六' }, 400, 2530)
    await reject({ effectiveAt: undefined }, 400, 2531)
    expect((await data<ParamChangeDetail>('submitParamPairChange', { body: { ...pair, kValue: '9', kPriceValue: '9', minBackfillBatchValue: '10' } })).change.status).toBe('IN_REVIEW')
  })

  it('提前公告照 k 的单项变更：默认 7 天，可以关闭并填原因，关闭了的可以复核通过后即生效', async () => {
    await reject({ effectiveMode: 'ON_APPROVAL', effectiveAt: undefined }, 400, 2531, '要提前公告的变更须指定生效时间')
    await reject({ announceOff: true }, 400, 2533)
    await reject({ announceDays: 0 }, 400, 2003)
    await reject({ announceDays: 61, effectiveAt: mockDayAfter(90) }, 400, 2003)
    const off = await data<ParamChangeDetail>('submitParamPairChange', { body: instant })
    expect(off.change).toMatchObject({ announceDays: 0, announceOff: true, announceOffReason: instant.announceOffReason, effectiveMode: 'ON_APPROVAL' })
    expect(await changeOf(off.change.pair!.partner.changeId)).toMatchObject({ announceOff: true, announceOffReason: instant.announceOffReason })
  })

  it('在途互斥：变更单在途时单上各项都不能再提交别的变更；放进变更单的任一项有在途的单项变更时不能提交一起改（3531），提示里说是哪一项', async () => {
    /* k 调到 4 是放宽：和后端一样要提前 7 天公告、指定生效时间，否则轮不到查在途互斥就先被 2531 拒绝 */
    const single = (objectKey: string, value: string): object => ({ paramType: 'PLATFORM_PARAM', objectKey, value, reason: '单项', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 })
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    await reject({ kValue: '7', minBackfillBatchValue: '7' }, 409, 3531, '“单元格最小贡献企业数”已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的')
    await refused('submitParamChange', { body: single('disclosure.k', '4') }, 409, 3531)
    await refused('submitParamChange', { body: single('disclosure.minBackfillBatch', '9') }, 409, 3531)
    /* k_价不在这张单上，可以单独改 */
    const kPrice = await data<ParamChangeDetail>('submitParamChange', { body: single('price.kPrice', '9') })
    await data<ParamChangeDetail>('withdrawParamChange', { params: { changeId: created.change.changeId } })
    /* k_价有在途的单项变更：放进 k_价的一起改提交不了，不放它的可以（k 的新值还要满足 k_价在途的值，这里满足） */
    await reject({ kValue: '6', kPriceValue: '10', minBackfillBatchValue: '6' }, 409, 3531, '“价格单元格最小有价企业数”已有一条待复核的变更，要等它复核通过并生效、被驳回或者撤回以后才能提交新的')
    await data<ParamChangeDetail>('withdrawParamChange', { params: { changeId: kPrice.change.changeId } })
    for (const [objectKey, value] of [['disclosure.minBackfillBatch', '9'], ['disclosure.k', '4']]) {
      const one = await data<ParamChangeDetail>('submitParamChange', { body: single(objectKey, value) })
      await reject({}, 409, 3531)
      await data<ParamChangeDetail>('withdrawParamChange', { params: { changeId: one.change.changeId } })
    }
    expect((await data<ParamChangeDetail>('submitParamPairChange', { body: pair })).change.status).toBe('IN_REVIEW')
  })

  it('待生效时不能再提交：变更单复核通过以后，单上各项的单项修改和新的一起改都是 3531，提示要先撤销', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    as(AUDITOR)
    await data('approveParamChange', { params: { changeId: created.change.changeId }, body: {} })
    await reject({ kValue: '9', kPriceValue: '9', minBackfillBatchValue: '9' }, 409, 3531, '“单元格最小贡献企业数”已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交')
    await refused('submitParamChange', { body: { paramType: 'PLATFORM_PARAM', objectKey: 'disclosure.minBackfillBatch', value: '9', reason: '单项', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) } }, 409, 3531, '这个对象已有一条复核通过、还没有生效的变更，要先撤销待生效的变更再重新提交')
  })

  it('提交人不能复核自己的变更单（对哪一条做都是 1530）；撤回是整张单一起撤回', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: { ...pair, kValue: '9', kPriceValue: '10', minBackfillBatchValue: '9' } })
    const ids = [created.change.changeId, ...created.change.pair!.partners!.map((p) => p.changeId)]
    expect(ids).toHaveLength(3)
    for (const changeId of ids) {
      await refused('approveParamChange', { params: { changeId }, body: {} }, 403, 1530)
      await refused('rejectParamChange', { params: { changeId }, body: { comment: '不同意' } }, 403, 1530)
    }
    const withdrawn = await data<ParamChangeDetail>('withdrawParamChange', { params: { changeId: ids[2] } })
    expect(withdrawn.change).toMatchObject({ objectKey: 'disclosure.minBackfillBatch', status: 'WITHDRAWN', pair: { lead: false, partner: { changeId: ids[0], status: 'WITHDRAWN' } } })
    expect(withdrawn.change.pair!.partners!.map((p) => p.status)).toEqual(['WITHDRAWN', 'WITHDRAWN'])
    for (const changeId of ids) expect((await changeOf(changeId)).status).toBe('WITHDRAWN')
  })

  it('别人复核通过：复核通过后即生效的各条一起生效，各留一个版本，各参数的现行值都是新值；之后单独调大 k 仍受最小回补批量约束', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: instant })
    const ids = [created.change.changeId, created.change.pair!.partner.changeId]
    as(AUDITOR)
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: { changeId: ids[1] }, body: { comment: '同意' } })
    expect(approved.change).toMatchObject({ objectKey: 'disclosure.minBackfillBatch', status: 'EFFECTIVE', versionNo: 1, reviewerName: AUDITOR, canCancel: false, pair: { partner: { changeId: ids[0], status: 'EFFECTIVE', versionNo: 1 } } })
    const { items } = await data<ParamList>('listParams')
    for (const code of ['disclosure.k', 'disclosure.minBackfillBatch']) {
      const item = items.find((i) => i.code === code)!
      expect(item).toMatchObject({ value: '8', valueLabel: '8 家', usingDefault: false, versionNo: 1 })
      expect(item.inFlight).toBeUndefined()
      const versions = await data<ParamVersion[]>('listParamVersions', { params: { paramType: 'PLATFORM_PARAM', objectKey: code } })
      expect(versions).toMatchObject([{ versionNo: 1, value: '8', status: 'EFFECTIVE', pair: { pairNo: created.change.changeNo } }])
    }
    await refused('approveParamChange', { params: { changeId: ids[0] }, body: {} }, 409, 3102)
    await refused('submitParamChange', { body: { paramType: 'PLATFORM_PARAM', objectKey: 'disclosure.k', value: '9', reason: '再收紧', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14) } }, 409, 3533)
  })

  it('指定生效时间的：复核通过以后整张单待生效；申请撤销、驳回撤销、复核通过撤销都是整张单一起；驳回也是整张单一起', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: { ...pair, kValue: '9', kPriceValue: '10', minBackfillBatchValue: '9' } })
    const ids = [created.change.changeId, ...created.change.pair!.partners!.map((p) => p.changeId)]
    const statuses = async (): Promise<string[]> => Promise.all(ids.map(async (changeId) => (await changeOf(changeId)).status))
    as(AUDITOR)
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: { changeId: ids[1] }, body: {} })
    expect(approved.change).toMatchObject({ status: 'PENDING_EFFECTIVE', effectiveAt: pair.effectiveAt, canCancel: true, pair: { partner: { status: 'PENDING_EFFECTIVE' } } })
    expect(await statuses()).toEqual(['PENDING_EFFECTIVE', 'PENDING_EFFECTIVE', 'PENDING_EFFECTIVE'])
    expect(await itemOf('disclosure.k')).toMatchObject({ value: '5', inFlight: { status: 'PENDING_EFFECTIVE' } })

    const applied = await data<ParamChangeDetail>('cancelParamChange', { params: { changeId: ids[2] }, body: { reason: '先撤销' } })
    expect(applied.change).toMatchObject({ status: 'CANCEL_REVIEW', cancelApplicantName: AUDITOR, cancelReason: '先撤销' })
    expect(applied.change.pair!.partners!.map((p) => p.status)).toEqual(['CANCEL_REVIEW', 'CANCEL_REVIEW'])
    expect(await statuses()).toEqual(['CANCEL_REVIEW', 'CANCEL_REVIEW', 'CANCEL_REVIEW'])
    for (const changeId of ids) await refused('approveParamChangeCancel', { params: { changeId }, body: {} }, 403, 1530)
    as(SUPER)
    await data('rejectParamChangeCancel', { params: { changeId: ids[0] }, body: { comment: '口径已经核过' } })
    expect(await statuses()).toEqual(['PENDING_EFFECTIVE', 'PENDING_EFFECTIVE', 'PENDING_EFFECTIVE'])
    expect(await changeOf(ids[2])).toMatchObject({ cancelStatus: 'REJECTED', cancelReviewComment: '口径已经核过' })
    await data('cancelParamChange', { params: { changeId: ids[0] }, body: { reason: '还是要撤' } })
    as(AUDITOR)
    const cancelled = await data<ParamChangeDetail>('approveParamChangeCancel', { params: { changeId: ids[1] }, body: {} })
    expect(cancelled.change).toMatchObject({ status: 'WITHDRAWN', withdrawReason: '还是要撤', withdrawnByName: SUPER, pair: { partner: { changeId: ids[0], status: 'WITHDRAWN' } } })
    expect(await statuses()).toEqual(['WITHDRAWN', 'WITHDRAWN', 'WITHDRAWN'])
    for (const code of ['disclosure.k', 'price.kPrice', 'disclosure.minBackfillBatch']) expect((await itemOf(code)).inFlight).toBeUndefined()

    as(SUPER)
    const again = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    as(AUDITOR)
    const rejected = await data<ParamChangeDetail>('rejectParamChange', { params: { changeId: again.change.changeId }, body: { comment: '先不调' } })
    expect(rejected.change).toMatchObject({ status: 'REJECTED', reviewComment: '先不调', pair: { partner: { status: 'REJECTED' } } })
    expect(await changeOf(again.change.pair!.partner.changeId)).toMatchObject({ status: 'REJECTED', reviewComment: '先不调' })
  })

  it('撤销待复核的变更单到了生效时间整张单照常生效（随行的在前、k 在后），各条的撤销申请一起关闭', async () => {
    const created = await data<ParamChangeDetail>('submitParamPairChange', { body: pair })
    const ids = [created.change.changeId, created.change.pair!.partner.changeId]
    as(AUDITOR)
    await data('approveParamChange', { params: { changeId: ids[0] }, body: {} })
    await data('cancelParamChange', { params: { changeId: ids[0] }, body: { reason: '先撤销' } })
    jumpDays(15)
    for (const changeId of ids) expect(await changeOf(changeId)).toMatchObject({ status: 'EFFECTIVE', versionNo: 1, activatedAt: pair.effectiveAt, cancelStatus: 'CLOSED', cancelReviewComment: '变更已按原定时间生效，撤销申请关闭' })
    expect(await itemOf('disclosure.k')).toMatchObject({ value: '8' })
    expect(await itemOf('disclosure.minBackfillBatch')).toMatchObject({ value: '8' })
    expect((await data<ParamList>('listParams')).revision).toBe(PROTO_VERSION + 2)
  })
})
