<script setup lang="ts">
/* 创建应用。一个环境里一个来源系统只能有一个应用（后端 3846），所以“来源系统”能选的是：
 * 另一个环境里已经登记、这个环境里还没有应用的来源系统，再加“登记新的来源系统”（填编码和名称）。
 * 原型的下拉里写死了三个示例来源系统，这里换成了真的。
 * 创建成功后把后端那一次返回原样交给页面去开“请保存密钥”的窗口，这个组件不留着它。 */
import { ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElMessage, ElOption, ElRadio, ElRadioGroup, ElSelect, ElTag } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { createDownstreamAccessApp, type AccessAppIssued, type AccessEnv } from '@/api/sdp-downstream-api'
import { APP_NAME_MAX, ENV_NAME, SOURCE_CODE, SOURCE_NAME_MAX } from './text'

export interface SourceOption {
  sourceSystem: string
  sourceSystemName: string
  /** 上传粒度的中文名；没有取到是“—” */
  grain: string
}

const NEW = '__new__'

const props = defineProps<{
  modelValue: boolean
  env: AccessEnv
  /** 另一个环境里已经登记、这个环境里还没有应用的来源系统 */
  sources: SourceOption[]
}>()

const emit = defineEmits<{ 'update:modelValue': [open: boolean]; created: [issued: AccessAppIssued] }>()

const open = computed({ get: () => props.modelValue, set: (v: boolean) => emit('update:modelValue', v) })

const form = reactive({ name: '', source: NEW, code: '', sourceName: '', years: 1 })
const saving = ref(false)

watch(
  () => props.modelValue,
  (now) => {
    if (!now) return
    form.name = ''
    form.source = props.sources[0]?.sourceSystem ?? NEW
    form.code = ''
    form.sourceName = ''
    form.years = 1
    saving.value = false
  },
)

const isNew = computed(() => form.source === NEW)
const ready = computed(() => !!form.name.trim() && (!isNew.value || (!!form.code.trim() && !!form.sourceName.trim())))

async function submit(): Promise<void> {
  const picked = props.sources.find((s) => s.sourceSystem === form.source)
  const sourceSystem = picked ? picked.sourceSystem : form.code.trim()
  const sourceSystemName = picked ? picked.sourceSystemName : form.sourceName.trim()
  if (!picked && !SOURCE_CODE.test(sourceSystem)) {
    ElMessage({ message: '来源系统编码须以大写字母开头，由大写字母、数字、短横线组成，最长 32 位，例如 SRC-SH', type: 'info' })
    return
  }
  saving.value = true
  try {
    const issued = await createDownstreamAccessApp({ env: props.env, name: form.name.trim(), sourceSystem, sourceSystemName, validityYears: form.years })
    open.value = false
    emit('created', issued)
  } catch {
    /* 出错的提示由请求层统一给（比如 3843 准入通过以后才能创建应用、3846 这个来源系统已经有应用），弹窗留着 */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <ElDialog v-model="open" title="创建应用" width="540px">
    <ElForm label-width="96px">
      <ElFormItem label="所属环境"><ElTag :type="env === 'PROD' ? 'primary' : 'warning'">{{ ENV_NAME[env] }}</ElTag></ElFormItem>
      <ElFormItem label="应用名称"><ElInput v-model="form.name" placeholder="例如：上海分公司 ERP 上传" :maxlength="APP_NAME_MAX" show-word-limit /></ElFormItem>
      <ElFormItem label="来源系统">
        <ElSelect v-model="form.source" style="width:100%">
          <ElOption v-for="s in sources" :key="s.sourceSystem" :label="`${s.sourceSystem} ${s.sourceSystemName}（${s.grain}）`" :value="s.sourceSystem" />
          <ElOption label="登记新的来源系统" :value="NEW" />
        </ElSelect>
        <div v-if="isNew" class="new-source" data-role="new-source">
          <ElInput v-model="form.code" placeholder="编码，例如 SRC-SH" maxlength="32" class="mono-input" style="width:170px" />
          <ElInput v-model="form.sourceName" placeholder="名称，例如：上海分公司 ERP" :maxlength="SOURCE_NAME_MAX" />
        </div>
        <div class="small muted">新来源系统的上传粒度在“上传设置”中选择，默认行级模式。</div>
      </ElFormItem>
      <ElFormItem label="密钥有效期"><ElRadioGroup v-model="form.years"><ElRadio :value="1">1 年</ElRadio><ElRadio :value="2">2 年</ElRadio></ElRadioGroup></ElFormItem>
    </ElForm>
    <div class="tip-box orange small">创建后密钥<b>只完整展示一次</b>，请在弹出的窗口中立即复制并保存到 ERP 配置中。</div>
    <template #footer><ElButton @click="open = false">取消</ElButton><ElButton type="primary" :disabled="!ready" :loading="saving" @click="submit">创建并生成密钥</ElButton></template>
  </ElDialog>
</template>

<style scoped>
/* 登记新的来源系统时多出来的两个输入框（原型的下拉里是写死的示例来源系统，没有这一行） */
.new-source { display: flex; gap: 8px; width: 100%; margin-top: 8px; }
</style>
