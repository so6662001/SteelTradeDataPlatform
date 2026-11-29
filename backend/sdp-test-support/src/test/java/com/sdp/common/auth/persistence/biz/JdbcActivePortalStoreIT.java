package com.sdp.common.auth.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.context.PortalSide;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import com.sdp.testsupport.it.ItDb;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * “现在在哪一端”的存取，连真的 TiDB。用一张和正式的 identity_active_portal 结构相同的临时表，不动正式的表。
 * 被测的代码用业务后台自己的账号（sdp_biz）连库。
 */
@SdpIntegrationTest
class JdbcActivePortalStoreIT {

    private static final String TABLE = "it_identity_active_portal";

    private static JdbcTemplate admin;
    private static JdbcActivePortalStore store;
    private static JdbcTemplate bizJdbc;

    @BeforeAll
    static void createTable() {
        ItDb.createLike(SdpDatabase.BIZ, "biz/V10__identity_active_portal.sql", "identity_active_portal", TABLE);
        admin = ItDb.admin(SdpDatabase.BIZ);
        bizJdbc = ItDb.as(SdpApp.BIZ_API.transactionalAccount(), SdpDatabase.BIZ);
        store = new JdbcActivePortalStore(bizJdbc, TABLE);
    }

    @AfterAll
    static void dropTable() {
        ItDb.drop(SdpDatabase.BIZ, TABLE);
    }

    @BeforeEach
    void clean() {
        admin.execute("TRUNCATE TABLE " + TABLE);
    }

    @Test
    void 没有切换过的账号查不到记录() {
        assertThat(store.find(9200021L, 9100021L)).isEmpty();
    }

    @Test
    void 记下以后能查到_再切换是改同一行不是加一行() {
        store.save(9200021L, 9100021L, PortalSide.UPSTREAM);
        assertThat(store.find(9200021L, 9100021L)).contains(PortalSide.UPSTREAM);

        store.save(9200021L, 9100021L, PortalSide.DOWNSTREAM);
        assertThat(store.find(9200021L, 9100021L)).contains(PortalSide.DOWNSTREAM);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + TABLE, Long.class)).isEqualTo(1L);
        assertThat(admin.queryForObject("SELECT updated_at IS NOT NULL FROM " + TABLE, Boolean.class)).isTrue();
    }

    @Test
    void 不同的人_不同企业的同一个用户标识_互不影响() {
        store.save(9200021L, 9100021L, PortalSide.UPSTREAM);
        store.save(9200021L, 9100022L, PortalSide.DOWNSTREAM);
        store.save(9200099L, 9100021L, PortalSide.DOWNSTREAM);

        assertThat(store.find(9200021L, 9100021L)).contains(PortalSide.UPSTREAM);
        assertThat(store.find(9200021L, 9100022L)).contains(PortalSide.DOWNSTREAM);
        assertThat(store.find(9200099L, 9100021L)).contains(PortalSide.DOWNSTREAM);
        assertThat(store.find(9200099L, 9100022L)).isEmpty();
    }

    @Test
    void 平台运营后台不是可以记的端() {
        assertThatThrownBy(() -> store.save(9200021L, 9100021L, PortalSide.PLATFORM))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + TABLE, Long.class)).isZero();
    }

    @Test
    void 表里出现不认识的值时当作没有记录() {
        admin.update("INSERT INTO " + TABLE + " (enterprise_id, user_id, side, updated_at) VALUES (?, ?, ?, NOW(3))",
                9200021L, 9100021L, "SUPERUSER");
        assertThat(store.find(9200021L, 9100021L)).isEmpty();
    }

    @Test
    void 表名只能是字母数字下划线() {
        assertThatThrownBy(() -> new JdbcActivePortalStore(bizJdbc, "t; DROP TABLE x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 性能自检：每个双身份账号的请求都要查一次，必须是按主键的点查。
     * 造两万行（远多于实际会有的双身份账号数）、更新统计信息以后看执行计划，并量一下耗时。
     */
    @Test
    void 两万行时查询是按主键的点查_不扫表() {
        int enterprises = 200;
        int usersPerEnterprise = 100;
        for (int enterprise = 0; enterprise < enterprises; enterprise++) {
            StringBuilder sql = new StringBuilder("INSERT INTO " + TABLE
                    + " (enterprise_id, user_id, side, updated_at) VALUES ");
            List<Object> args = new ArrayList<>();
            for (int user = 0; user < usersPerEnterprise; user++) {
                sql.append(user == 0 ? "" : ",").append("(?,?,?,NOW(3))");
                args.add(5_000_000L + enterprise);
                args.add(7_000_000L + user);
                args.add(user % 2 == 0 ? "UPSTREAM" : "DOWNSTREAM");
            }
            admin.update(sql.toString(), args.toArray());
        }
        admin.execute("ANALYZE TABLE " + TABLE);

        ExplainGuard guard = new ExplainGuard((sql, args) -> bizJdbc.queryForList(sql, args));
        Plan plan = guard.analyze(store.selectSql(), 5_000_123L, 7_000_045L);
        plan.assertOk(1);
        assertThat(plan.operators()).extracting(ExplainGuard.Operator::name).containsExactly("Point_Get");
        assertThat(store.find(5_000_123L, 7_000_045L)).contains(PortalSide.DOWNSTREAM);

        int rounds = 300;
        long[] nanos = new long[rounds];
        for (int i = 0; i < rounds; i++) {
            long start = System.nanoTime();
            store.find(5_000_000L + (i * 7) % enterprises, 7_000_000L + (i * 13) % usersPerEnterprise);
            nanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(nanos);
        double p50 = nanos[rounds / 2] / 1_000_000.0;
        double p95 = nanos[(int) (rounds * 0.95)] / 1_000_000.0;
        System.out.printf("identity_active_portal 点查（每次新建连接，20000 行）：p50=%.2f ms，p95=%.2f ms%n", p50, p95);
        // ItDb 每次查询都新建连接，这里的耗时大部分是建连接；正式运行走连接池会更快。上限只用来发现扫表这类数量级的问题
        assertThat(p95).as("点查的 p95 耗时（毫秒）").isLessThan(200.0);
    }
}
