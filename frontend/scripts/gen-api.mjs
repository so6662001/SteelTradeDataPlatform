/* 由契约生成前端的类型和请求方法。
 *   node scripts/gen-api.mjs          读 contracts/openapi/*.yaml，写到 src/api/；夹具契约写到 tests/fixtures/api/
 *   node scripts/gen-api.mjs --check  不写文件，只比对：重新生成的内容和已经提交的不一样就失败
 *                                     （改了契约忘了生成，或者有人手改了生成的文件）
 * 生成的目录里只放生成的文件；多出来的文件也算不一致。 */
import { mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs'
import { join, relative } from 'node:path'
import { FRONTEND_DIR, SETS } from './contract/config.mjs'
import { generateSet } from './contract/generate.mjs'
import { formatProblem, lintContracts } from './contract/lint.mjs'
import { loadContracts } from './contract/load.mjs'

const checkOnly = process.argv.includes('--check')
const rel = (p) => relative(FRONTEND_DIR, p)

function existing(dir) {
  try {
    return readdirSync(dir).filter((n) => n.endsWith('.ts')).sort()
  } catch {
    return []
  }
}

const stale = []
let written = 0
const seenIds = new Map()
for (const set of SETS) {
  const { contracts } = loadContracts(set.dir)
  const lint = lintContracts(contracts, set.apps, seenIds)
  if (lint.problems.length) {
    console.error(`${set.name}没有通过契约检查，先改契约（pnpm check:contracts 看全部问题）：`)
    for (const p of lint.problems) console.error('  - ' + formatProblem(p))
    process.exit(1)
  }
  const files = generateSet(contracts, set.name)
  const names = Object.keys(files).sort()
  for (const name of existing(set.out)) {
    if (names.includes(name)) continue
    if (checkOnly) stale.push(`${rel(join(set.out, name))}：契约里已经没有它对应的内容，却还留着`)
    else rmSync(join(set.out, name))
  }
  for (const name of names) {
    const path = join(set.out, name)
    let current = null
    try {
      current = readFileSync(path, 'utf-8')
    } catch {
      /* 还没有生成过 */
    }
    if (current === files[name]) continue
    if (checkOnly) stale.push(`${rel(path)}：${current === null ? '还没有生成' : '和契约重新生成的内容不一样'}`)
    else {
      mkdirSync(set.out, { recursive: true })
      writeFileSync(path, files[name])
      written++
    }
  }
  console.log(`${set.name}：${contracts.length} 个契约文件 → ${rel(set.out)}/ 下 ${names.length} 个文件`)
}

if (checkOnly) {
  if (stale.length) {
    console.error('\n生成的代码和契约不一致：')
    for (const s of stale) console.error('  - ' + s)
    console.error('\n生成的文件不要手改。改了契约以后运行 pnpm gen:api 重新生成，并把结果一起提交。')
    process.exit(1)
  }
  console.log('\n生成的代码和契约一致。')
} else {
  console.log(written ? `\n写了 ${written} 个文件。` : '\n没有变化。')
}
