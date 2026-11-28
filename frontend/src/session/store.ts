import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import { roleNames, type Portal } from '@/config/roles'
import { dateStr } from '@/utils/format'
import { getSessionSource } from './source'
import type { QualStatus, SessionInfo } from './types'

export const useSessionStore = defineStore('session', () => {
  const info = shallowRef<SessionInfo | null>(null)
  /** 是否已经向会话来源取过一次 */
  const loaded = ref(false)

  const loggedIn = computed(() => info.value !== null)
  const portal = computed<Portal | null>(() => info.value?.portal ?? null)
  const portals = computed<Portal[]>(() => info.value?.portals ?? [])
  const roles = computed<string[]>(() => info.value?.roles ?? [])
  const userName = computed(() => info.value?.userName ?? '')
  const orgName = computed(() => info.value?.orgName ?? '')
  const roleName = computed(() => info.value?.roleName || roleNames(roles.value))
  const unreadCount = computed(() => info.value?.unreadCount ?? 0)

  /** 上游身份的厂家资格状态；不是上游身份时为 null */
  const qualStatus = computed<QualStatus | null>(() =>
    info.value?.portal === 'upstream' ? (info.value.upstream?.qualStatus ?? 'none') : null,
  )
  /** 上游身份且厂家资格不是“已通过”：只能用资格认证页和演示看板（UP-113） */
  const noQual = computed(() => qualStatus.value !== null && qualStatus.value !== 'ok')
  /** 量价视图的入口是否出现：闸口已开放，并且资格大类里有钢材 */
  const priceViewOn = computed(() => {
    const u = info.value?.portal === 'upstream' ? info.value.upstream : undefined
    return !!u && u.priceGateOpen && u.hasSteelQual
  })

  /** 页面水印的文字：企业、账号、当天日期。没有会话时为空 */
  const watermarkText = computed(() => {
    const s = info.value
    if (!s) return ''
    return [s.orgShortName || s.orgName, s.account, dateStr(new Date())].filter((x) => x).join(' ')
  })

  function hasAnyRole(need: readonly string[]): boolean {
    return need.some((r) => roles.value.includes(r))
  }

  async function load(): Promise<SessionInfo | null> {
    info.value = await getSessionSource().load()
    loaded.value = true
    return info.value
  }

  /** 第一次用到会话时加载，之后直接用已有的 */
  async function ensureLoaded(): Promise<SessionInfo | null> {
    return loaded.value ? info.value : load()
  }

  async function switchPortal(target: Portal): Promise<SessionInfo | null> {
    info.value = await getSessionSource().switchPortal(target)
    loaded.value = true
    return info.value
  }

  /** 登录失效（接口返回 1101）时清掉本地的会话 */
  function clear(): void {
    info.value = null
    loaded.value = true
  }

  function set(next: SessionInfo | null): void {
    info.value = next
    loaded.value = true
  }

  return {
    info,
    loaded,
    loggedIn,
    portal,
    portals,
    roles,
    userName,
    orgName,
    roleName,
    unreadCount,
    qualStatus,
    noQual,
    priceViewOn,
    watermarkText,
    hasAnyRole,
    load,
    ensureLoaded,
    switchPortal,
    clear,
    set,
  }
})
