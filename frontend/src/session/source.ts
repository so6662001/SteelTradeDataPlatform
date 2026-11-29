/* 当前使用的会话来源。
 * 应用启动时 main.ts 一律装上调后端会话接口的来源（api-source.ts），生产构建用的就是它；
 * 开发模式下可以再换成本地的开发会话（src/session/dev/）。
 * 这里的初始值是一个“一律当作没有登录”的空来源：入口还没有装会话来源时（以及测试里没有另外指定时）用它，
 * 保证没人装来源就什么页面都进不去，而不是反过来。 */
import { goExternal } from '@/utils/navigate'
import type { SessionSource } from './types'

/** 空来源：一律当作没有登录。只是初始值，应用启动后不会用到它 */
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
