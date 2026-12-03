package com.sdp.common.auth;

import static com.sdp.common.auth.Feature.*;
import static com.sdp.common.auth.FeatureAction.APPLY;
import static com.sdp.common.auth.FeatureAction.AUDIT;
import static com.sdp.common.auth.FeatureAction.CONFIGURE;
import static com.sdp.common.auth.FeatureAction.PAYOUT_REVIEW;
import static com.sdp.common.auth.FeatureAction.QUARANTINE;
import static com.sdp.common.auth.FeatureAction.REVIEW;
import static com.sdp.common.auth.GrantNote.DEFAULT_GRANT;
import static com.sdp.common.auth.GrantNote.NO_BUSINESS_FIGURES;
import static com.sdp.common.auth.GrantNote.QUOTA_LIMITED;

import com.sdp.common.context.PortalSide;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 角色到权限点的对应：PRD 01 第 3.4 节的权限矩阵，照原样抄成代码。全工程只有这一份。
 *
 * <p>每一行是一项功能，后面的格子按 PRD 表头的角色顺序排列（见各段开头的注释）。
 * {@code O} 是 ●（可操作），{@code R} 是 ○（只读），{@code X} 是空白（没有权限）。
 * PRD 里带 * 的格子是 PRD 细化，照做，这里不区分。
 *
 * <p>有测试（RolePermissionsMatrixTest）读 docs/prd/01-product-overview.md，逐格对照这张表。
 * PRD 的矩阵改了，先改这里，测试才会通过；不要反过来改测试。
 */
public final class RolePermissions {

    private static final Grant O = Grant.OPERATE;
    private static final Grant R = Grant.READ;
    private static final Grant X = Grant.NONE;

    private static final List<Role> UPSTREAM_ROLES = List.of(
            Role.UP_ADMIN, Role.UP_ANALYST, Role.UP_READONLY, Role.UP_FINANCE, Role.UP_CHANNEL);
    private static final List<Role> DOWNSTREAM_ROLES = List.of(
            Role.DN_ADMIN, Role.DN_DATA, Role.DN_INTEGRATOR, Role.DN_READONLY);
    private static final List<Role> PLATFORM_ROLES = List.of(
            Role.OP_OPERATOR, Role.OP_MASTER, Role.OP_QUALITY, Role.OP_FINANCE, Role.OP_AUDITOR, Role.OP_SUPER);

    private static final Map<Feature, Map<Role, Grant>> MATRIX = new EnumMap<>(Feature.class);

    static {
        // 上游厂家端。角色顺序：企业管理员、数据分析员、只读成员、财务、渠道管理员
        row(UP_QUALIFICATION,         O, R, R, R, R);
        row(UP_DEMO_DASHBOARD,        O, O, O, O, O);
        row(UP_DASHBOARD,             O, O, R, X, X);
        row(UP_QUERY,                 O, O, R, X, X);
        row(UP_SAVED_QUERY,           O, O, X, X, X);
        row(UP_PRICE_VIEW,            O, O, R, X, X);
        row(UP_EXPORT,                O, Grant.operate(QUOTA_LIMITED), X, X, X);
        row(UP_EXPORT_QUOTA_APPROVAL, O, X, X, X, X);
        row(UP_POOL_MEMBERS,          O, R, R, X, X);
        row(UP_POOL_ADJUST,           O, X, X, X, X);
        row(UP_DIRECTORY,             O, R, X, R, X);
        row(UP_ORDER_PLACE,           O, X, X, O, X);
        row(UP_ORDER_PAYMENT_INVOICE, O, X, X, O, X);
        row(UP_DEALER_INVITE,         O, X, X, X, O);
        row(UP_MEMBERS,               O, X, X, X, X);

        // 下游经销端。角色顺序：企业管理员、数据管理员、接口对接员、只读成员
        row(DN_WORKBENCH,             O, O, Grant.operate(NO_BUSINESS_FIGURES), R);
        row(DN_AGREEMENT_SIGN,        O, X, X, X);
        row(DN_LISTING_PROFILE,       O, R, X, X);
        row(DN_API_ACCESS,            O, R, O, X);
        row(DN_API_DOCS,              O, O, O, O);
        row(DN_UPLOAD_RULES,          O, O, R, X);
        row(DN_UPLOAD_GRAIN,          O, R, R, X);
        row(DN_SPEC_WRITING,          O, O, R, X);
        row(DN_PRICE_UPLOAD,          O, X, X, X);
        row(DN_DAILY_SUMMARY,         O, O, X, R);
        row(DN_DATA_CHECK,            O, O, X, X);
        row(DN_PRICE_COLUMNS,         Grant.operate(DEFAULT_GRANT), Grant.BY_AUTHORIZATION, X, X);
        row(DN_RECONCILIATION,        O, O, R, X);
        row(DN_LEDGER,                O, R, X, X);
        row(DN_ACCESS_TICKET_GRANT,   O, X, X, X);
        row(DN_PAUSE_EXIT,            O, X, X, X);
        row(DN_BENCHMARK,             O, O, X, R);
        row(DN_REFERRAL_RELATION,     O, X, X, X);
        row(DN_REPORTING_COMPLIANCE,  O, R, X, X);
        row(DN_NO_INVENTORY,          O, X, X, X);
        row(DN_INVITE_SUBDEALER,      O, X, X, X);
        row(DN_MEMBERS,               O, X, X, X);

        // 平台运营后台。角色顺序：运营、主数据管理员、数据质量专员、财务、安全审计员、超级管理员
        row(OP_WORKBENCH,             O, O, O, O, O, O);
        row(OP_ENTERPRISES,           O, X, X, X, X, O);
        row(OP_QUALIFICATION_REVIEW,  O, X, X, X, X, O);
        row(OP_VISIBLE_SCOPE,         O, X, X, X, R, O);
        row(OP_NS_DOWNSTREAM,         O, R, R, X, X, O);
        row(OP_POOLS,                 O, X, X, R, X, O);
        row(OP_MASTER_DATA,           R, O, X, X, X, O);
        row(OP_DATA_QUALITY,          R, X, O, X, X, O);
        row(OP_GRAIN_MONITOR,         O, X, O, X, X, O);
        row(OP_PRIVACY_PARAMS,        R, X, X, X, O, O);
        // 业务方 2026-12-03 12:54 UTC：运营也可以申请下架，复核仍须是安全审计员或超级管理员；申请人本人不能复核
        row(OP_EXPORT_TAKEDOWN,       Grant.operateOnly(APPLY), X, X, X, O, O);
        row(OP_PRICE_CONTROL,         Grant.operateOnly(APPLY), X, Grant.operateOnly(QUARANTINE), X,
                                      Grant.operateOnly(REVIEW), O);
        row(OP_BILLING,               R, X, X, O, X, O);
        row(OP_REFERRAL_REWARDS,      Grant.operateOnly(CONFIGURE, AUDIT), X, X, Grant.operateOnly(PAYOUT_REVIEW),
                                      X, O);
        row(OP_COMPLIANCE_PARAMS,     O, X, X, X, X, O);
        row(OP_AUDIT_LOG,             R, X, X, X, O, O);
        // 超级管理员这一格在 PRD 里是空白：平台任何角色默认都不能打开下游明细，工单由运营和质量专员申请
        row(OP_DETAIL_ACCESS_TICKET,  O, X, O, X, R, X);

        for (Feature feature : Feature.values()) {
            if (!MATRIX.containsKey(feature)) {
                throw new IllegalStateException("权限矩阵里缺少功能 " + feature);
            }
        }
    }

    private RolePermissions() {
    }

    private static void row(Feature feature, Grant... grants) {
        List<Role> roles = rolesOf(feature.side());
        if (grants.length != roles.size()) {
            throw new IllegalStateException(feature + " 这一行应当有 " + roles.size() + " 格");
        }
        Map<Role, Grant> cells = new EnumMap<>(Role.class);
        for (int i = 0; i < grants.length; i++) {
            cells.put(roles.get(i), grants[i]);
        }
        if (MATRIX.put(feature, Collections.unmodifiableMap(cells)) != null) {
            throw new IllegalStateException(feature + " 在权限矩阵里出现了两次");
        }
    }

    /** 某一端的角色，按 PRD 矩阵表头的顺序。 */
    public static List<Role> rolesOf(PortalSide side) {
        return switch (side) {
            case UPSTREAM -> UPSTREAM_ROLES;
            case DOWNSTREAM -> DOWNSTREAM_ROLES;
            case PLATFORM -> PLATFORM_ROLES;
        };
    }

    /** 某一端的功能，按 PRD 矩阵的行序。 */
    public static List<Feature> featuresOf(PortalSide side) {
        return Arrays.stream(Feature.values()).filter(feature -> feature.side() == side).toList();
    }

    /** 矩阵里的一格。角色和功能不在同一端时是空白。 */
    public static Grant grant(Role role, Feature feature) {
        return MATRIX.get(feature).getOrDefault(role, Grant.NONE);
    }

    /** 这些角色里有没有一个够做这件事。多个角色的权限取并集。 */
    public static boolean permits(Collection<Role> roles, Feature feature, AccessLevel level, FeatureAction action) {
        for (Role role : roles) {
            if (grant(role, feature).permits(level, action)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 这些角色对这项功能各自的格子（不含空白的）。业务代码要按附注区别对待时用，
     * 例如工作台接口：只有“不含业务数值”这一种格子的人，不返回业务数值。
     */
    public static List<Grant> grants(Collection<Role> roles, Feature feature) {
        return roles.stream().map(role -> grant(role, feature)).filter(grant -> grant != Grant.NONE).toList();
    }
}
