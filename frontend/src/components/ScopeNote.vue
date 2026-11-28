<script setup lang="ts">
/* 可见范围说明（UP-115）：上游各页共用。列出资格大类，写明范围来自资格品类，给出申请增加资格品类的入口。
 * 品类有效池不足最小规模的资格大类单独标出（PV-119）；范围外的大类不列出、不占位。
 * 范围由服务端给出，放在 useScopeStore 里，这里只展示。 */
import { View } from '@element-plus/icons-vue'
import { ElIcon, ElTooltip } from 'element-plus'
import { RouterLink } from 'vue-router'
import { routeName } from '@/config/pages'
import { useScopeStore } from '@/stores/scope'

withDefaults(
  defineProps<{
    /** 这段说明讲的是哪里，例如“量价视图” */
    what?: string
    /** 不带卡片的边框和底色 */
    plain?: boolean
  }>(),
  { what: '本页' },
)

const s = useScopeStore()
const qualRoute = { name: routeName('upstream', 'qualification') }
</script>

<template>
  <div class="scope-note" :class="{ card: !plain }">
    <span class="sn-h"><ElIcon><View /></ElIcon>可见范围</span>
    <span class="sn-cats">
      <template v-for="c in s.eff" :key="c.name">
        <ElTooltip v-if="!c.ok" placement="top" :content="'资格大类“' + c.name + '”的品类有效池（数据池里申报经营该大类的企业）只有 ' + c.n + ' 家，少于最小规模 ' + c.min + ' 家，还差 ' + c.short + ' 家。这个大类暂不提供任何聚合数据，也不计入合计；到名录里再选入申报经营该大类的企业即可。'">
          <span class="unit-pill off">{{ c.name }}<i>有效池差 {{ c.short }} 家</i></span>
        </ElTooltip>
        <span v-else class="unit-pill" :class="{ ns: c.ns }">{{ c.name }}</span>
      </template>
    </span>
    <span class="sn-t">{{ what }}只显示贵厂资格品类所在的大类；其他大类不在可见范围内，不出现在筛选项、表头、图例和合计里。范围来自厂家资格登记，不能在页面上扩大。<template v-if="s.shortCats.length">标“有效池差 N 家”的大类暂不提供数据。</template></span>
    <RouterLink v-slot="{ href, navigate }" :to="qualRoute" custom><a class="sn-a" :href="href" @click="navigate">申请增加资格品类 ›</a></RouterLink>
  </div>
</template>
