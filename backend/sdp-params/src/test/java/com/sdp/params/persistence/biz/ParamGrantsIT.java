package com.sdp.params.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import com.sdp.common.app.SdpApp;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.params.CachedParamReader;
import com.sdp.params.ParamClock;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 六个应用的数据库账号对参数中心三张正式表各能做什么，用真的账号在真的表上试。
 *
 * <p>写的语句都带 WHERE 1 = 0 并且在事务里回滚：有权限时一行也不动，没权限时在检查权限这一步就被拒绝。
 *
 * <p>读的语句要点到列。环境里这个版本的 TiDB（v8.5.8）对一列都不引用的查询（SELECT 1 FROM 表、大写的 COUNT(*)）
 * 不检查表的查询权限，没有授权的账号也数得出行数（读不到内容）；用那样的语句试，试不出有没有授权。
 */
@SdpIntegrationTest
class ParamGrantsIT {

    private static final String CHANGE = "param_change";
    private static final String EFFECTIVE = "param_effective";
    private static final String RULE = "param_rule_effective";
    private static final List<String> TABLES = List.of(CHANGE, EFFECTIVE, RULE);

    /** 只有表级授权的四个账号。 */
    private static final Set<SdpApp> TABLE_LEVEL = EnumSet.of(SdpApp.GATEWAY, SdpApp.PROCESSOR,
            SdpApp.UPSTREAM_API, SdpApp.DOWNSTREAM_API);

    private static boolean canRead(SdpApp app, String table) {
        return app == SdpApp.BIZ_API || app == SdpApp.AGGREGATOR || table.equals(EFFECTIVE);
    }

    private static boolean canWrite(SdpApp app) {
        return app == SdpApp.BIZ_API;
    }

    private static void expect(SdpApp app, String what, String sql, boolean allowed) {
        JdbcTemplate jdbc = ParamsItDb.as(app);
        try {
            ParamsItDb.transaction(jdbc).executeWithoutResult(status -> {
                status.setRollbackOnly();
                jdbc.execute(sql);
            });
        } catch (DataAccessException e) {
            if (allowed) {
                fail(app.transactionalAccount() + " 应当能" + what + "，却被拒绝了：" + e.getMessage());
            }
            Throwable root = e.getMostSpecificCause();
            assertThat(root).as("%s %s", app.transactionalAccount(), what).isInstanceOf(SQLException.class);
            // 1142：这个账号对这张表没有这种操作的权限；1143：对语句里点到的列没有
            assertThat(((SQLException) root).getErrorCode()).as("%s %s：%s", app.transactionalAccount(), what,
                    root.getMessage()).isIn(1142, 1143);
            return;
        }
        assertThat(allowed).as("%s 不应当能%s", app.transactionalAccount(), what).isTrue();
    }

    @Test
    void 读_四个表级账号只读得到生效的平台参数_聚合和业务后台三张都读得到() {
        for (SdpApp app : SdpApp.values()) {
            for (String table : TABLES) {
                expect(app, "读 " + table, "SELECT param_type, object_key FROM " + table + " LIMIT 1",
                        canRead(app, table));
            }
        }
        for (SdpApp app : TABLE_LEVEL) {
            assertThat(canRead(app, CHANGE)).isFalse();
            assertThat(canRead(app, RULE)).isFalse();
        }
    }

    @Test
    void 写_只有业务后台的账号能增_改_删_其余五个账号三张表都写不了() {
        for (SdpApp app : SdpApp.values()) {
            for (String table : TABLES) {
                boolean allowed = canWrite(app);
                expect(app, "往 " + table + " 里插入",
                        "INSERT INTO " + table + " SELECT * FROM " + table + " WHERE 1 = 0", allowed);
                expect(app, "更新 " + table, "UPDATE " + table + " SET updated_at = updated_at WHERE 1 = 0", allowed);
                expect(app, "删除 " + table + " 的行", "DELETE FROM " + table + " WHERE 1 = 0", allowed);
            }
        }
    }

    @Test
    void 六个应用的账号都能通过读参数的组件读到正式表里此刻生效的平台参数() {
        for (SdpApp app : SdpApp.values()) {
            CachedParamReader reader = new CachedParamReader(new JdbcParamEffectiveStore(ParamsItDb.as(app)),
                    new ParamClock(Clock.systemUTC()), Duration.ofSeconds(5));
            ParamSnapshot snapshot = reader.fresh();
            // 取值是共用环境里此刻生效的，不一定是默认值；只核对读得到，而且在 PRD 给的范围里
            assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_K)).as(app.transactionalAccount())
                    .isBetween(3, 50);
            assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_N_MIN)).as(app.transactionalAccount())
                    .isBetween(5, 200);
        }
    }

    @Test
    void 授权脚本里参数中心的表只有四条授权_都是只给查询生效的平台参数() throws IOException {
        List<String> grants = Files.readAllLines(SdpTestEnv.get().repoRoot()
                .resolve("deploy/init/tidb/90-table-grants.sql"), StandardCharsets.UTF_8).stream()
                .map(String::strip)
                .filter(line -> line.toUpperCase().startsWith("GRANT ") && line.contains("sdp_biz.param_"))
                .toList();
        assertThat(grants).containsExactlyInAnyOrder(
                "GRANT SELECT ON sdp_biz.param_effective TO 'sdp_gateway'@'%';",
                "GRANT SELECT ON sdp_biz.param_effective TO 'sdp_processor'@'%';",
                "GRANT SELECT ON sdp_biz.param_effective TO 'sdp_upstream'@'%';",
                "GRANT SELECT ON sdp_biz.param_effective TO 'sdp_downstream'@'%';");
    }
}
