/* 开发设置里“会话从哪里来”这一项。
 *   dev  本地开发会话：不连后端，身份在右下角的“开发会话”面板里切换（默认）
 *   api  后端会话：调后端的会话接口，和生产构建走的是同一条路；可以配合 mock（把会话接口也交给 mock）
 * 默认值来自环境变量 VITE_SESSION_SOURCE；面板里改过以后存在浏览器的 localStorage 里，以面板为准。
 * 这一项只在开发模式下有意义：生产构建里没有本地开发会话，一律用后端会话。 */

export const DEVTOOLS_KEY = 'stp-devtools'

export type SessionSourceKind = 'dev' | 'api'

export const SESSION_SOURCE_DEFAULT: SessionSourceKind = 'dev'

const isKind = (x: unknown): x is SessionSourceKind => x === 'dev' || x === 'api'

type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

export interface DevSettingsStore {
  /** 现在生效的会话来源 */
  sessionSource(): SessionSourceKind
  setSessionSource(kind: SessionSourceKind): void
  reset(): void
}

export function createDevSettings(storage: StorageLike = window.localStorage, envSource: string | undefined = import.meta.env.VITE_SESSION_SOURCE): DevSettingsStore {
  if (!import.meta.env.DEV) throw new Error('开发设置只能在开发模式下使用')
  const read = (): SessionSourceKind | null => {
    try {
      const s = JSON.parse(storage.getItem(DEVTOOLS_KEY) ?? 'null') as { sessionSource?: unknown } | null
      return isKind(s?.sessionSource) ? s.sessionSource : null
    } catch {
      return null
    }
  }
  return {
    sessionSource: () => read() ?? (isKind(envSource) ? envSource : SESSION_SOURCE_DEFAULT),
    setSessionSource: (kind) => storage.setItem(DEVTOOLS_KEY, JSON.stringify({ sessionSource: kind })),
    reset: () => storage.removeItem(DEVTOOLS_KEY),
  }
}
