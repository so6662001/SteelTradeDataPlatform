<script setup lang="ts">
/* 待映射队列：企业上传的原文里没有对上标准值的品名、材质、规格、品牌，按大类分组，确认或改选以后写入别名库。
 * 队列现在没有接口（等“标准化与映射”，T-M2-09）：这里只有原型的表头（连同选择框一列）和筛选，表里是一句说明，“确认”“改选”“批量确认”都没有做。
 * 各大类的积压数品类树的接口里有，下拉框里带着。 */
import { Check } from '@element-plus/icons-vue'
import { ElButton, ElCheckbox, ElIcon, ElOption, ElSelect, ElTable, ElTableColumn } from 'element-plus'
import { ref } from 'vue'
import { useMasterCategory } from './store'
import { WAITING, countText } from './text'

const store = useMasterCategory()

/** 筛选的大类；从总览点积压数过来的带着那个大类 */
const category = defineModel<string>('category', { default: '' })
const high = ref(false)
</script>

<template>
  <div id="queue" class="card" data-block="queue">
    <div class="card-title">
      <span>待映射队列<small>按大类分组；待映射数据不参与聚合，确认后写入别名库并自动回补</small></span>
      <span class="right">
        <ElSelect v-model="category" size="small" style="width:140px" clearable placeholder="全部大类" data-role="queue-category"><ElOption v-for="c in store.categories.value" :key="c.categoryId" :label="c.mappingBacklog === null ? c.name : c.name + '（' + countText(c.mappingBacklog) + '）'" :value="c.categoryCode" /></ElSelect>
        <ElCheckbox v-model="high" size="small" disabled :title="WAITING.queue">只看置信度不低于 90%</ElCheckbox>
        <ElButton v-if="store.canEdit.value" size="small" type="primary" disabled :title="WAITING.queue"><ElIcon><Check /></ElIcon>批量确认（0）</ElButton>
      </span>
    </div>
    <ElTable :data="[]" size="small" border class="note-table" data-table="queue">
      <template #empty><span data-role="waiting-queue">{{ WAITING.queue }}</span></template>
      <ElTableColumn label="大类" width="110" />
      <ElTableColumn v-if="store.canEdit.value" type="selection" width="42" />
      <ElTableColumn label="类型" width="70" />
      <ElTableColumn label="原始值" min-width="170" />
      <ElTableColumn label="出现企业数" width="100" align="right" />
      <ElTableColumn label="影响行数" width="110" align="right" />
      <ElTableColumn label="系统推荐标准值" min-width="210" />
      <ElTableColumn label="置信度" width="92" align="right" />
      <ElTableColumn v-if="store.canEdit.value" label="操作" width="130" align="center" />
    </ElTable>
    <div class="tbl-foot">
      <span>队列只展示原始值、出现企业数与影响行数，不展示来源企业名称与数值。置信度不低于 95% 的映射自动生效，不进入本队列（优特钢、不锈钢为 97%；阈值可配置）。</span>
    </div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
