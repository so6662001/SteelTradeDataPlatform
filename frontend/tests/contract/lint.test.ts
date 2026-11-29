/* 契约检查：每条规则都用一个故意写错的例子证明拦得住；写对了的契约不误报。
 * 规则在 scripts/contract/lint.mjs，约定的出处是 contracts/README.md。 */
import { describe, expect, it } from 'vitest'
import { RULES, identityKind, isTokenName, lintContracts } from '../../scripts/contract/lint.mjs'
import { parseContract } from '../../scripts/contract/load.mjs'
import { words } from '../../scripts/contract/schema.mjs'
import { APPS, FIXTURE_SET, GOOD, fixtureContracts, lintWith, mainContracts, rulesOf, type Doc } from '../helpers/contracts'

const LIST = '/api/biz/things'
const ITEM = '/api/biz/things/{thingId}'
const listOp = (d: Doc) => d.paths[LIST].get
const itemOp = (d: Doc) => d.paths[ITEM].post
const itemOp2 = (d: Doc) => d.paths['/api/biz/things/{year}'].post
const schemas = (d: Doc) => d.components.schemas
const messages = (r: { problems: { message: string }[] }) => r.problems.map((p) => p.message).join('\n')

/** 改一处，预期只违反这一条规则 */
function expectOnly(rule: keyof typeof RULES, change: Parameters<typeof lintWith>[0], text?: string | RegExp) {
  const r = lintWith(change)
  expect(rulesOf(r), messages(r)).toEqual([rule])
  if (text) expect(messages(r)).toMatch(text)
  return r
}

describe('写对了的契约', () => {
  it('最小的示例契约没有问题', () => {
    const r = lintWith()
    expect(r.problems).toEqual([])
    expect(r.operationIds).toEqual(['listThings', 'updateThing'])
  })

  it('仓库里的正式契约和夹具契约都通过检查', () => {
    const seen = new Map<string, string>()
    const main = lintContracts(mainContracts(), APPS, seen)
    expect(main.problems).toEqual([])
    expect(main.operations).toBeGreaterThanOrEqual(2)
    const fixture = lintContracts(fixtureContracts(), FIXTURE_SET.apps, seen)
    expect(fixture.problems).toEqual([])
    expect(fixture.operations).toBe(5)
  })

  it('每条规则在下面都有故意违规的例子', () => {
    /* 下面的 describe 一条规则一段；这里把规则清单钉住，加了规则而没有加例子时这里先失败 */
    expect(Object.keys(RULES).sort()).toEqual(
      ['app', 'envelope', 'idString', 'identity', 'operationId', 'pathParam', 'prefix', 'ref', 'stub', 'token', 'unsupported', 'version', 'yaml'].sort(),
    )
  })
})

describe('每个操作有唯一的 operationId', () => {
  it('没有 operationId', () => {
    expectOnly('operationId', { doc: (d) => delete listOp(d).operationId }, '没有 operationId')
  })

  it('同一个文件里重复', () => {
    expectOnly('operationId', { doc: (d) => (itemOp(d).operationId = 'listThings') }, '重复')
  })

  it('两个文件之间重复', () => {
    const a = parseContract(GOOD, 'sdp-biz-api', 'contracts/openapi/sdp-biz-api.yaml')
    const b = parseContract(GOOD.replaceAll('/api/biz/', '/api/upstream/').replace('title: sdp-biz-api', 'title: sdp-upstream-api'), 'sdp-upstream-api', 'contracts/openapi/sdp-upstream-api.yaml')
    const r = lintContracts([a, b], APPS)
    expect(rulesOf(r)).toEqual(['operationId'])
    expect(r.problems).toHaveLength(2)
    expect(messages(r)).toContain('contracts/openapi/sdp-biz-api.yaml 里已经有了')
  })

  it('不能当方法名的写法', () => {
    expectOnly('operationId', { doc: (d) => (listOp(d).operationId = 'list-things') })
    expectOnly('operationId', { doc: (d) => (listOp(d).operationId = 'ListThings') })
  })
})

describe('地址以应用的前缀开头', () => {
  it('写到了别的应用的前缀下', () => {
    expectOnly('prefix', { doc: (d) => { d.paths['/api/upstream/things'] = d.paths[LIST]; delete d.paths[LIST] } }, '/api/biz/')
  })

  it('没有 /api 前缀', () => {
    expectOnly('prefix', { doc: (d) => { d.paths['/biz/things'] = d.paths[LIST]; delete d.paths[LIST] } })
  })

  it('前缀只是开头几个字一样也不行', () => {
    expectOnly('prefix', { doc: (d) => { d.paths['/api/bizarre/things'] = d.paths[LIST]; delete d.paths[LIST] } })
  })
})

describe('替身专用的地址不进契约', () => {
  it('/stub/ 下的地址', () => {
    expectOnly('stub', { doc: (d) => { d.paths['/stub/identity/login'] = d.paths[LIST]; delete d.paths[LIST] } }, '/stub/')
  })

  it('应用前缀下面的 stub 也不行', () => {
    expectOnly('stub', { doc: (d) => { d.paths['/api/biz/stub/login'] = d.paths[LIST]; delete d.paths[LIST] } })
  })
})

describe('响应是统一结构', () => {
  it('直接返回数据，没有包一层', () => {
    expectOnly('envelope', { doc: (d) => (listOp(d).responses['200'].content['application/json'].schema = { $ref: '#/components/schemas/Thing' }) }, 'code、message、requestId、data')
  })

  it('少了 requestId', () => {
    expectOnly('envelope', { doc: (d) => { delete schemas(d).ThingResponse.properties.requestId; schemas(d).ThingResponse.required = ['code', 'message', 'data'] } }, '缺少 requestId')
  })

  it('多了别的字段', () => {
    expectOnly('envelope', { doc: (d) => (schemas(d).ThingResponse.properties.total = { type: 'integer' }) }, '多了 total')
  })

  it('code 不是整数', () => {
    expectOnly('envelope', { doc: (d) => (schemas(d).ThingResponse.properties.code = { type: 'string' }) }, 'code 的类型是 integer')
  })

  it('code、message、requestId 没有写成必有', () => {
    expectOnly('envelope', { doc: (d) => (schemas(d).ThingResponse.required = ['code', 'data']) }, 'message 是必有的')
  })

  it('成功的响应里 data 没有写成必有', () => {
    expectOnly('envelope', { doc: (d) => (schemas(d).ThingResponse.required = ['code', 'message', 'requestId']) }, 'data 是必有的')
  })

  it('出错的响应里 data 不是空', () => {
    expectOnly('envelope', { doc: (d) => (schemas(d).ErrorResponse.properties.data = { type: 'string' }) }, "type: 'null'")
  })

  it('出错的响应也要是统一结构', () => {
    expectOnly('envelope', { doc: (d) => (listOp(d).responses['401'] = { description: '没有登录' }) }, '成功和失败都是统一结构')
  })

  it('没有成功的响应，或者有两个', () => {
    expectOnly('envelope', { doc: (d) => delete listOp(d).responses['200'] }, '现在有 0 个')
    expectOnly('envelope', { doc: (d) => (listOp(d).responses['201'] = listOp(d).responses['200']) }, '现在有 2 个')
  })
})

describe('标识一律是字符串', () => {
  it('返回的字段', () => {
    expectOnly('idString', { doc: (d) => (schemas(d).Thing.properties.thingId = { type: 'integer', format: 'int64' }) }, 'thingId')
  })

  it('请求体里的字段', () => {
    expectOnly('idString', { doc: (d) => (schemas(d).ThingUpdate.properties.parentId = { type: 'integer' }) })
  })

  it('查询参数', () => {
    expectOnly('idString', { doc: (d) => listOp(d).parameters.push({ name: 'categoryId', in: 'query', schema: { type: 'integer' } }) })
  })

  it('一组标识要是字符串的数组', () => {
    expectOnly('idString', { doc: (d) => (schemas(d).Thing.properties.partIds = { type: 'array', items: { type: 'integer' } }) }, '字符串的数组')
    expectOnly('idString', { doc: (d) => (schemas(d).Thing.properties.partIds = { type: 'string' }) })
  })

  it('下划线、连字符的写法也认', () => {
    expectOnly('idString', { doc: (d) => (schemas(d).Thing.properties.parent_id = { type: 'number' }) })
  })

  it('字符串的标识、可以为空的字符串标识、字符串数组不报', () => {
    const r = lintWith({
      doc: (d) => {
        schemas(d).Thing.properties.parentId = { type: ['string', 'null'] }
        schemas(d).Thing.properties.partIds = { type: 'array', items: { type: 'string' } }
        /* 名字里有 id 但不是以它结尾的不算标识 */
        schemas(d).Thing.properties.idleDays = { type: 'integer' }
        schemas(d).Thing.properties.width = { type: 'number' }
      },
    })
    expect(r.problems).toEqual([])
  })
})

describe('请求里不带企业标识、用户标识、角色', () => {
  it('查询参数', () => {
    expectOnly('identity', { doc: (d) => listOp(d).parameters.push({ name: 'enterpriseId', in: 'query', schema: { type: 'string' } }) }, '企业标识')
    expectOnly('identity', { doc: (d) => listOp(d).parameters.push({ name: 'userId', in: 'query', schema: { type: 'string' } }) }, '用户标识')
    expectOnly('identity', { doc: (d) => listOp(d).parameters.push({ name: 'role', in: 'query', schema: { type: 'string' } }) }, '角色')
  })

  it('请求体里的字段，包括引用进来的和嵌在数组里的', () => {
    expectOnly('identity', { doc: (d) => (schemas(d).ThingUpdate.properties.orgId = { type: 'string' }) }, 'orgId')
    expectOnly('identity', { doc: (d) => (schemas(d).ThingUpdate.properties.parts.items.properties.operatorId = { type: 'string' }) }, 'operatorId')
    expectOnly('identity', { doc: (d) => (schemas(d).ThingUpdate.properties.roleCodes = { type: 'array', items: { type: 'string' } }) })
    expectOnly('identity', { doc: (d) => (schemas(d).ThingUpdate.properties.account = { type: 'string' }) })
  })

  it('请求头（同时报出工具不支持请求头参数）', () => {
    const r = lintWith({ doc: (d) => listOp(d).parameters.push({ name: 'X-Enterprise-Id', in: 'header', schema: { type: 'string' } }) })
    expect(rulesOf(r)).toEqual(['identity', 'unsupported'])
    expect(messages(r)).toContain('请求头“X-Enterprise-Id”是企业标识')
  })

  it('换个前缀、换个写法也拦得住', () => {
    for (const name of ['currentUserId', 'ownerEnterpriseId', 'enterprise_id', 'tenantId', 'companyId', 'entId', 'orgCode', 'uid', 'loginName', 'roleIds', 'roles', 'userIds']) {
      expect(identityKind(name), name).not.toBeNull()
    }
  })

  it('不是身份字段的名字不误报', () => {
    for (const name of ['portal', 'orderId', 'productName', 'bankAccount', 'accountName', 'enterpriseName', 'keyword', 'page', 'brandId', 'categoryId', 'userName', 'roleplay', 'province']) {
      expect(identityKind(name), name).toBeNull()
    }
  })

  it('返回的字段里可以有这些名字（只查请求）', () => {
    const r = lintWith({ doc: (d) => { schemas(d).Thing.properties.enterpriseId = { type: 'string' }; schemas(d).Thing.properties.roles = { type: 'array', items: { type: 'string' } } } })
    expect(r.problems).toEqual([])
  })

  it('路径参数不查：路径里的标识指的是被操作的对象', () => {
    const r = lintWith({ text: (y) => y.replaceAll('thingId', 'enterpriseId') })
    expect(r.problems).toEqual([])
  })

  it('确实指的是被操作的对象时，写 x-sdp-target 说明就放行，并且列出来', () => {
    const r = lintWith({ doc: (d) => (schemas(d).ThingUpdate.properties.userId = { type: 'string', 'x-sdp-target': '被移出企业的那名成员，不是当前登录的人' }) })
    expect(r.problems).toEqual([])
    expect(r.exemptions).toEqual([{ file: 'contracts/openapi/sdp-biz-api.yaml', where: `POST ${ITEM} 请求体.userId`, reason: '被移出企业的那名成员，不是当前登录的人' }])
  })

  it('x-sdp-target 不写说明不算数', () => {
    const r = expectOnly('identity', { doc: (d) => listOp(d).parameters.push({ name: 'enterpriseId', in: 'query', schema: { type: 'string' }, 'x-sdp-target': ' ' }) })
    expect(r.exemptions).toEqual([])
  })
})

describe('请求里不带令牌', () => {
  it('查询参数、请求体', () => {
    expectOnly('token', { doc: (d) => listOp(d).parameters.push({ name: 'token', in: 'query', schema: { type: 'string' } }) }, '令牌')
    expectOnly('token', { doc: (d) => (schemas(d).ThingUpdate.properties.accessToken = { type: 'string' }) })
  })

  it('请求头', () => {
    const r = lintWith({ doc: (d) => listOp(d).parameters.push({ name: 'Authorization', in: 'header', schema: { type: 'string' } }) })
    expect(rulesOf(r)).toEqual(['token', 'unsupported'])
  })

  it('名字的判断', () => {
    for (const name of ['token', 'accessToken', 'refresh_token', 'X-Auth-Token', 'Authorization', 'Cookie', 'sessionId', 'jwt']) expect(isTokenName(name), name).toBe(true)
    for (const name of ['tokenCount', 'uploadTokenUrl', 'cookieConsent', 'author']) expect(isTokenName(name), name).toBe(false)
    expect(words('X-Enterprise-Id')).toEqual(['x', 'enterprise', 'id'])
    expect(words('ownerEnterpriseID')).toEqual(['owner', 'enterprise', 'id'])
  })
})

describe('引用找得到', () => {
  it('引用的 schema 不存在', () => {
    expectOnly('ref', { doc: (d) => (schemas(d).ThingResponse.properties.data = { $ref: '#/components/schemas/Nothing' }) }, '不存在')
  })

  it('引用别的文件', () => {
    expectOnly('ref', { doc: (d) => (schemas(d).ThingResponse.properties.data = { $ref: './common.yaml#/components/schemas/Thing' }) }, '只支持引用本文件')
  })
})

describe('路径参数与地址对得上', () => {
  it('地址里有 {…}，却没有声明', () => {
    expectOnly('pathParam', { doc: (d) => (itemOp(d).parameters = []) }, '{thingId} 没有在 parameters 里声明')
  })

  it('声明了路径参数，地址里却没有', () => {
    expectOnly('pathParam', { doc: (d) => itemOp(d).parameters.push({ name: 'partNo', in: 'path', required: true, schema: { type: 'string' } }) }, '地址里没有 {partNo}')
  })

  it('路径参数没有写必填', () => {
    expectOnly('pathParam', { doc: (d) => delete itemOp(d).parameters[0].required }, 'required: true')
  })
})

describe('OpenAPI 的版本、文件名和应用名', () => {
  it('不是 3.1', () => {
    expectOnly('version', { text: (y) => y.replace('openapi: 3.1.0', 'openapi: 3.0.3') }, '3.1.x')
  })

  it('文件名不是已登记的应用', () => {
    const r = lintWith({ app: 'sdp-other-api' })
    expect(rulesOf(r)).toEqual(['app'])
    expect(messages(r)).toContain('不是已登记的应用')
  })

  it('info.title 和文件名不一致', () => {
    expectOnly('app', { text: (y) => y.replace('title: sdp-biz-api', 'title: 业务接口') }, 'info.title')
  })
})

describe('YAML 的写法', () => {
  it('不加引号时两种解析器读出来不一样的值', () => {
    expectOnly('yaml', { text: (y) => y.replace('summary: 列表', 'summary: 列表\n      deprecated: no') }, '要加引号')
    expectOnly('yaml', { text: (y) => y.replace('summary: 列表', 'summary: 列表\n      description: 2026-11-29') }, '要加引号')
    expectOnly('yaml', { text: (y) => y.replace('summary: 列表', 'summary: 列表\n      description: 0777') }, '要加引号')
    expectOnly('yaml', { text: (y) => y.replace('summary: 列表', 'summary: 列表\n      description: 12:30') }, '要加引号')
  })

  it('加了引号就没有问题', () => {
    expect(lintWith({ text: (y) => y.replace('summary: 列表', "summary: 列表\n      description: '2026-11-29'") }).problems).toEqual([])
  })

  it('锚点和别名', () => {
    expectOnly('yaml', { text: (y) => y.replace("type: [number, 'null']", "type: &w [number, 'null']").replace('partName:\n                type: string', 'partName:\n                type: *w') }, '锚点和别名')
  })

  it('同一层里键重复', () => {
    expectOnly('yaml', { text: (y) => y.replace('summary: 列表', 'summary: 列表\n      summary: 又一个') }, 'YAML 解析失败')
  })

  it('不是合法的 YAML', () => {
    expectOnly('yaml', { text: () => 'openapi: [3.1.0' })
  })
})

describe('工具不支持的写法直接报出来', () => {
  const cases: [string, (d: Doc) => void, RegExp][] = [
    ['allOf', (d) => (schemas(d).Thing.allOf = [{ $ref: '#/components/schemas/ThingUpdate' }]), /不支持“allOf”/],
    ['两种类型的联合', (d) => (schemas(d).Thing.properties.name = { type: ['string', 'number'] }), /只能是一种类型/],
    ['oneOf 不是“某个类型或 null”', (d) => (schemas(d).Thing.properties.name = { oneOf: [{ type: 'string' }, { type: 'number' }] }), /某个类型或 null/],
    ['没有写类型', (d) => (schemas(d).Thing.properties.name = { description: '名称' }), /要写 type/],
    ['additionalProperties: true', (d) => (schemas(d).Thing.properties.extra = { type: 'object', additionalProperties: true }), /additionalProperties 要写成 schema/],
    ['数组没有 items', (d) => (schemas(d).Thing.properties.tags = { type: 'array' }), /数组要写 items/],
    ['required 里有不存在的字段', (d) => schemas(d).Thing.required.push('color'), /不在 properties 里/],
    ['请求头参数', (d) => listOp(d).parameters.push({ name: 'X-Trace', in: 'header', schema: { type: 'string' } }), /不支持“header”/],
    ['Cookie 参数', (d) => listOp(d).parameters.push({ name: 'theme', in: 'cookie', schema: { type: 'string' } }), /不支持“cookie”/],
    ['参数用 $ref', (d) => listOp(d).parameters.push({ $ref: '#/components/parameters/Page' }), /不支持用 \$ref 引用参数/],
    ['地址一级的公共参数', (d) => (d.paths[LIST].parameters = []), /参数要写在各个操作里/],
    ['查询参数是对象', (d) => listOp(d).parameters.push({ name: 'filter', in: 'query', schema: { type: 'object', properties: { a: { type: 'string' } } } }), /查询参数只支持/],
    ['路径参数不是字符串', (d) => { d.paths['/api/biz/things/{year}'] = d.paths[ITEM]; delete d.paths[ITEM]; itemOp2(d).parameters[0] = { name: 'year', in: 'path', required: true, schema: { type: 'integer' } } }, /路径参数的类型只支持 string/],
    ['GET 带请求体', (d) => (listOp(d).requestBody = itemOp(d).requestBody), /GET 请求不带请求体/],
    ['请求体可有可无', (d) => (itemOp(d).requestBody.required = false), /required: true/],
    ['上传文件的请求体', (d) => (itemOp(d).requestBody.content = { 'multipart/form-data': { schema: { type: 'object' } } }), /只支持 application\/json/],
    ['下载文件的响应', (d) => (listOp(d).responses['200'].content = { 'application/octet-stream': { schema: { type: 'string' } } }), /只支持 application\/json/],
    ['default 响应', (d) => (listOp(d).responses.default = listOp(d).responses['401']), /具体的 HTTP 状态码/],
    ['components 下的其他内容', (d) => (d.components.securitySchemes = {}), /只支持 schemas/],
    ['顶层的 servers', (d) => (d.servers = [{ url: 'http://localhost' }]), /顶层不支持“servers”/],
    ['schema 的名字不能当类型名', (d) => (schemas(d).thing_part = { type: 'string' }), /以大写字母开头/],
    ['操作里的 security', (d) => (listOp(d).security = []), /操作里不支持“security”/],
  ]
  it.each(cases)('%s', (_name, change, text) => {
    expectOnly('unsupported', { doc: change }, text)
  })
})
