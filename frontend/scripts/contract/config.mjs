/* 契约放在哪、生成到哪、每个应用的地址前缀。
 * 正式契约：contracts/openapi/，一个后端应用一个文件，文件名就是应用名（contracts/README.md）。
 * 夹具契约：contracts/fixtures/，不是产品接口，只用来证明生成和 mock 这一套对一般的页面接口成立。 */
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

export const FRONTEND_DIR = resolve(dirname(fileURLToPath(import.meta.url)), '../..')
export const REPO_DIR = resolve(FRONTEND_DIR, '..')

/**
 * @typedef {object} ContractSet
 * @property {string} name 给人看的名字
 * @property {string} dir 契约文件所在的目录（绝对路径）
 * @property {string} out 生成的代码放在哪（绝对路径）
 * @property {Record<string, string>} apps 应用名 → 地址前缀
 */

/** @type {ContractSet} */
export const MAIN_SET = {
  name: '正式契约',
  dir: resolve(REPO_DIR, 'contracts/openapi'),
  out: resolve(FRONTEND_DIR, 'src/api'),
  apps: {
    'sdp-biz-api': '/api/biz/',
    'sdp-upstream-api': '/api/upstream/',
    'sdp-downstream-api': '/api/downstream/',
  },
}

/** @type {ContractSet} */
export const FIXTURE_SET = {
  name: '夹具契约',
  dir: resolve(REPO_DIR, 'contracts/fixtures'),
  out: resolve(FRONTEND_DIR, 'tests/fixtures/api'),
  apps: { 'sdp-fixture-api': '/api/fixture/' },
}

/** @type {ContractSet[]} */
export const SETS = [MAIN_SET, FIXTURE_SET]

/** 页面接口的公共前缀。生成的请求方法里去掉它，由请求层的 VITE_API_BASE（默认 /api）补上 */
export const API_BASE = '/api'
