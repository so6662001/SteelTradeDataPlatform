<script setup lang="ts">
/* 一种数据类型（销售或库存）的上传条件：自然语言写的条件列表、每个条件在哪里执行、没有保存的修改的提示。
 * 页面上列的是草稿（有的话），否则是待生效的版本，再否则是现在执行的版本。
 * 有待生效的版本时后端不让改（要先撤销它，OQ-333）：添加、删除都点不了，并说明原因。 */
import { CircleCheck, Delete, Filter, Monitor, Plus } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElTag, ElTooltip, vLoading } from 'element-plus'
import { computed } from 'vue'
import type { UploadRuleCondition, UploadRuleDataType, UploadRuleDimension } from '@/api/sdp-downstream-api'
import PageLink from './PageLink.vue'
import { READONLY_TIP, TYPE_NAME, conditionKey, conditionView, prefixOf, type DimMap } from './text'

export interface SourceView {
  code: string
  name: string
  grainName: string
  daily: boolean
  /** 现在的粒度从哪个业务日期起用的；行级的不写 */
  since: string
}

const props = defineProps<{
  dataType: UploadRuleDataType
  /** 选中的来源系统；一个来源系统都没有（或没有取到）时是 null */
  source: SourceView | null
  list: UploadRuleCondition[]
  /** 草稿相对现在执行的规则多出来的条件 */
  added: UploadRuleCondition[]
  dims: DimMap
  /** 有没有没保存的修改（销售、库存任何一种有就算） */
  dirty: boolean
  /** 没保存的修改的说明：“销售规则新增 1 个条件；库存规则移除 1 个条件” */
  dirtyText: string
  canOperate: boolean
  /** 现在改不了的原因（有待生效的版本）；能改是空串 */
  locked: string
  loading: boolean
  failed: boolean
  busy: boolean
}>()

const emit = defineEmits<{ add: []; trial: []; discard: []; remove: [condition: UploadRuleCondition]; reload: [] }>()

const sales = computed(() => props.dataType === 'SALES')
const typeName = computed(() => TYPE_NAME[props.dataType])
const daily = computed(() => props.source?.daily === true)
const addedKeys = computed(() => new Set(props.added.map(conditionKey)))
const isAdded = (c: UploadRuleCondition): boolean => addedKeys.value.has(conditionKey(c))
const erpOnly = (c: UploadRuleCondition): boolean => sales.value && daily.value && props.dims[c.dim]?.erpOnlyInDailySummary === true
/** 销售按日汇总上传时只在 ERP 端执行的那几个条件的名字 */
const erpOnlyNames = computed(() =>
  (Object.values(props.dims) as UploadRuleDimension[])
    .filter((d) => d.erpOnlyInDailySummary)
    .map((d) => `“${d.label}上下限”`)
    .join(''),
)

function execTip(c: UploadRuleCondition): string {
  if (erpOnly(c)) return '日汇总记录是多张单据汇总后的结果，汇总后没有单据信息（单笔吨位、单笔数量），平台无法兜底。该条件必须由 ERP 在汇总之前执行。'
  return 'ERP 拉取规则后在本地先过滤（源头过滤）；平台入口在落库前按同一规则再过滤一次（兜底）。不符合规则的数据不落盘。'
}

const subtitle = computed(() => [props.source?.code, props.source?.grainName, props.list.length ? `共 ${props.list.length} 个条件` : '全量上传'].filter(Boolean).join(' · '))
</script>

<template>
  <div v-loading="loading" class="card" data-block="rules">
    <div class="card-title">
      <span>{{ typeName }}数据上传条件<small>{{ subtitle }}</small></span>
      <span v-if="canOperate" class="right">
        <ElButton size="small" :disabled="!!locked || failed || busy" :title="locked" @click="emit('add')"><ElIcon><Plus /></ElIcon>添加条件</ElButton>
        <ElButton size="small" type="primary" :disabled="!dirty || busy" @click="emit('trial')">试算并保存</ElButton>
      </span>
    </div>

    <div v-if="failed" class="empty-block" data-role="rules-failed">{{ typeName }}规则没有取到。<ElButton link type="primary" @click="emit('reload')">重新加载</ElButton></div>
    <template v-else>
      <div v-if="!canOperate" class="tip-box small mb12" data-role="readonly-tip">{{ READONLY_TIP }}。</div>
      <div v-if="locked" class="tip-box orange small mb12" data-role="locked-tip">{{ locked }}</div>
      <div v-if="dirty" class="tip-box orange small mb12" data-role="dirty-tip">
        <div class="row between"><span><b>有未保存的修改</b>：{{ dirtyText }}。修改尚未生效，保存前必须经过试算预览。</span><ElButton v-if="canOperate" size="small" link type="primary" :disabled="busy" @click="emit('discard')">放弃修改</ElButton></div>
      </div>

      <template v-if="list.length">
        <div v-for="(c, i) in list" :key="conditionKey(c)" class="natural-rule" :class="{ added: isAdded(c) }" data-role="condition">
          <div class="body">
            <span class="pre" :class="{ ex: c.mode === 'EXCLUDE' }">{{ prefixOf(list, i) }}</span>
            <span class="chip" :class="{ ex: c.mode === 'EXCLUDE' }">{{ conditionView(c, dims).dim }}</span>
            <span>{{ conditionView(c, dims).op }}</span>
            <span v-for="v in conditionView(c, dims).vals" :key="v" class="chip" :class="{ ex: c.mode === 'EXCLUDE' }">{{ v }}</span>
            <span v-if="conditionView(c, dims).note" class="muted small">（{{ conditionView(c, dims).note }}）</span>
            <ElTag v-if="isAdded(c)" size="small" effect="plain" disable-transitions>新增，未保存</ElTag>
          </div>
          <div class="side">
            <ElTooltip placement="top" :content="execTip(c)">
              <span class="exec-tag" :class="erpOnly(c) ? 'erp' : 'both'"><ElIcon><component :is="erpOnly(c) ? Monitor : CircleCheck" /></ElIcon>{{ erpOnly(c) ? '仅 ERP 端执行' : 'ERP 端与平台双重执行' }}</span>
            </ElTooltip>
            <ElTooltip v-if="canOperate" :content="locked || '删除该条件'" placement="top"><ElButton link type="info" :disabled="!!locked || busy" data-role="remove" @click="emit('remove', c)"><ElIcon><Delete /></ElIcon></ElButton></ElTooltip>
          </div>
        </div>
      </template>
      <div v-else-if="!loading" class="empty-block" style="border:1px dashed var(--stp-border);border-radius:6px" data-role="rules-empty">
        <div class="big"><ElIcon><Filter /></ElIcon></div>
        未设置任何条件：{{ typeName }}数据全量上传。<a v-if="canOperate && !locked" href="javascript:;" @click="emit('add')">添加条件</a>
      </div>

      <div v-if="daily && sales" class="tip-box orange small mt12" data-role="exec-tip">
        <b>日汇总模式下的执行位置：</b>{{ erpOnlyNames }}标为<b>仅 ERP 端执行</b>。原因：日汇总记录是多张单据按维度汇总后的结果，汇总后没有单据号、单笔吨位和单笔数量，平台无法在入口二次过滤（无法兜底），必须由 ERP 在汇总之前执行。其余条件平台按汇总记录中的维度二次过滤；流向地、客户类型为选填维度，未上传时以 ERP 端过滤为准。
      </div>
      <div v-else class="tip-box green small mt12" data-role="exec-tip">
        <template v-if="sales"><b>行级模式下全部条件为“ERP 端与平台双重执行”：</b>ERP 拉取规则后在本地先过滤，平台入口按同一规则再过滤一次作为兜底。</template>
        <template v-else><b>库存为日末快照，两种粒度使用同一接口，全部条件为“ERP 端与平台双重执行”。</b>库存规则没有单笔吨位、流向地、客户类型等只属于销售单据的条件。</template>
      </div>
      <div class="small muted mt12">
        价格与金额字段是否上传、对哪些数据上传，不在这里设置，请到 <PageLink page="upload-settings">上传设置 · 价格与金额上传</PageLink> 单独配置。规则变更只影响生效后上传的数据；已上传的历史数据是否清理，由企业在 <PageLink page="data-check">已上传数据自查</PageLink> 中单独操作。
      </div>
    </template>
  </div>
</template>
