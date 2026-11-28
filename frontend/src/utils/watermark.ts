/* 页面水印（SEC-07）：把文字平铺在内容区上，样子照原型 app-layout 的 wm：
 * 320×200 的格子，逆时针转 22 度，13 号字，淡蓝灰色。文字来自会话（企业、账号、日期），不写死。 */
import type { CSSProperties } from 'vue'

const escapeXml = (s: string): string =>
  s.replace(/[&<>'"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', "'": '&apos;', '"': '&quot;' })[c] as string)

export function watermarkSvg(text: string): string {
  return (
    "<svg xmlns='http://www.w3.org/2000/svg' width='320' height='200'><text x='20' y='120' transform='rotate(-22 160 100)' font-size='13' fill='rgba(60,80,110,0.13)' font-family='sans-serif'>" +
    escapeXml(text) +
    '</text></svg>'
  )
}

export function watermarkStyle(text: string): CSSProperties {
  return { backgroundImage: 'url("data:image/svg+xml;utf8,' + encodeURIComponent(watermarkSvg(text)) + '")' }
}
