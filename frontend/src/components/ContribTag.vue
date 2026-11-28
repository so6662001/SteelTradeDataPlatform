<script setup lang="ts">
/* 贡献企业数标签：只展示区间，不展示精确家数和企业名称。没有区间（样本不足）时显示屏蔽单元格。
 * 正式接口直接给区间（band）；n 是为了与原型的用法一致而保留的，传了 band 就不看 n。 */
import { UserFilled } from '@element-plus/icons-vue'
import { ElIcon, ElTooltip } from 'element-plus'
import { computed } from 'vue'
import { band as bandOf } from '@/utils/format'
import MaskCell from './MaskCell.vue'

const props = withDefaults(
  defineProps<{
    n?: number | null
    /** 区间文案，例如“5–9” */
    band?: string | null
    /** 区间前面的字，例如“有价 ” */
    label?: string
  }>(),
  { n: null },
)

const b = computed(() => props.band || bandOf(props.n))
</script>

<template>
  <MaskCell v-if="!b" />
  <ElTooltip v-else placement="top" content="贡献企业数只展示区间，不展示精确家数与企业名称">
    <span class="contrib-tag" :class="{ b1: b === '5–9' }"><ElIcon><UserFilled /></ElIcon>{{ label || '' }}{{ b }} 家</span>
  </ElTooltip>
</template>
