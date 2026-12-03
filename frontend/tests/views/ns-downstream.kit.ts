/* “非钢材下游准入与申报核对”几个测试文件共用的搭台：挂页面、走前端的 mock、记下发出去的请求，以及在页面上找东西、点、填的小工具。
 * 做法和 qualification-review.kit.ts 一样。 */
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElConfigProvider, ElDialog, ElMessage, ElMessageBox } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { closeOp, op } from '@/components/op-dialog'
import type { RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetAdmissionMock } from '@/mock/handlers/admission'
import { resetListingMock } from '@/mock/handlers/listing'
import { resetNsDownstreamMock } from '@/mock/handlers/ns-downstream'
import { resetParamMocks } from '@/mock/handlers/params'
import { proto } from '@/mock/prototype'
import { writeMockSession } from '@/mock/session-state'
import type { MockFault } from '@/mock/settings'
import { createMockTransport } from '@/mock/transport'
import { type ApiError, type InterceptedRequest, setApiErrorHandler, setRequestInterceptor } from '@/request'
import NsDownstream from '@/views/admin/ns-downstream.vue'
import { makeApp, resetApp, sessionOf } from '../helpers/app'

export interface Call {
  id: string
  query: Record<string, unknown>
  path: Record<string, unknown>
  body: unknown
}

/** 一次测试里的状态；每个用例开始前清掉 */
export const kit = {
  calls: [] as Call[],
  /** 请求层交给统一错误处理的错误（应用里是在这里弹提示的） */
  errors: [] as ApiError[],
  fault: null as MockFault | null,
  delay: 0,
  /** 给了就由它先回；返回（或者等出来是）undefined 的交给 mock；可以返回 Promise，返回 Response 的原样用 */
  override: null as ((req: InterceptedRequest) => unknown) | null,
  /** override 里用：先让 mock 回，拿到数据改一改再回 */
  passthrough: (() => Promise.resolve(undefined)) as (req: InterceptedRequest) => Promise<unknown>,
  wrapper: null as VueWrapper | null,
  router: null as Awaited<ReturnType<typeof makeApp>>['router'] | null,
}

/* 生效日期的初始值、“晚于今天”都是拿现在的时间算的：把“现在”定在示例数据的“今天”上午（只换掉 Date，定时器照常走） */
export const NOW = '2026-11-24T10:00:00+08:00'

/* mock 里的示例 */
export const ME = '林若彤'
export const OTHER = '赵启明'
/** 准入申请的六家企业（名称是原型公共脚本按种子生成的） */
export const applicants = (): string[] => proto<(n: number, seed: number) => { name: string }[]>('M.enterprises')(6, 20261130).map((e) => e.name)
/** 申报核对的四家：待跟进（上传了没申报的）、待跟进（申报的没有数据）、已提醒、企业已更正 */
export const CHECKED = ['昆山正大钢铁有限公司', '泰州华东五金有限公司', '嘉兴永信物资有限公司', '镇江鼎盛建筑配件有限公司']

export function ok(data: unknown): Response {
  return new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-test', data }), { status: 200 })
}

export function bizError(code: number, message: string, status = 409): Response {
  return new Response(JSON.stringify({ code, message, requestId: 'req-test', data: null }), { status })
}

/** 在测试文件最外面调一次：每个用例前后搭台、拆台 */
export function useKit(): void {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(NOW))
    resetAdmissionMock()
    resetListingMock()
    resetParamMocks()
    resetNsDownstreamMock()
    writeMockSession({ loggedIn: true, portal: 'admin' })
    kit.calls.length = 0
    kit.errors.length = 0
    kit.fault = null
    kit.delay = 0
    kit.override = null
    const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => kit.fault, delay: () => kit.delay })
    setRequestInterceptor((req) => {
      kit.calls.push({
        id: req.operationId ?? '',
        query: { ...(req.query as Record<string, unknown> | undefined) },
        path: { ...(req.pathParams as Record<string, unknown> | undefined) },
        body: req.body === undefined ? undefined : JSON.parse(JSON.stringify(req.body)),
      })
      kit.passthrough = (r) => (transport(r) ?? Promise.reject(new Error('mock 没有接这个请求'))).then((res) => res.json()).then((j: { data: unknown }) => j.data)
      const mine = kit.override?.(req)
      if (mine === undefined) return transport(req)
      /* override 可以是 async 的：它等出来是 undefined 也一样交给 mock */
      return Promise.resolve(mine).then((v) => (v === undefined ? (transport(req) ?? Promise.reject(new Error('mock 没有接这个请求'))) : v instanceof Response ? v : ok(v)))
    })
    setApiErrorHandler((err) => void kit.errors.push(err))
  })

  afterEach(() => {
    kit.wrapper?.unmount()
    kit.wrapper = null
    kit.router = null
    closeOp()
    ElMessage.closeAll()
    ElMessageBox.close()
    setRequestInterceptor(null)
    setApiErrorHandler(null)
    resetApp()
    vi.useRealTimers()
  })
}

export async function settle(times = 8): Promise<void> {
  for (let i = 0; i < times; i++) {
    await flushPromises()
    await nextTick()
    await new Promise((r) => setTimeout(r, 0))
  }
}

export const sleep = (ms: number): Promise<void> => new Promise((r) => setTimeout(r, ms))

/** 等到条件成立（页面上有防抖、接着发请求的地方用），等不到就报错 */
export async function until(check: () => boolean, what: string, timeout = 3000): Promise<void> {
  const end = performance.now() + timeout
  while (!check()) {
    if (performance.now() > end) throw new Error(`没有等到：${what}`)
    await sleep(20)
    await settle(1)
  }
  await settle(2)
}

export async function open(roles: RoleCode[] = ['OP_OPERATOR'], path = '/admin/ns-downstream', userName = ME): Promise<VueWrapper> {
  const app = await makeApp(sessionOf('admin', { roles, userName }), path)
  kit.router = app.router
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(NsDownstream)) })
  kit.wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await settle()
  return kit.wrapper
}

export const text = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim()
export const all = <T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T[] => Array.from(root.querySelectorAll<T>(selector))

export function button(label: string, root: ParentNode = document.body): HTMLButtonElement {
  const found = all('button', root).filter((b) => text(b) === label)
  if (!found.length) throw new Error(`没有找到按钮“${label}”`)
  return found[found.length - 1] as HTMLButtonElement
}

export const hasButton = (label: string, root: ParentNode = document.body): boolean => all('button', root).some((b) => text(b) === label)
export const buttons = (root: ParentNode): string[] => all('button', root).map((b) => text(b))

export async function click(el: Element): Promise<void> {
  await new DOMWrapper(el).trigger('click')
  await settle()
}

export async function type(el: Element, value: string): Promise<void> {
  await new DOMWrapper(el).setValue(value)
  await settle(2)
}

/** 单选（一排按钮那种和圆点那种都行）：按文字选一项 */
export async function pick(root: ParentNode, label: string): Promise<void> {
  const found = all('.el-radio-button, .el-radio', root).find((r) => text(r) === label)
  if (!found) throw new Error(`没有找到单选项“${label}”`)
  await new DOMWrapper(found.querySelector('input')!).setValue(true)
  await settle(2)
}

/** 一组单选的各项：文字、选中没有、能不能点 */
export const radios = (root: ParentNode): { label: string; checked: boolean; disabled: boolean }[] =>
  all('.el-radio-button, .el-radio', root).map((r) => {
    const input = r.querySelector('input')!
    return { label: text(r), checked: input.checked, disabled: input.disabled }
  })

export const messages = (): string[] => all('.el-message').map((m) => text(m))

export const headers = (root: ParentNode): string[] => all('.el-table__header th', root).map((th) => text(th))
export const rows = (root: ParentNode): string[][] => all('.el-table__body tr.el-table__row', root).map((tr) => all('td', tr).map((td) => text(td)))
export const emptyText = (root: ParentNode): string => text(root.querySelector('.el-table__empty-block'))

/** 表格里的一行，按第一格里的企业名称找 */
export function rowOf(root: ParentNode, name: string): HTMLElement {
  const found = all('.el-table__body tr.el-table__row', root).find((tr) => text(tr.querySelector('td b')) === name)
  if (!found) throw new Error(`表里没有“${name}”这一行`)
  return found
}

export type TabName = 'app' | 'intent' | 'mis' | 'stat' | 'band'
export const pane = (name: TabName): HTMLElement => document.querySelector<HTMLElement>(`#pane-${name}`)!

export async function toTab(name: TabName): Promise<HTMLElement> {
  await click(document.querySelector(`#tab-${name}`)!)
  return pane(name)
}

export const statCards = (): { label: string; value: string; foot: string }[] =>
  all('.stp-content > .grid.c5 > .stat').map((s) => ({ label: text(s.querySelector('.label')), value: text(s.querySelector('.value')), foot: text(s.querySelector('.foot')) }))

/** 页签上的红点里的数；没有红点是空串 */
export const tabBadge = (name: TabName): string => text(document.querySelector(`#tab-${name} .el-badge__content`))

export function descriptionsOf(root: ParentNode): Record<string, string> {
  return Object.fromEntries(all('.el-descriptions__label', root).map((label) => [text(label), text(label.nextElementSibling)]))
}

/* 弹窗关掉以后它的外层还留在页面上（jsdom 里收起的动画不会走完），所以开没开看组件的状态，再按标题找到它 */
export const openTitles = (): string[] =>
  kit
    .wrapper!.findAllComponents(ElDialog)
    .filter((d) => d.props('modelValue'))
    .map((d) => String(d.props('title')))

export function dialog(title?: string): HTMLElement {
  const want = title ?? openTitles().at(-1)
  const found = all('.el-dialog').filter((d) => text(d.querySelector('.el-dialog__title')) === want)
  if (want === undefined || !found.length) throw new Error(`没有开着的弹窗${title ? `“${title}”` : ''}`)
  return found[found.length - 1]
}

/** 公共的操作弹窗（填依据的那种）。它由 AppLayout 挂载 */
export function opDialog(): HTMLElement {
  if (!op.show || !op.cfg) throw new Error('操作弹窗没有开')
  return dialog(op.cfg.title)
}

export const opOpen = (): boolean => op.show

/** 点了会开公共操作弹窗的按钮。弹窗组件是用到才加载的，第一次开要等它加载完 */
export async function clickToOp(el: Element): Promise<HTMLElement> {
  await click(el)
  await until(() => op.show && !!op.cfg && all('.el-dialog').some((d) => text(d.querySelector('.el-dialog__title')) === op.cfg!.title), '操作弹窗打开')
  return opDialog()
}

export function last(id: string): Call {
  const found = kit.calls.filter((c) => c.id === id).at(-1)
  if (!found) throw new Error(`没有发过 ${id}`)
  return found
}
export const count = (id: string): number => kit.calls.filter((c) => c.id === id).length

/** 弹窗里的一个填写项，按前面的名称找 */
export function field(root: ParentNode, label: string): HTMLElement {
  const found = all('.el-form-item', root).find((f) => text(f.querySelector('.el-form-item__label')) === label)
  if (!found) throw new Error(`弹窗里没有“${label}”这一项`)
  return found
}

export const hasField = (root: ParentNode, label: string): boolean => all('.el-form-item', root).some((f) => text(f.querySelector('.el-form-item__label')) === label)

/** 一组多选的各项：文字、勾上没有 */
export const checks = (root: ParentNode): { label: string; checked: boolean }[] => all('.el-checkbox', root).map((c) => ({ label: text(c), checked: c.querySelector('input')!.checked }))

/** 多选：按文字勾上或去掉一项 */
export async function check(root: ParentNode, label: string, on: boolean): Promise<void> {
  const found = all('.el-checkbox', root).find((c) => text(c) === label)
  if (!found) throw new Error(`没有找到多选项“${label}”`)
  await new DOMWrapper(found.querySelector('input')!).setValue(on)
  await settle(2)
}

/** 文字里的链接（“调整核对参数”“撤回”那种），按文字找 */
export function link(label: string, root: ParentNode = document.body): HTMLElement {
  const found = all('a', root).filter((a) => text(a) === label)
  if (!found.length) throw new Error(`没有找到链接“${label}”`)
  return found[found.length - 1]
}

export const hasLink = (label: string, root: ParentNode = document.body): boolean => all('a', root).some((a) => text(a) === label)

/** 数字框：填一个数（填完要失去焦点才算数） */
export async function typeNumber(root: ParentNode, value: number | string): Promise<void> {
  const input = root.querySelector<HTMLInputElement>('.el-input-number input')
  if (!input) throw new Error('没有找到数字框')
  const w = new DOMWrapper(input)
  await w.setValue(String(value))
  await w.trigger('change')
  await w.trigger('blur')
  await settle(2)
}
