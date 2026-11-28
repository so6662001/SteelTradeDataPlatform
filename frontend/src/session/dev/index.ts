/* 开发会话的安装入口。只由 main.ts 在开发模式下动态加载。 */
import { createApp } from 'vue'
import { setSessionSource } from '../source'
import DevSessionPanel from './DevSessionPanel.vue'
import { createDevSessionSource } from './dev-source'

export function installDevSession(): void {
  const source = createDevSessionSource()
  setSessionSource(source)

  /* 面板单独挂在 body 上，不放进应用的布局里，页面结构与原型保持一致 */
  const host = document.createElement('div')
  host.id = 'stp-dev-session'
  document.body.appendChild(host)
  createApp(DevSessionPanel, { source }).mount(host)
}
