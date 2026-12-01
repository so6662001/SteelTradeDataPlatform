/* PG-O11 防反推参数（运营后台）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据是原型页面上的那些：登录的人是林若彤，待复核的那一条是吴靖提交的；改过的数据放在浏览器内存里，
 * 每个用例打开页面时都是原型的样子。这里按 docs/prd/07-page-specs.md PG-O11 的“主要操作”逐个走一遍，
 * 再看没有权限、加载中、出错几种状态。“复核通过后即生效”只在这里和组件测试里走（mock），真库上不走。
 * 对着真实接口的用例在 live/privacy-params.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('admin', 'privacy-params')

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: { signInAs(id: { portal: 'admin'; role: RoleCode }): Promise<void> }, role: RoleCode, mock: MockSettings = {}): Promise<void> {
  await shell.signInAs({ portal: 'admin', role })
  await page.addInitScript(
    ([settings]) => {
      if (window.sessionStorage.getItem('e2e-params-seeded')) return
      window.sessionStorage.setItem('e2e-params-seeded', '1')
      /* 参数中心的 mock 按“mock 的会话”判断是不是运营后台的人 */
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
      /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
      if (settings) window.localStorage.setItem('stp-mock', settings)
    },
    [mock.fault || mock.delay ? JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 }) : ''] as const,
  )
  await page.goto(PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('防反推参数')
}

const stat = (page: Page, label: string): Locator => page.locator('.grid.c4 > .stat').filter({ has: page.locator('.label', { hasText: label }) })
const tab = (page: Page, name: string): Locator => page.locator('.stp-content .el-tabs__item', { hasText: name })
const table = (page: Page, name: string): Locator => page.locator(`.stp-content [data-table="${name}"]`)
const tableRows = (page: Page, name: string): Locator => table(page, name).locator('.el-table__body tr.el-table__row')
const paramRow = (page: Page, name: string): Locator => page.locator('#pane-params .el-table__body tr.el-table__row').filter({ has: page.locator(`.p-name b:text-is("${name}")`) })
const pendingRow = (page: Page, name: string): Locator => tableRows(page, 'pending').filter({ hasText: name })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const box = (page: Page): Locator => page.locator('.el-message-box:visible')
const lastMessage = (page: Page): Locator => page.locator('.el-message').last()

/** 数字输入框里填一个数（先清掉再填，失去焦点以后才算数） */
async function fillNumber(input: Locator, value: number): Promise<void> {
  await input.fill(String(value))
  await input.blur()
}

test.describe('防反推参数 · 超级管理员', () => {
  test('页面的区块齐全：两个按钮、四张指标卡、五个页签、两组参数表和分品类披露粒度', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')

    /* 原型右上角切换操作人的下拉是演示用的，不做 */
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['参数变更公告预览', '执行全部用例'])
    await expect(page.locator('.stp-page-head .actions button').nth(1)).toBeDisabled()
    await expect(page.locator('.grid.c4 > .stat .label')).toHaveText(['当前生效参数版本', '待复核变更', '反推测试用例集', /^全平台屏蔽率（近 30 日，量指标）/])
    await expect(stat(page, '当前生效参数版本').locator('.value')).toHaveText('V1.3')
    await expect(stat(page, '当前生效参数版本').locator('.foot')).toHaveText('共 23 项参数全部等于建议默认值')
    await expect(stat(page, '待复核变更').locator('.value')).toHaveText('1项')
    /* 现在没有接口的数：不写 0，写“—” */
    await expect(stat(page, '反推测试用例集').locator('.value')).toHaveText('— / —通过')
    await expect(stat(page, '全平台屏蔽率').locator('.value')).toHaveText('—%')
    await expect(page.locator('.stp-content .stat-note')).toContainText('现在没有接口')

    await expect(page.locator('.stp-content .el-tabs__item')).toHaveText(['参数配置', '待复核变更1', '变更历史', '反推测试用例集', '屏蔽率监控'])
    await expect(tableRows(page, 'vol')).toHaveCount(15)
    await expect(tableRows(page, 'price')).toHaveCount(8)
    await expect(paramRow(page, '单元格最小贡献企业数').locator('.p-val')).toHaveText('5 家')
    await expect(paramRow(page, '价格最细时间粒度与延迟')).toContainText('有 1 项变更待复核')
    await expect(paramRow(page, '价格最细时间粒度与延迟').getByRole('button', { name: '修改' })).toBeDisabled()
    await expect(table(page, 'grain').locator('.el-table__header th')).toHaveText(['大类', '标准化深度', '最细地区粒度', '最细时间粒度', '品名以下的整周期V0.13', '规格段下钻', '上游下钻到未开放层级时', '近 30 日量指标屏蔽率'])
    await expect(tableRows(page, 'grain').first()).toContainText('整旬，不能配到日')

    await tab(page, '变更历史').click()
    await expect(tableRows(page, 'history')).toHaveCount(3)
    await expect(tableRows(page, 'history').nth(2)).toContainText('已驳回')

    await tab(page, '反推测试用例集').click()
    await expect(tableRows(page, 'tests')).toHaveCount(23)
    await expect(page.locator('#pane-tests').getByRole('button', { name: '执行全部用例' })).toBeDisabled()
    await expect(page.locator('#pane-tests [data-role="tests-wait"]')).toContainText('T-M4-13')

    await stat(page, '全平台屏蔽率').click()
    await expect(tab(page, '屏蔽率监控')).toHaveClass(/is-active/)
    await expect(page.locator('#pane-mask .chart-wait').first()).toContainText('还没有接口')
    await expect(page.locator('#pane-mask canvas')).toHaveCount(0)
  })

  test('修改参数：提交复核 → 待复核里是自己的一条（通过点不了）→ 撤回', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
    const dlg = dialog(page, '修改参数：价格单元格最小有价企业数')
    await expect(dlg.locator('.el-descriptions')).toContainText('当前值8 家')

    /* 没改、没写原因都提交不了 */
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('新值与当前值相同，无需提交')
    await fillNumber(dlg.locator('[data-role="value"] input'), 9)
    await expect(dlg.locator('[data-role="dir"]')).toHaveText('收紧')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('请填写变更原因')
    await dlg.getByPlaceholder('请说明变更依据').fill('与法务意见对齐')
    await dlg.getByRole('button', { name: '提交复核' }).click()

    await expect(lastMessage(page)).toHaveText('已提交，等待另一位平台人员复核。提交人不能复核自己的申请。')
    await expect(dlg).toBeHidden()
    await expect(tab(page, '待复核变更')).toHaveClass(/is-active/)
    await expect(tableRows(page, 'pending')).toHaveCount(2)
    const mine = pendingRow(page, '价格单元格最小有价企业数')
    await expect(mine).toContainText('8 家')
    await expect(mine).toContainText('9 家')
    await expect(mine.getByRole('button', { name: '通过' })).toBeDisabled()
    await expect(mine.getByRole('button', { name: '驳回' })).toHaveCount(0)
    await expect(stat(page, '待复核变更').locator('.value')).toHaveText('2项')

    await mine.getByRole('button', { name: '撤回' }).click()
    await expect(lastMessage(page)).toHaveText('已撤回申请')
    await expect(tableRows(page, 'pending')).toHaveCount(1)
    await tab(page, '变更历史').click()
    await expect(tableRows(page, 'history').first()).toContainText('已撤回')
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' })).toBeEnabled()
    await expect(paramRow(page, '价格单元格最小有价企业数').locator('.p-val')).toHaveText('8 家')
  })

  test('放宽的变更必须提前公告；k 调大超过最小回补批量时提示用“两项一起改”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await paramRow(page, '单元格最小贡献企业数').getByRole('button', { name: '修改' }).click()
    const dlg = dialog(page, '修改参数：单元格最小贡献企业数')
    await fillNumber(dlg.locator('[data-role="value"] input'), 4)
    await expect(dlg.locator('[data-role="dir"]')).toHaveText('放宽')
    await expect(dlg.locator('.el-switch')).toHaveClass(/is-disabled/)
    await expect(dlg.locator('.el-switch')).toHaveClass(/is-checked/)
    await expect(dlg.locator('.tip-box.red')).toContainText('必须提前不少于 7 天公告全部下游企业')

    await fillNumber(dlg.locator('[data-role="value"] input'), 6)
    await expect(dlg.locator('[data-role="dir"]')).toHaveText('收紧')
    await dlg.getByPlaceholder('请说明变更依据').fill('样本变多了')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('k 不得高于最小回补批量（当前 5 家）。可以用“两项一起改”，在一张变更单里同时调大 k 和最小回补批量')
    await expect(dlg).toBeVisible()
    /* 弹窗里的入口直接换到“两项一起改” */
    await dlg.locator('.tip-box a', { hasText: '两项一起改' }).click()
    await expect(dialog(page, '两项一起改：格子阈值 k 和最小回补批量')).toBeVisible()
  })

  test('两项一起改：只用于同时调大；提交是一张变更单，待复核里一行两项；有在途的时候入口不让再进', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await page.getByRole('button', { name: '两项一起改：k 和最小回补批量' }).click()
    const dlg = dialog(page, '两项一起改：格子阈值 k 和最小回补批量')
    await dlg.getByPlaceholder('请说明变更依据').fill('样本变多了，两项一起调大')
    await fillNumber(dlg.locator('[data-role="k"] input'), 6)
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('两项一起改用于同时调大这两项。只改其中一项或要调小的，请在参数表里分别修改')
    await fillNumber(dlg.locator('[data-role="k"] input'), 7)
    await fillNumber(dlg.locator('[data-role="batch"] input'), 6)
    await expect(dlg.locator('.tip-box.red')).toHaveText('新的最小回补批量（6 家）小于新的 k（7 家），不满足“最小回补批量不得小于 k”，不能提交。')
    await fillNumber(dlg.locator('[data-role="batch"] input'), 8)
    await expect(dlg.locator('.tip-box.red')).toHaveCount(0)
    await dlg.getByRole('button', { name: '提交复核' }).click()

    await expect(lastMessage(page)).toHaveText('已提交一张变更单（两项一起改），等待另一位平台人员复核。提交人不能复核自己的申请。')
    await expect(tableRows(page, 'pending')).toHaveCount(2)
    const mine = pendingRow(page, '两项一起改：格子阈值 k、最小回补批量')
    await expect(mine).toHaveCount(1)
    await expect(mine).toContainText('一张变更单，两项同时生效')
    await expect(mine).toContainText('单元格最小贡献企业数（k）')
    await expect(mine).toContainText('7 家')
    await expect(mine).toContainText('8 家')

    await tab(page, '参数配置').click()
    await expect(paramRow(page, '单元格最小贡献企业数')).toContainText('有 1 项变更待复核')
    await expect(paramRow(page, '最小回补批量')).toContainText('有 1 项变更待复核')
    await page.getByRole('button', { name: '两项一起改：k 和最小回补批量' }).click()
    await expect(lastMessage(page)).toHaveText('k 或最小回补批量有变更待复核，复核完成后才能再提交')
    await expect(dlg).toBeHidden()

    /* 撤回是整张变更单一起 */
    await tab(page, '待复核变更').click()
    await mine.getByRole('button', { name: '撤回' }).click()
    await expect(tableRows(page, 'pending')).toHaveCount(1)
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '单元格最小贡献企业数')).not.toContainText('变更待复核')
    await expect(paramRow(page, '最小回补批量')).not.toContainText('变更待复核')
  })

  test('复核别人提交的：通过 → 变更历史里“已复核，待生效”→ 生效前撤销', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await tab(page, '待复核变更').click()
    const row = pendingRow(page, '价格最细时间粒度与延迟')
    await row.getByRole('button', { name: '通过' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('复核参数变更')
    await expect(box(page).locator('.el-message-box__message')).toHaveText('确认通过“价格最细时间粒度与延迟：日，T+1 → 日，T+3”？通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。')
    await box(page).getByRole('button', { name: '确认通过' }).click()
    await expect(lastMessage(page)).toHaveText('复核通过。将于 2026-12-01 生效，系统按期向全部下游发送公告。请回归反推测试用例集。')
    await expect(tableRows(page, 'pending')).toHaveCount(0)
    await expect(page.locator('#pane-pending .el-empty__description')).toHaveText('暂无待复核的参数变更')
    await expect(stat(page, '待复核变更').locator('.value')).toHaveText('0项')

    await tab(page, '变更历史').click()
    const first = tableRows(page, 'history').first()
    await expect(first).toContainText('已复核，待生效')
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格最细时间粒度与延迟')).toContainText('2026-12-01 起改为 日，T+3')

    await tab(page, '变更历史').click()
    await first.getByRole('button', { name: '生效前撤销' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('生效前撤销')
    await box(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(box(page).locator('.el-message-box__errormsg')).toHaveText('请填写撤销原因')
    await box(page).locator('input').fill('法务意见有调整')
    await box(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(lastMessage(page)).toHaveText('已撤销，参数保持不变')
    await expect(first).toContainText('已撤回')
    await expect(first).toContainText('撤销原因：法务意见有调整')
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格最细时间粒度与延迟').locator('.p-val')).toHaveText('日，T+1')
    await expect(paramRow(page, '价格最细时间粒度与延迟').getByRole('button', { name: '修改' })).toBeEnabled()
  })

  test('复核别人提交的：驳回要写意见，驳回以后参数保持不变', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await tab(page, '待复核变更').click()
    await pendingRow(page, '价格最细时间粒度与延迟').getByRole('button', { name: '驳回' }).click()
    await expect(box(page).locator('.el-message-box__message')).toHaveText('请填写驳回意见（提交人可见，写入变更历史）')
    await box(page).getByRole('button', { name: '确认驳回' }).click()
    await expect(box(page).locator('.el-message-box__errormsg')).toHaveText('请填写驳回意见')
    await box(page).locator('input').fill('等法务的正式意见')
    await box(page).getByRole('button', { name: '确认驳回' }).click()
    await expect(lastMessage(page)).toHaveText('已驳回，参数保持不变')
    await expect(tableRows(page, 'pending')).toHaveCount(0)
    await tab(page, '变更历史').click()
    await expect(tableRows(page, 'history').first()).toContainText('已驳回')
    await expect(tableRows(page, 'history').first()).toContainText('驳回意见：等法务的正式意见')
  })

  test('不提前公告、复核通过后即生效的收紧变更可以提交（只在 mock 里走）', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
    const dlg = dialog(page, '修改参数：价格单元格最小有价企业数')
    await fillNumber(dlg.locator('[data-role="value"] input'), 9)
    await dlg.getByPlaceholder('请说明变更依据').fill('监管要求，紧急收紧')
    await expect(dlg.locator('.el-radio').nth(1)).toHaveClass(/is-disabled/)
    await dlg.locator('.el-switch').click()
    await expect(dlg.locator('.tip-box.orange')).toContainText('仅在监管要求或紧急收紧时可不提前公告')
    await expect(dlg.getByRole('button', { name: '预览公告' })).toBeDisabled()
    await dlg.locator('.el-radio', { hasText: '复核通过后的下一发布批次' }).click()
    await expect(dlg.locator('.el-date-editor')).toHaveCount(0)
    await dlg.getByRole('button', { name: '提交复核' }).click()
    const mine = pendingRow(page, '价格单元格最小有价企业数')
    await expect(mine).toContainText('复核后下一发布批次')
    await expect(mine).toContainText('不提前公告')
  })

  test('公告预览：页头的按钮看第一条待复核的；修改参数时可以先预览', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await page.getByRole('button', { name: '参数变更公告预览' }).click()
    const notice = dialog(page, '参数变更公告预览（发给全部下游企业）')
    await expect(notice.locator('.notice-paper h3')).toHaveText('关于调整数据披露规则参数的通知')
    await expect(notice.locator('.notice-paper tbody tr')).toHaveText(['价格最细时间粒度与延迟日，T+1日，T+3披露门槛收紧（保护更强）'])
    await expect(notice.locator('.el-descriptions')).toContainText('2026-11-24（生效前 7 天）')
    /* 入驻下游企业的家数现在没有接口 */
    await expect(notice.locator('.el-descriptions')).toContainText('全部已入驻下游企业（— 家）的企业管理员')
    await notice.getByRole('button', { name: '关闭预览' }).click()

    await paramRow(page, '单元格最小贡献企业数').getByRole('button', { name: '修改' }).click()
    const dlg = dialog(page, '修改参数：单元格最小贡献企业数')
    await fillNumber(dlg.locator('[data-role="value"] input'), 4)
    await dlg.getByRole('button', { name: '预览公告' }).click()
    await expect(notice.locator('.notice-paper tbody tr')).toHaveText(['单元格最小贡献企业数（k）5 家4 家披露门槛放宽'])
    await expect(notice.locator('.notice-paper')).toContainText('可在生效日前到“数据安全中心 → 暂停与退出”暂停上传或申请退出')
  })
})

test.describe('防反推参数 · 别的角色和几种状态', () => {
  test('安全审计员、运营能进这个页面；没有这个页面权限的角色直接输地址是无权限页', async ({ page, shell, context }) => {
    await openPage(page, shell, 'OP_AUDITOR')
    await expect(tableRows(page, 'vol')).toHaveCount(15)
    await expect(page.locator('#pane-pending [data-role="operator"]')).toContainText('（安全审计员）')

    for (const role of ['OP_OPERATOR', 'OP_MASTER'] as const) {
      const other = await context.newPage()
      await other.addInitScript(
        ([r]) => {
          window.localStorage.setItem('stp-dev-session', JSON.stringify({ loggedIn: true, portal: 'admin', role: { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: r }, qualStatus: 'ok', hasSteelQual: true, priceGateOpen: false }))
          window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
        },
        [role] as const,
      )
      await other.goto(PATH)
      if (role === 'OP_OPERATOR') {
        await expect(other.locator('.stp-page-head h1')).toHaveText('防反推参数')
        await expect(other.locator('#pane-pending [data-role="operator"]')).toContainText('（运营）')
      } else {
        await expectPath(other, '/403')
        await expect(other.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
      }
      await other.close()
    }
  })

  test('加载中：参数回来以前是加载中的样子，指标卡写“—”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER', { delay: 1500 })
    await expect(page.locator('.stp-content > .card > .el-loading-mask')).toBeVisible()
    await expect(stat(page, '当前生效参数版本').locator('.value')).toHaveText('—')
    await expect(tableRows(page, 'vol')).toHaveCount(15)
    await expect(page.locator('.stp-content > .card > .el-loading-mask')).toHaveCount(0)
    await expect(stat(page, '当前生效参数版本').locator('.value')).toHaveText('V1.3')
  })

  test('出错：统一提示出错，各块说明没有取到，可以重新加载', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    await expect(page.locator('[data-role="params-failed"]')).toContainText('参数没有取到，请稍后重试。')
    await expect(page.locator('[data-role="params-failed"]').getByRole('button', { name: '重新加载' })).toBeVisible()
    await expect(stat(page, '待复核变更').locator('.value')).toHaveText('—项')
    await tab(page, '待复核变更').click()
    await expect(page.locator('#pane-pending .el-empty__description')).toHaveText('待复核的变更没有取到，请稍后重试')
    await tab(page, '变更历史').click()
    await expect(table(page, 'history').locator('.el-table__empty-text')).toHaveText('变更记录没有取到，请稍后重试')
  })

  test('提交被后端拒绝（没有权限）：提示，弹窗留着，待复核里没有多出来', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER', { fault: { code: 1102, operationId: 'submitParamChange' } })
    await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
    const dlg = dialog(page, '修改参数：价格单元格最小有价企业数')
    await fillNumber(dlg.locator('[data-role="value"] input'), 9)
    await dlg.getByPlaceholder('请说明变更依据').fill('与法务意见对齐')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(page.locator('.el-message').first()).toContainText('没有权限')
    await expect(dlg).toBeVisible()
    await expectPath(page, PATH)
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(stat(page, '待复核变更').locator('.value')).toHaveText('1项')
  })
})
