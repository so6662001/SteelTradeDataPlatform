/* PG-O07 全品类主数据工作台（运营后台）：T-M1-13 做的标题区、指标卡、全品类总览、统计维度模板、品名归属与计量单位、分段字典、
 * 大类变更、品类受理范围、主数据维护、生产厂家与品牌、变更日志和编辑弹窗；T-M1-14 接上的主数据变更流程（草稿与待复核的变更、
 * 编辑器的影响评估和提交复核、大类变更的权限影响评估）、标准取值表、品名披露粒度、规格归一和归一回补批次、分品类披露粒度。
 * 页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），mock 的示例数据是原型页面上的那些；mock 不分运营后台里的角色，
 * “主数据管理员调披露粒度得 1102”用开发设置里的出错模拟来回。
 * 现在没有接口的（待映射队列、规格属性模板、质量规则集、字典版本等）页面上写明在等谁，这里看的是那句说明和按钮点不了。
 * 每一步发什么请求、请求体是什么是组件测试在看（frontend/tests/views/master-category*.test.ts）。
 * 对着真实接口的用例在 live/master-category.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('admin', 'master-category')

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: { signInAs(id: { portal: 'admin'; role: RoleCode }): Promise<void> }, role: RoleCode, mock: MockSettings = {}): Promise<void> {
  await shell.signInAs({ portal: 'admin', role })
  await page.addInitScript(
    ([settings]) => {
      if (window.sessionStorage.getItem('e2e-category-seeded')) return
      window.sessionStorage.setItem('e2e-category-seeded', '1')
      /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
      if (settings) window.localStorage.setItem('stp-mock', settings)
    },
    [mock.fault || mock.delay ? JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 }) : ''] as const,
  )
  await page.goto(PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('全品类主数据工作台')
}

const block = (page: Page, name: string): Locator => page.locator(`.stp-content [data-block="${name}"]`)
const stat = (page: Page, label: string): Locator => block(page, 'stats').locator('.stat').filter({ has: page.locator('.label', { hasText: label }) })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const tableRows = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const rowOf = (root: Locator, name: string): Locator => root.locator('.el-table__body tr.el-table__row, table.plain-table tbody tr').filter({ has: root.page().locator(`td:first-child :text-is("${name}")`) })
const tab = (root: Locator, label: string): Locator => root.locator('.el-tabs__item', { hasText: label })
const treeNode = (page: Page, name: string): Locator => page.locator('.md-tree .el-tree-node__content').filter({ has: page.locator(`.node > span:first-child:text-is("${name}")`) })
const options = (page: Page): Locator => page.locator('.el-select-dropdown:visible .el-select-dropdown__item')

/** 北京时间今天往后第几天（页面上默认的生效日期是这样算的） */
const dateAfter = (days: number): string => new Date(Date.now() + 8 * 3600_000 + days * 86_400_000).toISOString().slice(0, 10)

/** 在下拉框里选一项（按选项的文字） */
async function pick(page: Page, select: Locator, label: string): Promise<void> {
  await select.click()
  await options(page).filter({ hasText: new RegExp(`^${label.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`) }).click()
}

test.describe('全品类主数据工作台 · 主数据管理员', () => {
  test('页面的区块齐全：标题区、指标卡、全品类总览、统计维度、大类变更、受理范围、主数据维护、品牌、变更日志；后三个页签、草稿与待复核的变更、待映射队列', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')

    await expect(page.locator('.stp-page-head p')).toContainText('全品类接入、分级标准化')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['导出字典', '发布字典版本'])
    await expect(page.locator('.stp-page-head .actions button').first()).toBeDisabled()
    /* 已发布的字典版本没有接口：不写一个假的版本号 */
    await expect(page.locator('.stp-page-head .actions span.small')).toHaveText('已发布 —')

    await expect(block(page, 'stats').locator('.stat .label')).toHaveText(['标准品类映射率', '待映射积压', '达到上线门槛的大类', '字典规模：标准品名', '长尾归口“其他品名”占比'])
    await expect(stat(page, '标准品类映射率').locator('.value')).toHaveText('—%')
    await expect(stat(page, '待映射积压').locator('.value')).toHaveText('1,246项')
    await expect(stat(page, '达到上线门槛的大类').locator('.value')).toHaveText('—/ 8 个')
    await expect(stat(page, '字典规模').locator('.value')).toHaveText('29个')
    await expect(stat(page, '字典规模').locator('.foot')).toHaveText('牌号 23别名 —规格段方案 — 套')
    await expect(stat(page, '长尾归口').locator('.foot')).toHaveText('最高：不锈钢 11.2%')
    await expect(page.locator('.stat-note')).toContainText('指标卡里显示“—”的数现在没有接口')

    const overview = block(page, 'overview')
    await expect(overview.locator('.el-table__header th')).toHaveText(['大类', '当前标准化深度', '统计维度模板 / 计量', '目标深度', '最细披露粒度（地区 / 时间 / 规格）', '映射率', '待映射积压', '“其他品名”占比', '上线门槛', '操作'])
    await expect(tableRows(overview).locator('td:first-child')).toHaveText(['建筑钢材', '热轧板卷', '中厚板', '冷轧及涂镀', '管材', '型钢', '优特钢', '不锈钢', '配套辅材'])
    await expect(rowOf(overview, '建筑钢材').locator('td')).toHaveText(['建筑钢材', 'L1L2L3L4L5到规格段', '建材吨规格', 'L5', '地级市 / 日 / 规格段', '98.4%', '38 项', '0.4%', '—', '披露粒度提升深度拆分归口'])
    await expect(rowOf(overview, '配套辅材').locator('td').nth(2)).toHaveText('其他品类数量规格')

    const dim = block(page, 'dim')
    await expect(dim.locator('.el-tabs__item')).toHaveText(['统计维度模板', '品名归属与计量单位', '分段字典', '标准取值表V0.8', '品名披露粒度V0.8', '规格归一新'])
    await expect(dim.locator('[data-table="tpl"] tbody tr td:first-child')).toHaveText(['建材', '板材', '管材', '型材', '其他品类'])
    /* 后三个页签点开才取数 */
    await tab(dim, '标准取值表').click()
    await expect(dim.locator('[data-table="val"] tbody tr')).toHaveCount(20)
    await expect(dim.locator('[data-table="cands"] tbody tr')).toHaveCount(1)
    await tab(dim, '品名披露粒度').click()
    await expect(dim.locator('[data-table="open"] tbody tr')).toHaveCount(13)
    await tab(dim, '规格归一').click()
    await expect(dim.locator('[data-role="try-result"] .norm-big')).toHaveText(['50*100', '2.75'])
    await expect(dim.locator('[data-table="bf-items"] tbody tr')).toHaveCount(4)

    await expect(block(page, 'catchg').locator('.card-title button')).toHaveText(['品名调到另一个大类', '拆分大类', '合并大类', '新增大类'])
    await expect(block(page, 'catchg').locator('[data-table="catchg"] tbody tr')).toHaveCount(9)
    await expect(block(page, 'scope').locator('.scope-col').first().locator('li').first()).toHaveText('建筑钢材：螺纹钢、盘螺、高线')
    /* 草稿与待复核的变更：自己的草稿一张、别人提交的待复核一张 */
    await expect(block(page, 'pend').locator('.pend-item .el-tag')).toHaveText(['草稿', '待复核'])

    const maintain = block(page, 'maintain')
    await expect(maintain.locator('.card-title small')).toHaveText('当前：建筑钢材 › 螺纹钢（建筑钢材当前深度 L4）')
    await expect(maintain.locator('.el-tabs__item')).toHaveText(['材质（牌号）与别名库', '规格属性模板与规格段方案', '兼容性规则', '计量单位与理论重量换算', '分品类质量规则集'])
    await expect(maintain.locator('[data-table="material"] .el-table__header th')).toHaveText(['标准牌号', '钢种（归并）', '别名（用于自动匹配）', '国标', '美标', '日标', '欧标'])

    const brand = block(page, 'brand')
    await expect(brand.locator('.el-table__header th')).toHaveText(['所属的生产厂家', '品牌', '简称、别名（用于自动匹配）', '适用的大类', '关联的购买主体', '版本', '操作'])
    await expect(tableRows(brand)).toHaveCount(9)
    await expect(tableRows(brand).last().locator('td').first()).toHaveText('不对应具体厂家')
    await expect(block(page, 'queue').locator('[data-table="queue"] .el-table__header th')).toHaveText(['大类', '', '类型', '原始值', '出现企业数', '影响行数', '系统推荐标准值', '置信度', '操作'])
    await expect(block(page, 'queue').locator('[data-role="waiting-queue"]')).toContainText('待映射队列现在没有接口')
    await expect(block(page, 'queue').getByRole('button', { name: '批量确认（0）' })).toBeDisabled()

    const logs = block(page, 'logs')
    await expect(logs.locator('.el-table__header th')).toHaveText(['时间', '操作人', '对象', '变更内容', '影响评估', '字典版本', '状态'])
    await expect(tableRows(logs)).toHaveCount(9)
  })

  test('全品类总览的三个操作：披露粒度、提升深度、拆分归口；点待映射积压的数滚到待映射队列', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const overview = block(page, 'overview')

    await rowOf(overview, '冷轧及涂镀').getByRole('button', { name: '披露粒度' }).click()
    const grain = dialog(page, '配置披露粒度 · 冷轧及涂镀')
    await expect(grain.locator('.el-form-item__label')).toHaveText(['最细地区', '最细时间', '最细规格层级', '变更原因'])
    /* 打开是现在的配置；现在到 L3（材质）：规格段、单规格不可选 */
    await expect(grain.locator('.el-radio-button.is-disabled')).toHaveText(['规格段', '单规格'])
    await expect(grain.locator('.el-radio-button.is-active')).toHaveText(['地级市', '日', '材质'])
    await expect(grain.locator('[data-role="block"]')).toHaveText('还没有修改')
    await expect(grain.getByRole('button', { name: '提交复核' })).toBeDisabled()
    /* 只变粗是收紧：复核通过后即生效 */
    await grain.locator('.el-radio-button', { hasText: /^省$/ }).click()
    await expect(grain.locator('[data-role="grain-effect"]')).toHaveText('只变粗，属于收紧：复核通过后即生效。')
    await expect(grain.locator('[data-role="block"]')).toHaveText('请填写变更原因')
    await grain.locator('textarea').fill('冷轧及涂镀在地级市的屏蔽率过高')
    await grain.getByRole('button', { name: '提交复核' }).click()
    await expect(page.locator('.el-message').last()).toContainText('披露粒度变更已提交复核（DSG-')
    await expect(grain).toBeHidden()
    /* 还没有复核：现行的不变，这一行带上“变更待复核”，不能再提交 */
    await expect(rowOf(overview, '冷轧及涂镀').locator('td').nth(4)).toHaveText('地级市 / 日 / 材质变更待复核')
    await rowOf(overview, '冷轧及涂镀').getByRole('button', { name: '披露粒度' }).click()
    await expect(grain.locator('[data-role="block"]')).toContainText('这个大类已有一条在途的变更')
    await grain.getByRole('button', { name: '取消' }).click()
    await expect(grain).toBeHidden()

    await rowOf(overview, '冷轧及涂镀').getByRole('button', { name: '提升深度' }).click()
    const depth = dialog(page, '提升标准化深度 · 冷轧及涂镀')
    await expect(depth.locator('.row .level-tag')).toHaveText(['L3 材质', 'L4 规格段'])
    await expect(depth.locator('[data-table="depth-checks"] tbody tr')).toHaveText(['映射率达到该大类门槛94.6%—', '规格段字典与方案已通过品类评审——', '兼容性规则已配置——', '待映射积压不超过 200 项148 项—'])
    await expect(depth.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await depth.getByRole('button', { name: '取消' }).click()

    await rowOf(overview, '管材').getByRole('button', { name: '拆分归口' }).click()
    const split = dialog(page, '拆分归口项 · 管材 › 其他品名')
    await expect(split).toContainText('“其他品名”占管材入库行数的 6.4%')
    await expect(split.locator('[data-table="split-cands"] .el-table__empty-block')).toContainText('归口项里出现最多的原始品名现在没有接口')
    await expect(split.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await split.getByRole('button', { name: '取消' }).click()
    await expect(split).toBeHidden()

    await rowOf(overview, '管材').locator('a.num').click()
    await expect(block(page, 'queue')).toBeInViewport()
  })

  test('统计维度的三个页签：模板、品名归属与计量单位（含型材第二维度）、分段字典', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const dim = block(page, 'dim')

    await expect(dim.locator('[data-table="tpl"] thead th')).toHaveText(['模板', '维度定义（名称 · 取值类型 · 单位 · 接口字段）', '披露层级路径（最细 → 最粗，格子不足时依次上卷）', '归属的大类', '计量类型', '版本', '操作'])
    await expect(rowOf(dim, '板材').locator('td')).toHaveText(['板材', '第一维度 厚度 · 连续 · mm · thickness · 必填第二维度 宽度 · 连续 · mm · width · 必填', '厚度 × 宽度 → 厚度（不分宽度） → 品名不分段：厂家直接看实际厚度 × 实际宽度，没有厚度段、宽度段一层', '热轧板卷、中厚板、冷轧及涂镀', '吨位', '—', '编辑'])
    await expect(rowOf(dim, '型材').locator('td').nth(2)).toContainText('【规格（不分段）、规格段 × 段】')

    await tab(dim, '品名归属与计量单位').click()
    await expect(dim.locator('[data-table="unit"] tbody tr')).toHaveCount(9)
    await expect(dim.locator('[data-table="unit"] tbody tr').last().locator('td')).toHaveText(['配套辅材非钢材', '钢筋连接套筒、脚手架扣件、法兰', '其他品类', '数量', '按品名设置，见右侧', '编辑'])
    await expect(dim.locator('[data-table="ns-unit"] tbody tr')).toHaveText(['钢筋连接套筒个“只”按 1:1 换算，“枚”按 1:1 换算', '脚手架扣件套未维护换算关系，其他单位拒收', '法兰片“块”按 1:1 换算'])
    const sec = dim.locator('[data-table="sec"]')
    await expect(sec.locator('tbody tr td:first-child')).toHaveText(['H 型钢', '工字钢', '槽钢', '角钢'])
    await expect(sec.locator('tbody tr').first().locator('.el-tag')).toHaveText(['3% 以内', '3%–5%', '5%–8%', '8% 以上'])
    await expect(sec.locator('tbody tr').nth(1)).toContainText('例：20a 理重 27.929 kg/m，四段为 27.09 以上、26.53–27.09、25.69–26.53、25.69 以下 kg/m')

    /* 分段字典：默认是第一个品名；换品名看它的分段 */
    await tab(dim, '分段字典').click()
    const band = dim.locator('[data-table="band"]')
    await expect(band.locator('tbody tr')).toHaveCount(1)
    await expect(band.locator('tbody tr .el-tag')).toHaveText(['Φ12–14', 'Φ16–25', 'Φ28–40'])
    await expect(dim.locator('#pane-band')).toContainText('当前版本 V1（2026-11-01 生效）')
    await pick(page, dim.locator('[data-role="band-product"]'), '工字钢')
    await expect(band.locator('tbody tr td:first-child b')).toHaveText(['规格段', '公斤段'])
    await expect(band.locator('tbody tr').nth(1).locator('.el-tag')).toHaveText(['理重 97% 以上', '理重 95%–97%', '理重 92%–95%', '理重 92% 以下'])

    /* 板材、管材不分段：没有分段点可以维护，给出去另外两个页签的入口 */
    await pick(page, dim.locator('[data-role="band-product"]'), '热轧卷板')
    const flat = dim.locator('[data-role="band-flat"]')
    await expect(flat).toContainText('热轧卷板不分段。厂家看到的是单一厚度 × 实际宽度')
    await expect(band).toHaveCount(0)
    await flat.getByRole('button', { name: '到“规格归一”维护标准规格和合并组' }).click()
    await expect(tab(dim, '规格归一')).toHaveClass(/is-active/)
  })

  test('主数据编辑器三步：统计维度模板少归属一个大类，影响评估、填原因、提交复核；改名这样的修改现在提交不了；放弃时先问一句', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    await rowOf(block(page, 'dim'), '板材').getByRole('button', { name: '编辑' }).click()
    const dlg = dialog(page, '编辑统计维度模板 · 板材')
    await expect(dlg.locator('.el-step__title')).toHaveText(['编辑', '影响评估', '填写原因和生效日期，提交'])
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['模板名称', '维度定义', '披露层级路径', '归属的大类'])
    await expect(dlg.locator('[data-table="tpl-dims"] tbody tr td:nth-child(5)')).toHaveText(['thickness', 'width'])
    await expect(dlg.locator('[data-role="waiting"]')).toContainText('模板的名称、维度定义、披露层级路径的修改还没有接口')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('还没有修改')
    await expect(dlg.getByRole('button', { name: '保存草稿' })).toBeDisabled()
    await expect(dlg.getByRole('button', { name: '下一步：影响评估' })).toBeDisabled()

    const name = dlg.locator('input[data-role="tpl-name"]')
    await name.fill('')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('模板名称和维度名称不能为空')
    await name.fill('板带')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('')
    /* 校验过了，但改名接口表达不了：写明是哪一项，不让存、不让往下走 */
    await expect(dlg.locator('[data-role="gap"]')).toHaveText('模板的名称和维度定义的修改还没有接口，这一项现在提交不了')
    await expect(dlg.getByRole('button', { name: '保存草稿' })).toBeDisabled()

    await dlg.getByRole('button', { name: '放弃', exact: true }).click()
    const box = page.locator('.el-message-box')
    await expect(box.locator('.el-message-box__title')).toHaveText('放弃本次修改？')
    await box.getByRole('button', { name: '再想想' }).click()
    await expect(dlg).toBeVisible()
    await dlg.getByRole('button', { name: '放弃', exact: true }).click()
    await box.getByRole('button', { name: '放弃', exact: true }).click()
    await expect(dlg).toBeHidden()
    /* 页面上的模板名没有变 */
    await expect(block(page, 'dim').locator('[data-table="tpl"] tbody tr td:first-child')).toHaveText(['建材', '板材', '管材', '型材', '其他品类'])

    /* 归属的大类少一个：这是能提交的修改，走完三步 */
    await rowOf(block(page, 'dim'), '板材').getByRole('button', { name: '编辑' }).click()
    await dlg.locator('[data-role="tpl-categories"] .el-tag', { hasText: '冷轧及涂镀' }).locator('.el-tag__close').click()
    await expect(dlg.locator('[data-role="block"]')).toHaveText('')
    await dlg.getByRole('button', { name: '下一步：影响评估' }).click()
    await expect(dlg.locator('[data-role="diff"] li')).toHaveText(['归属的大类移出：冷轧及涂镀（改归“其他品类”模板）'])
    await expect(dlg.locator('[data-table="impact"] thead th')).toHaveText(['评估项', '变更前', '变更后', '说明'])
    await expect(dlg.locator('[data-table="impact"] tbody tr')).toHaveCount(3)
    await dlg.getByRole('button', { name: '下一步', exact: true }).click()
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['变更内容', '变更原因', '生效日期', '历史数据', '复核'])
    await expect(dlg.locator('[data-role="block"]')).toHaveText('请填写变更原因')
    await expect(dlg.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await dlg.locator('textarea').fill('冷轧及涂镀按其他模板统计')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(box.locator('.el-message-box__title')).toHaveText('提交复核？')
    await box.getByRole('button', { name: '提交复核' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已提交复核（MDC-1124-005），须由另一人复核；复核前可以撤回')
    await expect(dlg).toBeHidden()
    /* 提交以后主数据不变，多了一张自己的待复核：自己不能复核，可以撤回 */
    const mine = block(page, 'pend').locator('.pend-item').first()
    await expect(mine.locator('.el-tag')).toHaveText('待复核')
    await expect(mine.locator('.bd b')).toHaveText('统计维度模板 · 板材')
    await expect(mine.getByRole('button', { name: '复核', exact: true })).toBeDisabled()
    await expect(rowOf(block(page, 'dim'), '板材').locator('td').nth(3)).toHaveText('热轧板卷、中厚板、冷轧及涂镀')
  })

  test('主数据编辑器：分段点（数值段）新增、改坏、排序，右边的各段和校验跟着变；按规格归组的是每段一组规格', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const dim = block(page, 'dim')
    await tab(dim, '分段字典').click()
    await pick(page, dim.locator('[data-role="band-product"]'), '碳结钢')
    await dim.locator('[data-table="band"]').getByRole('button', { name: '编辑分段点' }).click()
    const dlg = dialog(page, '编辑分段字典 · 碳结钢 · 规格段')
    const segs = dlg.locator('[data-role="band-result"] .seg-line')
    const check = dlg.locator('[data-role="block"]')
    await expect(dlg.locator('[data-table="cuts"] tbody tr td:first-child')).toHaveText(['首段', '1', '2'])
    await expect(dlg.locator('[data-table="cuts"] tbody tr').first().locator('td').nth(1)).toHaveText('不设起点（开口）')
    await expect(dlg.locator('[data-table="cuts"] .el-input-number input').nth(0)).toHaveValue('55')
    await expect(dlg.locator('[data-table="cuts"] .el-input-number input').nth(1)).toHaveValue('130')
    await expect(segs).toHaveText(['1Φ16–50小于 55', '2Φ55–120大于等于 55，小于 130', '3Φ130 以上大于等于 130'])
    await expect(check).toHaveText('还没有修改')

    await dlg.locator('[data-role="add-cut"]').click()
    await expect(segs).toHaveText(['1Φ16–50小于 55', '2Φ55–120大于等于 55，小于 130', '3Φ130 至 Φ140 之前大于等于 130，小于 140有变化', '4Φ140 以上大于等于 140有变化'])
    await expect(dlg.locator('[data-role="nest"]')).toHaveText('变更类型：只在既有边界内拆分（新旧分段互相嵌套），可以申请重算历史数据')
    await expect(check).toHaveText('')

    /* 改成比前面小：那一行标红，写明哪一条没过；排序以后就好了 */
    const last = dlg.locator('[data-table="cuts"] tbody tr').last().locator('.el-input-number input')
    await last.fill('80')
    await last.blur()
    await expect(dlg.locator('[data-table="cuts"] tbody tr.bad')).toHaveCount(1)
    await expect(check).toHaveText('校验未通过：分段点从小到大排列，没有重复')
    await dlg.getByRole('button', { name: '按数值排序' }).click()
    await expect(check).toHaveText('')
    await expect(segs).toHaveText(['1Φ16–50小于 55', '2Φ55 至 Φ80 之前大于等于 55，小于 80有变化', '3Φ80 至 Φ130 之前大于等于 80，小于 130有变化', '4Φ130 以上大于等于 130'])
    /* 校验过了就能往下走（T-M1-14 接上了变更流程） */
    await expect(dlg.getByRole('button', { name: '下一步：影响评估' })).toBeEnabled()
    await dlg.getByRole('button', { name: '恢复为当前版本' }).click()
    await expect(check).toHaveText('还没有修改')
    await dlg.getByRole('button', { name: '放弃', exact: true }).click()
    await expect(dlg).toBeHidden()

    /* 主数据维护里“规格段方案”的入口打开的是同一个编辑器；螺纹钢是按规格归组的 */
    const maintain = block(page, 'maintain')
    await tab(maintain, '规格属性模板与规格段方案').click()
    await maintain.locator('[data-role="scheme"]').getByRole('button', { name: '编辑分段点' }).click()
    const group = dialog(page, '编辑分段字典 · 螺纹钢 · 规格段')
    await expect(group.locator('[data-table="groups"] tbody tr')).toHaveCount(3)
    await expect(group.locator('[data-role="band-result"] .seg-line')).toHaveText(['1Φ12–142 个规格', '2Φ16–255 个规格', '3Φ28–404 个规格'])
    await group.locator('[data-role="add-group"]').click()
    await expect(group.locator('[data-role="block"]')).toHaveText('校验未通过：各段都有名称，且不重复')
  })

  test('大类变更和品类受理范围：品名调到另一个大类先出权限影响评估、勾了确认才能提交；另外三种现在提交不了；受理范围对着品类树校验', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const card = block(page, 'catchg')
    await expect(card.locator('[data-table="catchg"] tbody tr').nth(4).locator('td')).toHaveText(['管材', '吨', '6', '—', '—', '—', '—', '—'])

    await card.getByRole('button', { name: '品名调到另一个大类' }).click()
    const dlg = dialog(page, '大类变更 · 品名调到另一个大类')
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['品名', '调到大类', '生效日期', '提前通知', '变更原因'])
    await expect(dlg.locator('.empty-block')).toHaveText('先在左边填好变更内容')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('请填好变更内容')
    await dlg.locator('.el-cascader').click()
    const panel = page.locator('.el-cascader__dropdown:visible')
    await panel.locator('.el-cascader-menu').first().locator('.el-cascader-node', { hasText: '管材' }).click()
    await panel.locator('.el-cascader-menu').nth(1).locator('.el-cascader-node', { hasText: /^方矩管$/ }).click()
    await pick(page, dlg.locator('[data-role="cc-to"]'), '型钢')
    /* 填好以后页面让后端评估：受影响的对象、厂家的资格大类怎么变、小结 */
    await expect(dlg.locator('[data-table="perm-objects"] thead th')).toHaveText(['受影响的对象', '数量', '怎么变'])
    await expect(dlg.locator('[data-table="perm-objects"] tbody tr')).toHaveText(['有这些大类资格的厂家0 家没有厂家受影响'])
    await expect(dlg.locator('[data-role="perm-summary"]')).toHaveText('没有厂家的资格范围会变')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('请填写变更原因')
    await dlg.locator('textarea').fill('方矩管按型材管理')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('请核对权限影响评估并勾选确认')
    await expect(dlg.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await dlg.locator('[data-role="ack"]').click()
    await expect(dlg.locator('[data-role="block"]')).toHaveText('')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    const box = page.locator('.el-message-box')
    await expect(box.locator('.el-message-box__message')).toContainText('方矩管：管材 → 型钢')
    await box.getByRole('button', { name: '提交复核' }).click()
    await expect(page.locator('.el-message').last()).toContainText('大类变更已提交复核（MDC-1124-005），权限影响评估随复核单保存')
    await expect(dlg).toBeHidden()
    /* 管材、型钢两行的“待生效的变更”一列写上这张待复核的单子 */
    await expect(card.locator('[data-table="catchg"] tbody tr').nth(4).locator('td').last()).toContainText('待复核：方矩管：管材 → 型钢')

    /* 拆分、合并、新增大类：表单在，说明为什么现在提交不了 */
    await card.getByRole('button', { name: '新增大类' }).click()
    const add = dialog(page, '大类变更 · 新增大类')
    await expect(add.locator('.el-radio')).toHaveText(['钢材 · 按吨位', '非钢材 · 按数量'])
    await expect(add.locator('.empty-block')).toHaveText('先在左边填好变更内容')
    await add.getByPlaceholder('如：建筑五金').fill('废钢')
    await expect(add.locator('[data-role="waiting"]')).toContainText('拆分、合并、新增大类现在提交不了')
    await add.locator('textarea').fill('废钢纳入受理')
    await expect(add.locator('[data-role="block"]')).toHaveText('这种大类变更现在提交不了，见右边的说明')
    await expect(add.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await add.getByRole('button', { name: '取消' }).click()

    const scope = block(page, 'scope')
    await expect(scope.locator('.scope-col').first().locator('li')).toHaveCount(10)
    await expect(scope.locator('.scope-col').last().locator('li')).toHaveText(['品类树里没有不受理的大类'])
    await scope.getByRole('button', { name: '维护范围' }).click()
    const sd = dialog(page, '维护品类受理范围')
    await expect(sd.locator('textarea[data-role="scope-yes"]')).toHaveValue('建筑钢材\n热轧板卷\n中厚板\n冷轧及涂镀\n管材\n型钢\n优特钢\n不锈钢\n配套辅材')
    await expect(sd.locator('[data-role="block"]')).toHaveText('还没有修改')
    /* 只能在品类树里已有的大类之间调整 */
    await sd.locator('textarea[data-role="scope-no"]').fill('废钢')
    await expect(sd.locator('[data-role="block"]')).toHaveText('品类树里没有“废钢”这个大类；新增大类请用“大类变更”')
    await sd.locator('textarea[data-role="scope-yes"]').fill('建筑钢材\n热轧板卷\n中厚板\n冷轧及涂镀\n管材\n型钢\n优特钢\n不锈钢')
    await sd.locator('textarea[data-role="scope-no"]').fill('配套辅材')
    await expect(sd.locator('[data-role="block"]')).toHaveText('请填写调整原因')
    await expect(sd.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await sd.locator('textarea').last().fill('辅材暂不受理')
    await expect(sd.locator('[data-role="block"]')).toHaveText('')
    await expect(sd.getByRole('button', { name: '提交复核' })).toBeEnabled()
  })

  test('主数据维护：点品名看它的牌号、规格段方案、兼容性规则、计量单位；材质别名的提交这一批没接；新增品名提交复核', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const maintain = block(page, 'maintain')
    const material = maintain.locator('[data-table="material"]')
    await expect(tableRows(material).locator('td:first-child')).toHaveText(['HRB400E', 'HRB500E'])

    await treeNode(page, '管材').click()
    await treeNode(page, '无缝管').click()
    await expect(maintain.locator('.card-title small')).toHaveText('当前：管材 › 无缝管（管材当前深度 L4）')
    await expect(tableRows(material).locator('td:first-child')).toHaveText(['Q355B', '20#', '45#'])

    /* 搜索品名 */
    await maintain.getByPlaceholder('搜索品名').fill('工字')
    await expect(page.locator('.md-tree .node:visible > span:first-child')).toHaveText(['型钢', '工字钢'])
    await treeNode(page, '工字钢').click()
    await maintain.getByPlaceholder('搜索品名').fill('')

    await tab(maintain, '规格属性模板与规格段方案').click()
    await expect(maintain.locator('[data-table="attrs"] .el-table__empty-block')).toContainText('规格属性模板（属性、单位、取值范围、文本解析）还没有接口')
    await expect(maintain.getByRole('button', { name: '编辑属性模板' })).toBeDisabled()
    await expect(maintain.locator('[data-role="scheme"] .el-tag')).toHaveText(['10#–25#', '28#–63#'])

    await tab(maintain, '兼容性规则').click()
    await expect(maintain.locator('[data-table="compat"] .el-table__header th')).toHaveText(['品名', '材质', '规格取值范围', '判定', '不符合时的处理'])
    await expect(tableRows(maintain.locator('[data-table="compat"]')).first().locator('td').first()).toHaveText('工字钢')

    await tab(maintain, '计量单位与理论重量换算').click()
    await expect(tableRows(maintain.locator('[data-table="unit-formula"]')).locator('td:first-child')).toHaveText(['H 型钢', '工字钢', '槽钢', '角钢'])
    await expect(maintain.locator('#pane-unit')).toContainText('工字钢的理论重量表：')

    await tab(maintain, '分品类质量规则集').click()
    await expect(maintain.locator('[data-table="rules"] .el-table__empty-block')).toContainText('分品类质量规则集还没有接口')

    /* 材质别名的提交这一批没有接上：只提示，表里不变 */
    await tab(maintain, '材质（牌号）与别名库').click()
    const first = tableRows(material).first()
    const before = await first.locator('.alias-tags .el-tag').count()
    await first.getByRole('button', { name: '别名' }).click()
    const box = page.locator('.el-message-box')
    await box.locator('input').fill('Q235乙')
    await box.getByRole('button', { name: '添加' }).click()
    await expect(page.locator('.el-message').last()).toContainText('材质别名的增加和去掉这一批没有接上提交')
    await expect(first.locator('.alias-tags .el-tag')).toHaveCount(before)

    await maintain.getByRole('button', { name: '新增品名' }).click()
    const dlg = dialog(page, '新增标准品名')
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['所属大类', '标准品名', '别名', '参照品名', '计量单位', '生效日期', '新增原因'])
    /* 默认是选中品名所在的大类 */
    await expect(dlg).toContainText('统计维度模板：型材')
    await dlg.getByPlaceholder('如 耐候卷板').fill('槽钢')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('已有同名的标准品名')
    await dlg.getByPlaceholder('如 耐候卷板').fill('轻型工字钢')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('请选择参照品名')
    await pick(page, dlg.locator('[data-role="np-ref"]'), '工字钢')
    await dlg.locator('textarea').fill('待映射里出现的企业多')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    const confirm = page.locator('.el-message-box')
    await expect(confirm.locator('.el-message-box__title')).toHaveText('提交复核？')
    await confirm.getByRole('button', { name: '提交复核' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已提交复核（MDC-1124-005），须由另一人复核后生效')
    await expect(dlg).toBeHidden()
    /* 复核、生效以前品类树不变；“草稿与待复核的变更”里多一张 */
    await expect(treeNode(page, '轻型工字钢')).toHaveCount(0)
    await expect(block(page, 'pend').locator('.pend-item').first()).toContainText('轻型工字钢')
  })

  test('生产厂家与品牌：按大类筛选；编辑已有品牌、新增品牌的重名校验', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const brand = block(page, 'brand')
    await expect(tableRows(brand).first().locator('td')).toHaveText(['东岳钢铁', '东岳', '东岳钢铁DY东岳牌', '建筑钢材热轧板卷中厚板', '东岳钢铁集团有限公司', 'MB-2026.11', '编辑'])

    await rowOf(brand, '东岳钢铁').getByRole('button', { name: '编辑' }).click()
    const edit = dialog(page, '编辑生产厂家与品牌 · 东岳钢铁 · 东岳')
    await expect(edit.locator('.el-form-item__label')).toHaveText(['所属的生产厂家', '品牌名称', '简称、别名', '适用的大类', '关联的购买主体', '归属依据'])
    await expect(edit.locator('input[data-role="brand-name"]')).toBeDisabled()
    await expect(edit).toContainText('可以关联的购买主体（已取得厂家资格的）现在没有可供选择的接口')
    await edit.locator('input[data-role="brand-alias"]').fill('东岳特钢')
    await edit.locator('input[data-role="brand-alias"]').press('Enter')
    await expect(edit.locator('.alias-tags .el-tag')).toHaveText(['东岳钢铁', 'DY', '东岳牌', '东岳特钢'])
    await expect(edit.locator('[data-role="block"]')).toHaveText('')
    /* 加别名是能提交的修改 */
    await expect(edit.getByRole('button', { name: '保存草稿' })).toBeEnabled()
    await expect(edit.getByRole('button', { name: '下一步：影响评估' })).toBeEnabled()
    await edit.getByRole('button', { name: '放弃', exact: true }).click()
    await page.locator('.el-message-box').getByRole('button', { name: '放弃', exact: true }).click()
    await expect(edit).toBeHidden()
    /* 没有保存：表里还是原来的三个别名 */
    await expect(tableRows(brand).first().locator('td').nth(2)).toHaveText('东岳钢铁DY东岳牌')

    await pick(page, brand.locator('[data-role="brand-category"]'), '配套辅材（非钢材）')
    await expect(tableRows(brand).locator('td:nth-child(2)')).toHaveText(['华固', 'HG-LOCK', '鲁中', '无品牌标准值'])
    await brand.getByRole('button', { name: '新增品牌' }).click()
    const add = dialog(page, '编辑生产厂家与品牌 · 新增品牌')
    await expect(add.locator('[data-role="block"]')).toHaveText('生产厂家和品牌名称不能为空')
    await add.locator('input[data-role="brand-mill"]').fill('鲁中新材')
    await add.locator('input[data-role="brand-name"]').fill('鲁中')
    await expect(add.locator('[data-role="block"]')).toHaveText('“配套辅材”大类里已有同名品牌（鲁中管件集团），同一大类内品牌不能重名')
    await add.locator('input[data-role="brand-name"]').fill('鲁中新材')
    await expect(add.locator('[data-role="block"]')).toHaveText('')
    /* “鲁中新材”这个生产厂家还没有登记：在没有登记的厂家名下新增品牌接口表达不了，写明并拦住 */
    await expect(add.locator('[data-role="gap"]')).toHaveText('这个生产厂家还没有登记，在没有登记的厂家名下新增品牌还没有接口，这一项现在提交不了')
    await expect(add.getByRole('button', { name: '下一步：影响评估' })).toBeDisabled()
  })

  test('发布字典版本：点“发布并下发”只提示在等接口，弹窗不关；变更日志按时间从新到旧', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    await page.getByRole('button', { name: '发布字典版本' }).click()
    const dlg = dialog(page, '发布字典版本')
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['版本号', '下发时间', '版本说明', '通知'])
    await dlg.locator('.el-form-item input[type="text"]').first().fill('DICT-2026.12')
    await dlg.locator('textarea').fill('新增品名')
    await dlg.getByRole('button', { name: '发布并下发' }).click()
    await expect(page.locator('.el-message').last()).toContainText('字典版本号、发布和导出字典现在没有接口')
    await expect(dlg).toBeVisible()
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(page.locator('.stp-page-head .actions span.small')).toHaveText('已发布 —')

    const times = await tableRows(block(page, 'logs')).locator('td:first-child').allTextContents()
    expect(times).toHaveLength(9)
    expect([...times].sort().reverse()).toEqual(times)
    await expect(tableRows(block(page, 'logs')).first().locator('td').nth(5)).toHaveText('—')
  })
})

test.describe('全品类主数据工作台 · 变更流程、取值表、规格归一、披露粒度（T-M1-14）', () => {
  const pendItem = (page: Page, no: string): Locator => block(page, 'pend').locator('.pend-item', { hasText: no })

  test('草稿与待复核的变更：自己的草稿能继续编辑和放弃；别人提交的能驳回（意见必填）和复核通过', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const pend = block(page, 'pend')
    await expect(pend.locator('.card-title')).toContainText('保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效')
    const draft = pendItem(page, 'MDC-1124-004')
    const pending = pendItem(page, 'MDC-1124-003')
    await expect(draft.locator('.bd b')).toHaveText('焊管 · 公称口径与外径对照表')
    await expect(draft.locator('.bd')).toContainText('公称口径与外径对照表新增外径写法 76.1（归 DN65）')
    await expect(draft.locator('.bd')).toContainText('起草人 林若彤')
    await expect(draft.getByRole('button')).toHaveText(['继续编辑', '放弃'])
    await expect(pending.locator('.bd')).toContainText('新增方矩管标准规格“90*90”（适用：方矩管、热镀锌方矩管）')
    await expect(pending.locator('.bd')).toContainText('提交人 赵启明')
    await expect(pending.locator('.bd')).toContainText('生效日期 2026-12-01')
    await expect(pending.getByRole('button')).toHaveText(['复核通过', '驳回'])

    /* 继续编辑：打开编辑器，写着这张草稿的内容；关掉不动它 */
    await draft.getByRole('button', { name: '继续编辑' }).click()
    const editor = page.locator('.el-dialog[data-dialog="editor"], [data-dialog="editor"] .el-dialog, .el-dialog').filter({ hasText: 'MDC-1124-004' })
    await expect(editor).toContainText('公称口径与外径对照表新增外径写法 76.1（归 DN65）')
    await expect(editor.getByRole('button', { name: '下一步：影响评估' })).toBeEnabled()
    await editor.locator('.el-dialog__headerbtn').click()
    await expect(editor).toBeHidden()
    await expect(draft.locator('.el-tag')).toHaveText('草稿')

    /* 驳回：意见必填 */
    const box = page.locator('.el-message-box')
    await pending.getByRole('button', { name: '驳回' }).click()
    await expect(box.locator('.el-message-box__title')).toHaveText('驳回 MDC-1124-003？')
    await box.getByRole('button', { name: '驳回', exact: true }).click()
    await expect(box.locator('.el-message-box__errormsg')).toHaveText('请填写驳回意见')
    await box.getByRole('button', { name: '再想想' }).click()
    await expect(pending.locator('.el-tag')).toHaveText('待复核')

    /* 复核通过：问一句，通过以后是待生效，没有按钮了；主数据要到生效日期才变 */
    await pending.getByRole('button', { name: '复核通过' }).click()
    await expect(box.locator('.el-message-box__title')).toHaveText('复核通过 MDC-1124-003？')
    await box.getByRole('button', { name: '复核通过' }).click()
    await expect(page.locator('.el-message').last()).toContainText('复核通过，将在 2026-12-01 生效并通过字典接口下发')
    await expect(pending.locator('.el-tag')).toHaveText('待生效')
    await expect(pending.getByRole('button')).toHaveCount(0)
    await expect(pending.locator('.bd')).toContainText('复核人 林若彤')

    /* 放弃草稿：问一句，放弃以后不在列表里 */
    await draft.getByRole('button', { name: '放弃' }).click()
    await expect(box.locator('.el-message-box__title')).toHaveText('放弃这份草稿？')
    await box.getByRole('button', { name: '放弃草稿' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已放弃草稿（MDC-1124-004）')
    await expect(draft).toHaveCount(0)
  })

  test('标准取值表：一个品名一个维度一行；编辑取值表加一个取值走到影响评估；候选取值忽略要填原因、提交复核', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const dim = block(page, 'dim')
    await tab(dim, '标准取值表').click()
    const val = dim.locator('[data-table="val"]')
    await expect(val.locator('thead th')).toHaveText(['品名', '维度', '取值', '版本', '对上游', '操作'])
    const first = val.locator('tbody tr').first()
    await expect(first.locator('td').nth(0)).toHaveText('热轧卷板')
    await expect(first.locator('td').nth(2).locator('.el-tag')).toHaveText(['2.0', '2.5', '2.75', '3.0', '3.5', '3.75', '4.5', '4.75', '5.5', '5.75', '7.5', '7.75', '9.5', '9.75', '11.5'])
    await expect(first.locator('td').nth(3)).toHaveText('—共 15 个取值')
    await expect(first.locator('td').nth(4)).toHaveText('不分段，按实际取值展示')
    const cands = dim.locator('[data-table="cands"]')
    await expect(cands.locator('thead th')).toHaveText(['品名', '维度', '数值（mm）', '上传过它的企业', '占该维度量的比例', '建议', '操作'])
    await expect(cands.locator('tbody tr td')).toHaveText(['热轧卷板', '厚度', '6.5', '—', '—', '—', '纳入取值表登记为等价写法忽略'])

    /* 焊管的壁厚：加 2.3，走到影响评估 */
    await val.locator('tbody tr').nth(14).getByRole('button', { name: '编辑取值表' }).click()
    const dlg = dialog(page, '编辑标准取值表 · 焊管 · 壁厚')
    await expect(dlg.locator('[data-table="val-rows"] thead th')).toHaveText(['数值', '所在的段', '等价写法（逗号分隔）', '上传企业数', '启用', '操作'])
    await expect(dlg.locator('[data-table="val-rows"] tbody tr td:first-child')).toHaveText(['2.0', '2.5', '2.75', '3.0', '3.25', '3.5', '3.75', '4.0', '4.5'])
    await expect(dlg.locator('[data-role="block"]')).toHaveText('还没有修改')
    await dlg.locator('[data-role="val-add"] input').fill('2.3')
    await dlg.locator('[data-role="val-add-btn"]').click()
    await expect(dlg.locator('[data-table="val-rows"] tbody tr td:first-child')).toHaveText(['2.0', '2.3新增', '2.5', '2.75', '3.0', '3.25', '3.5', '3.75', '4.0', '4.5'])
    await expect(dlg.locator('[data-role="block"]')).toHaveText('')
    await dlg.getByRole('button', { name: '下一步：影响评估' }).click()
    await expect(dlg.locator('[data-role="diff"] li')).toHaveText(['焊管 · 壁厚 新增取值：2.3'])
    /* 评估时草稿已经存到后端：关掉以后在“草稿与待复核的变更”里 */
    await dlg.locator('.el-dialog__headerbtn').click()
    const box = page.locator('.el-message-box')
    await expect(dlg).toBeHidden()
    await expect(pendItem(page, 'MDC-1124-005').locator('.bd b')).toHaveText('标准取值表 · 焊管 · 壁厚')

    /* 候选取值“忽略”：原因必填，提交的是一张要另一人复核的变更 */
    await cands.getByRole('button', { name: '忽略' }).click()
    await expect(box.locator('.el-message-box__title')).toHaveText('忽略候选取值 · 热轧卷板 厚度 6.5')
    await box.getByRole('button', { name: '提交复核' }).click()
    await expect(box.locator('.el-message-box__errormsg')).not.toHaveText('')
    await box.locator('textarea, input').first().fill('只有一家企业的笔误')
    await box.getByRole('button', { name: '提交复核' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已提交复核（MDC-1124-006），须由另一人复核后生效')
    const ignore = pendItem(page, 'MDC-1124-006')
    await expect(ignore.locator('.el-tag')).toHaveText('待复核')
    await expect(ignore.locator('.bd')).toContainText('忽略候选取值 6.5')
    /* 没有生效：候选取值还在清单里 */
    await expect(cands.locator('tbody tr')).toHaveCount(1)
  })

  test('品名披露粒度：不分段的品名各维度到实际取值，组合粒度取自分品类披露粒度；只读，没有可提交的配置', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const dim = block(page, 'dim')
    await tab(dim, '品名披露粒度').click()
    const open = dim.locator('[data-table="open"]')
    await expect(open.locator('thead th')).toHaveText(['品名', '模板', '各维度最细披露到', '披露层级路径', '可组合的最细粒度', '操作'])
    await expect(open.locator('tbody tr')).toHaveCount(13)
    await expect(open.locator('tbody tr').first().locator('td')).toHaveText(['热轧卷板热轧板卷', '板材', '厚度：实际取值不分段，按标准取值表宽度：实际取值不分段，按标准取值表', '厚度 × 宽度 → 厚度（不分宽度） → 品名', '地区到地级市、时间到旬设了宽度条件时', '不分段'])
    await expect(open.locator('tbody tr').nth(7).locator('td')).toHaveText(['焊管管材', '管材', '规格：实际取值不分段，按标准规格（见“规格归一”）壁厚：实际取值不分段，按标准取值表', '规格 × 壁厚 → 规格（不分壁厚） → 品名', '地区到省、时间到旬设了壁厚条件时', '不分段'])
    await expect(open.getByRole('button')).toHaveCount(0)
  })

  test('规格归一：试一试；方矩管标准规格和合并组；公称口径对照；归一回补批次只看不改，没有提前回补和强制回补', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const dim = block(page, 'dim')
    await tab(dim, '规格归一').click()
    const norm = dim.locator('[data-block="norm"]')
    const result = norm.locator('[data-role="try-result"]')
    await expect(result.locator('.norm-big')).toHaveText(['50*100', '2.75'])
    await expect(result.locator('.el-tag')).toHaveText('自动归一')
    await expect(result.locator('.norm-steps li')).toHaveText(['按“边长*边长*壁厚”拆开：边长 100 和 50，壁厚 2.75', '边长按“小边*大边”归一：100*50 与 50*100 是同一个规格', '壁厚 2.75 在标准取值表内'])
    await pick(page, norm.locator('[data-role="try-product"]'), '焊管')
    await expect(norm.locator('[data-role="try"] button')).toHaveText(['DN50*3.5', '60.3*3.5', '2寸*3.5'])
    await norm.locator('[data-role="try-text"] input, input[data-role="try-text"]').fill('20*2.5')
    await expect(result.locator('.el-tag')).toHaveText('没有自动归一')
    await expect(result).toContainText('待归一队列')

    const sq = norm.locator('[data-table="sq"]')
    await expect(sq.locator('thead th')).toHaveText(['厂家端显示为', '包含的规格（含两种边长写法）', '类型', '在哪些品名里有', '操作'])
    await expect(sq.locator('tbody tr')).toHaveCount(10)
    await expect(sq.locator('tbody tr').first().locator('td')).toHaveText(['20*40/30*30', '20*40（= 40*20）30*30', '合并组', '方矩管、镀锌带方矩管、热镀锌方矩管', '编辑成员解散'])
    await expect(norm.locator('[data-table="dn"] thead th').last()).toHaveText('操作')

    /* 新建合并组：选两个规格、填原因，提交复核；清单要到生效才变 */
    await sq.locator('tbody tr', { hasText: '25*50' }).getByRole('button', { name: '与其他规格合并' }).click()
    const group = dialog(page, '新建规格合并组')
    await expect(group.locator('.el-form-item__label')).toHaveText(['组内规格', '厂家端显示', '适用品名', '生效日期', '调整原因'])
    await expect(group.locator('[data-role="block"]')).toHaveText('至少选两个规格')
    await group.locator('[data-role="sg-members"]').click()
    await expect(options(page).filter({ hasText: '20*40（已在“20*40/30*30”组）' })).toHaveClass(/is-disabled/)
    await options(page).filter({ hasText: /^80\*80$/ }).click()
    await page.keyboard.press('Escape')
    await expect(group).toContainText('25*50/80*80')
    await expect(group.locator('[data-role="block"]')).toHaveText('请填写调整原因')
    await group.locator('textarea').fill('用同一种带钢生产')
    await group.getByRole('button', { name: '提交复核' }).click()
    const box = page.locator('.el-message-box')
    await expect(box.locator('.el-message-box__message')).toContainText('新建规格合并组“25*50/80*80”')
    await box.getByRole('button', { name: '提交复核' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已提交复核（MDC-1124-005），须由另一人复核后生效')
    await expect(group).toBeHidden()
    await expect(sq.locator('tbody tr', { hasText: '25*50' }).locator('td').nth(2)).toHaveText('单独规格')
    await expect(pendItem(page, 'MDC-1124-005').locator('.bd')).toContainText('新建规格合并组“25*50/80*80”')

    /* 归一回补批次 */
    const backfill = norm.locator('[data-block="backfill"]')
    await expect(backfill.locator('.bf-stat')).toHaveText([
      '下一个回补生效日2026-12-01调度任务在当日的聚合窗口内统一执行',
      '回补生效周期每旬 1 次生效日取每旬首日（1 日、11 日、21 日），是整周期的首日，一个整周期不会前一半按旧规则、后一半按新规则',
      '最小回补批量5 家等于格子阈值 k（5），不得小于 k；按格子数企业，并要满足优势度门槛',
    ])
    await expect(backfill.locator('[data-role="bf-items-title"]')).toHaveText('本批待回补项（回补生效日 2026-12-01，共 4 项）')
    await expect(backfill.locator('[data-table="bf-items"] thead th')).toHaveText(['品名', '规格写法或清单变更', '去向的规格', '涉及企业', '涉及行数', '处理人 / 复核人', '状态'])
    await expect(backfill.locator('[data-table="bf-items"] tbody tr').first().locator('td')).toHaveText(['焊管', '公称口径与外径对照表新增外径写法 60.3（归 DN50）复核通过 2026-11-23 10:26', 'DN50', '14 家', '2,380', '林若彤 / 赵启明', '待回补生效日判定'])
    await expect(backfill.locator('[data-table="bf-runs"] thead th')).toHaveText(['品名', '规格写法或清单变更', '去向', '回补了哪些周期和地区', '没有达到条件的'])
    /* MD-42：没有提前回补、单项强制回补的入口 */
    await expect(backfill.getByRole('button')).toHaveCount(0)
    await expect(backfill).toContainText('这里没有手工提前回补')
    await expect(backfill.locator('[data-role="bf-params"]')).toHaveText('回补生效周期和最小回补批量是防反推参数，在防反推参数里调整，须双人复核并在生效前公告；这里不能修改。')
  })

  test('披露粒度没有查看权限（后端回 1102）：总览那一列和弹窗写“没有权限查看”，不弹出错提示，提交点不了', async ({ page, shell }) => {
    /* mock 不分运营后台里的角色：用出错模拟让披露粒度接口回 1102，这是主数据管理员在真实后端上得到的结果（OQ-202） */
    await openPage(page, shell, 'OP_MASTER', { fault: { code: 1102, operationId: 'listDisclosureGranularity' } })
    const overview = block(page, 'overview')
    await expect(tableRows(overview)).toHaveCount(9)
    await expect(overview.locator('[data-role="grain-forbidden"]')).toHaveText(Array.from({ length: 9 }, () => '没有权限查看'))
    await expect(page.locator('.el-message')).toHaveCount(0)
    /* 别的列照常 */
    await expect(rowOf(overview, '建筑钢材').locator('td').nth(5)).toHaveText('98.4%')
    await rowOf(overview, '冷轧及涂镀').getByRole('button', { name: '披露粒度' }).click()
    const grain = dialog(page, '配置披露粒度 · 冷轧及涂镀')
    await expect(grain.locator('[data-role="grain-forbidden"]')).toHaveText('没有权限查看：披露粒度要有“防反推参数”的查看权限（运营、安全审计员、超级管理员），现在登录的角色没有。')
    await expect(grain.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await grain.getByRole('button', { name: '取消' }).click()
    /* 品名披露粒度页签里取自披露粒度的那一列同样写明 */
    await tab(block(page, 'dim'), '品名披露粒度').click()
    await expect(block(page, 'dim').locator('[data-table="open"] tbody tr').first().locator('td').nth(4)).toHaveText('没有权限查看')
  })

  test('披露粒度放宽（变细）：必须指定生效时间并提前公告，弹窗写明按哪一天生效', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    const overview = block(page, 'overview')
    await expect(rowOf(overview, '优特钢').locator('td').nth(4)).toHaveText('省 / 旬 / 材质')
    await rowOf(overview, '优特钢').getByRole('button', { name: '披露粒度' }).click()
    const grain = dialog(page, '配置披露粒度 · 优特钢')
    await expect(grain.locator('.el-radio-button.is-active')).toHaveText(['省', '旬', '材质'])
    await grain.locator('.el-radio-button', { hasText: /^地级市$/ }).click()
    /* mock 的最少公告天数是 7：按今天往后第 10 天 0 时生效提交，留 3 天给复核 */
    await expect(grain.locator('[data-role="grain-effect"]')).toHaveText(`有一项变细，属于放宽，至少提前 7 天公告：这次按 ${dateAfter(10)} 0 时生效提交，复核要在 ${dateAfter(3)} 0 时以前完成。`)
    await grain.locator('textarea').fill('优特钢各地级市的企业数已够')
    await expect(grain.locator('[data-role="block"]')).toHaveCount(0)
    await grain.getByRole('button', { name: '提交复核' }).click()
    await expect(page.locator('.el-message').last()).toContainText('披露粒度变更已提交复核（DSG-')
    /* 复核在参数中心做，不进本页的“草稿与待复核的变更” */
    await expect(rowOf(overview, '优特钢').locator('td').nth(4)).toHaveText('省 / 旬 / 材质变更待复核')
    await expect(block(page, 'pend').locator('.pend-item')).toHaveCount(2)
  })
})

test.describe('全品类主数据工作台 · 别的角色和几种状态', () => {
  test('运营专员只读：内容都看得到，没有改数据的按钮，也没有“操作”一列', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['导出字典'])
    await expect(tableRows(block(page, 'overview'))).toHaveCount(9)
    await expect(block(page, 'overview').locator('.el-table__header th').last()).toHaveText('上线门槛')
    await expect(block(page, 'dim').locator('[data-table="tpl"] thead th').last()).toHaveText('版本')
    await expect(block(page, 'brand').locator('.el-table__header th').last()).toHaveText('版本')
    await expect(block(page, 'catchg').locator('.card-title button')).toHaveCount(0)
    for (const name of ['发布字典版本', '披露粒度', '提升深度', '拆分归口', '编辑', '维护范围', '新增品名', '新增品牌', '别名', '品名调到另一个大类']) {
      await expect(page.getByRole('button', { name, exact: true }), `不应该有“${name}”按钮`).toHaveCount(0)
    }
    await expect(block(page, 'maintain').locator('[data-table="material"] .el-tag__close')).toHaveCount(0)

    const dim = block(page, 'dim')
    await tab(dim, '品名归属与计量单位').click()
    /* 型材第二维度：是文字，不是下拉框 */
    await expect(dim.locator('[data-table="sec"] .el-select')).toHaveCount(0)
    await expect(dim.locator('[data-table="sec"] tbody tr').first().locator('td').nth(1)).toHaveText('负差段')
    await tab(dim, '分段字典').click()
    await expect(dim.locator('[data-table="band"] thead th').last()).toHaveText('对上游的开放状态')
    /* T-M1-14 的几块同样只读：变更单看得到、没有按钮；取值表、候选取值、规格归一没有操作列 */
    await expect(block(page, 'pend').locator('.pend-item')).toHaveCount(2)
    await expect(block(page, 'pend').getByRole('button')).toHaveCount(0)
    await tab(dim, '标准取值表').click()
    await expect(dim.locator('[data-table="val"] thead th').last()).toHaveText('对上游')
    await expect(dim.locator('[data-table="cands"] thead th').last()).toHaveText('建议')
    await tab(dim, '规格归一').click()
    await expect(dim.locator('[data-table="sq"] thead th').last()).toHaveText('在哪些品名里有')
    await expect(dim.locator('[data-block="norm"]').getByRole('button', { name: '新增标准规格' })).toHaveCount(0)
    /* 运营对披露粒度是只读：看得到现值 */
    await expect(rowOf(block(page, 'overview'), '建筑钢材').locator('td').nth(4)).toHaveText('地级市 / 日 / 规格段')
  })

  test('超级管理员可以操作，“格子达标与上卷率监控”能跳过去；主数据管理员进不去那个页面，按钮点不了', async ({ page, shell, context }) => {
    await openPage(page, shell, 'OP_SUPER')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['导出字典', '发布字典版本'])
    await expect(block(page, 'overview').locator('.el-table__header th').last()).toHaveText('操作')
    await block(page, 'dim').getByRole('button', { name: '格子达标与上卷率监控' }).click()
    await expectPath(page, pagePath('admin', 'grain-monitor'))

    const other = await context.newPage()
    await other.addInitScript(() => {
      window.localStorage.setItem('stp-dev-session', JSON.stringify({ loggedIn: true, portal: 'admin', role: { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: 'OP_MASTER' }, qualStatus: 'ok', hasSteelQual: true, priceGateOpen: false }))
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
    })
    await other.goto(PATH)
    await expect(other.locator('.stp-content [data-block="dim"]').getByRole('button', { name: '格子达标与上卷率监控' })).toBeDisabled()
    await other.close()
  })

  test('没有这个页面权限的角色直接输地址是无权限页', async ({ page, shell }) => {
    await shell.signInAs({ portal: 'admin', role: 'OP_QUALITY' })
    await page.goto(PATH)
    await expectPath(page, '/403')
    await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
  })

  test('加载中：数据回来以前各块显示加载中，不显示“还没有”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER', { delay: 1500 })
    await expect(block(page, 'overview').locator('.el-loading-mask')).toBeVisible()
    await expect(block(page, 'brand').locator('.el-loading-mask')).toBeVisible()
    await expect(block(page, 'logs').locator('.el-loading-mask')).toBeVisible()
    await expect(block(page, 'overview')).not.toContainText('还没有大类')
    await expect(block(page, 'logs')).not.toContainText('还没有变更记录')
    await expect(stat(page, '待映射积压').locator('.value')).toHaveText('—项')
    await expect(tableRows(block(page, 'overview'))).toHaveCount(9)
    await expect(block(page, 'overview').locator('.el-loading-mask')).toHaveCount(0)
    await expect(tableRows(block(page, 'logs'))).toHaveCount(9)
    await expect(stat(page, '待映射积压').locator('.value')).toHaveText('1,246项')
  })

  test('出错：统一提示出错，每一块各自写“加载失败”并给“重试”；指标卡不写 0', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    for (const name of ['overview', 'brand', 'logs']) {
      await expect(block(page, name).locator('.el-table__empty-block').first()).toContainText('加载失败')
      await expect(block(page, name).getByRole('button', { name: '重试' }).first()).toBeVisible()
    }
    await expect(block(page, 'dim').locator('[data-table="tpl"] tbody')).toContainText('加载失败')
    await expect(block(page, 'catchg').locator('[data-table="catchg"] tbody')).toContainText('加载失败')
    await expect(page.locator('.md-tree')).toContainText('加载失败')
    await expect(block(page, 'stats').locator('.stat .value')).toHaveText(['—%', '—项', '—/ — 个', '—个', '—%'])
    await expect(stat(page, '字典规模').locator('.foot')).toHaveText('牌号 —别名 —规格段方案 — 套')
  })
})
