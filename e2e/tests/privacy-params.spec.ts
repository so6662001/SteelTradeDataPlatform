/* PG-O11 防反推参数（运营后台）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据是原型页面上的那些：待复核的那一条是吴靖（安全审计员）提交的；谁在操作按开发会话的角色定
 * （超级管理员是周明轩，安全审计员是吴靖，运营是林若彤、只读）。改过的数据放在这个标签页的会话存储里，
 * 用例里从开发会话面板换一个角色，就是另一个人来看同一份数据；每个用例开一个新的标签页，打开时都是原型的样子。
 * 页面上“当前操作人”写的是登录的人（开发会话的姓名是“开发用户”）和他的角色；变更单上的提交人、复核人、撤销申请人是 mock 按角色给的那三个人。
 * mock 的“今天”是真实的今天：那条待复核的示例变更的日子换成了离今天同样远的，生效时间再留 3 天给复核。
 * 这里按 docs/prd/07-page-specs.md PG-O11 的“主要操作”逐个走一遍，再看只读、没有权限、加载中、出错几种状态。
 * “复核通过后即生效”只在这里和组件测试里走（mock），真库上不走。对着真实接口的用例在 live/privacy-params.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('admin', 'privacy-params')

/** 北京时间今天之后第几天，YYYY-MM-DD */
function dayAfter(days: number): string {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(new Date(Date.now() + days * 24 * 3600 * 1000))
}
/* 那条待复核的示例变更（CHG-20261123-01，提前 7 天公告，照原型是今天加 9 天生效）：生效日、公告发出日；
 * 表单默认的生效日期：今天加提前天数再加 3 天，关掉提前公告的提前天数按 0 算 */
const SEED_NO = 'CHG-20261123-01'
const SEED_EFF = dayAfter(9)
const SEED_NOTICE = dayAfter(2)
const DEFAULT_EFF = dayAfter(10)
const NO_NOTICE_EFF = dayAfter(3)
const WAIT = '等待另一位有这项权限的人（安全审计员或超级管理员）复核'
const BOTH = '一起改：k、k_价、最小回补批量'
const BOTH_TITLE = '一起改：格子阈值 k、k_价、最小回补批量'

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
const queueRow = (page: Page, no: string): Locator => tableRows(page, 'queue').filter({ hasText: no })
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const box = (page: Page): Locator => page.locator('.el-message-box:visible')
const lastMessage = (page: Page): Locator => page.locator('.el-message').last()

/** 数字输入框里填一个数（先清掉再填，失去焦点以后才算数） */
async function fillNumber(input: Locator, value: number): Promise<void> {
  await input.fill(String(value))
  await input.blur()
}

/** 换一个角色来看（另一个人）：从开发会话面板换，页面重新加载，mock 里的数据还在 */
async function switchRole(page: Page, shell: { setInPanel(field: 'role', value: string): Promise<void> }, role: RoleCode): Promise<void> {
  await shell.setInPanel('role', role)
  await expect(page.locator('.stp-page-head h1')).toHaveText('防反推参数')
  await expect(tableRows(page, 'vol')).toHaveCount(15)
}

/** 那条待复核的示例变更由当前的人复核通过 */
async function approveSeed(page: Page): Promise<void> {
  await tab(page, '待复核变更').click()
  await pendingRow(page, SEED_NO).getByRole('button', { name: '通过' }).click()
  await box(page).getByRole('button', { name: '确认通过' }).click()
  await expect(tableRows(page, 'pending')).toHaveCount(0)
}

/** 在“待生效变更”里对一张变更单申请撤销 */
async function applyRevoke(page: Page, no: string, why: string): Promise<void> {
  await tab(page, '待生效变更').click()
  await queueRow(page, no).getByRole('button', { name: '生效前撤销' }).click()
  const dlg = dialog(page, '生效前撤销')
  await dlg.getByPlaceholder('请说明为什么在生效前撤销').fill(why)
  await dlg.getByRole('button', { name: '提交撤销申请' }).click()
  await expect(dlg).toBeHidden()
  await expect(queueRow(page, no)).toContainText('撤销待复核')
}

test.describe('防反推参数 · 超级管理员', () => {
  test('页面的区块齐全：两个按钮、四张指标卡、六个页签、两组参数表和分品类披露粒度', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')

    /* 原型右上角切换操作人的下拉是演示用的，不做 */
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['参数变更公告预览', '执行全部用例'])
    await expect(page.locator('.stp-page-head .actions button').nth(1)).toBeDisabled()
    await expect(page.locator('[data-role="readonly"]')).toHaveCount(0)
    await expect(page.locator('.grid.c4 > .stat .label')).toHaveText(['当前生效参数版本', '待复核变更', '反推测试用例集', /^全平台屏蔽率（近 30 日，量指标）/])
    await expect(stat(page, '当前生效参数版本').locator('.value')).toHaveText('V1.3')
    await expect(stat(page, '当前生效参数版本').locator('.foot')).toHaveText('共 23 项参数全部等于建议默认值')
    await expect(stat(page, '待复核变更').locator('.value')).toHaveText('1项')
    /* 现在没有接口的数：不写 0，写“—” */
    await expect(stat(page, '反推测试用例集').locator('.value')).toHaveText('— / —通过')
    await expect(stat(page, '全平台屏蔽率').locator('.value')).toHaveText('—%')
    await expect(page.locator('.stp-content .stat-note')).toContainText('现在没有接口')

    await expect(page.locator('.stp-content .el-tabs__item')).toHaveText(['参数配置', '待复核变更1', '待生效变更', '变更历史', '反推测试用例集', '屏蔽率监控'])
    await expect(page.locator('#pane-params').getByRole('button', { name: BOTH })).toBeEnabled()
    await expect(tableRows(page, 'vol')).toHaveCount(15)
    await expect(tableRows(page, 'price')).toHaveCount(8)
    await expect(paramRow(page, '单元格最小贡献企业数').locator('.p-val')).toHaveText('5 家')
    await expect(paramRow(page, '价格最细时间粒度与延迟')).toContainText('有 1 项变更待复核')
    await expect(paramRow(page, '价格最细时间粒度与延迟').getByRole('button', { name: '修改' })).toBeDisabled()
    await expect(table(page, 'grain').locator('.el-table__header th')).toHaveText(['大类', '标准化深度', '最细地区粒度', '最细时间粒度', '品名以下的整周期V0.13', '规格段下钻', '上游下钻到未开放层级时', '近 30 日量指标屏蔽率'])
    await expect(tableRows(page, 'grain').first()).toContainText('整旬，不能配到日')
    await expect(page.locator('#pane-params')).toContainText('品名以下的层级地区只有全国')

    await tab(page, '待复核变更').click()
    await expect(page.locator('#pane-pending [data-role="operator"]')).toHaveText('当前操作人：开发用户（超级管理员）。提交和复核须是安全审计员、超级管理员里不同的两个人。')
    await expect(pendingRow(page, SEED_NO)).toContainText(SEED_EFF)
    await expect(pendingRow(page, SEED_NO).locator('button')).toHaveText(['公告预览', '通过', '驳回'])

    await tab(page, '待生效变更').click()
    await expect(table(page, 'queue').locator('.el-table__header th')).toHaveText(['申请编号', '变更内容', '生效时间', '提前公告', '提交 / 复核', '状态', '操作'])
    await expect(page.locator('#pane-queue .el-empty__description')).toHaveText('暂无待生效的参数变更')
    await expect(page.locator('#pane-queue .tip-box.orange')).toContainText('需求 N-95')

    await tab(page, '变更历史').click()
    await expect(tableRows(page, 'history')).toHaveCount(3)
    await expect(tableRows(page, 'history').nth(2)).toContainText('已驳回')
    /* 原型示例里撤销申请没等到复核就到了生效时间的那一条：照常生效，写明撤销申请自动关闭 */
    const closed = tableRows(page, 'history').filter({ hasText: 'CHG-20260922-01' })
    await expect(closed.locator('[data-role="status-note"]')).toHaveText('撤销申请已自动关闭')
    await expect(closed.locator('[data-note="closed"]')).toHaveText('生效前撤销申请：想等十月的数据池调整结束后再收紧。（周明轩 申请，2026-09-30 17:42）。到生效时间还没有复核，变更照常生效，这张撤销申请自动关闭并记入审计，没有通知下游。')
    await expect(table(page, 'history').locator('button')).toHaveCount(0)

    await tab(page, '反推测试用例集').click()
    await expect(tableRows(page, 'tests')).toHaveCount(39)
    await expect(tableRows(page, 'tests').nth(7)).toContainText('分组差分V0.26 修订')
    await expect(tableRows(page, 'tests').last()).toContainText('改划分以后的历史')
    await expect(page.locator('#pane-tests .run-bar')).toContainText('共 39 类 — 条用例')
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
    await expect(dlg.locator('[data-role="days"] input')).toHaveValue('7')
    await expect(dlg.locator('[data-role="days-hint"]')).toHaveText('默认 7 天，天数由运营填写，最少 1 天，不填按 7 天，最多 60 天。')
    /* 默认的生效日期：今天加提前天数再加 3 天；改了提前天数，没手选过的日期跟着变 */
    await expect(dlg.locator('.el-date-editor input')).toHaveValue(DEFAULT_EFF)
    await expect(dlg.locator('[data-role="eff-hint"]')).toContainText(`默认 ${DEFAULT_EFF}（今天加提前公告的 7 天再加 3 天），最早可选 ${dayAfter(8)}（再加 1 天）。`)
    await fillNumber(dlg.locator('[data-role="days"] input'), 10)
    await expect(dlg.locator('.el-date-editor input')).toHaveValue(dayAfter(13))
    await expect(dlg.locator('[data-role="eff-hint"]')).toContainText(`默认 ${dayAfter(13)}（今天加提前公告的 10 天再加 3 天），最早可选 ${dayAfter(11)}（再加 1 天）。`)
    await fillNumber(dlg.locator('[data-role="days"] input'), 7)
    await expect(dlg.locator('.el-date-editor input')).toHaveValue(DEFAULT_EFF)

    /* 没改、没写原因都提交不了 */
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('新值与当前值相同，无需提交')
    await fillNumber(dlg.locator('[data-role="value"] input'), 9)
    await expect(dlg.locator('[data-role="dir"]')).toHaveText('收紧')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('请填写变更原因')
    await dlg.getByPlaceholder('请说明变更依据').fill('与法务意见对齐')
    await dlg.getByRole('button', { name: '提交复核' }).click()

    await expect(lastMessage(page)).toHaveText(`已提交，${WAIT}。提交人不能复核自己的申请。`)
    await expect(dlg).toBeHidden()
    await expect(tab(page, '待复核变更')).toHaveClass(/is-active/)
    await expect(tableRows(page, 'pending')).toHaveCount(2)
    const mine = pendingRow(page, '价格单元格最小有价企业数')
    await expect(mine).toContainText('8 家')
    await expect(mine).toContainText('9 家')
    await expect(mine).toContainText(DEFAULT_EFF)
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

  test('放宽的变更必须提前公告；k 调大越过 k_价、最小回补批量时提示用“一起改”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await paramRow(page, '单元格最小贡献企业数').getByRole('button', { name: '修改' }).click()
    const dlg = dialog(page, '修改参数：单元格最小贡献企业数')
    await fillNumber(dlg.locator('[data-role="value"] input'), 4)
    await expect(dlg.locator('[data-role="dir"]')).toHaveText('放宽')
    await expect(dlg.locator('.el-switch')).toHaveClass(/is-disabled/)
    await expect(dlg.locator('.el-switch')).toHaveClass(/is-checked/)
    await expect(dlg.locator('[data-role="days-hint"]')).toHaveText('放宽类最少 7 天，不能关闭，最多 60 天。')
    await expect(dlg.locator('.tip-box.red')).toContainText('必须提前不少于 7 天公告全部下游企业')

    await fillNumber(dlg.locator('[data-role="value"] input'), 6)
    await expect(dlg.locator('[data-role="dir"]')).toHaveText('收紧')
    await dlg.getByPlaceholder('请说明变更依据').fill('样本变多了')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('k 不得高于最小回补批量（当前 5 家）。可以用“一起改”，在一张变更单里把 k 和最小回补批量一起调大')
    await fillNumber(dlg.locator('[data-role="value"] input'), 9)
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('k 不得高于 k_价（当前 8 家）、最小回补批量（当前 5 家）。可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大')
    await expect(dlg).toBeVisible()
    /* 弹窗里的入口直接换到“一起改” */
    await dlg.locator('.tip-box a', { hasText: '一起改' }).click()
    await expect(dialog(page, BOTH_TITLE)).toBeVisible()
  })

  test('一起改：只用于调大；三项一张变更单一个申请编号，待复核里一行；有在途的时候入口不让再进；撤回是整单', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await page.getByRole('button', { name: BOTH }).click()
    const dlg = dialog(page, BOTH_TITLE)
    /* 最小回补批量现在等于 k，默认放进；k_价比 k 大，默认不放 */
    await expect(dlg.locator('[data-role="inc-b"]')).toHaveClass(/is-checked/)
    await expect(dlg.locator('[data-role="inc-p"]')).not.toHaveClass(/is-checked/)
    await expect(dlg.locator('[data-role="k-price"] input')).toBeDisabled()
    await dlg.getByPlaceholder('请说明变更依据').fill('样本变多了，一起调大')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('k 的新值必须比现行值（5 家）大')
    await fillNumber(dlg.locator('[data-role="k"] input'), 9)
    await fillNumber(dlg.locator('[data-role="batch"] input'), 8)
    await expect(dlg.locator('[data-role="rule-errors"]')).toContainText('k 不得高于 k_价：新的 k（9 家）高于 k_价（当前 8 家）。可以把 k_价也放进这张变更单一起调大')
    await expect(dlg.locator('[data-role="rule-errors"]')).toContainText('最小回补批量不得小于 k：最小回补批量（新值 8 家）小于新的 k（9 家）')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('k 不得高于 k_价：新的 k（9 家）高于 k_价（当前 8 家）。可以把 k_价也放进这张变更单一起调大')
    await dlg.locator('[data-role="inc-p"]').click()
    await fillNumber(dlg.locator('[data-role="k-price"] input'), 10)
    await fillNumber(dlg.locator('[data-role="batch"] input'), 9)
    await expect(dlg.locator('[data-role="rule-errors"]')).toHaveCount(0)
    await dlg.getByRole('button', { name: '提交复核' }).click()

    await expect(lastMessage(page)).toHaveText(`已提交一张变更单（一起改，3 项），${WAIT}。提交人不能复核自己的申请。`)
    await expect(tableRows(page, 'pending')).toHaveCount(2)
    const mine = pendingRow(page, '一起改：k、k_价、最小回补批量')
    await expect(mine).toHaveCount(1)
    await expect(mine).toContainText('一张变更单，3 项同时生效')
    await expect(mine).toContainText('单元格最小贡献企业数（k）')
    await expect(mine).toContainText('价格单元格最小有价企业数（k_价）')
    await expect(mine).toContainText('10 家')
    await expect(mine).toContainText('9 家')
    const no = (await mine.locator('td').first().innerText()).trim()
    expect(no).toMatch(/^CHG-\d{8}-\d+$/)

    await tab(page, '参数配置').click()
    for (const name of ['单元格最小贡献企业数', '价格单元格最小有价企业数', '最小回补批量']) await expect(paramRow(page, name)).toContainText('有 1 项变更待复核')
    await page.getByRole('button', { name: BOTH }).click()
    await expect(lastMessage(page)).toHaveText(`k 有变更待复核（${no}），复核完成后才能再提交`)
    await expect(dlg).toBeHidden()

    /* 撤回是整张变更单一起 */
    await tab(page, '待复核变更').click()
    await mine.getByRole('button', { name: '撤回' }).click()
    await expect(tableRows(page, 'pending')).toHaveCount(1)
    await tab(page, '变更历史').click()
    await expect(tableRows(page, 'history').filter({ hasText: no })).toHaveCount(1)
    await tab(page, '参数配置').click()
    for (const name of ['单元格最小贡献企业数', '价格单元格最小有价企业数', '最小回补批量']) await expect(paramRow(page, name)).not.toContainText('变更待复核')
  })

  test('复核别人提交的：通过 → 进“待生效变更”，这项参数不能再提交 → 申请撤销 → 另一个人通过撤销', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await tab(page, '待复核变更').click()
    const row = pendingRow(page, '价格最细时间粒度与延迟')
    await row.getByRole('button', { name: '通过' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('复核参数变更')
    await expect(box(page).locator('.el-message-box__message')).toHaveText('确认通过“价格最细时间粒度与延迟：日，T+1 → 日，T+3”？通过后将按生效时间进入聚合引擎，并须回归全部反推测试用例。')
    await box(page).getByRole('button', { name: '确认通过' }).click()
    await expect(lastMessage(page)).toHaveText(`复核通过。将于 ${SEED_EFF} 生效，系统按期向全部下游发送公告。生效前这项参数不能再提交新变更，要改先做生效前撤销。请回归反推测试用例集。`)
    await expect(tableRows(page, 'pending')).toHaveCount(0)
    await expect(page.locator('#pane-pending .el-empty__description')).toHaveText('暂无待复核的参数变更')
    await expect(stat(page, '待复核变更').locator('.value')).toHaveText('0项')
    await expect(stat(page, '待复核变更').locator('[data-role="queue-count"]')).toHaveText('另有 1 张待生效')
    await expect(page.locator('.stp-content .el-tabs__item').nth(2)).toHaveText('待生效变更1')

    /* 待生效的时候点“修改”：提示先做生效前撤销，不开弹窗 */
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格最细时间粒度与延迟')).toContainText(`${SEED_EFF} 起改为 日，T+3`)
    await paramRow(page, '价格最细时间粒度与延迟').getByRole('button', { name: '修改' }).click()
    await expect(lastMessage(page)).toHaveText(`“价格最细时间粒度与延迟”有已复核、待生效的变更（${SEED_NO}，${SEED_EFF} 生效），不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交`)
    await expect(page.locator('.el-dialog:visible')).toHaveCount(0)
    await paramRow(page, '价格最细时间粒度与延迟').locator('a', { hasText: '待生效' }).click()
    await expect(tab(page, '待生效变更')).toHaveClass(/is-active/)

    /* 申请撤销：原因必填；公告还没发出 */
    const queued = queueRow(page, SEED_NO)
    await expect(queued.locator('[data-role="notice"]')).toContainText(`提前 7 天，${SEED_NOTICE} 发出`)
    await queued.getByRole('button', { name: '生效前撤销' }).click()
    const revoke = dialog(page, '生效前撤销')
    await expect(revoke.locator('.el-descriptions')).toContainText(SEED_NO)
    await expect(revoke.locator('[data-role="notice-unsent"]')).toHaveText(`这张变更单还没有发过公告（公告到生效日减提前天数那天，即 ${SEED_NOTICE} 才发出），撤销后不通知下游，原定的公告不再发出。`)
    await revoke.getByRole('button', { name: '提交撤销申请' }).click()
    await expect(lastMessage(page)).toHaveText('请填写撤销原因')
    await revoke.getByPlaceholder('请说明为什么在生效前撤销').fill('法务意见有调整')
    await revoke.getByRole('button', { name: '提交撤销申请' }).click()
    await expect(lastMessage(page)).toContainText(`已提交撤销申请，${WAIT}。复核通过前，原变更仍按原定时间生效`)
    await expect(queued).toContainText('撤销待复核')
    await expect(queued).toContainText('周明轩 申请撤销')
    await expect(queued).toContainText('撤销原因：法务意见有调整')
    /* 申请撤销的人自己不能复核；复核以前参数表上仍是“某日起改为” */
    await expect(queued.getByRole('button', { name: '通过撤销' })).toBeDisabled()
    await expect(queued.getByRole('button', { name: '驳回撤销' })).toHaveCount(0)
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格最细时间粒度与延迟')).toContainText(`${SEED_EFF} 起改为 日，T+3`)

    /* 另一个人（安全审计员吴靖）复核通过撤销 */
    await switchRole(page, shell, 'OP_AUDITOR')
    await tab(page, '待生效变更').click()
    await queueRow(page, SEED_NO).getByRole('button', { name: '通过撤销' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('复核生效前撤销')
    await expect(box(page).locator('.el-message-box__message')).toHaveText(`确认撤销“${SEED_NO} 价格最细时间粒度与延迟”？撤销后参数保持现行值。这张变更单没发过公告，不通知下游。`)
    await box(page).getByRole('button', { name: '确认撤销' }).click()
    await expect(lastMessage(page)).toHaveText(`撤销已复核通过。${SEED_NO} 不再生效，参数保持现行值，可以重新提交变更。这张变更单没发过公告，不通知下游。`)
    await expect(tableRows(page, 'queue')).toHaveCount(0)
    await tab(page, '变更历史').click()
    const first = tableRows(page, 'history').first()
    await expect(first).toContainText('已撤回')
    await expect(first.locator('[data-role="status-note"]')).toHaveText('生效前撤销')
    await expect(first.locator('[data-note="revoked"]')).toContainText('生效前撤销：法务意见有调整（周明轩 申请，吴靖 复核，')
    await expect(first.locator('[data-note="revoked"]')).toContainText('没发过公告，不通知下游')
    await expect(first).toContainText('未发出')
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格最细时间粒度与延迟').locator('.p-val')).toHaveText('日，T+1')
    await paramRow(page, '价格最细时间粒度与延迟').getByRole('button', { name: '修改' }).click()
    await expect(dialog(page, '修改参数：价格最细时间粒度与延迟')).toBeVisible()
  })

  test('另一个人驳回撤销：要写意见；变更回到待生效，仍按原定时间生效，可以再次申请', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await approveSeed(page)
    await applyRevoke(page, SEED_NO, '想再等等')

    await switchRole(page, shell, 'OP_AUDITOR')
    await tab(page, '待生效变更').click()
    const queued = queueRow(page, SEED_NO)
    await queued.getByRole('button', { name: '驳回撤销' }).click()
    await expect(box(page).locator('.el-message-box__title')).toHaveText('驳回撤销申请')
    await box(page).getByRole('button', { name: '确认驳回' }).click()
    await expect(box(page).locator('.el-message-box__errormsg')).toHaveText('请填写驳回意见')
    await box(page).locator('input').fill('法务意见没有变')
    await box(page).getByRole('button', { name: '确认驳回' }).click()
    await expect(lastMessage(page)).toHaveText('已驳回撤销申请，变更回到待生效，仍按原定时间生效；可以再次申请撤销')
    await expect(queued).not.toContainText('撤销待复核')
    await expect(queued.locator('[data-role="revoke-note"]')).toHaveText('周明轩 的撤销申请被 吴靖 驳回：法务意见没有变')
    await expect(queued.getByRole('button', { name: '生效前撤销' })).toBeVisible()
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格最细时间粒度与延迟')).toContainText(`${SEED_EFF} 起改为 日，T+3`)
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
    await tab(page, '待生效变更').click()
    await expect(tableRows(page, 'queue')).toHaveCount(0)
  })

  test('收紧的变更可以关闭提前公告，关闭必须填原因；复核通过后即生效的由另一个人复核（只在 mock 里走）', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await paramRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '修改' }).click()
    const dlg = dialog(page, '修改参数：价格单元格最小有价企业数')
    await fillNumber(dlg.locator('[data-role="value"] input'), 9)
    await dlg.getByPlaceholder('请说明变更依据').fill('监管要求，紧急收紧')
    await expect(dlg.locator('.el-radio').nth(1)).toHaveClass(/is-disabled/)
    await expect(dlg.locator('[data-role="no-notice-reason"]')).toHaveCount(0)
    await dlg.locator('.el-switch').click()
    await expect(dlg.locator('.tip-box.orange')).toContainText('关闭时必须填写原因，没填不能提交')
    /* 关掉提前公告，提前天数按 0 算：默认的生效日期改成今天加 3 天 */
    await expect(dlg.locator('.el-date-editor input')).toHaveValue(NO_NOTICE_EFF)
    await expect(dlg.locator('[data-role="eff-hint"]')).toHaveText(`默认 ${NO_NOTICE_EFF}（今天加 3 天），最早可选 ${dayAfter(1)}（今天加 1 天）；不提前公告的，提前天数按 0 算。`)
    await expect(dlg.getByRole('button', { name: '预览公告' })).toBeDisabled()
    await dlg.locator('.el-radio', { hasText: '复核通过后的下一发布批次' }).click()
    await expect(dlg.locator('.el-date-editor')).toHaveCount(0)
    await dlg.getByRole('button', { name: '提交复核' }).click()
    await expect(lastMessage(page)).toHaveText('关闭提前公告须填写原因')
    await expect(dlg).toBeVisible()
    await dlg.locator('[data-role="no-notice-reason"] input').fill('监管部门来函，要求立即收紧')
    await dlg.getByRole('button', { name: '提交复核' }).click()
    const mine = pendingRow(page, '价格单元格最小有价企业数')
    await expect(mine).toContainText('复核后下一发布批次')
    await expect(mine).toContainText('不提前公告，生效时通知')
    await expect(mine).toContainText('原因：监管部门来函，要求立即收紧')

    await switchRole(page, shell, 'OP_AUDITOR')
    await tab(page, '待复核变更').click()
    await pendingRow(page, '价格单元格最小有价企业数').getByRole('button', { name: '通过' }).click()
    await box(page).getByRole('button', { name: '确认通过' }).click()
    await expect(lastMessage(page)).toHaveText('复核通过。参数已更新，下一发布批次起适用。请回归反推测试用例集。')
    await tab(page, '参数配置').click()
    await expect(paramRow(page, '价格单元格最小有价企业数').locator('.p-val')).toHaveText('9 家')
    await expect(stat(page, '当前生效参数版本').locator('.value')).toHaveText('V1.4')
    await tab(page, '变更历史').click()
    await expect(tableRows(page, 'history').first().locator('[data-note="no-notice"]')).toHaveText('不提前公告的原因：监管部门来函，要求立即收紧')
  })

  test('公告预览：页头的按钮看第一条待复核的；修改参数时可以先预览', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_SUPER')
    await page.getByRole('button', { name: '参数变更公告预览' }).click()
    const notice = dialog(page, '参数变更公告预览（发给全部下游企业）')
    await expect(notice.locator('.notice-paper h3')).toHaveText('关于调整数据披露规则参数的通知')
    await expect(notice.locator('.notice-paper tbody tr')).toHaveText(['价格最细时间粒度与延迟日，T+1日，T+3披露门槛收紧（保护更强）'])
    await expect(notice.locator('.el-descriptions')).toContainText(`${SEED_NOTICE}（生效前 7 天）`)
    await expect(notice.locator('.notice-paper')).toContainText(`平台拟自 ${SEED_EFF} 起调整`)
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
  test('安全审计员能操作；运营只读（顶上有说明，各处写“只读”）；没有这个页面权限的角色直接输地址是无权限页', async ({ page, shell, context }) => {
    await openPage(page, shell, 'OP_AUDITOR')
    await expect(tableRows(page, 'vol')).toHaveCount(15)
    await expect(page.locator('[data-role="readonly"]')).toHaveCount(0)
    await expect(page.locator('#pane-pending [data-role="operator"]')).toContainText('开发用户（安全审计员）')
    /* 那条待复核的是吴靖自己提交的：通过是灰的，可以撤回 */
    await tab(page, '待复核变更').click()
    await expect(pendingRow(page, SEED_NO).getByRole('button', { name: '通过' })).toBeDisabled()
    await expect(pendingRow(page, SEED_NO).getByRole('button', { name: '撤回' })).toBeVisible()

    /* 换超级管理员复核通过，留一张待生效的给只读的人看 */
    await switchRole(page, shell, 'OP_SUPER')
    await approveSeed(page)

    await switchRole(page, shell, 'OP_OPERATOR')
    await expect(page.locator('[data-role="readonly"]')).toContainText('只读　当前操作人 开发用户（运营）对防反推参数只读')
    await expect(page.locator('[data-role="readonly"]')).toContainText('不能提交参数变更、不能复核、不能发起或复核生效前撤销')
    await expect(page.locator('#pane-params').getByRole('button', { name: '修改', disabled: true })).toHaveCount(23)
    await expect(page.locator('#pane-params').getByRole('button', { name: BOTH })).toBeDisabled()
    await tab(page, '待生效变更').click()
    await expect(queueRow(page, SEED_NO).locator('td').last()).toHaveText('只读')
    await expect(table(page, 'queue').locator('button')).toHaveCount(0)
    await expect(page.locator('#pane-queue [data-role="operator"]')).toContainText('开发用户（运营）')
    /* 公告预览看得了 */
    await page.getByRole('button', { name: '参数变更公告预览' }).click()
    await expect(dialog(page, '参数变更公告预览（发给全部下游企业）')).toBeVisible()

    const other = await context.newPage()
    await other.addInitScript(() => {
      window.localStorage.setItem('stp-dev-session', JSON.stringify({ loggedIn: true, portal: 'admin', role: { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: 'OP_MASTER' }, qualStatus: 'ok', hasSteelQual: true, priceGateOpen: false }))
      window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal: 'admin' }))
    })
    await other.goto(PATH)
    await expectPath(other, '/403')
    await expect(other.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
    await other.close()
  })

  test('只读的人看待复核的变更：只有“公告预览”，后面写“只读”', async ({ page, shell }) => {
    await openPage(page, shell, 'OP_OPERATOR')
    await tab(page, '待复核变更').click()
    await expect(pendingRow(page, SEED_NO).locator('button')).toHaveText(['公告预览'])
    await expect(pendingRow(page, SEED_NO).locator('td').last()).toContainText('只读')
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
    await tab(page, '待生效变更').click()
    await expect(page.locator('#pane-queue .el-empty__description')).toHaveText('待生效的变更没有取到，请稍后重试')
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
