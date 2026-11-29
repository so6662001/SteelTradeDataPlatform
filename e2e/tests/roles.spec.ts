/* 角色：每个角色只看得到登记表里它能进的菜单；无权的页面直接输地址是无权限页；别的端的地址也是无权限页。
 * 这些只是页面入口的体验，数据权限由服务端判定（后端自己的测试管）。 */
import { expect, expectPath, test } from '../support/fixtures'
import {
  PORTALS,
  PORTAL_KEYS,
  PORTAL_ROLES,
  ROLE_NAMES,
  expectedHome,
  expectedMenu,
  fullAccessRole,
  pageOf,
  pagePath,
  pagesOf,
  roleCanEnter,
  type Identity,
} from '../support/registry'

async function expectForbidden(page: import('@playwright/test').Page): Promise<void> {
  await expectPath(page, '/403')
  await expect(page.locator('.stp-system-page .el-result__title')).toHaveText('没有权限')
  /* 无权限页不带外壳，看不到任何菜单 */
  await expect(page.locator('.stp-side')).toHaveCount(0)
}

for (const portal of PORTAL_KEYS) {
  for (const role of PORTAL_ROLES[portal]) {
    const id: Identity = { portal, role, priceGateOpen: true, hasSteelQual: true }
    const denied = pagesOf(portal).filter((p) => !roleCanEnter(portal, p.key, role))
    const allowed = pagesOf(portal).filter((p) => roleCanEnter(portal, p.key, role))

    test.describe(`${PORTALS[portal].name} · ${ROLE_NAMES[role]}（${role}）`, () => {
      test('侧栏只有这个角色能进的菜单，进来落在它的首页', async ({ page, shell }) => {
        await shell.signInAs(id)
        await page.goto(`/${portal}`)

        const home = expectedHome(id)
        expect(home, '登记表里这个角色至少能进一个页面').not.toBeNull()
        await expectPath(page, pagePath(portal, home!))
        await expect(page.locator('.stp-user .meta b')).toContainText(ROLE_NAMES[role])

        const want = expectedMenu(id).map((g) => ({ group: g.group, items: g.items.map((m) => m.title) }))
        expect(await shell.sidebar()).toEqual(want)
        for (const p of denied) {
          await expect(page.locator(`.stp-side a[href="${pagePath(portal, p.key)}"]`), `不应该有“${p.title}”的菜单`).toHaveCount(0)
        }
      })

      test(`能进的 ${allowed.length} 个页面直接输地址都进得去`, async ({ page, shell }) => {
        await shell.signInAs(id)
        for (const p of allowed) {
          await page.goto(pagePath(portal, p.key))
          await expectPath(page, pagePath(portal, p.key))
          await expect(page.locator('.stp-page-head h1')).toHaveText(p.title)
        }
      })

      if (denied.length > 0) {
        test(`无权的 ${denied.length} 个页面直接输地址都是无权限页`, async ({ page, shell }) => {
          await shell.signInAs(id)
          for (const p of denied) {
            await page.goto(pagePath(portal, p.key))
            await expectForbidden(page)
          }
        })
      }
    })
  }

  test(`${PORTALS[portal].name}的身份输别的端的地址是无权限页`, async ({ page, shell }) => {
    await shell.signInAs({ portal, role: fullAccessRole(portal) })
    for (const other of PORTAL_KEYS.filter((k) => k !== portal)) {
      for (const path of [`/${other}`, pagePath(other, PORTALS[other].home)]) {
        await page.goto(path)
        await expectForbidden(page)
      }
    }
  })
}

test.describe('切换', () => {
  test('在开发会话面板里换角色，菜单跟着变，原来能进的页面变成无权限页', async ({ page, shell }) => {
    const portal = 'upstream'
    const admin: Identity = { portal, role: fullAccessRole(portal) }
    /* 找一个比管理员少一些菜单的角色，以及一个管理员能进、它不能进的页面 */
    const lesser = PORTAL_ROLES[portal].find((r) => pagesOf(portal).some((p) => !p.roles.includes(r)))!
    const lost = pagesOf(portal).find((p) => !p.roles.includes(lesser) && !PORTALS[portal].menu.some((g) => g.items.some((m) => m.key === p.key && m.gate)))!

    await shell.signInAs(admin)
    await page.goto(pagePath(portal, lost.key))
    await expect(page.locator('.stp-page-head h1')).toHaveText(lost.title)
    expect((await shell.sidebar()).flatMap((g) => g.items)).toEqual(expectedMenu(admin).flatMap((g) => g.items.map((m) => m.title)))

    await shell.setInPanel('role', lesser)

    /* 面板切换后在原地址重新加载：这个角色进不了这个页面 */
    await expectForbidden(page)
    await page.goto(`/${portal}`)
    const now: Identity = { portal, role: lesser }
    await expectPath(page, pagePath(portal, expectedHome(now)!))
    expect((await shell.sidebar()).flatMap((g) => g.items)).toEqual(expectedMenu(now).flatMap((g) => g.items.map((m) => m.title)))
    await expect(page.locator(`.stp-side a[href="${pagePath(portal, lost.key)}"]`)).toHaveCount(0)
  })

  /* 受价格闸口控制的菜单（量价视图）：只在闸口开放、资格大类里有钢材时出现（UP-70、UP-114、UP-115） */
  for (const [priceGateOpen, hasSteelQual] of [
    [false, true],
    [true, false],
    [true, true],
  ] as const) {
    const shown = priceGateOpen && hasSteelQual
    test(`价格闸口${priceGateOpen ? '已开放' : '未开放'}、资格大类${hasSteelQual ? '有钢材' : '只有非钢材'}：受闸口控制的菜单${shown ? '出现' : '不出现'}`, async ({ page, shell }) => {
      const portal = 'upstream'
      const gated = PORTALS[portal].menu.flatMap((g) => g.items).filter((m) => m.gate)
      expect(gated.length, '登记表里受价格闸口控制的菜单').toBeGreaterThan(0)
      const id: Identity = { portal, role: fullAccessRole(portal), priceGateOpen, hasSteelQual }

      await shell.signInAs(id)
      await page.goto(`/${portal}`)
      await expect(page.locator('.stp-side .stp-menu-item').first()).toBeVisible()
      expect((await shell.sidebar()).flatMap((g) => g.items)).toEqual(expectedMenu(id).flatMap((g) => g.items.map((m) => m.title)))
      for (const m of gated) {
        await expect(page.locator(`.stp-side a[href="${pagePath(portal, m.key)}"]`)).toHaveCount(shown ? 1 : 0)
      }
    })
  }

  test('页头的“切换身份”换到另一个端，落在那个端的首页', async ({ page, shell }) => {
    const from = 'upstream'
    const to = 'downstream'
    await shell.signInAs({ portal: from, role: fullAccessRole(from) })
    await page.goto(`/${from}`)
    await expect(page.locator('.stp-portal-badge')).toHaveText(PORTALS[from].name)

    await page.locator('.stp-header .stp-header-tool', { hasText: '切换身份' }).hover()
    const item = page.locator('.el-dropdown-menu__item', { hasText: PORTALS[to].name })
    await expect(item).toBeVisible()
    /* 当前所在的端在下拉里是不可点的 */
    await expect(page.locator('.el-dropdown-menu__item', { hasText: PORTALS[from].name })).toHaveClass(/is-disabled/)
    await item.click()

    await expectPath(page, pagePath(to, PORTALS[to].home))
    await expect(page.locator('.stp-portal-badge')).toHaveText(PORTALS[to].name)
    await expect(page.locator('.stp-page-head h1')).toHaveText(pageOf(to, PORTALS[to].home).title)
  })
})
