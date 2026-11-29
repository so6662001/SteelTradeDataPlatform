/* 读契约里的 schema 时共用的小工具：解引用、把“可以是 null”的几种写法归一、列出一份契约的全部操作。
 * 生成、检查、校验三处都用它，保证三处对同一种写法的理解一样。 */

export const METHODS = ['get', 'post', 'put', 'patch', 'delete']
const REF_PREFIX = '#/components/schemas/'

/** $ref 指向的 schema 名字；不是本文件 components.schemas 下的引用返回 null */
export function refName(ref) {
  return typeof ref === 'string' && ref.startsWith(REF_PREFIX) && ref.length > REF_PREFIX.length ? ref.slice(REF_PREFIX.length) : null
}

/** 取 $ref 指向的 schema；找不到返回 undefined */
export function deref(doc, ref) {
  const name = refName(ref)
  return name === null ? undefined : doc?.components?.schemas?.[name]
}

const isNullSchema = (s) => s && typeof s === 'object' && s.type === 'null' && Object.keys(s).every((k) => k === 'type' || k === 'description')

/**
 * 把一个 schema 归一成“本体 + 可不可以是 null”：
 *   type: [string, 'null']                 → 本体是 string，可以是 null
 *   oneOf / anyOf: [{...}, {type: 'null'}]  → 本体是另一项，可以是 null
 *   $ref                                   → 跟到被引用的 schema（ref 记下名字）
 * 返回的 schema 是本体（已经去掉 null），types 是本体的类型列表。
 * @returns {{ schema: any, nullable: boolean, ref: string | null, types: string[] }}
 */
export function unwrap(doc, schema, seen = new Set()) {
  if (!schema || typeof schema !== 'object') return { schema: {}, nullable: false, ref: null, types: [] }
  if (schema.$ref !== undefined) {
    const name = refName(schema.$ref)
    const target = deref(doc, schema.$ref)
    if (!target || seen.has(name)) return { schema: {}, nullable: false, ref: name, types: [] }
    const inner = unwrap(doc, target, new Set(seen).add(name))
    return { ...inner, ref: inner.ref ?? name }
  }
  for (const key of ['oneOf', 'anyOf']) {
    const list = schema[key]
    if (Array.isArray(list) && list.length === 2 && list.some(isNullSchema)) {
      const inner = unwrap(doc, list.find((s) => !isNullSchema(s)), seen)
      return { ...inner, nullable: true }
    }
  }
  const raw = Array.isArray(schema.type) ? schema.type : schema.type === undefined ? [] : [schema.type]
  const types = raw.filter((t) => t !== 'null')
  if (!types.length && !raw.length) {
    if (schema.properties || schema.additionalProperties) types.push('object')
    else if (schema.items) types.push('array')
  }
  return { schema, nullable: raw.includes('null'), ref: null, types }
}

/**
 * 一份契约里的全部操作，按地址在文件里的先后、方法的固定顺序排列。
 * @returns {{ path: string, method: string, op: any }[]}
 */
export function operationsOf(doc) {
  const out = []
  const paths = doc?.paths && typeof doc.paths === 'object' ? doc.paths : {}
  for (const [path, item] of Object.entries(paths)) {
    if (!item || typeof item !== 'object') continue
    for (const method of METHODS) if (item[method] && typeof item[method] === 'object') out.push({ path, method, op: item[method] })
  }
  return out
}

/** 一个操作成功时的响应：[状态码, 响应对象]。没有 2xx 的响应时返回 null */
export function successResponse(op) {
  const entries = Object.entries(op?.responses ?? {}).filter(([status]) => /^2\d\d$/.test(status))
  return entries.length ? entries[0] : null
}

/** 响应或请求体里 application/json 的 schema */
export function jsonSchemaOf(holder) {
  return holder?.content?.['application/json']?.schema
}

/** 把名字拆成单词：userId → [user, id]，X-Enterprise-Id → [x, enterprise, id]，role_codes → [role, codes] */
export function words(name) {
  return String(name)
    .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
    .replace(/([A-Z]+)([A-Z][a-z])/g, '$1 $2')
    .split(/[^A-Za-z0-9]+/)
    .filter((w) => w)
    .map((w) => w.toLowerCase())
}
