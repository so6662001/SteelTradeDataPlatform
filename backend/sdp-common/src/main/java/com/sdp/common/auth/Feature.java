package com.sdp.common.auth;

import com.sdp.common.context.PortalSide;

/**
 * 功能：PRD 01 第 3.4 节“角色与功能权限矩阵”的每一行，共 52 项。
 *
 * <p>权限点 = 功能 + 程度（{@link AccessLevel}：只读、可操作），个别功能还要加动作（{@link FeatureAction}）。
 * 接口用 {@link RequirePermission} 声明自己要哪个权限点；哪个角色有哪个权限点见 {@link RolePermissions}。
 *
 * <p>{@code title} 是矩阵里这一行的原文，有测试逐行对照 PRD，不要改写。
 */
public enum Feature {

    // ---------- 上游厂家端 ----------
    UP_QUALIFICATION(PortalSide.UPSTREAM, "厂家资格认证（申请、变更）"),
    UP_DEMO_DASHBOARD(PortalSide.UPSTREAM, "模拟数据演示看板"),
    UP_DASHBOARD(PortalSide.UPSTREAM, "聚合看板"),
    UP_QUERY(PortalSide.UPSTREAM, "多维查询"),
    UP_SAVED_QUERY(PortalSide.UPSTREAM, "保存查询方案、定时发送"),
    UP_PRICE_VIEW(PortalSide.UPSTREAM, "量价视图（闸口开启后）"),
    UP_EXPORT(PortalSide.UPSTREAM, "导出、导出中心"),
    UP_EXPORT_QUOTA_APPROVAL(PortalSide.UPSTREAM, "导出超配额审批"),
    UP_POOL_MEMBERS(PortalSide.UPSTREAM, "数据来源企业名单（查看）"),
    UP_POOL_ADJUST(PortalSide.UPSTREAM, "数据池调整（替换、增加）"),
    UP_DIRECTORY(PortalSide.UPSTREAM, "企业名录选购、购物清单"),
    UP_ORDER_PLACE(PortalSide.UPSTREAM, "下单、续费、加购"),
    UP_ORDER_PAYMENT_INVOICE(PortalSide.UPSTREAM, "订单、支付、发票"),
    UP_DEALER_INVITE(PortalSide.UPSTREAM, "协议户邀请与接入"),
    UP_MEMBERS(PortalSide.UPSTREAM, "成员与角色、范围收窄"),

    // ---------- 下游经销端 ----------
    DN_WORKBENCH(PortalSide.DOWNSTREAM, "工作台"),
    DN_AGREEMENT_SIGN(PortalSide.DOWNSTREAM, "签署《数据授权协议》"),
    DN_LISTING_PROFILE(PortalSide.DOWNSTREAM, "上架方式、企业画像、经营大类"),
    DN_API_ACCESS(PortalSide.DOWNSTREAM, "应用与密钥、IP 白名单、沙箱、调用日志"),
    DN_API_DOCS(PortalSide.DOWNSTREAM, "接口文档中心"),
    DN_UPLOAD_RULES(PortalSide.DOWNSTREAM, "上传条件规则"),
    DN_UPLOAD_GRAIN(PortalSide.DOWNSTREAM, "上传粒度"),
    DN_SPEC_WRITING(PortalSide.DOWNSTREAM, "规格写法声明"),
    DN_PRICE_UPLOAD(PortalSide.DOWNSTREAM, "价格上传开关、范围、清除"),
    DN_DAILY_SUMMARY(PortalSide.DOWNSTREAM, "每日上传汇总"),
    DN_DATA_CHECK(PortalSide.DOWNSTREAM, "已上传数据自查、物料映射、作废"),
    DN_PRICE_COLUMNS(PortalSide.DOWNSTREAM, "查看价格与金额列（AUTH-07）"),
    DN_RECONCILIATION(PortalSide.DOWNSTREAM, "对账"),
    DN_LEDGER(PortalSide.DOWNSTREAM, "数据使用透明账本、披露规则公示"),
    DN_ACCESS_TICKET_GRANT(PortalSide.DOWNSTREAM, "平台访问工单的授权"),
    DN_PAUSE_EXIT(PortalSide.DOWNSTREAM, "暂停与退出"),
    DN_BENCHMARK(PortalSide.DOWNSTREAM, "行业对标数据"),
    DN_REFERRAL_RELATION(PortalSide.DOWNSTREAM, "带动关系确认、解除"),
    DN_REPORTING_COMPLIANCE(PortalSide.DOWNSTREAM, "我的报送达标"),
    DN_NO_INVENTORY(PortalSide.DOWNSTREAM, "无库存经营申报、撤销、到期确认"),
    DN_INVITE_SUBDEALER(PortalSide.DOWNSTREAM, "邀请下级经销商"),
    DN_MEMBERS(PortalSide.DOWNSTREAM, "成员管理"),

    // ---------- 平台运营后台 ----------
    OP_WORKBENCH(PortalSide.PLATFORM, "运营工作台"),
    OP_ENTERPRISES(PortalSide.PLATFORM, "企业管理、名录管理"),
    OP_QUALIFICATION_REVIEW(PortalSide.PLATFORM, "厂家资格审核（初审、复核须两人）"),
    OP_VISIBLE_SCOPE(PortalSide.PLATFORM, "可见范围管理"),
    OP_NS_DOWNSTREAM(PortalSide.PLATFORM, "非钢材下游准入与申报核对"),
    OP_POOLS(PortalSide.PLATFORM, "数据池管理、补偿处理"),
    OP_MASTER_DATA(PortalSide.PLATFORM, "全品类主数据、地区与仓库"),
    OP_DATA_QUALITY(PortalSide.PLATFORM, "数据质量监控、隔离处置、补传审批"),
    OP_GRAIN_MONITOR(PortalSide.PLATFORM, "上传粒度监控"),
    OP_PRIVACY_PARAMS(PortalSide.PLATFORM, "防反推参数"),
    OP_EXPORT_TAKEDOWN(PortalSide.PLATFORM, "导出文件下架"),
    OP_PRICE_CONTROL(PortalSide.PLATFORM, "价格数据管控（闸口）"),
    OP_BILLING(PortalSide.PLATFORM, "订单与计费、核销、退款、发票"),
    OP_REFERRAL_REWARDS(PortalSide.PLATFORM, "带动奖励规则"),
    OP_COMPLIANCE_PARAMS(PortalSide.PLATFORM, "报送达标参数、无库存经营核实"),
    OP_AUDIT_LOG(PortalSide.PLATFORM, "审计日志、异常查询处置"),
    OP_DETAIL_ACCESS_TICKET(PortalSide.PLATFORM, "明细访问工单（申请）");

    private final PortalSide side;
    private final String title;

    Feature(PortalSide side, String title) {
        this.side = side;
        this.title = title;
    }

    /** 这项功能在哪一端。 */
    public PortalSide side() {
        return side;
    }

    /** PRD 矩阵里这一行的原文。 */
    public String title() {
        return title;
    }
}
