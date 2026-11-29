/* 用例里“应该是什么”的依据：直接读前端的登记（frontend/src/config/），不在用例里另写一份菜单、标题、角色。
 * 前端自己的守卫测试（frontend/tests/prototype/）保证这份登记与原型逐项一致。
 * 这里只按登记推算“某个身份应该看到哪些菜单、能进哪些页面”，规则是照 PRD 另写的一遍，不引用前端的判断代码，
 * 这样前端的判断写错了，用例能发现。 */
import { PORTALS, menuItems, type MenuItem } from '../../frontend/src/config/menus'
import { PAGES, type PageDef } from '../../frontend/src/config/pages'
import { LOCK_TEXT } from '../../frontend/src/config/qual-lock'
import { PORTAL_KEYS, PORTAL_ROLES, ROLE_NAMES, type Portal, type RoleCode } from '../../frontend/src/config/roles'

export { LOCK_TEXT, PAGES, PORTALS, PORTAL_KEYS, PORTAL_ROLES, ROLE_NAMES, menuItems }
export type { MenuItem, PageDef, Portal, RoleCode }

/** 页面右下角开发会话面板里的状态，和 frontend/src/session/dev/dev-source.ts 的 DevState 是同一个结构 */
export interface DevState {
  loggedIn: boolean
  portal: Portal
  role: Record<Portal, RoleCode>
  qualStatus: 'none' | 'wait1' | 'more' | 'wait2' | 'rejected' | 'ok' | 'paused' | 'expired' | 'revoked'
  hasSteelQual: boolean
  priceGateOpen: boolean
}

export function pageOf(portal: Portal, key: string): PageDef {
  const page = PAGES.find((p) => p.portal === portal && p.key === key)
  if (!page) throw new Error(`登记表里没有页面 ${portal}/${key}`)
  return page
}

export function pagePath(portal: Portal, key: string): string {
  return `/${portal}/${key}`
}

export function pagesOf(portal: Portal): PageDef[] {
  return PAGES.filter((p) => p.portal === portal)
}

/** 这个角色能进的页面（只看角色，不看资格和闸口） */
export function roleCanEnter(portal: Portal, key: string, role: RoleCode): boolean {
  return pageOf(portal, key).roles.includes(role)
}

/** 能进这个端全部页面的角色。登记表里每个端都应该有一个（企业管理员、超级管理员） */
export function fullAccessRole(portal: Portal): RoleCode {
  const role = PORTAL_ROLES[portal].find((r) => pagesOf(portal).every((p) => p.roles.includes(r)))
  if (!role) throw new Error(`登记表里 ${portal} 没有能进全部页面的角色`)
  return role
}

export interface Identity {
  portal: Portal
  role: RoleCode
  qualStatus?: DevState['qualStatus']
  hasSteelQual?: boolean
  priceGateOpen?: boolean
}

/** 侧栏里应该出现的菜单，按分组。规则：角色能进的页面才列出；量价视图还要价格闸口已开放、资格大类里有钢材（UP-70、UP-114、UP-115）；
 * 一个分组里一项都没有时，分组标题也不出现。 */
export function expectedMenu(id: Identity): { group: string; items: MenuItem[] }[] {
  const gateOk = id.portal === 'upstream' && (id.priceGateOpen ?? false) && (id.hasSteelQual ?? true)
  return PORTALS[id.portal].menu
    .map((g) => ({
      group: g.group,
      items: g.items.filter((m) => (!m.gate || gateOk) && roleCanEnter(id.portal, m.key, id.role)),
    }))
    .filter((g) => g.items.length > 0)
}

export function expectedMenuItems(id: Identity): MenuItem[] {
  return expectedMenu(id).flatMap((g) => g.items)
}

/** 进入所在端以后的首页：端的首页能进就是它，否则是菜单里第一个能进的；
 * 上游没有取得厂家资格时，是第一个不需要资格的页面（UP-113）。 */
export function expectedHome(id: Identity): string | null {
  const visible = expectedMenuItems(id)
  const noQual = id.portal === 'upstream' && (id.qualStatus ?? 'ok') !== 'ok'
  const usable = noQual ? visible.filter((m) => m.free) : visible
  const home = usable.find((m) => m.key === PORTALS[id.portal].home) ?? usable[0]
  return home ? home.key : null
}

/** 把身份写成开发会话的状态 */
export function devState(id: Identity | null): DevState {
  const role: Record<Portal, RoleCode> = {
    upstream: fullAccessRole('upstream'),
    downstream: fullAccessRole('downstream'),
    admin: fullAccessRole('admin'),
  }
  if (id) role[id.portal] = id.role
  return {
    loggedIn: id !== null,
    portal: id?.portal ?? 'upstream',
    role,
    qualStatus: id?.qualStatus ?? 'ok',
    hasSteelQual: id?.hasSteelQual ?? true,
    priceGateOpen: id?.priceGateOpen ?? false,
  }
}
