/* 按契约里的 schema 检查一个值：字段、类型、必填、枚举、能不能是 null、长度和取值范围。
 * mock 的一致性测试用它核对“mock 返回的内容符合契约”。只认 lint.mjs 放行的写法。
 * 契约里没有写的字段一律算错（多返回一个字段也是和契约不一致）。 */
import { deref, jsonSchemaOf } from './schema.mjs'
import { describeOperations } from './generate.mjs'

const typeName = (v) => (v === null ? 'null' : Array.isArray(v) ? 'array' : typeof v === 'number' ? (Number.isInteger(v) ? 'integer' : 'number') : typeof v)

const FORMATS = {
  date: /^\d{4}-\d{2}-\d{2}$/,
  'date-time': /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|[+-]\d{2}:\d{2})$/,
}

/**
 * @param {unknown} value 要检查的值
 * @param {any} schema 契约里的 schema
 * @param {any} doc 整份契约（解引用用）
 * @param {string} [path] 给人看的位置
 * @returns {string[]} 不符合的地方；符合时是空的
 */
export function validateValue(value, schema, doc, path = 'data') {
  const out = []
  check(value, schema, doc, path, out)
  return out
}

function check(value, schema, doc, path, out) {
  if (!schema || typeof schema !== 'object') {
    out.push(`${path}：契约里没有 schema`)
    return
  }
  if (schema.$ref !== undefined) {
    const target = deref(doc, schema.$ref)
    if (!target) out.push(`${path}：契约里的引用 ${schema.$ref} 找不到`)
    else check(value, target, doc, path, out)
    return
  }
  for (const k of ['oneOf', 'anyOf']) {
    if (Array.isArray(schema[k])) {
      if (value === null) return
      check(value, schema[k].find((s) => s.type !== 'null'), doc, path, out)
      return
    }
  }
  const types = Array.isArray(schema.type) ? schema.type : schema.type === undefined ? [] : [schema.type]
  if (value === undefined) {
    out.push(`${path}：没有值`)
    return
  }
  if (value === null) {
    if (!types.includes('null')) out.push(`${path}：是 null，契约里它不能是 null`)
    return
  }
  const kind = types.find((t) => t !== 'null')
  const actual = typeName(value)
  if (kind === undefined) {
    out.push(`${path}：契约里它只能是 null，现在是 ${actual}`)
    return
  }
  if (!(actual === kind || (kind === 'number' && actual === 'integer'))) {
    out.push(`${path}：类型是 ${actual}，契约里是 ${kind}`)
    return
  }
  if (schema.enum && !schema.enum.includes(value)) out.push(`${path}：值 ${JSON.stringify(value)} 不在契约的枚举里（${schema.enum.join('、')}）`)

  if (kind === 'string') {
    if (schema.minLength !== undefined && value.length < schema.minLength) out.push(`${path}：长度 ${value.length}，小于契约的下限 ${schema.minLength}`)
    if (schema.maxLength !== undefined && value.length > schema.maxLength) out.push(`${path}：长度 ${value.length}，超过契约的上限 ${schema.maxLength}`)
    if (schema.pattern !== undefined && !new RegExp(schema.pattern).test(value)) out.push(`${path}：不符合契约的格式 ${schema.pattern}`)
    const format = FORMATS[schema.format]
    if (format && !format.test(value)) out.push(`${path}：${JSON.stringify(value)} 不是契约要求的 ${schema.format} 格式`)
  } else if (kind === 'number' || kind === 'integer') {
    if (!Number.isFinite(value)) out.push(`${path}：不是有限的数值`)
    if (schema.minimum !== undefined && value < schema.minimum) out.push(`${path}：${value} 小于契约的下限 ${schema.minimum}`)
    if (schema.maximum !== undefined && value > schema.maximum) out.push(`${path}：${value} 超过契约的上限 ${schema.maximum}`)
    if (schema.format === 'int32' && (value < -2147483648 || value > 2147483647)) out.push(`${path}：${value} 超出了 int32 的范围`)
  } else if (kind === 'array') {
    if (schema.minItems !== undefined && value.length < schema.minItems) out.push(`${path}：有 ${value.length} 项，少于契约的下限 ${schema.minItems}`)
    if (schema.maxItems !== undefined && value.length > schema.maxItems) out.push(`${path}：有 ${value.length} 项，超过契约的上限 ${schema.maxItems}`)
    value.forEach((item, i) => check(item, schema.items, doc, `${path}[${i}]`, out))
  } else if (kind === 'object') {
    if (schema.additionalProperties && typeof schema.additionalProperties === 'object') {
      for (const [k, v] of Object.entries(value)) check(v, schema.additionalProperties, doc, `${path}.${k}`, out)
      return
    }
    const props = schema.properties ?? {}
    const required = Array.isArray(schema.required) ? schema.required : []
    for (const name of required) if (value[name] === undefined) out.push(`${path}.${name}：契约里是必有的，现在没有`)
    for (const [k, v] of Object.entries(value)) {
      if (v === undefined) continue
      if (!(k in props)) out.push(`${path}.${k}：契约里没有这个字段`)
      else check(v, props[k], doc, `${path}.${k}`, out)
    }
  }
}

/**
 * 在一组契约里按 operationId 找操作。
 * @param {import('./load.mjs').Contract[]} contracts
 * @param {string} operationId
 */
export function findOperation(contracts, operationId) {
  for (const c of contracts) {
    const o = describeOperations(c.doc).find((x) => x.id === operationId)
    if (o) return { contract: c, operation: o, raw: c.doc.paths[o.path][o.method.toLowerCase()] }
  }
  return null
}

/**
 * 检查一次请求（参数和请求体）符不符合契约。
 * @param {NonNullable<ReturnType<typeof findOperation>>} found
 * @param {{ params?: Record<string, unknown>, body?: unknown }} req
 * @returns {string[]}
 */
export function validateRequest(found, req) {
  const { contract, operation: o } = found
  const out = []
  const params = req.params ?? {}
  const declared = [...o.pathParams, ...o.queryParams]
  for (const p of declared) {
    const v = params[p.name]
    if (v === undefined || v === null) {
      if (p.required === true) out.push(`参数 ${p.name}：契约里是必填的，现在没有`)
      continue
    }
    check(v, p.schema, contract.doc, `参数 ${p.name}`, out)
  }
  for (const k of Object.keys(params)) if (params[k] !== undefined && !declared.some((p) => p.name === k)) out.push(`参数 ${k}：契约里没有这个参数`)
  if (o.bodySchema === undefined) {
    if (req.body !== undefined) out.push('请求体：契约里这个操作没有请求体')
  } else {
    check(req.body, o.bodySchema, contract.doc, '请求体', out)
  }
  return out
}

/**
 * 检查一个完整的响应（HTTP 状态加统一结构的响应体）符不符合契约里这个操作的响应。
 * 契约里没有列出这个状态时（例如 500），只按统一的出错结构检查。
 * @param {NonNullable<ReturnType<typeof findOperation>>} found
 * @param {number} status
 * @param {unknown} body
 * @returns {string[]}
 */
export function validateResponse(found, status, body) {
  const { contract, raw } = found
  const declared = raw.responses?.[String(status)]
  if (declared) return validateValue(body, jsonSchemaOf(declared), contract.doc, `响应 ${status}`)
  if (status >= 200 && status < 300) return [`响应 ${status}：契约里这个操作成功时的状态不是它`]
  return validateValue(body, ERROR_ENVELOPE, contract.doc, `响应 ${status}`)
}

/** 出错时的统一响应结构（backend/README.md“接口的统一约定”）：code 不为 0，data 为空 */
export const ERROR_ENVELOPE = {
  type: 'object',
  required: ['code', 'message', 'requestId'],
  properties: {
    code: { type: 'integer', format: 'int32', minimum: 1 },
    message: { type: 'string', minLength: 1 },
    requestId: { type: 'string', minLength: 1 },
    data: { type: 'null' },
  },
}
