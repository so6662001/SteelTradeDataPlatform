<script setup lang="ts">
/* 右边一栏的两张卡片：接口文档中心、接入约定速查。
 * 文档的版本和更新日期现在没有接口，写“—”；单批行数上限取本企业生效的配额，取不到写“—”。
 * “去申报”通到“带动关系与报送达标”，接口对接员进不了那一页，这时只写字不给链接。 */
import { ArrowRight, Document } from '@element-plus/icons-vue'
import { ElButton, ElIcon } from 'element-plus'
import { computed } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import type { AccessQuota } from '@/api/sdp-downstream-api'
import { roleAllowed } from '@/router/access'
import { useSessionStore } from '@/session/store'
import { fmt } from '@/utils/format'
import { NO_DATA, WAITING } from './text'

defineProps<{ quota: AccessQuota | null }>()

const router = useRouter()
const session = useSessionStore()
const canDeclare = computed(() => roleAllowed('downstream', 'mill-relations', session.roles))
</script>

<template>
  <div>
    <div class="card" data-block="docs">
      <div class="doc-card">
        <div class="ic"><ElIcon><Document /></ElIcon></div>
        <div>
          <div class="card-title" style="margin-bottom:6px"><span>接口文档中心</span></div>
          <div class="small muted" style="line-height:1.7">在线文档、字段字典、错误码、变更日志，以及 Java 与 .NET 的签名示例代码。</div>
          <div class="row mt8"><ElButton type="primary" size="small" @click="router.push('/downstream/api-docs')">打开接口文档<ElIcon class="el-icon--right"><ArrowRight /></ElIcon></ElButton><span class="small muted" :title="WAITING.docVersion">最近更新 {{ NO_DATA }}</span></div>
        </div>
      </div>
    </div>
    <div class="card" style="margin-bottom:0" data-block="quick-ref">
      <div class="card-title"><span>接入约定速查</span></div>
      <dl class="kv" style="grid-template-columns:86px 1fr">
        <dt>鉴权</dt><dd>应用标识 + 密钥，HMAC-SHA256 签名</dd>
        <dt>防重放</dt><dd>时间戳偏差超过 5 分钟拒绝；随机串有效期内不可重复</dd>
        <dt>幂等</dt><dd>批量接口带 <span class="code">X-Idempotency-Key</span>，重复提交返回首次结果</dd>
        <dt>批量限制</dt><dd>单次不超过 {{ quota ? fmt(quota.batchMaxRows) : NO_DATA }} 行且报文不超过 5 MB</dd>
        <dt>处理方式</dt><dd>接入校验通过后返回 202 和批次号，逐行结果用批次查询接口获取</dd>
        <dt>字段最小化</dt><dd>客户名称、业务员、成本、毛利等禁止字段收到即丢弃，不落盘</dd>
        <dt>报送达标</dt><dd>应报送日（工作日）截止时点前收到库存快照或销售数据，任一即可。<b>常年不落库、没有库存快照可报的企业</b>可以申报无库存经营，核实生效后不参加评定。<RouterLink v-if="canDeclare" to="/downstream/mill-relations">去申报 ›</RouterLink><span v-else class="muted" title="当前角色不能进入“带动关系与报送达标”，由企业管理员或数据管理员申报">去申报 ›</span></dd>
      </dl>
    </div>
  </div>
</template>
