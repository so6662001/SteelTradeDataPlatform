/* PG-D02 ERP 接口接入：对着真实接口跑（联调）。前端不开 mock、用后端会话；这个页面的接口在 sdp-downstream-api 上，
 * 会话和替身登录页在 sdp-biz-api 上，所以要起两个应用：
 *   E2E_LIVE=<sdp-biz-api 的地址> DEV_PROXY_DOWNSTREAM=<sdp-downstream-api 的地址> pnpm exec playwright test --project=live api-access
 * 没有设 DEV_PROXY_DOWNSTREAM 时这一组整个跳过：别的页面的联调只起 sdp-biz-api，不带这个文件名跑 --project=live 时不会被它拖红。
 * 跑之前先 e2e/live/api-access.live.sh seed（给种子企业 9200011 放一条已通过的准入，并删掉上一次留下的），跑完 clean。
 *
 * 会往数据库写什么：
 * - 业务库：种子企业 9200011 上两个名称以 E2E-T-M2-20- 开头的应用（正式环境、沙箱环境各一个）和它们的密钥（密文），
 *   还有这家企业“创建应用与密钥”这一步入驻进度。没有删除应用的接口，靠 api-access.live.sh clean 删。
 * - 审计库：每次登录、每次创建、轮换、改白名单、停用、启用各一条（审计只能追加，删不了）。
 * 调用日志是开放接入网关写的，网关还没有，所以联调里日志是空的：看的就是“空着并写明没有记录”。
 *
 * 密钥：这里拿到的是后端真的生成的密钥。只在内存里比对，任何断言都不把它放进期望值或报错文字里（比对结果先变成真假再断言），
 * 不留截图和操作录像；从窗口里读走的同时把页面上那一格换成占位的字，用例失败时 Playwright 写的页面快照里也没有它。 */
import { test as base, type Locator, type Page } from '@playwright/test'
import { expect, expectPath } from '../support/fixtures'
import { pagePath } from '../support/registry'

const PATH = pagePath('downstream', 'api-access')
const PREFIX = 'E2E-T-M2-20-'
/* 应用名称最长二十个字，前缀占了十二个 */
const PROD_APP = `${PREFIX}正式上传`
const SANDBOX_APP = `${PREFIX}沙箱联调`
const SOURCE = { code: 'SRC-E2E-M220', name: `${PREFIX}联调来源` }
const GRAIN_TEXT: Record<string, string> = { LINE: '行级模式', DAILY_SUMMARY: '日汇总模式' }

/* 和 support/fixtures.ts 一样盯着页面：脚本报错、控制台 error、失败的请求都算用例失败。
 * 这里有故意让后端拒绝的操作（同一个来源系统再建一个应用），用例先把预料中的那一条登记进 expected，别的照样算失败。 */
const test = base.extend<{ expected: string[]; watch: void }>({
  expected: async ({}, use) => {
    await use([])
  },
  watch: [
    async ({ page, expected }, use, testInfo) => {
      const problems: string[] = []
      page.on('pageerror', (e) => problems.push(`页面脚本报错：${e.message}`))
      page.on('console', (m) => {
        if (m.type() === 'error' && !m.text().startsWith('Failed to load resource')) problems.push(`控制台 error：${m.text()}`)
      })
      page.on('response', (r) => {
        const url = new URL(r.url())
        if (r.status() >= 400 && url.pathname !== '/favicon.ico') problems.push(`${r.request().method()} ${url.pathname} ${r.status()}`)
      })
      page.on('requestfailed', (r) => {
        if (r.failure()?.errorText !== 'net::ERR_ABORTED') problems.push(`请求没有发出去：${r.url()} ${r.failure()?.errorText}`)
      })
      await use()
      /* 用例失败时 Playwright 在收尾时还会给页面留一份整页快照：先把页面上的东西清空，快照里什么都没有 */
      if (testInfo.status !== testInfo.expectedStatus) await page.evaluate(() => document.body.replaceChildren()).catch(() => {})
      expect(problems, '除了登记过的，页面上不应该有脚本报错、控制台 error 或失败的请求').toEqual(expected)
    },
    { auto: true },
  ],
})

test.use({ trace: 'off', screenshot: 'off', video: 'off' })
test.skip(!process.env.DEV_PROXY_DOWNSTREAM, '没有设 DEV_PROXY_DOWNSTREAM（sdp-downstream-api 的地址），这个页面的联调不跑')

type Env = 'PROD' | 'SANDBOX'
interface AppDto {
  appId: string
  name: string
  sourceSystem: string
  appKey: string
  status: 'ENABLED' | 'ROTATING' | 'DISABLED'
  disabledBy?: string
  secretPrefix: string
  secretTail: string
  secretExpiresOn: string
  parallelUntil?: string
  whitelistEnabled: boolean
  whitelist: string[]
  lastCalledAt?: string
}
interface AppListDto {
  quota: { ratePerMinute: number; batchMaxRows: number }
  defaultParallelDays: number
  logRetentionDays: number
  items: AppDto[]
}

/** 用页面现在的登录态直接问后端（走的是同一个开发服务器的转发）。返回原文，好查里面有没有不该有的字 */
async function apiText(page: Page, path: string): Promise<string> {
  const res = await page.request.get(path)
  expect(res.status(), `GET ${path}`).toBe(200)
  return res.text()
}
async function api<T>(page: Page, path: string): Promise<T> {
  return (JSON.parse(await apiText(page, path)) as { data: T }).data
}
const listApps = (page: Page, env: Env): Promise<AppListDto> => api<AppListDto>(page, `/api/downstream/access/apps?env=${env}`)
async function appOf(page: Page, env: Env, name: string): Promise<AppDto> {
  const found = (await listApps(page, env)).items.filter((a) => a.name === name)
  expect(found, `后端${env}环境里名称是 ${name} 的应用`).toHaveLength(1)
  return found[0]!
}
async function grainOf(page: Page, env: Env, sourceSystem: string): Promise<string> {
  const list = await api<{ items: { sourceSystem: string; grain: string }[] }>(page, `/api/downstream/upload-settings/grain?env=${env}`)
  const g = list.items.find((s) => s.sourceSystem === sourceSystem)?.grain
  return g ? GRAIN_TEXT[g]! : '—'
}

/** 走替身登录页：点种子账号那一行的“以它登录”，登录后回到这个页面 */
async function login(page: Page, account: string): Promise<void> {
  await page.goto(`/stub/identity/login?redirect=${encodeURIComponent(PATH)}`)
  await page.locator('tr').filter({ has: page.locator(`td:text-is("${account}")`) }).getByRole('button', { name: '以它登录' }).click()
}
async function openAs(page: Page, account: string): Promise<void> {
  await login(page, account)
  await expectPath(page, PATH)
  await expect(page.locator('.stp-page-head h1')).toHaveText('ERP 接口接入')
  await expect(block(page, 'apps').locator('.el-loading-mask')).toHaveCount(0)
}

const block = (page: Page, name: string): Locator => page.locator(`[data-block="${name}"]`)
const appRows = (page: Page): Locator => block(page, 'apps').locator('.el-table__body tr.el-table__row')
const appRow = (page: Page, name: string): Locator => appRows(page).filter({ has: page.locator(`td b:text-is("${name}")`) })
const logRows = (page: Page): Locator => block(page, 'logs').locator('.el-table__body tr.el-table__row')
const dialog = (page: Page, title: string): Locator => page.locator('.el-dialog').filter({ has: page.locator('.el-dialog__title', { hasText: title }) })
const lastMessage = (page: Page): Locator => page.locator('.el-message').last()

async function switchTo(page: Page, env: Env): Promise<void> {
  await block(page, 'env').locator('.el-radio-button', { hasText: env === 'PROD' ? '正式环境' : '沙箱环境' }).click()
  await expect(block(page, 'apps').locator('.card-title small')).toContainText(env === 'PROD' ? '正式环境' : '沙箱环境')
  await expect(block(page, 'apps').locator('.el-loading-mask')).toHaveCount(0)
}
async function choose(page: Page, select: Locator, label: string | RegExp): Promise<void> {
  await select.click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: label }).click()
}

/** “请保存密钥”窗口里完整的密钥：读走的同时把页面上那一格换成占位的字。
 * 用例失败时 Playwright 会把当时的页面快照写进 test-results（error-context.md，关掉截图和录像也照写）；
 * 读走就换掉，后面不管在哪一步失败，快照里都没有它。样子不对也只说不对，不把它写进报错。 */
async function readSecret(dlg: Locator, prefix: string): Promise<string> {
  const text = await dlg.locator('[data-role="secret-full"]').evaluate((el) => {
    const shown = (el.textContent ?? '').trim()
    el.textContent = '（用例已读走）'
    return shown
  })
  await expect(dlg).toBeVisible()
  expect(new RegExp(`^${prefix}[0-9a-f]{32}$`).test(text), `窗口里的密钥应该是 ${prefix} 加 32 位十六进制`).toBe(true)
  return text
}
/** 勾“已保存”、点完成，然后看这把密钥哪儿都不剩：页面上、浏览器的存储里、后端再给的应用列表里 */
async function confirmSavedAndCheckGone(page: Page, dlg: Locator, secret: string, env: Env): Promise<void> {
  const done = dlg.getByRole('button', { name: '完成' })
  await expect(done).toBeDisabled()
  await page.keyboard.press('Escape')
  await expect(dlg).toBeVisible()
  await dlg.locator('.el-checkbox').click()
  await done.click()
  await expect(dlg).toBeHidden()
  /* 放密钥的那一格整个没有了（上面读走时换掉的只是它里面的字），页面别处也没有 */
  await expect(page.locator('[data-role="secret-full"]')).toHaveCount(0)
  expect((await page.content()).includes(secret), '关窗以后页面上不应该再有完整的密钥').toBe(false)
  const stored = await page.evaluate((s) => {
    const dump = (st: Storage): string => Array.from({ length: st.length }, (_, i) => `${st.key(i)}=${st.getItem(st.key(i)!)}`).join('\n')
    return (dump(window.localStorage) + dump(window.sessionStorage) + document.cookie).includes(s)
  }, secret)
  expect(stored, '密钥明文不许落进浏览器的存储').toBe(false)
  expect((await apiText(page, `/api/downstream/access/apps?env=${env}`)).includes(secret), '后端的应用列表里不应该有完整的密钥').toBe(false)
}

test.describe.configure({ mode: 'serial' })

test.describe('ERP 接口接入 · 联调', () => {
  test('开始时两个环境里都没有这个任务的应用；页面上的应用和后端的一样多，空着的写明空着；调用日志是空的', async ({ page }) => {
    await openAs(page, 'dn_integrator')
    for (const env of ['PROD', 'SANDBOX'] as const) {
      await switchTo(page, env)
      const list = await listApps(page, env)
      expect(list.items.filter((a) => a.name.startsWith(PREFIX)), `${env} 里上一次留下的应用（先跑 api-access.live.sh seed）`).toEqual([])
      await expect(appRows(page)).toHaveCount(list.items.length)
      if (!list.items.length) await expect(block(page, 'apps').locator('[data-role="apps-empty"]')).toContainText('里还没有应用。点“创建应用”为一个来源系统建立应用并生成密钥。')
      await expect(logRows(page)).toHaveCount(0)
      await expect(block(page, 'logs').locator('[data-role="logs-empty"]')).toHaveText('当前筛选条件下没有调用记录')
      await expect(block(page, 'logs').locator('.card-title small')).toHaveText(`${env === 'PROD' ? '正式环境' : '沙箱环境'} · 保留近 ${list.logRetentionDays} 天`)
    }
    /* 现在没有接口的几样：地址、联调状态、调试，联调时也是“—”和点不了 */
    await expect(block(page, 'env').locator('.addr .code')).toHaveText('—')
    await expect(page.getByRole('button', { name: '转交给接口对接员' })).toBeDisabled()
    await expect(block(page, 'debug').getByRole('button', { name: '发送请求' })).toBeDisabled()
  })

  test('正式环境创建应用：密钥只完整展示这一次；关窗后只剩掩码，页面、存储、后端的列表里都没有明文；限流和到期日是后端给的', async ({ page }) => {
    await openAs(page, 'dn_integrator')
    await page.locator('.stp-page-head').getByRole('button', { name: '创建应用' }).click()
    const dlg = dialog(page, '创建应用')
    await expect(dlg.locator('.el-tag').first()).toHaveText('正式环境')
    await dlg.getByPlaceholder('例如：上海分公司 ERP 上传').fill(PROD_APP)
    await dlg.getByPlaceholder('编码，例如 SRC-SH').fill(SOURCE.code)
    await dlg.getByPlaceholder('名称，例如：上海分公司 ERP').fill(SOURCE.name)
    await dlg.locator('.el-radio', { hasText: '2 年' }).click()
    await dlg.getByRole('button', { name: '创建并生成密钥' }).click()

    const secretDlg = dialog(page, '应用已创建 · 请保存密钥')
    const secret = await readSecret(secretDlg, 'sk_live_')
    await expect(dlg).toBeHidden()
    await confirmSavedAndCheckGone(page, secretDlg, secret, 'PROD')

    const list = await listApps(page, 'PROD')
    const app = await appOf(page, 'PROD', PROD_APP)
    expect(app.status).toBe('ENABLED')
    expect(app.secretTail, '后端给的末四位就是那把密钥的末四位').toBe(secret.slice(-4))
    const row = appRow(page, PROD_APP)
    await expect(row.locator('td').nth(0)).toContainText(`${SOURCE.code} ${SOURCE.name} · ${await grainOf(page, 'PROD', SOURCE.code)}`)
    await expect(row.locator('td').nth(1)).toHaveText(app.appKey)
    await expect(row.locator('td').nth(2)).toContainText(`sk_live_••••••••${app.secretTail}`)
    await expect(row.locator('td').nth(2)).toContainText(`到期 ${app.secretExpiresOn}`)
    await expect(row.locator('td').nth(3)).toHaveText('启用')
    await expect(row.locator('td').nth(4)).toHaveText('未开启')
    await expect(row.locator('td').nth(5)).toHaveText(`${list.quota.ratePerMinute.toLocaleString('en-US')} 次/分钟`)
    await expect(row.locator('td').nth(6)).toHaveText('尚未调用')
    /* 两年：到期日在一年半以后 */
    expect(Date.parse(app.secretExpiresOn) - Date.now()).toBeGreaterThan(540 * 86400_000)

    /* 刷新以后也要不回来 */
    await page.reload()
    await expect(appRow(page, PROD_APP)).toBeVisible()
    expect((await page.content()).includes(secret)).toBe(false)
  })

  test('同一个来源系统在同一个环境里再建一个应用：后端拒绝（3846），只提示，弹窗留着，不出密钥窗口', async ({ page, expected }) => {
    await openAs(page, 'dn_integrator')
    const before = (await listApps(page, 'PROD')).items.length
    await page.locator('.stp-page-head').getByRole('button', { name: '创建应用' }).click()
    const dlg = dialog(page, '创建应用')
    await dlg.getByPlaceholder('例如：上海分公司 ERP 上传').fill(`${PREFIX}重复来源`)
    await dlg.getByPlaceholder('编码，例如 SRC-SH').fill(SOURCE.code)
    await dlg.getByPlaceholder('名称，例如：上海分公司 ERP').fill(SOURCE.name)
    expected.push('POST /api/downstream/access/apps 409')
    await dlg.getByRole('button', { name: '创建并生成密钥' }).click()
    await expect(lastMessage(page)).toContainText('这个来源系统在这个环境里已经有应用了')
    await expect(dlg).toBeVisible()
    await expect(page.locator('[data-role="secret-full"]')).toHaveCount(0)
    await dlg.getByRole('button', { name: '取消' }).click()
    expect((await listApps(page, 'PROD')).items).toHaveLength(before)
    await expect(appRows(page)).toHaveCount(before)
  })

  test('沙箱环境创建应用：来源系统能直接选正式环境里登记过的那个；密钥是 sk_test_ 开头；联调状态清单多出这个来源系统的一列', async ({ page }) => {
    await openAs(page, 'dn_integrator')
    await switchTo(page, 'SANDBOX')
    await block(page, 'apps').getByRole('button', { name: '创建应用' }).click()
    const dlg = dialog(page, '创建应用')
    await expect(dlg.locator('.el-tag').first()).toHaveText('沙箱环境')
    await dlg.getByPlaceholder('例如：上海分公司 ERP 上传').fill(SANDBOX_APP)
    /* 默认就选中了另一个环境里登记过、这个环境里还没有应用的来源系统，不用再填编码和名称 */
    await expect(dlg.locator('.el-select')).toContainText(`${SOURCE.code} ${SOURCE.name}`)
    await expect(dlg.locator('[data-role="new-source"]')).toHaveCount(0)
    await dlg.getByRole('button', { name: '创建并生成密钥' }).click()

    const secretDlg = dialog(page, '应用已创建 · 请保存密钥')
    const secret = await readSecret(secretDlg, 'sk_test_')
    await confirmSavedAndCheckGone(page, secretDlg, secret, 'SANDBOX')

    const app = await appOf(page, 'SANDBOX', SANDBOX_APP)
    expect(app.sourceSystem).toBe(SOURCE.code)
    await expect(appRow(page, SANDBOX_APP).locator('td').nth(2)).toContainText(`sk_test_••••••••${app.secretTail}`)
    const sandboxSources = (await listApps(page, 'SANDBOX')).items.map((a) => a.sourceSystem)
    await expect(block(page, 'checklist').locator('.el-table__header th')).toHaveCount(2 + sandboxSources.length)
    await expect(block(page, 'checklist').locator('.el-table__header th').filter({ hasText: SOURCE.code })).toHaveText(`${SOURCE.code}（${await grainOf(page, 'SANDBOX', SOURCE.code)}）`)
    /* 正式环境的应用没有被动到 */
    expect((await appOf(page, 'PROD', PROD_APP)).status).toBe('ENABLED')
  })

  test('轮换密钥：并行期选 3 天，新密钥只展示一次、和后端给的末四位对得上；表里带“新旧并行至”，并行期内不能再轮换', async ({ page }) => {
    await openAs(page, 'dn_integrator')
    const old = await appOf(page, 'PROD', PROD_APP)
    const list = await listApps(page, 'PROD')
    await appRow(page, PROD_APP).getByRole('button', { name: '轮换密钥' }).click()
    const dlg = dialog(page, '轮换密钥')
    await expect(dlg).toContainText(`sk_live_••••••••••••${old.secretTail}`)
    await expect(dlg).toContainText(`默认 ${list.defaultParallelDays} 天`)
    await choose(page, dlg.locator('.el-select'), /^3 天$/)
    await expect(dlg.locator('.tip-box')).toContainText('新旧密钥并行 3 天')
    await dlg.getByRole('button', { name: '确认轮换' }).click()

    const secretDlg = dialog(page, '密钥已轮换 · 请保存新密钥')
    const secret = await readSecret(secretDlg, 'sk_live_')
    const app = await appOf(page, 'PROD', PROD_APP)
    expect(app.status).toBe('ROTATING')
    expect(app.secretTail).toBe(secret.slice(-4))
    expect(app.parallelUntil, '轮换中的应用后端给并行期到哪天').toBeTruthy()
    /* 并行 3 天：旧密钥有效到的那一天在今天之后 2 到 3 天之间（看现在几点、时区在哪） */
    const days = (Date.parse(app.parallelUntil!) - Date.now()) / 86400_000
    expect(days).toBeGreaterThan(1)
    expect(days).toBeLessThan(3.5)
    await expect(secretDlg.locator('.tip-box')).toHaveText(`旧密钥继续有效至 ${app.parallelUntil} 24:00（新旧并行 3 天），之后自动失效。`)
    await confirmSavedAndCheckGone(page, secretDlg, secret, 'PROD')

    const row = appRow(page, PROD_APP)
    await expect(row.locator('td').nth(2)).toContainText(`sk_live_••••••••${app.secretTail}`)
    await expect(row.locator('td').nth(2)).toContainText(`新旧并行至 ${app.parallelUntil}`)
    await expect(row.locator('td').nth(3)).toHaveText('启用')
    await expect(row.getByRole('button', { name: '轮换密钥' })).toBeDisabled()
  })

  test('维护 IP 白名单：添加两条保存，表里和后端都是开启、两条；再关掉', async ({ page }) => {
    await openAs(page, 'dn_integrator')
    await appRow(page, PROD_APP).getByRole('button', { name: '白名单' }).click()
    const dlg = dialog(page, 'IP 白名单')
    await expect(dlg.locator('.ip-list .el-tag')).toHaveCount(0)
    const input = dlg.getByPlaceholder('例如 58.210.36.20 或 58.210.36.0/28')
    await dlg.locator('.el-switch').click()
    await input.fill('203.0.113.7')
    await dlg.getByRole('button', { name: '添加' }).click()
    await input.fill('198.51.100.0/28')
    await input.press('Enter')
    await expect(dlg.locator('.ip-list .el-tag')).toHaveText(['203.0.113.7', '198.51.100.0/28'])
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(dlg).toBeHidden()
    await expect(lastMessage(page)).toContainText('IP 白名单已保存，立即生效')
    await expect(appRow(page, PROD_APP).locator('td').nth(4)).toHaveText('已开启 · 2 个')
    const saved = await appOf(page, 'PROD', PROD_APP)
    expect(saved.whitelistEnabled).toBe(true)
    expect(saved.whitelist).toEqual(['203.0.113.7', '198.51.100.0/28'])
    /* 改白名单不动状态和密钥 */
    expect(saved.status).toBe('ROTATING')

    await appRow(page, PROD_APP).getByRole('button', { name: '白名单' }).click()
    await expect(dlg.locator('.ip-list .el-tag')).toHaveText(['203.0.113.7', '198.51.100.0/28'])
    await dlg.locator('.el-switch').click()
    await dlg.getByRole('button', { name: '保存' }).click()
    await expect(dlg).toBeHidden()
    await expect(appRow(page, PROD_APP).locator('td').nth(4)).toHaveText('未开启')
    expect((await appOf(page, 'PROD', PROD_APP)).whitelistEnabled).toBe(false)
  })

  test('停用和启用（沙箱环境的应用）：先确认；后端的状态跟着变；停用了的不能轮换', async ({ page }) => {
    await openAs(page, 'dn_integrator')
    await switchTo(page, 'SANDBOX')
    const row = appRow(page, SANDBOX_APP)
    const box = page.locator('.el-message-box')
    await row.getByRole('button', { name: '停用' }).click()
    await expect(box.locator('.el-message-box__title')).toHaveText(`停用应用“${SANDBOX_APP}”`)
    await box.getByRole('button', { name: '取消' }).click()
    expect((await appOf(page, 'SANDBOX', SANDBOX_APP)).status).toBe('ENABLED')

    await row.getByRole('button', { name: '停用' }).click()
    await box.getByRole('button', { name: '确认停用' }).click()
    await expect(lastMessage(page)).toContainText('应用已停用')
    await expect(row.locator('td').nth(3)).toHaveText('已停用')
    await expect(row.getByRole('button', { name: '轮换密钥' })).toBeDisabled()
    const disabled = await appOf(page, 'SANDBOX', SANDBOX_APP)
    expect(disabled.status).toBe('DISABLED')
    expect(disabled.disabledBy).toBe('ENTERPRISE')

    await row.getByRole('button', { name: '启用' }).click()
    await box.getByRole('button', { name: '确认启用' }).click()
    await expect(lastMessage(page)).toContainText('应用已启用')
    await expect(row.locator('td').nth(3)).toHaveText('启用')
    await expect(row.getByRole('button', { name: '轮换密钥' })).toBeEnabled()
    expect((await appOf(page, 'SANDBOX', SANDBOX_APP)).status).toBe('ENABLED')
  })

  test('接口调用日志：后端没有记录，页面空着并写明；筛选项里有这个来源系统，换筛选条件还是空的，不编数据', async ({ page }) => {
    await openAs(page, 'dn_integrator')
    const logs = block(page, 'logs')
    const mine = await api<{ items: unknown[]; nextCursor?: string }>(page, '/api/downstream/access/call-logs?env=PROD')
    expect(mine.items, '网关还没有，后端没有调用日志').toEqual([])
    await expect(logRows(page)).toHaveCount(0)
    await expect(logs.locator('[data-role="logs-empty"]')).toHaveText('当前筛选条件下没有调用记录')
    await choose(page, logs.locator('[data-role="log-source"]'), new RegExp(`^${SOURCE.code}$`))
    await choose(page, logs.locator('[data-role="log-result"]'), /^失败$/)
    await expect(logRows(page)).toHaveCount(0)
    await expect(logs.locator('[data-role="logs-empty"]')).toHaveText('当前筛选条件下没有调用记录')
    await logs.getByRole('button', { name: '刷新' }).click()
    await expect(logRows(page)).toHaveCount(0)
    await expect(logs.getByRole('button', { name: '加载更多' })).toHaveCount(0)
  })

  test('数据管理员只读：看得到两个环境的应用（密钥是掩码），没有创建、轮换、白名单、停用的按钮', async ({ page }) => {
    await openAs(page, 'dn_data')
    const app = await appOf(page, 'PROD', PROD_APP)
    await expect(appRow(page, PROD_APP).locator('td').nth(2)).toContainText(`sk_live_••••••••${app.secretTail}`)
    await expect(appRow(page, PROD_APP).locator('td').last()).toHaveText('—')
    for (const name of ['创建应用', '轮换密钥', '白名单', '停用', '启用']) {
      await expect(page.getByRole('button', { name, exact: true }), `不应该有“${name}”按钮`).toHaveCount(0)
    }
    await switchTo(page, 'SANDBOX')
    await expect(appRow(page, SANDBOX_APP)).toBeVisible()
    await expect(appRow(page, SANDBOX_APP).locator('td').last()).toHaveText('—')
  })

  test('企业管理员能操作；只读成员没有这个页面的权限', async ({ page }) => {
    await openAs(page, 'dn_admin')
    await expect(page.locator('.stp-page-head').getByRole('button', { name: '创建应用' })).toBeVisible()
    await expect(appRow(page, PROD_APP).getByRole('button')).toHaveText(['轮换密钥', '白名单', '停用'])

    await page.context().clearCookies()
    await login(page, 'dn_readonly')
    await expectPath(page, '/403')
  })
})
