<script setup lang="ts">
/* “按大类统计”页签。原型有两张表：各大类的申报企业数、在传企业数、待映射积压；非钢材待映射的原文品名（带“排入字典建设”）。
 * 这两张表的数据契约里都没有接口（要等数据接入做出来、有了上传数据以后），“排入字典建设”也没有接口。
 * 所以表头照原型留着，表里写明等什么，不编数；“排入字典建设”没有行可点，不出现。 */
import { ElTable, ElTableColumn } from 'element-plus'
import { WAITING } from './text'
</script>

<template>
  <div class="small muted mb12">下游各大类的申报企业数、在传企业数和待映射积压。非钢材品名字典先建哪些，按待映射积压排序（待确认 N-48）。</div>
  <table class="plain-table" data-role="category-stats">
    <thead><tr><th style="width:130px">大类</th><th class="c" style="width:70px">计量</th><th style="width:260px">申报经营的企业</th><th style="width:240px">在传企业</th><th class="r" style="width:110px">在传 / 申报</th><th class="r" style="width:130px">待映射积压</th><th>说明</th></tr></thead>
    <tbody><tr><td colspan="7" class="small muted">{{ WAITING.stat }}</td></tr></tbody>
  </table>
  <div class="sub-h">非钢材待映射的原文品名<small>按积压行数排序，作为非钢材品名字典建设的先后依据</small></div>
  <ElTable :data="[]" size="small" border :empty-text="WAITING.stat" data-role="raw-names">
    <ElTableColumn type="index" label="排序" width="64" align="center" />
    <ElTableColumn label="企业上传的品名原文" min-width="200" />
    <ElTableColumn label="积压" width="110" align="right" />
    <ElTableColumn label="上传企业" width="100" align="right" />
    <ElTableColumn label="常见的数量单位" width="140" />
    <ElTableColumn label="建议" min-width="260" />
    <ElTableColumn label="处理" width="210" />
  </ElTable>
</template>

<style scoped src="./ns-downstream.css"></style>
