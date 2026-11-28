<script setup lang="ts">
/* 数值单元格：值为 null 或 undefined 即被屏蔽，显示屏蔽单元格；否则显示千分位数值。
 * 被屏蔽的值不参与前端的合计和排序。 */
import { computed } from 'vue'
import { fmt } from '@/utils/format'
import MaskCell from './MaskCell.vue'

const props = withDefaults(
  defineProps<{
    v?: number | string | null
    /** 小数位数 */
    d?: number
    suffix?: string
    /** 被屏蔽时的悬停提示 */
    tip?: string
    /** 带正负号，并按涨跌着色 */
    signed?: boolean
  }>(),
  { v: null, d: 0 },
)

const text = computed(() => (props.signed && Number(props.v) > 0 ? '+' : '') + fmt(props.v, props.d) + (props.suffix || ''))
const cls = computed(() => (props.signed ? (Number(props.v) > 0 ? 'up' : Number(props.v) < 0 ? 'down' : '') : ''))
</script>

<template>
  <MaskCell v-if="v === null || v === undefined" :tip="tip" /><span v-else class="num" :class="cls">{{ text }}</span>
</template>
