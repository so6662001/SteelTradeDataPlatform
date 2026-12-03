package com.sdp.common.auth;

import static com.sdp.common.auth.AccessLevel.OPERATE;
import static com.sdp.common.auth.AccessLevel.READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GrantTest {

    @Test
    void 空白什么都不能做() {
        assertThat(Grant.NONE.permits(READ, FeatureAction.ANY)).isFalse();
        assertThat(Grant.NONE.permits(OPERATE, FeatureAction.ANY)).isFalse();
        assertThat(Grant.NONE.canRead()).isFalse();
    }

    @Test
    void 只读能看不能操作() {
        assertThat(Grant.READ.permits(READ, FeatureAction.ANY)).isTrue();
        assertThat(Grant.READ.permits(OPERATE, FeatureAction.ANY)).isFalse();
        assertThat(Grant.READ.permits(OPERATE, FeatureAction.APPLY)).isFalse();
    }

    @Test
    void 可操作的也能看() {
        assertThat(Grant.OPERATE.permits(READ, FeatureAction.ANY)).isTrue();
        assertThat(Grant.OPERATE.permits(OPERATE, FeatureAction.ANY)).isTrue();
        assertThat(Grant.OPERATE.permits(OPERATE, FeatureAction.REVIEW)).isTrue();
    }

    @Test
    void 限定了动作的只能做列出的动作_没有指明动作时不放行() {
        Grant applyOnly = Grant.operateOnly(FeatureAction.APPLY);
        assertThat(applyOnly.permits(READ, FeatureAction.ANY)).isTrue();
        assertThat(applyOnly.permits(OPERATE, FeatureAction.APPLY)).isTrue();
        assertThat(applyOnly.permits(OPERATE, FeatureAction.REVIEW)).isFalse();
        assertThat(applyOnly.permits(OPERATE, FeatureAction.QUARANTINE)).isFalse();
        assertThat(applyOnly.permits(OPERATE, FeatureAction.ANY)).isFalse();
    }

    @Test
    void 带附注的可操作不限制动作() {
        Grant quota = Grant.operate(GrantNote.QUOTA_LIMITED);
        assertThat(quota.permits(OPERATE, FeatureAction.ANY)).isTrue();
        assertThat(quota.note()).isEqualTo(GrantNote.QUOTA_LIMITED);
    }

    @Test
    void 经授权的格子按角色不给权限() {
        assertThat(Grant.BY_AUTHORIZATION.permits(READ, FeatureAction.ANY)).isFalse();
        assertThat(Grant.BY_AUTHORIZATION.permits(OPERATE, FeatureAction.ANY)).isFalse();
        assertThat(Grant.BY_AUTHORIZATION.byAuthorization()).isTrue();
    }

    @Test
    void 限定动作时必须列出具体的动作() {
        assertThatThrownBy(Grant::operateOnly).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Grant.operateOnly(FeatureAction.ANY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Grant.operate(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 价格数据管控_申请隔离处置复核分别只有对应的角色能做() {
        Feature feature = Feature.OP_PRICE_CONTROL;
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.APPLY)).isTrue();
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.REVIEW)).isFalse();
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.QUARANTINE)).isFalse();
        assertThat(permits(Role.OP_QUALITY, feature, FeatureAction.QUARANTINE)).isTrue();
        assertThat(permits(Role.OP_QUALITY, feature, FeatureAction.APPLY)).isFalse();
        assertThat(permits(Role.OP_AUDITOR, feature, FeatureAction.REVIEW)).isTrue();
        assertThat(permits(Role.OP_AUDITOR, feature, FeatureAction.APPLY)).isFalse();
        assertThat(permits(Role.OP_MASTER, feature, FeatureAction.APPLY)).isFalse();
        assertThat(permits(Role.OP_FINANCE, feature, FeatureAction.REVIEW)).isFalse();
        for (FeatureAction action : FeatureAction.values()) {
            assertThat(permits(Role.OP_SUPER, feature, action)).as("超级管理员 %s", action).isTrue();
        }
        // 没有指明动作的“可操作”只有不带限定的角色能过
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.ANY)).isFalse();
        assertThat(permits(Role.OP_AUDITOR, feature, FeatureAction.ANY)).isFalse();
    }

    @Test
    void 导出文件下架_运营只能申请_复核只有安全审计员和超级管理员_运营对防反推参数仍只读() {
        Feature feature = Feature.OP_EXPORT_TAKEDOWN;
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.APPLY)).isTrue();
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.REVIEW)).isFalse();
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.ANY)).isFalse();
        for (Role reviewer : List.of(Role.OP_AUDITOR, Role.OP_SUPER)) {
            assertThat(permits(reviewer, feature, FeatureAction.APPLY)).as("%s 申请", reviewer).isTrue();
            assertThat(permits(reviewer, feature, FeatureAction.REVIEW)).as("%s 复核", reviewer).isTrue();
        }
        for (Role other : List.of(Role.OP_MASTER, Role.OP_QUALITY, Role.OP_FINANCE)) {
            assertThat(RolePermissions.permits(Set.of(other), feature, READ, FeatureAction.ANY)).as("%s", other)
                    .isFalse();
        }
        // 这一行是单列的，没有动“防反推参数”那一行：运营仍然只读
        assertThat(RolePermissions.permits(Set.of(Role.OP_OPERATOR), Feature.OP_PRIVACY_PARAMS, READ,
                FeatureAction.ANY)).isTrue();
        for (FeatureAction action : FeatureAction.values()) {
            assertThat(permits(Role.OP_OPERATOR, Feature.OP_PRIVACY_PARAMS, action)).as("运营 %s", action)
                    .isFalse();
        }
    }

    @Test
    void 带动奖励规则_配置审核和发放复核由不同角色完成() {
        Feature feature = Feature.OP_REFERRAL_REWARDS;
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.CONFIGURE)).isTrue();
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.AUDIT)).isTrue();
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.PAYOUT_REVIEW)).isFalse();
        assertThat(permits(Role.OP_FINANCE, feature, FeatureAction.PAYOUT_REVIEW)).isTrue();
        assertThat(permits(Role.OP_FINANCE, feature, FeatureAction.CONFIGURE)).isFalse();
        assertThat(permits(Role.OP_FINANCE, feature, FeatureAction.AUDIT)).isFalse();
    }

    @Test
    void 明细访问工单_超级管理员不能申请_安全审计员只能看() {
        Feature feature = Feature.OP_DETAIL_ACCESS_TICKET;
        assertThat(RolePermissions.grant(Role.OP_SUPER, feature)).isSameAs(Grant.NONE);
        assertThat(permits(Role.OP_OPERATOR, feature, FeatureAction.ANY)).isTrue();
        assertThat(permits(Role.OP_QUALITY, feature, FeatureAction.ANY)).isTrue();
        assertThat(RolePermissions.permits(Set.of(Role.OP_AUDITOR), feature, READ, FeatureAction.ANY)).isTrue();
        assertThat(permits(Role.OP_AUDITOR, feature, FeatureAction.ANY)).isFalse();
    }

    @Test
    void 查看价格与金额列_默认只有企业管理员有_数据管理员要另外授权() {
        Feature feature = Feature.DN_PRICE_COLUMNS;
        assertThat(RolePermissions.permits(Set.of(Role.DN_ADMIN), feature, READ, FeatureAction.ANY)).isTrue();
        assertThat(RolePermissions.grant(Role.DN_ADMIN, feature).note()).isEqualTo(GrantNote.DEFAULT_GRANT);
        assertThat(RolePermissions.permits(Set.of(Role.DN_DATA), feature, READ, FeatureAction.ANY)).isFalse();
        assertThat(RolePermissions.grant(Role.DN_DATA, feature).byAuthorization()).isTrue();
        assertThat(RolePermissions.permits(Set.of(Role.DN_INTEGRATOR, Role.DN_READONLY), feature, READ,
                FeatureAction.ANY)).isFalse();
    }

    @Test
    void 多个角色的权限取并集_没有角色什么都没有() {
        Feature feature = Feature.UP_ORDER_PLACE;
        assertThat(RolePermissions.permits(Set.of(Role.UP_ANALYST), feature, OPERATE, FeatureAction.ANY)).isFalse();
        assertThat(RolePermissions.permits(Set.of(Role.UP_ANALYST, Role.UP_FINANCE), feature, OPERATE,
                FeatureAction.ANY)).isTrue();
        for (Feature each : Feature.values()) {
            assertThat(RolePermissions.permits(Set.of(), each, READ, FeatureAction.ANY)).isFalse();
        }
    }

    @Test
    void 附注能查出来_工作台对接口对接员不含业务数值() {
        List<Grant> grants = RolePermissions.grants(Set.of(Role.DN_INTEGRATOR), Feature.DN_WORKBENCH);
        assertThat(grants).hasSize(1);
        assertThat(grants.get(0).note()).isEqualTo(GrantNote.NO_BUSINESS_FIGURES);
        assertThat(RolePermissions.grants(Set.of(Role.DN_INTEGRATOR), Feature.DN_MEMBERS)).isEmpty();
        assertThat(RolePermissions.grant(Role.UP_ANALYST, Feature.UP_EXPORT).note())
                .isEqualTo(GrantNote.QUOTA_LIMITED);
    }

    private static boolean permits(Role role, Feature feature, FeatureAction action) {
        return RolePermissions.permits(Set.of(role), feature, OPERATE, action);
    }
}
