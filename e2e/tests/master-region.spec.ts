/* PG-O08 地区与仓库（运营后台）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据是原型页面上的那些；改过的数据放在浏览器内存里，每个用例打开页面时都是原型的样子。
 * 这里按 docs/prd/07-page-specs.md PG-O08 的“主要操作”逐个走一遍，再看只读、无权限、加载中、出错几种状态。
 * 对着真实接口的用例在 live/master-region.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('admin', 'master-region')

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: { signInAs(id: { portal: 'admin'; role: RoleCode }): Promise<void> }, role: RoleCode, mock: MockSettings = {}): Promise<void> {
  await shell.signInAs({ portal: 'admin', role })
  await page.addInitScript(
    ([settings]) => {
      if (window.sessionStorage.getItem('e2e-region-seeded')) return
      window.sessionStorage.setItem('e2e-region-seeded', '1')
      /* 参数中心的 mock 按“mock 的会话”判断是不是运营后台的人（门槛 k 从它那里取） */
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
      /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
      if (settings) window.localStorage.setItem('stp-mock', settings)
    },
    [mock.fault || mock.delay ? JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 }) : ''] as const,
  )
  await page.goto(PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('地区与仓库')
}

const treeNode = (page: Page, name: string): Locator => page.locator('.rg-tree .el-tree-node__content').filter({ has: page.locator(`.node > span:text-is("${name}")`) })
/** 主卡片右半边：地区详情和标准仓库库 */
const pane = (page: Page): Locator => page.locator('.rg-wrap > div').last()
const warehouseRow = (page: Page, name: string): Locator => pane(page).locator('.el-table__body tr.el-table__row').filter({ has: page.locator(`.wh-name b:text-is("${name}")`) })
const warehouseNames = (page: Page): Locator => pane(page).locator('.el-table__body tr.el-table__row .wh-name b')
const card = (page: Page, title: string): Locator => page.locator('.stp-content .card').filter({ has: page.locator('.card-title > span', { hasText: title }) })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const stat = (page: Page, label: string): Locator => page.locator('.grid.c5 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const description = (page: Page, label: string): Locator => pane(page).locator('.el-descriptions__label', { hasText: new RegExp(`^${label}$`) }).locator('xpath=following-sibling::td[1]')

/** 展开江苏省，选中苏州市（原型页面打开时的样子） */
async function selectSuzhou(page: Page): Promise<void> {
  await treeNode(page, '江苏省').click()
  await treeNode(page, '苏州市').click()
  await expect(pane(page).locator('.card-title > span').first()).toContainText('江苏省 · 苏州市')
  await expect(warehouseNames(page)).toHaveCount(4)
}

/** 所在地区的级联面板：一级一级点开，在最后一级点它前面的单选圆点 */
async function pickRegion(page: Page, dlg: Locator, path: string[]): Promise<void> {
  await dlg.locator('.el-cascader').click()
  const panel = page.locator('.el-cascader__dropdown:visible')
  for (const [i, name] of path.entries()) {
    const node = panel.locator('.el-cascader-menu').nth(i).locator('.el-cascader-node').filter({ has: page.locator(`.el-cascader-node__label:text-is("${name}")`) })
    if (i < path.length - 1) await node.locator('.el-cascader-node__label').click()
    else await node.locator('.el-radio').click()
  }
  /* 点一下弹窗的标题把面板收起来 */
  await dlg.locator('.el-dialog__title').click()
  await expect(panel).toBeHidden()
}

test.describe('地区与仓库 · 主数据管理员', () => {
  test('页面的区块齐全：指标卡、行政区划树、地区详情、标准仓库库、待确认队列、销售大区、口径说明、变更日志', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')

    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['同步行政区划', '新增标准仓库'])
    await expect(page.locator('.grid.c5 > .stat .label')).toHaveText(['行政区划（国家标准代码）', '标准仓库', '仓库别名', '仓库映射待确认', '上游自定义销售大区'])
    await expect(stat(page, '行政区划').locator('.value')).toHaveText('18省级')
    await expect(stat(page, '标准仓库').locator('.foot')).toHaveText('启用 17疑似重复 1停用 0')
    /* 接口现在给不出的数：不写 0 */
    await expect(stat(page, '仓库别名').locator('.foot')).toHaveText('仓库映射率 暂无')
    await expect(stat(page, '仓库映射待确认').locator('.value')).toHaveText('—项')

    /* 打开时选中第一个省级 */
    await expect(page.locator('.rg-tree .el-tree-node.is-current > .el-tree-node__content .node > span').first()).toHaveText('天津市')
    await expect(description(page, '行政区划代码')).toHaveText('120000')
    await expect(description(page, '层级')).toHaveText('省级')

    await selectSuzhou(page)
    await expect(description(page, '上级')).toHaveText('江苏省')
    await expect(description(page, '对上游披露')).toHaveText('可披露（最细地区粒度）')
    await expect(pane(page).locator('.el-table__header th')).toHaveText(['仓库名称', '地址', '所在市', '别名数', '使用企业数', '状态', '操作'])
    await expect(warehouseNames(page)).toHaveText(['苏州望亭库', '苏州浒关钢材库', '张家港金港物流 3 号库', '苏州望亭物流园库'])
    await expect(warehouseRow(page, '苏州望亭物流园库').locator('.el-tag')).toHaveText('疑似重复')
    /* 别名数悬停可以看到别名 */
    await warehouseRow(page, '张家港金港物流 3 号库').locator('td').nth(3).locator('span.num').hover()
    await expect(page.locator('.el-popper:visible', { hasText: '金港 3 号库、张家港保税库、港华路库' })).toBeVisible()

    /* 点开地级市才取它的区县；区县只用于仓库地址归属 */
    await treeNode(page, '相城区').click()
    await expect(description(page, '对上游披露')).toHaveText('不披露，仅用于仓库地址归属')
    await expect(warehouseNames(page)).toHaveText(['苏州望亭库', '苏州望亭物流园库'])

    /* 现在没有接口的两块：区块在，表里说明原因 */
    const queue = card(page, '仓库映射待确认队列')
    await expect(queue.locator('.el-table__header th').nth(1)).toHaveText('企业上传的仓库原文')
    await expect(queue.locator('.el-table__empty-block')).toContainText('企业的仓库映射还没有上线')
    await expect(queue.getByRole('button', { name: '批量确认（0）' })).toBeDisabled()
    const zones = card(page, '上游自定义销售大区')
    await expect(zones.locator('.card-title .el-tag')).toHaveText('只读')
    await expect(zones.locator('.el-table__empty-block')).toContainText('上游的自定义销售大区还没有上线')
    /* 主数据管理员没有防反推参数的权限，看不到 k 的数值（业务方 2026-12-03 确认，OQ-466） */
    await expect(zones.locator('.tip-box')).toContainText('大区内贡献企业数仍受 最小贡献企业数门槛与优势度约束')
    await expect(zones.locator('.tip-box')).not.toContainText('k = ')
    await expect(zones.getByRole('button')).toHaveCount(0)

    await expect(card(page, '地区口径说明').locator('.cal-list li')).toHaveCount(5)
    const logs = card(page, '变更日志')
    await expect(logs.locator('.el-table__header th')).toHaveText(['时间', '操作人', '对象', '变更内容', '影响评估'])
    await expect(logs.locator('.el-table__body tr.el-table__row')).toHaveCount(5)
    await expect(logs.locator('.el-table__body tr.el-table__row').first().locator('td')).toHaveText(['2026-11-23 15:40', '赵启明', '仓库 · 无锡惠山库', '新增别名“钱桥钢材市场”', '7 家企业的待映射数据自动回补'])

    /* 口径说明里的链接到全品类主数据工作台 */
    await card(page, '地区口径说明').getByRole('link', { name: '全品类主数据工作台' }).click()
    await expectPath(page, pagePath('admin', 'master-category'))
  })

  test('行政区划和标准仓库的查找；所选地区没有仓库时可以“查看全部”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')

    const treeSearch = page.locator('.rg-wrap > div').first().getByPlaceholder('搜索名称或代码')
    await treeSearch.fill('3205')
    await expect(page.locator('.rg-tree .node > span:first-child')).toHaveText(['江苏省', '苏州市', '虎丘区', '吴中区', '相城区', '姑苏区', '吴江区', '常熟市', '张家港市', '昆山市', '太仓市'])
    await treeSearch.fill('没有这个地方')
    await expect(page.locator('.rg-tree')).toHaveText('没有名称或代码对得上的地区')
    await treeSearch.fill('')
    await expect(treeNode(page, '天津市')).toBeVisible()

    await treeNode(page, '河北省').click()
    await treeNode(page, '石家庄市').click()
    await expect(pane(page).locator('.el-table__empty-block')).toContainText('所选地区暂无标准仓库')
    await pane(page).getByRole('button', { name: '查看全部' }).click()
    await expect(pane(page).getByLabel('只看所选地区')).not.toBeChecked()
    await expect(warehouseNames(page)).toHaveCount(17)
    await expect(pane(page).locator('.sec-title > span').first()).toHaveText('标准仓库库全部 17 个')

    const search = pane(page).getByPlaceholder('仓库名称 / 编码 / 别名')
    await search.fill('钱桥')
    await expect(warehouseNames(page)).toHaveText(['无锡惠山库'])
    await search.fill('WH-3101')
    await expect(warehouseNames(page)).toHaveText(['上海宝山库', '上海蕴川钢材库', '上海松江九亭库'])
    await search.fill('没有这个仓库')
    await expect(pane(page).locator('.el-table__empty-block')).toHaveText('没有名称、编码或别名对得上的标准仓库')
  })

  test('新增标准仓库：所在地区至少选到地级；保存以后列表、指标卡、详情、变更日志都跟着变', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    await selectSuzhou(page)

    await page.getByRole('button', { name: '新增标准仓库' }).click()
    const dlg = dialog(page, '新增标准仓库')
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['仓库名称', '所在地区', '详细地址', '别名', '状态'])
    const save = dlg.getByRole('button', { name: '保存' })
    await expect(save).toBeDisabled()

    await dlg.getByPlaceholder('如：苏州望亭库').fill('苏州吴江盛泽库')
    await expect(save).toBeDisabled()
    /* 只选到省级不行 */
    await pickRegion(page, dlg, ['江苏省'])
    await expect(dlg).toContainText('至少要选到地级（市），区县可以不选。')
    await expect(save).toBeDisabled()
    /* 区县是点开地级市的时候才取的 */
    await pickRegion(page, dlg, ['江苏省', '苏州市', '吴江区'])
    await expect(dlg.locator('.el-cascader input')).toHaveValue('江苏省 / 苏州市 / 吴江区')
    await expect(save).toBeEnabled()

    await dlg.getByPlaceholder('街道、门牌').fill('吴江区盛泽镇舜湖西路 1 号')
    const alias = dlg.getByPlaceholder('输入后回车添加')
    await alias.fill('盛泽库')
    await alias.press('Enter')
    await alias.fill('盛泽仓')
    await alias.press('Enter')
    await expect(dlg.locator('.el-tag')).toHaveText(['盛泽库', '盛泽仓'])
    await dlg.locator('.el-tag', { hasText: '盛泽仓' }).locator('.el-tag__close').click()
    await expect(dlg.locator('.el-tag')).toHaveText(['盛泽库'])

    await save.click()
    await expect(page.locator('.el-message')).toHaveText('标准仓库已新增')
    await expect(dlg).toBeHidden()
    const created = warehouseRow(page, '苏州吴江盛泽库')
    await expect(created.locator('td')).toHaveText(['苏州吴江盛泽库WH-320500-005', '吴江区盛泽镇舜湖西路 1 号', '苏州市', '1', '暂无', '启用', '编辑合并'])
    await expect(stat(page, '标准仓库').locator('.value')).toHaveText('18个')
    await expect(description(page, '标准仓库数')).toHaveText('5 个')
    await expect(card(page, '变更日志').locator('.el-table__body tr.el-table__row').first()).toContainText('新增标准仓库（WH-320500-005，江苏省 · 苏州市 · 吴江区）')

    /* 只选到地级也可以；同市已经有同名的仓库或别名时保存不了，弹窗留着 */
    await pane(page).getByRole('button', { name: '新增' }).click()
    await dlg.getByPlaceholder('如：苏州望亭库').fill('望亭库')
    await pickRegion(page, dlg, ['江苏省', '苏州市'])
    await expect(dlg.locator('.el-cascader input')).toHaveValue('江苏省 / 苏州市')
    await save.click()
    await expect(page.locator('.el-message', { hasText: '同一个地级市里已经有同名的标准仓库或别名：苏州望亭库' })).toBeVisible()
    await expect(dlg).toBeVisible()
    await dlg.getByPlaceholder('如：苏州望亭库').fill('苏州工业园区唯亭库')
    await save.click()
    await expect(dlg).toBeHidden()
    await expect(warehouseRow(page, '苏州工业园区唯亭库')).toBeVisible()
  })

  test('编辑标准仓库：所在地区不能改；改名、加别名、停用、再启用', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    await selectSuzhou(page)

    await warehouseRow(page, '苏州浒关钢材库').getByRole('button', { name: '编辑' }).click()
    const dlg = dialog(page, '编辑标准仓库 · WH-320500-002')
    await expect(dlg.locator('.el-cascader input')).toBeDisabled()
    await expect(dlg.locator('.el-cascader input')).toHaveValue('江苏省 / 苏州市 / 虎丘区')
    await expect(dlg.locator('.tip-box')).toHaveText('已有数据的仓库不可修改所在市（会改变历史地区口径）；确需调整请走“合并”或新建。')
    await expect(dlg.locator('.el-tag')).toHaveCount(5)

    await dlg.getByPlaceholder('如：苏州望亭库').fill('苏州浒墅关钢材库')
    const alias = dlg.getByPlaceholder('输入后回车添加')
    await alias.fill('兴贤路库')
    await alias.press('Enter')
    await dlg.getByText('停用', { exact: true }).click()
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(page.locator('.el-message')).toHaveText('标准仓库已更新')

    /* 改名以后旧名称留作别名：原来 5 个，加 1 个，旧名称 1 个 */
    const row = warehouseRow(page, '苏州浒墅关钢材库')
    await expect(row.locator('td').nth(3)).toHaveText('7')
    await expect(row.locator('.el-tag')).toHaveText('停用')
    await expect(stat(page, '标准仓库').locator('.foot')).toHaveText('启用 16疑似重复 1停用 1')
    await expect(card(page, '变更日志').locator('.el-table__body tr.el-table__row').first()).toContainText('名称由“苏州浒关钢材库”改为“苏州浒墅关钢材库”')

    await row.getByRole('button', { name: '编辑' }).click()
    await expect(dlg.locator('.el-tag').last()).toHaveText('苏州浒关钢材库')
    await dlg.getByText('启用', { exact: true }).click()
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(row.locator('.el-tag')).toHaveText('启用')
    await expect(card(page, '变更日志').locator('.el-table__body tr.el-table__row').first()).toContainText('重新启用')
  })

  test('合并重复仓库：只能合并到同市启用的仓库；看过影响评估再确认；合并以后被合并的不再列出', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')
    await selectSuzhou(page)

    /* 疑似重复的：默认选中它疑似重复的那一个 */
    await warehouseRow(page, '苏州望亭物流园库').getByRole('button', { name: '合并' }).click()
    const dlg = dialog(page, '合并重复仓库')
    await expect(dlg.locator('.el-form-item').first()).toContainText('苏州望亭物流园库WH-320500-004 · 相城区望亭镇迎湖路 88 号东门')
    await expect(dlg.locator('.el-select')).toContainText('苏州望亭库（WH-320500-001）')
    await expect(dlg.locator('.impact > div')).toHaveText(['受影响企业数9 家', '企业侧映射暂无', '历史数据量暂无', '别名迁移3 个'])
    await expect(dlg.locator('.tip-box')).toContainText('仅允许同一地级市内的仓库合并')
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(dlg).toBeHidden()

    /* 不是疑似重复的：自己选目标。下拉里只有同市启用的仓库，没有它自己 */
    await warehouseRow(page, '张家港金港物流 3 号库').getByRole('button', { name: '合并' }).click()
    const confirm = dlg.getByRole('button', { name: '确认合并' })
    await expect(confirm).toBeDisabled()
    await dlg.locator('.el-select').click()
    const options = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
    await expect(options).toHaveText(['苏州望亭库（WH-320500-001）', '苏州浒关钢材库（WH-320500-002）', '苏州望亭物流园库（WH-320500-004）'])
    await options.filter({ hasText: '苏州浒关钢材库' }).click()
    await expect(dlg.locator('.impact > div')).toHaveText(['受影响企业数37 家', '企业侧映射暂无', '历史数据量暂无', '别名迁移4 个'])
    await expect(dlg.locator('.plain-table tr').first()).toContainText('两个仓库同属苏州市，省、市层级聚合结果不受影响')
    await confirm.click()

    await expect(page.locator('.el-message')).toHaveText('已合并，别名已迁移')
    await expect(warehouseNames(page)).toHaveText(['苏州望亭库', '苏州浒关钢材库', '苏州望亭物流园库'])
    /* 被合并仓库的名称和别名都迁到目标的别名里：5 + 1 + 3 */
    await expect(warehouseRow(page, '苏州浒关钢材库').locator('td').nth(3)).toHaveText('9')
    await expect(stat(page, '标准仓库').locator('.value')).toHaveText('16个')
    await expect(card(page, '变更日志').locator('.el-table__body tr.el-table__row').first()).toContainText('合并“张家港金港物流 3 号库”到“苏州浒关钢材库”（同属苏州市）')
  })

  test('同步行政区划：先比对、看差异，确认以后才生效；区划变更记录里有这一批和逐条的变化', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER')

    await page.getByRole('button', { name: '同步行政区划' }).click()
    const dlg = dialog(page, '同步行政区划')
    const compare = dlg.getByRole('button', { name: '比对' })
    await expect(compare).toBeDisabled()
    await expect(dlg.locator('.el-dialog__footer')).toContainText('请填写：版本、数据来源、清单文件')

    await dlg.getByPlaceholder('如：2025').fill('2026')
    await dlg.getByPlaceholder('官方文件的名称和发布日期').fill('民政部 2026 年县级以上行政区划代码')
    /* 读不出来的文件当场说明 */
    await dlg.locator('input[type=file]').setInputFiles({ name: 'bad.csv', mimeType: 'text/csv', buffer: Buffer.from('320500,苏州市\n3205,苏州') })
    await expect(dlg).toContainText('第 2 行：行政区划代码要是 6 位数字')
    await expect(compare).toBeDisabled()
    await dlg.locator('input[type=file]').setInputFiles({ name: 'regions.csv', mimeType: 'text/csv', buffer: Buffer.from('代码,名称\n320500,苏州市\n320571,苏州工业园区\n120000,天津\n') })
    await expect(dlg).toContainText('读到 3 个代码。')
    await compare.click()

    await expect(dlg.locator('.op-desc')).toHaveText('版本 2026 和字典比对的结果。还没有生效，确认以后才写进字典。')
    await expect(dlg.locator('.sync-counts > div')).toHaveText(['新增1', '更名1', '调整上级0', '停用0', '重新启用0'])
    await expect(dlg.locator('.el-table__body tr.el-table__row')).toHaveCount(2)
    await expect(dlg.locator('.el-table__body tr.el-table__row').first().locator('td')).toHaveText(['320571', '新增', '县级', '苏州工业园区', '320500', '—', '—'])
    /* 比对不改数据 */
    await expect(stat(page, '行政区划').locator('.foot')).toHaveText('地级 45县级 41版本 2025')

    await dlg.getByRole('button', { name: '确认生效' }).click()
    await expect(page.locator('.el-message')).toHaveText('行政区划已同步到版本 2026')
    await expect(dlg).toBeHidden()
    await expect(stat(page, '行政区划').locator('.foot')).toHaveText('地级 45县级 42版本 2026')
    await expect(treeNode(page, '天津')).toBeVisible()
    await expect(card(page, '变更日志').locator('.el-table__body tr.el-table__row').first()).toContainText('同步行政区划（2026）：新增 1、更名 1')

    await page.getByRole('button', { name: '区划变更记录' }).click()
    const history = dialog(page, '区划变更记录')
    const batches = history.locator('.el-table__body tr.el-table__row')
    await expect(batches).toHaveCount(2)
    await expect(batches.first()).toContainText('用官方清单同步')
    await expect(batches.last()).toContainText('初始数据（没有对照官方文件核对过）')
    await batches.first().locator('.el-table__expand-icon').click()
    await expect(history.locator('.sync-changes .plain-table tbody tr')).toHaveText(['320571新增县级苏州工业园区320500—', '120000更名省级天津市 → 天津——'])
    await history.getByRole('button', { name: '关闭', exact: true }).click()
    await expect(history).toBeHidden()
  })
})

test.describe('地区与仓库 · 别的角色和几种状态', () => {
  test('运营专员只读：内容都看得到，没有改数据的按钮，也没有“操作”一列', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR')
    await selectSuzhou(page)
    await expect(page.locator('.stp-page-head .actions button')).toHaveCount(0)
    await expect(pane(page).locator('.el-table__header th')).toHaveText(['仓库名称', '地址', '所在市', '别名数', '使用企业数', '状态'])
    for (const name of ['同步行政区划', '新增标准仓库', '新增', '编辑', '合并', '批量确认（0）']) {
      await expect(page.getByRole('button', { name, exact: true }), `不应该有“${name}”按钮`).toHaveCount(0)
    }
    /* 区划变更记录是只读的，照样能看 */
    await page.getByRole('button', { name: '区划变更记录' }).click()
    await expect(dialog(page, '区划变更记录').locator('.el-table__body tr.el-table__row')).toHaveCount(1)
  })

  test('超级管理员可以操作；没有这个页面权限的角色直接输地址是无权限页', async ({ page, shell, context }) => {
    await openPage(page, shell, 'OP_SUPER')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['同步行政区划', '新增标准仓库'])
    await treeNode(page, '江苏省').click()
    await treeNode(page, '苏州市').click()
    await expect(warehouseRow(page, '苏州望亭库').getByRole('button')).toHaveText(['编辑', '合并'])

    const other = await context.newPage()
    await other.addInitScript(() => {
      window.localStorage.setItem('stp-dev-session', JSON.stringify({ loggedIn: true, portal: 'admin', role: { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: 'OP_QUALITY' }, qualStatus: 'ok', hasSteelQual: true, priceGateOpen: false }))
    })
    await other.goto(PATH)
    await expectPath(other, '/403')
    await expect(other.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
    await other.close()
  })

  test('加载中：数据回来以前各块显示加载中，不显示“没有数据”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER', { delay: 1500 })
    await expect(page.locator('.rg-tree .el-loading-mask')).toBeVisible()
    await expect(card(page, '变更日志').locator('.el-loading-mask')).toBeVisible()
    await expect(page.locator('.rg-tree')).not.toContainText('还没有数据')
    await expect(card(page, '变更日志')).not.toContainText('还没有变更记录')
    await expect(treeNode(page, '天津市')).toBeVisible()
    await expect(page.locator('.rg-tree .el-loading-mask')).toHaveCount(0)
    await expect(card(page, '变更日志').locator('.el-table__body tr.el-table__row')).toHaveCount(5)
  })

  test('出错：统一提示出错，每一块各自说明没有取到并给“重试”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    await expect(page.locator('.rg-tree')).toContainText('行政区划没有取到')
    await expect(page.locator('.rg-tree').getByRole('button', { name: '重试' })).toBeVisible()
    await expect(card(page, '变更日志').locator('.el-table__empty-block')).toContainText('变更日志没有取到')
    await expect(page.locator('.stp-content')).toContainText('上面有指标没有取到。')
    await expect(stat(page, '标准仓库').locator('.value')).toHaveText('—个')
  })

  test('写操作被后端拒绝（没有权限）：提示，弹窗留着，数据没有变', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_MASTER', { fault: { code: 1102, operationId: 'createWarehouse' } })
    await selectSuzhou(page)
    await page.getByRole('button', { name: '新增标准仓库' }).click()
    const dlg = dialog(page, '新增标准仓库')
    await dlg.getByPlaceholder('如：苏州望亭库').fill('不该建出来的仓库')
    await pickRegion(page, dlg, ['江苏省', '苏州市'])
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(page.locator('.el-message').first()).toContainText('没有权限')
    await expect(dlg).toBeVisible()
    /* 写操作的“没有权限”只提示，不把人带到无权限页 */
    await expectPath(page, PATH)
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(warehouseNames(page)).toHaveCount(4)
  })
})
