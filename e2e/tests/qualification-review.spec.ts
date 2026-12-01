/* PG-O03 厂家资格审核（运营后台）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据放在浏览器内存里，每个用例打开页面时都是初始的样子；示例数据的“今天”是 2026-11-24，
 * 所以把浏览器的钟也定在这一天（等待时长、有效期的起步值是拿现在的时间算的）。
 * 这里按 docs/prd/07-page-specs.md PG-O03 的页签和“主要操作”逐个走一遍，再看别的角色、加载中、出错几种状态。
 * mock 里登录的人固定是“林若彤”，示例里别人初审过的申请由她复核；她自己初审的申请她复核不了（后端按账号拦）。
 * 对着真实接口的用例在 live/qualification-review.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test, type Shell } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('admin', 'qualification-review')
const NOW = '2026-11-24T10:00:00+08:00'
const ME = '林若彤'
const OTHER = '赵启明'
const FIRST = '佛山安信供应链管理有限公司'
const CHANGE = '潍坊海纳钢铁贸易有限公司'
const NON_STEEL = '南京凯达供应链管理有限公司'
const SECOND = '苏州博远钢铁贸易有限公司'
const EXPIRING = '合肥盛达物贸有限公司'
const SUSPENDED = '杭州鼎力钢铁贸易有限公司'

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: Shell, role: RoleCode = 'OP_OPERATOR', mock: MockSettings = {}): Promise<void> {
  await shell.signInAs({ portal: 'admin', role })
  if (mock.fault || mock.delay) {
    await page.addInitScript(
      ([settings]) => {
        if (window.sessionStorage.getItem('e2e-qr-seeded')) return
        window.sessionStorage.setItem('e2e-qr-seeded', '1')
        /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
        window.localStorage.setItem('stp-mock', settings)
      },
      [JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 })] as const,
    )
  }
  await page.clock.setFixedTime(new Date(NOW))
  /* “查看”证明材料会开一个新窗口（mock 给的地址没有真文件），开了就关 */
  page.on('popup', (popup) => void popup.close())
  await page.goto(PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('厂家资格审核')
}

type TabName = 'queue' | 'exp' | 'stat' | 'cfg'
const tab = (page: Page, name: TabName): Locator => page.locator(`#tab-${name}`)
const pane = (page: Page, name: TabName): Locator => page.locator(`#pane-${name}`)
const stat = (page: Page, label: string): Locator => page.locator('.grid.c5 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const rowsOf = (root: Locator): Locator => root.locator('.el-table__body tr.el-table__row')
const rowOf = (root: Locator, name: string): Locator => rowsOf(root).filter({ has: root.page().locator(`td b:text-is("${name}")`) })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const message = (page: Page, text: string): Locator => page.locator('.el-message', { hasText: text })
const records = (page: Page): Locator => page.locator('[data-role=records]')
const radio = (root: Locator, label: string): Locator => root.locator('.el-radio-button, .el-radio').filter({ hasText: new RegExp(`^${label}$`) })

async function openApplication(page: Page, name: string, title: string): Promise<Locator> {
  await rowOf(pane(page, 'queue'), name).first().locator('td').last().getByRole('button').click()
  const dlg = dialog(page, `${title} · ${name}`)
  await expect(dlg.locator('.sec-title').first()).toBeVisible()
  return dlg
}

/** 初审弹窗里把材料逐份看了给“相符”、四项都选第一个、申报的大类都选“登记” */
async function fillFirstReview(dlg: Locator): Promise<void> {
  const mats = dlg.locator('[data-role=mat]')
  for (let i = 0; i < (await mats.count()); i++) {
    await mats.nth(i).getByRole('button', { name: '查看' }).click()
    await expect(mats.nth(i).getByRole('button', { name: '已查看' })).toBeVisible()
    await radio(mats.nth(i), '相符').click()
  }
  const checks = dlg.locator('[data-role=check]')
  for (let i = 0; i < (await checks.count()); i++) await checks.nth(i).locator('.el-radio-button').first().click()
  const cats = dlg.locator('[data-role=cat]')
  for (let i = 0; i < (await cats.count()); i++) {
    const register = radio(cats.nth(i), '登记')
    if (await register.count()) await register.click()
  }
}

async function pickOption(page: Page, select: Locator, label: string | RegExp): Promise<void> {
  await select.click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: label }).click()
  await expect(page.locator('.el-select-dropdown:visible')).toHaveCount(0)
}

/** 点下拉框里的清除按钮（鼠标停上去才出现） */
async function clearSelect(select: Locator): Promise<void> {
  await select.hover()
  await select.locator('.el-select__clear').click()
}

test.describe('厂家资格审核 · 页面的区块', () => {
  test('标题区、提醒条、五张指标卡、四个页签、资格申请的筛选栏和列表、操作记录', async ({ page, shell }) => {
    await openPage(page, shell)

    await expect(page.locator('.stp-page-head p')).toHaveText(
      '审核企业的厂家资格申请：逐个大类核实是否自产并记录自产的品名、品牌是否归其所有、是否有集团关联企业。初审和复核由两人完成；通过后登记资格品类、把品牌关联到购买主体，并设有效期。登记的资格品类就是这家厂家的可见范围。',
    )
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['可见范围管理', '企业管理'])
    /* 原型演示用的“当前操作人”不做：操作人就是登录的人 */
    await expect(page.locator('.stp-page-head')).not.toContainText('当前操作人')
    await expect(page.locator('.stp-content > .el-alert')).toContainText('登记的资格品类就是可见范围。')

    await expect(page.locator('.grid.c5 > .stat .label')).toHaveText(['待初审', '待复核', '60 天内到期', '已取得资格的厂家', '近 90 天通过率'])
    await expect(stat(page, '待初审').locator('.value')).toHaveText('3项')
    await expect(stat(page, '待初审').locator('.foot')).toHaveText('最早一项已等待 24 小时')
    await expect(stat(page, '待复核').locator('.value')).toHaveText('1项')
    await expect(stat(page, '60 天内到期').locator('.foot')).toHaveText('已发起复核 0')
    await expect(stat(page, '已取得资格的厂家').locator('.value')).toHaveText('3家')
    await expect(stat(page, '近 90 天通过率').locator('.value')).toHaveText('50.0%')

    await expect(page.locator('.el-tabs__item')).toHaveText(['资格申请 4', '到期复核与资格状态', '按资格品类统计', '材料清单配置'])
    await expect(tab(page, 'queue')).toHaveClass(/is-active/)

    const queue = pane(page, 'queue')
    await expect(queue.locator('.el-table__header th')).toHaveText(['申请企业', '申报的资格品类', '申报的品牌', '提交时间', '系统提示', '状态', '操作'])
    await expect(rowsOf(queue)).toHaveCount(10)
    await expect(rowsOf(queue).first().locator('td')).toHaveText([`${FIRST}QA202611240001 · 首次申请`, '建筑钢材热轧板卷', '佛山', '2026-11-24 09:30已等待 0 小时', '—', '待初审', '初审'])
    await expect(rowOf(queue, CHANGE).first().locator('td').nth(1)).toHaveText('中厚板在已登记的资格大类之外，申请增加')
    await expect(queue.locator('.ex-tag')).toHaveText('认定口径待业务方确认')

    await expect(records(page).locator('.card-title')).toHaveText('操作记录审核结论和依据留痕')
    await expect(records(page).locator('.el-table__header th')).toHaveText(['时间', '操作人', '对象', '操作与依据'])
    await expect(rowsOf(records(page))).toHaveCount(20)
    await records(page).getByRole('button', { name: '加载更多' }).click()
    await expect(rowsOf(records(page))).toHaveCount(22)
  })

  test('标题区的两个按钮去可见范围管理、企业管理', async ({ page, shell }) => {
    await openPage(page, shell)
    await page.locator('.stp-page-head').getByRole('button', { name: '企业管理' }).click()
    await expectPath(page, pagePath('admin', 'enterprises'))
    await page.goBack()
    await page.locator('.stp-page-head').getByRole('button', { name: '可见范围管理' }).click()
    await expectPath(page, pagePath('admin', 'scope'))
  })

  test('资格申请的四个筛选', async ({ page, shell }) => {
    await openPage(page, shell)
    const queue = pane(page, 'queue')
    const selects = queue.locator('.filter-bar .el-select')

    await selects.nth(0).click()
    const options = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
    await expect(options).toHaveText(['待初审', '待复核', '已通过', '已驳回', '待补充'])
    await options.filter({ hasText: '待复核' }).click()
    await expect(rowsOf(queue).locator('td b')).toHaveText([SECOND])
    await clearSelect(selects.nth(0))
    await expect(rowsOf(queue)).toHaveCount(10)

    await selects.nth(1).click()
    await expect(options).toHaveText(['首次申请', '资格变更', '到期复核'])
    await options.filter({ hasText: '资格变更' }).click()
    await expect(rowsOf(queue).locator('td b')).toHaveText([CHANGE])
    await clearSelect(selects.nth(1))
    await expect(rowsOf(queue)).toHaveCount(10)

    await pickOption(page, selects.nth(2), /^非钢材$/)
    await expect(rowsOf(queue)).toHaveCount(2)
    await expect(rowsOf(queue).first().locator('.unit-pill.ns')).toHaveText('配套辅材')
    await clearSelect(selects.nth(2))
    await expect(rowsOf(queue)).toHaveCount(10)

    await queue.getByPlaceholder('企业名称').fill('苏州')
    await expect(rowsOf(queue).locator('td b')).toHaveText([SECOND])
    await queue.getByPlaceholder('企业名称').fill('没有这家企业')
    await expect(queue.locator('.el-table__empty-block')).toHaveText('没有符合条件的申请，请调整筛选条件')
  })
})

test.describe('厂家资格审核 · 初审和复核', () => {
  test('初审通过：逐份看材料、四项审核内容、逐个大类核实，都给了才能提交；提交以后转待复核', async ({ page, shell }) => {
    await openPage(page, shell)
    const dlg = await openApplication(page, FIRST, '初审')
    await expect(dlg.locator('.sec-title')).toContainText(['申报内容', '证明材料', '审核内容', '逐个大类核实', '通过后登记', '结论'])
    await expect(dlg.locator('[data-role=mat]')).toHaveCount(5)
    await expect(dlg.locator('[data-role=result] .el-radio')).toHaveText(['初审通过，转另一人复核', '驳回', '要求补充'])
    const submit = dlg.getByRole('button', { name: '提交初审结论' })
    await expect(submit).toBeDisabled()
    await expect(dlg.locator('[data-role=block]')).toHaveText('请填写结论的依据')

    await dlg.locator('textarea').fill('排污许可证登记的生产场所与申报一致')
    await expect(dlg.locator('[data-role=block]')).toHaveText('证明材料要逐项查看并给出结论')
    /* 没看过的材料不能给结论 */
    await expect(radio(dlg.locator('[data-role=mat]').first(), '相符')).toHaveClass(/is-disabled/)
    await fillFirstReview(dlg)
    await expect(dlg.locator('[data-role=scope-tip]')).toContainText('通过后的可见范围：建筑钢材、热轧板卷。这家厂家只能查看这 2 个大类的聚合数据')

    /* 热轧板卷改成不登记：这一行变灰，品名清掉，说明里多一句 */
    const coil = dlg.locator('[data-role=cat]').nth(1)
    await radio(coil, '不登记').click()
    await expect(coil).toHaveClass(/off/)
    await expect(dlg.locator('[data-role=scope-tip]')).toContainText('不登记：热轧板卷，它看不到这个大类的数据。')
    await expect(dlg.locator('[data-role=block]')).toHaveCount(0)
    await submit.click()
    await expect(message(page, '初审结论已提交，等待另一人复核')).toBeVisible()
    await expect(dlg).toBeHidden()

    const row = rowOf(pane(page, 'queue'), FIRST)
    await expect(row.locator('td').nth(5)).toHaveText(`待复核初审 ${ME}`)
    await expect(row.locator('td').last()).toHaveText('复核')
    await expect(stat(page, '待初审').locator('.value')).toHaveText('2项')
    await expect(stat(page, '待复核').locator('.value')).toHaveText('2项')
    await expect(rowsOf(records(page)).first().locator('td')).toHaveText(['2026-11-24 10:00', ME, `${FIRST} · 资格申请`, '初审通过，转复核。依据：排污许可证登记的生产场所与申报一致'])

    /* 自己初审的申请自己复核：后端拒绝，弹窗留着。页面上那句提醒是拿登录人的姓名和初审人比的，
     * 开发会话里登录人的姓名不是 mock 里的“林若彤”，这里看不到提醒（组件测试和联调用例里看） */
    const second = await openApplication(page, FIRST, '复核')
    await expect(second.locator('[data-role=first-conclusion]')).toContainText(`初审通过 ${ME} · 2026-11-24 10:00`)
    await expect(second.locator('[data-role=cat]').first().locator('.el-radio-button').first()).toHaveClass(/is-disabled/)
    await second.locator('textarea').fill('同意')
    await second.getByRole('button', { name: '提交复核结论' }).click()
    await expect(message(page, '复核人不能是初审人')).toBeVisible()
    await expect(second).toBeVisible()
  })

  test('复核通过：别人初审的申请，只写结论和依据；资格生效', async ({ page, shell }) => {
    await openPage(page, shell)
    const dlg = await openApplication(page, SECOND, '复核')
    await expect(dlg.locator('[data-role=first-conclusion]')).toHaveText(`初审通过 ${OTHER} · 2026-11-22 15:00排污许可证登记的生产场所与申报一致；商标注册人为本企业`)
    await expect(dlg.locator('[data-role=result] .el-radio')).toHaveText(['复核通过，资格生效', '退回初审', '驳回'])
    await expect(dlg.locator('.el-alert')).toHaveCount(0)
    await dlg.locator('textarea').fill('复核无异议')
    await dlg.getByRole('button', { name: '提交复核结论' }).click()
    await expect(message(page, '复核通过：资格已生效，品牌已关联到该购买主体，并通知企业')).toBeVisible()
    await expect(rowOf(pane(page, 'queue'), SECOND).locator('td').nth(5)).toHaveText(`已通过初审 ${OTHER} · 复核 ${ME}`)
    await expect(stat(page, '已取得资格的厂家').locator('.value')).toHaveText('4家')

    /* 资格生效了：“全部有效”里有它 */
    await tab(page, 'exp').click()
    await radio(pane(page, 'exp').locator('[data-role=scope]'), '全部有效').click()
    await expect(rowOf(pane(page, 'exp'), SECOND).locator('td').nth(4)).toHaveText('有效')
  })

  test('复核退回初审：申请回到待初审，再打开两个结论都在', async ({ page, shell }) => {
    await openPage(page, shell)
    const dlg = await openApplication(page, SECOND, '复核')
    await radio(dlg.locator('[data-role=result]'), '退回初审').click()
    await expect(dlg.locator('textarea')).toHaveAttribute('placeholder', '驳回或退回的原因，以及需要补充的材料（必填）')
    await dlg.locator('textarea').fill('有效期再核一下')
    await dlg.getByRole('button', { name: '提交复核结论' }).click()
    await expect(message(page, '已退回初审')).toBeVisible()
    const again = await openApplication(page, SECOND, '初审')
    await expect(again.locator('[data-role=second-conclusion]')).toHaveText(`复核退回 ${ME} · 2026-11-24 10:00有效期再核一下`)
    await expect(again.locator('[data-role=first-conclusion]')).toContainText(`初审通过 ${OTHER}`)
  })

  test('初审驳回、要求补充只要写原因；有了结论的申请只能看', async ({ page, shell }) => {
    await openPage(page, shell)
    let dlg = await openApplication(page, NON_STEEL, '初审')
    await radio(dlg.locator('[data-role=result]'), '要求补充').click()
    await expect(dlg.locator('[data-role=block]')).toHaveText('请填写原因')
    await dlg.locator('textarea').fill('请补充检验报告')
    await dlg.getByRole('button', { name: '提交初审结论' }).click()
    await expect(message(page, '已要求补充，要补充的内容已通知企业')).toBeVisible()
    await expect(rowOf(pane(page, 'queue'), NON_STEEL).locator('td').nth(5)).toHaveText(`待补充初审 ${ME}`)

    dlg = await openApplication(page, NON_STEEL, '查看')
    await expect(dlg.locator('[data-role=first-conclusion]')).toHaveClass(/orange/)
    await expect(dlg.locator('[data-role=first-conclusion]')).toContainText('初审要求补充')
    await expect(dlg.locator('[data-role=result]')).toHaveCount(0)
    await expect(dlg.locator('.el-dialog__footer button')).toHaveText(['关闭'])
    await dlg.locator('.el-dialog__footer button').click()

    dlg = await openApplication(page, FIRST, '初审')
    await radio(dlg.locator('[data-role=result]'), '驳回').click()
    await dlg.locator('textarea').fill('只做贸易，没有生产场所')
    await dlg.getByRole('button', { name: '提交初审结论' }).click()
    await expect(message(page, '已驳回，原因已通知企业')).toBeVisible()
    await expect(rowOf(pane(page, 'queue'), FIRST).locator('td').nth(5)).toHaveText(`已驳回初审 ${ME}`)
  })

  test('资格变更的申请：已登记的大类不能动，只核实新增的大类；没有品牌和有效期，不能要求补充', async ({ page, shell }) => {
    await openPage(page, shell)
    const dlg = await openApplication(page, CHANGE, '初审')
    const cats = dlg.locator('[data-role=cat]')
    await expect(cats).toHaveCount(2)
    await expect(cats.nth(0).locator('td').first()).toHaveText('热轧板卷已登记，本次不变')
    await expect(cats.nth(0).locator('td').last()).toHaveText('已登记')
    await expect(cats.nth(1).locator('td').first()).toHaveText('中厚板本次新增')
    await expect(dlg.locator('[data-role=change-tip]')).toContainText('资格变更只增加资格大类，品牌、关联企业和有效期不在这里改。')
    await expect(dlg.locator('[data-role=brand]')).toHaveCount(0)
    await expect(dlg.locator('[data-role=result] .el-radio')).toHaveText(['初审通过，转另一人复核', '驳回'])

    await fillFirstReview(dlg)
    await expect(dlg.locator('[data-role=scope-tip]')).toContainText('变更生效后的可见范围：热轧板卷、中厚板。')
    await dlg.locator('textarea').fill('质量证明书厂名为本企业')
    await dlg.getByRole('button', { name: '提交初审结论' }).click()
    await expect(message(page, '初审结论已提交，等待另一人复核')).toBeVisible()
    await expect(rowOf(pane(page, 'queue'), CHANGE).first().locator('td').nth(5)).toHaveText(`待复核初审 ${ME}`)
  })
})

test.describe('厂家资格审核 · 到期复核与资格状态', () => {
  test('发起复核以后去复核；暂停要写原因和依据', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'exp').click()
    const exp = pane(page, 'exp')
    await expect(exp.locator('.el-table__header th')).toHaveText(['厂家（购买主体）', '资格品类', '有效期至', '复核信号', '资格状态', '操作'])
    await expect(rowsOf(exp).first().locator('td')).toHaveText([`${EXPIRING}付费与在订名额 —`, '不锈钢', '2026-12-29还有 35 天', '无异常', '有效', '发起复核暂停资格'])

    await rowOf(exp, EXPIRING).getByRole('button', { name: '发起复核' }).click()
    await expect(message(page, '已发起到期复核，申请进入“资格申请”列表')).toBeVisible()
    await expect(rowOf(exp, EXPIRING).locator('td').nth(4)).toHaveText('复核中')
    await expect(stat(page, '60 天内到期').locator('.foot')).toHaveText('已发起复核 1')
    await rowOf(exp, EXPIRING).getByRole('button', { name: '去复核' }).click()
    await expect(tab(page, 'queue')).toHaveClass(/is-active/)
    const review = dialog(page, `初审 · ${EXPIRING}`)
    await expect(review.locator('.sec-title').first()).toContainText('到期复核')
    await review.getByRole('button', { name: '取消' }).click()

    await tab(page, 'exp').click()
    await rowOf(exp, EXPIRING).getByRole('button', { name: '暂停资格' }).click()
    const dlg = dialog(page, '暂停厂家资格')
    await expect(dlg.locator('.tip-box')).toHaveText('暂停后该厂家不能浏览名录、下单和查看聚合数据，可以恢复。')
    await expect(dlg.getByRole('button', { name: '确认暂停' })).toBeDisabled()
    await dlg.locator('.el-select').click()
    await expect(page.locator('.el-select-dropdown:visible .el-select-dropdown__item')).toHaveText(['材料过期', '已停产', '申报不实', '经营范围变更，不再生产', '其他'])
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: '已停产' }).click()
    await dlg.locator('textarea').fill('现场核查已停产')
    await dlg.getByRole('button', { name: '确认暂停' }).click()
    await expect(message(page, '资格已暂停，并通知企业')).toBeVisible()
    await expect(exp.locator('.el-table__empty-block')).toHaveText('没有快到期的资格')
    await radio(exp.locator('[data-role=scope]'), '已暂停').click()
    await expect(rowOf(exp, EXPIRING).locator('td').nth(4)).toHaveText('已暂停2026-11-24 暂停：已停产')
  })

  test('已暂停的可以恢复（要写依据）、可以提出撤销（另一人确认以后才生效）', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'exp').click()
    const exp = pane(page, 'exp')
    await radio(exp.locator('[data-role=scope]'), '已暂停').click()
    const row = rowOf(exp, SUSPENDED)
    await expect(row.locator('td').nth(4)).toHaveText('已暂停2026-11-21 暂停：经营范围变更，不再生产')

    await row.getByRole('button', { name: '撤销资格' }).click()
    const revoke = dialog(page, '撤销厂家资格')
    await expect(revoke.locator('.tip-box')).toHaveText('撤销后停止访问数据，须重新申请资格；撤销须另一人复核后生效，已付费用的处理按退款规则另行确定。')
    await revoke.locator('textarea').fill('限期内没有补充材料')
    await revoke.getByRole('button', { name: '确认撤销' }).click()
    await expect(message(page, '已提交撤销，须另一人复核后生效')).toBeVisible()
    await expect(row.locator('td').nth(4)).toHaveText(`撤销待复核${ME} 提交撤销，待另一人复核`)
    await expect(row.locator('td').last()).toHaveText('确认撤销不同意')

    /* 提出的人自己确认，后端拒绝 */
    await row.getByRole('button', { name: '确认撤销' }).click()
    const confirm = dialog(page, '确认撤销厂家资格')
    await expect(confirm.locator('.el-descriptions')).toContainText(`${ME} · 2026-11-24 10:00`)
    await confirm.getByRole('button', { name: '确认撤销' }).click()
    await expect(message(page, '撤销须由提出的人以外的另一人确认')).toBeVisible()
    await expect(confirm).toBeVisible()
    await confirm.getByRole('button', { name: '取消' }).click()
  })

  test('恢复已暂停的资格', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'exp').click()
    const exp = pane(page, 'exp')
    await radio(exp.locator('[data-role=scope]'), '已暂停').click()
    await rowOf(exp, SUSPENDED).getByRole('button', { name: '恢复' }).click()
    const dlg = dialog(page, '恢复厂家资格')
    await expect(dlg.getByRole('button', { name: '确认恢复' })).toBeDisabled()
    await dlg.locator('textarea').fill('已补交新的营业执照，经营范围含制造')
    await dlg.getByRole('button', { name: '确认恢复' }).click()
    await expect(message(page, '资格已恢复')).toBeVisible()
    await expect(exp.locator('.el-table__empty-block')).toHaveText('这一部分没有资格')
    await radio(exp.locator('[data-role=scope]'), '全部有效').click()
    await expect(rowOf(exp, SUSPENDED).locator('td').nth(4)).toHaveText('有效')
    await expect(rowsOf(records(page)).first().locator('td').nth(3)).toHaveText('恢复资格。依据：已补交新的营业执照，经营范围含制造')
  })
})

test.describe('厂家资格审核 · 统计和材料清单', () => {
  test('按资格品类统计：每个大类一行加两行小计、一行合计，没有接口的写“—”', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'stat').click()
    const statPane = pane(page, 'stat')
    await expect(statPane.locator('.plain-table th')).toHaveText(['资格品类', '计量', '申请量', '通过', '驳回', '在审', '通过率', '平均在审时长', '取得资格的厂家', '驳回的主要原因'])
    await expect(statPane.locator('.plain-table tbody tr')).toHaveCount(12)
    await expect(statPane.locator('.plain-table tbody tr').nth(5).locator('td')).toHaveText(['型钢', '吨位', '2', '1', '1', '0', '50.0%', '7.5 小时', '1', '—'])
    await expect(statPane.locator('.plain-table tbody tr.total td:first-child')).toHaveText(['钢材小计', '非钢材小计', '合计'])
    await expect(statPane.locator('.plain-table tbody tr').last().locator('td')).toHaveText(['合计', '', '—', '—', '—', '—', '—', '—', '—', '—'])
    await expect(statPane).toContainText('“驳回的主要原因”现在没有接口')
    await expect(statPane).toContainText('“合计”一行（按申请份数去重）现在没有接口')
  })

  test('材料清单配置：停用、编辑、增加', async ({ page, shell }) => {
    await openPage(page, shell)
    await tab(page, 'cfg').click()
    const cfg = pane(page, 'cfg')
    const items = cfg.locator('[data-role=item]')
    await expect(cfg.locator('.cfg-li.hd span')).toHaveText(['适用品类', '材料与核对要点', '要求', '启用', '操作'])
    await expect(items).toHaveCount(8)

    await items.nth(2).locator('.el-switch').click()
    await expect(message(page, '已停用“工业产品生产许可证”，新提交的申请不再要求这项材料')).toBeVisible()
    await expect(items.nth(2).locator('.el-switch')).not.toHaveClass(/is-checked/)
    /* 钢材各大类只剩这一项启用的，不能停 */
    await items.nth(6).locator('.el-switch').click()
    await expect(message(page, '至少要留一项启用的材料')).toBeVisible()
    await expect(items.nth(6).locator('.el-switch')).toHaveClass(/is-checked/)

    await items.nth(0).getByRole('button', { name: '编辑' }).click()
    const edit = dialog(page, '编辑材料')
    await expect(edit.locator('.el-form-item__label')).toHaveText(['适用品类', '材料名称', '核对要点', '要求'])
    await edit.locator('input.el-input__inner').fill('营业执照（副本）')
    await edit.getByRole('button', { name: '保存' }).click()
    await expect(message(page, '材料已修改，对以后提交的申请生效')).toBeVisible()
    await expect(items.nth(0).locator('b')).toHaveText('营业执照（副本）')

    await cfg.getByRole('button', { name: '增加材料' }).click()
    const add = dialog(page, '增加材料')
    await expect(add.getByRole('button', { name: '保存' })).toBeDisabled()
    await add.locator('input.el-input__inner').first().fill('安全生产许可证')
    await add.locator('.el-radio', { hasText: '同组任选其一' }).click()
    await expect(add.getByRole('button', { name: '保存' })).toBeDisabled()
    await add.locator('[data-role=group] .el-select').click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: '生产能力的证明' }).click()
    await add.getByRole('button', { name: '保存' }).click()
    await expect(message(page, '材料已增加，对以后提交的申请生效')).toBeVisible()
    await expect(items).toHaveCount(9)
    await expect(items.nth(8).locator('span').nth(2)).toHaveText('同组任选其一生产能力的证明')
  })
})

test.describe('厂家资格审核 · 别的角色和几种状态', () => {
  test('超级管理员可以操作；没有这个页面权限的角色直接输地址是无权限页', async ({ page, shell, context }) => {
    await openPage(page, shell, 'OP_SUPER')
    await expect(rowOf(pane(page, 'queue'), FIRST).locator('td').last()).toHaveText('初审')
    await tab(page, 'cfg').click()
    await expect(pane(page, 'cfg').getByRole('button', { name: '增加材料' })).toBeVisible()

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
    }
  })

  test('加载中：数据回来以前列表显示加载中，指标卡写“—”，不显示“还没有申请”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { delay: 1500 })
    const queue = pane(page, 'queue')
    await expect(queue.locator('.el-loading-mask')).toBeVisible()
    await expect(queue).not.toContainText('还没有厂家资格申请')
    await expect(stat(page, '待初审').locator('.value')).toHaveText('—项')
    await expect(rowsOf(queue)).toHaveCount(10)
    await expect(queue.locator('.el-loading-mask')).toHaveCount(0)
    await expect(stat(page, '待初审').locator('.value')).toHaveText('3项')
  })

  test('出错：统一提示出错，各个区块各自说明没有取到并给“重新加载”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    const queue = pane(page, 'queue')
    await expect(queue.locator('.el-table__empty-block')).toContainText('申请列表没有取到，请稍后重试。')
    await expect(queue.getByRole('button', { name: '重新加载' })).toBeVisible()
    await expect(stat(page, '待初审').locator('.value')).toHaveText('—项')
    await expect(stat(page, '近 — 天通过率').locator('.value')).toHaveText('—%')
    await expect(records(page).locator('.el-table__empty-block')).toContainText('操作记录没有取到，请稍后重试。')
    await tab(page, 'exp').click()
    await expect(pane(page, 'exp').locator('.el-table__empty-block')).toContainText('资格列表没有取到，请稍后重试。')
    await tab(page, 'stat').click()
    await expect(pane(page, 'stat')).toContainText('统计没有取到，请稍后重试。')
    await tab(page, 'cfg').click()
    await expect(pane(page, 'cfg').locator('[data-role=empty]')).toContainText('材料清单没有取到，请稍后重试。')
  })

  test('写操作被后端拒绝（没有权限）：提示，弹窗留着，状态没有变', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR', { fault: { code: 1102, operationId: 'firstReviewAdminQualificationApplication' } })
    const dlg = await openApplication(page, NON_STEEL, '初审')
    await radio(dlg.locator('[data-role=result]'), '驳回').click()
    await dlg.locator('textarea').fill('不该成功的驳回')
    await dlg.getByRole('button', { name: '提交初审结论' }).click()
    await expect(page.locator('.el-message').first()).toContainText('没有权限')
    await expect(dlg).toBeVisible()
    await expect(dlg.locator('textarea')).toHaveValue('不该成功的驳回')
    await expectPath(page, PATH)
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(rowOf(pane(page, 'queue'), NON_STEEL).locator('td').nth(5)).toHaveText('待初审')
  })
})
