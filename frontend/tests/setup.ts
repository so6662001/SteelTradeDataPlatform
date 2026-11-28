/* 测试环境的公共准备。jsdom 没有 ResizeObserver 和 matchMedia，Element Plus 的部分组件要用到。 */
import { config } from '@vue/test-utils'
import { afterEach } from 'vitest'

class ResizeObserverStub {
  observe(): void {}
  unobserve(): void {}
  disconnect(): void {}
}

if (!('ResizeObserver' in globalThis)) {
  Object.defineProperty(globalThis, 'ResizeObserver', { value: ResizeObserverStub, writable: true, configurable: true })
}

if (typeof window !== 'undefined' && !window.matchMedia) {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    configurable: true,
    value: (query: string) => ({ matches: false, media: query, onchange: null, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {}, dispatchEvent: () => false }),
  })
}

/* jsdom 没有实现滚动；路由切换后回到页面顶部用到它 */
if (typeof window !== 'undefined') window.scrollTo = () => {}

config.global.config.warnHandler = (msg) => {
  throw new Error('Vue 警告：' + msg)
}

afterEach(() => {
  if (typeof document === 'undefined') return
  document.body.innerHTML = ''
  window.localStorage.clear()
})
