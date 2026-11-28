/* 守卫性检查（b）：原型的 40 个页面每个都有对应的路由。
 * 直接列出 docs/prototype 下的全部 HTML，读每个页面里 <app-layout> 的写法（端、页面标识、标题、是否带水印），
 * 与路由表逐个比对；再读 PRD 07 各页面的“原型：”一行，核对页面编号。 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { PAGES } from '@/config/pages'
import { PORTAL_ROLES } from '@/config/roles'
import { pageRoutes, routes, viewKeys } from '@/router/routes'
import { FRONTEND_DIR, protoHtmlFiles, protoPageTag } from '../helpers/prototype'

const files = protoHtmlFiles()
const pageFiles = files.filter((f) => f !== 'index.html')

describe('原型的 40 个页面都有路由', () => {
  it('原型一共 40 个页面：39 个业务页面（上游 11、下游 13、运营 15）和 1 个导航页 index.html', () => {
    expect(files).toHaveLength(40)
    expect(files).toContain('index.html')
    expect(pageFiles).toHaveLength(39)
    const count = (dir: string): number => pageFiles.filter((f) => f.startsWith(dir + '/')).length
    expect([count('upstream'), count('downstream'), count('admin')]).toEqual([11, 13, 15])
  })

  it.each(pageFiles.map((f) => [f]))('%s 有路由，路径、标题、所属端、是否带水印与原型一致', (file) => {
    const tag = protoPageTag(file)
    expect(tag, '页面里没有 <app-layout>').not.toBeNull()
    const t = tag!
    expect(`${t.portal}/${t.active}.html`).toBe(file)
    const route = routes.find((r) => r.path === `/${t.portal}/${t.active}`)
    expect(route, '没有对应的路由').toBeDefined()
    const meta = route!.meta!
    expect(route!.name).toBe(`${t.portal}-${t.active}`)
    expect(meta.portal).toBe(t.portal)
    expect(meta.key).toBe(t.active)
    expect(meta.title).toBe(t.title)
    expect(meta.proto).toBe(file)
    expect(!!meta.watermark).toBe(t.watermark)
    expect(meta.pageId).toMatch(/^PG-[UDO]\d{2}$/)
  })

  it('index.html 是原型自己的导航页，不是产品页面：对应入口路由 /，按会话转到所在端的首页', () => {
    expect(protoPageTag('index.html')).toBeNull()
    const entry = routes.find((r) => r.path === '/')
    expect(entry).toBeDefined()
    expect(entry!.meta).toMatchObject({ entry: true, proto: 'index.html' })
  })

  it('路由不多：除了系统页面，每个页面路由都对应一个原型文件', () => {
    expect(pageRoutes).toHaveLength(39)
    expect(pageRoutes.map((r) => r.meta!.proto as string).sort()).toEqual(pageFiles)
    const system = routes.filter((r) => !pageRoutes.includes(r)).map((r) => r.path)
    expect(system.sort()).toEqual(['/', '/403', '/:pathMatch(.*)*', '/admin', '/downstream', '/login', '/upstream', '/upstream/locked/:page'].sort())
  })

  it('三端入口 /upstream、/downstream、/admin 各有路由', () => {
    for (const portal of ['upstream', 'downstream', 'admin']) {
      const r = routes.find((x) => x.path === '/' + portal)
      expect(r?.meta).toMatchObject({ portal, entry: true })
    }
  })

  it('页面编号与 PRD 07 一致：每个编号的“原型：”一行就是这个页面的原型文件', () => {
    const prd = readFileSync(resolve(FRONTEND_DIR, '../docs/prd/07-page-specs.md'), 'utf-8')
    const map = new Map<string, string>()
    const re = /^### (PG-[UDO]\d{2}) [^\n]*\n(?:\s*\n)*原型：`([\w/-]+\.html)`/gm
    for (let m = re.exec(prd); m; m = re.exec(prd)) map.set(m[1], m[2])
    expect(map.size).toBe(39)
    for (const p of PAGES) expect(map.get(p.pageId), p.pageId).toBe(`${p.portal}/${p.key}.html`)
    expect(new Set(PAGES.map((p) => p.pageId)).size).toBe(39)
  })

  it('每个页面都登记了能进入的角色，而且都是所属端的角色', () => {
    for (const p of PAGES) {
      expect(p.roles.length, p.pageId).toBeGreaterThan(0)
      for (const r of p.roles) expect(PORTAL_ROLES[p.portal], `${p.pageId} ${r}`).toContain(r)
    }
  })

  it('每个页面有自己的视图文件，按路由懒加载', async () => {
    expect([...viewKeys].sort()).toEqual(PAGES.map((p) => `${p.portal}/${p.key}`).sort())
    for (const r of routes) {
      if (r.meta?.entry) continue
      expect(typeof r.component, r.path).toBe('function')
    }
    /* 懒加载的函数真的能取到组件 */
    const sample = pageRoutes.filter((r) => ['/upstream/dashboard', '/downstream/home', '/admin/workbench'].includes(r.path))
    expect(sample).toHaveLength(3)
    for (const r of sample) {
      const mod = await (r.component as () => Promise<{ default: unknown }>)()
      expect(mod.default).toBeTruthy()
    }
  })

  it('入口文件没有静态引入任何页面：页面只通过路由懒加载', () => {
    const main = readFileSync(resolve(FRONTEND_DIR, 'src/main.ts'), 'utf-8')
    const router = readFileSync(resolve(FRONTEND_DIR, 'src/router/routes.ts'), 'utf-8')
    expect(main).not.toMatch(/from ['"]\.\/views\//)
    expect(router).not.toMatch(/^import .* from ['"]@\/views\//m)
    expect(router).toContain("import.meta.glob<{ default: Component }>('../views/{upstream,downstream,admin}/*.vue')")
    expect(router).not.toContain('eager: true')
  })
})
