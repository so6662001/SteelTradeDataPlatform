/* 三端的入口：从 / 和 /<端> 进来，都落到这个端的首页，外壳上的端名称、页面标题、面包屑对得上登记。 */
import { expect, expectPath, test } from '../support/fixtures'
import { PORTALS, PORTAL_KEYS, expectedHome, fullAccessRole, pageOf, pagePath, type Identity } from '../support/registry'

for (const portal of PORTAL_KEYS) {
  const id: Identity = { portal, role: fullAccessRole(portal) }
  const home = pageOf(portal, PORTALS[portal].home)

  test.describe(`${PORTALS[portal].name}的入口`, () => {
    for (const entry of ['/', `/${portal}`]) {
      test(`从 ${entry} 进到首页“${home.title}”`, async ({ page, shell }) => {
        await shell.signInAs(id)
        await page.goto(entry)

        expect(expectedHome(id), '登记表里端的首页').toBe(home.key)
        await expectPath(page, pagePath(portal, home.key))
        await expect(page.locator('.stp-portal-badge')).toHaveText(PORTALS[portal].name)
        await expect(page.locator('.stp-page-head h1')).toHaveText(home.title)
        await expect(page.locator('.stp-header .el-breadcrumb__inner')).toHaveText(['货袋子', '数据板块', PORTALS[portal].name, home.title])
        await expect(page.locator('.stp-side .stp-menu-item.active')).toHaveCount(1)
        await expect(shell.menuItem(findTitle(portal, home.key))).toHaveClass(/active/)
        await expect(page).toHaveTitle(new RegExp(`^${home.title} · `))
      })
    }

    test('点侧栏顶上的标志回到首页', async ({ page, shell }) => {
      await shell.signInAs(id)
      const other = PORTALS[portal].menu.flatMap((g) => g.items).find((m) => m.key !== home.key && !m.gate)!
      await page.goto(pagePath(portal, other.key))
      await expectPath(page, pagePath(portal, other.key))
      await page.locator('.stp-side .stp-logo').click()
      await expectPath(page, pagePath(portal, home.key))
    })
  })
}

function findTitle(portal: Identity['portal'], key: string): string {
  return PORTALS[portal].menu.flatMap((g) => g.items).find((m) => m.key === key)!.title
}
