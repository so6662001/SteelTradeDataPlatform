/* 分品类统计维度表：与原型逐个情形对照（管材、板材分段，开放实际取值）。
 * 原型现在的配置里管材、板材不分段，“规格段 × 壁厚取值”（sv）、“规格 × 壁厚取值”（pxv）、“厚度 × 宽度取值”（bxv）这几种表走不到；把不分段的开关关掉后才有。
 * 这种配置只改测试时载入内存的脚本文本，不改原型文件，见 tests/helpers/prototype.ts。 */
import { describe, expect, it } from 'vitest'
import { baseCases, compareAll, useVariant, variantCases } from '../helpers/dim-table-cases'

useVariant('banded')
const seen = new Set<string>()

describe('DimTable 与原型逐个情形对照：管材、板材分段，开放实际取值', () => {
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
    for (const s of ['表:规格段×取值', '表:通用', '取值:sv', '取值:pxv', '取值:bxv', '整个品名上卷', '有合并披露', '有上卷', '分组', '整组上卷', '行合并', '格子不单独披露']) {
      expect([...seen], '没有走到：' + s).toContain(s)
    }
  })
})
