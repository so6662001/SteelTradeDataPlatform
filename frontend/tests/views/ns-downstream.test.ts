/* PG-O05 非钢材下游准入与申报核对：标题区、指标卡、页签、“准入审核”和“意向登记”两个页签、各角色能做什么，
 * 以及空数据、加载中、出错几种状态。另外三个页签在 ns-downstream.tabs.test.ts。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路）。 */
import { ElSelect } from 'element-plus'
import { DOMWrapper } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { AdmissionListItem, AdmissionListPage } from '@/api/sdp-biz-api'
import {
  all,
  applicants,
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
  hasField,
  headers,
  kit,
  last,
  messages,
  open,
  opDialog,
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
  until,
  useKit,
} from './ns-downstream.kit'

useKit()

const ID = (i: number): string => String(7400000000000000001n + BigInt(i))
const footer = (dlg: HTMLElement): string[] => buttons(dlg.querySelector('.el-dialog__footer')!)
const tip = (dlg: HTMLElement): string => text(dlg.querySelector('.el-dialog__body .tip-box'))
const desc = (dlg: HTMLElement): string => text(dlg.querySelector('.op-desc'))
const appRows = (): string[][] => rows(pane('app'))

/** 从“准入审核”打开一家企业的申请（点这一行操作列的第一个按钮：审核或查看） */
async function openRow(name: string): Promise<HTMLElement> {
  return clickToOp(all('button', rowOf(pane('app'), name))[0])
}

/** 把一份申请审成某个结论（走页面） */
async function conclude(name: string, label: string): Promise<void> {
  const dlg = await openRow(name)
  await pick(dlg, label)
  await click(button('提交结论', dlg))
  await until(() => !opOpen(), '弹窗关掉')
}

describe('非钢材下游准入与申报核对：页面', () => {
  it('标题区的说明和两个按钮；“登记意向”没有接口，灰着并说明等什么', async () => {
    await open()
    expect(text(document.querySelector('.stp-page-head p'))).toBe(
      '下游准入已扩大到非钢材品类的经销商。这里审核它们的准入，登记暂时不能接入的意向，跟进经营大类申报与上传数据不符的企业，按大类看申报、在传和待映射的情况，并配置非钢材的规模档。',
    )
    const head = document.querySelector('.stp-page-head')!
    expect(buttons(head)).toEqual(['品类受理范围', '登记意向'])
    const add = button('登记意向', head)
    expect(add.disabled).toBe(true)
    expect(add.title).toContain('运营手工登记意向的接口后端还没有做')
  })

  it('“品类受理范围”去全品类主数据工作台', async () => {
    await open()
    await click(button('品类受理范围'))
    await until(() => kit.router!.currentRoute.value.path !== '/admin/ns-downstream', '跳转')
    expect(kit.router!.currentRoute.value.path).toBe('/admin/master-category')
  })

  it('五张指标卡：待审核、登记意向、申报不符按取到的数据算；没有接口的两张写“—”', async () => {
    await open()
    expect(statCards()).toEqual([
      { label: '经营非钢材的下游企业', value: '—家', foot: '只经营非钢材 —两类都经营 —' },
      { label: '待审核的准入申请', value: '4家', foot: '全部申请 6 份' },
      { label: '登记意向', value: '1家', foot: '已通知 0' },
      { label: '申报与上传不符', value: '3家', foot: '待跟进 2已提醒 1' },
      { label: '非钢材待映射积压', value: '—万行', foot: '等数据接入以后才有' },
    ])
  })

  it('接口都取不到：指标卡都写“—”，页签上没有红点', async () => {
    kit.fault = { code: 5001 }
    await open()
    expect(statCards().map((c) => [c.value, c.foot])).toEqual([
      ['—家', '只经营非钢材 —两类都经营 —'],
      ['—家', '全部申请 — 份'],
      ['—家', '已通知 —'],
      ['—家', '待跟进 —已提醒 —'],
      ['—万行', '等数据接入以后才有'],
    ])
    expect(tabBadge('app')).toBe('')
    expect(tabBadge('mis')).toBe('')
  })

  it('五个页签；“准入审核”上是待审核的份数，“申报核对”上是待跟进的家数', async () => {
    await open()
    expect(all('.el-tabs__item').map((t) => text(t))).toEqual(['准入审核4', '意向登记', '申报核对2', '按大类统计', '非钢材规模档'])
    expect(tabBadge('app')).toBe('4')
    expect(tabBadge('mis')).toBe('2')
    expect(document.querySelector('.el-tabs__item.is-active')!.id).toBe('tab-app')
  })

  it('带 ?tab=intent 直接到“意向登记”；不认识的回到第一个', async () => {
    await open(['OP_OPERATOR'], '/admin/ns-downstream?tab=intent')
    expect(document.querySelector('.el-tabs__item.is-active')!.id).toBe('tab-intent')
    kit.wrapper!.unmount()
    kit.wrapper = null
    await open(['OP_OPERATOR'], '/admin/ns-downstream?tab=nope')
    expect(document.querySelector('.el-tabs__item.is-active')!.id).toBe('tab-app')
  })

  it('申请一页 100 份、按游标取，最多取 5 页；取不完时表下面和指标卡上都说明', async () => {
    kit.override = async (req) => {
      if (req.operationId !== 'listAdminAdmissions') return undefined
      const page = (await kit.passthrough({ ...req, query: {} })) as AdmissionListPage
      const from = Number((req.query as { cursor?: string }).cursor ?? 0)
      /* 每页只回两份（都接着下一页），省得在 jsdom 里画 500 行 */
      const items: AdmissionListItem[] = page.items.slice(0, 2).map((a, i) => ({ ...a, applicationId: String(BigInt(a.applicationId) + BigInt(from + i * 10 + 1000)) }))
      return { items, nextCursor: String(from + 100) }
    }
    await open()
    expect(kit.calls.filter((c) => c.id === 'listAdminAdmissions').map((c) => c.query)).toEqual([
      { pageSize: 100 },
      { cursor: '100', pageSize: 100 },
      { cursor: '200', pageSize: 100 },
      { cursor: '300', pageSize: 100 },
      { cursor: '400', pageSize: 100 },
    ])
    expect(appRows()).toHaveLength(10)
    expect(text(pane('app').querySelector('.more-note'))).toBe('申请太多，这里只列出最近的 500 份；指标卡和页签上的数也只按这些算。')
    expect(statCards()[1].foot).toBe('全部申请 10 份')
  })

  it('取得完的时候不说“申请太多”', async () => {
    await open()
    expect(count('listAdminAdmissions')).toBe(1)
    expect(pane('app').querySelector('.more-note')).toBeNull()
  })
})

describe('非钢材下游准入与申报核对：准入审核', () => {
  it('上面是准入口径和三条推断，照原型', async () => {
    await open()
    const box = pane('app').querySelector('.tip-box')!
    expect(text(box)).toContain('准入口径（AUTH-14）：下游是经营平台受理品类的贸易、经销企业，钢材和非钢材都可以，只经营非钢材的经销商也可以接入。以下三点是推断，待业务方确认（N-82）：')
    expect(all('li', box).map((li) => text(li))).toEqual([
      '准入条件与经营钢材的经销企业相同：通过货袋子企业认证并签署《数据授权协议》，不另加材料。',
      '申报的经营大类至少有一个在受理范围内。全部不在受理范围内的暂不接入，登记意向，受理范围扩大后通知。',
      '加工企业、终端用户能不能以下游身份接入，业务方没有说，这里先不通过，标为“暂缓”。',
    ])
  })

  it('八列，表头照原型', async () => {
    await open()
    expect(headers(pane('app'))).toEqual(['申请', '企业', '申报的经营大类', '规模档', '企业认证', '授权协议', '状态', '操作'])
  })

  it('六份申请：各列怎么写', async () => {
    await open()
    const names = applicants()
    expect(appRows()).toEqual([
      [`${ID(0)}2026-11-24 09:30`, `${names[0]}— · 钢材和非钢材都经营`, '建筑钢材配套辅材全部在受理范围内', '', '已通过', '已签署', '待审核', '审核'],
      [`${ID(1)}2026-11-23 09:30`, `${names[1]}— · 只经营非钢材`, '配套辅材五金工具部分不在受理范围内，只接收范围内的', '', '已通过', '已签署', '待审核', '审核'],
      [`${ID(2)}2026-11-22 09:30`, `${names[2]}— · 只经营非钢材`, '水泥砂石全部不在受理范围内', '', '已通过', '未签署', '待审核', '审核'],
      [`${ID(3)}2026-11-21 09:30`, `${names[3]}— · 加工企业`, '中厚板全部在受理范围内', '', '已通过', '已签署', '待审核', '审核'],
      [`${ID(4)}2026-11-20 09:30`, `${names[4]}— · 只经营钢材`, '管材全部在受理范围内', '', '未通过', '已签署', '已退回2026-11-24 退回，等企业补充', '查看'],
      [`${ID(5)}2026-11-19 09:30`, `${names[5]}— · 只经营非钢材`, '电线电缆全部不在受理范围内', '', '已通过', '已签署', '已登记意向已转入意向登记', '查看'],
    ])
  })

  it('大类的标签：受理的非钢材是绿的，不受理的是虚线灰的，第一个是主营', async () => {
    await open()
    const tags = (name: string): string[] => all('.c-tag', rowOf(pane('app'), name)).map((t) => `${text(t)}:${Array.from(t.classList).filter((c) => c !== 'c-tag' && !c.startsWith('el-')).join('.')}`)
    const names = applicants()
    expect(tags(names[0])).toEqual(['建筑钢材:main', '配套辅材:ns'])
    expect(tags(names[1])).toEqual(['配套辅材:ns.main', '五金工具:no'])
    expect(tags(names[2])).toEqual(['水泥:no.main', '砂石:no'])
  })

  it('所在地写行政区划的名称（县级的落到地级），规模档钢材的写成文字、非钢材的显示编码', async () => {
    kit.override = async (req) => {
      if (req.operationId === 'listRegions') {
        return {
          items: [
            { regionCode: '320000', name: '江苏省', fullName: '江苏省', level: 'PROVINCE', status: 'ENABLED' },
            { regionCode: '320200', name: '无锡市', fullName: '江苏省 · 无锡市', level: 'CITY', parentCode: '320000', status: 'ENABLED' },
          ],
        }
      }
      if (req.operationId !== 'listAdminAdmissions') return undefined
      const page = (await kit.passthrough(req)) as AdmissionListPage
      page.items[0] = { ...page.items[0], regionCode: '320200', steelScaleTier: 'FROM_5_TO_20', nonSteelScaleTier: 'NS_TIER_2' }
      page.items[1] = { ...page.items[1], regionCode: '320282', steelScaleTier: 'TIER_X' }
      page.items[2] = { ...page.items[2], regionCode: '999999' }
      return page
    }
    await open()
    const names = applicants()
    const got = appRows()
    expect(got[0][1]).toBe(`${names[0]}江苏省 · 无锡市 · 钢材和非钢材都经营`)
    expect(got[1][1]).toBe(`${names[1]}江苏省 · 无锡市 · 只经营非钢材`)
    expect(got[2][1]).toBe(`${names[2]}999999 · 只经营非钢材`)
    expect(got[0][3]).toBe('非钢材 NS_TIER_2钢材 5–20 万吨')
    expect(got[1][3]).toBe('钢材 TIER_X')
    expect(rowOf(pane('app'), names[0]).querySelectorAll('td')[3].querySelectorAll('br')).toHaveLength(1)
  })

  it('行政区划没有权限取（数据质量专员）：不弹提示，所在地显示代码', async () => {
    kit.override = async (req) => {
      if (req.operationId === 'listRegions') return bizError(1102, '没有权限执行这个操作', 403)
      if (req.operationId !== 'listAdminAdmissions') return undefined
      const page = (await kit.passthrough(req)) as AdmissionListPage
      page.items[0] = { ...page.items[0], regionCode: '320200' }
      return page
    }
    await open(['OP_QUALITY'])
    expect(last('listRegions').query).toEqual({})
    expect(kit.errors).toEqual([])
    expect(appRows()[0][1]).toBe(`${applicants()[0]}320200 · 钢材和非钢材都经营`)
  })

  it('一份申请都没有：写“还没有准入申请”', async () => {
    kit.override = (req) => (req.operationId === 'listAdminAdmissions' ? { items: [] } : undefined)
    await open()
    expect(emptyText(pane('app'))).toBe('还没有准入申请')
    expect(statCards()[1]).toEqual({ label: '待审核的准入申请', value: '0家', foot: '全部申请 0 份' })
  })

  it('列表取不到：说明没有取到，可以重新加载', async () => {
    kit.fault = { code: 5001, operationId: 'listAdminAdmissions' }
    await open()
    expect(emptyText(pane('app'))).toBe('准入申请没有取到')
    expect(text(pane('app').querySelector('.more-note'))).toBe('准入申请没有取到，请稍后重试。重新加载')
    expect(kit.errors.map((e) => e.code)).toContain(5001)
    expect(statCards()[1].value).toBe('—家')
    kit.fault = null
    await click(button('重新加载', pane('app')))
    expect(appRows()).toHaveLength(6)
    expect(pane('app').querySelector('.more-note')).toBeNull()
    expect(statCards()[1].value).toBe('4家')
  })

  it('还在取的时候表上转圈，不显示“还没有准入申请”', async () => {
    kit.delay = 300
    await open()
    /* jsdom 里收起的动画走不完，转圈的那一层收起以后还留在页面上（带着 leave 的样式类），不算 */
    const spinning = (): boolean => pane('app').querySelector('.el-loading-mask:not(.el-loading-fade-leave-active)') !== null
    expect(spinning()).toBe(true)
    expect(emptyText(pane('app'))).toBe('')
    expect(emptyText(pane('intent'))).toBe('')
    expect(emptyText(pane('mis'))).toBe('')
    await until(() => appRows().length === 6, '列表取到')
    expect(spinning()).toBe(false)
  })
})

describe('非钢材下游准入与申报核对：审核弹窗', () => {
  it('能通过的申请：先取详情，五行信息，结论只有后端说能下的“通过”“退回补充”', async () => {
    await open()
    const names = applicants()
    const dlg = await openRow(names[0])
    expect(last('getAdminAdmission').path).toEqual({ applicationId: ID(0) })
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe(`准入审核 · ${names[0]}`)
    expect(descriptionsOf(dlg)).toEqual({
      类型: '钢材和非钢材都经营',
      申报的经营大类: '建筑钢材、配套辅材；主营 建筑钢材',
      规模档: '—',
      货袋子企业认证: '已通过',
      '《数据授权协议》': '已签署',
    })
    expect(dlg.querySelector('.op-desc')).toBeNull()
    expect(radios(field(dlg, '结论'))).toEqual([
      { label: '通过', checked: true, disabled: false },
      { label: '退回补充', checked: false, disabled: false },
    ])
    expect(hasField(dlg, '需要补充')).toBe(false)
    expect(field(dlg, '说明').querySelector('textarea')!.placeholder).toBe('可不填')
    expect(tip(dlg)).toBe('准入条件与经营钢材的经销企业相同，不另加材料。通过后企业可以配置数据源并开始上传。')
    expect(footer(dlg)).toEqual(['取消', '提交结论'])
  })

  it('通过：只送结论；列表、指标卡、页签上的数跟着变', async () => {
    await open()
    const names = applicants()
    const dlg = await openRow(names[0])
    await click(button('提交结论', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('reviewAdminAdmission').path).toEqual({ applicationId: ID(0) })
    expect(last('reviewAdminAdmission').body).toEqual({ conclusion: 'APPROVE' })
    expect(messages()).toContain('已通过，企业可以开始配置数据源')
    expect(count('listAdminAdmissions')).toBe(2)
    expect(appRows()[0].slice(6)).toEqual(['已通过2026-11-24 通过，已通知企业', '查看'])
    expect(statCards()[1]).toEqual({ label: '待审核的准入申请', value: '3家', foot: '全部申请 6 份' })
    expect(tabBadge('app')).toBe('3')
  })

  it('退回补充：要勾需要补充什么，没勾不能提交；勾的和说明一起送', async () => {
    await open()
    const dlg = await openRow(applicants()[1])
    expect(desc(dlg)).toBe('部分经营大类不在受理范围内：可以接入，只接收受理范围内的货物数据，范围外的拒收并提示。')
    await pick(dlg, '退回补充')
    expect(checks(field(dlg, '需要补充'))).toEqual([
      { label: '货袋子企业认证', checked: false },
      { label: '签署《数据授权协议》', checked: false },
      { label: '经营大类的说明', checked: false },
      { label: '其他', checked: false },
    ])
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：需要补充')
    expect(button('提交结论', dlg).disabled).toBe(true)
    await check(dlg, '经营大类的说明', true)
    await check(dlg, '其他', true)
    await type(field(dlg, '说明').querySelector('textarea')!, '  请说明五金工具的具体品类  ')
    expect(button('提交结论', dlg).disabled).toBe(false)
    await click(button('提交结论', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('reviewAdminAdmission').body).toEqual({ conclusion: 'RETURN', supplementItems: ['CATEGORY_NOTE', 'OTHER'], note: '请说明五金工具的具体品类' })
    expect(messages()).toContain('已退回，并通知企业补充')
    expect(appRows()[1].slice(6)).toEqual(['已退回2026-11-24 退回，等企业补充', '查看'])
  })

  it('全部不在受理范围内：只能登记意向或退回补充；登记以后出现在“意向登记”', async () => {
    await open()
    const names = applicants()
    const dlg = await openRow(names[2])
    expect(desc(dlg)).toBe('申报的经营大类全部不在受理范围内：按现在的口径暂不接入，只能登记意向，受理范围扩大后通知（推断，待确认 N-82）。')
    expect(descriptionsOf(dlg)['申报的经营大类']).toBe('水泥（不在受理范围）、砂石（不在受理范围）；主营 水泥')
    expect(descriptionsOf(dlg)['《数据授权协议》']).toBe('未签署')
    expect(radios(field(dlg, '结论'))).toEqual([
      { label: '登记意向（暂不接入）', checked: true, disabled: false },
      { label: '退回补充', checked: false, disabled: false },
    ])
    await click(button('提交结论', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('reviewAdminAdmission').body).toEqual({ conclusion: 'REGISTER_INTENT' })
    expect(messages()).toContain('已登记意向，受理范围扩大后通知')
    expect(statCards()[2]).toEqual({ label: '登记意向', value: '2家', foot: '已通知 0' })
    expect(rows(pane('intent')).map((r) => r[0])).toEqual([`${names[2]}—`, `${names[5]}—`])
  })

  it('加工企业：只能暂缓或退回补充；暂缓以后多一个“放回待审核”', async () => {
    await open()
    const names = applicants()
    const dlg = await openRow(names[3])
    expect(desc(dlg)).toBe('加工企业能不能以下游身份接入，业务方还没有说（N-82）。这里先不通过。')
    expect(descriptionsOf(dlg)['类型']).toBe('加工企业')
    expect(radios(field(dlg, '结论')).map((r) => r.label)).toEqual(['暂缓（待业务方确认）', '退回补充'])
    await type(field(dlg, '说明').querySelector('textarea')!, '加工企业，待业务方确认')
    await click(button('提交结论', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('reviewAdminAdmission').body).toEqual({ conclusion: 'DEFER', note: '加工企业，待业务方确认' })
    expect(messages()).toContain('已标为暂缓')
    expect(appRows()[3].slice(6)).toEqual(['暂缓等业务方确认 N-82', '查看放回待审核'])
  })

  it('企业认证没过或协议没签：后端只让退回补充，默认勾上缺的那几项', async () => {
    kit.override = async (req) => {
      if (req.operationId !== 'getAdminAdmission') return undefined
      const d = (await kit.passthrough(req)) as Record<string, unknown>
      return { ...d, certificationStatus: 'IN_REVIEW', agreementConfirmed: false, allowedConclusions: ['RETURN'], approveBlockers: ['NOT_CERTIFIED', 'AGREEMENT_NOT_CONFIRMED'] }
    }
    await open()
    const dlg = await openRow(applicants()[0])
    expect(descriptionsOf(dlg)['货袋子企业认证']).toBe('未通过（认证审核中）')
    expect(radios(field(dlg, '结论'))).toEqual([{ label: '退回补充', checked: true, disabled: false }])
    expect(checks(field(dlg, '需要补充')).filter((c) => c.checked).map((c) => c.label)).toEqual(['货袋子企业认证', '签署《数据授权协议》'])
    expect(tip(dlg)).toBe('企业认证没有通过或协议没有签署的，不能通过。')
    await click(button('提交结论', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('reviewAdminAdmission').body).toEqual({ conclusion: 'RETURN', supplementItems: ['CERTIFICATION', 'AGREEMENT'] })
  })

  it('说明超过 500 个字符：提示，不提交', async () => {
    await open()
    const dlg = await openRow(applicants()[0])
    await type(field(dlg, '说明').querySelector('textarea')!, '长'.repeat(501))
    await click(button('提交结论', dlg))
    expect(messages()).toContain('说明最长 500 个字符')
    expect(count('reviewAdminAdmission')).toBe(0)
    expect(opOpen()).toBe(true)
  })

  it('后端拒绝：提示交给请求层，弹窗留着，可以再提交', async () => {
    await open()
    kit.override = (req) => (req.operationId === 'reviewAdminAdmission' ? bizError(3642, '这份申请已经被别人审核过了') : undefined)
    const dlg = await openRow(applicants()[0])
    await click(button('提交结论', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([3642])
    expect(opOpen()).toBe(true)
    expect(messages()).not.toContain('已通过，企业可以开始配置数据源')
    kit.override = null
    await click(button('提交结论', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(count('reviewAdminAdmission')).toBe(2)
  })

  it('连点两下“提交结论”只发一次', async () => {
    kit.delay = 50
    await open()
    await until(() => appRows().length === 6, '列表取到')
    const dlg = await openRow(applicants()[0])
    const ok = new DOMWrapper(button('提交结论', dlg))
    await ok.trigger('click')
    await ok.trigger('click')
    await until(() => !opOpen(), '弹窗关掉')
    expect(count('reviewAdminAdmission')).toBe(1)
  })

  it('详情取不到：不开弹窗', async () => {
    await open()
    kit.fault = { code: 5001, operationId: 'getAdminAdmission' }
    await click(all('button', rowOf(pane('app'), applicants()[0]))[0])
    expect(opOpen()).toBe(false)
    expect(kit.errors.map((e) => e.code)).toEqual([5001])
  })

  it('不在待审核的申请：只能看，写明结论和要补充什么，不能再下结论', async () => {
    await open()
    const names = applicants()
    const dlg = await openRow(names[4])
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe(`准入申请 · ${names[4]}`)
    expect(descriptionsOf(dlg)).toEqual({
      类型: '只经营钢材',
      申报的经营大类: '管材；主营 管材',
      规模档: '—',
      货袋子企业认证: '未通过（认证审核中）',
      '《数据授权协议》': '已签署',
      状态: '已退回',
      审核结论: '退回补充 · 2026-11-24 10:00',
      需要补充: '货袋子企业认证',
    })
    expect(all('.el-form-item', dlg)).toHaveLength(0)
    expect(tip(dlg)).toBe('这份申请不在待审核，不能再下结论。已退回、已登记意向的等企业重新提交；暂缓的由运营放回待审核。')
    expect(footer(dlg)).toEqual(['取消', '关闭'])
    await click(button('关闭', dlg))
    expect(opOpen()).toBe(false)
    expect(count('reviewAdminAdmission')).toBe(0)
  })

  it('暂缓的放回待审核：要写依据；放回以后又能审核', async () => {
    await open()
    const names = applicants()
    await conclude(names[3], '暂缓（待业务方确认）')
    const dlg = await clickToOp(button('放回待审核', rowOf(pane('app'), names[3])))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe(`放回待审核 · ${names[3]}`)
    expect(descriptionsOf(dlg)).toEqual({ 类型: '加工企业', 现在的状态: '暂缓 · 2026-11-24' })
    expect(tip(dlg)).toBe('这类企业能不能以下游身份接入，业务方确定纳入以后才能放回（N-82）；还没有纳入的后端会拒绝。放回以后重新审核。')
    expect(button('放回待审核', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：依据')
    await type(field(dlg, '依据').querySelector('textarea')!, ' 业务方确认纳入加工企业 ')
    await click(button('放回待审核', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('reopenAdminAdmission').path).toEqual({ applicationId: ID(3) })
    expect(last('reopenAdminAdmission').body).toEqual({ reason: '业务方确认纳入加工企业' })
    expect(messages()).toContain('已放回待审核')
    expect(appRows()[3].slice(6)).toEqual(['待审核', '审核'])
  })

  it('放回被后端拒绝（还没有纳入）：弹窗留着', async () => {
    await open()
    const names = applicants()
    await conclude(names[3], '暂缓（待业务方确认）')
    kit.override = (req) => (req.operationId === 'reopenAdminAdmission' ? bizError(3646, '这类企业本版没有纳入接入范围') : undefined)
    const dlg = await clickToOp(button('放回待审核', rowOf(pane('app'), names[3])))
    await type(field(dlg, '依据').querySelector('textarea')!, '业务方确认')
    await click(button('放回待审核', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([3646])
    expect(opOpen()).toBe(true)
    expect(appRows()[3][6]).toBe('暂缓等业务方确认 N-82')
  })
})

describe('非钢材下游准入与申报核对：意向登记', () => {
  it('上面一行说明和“批量通知”；七列，表头照原型', async () => {
    await open()
    const p = await toTab('intent')
    expect(text(p.querySelector('.row.between .muted'))).toBe('经营大类全部不在受理范围内的企业暂不接入，在这里登记。受理范围扩大后，从这里通知它们来接入。')
    expect(headers(p)).toEqual(['企业', '经营的货物（企业自己填的）', '来源', '登记日期', '联系人', '状态', '操作'])
  })

  it('意向是结论为“登记意向”的申请；来源只有“准入申请转入”，联系人只有姓名', async () => {
    await open()
    const p = await toTab('intent')
    expect(rows(p)).toEqual([[`${applicants()[5]}—`, '电线电缆', '准入申请转入企业来源：自行登记', '2026-11-24', '联系人6', '等待受理范围扩大', '通知可以接入']])
    expect(all('.c-tag', p).map((t) => t.className.replace(/\s+/g, ' ').trim())).toEqual([expect.stringContaining('no')])
  })

  it('“意向里出现最多的货物”按还在等的意向数出来', async () => {
    await open()
    const names = applicants()
    await conclude(names[2], '登记意向（暂不接入）')
    const p = await toTab('intent')
    const rank = p.querySelector('[data-role=goods-rank]')!
    expect(text(p.querySelector('.sub-h'))).toBe('意向里出现最多的货物受理范围要不要扩大，可以参考这里；受理范围在“全品类主数据工作台”维护')
    expect(all('th', rank).map((th) => text(th))).toEqual(['货物', '登记意向的企业', '现在的处理'])
    expect(all('tbody tr', rank).map((tr) => all('td', tr).map((td) => text(td)))).toEqual([
      ['水泥', '1 家', '不在受理范围内，不接收'],
      ['砂石', '1 家', '不在受理范围内，不接收'],
      ['电线电缆', '1 家', '不在受理范围内，不接收'],
    ])
  })

  it('没有意向：表里写“还没有登记意向的企业”，排行写“没有等待受理范围扩大的意向”', async () => {
    kit.override = (req) => (req.operationId === 'listAdminAdmissions' ? { items: [] } : undefined)
    await open()
    const p = await toTab('intent')
    expect(emptyText(p)).toBe('还没有登记意向的企业')
    expect(all('[data-role=goods-rank] tbody tr', p).map((tr) => text(tr))).toEqual(['没有等待受理范围扩大的意向'])
  })

  it('取不到：说明没有取到，可以重新加载', async () => {
    kit.fault = { code: 5001, operationId: 'listAdminAdmissions' }
    await open()
    const p = await toTab('intent')
    expect(emptyText(p)).toBe('意向没有取到')
    expect(text(p.querySelector('.more-note'))).toBe('意向没有取到，请稍后重试。重新加载')
    kit.fault = null
    await click(button('重新加载', p))
    expect(rows(p)).toHaveLength(1)
  })

  it('通知一家：弹窗里说明它申报的大类还都不受理；后端拒绝（3650），弹窗留着', async () => {
    await open()
    const p = await toTab('intent')
    const name = applicants()[5]
    const dlg = await clickToOp(button('通知可以接入', p))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('通知企业可以接入')
    expect(descriptionsOf(dlg)).toEqual({ 企业: name, 经营的货物: '电线电缆', 登记日期: '2026-11-24', 已开放受理的: '现在还没有：它申报的大类都不在受理范围内，通知发不出去' })
    expect(all('.el-form-item', dlg)).toHaveLength(0)
    expect(tip(dlg)).toBe('通知只说明“贵企业经营的货物已开放受理，可以提交准入申请”。企业仍要按正常流程认证、签协议、申报经营大类。通知经通知中心发给企业，这里不选通知方式。')
    expect(footer(dlg)).toEqual(['取消', '发送通知'])
    await click(button('发送通知', dlg))
    expect(last('notifyAdminAdmissionScopeOpened').path).toEqual({ applicationId: ID(5) })
    expect(last('notifyAdminAdmissionScopeOpened').body).toBeUndefined()
    expect(kit.errors.map((e) => e.code)).toEqual([3650])
    expect(opOpen()).toBe(true)
  })

  it('通知成功：状态变成“已通知”，不能再通知；指标卡跟着变', async () => {
    let noticed = false
    kit.override = async (req) => {
      if (req.operationId === 'notifyAdminAdmissionScopeOpened') {
        noticed = true
        return { noticedCount: 1 }
      }
      if (req.operationId !== 'listAdminAdmissions') return undefined
      const page = (await kit.passthrough(req)) as AdmissionListPage
      const cable = (a: AdmissionListItem): AdmissionListItem => ({ ...a, categories: a.categories.map((c) => ({ ...c, accepted: true })), ...(noticed ? { scopeNoticedAt: '2026-11-24T11:00:00+08:00' } : {}) })
      return { ...page, items: page.items.map((a) => (a.status === 'INTENT' ? cable(a) : a)) }
    }
    await open()
    const p = await toTab('intent')
    const dlg = await clickToOp(button('通知可以接入', p))
    expect(descriptionsOf(dlg)['已开放受理的']).toBe('电线电缆')
    await click(button('发送通知', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(messages()).toContain('已通知企业可以提交准入申请')
    expect(rows(p)[0].slice(5)).toEqual(['已通知2026-11-24 通知可以接入，等企业重新提交', '—'])
    expect(hasButton('通知可以接入', p)).toBe(false)
    expect(statCards()[2]).toEqual({ label: '登记意向', value: '0家', foot: '已通知 1' })
    expect(all('[data-role=goods-rank] tbody tr', p).map((tr) => text(tr))).toEqual(['没有等待受理范围扩大的意向'])
  })

  it('批量通知：能选的是还在等的意向里出现的大类；送大类编码，提示通知了几家', async () => {
    await open()
    const p = await toTab('intent')
    const dlg = await clickToOp(button('受理范围扩大后批量通知', p))
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('受理范围扩大后批量通知')
    expect(desc(dlg)).toBe('受理范围新增了某类货物后，通知登记过这类货物的企业。受理范围在“全品类主数据工作台”维护，这里不改范围。')
    expect(tip(dlg)).toBe('只能选已经在受理范围内的大类，还没有开放的后端会拒绝。通知经通知中心发给企业，这里不选通知方式。')
    const select = kit.wrapper!.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!
    expect(select.props('multiple')).toBe(true)
    expect(button('发送通知', dlg).disabled).toBe(true)
    expect(text(dlg.querySelector('.el-dialog__footer'))).toContain('请填写：新开放受理的')
    kit.override = (req) => (req.operationId === 'notifyAdminAdmissionScopeOpenedByCategories' ? { noticedCount: 3 } : undefined)
    select.vm.$emit('update:modelValue', ['NS_CABLE'])
    await settle(2)
    await click(button('发送通知', dlg))
    await until(() => !opOpen(), '弹窗关掉')
    expect(last('notifyAdminAdmissionScopeOpenedByCategories').body).toEqual({ categoryCodes: ['NS_CABLE'] })
    expect(messages()).toContain('已通知 3 家登记意向的企业')
    expect(count('listAdminAdmissions')).toBe(2)
  })

  it('批量通知能选的大类：编码和名称', async () => {
    await open()
    await conclude(applicants()[2], '登记意向（暂不接入）')
    const p = await toTab('intent')
    await clickToOp(button('受理范围扩大后批量通知', p))
    const { op } = await import('@/components/op-dialog')
    expect(op.cfg!.fields![0].options).toEqual([
      { value: 'NS_CEMENT', label: '水泥' },
      { value: 'NS_AGGREGATE', label: '砂石' },
      { value: 'NS_CABLE', label: '电线电缆' },
    ])
  })

  it('批量通知选了还没有开放的大类：后端拒绝（3650），弹窗留着', async () => {
    await open()
    const p = await toTab('intent')
    const dlg = await clickToOp(button('受理范围扩大后批量通知', p))
    kit.wrapper!.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!.vm.$emit('update:modelValue', ['NS_CABLE'])
    await settle(2)
    await click(button('发送通知', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([3650])
    expect(opOpen()).toBe(true)
  })

  it('没有还在等的意向：点批量通知只提示，不开弹窗', async () => {
    kit.override = (req) => (req.operationId === 'listAdminAdmissions' ? { items: [] } : undefined)
    await open()
    const p = await toTab('intent')
    await click(button('受理范围扩大后批量通知', p))
    expect(messages()).toContain('没有等待通知的意向')
    expect(opOpen()).toBe(false)
  })
})

describe('非钢材下游准入与申报核对：各角色', () => {
  it('超级管理员和运营一样能操作', async () => {
    await open(['OP_SUPER'])
    expect(appRows().map((r) => r[7])).toEqual(['审核', '审核', '审核', '审核', '查看', '查看'])
    const p = await toTab('intent')
    expect(button('受理范围扩大后批量通知', p).disabled).toBe(false)
    expect(hasButton('通知可以接入', p)).toBe(true)
  })

  it.each([['OP_MASTER' as const], ['OP_QUALITY' as const]])('%s 只能看：操作列都是“查看”，不能通知', async (role) => {
    await open([role])
    expect(appRows().map((r) => r[7])).toEqual(['查看', '查看', '查看', '查看', '查看', '查看'])
    const names = applicants()
    const dlg = await openRow(names[0])
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe(`准入申请 · ${names[0]}`)
    expect(all('.el-form-item', dlg)).toHaveLength(0)
    expect(descriptionsOf(dlg)['状态']).toBe('待审核')
    expect(tip(dlg)).toBe('当前角色只能查看')
    expect(footer(dlg)).toEqual(['取消', '关闭'])
    await click(button('关闭', dlg))
    const p = await toTab('intent')
    const batch = button('受理范围扩大后批量通知', p)
    expect(batch.disabled).toBe(true)
    expect(batch.title).toBe('当前角色只能查看')
    expect(rows(p)[0][6]).toBe('—')
    expect(count('reviewAdminAdmission')).toBe(0)
  })

  it('只读的角色看不能通过的申请：写明现在不能通过的原因', async () => {
    await open(['OP_MASTER'])
    const dlg = await openRow(applicants()[2])
    expect(descriptionsOf(dlg)['现在不能通过的原因']).toBe('申报的经营大类都不在受理范围内；没有签署现行的《数据授权协议》')
    expect(opDialog()).toBe(dlg)
  })

  it('只读的角色看暂缓的申请：没有“放回待审核”', async () => {
    kit.override = async (req) => {
      if (req.operationId !== 'listAdminAdmissions') return undefined
      const page = (await kit.passthrough(req)) as AdmissionListPage
      page.items[3] = { ...page.items[3], status: 'DEFERRED', reviewedAt: '2026-11-24T11:00:00+08:00' }
      return page
    }
    await open(['OP_QUALITY'])
    expect(appRows()[3].slice(6)).toEqual(['暂缓等业务方确认 N-82', '查看'])
    kit.wrapper!.unmount()
    kit.wrapper = null
    await open(['OP_OPERATOR'])
    expect(appRows()[3].slice(6)).toEqual(['暂缓等业务方确认 N-82', '查看放回待审核'])
  })
})
