package com.sdp.enterprise.qualification;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.qualification.QualificationFixture.FIRST_REVIEWER;
import static com.sdp.enterprise.qualification.QualificationFixture.NS;
import static com.sdp.enterprise.qualification.QualificationFixture.PIPE;
import static com.sdp.enterprise.qualification.QualificationFixture.SECOND_REVIEWER;
import static com.sdp.enterprise.qualification.QualificationFixture.STEEL;
import static com.sdp.enterprise.qualification.QualificationFixture.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.auth.Role;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationScopeQueries.QualifiedEnterprises;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.CategoryStat;
import com.sdp.enterprise.qualification.QualificationOpsViews.GrantedBuyers;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListScope;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationOverview;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationStats;
import com.sdp.enterprise.qualification.QualificationOpsViews.RejectReason;
import com.sdp.ports.certification.CertificationStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 运营的列表、材料清单配置、统计，和给别的模块的只读入口，连真的 TiDB（it_qual_ops_ 临时表）。
 */
class QualificationOpsIT {

    private static QualificationItDb db;
    private QualificationFixture fx;

    @BeforeAll
    static void createTables() {
        db = QualificationItDb.create("it_qual_ops_");
    }

    @AfterAll
    static void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        db.seedItems();
        fx = new QualificationFixture(db);
    }

    // ---------------------------------------------------------------- 申请列表

    @Test
    void 申请列表_按状态看_最近提交的在前_能翻页_翻完不重不漏() {
        List<Long> submitted = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            long ent = fx.newCertified();
            submitted.add(fx.submit(ent, i % 2 == 0 ? STEEL : NS).application().application().applicationId());
            fx.clock.advance(Duration.ofMinutes(10));
        }
        // 第一份初审通过了，不在待初审里
        fx.firstPass(submitted.get(0));

        List<Long> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String at = cursor;
            KeysetPage<ApplicationListItem> page = call(operator(FIRST_REVIEWER),
                    () -> fx.reviews.page(ApplicationStatus.PENDING_FIRST, null, null, null, at, 4));
            page.items().forEach(item -> seen.add(item.view().application().applicationId()));
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);
        assertThat(pages).isEqualTo(2);
        List<Long> expected = new ArrayList<>(submitted.subList(1, 7));
        java.util.Collections.reverse(expected);
        assertThat(seen).containsExactlyElementsOf(expected);

        KeysetPage<ApplicationListItem> second = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.page(ApplicationStatus.PENDING_SECOND, null, null, null, null, 20));
        assertThat(second.items()).hasSize(1);
        assertThat(second.nextCursor()).isNull();
        ApplicationListItem item = second.items().get(0);
        assertThat(item.view().categories()).hasSize(1);
        assertThat(item.view().brands()).hasSize(1);
        assertThat(item.catalog()).containsKey(STEEL);
        assertThat(item.hints()).contains("申报了 1 家集团关联企业，须核对");
    }

    @Test
    void 申请列表_不分状态_按类型钢材非钢材企业名称筛选() {
        long steel = fx.newCertified();
        long nonSteel = fx.newCertified();
        long both = fx.newCertified();
        fx.submit(steel, STEEL);
        fx.submit(nonSteel, NS);
        fx.submit(both, STEEL, NS);
        // 一家已通过的进了提醒期提交到期复核
        long renewed = fx.approved(PIPE);
        fx.clock.advance(Duration.ofDays(340));
        fx.submit(renewed, PIPE);

        assertThat(ids(null, null, null, null)).hasSize(5);
        assertThat(ids(null, ApplicationType.RENEWAL, null, null)).hasSize(1);
        assertThat(ids(null, ApplicationType.FIRST, null, null)).hasSize(4);
        assertThat(ids(null, null, true, null)).hasSize(4);
        assertThat(ids(null, null, false, null)).hasSize(2);
        assertThat(ids(null, null, null, "企业" + nonSteel)).hasSize(1);
        assertThat(ids(null, null, null, "没有这家")).isEmpty();
        // 名称里的百分号、下划线按字面找
        assertThat(ids(null, null, null, "%")).isEmpty();
        assertThat(ids(null, null, null, "_")).isEmpty();
        assertThat(ids(ApplicationStatus.PENDING_FIRST, ApplicationType.RENEWAL, true, "测试企业")).hasSize(1);
        assertThat(ids(ApplicationStatus.APPROVED, null, null, null)).hasSize(1);
        // 不分状态的也能翻页
        KeysetPage<ApplicationListItem> first = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.page(null, null, null, null, null, 2));
        assertThat(first.items()).hasSize(2);
        KeysetPage<ApplicationListItem> rest = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.page(null, null, null, null, first.nextCursor(), 10));
        assertThat(rest.items()).hasSize(3);
        assertThat(rest.nextCursor()).isNull();
    }

    // ---------------------------------------------------------------- 到期复核与资格状态

    @Test
    void 资格列表_快到期的最早到期的在前_带复核信号和在审的到期复核_各状态分开看() {
        long far = fx.approved(STEEL);
        long near = approvedFor(NS, 40);
        long nearer = approvedFor(STEEL, 20);
        long suspended = fx.approved(STEEL);
        long revoked = fx.approved(STEEL);
        long suspendedId = fx.qualification(suspended).qualificationId();
        long revokedId = fx.qualification(revoked).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(suspendedId, SuspendReason.OTHER, "核查"));
        as(operator(FIRST_REVIEWER), () -> fx.reviews.proposeRevoke(revokedId, SuspendReason.OTHER, "核查"));
        long renewal = fx.submit(nearer, STEEL).application().application().applicationId();

        KeysetPage<QualificationListItem> expiring = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.pageQualifications(QualificationListScope.EXPIRING, null, 1));
        assertThat(expiring.items()).hasSize(1);
        QualificationListItem first = expiring.items().get(0);
        assertThat(first.qualification().enterpriseId()).isEqualTo(nearer);
        assertThat(first.remainingDays()).isEqualTo(20);
        assertThat(first.signals()).containsExactly("有效期还有 20 天");
        assertThat(first.openRenewal().applicationId()).isEqualTo(renewal);
        assertThat(first.categories()).hasSize(1);
        assertThat(first.catalog()).containsKey(STEEL);
        KeysetPage<QualificationListItem> next = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.pageQualifications(QualificationListScope.EXPIRING, expiring.nextCursor(), 5));
        assertThat(next.items()).extracting(item -> item.qualification().enterpriseId()).containsExactly(near);
        assertThat(next.items().get(0).openRenewal()).isNull();
        assertThat(next.nextCursor()).isNull();

        assertThat(scope(QualificationListScope.GRANTED)).containsExactlyInAnyOrder(far, near, nearer, suspended,
                revoked);
        assertThat(scope(QualificationListScope.SUSPENDED)).containsExactly(suspended);
        assertThat(scope(QualificationListScope.EXPIRED)).isEmpty();
        assertThat(scope(QualificationListScope.REVOKED)).isEmpty();
        // 有人提出了撤销：列表里有信号
        KeysetPage<QualificationListItem> granted = call(operator(SECOND_REVIEWER),
                () -> fx.reviews.pageQualifications(QualificationListScope.GRANTED, null, 20));
        assertThat(granted.items()).filteredOn(item -> item.qualification().enterpriseId() == revoked)
                .allMatch(item -> item.signals().stream().anyMatch(signal -> signal.contains("提出撤销")));

        as(operator(SECOND_REVIEWER), () -> fx.reviews.decideRevoke(revokedId, true, null));
        fx.clock.advance(Duration.ofDays(25));
        fx.expiry.runOnce();
        assertThat(scope(QualificationListScope.REVOKED)).containsExactly(revoked);
        assertThat(scope(QualificationListScope.EXPIRED)).containsExactly(nearer);
        // 还在审的不在“取得过资格的”里
        long pending = fx.newCertified();
        fx.submit(pending, STEEL);
        assertThat(scope(QualificationListScope.GRANTED)).doesNotContain(pending);
    }

    // ---------------------------------------------------------------- 材料清单配置

    @Test
    void 材料清单_增加编辑停用_留痕_提交申请时按改过的清单要求() {
        List<MaterialItem> initial = call(operator(FIRST_REVIEWER), fx.checklist::list);
        assertThat(initial).hasSize(8);
        assertThat(initial).extracting(MaterialItem::sortNo).isSorted();

        MaterialItem added = call(operator(FIRST_REVIEWER), () -> fx.checklist.add(new MaterialItemDraft(
                MaterialScope.ALL, " 安全生产许可证 ", "在有效期内", MaterialRequirement.REQUIRED, "用不上的组名", null,
                null)));
        assertThat(added.name()).isEqualTo("安全生产许可证");
        assertThat(added.groupName()).isNull();
        assertThat(added.enabled()).isTrue();
        assertThat(added.sortNo()).isEqualTo(90);
        assertThat(added.rowVersion()).isEqualTo(1);
        assertThat(fx.audit.of(AuditAction.QUALIFICATION_CHECKLIST_CHANGE)).isNotEmpty();

        // 多了一项必传的：原来齐全的申报现在不齐
        long ent = fx.newCertified();
        QualificationSubmission submission = fx.submission(ent, STEEL);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(submission),
                QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING));

        // 停用以后又齐了；带着旧的行版本号再改报冲突
        MaterialItem disabled = call(operator(FIRST_REVIEWER), () -> fx.checklist.update(added.itemId(),
                new MaterialItemDraft(MaterialScope.ALL, "安全生产许可证", "在有效期内", MaterialRequirement.REQUIRED,
                        null, false, null), added.rowVersion()));
        assertThat(disabled.enabled()).isFalse();
        assertThat(disabled.rowVersion()).isEqualTo(2);
        as(operator(SECOND_REVIEWER), () -> assertError(() -> fx.checklist.update(added.itemId(),
                new MaterialItemDraft(MaterialScope.ALL, "改名", "", MaterialRequirement.REQUIRED, null, true, null),
                added.rowVersion()), QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_CONFLICT));
        assertThat(fx.submit(ent, submission).status()).isEqualTo(QualificationStatus.PENDING_FIRST);
        // 厂家看到的可选项里没有停用的
        assertThat(call(upstreamAdmin(ent), fx.applications::options).items())
                .noneMatch(item -> item.itemId() == added.itemId());
    }

    @Test
    void 材料清单_内容不合要求_3768_钢材和非钢材各大类的项不能一项启用的都不剩_没有这一项_3101_只有运营能改() {
        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.checklist.add(new MaterialItemDraft(null, "x", "", MaterialRequirement.REQUIRED,
                    null, null, null)), QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID);
            assertError(() -> fx.checklist.add(new MaterialItemDraft(MaterialScope.ALL, " ", "",
                    MaterialRequirement.REQUIRED, null, null, null)),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID);
            assertError(() -> fx.checklist.add(new MaterialItemDraft(MaterialScope.ALL, "x", "", null, null, null,
                    null)), QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID);
            // 同组任选其一的要写组名
            assertError(() -> fx.checklist.add(new MaterialItemDraft(MaterialScope.ALL, "x", "",
                    MaterialRequirement.ANY_OF_GROUP, " ", null, null)),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID);
            assertError(() -> fx.checklist.add(new MaterialItemDraft(MaterialScope.ALL, "x".repeat(200), "",
                    MaterialRequirement.REQUIRED, null, null, null)),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID);
            // 钢材各大类只有一项，停不得、也不能改成别的范围
            MaterialItem steelEach = fx.items.find(QualificationFixture.ITEM_STEEL).orElseThrow();
            assertError(() -> fx.checklist.update(steelEach.itemId(), new MaterialItemDraft(MaterialScope.STEEL_EACH,
                    steelEach.name(), steelEach.checkPoint(), steelEach.requirement(), null, false, null),
                    steelEach.rowVersion()), QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID);
            assertError(() -> fx.checklist.update(steelEach.itemId(), new MaterialItemDraft(MaterialScope.ALL,
                    steelEach.name(), steelEach.checkPoint(), steelEach.requirement(), null, true, null),
                    steelEach.rowVersion()), QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID);
            assertError(() -> fx.checklist.update(999L, new MaterialItemDraft(MaterialScope.ALL, "x", "",
                    MaterialRequirement.REQUIRED, null, true, null), 1), CommonErrorCode.RESOURCE_NOT_FOUND);
        });
        assertThat(fx.items.all()).hasSize(8);
        as(platform(601, Role.OP_MASTER), () -> assertError(fx.checklist::list, CommonErrorCode.FORBIDDEN));
        as(upstreamAdmin(fx.newCertified()), () -> assertError(fx.checklist::list, CommonErrorCode.FORBIDDEN));
    }

    // ---------------------------------------------------------------- 只读入口

    @Test
    void 只读入口_没有申请过是未申请_在审的没有有效资格_通过以后有_只算自己的资格() {
        long none = fx.newCertified();
        assertThat(fx.scope.statusOf(none)).isEqualTo(QualificationStatus.NONE);
        assertThat(fx.scope.qualified(none)).isFalse();
        assertThat(fx.scope.categoriesOfEnterprise(none)).isEmpty();

        long pending = fx.newCertified();
        long applicationId = fx.submit(pending, STEEL).application().application().applicationId();
        assertThat(fx.scope.qualified(pending)).isFalse();
        fx.firstPass(applicationId);
        assertThat(fx.scope.statusOf(pending)).isEqualTo(QualificationStatus.PENDING_SECOND);
        assertThat(fx.scope.categoriesOfEnterprise(pending)).isEmpty();
        fx.secondPass(applicationId);
        assertThat(fx.scope.qualified(pending)).isTrue();
        List<QualifiedCategory> own = fx.scope.ownCategoriesOf(pending);
        assertThat(own).hasSize(1);
        assertThat(own.get(0).categoryCode()).isEqualTo(STEEL);
        assertThat(own.get(0).steel()).isTrue();
        assertThat(own.get(0).productIds()).containsExactly(700101L);
        assertThat(own.get(0).validTo()).isEqualTo(fx.today().plusYears(1));
        assertThat(own.get(0).sourceEnterpriseIds()).containsExactly(pending);
    }

    @Test
    void 只读入口_集团归并以后可见大类是各成员有效资格大类的并集_没有资格的成员自己仍然没有资格_只算本企业的实现不并() {
        long head = fx.approved(STEEL, PIPE);
        long mill = fx.approved(NS, PIPE);
        // 一家没有资格的关联贸易公司
        long trader = fx.newCertified();
        as(operator(FIRST_REVIEWER), () -> fx.profiles.grantUpstreamIdentity(trader, EnterpriseSource.PLATFORM_INVITE));
        long buyerId = fx.buyers.buyerOf(head).orElseThrow().buyerId();
        join(buyerId, mill, MemberRole.AFFILIATED_MILL);
        join(buyerId, trader, MemberRole.AFFILIATED_TRADER);

        for (long member : List.of(head, mill, trader)) {
            assertThat(fx.scope.categoryCodesOfEnterprise(member)).as("成员 " + member)
                    .containsExactly(NS, STEEL, PIPE);
        }
        List<QualifiedCategory> ofBuyer = fx.scope.categoriesOfBuyer(buyerId);
        assertThat(ofBuyer).extracting(QualifiedCategory::categoryCode).containsExactly(NS, STEEL, PIPE);
        QualifiedCategory pipe = ofBuyer.get(2);
        assertThat(pipe.sourceEnterpriseIds()).containsExactlyInAnyOrder(head, mill);
        assertThat(fx.scope.categoriesOfBuyer(987654321L)).isEmpty();

        // 资格前置只看自己：贸易公司没有资格
        assertThat(fx.scope.qualified(trader)).isFalse();
        assertThat(fx.scope.statusOf(trader)).isEqualTo(QualificationStatus.NONE);
        assertThat(fx.scope.ownCategoriesOf(trader)).isEmpty();
        assertThat(fx.scope.ownCategoriesOf(mill)).extracting(QualifiedCategory::categoryCode)
                .containsExactly(NS, PIPE);
        // 应用里没有购买主体的查询时用的“只算本企业”的实现：不并，范围只少不多
        assertThat(fx.ownScope.categoryCodesOfEnterprise(trader)).isEmpty();
        assertThat(fx.ownScope.categoryCodesOfEnterprise(mill)).containsExactly(NS, PIPE);
        assertThat(fx.ownScope.categoriesOfBuyer(buyerId)).isEmpty();

        // 一家成员被暂停：它的大类从并集里拿掉，别家登记的同一个大类还在
        long millId = fx.qualification(mill).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(millId, SuspendReason.OTHER, "核查"));
        assertThat(fx.scope.categoryCodesOfEnterprise(trader)).containsExactly(STEEL, PIPE);
        assertThat(fx.scope.categoriesOfBuyer(buyerId).get(1).sourceEnterpriseIds()).containsExactly(head);
    }

    @Test
    void 只读入口_一批购买主体各自的资格大类_按大类反查现在有有效资格的企业() {
        long head = fx.approved(STEEL, PIPE);
        long mill = fx.approved(NS, PIPE);
        long alone = fx.approved(NS);
        long pending = fx.newCertified();
        fx.submit(pending, STEEL);
        long headBuyer = fx.buyers.buyerOf(head).orElseThrow().buyerId();
        long aloneBuyer = fx.buyers.buyerOf(alone).orElseThrow().buyerId();
        join(headBuyer, mill, MemberRole.AFFILIATED_MILL);

        Map<Long, Set<String>> ofBuyers = fx.scope.categoryCodesOfBuyers(
                List.of(headBuyer, aloneBuyer, 987654321L, headBuyer));
        assertThat(ofBuyers).as("没有这个购买主体的不在结果里").containsOnlyKeys(headBuyer, aloneBuyer);
        assertThat(ofBuyers.get(headBuyer)).as("集团是各成员的并集").containsExactly(NS, STEEL, PIPE)
                .containsExactlyElementsOf(fx.scope.categoriesOfBuyer(headBuyer).stream()
                        .map(QualifiedCategory::categoryCode).toList());
        assertThat(ofBuyers.get(aloneBuyer)).containsExactly(NS);
        assertThat(fx.scope.categoryCodesOfBuyers(List.of())).isEmpty();

        // 反查只看企业自己的资格，在审的不算
        assertThat(fx.scope.enterprisesQualifiedFor(PIPE)).containsExactlyInAnyOrder(head, mill);
        assertThat(fx.scope.enterprisesQualifiedFor(NS)).containsExactlyInAnyOrder(mill, alone);
        assertThat(fx.scope.enterprisesQualifiedFor(STEEL)).containsExactly(head);
        assertThat(fx.scope.enterprisesQualifiedFor("SECTION_STEEL")).isEmpty();

        // 一批看两份资格（新的在前）：第一批是后两家，第二批是第一家；一批里没有符合的也照样给下一批的游标
        QualifiedEnterprises first = fx.scope.enterprisesQualifiedFor(STEEL, null, 2);
        assertThat(first.enterpriseIds()).isEmpty();
        assertThat(first.nextCursor()).isNotNull();
        QualifiedEnterprises second = fx.scope.enterprisesQualifiedFor(STEEL, first.nextCursor(), 2);
        assertThat(second.enterpriseIds()).containsExactly(head);
        assertThat(second.nextCursor()).isNull();

        long millId = fx.qualification(mill).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(millId, SuspendReason.OTHER, "核查"));
        assertThat(fx.scope.enterprisesQualifiedFor(PIPE)).as("暂停的不算").containsExactly(head);
        assertThat(fx.scope.categoryCodesOfBuyers(List.of(headBuyer)).get(headBuyer)).containsExactly(STEEL, PIPE);

        fx.clock.advance(Duration.ofDays(400));
        assertThat(fx.scope.enterprisesQualifiedFor(PIPE)).as("过了有效期的不算，到期任务还没有跑也一样").isEmpty();
        assertThat(fx.scope.categoryCodesOfBuyers(List.of(headBuyer, aloneBuyer)).values())
                .as("购买主体还在，只是没有有效的资格大类了").hasSize(2).allMatch(Set::isEmpty);

        assertThatThrownBy(() -> fx.scope.enterprisesQualifiedFor(" ", null, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fx.scope.enterprisesQualifiedFor(STEEL, null, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fx.scope.enterprisesQualifiedFor(STEEL, null, 201))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- 领域事件

    @Test
    void 复核通过发领域事件_带登记的大类和品牌_退回驳回不发_订阅方出错复核照样生效() {
        List<QualificationApproved> events = new ArrayList<>();
        fx.reviews.setApprovedPublisher(events::add);
        try {
            long mill = fx.newCertified();
            long applicationId = fx.submit(mill, STEEL, PIPE).application().application().applicationId();
            fx.firstPass(applicationId);
            assertThat(events).as("初审通过不发").isEmpty();
            fx.secondReview(applicationId, SECOND_REVIEWER, ReviewResult.RETURN, "退回再看");
            assertThat(events).as("复核退回不发").isEmpty();
            fx.firstPass(applicationId);
            ApplicationDetail passed = fx.secondPass(applicationId);

            assertThat(events).hasSize(1);
            QualificationApproved event = events.get(0);
            assertThat(event.enterpriseId()).isEqualTo(mill);
            assertThat(event.applicationId()).isEqualTo(applicationId);
            assertThat(event.applicationNo()).isEqualTo(passed.view().application().applicationNo());
            assertThat(event.qualificationId()).isEqualTo(passed.qualification().qualificationId());
            assertThat(event.renewal()).isFalse();
            assertThat(event.categoryCodes()).containsExactlyInAnyOrder(STEEL, PIPE);
            assertThat(event.brands()).hasSize(passed.view().brands().size()).isNotEmpty();
            assertThat(event.brands().get(0).brandName()).isEqualTo(passed.view().brands().get(0).brandName());
            assertThat(event.brands().get(0).categoryCodes()).containsExactlyInAnyOrder(STEEL, PIPE);
            assertThat(event.brands().get(0).proofType()).isEqualTo(BrandProofType.TRADEMARK_CERTIFICATE);

            long rejected = fx.newCertified();
            long rejectedApplication = fx.submit(rejected, NS).application().application().applicationId();
            fx.firstPass(rejectedApplication);
            fx.secondReview(rejectedApplication, SECOND_REVIEWER, ReviewResult.REJECT, "不同意");
            assertThat(events).as("复核驳回不发").hasSize(1);

            // 订阅方出错：复核已经生效，接口照常返回
            fx.reviews.setApprovedPublisher(event2 -> {
                throw new IllegalStateException("订阅方坏了");
            });
            long other = fx.newCertified();
            long otherApplication = fx.submit(other, NS).application().application().applicationId();
            fx.firstPass(otherApplication);
            ApplicationDetail done = fx.secondPass(otherApplication);
            assertThat(done.qualification().status()).isEqualTo(QualificationStatus.APPROVED);
            assertThat(fx.scope.qualified(other)).isTrue();
        } finally {
            fx.reviews.setApprovedPublisher(event -> { });
        }
    }

    // ---------------------------------------------------------------- 统计

    @Test
    void 指标卡和按品类统计_数得对() {
        long passedSteel = fx.approved(STEEL);
        fx.approved(STEEL, NS);
        fx.approved(NS);
        long rejected = fx.newCertified();
        long rejectedApplication = fx.submit(rejected, PIPE).application().application().applicationId();
        fx.clock.advance(Duration.ofHours(4));
        fx.firstReview(rejectedApplication, FIRST_REVIEWER,
                new FirstReviewCommand(ReviewResult.REJECT, "不符合", null, null, null, null, null, null));
        long waiting = fx.newCertified();
        fx.submit(waiting, STEEL, PIPE);
        long second = fx.newCertified();
        fx.firstPass(fx.submit(second, NS).application().application().applicationId());

        QualificationOverview overview = call(operator(FIRST_REVIEWER), fx.statistics::overview);
        assertThat(overview.pendingFirst()).isEqualTo(1);
        assertThat(overview.oldestPendingFirst()).isEqualTo(fx.now());
        assertThat(overview.pendingSecond()).isEqualTo(1);
        assertThat(overview.expiringSoon()).isZero();
        assertThat(overview.expiringWindowDays()).isEqualTo(60);
        assertThat(overview.renewalInProgress()).isZero();
        assertThat(overview.grantedSteelOnly()).isEqualTo(1);
        assertThat(overview.grantedNonSteelOnly()).isEqualTo(1);
        assertThat(overview.grantedBoth()).isEqualTo(1);
        assertThat(overview.recentPassed()).isEqualTo(3);
        assertThat(overview.recentRejected()).isEqualTo(1);
        assertThat(overview.averageReviewHours()).isEqualTo(1.0);
        assertThat(overview.recentTruncated()).isFalse();

        QualificationStats stats = call(operator(FIRST_REVIEWER), fx.statistics::byCategory);
        assertThat(stats.categories()).hasSize(9);
        assertThat(stats.truncated()).isFalse();
        CategoryStat steel = stat(stats, STEEL);
        assertThat(steel.name()).isEqualTo("建筑钢材");
        assertThat(steel.applied()).isEqualTo(3);
        assertThat(steel.passed()).isEqualTo(2);
        assertThat(steel.rejected()).isZero();
        assertThat(steel.inReview()).isEqualTo(1);
        assertThat(steel.qualifiedMills()).isEqualTo(2);
        CategoryStat pipe = stat(stats, PIPE);
        assertThat(pipe.applied()).isEqualTo(2);
        assertThat(pipe.rejected()).isEqualTo(1);
        assertThat(pipe.inReview()).isEqualTo(1);
        assertThat(pipe.qualifiedMills()).isZero();
        assertThat(pipe.averageReviewHours()).isEqualTo(4.0);
        CategoryStat aux = stat(stats, NS);
        assertThat(aux.applied()).isEqualTo(3);
        assertThat(aux.passed()).isEqualTo(2);
        assertThat(aux.inReview()).isEqualTo(1);
        assertThat(aux.qualifiedMills()).isEqualTo(2);
        assertThat(stat(stats, "MEDIUM_PLATE").applied()).isZero();
        assertThat(stats.steelTotal().applied()).isEqualTo(4);
        assertThat(stats.steelTotal().qualifiedMills()).isEqualTo(2);
        assertThat(stats.nonSteelTotal().applied()).isEqualTo(3);
        assertThat(stats.nonSteelTotal().qualifiedMills()).isEqualTo(2);
        // 合计一行：六份申请每份只算一次。钢材、非钢材都报的那一份在两行小计里各有一次，所以合计比两行小计之和少一份
        CategoryStat total = stats.total();
        assertThat(total.name()).isEqualTo("合计");
        assertThat(total.categoryCode()).isNull();
        assertThat(total.applied()).isEqualTo(6)
                .isLessThan(stats.steelTotal().applied() + stats.nonSteelTotal().applied())
                .isLessThan(stats.categories().stream().mapToLong(CategoryStat::applied).sum());
        assertThat(total.passed()).isEqualTo(3).isEqualTo(overview.recentPassed());
        assertThat(total.rejected()).isEqualTo(1).isEqualTo(overview.recentRejected());
        assertThat(total.inReview()).isEqualTo(2);
        assertThat(total.applied()).isEqualTo(total.passed() + total.rejected() + total.inReview());
        assertThat(total.averageReviewHours()).isEqualTo(1.0).isEqualTo(overview.averageReviewHours());
        // 厂家数：三家有效，两类都有的那一家只算一次
        assertThat(total.qualifiedMills()).isEqualTo(3)
                .isLessThan(stats.steelTotal().qualifiedMills() + stats.nonSteelTotal().qualifiedMills());
        // 驳回的那一份只写了依据、没有记哪一项不满足：归不了类
        assertThat(pipe.mainRejectReasons()).isEmpty();
        assertThat(pipe.rejectedUnclassified()).isEqualTo(1);
        assertThat(total.mainRejectReasons()).isEmpty();
        assertThat(total.rejectedUnclassified()).isEqualTo(1);
        assertThat(steel.rejectedUnclassified()).isZero();
        // 没有集团归并：按购买主体归并的数和企业数一样
        assertThat(overview.grantedBuyers()).isEqualTo(new GrantedBuyers(3, 1, 1, 1, false));

        // 进了提醒期的、在审的到期复核
        fx.clock.advance(Duration.ofDays(320));
        fx.submit(passedSteel, STEEL);
        QualificationOverview later = call(operator(FIRST_REVIEWER), fx.statistics::overview);
        assertThat(later.expiringSoon()).isEqualTo(3);
        assertThat(later.renewalInProgress()).isEqualTo(1);
        assertThat(later.pendingFirst()).isEqualTo(2);
        // 九十天以前提交的不算进“最近”
        assertThat(later.recentPassed()).isZero();
        as(upstreamAdmin(passedSteel), () -> assertError(fx.statistics::overview, CommonErrorCode.FORBIDDEN));
    }

    @Test
    void 按品类统计_驳回的主要原因是被判为不满足次数最多的那一项_并列的都列_没有记的归不了类_小计合计按申请去重() {
        // 甲：建筑钢材、管材，生产能力和品牌两项不满足
        reject(fx.submit(fx.newCertified(), STEEL, PIPE), checks(ReviewCheck.CAPACITY, false, ReviewCheck.IN_SCOPE, true,
                ReviewCheck.BRAND_OWNED, false));
        // 乙：建筑钢材，生产能力不满足
        reject(fx.submit(fx.newCertified(), STEEL), checks(ReviewCheck.CAPACITY, false));
        // 丙：管材，品牌不满足
        reject(fx.submit(fx.newCertified(), PIPE), checks(ReviewCheck.BRAND_OWNED, false));
        // 丁：配套辅材，只写了依据
        reject(fx.submit(fx.newCertified(), NS), null);
        // 戊：配套辅材，初审四项都满足、复核驳回：记着的四项都是满足，归不了类
        long returned = fx.submit(fx.newCertified(), NS).application().application().applicationId();
        fx.firstPass(returned);
        fx.secondReview(returned, SECOND_REVIEWER, ReviewResult.REJECT, "复核认为材料不实");
        // 己：建筑钢材、配套辅材，关联企业有疑问
        reject(fx.submit(fx.newCertified(), STEEL, NS), checks(ReviewCheck.AFFILIATES_CHECKED, false));
        // 不算进去的：要求补充的（不是驳回）记了一项不满足；通过的四项都满足
        long supplement = fx.submit(fx.newCertified(), STEEL).application().application().applicationId();
        fx.firstReview(supplement, FIRST_REVIEWER, new FirstReviewCommand(ReviewResult.SUPPLEMENT, "补材料",
                checks(ReviewCheck.IN_SCOPE, false), null, null, null, null, null));
        fx.approved(STEEL);

        QualificationStats stats = call(operator(FIRST_REVIEWER), fx.statistics::byCategory);

        CategoryStat steel = stat(stats, STEEL);
        assertThat(steel.rejected()).isEqualTo(3);
        assertThat(steel.mainRejectReasons()).containsExactly(new RejectReason(ReviewCheck.CAPACITY, 2));
        assertThat(steel.mainRejectReasons().get(0).label()).isEqualTo("是否有自己的生产能力：否");
        assertThat(steel.rejectedUnclassified()).isZero();
        assertThat(steel.inReview()).isEqualTo(1);
        CategoryStat pipe = stat(stats, PIPE);
        assertThat(pipe.rejected()).isEqualTo(2);
        assertThat(pipe.mainRejectReasons()).containsExactly(new RejectReason(ReviewCheck.BRAND_OWNED, 2));
        assertThat(pipe.rejectedUnclassified()).isZero();
        CategoryStat aux = stat(stats, NS);
        assertThat(aux.rejected()).isEqualTo(3);
        assertThat(aux.mainRejectReasons()).containsExactly(new RejectReason(ReviewCheck.AFFILIATES_CHECKED, 1));
        assertThat(aux.rejectedUnclassified()).isEqualTo(2);
        CategoryStat none = stat(stats, "MEDIUM_PLATE");
        assertThat(none.mainRejectReasons()).isEmpty();
        assertThat(none.rejectedUnclassified()).isZero();

        // 钢材小计：甲、乙、丙、己四份，各算一次。生产能力 2、品牌 2 并列，按四项审核内容的先后都列出来
        assertThat(stats.steelTotal().rejected()).isEqualTo(4);
        assertThat(stats.steelTotal().mainRejectReasons()).containsExactly(
                new RejectReason(ReviewCheck.CAPACITY, 2), new RejectReason(ReviewCheck.BRAND_OWNED, 2));
        assertThat(stats.steelTotal().rejectedUnclassified()).isZero();
        assertThat(stats.nonSteelTotal().rejected()).isEqualTo(3);
        assertThat(stats.nonSteelTotal().mainRejectReasons())
                .containsExactly(new RejectReason(ReviewCheck.AFFILIATES_CHECKED, 1));
        assertThat(stats.nonSteelTotal().rejectedUnclassified()).isEqualTo(2);
        // 合计：六份驳回的申请每份只算一次（各品类加起来是 8，两行小计加起来是 7）
        CategoryStat total = stats.total();
        assertThat(total.rejected()).isEqualTo(6);
        assertThat(stats.categories().stream().mapToLong(CategoryStat::rejected).sum()).isEqualTo(8);
        assertThat(stats.steelTotal().rejected() + stats.nonSteelTotal().rejected()).isEqualTo(7);
        assertThat(total.applied()).isEqualTo(8);
        assertThat(total.passed()).isEqualTo(1);
        assertThat(total.inReview()).isEqualTo(1);
        assertThat(total.mainRejectReasons()).containsExactly(
                new RejectReason(ReviewCheck.CAPACITY, 2), new RejectReason(ReviewCheck.BRAND_OWNED, 2));
        assertThat(total.rejectedUnclassified()).isEqualTo(2);
        assertThat(total.qualifiedMills()).isEqualTo(1);
        QualificationOverview overview = call(operator(FIRST_REVIEWER), fx.statistics::overview);
        assertThat(overview.recentRejected()).isEqualTo(total.rejected());
        assertThat(overview.recentPassed()).isEqualTo(total.passed());
    }

    @Test
    void 指标卡_已取得资格的厂家_按购买主体归并_已生效的归并才算_类别取并集_企业数不变() {
        long head = fx.approved(STEEL, PIPE);
        long mill = fx.approved(NS);
        // 两家不属于任何集团的：一家非钢材、一家钢材
        fx.approved(NS);
        fx.approved(STEEL);
        long waiting = fx.approved(STEEL);
        // 本部自己没有资格的集团：两家关联的厂家一家钢材、一家非钢材
        long holding = fx.newCertified();
        as(operator(FIRST_REVIEWER), () -> fx.profiles.grantUpstreamIdentity(holding, EnterpriseSource.PLATFORM_INVITE));
        long holdingSteel = fx.approved(PIPE);
        long holdingNs = fx.approved(NS);

        QualificationOverview before = call(operator(FIRST_REVIEWER), fx.statistics::overview);
        assertThat(before.grantedSteelOnly()).isEqualTo(4);
        assertThat(before.grantedNonSteelOnly()).isEqualTo(3);
        assertThat(before.grantedBoth()).isZero();
        assertThat(before.grantedBuyers()).as("没有归并时和企业数一样").isEqualTo(new GrantedBuyers(7, 4, 3, 0, false));

        long headBuyer = fx.buyers.buyerOf(head).orElseThrow().buyerId();
        long holdingBuyer = fx.buyers.buyerOf(holding).orElseThrow().buyerId();
        BuyerMember millMember = join(headBuyer, mill, MemberRole.AFFILIATED_MILL);
        join(holdingBuyer, holdingSteel, MemberRole.AFFILIATED_MILL);
        join(holdingBuyer, holdingNs, MemberRole.AFFILIATED_MILL);
        // 一家没有资格的关联贸易公司：不多出一个
        long trader = fx.newCertified();
        as(operator(FIRST_REVIEWER), () -> fx.profiles.grantUpstreamIdentity(trader, EnterpriseSource.PLATFORM_INVITE));
        join(headBuyer, trader, MemberRole.AFFILIATED_TRADER);
        // 登记了还没有复核的归并：不算
        BuyerMember pending = call(operator(FIRST_REVIEWER), () -> fx.buyerService.registerAffiliate(headBuyer,
                waiting, MemberRole.AFFILIATED_MILL, AffiliationBasis.EQUITY, null));

        QualificationOverview merged = call(operator(FIRST_REVIEWER), fx.statistics::overview);
        assertThat(merged.grantedSteelOnly()).as("企业数保留，不受归并影响").isEqualTo(4);
        assertThat(merged.grantedNonSteelOnly()).isEqualTo(3);
        assertThat(merged.grantedBoth()).isZero();
        // 归并以后：本部 + 关联厂家 = 两类都有 1；本部没有资格的集团 = 两类都有 1；单独的非钢材 1；单独的钢材 1、待复核归并的钢材 1
        assertThat(merged.grantedBuyers()).isEqualTo(new GrantedBuyers(5, 2, 1, 2, false));
        assertThat(merged.grantedBuyers().total())
                .isLessThan(merged.grantedSteelOnly() + merged.grantedNonSteelOnly() + merged.grantedBoth());

        // 待复核的归并复核通过：再少一个
        as(operator(SECOND_REVIEWER), () -> fx.buyerService.confirmAffiliate(pending.memberId()));
        assertThat(call(operator(FIRST_REVIEWER), fx.statistics::overview).grantedBuyers())
                .isEqualTo(new GrantedBuyers(4, 1, 1, 2, false));

        // 关联厂家被暂停：它不在已通过的资格里了，本部那个购买主体只剩钢材
        long millId = fx.qualification(mill).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(millId, SuspendReason.OTHER, "核查"));
        QualificationOverview suspended = call(operator(FIRST_REVIEWER), fx.statistics::overview);
        assertThat(suspended.grantedNonSteelOnly()).isEqualTo(2);
        assertThat(suspended.grantedBuyers()).isEqualTo(new GrantedBuyers(4, 2, 1, 1, false));
        as(operator(SECOND_REVIEWER), () -> fx.reviews.resume(millId, "核查完毕"));

        // 解除关联厂家的归并：它自己算一个只有非钢材的；本部名下还有刚复核通过的那家钢材，仍是只有钢材
        as(operator(FIRST_REVIEWER), () -> fx.buyerService.removeAffiliate(millMember.memberId(), "股权已转让"));
        assertThat(call(operator(FIRST_REVIEWER), fx.statistics::overview).grantedBuyers())
                .isEqualTo(new GrantedBuyers(5, 2, 2, 1, false));

        // 读不到购买主体的应用：归并以后的数不给（不拿企业数冒充），企业数照给
        QualificationOverview own = call(operator(FIRST_REVIEWER), fx.ownStatistics::overview);
        assertThat(own.grantedBuyers()).isNull();
        assertThat(own.grantedSteelOnly() + own.grantedNonSteelOnly() + own.grantedBoth()).isEqualTo(7);
    }

    @Test
    void 申请详情_带出营业执照经营范围_取自企业认证_只读不落库_认证那边没有就不带() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        // 认证结果里没有经营范围
        ApplicationDetail without = fx.detail(applicationId);
        assertThat(without.certificationStatus()).isEqualTo(CertificationStatus.CERTIFIED);
        assertThat(without.businessScope()).isNull();

        fx.certification.businessScope(ent, "钢铁冶炼、钢压延加工；金属制品制造");
        assertThat(fx.detail(applicationId).businessScope()).isEqualTo("钢铁冶炼、钢压延加工；金属制品制造");

        // 不落库：企业认证那边改了，这里跟着变；初审、复核返回的详情里也带
        fx.certification.businessScope(ent, "金属材料销售；钢材加工配送");
        ApplicationDetail rejected = fx.firstReview(applicationId, FIRST_REVIEWER, new FirstReviewCommand(
                ReviewResult.REJECT, "经营范围以销售为主，没有生产、制造", checks(ReviewCheck.CAPACITY, false), null, null,
                null, null, null));
        assertThat(rejected.businessScope()).isEqualTo("金属材料销售；钢材加工配送");
        assertThat(fx.detail(applicationId).businessScope()).isEqualTo("金属材料销售；钢材加工配送");
        // 别的企业的经营范围不会串过来
        long other = fx.newCertified();
        long otherApplication = fx.submit(other, NS).application().application().applicationId();
        assertThat(fx.detail(otherApplication).businessScope()).isNull();

        // 应用里没有接企业认证：认证状态和经营范围都不带，详情照常看得了
        fx.port.set(Optional.empty());
        ApplicationDetail disconnected = fx.detail(applicationId);
        assertThat(disconnected.certificationStatus()).isNull();
        assertThat(disconnected.businessScope()).isNull();
        assertThat(disconnected.view().application().applicationId()).isEqualTo(applicationId);
        // 只有运营看得到
        as(upstreamAdmin(ent), () -> assertError(() -> fx.reviews.detail(applicationId), CommonErrorCode.FORBIDDEN));
    }

    // ---------------------------------------------------------------- 小工具

    /** 初审驳回一份申请，checks 是记下来的审核内容结论（null 是只写依据）。 */
    private void reject(QualificationView submitted, Map<ReviewCheck, Boolean> checks) {
        fx.firstReview(submitted.application().application().applicationId(), FIRST_REVIEWER,
                new FirstReviewCommand(ReviewResult.REJECT, "不符合", checks, null, null, null, null, null));
    }

    private static Map<ReviewCheck, Boolean> checks(Object... pairs) {
        Map<ReviewCheck, Boolean> checks = new EnumMap<>(ReviewCheck.class);
        for (int i = 0; i < pairs.length; i += 2) {
            checks.put((ReviewCheck) pairs[i], (Boolean) pairs[i + 1]);
        }
        return checks;
    }

    /** 一家拿到资格的企业，有效期还剩 days 天。 */
    private long approvedFor(String code, int days) {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, code).application().application().applicationId();
        fx.firstReview(applicationId, FIRST_REVIEWER, fx.passCommand(applicationId, fx.today().plusDays(days)));
        fx.secondPass(applicationId);
        return ent;
    }

    private BuyerMember join(long buyerId, long enterpriseId, MemberRole role) {
        BuyerMember member = call(operator(FIRST_REVIEWER),
                () -> fx.buyerService.registerAffiliate(buyerId, enterpriseId, role, AffiliationBasis.EQUITY, null));
        as(operator(SECOND_REVIEWER), () -> fx.buyerService.confirmAffiliate(member.memberId()));
        return member;
    }

    private List<Long> ids(ApplicationStatus status, ApplicationType type, Boolean steel, String keyword) {
        return call(operator(FIRST_REVIEWER), () -> fx.reviews.page(status, type, steel, keyword, null, 50)).items()
                .stream().map(item -> item.view().application().applicationId()).toList();
    }

    private List<Long> scope(QualificationListScope scope) {
        return call(operator(FIRST_REVIEWER), () -> fx.reviews.pageQualifications(scope, null, 50)).items().stream()
                .map(item -> item.qualification().enterpriseId()).toList();
    }

    private static CategoryStat stat(QualificationStats stats, String code) {
        return stats.categories().stream().filter(stat -> code.equals(stat.categoryCode())).findFirst().orElseThrow();
    }
}
