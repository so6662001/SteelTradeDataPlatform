<script setup lang="ts">
/* “厂家在名录中看到的你”：按页面上现在选的上架方式和填的画像画一张名录卡片（还没有确认的也画，标明“预览 · 尚未生效”）。
 * 照原型的结构和文字。质量评级、活跃等级、接入时长由平台记录和评定，现在没有接口，写“—”；价格数据显示后端返回的。 */
import { CircleCloseFilled, Hide } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElRadioButton, ElRadioGroup, ElTag } from 'element-plus'
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import type { ListingMode } from '@/api/sdp-downstream-api'
import { categoryName, hasNonSteel, hasSteel, locText, type Names, type ProfileForm } from './model'
import { CANTS, NO_DATA, WAITING } from './text'

const props = defineProps<{
  /** 页面上现在选的上架方式 */
  pick: ListingMode
  orgName: string
  /** 匿名上架时卡片上的编号（打码的） */
  anon: string
  form: ProfileForm
  names: Names
  regionName: (code: string) => string
  /** same：和现在生效的一样；preview：改了还没有确认；pending：随上架申请等审核 */
  state: 'same' | 'preview' | 'pending'
  providesPrice: boolean | undefined
}>()

const viewer = defineModel<'in' | 'out'>('viewer', { required: true })

const steel = computed(() => hasSteel(props.form, props.names))
const nonSteel = computed(() => hasNonSteel(props.form, props.names))
const loc = computed(() => locText(props.form.loc, props.regionName))
const hidden = computed(() => props.pick === 'NONE' || (props.pick === 'DESIGNATED' && viewer.value === 'out'))
</script>

<template>
  <div class="card vis" data-block="preview">
    <div class="card-title">
      <span>厂家在名录中看到的你</span>
      <span class="right">
        <ElTag v-if="state === 'preview'" size="small" type="warning" effect="plain" disable-transitions>预览 · 尚未生效</ElTag>
        <ElTag v-else-if="state === 'pending'" size="small" type="warning" effect="plain" disable-transitions>审核通过后生效</ElTag>
        <ElTag v-else size="small" type="success" effect="plain" disable-transitions>与当前生效内容一致</ElTag>
      </span>
    </div>
    <div v-if="pick === 'DESIGNATED'" class="viewer">
      查看身份
      <ElRadioGroup v-model="viewer" size="small"><ElRadioButton value="in">白名单内的厂家</ElRadioButton><ElRadioButton value="out">其他厂家</ElRadioButton></ElRadioGroup>
    </div>
    <div v-if="hidden" class="empty-block" style="border:1px dashed var(--stp-border);border-radius:8px" data-role="hidden">
      <div class="big"><ElIcon><Hide /></ElIcon></div>
      {{ pick === 'NONE' ? '不上架：你不会出现在任何厂家的企业名录中' : '白名单以外的厂家在企业名录中看不到你，也搜索不到' }}
    </div>
    <div v-else class="dir-card">
      <div class="nm">
        <span v-if="pick === 'ANONYMOUS'" class="anon-name">{{ anon }}</span>
        <span v-else>{{ orgName }}</span>
        <ElTag size="small" effect="plain" :type="pick === 'ANONYMOUS' ? 'info' : 'primary'" disable-transitions>{{ pick === 'ANONYMOUS' ? '匿名上架' : pick === 'DESIGNATED' ? '仅对指定厂家可见' : '实名' }}</ElTag>
      </div>
      <div class="tags">
        <ElTag size="small" type="info" disable-transitions>{{ loc }}</ElTag>
        <ElTag v-for="c in form.cats" :key="c" size="small" disable-transitions>{{ categoryName(names, c) }}{{ c === form.main ? ' · 主营' : '' }}</ElTag>
        <ElTag size="small" type="success" disable-transitions :title="WAITING.platform">质量评级 {{ NO_DATA }}</ElTag>
        <ElTag size="small" type="success" effect="plain" disable-transitions :title="WAITING.platform">活跃等级 {{ NO_DATA }}</ElTag>
      </div>
      <dl>
        <dt>所在省市</dt><dd>{{ loc }}<span class="src">自主申报</span></dd>
        <dt>经营大类</dt><dd>{{ form.cats.map((c) => categoryName(names, c)).join('、') || '—' }}<span class="src">自主申报；每家厂家只看到与它的资格大类重合的部分</span></dd>
        <template v-if="steel"><dt>规模档（钢材）</dt><dd>年销量 {{ names.steelBand[form.steelBand] || '未申报' }}<span class="src">自主申报</span></dd></template>
        <template v-if="nonSteel"><dt>规模档（非钢材）</dt><dd>年销售额 {{ names.nsBand[form.nsBand] || '未申报' }}<span class="src">自主申报</span></dd></template>
        <dt>数据覆盖声明</dt><dd>{{ names.coverage[form.coverage] || '—' }}<span class="src">自主申报</span></dd>
        <template v-if="steel"><dt>价格数据</dt><dd data-role="price"><span :title="providesPrice === undefined ? WAITING.price : undefined">{{ providesPrice === undefined ? NO_DATA : providesPrice ? '提供' : '不提供' }}</span><span class="src">企业确认</span></dd></template>
        <dt>接入时长</dt><dd><span :title="WAITING.platform">{{ NO_DATA }}</span><span class="src">平台记录</span></dd>
        <dt>数据质量评级</dt><dd><span :title="WAITING.platform">{{ NO_DATA }}</span><span class="src">平台评定</span></dd>
        <dt>近 3 个月活跃等级</dt><dd><span :title="WAITING.platform">{{ NO_DATA }}</span><span class="src">平台评定，只分 活跃 / 一般 / 停更</span></dd>
      </dl>
      <div class="foot"><span>厂家按名额订阅，订阅后只能看到包含你在内的聚合数据</span><ElButton size="small" type="primary" plain disabled>加入购物清单</ElButton></div>
    </div>

    <div class="tip-box red small mt12">
      <b>无论哪种上架方式，厂家都看不到：</b>
      <div class="cant">
        <span v-for="c in CANTS" :key="c"><ElIcon><CircleCloseFilled /></ElIcon>{{ c }}</span>
      </div>
    </div>
    <div class="small muted mt8">想看厂家订阅后看到的聚合数据长什么样，可以打开 <RouterLink to="/downstream/ledger">上游视角预览</RouterLink>。</div>
  </div>
</template>
