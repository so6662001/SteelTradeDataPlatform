/* “ERP 接口接入”页面里不带画面的两块：签名校验工具的算法（对着 Node 自带的算法核对）、把接口的值写成页面文字。 */
import { createHash, createHmac } from 'node:crypto'
import { describe, expect, it } from 'vitest'
import { hmacSha256Hex, sha256Hex, sign, signingPreview, signingString } from '@/views/downstream/api-access/sign'
import {
  CHECK_ITEMS,
  NO_DATA,
  OPEN_APIS,
  SOURCE_CODE,
  enableBlocked,
  grainText,
  hintTip,
  looksLikeIp,
  parallelOptions,
  resultText,
  rotateBlocked,
  secretMask,
  statusText,
  timeText,
} from '@/views/downstream/api-access/text'

const nodeSha = (s: string): string => createHash('sha256').update(s, 'utf8').digest('hex')
const nodeHmac = (key: string, s: string): string => createHmac('sha256', key).update(s, 'utf8').digest('hex')

/* 测试里编的密钥：分两段拼，不写成一整串（OQ-201） */
const KEY = 'sk_test_' + 'unit0only0key0for0signature0tool'

describe('签名校验工具的算法', () => {
  it('SHA-256 和 Node 自带的算出来一样：空串、短的、带中文的、正好跨块的各种长度', () => {
    const samples = ['', 'abc', '{"items":[{"docNo":"XS1","lineNo":1}]}', '螺纹钢 Φ20×9m 理计 34.56 吨', ...[55, 56, 63, 64, 65, 119, 120, 128, 1000].map((n) => 'x'.repeat(n))]
    for (const s of samples) expect(sha256Hex(s), `长度 ${s.length}`).toBe(nodeSha(s))
    /* 标准里的例子 */
    expect(sha256Hex('abc')).toBe('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad')
  })

  it('HMAC-SHA256 和 Node 自带的算出来一样：密钥短于、等于、长于一个块', () => {
    for (const key of ['', 'k', KEY, 'k'.repeat(64), 'k'.repeat(65), '密钥'.repeat(40)]) {
      for (const msg of ['', 'POST\n/openapi/v1/sales/batch\n1795501800000\n9f2c41d7\n' + nodeSha('{}'), '中文内容']) {
        expect(hmacSha256Hex(key, msg), `密钥长度 ${key.length}`).toBe(nodeHmac(key, msg))
      }
    }
  })

  it('签名串：方法、路径、时间戳、随机串、请求体摘要，用换行连起来；GET 没有请求体按空串算摘要', () => {
    const input = { method: 'POST', path: '/openapi/v1/sales/batch', timestamp: '1795501800000', nonce: '9f2c41d7a6b84e03', body: '{"items":[]}' }
    expect(signingString(input)).toBe(['POST', '/openapi/v1/sales/batch', '1795501800000', '9f2c41d7a6b84e03', nodeSha('{"items":[]}')].join('\n'))
    expect(signingString({ ...input, method: 'GET', path: '/openapi/v1/ping', body: '' }).split('\n')[4]).toBe('e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855')
    expect(signingPreview(input)).toBe('POST\n/openapi/v1/sales/batch\n1795501800000\n9f2c41d7a6b84e03\n<请求体的 SHA-256 摘要>')
  })

  it('算签名并和 ERP 端的比：大小写、前后空格都不计较；差一位就是不一致；没填 ERP 端的签名不算一致', () => {
    const input = { method: 'POST', path: '/openapi/v1/sales/batch', timestamp: '1795501800000', nonce: 'n1', body: '{"a":1}' }
    const expected = nodeHmac(KEY, signingString(input))
    const out = sign(input, KEY, `  ${expected.toUpperCase()} `)
    expect(out).toEqual({ str: signingString(input), sig: expected, match: true })
    expect(sign(input, KEY, expected.slice(0, 63) + (expected.endsWith('0') ? '1' : '0')).match).toBe(false)
    expect(sign(input, KEY, '').match).toBe(false)
    /* 换一把密钥，签名就不一样 */
    expect(sign(input, KEY + 'x', expected).match).toBe(false)
  })
})

describe('页面文字', () => {
  it('密钥只写成开头、圆点、末四位', () => {
    expect(secretMask({ secretPrefix: 'sk_live_', secretTail: '7f3a' })).toBe('sk_live_••••••••7f3a')
    expect(secretMask({ secretPrefix: 'sk_test_', secretTail: '0b6d' }, 12)).toBe('sk_test_••••••••••••0b6d')
  })

  it('状态一栏：轮换中的仍写启用；轮换、启用点不了的原因', () => {
    expect([statusText({ status: 'ENABLED' }), statusText({ status: 'ROTATING' }), statusText({ status: 'DISABLED' })]).toEqual(['启用', '启用', '已停用'])
    expect(rotateBlocked({ status: 'ENABLED' })).toBe('')
    expect(rotateBlocked({ status: 'ROTATING' })).toContain('并行期')
    expect(rotateBlocked({ status: 'DISABLED' })).toContain('已停用')
    expect(enableBlocked({ status: 'DISABLED', disabledBy: 'OPERATOR' })).toBe('应用是平台停用的，须由平台重新启用')
    expect(enableBlocked({ status: 'DISABLED', disabledBy: 'ENTERPRISE' })).toBe('')
    expect(enableBlocked({ status: 'ENABLED' })).toBe('')
  })

  it('上传粒度：取到了写中文名，没取到、取到的里面没有这个来源系统都写“—”', () => {
    expect(grainText({ 'SRC-HQ': 'LINE', 'SRC-WX': 'DAILY_SUMMARY' }, 'SRC-HQ')).toBe('行级模式')
    expect(grainText({ 'SRC-HQ': 'LINE', 'SRC-WX': 'DAILY_SUMMARY' }, 'SRC-WX')).toBe('日汇总模式')
    expect(grainText({ 'SRC-HQ': 'LINE' }, 'SRC-SH')).toBe(NO_DATA)
    expect(grainText(null, 'SRC-HQ')).toBe(NO_DATA)
  })

  it('时间按北京时间写到秒；不是时间的原样返回', () => {
    expect(timeText('2026-11-23T23:52:05+08:00')).toBe('2026-11-23 23:52:05')
    expect(timeText('2026-11-23T16:00:00Z')).toBe('2026-11-24 00:00:00')
    expect(timeText('不是时间')).toBe('不是时间')
  })

  it('调用结果：成功的只写说明，失败的把错误码写在前面；提示码的说明', () => {
    expect(resultText({ httpStatus: 202, resultCode: 0, resultMessage: '已受理 · 处理完成', success: true })).toBe('HTTP 202 · 已受理 · 处理完成')
    expect(resultText({ httpStatus: 409, resultCode: 3004, resultMessage: '上传粒度与当前设置不符', success: false })).toBe('HTTP 409 · 3004 上传粒度与当前设置不符')
    expect(hintTip('PRICE_DROPPED')).toBe('PRICE_DROPPED：价格字段未接收。销量照常入库')
    expect(hintTip('OTHER_HINT')).toBe('OTHER_HINT')
  })

  it('白名单添加时只拦明显写错的', () => {
    for (const ok of ['58.210.36.20', '58.210.36.0/28', '10.8.0.0/16', '2001:db8::1', '2001:db8::/32', '::1']) expect(looksLikeIp(ok), ok).toBe(true)
    for (const bad of ['', '58.210.36', '58.210.36.256', '58.210.36.0/33', 'erp.example.com', '58.210.36.20;', '1.2.3.4.5']) expect(looksLikeIp(bad), bad).toBe(false)
  })

  it('来源系统编码的规范和后端一样；并行期能选的天数不出允许的范围，含默认天数', () => {
    for (const ok of ['SRC-HQ', 'A', 'ERP2', 'S'.repeat(32)]) expect(SOURCE_CODE.test(ok), ok).toBe(true)
    for (const bad of ['src-hq', '1SRC', 'SRC_HQ', 'SRC HQ', '', 'S'.repeat(33)]) expect(SOURCE_CODE.test(bad), bad).toBe(false)
    expect(parallelOptions(1, 14, 7)).toEqual([1, 3, 7, 14])
    expect(parallelOptions(1, 14, 5)).toEqual([1, 3, 5, 7, 14])
    expect(parallelOptions(2, 10, 7)).toEqual([3, 7])
  })

  it('开放接口的清单照原型：在线调试 9 个接口，联调状态清单 10 项', () => {
    expect(OPEN_APIS.map((a) => `${a.m} ${a.p}`)).toEqual([
      'GET /ping',
      'POST /sales/batch',
      'POST /sales/daily-summary',
      'POST /inventory/snapshot',
      'GET /batches/{batchId}',
      'GET /rules/effective',
      'GET /settings',
      'GET /dicts/category',
      'POST /reconcile/daily',
    ])
    expect(CHECK_ITEMS.map((c) => c.name)).toEqual(['连通性与鉴权', '签名校验', '销售出库批量上传', '销售日汇总上传', '库存快照上传', '批次结果查询', '生效规则拉取', '上传设置查询', '字典同步', '每日对账申报'])
  })
})
