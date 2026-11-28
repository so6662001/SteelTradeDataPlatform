<script setup lang="ts">
/* 指标卡：标题、数值、单位，以及环比、同比、备注。数值为 null 即被屏蔽，显示大号屏蔽单元格。
 * 环比、同比不传就不显示这一项，传 null 显示屏蔽单元格。 */
import { QuestionFilled } from '@element-plus/icons-vue'
import { ElIcon, ElTooltip } from 'element-plus'
import { computed, type Component } from 'vue'
import { fmt, pct } from '@/utils/format'
import { resolveIcon } from '@/utils/icons'
import MaskCell from './MaskCell.vue'

const props = withDefaults(
  defineProps<{
    label?: string
    value?: number | string | null
    unit?: string
    /** 小数位数 */
    d?: number
    mom?: number | null
    yoy?: number | null
    momLabel?: string
    /** 标题旁的问号提示 */
    tip?: string
    /** 右上角的图标：Element Plus 图标的名称，或图标组件 */
    icon?: string | Component
    note?: string
  }>(),
  { value: null, d: 0, mom: undefined, yoy: undefined, momLabel: '环比' },
)

const iconComp = computed(() => resolveIcon(props.icon))
</script>

<template>
  <div class="stat">
    <div class="label">{{ label }}<ElTooltip v-if="tip" :content="tip" placement="top"><ElIcon><QuestionFilled /></ElIcon></ElTooltip></div>
    <div class="value num"><MaskCell v-if="value === null" lg /><template v-else>{{ fmt(value, d) }}<span class="unit">{{ unit }}</span></template></div>
    <div class="foot">
      <span v-if="mom !== undefined">{{ momLabel }} <MaskCell v-if="mom === null" /><b v-else :class="mom >= 0 ? 'up' : 'down'">{{ pct(mom) }}</b></span>
      <span v-if="yoy !== undefined">同比 <MaskCell v-if="yoy === null" /><b v-else :class="yoy >= 0 ? 'up' : 'down'">{{ pct(yoy) }}</b></span>
      <span v-if="note">{{ note }}</span>
      <slot></slot>
    </div>
    <div v-if="iconComp" class="ico"><ElIcon><component :is="iconComp" /></ElIcon></div>
  </div>
</template>
