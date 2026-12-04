/* PG-O11 防反推参数：页面上的文字（views/admin/privacy-params/text.ts）和不碰界面的那部分（model.ts）。
 * 文字每次都读原型的那一页逐项比对：原型改了，这里失败，回去照着改 text.ts。
 * 参数、变更的示例数据取自前端的 mock（它的数据就是原型页面上的那些，tests/mock/params.test.ts 保证这一点）。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type { DisclosureGranularityList, ParamChange, ParamChangePage, ParamItem, ParamList } from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import { PROTO_HISTORY, PROTO_PARAMS, PROTO_PENDING, mockDayAfter, resetParamMocks, setParamMockOperator } from '@/mock/handlers/params'
import { prototypeGlobals } from '@/mock/prototype'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'
import {
  DEFAULT_NOTICE_DAYS,
  LOOSEN_MIN_DAYS,
  REVIEW_DAYS,
  buildRows,
  busyMsg,
  busyNote,
  checkPair,
  checkPairItems,
  checkSingle,
  defaultDate,
  defaultLabel,
  dirOf,
  earliestDate,
  effHint,
  effectiveOf,
  foldChanges,
  historyNotes,
  historyNotice,
  isPageChange,
  lim,
  newCommonForm,
  newPairInput,
  noticeDate,
  noticeOfForm,
  noticeOfRow,
  pairCodes,
  pastNoticeDate,
  rejectedCancelNote,
  statusNote,
  statusTag,
  syncEff,
  withUnit,
  type CommonForm,
  type PairInput,
  type ParamRow,
} from '@/views/admin/privacy-params/model'
import { GROUPS, NO_DATA, PARAM_COPY, TEST_CASES, WAITING, WHOLE_DEFAULT, addDays, dateText, startOfDay, timeText, today } from '@/views/admin/privacy-params/text'
import { readProto } from '../helpers/prototype'

const page = readProto('admin/privacy-params.html')
/** 那条待复核的示例变更几天以后发公告：原型里是生效日减提前天数，离原型的“今天”（M.TODAY）几天；mock 把它换成离真实的今天同样远 */
const SEED_NOTICE_AFTER = Math.round((Date.parse(PROTO_PENDING[0].eff) - Date.parse((prototypeGlobals().M as { TODAY: string }).TODAY)) / 86_400_000) - PROTO_PENDING[0].days
const TODAY = '2026-12-01'

async function data<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await callMock(mocks, operationId, req)
  expect(res.status, JSON.stringify(res.body)).toBe(200)
  return (res.body as { data: T }).data
}

const loadItems = async (): Promise<ParamItem[]> => (await data<ParamList>('listParams')).items
const loadChanges = async (): Promise<ParamChange[]> => (await data<ParamChangePage>('listParamChanges', { params: { pageSize: 100 } })).items
const loadGranularity = (): Promise<DisclosureGranularityList> => data<DisclosureGranularityList>('listDisclosureGranularity')

async function loadRows(): Promise<{ rows: ParamRow[]; items: ParamItem[] }> {
  const items = await loadItems()
  return { rows: buildRows(items, await loadGranularity(), await loadChanges()), items }
}

const rowOf = (rows: ParamRow[], id: string): ParamRow => rows.find((r) => r.id === id)!
const form = (over: Partial<CommonForm> = {}): CommonForm => ({ ...newCommonForm(TODAY), reason: '法务意见', ...over })

const SUPER = '周明轩'
const AUDITOR = '吴靖'

beforeEach(() => {
  resetParamMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
  setParamMockOperator(SUPER)
})

describe('防反推参数：页面上的文字和原型一字不差', () => {
  it('23 项参数的顺序、名称、副标题、步长、方向、说明', () => {
    expect(PARAM_COPY).toHaveLength(PROTO_PARAMS.length)
    PARAM_COPY.forEach((copy, i) => {
      const p = PROTO_PARAMS[i]
      /* “品名以下查询的整周期”一行：原型已经改成全平台默认值，页面上这一行还没有接（T-M4-15 第三步第二段，等 T-M4-25 的接口），单独在下面一条里看 */
      if (p.id === 'whole') return
      expect({ id: copy.id, g: copy.g, name: copy.name, sub: copy.sub, step: copy.step, loose: copy.loose, legal: copy.legal, desc: copy.desc }, p.id).toEqual({ id: p.id, g: p.g, name: p.name, sub: p.code, step: p.step, loose: p.loose, legal: p.legal, desc: p.desc })
    })
  })

  it('“品名以下查询的整周期”一行还是按大类汇总的老写法，和原型不一样：原型已经是全平台默认值（第三步第二段没做，这里钉住现状，做的时候删掉这一条）', () => {
    const p = PROTO_PARAMS.find((x) => x.id === 'whole')!
    const copy = PARAM_COPY.find((x) => x.id === 'whole')!
    expect({ name: p.name, sub: p.code, v: p.v, def: p.def, opts: p.opts }).toEqual({ name: '品名以下查询的整周期', sub: '全平台默认值', v: '整旬', def: '整旬', opts: ['整旬', '整月', '整季'] })
    expect(p.desc).toContain('这里定的是全平台默认值，改动走本页的变更单，由另一人复核。')
    expect({ id: copy.id, g: copy.g, name: copy.name, code: copy.code, sub: copy.sub }).toEqual({ id: p.id, g: p.g, name: p.name, code: null, sub: '按大类配置' })
    expect(copy.desc).toContain('当前所有大类都按旬')
    expect(copy.desc).not.toBe(p.desc)
    expect(WHOLE_DEFAULT).toBe('全部大类旬')
  })

  it('每一项对着后端登记的参数编码；只有“最细规格粒度”“品名以下查询的整周期”两行没有', async () => {
    const items = await loadItems()
    expect(PARAM_COPY.filter((c) => c.code === null).map((c) => c.id)).toEqual(['spec', 'whole'])
    const coded = PARAM_COPY.filter((c) => c.code !== null)
    expect(new Set(coded.map((c) => c.code)).size).toBe(coded.length)
    for (const copy of coded) expect(items.find((i) => i.code === copy.code)?.name, copy.id).toBe(copy.name)
    expect(items.map((i) => i.code).sort()).toEqual(coded.map((c) => c.code!).sort())
  })

  it('两组的标题，“共 N 项”按实际列出的行数写出来和原型相同', () => {
    const groups = new Function(`return (${/groups: (\[[\s\S]*?\}\]),\n/.exec(page)![1]})`)() as { k: string; t: string; d: string }[]
    expect(GROUPS.map((g) => ({ k: g.k, t: g.t, d: g.d(PARAM_COPY.filter((c) => c.g === g.k).length) }))).toEqual(groups)
  })

  it('反推测试用例集：有多少类、每一类的类别、典型用例、期望结果、版本标记、是不是新增后还没有执行过，都照原型页面脚本', () => {
    const literal = /const TESTS = (\[[\s\S]*?\n {2}\])\.map\(/.exec(page)![1]
    const tests = (new Function(`return (${literal})`)() as (string | number)[][]).map((a) => ({ cat: a[0], ex: a[1], exp: a[2], tag: a[5] || (a[4] ? 'V0.2' : undefined), fresh: a[6] === 'new', revised: a[6] === 'chg' }))
    /* 原型是多少类就是多少类（V0.21 是 27 类，V0.24 是 28 类，V0.25、V0.26 各增补 5 类、6 类以后是 39 类），不在这里写死 */
    expect(tests.length).toBeGreaterThanOrEqual(39)
    expect(TEST_CASES.map((t) => ({ cat: t.cat, ex: t.ex, exp: t.exp, tag: t.tag, fresh: !!t.fresh, revised: !!t.revised }))).toEqual(tests)
    expect(new Set(TEST_CASES.map((t) => t.cat)).size).toBe(TEST_CASES.length)
    /* 新增后还没有执行过的：V0.21 的 4 类、V0.24 增补又经 V0.26 修订的 1 类、V0.25 的 5 类、V0.26 的 6 类 */
    expect(TEST_CASES.filter((t) => t.fresh).map((t) => t.tag)).toEqual([...Array<string>(4).fill('V0.21'), 'V0.26 修订', ...Array<string>(5).fill('V0.25'), ...Array<string>(6).fill('V0.26')])
    /* 期望结果改了、改了以后还没有执行过的：V0.26 修订的“分组差分” */
    expect(TEST_CASES.filter((t) => t.revised).map((t) => [t.cat, t.tag])).toEqual([['分组差分', 'V0.26 修订']])
    expect(TEST_CASES.some((t) => t.fresh && t.revised)).toBe(false)
    expect(TEST_CASES.filter((t) => t.tag === 'V0.13').map((t) => t.cat)).toEqual(['跨地区层级', '整周期', '归一回补'])
  })
})

describe('防反推参数：参数表的行', () => {
  it('取值、默认值的写法和原型的示例相同（数值加单位，选项写文字）', async () => {
    const { rows } = await loadRows()
    expect(rows.map((r) => r.id)).toEqual(PROTO_PARAMS.map((p) => p.id))
    for (const p of PROTO_PARAMS) {
      const row = rowOf(rows, p.id)
      if (p.id === 'spec') continue
      if (p.id === 'whole') {
        /* 原型是全平台默认值“整旬”；页面上这一行还是各大类的汇总（第三步第二段没做） */
        expect([p.v, p.def]).toEqual(['整旬', '整旬'])
        expect([row.valueText, row.defaultText, row.off]).toEqual(['全部大类旬', WHOLE_DEFAULT, false])
        continue
      }
      expect(row.valueText, p.id).toBe(`${p.v}${p.unit ?? ''}`)
      expect(row.defaultText, p.id).toBe(`${p.def}${p.unit ?? ''}`)
      expect(row.off, p.id).toBe(false)
    }
  })

  it('最近一次修改取最近一条复核通过的变更；没改过的是初始配置', async () => {
    const { rows } = await loadRows()
    /* 原型里 V0.13 新增的三项写的是“新增三项量指标参数”那条记录的时间：那条记录一次新增三项，不是哪一项参数的变更，
     * 参数中心的接口里没有这样的变更（mock 也没有收），这三行在页面上是“初始配置” */
    const ADDED = ['whole', 'bfCycle', 'bfBatch']
    for (const p of PROTO_PARAMS) expect(rowOf(rows, p.id).last, p.id).toEqual(ADDED.includes(p.id) ? null : (p.last ?? null))
    expect(PROTO_PARAMS.filter((p) => p.last).map((p) => p.id)).toEqual(['replace', ...ADDED, 'kPrice'])
  })

  it('有变更待复核的那一项标出来、不能再改；别的能改', async () => {
    const { rows } = await loadRows()
    const pid = PROTO_PENDING[0].pid!
    const pending = rowOf(rows, pid)
    expect(pending).toMatchObject({ pending: true, queued: false, canEdit: false, editTip: WAITING.inReview, nextText: '' })
    expect(rows.filter((r) => r.pending).map((r) => r.id)).toEqual([pid])
    expect(rows.filter((r) => !r.canEdit).map((r) => r.id)).toEqual(['spec', 'whole', pid])
    expect(rowOf(rows, 'k')).toMatchObject({ canEdit: true, editTip: '' })
  })

  it('已复核、待生效的（撤销待复核的也算）写“某日起改为某值”，“修改”还能点，点了提示先撤销；只读角色的不能改', async () => {
    const items = await loadItems()
    const k = items.find((i) => i.code === 'disclosure.k')!
    k.inFlight = { changeId: '1', changeNo: 'PC-1', status: 'PENDING_EFFECTIVE', afterValue: '6', afterLabel: '6 家', submittedByMe: false, effectiveAt: '2026-12-21T00:00:00+08:00' }
    const price = items.find((i) => i.code === 'price.kPrice')!
    price.inFlight = { ...k.inFlight, changeNo: 'PC-2', status: 'CANCEL_REVIEW', afterValue: '9', afterLabel: '9 家' }
    items.find((i) => i.code === 'disclosure.nMin')!.canSubmit = false
    const rows = buildRows(items, null, [])
    expect(rowOf(rows, 'k')).toMatchObject({ nextText: '2026-12-21 起改为 6 家', pending: false, queued: true, canEdit: true, editTip: '' })
    expect(rowOf(rows, 'kPrice')).toMatchObject({ nextText: '2026-12-21 起改为 9 家', pending: false, queued: true, canEdit: true })
    expect(rowOf(rows, 'nMin')).toMatchObject({ canEdit: false, editTip: WAITING.readonly })
  })

  it('只读的人（运营）一项也不能改', async () => {
    setParamMockOperator('林若彤')
    const { rows } = await loadRows()
    expect(rows.filter((r) => r.canEdit)).toEqual([])
    expect(rowOf(rows, 'k').editTip).toBe(WAITING.readonly)
  })

  it('最近一次修改：撤销待复核的在撤销复核通过以前仍算复核通过过；生效前撤销撤掉以后回到原来的', async () => {
    const [pending] = await loadChanges()
    await data('approveParamChange', { params: { changeId: pending.changeId }, body: {} })
    const approved = async (): Promise<ParamRow['last']> => rowOf((await loadRows()).rows, 'pTime').last
    expect(await approved()).toMatchObject({ by: AUDITOR, rv: SUPER })
    await data('cancelParamChange', { params: { changeId: pending.changeId }, body: { reason: '先撤销' } })
    expect(await approved()).toMatchObject({ by: AUDITOR, rv: SUPER })
    expect(rowOf((await loadRows()).rows, 'pTime')).toMatchObject({ queued: true, pending: false })
    setParamMockOperator(AUDITOR)
    await data('approveParamChangeCancel', { params: { changeId: pending.changeId }, body: {} })
    expect(await approved()).toBeNull()
    expect(rowOf((await loadRows()).rows, 'pTime')).toMatchObject({ queued: false, nextText: '' })
  })

  it('偏离建议值的标出来；接口没返回的参数写“—”', async () => {
    const items = await loadItems()
    const k = items.find((i) => i.code === 'disclosure.k')!
    Object.assign(k, { value: '6', valueLabel: '6 家' })
    const rows = buildRows(items.filter((i) => i.code !== 'price.rounding'), null, [])
    expect(rowOf(rows, 'k')).toMatchObject({ off: true, valueText: '6 家', defaultText: '5 家' })
    expect(rowOf(rows, 'roundPrice')).toMatchObject({ item: null, valueText: NO_DATA, defaultText: NO_DATA, canEdit: false, editTip: WAITING.noParam })
  })

  it('“品名以下查询的整周期”“最细规格粒度”两行从分品类披露粒度汇总', async () => {
    const items = await loadItems()
    const g = await loadGranularity()
    const rows = buildRows(items, g, [])
    expect(rowOf(rows, 'whole')).toMatchObject({ valueText: WHOLE_DEFAULT, defaultText: WHOLE_DEFAULT, off: false, canEdit: false, editTip: WAITING.wholeByCategory })
    expect(rowOf(rows, 'spec').editTip).toBe(WAITING.noSpecParam)
    expect(rowOf(rows, 'spec').valueText).toMatch(/^按大类配置，最细到/)

    expect(g.options.wholePeriod.find((o) => o.label === '月')?.value).toBe('MONTH')
    const month = 'MONTH' as const
    const mixed: DisclosureGranularityList = { ...g, items: g.items.map((it, i) => (i === 0 ? { ...it, value: { ...it.value, wholePeriod: month } } : it)) }
    expect(rowOf(buildRows(items, mixed, []), 'whole')).toMatchObject({ valueText: '按大类配置', off: true })
    const allMonth: DisclosureGranularityList = { ...g, items: g.items.map((it) => ({ ...it, value: { ...it.value, wholePeriod: month, specLevel: g.items[0].value.specLevel } })) }
    expect(rowOf(buildRows(items, allMonth, []), 'whole')).toMatchObject({ valueText: '全部大类月', off: true })
    expect(rowOf(buildRows(items, allMonth, []), 'spec').valueText).toBe(g.options.specLevel.find((o) => o.value === g.items[0].value.specLevel)!.label)

    const none = buildRows(items, null, [])
    expect(rowOf(none, 'whole')).toMatchObject({ valueText: NO_DATA, off: false })
    expect(rowOf(none, 'spec').valueText).toBe(NO_DATA)
  })

  it('数值加单位：百分号紧跟数字，别的单位前面空一格', async () => {
    expect(withUnit('20', '家')).toBe('20 家')
    expect(withUnit('50', '%')).toBe('50%')
    expect(withUnit('5,10', undefined)).toBe('5,10')
    const items = await loadItems()
    const bands = items.find((i) => i.code === 'disclosure.contributorBands')!
    expect(defaultLabel(bands)).toBe(bands.valueLabel)
    expect(defaultLabel({ ...bands, value: '3,8' })).toBe(bands.defaultValue)
  })
})

describe('防反推参数：这次改动的方向', () => {
  it('整数看这项参数改小是放宽还是改大是放宽；选项越靠前越宽；区间类的说不清方向；没改不标', async () => {
    const { rows } = await loadRows()
    expect(dirOf(rowOf(rows, 'k'), '4')).toBe('放宽')
    expect(dirOf(rowOf(rows, 'k'), '6')).toBe('收紧')
    expect(dirOf(rowOf(rows, 'dom1'), '55')).toBe('放宽')
    expect(dirOf(rowOf(rows, 'dom1'), '45')).toBe('收紧')
    expect(dirOf(rowOf(rows, 'geo'), 'PROVINCE')).toBe('收紧')
    expect(dirOf(rowOf(rows, 'time'), 'DAY_T3')).toBe('收紧')
    const time = rowOf(rows, 'time')
    expect(dirOf({ ...time, item: { ...time.item!, value: 'WEEK' } }, 'DAY_T1')).toBe('放宽')
    expect(dirOf(rowOf(rows, 'bands'), '5,10,20')).toBe('调整')
    expect(dirOf(rowOf(rows, 'k'), '5')).toBe('')
    expect(dirOf(rowOf(rows, 'k'), '')).toBe('')
    expect(dirOf(rowOf(rows, 'spec'), '1')).toBe('')
  })
})

describe('防反推参数：提交前的校验（原型的写法）', () => {
  it('没改、没写原因', async () => {
    const { rows, items } = await loadRows()
    expect(checkSingle(rowOf(rows, 'kPrice'), '8', form(), items, TODAY)).toBe('新值与当前值相同，无需提交')
    expect(checkSingle(rowOf(rows, 'kPrice'), '', form(), items, TODAY)).toBe('新值与当前值相同，无需提交')
    expect(checkSingle(rowOf(rows, 'kPrice'), '9', form({ reason: '  ' }), items, TODAY)).toBe('请填写变更原因')
    expect(checkSingle(rowOf(rows, 'kPrice'), '9', form(), items, TODAY)).toBe('')
  })

  it('参数之间的约束：k、k_价、最小回补批量、最小数据池企业数、两组优势度；k 被越过的那几项一起说，并提示可以一起改', async () => {
    const { rows, items } = await loadRows()
    const check = (id: string, value: string, list: ParamItem[] = items): string => checkSingle(rowOf(rows, id), value, form(), list, TODAY)
    expect(check('kPrice', '4')).toBe('k_价不得低于 k（当前 5 家）')
    expect(check('bfBatch', '4')).toBe('最小回补批量不得小于 k（当前 5 家）')
    expect(check('k', '6')).toBe('k 不得高于最小回补批量（当前 5 家）。可以用“一起改”，在一张变更单里把 k 和最小回补批量一起调大')
    expect(check('k', '9')).toBe('k 不得高于 k_价（当前 8 家）、最小回补批量（当前 5 家）。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大')
    expect(check('nMin', '4')).toBe('最小数据池企业数不得低于 k（当前 5 家）')
    expect(check('dom1', '85')).toBe('优势度 1 不得高于优势度 2')
    expect(check('dom2', '45')).toBe('优势度 1 不得高于优势度 2')
    expect(check('pDom1', '85')).toBe('价格优势度 1 不得高于价格优势度 2')
    expect(check('pDom2', '45')).toBe('价格优势度 1 不得高于价格优势度 2')
    expect(check('dom1', '80')).toBe('')
    expect(check('k', '4')).toBe('')

    /* 最小回补批量、k_价都够大的时候，k 还受最小数据池企业数管 */
    const loose = items.map((i) => (i.code === 'disclosure.minBackfillBatch' || i.code === 'price.kPrice' ? { ...i, value: '50', valueLabel: '50 家' } : i))
    expect(check('k', '21', loose)).toBe('k 不得高于最小数据池企业数（当前 20 家）')
    expect(check('k', '20', loose)).toBe('')
  })

  it('约束比的是对方的现行值和在途值里更严的一个；被越过的那一项自己有在途变更时不提示一起改', async () => {
    const { rows, items } = await loadRows()
    const flight = (code: string, afterValue: string, status: 'IN_REVIEW' | 'PENDING_EFFECTIVE' = 'IN_REVIEW'): ParamItem[] =>
      items.map((i) => (i.code === code ? { ...i, inFlight: { changeId: '9', changeNo: 'CHG-X', status, afterValue, afterLabel: `${afterValue} 家`, submittedByMe: false, effectiveAt: '2026-12-21T00:00:00+08:00' } } : i))
    const check = (id: string, value: string, list: ParamItem[]): string => checkSingle(rowOf(rows, id), value, form(), list, TODAY)
    /* 取更严的：比 k 的时候取大的，比 k_价、最小回补批量、最小数据池企业数的时候取小的；一样大写“当前” */
    expect(lim(items, 'disclosure.k', 'max')).toEqual({ v: 5, text: '当前 5 家' })
    expect(lim(flight('disclosure.k', '7'), 'disclosure.k', 'max')).toEqual({ v: 7, text: '在途变更 7 家' })
    expect(lim(flight('disclosure.k', '4'), 'disclosure.k', 'max')).toEqual({ v: 5, text: '当前 5 家' })
    expect(lim(flight('price.kPrice', '6'), 'price.kPrice', 'min')).toEqual({ v: 6, text: '在途变更 6 家' })
    expect(lim(flight('price.kPrice', '10'), 'price.kPrice', 'min')).toEqual({ v: 8, text: '当前 8 家' })
    expect(lim([], 'disclosure.k', 'max')).toBeNull()

    expect(check('kPrice', '6', flight('disclosure.k', '7'))).toBe('k_价不得低于 k（在途变更 7 家）')
    expect(check('bfBatch', '6', flight('disclosure.k', '7', 'PENDING_EFFECTIVE'))).toBe('最小回补批量不得小于 k（在途变更 7 家）')
    expect(check('nMin', '6', flight('disclosure.k', '7'))).toBe('最小数据池企业数不得低于 k（在途变更 7 家）')
    /* 最小回补批量在途要调到 10：k 调到 6 还要满足它现行的 5，照样拦住；它有在途的，一起改也提交不了 */
    expect(check('k', '6', flight('disclosure.minBackfillBatch', '10'))).toBe('k 不得高于最小回补批量（当前 5 家）。最小回补批量有变更在途（待复核或待生效），现在不能一起改')
    expect(check('k', '9', flight('price.kPrice', '10', 'PENDING_EFFECTIVE'))).toBe('k 不得高于 k_价（当前 8 家）、最小回补批量（当前 5 家）。k_价有变更在途（待复核或待生效），现在不能一起改')
    const loose = flight('disclosure.nMin', '10').map((i) => (i.code === 'disclosure.minBackfillBatch' || i.code === 'price.kPrice' ? { ...i, value: '50', valueLabel: '50 家' } : i))
    expect(check('k', '11', loose)).toBe('k 不得高于最小数据池企业数（在途变更 10 家）')
  })

  it('这项参数自己有在途的变更：待复核的等复核完成；待生效的先做生效前撤销，一起改的变更单只能整单撤销；撤销待复核的等撤销复核', async () => {
    const { rows, items } = await loadRows()
    const base = { changeId: '9', changeNo: 'CHG-20261201-01', afterValue: '9', afterLabel: '9 家', submittedByMe: false, effectiveAt: '2026-12-21T00:00:00+08:00' }
    const pair = { pairId: '9', pairNo: 'CHG-20261201-01', lead: false, partner: { changeId: '8', changeNo: 'CHG-20261201-01', objectKey: 'disclosure.k', objectName: '单元格最小贡献企业数', status: 'PENDING_EFFECTIVE' as const, afterLabel: '6 家' } }
    const kPrice = items.find((i) => i.code === 'price.kPrice')!
    const dom1 = items.find((i) => i.code === 'disclosure.dominance1')!
    expect(busyMsg(kPrice)).toBe('')
    expect(busyMsg(null)).toBe('')
    expect(busyNote(kPrice)).toBe('')
    /* 代号短的用代号，别的用带引号的名称 */
    expect(busyMsg({ ...kPrice, inFlight: { ...base, status: 'IN_REVIEW' } })).toBe('k_价 有变更待复核（CHG-20261201-01），复核完成后才能再提交')
    expect(busyMsg({ ...dom1, inFlight: { ...base, status: 'IN_REVIEW' } })).toBe('“优势度 1”有变更待复核（CHG-20261201-01），复核完成后才能再提交')
    const queued = { ...kPrice, inFlight: { ...base, status: 'PENDING_EFFECTIVE' as const } }
    expect(busyMsg(queued)).toBe('k_价 有已复核、待生效的变更（CHG-20261201-01，2026-12-21 生效），不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交')
    expect(busyMsg({ ...kPrice, inFlight: { ...base, status: 'PENDING_EFFECTIVE', pair } })).toBe('k_价 有已复核、待生效的变更（CHG-20261201-01，2026-12-21 生效），不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交；CHG-20261201-01 是一张一起改的变更单，只能整单撤销')
    expect(busyMsg({ ...kPrice, inFlight: { ...base, status: 'CANCEL_REVIEW' } })).toBe('k_价 有已复核、待生效的变更（CHG-20261201-01，2026-12-21 生效），它的撤销申请正在等另一人复核，现在不能再提交新变更。撤销复核通过以后才能重新提交；复核通过前这项变更仍按原定时间生效')
    expect(busyMsg({ ...kPrice, inFlight: { ...base, status: 'CANCEL_REVIEW', pair } })).toBe('k_价 有已复核、待生效的变更（CHG-20261201-01，2026-12-21 生效），它的撤销申请正在等另一人复核，现在不能再提交新变更。撤销复核通过以后才能重新提交；复核通过前这项变更仍按原定时间生效；CHG-20261201-01 是一张一起改的变更单，整单撤销')
    expect(busyNote({ ...kPrice, inFlight: { ...base, status: 'IN_REVIEW' } })).toBe('有变更待复核，不能放进')
    expect(busyNote(queued)).toBe('有变更待生效，先撤销才能放进')
    expect(busyNote({ ...kPrice, inFlight: { ...base, status: 'CANCEL_REVIEW' } })).toBe('有变更待生效，撤销申请在等另一人复核，不能放进')
    /* 这几句话的写法照原型页面脚本（busyMsg、busyNote） */
    for (const piece of ['有变更待复核（', '有已复核、待生效的变更（', '它的撤销申请正在等另一人复核，现在不能再提交新变更。撤销复核通过以后才能重新提交；复核通过前这项变更仍按原定时间生效', ' 是一张一起改的变更单，整单撤销', '不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交', ' 是一张一起改的变更单，只能整单撤销', '有变更待复核，不能放进', '有变更待生效，撤销申请在等另一人复核，不能放进', '有变更待生效，先撤销才能放进']) expect(page, piece).toContain(piece)
    /* 提交前再拦一次 */
    expect(checkSingle({ ...rowOf(rows, 'kPrice'), item: queued }, '9', form(), items, TODAY)).toBe(busyMsg(queued))
  })

  it('提前公告：放宽类必须提前不少于 7 天、不能关闭；既不算收紧也不算放宽的按放宽类（OQ-465）；收紧类可以关闭，关闭必须填原因', async () => {
    const { rows, items } = await loadRows()
    const row = rowOf(rows, 'kPrice')
    const loosen = '放宽类变更必须提前不少于 7 天公告全部下游企业'
    expect(checkSingle(row, '7', form({ notice: false, noNoticeReason: '来不及' }), items, TODAY)).toBe(loosen)
    expect(checkSingle(row, '7', form({ days: 6 }), items, TODAY)).toBe(loosen)
    expect(checkSingle(row, '7', form({ days: 7 }), items, TODAY)).toBe('')
    /* 天数清空了按 7 天 */
    expect(checkSingle(row, '7', form({ days: undefined }), items, TODAY)).toBe('')
    const adjust = '既不算收紧也不算放宽的变更，提前公告按放宽类：必须提前不少于 7 天公告全部下游企业，不能关闭'
    for (const piece of [loosen, adjust, '关闭提前公告须填写原因']) expect(page, piece).toContain(`warn('${piece}')`)
    expect(checkSingle(rowOf(rows, 'bands'), '5,10,20', form({ notice: false, noNoticeReason: '只是展示' }), items, TODAY)).toBe(adjust)
    expect(checkSingle(rowOf(rows, 'bands'), '5,10,20', form({ days: 3 }), items, TODAY)).toBe(adjust)
    expect(checkSingle(row, '9', form({ notice: false, eff: '2026-12-02' }), items, TODAY)).toBe('关闭提前公告须填写原因')
    expect(checkSingle(row, '9', form({ notice: false, noNoticeReason: '   ', eff: '2026-12-02' }), items, TODAY)).toBe('关闭提前公告须填写原因')
    expect(checkSingle(row, '9', form({ notice: false, noNoticeReason: '监管要求', eff: '2026-12-02' }), items, TODAY)).toBe('')
    expect(checkSingle(row, '9', form({ days: 1, eff: '2026-12-03' }), items, TODAY)).toBe('')
  })

  it('生效日期：最早可选今天加提前天数再加 1 天，关掉提前公告的提前天数按 0 算；复核后即生效的不看日期；提示照原型', async () => {
    const { rows, items } = await loadRows()
    const row = rowOf(rows, 'kPrice')
    expect(earliestDate({ notice: true, days: 7 }, TODAY)).toBe('2026-12-09')
    expect(earliestDate({ notice: false, days: 7 }, TODAY)).toBe('2026-12-02')
    expect(checkSingle(row, '9', form({ eff: '2026-12-08' }), items, TODAY)).toBe('生效日期最早可选 2026-12-09（今天加提前公告的 7 天再加 1 天）；默认是 2026-12-11')
    expect(checkSingle(row, '9', form({ eff: '2026-12-09' }), items, TODAY)).toBe('')
    const off = { notice: false, noNoticeReason: '监管要求' }
    expect(checkSingle(row, '9', form({ ...off, eff: TODAY }), items, TODAY)).toBe('生效日期最早可选 2026-12-02（今天加 1 天）')
    expect(checkSingle(row, '9', form({ ...off, eff: '2026-12-02' }), items, TODAY)).toBe('')
    expect(checkSingle(row, '9', form({ ...off, effMode: 'now', eff: '2020-01-01' }), items, TODAY)).toBe('')
    expect(earliestDate({ notice: true, days: undefined }, TODAY)).toBe('2026-12-09')
    expect(checkSingle(row, '9', form({ days: 20, eff: '2026-12-21' }), items, TODAY)).toBe('生效日期最早可选 2026-12-22（今天加提前公告的 20 天再加 1 天）；默认是 2026-12-24')
    /* 开着提前公告就按指定日期算，哪怕选的是另一项 */
    expect(checkSingle(row, '9', form({ effMode: 'now', eff: TODAY }), items, TODAY)).toBe('生效日期最早可选 2026-12-09（今天加提前公告的 7 天再加 1 天）；默认是 2026-12-11')
  })

  it('默认的生效日期是今天加提前天数再加 3 天；改了提前天数或公告开关，没手选过的日期跟着默认值变，手选过但不够早的改回默认值（OQ-325，照原型）', () => {
    expect(newCommonForm(TODAY)).toMatchObject({ notice: true, days: 7, effMode: 'date', eff: '2026-12-11', effPicked: false })
    expect(defaultDate({ notice: true, days: 7 }, TODAY)).toBe('2026-12-11')
    expect(defaultDate({ notice: true, days: 20 }, TODAY)).toBe('2026-12-24')
    expect(defaultDate({ notice: true, days: undefined }, TODAY)).toBe('2026-12-11')
    /* 关掉提前公告：提前天数按 0 算，默认今天加 3 天、最早今天加 1 天 */
    expect(defaultDate({ notice: false, days: 7 }, TODAY)).toBe('2026-12-04')
    expect(earliestDate({ notice: false, days: 30 }, TODAY)).toBe('2026-12-02')

    /* 没手选过：跟着默认值变 */
    const f = form()
    f.days = 20
    syncEff(f, TODAY)
    expect([f.eff, f.effPicked]).toEqual(['2026-12-24', false])
    f.notice = false
    syncEff(f, TODAY)
    expect([f.eff, f.effPicked]).toEqual(['2026-12-04', false])
    f.notice = true
    f.days = 7
    syncEff(f, TODAY)
    expect(f.eff).toBe('2026-12-11')

    /* 手选过、还够早的：不动（正好是最早可选的那一天也不动） */
    const picked = form({ eff: '2026-12-20', effPicked: true })
    picked.days = 10
    syncEff(picked, TODAY)
    expect([picked.eff, picked.effPicked]).toEqual(['2026-12-20', true])
    picked.days = 18
    syncEff(picked, TODAY)
    expect(earliestDate(picked, TODAY)).toBe('2026-12-20')
    expect([picked.eff, picked.effPicked]).toEqual(['2026-12-20', true])
    /* 手选过、不够早了：改回默认值，算成没手选过 */
    picked.days = 19
    syncEff(picked, TODAY)
    expect([picked.eff, picked.effPicked]).toEqual(['2026-12-23', false])

    /* 选的是“复核通过后的下一发布批次”：日期不动 */
    const now = form({ notice: false, noNoticeReason: '监管要求', effMode: 'now', eff: '2026-12-11' })
    syncEff(now, TODAY)
    expect(now.eff).toBe('2026-12-11')
  })

  it('生效日期下面的说明和原型的写法一字不差', () => {
    /* 原型的 effHint 是两句拼出来的：把原型脚本里这个函数取出来，换上同样的日期执行 */
    const body = /effHint\(\) \{\n([\s\S]*?)\n {6}\},/.exec(page)?.[1]
    expect(body, '原型里找不到 effHint').toBeTruthy()
    const proto = (notice: boolean, days: number | undefined): string => {
      const lead = notice ? days || 7 : 0
      const self = { form: { notice, days }, effLead: lead, effMin: addDays(TODAY, lead + 1), effDef: addDays(TODAY, lead + 3) }
      return (new Function(body!) as (this: typeof self) => string).call(self)
    }
    for (const [notice, days] of [[true, 7], [true, 30], [true, undefined], [false, 7]] as const) {
      expect(effHint({ notice, days }, TODAY), `${notice} ${days}`).toBe(proto(notice, days))
    }
    expect(effHint({ notice: true, days: 7 }, TODAY)).toBe('默认 2026-12-11（今天加提前公告的 7 天再加 3 天），最早可选 2026-12-09（再加 1 天）。多出来的几天留给复核：复核通过的时刻已经过了公告发出时间（生效日 0 点减提前天数）的，不能通过。改了提前天数以后日期不够的，改回默认值。')
    expect(effHint({ notice: false, days: 7 }, TODAY)).toBe('默认 2026-12-04（今天加 3 天），最早可选 2026-12-02（今天加 1 天）；不提前公告的，提前天数按 0 算。')
  })

  it('一起改：默认放进现在就卡住 k 的那一项；变更单上的项 k 在前', async () => {
    const items = await loadItems()
    expect(newPairInput(items)).toEqual({ k: 5, p: 8, b: 5, incP: false, incB: true })
    expect(pairCodes({ incP: false, incB: true })).toEqual(['disclosure.k', 'disclosure.minBackfillBatch'])
    expect(pairCodes({ incP: true, incB: true })).toEqual(['disclosure.k', 'price.kPrice', 'disclosure.minBackfillBatch'])
    expect(pairCodes({ incP: true, incB: false })).toEqual(['disclosure.k', 'price.kPrice'])
    /* k_价也不比 k 大的时候两项都默认放进；有在途变更的那一项不放进 */
    const tight = items.map((i) => (i.code === 'price.kPrice' ? { ...i, value: '5', valueLabel: '5 家' } : i))
    expect(newPairInput(tight)).toMatchObject({ incP: true, incB: true })
    const busy = tight.map((i) => (i.code === 'disclosure.minBackfillBatch' ? { ...i, inFlight: { changeId: '9', changeNo: 'CHG-X', status: 'IN_REVIEW' as const, afterValue: '9', afterLabel: '9 家', submittedByMe: false } } : i))
    expect(newPairInput(busy)).toMatchObject({ incP: true, incB: false })
  })

  it('一起改：至少放进一项，放进的每一项都要调大；提交后的组合要满足全部既有约束，没放进的按现行值和在途值里更严的比', async () => {
    const items = await loadItems()
    const input = (over: Partial<PairInput>): PairInput => ({ k: 6, p: 8, b: 6, incP: false, incB: true, ...over })
    const check = (over: Partial<PairInput>, list: ParamItem[] = items): { inc: string[]; rule: string[] } => checkPairItems(input(over), list)
    expect(check({})).toEqual({ inc: [], rule: [] })
    expect(check({ incB: false }).inc).toEqual(['变更单里除了 k，还要放进 k_价、最小回补批量中的至少一项。只改 k 的，请在参数表里单项修改'])
    expect(check({ k: 5 }).inc).toEqual(['k 的新值必须比现行值（5 家）大'])
    expect(check({ b: 5 }).inc).toEqual(['最小回补批量的新值必须比现行值（5 家）大；不调大最小回补批量的，不要把它放进变更单'])
    expect(check({ incP: true, p: 8 }).inc).toEqual(['k_价的新值必须比现行值（8 家）大；不调大 k_价的，不要把它放进变更单'])
    expect(check({ k: 5, b: 5, incP: true, p: 8 }).inc).toHaveLength(3)

    expect(check({ k: 7, b: 6 }).rule).toEqual(['最小回补批量不得小于 k：最小回补批量（新值 6 家）小于新的 k（7 家）'])
    expect(check({ k: 6, incB: false, incP: true, p: 9 }).rule).toEqual(['最小回补批量不得小于 k：最小回补批量（当前 5 家）小于新的 k（6 家）。可以把最小回补批量也放进这张变更单一起调大'])
    expect(check({ k: 9, b: 9 }).rule).toEqual(['k 不得高于 k_价：新的 k（9 家）高于 k_价（当前 8 家）。可以把 k_价也放进这张变更单一起调大'])
    expect(check({ k: 10, b: 10, incP: true, p: 9 }).rule).toEqual(['k 不得高于 k_价：新的 k（10 家）高于 k_价（新值 9 家）'])
    expect(check({ k: 9, b: 9, incP: true, p: 9 })).toEqual({ inc: [], rule: [] })
    expect(check({ k: 21, b: 21, incP: true, p: 21 }).rule).toEqual(['k 不得高于最小数据池企业数（当前 20 家）'])
    /* 没放进的 k_价有一条在途的变更要调到 7：比的是 7 */
    const flight = items.map((i) => (i.code === 'price.kPrice' ? { ...i, inFlight: { changeId: '9', changeNo: 'CHG-X', status: 'IN_REVIEW' as const, afterValue: '7', afterLabel: '7 家', submittedByMe: false } } : i))
    expect(check({ k: 8, b: 8 }, flight).rule).toEqual(['k 不得高于 k_价：新的 k（8 家）高于 k_价（在途变更 7 家）。可以把 k_价也放进这张变更单一起调大'])
    expect(checkPairItems(input({}), [])).toEqual({ inc: [WAITING.noParam], rule: [] })
  })

  it('一起改提交前的校验先后：放进的项、约束、在途的变更、原因、关闭公告的原因、生效日期', async () => {
    const items = await loadItems()
    const input = (over: Partial<PairInput> = {}): PairInput => ({ k: 6, p: 8, b: 6, incP: false, incB: true, ...over })
    expect(checkPair(input({ k: 5, b: 4 }), form({ reason: '' }), items, TODAY)).toBe('k 的新值必须比现行值（5 家）大')
    expect(checkPair(input({ k: 7 }), form({ reason: '' }), items, TODAY)).toBe('最小回补批量不得小于 k：最小回补批量（新值 6 家）小于新的 k（7 家）')
    const queued = items.map((i) => (i.code === 'disclosure.minBackfillBatch' ? { ...i, inFlight: { changeId: '9', changeNo: 'CHG-X', status: 'PENDING_EFFECTIVE' as const, afterValue: '9', afterLabel: '9 家', submittedByMe: false, effectiveAt: '2026-12-21T00:00:00+08:00' } } : i))
    expect(checkPair(input({ b: 10 }), form({ reason: '' }), queued, TODAY)).toBe(busyMsg(queued.find((i) => i.code === 'disclosure.minBackfillBatch')))
    expect(checkPair(input(), form({ reason: '' }), items, TODAY)).toBe('请填写变更原因')
    expect(checkPair(input(), form({ notice: false }), items, TODAY)).toBe('关闭提前公告须填写原因')
    expect(checkPair(input(), form({ eff: TODAY }), items, TODAY)).toBe('生效日期最早可选 2026-12-09（今天加提前公告的 7 天再加 1 天）；默认是 2026-12-11')
    expect(checkPair(input(), form({ notice: false, noNoticeReason: '监管要求', effMode: 'now' }), items, TODAY)).toBe('')
    expect(checkPair(input({ b: 8 }), form(), items, TODAY)).toBe('')
    expect(checkPair(input({ k: 9, b: 9, incP: true, p: 10 }), form(), items, TODAY)).toBe('')
  })

  it('表单的默认值：提前 7 天公告，生效日期是今天加公告天数再加留给复核的 3 天', () => {
    expect([DEFAULT_NOTICE_DAYS, REVIEW_DAYS, LOOSEN_MIN_DAYS]).toEqual([7, 3, 7])
    expect(newCommonForm(TODAY)).toEqual({ reason: '', notice: true, noNoticeReason: '', days: 7, effMode: 'date', eff: '2026-12-11', effPicked: false })
  })

  it('公告和生效时间写成接口要的几项：开着公告带天数（没填按 7 天）；关闭公告带 announceOff 和原因，不带天数', () => {
    expect(effectiveOf(form({ eff: '2026-12-11' }))).toEqual({ effectiveMode: 'AT_TIME', effectiveAt: '2026-12-11T00:00:00+08:00', announceDays: 7 })
    expect(effectiveOf(form({ days: undefined, eff: '2026-12-11' }))).toEqual({ effectiveMode: 'AT_TIME', effectiveAt: '2026-12-11T00:00:00+08:00', announceDays: 7 })
    expect(effectiveOf(form({ days: 1, eff: '2026-12-11', noNoticeReason: '开着公告时不带' }))).toEqual({ effectiveMode: 'AT_TIME', effectiveAt: '2026-12-11T00:00:00+08:00', announceDays: 1 })
    expect(effectiveOf(form({ notice: false, noNoticeReason: ' 监管要求 ', eff: '2026-12-03' }))).toEqual({ effectiveMode: 'AT_TIME', effectiveAt: '2026-12-03T00:00:00+08:00', announceOff: true, announceOffReason: '监管要求' })
    expect(effectiveOf(form({ notice: false, noNoticeReason: '紧急收紧', effMode: 'now' }))).toEqual({ effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '紧急收紧' })
    expect(effectiveOf(form({ notice: true, days: 10, effMode: 'now', eff: '2026-12-20' }))).toEqual({ effectiveMode: 'AT_TIME', effectiveAt: '2026-12-20T00:00:00+08:00', announceDays: 10 })
    expect(noticeOfForm(form({ reason: '', days: undefined }))).toEqual({ reason: '（未填写）', effMode: 'date', eff: '2026-12-11', notice: true, days: 7 })
  })
})

describe('防反推参数：变更一张变更单一行', () => {
  it('单项的变更一条一行，名称用页面上的参数名', async () => {
    const rows = foldChanges(await loadChanges())
    expect(rows).toHaveLength(PROTO_PENDING.length + PROTO_HISTORY.filter((h) => h.from).length)
    const first = rows.find((r) => r.change.status === 'IN_REVIEW')!
    const p = PROTO_PENDING[0]
    expect(first).toMatchObject({ pair: false, name: p.name, from: p.from, to: p.to, dir: p.dir, items: [{ name: p.name, from: p.from, to: p.to }] })
    expect(first.key).toBe(first.change.changeId)
    expect(first.no).toBe(first.change.changeNo)
  })

  it('一起改的几条折成一行：一个申请编号、各项的前后值（k 在前，其余 k_价、最小回补批量），不管接口先给哪一条', async () => {
    await data('submitParamPairChange', { body: { kValue: '6', minBackfillBatchValue: '8', reason: '一起调大', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 } })
    const changes = (await loadChanges()).filter((c) => c.pair)
    expect(changes).toHaveLength(2)
    for (const list of [changes, [...changes].reverse()]) {
      const rows = foldChanges(list)
      expect(rows).toHaveLength(1)
      const lead = changes.find((c) => c.pair!.lead)!
      expect(rows[0]).toMatchObject({
        key: lead.pair!.pairId,
        no: lead.changeNo,
        pair: true,
        name: '一起改：k、最小回补批量',
        from: 'k 5 家；最小回补批量 5 家',
        to: 'k 6 家；最小回补批量 8 家',
        dir: '收紧',
        items: [
          { name: '单元格最小贡献企业数（k）', from: '5 家', to: '6 家' },
          { name: '最小回补批量', from: '5 家', to: '8 家' },
        ],
        notice: true,
        noticeDate: mockDayAfter(7).slice(0, 10),
        noticeSent: false,
      })
      expect(rows[0].change.changeId).toBe(lead.pair!.pairId)
    }
    /* 只取到其中一条（另一条在下一页）也能写全 */
    expect(foldChanges([changes.find((c) => !c.pair!.lead)!])[0]).toMatchObject({ from: 'k 5 家；最小回补批量 5 家', to: 'k 6 家；最小回补批量 8 家' })
  })

  it('三项一起改折成一行：三条共用一个申请编号，从哪一条折都是同一行', async () => {
    await data('submitParamPairChange', { body: { kValue: '9', kPriceValue: '10', minBackfillBatchValue: '9', reason: '一起调大', effectiveMode: 'ON_APPROVAL', announceOff: true, announceOffReason: '监管要求' } })
    const changes = (await loadChanges()).filter((c) => c.pair)
    expect(changes).toHaveLength(3)
    expect(new Set(changes.map((c) => c.changeNo)).size).toBe(1)
    const expected = {
      no: changes[0].changeNo,
      pair: true,
      name: '一起改：k、k_价、最小回补批量',
      from: 'k 5 家；k_价 8 家；最小回补批量 5 家',
      to: 'k 9 家；k_价 10 家；最小回补批量 9 家',
      items: [
        { name: '单元格最小贡献企业数（k）', from: '5 家', to: '9 家' },
        { name: '价格单元格最小有价企业数（k_价）', from: '8 家', to: '10 家' },
        { name: '最小回补批量', from: '5 家', to: '9 家' },
      ],
      notice: false,
      noticeDate: NO_DATA,
      noticeSent: false,
    }
    expect(foldChanges(changes)).toHaveLength(1)
    expect(foldChanges(changes)[0]).toMatchObject(expected)
    for (const c of changes) expect(foldChanges([c])[0]).toMatchObject(expected)
    /* 老的两条的变更单接口只给 partner、不给 partners，照样折得出来 */
    const two = changes.filter((c) => c.objectKey !== 'price.kPrice').map((c) => ({ ...c, pair: { ...c.pair!, partners: undefined, partner: c.pair!.partners!.find((p) => p.objectKey !== 'price.kPrice')! } }))
    expect(foldChanges(two)[0]).toMatchObject({ name: '一起改：k、最小回补批量', from: 'k 5 家；最小回补批量 5 家' })
  })

  it('公告排在哪天、发没发出用接口给的值，不按日期自己算；接口没给发出日时按生效日减提前天数', async () => {
    const [c] = (await loadChanges()).filter((x) => x.status === 'IN_REVIEW')
    expect(foldChanges([c])[0]).toMatchObject({ notice: true, noticeDate: mockDayAfter(SEED_NOTICE_AFTER).slice(0, 10), noticeSent: false })
    /* 发出日早就过了，接口说还没发出：照接口的 */
    expect(foldChanges([{ ...c, announcePlannedAt: '2020-01-01T00:00:00+08:00', announced: false }])[0]).toMatchObject({ noticeDate: '2020-01-01', noticeSent: false })
    expect(foldChanges([{ ...c, announcePlannedAt: '2099-01-01T00:00:00+08:00', announced: true }])[0]).toMatchObject({ noticeDate: '2099-01-01', noticeSent: true })
    expect(foldChanges([{ ...c, announcePlannedAt: undefined, effectiveAt: '2026-12-21T00:00:00+08:00', announceDays: 7 }])[0].noticeDate).toBe('2026-12-14')
    expect(foldChanges([{ ...c, announceOff: true, announceDays: 0, announced: true }])[0]).toMatchObject({ notice: false, noticeDate: NO_DATA, noticeSent: false })
  })

  it('这一页管的变更：本页列出的平台参数和分品类披露粒度；别的页面的参数不列', async () => {
    const [c] = await loadChanges()
    expect(isPageChange(c)).toBe(true)
    expect(isPageChange({ ...c, objectKey: 'price.reviewCycleMonths' })).toBe(false)
    expect(isPageChange({ ...c, objectKey: 'compliance.minDays' })).toBe(false)
    expect(isPageChange({ ...c, paramType: 'DISCLOSURE_GRANULARITY', objectKey: 'C03' })).toBe(true)
    expect(isPageChange({ ...c, paramType: 'NOTIFY_TEMPLATE', objectKey: 'disclosure.k' })).toBe(false)
    expect(foldChanges([{ ...c, paramType: 'DISCLOSURE_GRANULARITY', objectKey: 'C03', objectName: '焊管' }])[0].name).toBe('分品类披露粒度：焊管')
  })

  it('状态的写法：撤销待复核仍写“已复核，待生效”，下面另有一行“撤销待复核”；生效前撤销撤掉的另有一行“生效前撤销”', () => {
    expect(statusTag('EFFECTIVE')).toEqual({ text: '已生效', type: 'success' })
    expect(statusTag('REJECTED')).toEqual({ text: '已驳回', type: 'danger' })
    expect(statusTag('WITHDRAWN')).toEqual({ text: '已撤回', type: 'info' })
    expect(statusTag('SUPERSEDED')).toEqual({ text: '已被取代', type: 'info' })
    expect(statusTag('PENDING_EFFECTIVE')).toEqual({ text: '已复核，待生效', type: 'warning' })
    expect(statusTag('CANCEL_REVIEW')).toEqual({ text: '已复核，待生效', type: 'warning' })
    expect(statusTag('IN_REVIEW')).toEqual({ text: '待复核', type: 'warning' })
    expect(statusNote({ status: 'CANCEL_REVIEW', cancelStatus: 'APPLIED' })).toEqual({ text: '撤销待复核', tone: 'danger' })
    expect(statusNote({ status: 'WITHDRAWN', cancelStatus: 'APPROVED' })).toEqual({ text: '生效前撤销', tone: 'muted' })
    /* 撤销申请没等到复核就到了生效时间的：变更照常生效，下面写一行“撤销申请已自动关闭” */
    expect(statusNote({ status: 'EFFECTIVE', cancelStatus: 'CLOSED' })).toEqual({ text: '撤销申请已自动关闭', tone: 'muted' })
    /* 提交人在复核以前自己撤回的、撤销申请被驳回的、没有申请过撤销的都没有这一行 */
    expect(statusNote({ status: 'WITHDRAWN' })).toBeNull()
    expect(statusNote({ status: 'PENDING_EFFECTIVE', cancelStatus: 'REJECTED' })).toBeNull()
    expect(statusNote({ status: 'EFFECTIVE' })).toBeNull()
    for (const piece of ['<div v-if="row.revoked" class="small muted">生效前撤销</div>', '<div v-else-if="row.revoke" class="small" style="color:#e5484d">撤销待复核</div>', '<div v-else-if="row.revokeClosed" class="small muted">撤销申请已自动关闭</div>']) expect(page, piece).toContain(piece)
  })

  it('变更历史里原因下面的几行和“公告”一格：驳回意见、不提前公告的原因、生效前撤销（公告发没发出）、撤销申请自动关闭', async () => {
    const all = await loadChanges()
    const rejected = all.find((c) => c.status === 'REJECTED')!
    expect(historyNotes(rejected)).toEqual([{ kind: 'reject', text: `驳回意见：${PROTO_HISTORY.find((h) => h.status === '已驳回')!.rejectReason}` }])
    expect(historyNotice(rejected)).toEqual({ text: NO_DATA, muted: true })
    const effective = all.find((c) => c.status === 'EFFECTIVE')!
    expect(historyNotes(effective)).toEqual([])
    expect(historyNotice(effective)).toEqual({ text: '提前 7 天', muted: false })

    const revoked: ParamChange = { ...effective, status: 'WITHDRAWN', cancelStatus: 'APPROVED', cancelReason: '法务意见有调整', cancelApplicantName: SUPER, cancelReviewerName: AUDITOR, cancelReviewedAt: '2026-12-02T10:20:00+08:00', announced: false }
    expect(historyNotes(revoked)).toEqual([{ kind: 'revoked', text: '生效前撤销：法务意见有调整（周明轩 申请，吴靖 复核，2026-12-02 10:20）。没发过公告，不通知下游' }])
    expect(historyNotice(revoked)).toEqual({ text: '未发出', muted: true })
    expect(historyNotes({ ...revoked, announced: true })[0].text).toBe('生效前撤销：法务意见有调整（周明轩 申请，吴靖 复核，2026-12-02 10:20）。已发过公告，已通知全部下游原公告作废')
    expect(historyNotice({ ...revoked, announced: true })).toEqual({ text: '提前 7 天', muted: false })

    const off: ParamChange = { ...effective, announceOff: true, announceOffReason: '监管要求', announceDays: 0 }
    expect(historyNotes(off)).toEqual([{ kind: 'no-notice', text: '不提前公告的原因：监管要求' }])
    expect(historyNotice(off)).toEqual({ text: NO_DATA, muted: true })
    /* 提交人在复核以前自己撤回的：没有复核人，公告一格是“—” */
    expect(historyNotice({ ...effective, status: 'WITHDRAWN', reviewerName: undefined })).toEqual({ text: NO_DATA, muted: true })
    expect(historyNotes({ ...effective, status: 'WITHDRAWN', withdrawReason: '老流程里撤掉的' })).toEqual([{ kind: 'withdraw-reason', text: '撤销原因：老流程里撤掉的' }])

    const closed: ParamChange = { ...effective, cancelStatus: 'CLOSED', cancelApplicantName: SUPER, cancelAppliedAt: '2026-12-02T09:00:00+08:00', cancelReason: '想再看看' }
    expect(historyNotes(closed)).toEqual([{ kind: 'closed', text: '生效前撤销申请：想再看看（周明轩 申请，2026-12-02 09:00）。到生效时间还没有复核，变更照常生效，这张撤销申请自动关闭并记入审计，没有通知下游。' }])
    expect(page).toContain('生效前撤销申请：{{ row.revokeClosed.reason }}（{{ row.revokeClosed.by }} 申请，{{ row.revokeClosed.t }}）。到生效时间还没有复核，变更照常生效，这张撤销申请自动关闭并记入审计，没有通知下游。')
    /* 原型示例里的那一条（CHG-20260922-01，替换比例上限）：mock 照样返回，页面上写出来和原型一样 */
    const sample = all.find((c) => c.changeNo === 'CHG-20260922-01')!
    const proto = PROTO_HISTORY.find((h) => h.id === 'CHG-20260922-01')!.revokeClosed!
    expect(sample).toMatchObject({ status: 'EFFECTIVE', cancelStatus: 'CLOSED', cancelApplicantName: proto.by, cancelReason: proto.reason })
    expect(historyNotes(sample)).toEqual([{ kind: 'closed', text: `生效前撤销申请：${proto.reason}（${proto.by} 申请，${proto.t}）。到生效时间还没有复核，变更照常生效，这张撤销申请自动关闭并记入审计，没有通知下游。` }])
    expect(statusNote(sample)).toEqual({ text: '撤销申请已自动关闭', tone: 'muted' })
    expect(historyNotice(sample)).toEqual({ text: '提前 7 天', muted: false })
  })

  it('待生效的变更上一次撤销申请被驳回了的写一句；复核时过了公告发出时刻的要先拦住', async () => {
    const [c] = await loadChanges()
    const queued: ParamChange = { ...c, status: 'PENDING_EFFECTIVE', cancelStatus: 'REJECTED', cancelApplicantName: SUPER, cancelReviewerName: AUDITOR, cancelReviewComment: '按原定时间生效' }
    expect(rejectedCancelNote(queued)).toBe('周明轩 的撤销申请被 吴靖 驳回：按原定时间生效')
    expect(rejectedCancelNote({ ...queued, cancelStatus: undefined })).toBe('')
    expect(rejectedCancelNote({ ...queued, status: 'CANCEL_REVIEW', cancelStatus: 'APPLIED' })).toBe('')
    expect(rejectedCancelNote({ ...queued, status: 'EFFECTIVE' })).toBe('')

    const [row] = foldChanges([{ ...c, announcePlannedAt: '2026-12-05T00:00:00+08:00' }])
    expect(pastNoticeDate(row, new Date('2026-12-04T23:59:59+08:00'))).toBe(false)
    expect(pastNoticeDate(row, new Date('2026-12-05T00:00:00+08:00'))).toBe(false)
    expect(pastNoticeDate(row, new Date('2026-12-05T00:00:01+08:00'))).toBe(true)
    /* 关闭了提前公告的、复核通过后即生效的不受这一条限制 */
    expect(pastNoticeDate({ ...row, notice: false }, new Date('2027-01-01T00:00:00+08:00'))).toBe(false)
    expect(pastNoticeDate({ ...row, change: { ...row.change, effectiveMode: 'ON_APPROVAL' } }, new Date('2027-01-01T00:00:00+08:00'))).toBe(false)
  })
})

describe('防反推参数：公告预览和时间', () => {
  it('公告的内容取自变更；已经提交了的变更发出日用接口给的，还在填的按生效日往前数公告天数，复核后即生效的是今天', async () => {
    const [row] = foldChanges((await loadChanges()).filter((c) => c.status === 'IN_REVIEW'))
    const p = PROTO_PENDING[0]
    const n = noticeOfRow(row)
    /* 这条示例变更的日子换成了离今天同样远的（见 mock 开头的说明） */
    const eff = mockDayAfter(7 + SEED_NOTICE_AFTER).slice(0, 10)
    const send = mockDayAfter(SEED_NOTICE_AFTER).slice(0, 10)
    expect(n).toEqual({ items: [expect.objectContaining({ name: p.name, from: p.from, to: p.to })], dir: p.dir, reason: p.reason, effMode: 'date', eff, notice: true, days: p.days, sendDate: send })
    expect(noticeDate(n, TODAY)).toBe(send)
    expect(noticeDate({ effMode: 'date', eff: '2026-12-20', days: 7 }, TODAY)).toBe('2026-12-13')
    expect(noticeDate({ effMode: 'now', eff: '2026-12-20', days: 0 }, TODAY)).toBe(TODAY)
    const off = foldChanges([{ ...row.change, effectiveMode: 'ON_APPROVAL', effectiveAt: undefined, announceDays: 0, announceOff: true, announcePlannedAt: undefined }])[0]
    expect(noticeOfRow(off)).toMatchObject({ effMode: 'now', notice: false, days: 0, sendDate: undefined })
  })

  it('时间一律按北京时间写；日期加减跨月跨年', () => {
    expect(timeText('2026-11-23T16:30:00Z')).toBe('2026-11-24 00:30')
    expect(dateText('2026-11-23T16:30:00Z')).toBe('2026-11-24')
    expect(timeText(undefined)).toBe(NO_DATA)
    expect(dateText(undefined)).toBe(NO_DATA)
    expect(timeText('不是时间')).toBe('不是时间')
    expect(today(new Date('2026-12-01T16:30:00Z'))).toBe('2026-12-02')
    expect(today(new Date('2026-12-01T15:59:00Z'))).toBe('2026-12-01')
    expect(addDays('2026-12-28', 7)).toBe('2027-01-04')
    expect(addDays('2026-03-01', -1)).toBe('2026-02-28')
    expect(startOfDay('2026-12-11')).toBe('2026-12-11T00:00:00+08:00')
  })
})
