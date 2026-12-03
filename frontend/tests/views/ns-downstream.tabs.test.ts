/* PG-O05 非钢材下游准入与申报核对：“申报核对”“按大类统计”“非钢材规模档”三个页签，以及在途变更的复核、驳回、撤回、生效前撤销（申请撤销、复核通过撤销、驳回撤销）。
 * 标题区、指标卡、“准入审核”“意向登记”在 ns-downstream.test.ts。接口走前端的 mock。 */
import { ElDatePicker } from 'element-plus'
import { describe, expect, it } from 'vitest'
import type { ListingCheckPage } from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import {
  NS_NEXT_CHANGE,
  clearNsBandMockVersions,
  nsMockDayAfter,
  setNsCheckMockReviewRequired,
  setNsParamMockSubmitter,
  withNsBandMockCancelRequest,
  withNsBandMockChange,
  withNsBandMockPendingEffective,
} from '@/mock/handlers/ns-downstream'
import { callMock } from '@/mock/transport'
import {
  CHECKED,
  ME,
  OTHER,
  all,
  bizError,
  button,
  buttons,
  check,
  checks,
  click,
  clickToOp,
  count,
  descriptionsOf,
  emptyText,
  field,
  hasButton,
  hasLink,
  headers,
  kit,
  last,
  link,
  messages,
  open,
  opOpen,
  pane,
  pick,
  radios,
  rowOf,
  rows,
  settle,
  statCards,
  tabBadge,
  text,
  toTab,
  type,
  typeNumber,
  until,
  useKit,
} from './ns-downstream.kit'

useKit()

const footer = (dlg: HTMLElement): string[] => buttons(dlg.querySelector('.el-dialog__footer')!)
const tip = (dlg: HTMLElement): string => text(dlg.querySelector('.el-dialog__body .tip-box'))
const desc = (dlg: HTMLElement): string => text(dlg.querySelector('.op-desc'))
const labels = (dlg: HTMLElement): string[] => all('.el-form-item__label', dlg).map((l) => text(l))
const areaOf = (dlg: HTMLElement, label: string): HTMLTextAreaElement => field(dlg, label).querySelector('textarea')!

const BAND = { paramType: 'NS_SCALE_BAND', objectKey: 'default' }
const BANDS_NOW = '500 万元以下 / 500–2000 万元 / 2000 万–1 亿元 / 1 亿元以上'
const BANDS_NEXT = '300 万元以下 / 300–1000 万元 / 1000–5000 万元 / 5000 万元以上'

// ---------------------------------------------------------------- 申报核对

const rule = (): HTMLElement => pane('mis').querySelector<HTMLElement>('[data-role=check-rule]')!
const editCheck = (): HTMLElement => rule().querySelector<HTMLElement>('[data-role=edit-check]')!
const checkRows = (): string[][] => rows(pane('mis'))

describe('非钢材下游准入与申报核对：申报核对', () => {
  it('核对口径照原型，两个阈值取平台参数“其他参数”一组', async () => {
    await open()
    await toTab('mis')
    expect(last('listParams').query).toEqual({ group: 'OTHER' })
    expect(text(rule())).toContain(
      '平台按企业逐月比对申报的经营大类和上传数据的大类分布（DQ-28）。连续 3 个月上传了没有申报的大类（占比不低于 10%），或申报的大类连续 3 个月没有任何数据的，列在这里。 核对结果只在平台内部使用：不向厂家展示，不改变聚合，也不作为达标或有效带动户的依据。平台不代企业修改申报，只提醒企业自己更正。月数和占比是参数，没有数据支持。',
    )
  })

  it('后端把两个阈值登记成不须复核、原型要求须另一人复核：“调整核对参数”灰着，说明等业务方确认', async () => {
    await open()
    await toTab('mis')
    expect(text(editCheck())).toBe('调整核对参数')
    expect(editCheck().tagName).toBe('SPAN')
    expect(editCheck().classList.contains('link-off')).toBe(true)
    expect(editCheck().title).toBe('原型要求调整须另一人复核，后端现在把这两个参数登记成不须复核（提交即生效）。要不要复核等业务方确认，确认以前这里不能调整')
    await click(editCheck())
    expect(opOpen()).toBe(false)
    expect(count('submitParamChange')).toBe(0)
  })

  it('阈值取不到：说明里写“—”，没有“调整核对参数”，不弹提示，下面的列表照常', async () => {
    kit.fault = { code: 5001, operationId: 'listParams' }
    await open()
    await toTab('mis')
    expect(text(rule())).toContain('连续 — 个月上传了没有申报的大类（占比不低于 —%），或申报的大类连续 — 个月没有任何数据的')
    expect(rule().querySelector('[data-role=edit-check]')).toBeNull()
    expect(kit.errors).toEqual([])
    expect(headers(pane('mis'))[2]).toBe('近 几 个月上传数据的大类分布')
    expect(checkRows()).toHaveLength(4)
  })

  it('七列，表头照原型', async () => {
    await open()
    await toTab('mis')
    expect(headers(pane('mis'))).toEqual(['企业', '申报的经营大类', '近 3 个月上传数据的大类分布', '不符的地方', '提醒', '状态', '操作'])
  })

  it('四家企业：各列怎么写', async () => {
    await open()
    await toTab('mis')
    expect(checkRows()).toEqual([
      [`${CHECKED[0]}苏州市`, '建筑钢材', '建筑钢材 82%配套辅材 18%', '连续 3 个月上传了没有申报的“配套辅材”', '没有提醒过', '待跟进', '提醒企业记录说明'],
      [`${CHECKED[1]}泰州市`, '配套辅材管材', '配套辅材 100%', '申报的“管材”连续 3 个月没有任何数据', '没有提醒过', '待跟进', '提醒企业记录说明'],
      [`${CHECKED[2]}嘉兴市`, '型钢配套辅材', '型钢 100%', '申报的“配套辅材”连续 3 个月没有任何数据', '2 次，最近 11-10', '已提醒', '提醒企业记录说明'],
      [`${CHECKED[3]}镇江市`, '配套辅材建筑钢材', '配套辅材 71%建筑钢材 29%', '—', '1 次，最近 11-05', '企业已更正11-12 企业补充申报“建筑钢材”', '—'],
    ])
  })

  it('连续没有数据的大类标红；上传了没有申报的大类写成红字', async () => {
    await open()
    await toTab('mis')
    const bad = (name: string): string[] => all('.c-tag.bad', rowOf(pane('mis'), name)).map((t) => text(t))
    expect(bad(CHECKED[0])).toEqual([])
    expect(bad(CHECKED[1])).toEqual(['管材'])
    expect(bad(CHECKED[2])).toEqual(['配套辅材'])
    const red = all<HTMLElement>('td:nth-child(3) span span', rowOf(pane('mis'), CHECKED[0])).filter((s) => s.style.color)
    expect(red.map((s) => text(s))).toEqual(['配套辅材'])
  })

  it('一家都没有：说明核对任务在有上传数据以后启用', async () => {
    kit.override = (req) => (req.operationId === 'listAdminDeclarationChecks' ? { items: [] } : undefined)
    await open()
    await toTab('mis')
    expect(emptyText(pane('mis'))).toBe('没有申报与上传不符的企业。核对任务在有上传数据以后启用，启用以前这里是空的')
    expect(statCards()[3]).toEqual({ label: '申报与上传不符', value: '0家', foot: '待跟进 0已提醒 0' })
    expect(tabBadge('mis')).toBe('')
  })

  it('取不到：说明没有取到，可以重新加载', async () => {
    kit.fault = { code: 5001, operationId: 'listAdminDeclarationChecks' }
    await open()
    await toTab('mis')
    expect(emptyText(pane('mis'))).toBe('核对结果没有取到')
    expect(text(pane('mis').querySelector('.more-note'))).toBe('核对结果没有取到，请稍后重试。重新加载')
    expect(statCards()[3].value).toBe('—家')
    kit.fault = null
    await click(button('重新加载', pane('mis')))
    expect(checkRows()).toHaveLength(4)
    expect(statCards()[3].value).toBe('3家')
  })

  it('核对结果按游标取完', async () => {
    kit.override = async (req) => {
      if (req.operationId !== 'listAdminDeclarationChecks') return undefined
      const page = (await kit.passthrough({ ...req, query: {} })) as ListingCheckPage
      const from = Number((req.query as { cursor?: string }).cursor ?? 0)
      return from === 0 ? { items: page.items.slice(0, 2), nextCursor: '100' } : { items: page.items.slice(2) }
    }
    await open()
    await toTab('mis')
    expect(kit.calls.filter((c) => c.id === 'listAdminDeclarationChecks').map((c) => c.query)).toEqual([{ pageSize: 100 }, { cursor: '100', pageSize: 100 }])
    expect(checkRows()).toHaveLength(4)
  })

  it('提醒企业：默认站内信，可以多选，附言可不填；提醒以后状态、次数、指标卡跟着变', async () => {
    await open()
    await toTab('mis')
    const dlg = await clickToOp(button('提醒企业', rowOf(pane('mis'), CHECKED[0])))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('提醒企业更正经营大类申报')
    expect(descriptionsOf(dlg)).toEqual({ 企业: CHECKED[0], 申报的经营大类: '建筑钢材', 不符的地方: '连续 3 个月上传了没有申报的“配套辅材”', 已提醒: '没有提醒过' })
    expect(checks(field(dlg, '提醒方式'))).toEqual([
      { label: '站内信', checked: true },
      { label: '短信', checked: false },
      { label: '电话回访', checked: false },
    ])
    expect(areaOf(dlg, '附言').placeholder).toBe('可不填')
    expect(tip(dlg)).toBe('提醒里请企业到“上架与可见性设置”自己核对经营大类。平台不代企业修改申报；企业不改，数据照常接收和聚合。')
    expect(footer(dlg)).toEqual(['取消', '发送提醒'])
    await check(dlg, '电话回访', true)
    await type(areaOf(dlg, '附言'), ' 请核对并更新经营大类 ')
    await click(button('发送提醒', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('remindAdminDeclarationCheck').path).toEqual({ enterpriseId: '200001' })
    expect(last('remindAdminDeclarationCheck').body).toEqual({ channels: ['SITE_MESSAGE', 'PHONE'], message: '请核对并更新经营大类' })
    expect(messages()).toContain('已提醒企业核对经营大类申报')
    expect(count('listAdminDeclarationChecks')).toBe(2)
    expect(checkRows()[0].slice(4)).toEqual(['1 次，最近 11-24', '已提醒请核对并更新经营大类', '提醒企业记录说明'])
    expect(statCards()[3]).toEqual({ label: '申报与上传不符', value: '3家', foot: '待跟进 1已提醒 2' })
    expect(tabBadge('mis')).toBe('1')
  })

  it('提醒不带附言：只送提醒方式；一种方式都不选不能发', async () => {
    await open()
    await toTab('mis')
    const dlg = await clickToOp(button('提醒企业', rowOf(pane('mis'), CHECKED[2])))
    expect(descriptionsOf(dlg)['已提醒']).toBe('2 次，最近 11-10')
    await check(dlg, '站内信', false)
    expect(button('发送提醒', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：提醒方式')
    await check(dlg, '短信', true)
    await click(button('发送提醒', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('remindAdminDeclarationCheck').body).toEqual({ channels: ['SMS'] })
  })

  it('记录说明：默认“企业说明了原因”，说明必填；记完这一家结束跟进', async () => {
    await open()
    await toTab('mis')
    const dlg = await clickToOp(button('记录说明', rowOf(pane('mis'), CHECKED[1])))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('记录企业的说明')
    expect(descriptionsOf(dlg)).toEqual({ 企业: CHECKED[1], 不符的地方: '申报的“管材”连续 3 个月没有任何数据' })
    expect(radios(field(dlg, '结果'))).toEqual([
      { label: '企业已更正申报', checked: false, disabled: false },
      { label: '企业说明了原因，申报不用改', checked: true, disabled: false },
      { label: '继续跟进', checked: false, disabled: false },
    ])
    expect(areaOf(dlg, '说明').placeholder).toBe('如：管材业务是季节性的，12 月起恢复')
    expect(footer(dlg)).toEqual(['取消', '保存'])
    expect(button('保存', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：说明')
    await type(areaOf(dlg, '说明'), '管材业务今年暂停，明年恢复')
    await click(button('保存', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('explainAdminDeclarationCheck').path).toEqual({ enterpriseId: '200002' })
    expect(last('explainAdminDeclarationCheck').body).toEqual({ outcome: 'EXPLAINED', note: '管材业务今年暂停，明年恢复' })
    expect(messages()).toContain('已记录')
    expect(checkRows()[1].slice(5)).toEqual(['已说明管材业务今年暂停，明年恢复', '—'])
    expect(statCards()[3]).toEqual({ label: '申报与上传不符', value: '2家', foot: '待跟进 1已提醒 1' })
  })

  it('记录说明选“继续跟进”：只记一笔，还能接着提醒', async () => {
    await open()
    await toTab('mis')
    const dlg = await clickToOp(button('记录说明', rowOf(pane('mis'), CHECKED[0])))
    await pick(dlg, '继续跟进')
    await type(areaOf(dlg, '说明'), '电话没有打通，下周再联系')
    await click(button('保存', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('explainAdminDeclarationCheck').body).toEqual({ outcome: 'FOLLOW_UP', note: '电话没有打通，下周再联系' })
    expect(checkRows()[0].slice(5)).toEqual(['待跟进电话没有打通，下周再联系', '提醒企业记录说明'])
  })

  it('后端拒绝（已经结束跟进）：弹窗留着', async () => {
    await open()
    await toTab('mis')
    kit.override = (req) => (req.operationId === 'remindAdminDeclarationCheck' ? bizError(3787, '这家企业的申报核对已经结束跟进') : undefined)
    const dlg = await clickToOp(button('提醒企业', rowOf(pane('mis'), CHECKED[0])))
    await click(button('发送提醒', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([3787])
    expect(opOpen()).toBe(true)
  })

  it('只读的角色：不能提醒、不能记录说明，“调整核对参数”灰着', async () => {
    setNsCheckMockReviewRequired(true)
    await open(['OP_QUALITY'])
    await toTab('mis')
    expect(checkRows().map((r) => r[6])).toEqual(['—', '—', '—', '—'])
    expect(hasButton('提醒企业', pane('mis'))).toBe(false)
    expect(editCheck().classList.contains('link-off')).toBe(true)
    expect(editCheck().title).toBe('当前角色只能查看')
  })
})

describe('非钢材下游准入与申报核对：调整核对参数（接口说须复核时）', () => {
  async function openEdit(): Promise<HTMLElement> {
    setNsCheckMockReviewRequired(true)
    await open()
    await toTab('mis')
    return clickToOp(link('调整核对参数', rule()))
  }

  it('弹窗照原型：两个数、原因必填，提交复核', async () => {
    const dlg = await openEdit()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('调整申报核对的参数')
    expect(labels(dlg)).toEqual(['连续月数', '占比下限（%）', '原因'])
    expect(field(dlg, '连续月数').querySelector('input')!.value).toBe('3')
    expect(field(dlg, '占比下限（%）').querySelector('input')!.value).toBe('10')
    expect(text(field(dlg, '连续月数'))).toContain('连续多少个月不符才列入跟进')
    expect(text(field(dlg, '占比下限（%）'))).toContain('未申报大类的上传量占比不低于这个数才算')
    expect(tip(dlg)).toBe('参数没有数据支持，是初始值。调整须另一人复核。')
    expect(footer(dlg)).toEqual(['取消', '提交复核'])
    expect(button('提交复核', dlg).disabled).toBe(true)
  })

  it('只改了月数：只提交月数这一条；提交以后写明待复核，自己可以撤回，不能再调整', async () => {
    const dlg = await openEdit()
    await typeNumber(field(dlg, '连续月数'), 4)
    await type(areaOf(dlg, '原因'), '3 个月太短，季节性的品类会被误列')
    await click(button('提交复核', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(kit.calls.filter((c) => c.id === 'submitParamChange').map((c) => c.body)).toEqual([
      { paramType: 'PLATFORM_PARAM', objectKey: 'other.declarationCheckMonths', value: '4', reason: '3 个月太短，季节性的品类会被误列', effectiveMode: 'ON_APPROVAL' },
    ])
    expect(messages()).toContain('核对参数的调整已提交复核')
    await until(() => !!rule().querySelector('[data-role=pending-change]') && hasLink('撤回', rule()), '在途的调整')
    expect(text(rule().querySelector('[data-role=pending-change]'))).toBe(`待复核的调整：连续月数 4 个月（提交人 ${ME}）。 撤回`)
    expect(text(rule())).toContain('连续 3 个月上传了没有申报的大类')
    expect(editCheck().classList.contains('link-off')).toBe(true)
    expect(editCheck().title).toBe('已有在途的调整，处理完才能再提交')
    expect(hasLink('复核通过', rule())).toBe(false)
  })

  it('两个都改了：各提交一条', async () => {
    const dlg = await openEdit()
    await typeNumber(field(dlg, '连续月数'), 6)
    await typeNumber(field(dlg, '占比下限（%）'), 20)
    await type(areaOf(dlg, '原因'), '一起调')
    await click(button('提交复核', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(kit.calls.filter((c) => c.id === 'submitParamChange').map((c) => [(c.body as { objectKey: string }).objectKey, (c.body as { value: string }).value])).toEqual([
      ['other.declarationCheckMonths', '6'],
      ['other.declarationCheckSharePercent', '20'],
    ])
    await until(() => all('[data-role=pending-change]', rule()).length === 2, '两条在途的调整')
    expect(all('[data-role=pending-change]', rule()).map((p) => text(p).replace(/（.*$/, ''))).toEqual(['待复核的调整：连续月数 6 个月', '待复核的调整：占比下限 20%'])
  })

  it('两个都没改：提示，不提交', async () => {
    const dlg = await openEdit()
    await type(areaOf(dlg, '原因'), '没有改')
    await click(button('提交复核', dlg))
    expect(messages()).toContain('两个参数都没有改')
    expect(count('submitParamChange')).toBe(0)
    expect(opOpen()).toBe(true)
  })

  it('撤回自己提交的调整', async () => {
    const dlg = await openEdit()
    await typeNumber(field(dlg, '连续月数'), 4)
    await type(areaOf(dlg, '原因'), '试一下')
    await click(button('提交复核', dlg))
    await until(() => hasLink('撤回', rule()), '在途的调整')
    await click(link('撤回', rule()))
    expect(last('withdrawParamChange').path).toEqual({ changeId: NS_NEXT_CHANGE })
    expect(messages()).toContain('已撤回参数调整')
    await until(() => !rule().querySelector('[data-role=pending-change]'), '在途的调整消失')
    expect(editCheck().tagName).toBe('A')
  })

  it('别人提交的调整：可以复核通过或驳回；通过以后说明里的数跟着变', async () => {
    const dlg = await openEdit()
    await typeNumber(field(dlg, '连续月数'), 4)
    await type(areaOf(dlg, '原因'), '3 个月太短')
    await click(button('提交复核', dlg))
    await until(() => hasLink('撤回', rule()), '在途的调整')
    kit.wrapper!.unmount()
    kit.wrapper = null
    setNsParamMockSubmitter(NS_NEXT_CHANGE, OTHER)
    await open()
    await toTab('mis')
    await until(() => hasLink('复核通过', rule()), '在途的调整')
    expect(text(rule().querySelector('[data-role=pending-change]'))).toBe(`待复核的调整：连续月数 4 个月（提交人 ${OTHER}）。 复核通过 驳回`)
    expect(hasLink('撤回', rule())).toBe(false)
    const approve = await clickToOp(link('复核通过', rule()))
    expect(descriptionsOf(approve)).toMatchObject({ 改成: '4 个月', 生效: '复核通过后即生效', 原因: '3 个月太短' })
    expect(tip(approve)).toBe('复核通过后即生效。复核须由提交人以外的另一人完成。')
    await click(button('复核通过', approve))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('approveParamChange').path).toEqual({ changeId: NS_NEXT_CHANGE })
    expect(last('approveParamChange').body).toEqual({})
    expect(messages()).toContain('复核通过，已生效')
    await until(() => !rule().querySelector('[data-role=pending-change]'), '在途的调整消失')
    expect(text(rule())).toContain('连续 4 个月上传了没有申报的大类')
    expect(headers(pane('mis'))[2]).toBe('近 4 个月上传数据的大类分布')
  })
})

// ---------------------------------------------------------------- 按大类统计

describe('非钢材下游准入与申报核对：按大类统计', () => {
  it('两张表的表头照原型；数据没有接口，表里写明等什么，不编数，也没有“排入字典建设”', async () => {
    await open()
    const before = kit.calls.length
    const p = await toTab('stat')
    const waiting = '按大类统计（申报企业数、在传企业数、待映射积压）和待映射的原文品名要等数据接入（M2）有了上传数据以后才有，接口还没有。'
    expect(text(p.querySelector('.small.muted'))).toBe('下游各大类的申报企业数、在传企业数和待映射积压。非钢材品名字典先建哪些，按待映射积压排序（待确认 N-48）。')
    const stats = p.querySelector('[data-role=category-stats]')!
    expect(all('th', stats).map((th) => text(th))).toEqual(['大类', '计量', '申报经营的企业', '在传企业', '在传 / 申报', '待映射积压', '说明'])
    expect(all('tbody tr', stats).map((tr) => text(tr))).toEqual([waiting])
    expect(text(p.querySelector('.sub-h'))).toBe('非钢材待映射的原文品名按积压行数排序，作为非钢材品名字典建设的先后依据')
    const raw = p.querySelector<HTMLElement>('[data-role=raw-names]')!
    expect(headers(raw)).toEqual(['排序', '企业上传的品名原文', '积压', '上传企业', '常见的数量单位', '建议', '处理'])
    expect(emptyText(raw)).toBe(waiting)
    expect(buttons(p)).toEqual([])
    expect(text(p)).not.toContain('数字为示例')
    expect(kit.calls.length).toBe(before)
  })
})

// ---------------------------------------------------------------- 非钢材规模档

const band = (): HTMLElement => pane('band').querySelector<HTMLElement>('[data-role=band]')!
const boxes = (): string[] => all('.band-row .box', band()).map((b) => text(b))
const history = (): string[][] => all('[data-role=band-history] tbody tr', band()).map((tr) => all('td', tr).map((td) => text(td)))
const pending = (): string => text(band().querySelector('[data-role=pending-change]'))
const editBand = (): HTMLButtonElement => button('调整档位', band())

async function openBand(roles: Parameters<typeof open>[0] = ['OP_OPERATOR']): Promise<void> {
  await open(roles)
  await toTab('band')
  await until(() => !!band().querySelector('.band-row, .empty-block'), '规模档取到')
}

async function openBandEdit(): Promise<HTMLElement> {
  await openBand()
  return clickToOp(editBand())
}

describe('非钢材下游准入与申报核对：非钢材规模档', () => {
  it('点到这个页签才取；取的是参数中心里 NS_SCALE_BAND 这个对象、它的版本和变更记录', async () => {
    await open()
    expect(count('getParamObject')).toBe(0)
    await toTab('band')
    await until(() => !!band().querySelector('.band-row'), '规模档取到')
    expect(last('getParamObject').query).toEqual(BAND)
    expect(last('listParamVersions').query).toEqual(BAND)
    expect(last('listParamChanges').query).toEqual({ ...BAND, pageSize: 100 })
    expect(count('listParamChangeTypes')).toBe(1)
  })

  it('当前档位：四档的写法照原型，版本和生效日；每档的申报企业数没有接口，写“—”', async () => {
    await openBand()
    expect(text(band().querySelector('.row.between span'))).toBe('当前档位档位为示例，待确认 N-83版本 NSB-2026.11 · 2026-11-18 生效')
    expect(boxes()).toEqual(['第 1 档500 万元以下申报企业 — 家', '第 2 档500–2000 万元申报企业 — 家', '第 3 档2000 万–1 亿元申报企业 — 家', '第 4 档1 亿元以上申报企业 — 家'])
    expect(band().querySelector<HTMLElement>('.band-row em')!.title).toBe('各档的申报企业数等后端提供统计接口')
    expect(editBand().disabled).toBe(false)
    expect(band().querySelector('[data-role=pending-change]')).toBeNull()
  })

  it('三段说明照原型', async () => {
    await openBand()
    const box = text(band().querySelector('.tip-box.blue'))
    expect(box).toContain('为什么按年销售额：非钢材品名多、单位不一（个、套、片、米），不能像钢材那样用一个吨位区间表示规模，所以由企业按年销售额区间自己申报（DN-130，推断）。')
    expect(box).toContain('局限：平台不采集非钢材的价格，无法用上传数据核对企业申报的销售额档位。这个档位只用于名录筛选和匿名画像，不参与聚合。')
    expect(box).toContain('调整的影响：档位调整后，已申报的企业按新分界重新归档；分界落在原档位中间、无法自动归档的，提示企业重新选择。上游名录的非钢材规模筛选项随之变化。')
  })

  it('档位调整记录：版本、档位、生效日、提交和复核的人', async () => {
    await openBand()
    expect(text(band().querySelector('.sub-h'))).toBe('档位调整记录')
    expect(all('[data-role=band-history] th', band()).map((th) => text(th))).toEqual(['版本', '档位', '生效日', '提交 / 复核'])
    expect(history()).toEqual([['NSB-2026.11', BANDS_NOW, '2026-11-18', `${ME} / ${OTHER}`]])
  })

  it('变更记录取不到：提交和复核的人写“—”，别的照常', async () => {
    kit.fault = { code: 5001, operationId: 'listParamChanges' }
    await openBand()
    expect(history()).toEqual([['NSB-2026.11', BANDS_NOW, '2026-11-18', '—']])
    expect(kit.errors).toEqual([])
  })

  it('从来没有调整过（真实环境刚装好）：写“初始值，还没有调整过”', async () => {
    clearNsBandMockVersions()
    await openBand()
    expect(text(band().querySelector('.row.between span'))).toBe('当前档位档位为示例，待确认 N-83初始值，还没有调整过')
    expect(boxes()).toHaveLength(4)
    expect(history()).toEqual([['还没有调整过，用的是初始值']])
  })

  it('取不到：说明没有取到，可以重新加载', async () => {
    kit.fault = { code: 5001, operationId: 'getParamObject' }
    await openBand()
    expect(text(band().querySelector('.empty-block'))).toBe('非钢材规模档没有取到，请稍后重试。重新加载')
    expect(kit.errors.map((e) => e.code)).toEqual([5001])
    kit.fault = null
    await click(button('重新加载', band()))
    await until(() => !!band().querySelector('.band-row'), '规模档取到')
    expect(boxes()).toHaveLength(4)
  })

  it('分界值读不出来：原样显示接口给的写法，不能在这里调整', async () => {
    kit.override = (req) => (req.operationId === 'getParamObject' ? { ...BAND, objectName: '规模档（非钢材）分界值', versionNo: 1, value: 'oops', valueLabel: '分界值（万元）：oops' } : undefined)
    await openBand()
    expect(boxes()).toEqual([])
    expect(text(band())).toContain('现行的分界值读不出来：分界值（万元）：oops')
    expect(editBand().disabled).toBe(true)
    expect(editBand().title).toBe('现行的分界值读不出来，不能在这里调整')
  })

  it('调整档位的弹窗照原型：三个分界值、生效日期（默认 7 天以后）、原因', async () => {
    const dlg = await openBandEdit()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('调整非钢材规模档')
    expect(desc(dlg)).toBe('四档由三个分界值决定，单位是万元（年销售额）。')
    expect(labels(dlg)).toEqual(['第 1、2 档的分界', '第 2、3 档的分界', '第 3、4 档的分界', '生效日期', '原因'])
    expect(all('.el-input-number input', dlg).map((i) => (i as HTMLInputElement).value)).toEqual(['500', '2000', '10000'])
    expect(kit.wrapper!.findAllComponents(ElDatePicker).find((d) => dlg.contains(d.element))!.props('modelValue')).toBe('2026-12-01')
    expect(areaOf(dlg, '原因').placeholder).toBe('如：第 1 档企业占比过高，区分度不够')
    expect(tip(dlg)).toBe('调整后已申报的企业按新分界重新归档；无法自动归档的提示企业重新选择。上游名录的规模筛选项随之变化。')
    expect(footer(dlg)).toEqual(['取消', '提交复核'])
    expect(button('提交复核', dlg).disabled).toBe(true)
  })

  it('提交：送 JSON 数组、指定生效日期零点；提交以后写明待复核，自己可以撤回，不能再调整', async () => {
    const dlg = await openBandEdit()
    await typeNumber(field(dlg, '第 1、2 档的分界'), 300)
    await typeNumber(field(dlg, '第 2、3 档的分界'), 1000)
    await typeNumber(field(dlg, '第 3、4 档的分界'), 5000)
    await type(areaOf(dlg, '原因'), ' 第 1 档企业占比过高，区分度不够 ')
    await click(button('提交复核', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('submitParamChange').body).toEqual({ ...BAND, value: '[300,1000,5000]', reason: '第 1 档企业占比过高，区分度不够', effectiveMode: 'AT_TIME', effectiveAt: '2026-12-01T00:00:00+08:00' })
    expect(messages()).toContain('档位调整已提交复核')
    await until(() => hasLink('撤回', band()), '在途的调整')
    expect(pending()).toBe(`待复核的调整：${BANDS_NEXT}，2026-12-01 生效（提交人 ${ME}）。 撤回`)
    expect(boxes()[0]).toBe('第 1 档500 万元以下申报企业 — 家')
    expect(editBand().disabled).toBe(true)
    expect(editBand().title).toBe('已有一条在途的调整，处理完才能再提交')
    expect(hasLink('复核通过', band())).toBe(false)
  })

  it('分界值不是从小到大、没有改、生效日期不晚于今天：提示，不提交', async () => {
    const dlg = await openBandEdit()
    await type(areaOf(dlg, '原因'), '试一下')
    await click(button('提交复核', dlg))
    expect(messages()).toContain('分界值没有改')
    await typeNumber(field(dlg, '第 1、2 档的分界'), 2000)
    await click(button('提交复核', dlg))
    expect(messages()).toContain('三个分界值要从小到大')
    await typeNumber(field(dlg, '第 1、2 档的分界'), 300)
    kit.wrapper!.findAllComponents(ElDatePicker).find((d) => dlg.contains(d.element))!.vm.$emit('update:modelValue', '2026-11-24')
    await settle(2)
    await click(button('提交复核', dlg))
    expect(messages()).toContain('生效日期要晚于今天')
    expect(count('submitParamChange')).toBe(0)
    expect(opOpen()).toBe(true)
    kit.wrapper!.findAllComponents(ElDatePicker).find((d) => dlg.contains(d.element))!.vm.$emit('update:modelValue', '2026-11-25')
    await settle(2)
    await click(button('提交复核', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect((last('submitParamChange').body as { effectiveAt: string }).effectiveAt).toBe('2026-11-25T00:00:00+08:00')
  })

  it('后端拒绝（已有在途的变更 3531）：弹窗留着', async () => {
    const dlg = await openBandEdit()
    kit.override = (req) => (req.operationId === 'submitParamChange' ? bizError(3531, '这个参数已有一条在途的变更，请先处理完再提交新的') : undefined)
    await typeNumber(field(dlg, '第 1、2 档的分界'), 300)
    await type(areaOf(dlg, '原因'), '试一下')
    await click(button('提交复核', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([3531])
    expect(opOpen()).toBe(true)
  })

  it('撤回自己提交的调整', async () => {
    withNsBandMockChange()
    await openBand()
    await until(() => hasLink('撤回', band()), '在途的调整')
    expect(pending()).toBe(`待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${ME}）。 撤回`)
    await click(link('撤回', band()))
    expect(last('withdrawParamChange').path).toEqual({ changeId: NS_NEXT_CHANGE })
    expect(messages()).toContain('已撤回档位调整')
    await until(() => !band().querySelector('[data-role=pending-change]'), '在途的调整消失')
    expect(editBand().disabled).toBe(false)
  })

  it('别人提交的调整：复核通过以后等生效日期，写明提交人和复核人，可以申请撤销', async () => {
    withNsBandMockChange(OTHER)
    await openBand()
    await until(() => hasLink('复核通过', band()), '在途的调整')
    expect(pending()).toBe(`待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}）。 复核通过 驳回`)
    expect(hasLink('撤回', band())).toBe(false)
    const dlg = await clickToOp(link('复核通过', band()))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('复核通过')
    expect(descriptionsOf(dlg)).toEqual({
      变更: expect.stringMatching(/^规模档（非钢材）分界值（NSB-\d{8}-\d{2}）$/),
      改成: BANDS_NEXT,
      生效: '2026-12-24 生效',
      提交: `${OTHER} · 2026-11-24 14:30`,
      原因: '第 1 档企业占比过高，区分度不够',
    })
    expect(areaOf(dlg, '复核意见').placeholder).toBe('可不填，留痕')
    expect(tip(dlg)).toBe('复核通过后等到生效日期启用，生效前可以撤销。复核须由提交人以外的另一人完成。')
    expect(footer(dlg)).toEqual(['取消', '复核通过'])
    await type(areaOf(dlg, '复核意见'), '同意')
    await click(button('复核通过', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('approveParamChange').path).toEqual({ changeId: NS_NEXT_CHANGE })
    expect(last('approveParamChange').body).toEqual({ comment: '同意' })
    expect(messages()).toContain('复核通过，新档位将按生效日期启用')
    await until(() => hasLink('申请撤销', band()), '待生效')
    expect(pending()).toBe(`待生效的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。 申请撤销`)
    expect(hasLink('生效前撤销', band())).toBe(false)
    expect(boxes()[0]).toBe('第 1 档500 万元以下申报企业 — 家')
    expect(editBand().disabled).toBe(true)
  })

  it('驳回别人提交的调整：意见必填', async () => {
    withNsBandMockChange(OTHER)
    await openBand()
    await until(() => hasLink('驳回', band()), '在途的调整')
    const dlg = await clickToOp(link('驳回', band()))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('驳回变更')
    expect(footer(dlg)).toEqual(['取消', '驳回'])
    expect(button('驳回', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：驳回意见')
    await type(areaOf(dlg, '驳回意见'), '分界值的依据不充分。')
    await click(button('驳回', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('rejectParamChange').path).toEqual({ changeId: NS_NEXT_CHANGE })
    expect(last('rejectParamChange').body).toEqual({ comment: '分界值的依据不充分。' })
    expect(messages()).toContain('已驳回')
    await until(() => !band().querySelector('[data-role=pending-change]'), '在途的调整消失')
    expect(editBand().disabled).toBe(false)
    expect(history()).toHaveLength(1)
  })

  it('申请撤销待生效的调整：原因必填，写明另一人复核通过才算撤销；申请以后是撤销待复核，仍在途，申请人自己不能复核', async () => {
    withNsBandMockPendingEffective()
    await openBand()
    await until(() => hasLink('申请撤销', band()), '待生效')
    const dlg = await clickToOp(link('申请撤销', band()))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('申请生效前撤销')
    expect(Object.keys(descriptionsOf(dlg))).toEqual(['变更', '改成', '生效', '提交', '原因'])
    expect(tip(dlg)).toBe('另一人复核通过才算撤销，复核以前仍按原定时间生效。撤销以后这条变更作废，现行的取值不变。')
    expect(footer(dlg)).toEqual(['取消', '申请撤销'])
    expect(button('申请撤销', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：撤销原因')
    await type(areaOf(dlg, '撤销原因'), ' 分界值还要再核一遍，先撤销。 ')
    await click(button('申请撤销', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('cancelParamChange').path).toEqual({ changeId: NS_NEXT_CHANGE })
    expect(last('cancelParamChange').body).toEqual({ reason: '分界值还要再核一遍，先撤销。' })
    expect(messages()).toContain('已申请撤销，等另一人复核；复核以前仍按原定时间生效')
    expect(messages()).not.toContain('已撤销，现行的取值不变')
    await until(() => pending().startsWith('撤销待复核'), '撤销待复核')
    expect(pending()).toBe(`撤销待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。${ME} 已申请撤销，等另一人复核；复核以前仍按原定时间生效。`)
    expect(all('a', band())).toHaveLength(0)
    expect(boxes()[0]).toBe('第 1 档500 万元以下申报企业 — 家')
    expect(editBand().disabled).toBe(true)
    expect(editBand().title).toBe('已有一条在途的调整，它的撤销申请在等另一人复核，撤销复核通过以后才能再提交')
  })

  it('别人申请的撤销：复核通过撤销，意见可不填；通过以后变更才算撤销，现行的档位不变，可以再调整', async () => {
    withNsBandMockCancelRequest(OTHER)
    await openBand()
    await until(() => hasLink('复核通过撤销', band()), '撤销待复核')
    expect(pending()).toBe(`撤销待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。${OTHER} 已申请撤销，等另一人复核；复核以前仍按原定时间生效。 复核通过撤销 驳回撤销`)
    expect(hasLink('申请撤销', band())).toBe(false)
    expect(editBand().disabled).toBe(true)
    const dlg = await clickToOp(link('复核通过撤销', band()))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('复核通过撤销')
    expect(descriptionsOf(dlg)).toEqual({
      变更: expect.stringMatching(/^规模档（非钢材）分界值（NSB-\d{8}-\d{2}）$/),
      改成: BANDS_NEXT,
      生效: '2026-12-24 生效',
      提交: `${OTHER} · 2026-11-24 14:30`,
      原因: '第 1 档企业占比过高，区分度不够',
      申请撤销: `${OTHER} · 2026-11-24 14:30`,
      撤销原因: '分界值还要再核一遍，先撤销。',
    })
    expect(areaOf(dlg, '复核意见').placeholder).toBe('可不填，留痕')
    expect(tip(dlg)).toBe('复核通过以后这条变更作废，现行的取值不变。复核须由申请撤销的人以外的另一人完成。')
    expect(footer(dlg)).toEqual(['取消', '复核通过撤销'])
    expect(button('复核通过撤销', dlg).disabled).toBe(false)
    await click(button('复核通过撤销', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('approveParamChangeCancel').path).toEqual({ changeId: NS_NEXT_CHANGE })
    expect(last('approveParamChangeCancel').body).toEqual({})
    expect(messages()).toContain('已复核通过撤销，现行的取值不变')
    await until(() => !band().querySelector('[data-role=pending-change]'), '在途的调整消失')
    expect(boxes()[0]).toBe('第 1 档500 万元以下申报企业 — 家')
    expect(editBand().disabled).toBe(false)
    expect(history()).toHaveLength(1)
  })

  it('复核通过撤销时填了意见：一起送', async () => {
    withNsBandMockCancelRequest(OTHER)
    await openBand()
    await until(() => hasLink('复核通过撤销', band()), '撤销待复核')
    const dlg = await clickToOp(link('复核通过撤销', band()))
    await type(areaOf(dlg, '复核意见'), ' 同意撤销 ')
    await click(button('复核通过撤销', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('approveParamChangeCancel').body).toEqual({ comment: '同意撤销' })
  })

  it('别人申请的撤销：驳回撤销，意见必填；驳回以后回到待生效，仍然不能再调整，可以再申请撤销', async () => {
    withNsBandMockCancelRequest(OTHER)
    await openBand()
    await until(() => hasLink('驳回撤销', band()), '撤销待复核')
    const dlg = await clickToOp(link('驳回撤销', band()))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('驳回撤销')
    expect(descriptionsOf(dlg)).toMatchObject({ 申请撤销: `${OTHER} · 2026-11-24 14:30`, 撤销原因: '分界值还要再核一遍，先撤销。' })
    expect(tip(dlg)).toBe('驳回以后这条变更回到待生效，仍按原定时间生效；以后可以再次申请撤销。')
    expect(footer(dlg)).toEqual(['取消', '驳回撤销'])
    expect(button('驳回撤销', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：驳回意见')
    await type(areaOf(dlg, '驳回意见'), '新档位已经和业务方对过，按原定时间生效。')
    await click(button('驳回撤销', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('rejectParamChangeCancel').path).toEqual({ changeId: NS_NEXT_CHANGE })
    expect(last('rejectParamChangeCancel').body).toEqual({ comment: '新档位已经和业务方对过，按原定时间生效。' })
    expect(messages()).toContain('已驳回撤销，变更仍按原定时间生效')
    await until(() => hasLink('申请撤销', band()), '回到待生效')
    expect(pending()).toBe(`待生效的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。撤销申请已被 ${ME} 驳回，仍按原定时间生效。 申请撤销`)
    expect(hasLink('复核通过撤销', band())).toBe(false)
    expect(editBand().disabled).toBe(true)
    expect(editBand().title).toBe('已有一条在途的调整，处理完才能再提交')
    const again = await clickToOp(link('申请撤销', band()))
    expect(descriptionsOf(again)).toMatchObject({ 上次申请撤销: `${OTHER} 申请，${ME} 驳回：新档位已经和业务方对过，按原定时间生效。` })
    await type(areaOf(again, '撤销原因'), '还是要撤')
    await click(button('申请撤销', again))
    await until(() => pending().startsWith('撤销待复核'), '又是撤销待复核')
    expect(pending()).toContain(`${ME} 已申请撤销，等另一人复核`)
    expect(all('a', band())).toHaveLength(0)
  })

  it.each([
    ['approveParamChangeCancel', '复核通过撤销'],
    ['rejectParamChangeCancel', '驳回撤销'],
  ])('复核撤销被后端拒绝（申请人不能复核自己的撤销申请 1530，%s）：弹窗留着，变更还是撤销待复核', async (operationId, label) => {
    withNsBandMockCancelRequest(OTHER)
    await openBand()
    await until(() => hasLink(label, band()), '撤销待复核')
    const dlg = await clickToOp(link(label, band()))
    if (label === '驳回撤销') await type(areaOf(dlg, '驳回意见'), '不同意')
    kit.override = (req) => (req.operationId === operationId ? bizError(1530, '申请撤销的人不能复核自己提出的撤销申请，要由另一人复核', 403) : undefined)
    await click(button(label, dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([1530])
    expect(opOpen()).toBe(true)
    expect(pending()).toContain('撤销待复核的调整')
  })

  it('撤销待复核，变更的详情取不到：照样写明复核以前仍按原定时间生效，不给操作', async () => {
    withNsBandMockCancelRequest(OTHER)
    kit.fault = { code: 5001, operationId: 'getParamChange' }
    await openBand()
    await settle()
    expect(pending()).toBe(`撤销待复核的调整：${BANDS_NEXT}，2026-12-24 生效。已申请撤销，等另一人复核；复核以前仍按原定时间生效。`)
    expect(all('a', band())).toHaveLength(0)
    expect(editBand().disabled).toBe(true)
  })

  it.each([['OP_MASTER' as const], ['OP_QUALITY' as const]])('%s 只能看：撤销待复核的调整没有操作', async (role) => {
    withNsBandMockCancelRequest(OTHER)
    await openBand([role])
    await settle()
    expect(pending()).toBe(`撤销待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。${OTHER} 已申请撤销，等另一人复核；复核以前仍按原定时间生效。`)
    expect(all('a', band())).toHaveLength(0)
  })

  it('不须复核的变更（核对阈值）待生效时还是一个人“生效前撤销”，不用申请', async () => {
    const submitted = await callMock(mocks, 'submitParamChange', { body: { paramType: 'PLATFORM_PARAM', objectKey: 'other.declarationCheckMonths', value: '4', reason: '试一下', effectiveMode: 'AT_TIME', effectiveAt: nsMockDayAfter(30) } })
    expect(submitted.body).toMatchObject({ code: 0, data: { change: { status: 'PENDING_EFFECTIVE', reviewRequired: false } } })
    await open()
    await toTab('mis')
    await until(() => hasLink('生效前撤销', rule()), '待生效')
    expect(hasLink('申请撤销', rule())).toBe(false)
    const dlg = await clickToOp(link('生效前撤销', rule()))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('生效前撤销')
    expect(tip(dlg)).toBe('撤销以后这条变更作废，现行的取值不变。')
    expect(footer(dlg)).toEqual(['取消', '撤销'])
    expect(button('撤销', dlg).disabled).toBe(true)
    await type(areaOf(dlg, '撤销原因'), '先不调了')
    await click(button('撤销', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('cancelParamChange').body).toEqual({ reason: '先不调了' })
    expect(messages()).toContain('已撤销，现行的取值不变')
    await until(() => !rule().querySelector('[data-role=pending-change]'), '在途的调整消失')
  })

  it('复核被后端拒绝（提交人不能复核自己的 1530）：弹窗留着', async () => {
    withNsBandMockChange(OTHER)
    await openBand()
    await until(() => hasLink('复核通过', band()), '在途的调整')
    const dlg = await clickToOp(link('复核通过', band()))
    kit.override = (req) => (req.operationId === 'approveParamChange' ? bizError(1530, '提交人不能复核自己提交的变更', 403) : undefined)
    await click(button('复核通过', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([1530])
    expect(opOpen()).toBe(true)
  })

  it('变更的详情取不到：只写在途的内容，不给操作', async () => {
    withNsBandMockChange(OTHER)
    kit.fault = { code: 5001, operationId: 'getParamChange' }
    await openBand()
    await settle()
    expect(pending()).toBe(`待复核的调整：${BANDS_NEXT}，2026-12-24 生效。`)
    expect(all('a', band())).toHaveLength(0)
    expect(kit.errors).toEqual([])
  })

  it.each([['OP_MASTER' as const], ['OP_QUALITY' as const]])('%s 只能看：不能调整，在途的调整没有操作', async (role) => {
    withNsBandMockChange(OTHER)
    await openBand([role])
    await settle()
    expect(editBand().disabled).toBe(true)
    expect(editBand().title).toBe('当前角色只能查看')
    expect(pending()).toBe(`待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}）。`)
    expect(all('a', band())).toHaveLength(0)
  })

  it('接口说这个类型当前的人不能提交：不能调整', async () => {
    kit.override = async (req) => {
      if (req.operationId !== 'listParamChangeTypes') return undefined
      const list = (await kit.passthrough(req)) as { paramType: string; canSubmit: boolean }[]
      return list.map((t) => (t.paramType === 'NS_SCALE_BAND' ? { ...t, canSubmit: false } : t))
    }
    await openBand()
    expect(editBand().disabled).toBe(true)
    expect(editBand().title).toBe('当前角色只能查看')
  })
})
