/* 复制到剪贴板。优先用浏览器的剪贴板接口；没有（不是安全上下文、浏览器不支持）就退回原型用的办法：
 * 临时放一个文本框选中再复制。内容只经过剪贴板，不写进任何存储，也不打日志。 */
export async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
      return true
    }
  } catch {
    /* 没有权限时走下面的办法 */
  }
  try {
    const t = document.createElement('textarea')
    t.value = text
    t.setAttribute('readonly', '')
    t.style.position = 'fixed'
    t.style.opacity = '0'
    document.body.appendChild(t)
    t.select()
    const done = document.execCommand('copy')
    document.body.removeChild(t)
    return done
  } catch {
    return false
  }
}
