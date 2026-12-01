<script setup lang="ts">
/* 主数据编辑器里“标准取值表”一种的表单（MD-27）：取值、等价写法、启用停用，右边是增加取值、批量粘贴、从候选取值纳入和校验。
 * 上传过某个数值的企业数、纳入门槛接口里没有：那一列写“—”，门槛由后端在影响评估时判断。
 * 已经启用过的取值不能删除，只能停用；新加的可以移除。 */
import { CircleCheck, CircleClose } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElInput, ElInputNumber, ElSwitch, ElTag } from 'element-plus'
import { computed, ref } from 'vue'
import { NO_DATA, WAITING } from './text'
import { addValues, pasteMessage, removeRow, valChecks, valSorted, type ValForm } from './values'

const props = defineProps<{ form: ValForm }>()

const add = ref<number | undefined>(undefined)
const paste = ref('')
const pasteMsg = ref('')

const rows = computed(() => valSorted(props.form))
const checks = computed(() => valChecks(props.form))
const included = (num: number): boolean => props.form.rows.some((r) => r.num === num)

function addOne(): void {
  addValues(props.form, [add.value])
  add.value = undefined
}

function addPasted(): void {
  pasteMsg.value = pasteMessage(addValues(props.form, paste.value.split(/[\s,，、;；]+/).filter(Boolean)))
  paste.value = ''
}

</script>

<template>
  <div data-role="val-panel">
    <div class="row" style="gap:16px;margin-bottom:10px"><span>品名 <b>{{ form.productName }}</b></span><span>维度 <b>{{ form.dimName }}</b><template v-if="form.unit">（{{ form.unit }}）</template></span><span class="small muted" data-role="val-threshold">{{ WAITING.valueStats }}</span></div>
    <div class="grid" style="grid-template-columns:minmax(0,1.5fr) minmax(0,1fr);gap:16px;margin-bottom:0">
      <div>
        <table class="plain-table ed-table" data-table="val-rows">
          <thead><tr><th style="width:84px">数值</th><th style="width:120px">所在的段</th><th>等价写法（逗号分隔）</th><th style="width:96px" class="r">上传企业数</th><th style="width:70px">启用</th><th style="width:50px">操作</th></tr></thead>
          <tbody>
            <tr v-for="x in rows" :key="x.num" :class="{ add: x.isNew }">
              <td class="num"><b>{{ x.code }}</b><ElTag v-if="x.isNew" size="small" type="success" effect="plain" style="margin-left:4px">新增</ElTag></td>
              <td class="small">{{ x.band }}</td>
              <td><ElInput v-model="x.alias" size="small" :placeholder="`如 ${x.code}mm、${x.code}厚`" /></td>
              <td class="r"><span class="muted" :title="WAITING.valueStats">{{ NO_DATA }}</span></td>
              <td><ElSwitch v-model="x.on" size="small" :disabled="x.isNew" /></td>
              <td><ElButton v-if="x.isNew" size="small" link type="danger" @click="removeRow(form, x)">移除</ElButton></td>
            </tr>
            <tr v-if="!rows.length"><td colspan="6" class="muted" style="text-align:center">还没有取值，从右边增加</td></tr>
          </tbody>
        </table>
        <div class="small muted mt8" style="line-height:1.6">已启用过的取值不能删除，只能停用：停用后这个数值并回“其他取值”。所在的段由分段字典自动确定。</div>
      </div>
      <div>
        <div class="side-panel-title" style="margin-top:0">增加取值</div>
        <div class="row" style="gap:6px"><ElInputNumber v-model="add" size="small" :min="0" :step="0.25" :precision="2" :controls="false" placeholder="数值" style="width:110px" data-role="val-add" /><ElButton size="small" type="primary" plain data-role="val-add-btn" @click="addOne">增加</ElButton></div>
        <div class="side-panel-title">批量粘贴</div>
        <ElInput v-model="paste" type="textarea" :rows="3" placeholder="从表格粘贴一列数值，或用逗号、空格、换行分隔，如：3.25, 3.5, 3.75" data-role="val-paste" />
        <div class="row mt8"><ElButton size="small" :disabled="!paste.trim()" @click="addPasted">解析并加入</ElButton><span v-if="pasteMsg" class="small muted" data-role="val-paste-msg">{{ pasteMsg }}</span></div>
        <div class="side-panel-title">从候选取值纳入</div>
        <div v-if="!form.candidates.length" class="small muted">这个品名和维度暂无候选取值</div>
        <div v-for="c in form.candidates" :key="c.valueId" class="seg-line" data-role="val-cand"><b>{{ c.code }}</b><ElButton size="small" link type="primary" :disabled="included(c.num)" @click="addValues(form, [c.num])">{{ included(c.num) ? '已加入' : '纳入' }}</ElButton></div>
        <div class="side-panel-title">校验</div>
        <div v-for="c in checks" :key="c.t" class="chk-line" :class="{ ok: c.ok }"><ElIcon><component :is="c.ok ? CircleCheck : CircleClose" /></ElIcon>{{ c.t }}<span v-if="!c.ok && c.why" class="small">：{{ c.why }}</span></div>
      </div>
    </div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
