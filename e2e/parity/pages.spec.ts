/* 三端外壳与原型的并排比对（OQ-026）。每个页面：同一个视口下打开原型的页面和工程的页面，
 *   1. 原样各截一张图（只截挑出来的几个页面，见 pairs.ts）；
 *   2. 量两边外壳上每个元素的位置、尺寸、文字和计算样式，逐项对比；
 *   3. 把已知的、有意的差异一条一条抹平（known-differences.ts），每抹平一条重新量一遍，看哪些差异是它造成的；
 *   4. 全部抹平以后还剩下的差异记为“没有解释的差异”；这时再把侧栏、页头、标题区、页脚四块按像素比一遍。
 * 每个页面的结果写成一个 JSON，由 report.spec.ts 汇总成差异清单。这里不判断好坏，只要量得出来就算通过。 */
import { mkdirSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type Locator, type Page } from '@playwright/test'
import { PARITY_OUT, PROTOTYPE_URL } from '../support/env'
import { PORTALS, devState, fullAccessRole, pageOf, pagePath, type DevState } from '../support/registry'
import { diffId, diffShell } from './diff'
import { KNOWN_DIFFERENCES, PROTO_ONLY_MENU_ITEM } from './known-differences'
import { measureShell, type Measured } from './measure'
import { PAIRS, pairName, type PairResult } from './pairs'

const REGIONS: [string, string][] = [
  ['侧栏', '.stp-side'],
  ['页头', '.stp-header'],
  ['标题区', '.stp-page-head'],
  ['页脚', '.stp-footer'],
]

async function settle(page: Page): Promise<void> {
  await page.evaluate(async () => {
    await document.fonts.ready
    await new Promise<void>((r) => requestAnimationFrame(() => requestAnimationFrame(() => r())))
  })
}

async function measure(page: Page): Promise<Measured[]> {
  await settle(page)
  return page.evaluate(measureShell)
}

/* 两张图按像素比。在一个空白页面里用画布比，不用另外装图像库 */
async function comparePixels(helper: Page, a: Buffer, b: Buffer): Promise<{ sizeA: string; sizeB: string; differing: number; clearly: number; maxDelta: number; total: number; box: string | null; diff: string | null }> {
  return helper.evaluate(
    async ([a64, b64]) => {
      const load = (src: string): Promise<HTMLImageElement> =>
        new Promise((resolve, reject) => {
          const img = new Image()
          img.onload = () => resolve(img)
          img.onerror = () => reject(new Error('图片读不出来'))
          img.src = 'data:image/png;base64,' + src
        })
      const [ia, ib] = await Promise.all([load(a64), load(b64)])
      const w = Math.max(ia.width, ib.width)
      const h = Math.max(ia.height, ib.height)
      const pixels = (img: HTMLImageElement): Uint8ClampedArray => {
        const c = document.createElement('canvas')
        c.width = w
        c.height = h
        const ctx = c.getContext('2d', { willReadFrequently: true })!
        ctx.drawImage(img, 0, 0)
        return ctx.getImageData(0, 0, w, h).data
      }
      const da = pixels(ia)
      const db = pixels(ib)
      const out = new ImageData(w, h)
      let differing = 0
      let clearly = 0
      let maxDelta = 0
      const box = { x1: w, y1: h, x2: -1, y2: -1 }
      for (let i = 0; i < da.length; i += 4) {
        const d = Math.max(Math.abs(da[i]! - db[i]!), Math.abs(da[i + 1]! - db[i + 1]!), Math.abs(da[i + 2]! - db[i + 2]!), Math.abs(da[i + 3]! - db[i + 3]!))
        if (d > 0) {
          differing++
          const x = (i / 4) % w
          const y = Math.floor(i / 4 / w)
          box.x1 = Math.min(box.x1, x)
          box.y1 = Math.min(box.y1, y)
          box.x2 = Math.max(box.x2, x)
          box.y2 = Math.max(box.y2, y)
        }
        if (d > 32) clearly++
        if (d > maxDelta) maxDelta = d
        /* 差异图：不同的地方标红，相同的地方把原图调淡 */
        if (d > 0) {
          out.data[i] = 229
          out.data[i + 1] = 72
          out.data[i + 2] = 77
        } else {
          const gray = 255 - Math.round((255 - (da[i]! + da[i + 1]! + da[i + 2]!) / 3) * 0.25)
          out.data[i] = out.data[i + 1] = out.data[i + 2] = gray
        }
        out.data[i + 3] = 255
      }
      let diff: string | null = null
      if (differing > 0) {
        const c = document.createElement('canvas')
        c.width = w
        c.height = h
        c.getContext('2d')!.putImageData(out, 0, 0)
        diff = c.toDataURL('image/png').split(',')[1] ?? null
      }
      return {
        sizeA: `${ia.width}×${ia.height}`,
        sizeB: `${ib.width}×${ib.height}`,
        differing,
        clearly,
        maxDelta,
        total: w * h,
        box: differing ? `x ${box.x1}–${box.x2}，y ${box.y1}–${box.y2}` : null,
        diff,
      }
    },
    [a.toString('base64'), b.toString('base64')] as const,
  )
}

/* 悬停打开下拉菜单，量里面的每一项。removeItem：量完以后把含这几个字的那一项去掉再量一遍（原型独有的演示入口） */
async function measureDropdown(page: Page, trigger: Locator, removeItem?: string): Promise<{ raw: Measured[]; stripped: Measured[] }> {
  await trigger.hover()
  const menu = page.locator('.el-popper:visible .el-dropdown-menu')
  await expect(menu).toBeVisible()
  /* 等弹出的动画走完，位置才是最终的 */
  await page.waitForTimeout(400)
  const result = await page.evaluate(async (remove) => {
    const PROPS = ['color', 'backgroundColor', 'fontSize', 'fontWeight', 'lineHeight', 'paddingTop', 'paddingRight', 'paddingBottom', 'paddingLeft', 'cursor', 'opacity', 'borderTopWidth', 'borderTopColor', 'marginTop'] as const
    type M = { key: string; text: string | null; rect: { x: number; y: number; w: number; h: number }; style: Record<string, string> }
    const visible = Array.from(document.querySelectorAll<HTMLElement>('.el-popper')).filter((p) => getComputedStyle(p).display !== 'none' && p.querySelector('.el-dropdown-menu'))
    const popper = visible[visible.length - 1]
    if (!popper) return { raw: [], stripped: [] }
    const round = (n: number): number => Math.round(n * 100) / 100
    const one = (key: string, el: Element, withText: boolean): M => {
      const r = el.getBoundingClientRect()
      const cs = getComputedStyle(el)
      const style: Record<string, string> = {}
      for (const p of PROPS) style[p] = cs[p]
      return { key, text: withText ? (el.textContent || '').replace(/\s+/g, ' ').trim() : null, rect: { x: round(r.x), y: round(r.y), w: round(r.width), h: round(r.height) }, style }
    }
    const all = (): M[] => {
      const out = [one('下拉框', popper, false)]
      popper.querySelectorAll('.el-dropdown-menu__item').forEach((it) => {
        const text = (it.textContent || '').replace(/\s+/g, ' ').trim()
        const m = one(`下拉项[${text}]`, it, true)
        m.style['不可点'] = String(it.classList.contains('is-disabled'))
        m.style['上面有分隔线'] = String(it.previousElementSibling?.getAttribute('role') === 'separator')
        out.push(m)
      })
      popper.querySelectorAll('[role="separator"]').forEach((sep, i) => out.push(one(`分隔线[${i + 1}]`, sep, false)))
      return out
    }
    const raw = all()
    if (!remove) return { raw, stripped: raw }
    popper.querySelectorAll('.el-dropdown-menu__item').forEach((it) => {
      if (!(it.textContent || '').includes(remove)) return
      /* 这一项上面的分隔线是单独的一个元素，跟着它一起去掉 */
      const before = it.previousElementSibling
      if (before?.getAttribute('role') === 'separator') before.remove()
      it.remove()
    })
    await new Promise<void>((r) => requestAnimationFrame(() => requestAnimationFrame(() => r())))
    return { raw, stripped: all() }
  }, removeItem ?? null)
  /* 把鼠标移开，让下拉收起来，不影响后面的测量 */
  await page.mouse.move(700, 600)
  await expect(menu).toBeHidden()
  return result
}

mkdirSync(join(PARITY_OUT, 'data'), { recursive: true })

for (const pair of PAIRS) {
  const page_ = pageOf(pair.portal, pair.key)
  const name = pairName(pair)

  test(`${PORTALS[pair.portal].name} · ${page_.title}${pair.variant === 'locked' ? '（没有厂家资格）' : ''}`, async ({ context, page: project, browser }) => {
    test.setTimeout(90_000)
    const locked = pair.variant === 'locked'

    /* ---- 工程：能进全部页面的角色，价格闸口打开（量价视图的菜单才出现，两边的菜单才一样多） */
    const state: DevState = devState({
      portal: pair.portal,
      role: fullAccessRole(pair.portal),
      priceGateOpen: true,
      hasSteelQual: true,
      qualStatus: locked ? 'none' : 'ok',
    })
    await project.addInitScript(
      ([s, portal]) => {
        window.localStorage.setItem('stp-dev-session', s)
        /* 做出来的页面走前端的 mock；有的 mock 按“谁在调”回答，mock 的会话要和开发会话是同一个端 */
        window.localStorage.setItem('stp-mock-session', JSON.stringify({ loggedIn: true, portal }))
      },
      [JSON.stringify(state), pair.portal] as const,
    )
    const projectPath = pagePath(pair.portal, pair.key)
    await project.goto(projectPath, { waitUntil: 'networkidle' })
    await expect(project.locator('.stp-shell')).toBeVisible()
    /* 只在开发模式出现的面板，生产构建里没有，比对时隐藏：右下角的“开发会话”（#stp-dev-session），
     * 以及 T-M0-08 加的左下角的“开发设置”（#stp-devtools，它正好压在侧栏上）。两个都挂在 body 下，标识都以 stp-dev 开头 */
    await project.addStyleTag({ content: 'body > [id^="stp-dev"] { display: none !important; }' })

    /* ---- 原型：同样把价格闸口打开；原型的状态可以写在地址的 # 后面 */
    const proto = await context.newPage()
    const protoState = ['gate:open', ...(locked ? ['qual:none'] : [])].join(',')
    const protoUrl = `${PROTOTYPE_URL}/${pair.portal}/${pair.key}.html#s=${protoState}`
    await proto.goto(protoUrl, { waitUntil: 'networkidle' })
    await expect(proto.locator('.stp-shell')).toBeVisible()

    /* ---- 1. 原样截图 */
    let screenshots: PairResult['screenshots'] = null
    if (pair.screenshot) {
      await settle(proto)
      await settle(project)
      screenshots = { proto: `screenshots/${name}.prototype.png`, project: `screenshots/${name}.project.png` }
      await proto.screenshot({ path: join(PARITY_OUT, screenshots.proto), animations: 'disabled' })
      await project.screenshot({ path: join(PARITY_OUT, screenshots.project), animations: 'disabled' })
    }

    /* ---- 2. 原样量一遍 */
    const m0 = { proto: await measure(proto), project: await measure(project) }
    const first = diffShell(m0.proto, m0.project)
    const original = new Map(first.diffs.map((d) => [diffId(d), d]))
    const explained = new Map<string, string>()

    /* ---- 3. 一条一条抹平已知的差异，看每一条解释了哪些 */
    let current = first.diffs
    for (const known of KNOWN_DIFFERENCES) {
      if (known.lockedOnly && !locked) continue
      await known.apply(proto, project)
      const next = diffShell(await measure(proto), await measure(project)).diffs
      const still = new Set(next.map(diffId))
      for (const d of current) {
        const id = diffId(d)
        if (!still.has(id) && original.has(id) && !explained.has(id)) explained.set(id, known.id)
      }
      current = next
    }
    const remaining = new Set(current.map(diffId))
    const diffs = [...original.values()].map((d) => ({ ...d, step: remaining.has(diffId(d)) ? null : explained.get(diffId(d))! }))
    const late = current.filter((d) => !original.has(diffId(d)))

    /* ---- 4. 抹平以后：四块区域按像素比 */
    const helper = await context.newPage()
    const pixels: PairResult['pixels'] = []
    const regions = [...REGIONS, ...(locked ? ([['拦截卡片', '.stp-content > .card']] as [string, string][]) : [])]
    for (const [region, selector] of regions) {
      const a = await proto.locator(selector).first().screenshot({ animations: 'disabled' })
      const b = await project.locator(selector).first().screenshot({ animations: 'disabled' })
      const r = await comparePixels(helper, a, b)
      let diffImage: string | null = null
      /* 上一次运行留下的差异图先删掉，免得这一次没有差异了图还在 */
      rmSync(join(PARITY_OUT, `pixel-diff/${name}.${region}.png`), { force: true })
      if (r.diff) {
        mkdirSync(join(PARITY_OUT, 'pixel-diff'), { recursive: true })
        diffImage = `pixel-diff/${name}.${region}.png`
        writeFileSync(join(PARITY_OUT, diffImage), Buffer.from(r.diff, 'base64'))
      }
      pixels.push({ region, protoSize: r.sizeA, projectSize: r.sizeB, differing: r.differing, clearlyDiffering: r.clearly, maxDelta: r.maxDelta, total: r.total, box: r.box, diffImage })
    }
    await helper.close()

    /* ---- 5. 只在截图的页面上做：鼠标悬停在一个菜单项上的样子、两个下拉菜单 */
    let hover: PairResult['hover'] = null
    const dropdowns: PairResult['dropdowns'] = []
    if (pair.screenshot && !locked) {
      const items = PORTALS[pair.portal].menu.flatMap((g) => g.items)
      const target = items.find((m) => m.key !== pair.key && !m.gate)!
      const itemOf = (p: Page): Locator => p.locator('.stp-side .stp-menu-item').filter({ has: p.locator(`span:text-is("${target.title}")`) })
      await itemOf(proto).hover()
      await itemOf(project).hover()
      /* 悬停的底色有过渡，等它走完 */
      await proto.waitForTimeout(400)
      await project.waitForTimeout(400)
      const before = new Set(current.map(diffId))
      const hovered = { proto: await measure(proto), project: await measure(project) }
      hover = {
        item: target.title,
        diffs: diffShell(hovered.proto, hovered.project).diffs.filter((d) => !before.has(diffId(d))),
      }
      /* 悬停确实生效了才算比过：两边这个菜单项的底色都不再是透明的 */
      for (const m of [hovered.proto, hovered.project]) {
        const bg = m.find((x) => x.key === `侧栏/菜单项[${target.title}]`)?.style.backgroundColor
        expect(bg, `悬停在“${target.title}”上以后的底色`).not.toBe('rgba(0, 0, 0, 0)')
      }
      await proto.mouse.move(700, 600)
      await project.mouse.move(700, 600)

      for (const [label, selector] of [
        ['切换身份', '.stp-header .stp-header-tool:has-text("切换身份")'],
        ['用户菜单', '.stp-header .stp-user'],
      ] as const) {
        const a = await measureDropdown(proto, proto.locator(selector), PROTO_ONLY_MENU_ITEM)
        const b = await measureDropdown(project, project.locator(selector))
        dropdowns.push({
          name: label,
          proto: a.raw.filter((m) => m.text !== null).map((m) => m.text!),
          project: b.raw.filter((m) => m.text !== null).map((m) => m.text!),
          diffs: diffShell(a.raw, b.raw).diffs,
          remaining: diffShell(a.stripped, b.stripped).diffs,
        })
      }
    }

    const result: PairResult = {
      name,
      browser: `${browser.browserType().name()} ${browser.version()}`,
      viewport: project.viewportSize()!,
      portal: pair.portal,
      key: pair.key,
      title: page_.title,
      variant: pair.variant,
      protoUrl: protoUrl.replace(PROTOTYPE_URL, 'docs/prototype'),
      projectPath: locked ? `/upstream/locked/${pair.key}` : projectPath,
      screenshots,
      elements: { proto: m0.proto.length, project: m0.project.length },
      styleProps: Math.max(...m0.project.map((m) => Object.keys(m.style).length)),
      compared: first.compared,
      diffs,
      late,
      hover,
      dropdowns,
      pixels,
    }
    writeFileSync(join(PARITY_OUT, 'data', `${name}.json`), JSON.stringify(result, null, 1) + '\n')

    /* 量得出来才算数：两边都要量到侧栏、页头、标题、页脚 */
    for (const m of [m0.proto, m0.project]) {
      const keys = new Set(m.map((x) => x.key))
      for (const need of ['侧栏', '页头', '标题区/标题', '页脚', '侧栏/当前项']) expect(keys.has(need), `量到了“${need}”`).toBe(true)
    }
  })
}
