/* PG-O02 企业管理（运营后台，基础部分）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据是原型页面上的那些；改过的数据放在浏览器内存里，每个用例打开页面时都是原型的样子。
 * 这里按 docs/prd/07-page-specs.md PG-O02 的页签和“主要操作”逐个走一遍，再看无权限、加载中、出错几种状态。
 * 对着真实接口的用例在 live/enterprises.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test, type Shell } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('admin', 'enterprises')
const HY = '苏州恒运钢铁贸易有限公司'
/* 示例数据里归并在集团下的一家 */
const GROUPED = '上海双赢实业有限公司'

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: Shell, role: RoleCode = 'OP_OPERATOR', mock: MockSettings = {}, query = ''): Promise<void> {
  await shell.signInAs({ portal: 'admin', role })
  if (mock.fault || mock.delay) {
    await page.addInitScript(
      ([settings]) => {
        if (window.sessionStorage.getItem('e2e-ent-seeded')) return
        window.sessionStorage.setItem('e2e-ent-seeded', '1')
        /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
        window.localStorage.setItem('stp-mock', settings)
      },
      [JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 })] as const,
    )
  }
  await page.goto(PATH + query)
  await expect(page.locator('.stp-page-head h1')).toHaveText('企业管理')
}

const tab = (page: Page, name: 'dn' | 'up' | 'audit' | 'ns'): Locator => page.locator(`#tab-${name}`)
const pane = (page: Page, name: 'dn' | 'up' | 'audit' | 'ns'): Locator => page.locator(`#pane-${name}`)
const stat = (page: Page, label: string): Locator => page.locator('.grid.c5 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const rowsOf = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const enterpriseRow = (page: Page, name: string): Locator => rowsOf(pane(page, 'dn')).filter({ has: page.locator(`.ent-name b:text-is("${name}")`) })
const drawer = (page: Page): Locator => page.locator('.el-drawer')
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
/** 抽屉里一个小节的标题 */
const secTitle = (page: Page, title: string): Locator => drawer(page).locator('.sec-title').filter({ has: page.locator(`span:text-is("${title}")`) })
/** 小节标题后面紧跟的第 n 个元素 */
const afterSec = (page: Page, title: string, n = 1): Locator => secTitle(page, title).locator(`xpath=following-sibling::*[${n}]`)
const statusTag = (page: Page): Locator => drawer(page).locator('.el-drawer__body .row').first().locator('.el-tag').first()
const message = (page: Page, text: string): Locator => page.locator('.el-message', { hasText: text })

async function openDrawer(page: Page, name: string): Promise<void> {
  await enterpriseRow(page, name).locator('.ent-name a').click()
  await expect(drawer(page).locator('.el-drawer__header')).toContainText(name)
  await expect(secTitle(page, '状态管理')).toBeVisible()
}

/** 行里“更多”菜单的一项 */
async function moreItem(page: Page, name: string, item: string): Promise<Locator> {
  await enterpriseRow(page, name).getByRole('button', { name: '更多' }).click()
  return page.locator('.el-dropdown__popper:visible .el-dropdown-menu__item').filter({ hasText: item })
}

test.describe('企业管理 · 页面的区块', () => {
  test('标题区、五张指标卡、四个页签；下游企业的筛选栏、列表、表下说明', async ({ page, shell }) => {
    await openPage(page, shell)

    await expect(page.locator('.stp-page-head p')).toHaveText('上游、下游企业的板块准入审核、身份类型认定、画像与上架审核、接入管理、关联企业维护与状态管理。平台人员默认不可查看下游企业上传明细。')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['导出企业清单', '待审核（4）'])
    await expect(page.getByRole('button', { name: '导出企业清单' })).toBeDisabled()

    await expect(page.locator('.grid.c5 > .stat .label')).toHaveText(['下游入驻企业', '上架方式分布', '板块状态：暂停 / 退出', '上游购买主体', '待审核'])
    /* 现在没有接口的数：不写 0，写“—” */
    await expect(stat(page, '下游入驻企业').locator('.value')).toHaveText('—家')
    await expect(stat(page, '上游购买主体').locator('.foot')).toHaveText('付费 —涉及法人 —')
    await expect(stat(page, '待审核').locator('.value')).toHaveText('4项')
    await expect(stat(page, '待审核').locator('.foot')).toHaveText('准入 4身份 —画像 —上架 —')
    await expect(page.locator('.stat-note')).toContainText('指标卡里显示“—”的数现在没有接口')

    await expect(page.locator('.el-tabs__item')).toHaveText(['下游企业', '上游企业', '待审核 4', '无库存经营'])
    await expect(tab(page, 'dn')).toHaveClass(/is-active/)

    const dn = pane(page, 'dn')
    await expect(dn.getByPlaceholder('企业名称 / 企业编号')).toBeVisible()
    await expect(dn.locator('.filter-bar .el-select')).toHaveCount(7)
    /* 没有接口的筛选框照画，不可用 */
    await expect(dn.locator('.filter-bar .el-select .el-select__wrapper.is-disabled')).toHaveCount(5)
    await expect(dn.locator('.el-table__header th')).toHaveText(['企业', '所在地', '上架方式', '板块状态', '接入进度', '上传粒度', '价格上传', '质量评级', '关联集团', '入驻时间与来源', '操作'])
    await expect(rowsOf(dn)).toHaveCount(10)
    await expect(enterpriseRow(page, HY).locator('td')).toHaveText([`${HY}E100000 · 编号 —`, '—', '—', '正常', '—', '—', '—', '—', '—', '2025-09-05厂家带动', '详情更多'])
    await expect(enterpriseRow(page, GROUPED).locator('td').nth(8)).toHaveText('昆仑钢铁')
    await expect(dn.locator('.tbl-foot')).toContainText('已列出 10 家，后面还有；企业名称按开头匹配。')
    await expect(dn.locator('.tbl-foot')).toContainText('列表只含状态、入驻来源与质量评级，不含任何销量、库存、价格数值。')

    /* 无库存经营：这一批只有说明 */
    await tab(page, 'ns').click()
    await expect(pane(page, 'ns')).toContainText('无库存经营的核实与复核还没有上线')
    await expect(pane(page, 'ns').getByRole('button')).toHaveCount(0)

    /* 标题区的“待审核”切到待审核页签 */
    await page.getByRole('button', { name: '待审核（4）' }).click()
    await expect(tab(page, 'audit')).toHaveClass(/is-active/)
  })

  test('地址里带 ?tab=ns 直接打开无库存经营页签', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', {}, '?tab=ns')
    await expect(tab(page, 'ns')).toHaveClass(/is-active/)
    await expect(pane(page, 'ns')).toBeVisible()
  })

  test('下游企业的筛选和“加载更多”', async ({ page, shell }) => {
    await openPage(page, shell)
    const dn = pane(page, 'dn')

    await dn.getByRole('button', { name: '加载更多' }).click()
    await expect(rowsOf(dn)).toHaveCount(20)

    await dn.getByPlaceholder('企业名称 / 企业编号').fill('苏州')
    /* 输入停下来以后才查，等列表换成查到的 */
    await expect.poll(async () => (await dn.locator('.ent-name b').allTextContents()).every((name) => name.startsWith('苏州'))).toBe(true)
    await expect(enterpriseRow(page, HY)).toBeVisible()

    /* 板块状态的选项是状态机的五种 */
    await dn.locator('.filter-bar .el-select').nth(2).click()
    const options = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
    await expect(options).toHaveText(['入驻中', '正常', '暂停', '退出冷静期', '退出'])
    await options.filter({ hasText: /^暂停$/ }).click()
    await expect(dn.locator('.el-table__empty-block')).toHaveText('没有符合条件的企业，请调整筛选条件')

    await dn.getByRole('button', { name: '重置' }).click()
    await expect(rowsOf(dn)).toHaveCount(10)
    await expect(dn.getByPlaceholder('企业名称 / 企业编号')).toHaveValue('')

    await dn.locator('.filter-bar .el-select').nth(6).click()
    await expect(options).toHaveText(['厂家带动', '一级代理带动', '平台运营邀请', '自主注册'])
    await options.filter({ hasText: '自主注册' }).click()
    await expect.poll(async () => (await rowsOf(dn).locator('td:nth-child(10) .small').allTextContents()).every((cell) => cell === '自主注册')).toBe(true)
    await expect(rowsOf(dn).first()).toBeVisible()

    /* 按企业编号找 */
    await dn.getByRole('button', { name: '重置' }).click()
    await dn.getByPlaceholder('企业名称 / 企业编号').fill('E100003')
    await expect(dn.locator('.ent-name b')).toHaveText([GROUPED])
  })

  test('“更多”菜单：正常的企业可以暂停；从名录下架现在没有接口，不可点；发起明细访问工单去审计页', async ({ page, shell }) => {
    await openPage(page, shell)
    await enterpriseRow(page, HY).getByRole('button', { name: '更多' }).click()
    const items = page.locator('.el-dropdown__popper:visible .el-dropdown-menu__item')
    await expect(items).toHaveText(['暂停板块服务', '从名录下架', '发起明细访问工单'])
    await expect(items.nth(1)).toHaveClass(/is-disabled/)

    await items.nth(0).click()
    const op = dialog(page, '状态变更')
    await expect(op.locator('.op-desc')).toHaveText(`暂停后该企业的数据不再参与聚合，订阅其的名额将冻结，上游可免费替换或顺延。确认将「${HY}」的板块状态改为“暂停”？`)
    await expect(op.getByRole('button', { name: '确认' })).toBeDisabled()
    await op.locator('textarea').fill('企业来函申请暂停')
    await op.getByRole('button', { name: '确认' }).click()
    await expect(message(page, '状态已变更为“暂停”，已留痕')).toBeVisible()
    await expect(enterpriseRow(page, HY).locator('td').nth(3)).toHaveText('暂停')

    /* 暂停以后菜单里换成“恢复为正常” */
    const resume = await moreItem(page, HY, '恢复为正常')
    await resume.click()
    await dialog(page, '状态变更').locator('textarea').fill('情况已核实')
    await dialog(page, '状态变更').getByRole('button', { name: '确认' }).click()
    await expect(enterpriseRow(page, HY).locator('td').nth(3)).toHaveText('正常')

    const ticket = await moreItem(page, HY, '发起明细访问工单')
    await ticket.click()
    await expectPath(page, pagePath('admin', 'audit'))
  })
})

test.describe('企业管理 · 下游企业详情', () => {
  test('抽屉的小节齐全；没有任何销量、库存、价格；发起明细访问工单去审计页', async ({ page, shell }) => {
    await openPage(page, shell)
    await openDrawer(page, HY)

    await expect(drawer(page).locator('.sec-title > span:first-child')).toHaveText(['认证信息', '协议签署记录', '接入进度', '自主申报画像', '接入应用与密钥状态', '关联企业维护', '状态管理', '上传数据明细'])
    await expect(statusTag(page)).toHaveText('板块状态：正常')
    await expect(afterSec(page, '认证信息').locator('.el-descriptions__label')).toHaveText(['企业编号', '统一社会信用代码', '所在地', '企业认证', '身份类型', '入驻时间', '入驻来源', '带动方', '匿名编号', '企业管理员'])
    await expect(afterSec(page, '认证信息')).toContainText('9132**********000X')
    await expect(rowsOf(afterSec(page, '协议签署记录')).locator('td')).toHaveText(['《数据授权协议》', 'V1.0', '2025-09-05 09:00', '企业管理员', '已签署'])
    await expect(secTitle(page, '接入进度')).toContainText('已完成 7 / 8 步')
    await expect(drawer(page).locator('.onboard-steps > span')).toHaveCount(8)
    await expect(afterSec(page, '接入应用与密钥状态').locator('.el-table__empty-block')).toContainText('应用与密钥还没有上线')
    await expect(afterSec(page, '接入应用与密钥状态', 2)).toContainText('限流配额：1,200 次/分钟，单批最多 1,000 行（跟随平台默认值）')
    await expect(afterSec(page, '关联企业维护')).toContainText('未登记关联企业。')
    await expect(afterSec(page, '状态管理').getByRole('button', { name: '暂停板块服务' })).toBeEnabled()
    await expect(afterSec(page, '状态管理').getByRole('button', { name: '恢复为正常' })).toBeDisabled()
    await expect(afterSec(page, '状态管理').getByRole('button', { name: '办理退出' })).toBeDisabled()
    await expect(afterSec(page, '状态管理', 2)).toContainText('办理退出：企业自己申请退出、冷静期结束以后才能办理；运营不能替企业申请退出')
    await expect(afterSec(page, '上传数据明细').locator('h4')).toHaveText('平台人员默认不可查看下游企业上传明细')

    await drawer(page).getByRole('button', { name: '发起明细访问工单' }).click()
    await expectPath(page, pagePath('admin', 'audit'))
  })

  test('状态管理：暂停、恢复都要写依据，抽屉和列表上的状态跟着变', async ({ page, shell }) => {
    await openPage(page, shell)
    await openDrawer(page, HY)

    await afterSec(page, '状态管理').getByRole('button', { name: '暂停板块服务' }).click()
    const op = dialog(page, '状态变更')
    await expect(op.locator('.el-dialog__footer')).toContainText('请填写：依据')
    await op.locator('textarea').fill('经营异常，暂停核查')
    await op.getByRole('button', { name: '确认' }).click()
    await expect(op).toBeHidden()
    await expect(statusTag(page)).toHaveText('板块状态：暂停')
    await expect(afterSec(page, '状态管理').getByRole('button', { name: '暂停板块服务' })).toBeDisabled()
    await expect(afterSec(page, '状态管理', 2)).toContainText('运营：暂停（依据：经营异常，暂停核查）')

    await afterSec(page, '状态管理').getByRole('button', { name: '恢复为正常' }).click()
    await op.locator('textarea').fill('核查完毕')
    await op.getByRole('button', { name: '确认' }).click()
    await expect(statusTag(page)).toHaveText('板块状态：正常')
    await expect(afterSec(page, '状态管理', 2)).toContainText('运营：恢复为正常（依据：核查完毕）')

    await drawer(page).locator('.el-drawer__close-btn').click()
    await expect(drawer(page)).toBeHidden()
    await expect(enterpriseRow(page, HY).locator('td').nth(3)).toHaveText('正常')
  })

  test('调整限流配额：范围和默认值来自接口；必须写原因；保存以后抽屉里的配额跟着变', async ({ page, shell }) => {
    await openPage(page, shell)
    await openDrawer(page, HY)

    await drawer(page).getByRole('button', { name: '调整限流配额' }).click()
    const dlg = dialog(page, '调整限流配额')
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['企业', '每分钟调用上限', '单批最大行数', '调整原因'])
    await expect(dlg).toContainText('次/分钟，默认 1,200')
    const [rate, batch] = [dlg.locator('.el-input-number input').nth(0), dlg.locator('.el-input-number input').nth(1)]
    await expect(rate).toHaveValue('1200')
    await expect(batch).toHaveValue('1000')

    await rate.fill('2400')
    await rate.blur()
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(message(page, '请填写调整原因')).toBeVisible()
    await expect(dlg).toBeVisible()

    /* 超出范围的数被收回到上限 */
    await batch.fill('9000')
    await batch.blur()
    await expect(batch).toHaveValue('5000')
    await dlg.getByPlaceholder('如：历史数据集中补传').fill('历史数据集中补传')
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(message(page, '限流配额已调整，立即生效并留痕')).toBeVisible()
    await expect(dlg).toBeHidden()
    await expect(afterSec(page, '接入应用与密钥状态', 2)).toContainText('限流配额：2,400 次/分钟，单批最多 5,000 行（2026-11-24 10:00 调整过）')
  })

  test('关联企业维护：登记以后待复核，自己登记的不能复核、可以撤回；已生效的解除要写依据', async ({ page, shell }) => {
    await openPage(page, shell)
    await openDrawer(page, HY)

    await drawer(page).getByRole('button', { name: '登记关联关系' }).click()
    const op = dialog(page, '登记关联关系')
    await expect(op.locator('.el-form-item__label')).toHaveText(['所属集团本部', '关联依据', '说明'])
    await expect(op.getByRole('button', { name: '登记' })).toBeDisabled()
    await op.getByPlaceholder('集团（厂家）本部企业的全称，与营业执照一致').fill('东岳钢铁集团有限公司')
    await op.locator('.el-select').click()
    const options = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
    await expect(options).toHaveText(['工商登记的股权关系（控股或同一母公司）', '同一实际控制人', '企业自行申报并提供证明', '协议控制'])
    await options.filter({ hasText: '同一实际控制人' }).click()
    await op.getByRole('button', { name: '登记' }).click()
    await expect(message(page, '关联关系已登记，等待另一人复核')).toBeVisible()

    const rel = afterSec(page, '关联企业维护')
    await expect(rowsOf(rel).locator('td')).toHaveText(['东岳钢铁集团有限公司', '厂家关联的贸易公司', '同一实际控制人待复核', '复核撤回'])
    await expect(rel.getByRole('button', { name: '复核' })).toBeDisabled()
    await expect(drawer(page).getByRole('button', { name: '登记关联关系' })).toBeDisabled()
    await rel.getByRole('button', { name: '撤回' }).click()
    await expect(message(page, '已撤回这条关联企业登记')).toBeVisible()
    await expect(afterSec(page, '关联企业维护')).toContainText('未登记关联企业。')
    await drawer(page).locator('.el-drawer__close-btn').click()

    /* 已生效的：解除 */
    await openDrawer(page, GROUPED)
    await expect(drawer(page).locator('.el-drawer__body .row').first()).toContainText('关联企业 · 昆仑钢铁')
    await afterSec(page, '关联企业维护').getByRole('button', { name: '解除' }).click()
    const remove = dialog(page, '解除关联关系')
    await expect(remove.getByRole('button', { name: '解除' })).toBeDisabled()
    await remove.locator('textarea').fill('股权已转让')
    await remove.getByRole('button', { name: '解除' }).click()
    await expect(message(page, '已解除关联关系，变更已留痕')).toBeVisible()
    await expect(afterSec(page, '关联企业维护')).toContainText('未登记关联企业。')
    await expect(drawer(page).locator('.el-drawer__body .row').first()).not.toContainText('关联企业 ·')
    await drawer(page).locator('.el-drawer__close-btn').click()
    await expect(enterpriseRow(page, GROUPED).locator('td').nth(8)).toHaveText('—')
  })
})

test.describe('企业管理 · 上游企业', () => {
  test('购买主体列表、详情；新增关联企业以后待复核，可以撤回；“数据池”去数据池页', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'up').click()
    const up = pane(page, 'up')
    await expect(up.locator('.el-alert__title')).toContainText('同一集团的关联企业归并为一个购买主体')
    await expect(up.locator('.el-table__header th')).toHaveText(['购买主体', '资格品类', '集团归并的关联企业数', '已购名额', '数据池家数', '订阅到期', '状态', '操作'])
    await expect(rowsOf(up)).toHaveCount(11)
    await expect(rowsOf(up).first().locator('td')).toHaveText(['东岳钢铁集团有限公司U20001 · 关联集团', '—', '3 家', '—', '—', '—', '—', '详情数据池订单'])
    await expect(up.locator('.tbl-foot')).toContainText('已列出 11 个购买主体。')

    await rowsOf(up).first().getByRole('button', { name: '详情' }).click()
    const dlg = dialog(page, '东岳钢铁集团有限公司').first()
    await expect(dlg.locator('.el-descriptions__label')).toHaveText(['购买主体编号', '身份类型', '已购名额', '数据池家数', '订阅到期', '状态'])
    await expect(dlg.locator('.sec-title')).toContainText('集团归并的关联企业（3 家）')
    await expect(rowsOf(dlg).nth(1).locator('td')).toHaveText(['东岳钢铁集团国际贸易有限公司', '关联贸易公司', '下游（名录标注“关联企业”）', /已生效\s*解除/])

    await dlg.getByRole('button', { name: '新增关联企业' }).click()
    const op = dialog(page, '新增关联企业 · 东岳钢铁集团有限公司')
    await expect(op.locator('.el-form-item__label')).toHaveText(['企业名称', '统一社会信用代码', '角色', '关联依据', '说明'])
    await op.getByPlaceholder('与营业执照一致的全称').fill(HY)
    await op.getByPlaceholder('18 位').fill('9132')
    await op.getByRole('button', { name: '提交登记' }).click()
    await expect(message(page, '统一社会信用代码是 18 位数字或大写字母')).toBeVisible()
    await op.getByPlaceholder('18 位').fill('91320000000000000X')
    await op.getByRole('button', { name: '提交登记' }).click()
    await expect(message(page, `已登记关联企业“${HY}”，等待另一人复核`)).toBeVisible()
    await expect(rowsOf(dlg)).toHaveCount(4)
    await expect(rowsOf(dlg).last().locator('td')).toHaveText([HY, '关联贸易公司', '下游（名录标注“关联企业”）', /待复核\s*撤回/])
    /* 待复核的不算进归并的家数 */
    await expect(dlg.locator('.sec-title')).toContainText('集团归并的关联企业（3 家）')
    await rowsOf(dlg).last().getByText('撤回').click()
    await expect(rowsOf(dlg)).toHaveCount(3)
    await dlg.getByRole('button', { name: '关闭' }).last().click()

    await rowsOf(up).first().getByRole('button', { name: '数据池' }).click()
    await expectPath(page, pagePath('admin', 'pools'))
  })
})

test.describe('企业管理 · 待审核', () => {
  test('审核类型的切换；准入审核：核对项全勾上才能通过，通过以后各处的个数少一份', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'audit').click()
    const audit = pane(page, 'audit')
    await expect(audit.locator('.el-radio-button')).toHaveText(['全部（4）', '准入审核（4）', '身份类型认定（—）', '画像审核（—）', '上架审核（—）'])
    await expect(audit.locator('.el-table__header th')).toHaveText(['审核类型', '企业', '身份', '申请内容', '入驻来源', '提交时间', '等待时长', '操作'])
    await expect(rowsOf(audit)).toHaveCount(4)
    await expect(rowsOf(audit).first().locator('td').nth(3)).toHaveText('申请开通数据板块；主营建筑钢材；另申报配套辅材')
    await expect(audit.locator('.tbl-foot')).toContainText('审核时限：准入与身份认定 1 个工作日，画像与上架 2 个工作日。')

    /* 没有接口的三种：表是空的，说明等什么 */
    await audit.locator('.el-radio-button', { hasText: '上架审核' }).click()
    await expect(audit.locator('.el-table__empty-block')).toHaveText('上架审核和匿名编号还没有接口，等“上架、画像与经营大类”（T-M1-11）。')
    await audit.locator('.el-radio-button', { hasText: '准入审核' }).click()

    await rowsOf(audit).first().getByRole('button', { name: '审核' }).click()
    const dlg = dialog(page, '准入审核 · 潍坊兴盛金属材料有限公司')
    await expect(dlg.locator('.el-descriptions__label')).toHaveText(['企业', '板块身份', '提交时间', '货袋子企业认证', '申请内容'])
    await expect(dlg.locator('.el-checkbox')).toHaveText(['企业主体认证有效，经营范围含钢材销售', '已签署《数据授权协议》《板块服务协议》', '企业管理员已实名并完成二次验证绑定', '不在平台风险名单内'])
    const pass = dlg.getByRole('button', { name: '审核通过' })
    await expect(pass).toBeDisabled()
    await expect(dlg.getByRole('button', { name: '驳回' })).toBeDisabled()
    for (const box of await dlg.locator('.el-checkbox').all()) await box.click()
    await expect(pass).toBeEnabled()
    await pass.click()
    await expect(message(page, '准入审核已通过：潍坊兴盛金属材料有限公司')).toBeVisible()
    await expect(dlg).toBeHidden()

    await expect(rowsOf(audit)).toHaveCount(3)
    await expect(page.locator('.stp-page-head .actions button').last()).toHaveText('待审核（3）')
    await expect(stat(page, '待审核').locator('.value')).toHaveText('3项')
    await expect(tab(page, 'audit')).toHaveText('待审核 3')
  })

  test('驳回要写意见；不在受理范围内的申请不能通过，并说明到哪里办', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'audit').click()
    const audit = pane(page, 'audit')

    await rowsOf(audit).nth(2).getByRole('button', { name: '审核' }).click()
    const blocked = dialog(page, '准入审核 · 南京广源金属材料有限公司')
    await expect(blocked.locator('.tip-box.orange')).toContainText('现在不能通过：申报的经营大类都不在受理范围内；没有确认现行的《数据授权协议》。')
    for (const box of await blocked.locator('.el-checkbox').all()) await box.click()
    await expect(blocked.getByRole('button', { name: '审核通过' })).toBeDisabled()
    await blocked.getByRole('button', { name: '取消' }).click()

    await rowsOf(audit).nth(1).getByRole('button', { name: '审核' }).click()
    const dlg = dialog(page, '准入审核 · 南京鼎力实业有限公司')
    const reject = dlg.getByRole('button', { name: '驳回' })
    await expect(reject).toBeDisabled()
    await dlg.getByPlaceholder('通过可不填；驳回须填写原因，将通知企业').fill('请说明五金工具的具体品类')
    await reject.click()
    await expect(message(page, '已驳回并通知企业：南京鼎力实业有限公司')).toBeVisible()
    await expect(rowsOf(audit)).toHaveCount(3)
    await expect(audit).not.toContainText('南京鼎力实业有限公司')

    /* 去另一页办的链接 */
    await rowsOf(audit).nth(1).getByRole('button', { name: '审核' }).click()
    await dialog(page, '准入审核 · 南京广源金属材料有限公司').getByRole('link', { name: '非钢材下游准入与申报核对 ›' }).click()
    await expectPath(page, pagePath('admin', 'ns-downstream'))
  })
})

test.describe('企业管理 · 别的角色和几种状态', () => {
  test('超级管理员可以操作；没有这个页面权限的角色直接输地址是无权限页', async ({ page, shell, context }) => {
    await openPage(page, shell, 'OP_SUPER')
    await openDrawer(page, HY)
    await expect(drawer(page).getByRole('button', { name: '调整限流配额' })).toBeVisible()
    await expect(afterSec(page, '状态管理').getByRole('button', { name: '暂停板块服务' })).toBeEnabled()

    for (const role of ['OP_MASTER', 'OP_AUDITOR'] as const) {
      const other = await context.newPage()
      await other.addInitScript(
        ([r]) => {
          window.localStorage.setItem('stp-dev-session', JSON.stringify({ loggedIn: true, portal: 'admin', role: { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: r }, qualStatus: 'ok', hasSteelQual: true, priceGateOpen: false }))
        },
        [role] as const,
      )
      await other.goto(PATH)
      await expectPath(other, '/403')
      await expect(other.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
      await other.close()
    }
  })

  test('加载中：数据回来以前列表显示加载中，待审核的个数写“—”，不显示“没有数据”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { delay: 1500 })
    const dn = pane(page, 'dn')
    await expect(dn.locator('.el-loading-mask')).toBeVisible()
    await expect(dn).not.toContainText('没有符合条件的企业')
    await expect(page.locator('.stp-page-head .actions button').last()).toHaveText('待审核（—）')
    await expect(rowsOf(dn)).toHaveCount(10)
    await expect(dn.locator('.el-loading-mask')).toHaveCount(0)
    await expect(page.locator('.stp-page-head .actions button').last()).toHaveText('待审核（4）')
  })

  test('出错：统一提示出错，列表和待审核各自说明没有取到并给“重新加载”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    const dn = pane(page, 'dn')
    await expect(dn.locator('.el-table__empty-block')).toContainText('企业列表没有取到，请稍后重试。')
    await expect(dn.getByRole('button', { name: '重新加载' })).toBeVisible()
    await expect(stat(page, '待审核').locator('.value')).toHaveText('—项')
    await tab(page, 'audit').click()
    await expect(pane(page, 'audit').locator('.el-table__empty-block')).toContainText('待审核的申请没有取到，请稍后重试。')
    await tab(page, 'up').click()
    await expect(pane(page, 'up').locator('.el-table__empty-block')).toContainText('购买主体列表没有取到，请稍后重试。')
  })

  test('写操作被后端拒绝（没有权限）：提示，弹窗留着，状态没有变', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { fault: { code: 1102, operationId: 'pauseEnterpriseOpsSector' } })
    await openDrawer(page, HY)
    await afterSec(page, '状态管理').getByRole('button', { name: '暂停板块服务' }).click()
    const op = dialog(page, '状态变更')
    await op.locator('textarea').fill('不该成功的暂停')
    await op.getByRole('button', { name: '确认' }).click()
    await expect(page.locator('.el-message').first()).toContainText('没有权限')
    await expect(op).toBeVisible()
    await expect(op.locator('textarea')).toHaveValue('不该成功的暂停')
    /* 写操作的“没有权限”只提示，不把人带到无权限页 */
    await expectPath(page, PATH)
    await op.getByRole('button', { name: '取消' }).click()
    await expect(statusTag(page)).toHaveText('板块状态：正常')
  })
})
