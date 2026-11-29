/* mock 的“传输”：装在请求层的拦截器上，开了 mock 的请求不发给后端，由登记的 mock 按契约返回。
 * 返回的是和后端一样的东西：HTTP 状态加统一结构的响应体（code、message、requestId、data），
 * 所以请求层后面的处理（解开 data、出错归类、统一提示）走的是同一条路，和真的请求没有区别。 */
import type { InterceptedRequest, RequestInterceptor } from '@/request'
import { assertDev } from './dev-only'
import { MockError, statusOf, type MockRegistry, type OperationInfo } from './registry'
import { FAULT_MESSAGES, type MockFault } from './settings'
import { SESSION_TAG } from './switch'

export interface MockTransportOptions {
  /* eslint-disable-next-line @typescript-eslint/no-explicit-any -- 这里不关心具体是哪一组操作 */
  registry: MockRegistry<any>
  /** 契约里的地址比请求层的地址多出来的前缀，默认 /api */
  apiPrefix?: string
  /** 这个请求走不走 mock。tags 是操作在契约里的标签；契约里没有的请求 tags 是空的 */
  applies: (tags: readonly string[]) => boolean
  /** 现在要模拟的出错 */
  fault?: () => MockFault | null
  /** 每个响应延迟多少毫秒 */
  delay?: () => number
  /** 每处理一个请求记一行 */
  log?: (line: string) => void
}

interface Matched {
  id: string
  info: OperationInfo
  pathParams: Record<string, string>
}

const MOCK_MISSING_STATUS = 501

function matchPath(template: string, path: string): Record<string, string> | null {
  const a = template.split('/')
  const b = path.split('/')
  if (a.length !== b.length) return null
  const params: Record<string, string> = {}
  for (let i = 0; i < a.length; i++) {
    const m = /^\{(.+)\}$/.exec(a[i])
    if (m) {
      if (!b[i]) return null
      params[m[1]] = decodeURIComponent(b[i])
    } else if (a[i] !== b[i]) return null
  }
  return params
}

function wait(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    const fail = () => reject(new DOMException('请求已取消', 'AbortError'))
    if (signal.aborted) return fail()
    const timer = setTimeout(() => {
      signal.removeEventListener('abort', onAbort)
      resolve()
    }, ms)
    const onAbort = () => {
      clearTimeout(timer)
      fail()
    }
    signal.addEventListener('abort', onAbort, { once: true })
  })
}

/** 像真的请求那样过一遍 JSON：undefined 的字段去掉，日期变成字符串 */
const viaJson = <T>(v: T): T => (v === undefined ? v : (JSON.parse(JSON.stringify(v)) as T))

function cleanQuery(query: InterceptedRequest['query']): Record<string, unknown> {
  const out: Record<string, unknown> = {}
  for (const [k, v] of Object.entries(query ?? {})) if (v !== undefined && v !== null) out[k] = v
  return out
}

export function createMockTransport(options: MockTransportOptions): RequestInterceptor {
  assertDev()
  const { registry } = options
  const apiPrefix = options.apiPrefix ?? '/api'
  const operations = registry.operations as Record<string, OperationInfo>
  let seq = 0

  function find(req: InterceptedRequest): Matched | null {
    if (req.operationId && operations[req.operationId]) {
      return { id: req.operationId, info: operations[req.operationId], pathParams: req.pathParams ?? {} }
    }
    /* 没有用生成的请求方法、手写地址发的请求：按方法和地址到契约里找 */
    if (/^https?:\/\//.test(req.path)) return null
    const full = apiPrefix + (req.path.startsWith('/') ? req.path : '/' + req.path)
    for (const [id, info] of Object.entries(operations)) {
      if (info.method !== req.method) continue
      const pathParams = matchPath(info.path, full)
      if (pathParams) return { id, info, pathParams }
    }
    return null
  }

  function respond(status: number, code: number, message: string, data: unknown): Response {
    const requestId = 'mock-' + String(++seq).padStart(6, '0')
    return new Response(JSON.stringify({ code, message, requestId, data }), {
      status,
      headers: { 'Content-Type': 'application/json', 'X-Request-Id': requestId },
    })
  }

  async function run(req: InterceptedRequest, hit: Matched | null): Promise<Response> {
    const name = hit ? hit.id : `${req.method} ${req.path}`
    const done = (res: Response, note = ''): Response => {
      options.log?.(`${name} → ${res.status}${note ? '（' + note + '）' : ''}`)
      return res
    }
    await wait(Math.max(0, options.delay?.() ?? 0), req.signal)

    if (!hit) {
      return done(respond(MOCK_MISSING_STATUS, 5001, `契约里没有这个接口：${req.method} ${req.path}。这个页面开着 mock，请求不会发给后端；先把接口写进契约`, null), '契约里没有')
    }
    const def = registry.get(hit.id)
    if (!def) {
      return done(respond(MOCK_MISSING_STATUS, 5001, `接口 ${hit.id} 还没有 mock。在 src/mock/handlers/ 里给它登记一个，或者把这个页面的 mock 关掉`, null), '还没有 mock')
    }

    const fault = options.fault?.() ?? null
    if (fault && (fault.operationId ? fault.operationId === hit.id : !hit.info.tags.includes(SESSION_TAG))) {
      return done(respond(statusOf(fault.code), fault.code, FAULT_MESSAGES[fault.code], null), '模拟出错')
    }

    try {
      const params = { ...cleanQuery(req.query), ...hit.pathParams }
      const data = await def.handler({ params, body: viaJson(req.body) } as never)
      return done(respond(hit.info.status, 0, 'OK', data === undefined ? null : data))
    } catch (e) {
      if (e instanceof MockError) return done(respond(e.status, e.code, e.message, null))
      console.error(`[mock] ${hit.id} 的 mock 自己出错了`, e)
      return done(respond(500, 5001, `接口 ${hit.id} 的 mock 自己出错了：${e instanceof Error ? e.message : String(e)}`, null), 'mock 出错')
    }
  }

  return (req) => {
    const hit = find(req)
    if (!options.applies(hit ? hit.info.tags : [])) return undefined
    return run(req, hit)
  }
}

/** 直接调一个 mock，返回它会给出的完整响应。一致性测试用 */
export async function callMock(
  /* eslint-disable-next-line @typescript-eslint/no-explicit-any -- 这里不关心具体是哪一组操作 */
  registry: MockRegistry<any>,
  operationId: string,
  req: { params?: unknown; body?: unknown },
): Promise<{ status: number; body: unknown }> {
  const info = (registry.operations as Record<string, OperationInfo>)[operationId]
  const params = (req.params ?? {}) as Record<string, unknown>
  const pathParams: Record<string, string> = {}
  const query: Record<string, unknown> = {}
  for (const [k, v] of Object.entries(params)) {
    if (info.path.includes(`{${k}}`)) pathParams[k] = String(v)
    else query[k] = v
  }
  const transport = createMockTransport({ registry, applies: () => true })
  const res = await transport({
    method: info.method as InterceptedRequest['method'],
    path: info.path,
    url: info.path,
    query: query as InterceptedRequest['query'],
    body: req.body,
    operationId,
    pathParams,
    signal: new AbortController().signal,
  })
  return { status: res!.status, body: await res!.json() }
}
