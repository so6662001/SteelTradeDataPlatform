/* mock 层的安装入口。只在开发模式下由 src/devtools 加载。
 * 装上以后，请求层每发一个请求都先问这里：开了 mock 的由登记的 mock 回，没开的照常发给后端。 */
import { setRequestInterceptor } from '@/request'
import { assertDev } from './dev-only'
import { mocks } from './handlers'
import type { MockSettingsStore } from './settings'
import { mockApplies } from './switch'
import { createMockTransport } from './transport'

export function installMock(options: { settings: MockSettingsStore; page: () => string | undefined }): void {
  assertDev()
  setRequestInterceptor(
    createMockTransport({
      registry: mocks,
      applies: (tags) => mockApplies(options.settings.effectiveSwitch(), options.page(), tags),
      fault: () => options.settings.get().fault,
      delay: () => options.settings.get().delay,
      log: (line) => console.debug('[mock] ' + line),
    }),
  )
}
