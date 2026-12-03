/* PG-O11 防反推参数：页面上的文字（views/admin/privacy-params/text.ts）和不碰界面的那部分（model.ts）。
 * 文字每次都读原型的那一页逐项比对：原型改了，这里失败，回去照着改 text.ts。
 * 参数、变更的示例数据取自前端的 mock（它的数据就是原型页面上的那些，tests/mock/params.test.ts 保证这一点）。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type { DisclosureGranularityList, ParamChange, ParamChangePage, ParamItem, ParamList } from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import { PROTO_HISTORY, PROTO_PARAMS, PROTO_PENDING, mockDayAfter, resetParamMocks } from '@/mock/handlers/params'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'
import {
  DEFAULT_NOTICE_DAYS,
  LOOSEN_MIN_DAYS,
  REVIEW_DAYS,
  buildRows,
  checkPair,
  checkSingle,
  defaultLabel,
  dirOf,
  earliestDate,
  effectiveOf,
  foldChanges,
  isPageChange,
  newCommonForm,
  noticeDate,
  noticeOfRow,
  statusTag,
  withUnit,
  type CommonForm,
  type ParamRow,
} from '@/views/admin/privacy-params/model'
import { GROUPS, NO_DATA, PAIR_NAME, PARAM_COPY, TEST_CASES, WAITING, WHOLE_DEFAULT, addDays, dateText, startOfDay, timeText, today } from '@/views/admin/privacy-params/text'
import { readProto } from '../helpers/prototype'

const page = readProto('admin/privacy-params.html')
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

beforeEach(() => {
  resetParamMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
})

describe('防反推参数：页面上的文字和原型一字不差', () => {
  it('23 项参数的顺序、名称、副标题、步长、方向、说明', () => {
    expect(PARAM_COPY).toHaveLength(PROTO_PARAMS.length)
    PARAM_COPY.forEach((copy, i) => {
      const p = PROTO_PARAMS[i]
      expect({ id: copy.id, g: copy.g, name: copy.name, sub: copy.sub, step: copy.step, loose: copy.loose, legal: copy.legal, desc: copy.desc }, p.id).toEqual({ id: p.id, g: p.g, name: p.name, sub: p.code, step: p.step, loose: p.loose, legal: p.legal, desc: p.desc })
    })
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

  it('反推测试用例集的 23 类：类别、典型用例、期望结果、版本标记', () => {
    const literal = /const TESTS = (\[[\s\S]*?\n {2}\])\.map\(/.exec(page)![1]
    const tests = (new Function(`return (${literal})`)() as (string | number)[][]).map((a) => ({ cat: a[0], ex: a[1], exp: a[2], tag: a[5] || (a[4] ? 'V0.2' : undefined) }))
    expect(tests).toHaveLength(23)
    expect(TEST_CASES.map((t) => ({ cat: t.cat, ex: t.ex, exp: t.exp, tag: t.tag }))).toEqual(tests)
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
    expect(pending).toMatchObject({ pending: true, canEdit: false, editTip: WAITING.inFlight, nextText: '' })
    expect(rows.filter((r) => r.pending).map((r) => r.id)).toEqual([pid])
    expect(rows.filter((r) => !r.canEdit).map((r) => r.id)).toEqual(['spec', 'whole', pid])
    expect(rowOf(rows, 'k')).toMatchObject({ canEdit: true, editTip: '' })
  })

  it('已复核、待生效的写“某日起改为某值”；只读角色的不能改', async () => {
    const items = await loadItems()
    const k = items.find((i) => i.code === 'disclosure.k')!
    k.inFlight = { changeId: '1', changeNo: 'PC-1', status: 'PENDING_EFFECTIVE', afterValue: '6', afterLabel: '6 家', submittedByMe: false, effectiveAt: '2026-12-21T00:00:00+08:00' }
    items.find((i) => i.code === 'disclosure.nMin')!.canSubmit = false
    const rows = buildRows(items, null, [])
    expect(rowOf(rows, 'k')).toMatchObject({ nextText: '2026-12-21 起改为 6 家', pending: false, canEdit: false, editTip: WAITING.inFlight })
    expect(rowOf(rows, 'nMin')).toMatchObject({ canEdit: false, editTip: WAITING.readonly })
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
    /* 这一行按实际执行的整周期汇总（T-M4-25：大类自己可以不单独设），所以两处一起换 */
    const mixed: DisclosureGranularityList = { ...g, items: g.items.map((it, i) => (i === 0 ? { ...it, value: { ...it.value, wholePeriod: month }, effective: { ...it.effective, wholePeriod: month } } : it)) }
    expect(rowOf(buildRows(items, mixed, []), 'whole')).toMatchObject({ valueText: '按大类配置', off: true })
    const allMonth: DisclosureGranularityList = { ...g, items: g.items.map((it) => ({ ...it, value: { ...it.value, wholePeriod: month, specLevel: g.items[0].value.specLevel }, effective: { ...it.effective, wholePeriod: month } })) }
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

  it('参数之间的约束：k、k_价、最小回补批量、最小数据池企业数、两组优势度', async () => {
    const { rows, items } = await loadRows()
    const check = (id: string, value: string): string => checkSingle(rowOf(rows, id), value, form(), items, TODAY)
    expect(check('kPrice', '4')).toBe('k_价不得低于 k（当前 5 家）')
    expect(check('bfBatch', '4')).toBe('最小回补批量不得小于 k（当前 5 家）')
    expect(check('k', '6')).toBe('k 不得高于最小回补批量（当前 5 家）。可以用“两项一起改”，在一张变更单里同时调大 k 和最小回补批量')
    expect(check('k', '9')).toBe('k 不得高于 k_价（当前 8 家），请先调高 k_价')
    expect(check('dom1', '85')).toBe('优势度 1 不得高于优势度 2')
    expect(check('dom2', '45')).toBe('优势度 1 不得高于优势度 2')
    expect(check('pDom1', '85')).toBe('价格优势度 1 不得高于价格优势度 2')
    expect(check('pDom2', '45')).toBe('价格优势度 1 不得高于价格优势度 2')
    expect(check('dom1', '80')).toBe('')
    expect(check('k', '4')).toBe('')

    /* 最小回补批量、k_价都够大的时候，k 还受最小数据池企业数管 */
    const loose = items.map((i) => (i.code === 'disclosure.minBackfillBatch' || i.code === 'price.kPrice' ? { ...i, value: '50', valueLabel: '50 家' } : i))
    expect(checkSingle(rowOf(rows, 'k'), '21', form(), loose, TODAY)).toBe('k 不得高于最小数据池企业数（当前 20 家）')
    expect(checkSingle(rowOf(rows, 'k'), '20', form(), loose, TODAY)).toBe('')
  })

  it('生效日期：要公告的不早于今天加公告天数再加一天，不公告的晚于今天；复核后即生效的不看日期', async () => {
    const { rows, items } = await loadRows()
    const row = rowOf(rows, 'kPrice')
    expect(earliestDate({ notice: true, days: 7 }, TODAY)).toBe('2026-12-09')
    expect(earliestDate({ notice: false, days: 7 }, TODAY)).toBe('2026-12-02')
    expect(checkSingle(row, '9', form({ eff: '2026-12-08' }), items, TODAY)).toBe('生效日期须不早于 2026-12-09（今天起满 7 天公告期）')
    expect(checkSingle(row, '9', form({ eff: '2026-12-09' }), items, TODAY)).toBe('')
    expect(checkSingle(row, '9', form({ notice: false, eff: TODAY }), items, TODAY)).toBe('生效日期须晚于今天')
    expect(checkSingle(row, '9', form({ notice: false, eff: '2026-12-02' }), items, TODAY)).toBe('')
    expect(checkSingle(row, '9', form({ notice: false, effMode: 'now', eff: '2020-01-01' }), items, TODAY)).toBe('')
    /* 开着提前公告就按指定日期算，哪怕选的是另一项 */
    expect(checkSingle(row, '9', form({ effMode: 'now', eff: TODAY }), items, TODAY)).toBe('生效日期须不早于 2026-12-09（今天起满 7 天公告期）')
  })

  it('两项一起改：只用于同时调大，新的最小回补批量不得小于新的 k，别的约束照旧', async () => {
    const items = await loadItems()
    const only = '两项一起改用于同时调大这两项。只改其中一项或要调小的，请在参数表里分别修改'
    expect(checkPair(5, 5, form(), items, TODAY)).toBe(only)
    expect(checkPair(6, 5, form(), items, TODAY)).toBe(only)
    expect(checkPair(5, 6, form(), items, TODAY)).toBe(only)
    expect(checkPair(4, 6, form(), items, TODAY)).toBe(only)
    expect(checkPair(7, 6, form(), items, TODAY)).toBe('最小回补批量不得小于 k：新的最小回补批量（6 家）小于新的 k（7 家）')
    expect(checkPair(9, 9, form(), items, TODAY)).toBe('k 不得高于 k_价（当前 8 家），请先调高 k_价')
    expect(checkPair(6, 6, form({ reason: '' }), items, TODAY)).toBe('请填写变更原因')
    expect(checkPair(6, 6, form({ eff: TODAY }), items, TODAY)).toBe('生效日期须不早于 2026-12-09（今天起满 7 天公告期）')
    expect(checkPair(6, 8, form(), items, TODAY)).toBe('')
    const loose = items.map((i) => (i.code === 'price.kPrice' ? { ...i, value: '50', valueLabel: '50 家' } : i))
    expect(checkPair(21, 21, form(), loose, TODAY)).toBe('k 不得高于最小数据池企业数（当前 20 家）')
    expect(checkPair(6, 6, form(), [], TODAY)).toBe(WAITING.noParam)
  })

  it('表单的默认值：提前 7 天公告，生效日期是今天加公告天数再加留给复核的 3 天', () => {
    expect([DEFAULT_NOTICE_DAYS, REVIEW_DAYS, LOOSEN_MIN_DAYS]).toEqual([7, 3, 7])
    expect(newCommonForm(TODAY)).toEqual({ reason: '', notice: true, days: 7, effMode: 'date', eff: '2026-12-11' })
  })

  it('公告和生效时间写成接口要的三项', () => {
    expect(effectiveOf(form({ eff: '2026-12-11' }))).toEqual({ effectiveMode: 'AT_TIME', effectiveAt: '2026-12-11T00:00:00+08:00', announceDays: 7 })
    expect(effectiveOf(form({ notice: false, eff: '2026-12-03' }))).toEqual({ effectiveMode: 'AT_TIME', effectiveAt: '2026-12-03T00:00:00+08:00', announceDays: 0 })
    expect(effectiveOf(form({ notice: false, effMode: 'now' }))).toEqual({ effectiveMode: 'ON_APPROVAL', announceDays: 0 })
    expect(effectiveOf(form({ notice: true, days: 10, effMode: 'now', eff: '2026-12-20' }))).toEqual({ effectiveMode: 'AT_TIME', effectiveAt: '2026-12-20T00:00:00+08:00', announceDays: 10 })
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

  it('两项一起改的两条折成一行：变更单编号、两项的前后值（k 在前），不管接口先给哪一条', async () => {
    await data('submitParamPairChange', { body: { kValue: '6', minBackfillBatchValue: '8', reason: '一起调大', effectiveMode: 'AT_TIME', effectiveAt: mockDayAfter(14), announceDays: 7 } })
    const changes = (await loadChanges()).filter((c) => c.pair)
    expect(changes).toHaveLength(2)
    for (const list of [changes, [...changes].reverse()]) {
      const rows = foldChanges(list)
      expect(rows).toHaveLength(1)
      const lead = changes.find((c) => c.pair!.lead)!
      expect(rows[0]).toMatchObject({
        key: lead.pair!.pairId,
        no: lead.pair!.pairNo,
        pair: true,
        name: PAIR_NAME,
        from: 'k 5 家；最小回补批量 5 家',
        to: 'k 6 家；最小回补批量 8 家',
        dir: '收紧',
        items: [
          { name: '单元格最小贡献企业数（k）', from: '5 家', to: '6 家' },
          { name: '最小回补批量', from: '5 家', to: '8 家' },
        ],
      })
      expect(rows[0].change.changeId).toBe(lead.pair!.pairId)
    }
    /* 只取到其中一条（另一条在下一页）也能写全 */
    expect(foldChanges([changes.find((c) => !c.pair!.lead)!])[0]).toMatchObject({ from: 'k 5 家；最小回补批量 5 家', to: 'k 6 家；最小回补批量 8 家' })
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

  it('状态的写法', () => {
    expect(statusTag('EFFECTIVE')).toEqual({ text: '已生效', type: 'success' })
    expect(statusTag('REJECTED')).toEqual({ text: '已驳回', type: 'danger' })
    expect(statusTag('WITHDRAWN')).toEqual({ text: '已撤回', type: 'info' })
    expect(statusTag('SUPERSEDED')).toEqual({ text: '已被取代', type: 'info' })
    expect(statusTag('PENDING_EFFECTIVE')).toEqual({ text: '已复核，待生效', type: 'warning' })
    expect(statusTag('IN_REVIEW')).toEqual({ text: '待复核', type: 'warning' })
  })
})

describe('防反推参数：公告预览和时间', () => {
  it('公告的内容取自变更；公告在生效日往前数公告天数的那天发，复核后即生效的是今天', async () => {
    const [row] = foldChanges((await loadChanges()).filter((c) => c.status === 'IN_REVIEW'))
    const p = PROTO_PENDING[0]
    const n = noticeOfRow(row)
    expect(n).toEqual({ items: [expect.objectContaining({ name: p.name, from: p.from, to: p.to })], dir: p.dir, reason: p.reason, effMode: 'date', eff: p.eff, notice: true, days: p.days })
    expect(noticeDate(n, TODAY)).toBe(addDays(p.eff!, -p.days!))
    expect(noticeDate({ effMode: 'now', eff: '2026-12-20', days: 0 }, TODAY)).toBe(TODAY)
    expect(noticeOfRow({ ...row, change: { ...row.change, effectiveMode: 'ON_APPROVAL', effectiveAt: undefined, announceDays: 0 } })).toMatchObject({ effMode: 'now', notice: false, days: 0 })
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
