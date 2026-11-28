/* 仅开发用的本地会话：不连后端，身份存在浏览器的 localStorage 里，可以切换端、角色和资格状态看效果。
 * 只在开发模式下可用：main.ts 只在 import.meta.env.DEV 为真时才加载这个目录，生产构建不会把它打进去；
 * 即使被误用，createDevSessionSource 在非开发模式下也会直接报错。 */
import { PORTAL_KEYS, PORTAL_ROLES, ROLE_NAMES, type Portal, type RoleCode } from '@/config/roles'
import { PORTALS } from '@/config/menus'
import { goExternal } from '@/utils/navigate'
import type { QualStatus, SessionInfo, SessionSource } from '../types'

export const DEV_SESSION_KEY = 'stp-dev-session'

export const QUAL_STATUS_NAMES: Record<QualStatus, string> = {
  none: '未申请',
  wait1: '待初审',
  more: '待补充',
  wait2: '待复核',
  rejected: '已驳回',
  ok: '已通过',
  paused: '已暂停',
  expired: '已到期',
  revoked: '已撤销',
}

export interface DevState {
  loggedIn: boolean
  portal: Portal
  /** 每个端各记一个角色，切换端时用它 */
  role: Record<Portal, RoleCode>
  qualStatus: QualStatus
  hasSteelQual: boolean
  priceGateOpen: boolean
}

export const DEV_STATE_DEFAULT: DevState = {
  loggedIn: true,
  portal: 'upstream',
  role: { upstream: 'UP_ADMIN', downstream: 'DN_ADMIN', admin: 'OP_OPERATOR' },
  qualStatus: 'ok',
  hasSteelQual: true,
  priceGateOpen: false,
}

const DEV_ORG: Record<Portal, string> = {
  upstream: '开发示例厂家有限公司',
  downstream: '开发示例贸易有限公司',
  admin: '开发示例运营部门',
}

export interface DevSessionSource extends SessionSource {
  state(): DevState
  update(patch: Partial<DevState>): DevState
  reset(): DevState
}

type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

function sanitize(raw: unknown): DevState {
  const s = (raw && typeof raw === 'object' ? raw : {}) as Partial<DevState>
  const d = DEV_STATE_DEFAULT
  const portal = PORTAL_KEYS.includes(s.portal as Portal) ? (s.portal as Portal) : d.portal
  const role = { ...d.role }
  PORTAL_KEYS.forEach((p) => {
    const r = s.role?.[p]
    if (r && PORTAL_ROLES[p].includes(r)) role[p] = r
  })
  return {
    loggedIn: typeof s.loggedIn === 'boolean' ? s.loggedIn : d.loggedIn,
    portal,
    role,
    qualStatus: s.qualStatus && s.qualStatus in QUAL_STATUS_NAMES ? s.qualStatus : d.qualStatus,
    hasSteelQual: typeof s.hasSteelQual === 'boolean' ? s.hasSteelQual : d.hasSteelQual,
    priceGateOpen: typeof s.priceGateOpen === 'boolean' ? s.priceGateOpen : d.priceGateOpen,
  }
}

export function toSessionInfo(s: DevState): SessionInfo | null {
  if (!s.loggedIn) return null
  const role = s.role[s.portal]
  return {
    userName: '开发用户',
    account: 'dev',
    orgName: DEV_ORG[s.portal],
    portal: s.portal,
    portals: [...PORTAL_KEYS],
    roles: [role],
    roleName: ROLE_NAMES[role],
    upstream:
      s.portal === 'upstream'
        ? { qualStatus: s.qualStatus, hasSteelQual: s.hasSteelQual, priceGateOpen: s.priceGateOpen }
        : undefined,
    unreadCount: 0,
  }
}

export function createDevSessionSource(
  storage: StorageLike = window.localStorage,
  navigate: (url: string) => void = goExternal,
): DevSessionSource {
  if (!import.meta.env.DEV) throw new Error('开发会话只能在开发模式下使用')

  const read = (): DevState => {
    try {
      return sanitize(JSON.parse(storage.getItem(DEV_SESSION_KEY) || '{}'))
    } catch {
      return sanitize({})
    }
  }
  const write = (s: DevState): DevState => {
    storage.setItem(DEV_SESSION_KEY, JSON.stringify(s))
    return s
  }

  return {
    async load() {
      return toSessionInfo(read())
    },
    async switchPortal(portal) {
      return toSessionInfo(write(sanitize({ ...read(), portal })))
    },
    login(redirect) {
      write(sanitize({ ...read(), loggedIn: true }))
      navigate(redirect)
      return true
    },
    state: read,
    update(patch) {
      return write(sanitize({ ...read(), ...patch }))
    },
    reset() {
      storage.removeItem(DEV_SESSION_KEY)
      return read()
    },
  }
}

/** 开发面板里列出的端 */
export const DEV_PORTAL_OPTIONS = PORTAL_KEYS.map((k) => ({ value: k, label: PORTALS[k].name }))
