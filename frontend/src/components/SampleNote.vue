<script setup lang="ts">
/* 样本说明条：上游数据页顶部的数据日期和口径说明（NFR-04）。
 * 数据日期、数据池企业数由页面从接口取来传入，这里不带默认值（原型里的默认值是示例数据）。 */
import { Calendar, OfficeBuilding, Warning } from '@element-plus/icons-vue'
import { ElIcon } from 'element-plus'
import { RouterLink } from 'vue-router'
import { routeName } from '@/config/pages'

withDefaults(
  defineProps<{
    /** 数据日期 */
    date?: string
    /** 数据池企业数（家数或区间文案） */
    pool?: number | string
    /** 销量按哪个地区口径 */
    region?: string
    /** 演示看板：数据是模拟的，不给名单入口 */
    demo?: boolean
    /** 显示价格口径 */
    price?: boolean
  }>(),
  { region: '仓库所在地' },
)

const poolRoute = { name: routeName('upstream', 'pool') }
</script>

<template>
  <div class="sample-note">
    <span><ElIcon><Calendar /></ElIcon>数据日期 <b>{{ date ?? '—' }}</b>（T+1，每日 8:00 前发布）</span>
    <span><ElIcon><OfficeBuilding /></ElIcon>数据池 <b>{{ pool ?? '—' }}</b> 家企业<template v-if="!demo">，名单见 <RouterLink v-slot="{ href, navigate }" :to="poolRoute" custom><a :href="href" @click="navigate">数据来源企业名单</a></RouterLink></template></span>
    <span>销量：销售出库 − 退货，按<b>{{ region }}</b>；库存：日末账面实物库存；吨位取整到 1 吨</span>
    <span v-if="price">价格：仅统计已选择上传价格的企业，含税加权均价，修约到 10 元/吨</span>
    <span class="warn"><ElIcon><Warning /></ElIcon>{{ demo ? '演示用模拟数据，不代表任何真实企业或市场' : '样本聚合数据，不代表全市场' }}</span>
    <span><span class="mask-cell" style="min-width:30px;height:18px">—</span> 表示样本不足，不予披露</span>
  </div>
</template>
