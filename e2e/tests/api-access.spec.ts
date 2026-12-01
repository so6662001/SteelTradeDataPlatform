/* PG-D02 ERP 接口接入（下游经销端）。页面的接口走前端的 mock（support/mock-pages.ts 里登记了这个页面），
 * mock 的示例数据是原型页面上的那些；改过的数据放在浏览器内存里，每个用例打开页面时都是原型的样子。
 * 这里按 docs/prd/07-page-specs.md PG-D02 的“主要操作”逐个走一遍：创建应用、轮换密钥、维护 IP 白名单能做；
 * 发送调试请求、查看批次处理结果、转交给接口对接员现在没有接口，看的是“点不了并说明在等什么”。
 * 再看只读角色、无权限、加载中、出错几种状态，以及密钥明文不落浏览器的存储。
 * 对着真实接口的用例在 live/api-access.live.spec.ts。 */
import { type Locator, type Page } from '@playwright/test'
import { expect, expectPath, test } from '../support/fixtures'
import { pagePath, type RoleCode } from '../support/registry'

const PATH = pagePath('downstream', 'api-access')

interface MockSettings {
  fault?: { code: number; operationId?: string }
  delay?: number
}

async function openPage(page: Page, shell: { signInAs(id: { portal: 'downstream'; role: RoleCode }): Promise<void> }, role: RoleCode, mock: MockSettings = {}): Promise<void> {
  await shell.signInAs({ portal: 'downstream', role })
  await page.addInitScript(
    ([settings]) => {
      if (window.sessionStorage.getItem('e2e-access-seeded')) return
      window.sessionStorage.setItem('e2e-access-seeded', '1')
      /* 出错模拟和延迟：和开发设置面板里设的是同一份（frontend/src/mock/settings.ts） */
      if (settings) window.localStorage.setItem('stp-mock', settings)
    },
    [mock.fault || mock.delay ? JSON.stringify({ switch: null, fault: mock.fault ?? null, delay: mock.delay ?? 0 }) : ''] as const,
  )
  await page.goto(PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('ERP 接口接入')
}

const block = (page: Page, name: string): Locator => page.locator(`[data-block="${name}"]`)
const appRows = (page: Page): Locator => block(page, 'apps').locator('.el-table__body tr.el-table__row')
const appRow = (page: Page, name: string): Locator => appRows(page).filter({ has: page.locator(`td b:text-is("${name}")`) })
const logRows = (page: Page): Locator => block(page, 'logs').locator('.el-table__body tr.el-table__row')
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })

/** 点开下拉，在弹出的选项里点一项 */
async function choose(page: Page, select: Locator, label: string | RegExp): Promise<void> {
  await select.click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: label }).click()
}

/** 浏览器的存储里有没有这串字（localStorage、sessionStorage、Cookie） */
async function inBrowserStorage(page: Page, needle: string): Promise<boolean> {
  return page.evaluate((s) => {
    const dump = (st: Storage): string => Array.from({ length: st.length }, (_, i) => `${st.key(i)}=${st.getItem(st.key(i)!)}`).join('\n')
    return (dump(window.localStorage) + dump(window.sessionStorage) + document.cookie).includes(s)
  }, needle)
}

/** “请保存密钥”窗口里完整的密钥：读走的同时把页面上那一格换成占位的字。
 * 用例失败时 Playwright 会把当时的页面快照写进 test-results（error-context.md，关掉截图和录像也照写）；读走就换掉，
 * 后面不管在哪一步失败，快照里都没有它。样子不对也只说不对：密钥不进断言的期望值和报错文字（先比成真假再断言）。
 * mock 的密钥是现编的，也照这个规矩，和联调用例（live/api-access.live.spec.ts）一个写法。 */
async function readSecret(full: Locator): Promise<string> {
  const text = await full.evaluate((el) => {
    const shown = (el.textContent ?? '').trim()
    el.textContent = '（用例已读走）'
    return shown
  })
  await expect(full).toBeVisible()
  expect(/^sk_live_[0-9a-f]{32}$/.test(text), '窗口里的密钥应该是 sk_live_ 加 32 位十六进制').toBe(true)
  return text
}

/* 这个文件里有会把密钥完整显示在页面上的用例。虽然 mock 的密钥是现编的，出错时也不留页面截图和操作录像，
 * 免得养成“密钥进了截图”的习惯；出错了看报错里的断言和行号。 */
test.use({ trace: 'off', screenshot: 'off' })
/* 收尾时 Playwright 给失败的用例再留的那一份整页快照：先把页面上的东西清空（不跳转，免得多出不相干的报错） */
test.afterEach(async ({ page }, testInfo) => {
  if (testInfo.status !== testInfo.expectedStatus) await page.evaluate(() => document.body.replaceChildren()).catch(() => {})
})

test.describe('ERP 接口接入 · 接口对接员', () => {
  test('页面的区块齐全：环境条、应用管理、联调状态清单、接口文档中心、接入约定速查、在线调试和签名校验工具、接口调用日志', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')

    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['转交给接口对接员', '创建应用'])
    await expect(block(page, 'env').locator('.el-radio-button')).toHaveText(['正式环境', '沙箱环境'])
    await expect(block(page, 'env').locator('.tip-box')).toContainText('正式环境：上传的数据经规则过滤与质量校验后入库。')

    await expect(block(page, 'apps').locator('.el-table__header th')).toHaveText(['应用 / 来源系统', '应用标识 AppKey', '密钥', '状态', 'IP 白名单', '限流', '最近调用时间', '操作'])
    await expect(appRows(page)).toHaveCount(2)
    await expect(appRow(page, '总部 ERP 上传')).toContainText('sk_live_••••••••7f3a')
    await expect(appRow(page, '无锡分公司上传')).toContainText('新旧并行至 2026-11-27')
    await expect(appRow(page, '总部 ERP 上传')).toContainText('1,200 次/分钟')

    await expect(block(page, 'checklist').locator('.el-table__body tr.el-table__row')).toHaveCount(10)
    await expect(block(page, 'checklist').locator('.el-table__header th')).toHaveText(['联调项', '接口', 'SRC-HQ（行级模式）', 'SRC-WX（行级模式）'])
    await expect(block(page, 'docs')).toContainText('接口文档中心')
    await expect(block(page, 'quick-ref').locator('dt')).toHaveText(['鉴权', '防重放', '幂等', '批量限制', '处理方式', '字段最小化', '报送达标'])
    await expect(page.locator('#debug-card .el-tabs__item')).toHaveText(['在线调试（沙箱）', '签名校验工具'])

    await expect(block(page, 'logs').locator('.el-table__header th')).toHaveText(['调用时间', '来源系统', '接口', '批次号', '条数', '结果', '提示', '耗时'])
    await expect(logRows(page)).toHaveCount(13)
    /* 只有技术信息：整页没有吨位、金额这类业务数值的列 */
    expect((await page.locator('.stp-content .el-table__header').allTextContents()).join(' ')).not.toMatch(/吨|金额|单价|销量/)
  })

  test('切换环境：应用、调用日志、提示都换成沙箱环境的', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    await block(page, 'env').locator('.el-radio-button', { hasText: '沙箱环境' }).click()
    await expect(block(page, 'env').locator('.tip-box')).toContainText('沙箱环境：地址与密钥独立于正式环境')
    await expect(appRows(page).locator('td b')).toHaveText(['总部 ERP 联调', '无锡分公司联调'])
    await expect(appRow(page, '总部 ERP 联调')).toContainText('sk_test_••••••••0b6d')
    await expect(logRows(page)).toHaveCount(5)
    await expect(block(page, 'logs').locator('.card-title small')).toHaveText('沙箱环境 · 保留近 30 天')
  })

  test('创建应用：登记新的来源系统，密钥只完整展示这一次，不勾“已保存”关不掉；关掉以后只剩掩码，存储里没有', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    await page.locator('.stp-page-head').getByRole('button', { name: '创建应用' }).click()
    const dlg = dialog(page, '创建应用')
    await expect(dlg.locator('.el-tag').first()).toHaveText('正式环境')
    const submit = dlg.getByRole('button', { name: '创建并生成密钥' })
    await expect(submit).toBeDisabled()
    await dlg.getByPlaceholder('例如：上海分公司 ERP 上传').fill('上海分公司上传')
    await dlg.getByPlaceholder('编码，例如 SRC-SH').fill('src sh')
    await dlg.getByPlaceholder('名称，例如：上海分公司 ERP').fill('上海分公司 ERP')
    await submit.click()
    await expect(page.locator('.el-message').last()).toContainText('来源系统编码须以大写字母开头')
    await dlg.getByPlaceholder('编码，例如 SRC-SH').fill('SRC-SH')
    await dlg.locator('.el-radio', { hasText: '2 年' }).click()
    await submit.click()

    const secretDlg = dialog(page, '应用已创建 · 请保存密钥')
    await expect(secretDlg).toBeVisible()
    await expect(dlg).toBeHidden()
    const full = secretDlg.locator('[data-role="secret-full"]')
    const secret = await readSecret(full)
    await expect(secretDlg.locator('.el-dialog__headerbtn')).toHaveCount(0)
    /* 按 Esc、点遮罩都关不掉 */
    await page.keyboard.press('Escape')
    await page.mouse.click(5, 5)
    await expect(secretDlg).toBeVisible()
    const done = secretDlg.getByRole('button', { name: '完成' })
    await expect(done).toBeDisabled()
    await secretDlg.locator('.el-checkbox').click()
    await done.click()
    await expect(secretDlg).toBeHidden()
    /* 放密钥的那一格整个没有了（读走时换掉的只是它里面的字） */
    await expect(page.locator('[data-role="secret-full"]')).toHaveCount(0)

    await expect(appRows(page)).toHaveCount(3)
    await expect(appRow(page, '上海分公司上传')).toContainText(`sk_live_••••••••${secret.slice(-4)}`)
    await expect(appRow(page, '上海分公司上传')).toContainText('到期 2028-11-24')
    expect((await page.content()).includes(secret), '关窗以后页面上不应该再有完整的密钥').toBe(false)
    expect(await inBrowserStorage(page, secret), '密钥明文不许落进浏览器的存储').toBe(false)
    /* 刷新以后也要不回来：后端（这里是 mock）不再给完整的密钥 */
    await page.reload()
    await expect(appRows(page).first()).toBeVisible()
    expect((await page.content()).includes(secret), '刷新以后页面上也不应该有完整的密钥').toBe(false)
  })

  test('轮换密钥：选并行期，新密钥只展示一次并写明旧密钥有效到哪天；表里带“新旧并行至”，并行期内不能再轮换', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    /* 已经在轮换中的那个应用点不了 */
    await expect(appRow(page, '无锡分公司上传').getByRole('button', { name: '轮换密钥' })).toBeDisabled()

    await appRow(page, '总部 ERP 上传').getByRole('button', { name: '轮换密钥' }).click()
    const dlg = dialog(page, '轮换密钥')
    await expect(dlg).toContainText('sk_live_••••••••••••7f3a')
    await expect(dlg.locator('.tip-box')).toContainText('新旧密钥并行 7 天')
    await choose(page, dlg.locator('.el-select'), /^3 天$/)
    await expect(dlg.locator('.tip-box')).toContainText('新旧密钥并行 3 天')
    await dlg.getByRole('button', { name: '确认轮换' }).click()

    const secretDlg = dialog(page, '密钥已轮换 · 请保存新密钥')
    const full = secretDlg.locator('[data-role="secret-full"]')
    const secret = await readSecret(full)
    await expect(secretDlg.locator('.tip-box')).toHaveText('旧密钥继续有效至 2026-11-27 24:00（新旧并行 3 天），之后自动失效。')
    await secretDlg.locator('.el-checkbox').click()
    await secretDlg.getByRole('button', { name: '完成' }).click()
    await expect(secretDlg).toBeHidden()
    /* 放密钥的那一格整个没有了（读走时换掉的只是它里面的字） */
    await expect(page.locator('[data-role="secret-full"]')).toHaveCount(0)

    const row = appRow(page, '总部 ERP 上传')
    await expect(row).toContainText(`sk_live_••••••••${secret.slice(-4)}`)
    await expect(row).toContainText('新旧并行至 2026-11-27')
    await expect(row.getByRole('button', { name: '轮换密钥' })).toBeDisabled()
    expect((await page.content()).includes(secret), '关窗以后页面上不应该再有完整的密钥').toBe(false)
    expect(await inBrowserStorage(page, secret)).toBe(false)
  })

  test('维护 IP 白名单：写错的不收，添加、移除、保存以后表里跟着变', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    await appRow(page, '总部 ERP 上传').getByRole('button', { name: '白名单' }).click()
    const dlg = dialog(page, 'IP 白名单')
    await expect(dlg.locator('.ip-list .el-tag')).toHaveText(['58.210.36.18', '58.210.36.19'])
    const input = dlg.getByPlaceholder('例如 58.210.36.20 或 58.210.36.0/28')
    await input.fill('58.210.36')
    await dlg.getByRole('button', { name: '添加' }).click()
    await expect(page.locator('.el-message').last()).toContainText('请输入正确的 IP 地址或 CIDR 网段')
    await input.fill('10.8.0.0/16')
    await input.press('Enter')
    await expect(dlg.locator('.ip-list .el-tag')).toHaveText(['58.210.36.18', '58.210.36.19', '10.8.0.0/16'])
    await dlg.locator('.ip-list .el-tag').nth(1).locator('.el-tag__close').click()
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(dlg).toBeHidden()
    await expect(page.locator('.el-message').last()).toContainText('IP 白名单已保存，立即生效')
    await expect(appRow(page, '总部 ERP 上传')).toContainText('已开启 · 2 个')

    /* 关掉白名单 */
    await appRow(page, '总部 ERP 上传').getByRole('button', { name: '白名单' }).click()
    await expect(dlg.locator('.ip-list .el-tag')).toHaveText(['58.210.36.18', '10.8.0.0/16'])
    await dlg.locator('.el-switch').click()
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(appRow(page, '总部 ERP 上传')).toContainText('未开启')
  })

  test('停用和启用：先确认，状态和按钮跟着变', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    const row = appRow(page, '总部 ERP 上传')
    await row.getByRole('button', { name: '停用' }).click()
    const box = page.locator('.el-message-box')
    await expect(box.locator('.el-message-box__title')).toHaveText('停用应用“总部 ERP 上传”')
    await expect(box).toContainText('来源系统 SRC-HQ 的上传请求将被拒绝（1001 密钥无效）')
    await box.getByRole('button', { name: '取消' }).click()
    await expect(row.locator('.el-tag').first()).toHaveText('启用')

    await row.getByRole('button', { name: '停用' }).click()
    await box.getByRole('button', { name: '确认停用' }).click()
    await expect(page.locator('.el-message').last()).toContainText('应用已停用')
    await expect(row.locator('td').nth(3)).toHaveText('已停用')
    await expect(row.getByRole('button', { name: '轮换密钥' })).toBeDisabled()

    await row.getByRole('button', { name: '启用' }).click()
    await expect(box).toContainText('重新启用后，该应用可继续使用原密钥上传。')
    await box.getByRole('button', { name: '确认启用' }).click()
    await expect(page.locator('.el-message').last()).toContainText('应用已启用')
    await expect(row.locator('td').nth(3)).toHaveText('启用')
  })

  test('签名校验工具：在浏览器本地算出签名串和签名，和 ERP 端的比；不发请求', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    await page.locator('#debug-card .el-tabs__item', { hasText: '签名校验工具' }).click()
    const tool = block(page, 'sign')
    const requests: string[] = []
    page.on('request', (r) => requests.push(r.url()))
    /* 密钥是测试里现编的，分两段拼 */
    const key = 'sk_test_' + 'e2e0only0key0for0signature0tool0'
    await tool.locator('.el-form-item', { hasText: 'X-Timestamp' }).locator('input').fill('1795501800000')
    await tool.locator('.el-form-item', { hasText: 'X-Nonce' }).locator('input').fill('9f2c41d7a6b84e03')
    await tool.locator('textarea').fill('{"items":[]}')
    await tool.locator('.el-form-item', { hasText: '密钥' }).locator('input').fill(key)
    await tool.getByRole('button', { name: '计算签名' }).click()
    /* 请求体 {"items":[]} 的 SHA-256 摘要和整串的 HMAC-SHA256，是用 Node 自带的算法另算出来写在这里的 */
    const { createHash, createHmac } = await import('node:crypto')
    const str = ['POST', '/openapi/v1/sales/batch', '1795501800000', '9f2c41d7a6b84e03', createHash('sha256').update('{"items":[]}').digest('hex')].join('\n')
    const sig = createHmac('sha256', key).update(str).digest('hex')
    await expect(tool.locator('[data-role="sign-string"]')).toHaveText(str)
    await expect(tool.locator('[data-role="signature"]')).toHaveText(sig)

    await tool.locator('.el-form-item', { hasText: 'ERP 端签名' }).locator('input').fill(sig)
    await tool.getByRole('button', { name: '计算签名' }).click()
    await expect(tool.locator('[data-role="sign-match"]')).toContainText('一致：ERP 端签名与平台算法结果相同。')
    await tool.locator('.el-form-item', { hasText: 'ERP 端签名' }).locator('input').fill(sig.replace(/.$/, sig.endsWith('0') ? '1' : '0'))
    await tool.getByRole('button', { name: '计算签名' }).click()
    await expect(tool.locator('[data-role="sign-match"]')).toContainText('不一致')
    expect(requests, '签名在本地算，不应该发任何请求').toEqual([])
    expect(await inBrowserStorage(page, key)).toBe(false)
  })

  test('接口调用日志：按来源系统、按结果筛选；筛不出来写明；刷新', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    const logs = block(page, 'logs')
    await choose(page, logs.locator('[data-role="log-source"]'), /^SRC-WX$/)
    await expect(logRows(page)).toHaveCount(4)
    await choose(page, logs.locator('[data-role="log-result"]'), /^失败$/)
    await expect(logRows(page)).toHaveCount(1)
    await expect(logRows(page).first()).toContainText('HTTP 409 · 3004 上传粒度与当前设置不符')
    await expect(logRows(page).first().locator('.dot.err')).toBeVisible()

    /* 换环境：来源系统回到全部，结果的筛选留着（沙箱环境里失败的有 1 条） */
    await block(page, 'env').locator('.el-radio-button', { hasText: '沙箱环境' }).click()
    await expect(logRows(page)).toHaveCount(1)
    await expect(logRows(page).first()).toContainText('HTTP 400 · 2002 必填缺失：millName')
    await choose(page, logs.locator('[data-role="log-source"]'), /^SRC-WX$/)
    await expect(logs.locator('[data-role="logs-empty"]')).toHaveText('当前筛选条件下没有调用记录')
    await choose(page, logs.locator('[data-role="log-result"]'), /^全部结果$/)
    await expect(logRows(page)).toHaveCount(2)
    await logs.getByRole('button', { name: '刷新' }).click()
    await expect(logRows(page)).toHaveCount(2)
  })

  test('现在没有接口的四件事：转交、发送调试请求、批次处理结果、联调状态，都点不了或写“—”，并说明在等什么', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    const hand = page.getByRole('button', { name: '转交给接口对接员' })
    await expect(hand).toBeDisabled()
    await expect(hand).toHaveAttribute('title', /还没有/)

    await expect(block(page, 'env').locator('.addr .code')).toHaveText('—')
    await expect(block(page, 'env').getByRole('button', { name: '复制' })).toBeDisabled()

    const debug = block(page, 'debug')
    await expect(debug.getByRole('button', { name: '发送请求' })).toBeDisabled()
    await expect(debug.locator('[data-role="waiting"]')).toContainText('还没有')
    /* 能选接口，看这个接口要带哪些请求头 */
    await choose(page, debug.locator('.el-select').first(), 'GET /ping')
    await expect(debug.locator('.hdr-table tr').first()).toContainText('GET —/ping')
    await expect(debug.locator('.tip-box').first()).toHaveText('该接口为 GET 请求，无请求体。')

    await expect(block(page, 'checklist').locator('.el-table__body tr.el-table__row').first().locator('td')).toHaveText(['连通性与鉴权', 'GET /ping', '—', '—'])
    await expect(block(page, 'checklist').locator('[data-role="waiting"]')).toContainText('还没有')

    /* 批次号是字，不是链接 */
    await expect(logRows(page).first().locator('td').nth(3)).toHaveText('S-WX-20261123-01')
    await expect(block(page, 'logs').locator('.el-table__body a')).toHaveCount(0)
    await expect(page.locator('.el-drawer')).toHaveCount(0)
  })

  test('打开接口文档：到接口文档中心', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR')
    await block(page, 'docs').getByRole('button', { name: '打开接口文档' }).click()
    await expectPath(page, pagePath('downstream', 'api-docs'))
  })
})

test.describe('ERP 接口接入 · 别的角色和几种状态', () => {
  test('企业管理员能操作，“去申报”是通到“带动关系与报送达标”的链接', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_ADMIN')
    await expect(page.locator('.stp-page-head .actions button')).toHaveText(['转交给接口对接员', '创建应用'])
    await expect(appRow(page, '总部 ERP 上传').getByRole('button')).toHaveText(['轮换密钥', '白名单', '停用'])
    await block(page, 'quick-ref').getByRole('link', { name: '去申报 ›' }).click()
    await expectPath(page, pagePath('downstream', 'mill-relations'))
  })

  test('数据管理员只读：看得到应用和日志，没有创建、轮换、白名单、停用的按钮', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_DATA')
    await expect(appRows(page)).toHaveCount(2)
    await expect(logRows(page)).toHaveCount(13)
    for (const name of ['创建应用', '轮换密钥', '白名单', '停用', '启用']) {
      await expect(page.getByRole('button', { name, exact: true }), `不应该有“${name}”按钮`).toHaveCount(0)
    }
    await expect(appRows(page).first().locator('td').last()).toHaveText('—')
  })

  test('只读查看员没有这个页面的权限：直接输地址是无权限页', async ({ page, shell }) => {
    await shell.signInAs({ portal: 'downstream', role: 'DN_READONLY' })
    await page.goto(PATH)
    await expectPath(page, '/403')
    await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
  })

  test('加载中：数据回来以前应用表和日志表显示加载中，不显示“没有数据”', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR', { delay: 1500 })
    await expect(block(page, 'apps').locator('.el-loading-mask')).toBeVisible()
    await expect(block(page, 'logs').locator('.el-loading-mask')).toBeVisible()
    await expect(block(page, 'apps')).not.toContainText('还没有应用')
    await expect(block(page, 'logs')).not.toContainText('没有调用记录')
    await expect(appRows(page)).toHaveCount(2)
    await expect(logRows(page)).toHaveCount(13)
    await expect(block(page, 'apps').locator('.el-loading-mask')).toHaveCount(0)
  })

  test('出错：统一提示出错，应用表和日志表各自说明没有取到并给“重新加载”', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR', { fault: { code: 5002 } })
    await expect(page.locator('.el-message').first()).toContainText('服务暂不可用')
    await expect(block(page, 'apps').locator('[data-role="apps-failed"]')).toContainText('应用列表没有取到。')
    await expect(block(page, 'logs').locator('[data-role="logs-failed"]')).toContainText('调用日志没有取到。')
    await expect(block(page, 'apps').getByRole('button', { name: '重新加载' })).toBeVisible()
    await expect(block(page, 'checklist').locator('.el-table__header th')).toHaveText(['联调项', '接口'])
  })

  test('写操作被后端拒绝（没有权限）：只提示，弹窗留着，不出密钥窗口，表里没有变', async ({ page, shell }) => {
    await openPage(page, shell, 'DN_INTEGRATOR', { fault: { code: 1102, operationId: 'rotateDownstreamAccessSecret' } })
    await appRow(page, '总部 ERP 上传').getByRole('button', { name: '轮换密钥' }).click()
    const dlg = dialog(page, '轮换密钥')
    await dlg.getByRole('button', { name: '确认轮换' }).click()
    await expect(page.locator('.el-message').first()).toContainText('没有权限')
    await expect(dlg).toBeVisible()
    await expect(page.locator('[data-role="secret-full"]')).toHaveCount(0)
    /* 写操作的“没有权限”只提示，不把人带到无权限页 */
    await expectPath(page, PATH)
    await dlg.getByRole('button', { name: '取消' }).click()
    await expect(appRow(page, '总部 ERP 上传')).toContainText('sk_live_••••••••7f3a')
  })
})
