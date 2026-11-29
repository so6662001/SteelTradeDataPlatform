/* 全局错误处理。
 *   接口失败（code 不为 0）  → 提示后端给的提示语，带请求追踪号
 *   1101 未登录             → 清掉本地会话，提示，转到未登录页并记下当前地址
 *   1102 没有权限           → 查询类请求转到无权限页；提交类请求只提示，页面留在原处
 *   网络错误、超时、5xx      → 统一的提示语，有追踪号就带上
 *   被取消的请求             → 不提示
 *   页面脚本出错、路由加载失败 → 统一提示，细节只进控制台
 *   进页面之前取会话失败      → 提示接口的错误（后端不可用、网络不通） */
import { ElMessage } from 'element-plus'
import type { Pinia } from 'pinia'
import type { App } from 'vue'
import type { Router } from 'vue-router'
import { useSessionStore } from '@/session/store'
import { displayMessage, isApiError, setApiErrorHandler, type ApiError, type ApiErrorContext, type ApiErrorHandler } from './index'

export const PAGE_ERROR_TEXT = '页面出错了，请刷新后重试'
export const ROUTE_ERROR_TEXT = '页面加载失败，请检查网络后刷新重试'

export type Notify = (text: string, type: 'error' | 'warning') => void

const defaultNotify: Notify = (text, type) => {
  ElMessage({ message: text, type, grouping: true, showClose: true, duration: 5000 })
}

export function createApiErrorHandler(router: Router, pinia?: Pinia, notify: Notify = defaultNotify): ApiErrorHandler {
  return (err: ApiError, ctx: ApiErrorContext) => {
    const current = router.currentRoute.value
    switch (err.kind) {
      case 'canceled':
        return
      case 'unauthenticated':
        useSessionStore(pinia).clear()
        notify(displayMessage(err), 'warning')
        if (current.name !== 'login-required') {
          void router.replace({ name: 'login-required', query: { redirect: current.fullPath } })
        }
        return
      case 'forbidden':
        if (ctx.onForbidden === 'page') {
          if (current.name !== 'forbidden') {
            void router.replace({ name: 'forbidden', query: { from: current.fullPath, ...(err.requestId ? { rid: err.requestId } : {}) } })
          }
        } else {
          notify(displayMessage(err), 'error')
        }
        return
      default:
        notify(displayMessage(err), 'error')
    }
  }
}

function alreadyHandled(e: unknown): boolean {
  return isApiError(e) && (e.handled || e.kind === 'canceled')
}

/** 兜底时给用户看的话：接口错误（调用方声明了自己处理却没有处理）照样带追踪号，其余是统一的一句 */
function fallbackText(e: unknown): string {
  return isApiError(e) ? displayMessage(e) : PAGE_ERROR_TEXT
}

/** 装上全局错误处理。返回一个函数，调用后撤掉（测试里用；应用运行期间不需要撤） */
export function installErrorHandling(app: App, router: Router, pinia?: Pinia, notify: Notify = defaultNotify): () => void {
  setApiErrorHandler(createApiErrorHandler(router, pinia, notify))

  app.config.errorHandler = (err, _instance, info) => {
    if (alreadyHandled(err)) return
    console.error('[页面错误]', info, err)
    notify(fallbackText(err), 'error')
  }

  const onRejection = (ev: PromiseRejectionEvent): void => {
    if (alreadyHandled(ev.reason)) {
      ev.preventDefault()
      return
    }
    console.error('[未处理的异步错误]', ev.reason)
    notify(fallbackText(ev.reason), 'error')
  }
  window.addEventListener('unhandledrejection', onRejection)

  const offRouterError = router.onError((err) => {
    if (alreadyHandled(err)) return
    console.error('[路由错误]', err)
    /* 进页面之前取会话失败（后端不可用、网络不通）也会走到这里：这时提示接口的错误，而不是“页面加载失败” */
    notify(isApiError(err) ? displayMessage(err) : ROUTE_ERROR_TEXT, 'error')
  })

  return () => {
    setApiErrorHandler(null)
    window.removeEventListener('unhandledrejection', onRejection)
    offRouterError()
  }
}
