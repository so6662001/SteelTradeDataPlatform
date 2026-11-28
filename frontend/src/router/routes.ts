/* 路由表。三端是三组路由：/upstream/…、/downstream/…、/admin/…，由 src/config/pages.ts 的登记表生成，
 * 每个页面对应 src/views/<端>/<页面标识>.vue，按路由懒加载。
 * 原型的 index.html 是原型自己的导航页，不是产品页面，对应的路由是入口 /：按当前会话转到所在端的首页。 */
import type { Component } from 'vue'
import type { RouteRecordRaw } from 'vue-router'
import { PORTALS, findMenuItem } from '@/config/menus'
import { PAGES, protoFile, routeName, routePath, type PageDef } from '@/config/pages'
import { PORTAL_KEYS, type Portal, type RoleCode } from '@/config/roles'

declare module 'vue-router' {
  interface RouteMeta {
    /** 不需要登录就能看：未登录页、无权限页、找不到页面 */
    public?: boolean
    /** 所属的端 */
    portal?: Portal
    /** 页面标识，与原型文件名一致 */
    key?: string
    /** PRD 07 的页面编号 */
    pageId?: string
    /** 页面标题 */
    title?: string
    /** 菜单上的名称 */
    menuTitle?: string
    /** 对应的原型文件，相对 docs/prototype/ */
    proto?: string
    /** 能进入的角色 */
    roles?: readonly RoleCode[]
    /** 没有取得厂家资格也能用 */
    free?: boolean
    /** 页面带水印 */
    watermark?: boolean
    /** 端的入口：只负责转到首页 */
    entry?: boolean
  }
}

type Loader = () => Promise<{ default: Component }>

const viewLoaders = import.meta.glob<{ default: Component }>('../views/{upstream,downstream,admin}/*.vue')

export function viewPath(page: Pick<PageDef, 'portal' | 'key'>): string {
  return `../views/${page.portal}/${page.key}.vue`
}

/** 已经有视图文件的页面，键是 "<端>/<页面标识>" */
export const viewKeys: string[] = Object.keys(viewLoaders).map((p) => p.replace(/^\.\.\/views\//, '').replace(/\.vue$/, ''))

function loaderOf(page: PageDef): Loader {
  const loader = viewLoaders[viewPath(page)]
  if (!loader) throw new Error(`页面 ${page.pageId} 缺少视图文件 src/views/${page.portal}/${page.key}.vue`)
  return loader
}

const Empty: Component = { render: () => null }

export const pageRoutes: RouteRecordRaw[] = PAGES.map((p) => {
  const item = findMenuItem(p.portal, p.key)
  return {
    path: routePath(p.portal, p.key),
    name: routeName(p.portal, p.key),
    component: loaderOf(p),
    meta: {
      portal: p.portal,
      key: p.key,
      pageId: p.pageId,
      title: p.title,
      menuTitle: item?.title,
      proto: protoFile(p),
      roles: p.roles,
      free: !!item?.free,
      watermark: !!p.watermark,
    },
  }
})

const portalEntryRoutes: RouteRecordRaw[] = PORTAL_KEYS.map((portal) => ({
  path: `/${portal}`,
  name: `${portal}-entry`,
  component: Empty,
  meta: { portal, entry: true, title: PORTALS[portal].name },
}))

export const systemRoutes: RouteRecordRaw[] = [
  { path: '/', name: 'entry', component: Empty, meta: { entry: true, proto: 'index.html' } },
  ...portalEntryRoutes,
  {
    path: '/upstream/locked/:page',
    name: 'upstream-qual-locked',
    component: () => import('@/views/system/QualLockedView.vue'),
    meta: { portal: 'upstream', free: true },
  },
  { path: '/login', name: 'login-required', component: () => import('@/views/system/LoginRequiredView.vue'), meta: { public: true, title: '未登录' } },
  { path: '/403', name: 'forbidden', component: () => import('@/views/system/ForbiddenView.vue'), meta: { public: true, title: '没有权限' } },
  { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('@/views/system/NotFoundView.vue'), meta: { public: true, title: '页面不存在' } },
]

export const routes: RouteRecordRaw[] = [...pageRoutes, ...systemRoutes]
