<script setup lang="ts">
/* 拆分归口项：从一个大类的“其他品名”里拆出一个新的标准品名。
 * 归口项里出现最多的原始品名要等映射做出来才有（T-M2-09），候选表现在是空的；新品名可以直接填，停在“提交复核”前面。 */
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElOption, ElSelect, ElTable, ElTableColumn } from 'element-plus'
import { computed, reactive, watch } from 'vue'
import { useMasterCategory } from './store'
import { NO_DATA, WAITING, percentText } from './text'

const store = useMasterCategory()

const form = reactive({ name: '', template: '' })

const products = computed(() => store.split.category?.products.filter((p) => !p.longTail) ?? [])

watch(
  () => store.split.open,
  (open) => {
    if (open) Object.assign(form, { name: '', template: products.value.length ? products.value[0].productId : 'new' })
  },
)
</script>

<template>
  <ElDialog v-model="store.split.open" :title="'拆分归口项 · ' + (store.split.category ? store.split.category.name : '') + ' › 其他品名'" width="660px" data-dialog="split">
    <template v-if="store.split.category">
      <div class="small muted mb8">“其他品名”占{{ store.split.category.name }}入库行数的 {{ store.split.category.otherShare === null ? NO_DATA : percentText(store.split.category.otherShare) }}。下列为归口项中出现最多的原始品名，选择一项拆出为新的标准品名：</div>
      <ElTable :data="[]" size="small" border class="note-table" data-table="split-cands">
        <template #empty>{{ WAITING.split }}</template>
        <ElTableColumn label="" width="46" align="center" />
        <ElTableColumn label="归口项中的原始品名" min-width="170" />
        <ElTableColumn label="出现企业数" width="110" align="right" />
        <ElTableColumn label="占该大类行数" width="120" align="right" />
        <ElTableColumn label="相近写法" min-width="170" />
      </ElTable>
      <ElForm label-width="110px" class="mt16">
        <ElFormItem label="新标准品名"><ElInput v-model="form.name" placeholder="请选择上方原始品名，或直接输入" /></ElFormItem>
        <ElFormItem label="规格属性模板"><ElSelect v-model="form.template" style="width:100%"><ElOption v-for="p in products" :key="p.productId" :label="'沿用“' + p.name + '”的模板'" :value="p.productId" /><ElOption label="新建模板" value="new" /></ElSelect></ElFormItem>
      </ElForm>
      <div class="tip-box small">拆出后，归口项内匹配的历史数据自动回补到新品名并重算；新品名可单独下钻，“其他品名”仍只参与大类级聚合，不开放下钻。提交后须另一人复核。</div>
    </template>
    <template #footer><ElButton @click="store.split.open = false">取消</ElButton><ElButton type="primary" disabled :title="WAITING.split">提交复核</ElButton></template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
