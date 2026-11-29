/* mock 会话的状态：登录没有、现在在哪一端。存在浏览器的 localStorage 里，开发设置面板可以改。 */
import { PORTAL_KEYS, type Portal } from '@/config/roles'
import { assertDev } from './dev-only'

export const MOCK_SESSION_KEY = 'stp-mock-session'

export interface MockSessionState {
  loggedIn: boolean
  portal: Portal
}

export const MOCK_SESSION_DEFAULT: MockSessionState = { loggedIn: true, portal: 'upstream' }

export function readMockSession(): MockSessionState {
  assertDev()
  try {
    const s = JSON.parse(window.localStorage.getItem(MOCK_SESSION_KEY) ?? 'null') as Partial<MockSessionState> | null
    return {
      loggedIn: typeof s?.loggedIn === 'boolean' ? s.loggedIn : MOCK_SESSION_DEFAULT.loggedIn,
      portal: PORTAL_KEYS.includes(s?.portal as Portal) ? (s!.portal as Portal) : MOCK_SESSION_DEFAULT.portal,
    }
  } catch {
    return { ...MOCK_SESSION_DEFAULT }
  }
}

export function writeMockSession(patch: Partial<MockSessionState>): MockSessionState {
  const next = { ...readMockSession(), ...patch }
  window.localStorage.setItem(MOCK_SESSION_KEY, JSON.stringify(next))
  return next
}

export function resetMockSession(): void {
  assertDev()
  window.localStorage.removeItem(MOCK_SESSION_KEY)
}
