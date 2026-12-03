package com.sdp.enterprise.listing;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.listing.ListingFixture.NON_STEEL;
import static com.sdp.enterprise.listing.ListingFixture.STEEL;
import static com.sdp.enterprise.listing.ListingFixture.STEEL_2;
import static com.sdp.enterprise.listing.ListingFixture.STEEL_3;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.ParamReader;
import com.sdp.enterprise.listing.DeclarationCheckService.Item;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 经营大类申报的核对和跟进（DQ-28），在真的 TiDB 上：核对的结论怎么进跟进清单、怎么随下一次核对变化；
 * 运营提醒企业、记录企业的说明；清单、权限、通知、留痕、并发。只做内部核对和提醒：不改企业的申报。
 * 核对的输入（各月的大类分布）这里由测试给，定时任务要等 M2 有上传数据以后。表是照迁移脚本建的临时表（it_lst_chk_ 开头）。
 */
@SdpIntegrationTest
class DeclarationCheckServiceIT {

    private static final YearMonth AUG = YearMonth.of(2026, 8);
    private static final YearMonth SEP = YearMonth.of(2026, 9);
    private static final YearMonth OCT = YearMonth.of(2026, 10);

    private static ListingItDb db;

    private ListingFixture fx;

    @BeforeAll
    static void createTables() {
        db = ListingItDb.create("it_lst_chk_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        fx = new ListingFixture(db);
        ParamReader defaults = ListingTestParams.defaults();
        fx.params.set(() -> defaults);
    }

    // ------------------------------------------------------------ 核对

    @Test
    void 申报和上传对得上的企业_不进清单_什么都不写() {
        long enterpriseId = fx.newListed(STEEL, STEEL_2);

        Optional<DeclarationCheck> result = fx.checkService.check(enterpriseId,
                List.of(month(AUG, STEEL, 70, STEEL_2, 30), month(SEP, STEEL, 60, STEEL_2, 40),
                        month(OCT, STEEL, 65, STEEL_2, 35)));

        assertThat(result).isEmpty();
        assertThat(count("listing_declaration_check")).isZero();
        assertThat(fx.notifications.of(NotifyEvent.DN_CATEGORY_DECLARATION_MISMATCH)).isEmpty();
    }

    @Test
    void 连续三个月上传了没有申报的大类_申报了的大类一直没有数据_进清单待跟进_只有占比_不改企业的申报() {
        long enterpriseId = fx.newListed(STEEL, STEEL_2);
        long declarations = count("listing_category_declaration");
        fx.clock.advance(Duration.ofDays(1));
        fx.notifications.clear();

        DeclarationCheck check = fx.checkService.check(enterpriseId,
                List.of(month(AUG, STEEL, 80, STEEL_3, 20), month(SEP, STEEL, 85, STEEL_3, 15),
                        month(OCT, STEEL, 90, STEEL_3, 10))).orElseThrow();

        assertThat(fx.checks.find(enterpriseId)).contains(check);
        assertThat(check.status()).isEqualTo(CheckStatus.FOLLOW_UP);
        assertThat(check.version()).isEqualTo(1);
        assertThat(check.months()).isEqualTo(3);
        assertThat(check.sharePercent()).isEqualTo(10);
        assertThat(check.declaredCodes()).containsExactlyInAnyOrder(STEEL, STEEL_2);
        assertThat(check.undeclaredCodes()).containsExactly(STEEL_3);
        assertThat(check.noDataCodes()).containsExactly(STEEL_2);
        assertThat(check.distribution()).extracting(CategoryShare::categoryCode).containsExactly(STEEL, STEEL_3);
        assertThat(check.distribution().get(0).percent()).isEqualByComparingTo(new BigDecimal("85.0"));
        assertThat(check.distribution().get(1).percent()).isEqualByComparingTo(new BigDecimal("15.0"));
        assertThat(check.remindCount()).isZero();
        assertThat(check.lastRemindChannels()).isEmpty();
        assertThat(check.checkedAt()).isEqualTo(fx.now());

        assertThat(count("listing_category_declaration")).as("平台不代企业改申报").isEqualTo(declarations);
        assertThat(fx.queries.declaredAt(enterpriseId, fx.now())).extracting(CategoryDeclaration::categoryCode)
                .containsExactlyInAnyOrder(STEEL, STEEL_2);
        assertThat(fx.notifications.published()).as("核对本身不发通知，运营提醒了才发").isEmpty();
    }

    @Test
    void 还没有上架过的企业_拿准入时申报的大类核对() {
        long enterpriseId = fx.newAdmitted(STEEL);

        DeclarationCheck check = fx.checkService.check(enterpriseId,
                List.of(month(AUG, NON_STEEL, 100), month(SEP, NON_STEEL, 100), month(OCT, NON_STEEL, 100)))
                .orElseThrow();

        assertThat(check.declaredCodes()).containsExactly(STEEL);
        assertThat(check.noDataCodes()).containsExactly(STEEL);
        assertThat(check.undeclaredCodes()).containsExactly(NON_STEEL);
    }

    @Test
    void 连续月数和占比取平台参数_月数不够的不下结论() {
        long enterpriseId = fx.newListed(STEEL);
        List<MonthlyShares> twoMonths = List.of(month(SEP, STEEL, 75, STEEL_3, 25), month(OCT, STEEL, 75, STEEL_3, 25));

        assertThat(fx.checkService.check(enterpriseId, twoMonths)).as("默认要连续 3 个月，只给了 2 个月").isEmpty();

        ParamReader strict = ListingTestParams.reader("MONTHLY", 2, 30);
        fx.params.set(() -> strict);
        assertThat(fx.checkService.check(enterpriseId, twoMonths)).as("占比 25% 不到 30%").isEmpty();

        ParamReader loose = ListingTestParams.reader("MONTHLY", 2, 20);
        fx.params.set(() -> loose);
        DeclarationCheck check = fx.checkService.check(enterpriseId, twoMonths).orElseThrow();
        assertThat(check.months()).isEqualTo(2);
        assertThat(check.sharePercent()).isEqualTo(20);
        assertThat(check.undeclaredCodes()).containsExactly(STEEL_3);
    }

    @Test
    void 下一次核对_对上了记为企业已更正_又对不上回到待跟进_提醒的次数留着() {
        long enterpriseId = fx.newListed(STEEL);
        fx.checkService.check(enterpriseId, mismatch(STEEL_3));
        as(operator(501), () -> fx.checkService.remind(enterpriseId, List.of(RemindChannel.SITE_MESSAGE), null));

        fx.clock.advance(Duration.ofDays(30));
        DeclarationCheck corrected = fx.checkService.check(enterpriseId, matched()).orElseThrow();

        assertThat(corrected.status()).isEqualTo(CheckStatus.CORRECTED);
        assertThat(corrected.version()).isEqualTo(3);
        assertThat(corrected.undeclaredCodes()).isEmpty();
        assertThat(corrected.noDataCodes()).isEmpty();
        assertThat(corrected.remindCount()).isEqualTo(1);
        assertThat(corrected.checkedAt()).isEqualTo(fx.now());
        assertThat(fx.checks.find(enterpriseId)).contains(corrected);

        DeclarationCheck stillFine = fx.checkService.check(enterpriseId, matched()).orElseThrow();
        assertThat(stillFine.status()).as("已经结束的，对得上就不动").isEqualTo(CheckStatus.CORRECTED);

        DeclarationCheck again = fx.checkService.check(enterpriseId, mismatch(STEEL_3)).orElseThrow();
        assertThat(again.status()).isEqualTo(CheckStatus.FOLLOW_UP);
        assertThat(again.undeclaredCodes()).containsExactly(STEEL_3);
        assertThat(again.remindCount()).isEqualTo(1);

        DeclarationCheck unchanged = fx.checkService.check(enterpriseId, List.of(month(OCT, STEEL, 100)))
                .orElseThrow();
        assertThat(unchanged).as("月数不够：不下结论，清单不动").isEqualTo(again);
    }

    @Test
    void 已说明的_对不上的地方没有变就不再打扰_多出新的才回到待跟进() {
        long enterpriseId = fx.newListed(STEEL);
        fx.checkService.check(enterpriseId, mismatch(STEEL_3));
        as(operator(501),
                () -> fx.checkService.explain(enterpriseId, ExplainOutcome.EXPLAINED, "管材是代同行开票，不是自营"));

        DeclarationCheck same = fx.checkService.check(enterpriseId, mismatch(STEEL_3)).orElseThrow();
        assertThat(same.status()).isEqualTo(CheckStatus.EXPLAINED);
        assertThat(same.note()).isEqualTo("管材是代同行开票，不是自营");

        DeclarationCheck more = fx.checkService.check(enterpriseId,
                List.of(month(AUG, STEEL, 60, STEEL_3, 20, NON_STEEL, 20), month(SEP, STEEL, 60, STEEL_3, 20,
                        NON_STEEL, 20), month(OCT, STEEL, 60, STEEL_3, 20, NON_STEEL, 20))).orElseThrow();
        assertThat(more.status()).isEqualTo(CheckStatus.FOLLOW_UP);
        assertThat(more.undeclaredCodes()).containsExactlyInAnyOrder(STEEL_3, NON_STEEL);
    }

    // ------------------------------------------------------------ 提醒

    @Test
    void 提醒_站内信和短信经通知组件发给企业_记一次提醒_状态变成已提醒_留痕填被操作的企业() {
        long enterpriseId = fx.newListed(STEEL);
        fx.checkService.check(enterpriseId, mismatch(STEEL_3));
        fx.notifications.clear();
        fx.clock.advance(Duration.ofHours(5));

        AtomicReference<Item> item = new AtomicReference<>();
        as(operator(501), () -> item.set(fx.checkService.remind(enterpriseId,
                List.of(RemindChannel.SMS, RemindChannel.SITE_MESSAGE, RemindChannel.SMS), " 请核对经营大类 ")));

        DeclarationCheck check = fx.checks.find(enterpriseId).orElseThrow();
        assertThat(item.get().check()).isEqualTo(check);
        assertThat(item.get().enterpriseName()).isEqualTo(ListingFixture.nameOf(enterpriseId));
        assertThat(item.get().cityName()).isEqualTo("无锡市");
        assertThat(item.get().categoryNames()).containsEntry(STEEL, "建筑钢材").containsKey(STEEL_3);
        assertThat(check.status()).isEqualTo(CheckStatus.REMINDED);
        assertThat(check.version()).isEqualTo(2);
        assertThat(check.remindCount()).isEqualTo(1);
        assertThat(check.lastRemindedAt()).isEqualTo(fx.now());
        assertThat(check.lastRemindChannels()).as("重复的只算一次").containsExactly(RemindChannel.SMS,
                RemindChannel.SITE_MESSAGE);
        assertThat(check.note()).isEqualTo("请核对经营大类");
        assertThat(check.notedBy()).isEqualTo(501L);
        assertThat(check.notedAt()).isEqualTo(fx.now());

        assertThat(fx.notifications.published()).hasSize(1);
        NotificationRequest notice = fx.notifications.published().get(0);
        assertThat(notice.event()).isEqualTo(NotifyEvent.DN_CATEGORY_DECLARATION_MISMATCH);
        assertThat(notice.enterpriseId()).isEqualTo(enterpriseId);
        assertThat(notice.dedupKey()).isEqualTo("declaration-check-" + enterpriseId + "-remind-2");

        InMemoryAuditLogger.Row audit = lastSuccess();
        assertThat(audit.event().targetEnterpriseId()).isEqualTo(enterpriseId);
        assertThat(audit.event().summary()).isEqualTo("提醒企业核对经营大类申报：短信、站内信");
        assertThat(audit.event().reason()).isEqualTo("请核对经营大类");
        assertThat(fx.captured.last().before()).containsEntry("跟进状态", "FOLLOW_UP").containsEntry("提醒次数", "0");
        assertThat(fx.captured.last().after()).containsEntry("跟进状态", "REMINDED").containsEntry("提醒次数", "1");

        // 再提醒一次，只是电话回访：记一笔，不发通知；上一次的附言留着
        as(operator(502), () -> fx.checkService.remind(enterpriseId, List.of(RemindChannel.PHONE), null));
        DeclarationCheck second = fx.checks.find(enterpriseId).orElseThrow();
        assertThat(second.remindCount()).isEqualTo(2);
        assertThat(second.lastRemindChannels()).containsExactly(RemindChannel.PHONE);
        assertThat(second.note()).isEqualTo("请核对经营大类");
        assertThat(second.notedBy()).isEqualTo(502L);
        assertThat(fx.notifications.published()).hasSize(1);
    }

    @Test
    void 提醒_没选方式_附言太长_不在清单里_已经结束跟进的_都拒绝() {
        long open = fx.newListed(STEEL);
        fx.checkService.check(open, mismatch(STEEL_3));
        long closed = fx.newListed(STEEL);
        fx.checkService.check(closed, mismatch(STEEL_3));
        as(operator(501), () -> fx.checkService.explain(closed, ExplainOutcome.CORRECTED, "企业已经改了画像"));
        long notInList = fx.newListed(STEEL);
        DeclarationCheck before = fx.checks.find(open).orElseThrow();
        fx.notifications.clear();

        as(operator(501), () -> {
            assertError(() -> fx.checkService.remind(open, List.of(), null), CommonErrorCode.REQUIRED_FIELD_MISSING);
            assertError(() -> fx.checkService.remind(open, null, null), CommonErrorCode.REQUIRED_FIELD_MISSING);
            assertError(() -> fx.checkService.remind(open, List.of(RemindChannel.SMS), "字".repeat(501)),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
            assertError(() -> fx.checkService.remind(notInList, List.of(RemindChannel.SMS), null),
                    ListingErrorCode.DECLARATION_CHECK_NOT_FOUND);
            assertError(() -> fx.checkService.remind(closed, List.of(RemindChannel.SMS), null),
                    ListingErrorCode.DECLARATION_CHECK_CLOSED);
            assertError(() -> fx.checkService.explain(closed, ExplainOutcome.EXPLAINED, "再记一次"),
                    ListingErrorCode.DECLARATION_CHECK_CLOSED);
            assertError(() -> fx.checkService.explain(notInList, ExplainOutcome.EXPLAINED, "说明"),
                    ListingErrorCode.DECLARATION_CHECK_NOT_FOUND);
        });

        assertThat(fx.checks.find(open)).contains(before);
        assertThat(fx.notifications.published()).isEmpty();
    }

    // ------------------------------------------------------------ 记录说明

    @Test
    void 记录说明_说明必填_继续跟进的只记下说明_已说明和已更正的结束跟进() {
        long enterpriseId = fx.newListed(STEEL);
        fx.checkService.check(enterpriseId, mismatch(STEEL_3));
        as(operator(501), () -> fx.checkService.remind(enterpriseId, List.of(RemindChannel.PHONE), null));

        as(operator(501), () -> {
            assertError(() -> fx.checkService.explain(enterpriseId, ExplainOutcome.EXPLAINED, null),
                    ListingErrorCode.DECLARATION_CHECK_NOTE_REQUIRED);
            assertError(() -> fx.checkService.explain(enterpriseId, ExplainOutcome.EXPLAINED, "  "),
                    ListingErrorCode.DECLARATION_CHECK_NOTE_REQUIRED);
            assertError(() -> fx.checkService.explain(enterpriseId, null, "说明"),
                    CommonErrorCode.REQUIRED_FIELD_MISSING);
            assertError(() -> fx.checkService.explain(enterpriseId, ExplainOutcome.EXPLAINED, "字".repeat(501)),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
        });

        fx.clock.advance(Duration.ofHours(1));
        as(operator(501), () -> fx.checkService.explain(enterpriseId, ExplainOutcome.FOLLOW_UP, "企业说下周回复"));
        DeclarationCheck pending = fx.checks.find(enterpriseId).orElseThrow();
        assertThat(pending.status()).as("继续跟进：状态不变").isEqualTo(CheckStatus.REMINDED);
        assertThat(pending.note()).isEqualTo("企业说下周回复");
        assertThat(pending.notedAt()).isEqualTo(fx.now());
        assertThat(pending.remindCount()).isEqualTo(1);

        AtomicReference<Item> item = new AtomicReference<>();
        as(operator(502), () -> item.set(
                fx.checkService.explain(enterpriseId, ExplainOutcome.EXPLAINED, "管材是代同行开票，不是自营")));
        DeclarationCheck explained = fx.checks.find(enterpriseId).orElseThrow();
        assertThat(item.get().check()).isEqualTo(explained);
        assertThat(explained.status()).isEqualTo(CheckStatus.EXPLAINED);
        assertThat(explained.note()).isEqualTo("管材是代同行开票，不是自营");
        assertThat(explained.notedBy()).isEqualTo(502L);
        assertThat(explained.undeclaredCodes()).as("核对的结论不动").containsExactly(STEEL_3);
        InMemoryAuditLogger.Row audit = lastSuccess();
        assertThat(audit.event().summary()).isEqualTo("记录企业对经营大类申报的说明：企业说明了原因，申报不用改");
        assertThat(audit.event().reason()).isEqualTo("管材是代同行开票，不是自营");
        assertThat(audit.event().targetEnterpriseId()).isEqualTo(enterpriseId);
        assertThat(fx.notifications.of(NotifyEvent.DN_CATEGORY_DECLARATION_MISMATCH)).as("记录说明不发通知").isEmpty();
    }

    // ------------------------------------------------------------ 清单

    @Test
    void 清单_按企业标识从大到小_可以只看一个状态_翻页不重不漏_带企业名称和所在地() {
        List<Long> all = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            long enterpriseId = i == 4 ? fx.newAdmitted(STEEL) : fx.newListed(STEEL);
            fx.checkService.check(enterpriseId, mismatch(STEEL_3));
            all.add(0, enterpriseId);
        }
        long reminded = all.get(1);
        as(operator(501), () -> fx.checkService.remind(reminded, List.of(RemindChannel.PHONE), null));

        List<Item> everything = pages(null, 2);
        assertThat(everything).extracting(item -> item.check().enterpriseId()).containsExactlyElementsOf(all);
        assertThat(everything).allSatisfy(item -> assertThat(item.enterpriseName())
                .isEqualTo(ListingFixture.nameOf(item.check().enterpriseId())));
        assertThat(everything.get(0).cityName()).as("没有上架过的企业没有画像").isNull();
        assertThat(everything.get(1).cityName()).isEqualTo("无锡市");

        assertThat(pages(CheckStatus.REMINDED, 2)).extracting(item -> item.check().enterpriseId())
                .containsExactly(reminded);
        List<Long> followUp = new ArrayList<>(all);
        followUp.remove(reminded);
        assertThat(pages(CheckStatus.FOLLOW_UP, 3)).extracting(item -> item.check().enterpriseId())
                .containsExactlyElementsOf(followUp);
        assertThat(pages(CheckStatus.EXPLAINED, 2)).isEmpty();
    }

    @Test
    void 清单里的企业都没有画像_清单照常返回_提醒和记录说明照常返回_所在地为空() {
        long first = fx.newAdmitted(STEEL);
        long second = fx.newAdmitted(STEEL);
        fx.checkService.check(first, mismatch(STEEL_3));
        fx.checkService.check(second, mismatch(STEEL_3));

        List<Item> everything = pages(null, 10);
        assertThat(everything).extracting(item -> item.check().enterpriseId()).containsExactly(second, first);
        assertThat(everything).allSatisfy(item -> assertThat(item.cityName()).isNull());

        AtomicReference<Item> reminded = new AtomicReference<>();
        as(operator(501), () -> reminded.set(
                fx.checkService.remind(first, List.of(RemindChannel.PHONE), null)));
        assertThat(reminded.get().check().status()).isEqualTo(CheckStatus.REMINDED);
        assertThat(reminded.get().cityName()).isNull();

        AtomicReference<Item> explained = new AtomicReference<>();
        as(operator(501), () -> explained.set(
                fx.checkService.explain(second, ExplainOutcome.EXPLAINED, "管材是代同行开票，不是自营")));
        assertThat(explained.get().check().status()).isEqualTo(CheckStatus.EXPLAINED);
        assertThat(explained.get().cityName()).isNull();
    }

    // ------------------------------------------------------------ 权限

    @Test
    void 权限_主数据管理员和数据质量专员能看不能动_财务_审计_企业的人都进不来() {
        long enterpriseId = fx.newListed(STEEL);
        fx.checkService.check(enterpriseId, mismatch(STEEL_3));
        DeclarationCheck before = fx.checks.find(enterpriseId).orElseThrow();

        for (var user : List.of(platform(601, Role.OP_MASTER), platform(602, Role.OP_QUALITY))) {
            as(user, () -> {
                assertThat(fx.checkService.page(null, null, 10).items()).hasSize(1);
                assertError(() -> fx.checkService.remind(enterpriseId, List.of(RemindChannel.SMS), null),
                        CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.checkService.explain(enterpriseId, ExplainOutcome.EXPLAINED, "说明"),
                        CommonErrorCode.FORBIDDEN);
            });
        }
        for (var user : List.of(platform(603, Role.OP_FINANCE), platform(604, Role.OP_AUDITOR),
                downstreamAdmin(enterpriseId), upstreamAdmin(enterpriseId))) {
            as(user, () -> {
                assertError(() -> fx.checkService.page(null, null, 10), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.checkService.remind(enterpriseId, List.of(RemindChannel.SMS), null),
                        CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.checkService.explain(enterpriseId, ExplainOutcome.EXPLAINED, "说明"),
                        CommonErrorCode.FORBIDDEN);
            });
        }
        as(platform(900, Role.OP_SUPER),
                () -> fx.checkService.remind(enterpriseId, List.of(RemindChannel.PHONE), null));

        assertThat(fx.checks.find(enterpriseId).orElseThrow().version()).isEqualTo(before.version() + 1);
    }

    // ------------------------------------------------------------ 并发

    @Test
    void 八个人同时提醒同一家企业_成功几次就记几次_没成功的报冲突() throws Exception {
        long enterpriseId = fx.newListed(STEEL);
        fx.checkService.check(enterpriseId, mismatch(STEEL_3));
        fx.notifications.clear();

        List<Object> results = ListingServiceIT.concurrently(8, () -> {
            AtomicReference<Item> item = new AtomicReference<>();
            as(operator(501), () -> item.set(
                    fx.checkService.remind(enterpriseId, List.of(RemindChannel.SITE_MESSAGE), null)));
            return item.get();
        });

        long succeeded = results.stream().filter(result -> result instanceof Item).count();
        assertThat(succeeded).isGreaterThanOrEqualTo(1);
        assertThat(results).filteredOn(result -> result instanceof ErrorCode)
                .allMatch(code -> code == ListingErrorCode.DECLARATION_CHECK_CONFLICT);
        DeclarationCheck check = fx.checks.find(enterpriseId).orElseThrow();
        assertThat(check.remindCount()).isEqualTo((int) succeeded);
        assertThat(check.version()).isEqualTo(1 + succeeded);
        assertThat(fx.notifications.of(NotifyEvent.DN_CATEGORY_DECLARATION_MISMATCH)).hasSize((int) succeeded);
    }

    // ------------------------------------------------------------ 辅助

    /** 连续三个月：申报的建筑钢材占八成，另一个没有申报的大类占两成。 */
    private static List<MonthlyShares> mismatch(String undeclared) {
        return List.of(month(AUG, STEEL, 80, undeclared, 20), month(SEP, STEEL, 80, undeclared, 20),
                month(OCT, STEEL, 80, undeclared, 20));
    }

    /** 连续三个月只有申报的建筑钢材。 */
    private static List<MonthlyShares> matched() {
        return List.of(month(AUG, STEEL, 100), month(SEP, STEEL, 100), month(OCT, STEEL, 100));
    }

    private static MonthlyShares month(YearMonth month, Object... codeAndPercent) {
        List<CategoryShare> shares = new ArrayList<>();
        for (int i = 0; i < codeAndPercent.length; i += 2) {
            shares.add(new CategoryShare((String) codeAndPercent[i], BigDecimal.valueOf((Integer) codeAndPercent[i + 1])));
        }
        return new MonthlyShares(month, shares);
    }

    private List<Item> pages(CheckStatus status, int pageSize) {
        List<Item> seen = new ArrayList<>();
        as(operator(501), () -> {
            String cursor = null;
            do {
                KeysetPage<Item> page = fx.checkService.page(status, cursor, pageSize);
                assertThat(page.items().size()).isLessThanOrEqualTo(pageSize);
                seen.addAll(page.items());
                cursor = page.nextCursor();
            } while (cursor != null);
        });
        return seen;
    }

    private InMemoryAuditLogger.Row lastSuccess() {
        List<InMemoryAuditLogger.Row> rows = fx.audit.of(AuditAction.DECLARATION_CHECK_FOLLOW_UP).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS).toList();
        assertThat(rows).isNotEmpty();
        return rows.get(rows.size() - 1);
    }

    private long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + db.table(table), Long.class);
        return count == null ? 0 : count;
    }
}
