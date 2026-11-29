/* 生产构建产物的检查，在 pnpm build 之后运行：
 *   1. 产物里不含开发用的会话切换功能（src/session/dev）；
 *   2. 产物里不含原型里演示用的文字；
 *   3. 产物里不含 mock 的代码和开发设置面板（src/mock、src/devtools），也不含原型的示例数据；
 *   4. 会话来自后端的会话接口（入口脚本里有它的地址）；
 *   5. 首屏脚本（入口脚本和它预加载的模块）压缩后不超过 500 KB（docs/dev/performance.md 第 2.7 节）；
 *   6. 每个页面是单独的文件（路由懒加载）。
 * 用法：node scripts/check-dist.mjs [产物目录，默认 dist] */
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { dirname, join, relative, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { gzipSync } from 'node:zlib'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const dist = resolve(root, process.argv[2] || 'dist')
const FIRST_SCREEN_LIMIT = 500 * 1024

/* 开发会话里才有的字符串：localStorage 的键、面板的类名和文字、报错的话、开发身份的名字 */
const DEV_MARKERS = ['stp-dev-session', 'stp-dev-panel', 'stp-dev-', '开发会话', '开发用户', '开发示例', '仅开发模式可见', 'data-dev']
/* 原型里演示用的文字，正式产物里不应该有 */
const PROTO_MARKERS = ['原型导航', '返回原型入口', '高保真原型', '原型演示', '示例厂家', '示例企业', 'stp-proto-state']
/* mock 层和开发设置面板里才有的字符串：localStorage 的键、面板的类名和文字、报错和日志里的话 */
const MOCK_MARKERS = ['stp-mock', 'stp-devtools', 'data-devtools', '开发设置', 'mock 只能在开发模式下使用', '[mock]', '还没有 mock', '契约里没有这个接口', 'mock 模拟']
/* 原型示例数据里的企业名、人名、账号和 mock.js 里的变量名。mock 的示例数据直接读原型的脚本，
 * 所以只要这些出现在产物里，就说明示例数据被打进去了 */
const SAMPLE_MARKERS = ['东岳', '恒运', '周立明', '陈海峰', '林若彤', 'zhoulm', '华固', '苏州固联', '金江钢铁', '海川特钢', 'window.M', 'SQ_BASE', 'DATA_DATE']
/* 后端会话接口的地址（契约 sdp-biz-api 的 getSession）去掉 /api 以后的部分 */
const SESSION_PATH = '/biz/session'

function walk(dir) {
  const out = []
  for (const name of readdirSync(dir)) {
    const p = join(dir, name)
    if (statSync(p).isDirectory()) out.push(...walk(p))
    else out.push(p)
  }
  return out
}

const kb = (n) => (n / 1024).toFixed(1) + ' KB'
const problems = []

let files
try {
  files = walk(dist)
} catch {
  console.error(`找不到构建产物目录 ${dist}，请先运行 pnpm build`)
  process.exit(1)
}

const textFiles = files.filter((f) => /\.(js|css|html|json|map|txt)$/.test(f))
for (const f of textFiles) {
  const code = readFileSync(f, 'utf-8')
  for (const m of DEV_MARKERS) if (code.includes(m)) problems.push(`${relative(dist, f)} 里有开发会话的内容：${m}`)
  for (const m of PROTO_MARKERS) if (code.includes(m)) problems.push(`${relative(dist, f)} 里有原型演示用的文字：${m}`)
  for (const m of MOCK_MARKERS) if (code.includes(m)) problems.push(`${relative(dist, f)} 里有 mock 层或开发设置的内容：${m}`)
  for (const m of SAMPLE_MARKERS) if (code.includes(m)) problems.push(`${relative(dist, f)} 里有原型的示例数据：${m}`)
}
if (files.some((f) => f.endsWith('.map'))) problems.push('产物里有 source map 文件')

const indexHtml = readFileSync(join(dist, 'index.html'), 'utf-8')
const firstScreen = [
  ...Array.from(indexHtml.matchAll(/<script[^>]+src="([^"]+\.js)"/g)).map((m) => m[1]),
  ...Array.from(indexHtml.matchAll(/<link[^>]+rel="modulepreload"[^>]+href="([^"]+\.js)"/g)).map((m) => m[1]),
]
if (!firstScreen.length) problems.push('index.html 里没有找到入口脚本')

const sizeOf = (f) => {
  const buf = readFileSync(f)
  return { raw: buf.length, gzip: gzipSync(buf).length }
}
const sum = (list) => list.reduce((a, b) => ({ raw: a.raw + b.raw, gzip: a.gzip + b.gzip }), { raw: 0, gzip: 0 })

const first = sum(firstScreen.map((src) => sizeOf(join(dist, src.replace(/^\//, '')))))
const js = files.filter((f) => f.endsWith('.js'))
const css = files.filter((f) => f.endsWith('.css'))
const allJs = sum(js.map(sizeOf))
const allCss = sum(css.map(sizeOf))
const total = files.reduce((n, f) => n + statSync(f).size, 0)

if (firstScreen.length && !firstScreen.some((src) => readFileSync(join(dist, src.replace(/^\//, '')), 'utf-8').includes(SESSION_PATH))) {
  problems.push(`首屏脚本里没有后端会话接口的地址 ${SESSION_PATH}：生产构建的会话应当来自后端的会话接口`)
}

if (first.gzip > FIRST_SCREEN_LIMIT) problems.push(`首屏脚本压缩后 ${kb(first.gzip)}，超过 500 KB`)

/* 路由懒加载：39 个页面各有一个自己的脚本文件，不在首屏脚本里 */
const pageChunks = js.filter((f) => !firstScreen.some((src) => f.endsWith(src.replace(/^\//, ''))))
if (pageChunks.length < 39) problems.push(`按需加载的脚本只有 ${pageChunks.length} 个，少于 39 个页面，路由懒加载可能没有生效`)

console.log('构建产物：' + relative(root, dist) + '/')
console.log(`  文件数            ${files.length}（脚本 ${js.length}，样式 ${css.length}）`)
console.log(`  首屏脚本          ${firstScreen.length} 个文件，${kb(first.raw)}，压缩后 ${kb(first.gzip)}（上限 500 KB）`)
console.log(`  全部脚本          ${kb(allJs.raw)}，压缩后 ${kb(allJs.gzip)}`)
console.log(`  全部样式          ${kb(allCss.raw)}，压缩后 ${kb(allCss.gzip)}`)
console.log(`  产物合计          ${kb(total)}`)
console.log(`  按需加载的脚本    ${pageChunks.length} 个`)

if (problems.length) {
  console.error('\n产物检查没有通过：')
  for (const p of problems) console.error('  - ' + p)
  process.exit(1)
}
console.log('\n产物检查通过：不含开发会话，不含原型演示用的文字，不含 mock 和示例数据，会话来自后端接口，首屏脚本在预算内，页面按需加载。')
