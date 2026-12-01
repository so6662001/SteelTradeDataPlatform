/* PG-D02 ERP 接口接入：页面的各个区块、全部操作和弹窗，以及空数据、加载中、出错、只读角色几种状态，
 * 还有“密钥明文不落任何存储、不进控制台”。
 * 接口走前端的 mock（和开发时开 mock 走的是同一条路），mock 的示例数据是原型页面上的那些。 */
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { ElConfigProvider, ElDialog, ElMessage, ElMessageBox, ElRadioGroup, ElSelect } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import type { AccessApp, AccessAppIssued, AccessAppList, AccessCallLog } from '@/api/sdp-downstream-api'
import type { RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetAccessMock } from '@/mock/handlers/access'
import { resetUploadSettingMock } from '@/mock/handlers/upload-setting'
import { writeMockSession } from '@/mock/session-state'
import type { MockFault } from '@/mock/settings'
import { callMock, createMockTransport } from '@/mock/transport'
import { type ApiError, type InterceptedRequest, setApiErrorHandler, setRequestInterceptor } from '@/request'
import ApiAccess from '@/views/downstream/api-access.vue'
import { WAITING } from '@/views/downstream/api-access/text'
import { makeApp, resetApp, sessionOf } from '../helpers/app'

/** 发出去的请求：操作标识、路径参数、查询参数、请求体 */
const calls: { id: string; path: Record<string, unknown>; query: Record<string, unknown>; body: unknown }[] = []
/** 请求层交给统一错误处理的错误（应用里是在这里弹提示的） */
const errors: ApiError[] = []
/** 后端（这里是 mock）回过的密钥明文：每个用例结束时拿它们去查存储和控制台 */
const issuedSecrets: string[] = []
let fault: MockFault | null = null
let delay = 0
/** 给了就由它先回；返回 undefined 的交给 mock */
let override: ((req: InterceptedRequest) => unknown) | null = null
let wrapper: VueWrapper | null = null
const consoleCalls: string[] = []

function ok(data: unknown): Response {
  return new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-test', data }), { status: 200 })
}

beforeEach(() => {
  resetAccessMock()
  resetUploadSettingMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
  calls.length = 0
  errors.length = 0
  issuedSecrets.length = 0
  consoleCalls.length = 0
  fault = null
  delay = 0
  override = null
  const transport = createMockTransport({ registry: mocks, applies: () => true, fault: () => fault, delay: () => delay })
  setRequestInterceptor((req) => {
    calls.push({ id: req.operationId ?? '', path: { ...(req.pathParams as Record<string, unknown> | undefined) }, query: { ...(req.query as Record<string, unknown> | undefined) }, body: req.body })
    const mine = override?.(req)
    const answer = mine === undefined ? transport(req)! : Promise.resolve(ok(mine))
    if (req.operationId !== 'createDownstreamAccessApp' && req.operationId !== 'rotateDownstreamAccessSecret') return answer
    return answer.then(async (res) => {
      const payload = (await res.clone().json()) as { data: AccessAppIssued | null }
      if (payload.data) issuedSecrets.push(payload.data.secret)
      return res
    })
  })
  setApiErrorHandler((err) => void errors.push(err))
  for (const level of ['log', 'info', 'warn', 'error', 'debug'] as const) {
    vi.spyOn(console, level).mockImplementation((...args: unknown[]) => void consoleCalls.push(args.map((a) => (typeof a === 'string' ? a : JSON.stringify(a))).join(' ')))
  }
})

afterEach(() => {
  /* 底线：后端回过的每一把密钥，都不在浏览器的存储里，也没有打进控制台 */
  const stored = [window.localStorage, window.sessionStorage].map((s) => Array.from({ length: s.length }, (_, i) => `${s.key(i)}=${s.getItem(s.key(i)!)}`).join('\n')).join('\n')
  const cookie = document.cookie
  const printed = [...consoleCalls]
  /* 先收拾，再判断：判断不过也不把这个用例的页面、存储留给下一个用例 */
  vi.restoreAllMocks()
  wrapper?.unmount()
  wrapper = null
  ElMessage.closeAll()
  ElMessageBox.close()
  setRequestInterceptor(null)
  setApiErrorHandler(null)
  resetApp()
  window.sessionStorage.clear()
  for (const secret of issuedSecrets) {
    expect(stored.includes(secret), '密钥明文不许写进 localStorage、sessionStorage').toBe(false)
    expect(printed.some((line) => line.includes(secret)), '密钥明文不许打进控制台').toBe(false)
    expect(cookie.includes(secret), '密钥明文不许写进 Cookie').toBe(false)
  }
})

async function settle(times = 8): Promise<void> {
  for (let i = 0; i < times; i++) {
    await flushPromises()
    await nextTick()
    await new Promise((r) => setTimeout(r, 0))
  }
}

const sleep = (ms: number): Promise<void> => new Promise((r) => setTimeout(r, ms))

async function open(roles: RoleCode[] = ['DN_INTEGRATOR']): Promise<VueWrapper> {
  const app = await makeApp(sessionOf('downstream', { roles }), '/downstream/api-access')
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(ApiAccess)) })
  wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
  await settle()
  return wrapper
}

const text = (el: Element | null | undefined): string => (el?.textContent ?? '').replace(/\s+/g, ' ').trim()
const all = <T extends HTMLElement = HTMLElement>(selector: string, root: ParentNode = document.body): T[] => Array.from(root.querySelectorAll<T>(selector))

function block(name: string): HTMLElement {
  const found = document.body.querySelector<HTMLElement>(`[data-block="${name}"]`)
  if (!found) throw new Error(`页面上没有“${name}”这一块`)
  return found
}

function button(label: string, root: ParentNode = document.body): HTMLButtonElement {
  const found = all('button', root).filter((b) => text(b) === label)
  if (!found.length) throw new Error(`没有找到按钮“${label}”`)
  return found[found.length - 1] as HTMLButtonElement
}

const hasButton = (label: string, root: ParentNode = document.body): boolean => all('button', root).some((b) => text(b) === label)

async function click(el: Element): Promise<void> {
  await new DOMWrapper(el).trigger('click')
  await settle()
}

async function type(el: Element, value: string): Promise<void> {
  await new DOMWrapper(el).setValue(value)
  await settle(2)
}

const headers = (root: ParentNode): string[] => all('.el-table__header th', root).map((th) => text(th))
const rows = (root: ParentNode): string[][] => all('.el-table__body tr.el-table__row', root).map((tr) => all('td', tr).map((td) => text(td)))

function appRow(name: string): HTMLElement {
  const found = all('.el-table__body tr.el-table__row', block('apps')).find((tr) => text(tr.querySelector('td b')) === name)
  if (!found) throw new Error(`应用管理里没有“${name}”这一行`)
  return found
}

/* 弹窗关掉以后它的外层还留在页面上（jsdom 里收起的动画不会走完），所以开没开看组件的状态，再按标题找到它 */
const openTitles = (): string[] =>
  wrapper!
    .findAllComponents(ElDialog)
    .filter((d) => d.props('modelValue'))
    .map((d) => String(d.props('title')))

function dialog(): HTMLElement {
  const title = openTitles().at(-1)
  const found = all('.el-dialog').filter((d) => text(d.querySelector('.el-dialog__title')) === title)
  if (title === undefined || !found.length) throw new Error('没有开着的弹窗')
  return found[found.length - 1]
}

const messages = (): string[] => all('.el-message').map((m) => text(m))
const box = (): HTMLElement => document.body.querySelector<HTMLElement>('.el-message-box')!

async function switchEnv(env: 'PROD' | 'SANDBOX'): Promise<void> {
  wrapper!.findComponent(ElRadioGroup).vm.$emit('update:modelValue', env)
  await settle()
}

/** 按占位文字或者 data-role 找到那个下拉，选一个值 */
async function pick(root: Element, value: unknown): Promise<void> {
  const select = wrapper!.findAllComponents(ElSelect).find((s) => root.contains(s.element) || s.element === root)
  if (!select) throw new Error('没有找到下拉')
  select.vm.$emit('update:modelValue', value)
  await settle()
}

const callsOf = (id: string): (typeof calls)[number][] => calls.filter((c) => c.id === id)

describe('ERP 接口接入：页面的区块', () => {
  it('标题区、环境条：说明照原型；接口地址、接口版本、转交现在没有接口，写“—”、点不了并说明原因', async () => {
    await open()
    expect(text(document.querySelector('.stp-page-head p'))).toBe('管理应用密钥与 IP 白名单，在沙箱环境完成联调，查看接口调用日志。本页面向接口对接员，只涉及接入技术信息，不展示销量、库存等业务数值。')
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['转交给接口对接员', '创建应用'])
    const hand = button('转交给接口对接员')
    expect(hand.disabled).toBe(true)
    expect(hand.title).toBe(WAITING.handover)

    const env = block('env')
    expect(all('.el-radio-button', env).map((b) => text(b))).toEqual(['正式环境', '沙箱环境'])
    expect(text(env.querySelector('.addr'))).toBe('接口地址 —')
    expect(env.querySelector<HTMLElement>('.addr .code')!.title).toBe(WAITING.address)
    expect(button('复制', env).disabled).toBe(true)
    expect(text(env.querySelector('.env-bar > .muted'))).toBe('TLS 1.2 及以上 · REST · JSON · UTF-8 · 当前接口版本 —')
    expect(env.querySelector('.tip-box')!.className).toContain('blue')
    expect(text(env.querySelector('.tip-box'))).toBe('正式环境：上传的数据经规则过滤与质量校验后入库。正式环境与沙箱环境的地址、密钥相互独立；调试请切换到沙箱环境。')
  })

  it('应用管理：列和原型一样；密钥只有掩码；轮换中的带“新旧并行至”；限流按企业、单位是次/分钟', async () => {
    await open()
    const apps = block('apps')
    expect(text(apps.querySelector('.card-title > span'))).toBe('应用管理正式环境 · 一个应用对应一个来源系统，按来源系统区分幂等键')
    expect(headers(apps)).toEqual(['应用 / 来源系统', '应用标识 AppKey', '密钥', '状态', 'IP 白名单', '限流', '最近调用时间', '操作'])
    expect(rows(apps)).toEqual([
      ['总部 ERP 上传SRC-HQ 总部 ERP · 行级模式', 'hy3a8f26c1d07e45', 'sk_live_••••••••7f3a到期 2027-02-22', '启用', '已开启 · 2 个', '1,200 次/分钟', '2026-11-23 23:52:05', '轮换密钥白名单停用'],
      ['无锡分公司上传SRC-WX 无锡分公司进销存 · 日汇总模式', 'hy9d41b7e2a65c08', 'sk_live_••••••••c2e9到期 2027-11-20新旧并行至 2026-11-27', '启用', '未开启', '1,200 次/分钟', '2026-11-23 23:58:30', '轮换密钥白名单停用'],
    ])
    expect(text(apps.querySelector('.tbl-foot'))).toBe('密钥只在创建或轮换时完整展示一次，之后仅以掩码显示；遗失请轮换。轮换后新旧密钥并行 7 天（可配置），期间两个密钥都可用。超限返回 429 并带 Retry-After；限流可联系平台按企业调整')
    /* 轮换中的应用不能再轮换（SM-06），按钮点不了并说明 */
    expect(button('轮换密钥', appRow('总部 ERP 上传')).disabled).toBe(false)
    const rotating = button('轮换密钥', appRow('无锡分公司上传'))
    expect(rotating.disabled).toBe(true)
    expect(rotating.title).toBe('新旧密钥还在并行期内，并行期结束后才能再次轮换')
    /* 打开页面取的是：两个环境的应用和上传粒度、正式环境的日志 */
    expect(callsOf('listDownstreamAccessApps').map((c) => c.query)).toEqual([{ env: 'PROD' }, { env: 'SANDBOX' }])
    expect(callsOf('listDownstreamUploadSettingGrains').map((c) => c.query)).toEqual([{ env: 'PROD' }, { env: 'SANDBOX' }])
    expect(callsOf('listDownstreamAccessCallLogs').map((c) => c.query)).toEqual([{ env: 'PROD', pageSize: 20 }])
  })

  it('切到沙箱环境：提示换成沙箱的说明，应用和日志都换成沙箱的', async () => {
    await open()
    calls.length = 0
    await switchEnv('SANDBOX')
    const env = block('env')
    expect(env.querySelector('.tip-box')!.className).toContain('orange')
    expect(text(env.querySelector('.tip-box'))).toBe('沙箱环境：地址与密钥独立于正式环境，上传的数据不进入正式库、不参与任何聚合，可放心用任意样例数据调试。沙箱密钥不能调用正式地址。')
    const apps = block('apps')
    expect(text(apps.querySelector('.card-title small'))).toBe('沙箱环境 · 一个应用对应一个来源系统，按来源系统区分幂等键')
    expect(rows(apps).map((r) => [r[0], r[1], r[2]])).toEqual([
      ['总部 ERP 联调SRC-HQ 总部 ERP · 行级模式', 'sbx5c07e19ab3d264', 'sk_test_••••••••0b6d到期 2027-09-21'],
      ['无锡分公司联调SRC-WX 无锡分公司进销存 · 行级模式', 'sbx2e86d40f7a91c3', 'sk_test_••••••••a41f到期 2027-09-21'],
    ])
    expect(callsOf('listDownstreamAccessApps').map((c) => c.query)).toEqual([{ env: 'SANDBOX' }])
    expect(callsOf('listDownstreamAccessCallLogs').map((c) => c.query)).toEqual([{ env: 'SANDBOX', pageSize: 20 }])
    const logs = block('logs')
    expect(text(logs.querySelector('.card-title small'))).toBe('沙箱环境 · 保留近 30 天')
    expect(rows(logs)).toHaveLength(5)
  })

  it('联调状态清单：十个联调项、沙箱环境里每个来源系统一列；通过没有现在没有接口，写“—”并说明', async () => {
    await open()
    const list = block('checklist')
    expect(text(list.querySelector('.card-title > span'))).toBe('联调状态清单在沙箱环境逐项验证，全部通过后再切换到正式环境')
    expect(text(list.querySelector('.card-title .right'))).toBe('已通过 — / — 项')
    expect(headers(list)).toEqual(['联调项', '接口', 'SRC-HQ（行级模式）', 'SRC-WX（行级模式）'])
    expect(rows(list)).toHaveLength(10)
    expect(rows(list)[0]).toEqual(['连通性与鉴权', 'GET /ping', '—', '—'])
    expect(rows(list)[7]).toEqual(['上传设置查询', 'GET /settings', '—', '—'])
    expect(text(list.querySelector('[data-role="waiting"]'))).toBe(WAITING.checklist)
    expect(list.querySelector('a')).toBeNull()
  })

  it('接口文档中心、接入约定速查：文档通到接口文档中心；单批行数取本企业生效的配额；接口对接员进不了“去申报”那一页，只写字', async () => {
    const page = await open()
    const docs = block('docs')
    expect(text(docs.querySelector('.card-title'))).toBe('接口文档中心')
    expect(text(docs.querySelector('.small.muted'))).toBe('在线文档、字段字典、错误码、变更日志，以及 Java 与 .NET 的签名示例代码。')
    expect(text(docs.querySelector('.row .small.muted'))).toBe('最近更新 —')

    const ref = block('quick-ref')
    expect(all('dt', ref).map((d) => text(d))).toEqual(['鉴权', '防重放', '幂等', '批量限制', '处理方式', '字段最小化', '报送达标'])
    expect(all('dd', ref).map((d) => text(d))).toEqual([
      '应用标识 + 密钥，HMAC-SHA256 签名',
      '时间戳偏差超过 5 分钟拒绝；随机串有效期内不可重复',
      '批量接口带 X-Idempotency-Key，重复提交返回首次结果',
      '单次不超过 1,000 行且报文不超过 5 MB',
      '接入校验通过后返回 202 和批次号，逐行结果用批次查询接口获取',
      '客户名称、业务员、成本、毛利等禁止字段收到即丢弃，不落盘',
      '应报送日（工作日）截止时点前收到库存快照或销售数据，任一即可。常年不落库、没有库存快照可报的企业可以申报无库存经营，核实生效后不参加评定。去申报 ›',
    ])
    expect(ref.querySelector('a')).toBeNull()

    await click(button('打开接口文档', docs))
    await vi.waitFor(() => expect(page.vm.$router.currentRoute.value.path).toBe('/downstream/api-docs'))
  })

  it('企业管理员能进“带动关系与报送达标”，“去申报”是链接', async () => {
    await open(['DN_ADMIN'])
    expect(block('quick-ref').querySelector('a')!.getAttribute('href')).toBe('/downstream/mill-relations')
  })

  it('在线调试：能选接口和沙箱应用，看得到请求地址和请求头；发送现在没有接口，按钮点不了并说明', async () => {
    await open()
    const debug = block('debug')
    expect(all('.el-form-item__label', debug).map((l) => text(l))).toEqual(['接口', '调用应用'])
    const table = (): string[][] => all('.hdr-table tr', debug).map((tr) => [text(tr.querySelector('th')), text(tr.querySelector('td'))])
    expect(table()).toEqual([
      ['请求地址', 'POST —/sales/batch'],
      ['X-App-Key', 'sbx5c07e19ab3d264'],
      ['X-Timestamp / X-Nonce', '发送时生成'],
      ['X-Signature', '由沙箱密钥自动计算'],
      ['X-Idempotency-Key', '发送时生成'],
    ])
    expect(debug.querySelector<HTMLTextAreaElement>('textarea')!.disabled).toBe(true)
    expect(button('发送请求', debug).disabled).toBe(true)
    expect(button('发送请求', debug).title).toBe(WAITING.debug)
    expect(button('恢复示例报文', debug).disabled).toBe(true)
    expect(text(debug.querySelector('.empty-block'))).toBe('点击“发送请求”查看沙箱返回')
    expect(text(debug.querySelector('[data-role="waiting"]'))).toBe(WAITING.debug)

    /* 换成 GET 的接口：没有请求体和幂等键 */
    const [api, app] = all('.el-select', debug)
    await pick(api, 'ping')
    expect(table().map((r) => r[0])).toEqual(['请求地址', 'X-App-Key', 'X-Timestamp / X-Nonce', 'X-Signature'])
    expect(table()[0][1]).toBe('GET —/ping')
    expect(debug.querySelector('textarea')).toBeNull()
    expect(text(debug.querySelector('.tip-box'))).toBe('该接口为 GET 请求，无请求体。')
    /* 换一个沙箱应用，X-App-Key 跟着换 */
    await pick(app, '7600000000000000022')
    expect(table()[1][1]).toBe('sbx2e86d40f7a91c3')
  })

  it('签名校验工具：在浏览器本地算，不发请求；和 ERP 端的签名一致、不一致各有提示', async () => {
    await open()
    await click(all('.el-tabs__item').find((t) => text(t) === '签名校验工具')!)
    const tool = block('sign')
    expect(all('.el-form-item__label', tool).map((l) => text(l))).toEqual(['请求方法', '请求路径', 'X-Timestamp', 'X-Nonce', '请求体', '密钥', 'ERP 端签名'])
    const [path, ts, nonce, secret, mine] = all<HTMLInputElement>('input.el-input__inner', tool)
    const body = tool.querySelector<HTMLTextAreaElement>('textarea')!
    /* 不预填示例值，只有请求路径有默认值 */
    expect([path.value, ts.value, nonce.value, body.value, secret.value, mine.value]).toEqual(['/openapi/v1/sales/batch', '', '', '', '', ''])
    expect(text(tool.querySelector('.el-form-item .small.muted'))).toBe('只在浏览器本地计算，不会发送到平台。请不要在此粘贴正式环境密钥。')
    expect(tool.querySelector('[data-role="sign-string"]')!.textContent).toBe('POST\n/openapi/v1/sales/batch\n\n\n<请求体的 SHA-256 摘要>')
    expect(text(tool.querySelector('.tip-box'))).toBe('填写左侧各项后点击“计算签名”。把这里的签名串与 ERP 端日志中的签名串逐行比对，可以快速定位 1002 签名错误的原因。')

    const key = 'sk_test_' + 'page0only0key0for0signature0tool'
    await type(ts, '1795501800000')
    await type(nonce, '9f2c41d7a6b84e03')
    await type(body, '{"items":[{"docNo":"XS2611230158","lineNo":1}]}')
    await type(secret, key)
    const before = calls.length
    await click(button('计算签名', tool))
    /* 期望值是用 Node 自带的算法另算的（见 api-access.units.test.ts 里对算法的核对） */
    const { createHash, createHmac } = await import('node:crypto')
    const str = ['POST', '/openapi/v1/sales/batch', '1795501800000', '9f2c41d7a6b84e03', createHash('sha256').update('{"items":[{"docNo":"XS2611230158","lineNo":1}]}').digest('hex')].join('\n')
    const sig = createHmac('sha256', key).update(str).digest('hex')
    expect(tool.querySelector('[data-role="sign-string"]')!.textContent).toBe(str)
    expect(tool.querySelector('[data-role="signature"]')!.textContent).toBe(sig)
    expect(tool.querySelector('[data-role="sign-match"]')).toBeNull()

    await type(mine, sig.toUpperCase())
    await click(button('计算签名', tool))
    expect(tool.querySelector('[data-role="sign-match"]')!.className).toContain('green')
    expect(text(tool.querySelector('[data-role="sign-match"]'))).toBe('一致：ERP 端签名与平台算法结果相同。')

    await type(mine, sig.slice(0, 60) + 'ffff')
    await click(button('计算签名', tool))
    expect(tool.querySelector('[data-role="sign-match"]')!.className).toContain('red')
    expect(text(tool.querySelector('[data-role="sign-match"]'))).toContain('不一致：请逐项核对签名串的拼接顺序')

    /* 全程没有发请求；填进去的密钥不在存储里、不在控制台里 */
    expect(calls.length).toBe(before)
    issuedSecrets.push(key)
  })

  it('接口调用日志：列和原型一样；失败的把错误码写在前面；提示码是标签；批次号现在点不开', async () => {
    await open()
    const logs = block('logs')
    expect(text(logs.querySelector('.card-title > span'))).toBe('接口调用日志正式环境 · 保留近 30 天')
    expect(headers(logs)).toEqual(['调用时间', '来源系统', '接口', '批次号', '条数', '结果', '提示', '耗时'])
    expect(rows(logs)).toHaveLength(13)
    expect(rows(logs)[0]).toEqual(['2026-11-23 23:58:30', 'SRC-WX', 'POST /inventory/snapshot', 'S-WX-20261123-01', '86', 'HTTP 202 · 已受理 · 处理完成', '—', '142 ms'])
    expect(rows(logs)[4]).toEqual(['2026-11-23 23:40:36', 'SRC-HQ', 'POST /sales/batch', 'B-HQ-20261123-003', '75', 'HTTP 202 · 已受理 · 处理完成', 'PRICE_DROPPED', '186 ms'])
    expect(rows(logs)[5]).toEqual(['2026-11-23 23:40:02', 'SRC-HQ', 'GET /rules/effective', '—', '—', 'HTTP 200 · 成功 · 规则版本 v7', '—', '42 ms'])
    expect(rows(logs)[9]).toEqual(['2026-11-23 09:14:22', 'SRC-WX', 'POST /sales/batch', 'B-WX-20261123-001', '38', 'HTTP 409 · 3004 上传粒度与当前设置不符', '—', '21 ms'])
    const dots = all('.el-table__body tr.el-table__row', logs).map((tr) => tr.querySelector('.dot')!.className)
    expect([dots[0], dots[9]]).toEqual(['dot ok', 'dot err'])
    expect(logs.querySelector('.el-table__body a')).toBeNull()
    expect(text(logs.querySelector('.tbl-foot'))).toBe('共 13 条 · 批次的逐行处理结果还没有接口，批次号暂时不能点开日志只记录调用元数据与处理状态，不含吨位等业务数值')
    expect(logs.querySelector<HTMLElement>('.tbl-foot [title]')!.title).toBe(WAITING.batch)
    expect(hasButton('加载更多', logs)).toBe(false)
  })

  it('调用日志的筛选走接口：按来源系统、按成功失败；筛不出来写“当前筛选条件下没有调用记录”；刷新重新取', async () => {
    await open()
    const logs = block('logs')
    const [source, result] = all('.el-select', logs)
    /* 来源系统的选项是这个环境里的应用登记的来源系统 */
    expect(wrapper!.findAllComponents(ElSelect).find((s) => s.element === source || source.contains(s.element))!.findAllComponents({ name: 'ElOption' }).map((o) => o.props('label'))).toEqual(['全部来源系统', 'SRC-HQ', 'SRC-WX'])

    await pick(source, 'SRC-WX')
    expect(callsOf('listDownstreamAccessCallLogs').at(-1)!.query).toEqual({ env: 'PROD', sourceSystem: 'SRC-WX', pageSize: 20 })
    expect(rows(logs).map((r) => r[1])).toEqual(['SRC-WX', 'SRC-WX', 'SRC-WX', 'SRC-WX'])

    await pick(result, 'fail')
    expect(callsOf('listDownstreamAccessCallLogs').at(-1)!.query).toEqual({ env: 'PROD', sourceSystem: 'SRC-WX', success: false, pageSize: 20 })
    expect(rows(logs).map((r) => r[5])).toEqual(['HTTP 409 · 3004 上传粒度与当前设置不符'])

    await pick(result, 'ok')
    expect(callsOf('listDownstreamAccessCallLogs').at(-1)!.query).toEqual({ env: 'PROD', sourceSystem: 'SRC-WX', success: true, pageSize: 20 })
    expect(rows(logs)).toHaveLength(3)

    /* 筛不出来 */
    override = (req) => (req.operationId === 'listDownstreamAccessCallLogs' ? { items: [] } : undefined)
    await pick(result, 'fail')
    expect(rows(logs)).toHaveLength(0)
    expect(text(logs.querySelector('[data-role="logs-empty"]'))).toBe('当前筛选条件下没有调用记录')
    expect(text(logs.querySelector('.tbl-foot span'))).toContain('共 0 条')

    override = null
    const n = callsOf('listDownstreamAccessCallLogs').length
    await click(button('刷新', logs))
    expect(callsOf('listDownstreamAccessCallLogs')).toHaveLength(n + 1)
    expect(rows(logs)).toHaveLength(1)

    /* 换环境：来源系统回到全部（两个环境的来源系统不一定一样），结果的筛选留着；只取一次 */
    calls.length = 0
    await switchEnv('SANDBOX')
    expect(callsOf('listDownstreamAccessCallLogs').map((c) => c.query)).toEqual([{ env: 'SANDBOX', success: false, pageSize: 20 }])
    expect(rows(logs).map((r) => r[5])).toEqual(['HTTP 400 · 2002 必填缺失：millName'])
  })

  it('调用日志一页一页取：还有下一页时给“加载更多”，带上游标接着取，取完按钮消失', async () => {
    const entry = (i: number): AccessCallLog => ({ callId: String(9000 - i), calledAt: `2026-11-23T10:${String(59 - i).padStart(2, '0')}:00+08:00`, sourceSystem: 'SRC-HQ', api: 'GET /ping', httpStatus: 200, resultCode: 0, resultMessage: '成功', success: true, hintCodes: [], durationMs: 10 + i, requestId: `req-${i}` })
    override = (req) => {
      if (req.operationId !== 'listDownstreamAccessCallLogs') return undefined
      const from = Number((req.query as { cursor?: string }).cursor ?? 0)
      return from === 0 ? { items: Array.from({ length: 20 }, (_, i) => entry(i)), nextCursor: '20' } : { items: Array.from({ length: 3 }, (_, i) => entry(20 + i)) }
    }
    await open()
    const logs = block('logs')
    expect(rows(logs)).toHaveLength(20)
    expect(text(logs.querySelector('.tbl-foot span'))).toContain('已显示 20 条，还有更早的')
    await click(button('加载更多', logs))
    expect(callsOf('listDownstreamAccessCallLogs').at(-1)!.query).toEqual({ env: 'PROD', cursor: '20', pageSize: 20 })
    expect(rows(logs)).toHaveLength(23)
    expect(rows(logs)[22][0]).toBe('2026-11-23 10:37:00')
    expect(text(logs.querySelector('.tbl-foot span'))).toContain('共 23 条')
    expect(hasButton('加载更多', logs)).toBe(false)
  })
})

describe('ERP 接口接入：创建应用、轮换密钥、一次性展示密钥', () => {
  it('创建：名称填了才能点；登记新的来源系统要填编码和名称，编码不合规范不发请求；成功后只展示一次密钥，勾了“已保存”才能关', async () => {
    await open()
    await click(button('创建应用', document.querySelector('.stp-page-head')!))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('创建应用')
    expect(all('.el-form-item__label', dlg).map((l) => text(l))).toEqual(['所属环境', '应用名称', '来源系统', '密钥有效期'])
    expect(text(dlg.querySelector('.el-tag'))).toBe('正式环境')
    expect(all('.el-radio', dlg).map((r) => text(r))).toEqual(['1 年', '2 年'])
    expect(text(dlg.querySelector('.tip-box'))).toBe('创建后密钥只完整展示一次，请在弹出的窗口中立即复制并保存到 ERP 配置中。')
    expect(text(all('.el-form-item', dlg)[2].querySelector('.small.muted'))).toBe('新来源系统的上传粒度在“上传设置”中选择，默认行级模式。')
    /* 两个环境的来源系统一样，这里只能登记新的 */
    expect(wrapper!.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!.props('modelValue')).toBe('__new__')
    const submit = button('创建并生成密钥', dlg)
    expect(submit.disabled).toBe(true)

    const name = dlg.querySelector<HTMLInputElement>('input[placeholder="例如：上海分公司 ERP 上传"]')!
    expect(name.maxLength).toBe(20)
    const [code, sourceName] = all<HTMLInputElement>('[data-role="new-source"] input', dlg)
    await type(name, '上海分公司上传')
    expect(submit.disabled).toBe(true)
    await type(code, 'src-sh')
    await type(sourceName, '上海分公司 ERP')
    expect(submit.disabled).toBe(false)
    await click(submit)
    expect(messages()).toEqual(['来源系统编码须以大写字母开头，由大写字母、数字、短横线组成，最长 32 位，例如 SRC-SH'])
    expect(callsOf('createDownstreamAccessApp')).toHaveLength(0)

    await type(code, 'SRC-SH')
    await click(all('.el-radio__original', dlg)[1])
    calls.length = 0
    await click(submit)
    expect(callsOf('createDownstreamAccessApp').map((c) => c.body)).toEqual([{ env: 'PROD', name: '上海分公司上传', sourceSystem: 'SRC-SH', sourceSystemName: '上海分公司 ERP', validityYears: 2 }])
    expect(openTitles()).toEqual(['应用已创建 · 请保存密钥'])
    /* 创建以后重新取这个环境的应用，新应用排在表里 */
    expect(callsOf('listDownstreamAccessApps').map((c) => c.query)).toEqual([{ env: 'PROD' }])
    expect(rows(block('apps')).map((r) => r[0])).toEqual(['总部 ERP 上传SRC-HQ 总部 ERP · 行级模式', '无锡分公司上传SRC-WX 无锡分公司进销存 · 日汇总模式', '上海分公司上传SRC-SH 上海分公司 ERP · —'])

    const secretDlg = dialog()
    expect(issuedSecrets).toHaveLength(1)
    expect(text(secretDlg.querySelector('.el-alert__title'))).toBe('请立即复制并妥善保存。关闭本窗口后，完整密钥不会再次展示。')
    expect(all('dt', secretDlg).map((d) => text(d))).toEqual(['应用', '应用标识 AppKey'])
    expect(text(all('dd', secretDlg)[0])).toBe('上海分公司上传（SRC-SH）')
    expect(text(secretDlg.querySelector('[data-role="secret-full"]'))).toBe(issuedSecrets[0])
    expect(issuedSecrets[0]).toMatch(/^sk_live_[0-9a-f]{32}$/)
    expect(secretDlg.querySelector('.tip-box')).toBeNull()
    expect(secretDlg.querySelector('.el-dialog__headerbtn')).toBeNull()
    const done = button('完成', secretDlg)
    expect(done.disabled).toBe(true)
    await click(secretDlg.querySelector('.el-checkbox__original')!)
    expect(done.disabled).toBe(false)
    await click(done)
    expect(openTitles()).toEqual([])
    /* 关窗以后页面上任何地方都没有完整的密钥，表里只有掩码 */
    expect(document.body.innerHTML.includes(issuedSecrets[0])).toBe(false)
    expect(rows(block('apps'))[2][2]).toBe(`sk_live_••••••••${issuedSecrets[0].slice(-4)}到期 2028-11-24`)
  })

  it('密钥窗口的“复制”：写进剪贴板并提示；剪贴板用不了时提示手动复制', async () => {
    const written: string[] = []
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: async (t: string) => void written.push(t) } })
    try {
      await open()
      await click(button('轮换密钥', appRow('总部 ERP 上传')))
      await click(button('确认轮换', dialog()))
      await click(button('复制', dialog()))
      expect(written).toEqual([issuedSecrets[0]])
      expect(messages()).toEqual(['已复制到剪贴板'])
      ElMessage.closeAll()
      await settle()

      Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: async () => Promise.reject(new Error('denied')) } })
      await click(button('复制', dialog()))
      expect(messages().at(-1)).toBe('没有复制成功，请手动选中密钥复制')
    } finally {
      Reflect.deleteProperty(navigator, 'clipboard')
    }
  })

  it('另一个环境里已经登记的来源系统可以直接选；这个环境里已经有应用的来源系统后端不收，提示后弹窗留着', async () => {
    /* 正式环境里已经登记了 SRC-SH，到沙箱环境创建：下拉里有它，默认选中 */
    const made = await callMock(mocks, 'createDownstreamAccessApp', { body: { env: 'PROD', name: '上海分公司上传', sourceSystem: 'SRC-SH', sourceSystemName: '上海分公司 ERP', validityYears: 1 } })
    expect(made.status).toBe(200)
    await open()
    await switchEnv('SANDBOX')
    await click(button('创建应用', block('apps')))
    let dlg = dialog()
    expect(text(dlg.querySelector('.el-tag'))).toBe('沙箱环境')
    const select = wrapper!.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!
    expect(select.findAllComponents({ name: 'ElOption' }).map((o) => o.props('label'))).toEqual(['SRC-SH 上海分公司 ERP（—）', '登记新的来源系统'])
    expect(select.props('modelValue')).toBe('SRC-SH')
    expect(dlg.querySelector('[data-role="new-source"]')).toBeNull()
    await type(dlg.querySelector<HTMLInputElement>('input[placeholder="例如：上海分公司 ERP 上传"]')!, ' 上海分公司联调 ')
    calls.length = 0
    await click(button('创建并生成密钥', dlg))
    expect(callsOf('createDownstreamAccessApp').map((c) => c.body)).toEqual([{ env: 'SANDBOX', name: '上海分公司联调', sourceSystem: 'SRC-SH', sourceSystemName: '上海分公司 ERP', validityYears: 1 }])
    expect(issuedSecrets[0]).toMatch(/^sk_test_/)
    await click(dialog().querySelector('.el-checkbox__original')!)
    await click(button('完成', dialog()))

    /* 再建一个编码重复的 */
    await click(button('创建应用', block('apps')))
    dlg = dialog()
    await type(dlg.querySelector<HTMLInputElement>('input[placeholder="例如：上海分公司 ERP 上传"]')!, '总部再建一个')
    const [code, sourceName] = all<HTMLInputElement>('[data-role="new-source"] input', dlg)
    await type(code, 'SRC-HQ')
    await type(sourceName, '总部 ERP')
    await click(button('创建并生成密钥', dlg))
    expect(errors.map((e) => [e.code, e.message])).toEqual([[3846, '这个来源系统在这个环境里已经有应用了']])
    expect(openTitles()).toEqual(['创建应用'])
  })

  it('轮换：并行期默认 7 天、能选 1、3、7、14；成功后展示新密钥和旧密钥有效到哪天，表里带“新旧并行至”，不能再轮换', async () => {
    await open()
    await click(button('轮换密钥', appRow('总部 ERP 上传')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('轮换密钥')
    expect(all('.el-descriptions__label', dlg).map((l) => text(l))).toEqual(['应用', '当前密钥', '新旧并行期'])
    expect(all('.el-descriptions__content', dlg).slice(0, 2).map((l) => text(l))).toEqual(['总部 ERP 上传（SRC-HQ）', 'sk_live_••••••••••••7f3a'])
    expect(text(dlg.querySelector('.el-descriptions__content .small.muted'))).toBe('默认 7 天')
    const select = wrapper!.findAllComponents(ElSelect).find((s) => dlg.contains(s.element))!
    expect(select.props('modelValue')).toBe(7)
    expect(select.findAllComponents({ name: 'ElOption' }).map((o) => o.props('label'))).toEqual(['1 天', '3 天', '7 天', '14 天'])
    expect(text(dlg.querySelector('.tip-box'))).toBe('轮换后立即生成新密钥。新旧密钥并行 7 天：并行期内两个密钥都能通过鉴权，便于 ERP 端从容切换；并行期结束后旧密钥自动失效。轮换操作写入审计日志并通知企业管理员。')

    await pick(dlg, 3)
    expect(text(dlg.querySelector('.tip-box b'))).toBe('新旧密钥并行 3 天')
    calls.length = 0
    await click(button('确认轮换', dlg))
    expect(callsOf('rotateDownstreamAccessSecret').map((c) => [c.path, c.body])).toEqual([[{ appId: '7600000000000000011' }, { parallelDays: 3 }]])
    expect(openTitles()).toEqual(['密钥已轮换 · 请保存新密钥'])
    const secretDlg = dialog()
    expect(text(secretDlg.querySelector('[data-role="secret-full"]'))).toBe(issuedSecrets[0])
    expect(text(secretDlg.querySelector('.tip-box'))).toBe('旧密钥继续有效至 2026-11-27 24:00（新旧并行 3 天），之后自动失效。')
    /* 表里的那一行已经换成后端返回的样子，不用重新取列表 */
    expect(callsOf('listDownstreamAccessApps')).toHaveLength(0)
    expect(rows(block('apps'))[0][2]).toBe(`sk_live_••••••••${issuedSecrets[0].slice(-4)}到期 2027-11-24新旧并行至 2026-11-27`)
    expect(button('轮换密钥', appRow('总部 ERP 上传')).disabled).toBe(true)

    await click(secretDlg.querySelector('.el-checkbox__original')!)
    await click(button('完成', secretDlg))
    expect(document.body.innerHTML.includes(issuedSecrets[0])).toBe(false)
  })

  it('轮换被后端拒绝（状态已经被别人改了）：提示，弹窗留着，没有密钥窗口', async () => {
    await open()
    await click(button('轮换密钥', appRow('总部 ERP 上传')))
    /* 另一个人先一步轮换了 */
    await callMock(mocks, 'rotateDownstreamAccessSecret', { params: { appId: '7600000000000000011' }, body: {} })
    await click(button('确认轮换', dialog()))
    expect(errors.map((e) => e.code)).toEqual([3841])
    expect(openTitles()).toEqual(['轮换密钥'])
    expect(issuedSecrets).toHaveLength(0)
  })
})

describe('ERP 接口接入：IP 白名单、停用和启用', () => {
  it('白名单：带出现有的条目；写错的不收；开启却没有条目不能保存；保存以后表里跟着变', async () => {
    await open()
    await click(button('白名单', appRow('总部 ERP 上传')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.el-dialog__title'))).toBe('IP 白名单')
    expect(text(dlg.querySelector('.row.between'))).toBe('应用：总部 ERP 上传（SRC-HQ）启用白名单')
    expect(text(dlg.querySelector('.small.muted'))).toBe('只有下列 IP 发出的请求才能通过鉴权，其他来源返回 1005。支持单个 IP 或 CIDR 网段，最多 20 条。')
    const tags = (): string[] => all('.ip-list .el-tag', dlg).map((t) => text(t))
    expect(tags()).toEqual(['58.210.36.18', '58.210.36.19'])
    const input = dlg.querySelector<HTMLInputElement>('input[placeholder="例如 58.210.36.20 或 58.210.36.0/28"]')!

    await type(input, '58.210.36')
    await click(button('添加', dlg))
    expect(messages()).toEqual(['请输入正确的 IP 地址或 CIDR 网段'])
    expect(tags()).toHaveLength(2)

    await type(input, ' 10.8.0.0/16 ')
    await click(button('添加', dlg))
    /* 重复的不再加一遍 */
    await type(input, '58.210.36.18')
    await click(button('添加', dlg))
    expect(tags()).toEqual(['58.210.36.18', '58.210.36.19', '10.8.0.0/16'])
    expect(input.value).toBe('')

    await click(all('.ip-list .el-tag__close', dlg)[1])
    expect(tags()).toEqual(['58.210.36.18', '10.8.0.0/16'])

    calls.length = 0
    await click(button('保存', dlg))
    expect(callsOf('updateDownstreamAccessWhitelist').map((c) => [c.path, c.body])).toEqual([[{ appId: '7600000000000000011' }, { enabled: true, entries: ['58.210.36.18', '10.8.0.0/16'] }]])
    expect(openTitles()).toEqual([])
    expect(messages().at(-1)).toBe('IP 白名单已保存，立即生效')
    expect(rows(block('apps'))[0][4]).toBe('已开启 · 2 个')
  })

  it('白名单没开的应用：说明不限制来源；打开开关而一条都没有时保存点不了；关掉可以保存', async () => {
    await open()
    await click(button('白名单', appRow('无锡分公司上传')))
    const dlg = dialog()
    expect(text(dlg.querySelector('.small.muted'))).toBe('未启用时不限制来源 IP，只校验密钥与签名。建议正式环境开启。')
    expect(text(dlg.querySelector('.ip-list'))).toBe('暂无 IP')
    expect(button('添加', dlg).disabled).toBe(true)
    expect(button('保存', dlg).disabled).toBe(false)
    await click(dlg.querySelector('.el-switch__input')!)
    expect(button('保存', dlg).disabled).toBe(true)
    expect(button('添加', dlg).disabled).toBe(false)
    await type(dlg.querySelector<HTMLInputElement>('input[placeholder="例如 58.210.36.20 或 58.210.36.0/28"]')!, '2001:db8::/32')
    await click(button('添加', dlg))
    await click(button('保存', dlg))
    expect(callsOf('updateDownstreamAccessWhitelist').at(-1)!.body).toEqual({ enabled: true, entries: ['2001:db8::/32'] })
    expect(rows(block('apps'))[1][4]).toBe('已开启 · 1 个')
  })

  it('写错的网段添加时就拦下；保存时后端出错：提示，弹窗留着', async () => {
    await open()
    await click(button('白名单', appRow('总部 ERP 上传')))
    const dlg = dialog()
    /* 前端只拦明显写错的；mock 和后端一样会拒掉它认不出的写法 */
    await type(dlg.querySelector<HTMLInputElement>('input[placeholder="例如 58.210.36.20 或 58.210.36.0/28"]')!, '300.1.1.1/8')
    await click(button('添加', dlg))
    expect(messages()).toEqual(['请输入正确的 IP 地址或 CIDR 网段'])
    fault = { code: 5001, operationId: 'updateDownstreamAccessWhitelist' }
    await click(button('保存', dlg))
    expect(errors.map((e) => e.code)).toEqual([5001])
    expect(openTitles()).toEqual(['IP 白名单'])
  })

  it('停用：先确认，说明后果；取消不发请求；确认以后状态变成已停用，按钮变成启用，不能轮换', async () => {
    await open()
    await click(button('停用', appRow('总部 ERP 上传')))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('停用应用“总部 ERP 上传”')
    expect(text(box().querySelector('.el-message-box__message'))).toBe('停用后，该应用的密钥立即失效，来源系统 SRC-HQ 的上传请求将被拒绝（1001 密钥无效）。已上传的数据不受影响，可随时重新启用。')
    expect(all('.el-message-box__btns button').map((b) => text(b))).toEqual(['取消', '确认停用'])
    await click(button('取消', box()))
    expect(callsOf('disableDownstreamAccessApp')).toHaveLength(0)

    await click(button('停用', appRow('总部 ERP 上传')))
    await click(button('确认停用', box()))
    expect(callsOf('disableDownstreamAccessApp').map((c) => c.path)).toEqual([{ appId: '7600000000000000011' }])
    expect(messages().at(-1)).toBe('应用已停用')
    const row = appRow('总部 ERP 上传')
    expect(rows(block('apps'))[0][3]).toBe('已停用')
    expect(row.querySelector('.el-tag')!.className).toContain('el-tag--info')
    expect(all('button', row).map((b) => text(b))).toEqual(['轮换密钥', '白名单', '启用'])
    expect(button('轮换密钥', row).disabled).toBe(true)
    expect(button('轮换密钥', row).title).toBe('应用已停用，重新启用后才能轮换密钥')

    /* 重新启用 */
    await click(button('启用', row))
    expect(text(box().querySelector('.el-message-box__title'))).toBe('启用应用“总部 ERP 上传”')
    expect(text(box().querySelector('.el-message-box__message'))).toBe('重新启用后，该应用可继续使用原密钥上传。')
    await click(button('确认启用', box()))
    expect(callsOf('enableDownstreamAccessApp').map((c) => c.path)).toEqual([{ appId: '7600000000000000011' }])
    expect(messages().at(-1)).toBe('应用已启用')
    expect(rows(block('apps'))[0][3]).toBe('启用')
  })

  it('平台停用的应用：企业自己启用不了，按钮点不了并说明', async () => {
    const stopped = (await callMock(mocks, 'listDownstreamAccessApps', { params: { env: 'PROD' } })).body as { data: AccessAppList }
    const first: AccessApp = { ...stopped.data.items[0], status: 'DISABLED', disabledBy: 'OPERATOR' }
    override = (req) => (req.operationId === 'listDownstreamAccessApps' && (req.query as { env: string }).env === 'PROD' ? { ...stopped.data, items: [first, stopped.data.items[1]] } : undefined)
    await open()
    const enable = button('启用', appRow('总部 ERP 上传'))
    expect(enable.disabled).toBe(true)
    expect(enable.title).toBe('应用是平台停用的，须由平台重新启用')
  })

  it('停用被后端拒绝：提示，并重新取一遍列表', async () => {
    await open()
    await click(button('停用', appRow('总部 ERP 上传')))
    await callMock(mocks, 'disableDownstreamAccessApp', { params: { appId: '7600000000000000011' } })
    calls.length = 0
    await click(button('确认停用', box()))
    expect(errors.map((e) => e.code)).toEqual([3841])
    expect(callsOf('listDownstreamAccessApps').map((c) => c.query)).toEqual([{ env: 'PROD' }])
    expect(rows(block('apps'))[0][3]).toBe('已停用')
  })
})

describe('ERP 接口接入：只读角色、空数据、加载中、出错', () => {
  it('数据管理员只能看：没有创建应用的按钮，操作一栏写“—”', async () => {
    await open(['DN_DATA'])
    expect(all('.stp-page-head .actions button').map((b) => text(b))).toEqual(['转交给接口对接员'])
    expect(hasButton('创建应用')).toBe(false)
    expect(rows(block('apps')).map((r) => r[7])).toEqual(['—', '—'])
    expect(rows(block('logs'))).toHaveLength(13)
  })

  it('企业管理员和接口对接员一样能操作', async () => {
    await open(['DN_ADMIN'])
    expect(hasButton('创建应用', document.querySelector('.stp-page-head')!)).toBe(true)
    expect(rows(block('apps'))[0][7]).toBe('轮换密钥白名单停用')
  })

  it('一个应用都没有：说明原因和下一步；联调清单没有来源系统的列；调用日志是空的', async () => {
    const empty = (env: string): AccessAppList => ({ env: env as 'PROD', secretPrefix: env === 'PROD' ? 'sk_live_' : 'sk_test_', quota: { ratePerMinute: 600, batchMaxRows: 500 }, defaultParallelDays: 5, minParallelDays: 1, maxParallelDays: 14, maxApps: 20, maxWhitelistEntries: 20, logRetentionDays: 30, items: [] })
    override = (req) => {
      if (req.operationId === 'listDownstreamAccessApps') return empty((req.query as { env: string }).env)
      if (req.operationId === 'listDownstreamUploadSettingGrains') return { env: (req.query as { env: string }).env, earliestEffectiveDate: '2026-11-25', maxSwitchesPerMonth: 1, items: [] }
      if (req.operationId === 'listDownstreamAccessCallLogs') return { items: [] }
      return undefined
    }
    await open()
    const apps = block('apps')
    expect(text(apps.querySelector('[data-role="apps-empty"]'))).toBe('正式环境里还没有应用。点“创建应用”为一个来源系统建立应用并生成密钥。')
    /* 表尾和速查里的数跟着接口走，不写死 */
    expect(text(apps.querySelector('.tbl-foot'))).toContain('轮换后新旧密钥并行 5 天（可配置）')
    expect(text(all('dd', block('quick-ref'))[3])).toBe('单次不超过 500 行且报文不超过 5 MB')
    expect(headers(block('checklist'))).toEqual(['联调项', '接口'])
    expect(text(block('checklist').querySelector('[data-role="checklist-no-apps"]'))).toBe('沙箱环境里还没有应用。先切到沙箱环境创建应用，再用 ERP 逐项联调。')
    expect(all('.hdr-table tr', block('debug')).map((tr) => text(tr.querySelector('td')))[1]).toBe('—')
    expect(text(block('logs').querySelector('[data-role="logs-empty"]'))).toBe('当前筛选条件下没有调用记录')
    expect(errors).toEqual([])
  })

  it('加载中：应用表和日志表各有加载的遮罩，取到以后消失', async () => {
    delay = 150
    const app = await makeApp(sessionOf('downstream', { roles: ['DN_INTEGRATOR'] }), '/downstream/api-access')
    const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(ApiAccess)) })
    wrapper = mount(Host, { attachTo: document.body, global: { plugins: [app.pinia, app.router], stubs: { transition: false, 'transition-group': false } } })
    await settle(2)
    expect(block('apps').querySelector('.el-loading-mask')).not.toBeNull()
    expect(block('logs').querySelector('.el-loading-mask')).not.toBeNull()
    expect(block('apps').querySelector('[data-role="apps-empty"]')).toBeNull()
    expect(block('logs').querySelector('[data-role="logs-empty"]')).toBeNull()
    await sleep(400)
    await settle()
    expect(block('apps').querySelector('.el-loading-mask')).toBeNull()
    expect(block('logs').querySelector('.el-loading-mask')).toBeNull()
    expect(rows(block('apps'))).toHaveLength(2)
  })

  it('出错：应用列表、调用日志各自说明没有取到，可以重新加载；别的块照常', async () => {
    fault = { code: 5002 }
    await open()
    const apps = block('apps')
    const logs = block('logs')
    expect(text(apps.querySelector('[data-role="apps-failed"]'))).toBe('应用列表没有取到。重新加载')
    expect(text(logs.querySelector('[data-role="logs-failed"]'))).toBe('调用日志没有取到。重新加载')
    expect(logs.querySelector('[data-role="logs-empty"]')).toBeNull()
    /* 正在看的环境的应用、日志各提示一次；沙箱环境的应用和两个环境的上传粒度是顺带取的，不提示 */
    expect(errors.map((e) => e.code)).toEqual([5002, 5002])
    expect(text(apps.querySelector('.tbl-foot'))).toContain('轮换后新旧密钥并行 — 天（可配置）')
    expect(text(logs.querySelector('.card-title small'))).toBe('正式环境 · 保留近 — 天')
    expect(text(all('dd', block('quick-ref'))[3])).toBe('单次不超过 — 行且报文不超过 5 MB')
    expect(headers(block('checklist'))).toEqual(['联调项', '接口'])

    fault = null
    await click(button('重新加载', apps))
    expect(rows(apps)).toHaveLength(2)
    await click(button('重新加载', logs))
    expect(rows(logs)).toHaveLength(13)
  })

  it('上传粒度取不到：应用名下面写“—”，不打扰人', async () => {
    fault = { code: 5001, operationId: 'listDownstreamUploadSettingGrains' }
    await open()
    expect(rows(block('apps')).map((r) => r[0])).toEqual(['总部 ERP 上传SRC-HQ 总部 ERP · —', '无锡分公司上传SRC-WX 无锡分公司进销存 · —'])
    expect(headers(block('checklist')).slice(2)).toEqual(['SRC-HQ（—）', 'SRC-WX（—）'])
    expect(errors).toEqual([])
  })

  it('整页不取、不显示业务数值：只调了应用、上传粒度、调用日志三类接口', async () => {
    await open()
    expect([...new Set(calls.map((c) => c.id))].sort()).toEqual(['listDownstreamAccessApps', 'listDownstreamAccessCallLogs', 'listDownstreamUploadSettingGrains'])
  })
})
