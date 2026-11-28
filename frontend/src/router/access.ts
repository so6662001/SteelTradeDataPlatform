/* 菜单和页面入口的显示规则。这些只是体验上的处理：没有权限的数据后端不返回，前端不靠隐藏来做权限。 */
import type { RouteLocationRaw } from 'vue-router'
import { PORTALS, menuItems, type MenuItem } from '@/config/menus'
import { findPage, routeName } from '@/config/pages'
import type { Portal } from '@/config/roles'
import type { QualStatus, SessionInfo } from '@/session/types'

/** 上游身份且厂家资格不是“已通过” */
export function isNoQual(info: SessionInfo): boolean {
  return info.portal === 'upstream' && (info.upstream?.qualStatus ?? 'none') !== 'ok'
}

/** 角色能不能进入这个页面 */
export function roleAllowed(portal: Portal, key: string, roles: readonly string[]): boolean {
  const page = findPage(portal, key)
  return !!page && page.roles.some((r) => roles.includes(r))
}

/** 菜单项显不显示。
 * 量价视图：受价格闸口控制，闸口关闭时不显示；资格大类全是非钢材的厂家没有量价视图（UP-70、UP-114、UP-115）。
 * 其余：当前角色能进入的才显示。 */
export function menuVisible(portal: Portal, item: MenuItem, info: SessionInfo): boolean {
  if (info.portal !== portal) return false
  if (item.gate && !(info.upstream?.priceGateOpen && info.upstream?.hasSteelQual)) return false
  return roleAllowed(portal, item.key, info.roles)
}

/** 当前会话进入所在端后的首页：端的首页能进就用它，否则用菜单里第一个能进的页面。
 * 没有取得厂家资格的上游，首页是第一个不需要资格的页面（厂家资格认证）。 */
export function homeRoute(info: SessionInfo): RouteLocationRaw {
  const portal = info.portal
  const visible = menuItems(portal).filter((m) => menuVisible(portal, m, info))
  const usable = isNoQual(info) ? visible.filter((m) => m.free) : visible
  const home = usable.find((m) => m.key === PORTALS[portal].home) ?? usable[0]
  return home ? { name: routeName(portal, home.key) } : { name: 'forbidden' }
}

export type LockKind = 'none' | 'wait' | 'more' | 'rejected' | 'paused' | 'expired' | 'revoked'

/** 资格状态归成拦截页上的几种说法。待初审、待复核对用户都是“正在审核” */
export function lockKind(status: QualStatus): LockKind | null {
  switch (status) {
    case 'ok':
      return null
    case 'wait1':
    case 'wait2':
      return 'wait'
    default:
      return status
  }
}
