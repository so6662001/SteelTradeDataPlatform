/* 小组件与原型对照的公共写法：同一组属性，原型渲染一遍、工程里的组件渲染一遍，HTML 必须一样。 */
import { mount, type ComponentMountingOptions } from '@vue/test-utils'
import type { Component } from 'vue'
import { normalizeHtml, renderProto } from './prototype'

/** 原型里用到的页面链接（如 pool.html）在工程里是路由地址，比较前先换过来 */
export function mapLinks(html: string, portal: string): string {
  return html.replace(/href="([\w-]+)\.html"/g, (_m, key: string) => `href="/${portal}/${key}"`)
}

export async function protoHtmlOf(tag: string, props: Record<string, unknown>, slot = ''): Promise<string> {
  const r = await renderProto(`<${tag} v-bind="p">${slot}</${tag}>`, { p: props })
  return normalizeHtml(r.html)
}

export function mineHtmlOf<C extends Component>(comp: C, props: Record<string, unknown>, options: ComponentMountingOptions<C> = {} as ComponentMountingOptions<C>): string {
  const host = document.createElement('div')
  document.body.appendChild(host)
  const w = mount(comp as Component, { ...(options as object), props, attachTo: host })
  /* 组件的根可能是一段片段（多个根节点），所以取应用容器里面的全部内容 */
  const html = normalizeHtml((host.firstElementChild as HTMLElement).innerHTML)
  w.unmount()
  host.remove()
  return html
}
