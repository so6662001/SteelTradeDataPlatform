/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 后端接口的地址前缀，默认 /api */
  readonly VITE_API_BASE?: string
  /** 请求超时的毫秒数，默认 30000 */
  readonly VITE_API_TIMEOUT?: string
  /** 货袋子平台的登录入口。未登录时跳到这里，后面会带上 redirect 参数 */
  readonly VITE_LOGIN_URL?: string
  /** 货袋子平台的消息中心、成员与角色、企业认证信息的入口 */
  readonly VITE_HDZ_MSG_URL?: string
  readonly VITE_HDZ_MEMBER_URL?: string
  readonly VITE_HDZ_PROFILE_URL?: string
  /** 只在开发模式下有用：mock 的开关。off（默认）、all，或逗号分隔的页面路由名，加 session 表示会话接口也走 mock */
  readonly VITE_MOCK?: string
  /** 只在开发模式下有用：会话来源。dev 本地开发会话（默认），api 后端会话 */
  readonly VITE_SESSION_SOURCE?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
