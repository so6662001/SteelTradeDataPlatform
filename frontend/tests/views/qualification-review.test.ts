/* PG-O03 厂家资格审核：标题区、指标卡、页签、“资格申请”页签和审核弹窗（初审、复核、只看、资格变更），
 * 以及空数据、加载中、出错几种状态。另外三个页签和操作记录在 qualification-review.tabs.test.ts。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路）。 */
import { ElDatePicker, ElSelect, ElSwitch } from 'element-plus'
import { describe, expect, it } from 'vitest'
import type { QualificationApplicationPage } from '@/api/sdp-biz-api'
import {
  ENT,
  ME,
  OTHER,
  all,
  bizError,
  button,
  buttons,
  click,
  count,
  descriptionsOf,
  emptyText,
  hasButton,
  headers,
  kit,
  last,
  messages,
  open,
  openApplication,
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
  type,
  until,
  useKit,
} from './qualification-review.kit'

useKit()

const queueRows = (): string[][] => rows(pane('queue'))

/** 初审弹窗里把该看的都看了、结论都给了，只差写依据 */
async function fillFirstReview(dlg: HTMLElement): Promise<void> {
  for (const m of all('[data-role=mat]', dlg)) {
    await click(button('查看', m))
    await pick(m, '相符')
  }
  for (const c of all('[data-role=check]', dlg)) await pick(c, radios(c)[0].label)
  for (const x of all('[data-role=cat]', dlg)) if (radios(x).length) await pick(x, '登记')
}

describe('厂家资格审核：页面的区块', () => {
  it('标题区的说明和两个按钮；没有原型演示用的“当前操作人”', async () => {
    await open()
    expect(text(document.querySelector('.stp-page-head p'))).toBe(
      '审核企业的厂家资格申请：逐个大类核实是否自产并记录自产的品名、品牌是否归其所有、是否有集团关联企业。初审和复核由两人完成；通过后登记资格品类、把品牌关联到购买主体，并设有效期。登记的资格品类就是这家厂家的可见范围。',
    )
    const head = document.querySelector('.stp-page-head')!
    expect(buttons(head)).toEqual(['可见范围管理', '企业管理'])
    expect(text(head)).not.toContain('当前操作人')
    await click(button('可见范围管理', head))
    await until(() => kit.router!.currentRoute.value.path !== '/admin/qualification-review', '跳转')
    expect(kit.router!.currentRoute.value.path).toBe('/admin/scope')
  })

  it('“企业管理”按钮去企业管理', async () => {
    await open()
    await click(button('企业管理', document.querySelector('.stp-page-head')!))
    await until(() => kit.router!.currentRoute.value.path !== '/admin/qualification-review', '跳转')
    expect(kit.router!.currentRoute.value.path).toBe('/admin/enterprises')
  })

  it('提醒条：登记的资格品类就是可见范围，带去可见范围管理的链接', async () => {
    await open()
    const alert = document.querySelector('.stp-content > .el-alert')!
    expect(text(alert)).toBe(
      '登记的资格品类就是可见范围。厂家只能查看资格品类所在大类的聚合数据，名录也只列经营这些大类的企业。所以要逐个大类核实自产证明、只登记材料能证明的大类，并记录每个大类自产的品名（品类树调整时按品名迁移）。同一集团的成员各自的资格大类合并为购买主体的可见范围。资格通过后的增加、减少、到期和撤销在 可见范围管理 里执行。',
    )
    expect(alert.querySelector('a')!.getAttribute('href')).toBe('/admin/scope')
  })

  it('五张指标卡：数是接口给的，通过率是页面拿通过和驳回的份数算的', async () => {
    await open()
    expect(statCards()).toEqual([
      { label: '待初审', value: '3项', foot: '最早一项已等待 24 小时' },
      { label: '待复核', value: '1项', foot: '复核人须与初审人不同' },
      { label: '60 天内到期', value: '1家', foot: '已发起复核 0' },
      { label: '已取得资格的厂家', value: '3家', foot: '钢材 3非钢材 0两类都有 0' },
      { label: '近 90 天通过率', value: '50.0%', foot: '平均在审 7.5 小时' },
    ])
  })

  it('指标取不到：五张卡都写“—”，不写 0', async () => {
    kit.fault = { code: 5001, operationId: 'getAdminQualificationOverview' }
    await open()
    expect(statCards().map((c) => [c.label, c.value])).toEqual([
      ['待初审', '—项'],
      ['待复核', '—项'],
      ['— 天内到期', '—家'],
      ['已取得资格的厂家', '—家'],
      ['近 — 天通过率', '—%'],
    ])
    expect(statCards().map((c) => c.foot)).toEqual(['最早一项已等待 — 小时', '复核人须与初审人不同', '已发起复核 —', '钢材 —非钢材 —两类都有 —', '平均在审 — 小时'])
    expect(document.querySelector('#tab-queue .el-badge')).toBeNull()
  })

  it('这些天里没有有结论的申请：通过率写“—”，不写 0%', async () => {
    kit.override = (req) => (req.operationId === 'getAdminQualificationOverview' ? kit.passthrough(req).then((o) => ({ ...(o as object), recentPassed: 0, recentRejected: 0, averageReviewHours: undefined })) : undefined)
    await open()
    expect(statCards()[4]).toEqual({ label: '近 90 天通过率', value: '—%', foot: '平均在审 — 小时' })
  })

  it('四个页签，“资格申请”带待初审加待复核的份数；下面是操作记录', async () => {
    await open()
    expect(all('.el-tabs__item').map((t) => text(t))).toEqual(['资格申请 4', '到期复核与资格状态', '按资格品类统计', '材料清单配置'])
    expect(document.querySelector('#tab-queue')!.classList.contains('is-active')).toBe(true)
    expect(text(recordsCard().querySelector('.card-title'))).toBe('操作记录审核结论和依据留痕')
  })
})

describe('厂家资格审核：资格申请', () => {
  it('筛选栏照原型四项；没有“原型展示 N 项示例”', async () => {
    const page = await open()
    const bar = pane('queue').querySelector('.filter-bar')!
    expect(page.findAllComponents(ElSelect).filter((s) => bar.contains(s.element)).map((s) => s.props('placeholder'))).toEqual(['全部状态', '全部类型', '钢材 / 非钢材'])
    expect(bar.querySelector<HTMLInputElement>('.el-input__inner')!.placeholder).toBe('企业名称')
    expect(text(bar)).not.toContain('示例')
  })

  it('列表：七列照原型；待初审、资格变更、待复核、待补充、已驳回、已通过各是什么样', async () => {
    await open()
    expect(headers(pane('queue'))).toEqual(['申请企业', '申报的资格品类', '申报的品牌', '提交时间', '系统提示', '状态', '操作'])
    expect(queueRows().slice(0, 6)).toEqual([
      [`${ENT.first}QA202611240001 · 首次申请`, '建筑钢材热轧板卷', '佛山', '2026-11-24 09:30已等待 0 小时', '—', '待初审', '初审'],
      [`${ENT.change}QA202611230010 · 资格变更`, '中厚板在已登记的资格大类之外，申请增加', '—', '2026-11-23 11:20已等待 22 小时', '—', '待初审', '初审'],
      [`${ENT.nonSteel}QA202611230002 · 首次申请`, '配套辅材', '南京', '2026-11-23 09:30已等待 24 小时', '—', '待初审', '初审'],
      [`${ENT.second}QA202611220003 · 首次申请`, '管材', '苏州', '2026-11-22 09:30已等待 48 小时', '—', `待复核初审 ${OTHER}`, '复核'],
      [`${ENT.supplement}QA202611210004 · 首次申请`, '中厚板配套辅材', '郑州', '2026-11-21 09:30已等待 72 小时', '—', `待补充初审 ${OTHER}`, '查看'],
      [`${ENT.rejected}QA202611150005 · 首次申请`, '型钢', '天津', '2026-11-15 09:30用时 5 小时', '—', `已驳回初审 ${OTHER}`, '查看'],
    ])
    expect(queueRows()).toHaveLength(10)
    expect(queueRows()[6][5]).toBe(`已通过初审 ${OTHER} · 复核 ${ME}`)
    /* 非钢材的大类用另一种颜色的标签 */
    expect(all('.unit-pill.ns', pane('queue')).map((p) => text(p))).toEqual(['配套辅材', '配套辅材'])
    expect(text(pane('queue').querySelector('.el-table')!.nextElementSibling)).toBe(
      '只做贸易的企业、资讯机构不具备购买资格；委托他人生产、自己没有生产场所的品牌方一期不纳入。生产兼做贸易的按生产主体认定，贸易业务走下游身份。认定口径待业务方确认',
    )
  })

  it('系统提示是接口给的句子，一条一行', async () => {
    kit.override = (req) =>
      req.operationId === 'listAdminQualificationApplications'
        ? kit.passthrough(req).then((p) => {
            const page = p as QualificationApplicationPage
            page.items[0].hints = ['同名品牌已关联到其他购买主体', '这是第 2 次提交']
            return page
          })
        : undefined
    await open()
    expect(all('.flag', rowOf(pane('queue'), ENT.first)).map((f) => text(f))).toEqual(['同名品牌已关联到其他购买主体', '这是第 2 次提交'])
  })

  it('四个筛选都交给接口：状态、种类、钢材非钢材、企业名称（停一下再查）', async () => {
    const page = await open()
    const bar = pane('queue').querySelector('.filter-bar')!
    const [status, kind, steel] = page.findAllComponents(ElSelect).filter((s) => bar.contains(s.element))
    expect(last('listAdminQualificationApplications').query).toEqual({ pageSize: 20 })

    status.vm.$emit('update:modelValue', 'PENDING_FIRST')
    await settle()
    expect(last('listAdminQualificationApplications').query).toEqual({ status: 'PENDING_FIRST', pageSize: 20 })
    expect(queueRows().map((r) => r[5])).toEqual(['待初审', '待初审', '待初审'])

    kind.vm.$emit('update:modelValue', 'CHANGE')
    await settle()
    expect(last('listAdminQualificationApplications').query).toEqual({ status: 'PENDING_FIRST', type: 'CHANGE', pageSize: 20 })
    expect(queueRows().map((r) => r[0])).toEqual([`${ENT.change}QA202611230010 · 资格变更`])

    /* 点下拉框的清除按钮，组件给的是 undefined，不是空串 */
    status.vm.$emit('update:modelValue', undefined)
    kind.vm.$emit('update:modelValue', undefined)
    steel.vm.$emit('update:modelValue', 'ns')
    await settle()
    expect(last('listAdminQualificationApplications').query).toEqual({ steel: false, pageSize: 20 })
    expect(queueRows().map((r) => r[0].split('QA')[0])).toEqual([ENT.nonSteel, ENT.supplement])
    steel.vm.$emit('update:modelValue', 'steel')
    await settle()
    expect(last('listAdminQualificationApplications').query).toEqual({ steel: true, pageSize: 20 })

    steel.vm.$emit('update:modelValue', undefined)
    await settle()
    expect(last('listAdminQualificationApplications').query).toEqual({ pageSize: 20 })
    expect(queueRows()).toHaveLength(10)
    const before = count('listAdminQualificationApplications')
    await type(bar.querySelector('.el-input__inner')!, ' 苏州 ')
    expect(count('listAdminQualificationApplications')).toBe(before)
    await until(() => count('listAdminQualificationApplications') > before, '按企业名称查')
    expect(last('listAdminQualificationApplications').query).toEqual({ keyword: '苏州', pageSize: 20 })
    expect(queueRows().map((r) => r[0].split('QA')[0])).toEqual([ENT.second])

    await type(bar.querySelector('.el-input__inner')!, '没有这家')
    await until(() => last('listAdminQualificationApplications').query.keyword === '没有这家', '按企业名称查')
    expect(emptyText(pane('queue'))).toBe('没有符合条件的申请，请调整筛选条件')
  })

  it('一页 20 份，还有的时候出“加载更多”，接着上一页的游标取', async () => {
    kit.override = (req) => {
      if (req.operationId !== 'listAdminQualificationApplications') return undefined
      const query = req.query as { cursor?: string }
      return kit.passthrough({ ...req, query: { ...query, pageSize: 4 } })
    }
    await open()
    expect(queueRows()).toHaveLength(4)
    const more = button('加载更多', pane('queue'))
    await click(more)
    expect(last('listAdminQualificationApplications').query.cursor).toBeTruthy()
    expect(queueRows()).toHaveLength(8)
    await click(button('加载更多', pane('queue')))
    expect(queueRows()).toHaveLength(10)
    expect(hasButton('加载更多', pane('queue'))).toBe(false)
  })

  it('一份申请都没有：写“还没有厂家资格申请”', async () => {
    kit.override = (req) => (req.operationId === 'listAdminQualificationApplications' ? { items: [] } : undefined)
    await open()
    expect(emptyText(pane('queue'))).toBe('还没有厂家资格申请')
  })

  it('列表取不到：说明没有取到，可以重新加载', async () => {
    kit.fault = { code: 5001, operationId: 'listAdminQualificationApplications' }
    await open()
    expect(emptyText(pane('queue'))).toBe('申请列表没有取到，请稍后重试。重新加载')
    expect(kit.errors.map((e) => e.code)).toContain(5001)
    kit.fault = null
    await click(button('重新加载', pane('queue')))
    expect(queueRows()).toHaveLength(10)
  })

  it('还在取的时候表上转圈，不显示“还没有申请”', async () => {
    kit.delay = 300
    await open()
    /* jsdom 里收起的动画走不完，转圈的那一层收起以后还留在页面上（带着 leave 的样式类），不算 */
    const spinning = (): boolean => pane('queue').querySelector('.el-loading-mask:not(.el-loading-fade-leave-active)') !== null
    expect(spinning()).toBe(true)
    expect(emptyText(pane('queue'))).toBe('')
    await until(() => queueRows().length === 10, '列表取到')
    expect(spinning()).toBe(false)
  })
})

describe('厂家资格审核：初审', () => {
  it('弹窗的内容照原型：左边申报内容和证明材料，右边四项审核内容、逐个大类核实、通过后登记、结论', async () => {
    await open()
    const dlg = await openApplication(ENT.first)
    expect(openTitles()).toEqual([`初审 · ${ENT.first}`])
    expect(all('.sec-title', dlg).map((s) => text(s))).toEqual([
      '申报内容QA202611240001 · 首次申请 · 2026-11-24 09:30 提交',
      '证明材料逐项打开核对后给出结论',
      '审核内容四项都要给出结论',
      '逐个大类核实每个申报的大类分别核对自产证明，记录自产的品名',
      '通过后登记品牌关联、关联企业、有效期',
      '结论',
    ])
    expect(descriptionsOf(dlg)).toEqual({
      申请企业: ENT.first,
      申报的资格品类: '建筑钢材热轧板卷',
      自产的货物: '建筑钢材：螺纹钢、盘螺；热轧板卷：热轧卷板、热轧带钢',
      申报的品牌: '佛山（建筑钢材、热轧板卷）',
      申报的关联企业: '未申报',
      营业执照经营范围: '—营业执照经营范围现在没有接口（企业认证的资料在货袋子平台），审核时请在企业认证里核对',
      企业认证: '已认证',
    })
    expect(all('[data-role=mat]', dlg).map((m) => [text(m.querySelector('b')), text(m.querySelector('.d')), text(m.querySelector('button')), radios(m).map((r) => [r.label, r.disabled])])).toEqual([
      ['营业执照', '营业执照.pdf · 经营范围含相应产品的生产、制造或加工', '查看', [['相符', true], ['不符', true]]],
      ['排污许可证或排污登记回执', '排污许可证.pdf · 生产能力的证明；登记的生产经营场所与申报的品类相符', '查看', [['相符', true], ['不符', true]]],
      ['商标注册证或授权文件', '商标注册证.pdf · 自有品牌的证明；每个品牌一份', '查看', [['相符', true], ['不符', true]]],
      ['近一年的产品质量证明书样本（建筑钢材）', '建筑钢材-质量证明书样本.pdf · 每个资格品类至少一份，核对自产品类', '查看', [['相符', true], ['不符', true]]],
      ['近一年的产品质量证明书样本（热轧板卷）', '热轧板卷-质量证明书样本.pdf · 每个资格品类至少一份，核对自产品类', '查看', [['相符', true], ['不符', true]]],
    ])
    expect(all('[data-role=check]', dlg).map((c) => [text(c.querySelector('b')), radios(c).map((r) => r.label)])).toEqual([
      ['是否有自己的生产能力', ['是', '否']],
      ['资格品类是否在受理范围内', ['在', '不在']],
      ['品牌是否归其所有', ['是', '否']],
      ['集团关联企业是否已核对', ['已核对', '有疑问']],
    ])
    expect(text(dlg.querySelector('[data-role=check] .d'))).toBe('有自己的生产场所，申报的货物由本企业生产；只做贸易、委托他人生产的不通过。各大类是否自产在下面逐个核实')
    expect(all('.cat-rv th', dlg).map((th) => text(th))).toEqual(['申报的大类', '自产证明', '自产的品名', '是否登记'])
    expect(all('[data-role=cat]', dlg).map((x) => [text(x.children[0]), text(x.children[1]), radios(x).map((r) => [r.label, r.disabled])])).toEqual([
      ['建筑钢材', '近一年的产品质量证明书样本 查看', [['登记', true], ['不登记', true]]],
      ['热轧板卷', '近一年的产品质量证明书样本 查看', [['登记', true], ['不登记', true]]],
    ])
    expect(text(dlg.querySelector('[data-role=scope-tip]'))).toBe('还没有选定要登记的大类。')
    expect(dlg.querySelector('[data-role=scope-tip]')!.classList.contains('orange')).toBe(true)
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['关联品牌', '关联企业', '有效期至'])
    expect(all('[data-role=brand]', dlg).map((b) => all('td', b).map((td) => text(td)))).toEqual([['佛山', '建筑钢材、热轧板卷', '复核通过时关联字典里的同名品牌', '']])
    const page = kit.wrapper!
    expect(page.findAllComponents(ElDatePicker).find((d) => dlg.contains(d.element))!.props('modelValue')).toBe('2027-11-23')
    /* 结论照 PRD 是三种：通过、驳回、要求补充 */
    expect(radios(dlg.querySelector('[data-role=result]')!).map((r) => [r.label, r.checked])).toEqual([
      ['初审通过，转另一人复核', true],
      ['驳回', false],
      ['要求补充', false],
    ])
    expect(dlg.querySelector('textarea')!.placeholder).toBe('结论的依据（必填）')
    expect(text(dlg.querySelector('[data-role=block]'))).toBe('请填写结论的依据')
    expect(buttons(dlg.querySelector('.el-dialog__footer')!)).toEqual(['取消', '提交初审结论'])
    expect(button('提交初审结论', dlg).disabled).toBe(true)
    await click(button('取消', dlg))
    expect(openTitles()).toEqual([])
  })

  it('“查看”真的打开文件：向后端要下载地址，在新窗口打开；看过才能给相符不符', async () => {
    await open()
    const dlg = await openApplication(ENT.first)
    const [license] = all('[data-role=mat]', dlg)
    await click(button('查看', license))
    const link = last('getAdminQualificationMaterialLink')
    expect(link.path.applicationId).toBe('7510000000000000008')
    expect(kit.windowOpen).toHaveBeenCalledTimes(1)
    expect(kit.windowOpen!.mock.calls[0]).toEqual([`/mock/qualification-materials/${String(link.path.materialId)}/${encodeURIComponent('营业执照.pdf')}`, '_blank', 'noopener'])
    expect(text(license.querySelector('button'))).toBe('已查看')
    expect(radios(license).map((r) => r.disabled)).toEqual([false, false])
    /* 别的材料还没看 */
    expect(radios(all('[data-role=mat]', dlg)[1]).map((r) => r.disabled)).toEqual([true, true])
  })

  it('下载地址没要到：不算看过', async () => {
    await open()
    const dlg = await openApplication(ENT.first)
    kit.fault = { code: 5001, operationId: 'getAdminQualificationMaterialLink' }
    const [license] = all('[data-role=mat]', dlg)
    await click(button('查看', license))
    expect(kit.windowOpen).not.toHaveBeenCalled()
    expect(text(license.querySelector('button'))).toBe('查看')
    expect(radios(license).map((r) => r.disabled)).toEqual([true, true])
  })

  it('大类那一行的“查看”打开这个大类的自产证明，看过才能选登记不登记；不登记的大类不记品名', async () => {
    const page = await open()
    const dlg = await openApplication(ENT.first)
    const [construction, coil] = all('[data-role=cat]', dlg)
    await click(construction.querySelector('a')!)
    expect(kit.windowOpen!.mock.calls.map((c) => decodeURIComponent(String(c[0])).split('/').at(-1))).toEqual(['建筑钢材-质量证明书样本.pdf'])
    expect(text(construction.querySelector('a'))).toBe('已查看')
    expect(radios(construction).map((r) => r.disabled)).toEqual([false, false])
    expect(radios(coil).map((r) => r.disabled)).toEqual([true, true])
    /* 证明材料那边对应的一份也成了已查看 */
    expect(all('[data-role=mat]', dlg).map((m) => text(m.querySelector('button')))).toEqual(['查看', '查看', '查看', '已查看', '查看'])

    await pick(construction, '登记')
    expect(text(dlg.querySelector('[data-role=scope-tip]'))).toBe('通过后的可见范围：建筑钢材。这家厂家只能查看这 1 个大类的聚合数据，名录只列经营这些大类的企业；其他大类不出现在它的筛选项和结果里。')
    expect(dlg.querySelector('[data-role=scope-tip]')!.classList.contains('blue')).toBe(true)

    await click(coil.querySelector('a')!)
    await pick(coil, '不登记')
    expect(coil.classList.contains('off')).toBe(true)
    const products = page.findAllComponents(ElSelect).filter((s) => coil.contains(s.element))[0]
    expect([products.props('modelValue'), products.props('disabled')]).toEqual([[], true])
    expect(text(dlg.querySelector('[data-role=scope-tip]'))).toBe(
      '通过后的可见范围：建筑钢材。这家厂家只能查看这 1 个大类的聚合数据，名录只列经营这些大类的企业；其他大类不出现在它的筛选项和结果里。 不登记：热轧板卷，它看不到这个大类的数据。',
    )
  })

  it('初审通过：材料、四项、大类都给了结论、写了依据才能提交；提交的内容给全，列表、指标卡、操作记录跟着变', async () => {
    await open()
    const dlg = await openApplication(ENT.first)
    await type(dlg.querySelector('textarea')!, ' 排污许可证登记的生产场所与申报一致 ')
    const block = (): string => text(dlg.querySelector('[data-role=block]'))
    expect(block()).toBe('证明材料要逐项查看并给出结论')
    const mats = all('[data-role=mat]', dlg)
    for (const m of mats) {
      await click(button('查看', m))
      await pick(m, '相符')
    }
    expect(block()).toBe('四项审核内容都要给出结论')
    await pick(mats[1], '不符')
    expect(block()).toBe('有材料不符，不能通过')
    await pick(mats[1], '相符')
    const checks = all('[data-role=check]', dlg)
    for (const c of checks) await pick(c, radios(c)[0].label)
    await pick(checks[0], '否')
    expect(block()).toBe('有审核内容不满足，不能通过')
    await pick(checks[0], '是')
    expect(block()).toBe('申报的每个大类都要查看自产证明并选择是否登记')
    const [construction, coil] = all('[data-role=cat]', dlg)
    await pick(construction, '登记')
    await pick(coil, '不登记')
    expect(dlg.querySelector('[data-role=block]')).toBeNull()
    expect(button('提交初审结论', dlg).disabled).toBe(false)

    await click(button('提交初审结论', dlg))
    const sent = last('firstReviewAdminQualificationApplication')
    expect(sent.path).toEqual({ applicationId: '7510000000000000008' })
    expect(sent.body).toMatchObject({
      result: 'PASS',
      basis: '排污许可证登记的生产场所与申报一致',
      checks: [
        { check: 'CAPACITY', satisfied: true },
        { check: 'IN_SCOPE', satisfied: true },
        { check: 'BRAND_OWNED', satisfied: true },
        { check: 'AFFILIATES_CHECKED', satisfied: true },
      ],
      categories: [
        { categoryCode: 'CONSTRUCTION_STEEL', decision: 'REGISTER', productIds: ['CONSTRUCTION_STEEL-1', 'CONSTRUCTION_STEEL-2'] },
        { categoryCode: 'HOT_ROLLED_COIL', decision: 'NOT_REGISTER' },
      ],
      affiliates: [],
      validTo: '2027-11-23',
    })
    const body = sent.body as { materials: { verdict: string }[]; brands: { link: boolean }[] }
    expect(body.materials.map((m) => m.verdict)).toEqual(['MATCHED', 'MATCHED', 'MATCHED', 'MATCHED', 'MATCHED'])
    expect(body.brands.map((b) => b.link)).toEqual([true])
    expect(messages()).toEqual(['初审结论已提交，等待另一人复核'])
    expect(openTitles()).toEqual([])

    expect(queueRows()[0].slice(5)).toEqual([`待复核初审 ${ME}`, '复核'])
    expect(statCards().slice(0, 2).map((c) => c.value)).toEqual(['2项', '2项'])
    expect(rows(recordsCard())[0]).toEqual(['2026-11-24 10:00', ME, `${ENT.first} · 资格申请`, '初审通过，转复核。依据：排污许可证登记的生产场所与申报一致'])
  })

  it('驳回只要写原因：已经给出的结论一并带上，状态变成已驳回', async () => {
    await open()
    const dlg = await openApplication(ENT.nonSteel)
    await pick(dlg.querySelector('[data-role=result]')!, '驳回')
    expect(dlg.querySelector('textarea')!.placeholder).toBe('驳回或退回的原因，以及需要补充的材料（必填）')
    expect(text(dlg.querySelector('[data-role=block]'))).toBe('请填写原因')
    const [license] = all('[data-role=mat]', dlg)
    await click(button('查看', license))
    await pick(license, '不符')
    await type(dlg.querySelector('textarea')!, '只做贸易，没有生产场所')
    expect(dlg.querySelector('[data-role=block]')).toBeNull()
    await click(button('提交初审结论', dlg))
    const body = last('firstReviewAdminQualificationApplication').body as Record<string, unknown>
    expect(body).toMatchObject({ result: 'REJECT', basis: '只做贸易，没有生产场所', checks: [], categories: [] })
    expect((body.materials as { verdict: string }[]).map((m) => m.verdict)).toEqual(['UNMATCHED'])
    expect('brands' in body || 'validTo' in body || 'affiliates' in body).toBe(false)
    expect(messages()).toEqual(['已驳回，原因已通知企业'])
    expect(rowOf(pane('queue'), ENT.nonSteel).textContent).toContain('已驳回')
    expect(statCards()[0].value).toBe('2项')
  })

  it('要求补充：状态变成待补充，再打开只能看，结论框是橙色的', async () => {
    await open()
    let dlg = await openApplication(ENT.nonSteel)
    await pick(dlg.querySelector('[data-role=result]')!, '要求补充')
    await type(dlg.querySelector('textarea')!, '请补充检验报告')
    await click(button('提交初审结论', dlg))
    expect(last('firstReviewAdminQualificationApplication').body).toMatchObject({ result: 'SUPPLEMENT', basis: '请补充检验报告' })
    expect(messages()).toEqual(['已要求补充，要补充的内容已通知企业'])
    const row = rowOf(pane('queue'), ENT.nonSteel)
    expect(all('td', row).slice(5).map((td) => text(td))).toEqual([`待补充初审 ${ME}`, '查看'])

    dlg = await openApplication(ENT.nonSteel)
    expect(openTitles()).toEqual([`查看 · ${ENT.nonSteel}`])
    const box = dlg.querySelector('[data-role=first-conclusion]')!
    expect(box.classList.contains('orange')).toBe(true)
    expect(text(box)).toBe(`初审要求补充 ${ME} · 2026-11-24 10:00请补充检验报告`)
    expect(dlg.querySelector('[data-role=result]')).toBeNull()
    expect(buttons(dlg.querySelector('.el-dialog__footer')!)).toEqual(['关闭'])
  })

  it('品牌已经关联到别的购买主体：开关关着不能开，不能通过', async () => {
    kit.override = (req) =>
      req.operationId === 'getAdminQualificationApplication'
        ? kit.passthrough(req).then((d) => {
            const detail = d as { application: { brands: { clashWith?: string }[] }; hints: string[] }
            detail.application.brands[0].clashWith = '乙钢铁集团'
            detail.hints = ['品牌“佛山”已关联到 乙钢铁集团']
            return detail
          })
        : undefined
    const page = await open()
    const dlg = await openApplication(ENT.first)
    expect(text(dlg.querySelector('[data-role=hints]'))).toBe('系统提示：· 品牌“佛山”已关联到 乙钢铁集团')
    const brand = dlg.querySelector('[data-role=brand]')!
    expect(text(brand.children[2])).toBe('已关联到 乙钢铁集团')
    const link = page.findAllComponents(ElSwitch).find((s) => brand.contains(s.element))!
    expect([link.props('modelValue'), link.props('disabled')]).toEqual([false, true])
    await fillFirstReview(dlg)
    await type(dlg.querySelector('textarea')!, '核对相符')
    expect(text(dlg.querySelector('[data-role=block]'))).toBe('有品牌已关联到其他购买主体，须先核实归属')
    expect(button('提交初审结论', dlg).disabled).toBe(true)
  })

  it('后端不让过（比如条件没满足）：提示由请求层给，弹窗留着，填的内容还在', async () => {
    await open()
    const dlg = await openApplication(ENT.first)
    await fillFirstReview(dlg)
    await type(dlg.querySelector('textarea')!, '核对相符')
    kit.override = (req) => (req.operationId === 'firstReviewAdminQualificationApplication' ? bizError(3762, '初审通过的条件还没有满足：品牌“佛山”已关联到其他购买主体') : undefined)
    await click(button('提交初审结论', dlg))
    expect(kit.errors.map((e) => [e.code, e.message])).toEqual([[3762, '初审通过的条件还没有满足：品牌“佛山”已关联到其他购买主体']])
    expect(messages()).toEqual([])
    expect(openTitles()).toEqual([`初审 · ${ENT.first}`])
    expect(dlg.querySelector('textarea')!.value).toBe('核对相符')
    expect(queueRows()[0][5]).toBe('待初审')
  })

  it('申请的详情取不到：弹窗里说明没有取到，可以重新加载', async () => {
    await open()
    kit.fault = { code: 5001, operationId: 'getAdminQualificationApplication' }
    const dlg = await openApplication(ENT.first)
    expect(text(dlg.querySelector('[data-role=rv-loading]'))).toBe('这份申请没有取到，请稍后重试。重新加载')
    expect(buttons(dlg.querySelector('.el-dialog__footer')!)).toEqual(['关闭'])
    kit.fault = null
    await click(button('重新加载', dlg))
    expect(descriptionsOf(dlg).申请企业).toBe(ENT.first)
  })
})

describe('厂家资格审核：复核', () => {
  it('初审填的内容都只能看；显示初审结论；复核结论照 PRD 是通过、退回初审、驳回', async () => {
    const page = await open()
    const dlg = await openApplication(ENT.second)
    expect(openTitles()).toEqual([`复核 · ${ENT.second}`])
    expect(all('.sec-title', dlg).map((s) => text(s)).slice(4)).toEqual(['通过后登记品牌关联、关联企业、有效期', '初审结论', '复核结论'])
    expect(all('[data-role=mat]', dlg).flatMap((m) => radios(m)).every((r) => r.disabled)).toBe(true)
    expect(all('[data-role=mat]', dlg).map((m) => radios(m).find((r) => r.checked)?.label)).toEqual(['相符', '相符', '相符', '相符'])
    expect(all('[data-role=check]', dlg).map((c) => radios(c).map((r) => [r.checked, r.disabled]))).toEqual(Array(4).fill([[true, true], [false, true]]))
    const cat = dlg.querySelector('[data-role=cat]')!
    expect(radios(cat)).toEqual([
      { label: '登记', checked: true, disabled: true },
      { label: '不登记', checked: false, disabled: true },
    ])
    expect(cat.querySelector('a')).toBeNull()
    const inside = <T>(list: T[], el: (x: T) => Element): T[] => list.filter((x) => dlg.contains(el(x)))
    expect(inside(page.findAllComponents(ElSelect), (s) => s.element).every((s) => s.props('disabled'))).toBe(true)
    expect(inside(page.findAllComponents(ElSwitch), (s) => s.element).map((s) => [s.props('modelValue'), s.props('disabled')])).toEqual([[true, true]])
    expect(inside(page.findAllComponents(ElDatePicker), (s) => s.element).map((s) => s.props('disabled'))).toEqual([true])
    const first = dlg.querySelector('[data-role=first-conclusion]')!
    expect(first.classList.contains('green')).toBe(true)
    expect(text(first)).toBe(`初审通过 ${OTHER} · 2026-11-22 15:00排污许可证登记的生产场所与申报一致；商标注册人为本企业`)
    expect(radios(dlg.querySelector('[data-role=result]')!).map((r) => [r.label, r.checked])).toEqual([
      ['复核通过，资格生效', true],
      ['退回初审', false],
      ['驳回', false],
    ])
    expect(text(dlg.querySelector('[data-role=block]'))).toBe('请填写结论的依据')
    expect(buttons(dlg.querySelector('.el-dialog__footer')!)).toEqual(['取消', '提交复核结论'])
    /* 初审人是别人，不提醒 */
    expect(dlg.querySelector('.el-alert')).toBeNull()
    /* 复核的人也能打开材料看 */
    await click(button('已查看', all('[data-role=mat]', dlg)[0]))
    expect(kit.windowOpen).toHaveBeenCalledTimes(1)
  })

  it('复核通过：只送结论和依据；资格生效，申请变成已通过', async () => {
    await open()
    const dlg = await openApplication(ENT.second)
    await type(dlg.querySelector('textarea')!, '复核无异议')
    await click(button('提交复核结论', dlg))
    const sent = last('secondReviewAdminQualificationApplication')
    expect([sent.path, sent.body]).toEqual([{ applicationId: '7510000000000000024' }, { result: 'PASS', basis: '复核无异议' }])
    expect(messages()).toEqual(['复核通过：资格已生效，品牌已关联到该购买主体，并通知企业'])
    expect(all('td', rowOf(pane('queue'), ENT.second)).slice(5).map((td) => text(td))).toEqual([`已通过初审 ${OTHER} · 复核 ${ME}`, '查看'])
    expect(statCards().map((c) => c.value)).toEqual(['3项', '0项', '1家', '4家', '66.7%'])
    expect(rows(recordsCard())[0]).toEqual(['2026-11-24 10:00', ME, `${ENT.second} · 资格申请`, '复核通过，资格生效。依据：复核无异议'])
  })

  it('退回初审：申请回到待初审；再打开，上一次的初审结论和退回的原因都在，初审的人接着改', async () => {
    await open()
    let dlg = await openApplication(ENT.second)
    await pick(dlg.querySelector('[data-role=result]')!, '退回初审')
    expect(text(dlg.querySelector('[data-role=block]'))).toBe('请填写原因')
    await type(dlg.querySelector('textarea')!, '有效期再核一下')
    await click(button('提交复核结论', dlg))
    expect(last('secondReviewAdminQualificationApplication').body).toEqual({ result: 'RETURN', basis: '有效期再核一下' })
    expect(messages()).toEqual(['已退回初审'])
    expect(all('td', rowOf(pane('queue'), ENT.second)).at(-1)!.textContent).toContain('初审')

    dlg = await openApplication(ENT.second)
    expect(openTitles()).toEqual([`初审 · ${ENT.second}`])
    expect(text(dlg.querySelector('[data-role=first-conclusion]'))).toContain(`初审通过 ${OTHER}`)
    const second = dlg.querySelector('[data-role=second-conclusion]')!
    expect(second.classList.contains('red')).toBe(true)
    expect(text(second)).toBe(`复核退回 ${ME} · 2026-11-24 10:00有效期再核一下`)
    /* 上一次给的结论还在，现在可以改 */
    expect(all('[data-role=check]', dlg).map((c) => radios(c).map((r) => [r.checked, r.disabled]))).toEqual(Array(4).fill([[true, false], [false, false]]))
    expect(radios(dlg.querySelector('[data-role=result]')!).map((r) => r.label)).toEqual(['初审通过，转另一人复核', '驳回', '要求补充'])
  })

  it('复核驳回', async () => {
    await open()
    const dlg = await openApplication(ENT.second)
    await pick(dlg.querySelector('[data-role=result]')!, '驳回')
    await type(dlg.querySelector('textarea')!, '商标注册人不是本企业')
    await click(button('提交复核结论', dlg))
    expect(last('secondReviewAdminQualificationApplication').body).toEqual({ result: 'REJECT', basis: '商标注册人不是本企业' })
    expect(messages()).toEqual(['已驳回，原因已通知企业'])
    expect(rowOf(pane('queue'), ENT.second).textContent).toContain('已驳回')
  })

  it('初审是自己做的：弹窗里提醒要另一人复核；硬要提交，后端拒绝（3763），弹窗留着', async () => {
    await open()
    let dlg = await openApplication(ENT.first)
    await fillFirstReview(dlg)
    await type(dlg.querySelector('textarea')!, '核对相符')
    await click(button('提交初审结论', dlg))
    dlg = await openApplication(ENT.first)
    expect(openTitles()).toEqual([`复核 · ${ENT.first}`])
    expect(text(dlg.querySelector('.el-alert'))).toBe(`初审人是 ${ME}，复核须由另一人完成。`)
    await type(dlg.querySelector('textarea')!, '同意')
    await click(button('提交复核结论', dlg))
    expect(kit.errors.map((e) => e.code)).toEqual([3763])
    expect(openTitles()).toEqual([`复核 · ${ENT.first}`])
    expect(messages()).toEqual(['初审结论已提交，等待另一人复核'])
  })
})

describe('厂家资格审核：只能看的申请', () => {
  it('已驳回的：标题是“查看”，结论框是红的，没有结论的选项，只有“关闭”', async () => {
    await open()
    const dlg = await openApplication(ENT.rejected)
    expect(openTitles()).toEqual([`查看 · ${ENT.rejected}`])
    const box = dlg.querySelector('[data-role=first-conclusion]')!
    expect(box.classList.contains('red')).toBe(true)
    expect(text(box)).toBe(`初审驳回 ${OTHER} · 2026-11-15 15:00只做贸易，没有生产场所；质量证明书厂名为其他企业`)
    expect(dlg.querySelector('[data-role=result]')).toBeNull()
    expect(dlg.querySelector('textarea')).toBeNull()
    expect(dlg.querySelector('[data-role=block]')).toBeNull()
    expect(buttons(dlg.querySelector('.el-dialog__footer')!)).toEqual(['关闭'])
    expect(all('[data-role=check]', dlg).flatMap((c) => radios(c)).every((r) => r.disabled)).toBe(true)
  })

  it('已通过的：初审、复核两个结论都显示', async () => {
    await open()
    const dlg = await openApplication(ENT.expiring)
    expect(all('.sec-title', dlg).map((s) => text(s)).slice(5)).toEqual(['初审结论', '复核结论'])
    expect(text(dlg.querySelector('[data-role=first-conclusion]'))).toContain(`初审通过 ${OTHER} · 2025-12-29 15:00`)
    const second = dlg.querySelector('[data-role=second-conclusion]')!
    expect(second.classList.contains('green')).toBe(true)
    expect(text(second)).toBe(`复核通过 ${ME} · 2025-12-29 17:00复核无异议`)
  })
})

describe('厂家资格审核：资格变更的申请', () => {
  it('已登记的大类列在前面不能动，这次要增加的在后面；没有品牌、关联企业、有效期；不能要求补充', async () => {
    const page = await open()
    const dlg = await openApplication(ENT.change)
    expect(openTitles()).toEqual([`初审 · ${ENT.change}`])
    expect(text(all('.sec-title', dlg)[0])).toBe('申报内容QA202611230010 · 资格变更 · 2026-11-23 11:20 提交')
    expect(descriptionsOf(dlg)).toMatchObject({ 申报的资格品类: '中厚板在已登记的资格大类之外，申请增加', 自产的货物: '中厚板：普碳中厚板、低合金中厚板', 申报的品牌: '资格变更不申报品牌' })
    expect(all('[data-role=mat]', dlg).map((m) => text(m.querySelector('b')))).toEqual(['近一年的产品质量证明书样本（中厚板）'])
    const [kept, added] = all('[data-role=cat]', dlg)
    expect([text(kept.children[0]), text(kept.children[1]), text(kept.children[3])]).toEqual(['热轧板卷已登记，本次不变', '上次认定时已核实', '已登记'])
    expect(radios(kept)).toEqual([])
    expect(page.findAllComponents(ElSelect).find((s) => kept.contains(s.element))!.props('disabled')).toBe(true)
    expect(text(added.children[0])).toBe('中厚板本次新增')
    expect(text(dlg.querySelector('[data-role=scope-tip]'))).toBe('变更生效后的可见范围：热轧板卷。这家厂家只能查看这 1 个大类的聚合数据，名录只列经营这些大类的企业；其他大类不出现在它的筛选项和结果里。')
    expect(text(dlg.querySelector('[data-role=change-tip]'))).toBe('资格变更只增加资格大类，品牌、关联企业和有效期不在这里改。复核通过后结论回到可见范围变更单，新增的大类在变更单的生效日登记，在那以前可见范围不变。')
    expect(dlg.querySelector('[data-role=brand]')).toBeNull()
    expect(all('.el-form-item__label', dlg)).toEqual([])
    expect(radios(dlg.querySelector('[data-role=result]')!).map((r) => r.label)).toEqual(['初审通过，转另一人复核', '驳回'])
  })

  it('初审通过：只送新增大类的结论，不送品牌和有效期；复核通过以后说明新大类在变更单的生效日登记', async () => {
    await open()
    let dlg = await openApplication(ENT.change)
    await fillFirstReview(dlg)
    expect(text(dlg.querySelector('[data-role=scope-tip]'))).toContain('变更生效后的可见范围：热轧板卷、中厚板。这家厂家只能查看这 2 个大类的聚合数据')
    await type(dlg.querySelector('textarea')!, '质量证明书厂名为本企业')
    expect(dlg.querySelector('[data-role=block]')).toBeNull()
    await click(button('提交初审结论', dlg))
    const body = last('firstReviewAdminQualificationApplication').body as Record<string, unknown>
    expect(body).toMatchObject({ result: 'PASS', categories: [{ categoryCode: 'MEDIUM_PLATE', decision: 'REGISTER', productIds: ['MEDIUM_PLATE-1', 'MEDIUM_PLATE-2'] }] })
    expect('brands' in body || 'validTo' in body || 'affiliates' in body).toBe(false)
    expect(messages()).toEqual(['初审结论已提交，等待另一人复核'])

    dlg = await openApplication(ENT.change)
    expect(radios(dlg.querySelector('[data-role=result]')!).map((r) => r.label)).toEqual(['复核通过', '退回初审', '驳回'])
    /* mock 里登录的人就是刚才初审的人，复核会被拒绝；这里只看页面在复核通过以后说什么 */
    kit.override = (req) => (req.operationId === 'secondReviewAdminQualificationApplication' ? kit.passthrough({ ...req, operationId: 'getAdminQualificationApplication', method: 'GET', body: undefined }) : undefined)
    await type(dlg.querySelector('textarea')!, '复核无异议')
    await click(button('提交复核结论', dlg))
    expect(last('secondReviewAdminQualificationApplication').body).toEqual({ result: 'PASS', basis: '复核无异议' })
    expect(messages().at(-1)).toBe('复核通过：结论已回到可见范围变更单，新增的大类在变更单的生效日登记')
  })
})
