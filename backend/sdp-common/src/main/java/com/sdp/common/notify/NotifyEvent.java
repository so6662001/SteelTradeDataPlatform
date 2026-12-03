package com.sdp.common.notify;

import static com.sdp.common.notify.NotifyVariable.ref;
import static com.sdp.common.notify.NotifyVariable.date;
import static com.sdp.common.notify.NotifyVariable.days;
import static com.sdp.common.notify.NotifyVariable.named;
import static com.sdp.common.notify.NotifyVariable.word;

import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 全部通知事件，照 PRD 08 第 8 节：8.1 给上游厂家 18 个，8.2 给下游企业 27 个，8.3 给平台人员 13 个，
 * 表里一行就是这里一项。枚举名就是事件编码，会写进数据库，定了以后不要改名、不要删。
 *
 * <p>每一项登记的内容：
 * <ul>
 *   <li>PRD 里这一行的原文（事件、触发、接收角色、需求）。{@code NotifyEventPrdTest} 拿它和 PRD 逐行核对，
 *       PRD 改了而这里没有跟着改，测试就失败；</li>
 *   <li>发给谁：按角色找（{@link NotifyRecipientKind#ROLES}），还是由发布方指定；</li>
 *   <li>变量：发布时要正好给这些，模板里也只能用这些；</li>
 *   <li>默认模板（站内信的标题和正文）。运营在后台改过的模板存在业务库的 notify_template 表里，没改过就用这里的；</li>
 *   <li>提醒的程度、去哪个页面处理（PRD 07 的页面编号）。</li>
 * </ul>
 *
 * <p>默认通道〔开发设计〕：站内信必发。别的通道默认不发，运营在后台按事件打开；
 * 只有发给未注册联系人的两个事件（没有账号，收不了站内信）默认走短信。
 *
 * <p>写默认模板和加变量时守住 PRD 08 第 8 节的通用规则：不带单家企业的数量、价格、金额；
 * 给厂家的通知不透露下游企业的上传条件、缺报原因、申报材料——所以给厂家的事件只有状态词、日期、编号，
 * 驳回和异常只说“请到某页面查看”，不带原因。
 */
public enum NotifyEvent {

    // ------------------------------------------------------------ 8.1 给上游厂家

    UP_QUALIFICATION_REVIEW_RESULT(upstream("资格审核结果", "通过、驳回、要求补充", "企业管理员", "UP-113")
            .roles(Role.UP_ADMIN).page("PG-U10")
            .variables(word("result", "审核结果", "通过", "驳回", "要求补充"))
            .template("厂家资格审核结果：{result}", "贵司的厂家资格申请有了审核结果：{result}。请到“厂家资格认证”页面查看。")),

    UP_QUALIFICATION_STATUS_CHANGED(upstream("资格即将到期、已暂停、已撤销", "到期前；状态变化", "企业管理员", "UP-117")
            .roles(Role.UP_ADMIN).page("PG-U10").level(NotifyLevel.WARN)
            .variables(word("status", "资格状态", "即将到期", "已暂停", "已撤销"))
            .template("厂家资格{status}", "贵司的厂家资格{status}。请到“厂家资格认证”页面查看并处理。")),

    UP_SCOPE_CHANGE_PROGRESS(upstream("范围变更已复核、已生效", "复核通过；到生效日", "企业管理员", "UP-117")
            .roles(Role.UP_ADMIN).page("PG-U10")
            .variables(word("status", "进度", "已复核", "已生效"))
            .template("资格范围变更{status}", "贵司的资格范围变更{status}。请到“厂家资格认证”页面查看。")),

    UP_ORDER_EFFECTIVE(upstream("订单已生效", "到服务期起始日", "企业管理员、财务", "BL")
            .roles(Role.UP_ADMIN, Role.UP_FINANCE).page("PG-U09")
            .variables(ref("orderNo", "订单号"))
            .template("订单已生效", "订单 {orderNo} 已生效。请到“订单与订阅”页面查看。")),

    UP_RENEWAL_REMINDER(upstream("续费提醒", "到期前 30、7、1 天", "企业管理员、财务", "UP-62")
            .roles(Role.UP_ADMIN, Role.UP_FINANCE).page("PG-U09").level(NotifyLevel.WARN)
            .variables(days("daysLeft", "还有几天到期"), date("expireDate", "到期日"))
            .template("订阅即将到期，请及时续费", "贵司的订阅将在 {expireDate} 到期，还有 {daysLeft} 天。请到“订单与订阅”页面续费。")),

    UP_ADDON_ORDER_POSTPONED(upstream("加购订单顺延", "截单时点前未完成支付", "企业管理员、财务", "BL-22")
            .roles(Role.UP_ADMIN, Role.UP_FINANCE).page("PG-U09").level(NotifyLevel.WARN)
            .variables(ref("orderNo", "订单号"))
            .template("加购订单已顺延到下一周期", "加购订单 {orderNo} 在截单时点前没有完成支付，已顺延到下一周期。请到“订单与订阅”页面查看。")),

    UP_POOL_CHANGE_RESULT(upstream("数据池变更已生效、未通过校验", "周期生效任务完成", "企业管理员", "UP-12")
            .roles(Role.UP_ADMIN).page("PG-U05")
            .variables(word("result", "结果", "已生效", "未通过校验"))
            .template("数据池变更{result}", "贵司提交的数据池变更{result}。请到“数据来源企业名单”页面查看。")),

    UP_POOL_MEMBER_ABNORMAL(upstream("池内企业状态异常", "断传、暂停、退出", "企业管理员", "UP-14")
            .roles(Role.UP_ADMIN).page("PG-U05").level(NotifyLevel.WARN)
            .variables(word("status", "异常的情况", "断传", "暂停", "退出"))
            .template("数据池内有企业状态异常", "贵司的数据池内有企业出现{status}。请到“数据来源企业名单”页面查看。")),

    UP_POOL_BELOW_MIN_SIZE(upstream("数据池或某个资格大类低于最小规模", "每日聚合后", "企业管理员", "UP-11")
            .roles(Role.UP_ADMIN).page("PG-U05").level(NotifyLevel.WARN)
            .variables(word("scope", "哪个范围", "数据池", "资格大类"))
            .template("{scope}低于最小规模", "贵司的{scope}低于最小规模，相关数据暂时不能展示。请到“数据来源企业名单”页面查看并调整。")),

    UP_EXPORT_READY(upstream("导出文件已生成", "导出任务完成", "提交人", "UP-42")
            .specifiedUsers().page("PG-U04")
            .variables(ref("exportNo", "导出编号"))
            .template("导出文件已生成", "导出任务 {exportNo} 已完成。请到“导出中心”页面下载。")),

    UP_EXPORT_OVER_QUOTA_PENDING(upstream("导出超配额待审批", "提交超配额导出", "企业管理员", "UP-44")
            .roles(Role.UP_ADMIN).page("PG-U04")
            .variables(ref("exportNo", "导出编号"))
            .template("有超配额的导出等待审批", "导出任务 {exportNo} 超出配额，等待审批。请到“导出中心”页面处理。")),

    UP_ALERT_SUBSCRIPTION_TRIGGERED(upstream("预警订阅触发（P2）", "指标越过阈值", "订阅人", "UP-27")
            .specifiedUsers().page("PG-U01").level(NotifyLevel.WARN)
            .variables(named("subscriptionName", "预警订阅的名称"))
            .template("预警订阅已触发", "您订阅的预警“{subscriptionName}”已触发。请到“聚合看板”页面查看。")),

    UP_DISCLOSURE_GRAIN_NOTICE(upstream("披露粒度或分段变更公告", "生效前", "企业管理员、数据分析员", "MD-28")
            .roles(Role.UP_ADMIN, Role.UP_ANALYST)
            .variables(date("effectiveDate", "生效日期"))
            .template("披露粒度或分段将调整", "平台的披露粒度或分段将在 {effectiveDate} 调整，调整后看板和查询的展示会随之变化。")),

    UP_NORM_BACKFILL_EFFECTIVE(upstream("历史数据回补已生效", "回补生效日的批次发布后", "企业管理员、数据分析员", "UP-127〔PRD 细化〕")
            .roles(Role.UP_ADMIN, Role.UP_ANALYST).page("PG-U02")
            .variables(date("effectiveDate", "回补生效日"))
            .template("历史数据回补已生效", "部分规格的历史数据已在 {effectiveDate} 按新的归一规则回补，趋势图上有“历史数据回补”的标注，已导出的文件不变。回补生效日可在“多维查询”页面的说明里查看。")),

    UP_COMPLIANCE_RESULT_PUBLISHED(upstream("达标结果已发布", "发布日", "企业管理员、渠道管理员", "PV-67")
            .roles(Role.UP_ADMIN, Role.UP_CHANNEL).page("PG-U08")
            .variables(ref("period", "周期"))
            .template("达标结果已发布", "{period} 周期的报送达标结果已发布。请到“协议户邀请与接入”页面查看。")),

    UP_REFERRAL_RELATION_CHANGED(upstream("带动关系已确认、已拒绝、已解除", "对方操作", "渠道管理员", "UP-84、UP-94")
            .roles(Role.UP_CHANNEL).page("PG-U08")
            .variables(word("status", "变化", "已确认", "已拒绝", "已解除"))
            .template("有带动关系{status}", "贵司有一条带动关系{status}。请到“协议户邀请与接入”页面查看。")),

    UP_REFERRAL_REWARD_UPDATE(upstream("带动奖励已发放、异议处理结果", "发放；复核完成", "企业管理员、渠道管理员", "BL-28")
            .roles(Role.UP_ADMIN, Role.UP_CHANNEL).page("PG-U08")
            .variables(word("item", "哪件事", "带动奖励已发放", "奖励异议已有处理结果"))
            .template("{item}", "{item}。请到“协议户邀请与接入”页面查看。")),

    UP_PRICE_FEATURE_SWITCHED(upstream("价格功能已开放、已关闭", "闸口状态变化", "企业管理员", "UP-70〔PRD 细化〕")
            .roles(Role.UP_ADMIN).page("PG-U03")
            .variables(word("status", "状态", "已开放", "已关闭"))
            .template("价格功能{status}", "平台的价格功能{status}。请到“量价视图”页面查看。")),

    // ------------------------------------------------------------ 8.2 给下游企业

    DN_ADMISSION_REVIEW_RESULT(downstream("准入、上架、画像审核结果", "审核完成", "企业管理员", "OP-01、OP-02")
            .roles(Role.DN_ADMIN).page("PG-D01")
            .variables(word("item", "审核的事项", "准入", "上架", "画像"),
                    word("result", "审核结果", "通过", "驳回", "要求补充", "登记意向", "暂缓"))
            .template("{item}审核结果：{result}", "贵司的{item}审核有了结果：{result}。请到“工作台”页面查看。")),

    DN_DAILY_SUMMARY(downstream("每日汇总推送", "每日固定时间", "按推送设置", "DN-44")
            .specifiedUsers().page("PG-D06")
            .variables(date("dataDate", "数据日期"))
            .template("每日上传汇总已生成", "{dataDate} 的上传汇总已生成。请到“每日上传汇总”页面查看。")),

    DN_UPLOAD_ALERT(downstream("未上传或上传失败告警", "当日未收到数据；批次失败", "数据管理员、接口对接员", "DN-44")
            .roles(Role.DN_DATA, Role.DN_INTEGRATOR).page("PG-D06").level(NotifyLevel.ERROR)
            .variables(word("kind", "哪种情况", "当日未收到数据", "有批次上传失败"), date("dataDate", "数据日期"))
            .template("上传告警：{kind}", "{dataDate} {kind}。请到“每日上传汇总”页面查看并处理。")),

    DN_REPORTING_DEADLINE_NEAR(downstream("临近截止仍未计为报送", "截止时点前若干小时", "企业管理员、数据管理员", "DN-104")
            .roles(Role.DN_ADMIN, Role.DN_DATA).page("PG-D12").level(NotifyLevel.WARN)
            .variables(date("dataDate", "数据日期"))
            .template("临近截止，当日还没有计为报送", "{dataDate} 的数据临近报送截止时点，目前还没有计为报送。请到“带动关系与报送达标”页面查看。")),

    DN_PENDING_ITEMS(downstream("待映射、隔离待确认", "产生新的待处理项", "数据管理员", "MD-06、DQ")
            .roles(Role.DN_DATA).page("PG-D07")
            .variables(word("item", "哪种待处理项", "待映射", "隔离待确认"))
            .template("有新的{item}数据", "贵司上传的数据里有新的{item}项。请到“已上传数据自查”页面处理。")),

    DN_RECONCILIATION_DIFF(downstream("对账差异", "申报总数与实收不一致", "数据管理员", "DN-42")
            .roles(Role.DN_DATA).page("PG-D06").level(NotifyLevel.WARN)
            .variables(date("dataDate", "数据日期"))
            .template("对账有差异", "{dataDate} 的申报总数与平台实收不一致。请到“每日上传汇总”页面核对。")),

    DN_BACKFILL_REVIEW_RESULT(downstream("补传申请的审批结果", "审批完成", "数据管理员", "OP-05")
            .roles(Role.DN_DATA).page("PG-D07")
            .variables(word("result", "审批结果", "通过", "驳回"))
            .template("补传申请审批结果：{result}", "贵司的补传申请审批结果：{result}。请到“已上传数据自查”页面查看。")),

    DN_REFERRAL_CONFIRM_REQUEST(downstream("带动关系确认请求", "厂家发出邀请", "企业管理员", "DN-101")
            .roles(Role.DN_ADMIN).page("PG-D12")
            .variables(named("millName", "发出邀请的厂家"))
            .template("有带动关系等待确认", "{millName}向贵司发出了带动关系的确认请求。请到“带动关系与报送达标”页面处理。")),

    DN_REFERRAL_RELATION_EFFECTIVE(downstream("带动关系的确认、解除已生效", "操作完成", "企业管理员", "DN-112")
            .roles(Role.DN_ADMIN).page("PG-D12")
            .variables(word("action", "哪种操作", "确认", "解除"))
            .template("带动关系的{action}已生效", "贵司一条带动关系的{action}已生效。请到“带动关系与报送达标”页面查看。")),

    DN_COMPLIANCE_RESULT_PUBLISHED(downstream("达标结果已发布", "发布日", "企业管理员", "DN-102")
            .roles(Role.DN_ADMIN).page("PG-D12")
            .variables(ref("period", "周期"))
            .template("达标结果已发布", "{period} 周期的报送达标结果已发布。请到“带动关系与报送达标”页面查看。")),

    DN_COMPLIANCE_OBJECTION_RESULT(downstream("达标异议的复核结果", "复核完成", "企业管理员", "PV-67")
            .roles(Role.DN_ADMIN).page("PG-D12")
            .template("达标异议已有复核结果", "贵司提出的达标异议已有复核结果。请到“带动关系与报送达标”页面查看。")),

    DN_NO_INVENTORY_STATUS_CHANGED(downstream("无库存经营：状态变化", "核实通过、驳回、要求补充、撤销、到期", "企业管理员", "DN-123")
            .roles(Role.DN_ADMIN)
            .variables(word("status", "状态变化", "核实通过", "驳回", "要求补充", "撤销", "到期"))
            .template("无库存经营申报：{status}", "贵司的无库存经营申报有了变化：{status}。请登录平台查看。")),

    DN_NO_INVENTORY_EXPIRY_REMINDER(downstream("无库存经营：到期前确认提醒", "到期前", "企业管理员", "DN-126")
            .roles(Role.DN_ADMIN).level(NotifyLevel.WARN)
            .variables(date("expireDate", "到期日"))
            .template("无库存经营申报即将到期", "贵司的无库存经营申报将在 {expireDate} 到期，请在到期前确认是否继续。")),

    DN_NO_INVENTORY_MISMATCH(downstream("无库存经营：收到库存数据与申报不一致", "标记期间收到实际库存数据", "企业管理员",
            "DN-124、DQ-25")
            .roles(Role.DN_ADMIN).level(NotifyLevel.WARN)
            .template("收到的库存数据与无库存经营申报不一致", "贵司申报了无库存经营，但平台收到了库存数据。请核对申报是否仍然属实。")),

    DN_CATEGORY_DECLARATION_MISMATCH(downstream("经营大类申报与上传数据不符", "连续若干个月不符", "企业管理员", "DQ-28")
            .roles(Role.DN_ADMIN).level(NotifyLevel.WARN)
            .template("经营大类申报与上传的数据不符", "贵司申报的经营大类与连续几个月上传的数据不符。请核对并更新申报。")),

    DN_REPORTING_COMPLETENESS_REMINDER(downstream("报送完整性提醒", "连续多日只有销售没有库存，或相反", "企业管理员、数据管理员",
            "DQ-24")
            .roles(Role.DN_ADMIN, Role.DN_DATA).page("PG-D06").level(NotifyLevel.WARN)
            .variables(word("missing", "哪种情况", "只有销售没有库存", "只有库存没有销售"))
            .template("报送不完整：{missing}", "贵司已连续多日{missing}。请到“每日上传汇总”页面查看。")),

    DN_DETAIL_ACCESS_REQUESTED(downstream("平台人员申请查看明细", "工单提交", "企业管理员", "SEC-03")
            .roles(Role.DN_ADMIN).page("PG-D09").level(NotifyLevel.WARN)
            .variables(ref("ticketNo", "工单号"))
            .template("平台人员申请查看贵司的明细数据", "平台人员提交了查看贵司明细数据的申请，工单号 {ticketNo}。请到“数据使用透明账本”页面处理。")),

    DN_PRICE_SETTING_CHANGED(downstream("价格开关、范围、用途已变更", "操作完成", "企业管理员", "DN-78")
            .roles(Role.DN_ADMIN).page("PG-D05")
            .variables(word("item", "变更的是哪一项", "开关", "范围", "用途"))
            .template("价格上传的{item}已变更", "贵司价格上传的{item}已变更。请到“上传设置”页面查看。")),

    DN_GRAIN_SWITCH_EFFECTIVE(downstream("粒度切换已生效", "到生效业务日期", "企业管理员、接口对接员", "DN-84")
            .roles(Role.DN_ADMIN, Role.DN_INTEGRATOR).page("PG-D05")
            .variables(date("effectiveDate", "生效的业务日期"))
            .template("上传粒度切换已生效", "贵司的上传粒度切换已从业务日期 {effectiveDate} 起生效。请到“上传设置”页面查看。")),

    DN_DISCLOSURE_PARAM_NOTICE(downstream("披露参数将调整", "生效前公告", "全部下游的企业管理员", "DN-52")
            .roles(Role.DN_ADMIN).page("PG-D09")
            .variables(date("effectiveDate", "生效日期"))
            .template("平台的披露参数将调整", "平台的披露参数将在 {effectiveDate} 调整。请到“数据使用透明账本”页面查看说明。")),

    DN_DISCLOSURE_PARAM_CHANGED(downstream("披露参数已调整（未提前公告）", "生效时", "全部下游的企业管理员", "DN-52")
            .roles(Role.DN_ADMIN).page("PG-D09")
            .variables(date("effectiveDate", "生效日期"))
            .template("平台的披露参数已调整", "平台的披露参数已在 {effectiveDate} 调整。请到“数据使用透明账本”页面查看说明。")),

    DN_DISCLOSURE_PARAM_NOTICE_VOID(downstream("披露参数调整公告作废", "已发过公告的变更在生效前撤销", "全部下游的企业管理员", "DN-52")
            .roles(Role.DN_ADMIN).page("PG-D09")
            .variables(named("item", "原公告说的是哪一项"), date("effectiveDate", "原定的生效日期"))
            .template("平台披露参数调整的公告作废", "平台原定在 {effectiveDate} 调整“{item}”的公告作废：这次调整已在生效前撤销，现行的披露参数不变。请到“数据使用透明账本”页面查看说明。")),

    DN_DISCLOSURE_GRAIN_NOTICE(downstream("披露粒度将开放到更细", "开放前", "全部下游的企业管理员", "DN-52、MD-28")
            .roles(Role.DN_ADMIN).page("PG-D09")
            .variables(date("effectiveDate", "开放日期"))
            .template("平台的披露粒度将开放到更细", "平台的披露粒度将在 {effectiveDate} 开放到更细。请到“数据使用透明账本”页面查看说明。")),

    DN_NORM_BACKFILL_RESULT(downstream("归一回补的结果", "回补生效日的批次发布后", "数据管理员", "MD-42、DN-132")
            .roles(Role.DN_DATA).page("PG-D07")
            .variables(date("effectiveDate", "回补生效日"))
            .template("规格归一回补的结果", "{effectiveDate} 的规格归一回补已执行。贵司哪些数据已进入历史统计、哪些未达回补条件，请到“已上传数据自查”页面查看。")),

    DN_UPSTREAM_PRICE_FEATURE_NOTICE(downstream("上游价格功能将开启", "开启前", "已申报提供价格数据的企业", "OP-16")
            .roles(Role.DN_ADMIN).page("PG-D05")
            .variables(date("effectiveDate", "开启日期"))
            .template("上游的价格功能将开启", "平台面向上游的价格功能将在 {effectiveDate} 开启。贵司可以到“上传设置”页面查看和调整价格上传的设置。")),

    DN_BUYER_SCOPE_RULE_NOTICE(downstream("购买方范围或可见范围规则变化", "变化前", "已签约企业的企业管理员", "DN-127、DN-128")
            .roles(Role.DN_ADMIN).page("PG-D08")
            .variables(date("effectiveDate", "生效日期"))
            .template("购买方范围或可见范围的规则将变化", "平台的购买方范围或可见范围规则将在 {effectiveDate} 变化。请到“名称可见性设置”页面查看。")),

    DN_CATEGORY_TREE_CHANGE_CONFIRM(downstream("大类调整后请确认经营大类申报", "品类树变更生效前", "企业管理员", "MD-32")
            .roles(Role.DN_ADMIN)
            .variables(date("effectiveDate", "生效日期"))
            .template("品类大类将调整，请确认经营大类申报", "平台的品类大类将在 {effectiveDate} 调整。请在此之前确认贵司的经营大类申报。")),

    DN_ACCEPTANCE_SCOPE_OPENED(downstream("受理范围扩大，可以接入", "登记意向的企业所申报的大类开始受理", "登记的联系人", "OP-27")
            .contact("SDP_ACCEPTANCE_SCOPE_OPENED")
            .template("受理范围已扩大，可以申请接入", "贵司登记意向时申报的大类已经开始受理，可以重新提交接入申请。")),

    DN_INVITE_SMS(downstream("邀请短信（未注册的企业联系人）", "厂家或一级代理发送邀请", "名单中的联系人", "INT-15")
            .contact("SDP_INVITE")
            .variables(named("inviterName", "发出邀请的企业"), ref("inviteCode", "邀请码"))
            .template("邀请接入", "{inviterName}邀请贵司接入，邀请码 {inviteCode}。")),

    // ------------------------------------------------------------ 8.3 给平台人员

    OP_PENDING_REVIEW(platform("待审核：准入、上架、资格初审、资格复核、范围变更复核", "运营")
            .roles(Role.OP_OPERATOR).page("PG-O01")
            .variables(word("item", "待审核的事项", "准入", "上架", "资格初审", "资格复核", "范围变更复核"))
            .template("有新的{item}待审核", "有新的{item}申请等待审核。请到“运营工作台”的待办事项处理。")),

    OP_NO_INVENTORY_TASK(platform("无库存经营待核实、核实即将超时、触发复核信号", "运营")
            .roles(Role.OP_OPERATOR).page("PG-O05").level(NotifyLevel.WARN)
            .variables(word("item", "哪种情况", "待核实", "核实即将超时", "触发复核信号"))
            .template("无库存经营申报：{item}", "有无库存经营申报{item}。请到“非钢材下游准入与申报核对”页面处理。")),

    OP_DISPUTE_PENDING(platform("达标异议、奖励异议、带动关系争议", "运营")
            .roles(Role.OP_OPERATOR).page("PG-O14")
            .variables(word("item", "哪种争议", "达标异议", "奖励异议", "带动关系争议"))
            .template("有新的{item}待处理", "有新的{item}等待处理。请到“带动奖励规则”页面处理。")),

    OP_DAILY_PUBLISH_LATE(platform("每日发布任务未按时完成", "运营、超级管理员")
            .roles(Role.OP_OPERATOR, Role.OP_SUPER).page("PG-O01").level(NotifyLevel.ERROR)
            .variables(date("dataDate", "数据日期"))
            .template("每日发布任务没有按时完成", "数据日期 {dataDate} 的每日发布任务没有按时完成。请到“运营工作台”查看。")),

    OP_CYCLE_TASK_VALIDATION_FAILED(platform("周期生效任务有未通过校验的变更", "运营")
            .roles(Role.OP_OPERATOR).page("PG-O06").level(NotifyLevel.WARN)
            .template("周期生效任务里有变更没有通过校验", "本次周期生效任务里有数据池变更没有通过校验。请到“数据池管理”页面查看。")),

    OP_POOL_HEALTH_ALERT(platform("断传、数据池低于最小规模", "运营、数据质量专员")
            .roles(Role.OP_OPERATOR, Role.OP_QUALITY).page("PG-O09").level(NotifyLevel.WARN)
            .variables(word("item", "哪种情况", "断传", "数据池低于最小规模"))
            .template("出现{item}", "监控到有企业或数据池出现{item}。请到“数据质量监控”页面查看。")),

    OP_QUALITY_TASK_PENDING(platform("隔离数据待处置、补传申请待审批", "数据质量专员")
            .roles(Role.OP_QUALITY).page("PG-O09")
            .variables(word("item", "哪种待办", "隔离数据待处置", "补传申请待审批"))
            .template("有新的{item}", "有新的{item}。请到“数据质量监控”页面处理。")),

    OP_MASTER_DATA_TASK_PENDING(platform("待映射积压、候选取值、主数据变更待复核", "主数据管理员")
            .roles(Role.OP_MASTER).page("PG-O07")
            .variables(word("item", "哪种待办", "待映射积压", "候选取值", "主数据变更待复核"))
            .template("主数据有新的待办：{item}", "主数据有新的待办：{item}。请到“全品类主数据工作台”页面处理。")),

    OP_NORM_BACKFILL_BATCH(platform("归一回补批次执行完成、回补后的发布前检查未通过", "主数据管理员、安全审计员")
            .roles(Role.OP_MASTER, Role.OP_AUDITOR).page("PG-O07").level(NotifyLevel.WARN)
            .variables(word("item", "哪种情况", "归一回补批次执行完成", "回补后的发布前检查未通过，整批未发布"))
            .template("{item}", "规格归一回补有新的情况：{item}。请到“全品类主数据工作台”页面查看。")),

    OP_FINANCE_TASK_PENDING(platform("对公转账待核销、退款待审核、开票申请", "财务")
            .roles(Role.OP_FINANCE).page("PG-O13")
            .variables(word("item", "哪种待办", "对公转账待核销", "退款待审核", "开票申请"))
            .template("有新的{item}", "有新的{item}等待处理。请到“订单与计费”页面处理。")),

    OP_REWARD_PAYOUT_REVIEW_PENDING(platform("带动奖励待发放复核", "财务")
            .roles(Role.OP_FINANCE).page("PG-O14")
            .template("有带动奖励等待发放复核", "有带动奖励等待发放复核。请到“带动奖励规则”页面处理。")),

    OP_SECURITY_REVIEW_PENDING(platform("参数变更待复核、异常查询告警、范围外品类的请求", "安全审计员")
            .roles(Role.OP_AUDITOR).page("PG-O15").level(NotifyLevel.WARN)
            .variables(word("item", "哪种情况", "参数变更待复核", "参数变更的撤销申请待复核", "异常查询告警", "范围外品类的请求"))
            .template("{item}", "有新的{item}。请到“审计日志”页面查看并处理。")),

    OP_PRICE_GATE_EVENT(platform("价格闸口开启申请待复核、闸口已关闭、定期复核到期", "安全审计员、法务")
            .roles(Role.OP_AUDITOR).page("PG-O12").level(NotifyLevel.WARN)
            .variables(word("item", "哪种情况", "开启申请待复核", "闸口已关闭", "定期复核到期"))
            .template("价格闸口：{item}", "价格闸口有新的情况：{item}。请到“价格数据管控”页面查看并处理。"));

    private final Spec spec;

    NotifyEvent(Spec spec) {
        if (spec.kind == null || spec.title == null) {
            throw new IllegalStateException("通知事件 " + name() + " 没有登记接收人或默认模板");
        }
        this.spec = spec;
    }

    /** 事件编码。 */
    public String code() {
        return name();
    }

    /** 发给哪一端的人。站内信也落在这一端。 */
    public PortalSide side() {
        return spec.side;
    }

    /** PRD 08 第 8 节里“事件”一列的原文，也是事件的名称。 */
    public String prdName() {
        return spec.prdName;
    }

    /** “触发”一列的原文；8.3 的表没有这一列，为空。 */
    public String prdTrigger() {
        return spec.prdTrigger;
    }

    /** “接收角色”一列的原文。 */
    public String prdRecipients() {
        return spec.prdRecipients;
    }

    /** “需求”一列的原文；8.3 的表没有这一列，为空。 */
    public String prdRefs() {
        return spec.prdRefs;
    }

    public NotifyRecipientKind recipientKind() {
        return spec.kind;
    }

    /** 按角色找接收人时，发给哪些角色；别的情况为空。 */
    public Set<Role> roles() {
        return spec.roles;
    }

    public NotifyLevel level() {
        return spec.level;
    }

    /** 去哪个页面处理，PRD 07 的页面编号；没有合适的页面为空。 */
    public String page() {
        return spec.page;
    }

    public List<NotifyVariable> variables() {
        return spec.variables;
    }

    /** 默认的站内信标题模板。 */
    public String defaultTitle() {
        return spec.title;
    }

    /** 默认的站内信正文模板。 */
    public String defaultBody() {
        return spec.body;
    }

    /** 发给未注册联系人的事件默认走短信，这是默认的通道一侧的模板编码；别的事件为空。 */
    public String defaultSmsTemplateCode() {
        return spec.smsTemplateCode;
    }

    public static Optional<NotifyEvent> fromCode(String code) {
        for (NotifyEvent event : values()) {
            if (event.name().equals(code)) {
                return Optional.of(event);
            }
        }
        return Optional.empty();
    }

    private static Spec upstream(String prdName, String prdTrigger, String prdRecipients, String prdRefs) {
        return new Spec(PortalSide.UPSTREAM, prdName, prdTrigger, prdRecipients, prdRefs);
    }

    private static Spec downstream(String prdName, String prdTrigger, String prdRecipients, String prdRefs) {
        return new Spec(PortalSide.DOWNSTREAM, prdName, prdTrigger, prdRecipients, prdRefs);
    }

    private static Spec platform(String prdName, String prdRecipients) {
        return new Spec(PortalSide.PLATFORM, prdName, "", prdRecipients, "");
    }

    /** 一个事件登记的内容，只在声明枚举项时用。 */
    private static final class Spec {

        private final PortalSide side;
        private final String prdName;
        private final String prdTrigger;
        private final String prdRecipients;
        private final String prdRefs;
        private NotifyRecipientKind kind;
        private Set<Role> roles = Set.of();
        private NotifyLevel level = NotifyLevel.INFO;
        private String page = "";
        private List<NotifyVariable> variables = List.of();
        private String title;
        private String body;
        private String smsTemplateCode = "";

        private Spec(PortalSide side, String prdName, String prdTrigger, String prdRecipients, String prdRefs) {
            this.side = side;
            this.prdName = prdName;
            this.prdTrigger = prdTrigger;
            this.prdRecipients = prdRecipients;
            this.prdRefs = prdRefs;
        }

        private Spec roles(Role first, Role... rest) {
            this.kind = NotifyRecipientKind.ROLES;
            this.roles = Collections.unmodifiableSet(EnumSet.of(first, rest));
            return this;
        }

        private Spec specifiedUsers() {
            this.kind = NotifyRecipientKind.SPECIFIED_USERS;
            return this;
        }

        private Spec contact(String smsTemplateCode) {
            this.kind = NotifyRecipientKind.CONTACT;
            this.smsTemplateCode = smsTemplateCode;
            return this;
        }

        private Spec level(NotifyLevel level) {
            this.level = level;
            return this;
        }

        private Spec page(String page) {
            this.page = page;
            return this;
        }

        private Spec variables(NotifyVariable... variables) {
            this.variables = List.of(variables);
            return this;
        }

        private Spec template(String title, String body) {
            this.title = title;
            this.body = body;
            return this;
        }
    }
}
