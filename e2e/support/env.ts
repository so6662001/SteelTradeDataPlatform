/* 端到端测试用到的地址、端口和目录。都可以用环境变量改，默认值避开了前端自己的开发端口（5173、4173）。 */
import { existsSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))

export const E2E_DIR = resolve(here, '..')
export const REPO_ROOT = resolve(E2E_DIR, '..')
export const FRONTEND_DIR = resolve(REPO_ROOT, 'frontend')
export const PROTOTYPE_DIR = resolve(REPO_ROOT, 'docs/prototype')

function port(name: string, fallback: number): number {
  const raw = process.env[name]
  if (!raw) return fallback
  const n = Number(raw)
  if (!Number.isInteger(n) || n < 1 || n > 65535) throw new Error(`${name} 不是合法的端口：${raw}`)
  return n
}

/** 前端开发服务器（开发模式才有本地的开发会话） */
export const FRONTEND_PORT = port('E2E_FRONTEND_PORT', 5183)
/** 原型的只读静态服务，只有并排比对用 */
export const PROTOTYPE_PORT = port('E2E_PROTOTYPE_PORT', 5190)

export const FRONTEND_URL = `http://127.0.0.1:${FRONTEND_PORT}`
export const PROTOTYPE_URL = `http://127.0.0.1:${PROTOTYPE_PORT}`

/** 并排比对的截图和差异清单放哪。默认在 e2e/out/parity/（out/ 不进版本库） */
export const PARITY_OUT = resolve(E2E_DIR, process.env.PARITY_OUT || 'out/parity')

/** 用哪个浏览器。chrome：机器上装好的 Google Chrome，不用下载；chromium：Playwright 自己下载的 Chromium */
export function browserLaunch(): { channel?: string; launchOptions?: { executablePath: string } } {
  const browser = process.env.E2E_BROWSER || 'chrome'
  if (browser === 'chromium') return {}
  if (browser !== 'chrome') throw new Error(`E2E_BROWSER 只能是 chrome 或 chromium，现在是 ${browser}`)
  const path = process.env.E2E_CHROME_PATH
  if (path) {
    if (!existsSync(path)) throw new Error(`E2E_CHROME_PATH 指的文件不存在：${path}`)
    return { launchOptions: { executablePath: path } }
  }
  return { channel: 'chrome' }
}
