/* mock 的开关和设置：整体开、整体关、只对某几个页面开；设置存在哪、以谁为准。 */
import { describe, expect, it, vi } from 'vitest'
import { routes } from '@/router/routes'
import { MOCK_SETTINGS_KEY, createMockSettings } from '@/mock/settings'
import { MOCK_OFF, formatMockSwitch, mockApplies, parseMockSwitch, unknownPages } from '@/mock/switch'
import { createMockRegistry } from '@/mock/registry'
import { createMockTransport } from '@/mock/transport'
import { prototypeGlobals } from '@/mock/prototype'
import { readMockSession } from '@/mock/session-state'
import { OPERATIONS } from '../fixtures/api/operations'

describe('开关的写法', () => {
  it.each([undefined, null, '', ' ', 'off', 'OFF', 'false', '0', 'no'])('%j 是关', (raw) => {
    expect(parseMockSwitch(raw)).toEqual(MOCK_OFF)
  })

  it.each(['all', 'ALL', 'on', 'true', '1', ' all '])('%j 是全部开，包括会话接口', (raw) => {
    expect(parseMockSwitch(raw)).toEqual({ mode: 'all', pages: [], session: true })
  })

  it('逗号分隔的清单：页面的路由名，加 session 表示会话接口', () => {
    expect(parseMockSwitch('upstream-dashboard')).toEqual({ mode: 'pages', pages: ['upstream-dashboard'], session: false })
    expect(parseMockSwitch(' upstream-dashboard , downstream-home,upstream-dashboard ,, session ')).toEqual({ mode: 'pages', pages: ['upstream-dashboard', 'downstream-home'], session: true })
    expect(parseMockSwitch('session')).toEqual({ mode: 'pages', pages: [], session: true })
  })

  it('写回去再读，意思不变', () => {
    for (const raw of ['off', 'all', 'upstream-dashboard,downstream-home', 'upstream-dashboard,session', 'session']) {
      expect(formatMockSwitch(parseMockSwitch(raw))).toBe(raw)
    }
    expect(formatMockSwitch({ mode: 'pages', pages: [], session: false })).toBe('off')
  })
})

describe('一个请求走不走 mock', () => {
  const page = ['page']
  const session = ['session']

  it('关：都不走', () => {
    expect(mockApplies(parseMockSwitch('off'), 'upstream-dashboard', page)).toBe(false)
    expect(mockApplies(parseMockSwitch('off'), undefined, session)).toBe(false)
  })

  it('全部开：都走', () => {
    expect(mockApplies(parseMockSwitch('all'), 'upstream-dashboard', page)).toBe(true)
    expect(mockApplies(parseMockSwitch('all'), undefined, session)).toBe(true)
    expect(mockApplies(parseMockSwitch('all'), undefined, [])).toBe(true)
  })

  it('只对某几个页面开：看发请求时在哪个页面', () => {
    const sw = parseMockSwitch('upstream-dashboard,downstream-home')
    expect(mockApplies(sw, 'upstream-dashboard', page)).toBe(true)
    expect(mockApplies(sw, 'downstream-home', [])).toBe(true)
    expect(mockApplies(sw, 'upstream-query', page)).toBe(false)
    expect(mockApplies(sw, undefined, page)).toBe(false)
  })

  it('会话接口不属于哪个页面，只看清单里有没有 session', () => {
    expect(mockApplies(parseMockSwitch('upstream-dashboard'), 'upstream-dashboard', session)).toBe(false)
    expect(mockApplies(parseMockSwitch('upstream-dashboard,session'), 'upstream-query', session)).toBe(true)
    expect(mockApplies(parseMockSwitch('session'), 'upstream-dashboard', page)).toBe(false)
  })

  it('清单里写错的页面名找得出来；页面名就是路由名', () => {
    const names = routes.map((r) => r.name).filter((n): n is string => typeof n === 'string')
    expect(names).toEqual(expect.arrayContaining(['upstream-dashboard', 'downstream-home', 'admin-workbench']))
    expect(unknownPages(parseMockSwitch('upstream-dashboard,upstream-dashbord,session'), names)).toEqual(['upstream-dashbord'])
  })
})

describe('设置', () => {
  it('默认：开关用环境变量 VITE_MOCK，没有就是关；不出错，不延迟', () => {
    expect(createMockSettings().get()).toEqual({ switch: null, fault: null, delay: 0 })
    expect(createMockSettings().effectiveSwitch()).toEqual(MOCK_OFF)
    expect(createMockSettings(window.localStorage, 'all').effectiveSwitch().mode).toBe('all')
    vi.stubEnv('VITE_MOCK', 'upstream-dashboard,session')
    expect(createMockSettings().effectiveSwitch()).toEqual({ mode: 'pages', pages: ['upstream-dashboard'], session: true })
  })

  it('面板里改过以后以面板为准，存在浏览器的 localStorage 里', () => {
    const s = createMockSettings(window.localStorage, 'all')
    s.update({ switch: 'off' })
    expect(s.effectiveSwitch()).toEqual(MOCK_OFF)
    expect(JSON.parse(window.localStorage.getItem(MOCK_SETTINGS_KEY)!)).toEqual({ switch: 'off', fault: null, delay: 0 })
    /* 另建一个，读到的是存下来的 */
    expect(createMockSettings(window.localStorage, 'all').effectiveSwitch()).toEqual(MOCK_OFF)
    expect(s.reset()).toEqual({ switch: null, fault: null, delay: 0 })
    expect(window.localStorage.getItem(MOCK_SETTINGS_KEY)).toBeNull()
    expect(s.effectiveSwitch().mode).toBe('all')
  })

  it('出错模拟和延迟：只认清单里的出错编码，延迟不超过 10 秒', () => {
    const s = createMockSettings()
    expect(s.update({ fault: { code: 1102, operationId: 'getSession' }, delay: 300.4 })).toEqual({ switch: null, fault: { code: 1102, operationId: 'getSession' }, delay: 300 })
    expect(s.update({ fault: { code: 5001 } }).fault).toEqual({ code: 5001 })
    expect(s.update({ fault: { code: 4040 as never }, delay: 99999 })).toEqual({ switch: null, fault: null, delay: 10000 })
    expect(s.update({ delay: -5 }).delay).toBe(0)
  })

  it('存下来的内容被改坏了也不出错', () => {
    window.localStorage.setItem(MOCK_SETTINGS_KEY, '{不是 JSON')
    expect(createMockSettings().get()).toEqual({ switch: null, fault: null, delay: 0 })
    window.localStorage.setItem(MOCK_SETTINGS_KEY, JSON.stringify({ switch: 1, fault: 'x', delay: 'slow' }))
    expect(createMockSettings().get()).toEqual({ switch: null, fault: null, delay: 0 })
  })
})

describe('mock 只在开发模式下可用', () => {
  it('不是开发模式时，mock 的各个入口直接报错', () => {
    vi.stubEnv('DEV', false)
    const text = 'mock 只能在开发模式下使用'
    expect(() => createMockRegistry(OPERATIONS)).toThrow(text)
    expect(() => createMockSettings()).toThrow(text)
    expect(() => prototypeGlobals()).toThrow(text)
    expect(() => readMockSession()).toThrow(text)
    expect(() => createMockTransport({ registry: {} as never, applies: () => true })).toThrow(text)
  })
})
