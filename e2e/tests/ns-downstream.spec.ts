/* PG-O05 非钢材下游准入与申报核对（运营后台）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据放在浏览器内存里，每个用例打开页面时都是初始的样子；示例数据的“今天”是 2026-11-24，
 * 所以把浏览器的钟也定在这一天（生效日期的初始值、“晚于今天”是拿现在的时间算的）。
 * 这里按 docs/prd/07-page-specs.md PG-O05 的页签和“主要操作”逐个走一遍，再看别的角色、加载中、出错几种状态。
 *
 * 走不到的（原因都在接口，见页面的说明）：
 *   - “登记意向”（运营手工登记）、“按大类统计”的“排入字典建设”：没有接口，页面上灰着或者不出现；
 *   - “通知可以接入”“批量通知”成功的那一步：mock 和真实环境一样，示例里登记意向的大类都还不在受理范围内，
 *     通知会被拒绝（3650）；成功以后页面怎么变在视图测试里用改过的返回看（frontend/tests/views/ns-downstream.test.ts）；
 *   - “调整核对参数”：后端把两个阈值登记成不须复核，原型要求须另一人复核，没有定以前页面上灰着。
 * mock 里登录的人固定是“林若彤”。规模档的调整要另一人复核：用例里借开发服务器把 mock 里那条变更的提交人改成“赵启明”
 * （frontend/src/mock/handlers/ns-downstream.ts 的 withNsBandMockChange，和视图测试用的是同一个），再由她复核。
 * 生效前撤销也要另一人复核：她自己申请的，页面上没有复核的操作；“别人申请的”同样借 mock 把申请人改成“赵启明”
 * （withNsBandMockCancelRequest）。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test, type Shell } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('admin', 'ns-downstream')
const NOW = '2026-11-24T10:00:00+08:00'
const ME = '林若彤'
const OTHER = '赵启明'
const BANDS_NOW = '500 万元以下 / 500–2000 万元 / 2000 万–1 亿元 / 1 亿元以上'
const BANDS_NEXT = '300 万元以下 / 300–1000 万元 / 1000–5000 万元 / 5000 万元以上'
const WAITING_STAT = '按大类统计（申报企业数、在传企业数、待映射积压）和待映射的原文品名要等数据接入（M2）有了上传数据以后才有，接口还没有。'

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: Shell, role: RoleCode = 'OP_OPERATOR', mock: MockSettings = {}, query = ''): Promise<void> {
  await shell.signInAs({ portal: 'admin', role })
  if (mock.fault || mock.delay) {
    await page.addInitScript(
      ([settings]) => {
        if (window.sessionStorage.getItem('e2e-ns-seeded')) return
        window.sessionStorage.setItem('e2e-ns-seeded', '1')
        /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
        window.localStorage.setItem('stp-mock', settings)
      },
      [JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 })] as const,
    )
  }
  await page.clock.setFixedTime(new Date(NOW))
  await page.goto(`${PATH}${query}`)
  await expect(page.locator('.stp-page-head h1')).toHaveText('非钢材下游准入与申报核对')
}

type TabName = 'app' | 'intent' | 'mis' | 'stat' | 'band'
const tab = (page: Page, name: TabName): Locator => page.locator(`#tab-${name}`)
const pane = (page: Page, name: TabName): Locator => page.locator(`#pane-${name}`)
const stat = (page: Page, label: string): Locator => page.locator('.grid.c5 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const rowsOf = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const rowOf = (root: Locator, name: string): Locator => rowsOf(root).filter({ has: root.page().locator(`td b:text-is("${name}")`) })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const message = (page: Page, text: string): Locator => page.locator('.el-message', { hasText: text })
const radio = (root: Locator, label: string): Locator => root.locator('.el-radio').filter({ hasText: new RegExp(`^${label.replace(/[()（）]/g, '\\$&')}$`) })
const checkbox = (root: Locator, label: string): Locator => root.locator('.el-checkbox').filter({ hasText: new RegExp(`^${label}$`) })
const field = (root: Locator, label: string): Locator => root.locator('.el-form-item').filter({ has: root.page().locator('.el-form-item__label', { hasText: new RegExp(`^${label.replace(/[()（）]/g, '\\$&')}$`) }) })
const info = (dlg: Locator, label: string): Locator => dlg.locator('.el-descriptions__label', { hasText: new RegExp(`^${label}$`) }).locator('xpath=following-sibling::*[1]')

/** 从“准入审核”打开第几份申请（从 0 数）。操作列的第一个按钮是“审核”或“查看” */
async function openApplication(page: Page, index: number, title: '准入审核' | '准入申请'): Promise<Locator> {
  await rowsOf(pane(page, 'app')).nth(index).locator('td').last().getByRole('button').first().click()
  const dlg = dialog(page, `${title} · `)
  await expect(dlg).toBeVisible()
  return dlg
}

/** 借开发服务器调这一页 mock 里给示例和测试用的函数（和页面用的是同一个模块实例） */
async function seedBandChange(page: Page, by: string): Promise<void> {
  await page.evaluate(async (who) => {
    const path = '/src/mock/handlers/ns-downstream.ts'
    const m = (await import(/* @vite-ignore */ path)) as { withNsBandMockChange(by?: string): void }
    m.withNsBandMockChange(who)
  }, by)
}

/** 赵启明提交、林若彤复核通过的调整，申请了生效前撤销，等另一人复核。applicant 是申请撤销的人 */
async function seedBandCancelRequest(page: Page, applicant: string): Promise<void> {
  await page.evaluate(async (who) => {
    const path = '/src/mock/handlers/ns-downstream.ts'
    const m = (await import(/* @vite-ignore */ path)) as { withNsBandMockCancelRequest(applicant?: string): void }
    m.withNsBandMockCancelRequest(who)
  }, applicant)
}

const band = (page: Page): Locator => pane(page, 'band').locator('[data-role=band]')
const pending = (page: Page): Locator => band(page).locator('[data-role=pending-change]')

async function openBand(page: Page): Promise<void> {
  await tab(page, 'band').click()
  await expect(band(page).locator('.band-row .box')).toHaveCount(4)
}

test.describe('非钢材下游准入与申报核对 · 页面的区块', () => {
  test('标题区、五张指标卡、五个页签和各页签里的内容', async ({ page, shell }) => {
    await openPage(page, shell)

    await expect(page.locator('.stp-page-head p')).toHaveText(
      '下游准入已扩大到非钢材品类的经销商。这里审核它们的准入，登记暂时不能接入的意向，跟进经营大类申报与上传数据不符的企业，按大类看申报、在传和待映射的情况，并配置非钢材的规模档。',
    )
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['品类受理范围', '登记意向'])
    /* 运营手工登记意向没有接口：按钮照原型留着，灰着并说明等什么 */
    const add = page.locator('.stp-page-head').getByRole('button', { name: '登记意向' })
    await expect(add).toBeDisabled()
    await expect(add).toHaveAttribute('title', /运营手工登记意向的接口后端还没有做/)

    await expect(page.locator('.grid.c5 > .stat .label')).toHaveText(['经营非钢材的下游企业', '待审核的准入申请', '登记意向', '申报与上传不符', '非钢材待映射积压'])
    await expect(stat(page, '经营非钢材的下游企业').locator('.value')).toHaveText('—家')
    await expect(stat(page, '待审核的准入申请').locator('.value')).toHaveText('4家')
    await expect(stat(page, '待审核的准入申请').locator('.foot')).toHaveText('全部申请 6 份')
    await expect(stat(page, '登记意向').locator('.value')).toHaveText('1家')
    await expect(stat(page, '登记意向').locator('.foot')).toHaveText('已通知 0')
    await expect(stat(page, '申报与上传不符').locator('.value')).toHaveText('3家')
    await expect(stat(page, '申报与上传不符').locator('.foot')).toHaveText('待跟进 2已提醒 1')
    await expect(stat(page, '非钢材待映射积压').locator('.value')).toHaveText('—万行')
    await expect(stat(page, '非钢材待映射积压').locator('.foot')).toHaveText('等数据接入以后才有')

    await expect(page.locator('.el-tabs__item')).toHaveText(['准入审核4', '意向登记', '申报核对2', '按大类统计', '非钢材规模档'])
    await expect(tab(page, 'app')).toHaveClass(/is-active/)

    const app = pane(page, 'app')
    await expect(app.locator('.tip-box')).toContainText('准入口径（AUTH-14）：')
    await expect(app.locator('.rule-list li')).toHaveCount(3)
    await expect(app.locator('.el-table__header th')).toHaveText(['申请', '企业', '申报的经营大类', '规模档', '企业认证', '授权协议', '状态', '操作'])
    await expect(rowsOf(app)).toHaveCount(6)
    await expect(rowsOf(app).nth(0).locator('td').nth(0)).toHaveText('74000000000000000012026-11-24 09:30')
    await expect(rowsOf(app).nth(0).locator('td').nth(1)).toContainText('— · 钢材和非钢材都经营')
    await expect(rowsOf(app).nth(0).locator('td').nth(2)).toHaveText('建筑钢材配套辅材全部在受理范围内')
    await expect(rowsOf(app).nth(0).locator('td').nth(4)).toHaveText('已通过')
    await expect(rowsOf(app).nth(0).locator('td').nth(5)).toHaveText('已签署')
    await expect(rowsOf(app).locator('td:nth-child(7) .el-tag')).toHaveText(['待审核', '待审核', '待审核', '待审核', '已退回', '已登记意向'])
    await expect(rowsOf(app).locator('td:nth-child(8)')).toHaveText(['审核', '审核', '审核', '审核', '查看', '查看'])
    await expect(rowsOf(app).nth(2).locator('td').nth(2)).toHaveText('水泥砂石全部不在受理范围内')
    await expect(rowsOf(app).nth(2).locator('td').nth(5)).toHaveText('未签署')
    await expect(rowsOf(app).nth(3).locator('td').nth(1)).toContainText('— · 加工企业')
    await expect(rowsOf(app).nth(4).locator('td').nth(4)).toHaveText('未通过')

    await tab(page, 'intent').click()
    const intent = pane(page, 'intent')
    await expect(intent.locator('.el-table__header th')).toHaveText(['企业', '经营的货物（企业自己填的）', '来源', '登记日期', '联系人', '状态', '操作'])
    await expect(rowsOf(intent)).toHaveCount(1)
    await expect(rowsOf(intent).first().locator('td').nth(1)).toHaveText('电线电缆')
    await expect(rowsOf(intent).first().locator('td').nth(2)).toHaveText('准入申请转入企业来源：自行登记')
    await expect(rowsOf(intent).first().locator('td').nth(3)).toHaveText('2026-11-24')
    await expect(rowsOf(intent).first().locator('td').nth(4)).toHaveText('联系人6')
    await expect(rowsOf(intent).first().locator('td').nth(5)).toHaveText('等待受理范围扩大')
    await expect(intent.getByRole('button', { name: '受理范围扩大后批量通知' })).toBeEnabled()
    await expect(intent.locator('.sub-h')).toContainText('意向里出现最多的货物')
    await expect(intent.locator('[data-role=goods-rank] tbody tr')).toHaveText(['电线电缆1 家不在受理范围内，不接收'])

    await tab(page, 'mis').click()
    const mis = pane(page, 'mis')
    await expect(mis.locator('[data-role=check-rule]')).toContainText('连续 3 个月上传了没有申报的大类（占比不低于 10%）')
    await expect(mis.locator('.el-table__header th')).toHaveText(['企业', '申报的经营大类', '近 3 个月上传数据的大类分布', '不符的地方', '提醒', '状态', '操作'])
    await expect(rowsOf(mis)).toHaveCount(4)
    await expect(rowsOf(mis).first().locator('td')).toHaveText(['昆山正大钢铁有限公司苏州市', '建筑钢材', '建筑钢材 82%配套辅材 18%', '连续 3 个月上传了没有申报的“配套辅材”', '没有提醒过', '待跟进', '提醒企业记录说明'])
    await expect(rowsOf(mis).nth(3).locator('td').last()).toHaveText('—')

    await tab(page, 'stat').click()
    const st = pane(page, 'stat')
    await expect(st.locator('[data-role=category-stats] th')).toHaveText(['大类', '计量', '申报经营的企业', '在传企业', '在传 / 申报', '待映射积压', '说明'])
    await expect(st.locator('[data-role=category-stats] tbody tr')).toHaveText([WAITING_STAT])
    await expect(st.locator('[data-role=raw-names] .el-table__header th')).toHaveText(['排序', '企业上传的品名原文', '积压', '上传企业', '常见的数量单位', '建议', '处理'])
    await expect(st.locator('[data-role=raw-names] .el-table__empty-block')).toHaveText(WAITING_STAT)
    await expect(st.getByRole('button')).toHaveCount(0)

    await openBand(page)
    await expect(band(page).locator('.row.between > span')).toHaveText('当前档位档位为示例，待确认 N-83版本 NSB-2026.11 · 2026-11-18 生效')
    await expect(band(page).locator('.band-row .box b')).toHaveText(['500 万元以下', '500–2000 万元', '2000 万–1 亿元', '1 亿元以上'])
    await expect(band(page).locator('.band-row .box em')).toHaveText(['申报企业 — 家', '申报企业 — 家', '申报企业 — 家', '申报企业 — 家'])
    await expect(band(page).locator('[data-role=band-history] tbody tr td')).toHaveText(['NSB-2026.11', BANDS_NOW, '2026-11-18', `${ME} / ${OTHER}`])
    await expect(band(page).getByRole('button', { name: '调整档位' })).toBeEnabled()
  })

  test('“品类受理范围”去全品类主数据工作台；带 ?tab= 直接到某个页签', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', {}, '?tab=mis')
    await expect(tab(page, 'mis')).toHaveClass(/is-active/)
    await expect(rowsOf(pane(page, 'mis'))).toHaveCount(4)
    await page.locator('.stp-page-head').getByRole('button', { name: '品类受理范围' }).click()
    await expectPath(page, pagePath('admin', 'master-category'))
  })
})

test.describe('非钢材下游准入与申报核对 · 准入审核', () => {
  test('通过：结论只有后端说能下的“通过”“退回补充”；通过以后列表、指标卡、页签上的数跟着变', async ({ page, shell }) => {
    await openPage(page, shell)
    const dlg = await openApplication(page, 0, '准入审核')
    await expect(dlg.locator('.el-descriptions__label')).toHaveText(['类型', '申报的经营大类', '规模档', '货袋子企业认证', '《数据授权协议》'])
    await expect(info(dlg, '申报的经营大类')).toHaveText('建筑钢材、配套辅材；主营 建筑钢材')
    await expect(info(dlg, '货袋子企业认证')).toHaveText('已通过')
    await expect(field(dlg, '结论').locator('.el-radio')).toHaveText(['通过', '退回补充'])
    await expect(radio(dlg, '通过')).toHaveClass(/is-checked/)
    await expect(field(dlg, '需要补充')).toHaveCount(0)
    await expect(dlg.locator('.el-dialog__body .tip-box')).toHaveText('准入条件与经营钢材的经销企业相同，不另加材料。通过后企业可以配置数据源并开始上传。')
    await dlg.getByRole('button', { name: '提交结论' }).click()
    await expect(message(page, '已通过，企业可以开始配置数据源')).toBeVisible()
    await expect(dlg).toBeHidden()
    const row = rowsOf(pane(page, 'app')).nth(0)
    await expect(row.locator('td').nth(6)).toHaveText('已通过2026-11-24 通过，已通知企业')
    await expect(row.locator('td').nth(7)).toHaveText('查看')
    await expect(stat(page, '待审核的准入申请').locator('.value')).toHaveText('3家')
    await expect(tab(page, 'app')).toHaveText('准入审核3')
  })

  test('退回补充：要勾需要补充什么，没勾不能提交', async ({ page, shell }) => {
    await openPage(page, shell)
    const dlg = await openApplication(page, 1, '准入审核')
    await expect(dlg.locator('.op-desc')).toHaveText('部分经营大类不在受理范围内：可以接入，只接收受理范围内的货物数据，范围外的拒收并提示。')
    await radio(dlg, '退回补充').click()
    await expect(field(dlg, '需要补充').locator('.el-checkbox')).toHaveText(['货袋子企业认证', '签署《数据授权协议》', '经营大类的说明', '其他'])
    await expect(dlg.getByRole('button', { name: '提交结论' })).toBeDisabled()
    await expect(dlg.locator('.el-dialog__footer')).toContainText('请填写：需要补充')
    await checkbox(dlg, '经营大类的说明').click()
    await field(dlg, '说明').locator('textarea').fill('请说明五金工具的具体品类')
    await dlg.getByRole('button', { name: '提交结论' }).click()
    await expect(message(page, '已退回，并通知企业补充')).toBeVisible()
    await expect(rowsOf(pane(page, 'app')).nth(1).locator('td').nth(6)).toHaveText('已退回2026-11-24 退回，等企业补充')

    /* 有了结论的申请只能看：写明结论和要补充什么 */
    const view = await openApplication(page, 1, '准入申请')
    await expect(info(view, '状态')).toHaveText('已退回')
    await expect(info(view, '审核结论')).toHaveText('退回补充 · 2026-11-24 11:00')
    await expect(info(view, '需要补充')).toHaveText('经营大类的说明')
    await expect(info(view, '说明')).toHaveText('请说明五金工具的具体品类')
    await expect(view.locator('.el-form-item')).toHaveCount(0)
    await expect(view.locator('.el-dialog__body .tip-box')).toContainText('这份申请不在待审核，不能再下结论。')
    await view.getByRole('button', { name: '关闭', exact: true }).click()
    await expect(view).toBeHidden()
  })

  test('全部不在受理范围内：只能登记意向或退回补充；登记以后出现在“意向登记”', async ({ page, shell }) => {
    await openPage(page, shell)
    const name = await rowsOf(pane(page, 'app')).nth(2).locator('td b').first().innerText()
    const dlg = await openApplication(page, 2, '准入审核')
    await expect(dlg.locator('.op-desc')).toHaveText('申报的经营大类全部不在受理范围内：按现在的口径暂不接入，只能登记意向，受理范围扩大后通知（推断，待确认 N-82）。')
    await expect(field(dlg, '结论').locator('.el-radio')).toHaveText(['登记意向（暂不接入）', '退回补充'])
    await dlg.getByRole('button', { name: '提交结论' }).click()
    await expect(message(page, '已登记意向，受理范围扩大后通知')).toBeVisible()
    await expect(rowsOf(pane(page, 'app')).nth(2).locator('td').nth(6)).toHaveText('已登记意向已转入意向登记')
    await expect(stat(page, '登记意向').locator('.value')).toHaveText('2家')

    await tab(page, 'intent').click()
    const intent = pane(page, 'intent')
    await expect(rowsOf(intent)).toHaveCount(2)
    await expect(rowOf(intent, name).locator('td').nth(1)).toHaveText('水泥砂石')
    await expect(intent.locator('[data-role=goods-rank] tbody tr')).toHaveCount(3)
  })

  test('加工企业：只能暂缓或退回补充；暂缓的可以放回待审核（要写依据），放回以后又能审核', async ({ page, shell }) => {
    await openPage(page, shell)
    const dlg = await openApplication(page, 3, '准入审核')
    await expect(dlg.locator('.op-desc')).toHaveText('加工企业能不能以下游身份接入，业务方还没有说（N-82）。这里先不通过。')
    await expect(field(dlg, '结论').locator('.el-radio')).toHaveText(['暂缓（待业务方确认）', '退回补充'])
    await dlg.getByRole('button', { name: '提交结论' }).click()
    await expect(message(page, '已标为暂缓')).toBeVisible()
    const row = rowsOf(pane(page, 'app')).nth(3)
    await expect(row.locator('td').nth(6)).toHaveText('暂缓等业务方确认 N-82')
    await expect(row.locator('td').nth(7).getByRole('button')).toHaveText(['查看', '放回待审核'])

    await row.getByRole('button', { name: '放回待审核' }).click()
    const reopen = dialog(page, '放回待审核 · ')
    await expect(reopen.getByRole('button', { name: '放回待审核' })).toBeDisabled()
    await expect(reopen.locator('.el-dialog__footer')).toContainText('请填写：依据')
    await reopen.locator('textarea').fill('业务方确认纳入加工企业')
    await reopen.getByRole('button', { name: '放回待审核' }).click()
    await expect(message(page, '已放回待审核')).toBeVisible()
    await expect(row.locator('td').nth(6)).toHaveText('待审核')
    await expect(row.locator('td').nth(7)).toHaveText('审核')
  })
})

test.describe('非钢材下游准入与申报核对 · 意向登记', () => {
  test('通知可以接入：示例里它申报的大类还都不受理，弹窗里写明；发了后端拒绝，提示，弹窗留着', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'intent').click()
    const intent = pane(page, 'intent')
    await rowsOf(intent).first().getByRole('button', { name: '通知可以接入' }).click()
    const dlg = dialog(page, '通知企业可以接入')
    await expect(dlg.locator('.el-descriptions__label')).toHaveText(['企业', '经营的货物', '登记日期', '已开放受理的'])
    await expect(info(dlg, '已开放受理的')).toHaveText('现在还没有：它申报的大类都不在受理范围内，通知发不出去')
    /* 通知方式接口不收，弹窗里没有这一项 */
    await expect(dlg.locator('.el-form-item')).toHaveCount(0)
    await expect(dlg.locator('.el-dialog__body .tip-box')).toContainText('通知经通知中心发给企业，这里不选通知方式。')
    await dlg.getByRole('button', { name: '发送通知' }).click()
    await expect(message(page, '申报的经营大类还都不在受理范围内')).toBeVisible()
    await expect(dlg).toBeVisible()
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(rowsOf(intent).first().locator('td').nth(5)).toHaveText('等待受理范围扩大')
  })

  test('批量通知：能选的是还在等的意向里出现的大类，必选；选了还没有开放的后端拒绝', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'intent').click()
    await pane(page, 'intent').getByRole('button', { name: '受理范围扩大后批量通知' }).click()
    const dlg = dialog(page, '受理范围扩大后批量通知')
    await expect(dlg.locator('.op-desc')).toHaveText('受理范围新增了某类货物后，通知登记过这类货物的企业。受理范围在“全品类主数据工作台”维护，这里不改范围。')
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['新开放受理的'])
    await expect(dlg.getByRole('button', { name: '发送通知' })).toBeDisabled()
    await dlg.locator('.el-select').click()
    const options = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
    await expect(options).toHaveText(['电线电缆'])
    await options.first().click()
    await dlg.locator('.el-dialog__title').click()
    await dlg.getByRole('button', { name: '发送通知' }).click()
    await expect(message(page, '申报的经营大类还都不在受理范围内')).toBeVisible()
    await expect(dlg).toBeVisible()
  })
})

test.describe('非钢材下游准入与申报核对 · 申报核对', () => {
  test('提醒企业：默认站内信，可以多选；提醒以后状态、次数、指标卡跟着变', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'mis').click()
    const mis = pane(page, 'mis')
    const row = rowOf(mis, '昆山正大钢铁有限公司')
    await row.getByRole('button', { name: '提醒企业' }).click()
    const dlg = dialog(page, '提醒企业更正经营大类申报')
    await expect(dlg.locator('.el-descriptions__label')).toHaveText(['企业', '申报的经营大类', '不符的地方', '已提醒'])
    await expect(field(dlg, '提醒方式').locator('.el-checkbox')).toHaveText(['站内信', '短信', '电话回访'])
    await expect(checkbox(dlg, '站内信')).toHaveClass(/is-checked/)
    await expect(dlg.locator('.el-dialog__body .tip-box')).toHaveText('提醒里请企业到“上架与可见性设置”自己核对经营大类。平台不代企业修改申报；企业不改，数据照常接收和聚合。')
    await checkbox(dlg, '电话回访').click()
    await dlg.getByRole('button', { name: '发送提醒' }).click()
    await expect(message(page, '已提醒企业核对经营大类申报')).toBeVisible()
    await expect(row.locator('td').nth(4)).toHaveText('1 次，最近 11-24')
    await expect(row.locator('td').nth(5)).toHaveText('已提醒')
    await expect(stat(page, '申报与上传不符').locator('.foot')).toHaveText('待跟进 1已提醒 2')
    await expect(tab(page, 'mis')).toHaveText('申报核对1')
  })

  test('记录说明：说明必填；记成“企业说明了原因”以后这一家结束跟进', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'mis').click()
    const mis = pane(page, 'mis')
    const row = rowOf(mis, '泰州华东五金有限公司')
    await row.getByRole('button', { name: '记录说明' }).click()
    const dlg = dialog(page, '记录企业的说明')
    await expect(field(dlg, '结果').locator('.el-radio')).toHaveText(['企业已更正申报', '企业说明了原因，申报不用改', '继续跟进'])
    await expect(radio(dlg, '企业说明了原因，申报不用改')).toHaveClass(/is-checked/)
    await expect(dlg.getByRole('button', { name: '保存' })).toBeDisabled()
    await dlg.locator('textarea').fill('管材业务今年暂停，明年恢复')
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(message(page, '已记录')).toBeVisible()
    await expect(row.locator('td').nth(5)).toHaveText('已说明管材业务今年暂停，明年恢复')
    await expect(row.locator('td').nth(6)).toHaveText('—')
    await expect(stat(page, '申报与上传不符').locator('.value')).toHaveText('2家')
  })

  test('调整核对参数：后端登记成不须复核、原型要求须另一人复核，没有定以前灰着，点了不开弹窗', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'mis').click()
    const edit = pane(page, 'mis').locator('[data-role=edit-check]')
    await expect(edit).toHaveText('调整核对参数')
    await expect(edit).toHaveClass(/link-off/)
    await expect(edit).toHaveAttribute('title', /要不要复核等业务方确认/)
    await edit.click()
    await expect(page.locator('.el-dialog:visible')).toHaveCount(0)
  })
})

test.describe('非钢材下游准入与申报核对 · 非钢材规模档', () => {
  test('调整档位：三个分界值、生效日期、原因；提交以后待复核，自己可以撤回，撤回以前不能再调整', async ({ page, shell }) => {
    await openPage(page, shell)
    await openBand(page)
    await band(page).getByRole('button', { name: '调整档位' }).click()
    const dlg = dialog(page, '调整非钢材规模档')
    await expect(dlg.locator('.op-desc')).toHaveText('四档由三个分界值决定，单位是万元（年销售额）。')
    await expect(dlg.locator('.el-form-item__label')).toHaveText(['第 1、2 档的分界', '第 2、3 档的分界', '第 3、4 档的分界', '生效日期', '原因'])
    await expect(field(dlg, '生效日期').locator('input')).toHaveValue('2026-12-01')
    await expect(dlg.getByRole('button', { name: '提交复核' })).toBeDisabled()
    await dlg.locator('textarea').fill('第 1 档企业占比过高，区分度不够')

    /* 没有改、不是从小到大的不提交 */
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(message(page, '分界值没有改')).toBeVisible()
    const cut = (i: number): Locator => dlg.locator('.el-input-number input').nth(i)
    await cut(0).fill('3000')
    await cut(0).blur()
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(message(page, '三个分界值要从小到大')).toBeVisible()

    for (const [i, v] of [[0, '300'], [1, '1000'], [2, '5000']] as const) {
      await cut(i).fill(v)
      await cut(i).blur()
    }
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(message(page, '档位调整已提交复核')).toBeVisible()
    await expect(dlg).toBeHidden()
    await expect(pending(page)).toHaveText(`待复核的调整：${BANDS_NEXT}，2026-12-01 生效（提交人 ${ME}）。 撤回`)
    /* 现行的档位没有变 */
    await expect(band(page).locator('.band-row .box b').first()).toHaveText('500 万元以下')
    const edit = band(page).getByRole('button', { name: '调整档位' })
    await expect(edit).toBeDisabled()
    await expect(edit).toHaveAttribute('title', '已有一条在途的调整，处理完才能再提交')
    /* 提交人自己不能复核 */
    await expect(pending(page).locator('a')).toHaveText(['撤回'])

    await pending(page).locator('a', { hasText: '撤回' }).click()
    await expect(message(page, '已撤回档位调整')).toBeVisible()
    await expect(pending(page)).toHaveCount(0)
    await expect(edit).toBeEnabled()
  })

  test('别人提交的调整：复核通过以后等生效日期，写明提交人和复核人；生效前撤销只是申请，申请以后是撤销待复核，自己不能复核', async ({ page, shell }) => {
    await openPage(page, shell)
    await seedBandChange(page, OTHER)
    await openBand(page)
    await expect(pending(page)).toHaveText(`待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}）。 复核通过 驳回`)

    await pending(page).locator('a', { hasText: '复核通过' }).click()
    const approve = dialog(page, '复核通过')
    await expect(approve.locator('.el-descriptions__label')).toHaveText(['变更', '改成', '生效', '提交', '原因'])
    await expect(info(approve, '改成')).toHaveText(BANDS_NEXT)
    await expect(info(approve, '生效')).toHaveText('2026-12-24 生效')
    await expect(approve.locator('.el-dialog__body .tip-box')).toHaveText('复核通过后等到生效日期启用，生效前可以撤销。复核须由提交人以外的另一人完成。')
    await approve.getByRole('button', { name: '复核通过' }).click()
    await expect(message(page, '复核通过，新档位将按生效日期启用')).toBeVisible()
    await expect(pending(page)).toHaveText(`待生效的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。 申请撤销`)
    await expect(band(page).locator('.band-row .box b').first()).toHaveText('500 万元以下')

    await pending(page).locator('a', { hasText: '申请撤销' }).click()
    const cancel = dialog(page, '申请生效前撤销')
    await expect(cancel.locator('.el-dialog__body .tip-box')).toHaveText('另一人复核通过才算撤销，复核以前仍按原定时间生效。撤销以后这条变更作废，现行的取值不变。')
    await expect(cancel.getByRole('button', { name: '申请撤销' })).toBeDisabled()
    await expect(cancel.locator('.el-dialog__footer')).toContainText('请填写：撤销原因')
    await cancel.locator('textarea').fill('分界值还要再核一遍，先撤销。')
    await cancel.getByRole('button', { name: '申请撤销' }).click()
    await expect(message(page, '已申请撤销，等另一人复核；复核以前仍按原定时间生效')).toBeVisible()
    await expect(cancel).toBeHidden()
    /* 只是申请：变更还在途，现行的档位没有变；申请人自己没有复核的操作，也不能再提交新的调整 */
    await expect(pending(page)).toHaveText(`撤销待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。${ME} 已申请撤销，等另一人复核；复核以前仍按原定时间生效。`)
    await expect(pending(page).locator('a')).toHaveCount(0)
    await expect(band(page).locator('.band-row .box b')).toHaveText(['500 万元以下', '500–2000 万元', '2000 万–1 亿元', '1 亿元以上'])
    const edit = band(page).getByRole('button', { name: '调整档位' })
    await expect(edit).toBeDisabled()
    await expect(edit).toHaveAttribute('title', '已有一条在途的调整，它的撤销申请在等另一人复核，撤销复核通过以后才能再提交')
  })

  test('别人申请的撤销：复核通过撤销以后变更才算撤销，现行的档位不变，可以重新调整', async ({ page, shell }) => {
    await openPage(page, shell)
    await seedBandCancelRequest(page, OTHER)
    await openBand(page)
    await expect(pending(page)).toHaveText(`撤销待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。${OTHER} 已申请撤销，等另一人复核；复核以前仍按原定时间生效。 复核通过撤销 驳回撤销`)
    await expect(band(page).getByRole('button', { name: '调整档位' })).toBeDisabled()

    await pending(page).locator('a', { hasText: '复核通过撤销' }).click()
    const dlg = dialog(page, '复核通过撤销')
    await expect(dlg.locator('.el-descriptions__label')).toHaveText(['变更', '改成', '生效', '提交', '原因', '申请撤销', '撤销原因'])
    await expect(info(dlg, '申请撤销')).toHaveText(`${OTHER} · 2026-11-24 14:30`)
    await expect(info(dlg, '撤销原因')).toHaveText('分界值还要再核一遍，先撤销。')
    await expect(dlg.locator('.el-dialog__body .tip-box')).toHaveText('复核通过以后这条变更作废，现行的取值不变。复核须由申请撤销的人以外的另一人完成。')
    /* 复核意见可不填 */
    await dlg.getByRole('button', { name: '复核通过撤销' }).click()
    await expect(message(page, '已复核通过撤销，现行的取值不变')).toBeVisible()
    await expect(pending(page)).toHaveCount(0)
    await expect(band(page).locator('.band-row .box b')).toHaveText(['500 万元以下', '500–2000 万元', '2000 万–1 亿元', '1 亿元以上'])
    await expect(band(page).locator('[data-role=band-history] tbody tr')).toHaveCount(1)
    await expect(band(page).getByRole('button', { name: '调整档位' })).toBeEnabled()
  })

  test('别人申请的撤销：驳回撤销意见必填；驳回以后回到待生效，仍按原定时间生效，还是不能再调整', async ({ page, shell }) => {
    await openPage(page, shell)
    await seedBandCancelRequest(page, OTHER)
    await openBand(page)
    await pending(page).locator('a', { hasText: '驳回撤销' }).click()
    const dlg = dialog(page, '驳回撤销')
    await expect(dlg.locator('.el-dialog__body .tip-box')).toHaveText('驳回以后这条变更回到待生效，仍按原定时间生效；以后可以再次申请撤销。')
    await expect(dlg.getByRole('button', { name: '驳回撤销' })).toBeDisabled()
    await expect(dlg.locator('.el-dialog__footer')).toContainText('请填写：驳回意见')
    await dlg.locator('textarea').fill('新档位已经和业务方对过，按原定时间生效。')
    await dlg.getByRole('button', { name: '驳回撤销' }).click()
    await expect(message(page, '已驳回撤销，变更仍按原定时间生效')).toBeVisible()
    await expect(pending(page)).toHaveText(`待生效的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}，复核人 ${ME}）。撤销申请已被 ${ME} 驳回，仍按原定时间生效。 申请撤销`)
    const edit = band(page).getByRole('button', { name: '调整档位' })
    await expect(edit).toBeDisabled()
    await expect(edit).toHaveAttribute('title', '已有一条在途的调整，处理完才能再提交')
  })

  test('驳回别人提交的调整：意见必填；驳回以后可以重新调整', async ({ page, shell }) => {
    await openPage(page, shell)
    await seedBandChange(page, OTHER)
    await openBand(page)
    await pending(page).locator('a', { hasText: '驳回' }).click()
    const dlg = dialog(page, '驳回变更')
    await expect(dlg.getByRole('button', { name: '驳回' })).toBeDisabled()
    await expect(dlg.locator('.el-dialog__footer')).toContainText('请填写：驳回意见')
    await dlg.locator('textarea').fill('分界值的依据不充分。')
    await dlg.getByRole('button', { name: '驳回' }).click()
    await expect(message(page, '已驳回')).toBeVisible()
    await expect(pending(page)).toHaveCount(0)
    await expect(band(page).getByRole('button', { name: '调整档位' })).toBeEnabled()
  })
})

test.describe('非钢材下游准入与申报核对 · 别的角色和几种状态', () => {
  test('超级管理员可以操作', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await expect(rowsOf(pane(page, 'app')).locator('td:nth-child(8)')).toHaveText(['审核', '审核', '审核', '审核', '查看', '查看'])
    await tab(page, 'mis').click()
    await expect(rowsOf(pane(page, 'mis')).first().getByRole('button')).toHaveText(['提醒企业', '记录说明'])
    await openBand(page)
    await expect(band(page).getByRole('button', { name: '调整档位' })).toBeEnabled()
  })

  for (const role of ['OP_MASTER', 'OP_QUALITY'] as const) {
    test(`${role} 只能看：没有审核、通知、提醒、调整这些操作`, async ({ page, shell }) => {
      await openPage(page, shell, role)
      await seedBandChange(page, OTHER)
      const app = pane(page, 'app')
      await expect(rowsOf(app).locator('td:nth-child(8)')).toHaveText(['查看', '查看', '查看', '查看', '查看', '查看'])
      const dlg = await openApplication(page, 2, '准入申请')
      await expect(info(dlg, '状态')).toHaveText('待审核')
      await expect(info(dlg, '现在不能通过的原因')).toHaveText('申报的经营大类都不在受理范围内；没有签署现行的《数据授权协议》')
      await expect(dlg.locator('.el-form-item')).toHaveCount(0)
      await expect(dlg.locator('.el-dialog__body .tip-box')).toHaveText('当前角色只能查看')
      await dlg.getByRole('button', { name: '关闭', exact: true }).click()

      await tab(page, 'intent').click()
      const batch = pane(page, 'intent').getByRole('button', { name: '受理范围扩大后批量通知' })
      await expect(batch).toBeDisabled()
      await expect(batch).toHaveAttribute('title', '当前角色只能查看')
      await expect(rowsOf(pane(page, 'intent')).first().locator('td').last()).toHaveText('—')

      await tab(page, 'mis').click()
      await expect(rowsOf(pane(page, 'mis')).locator('td:nth-child(7)')).toHaveText(['—', '—', '—', '—'])
      await expect(pane(page, 'mis').locator('[data-role=edit-check]')).toHaveAttribute('title', '当前角色只能查看')

      await openBand(page)
      const edit = band(page).getByRole('button', { name: '调整档位' })
      await expect(edit).toBeDisabled()
      await expect(edit).toHaveAttribute('title', '当前角色只能查看')
      await expect(pending(page)).toHaveText(`待复核的调整：${BANDS_NEXT}，2026-12-24 生效（提交人 ${OTHER}）。`)
      await expect(pending(page).locator('a')).toHaveCount(0)
    })
  }

  test('没有这个页面权限的角色直接输地址是无权限页', async ({ page, shell, context }) => {
    await openPage(page, shell)
    for (const role of ['OP_AUDITOR', 'OP_FINANCE'] as const) {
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
    }
  })

  test('加载中：数据回来以前列表显示加载中，指标卡写“—”，不显示“还没有准入申请”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { delay: 1500 })
    const app = pane(page, 'app')
    await expect(app.locator('.el-loading-mask')).toBeVisible()
    await expect(app).not.toContainText('还没有准入申请')
    await expect(stat(page, '待审核的准入申请').locator('.value')).toHaveText('—家')
    await expect(stat(page, '申报与上传不符').locator('.value')).toHaveText('—家')
    await expect(rowsOf(app)).toHaveCount(6)
    await expect(app.locator('.el-loading-mask')).toHaveCount(0)
    await expect(stat(page, '待审核的准入申请').locator('.value')).toHaveText('4家')
  })

  test('出错：统一提示出错，各个区块各自说明没有取到并给“重新加载”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    const app = pane(page, 'app')
    await expect(app.locator('.el-table__empty-block')).toHaveText('准入申请没有取到')
    await expect(app.locator('.more-note')).toContainText('准入申请没有取到，请稍后重试。')
    await expect(app.getByRole('button', { name: '重新加载' })).toBeVisible()
    await expect(stat(page, '待审核的准入申请').locator('.value')).toHaveText('—家')
    await expect(stat(page, '登记意向').locator('.value')).toHaveText('—家')
    await expect(stat(page, '申报与上传不符').locator('.value')).toHaveText('—家')
    await expect(page.locator('.el-tabs__item')).toHaveText(['准入审核', '意向登记', '申报核对', '按大类统计', '非钢材规模档'])
    await tab(page, 'intent').click()
    await expect(pane(page, 'intent').locator('.more-note')).toContainText('意向没有取到，请稍后重试。')
    await tab(page, 'mis').click()
    await expect(pane(page, 'mis').locator('.more-note')).toContainText('核对结果没有取到，请稍后重试。')
    await expect(pane(page, 'mis').locator('[data-role=check-rule]')).toContainText('连续 — 个月上传了没有申报的大类（占比不低于 —%）')
    await expect(pane(page, 'mis').locator('[data-role=edit-check]')).toHaveCount(0)
    await tab(page, 'band').click()
    await expect(band(page).locator('.empty-block')).toContainText('非钢材规模档没有取到，请稍后重试。')
    await expect(band(page).getByRole('button', { name: '重新加载' })).toBeVisible()
  })

  test('写操作被后端拒绝（没有权限）：提示，弹窗留着，状态没有变', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { fault: { code: 1102, operationId: 'reviewAdminAdmission' } })
    const dlg = await openApplication(page, 0, '准入审核')
    await field(dlg, '说明').locator('textarea').fill('不该成功的通过')
    await dlg.getByRole('button', { name: '提交结论' }).click()
    await expect(page.locator('.el-message').first()).toContainText('没有权限')
    await expect(dlg).toBeVisible()
    await expect(field(dlg, '说明').locator('textarea')).toHaveValue('不该成功的通过')
    await expectPath(page, PATH)
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(rowsOf(pane(page, 'app')).nth(0).locator('td').nth(6)).toHaveText('待审核')
  })
})
