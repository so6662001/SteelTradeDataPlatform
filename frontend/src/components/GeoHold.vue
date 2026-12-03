<script setup lang="ts">
/* 分地区的数暂不提供的说明：上游各页原来放分省、分市、销售大区出数的地方，换成这一块。
 * 文字在 geo.ts 的 GEO 里；模板照原型 assets/js/app.js 的 GeoHold 搬运，结构和类名与原型一致。
 * 默认插槽接在“全国的数照常提供”后面，写这一块在全国范围内还能到哪里看。 */
import { WarningFilled } from '@element-plus/icons-vue'
import { ElIcon, ElTag } from 'element-plus'
import { GEO } from './geo'

withDefaults(
  defineProps<{
    /** 这一块原来放的内容，例如“地区分布地图、省级排行、地级市下钻” */
    what?: string
    /** 同一页里已经有一处完整说明时，其余各处只写结论 */
    brief?: boolean
    /** 只写结论时，指到完整说明在哪一块 */
    to?: string
  }>(),
  { what: '', to: '' },
)

const G = GEO
</script>

<template>
  <div class="geo-hold" :class="{brief}">
    <div class="gh-title"><ElIcon><WarningFilled /></ElIcon><span>{{ what ? what + '：' : '' }}{{ G.short }}</span><ElTag size="small" type="warning" effect="plain">临时限制</ElTag></div>
    <div class="gh-text">{{ G.scope }}。<slot></slot></div>
    <template v-if="!brief">
      <div class="gh-text">原因：{{ G.why }}。{{ G.rule }}。披露门槛没有变。</div>
      <div class="gh-tbd"><ElTag size="small" type="warning">待确认</ElTag>{{ G.tbd }}。{{ G.tbd2 }}。</div>
    </template>
    <div v-else class="gh-tbd"><ElTag size="small" type="warning">待确认</ElTag>临时限制，不是业务方的选择；放开条件还没有定（需求 N-103，OQ-412）。{{ to }}</div>
  </div>
</template>
