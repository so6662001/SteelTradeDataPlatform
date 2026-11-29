/* 路由守卫：没登录、换了端或角色不对、没有厂家资格时，分别拦到哪里。
 *   没登录                     → 未登录页（/login），带上原来要去的地址
 *   页面属于另一个端，或角色不能进 → 无权限页（/403）
 *   上游没有取得厂家资格          → 资格拦截页（/upstream/locked/<页面>），厂家资格认证和演示看板除外（UP-113）
 * 守卫只管页面入口的体验；数据权限由服务端判定，接口返回 1101、1102 时由请求层的统一错误处理接手。 */
import type { Pinia } from 'pinia'
import type { NavigationGuard, RouteLocationNormalized, RouteLocationRaw, Router } from 'vue-router'
import { PORTALS, findMenuItem } from '@/config/menus'
import { findPage, routeName } from '@/config/pages'
import { cancelPageRequests } from '@/request'
import { useSessionStore } from '@/session/store'
import { safeRedirect } from '@/utils/navigate'
import { homeRoute, isNoQual, roleAllowed } from './access'

export const APP_TITLE = '钢贸上下游数据平台'

function forbidden(to: RouteLocationNormalized): RouteLocationRaw {
  return { name: 'forbidden', query: { from: to.fullPath } }
}

function notFound(to: RouteLocationNormalized): RouteLocationRaw {
  return { name: 'not-found', params: { pathMatch: to.path.substring(1).split('/') }, query: to.query, hash: to.hash }
}

export function createAccessGuard(pinia?: Pinia): NavigationGuard {
  return async (to) => {
    const session = useSessionStore(pinia)
    const info = await session.ensureLoaded()
    const meta = to.meta

    /* 已经登录，但账号没有开通本板块的任何身份：哪个页面都进不了，统一到无权限页，那里说明原因并给出“换一个账号登录” */
    if (!info && session.denied && to.name !== 'forbidden') return { name: 'forbidden' }

    if (to.name === 'login-required') {
      if (!info) return true
      return safeRedirect(to.query.redirect) ?? homeRoute(info)
    }
    if (meta.public) return true
    if (!info) return { name: 'login-required', query: { redirect: to.fullPath } }

    if (meta.portal && meta.portal !== info.portal) return forbidden(to)
    if (meta.entry) return homeRoute(info)

    if (to.name === 'upstream-qual-locked') {
      const key = String(to.params.page)
      const page = findPage('upstream', key)
      if (!page || findMenuItem('upstream', key)?.free) return notFound(to)
      if (!roleAllowed('upstream', key, info.roles)) return forbidden(to)
      return isNoQual(info) ? true : { name: routeName('upstream', key) }
    }

    if (meta.portal && meta.key) {
      if (!roleAllowed(meta.portal, meta.key, info.roles)) return forbidden(to)
      if (meta.portal === 'upstream' && !meta.free && isNoQual(info)) {
        return { name: 'upstream-qual-locked', params: { page: meta.key } }
      }
    }
    return true
  }
}

export function pageTitle(to: RouteLocationNormalized): string {
  const title = to.name === 'upstream-qual-locked' ? findPage('upstream', String(to.params.page))?.title : to.meta.title
  const portal = to.meta.portal ? PORTALS[to.meta.portal].name : ''
  return [title, portal !== title ? portal : '', APP_TITLE].filter((x) => x).join(' · ')
}

export function installGuards(router: Router, pinia?: Pinia): void {
  router.beforeEach(createAccessGuard(pinia))
  router.afterEach((to, from, failure) => {
    if (failure) return
    /* 换了页面：上一个页面没完成的请求不再需要，取消掉 */
    if (to.path !== from.path) cancelPageRequests()
    document.title = pageTitle(to)
  })
}
