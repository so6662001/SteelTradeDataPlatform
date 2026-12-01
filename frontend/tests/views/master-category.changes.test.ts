/* PG-O07 全品类主数据工作台（T-M1-14）：主数据变更流程接到页面上的部分。
 * “草稿与待复核的变更”一块（SM-25 各个状态和按钮）、编辑器的第二步（影响评估）和第三步（提交复核）、
 * 保存草稿和继续编辑、大类变更的权限影响评估、直接提交的两个弹窗（品类受理范围、新增标准品名）。
 * 接口走前端的 mock；mock 里当前这个人（mock 的会话里叫林若彤）有一张自己的草稿（MDC-1124-004），
 * 另有一张别人提交、等复核的（MDC-1124-003）。页面上“提交人”那句用的是登录会话里的名字（测试里是测试丙）。 */
import type { VueWrapper } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import EditorDialog from '@/views/admin/master-category/EditorDialog.vue'
import { WAITING, dateAfter } from '@/views/admin/master-category/text'
import {
  all,
  bizError,
  block,
  box,
  button,
  buttons,
  choose,
  click,
  closeDialog,
  dialog,
  hasButton,
  kit,
  messages,
  one,
  open,
  openTitles,
  plainHead,
  plainRows,
  requested,
  rowOf,
  setValue,
  settle,
  switchTab,
  tags,
  text,
  type,
  until,
  useKit,
  writes,
} from './master-category.kit'

useKit()

const pend = (): HTMLElement => block('pend')
const items = (): HTMLElement[] => all('.pend-item', pend())
const item = (changeId: string): HTMLElement => one(`.pend-item[data-change="${changeId}"]`, pend())
/** 一条变更：状态标签、对象、按钮 */
const brief = (el: HTMLElement): [string, string, string[]] => [tags(el)[0], text(el.querySelector('.bd b')), buttons(el)]

describe('草稿与待复核的变更', () => {
  it('列出还没有生效的变更单，从新到旧；自己的草稿可以继续编辑和放弃，别人提交的可以复核通过和驳回', async () => {
    await open()
    expect(items().map(brief)).toEqual([
      ['草稿', '焊管 · 公称口径与外径对照表', ['继续编辑', '放弃']],
      ['待复核', '方矩管 · 标准规格清单', ['复核通过', '驳回']],
    ])
    expect(text(item('9011').querySelector('.bd'))).toBe('焊管 · 公称口径与外径对照表 公称口径与外径对照表新增外径写法 76.1（归 DN65）MDC-1124-004 · 起草人 林若彤 · 2026-11-24 10:05')
    expect(text(item('9010').querySelector('.bd'))).toBe('方矩管 · 标准规格清单 新增方矩管标准规格“90*90”（适用：方矩管、热镀锌方矩管）MDC-1124-003 · 提交人 赵启明 · 2026-11-24 09:40 · 生效日期 2026-12-01 · 查看影响评估')
    /* 六种还没有生效的状态各取一页；已生效的不取 */
    expect(requested('listMasterChanges').map((c) => c.query)).toEqual(
      ['draft', 'assessing', 'in_review', 'pending_effective', 'rejected', 'withdrawn'].map((status) => ({ status, pageSize: 50 })),
    )
  })

  it('放弃草稿：先问一句；确认以后草稿不在了', async () => {
    await open()
    await click(button('放弃', item('9011')))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('放弃这份草稿？')
    expect(text(box().querySelector('.el-message-box__message'))).toBe('放弃后草稿不保留。')
    await click(button('再想想', box()))
    expect(writes()).toEqual([])
    await click(button('放弃', item('9011')))
    await click(button('放弃草稿', box()))
    expect(writes()).toEqual(['discardMasterChange'])
    expect(requested('discardMasterChange')[0].path).toEqual({ changeId: '9011' })
    expect(items().map((el) => el.dataset.change)).toEqual(['9010'])
    expect(messages()).toContain('已放弃草稿（MDC-1124-004）')
  })

  it('复核通过：先问一句；通过以后是“待生效”，写明复核人，没有“生效”的按钮', async () => {
    await open()
    await click(button('复核通过', item('9010')))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('复核通过 MDC-1124-003？')
    await click(button('复核通过', box()))
    expect(writes()).toEqual(['approveMasterChange'])
    expect(requested('approveMasterChange')[0]).toMatchObject({ path: { changeId: '9010' }, body: {} })
    expect(brief(item('9010'))).toEqual(['待生效', '方矩管 · 标准规格清单', []])
    expect(text(item('9010'))).toContain('生效日期 2026-12-01 · 复核人 林若彤')
    expect(messages()).toContain('复核通过，将在 2026-12-01 生效并通过字典接口下发')
  })

  it('驳回：驳回意见必填；驳回以后是“已驳回”，不是自己的单子没有按钮', async () => {
    await open()
    await click(button('驳回', item('9010')))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('驳回 MDC-1124-003？')
    await click(button('驳回', box()))
    expect(text(box().querySelector('.el-message-box__errormsg'))).toBe('请填写驳回意见')
    expect(writes()).toEqual([])
    await type(one('textarea', box()), ' 90*90 的企业数不够 ')
    await click(button('驳回', box()))
    expect(requested('rejectMasterChange')[0]).toMatchObject({ path: { changeId: '9010' }, body: { comment: '90*90 的企业数不够' } })
    expect(brief(item('9010'))).toEqual(['已驳回', '方矩管 · 标准规格清单', []])
    expect(messages()).toContain('已驳回（MDC-1124-003）')
  })

  it('自己提交的：“复核”点不了并说明；可以撤回，撤回以后退回草稿', async () => {
    await open()
    /* 把自己的草稿评估、提交，变成待复核 */
    await click(button('继续编辑', item('9011')))
    await click(button('下一步：影响评估', dialog()))
    await click(button('下一步', dialog()))
    await type(one('textarea[data-role="reason"], [data-role="reason"] textarea', dialog()), '外径 76.1 的写法多')
    await click(button('提交复核', dialog()))
    await click(button('提交复核', box()))
    expect(openTitles()).toEqual([])
    expect(brief(item('9011'))).toEqual(['待复核', '焊管 · 公称口径与外径对照表', ['复核', '撤回']])
    expect(button('复核', item('9011')).disabled).toBe(true)
    expect(text(item('9011'))).toContain('提交人 林若彤 · 2026-11-24 14:30')

    kit.calls.length = 0
    await click(button('撤回', item('9011')))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('撤回 MDC-1124-004？')
    await click(button('撤回', box()))
    /* 照原型：撤回以后退回草稿，可以接着改 */
    expect(writes()).toEqual(['withdrawMasterChange', 'reopenMasterChange'])
    expect(brief(item('9011'))).toEqual(['草稿', '焊管 · 公称口径与外径对照表', ['继续编辑', '放弃']])
    expect(messages()).toContain('已撤回，变更单退回草稿，可以继续修改')
  })

  it('后端不让做（别人已经处理过）：照请求层统一提示，列表重新取', async () => {
    await open()
    kit.override = (req) => (req.operationId === 'approveMasterChange' ? bizError(3802, '变更单现在的状态不能这样操作') : undefined)
    kit.calls.length = 0
    await click(button('复核通过', item('9010')))
    await click(button('复核通过', box()))
    expect(kit.errors.map((e) => [e.code, e.message])).toEqual([[3802, '变更单现在的状态不能这样操作']])
    expect(messages()).not.toContain('复核通过，将在 2026-12-01 生效并通过字典接口下发')
    expect(requested('listMasterChanges')).toHaveLength(6)
  })

  it('已驳回、已撤回的自己的单子：可以退回草稿继续编辑，也可以放弃', async () => {
    const mine = { changeId: '9011', changeNo: 'MDC-1124-004', objectType: 'dn_map', categoryCode: 'PIPE', categoryName: '管材', target: '焊管 · 公称口径与外径对照表', content: '新增外径写法 76.1', permissionChange: false, submitterName: '测试丙', mine: true, createdAt: '2026-11-24T10:05:00+08:00', submittedAt: '2026-11-24T10:30:00+08:00', effectiveDate: '2026-12-05', reviewerName: '赵启明', activatedAt: null }
    let listed = true
    kit.override = (req) => {
      if (req.operationId !== 'listMasterChanges' || !listed) return undefined
      const status = (req.query as { status: string }).status
      return { items: status === 'rejected' ? [{ ...mine, status }] : [], nextCursor: null }
    }
    await open()
    expect(items().map(brief)).toEqual([['已驳回', '焊管 · 公称口径与外径对照表', ['继续编辑', '放弃']]])
    expect(text(item('9011'))).toContain('生效日期 2026-12-05 · 复核人 赵启明 · 查看影响评估')
    listed = false
    kit.override = (req) => (req.operationId === 'reopenMasterChange' ? bizError(3802, '变更单现在的状态不能这样操作') : undefined)
    await click(button('继续编辑', item('9011')))
    /* 先退回草稿；后端不让退就不打开编辑器 */
    expect(writes()).toEqual(['reopenMasterChange'])
    expect(openTitles()).toEqual([])
  })

  it('只读角色：看得到变更单，没有按钮；“查看影响评估”可以点开', async () => {
    await open(['OP_OPERATOR'])
    expect(items().map(brief)).toEqual([
      ['草稿', '焊管 · 公称口径与外径对照表', []],
      ['待复核', '方矩管 · 标准规格清单', []],
    ])
    await click(one('a', item('9010')))
    const dlg = dialog()
    expect(text(one('[data-role="view-note"]', dlg))).toBe('这是已提交的变更单（MDC-1124-003），内容只读。评估结果随复核单保存。')
    expect(buttons(dlg.querySelector('.el-dialog__footer')!)).toEqual(['上一步', '下一步', '关闭'])
  })

  it('取不到：写“加载失败”和“重试”，不弹全局提示；重试以后出来', async () => {
    kit.override = (req) => (req.operationId === 'listMasterChanges' ? bizError(9001, '系统内部错误', 500) : undefined)
    await open()
    expect(text(one('[data-role="pend-failed"]', pend()))).toBe('加载失败 重试')
    expect(items()).toHaveLength(0)
    expect(kit.errors).toEqual([])
    kit.override = null
    await click(button('重试', pend()))
    expect(items()).toHaveLength(2)
  })

  it('一张都没有：写“暂无待复核的变更”', async () => {
    kit.override = (req) => (req.operationId === 'listMasterChanges' ? { items: [], nextCursor: null } : undefined)
    await open()
    expect(text(pend().querySelector('.empty-block'))).toBe('暂无待复核的变更')
    expect(pend().querySelector('[data-role="pend-more"]')).toBeNull()
  })

  it('一种状态超过一页：写明只列了最近 50 张', async () => {
    kit.override = (req) => {
      if (req.operationId !== 'listMasterChanges') return undefined
      return (req.query as { status: string }).status === 'draft' ? undefined : { items: [], nextCursor: null }
    }
    await open()
    expect(pend().querySelector('[data-role="pend-more"]')).toBeNull()
    kit.wrapper!.unmount()
    kit.override = (req) => {
      if (req.operationId !== 'listMasterChanges') return undefined
      return { items: [], nextCursor: (req.query as { status: string }).status === 'in_review' ? '9000' : null }
    }
    await open()
    expect(text(one('[data-role="pend-more"]', pend()))).toBe('每种状态只列出最近 50 张，更早的没有列在这里。')
  })
})

describe('编辑器：影响评估和提交复核', () => {
  const dim = (): HTMLElement => block('dim')
  const editor = (): VueWrapper => kit.wrapper!.findComponent(EditorDialog) as unknown as VueWrapper
  const state = (): { step: number; gap: string; invalid: string; ops: { kind: string; body: Record<string, unknown> }[]; diff: string[] } =>
    editor().vm as unknown as { step: number; gap: string; invalid: string; ops: { kind: string; body: Record<string, unknown> }[]; diff: string[] }
  const footer = (): HTMLElement => one('.el-dialog__footer', dialog())
  const footButtons = (): [string, boolean][] => all<HTMLButtonElement>('button', footer()).map((b) => [text(b), b.disabled])

  /** 打开“板材”模板的编辑器，把“归属的大类”减到只剩热轧板卷、中厚板（冷轧及涂镀改归“其他”模板） */
  async function editTemplate(): Promise<HTMLElement> {
    await click(button('编辑', rowOf(one('[data-table="tpl"]', dim()), '板材')))
    await choose('tpl-categories', ['7002', '7003'])
    return dialog()
  }

  it('下一步：影响评估——先把草稿存到后端，再让后端评估；第二步是本次修改和评估结果', async () => {
    await open()
    const dlg = await editTemplate()
    expect(footButtons()).toEqual([['放弃', false], ['保存草稿', false], ['下一步：影响评估', false]])
    await click(button('下一步：影响评估', dlg))
    expect(writes()).toEqual(['createMasterChange', 'assessMasterChange'])
    const created = requested('createMasterChange')[0].body as { target: string; content: string; categoryCode?: string; ops: { kind: string; body: Record<string, unknown> }[] }
    expect(created.target).toBe('统计维度模板 · 板材')
    /* 模板归属的大类少了一个，就是把那个大类的品名改归到“其他”模板 */
    expect(created.ops.map((op) => op.kind)).toEqual(['product_update', 'product_update', 'product_update'])
    expect(created.ops.map((op) => op.body)).toEqual(['700401', '700402', '700403'].map((productId) => ({ productId, templateCode: 'OTHER' })))
    expect(created.content).toBe(state().diff.join('；'))

    expect(state().step).toBe(1)
    expect(all('[data-role="diff"] li', dlg).map((li) => text(li))).toEqual(state().diff)
    expect(plainHead(one('[data-table="impact"]', dlg))).toEqual(['评估项', '变更前', '变更后', '说明'])
    expect(plainRows(one('[data-table="impact"]', dlg))).toEqual(Array.from({ length: 3 }, () => ['修改品名', '', '', '统计维度模板 · 板材']))
    expect(text(one('[data-role="impact-kv"]', dlg))).toBe('历史数据不涉及 不涉及历史数据下游生效后字典出新版本，厂家端、下游端按新字典展示和校验版本生效时出新版本')
    expect(text(footer())).toContain('草稿已保存')
    expect(text(footer())).toContain('（MDC-1124-005）')
    expect(footButtons()).toEqual([['放弃', false], ['保存草稿', false], ['上一步', false], ['下一步', false]])
  })

  it('第三步：原因必填；生效日期默认提交后第 7 日、最早今天；提交前问一句；提交以后出现在“草稿与待复核的变更”里', async () => {
    await open()
    const dlg = await editTemplate()
    await click(button('下一步：影响评估', dlg))
    await click(button('下一步', dlg))
    expect(state().step).toBe(2)
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['变更内容', '变更原因', '生效日期', '历史数据', '复核'])
    expect(one<HTMLInputElement>('.el-date-editor input', dlg).value).toBe(dateAfter(7))
    expect(text(dlg)).toContain(`不早于今天（${dateAfter(0)}），默认填提交后第 7 日，生效前向上游公告；到生效日期自动生效并通过字典接口下发`)
    expect(text(dlg)).toContain('提交人 测试丙；须由另一人复核，提交人不能复核本人的变更。复核前可以撤回。')
    /* 这种变更不涉及历史数据，不能申请重算 */
    expect(one<HTMLInputElement>('.el-checkbox input', dlg).disabled).toBe(true)
    expect(text(dlg)).toContain('本次变更不涉及，不能申请')
    const blockText = (): string => text(one('[data-role="block"]', dlg))
    expect(blockText()).toBe('请填写变更原因')
    expect(button('提交复核', dlg).disabled).toBe(true)
    await type(one('textarea', dlg), ' 冷轧及涂镀按其他模板统计 ')
    expect(blockText()).toBe('')
    await setValue('ElDatePicker', dateAfter(-1), dlg)
    expect(blockText()).toBe('生效日期不能早于今天')
    await setValue('ElDatePicker', dateAfter(3), dlg)
    expect(blockText()).toBe('')

    await click(button('提交复核', dlg))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('提交复核？')
    await click(button('再想想', box()))
    expect(requested('submitMasterChange')).toHaveLength(0)
    await click(button('提交复核', dlg))
    await click(button('提交复核', box()))
    expect(requested('submitMasterChange')[0]).toMatchObject({ path: { changeId: '9025' }, body: { reason: '冷轧及涂镀按其他模板统计', effectiveDate: dateAfter(3) } })
    expect(openTitles()).toEqual([])
    expect(messages()).toContain('已提交复核（MDC-1124-005），须由另一人复核；复核前可以撤回')
    const mine = all('.pend-item', block('pend'))[0]
    expect([tags(mine)[0], text(mine.querySelector('.bd b')), buttons(mine)]).toEqual(['待复核', '统计维度模板 · 板材', ['复核', '撤回']])
  })

  it('保存草稿：存到后端并提示；再改再存带着修订号；评估以后又改，先退回草稿再存', async () => {
    await open()
    const dlg = await editTemplate()
    await click(button('保存草稿', dlg))
    expect(writes()).toEqual(['createMasterChange'])
    expect(messages()).toContain('草稿已保存（MDC-1124-005），可以稍后在“草稿与待复核的变更”里继续编辑')
    /* 内容没变再点一次：不再发请求 */
    await click(button('保存草稿', dlg))
    expect(writes()).toEqual(['createMasterChange'])
    await choose('tpl-categories', ['7002'])
    await click(button('保存草稿', dlg))
    expect(writes()).toEqual(['createMasterChange', 'updateMasterChange'])
    expect(requested('updateMasterChange')[0]).toMatchObject({ path: { changeId: '9025' }, body: { revision: 1, target: '统计维度模板 · 板材' } })
    expect((requested('updateMasterChange')[0].body as { ops: unknown[] }).ops).toHaveLength(5)

    await click(button('下一步：影响评估', dlg))
    await click(button('上一步', dlg))
    await choose('tpl-categories', ['7002', '7003'])
    kit.calls.length = 0
    await click(button('下一步：影响评估', dlg))
    expect(writes()).toEqual(['reviseMasterChange', 'updateMasterChange', 'assessMasterChange'])
    expect(state().step).toBe(1)
  })

  it('保存过草稿以后点“放弃”：问的是放弃草稿，确认以后后端的草稿也删掉', async () => {
    await open()
    const dlg = await editTemplate()
    await click(button('下一步：影响评估', dlg))
    kit.calls.length = 0
    await click(button('放弃', dlg))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('放弃这份草稿？')
    await click(button('放弃草稿', box()))
    /* 在影响评估的单子先返回修改才能放弃 */
    expect(writes()).toEqual(['reviseMasterChange', 'discardMasterChange'])
    expect(openTitles()).toEqual([])
    expect(all('.pend-item', block('pend')).map((el) => el.dataset.change)).toEqual(['9011', '9010'])
  })

  it('关掉弹窗（没有放弃）：草稿留着，出现在“草稿与待复核的变更”里，可以继续编辑', async () => {
    await open()
    await switchTab(dim(), 'unit')
    await click(button('编辑数量单位', dim()))
    let dlg = dialog()
    /* 给“脚手架扣件”加一个可换算的上传单位：箱 = 1 套 */
    await click(all('[data-role="add-conv"]', one('[data-table="unit-convs"]', dlg))[1])
    await type(one('tbody tr:nth-child(2) .conv-item input[placeholder="写法"]', dlg), '箱')
    await click(button('保存草稿', dlg))
    const saved = requested('createMasterChange')[0].body as { target: string; ops: { kind: string; body: Record<string, unknown> }[] }
    expect(saved.target).toBe('品名归属与计量单位 · 配套辅材')
    expect(saved.ops).toEqual([{ kind: 'product_update', body: { productId: '700902', quantity: { unit: '套', conversions: [{ uploadUnit: '箱', factor: 1 }] } } }])
    await closeDialog()
    expect(openTitles()).toEqual([])
    const mine = all('.pend-item', block('pend'))[0]
    expect([tags(mine)[0], buttons(mine)]).toEqual(['草稿', ['继续编辑', '放弃']])

    /* 继续编辑：表单里是草稿里的内容，不是接口里现在的 */
    await click(button('继续编辑', mine))
    dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑品名归属与计量单位 · 配套辅材')
    expect(all<HTMLInputElement>('tbody tr:nth-child(2) .conv-item input[placeholder="写法"]', dlg).map((i) => i.value)).toEqual(['箱'])
    expect(text(footer())).toContain('草稿已保存')
  })

  it('继续编辑一张不是在编辑器里填的草稿：第一步只列变更内容，可以接着评估、提交或放弃', async () => {
    await open()
    await click(button('继续编辑', all('.pend-item', block('pend'))[0]))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑变更单 · 焊管 · 公称口径与外径对照表')
    expect(text(one('[data-role="list-only"]', dlg))).toBe('变更内容MDC-1124-004 · 草稿公称口径与外径对照表新增外径写法 76.1（归 DN65）这张草稿不是在这个编辑器里填的，内容在这里改不了：可以接着做影响评估并提交，或者放弃后重新填。')
    /* 内容改不了，没有可存的 */
    expect(footButtons()).toEqual([['放弃', false], ['保存草稿', true], ['下一步：影响评估', false]])
    await click(button('下一步：影响评估', dlg))
    /* 内容没有动，不重新存，只评估 */
    expect(writes()).toEqual(['assessMasterChange'])
    expect(text(one('[data-role="impact-kv"]', dlg))).toContain('历史数据进入归一回补批次')
  })

  it('查看影响评估：三步都只读，没有保存、提交、放弃', async () => {
    await open()
    await click(one('a', one('.pend-item[data-change="9010"]')))
    const dlg = dialog()
    expect(all('.el-step__title', dlg).map((s) => text(s))).toEqual(['编辑', '影响评估', '原因、生效日期与复核'])
    expect(state().step).toBe(1)
    expect(all('[data-role="diff"] li', dlg).map((li) => text(li))).toEqual(['新增方矩管标准规格“90*90”（适用：方矩管、热镀锌方矩管）'])
    expect(footButtons()).toEqual([['上一步', false], ['下一步', false], ['关闭', false]])
    await click(button('下一步', dlg))
    expect(one<HTMLTextAreaElement>('textarea', dlg).disabled).toBe(true)
    expect(one<HTMLTextAreaElement>('textarea', dlg).value).toBe('待归一写法经处理')
    expect(one<HTMLInputElement>('.el-date-editor input', dlg).value).toBe('2026-12-01')
    expect(text(dlg)).toContain('提交人 赵启明 状态 待复核')
    expect(footButtons()).toEqual([['上一步', false], ['关闭', false]])
    await click(button('关闭', dlg))
    expect(openTitles()).toEqual([])
    expect(writes()).toEqual([])
  })

  it('接口表达不了的修改：写明是哪一项，不能保存也不能往下走', async () => {
    await open()
    await click(button('编辑', rowOf(one('[data-table="tpl"]', dim()), '板材')))
    const dlg = dialog()
    expect(dlg.querySelector('[data-role="gap"]')).toBeNull()
    await type(one('input[data-role="tpl-name"]', dlg), '板带')
    expect(text(one('[data-role="block"]', dlg))).toBe('')
    expect(text(one('[data-role="gap"]', dlg))).toBe('模板的名称和维度定义的修改还没有接口，这一项现在提交不了')
    expect(text(one('[data-role="waiting"]', dlg))).toBe(WAITING.template)
    expect(footButtons()).toEqual([['放弃', false], ['保存草稿', true], ['下一步：影响评估', true]])
    expect(writes()).toEqual([])
  })

  it('后端评估不通过：照请求层统一提示，留在第一步；草稿已经存下', async () => {
    await open()
    const dlg = await editTemplate()
    kit.override = (req) => (req.operationId === 'assessMasterChange' ? bizError(2801, '第 1 项操作不对：品名不存在', 400) : undefined)
    await click(button('下一步：影响评估', dlg))
    expect(kit.errors.map((e) => [e.code, e.message])).toEqual([[2801, '第 1 项操作不对：品名不存在']])
    expect(state().step).toBe(0)
    expect(text(footer())).toContain('（MDC-1124-005）')
  })
})

describe('大类变更：权限影响评估和提交', () => {
  async function fillMove(): Promise<HTMLElement> {
    await click(button('品名调到另一个大类', block('catchg')))
    const dlg = dialog()
    await setValue('ElCascader', ['7005', '700504'], dlg)
    await choose('cc-to', '7006')
    await until(() => !!dlg.querySelector('[data-table="perm-objects"]'), '权限影响评估')
    return dlg
  }

  it('品名调到另一个大类：填好以后页面建一张草稿让后端评估；右边是受影响的对象、厂家的资格大类怎么变和小结', async () => {
    await open()
    const dlg = await fillMove()
    expect(writes()).toEqual(['createMasterChange', 'assessMasterChange'])
    expect(requested('createMasterChange')[0].body).toEqual({
      categoryCode: 'PIPE',
      target: '大类变更 · 品名调到另一个大类',
      content: '方矩管：管材 → 型钢',
      ops: [{ kind: 'product_move', body: { productId: '700504', targetCategoryId: '7006' } }],
    })
    expect(plainHead(one('[data-table="perm-objects"]', dlg))).toEqual(['受影响的对象', '数量', '怎么变'])
    expect(plainRows(one('[data-table="perm-objects"]', dlg))).toEqual([['有这些大类资格的厂家', '0 家', '没有厂家受影响']])
    expect(plainHead(one('[data-table="perm-mills"]', dlg))).toEqual(['厂家', '登记的自产品名', '现在的资格大类', '生效后'])
    expect(text(one('[data-role="perm-summary"]', dlg))).toBe('没有厂家的资格范围会变')
    /* 公示期和最早的生效日期用后端评估里给的（mock 的今天是 2026-11-24） */
    await setValue('ElDatePicker', '2026-12-20', dlg)
    expect(text(dlg)).toContain('须在 2026-12-24 或之后（提前通知 30 天）')
  })

  it('改了内容：同一张草稿退回修改、改内容、重新评估，已经勾的确认作废', async () => {
    await open()
    const dlg = await fillMove()
    await click(one('[data-role="ack"] input', dlg))
    expect(one<HTMLInputElement>('[data-role="ack"] input', dlg).checked).toBe(true)
    kit.calls.length = 0
    await choose('cc-to', '7002')
    await until(() => requested('assessMasterChange').length === 1 && !!dlg.querySelector('[data-table="perm-objects"]'), '重新评估')
    expect(writes()).toEqual(['reviseMasterChange', 'updateMasterChange', 'assessMasterChange'])
    expect(requested('updateMasterChange')[0].body).toMatchObject({ content: '方矩管：管材 → 热轧板卷', ops: [{ kind: 'product_move', body: { productId: '700504', targetCategoryId: '7002' } }] })
    expect(one<HTMLInputElement>('[data-role="ack"] input', dlg).checked).toBe(false)
  })

  it('提交：生效日期留出公示期、原因、勾选确认都有了才能提交；提交时带“已核对”；提交以后出现在待复核里', async () => {
    await open()
    const dlg = await fillMove()
    const blockText = (): string => text(one('[data-role="block"]', dlg))
    expect(blockText()).toBe('请填写变更原因')
    await type(one('textarea', dlg), '方矩管按型材管理')
    expect(blockText()).toBe('请核对权限影响评估并勾选确认')
    await click(one('[data-role="ack"] input', dlg))
    expect(blockText()).toBe('')
    await setValue('ElDatePicker', '2026-12-20', dlg)
    expect(blockText()).toBe('生效日期要留出提前通知期')
    await setValue('ElDatePicker', '2027-01-05', dlg)
    await click(button('提交复核', dlg))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('提交复核？')
    await click(button('提交复核', box()))
    expect(requested('submitMasterChange')[0]).toMatchObject({ path: { changeId: '9025' }, body: { reason: '方矩管按型材管理', effectiveDate: '2027-01-05', impactAcked: true } })
    expect(openTitles()).toEqual([])
    expect(messages()).toContain('大类变更已提交复核（MDC-1124-005），权限影响评估随复核单保存')
    /* 提交了的不放弃 */
    expect(writes()).not.toContain('discardMasterChange')
    const mine = all('.pend-item', block('pend'))[0]
    expect([tags(mine)[0], text(mine.querySelector('.bd b')), buttons(mine)]).toEqual(['待复核', '大类变更 · 品名调到另一个大类', ['复核', '撤回']])
    /* 大类变更表里这个大类的“待生效的变更”一列写上 */
    expect(text(rowOf(block('catchg'), '管材'))).toContain('待复核：方矩管：管材 → 型钢')
  })

  it('没有提交就关掉：评估用的草稿放弃掉，不留在“草稿与待复核的变更”里', async () => {
    await open()
    const dlg = await fillMove()
    kit.calls.length = 0
    await click(button('取消', dlg))
    await until(() => requested('discardMasterChange').length === 1, '放弃草稿')
    expect(writes()).toEqual(['reviseMasterChange', 'discardMasterChange'])
    await until(() => requested('listMasterChanges').length >= 6, '重新取变更单')
    expect(all('.pend-item', block('pend')).map((el) => el.dataset.change)).toEqual(['9011', '9010'])
  })

  it('有厂家会失去范围：小结写明，不能提交', async () => {
    await open()
    const dlg = await fillMove()
    /* 把后端评估的结果换成有厂家失去范围的 */
    const vm = kit.wrapper!.findAllComponents({ name: 'CategoryChangeDialog' })[0].vm as unknown as { change: { impact: { permission: Record<string, unknown> } } }
    vm.change.impact.permission = {
      ...vm.change.impact.permission,
      objects: [{ object: '厂家', count: 2, unit: '家', change: '按自产品名迁移资格大类，范围随之变化' }, { object: '下游企业', count: 31, unit: '家', change: '生效前确认经营大类申报' }],
      mills: [
        { enterpriseId: '9100001', name: '中州钢管制造有限公司', ownProducts: ['焊管', '方矩管'], before: ['PIPE'], after: ['PIPE', 'SECTION_STEEL'], note: '自产品名改归 SECTION_STEEL，资格跟着品名走，PIPE 保留', loss: false },
        { enterpriseId: '9100002', name: '鲁中管件集团有限公司', ownProducts: ['无缝管'], before: ['PIPE'], after: ['PIPE'], note: '范围缩小：PIPE 里被移走的品名不再可见', loss: true },
      ],
      summary: '涉及大类 PIPE、SECTION_STEEL；2 家厂家的范围有变化，其中 1 家会失去范围；31 家下游企业要确认经营大类申报',
      losses: ['鲁中管件集团有限公司：范围缩小：PIPE 里被移走的品名不再可见'],
    }
    await settle()
    expect(plainRows(one('[data-table="perm-objects"]', dlg))).toEqual([['厂家', '2 家', '按自产品名迁移资格大类，范围随之变化'], ['下游企业', '31 家', '生效前确认经营大类申报']])
    /* 资格大类接口给的是编码，页面换成品类树里的名称 */
    expect(plainRows(one('[data-table="perm-mills"]', dlg))).toEqual([
      ['中州钢管制造有限公司', '焊管、方矩管', '管材', '管材、型钢自产品名改归 SECTION_STEEL，资格跟着品名走，PIPE 保留'],
      ['鲁中管件集团有限公司', '无缝管', '管材', '管材范围缩小：PIPE 里被移走的品名不再可见'],
    ])
    expect(text(dlg)).toContain('受影响的厂家（2 家）')
    expect(text(one('[data-role="perm-summary"]', dlg))).toContain('其中 1 家会失去范围')
    expect(text(one('[data-role="perm-summary"]', dlg))).toContain('鲁中管件集团有限公司：范围缩小：PIPE 里被移走的品名不再可见')
    await type(one('textarea', dlg), '方矩管按型材管理')
    expect(text(one('[data-role="block"]', dlg))).toBe('有厂家会失去范围，不能提交')
    expect(button('提交复核', dlg).disabled).toBe(true)
  })

  it('评估没有通过：右边写明原因和“重试”，不弹全局提示', async () => {
    await open()
    kit.override = (req) => (req.operationId === 'assessMasterChange' ? bizError(2801, '第 1 项操作不对：品名已经在这个大类里', 400) : undefined)
    await click(button('品名调到另一个大类', block('catchg')))
    const dlg = dialog()
    await setValue('ElCascader', ['7005', '700504'], dlg)
    await choose('cc-to', '7006')
    await until(() => !!dlg.querySelector('[data-role="assess-failed"]'), '评估失败的说明')
    expect(text(one('[data-role="assess-failed"]', dlg))).toBe('评估没有通过：第 1 项操作不对：品名已经在这个大类里 重试')
    expect(kit.errors).toEqual([])
    await type(one('textarea', dlg), '方矩管按型材管理')
    expect(text(one('[data-role="block"]', dlg))).toBe('权限影响评估没有通过')
    kit.override = null
    await click(button('重试', dlg))
    await until(() => !!dlg.querySelector('[data-table="perm-objects"]'), '权限影响评估')
    /* 第一次已经建了草稿，重试用的还是它 */
    expect(requested('createMasterChange')).toHaveLength(1)
  })

  it('拆分、合并、新增大类：右边写明现在提交不了和在等什么，不发写请求', async () => {
    await open()
    await click(button('新增大类', block('catchg')))
    const dlg = dialog()
    await type(one('input[placeholder="如：建筑五金"]', dlg), '建筑五金')
    expect(text(one('[data-role="waiting"]', dlg))).toBe(WAITING.categoryOps)
    expect(text(one('[data-role="block"]', dlg))).toBe('请填写变更原因')
    await type(one('textarea', dlg), '新业务')
    expect(text(one('[data-role="block"]', dlg))).toBe('这种大类变更现在提交不了，见右边的说明')
    expect(button('提交复核', dlg).disabled).toBe(true)
    await sleep600()
    expect(writes()).toEqual([])
  })
})

const sleep600 = (): Promise<void> => new Promise((r) => setTimeout(r, 600))

describe('直接提交的弹窗', () => {
  it('维护品类受理范围：把一个大类挪到“不受理”，提交就是建变更单、评估、提交连着做', async () => {
    await open()
    await click(button('维护范围', block('scope')))
    const dlg = dialog()
    const yes = one<HTMLTextAreaElement>('textarea[data-role="scope-yes"]', dlg)
    await type(yes, yes.value.replace('\n不锈钢', ''))
    expect(text(one('[data-role="block"]', dlg))).toBe('“不锈钢”没有写在任何一栏')
    await type(one('textarea[data-role="scope-no"]', dlg), '不锈钢')
    await type(all('textarea', dlg)[2], '业务方确认')
    await click(button('提交复核', dlg))
    expect(text(box().querySelector('.el-message-box__message'))).toBe(`移出受理范围：不锈钢。生效日期 ${dateAfter(7)}。提交后须由另一人复核。`)
    await click(button('提交复核', box()))
    expect(writes()).toEqual(['createMasterChange', 'assessMasterChange', 'submitMasterChange'])
    expect(requested('createMasterChange')[0].body).toEqual({
      target: '品类受理范围',
      content: '移出受理范围：不锈钢',
      ops: [{ kind: 'category_acceptance', body: { acceptance: [{ categoryCode: 'STAINLESS_STEEL', accepted: false }] } }],
    })
    expect(requested('submitMasterChange')[0].body).toEqual({ reason: '业务方确认', effectiveDate: dateAfter(7) })
    expect(openTitles()).toEqual([])
    expect(messages()).toContain('已提交复核（MDC-1124-005），须由另一人复核后生效')
    expect(text(all('.pend-item', block('pend'))[0].querySelector('.bd b'))).toBe('品类受理范围')
  })

  it('直接提交的弹窗中途失败（提交被后端拒绝）：草稿放弃掉，弹窗留着，照请求层统一提示', async () => {
    await open()
    await click(button('维护范围', block('scope')))
    const dlg = dialog()
    const yes = one<HTMLTextAreaElement>('textarea[data-role="scope-yes"]', dlg)
    await type(yes, yes.value.replace('\n不锈钢', ''))
    await type(one('textarea[data-role="scope-no"]', dlg), '不锈钢')
    await type(all('textarea', dlg)[2], '业务方确认')
    kit.override = (req) => (req.operationId === 'submitMasterChange' ? bizError(2802, '生效日期不对：必填，不能早于今天', 400) : undefined)
    await click(button('提交复核', dlg))
    await click(button('提交复核', box()))
    expect(writes()).toEqual(['createMasterChange', 'assessMasterChange', 'submitMasterChange', 'reviseMasterChange', 'discardMasterChange'])
    expect(kit.errors.map((e) => e.code)).toEqual([2802])
    expect(openTitles()).toEqual(['维护品类受理范围'])
    expect(all('.pend-item', block('pend')).map((el) => el.dataset.change)).toEqual(['9011', '9010'])
  })

  it('新增标准品名：提交的是“新增品名”，带所属大类、名称和参照品名', async () => {
    await open()
    await click(button('新增品名', block('maintain')))
    const dlg = dialog()
    await type(one('input[placeholder="如 耐候卷板"]', dlg), ' 精轧螺纹钢 ')
    await choose('np-ref', '700101')
    await type(one('textarea', dlg), '待映射里出现的企业多')
    await click(button('提交复核', dlg))
    await click(button('提交复核', box()))
    expect(writes()).toEqual(['createMasterChange', 'assessMasterChange', 'submitMasterChange'])
    expect(requested('createMasterChange')[0].body).toEqual({
      categoryCode: 'CONSTRUCTION_STEEL',
      target: '建筑钢材 · 新增标准品名',
      content: '建筑钢材新增标准品名“精轧螺纹钢”（参照 螺纹钢）',
      ops: [{ kind: 'product_create', body: { categoryId: '7001', name: '精轧螺纹钢', referenceProductId: '700101' } }],
    })
    expect(requested('submitMasterChange')[0].body).toEqual({ reason: '待映射里出现的企业多', effectiveDate: dateAfter(7) })
    expect(openTitles()).toEqual([])
  })

  it('只读角色没有这些入口', async () => {
    await open(['OP_OPERATOR'])
    expect(hasButton('维护范围', block('scope'))).toBe(false)
    expect(hasButton('新增品名', block('maintain'))).toBe(false)
    expect(block('catchg').querySelectorAll('.card-title button')).toHaveLength(0)
  })
})
