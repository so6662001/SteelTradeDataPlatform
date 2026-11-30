/* “地区与仓库”页面里不带画面的两块：把清单文件读成接口要的清单、把接口的值写成页面文字。 */
import { describe, expect, it } from 'vitest'
import { MAX_SYNC_ITEMS, SyncFileError, levelOfCode, parentOfCode, parseSyncFile } from '@/views/admin/master-region/sync-file'
import { NO_DATA, countText, logObjectText, rateText, rowCountText, timeText, warehouseStatusTag } from '@/views/admin/master-region/text'

function failure(run: () => unknown): string {
  try {
    run()
  } catch (e) {
    expect(e).toBeInstanceOf(SyncFileError)
    return (e as Error).message
  }
  throw new Error('应当读不出来，却读出来了')
}

describe('同步行政区划的清单文件', () => {
  it('层级和上级按国家标准代码的结构推', () => {
    expect([levelOfCode('320000'), levelOfCode('320500'), levelOfCode('320507')]).toEqual(['province', 'city', 'district'])
    expect([parentOfCode('320000'), parentOfCode('320500'), parentOfCode('320507')]).toEqual([undefined, '320000', '320500'])
  })

  it('JSON：items 和 retired 都认，没写的层级和上级补上，写了的以写的为准', () => {
    const list = parseSyncFile(
      JSON.stringify({
        items: [
          { regionCode: '320000', name: ' 江苏省 ' },
          { regionCode: '320500', name: '苏州市' },
          { regionCode: '320507', name: '相城区', level: 'district', parentCode: '320500' },
          /* 直辖县级行政单位：代码像县级，上级是省，要以写的为准 */
          { regionCode: '429004', name: '仙桃市', level: 'district', parentCode: '420000' },
        ],
        retired: [{ regionCode: '320503', successorCode: '320508' }, { regionCode: '320504' }],
      }),
      'regions.json',
    )
    expect(list.items).toEqual([
      { regionCode: '320000', name: '江苏省', level: 'province' },
      { regionCode: '320500', name: '苏州市', level: 'city', parentCode: '320000' },
      { regionCode: '320507', name: '相城区', level: 'district', parentCode: '320500' },
      { regionCode: '429004', name: '仙桃市', level: 'district', parentCode: '420000' },
    ])
    expect(list.retired).toEqual([{ regionCode: '320503', successorCode: '320508' }, { regionCode: '320504' }])
  })

  it('JSON：最外层直接是清单数组也认；文件名不是 .json 但内容是 JSON 也按 JSON 读', () => {
    expect(parseSyncFile('[{"regionCode":"110000","name":"北京市"}]', 'list.txt').items).toEqual([{ regionCode: '110000', name: '北京市', level: 'province' }])
  })

  it('文本：一行一个代码，逗号、制表符、空格分隔都行，第一行可以是表头，空行跳过，开头的 BOM 去掉', () => {
    const list = parseSyncFile('\uFEFF代码,名称,上级代码\r\n320000,江苏省\r\n\r\n320500\t苏州市\n320507 相城区\n429004，仙桃市，420000\n', 'regions.csv')
    expect(list.items).toEqual([
      { regionCode: '320000', name: '江苏省', level: 'province' },
      { regionCode: '320500', name: '苏州市', level: 'city', parentCode: '320000' },
      { regionCode: '320507', name: '相城区', level: 'district', parentCode: '320500' },
      { regionCode: '429004', name: '仙桃市', level: 'district', parentCode: '420000' },
    ])
    expect(list.retired).toEqual([])
  })

  it('读不出来的文件说得出哪里不对', () => {
    expect(failure(() => parseSyncFile('  \n', 'a.csv'))).toBe('文件是空的')
    expect(failure(() => parseSyncFile('{oops', 'a.json'))).toBe('文件不是合法的 JSON')
    expect(failure(() => parseSyncFile('{"items":{}}', 'a.json'))).toContain('最外层')
    expect(failure(() => parseSyncFile('[]', 'a.json'))).toBe('文件里没有读到任何行政区划代码')
    expect(failure(() => parseSyncFile('代码,名称\n', 'a.csv'))).toBe('文件里没有读到任何行政区划代码')
    expect(failure(() => parseSyncFile('[{"regionCode":"3205","name":"苏州市"}]'))).toBe('第 1 项：行政区划代码要是 6 位数字')
    expect(failure(() => parseSyncFile('[{"regionCode":"320500"}]'))).toBe('第 1 项：320500 没有名称')
    expect(failure(() => parseSyncFile('[{"regionCode":"320500","name":"苏州市","level":"town"}]'))).toContain('层级只能是')
    expect(failure(() => parseSyncFile('[{"regionCode":"320500","name":"苏州市","parentCode":"32"}]'))).toContain('上级代码要是 6 位数字')
    expect(failure(() => parseSyncFile('{"retired":[{"regionCode":"320503","successorCode":"x"}]}'))).toBe('要停用的第 1 项：并入的代码要是 6 位数字')
    expect(failure(() => parseSyncFile('320000,江苏省\n320000,江苏'))).toBe('清单里 320000 出现了两次')
    expect(failure(() => parseSyncFile('{"items":[{"regionCode":"320000","name":"江苏省"}],"retired":[{"regionCode":"320000"}]}'))).toBe('320000 既在清单里又在要停用的代码里')
    expect(failure(() => parseSyncFile('320000,江苏省\n320500'))).toBe('第 2 行：要写成“代码,名称”或“代码,名称,上级代码”')
    expect(failure(() => parseSyncFile('320000,江苏省\n3205,苏州市'))).toBe('第 2 行：行政区划代码要是 6 位数字')
  })

  it('超过接口一次能收的个数时不发请求，直接说明', () => {
    const lines = Array.from({ length: MAX_SYNC_ITEMS + 1 }, (_, i) => `${String(100000 + i)},地区${i}`).join('\n')
    expect(failure(() => parseSyncFile(lines, 'big.csv'))).toBe(`一份清单最多 ${MAX_SYNC_ITEMS} 个代码，这份有 ${MAX_SYNC_ITEMS + 1} 个，请分几次同步`)
  })
})

describe('接口的值写成页面文字', () => {
  it('仓库的状态标签：疑似重复是启用的仓库上的标记，停用和已合并的不再标疑似重复', () => {
    expect(warehouseStatusTag({ status: 'enabled', suspectedDuplicate: false })).toEqual({ text: '启用', type: 'success' })
    expect(warehouseStatusTag({ status: 'enabled', suspectedDuplicate: true })).toEqual({ text: '疑似重复', type: 'warning' })
    expect(warehouseStatusTag({ status: 'disabled', suspectedDuplicate: true })).toEqual({ text: '停用', type: 'info' })
    expect(warehouseStatusTag({ status: 'merged', suspectedDuplicate: false })).toEqual({ text: '已合并', type: 'info' })
  })

  it('接口给 null 的数写“暂无”，不写 0', () => {
    expect(NO_DATA).toBe('暂无')
    expect([countText(null), countText(undefined), countText(0), countText(3862)]).toEqual(['暂无', '暂无', '0', '3,862'])
    expect([rateText(null), rateText(0.981), rateText(1)]).toEqual(['暂无', '98.1%', '100.0%'])
    expect([rowCountText(null), rowCountText(0), rowCountText(9999), rowCountText(4140000), rowCountText(15000)]).toEqual(['暂无', '0 行', '9,999 行', '414 万行', '1.5 万行'])
  })

  it('时间一律按北京时间写到分钟', () => {
    expect(timeText('2026-11-23T15:40:00+08:00')).toBe('2026-11-23 15:40')
    expect(timeText('2026-11-23T16:05:00Z')).toBe('2026-11-24 00:05')
    expect(timeText('不是时间')).toBe('不是时间')
  })

  it('变更日志的对象：仓库写成“仓库 · 名称”，行政区划照原样', () => {
    expect(logObjectText({ objectType: 'warehouse', objectName: '无锡惠山库' })).toBe('仓库 · 无锡惠山库')
    expect(logObjectText({ objectType: 'region', objectName: '行政区划' })).toBe('行政区划')
  })
})
