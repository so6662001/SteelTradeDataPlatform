/* 没有登录、地址不存在。 */
import { expect, expectPath, test } from '../support/fixtures'
import { PORTALS, PORTAL_KEYS, fullAccessRole, pageOf, pagePath } from '../support/registry'

test.describe('没有登录', () => {
  for (const portal of PORTAL_KEYS) {
    const home = pagePath(portal, PORTALS[portal].home)
    test(`打开${PORTALS[portal].name}的页面，转到未登录页并记下原来要去的地址`, async ({ page, shell }) => {
      await shell.signInAs(null)
      await page.goto(home)

      await expectPath(page, '/login')
      expect(new URL(page.url()).searchParams.get('redirect')).toBe(home)
      await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('尚未登录或登录已失效')
      await expect(page.getByRole('button', { name: '去登录' })).toBeVisible()
      /* 未登录页不带外壳：看不到菜单、端名称、用户信息 */
      await expect(page.locator('.stp-side')).toHaveCount(0)
      await expect(page.locator('.stp-header')).toHaveCount(0)
    })
  }

  test('打开入口 / 也是未登录页', async ({ page, shell }) => {
    await shell.signInAs(null)
    await page.goto('/')
    await expectPath(page, '/login')
    await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('尚未登录或登录已失效')
  })

  test('点“去登录”，登录后回到原来要去的页面', async ({ page, shell }) => {
    /* 开发会话的“登录”只是把本地状态改成已登录；真的登录接入以后这里换成替身登录页 */
    const portal = 'upstream'
    const target = pageOf(portal, 'pool')
    await shell.signInAs(null)
    await page.goto(pagePath(portal, target.key))
    await expectPath(page, '/login')

    await page.getByRole('button', { name: '去登录' }).click()

    await expectPath(page, pagePath(portal, target.key))
    await expect(page.locator('.stp-page-head h1')).toHaveText(target.title)
  })

  test('登录后的跳转地址只认站内地址', async ({ page, shell }) => {
    await shell.signInAs(null)
    await page.goto('/login?redirect=' + encodeURIComponent('https://example.com/evil'))
    await page.getByRole('button', { name: '去登录' }).click()
    await expect.poll(() => new URL(page.url()).origin).toBe(new URL(test.info().project.use.baseURL!).origin)
    await expect(page.locator('.stp-side')).toBeVisible()
  })

  test('已经登录的人打开未登录页，直接回首页', async ({ page, shell }) => {
    const portal = 'admin'
    await shell.signInAs({ portal, role: fullAccessRole(portal) })
    await page.goto('/login')
    await expectPath(page, pagePath(portal, PORTALS[portal].home))
  })
})

test('地址不对应任何页面时是“页面不存在”', async ({ page, shell }) => {
  await shell.signInAs({ portal: 'upstream', role: fullAccessRole('upstream') })
  await page.goto('/upstream/no-such-page')
  await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('页面不存在')
  await page.getByRole('button', { name: '回到首页' }).click()
  await expectPath(page, pagePath('upstream', PORTALS.upstream.home))
})
