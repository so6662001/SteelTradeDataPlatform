/* 通用操作弹窗的状态和打开方法。
 * 业务操作类按钮（重发、异议、退回、作废、新增等）统一用它：弹窗里填写，确认后由页面的 onOk 处理。
 * 用法：openOp({ title, desc, info: [[名称, 值]], fields: [{ k, label, type, options, value, required, hint, placeholder, show(f) }], tip, okText, danger, onOk(f) })
 * 字段类型：text、textarea、select、radio、checks、date、number、file。
 * 弹窗本身（OpDialog.vue）由 AppLayout 挂载，页面不用再放。 */
import { reactive } from 'vue'

export type OpFieldType = 'text' | 'textarea' | 'select' | 'radio' | 'checks' | 'date' | 'number' | 'file'
export type OpOption = string | number | { value: string | number; label: string }
export type OpForm = Record<string, unknown>

export interface OpField {
  /** 字段名，onOk 收到的对象里用它取值 */
  k: string
  label: string
  /** 不写是单行文本 */
  type?: OpFieldType
  /** select、radio、checks 的选项 */
  options?: OpOption[]
  /** 初始值 */
  value?: unknown
  required?: boolean
  hint?: string
  placeholder?: string
  /** 返回 false 时不显示这个字段 */
  show?: (f: OpForm) => boolean
  /** textarea 的行数，默认 3 */
  rows?: number
  /** select 是否多选 */
  multiple?: boolean
  /** number 的上下限 */
  min?: number
  max?: number
  /** file 能选的文件类型，写法同 input 的 accept */
  accept?: string
}

export interface OpConfig {
  title: string
  desc?: string
  /** 只读的信息，每项是 [名称, 值] */
  info?: [string, string | number][]
  fields?: OpField[]
  tip?: string
  tipType?: 'blue' | 'orange' | 'green' | 'red'
  okText?: string
  /** 确认按钮用危险色 */
  danger?: boolean
  width?: string
  labelWidth?: string
  /** 点确认时调用，收到填写的内容；返回 false 则不关闭弹窗 */
  onOk?: (f: OpForm) => boolean | void
}

export const op = reactive<{ show: boolean; cfg: OpConfig | null; f: OpForm }>({ show: false, cfg: null, f: {} })

export function openOp(cfg: OpConfig): void {
  const f: OpForm = {}
  ;(cfg.fields || []).forEach((x) => {
    f[x.k] = x.value !== undefined ? (Array.isArray(x.value) ? x.value.slice() : x.value) : x.type === 'checks' ? [] : ''
  })
  op.cfg = cfg
  op.f = f
  op.show = true
}

export function closeOp(): void {
  op.show = false
}
