/* 开发服务器的转发规则：/api/biz/、/api/upstream/、/api/downstream/、/stub/ 按前缀转给本机的三个后端应用，不改写地址。 */
import { describe, expect, it } from 'vitest'
import { PROXY_RULES, devProxy } from '../../scripts/dev-proxy.mjs'
import { MAIN_SET } from '../../scripts/contract/config.mjs'
import { readSrc } from '../helpers/prototype'

describe('开发服务器的转发', () => {
  it('默认：三个前缀各转给一个应用，/stub/ 转给 sdp-biz-api', () => {
    expect(devProxy({})).toEqual({
      '/api/biz/': { target: 'http://127.0.0.1:8106', changeOrigin: false },
      '/api/upstream/': { target: 'http://127.0.0.1:8104', changeOrigin: false },
      '/api/downstream/': { target: 'http://127.0.0.1:8105', changeOrigin: false },
      '/stub/': { target: 'http://127.0.0.1:8106', changeOrigin: false },
    })
  })

  it('前缀和应用的对应关系，和契约检查用的是同一套', () => {
    const fromRules = Object.fromEntries(PROXY_RULES.filter((r) => r.prefix.startsWith('/api/')).map((r) => [r.app, r.prefix]))
    expect(fromRules).toEqual(MAIN_SET.apps)
  })

  it('后端的地址可以用环境变量改；/stub/ 跟着 sdp-biz-api 走', () => {
    const table = devProxy({ DEV_PROXY_BIZ: 'http://127.0.0.1:18106/', DEV_PROXY_UPSTREAM: 'http://10.0.0.5:8104', DEV_PROXY_DOWNSTREAM: '' })
    expect(table['/api/biz/'].target).toBe('http://127.0.0.1:18106')
    expect(table['/stub/'].target).toBe('http://127.0.0.1:18106')
    expect(table['/api/upstream/'].target).toBe('http://10.0.0.5:8104')
    expect(table['/api/downstream/'].target).toBe('http://127.0.0.1:8105')
  })

  it('地址写得不对直接报错（带了路径会变成改写地址）', () => {
    expect(() => devProxy({ DEV_PROXY_BIZ: 'http://127.0.0.1:8106/api' })).toThrow('DEV_PROXY_BIZ 要写成 http://主机:端口 的样子')
    expect(() => devProxy({ DEV_PROXY_UPSTREAM: '127.0.0.1:8104' })).toThrow('DEV_PROXY_UPSTREAM')
  })

  it('不改写地址，不改 Host', () => {
    for (const rule of Object.values(devProxy({}))) expect(Object.keys(rule).sort()).toEqual(['changeOrigin', 'target'])
    expect(readSrc('scripts/dev-proxy.mjs')).not.toMatch(/rewrite\s*:/)
  })

  it('开发服务器和本地预览都用这张表', () => {
    const config = readSrc('vite.config.ts')
    expect(config).toContain('const proxy = devProxy(env)')
    expect(config).toMatch(/server: \{[\s\S]*?\n {6}proxy,/)
    expect(config).toMatch(/preview: \{[^}]*proxy \}/)
  })
})
