package com.sdp.app.biz.uploadrule;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessTime;
import com.sdp.access.rule.SdpUploadRuleAutoConfiguration;
import com.sdp.access.rule.UploadRuleActivator;
import com.sdp.access.rule.UploadRuleScheduler;
import com.sdp.access.rule.UploadRuleService;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 规则版本到生效时间自动生效的定时任务，在真的业务后台应用里：真的启动类和 application.yml、
 * 业务库里正式的规则版本表（迁移 V250）、业务后台服务自己的数据库账号。审计是放在内存里的替身。
 *
 * <p>数据是这个测试自己写进正式表的：两家企业（标识 9655401、9655402，在这条线专用的 9655000 至 9659999 里）的几个版本。
 * 每个用例开头把 9655400 至 9655499 这一段清掉，全部跑完再清一遍，不动别的行，也不依赖种子数据。
 * 应用里的时钟是真的，时间都从“现在”算。已经到期的待生效版本只放在这一段企业名下，放进去马上就处理掉。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UploadRuleActivateJobTest {

    private static final long FIRST = 9_655_400L;
    private static final long LAST = 9_655_499L;
    private static final long JIA = 9_655_401L;
    private static final long YI = 9_655_402L;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate jdbc;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private ApplicationContext context;

    private LocalDateTime now;

    @BeforeEach
    void resetRows() {
        deleteRows();
        now = LocalDateTime.now(AccessTime.ZONE).withNano(0);
        audit.clear();
    }

    @AfterAll
    void deleteRows() {
        jdbc.update("DELETE FROM upload_rule_version WHERE enterprise_id BETWEEN ? AND ? LIMIT 1000", FIRST, LAST);
    }

    private long version(int seq, long enterpriseId, String dataType, int versionNo, String status,
            LocalDateTime effectiveAt) {
        long versionId = enterpriseId * 1000 + seq;
        LocalDateTime editedAt = now.minusDays(5);
        jdbc.update("INSERT INTO upload_rule_version (version_id, enterprise_id, data_type, version_no, status, "
                + "open_marker, conditions, condition_count, content_digest, trial_digest, trialed_at, "
                + "change_summary, effective_at, edited_by, edited_by_name, edited_by_role, edited_at, activated_at, "
                + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, '[]', 0, ?, ?, ?, '任务自检', ?, 96554011, '任务自检', "
                + "'DN_ADMIN', ?, ?, ?, ?)",
                versionId, enterpriseId, dataType, versionNo, status, "PENDING".equals(status) ? 1 : null,
                String.valueOf(versionNo).repeat(64).substring(0, 64),
                String.valueOf(versionNo).repeat(64).substring(0, 64), editedAt, effectiveAt, editedAt,
                "ACTIVE".equals(status) ? effectiveAt : null, editedAt, editedAt);
        return versionId;
    }

    private String statusOf(long versionId) {
        return jdbc.queryForObject("SELECT CONCAT(status, '/', IF(open_marker IS NULL, '-', open_marker), '/', "
                + "IF(activated_at IS NULL, '-', 'at'), '/', IF(retired_at IS NULL, '-', 'gone')) "
                + "FROM upload_rule_version WHERE version_id = ?", String.class, versionId);
    }

    @Test
    void 到期生效的检查只在业务后台跑_五分钟一遍() {
        assertThat(context.getEnvironment().getProperty(SdpUploadRuleAutoConfiguration.ACTIVATE_INTERVAL))
                .isEqualTo("5m");
        assertThat(context.getBeansOfType(UploadRuleActivator.class)).hasSize(1);
        assertThat(context.getBeansOfType(UploadRuleScheduler.class).values())
                .hasSize(1).allSatisfy(scheduler -> assertThat(scheduler.isRunning()).isTrue());
    }

    @Test
    void 到了生效时间的待生效版本_到时间执行的入口把它标成生效中_原来生效中的标成已失效_系统留痕_没到的不动() {
        long oldActive = version(1, JIA, "SALES", 1, "ACTIVE", now.minusDays(4));
        long due = version(2, JIA, "SALES", 2, "PENDING", now.minusMinutes(1));
        long firstEver = version(3, YI, "INVENTORY", 1, "PENDING", now.minusDays(2));
        long otherType = version(4, JIA, "INVENTORY", 1, "ACTIVE", now.minusDays(4));
        long notYet = version(5, YI, "SALES", 1, "PENDING", now.plusDays(2));

        context.getBean(UploadRuleActivator.class).activateDue(200);

        assertThat(statusOf(due)).isEqualTo("ACTIVE/-/at/-");
        assertThat(statusOf(oldActive)).as("被新版本取代").isEqualTo("RETIRED/-/at/gone");
        assertThat(statusOf(firstEver)).as("第一次设规则的企业没有要标成已失效的").isEqualTo("ACTIVE/-/at/-");
        assertThat(statusOf(otherType)).as("库存的规则不受销售的新版本影响").isEqualTo("ACTIVE/-/at/-");
        assertThat(statusOf(notYet)).isEqualTo("PENDING/1/-/-");

        // 留痕：两条成功的“上传条件规则变更”，都是系统任务替这家企业做的，没有操作人
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_RULE_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS)
                .filter(row -> row.event().targetEnterpriseId() >= FIRST && row.event().targetEnterpriseId() <= LAST)
                .toList();
        assertThat(rows).hasSize(2).allSatisfy(row -> {
            assertThat(row.actor().type()).isEqualTo(AuditActorType.SYSTEM);
            assertThat(row.actor().userId()).isNull();
            assertThat(row.actor().name()).isEqualTo(UploadRuleActivator.TASK);
            assertThat(row.event().objectType()).isEqualTo(UploadRuleService.OBJECT_VERSION);
        });
        assertThat(rows).extracting(row -> row.event().objectId())
                .containsExactlyInAnyOrder(String.valueOf(due), String.valueOf(firstEver));

        // 再跑一遍：已经生效的不会再处理，不多留痕
        audit.clear();
        context.getBean(UploadRuleActivator.class).activateDue(200);
        assertThat(audit.of(AuditAction.UPLOAD_RULE_CHANGE).stream()
                .filter(row -> row.event().targetEnterpriseId() >= FIRST && row.event().targetEnterpriseId() <= LAST))
                .isEmpty();
        assertThat(statusOf(notYet)).isEqualTo("PENDING/1/-/-");
        assertThat(statusOf(due)).isEqualTo("ACTIVE/-/at/-");
    }
}
