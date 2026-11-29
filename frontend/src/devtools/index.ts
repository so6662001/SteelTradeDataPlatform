/* 开发设置的安装入口。只由 main.ts 在开发模式下动态加载，生产构建里没有它。
 * 做三件事：装上 mock 层；在页面左下角挂上“开发设置”面板；告诉入口这次用哪种会话来源。 */
import { createApp } from 'vue'
import type { Router } from 'vue-router'
import { installMock } from '@/mock'
import { createMockSettings } from '@/mock/settings'
import { unknownPages } from '@/mock/switch'
import DevToolsPanel from './DevToolsPanel.vue'
import { createDevSettings, type SessionSourceKind } from './settings'

export function installDevTools(router: Router): { sessionSource: SessionSourceKind } {
  const dev = createDevSettings()
  const mock = createMockSettings()
  const pageNames = router
    .getRoutes()
    .map((r) => r.name)
    .filter((n): n is string => typeof n === 'string')
  const page = (): string | undefined => {
    const name = router.currentRoute.value.name
    return typeof name === 'string' ? name : undefined
  }
  installMock({ settings: mock, page })

  const wrong = unknownPages(mock.effectiveSwitch(), pageNames)
  if (wrong.length) console.warn(`[mock] 开关里写的这些页面，工程里没有：${wrong.join('、')}。页面名是路由名（端-页面标识）`)

  /* 面板单独挂在 body 上，不放进应用的布局里，页面结构与原型保持一致 */
  const host = document.createElement('div')
  host.id = 'stp-devtools'
  document.body.appendChild(host)
  createApp(DevToolsPanel, { dev, mock, router, pageNames }).mount(host)

  return { sessionSource: dev.sessionSource() }
}
