package com.sdp.enterprise.qualification;

import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.qualification.QualificationFixture.FIRST_REVIEWER;
import static com.sdp.enterprise.qualification.QualificationFixture.SECOND_REVIEWER;
import static com.sdp.enterprise.qualification.QualificationFixture.call;
import static com.sdp.enterprise.qualification.QualificationSeedScenario.BING;
import static com.sdp.enterprise.qualification.QualificationSeedScenario.DING;
import static com.sdp.enterprise.qualification.QualificationSeedScenario.JIA;
import static com.sdp.enterprise.qualification.QualificationSeedScenario.WU;
import static com.sdp.enterprise.qualification.QualificationSeedScenario.XIN;
import static com.sdp.enterprise.qualification.QualificationSeedScenario.YI;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.RepoFiles;
import com.sdp.enterprise.SeedScript;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListScope;
import com.sdp.enterprise.qualification.QualificationView.SubmitKind;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.ports.identity.stub.StubSeedAccounts;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedEnterprise;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 种子脚本 deploy/seed/tidb/40-mill-qualification.sql，在真的 TiDB 上（表名换成 it_cls_seed_ 开头的临时表，别的一字不改）：
 * 脚本里的行和用种子账号真的走一遍流程写出来的行一样；执行得过、重复执行不出错、不冲掉改过的状态；
 * 写进去的行本模块的各个入口读得出来、互相对得上、接着能往下办。
 */
@SdpIntegrationTest
class QualificationSeedScriptIT {

    private static QualificationItDb db;

    @BeforeAll
    static void createTables() {
        db = QualificationItDb.create("it_cls_seed_");
    }

    @AfterAll
    static void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    /** 空表，加上材料清单的初始内容、种子企业的档案和购买主体（10-enterprise.sql 里的那两段）。 */
    @BeforeEach
    void emptyTables() {
        db.truncate();
        db.seedItems();
        Map<String, String> names = Map.of("enterprise", db.enterpriseTables().enterprise(), "buyer",
                db.enterpriseTables().buyer());
        for (String statement : SeedScript.load().statements()) {
            for (Map.Entry<String, String> name : names.entrySet()) {
                if (statement.matches("(?s)INSERT\\s+(IGNORE\\s+)?INTO " + name.getKey() + "\\s.*")) {
                    db.admin().update(statement.replaceFirst("INTO " + name.getKey() + "\\s",
                            "INTO " + name.getValue() + " "));
                }
            }
        }
        assertThat(count(db.enterpriseTables().buyer())).isEqualTo(6);
    }

    /** 用业务后台的账号执行脚本（它对业务库有读写权限），表名换成临时表。 */
    private static void runScript() {
        Map<String, String> names = QualificationSeedScenario.tableNames(db);
        for (String statement : SeedScript.loadFrom(QualificationSeedScenario.SCRIPT).statements()) {
            String sql = statement;
            for (Map.Entry<String, String> name : names.entrySet()) {
                sql = sql.replaceFirst("INTO " + name.getKey() + "\\s", "INTO " + name.getValue() + " ");
            }
            assertThat(sql).as("表名要换成临时表").contains("it_cls_seed_");
            db.app().update(sql);
        }
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static Map<String, Long> counts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        QualificationSeedScenario.tableNames(db).forEach((table, actual) -> counts.put(table, count(actual)));
        return counts;
    }

    private static List<String> statements(String script) {
        List<String> statements = new ArrayList<>();
        for (String statement : script.replaceAll("(?m)^\\s*--.*$", "").split(";")) {
            if (!statement.isBlank()) {
                statements.add(statement.trim());
            }
        }
        return statements;
    }

    @Test
    void 脚本里的行_就是用种子账号把申请初审复核真的走一遍写出来的行() {
        QualificationFixture fx = new QualificationFixture(db, QualificationSeedScenario.ids());
        QualificationSeedScenario.run(fx);
        String generated = QualificationSeedScenario.render(db.admin(), db);
        Path out = Path.of("target", "40-mill-qualification.generated.sql");
        try {
            Files.createDirectories(out.getParent());
            Files.writeString(out, generated, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        assertThat(statements(RepoFiles.read(QualificationSeedScenario.SCRIPT)))
                .as("种子脚本和生成的不一样。新生成的全文在 backend/sdp-enterprise/%s，核对以后拿它替换 %s", out,
                        QualificationSeedScenario.SCRIPT)
                .isEqualTo(statements(generated));
        assertThat(count(db.enterpriseTables().buyer())).as("种子企业已经有购买主体，复核通过时没有再建").isEqualTo(6);
    }

    @Test
    void 执行两遍_各家的状态和登录替身一致_各个入口读得出来对得上() {
        runScript();
        Map<String, Long> once = counts();
        runScript();
        assertThat(counts()).as("重复执行不多出行").isEqualTo(once);
        assertThat(once).containsEntry("mill_qualification", 5L).containsEntry("qualification_application", 5L)
                .containsEntry("qualification_application_category", 6L)
                .containsEntry("qualification_application_brand", 5L).containsEntry("qualification_material", 21L)
                .containsEntry("qualification_application_material", 21L)
                .containsEntry("qualification_category", 4L).containsEntry("qualification_review", 12L);

        QualificationFixture fx = new QualificationFixture(db);
        // 会话接口、资格前置、可见范围问的都是这三个入口
        for (SeedEnterprise seed : StubSeedAccounts.enterprises()) {
            if (seed.upstreamProfile() == null) {
                assertThat(fx.scope.statusOf(seed.enterpriseId())).as(seed.name())
                        .isEqualTo(QualificationStatus.NONE);
                continue;
            }
            String code = seed.upstreamProfile().qualStatus();
            assertThat(fx.scope.statusOf(seed.enterpriseId())).as(seed.name())
                    .isEqualTo(QualificationSeedScriptTest.statusOf(code));
            assertThat(fx.scope.qualified(seed.enterpriseId())).as(seed.name()).isEqualTo("ok".equals(code));
            assertThat(fx.ownScope.ownCategoriesOf(seed.enterpriseId()).stream().anyMatch(QualifiedCategory::steel))
                    .as(seed.name() + " 有没有钢材资格").isEqualTo(seed.upstreamProfile().hasSteelQual());
        }
        assertThat(fx.scope.categoryCodesOfEnterprise(JIA)).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        assertThat(fx.scope.categoriesOfBuyer(9_300_001L)).extracting(QualifiedCategory::categoryCode)
                .containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        assertThat(fx.scope.categoryCodesOfEnterprise(YI)).containsExactly("AUX_MATERIAL");
        assertThat(fx.scope.categoryCodesOfEnterprise(XIN)).containsExactly("PIPE");
        assertThat(fx.scope.categoryCodesOfEnterprise(DING)).isEmpty();
        assertThat(fx.scope.categoryCodesOfEnterprise(WU)).isEmpty();

        // 厂家自己看
        QualificationView jia = fx.mine(JIA);
        assertThat(jia.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(jia.qualification().enterpriseName()).isEqualTo("虚构甲钢铁有限公司");
        assertThat(jia.qualification().hasSteel()).isTrue();
        assertThat(jia.qualification().hasNonSteel()).isFalse();
        assertThat(jia.qualification().validTo()).isEqualTo(QualificationSeedScenario.VALID_TO);
        assertThat(jia.submitKind()).as("离到期还远，不能提交到期复核").isNull();
        assertThat(jia.remainingDays()).isGreaterThan(fx.properties.renewalWindowDays());
        assertThat(jia.categories()).extracting(RegisteredCategory::categoryCode)
                .containsExactlyInAnyOrder("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        assertThat(jia.categories()).allMatch(category -> category.active() && !category.productIds().isEmpty()
                && category.sourceApplicationId() == jia.qualification().currentApplicationId()
                && category.validTo().equals(jia.qualification().validTo()));
        assertThat(jia.catalog().keySet()).as("大类在品类里都找得到")
                .containsExactlyInAnyOrder("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        jia.categories().forEach(category -> assertThat(category.productIds())
                .allMatch(productId -> jia.catalog().get(category.categoryCode()).product(productId).isPresent()));
        assertThat(jia.brands()).extracting(ApplicationBrand::brandName).containsExactly("虚构甲钢");
        assertThat(jia.brands()).allMatch(ApplicationBrand::registered);
        assertThat(jia.application().application().status()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(jia.application().application().firstReviewerId())
                .isNotEqualTo(jia.application().application().secondReviewerId());
        assertThat(jia.application().categories()).allMatch(ApplicationCategory::registered);
        assertThat(jia.application().materials()).hasSize(5)
                .allMatch(material -> material.verdict() == MaterialVerdict.MATCHED);
        assertThat(jia.records()).extracting(ReviewRecord::step)
                .containsExactly(RecordStep.SECOND_REVIEW, RecordStep.FIRST_REVIEW, RecordStep.SUBMIT);
        assertThat(jia.records()).extracting(ReviewRecord::toStatus).containsExactly(QualificationStatus.APPROVED,
                QualificationStatus.PENDING_SECOND, QualificationStatus.PENDING_FIRST);

        QualificationView yi = fx.mine(YI);
        assertThat(yi.qualification().hasSteel()).isFalse();
        assertThat(yi.qualification().hasNonSteel()).isTrue();
        assertThat(fx.mine(BING).status()).isEqualTo(QualificationStatus.NONE);
        assertThat(fx.mine(BING).submitKind()).isEqualTo(SubmitKind.FIRST);

        QualificationView ding = fx.mine(DING);
        assertThat(ding.status()).isEqualTo(QualificationStatus.PENDING_FIRST);
        assertThat(ding.submitKind()).isNull();
        assertThat(ding.categories()).isEmpty();
        assertThat(ding.qualification().validTo()).isNull();
        assertThat(ding.application().application().status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(ding.application().materials()).hasSize(4).allMatch(material -> material.verdict() == null);
        assertThat(ding.records()).extracting(ReviewRecord::step).containsExactly(RecordStep.SUBMIT);

        QualificationView wu = fx.mine(WU);
        assertThat(wu.status()).isEqualTo(QualificationStatus.REJECTED);
        assertThat(wu.submitKind()).isEqualTo(SubmitKind.REAPPLY);
        assertThat(wu.qualification().statusNote()).isEqualTo(wu.application().application().reviewNote())
                .contains("经营范围");
        assertThat(wu.application().application().status()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(wu.records()).extracting(ReviewRecord::step)
                .containsExactly(RecordStep.FIRST_REVIEW, RecordStep.SUBMIT);

        // 运营看
        KeysetPage<ApplicationListItem> pending = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.page(ApplicationStatus.PENDING_FIRST, null, null, null, null, 20));
        assertThat(pending.items()).extracting(item -> item.view().application().enterpriseId())
                .containsExactly(DING);
        assertThat(pending.items().get(0).hints()).as("没有系统提示：大类在受理范围内，品牌没有和别家撞").isEmpty();
        KeysetPage<ApplicationListItem> all = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.page(null, null, null, null, null, 20));
        assertThat(all.items()).hasSize(5);
        for (ApplicationListItem item : all.items()) {
            ApplicationDetail detail = fx.detail(item.view().application().applicationId());
            assertThat(detail.qualification().enterpriseId()).isEqualTo(item.view().application().enterpriseId());
            assertThat(detail.qualification().currentApplicationId())
                    .isEqualTo(item.view().application().applicationId());
            assertThat(detail.view().application().applicationNo()).startsWith("QA-2026");
        }
        KeysetPage<QualificationListItem> granted = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.pageQualifications(QualificationListScope.GRANTED, null, 20));
        assertThat(granted.items()).extracting(item -> item.qualification().enterpriseId())
                .containsExactlyInAnyOrder(JIA, YI, XIN);
        assertThat(granted.items()).allMatch(item -> item.signals().isEmpty() && item.openRenewal() == null);
        assertThat(call(operator(FIRST_REVIEWER),
                () -> fx.reviews.pageQualifications(QualificationListScope.EXPIRING, null, 20)).items()).isEmpty();
        // 到期任务照今天的日期跑一遍：谁都没有到提醒期，一行不动
        QualificationExpiryJob.Result result = fx.expiry.runOnce();
        assertThat(result.expired() + result.reminded()).isZero();
        assertThat(fx.notifications.published()).isEmpty();
        assertThat(fx.scope.statusOf(JIA)).isEqualTo(QualificationStatus.APPROVED);
    }

    @Test
    void 种子的行接着能往下办_改过的状态再执行一遍脚本不被冲掉() {
        runScript();
        QualificationFixture fx = new QualificationFixture(db);
        fx.certification.put(DING, "虚构丁机电有限公司", "XXSEED000009200004", CertificationStatus.CERTIFIED);
        Map<String, Long> seeded = counts();

        // 待初审的那一份：初审通过、另一人复核通过
        long applicationId = fx.mine(DING).application().application().applicationId();
        fx.firstPass(applicationId);
        fx.secondPass(applicationId);
        assertThat(fx.scope.statusOf(DING)).isEqualTo(QualificationStatus.APPROVED);
        assertThat(fx.scope.categoryCodesOfEnterprise(DING)).containsExactly("AUX_MATERIAL");

        // 已通过的一家被暂停
        long qualificationId = fx.qualification(YI).qualificationId();
        call(operator(SECOND_REVIEWER),
                () -> fx.reviews.suspend(qualificationId, SuspendReason.MATERIAL_EXPIRED, "排污许可证已过期"));
        assertThat(fx.scope.qualified(YI)).isFalse();

        runScript();

        assertThat(fx.scope.statusOf(DING)).as("改过的状态不被冲掉").isEqualTo(QualificationStatus.APPROVED);
        assertThat(fx.scope.statusOf(YI)).isEqualTo(QualificationStatus.SUSPENDED);
        assertThat(fx.qualification(YI).statusNote()).isEqualTo("排污许可证已过期");
        Map<String, Long> after = counts();
        assertThat(after.get("mill_qualification")).isEqualTo(seeded.get("mill_qualification"));
        assertThat(after.get("qualification_application")).isEqualTo(seeded.get("qualification_application"));
        assertThat(after.get("qualification_category")).as("多了丁机电通过以后登记的一个大类")
                .isEqualTo(seeded.get("qualification_category") + 1);
        assertThat(after.get("qualification_review")).as("多了初审、复核、暂停三条记录")
                .isEqualTo(seeded.get("qualification_review") + 3);
    }
}
