/* 分省、分市、销售大区的数暂不提供：GEO 常量和 GeoHold 说明块，对照原型 app.js 的 GEO、geo-hold。
 * 这里守两件事：一是文字、结构和原型一字不差；二是 GEO.open 现在是 false，而且工程里没有任何能把它打开的入口
 * （它是披露上的限制，不是界面开关）。原型留作参考的 true 那一支在 geo-open.test.ts 里另行对照。 */
import { mount } from '@vue/test-utils'
import { ElTag } from 'element-plus'
import { describe, expect, it } from 'vitest'
import GeoHold from '@/components/GeoHold.vue'
import { GEO } from '@/components/geo'
import { mineHtmlOf, protoHtmlOf } from '../helpers/parity'
import { loadPrototype, readSrc } from '../helpers/prototype'

const { STP } = loadPrototype()

type Props = Record<string, unknown>

/* 标签（el-tag）外面有一层过渡；原型一边是真的过渡，工程一边也不用测试工具的替身，两边才是同一种写法 */
const REAL_TRANSITION = { global: { stubs: { transition: false, 'transition-group': false } } }

const noComment = (code: string): string => code.replace(/\/\*[\s\S]*?\*\//g, '').replace(/(^|[^:])\/\/.*$/gm, '$1')

describe('GEO 常量', () => {
  it('文字和原型的 GEO 一字不差，项目和先后也相同', () => {
    expect(Object.keys(GEO)).toEqual(Object.keys(STP.GEO))
    expect({ ...GEO }).toEqual({ ...STP.GEO })
    for (const k of ['short', 'scope', 'why', 'rule', 'tbd', 'tbd2'] as const) expect(GEO[k].length, k).toBeGreaterThan(10)
  })

  it('open 是 false：分地区的出数没有打开；原型现在也是 false', () => {
    expect(GEO.open).toBe(false)
    expect(STP.GEO.open).toBe(false)
  })

  it('常量是冻结的，运行时改不了', () => {
    expect(Object.isFrozen(GEO)).toBe(true)
    expect(() => {
      ;(GEO as { open: boolean }).open = true
    }).toThrow(TypeError)
    expect(() => Object.assign(GEO, { open: true })).toThrow(TypeError)
    expect(() => Object.defineProperty(GEO, 'open', { value: true })).toThrow(TypeError)
    expect(GEO.open).toBe(false)
  })

  it('geo.ts 里只有写死的常量：不引入别的模块，不读环境变量、本地存储、地址栏、接口', () => {
    const code = noComment(readSrc('src/components/geo.ts'))
    expect(code.match(/\bopen\s*:/g)).toHaveLength(1)
    expect(code).toMatch(/\bopen: false,/)
    for (const word of ['import', 'require', 'process', 'localStorage', 'sessionStorage', 'location', 'document', 'window', 'globalThis', 'fetch', 'function', '=>', 'let ', 'var ']) {
      expect(code.includes(word), 'geo.ts 里不该有：' + word).toBe(false)
    }
    expect(code.match(/\bexport\b/g)).toHaveLength(1)
  })

  it('工程里没有别处定义、改写 GEO，也没有把它做成参数、配置项、环境变量或接口字段', () => {
    const files = import.meta.glob('/src/**/*.{ts,vue}', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
    expect(Object.keys(files).length).toBeGreaterThan(40)
    const users: string[] = []
    for (const [file, raw] of Object.entries(files)) {
      const code = noComment(raw)
      /* 名字里带“地区开关”意思的东西一律不该有：geoOpen、GEO_OPEN、geo-open、geo.open 之外的写法 */
      expect(/geo[_-]?open/i.test(code), file + ' 里有 geoOpen 一类的名字').toBe(false)
      if (file === '/src/components/geo.ts') continue
      if (!/\bGEO\b/.test(code)) continue
      users.push(file)
      expect(/import \{ GEO \} from '(\.\/geo|@\/components\/geo)'/.test(code), file + ' 的 GEO 不是从 geo.ts 引入的').toBe(true)
      expect(/\b(const|let|var|function|class)\s+GEO\b/.test(code), file + ' 另外定义了 GEO').toBe(false)
      expect(/\b(GEO|G)\s*\.\s*open\s*(=[^=]|\+\+|--|[-+*/|&^]=)/.test(code), file + ' 给 GEO.open 赋值').toBe(false)
      expect(/\b(GEO|G)\s*\[/.test(code), file + ' 用下标读写 GEO').toBe(false)
      expect(/(assign|defineProperty|defineProperties|setPrototypeOf|reactive|ref)\(\s*(GEO|G)\b/.test(code), file + ' 改写或包装了 GEO').toBe(false)
      /* 只许这几种用法：引入、起一个别名 G、读它的项。去掉这些以后不该再剩下 GEO、G（例如展开成新对象、整个传给别处） */
      const rest = code
        .replace(/import \{ GEO \} from '(\.\/geo|@\/components\/geo)'/g, '')
        .replace(/^const G = GEO$/gm, '')
        .replace(/\b(GEO|G)\.(open|short|scope|why|rule|tbd|tbd2)\b(?!\s*(=[^=]|\+\+|--))/g, '')
      expect(/\b(GEO|G)\b/.test(rest), file + ' 里有登记以外的 GEO 用法').toBe(false)
      /* 组件不把它开成属性：defineProps 里没有 open、geo 一类的项 */
      expect(/\b(open|geo|geoOpen)\??\s*:\s*(boolean|Boolean)/.test(code), file + ' 把开关做成了组件属性').toBe(false)
    }
    /* 上游各页做出来以后也会读它（只许上面那几种读法），所以这里只要求三个共用组件在内，不把名单写死 */
    expect(users).toEqual(expect.arrayContaining(['/src/components/DimTable.vue', '/src/components/GeoHold.vue', '/src/components/SampleNote.vue']))

    for (const f of ['.env.example', 'vite.config.ts', 'env.d.ts', 'index.html', 'src/main.ts']) {
      expect(/geo/i.test(readSrc(f)), f + ' 里出现了 geo').toBe(false)
    }
  })
})

/* 原型 upstream-board.js 里用到 geo-hold 的几种写法，加上属性的其余组合 */
const WHAT = '地区分布地图、省级排行、地级市下钻'
const SLOT = '全国的本厂品牌销量与库存，可以到多维查询把品牌选为“本厂”查看。'
const CASES: [Props, string][] = [
  [{}, ''],
  [{ what: WHAT }, ''],
  [{ what: '钢筋连接套筒 分省' }, ''],
  [{ what: '钢筋连接套筒 分省', brief: true, to: '原因见下面钢材一组“地区分布”一块。' }, ''],
  [{ what: '钢筋连接套筒 分省', brief: false, to: '' }, ''],
  [{ what: '本厂品牌在各省的销量、份额和渠道库存', brief: true, to: '原因见上面“分省”一块。' }, SLOT],
  [{ what: '东岳 品牌在各地区的销量、份额和渠道库存', brief: true, to: '原因见上面“地区分布”一块。' }, SLOT],
  [{ brief: true }, ''],
  [{ brief: true }, SLOT],
  [{ what: WHAT }, SLOT],
  [{ what: WHAT, to: '不写结论时不显示这一句' }, ''],
  [{}, '<b>加粗的一句</b>，后面接文字。'],
]

describe('GeoHold 分地区的数暂不提供的说明', () => {
  it('与原型渲染一致：完整说明、只写结论、带不带“原来放的内容”、带不带指向、带不带插槽', async () => {
    expect(CASES.length).toBeGreaterThan(10)
    for (const [p, slot] of CASES) {
      const mine = mineHtmlOf(GeoHold, p, { ...REAL_TRANSITION, ...(slot ? { slots: { default: slot } } : {}) })
      expect(mine, JSON.stringify({ p, slot })).toBe(await protoHtmlOf('geo-hold', p, slot))
    }
  })

  it('完整说明：结论、范围、原因、规则、“披露门槛没有变”、待确认两条，文字都取自 GEO', () => {
    const w = mount(GeoHold, { props: { what: WHAT } })
    expect(w.classes()).toEqual(['geo-hold'])
    expect(w.find('.gh-title span').text()).toBe(WHAT + '：分省、分市、销售大区的数暂不提供')
    expect(w.find('.gh-title').findComponent(ElTag).text()).toBe('临时限制')
    const texts = w.findAll('.gh-text').map((x) => x.text())
    expect(texts).toEqual([GEO.scope + '。', '原因：' + GEO.why + '。' + GEO.rule + '。披露门槛没有变。'])
    expect(w.find('.gh-tbd').text()).toBe('待确认' + GEO.tbd + '。' + GEO.tbd2 + '。')
    expect(w.text()).toContain('全国的数照常提供')
    expect(w.text()).toContain('需求 N-103，OQ-412')
  })

  it('不写“原来放的内容”时，标题只有结论，前面没有冒号', () => {
    expect(mount(GeoHold).find('.gh-title span').text()).toBe('分省、分市、销售大区的数暂不提供')
  })

  it('只写结论（brief）：多一个 brief 类，不写原因，待确认只有一句并带上指向', () => {
    const w = mount(GeoHold, { props: { what: '钢筋连接套筒 分省', brief: true, to: '原因见上面“地区分布”一块。' } })
    expect(w.classes()).toEqual(['geo-hold', 'brief'])
    expect(w.findAll('.gh-text').map((x) => x.text())).toEqual([GEO.scope + '。'])
    expect(w.text()).not.toContain('原因：')
    expect(w.text()).not.toContain(GEO.tbd2)
    expect(w.find('.gh-tbd').text()).toBe('待确认临时限制，不是业务方的选择；放开条件还没有定（需求 N-103，OQ-412）。原因见上面“地区分布”一块。')
  })

  it('插槽的内容接在范围那一句后面', () => {
    const w = mount(GeoHold, { props: { brief: true }, slots: { default: SLOT } })
    expect(w.find('.gh-text').text()).toBe(GEO.scope + '。' + SLOT)
  })

  it('说明块里没有任何数值、表格、图表，也没有能点开分地区数据的入口', () => {
    for (const [p, slot] of CASES.slice(0, 10)) {
      const w = mount(GeoHold, { props: p, slots: slot ? { default: slot } : {} })
      expect(w.findAll('table, canvas, a, button, input, select, .num, .ve-chart'), JSON.stringify(p)).toHaveLength(0)
      w.unmount()
    }
  })
})
