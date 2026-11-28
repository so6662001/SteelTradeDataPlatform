<script setup lang="ts">
/* 价格覆盖率标签（上游侧每个价格数旁展示）：只展示区间。没有区间时显示屏蔽单元格。
 * 正式接口直接给区间（band）；r 是为了与原型的用法一致而保留的，传了 band 就不看 r。 */
import { ElTooltip } from 'element-plus'
import { computed } from 'vue'
import { coverBand } from '@/utils/format'
import MaskCell from './MaskCell.vue'

const props = withDefaults(
  defineProps<{
    r?: number | null
    /** 区间文案，例如“30%–60%” */
    band?: string | null
  }>(),
  { r: null },
)

const b = computed(() => props.band || coverBand(props.r))
</script>

<template>
  <MaskCell v-if="!b" />
  <ElTooltip v-else placement="top" content="价格覆盖率 = 有价样本销量 ÷ 全部销量，只展示区间；不披露有价样本的精确销量与金额合计">
    <span class="cover-tag">覆盖率 {{ b }}</span>
  </ElTooltip>
</template>
