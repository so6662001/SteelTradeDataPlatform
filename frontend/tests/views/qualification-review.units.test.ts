/* “厂家资格审核”页面里不带画面的两块：把接口的值写成页面文字（text.ts）、审核弹窗的表单和提交前的判断（review.ts）。
 * 申请详情用前端 mock 里的示例（和页面测试、开发时开 mock 是同一份），再按要测的情形改。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type { QualificationApplicationDetail, QualificationRecord } from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import { resetQualificationMock } from '@/mock/handlers/qualification'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'
import {
  blockReason,
  buildForm,
  categorySeen,
  conclusionsOf,
  droppedNames,
  firstReviewBody,
  isChange,
  modeOf,
  registeredNames,
  secondReviewBody,
  type ReviewForm,
} from '@/views/admin/qualification-review/review'
import {
  APP_STATUS_OPTIONS,
  APP_TYPE_OPTIONS,
  NO_DATA,
  SUSPEND_REASON_OPTIONS,
  actionText,
  addDays,
  brandDictionaryText,
  brandNames,
  dateText,
  decided,
  defaultValidTo,
  dialogTitle,
  oldestWaitText,
  qualState,
  qualStateNote,
  recordObject,
  recordOperator,
  recordWhat,
  remainingColor,
  remainingText,
  resultBox,
  reviewersText,
  timeText,
  todayText,
  waitText,
} from '@/views/admin/qualification-review/text'

/* mock 里的几份示例申请 */
const FIRST = '7510000000000000008'
const SECOND = '7510000000000000024'
const CHANGE = '7510000000000000092'
const TODAY = '2026-11-24'

beforeEach(() => {
  resetQualificationMock()
  writeMockSession({ loggedIn: true, portal: 'admin' })
})

async function detailOf(applicationId: string): Promise<QualificationApplicationDetail> {
  const res = await callMock(mocks, 'getAdminQualificationApplication', { params: { applicationId } })
  expect(res.status).toBe(200)
  return (res.body as { data: QualificationApplicationDetail }).data
}

/** 初审的人把该看的都看了、该给的结论都给了 */
function fillToPass(form: ReviewForm): ReviewForm {
  form.mats.forEach((m) => {
    m.seen = true
    m.verdict = 'MATCHED'
  })
  form.checks.forEach((c) => (c.value = 'y'))
  form.cats.filter((c) => !c.keep).forEach((c) => (c.decision = 'REGISTER'))
  form.basis = '核对相符'
  return form
}

describe('页面文字：申请', () => {
  it('筛选的选项：状态是原型的四种加“待补充”，种类照原型的顺序', () => {
    expect(APP_STATUS_OPTIONS.map((o) => o.label)).toEqual(['待初审', '待复核', '已通过', '已驳回', '待补充'])
    expect(APP_TYPE_OPTIONS.map((o) => o.label)).toEqual(['首次申请', '资格变更', '到期复核'])
    expect(SUSPEND_REASON_OPTIONS.map((o) => o.label)).toEqual(['材料过期', '已停产', '申报不实', '经营范围变更，不再生产', '其他'])
  })

  it('操作一列：待初审是初审，待复核是复核，别的只能看；有了结论的才算“已决定”', () => {
    expect((['PENDING_FIRST', 'PENDING_SECOND', 'SUPPLEMENT', 'APPROVED', 'REJECTED'] as const).map((status) => actionText({ status }))).toEqual(['初审', '复核', '查看', '查看', '查看'])
    expect((['PENDING_FIRST', 'PENDING_SECOND', 'SUPPLEMENT', 'APPROVED', 'REJECTED'] as const).map((status) => decided({ status }))).toEqual([false, false, false, true, true])
    expect(dialogTitle({ status: 'PENDING_FIRST', enterpriseName: '甲厂' }, true)).toBe('初审 · 甲厂')
    expect(dialogTitle({ status: 'PENDING_SECOND', enterpriseName: '甲厂' }, true)).toBe('复核 · 甲厂')
    expect(dialogTitle({ status: 'PENDING_FIRST', enterpriseName: '甲厂' }, false)).toBe('查看 · 甲厂')
  })

  it('申报的品牌去重；一个都没有写“—”', () => {
    expect(brandNames([{ name: '东岳' }, { name: '岳钢' }, { name: '东岳' }])).toBe('东岳、岳钢')
    expect(brandNames([])).toBe(NO_DATA)
  })

  it('提交时间下面一行：没结论的算到现在等了多久，有结论的算第一次提交到出结论用了多久', () => {
    const now = Date.parse('2026-11-24T10:00:00+08:00')
    expect(waitText({ status: 'PENDING_FIRST', firstSubmittedAt: '2026-11-20T09:30:00+08:00', submittedAt: '2026-11-23T09:30:00+08:00' }, now)).toBe('已等待 24 小时')
    expect(waitText({ status: 'REJECTED', firstSubmittedAt: '2026-11-15T09:30:00+08:00', submittedAt: '2026-11-15T09:30:00+08:00', decidedAt: '2026-11-15T15:00:00+08:00' }, now)).toBe('用时 5 小时')
    expect(waitText({ status: 'APPROVED', firstSubmittedAt: '2026-11-15T09:30:00+08:00', submittedAt: '2026-11-15T09:30:00+08:00' }, now)).toBe(`用时 ${NO_DATA}`)
    expect(waitText({ status: 'PENDING_FIRST', firstSubmittedAt: 'x', submittedAt: 'x' }, now)).toBe(`已等待 ${NO_DATA}`)
    /* 提交时间比现在还晚（两边的钟不一样）不写负数 */
    expect(waitText({ status: 'PENDING_FIRST', firstSubmittedAt: '2026-11-25T09:30:00+08:00', submittedAt: '2026-11-25T09:30:00+08:00' }, now)).toBe('已等待 0 小时')
    expect(oldestWaitText('2026-11-23T09:30:00+08:00', now)).toBe('24')
    expect(oldestWaitText(undefined, now)).toBe(NO_DATA)
  })

  it('状态下面一行：谁初审的、谁复核的', () => {
    expect(reviewersText({})).toBe('')
    expect(reviewersText({ firstReviewerName: '赵启明' })).toBe('初审 赵启明')
    expect(reviewersText({ firstReviewerName: '赵启明', secondReviewerName: '林若彤' })).toBe('初审 赵启明 · 复核 林若彤')
  })

  it('结论框的颜色、品牌主数据一格', () => {
    expect([resultBox('PASS'), resultBox('SUPPLEMENT'), resultBox('REJECT'), resultBox('RETURN'), resultBox(undefined)]).toEqual(['green', 'orange', 'red', 'red', 'red'])
    expect(brandDictionaryText({ clashWith: '乙厂', registered: false })).toBe('已关联到 乙厂')
    expect(brandDictionaryText({ registered: true, dictionaryLink: 'LINKED' })).toBe('已关联到品牌字典里的同名品牌')
    expect(brandDictionaryText({ registered: true })).toBe(NO_DATA)
    expect(brandDictionaryText({ registered: false })).toBe('复核通过时关联字典里的同名品牌')
  })
})

describe('页面文字：资格', () => {
  const q = (status: 'APPROVED' | 'SUSPENDED' | 'EXPIRED' | 'REVOKED' | 'NONE', proposed = false) => ({
    status,
    ...(proposed ? { revokeProposal: { proposedByName: '赵启明', proposedAt: '2026-11-23T14:00:00+08:00', reason: 'OTHER' as const, basis: '依据' } } : {}),
  })

  it('一行是哪种情况：有效、复核中、已暂停、撤销待复核、已到期、已撤销', () => {
    expect(qualState({ qualification: q('APPROVED') })).toBe('VALID')
    expect(qualState({ qualification: q('APPROVED'), openRenewalId: '1' })).toBe('RENEWING')
    expect(qualState({ qualification: q('SUSPENDED') })).toBe('SUSPENDED')
    expect(qualState({ qualification: q('SUSPENDED', true) })).toBe('REVOKE_PENDING')
    expect(qualState({ qualification: q('EXPIRED') })).toBe('EXPIRED')
    /* 撤销了以后提出的记录还在也是“已撤销” */
    expect(qualState({ qualification: q('REVOKED', true) })).toBe('REVOKED')
    expect(qualState({ qualification: q('NONE') })).toBe('OTHER')
  })

  it('状态下面的说明、剩余天数', () => {
    expect(qualStateNote({ ...q('SUSPENDED', true), statusChangedAt: '2026-11-21T16:40:00+08:00' })).toBe('赵启明 提交撤销，待另一人复核')
    expect(qualStateNote({ status: 'SUSPENDED', reasonCode: 'SCOPE_CHANGED', statusChangedAt: '2026-11-21T16:40:00+08:00' })).toBe('2026-11-21 暂停：经营范围变更，不再生产')
    expect(qualStateNote({ status: 'REVOKED', statusChangedAt: '2026-11-21T16:40:00+08:00' })).toBe('2026-11-21 撤销')
    expect(qualStateNote({ status: 'APPROVED', statusChangedAt: '2026-11-21T16:40:00+08:00' })).toBe('')
    expect([remainingText(35), remainingText(0), remainingText(-3), remainingText(undefined)]).toEqual(['还有 35 天', '还有 0 天', '已过期 3 天', ''])
    expect([remainingColor(30), remainingColor(31), remainingColor(-3)]).toEqual(['#d03050', '#b25e00', '#d03050'])
  })
})

describe('页面文字：操作记录', () => {
  const r = (over: Partial<QualificationRecord>): QualificationRecord => ({
    recordId: '1',
    qualificationId: '2',
    enterpriseId: 'E1',
    enterpriseName: '甲厂',
    step: 'SUBMIT',
    renewal: false,
    fromStatus: 'NONE',
    toStatus: 'PENDING_FIRST',
    actor: 'OPERATOR',
    createdAt: '2026-11-24T09:30:00+08:00',
    ...over,
  })

  it('对象：审核的记录写“资格申请”，到期复核的写“到期复核”，别的写“资格状态”', () => {
    expect(recordObject(r({ step: 'FIRST_REVIEW' }))).toBe('甲厂 · 资格申请')
    expect(recordObject(r({ step: 'FIRST_REVIEW', renewal: true }))).toBe('甲厂 · 到期复核')
    expect(recordObject(r({ step: 'RENEWAL_START' }))).toBe('甲厂 · 到期复核')
    expect(recordObject(r({ step: 'SUSPEND' }))).toBe('甲厂 · 资格状态')
  })

  it('操作与依据：每一种环节的写法', () => {
    expect(recordWhat(r({ step: 'SUBMIT' }))).toBe('企业提交申请')
    expect(recordWhat(r({ step: 'FIRST_REVIEW', result: 'PASS', basis: '相符' }))).toBe('初审通过，转复核。依据：相符')
    expect(recordWhat(r({ step: 'FIRST_REVIEW', result: 'SUPPLEMENT', basis: '补排污许可证' }))).toBe('要求补充。要补充的内容：补排污许可证')
    expect(recordWhat(r({ step: 'FIRST_REVIEW', result: 'REJECT', basis: '只做贸易' }))).toBe('驳回。依据：只做贸易')
    expect(recordWhat(r({ step: 'SECOND_REVIEW', result: 'PASS', basis: '无异议', toStatus: 'APPROVED' }))).toBe('复核通过，资格生效。依据：无异议')
    /* 资格变更的复核通过了资格不动，不写“资格生效” */
    expect(recordWhat(r({ step: 'SECOND_REVIEW', result: 'PASS', basis: '无异议', fromStatus: 'SUSPENDED', toStatus: 'SUSPENDED' }))).toBe('复核通过。依据：无异议')
    expect(recordWhat(r({ step: 'SECOND_REVIEW', result: 'RETURN', basis: '有效期再核' }))).toBe('复核退回初审。原因：有效期再核')
    expect(recordWhat(r({ step: 'SECOND_REVIEW', result: 'REJECT', basis: '品牌不归其所有' }))).toBe('复核驳回。依据：品牌不归其所有')
    expect(recordWhat(r({ step: 'RENEWAL_START' }))).toBe('发起到期复核')
    expect(recordWhat(r({ step: 'SUSPEND', reasonCode: 'MATERIAL_EXPIRED', basis: '排污许可证已过期' }))).toBe('暂停资格。原因：材料过期；依据：排污许可证已过期')
    expect(recordWhat(r({ step: 'SUSPEND' }))).toBe('暂停资格')
    expect(recordWhat(r({ step: 'RESUME', basis: '已补材料' }))).toBe('恢复资格。依据：已补材料')
    expect(recordWhat(r({ step: 'EXPIRE' }))).toBe('有效期届满，资格到期')
    expect(recordWhat(r({ step: 'REVOKE_PROPOSE', reasonCode: 'FALSE_DECLARATION', basis: '查实' }))).toBe('提交撤销资格，待另一人复核。原因：申报不实；依据：查实')
    expect(recordWhat(r({ step: 'REVOKE_DECLINE', basis: '证据不足' }))).toBe('不同意撤销，资格状态不变。依据：证据不足')
    expect(recordWhat(r({ step: 'REVOKE', reasonCode: 'FALSE_DECLARATION' }))).toBe('确认撤销资格。原因：申报不实')
  })

  it('操作人：有名字写名字；调度任务写“系统”，企业提交的写“企业管理员”', () => {
    expect(recordOperator({ actor: 'OPERATOR', operatorName: '林若彤' })).toBe('林若彤')
    expect(recordOperator({ actor: 'SCHEDULER' })).toBe('系统')
    expect(recordOperator({ actor: 'ENTERPRISE_ADMIN' })).toBe('企业管理员')
    expect(recordOperator({ actor: 'OPERATOR' })).toBe(NO_DATA)
  })
})

describe('页面文字：时间', () => {
  it('一律按北京时间写', () => {
    expect(timeText('2026-11-23T15:40:00+08:00')).toBe('2026-11-23 15:40')
    expect(timeText('2026-11-23T18:40:00Z')).toBe('2026-11-24 02:40')
    expect(timeText('不是时间')).toBe('不是时间')
    expect(dateText('2026-11-23T18:40:00Z')).toBe('2026-11-24')
    expect(dateText('2026-12-29')).toBe('2026-12-29')
    /* 世界时 23 日 16:30 是北京时间 24 日 */
    expect(todayText(Date.parse('2026-11-23T16:30:00Z'))).toBe('2026-11-24')
  })

  it('日期往后推；有效期的起步值是一年后的前一天', () => {
    expect(addDays('2026-12-30', 3)).toBe('2027-01-02')
    expect(addDays('x', 3)).toBe('x')
    expect(defaultValidTo('2026-11-24')).toBe('2027-11-23')
    expect(defaultValidTo('2028-03-01')).toBe('2029-02-28')
  })
})

describe('审核弹窗的表单', () => {
  it('是哪一种：待初审是初审，待复核是复核，别的或者没有操作权限的只能看', async () => {
    const first = await detailOf(FIRST)
    const second = await detailOf(SECOND)
    expect([modeOf(first, true), modeOf(second, true), modeOf(first, false), modeOf(second, false)]).toEqual(['first', 'second', 'view', 'view'])
    expect(modeOf({ application: { ...first.application, status: 'SUPPLEMENT' } }, true)).toBe('view')
    expect(modeOf({ application: { ...first.application, status: 'APPROVED' } }, true)).toBe('view')
    expect([isChange(first), isChange(await detailOf(CHANGE))]).toEqual([false, true])
  })

  it('待初审的首次申请：材料、四项审核内容都还没有结论；大类带着申报的品名；品牌默认关联；有效期起步一年', async () => {
    const form = buildForm(await detailOf(FIRST), TODAY)
    expect(form.mats.map((m) => [m.title, m.desc, m.seen, m.verdict])).toEqual([
      ['营业执照', '营业执照.pdf · 经营范围含相应产品的生产、制造或加工', false, ''],
      ['排污许可证或排污登记回执', '排污许可证.pdf · 生产能力的证明；登记的生产经营场所与申报的品类相符', false, ''],
      ['商标注册证或授权文件', '商标注册证.pdf · 自有品牌的证明；每个品牌一份', false, ''],
      ['近一年的产品质量证明书样本（建筑钢材）', '建筑钢材-质量证明书样本.pdf · 每个资格品类至少一份，核对自产品类', false, ''],
      ['近一年的产品质量证明书样本（热轧板卷）', '热轧板卷-质量证明书样本.pdf · 每个资格品类至少一份，核对自产品类', false, ''],
    ])
    expect(form.checks.map((c) => [c.check, c.value])).toEqual([
      ['CAPACITY', ''],
      ['IN_SCOPE', ''],
      ['BRAND_OWNED', ''],
      ['AFFILIATES_CHECKED', ''],
    ])
    expect(form.cats.map((c) => [c.name, c.keep, c.proof, c.materialIds.length, c.productIds, c.decision])).toEqual([
      ['建筑钢材', false, '近一年的产品质量证明书样本', 1, ['CONSTRUCTION_STEEL-1', 'CONSTRUCTION_STEEL-2'], ''],
      ['热轧板卷', false, '近一年的产品质量证明书样本', 1, ['HOT_ROLLED_COIL-1', 'HOT_ROLLED_COIL-2'], ''],
    ])
    expect(form.brands.map((b) => [b.name, b.categoryText, b.dictionary, b.clash, b.link])).toEqual([['佛山', '建筑钢材、热轧板卷', '复核通过时关联字典里的同名品牌', false, true]])
    expect([form.validTo, form.result, form.basis, form.affiliates]).toEqual(['2027-11-23', 'PASS', '', []])
  })

  it('待复核的申请：初审给过的结论都带出来', async () => {
    const detail = await detailOf(SECOND)
    const form = buildForm(detail, TODAY)
    expect(form.mats.every((m) => m.seen && m.verdict === 'MATCHED')).toBe(true)
    expect(form.checks.map((c) => c.value)).toEqual(['y', 'y', 'y', 'y'])
    expect(form.cats.map((c) => [c.name, c.decision])).toEqual([['管材', 'REGISTER']])
    expect(form.validTo).toBe(detail.application.grantedValidTo)
  })

  it('已经关联到别的购买主体的品牌不关联；停用的品名不给选，已经选着的还显示得出来', async () => {
    const detail = await detailOf(FIRST)
    detail.application.brands[0].clashWith = '乙厂'
    const [cat] = detail.options
    cat.products = cat.products.map((p, i) => ({ ...p, enabled: i > 1 }))
    const form = buildForm(detail, TODAY)
    expect([form.brands[0].clash, form.brands[0].link, form.brands[0].dictionary]).toEqual([true, false, '已关联到 乙厂'])
    /* 申报的两个品名停用了但还选着，要留在选项里；没选的停用品名没有 */
    const ids = form.cats[0].options.map((p) => p.productId)
    expect(ids).toContain('CONSTRUCTION_STEEL-1')
    expect(ids).toContain('CONSTRUCTION_STEEL-2')
    detail.application.categories[0].declaredProducts = []
    expect(buildForm(detail, TODAY).cats[0].options.map((p) => p.productId)).not.toContain('CONSTRUCTION_STEEL-1')
  })

  it('资格变更：已登记的大类列在前面不能动，后面是这次要增加的；没有品牌', async () => {
    const form = buildForm(await detailOf(CHANGE), TODAY)
    expect(form.cats.map((c) => [c.name, c.keep, c.decision, c.proof])).toEqual([
      ['热轧板卷', true, 'REGISTER', '上次认定时已核实'],
      ['中厚板', false, '', '近一年的产品质量证明书样本'],
    ])
    expect(form.brands).toEqual([])
    expect(form.mats.map((m) => m.title)).toEqual(['近一年的产品质量证明书样本（中厚板）'])
    expect(registeredNames(form)).toEqual(['热轧板卷'])
  })

  it('一个大类的自产证明看过没有；登记和不登记的大类', async () => {
    const form = buildForm(await detailOf(FIRST), TODAY)
    const [a, b] = form.cats
    expect(categorySeen(form, a)).toBe(false)
    form.mats.find((m) => m.materialId === a.materialIds[0])!.seen = true
    expect([categorySeen(form, a), categorySeen(form, b)]).toEqual([true, false])
    /* 没有单独的证明材料的大类不用看；已登记不变的也不用 */
    expect(categorySeen(form, { keep: false, materialIds: [] })).toBe(true)
    expect(categorySeen(form, { keep: true, materialIds: ['x'] })).toBe(true)
    a.decision = 'REGISTER'
    b.decision = 'NOT_REGISTER'
    expect([registeredNames(form), droppedNames(form)]).toEqual([['建筑钢材'], ['热轧板卷']])
  })
})

describe('现在为什么还不能提交', () => {
  it('初审通过：照原型的顺序一项一项拦', async () => {
    const form = buildForm(await detailOf(FIRST), TODAY)
    const why = (): string => blockReason(form, 'first', false, TODAY)
    expect(why()).toBe('请填写结论的依据')
    form.basis = '  '
    expect(why()).toBe('请填写结论的依据')
    form.basis = '核对相符'
    expect(why()).toBe('证明材料要逐项查看并给出结论')
    form.mats.forEach((m) => (m.seen = true))
    expect(why()).toBe('证明材料要逐项查看并给出结论')
    form.mats.forEach((m) => (m.verdict = 'MATCHED'))
    form.mats[1].verdict = 'UNMATCHED'
    expect(why()).toBe('有材料不符，不能通过')
    form.mats[1].verdict = 'MATCHED'
    expect(why()).toBe('四项审核内容都要给出结论')
    form.checks.forEach((c) => (c.value = 'y'))
    form.checks[2].value = 'n'
    expect(why()).toBe('有审核内容不满足，不能通过')
    form.checks[2].value = 'y'
    expect(why()).toBe('申报的每个大类都要查看自产证明并选择是否登记')
    form.cats.forEach((c) => (c.decision = 'NOT_REGISTER'))
    expect(why()).toBe('至少登记一个资格品类')
    form.cats[0].decision = 'REGISTER'
    form.cats[0].productIds = []
    expect(why()).toBe('登记的每个大类都要记录自产的品名')
    form.cats[0].productIds = ['CONSTRUCTION_STEEL-1']
    expect(why()).toBe('')

    form.brands[0].clash = true
    expect(why()).toBe('有品牌已关联到其他购买主体，须先核实归属')
    form.brands[0].clash = false
    form.brands[0].link = false
    expect(why()).toBe('至少关联一个品牌，且适用大类在登记的资格品类之内')
    form.brands[0].link = true
    /* 关联的品牌适用的大类都没有登记 */
    form.brands[0].categoryCodes = ['HOT_ROLLED_COIL']
    expect(why()).toBe('至少关联一个品牌，且适用大类在登记的资格品类之内')
    form.brands.push({ ...form.brands[0], brandId: 'b2', name: '另一个', categoryCodes: ['CONSTRUCTION_STEEL'] })
    expect(why()).toBe('关联的品牌“佛山”适用的大类都不在登记的资格品类里')
    form.brands[0].link = false
    expect(why()).toBe('')

    form.validTo = TODAY
    expect(why()).toBe('有效期至须晚于今天')
    form.validTo = ''
    expect(why()).toBe('有效期至须晚于今天')
    form.validTo = '2026-11-25'
    expect(why()).toBe('')
  })

  it('驳回、要求补充只要写原因；复核只要写依据；只能看的时候不拦', async () => {
    const form = buildForm(await detailOf(FIRST), TODAY)
    form.result = 'REJECT'
    expect(blockReason(form, 'first', false, TODAY)).toBe('请填写原因')
    form.basis = '只做贸易'
    expect(blockReason(form, 'first', false, TODAY)).toBe('')
    form.result = 'SUPPLEMENT'
    expect(blockReason(form, 'first', false, TODAY)).toBe('')

    const second = buildForm(await detailOf(SECOND), TODAY)
    expect(blockReason(second, 'second', false, TODAY)).toBe('请填写结论的依据')
    second.result = 'RETURN'
    expect(blockReason(second, 'second', false, TODAY)).toBe('请填写原因')
    second.basis = '有效期再核一下'
    expect(blockReason(second, 'second', false, TODAY)).toBe('')
    expect(blockReason(buildForm(await detailOf(FIRST), TODAY), 'view', false, TODAY)).toBe('')
  })

  it('资格变更：不看品牌和有效期', async () => {
    const form = fillToPass(buildForm(await detailOf(CHANGE), TODAY))
    form.validTo = ''
    expect(form.brands).toEqual([])
    expect(blockReason(form, 'first', true, TODAY)).toBe('')
    /* 同样的内容当成首次申请就过不去 */
    expect(blockReason(form, 'first', false, TODAY)).toBe('至少关联一个品牌，且适用大类在登记的资格品类之内')
    form.cats[1].decision = 'NOT_REGISTER'
    expect(blockReason(form, 'first', true, TODAY)).toBe('至少登记一个资格品类')
  })
})

describe('初审、复核的请求', () => {
  it('初审通过：四项、每份材料、每个大类、品牌、关联企业、有效期都给全', async () => {
    const detail = await detailOf(FIRST)
    const form = fillToPass(buildForm(detail, TODAY))
    form.cats[1].decision = 'NOT_REGISTER'
    form.cats[1].productIds = []
    form.affiliates = [' 佛山安信特钢有限公司 ', ' ']
    form.basis = ' 核对相符 '
    const body = firstReviewBody(form, false)
    expect(body).toEqual({
      result: 'PASS',
      basis: '核对相符',
      checks: [
        { check: 'CAPACITY', satisfied: true },
        { check: 'IN_SCOPE', satisfied: true },
        { check: 'BRAND_OWNED', satisfied: true },
        { check: 'AFFILIATES_CHECKED', satisfied: true },
      ],
      materials: detail.application.materials.map((m) => ({ materialId: m.materialId, verdict: 'MATCHED' })),
      categories: [
        { categoryCode: 'CONSTRUCTION_STEEL', decision: 'REGISTER', productIds: ['CONSTRUCTION_STEEL-1', 'CONSTRUCTION_STEEL-2'] },
        { categoryCode: 'HOT_ROLLED_COIL', decision: 'NOT_REGISTER' },
      ],
      brands: [{ brandId: detail.application.brands[0].brandId, link: true }],
      affiliates: ['佛山安信特钢有限公司'],
      validTo: '2027-11-23',
    })
  })

  it('驳回、要求补充：只带已经给出的结论，不带品牌、关联企业、有效期', async () => {
    const form = buildForm(await detailOf(FIRST), TODAY)
    form.result = 'REJECT'
    form.basis = '只做贸易，没有生产场所'
    form.mats[0].seen = true
    form.mats[0].verdict = 'UNMATCHED'
    form.checks[0].value = 'n'
    const body = firstReviewBody(form, false)
    expect(body).toEqual({
      result: 'REJECT',
      basis: '只做贸易，没有生产场所',
      checks: [{ check: 'CAPACITY', satisfied: false }],
      materials: [{ materialId: form.mats[0].materialId, verdict: 'UNMATCHED' }],
      categories: [],
    })
  })

  it('资格变更通过：只带新增大类的结论，已登记的大类不带，也不带品牌和有效期', async () => {
    const form = fillToPass(buildForm(await detailOf(CHANGE), TODAY))
    const body = firstReviewBody(form, true)
    expect(body.categories).toEqual([{ categoryCode: 'MEDIUM_PLATE', decision: 'REGISTER', productIds: ['MEDIUM_PLATE-1', 'MEDIUM_PLATE-2'] }])
    expect('brands' in body || 'validTo' in body || 'affiliates' in body).toBe(false)
  })

  it('复核只有结论和依据', () => {
    expect(secondReviewBody({ result: 'RETURN', basis: ' 有效期再核一下 ' })).toEqual({ result: 'RETURN', basis: '有效期再核一下' })
  })
})

describe('弹窗里显示哪一次的初审、复核结论', () => {
  const rec = (step: QualificationRecord['step'], result: QualificationRecord['result'] | undefined, applicationId = 'A1'): QualificationRecord => ({
    recordId: `${step}-${result ?? ''}-${applicationId}`,
    qualificationId: 'Q1',
    applicationId,
    enterpriseId: 'E1',
    enterpriseName: '甲厂',
    step,
    renewal: false,
    ...(result ? { result } : {}),
    fromStatus: 'NONE',
    toStatus: 'NONE',
    actor: 'OPERATOR',
    createdAt: '2026-11-24T09:30:00+08:00',
  })
  const of = (records: QualificationRecord[]) => {
    const c = conclusionsOf({ application: { applicationId: 'A1' } as QualificationApplicationDetail['application'], records })
    return [c.first?.result ?? null, c.second?.result ?? null]
  }

  it('记录是新的在前：初审过了、复核也过了，两个都显示', () => {
    expect(of([rec('SECOND_REVIEW', 'PASS'), rec('FIRST_REVIEW', 'PASS'), rec('SUBMIT', undefined)])).toEqual(['PASS', 'PASS'])
    expect(of([rec('FIRST_REVIEW', 'PASS'), rec('SUBMIT', undefined)])).toEqual(['PASS', null])
    expect(of([rec('SUBMIT', undefined)])).toEqual([null, null])
  })

  it('复核退回以后：上一次初审和这次退回都显示；又初审了就只显示新的初审', () => {
    expect(of([rec('SECOND_REVIEW', 'RETURN'), rec('FIRST_REVIEW', 'PASS'), rec('SUBMIT', undefined)])).toEqual(['PASS', 'RETURN'])
    expect(of([rec('FIRST_REVIEW', 'REJECT'), rec('SECOND_REVIEW', 'RETURN'), rec('FIRST_REVIEW', 'PASS'), rec('SUBMIT', undefined)])).toEqual(['REJECT', null])
  })

  it('补充以后重新提交：上一轮的结论不再显示；别的申请的记录不算', () => {
    expect(of([rec('SUBMIT', undefined), rec('FIRST_REVIEW', 'SUPPLEMENT'), rec('SUBMIT', undefined)])).toEqual([null, null])
    expect(of([rec('FIRST_REVIEW', 'SUPPLEMENT'), rec('SUBMIT', undefined)])).toEqual(['SUPPLEMENT', null])
    expect(of([rec('FIRST_REVIEW', 'PASS', 'A2'), rec('SUBMIT', undefined)])).toEqual([null, null])
  })
})
