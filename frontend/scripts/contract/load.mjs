/* 读契约文件。只认 .yaml；文件名（去掉扩展名）就是应用名。 */
import { readFileSync, readdirSync } from 'node:fs'
import { basename, join, relative } from 'node:path'
import { parseDocument, visit } from 'yaml'
import { REPO_DIR } from './config.mjs'

/**
 * @typedef {object} Contract
 * @property {string} app 应用名（文件名去掉扩展名）
 * @property {string} file 相对仓库根目录的路径，给人看的
 * @property {any} doc 解析出来的内容；解析失败时是 null
 * @property {string[]} yamlProblems YAML 层面的问题
 */

/* YAML 1.1 会把这些不加引号的写法当成布尔值、八进制数、二进制数、六十进制数、带下划线的数、日期和时间，
 * YAML 1.2 当成字符串。前端的工具按 1.2 读，后端的测试用 SnakeYAML（1.1）读，两边要读出一样的内容，
 * 所以这类值必须加引号。 */
const AMBIGUOUS = new RegExp(
  '^(?:' +
    [
      'y|n|yes|no|on|off',
      '[-+]?0[0-7_]+',
      '[-+]?0b[01_]+',
      '[-+]?[0-9][0-9_]*(?::[0-5]?[0-9])+(?:\\.[0-9_]*)?',
      '[-+]?[0-9]+_[0-9_]*(?:\\.[0-9_]*)?',
      '[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}(?:[Tt ].*)?',
    ].join('|') +
    ')$',
  'i',
)

/**
 * 解析一份契约的文本。
 * @param {string} text
 * @param {string} app
 * @param {string} file
 * @returns {Contract}
 */
export function parseContract(text, app, file) {
  const yamlProblems = []
  const ydoc = parseDocument(text, { prettyErrors: true, uniqueKeys: true })
  for (const e of ydoc.errors) yamlProblems.push('YAML 解析失败：' + e.message.split('\n')[0])
  if (ydoc.errors.length) return { app, file, doc: null, yamlProblems }
  visit(ydoc, {
    Scalar(_key, node) {
      if (node.type === 'PLAIN' && typeof node.source === 'string' && AMBIGUOUS.test(node.source)) {
        yamlProblems.push(`“${node.source}”要加引号：不加引号时不同的 YAML 解析器读出来的类型不一样`)
      }
    },
    Alias() {
      yamlProblems.push('不要用 YAML 的锚点和别名，重复的结构写成 components.schemas 再用 $ref 引用')
    },
  })
  return { app, file, doc: ydoc.toJS(), yamlProblems }
}

/**
 * 读一个目录下的全部契约，按文件名排序。目录不存在时返回空。
 * @param {string} dir
 * @returns {{ contracts: Contract[], strays: string[] }} strays 是目录里不是 .yaml 的文件
 */
export function loadContracts(dir) {
  let names
  try {
    names = readdirSync(dir, { withFileTypes: true })
  } catch {
    return { contracts: [], strays: [] }
  }
  const files = names.filter((n) => n.isFile()).map((n) => n.name).sort()
  const contracts = files
    .filter((n) => n.endsWith('.yaml'))
    .map((n) => {
      const path = join(dir, n)
      return parseContract(readFileSync(path, 'utf-8'), basename(n, '.yaml'), relative(REPO_DIR, path))
    })
  const strays = files.filter((n) => !n.endsWith('.yaml') && n !== 'README.md').map((n) => relative(REPO_DIR, join(dir, n)))
  return { contracts, strays }
}
