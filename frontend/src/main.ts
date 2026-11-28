import { createPinia } from 'pinia'
import { createApp } from 'vue'
import 'element-plus/dist/index.css'
import './styles/app.css'
import App from './App.vue'
import { installErrorHandling } from './request/error-handler'
import { createAppRouter } from './router'

async function bootstrap(): Promise<void> {
  /* 开发用的本地会话只在开发模式装上；生产构建时这个分支连同 src/session/dev 整个被去掉 */
  if (import.meta.env.DEV) {
    const { installDevSession } = await import('./session/dev')
    installDevSession()
  }

  const app = createApp(App)
  const pinia = createPinia()
  const router = createAppRouter({ pinia })
  app.use(pinia)
  app.use(router)
  installErrorHandling(app, router, pinia)
  app.mount('#app')
}

void bootstrap()
