/* mock 的一致性检查：拿每个 mock 登记的示例请求去调它，核对请求和返回都符合契约。
 * 正式契约的 mock（tests/mock/conformance.test.ts）和夹具契约的 mock（tests/mock/mechanism.test.ts）用的是同一段检查。 */
import type { MockRegistry } from '@/mock/registry'
import { callMock } from '@/mock/transport'
import type { Contract } from '../../scripts/contract/load.mjs'
import { findOperation, validateRequest, validateResponse } from '../../scripts/contract/validate.mjs'

/* eslint-disable-next-line @typescript-eslint/no-explicit-any -- 这里不关心具体是哪一组操作 */
export async function checkMocks(registry: MockRegistry<any>, contracts: Contract[]): Promise<string[]> {
  const problems: string[] = []
  for (const id of registry.ids()) {
    const found = findOperation(contracts, id)
    if (!found) {
      problems.push(`${id}：契约里没有这个操作，mock 却还登记着`)
      continue
    }
    const def = registry.get(id)!
    if (!def.examples.length) problems.push(`${id}：没有示例请求，没法核对它的返回`)
    for (const ex of def.examples) {
      const at = `${id}「${ex.name}」`
      ex.before?.()
      /* 预期出错的示例可以故意给不合契约的请求；预期成功的示例，请求本身也要符合契约 */
      if (ex.error === undefined) for (const p of validateRequest(found, { params: ex.params as Record<string, unknown> | undefined, body: ex.body })) problems.push(`${at} 的示例请求：${p}`)
      const res = await callMock(registry, id, { params: ex.params, body: ex.body })
      const code = (res.body as { code?: unknown }).code
      if (ex.error === undefined && code !== 0) problems.push(`${at}：预期成功，mock 却返回了出错 ${String(code)}`)
      if (ex.error !== undefined && code !== ex.error) problems.push(`${at}：预期出错 ${ex.error}，mock 返回的是 ${String(code)}`)
      for (const p of validateResponse(found, res.status, res.body)) problems.push(`${at} 的返回：${p}`)
    }
  }
  return problems
}

/** 把一组契约复制一份再改，用来模拟“契约改了” */
export function alteredContracts(contracts: Contract[], change: (doc: Contract['doc']) => void): Contract[] {
  return contracts.map((c) => {
    const doc = structuredClone(c.doc)
    change(doc)
    return { ...c, doc }
  })
}
