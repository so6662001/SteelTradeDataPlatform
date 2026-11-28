/* 测试里搭一个最小的应用环境：会话来源用假的，路由用内存里的历史记录。 */
import { createPinia, setActivePinia, type Pinia } from 'pinia'
import { createMemoryHistory, type Router } from 'vue-router'
import type { Portal } from '@/config/roles'
import { createAppRouter } from '@/router'
import { resetSessionSource, setSessionSource } from '@/session/source'
import { useSessionStore } from '@/session/store'
import type { SessionInfo, SessionSource } from '@/session/types'

export function sessionOf(portal: Portal, over: Partial<SessionInfo> = {}): SessionInfo {
  const base: Record<Portal, SessionInfo> = {
    upstream: {
      userName: '测试甲',
      account: 'tester-a',
      orgName: '测试厂家有限公司',
      portal: 'upstream',
      portals: ['upstream', 'downstream', 'admin'],
      roles: ['UP_ADMIN'],
      upstream: { qualStatus: 'ok', hasSteelQual: true, priceGateOpen: false },
    },
    downstream: {
      userName: '测试乙',
      account: 'tester-b',
      orgName: '测试贸易有限公司',
      portal: 'downstream',
      portals: ['upstream', 'downstream', 'admin'],
      roles: ['DN_ADMIN'],
    },
    admin: {
      userName: '测试丙',
      account: 'tester-c',
      orgName: '测试运营部门',
      portal: 'admin',
      portals: ['upstream', 'downstream', 'admin'],
      roles: ['OP_SUPER'],
    },
  }
  return { ...base[portal], ...over }
}

export interface FakeSource extends SessionSource {
  current: SessionInfo | null
  /** 切换身份后各端的会话 */
  byPortal: Partial<Record<Portal, SessionInfo>>
  loads: number
  switched: Portal[]
  logins: string[]
}

export function fakeSource(info: SessionInfo | null, byPortal: Partial<Record<Portal, SessionInfo>> = {}): FakeSource {
  const src: FakeSource = {
    current: info,
    byPortal,
    loads: 0,
    switched: [],
    logins: [],
    async load() {
      src.loads++
      return src.current
    },
    async switchPortal(portal) {
      src.switched.push(portal)
      src.current = src.byPortal[portal] ?? sessionOf(portal)
      return src.current
    },
    login(redirect) {
      src.logins.push(redirect)
      return true
    },
  }
  return src
}

export interface TestApp {
  pinia: Pinia
  router: Router
  source: FakeSource
  session: ReturnType<typeof useSessionStore>
}

/** 建好 pinia、路由和假的会话来源。start 给了就先走到那个地址 */
export async function makeApp(info: SessionInfo | null, start?: string): Promise<TestApp> {
  const source = fakeSource(info)
  setSessionSource(source)
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter({ history: createMemoryHistory(), pinia })
  const session = useSessionStore(pinia)
  if (start !== undefined) {
    await router.push(start)
    await router.isReady()
  }
  return { pinia, router, source, session }
}

export function resetApp(): void {
  resetSessionSource()
}

/** 等异步的渲染和路由跳转落定 */
export async function settle(times = 4): Promise<void> {
  for (let i = 0; i < times; i++) await new Promise((r) => setTimeout(r, 0))
}
