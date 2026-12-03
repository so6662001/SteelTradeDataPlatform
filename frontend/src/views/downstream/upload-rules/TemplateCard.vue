<script setup lang="ts">
/* 规则模板：常用规则一键套用。后端没有模板的接口，模板就是页面上预先写好的几份条件，套用就是把草稿整份换掉，仍然要试算、保存。
 * 只有能改规则的角色看得到这一块。 */
import { ElButton } from 'element-plus'
import type { UploadRuleDataType } from '@/api/sdp-downstream-api'
import { TYPE_NAME } from './text'

export interface RuleTemplate {
  key: 'all' | 'build' | 'brand' | 'wh'
  title: string
  desc: string
}

defineProps<{
  dataType: UploadRuleDataType
  templates: RuleTemplate[]
  /** 现在套用不了的原因（有待生效的版本、规则没有取到）；能套用是空串 */
  locked: string
  busy: boolean
}>()

const emit = defineEmits<{ apply: [template: RuleTemplate] }>()
</script>

<template>
  <div id="tpl-card" class="card" data-block="templates">
    <div class="card-title"><span>规则模板<small>套用后替换当前{{ TYPE_NAME[dataType] }}规则草稿，仍需试算后才能保存</small></span></div>
    <div class="tpl">
      <div v-for="t in templates" :key="t.key" class="option-card" :data-template="t.key">
        <h4>{{ t.title }}</h4>
        <p>{{ t.desc }}</p>
        <div class="mt8"><ElButton size="small" :disabled="!!locked || busy" :title="locked" @click="emit('apply', t)">套用模板</ElButton></div>
      </div>
    </div>
  </div>
</template>
