/* mock 的登记表：以契约里的 operationId 为单位，一个操作登记一个 mock。
 * 每个 mock 除了“怎么回”（handler），还要给出几个示例请求（examples）：
 * 一致性测试（tests/mock/conformance.test.ts）拿这些示例请求去调 handler，核对返回的内容符合契约里这个操作的响应结构。
 * 契约改了而 mock 没跟上，那个测试就失败。 */
import { assertDev } from './dev-only'

/** 一个操作的参数、请求体、成功时返回的 data。和生成的 Operations 接口里每一项的形状一样 */
export interface OperationShape {
  params: unknown
  body: unknown
  data: unknown
}

export interface OperationInfo {
  app: string
  method: string
  /** 契约里的完整地址，可以带 {路径参数} */
  path: string
  /** 成功时的 HTTP 状态 */
  status: number
  tags: readonly string[]
  summary: string
}

export interface MockRequest<Op extends OperationShape> {
  /** 路径参数和查询参数合在一起，和生成的请求方法的第一个参数一样。操作没有参数时是空对象 */
  params: Op['params'] extends undefined ? Record<string, never> : Op['params']
  body: Op['body']
}

export interface MockExample<Op extends OperationShape> {
  /** 这个示例说明什么情况 */
  name: string
  params?: Op['params']
  body?: Op['body']
  /** 调 handler 之前要做的准备（例如把 mock 会话切到某个身份） */
  before?: () => void
  /** 这个示例预期返回的出错编码。不写表示预期成功 */
  error?: number
}

export interface MockDefinition<Op extends OperationShape> {
  /** 按请求返回 data。要返回出错，抛出 mockError(编码, 说明) */
  handler: (req: MockRequest<Op>) => Op['data'] | Promise<Op['data']>
  /** 示例请求，至少一个 */
  examples: MockExample<Op>[]
}

/** mock 返回出错时抛出它 */
export class MockError extends Error {
  readonly code: number
  readonly status: number

  constructor(code: number, message: string, status?: number) {
    super(message)
    this.name = 'MockError'
    this.code = code
    this.status = status ?? statusOf(code)
  }
}

/** 出错编码对应的 HTTP 状态，和后端一致（backend/README.md“接口的统一约定”） */
const STATUS: Record<number, number> = { 1101: 401, 1102: 403, 1301: 403, 2101: 404, 3101: 404, 3102: 409, 4001: 429, 5001: 500, 5002: 503 }

export function statusOf(code: number): number {
  if (STATUS[code]) return STATUS[code]
  if (code >= 5000 && code < 6000) return 500
  return 400
}

export function mockError(code: number, message: string, status?: number): MockError {
  return new MockError(code, message, status)
}

export interface MockRegistry<T extends { [K in keyof T]: OperationShape }> {
  /** 这组契约的全部操作 */
  readonly operations: { readonly [K in keyof T]: OperationInfo }
  define<K extends keyof T & string>(operationId: K, def: MockDefinition<T[K]>): void
  get(operationId: string): MockDefinition<OperationShape> | undefined
  /** 已经登记了 mock 的操作 */
  ids(): string[]
}

export function createMockRegistry<T extends { [K in keyof T]: OperationShape }>(operations: { readonly [K in keyof T]: OperationInfo }): MockRegistry<T> {
  assertDev()
  const defs = new Map<string, MockDefinition<OperationShape>>()
  return {
    operations,
    define(operationId, def) {
      if (!(operationId in operations)) throw new Error(`契约里没有 ${operationId} 这个操作，不能给它登记 mock`)
      if (defs.has(operationId)) throw new Error(`${operationId} 已经登记过 mock`)
      defs.set(operationId, def as unknown as MockDefinition<OperationShape>)
    },
    get: (operationId) => defs.get(operationId),
    ids: () => Array.from(defs.keys()),
  }
}
