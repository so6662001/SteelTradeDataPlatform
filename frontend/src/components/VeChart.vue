<script setup lang="ts">
/* 图表：把 ECharts 的选项对象画出来。选项变化时整体替换；容器或窗口大小变化时自动重排；
 * 点击图上的元素时触发 chart-click。图表选项可以用 src/utils/chart.ts 里的辅助函数生成。 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { init, type ECharts, type EChartsCoreOption } from '@/charts/echarts'

const props = withDefaults(
  defineProps<{
    option?: EChartsCoreOption
    height?: string
  }>(),
  { height: '300px' },
)

const emit = defineEmits<{ 'chart-click': [params: unknown] }>()

const el = ref<HTMLElement>()
let chart: ECharts | undefined
let observer: ResizeObserver | undefined
const resize = (): void => {
  chart?.resize()
}

onMounted(() => {
  if (!el.value) return
  chart = init(el.value)
  if (props.option) chart.setOption(props.option)
  chart.on('click', (p: unknown) => emit('chart-click', p))
  window.addEventListener('resize', resize)
  if (window.ResizeObserver) {
    observer = new ResizeObserver(resize)
    observer.observe(el.value)
  }
})

watch(
  () => props.option,
  (v) => {
    if (chart && v) chart.setOption(v, true)
  },
)

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  observer?.disconnect()
  chart?.dispose()
  chart = undefined
})
</script>

<template>
  <div ref="el" :style="{ height: height, width: '100%' }"></div>
</template>
