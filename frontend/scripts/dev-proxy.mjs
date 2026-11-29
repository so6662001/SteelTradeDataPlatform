/* 开发服务器（pnpm dev）和本地预览（pnpm preview）的转发规则：
 * 页面发到本机开发服务器的 /api/...、/stub/... 请求，按地址前缀转给本机的三个后端应用，地址原样转过去，不改写。
 * 这样浏览器看到的始终是同一个来源，登录态的 Cookie 才带得上。前缀和应用的对应关系见 contracts/README.md。
 * 后端的地址可以用环境变量改（写在 .env.local 里或者命令行上）。 */

/**
 * prefix 地址前缀；env 用哪个环境变量改目标地址；target 默认的目标地址；app 转给哪个后端应用。
 * @type {readonly { prefix: string, env: string, target: string, app: string }[]}
 */
export const PROXY_RULES = [
  { prefix: '/api/biz/', env: 'DEV_PROXY_BIZ', target: 'http://127.0.0.1:8106', app: 'sdp-biz-api' },
  { prefix: '/api/upstream/', env: 'DEV_PROXY_UPSTREAM', target: 'http://127.0.0.1:8104', app: 'sdp-upstream-api' },
  { prefix: '/api/downstream/', env: 'DEV_PROXY_DOWNSTREAM', target: 'http://127.0.0.1:8105', app: 'sdp-downstream-api' },
  /* 替身接口（例如替身登录页）在 sdp-biz-api 上，不进契约 */
  { prefix: '/stub/', env: 'DEV_PROXY_BIZ', target: 'http://127.0.0.1:8106', app: 'sdp-biz-api' },
]

/**
 * 按环境变量得到转发表，直接交给 Vite 的 server.proxy。
 * changeOrigin 是 false：不改 Host，后端看到的还是开发服务器的地址，和上线后经网关访问时一样。
 * @param {Record<string, string | undefined>} env
 * @returns {Record<string, { target: string, changeOrigin: false }>}
 */
export function devProxy(env) {
  /** @type {Record<string, { target: string, changeOrigin: false }>} */
  const table = {}
  for (const rule of PROXY_RULES) {
    const target = (env[rule.env] || rule.target).replace(/\/+$/, '')
    if (!/^https?:\/\/[^/]+$/.test(target)) throw new Error(`${rule.env} 要写成 http://主机:端口 的样子，不带路径。现在是：${env[rule.env]}`)
    table[rule.prefix] = { target, changeOrigin: false }
  }
  return table
}
