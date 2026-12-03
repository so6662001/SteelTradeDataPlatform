<script setup lang="ts">
/* 右边一栏的两张卡片：规则模式、双层执行。都是固定的说明文字。
 * 原型里“昨日（日期）规则过滤 31 条”是示例数：被过滤的条数要上传接口和每日汇总做出来以后才有，这里写“—”，不写日期。 */
import { Lock, Right } from '@element-plus/icons-vue'
import { ElIcon } from 'element-plus'
import PageLink from './PageLink.vue'
import { NO_DATA, WAITING } from './text'
</script>

<template>
  <div>
    <div class="card" data-block="modes">
      <div class="card-title"><span>规则模式</span></div>
      <dl class="kv" style="grid-template-columns:76px 1fr">
        <dt>白名单</dt><dd><b>只上传</b>符合条件的数据。多个白名单条件之间是“且”的关系</dd>
        <dt>黑名单</dt><dd><b>排除</b>符合条件的数据。命中任一排除条件即不上传</dd>
        <dt>优先级</dt><dd><b>排除优先</b>：同一条数据既符合白名单又命中排除条件时，不上传</dd>
        <dt>未设条件</dt><dd>视为全量上传</dd>
      </dl>
    </div>
    <div class="card" style="margin-bottom:0" data-block="layers">
      <div class="card-title"><span>双层执行<small>不符合规则的数据不落盘</small></span></div>
      <div class="flow">
        <div class="node"><b>ERP 源头过滤</b>ERP 调用规则拉取接口，在本地过滤后只发送符合条件的数据</div>
        <div class="arr"><ElIcon><Right /></ElIcon></div>
        <div class="node"><b>平台入口二次过滤</b>接入网关在落库前按同一规则再过滤一次</div>
      </div>
      <div class="tip-box blue small mt12">被过滤的数据<b>不落盘</b>，平台只记录被过滤的条数，用于每日汇总展示。昨日规则过滤 <b :title="WAITING.filtered" data-role="filtered">{{ NO_DATA }}</b> 条。<PageLink page="daily-summary">查看每日汇总 ›</PageLink></div>
      <div class="small muted mt8"><ElIcon style="vertical-align:-2px"><Lock /></ElIcon> 规则的每次变更写入审计日志，企业管理员可见。</div>
    </div>
  </div>
</template>
