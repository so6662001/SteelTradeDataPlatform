/* PG-O07 全品类主数据工作台（T-M1-14）：“标准取值表”页签（取值表、候选取值清单、取值表编辑器、新建取值表）和“品名披露粒度”页签。
 * 接口走前端的 mock，示例数据取自原型。取值表的版本、候选取值的企业数、占比、建议、纳入门槛接口里没有，页面写“—”。 */
import { describe, expect, it } from 'vitest'
import type { CategoryTree, DimensionProduct } from '@/api/sdp-biz-api'
import { WAITING, dateAfter } from '@/views/admin/master-category/text'
import { addValues, bandOf, buildValForm, fmtVal, valChecks, valDiff, valOps, valTableRows, valUnsupported } from '@/views/admin/master-category/values'
import { all, bizError, block, box, button, click, dialog, emptyText, hasButton, headers, kit, messages, one, open, openTitles, plainHead, plainRows, requested, rowOf, rows, setValue, switchTab, tags, text, type, until, useKit, writes } from './master-category.kit'
import type { RoleCode } from '@/config/roles'

useKit()

const dim = (): HTMLElement => block('dim')

async function openTab(name: 'val' | 'open', roles: RoleCode[] = ['OP_MASTER']): Promise<HTMLElement> {
  await open(roles)
  await switchTab(dim(), name)
  await until(() => !!dim().querySelector(`[data-table="${name}"]`), `“${name}”页签的表出来`)
  return one(`[data-block="${name}"]`, dim())
}

const valTable = (): HTMLElement => one('[data-table="val"]', dim())
const candTable = (): HTMLElement => one('[data-table="cands"]', dim())
const valRows = (dlg: Element): string[][] => plainRows(one('[data-table="val-rows"]', dlg))
const draft = (): { categoryCode?: string; target: string; content: string; ops: { kind: string; body: Record<string, unknown> }[] } => requested('createMasterChange').at(-1)?.body as never

describe('全品类主数据工作台：标准取值表', () => {
  it('没点开以前不取数；点开以后每个按取值表取值的品名取一次，一个品名一个维度一行', async () => {
    await open()
    expect(requested('getDimensionProduct').map((c) => c.path.productId)).not.toContain('700201')
    await switchTab(dim(), 'val')
    await until(() => !!dim().querySelector('[data-table="val"]'), '取值表出来')
    expect(requested('getDimensionProduct').map((c) => c.path.productId).filter((id) => /^700[2-5]/.test(String(id))).sort()).toEqual(
      ['700201', '700202', '700301', '700302', '700401', '700402', '700403', '700501', '700502', '700503', '700504', '700505', '700506'],
    )
    expect(text(one('[data-block="val"] .tip-box', dim()))).toBe('上游要按具体数值查看（如壁厚 3.25、厚度 5.75），靠的是这张表：平台为品名的每个开放维度列出行业通行的取值，上传的数值修约后与它精确匹配，匹配不上的归“其他壁厚”“其他厚度”“其他宽度”。管材、板材不分段：这张表里的每个取值在厂家端就是一列（或一行）；某个取值的样本不足时合并披露，门槛不放宽。')
    expect(plainHead(valTable())).toEqual(['品名', '维度', '取值', '版本', '对上游', '操作'])
    const body = plainRows(valTable())
    expect(body).toHaveLength(20)
    expect(body.map((r) => `${r[0]}·${r[1]}`).slice(0, 3)).toEqual(['热轧卷板·厚度mm', '热轧卷板·宽度mm', '热轧带钢·厚度mm'])
    /* 候选取值（6.5）不在取值里；版本没有接口写“—” */
    expect(tags(all('td', rowOf(valTable(), '热轧卷板'))[2])).toEqual(['2.0', '2.5', '2.75', '3.0', '3.5', '3.75', '4.5', '4.75', '5.5', '5.75', '7.5', '7.75', '9.5', '9.75', '11.5'])
    expect(body[0].slice(3)).toEqual(['—共 15 个取值', '不分段，按实际取值展示', '编辑取值表'])
    expect(body[14]).toEqual(['焊管', '壁厚mm', '2.02.52.753.03.253.53.754.04.5', '—共 9 个取值', '不分段，按实际取值展示', '编辑取值表'])
    expect(all('[data-block="val"] [data-role="wait-note"]', dim()).map((n) => text(n))).toEqual([WAITING.valueVersion, WAITING.candidateTips + WAITING.valueStats])
    /* 都建了表：没有“为其他品名新建取值表” */
    expect(hasButton('为其他品名新建取值表', dim())).toBe(false)
  })

  it('候选取值清单：数值来自接口；企业数、占比、建议没有接口写“—”', async () => {
    await openTab('val')
    expect(text(one('[data-role="cands-title"]', dim()))).toBe('候选取值清单上传数据中出现、取值表里没有的数值；只在运营后台可见（MD-27）。')
    expect(plainHead(candTable())).toEqual(['品名', '维度', '数值（mm）', '上传过它的企业', '占该维度量的比例', '建议', '操作'])
    expect(plainRows(candTable())).toEqual([['热轧卷板', '厚度', '6.5', '—', '—', '—', '纳入取值表登记为等价写法忽略']])
  })

  it('只读角色：两张表都没有操作列', async () => {
    await openTab('val', ['OP_OPERATOR'])
    expect(plainHead(valTable())).toEqual(['品名', '维度', '取值', '版本', '对上游'])
    expect(plainHead(candTable())).toEqual(['品名', '维度', '数值（mm）', '上传过它的企业', '占该维度量的比例', '建议'])
    expect(hasButton('编辑取值表', dim())).toBe(false)
    expect(hasButton('忽略', dim())).toBe(false)
  })

  it('取不到：写“加载失败”，可以重试', async () => {
    await open()
    kit.override = (req) => (req.operationId === 'getDimensionProduct' ? bizError(9001, '系统内部错误', 500) : undefined)
    await switchTab(dim(), 'val')
    await until(() => !!dim().querySelector('[data-role="val-failed"]'), '写出加载失败')
    kit.override = null
    await click(button('重试', one('[data-role="val-failed"]', dim())))
    await until(() => !!dim().querySelector('[data-table="val"]'), '重试以后取值表出来')
  })

  it('没有建取值表的品名：有“为其他品名新建取值表”，选品名和维度以后打开编辑器', async () => {
    kit.override = (req) => {
      if (req.operationId !== 'getDimensionProduct' || req.pathParams?.productId !== '700506') return undefined
      return kit.passthrough(req).then((data) => {
        const p = data as DimensionProduct
        p.dims.find((d) => d.def.valueSource === 'value_table')!.values = []
        return p
      })
    }
    await openTab('val')
    expect(plainRows(valTable())).toHaveLength(19)
    await click(button('为其他品名新建取值表', dim()))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('新建标准取值表')
    expect(button('开始编辑', dlg).disabled).toBe(true)
    await setValue('ElSelect', '700506', dlg, 'nv-product')
    expect(button('开始编辑', dlg).disabled).toBe(true)
    const dimId = (kit.wrapper!.findAllComponents({ name: 'ElOption' }).filter((o) => o.props('label') === '壁厚').at(-1)?.props('value') ?? '') as string
    await setValue('ElSelect', dimId, dlg, 'nv-dim')
    await click(button('开始编辑', dlg))
    await until(() => openTitles().includes('编辑标准取值表 · 热镀锌方矩管 · 壁厚'), '打开取值表编辑器')
    expect(valRows(dialog())).toEqual([['还没有取值，从右边增加']])
  })
})

describe('全品类主数据工作台：取值表编辑器', () => {
  async function edit(product: string): Promise<HTMLElement> {
    await openTab('val')
    await click(button('编辑取值表', rowOf(valTable(), product)))
    await until(() => !!document.querySelector('[data-role="val-panel"]'), '取值表编辑器打开')
    return dialog()
  }

  it('表里是现在的取值；增加、批量粘贴、移除；重复的不加', async () => {
    const dlg = await edit('焊管')
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑标准取值表 · 焊管 · 壁厚')
    expect(text(one('[data-role="val-panel"] > .row', dlg))).toBe(`品名 焊管维度 壁厚（mm）${WAITING.valueStats}`)
    expect(plainHead(one('[data-table="val-rows"]', dlg))).toEqual(['数值', '所在的段', '等价写法（逗号分隔）', '上传企业数', '启用', '操作'])
    expect(valRows(dlg).map((r) => r[0])).toEqual(['2.0', '2.5', '2.75', '3.0', '3.25', '3.5', '3.75', '4.0', '4.5'])
    expect(valRows(dlg)[0]).toEqual(['2.0', '不分段', '', '—', '', ''])
    expect(text(one('[data-role="block"]', dlg))).toBe('还没有修改')

    await setValue('ElInputNumber', 2.3, dlg, 'val-add')
    await click(one('[data-role="val-add-btn"]', dlg))
    expect(valRows(dlg).map((r) => r[0])).toEqual(['2.0', '2.3新增', '2.5', '2.75', '3.0', '3.25', '3.5', '3.75', '4.0', '4.5'])
    await setValue('ElInputNumber', 2.5, dlg, 'val-add')
    await click(one('[data-role="val-add-btn"]', dlg))
    expect(valRows(dlg)).toHaveLength(10)

    await type(one('[data-role="val-paste"] textarea, textarea[data-role="val-paste"]', dlg), '3.25, 3.3，abc\n5')
    await click(button('解析并加入', dlg))
    expect(text(one('[data-role="val-paste-msg"]', dlg))).toBe('加入 2 个，已存在 1 个，无法识别 1 项')
    expect(valRows(dlg).map((r) => r[0])).toEqual(['2.0', '2.3新增', '2.5', '2.75', '3.0', '3.25', '3.3新增', '3.5', '3.75', '4.0', '4.5', '5.0新增'])
    await click(button('移除', rowOf(one('[data-table="val-rows"]', dlg), '5.0')))
    expect(valRows(dlg)).toHaveLength(11)
    expect(text(dlg)).toContain('已启用过的取值不能删除，只能停用')
    expect(hasButton('移除', rowOf(one('[data-table="val-rows"]', dlg), '4.5'))).toBe(false)
  })

  it('新增、停用、等价写法各拼成操作；保存、评估、提交走主数据编辑器的三步', async () => {
    const dlg = await edit('焊管')
    const row = (code: string): HTMLElement => rowOf(one('[data-table="val-rows"]', dlg), code)
    await setValue('ElInputNumber', 2.3, dlg, 'val-add')
    await click(one('[data-role="val-add-btn"]', dlg))
    await setValue('ElSwitch', false, row('4.5'))
    await type(one('input', row('2.75')), '2.75mm，2.75厚')
    expect(text(one('[data-role="block"]', dlg))).toBe('')

    await click(button('下一步：影响评估', dlg))
    expect(writes()).toEqual(['createMasterChange', 'assessMasterChange'])
    const sent = draft()
    expect([sent.categoryCode, sent.target]).toEqual(['PIPE', '标准取值表 · 焊管 · 壁厚'])
    expect(sent.content).toBe('焊管 · 壁厚 新增取值：2.3；停用取值：4.5；2.75 的等价写法：2.75mm、2.75厚')
    expect(sent.ops.map((op) => op.kind)).toEqual(['std_value_add', 'std_value_status', 'alias_add', 'alias_add'])
    expect(sent.ops[0].body).toEqual({ productId: '700501', dimId: sent.ops[0].body.dimId, value: '2.3' })
    expect(String(sent.ops[0].body.dimId)).toMatch(/^\d+$/)
    expect(sent.ops[1].body).toEqual({ valueId: sent.ops[1].body.valueId, enabled: false })
    expect(sent.ops.slice(2).map((op) => op.body.aliasText)).toEqual(['2.75mm', '2.75厚'])
    expect(sent.ops[2].body.valueId).toBe(sent.ops[3].body.valueId)
    expect(sent.ops[2].body.valueId).not.toBe(sent.ops[1].body.valueId)
    expect(all('[data-role="diff"] li', dlg).map((li) => text(li))).toEqual(['焊管 · 壁厚 新增取值：2.3', '停用取值：4.5', '2.75 的等价写法：2.75mm、2.75厚'])

    await click(button('下一步', dlg))
    await type(one('textarea[data-role="reason"], [data-role="reason"] textarea', dlg), '企业常报 2.3')
    await click(button('提交复核', dlg))
    await click(button('提交复核', box()))
    await until(() => openTitles().length === 0, '提交以后编辑器关上')
    expect(requested('submitMasterChange')[0].body).toEqual({ reason: '企业常报 2.3', effectiveDate: dateAfter(7) })
  })

  it('新增的取值上填了等价写法：要等生效以后才能登记，说明原因，不让往下走', async () => {
    const dlg = await edit('焊管')
    await setValue('ElInputNumber', 2.3, dlg, 'val-add')
    await click(one('[data-role="val-add-btn"]', dlg))
    await type(one('input', rowOf(one('[data-table="val-rows"]', dlg), '2.3')), '2.3mm')
    expect(text(one('[data-role="gap"]', dlg))).toBe('新增的取值（2.3）要等生效以后才能登记等价写法，这一项现在提交不了')
    expect(button('下一步：影响评估', dlg).disabled).toBe(true)
    expect(button('保存草稿', dlg).disabled).toBe(true)
  })

  it('候选取值“纳入取值表”：打开编辑器并带入这个数值；右边“从候选取值纳入”写“已加入”', async () => {
    await openTab('val')
    await click(button('纳入取值表', rowOf(candTable(), '热轧卷板')))
    await until(() => !!document.querySelector('[data-role="val-panel"]'), '取值表编辑器打开')
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑标准取值表 · 热轧卷板 · 厚度')
    expect(valRows(dlg).map((r) => r[0])).toContain('6.5新增')
    expect(all('[data-role="val-cand"]', dlg).map((c) => [text(c), (c.querySelector('button') as HTMLButtonElement).disabled])).toEqual([['6.5已加入', true]])
    /* 移除以后可以再纳入 */
    await click(button('移除', rowOf(one('[data-table="val-rows"]', dlg), '6.5')))
    expect(all('[data-role="val-cand"]', dlg).map((c) => text(c))).toEqual(['6.5纳入'])
    await click(button('纳入', dlg))
    await click(button('下一步：影响评估', dlg))
    expect(draft().ops).toEqual([{ kind: 'std_value_add', body: { productId: '700201', dimId: draft().ops[0].body.dimId, value: '6.5' } }])
    expect(draft().content).toBe('热轧卷板 · 厚度 新增取值：6.5')
  })

  it('候选取值“登记为等价写法”：填进数值最接近的取值的等价写法里，可以改到别的取值上', async () => {
    await openTab('val')
    await click(button('登记为等价写法', rowOf(candTable(), '热轧卷板')))
    await until(() => !!document.querySelector('[data-role="val-panel"]'), '取值表编辑器打开')
    const dlg = dialog()
    expect(messages()).toContain('已把 6.5 填入最接近的取值 5.75 的等价写法，可在表里改到别的取值上')
    expect((one('input', rowOf(one('[data-table="val-rows"]', dlg), '5.75')) as HTMLInputElement).value).toBe('6.5')
    await click(button('下一步：影响评估', dlg))
    expect(draft().ops.map((op) => [op.kind, op.body.aliasText])).toEqual([['alias_add', '6.5']])
    expect(draft().content).toBe('5.75 的等价写法：6.5')
  })

  it('候选取值“忽略”：要填原因，提交的是“忽略候选取值”，由另一人复核', async () => {
    await openTab('val')
    await click(button('忽略', rowOf(candTable(), '热轧卷板')))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('忽略候选取值 · 热轧卷板 厚度 6.5')
    expect(text(box().querySelector('.el-message-box__message'))).toBe(`忽略以后 6.5 继续归入“其他取值”，不再出现在候选取值清单里。提交后须由另一人复核，生效日期 ${dateAfter(7)}。`)
    /* 没填原因提交不了 */
    await click(button('提交复核', box()))
    expect(text(box().querySelector('.el-message-box__errormsg'))).toBe('请填写原因')
    expect(writes()).toEqual([])
    await type(one('input', box()), ' 是 6.0 的误写 ')
    await click(button('提交复核', box()))
    await until(() => requested('submitMasterChange').length === 1, '提交出去')
    expect(writes()).toEqual(['createMasterChange', 'assessMasterChange', 'submitMasterChange'])
    expect([draft().categoryCode, draft().target, draft().content]).toEqual(['HOT_ROLLED_COIL', '候选取值 · 热轧卷板 厚度', '忽略候选取值 6.5'])
    expect(draft().ops).toEqual([{ kind: 'candidate_drop', body: { valueId: draft().ops[0].body.valueId } }])
    expect(String(draft().ops[0].body.valueId)).toMatch(/\S/)
    expect(requested('submitMasterChange')[0].body).toEqual({ reason: '是 6.0 的误写', effectiveDate: dateAfter(7) })
    await until(() => messages().some((m) => m.startsWith('已提交复核（MDC-')), '提示单号')
  })
})

describe('全品类主数据工作台：品名披露粒度', () => {
  const openTable = (): HTMLElement => one('[data-table="open"]', dim())

  it('管材、板材不分段：各维度固定到实际取值；设了第二维度条件时可以组合到多细取自分品类披露粒度', async () => {
    const tab = await openTab('open', ['OP_SUPER'])
    expect(text(one('.tip-box', tab))).toBe('管材、板材不分段：各维度固定披露到实际取值（单一规格 × 实际壁厚、实际厚度 × 实际宽度），这里不需要配置。型材、建材、其他品类逐个品名配置最细披露到段还是单规格（MD-28）；公斤数、负差率不开放取值。')
    expect(plainHead(openTable())).toEqual(['品名', '模板', '各维度最细披露到', '披露层级路径', '可组合的最细粒度', '操作'])
    const body = plainRows(openTable())
    expect(body.map((r) => r[0])).toEqual(['热轧卷板热轧板卷', '热轧带钢热轧板卷', '普碳中厚板中厚板', '低合金中厚板中厚板', '冷轧卷板冷轧及涂镀', '镀锌板卷冷轧及涂镀', '彩涂板卷冷轧及涂镀', '焊管管材', '镀锌管管材', '无缝管管材', '方矩管管材', '镀锌带方矩管管材', '热镀锌方矩管管材'])
    expect(body[0]).toEqual(['热轧卷板热轧板卷', '板材', '厚度：实际取值不分段，按标准取值表宽度：实际取值不分段，按标准取值表', '厚度 × 宽度 → 厚度（不分宽度） → 品名', '地区到全国、时间到旬设了宽度条件时', '不分段'])
    expect(body[7]).toEqual(['焊管管材', '管材', '规格：实际取值不分段，按标准规格（见“规格归一”）壁厚：实际取值不分段，按标准取值表', '规格 × 壁厚 → 规格（不分壁厚） → 品名', '地区到全国、时间到旬设了壁厚条件时', '不分段'])
    expect(text(one('[data-role="wait-note"]', tab))).toBe(WAITING.openEdit + WAITING.openCombo)
    expect(text(tab)).toContain('各品名在取值层级的可披露比例见上传粒度监控 › 实际取值层级监控。')
  })

  it('已到单规格的其他品名也列出来：规格到实际取值，公斤数、负差率只到段；“配置”现在提交不了', async () => {
    kit.override = (req) => {
      if (req.operationId !== 'listCategories') return undefined
      return kit.passthrough(req).then((data) => {
        const tree = data as CategoryTree
        for (const c of tree.categories) for (const p of c.products) if (p.name === '螺纹钢' || p.name === 'H 型钢') p.depth = 5
        return tree
      })
    }
    await openTab('open', ['OP_SUPER'])
    const body = plainRows(openTable())
    expect(body).toHaveLength(15)
    expect(body[0]).toEqual(['螺纹钢建筑钢材', '建材', '规格：实际取值规格是离散取值，已配置单规格（L5）', body[0][3], '—取值层级', '配置'])
    const h = body.find((r) => r[0].startsWith('H 型钢'))!
    expect(h[2]).toMatch(/^规格：实际取值规格是离散取值，已配置单规格（L5）(公斤数|负差率)：段公斤数、负差率不开放取值$/)
    const config = button('配置', rowOf(openTable(), '螺纹钢'))
    expect([config.disabled, config.title]).toEqual([true, WAITING.openEdit])
  })

  it('主数据管理员没有披露粒度的查看权限：可组合的最细粒度写“没有权限查看”，别的列照常', async () => {
    kit.override = (req) => (req.operationId?.includes('DisclosureGranularity') ? bizError(1102, '没有权限执行这个操作', 403) : undefined)
    await openTab('open')
    const body = plainRows(openTable())
    expect(body.map((r) => r[4])).toEqual(Array(13).fill('没有权限查看'))
    expect(body[7].slice(0, 3)).toEqual(['焊管管材', '管材', '规格：实际取值不分段，按标准规格（见“规格归一”）壁厚：实际取值不分段，按标准取值表'])
    expect(kit.errors).toEqual([])
  })

  it('只读角色没有操作列', async () => {
    await openTab('open', ['OP_OPERATOR'])
    expect(plainHead(openTable())).toEqual(['品名', '模板', '各维度最细披露到', '披露层级路径', '可组合的最细粒度'])
  })
})

describe('全品类主数据工作台：待映射队列（等接口）', () => {
  const queue = (): HTMLElement => block('queue')

  it('只有原型的表头和筛选；表里是一句说明；“批量确认”和置信度筛选不可用', async () => {
    await open()
    /* 第二列是选择框（原型的表头），队列没有接口，选不了 */
    expect(headers(one('[data-table="queue"]', queue()))).toEqual(['大类', '', '类型', '原始值', '出现企业数', '影响行数', '系统推荐标准值', '置信度', '操作'])
    expect(one<HTMLInputElement>('[data-table="queue"] .el-table__header th:nth-child(2) input', queue()).disabled).toBe(true)
    expect(rows(one('[data-table="queue"]', queue()))).toEqual([])
    expect(emptyText(one('[data-table="queue"]', queue()))).toBe(WAITING.queue)
    expect(WAITING.queue).toContain('等“标准化与映射”（T-M2-09）')
    const batch = button('批量确认（0）', queue())
    expect([batch.disabled, batch.title]).toEqual([true, WAITING.queue])
    expect((one('.el-checkbox input', queue()) as HTMLInputElement).disabled).toBe(true)
    expect(hasButton('确认', queue())).toBe(false)
    expect(hasButton('改选', queue())).toBe(false)
    expect(text(one('.tbl-foot', queue()))).toBe('队列只展示原始值、出现企业数与影响行数，不展示来源企业名称与数值。置信度不低于 95% 的映射自动生效，不进入本队列（优特钢、不锈钢为 97%；阈值可配置）。')
  })

  it('大类的下拉框带着各大类的积压数；从总览点积压数过来的选上那个大类', async () => {
    await open()
    const select = kit.wrapper!.findAllComponents({ name: 'ElSelect' }).find((s) => s.attributes('data-role') === 'queue-category')!
    const labels = kit.wrapper!.findAllComponents({ name: 'ElOption' }).map((o) => String(o.props('label')))
    expect(labels).toContain('建筑钢材（38）')
    expect(labels).toContain('配套辅材')
    expect(select.props('modelValue')).toBe('')
    one('#queue').scrollIntoView = () => undefined
    await click(one('a.num', rowOf(block('overview'), '管材')))
    expect(select.props('modelValue')).toBe('PIPE')
  })

  it('只读角色：没有操作列和“批量确认”', async () => {
    await open(['OP_OPERATOR'])
    expect(headers(one('[data-table="queue"]', queue()))).toEqual(['大类', '类型', '原始值', '出现企业数', '影响行数', '系统推荐标准值', '置信度'])
    expect(hasButton('批量确认（0）', queue())).toBe(false)
  })
})

describe('标准取值表的几个算法', () => {
  const product: DimensionProduct = {
    productId: '1',
    productName: '试验品',
    templateCode: 'T',
    templateName: '试验',
    mergeGroups: [],
    theoryWeights: [],
    dims: [
      {
        def: { dimId: '11', seq: 2, dimCode: 'WALL', name: '壁厚', unit: 'mm', productId: '1', discloseMode: 'banded', valueSource: 'value_table', specNorm: 'none', roundScale: 2, otherLabel: null, blankLabel: null },
        values: [
          { valueId: 'a', code: '2', displayName: '2.0', numValue: 2, sortNo: 10, status: 'enabled', bandName: '3.0mm 以下' },
          { valueId: 'b', code: '3.25', displayName: '3.25', numValue: 3.25, sortNo: 20, status: 'disabled', bandName: '3.0–6.0mm' },
          { valueId: 'c', code: '3.2', displayName: '3.2', numValue: 3.2, sortNo: 30, status: 'candidate', bandName: null },
        ],
        aliases: [
          { aliasId: 'x1', aliasText: '2厚', valueId: 'a', enterpriseId: null },
          { aliasId: 'x2', aliasText: '二个厚', valueId: 'a', enterpriseId: '9' },
        ],
        bandKind: 'cut',
        bandVersionNo: 1,
        bandEffectiveDate: '2026-11-01',
        bands: [
          { bandId: 'b1', seq: 1, name: '3.0mm 以下', lower: null, upper: 3, members: [] },
          { bandId: 'b2', seq: 2, name: '3.0–6.0mm', lower: 3, upper: 6, members: [] },
        ],
      },
    ],
  }

  it('数值的写法照原型', () => {
    expect([2, 2.5, 2.75, 11.5, 100, 1265].map(fmtVal)).toEqual(['2.0', '2.5', '2.75', '11.5', '100', '1265'])
  })

  it('页签的一行：分段的按段分组，候选不算取值，停用的不计数', () => {
    expect(valTableRows(product)).toEqual([
      {
        productId: '1', productName: '试验品', dimId: '11', dimName: '壁厚', unit: 'mm', flat: false, opened: false,
        groups: [{ seg: '3.0mm 以下', vals: [{ code: '2.0', on: true }] }, { seg: '3.0–6.0mm', vals: [{ code: '3.25', on: false }] }],
        count: 1,
        candidates: [{ valueId: 'c', code: '3.2' }],
      },
    ])
  })

  it('编辑器：只对一家企业生效的等价写法不在这里改；新加的数值按现行分段找所在的段，落不到的校验不过', () => {
    const o = buildValForm(product, product.dims[0])
    expect(o.rows.map((r) => [r.code, r.band, r.alias, r.on])).toEqual([['2.0', '3.0mm 以下', '2厚', true], ['3.25', '3.0–6.0mm', '', false]])
    expect(o.candidates).toEqual([{ valueId: 'c', code: '3.2', num: 3.2 }])
    expect([bandOf(o, 2.99), bandOf(o, 3), bandOf(o, 6)]).toEqual(['3.0mm 以下', '3.0–6.0mm', '—'])
    const f = buildValForm(product, product.dims[0])
    expect(addValues(f, [3.2, '7', 2, 'x', 0])).toEqual({ added: 2, dup: 1, bad: 2 })
    expect(valChecks(f)).toEqual([{ t: '数值不重复', ok: true, why: '' }, { t: '每个取值都落在某一段内', ok: false, why: '7.0' }])
    expect(valChecks(o).every((c) => c.ok)).toBe(true)
  })

  it('修改清单和操作：新增、重新启用、等价写法的登记和去掉', () => {
    const o = buildValForm(product, product.dims[0])
    const f = buildValForm(product, product.dims[0])
    addValues(f, [3.2])
    f.rows.find((r) => r.valueId === 'b')!.on = true
    f.rows.find((r) => r.valueId === 'a')!.alias = '2mm'
    expect(valDiff(f, o)).toEqual(['试验品 · 壁厚 新增取值：3.2', '重新启用：3.25', '2.0 的等价写法：2mm'])
    expect(valOps(f, o)).toEqual([
      { kind: 'std_value_add', body: { productId: '1', dimId: '11', value: '3.2' } },
      { kind: 'std_value_status', body: { valueId: 'b', enabled: true } },
      { kind: 'alias_add', body: { valueId: 'a', aliasText: '2mm' } },
      { kind: 'alias_remove', body: { aliasId: 'x1' } },
    ])
    f.rows.find((r) => r.valueId === 'a')!.alias = ''
    expect(valDiff(f, o).at(-1)).toBe('2.0 的等价写法：（清空）')
    expect(valUnsupported(f)).toBe('')
    f.rows.find((r) => r.isNew)!.alias = '3.2厚'
    expect(valUnsupported(f)).toBe('新增的取值（3.2）要等生效以后才能登记等价写法')
  })
})
