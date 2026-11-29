/* mock 的设置：开关、出错模拟、延迟。
 * 开关的默认值来自环境变量 VITE_MOCK；开发设置面板里改过以后存在浏览器的 localStorage 里，以面板为准。
 * 出错模拟和延迟只在面板里设。 */
import { assertDev } from './dev-only'
import { parseMockSwitch, type MockSwitch } from './switch'

export const MOCK_SETTINGS_KEY = 'stp-mock'

/** 可以模拟的出错。编码和后端的通用错误码一致 */
export const FAULTS = [
  { code: 1101, label: '1101 登录已失效' },
  { code: 1102, label: '1102 没有权限' },
  { code: 1301, label: '1301 请求来源不是本站' },
  { code: 5001, label: '5001 系统内部错误' },
  { code: 5002, label: '5002 服务暂不可用' },
] as const

export type FaultCode = (typeof FAULTS)[number]['code']

export const FAULT_MESSAGES: Record<FaultCode, string> = {
  1101: '未登录或登录已失效（mock 模拟）',
  1102: '没有权限执行这个操作（mock 模拟）',
  1301: '请求来源不是本站，已拒绝（mock 模拟）',
  5001: '系统内部错误（mock 模拟）',
  5002: '服务暂不可用（mock 模拟）',
}

export interface MockFault {
  code: FaultCode
  /** 只让这个操作出错。不写是全部页面接口都出错（会话接口不受影响，否则页面都进不去，看不到效果） */
  operationId?: string
}

export interface MockSettings {
  /** 开关的写法，和 VITE_MOCK 一样。null 表示面板里没有改过，用 VITE_MOCK */
  switch: string | null
  fault: MockFault | null
  /** 每个 mock 响应延迟多少毫秒，用来看加载中的样子 */
  delay: number
}

export const MOCK_SETTINGS_DEFAULT: MockSettings = { switch: null, fault: null, delay: 0 }

type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

function sanitize(raw: unknown): MockSettings {
  const s = (raw && typeof raw === 'object' ? raw : {}) as Partial<MockSettings>
  const code = s.fault?.code
  const fault = FAULTS.some((f) => f.code === code)
    ? { code: code as FaultCode, ...(typeof s.fault?.operationId === 'string' && s.fault.operationId ? { operationId: s.fault.operationId } : {}) }
    : null
  return {
    switch: typeof s.switch === 'string' ? s.switch : null,
    fault,
    delay: typeof s.delay === 'number' && Number.isFinite(s.delay) && s.delay > 0 ? Math.min(Math.round(s.delay), 10000) : 0,
  }
}

export interface MockSettingsStore {
  get(): MockSettings
  update(patch: Partial<MockSettings>): MockSettings
  reset(): MockSettings
  /** 现在生效的开关：面板里改过用面板的，否则用 VITE_MOCK */
  effectiveSwitch(): MockSwitch
}

export function createMockSettings(storage: StorageLike = window.localStorage, envSwitch: string | undefined = import.meta.env.VITE_MOCK): MockSettingsStore {
  assertDev()
  let current: MockSettings
  try {
    current = sanitize(JSON.parse(storage.getItem(MOCK_SETTINGS_KEY) ?? 'null'))
  } catch {
    current = { ...MOCK_SETTINGS_DEFAULT }
  }
  return {
    get: () => ({ ...current }),
    update(patch) {
      current = sanitize({ ...current, ...patch })
      storage.setItem(MOCK_SETTINGS_KEY, JSON.stringify(current))
      return { ...current }
    },
    reset() {
      current = { ...MOCK_SETTINGS_DEFAULT }
      storage.removeItem(MOCK_SETTINGS_KEY)
      return { ...current }
    },
    effectiveSwitch: () => parseMockSwitch(current.switch ?? envSwitch),
  }
}
