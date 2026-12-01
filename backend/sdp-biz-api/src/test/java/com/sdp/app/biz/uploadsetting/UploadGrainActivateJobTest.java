package com.sdp.app.biz.uploadsetting;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessTime;
import com.sdp.access.setting.SdpUploadSettingAutoConfiguration;
import com.sdp.access.setting.UploadGrainActivator;
import com.sdp.access.setting.UploadGrainScheduler;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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
 * 粒度切换到生效业务日期自动生效的定时任务，在真的业务后台应用里：真的启动类和 application.yml、
 * 业务库里正式的粒度切换表（迁移 V230）、业务后台服务自己的数据库账号。审计和通知是放在内存里的替身。
 *
 * <p>数据是这个测试自己写进正式表的：两家企业（标识 9640401、9640402，在这条线专用的 9640000 至 9644999 里）的几条切换。
 * 每个用例开头把 9640400 至 9640499 这一段清掉，全部跑完再清一遍，不动别的行，也不依赖种子数据。
 * 应用里的时钟是真的，日期都从“今天”算。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UploadGrainActivateJobTest {

    private static final long FIRST = 9_640_400L;
    private static final long LAST = 9_640_499L;
    private static final long JIA = 9_640_401L;
    private static final long YI = 9_640_402L;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate jdbc;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notify;

    @Autowired
    private ApplicationContext context;

    private LocalDate today;

    @BeforeEach
    void resetRows() {
        deleteRows();
        today = LocalDate.now(AccessTime.ZONE);
        audit.clear();
        notify.clear();
    }

    @AfterAll
    void deleteRows() {
        jdbc.update("DELETE FROM upload_grain_switch WHERE enterprise_id BETWEEN ? AND ?", FIRST, LAST);
    }

    private long pending(int seq, long enterpriseId, String env, String source, LocalDate effective) {
        long switchId = enterpriseId * 1000 + seq;
        LocalDateTime submittedAt = today.minusDays(3).atTime(9, 0);
        jdbc.update("INSERT INTO upload_grain_switch (switch_id, enterprise_id, env, source_system, from_grain, "
                + "to_grain, effective_date, status, pending_marker, submitted_by, submitted_by_name, submitted_at, "
                + "updated_at) VALUES (?, ?, ?, ?, 'LINE', 'DAILY_SUMMARY', ?, 'PENDING', 1, 96404011, '任务自检', ?, ?)",
                switchId, enterpriseId, env, source, effective, submittedAt, submittedAt);
        return switchId;
    }

    private String statusOf(long switchId) {
        return jdbc.queryForObject("SELECT CONCAT(status, '/', IF(pending_marker IS NULL, '-', pending_marker), '/', "
                + "IF(activated_at IS NULL, '-', 'at')) FROM upload_grain_switch WHERE switch_id = ?", String.class,
                switchId);
    }

    @Test
    void 到期生效的检查只在业务后台跑_五分钟一遍() {
        assertThat(context.getEnvironment().getProperty(SdpUploadSettingAutoConfiguration.ACTIVATE_INTERVAL))
                .isEqualTo("5m");
        assertThat(context.getBeansOfType(UploadGrainActivator.class)).hasSize(1);
        assertThat(context.getBeansOfType(UploadGrainScheduler.class).values())
                .hasSize(1).allSatisfy(scheduler -> assertThat(scheduler.isRunning()).isTrue());
    }

    @Test
    void 到了生效业务日期的待生效切换_到时间执行的入口把它标成已生效_发通知_系统留痕_没到的不动() {
        long dueToday = pending(1, JIA, "PROD", "SRC-HQ", today);
        long dueEarlier = pending(2, YI, "PROD", "SRC-HQ", today.minusDays(2));
        long notYet = pending(3, JIA, "PROD", "SRC-WX", today.plusDays(1));
        long sandbox = pending(4, JIA, "SANDBOX", "SRC-HQ", today);

        context.getBean(UploadGrainActivator.class).activateDue(200);

        assertThat(statusOf(dueToday)).isEqualTo("ACTIVE/-/at");
        assertThat(statusOf(dueEarlier)).isEqualTo("ACTIVE/-/at");
        assertThat(statusOf(sandbox)).isEqualTo("ACTIVE/-/at");
        assertThat(statusOf(notYet)).isEqualTo("PENDING/1/-");

        // 通知：只有正式环境的两条，各发给自己的企业，变量是生效业务日期
        List<NotificationRequest> sent = notify.published().stream()
                .filter(request -> request.enterpriseId() >= FIRST && request.enterpriseId() <= LAST).toList();
        assertThat(sent).extracting(NotificationRequest::event).containsOnly(NotifyEvent.DN_GRAIN_SWITCH_EFFECTIVE);
        assertThat(sent).extracting(NotificationRequest::enterpriseId).containsExactlyInAnyOrder(JIA, YI);
        assertThat(sent).filteredOn(request -> request.enterpriseId() == YI).first()
                .satisfies(request -> {
                    assertThat(request.variables()).isEqualTo(Map.of("effectiveDate", today.minusDays(2).toString()));
                    assertThat(request.dedupKey()).isEqualTo("grain-switch-" + dueEarlier);
                });

        // 留痕：三条成功的“上传设置变更”，都是系统任务替这家企业做的，没有操作人
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_SETTING_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS)
                .filter(row -> row.event().targetEnterpriseId() >= FIRST && row.event().targetEnterpriseId() <= LAST)
                .toList();
        assertThat(rows).hasSize(3).allSatisfy(row -> {
            assertThat(row.actor().type()).isEqualTo(AuditActorType.SYSTEM);
            assertThat(row.actor().userId()).isNull();
            assertThat(row.actor().name()).isEqualTo(UploadGrainActivator.TASK);
        });
        assertThat(rows).extracting(row -> row.event().objectId())
                .containsExactlyInAnyOrder(String.valueOf(dueToday), String.valueOf(dueEarlier),
                        String.valueOf(sandbox));

        // 再跑一遍：已经生效的不会再处理，不重复发通知
        notify.clear();
        context.getBean(UploadGrainActivator.class).activateDue(200);
        assertThat(notify.published().stream()
                .filter(request -> request.enterpriseId() >= FIRST && request.enterpriseId() <= LAST)).isEmpty();
        assertThat(statusOf(notYet)).isEqualTo("PENDING/1/-");
    }
}
