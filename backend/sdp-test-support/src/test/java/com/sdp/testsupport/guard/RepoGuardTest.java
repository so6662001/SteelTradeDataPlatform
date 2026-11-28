package com.sdp.testsupport.guard;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.guard.SqlSourceScanner.SqlSource;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 对整个仓库跑守卫检查：交易库的全部迁移脚本，后端全部模块里写的 SQL（Mapper XML 和 persistence 包里的 Java）。
 * 这是守卫测试，不要删、不要跳过、不要放宽。检查没通过时改 SQL 或表结构；认为规则本身要调整的，提出来讨论。
 *
 * <p>只看文本，不连数据库。新写的大表查询另外要用 ExplainGuard 连测试环境看一次执行计划。
 */
class RepoGuardTest {

    private static final Path REPO = SdpTestEnv.get().repoRoot();
    private static final MigrationCatalog CATALOG = MigrationCatalog.load(REPO.resolve("deploy/migration/tidb"));

    @Test
    void 交易库的迁移脚本符合建表规则() {
        assertThat(CATALOG.tables()).as("至少读到了已有的两张表").containsKeys("biz.sys_worker_lease", "detail.enterprise_data_key");

        Violation.assertNone(MigrationLint.check(CATALOG));
    }

    @Test
    void 后端代码里的SQL符合大表SQL纪律() {
        List<SqlSource> sources = SqlSourceScanner.scanBackend(REPO.resolve("backend"));
        // 先确认扫描真的找到了东西：已有的两个持久化类里的 SQL 必须在里面
        assertThat(sources).as("企业数据密钥的查询").anyMatch(s -> s.where().contains("JdbcEnterpriseDataKeyStore.java")
                && "detail".equals(s.database()) && s.sql().contains("FROM enterprise_data_key WHERE enterprise_id = ?"));
        assertThat(sources).as("机器号租约的更新").anyMatch(s -> s.where().contains("LeasedWorkerIdProvider.java")
                && "biz".equals(s.database()) && s.sql().startsWith("UPDATE sys_worker_lease SET"));

        Violation.assertNone(new SqlGuard(CATALOG).checkAll(sources));
    }

    @Test
    void 大表所在的库的Mapper不用通用方法() {
        List<SqlSourceScanner.JavaSource> files = SqlSourceScanner.persistenceJavaFiles(REPO.resolve("backend"));
        assertThat(files).as("扫描到了已有的持久化类").anyMatch(f -> f.where().endsWith("JdbcEnterpriseDataKeyStore.java")
                && "detail".equals(f.database()));

        Violation.assertNone(new SqlGuard(CATALOG).checkMapperTypes(files));
    }

    @Test
    void 已有的表哪些算大表() {
        // 企业数据密钥在明细库，按大表管：查它必须带企业标识。机器号租约最多 1024 行，是小表。
        assertThat(CATALOG.table("detail", "enterprise_data_key").orElseThrow().big()).isTrue();
        assertThat(CATALOG.table("biz", "sys_worker_lease").orElseThrow().big()).isFalse();
    }
}
