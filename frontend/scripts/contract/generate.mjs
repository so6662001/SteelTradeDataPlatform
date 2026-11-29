/* 由契约生成前端的类型和请求方法。
 * 每份契约生成一个文件（应用名.ts）：components.schemas 里的类型，加上每个操作一个请求方法（名字取 operationId）。
 * 另外生成一个 operations.ts：全部操作的清单，mock 层和测试用。
 * 生成的内容只由契约决定，同一份契约每次生成的结果逐字节相同（pnpm check 靠这一点比对）。
 *
 * 只认 lint.mjs 放行的写法；遇到别的写法直接报错，不猜。 */
import { API_BASE } from './config.mjs'
import { jsonSchemaOf, operationsOf, refName, successResponse, unwrap } from './schema.mjs'

const ENVELOPE_FIELDS = ['code', 'message', 'requestId', 'data']
const IDENT = /^[A-Za-z_$][A-Za-z0-9_$]*$/

const lit = (v) => (typeof v === 'string' ? "'" + v.replace(/\\/g, '\\\\').replace(/'/g, "\\'") + "'" : String(v))
const key = (name) => (IDENT.test(name) ? name : lit(name))
const access = (obj, name) => (IDENT.test(name) ? `${obj}.${name}` : `${obj}[${lit(name)}]`)
const pascal = (s) => s.charAt(0).toUpperCase() + s.slice(1)
const namespaceOf = (app) => app.split(/[^A-Za-z0-9]+/).filter((w) => w).map(pascal).join('')

/** 说明文字写成注释。多行的说明保持分行 */
function doc(text, indent = '') {
  if (typeof text !== 'string' || !text.trim()) return ''
  const lines = text.trim().replace(/\*\//g, '*\\/').split('\n').map((l) => l.trimEnd())
  if (lines.length === 1) return `${indent}/** ${lines[0]} */\n`
  return `${indent}/**\n${lines.map((l) => `${indent} * ${l}`.trimEnd()).join('\n')}\n${indent} */\n`
}

/** schema 是不是统一响应结构（code、message、requestId、data）。这种 schema 不生成类型：请求方法返回的是解开以后的 data */
function isEnvelope(schema) {
  const names = Object.keys(schema?.properties ?? {})
  return names.length === ENVELOPE_FIELDS.length && ENVELOPE_FIELDS.every((f) => names.includes(f))
}

/** 一个 schema 写成 TypeScript 的类型 */
function typeOf(schema, indent) {
  if (schema.$ref !== undefined) {
    const name = refName(schema.$ref)
    if (name === null) throw new Error(`不支持的引用：${schema.$ref}`)
    return name
  }
  for (const k of ['oneOf', 'anyOf']) {
    if (Array.isArray(schema[k])) {
      const other = schema[k].find((s) => s.type !== 'null')
      return `${wrap(typeOf(other, indent))} | null`
    }
  }
  const raw = Array.isArray(schema.type) ? schema.type : [schema.type]
  const nullable = raw.includes('null')
  const kind = raw.find((t) => t !== 'null')
  let base
  if (kind === undefined) base = nullable ? '' : 'unknown'
  else if (schema.enum) base = schema.enum.map(lit).join(' | ')
  else if (kind === 'string') base = 'string'
  else if (kind === 'number' || kind === 'integer') base = 'number'
  else if (kind === 'boolean') base = 'boolean'
  else if (kind === 'array') base = `${wrap(typeOf(schema.items, indent))}[]`
  else if (kind === 'object') base = objectType(schema, indent)
  else throw new Error(`不支持的类型：${kind}`)
  if (!nullable) return base
  return base ? `${wrap(base, true)} | null` : 'null'
}

/** 联合类型要放进数组时先加括号。只看最外层的 |，对象类型里面的不算 */
function wrap(type, keepUnion = false) {
  if (keepUnion) return type
  let depth = 0
  for (let i = 0; i < type.length; i++) {
    const ch = type[i]
    if (ch === '{' || ch === '(' || ch === '<' || ch === '[') depth++
    else if (ch === '}' || ch === ')' || ch === '>' || ch === ']') depth--
    else if (ch === '|' && depth === 0) return `(${type})`
  }
  return type
}

function objectType(schema, indent) {
  if (schema.additionalProperties && typeof schema.additionalProperties === 'object') {
    return `Record<string, ${typeOf(schema.additionalProperties, indent)}>`
  }
  const props = Object.entries(schema.properties ?? {})
  if (!props.length) return 'Record<string, never>'
  return `{\n${members(schema, indent + '  ')}${indent}}`
}

function members(schema, indent) {
  const required = Array.isArray(schema.required) ? schema.required : []
  return Object.entries(schema.properties ?? {})
    .map(([name, prop]) => `${doc(prop.description, indent)}${indent}${key(name)}${required.includes(name) ? '' : '?'}: ${typeOf(prop, indent)}\n`)
    .join('')
}

function declaration(name, schema) {
  const head = doc(schema.description)
  const isPlainObject = schema.type === 'object' && !schema.additionalProperties
  if (isPlainObject) {
    const body = members(schema, '  ')
    return `${head}export interface ${name} {\n${body}}\n`
  }
  return `${head}export type ${name} = ${typeOf(schema, '')}\n`
}

/**
 * 一份契约里每个操作的要点：生成请求方法、生成操作清单、mock 的一致性测试都从这里取。
 * @returns {{ id: string, method: string, path: string, summary: string, description: string, tags: string[],
 *   pathParams: any[], queryParams: any[], bodySchema: any, dataSchema: any, status: string }[]}
 */
export function describeOperations(contractDoc) {
  return operationsOf(contractDoc).map(({ path, method, op }) => {
    const params = Array.isArray(op.parameters) ? op.parameters : []
    const success = successResponse(op)
    if (!success) throw new Error(`${method.toUpperCase()} ${path} 没有成功的响应`)
    const envelope = unwrap(contractDoc, jsonSchemaOf(success[1])).schema
    return {
      id: op.operationId,
      method: method.toUpperCase(),
      path,
      summary: typeof op.summary === 'string' ? op.summary.trim() : '',
      description: typeof op.description === 'string' ? op.description.trim() : '',
      tags: Array.isArray(op.tags) ? op.tags : [],
      pathParams: params.filter((p) => p.in === 'path'),
      queryParams: params.filter((p) => p.in === 'query'),
      bodySchema: op.requestBody ? jsonSchemaOf(op.requestBody) : undefined,
      dataSchema: envelope?.properties?.data ?? { type: 'null' },
      status: success[0],
    }
  })
}

function paramsInterface(name, o) {
  const all = [...o.pathParams, ...o.queryParams]
  const body = all
    .map((p) => `${doc(p.description, '  ')}  ${key(p.name)}${p.required === true ? '' : '?'}: ${typeOf(p.schema, '  ')}\n`)
    .join('')
  return `/** ${o.id} 的参数 */\nexport interface ${name} {\n${body}}\n`
}

function requestFunction(o, paramsName, bodyType, dataType) {
  const hasParams = o.pathParams.length + o.queryParams.length > 0
  const allOptional = hasParams && [...o.pathParams, ...o.queryParams].every((p) => p.required !== true)
  const args = []
  if (hasParams) args.push(allOptional && bodyType === null ? `params: ${paramsName} = {}` : `params: ${paramsName}`)
  if (bodyType !== null) args.push(`body: ${bodyType}`)
  args.push('options?: ApiCallOptions')

  if (!o.path.startsWith(API_BASE + '/')) throw new Error(`${o.path} 不在 ${API_BASE}/ 下`)
  const rel = o.path.slice(API_BASE.length)
  const url = o.pathParams.length
    ? '`' + rel.replace(/\{([^}]+)\}/g, (_m, n) => '${encodeURIComponent(String(' + access('params', n) + '))}') + '`'
    : lit(rel)

  const fields = ['...options', `method: ${lit(o.method)}`, `operationId: ${lit(o.id)}`]
  if (o.pathParams.length) fields.push(`pathParams: { ${o.pathParams.map((p) => `${key(p.name)}: String(${access('params', p.name)})`).join(', ')} }`)
  if (o.queryParams.length) fields.push(`query: { ${o.queryParams.map((p) => `${key(p.name)}: ${access('params', p.name)}`).join(', ')} }`)
  if (bodyType !== null) fields.push('body')

  const title = [o.summary, `${o.method} ${o.path}`].filter((x) => x).join('。')
  const comment = doc(o.description ? `${title}\n\n${o.description}` : title)
  return (
    `${comment}export function ${o.id}(${args.join(', ')}): Promise<${dataType}> {\n` +
    `  return request<${dataType}>(${url}, { ${fields.join(', ')} })\n}\n`
  )
}

const header = (source) =>
  `/* 由契约生成，不要手改。\n * 来源：${source}\n * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。 */\n`

/**
 * 生成一份契约对应的文件内容。
 * @param {import('./load.mjs').Contract} contract
 * @param {string} requestModule 请求层的引入路径
 */
export function generateApp(contract, requestModule = '@/request') {
  const { doc: c, app } = contract
  const schemas = c.components?.schemas ?? {}
  const ops = describeOperations(c)
  const used = new Set(Object.keys(schemas))
  const parts = [header(contract.file) + `import { request, type ApiCallOptions } from '${requestModule}'\n`]

  for (const [name, schema] of Object.entries(schemas)) {
    if (isEnvelope(schema)) continue
    parts.push(declaration(name, schema))
  }

  const opTypes = []
  for (const o of ops) {
    const hasParams = o.pathParams.length + o.queryParams.length > 0
    const paramsName = pascal(o.id) + 'Params'
    if (hasParams) {
      if (used.has(paramsName)) throw new Error(`${app}：${o.id} 的参数类型要叫 ${paramsName}，和已有的名字重复了`)
      used.add(paramsName)
      parts.push(paramsInterface(paramsName, o))
    }
    const bodyType = o.bodySchema === undefined ? null : typeOf(o.bodySchema, '')
    const dataType = typeOf(o.dataSchema, '')
    parts.push(requestFunction(o, paramsName, bodyType, dataType))
    opTypes.push(`  ${o.id}: { params: ${hasParams ? paramsName : 'undefined'}; body: ${bodyType ?? 'undefined'}; data: ${wrap(dataType, true)} }\n`)
  }

  if (used.has('Operations')) throw new Error(`${app}：schema 不能叫 Operations，这个名字留给操作清单`)
  parts.push(`/** 这份契约里每个操作的参数、请求体、成功时返回的 data */\nexport interface Operations {\n${opTypes.join('')}}\n`)
  return parts.join('\n')
}

/**
 * 生成操作清单 operations.ts。
 * @param {import('./load.mjs').Contract[]} contracts
 * @param {string} title 这一组契约的名字
 */
export function generateOperations(contracts, title) {
  const imports = contracts.map((c) => `import type { Operations as ${namespaceOf(c.app)} } from './${c.app}'\n`).join('')
  const union = contracts.length ? contracts.map((c) => namespaceOf(c.app)).join(' & ') : 'Record<never, never>'
  const rows = contracts.flatMap((c) =>
    describeOperations(c.doc).map(
      (o) => `  ${o.id}: { app: ${lit(c.app)}, method: ${lit(o.method)}, path: ${lit(o.path)}, status: ${Number(o.status)}, tags: [${o.tags.map(lit).join(', ')}], summary: ${lit(o.summary)} },\n`,
    ),
  )
  return (
    `/* 由契约生成，不要手改。\n * 来源：${title}（${contracts.map((c) => c.file).join('、') || '还没有契约文件'}）\n` +
    ` * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。\n` +
    ` * 这里是全部操作的清单，mock 层和测试用；页面发请求用各应用文件里的请求方法。 */\n` +
    imports +
    `\n/** 每个操作的参数、请求体、成功时返回的 data，键是 operationId */\nexport type OperationTypes = ${union}\n` +
    `\nexport type OperationId = keyof OperationTypes\n` +
    `\nexport interface OperationMeta {\n  /** 哪个后端应用的接口 */\n  app: string\n  method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'\n  /** 契约里的完整地址 */\n  path: string\n  /** 成功时的 HTTP 状态 */\n  status: number\n  tags: readonly string[]\n  summary: string\n}\n` +
    `\nexport const OPERATIONS: { readonly [K in OperationId]: OperationMeta } = {\n${rows.join('')}}\n`
  )
}

/**
 * 一组契约要生成的全部文件：文件名 → 内容。
 * @param {import('./load.mjs').Contract[]} contracts
 * @param {string} title
 * @returns {Record<string, string>}
 */
export function generateSet(contracts, title, requestModule = '@/request') {
  /** @type {Record<string, string>} */
  const files = {}
  for (const c of contracts) files[c.app + '.ts'] = generateApp(c, requestModule)
  files['operations.ts'] = generateOperations(contracts, title)
  return files
}
