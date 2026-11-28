/* 整页跳转。单页应用内部的跳转都走路由；只有去应用之外的地址（登录页、货袋子平台的页面），
 * 或需要整页重新加载时才用这里的函数。集中在一处，便于测试时替换。 */

export function goExternal(url: string): void {
  window.location.assign(url)
}

export function reloadPage(): void {
  window.location.reload()
}

/** 登录后回到哪里：只接受站内地址（以单个 / 开头），防止被带去别的网站 */
export function safeRedirect(raw: unknown): string | null {
  return typeof raw === 'string' && /^\/(?![/\\])/.test(raw) && !raw.startsWith('/login') ? raw : null
}
