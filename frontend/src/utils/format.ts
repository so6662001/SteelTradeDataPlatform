/* 数值和区间的展示函数，照原型 assets/js/app.js 的“工具”一节搬运。
 * 这里只负责把值写成页面上的样子。要不要屏蔽、合并、上卷由服务端判定，前端不算。 */

/** 被屏蔽的单元格鼠标悬停时的统一提示，不区分具体原因 */
export const MASK_TIP = '样本不足，不予披露'

export type Numeric = number | string | null | undefined

/** 千分位数值。空值（null、undefined、空串）显示为“—” */
export function fmt(n: Numeric, d = 0): string {
  if (n === null || n === undefined || n === '') return '—'
  return Number(n).toLocaleString('zh-CN', { minimumFractionDigits: d, maximumFractionDigits: d })
}

/** 带正负号的百分比。空值显示为“—” */
export function pct(n: number | null | undefined, d = 1): string {
  return n === null || n === undefined ? '—' : (n > 0 ? '+' : '') + Number(n).toFixed(d) + '%'
}

/** 贡献企业数的区间文案。正式接口直接返回区间；只在拿到的是家数时用它换成区间，不足 5 家没有区间 */
export function band(n: number | null | undefined): string | null {
  return n == null || n < 5 ? null : n < 10 ? '5–9' : n < 20 ? '10–19' : n < 50 ? '20–49' : '50+'
}

/** 价格覆盖率（有价销量 ÷ 全部销量）的区间文案，只以区间展示 */
export function coverBand(r: number | null | undefined): string | null {
  return r == null ? null : r < 0.3 ? '低于 30%' : r <= 0.6 ? '30%–60%' : '高于 60%'
}

const pad = (n: number): string => String(n).padStart(2, '0')

/** 日期写成 YYYY-MM-DD（本地时区） */
export function dateStr(d: Date): string {
  return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate())
}
