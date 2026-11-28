/* 请求层：按后端的统一响应结构处理，各类失败各归一类。后端的约定见 backend/README.md“接口的统一约定”。 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  ApiError,
  CODE_FORBIDDEN,
  CODE_UNAUTHENTICATED,
  ERROR_TEXT,
  buildUrl,
  cancelPageRequests,
  displayMessage,
  http,
  request,
  setApiErrorHandler,
  type ApiErrorContext,
} from '@/request'

const RID = 'req-0123456789abcdef'

function jsonResponse(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } })
}

const fetchMock = vi.fn<(url: string, init: RequestInit) => Promise<Response>>()
const handled: [ApiError, ApiErrorContext][] = []

beforeEach(() => {
  fetchMock.mockReset()
  handled.length = 0
  vi.stubGlobal('fetch', fetchMock)
  setApiErrorHandler((err, ctx) => void handled.push([err, ctx]))
})

afterEach(() => {
  setApiErrorHandler(null)
  vi.useRealTimers()
})

async function failure(p: Promise<unknown>): Promise<ApiError> {
  try {
    await p
  } catch (e) {
    expect(e).toBeInstanceOf(ApiError)
    return e as ApiError
  }
  throw new Error('应当失败，却成功了')
}

/** 一个永远不返回、只在被取消时失败的请求 */
function hangingFetch(): void {
  fetchMock.mockImplementation(
    (_url, init) =>
      new Promise((_resolve, reject) => {
        init.signal!.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')))
      }),
  )
}

describe('成功的响应', () => {
  it('code 为 0 时返回 data', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 0, message: 'ok', requestId: RID, data: { total: 3 } }))
    await expect(request('/demo/list')).resolves.toEqual({ total: 3 })
    expect(handled).toEqual([])
  })

  it('data 为 null 也算成功', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 0, message: 'ok', requestId: RID, data: null }))
    await expect(request('/demo/none')).resolves.toBeNull()
  })
})

describe('请求怎么发出去', () => {
  beforeEach(() => fetchMock.mockImplementation(async () => jsonResponse({ code: 0, requestId: RID, data: 1 })))

  it('地址默认加 /api 前缀；查询参数里 null、undefined 的不带，数组展开', async () => {
    await http.get('/orders', { query: { page: 1, keyword: '钢', empty: null, none: undefined, tag: ['a', 'b'], flag: false } })
    expect(fetchMock.mock.calls[0][0]).toBe('/api/orders?page=1&keyword=%E9%92%A2&tag=a&tag=b&flag=false')
    expect(buildUrl('orders')).toBe('/api/orders')
    expect(buildUrl('https://example.test/x', { a: 1 })).toBe('https://example.test/x?a=1')
  })

  it('接口前缀可以用 VITE_API_BASE 改', async () => {
    vi.stubEnv('VITE_API_BASE', '/gateway/')
    await http.get('/orders')
    expect(fetchMock.mock.calls[0][0]).toBe('/gateway/orders')
  })

  it('请求体按 JSON 发送；登录态靠同源的 Cookie，不跨域带凭证', async () => {
    await http.post('/orders', { qty: 2 })
    const init = fetchMock.mock.calls[0][1]
    expect(init.method).toBe('POST')
    expect(init.body).toBe('{"qty":2}')
    expect(init.credentials).toBe('same-origin')
    expect(init.headers).toEqual({ Accept: 'application/json', 'Content-Type': 'application/json' })
  })

  it('各种方法', async () => {
    await http.get('/a')
    await http.post('/a')
    await http.put('/a', { x: 1 })
    await http.patch('/a', { x: 1 })
    await http.delete('/a')
    expect(fetchMock.mock.calls.map((c) => c[1].method)).toEqual(['GET', 'POST', 'PUT', 'PATCH', 'DELETE'])
    expect(fetchMock.mock.calls[0][1].body).toBeUndefined()
    expect(fetchMock.mock.calls[1][1].body).toBeUndefined()
  })

  it('不替调用方加任何身份参数：地址、请求头、请求体里只有调用方给的内容', async () => {
    await http.post('/orders', { qty: 2 }, { query: { page: 1 }, headers: { 'X-Custom': '1' } })
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/orders?page=1')
    expect(Object.keys(init.headers as object).sort()).toEqual(['Accept', 'Content-Type', 'X-Custom'])
    expect(JSON.parse(init.body as string)).toEqual({ qty: 2 })
    const sent = url + JSON.stringify(init.headers) + String(init.body)
    for (const word of ['tenant', 'Tenant', 'enterprise', 'orgId', 'role', 'Role', 'portal', 'userId']) expect(sent).not.toContain(word)
  })
})

describe('失败的响应', () => {
  it('code 不为 0 即失败：抛出带提示语、错误码、请求追踪号的错误，并交给统一的错误处理', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 1001, message: '参数不合法：数量必须大于 0', requestId: RID, data: null }, 400))
    const err = await failure(http.post('/orders', { qty: 0 }))
    expect(err.kind).toBe('biz')
    expect(err.code).toBe(1001)
    expect(err.status).toBe(400)
    expect(err.message).toBe('参数不合法：数量必须大于 0')
    expect(err.requestId).toBe(RID)
    expect(displayMessage(err)).toBe(`参数不合法：数量必须大于 0（请求追踪号：${RID}）`)
    expect(handled).toHaveLength(1)
    expect(handled[0][0]).toBe(err)
    expect(err.handled).toBe(true)
  })

  it('HTTP 状态是 200 但 code 不为 0，也是失败', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 2001, message: '名额不足', requestId: RID }, 200))
    const err = await failure(request('/x'))
    expect(err.kind).toBe('biz')
    expect(err.code).toBe(2001)
  })

  it('1101 未登录', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: CODE_UNAUTHENTICATED, message: '未登录或登录已失效', requestId: RID }, 401))
    const err = await failure(request('/x'))
    expect(err.kind).toBe('unauthenticated')
    expect(err.code).toBe(1101)
    expect(err.requestId).toBe(RID)
  })

  it('1102 没有权限：查询类请求默认转无权限页，提交类请求默认只提示，可以单独指定', async () => {
    fetchMock.mockImplementation(async () => jsonResponse({ code: CODE_FORBIDDEN, message: '没有权限', requestId: RID }, 403))
    const e1 = await failure(http.get('/x'))
    expect(e1.kind).toBe('forbidden')
    expect(e1.code).toBe(1102)
    await failure(http.post('/x', {}))
    await failure(http.delete('/x'))
    await failure(http.get('/x', { onForbidden: 'message' }))
    await failure(http.post('/x', {}, { onForbidden: 'page' }))
    expect(handled.map(([, ctx]) => `${ctx.method} ${ctx.onForbidden}`)).toEqual(['GET page', 'POST message', 'DELETE message', 'GET message', 'POST page'])
  })

  it('5xxx 的错误码、HTTP 5xx 归为服务端错误', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 5000, message: '系统内部错误', requestId: RID }, 500))
    const e1 = await failure(request('/x'))
    expect(e1.kind).toBe('server')
    expect(e1.message).toBe('系统内部错误')
    expect(e1.requestId).toBe(RID)

    fetchMock.mockResolvedValue(jsonResponse({ code: 5003, requestId: RID }, 503))
    const e2 = await failure(request('/x'))
    expect(e2.kind).toBe('server')
    expect(e2.message).toBe(ERROR_TEXT.server)
  })

  it('5xx 且响应不是统一结构（例如网关的错误页）：统一的提示语，追踪号取响应头 X-Request-Id', async () => {
    fetchMock.mockResolvedValue(new Response('<html>Bad Gateway</html>', { status: 502, headers: { 'X-Request-Id': RID } }))
    const err = await failure(request('/x'))
    expect(err.kind).toBe('server')
    expect(err.status).toBe(502)
    expect(err.message).toBe('服务暂时不可用，请稍后重试')
    expect(err.requestId).toBe(RID)
    expect(displayMessage(err)).toBe(`服务暂时不可用，请稍后重试（请求追踪号：${RID}）`)
  })

  it('响应体里没有追踪号时，用响应头里的', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 1001, message: '参数不合法' }, 400, { 'X-Request-Id': RID }))
    expect((await failure(request('/x'))).requestId).toBe(RID)
  })

  it('没有追踪号时，提示里不带追踪号那一段', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    const err = await failure(request('/x'))
    expect(err.requestId).toBeUndefined()
    expect(displayMessage(err)).toBe('网络连接失败，请检查网络后重试')
  })

  it('被网关拦下的 401、403、404（不是统一结构）', async () => {
    fetchMock.mockResolvedValue(new Response('', { status: 401 }))
    expect((await failure(request('/x'))).kind).toBe('unauthenticated')
    fetchMock.mockResolvedValue(new Response('', { status: 403 }))
    expect((await failure(request('/x'))).kind).toBe('forbidden')
    fetchMock.mockResolvedValue(new Response('Not Found', { status: 404 }))
    const e = await failure(request('/x'))
    expect(e.kind).toBe('http')
    expect(e.message).toBe('请求失败（HTTP 404）')
  })

  it('状态是 200 但内容不是统一结构，按失败处理', async () => {
    fetchMock.mockResolvedValue(new Response('<html></html>', { status: 200 }))
    const e = await failure(request('/x'))
    expect(e.kind).toBe('http')
    expect(e.message).toBe(ERROR_TEXT.format)
  })

  it('网络错误', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    const err = await failure(request('/x'))
    expect(err.kind).toBe('network')
    expect(err.message).toBe('网络连接失败，请检查网络后重试')
    expect(handled).toHaveLength(1)
  })

  it('超时：到时间就中断请求，提示“请求超时”', async () => {
    vi.useFakeTimers()
    hangingFetch()
    const p = failure(request('/slow', { timeout: 5000 }))
    await vi.advanceTimersByTimeAsync(4999)
    expect(handled).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(1)
    const err = await p
    expect(err.kind).toBe('timeout')
    expect(err.message).toBe('请求超时，请稍后重试')
    expect(fetchMock.mock.calls[0][1].signal!.aborted).toBe(true)
    expect(handled).toHaveLength(1)
  })

  it('默认 30 秒超时，可以用 VITE_API_TIMEOUT 改', async () => {
    vi.useFakeTimers()
    hangingFetch()
    const p1 = failure(request('/slow'))
    await vi.advanceTimersByTimeAsync(29999)
    expect(handled).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(1)
    expect((await p1).kind).toBe('timeout')

    vi.stubEnv('VITE_API_TIMEOUT', '1000')
    const p2 = failure(request('/slow'))
    await vi.advanceTimersByTimeAsync(1000)
    expect((await p2).kind).toBe('timeout')
  })

  it('silent 的请求出错时不做统一提示，由调用方自己处理', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 1001, message: '参数不合法', requestId: RID }, 400))
    const err = await failure(request('/x', { silent: true }))
    expect(err.kind).toBe('biz')
    expect(handled).toHaveLength(0)
    expect(err.handled).toBe(false)
  })
})

describe('取消请求', () => {
  it('切换页面时取消没完成的请求：请求被中断，不做任何提示', async () => {
    hangingFetch()
    const p = failure(request('/slow'))
    await Promise.resolve()
    cancelPageRequests()
    const err = await p
    expect(err.kind).toBe('canceled')
    expect(fetchMock.mock.calls[0][1].signal!.aborted).toBe(true)
    expect(handled).toHaveLength(0)
    expect(err.handled).toBe(true)
  })

  it('取消之后新发的请求不受影响', async () => {
    cancelPageRequests()
    fetchMock.mockResolvedValue(jsonResponse({ code: 0, data: 'ok' }))
    await expect(request('/x')).resolves.toBe('ok')
  })

  it('cancelOnLeave 为 false 的请求（例如取会话）不随页面切换取消', async () => {
    let finish: (r: Response) => void = () => {}
    fetchMock.mockImplementation(() => new Promise((resolve) => (finish = resolve)))
    const p = request('/session', { cancelOnLeave: false })
    await Promise.resolve()
    cancelPageRequests()
    expect(fetchMock.mock.calls[0][1].signal!.aborted).toBe(false)
    finish(jsonResponse({ code: 0, data: { ok: true } }))
    await expect(p).resolves.toEqual({ ok: true })
  })

  it('调用方可以用自己的信号取消', async () => {
    hangingFetch()
    const c = new AbortController()
    const p = failure(request('/slow', { signal: c.signal }))
    await Promise.resolve()
    c.abort()
    expect((await p).kind).toBe('canceled')
    expect(handled).toHaveLength(0)
  })

  it('信号已经取消了的，不再发请求', async () => {
    const c = new AbortController()
    c.abort()
    expect((await failure(request('/x', { signal: c.signal }))).kind).toBe('canceled')
    expect(fetchMock).not.toHaveBeenCalled()
  })
})
