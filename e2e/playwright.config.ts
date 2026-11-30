/* Playwright 的配置。三组用例：
 *   shell           tests/           三端外壳和各个页面的端到端用例（pnpm test）
 *   parity          parity/          三端外壳与原型的并排比对（pnpm parity）
 *   parity-content  parity/content/  做出来的页面，内容与原型的并排比对
 * 三组都会自己起前端的开发服务器，用完关掉；并排比对另起一个只读的静态服务来打开原型。
 *
 * 另有一组对着真实接口跑的用例（live/），平时不在：要先自己把后端起好，再
 *   E2E_LIVE=<sdp-biz-api 的地址，比如 http://127.0.0.1:19081> pnpm exec playwright test --project=live
 * 这时只有这一组，开发服务器不开 mock、用后端会话、把接口转给这个地址。 */
import { defineConfig } from '@playwright/test'
import { FRONTEND_DIR, FRONTEND_PORT, FRONTEND_URL, PROTOTYPE_DIR, PROTOTYPE_PORT, PROTOTYPE_URL, browserLaunch } from './support/env'
import { MOCK_PAGES } from './support/mock-pages'

const ci = !!process.env.CI
const browser = browserLaunch()

/** 设了就是联调：值是已经起好的 sdp-biz-api 的地址 */
const LIVE = process.env.E2E_LIVE

export default defineConfig({
  outputDir: 'test-results',
  forbidOnly: ci,
  /* 机器上还有数据库和别的任务，浏览器不多开 */
  /* 联调的用例往同一个数据库写，一个一个来 */
  workers: LIVE ? 1 : Number(process.env.E2E_WORKERS || 2),
  fullyParallel: !LIVE,
  retries: 0,
  timeout: 30_000,
  expect: { timeout: 5_000 },
  reporter: [
    ['list'],
    ['html', { outputFolder: 'playwright-report', open: 'never' }],
    ['junit', { outputFile: 'test-results/junit.xml' }],
  ],
  use: {
    ...browser,
    baseURL: FRONTEND_URL,
    locale: 'zh-CN',
    timezoneId: 'Asia/Shanghai',
    viewport: { width: 1440, height: 900 },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: LIVE ? [{ name: 'live', testDir: 'live' }] : [
    { name: 'shell', testDir: 'tests' },
    /* 并排比对分两步：先逐页量（parity-pages），量完再汇总成差异清单（parity）。跑 parity 会自动先跑 parity-pages */
    { name: 'parity-pages', testDir: 'parity', testMatch: 'pages.spec.ts' },
    { name: 'parity', testDir: 'parity', testMatch: 'report.spec.ts', dependencies: ['parity-pages'] },
    /* 做出来的页面，内容和原型的并排比对：一个页面一个文件，放在 parity/content/ 下 */
    { name: 'parity-content', testDir: 'parity/content' },
  ],
  webServer: [
    {
      /* 开发模式才有本地的开发会话。端口被占用就直接报错，不换端口、不借用别人起的服务 */
      command: `pnpm exec vite --host 127.0.0.1 --port ${FRONTEND_PORT} --strictPort`,
      cwd: FRONTEND_DIR,
      /* 后端应用没有起：已经做出来的页面走前端的 mock。要对着真实接口跑时自己给 VITE_MOCK（比如 off） */
      env: LIVE
        ? { VITE_MOCK: 'off', VITE_SESSION_SOURCE: 'api', VITE_LOGIN_URL: '/stub/identity/login', DEV_PROXY_BIZ: LIVE }
        : { VITE_MOCK: process.env.VITE_MOCK ?? MOCK_PAGES.join(',') },
      url: FRONTEND_URL,
      reuseExistingServer: false,
      timeout: 120_000,
      stdout: 'ignore',
      stderr: 'pipe',
    },
    {
      command: `node support/static-server.mjs ${JSON.stringify(PROTOTYPE_DIR)} ${PROTOTYPE_PORT}`,
      url: `${PROTOTYPE_URL}/index.html`,
      reuseExistingServer: false,
      timeout: 30_000,
      stdout: 'ignore',
      stderr: 'pipe',
    },
  ],
})
