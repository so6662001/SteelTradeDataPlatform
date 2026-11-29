/* 契约检查：把 contracts/README.md 的约定变成自动检查，另外把契约的写法限制在生成器、mock 校验器、
 * 后端的契约一致性比对器三处都认识的范围内（超出范围的写法直接报出来，而不是悄悄生成出不对的东西）。
 *
 * 每条规则有一个编号（RULES 的键）。tests/contract/lint.test.ts 里每条规则都有故意违规的例子。 */
import { METHODS, deref, jsonSchemaOf, operationsOf, refName, unwrap, words } from './schema.mjs'

export const RULES = {
  yaml: 'YAML 的写法',
  version: 'OpenAPI 的版本',
  app: '文件名就是应用名',
  prefix: '地址以应用的前缀开头',
  stub: '替身专用的地址不进契约',
  operationId: '每个操作有唯一的 operationId',
  envelope: '响应是统一结构',
  idString: '标识一律是字符串',
  identity: '请求里不带企业标识、用户标识、角色',
  token: '请求里不带令牌',
  ref: '引用找得到',
  pathParam: '路径参数与地址对得上',
  unsupported: '工具不支持的写法',
}

/**
 * @typedef {object} Problem
 * @property {keyof typeof RULES} rule
 * @property {string} file
 * @property {string} where
 * @property {string} message
 */

/* ---------------------------------------------------------------- 身份字段的清单
 * 按单词比对（userId、user_id、X-User-Id 拆出来都是 user、id），名字以清单里的某一组单词结尾就算，
 * 所以 currentUserId、ownerEnterpriseId 也会被拦下。清单是保守的：宁可多拦。
 * 路径参数不查：路径里的标识指的是被操作的对象（例如运营人员审核某一家企业），不是“我是谁”。
 * 其他位置上确实是“被操作的对象”的，在那个参数或字段上写 x-sdp-target: <说明>，检查放行并在每次检查时列出来。 */
const IDENTITY_WORDS = {
  企业标识: [
    ['enterprise', 'id'], ['enterprise', 'ids'], ['enterprise', 'code'], ['enterprise', 'no'],
    ['ent', 'id'], ['ent', 'ids'], ['org', 'id'], ['org', 'ids'], ['org', 'code'], ['organization', 'id'],
    ['company', 'id'], ['company', 'ids'], ['corp', 'id'], ['tenant', 'id'],
  ],
  用户标识: [
    ['user', 'id'], ['user', 'ids'], ['user', 'code'], ['user', 'account'], ['uid'],
    ['account', 'id'], ['operator', 'id'], ['login', 'name'], ['login', 'id'],
  ],
  角色: [['role'], ['roles'], ['role', 'code'], ['role', 'codes'], ['role', 'id'], ['role', 'ids'], ['role', 'name'], ['role', 'names']],
}
/* 只有整个名字就是它时才算（bankAccount 这类不算） */
const IDENTITY_EXACT = { 用户标识: [['account']] }
const TOKEN_WORDS = [
  ['token'], ['access', 'token'], ['refresh', 'token'], ['id', 'token'], ['auth', 'token'], ['login', 'token'], ['session', 'token'],
  ['x', 'auth', 'token'], ['authorization'], ['cookie'], ['set', 'cookie'], ['session', 'id'], ['jwt'],
]
export const TARGET_MARK = 'x-sdp-target'

const endsWith = (ws, pattern) => ws.length >= pattern.length && pattern.every((w, i) => ws[ws.length - pattern.length + i] === w)
const sameWords = (ws, pattern) => ws.length === pattern.length && endsWith(ws, pattern)

/** 名字是不是身份字段；是的话返回它属于哪一类 */
export function identityKind(name) {
  const ws = words(name)
  for (const [kind, patterns] of Object.entries(IDENTITY_WORDS)) if (patterns.some((p) => endsWith(ws, p))) return kind
  for (const [kind, patterns] of Object.entries(IDENTITY_EXACT)) if (patterns.some((p) => sameWords(ws, p))) return kind
  return null
}

export function isTokenName(name) {
  const ws = words(name)
  return TOKEN_WORDS.some((p) => sameWords(ws, p))
}

/** 名字是不是标识：最后一个单词是 id（单个）或 ids（多个） */
function idKind(name) {
  const ws = words(name)
  const last = ws[ws.length - 1]
  return last === 'id' ? 'one' : last === 'ids' ? 'many' : null
}

/* ---------------------------------------------------------------- 允许的写法 */
const ROOT_KEYS = ['openapi', 'info', 'tags', 'paths', 'components']
const PATH_ITEM_KEYS = [...METHODS, 'summary', 'description']
const OPERATION_KEYS = ['operationId', 'tags', 'summary', 'description', 'parameters', 'requestBody', 'responses', 'deprecated']
const PARAMETER_KEYS = ['name', 'in', 'required', 'description', 'schema', 'deprecated', TARGET_MARK]
const BODY_KEYS = ['required', 'description', 'content']
const RESPONSE_KEYS = ['description', 'content']
const MEDIA_KEYS = ['schema', 'example', 'examples']
const SCHEMA_KEYS = [
  '$ref', 'type', 'enum', 'properties', 'required', 'items', 'additionalProperties', 'oneOf', 'anyOf',
  'description', 'title', 'format', 'default', 'example', 'examples', 'deprecated',
  'minimum', 'maximum', 'minLength', 'maxLength', 'pattern', 'minItems', 'maxItems', TARGET_MARK,
]
const REF_SIBLINGS = ['$ref', 'description', TARGET_MARK]
const TYPES = ['string', 'number', 'integer', 'boolean', 'object', 'array', 'null']
const ENVELOPE_FIELDS = ['code', 'message', 'requestId', 'data']
const JSON_TYPE = 'application/json'

const isObj = (x) => x !== null && typeof x === 'object' && !Array.isArray(x)

/**
 * 检查一份契约。
 * @param {import('./load.mjs').Contract} contract
 * @param {Record<string, string>} apps 应用名 → 地址前缀
 * @returns {{ problems: Problem[], exemptions: { file: string, where: string, reason: string }[], operationIds: string[] }}
 */
export function lintContract(contract, apps) {
  const { app, file, doc } = contract
  /** @type {Problem[]} */
  const problems = []
  const exemptions = []
  const operationIds = []
  const report = (rule, where, message) => problems.push({ rule, file, where, message })

  for (const p of contract.yamlProblems) report('yaml', '', p)
  if (!isObj(doc)) {
    if (!contract.yamlProblems.length) report('yaml', '', '文件内容不是一个对象')
    return { problems, exemptions, operationIds }
  }

  const prefix = apps[app]
  if (prefix === undefined) report('app', '', `文件名“${app}”不是已登记的应用，已登记的是：${Object.keys(apps).join('、')}`)
  if (doc.info?.title !== app) report('app', 'info.title', `info.title 要写应用名“${app}”，现在是“${doc.info?.title ?? ''}”`)
  if (typeof doc.openapi !== 'string' || !/^3\.1\.\d+$/.test(doc.openapi)) report('version', 'openapi', `openapi 要写 3.1.x，现在是“${doc.openapi ?? ''}”`)
  for (const k of Object.keys(doc)) if (!ROOT_KEYS.includes(k)) report('unsupported', k, `顶层不支持“${k}”`)
  for (const k of Object.keys(doc.components ?? {})) if (k !== 'schemas') report('unsupported', 'components.' + k, `components 下只支持 schemas，不支持“${k}”`)

  /* ---------- schema 的写法 */
  const noteTarget = (holder, where) => {
    if (!(TARGET_MARK in holder)) return false
    const reason = holder[TARGET_MARK]
    if (typeof reason !== 'string' || !reason.trim()) {
      report('identity', where, `${TARGET_MARK} 后面要写清楚这个字段指的是谁、为什么不是当前登录的人`)
      return false
    }
    exemptions.push({ file, where, reason: reason.trim() })
    return true
  }

  const checkIdType = (name, schema, where) => {
    const kind = idKind(name)
    if (!kind) return
    const u = unwrap(doc, schema)
    if (kind === 'one') {
      if (u.types.length !== 1 || u.types[0] !== 'string') report('idString', where, `“${name}”是标识，类型要写 string（雪花标识超出了 JavaScript 能精确表示的整数范围），现在是 ${u.types.join('、') || '没有写类型'}`)
    } else {
      const item = u.types[0] === 'array' ? unwrap(doc, u.schema.items) : null
      if (!item || item.types.length !== 1 || item.types[0] !== 'string') report('idString', where, `“${name}”是一组标识，类型要写成字符串的数组`)
    }
  }

  /** 逐层检查一个 schema 的写法（不跟进 $ref：被引用的 schema 在 components 里单独检查） */
  const checkSchema = (schema, where) => {
    if (!isObj(schema)) {
      report('unsupported', where, 'schema 要写成对象')
      return
    }
    if (schema.$ref !== undefined) {
      if (refName(schema.$ref) === null) report('ref', where, `只支持引用本文件的 #/components/schemas/…，现在是“${schema.$ref}”`)
      else if (!deref(doc, schema.$ref)) report('ref', where, `引用的 ${schema.$ref} 不存在`)
      for (const k of Object.keys(schema)) if (!REF_SIBLINGS.includes(k)) report('unsupported', where, `$ref 旁边只能再写 description，不能写“${k}”`)
      return
    }
    for (const k of Object.keys(schema)) if (!SCHEMA_KEYS.includes(k)) report('unsupported', where, `schema 里不支持“${k}”`)
    const types = Array.isArray(schema.type) ? schema.type : schema.type === undefined ? [] : [schema.type]
    for (const t of types) if (!TYPES.includes(t)) report('unsupported', where, `不认识的类型“${t}”`)
    const real = types.filter((t) => t !== 'null')
    if (real.length > 1) report('unsupported', where, `type 只能是一种类型，或者一种类型加 'null'，现在是 ${types.join('、')}`)
    for (const key of ['oneOf', 'anyOf']) {
      if (schema[key] === undefined) continue
      const list = schema[key]
      const ok = Array.isArray(list) && list.length === 2 && list.filter((s) => isObj(s) && s.type === 'null').length === 1
      if (!ok || real.length || schema.properties || schema.items) {
        report('unsupported', where, `${key} 只支持“某个类型或 null”这一种用法：正好两项，其中一项是 type: 'null'，旁边不写别的`)
        continue
      }
      checkSchema(list.find((s) => !(isObj(s) && s.type === 'null')), where)
    }
    const kind = real[0]
    if (!kind && !schema.oneOf && !schema.anyOf && !types.includes('null')) report('unsupported', where, 'schema 要写 type（或者用 $ref 引用）')
    if (schema.enum !== undefined) {
      const want = kind === 'integer' ? 'number' : kind
      if (!Array.isArray(schema.enum) || !schema.enum.length || !['string', 'number'].includes(want) || schema.enum.some((v) => typeof v !== want)) {
        report('unsupported', where, 'enum 只支持字符串或数值，并且每一项的类型要和 type 一致')
      }
    }
    if (kind === 'object') {
      const props = schema.properties
      if (props !== undefined && !isObj(props)) report('unsupported', where, 'properties 要写成对象')
      if (schema.additionalProperties !== undefined && schema.additionalProperties !== false) {
        if (props) report('unsupported', where, '同一个对象不能既写 properties 又写 additionalProperties')
        if (isObj(schema.additionalProperties)) checkSchema(schema.additionalProperties, where + '.*')
        else report('unsupported', where, 'additionalProperties 要写成 schema（值的类型）')
      }
      const names = isObj(props) ? Object.keys(props) : []
      if (schema.required !== undefined) {
        if (!Array.isArray(schema.required)) report('unsupported', where, 'required 要写成字段名的列表')
        else for (const r of schema.required) if (!names.includes(r)) report('unsupported', where, `required 里的“${r}”不在 properties 里`)
      }
      for (const name of names) {
        checkSchema(props[name], where + '.' + name)
        checkIdType(name, props[name], where + '.' + name)
      }
    } else {
      for (const k of ['properties', 'required', 'additionalProperties']) if (schema[k] !== undefined) report('unsupported', where, `不是 object 的 schema 不能写“${k}”`)
    }
    if (kind === 'array') {
      if (!isObj(schema.items)) report('unsupported', where, '数组要写 items')
      else checkSchema(schema.items, where + '[]')
    } else if (schema.items !== undefined) {
      report('unsupported', where, '不是 array 的 schema 不能写 items')
    }
  }

  const schemas = isObj(doc.components?.schemas) ? doc.components.schemas : {}
  for (const [name, schema] of Object.entries(schemas)) {
    if (!/^[A-Z][A-Za-z0-9]*$/.test(name)) report('unsupported', 'components.schemas.' + name, 'schema 的名字要以大写字母开头，只用字母和数字（它会成为前端的类型名）')
    checkSchema(schema, 'components.schemas.' + name)
  }

  /** 请求体里出现的全部字段名（跟进 $ref），用来查身份字段 */
  const bodyFields = (schema, where, seen, out) => {
    if (!isObj(schema)) return out
    if (schema.$ref !== undefined) {
      const name = refName(schema.$ref)
      const target = deref(doc, schema.$ref)
      if (target && !seen.has(name)) bodyFields(target, where, new Set(seen).add(name), out)
      return out
    }
    for (const key of ['oneOf', 'anyOf']) if (Array.isArray(schema[key])) schema[key].forEach((s) => bodyFields(s, where, seen, out))
    if (isObj(schema.properties)) {
      for (const [name, prop] of Object.entries(schema.properties)) {
        out.push({ name, holder: isObj(prop) ? prop : {}, where: where + '.' + name })
        bodyFields(prop, where + '.' + name, seen, out)
      }
    }
    if (isObj(schema.items)) bodyFields(schema.items, where + '[]', seen, out)
    if (isObj(schema.additionalProperties)) bodyFields(schema.additionalProperties, where + '.*', seen, out)
    return out
  }

  const checkRequestName = (name, holder, where, what) => {
    const kind = identityKind(name)
    if (kind && !noteTarget(holder, where)) {
      report('identity', where, `${what}“${name}”是${kind}。企业标识、用户标识、角色由服务端从登录态取，不出现在请求里；确实指的是被操作的对象时，写 ${TARGET_MARK} 说明`)
    }
    if (isTokenName(name)) report('token', where, `${what}“${name}”是令牌。登录态由同源的 Cookie 携带，前端不保存、不传任何令牌`)
  }

  /* ---------- 统一响应结构 */
  const checkEnvelope = (schema, where, success) => {
    const u = unwrap(doc, schema)
    const props = u.schema.properties
    if (u.types[0] !== 'object' || !isObj(props)) {
      report('envelope', where, '响应要写成统一结构：code、message、requestId、data 四个字段')
      return
    }
    const names = Object.keys(props)
    const missing = ENVELOPE_FIELDS.filter((f) => !names.includes(f))
    const extra = names.filter((f) => !ENVELOPE_FIELDS.includes(f))
    if (missing.length) report('envelope', where, `统一结构里缺少 ${missing.join('、')}`)
    if (extra.length) report('envelope', where, `统一结构里只有 code、message、requestId、data 四个字段，多了 ${extra.join('、')}`)
    const typeOf = (f) => unwrap(doc, props[f])
    if (props.code && typeOf('code').types[0] !== 'integer') report('envelope', where + '.code', 'code 的类型是 integer')
    for (const f of ['message', 'requestId']) if (props[f] && typeOf(f).types[0] !== 'string') report('envelope', where + '.' + f, `${f} 的类型是 string`)
    const required = Array.isArray(u.schema.required) ? u.schema.required : []
    for (const f of ['code', 'message', 'requestId']) if (!required.includes(f)) report('envelope', where, `${f} 是必有的，要写进 required`)
    if (!props.data) return
    const data = typeOf('data')
    const dataIsNull = data.nullable && !data.types.length
    if (success && !dataIsNull && !required.includes('data')) report('envelope', where, '成功的响应里 data 是必有的，要写进 required')
    if (!success && !dataIsNull) report('envelope', where + '.data', "出错的响应里 data 为空，要写 type: 'null'")
  }

  /* ---------- 地址和操作 */
  const paths = isObj(doc.paths) ? doc.paths : {}
  const seenIds = new Set()
  for (const [path, item] of Object.entries(paths)) {
    if (/(^|\/)stub(\/|$)/.test(path)) report('stub', path, '只在替身生效时才有的地址（/stub/ 下的）不进契约')
    else if (prefix !== undefined && !path.startsWith(prefix)) report('prefix', path, `${app} 的地址要以 ${prefix} 开头`)
    if (!isObj(item)) {
      report('unsupported', path, '地址下面要写各个请求方法')
      continue
    }
    for (const k of Object.keys(item)) if (!PATH_ITEM_KEYS.includes(k)) report('unsupported', path, `地址下面不支持“${k}”（参数要写在各个操作里）`)
  }

  for (const { path, method, op } of operationsOf(doc)) {
    const at = `${method.toUpperCase()} ${path}`
    for (const k of Object.keys(op)) if (!OPERATION_KEYS.includes(k)) report('unsupported', at, `操作里不支持“${k}”`)

    const id = op.operationId
    if (typeof id !== 'string' || !id) report('operationId', at, '没有 operationId')
    else if (!/^[a-z][A-Za-z0-9]*$/.test(id)) report('operationId', at, `operationId“${id}”要以小写字母开头，只用字母和数字（它会成为前端的方法名）`)
    else if (seenIds.has(id)) report('operationId', at, `operationId“${id}”在这个文件里重复了`)
    else {
      seenIds.add(id)
      operationIds.push(id)
    }

    /* 参数 */
    const params = op.parameters === undefined ? [] : op.parameters
    const inPath = Array.from(path.matchAll(/\{([^}]+)\}/g)).map((m) => m[1])
    const declared = new Set()
    const names = new Set()
    if (!Array.isArray(params)) report('unsupported', at, 'parameters 要写成列表')
    for (const [i, p] of (Array.isArray(params) ? params : []).entries()) {
      const where = `${at} 参数 ${isObj(p) && typeof p.name === 'string' ? p.name : '#' + (i + 1)}`
      if (!isObj(p) || typeof p.name !== 'string' || !p.name) {
        report('unsupported', where, '参数要有 name、in、schema（不支持用 $ref 引用参数）')
        continue
      }
      for (const k of Object.keys(p)) if (!PARAMETER_KEYS.includes(k)) report('unsupported', where, `参数里不支持“${k}”`)
      if (names.has(p.name)) report('unsupported', where, '参数名重复了')
      names.add(p.name)
      declared.add(p.in + ':' + p.name)
      if (p.in !== 'path') checkRequestName(p.name, p, where, p.in === 'header' ? '请求头' : '参数')
      else if (TARGET_MARK in p) report('unsupported', where, `路径参数本来就不查身份字段，不用写 ${TARGET_MARK}`)
      if (p.in !== 'query' && p.in !== 'path') {
        report('unsupported', where, `参数只支持放在查询串（query）和路径（path）里，不支持“${p.in}”`)
        continue
      }
      if (!isObj(p.schema)) {
        report('unsupported', where, '参数要写 schema')
        continue
      }
      checkSchema(p.schema, where)
      checkIdType(p.name, p.schema, where)
      const u = unwrap(doc, p.schema)
      const scalar = (x) => ['string', 'number', 'integer', 'boolean'].includes(x.types[0])
      if (p.in === 'path') {
        if (p.required !== true) report('pathParam', where, '路径参数要写 required: true')
        if (!inPath.includes(p.name)) report('pathParam', where, `地址里没有 {${p.name}}`)
        if (u.types[0] !== 'string' || u.nullable) report('unsupported', where, '路径参数的类型只支持 string（可以带 enum）：地址里的每一段本来就是文字')
      } else if (u.nullable || !(scalar(u) || (u.types[0] === 'array' && scalar(unwrap(doc, u.schema.items)) && !unwrap(doc, u.schema.items).nullable))) {
        report('unsupported', where, '查询参数只支持字符串、数值、布尔，或者它们的数组（多个值写成重复的参数名）')
      }
    }
    for (const name of inPath) if (!declared.has('path:' + name)) report('pathParam', at, `地址里的 {${name}} 没有在 parameters 里声明`)

    /* 请求体 */
    if (op.requestBody !== undefined) {
      const body = op.requestBody
      const where = at + ' 请求体'
      if (!isObj(body) || !isObj(body.content)) report('unsupported', where, '请求体要写 content')
      else {
        for (const k of Object.keys(body)) if (!BODY_KEYS.includes(k)) report('unsupported', where, `请求体里不支持“${k}”`)
        if (method === 'get' || method === 'delete') report('unsupported', where, `${method.toUpperCase()} 请求不带请求体`)
        if (body.required !== true) report('unsupported', where, '请求体要写 required: true（不支持可有可无的请求体）')
        const types = Object.keys(body.content)
        if (types.length !== 1 || types[0] !== JSON_TYPE) report('unsupported', where, `请求体只支持 ${JSON_TYPE}，现在是 ${types.join('、') || '空的'}`)
        const schema = jsonSchemaOf(body)
        if (schema !== undefined) {
          checkSchema(schema, where)
          for (const f of bodyFields(schema, where, new Set(), [])) checkRequestName(f.name, f.holder, f.where, '字段')
        }
      }
    }

    /* 响应 */
    const responses = isObj(op.responses) ? op.responses : {}
    const statuses = Object.keys(responses)
    for (const s of statuses) if (!/^[1-5]\d\d$/.test(s)) report('unsupported', `${at} 响应 ${s}`, '响应要写具体的 HTTP 状态码（不支持 default、2XX 这类写法）')
    const success = statuses.filter((s) => /^2\d\d$/.test(s))
    if (success.length !== 1) report('envelope', at, `每个操作要有且只有一个成功（2xx）的响应，现在有 ${success.length} 个`)
    for (const [status, res] of Object.entries(responses)) {
      const where = `${at} 响应 ${status}`
      if (!isObj(res) || !isObj(res.content)) {
        report('envelope', where, '响应要写 content：成功和失败都是统一结构的 JSON')
        continue
      }
      for (const k of Object.keys(res)) if (!RESPONSE_KEYS.includes(k)) report('unsupported', where, `响应里不支持“${k}”`)
      const types = Object.keys(res.content)
      if (types.length !== 1 || types[0] !== JSON_TYPE) {
        report('unsupported', where, `响应只支持 ${JSON_TYPE}，现在是 ${types.join('、') || '空的'}（文件下载这类接口要先扩展工具）`)
        continue
      }
      for (const k of Object.keys(res.content[JSON_TYPE] ?? {})) if (!MEDIA_KEYS.includes(k)) report('unsupported', where, `${JSON_TYPE} 下面不支持“${k}”`)
      const schema = jsonSchemaOf(res)
      if (!isObj(schema)) {
        report('envelope', where, '响应要写 schema')
        continue
      }
      checkSchema(schema, where)
      checkEnvelope(schema, where, /^2/.test(status))
    }
  }

  return { problems, exemptions, operationIds }
}

/**
 * 检查一组契约：逐份检查，再查 operationId 在各份之间不重复（mock 以 operationId 登记，前端的方法名也取它）。
 * @param {import('./load.mjs').Contract[]} contracts
 * @param {Record<string, string>} apps
 * @param {Map<string, string>} [seenIds] 已经在别的组里出现过的 operationId → 所在文件
 */
export function lintContracts(contracts, apps, seenIds = new Map()) {
  /** @type {Problem[]} */
  const problems = []
  const exemptions = []
  let operations = 0
  for (const c of contracts) {
    const r = lintContract(c, apps)
    problems.push(...r.problems)
    exemptions.push(...r.exemptions)
    operations += r.operationIds.length
    for (const id of r.operationIds) {
      if (seenIds.has(id)) problems.push({ rule: 'operationId', file: c.file, where: id, message: `operationId“${id}”在 ${seenIds.get(id)} 里已经有了，各个契约文件之间也不能重复` })
      else seenIds.set(id, c.file)
    }
  }
  return { problems, exemptions, operations }
}

export function formatProblem(p) {
  return `${p.file}${p.where ? '  ' + p.where : ''}\n      ${p.message}〔${RULES[p.rule]}〕`
}
