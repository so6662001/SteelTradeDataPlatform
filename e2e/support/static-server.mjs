/* 只读的静态文件服务，给并排比对用来打开原型（docs/prototype/）。
 * 只响应 GET 和 HEAD，只绑 127.0.0.1，不出目录，不列目录，不写任何文件。
 * 用法：node support/static-server.mjs <目录> <端口> */
import { createReadStream, statSync } from 'node:fs'
import { createServer } from 'node:http'
import { extname, resolve, sep } from 'node:path'

const root = resolve(process.argv[2] || '.')
const port = Number(process.argv[3] || 5190)

const TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
}

function send(res, status, text) {
  res.writeHead(status, { 'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store' })
  res.end(text)
}

const server = createServer((req, res) => {
  if (req.method !== 'GET' && req.method !== 'HEAD') return send(res, 405, '只读')
  let pathname
  try {
    pathname = decodeURIComponent(new URL(req.url, 'http://x').pathname)
  } catch {
    return send(res, 400, '地址不合法')
  }
  if (pathname.endsWith('/')) pathname += 'index.html'
  const file = resolve(root, '.' + pathname)
  if (file !== root && !file.startsWith(root + sep)) return send(res, 403, '不在目录内')
  let stat
  try {
    stat = statSync(file)
  } catch {
    return send(res, 404, '没有这个文件')
  }
  if (!stat.isFile()) return send(res, 404, '没有这个文件')
  res.writeHead(200, {
    'Content-Type': TYPES[extname(file).toLowerCase()] || 'application/octet-stream',
    'Content-Length': stat.size,
    'Cache-Control': 'no-store',
  })
  if (req.method === 'HEAD') return res.end()
  createReadStream(file).pipe(res)
})

server.listen(port, '127.0.0.1', () => {
  console.log(`静态服务：http://127.0.0.1:${port}/ → ${root}（只读）`)
})
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => server.close(() => process.exit(0)))
