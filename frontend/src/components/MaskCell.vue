<script setup lang="ts">
/* 屏蔽单元格：服务端判定不予披露的数值按原型显示成灰色的“—”，不显示 0，也不留空白。
 * 鼠标悬停统一提示“样本不足，不予披露”，不区分具体原因。 */
import { ElTooltip } from 'element-plus'
import { MASK_TIP } from '@/utils/format'

defineProps<{
  /** 悬停提示，不传用统一的提示语 */
  tip?: string
  /** 大号，用在指标卡里 */
  lg?: boolean
}>()
</script>

<template>
  <ElTooltip placement="top" :content="tip || MASK_TIP"><span class="mask-cell" :class="{ lg }">—</span></ElTooltip>
</template>
