/* PG-O07 全品类主数据工作台（T-M1-14）：“规格归一”页签和归一回补批次。
 * 试一试、方矩管的标准规格和规格合并组、公称口径与外径对照、待归一的规格写法（等接口）、归一回补批次（只读，没有提前和强制回补），
 * 以及新增标准规格、规格合并组、公称口径对照三个弹窗的校验和提交。接口走前端的 mock，示例数据是原型页面上的那些。 */
import { describe, expect, it } from 'vitest'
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
  switchTab,
  tags,
  text,
  type,
  until,
  useKit,
  writes,
} from './master-category.kit'
import type { RoleCode } from '@/config/roles'

useKit()

const norm = (): HTMLElement => block('norm')
const backfill = (): HTMLElement => one('[data-block="backfill"]', norm())

async function openNorm(roles?: RoleCode[]): Promise<void> {
  await open(roles)
  await switchTab(block('dim'), 'norm')
  await until(() => !!norm().querySelector('[data-table="bf-runs"], [data-role="backfill-failed"]') && !norm().querySelector('.el-loading-mask'), '规格归一页签')
}

describe('规格归一：页签和试一试', () => {
  it('没点开“规格归一”以前不取它的数；点开以后取规则、方矩管三个品名的标准规格和回补批次', async () => {
    await open()
    expect(requested('getDimensionNormRules')).toHaveLength(0)
    expect(requested('getNormBackfillOverview')).toHaveLength(0)
    expect(document.querySelector('[data-block="norm"]')).toBeNull()
    await switchTab(block('dim'), 'norm')
    await until(() => !!norm().querySelector('[data-table="bf-runs"]'), '规格归一页签')
    expect(requested('getDimensionNormRules')).toHaveLength(1)
    expect(requested('getNormBackfillOverview')).toHaveLength(1)
    expect(requested('listNormBackfillBatches').map((c) => c.query)).toEqual([{ pageSize: 20 }])
    /* 本批和历次四个批次各取一次回补项 */
    expect(requested('listNormBackfillItems').map((c) => c.path.batchId)).toEqual(['9100', '9099', '9098', '9097', '9096'])
    expect(kit.errors).toEqual([])
  })

  it('试一试：默认是方矩管和“100*50*2.75”，后端按现在的规则归一，写出拆出来的两个维度和每一步', async () => {
    await openNorm()
    await until(() => !!norm().querySelector('[data-role="try-result"]'), '试算结果')
    expect(requested('tryDimensionNorm').at(-1)?.query).toEqual({ productId: '700504', spec: '100*50*2.75' })
    const res = one('[data-role="try-result"]', norm())
    expect(res.className).toBe('norm-res')
    expect(all('.norm-big', res).map((b) => text(b))).toEqual(['50*100', '2.75'])
    expect(tags(res)).toEqual(['自动归一'])
    expect(all('.norm-steps li', res).map((li) => text(li))).toEqual(['按“边长*边长*壁厚”拆开：边长 100 和 50，壁厚 2.75', '边长按“小边*大边”归一：100*50 与 50*100 是同一个规格', '壁厚 2.75 在标准取值表内'])
    /* 例子是这个品名的归一方式对应的那几个 */
    expect(buttons(one('[data-role="try"]', norm()))).toEqual(['50*100*2.75', '100*50*2.75', '60*60*2.75'])
  })

  it('试一试：换品名换成它的第一个例子；对不上的写“没有自动归一”和原因；有一项不在清单内的标黄', async () => {
    await openNorm()
    await choose('try-product', '700501')
    await until(() => requested('tryDimensionNorm').at(-1)?.query.spec === 'DN50*3.5', '焊管的例子')
    expect(buttons(one('[data-role="try"]', norm()))).toEqual(['DN50*3.5', '60.3*3.5', '2寸*3.5'])
    await type(one('[data-role="try-text"] input, input[data-role="try-text"]', norm()), '20*2.5')
    await until(() => text(norm().querySelector('[data-role="try-result"]')).includes('没有自动归一'), '对不上的结果')
    const res = one('[data-role="try-result"]', norm())
    expect(res.className).toBe('norm-res bad')
    expect(tags(res)).toEqual(['没有自动归一'])
    expect(text(res)).toContain('待归一队列')

    await choose('try-product', '700201')
    await type(one('[data-role="try-text"] input, input[data-role="try-text"]', norm()), '2.75*1300*C')
    await until(() => text(norm().querySelector('[data-role="try-result"]')).includes('已入库'), '有一项不在清单内的结果')
    const warn = one('[data-role="try-result"]', norm())
    expect(warn.className).toBe('norm-res warn')
    expect(tags(warn)).toEqual(['已入库，有一项不在清单内'])
    expect(text(warn)).toContain('长度：卷（不参与统计维度）')

    /* 清空：不再显示结果，也不去试算 */
    const before = requested('tryDimensionNorm').length
    await type(one('[data-role="try-text"] input, input[data-role="try-text"]', norm()), '  ')
    await until(() => !norm().querySelector('[data-role="try-result"]'), '结果收起')
    expect(requested('tryDimensionNorm')).toHaveLength(before)
  })

  it('试一试：后端拒绝（写法太长）时把后端的话写出来，不弹全局提示', async () => {
    await openNorm()
    kit.override = (req) => (req.operationId === 'tryDimensionNorm' ? bizError(2003, '规格写法太长', 400) : undefined)
    await type(one('[data-role="try-text"] input, input[data-role="try-text"]', norm()), '1'.repeat(120))
    await until(() => text(norm().querySelector('[data-role="try-result"]')) === '规格写法太长', '后端的话')
    expect(kit.errors).toEqual([])
  })
})

describe('规格归一：方矩管、公称口径对照、待归一的规格写法', () => {
  it('方矩管：一个合并组一行、不在组里的规格各一行；大边在前的写法注在后面；在哪些品名里有', async () => {
    await openNorm()
    const table = one('[data-table="sq"]', norm())
    expect(plainHead(table)).toEqual(['厂家端显示为', '包含的规格（含两种边长写法）', '类型', '在哪些品名里有', '操作'])
    expect(plainRows(table)).toEqual([
      ['20*40/30*30', '20*40（= 40*20）30*30', '合并组', '方矩管、镀锌带方矩管、热镀锌方矩管', '编辑成员解散'],
      ['25*50', '25*50（= 50*25）', '单独规格', '方矩管、镀锌带方矩管、热镀锌方矩管', '与其他规格合并'],
      ['40*60/50*50', '40*60（= 60*40）50*50', '合并组', '方矩管、镀锌带方矩管、热镀锌方矩管', '编辑成员解散'],
      ['40*80/60*60', '40*80（= 80*40）60*60', '合并组', '方矩管、镀锌带方矩管、热镀锌方矩管', '编辑成员解散'],
      ['50*100', '50*100（= 100*50）', '单独规格', '方矩管、镀锌带方矩管、热镀锌方矩管', '与其他规格合并'],
      /* 先后照原型（M.sqCmp）：两条边加起来短的在前，80*80 排在 60*120 前面 */
      ['80*80', '80*80', '单独规格', '方矩管、镀锌带方矩管、热镀锌方矩管', '与其他规格合并'],
      ['60*120', '60*120（= 120*60）', '单独规格', '方矩管、镀锌带方矩管、热镀锌方矩管', '与其他规格合并'],
      ['100*100', '100*100', '单独规格', '方矩管、热镀锌方矩管', '与其他规格合并'],
      ['100*150', '100*150（= 150*100）', '单独规格', '方矩管、热镀锌方矩管', '与其他规格合并'],
      ['150*150', '150*150', '单独规格', '方矩管、热镀锌方矩管', '与其他规格合并'],
    ])
    expect(text(norm())).toContain('适用品名：方矩管、镀锌带方矩管、热镀锌方矩管')
  })

  it('公称口径与外径对照：十二个公称口径，标准外径、企业常报的外径写法、英制和俗称、归一示例；容差只显示现值', async () => {
    await openNorm()
    const table = one('[data-table="dn"]', norm())
    expect(plainHead(table)).toEqual(['公称口径（内径）', '标准外径（mm）', '企业常报的外径写法（mm）', '英制、俗称', '归一示例', '操作'])
    const body = plainRows(table)
    expect(body.map((r) => r[0])).toEqual(['DN15', 'DN20', 'DN25', 'DN32', 'DN40', 'DN50', 'DN65', 'DN80', 'DN100', 'DN125', 'DN150', 'DN200'])
    expect(body[5]).toEqual(['DN50', '60.3', '6059.5', '2"2寸', '60*3.5 → DN50 × 3.5', '编辑'])
    expect(tags(all('tbody tr', table)[3])).toEqual(['42', '42.3', '1 1/4"', '1.2寸', '1寸2'])
    expect(text(one('[data-role="tolerance"]', norm()))).toBe('外径匹配容差 ±0.5 mm示例参数调整容差')
    /* 容差是平台参数，不在主数据变更流程里：按钮点不了并写明 */
    expect(button('调整容差', norm()).disabled).toBe(true)
    expect(button('调整容差', norm()).title).toBe(WAITING.tolerance)
    expect(all('[data-role="wait-note"]', norm()).map((n) => text(n))).toContain(WAITING.tolerance)
    /* 表下面的说明照原型：声明管的是焊管、镀锌管，只对声明之后上传的数据起作用 */
    expect(text(norm())).toContain('企业可以在“上传设置”里声明本企业的焊管、镀锌管规格报的是公称口径还是外径，声明之后上传的数据按声明处理。无缝管按外径，不用这张表。')
  })

  it('待归一的规格写法：队列还没有接口，表头照原型，表里写明在等什么', async () => {
    await openNorm()
    const table = one('[data-table="norm-queue"]', norm())
    expect(plainHead(table)).toEqual(['品名', '企业上传的写法', '涉及企业', '现在的处理结果', '操作'])
    expect(plainRows(table)).toEqual([[WAITING.normQueue]])
    expect(table.querySelectorAll('button')).toHaveLength(0)
  })

  it('只读角色：三张表没有操作列，没有新增、新建、调整的按钮', async () => {
    await openNorm(['OP_OPERATOR'])
    expect(plainHead(one('[data-table="sq"]', norm())).at(-1)).toBe('在哪些品名里有')
    expect(plainHead(one('[data-table="dn"]', norm())).at(-1)).toBe('归一示例')
    expect(buttons(norm())).toEqual(['50*100*2.75', '100*50*2.75', '60*60*2.75'])
    expect(text(one('[data-role="tolerance"]', norm()))).toBe('外径匹配容差 ±0.5 mm示例参数')
  })

  it('规则取不到：两张表写“加载失败”和“重试”，不弹全局提示；重试以后出来', async () => {
    kit.override = (req) => (req.operationId === 'getDimensionNormRules' ? bizError(9001, '系统内部错误', 500) : undefined)
    await openNorm()
    expect(text(one('[data-role="sq-failed"]', norm()))).toBe('加载失败 重试')
    expect(text(one('[data-role="dn-failed"]', norm()))).toBe('加载失败 重试')
    expect(text(one('[data-role="tolerance"]', norm()))).toContain('±— mm')
    expect(kit.errors).toEqual([])
    kit.override = null
    await click(button('重试', one('[data-table="dn"]', norm())))
    await until(() => plainRows(one('[data-table="dn"]', norm())).length === 12, '对照表')
    expect(plainRows(one('[data-table="sq"]', norm()))).toHaveLength(10)
  })
})

describe('归一回补批次', () => {
  const stats = (): string[] => all('.bf-stat', backfill()).map((s) => text(s))

  it('三格：下一个回补生效日、回补生效周期、最小回补批量（等于 k 时写“等于格子阈值 k（5），不得小于 k”）', async () => {
    await openNorm()
    expect(stats()).toEqual([
      '下一个回补生效日2026-12-01调度任务在当日的聚合窗口内统一执行',
      '回补生效周期每旬 1 次生效日取每旬首日（1 日、11 日、21 日），是整周期的首日，一个整周期不会前一半按旧规则、后一半按新规则',
      '最小回补批量5 家等于格子阈值 k（5），不得小于 k；按格子数企业，并要满足优势度门槛',
    ])
    expect(text(backfill())).not.toContain('示例参数')
  })

  it.each([
    ['monthly', '回补生效周期每自然月 1 次生效日取每月 1 日，是整周期的首日，一个整周期不会前一半按旧规则、后一半按新规则'],
    ['quarterly', '回补生效周期每季度 1 次生效日取每季度首月 1 日，是整周期的首日，一个整周期不会前一半按旧规则、后一半按新规则'],
  ])('回补生效周期是 %s 时的文字；最小回补批量大于 k 时写“不得小于 k（5）”', async (frequency, cycle) => {
    kit.override = (req) => (req.operationId === 'getNormBackfillOverview' ? { nextEffectiveDate: '2027-01-01', frequency, minBackfillBatch: 8, k: 5, itemCount: 0 } : undefined)
    await openNorm()
    expect(stats()).toEqual(['下一个回补生效日2027-01-01调度任务在当日的聚合窗口内统一执行', cycle, '最小回补批量8 家不得小于 k（5）；按格子数企业，并要满足优势度门槛'])
    /* 总览里没有批次（还没有待回补项）：不去取回补项，表里写明 */
    expect(text(one('[data-role="bf-items-title"]', backfill()))).toBe('本批待回补项（回补生效日 2027-01-01，共 0 项）')
    expect(plainRows(one('[data-table="bf-items"]', backfill()))).toEqual([['本批暂无待回补项']])
    expect(requested('listNormBackfillItems').map((c) => c.path.batchId)).not.toContain('9100')
  })

  it('本批待回补项：七列；涉及企业和行数有就写、没有写“执行时统计”；上一批留下来的标出来', async () => {
    await openNorm()
    expect(text(one('[data-role="bf-items-title"]', backfill()))).toBe('本批待回补项（回补生效日 2026-12-01，共 4 项）')
    const table = one('[data-table="bf-items"]', backfill())
    expect(plainHead(table)).toEqual(['品名', '规格写法或清单变更', '去向的规格', '涉及企业', '涉及行数', '处理人 / 复核人', '状态'])
    expect(plainRows(table)).toEqual([
      ['焊管', '公称口径与外径对照表新增外径写法 60.3（归 DN50）复核通过 2026-11-23 10:26', 'DN50', '14 家', '2,380', '林若彤 / 赵启明', '待回补生效日判定'],
      ['方矩管', '写法 75*75 新增为标准规格复核通过 2026-11-23 15:40', '75*75', '11 家', '1,642', '赵启明 / 林若彤', '待回补生效日判定'],
      ['镀锌管', '俗称“1.2 寸”登记到 DN32复核通过 2026-11-24 09:12', 'DN32', '5 家', '318', '林若彤 / 赵启明', '待回补生效日判定'],
      ['焊管', '写法 42*3.25 确认按外径处理（只对 2 家企业）复核通过 2026-10-22 14:05', 'DN32', '2 家', '96', '林若彤 / 赵启明', '上一批未达到，本批重新判定2026-11-01、2026-11-11、2026-11-21 三个批次所有历史格子都没有达到条件'],
    ])
    expect(text(backfill())).toContain('这里的数达到 5 家不代表每个格子都能回补')
  })

  it('批次执行以前后端不统计涉及的企业和行数：写“执行时统计”', async () => {
    await open()
    /* 复核通过一张在回补范围内的变更：它的待回补项挂到本批，企业数和行数还没有 */
    await click(button('复核通过', one('.pend-item[data-change="9010"]')))
    await click(button('复核通过', box()))
    await switchTab(block('dim'), 'norm')
    await until(() => !!norm().querySelector('[data-table="bf-runs"]'), '规格归一页签')
    const last = plainRows(one('[data-table="bf-items"]', backfill())).at(-1)!
    expect(last.slice(0, 5)).toEqual(['方矩管', '新增方矩管标准规格“90*90”（适用：方矩管、热镀锌方矩管）复核通过 2026-11-24 15:00', '90*90', '执行时统计', '执行时统计'])
    expect(text(one('[data-role="bf-items-title"]', backfill()))).toBe('本批待回补项（回补生效日 2026-12-01，共 5 项）')
  })

  it('历次批次的执行结果：一个批次一行标题（日期、已发布或整批未发布、说明），下面是它的各项', async () => {
    await openNorm()
    const table = one('[data-table="bf-runs"]', backfill())
    expect(plainHead(table)).toEqual(['品名', '规格写法或清单变更', '去向', '回补了哪些周期和地区', '没有达到条件的'])
    const body = plainRows(table)
    expect(body.filter((r) => r.length === 1).map((r) => r[0].replace(/\d\d:\d\d 执行.*$/, ''))).toEqual(['2026-11-21 批次已发布', '2026-11-11 批次已发布', '2026-11-01 批次已发布', '2026-10-21 批次整批未发布'])
    expect(body[0][0]).toBe('2026-11-21 批次已发布02:10 执行，02:41 完成；2 项中 1 项部分回补、1 项未回补；发布前检查通过；已通知受影响的下游经销企业 16 家')
    expect(body[1]).toEqual(['焊管', '公称口径与外径对照表新增外径写法 48.3（归 DN40）', 'DN40', '2026-05 上旬至 2026-11 中旬共 20 个整旬：全国各旬；河北、山东、江苏、天津 4 省各旬；广东、浙江 2026-08 上旬至 2026-11 中旬', '其余 9 个省，以及广东、浙江 2026-05 上旬至 2026-07 下旬：格子涉及的企业数不足，这些省的行在全国也不计入，留到下一批'])
    /* 没有“没有达到条件的”写“无” */
    expect(body[4].at(-1)).toBe('无')
    expect(body.at(-1)).toEqual(['镀锌管', '公称口径与外径对照表新增外径写法 114（归 DN100）', 'DN100', '未发布', '整批未发布'])
    expect(tags(table)).toEqual(['已发布', '已发布', '已发布', '整批未发布'])
  })

  it('没有提前回补、强制回补的入口：这一块一个按钮都没有', async () => {
    await openNorm(['OP_SUPER'])
    expect(buttons(backfill())).toEqual([])
    expect(text(backfill())).toContain('这里没有手工提前回补、单项强制回补的入口。')
  })

  it('“防反推参数”：进得去那个页面的角色是链接，进不去的是文字', async () => {
    await openNorm(['OP_SUPER'])
    expect(one('[data-role="bf-params"] a', backfill()).getAttribute('href')).toBe('/admin/privacy-params')
    kit.wrapper!.unmount()
    await openNorm(['OP_MASTER'])
    expect(backfill().querySelector('[data-role="bf-params"] a')).toBeNull()
    expect(text(one('[data-role="bf-params"]', backfill()))).toBe('回补生效周期和最小回补批量是防反推参数，在防反推参数里调整，须双人复核并在生效前公告；这里不能修改。')
  })

  it('取不到：写“加载失败”和“重试”，不弹全局提示；重试以后出来', async () => {
    kit.override = (req) => (req.operationId === 'listNormBackfillBatches' ? bizError(9001, '系统内部错误', 500) : undefined)
    await openNorm()
    expect(text(one('[data-role="backfill-failed"]', backfill()))).toBe('加载失败 重试')
    expect(kit.errors).toEqual([])
    kit.override = null
    await click(button('重试', backfill()))
    await until(() => !!backfill().querySelector('[data-table="bf-runs"]'), '回补批次')
    expect(all('.bf-stat', backfill())).toHaveLength(3)
  })
})

describe('规格归一的弹窗', () => {
  it('新增标准规格：小边在前；所选品名里都有了就拦住；提交的是各品名各一条“新增标准规格”', async () => {
    await openNorm()
    await click(button('新增标准规格', norm()))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('新增标准规格（方矩管）')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['边长', '标准规格', '适用品名', '生效日期', '新增原因'])
    expect(all('.el-checkbox', dlg).map((c) => text(c))).toEqual(['方矩管', '镀锌带方矩管', '热镀锌方矩管'])
    expect(all<HTMLInputElement>('.el-checkbox input', dlg).map((c) => c.checked)).toEqual([true, true, true])
    const blockText = (): string => text(one('[data-role="block"]', dlg))
    expect(text(dlg)).toContain('70*70')
    expect(text(dlg)).toContain('回补生效日（下一个 2026-12-01）')
    /* 生效日期不早于提交后第 7 日（原型的口径） */
    expect(text(dlg)).toContain(`不早于 ${dateAfter(7)}`)
    expect(blockText()).toBe('请填写新增原因')

    await setValue('ElInputNumber', 100, dlg, 'ss-a')
    await setValue('ElInputNumber', 50, dlg, 'ss-b')
    expect(text(dlg)).toContain('小边在前；100*50 的写法归到这个规格')
    expect(tags(dlg)).toEqual(['所选品名里已有这个规格'])
    expect(blockText()).toBe('所选品名里已有这个规格')

    /* 100*100 镀锌带方矩管里还没有：只给它加 */
    await setValue('ElInputNumber', 100, dlg, 'ss-b')
    expect(tags(dlg)).toEqual([])
    await type(one('textarea', dlg), '待归一队列里有 6 家企业上传了这个规格')
    expect(blockText()).toBe('')
    await click(button('提交复核', dlg))
    expect(text(box().querySelector('.el-message-box__message'))).toBe(`新增方矩管标准规格“100*100”（适用：镀锌带方矩管）。生效日期 ${dateAfter(7)}。提交后须由另一人复核。`)
    await click(button('提交复核', box()))
    expect(writes()).toEqual(['createMasterChange', 'assessMasterChange', 'submitMasterChange'])
    expect(requested('createMasterChange')[0].body).toEqual({
      categoryCode: 'PIPE',
      target: '方矩管 · 标准规格清单',
      content: '新增方矩管标准规格“100*100”（适用：镀锌带方矩管）',
      ops: [{ kind: 'std_value_add', body: { productId: '700505', dimId: '71031', value: '100*100' } }],
    })
    expect(requested('submitMasterChange')[0].body).toEqual({ reason: '待归一队列里有 6 家企业上传了这个规格', effectiveDate: dateAfter(7) })
    expect(openTitles()).toEqual([])
    expect(messages()).toContain('已提交复核（MDC-1124-005），须由另一人复核后生效')
  })

  it('新建合并组：至少两个规格；已经在别的组里的规格选不了；提交的是“新建或调整规格合并组”', async () => {
    await openNorm()
    await click(button('与其他规格合并', rowOf(one('[data-table="sq"]', norm()), '25*50')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('新建规格合并组')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['组内规格', '厂家端显示', '适用品名', '生效日期', '调整原因'])
    const blockText = (): string => text(one('[data-role="block"]', dlg))
    expect(blockText()).toBe('至少选两个规格')
    expect(text(dlg)).toContain('方矩管、镀锌带方矩管、热镀锌方矩管三个品名共用同一套合并组')
    const select = kit.wrapper!.findAllComponents({ name: 'ElSelect' }).find((s) => s.attributes('data-role') === 'sg-members')!
    expect(select.props('modelValue')).toEqual(['25*50'])
    const options = kit.wrapper!.findAllComponents({ name: 'ElOption' }).filter((o) => String(o.props('label')).includes('（已在“'))
    expect(options.map((o) => [o.props('label'), o.props('disabled')])).toEqual([
      ['20*40（已在“20*40/30*30”组）', true], ['30*30（已在“20*40/30*30”组）', true],
      ['40*60（已在“40*60/50*50”组）', true], ['50*50（已在“40*60/50*50”组）', true],
      ['40*80（已在“40*80/60*60”组）', true], ['60*60（已在“40*80/60*60”组）', true],
    ])
    /* 选的先后不管，组名按边长排 */
    await choose('sg-members', ['80*80', '25*50'])
    expect(text(dlg)).toContain('25*50/80*80合为一行；壁厚仍按实际数值')
    expect(blockText()).toBe('请填写调整原因')
    await type(one('textarea', dlg), '用同一种带钢生产')
    await click(button('提交复核', dlg))
    await click(button('提交复核', box()))
    expect(requested('createMasterChange')[0].body).toEqual({
      categoryCode: 'PIPE',
      target: '方矩管 · 规格合并组',
      content: '新建规格合并组“25*50/80*80”',
      ops: [{ kind: 'merge_group_save', body: { family: 'square_tube', members: ['25*50', '80*80'] } }],
    })
    expect(openTitles()).toEqual([])
  })

  it('编辑成员：成员没变不能提交；改了带着合并组的标识提交。解散：不用选规格，提交的是“解散规格合并组”', async () => {
    await openNorm()
    const row = (): HTMLElement => rowOf(one('[data-table="sq"]', norm()), '40*80/60*60')
    await click(button('编辑成员', row()))
    let dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑规格合并组')
    await type(one('textarea', dlg), '加一个规格')
    expect(text(one('[data-role="block"]', dlg))).toBe('还没有修改')
    await choose('sg-members', ['40*80', '60*60', '50*100'])
    expect(text(one('[data-role="block"]', dlg))).toBe('')
    await click(button('提交复核', dlg))
    await click(button('提交复核', box()))
    const saved = requested('createMasterChange')[0].body as { content: string; ops: { kind: string; body: Record<string, unknown> }[] }
    expect(saved.content).toBe('规格合并组“40*80/60*60”改为“40*80/60*60/50*100”')
    expect(saved.ops).toHaveLength(1)
    expect(saved.ops[0].kind).toBe('merge_group_save')
    expect(saved.ops[0].body.members).toEqual(['40*80', '60*60', '50*100'])
    expect(saved.ops[0].body.family).toBe('square_tube')
    const groupId = saved.ops[0].body.groupId
    expect(typeof groupId).toBe('string')

    kit.calls.length = 0
    await click(button('解散', row()))
    dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('解散规格合并组')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['厂家端显示', '适用品名', '生效日期', '调整原因'])
    expect(text(dlg)).toContain('40*80、60*60解散后各自单独一行')
    expect(text(dlg.querySelector('.tip-box'))).toContain('这一组在厂家端拆成 2 行')
    await type(one('textarea', dlg), '两个规格分开看')
    await click(button('提交复核', dlg))
    await click(button('提交复核', box()))
    expect(requested('createMasterChange')[0].body).toMatchObject({
      content: '解散规格合并组“40*80/60*60”，组内规格各自单独一行',
      ops: [{ kind: 'merge_group_dissolve', body: { family: 'square_tube', groupId } }],
    })
  })

  it('编辑公称口径对照：加外径写法要过校验（不能重复、不能和别的公称口径太近）；加和去掉各拼成一条操作', async () => {
    await openNorm()
    await click(button('编辑', rowOf(one('[data-table="dn"]', norm()), 'DN50')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('编辑公称口径对照 · DN50')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['公称口径', '标准外径', '企业常报的外径', '英制、俗称', '生效日期', '调整原因'])
    expect(text(dlg)).toContain('60.3 mm取自国家标准，不能在这里改')
    expect(text(dlg)).toContain('与这些外径相差 ±0.5 mm 以内的写法，都归到 DN50。')
    const ods = (): string[] => tags(dlg, '[data-role="de-od"]')
    const names = (): string[] => tags(dlg, '[data-role="de-name"]')
    expect([ods(), names()]).toEqual([['60', '59.5'], ['2"', '2寸']])
    const blockText = (): string => text(one('[data-role="block"]', dlg))
    expect(blockText()).toBe('还没有修改')

    await setValue('ElInputNumber', 60, dlg, 'de-add-od')
    await click(one('[data-role="de-add-od-btn"]', dlg))
    expect(text(one('[data-role="de-err"]', dlg))).toBe('60 已在列表里')
    /* 容差 0.5：相差在两倍容差（1.0）以内就会同时对上两个公称口径 */
    await setValue('ElInputNumber', 49.2, dlg, 'de-add-od')
    await click(one('[data-role="de-add-od-btn"]', dlg))
    expect(text(one('[data-role="de-err"]', dlg))).toBe('49.2 与 DN40 的外径 48.3 太近，容差内会同时对上两个公称口径，不能加入')
    await setValue('ElInputNumber', 61, dlg, 'de-add-od')
    await click(one('[data-role="de-add-od-btn"]', dlg))
    expect(dlg.querySelector('[data-role="de-err"]')).toBeNull()
    expect(ods()).toEqual(['60', '59.5', '61'])

    /* 别的公称口径下已经登记的俗称加不进来 */
    await type(one('[data-role="de-add-name"] input, input[data-role="de-add-name"]', dlg), ' 3寸 ')
    await click(one('[data-role="de-add-name-btn"]', dlg))
    expect(messages()).toContain('“3寸”已登记在某个公称口径下')
    expect(names()).toEqual(['2"', '2寸'])
    await type(one('[data-role="de-add-name"] input, input[data-role="de-add-name"]', dlg), '二 寸')
    await click(one('[data-role="de-add-name-btn"]', dlg))
    expect(names()).toEqual(['2"', '2寸', '二寸'])
    /* 去掉一个外径写法 */
    await click(one('.el-tag__close', all('[data-role="de-od"]', dlg)[1]))
    expect(ods()).toEqual(['60', '61'])

    expect(blockText()).toBe('请填写调整原因')
    await type(one('textarea', dlg), '客户常用外径')
    await click(button('提交复核', dlg))
    expect(text(box().querySelector('.el-message-box__message'))).toBe(`DN50：外径写法新增 61；外径写法去掉 59.5；英制、俗称新增 二寸。生效日期 ${dateAfter(7)}。提交后须由另一人复核。`)
    await click(button('提交复核', box()))
    const created = requested('createMasterChange')[0].body as { target: string; ops: { kind: string; body: Record<string, unknown> }[] }
    expect(created.target).toBe('焊管、镀锌管 · 公称口径与外径对照表')
    expect(created.ops.slice(0, 2)).toEqual([
      { kind: 'dn_entry_add', body: { dnCode: 'DN50', kind: 'od', text: '61' } },
      { kind: 'dn_entry_add', body: { dnCode: 'DN50', kind: 'inch', text: '二寸' } },
    ])
    expect(created.ops[2].kind).toBe('dn_entry_remove')
    expect(Object.keys(created.ops[2].body)).toEqual(['mapId'])
    expect(created.ops).toHaveLength(3)
    expect(openTitles()).toEqual([])
    /* 提交以后出现在“草稿与待复核的变更”里 */
    expect(text(all('.pend-item', block('pend'))[0].querySelector('.bd b'))).toBe('焊管、镀锌管 · 公称口径与外径对照表')
  })

  it('只读角色没有这些弹窗的入口', async () => {
    await openNorm(['OP_OPERATOR'])
    expect(hasButton('新增标准规格', norm())).toBe(false)
    expect(hasButton('新建合并组', norm())).toBe(false)
    expect(hasButton('编辑', one('[data-table="dn"]', norm()))).toBe(false)
  })
})
