/* 全品类主数据工作台（T-M1-14 的部分）几个测试文件共用的搭台：挂页面、走前端的 mock、记下发出去的请求，
 * 以及在页面上找东西、点、填的小工具。和 master-category.test.ts 开头的那一套是同一个做法，多记了请求体。 */
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElConfigProvider, ElDialog, ElMessage, ElMessageBox, ElSelect } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { closeOp } from '@/components/op-dialog'
import type { RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetDisclosureMocks } from '@/mock/handlers/disclosure'
import { resetMasterCategoryMock } from '@/mock/handlers/master-category'
import { resetMasterChangeMock } from '@/mock/handlers/master-change'
import { resetMasterDimensionMock } from '@/mock/handlers/master-dimension'
import { resetMasterMaterialMock } from '@/mock/handlers/master-material'
import { writeMockSession } from '@/mock/session-state'
import type { MockFault } from '@/mock/settings'
import { createMockTransport } from '@/mock/transport'
import { type ApiError, type InterceptedRequest, setApiErrorHandler, setRequestInterceptor } from '@/request'
import MasterCategory from '@/views/admin/master-category.vue'
import { makeApp, resetApp, sessionOf } from '../helpers/app'

export interface Call {
  id: string
  query: Record<string, unknown>
  path: Record<string, unknown>
  body: unknown
}

/** 一次测试里的状态；每个用例开始前清掉 */
export const kit = {
  /** 发出去的请求：操作标识、路径参数、查询参数、请求体 */
  calls: [] as Call[],
  /** 请求层交给统一错误处理的错误（应用里是在这里弹提示的） */
  errors: [] as ApiError[],
  fault: null as MockFault | null,
  delay: 0,
  /** 给了就由它先回；返回 undefined 的交给 mock；返回 Response 的原样用 */
  override: null as ((req: InterceptedRequest) => unknown) | null,
  /** override 里用：先让 mock 回，拿到数据改一改再回（override 可以返回 Promise） */
  passthrough: (() => Promise.resolve(undefined)) as (req: InterceptedRequest) => Promise<unknown>,
  wrapper: null as VueWrapper | null,
  router: null as Awaited<ReturnType<typeof makeApp>>['router'] | null,
}

export function ok(data: unknown): Response {
  return new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-test', data }), { status: 200 })
}

/** 业务错误的响应（HTTP 状态照后端：1102 是 403，其余按给的） */
export function bizError(code: number, message: string, status = 409): Response {
  return new Response(JSON.stringify({ code, message, requestId: 'req-test', data: null }), { status })
}

/** 在测试文件最外面调一次：每个用例前后搭台、拆台 */
export function useKit(): void {
  beforeEach(() => {
    resetMasterCategoryMock()
    resetMasterDimensionMock()
    resetMasterMaterialMock()
    resetMasterChangeMock()
    resetDisclosureMocks()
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
      return Promise.resolve(mine).then((v) => (v instanceof Response ? v : ok(v)))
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
  const end = Date.now() + timeout
  while (!check()) {
    if (Date.now() > end) throw new Error(`没有等到：${what}`)
    await sleep(20)
    await settle(1)
  }
  await settle(2)
}

export async function open(roles: RoleCode[] = ['OP_MASTER']): Promise<VueWrapper> {
  const app = await makeApp(sessionOf('admin', { roles }), '/admin/master-category')
  kit.router = app.router
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(MasterCategory)) })
  kit.wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await settle()
  return kit.wrapper
}

export const text = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim()

/* jsdom 里离场动画走不完，v-if 去掉的标签还留在页面上（带着 leave 的样式类）。数标签、读一行的文字时不算它们 */
const leaving = (el: Element): boolean => /-leave-(active|to)\b/.test(el.className)

export const all = <T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T[] => Array.from(root.querySelectorAll<T>(selector))

export const tags = (root: ParentNode, selector = '.el-tag'): string[] => all(selector, root).filter((t) => !leaving(t)).map((t) => text(t))

export function liveText(el: Element): string {
  const copy = el.cloneNode(true) as Element
  Array.from(copy.querySelectorAll('*')).filter(leaving).forEach((x) => x.remove())
  return text(copy)
}

export function one<T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T {
  const found = root.querySelector<T>(selector)
  if (!found) throw new Error(`页面上没有 ${selector}`)
  return found
}

/** 页面上的一块，按 data-block 找 */
export const block = (name: string): HTMLElement => one(`.stp-content [data-block="${name}"]`)

export function button(label: string, root: ParentNode = document.body): HTMLButtonElement {
  const found = all<HTMLButtonElement>('button', root).filter((b) => text(b) === label)
  if (!found.length) throw new Error(`没有找到按钮“${label}”`)
  return found[found.length - 1]
}

export const hasButton = (label: string, root: ParentNode = document.body): boolean => all('button', root).some((b) => text(b) === label)

/** 一块里各个按钮上的字 */
export const buttons = (root: ParentNode): string[] => all('button', root).map((b) => text(b))

export async function click(el: Element): Promise<void> {
  await new DOMWrapper(el).trigger('click')
  await settle()
}

export async function type(el: Element, value: string): Promise<void> {
  await new DOMWrapper(el).setValue(value)
  await settle(2)
}

/* 弹窗关掉以后它的外层还留在页面上（jsdom 里收起的动画不会走完），所以开没开看组件的状态，再按标题找到它 */
export const openTitles = (): string[] =>
  kit
    .wrapper!.findAllComponents(ElDialog)
    .filter((d) => d.props('modelValue'))
    .map((d) => String(d.props('title')))

/** 现在开着的弹窗 */
export function dialog(): HTMLElement {
  const title = openTitles().at(-1)
  const found = all('.el-dialog').filter((d) => text(d.querySelector('.el-dialog__title')) === title)
  if (title === undefined || !found.length) throw new Error('没有开着的弹窗')
  return found[found.length - 1]
}

/** 点右上角的叉关掉现在开着的弹窗（jsdom 里叉的点击走不到关闭，直接让弹窗组件报“关了”，和点叉走的是同一个事件） */
export async function closeDialog(): Promise<void> {
  const open = kit.wrapper!.findAllComponents(ElDialog).filter((d) => d.props('modelValue'))
  if (!open.length) throw new Error('没有开着的弹窗')
  open[open.length - 1].vm.$emit('update:modelValue', false)
  await settle()
}

/** 现在开着的确认框（Element Plus 的 MessageBox） */
export function box(): HTMLElement {
  const found = all('.el-message-box').filter((b) => !leaving(b.parentElement ?? b) && (b.closest('.el-overlay') as HTMLElement | null)?.style.display !== 'none')
  if (!found.length) throw new Error('没有开着的确认框')
  return found[found.length - 1]
}

export const messages = (): string[] => all('.el-message').map((m) => text(m))

/** 普通表格（plain-table）的表头和各行 */
export const plainHead = (table: Element): string[] => all('thead th', table).map((th) => text(th))
export const plainRows = (table: Element): string[][] => all('tbody tr', table).map((tr) => all('td', tr).map((td) => text(td)))

/** Element Plus 表格的表头和各行 */
export const headers = (root: ParentNode): string[] => all('.el-table__header th', root).map((th) => text(th))
export const rows = (root: ParentNode): string[][] => all('.el-table__body tr.el-table__row', root).map((tr) => all('td', tr).map((td) => text(td)))
export const emptyText = (root: ParentNode): string => text(root.querySelector('.el-table__empty-text'))

export function rowOf(root: ParentNode, name: string): HTMLElement {
  const found = all('.el-table__body tr.el-table__row, tbody tr', root).find((tr) => text(tr.querySelector('td')).startsWith(name))
  if (!found) throw new Error(`表里没有“${name}”这一行`)
  return found
}

/** 页签条上的名称（带角标的连角标一起） */
export const tabLabels = (root: ParentNode): string[] => all('.el-tabs__item', root).map((t) => text(t))

export async function switchTab(root: ParentNode, name: string): Promise<void> {
  await click(one(`#tab-${name}`, root))
}

/** 下拉框：按 data-role 找到组件，直接给它选一个值（jsdom 里下拉面板不好点） */
export async function choose(role: string, value: unknown): Promise<void> {
  const select = kit.wrapper!.findAllComponents(ElSelect).find((s) => s.attributes('data-role') === role)
  if (!select) throw new Error(`没有 data-role="${role}" 的下拉框`)
  select.vm.$emit('update:modelValue', value)
  select.vm.$emit('change', value)
  await settle()
}

/** 按组件名和 data-role 找到一个 Element Plus 组件，直接给它一个值（日期、单选组、级联这些在 jsdom 里不好点） */
export async function setValue(component: string, value: unknown, root?: Element, role?: string): Promise<void> {
  const found = kit.wrapper!.findAllComponents({ name: component }).filter((c) => (!root || root.contains(c.element)) && (!role || c.attributes('data-role') === role))
  if (!found.length) throw new Error(`没有找到组件 ${component}${role ? `（${role}）` : ''}`)
  found[found.length - 1].vm.$emit('update:modelValue', value)
  found[found.length - 1].vm.$emit('change', value)
  await settle()
}

export const requested = (id: string): Call[] => kit.calls.filter((c) => c.id === id)

/** 写请求（不是 list、get、try 开头的）：操作标识按发出的先后 */
export const writes = (): string[] => kit.calls.map((c) => c.id).filter((id) => !/^(list|get|try)/.test(id))
