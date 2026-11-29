/* 调后端会话接口的会话来源（契约：contracts/openapi/sdp-biz-api.yaml 的 getSession、switchPortal）。
 * 应用启动时由 main.ts 装上，生产构建用的就是它。
 * - 取会话：接口返回 1101 就是“没有登录”，返回 null；别的失败（网络不通、5xxx）原样抛出，不当成没有登录。
 * - 切换身份：调切换接口，失败由请求层统一处理（1102 只提示，会话不变）。
 * - 去登录：跳到 VITE_LOGIN_URL，带上登录后要回到的站内地址。
 * 登录态由同源的 Cookie 携带，这里不保存、不传任何令牌，也不传企业标识、用户标识、角色。 */
import { getSession, switchPortal, type Session } from '@/api/sdp-biz-api'
import { isApiError } from '@/request'
import { goExternal } from '@/utils/navigate'
import type { SessionInfo, SessionSource } from './types'

/** 接口返回的会话转成前端用的会话。两边的字段现在一一对应；以后对不上时在这里转换，不改 SessionInfo 去迁就接口 */
export function toSessionInfo(dto: Session): SessionInfo {
  return {
    userName: dto.userName,
    account: dto.account,
    orgName: dto.orgName,
    orgShortName: dto.orgShortName,
    portal: dto.portal,
    portals: [...dto.portals],
    roles: [...dto.roles],
    roleName: dto.roleName,
    upstream: dto.upstream ? { ...dto.upstream } : undefined,
    unreadCount: dto.unreadCount,
  }
}

export function loginUrl(base: string, redirect: string): string {
  return base + (base.includes('?') ? '&' : '?') + 'redirect=' + encodeURIComponent(redirect)
}

export const apiSessionSource: SessionSource = {
  async load() {
    try {
      /* 取会话是跨页面的请求，切换页面时不取消；没有登录是正常情况，不做统一的出错提示 */
      return toSessionInfo(await getSession({ cancelOnLeave: false, silent: true }))
    } catch (e) {
      if (isApiError(e) && e.kind === 'unauthenticated') return null
      throw e
    }
  },
  async switchPortal(portal) {
    return toSessionInfo(await switchPortal({ portal }, { cancelOnLeave: false }))
  },
  login(redirect) {
    const url = import.meta.env.VITE_LOGIN_URL
    if (!url) return false
    goExternal(loginUrl(url, redirect))
    return true
  },
}
