/* PG-O03 厂家资格审核：“到期复核与资格状态”“按资格品类统计”“材料清单配置”三个页签和最下面的操作记录。
 * 页面的其余部分在 qualification-review.test.ts。接口走前端的 mock。 */
import { ElSelect, ElSwitch } from 'element-plus'
import { describe, expect, it } from 'vitest'
import type { QualificationListItem, QualificationPage } from '@/api/sdp-biz-api'
import {
  ENT,
  ME,
  OTHER,
  all,
  button,
  buttons,
  click,
  clickToOp,
  count,
  descriptionsOf,
  dialog,
  emptyText,
  hasButton,
  headers,
  kit,
  last,
  messages,
  open,
  opDialog,
  opOpen,
  openTitles,
  pane,
  pick,
  radios,
  recordsCard,
  rowOf,
  rows,
  settle,
  statCards,
  text,
  toTab,
  type,
  useKit,
} from './qualification-review.kit'

useKit()

const SUSPENDED_ID = '7500000000000000056'
const EXPIRING_ID = '7500000000000000046'

const expRows = (): string[][] => rows(pane('exp'))

/** 换一部分看：快到期、全部有效、已暂停、已到期、已撤销 */
async function toScope(label: string): Promise<void> {
  await pick(pane('exp').querySelector('[data-role=scope]')!, label)
  await settle()
}

/** 让资格列表里杭州鼎力那一行带上别人提出的撤销 */
function withProposalByOther(): void {
  kit.override = (req) =>
    req.operationId === 'listAdminQualifications'
      ? kit.passthrough(req).then((p) => {
          const page = p as QualificationPage
          page.items.forEach((i: QualificationListItem) => {
            i.qualification.revokeProposal = { proposedByName: OTHER, proposedAt: '2026-11-23T14:00:00+08:00', reason: 'SCOPE_CHANGED', basis: '经营范围已不含制造，限期内没有补充材料' }
            i.signals = [`${OTHER} 已提出撤销，等另一人确认`]
          })
          return page
        })
      : req.operationId === 'decideAdminQualificationRevoke'
        ? kit.passthrough({ ...req, operationId: 'getAdminQualification', method: 'GET', body: undefined })
        : undefined
}

describe('厂家资格审核：到期复核与资格状态', () => {
  it('点开页签才取；默认看快到期的；六列照原型，付费与在订名额没有接口写“—”', async () => {
    await open()
    expect(count('listAdminQualifications')).toBe(0)
    const exp = await toTab('exp')
    expect(last('listAdminQualifications').query).toEqual({ scope: 'EXPIRING', pageSize: 20 })
    expect(text(exp.querySelector('.el-alert'))).toBe('资格设有效期，到期前复核。材料过期、停产或发现申报不实的，暂停或撤销资格；撤销后停止访问数据，已付费用的处理按退款规则另行确定。')
    expect(radios(exp.querySelector('[data-role=scope]')!).map((r) => [r.label, r.checked])).toEqual([
      ['快到期', true],
      ['全部有效', false],
      ['已暂停', false],
      ['已到期', false],
      ['已撤销', false],
    ])
    expect(headers(exp)).toEqual(['厂家（购买主体）', '资格品类', '有效期至', '复核信号', '资格状态', '操作'])
    expect(expRows()).toEqual([[`${ENT.expiring}付费与在订名额 —`, '不锈钢', '2026-12-29还有 35 天', '无异常', '有效', '发起复核暂停资格']])
    expect(text(exp.querySelector('.el-table')!.parentElement!.querySelector(':scope > .small.muted.mt8'))).toBe(
      '暂停期间厂家不能浏览名录、下单和查看聚合数据，订阅天数是否顺延随退款与顺延规则确定。暂停、撤销须填写依据并留痕，撤销须另一人复核。',
    )
  })

  it('换一部分看：全部有效、已暂停各是什么样；剩余天数 30 天以内是红的', async () => {
    await open()
    await toTab('exp')
    await toScope('全部有效')
    expect(last('listAdminQualifications').query).toEqual({ scope: 'GRANTED', pageSize: 20 })
    expect(expRows().map((r) => [r[0].replace('付费与在订名额 —', ''), r[2], r[4], r[5]])).toEqual([
      [ENT.expiring, '2026-12-29还有 35 天', '有效', '发起复核暂停资格'],
      [ENT.mine, '2027-09-11还有 291 天', '有效', '发起复核暂停资格'],
      [ENT.change, '2027-05-08还有 165 天', '有效', '发起复核暂停资格'],
    ])
    await toScope('已暂停')
    expect(last('listAdminQualifications').query).toEqual({ scope: 'SUSPENDED', pageSize: 20 })
    expect(expRows()).toEqual([[`${ENT.suspended}付费与在订名额 —`, '管材', '2027-07-27还有 245 天', '无异常', '已暂停2026-11-21 暂停：经营范围变更，不再生产', '恢复撤销资格']])

    kit.override = (req) =>
      req.operationId === 'listAdminQualifications'
        ? kit.passthrough(req).then((p) => {
            const page = p as QualificationPage
            page.items[0].qualification.remainingDays = 30
            return page
          })
        : undefined
    await toScope('快到期')
    const days = rowOf(pane('exp'), ENT.expiring).querySelector<HTMLElement>('td:nth-child(3) .small')!
    expect([text(days), days.style.color]).toEqual(['还有 30 天', 'rgb(208, 48, 80)'])
  })

  it('发起复核：多一份待初审的到期复核申请，这一行变成“复核中”；“去复核”回到资格申请并打开那份申请', async () => {
    await open()
    await toTab('exp')
    await click(button('发起复核', rowOf(pane('exp'), ENT.expiring)))
    expect(last('startAdminQualificationRenewal').path).toEqual({ qualificationId: EXPIRING_ID })
    expect(messages()).toEqual(['已发起到期复核，申请进入“资格申请”列表'])
    expect(expRows()[0].slice(4)).toEqual(['复核中', '去复核暂停资格'])
    expect(statCards().map((c) => [c.value, c.foot]).slice(0, 3)).toEqual([
      ['4项', '最早一项已等待 24 小时'],
      ['1项', '复核人须与初审人不同'],
      ['1家', '已发起复核 1'],
    ])
    expect(rows(recordsCard())[0]).toEqual(['2026-11-24 10:00', ME, `${ENT.expiring} · 到期复核`, '发起到期复核'])
    expect(rows(pane('queue'))[0].slice(0, 2)).toEqual([`${ENT.expiring}QA202611240011 · 到期复核`, '不锈钢'])

    await click(button('去复核', rowOf(pane('exp'), ENT.expiring)))
    expect(document.querySelector('#tab-queue')!.classList.contains('is-active')).toBe(true)
    expect(openTitles()).toEqual([`初审 · ${ENT.expiring}`])
    const dlg = dialog()
    expect(text(all('.sec-title', dlg)[0])).toBe('申报内容QA202611240011 · 到期复核 · 2026-11-24 10:00 提交')
    expect(text(dlg.querySelector('[data-role=hints]'))).toBe('系统提示：· 到期复核：材料照上一份通过的申请，厂家可以补交新的')
  })

  it('已经有一份到期复核在审的不能再发起：后端拒绝（3766），提示由请求层给', async () => {
    await open()
    await toTab('exp')
    kit.override = (req) => (req.operationId === 'listAdminQualifications' ? kit.passthrough(req).then((p) => ({ ...(p as object), items: (p as QualificationPage).items.map((i) => ({ ...i, openRenewalId: undefined })) })) : undefined)
    await click(button('发起复核', rowOf(pane('exp'), ENT.expiring)))
    kit.errors.length = 0
    await click(button('发起复核', rowOf(pane('exp'), ENT.expiring)))
    expect(kit.errors.map((e) => e.code)).toEqual([3766])
    expect(messages()).toEqual(['已发起到期复核，申请进入“资格申请”列表'])
  })

  it('暂停资格：弹窗照原型；写了依据才能确认；暂停以后这一行不在“快到期”里了，在“已暂停”里', async () => {
    const page = await open()
    await toTab('exp')
    await click(button('暂停资格', rowOf(pane('exp'), ENT.expiring)))
    expect(openTitles()).toEqual(['暂停厂家资格'])
    const dlg = dialog()
    expect(descriptionsOf(dlg)).toEqual({ 厂家: ENT.expiring, 当前状态: '有效 · 有效期至 2026-12-29' })
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['原因', '依据'])
    const reason = page.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!
    expect(reason.props('modelValue')).toBe('MATERIAL_EXPIRED')
    expect(dlg.querySelector('textarea')!.placeholder).toBe('写明依据（必填），留痕')
    expect(text(dlg.querySelector('.tip-box'))).toBe('暂停后该厂家不能浏览名录、下单和查看聚合数据，可以恢复。')
    expect(buttons(dlg.querySelector('.el-dialog__footer')!)).toEqual(['取消', '确认暂停'])
    expect(button('确认暂停', dlg).disabled).toBe(true)
    await type(dlg.querySelector('textarea')!, '   ')
    expect(button('确认暂停', dlg).disabled).toBe(true)

    reason.vm.$emit('update:modelValue', 'PRODUCTION_STOPPED')
    await type(dlg.querySelector('textarea')!, ' 现场核查已停产 ')
    await click(button('确认暂停', dlg))
    const sent = last('suspendAdminQualification')
    expect([sent.path, sent.body]).toEqual([{ qualificationId: EXPIRING_ID }, { reason: 'PRODUCTION_STOPPED', basis: '现场核查已停产' }])
    expect(messages()).toEqual(['资格已暂停，并通知企业'])
    expect(openTitles()).toEqual([])
    expect(emptyText(pane('exp'))).toBe('没有快到期的资格')
    expect(statCards()[3].value).toBe('2家')
    expect(rows(recordsCard())[0]).toEqual(['2026-11-24 10:00', ME, `${ENT.expiring} · 资格状态`, '暂停资格。原因：已停产；依据：现场核查已停产'])
    await toScope('已暂停')
    expect(expRows().map((r) => r[4])).toEqual(['已暂停2026-11-24 暂停：已停产', '已暂停2026-11-21 暂停：经营范围变更，不再生产'])
  })

  it('暂停没成：提示由请求层给，弹窗留着', async () => {
    await open()
    await toTab('exp')
    await click(button('暂停资格', rowOf(pane('exp'), ENT.expiring)))
    const dlg = dialog()
    await type(dlg.querySelector('textarea')!, '排污许可证已过期')
    kit.fault = { code: 5001, operationId: 'suspendAdminQualification' }
    await click(button('确认暂停', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([5001])
    expect(openTitles()).toEqual(['暂停厂家资格'])
    expect(messages()).toEqual([])
    await click(button('取消', dlg))
    expect(openTitles()).toEqual([])
  })

  it('恢复：要写依据（后端要求），恢复以后不在“已暂停”里了', async () => {
    await open()
    await toTab('exp')
    await toScope('已暂停')
    const dlg = await clickToOp(button('恢复', rowOf(pane('exp'), ENT.suspended)))
    expect(openTitles()).toEqual(['恢复厂家资格'])
    expect(descriptionsOf(dlg)).toEqual({ 厂家: ENT.suspended, 当前状态: '已暂停 · 有效期至 2027-07-27', 暂停原因: '经营范围变更，不再生产' })
    expect(text(dlg.querySelector('.tip-box'))).toBe('恢复后该厂家可以继续浏览名录、下单和查看聚合数据。已经过了有效期的不能恢复，要走到期复核。')
    expect(button('确认恢复', dlg).disabled).toBe(true)
    await type(dlg.querySelector('textarea')!, '已补交新的营业执照，经营范围含制造')
    await click(button('确认恢复', dlg))
    const sent = last('resumeAdminQualification')
    expect([sent.path, sent.body]).toEqual([{ qualificationId: SUSPENDED_ID }, { basis: '已补交新的营业执照，经营范围含制造' }])
    expect(messages()).toEqual(['资格已恢复'])
    expect(opOpen()).toBe(false)
    expect(emptyText(pane('exp'))).toBe('这一部分没有资格')
    expect(statCards()[3].value).toBe('4家')
    expect(rows(recordsCard())[0].slice(2)).toEqual([`${ENT.suspended} · 资格状态`, '恢复资格。依据：已补交新的营业执照，经营范围含制造'])
  })

  it('恢复没成（比如已经过了有效期）：弹窗留着，可以改了再提交', async () => {
    await open()
    await toTab('exp')
    await toScope('已暂停')
    await clickToOp(button('恢复', rowOf(pane('exp'), ENT.suspended)))
    await type(opDialog().querySelector('textarea')!, '已补材料')
    kit.fault = { code: 5001, operationId: 'resumeAdminQualification' }
    await click(button('确认恢复', opDialog()))
    expect(kit.errors.map((e) => e.code)).toEqual([5001])
    expect(opOpen()).toBe(true)
    kit.fault = null
    await click(button('确认恢复', opDialog()))
    expect(opOpen()).toBe(false)
    expect(count('resumeAdminQualification')).toBe(2)
  })

  it('撤销资格：只是提出，另一人确认以后才生效；这一行变成“撤销待复核”', async () => {
    await open()
    await toTab('exp')
    await toScope('已暂停')
    await click(button('撤销资格', rowOf(pane('exp'), ENT.suspended)))
    expect(openTitles()).toEqual(['撤销厂家资格'])
    const dlg = dialog()
    expect(descriptionsOf(dlg)).toEqual({ 厂家: ENT.suspended, 当前状态: '已暂停 · 有效期至 2027-07-27' })
    expect(text(dlg.querySelector('.tip-box'))).toBe('撤销后停止访问数据，须重新申请资格；撤销须另一人复核后生效，已付费用的处理按退款规则另行确定。')
    expect(button('确认撤销', dlg).disabled).toBe(true)
    await type(dlg.querySelector('textarea')!, '限期内没有补充材料')
    await click(button('确认撤销', dlg))
    const sent = last('proposeAdminQualificationRevoke')
    expect([sent.path, sent.body]).toEqual([{ qualificationId: SUSPENDED_ID }, { reason: 'MATERIAL_EXPIRED', basis: '限期内没有补充材料' }])
    expect(messages()).toEqual(['已提交撤销，须另一人复核后生效'])
    expect(expRows()).toEqual([[`${ENT.suspended}付费与在订名额 —`, '管材', '2027-07-27还有 245 天', `${ME} 已提出撤销，等另一人确认`, `撤销待复核${ME} 提交撤销，待另一人复核`, '确认撤销不同意']])
    expect(rows(recordsCard())[0].slice(2)).toEqual([`${ENT.suspended} · 资格状态`, '提交撤销资格，待另一人复核。原因：材料过期；依据：限期内没有补充材料'])

    /* 提出的人自己确认，后端拒绝（3763） */
    await clickToOp(button('确认撤销', rowOf(pane('exp'), ENT.suspended)))
    await click(button('确认撤销', opDialog()))
    expect(kit.errors.map((e) => e.code)).toEqual([3763])
    expect(opOpen()).toBe(true)
  })

  it('别人提出的撤销：确认撤销可以不写意见；弹窗里有是谁提的、原因和依据', async () => {
    withProposalByOther()
    await open()
    await toTab('exp')
    await toScope('已暂停')
    const dlg = await clickToOp(button('确认撤销', rowOf(pane('exp'), ENT.suspended)))
    expect(openTitles()).toEqual(['确认撤销厂家资格'])
    expect(descriptionsOf(dlg)).toEqual({ 厂家: ENT.suspended, 提出撤销: `${OTHER} · 2026-11-23 14:00`, 原因: '经营范围变更，不再生产', 依据: '经营范围已不含制造，限期内没有补充材料' })
    expect(text(dlg.querySelector('.tip-box'))).toBe('确认后资格撤销，停止访问数据，须重新申请资格；已付费用的处理按退款规则另行确定。撤销须由提出的人以外的另一人确认。')
    expect(button('确认撤销', dlg).disabled).toBe(false)
    await click(button('确认撤销', dlg))
    const sent = last('decideAdminQualificationRevoke')
    expect([sent.path, sent.body]).toEqual([{ qualificationId: SUSPENDED_ID }, { confirm: true }])
    expect(messages()).toEqual(['资格已撤销，并通知企业'])
    expect(opOpen()).toBe(false)
  })

  it('别人提出的撤销：不同意要写依据', async () => {
    withProposalByOther()
    await open()
    await toTab('exp')
    await toScope('已暂停')
    const dlg = await clickToOp(button('不同意', rowOf(pane('exp'), ENT.suspended)))
    expect(openTitles()).toEqual(['不同意撤销'])
    expect(text(dlg.querySelector('.tip-box'))).toBe('不同意后这次撤销作废，资格状态不变。')
    expect(button('不同意撤销', dlg).disabled).toBe(true)
    await type(dlg.querySelector('textarea')!, '企业已在补充材料')
    await click(button('不同意撤销', dlg))
    expect(last('decideAdminQualificationRevoke').body).toEqual({ confirm: false, basis: '企业已在补充材料' })
    expect(messages()).toEqual(['已取消这次撤销，资格状态不变'])
  })

  it('已到期的可以发起复核，已撤销的没有操作', async () => {
    kit.override = (req) => {
      if (req.operationId !== 'listAdminQualifications') return undefined
      const scope = (req.query as { scope: string }).scope
      if (scope !== 'EXPIRED' && scope !== 'REVOKED') return undefined
      return kit.passthrough({ ...req, query: { ...(req.query as object), scope: 'EXPIRING' } }).then((p) => {
        const page = p as QualificationPage
        Object.assign(page.items[0].qualification, { status: scope, remainingDays: -3, validTo: '2026-11-21', statusChangedAt: '2026-11-22T00:10:00+08:00', reasonCode: scope === 'REVOKED' ? 'FALSE_DECLARATION' : undefined })
        return page
      })
    }
    await open()
    await toTab('exp')
    await toScope('已到期')
    expect(expRows().map((r) => r.slice(2))).toEqual([['2026-11-21已过期 3 天', '无异常', '已到期', '发起复核']])
    await toScope('已撤销')
    expect(expRows().map((r) => r.slice(2))).toEqual([['2026-11-21已过期 3 天', '无异常', '已撤销2026-11-22 撤销：申报不实', '—']])
  })

  it('列表取不到：说明没有取到，可以重新加载', async () => {
    await open()
    kit.fault = { code: 5001, operationId: 'listAdminQualifications' }
    await toTab('exp')
    expect(emptyText(pane('exp'))).toBe('资格列表没有取到，请稍后重试。重新加载')
    kit.fault = null
    await click(button('重新加载', pane('exp')))
    expect(expRows()).toHaveLength(1)
  })
})

describe('厂家资格审核：按资格品类统计', () => {
  const statRows = (): string[][] => all('#pane-stat .plain-table tbody tr').map((tr) => all('td', tr).map((td) => text(td)))

  it('每个大类一行，后面是钢材、非钢材两行小计和一行合计；通过率是页面算的；驳回的主要原因、合计没有接口写“—”', async () => {
    await open()
    expect(count('getAdminQualificationStats')).toBe(0)
    const stat = await toTab('stat')
    expect(text(stat.querySelector('.small.muted.mb8'))).toBe('近 90 天，按申报的资格品类统计；一份申请申报多个品类的，在每个品类各计一次。')
    expect(all('.plain-table th', stat).map((th) => text(th))).toEqual(['资格品类', '计量', '申请量', '通过', '驳回', '在审', '通过率', '平均在审时长', '取得资格的厂家', '驳回的主要原因'])
    expect(statRows()).toEqual([
      ['建筑钢材', '吨位', '2', '1', '0', '1', '100.0%', '7.5 小时', '1', '—'],
      ['热轧板卷', '吨位', '3', '2', '0', '1', '100.0%', '7.5 小时', '2', '—'],
      ['中厚板', '吨位', '3', '1', '0', '2', '100.0%', '7.5 小时', '1', '—'],
      ['冷轧及涂镀', '吨位', '0', '0', '0', '0', '—', '—', '0', '—'],
      ['管材', '吨位', '3', '2', '0', '1', '100.0%', '7.5 小时', '1', '—'],
      ['型钢', '吨位', '2', '1', '1', '0', '50.0%', '7.5 小时', '1', '—'],
      ['优特钢', '吨位', '0', '0', '0', '0', '—', '—', '0', '—'],
      ['不锈钢', '吨位', '2', '2', '0', '0', '100.0%', '7.5 小时', '2', '—'],
      ['配套辅材', '数量', '2', '0', '0', '2', '—', '—', '0', '—'],
      ['钢材小计', '', '9', '4', '1', '4', '80.0%', '7.5 小时', '3', '—'],
      ['非钢材小计', '', '2', '0', '0', '2', '—', '—', '0', '—'],
      ['合计', '', '—', '—', '—', '—', '—', '—', '—', '—'],
    ])
    expect(all('.plain-table tbody tr', stat).map((tr) => tr.classList.contains('total'))).toEqual([...Array(9).fill(false), true, true, true])
    expect(all('.plain-table .unit-pill.ns', stat).map((p) => text(p))).toEqual(['数量'])
    /* 原型最后一行“合计”接口没有：照原型画出来，数都写“—”，不拿各大类的数加（一份申请报几个大类的会重复算） */
    expect(stat.querySelector('[data-role=grand-total]')?.getAttribute('title')).toBe('“合计”一行（按申请份数去重）现在没有接口，近期的通过率和平均在审时长看上面的指标卡')
    expect(text(stat.querySelector('.small.muted.mt8'))).toBe(
      '“钢材小计”“非钢材小计”按申请份数去重后统计，所以不等于各品类之和。“取得资格的厂家”是现在资格有效、登记了这个大类的厂家数。“驳回的主要原因”现在没有接口（驳回的依据是自由填写的，没有归类）；“合计”一行（按申请份数去重）现在没有接口，近期的通过率和平均在审时长看上面的指标卡。',
    )
  })

  it('统计取不到：说明没有取到，可以重新加载', async () => {
    await open()
    kit.fault = { code: 5001, operationId: 'getAdminQualificationStats' }
    const stat = await toTab('stat')
    expect(statRows()).toEqual([['统计没有取到，请稍后重试。重新加载']])
    expect(text(stat.querySelector('.small.muted.mb8'))).toContain('近 — 天')
    kit.fault = null
    await click(button('重新加载', stat))
    expect(statRows()).toHaveLength(12)
  })

  it('审核有了结论以后统计跟着变', async () => {
    await open()
    await toTab('stat')
    await toTab('queue')
    await click(all('button', rowOf(pane('queue'), ENT.second)).at(-1)!)
    const dlg = dialog()
    await type(dlg.querySelector('textarea')!, '复核无异议')
    await click(button('提交复核结论', dlg))
    await toTab('stat')
    expect(statRows()[4].slice(0, 6)).toEqual(['管材', '吨位', '3', '3', '0', '0'])
  })
})

describe('厂家资格审核：材料清单配置', () => {
  const items = (): string[][] => all('#pane-cfg [data-role=item]').map((li) => all(':scope > span', li).map((s) => text(s)))
  const switches = () => kit.wrapper!.findAllComponents(ElSwitch).filter((s) => pane('cfg').contains(s.element))

  it('清单照原型五列：适用品类、材料与核对要点、要求、启用、操作；右上角“增加材料”', async () => {
    await open()
    expect(count('listAdminQualificationMaterialItems')).toBe(0)
    const cfg = await toTab('cfg')
    /* 清单的内容是推断的，业务方还没确认（PRD 06“材料清单的内容是推断〔待确认 N-71〕”），原型的这个标记留着 */
    expect(text(cfg.querySelector('.row.between .small.muted'))).toBe('材料清单按品类配置，申请页按企业所选的资格品类显示对应的清单。清单内容为示例，待业务方确认')
    expect(text(cfg.querySelector('.row.between .ex-tag'))).toBe('清单内容为示例，待业务方确认')
    expect(all('.cfg-li.hd span', cfg).map((s) => text(s))).toEqual(['适用品类', '材料与核对要点', '要求', '启用', '操作'])
    expect(items()).toEqual([
      ['全部品类', '营业执照经营范围含相应产品的生产、制造或加工', '必传', '', '编辑'],
      ['全部品类', '排污许可证或排污登记回执生产能力的证明；登记的生产经营场所与申报的品类相符', '同组任选其一生产能力的证明', '', '编辑'],
      ['全部品类', '工业产品生产许可证生产能力的证明；产品属于发证目录的提供', '同组任选其一生产能力的证明', '', '编辑'],
      ['全部品类', '行业主管部门的规范或准入公告生产能力的证明；公告名单中有该企业', '同组任选其一生产能力的证明', '', '编辑'],
      ['全部品类', '商标注册证或授权文件自有品牌的证明；每个品牌一份', '同组任选其一自有品牌的证明', '', '编辑'],
      ['全部品类', '产品质量证明书或合格证样本自有品牌的证明；带本厂厂名和品牌', '同组任选其一自有品牌的证明', '', '编辑'],
      ['钢材各大类', '近一年的产品质量证明书样本每个资格品类至少一份，核对自产品类', '必传', '', '编辑'],
      ['非钢材各大类', '产品检验报告或型式检验报告每个申报的品名至少一份，核对自产品类', '必传', '', '编辑'],
    ])
    expect(switches().map((s) => s.props('modelValue'))).toEqual(Array(8).fill(true))
    expect(hasButton('增加材料', cfg)).toBe(true)
    expect(text(cfg.querySelector(':scope > div > .small.muted.mt8'))).toBe('停用后，新提交的申请不再要求这项材料；已提交的申请不受影响。修改记入审计日志。')
  })

  it('停用一项：整项照原样送回去，只换启用，带上行版本', async () => {
    await open()
    await toTab('cfg')
    await click(switches()[2].element)
    const sent = last('updateAdminQualificationMaterialItem')
    expect(sent.path).toEqual({ itemId: '3' })
    expect(sent.body).toEqual({ scope: 'ALL', name: '工业产品生产许可证', checkPoint: '生产能力的证明；产品属于发证目录的提供', requirement: 'ANY_OF_GROUP', groupName: '生产能力的证明', enabled: false, sortNo: 30, rowVersion: 1 })
    expect(messages()).toEqual(['已停用“工业产品生产许可证”，新提交的申请不再要求这项材料'])
    expect(switches().map((s) => s.props('modelValue'))).toEqual([true, true, false, true, true, true, true, true])

    await click(switches()[2].element)
    expect(last('updateAdminQualificationMaterialItem').body).toMatchObject({ enabled: true, rowVersion: 2 })
    expect(messages().at(-1)).toBe('已启用“工业产品生产许可证”')
  })

  it('钢材各大类只剩一项启用的不能停：后端拒绝（3768），开关还是开着', async () => {
    await open()
    await toTab('cfg')
    await click(switches()[6].element)
    expect(kit.errors.map((e) => e.code)).toEqual([3768])
    expect(messages()).toEqual([])
    expect(switches()[6].props('modelValue')).toBe(true)
  })

  it('编辑：弹窗带出现在的内容；保存时带上行版本，启用和顺序不变', async () => {
    const page = await open()
    await toTab('cfg')
    await click(button('编辑', all('#pane-cfg [data-role=item]')[0]))
    expect(openTitles()).toEqual(['编辑材料'])
    const dlg = dialog()
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['适用品类', '材料名称', '核对要点', '要求'])
    expect(page.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!.props('modelValue')).toBe('ALL')
    expect(dlg.querySelector<HTMLInputElement>('input.el-input__inner')!.value).toBe('营业执照')
    expect(dlg.querySelector('textarea')!.value).toBe('经营范围含相应产品的生产、制造或加工')
    expect(radios(dlg).map((r) => [r.label, r.checked])).toEqual([
      ['必传', true],
      ['同组任选其一', false],
    ])
    await type(dlg.querySelector('input.el-input__inner')!, ' 营业执照（副本） ')
    await click(button('保存', dlg))
    const sent = last('updateAdminQualificationMaterialItem')
    expect([sent.path, sent.body]).toEqual([
      { itemId: '1' },
      { scope: 'ALL', name: '营业执照（副本）', checkPoint: '经营范围含相应产品的生产、制造或加工', requirement: 'REQUIRED', enabled: true, sortNo: 10, rowVersion: 1 },
    ])
    expect(messages()).toEqual(['材料已修改，对以后提交的申请生效'])
    expect(openTitles()).toEqual([])
    expect(items()[0][1]).toBe('营业执照（副本）经营范围含相应产品的生产、制造或加工')
  })

  it('增加材料：名称必填；选“同组任选其一”要给组名，可以选这个适用范围里已有的组', async () => {
    const page = await open()
    await toTab('cfg')
    await click(button('增加材料', pane('cfg')))
    expect(openTitles()).toEqual(['增加材料'])
    const dlg = dialog()
    expect(button('保存', dlg).disabled).toBe(true)
    await type(dlg.querySelector('input.el-input__inner')!, '安全生产许可证')
    expect(button('保存', dlg).disabled).toBe(false)
    expect(dlg.querySelector('[data-role=group]')).toBeNull()

    await pick(dlg, '同组任选其一')
    expect(button('保存', dlg).disabled).toBe(true)
    const group = page.findAllComponents(ElSelect).find((s) => dlg.querySelector('[data-role=group]')!.contains(s.element))!
    expect(all('.el-select-dropdown__item', document.body).map((o) => text(o)).filter((t) => t.includes('证明'))).toEqual(['生产能力的证明', '自有品牌的证明'])
    group.vm.$emit('update:modelValue', '生产能力的证明')
    await type(dlg.querySelector('textarea')!, '危险化学品等须取得的')
    await click(button('保存', dlg))
    expect(last('createAdminQualificationMaterialItem').body).toEqual({ scope: 'ALL', name: '安全生产许可证', checkPoint: '危险化学品等须取得的', requirement: 'ANY_OF_GROUP', groupName: '生产能力的证明' })
    expect(messages()).toEqual(['材料已增加，对以后提交的申请生效'])
    expect(items()).toHaveLength(9)
    expect(items()[8]).toEqual(['全部品类', '安全生产许可证危险化学品等须取得的', '同组任选其一生产能力的证明', '', '编辑'])
  })

  it('保存没成（被别人改过，3769）：弹窗留着，清单重新读一遍', async () => {
    await open()
    await toTab('cfg')
    await click(button('编辑', all('#pane-cfg [data-role=item]')[0]))
    const dlg = dialog()
    const before = count('listAdminQualificationMaterialItems')
    kit.override = (req) => (req.operationId === 'updateAdminQualificationMaterialItem' ? new Response(JSON.stringify({ code: 3769, message: '这一项刚被别人改过，请刷新后再改', requestId: 'r', data: null }), { status: 409 }) : undefined)
    await click(button('保存', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([3769])
    expect(openTitles()).toEqual(['编辑材料'])
    expect(count('listAdminQualificationMaterialItems')).toBe(before + 1)
  })

  it('清单取不到：说明没有取到，可以重新加载', async () => {
    await open()
    kit.fault = { code: 5001, operationId: 'listAdminQualificationMaterialItems' }
    const cfg = await toTab('cfg')
    expect(text(cfg.querySelector('[data-role=empty]'))).toBe('材料清单没有取到，请稍后重试。重新加载')
    kit.fault = null
    await click(button('重新加载', cfg))
    expect(items()).toHaveLength(8)
  })
})

describe('厂家资格审核：操作记录', () => {
  it('四列照原型，新的在前；一页 20 条，“加载更多”接着取', async () => {
    await open()
    const card = recordsCard()
    expect(headers(card)).toEqual(['时间', '操作人', '对象', '操作与依据'])
    expect(last('listAdminQualificationRecords').query).toEqual({ pageSize: 20 })
    expect(rows(card)).toHaveLength(20)
    expect(rows(card).slice(0, 7)).toEqual([
      ['2026-11-24 09:30', '企业管理员', `${ENT.first} · 资格申请`, '企业提交申请'],
      ['2026-11-23 11:20', '企业管理员', `${ENT.change} · 资格申请`, '企业提交申请'],
      ['2026-11-23 09:30', '企业管理员', `${ENT.nonSteel} · 资格申请`, '企业提交申请'],
      ['2026-11-22 15:00', OTHER, `${ENT.second} · 资格申请`, '初审通过，转复核。依据：排污许可证登记的生产场所与申报一致；商标注册人为本企业'],
      ['2026-11-22 09:30', '企业管理员', `${ENT.second} · 资格申请`, '企业提交申请'],
      ['2026-11-21 16:40', OTHER, `${ENT.suspended} · 资格状态`, '暂停资格。原因：经营范围变更，不再生产；依据：工商登记的经营范围已去掉“制造”，通知企业 10 个工作日内补充材料'],
      ['2026-11-21 15:00', OTHER, `${ENT.supplement} · 资格申请`, '要求补充。要补充的内容：请补充排污许可证，登记的生产经营场所要与申报的品类一致'],
    ])
    await click(button('加载更多', card))
    expect(last('listAdminQualificationRecords').query.cursor).toBeTruthy()
    expect(rows(card)).toHaveLength(22)
    expect(hasButton('加载更多', card)).toBe(false)
  })

  it('一条都没有、取不到', async () => {
    kit.override = (req) => (req.operationId === 'listAdminQualificationRecords' ? { items: [] } : undefined)
    await open()
    expect(emptyText(recordsCard())).toBe('还没有操作记录')
    kit.override = null
    kit.wrapper!.unmount()
    kit.fault = { code: 5001, operationId: 'listAdminQualificationRecords' }
    await open()
    expect(emptyText(recordsCard())).toBe('操作记录没有取到，请稍后重试。重新加载')
    kit.fault = null
    await click(button('重新加载', recordsCard()))
    expect(rows(recordsCard())).toHaveLength(20)
  })
})
