/* 两张截图按像素比。在一个空白页面里用画布比，不用另外装图像库。
 * 办法和外壳比对（../pages.spec.ts）里的一样；那边的函数没有导出，页面内容的比对用这一份。 */
import type { Page } from '@playwright/test'

export interface PixelResult {
  sizeA: string
  sizeB: string
  /** 有任何色差的像素数 */
  differing: number
  /** 某个颜色通道差了 32 以上的像素数 */
  clearly: number
  /** 最大的通道差（0–255） */
  maxDelta: number
  total: number
  box: string | null
  /** 差异图（PNG 的 base64）；没有差异时是 null */
  diff: string | null
}

export async function comparePixels(helper: Page, a: Buffer, b: Buffer): Promise<PixelResult> {
  return helper.evaluate(
    async ([a64, b64]) => {
      const load = (src: string): Promise<HTMLImageElement> =>
        new Promise((resolve, reject) => {
          const img = new Image()
          img.onload = () => resolve(img)
          img.onerror = () => reject(new Error('图片读不出来'))
          img.src = 'data:image/png;base64,' + src
        })
      const [ia, ib] = await Promise.all([load(a64), load(b64)])
      const w = Math.max(ia.width, ib.width)
      const h = Math.max(ia.height, ib.height)
      const pixels = (img: HTMLImageElement): Uint8ClampedArray => {
        const c = document.createElement('canvas')
        c.width = w
        c.height = h
        const ctx = c.getContext('2d', { willReadFrequently: true })!
        ctx.drawImage(img, 0, 0)
        return ctx.getImageData(0, 0, w, h).data
      }
      const da = pixels(ia)
      const db = pixels(ib)
      const out = new ImageData(w, h)
      let differing = 0
      let clearly = 0
      let maxDelta = 0
      const box = { x1: w, y1: h, x2: -1, y2: -1 }
      for (let i = 0; i < da.length; i += 4) {
        const d = Math.max(Math.abs(da[i]! - db[i]!), Math.abs(da[i + 1]! - db[i + 1]!), Math.abs(da[i + 2]! - db[i + 2]!), Math.abs(da[i + 3]! - db[i + 3]!))
        if (d > 0) {
          differing++
          const x = (i / 4) % w
          const y = Math.floor(i / 4 / w)
          box.x1 = Math.min(box.x1, x)
          box.y1 = Math.min(box.y1, y)
          box.x2 = Math.max(box.x2, x)
          box.y2 = Math.max(box.y2, y)
        }
        if (d > 32) clearly++
        if (d > maxDelta) maxDelta = d
        /* 差异图：不同的地方标红，相同的地方把原图调淡 */
        if (d > 0) {
          out.data[i] = 229
          out.data[i + 1] = 72
          out.data[i + 2] = 77
        } else {
          const gray = 255 - Math.round((255 - (da[i]! + da[i + 1]! + da[i + 2]!) / 3) * 0.25)
          out.data[i] = out.data[i + 1] = out.data[i + 2] = gray
        }
        out.data[i + 3] = 255
      }
      let diff: string | null = null
      if (differing > 0) {
        const c = document.createElement('canvas')
        c.width = w
        c.height = h
        c.getContext('2d')!.putImageData(out, 0, 0)
        diff = c.toDataURL('image/png').split(',')[1] ?? null
      }
      return {
        sizeA: `${ia.width}×${ia.height}`,
        sizeB: `${ib.width}×${ib.height}`,
        differing,
        clearly,
        maxDelta,
        total: w * h,
        box: differing ? `x ${box.x1}–${box.x2}，y ${box.y1}–${box.y2}` : null,
        diff,
      }
    },
    [a.toString('base64'), b.toString('base64')] as const,
  )
}
