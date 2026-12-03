<script setup lang="ts">
/* “非钢材规模档”页签：当前档位、在途的调整、说明、档位调整记录，照原型。
 * 档位是参数中心里的规则型变更 NS_SCALE_BAND（只有一个对象），调整须另一人复核。
 * 和原型不一样的地方：
 * - 每一档的“申报企业 N 家（p%）”契约里没有接口，写“—”；
 * - 从来没有调整过时（后端用默认值，版本号 0）没有版本号和生效日期，写“初始值，还没有调整过”；
 * - 调整记录的“提交 / 复核”要从变更记录里按变更标识对出来，对不上的写“—”；
 * - 原型的“模拟赵启明复核通过”是演示用的，这里是真的复核（见 PendingChange.vue）。 */
import { ElButton, vLoading } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { getParamObject, listParamChangeTypes, listParamChanges, listParamVersions, type ParamChange, type ParamObject, type ParamVersion } from '@/api/sdp-biz-api'
import { openEditBand } from './ops'
import PendingChange from './PendingChange.vue'
import { BAND_KEY, BAND_TYPE, NO_DATA, WAITING, bandTexts, bandsLine, dateText, parseCuts } from './text'

const props = defineProps<{ canOperate: boolean }>()

const BAND = { paramType: BAND_TYPE, objectKey: BAND_KEY }

const object = ref<ParamObject | null>(null)
const versions = ref<ParamVersion[]>([])
const changes = ref<Map<string, ParamChange>>(new Map())
const canSubmit = ref(false)
const loading = ref(false)
const failed = ref(false)
let seq = 0

async function load(): Promise<void> {
  const mine = ++seq
  loading.value = true
  failed.value = false
  try {
    /* 现行的档位取不到算失败；调整记录、提交人、能不能提交取不到只是少显示一些，静默地取 */
    const [o, v, c, t] = await Promise.all([
      getParamObject(BAND),
      listParamVersions(BAND, { silent: true }).catch(() => [] as ParamVersion[]),
      listParamChanges({ ...BAND, pageSize: 100 }, { silent: true }).catch(() => ({ items: [] as ParamChange[] })),
      listParamChangeTypes({ silent: true }).catch(() => []),
    ])
    if (mine !== seq) return
    object.value = o
    versions.value = [...v].sort((a, b) => b.versionNo - a.versionNo)
    changes.value = new Map(c.items.map((x) => [x.changeId, x]))
    canSubmit.value = !!t.find((x) => x.paramType === BAND_TYPE)?.canSubmit
  } catch {
    if (mine !== seq) return
    object.value = null
    failed.value = true
  } finally {
    if (mine === seq) loading.value = false
  }
}

const cuts = computed(() => parseCuts(object.value?.value))
const bands = computed(() => (cuts.value ? bandTexts(cuts.value) : []))

/** 现行的那一版：有版本记录的写变更编号（原型的 NSB-2026.11 就是这个位置），没有的是初始值 */
const versionText = computed(() => {
  const o = object.value
  if (!o) return ''
  if (!o.versionNo) return '初始值，还没有调整过'
  const current = versions.value.find((v) => v.versionNo === o.versionNo)
  return `版本 ${current?.changeNo ?? `第 ${o.versionNo} 版`} · ${dateText(o.effectiveFrom)} 生效`
})

/** “调整档位”现在为什么不能点；能点时是空串 */
const editBlocked = computed(() => {
  if (!props.canOperate || !canSubmit.value) return WAITING.readonly
  if (!cuts.value) return '现行的分界值读不出来，不能在这里调整'
  if (object.value?.inFlight?.status === 'CANCEL_REVIEW') return '已有一条在途的调整，它的撤销申请在等另一人复核，撤销复核通过以后才能再提交'
  if (object.value?.inFlight) return '已有一条在途的调整，处理完才能再提交'
  return ''
})

function people(v: ParamVersion): string {
  const c = changes.value.get(v.changeId)
  return c ? `${c.submitterName} / ${c.reviewerName ?? NO_DATA}` : NO_DATA
}

function edit(): void {
  if (cuts.value) openEditBand(cuts.value, () => void load())
}

onMounted(() => void load())

defineExpose({ reload: load })
</script>

<template>
  <div v-loading="loading" data-role="band">
    <div v-if="failed" class="empty-block">非钢材规模档没有取到，请稍后重试。<ElButton link type="primary" @click="load">重新加载</ElButton></div>
    <template v-else-if="object">
      <div class="row between mb12">
        <span><b>当前档位</b><span class="ex-tag">档位为示例，待确认 N-83</span><span class="small muted" style="margin-left:10px">{{ versionText }}</span></span>
        <ElButton size="small" type="primary" plain :disabled="!!editBlocked" :title="editBlocked" @click="edit">调整档位</ElButton>
      </div>
      <div class="band-row">
        <div v-for="(b, i) in bands" :key="b" class="box"><span>第 {{ i + 1 }} 档</span><b>{{ b }}</b><em :title="WAITING.bandCount">申报企业 {{ NO_DATA }} 家</em></div>
      </div>
      <div v-if="!cuts" class="small muted">现行的分界值读不出来：{{ object.valueLabel ?? object.value ?? NO_DATA }}</div>
      <div v-if="object.inFlight" class="tip-box orange small mt12"><PendingChange :flight="object.inFlight" :param-type="BAND_TYPE" :can-operate="canOperate" @changed="load" /></div>
      <div class="tip-box blue small mt12" style="line-height:1.8">
        <b>为什么按年销售额：</b>非钢材品名多、单位不一（个、套、片、米），不能像钢材那样用一个吨位区间表示规模，所以由企业按年销售额区间自己申报（DN-130，推断）。<br>
        <b>局限：</b>平台不采集非钢材的价格，无法用上传数据核对企业申报的销售额档位。这个档位只用于名录筛选和匿名画像，不参与聚合。<br>
        <b>调整的影响：</b>档位调整后，已申报的企业按新分界重新归档；分界落在原档位中间、无法自动归档的，提示企业重新选择。上游名录的非钢材规模筛选项随之变化。
      </div>
      <div class="sub-h">档位调整记录</div>
      <table class="plain-table" style="max-width:860px" data-role="band-history">
        <thead><tr><th style="width:110px">版本</th><th>档位</th><th style="width:110px">生效日</th><th style="width:150px">提交 / 复核</th></tr></thead>
        <tbody>
          <tr v-for="h in versions" :key="h.changeId"><td class="num">{{ h.changeNo }}</td><td>{{ bandsLine(h.value, h.valueLabel) }}</td><td class="num">{{ dateText(h.effectiveFrom) }}</td><td>{{ people(h) }}</td></tr>
          <tr v-if="!versions.length"><td colspan="4" class="small muted">还没有调整过，用的是初始值</td></tr>
        </tbody>
      </table>
    </template>
  </div>
</template>

<style scoped src="./ns-downstream.css"></style>
