<script setup lang="ts">
/* 审核弹窗：左边是申报内容、系统提示、证明材料，右边是四项审核内容、逐个大类核实、通过后登记、结论。照原型。
 * - 待初审的申请由初审的人逐项给结论；待复核的申请这些都只能看（复核的接口只收结论和依据），复核的人只给结论；
 *   别的状态只能看。
 * - 结论照 PRD：初审是通过、驳回、要求补充（US-O03），复核是通过、退回初审、驳回（SM-01）。原型初审没有“要求补充”、
 *   复核没有“驳回”。资格变更的申请不能要求补充（后端 3753）。
 * - 资格变更的申请只增加大类：已登记的大类列在前面不能动，品牌、关联企业、有效期不在这里定。
 * - “查看”真的打开文件：向后端要一个有时限的下载地址，在新窗口打开。 */
import {
  ElAlert,
  ElButton,
  ElDatePicker,
  ElDescriptions,
  ElDescriptionsItem,
  ElDialog,
  ElForm,
  ElFormItem,
  ElInput,
  ElMessage,
  ElOption,
  ElRadio,
  ElRadioButton,
  ElRadioGroup,
  ElSelect,
  ElSwitch,
  ElTag,
  vLoading,
} from 'element-plus'
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import {
  firstReviewAdminQualificationApplication,
  getAdminQualificationApplication,
  getAdminQualificationMaterialLink,
  secondReviewAdminQualificationApplication,
  type QualificationApplicationDetail,
  type QualificationReviewResult,
} from '@/api/sdp-biz-api'
import { useSessionStore } from '@/session/store'
import { MAX_BASIS } from './ops'
import {
  blockReason,
  buildForm,
  categorySeen,
  conclusionsOf,
  droppedNames,
  firstReviewBody,
  isChange,
  modeOf,
  registeredNames,
  secondReviewBody,
  type CategoryRow,
  type MaterialRow,
  type ReviewForm,
} from './review'
import { APP_TYPE_TEXT, CERTIFICATION_TEXT, FIRST_RESULT_TEXT, NO_DATA, SECOND_RESULT_TEXT, WAITING, dialogTitle, recordOperator, resultBox, timeText, todayText } from './text'

const props = defineProps<{
  modelValue: boolean
  /** 看哪一份申请 */
  applicationId: string | null
  /** 弹窗还没读到详情时标题里先用的企业名称 */
  enterpriseName?: string
  canOperate: boolean
}>()
const emit = defineEmits<{ 'update:modelValue': [open: boolean]; changed: [] }>()

const session = useSessionStore()
const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const detail = ref<QualificationApplicationDetail | null>(null)
const form = ref<ReviewForm | null>(null)
const loading = ref(false)
const failed = ref(false)
const saving = ref(false)
let seq = 0

async function load(): Promise<void> {
  const id = props.applicationId
  if (!id) return
  const mine = ++seq
  loading.value = true
  failed.value = false
  detail.value = null
  form.value = null
  try {
    const d = await getAdminQualificationApplication({ applicationId: id })
    if (mine !== seq) return
    detail.value = d
    form.value = buildForm(d, todayText())
  } catch {
    if (mine !== seq) return
    failed.value = true
  } finally {
    if (mine === seq) loading.value = false
  }
}

watch(
  () => [props.modelValue, props.applicationId] as const,
  ([now]) => {
    if (now) void load()
    else seq++
  },
  { immediate: true },
)

const app = computed(() => detail.value?.application ?? null)
const mode = computed(() => (detail.value ? modeOf(detail.value, props.canOperate) : 'view'))
/** 初审要逐项给的那些内容，只有初审的时候能改 */
const ro = computed(() => mode.value !== 'first')
const change = computed(() => !!detail.value && isChange(detail.value))
const conclusions = computed(() => (detail.value ? conclusionsOf(detail.value) : { first: null, second: null }))

const title = computed(() => (app.value ? dialogTitle(app.value, props.canOperate) : `查看 · ${props.enterpriseName ?? ''}`))

/** 自产的货物：申报的每个大类下面的品名 */
const madeText = computed(() => {
  const a = app.value
  if (!a) return NO_DATA
  const parts = a.categories.filter((c) => c.declaredProducts.length).map((c) => `${c.name}：${c.declaredProducts.map((p) => p.name).join('、')}`)
  return parts.join('；') || NO_DATA
})

const brandsText = computed(() => {
  const f = form.value
  return f && f.brands.length ? f.brands.map((b) => `${b.name}（${b.categoryText}）`).join('、') : NO_DATA
})

const regNames = computed(() => (form.value ? registeredNames(form.value) : []))
const cutNames = computed(() => (form.value ? droppedNames(form.value) : []))

const block = computed(() => (form.value ? blockReason(form.value, mode.value, change.value, todayText()) : ''))

/* 复核的人和初审的人不能是同一个。页面只知道名字，同名不一定是同一个人，所以只提醒、不拦，由后端按账号判断（3763） */
const selfReview = computed(() => mode.value === 'second' && !!app.value?.firstReviewerName && app.value.firstReviewerName === session.userName)

const RESULTS = computed<{ value: QualificationReviewResult; label: string }[]>(() => {
  if (mode.value === 'second') {
    return [
      { value: 'PASS', label: change.value ? '复核通过' : '复核通过，资格生效' },
      { value: 'RETURN', label: '退回初审' },
      { value: 'REJECT', label: '驳回' },
    ]
  }
  return [
    { value: 'PASS', label: '初审通过，转另一人复核' },
    { value: 'REJECT', label: '驳回' },
    ...(change.value ? [] : [{ value: 'SUPPLEMENT' as const, label: '要求补充' }]),
  ]
})

const opening = ref('')

/** 打开一份证明材料：要一个有时限的下载地址，在新窗口打开，标成已查看 */
async function viewMaterial(m: MaterialRow): Promise<void> {
  const id = props.applicationId
  if (!id || opening.value) return
  opening.value = m.materialId
  try {
    const link = await getAdminQualificationMaterialLink({ applicationId: id, materialId: m.materialId })
    window.open(link.url, '_blank', 'noopener')
    m.seen = true
  } catch {
    /* 失败的提示由请求层统一给出；没打开的不算看过 */
  } finally {
    opening.value = ''
  }
}

/** 打开一个大类的自产证明（这个大类的每一份材料） */
async function viewCategory(cat: CategoryRow): Promise<void> {
  const f = form.value
  if (!f) return
  for (const id of cat.materialIds) {
    const m = f.mats.find((x) => x.materialId === id)
    if (m) await viewMaterial(m)
  }
}

/** 选了“不登记”的大类不再记品名 */
function onDecision(cat: CategoryRow): void {
  if (cat.decision === 'NOT_REGISTER') cat.productIds = []
}

const DONE_TEXT: Record<'first' | 'second', Partial<Record<QualificationReviewResult, string>>> = {
  first: { PASS: '初审结论已提交，等待另一人复核', REJECT: '已驳回，原因已通知企业', SUPPLEMENT: '已要求补充，要补充的内容已通知企业' },
  second: { PASS: '复核通过：资格已生效，品牌已关联到该购买主体，并通知企业', RETURN: '已退回初审', REJECT: '已驳回，原因已通知企业' },
}

async function submit(): Promise<void> {
  const f = form.value
  const id = props.applicationId
  const m = mode.value
  if (!f || !id || m === 'view' || block.value || saving.value) return
  saving.value = true
  try {
    if (m === 'first') await firstReviewAdminQualificationApplication({ applicationId: id }, firstReviewBody(f, change.value))
    else await secondReviewAdminQualificationApplication({ applicationId: id }, secondReviewBody(f))
    ElMessage.success(m === 'second' && f.result === 'PASS' && change.value ? '复核通过：结论已回到可见范围变更单，新增的大类在变更单的生效日登记' : (DONE_TEXT[m][f.result] ?? '结论已提交'))
    emit('changed')
    open.value = false
  } catch {
    /* 失败的提示由请求层统一给出，弹窗留着 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" :title="title" width="1080px" top="5vh" append-to-body>
    <div v-if="!detail || !form || !app" v-loading="loading" class="rv-loading" data-role="rv-loading">
      <template v-if="failed">这份申请没有取到，请稍后重试。<ElButton link type="primary" @click="load">重新加载</ElButton></template>
    </div>
    <div v-else class="rv">
      <div>
        <div class="sec-title">申报内容<small>{{ app.applicationNo }} · {{ APP_TYPE_TEXT[app.type] }} · {{ timeText(app.submittedAt) }} 提交</small></div>
        <ElDescriptions :column="1" border size="small">
          <ElDescriptionsItem label="申请企业">{{ app.enterpriseName }}</ElDescriptionsItem>
          <ElDescriptionsItem label="申报的资格品类">
            <span v-for="c in app.categories" :key="c.categoryCode" class="unit-pill" :class="{ ns: !c.steel }" style="margin-right:4px">{{ c.name }}</span>
            <span v-if="change" class="small muted">在已登记的资格大类之外，申请增加</span>
          </ElDescriptionsItem>
          <ElDescriptionsItem label="自产的货物">{{ madeText }}</ElDescriptionsItem>
          <ElDescriptionsItem label="申报的品牌">{{ change ? '资格变更不申报品牌' : brandsText }}</ElDescriptionsItem>
          <ElDescriptionsItem label="申报的关联企业">{{ app.affiliates.length ? app.affiliates.join('、') : '未申报' }}</ElDescriptionsItem>
          <ElDescriptionsItem label="营业执照经营范围"><span :title="WAITING.licenseScope">{{ NO_DATA }}</span><span class="small muted" style="margin-left:6px">{{ WAITING.licenseScope }}</span></ElDescriptionsItem>
          <ElDescriptionsItem label="企业认证">{{ detail.certificationStatus ? CERTIFICATION_TEXT[detail.certificationStatus] : NO_DATA }}</ElDescriptionsItem>
        </ElDescriptions>
        <div v-if="detail.hints.length" class="tip-box orange small mt8" data-role="hints"><b>系统提示：</b><div v-for="h in detail.hints" :key="h">· {{ h }}</div></div>

        <div class="sec-title">证明材料<small>逐项打开核对后给出结论</small></div>
        <div v-for="m in form.mats" :key="m.materialId" class="mat-li" data-role="mat">
          <div><b style="font-weight:500">{{ m.title }}</b><div class="d">{{ m.desc }}</div></div>
          <ElButton size="small" link type="primary" :loading="opening === m.materialId" @click="viewMaterial(m)">{{ m.seen ? '已查看' : '查看' }}</ElButton>
          <ElRadioGroup v-model="m.verdict" size="small" :disabled="ro || !m.seen"><ElRadioButton value="MATCHED" label="相符" /><ElRadioButton value="UNMATCHED" label="不符" /></ElRadioGroup>
        </div>
        <div v-if="!form.mats.length" class="small muted">这份申请没有证明材料</div>
      </div>

      <div>
        <div class="sec-title">审核内容<small>四项都要给出结论</small></div>
        <div v-for="c in form.checks" :key="c.check" class="chk-li" data-role="check">
          <div><b style="font-weight:500">{{ c.title }}</b><div class="d">{{ c.desc }}</div></div>
          <ElRadioGroup v-model="c.value" size="small" :disabled="ro"><ElRadioButton value="y" :label="c.yes" /><ElRadioButton value="n" :label="c.no" /></ElRadioGroup>
        </div>

        <div class="sec-title">逐个大类核实<small>每个申报的大类分别核对自产证明，记录自产的品名</small></div>
        <table class="plain-table cat-rv">
          <thead><tr><th style="width:92px">申报的大类</th><th>自产证明</th><th style="width:176px">自产的品名</th><th style="width:136px" class="c">是否登记</th></tr></thead>
          <tbody>
            <tr v-for="x in form.cats" :key="(x.keep ? 'k-' : 'd-') + x.categoryCode" :class="{ off: x.decision === 'NOT_REGISTER' }" data-role="cat">
              <td>
                <span class="unit-pill" :class="{ ns: !x.steel }">{{ x.name }}</span>
                <div v-if="x.keep" class="small muted" style="margin-top:3px">已登记，本次不变</div>
                <div v-else-if="change" class="small" style="margin-top:3px;color:#b26a00">本次新增</div>
              </td>
              <td class="small">{{ x.proof }}<template v-if="!x.keep && !ro && x.materialIds.length"><br><a href="javascript:;" @click="viewCategory(x)">{{ categorySeen(form, x) ? '已查看' : '查看' }}</a></template></td>
              <td>
                <ElSelect v-model="x.productIds" multiple size="small" :disabled="ro || x.keep || x.decision === 'NOT_REGISTER'" placeholder="选择品名" style="width:100%">
                  <ElOption v-for="p in x.options" :key="p.productId" :label="p.name" :value="p.productId" />
                </ElSelect>
              </td>
              <td class="c">
                <ElTag v-if="x.keep" size="small" type="success" effect="plain">已登记</ElTag>
                <ElRadioGroup v-else v-model="x.decision" size="small" :disabled="ro || !categorySeen(form, x)" @change="onDecision(x)"><ElRadioButton value="REGISTER" label="登记" /><ElRadioButton value="NOT_REGISTER" label="不登记" /></ElRadioGroup>
              </td>
            </tr>
          </tbody>
        </table>
        <div class="small muted mt8" style="line-height:1.7">只登记材料能证明的大类；证明不了的大类选“不登记”，企业可以补材料后再申请增加。资格品类须在平台的受理范围内。</div>
        <div class="tip-box small mt8" :class="regNames.length ? 'blue' : 'orange'" data-role="scope-tip">
          <template v-if="regNames.length">
            <b>{{ change ? '变更生效后的可见范围：' : '通过后的可见范围：' }}</b>{{ regNames.join('、') }}。这家厂家只能查看这 {{ regNames.length }} 个大类的聚合数据，名录只列经营这些大类的企业；其他大类不出现在它的筛选项和结果里。
            <template v-if="cutNames.length"><br><b>不登记：</b>{{ cutNames.join('、') }}，它看不到这{{ cutNames.length > 1 ? '些' : '个' }}大类的数据。</template>
          </template>
          <template v-else>还没有选定要登记的大类。</template>
        </div>

        <div class="sec-title">通过后登记<small>品牌关联、关联企业、有效期</small></div>
        <div v-if="change" class="tip-box small" data-role="change-tip">资格变更只增加资格大类，品牌、关联企业和有效期不在这里改。复核通过后结论回到可见范围变更单，新增的大类在变更单的生效日登记，在那以前可见范围不变。</div>
        <ElForm v-else label-width="92px" size="small" @submit.prevent>
          <ElFormItem label="关联品牌">
            <table class="plain-table" style="font-size:12px">
              <thead><tr><th>品牌</th><th>适用大类</th><th>品牌主数据</th><th class="c">关联到本主体</th></tr></thead>
              <tbody>
                <tr v-for="b in form.brands" :key="b.brandId" data-role="brand">
                  <td>{{ b.name }}</td>
                  <td>{{ b.categoryText }}</td>
                  <td><span v-if="b.clash" style="color:#d03050">{{ b.dictionary }}</span><span v-else>{{ b.dictionary }}</span></td>
                  <td class="c"><ElSwitch v-model="b.link" size="small" :disabled="ro || b.clash" /></td>
                </tr>
              </tbody>
            </table>
            <div class="small muted" style="line-height:1.6">品牌在大类内识别。已关联到其他购买主体的品牌不能重复关联：关联错误会让一家厂家把别家的品牌看成本厂，属于披露事故，须先到<RouterLink to="/admin/master-category">主数据“生产厂家与品牌”</RouterLink>核实归属。</div>
          </ElFormItem>
          <ElFormItem label="关联企业">
            <ElSelect v-model="form.affiliates" multiple filterable allow-create default-first-option :disabled="ro" style="width:100%" placeholder="同一集团内的其他企业，归并为一个购买主体">
              <ElOption v-for="g in form.affiliateOptions" :key="g" :label="g" :value="g" />
            </ElSelect>
          </ElFormItem>
          <ElFormItem label="有效期至">
            <ElDatePicker v-model="form.validTo" type="date" value-format="YYYY-MM-DD" :disabled="ro" :clearable="false" style="width:160px" />
            <span class="small muted" style="margin-left:8px">起步 1 年<span class="ex-tag" style="margin-left:4px">示例</span></span>
          </ElFormItem>
        </ElForm>

        <div class="sec-title">{{ mode === 'second' || conclusions.second ? '初审结论' : '结论' }}</div>
        <div v-if="conclusions.first" class="tip-box small" :class="resultBox(conclusions.first.result)" data-role="first-conclusion">
          <b>{{ conclusions.first.result ? FIRST_RESULT_TEXT[conclusions.first.result] : '初审' }}</b>　{{ recordOperator(conclusions.first) }} · {{ timeText(conclusions.first.createdAt) }}<br>{{ conclusions.first.basis }}
        </div>
        <template v-if="conclusions.second">
          <div class="sec-title">复核结论</div>
          <div class="tip-box small" :class="resultBox(conclusions.second.result)" data-role="second-conclusion">
            <b>{{ conclusions.second.result ? SECOND_RESULT_TEXT[conclusions.second.result] : '复核' }}</b>　{{ recordOperator(conclusions.second) }} · {{ timeText(conclusions.second.createdAt) }}<br>{{ conclusions.second.basis }}
          </div>
        </template>
        <template v-if="mode !== 'view'">
          <div v-if="mode === 'second'" class="sec-title">复核结论</div>
          <div v-else-if="conclusions.second" class="sec-title">结论</div>
          <ElRadioGroup v-model="form.result" data-role="result"><ElRadio v-for="r in RESULTS" :key="r.value" :value="r.value">{{ r.label }}</ElRadio></ElRadioGroup>
          <ElInput v-model="form.basis" type="textarea" :rows="2" :maxlength="MAX_BASIS" style="margin-top:6px" :placeholder="form.result === 'PASS' ? '结论的依据（必填）' : '驳回或退回的原因，以及需要补充的材料（必填）'" />
        </template>
        <ElAlert v-if="selfReview" type="warning" show-icon :closable="false" style="margin-top:8px" :title="'初审人是 ' + app.firstReviewerName + '，复核须由另一人完成。'" />
      </div>
    </div>
    <template #footer>
      <span v-if="mode !== 'view' && block" class="small" style="color:#b26a00;margin-right:12px" data-role="block">{{ block }}</span>
      <ElButton @click="open = false">{{ mode === 'view' ? '关闭' : '取消' }}</ElButton>
      <ElButton v-if="mode !== 'view'" type="primary" :disabled="!!block" :loading="saving" @click="submit">{{ mode === 'second' ? '提交复核结论' : '提交初审结论' }}</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped src="./qualification-review.css"></style>
