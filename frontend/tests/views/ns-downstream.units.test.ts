/* “非钢材下游准入与申报核对”里不带画面的几块：把接口的值写成页面文字（text.ts）、所在地的写法（data.ts），
 * 以及这一页自己的 mock（src/mock/handlers/ns-downstream.ts）：示例数据和原型对得上、规则和后端一样、
 * 包在参数中心已有的 mock 外面那一层不改变别的页面在 mock 下看到的内容。 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AdmissionCategory, AdmissionDetail, AdmissionListItem, ListingCheck, ParamChangeDetail, ParamChangePage, ParamChangeType, ParamList, ParamObject, ParamVersion } from '@/api/sdp-biz-api'
import { OPERATIONS, type OperationTypes } from '@/api/operations'
import { mocks } from '@/mock/handlers'
import {
  NS_NEXT_CHANGE,
  PROTO_BAND,
  PROTO_CHECK,
  nsDownstreamMocks,
  nsMockDayAfter,
  parseBoundaries,
  resetNsDownstreamMock,
  setNsCheckMockReviewRequired,
  setNsParamMockCancelApplicant,
  withNsBandMockCancelRequest,
  withNsBandMockChange,
  withNsBandMockPendingEffective,
} from '@/mock/handlers/ns-downstream'
import { paramsMocks, resetParamMocks } from '@/mock/handlers/params'
import { createMockRegistry, mockError } from '@/mock/registry'
import { prototypeGlobals } from '@/mock/prototype'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'
import { regionText } from '@/views/admin/ns-downstream/data'
import { dayAfter } from '@/views/admin/ns-downstream/ops'
import {
  acceptanceText,
  bandLabel,
  bandTexts,
  bandsLine,
  categoriesLine,
  categoryTip,
  checkOpen,
  checkTag,
  dateText,
  defaultSupplements,
  goodsRank,
  intentWaiting,
  kindText,
  mismatchText,
  monthDayText,
  parseCuts,
  remindText,
  reviewDesc,
  reviewTip,
  scaleLines,
  statusNote,
  statusTag,
  timeText,
} from '@/views/admin/ns-downstream/text'
import { readProto } from '../helpers/prototype'

const cat = (name: string, over: Partial<AdmissionCategory> = {}): AdmissionCategory => ({ categoryCode: name, name, steel: true, accepted: true, main: false, ...over })

const item = (over: Partial<AdmissionListItem> = {}): AdmissionListItem => ({
  applicationId: '1',
  enterpriseId: '9675001',
  enterpriseName: '示例企业',
  status: 'PENDING',
  businessForm: 'TRADER',
  nonSteelOnly: false,
  categories: [cat('建筑钢材', { main: true })],
  source: 'SELF_REGISTERED',
  certifiedAtSubmit: true,
  agreementConfirmed: true,
  submittedAt: '2026-11-24T09:30:00+08:00',
  submitCount: 1,
  ...over,
})

describe('时间的写法（东八区）', () => {
  it('日期、日期加时分、月-日', () => {
    expect(dateText('2026-11-24T09:30:00+08:00')).toBe('2026-11-24')
    expect(timeText('2026-11-24T09:30:00+08:00')).toBe('2026-11-24 09:30')
    expect(monthDayText('2026-11-10T10:00:00+08:00')).toBe('11-10')
  })

  it('别的时区给的时间换成东八区（跨日的也对）', () => {
    expect(timeText('2026-11-23T17:05:00Z')).toBe('2026-11-24 01:05')
    expect(dateText('2026-12-31T16:00:00Z')).toBe('2027-01-01')
  })

  it('没有、读不出来的写“—”', () => {
    expect(dateText(undefined)).toBe('—')
    expect(timeText('')).toBe('—')
    expect(monthDayText('不是时间')).toBe('—')
  })
})

describe('准入申请的写法', () => {
  it('状态的颜色：待审核橙、已通过绿、其余灰', () => {
    expect((['PENDING', 'APPROVED', 'RETURNED', 'INTENT', 'DEFERRED'] as const).map(statusTag)).toEqual(['warning', 'success', 'info', 'info', 'info'])
  })

  it('状态下面的小字：照原型各状态的写法，日期用审核的日期', () => {
    const reviewedAt = '2026-11-20T16:00:00+08:00'
    expect(statusNote(item({ status: 'APPROVED', reviewedAt }))).toBe('2026-11-20 通过，已通知企业')
    expect(statusNote(item({ status: 'RETURNED', reviewedAt }))).toBe('2026-11-20 退回，等企业补充')
    expect(statusNote(item({ status: 'RETURNED' }))).toBe('退回，等企业补充')
    expect(statusNote(item({ status: 'INTENT', reviewedAt }))).toBe('已转入意向登记')
    expect(statusNote(item({ status: 'DEFERRED', reviewedAt }))).toBe('等业务方确认 N-82')
    expect(statusNote(item())).toBe('')
    expect(statusNote(item({ submitCount: 2 }))).toBe('第 2 次提交')
  })

  it('类型：加工企业、终端用户先看；再看只经营非钢材、两类都经营、只经营钢材', () => {
    const ns = cat('配套辅材', { steel: false })
    expect(kindText(item({ businessForm: 'PROCESSOR', nonSteelOnly: true, categories: [ns] }))).toBe('加工企业')
    expect(kindText(item({ businessForm: 'END_USER' }))).toBe('终端用户')
    expect(kindText(item({ nonSteelOnly: true, categories: [ns] }))).toBe('只经营非钢材')
    expect(kindText(item({ categories: [cat('建筑钢材'), ns] }))).toBe('钢材和非钢材都经营')
    expect(kindText(item())).toBe('只经营钢材')
  })

  it('受理范围的小字和大类标签的提示', () => {
    const out = cat('水泥', { steel: false, accepted: false })
    expect(acceptanceText([cat('建筑钢材'), cat('管材')])).toBe('全部在受理范围内')
    expect(acceptanceText([cat('建筑钢材'), out])).toBe('部分不在受理范围内，只接收范围内的')
    expect(acceptanceText([out])).toBe('全部不在受理范围内')
    expect(categoryTip(cat('建筑钢材'))).toBe('在受理范围内')
    expect(categoryTip(out)).toBe('不在受理范围内：这类货物的数据暂不接收')
  })

  it('弹窗里“申报的经营大类”一行：不受理的注明，主营写在后面', () => {
    expect(categoriesLine([cat('配套辅材', { main: true, steel: false }), cat('五金工具', { accepted: false, steel: false })])).toBe('配套辅材、五金工具（不在受理范围）；主营 配套辅材')
    expect(categoriesLine([cat('管材')])).toBe('管材')
  })

  it('规模档：非钢材在上、钢材在下；钢材认契约里画像的五档，认不出的显示编码', () => {
    expect(scaleLines({})).toEqual([])
    expect(scaleLines({ steelScaleTier: 'BELOW_5' })).toEqual(['钢材 5 万吨以下'])
    expect(scaleLines({ steelScaleTier: 'ABOVE_100', nonSteelScaleTier: 'T2' })).toEqual(['非钢材 T2', '钢材 100 万吨以上'])
    expect(scaleLines({ steelScaleTier: 'X' })).toEqual(['钢材 X'])
    expect(['FROM_5_TO_20', 'FROM_20_TO_50', 'FROM_50_TO_100'].map((t) => scaleLines({ steelScaleTier: t })[0])).toEqual(['钢材 5–20 万吨', '钢材 20–50 万吨', '钢材 50–100 万吨'])
  })

  it('审核弹窗的说明、提示、默认勾上的补充项：按后端给的不能通过的原因', () => {
    const d = (approveBlockers: AdmissionDetail['approveBlockers'], over: Partial<AdmissionDetail> = {}): Pick<AdmissionDetail, 'approveBlockers' | 'categories' | 'businessForm'> => ({ approveBlockers, categories: [cat('建筑钢材')], businessForm: 'TRADER', ...over })
    expect(reviewDesc(d([]))).toBe('')
    expect(reviewDesc(d([], { categories: [cat('配套辅材'), cat('五金工具', { accepted: false })] }))).toContain('部分经营大类不在受理范围内')
    expect(reviewDesc(d(['NO_ACCEPTED_CATEGORY', 'FORM_NOT_ADMITTED']))).toContain('全部不在受理范围内')
    expect(reviewDesc(d(['FORM_NOT_ADMITTED'], { businessForm: 'PROCESSOR' }))).toBe('加工企业能不能以下游身份接入，业务方还没有说（N-82）。这里先不通过。')
    expect(reviewDesc(d(['FORM_NOT_ADMITTED'], { businessForm: 'END_USER' }))).toBe('终端用户能不能以下游身份接入，业务方还没有说（N-82）。这里先不通过。')
    const normal = '准入条件与经营钢材的经销企业相同，不另加材料。通过后企业可以配置数据源并开始上传。'
    const blocked = '企业认证没有通过或协议没有签署的，不能通过。'
    expect(reviewTip(d([]))).toBe(normal)
    expect(reviewTip(d(['NOT_CERTIFIED']))).toBe(blocked)
    expect(reviewTip(d(['AGREEMENT_NOT_CONFIRMED']))).toBe(blocked)
    expect(reviewTip(d(['NO_ACCEPTED_CATEGORY', 'AGREEMENT_NOT_CONFIRMED']))).toBe(normal)
    expect(defaultSupplements(d([]))).toEqual([])
    expect(defaultSupplements(d(['AGREEMENT_NOT_CONFIRMED', 'NOT_CERTIFIED']))).toEqual(['CERTIFICATION', 'AGREEMENT'])
    expect(defaultSupplements(d(['NO_ACCEPTED_CATEGORY']))).toEqual([])
  })
})

describe('意向登记的算法', () => {
  const cable = cat('电线电缆', { steel: false, accepted: false })
  const cement = cat('水泥', { steel: false, accepted: false })

  it('还在等：状态是登记意向、没有通知过', () => {
    expect(intentWaiting(item({ status: 'INTENT' }))).toBe(true)
    expect(intentWaiting(item({ status: 'INTENT', scopeNoticedAt: '2026-11-24T11:00:00+08:00' }))).toBe(false)
    expect(intentWaiting(item({ status: 'PENDING' }))).toBe(false)
  })

  it('货物排行：只数还在等的，多的在前，一样多的按先出现的', () => {
    const rank = goodsRank([
      item({ status: 'INTENT', categories: [cement] }),
      item({ status: 'INTENT', categories: [cable, cement] }),
      item({ status: 'INTENT', categories: [cable], scopeNoticedAt: '2026-11-24T11:00:00+08:00' }),
      item({ status: 'PENDING', categories: [cable] }),
    ])
    expect(rank).toEqual([
      { code: '水泥', name: '水泥', count: 2, accepted: false },
      { code: '电线电缆', name: '电线电缆', count: 1, accepted: false },
    ])
    expect(goodsRank([])).toEqual([])
  })
})

describe('申报核对的写法', () => {
  const base: ListingCheck = {
    enterpriseId: '200001',
    enterpriseName: '示例企业',
    months: 3,
    declared: [{ categoryCode: 'A', name: '建筑钢材', noData: false }],
    distribution: [{ categoryCode: 'A', name: '建筑钢材', sharePercent: 100, declared: true }],
    undeclaredUploaded: false,
    declaredNoData: false,
    status: 'FOLLOW_UP',
    remindCount: 0,
    checkedAt: '2026-11-24T02:00:00+08:00',
  }

  it('不符的地方：上传了没申报的、申报了没数据的，两样都有用分号连；月数用这一家自己的', () => {
    expect(mismatchText(base)).toBe('—')
    const undeclared: ListingCheck = { ...base, months: 4, undeclaredUploaded: true, distribution: [...base.distribution, { categoryCode: 'B', name: '配套辅材', sharePercent: 18, declared: false }, { categoryCode: 'C', name: '管材', sharePercent: 12, declared: false }] }
    expect(mismatchText(undeclared)).toBe('连续 4 个月上传了没有申报的“配套辅材”、“管材”')
    const empty: ListingCheck = { ...base, declaredNoData: true, declared: [...base.declared, { categoryCode: 'D', name: '型钢', noData: true }] }
    expect(mismatchText(empty)).toBe('申报的“型钢”连续 3 个月没有任何数据')
    expect(mismatchText({ ...undeclared, months: 3, declaredNoData: true, declared: empty.declared })).toBe('连续 3 个月上传了没有申报的“配套辅材”、“管材”；申报的“型钢”连续 3 个月没有任何数据')
  })

  it('提醒了几次、状态的颜色、还要不要跟进', () => {
    expect(remindText(base)).toBe('没有提醒过')
    expect(remindText({ ...base, remindCount: 2, lastRemindedAt: '2026-11-10T10:00:00+08:00' })).toBe('2 次，最近 11-10')
    expect((['FOLLOW_UP', 'REMINDED', 'CORRECTED', 'EXPLAINED'] as const).map(checkTag)).toEqual(['warning', 'primary', 'success', 'success'])
    expect((['FOLLOW_UP', 'REMINDED', 'CORRECTED', 'EXPLAINED'] as const).map(checkOpen)).toEqual([true, true, false, false])
  })
})

describe('规模档的写法', () => {
  it('一档的写法和后端 NonSteelBand.label 的六个例子一样', () => {
    expect(bandLabel(0, 500)).toBe('500 万元以下')
    expect(bandLabel(500, 2000)).toBe('500–2000 万元')
    expect(bandLabel(2000, 10000)).toBe('2000 万–1 亿元')
    expect(bandLabel(10000, 50000)).toBe('1–5 亿元')
    expect(bandLabel(10000, undefined)).toBe('1 亿元以上')
    expect(bandLabel(15000, undefined)).toBe('15000 万元以上')
  })

  it('原型的四档（公共脚本里的 M.SCALE_NS）用原型的分界值算出来一字不差', () => {
    const proto = (prototypeGlobals().M as { SCALE_NS: string[] }).SCALE_NS
    expect(bandTexts(PROTO_BAND.cuts)).toEqual(proto)
  })

  it('分界值的读法：JSON 数组和逗号分开都认；不是从小到大的正整数、超过 9 个、超过上限的读不出来', () => {
    expect(parseCuts('[500,2000,10000]')).toEqual([500, 2000, 10000])
    expect(parseCuts(' 300， 1000 ,5000 ')).toEqual([300, 1000, 5000])
    expect(parseCuts('[100]')).toEqual([100])
    for (const bad of [undefined, '', '[]', '[500,500]', '[2000,500]', '[0,5]', '[1.5,3]', 'a,b', '[1,2,3,4,5,6,7,8,9,10]', '[10000001]', '500,,2000']) expect(parseCuts(bad), String(bad)).toBeNull()
    expect(parseCuts('[10000000]')).toEqual([10000000])
  })

  it('页面的读法和 mock（照后端写的）的读法对同一批写法给一样的结果', () => {
    for (const raw of ['[500,2000,10000]', '300,1000', '[2000,500]', '', 'x', '[1,2,3,4,5,6,7,8,9]', '[1,2,3,4,5,6,7,8,9,10]', '[10000001]', '１,２']) expect(parseCuts(raw), raw).toEqual(parseBoundaries(raw))
  })

  it('一组分界值写成一行；读不出来的原样显示接口给的写法', () => {
    expect(bandsLine('[500,2000,10000]')).toBe('500 万元以下 / 500–2000 万元 / 2000 万–1 亿元 / 1 亿元以上')
    expect(bandsLine('[20000]')).toBe('2 亿元以下 / 2 亿元以上')
    expect(bandsLine('oops', '分界值（万元）：oops')).toBe('分界值（万元）：oops')
    expect(bandsLine('oops')).toBe('oops')
    expect(bandsLine(undefined)).toBe('—')
  })
})

describe('所在地和生效日期', () => {
  it('所在地：有名称写名称，县级代码落到地级，查不到写代码，没填写“—”', () => {
    const names = new Map([
      ['320000', '江苏省'],
      ['320200', '江苏省 · 无锡市'],
    ])
    expect(regionText('320200', names)).toBe('江苏省 · 无锡市')
    expect(regionText('320282', names)).toBe('江苏省 · 无锡市')
    expect(regionText('320000', names)).toBe('江苏省')
    expect(regionText('330100', names)).toBe('330100')
    expect(regionText(undefined, names)).toBe('—')
    expect(regionText('', new Map())).toBe('—')
  })

  describe('从今天起若干天以后的日期按东八区算', () => {
    afterEach(() => vi.useRealTimers())

    it('东八区已经是第二天的时候（UTC 还是前一天）', () => {
      vi.useFakeTimers({ toFake: ['Date'] })
      vi.setSystemTime(new Date('2026-11-23T17:00:00Z'))
      expect(dayAfter(0)).toBe('2026-11-24')
      expect(dayAfter(7)).toBe('2026-12-01')
      expect(nsMockDayAfter(30)).toBe('2026-12-24T00:00:00+08:00')
    })
  })
})

// ---------------------------------------------------------------- mock

async function call(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<{ status: number; code: number; data: unknown }> {
  const res = await callMock(mocks, operationId, req)
  const body = res.body as { code: number; data: unknown }
  return { status: res.status, code: body.code, data: body.data }
}

async function data<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await call(operationId, req)
  expect(res.code, JSON.stringify(res)).toBe(0)
  return res.data as T
}

const BAND = { paramType: 'NS_SCALE_BAND', objectKey: 'default' }
const MONTHS = { paramType: 'PLATFORM_PARAM', objectKey: 'other.declarationCheckMonths' }
const bandBody = (over: Record<string, unknown> = {}): Record<string, unknown> => ({ ...BAND, value: '[300,1000,5000]', reason: '试一下', effectiveMode: 'AT_TIME', effectiveAt: nsMockDayAfter(30), ...over })

describe('这一页的 mock', () => {
  beforeEach(() => {
    resetParamMocks()
    resetNsDownstreamMock()
    writeMockSession({ loggedIn: true, portal: 'admin' })
  })

  it('示例数据和原型页面脚本里的一样：规模档的版本、生效日、分界值、提交和复核的人，两个阈值', () => {
    const page = readProto('admin/ns-downstream.html')
    const band = /band: \{ ver: '([^']+)', at: '([^']+)', cuts: \[([\d, ]+)\], pend: null, hist: \[\{ ver: '[^']+', txt: [^,]+, at: '[^']+', by: '([^']+) \/ ([^']+)' \}\] \}/.exec(page)
    expect(band, '原型页面脚本里的 band 找不到，页面的结构可能变了').not.toBeNull()
    expect(PROTO_BAND).toEqual({ ver: band![1], at: band![2], cuts: band![3].split(',').map((s) => Number(s.trim())), by: band![4], reviewer: band![5] })
    const chk = /chk: \{ months: (\d+), pct: (\d+), pend: '' \}/.exec(page)
    expect(chk, '原型页面脚本里的 chk 找不到，页面的结构可能变了').not.toBeNull()
    expect(PROTO_CHECK).toEqual({ months: Number(chk![1]), pct: Number(chk![2]) })
  })

  it('规模档的现行版本、版本记录、变更记录', async () => {
    const object = await data<ParamObject>('getParamObject', { params: BAND })
    expect(object).toEqual({ ...BAND, objectName: '规模档（非钢材）分界值', versionNo: 1, value: '[500,2000,10000]', valueLabel: '分界值（万元）：500、2000、10000', effectiveFrom: '2026-11-18T00:00:00+08:00' })
    const versions = await data<ParamVersion[]>('listParamVersions', { params: BAND })
    expect(versions.map((v) => [v.versionNo, v.changeNo, v.value, v.effectiveFrom])).toEqual([[1, 'NSB-2026.11', '[500,2000,10000]', '2026-11-18T00:00:00+08:00']])
    const changes = await data<ParamChangePage>('listParamChanges', { params: BAND })
    expect(changes.items.map((c) => [c.changeNo, c.status, c.submitterName, c.reviewerName])).toEqual([['NSB-2026.11', 'EFFECTIVE', '林若彤', '赵启明']])
  })

  it('两个阈值是“其他参数”一组里的平台参数，和后端一样不须复核', async () => {
    const list = await data<ParamList>('listParams', { params: { group: 'OTHER' } })
    expect(list.items.map((i) => [i.code, i.value, i.unit, i.min, i.max, i.reviewRequired, i.usingDefault])).toEqual([
      ['other.declarationCheckMonths', '3', '个月', '1', '24', false, true],
      ['other.declarationCheckSharePercent', '10', '%', '1', '100', false, true],
    ])
  })

  it('包的这一层不改变别的页面看到的：不带分组的参数清单、别的分组、不点明对象的变更记录里都没有这一页的东西', async () => {
    const all = await data<ParamList>('listParams')
    expect(all.items.length).toBeGreaterThan(0)
    expect(all.items.filter((i) => i.code.startsWith('other.declarationCheck'))).toEqual([])
    const price = await data<ParamList>('listParams', { params: { group: 'PRICE' } })
    expect(price.items.length).toBeGreaterThan(0)
    expect(price.items.every((i) => i.group === 'PRICE')).toBe(true)
    withNsBandMockChange()
    const changes = await data<ParamChangePage>('listParamChanges')
    expect(changes.items.filter((c) => c.paramType === 'NS_SCALE_BAND' || c.objectKey.startsWith('other.declarationCheck'))).toEqual([])
    const platform = await data<ParamChangePage>('listParamChanges', { params: { paramType: 'PLATFORM_PARAM' } })
    expect(platform.items.filter((c) => c.objectKey.startsWith('other.declarationCheck'))).toEqual([])
  })

  it('别的参数照旧由参数中心原来的 mock 回', async () => {
    const all = await data<ParamList>('listParams')
    const code = all.items[0].code
    const object = await data<ParamObject>('getParamObject', { params: { paramType: 'PLATFORM_PARAM', objectKey: code } })
    expect(object.objectKey).toBe(code)
    expect((await call('getParamObject', { params: { paramType: 'PLATFORM_PARAM', objectKey: 'no.such.param' } })).code).not.toBe(0)
  })

  it('变更类型多返回“规模档（非钢材）分界值”，原来的一个不少', async () => {
    const types = await data<ParamChangeType[]>('listParamChangeTypes')
    expect(types.map((t) => [t.paramType, t.kind])).toEqual([
      ['PLATFORM_PARAM', 'KEY_VALUE'],
      ['NS_SCALE_BAND', 'RULE'],
    ])
  })

  it('规模档须复核：提交以后待复核，提交人自己不能复核（1530），别人复核以后等生效日期', async () => {
    const mine = await data<ParamChangeDetail>('submitParamChange', { body: bandBody() })
    expect([mine.change.changeId, mine.change.status, mine.change.canWithdraw, mine.change.canApprove]).toEqual([NS_NEXT_CHANGE, 'IN_REVIEW', true, false])
    expect(mine.change.afterLabel).toBe('分界值（万元）：300、1000、5000')
    expect((await call('approveParamChange', { params: { changeId: NS_NEXT_CHANGE }, body: {} })).code).toBe(1530)
    withNsBandMockChange('赵启明')
    const approved = await data<ParamChangeDetail>('approveParamChange', { params: { changeId: NS_NEXT_CHANGE }, body: {} })
    expect([approved.change.status, approved.change.canCancel, approved.change.reviewerName]).toEqual(['PENDING_EFFECTIVE', true, '林若彤'])
    expect((await data<ParamObject>('getParamObject', { params: BAND })).value).toBe('[500,2000,10000]')
  })

  it('规模档提交时的检查：取值不合 2530、和现行相同 3532、生效时间 2531、在途互斥 3531', async () => {
    expect((await call('submitParamChange', { body: bandBody({ value: '[2000,500]' }) })).code).toBe(2530)
    expect((await call('submitParamChange', { body: bandBody({ value: '500, 2000, 10000' }) })).code).toBe(3532)
    expect((await call('submitParamChange', { body: bandBody({ effectiveAt: nsMockDayAfter(-1) }) })).code).toBe(2531)
    expect((await call('submitParamChange', { body: bandBody({ effectiveAt: nsMockDayAfter(400) }) })).code).toBe(2531)
    await data('submitParamChange', { body: bandBody() })
    expect((await call('submitParamChange', { body: bandBody({ value: '[400]' }) })).code).toBe(3531)
  })

  it('规模档生效前撤销只是申请：进入撤销待复核、仍算在途、现行值不变；申请人自己不能复核（1530），另一人复核通过才算撤销', async () => {
    withNsBandMockPendingEffective()
    expect((await call('cancelParamChange', { params: { changeId: NS_NEXT_CHANGE }, body: { reason: ' ' } })).code).toBe(2002)
    const applied = (await data<ParamChangeDetail>('cancelParamChange', { params: { changeId: NS_NEXT_CHANGE }, body: { reason: '先撤销' } })).change
    expect([applied.status, applied.cancelStatus, applied.cancelApplicantName, applied.cancelReason]).toEqual(['CANCEL_REVIEW', 'APPLIED', '林若彤', '先撤销'])
    expect([applied.canCancel, applied.canReviewCancel, applied.withdrawnAt]).toEqual([false, false, undefined])
    const object = await data<ParamObject>('getParamObject', { params: BAND })
    expect([object.value, object.inFlight?.status, object.inFlight?.changeId]).toEqual(['[500,2000,10000]', 'CANCEL_REVIEW', NS_NEXT_CHANGE])
    expect((await call('submitParamChange', { body: bandBody({ value: '[400]' }) })).code).toBe(3531)
    expect((await call('cancelParamChange', { params: { changeId: NS_NEXT_CHANGE }, body: { reason: '再申请' } })).code).toBe(3102)
    expect((await call('approveParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: {} })).code).toBe(1530)
    expect((await call('rejectParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: { comment: '不撤了' } })).code).toBe(1530)
    expect((await data<ParamChangeDetail>('getParamChange', { params: { changeId: NS_NEXT_CHANGE } })).change.status).toBe('CANCEL_REVIEW')
    expect((await data<ParamChangePage>('listParamChanges', { params: { ...BAND, scope: 'TO_REVIEW' } })).items).toEqual([])
    expect((await data<ParamChangePage>('listParamChanges', { params: { ...BAND, status: 'PENDING_EFFECTIVE' } })).items.map((c) => c.status)).toEqual(['CANCEL_REVIEW'])

    setNsParamMockCancelApplicant(NS_NEXT_CHANGE, '赵启明')
    expect((await data<ParamChangeDetail>('getParamChange', { params: { changeId: NS_NEXT_CHANGE } })).change.canReviewCancel).toBe(true)
    expect((await data<ParamChangePage>('listParamChanges', { params: { ...BAND, scope: 'TO_REVIEW' } })).items.map((c) => c.changeId)).toEqual([NS_NEXT_CHANGE])
    const done = (await data<ParamChangeDetail>('approveParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: { comment: '同意' } })).change
    expect([done.status, done.cancelStatus, done.cancelReviewerName, done.cancelReviewComment]).toEqual(['WITHDRAWN', 'APPROVED', '林若彤', '同意'])
    expect([done.withdrawnByName, done.withdrawReason, done.canReviewCancel, done.canCancel]).toEqual(['赵启明', '先撤销', false, false])
    const after = await data<ParamObject>('getParamObject', { params: BAND })
    expect([after.value, after.inFlight]).toEqual(['[500,2000,10000]', undefined])
    expect((await call('approveParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: {} })).code).toBe(3102)
    expect((await data<ParamChangeDetail>('submitParamChange', { body: bandBody({ value: '[400]' }) })).change.status).toBe('IN_REVIEW')
  })

  it('驳回撤销：意见必填（2002），回到待生效、仍算在途，可以再申请；再申请时上一次复核的结果清掉', async () => {
    withNsBandMockCancelRequest('赵启明')
    expect((await call('rejectParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: { comment: ' ' } })).code).toBe(2002)
    const back = (await data<ParamChangeDetail>('rejectParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: { comment: '按原定时间生效' } })).change
    expect([back.status, back.cancelStatus, back.cancelReviewerName, back.cancelReviewComment]).toEqual(['PENDING_EFFECTIVE', 'REJECTED', '林若彤', '按原定时间生效'])
    expect([back.canCancel, back.canReviewCancel, back.effectiveAt]).toEqual([true, false, nsMockDayAfter(30)])
    expect((await data<ParamObject>('getParamObject', { params: BAND })).inFlight?.status).toBe('PENDING_EFFECTIVE')
    expect((await call('submitParamChange', { body: bandBody({ value: '[400]' }) })).code).toBe(3531)
    expect((await call('rejectParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: { comment: '再驳回一次' } })).code).toBe(3102)
    const again = (await data<ParamChangeDetail>('cancelParamChange', { params: { changeId: NS_NEXT_CHANGE }, body: { reason: '还是要撤' } })).change
    expect([again.status, again.cancelStatus, again.cancelApplicantName, again.cancelReason]).toEqual(['CANCEL_REVIEW', 'APPLIED', '林若彤', '还是要撤'])
    expect([again.cancelReviewerName, again.cancelReviewedAt, again.cancelReviewComment]).toEqual([undefined, undefined, undefined])
  })

  it('状态不对（3102）：待复核的不能申请撤销；没有申请撤销的不能复核撤销、驳回撤销', async () => {
    withNsBandMockChange('赵启明')
    expect((await call('cancelParamChange', { params: { changeId: NS_NEXT_CHANGE }, body: { reason: '先撤销' } })).code).toBe(3102)
    expect((await call('approveParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: {} })).code).toBe(3102)
    withNsBandMockPendingEffective()
    expect((await call('approveParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: {} })).code).toBe(3102)
    expect((await call('rejectParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: { comment: '不同意' } })).code).toBe(3102)
  })

  it('阈值不须复核：生效前撤销一个人就能做，直接撤回，没有撤销待复核这一步', async () => {
    const waiting = await data<ParamChangeDetail>('submitParamChange', { body: { ...MONTHS, value: '4', reason: '试一下', effectiveMode: 'AT_TIME', effectiveAt: nsMockDayAfter(30) } })
    expect([waiting.change.status, waiting.change.reviewRequired, waiting.change.canCancel]).toEqual(['PENDING_EFFECTIVE', false, true])
    const gone = (await data<ParamChangeDetail>('cancelParamChange', { params: { changeId: waiting.change.changeId }, body: { reason: '先不调了' } })).change
    expect([gone.status, gone.cancelStatus, gone.withdrawnByName, gone.withdrawReason]).toEqual(['WITHDRAWN', undefined, '林若彤', '先不调了'])
    expect((await data<ParamList>('listParams', { params: { group: 'OTHER' } })).items[0].inFlight).toBeUndefined()
  })

  it('复核撤销的两个操作只接这一页的变更：别的变更不由这里回', async () => {
    expect((await call('approveParamChangeCancel', { params: { changeId: '1' }, body: {} })).code).toBe(3101)
    expect((await call('rejectParamChangeCancel', { params: { changeId: '1' }, body: { comment: '不同意' } })).code).toBe(3101)
    withNsBandMockCancelRequest('赵启明')
    expect((await call('approveParamChangeCancel', { params: { changeId: '1' }, body: {} })).code).toBe(3101)
  })

  it('参数中心的 mock 以后自己登记了复核撤销的两个操作：这一页包在外面，不重复登记，别的变更交回参数中心', async () => {
    const registry = createMockRegistry<OperationTypes>(OPERATIONS)
    paramsMocks(registry)
    /* 参数中心的 mock 现在没有这两个操作时，先替它登记上（它已经登记了就用它的）：演的是“params.ts 先登记、这一页后包”的次序 */
    const stub = (): never => {
      throw mockError(3101, '参数中心自己回的')
    }
    const before: Record<string, number> = {}
    for (const id of ['approveParamChangeCancel', 'rejectParamChangeCancel'] as const) {
      if (!registry.get(id)) registry.define(id, { handler: stub, examples: [{ name: '不认识的变更', params: { changeId: '1' }, body: { comment: '意见' }, error: 3101 }] })
      before[id] = registry.get(id)!.examples.length
    }
    nsDownstreamMocks(registry)
    expect(registry.get('approveParamChangeCancel')!.examples).toHaveLength(before.approveParamChangeCancel + 3)
    expect(registry.get('rejectParamChangeCancel')!.examples).toHaveLength(before.rejectParamChangeCancel + 3)

    const other = await callMock(registry, 'approveParamChangeCancel', { params: { changeId: '1' }, body: {} })
    expect((other.body as { code: number }).code).not.toBe(0)
    withNsBandMockCancelRequest('赵启明')
    const mine = await callMock(registry, 'approveParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: {} })
    expect(mine.body).toMatchObject({ code: 0, data: { change: { status: 'WITHDRAWN', cancelStatus: 'APPROVED' } } })
    withNsBandMockCancelRequest('赵启明')
    const back = await callMock(registry, 'rejectParamChangeCancel', { params: { changeId: NS_NEXT_CHANGE }, body: { comment: '按原定时间生效' } })
    expect(back.body).toMatchObject({ code: 0, data: { change: { status: 'PENDING_EFFECTIVE', cancelStatus: 'REJECTED' } } })
  })

  it('阈值不须复核：提交以后直接生效，没有待复核这一步；改成须复核以后就要等复核', async () => {
    const done = await data<ParamChangeDetail>('submitParamChange', { body: { ...MONTHS, value: '4', reason: '试一下', effectiveMode: 'ON_APPROVAL' } })
    expect(done.change.status).toBe('EFFECTIVE')
    expect((await data<ParamList>('listParams', { params: { group: 'OTHER' } })).items[0].value).toBe('4')
    resetNsDownstreamMock()
    setNsCheckMockReviewRequired(true)
    const waiting = await data<ParamChangeDetail>('submitParamChange', { body: { ...MONTHS, value: '4', reason: '试一下', effectiveMode: 'ON_APPROVAL' } })
    expect(waiting.change.status).toBe('IN_REVIEW')
    const item = (await data<ParamList>('listParams', { params: { group: 'OTHER' } })).items[0]
    expect([item.value, item.reviewRequired, item.inFlight?.status]).toEqual(['3', true, 'IN_REVIEW'])
    expect((await call('submitParamChange', { body: { ...MONTHS, value: '25', reason: '试一下', effectiveMode: 'ON_APPROVAL' } })).code).toBe(2530)
  })
})
