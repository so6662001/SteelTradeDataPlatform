<script setup lang="ts">
/* 配置披露粒度（一个大类）：最细地区、最细时间、最细规格层级和变更原因。
 * 披露粒度的现值和修改都还没有接口（T-M4-03），所以三项没有初始值，填好以后停在“提交复核”前面。 */
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElRadioButton, ElRadioGroup } from 'element-plus'
import { reactive, watch } from 'vue'
import { useMasterCategory } from './store'
import { LEVELS, WAITING } from './text'

const store = useMasterCategory()

const form = reactive({ geo: '', time: '', spec: 0, reason: '' })

watch(
  () => store.grain.open,
  (open) => {
    if (open) Object.assign(form, { geo: '', time: '', spec: 0, reason: '' })
  },
)
</script>

<template>
  <ElDialog v-model="store.grain.open" :title="'配置披露粒度 · ' + (store.grain.category ? store.grain.category.name : '')" width="580px" data-dialog="grain">
    <template v-if="store.grain.category">
      <ElForm label-width="110px">
        <ElFormItem label="最细地区">
          <ElRadioGroup v-model="form.geo"><ElRadioButton value="市" label="地级市" /><ElRadioButton value="省" label="省" /></ElRadioGroup>
        </ElFormItem>
        <ElFormItem label="最细时间">
          <ElRadioGroup v-model="form.time"><ElRadioButton value="日" label="日" /><ElRadioButton value="旬" label="旬" /><ElRadioButton value="月" label="月" /></ElRadioGroup>
        </ElFormItem>
        <ElFormItem label="最细规格层级">
          <ElRadioGroup v-model="form.spec">
            <ElRadioButton v-for="(l, i) in LEVELS.slice(1)" :key="l.k" :value="i + 2" :label="l.t" :disabled="store.grain.category.depth === null || i + 2 > store.grain.category.depth" />
          </ElRadioGroup>
          <div class="small muted" style="line-height:1.6;margin-top:4px">受标准化深度约束：{{ store.grain.category.name }}当前为 {{ store.grain.category.depth === null ? '—' : 'L' + store.grain.category.depth }}，高于该深度的层级不可选。单规格仅在满足披露门槛时展示。</div>
        </ElFormItem>
        <ElFormItem label="变更原因"><ElInput v-model="form.reason" type="textarea" :rows="2" placeholder="如：该品类在地级市的屏蔽率过高，调整为按省披露" /></ElFormItem>
      </ElForm>
      <div class="tip-box blue small">样本稀疏的品类默认更粗（如地区到省、时间到旬），以降低屏蔽率。披露粒度属于关键配置：<b>提交后须由另一人复核方可生效</b>，变更留痕，并在生效前向上游公告。价格指标的粒度不得比量指标更细。</div>
      <div class="tip-box orange small mt8" data-role="waiting">{{ WAITING.grain }}现在的披露粒度这里看不到，三项先空着。</div>
    </template>
    <template #footer><ElButton @click="store.grain.open = false">取消</ElButton><ElButton type="primary" disabled :title="WAITING.grain">提交复核</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
