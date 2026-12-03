<script setup lang="ts">
/* “上架方式”一块：三种上架方式、不上架、二期的黑名单，选了还没有生效时下面的提示条。照原型的结构和文字。
 * locked：不能改（只读、待审核、现在不能申请），卡片点不动、白名单选不了、没有提示条。
 * applying：现在是未上架或已下架，选了方式以后走的是“申请上架”，不是“确认切换”。 */
import { Aim, CircleCheckFilled, CircleClose, Hide, OfficeBuilding, User, WarningFilled } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElOption, ElSelect, ElTag, ElTooltip } from 'element-plus'
import { computed, type Component } from 'vue'
import type { ListingMode, ListingTargetOption } from '@/api/sdp-downstream-api'
import { MODE_NAME, MODE_OPTIONS, type ModeOption } from './text'

const props = defineProps<{
  /** 现在的上架方式（没有上架是 NONE） */
  mode: ListingMode
  /** 待审核时申请的上架方式 */
  requestedMode?: ListingMode
  orgName: string
  /** 打码的匿名编号，没有是“—” */
  anon: string
  targetOptions: ListingTargetOption[]
  targetsFailed: boolean
  /** 可选的厂家太多、没有取全 */
  targetsTruncated: boolean
  maxTargets: number
  locked: boolean
  applying: boolean
  dirty: boolean
}>()

const pick = defineModel<ListingMode>('pick', { required: true })
const white = defineModel<string[]>('white', { required: true })

const emit = defineEmits<{ confirm: []; cancel: []; reloadTargets: [] }>()

const ICON: Record<ModeOption['icon'], Component> = { OfficeBuilding, User, Aim }

function choose(mode: ListingMode): void {
  if (!props.locked) pick.value = mode
}

const overlap = computed(() => new Map(props.targetOptions.map((t) => [t.buyerId, t])))
/** 白名单里资格大类和本企业申报的经营大类没有重合的厂家 */
const whiteMiss = computed(() => white.value.filter((id) => overlap.value.get(id)?.categoryOverlap === false).map((id) => overlap.value.get(id)!.name))
/** 选的厂家都有重合（有没有重合接口没有给的不算） */
const whiteAllOverlap = computed(() => white.value.length > 0 && white.value.every((id) => overlap.value.get(id)?.categoryOverlap === true))
</script>

<template>
  <div class="card vis" data-block="mode">
    <div class="card-title"><span>上架方式<small>三种方式由企业自选，可随时切换</small></span></div>
    <div class="grid c3" style="margin-bottom:12px">
      <div v-for="o in MODE_OPTIONS" :key="o.mode" class="option-card" :class="{ on: pick === o.mode, locked }" :data-mode="o.mode" @click="choose(o.mode)">
        <div class="ic" :style="{ background: o.bg, color: o.color }"><ElIcon><component :is="ICON[o.icon]" /></ElIcon></div>
        <h4>{{ o.title }}<ElTag v-if="mode === o.mode" size="small" type="success" disable-transitions>当前</ElTag><ElTag v-if="requestedMode === o.mode" size="small" type="warning" disable-transitions>审核中</ElTag></h4>
        <p>{{ o.desc }}</p>
        <ul><li v-for="l in o.points" :key="l">{{ l }}</li></ul>
        <div v-if="o.mode === 'REAL_NAME'" class="eg">名录中显示：<b>{{ orgName }}</b></div>
        <div v-else-if="o.mode === 'ANONYMOUS'" class="eg">名录中显示：<span class="anon-name">{{ anon }}</span></div>
        <div v-else class="eg" @click.stop>
          <div class="mb8">选择可见的厂家（白名单，可多选；可选对象是全部具备资格的厂家，含非钢材品类的厂家）：</div>
          <ElSelect v-model="white" data-role="white" multiple placeholder="请选择厂家" style="width:100%" :disabled="pick !== 'DESIGNATED' || locked" collapse-tags :max-collapse-tags="3" :multiple-limit="maxTargets">
            <ElOption v-for="m in targetOptions" :key="m.buyerId" :label="m.name" :value="m.buyerId" />
          </ElSelect>
          <div v-if="targetsFailed" class="small" style="color:#b26a00;line-height:1.6;margin-top:6px" data-role="targets-failed">可选的厂家没有取到。<ElButton size="small" link type="primary" @click="emit('reloadTargets')">重新加载</ElButton></div>
          <div v-else-if="targetsTruncated" class="small muted" style="line-height:1.6;margin-top:6px" data-role="targets-truncated">可选的厂家很多，这里只列出了前 {{ targetOptions.length }} 家。</div>
          <div v-if="pick === 'DESIGNATED' && whiteMiss.length" class="small" style="color:#b26a00;line-height:1.6;margin-top:6px" data-role="white-miss"><b>{{ whiteMiss.join('、') }}</b> 生产的大类与你申报的经营大类没有重合：即使在白名单里，{{ whiteMiss.length > 1 ? '它们' : '它' }}在名录里也看不到你。要让{{ whiteMiss.length > 1 ? '它们' : '它' }}看到，需要在下面的企业画像里申报经营相应的大类。</div>
          <div v-else-if="pick === 'DESIGNATED' && whiteAllOverlap" class="small muted" style="line-height:1.6;margin-top:6px" data-role="white-ok">所选厂家生产的大类与你申报的经营大类都有重合，它们可以在名录里看到你。</div>
        </div>
        <ElIcon v-if="pick === o.mode" class="check"><CircleCheckFilled /></ElIcon>
      </div>
    </div>
    <div class="grid c2" style="margin-bottom:0">
      <div class="option-card row2" :class="{ on: pick === 'NONE', locked }" data-mode="NONE" @click="choose('NONE')">
        <div class="ic" style="background:#f4f5f7;color:#5b6778"><ElIcon><Hide /></ElIcon></div>
        <div>
          <h4>不上架<ElTag size="small" type="warning" effect="plain" disable-transitions>是否保留待确认</ElTag><ElTag v-if="mode === 'NONE'" size="small" type="success" disable-transitions>当前</ElTag></h4>
          <p>只上传，用于自身行业对标，不出现在名录中，厂家不能订阅。可获得的对标数据范围可能少于上架企业。</p>
        </div>
        <ElIcon v-if="pick === 'NONE'" class="check"><CircleCheckFilled /></ElIcon>
      </div>
      <ElTooltip content="“对指定厂家不可见”不在已确认范围内，暂列二期" placement="top">
        <div class="option-card row2 off" data-mode="BLACKLIST">
          <div class="ic" style="background:#f4f5f7;color:#a0a9b6"><ElIcon><CircleClose /></ElIcon></div>
          <div>
            <h4 style="color:#8a94a3">对指定厂家不可见（黑名单）<span class="level-tag lock" style="margin-left:0">二期</span></h4>
            <p>对除所选厂家以外的全部厂家可见。一期暂不提供；如需屏蔽个别厂家，可先使用“只对指定厂家可见”。</p>
          </div>
        </div>
      </ElTooltip>
    </div>

    <div v-if="dirty && !locked" class="pick-bar" data-role="pick-bar">
      <ElIcon style="color:#d48806;font-size:16px"><WarningFilled /></ElIcon>
      <span>已选择 <b>{{ MODE_NAME[pick] }}</b><template v-if="pick === 'DESIGNATED'">（{{ white.length }} 家厂家）</template>，尚未生效。{{ applying ? '申请上架需要确认企业画像，并经平台运营审核。' : '切换需要确认影响。' }}</span>
      <span style="margin-left:auto"></span>
      <ElButton size="small" @click="emit('cancel')">取消</ElButton>
      <ElButton size="small" type="primary" :disabled="pick === 'DESIGNATED' && !white.length" @click="emit('confirm')">{{ applying ? '申请上架' : pick === mode ? '保存白名单' : '确认切换' }}</ElButton>
    </div>
  </div>
</template>
