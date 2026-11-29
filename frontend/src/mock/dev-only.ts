/* mock 层只在开发模式下可用：main.ts 只在 import.meta.env.DEV 为真时才加载 src/devtools（它再加载这里），
 * 生产构建不会把 mock 的代码和示例数据打进去（scripts/check-dist.mjs 会查）。即使被误用，这里也直接报错。 */
export function assertDev(): void {
  if (!import.meta.env.DEV) throw new Error('mock 只能在开发模式下使用')
}
