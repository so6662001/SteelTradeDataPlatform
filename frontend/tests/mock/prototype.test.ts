/* mock 的示例数据直接取自原型（docs/prototype/assets/js/mock.js、app.js）：
 * src/mock/prototype.ts 取到的，和把原型整个装进测试环境（tests/helpers/prototype.ts，原型页面自己用的那一份）取到的是同一份数据。 */
import { describe, expect, it } from 'vitest'
import { proto, protoSourceMatch, prototypeGlobals } from '@/mock/prototype'
import { loadPrototype, readProto } from '../helpers/prototype'

/** 去掉函数，只比数据 */
const dataOnly = (v: unknown): unknown => JSON.parse(JSON.stringify(v))

describe('取原型的示例数据', () => {
  it('取到的是原型页面用的同一份数据', () => {
    const real = loadPrototype()
    const mine = prototypeGlobals()
    expect(Object.keys(mine.M).sort()).toEqual(Object.keys(real.M).sort())
    for (const key of ['KPI', 'BRAND', 'POOL', 'MILLS', 'SCALE', 'TODAY', 'DATA_DATE', 'categories', 'provinces']) {
      expect(dataOnly(mine.M[key]), key).toEqual(dataOnly(real.M[key]))
    }
    expect(dataOnly(proto('STP.MFRS'))).toEqual(dataOnly(real.STP.MFRS))
    expect(dataOnly(proto('STP.ENTS'))).toEqual(dataOnly(real.STP.ENTS))
    expect(dataOnly(proto('STP.PV'))).toEqual(dataOnly(real.STP.PV))
    for (const p of ['upstream', 'downstream', 'admin']) {
      const mineP = proto<Record<string, { org: string; user: string; role: string }>>('STP.PORTALS')[p]
      const realP = real.STP.PORTALS[p] as unknown as { org: string; user: string; role: string }
      expect(realP.org).toBeTruthy()
      expect({ org: mineP.org, user: mineP.user, role: mineP.role }).toEqual({ org: realP.org, user: realP.user, role: realP.role })
    }
  })

  it('原型的取数函数也能用，算出来的和原型一样', () => {
    const real = loadPrototype()
    expect(proto<(name: string) => string>('M.unitOf')('螺纹钢')).toBe(real.M.unitOf('螺纹钢'))
    expect(dataOnly(proto<(n: number, seed: number) => unknown[]>('M.enterprises')(8, 7))).toEqual(dataOnly(real.M.enterprises(8, 7)))
    expect(proto<(n: number) => string | null>('STP.band')(4)).toBeNull()
    expect(proto<(n: number) => string | null>('STP.band')(12)).toBe(real.STP.band(12))
  })

  it('原型状态用的是原型的默认值，不受浏览器里存的原型状态影响', () => {
    window.localStorage.setItem('stp-proto-state', JSON.stringify({ gate: 'open', qual: 'none' }))
    expect(proto('STP.state')).toEqual({
      gate: 'closed', dnPrice: 'off', ns: 'off', mfr: 'steel', qual: 'ok', ent: 'steel', td: 'none',
    })
  })

  it('路径写错了直接报错，不悄悄拿到 undefined', () => {
    expect(() => proto('M.KPI.sale')).toThrow('原型里没有 M.KPI.sale（找不到 sale）')
    expect(() => proto('X.KPI')).toThrow('原型里没有 X.KPI（找不到 X）')
    expect(() => proto('M.TODAY.x')).toThrow('找不到 x')
  })

  it('写在原型页面框架里的示例值按原文找出来', () => {
    expect(protoSourceMatch(/' ([a-z]+) \d{4}-\d{2}-\d{2}'/)).toEqual(['zhoulm'])
    expect(protoSourceMatch(/portal==='admin'\?(\d+):(\d+)/)).toEqual(['12', '3'])
    expect(protoSourceMatch(/这段文字原型里没有/)).toBeNull()
    expect(readProto('assets/js/app.js')).toContain(" zhoulm 2026-11-24'")
  })

  it('取数不改原型：执行原型脚本时给的是假的 window，真的全局上没有多出东西', () => {
    /* 这个文件里另外用 loadPrototype 把原型装进了全局，所以这里只查 src/mock/prototype.ts 自己不往全局写 */
    const before = Object.keys(globalThis).sort()
    prototypeGlobals()
    proto('M.KPI')
    expect(Object.keys(globalThis).sort()).toEqual(before)
  })
})
