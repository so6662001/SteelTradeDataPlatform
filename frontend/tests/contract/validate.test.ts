/* 按契约检查一个值（mock 的一致性测试靠它）：字段、类型、必填、枚举、能不能是 null、范围，多出来的字段也算错。 */
import { describe, expect, it } from 'vitest'
import { ERROR_ENVELOPE, findOperation, validateRequest, validateResponse, validateValue } from '../../scripts/contract/validate.mjs'
import { fixtureContracts } from '../helpers/contracts'

const contracts = fixtureContracts()
const doc = contracts[0].doc
const schema = (name: string) => doc.components.schemas[name]
const order = () => ({ orderId: '1', status: 'paid', lines: [{ productName: '螺纹钢', quantity: 1.5 }], amount: 4200, createdAt: '2026-11-23T08:00:00+08:00' })
const envelope = (data: unknown) => ({ code: 0, message: 'OK', requestId: 'r', data })
const op = (id: string) => findOperation(contracts, id)!

describe('按 schema 检查一个值', () => {
  it('符合契约的值没有问题', () => {
    expect(validateValue(order(), schema('FixtureOrder'), doc)).toEqual([])
    expect(validateValue({ ...order(), amount: null, remark: '备注' }, schema('FixtureOrder'), doc)).toEqual([])
    expect(validateValue({ dataDate: '2026-11-23', rows: [{ name: '江苏', quantity: null, contribBand: null }], units: { 螺纹钢: '吨' } }, schema('FixtureStats'), doc)).toEqual([])
  })

  it.each([
    ['少一个必有的字段', (o: Record<string, unknown>) => delete o.status, 'data.status：契约里是必有的，现在没有'],
    ['多一个契约里没有的字段', (o: Record<string, unknown>) => (o.buyer = '甲'), 'data.buyer：契约里没有这个字段'],
    ['类型不对', (o: Record<string, unknown>) => (o.orderId = 1), 'data.orderId：类型是 integer，契约里是 string'],
    ['不能是 null 的字段是 null', (o: Record<string, unknown>) => (o.status = null), 'data.status：是 null，契约里它不能是 null'],
    ['枚举之外的值', (o: Record<string, unknown>) => (o.status = 'done'), 'data.status：值 "done" 不在契约的枚举里（pending、paid、canceled）'],
    ['数组里某一项不对', (o: Record<string, unknown>) => (o.lines = [{ productName: '螺纹钢', quantity: 1 }, { productName: '盘螺' }]), 'data.lines[1].quantity：契约里是必有的，现在没有'],
    ['小于下限', (o: Record<string, unknown>) => (o.lines = [{ productName: '螺纹钢', quantity: -1 }]), 'data.lines[0].quantity：-1 小于契约的下限 0'],
    ['日期时间的格式不对', (o: Record<string, unknown>) => (o.createdAt = '2026-11-23 08:00'), 'data.createdAt："2026-11-23 08:00" 不是契约要求的 date-time 格式'],
    ['该是数组的地方不是数组', (o: Record<string, unknown>) => (o.lines = {}), 'data.lines：类型是 object，契约里是 array'],
  ])('%s', (_name, change, expected) => {
    const o = order() as Record<string, unknown>
    change(o)
    expect(validateValue(o, schema('FixtureOrder'), doc)).toEqual([expected])
  })

  it('整数的地方不能是小数；数值的地方可以是整数', () => {
    expect(validateValue({ total: 1.5, items: [] }, schema('FixtureOrderPage'), doc)).toEqual(['data.total：类型是 number，契约里是 integer'])
    expect(validateValue({ productName: '螺纹钢', quantity: 3 }, schema('FixtureOrderLine'), doc)).toEqual([])
  })

  it('键值表：每个值都按契约检查', () => {
    expect(validateValue({ dataDate: '2026-11-23', rows: [], units: { 螺纹钢: 1 } }, schema('FixtureStats'), doc)).toEqual(['data.units.螺纹钢：类型是 integer，契约里是 string'])
  })

  it('日期的格式、数组的项数、字符串的长度', () => {
    expect(validateValue({ dataDate: '2026/11/23', rows: [], units: {} }, schema('FixtureStats'), doc)).toHaveLength(1)
    expect(validateValue({ lines: [] }, schema('FixtureOrderSubmit'), doc)).toEqual(['data.lines：有 0 项，少于契约的下限 1'])
    expect(validateValue('x'.repeat(51), { type: 'string', maxLength: 50 }, doc, '参数 keyword')).toEqual(['参数 keyword：长度 51，超过契约的上限 50'])
  })

  it('只能是 null 的地方', () => {
    expect(validateValue(null, { type: 'null' }, doc)).toEqual([])
    expect(validateValue({}, { type: 'null' }, doc)).toEqual(['data：契约里它只能是 null，现在是 object'])
  })
})

describe('按操作检查请求和响应', () => {
  it('找得到操作；没有的操作返回 null', () => {
    expect(op('fixtureListOrders').operation).toMatchObject({ method: 'GET', path: '/api/fixture/orders' })
    expect(findOperation(contracts, 'nothing')).toBeNull()
  })

  it('请求：必填的参数、参数的类型和枚举、契约里没有的参数、请求体', () => {
    const list = op('fixtureListOrders')
    expect(validateRequest(list, { params: { dateFrom: '2026-11-01', dateTo: '2026-11-23', page: 1 } })).toEqual([])
    expect(validateRequest(list, { params: { dateFrom: '2026-11-01', page: 0, status: 'done', sort: 'x' } })).toEqual([
      '参数 status：值 "done" 不在契约的枚举里（pending、paid、canceled）',
      '参数 dateTo：契约里是必填的，现在没有',
      '参数 page：0 小于契约的下限 1',
      '参数 sort：契约里没有这个参数',
    ])
    expect(validateRequest(list, { params: { dateFrom: '2026-11-01', dateTo: '2026-11-23', page: 1 }, body: {} })).toEqual(['请求体：契约里这个操作没有请求体'])
    const submit = op('fixtureSubmitOrder')
    expect(validateRequest(submit, { body: { lines: [{ productName: '螺纹钢', quantity: 1 }] } })).toEqual([])
    expect(validateRequest(submit, {})).toEqual(['请求体：没有值'])
    expect(validateRequest(op('fixtureStats'), { params: { category: '建筑钢材', regions: ['江苏', 1] } })).toEqual(['参数 regions[1]：类型是 integer，契约里是 string'])
  })

  it('成功的响应：统一结构和 data 都按契约检查', () => {
    const get = op('fixtureGetOrder')
    expect(validateResponse(get, 200, envelope(order()))).toEqual([])
    expect(validateResponse(get, 200, order())).not.toEqual([])
    expect(validateResponse(get, 200, envelope({ ...order(), extra: 1 }))).toEqual(['响应 200.data.extra：契约里没有这个字段'])
    expect(validateResponse(get, 200, { code: 0, message: 'OK', data: order() })).toEqual(['响应 200.requestId：契约里是必有的，现在没有'])
    expect(validateResponse(get, 201, envelope(order()))).toEqual(['响应 201：契约里这个操作成功时的状态不是它'])
    expect(validateResponse(op('fixtureCancelOrder'), 200, envelope(null))).toEqual([])
    expect(validateResponse(op('fixtureCancelOrder'), 200, envelope({}))).not.toEqual([])
  })

  it('出错的响应：契约里列了这个状态就按契约，没列就按统一的出错结构', () => {
    const get = op('fixtureGetOrder')
    const err = { code: 3101, message: '订单不存在', requestId: 'r', data: null }
    expect(validateResponse(get, 404, err)).toEqual([])
    expect(validateResponse(get, 500, { ...err, code: 5001 })).toEqual([])
    expect(validateResponse(get, 500, { ...err, code: 0 })).toEqual(['响应 500.code：0 小于契约的下限 1'])
    expect(validateResponse(get, 500, { ...err, data: {} })).toEqual(['响应 500.data：契约里它只能是 null，现在是 object'])
    expect(ERROR_ENVELOPE.required).toEqual(['code', 'message', 'requestId'])
  })
})
