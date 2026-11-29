import { createPinia } from 'pinia'
import { createApp } from 'vue'
import 'element-plus/dist/index.css'
import './styles/app.css'
import App from './App.vue'
import { installErrorHandling } from './request/error-handler'
import { createAppRouter } from './router'
import { apiSessionSource } from './session/api-source'
import { setSessionSource } from './session/source'

async function bootstrap(): Promise<void> {
  const app = createApp(App)
  const pinia = createPinia()
  const router = createAppRouter({ pinia })

  /* 会话来自后端的会话接口。生产构建只有这一种 */
  setSessionSource(apiSessionSource)

  /* 开发设置（mock、会话来源的选择）和本地开发会话只在开发模式装上；
   * 生产构建时这个分支连同 src/devtools、src/mock、src/session/dev 整个被去掉 */
  if (import.meta.env.DEV) {
    const { installDevTools } = await import('./devtools')
    if (installDevTools(router).sessionSource === 'dev') {
      const { installDevSession } = await import('./session/dev')
      installDevSession()
    }
  }

  app.use(pinia)
  app.use(router)
  installErrorHandling(app, router, pinia)
  app.mount('#app')
}

void bootstrap()
