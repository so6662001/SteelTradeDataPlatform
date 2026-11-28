<script setup lang="ts">
/* 通用操作弹窗。状态和打开方法在 op-dialog.ts（openOp）。
 * 与原型的差别只有文件字段：原型点“选择文件”只填入一个示例文件名，这里真的打开本机的文件选择框，值是选中的文件。 */
import { Document, Upload } from '@element-plus/icons-vue'
import {
  ElButton,
  ElCheckbox,
  ElCheckboxGroup,
  ElDatePicker,
  ElDescriptions,
  ElDescriptionsItem,
  ElDialog,
  ElForm,
  ElFormItem,
  ElIcon,
  ElInput,
  ElInputNumber,
  ElOption,
  ElRadio,
  ElRadioGroup,
  ElSelect,
} from 'element-plus'
import { computed } from 'vue'
import { op, type OpField, type OpOption } from './op-dialog'

const fields = computed(() => ((op.cfg && op.cfg.fields) || []).filter((x) => !x.show || x.show(op.f)))

/** 必填但还没填的字段名，用顿号连接 */
const miss = computed(() => {
  const m = fields.value.filter((x) => {
    const v = op.f[x.k]
    return x.required && (Array.isArray(v) ? !v.length : !String(v === null || v === undefined ? '' : v).trim())
  })
  return m.length ? m.map((x) => x.label).join('、') : ''
})

const optValue = (o: OpOption): string | number => (typeof o === 'object' ? o.value || (o as unknown as string) : o)
const optLabel = (o: OpOption): string | number => (typeof o === 'object' ? o.label || (o as unknown as string) : o)

function ok(): void {
  const c = op.cfg
  const f = Object.assign({}, op.f)
  if (c && c.onOk && c.onOk(f) === false) return
  op.show = false
}

function pickFile(e: MouseEvent): void {
  const box = (e.currentTarget as HTMLElement).closest('.op-file')
  box?.querySelector<HTMLInputElement>('input[type="file"]')?.click()
}

function onFile(x: OpField, e: Event): void {
  const input = e.target as HTMLInputElement
  const file = input.files && input.files[0]
  if (file) op.f[x.k] = file
  input.value = ''
}

const fileName = (v: unknown): string => (v instanceof File ? v.name : String(v))
</script>

<template>
  <ElDialog v-model="op.show" :title="op.cfg ? op.cfg.title : ''" :width="(op.cfg && op.cfg.width) || '580px'" append-to-body class="op-dlg">
    <template v-if="op.cfg">
      <div v-if="op.cfg.desc" class="op-desc">{{ op.cfg.desc }}</div>
      <ElDescriptions v-if="op.cfg.info" :column="1" border size="small" style="margin-bottom:14px">
        <ElDescriptionsItem v-for="r in op.cfg.info" :key="r[0]" :label="r[0]">{{ r[1] }}</ElDescriptionsItem>
      </ElDescriptions>
      <ElForm :label-width="op.cfg.labelWidth || '104px'" @submit.prevent>
        <ElFormItem v-for="x in fields" :key="x.k" :label="x.label" :required="x.required">
          <ElInput v-if="x.type === 'textarea'" v-model="op.f[x.k] as string" type="textarea" :rows="x.rows || 3" :placeholder="x.placeholder" />
          <ElSelect v-else-if="x.type === 'select'" v-model="op.f[x.k] as string | string[]" :multiple="x.multiple" :placeholder="x.placeholder || '请选择'" style="width:100%"><ElOption v-for="o in x.options" :key="optValue(o)" :label="optLabel(o)" :value="optValue(o)" /></ElSelect>
          <ElRadioGroup v-else-if="x.type === 'radio'" v-model="op.f[x.k] as string"><ElRadio v-for="o in x.options" :key="optValue(o)" :value="optValue(o)">{{ optLabel(o) }}</ElRadio></ElRadioGroup>
          <ElCheckboxGroup v-else-if="x.type === 'checks'" v-model="op.f[x.k] as string[]"><ElCheckbox v-for="o in x.options" :key="optValue(o)" :value="optValue(o)">{{ optLabel(o) }}</ElCheckbox></ElCheckboxGroup>
          <ElDatePicker v-else-if="x.type === 'date'" v-model="op.f[x.k] as string" type="date" value-format="YYYY-MM-DD" :placeholder="x.placeholder || '选择日期'" style="width:180px" />
          <ElInputNumber v-else-if="x.type === 'number'" v-model="op.f[x.k] as number" :min="x.min" :max="x.max" controls-position="right" style="width:160px" />
          <div v-else-if="x.type === 'file'" class="op-file">
            <input type="file" hidden :accept="x.accept" @change="onFile(x, $event)">
            <ElButton size="small" @click="pickFile"><ElIcon><Upload /></ElIcon>{{ op.f[x.k] ? '重新选择' : '选择文件' }}</ElButton>
            <span v-if="op.f[x.k]" class="nm"><ElIcon><Document /></ElIcon>{{ fileName(op.f[x.k]) }}<a href="#" @click.prevent="op.f[x.k] = ''">移除</a></span>
            <span v-else class="small muted">尚未选择</span>
          </div>
          <ElInput v-else v-model="op.f[x.k] as string" :placeholder="x.placeholder" />
          <div v-if="x.hint" class="small muted" style="line-height:1.6;width:100%">{{ x.hint }}</div>
        </ElFormItem>
      </ElForm>
      <div v-if="op.cfg.tip" class="tip-box small" :class="op.cfg.tipType || 'blue'">{{ op.cfg.tip }}</div>
    </template>
    <template #footer>
      <span v-if="miss" class="small" style="color:#b26a00;margin-right:12px">请填写：{{ miss }}</span>
      <ElButton @click="op.show = false">取消</ElButton>
      <ElButton :type="op.cfg && op.cfg.danger ? 'danger' : 'primary'" :disabled="!!miss" @click="ok">{{ (op.cfg && op.cfg.okText) || '确认' }}</ElButton>
    </template>
  </ElDialog>
</template>
