/* 把原型装进测试环境，用来逐项对照。
 * 原型的脚本是给浏览器用的普通脚本：先后载入原型自带的 Vue、Element Plus、图标、模拟数据（mock.js）和公共框架（app.js），
 * 之后就能用 window.STP、window.M 读原型的菜单定义、工具函数，也能用 STP.mount 把原型的组件真的渲染出来，
 * 再与工程里的组件渲染结果比较。原型文件只读不改；模拟数据只在测试里当作输入，不进工程代码。 */
import { readFileSync, readdirSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
export const FRONTEND_DIR = resolve(HERE, '../..')
export const PROTO_DIR = resolve(FRONTEND_DIR, '../docs/prototype')

export function readProto(file: string): string {
  return readFileSync(join(PROTO_DIR, file), 'utf-8')
}

export function readSrc(file: string): string {
  return readFileSync(join(FRONTEND_DIR, file), 'utf-8')
}

export interface ProtoMenuItem {
  key: string
  title: string
  icon: string
  gate?: boolean
  free?: boolean
  phase?: string
}

export interface ProtoPortal {
  name: string
  color: string
  home: string
  menu: { group: string; items: ProtoMenuItem[] }[]
}

/* eslint-disable @typescript-eslint/no-explicit-any */
export interface Proto {
  STP: {
    PORTALS: Record<string, ProtoPortal>
    mount: (opts: Record<string, unknown>) => any
    state: Record<string, string>
    setState: (k: string, v: string) => void
    setScope: (eff: unknown[]) => void
    scope: any
    chart: Record<string, any>
    [k: string]: any
  }
  M: Record<string, any>
  Vue: { nextTick: () => Promise<void>; [k: string]: any }
  ElementPlus: Record<string, any>
}
/* eslint-enable @typescript-eslint/no-explicit-any */

const SCRIPTS = [
  'assets/lib/vue.global.prod.js',
  'assets/lib/element-plus.full.min.js',
  'assets/lib/element-plus-zh-cn.min.js',
  'assets/lib/element-plus-icons.iife.min.js',
  'assets/js/mock.js',
  'assets/js/app.js',
]

let proto: Proto | null = null
let loadedVariant: ProtoVariant = 'default'

/** 原型模拟数据的三种配置。
 * default：原型现在的样子，管材、板材不分段；
 * banded：把“管材、板材不分段”的开关关掉，焊管开放壁厚取值、热轧卷板开放厚度和宽度取值；
 * banded-noval：分段，并且焊管不开放壁厚取值（走“规格 × 壁厚段”逐列判定的那种表）。
 * 后两种只改内存里的脚本文本，不改原型文件；用来走到维度表里分段配置下才有的几种表。
 * 配置在载入时就定了，载入后改不回来，所以一个测试文件里只能用一种。 */
export type ProtoVariant = 'default' | 'banded' | 'banded-noval'

const MOCK_PATCHES: Record<ProtoVariant, [string, string][]> = {
  default: [],
  banded: [["flat: ['管材', '板材'],", 'flat: [],']],
  'banded-noval': [
    ["flat: ['管材', '板材'],", 'flat: [],'],
    ["valueOpen: { 热轧卷板: ['厚度', '宽度'], 焊管: ['壁厚'] },", "valueOpen: { 热轧卷板: ['厚度', '宽度'] },"],
  ],
}

export function loadPrototype(variant: ProtoVariant = 'default'): Proto {
  if (proto && variant !== loadedVariant) throw new Error('原型已经按另一种配置载入，同一个测试文件里不能混用')
  if (!proto) {
    /* 间接调用 eval，让脚本像在页面里一样在全局作用域执行 */
    const run = eval
    for (const file of SCRIPTS) {
      let code = readProto(file)
      if (file.endsWith('mock.js')) {
        for (const [from, to] of MOCK_PATCHES[variant]) {
          if (!code.includes(from)) throw new Error('原型 mock.js 里找不到这个开关：' + from)
          code = code.replace(from, to)
        }
      }
      /* 图标库的脚本以 "use strict" 开头，严格模式下 eval 里的 var 不会成为全局变量，这里补一句挂到全局 */
      const tail = file.includes('icons') ? '\n;globalThis.ElementPlusIconsVue = ElementPlusIconsVue;' : ''
      run(code + tail + '\n//# sourceURL=prototype/' + file)
    }
    const g = globalThis as unknown as Proto
    proto = { STP: g.STP, M: g.M, Vue: g.Vue, ElementPlus: g.ElementPlus }
    loadedVariant = variant
  }
  return proto
}

/** 用原型的 STP.mount 渲染一段模板，返回渲染出来的 HTML */
export async function renderProto(template: string, data: Record<string, unknown> = {}): Promise<{ html: string; el: HTMLElement; vm: unknown }> {
  const { STP, Vue } = proto ?? loadPrototype()
  document.getElementById('app')?.remove()
  const el = document.createElement('div')
  el.id = 'app'
  document.body.appendChild(el)
  const vm = STP.mount({ template, data: () => data })
  await Vue.nextTick()
  await Vue.nextTick()
  return { html: el.innerHTML, el, vm }
}

const VOID_TAGS = new Set(['area', 'base', 'br', 'col', 'embed', 'hr', 'img', 'input', 'link', 'meta', 'source', 'track', 'wbr'])
const escapeText = (t: string): string => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
const escapeAttr = (t: string): string => t.replace(/&/g, '&amp;').replace(/"/g, '&quot;')

function serialize(node: Node): string {
  if (node.nodeType === 3) {
    const text = (node.textContent ?? '').replace(/\s+/g, ' ')
    return text === ' ' ? '' : escapeText(text)
  }
  if (node.nodeType !== 1) return ''
  const el = node as Element
  const tag = el.localName
  const attrs = Array.from(el.attributes)
    .filter((a) => a.name !== 'data-v-app')
    .map((a) => [a.name, a.value.replace(/el-id-\d+-\d+/g, 'el-id')] as const)
    .sort((x, y) => (x[0] < y[0] ? -1 : x[0] > y[0] ? 1 : 0))
    .map(([k, v]) => ` ${k}="${escapeAttr(v)}"`)
    .join('')
  if (VOID_TAGS.has(tag)) return `<${tag}${attrs}>`
  return `<${tag}${attrs}>${Array.from(el.childNodes).map(serialize).join('')}</${tag}>`
}

/** 把渲染结果整理成可以比较的样子：按节点重新写出来，属性按名称排序（两边的 Vue 写属性的先后可能不同），
 * 去掉 Vue 的占位注释、框架自动生成的编号、标签之间无意义的空白。标签、类名、属性值、文字都原样保留。 */
export function normalizeHtml(html: string): string {
  const box = document.createElement('template')
  box.innerHTML = html
  return Array.from(box.content.childNodes).map(serialize).join('').trim()
}

/** 原型目录下的全部页面文件，相对 docs/prototype/，例如 upstream/dashboard.html */
export function protoHtmlFiles(): string[] {
  const out: string[] = []
  for (const name of readdirSync(PROTO_DIR, { withFileTypes: true })) {
    if (name.isFile() && name.name.endsWith('.html')) out.push(name.name)
    if (name.isDirectory() && name.name !== 'assets') {
      for (const f of readdirSync(join(PROTO_DIR, name.name))) if (f.endsWith('.html')) out.push(name.name + '/' + f)
    }
  }
  return out.sort()
}

export interface ProtoPageTag {
  file: string
  portal: string
  active: string
  title: string
  watermark: boolean
}

/** 读某个原型页面里 <app-layout …> 的写法 */
export function protoPageTag(file: string): ProtoPageTag | null {
  const m = /<app-layout\b([^>]*)>/.exec(readProto(file))
  if (!m) return null
  const attrs = m[1]
  const attr = (name: string): string => new RegExp('(?:^|\\s)' + name + '="([^"]*)"').exec(attrs)?.[1] ?? ''
  return { file, portal: attr('portal'), active: attr('active'), title: attr('title'), watermark: /(?:^|\s)watermark(?=\s|$)/.test(attrs) }
}
