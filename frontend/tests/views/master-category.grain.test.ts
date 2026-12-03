/* PG-O07 全品类主数据工作台（T-M1-14）：总览的“最细披露粒度”一列和“配置披露粒度”弹窗，接分品类披露粒度（T-M4-03）。
 * 披露粒度要“防反推参数”的权限：主数据管理员调它得 1102（OQ-202），页面写“没有权限查看”，不当成出错，也不绕。
 * 接口走前端的 mock（示例数据取自原型）；mock 不分运营后台里的角色，1102 由用例自己回。 */
import { describe, expect, it } from 'vitest'
import type { DisclosureGranularityItem } from '@/api/sdp-biz-api'
import { cannotSubmit, grainLoosens, loosenDates, startOfDay } from '@/views/admin/master-category/grain'
import { dateAfter } from '@/views/admin/master-category/text'
import { all, bizError, block, button, click, dialog, headers, kit, messages, one, open, openTitles, requested, rowOf, rows, setValue, text, type, until, useKit, writes } from './master-category.kit'

useKit()

const overview = (): HTMLElement => block('overview')
const GRAIN_COL = 4
const grainCells = (): string[] => rows(overview()).map((r) => r[GRAIN_COL])
const forbidden = (): void => {
  kit.override = (req) => (req.operationId?.includes('DisclosureGranularity') ? bizError(1102, '没有权限执行这个操作', 403) : undefined)
}
const radioLabels = (dlg: Element, role: string): [string, boolean, boolean][] =>
  all('.el-radio-button', one(`[data-role="${role}"]`, dlg)).map((r) => {
    const input = r.querySelector('input') as HTMLInputElement
    return [text(r), input.checked, input.disabled]
  })

describe('全品类主数据工作台：最细披露粒度一列', () => {
  it('各大类实际起作用的披露粒度：地区 / 时间 / 规格', async () => {
    await open(['OP_SUPER'])
    expect(headers(overview())[GRAIN_COL]).toBe('最细披露粒度（地区 / 时间 / 规格）')
    expect(grainCells()).toEqual([
      '地级市 / 日 / 规格段',
      '地级市 / 日 / 规格段',
      '地级市 / 日 / 规格段',
      '地级市 / 日 / 材质',
      '地级市 / 日 / 规格段',
      '地级市 / 日 / 规格段',
      '省 / 旬 / 材质',
      '省 / 旬 / 品名',
      '省 / 日 / 规格段',
    ])
    expect(requested('listDisclosureGranularity')).toHaveLength(1)
  })

  it('只读角色（运营）也看得到这一列', async () => {
    await open(['OP_OPERATOR'])
    expect(grainCells()[6]).toBe('省 / 旬 / 材质')
    expect(headers(overview())).not.toContain('操作')
  })

  it('主数据管理员没有“防反推参数”的权限（1102）：每一行写“没有权限查看”，不弹错误、不跳到无权限页，别的列照常', async () => {
    forbidden()
    await open(['OP_MASTER'])
    expect(grainCells()).toEqual(Array(9).fill('没有权限查看'))
    expect(kit.errors).toEqual([])
    expect(kit.router?.currentRoute.value.path).toBe('/admin/master-category')
    expect(rows(overview())[0].slice(0, 4)).toEqual(['建筑钢材', 'L1L2L3L4L5到规格段', '建材吨规格', 'L5'])
    expect(overview().querySelector('[data-role="grain-failed"]')).toBeNull()

    /* 弹窗里也是“没有权限查看”，没有三项，提交点不了，不发提交的请求 */
    await click(button('披露粒度', rowOf(overview(), '管材')))
    const dlg = dialog()
    expect(text(one('[data-role="grain-forbidden"]', dlg))).toBe('没有权限查看：披露粒度要有“防反推参数”的查看权限（运营、安全审计员、超级管理员），现在登录的角色没有。')
    expect(all('.el-radio-button', dlg)).toEqual([])
    expect(button('提交复核', dlg).disabled).toBe(true)
    await click(button('提交复核', dlg))
    expect(writes()).toEqual([])
  })

  it('取不到（不是没有权限）：写“加载失败”，可以重试', async () => {
    kit.override = (req) => (req.operationId === 'listDisclosureGranularity' ? bizError(9001, '系统内部错误', 500) : undefined)
    await open(['OP_SUPER'])
    expect(grainCells()[0]).toBe('加载失败 重试')
    expect(kit.errors).toEqual([])
    kit.override = null
    await click(button('重试', rowOf(overview(), '建筑钢材')))
    await until(() => grainCells()[0] === '地级市 / 日 / 规格段', '重试以后取到披露粒度')
  })

  it('披露粒度的接口里没有的大类写“—”', async () => {
    kit.override = (req) => {
      if (req.operationId !== 'listDisclosureGranularity') return undefined
      return { items: [], options: { finestRegion: [], finestTime: [], specLevel: [], subProductRegion: [], wholePeriod: [] }, globalFinestRegion: 'CITY', globalFinestTime: 'DAY', wholePeriodDefault: { paramCode: 'disclosure.wholePeriod', value: 'TEN_DAY', label: '旬' }, loosenAnnounceMinDays: 7, revision: 0 }
    }
    await open(['OP_SUPER'])
    expect(grainCells()).toEqual(Array(9).fill('—'))
  })
})

describe('全品类主数据工作台：配置披露粒度', () => {
  it('打开是现在的配置；高于当前深度的规格层级和“单规格”不可选；没改不能提交', async () => {
    await open(['OP_SUPER'])
    await click(button('披露粒度', rowOf(overview(), '冷轧及涂镀')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('配置披露粒度 · 冷轧及涂镀')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['最细地区', '最细时间', '最细规格层级', '变更原因'])
    expect(radioLabels(dlg, 'grain-geo')).toEqual([['地级市', true, false], ['省', false, false]])
    expect(radioLabels(dlg, 'grain-time')).toEqual([['日', true, false], ['周', false, false], ['旬', false, false], ['月', false, false]])
    /* 冷轧及涂镀现在到 L3：规格段、单规格不可选 */
    expect(radioLabels(dlg, 'grain-spec')).toEqual([['品名', false, false], ['材质', true, false], ['规格段', false, true], ['单规格', false, true]])
    expect(text(dlg)).toContain('受标准化深度约束：冷轧及涂镀当前为 L3，高于该深度的层级不可选。单规格仅在满足披露门槛时展示。')
    expect(text(dlg)).toContain('披露粒度属于关键配置：提交后须由另一人复核方可生效，变更留痕，并在生效前向上游公告。')
    expect(text(one('[data-role="grain-rest"]', dlg))).toBe('品名以下层级可组合的最细地区、整周期不在这里改（在“防反推参数”页），提交时原样带上；现在的配置：品名一级：地级市、日；规格层级：材质；品名以下：全国、整周期跟全平台默认值。')
    expect(dlg.querySelector('[data-role="grain-effect"]')).toBeNull()
    expect(text(one('[data-role="block"]', dlg))).toBe('还没有修改')
    expect(button('提交复核', dlg).disabled).toBe(true)

    await click(button('取消', dlg))
    expect(openTitles()).toEqual([])
  })

  it('只变粗是收紧：复核通过后即生效；五项一起提交，品名以下的两项原样带上；提交以后这一行带“变更待复核”，不能再提交', async () => {
    await open(['OP_SUPER'])
    await click(button('披露粒度', rowOf(overview(), '管材')))
    let dlg = dialog()
    await setValue('ElRadioGroup', 'PROVINCE', dlg, 'grain-geo')
    await setValue('ElRadioGroup', 3, dlg, 'grain-spec')
    expect(text(one('[data-role="grain-effect"]', dlg))).toBe('只变粗，属于收紧：复核通过后即生效。')
    expect(text(one('[data-role="block"]', dlg))).toBe('请填写变更原因')
    expect(button('提交复核', dlg).disabled).toBe(true)
    await type(one('textarea', dlg), ' 管材在地级市的屏蔽率过高 ')
    expect(dlg.querySelector('[data-role="block"]')).toBeNull()
    await click(button('提交复核', dlg))
    await until(() => openTitles().length === 0, '提交以后弹窗关上')

    const sent = requested('submitDisclosureGranularityChange')
    expect(sent).toHaveLength(1)
    expect(sent[0].path).toEqual({ categoryCode: 'PIPE' })
    expect(sent[0].body).toEqual({
      value: { finestRegion: 'PROVINCE', finestTime: 'DAY', specLevel: 'MATERIAL', subProductRegion: 'NATIONAL', wholePeriod: null },
      reason: '管材在地级市的屏蔽率过高',
      effectiveMode: 'ON_APPROVAL',
    })
    expect(messages()).toContain('披露粒度变更已提交复核（DSG-20261123-01），须由另一人复核后生效')
    /* 还没有复核，现行的不变；这一行带上在途的标签 */
    await until(() => rows(overview())[4][GRAIN_COL] === '地级市 / 日 / 规格段变更待复核', '管材一行带“变更待复核”')
    expect(requested('listDisclosureGranularity')).toHaveLength(2)

    await click(button('披露粒度', rowOf(overview(), '管材')))
    dlg = dialog()
    expect(text(one('[data-role="block"]', dlg))).toBe('这个大类已有一条在途的变更（DSG-20261123-01，待复核），处理完才能再提交')
    await setValue('ElRadioGroup', 'TEN_DAY', dlg, 'grain-time')
    await type(one('textarea', dlg), '再改一次')
    expect(button('提交复核', dlg).disabled).toBe(true)
  })

  it('有一项变细是放宽：按“今天 + 最少公告天数 + 3 天”0 时生效提交，并写明复核的期限', async () => {
    await open(['OP_SUPER'])
    await click(button('披露粒度', rowOf(overview(), '优特钢')))
    const dlg = dialog()
    expect(radioLabels(dlg, 'grain-geo').map((r) => r[1])).toEqual([false, true])
    expect(radioLabels(dlg, 'grain-time').map((r) => r[1])).toEqual([false, false, true, false])
    /* 时间变细、规格变粗：有一项变细就是放宽 */
    await setValue('ElRadioGroup', 'WEEK', dlg, 'grain-time')
    await setValue('ElRadioGroup', 2, dlg, 'grain-spec')
    expect(text(one('[data-role="grain-effect"]', dlg))).toBe(`有一项变细，属于放宽，至少提前 7 天公告：这次按 ${dateAfter(10)} 0 时生效提交，复核要在 ${dateAfter(3)} 0 时以前完成。`)
    await type(one('textarea', dlg), '样本够了')
    await click(button('提交复核', dlg))
    await until(() => openTitles().length === 0, '提交以后弹窗关上')
    expect(requested('submitDisclosureGranularityChange')[0].body).toEqual({
      value: { finestRegion: 'PROVINCE', finestTime: 'WEEK', specLevel: 'PRODUCT', subProductRegion: 'NATIONAL', wholePeriod: null },
      reason: '样本够了',
      effectiveMode: 'AT_TIME',
      effectiveAt: `${dateAfter(10)}T00:00:00+08:00`,
    })
  })

  it('规则以后端为准：后端拒绝的照它的提示，弹窗不关', async () => {
    /* 建筑钢材单独设了整周期旬（T-M4-25 以后示例数据里各大类都不单独设，这里由用例自己给一份）：
     * 品名一级改成月，比单独设的整周期（旬）还粗，后端按 2822 拒绝 */
    kit.override = (req) => {
      if (req.operationId !== 'submitDisclosureGranularityChange') return undefined
      const value = (req.body as { value: DisclosureGranularityItem['value'] }).value
      return value.finestTime === 'MONTH' ? bizError(2822, '单独设的整周期不能比品名一级的最细时间粒度更细', 400) : undefined
    }
    await open(['OP_SUPER'])
    await click(button('披露粒度', rowOf(overview(), '建筑钢材')))
    const dlg = dialog()
    await setValue('ElRadioGroup', 'MONTH', dlg, 'grain-time')
    await type(one('textarea', dlg), '改成按月')
    await click(button('提交复核', dlg))
    await until(() => kit.errors.length === 1, '后端的拒绝交给统一的错误提示')
    expect([kit.errors[0].code, kit.errors[0].message]).toEqual([2822, '单独设的整周期不能比品名一级的最细时间粒度更细'])
    expect(openTitles()).toEqual(['配置披露粒度 · 建筑钢材'])
    expect(rows(overview())[0][GRAIN_COL]).toBe('地级市 / 日 / 规格段')
  })
})

describe('披露粒度的几个判断', () => {
  const base: DisclosureGranularityItem = {
    categoryCode: 'PIPE',
    categoryName: '管材',
    categoryEnabled: true,
    value: { finestRegion: 'PROVINCE', finestTime: 'TEN_DAY', specLevel: 'MATERIAL', subProductRegion: 'NATIONAL', wholePeriod: null },
    valueLabel: '',
    effective: { finestRegion: 'PROVINCE', finestTime: 'TEN_DAY', specLevel: 'MATERIAL', subProductRegion: 'NATIONAL', wholePeriod: 'TEN_DAY' },
    wholePeriodStatus: { ownSet: false, own: null, defaultValue: 'TEN_DAY', effective: 'TEN_DAY', effectiveLabel: '旬', basis: 'DEFAULT', ownFinerThanDefault: false },
    specBandDrillOpen: false,
    versionNo: 0,
    initial: true,
    canSubmit: true,
  }
  const list = {
    items: [base],
    options: {
      finestRegion: [{ value: 'CITY', label: '地级市' }, { value: 'PROVINCE', label: '省' }],
      finestTime: [{ value: 'DAY', label: '日' }, { value: 'WEEK', label: '周' }, { value: 'TEN_DAY', label: '旬' }, { value: 'MONTH', label: '月' }],
      specLevel: [],
      subProductRegion: [],
      wholePeriod: [],
    },
    globalFinestRegion: 'CITY' as const,
    globalFinestTime: 'DAY' as const,
    wholePeriodDefault: { paramCode: 'disclosure.wholePeriod', value: 'TEN_DAY' as const, label: '旬' },
    loosenAnnounceMinDays: 7,
    revision: 0,
  }

  it('放宽还是收紧：三项里有一项变细就是放宽', () => {
    const f = (geo: string, time: string, spec: number) => grainLoosens({ geo, time, spec, reason: '' }, base.value, list)
    expect([f('PROVINCE', 'TEN_DAY', 3), f('CITY', 'TEN_DAY', 3), f('PROVINCE', 'DAY', 3), f('PROVINCE', 'TEN_DAY', 4), f('PROVINCE', 'MONTH', 2), f('CITY', 'MONTH', 2)]).toEqual([false, true, true, true, false, true])
  })

  it('放宽的生效时间和复核期限', () => {
    const now = new Date('2026-12-01T03:00:00Z')
    expect(loosenDates(7, now)).toEqual({ effective: '2026-12-11', reviewBy: '2026-12-04' })
    expect(startOfDay('2026-12-11')).toBe('2026-12-11T00:00:00+08:00')
  })

  it('为什么不能提交', () => {
    expect(cannotSubmit(base)).toBe('')
    expect(cannotSubmit({ ...base, canSubmit: false })).toBe('没有调整披露粒度的权限（要“防反推参数”的操作权限）')
    expect(cannotSubmit({ ...base, canSubmit: false, categoryEnabled: false })).toBe('大类已停用，不能调整披露粒度')
    expect(
      cannotSubmit({ ...base, canSubmit: false, inFlight: { changeId: '1', changeNo: 'DSG-1', status: 'PENDING_EFFECTIVE', direction: 'TIGHTEN', value: base.value, valueLabel: '', submittedByMe: false } }),
    ).toBe('这个大类已有一条在途的变更（DSG-1，待生效），处理完才能再提交')
  })
})
