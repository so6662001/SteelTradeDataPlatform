/* 把原型和工程量出来的结果逐项对比。 */
import type { Measured } from './measure'

export interface Diff {
  /** 元素的名字 */
  key: string
  /** 哪一项不同：存在、文字、位置 x、位置 y、宽、高，或样式的名字 */
  prop: string
  proto: string
  project: string
}

/** 位置和尺寸差多少算不同（像素）。两边都是同一个浏览器排的版，正常应该分毫不差，这里只让开浮点数的尾巴 */
export const RECT_TOLERANCE = 0.02

const RECT_FIELDS = [
  ['x', '位置 x'],
  ['y', '位置 y'],
  ['w', '宽'],
  ['h', '高'],
] as const

export function diffShell(proto: Measured[], project: Measured[]): { diffs: Diff[]; compared: number } {
  const diffs: Diff[] = []
  let compared = 0
  const a = new Map(proto.map((m) => [m.key, m]))
  const b = new Map(project.map((m) => [m.key, m]))

  for (const [key, pa] of a) {
    const pb = b.get(key)
    compared++
    if (!pb) {
      diffs.push({ key, prop: '存在', proto: '有', project: '没有' })
      continue
    }
    if (pa.text !== null || pb.text !== null) {
      compared++
      if (pa.text !== pb.text) diffs.push({ key, prop: '文字', proto: pa.text ?? '', project: pb.text ?? '' })
    }
    for (const [f, label] of RECT_FIELDS) {
      compared++
      if (Math.abs(pa.rect[f] - pb.rect[f]) > RECT_TOLERANCE) diffs.push({ key, prop: label, proto: String(pa.rect[f]), project: String(pb.rect[f]) })
    }
    for (const name of Object.keys(pa.style)) {
      compared++
      if (pa.style[name] !== pb.style[name]) diffs.push({ key, prop: name, proto: pa.style[name] ?? '', project: pb.style[name] ?? '' })
    }
  }
  for (const key of b.keys()) {
    if (!a.has(key)) {
      compared++
      diffs.push({ key, prop: '存在', proto: '没有', project: '有' })
    }
  }
  return { diffs, compared }
}

export const diffId = (d: Pick<Diff, 'key' | 'prop'>): string => `${d.key} | ${d.prop}`
