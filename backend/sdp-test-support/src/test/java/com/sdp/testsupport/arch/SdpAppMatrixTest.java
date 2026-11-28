package com.sdp.testsupport.arch;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 代码规则里“哪个应用能用哪个库”要和架构文档、数据库账号授权脚本对得上。
 * 两边任何一边单独改了，这个测试会失败。
 */
class SdpAppMatrixTest {

    private static final Map<String, SdpApp> TIDB_ACCOUNT_TO_APP = Map.of(
            "sdp_gateway", SdpApp.GATEWAY,
            "sdp_processor", SdpApp.PROCESSOR,
            "sdp_aggregator", SdpApp.AGGREGATOR,
            "sdp_upstream", SdpApp.UPSTREAM_API,
            "sdp_downstream", SdpApp.DOWNSTREAM_API,
            "sdp_biz", SdpApp.BIZ_API);

    private static final Map<String, SdpDatabase> TIDB_SCHEMA_TO_DATABASE = Map.of(
            "sdp_biz", SdpDatabase.BIZ,
            "sdp_audit", SdpDatabase.AUDIT,
            "sdp_detail", SdpDatabase.DETAIL,
            "sdp_pool", SdpDatabase.POOL);

    private static final Pattern TIDB_GRANT = Pattern.compile(
            "(?im)^\\s*GRANT\\s+.+?\\s+ON\\s+`?(\\w+)`?\\.\\S+\\s+TO\\s+'(\\w+)'");
    private static final Pattern CREATE_USER = Pattern.compile("(?im)^\\s*CREATE\\s+USER\\s+(?:IF NOT EXISTS\\s+)?'(\\w+)'");

    /** 架构文档 2.2 节的表和 PRD 05 第 8 节的三条边界。 */
    @Test
    void 各应用能用的库和架构文档一致() {
        assertThat(SdpApp.GATEWAY.allowedDatabases()).containsExactly(SdpDatabase.BIZ);
        assertThat(SdpApp.PROCESSOR.allowedDatabases())
                .containsExactly(SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.DETAIL);
        assertThat(SdpApp.AGGREGATOR.allowedDatabases()).containsExactlyElementsOf(EnumSet.allOf(SdpDatabase.class));
        assertThat(SdpApp.UPSTREAM_API.allowedDatabases())
                .containsExactly(SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.POOL, SdpDatabase.FACT);
        assertThat(SdpApp.DOWNSTREAM_API.allowedDatabases())
                .containsExactly(SdpDatabase.BIZ, SdpDatabase.AUDIT, SdpDatabase.DETAIL);
        assertThat(SdpApp.BIZ_API.allowedDatabases()).containsExactly(SdpDatabase.BIZ, SdpDatabase.AUDIT);
    }

    @Test
    void 三条边界_上游碰不到明细_渠道带动碰不到明细和数据池结果和事实_事实库只给聚合和上游() {
        assertThat(SdpApp.UPSTREAM_API.forbiddenDatabases()).contains(SdpDatabase.DETAIL);
        assertThat(SdpApp.BIZ_API.forbiddenDatabases())
                .contains(SdpDatabase.DETAIL, SdpDatabase.POOL, SdpDatabase.FACT);
        for (SdpApp app : SdpApp.values()) {
            boolean mayUseFact = app == SdpApp.AGGREGATOR || app == SdpApp.UPSTREAM_API;
            assertThat(app.allowedDatabases().contains(SdpDatabase.FACT)).as(app.artifactId()).isEqualTo(mayUseFact);
        }
    }

    /** 交易库的授权脚本里，应用账号被授权的库，必须在代码规则允许的范围内。 */
    @Test
    void 交易库账号的授权不超出代码规则允许的库() throws IOException {
        Path dir = repoRoot().resolve("deploy/init/tidb");
        int checked = 0;
        Set<String> accounts = new TreeSet<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".sql")).sorted().toList()) {
                String sql = Files.readString(file, StandardCharsets.UTF_8);
                Matcher matcher = TIDB_GRANT.matcher(sql);
                while (matcher.find()) {
                    String schema = matcher.group(1);
                    String account = matcher.group(2);
                    SdpApp app = TIDB_ACCOUNT_TO_APP.get(account);
                    if (app == null) {
                        // 不属于任何应用的账号：只能是迁移账号和调度账号
                        assertThat(account).as("授权脚本 %s 里出现了不认识的账号", file.getFileName())
                                .isIn("sdp_migrator", "xxl_job");
                        continue;
                    }
                    SdpDatabase database = TIDB_SCHEMA_TO_DATABASE.get(schema);
                    assertThat(database).as("%s 被授权了应用不该用的库 %s（%s）", account, schema, file.getFileName())
                            .isNotNull();
                    assertThat(app.allowedDatabases())
                            .as("%s 在 %s 里被授权了 %s，但代码规则不允许 %s 用这个库",
                                    account, file.getFileName(), schema, app.artifactId())
                            .contains(database);
                    accounts.add(account);
                    checked++;
                }
            }
        }
        assertThat(checked).as("没有从授权脚本里读到任何授权语句，检查脚本位置或写法").isGreaterThanOrEqualTo(10);
        assertThat(accounts).contains("sdp_processor", "sdp_aggregator", "sdp_upstream", "sdp_downstream", "sdp_biz");
    }

    /** 分析库只有两个账号，分别给聚合和上游的引擎模块用；别的应用没有分析库账号。 */
    @Test
    void 分析库只有读和写两个账号() throws IOException {
        Path dir = repoRoot().resolve("deploy/init/starrocks");
        Set<String> accounts = new TreeSet<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".sql")).toList()) {
                Matcher matcher = CREATE_USER.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (matcher.find()) {
                    accounts.add(matcher.group(1));
                }
            }
        }
        assertThat(accounts).containsExactly("sdp_fact_reader", "sdp_fact_writer");
    }

    private static Path repoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isDirectory(dir.resolve("deploy/init/tidb"))) {
            dir = dir.getParent();
        }
        assertThat(dir).as("找不到仓库根目录（要有 deploy/init/tidb）").isNotNull();
        return dir;
    }
}
