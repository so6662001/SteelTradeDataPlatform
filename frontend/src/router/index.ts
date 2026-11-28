import type { Pinia } from 'pinia'
import { createRouter, createWebHistory, type Router, type RouterHistory } from 'vue-router'
import { installGuards } from './guards'
import { routes } from './routes'

export function createAppRouter(options: { history?: RouterHistory; pinia?: Pinia } = {}): Router {
  const router = createRouter({
    history: options.history ?? createWebHistory(import.meta.env.BASE_URL),
    routes,
    scrollBehavior: () => ({ top: 0 }),
  })
  installGuards(router, options.pinia)
  return router
}
