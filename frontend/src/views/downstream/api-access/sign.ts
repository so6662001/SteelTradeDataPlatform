/* 签名校验工具用的 SHA-256 和 HMAC-SHA256，在浏览器本地算，不发请求。
 * 算法照原型 docs/prototype/downstream/api-access.html 页面脚本里的同名函数；签名串的拼法和后端的
 * com.sdp.access.gateway.AccessSignature 一样（原型“接口文档”页的“鉴权签名”）。
 * 不用浏览器的 crypto.subtle：它只在安全上下文里有，而且是异步的；这里的输入很短，自己算足够。
 * 传进来的密钥只参与计算，这个文件不保存、不输出它。 */

const K: number[] = []
;(() => {
  const isPrime = (x: number): boolean => {
    for (let d = 2; d * d <= x; d++) if (x % d === 0) return false
    return true
  }
  let n = 2
  while (K.length < 64) {
    if (isPrime(n)) K.push((Math.pow(n, 1 / 3) * 4294967296) | 0)
    n++
  }
})()

const rotr = (x: number, c: number): number => (x >>> c) | (x << (32 - c))

function sha256(bytes: Uint8Array): Uint8Array {
  const H = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19]
  const l = bytes.length
  const n = (((l + 8) >> 6) + 1) << 4
  const w = new Int32Array(n)
  for (let i = 0; i < l; i++) w[i >> 2] |= bytes[i] << (24 - (i % 4) * 8)
  w[l >> 2] |= 0x80 << (24 - (l % 4) * 8)
  w[n - 2] = Math.floor(l / 536870912)
  w[n - 1] = l << 3
  const W = new Int32Array(64)
  for (let o = 0; o < n; o += 16) {
    let [a, b, c, d, e, f, g, h] = H
    for (let i = 0; i < 64; i++) {
      if (i < 16) W[i] = w[o + i]
      else {
        const x = W[i - 15]
        const y = W[i - 2]
        W[i] = (W[i - 16] + (rotr(x, 7) ^ rotr(x, 18) ^ (x >>> 3)) + W[i - 7] + (rotr(y, 17) ^ rotr(y, 19) ^ (y >>> 10))) | 0
      }
      const t1 = (h + (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) + ((e & f) ^ (~e & g)) + K[i] + W[i]) | 0
      const t2 = ((rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) + ((a & b) ^ (a & c) ^ (b & c))) | 0
      h = g
      g = f
      f = e
      e = (d + t1) | 0
      d = c
      c = b
      b = a
      a = (t1 + t2) | 0
    }
    H[0] = (H[0] + a) | 0
    H[1] = (H[1] + b) | 0
    H[2] = (H[2] + c) | 0
    H[3] = (H[3] + d) | 0
    H[4] = (H[4] + e) | 0
    H[5] = (H[5] + f) | 0
    H[6] = (H[6] + g) | 0
    H[7] = (H[7] + h) | 0
  }
  const out = new Uint8Array(32)
  H.forEach((v, i) => {
    out[i * 4] = v >>> 24
    out[i * 4 + 1] = (v >>> 16) & 255
    out[i * 4 + 2] = (v >>> 8) & 255
    out[i * 4 + 3] = v & 255
  })
  return out
}

const utf8 = (s: string): Uint8Array => new TextEncoder().encode(s)
const hex = (b: Uint8Array): string => Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('')

/** 字符串（按 UTF-8）的 SHA-256，十六进制小写 */
export function sha256Hex(text: string): string {
  return hex(sha256(utf8(text)))
}

/** HMAC-SHA256(密钥, 内容)，十六进制小写 */
export function hmacSha256Hex(secret: string, message: string): string {
  let key = utf8(secret)
  if (key.length > 64) key = sha256(key)
  const ipad = new Uint8Array(64)
  const opad = new Uint8Array(64)
  for (let i = 0; i < 64; i++) {
    const v = key[i] || 0
    ipad[i] = v ^ 0x36
    opad[i] = v ^ 0x5c
  }
  const m = utf8(message)
  const inner = new Uint8Array(64 + m.length)
  inner.set(ipad)
  inner.set(m, 64)
  const outer = new Uint8Array(96)
  outer.set(opad)
  outer.set(sha256(inner), 64)
  return hex(sha256(outer))
}

export interface SignInput {
  method: string
  path: string
  timestamp: string
  nonce: string
  body: string
}

/** 签名串 = 请求方法 + 换行 + 路径 + 换行 + 时间戳 + 换行 + 随机串 + 换行 + 请求体摘要（SHA-256，十六进制小写；没有请求体按空串算） */
export function signingString(input: SignInput): string {
  return [input.method, input.path, input.timestamp, input.nonce, sha256Hex(input.body)].join('\n')
}

/** 还没点“计算签名”时右边显示的样子：摘要的位置先写一句话 */
export function signingPreview(input: Omit<SignInput, 'body'>): string {
  return [input.method, input.path, input.timestamp, input.nonce, '<请求体的 SHA-256 摘要>'].join('\n')
}

export interface SignResult {
  /** 签名串 */
  str: string
  /** X-Signature */
  sig: string
  /** 和 ERP 端算出来的一不一样；没有填 ERP 端的签名时是 false */
  match: boolean
}

/** 算签名，并和 ERP 端算的比一比（大小写都认，和后端验签一样） */
export function sign(input: SignInput, secret: string, mine: string): SignResult {
  const str = signingString(input)
  const sig = hmacSha256Hex(secret, str)
  return { str, sig, match: mine.trim().toLowerCase() === sig }
}
