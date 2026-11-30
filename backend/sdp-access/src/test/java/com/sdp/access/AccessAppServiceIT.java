package com.sdp.access;

import static com.sdp.access.AccessTestKit.admin;
import static com.sdp.access.AccessTestKit.as;
import static com.sdp.access.AccessTestKit.assertError;
import static com.sdp.access.AccessTestKit.call;
import static com.sdp.access.AccessTestKit.downstream;
import static com.sdp.access.AccessTestKit.operator;
import static com.sdp.access.AccessTestKit.platform;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessAppService.Issued;
import com.sdp.access.AccessTestKit.CapturingAudit;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.gateway.AccessCredential;
import com.sdp.access.gateway.AccessCredentialReader;
import com.sdp.access.gateway.AccessSignature;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.crypto.LocalMasterKeyPort;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 应用、密钥的全部规则在真的 TiDB 上：创建、密钥只给一次、轮换与并行期、停用与重新启用、白名单、
 * 沙箱和正式隔离、到时间让旧密钥失效、并发、留痕。
 * 表是照迁移脚本建的临时表（it_acc_svc_ 开头），读写用业务后台服务的真实账号；审计是内存里的替身。
 */
@SdpIntegrationTest
class AccessAppServiceIT {

    /** 东八区 2026-11-30 10:00。 */
    private static final Instant START = Instant.parse("2026-11-30T02:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
    private static final long E1 = 9_615_101L;
    private static final long E2 = 9_615_102L;
    private static final long OPERATOR = 9_615_901L;
    private static final String SIGNING = AccessSignature.signingString("GET", "/openapi/v1/ping", "1795406727000",
            "9f2c41d7a6b84e03", new byte[0]);

    private static AccessItDb db;

    private final TestClock clock = new TestClock(START);
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private final List<AccessAppEvent> events = new CopyOnWriteArrayList<>();
    private final Set<Long> admitted = new HashSet<>(Set.of(E1, E2));
    private final AtomicInteger defaultDays = new AtomicInteger(7);

    private JdbcAccessAppStore apps;
    private JdbcAccessSecretStore secrets;
    private AccessAppSupport support;
    private AccessAppService service;
    private AccessAppOpsService ops;
    private AccessRotationFinisher finisher;
    private AccessCredentialReader reader;

    @BeforeAll
    static void createTables() {
        db = AccessItDb.create("it_acc_svc_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        apps = new JdbcAccessAppStore(db.app(), db.tables());
        secrets = new JdbcAccessSecretStore(db.app(), db.tables());
        JdbcAccessCallLogStore logs = new JdbcAccessCallLogStore(db.app(), db.appTransaction(), db.tables());
        byte[] masterKey = new byte[32];
        java.util.Arrays.fill(masterKey, (byte) 5);
        AccessSecretVault vault = new AccessSecretVault(
                new LocalMasterKeyPort(Base64.getEncoder().encodeToString(masterKey)));
        support = new AccessAppSupport(apps, secrets, logs, db.appTransaction(), captured, List.of(events::add),
                clock);
        service = new AccessAppService(support, vault, new AccessKeyGenerator(), admitted::contains, new TestIds(),
                defaultDays::get);
        ops = new AccessAppOpsService(support);
        finisher = new AccessRotationFinisher(support);
        reader = new AccessCredentialReader(apps, secrets, vault, clock);
    }

    // ------------------------------------------------------------------ 小工具

    private Issued create(long enterpriseId, AccessEnv env, String sourceSystem) {
        return call(admin(enterpriseId), () -> service.create(env, "用友 NC 对接", sourceSystem, "用友 NC", 1));
    }

    private AccessApp stored(long appId) {
        return apps.find(appId).orElseThrow();
    }

    private static String sign(String secret) {
        return AccessSignature.sign(AccessSignature.keyOf(secret.getBytes(StandardCharsets.UTF_8)), SIGNING);
    }

    private boolean accepted(String appKey, String secret) {
        return reader.find(appKey).orElseThrow().signatureValid(SIGNING, sign(secret), AccessTime.now(clock));
    }

    /** 两张表里所有列的内容连成一段文字（二进制列按单字节字符读），用来确认明文没有落库。 */
    private String everythingStored() {
        StringBuilder all = new StringBuilder();
        for (String table : List.of(db.tables().app(), db.tables().secret())) {
            for (Map<String, Object> row : db.admin().queryForList("SELECT * FROM " + table)) {
                row.forEach((column, value) -> all.append(column).append('=')
                        .append(value instanceof byte[] bytes ? new String(bytes, StandardCharsets.ISO_8859_1)
                                : String.valueOf(value)).append('\n'));
            }
        }
        return all.toString();
    }

    private void assertSecretNowhere(String plain) {
        String body = plain.substring(plain.lastIndexOf('_') + 1);
        assertThat(everythingStored()).as("库里").doesNotContain(plain).doesNotContain(body);
        assertThat(audit.text()).as("审计").doesNotContain(plain).doesNotContain(body);
        assertThat(captured.all().toString()).as("审计的前后值").doesNotContain(plain).doesNotContain(body);
        assertThat(events.toString()).as("事件").doesNotContain(plain).doesNotContain(body);
    }

    // ------------------------------------------------------------------ 创建

    @Test
    void 创建应用_状态是启用_密钥明文只在返回里出现这一次_库里审计里事件里都没有() {
        Issued issued = create(E1, AccessEnv.PROD, "ERP-NC");

        AccessAppView view = issued.app();
        assertThat(view.app().status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(view.app().env()).isEqualTo(AccessEnv.PROD);
        assertThat(view.app().appKey()).matches("hy[0-9a-f]{14}");
        assertThat(view.app().name()).isEqualTo("用友 NC 对接");
        assertThat(view.app().sourceSystem()).isEqualTo("ERP-NC");
        assertThat(view.app().sourceSystemName()).isEqualTo("用友 NC");
        assertThat(view.app().whitelistEnabled()).isFalse();
        assertThat(view.app().version()).isEqualTo(1);
        assertThat(view.lastCalledAt()).isNull();
        assertThat(view.parallelUntil()).isNull();
        String plain = issued.secret().reveal();
        assertThat(plain).matches("sk_live_[0-9a-f]{32}");
        assertThat(view.secret().tail()).isEqualTo(plain.substring(plain.length() - 4));
        assertThat(view.secretExpiresOn()).as("一年有效期，到期日是一年后的同一天").isEqualTo(TODAY.plusYears(1));

        assertSecretNowhere(plain);
        assertThat(issued.toString()).doesNotContain(plain);

        // 再怎么查都只有末四位，没有明文
        List<AccessAppView> listed = call(admin(E1), () -> service.list(AccessEnv.PROD));
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).secret().tail()).isEqualTo(view.secret().tail());
        assertThat(listed.toString()).doesNotContain(plain);

        // 这把密钥真的能验签
        assertThat(accepted(view.app().appKey(), plain)).isTrue();

        // 留痕：密钥操作，对象是应用，前后值里密钥只有编号
        assertThat(audit.of(AuditAction.KEY_CREATE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(audit.of(AuditAction.KEY_CREATE).get(0).event().objectType()).isEqualTo("ACCESS_APP");
        assertThat(audit.of(AuditAction.KEY_CREATE).get(0).event().objectId())
                .isEqualTo(String.valueOf(view.app().appId()));
        assertThat(captured.last().after()).containsEntry("应用标识", view.app().appKey())
                .containsEntry("密钥编号", String.valueOf(view.secret().secretId()))
                .containsEntry("来源系统", "ERP-NC");

        assertThat(events).extracting(AccessAppEvent::type).containsExactly(AccessAppEvent.Type.CREATED);
        assertThat(events.get(0).enterpriseId()).isEqualTo(E1);
        assertThat(events.get(0).env()).isEqualTo(AccessEnv.PROD);
    }

    @Test
    void 创建应用_有效期可以选两年_别的年数不行() {
        Issued twoYears = call(admin(E1), () -> service.create(AccessEnv.PROD, "金蝶对接", "ERP-K3", "金蝶 K3", 2));
        assertThat(twoYears.app().secretExpiresOn()).isEqualTo(TODAY.plusYears(2));
        for (int years : new int[] {0, 3, -1}) {
            as(admin(E1), () -> assertError(() -> service.create(AccessEnv.PROD, "x", "ERP-X", "x", years),
                    AccessErrorCode.ACCESS_VALIDITY_INVALID));
        }
    }

    @Test
    void 创建应用_名称和来源系统填得不对的都拒绝() {
        as(admin(E1), () -> {
            for (String name : new String[] {null, "", "   ", "名".repeat(21)}) {
                assertError(() -> service.create(AccessEnv.PROD, name, "ERP-NC", "用友 NC", 1),
                        AccessErrorCode.ACCESS_APP_NAME_INVALID);
            }
            for (String source : new String[] {null, "", "erp-nc", "1ERP", "E", "ERP_NC", "ERP NC", "中文",
                    "E" + "X".repeat(32)}) {
                assertError(() -> service.create(AccessEnv.PROD, "应用", source, "用友 NC", 1),
                        AccessErrorCode.ACCESS_SOURCE_SYSTEM_INVALID);
            }
            for (String sourceName : new String[] {null, " ", "名".repeat(31)}) {
                assertError(() -> service.create(AccessEnv.PROD, "应用", "ERP-NC", sourceName, 1),
                        AccessErrorCode.ACCESS_SOURCE_SYSTEM_INVALID);
            }
        });
        assertThat(db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().app(), Long.class)).isZero();
        assertThat(audit.rows()).as("校验没过的不留密钥操作的痕").isEmpty();
    }

    @Test
    void 创建应用_名称前后的空白去掉_二十个字正好可以() {
        Issued issued = call(admin(E1),
                () -> service.create(AccessEnv.PROD, "  " + "名".repeat(20) + " ", " ERP-NC ", " 用友 NC ", 1));
        assertThat(issued.app().app().name()).isEqualTo("名".repeat(20));
        assertThat(issued.app().app().sourceSystem()).isEqualTo("ERP-NC");
        assertThat(issued.app().app().sourceSystemName()).isEqualTo("用友 NC");
    }

    @Test
    void 准入没通过的企业_正式和沙箱都不能创建应用() {
        admitted.remove(E1);
        as(admin(E1), () -> {
            assertError(() -> service.create(AccessEnv.PROD, "应用", "ERP-NC", "用友 NC", 1),
                    AccessErrorCode.ACCESS_ADMISSION_REQUIRED);
            assertError(() -> service.create(AccessEnv.SANDBOX, "应用", "ERP-NC", "用友 NC", 1),
                    AccessErrorCode.ACCESS_ADMISSION_REQUIRED);
        });
        admitted.add(E1);
        assertThat(create(E1, AccessEnv.SANDBOX, "ERP-NC").app().app().status()).isEqualTo(AccessAppStatus.ENABLED);
    }

    @Test
    void 一个环境里一个来源系统只有一个应用_另一个环境和另一家企业不受影响() {
        create(E1, AccessEnv.PROD, "ERP-NC");
        as(admin(E1), () -> assertError(() -> service.create(AccessEnv.PROD, "又一个", "ERP-NC", "用友 NC", 1),
                AccessErrorCode.ACCESS_SOURCE_SYSTEM_TAKEN));
        assertThat(create(E1, AccessEnv.SANDBOX, "ERP-NC").app().app().env()).isEqualTo(AccessEnv.SANDBOX);
        assertThat(create(E2, AccessEnv.PROD, "ERP-NC").app().app().enterpriseId()).isEqualTo(E2);
        assertThat(create(E1, AccessEnv.PROD, "ERP-K3").app().app().sourceSystem()).isEqualTo("ERP-K3");
    }

    @Test
    void 一个环境里最多二十个应用() {
        for (int i = 0; i < AccessAppService.MAX_APPS_PER_ENV; i++) {
            create(E1, AccessEnv.SANDBOX, "ERP-" + (10 + i));
        }
        as(admin(E1), () -> assertError(() -> service.create(AccessEnv.SANDBOX, "第二十一个", "ERP-99", "x", 1),
                AccessErrorCode.ACCESS_APP_LIMIT_REACHED));
        assertThat(create(E1, AccessEnv.PROD, "ERP-99").app().app().env()).as("另一个环境另算").isEqualTo(AccessEnv.PROD);
    }

    // ------------------------------------------------------------------ 权限和换企业

    @Test
    void 权限_企业管理员和接口对接员能改_数据管理员只能看_只读成员和平台的人都不行() {
        Issued issued = create(E1, AccessEnv.PROD, "ERP-NC");
        long appId = issued.app().app().appId();

        CurrentUser integrator = downstream(E1, Role.DN_INTEGRATOR);
        assertThat(call(integrator, () -> service.list(AccessEnv.PROD))).hasSize(1);
        assertThat(call(integrator, () -> service.create(AccessEnv.PROD, "接口对接员建的", "ERP-K3", "金蝶", 1))
                .app().app().status()).isEqualTo(AccessAppStatus.ENABLED);

        CurrentUser data = downstream(E1, Role.DN_DATA);
        assertThat(call(data, () -> service.list(AccessEnv.PROD))).hasSize(2);
        assertThat(call(data, () -> service.defaultParallelDays())).isEqualTo(7);
        as(data, () -> {
            assertError(() -> service.create(AccessEnv.PROD, "x", "ERP-X", "x", 1), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.rotate(appId, null), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.updateWhitelist(appId, false, List.of()), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.disable(appId), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.enable(appId), CommonErrorCode.FORBIDDEN);
        });

        for (CurrentUser nobody : List.of(downstream(E1, Role.DN_READONLY), operator(OPERATOR),
                platform(OPERATOR, Role.OP_SUPER))) {
            as(nobody, () -> {
                assertError(() -> service.list(AccessEnv.PROD), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.rotate(appId, null), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.disable(appId), CommonErrorCode.FORBIDDEN);
            });
        }
        assertError(() -> service.list(AccessEnv.PROD), CommonErrorCode.UNAUTHENTICATED);
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(stored(appId).version()).isEqualTo(1);
    }

    @Test
    void 别家企业的应用_看不到_改不了_都按不存在报() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        as(admin(E2), () -> {
            assertThat(service.list(AccessEnv.PROD)).isEmpty();
            assertError(() -> service.rotate(appId, null), AccessErrorCode.ACCESS_APP_NOT_FOUND);
            assertError(() -> service.updateWhitelist(appId, true, List.of("203.0.113.24")),
                    AccessErrorCode.ACCESS_APP_NOT_FOUND);
            assertError(() -> service.disable(appId), AccessErrorCode.ACCESS_APP_NOT_FOUND);
            assertError(() -> service.enable(appId), AccessErrorCode.ACCESS_APP_NOT_FOUND);
            assertError(() -> service.rotate(123456789L, null), AccessErrorCode.ACCESS_APP_NOT_FOUND);
        });
        assertThat(stored(appId).version()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 轮换和并行期

    @Test
    void 轮换密钥_进入轮换中_新旧两把在并行期里都能用_新密钥的明文也只给这一次() {
        Issued first = create(E1, AccessEnv.PROD, "ERP-NC");
        long appId = first.app().app().appId();
        String appKey = first.app().app().appKey();
        String oldPlain = first.secret().reveal();

        Issued rotated = call(admin(E1), () -> service.rotate(appId, null));
        String newPlain = rotated.secret().reveal();

        assertThat(newPlain).matches("sk_live_[0-9a-f]{32}").isNotEqualTo(oldPlain);
        assertThat(rotated.app().app().status()).isEqualTo(AccessAppStatus.ROTATING);
        assertThat(rotated.app().app().version()).isEqualTo(2);
        assertThat(rotated.app().app().appKey()).as("应用标识不变").isEqualTo(appKey);
        // 参数默认 7 天：到 12 月 7 日这一天结束
        assertThat(rotated.app().parallelUntil()).isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(rotated.app().app().rotationEndsAt()).isEqualTo(LocalDateTime.of(2026, 12, 8, 0, 0));
        assertThat(rotated.app().secret().tail()).isEqualTo(newPlain.substring(newPlain.length() - 4));
        assertThat(rotated.app().secretExpiresOn()).isEqualTo(TODAY.plusYears(1));

        List<AccessSecret> all = secrets.listByApp(appId);
        assertThat(all).extracting(AccessSecret::status)
                .containsExactlyInAnyOrder(AccessSecretStatus.ACTIVE, AccessSecretStatus.RETIRING);
        AccessSecret retiring = all.stream().filter(s -> s.status() == AccessSecretStatus.RETIRING).findFirst()
                .orElseThrow();
        assertThat(retiring.secretId()).isEqualTo(first.app().secret().secretId());
        assertThat(retiring.retireAt()).isEqualTo(LocalDateTime.of(2026, 12, 8, 0, 0));

        assertThat(accepted(appKey, oldPlain)).isTrue();
        assertThat(accepted(appKey, newPlain)).isTrue();
        assertSecretNowhere(oldPlain);
        assertSecretNowhere(newPlain);

        assertThat(captured.last().action()).isEqualTo(AuditAction.KEY_ROTATE);
        assertThat(captured.last().before()).containsEntry("状态", "ENABLED")
                .containsEntry("现行的密钥编号", String.valueOf(retiring.secretId()));
        assertThat(captured.last().after()).containsEntry("状态", "ROTATING")
                .containsEntry("现行的密钥编号", String.valueOf(rotated.app().secret().secretId()))
                .containsEntry("并行期里的密钥编号", String.valueOf(retiring.secretId()));
        assertThat(events).extracting(AccessAppEvent::type)
                .containsExactly(AccessAppEvent.Type.CREATED, AccessAppEvent.Type.ROTATION_STARTED);
    }

    @Test
    void 轮换密钥_并行期的天数可以自己选一到十四天_不选用参数中心的值() {
        long first = create(E1, AccessEnv.PROD, "ERP-A1").app().app().appId();
        assertThat(call(admin(E1), () -> service.rotate(first, 1)).app().parallelUntil())
                .isEqualTo(LocalDate.of(2026, 12, 1));
        long second = create(E1, AccessEnv.PROD, "ERP-A2").app().app().appId();
        assertThat(call(admin(E1), () -> service.rotate(second, 14)).app().parallelUntil())
                .isEqualTo(LocalDate.of(2026, 12, 14));

        defaultDays.set(3);
        assertThat(call(admin(E1), () -> service.defaultParallelDays())).isEqualTo(3);
        long third = create(E1, AccessEnv.PROD, "ERP-A3").app().app().appId();
        assertThat(call(admin(E1), () -> service.rotate(third, null)).app().parallelUntil())
                .isEqualTo(LocalDate.of(2026, 12, 3));

        long fourth = create(E1, AccessEnv.PROD, "ERP-A4").app().app().appId();
        as(admin(E1), () -> {
            for (int days : new int[] {0, -1, 15, 365}) {
                assertError(() -> service.rotate(fourth, days), AccessErrorCode.ACCESS_PARALLEL_DAYS_INVALID);
            }
        });
        assertThat(stored(fourth).status()).isEqualTo(AccessAppStatus.ENABLED);
    }

    @Test
    void 轮换中不能再轮换_已停用不能轮换() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        as(admin(E1), () -> {
            service.rotate(appId, null);
            assertError(() -> service.rotate(appId, null), AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED);
            service.disable(appId);
            assertError(() -> service.rotate(appId, null), AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED);
        });
        assertThat(secrets.listByApp(appId)).hasSize(2);
    }

    @Test
    void 并行期一到_旧密钥当时就不能用_不等定时任务_任务跑过以后状态回到启用_旧密钥的密文清掉() {
        Issued first = create(E1, AccessEnv.PROD, "ERP-NC");
        long appId = first.app().app().appId();
        String appKey = first.app().app().appKey();
        String oldPlain = first.secret().reveal();
        String newPlain = call(admin(E1), () -> service.rotate(appId, 7)).secret().reveal();

        // 并行期最后一天的 23:59:59 还能用，任务这时候跑什么都不做
        clock.set(Instant.parse("2026-12-07T15:59:59Z"));
        assertThat(accepted(appKey, oldPlain)).isTrue();
        assertThat(finisher.finishDue(100)).isZero();
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.ROTATING);

        // 过了零点：任务还没跑，旧密钥已经不认了
        clock.set(Instant.parse("2026-12-07T16:00:00Z"));
        assertThat(accepted(appKey, oldPlain)).isFalse();
        assertThat(accepted(appKey, newPlain)).isTrue();
        assertThat(reader.find(appKey).orElseThrow().keys()).hasSize(1);
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.ROTATING);

        audit.clear();
        assertThat(finisher.finishDue(100)).isEqualTo(1);
        AccessApp after = stored(appId);
        assertThat(after.status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(after.rotationEndsAt()).isNull();
        assertThat(after.version()).isEqualTo(3);
        List<AccessSecret> all = secrets.listByApp(appId);
        assertThat(all).extracting(AccessSecret::status)
                .containsExactlyInAnyOrder(AccessSecretStatus.ACTIVE, AccessSecretStatus.RETIRED);
        // 失效的那把：密文和主密钥标识清掉了，只留编号、末四位和时间
        Map<String, Object> retired = db.admin().queryForMap("SELECT secret_cipher, master_key_id, retired_at, "
                + "secret_tail FROM " + db.tables().secret() + " WHERE secret_id = ?",
                first.app().secret().secretId());
        assertThat(retired.get("secret_cipher")).isNull();
        assertThat(retired.get("master_key_id")).isNull();
        assertThat(retired.get("retired_at")).isNotNull();
        assertThat(retired.get("secret_tail")).isEqualTo(oldPlain.substring(oldPlain.length() - 4));
        assertThat(accepted(appKey, oldPlain)).isFalse();
        assertThat(accepted(appKey, newPlain)).isTrue();

        // 留痕：系统任务替这家企业做的，对象是应用
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.KEY_ROTATE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(rows.get(0).actor().enterpriseId()).isEqualTo(E1);
        assertThat(rows.get(0).event().targetEnterpriseId()).isEqualTo(E1);
        assertThat(rows.get(0).event().summary()).isEqualTo("并行期结束，旧密钥失效");
        assertThat(events.get(events.size() - 1).type()).isEqualTo(AccessAppEvent.Type.ROTATION_FINISHED);

        // 再跑一遍没有可做的；回到启用以后可以再轮换
        assertThat(finisher.finishDue(100)).isZero();
        assertThat(call(admin(E1), () -> service.rotate(appId, 1)).app().app().status())
                .isEqualTo(AccessAppStatus.ROTATING);
        assertThat(secrets.listByApp(appId)).extracting(AccessSecret::seq).containsExactlyInAnyOrder(1, 2, 3);
    }

    @Test
    void 到时间执行_一次只处理到期的_每次最多处理指定的个数() {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            long appId = create(E1, AccessEnv.PROD, "ERP-B" + i).app().app().appId();
            ids.add(appId);
            int days = i < 3 ? 1 : 10;
            as(admin(E1), () -> service.rotate(appId, days));
        }
        clock.advance(Duration.ofDays(2));
        assertThat(finisher.finishDue(2)).isEqualTo(2);
        assertThat(finisher.finishDue(2)).isEqualTo(1);
        assertThat(finisher.finishDue(2)).isZero();
        assertThat(ids.stream().map(id -> stored(id).status()).toList()).containsExactly(AccessAppStatus.ENABLED,
                AccessAppStatus.ENABLED, AccessAppStatus.ENABLED, AccessAppStatus.ROTATING, AccessAppStatus.ROTATING);
    }

    @Test
    void 密钥过了有效期_网关读到的凭据里没有能用的密钥_应用的状态不变() {
        Issued issued = create(E1, AccessEnv.PROD, "ERP-NC");
        String appKey = issued.app().app().appKey();
        clock.set(Instant.parse("2027-11-30T15:59:59Z"));
        assertThat(accepted(appKey, issued.secret().reveal())).as("到期日当天还能用").isTrue();
        clock.set(Instant.parse("2027-11-30T16:00:00Z"));
        AccessCredential credential = reader.find(appKey).orElseThrow();
        assertThat(credential.keys()).isEmpty();
        assertThat(credential.hasUsableKey(AccessTime.now(clock))).isFalse();
        assertThat(credential.status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(accepted(appKey, issued.secret().reveal())).isFalse();
    }

    // ------------------------------------------------------------------ 停用和重新启用

    @Test
    void 停用以后密钥立即失效_重新启用以后原来的密钥接着用() {
        Issued issued = create(E1, AccessEnv.PROD, "ERP-NC");
        long appId = issued.app().app().appId();
        String appKey = issued.app().app().appKey();
        String plain = issued.secret().reveal();

        AccessAppView disabled = call(admin(E1), () -> service.disable(appId));
        assertThat(disabled.app().status()).isEqualTo(AccessAppStatus.DISABLED);
        assertThat(disabled.app().disabledBy()).isEqualTo(AccessDisabledBy.ENTERPRISE);
        assertThat(disabled.app().version()).isEqualTo(2);
        AccessCredential credential = reader.find(appKey).orElseThrow();
        assertThat(credential.enabled()).isFalse();
        assertThat(credential.keys()).as("停用的应用不解密、不给密钥").isEmpty();
        assertThat(accepted(appKey, plain)).isFalse();
        assertThat(captured.last().action()).isEqualTo(AuditAction.KEY_DISABLE);
        assertThat(captured.last().before()).containsEntry("状态", "ENABLED");
        assertThat(captured.last().after()).containsEntry("状态", "DISABLED").containsEntry("停用方", "ENTERPRISE");

        as(admin(E1), () -> assertError(() -> service.disable(appId),
                AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED));

        AccessAppView enabled = call(admin(E1), () -> service.enable(appId));
        assertThat(enabled.app().status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(enabled.app().disabledBy()).isNull();
        assertThat(enabled.app().version()).isEqualTo(3);
        assertThat(enabled.secret().secretId()).isEqualTo(issued.app().secret().secretId());
        assertThat(accepted(appKey, plain)).isTrue();
        assertThat(captured.last().action()).isEqualTo(AuditAction.KEY_ENABLE);

        as(admin(E1), () -> assertError(() -> service.enable(appId),
                AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED));
        assertThat(events).extracting(AccessAppEvent::type).containsExactly(AccessAppEvent.Type.CREATED,
                AccessAppEvent.Type.DISABLED, AccessAppEvent.Type.ENABLED);
        assertSecretNowhere(plain);
    }

    @Test
    void 轮换中停用_并行期当场结束_旧密钥失效_重新启用以后只有新密钥能用() {
        Issued first = create(E1, AccessEnv.PROD, "ERP-NC");
        long appId = first.app().app().appId();
        String appKey = first.app().app().appKey();
        String oldPlain = first.secret().reveal();
        String newPlain = call(admin(E1), () -> service.rotate(appId, 7)).secret().reveal();

        AccessAppView disabled = call(admin(E1), () -> service.disable(appId));
        assertThat(disabled.app().status()).isEqualTo(AccessAppStatus.DISABLED);
        assertThat(disabled.app().rotationEndsAt()).isNull();
        assertThat(disabled.parallelUntil()).isNull();
        assertThat(secrets.listByApp(appId)).extracting(AccessSecret::status)
                .containsExactlyInAnyOrder(AccessSecretStatus.ACTIVE, AccessSecretStatus.RETIRED);
        assertThat(accepted(appKey, oldPlain)).isFalse();
        assertThat(accepted(appKey, newPlain)).isFalse();

        // 已停用的不在到期清单里
        clock.advance(Duration.ofDays(30));
        assertThat(finisher.finishDue(100)).isZero();

        as(admin(E1), () -> service.enable(appId));
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(accepted(appKey, oldPlain)).isFalse();
        assertThat(accepted(appKey, newPlain)).isTrue();
    }

    // ------------------------------------------------------------------ 平台运营

    @Test
    void 平台运营_看得到一家企业两个环境的应用和密钥状态_看不到明文_看也留痕() {
        Issued prod = create(E1, AccessEnv.PROD, "ERP-NC");
        Issued sandbox = create(E1, AccessEnv.SANDBOX, "ERP-NC");
        create(E2, AccessEnv.PROD, "ERP-NC");
        audit.clear();

        List<AccessAppView> views = call(operator(OPERATOR), () -> ops.listOf(E1));
        assertThat(views).extracting(view -> view.app().appId())
                .containsExactlyInAnyOrder(prod.app().app().appId(), sandbox.app().app().appId());
        assertThat(views).allSatisfy(view -> {
            assertThat(view.secret().tail()).hasSize(4);
            assertThat(view.secretExpiresOn()).isEqualTo(TODAY.plusYears(1));
        });
        assertThat(views.toString()).doesNotContain(prod.secret().reveal()).doesNotContain(sandbox.secret().reveal());
        assertThat(call(operator(OPERATOR), () -> ops.listOf(9_615_199L))).isEmpty();

        List<InMemoryAuditLogger.Row> queries = audit.of(AuditAction.DATA_QUERY);
        assertThat(queries).hasSize(2);
        assertThat(queries.get(0).event().targetEnterpriseId()).isEqualTo(E1);
        assertThat(queries.get(0).event().objectType()).isEqualTo("ENTERPRISE");
    }

    @Test
    void 平台运营停用的应用_企业自己启用不了_平台填了原因才能停用和启用_留痕带被操作的企业() {
        Issued issued = create(E1, AccessEnv.PROD, "ERP-NC");
        long appId = issued.app().app().appId();
        String appKey = issued.app().app().appKey();

        as(operator(OPERATOR), () -> {
            for (String reason : new String[] {null, "", "   ", "因".repeat(201)}) {
                assertError(() -> ops.disable(E1, appId, reason), AccessErrorCode.ACCESS_REASON_REQUIRED);
            }
            assertError(() -> ops.disable(E2, appId, "企业对不上"), AccessErrorCode.ACCESS_APP_NOT_FOUND);
        });

        AccessAppView disabled = call(operator(OPERATOR), () -> ops.disable(E1, appId, " 密钥疑似泄露，企业来电要求停用 "));
        assertThat(disabled.app().status()).isEqualTo(AccessAppStatus.DISABLED);
        assertThat(disabled.app().disabledBy()).isEqualTo(AccessDisabledBy.OPERATOR);
        assertThat(accepted(appKey, issued.secret().reveal())).isFalse();
        InMemoryAuditLogger.Row row = audit.of(AuditAction.KEY_DISABLE).get(0);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(E1);
        assertThat(row.event().reason()).isEqualTo("密钥疑似泄露，企业来电要求停用");
        assertThat(row.actor().userId()).isEqualTo(OPERATOR);
        assertThat(captured.last().after()).containsEntry("停用方", "OPERATOR");

        as(admin(E1), () -> assertError(() -> service.enable(appId), AccessErrorCode.ACCESS_DISABLED_BY_OPERATOR));
        as(operator(OPERATOR), () -> assertError(() -> ops.enable(E1, appId, " "),
                AccessErrorCode.ACCESS_REASON_REQUIRED));

        AccessAppView enabled = call(operator(OPERATOR), () -> ops.enable(E1, appId, "企业已确认更换部署，恢复"));
        assertThat(enabled.app().status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(accepted(appKey, issued.secret().reveal())).isTrue();
        assertThat(audit.of(AuditAction.KEY_ENABLE).get(0).event().targetEnterpriseId()).isEqualTo(E1);
        assertThat(audit.of(AuditAction.KEY_ENABLE).get(0).event().reason()).isEqualTo("企业已确认更换部署，恢复");
    }

    @Test
    void 企业自己停用的应用_平台不替它启用_启用着的平台也启用不了() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        as(operator(OPERATOR), () -> assertError(() -> ops.enable(E1, appId, "原因"),
                AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED));
        as(admin(E1), () -> service.disable(appId));
        as(operator(OPERATOR), () -> {
            assertError(() -> ops.enable(E1, appId, "原因"), AccessErrorCode.ACCESS_DISABLED_BY_ENTERPRISE);
            assertError(() -> ops.disable(E1, appId, "原因"), AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED);
        });
        assertThat(stored(appId).disabledBy()).isEqualTo(AccessDisabledBy.ENTERPRISE);
    }

    @Test
    void 平台侧的权限_运营和超级管理员可以_别的平台角色和企业的人都不行() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        assertThat(call(platform(OPERATOR, Role.OP_SUPER), () -> ops.listOf(E1))).hasSize(1);
        for (CurrentUser nobody : List.of(platform(OPERATOR, Role.OP_FINANCE), platform(OPERATOR, Role.OP_AUDITOR),
                platform(OPERATOR, Role.OP_MASTER), platform(OPERATOR, Role.OP_QUALITY), admin(E1))) {
            as(nobody, () -> {
                assertError(() -> ops.listOf(E1), CommonErrorCode.FORBIDDEN);
                assertError(() -> ops.disable(E1, appId, "原因"), CommonErrorCode.FORBIDDEN);
                assertError(() -> ops.enable(E1, appId, "原因"), CommonErrorCode.FORBIDDEN);
            });
        }
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.ENABLED);
    }

    // ------------------------------------------------------------------ 白名单

    @Test
    void 白名单_保存的是规范写法_立即生效_版本号加一_关掉以后名单留着() {
        Issued issued = create(E1, AccessEnv.PROD, "ERP-NC");
        long appId = issued.app().app().appId();
        String appKey = issued.app().app().appKey();
        assertThat(reader.find(appKey).orElseThrow().ipAllowed("198.18.0.1")).as("没开白名单都放行").isTrue();

        AccessAppView saved = call(admin(E1), () -> service.updateWhitelist(appId, true,
                List.of(" 203.0.113.24 ", "198.51.100.0/24", "2001:DB8:0:0:0:0:0:1", "203.0.113.24")));
        assertThat(saved.app().whitelistEnabled()).isTrue();
        assertThat(saved.app().whitelist()).containsExactly("203.0.113.24", "198.51.100.0/24", "2001:db8::1");
        assertThat(saved.app().version()).isEqualTo(2);
        assertThat(saved.app().status()).as("不改状态").isEqualTo(AccessAppStatus.ENABLED);

        AccessCredential credential = reader.find(appKey).orElseThrow();
        assertThat(credential.version()).isEqualTo(2);
        assertThat(reader.versionOf(appKey)).contains(2L);
        assertThat(credential.ipAllowed("203.0.113.24")).isTrue();
        assertThat(credential.ipAllowed("198.51.100.77")).isTrue();
        assertThat(credential.ipAllowed("2001:db8::1")).isTrue();
        assertThat(credential.ipAllowed("203.0.113.25")).isFalse();

        assertThat(captured.last().action()).isEqualTo(AuditAction.KEY_WHITELIST_CHANGE);
        assertThat(captured.last().before()).containsEntry("白名单", "未开启").containsEntry("条数", "0");
        assertThat(captured.last().after()).containsEntry("白名单", "已开启").containsEntry("条数", "3");

        AccessAppView off = call(admin(E1), () -> service.updateWhitelist(appId, false,
                List.of("203.0.113.24", "198.51.100.0/24")));
        assertThat(off.app().whitelistEnabled()).isFalse();
        assertThat(off.app().whitelist()).containsExactly("203.0.113.24", "198.51.100.0/24");
        assertThat(reader.find(appKey).orElseThrow().ipAllowed("203.0.113.25")).isTrue();
        assertThat(events.get(events.size() - 1).type()).isEqualTo(AccessAppEvent.Type.WHITELIST_CHANGED);
    }

    @Test
    void 白名单_写得不对的_超过二十条的_开启却没有条目的_都不保存() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        List<String> twentyOne = new ArrayList<>();
        for (int i = 1; i <= 21; i++) {
            twentyOne.add("203.0.113." + i);
        }
        as(admin(E1), () -> {
            assertError(() -> service.updateWhitelist(appId, true, List.of("203.0.113.24", "198.51.100.7/24")),
                    AccessErrorCode.ACCESS_WHITELIST_INVALID);
            assertError(() -> service.updateWhitelist(appId, false, List.of("erp.example.com")),
                    AccessErrorCode.ACCESS_WHITELIST_INVALID);
            assertError(() -> service.updateWhitelist(appId, true, twentyOne),
                    AccessErrorCode.ACCESS_WHITELIST_TOO_MANY);
            assertError(() -> service.updateWhitelist(appId, true, List.of()),
                    AccessErrorCode.ACCESS_WHITELIST_EMPTY);
            assertError(() -> service.updateWhitelist(appId, true, null), AccessErrorCode.ACCESS_WHITELIST_EMPTY);
        });
        assertThat(stored(appId).version()).isEqualTo(1);
        assertThat(stored(appId).whitelist()).isEmpty();
        assertThat(audit.of(AuditAction.KEY_WHITELIST_CHANGE)).isEmpty();
    }

    @Test
    void 白名单_二十条最长的IPv6网段也存得下_已停用的应用也能改() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        List<String> longest = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            longest.add(String.format("2001:db8:aaaa:bbbb:cccc:dddd:eeee:%04x/128", 0xff00 + i));
        }
        as(admin(E1), () -> service.disable(appId));
        AccessAppView saved = call(admin(E1), () -> service.updateWhitelist(appId, true, longest));
        assertThat(saved.app().whitelist()).hasSize(20).isEqualTo(longest);
        assertThat(stored(appId).whitelist()).isEqualTo(longest);
        assertThat(saved.app().status()).isEqualTo(AccessAppStatus.DISABLED);
    }

    // ------------------------------------------------------------------ 沙箱和正式隔离

    @Test
    void 沙箱和正式_应用标识和密钥的开头不同_密钥互不通用_查询按环境分开() {
        Issued prod = create(E1, AccessEnv.PROD, "ERP-NC");
        Issued sandbox = create(E1, AccessEnv.SANDBOX, "ERP-NC");

        assertThat(prod.app().app().appKey()).startsWith("hy");
        assertThat(sandbox.app().app().appKey()).startsWith("sbx");
        assertThat(prod.secret().reveal()).startsWith("sk_live_");
        assertThat(sandbox.secret().reveal()).startsWith("sk_test_");
        assertThat(prod.app().secretPrefix()).isEqualTo("sk_live_");
        assertThat(sandbox.app().secretPrefix()).isEqualTo("sk_test_");

        // 查询按环境分开
        as(admin(E1), () -> {
            assertThat(service.list(AccessEnv.PROD)).extracting(view -> view.app().appId())
                    .containsExactly(prod.app().app().appId());
            assertThat(service.list(AccessEnv.SANDBOX)).extracting(view -> view.app().appId())
                    .containsExactly(sandbox.app().app().appId());
        });

        // 网关读到的凭据带着环境：沙箱的应用标识读出来是沙箱的，网关拿它和请求打到的地址比对
        AccessCredential prodCredential = reader.find(prod.app().app().appKey()).orElseThrow();
        AccessCredential sandboxCredential = reader.find(sandbox.app().app().appKey()).orElseThrow();
        assertThat(prodCredential.env()).isEqualTo(AccessEnv.PROD);
        assertThat(sandboxCredential.env()).isEqualTo(AccessEnv.SANDBOX);

        // 密钥互不通用：沙箱的密钥验不过正式的应用，反过来也一样
        LocalDateTime now = AccessTime.now(clock);
        assertThat(prodCredential.signatureValid(SIGNING, sign(prod.secret().reveal()), now)).isTrue();
        assertThat(prodCredential.signatureValid(SIGNING, sign(sandbox.secret().reveal()), now)).isFalse();
        assertThat(sandboxCredential.signatureValid(SIGNING, sign(sandbox.secret().reveal()), now)).isTrue();
        assertThat(sandboxCredential.signatureValid(SIGNING, sign(prod.secret().reveal()), now)).isFalse();

        // 一个环境里的操作不影响另一个环境
        as(admin(E1), () -> {
            service.rotate(sandbox.app().app().appId(), 1);
            service.disable(sandbox.app().app().appId());
        });
        assertThat(stored(prod.app().app().appId()).status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(stored(prod.app().app().appId()).version()).isEqualTo(1);
        assertThat(accepted(prod.app().app().appKey(), prod.secret().reveal())).isTrue();

        // 库里每一行都带着环境标记，密钥的环境和它的应用一致
        assertThat(db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().secret() + " s JOIN "
                + db.tables().app() + " a ON a.app_id = s.app_id WHERE s.env <> a.env "
                + "OR s.enterprise_id <> a.enterprise_id", Long.class)).isZero();
    }

    @Test
    void 没有这个应用标识_网关读到的是空() {
        assertThat(reader.find("hy00000000000000")).isEmpty();
        assertThat(reader.versionOf("hy00000000000000")).isEmpty();
    }

    // ------------------------------------------------------------------ 并发

    @Test
    void 同时轮换同一个应用_只有一个成_另一个报状态冲突_不会多出一把密钥() throws Exception {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Object> task = () -> {
                    go.await();
                    try {
                        return call(admin(E1), () -> service.rotate(appId, 7));
                    } catch (BizException e) {
                        return e.errorCode();
                    }
                };
                results.add(pool.submit(task));
            }
            go.countDown();
            int succeeded = 0;
            for (Future<Object> result : results) {
                Object outcome = result.get(60, TimeUnit.SECONDS);
                if (outcome instanceof Issued) {
                    succeeded++;
                } else {
                    assertThat(outcome).isIn(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT,
                            AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED);
                }
            }
            assertThat(succeeded).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.ROTATING);
        assertThat(stored(appId).version()).isEqualTo(2);
        assertThat(secrets.listByApp(appId)).extracting(AccessSecret::status)
                .containsExactlyInAnyOrder(AccessSecretStatus.ACTIVE, AccessSecretStatus.RETIRING);
    }

    @Test
    void 拿着旧的状态去改_改不成_报状态冲突_留痕里记成失败() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        AccessApp stale = stored(appId);
        as(admin(E1), () -> service.updateWhitelist(appId, true, List.of("203.0.113.24")));
        audit.clear();

        as(admin(E1), () -> assertError(() -> support.disable(stale, AccessDisabledBy.ENTERPRISE, null, false),
                AccessErrorCode.ACCESS_APP_STATUS_CONFLICT));
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(audit.of(AuditAction.KEY_DISABLE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 到时间执行和停用撞上_只有一边成_不会把停用的应用放回启用() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        as(admin(E1), () -> service.rotate(appId, 1));
        clock.advance(Duration.ofDays(3));
        AccessApp due = stored(appId);
        as(admin(E1), () -> service.disable(appId));

        // 任务读到的是停用之前的样子
        assertThat(apps.dueRotations(AccessTime.now(clock), 10)).isEmpty();
        com.sdp.common.audit.AuditActors.runAs(
                com.sdp.common.audit.AuditActor.systemOnBehalfOf(E1, AccessRotationFinisher.TASK),
                () -> assertError(() -> support.finishRotation(due), AccessErrorCode.ACCESS_APP_STATUS_CONFLICT));
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.DISABLED);
    }

    @Test
    void 留痕写不进去_什么都不改() {
        long appId = create(E1, AccessEnv.PROD, "ERP-NC").app().app().appId();
        audit.failWrites(true);
        as(admin(E1), () -> {
            assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> service.rotate(appId, null)))
                    .isInstanceOf(BizException.class);
            assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> service.disable(appId)))
                    .isInstanceOf(BizException.class);
            assertThat(org.assertj.core.api.Assertions.catchThrowable(
                    () -> service.create(AccessEnv.PROD, "x", "ERP-X", "x", 1))).isInstanceOf(BizException.class);
        });
        audit.failWrites(false);
        assertThat(stored(appId).status()).isEqualTo(AccessAppStatus.ENABLED);
        assertThat(stored(appId).version()).isEqualTo(1);
        assertThat(secrets.listByApp(appId)).hasSize(1);
        assertThat(db.admin().queryForObject("SELECT COUNT(*) FROM " + db.tables().app(), Long.class)).isEqualTo(1);
    }
}
