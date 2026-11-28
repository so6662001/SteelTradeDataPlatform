/* 分品类统计维度表：与原型逐个情形对照（管材分段、不开放壁厚取值）。
 * 管材分段、又没有开放壁厚取值时，“规格 × 壁厚段”按规格段分组、按壁厚段逐列判定，是模板里单独的一种表。
 * 这种配置只改测试时载入内存的脚本文本，不改原型文件，见 tests/helpers/prototype.ts。 */
import { describe, expect, it } from 'vitest'
import { baseCases, compareAll, useVariant, variantCases } from '../helpers/dim-table-cases'

useVariant('banded-noval')
const seen = new Set<string>()

describe('DimTable 与原型逐个情形对照：管材分段、不开放壁厚取值', () => {
  it('各品名、各披露层级、不同数量规模下渲染结果与原型一致', async () => {
    const cases = baseCases()
    expect(cases.length).toBeGreaterThan(100)
    await compareAll(cases, seen)
  }, 240_000)

  it('紧凑、不带说明、只看一段、可下钻、各种筛选下渲染结果与原型一致', async () => {
    const cases = variantCases()
    expect(cases.length).toBeGreaterThan(200)
    await compareAll(cases, seen)
  }, 240_000)

  it('上面的对照确实走到了这些分支', () => {
    for (const s of ['表:逐列判定', '表:通用', '整个品名上卷', '分组', '格子不单独披露']) {
      expect([...seen], '没有走到：' + s).toContain(s)
    }
  })
})
