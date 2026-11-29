/* 全局错误处理：各类错误分别怎么提示、转到哪里。 */
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h } from 'vue'
import { ApiError, http, setApiErrorHandler } from '@/request'
import { CROSS_SITE_HINT, PAGE_ERROR_TEXT, ROUTE_ERROR_TEXT, createApiErrorHandler, installErrorHandling } from '@/request/error-handler'
import { makeApp, resetApp, sessionOf, type TestApp } from '../helpers/app'

const RID = 'req-00ff00ff00ff00ff'
const jsonResponse = (body: unknown, status = 200): Response => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

let app: TestApp
const notes: [string, string][] = []
const notify = (text: string, type: string): void => void notes.push([text, type])
const fetchMock = vi.fn<(url: string, init: RequestInit) => Promise<Response>>()

beforeEach(async () => {
  notes.length = 0
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
  app = await makeApp(sessionOf('upstream'), '/upstream/query?cat=管材')
  setApiErrorHandler(createApiErrorHandler(app.router, app.pinia, notify))
})

const uninstall: (() => void)[] = []

afterEach(() => {
  uninstall.splice(0).forEach((off) => off())
  setApiErrorHandler(null)
  resetApp()
})

const route = () => app.router.currentRoute.value

describe('接口错误的统一处理', () => {
  it('业务失败：提示后端给的提示语，带请求追踪号；页面留在原处', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 2001, message: '名额不足，还差 3 个', requestId: RID }, 409))
    await expect(http.post('/orders', {})).rejects.toBeInstanceOf(ApiError)
    expect(notes).toEqual([[`名额不足，还差 3 个（请求追踪号：${RID}）`, 'error']])
    expect(route().name).toBe('upstream-query')
  })

  it('1101 未登录：清掉本地会话，提示，转到未登录页并记下原来的地址', async () => {
    expect(app.session.loggedIn).toBe(true)
    fetchMock.mockResolvedValue(jsonResponse({ code: 1101, message: '未登录或登录已失效', requestId: RID }, 401))
    await expect(http.get('/board')).rejects.toMatchObject({ kind: 'unauthenticated' })
    await vi.waitFor(() => expect(route().name).toBe('login-required'))
    expect(route().query.redirect).toBe('/upstream/query?cat=管材')
    expect(app.session.loggedIn).toBe(false)
    expect(notes).toEqual([[`未登录或登录已失效（请求追踪号：${RID}）`, 'warning']])
  })

  it('1102 没有权限，查询类请求：转到无权限页，带上追踪号', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 1102, message: '没有权限', requestId: RID }, 403))
    await expect(http.get('/board')).rejects.toMatchObject({ kind: 'forbidden' })
    await vi.waitFor(() => expect(route().name).toBe('forbidden'))
    expect(route().query).toEqual({ from: '/upstream/query?cat=管材', rid: RID })
    expect(notes).toEqual([])
    expect(app.session.loggedIn).toBe(true)
  })

  it('1102 没有权限，提交类请求：只提示，页面留在原处', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 1102, message: '没有权限执行导出', requestId: RID }, 403))
    await expect(http.post('/export', {})).rejects.toMatchObject({ kind: 'forbidden' })
    await flushPromises()
    expect(route().name).toBe('upstream-query')
    expect(notes).toEqual([[`没有权限执行导出（请求追踪号：${RID}）`, 'error']])
  })

  it('1102 以后重新取一次会话：在别的标签页切换过身份的话，这里的身份跟着变，“回到首页”去的是新身份的首页', async () => {
    const loads = app.source.loads
    /* 服务端那边已经换成了下游身份 */
    app.source.current = sessionOf('downstream')
    fetchMock.mockResolvedValue(jsonResponse({ code: 1102, message: '没有权限', requestId: RID }, 403))
    await expect(http.get('/board')).rejects.toMatchObject({ kind: 'forbidden' })
    await vi.waitFor(() => expect(route().name).toBe('forbidden'))
    await vi.waitFor(() => expect(app.session.portal).toBe('downstream'))
    expect(app.source.loads).toBe(loads + 1)
    await app.router.push('/')
    expect(route().name).toBe('downstream-home')
  })

  it('1102 以后重新取会话失败（后端不可用）：不再多提示一次，原来的会话留着', async () => {
    app.source.load = () => Promise.reject(new ApiError('server', '服务暂时不可用'))
    fetchMock.mockResolvedValue(jsonResponse({ code: 1102, message: '没有权限执行导出', requestId: RID }, 403))
    await expect(http.post('/export', {})).rejects.toMatchObject({ kind: 'forbidden' })
    await flushPromises()
    expect(notes).toEqual([[`没有权限执行导出（请求追踪号：${RID}）`, 'error']])
    expect(app.session.portal).toBe('upstream')
    expect(app.session.loggedIn).toBe(true)
  })

  it('1301 请求来源不是本站：只提示，不转无权限页，不清会话；哪怕调用方指定了转页也一样', async () => {
    const reply = (): Response => jsonResponse({ code: 1301, message: '请求来源不是本站，已拒绝', requestId: RID }, 403)
    const text = `请求来源不是本站，已拒绝。${CROSS_SITE_HINT}（请求追踪号：${RID}）`
    fetchMock.mockImplementation(async () => reply())
    await expect(http.post('/session/switch-portal', { portal: 'downstream' })).rejects.toMatchObject({ kind: 'crossSite', code: 1301, status: 403, handled: true })
    await expect(http.post('/export', {}, { onForbidden: 'page' })).rejects.toMatchObject({ kind: 'crossSite' })
    await flushPromises()
    expect(route().name).toBe('upstream-query')
    expect(route().fullPath).toBe('/upstream/query?cat=管材')
    expect(app.session.loggedIn).toBe(true)
    expect(notes).toEqual([[text, 'error'], [text, 'error']])
  })

  it('1301 没带提示语和追踪号时，用前端自己的一句', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 1301 }, 403))
    await expect(http.post('/export', {})).rejects.toMatchObject({ kind: 'crossSite', message: '请求来源不是本站，已拒绝' })
    expect(notes).toEqual([[`请求来源不是本站，已拒绝。${CROSS_SITE_HINT}`, 'error']])
    expect(route().name).toBe('upstream-query')
  })

  it('HTTP 403 但错误码是别的：按业务失败提示，不当成没有权限', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ code: 1399, message: '别的拒绝原因', requestId: RID }, 403))
    await expect(http.get('/board')).rejects.toMatchObject({ kind: 'biz', code: 1399 })
    await flushPromises()
    expect(route().name).toBe('upstream-query')
    expect(notes).toEqual([[`别的拒绝原因（请求追踪号：${RID}）`, 'error']])
  })

  it('网络错误、超时、5xx：统一的提示语', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
    await expect(http.get('/a')).rejects.toMatchObject({ kind: 'network' })
    fetchMock.mockResolvedValueOnce(new Response('gateway', { status: 504, headers: { 'X-Request-Id': RID } }))
    await expect(http.get('/a')).rejects.toMatchObject({ kind: 'server' })
    fetchMock.mockResolvedValueOnce(jsonResponse({ code: 5000, message: '系统内部错误', requestId: RID }, 500))
    await expect(http.get('/a')).rejects.toMatchObject({ kind: 'server' })
    vi.useFakeTimers()
    fetchMock.mockImplementationOnce((_u, init) => new Promise((_r, reject) => init.signal!.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')))))
    const p = http.get('/a', { timeout: 100 })
    const caught: Promise<ApiError> = p.then(() => { throw new Error('应当超时') }, (e: ApiError) => e)
    await vi.advanceTimersByTimeAsync(100)
    expect((await caught).kind).toBe('timeout')
    vi.useRealTimers()
    expect(notes).toEqual([
      ['网络连接失败，请检查网络后重试', 'error'],
      [`服务暂时不可用，请稍后重试（请求追踪号：${RID}）`, 'error'],
      [`系统内部错误（请求追踪号：${RID}）`, 'error'],
      ['请求超时，请稍后重试', 'error'],
    ])
    expect(route().name).toBe('upstream-query')
  })

  it('切换页面取消的请求不提示', async () => {
    fetchMock.mockImplementation((_u, init) => new Promise((_r, reject) => init.signal!.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')))))
    const p = http.get('/slow').catch((e: ApiError) => e)
    await Promise.resolve()
    await app.router.push('/upstream/export')
    expect(((await p) as ApiError).kind).toBe('canceled')
    expect(notes).toEqual([])
  })

  it('同一个页面内只改查询参数，不取消请求', async () => {
    let finish: (r: Response) => void = () => {}
    fetchMock.mockImplementation(() => new Promise((resolve) => (finish = resolve)))
    const p = http.get('/slow')
    await Promise.resolve()
    await app.router.push('/upstream/query?cat=板材')
    expect(fetchMock.mock.calls[0][1].signal!.aborted).toBe(false)
    finish(jsonResponse({ code: 0, data: 1 }))
    await expect(p).resolves.toBe(1)
  })
})

describe('兜底：页面脚本出错、没人处理的异步错误、路由加载失败', () => {
  it('组件里抛出的错误：统一提示，细节只进控制台；已经提示过的接口错误不重复提示', async () => {
    const errorLog = vi.spyOn(console, 'error').mockImplementation(() => {})
    const Boom = defineComponent({
      props: { err: { type: Object, required: true } },
      mounted() {
        throw this.err
      },
      render: () => h('div'),
    })
    const run = (err: unknown): void => {
      const vueApp = createApp(Boom, { err })
      uninstall.push(installErrorHandling(vueApp, app.router, app.pinia, notify))
      vueApp.mount(document.createElement('div'))
    }
    run(new Error('内部细节：某个变量是 undefined'))
    expect(notes).toEqual([[PAGE_ERROR_TEXT, 'error']])
    expect(notes[0][0]).not.toContain('undefined')
    expect(errorLog).toHaveBeenCalled()

    const done = new ApiError('biz', '名额不足', { requestId: RID })
    done.handled = true
    run(done)
    expect(notes).toHaveLength(1)

    run(new ApiError('canceled', '请求已取消'))
    expect(notes).toHaveLength(1)

    run(new ApiError('biz', '名额不足', { requestId: RID }))
    expect(notes[1]).toEqual([`名额不足（请求追踪号：${RID}）`, 'error'])
  })

  it('没人处理的异步错误：统一提示；已经提示过的接口错误不再提示', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    uninstall.push(installErrorHandling(createApp({ render: () => null }), app.router, app.pinia, notify))
    const fire = (reason: unknown): Event => {
      const ev = new Event('unhandledrejection', { cancelable: true }) as Event & { reason: unknown }
      ev.reason = reason
      window.dispatchEvent(ev)
      return ev
    }
    fire(new Error('boom'))
    expect(notes).toEqual([[PAGE_ERROR_TEXT, 'error']])
    const done = new ApiError('server', '服务暂时不可用，请稍后重试')
    done.handled = true
    const ev = fire(done)
    expect(ev.defaultPrevented).toBe(true)
    expect(notes).toHaveLength(1)
  })

  it('路由加载失败：提示“页面加载失败”', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    uninstall.push(installErrorHandling(createApp({ render: () => null }), app.router, app.pinia, notify))
    app.router.addRoute({ path: '/broken', component: () => Promise.reject(new Error('Failed to fetch dynamically imported module')), meta: { public: true } })
    await app.router.push('/broken').catch(() => {})
    expect(notes).toEqual([[ROUTE_ERROR_TEXT, 'error']])
  })

  it('进页面之前接口失败（例如取会话时后端不可用）：提示接口的错误，带追踪号', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    uninstall.push(installErrorHandling(createApp({ render: () => null }), app.router, app.pinia, notify))
    app.router.beforeEach((to) => {
      if (to.path === '/upstream/query') throw new ApiError('server', '系统内部错误', { code: 5001, requestId: 'req-00000000000000ab' })
    })
    await app.router.push('/upstream/query').catch(() => {})
    expect(notes).toEqual([['系统内部错误（请求追踪号：req-00000000000000ab）', 'error']])
  })
})
