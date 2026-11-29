/* 契约检查：contracts/README.md 的约定，加上“只用工具认识的写法”。正式契约和夹具契约都查。
 * 用法：node scripts/check-contracts.mjs
 * 规则在 scripts/contract/lint.mjs，每条规则都有故意违规的例子（tests/contract/lint.test.ts）。 */
import { relative } from 'node:path'
import { REPO_DIR, SETS } from './contract/config.mjs'
import { formatProblem, lintContracts } from './contract/lint.mjs'
import { loadContracts } from './contract/load.mjs'

const problems = []
const exemptions = []
const seenIds = new Map()
for (const set of SETS) {
  const { contracts, strays } = loadContracts(set.dir)
  for (const f of strays) problems.push(`${f}\n      契约文件的扩展名用 .yaml，这个目录下不放别的文件`)
  const r = lintContracts(contracts, set.apps, seenIds)
  problems.push(...r.problems.map(formatProblem))
  exemptions.push(...r.exemptions)
  console.log(`${set.name}（${relative(REPO_DIR, set.dir)}/）：${contracts.length} 个文件，${r.operations} 个操作`)
}

if (exemptions.length) {
  console.log(`\n标了 x-sdp-target 的字段（名字像身份字段，但契约里说明了它指的是被操作的对象），共 ${exemptions.length} 处，请留意：`)
  for (const e of exemptions) console.log(`  - ${e.file}  ${e.where}：${e.reason}`)
}

if (problems.length) {
  console.error(`\n契约检查没有通过，${problems.length} 处：`)
  for (const p of problems) console.error('  - ' + p)
  process.exit(1)
}
console.log('\n契约检查通过。')
