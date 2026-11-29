/* 资格前置拦截（UP-113）：上游没有取得厂家资格时，除“厂家资格认证”和“模拟数据演示看板”外的页面都被拦到资格拦截页。
 * 拦截页上的文字取自 frontend/src/config/qual-lock.ts；哪些页面不拦，取自菜单登记里的 free。 */
import { expect, expectPath, lockCard, test } from '../support/fixtures'
import { LOCK_TEXT, PORTALS, ROLE_NAMES, expectedHome, fullAccessRole, pageOf, pagePath, pagesOf, type DevState, type Identity } from '../support/registry'

const portal = 'upstream'
const role = fullAccessRole(portal)
const items = PORTALS[portal].menu.flatMap((g) => g.items)
const free = items.filter((m) => m.free)
const needQual = items.filter((m) => !m.free && !m.gate)

/* 资格状态在拦截页上归成哪种说法（待初审、待复核对用户都是“正在审核”） */
const KIND: Record<Exclude<DevState['qualStatus'], 'ok'>, keyof typeof LOCK_TEXT> = {
  none: 'none',
  wait1: 'wait',
  wait2: 'wait',
  more: 'more',
  rejected: 'rejected',
  paused: 'paused',
  expired: 'expired',
  revoked: 'revoked',
}

test.describe('没有厂家资格的上游', () => {
  test('登记表里有不需要资格的页面，也有需要资格的页面', () => {
    expect(free.length).toBeGreaterThan(0)
    expect(needQual.length).toBeGreaterThan(0)
  })

  for (const [status, kind] of Object.entries(KIND) as [Exclude<DevState['qualStatus'], 'ok'>, keyof typeof LOCK_TEXT][]) {
    const id: Identity = { portal, role, qualStatus: status }
    const target = pageOf(portal, PORTALS[portal].home)

    test(`资格状态 ${status}：进首页被拦到资格拦截页，说明原因并给出去向`, async ({ page, shell }) => {
      await shell.signInAs(id)
      await page.goto(pagePath(portal, target.key))

      await expectPath(page, `/upstream/locked/${target.key}`)
      /* 外壳照常，内容区换成拦截卡片；被拦的页面本身没有加载 */
      await expect(page.locator('.stp-page-head h1')).toHaveText(target.title)
      await expect(page.locator('.stp-placeholder')).toHaveCount(0)
      const card = lockCard(page)
      await expect(card.locator('h3')).toHaveText(`${LOCK_TEXT[kind].text}，暂时不能使用“${target.title}”`)
      await expect(card.locator('p.muted')).toHaveText(LOCK_TEXT[kind].body)
      await expect(card.locator('.el-button--primary')).toHaveText(LOCK_TEXT[kind].action)
      await expect(card.getByRole('button', { name: '看演示看板' })).toBeVisible()
      /* 被拦的页面登记了水印的话，拦截页照样铺水印（与原型一致）；没登记的没有 */
      await expect(page.locator('.stp-watermark')).toHaveCount(target.watermark ? 1 : 0)
    })
  }

  test('进入口落在第一个不需要资格的页面；需要资格的菜单带锁，不需要的不带', async ({ page, shell }) => {
    const id: Identity = { portal, role, qualStatus: 'none' }
    await shell.signInAs(id)
    await page.goto(`/${portal}`)

    expect(expectedHome(id)).toBe(free[0]!.key)
    await expectPath(page, pagePath(portal, free[0]!.key))
    await expect(page.locator('.stp-page-head h1')).toHaveText(pageOf(portal, free[0]!.key).title)

    for (const m of needQual) await expect(shell.menuItem(m.title).locator('.el-icon')).toHaveCount(2)
    for (const m of free) await expect(shell.menuItem(m.title).locator('.el-icon')).toHaveCount(1)
  })

  test('每个需要资格的页面，直接输地址和点菜单都被拦住', async ({ page, shell }) => {
    await shell.signInAs({ portal, role, qualStatus: 'none' })
    for (const m of needQual) {
      await page.goto(pagePath(portal, m.key))
      await expectPath(page, `/upstream/locked/${m.key}`)
      await expect(lockCard(page).locator('h3')).toContainText(`暂时不能使用“${pageOf(portal, m.key).title}”`)
      await expect(page.locator('.stp-watermark')).toHaveCount(pageOf(portal, m.key).watermark ? 1 : 0)
    }
    await page.goto(pagePath(portal, free[0]!.key))
    const first = needQual[0]!
    await shell.menuItem(first.title).click()
    await expectPath(page, `/upstream/locked/${first.key}`)
    await expect(shell.menuItem(first.title)).toHaveClass(/active/)
  })

  test('不需要资格的页面照常能进；拦截页上的两个去向点得通', async ({ page, shell }) => {
    await shell.signInAs({ portal, role, qualStatus: 'none' })
    for (const m of free) {
      await page.goto(pagePath(portal, m.key))
      await expectPath(page, pagePath(portal, m.key))
      await expect(page.locator('.stp-page-head h1')).toHaveText(pageOf(portal, m.key).title)
    }

    const target = needQual[0]!
    await page.goto(pagePath(portal, target.key))
    await lockCard(page).getByRole('button', { name: '看演示看板' }).click()
    await expectPath(page, '/upstream/demo')

    await page.goto(pagePath(portal, target.key))
    await lockCard(page).locator('.el-button--primary').click()
    await expectPath(page, '/upstream/qualification')
  })

  test('先看角色再看资格：角色本来就进不了的页面是无权限页，不是资格拦截页', async ({ page, shell }) => {
    const lesser = pagesOf(portal)
      .flatMap((p) => p.roles)
      .find((r) => needQual.some((m) => !pageOf(portal, m.key).roles.includes(r)))!
    const denied = needQual.find((m) => !pageOf(portal, m.key).roles.includes(lesser))!
    await shell.signInAs({ portal, role: lesser, qualStatus: 'none' })
    await page.goto(pagePath(portal, denied.key))
    await expectPath(page, '/403')
    await expect(page.locator('.el-result__title'), `${ROLE_NAMES[lesser]}进“${denied.title}”`).toHaveText('没有权限')
  })

  test('资格已通过的人打开拦截页的地址，直接进真正的页面', async ({ page, shell }) => {
    const target = needQual[0]!
    await shell.signInAs({ portal, role, qualStatus: 'ok' })
    await page.goto(`/upstream/locked/${target.key}`)
    await expectPath(page, pagePath(portal, target.key))
  })

  test('在开发会话面板里把资格改成“已通过”，原来被拦的页面进得去了', async ({ page, shell }) => {
    const target = needQual[0]!
    await shell.signInAs({ portal, role, qualStatus: 'none' })
    await page.goto(pagePath(portal, target.key))
    await expectPath(page, `/upstream/locked/${target.key}`)

    await shell.setInPanel('qualStatus', 'ok')

    await expectPath(page, pagePath(portal, target.key))
    await expect(lockCard(page).locator('h3')).toHaveCount(0)
  })
})

test('别的端不受厂家资格影响', async ({ page, shell }) => {
  /* 开发会话里资格状态是上游才有的；换到下游，同一份状态下页面照常能进 */
  await shell.signInAs({ portal: 'downstream', role: fullAccessRole('downstream'), qualStatus: 'none' })
  await page.goto('/downstream')
  await expectPath(page, pagePath('downstream', PORTALS.downstream.home))
  await expect(lockCard(page).locator('h3')).toHaveCount(0)
})
