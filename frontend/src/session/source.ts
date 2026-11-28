/* 当前使用的会话来源。
 * 登录和身份由后端的身份任务（T-M0-05）和接口契约任务（T-M0-08）提供，现在还没有，
 * 所以默认的来源一律当作“没有登录”。开发模式下 main.ts 会换成本地的开发会话（src/session/dev/）。
 * 接入真实登录时：新建一个调用后端的 SessionSource 实现，把下面的 defaultSource 换成它。 */
import { goExternal } from '@/utils/navigate'
import type { SessionSource } from './types'

export const pendingSessionSource: SessionSource = {
  async load() {
    return null
  },
  async switchPortal() {
    return null
  },
  login(redirect: string) {
    const url = import.meta.env.VITE_LOGIN_URL
    if (!url) return false
    goExternal(url + (url.includes('?') ? '&' : '?') + 'redirect=' + encodeURIComponent(redirect))
    return true
  },
}

const defaultSource: SessionSource = pendingSessionSource

let current: SessionSource = defaultSource

export function getSessionSource(): SessionSource {
  return current
}

export function setSessionSource(source: SessionSource): void {
  current = source
}

export function resetSessionSource(): void {
  current = defaultSource
}
