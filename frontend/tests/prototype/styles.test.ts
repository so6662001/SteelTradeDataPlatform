/* 守卫性检查（c）：原型 app.css 里的 CSS 变量在工程里逐个存在且取值相同。
 * 工程里的 src/styles/app.css 是原型样式的搬运，这里除了逐个比对变量，还比对每一条样式规则。 */
import { describe, expect, it } from 'vitest'
import { readProto, readSrc } from '../helpers/prototype'

const proto = readProto('assets/css/app.css')
const mine = readSrc('src/styles/app.css')

/** 取出样式表里声明的全部 CSS 变量：[所在的选择器, 变量名, 取值] */
function cssVars(css: string): [string, string, string][] {
  const out: [string, string, string][] = []
  const noComment = css.replace(/\/\*[\s\S]*?\*\//g, '')
  const re = /([^{}]+)\{([^{}]*)\}/g
  for (let m = re.exec(noComment); m; m = re.exec(noComment)) {
    const selector = m[1].trim().replace(/\s+/g, ' ')
    for (const decl of m[2].split(';')) {
      const i = decl.indexOf(':')
      if (i < 0) continue
      const name = decl.slice(0, i).trim()
      if (name.startsWith('--')) out.push([selector, name, decl.slice(i + 1).trim().replace(/\s+/g, ' ')])
    }
  }
  return out
}

/** 取出全部规则：[选择器, 声明] */
function cssRules(css: string): [string, string][] {
  const noComment = css.replace(/\/\*[\s\S]*?\*\//g, '')
  const out: [string, string][] = []
  const re = /([^{}]+)\{([^{}]*)\}/g
  for (let m = re.exec(noComment); m; m = re.exec(noComment)) out.push([m[1].trim().replace(/\s+/g, ' '), m[2].trim().replace(/\s+/g, ' ')])
  return out
}

describe('样式与原型一致', () => {
  const protoVars = cssVars(proto)
  const mineVars = cssVars(mine)

  it('原型里确实有 CSS 变量（防止这项检查空跑）', () => {
    expect(protoVars.length).toBeGreaterThan(10)
    expect(protoVars.some(([sel]) => sel === ':root')).toBe(true)
  })

  it.each(protoVars.map(([sel, name, value]) => [name, sel, value]))('变量 %s（%s）存在且取值相同', (name, sel, value) => {
    const found = mineVars.find(([s, n]) => s === sel && n === name)
    expect(found, `工程里没有 ${sel} 下的 ${name}`).toBeDefined()
    expect(found![2]).toBe(value)
  })

  it('工程里没有多出来、也没有改过的变量', () => {
    expect(mineVars).toEqual(protoVars)
  })

  it('每一条样式规则都与原型相同，顺序也相同', () => {
    const a = cssRules(proto)
    const b = cssRules(mine)
    expect(a.length).toBeGreaterThan(100)
    expect(b).toEqual(a)
  })

  it('入口先引入 Element Plus 的样式，再引入搬运的样式，先后与原型页面一致', () => {
    const main = readSrc('src/main.ts')
    const ep = main.indexOf("import 'element-plus/dist/index.css'")
    const app = main.indexOf("import './styles/app.css'")
    expect(ep).toBeGreaterThanOrEqual(0)
    expect(app).toBeGreaterThan(ep)
    const page = readProto('upstream/dashboard.html')
    expect(page.indexOf('lib/element-plus.css')).toBeGreaterThanOrEqual(0)
    expect(page.indexOf('css/app.css')).toBeGreaterThan(page.indexOf('lib/element-plus.css'))
  })

  it('组件没有另写样式：单文件组件里没有 <style>，样式都来自搬运的 app.css', () => {
    const files = import.meta.glob('/src/components/*.vue', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
    expect(Object.keys(files)).toHaveLength(12)
    for (const [file, code] of Object.entries(files)) expect(code.includes('<style'), file).toBe(false)
  })
})
