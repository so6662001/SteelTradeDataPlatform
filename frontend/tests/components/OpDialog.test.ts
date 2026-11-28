/* 通用操作弹窗：对照原型 app.js 的 openOp 和 OpDialog（各种字段类型、必填校验、确认与取消）。 */
import { mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ElConfigProvider } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { defineComponent, h, nextTick } from 'vue'
import OpDialog from '@/components/OpDialog.vue'
import { closeOp, op, openOp, type OpConfig } from '@/components/op-dialog'
import { loadPrototype, normalizeHtml, renderProto } from '../helpers/prototype'

const { Vue } = loadPrototype()

async function wait(times = 6): Promise<void> {
  for (let i = 0; i < times; i++) {
    await nextTick()
    await Vue.nextTick()
    await new Promise((r) => setTimeout(r, 0))
  }
}

/** 弹窗渲染在 body 上；取出弹窗本身，去掉动画过程中的类和层级数字 */
function dialogHtml(): string {
  const dlg = document.body.querySelector('.el-dialog')
  if (!dlg) return ''
  return normalizeHtml(dlg.outerHTML)
    .replace(/\s?dialog-fade-[\w-]+/g, '')
    .replace(/z-index: \d+;?/g, '')
    .replace(/ style=""/g, '')
    .replace(/class=" /g, 'class="')
}

let wrapper: VueWrapper | null = null

async function openMine(cfg: OpConfig): Promise<void> {
  /* 与应用里一样包在中文语言环境里（App.vue 的 ElConfigProvider）；过渡动画用真的，不用测试工具的替身 */
  const Host = defineComponent({ render: () => h(ElConfigProvider, { locale: zhCn }, () => h(OpDialog)) })
  wrapper = mount(Host, { attachTo: document.body, global: { stubs: { transition: false, 'transition-group': false } } })
  openOp(cfg)
  await wait()
}

async function mineHtml(cfg: OpConfig): Promise<string> {
  await openMine(cfg)
  const html = dialogHtml()
  closeMine()
  return html
}

function closeMine(): void {
  wrapper?.unmount()
  wrapper = null
  op.show = false
  op.cfg = null
  op.f = {}
  document.body.innerHTML = ''
}

async function protoHtml(cfg: OpConfig): Promise<string> {
  const r = await renderProto('<op-dialog></op-dialog>')
  ;(r.vm as { $op: (c: OpConfig) => void }).$op(cfg)
  await wait()
  const html = dialogHtml()
  document.body.innerHTML = ''
  return html
}

afterEach(() => closeMine())

const body = (): HTMLElement => document.body.querySelector('.el-dialog') as HTMLElement
const footerButtons = (): HTMLButtonElement[] => Array.from(body().querySelectorAll<HTMLButtonElement>('.el-dialog__footer button'))
const okButton = (): HTMLButtonElement => footerButtons()[1]

describe('OpDialog 与原型渲染一致', () => {
  const CASES: Record<string, OpConfig> = {
    只有标题: { title: '作废订单' },
    '说明、只读信息、提示': { title: '重发通知', desc: '将重新发送一次开通通知。', info: [['订单号', 'ORD-20261120-01'], ['金额', 12800]], tip: '重发后原通知失效。' },
    橙色提示和危险按钮: { title: '退回申请', tip: '退回后需要对方重新提交。', tipType: 'orange', okText: '确认退回', danger: true, width: '640px', labelWidth: '120px' },
    单行文本和多行文本: {
      title: '提出异议',
      fields: [
        { k: 'name', label: '联系人', placeholder: '填写姓名', required: true },
        { k: 'reason', label: '异议说明', type: 'textarea', rows: 4, placeholder: '写清楚哪里不对', hint: '不超过 200 字' },
        { k: 'memo', label: '备注', type: 'textarea', value: '已电话沟通' },
      ],
    },
    下拉和单选: {
      title: '新增规则',
      fields: [
        { k: 'cat', label: '大类', type: 'select', options: ['建筑钢材', '管材'], value: '管材', required: true },
        { k: 'cats', label: '多个大类', type: 'select', multiple: true, options: [{ value: 'a', label: '甲' }, { value: 'b', label: '乙' }], value: ['a'], placeholder: '可多选' },
        { k: 'mode', label: '方式', type: 'radio', options: ['整单', { value: 'row', label: '逐行' }], value: 'row' },
      ],
    },
    多选框日期和数字: {
      title: '调整名额',
      fields: [
        { k: 'days', label: '适用日', type: 'checks', options: ['周一', '周二', '周三'], value: ['周二'] },
        { k: 'none', label: '没有初始值的多选', type: 'checks', options: ['甲', '乙'] },
        { k: 'from', label: '生效日期', type: 'date', value: '2026-12-01' },
        { k: 'to', label: '截止日期', type: 'date', placeholder: '选一个日期' },
        { k: 'qty', label: '名额', type: 'number', min: 1, max: 99, value: 5, hint: '1 到 99' },
      ],
    },
    按条件显示的字段: {
      title: '暂停上传',
      fields: [
        { k: 'why', label: '原因', type: 'radio', options: ['系统维护', '其他'], value: '系统维护' },
        { k: 'other', label: '其他原因', required: true, show: (f) => f.why === '其他' },
        { k: 'days', label: '暂停天数', type: 'number', value: 3, show: (f) => f.why === '系统维护' },
      ],
    },
    必填没填: {
      title: '驳回',
      fields: [
        { k: 'a', label: '驳回原因', type: 'textarea', required: true },
        { k: 'b', label: '材料', type: 'checks', options: ['营业执照', '授权书'], required: true },
        { k: 'c', label: '处理人', required: true, value: '   ' },
        { k: 'd', label: '已填', required: true, value: '有内容' },
      ],
    },
  }

  it.each(Object.entries(CASES))('%s', async (_name, cfg) => {
    const proto = await protoHtml(cfg)
    expect(proto).toContain(cfg.title)
    expect(await mineHtml(cfg)).toBe(proto)
  })
})

describe('OpDialog 的行为', () => {
  it('openOp 给每个字段准备初始值：有初始值用初始值（数组复制一份），多选框默认空数组，其余默认空串', () => {
    const days = ['周一']
    openOp({ title: 't', fields: [{ k: 'a', label: 'A' }, { k: 'b', label: 'B', type: 'checks' }, { k: 'c', label: 'C', type: 'checks', value: days }, { k: 'd', label: 'D', type: 'number', value: 0 }, { k: 'e', label: 'E', value: null }] })
    expect(op.f).toEqual({ a: '', b: [], c: ['周一'], d: 0, e: null })
    expect(op.f.c).not.toBe(days)
    expect(op.show).toBe(true)
    closeOp()
    expect(op.show).toBe(false)
  })

  it('必填的字段没填时，页脚提示“请填写：…”（用顿号连接），确认按钮不能点；填上就可以点', async () => {
    await openMine({
      title: '驳回',
      fields: [
        { k: 'a', label: '驳回原因', required: true },
        { k: 'b', label: '材料', type: 'checks', options: ['营业执照'], required: true },
        { k: 'c', label: '备注' },
      ],
    })
    expect(body().querySelector('.el-dialog__footer span.small')?.textContent).toBe('请填写：驳回原因、材料')
    expect(okButton().disabled).toBe(true)
    op.f.a = '材料不全'
    op.f.b = ['营业执照']
    await wait(2)
    expect(body().querySelector('.el-dialog__footer span.small')).toBeNull()
    expect(okButton().disabled).toBe(false)
  })

  it('只有空格算没填；数字 0 算填了', async () => {
    await openMine({ title: 't', fields: [{ k: 'a', label: '说明', required: true, value: '   ' }, { k: 'n', label: '数量', type: 'number', required: true, value: 0 }] })
    expect(body().querySelector('.el-dialog__footer span.small')?.textContent).toBe('请填写：说明')
  })

  it('不显示的字段不参与必填校验', async () => {
    await openMine({ title: 't', fields: [{ k: 'why', label: '原因', value: '系统维护' }, { k: 'other', label: '其他原因', required: true, show: (f) => f.why === '其他' }] })
    expect(okButton().disabled).toBe(false)
    expect(body().textContent).not.toContain('其他原因')
    op.f.why = '其他'
    await wait(2)
    expect(body().textContent).toContain('其他原因')
    expect(okButton().disabled).toBe(true)
  })

  it('点确认：把填写的内容（复制的一份）交给 onOk，然后关闭', async () => {
    const onOk = vi.fn()
    await openMine({ title: 't', fields: [{ k: 'a', label: 'A', value: '内容' }, { k: 'n', label: 'N', type: 'number', value: 7 }], onOk })
    okButton().click()
    await wait(2)
    expect(onOk).toHaveBeenCalledTimes(1)
    expect(onOk).toHaveBeenCalledWith({ a: '内容', n: 7 })
    expect(onOk.mock.calls[0][0]).not.toBe(op.f)
    expect(op.show).toBe(false)
  })

  it('onOk 返回 false 时不关闭', async () => {
    await openMine({ title: 't', onOk: () => false })
    okButton().click()
    await wait(2)
    expect(op.show).toBe(true)
  })

  it('没有 onOk 时点确认直接关闭；点取消关闭且不调用 onOk', async () => {
    await openMine({ title: 't' })
    okButton().click()
    await wait(2)
    expect(op.show).toBe(false)
    closeMine()

    const onOk = vi.fn()
    await openMine({ title: 't', onOk })
    expect(footerButtons()[0].textContent?.trim()).toBe('取消')
    footerButtons()[0].click()
    await wait(2)
    expect(op.show).toBe(false)
    expect(onOk).not.toHaveBeenCalled()
  })

  it('确认按钮：默认文字“确认”、主色；danger 时是危险色；okText 换文字', async () => {
    await openMine({ title: 't' })
    expect(okButton().textContent?.trim()).toBe('确认')
    expect(okButton().className).toContain('el-button--primary')
    closeMine()
    await openMine({ title: 't', danger: true, okText: '确认作废' })
    expect(okButton().textContent?.trim()).toBe('确认作废')
    expect(okButton().className).toContain('el-button--danger')
  })

  it('在输入框里输入，值写进表单', async () => {
    const onOk = vi.fn()
    await openMine({ title: 't', fields: [{ k: 'a', label: 'A' }, { k: 'b', label: 'B', type: 'textarea' }], onOk })
    const input = body().querySelector<HTMLInputElement>('input.el-input__inner')!
    input.value = '张三'
    input.dispatchEvent(new Event('input'))
    const area = body().querySelector<HTMLTextAreaElement>('textarea')!
    area.value = '说明文字'
    area.dispatchEvent(new Event('input'))
    await wait(2)
    okButton().click()
    expect(onOk).toHaveBeenCalledWith({ a: '张三', b: '说明文字' })
  })
})

describe('OpDialog 的文件字段（与原型不同：真的选择本机文件）', () => {
  const cfg: OpConfig = { title: '导入', fields: [{ k: 'file', label: '文件', type: 'file', required: true, accept: '.xlsx,.csv', hint: '支持 xlsx、csv' }] }

  it('没选时显示“尚未选择”和“选择文件”，必填校验不通过；没有原型里“静态原型不读取本机文件”的说明', async () => {
    await openMine(cfg)
    const box = body().querySelector('.op-file')!
    expect(box.querySelector('button')?.textContent?.trim()).toBe('选择文件')
    expect(box.querySelector('span.small.muted')?.textContent).toBe('尚未选择')
    expect(box.querySelector('input[type="file"]')?.getAttribute('accept')).toBe('.xlsx,.csv')
    expect(body().textContent).not.toContain('静态原型')
    expect(okButton().disabled).toBe(true)
  })

  it('点“选择文件”打开本机的文件选择框', async () => {
    await openMine(cfg)
    const input = body().querySelector<HTMLInputElement>('.op-file input[type="file"]')!
    const click = vi.spyOn(input, 'click').mockImplementation(() => {})
    body().querySelector<HTMLButtonElement>('.op-file button')!.click()
    expect(click).toHaveBeenCalledTimes(1)
  })

  it('选了文件后显示文件名、“重新选择”和“移除”，onOk 拿到的是文件本身；点移除回到没选', async () => {
    const onOk = vi.fn()
    await openMine({ ...cfg, onOk })
    const input = body().querySelector<HTMLInputElement>('.op-file input[type="file"]')!
    const file = new File(['a,b'], '名单.csv', { type: 'text/csv' })
    Object.defineProperty(input, 'files', { value: [file], configurable: true })
    input.dispatchEvent(new Event('change'))
    await wait(2)
    const box = body().querySelector('.op-file')!
    expect(box.querySelector('.nm')?.textContent).toBe('名单.csv移除')
    expect(box.querySelector('button')?.textContent?.trim()).toBe('重新选择')
    expect(okButton().disabled).toBe(false)
    okButton().click()
    expect(onOk.mock.calls[0][0].file).toBe(file)

    openOp({ ...cfg, fields: [{ ...cfg.fields![0], value: file }] })
    await wait(2)
    body().querySelector<HTMLAnchorElement>('.op-file .nm a')!.click()
    await wait(2)
    expect(op.f.file).toBe('')
    expect(body().querySelector('.op-file span.small.muted')?.textContent).toBe('尚未选择')
  })
})
