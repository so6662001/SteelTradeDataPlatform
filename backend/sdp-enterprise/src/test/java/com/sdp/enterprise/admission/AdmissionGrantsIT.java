package com.sdp.enterprise.admission;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.admission.AdmissionFixture.NS_ACCEPTED;
import static com.sdp.enterprise.admission.AdmissionFixture.STEEL;
import static com.sdp.enterprise.admission.AdmissionFixture.submission;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.RepoFiles;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.admission.persistence.biz.JdbcAgreementStore;
import com.sdp.enterprise.admission.persistence.biz.JdbcOnboardingStore;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 表级授权在共用环境里真的是这样，而且正好够用：下游业务服务的账号用给它的那五条授权，
 * 能把“提交申请、确认协议、看进度、退回以后重新提交”整条路走通；删不了任何一张表，改不了大类、协议版本、签署记录、入驻步骤；
 * 上游查询服务和开放接入网关的账号这五张表一张都读不了。
 *
 * <p>用的是正式表（迁移 V80 至 V84 建的）。写进去的企业标识是 9553001 至 9553003（测试专用段 9550000 至 9559999 里的），
 * 开始前和结束后都用迁移账号把这几家的行删掉。协议版本用测试环境种子里的《数据授权协议》V1.0，不往协议版本表里写。
 */
@SdpIntegrationTest
class AdmissionGrantsIT {

    private static final long FIRST = 9_553_001L;
    private static final long LAST = 9_553_003L;
    private static final List<String> TABLES = List.of(JdbcAdmissionStore.DEFAULT_ADMISSION,
            JdbcAdmissionStore.DEFAULT_CATEGORY, JdbcAgreementStore.DEFAULT_VERSION, JdbcAgreementStore.DEFAULT_SIGNING,
            JdbcOnboardingStore.DEFAULT_STEP);

    private static HikariDataSource adminDataSource;
    private static HikariDataSource downstreamDataSource;
    private static HikariDataSource upstreamDataSource;
    private static HikariDataSource gatewayDataSource;
    private static HikariDataSource bizDataSource;
    private static JdbcTemplate admin;
    private static JdbcTemplate downstream;
    private static JdbcTemplate upstream;
    private static JdbcTemplate gateway;
    private static JdbcTemplate biz;

    @BeforeAll
    static void connect() {
        EnterpriseItDb.ENV.requireUp();
        adminDataSource = EnterpriseItDb.dataSource(EnterpriseItDb.ENV.tidbAdminAccount(), 1);
        downstreamDataSource = EnterpriseItDb.dataSource(SdpApp.DOWNSTREAM_API.transactionalAccount(), 2);
        upstreamDataSource = EnterpriseItDb.dataSource(SdpApp.UPSTREAM_API.transactionalAccount(), 1);
        gatewayDataSource = EnterpriseItDb.dataSource(SdpApp.GATEWAY.transactionalAccount(), 1);
        bizDataSource = EnterpriseItDb.dataSource(SdpApp.BIZ_API.transactionalAccount(), 1);
        admin = new JdbcTemplate(adminDataSource);
        downstream = new JdbcTemplate(downstreamDataSource);
        upstream = new JdbcTemplate(upstreamDataSource);
        gateway = new JdbcTemplate(gatewayDataSource);
        biz = new JdbcTemplate(bizDataSource);
        deleteOwnRows();
    }

    @AfterAll
    static void close() {
        try {
            if (admin != null) {
                deleteOwnRows();
            }
        } finally {
            for (HikariDataSource dataSource : List.of(adminDataSource, downstreamDataSource, upstreamDataSource,
                    gatewayDataSource, bizDataSource)) {
                if (dataSource != null) {
                    dataSource.close();
                }
            }
        }
    }

    /** 删掉这个测试自己的几家企业的行（最多几十行），别的行不碰。 */
    private static void deleteOwnRows() {
        List<Long> applications = admin.queryForList("SELECT application_id FROM " + JdbcAdmissionStore.DEFAULT_ADMISSION
                + " WHERE enterprise_id IN (?, ?, ?)", Long.class, FIRST, FIRST + 1, LAST);
        for (Long applicationId : applications) {
            admin.update("DELETE FROM " + JdbcAdmissionStore.DEFAULT_CATEGORY + " WHERE application_id = ?",
                    applicationId);
        }
        for (String table : List.of(JdbcAdmissionStore.DEFAULT_ADMISSION, JdbcAgreementStore.DEFAULT_SIGNING,
                JdbcOnboardingStore.DEFAULT_STEP)) {
            admin.update("DELETE FROM " + table + " WHERE enterprise_id IN (?, ?, ?)", FIRST, FIRST + 1, LAST);
        }
    }

    /** 读一行的一列。不能用 SELECT COUNT(*) 来试：这个版本的 TiDB 对不引用任何列的计数不检查表级权限。 */
    private static String firstRowSql(String table) {
        if (table.equals(JdbcAgreementStore.DEFAULT_VERSION)) {
            return "SELECT version FROM " + table + " WHERE agreement_type = 'NO_SUCH'";
        }
        String column = table.equals(JdbcAdmissionStore.DEFAULT_CATEGORY) ? "application_id" : "enterprise_id";
        return "SELECT " + column + " FROM " + table + " WHERE " + column + " = 9553099";
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    @Test
    void 下游业务服务的账号_用给它的授权把提交_确认协议_看进度_重新提交走通() {
        long enterpriseId = FIRST;
        TestClock clock = new TestClock(Instant.parse("2026-11-30T02:00:00Z"));
        FakeCertification certification = new FakeCertification().certified(enterpriseId);
        InMemoryAuditLogger audit = new InMemoryAuditLogger();
        TestIds ids = new TestIds();
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(downstreamDataSource));
        JdbcAdmissionStore admissions = new JdbcAdmissionStore(downstream);
        JdbcAgreementStore agreementStore = new JdbcAgreementStore(downstream);
        OnboardingProgressService onboarding = new OnboardingProgressService(new JdbcOnboardingStore(downstream),
                admissions, tx, clock);
        AgreementService agreements = new AgreementService(agreementStore, onboarding, ids, audit, tx, clock);
        AdmissionApplicationService applications = new AdmissionApplicationService(admissions,
                InMemoryAcceptedCategoryLookup.prototypeCatalog(), onboarding,
                new AdmissionNotifier(new InMemoryNotificationPublisher()), id -> Optional.empty(),
                () -> Optional.of(certification), ids, audit, tx, clock);

        as(downstreamAdmin(enterpriseId), () -> {
            // 第一次提交：插入申请、插入大类、“企业认证”一步开始
            AdmissionView submitted = applications.submit(submission(BusinessForm.TRADER, STEEL, NS_ACCEPTED));
            assertThat(submitted.application().status()).isEqualTo(AdmissionStatus.PENDING);
            assertThat(applications.mine()).isPresent();

            // 确认协议：读现行版本（种子里的 V1.0）、插入签署记录、“签署协议”一步完成；重复确认不写
            AgreementStatus current = agreements.mine(AgreementType.DATA_AUTHORIZATION);
            assertThat(current.current().version()).as("测试环境种子里的协议版本").isEqualTo("V1.0");
            assertThat(agreements.confirm(AgreementType.DATA_AUTHORIZATION, "V1.0", true).confirmed()).isTrue();
            assertThat(agreements.confirm(AgreementType.DATA_AUTHORIZATION, "V1.0", true).confirmed()).isTrue();

            OnboardingProgress progress = onboarding.mine();
            assertThat(progress.admissionStatus()).isEqualTo(AdmissionStatus.PENDING);
            assertThat(progress.doneCount()).isEqualTo(1);
        });

        // 业务后台退回补充（审核只发生在业务后台，用业务后台的账号）
        AdmissionApplication pending = admissions.findByEnterprise(enterpriseId).orElseThrow();
        assertThat(new JdbcAdmissionStore(biz).review(pending, AdmissionStatus.RETURNED, AdmissionConclusion.RETURN,
                Set.of(SupplementItem.OTHER), null, 501L, pending.submittedAt())).isTrue();

        as(downstreamAdmin(enterpriseId), () -> {
            // 重新提交：更新申请、再插入一组大类；“企业认证”一步已经在进行中，不写
            AdmissionView again = applications.submit(submission(BusinessForm.TRADER, STEEL));
            assertThat(again.application().status()).isEqualTo(AdmissionStatus.PENDING);
            assertThat(again.application().submitSeq()).isEqualTo(2);
        });
        assertThat(admissions.categories(pending.applicationId(), 1)).hasSize(2);
        assertThat(admissions.categories(pending.applicationId(), 2)).hasSize(1);
    }

    @Test
    void 下游业务服务的账号_五张表都删不了() {
        for (String table : TABLES) {
            String where = table.equals(JdbcAgreementStore.DEFAULT_VERSION) ? "agreement_type = 'NO_SUCH'"
                    : table.equals(JdbcAdmissionStore.DEFAULT_CATEGORY) ? "application_id = 9553099"
                            : "enterprise_id = 9553099";
            assertDenied("下游业务服务的账号不该能删 " + table,
                    () -> downstream.update("DELETE FROM " + table + " WHERE " + where));
        }
    }

    @Test
    void 下游业务服务的账号_改不了大类_协议版本_签署记录_入驻步骤_也登记不了协议版本() {
        assertDenied("不该能改申报的经营大类", () -> downstream.update("UPDATE " + JdbcAdmissionStore.DEFAULT_CATEGORY
                + " SET is_main = 0 WHERE application_id = 9553099"));
        assertDenied("不该能改协议版本", () -> downstream.update("UPDATE " + JdbcAgreementStore.DEFAULT_VERSION
                + " SET title = '改过的' WHERE agreement_type = 'NO_SUCH'"));
        assertDenied("不该能登记协议版本", () -> downstream.update("INSERT INTO " + JdbcAgreementStore.DEFAULT_VERSION
                + " (agreement_type, version, title, effective_at, created_at) VALUES ('NO_SUCH', 'V0', '不该有', NOW(3), "
                + "NOW(3))"));
        assertDenied("不该能改协议签署记录", () -> downstream.update("UPDATE " + JdbcAgreementStore.DEFAULT_SIGNING
                + " SET signer_name = '改过的' WHERE enterprise_id = 9553099"));
        assertDenied("不该能改入驻步骤", () -> downstream.update("UPDATE " + JdbcOnboardingStore.DEFAULT_STEP
                + " SET status = 'DONE' WHERE enterprise_id = 9553099"));
    }

    @Test
    void 上游查询服务和开放接入网关的账号_这五张表一张都读不了() {
        for (String table : TABLES) {
            assertDenied("上游查询服务的账号不该能读 " + table, () -> upstream.queryForList(firstRowSql(table)));
            assertDenied("开放接入网关的账号不该能读 " + table, () -> gateway.queryForList(firstRowSql(table)));
        }
    }

    @Test
    void 业务后台的账号五张表都能读写_下游业务服务的账号五张表都能读() {
        for (String table : TABLES) {
            assertThat(biz.queryForList(firstRowSql(table))).isEmpty();
            assertThat(downstream.queryForList(firstRowSql(table))).isEmpty();
        }
        // 业务后台对业务库是库级读写：准入通过时把“企业认证”一步从进行中改成已完成，用的就是它
        JdbcOnboardingStore steps = new JdbcOnboardingStore(biz);
        java.time.LocalDateTime now = java.time.LocalDateTime.of(2026, 11, 30, 10, 0);
        assertThat(steps.insertIfAbsent(LAST, OnboardingStep.CERTIFICATION, now, null, now)).isTrue();
        assertThat(steps.complete(LAST, OnboardingStep.CERTIFICATION, now)).isTrue();
    }

    @Test
    void 授权脚本里这五张表正好五条授权_都是给下游业务服务的_都没有删除() {
        List<String> grants = RepoFiles.read("deploy/init/tidb/90-table-grants.sql").lines()
                .filter(line -> line.startsWith("GRANT"))
                .filter(line -> line.matches(".* sdp_biz\\.(downstream_admission|downstream_admission_category|"
                        + "agreement_version|agreement_signing|enterprise_onboarding_step) .*"))
                .toList();

        assertThat(grants).containsExactly(
                "GRANT SELECT, INSERT, UPDATE ON sdp_biz.downstream_admission TO 'sdp_downstream'@'%';",
                "GRANT SELECT, INSERT ON sdp_biz.downstream_admission_category TO 'sdp_downstream'@'%';",
                "GRANT SELECT ON sdp_biz.agreement_version TO 'sdp_downstream'@'%';",
                "GRANT SELECT, INSERT ON sdp_biz.agreement_signing TO 'sdp_downstream'@'%';",
                "GRANT SELECT, INSERT ON sdp_biz.enterprise_onboarding_step TO 'sdp_downstream'@'%';");
    }
}
