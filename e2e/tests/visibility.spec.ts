/* PG-D08 名称可见性设置（下游经销端）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据是原型页面上的那些；改过的数据放在浏览器内存里，每个用例打开页面时都是原型的样子（已经实名上架）。
 * 这里按 docs/prd/07-page-specs.md PG-D08 的“主要操作”逐个走一遍：切换上架方式、保存白名单、修改画像后“确认并重新上架”、
 * 撤销修改、上游视角预览；再按 PRD 04 的 SM-05 走“已上架 → 已下架 → 待审核”，看每个状态页面给不给入口；
 * 然后是只读角色、没有权限的角色、加载中、出错、后端拒绝。
 * 这一页上没有敏感的内容：匿名编号接口只给打码的，企业名称、厂家名称、画像都是 mock 的示例数据，没有密钥一类的东西，
 * 用例失败时的页面快照不用另外处理。对着真实接口的用例在 live/visibility.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('downstream', 'visibility')
/** 开发会话里下游经销端的企业名称（frontend/src/session/dev/dev-source.ts） */
const ORG = '开发示例贸易有限公司'
const ANON = '华东·建材·*****'

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: { signInAs(id: { portal: 'downstream'; role: RoleCode }): Promise<void> }, role: RoleCode, mock: MockSettings = {}): Promise<void> {
  await shell.signInAs({ portal: 'downstream', role })
  await page.addInitScript(
    ([settings]) => {
      if (window.sessionStorage.getItem('e2e-visibility-seeded')) return
      window.sessionStorage.setItem('e2e-visibility-seeded', '1')
      /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
      if (settings) window.localStorage.setItem('stp-mock', settings)
    },
    [mock.fault || mock.delay ? JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 }) : ''] as const,
  )
  await page.goto(PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('名称可见性设置')
}

const block = (page: Page, name: string): Locator => page.locator(`[data-block="${name}"]`)
const role = (page: Page, name: string): Locator => page.locator(`[data-role="${name}"]`)
const card = (page: Page, mode: string): Locator => block(page, 'mode').locator(`[data-mode="${mode}"]`)
const pickBar = (page: Page): Locator => role(page, 'pick-bar')
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const changeRows = (page: Page): Locator => block(page, 'changes').locator('.el-table__body tr.el-table__row')
const headButton = (page: Page, name: string): Locator => page.locator('.stp-page-head .actions').getByRole('button', { name, exact: true })
const statusSpans = (page: Page): Locator => block(page, 'status').locator(':scope > span')
/** 所在地的级联选择（Element Plus 的级联不把自定义属性带到根上，按类名找） */
const loc = (page: Page): Locator => block(page, 'profile').locator('.el-cascader')
const previewTitleTag = (page: Page): Locator => block(page, 'preview').locator('.card-title .el-tag')

/** 点开下拉，在弹出的选项里逐个点（多选的再点一次是去掉），点完收起来 */
async function toggle(page: Page, select: Locator, ...labels: string[]): Promise<void> {
  /* 点右边的箭头打开：多选的框中间是已选的标签，点上去会把标签去掉 */
  await select.locator('.el-select__suffix').click()
  const items = page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
  for (const label of labels) await items.filter({ has: page.locator(`span:text-is("${label}")`) }).click()
  await page.keyboard.press('Escape')
  await expect(page.locator('.el-select-dropdown:visible')).toHaveCount(0)
}

test.describe('名称可见性设置 · 企业管理员（已上架的企业）', () => {
  test('页面的区块齐全：状态条、名录对谁可见、上架方式、企业画像、名录预览、变更记录；接口没有的数据位写“—”', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['上游视角预览', '确认并重新上架'])
    await expect(headButton(page, '确认并重新上架')).toBeDisabled()

    await expect(statusSpans(page)).toHaveText(['当前上架方式 实名上架', `匿名编号 ${ANON}`, '当前被 — 家厂家订阅（只显示家数，不显示厂家名称）', '画像最近确认 2026-03-17', /仅企业管理员可修改/])
    await expect(block(page, 'who')).toContainText('名录对谁可见：平台认证的生产厂家，包括非钢材品类的生产厂家。')
    await expect(block(page, 'state')).toHaveCount(0)

    await expect(block(page, 'mode').locator('.grid.c3 .option-card h4')).toHaveText(['实名上架当前', '匿名上架', '只对指定厂家可见'])
    await expect(card(page, 'REAL_NAME').locator('.eg')).toHaveText(`名录中显示：${ORG}`)
    await expect(card(page, 'REAL_NAME')).toHaveClass(/\bon\b/)
    await expect(card(page, 'NONE').locator('h4')).toHaveText('不上架是否保留待确认')
    await expect(card(page, 'BLACKLIST').locator('h4')).toHaveText('对指定厂家不可见（黑名单）二期')
    await expect(pickBar(page)).toHaveCount(0)
    /* 二期的黑名单：鼠标停上去有说明，点了没有反应 */
    await card(page, 'BLACKLIST').hover()
    await expect(page.locator('.el-popper:visible', { hasText: '“对指定厂家不可见”不在已确认范围内，暂列二期' })).toBeVisible()
    await card(page, 'BLACKLIST').click()
    await expect(block(page, 'mode').locator('.option-card.on')).toHaveCount(1)

    await expect(block(page, 'profile').locator('.el-form-item__label')).toHaveText(['所在地', '经营大类', '代理品牌', '规模档（钢材）', '规模档（非钢材）', '数据覆盖声明', '是否提供价格数据'])
    await expect(loc(page).locator('input')).toHaveValue('江苏 / 苏州市')
    await expect(block(page, 'profile').locator('.use-box')).toContainText('去掉的大类自下一个数据池调整周期（—）起生效。')
    await expect(role(page, 'cover-now')).toHaveText('—')
    await expect(block(page, 'profile').locator('[data-role="price"] .el-form-item__content')).toHaveText(/^—随“价格与金额上传”开关确定/)
    await expect(page.locator('.el-switch')).toHaveCount(0)

    await expect(previewTitleTag(page)).toHaveText(['与当前生效内容一致'])
    await expect(block(page, 'preview').locator('.dir-card .nm')).toHaveText(`${ORG}实名`)
    await expect(block(page, 'preview').locator('.dir-card dt')).toHaveText(['所在省市', '经营大类', '规模档（钢材）', '规模档（非钢材）', '数据覆盖声明', '价格数据', '接入时长', '数据质量评级', '近 3 个月活跃等级'])
    await expect(block(page, 'preview').locator('.cant span')).toHaveText(['单家销量', '单家库存', '单家价格与金额', '上传的条数与数据量', '客户信息（平台本就不采集）', '上传粒度'])

    await expect(block(page, 'changes').locator('.el-table__header th')).toHaveText(['时间', '类型', '变更内容', '对厂家生效', '操作人'])
    await expect(changeRows(page)).toHaveCount(7)
    await expect(block(page, 'waiting')).toContainText('现在没有接口')
  })

  test('切换上架方式：实名改匿名，先看预览，确认影响并勾选以后才生效；变更记录多一条', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await card(page, 'ANONYMOUS').click()
    await expect(pickBar(page)).toContainText('已选择 匿名上架，尚未生效。切换需要确认影响。')
    await expect(previewTitleTag(page)).toHaveText(['预览 · 尚未生效'])
    await expect(block(page, 'preview').locator('.dir-card .nm')).toHaveText(`${ANON}匿名上架`)
    await expect(card(page, 'REAL_NAME').locator('h4 .el-tag')).toHaveText(['当前'])
    /* “取消”回到原来的，再选一次 */
    await pickBar(page).getByRole('button', { name: '取消' }).click()
    await expect(pickBar(page)).toHaveCount(0)
    await expect(card(page, 'REAL_NAME')).toHaveClass(/\bon\b/)
    await card(page, 'ANONYMOUS').click()

    await pickBar(page).getByRole('button', { name: '确认切换' }).click()
    const dlg = dialog(page, '确认切换上架方式')
    await expect(dlg.locator('.el-descriptions__content')).toHaveText(['实名上架', '匿名上架', '确认后立即生效', '下一周期（—）起，其“数据来源企业名单”中的展示随之变化'])
    await expect(dlg.locator('[data-role="impacts"]')).toContainText(`1. 匿名后，厂家在名录和它的“数据来源企业名单”中都看不到企业名称，只看到编号“${ANON}”和画像。`)
    await expect(dlg.getByRole('button', { name: '确认切换' })).toBeDisabled()
    await dlg.getByText('我已了解以上影响').click()
    await dlg.getByRole('button', { name: '确认切换' }).click()

    await expect(page.locator('.el-message').first()).toContainText('上架方式已切换为“匿名上架”')
    await expect(dlg).toBeHidden()
    await expect(card(page, 'ANONYMOUS').locator('h4 .el-tag')).toHaveText(['当前'])
    await expect(card(page, 'REAL_NAME').locator('h4 .el-tag')).toHaveCount(0)
    await expect(pickBar(page)).toHaveCount(0)
    await expect(statusSpans(page).first()).toHaveText('当前上架方式 匿名上架')
    await expect(previewTitleTag(page)).toHaveText(['与当前生效内容一致'])
    await expect(changeRows(page)).toHaveCount(8)
    await expect(changeRows(page).first().locator('td')).toHaveText(['2026-11-24 14:30', '上架方式', '实名上架 → 匿名上架', '2026-11-24 14:30 起', '陈海峰（企业管理员）'])
  })

  test('保存白名单：选“只对指定厂家可见”要先选厂家，资格大类没有重合的厂家有提示；预览分白名单内外；之后只改名单是“保存白名单”', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await expect(role(page, 'white').locator('.el-select__wrapper')).toHaveClass(/is-disabled/)
    await card(page, 'DESIGNATED').click()
    await expect(pickBar(page).getByRole('button', { name: '确认切换' })).toBeDisabled()
    await toggle(page, role(page, 'white'), '东岳钢铁', '瀚阳钢铁')
    await expect(role(page, 'white-miss')).toHaveText('瀚阳钢铁 生产的大类与你申报的经营大类没有重合：即使在白名单里，它在名录里也看不到你。要让它看到，需要在下面的企业画像里申报经营相应的大类。')
    await expect(pickBar(page)).toContainText('已选择 只对指定厂家可见（2 家厂家），尚未生效。')

    await expect(block(page, 'preview').locator('.dir-card .nm')).toHaveText(`${ORG}仅对指定厂家可见`)
    await block(page, 'preview').getByText('其他厂家', { exact: true }).click()
    await expect(block(page, 'preview').locator('[data-role="hidden"]')).toContainText('白名单以外的厂家在企业名录中看不到你，也搜索不到')

    await pickBar(page).getByRole('button', { name: '确认切换' }).click()
    let dlg = dialog(page, '确认切换上架方式')
    await expect(dlg.locator('.el-descriptions__content').nth(1)).toHaveText('只对指定厂家可见（东岳钢铁、瀚阳钢铁）')
    await expect(dlg.locator('[data-role="impacts"]')).toContainText('1. 只有所选的 2 家厂家能在名录中看到并订阅你')
    await dlg.getByText('我已了解以上影响').click()
    await dlg.getByRole('button', { name: '确认切换' }).click()
    await expect(page.locator('.el-message').first()).toContainText('上架方式已切换为“只对指定厂家可见”')
    await expect(card(page, 'DESIGNATED').locator('h4 .el-tag')).toHaveText(['当前'])
    await expect(pickBar(page)).toHaveCount(0)

    /* 去掉瀚阳钢铁，换成金江钢铁 */
    await toggle(page, role(page, 'white'), '瀚阳钢铁', '金江钢铁')
    await expect(role(page, 'white-ok')).toHaveText('所选厂家生产的大类与你申报的经营大类都有重合，它们可以在名录里看到你。')
    await pickBar(page).getByRole('button', { name: '保存白名单' }).click()
    dlg = dialog(page, '保存可见厂家白名单')
    await expect(dlg.locator('.el-descriptions__content').first()).toHaveText('只对指定厂家可见（东岳钢铁、瀚阳钢铁）')
    await expect(dlg.locator('.el-descriptions__content').nth(1)).toHaveText('只对指定厂家可见（东岳钢铁、金江钢铁）')
    await dlg.getByText('我已了解以上影响').click()
    await dlg.getByRole('button', { name: '确认保存' }).click()
    await expect(dlg).toBeHidden()
    await expect(pickBar(page)).toHaveCount(0)
    await expect(changeRows(page)).toHaveCount(9)
    await expect(changeRows(page).first().locator('td').nth(1)).toHaveText('上架方式')
  })

  test('修改画像后“确认并重新上架”：所在地、经营大类、规模档、覆盖声明改了几项列几项，去掉和增加的大类各有说明；能撤销修改', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    const profile = block(page, 'profile')
    await toggle(page, role(page, 'coverage'), '全量上传')
    await expect(role(page, 'profile-dirty')).toHaveText('画像已修改 1 项，尚未对厂家生效。点击“确认并重新上架”后，名录中的展示才会更新。')
    await expect(headButton(page, '确认并重新上架')).toBeEnabled()
    await profile.getByRole('button', { name: '撤销修改' }).click()
    await expect(role(page, 'profile-dirty')).toHaveCount(0)
    await expect(profile.getByRole('button', { name: '撤销修改' })).toBeDisabled()
    await expect(headButton(page, '确认并重新上架')).toBeDisabled()

    /* 所在地改到浙江杭州：点开浙江才去取它下面的市 */
    await loc(page).click()
    await page.locator('.el-cascader-panel:visible .el-cascader-node').filter({ hasText: /^浙江$/ }).click()
    await page.locator('.el-cascader-panel:visible .el-cascader-node').filter({ hasText: /^杭州市$/ }).click()
    await expect(loc(page).locator('input')).toHaveValue('浙江 / 杭州市')
    /* 去掉热轧板卷，加上管材 */
    await toggle(page, role(page, 'cats'), '热轧板卷', '管材')
    await toggle(page, role(page, 'steel-band'), '年销量 100 万吨以上')
    await toggle(page, role(page, 'coverage'), '全量上传')
    await expect(role(page, 'profile-dirty')).toContainText('画像已修改 4 项')
    await expect(block(page, 'preview').locator('.dir-card .tags .el-tag')).toHaveText(['浙江 · 杭州市', '建筑钢材 · 主营', '配套辅材', '管材', '质量评级 —', '活跃等级 —'])

    await headButton(page, '确认并重新上架').click()
    const dlg = dialog(page, '确认并重新上架')
    await expect(dlg.locator('.plain-table tbody tr')).toHaveText(['所在地江苏 · 苏州市浙江 · 杭州市', '经营大类建筑钢材、热轧板卷、配套辅材建筑钢材、配套辅材、管材', '规模档（钢材）年销量 50–100 万吨年销量 100 万吨以上', '数据覆盖声明部分上传：仅主营大类、指定仓库全量上传'])
    await expect(dlg.locator('[data-role="cat-cut"]')).toContainText('去掉了经营大类 热轧板卷：自下一个数据池调整周期（—）起生效。')
    await expect(dlg.locator('[data-role="cat-add"]')).toHaveText('增加了经营大类 管材：确认后立即生效，生产这个大类的厂家可以在名录里看到并选入你。')
    await expect(dlg.getByRole('button', { name: '确认并重新上架' })).toBeDisabled()
    await dlg.getByText('我确认以上信息真实、与实际上传范围一致').click()
    await dlg.getByRole('button', { name: '确认并重新上架' }).click()

    await expect(page.locator('.el-message').first()).toContainText('画像已确认并重新上架，名录展示已更新')
    await expect(dlg).toBeHidden()
    await expect(role(page, 'profile-dirty')).toHaveCount(0)
    await expect(previewTitleTag(page)).toHaveText(['与当前生效内容一致'])
    await expect(statusSpans(page).nth(3)).toHaveText('画像最近确认 2026-11-24')
    await expect(changeRows(page)).toHaveCount(8)
    await expect(changeRows(page).first().locator('td').nth(1)).toHaveText('企业画像')
    await expect(loc(page).locator('input')).toHaveValue('浙江 / 杭州市')
  })

  test('上游视角预览：页头的按钮和预览卡片下面的链接都到数据使用透明账本', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await headButton(page, '上游视角预览').click()
    await expectPath(page, pagePath('downstream', 'ledger'))
    await page.goBack()
    await block(page, 'preview').getByRole('link', { name: '上游视角预览' }).click()
    await expectPath(page, pagePath('downstream', 'ledger'))
  })

  test('状态机：改为不上架是下架；已下架只能申请上架；提交以后是待审核，待审核期间页面上没有任何修改的入口', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await card(page, 'NONE').click()
    await expect(block(page, 'preview').locator('[data-role="hidden"]')).toContainText('不上架：你不会出现在任何厂家的企业名录中')
    await pickBar(page).getByRole('button', { name: '确认切换' }).click()
    const sw = dialog(page, '确认切换上架方式')
    await expect(sw.locator('[data-role="impacts"]')).toContainText('2. 当前 — 家订阅在本周期结束后（— 起）终止')
    await sw.getByText('我已了解以上影响').click()
    await sw.getByRole('button', { name: '确认切换' }).click()
    await expect(page.locator('.el-message').first()).toContainText('上架方式已切换为“不上架”')

    /* 已下架：没有“确认并重新上架”“确认切换”，只有“申请上架” */
    await expect(role(page, 'status-tag')).toHaveText('已下架')
    await expect(block(page, 'state')).toContainText('下架原因：企业改为不上架')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['上游视角预览', '申请上架'])
    await expect(headButton(page, '申请上架')).toBeDisabled()
    await expect(page.getByRole('button', { name: '确认并重新上架' })).toHaveCount(0)
    await card(page, 'ANONYMOUS').click()
    await expect(pickBar(page)).toContainText('已选择 匿名上架，尚未生效。申请上架需要确认企业画像，并经平台运营审核。')
    await expect(page.getByRole('button', { name: '确认切换' })).toHaveCount(0)

    await pickBar(page).getByRole('button', { name: '申请上架' }).click()
    const apply = dialog(page, '申请上架')
    await expect(apply.locator('.el-descriptions__content').first()).toHaveText('匿名上架')
    await expect(apply.locator('.plain-table tbody tr')).toHaveCount(7)
    await apply.getByText('我已了解以上影响').click()
    await expect(apply.getByRole('button', { name: '提交申请' })).toBeDisabled()
    await apply.getByText('我确认以上信息真实、与实际上传范围一致').click()
    await apply.getByRole('button', { name: '提交申请' }).click()
    await expect(page.locator('.el-message').last()).toContainText('上架申请已提交，等待平台运营审核')

    /* 待审核 */
    await expect(role(page, 'status-tag')).toHaveText('待审核')
    await expect(block(page, 'state')).toContainText('审核期间不能修改上架方式和企业画像，也不能撤回申请。')
    await expect(card(page, 'ANONYMOUS').locator('h4 .el-tag')).toHaveText(['审核中'])
    await expect(pickBar(page)).toHaveCount(0)
    await card(page, 'REAL_NAME').click()
    await card(page, 'NONE').click()
    await expect(card(page, 'ANONYMOUS')).toHaveClass(/\bon\b/)
    await expect(card(page, 'REAL_NAME')).not.toHaveClass(/\bon\b/)
    await expect(pickBar(page)).toHaveCount(0)
    await expect(headButton(page, '申请上架')).toBeDisabled()
    await expect(block(page, 'profile').getByRole('button', { name: '申请上架' })).toBeDisabled()
    await expect(block(page, 'profile').getByRole('button', { name: '撤销修改' })).toBeDisabled()
    await expect(role(page, 'coverage').locator('.el-select__wrapper')).toHaveClass(/is-disabled/)
    await expect(role(page, 'white').locator('.el-select__wrapper')).toHaveClass(/is-disabled/)
    await expect(loc(page).locator('input')).toBeDisabled()
    await expect(previewTitleTag(page)).toHaveText(['审核通过后生效'])
    for (const name of ['确认并重新上架', '确认切换', '保存白名单', '提交申请']) await expect(page.getByRole('button', { name, exact: true }), `不应该有“${name}”按钮`).toHaveCount(0)
    await expect(changeRows(page).first().locator('td').nth(1)).toHaveText('上架状态')
    await expect(changeRows(page).first().locator('td').nth(3)).toHaveText('—')
  })
})

test.describe('名称可见性设置 · 别的角色和几种状态', () => {
  test('数据管理员只读：内容都看得到，卡片点不动、画像改不了，没有确认和撤销的按钮', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_DATA')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['上游视角预览'])
    await expect(statusSpans(page).first()).toHaveText('当前上架方式 实名上架')
    await expect(changeRows(page)).toHaveCount(7)
    await expect(block(page, 'preview').locator('.dir-card .nm')).toHaveText(`${ORG}实名`)
    for (const mode of ['ANONYMOUS', 'DESIGNATED', 'NONE']) await card(page, mode).click()
    await expect(card(page, 'REAL_NAME')).toHaveClass(/\bon\b/)
    await expect(block(page, 'mode').locator('.option-card.on')).toHaveCount(1)
    await expect(pickBar(page)).toHaveCount(0)
    await expect(role(page, 'white').locator('.el-select__wrapper')).toHaveClass(/is-disabled/)
    await expect(role(page, 'coverage').locator('.el-select__wrapper')).toHaveClass(/is-disabled/)
    await expect(loc(page).locator('input')).toBeDisabled()
    for (const name of ['确认并重新上架', '撤销修改', '申请上架', '确认切换', '保存白名单']) await expect(page.getByRole('button', { name, exact: true }), `不应该有“${name}”按钮`).toHaveCount(0)
  })

  for (const [name, code] of [['接口对接员', 'DN_INTEGRATOR'], ['只读查看员', 'DN_READONLY']] as [string, RoleCode][]) {
    test(`${name}没有这个页面的权限：菜单里没有，直接输地址是无权限页`, async ({ page, shell }) => {
      await shell.signInAs({ portal: 'downstream', role: code })
      await page.goto(pagePath('downstream', 'home'))
      await expect(page.locator('.stp-side .stp-menu-item').first()).toBeVisible()
      await expect(page.locator(`.stp-side a[href="${PATH}"]`)).toHaveCount(0)
      await page.goto(PATH)
      await expectPath(page, '/403')
      await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
    })
  }

  test('加载中：数据回来以前只有加载中，不显示上架方式和画像', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN', { delay: 1500 })
    await expect(block(page, 'loading').locator('.el-loading-mask')).toBeVisible()
    await expect(block(page, 'mode')).toHaveCount(0)
    await expect(block(page, 'failed')).toHaveCount(0)
    await expect(block(page, 'mode')).toBeVisible({ timeout: 10_000 })
    await expect(block(page, 'loading')).toHaveCount(0)
    await expect(changeRows(page)).toHaveCount(7)
  })

  test('出错：统一提示出错，页面写明上架情况没有取到并给“重新加载”', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    await expect(page.locator('.el-message')).toHaveCount(1)
    await expect(role(page, 'load-failed')).toContainText('上架情况没有取到。')
    await expect(role(page, 'load-failed').getByRole('button', { name: '重新加载' })).toBeVisible()
    await expect(block(page, 'mode')).toHaveCount(0)
  })

  test('写操作被后端拒绝（没有权限）：只提示，弹窗留着，上架方式没有变', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN', { fault: { code: 1102, operationId: 'changeDownstreamListingMode' } })
    await card(page, 'ANONYMOUS').click()
    await pickBar(page).getByRole('button', { name: '确认切换' }).click()
    const dlg = dialog(page, '确认切换上架方式')
    await dlg.getByText('我已了解以上影响').click()
    await dlg.getByRole('button', { name: '确认切换' }).click()
    await expect(page.locator('.el-message').first()).toContainText('没有权限')
    await expect(dlg).toBeVisible()
    /* 写操作的“没有权限”只提示，不把人带到无权限页 */
    await expectPath(page, PATH)
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(card(page, 'REAL_NAME').locator('h4 .el-tag')).toHaveText(['当前'])
    await expect(statusSpans(page).first()).toHaveText('当前上架方式 实名上架')
    await expect(changeRows(page)).toHaveCount(7)
  })
})
