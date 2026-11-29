/* 请求层：按后端的统一响应结构 { code, message, requestId, data } 处理（backend/README.md“接口的统一约定”）。
 * - code 为 0 是成功，返回 data；其余都是失败，抛出 ApiError。
 * - 1101 未登录、1102 没有权限、1301 请求来源不是本站、网络错误、超时、5xx 各归一类，交给统一的错误处理（error-handler.ts）。
 * - 切换页面时，上一个页面没完成的请求会被取消（cancelPageRequests）。
 * - 这里不加任何身份参数：企业标识、角色由后端从登录态取，前端不传。
 * 页面一般不直接用这里的 http，而是用 src/api/ 下由契约生成的请求方法（它们底层调这里的 request）。
 * mock 不在这里：这里只留一个“请求拦截器”的接口（setRequestInterceptor），开发时的 mock 层装在它上面，
 * 生产构建里没有人装它，请求一律发给后端。 */

export const CODE_OK = 0
export const CODE_UNAUTHENTICATED = 1101
export const CODE_FORBIDDEN = 1102
export const CODE_CROSS_SITE = 1301

export type ApiErrorKind =
  | 'biz' /* 业务失败：code 不为 0 的其他情况 */
  | 'unauthenticated' /* 1101 未登录或登录已失效 */
  | 'forbidden' /* 1102 没有权限 */
  | 'crossSite' /* 1301 请求来源不是本站：改数据的请求被服务端当成别的站点发来的，拒绝了。HTTP 状态也是 403，但不是没有权限 */
  | 'server' /* 5xxx 或 HTTP 5xx：平台内部错误、服务暂不可用 */
  | 'network' /* 请求没有发出去或没有收到响应 */
  | 'timeout' /* 超时 */
  | 'http' /* 响应不是统一结构（例如被网关拦下的 4xx） */
  | 'canceled' /* 被取消：切换了页面，或调用方自己取消 */

export interface ApiErrorInfo {
  code?: number
  status?: number
  requestId?: string
}

export class ApiError extends Error {
  readonly kind: ApiErrorKind
  readonly code?: number
  readonly status?: number
  /** 请求追踪号，反馈问题时用 */
  readonly requestId?: string
  /** 已经由统一的错误处理提示过，全局兜底不再重复提示 */
  handled = false

  constructor(kind: ApiErrorKind, message: string, info: ApiErrorInfo = {}) {
    super(message)
    this.name = 'ApiError'
    this.kind = kind
    this.code = info.code
    this.status = info.status
    this.requestId = info.requestId
  }
}

export function isApiError(e: unknown): e is ApiError {
  return e instanceof ApiError
}

export const ERROR_TEXT = {
  network: '网络连接失败，请检查网络后重试',
  timeout: '请求超时，请稍后重试',
  server: '服务暂时不可用，请稍后重试',
  unauthenticated: '未登录或登录已失效，请重新登录',
  forbidden: '没有权限执行这个操作',
  crossSite: '请求来源不是本站，已拒绝',
  format: '服务返回的内容无法识别，请稍后重试',
} as const

/** 给用户看的提示：提示语后面带上请求追踪号，方便反馈 */
export function displayMessage(err: ApiError): string {
  return err.requestId ? `${err.message}（请求追踪号：${err.requestId}）` : err.message
}

export type QueryValue = string | number | boolean | null | undefined
export type Method = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'

export interface RequestOptions {
  method?: Method
  /** 查询参数。null、undefined 的不带 */
  query?: Record<string, QueryValue | QueryValue[]>
  /** 请求体，按 JSON 发送 */
  body?: unknown
  headers?: Record<string, string>
  /** 超时的毫秒数，默认取 VITE_API_TIMEOUT，再默认 30 秒 */
  timeout?: number
  /** 调用方自己的取消信号 */
  signal?: AbortSignal
  /** 切换页面时是否取消。默认取消；跨页面的请求（例如取会话）设为 false */
  cancelOnLeave?: boolean
  /** 出错时不做统一提示，由调用方自己处理 */
  silent?: boolean
  /** 1102 没有权限时：page 转到无权限页，message 只提示。默认查询类请求（GET）转页，其余只提示 */
  onForbidden?: 'page' | 'message'
  /** 契约里的操作标识。由生成的请求方法填写，不用手写 */
  operationId?: string
  /** 地址里路径参数的值。由生成的请求方法填写，不用手写 */
  pathParams?: Record<string, string>
}

/** 调用生成的请求方法时可以带的选项：超时、取消、出错怎么处理。地址、方法、参数、请求体由生成的方法自己填 */
export type ApiCallOptions = Omit<RequestOptions, 'method' | 'query' | 'body' | 'operationId' | 'pathParams'>

/** 交给拦截器的一次请求 */
export interface InterceptedRequest {
  method: Method
  /** 调用方给的地址（不带 VITE_API_BASE、不带查询串） */
  path: string
  /** 实际要发的完整地址 */
  url: string
  query?: RequestOptions['query']
  body?: unknown
  operationId?: string
  pathParams?: Record<string, string>
  /** 超时、切换页面、调用方取消时会触发；拦截器要在它触发时让返回的 Promise 失败 */
  signal: AbortSignal
}

/** 请求拦截器：返回一个响应就不再发给后端；返回 undefined 表示不管这个请求，照常发给后端 */
export type RequestInterceptor = (req: InterceptedRequest) => Promise<Response> | undefined

let interceptor: RequestInterceptor | null = null

/** 装上或撤掉请求拦截器。只有开发时的 mock 层（src/mock/）用它 */
export function setRequestInterceptor(next: RequestInterceptor | null): void {
  interceptor = next
}

export interface ApiErrorContext {
  method: Method
  path: string
  onForbidden: 'page' | 'message'
}

export type ApiErrorHandler = (err: ApiError, ctx: ApiErrorContext) => void

let errorHandler: ApiErrorHandler | null = null

/** 登记统一的错误处理。由 main.ts 在启动时调用 */
export function setApiErrorHandler(handler: ApiErrorHandler | null): void {
  errorHandler = handler
}

let pageController = new AbortController()

/** 取消当前页面发出的、还没完成的请求。路由切换时调用 */
export function cancelPageRequests(): void {
  pageController.abort()
  pageController = new AbortController()
}

const DEFAULT_TIMEOUT = 30000

function baseUrl(): string {
  return (import.meta.env.VITE_API_BASE || '/api').replace(/\/+$/, '')
}

function defaultTimeout(): number {
  const n = Number(import.meta.env.VITE_API_TIMEOUT)
  return Number.isFinite(n) && n > 0 ? n : DEFAULT_TIMEOUT
}

export function buildUrl(path: string, query?: RequestOptions['query']): string {
  const url = /^https?:\/\//.test(path) ? path : baseUrl() + (path.startsWith('/') ? path : '/' + path)
  if (!query) return url
  const qs = new URLSearchParams()
  Object.entries(query).forEach(([k, v]) => {
    const list = Array.isArray(v) ? v : [v]
    list.forEach((x) => {
      if (x !== null && x !== undefined) qs.append(k, String(x))
    })
  })
  const s = qs.toString()
  return s ? url + (url.includes('?') ? '&' : '?') + s : url
}

interface Envelope {
  code: number
  message?: string
  requestId?: string
  data?: unknown
}

function isEnvelope(x: unknown): x is Envelope {
  return typeof x === 'object' && x !== null && typeof (x as { code?: unknown }).code === 'number'
}

function kindOf(code: number, status: number): ApiErrorKind {
  if (code === CODE_UNAUTHENTICATED) return 'unauthenticated'
  if (code === CODE_FORBIDDEN) return 'forbidden'
  if (code === CODE_CROSS_SITE) return 'crossSite'
  if ((code >= 5000 && code < 6000) || status >= 500) return 'server'
  return 'biz'
}

async function send<T>(path: string, options: RequestOptions, method: Method): Promise<T> {
  const controller = new AbortController()
  const state: { why: 'timeout' | 'canceled' | null } = { why: null }
  /* 用函数取值：取消发生在别处的回调里，直接读变量会被类型检查当成一直是 null */
  const reason = (): 'timeout' | 'canceled' | null => state.why
  const abort = (why: 'timeout' | 'canceled') => {
    if (state.why) return
    state.why = why
    controller.abort()
  }
  const outer: AbortSignal[] = []
  if (options.cancelOnLeave !== false) outer.push(pageController.signal)
  if (options.signal) outer.push(options.signal)
  const onOuterAbort = () => abort('canceled')
  outer.forEach((s) => (s.aborted ? onOuterAbort() : s.addEventListener('abort', onOuterAbort, { once: true })))
  const timer = setTimeout(() => abort('timeout'), options.timeout ?? defaultTimeout())

  const headers: Record<string, string> = { Accept: 'application/json', ...options.headers }
  const init: RequestInit = { method, headers, credentials: 'same-origin', signal: controller.signal }
  if (options.body !== undefined) {
    headers['Content-Type'] = headers['Content-Type'] ?? 'application/json'
    init.body = JSON.stringify(options.body)
  }

  try {
    if (reason()) throw new ApiError('canceled', '请求已取消')
    let res: Response
    try {
      const url = buildUrl(path, options.query)
      const intercepted = interceptor?.({
        method,
        path,
        url,
        query: options.query,
        body: options.body,
        operationId: options.operationId,
        pathParams: options.pathParams,
        signal: controller.signal,
      })
      res = intercepted ? await intercepted : await fetch(url, init)
    } catch {
      if (reason() === 'timeout') throw new ApiError('timeout', ERROR_TEXT.timeout)
      if (reason() === 'canceled') throw new ApiError('canceled', '请求已取消')
      throw new ApiError('network', ERROR_TEXT.network)
    }

    const headerId = res.headers.get('X-Request-Id') || undefined
    let body: unknown
    try {
      body = await res.json()
    } catch {
      if (reason() === 'timeout') throw new ApiError('timeout', ERROR_TEXT.timeout)
      if (reason() === 'canceled') throw new ApiError('canceled', '请求已取消')
      body = undefined
    }

    if (isEnvelope(body)) {
      if (body.code === CODE_OK) return body.data as T
      const kind = kindOf(body.code, res.status)
      const fallback = kind === 'unauthenticated' || kind === 'forbidden' || kind === 'crossSite' ? ERROR_TEXT[kind] : ERROR_TEXT.server
      throw new ApiError(kind, body.message || fallback, { code: body.code, status: res.status, requestId: body.requestId || headerId })
    }

    /* 响应不是统一结构：多半是被网关或代理拦下了，按 HTTP 状态归类 */
    const info = { status: res.status, requestId: headerId }
    if (res.status >= 500) throw new ApiError('server', ERROR_TEXT.server, info)
    if (res.status === 401) throw new ApiError('unauthenticated', ERROR_TEXT.unauthenticated, info)
    if (res.status === 403) throw new ApiError('forbidden', ERROR_TEXT.forbidden, info)
    if (!res.ok) throw new ApiError('http', `请求失败（HTTP ${res.status}）`, info)
    throw new ApiError('http', ERROR_TEXT.format, info)
  } finally {
    clearTimeout(timer)
    outer.forEach((s) => s.removeEventListener('abort', onOuterAbort))
  }
}

/** 发请求。成功返回 data；失败抛出 ApiError，并且（除非 silent）已经按统一的方式提示过 */
export async function request<T = unknown>(path: string, options: RequestOptions = {}): Promise<T> {
  const method = options.method ?? 'GET'
  try {
    return await send<T>(path, options, method)
  } catch (e) {
    const err = isApiError(e) ? e : new ApiError('network', ERROR_TEXT.network)
    if (err.kind === 'canceled') {
      err.handled = true
    } else if (!options.silent && errorHandler) {
      errorHandler(err, { method, path, onForbidden: options.onForbidden ?? (method === 'GET' ? 'page' : 'message') })
      err.handled = true
    }
    throw err
  }
}

export const http = {
  get: <T = unknown>(path: string, options: Omit<RequestOptions, 'method' | 'body'> = {}) => request<T>(path, { ...options, method: 'GET' }),
  post: <T = unknown>(path: string, body?: unknown, options: Omit<RequestOptions, 'method' | 'body'> = {}) => request<T>(path, { ...options, method: 'POST', body }),
  put: <T = unknown>(path: string, body?: unknown, options: Omit<RequestOptions, 'method' | 'body'> = {}) => request<T>(path, { ...options, method: 'PUT', body }),
  patch: <T = unknown>(path: string, body?: unknown, options: Omit<RequestOptions, 'method' | 'body'> = {}) => request<T>(path, { ...options, method: 'PATCH', body }),
  delete: <T = unknown>(path: string, options: Omit<RequestOptions, 'method' | 'body'> = {}) => request<T>(path, { ...options, method: 'DELETE' }),
}
