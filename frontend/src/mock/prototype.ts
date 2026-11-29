/* 取原型里的示例数据。
 * mock 的示例数据不另外抄一份：这里把原型的两个脚本（docs/prototype/assets/js/mock.js 和 app.js）原样读进来执行一遍，
 * 取到原型页面用的同一份数据（window.M）和示例身份（window.STP）。原型改了，这里拿到的跟着变。
 * 原型文件只读不改。脚本在一个隔离的环境里执行：给它的 window、localStorage、location 都是假的，
 * 碰不到真正的页面；Vue 只给了它用到的 reactive（原样返回）。
 *
 * 只在开发模式和测试里用；生产构建里没有这个文件（scripts/check-dist.mjs 会查示例数据有没有混进产物）。 */
import appJs from '../../../docs/prototype/assets/js/app.js?raw'
import mockJs from '../../../docs/prototype/assets/js/mock.js?raw'
import { assertDev } from './dev-only'

interface PrototypeGlobals {
  /** 原型的示例数据和取数函数（mock.js 里的 window.M） */
  M: Record<string, unknown>
  /** 原型的公共框架（app.js 里的 window.STP）：示例身份、原型状态的默认值、披露参数等 */
  STP: Record<string, unknown>
}

let loaded: PrototypeGlobals | null = null

function load(): PrototypeGlobals {
  const win: Record<string, unknown> = {}
  const noStorage = { getItem: () => null, setItem: () => undefined, removeItem: () => undefined }
  const vue = {
    reactive: <T>(x: T): T => x,
    createApp: () => {
      throw new Error('这里只取原型的数据，不渲染原型的页面')
    },
  }
  const location = { hash: '', pathname: '/', search: '', href: '/' }
  const doc = { addEventListener: () => undefined }
  const history = { replaceState: () => undefined }
  /* 原型的脚本是给浏览器用的普通脚本，只能这样执行；内容来自仓库里的文件，不是外来输入 */
  new Function('window', mockJs)(win)
  new Function('window', 'Vue', 'localStorage', 'location', 'document', 'history', appJs)(win, vue, noStorage, location, doc, history)
  if (!win.M || !win.STP) throw new Error('原型脚本执行后没有得到 window.M 或 window.STP，原型的结构可能变了')
  return { M: win.M as Record<string, unknown>, STP: win.STP as Record<string, unknown> }
}

export function prototypeGlobals(): PrototypeGlobals {
  assertDev()
  return (loaded ??= load())
}

/**
 * 按路径取原型里的一项，例如 proto<number>('M.KPI.sales')、proto<string>('STP.PORTALS.upstream.org')。
 * 取到的可以是数据，也可以是原型的取数函数。路径上哪一段不存在就报错，免得原型改了名字而 mock 悄悄拿到 undefined。
 */
export function proto<T>(path: string): T {
  let cur: unknown = prototypeGlobals()
  for (const seg of path.split('.')) {
    if (cur === null || typeof cur !== 'object' || !(seg in cur)) throw new Error(`原型里没有 ${path}（找不到 ${seg}）`)
    cur = (cur as Record<string, unknown>)[seg]
  }
  return cur as T
}

/** 在原型 app.js 的源码里找一段文字，取第一个括号里的内容。只用于那些写在模板里、没有放进数据的示例值 */
export function protoSourceMatch(pattern: RegExp): string[] | null {
  assertDev()
  const m = pattern.exec(appJs)
  return m ? m.slice(1) : null
}
