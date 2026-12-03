/* PG-D04 上传条件规则（下游经销端）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据是原型页面上的那些；改过的数据放在浏览器内存里，每个用例打开页面时都是原型的样子。
 * 这里按 docs/prd/07-page-specs.md PG-D04 的“主要操作”逐个走一遍：添加条件、试算、保存（三种生效时间）、
 * 撤销待生效的版本、回滚、套用模板；再看数据管理员、只读的接口对接员、没有权限的只读查看员，以及加载中、出错。
 * mock 里销售规则的试算是“算得出来”的样子，库存规则是后端现在真实的样子（算不了）：算不了时页面不许出现数。
 * 浏览器的时间固定在 mock 的“今天”（2026-11-24），这样“次日 00:00”在页面上和 mock 里是同一天。
 * 对着真实接口的用例在 live/upload-rules.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('downstream', 'upload-rules')
/** mock 的“今天”，见 frontend/src/mock/data.ts 的 TODAY */
const NOW = '2026-11-24T10:00:00+08:00'

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: { signInAs(id: { portal: 'downstream'; role: RoleCode }): Promise<void> }, role: RoleCode, mock: MockSettings = {}): Promise<void> {
  await shell.signInAs({ portal: 'downstream', role })
  await page.addInitScript(
    ([settings]) => {
      if (window.sessionStorage.getItem('e2e-rules-seeded')) return
      window.sessionStorage.setItem('e2e-rules-seeded', '1')
      /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
      if (settings) window.localStorage.setItem('stp-mock', settings)
    },
    [mock.fault || mock.delay ? JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 }) : ''] as const,
  )
  await page.clock.setFixedTime(new Date(NOW))
  await page.goto(PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('上传条件规则')
}

const block = (page: Page, name: string): Locator => page.locator(`[data-block="${name}"]`)
const role = (page: Page, name: string): Locator => page.locator(`[data-role="${name}"]`)
const conditions = (page: Page): Locator => block(page, 'rules').locator('[data-role="condition"]')
const historyRows = (page: Page): Locator => block(page, 'history').locator('.el-table__body tr.el-table__row')
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const headButton = (page: Page, name: string): Locator => page.locator('.stp-page-head .actions').getByRole('button', { name, exact: true })
const messageBox = (page: Page): Locator => page.locator('.el-message-box')
const typeTab = (page: Page, name: string): Locator => block(page, 'overview').locator('.el-radio-button', { hasText: name })

/** 点开下拉，在弹出的选项里点一项；多选的下拉点完以后收起来 */
async function choose(page: Page, select: Locator, label: string): Promise<void> {
  await select.click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: new RegExp(`^${label}$`) }).click()
  await page.keyboard.press('Escape')
}

/** 添加一个“排除 大类 为 热轧板卷”的条件 */
async function excludeCoil(page: Page): Promise<void> {
  await headButton(page, '添加条件').click()
  const dlg = dialog(page, '添加条件')
  await dlg.locator('.el-radio-button', { hasText: '排除（黑名单）' }).click()
  await choose(page, dlg.locator('[data-role="values"]'), '热轧板卷')
  await expect(dlg.locator('[data-role="preview"]')).toHaveText('排除：大类 为 热轧板卷')
  await dlg.getByRole('button', { name: '添加到规则' }).click()
  await expect(dlg).toBeHidden()
}

test.describe('上传条件规则 · 企业管理员', () => {
  test('页面的区块齐全：来源系统和当前生效版本、上传条件、规则模式、双层执行、规则模板、版本历史', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')

    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['规则模板', '添加条件', '试算并保存'])
    await expect(headButton(page, '试算并保存')).toBeDisabled()
    await expect(block(page, 'overview').locator('[data-source]')).toHaveCount(2)
    await expect(role(page, 'version')).toContainText('当前生效版本')
    await expect(role(page, 'version')).toContainText('v6')
    await expect(role(page, 'version')).toContainText('生效时间 2026-11-10 00:00 · 修改人 陈海峰')
    await expect(conditions(page)).toHaveCount(5)
    await expect(conditions(page).nth(0)).toContainText('只上传：')
    await expect(conditions(page).nth(0).locator('.chip')).toHaveText(['大类', '配套辅材', '建筑钢材', '热轧板卷'])
    await expect(conditions(page).nth(4).locator('.chip')).toHaveText(['单笔吨位', '500 吨'])
    await expect(conditions(page).locator('.exec-tag')).toHaveText(Array(5).fill('ERP 端与平台双重执行'))
    await expect(block(page, 'modes').locator('dt')).toHaveText(['白名单', '黑名单', '优先级', '未设条件'])
    await expect(block(page, 'layers').locator('.flow .node b')).toHaveText(['ERP 源头过滤', '平台入口二次过滤'])
    /* 昨日被规则过滤的条数现在没有接口：写“—”，不编数 */
    await expect(role(page, 'filtered')).toHaveText('—')
    await expect(block(page, 'templates').locator('[data-template] h4')).toHaveText(['全量上传', '仅建材', '仅指定品牌', '仅指定仓库'])
    await expect(block(page, 'history').locator('.el-table__header th')).toHaveText(['版本', '修改人', '修改时间', '生效时间', '变更摘要', '状态', '操作'])
    await expect(historyRows(page)).toHaveCount(6)
    await expect(historyRows(page).nth(0).locator('td')).toHaveText(['v6', /陈海峰/, '2026-11-09 16:42', '2026-11-10 00:00', '新增排除“单笔吨位 大于 500 吨”', '生效中', '—'])
    await expect(historyRows(page).nth(1).locator('td').last()).toHaveText('回滚到此版本')
  })

  test('页签和来源系统：库存规则有自己的版本号和条件；日汇总模式的来源系统下，单笔吨位只在 ERP 端执行', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')

    await block(page, 'overview').locator('[data-source="SRC-WX"]').click()
    await expect(block(page, 'overview').locator('[data-source="SRC-WX"]')).toHaveClass(/\bon\b/)
    await expect(conditions(page).locator('.exec-tag')).toHaveText([...Array(4).fill('ERP 端与平台双重执行'), '仅 ERP 端执行'])
    await expect(role(page, 'exec-tip')).toContainText('日汇总模式下的执行位置')

    await typeTab(page, '库存数据规则').click()
    await expect(role(page, 'version')).toContainText('v4')
    await expect(role(page, 'version')).toContainText('生效时间 2026-06-23 00:00 · 修改人 刘雯')
    await expect(conditions(page)).toHaveCount(3)
    await expect(conditions(page).locator('.exec-tag')).toHaveText(Array(3).fill('ERP 端与平台双重执行'))
    await expect(historyRows(page).locator('td:first-child')).toHaveText(['v4', 'v3', 'v2', 'v1'])
    /* 库存规则没有只属于销售单据的条件 */
    await headButton(page, '添加条件').click()
    const dlg = dialog(page, '添加条件')
    await dlg.locator('[data-role="dim"]').click()
    const options = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
    await expect(options).toHaveCount(14)
    await expect(options.filter({ hasText: /流向地|客户类型|单笔/ })).toHaveCount(0)
  })

  test('添加条件 → 试算 → 次日 00:00 生效：生成待生效的版本，生效前不能再改；撤销以后内容回到草稿，再放弃修改', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await excludeCoil(page)

    await expect(page.locator('.el-message').first()).toContainText('条件已添加到规则草稿，保存前需试算')
    await expect(conditions(page)).toHaveCount(6)
    await expect(block(page, 'rules').locator('.natural-rule.added')).toContainText('新增，未保存')
    await expect(role(page, 'dirty-tip')).toContainText('有未保存的修改：销售规则新增 1 个条件。')

    await headButton(page, '试算并保存').click()
    const dlg = dialog(page, '试算预览与保存')
    await expect(dlg.locator('[data-role="changes"]')).toContainText('＋ 新增条件：排除 大类 为 热轧板卷')
    await expect(dlg.locator('[data-role="impact-stats"] .big-num')).toHaveText(['355条', '2,191吨', '18.6%'])
    await expect(dlg.locator('[data-role="steel-table"] tbody tr')).toHaveCount(6)
    await expect(dlg.locator('[data-role="steel-table"] tr.total td')).toHaveText(['钢材合计', '1,903', '11,752', '355', '2,191'])
    await expect(dlg.locator('[data-role="non-steel-table"] tbody tr td')).toHaveText(['配套辅材', '钢筋连接套筒', '个', '32', '10,500', '0', '0'])
    await expect(dlg.locator('[data-role="no-data"]')).toContainText('没有可报送的销售数据 0 天；没有可报送的库存快照 0 天；两者都没有的有 0 天')
    await expect(dlg.locator('[data-role="no-data"]')).toContainText('每天都有可报送的数据，本次修改不影响报送达标。')
    await dlg.getByRole('button', { name: '下一步：选择生效时间' }).click()
    await expect(dlg.locator('.el-radio.is-checked')).toHaveText('次日 00:00 生效（2026-11-25 00:00，推荐）')
    await expect(dlg.locator('[data-role="cover-tip"]')).toContainText('本次变更将使上传量减少约 18.6%')
    await dlg.getByRole('button', { name: '确认并生成新版本' }).click()
    await expect(dlg.locator('.el-result__title')).toHaveText('已生成新版本 v7')
    await expect(dlg.locator('.el-result__subtitle')).toHaveText('新版本将于 2026-11-25 00:00 生效，在此之前仍按 v6 执行')
    await dlg.getByRole('button', { name: '完成' }).click()

    await expect(role(page, 'pending')).toContainText('待生效，将于 2026-11-25 00:00 生效')
    await expect(role(page, 'locked-tip')).toContainText('要再修改销售规则，先在版本历史里撤销它。')
    await expect(headButton(page, '添加条件')).toBeDisabled()
    await expect(headButton(page, '试算并保存')).toBeDisabled()
    await expect(role(page, 'cover-alert')).toContainText('本次规则变更使上传覆盖范围明显变化')
    await expect(historyRows(page)).toHaveCount(7)
    await expect(historyRows(page).nth(0).locator('td')).toHaveText(['v7', /陈海峰/, /.+/, '2026-11-25 00:00', '新增排除“大类 为 热轧板卷”', '待生效', '撤销'])

    await historyRows(page).nth(0).getByRole('button', { name: '撤销' }).click()
    await expect(messageBox(page)).toContainText('撤销后 v7 不会生效，继续按 v6 执行。')
    await messageBox(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(role(page, 'pending')).toHaveCount(0)
    await expect(role(page, 'locked-tip')).toHaveCount(0)
    await expect(historyRows(page)).toHaveCount(6)
    await expect(role(page, 'dirty-tip')).toContainText('销售规则新增 1 个条件')

    await block(page, 'rules').getByRole('button', { name: '放弃修改' }).click()
    await expect(conditions(page)).toHaveCount(5)
    await expect(role(page, 'dirty-tip')).toHaveCount(0)
    await expect(headButton(page, '试算并保存')).toBeDisabled()
  })

  test('库存规则的试算现在算不了：写明原因，一个数都不显示；照样能保存，立即生效并带变更说明', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await typeTab(page, '库存数据规则').click()
    await expect(conditions(page)).toHaveCount(3)
    await excludeCoil(page)

    await headButton(page, '试算并保存').click()
    const dlg = dialog(page, '试算预览与保存')
    await expect(dlg.locator('[data-role="impact-unavailable"]')).toContainText('现在算不了')
    await expect(dlg.locator('[data-role="impact-unavailable"]')).toContainText('这不是“0 条”')
    await expect(dlg.locator('[data-role="no-data-unavailable"]')).toContainText('现在算不了')
    await expect(dlg.locator('[data-role="impact-stats"], [data-role="steel-table"], [data-role="non-steel-table"], [data-role="no-data"], .big-num, table')).toHaveCount(0)

    await dlg.getByRole('button', { name: '下一步：选择生效时间' }).click()
    await expect(dlg.locator('[data-role="cover-tip"]')).toHaveCount(0)
    await dlg.locator('.el-radio', { hasText: '立即生效' }).click()
    await dlg.locator('textarea').fill('热轧板卷改由分公司上传')
    await dlg.getByRole('button', { name: '确认并生成新版本' }).click()
    await expect(dlg.locator('.el-result__title')).toHaveText('已生成新版本 v5')
    await expect(dlg.locator('.el-result__subtitle')).toHaveText('新版本已立即生效')
    await dlg.getByRole('button', { name: '完成' }).click()

    await expect(role(page, 'version')).toContainText('v5')
    await expect(role(page, 'pending')).toHaveCount(0)
    await expect(role(page, 'cover-alert')).toHaveCount(0)
    await expect(historyRows(page).nth(0).locator('td')).toHaveText(['v5', /陈海峰/, /.+/, /.+/, '新增排除“大类 为 热轧板卷”（说明：热轧板卷改由分公司上传）', '生效中', '—'])
    await expect(historyRows(page).nth(1).locator('td').nth(5)).toHaveText('已失效')
    /* 销售规则没有动 */
    await typeTab(page, '销售数据规则').click()
    await expect(role(page, 'version')).toContainText('v6')
  })

  test('回滚：按那个版本的内容生成草稿，试算并保存以后才生成新版本', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await historyRows(page).nth(2).getByRole('button', { name: '回滚到此版本' }).click()

    await expect(messageBox(page).locator('.el-message-box__title')).toHaveText('回滚到 v4')
    await expect(messageBox(page)).toContainText('草稿试算并保存以后才生成新版本、才会生效。')
    await messageBox(page).getByRole('button', { name: '确认回滚' }).click()
    await expect(page.locator('.el-message').first()).toContainText('已按 v4 的内容生成草稿，请试算后保存')
    await expect(conditions(page)).toHaveCount(3)
    await expect(role(page, 'dirty-tip')).toContainText('销售规则移除 2 个条件')
    await expect(role(page, 'version')).toContainText('v6')
    await expect(historyRows(page)).toHaveCount(6)

    await headButton(page, '试算并保存').click()
    const dlg = dialog(page, '试算预览与保存')
    await expect(dlg.locator('[data-role="removed-tip"]')).toContainText('移除条件会放宽上传范围')
    await dlg.getByRole('button', { name: '下一步：选择生效时间' }).click()
    await dlg.locator('.el-radio', { hasText: '立即生效' }).click()
    await dlg.getByRole('button', { name: '确认并生成新版本' }).click()
    await expect(dlg.locator('.el-result__title')).toHaveText('已生成新版本 v7')
    await dlg.getByRole('button', { name: '完成' }).click()
    await expect(role(page, 'version')).toContainText('v7')
    await expect(historyRows(page).nth(0).locator('td').nth(4)).toHaveText('回滚到 v4：移除排除“品牌 为 北辰”；移除排除“单笔吨位 大于 500 吨”')
  })

  test('规则模板：套用前先确认；全量上传清空条件；仅指定仓库要自己填仓库编码', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    /* 标题区的“规则模板”把模板那一块带到眼前 */
    await headButton(page, '规则模板').click()
    await expect(block(page, 'templates')).toBeInViewport()

    await block(page, 'templates').locator('[data-template="all"]').getByRole('button', { name: '套用模板' }).click()
    await expect(messageBox(page)).toContainText('套用模板“全量上传”将替换当前销售规则草稿中的全部条件。套用后不会立即生效，仍需试算并保存。')
    await messageBox(page).getByRole('button', { name: '套用', exact: true }).click()
    await expect(role(page, 'rules-empty')).toContainText('未设置任何条件：销售数据全量上传。')
    await expect(role(page, 'dirty-tip')).toContainText('销售规则移除 5 个条件')

    await block(page, 'templates').locator('[data-template="wh"]').getByRole('button', { name: '套用模板' }).click()
    await messageBox(page).getByRole('button', { name: '套用', exact: true }).click()
    const dlg = dialog(page, '套用模板：仅指定仓库')
    await expect(dlg.locator('[data-role="free-entry"]')).toContainText('填 ERP 上传时用的仓库编码')
    await dlg.locator('[data-role="values"]').click()
    await page.keyboard.type('WH01')
    await expect(page.locator('.el-select-dropdown:visible .el-select-dropdown__item', { hasText: 'WH01' })).toBeVisible()
    await page.keyboard.press('Enter')
    await expect(dlg.locator('[data-role="values"] .el-tag')).toHaveText(['WH01'])
    /* 点一下窗口的标题把下拉收起来 */
    await dlg.locator('.el-dialog__title').click()
    await expect(dlg.locator('[data-role="preview"]')).toHaveText('只上传：仓库 属于 WH01')
    await dlg.getByRole('button', { name: '套用', exact: true }).click()
    await expect(dlg).toBeHidden()
    await expect(conditions(page)).toHaveCount(1)
    await expect(conditions(page).nth(0).locator('.chip')).toHaveText(['仓库', 'WH01'])
  })

  test('同一种条件类型下同一个维度只能有一条：再选到它是替换；条件下面的链接去上传设置', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await headButton(page, '添加条件').click()
    const dlg = dialog(page, '添加条件')
    await expect(dlg.locator('[data-role="replace-tip"]')).toContainText('规则里已经有一条“只上传 大类 属于 配套辅材、建筑钢材、热轧板卷”')
    await dlg.locator('[data-role="values"] .el-tag', { hasText: '热轧板卷' }).locator('.el-tag__close').click()
    await expect(dlg.locator('[data-role="preview"]')).toHaveText('只上传：大类 属于 配套辅材、建筑钢材')
    await dlg.getByRole('button', { name: '替换原条件' }).click()
    await expect(dlg).toBeHidden()
    await expect(conditions(page)).toHaveCount(5)
    await expect(conditions(page).nth(0).locator('.chip')).toHaveText(['大类', '配套辅材', '建筑钢材'])
    await expect(role(page, 'dirty-tip')).toContainText('销售规则新增 1 个条件、移除 1 个条件')

    await block(page, 'rules').getByRole('link', { name: '上传设置 · 价格与金额上传' }).click()
    await expectPath(page, pagePath('downstream', 'upload-settings'))
  })
})

test.describe('上传条件规则 · 别的角色和状态', () => {
  test('数据管理员和企业管理员一样能改', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_DATA')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['规则模板', '添加条件', '试算并保存'])
    await excludeCoil(page)
    await expect(conditions(page)).toHaveCount(6)
    await expect(headButton(page, '试算并保存')).toBeEnabled()
  })

  test('接口对接员只能看：没有添加、试算、删除、模板、回滚的入口，说明由谁来改', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')

    await expect(conditions(page)).toHaveCount(5)
    await expect(page.locator('.stp-page-head .actions button')).toHaveCount(0)
    await expect(role(page, 'readonly-tip')).toBeVisible()
    await expect(role(page, 'remove')).toHaveCount(0)
    await expect(block(page, 'templates')).toHaveCount(0)
    await expect(historyRows(page)).toHaveCount(6)
    await expect(block(page, 'history').locator('button')).toHaveCount(0)
    await expect(historyRows(page).nth(1).locator('td').last()).toHaveText('—')
  })

  test('只读查看员没有这个页面的权限：直接输地址是无权限页', async ({ page, shell }) => {
    await shell.signInAs({ portal: 'downstream', role: 'DN_READONLY' })
    await page.goto(PATH)
    await expectPath(page, '/403')
    await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
  })

  test('加载中：数据回来以前条件和版本历史显示加载中，不显示“未设置任何条件”', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN', { delay: 1500 })
    await expect(block(page, 'rules').locator('.el-loading-mask')).toBeVisible()
    await expect(block(page, 'history').locator('.el-loading-mask')).toBeVisible()
    await expect(role(page, 'rules-empty')).toHaveCount(0)
    await expect(role(page, 'history-empty')).toHaveCount(0)
    await expect(conditions(page)).toHaveCount(5)
    await expect(historyRows(page)).toHaveCount(6)
    await expect(block(page, 'rules').locator('.el-loading-mask')).toHaveCount(0)
  })

  test('出错：统一提示出错，条件和版本历史各自说明没有取到并给“重新加载”，改规则的入口点不了', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    await expect(role(page, 'rules-failed')).toContainText('销售规则没有取到。')
    await expect(role(page, 'history-failed')).toContainText('版本历史没有取到。')
    await expect(block(page, 'rules').getByRole('button', { name: '重新加载' })).toBeVisible()
    await expect(headButton(page, '添加条件')).toBeDisabled()
    await expect(block(page, 'modes').locator('dt')).toHaveCount(4)
  })
})
