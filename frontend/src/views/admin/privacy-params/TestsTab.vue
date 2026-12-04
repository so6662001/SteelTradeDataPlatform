<script setup lang="ts">
/* “反推测试用例集”页签。类别、典型用例、期望结果是需求文档里用例集的清单；
 * 用例数、执行时间、结果、执行记录和“执行全部用例”现在没有接口（等 T-M4-13、T-M4-14），数据位写“—”，按钮点不了。 */
import { VideoPlay } from '@element-plus/icons-vue'
import { ElButton, ElIcon, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { RouterLink } from 'vue-router'
import { NO_DATA, TEST_CASES, WAITING } from './text'
</script>

<template>
  <div class="run-bar">
    <ElButton type="primary" disabled :title="WAITING.run"><ElIcon><VideoPlay /></ElIcon>执行全部用例</ElButton>
    <div style="flex:1">
      <span class="small muted">共 {{ TEST_CASES.length }} 类 {{ NO_DATA }} 条用例。全部通过方可上线；参数或聚合引擎变更后须回归（PV-43、PV-59）。</span>
    </div>
    <span class="small">上次执行 <b class="num">{{ NO_DATA }}</b> · 引擎版本 {{ NO_DATA }} · 参数版本 {{ NO_DATA }}</span>
  </div>
  <ElTable :data="TEST_CASES" border size="small" row-key="cat" data-table="tests">
    <ElTableColumn type="index" label="#" width="46" align="center" />
    <ElTableColumn label="类别" width="150"><template #default="{ row }"><b>{{ row.cat }}</b><span v-if="row.tag" class="level-tag">{{ row.tag }}</span></template></ElTableColumn>
    <ElTableColumn prop="ex" label="典型用例" min-width="290" />
    <ElTableColumn prop="exp" label="期望结果" min-width="270" />
    <ElTableColumn label="用例数" width="76" align="right"><template #default><span class="num">{{ NO_DATA }}</span></template></ElTableColumn>
    <ElTableColumn label="上次执行时间" width="150"><template #default><span class="num">{{ NO_DATA }}</span></template></ElTableColumn>
    <ElTableColumn label="结果" width="130" align="center"><template #default><ElTag size="small" type="info" disable-transitions>{{ NO_DATA }}</ElTag></template></ElTableColumn>
  </ElTable>
  <div class="small wait-note mt8" data-role="tests-wait">{{ WAITING.tests }}</div>
  <div class="grid c2 mt12" style="margin-bottom:0">
    <div>
      <div class="grp-title"><i></i>执行记录</div>
      <table class="plain-table" data-table="run-log">
        <thead><tr><th>执行时间</th><th>触发原因</th><th>执行人</th><th class="r">用例数</th><th class="c">结果</th></tr></thead>
        <tbody><tr><td colspan="5" class="c muted">{{ WAITING.runLog }}</td></tr></tbody>
      </table>
    </div>
    <div>
      <div class="grp-title"><i></i>验收规则</div>
      <div class="tip-box small">
        1. 用例集是上线验收项：<b>全部通过方可上线</b>，任一类失败则阻断发布。<br>
        2. 参数变更复核通过、聚合引擎版本变更、分品类披露粒度调整后，必须回归全部用例。<br>
        3. 用例在隔离的测试数据集上执行，使用构造的虚拟企业数据，不读取任何真实企业的上传明细。<br>
        4. “出口一致”类用例同时校验页面、导出、定时发送、拉取接口四个出口的结果、屏蔽与修约完全一致。<br>
        4a. V0.21 新增 4 类 6 条（分地区只到品名、销售大区只到品名、两个方向联立、上卷保留成员数取 3），<b>新增后还没有执行</b>；“品名以下 × 省、市、销售大区”的请求在看板、多维查询、导出、定时发送、拉取接口五个出口都被拒绝。V0.24：品名这一级的联立已证实，“品名 × 省、市、销售大区”临时也不出数（需求 21.24 第三部分；V0.25：补法已定为整张表联立检查，还没有实现，实现并通过反推测试、结果报业务方确认后才放开）；这几条期望结果里“河北只显示焊管这一级的数”“华东只显示焊管这一级的数”，要等分地区的数重新提供以后才看得到，用例原文没有改。<br>
        4b. 销售大区（V0.26，需求 21.26，业务方 2026-12-03 15:55 UTC）：<b>保存划分时不按数据拦，出数时逐格检查，通不过的格不出数</b>；原来的“后创建的大区不可用”和“这次改动不能保存”作废。“分组差分”6 条和“分组差分：改划分”1 条的期望结果照附录 C 修订后的文字改了，<b>改了以后还没有执行</b>（前 6 条标“期望已改，未执行”，不计入通过数）。<br>
        4c. V0.25 照需求文档附录 C 增补 5 条（整张表联立：品名 × 省、市；整张表联立：全国带时间的表；只凭合计能算出；分地区的品名查询只能选整周期；联立检查不少于逐对追加屏蔽），<b>新增后还没有执行</b>。其中“整张表联立：全国带时间的表”是上线门槛：没有通过以前，上游任何出数功能不得上线。<br>
        4d. V0.26 照需求文档附录 C 增补 6 条（销售大区：成员不单独显示时不出数；销售大区：没有数据的成员；销售大区的数等于成员显示的数之和；销售大区不出企业数区间和价格；分组差分：出数时逐格检查；改划分以后的历史），<b>新增后还没有执行</b>；销售大区的出数、差集检查都还没有开发，销售大区的数现在一格都不出。“分组差分：出数时逐格检查”里不出的是哪一个大区的格子、差出来的成员都没有数据时怎么算，是需求文档暂取的，<b>待确认</b>（N-106（1）（3））；“成员不单独显示”的另三种情形是需求文档对“单独显示”的推论，也待确认。<br>
        5. “闸口”类用例校验价格闸口关闭时，上游侧四个出口均不出现任何价格内容。当前闸口状态：<b :title="WAITING.gate">{{ NO_DATA }}</b>，见<RouterLink to="/admin/price-control">价格数据管控</RouterLink>。
      </div>
    </div>
  </div>
</template>

<style scoped src="./privacy-params.css"></style>
