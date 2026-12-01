package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.DOWNSTREAM_ADMIN;
import static com.sdp.params.ParamTestKit.FINANCE;
import static com.sdp.params.ParamTestKit.MASTER;
import static com.sdp.params.ParamTestKit.OPERATOR;
import static com.sdp.params.ParamTestKit.QUALITY;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.UPSTREAM_ADMIN;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.Role;
import com.sdp.common.auth.RolePermissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamGroup;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.paging.KeysetPage;
import com.sdp.params.ParamChangeService.Scope;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.ParamViews.ObjectView;
import com.sdp.params.ParamViews.ParamItemView;
import com.sdp.params.ParamViews.ParamListView;
import com.sdp.params.ParamViews.TypeView;
import com.sdp.params.ParamViews.VersionView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 查询：谁看得到什么，待我复核、我提交的，分页，现行值和历史版本。 */
class ParamQueryTest {

    private static final Map<CurrentUser, Role> PLATFORM_USERS = Map.of(OPERATOR, Role.OP_OPERATOR, MASTER,
            Role.OP_MASTER, QUALITY, Role.OP_QUALITY, FINANCE, Role.OP_FINANCE, AUDITOR, Role.OP_AUDITOR, SUPER,
            Role.OP_SUPER);

    /** 拿“把 k 调大”当例子的用例很多：最小回补批量先放到 10，给 k 留出余地（见 withBackfillBatchHeadroom 的说明）。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();

    private long submit(CurrentUser user, String code, String value) {
        return kit.as(user, () -> kit.service.submit(kit.platformNow(code, value))).change().changeId();
    }

    private List<Long> ids(KeysetPage<ChangeView> page) {
        return page.items().stream().map(view -> view.change().changeId()).toList();
    }

    private KeysetPage<ChangeView> list(CurrentUser user, Scope scope) {
        return kit.as(user, () -> kit.service.list(scope, null, null, null, null, 50));
    }

    // ---------------------------------------------------------------- 参数列表

    @Test
    void 参数列表_每个角色只看得到矩阵里自己能查看的参数_能不能改也按矩阵() {
        // 这一条看的是“什么都没改过”时每个参数都在用默认值，所以用一套不放回补批量余地的
        ParamTestKit kit = new ParamTestKit();
        int visibleCells = 0;
        for (Map.Entry<CurrentUser, Role> entry : PLATFORM_USERS.entrySet()) {
            Role role = entry.getValue();
            List<ParamDefinition> expected = PlatformParams.all().stream().filter(definition -> RolePermissions
                    .permits(List.of(role), definition.feature(), AccessLevel.READ, FeatureAction.ANY)).toList();
            if (expected.isEmpty()) {
                kit.rejected(entry.getKey(), () -> kit.service.params(null), CommonErrorCode.FORBIDDEN);
                continue;
            }
            ParamListView view = kit.as(entry.getKey(), () -> kit.service.params(null));
            assertThat(view.items()).as(role.name()).extracting(ParamItemView::definition)
                    .containsExactlyElementsOf(expected);
            for (ParamItemView item : view.items()) {
                assertThat(item.canSubmit()).as(role + " 改 " + item.definition().code()).isEqualTo(RolePermissions
                        .permits(List.of(role), item.definition().feature(), AccessLevel.OPERATE, FeatureAction.ANY));
                assertThat(item.usingDefault()).isTrue();
                assertThat(item.value()).isEqualTo(item.definition().defaultValue());
                assertThat(item.versionNo()).isZero();
                assertThat(item.inFlight()).isNull();
                visibleCells++;
            }
        }
        assertThat(visibleCells).isGreaterThan(PlatformParams.all().size());
        // 超级管理员全部看得到
        assertThat(kit.as(SUPER, () -> kit.service.params(null)).items()).hasSize(PlatformParams.all().size());
    }

    @Test
    void 参数列表_按分组看_没有权限的分组报没有权限_不是空列表() {
        ParamListView disclosure = kit.as(AUDITOR, () -> kit.service.params(ParamGroup.DISCLOSURE));
        assertThat(disclosure.items()).extracting(item -> item.definition().code())
                .containsExactlyElementsOf(PlatformParams.ofGroup(ParamGroup.DISCLOSURE).stream()
                        .map(ParamDefinition::code).toList());
        // 安全审计员在矩阵里看不到“报送与达标参数”
        kit.rejected(AUDITOR, () -> kit.service.params(ParamGroup.COMPLIANCE), CommonErrorCode.FORBIDDEN);
        // 运营对披露参数只读：看得到，不能改
        assertThat(kit.as(OPERATOR, () -> kit.service.params(ParamGroup.DISCLOSURE)).items())
                .isNotEmpty().allSatisfy(item -> assertThat(item.canSubmit()).isFalse());
    }

    @Test
    void 参数列表_带着此刻生效的值和在途的变更_没生效的值不当成现行值() {
        // 生效表里本来就有一条（最小回补批量的余地），所以拿提交前的修订号来比，不拿 0 比
        int revisionBefore = kit.as(SUPER, () -> kit.service.params(null)).revision();
        long id = kit.as(AUDITOR, () -> kit.service.submit(kit.platform("disclosure.k", "6", kit.now().plusDays(2),
                0))).change().changeId();
        ParamItemView before = item(kit.as(SUPER, () -> kit.service.params(ParamGroup.DISCLOSURE)), "disclosure.k");
        assertThat(before.value()).isEqualTo("5");
        assertThat(before.inFlight().change().changeId()).isEqualTo(id);
        assertThat(before.inFlight().canApprove()).isTrue();
        assertThat(kit.as(SUPER, () -> kit.service.params(null)).revision()).isEqualTo(revisionBefore);
        // 提交人自己看：不能复核，可以撤回
        ParamItemView mine = item(kit.as(AUDITOR, () -> kit.service.params(ParamGroup.DISCLOSURE)), "disclosure.k");
        assertThat(mine.inFlight().submittedByMe()).isTrue();
        assertThat(mine.inFlight().canApprove()).isFalse();
        assertThat(mine.inFlight().canWithdraw()).isTrue();

        kit.as(SUPER, () -> kit.service.approve(id, null));
        assertThat(item(kit.as(SUPER, () -> kit.service.params(null)), "disclosure.k").value()).isEqualTo("5");
        kit.clock.set(kit.now().plusDays(2));
        kit.activator.activateDue();

        ParamListView after = kit.as(SUPER, () -> kit.service.params(null));
        ParamItemView k = item(after, "disclosure.k");
        assertThat(k.value()).isEqualTo("6");
        assertThat(k.versionNo()).isEqualTo(1);
        assertThat(k.usingDefault()).isFalse();
        assertThat(k.effectiveFrom()).isEqualTo(kit.now());
        assertThat(k.inFlight()).isNull();
        assertThat(after.revision()).isEqualTo(revisionBefore + 1);
    }

    @Test
    void 参数列表_库里的值按现在的定义读不懂_原样列出来并标明_不拿默认值顶替() {
        kit.effective.platform().put(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.k", 3, "abc",
                kit.now(), 1L), kit.now());
        ParamItemView k = item(kit.as(SUPER, () -> kit.service.params(null)), "disclosure.k");
        assertThat(k.readable()).isFalse();
        assertThat(k.value()).isEqualTo("abc");
        assertThat(k.versionNo()).isEqualTo(3);
        assertThat(k.usingDefault()).isFalse();
    }

    private static ParamItemView item(ParamListView view, String code) {
        return view.items().stream().filter(item -> item.definition().code().equals(code)).findFirst().orElseThrow();
    }

    // ---------------------------------------------------------------- 变更类型

    @Test
    void 变更类型_只列当前的人看得到的_能不能提交和复核按权限() {
        List<TypeView> forSuper = kit.as(SUPER, () -> kit.service.types());
        assertThat(forSuper).extracting(TypeView::code)
                .containsExactly(PlatformParams.CHANGE_TYPE, ParamTestKit.GateRule.CODE);
        assertThat(forSuper).allSatisfy(type -> {
            assertThat(type.canSubmit()).isTrue();
            assertThat(type.canReview()).isTrue();
        });
        assertThat(forSuper.get(0).keyValue()).isTrue();
        assertThat(forSuper.get(1).keyValue()).isFalse();

        // 运营：测试用的规则只有“申请”这个动作，能提交不能复核
        TypeView gateForOperator = kit.as(OPERATOR, () -> kit.service.types()).stream()
                .filter(type -> type.code().equals(ParamTestKit.GateRule.CODE)).findFirst().orElseThrow();
        assertThat(gateForOperator.canSubmit()).isTrue();
        assertThat(gateForOperator.canReview()).isFalse();
        // 安全审计员：只有“复核”
        TypeView gateForAuditor = kit.as(AUDITOR, () -> kit.service.types()).stream()
                .filter(type -> type.code().equals(ParamTestKit.GateRule.CODE)).findFirst().orElseThrow();
        assertThat(gateForAuditor.canSubmit()).isFalse();
        assertThat(gateForAuditor.canReview()).isTrue();
        // 主数据管理员、财务：平台参数里有归自己管的，测试用的规则（价格披露管控）在矩阵里看不到
        assertThat(kit.as(MASTER, () -> kit.service.types())).extracting(TypeView::code)
                .containsExactly(PlatformParams.CHANGE_TYPE);
        assertThat(kit.as(FINANCE, () -> kit.service.types())).extracting(TypeView::code)
                .containsExactly(PlatformParams.CHANGE_TYPE);
    }

    // ---------------------------------------------------------------- 变更记录

    @Test
    void 变更记录_新的在前_只有对象归自己看得到的功能管的才列出来() {
        long k = submit(AUDITOR, "disclosure.k", "6");
        long days = submit(OPERATOR, "compliance.timelinessThreshold", "82");
        long rows = submit(QUALITY, "ingest.batchMaxRows", "4000");
        long gate = kit.as(OPERATOR, () -> kit.service.submit(kit.gateRule("{}"))).change().changeId();

        assertThat(ids(list(SUPER, Scope.ALL))).containsExactly(gate, rows, days, k);
        // 运营：披露参数只读也看得到；数据质量只读也看得到
        assertThat(ids(list(OPERATOR, Scope.ALL))).containsExactly(gate, rows, days, k);
        // 安全审计员：看不到达标参数和数据质量参数
        assertThat(ids(list(AUDITOR, Scope.ALL))).containsExactly(gate, k);
        // 数据质量专员：看得到自己那组和测试用的规则
        assertThat(ids(list(QUALITY, Scope.ALL))).containsExactly(gate, rows);
        assertThat(ids(list(MASTER, Scope.ALL))).isEmpty();
        // null 当成全部
        assertThat(ids(list(SUPER, null))).hasSize(4);
    }

    @Test
    void 待我复核_只有待复核的_不是我提交的_我有复核权限的() {
        long k = submit(AUDITOR, "disclosure.k", "6");
        long nMin = submit(SUPER, "disclosure.nMin", "25");
        long days = submit(OPERATOR, "compliance.timelinessThreshold", "82");
        long gate = kit.as(OPERATOR, () -> kit.service.submit(kit.gateRule("{}"))).change().changeId();
        long done = submit(AUDITOR, "price.kPrice", "9");
        kit.as(SUPER, () -> kit.service.reject(done, "不同意"));

        // 超级管理员：自己提交的 N_min 不在里面，驳回了的也不在
        assertThat(ids(list(SUPER, Scope.TO_REVIEW))).containsExactly(gate, days, k);
        // 安全审计员：自己提交的 k 不在，达标参数没有权限；N_min 和测试用的规则在
        assertThat(ids(list(AUDITOR, Scope.TO_REVIEW))).containsExactly(gate, nMin);
        // 另一个安全审计员：k 也在
        assertThat(ids(list(AUDITOR_2, Scope.TO_REVIEW))).containsExactly(gate, nMin, k);
        // 运营：披露参数只读、测试用的规则只有“申请”，达标参数是自己提交的——没有可复核的
        assertThat(ids(list(OPERATOR, Scope.TO_REVIEW))).isEmpty();
        assertThat(list(AUDITOR_2, Scope.TO_REVIEW).items()).allSatisfy(view -> {
            assertThat(view.canApprove()).isTrue();
            assertThat(view.submittedByMe()).isFalse();
        });
        // “待我复核”加上别的状态：没有
        assertThat(kit.as(SUPER, () -> kit.service.list(Scope.TO_REVIEW, null, null, ParamChangeStatus.REJECTED,
                null, 50)).items()).isEmpty();
    }

    @Test
    void 我提交的_各种状态都在() {
        long k = submit(AUDITOR, "disclosure.k", "6");
        long kPrice = submit(AUDITOR, "price.kPrice", "9");
        submit(SUPER, "disclosure.nMin", "25");
        kit.as(SUPER, () -> kit.service.reject(kPrice, "不同意"));

        KeysetPage<ChangeView> mine = list(AUDITOR, Scope.MINE);
        assertThat(ids(mine)).containsExactly(kPrice, k);
        assertThat(mine.items()).allSatisfy(view -> assertThat(view.submittedByMe()).isTrue());
        assertThat(mine.items().get(0).change().status()).isEqualTo(ParamChangeStatus.REJECTED);
        assertThat(mine.items().get(1).canWithdraw()).isTrue();
    }

    @Test
    void 变更记录_按类型_对象_状态筛选() {
        long k1 = submit(AUDITOR, "disclosure.k", "6");
        kit.as(SUPER, () -> kit.service.reject(k1, "不同意"));
        long k2 = submit(AUDITOR, "disclosure.k", "7");
        long nMin = submit(AUDITOR, "disclosure.nMin", "25");
        long gate = kit.as(OPERATOR, () -> kit.service.submit(kit.gateRule("{}"))).change().changeId();

        assertThat(ids(kit.as(SUPER, () -> kit.service.list(Scope.ALL, PlatformParams.CHANGE_TYPE, null, null, null,
                50)))).containsExactly(nMin, k2, k1);
        assertThat(ids(kit.as(SUPER, () -> kit.service.list(Scope.ALL, PlatformParams.CHANGE_TYPE, "disclosure.k",
                null, null, 50)))).containsExactly(k2, k1);
        assertThat(ids(kit.as(SUPER, () -> kit.service.list(Scope.ALL, null, null, ParamChangeStatus.IN_REVIEW, null,
                50)))).containsExactly(gate, nMin, k2);
        assertThat(ids(kit.as(SUPER, () -> kit.service.list(Scope.ALL, ParamTestKit.GateRule.CODE, "default",
                ParamChangeStatus.IN_REVIEW, null, 50)))).containsExactly(gate);

        kit.rejected(SUPER, () -> kit.service.list(Scope.ALL, null, "disclosure.k", null, null, 50),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
        kit.rejected(SUPER, () -> kit.service.list(Scope.ALL, "NO_SUCH_TYPE", null, null, null, 50),
                ParamErrorCode.UNKNOWN_OBJECT);
        kit.rejected(SUPER, () -> kit.service.list(Scope.ALL, null, null, null, null, 0),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        kit.rejected(SUPER, () -> kit.service.list(Scope.ALL, null, null, null, null, 101),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        kit.rejected(SUPER, () -> kit.service.list(Scope.ALL, null, null, null, "不是游标", 50),
                CommonErrorCode.INVALID_FIELD_FORMAT);
        // 指定了一个自己完全看不到的类型：没有权限
        kit.rejected(MASTER, () -> kit.service.list(Scope.ALL, ParamTestKit.GateRule.CODE, null, null, null, 50),
                CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 分页_一页一页翻下去不漏不重_中间夹着看不到的行也一样() {
        // 安全审计员看得到披露参数的变更，看不到达标参数的；两种交替着提交
        List<Long> visible = new ArrayList<>();
        List<ParamDefinition> disclosure = PlatformParams.ofGroup(ParamGroup.DISCLOSURE);
        // 只有一个选项的参数改不了，跳过
        List<ParamDefinition> compliance = PlatformParams.ofGroup(ParamGroup.COMPLIANCE).stream()
                .filter(definition -> ParamSubmitTest.anotherValue(definition) != null).toList();
        for (int i = 0; i < 7; i++) {
            ParamDefinition seen = disclosure.get(i);
            // 披露参数里放宽的、说不清方向的要提前公告，统一按 30 天后生效、公告 7 天提交
            visible.add(0, kit.as(SUPER, () -> kit.service.submit(kit.platform(seen.code(),
                    ParamSubmitTest.anotherValue(seen), kit.now().plusDays(30), 7))).change().changeId());
            ParamDefinition hidden = compliance.get(i);
            kit.as(SUPER, () -> kit.service.submit(kit.platformNow(hidden.code(),
                    ParamSubmitTest.anotherValue(hidden))));
        }
        assertThat(visible).hasSize(7);

        for (int pageSize : List.of(1, 2, 3, 7, 50)) {
            List<Long> collected = new ArrayList<>();
            String cursor = null;
            int pages = 0;
            do {
                String from = cursor;
                KeysetPage<ChangeView> page = kit.as(AUDITOR, () -> kit.service.list(Scope.ALL, null, null, null,
                        from, pageSize));
                assertThat(page.items().size()).isLessThanOrEqualTo(pageSize);
                collected.addAll(ids(page));
                cursor = page.nextCursor();
                pages++;
            } while (cursor != null && pages < 50);
            assertThat(collected).as("每页 " + pageSize + " 条").containsExactlyElementsOf(visible);
        }
    }

    // ---------------------------------------------------------------- 一条变更、一个对象、历史版本

    @Test
    void 看一条变更_看一个对象_看历史版本_都要有这个对象的查看权限() {
        long id = submit(AUDITOR, "disclosure.k", "6");
        // 财务、主数据、数据质量在矩阵里看不到“防反推参数”
        for (CurrentUser user : List.of(FINANCE, MASTER, QUALITY)) {
            kit.rejected(user, () -> kit.service.get(id), CommonErrorCode.FORBIDDEN);
            kit.rejected(user, () -> kit.service.object(PlatformParams.CHANGE_TYPE, "disclosure.k"),
                    CommonErrorCode.FORBIDDEN);
            kit.rejected(user, () -> kit.service.versions(PlatformParams.CHANGE_TYPE, "disclosure.k"),
                    CommonErrorCode.FORBIDDEN);
        }
        // 另外两端的人一律不行
        for (CurrentUser user : List.of(UPSTREAM_ADMIN, DOWNSTREAM_ADMIN)) {
            kit.rejected(user, () -> kit.service.get(id), CommonErrorCode.FORBIDDEN);
            kit.rejected(user, () -> kit.service.params(null), CommonErrorCode.FORBIDDEN);
            kit.rejected(user, () -> kit.service.types(), CommonErrorCode.FORBIDDEN);
            kit.rejected(user, () -> kit.service.list(Scope.ALL, null, null, null, null, 50),
                    CommonErrorCode.FORBIDDEN);
            kit.rejected(user, () -> kit.service.object(PlatformParams.CHANGE_TYPE, "disclosure.k"),
                    CommonErrorCode.FORBIDDEN);
            kit.rejected(user, () -> kit.service.versions(PlatformParams.CHANGE_TYPE, "disclosure.k"),
                    CommonErrorCode.FORBIDDEN);
        }
        // 运营只读：看得到，什么都不能做
        ChangeView forOperator = kit.as(OPERATOR, () -> kit.service.get(id));
        assertThat(forOperator.canApprove()).isFalse();
        assertThat(forOperator.canWithdraw()).isFalse();
        assertThat(forOperator.canCancel()).isFalse();
        assertThat(forOperator.typeLabel()).isEqualTo("平台参数");
    }

    @Test
    void 看一个对象_此刻生效的内容和在途的变更() {
        ObjectView fresh = kit.as(SUPER, () -> kit.service.object(PlatformParams.CHANGE_TYPE, "disclosure.k"));
        assertThat(fresh.value()).isEqualTo("5");
        assertThat(fresh.versionNo()).isZero();
        assertThat(fresh.effectiveFrom()).isNull();
        assertThat(fresh.inFlight()).isNull();
        assertThat(fresh.objectName()).isEqualTo("单元格最小贡献企业数");

        long id = submit(AUDITOR, "disclosure.k", "6");
        ObjectView pending = kit.as(SUPER, () -> kit.service.object(PlatformParams.CHANGE_TYPE, "disclosure.k"));
        assertThat(pending.value()).isEqualTo("5");
        assertThat(pending.inFlight().change().changeId()).isEqualTo(id);

        kit.as(SUPER, () -> kit.service.approve(id, null));
        ObjectView after = kit.as(SUPER, () -> kit.service.object(PlatformParams.CHANGE_TYPE, "disclosure.k"));
        assertThat(after.value()).isEqualTo("6");
        assertThat(after.versionNo()).isEqualTo(1);
        assertThat(after.effectiveFrom()).isEqualTo(kit.now());
        assertThat(after.inFlight()).isNull();

        // 规则型：从来没有生效过又没有默认内容
        ObjectView rule = kit.as(SUPER, () -> kit.service.object(ParamTestKit.GateRule.CODE, "default"));
        assertThat(rule.value()).isNull();
        assertThat(rule.valueLabel()).isNull();
        assertThat(rule.versionNo()).isZero();

        kit.rejected(SUPER, () -> kit.service.object(PlatformParams.CHANGE_TYPE, "no.such.param"),
                ParamErrorCode.UNKNOWN_OBJECT);
        kit.rejected(SUPER, () -> kit.service.object("NO_SUCH_TYPE", "x"), ParamErrorCode.UNKNOWN_OBJECT);
        kit.rejected(SUPER, () -> kit.service.object(PlatformParams.CHANGE_TYPE, " "),
                CommonErrorCode.REQUIRED_FIELD_MISSING);
    }

    @Test
    void 历史版本_只有生效过的_新的在前_带着是谁提交谁复核的() {
        long first = submit(AUDITOR, "disclosure.k", "6");
        kit.as(SUPER, () -> kit.service.approve(first, "同意"));
        kit.clock.set(kit.now().plusHours(1));
        long rejected = submit(AUDITOR, "disclosure.k", "8");
        kit.as(SUPER, () -> kit.service.reject(rejected, "太高"));
        long second = submit(SUPER, "disclosure.k", "7");
        kit.as(AUDITOR, () -> kit.service.approve(second, null));
        // 还有一条待复核的：不算版本
        submit(AUDITOR, "disclosure.k", "8");

        List<VersionView> versions = kit.as(OPERATOR,
                () -> kit.service.versions(PlatformParams.CHANGE_TYPE, "disclosure.k"));
        assertThat(versions).extracting(version -> version.change().changeId()).containsExactly(second, first);
        assertThat(versions).extracting(version -> version.change().versionNo()).containsExactly(2, 1);
        assertThat(versions).extracting(version -> version.change().status())
                .containsExactly(ParamChangeStatus.EFFECTIVE, ParamChangeStatus.SUPERSEDED);
        assertThat(versions.get(0).change().submitter().id()).isEqualTo(SUPER.userId());
        assertThat(versions.get(0).change().reviewer().id()).isEqualTo(AUDITOR.userId());
        assertThat(versions.get(1).change().reviewComment()).isEqualTo("同意");
        assertThat(versions.get(1).valueLabel()).isEqualTo(PlatformParams.DISCLOSURE_K.label("6"));

        assertThat(kit.as(SUPER, () -> kit.service.versions(PlatformParams.CHANGE_TYPE, "disclosure.nMin"))).isEmpty();
        kit.rejected(SUPER, () -> kit.service.versions(PlatformParams.CHANGE_TYPE, "no.such.param"),
                ParamErrorCode.UNKNOWN_OBJECT);
    }
}
