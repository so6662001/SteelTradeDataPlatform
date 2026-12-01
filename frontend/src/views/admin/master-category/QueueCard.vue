<script setup lang="ts">
/* 待映射队列：企业上传的原文里没有对上标准值的品名、材质、规格、品牌，按大类分组，确认或改选以后写入别名库。
 * 队列现在没有接口（等“标准化与映射”，T-M2-09）：这里只有原型的表头和筛选，表里是一句说明，“确认”“改选”“批量确认”都没有做。
 * 各大类的积压数品类树的接口里有，下拉框里带着。 */
import { Check } from '@element-plus/icons-vue'
import { ElButton, ElCheckbox, ElIcon, ElOption, ElSelect } from 'element-plus'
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
    <table class="plain-table" data-table="queue">
      <thead><tr><th style="width:110px">大类</th><th style="width:70px">类型</th><th>原始值</th><th style="width:100px" class="r">出现企业数</th><th style="width:110px" class="r">影响行数</th><th>系统推荐标准值</th><th style="width:92px" class="r">置信度</th><th v-if="store.canEdit.value" style="width:130px">操作</th></tr></thead>
      <tbody><tr><td :colspan="store.canEdit.value ? 8 : 7" class="small muted" data-role="waiting-queue">{{ WAITING.queue }}</td></tr></tbody>
    </table>
    <div class="tbl-foot">
      <span>队列只展示原始值、出现企业数与影响行数，不展示来源企业名称与数值。置信度不低于 95% 的映射自动生效，不进入本队列（优特钢、不锈钢为 97%；阈值可配置）。</span>
    </div>
  </div>
</template>

<style scoped src="./master-category.css"></style>
