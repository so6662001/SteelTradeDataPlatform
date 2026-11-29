/* 把 pages.spec.ts 逐页量出来的结果汇总成差异清单（shell-parity.md、shell-parity.json），并把关：
 * 全部抹平以后还剩下的差异，必须和 open-differences.ts 里登记的一模一样，多一条、少一条都不通过。 */
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test } from '@playwright/test'
import { PARITY_OUT } from '../support/env'
import { PORTALS, PORTAL_KEYS } from '../support/registry'
import { RECT_TOLERANCE, type Diff } from './diff'
import { KNOWN_DIFFERENCES, NOT_MEASURED, PROTO_ONLY_MENU_ITEM } from './known-differences'
import { OPEN_DIFFERENCES, openId } from './open-differences'
import { PAIRS, pairName, type PairResult } from './pairs'

interface Unexplained {
  page: string
  where: string
  key: string
  prop: string
  proto: string
  project: string
}

const cell = (v: string, max = 90): string => {
  const s = v.length > max ? v.slice(0, max) + '…' : v
  return s.replace(/\|/g, '\\|').replace(/\n/g, ' ') || '（空）'
}

const pageLabel = (r: PairResult): string => `${PORTALS[r.portal].name} · ${r.title}${r.variant === 'locked' ? '（没有厂家资格）' : ''}`

function load(): PairResult[] {
  return PAIRS.map((p) => {
    const file = join(PARITY_OUT, 'data', `${pairName(p)}.json`)
    if (!existsSync(file)) throw new Error(`没有 ${file}：这个页面还没有量过，先跑 pages.spec.ts（pnpm parity 会自动先跑）`)
    return JSON.parse(readFileSync(file, 'utf8')) as PairResult
  })
}

function collectUnexplained(results: PairResult[]): Unexplained[] {
  const out: Unexplained[] = []
  for (const r of results) {
    const push = (where: string, d: Diff): void => void out.push({ page: r.name, where, key: d.key, prop: d.prop, proto: d.proto, project: d.project })
    for (const d of r.diffs) if (d.step === null) push('外壳', d)
    for (const d of r.late) push('外壳', d)
    for (const d of r.hover?.diffs ?? []) push('悬停', d)
    for (const dd of r.dropdowns) for (const d of dd.remaining) push(`下拉：${dd.name}`, d)
    for (const p of r.pixels) {
      if (p.protoSize !== p.projectSize) push('像素', { key: p.region, prop: '截图尺寸', proto: p.protoSize, project: p.projectSize })
      else if (p.clearlyDiffering > 0) push('像素', { key: p.region, prop: '明显不同的像素数', proto: '0', project: String(p.clearlyDiffering) })
    }
  }
  return out
}

function render(results: PairResult[], unexplained: Unexplained[]): string {
  const lines: string[] = []
  const w = (...s: string[]): void => void lines.push(...s)
  const first = results[0]!
  const shots = results.filter((r) => r.screenshots)
  const totalCompared = results.reduce((n, r) => n + r.compared, 0)
  const totalDiffs = results.reduce((n, r) => n + r.diffs.length, 0)
  const explainedTotal = results.reduce((n, r) => n + r.diffs.filter((d) => d.step !== null).length, 0)
  const shellLeft = unexplained.filter((u) => u.where === '外壳').length
  const openIds = new Set(OPEN_DIFFERENCES.map(openId))

  w('# 三端外壳与原型的并排比对', '')
  w('这份清单是 `e2e/parity/` 里的比对程序生成的，不是手写的。重新生成：在 `e2e/` 下运行 `pnpm parity`（见 `e2e/README.md`）。', '')
  w(`- 浏览器：${first.browser}；视口：${first.viewport.width}×${first.viewport.height}`)
  w(`- 比了 ${results.length} 对页面：三个端登记的全部 ${results.filter((r) => r.variant === 'normal').length} 个页面，加上“上游没有厂家资格”时的 ${results.filter((r) => r.variant === 'locked').length} 个页面`)
  w(`- 逐项对比 ${totalCompared} 项（元素是否存在、文字、位置、宽高、每个元素 ${first.styleProps} 个计算样式），原样比有 ${totalDiffs} 项不同`)
  w(`- 其中 ${explainedTotal} 项由下面“清单一”里 ${KNOWN_DIFFERENCES.length} 条已知的、有意的差异造成`)
  w(`- 把已知的差异全部抹平以后还剩 **${shellLeft} 项**不同，加上悬停、下拉菜单、像素比对里的，一共 **${unexplained.length} 项没有解释的差异**，见“清单二”`)
  w('')

  w('## 怎么比的', '')
  w('1. 用同一个浏览器、同一个视口，分别打开原型的页面（`docs/prototype/<端>/<页面>.html`，由一个只读的静态服务提供）和工程的页面（前端开发服务器）。')
  w('   工程用开发会话登录成这个端里能进全部页面的角色；两边都把价格闸口打开（量价视图的菜单才会出现）。工程里只在开发模式出现的面板（“开发会话”“开发设置”）隐藏。')
  w('2. 原样各截一张图（每个端取首页、菜单最后一项、菜单名称最长的一项，再加资格拦截的一对）。')
  w('3. 在两个页面里用同一段程序量外壳上的每个元素：侧栏、标志、端名称、每个分组标题、每个菜单项（连同图标、名称、分期角标、锁）、当前项、页头、面包屑的每一段、')
  w('   页头右边的每一项、消息铃铛、用户区、内容区、水印、标题区、标题、页脚，资格拦截时再加拦截卡片里的每一样。每个元素取位置、宽高、文字和计算样式')
  w(`   （颜色、背景、字体、字号、字重、行高、内外边距、边框、圆角、排列方式、阴影、透明度、鼠标样式等）。位置和宽高相差超过 ${RECT_TOLERANCE} 像素算不同，样式和文字要求完全相同。`)
  w('4. 把“清单一”里的差异按顺序一条一条抹平（只改浏览器里的画面，不改文件），每抹平一条重新量一遍，这一步里消失的差异记在这一条名下。')
  w('5. 全部抹平以后还不同的，记进“清单二”。这时再把侧栏、页头、标题区、页脚（和拦截卡片）各截一张图，按像素比。')
  w('6. 在截图的那几个页面上，再比鼠标悬停在菜单项上的样子，以及“切换身份”和用户区两个下拉菜单。')
  w('')
  w('没有比的：页面内容（工程现在是占位视图）、窄屏下的样子（只比了一个视口）、动画的过程、键盘操作、别的浏览器。')
  w('')

  w('## 截图对照', '')
  w('原样截的图，没有做任何抹平。文件在 `screenshots/` 下。', '')
  w('| 页面 | 原型 | 工程 |', '| --- | --- | --- |')
  for (const r of shots) w(`| ${pageLabel(r)} | ![原型](${r.screenshots!.proto}) | ![工程](${r.screenshots!.project}) |`)
  w('')

  w('## 清单一：已知的、有意的差异', '')
  w('这些不是缺陷。每一条写了依据，以及它造成了哪些量得出来的不同。“页面数”是这一项不同出现在多少对页面上。', '')
  for (const [i, known] of KNOWN_DIFFERENCES.entries()) {
    const rows = new Map<string, { key: string; prop: string; pages: number; samples: Set<string> }>()
    for (const r of results) {
      for (const d of r.diffs) {
        if (d.step !== known.id) continue
        const id = `${d.key} | ${d.prop}`
        const row = rows.get(id) ?? { key: d.key, prop: d.prop, pages: 0, samples: new Set<string>() }
        row.pages++
        row.samples.add(`${d.proto}\u0000${d.project}`)
        rows.set(id, row)
      }
    }
    w(`### ${i + 1}. ${known.title}`, '')
    w(`- 为什么不算缺陷：${known.reason}`)
    w(`- 依据：${known.ref}`)
    if (rows.size === 0) {
      w('- 这一次没有量到由它造成的不同。', '')
      continue
    }
    w('', '| 元素 | 哪一项 | 原型 | 工程 | 页面数 |', '| --- | --- | --- | --- | --- |')
    for (const row of rows.values()) {
      const [a, b] = [...row.samples][0]!.split('\u0000') as [string, string]
      const more = row.samples.size > 1 ? `（各页不同，共 ${row.samples.size} 种，这是其中一种）` : ''
      w(`| ${cell(row.key)} | ${cell(row.prop)} | ${cell(a)} | ${cell(b)}${more} | ${row.pages} |`)
    }
    w('')
  }
  w(`### ${KNOWN_DIFFERENCES.length + 1}. 用户下拉菜单里原型多一项“${PROTO_ONLY_MENU_ITEM}”`, '')
  w('- 为什么不算缺陷：演示用的入口不实现。少一项，下拉框跟着矮一截。')
  w('- 依据：07 汇报 4.1 第 4 条', '')
  w('| 页面 | 下拉 | 原型的各项 | 工程的各项 | 原样比不同的项数 | 去掉这一项以后还不同的项数 |', '| --- | --- | --- | --- | --- | --- |')
  for (const r of results) for (const dd of r.dropdowns) w(`| ${pageLabel(r)} | ${dd.name} | ${cell(dd.proto.join('、'))} | ${cell(dd.project.join('、'))} | ${dd.diffs.length} | ${dd.remaining.length} |`)
  w('')
  w('### 量不出来、但确实不同的地方', '')
  w('这些不是位置、尺寸、样式或文字上的不同，上面的办法量不出来，列在这里备查。', '')
  for (const n of NOT_MEASURED) w(`- ${n.title}（依据：${n.ref}）`)
  w('')

  w('## 清单二：没有解释的差异', '')
  if (unexplained.length === 0) {
    w('没有。把清单一里的差异全部抹平以后，量到的每一项都相同。', '')
  } else {
    w('把清单一里的差异全部抹平以后还在的。每一条都要有人处理：改前端，或者裁定它是有意的。', '')
    w('| 页面 | 在哪里量到的 | 元素 | 哪一项 | 原型 | 工程 | 是否已登记 |', '| --- | --- | --- | --- | --- | --- | --- |')
    for (const u of unexplained) {
      const label = pageLabel(results.find((r) => r.name === u.page)!)
      w(`| ${label}（${u.page}） | ${u.where} | ${cell(u.key)} | ${cell(u.prop)} | ${cell(u.proto)} | ${cell(u.project)} | ${openIds.has(openId(u)) ? '已登记' : '**没有登记**'} |`)
    }
    w('')
    w('“已登记”指写在 `e2e/parity/open-differences.ts` 里、已经报上去等结论的。登记的内容：', '')
    for (const o of OPEN_DIFFERENCES) w(`- ${o.page}，${o.where}，${o.key}，${o.prop}：${o.note}`)
    w('')
  }

  w('## 悬停', '')
  w('鼠标停在一个不是当前页的菜单项上，重新量一遍，看有没有新出现的不同。', '')
  w('| 页面 | 悬停的菜单项 | 新出现的不同 |', '| --- | --- | --- |')
  for (const r of results) if (r.hover) w(`| ${pageLabel(r)} | ${r.hover.item} | ${r.hover.diffs.length} 项 |`)
  w('')

  w('## 像素比对', '')
  w('抹平以后，两边同一块区域各截一张图，逐个像素比。“有色差”是任何一个颜色通道不同；“明显不同”是某个通道差了 32 以上（满刻度 255）。', '')
  w('| 区域 | 比了多少页 | 完全相同 | 有色差的页数 | 明显不同的页数 |', '| --- | --- | --- | --- | --- |')
  const regions = [...new Set(results.flatMap((r) => r.pixels.map((p) => p.region)))]
  for (const region of regions) {
    const all = results.flatMap((r) => r.pixels.filter((p) => p.region === region))
    w(`| ${region} | ${all.length} | ${all.filter((p) => p.differing === 0 && p.protoSize === p.projectSize).length} | ${all.filter((p) => p.differing > 0).length} | ${all.filter((p) => p.clearlyDiffering > 0).length} |`)
  }
  w('')
  const subtle = results.flatMap((r) => r.pixels.filter((p) => p.differing > 0 || p.protoSize !== p.projectSize).map((p) => ({ r, p })))
  if (subtle.length === 0) {
    w('四块区域在每一页上都完全相同。', '')
  } else {
    w('有色差的每一处（差异图里不同的像素标成了红色，文件在 `pixel-diff/` 下）：', '')
    w('| 页面 | 区域 | 原型截图 | 工程截图 | 有色差的像素 | 明显不同的像素 | 最大的通道差 | 在区域里的范围 | 差异图 |', '| --- | --- | --- | --- | --- | --- | --- | --- | --- |')
    for (const { r, p } of subtle) {
      w(`| ${pageLabel(r)} | ${p.region} | ${p.protoSize} | ${p.projectSize} | ${p.differing} / ${p.total} | ${p.clearlyDiffering} | ${p.maxDelta} | ${p.box ?? ''} | ${p.diffImage ? `[${p.diffImage}](${p.diffImage})` : ''} |`)
    }
    w('')
    w('只有“明显不同”和截图尺寸不同会记进清单二；轻微的色差如实列在上面，不算进清单二。', '')
  }

  w('## 逐页的数字', '')
  w('| 页面 | 原型量到的元素 | 工程量到的元素 | 对比的项数 | 原样不同 | 已知差异解释掉 | 抹平以后还剩 |', '| --- | --- | --- | --- | --- | --- | --- |')
  for (const r of results) {
    const left = r.diffs.filter((d) => d.step === null).length + r.late.length
    w(`| ${pageLabel(r)} | ${r.elements.proto} | ${r.elements.project} | ${r.compared} | ${r.diffs.length} | ${r.diffs.filter((d) => d.step !== null).length} | ${left} |`)
  }
  w('')
  w('每一页量到的全部不同（连同是哪一条已知差异解释的）在 `data/<页面>.json` 里。', '')
  return lines.join('\n')
}

test('汇总成差异清单，并核对没有解释的差异都登记过', () => {
  const results = load()
  const unexplained = collectUnexplained(results)

  writeFileSync(join(PARITY_OUT, 'shell-parity.md'), render(results, unexplained))
  writeFileSync(
    join(PARITY_OUT, 'shell-parity.json'),
    JSON.stringify(
      {
        browser: results[0]!.browser,
        viewport: results[0]!.viewport,
        pairs: results.length,
        compared: results.reduce((n, r) => n + r.compared, 0),
        rawDiffs: results.reduce((n, r) => n + r.diffs.length, 0),
        known: KNOWN_DIFFERENCES.map((k) => ({ id: k.id, title: k.title, ref: k.ref, diffs: results.reduce((n, r) => n + r.diffs.filter((d) => d.step === k.id).length, 0) })),
        unexplained,
        pixelsWithAnyDifference: results.flatMap((r) => r.pixels.filter((p) => p.differing > 0).map((p) => ({ page: r.name, ...p }))),
      },
      null,
      1,
    ) + '\n',
  )

  /* 每个端至少三对截图（首页加两个别的页面） */
  for (const portal of PORTAL_KEYS) {
    const shots = results.filter((r) => r.portal === portal && r.variant === 'normal' && r.screenshots)
    expect(shots.length, `${PORTALS[portal].name}的截图对数`).toBeGreaterThanOrEqual(3)
    for (const r of shots) for (const f of [r.screenshots!.proto, r.screenshots!.project]) expect(existsSync(join(PARITY_OUT, f)), `截图 ${f} 存在`).toBe(true)
  }

  const found = new Set(unexplained.map(openId))
  const registered = new Set(OPEN_DIFFERENCES.map(openId))
  const notRegistered = [...found].filter((id) => !registered.has(id))
  const gone = [...registered].filter((id) => !found.has(id))
  expect(notRegistered, `外壳和原型有没解释的差异（详见 ${join(PARITY_OUT, 'shell-parity.md')} 的“清单二”）。是缺陷就改前端；确实是有意的，写进 parity/known-differences.ts；要等结论的，写进 parity/open-differences.ts`).toEqual([])
  expect(gone, 'parity/open-differences.ts 里登记的这些差异已经没有了，把它们从那个文件里删掉').toEqual([])
})
