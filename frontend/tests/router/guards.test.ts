/* 守卫性检查（e）：路由守卫——没登录、换一个端的角色、没有资格时分别被拦到哪里。 */
import { afterEach, describe, expect, it } from 'vitest'
import { PORTALS, menuItems } from '@/config/menus'
import { PAGES } from '@/config/pages'
import { PORTAL_KEYS, PORTAL_ROLES, type Portal } from '@/config/roles'
import { homeRoute, lockKind, menuVisible } from '@/router/access'
import { ApiError } from '@/request'
import { pageTitle } from '@/router/guards'
import type { QualStatus, SessionInfo } from '@/session/types'
import { makeApp, resetApp, sessionOf } from '../helpers/app'

afterEach(() => resetApp())

/** 以某个会话访问某个地址，返回最后落在哪里 */
async function visit(info: SessionInfo | null, path: string): Promise<{ name: string; fullPath: string; query: Record<string, unknown>; params: Record<string, unknown>; title: string }> {
  const app = await makeApp(info, path)
  const r = app.router.currentRoute.value
  return { name: String(r.name), fullPath: r.fullPath, query: r.query, params: r.params, title: document.title }
}

const upWith = (qualStatus: QualStatus, roles: string[] = ['UP_ADMIN']): SessionInfo => sessionOf('upstream', { roles, upstream: { qualStatus, hasSteelQual: true, priceGateOpen: true } })

describe('没有登录', () => {
  it.each(PAGES.map((p) => [`/${p.portal}/${p.key}`]))('访问 %s 被拦到未登录页，并记下原来要去的地址', async (path) => {
    const r = await visit(null, path)
    expect(r.name).toBe('login-required')
    expect(r.query).toEqual({ redirect: path })
  })

  it('访问入口 /、三端入口、资格拦截页也被拦到未登录页', async () => {
    for (const path of ['/', '/upstream', '/downstream', '/admin', '/upstream/locked/dashboard']) {
      const r = await visit(null, path)
      expect(r.name, path).toBe('login-required')
      expect(r.query.redirect).toBe(path)
    }
  })

  it('原来的地址带查询参数时原样记下', async () => {
    const r = await visit(null, '/upstream/query?cat=管材&level=sx')
    expect(r.query.redirect).toBe('/upstream/query?cat=管材&level=sx')
  })

  it('未登录页、无权限页、找不到页面不需要登录就能看', async () => {
    expect((await visit(null, '/login')).name).toBe('login-required')
    expect((await visit(null, '/403')).name).toBe('forbidden')
    expect((await visit(null, '/no/such/page')).name).toBe('not-found')
  })

  it('会话只向会话来源取一次', async () => {
    const app = await makeApp(null, '/upstream/dashboard')
    await app.router.push('/downstream/home')
    await app.router.push('/admin/audit')
    expect(app.source.loads).toBe(1)
  })
})

describe('已经登录，但账号没有开通本板块的任何身份（会话接口返回 1102）', () => {
  async function deniedApp() {
    const app = await makeApp(null)
    app.source.load = async () => {
      app.source.loads++
      throw new ApiError('forbidden', '这个账号还没有开通上下游数据板块的身份', { code: 1102, status: 403, requestId: 'req-00000000000000ef' })
    }
    return app
  }

  it('哪个页面都进不了，统一到无权限页；不是空白页，也不是未登录页', async () => {
    for (const path of ['/', '/upstream', '/upstream/dashboard', '/downstream/home', '/admin/audit', '/upstream/locked/dashboard', '/login?redirect=/upstream/dashboard']) {
      const app = await deniedApp()
      await app.router.push(path)
      expect(app.router.currentRoute.value.name, path).toBe('forbidden')
      expect(app.session.denied?.requestId).toBe('req-00000000000000ef')
      resetApp()
    }
  })

  it('会话只取一次：在无权限页上再去别的页面，不会反复请求会话接口', async () => {
    const app = await deniedApp()
    await app.router.push('/upstream/dashboard')
    await app.router.push('/downstream/home')
    await app.router.push('/')
    expect(app.router.currentRoute.value.name).toBe('forbidden')
    expect(app.source.loads).toBe(1)
  })

  it('不存在的地址也到无权限页', async () => {
    const app = await deniedApp()
    await app.router.push('/no/such/page')
    expect(app.router.currentRoute.value.name).toBe('forbidden')
  })
})

describe('换一个端', () => {
  const cases: [Portal, Portal][] = [
    ['upstream', 'downstream'],
    ['upstream', 'admin'],
    ['downstream', 'upstream'],
    ['downstream', 'admin'],
    ['admin', 'upstream'],
    ['admin', 'downstream'],
  ]

  it.each(cases)('%s 的身份访问 %s 的每个页面，都被拦到无权限页', async (mine, other) => {
    const pages = PAGES.filter((p) => p.portal === other)
    expect(pages.length).toBeGreaterThan(10)
    for (const p of pages) {
      const path = `/${p.portal}/${p.key}`
      const r = await visit(sessionOf(mine), path)
      expect(r.name, path).toBe('forbidden')
      expect(r.query).toEqual({ from: path })
    }
  })

  it('访问另一个端的入口也被拦到无权限页', async () => {
    expect((await visit(sessionOf('downstream'), '/admin')).name).toBe('forbidden')
    expect((await visit(sessionOf('upstream'), '/downstream')).name).toBe('forbidden')
  })

  it('即使拿着另一个端的角色编码，也进不了另一个端的页面：以会话所在的端为准', async () => {
    const r = await visit(sessionOf('downstream', { roles: ['DN_ADMIN', 'OP_SUPER'] }), '/admin/audit')
    expect(r.name).toBe('forbidden')
  })
})

describe('同一个端里角色不够', () => {
  it('每个端的每个角色：能进的页面进得去，不能进的被拦到无权限页', async () => {
    let allowed = 0
    let denied = 0
    for (const portal of PORTAL_KEYS) {
      for (const role of PORTAL_ROLES[portal]) {
        const info = sessionOf(portal, { roles: [role], upstream: portal === 'upstream' ? { qualStatus: 'ok', hasSteelQual: true, priceGateOpen: true } : undefined })
        for (const p of PAGES.filter((x) => x.portal === portal)) {
          const path = `/${p.portal}/${p.key}`
          const r = await visit(info, path)
          if (p.roles.includes(role)) {
            expect(r.name, `${role} ${path}`).toBe(`${p.portal}-${p.key}`)
            allowed++
          } else {
            expect(r.name, `${role} ${path}`).toBe('forbidden')
            expect(r.query.from).toBe(path)
            denied++
          }
        }
      }
    }
    expect(allowed).toBeGreaterThan(50)
    expect(denied).toBeGreaterThan(50)
  })

  it('没有任何角色的账号，哪个页面都进不去，入口转到无权限页', async () => {
    const info = sessionOf('downstream', { roles: [] })
    expect((await visit(info, '/downstream/home')).name).toBe('forbidden')
    expect((await visit(info, '/')).name).toBe('forbidden')
  })
})

describe('上游没有取得厂家资格', () => {
  const NOT_OK: QualStatus[] = ['none', 'wait1', 'more', 'wait2', 'rejected', 'paused', 'expired', 'revoked']
  const gated = PAGES.filter((p) => p.portal === 'upstream' && !['qualification', 'demo'].includes(p.key))

  it.each(NOT_OK.map((s) => [s]))('资格状态 %s：需要资格的页面都被拦到资格拦截页；厂家资格认证和演示看板照常进', async (status) => {
    expect(gated).toHaveLength(9)
    for (const p of gated) {
      const r = await visit(upWith(status), `/upstream/${p.key}`)
      expect(r.name, p.key).toBe('upstream-qual-locked')
      expect(r.params.page).toBe(p.key)
      expect(r.fullPath).toBe(`/upstream/locked/${p.key}`)
    }
    expect((await visit(upWith(status), '/upstream/qualification')).name).toBe('upstream-qualification')
    expect((await visit(upWith(status), '/upstream/demo')).name).toBe('upstream-demo')
  })

  it('资格已通过：全部页面照常进', async () => {
    for (const p of PAGES.filter((x) => x.portal === 'upstream')) {
      expect((await visit(upWith('ok'), `/upstream/${p.key}`)).name).toBe(`upstream-${p.key}`)
    }
  })

  it('先看角色再看资格：角色不能进的页面是无权限，不是资格拦截', async () => {
    const r = await visit(upWith('none', ['UP_CHANNEL']), '/upstream/dashboard')
    expect(r.name).toBe('forbidden')
  })

  it('资格已通过的厂家打开拦截页的地址，直接进真正的页面', async () => {
    expect((await visit(upWith('ok'), '/upstream/locked/dashboard')).name).toBe('upstream-dashboard')
  })

  it('拦截页的地址只对需要资格的页面有效', async () => {
    expect((await visit(upWith('none'), '/upstream/locked/qualification')).name).toBe('not-found')
    expect((await visit(upWith('none'), '/upstream/locked/nothing')).name).toBe('not-found')
    expect((await visit(upWith('none', ['UP_CHANNEL']), '/upstream/locked/dashboard')).name).toBe('forbidden')
    expect((await visit(sessionOf('downstream'), '/upstream/locked/dashboard')).name).toBe('forbidden')
  })

  it('下游和运营后台不受厂家资格影响', async () => {
    expect((await visit(sessionOf('downstream'), '/downstream/home')).name).toBe('downstream-home')
    expect((await visit(sessionOf('admin'), '/admin/workbench')).name).toBe('admin-workbench')
  })

  it('资格状态归成拦截页上的几种说法：待初审、待复核都是“正在审核”', () => {
    expect(lockKind('ok')).toBeNull()
    expect(lockKind('wait1')).toBe('wait')
    expect(lockKind('wait2')).toBe('wait')
    for (const s of ['none', 'more', 'rejected', 'paused', 'expired', 'revoked'] as QualStatus[]) expect(lockKind(s)).toBe(s)
  })
})

describe('入口', () => {
  it('入口 / 和所在端的入口转到首页：上游是聚合看板，下游是工作台，运营后台是运营工作台（与原型一致）', async () => {
    expect((await visit(sessionOf('upstream'), '/')).name).toBe('upstream-dashboard')
    expect((await visit(sessionOf('upstream'), '/upstream')).name).toBe('upstream-dashboard')
    expect((await visit(sessionOf('downstream'), '/')).name).toBe('downstream-home')
    expect((await visit(sessionOf('downstream'), '/downstream')).name).toBe('downstream-home')
    expect((await visit(sessionOf('admin'), '/')).name).toBe('admin-workbench')
    expect((await visit(sessionOf('admin'), '/admin')).name).toBe('admin-workbench')
    expect(PORTAL_KEYS.map((p) => PORTALS[p].home)).toEqual(['dashboard', 'home', 'workbench'])
  })

  it('没有取得厂家资格的上游，首页是厂家资格认证', async () => {
    expect((await visit(upWith('none'), '/')).name).toBe('upstream-qualification')
    expect((await visit(upWith('wait1'), '/upstream')).name).toBe('upstream-qualification')
  })

  it('角色进不了端的首页时，首页是菜单里第一个能进的页面', async () => {
    expect((await visit(sessionOf('upstream', { roles: ['UP_CHANNEL'] }), '/')).name).toBe('upstream-dealer-invite')
    expect((await visit(sessionOf('upstream', { roles: ['UP_FINANCE'] }), '/')).name).toBe('upstream-directory')
    expect(homeRoute(sessionOf('downstream', { roles: [] }))).toEqual({ name: 'forbidden' })
  })

  it('已经登录的人打开未登录页：回到原来要去的站内地址；地址不是站内的就回首页', async () => {
    expect((await visit(sessionOf('downstream'), '/login?redirect=/downstream/ledger')).name).toBe('downstream-ledger')
    expect((await visit(sessionOf('downstream'), '/login')).name).toBe('downstream-home')
    for (const bad of ['https://evil.example/', '//evil.example/', '/\\evil.example', 'javascript:alert(1)', '/login?redirect=/login']) {
      const r = await visit(sessionOf('downstream'), '/login?redirect=' + encodeURIComponent(bad))
      expect(r.name, bad).toBe('downstream-home')
    }
  })

  it('不存在的地址到“页面不存在”', async () => {
    expect((await visit(sessionOf('upstream'), '/upstream/nothing')).name).toBe('not-found')
    expect((await visit(sessionOf('upstream'), '/whatever')).name).toBe('not-found')
  })
})

describe('菜单显示规则', () => {
  it('量价视图：价格闸口没开放不显示；开放但资格大类里没有钢材也不显示', () => {
    const price = menuItems('upstream').find((m) => m.key === 'price')!
    const up = (gate: boolean, steel: boolean): SessionInfo => sessionOf('upstream', { upstream: { qualStatus: 'ok', hasSteelQual: steel, priceGateOpen: gate } })
    expect(menuVisible('upstream', price, up(false, true))).toBe(false)
    expect(menuVisible('upstream', price, up(true, false))).toBe(false)
    expect(menuVisible('upstream', price, up(true, true))).toBe(true)
    expect(menuVisible('upstream', price, sessionOf('upstream', { upstream: undefined }))).toBe(false)
  })

  it('另一个端的菜单一项都不显示', () => {
    for (const m of menuItems('admin')) expect(menuVisible('admin', m, sessionOf('downstream', { roles: ['OP_SUPER'] }))).toBe(false)
  })
})

describe('浏览器标题', () => {
  it('页面标题 · 端的名称 · 钢贸上下游数据平台', async () => {
    expect((await visit(sessionOf('upstream'), '/upstream/pool')).title).toBe('数据来源企业名单 · 上游厂家端 · 钢贸上下游数据平台')
    expect((await visit(sessionOf('admin'), '/admin/audit')).title).toBe('审计日志 · 平台运营后台 · 钢贸上下游数据平台')
    expect((await visit(upWith('none'), '/upstream/dashboard')).title).toBe('聚合看板 · 上游厂家端 · 钢贸上下游数据平台')
    expect((await visit(null, '/upstream/pool')).title).toBe('未登录 · 钢贸上下游数据平台')
    expect((await visit(sessionOf('upstream'), '/admin/audit')).title).toBe('没有权限 · 钢贸上下游数据平台')
    expect(typeof pageTitle).toBe('function')
  })
})
