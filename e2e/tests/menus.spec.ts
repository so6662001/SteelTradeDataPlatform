/* 每个端的每个菜单项：点得开，地址、页面标题、面包屑、浏览器标题、侧栏高亮都对得上登记。
 * 用能进全部页面的角色，上游把价格闸口打开（量价视图受闸口控制），这样登记表里的菜单全部出现。 */
import { expect, expectPath, test } from '../support/fixtures'
import { PORTALS, PORTAL_KEYS, expectedMenu, fullAccessRole, pageOf, pagePath, pagesOf, type Identity } from '../support/registry'

for (const portal of PORTAL_KEYS) {
  const id: Identity = { portal, role: fullAccessRole(portal), priceGateOpen: true, hasSteelQual: true }
  const groups = PORTALS[portal].menu

  test.describe(`${PORTALS[portal].name}的菜单`, () => {
    test('侧栏的分组、名称、顺序与登记一致，登记的页面都在菜单里', async ({ page, shell }) => {
      await shell.signInAs(id)
      await page.goto(`/${portal}`)
      await expect(page.locator('.stp-side .stp-menu-item').first()).toBeVisible()

      expect(expectedMenu(id), '这个身份应该看到登记表里的全部菜单').toEqual(groups.map((g) => ({ group: g.group, items: g.items })))
      expect(await shell.sidebar()).toEqual(groups.map((g) => ({ group: g.group, items: g.items.map((m) => m.title) })))

      /* 登记的页面和菜单一一对应：没有进不了菜单的页面，也没有指向不存在页面的菜单 */
      const menuKeys = groups.flatMap((g) => g.items.map((m) => m.key)).sort()
      expect(menuKeys).toEqual(pagesOf(portal).map((p) => p.key).sort())

      for (const m of groups.flatMap((g) => g.items)) {
        const phase = shell.menuItem(m.title).locator('.stp-menu-phase')
        if (m.phase) await expect(phase).toHaveText(m.phase)
        else await expect(phase).toHaveCount(0)
      }
    })

    for (const m of groups.flatMap((g) => g.items)) {
      const page_ = pageOf(portal, m.key)
      test(`点开“${m.title}”`, async ({ page, shell }) => {
        await shell.signInAs(id)
        /* 从另一个页面点过来，确实走了一次菜单的跳转 */
        const from = groups.flatMap((g) => g.items).find((x) => x.key !== m.key)!
        await page.goto(pagePath(portal, from.key))
        await expect(page.locator('.stp-page-head h1')).toHaveText(pageOf(portal, from.key).title)

        await shell.menuItem(m.title).click()

        await expectPath(page, pagePath(portal, m.key))
        await expect(page.locator('.stp-page-head h1')).toHaveText(page_.title)
        await expect(page.locator('.stp-header .el-breadcrumb__inner').last()).toHaveText(page_.title)
        await expect(page).toHaveTitle(`${page_.title} · ${PORTALS[portal].name} · 钢贸上下游数据平台`)
        await expect(page.locator('.stp-side .stp-menu-item.active')).toHaveCount(1)
        await expect(shell.menuItem(m.title)).toHaveClass(/active/)
        await expect(page.locator('.stp-footer')).toBeVisible()

        /* 页面还没开发的，占位视图上写着由哪个页面编号实现；开发好以后这一段自动不再检查 */
        const placeholder = page.locator('.stp-placeholder')
        if (await placeholder.count()) await expect(placeholder.locator('.stp-placeholder-id')).toHaveText(page_.pageId)

        /* 水印只出现在登记了水印的页面上 */
        await expect(page.locator('.stp-watermark')).toHaveCount(page_.watermark ? 1 : 0)
      })
    }
  })
}
