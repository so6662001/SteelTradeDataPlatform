import { fileURLToPath, URL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import { loadEnv, searchForWorkspaceRoot, type Plugin } from 'vite'
import { defineConfig } from 'vitest/config'
import { devProxy } from './scripts/dev-proxy.mjs'

/* 生产构建不带 mock（代码和示例数据都不进产物）。有人设了 VITE_MOCK 再去构建，提醒一句它不起作用 */
function mockNotice(mock: string | undefined): Plugin {
  return {
    name: 'sdp-mock-notice',
    apply: 'build',
    configResolved(config) {
      if (mock && !['off', 'false', '0', 'no'].includes(mock.trim().toLowerCase())) {
        config.logger.warn(`VITE_MOCK=${mock} 只在开发模式（pnpm dev）下起作用。生产构建不带 mock，这次构建出来的产物里没有它。`)
      }
    },
  }
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const proxy = devProxy(env)
  return {
    plugins: [vue(), mockNotice(env.VITE_MOCK)],
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
    },
    /* 开发服务器只绑本机，端口固定，被占用时直接报错而不是换端口 */
    server: {
      host: '127.0.0.1',
      port: 5173,
      strictPort: true,
      proxy,
      /* 开发时的 mock 直接读原型的示例数据（src/mock/prototype.ts），要允许开发服务器读工程目录之外的这一个目录 */
      fs: { allow: [searchForWorkspaceRoot(process.cwd()), fileURLToPath(new URL('../docs/prototype/assets/js', import.meta.url))] },
    },
    preview: { host: '127.0.0.1', port: 4173, strictPort: true, proxy },
    build: {
      target: 'es2022',
      sourcemap: false,
    },
    test: {
      environment: 'jsdom',
      include: ['tests/**/*.test.ts'],
      setupFiles: ['tests/setup.ts'],
      /* 机器内存紧张：最多两个工作进程 */
      maxWorkers: 2,
      restoreMocks: true,
      unstubEnvs: true,
      unstubGlobals: true,
    },
  }
})
