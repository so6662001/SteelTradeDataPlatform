/* 守卫性检查（a）：三端的菜单与原型一致。
 * 原型各页的侧栏都由 assets/js/app.js 里的 PORTALS 渲染，这里把原型的脚本真的载入，读出 PORTALS，
 * 逐项比对分组、名称、顺序、链接、图标和标记：原型有的必须有，不能多，不能改名，不能调顺序。 */
import { describe, expect, it } from 'vitest'
import type { Component } from 'vue'
import { PORTALS, findMenuItem, menuItems } from '@/config/menus'
import { PAGES, routePath } from '@/config/pages'
import { PORTAL_KEYS } from '@/config/roles'
import { routes } from '@/router/routes'
import { loadPrototype, readProto, type ProtoMenuItem } from '../helpers/prototype'

const { STP } = loadPrototype()
const iconName = (c: Component): string => (c as { name?: string }).name ?? ''

describe('菜单与原型一致', () => {
  it('端的个数、标识和先后与原型一致', () => {
    expect(Object.keys(PORTALS)).toEqual(Object.keys(STP.PORTALS))
    expect([...PORTAL_KEYS]).toEqual(Object.keys(STP.PORTALS))
    expect(Object.keys(STP.PORTALS)).toEqual(['upstream', 'downstream', 'admin'])
  })

  it.each(PORTAL_KEYS.map((k) => [k]))('%s：端的名称、主色、首页与原型一致', (portal) => {
    const mine = PORTALS[portal]
    const proto = STP.PORTALS[portal]
    expect(mine.name).toBe(proto.name)
    expect(mine.color).toBe(proto.color)
    expect(mine.home + '.html').toBe(proto.home)
  })

  it.each(PORTAL_KEYS.map((k) => [k]))('%s：分组的名称、个数、顺序与原型一致', (portal) => {
    expect(PORTALS[portal].menu.map((g) => g.group)).toEqual(STP.PORTALS[portal].menu.map((g) => g.group))
  })

  it.each(PORTAL_KEYS.map((k) => [k]))('%s：每个分组里菜单项的标识、名称、顺序、图标、标记与原型逐项一致，不多不少', (portal) => {
    const protoGroups = STP.PORTALS[portal].menu
    const mineGroups = PORTALS[portal].menu
    expect(mineGroups).toHaveLength(protoGroups.length)
    protoGroups.forEach((pg, gi) => {
      const mg = mineGroups[gi]
      const flat = (m: ProtoMenuItem): Record<string, unknown> => ({ key: m.key, title: m.title, icon: m.icon, gate: !!m.gate, free: !!m.free, phase: m.phase ?? '' })
      const mine = mg.items.map((m) => ({ key: m.key, title: m.title, icon: iconName(m.icon), gate: !!m.gate, free: !!m.free, phase: m.phase ?? '' }))
      expect(mine, `${portal} / ${pg.group}`).toEqual(pg.items.map(flat))
    })
  })

  it('原型菜单项上没有这里没处理的标记', () => {
    const known = ['key', 'title', 'icon', 'gate', 'free', 'phase']
    for (const portal of PORTAL_KEYS) {
      for (const g of STP.PORTALS[portal].menu) for (const m of g.items) expect(Object.keys(m).filter((k) => !known.includes(k)), m.title).toEqual([])
    }
  })

  it('菜单项的链接：原型是“<标识>.html”，这里是路由“/<端>/<标识>”，每一项都有对应的路由', () => {
    const paths = routes.map((r) => r.path)
    for (const portal of PORTAL_KEYS) {
      for (const g of STP.PORTALS[portal].menu) {
        for (const m of g.items) {
          expect(readProto(`${portal}/${m.key}.html`).length, `${portal}/${m.key}.html`).toBeGreaterThan(0)
          expect(paths, m.title).toContain(routePath(portal, m.key))
          expect(findMenuItem(portal, m.key)?.title).toBe(m.title)
        }
      }
    }
  })

  it('菜单项与页面一一对应：三端共 39 项，每个页面恰好在菜单里出现一次', () => {
    const all = PORTAL_KEYS.flatMap((p) => menuItems(p).map((m) => `${p}/${m.key}`))
    expect(all).toHaveLength(39)
    expect(new Set(all).size).toBe(39)
    expect([...all].sort()).toEqual(PAGES.map((p) => `${p.portal}/${p.key}`).sort())
    expect(PORTAL_KEYS.map((p) => menuItems(p).length)).toEqual([11, 13, 15])
  })

  it('几个不许改的名字原样保留', () => {
    expect(PORTALS.upstream.name).toBe('上游厂家端')
    expect(PORTALS.downstream.name).toBe('下游钢贸端')
    expect(PORTALS.admin.name).toBe('平台运营后台')
    expect(findMenuItem('upstream', 'demo')?.title).toBe('模拟数据演示看板')
    const titles = PORTAL_KEYS.flatMap((p) => menuItems(p).map((m) => m.title))
    for (const t of titles) expect(t).not.toMatch(/钢企/)
  })

  it('标记与原型一致：量价视图受价格闸口控制；厂家资格认证和演示看板不需要资格；邀请下级经销商是二期', () => {
    const marked = (flag: 'gate' | 'free' | 'phase'): string[] => PORTAL_KEYS.flatMap((p) => menuItems(p).filter((m) => m[flag]).map((m) => `${p}/${m.key}`))
    expect(marked('gate')).toEqual(['upstream/price'])
    expect(marked('free').sort()).toEqual(['upstream/demo', 'upstream/qualification'])
    expect(marked('phase')).toEqual(['downstream/invite'])
    expect(findMenuItem('downstream', 'invite')?.phase).toBe('二期')
  })
})
