/* PG-O07 全品类主数据工作台（运营后台）里 T-M1-13 做的部分：标题区、指标卡、全品类总览、统计维度模板、品名归属与计量单位、
 * 分段字典、大类变更、品类受理范围、主数据维护、生产厂家与品牌、变更日志和编辑弹窗。
 * 页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），mock 的示例数据是原型页面上的那些。
 * 主数据的编辑接口（保存草稿、影响评估、提交复核）还没有：弹窗、表单、校验都在，提交那一步点不了并写明在等谁，
 * 所以这里看的是“填到哪一步提示什么”和提交的按钮点不了（不发写请求是组件测试在看：frontend/tests/views/master-category.test.ts）。
 * 标准取值表、品名披露粒度、规格归一、草稿与待复核的变更、待映射队列归 T-M1-14，页面上各是一段说明。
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

/** 在下拉框里选一项（按选项的文字） */
async function pick(page: Page, select: Locator, label: string): Promise<void> {
  await select.click()
  await options(page).filter({ hasText: new RegExp(`^${label.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`) }).click()
}

test.describe('全品类主数据工作台 · 主数据管理员', () => {
  test('页面的区块齐全：标题区、指标卡、全品类总览、统计维度、大类变更、受理范围、主数据维护、品牌、变更日志；留给 T-M1-14 的各是一段说明', async ({ page, shell }) => {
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
    await expect(rowOf(overview, '建筑钢材').locator('td')).toHaveText(['建筑钢材', 'L1L2L3L4L5到规格段', '建材吨规格', 'L5', '—', '98.4%', '38 项', '0.4%', '—', '披露粒度提升深度拆分归口'])
    await expect(rowOf(overview, '配套辅材').locator('td').nth(2)).toHaveText('其他品类数量规格')

    const dim = block(page, 'dim')
    await expect(dim.locator('.el-tabs__item')).toHaveText(['统计维度模板', '品名归属与计量单位', '分段字典', '标准取值表V0.8', '品名披露粒度V0.8', '规格归一新'])
    await expect(dim.locator('[data-table="tpl"] tbody tr td:first-child')).toHaveText(['建材', '板材', '管材', '型材', '其他品类'])
    for (const [label, role, who] of [['标准取值表', 'waiting-val', '标准取值表与候选取值清单由 T-M1-14 做'], ['品名披露粒度', 'waiting-open', '品名披露粒度由 T-M1-14 做'], ['规格归一', 'waiting-norm', '规格归一和归一回补批次由 T-M1-14 做']] as const) {
      await tab(dim, label).click()
      await expect(dim.locator(`[data-role="${role}"]`)).toContainText(who)
    }

    await expect(block(page, 'catchg').locator('.card-title button')).toHaveText(['品名调到另一个大类', '拆分大类', '合并大类', '新增大类'])
    await expect(block(page, 'catchg').locator('[data-table="catchg"] tbody tr')).toHaveCount(9)
    await expect(block(page, 'scope').locator('.scope-col').first().locator('li').first()).toHaveText('建筑钢材：螺纹钢、盘螺、高线')
    await expect(block(page, 'pend').locator('[data-role="waiting-pend"]')).toContainText('草稿与待复核的变更由 T-M1-14 做')

    const maintain = block(page, 'maintain')
    await expect(maintain.locator('.card-title small')).toHaveText('当前：建筑钢材 › 螺纹钢（建筑钢材当前深度 L4）')
    await expect(maintain.locator('.el-tabs__item')).toHaveText(['材质（牌号）与别名库', '规格属性模板与规格段方案', '兼容性规则', '计量单位与理论重量换算', '分品类质量规则集'])
    await expect(maintain.locator('[data-table="material"] .el-table__header th')).toHaveText(['标准牌号', '钢种（归并）', '别名（用于自动匹配）', '国标', '美标', '日标', '欧标'])

    const brand = block(page, 'brand')
    await expect(brand.locator('.el-table__header th')).toHaveText(['所属的生产厂家', '品牌', '简称、别名（用于自动匹配）', '适用的大类', '关联的购买主体', '版本', '操作'])
    await expect(tableRows(brand)).toHaveCount(9)
    await expect(tableRows(brand).last().locator('td').first()).toHaveText('不对应具体厂家')
    await expect(block(page, 'queue').locator('[data-role="waiting-queue"]')).toContainText('待映射队列由 T-M1-14 做')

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
    /* 现在到 L3（材质）：规格段、单规格不可选；现值没有接口，一项都没选中 */
    await expect(grain.locator('.el-radio-button.is-disabled')).toHaveText(['规格段', '单规格'])
    await expect(grain.locator('.el-radio-button.is-active')).toHaveCount(0)
    await expect(grain.locator('[data-role="waiting"]')).toContainText('披露粒度的现值和修改还没有接口')
    await expect(grain.getByRole('button', { name: '提交复核' })).toBeDisabled()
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
    await expect(split.locator('[data-table="split-cands"] .el-table__empty-block')).toContainText('归口项里出现最多的原始品名还没有接口')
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

  test('主数据编辑器：统计维度模板改名、放弃时先问一句；底部两个按钮点不了', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    await rowOf(block(page, 'dim'), '板材').getByRole('button', { name: '编辑' }).click()
    const dlg = dialog(page, '编辑统计维度模板 · 板材')
    await expect(dlg.locator('.el-step__title')).toHaveText(['编辑', '影响评估', '填写原因和生效日期，提交'])
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['模板名称', '维度定义', '披露层级路径', '归属的大类'])
    await expect(dlg.locator('[data-table="tpl-dims"] tbody tr td:nth-child(5)')).toHaveText(['thickness', 'width'])
    await expect(dlg.locator('[data-role="waiting"]')).toContainText('保存草稿、影响评估、提交复核还没有接口')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('还没有修改')
    await expect(dlg.getByRole('button', { name: '保存草稿' })).toBeDisabled()
    await expect(dlg.getByRole('button', { name: '下一步：影响评估' })).toBeDisabled()

    const name = dlg.locator('input[data-role="tpl-name"]')
    await name.fill('')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('模板名称和维度名称不能为空')
    await name.fill('板带')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('')
    /* 校验都过了也提交不了：接口还没有 */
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
    await expect(dlg.getByRole('button', { name: '下一步：影响评估' })).toBeDisabled()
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

  test('大类变更和品类受理范围：填到哪一步提示什么；提交点不了', async ({ page, shell }) => {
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
    await expect(dlg.locator('[data-role="waiting"]')).toContainText('权限影响评估还没有接口')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('请填写变更原因')
    await dlg.locator('textarea').fill('方矩管按型材管理')
    await expect(dlg.locator('[data-role="block"]')).toHaveText('')
    await expect(dlg.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(dlg).toBeHidden()

    await card.getByRole('button', { name: '新增大类' }).click()
    const add = dialog(page, '大类变更 · 新增大类')
    await expect(add.locator('.el-radio')).toHaveText(['钢材 · 按吨位', '非钢材 · 按数量'])
    await add.getByRole('button', { name: '取消' }).click()

    const scope = block(page, 'scope')
    await expect(scope.locator('.scope-col').first().locator('li')).toHaveCount(10)
    await expect(scope.locator('.scope-col').last().locator('li')).toHaveText(['品类树里没有不受理的大类'])
    await scope.getByRole('button', { name: '维护范围' }).click()
    const sd = dialog(page, '维护品类受理范围')
    await expect(sd.locator('textarea[data-role="scope-yes"]')).toHaveValue('建筑钢材\n热轧板卷\n中厚板\n冷轧及涂镀\n管材\n型钢\n优特钢\n不锈钢\n配套辅材')
    await expect(sd.locator('[data-role="block"]')).toHaveText('还没有修改')
    await sd.locator('textarea[data-role="scope-no"]').fill('废钢')
    await expect(sd.locator('[data-role="block"]')).toHaveText('请填写调整原因')
    await expect(sd.getByRole('button', { name: '提交复核' })).toBeDisabled()
  })

  test('主数据维护：点品名看它的牌号、规格段方案、兼容性规则、计量单位；别名和新增品名在等接口', async ({ page, shell }) => {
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

    /* 别名要走变更流程：现在只提示，表里不变 */
    await tab(maintain, '材质（牌号）与别名库').click()
    const first = tableRows(material).first()
    const before = await first.locator('.alias-tags .el-tag').count()
    await first.getByRole('button', { name: '别名' }).click()
    const box = page.locator('.el-message-box')
    await box.locator('input').fill('Q235乙')
    await box.getByRole('button', { name: '添加' }).click()
    await expect(page.locator('.el-message').last()).toContainText('别名的增加和去掉要走变更流程，还没有接口')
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
    await expect(dlg.getByRole('button', { name: '提交复核' })).toBeDisabled()
  })

  test('生产厂家与品牌：按大类筛选；编辑已有品牌、新增品牌的重名校验', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    const brand = block(page, 'brand')
    await expect(tableRows(brand).first().locator('td')).toHaveText(['东岳钢铁', '东岳', '东岳钢铁DY东岳牌', '建筑钢材热轧板卷中厚板', '东岳钢铁集团有限公司', 'MB-2026.11', '编辑'])

    await rowOf(brand, '东岳钢铁').getByRole('button', { name: '编辑' }).click()
    const edit = dialog(page, '编辑生产厂家与品牌 · 东岳钢铁 · 东岳')
    await expect(edit.locator('.el-form-item__label')).toHaveText(['所属的生产厂家', '品牌名称', '简称、别名', '适用的大类', '关联的购买主体', '归属依据'])
    await expect(edit.locator('input[data-role="brand-name"]')).toBeDisabled()
    await expect(edit).toContainText('可以关联的购买主体（已取得厂家资格的）还没有可供选择的接口')
    await edit.locator('input[data-role="brand-alias"]').fill('东岳特钢')
    await edit.locator('input[data-role="brand-alias"]').press('Enter')
    await expect(edit.locator('.alias-tags .el-tag')).toHaveText(['东岳钢铁', 'DY', '东岳牌', '东岳特钢'])
    await expect(edit.locator('[data-role="block"]')).toHaveText('')
    await expect(edit.getByRole('button', { name: '保存草稿' })).toBeDisabled()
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
    await expect(page.locator('.el-message').last()).toContainText('字典版本号、发布和导出字典还没有接口')
    await expect(dlg).toBeVisible()
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(page.locator('.stp-page-head .actions span.small')).toHaveText('已发布 —')

    const times = await tableRows(block(page, 'logs')).locator('td:first-child').allTextContents()
    expect(times).toHaveLength(9)
    expect([...times].sort().reverse()).toEqual(times)
    await expect(tableRows(block(page, 'logs')).first().locator('td').nth(5)).toHaveText('—')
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
