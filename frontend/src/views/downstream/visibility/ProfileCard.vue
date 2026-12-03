<script setup lang="ts">
/* “企业画像自主申报”一块：所在地、经营大类（多选，标出主营）、代理品牌、两项规模档、数据覆盖声明、是否提供价格数据。
 * 照原型的结构和文字。可选项全部来自接口；“是否提供价格数据”不在这里填，显示后端返回的（现在不返回，写“—”）。 */
import { ElButton, ElCascader, ElForm, ElFormItem, ElOption, ElSelect, ElTag, type CascaderOption, type CascaderProps } from 'element-plus'
import { computed, watch } from 'vue'
import { RouterLink } from 'vue-router'
import type { ListingNonSteelBand, ListingOptions, ListingRegionOption, ListingRetiringCategory } from '@/api/sdp-downstream-api'
import { bandKey, categoryName, hasNonSteel, hasSteel, type Names, type ProfileForm } from './model'
import { NO_DATA, WAITING, dayText } from './text'

const props = defineProps<{
  options: ListingOptions | null
  names: Names
  provinces: ListingRegionOption[]
  /** 已经取到的各省下面的市 */
  cities: Record<string, ListingRegionOption[]>
  /** 点开一个省时取它下面的市 */
  loadCities: (provinceCode: string) => Promise<ListingRegionOption[]>
  dirty: boolean
  changeCount: number
  /** 不能改（只读、待审核、现在不能申请） */
  locked: boolean
  /** 有没有修改的权限（没有就不显示按钮） */
  canOperate: boolean
  /** 现在是未上架或已下架：按钮是“申请上架” */
  applying: boolean
  confirmLabel: string
  confirmDisabled: boolean
  /** 后端返回的“是否提供价格数据”；没有返回是 undefined */
  providesPrice: boolean | undefined
  retiring: ListingRetiringCategory[]
  /** 原来申报的规模档（非钢材）已经不是现行的一档 */
  staleNsBand: ListingNonSteelBand | null
}>()

const form = defineModel<ProfileForm>('form', { required: true })
const emit = defineEmits<{ reset: []; confirm: [] }>()

const steel = computed(() => hasSteel(form.value, props.names))
const nonSteel = computed(() => hasNonSteel(form.value, props.names))

/* 主营大类要在申报的经营大类里：去掉了就换成第一个（照原型） */
watch(
  () => form.value.cats,
  (cats) => {
    if (!cats.includes(form.value.main)) form.value.main = cats[0] ?? ''
  },
)

type LocNode = CascaderOption & { value: string; label: string; leaf: boolean; children?: LocNode[] }

const locOptions = computed<LocNode[]>(() =>
  props.provinces.map((p) => {
    const node: LocNode = { value: p.regionCode, label: p.name, leaf: false }
    const cities = props.cities[p.regionCode]
    if (cities?.length) node.children = cities.map((c) => ({ value: c.regionCode, label: c.name, leaf: true }))
    return node
  }),
)

const locProps: CascaderProps = {
  lazy: true,
  lazyLoad(node, resolve): void {
    if (node.level !== 1) return resolve([])
    props.loadCities(String(node.value)).then(
      (cities) => resolve(cities.map((c): LocNode => ({ value: c.regionCode, label: c.name, leaf: true }))),
      () => resolve([]),
    )
  },
}

/** 可以申报的经营大类；已经申报、现在不在可选项里的（停用或不再受理）也列出来，不然只显示编码 */
const catOptions = computed(() => {
  const list = (props.options?.categories ?? []).map((c) => ({ code: c.categoryCode, name: c.name, steel: c.steel }))
  for (const code of form.value.cats) if (!list.some((c) => c.code === code)) list.push({ code, name: categoryName(props.names, code), steel: props.names.steel[code] !== false })
  return list
})
const brandOptions = computed(() => {
  const list = (props.options?.brands ?? []).map((b) => ({ code: b.brandCode, name: b.name }))
  for (const code of form.value.brands) if (!list.some((b) => b.code === code)) list.push({ code, name: props.names.brand[code] ?? code })
  return list
})
</script>

<template>
  <div class="card vis" data-block="profile">
    <div class="card-title">
      <span>企业画像自主申报<small>修改后需重新确认才对外生效</small></span>
      <span v-if="canOperate" class="right"><ElButton size="small" :disabled="!dirty || locked" @click="emit('reset')">撤销修改</ElButton><ElButton size="small" type="primary" :disabled="confirmDisabled" @click="emit('confirm')">{{ confirmLabel }}</ElButton></span>
    </div>
    <div v-if="dirty && !locked && !applying" class="tip-box orange small mb12" data-role="profile-dirty">画像已修改 {{ changeCount }} 项，<b>尚未对厂家生效</b>。点击“确认并重新上架”后，名录中的展示才会更新。</div>
    <ElForm label-width="134px" :disabled="locked">
      <ElFormItem label="所在地">
        <ElCascader v-model="form.loc" data-role="loc" :options="locOptions" :props="locProps" style="width:280px" :clearable="false" />
        <span class="small muted" style="margin-left:10px">展示到省、市；匿名编号中的大区随之变化</span>
      </ElFormItem>
      <ElFormItem label="经营大类" required>
        <ElSelect v-model="form.cats" data-role="cats" multiple style="width:100%" placeholder="选择本企业经营的大类（可多选，至少一个）"><ElOption v-for="c in catOptions" :key="c.code" :label="c.steel ? c.name : c.name + '（非钢材）'" :value="c.code" /></ElSelect>
        <div class="row" style="margin-top:6px;gap:8px"><span class="small">其中的主营大类</span><ElSelect v-model="form.main" data-role="main" size="small" style="width:170px" placeholder="选择主营"><ElOption v-for="c in form.cats" :key="c" :label="categoryName(names, c)" :value="c" /></ElSelect><span v-if="!form.cats.length" class="small" style="color:#e5484d">至少选择一个经营大类</span></div>
        <div class="use-box small">
          <div><b>用途：</b>生产这些大类的厂家，可以在企业名录里看到并选入你。厂家只看到与它的资格大类重合的那几项，看不到你经营的其他大类。</div>
          <div><b>不是数据范围的开关：</b>你上传的数据里，属于订阅厂家资格大类的部分都会进入它的聚合，不看这里是否申报。不想提供某个大类的数据，请在 <RouterLink to="/downstream/upload-rules">上传条件规则</RouterLink> 里排除。</div>
          <div><b>生效：</b>增加的大类确认后立即在名录中生效；去掉的大类自下一个数据池调整周期（<span data-role="next-cycle" :title="WAITING.nextCycle">{{ NO_DATA }}</span>）起生效。平台会按月把申报与上传数据做内部核对，不一致时提醒你更正，不代你修改，也不向厂家展示核对结果。</div>
        </div>
        <div v-if="retiring.length" class="small" style="color:#b26a00" data-role="retiring">已经去掉、还没有到失效时间的经营大类：{{ retiring.map((r) => `${r.name}（到 ${dayText(r.effectiveTo)} 为止仍算申报）`).join('、') }}</div>
        <div class="small muted">只能选平台已受理的大类。经营的品类都不在受理范围内的企业暂不接入，可以登记意向，受理范围扩大后平台会通知。</div>
      </ElFormItem>
      <ElFormItem label="代理品牌">
        <ElSelect v-model="form.brands" data-role="brands" multiple style="width:100%" placeholder="请选择代理品牌"><ElOption v-for="b in brandOptions" :key="b.code" :label="b.name" :value="b.code" /></ElSelect>
        <div class="small muted">不在名录卡片上展示，仅用于厂家按代理品牌筛选名录。</div>
      </ElFormItem>
      <ElFormItem v-if="steel" label="规模档（钢材）">
        <ElSelect v-model="form.steelBand" data-role="steel-band" style="width:280px" placeholder="选择年销量区间"><ElOption v-for="s in options?.steelScaleBands ?? []" :key="s.band" :label="'年销量 ' + s.label" :value="s.band" /></ElSelect>
        <span class="small muted" style="margin-left:10px">钢材按年销量的吨位区间申报</span>
      </ElFormItem>
      <ElFormItem v-if="nonSteel" label="规模档（非钢材）">
        <ElSelect v-model="form.nsBand" data-role="ns-band" style="width:280px" placeholder="选择年销售额区间"><ElOption v-for="s in options?.nonSteelScaleBands ?? []" :key="bandKey(s)" :label="'年销售额 ' + s.label" :value="bandKey(s)" /></ElSelect>
        <span class="small muted" style="margin-left:10px">非钢材按年销售额区间申报，档位由平台配置<span class="ex-tag" style="margin-left:6px">档位为示例，待确认 N-83</span></span>
        <div v-if="staleNsBand" class="small" style="color:#b26a00;width:100%" data-role="stale-band">原来申报的“年销售额 {{ staleNsBand.label }}”已经不是现行的档位，请重新选择。</div>
      </ElFormItem>
      <div v-if="steel && nonSteel" class="small muted" style="margin:-10px 0 12px 134px">钢材和非钢材都经营的企业两项都申报。都是自主申报的区间，平台不展示由上传数据计算的数值。</div>
      <ElFormItem label="数据覆盖声明">
        <ElSelect v-model="form.coverage" data-role="coverage" style="width:100%"><ElOption v-for="c in options?.coverages ?? []" :key="c.coverage" :label="c.label" :value="c.coverage" /></ElSelect>
        <div class="small muted">让厂家知道你上传的是全部还是部分数据。应与 <RouterLink to="/downstream/upload-rules">上传条件规则</RouterLink> 一致：<span data-role="cover-now" :title="WAITING.uploadRule">{{ NO_DATA }}</span></div>
      </ElFormItem>
      <ElFormItem v-if="steel" label="是否提供价格数据" data-role="price">
        <ElTag v-if="providesPrice === true" type="success" disable-transitions>提供</ElTag><ElTag v-else-if="providesPrice === false" type="info" disable-transitions>不提供</ElTag><span v-else :title="WAITING.price">{{ NO_DATA }}</span>
        <span class="small muted" style="margin-left:10px">随“价格与金额上传”开关确定，<RouterLink to="/downstream/upload-settings">去上传设置</RouterLink>。名录只显示是否提供，不显示任何价格</span>
      </ElFormItem>
    </ElForm>
  </div>
</template>
