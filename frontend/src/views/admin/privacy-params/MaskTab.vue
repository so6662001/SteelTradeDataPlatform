<script setup lang="ts">
/* “屏蔽率监控”页签。屏蔽率的统计现在没有接口：两张图和一张表的位置照原型留着，里面是说明，不画编出来的数。 */
import { ElTable, ElTableColumn } from 'element-plus'
import { RouterLink } from 'vue-router'
import { WAITING } from './text'

defineProps<{
  /** k_价、k 现行的取值，写在说明里；没取到写“—” */
  kPrice: string
  k: string
}>()
</script>

<template>
  <div class="grid c-3-2" style="margin-bottom:0">
    <div>
      <div class="grp-title"><i></i>按大类的屏蔽单元格比例<small>近 30 日，全部上游的查询命中单元格</small></div>
      <div class="chart-wait" data-role="mask-chart">{{ WAITING.mask }}</div>
    </div>
    <div>
      <div class="grp-title"><i></i>全平台屏蔽率趋势<small>近 12 周，量指标</small></div>
      <div class="chart-wait" data-role="mask-trend">{{ WAITING.mask }}</div>
    </div>
  </div>
  <div class="grid c-3-2 mt12" style="margin-bottom:0">
    <div>
      <div class="grp-title"><i></i>屏蔽率最高的“地区 × 大类”组合<small>供需匹配：样本不足导致上游“买了看不到”的位置。分地区的数暂不向上游提供（临时限制），这张表是限制以前的统计；限制期间怎么统计待确认（需求 N-103（6），OQ-451）</small></div>
      <ElTable :data="[]" border size="small" class="note-table" data-table="mask-top" :empty-text="WAITING.mask">
        <ElTableColumn prop="geo" label="地区" width="70" />
        <ElTableColumn prop="cat" label="大类" width="100" />
        <ElTableColumn label="屏蔽率" min-width="130" />
        <ElTableColumn label="命中单元格" width="96" align="right" />
        <ElTableColumn label="已上架企业数" width="104" align="center" />
        <ElTableColumn prop="act" label="建议动作" min-width="150" />
      </ElTable>
    </div>
    <div>
      <div class="grp-title"><i></i>说明</div>
      <div class="tip-box blue small">
        屏蔽率 = 被屏蔽单元格数 ÷ 查询命中单元格数，只统计单元格个数，<b>不含任何企业的销量、库存、价格数值</b>。<br>
        屏蔽率偏高说明该位置样本稀疏。处理方向依次是：定向招募该地区、品类的下游企业；在购买前的池可用性预估中向上游说明；把该品类的披露粒度调粗（如地区到省、时间到旬），见<RouterLink to="/admin/master-category">全品类主数据工作台</RouterLink>。<b>不应通过降低 k 或放宽优势度来压低屏蔽率。</b><br>
        价格指标屏蔽率高于量指标是预期结果：k_价（{{ kPrice }}）高于 k（{{ k }}），且只有已开启价格上传的企业参与。
      </div>
    </div>
  </div>
</template>

<style scoped src="./privacy-params.css"></style>
