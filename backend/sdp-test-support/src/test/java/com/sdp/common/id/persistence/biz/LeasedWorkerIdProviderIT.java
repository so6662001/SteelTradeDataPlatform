package com.sdp.common.id.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.id.IdGenerationException;
import com.sdp.common.id.SnowflakeIdGenerator;
import com.sdp.common.id.WorkerGrant;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.it.ItDb;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 机器号租约，连真的 TiDB。用一张和正式的 sys_worker_lease 结构相同的临时表，不动正式的表。
 */
@SdpIntegrationTest
class LeasedWorkerIdProviderIT {

    private static final String TABLE = "it_worker_lease";
    private static final Duration TTL = Duration.ofSeconds(30);

    private static JdbcTemplate jdbc;
    private static JdbcTemplate admin;

    private final List<LeasedWorkerIdProvider> created = new ArrayList<>();
    private final AtomicLong clock = new AtomicLong(System.currentTimeMillis());

    @BeforeAll
    static void createTable() {
        ItDb.createLike(SdpDatabase.BIZ, "biz/V1__sys_worker_lease.sql", "sys_worker_lease", TABLE);
        admin = ItDb.admin(SdpDatabase.BIZ);
        jdbc = ItDb.as(SdpApp.BIZ_API.transactionalAccount(), SdpDatabase.BIZ);
    }

    @AfterAll
    static void dropTable() {
        ItDb.drop(SdpDatabase.BIZ, TABLE);
    }

    @BeforeEach
    void clean() {
        admin.execute("TRUNCATE TABLE " + TABLE);
    }

    @AfterEach
    void releaseAll() {
        created.forEach(provider -> provider.release(0));
    }

    private LeasedWorkerIdProvider provider() {
        LeasedWorkerIdProvider provider = new LeasedWorkerIdProvider(jdbc, "sdp-it", TTL, clock::get, TABLE);
        created.add(provider);
        return provider;
    }

    private void expire(int workerId) {
        admin.update("UPDATE " + TABLE + " SET expires_at = DATE_SUB(NOW(3), INTERVAL 1 SECOND) WHERE worker_id = ?",
                workerId);
    }

    @Test
    void 多个实例各拿到不同的机器号() {
        Set<Integer> ids = new HashSet<>();
        for (int i = 0; i < 5; i++) {
            ids.add(provider().grant(clock.get()).workerId());
        }
        assertThat(ids).containsExactlyInAnyOrder(0, 1, 2, 3, 4);
        assertThat(admin.queryForObject("SELECT COUNT(DISTINCT holder) FROM " + TABLE, Integer.class)).isEqualTo(5);
    }

    @Test
    void 多个实例同时来租_也各不相同() throws Exception {
        int instances = 6;
        Set<Integer> ids = ConcurrentHashMap.newKeySet();
        List<Throwable> errors = new ArrayList<>();
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < instances; i++) {
            LeasedWorkerIdProvider provider = provider();
            Thread thread = new Thread(() -> {
                try {
                    start.await();
                    ids.add(provider.grant(clock.get()).workerId());
                } catch (Throwable e) {
                    synchronized (errors) {
                        errors.add(e);
                    }
                }
            });
            threads.add(thread);
            thread.start();
        }
        start.countDown();
        for (Thread thread : threads) {
            thread.join();
        }
        assertThat(errors).isEmpty();
        assertThat(ids).hasSize(instances);
    }

    @Test
    void 同一个实例反复取_是同一个机器号_不反复访问数据库续约() {
        LeasedWorkerIdProvider provider = provider();
        WorkerGrant first = provider.grant(clock.get());
        String updatedAt = admin.queryForObject("SELECT updated_at FROM " + TABLE, String.class);
        for (int i = 0; i < 100; i++) {
            assertThat(provider.grant(clock.get() + i)).isEqualTo(first);
        }
        assertThat(admin.queryForObject("SELECT updated_at FROM " + TABLE, String.class)).isEqualTo(updatedAt);
        assertThat(first.ceilingMillis()).isEqualTo(clock.get() + TTL.toMillis());
        assertThat(admin.queryForObject("SELECT last_ts_ms FROM " + TABLE, Long.class))
                .isEqualTo(first.ceilingMillis());
    }

    @Test
    void 租约没到期时别的实例接手不了() {
        assertThat(provider().grant(clock.get()).workerId()).isZero();
        assertThat(provider().grant(clock.get()).workerId()).isEqualTo(1);
    }

    @Test
    void 归还以后别的实例可以马上接手_并且从上一个持有者实际用到的时间戳之后开始() throws Exception {
        LeasedWorkerIdProvider first = provider();
        assertThat(first.grant(clock.get()).workerId()).isZero();
        long lastUsed = clock.get() + 5;
        first.release(lastUsed);
        assertThatThrownBy(() -> first.grant(clock.get())).isInstanceOf(IdGenerationException.class);

        Thread.sleep(20);
        clock.addAndGet(20);
        WorkerGrant second = provider().grant(clock.get());
        assertThat(second.workerId()).isZero();
        assertThat(second.floorMillis()).isEqualTo(lastUsed);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + TABLE, Integer.class)).isEqualTo(1);
    }

    @Test
    void 实例失联_租约到期后别的实例接手_从上一个持有者登记的上限之后开始() {
        LeasedWorkerIdProvider dead = provider();
        WorkerGrant old = dead.grant(clock.get());
        expire(old.workerId());
        // 本机时钟已经过了上一个持有者登记的上限
        clock.set(old.ceilingMillis() + 1);

        WorkerGrant taken = provider().grant(clock.get());
        assertThat(taken.workerId()).isEqualTo(old.workerId());
        assertThat(taken.floorMillis()).isEqualTo(old.ceilingMillis());
    }

    @Test
    void 上一个持有者登记的上限还没过去_不接手它_另占一个新的机器号() {
        LeasedWorkerIdProvider dead = provider();
        WorkerGrant old = dead.grant(clock.get());
        expire(old.workerId());
        // 本机时钟比上一个持有者慢，还没到它登记的上限

        WorkerGrant other = provider().grant(clock.get());
        assertThat(other.workerId()).isNotEqualTo(old.workerId());
    }

    @Test
    void 被别人接手以后_原来的实例续约失败_改用新的机器号_不会两个实例用同一个() {
        LeasedWorkerIdProvider slow = provider();
        WorkerGrant old = slow.grant(clock.get());
        expire(old.workerId());
        clock.set(old.ceilingMillis() + 1);
        WorkerGrant taken = provider().grant(clock.get());
        assertThat(taken.workerId()).isEqualTo(old.workerId());

        // 原来的实例还以为自己拿着：没超过上限时仍用旧的授权，但它用的时间戳都在接手者的起点之前
        assertThat(slow.grant(old.ceilingMillis()).workerId()).isEqualTo(old.workerId());
        assertThat(old.ceilingMillis()).isLessThanOrEqualTo(taken.floorMillis());
        // 一超过上限就要续约，续不上，换一个机器号
        WorkerGrant renewed = slow.grant(clock.get());
        assertThat(renewed.workerId()).isNotEqualTo(taken.workerId());
    }

    @Test
    void 定时续约把到期时间和登记的上限往后推() {
        LeasedWorkerIdProvider provider = provider();
        WorkerGrant first = provider.grant(clock.get());
        clock.addAndGet(10_000);
        provider.heartbeat();
        WorkerGrant renewed = provider.grant(clock.get());
        assertThat(renewed.workerId()).isEqualTo(first.workerId());
        assertThat(renewed.ceilingMillis()).isEqualTo(first.ceilingMillis() + 10_000);
        assertThat(admin.queryForObject("SELECT last_ts_ms FROM " + TABLE, Long.class))
                .isEqualTo(renewed.ceilingMillis());
        assertThat(admin.queryForObject("SELECT expires_at > NOW(3) FROM " + TABLE, Integer.class)).isEqualTo(1);
    }

    @Test
    void 一千零二十四个机器号都被占着_租不到_明确报错() {
        StringBuilder sql = new StringBuilder("INSERT INTO " + TABLE
                + " (worker_id, holder, app_name, expires_at, last_ts_ms, updated_at) VALUES ");
        for (int i = 0; i <= SnowflakeIdGenerator.MAX_WORKER_ID; i++) {
            sql.append(i > 0 ? "," : "").append("(").append(i)
                    .append(",'someone','sdp-it',DATE_ADD(NOW(3), INTERVAL 1 HOUR),0,NOW(3))");
        }
        admin.execute(sql.toString());
        assertThatThrownBy(() -> provider().grant(clock.get())).isInstanceOf(IdGenerationException.class)
                .hasMessageContaining("租不到机器号");
    }

    @Test
    void 表里不是零到一千零二十三的行不会被当成机器号() {
        admin.update("INSERT INTO " + TABLE + " (worker_id, holder, app_name, expires_at, last_ts_ms, updated_at) "
                + "VALUES (-5, 'probe', 'x', DATE_SUB(NOW(3), INTERVAL 1 HOUR), 0, NOW(3)), "
                + "(5000, 'probe', 'x', DATE_SUB(NOW(3), INTERVAL 1 HOUR), 0, NOW(3))");
        assertThat(provider().grant(clock.get()).workerId()).isZero();
    }

    @Test
    void 两个实例各自生成标识_合在一起没有重复() {
        SnowflakeIdGenerator a = new SnowflakeIdGenerator(provider());
        SnowflakeIdGenerator b = new SnowflakeIdGenerator(provider());
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < 20_000; i++) {
            assertThat(seen.add(a.nextId())).isTrue();
            assertThat(seen.add(b.nextId())).isTrue();
        }
        Set<Integer> workers = new HashSet<>();
        seen.forEach(id -> workers.add(SnowflakeIdGenerator.workerIdOf(id)));
        assertThat(workers).containsExactlyInAnyOrder(0, 1);
    }

    @Test
    void 实例关闭后重新启动_接着用同一个机器号_新标识都比旧标识大() throws Exception {
        LeasedWorkerIdProvider firstProvider = new LeasedWorkerIdProvider(jdbc, "sdp-it", TTL,
                System::currentTimeMillis, TABLE);
        SnowflakeIdGenerator first = new SnowflakeIdGenerator(firstProvider);
        long lastOld = 0;
        for (int i = 0; i < 5_000; i++) {
            lastOld = first.nextId();
        }
        first.close();
        Thread.sleep(5);

        LeasedWorkerIdProvider secondProvider = new LeasedWorkerIdProvider(jdbc, "sdp-it", TTL,
                System::currentTimeMillis, TABLE);
        created.add(secondProvider);
        SnowflakeIdGenerator second = new SnowflakeIdGenerator(secondProvider);
        long firstNew = second.nextId();
        assertThat(SnowflakeIdGenerator.workerIdOf(firstNew)).isEqualTo(SnowflakeIdGenerator.workerIdOf(lastOld));
        assertThat(firstNew).isGreaterThan(lastOld);
    }

    @Test
    void 业务库连不上_生成不了标识_明确报错_不带连接信息() {
        JdbcTemplate broken = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:1/sdp_biz?connectTimeout=500", "sdp_biz", "wrong"));
        LeasedWorkerIdProvider provider = new LeasedWorkerIdProvider(broken, "sdp-it", TTL, clock::get, TABLE);
        assertThatThrownBy(() -> provider.grant(clock.get())).isInstanceOf(IdGenerationException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("127.0.0.1").doesNotContain("wrong"));
    }

    @Test
    void 六个应用各用自己的账号在正式的租约表上都能租到机器号并生成标识() {
        // 这一条用正式的表，验证表级授权够用。占用者的名字以 it_ 开头，结束时由迁移账号清掉
        String appName = "it_e2e";
        try {
            Set<Integer> workerIds = new HashSet<>();
            for (SdpApp app : SdpApp.values()) {
                JdbcTemplate own = ItDb.as(app.transactionalAccount(), SdpDatabase.BIZ);
                LeasedWorkerIdProvider provider = new LeasedWorkerIdProvider(own, appName, TTL);
                try (SnowflakeIdGenerator generator = new SnowflakeIdGenerator(provider)) {
                    long id = generator.nextId();
                    assertThat(id).as("%s 生成的标识", app.artifactId()).isPositive();
                    workerIds.add(SnowflakeIdGenerator.workerIdOf(id));
                }
            }
            // 上一个归还以后，下一个可以接着用同一个机器号；六个账号都在表里留下过记录
            assertThat(workerIds).isNotEmpty();
            assertThat(admin.queryForObject("SELECT COUNT(*) FROM sys_worker_lease WHERE app_name = ? "
                    + "AND expires_at <= NOW(3)", Integer.class, appName)).as("都已归还").isEqualTo(workerIds.size());
            // 除了对业务库有库级权限的 sdp_biz，应用账号删不了租约
            JdbcTemplate gateway = ItDb.as(SdpApp.GATEWAY.transactionalAccount(), SdpDatabase.BIZ);
            assertThatThrownBy(() -> gateway.update("DELETE FROM sys_worker_lease WHERE app_name = ?", appName))
                    .hasStackTraceContaining("denied");
        } finally {
            admin.update("DELETE FROM sys_worker_lease WHERE app_name LIKE 'it\\_%'");
        }
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM sys_worker_lease WHERE app_name LIKE 'it\\_%'",
                Integer.class)).isZero();
    }
}
