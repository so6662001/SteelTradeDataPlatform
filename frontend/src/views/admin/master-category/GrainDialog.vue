<script setup lang="ts">
/* 配置披露粒度（一个大类）：最细地区、最细时间、最细规格层级和变更原因，接“分品类披露粒度”（T-M4-03）。
 * - 接口一次要给五项：品名以下层级可组合的最细地区、整周期原型的弹窗里没有，原样带回去，在“防反推参数”页调整。
 * - 规格层级接口只有品名、材质、规格段三档，原型的“单规格”一直不可选。
 * - 有一项变细算放宽：后端要求指定生效时间、至少提前公告若干天；原型的弹窗没有生效时间，这里按“今天 + 最少公告天数 + 3 天”0 时提交并写明。
 *   只变粗的算收紧，复核通过后即生效。
 * - 提交以后由另一人在参数中心复核（要“防反推参数”的操作权限），不在本页的“草稿与待复核的变更”里。
 * - 没有查看权限（主数据管理员，OQ-202）写“没有权限查看”，不绕。规则以后端为准，后端拒绝的照它的提示。 */
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElMessage, ElRadioButton, ElRadioGroup } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { submitDisclosureGranularityChange } from '@/api/sdp-biz-api'
import { GRAIN_FORBIDDEN, cannotSubmit, grainChanged, grainForm, grainLoosens, loosenDates, specOfDepth, startOfDay, type GrainForm } from './grain'
import { useMasterCategory } from './store'
import { LEVELS } from './text'

const store = useMasterCategory()

const form = reactive<GrainForm>({ geo: '', time: '', spec: 0, reason: '' })
const busy = ref(false)

const list = computed(() => store.disclosure.value)
const item = computed(() => (store.grain.category ? store.disclosureOf(store.grain.category.categoryCode) : null))

function fill(): void {
  Object.assign(form, item.value ? grainForm(item.value.value) : { geo: '', time: '', spec: 0, reason: '' })
}

watch(
  () => store.grain.open,
  (open) => {
    if (open) fill()
  },
)
/* 打开的时候还在取数，取到了再填 */
watch(item, (now, was) => {
  if (store.grain.open && now && !was) fill()
})

const changed = computed(() => item.value !== null && grainChanged(form, item.value.value))
const loosens = computed(() => item.value !== null && list.value !== null && changed.value && grainLoosens(form, item.value.value, list.value))
const dates = computed(() => loosenDates(list.value?.loosenAnnounceMinDays ?? 0))
const locked = computed(() => (item.value ? cannotSubmit(item.value) : ''))

const block = computed(() => {
  if (!item.value) return ' '
  if (locked.value) return locked.value
  if (!changed.value) return '还没有修改'
  if (!form.reason.trim()) return '请填写变更原因'
  return ''
})

async function submit(): Promise<void> {
  const now = item.value
  const spec = specOfDepth(form.spec)
  if (!now || !spec || block.value || busy.value) return
  busy.value = true
  try {
    const value = { ...now.value, finestRegion: form.geo as typeof now.value.finestRegion, finestTime: form.time as typeof now.value.finestTime, specLevel: spec }
    const change = await submitDisclosureGranularityChange(
      { categoryCode: now.categoryCode },
      loosens.value
        ? { value, reason: form.reason.trim(), effectiveMode: 'AT_TIME', effectiveAt: startOfDay(dates.value.effective) }
        : { value, reason: form.reason.trim(), effectiveMode: 'ON_APPROVAL' },
    )
    ElMessage.success(`披露粒度变更已提交复核（${change.changeNo}），须由另一人复核后生效`)
    store.grain.open = false
    void store.loadDisclosure()
  } catch {
    /* 请求层已经提示过 */
  } finally {
    busy.value = false
  }
}

defineExpose({ form })
</script>

<template>
  <ElDialog v-model="store.grain.open" :title="'配置披露粒度 · ' + (store.grain.category ? store.grain.category.name : '')" width="580px" data-dialog="grain">
    <template v-if="store.grain.category">
      <div v-if="store.disclosureState.value === 'forbidden'" class="tip-box small" data-role="grain-forbidden">没有权限查看：{{ GRAIN_FORBIDDEN }}。</div>
      <div v-else-if="store.disclosureState.value === 'failed'" class="tip-box orange small" data-role="grain-failed">披露粒度没有取到　<ElButton link type="primary" @click="store.loadDisclosure()">重试</ElButton></div>
      <div v-else-if="store.disclosureState.value === 'loading'" class="small muted">正在取披露粒度…</div>
      <div v-else-if="!item || !list" class="tip-box orange small" data-role="grain-missing">披露粒度的接口里没有这个大类。</div>
      <template v-else>
        <ElForm label-width="110px">
          <ElFormItem label="最细地区">
            <ElRadioGroup v-model="form.geo" data-role="grain-geo"><ElRadioButton v-for="o in list.options.finestRegion" :key="o.value" :value="o.value" :label="o.label" /></ElRadioGroup>
          </ElFormItem>
          <ElFormItem label="最细时间">
            <ElRadioGroup v-model="form.time" data-role="grain-time"><ElRadioButton v-for="o in list.options.finestTime" :key="o.value" :value="o.value" :label="o.label" /></ElRadioGroup>
          </ElFormItem>
          <ElFormItem label="最细规格层级">
            <ElRadioGroup v-model="form.spec" data-role="grain-spec">
              <ElRadioButton v-for="(l, i) in LEVELS.slice(1)" :key="l.k" :value="i + 2" :label="l.t" :disabled="specOfDepth(i + 2) === null || item.depth === undefined || i + 2 > item.depth" />
            </ElRadioGroup>
            <div class="small muted" style="line-height:1.6;margin-top:4px">受标准化深度约束：{{ store.grain.category.name }}当前为 {{ item.depth === undefined ? '—' : 'L' + item.depth }}，高于该深度的层级不可选。单规格仅在满足披露门槛时展示。</div>
          </ElFormItem>
          <ElFormItem label="变更原因"><ElInput v-model="form.reason" type="textarea" :rows="2" placeholder="如：该品类在地级市的屏蔽率过高，调整为按省披露" /></ElFormItem>
        </ElForm>
        <div class="tip-box blue small">样本稀疏的品类默认更粗（如地区到省、时间到旬），以降低屏蔽率。披露粒度属于关键配置：<b>提交后须由另一人复核方可生效</b>，变更留痕，并在生效前向上游公告。价格指标的粒度不得比量指标更细。</div>
        <div class="small muted mt8" data-role="grain-rest">品名以下层级可组合的最细地区、整周期不在这里改（在“防反推参数”页），提交时原样带上；现在的配置：{{ item.valueLabel }}。</div>
        <div v-if="changed" class="small mt8" data-role="grain-effect">
          <template v-if="loosens">有一项变细，属于放宽，至少提前 {{ list.loosenAnnounceMinDays }} 天公告：这次按 {{ dates.effective }} 0 时生效提交，复核要在 {{ dates.reviewBy }} 0 时以前完成。</template>
          <template v-else>只变粗，属于收紧：复核通过后即生效。</template>
        </div>
      </template>
    </template>
    <template #footer>
      <span v-if="block.trim()" class="small" style="color:#b26a00;margin-right:12px" data-role="block">{{ block }}</span>
      <ElButton @click="store.grain.open = false">取消</ElButton>
      <ElButton type="primary" :disabled="!!block || busy" :loading="busy" @click="submit">提交复核</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./master-category.css"></style>
