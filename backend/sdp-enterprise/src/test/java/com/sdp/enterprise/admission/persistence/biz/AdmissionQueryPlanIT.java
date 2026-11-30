package com.sdp.enterprise.admission.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.admission.AdmissionApplication;
import com.sdp.enterprise.admission.AdmissionItDb;
import com.sdp.enterprise.admission.AdmissionStatus;
import com.sdp.enterprise.admission.AgreementType;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.admission.OnboardingStep;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Operator;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 性能自检：在一批准入申请的临时表上，看准入、协议、入驻步骤每一条查询的执行计划（实际执行，取实际扫描行数）和耗时。
 * 对照 docs/dev/performance.md：在线交易类 SQL 不超过 200 毫秒、扫描不超过 1 万行；普通接口 P95 不超过 500 毫秒。
 * 计划和耗时写到 target/admission-perf-report.txt，写汇报时引用。
 *
 * <p>这几张都不是大表（最多和申请过的下游企业一样多）。规模：3000 份申请，五张临时表合起来 16651 行，
 * 加上一张 500 行的序号表，在“一条测试往共用环境写不超过 2 万行”以内；造数据一条语句最多写 {@value #LOAD_BATCH} 行，
 * 在一个连接上一条一条顺序写；跑完删表。
 *
 * <p>数据（i 从 0 到 2999，申请标识是 7000000 加 i，企业标识是 9552000 加 i）：
 * 状态按 i 除以 20 的余数分：0 至 11 已通过（1800 份），12 至 15 待审核（600 份），16、17 登记意向（300 份），
 * 18 退回补充（150 份），19 暂缓（150 份）；提交时间每三份申请是同一个时刻（翻页时要靠申请标识分先后）；
 * 每份申请最近一次提交申报两个大类（共 6000 行）；余数不是 15 的企业确认过协议 V1.0（2850 条签署记录）；
 * 已通过的企业各有“企业认证”“签署协议”两步，其余的只有“企业认证”一步（共 4800 行）；协议版本只有一行。
 */
@SdpIntegrationTest
class AdmissionQueryPlanIT {

    /** 造数据时一条语句最多写多少行。 */
    static final int LOAD_BATCH = 500;

    private static final int APPLICATIONS = 3000;
    private static final long FIRST_APPLICATION = 7_000_000L;
    private static final long FIRST_ENTERPRISE = 9_552_000L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_adm_perf_num");
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 1, 8, 0);

    /** 在线交易类 SQL 的扫描预算和耗时上限。 */
    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final double API_P95_MILLIS = 500;

    private static final List<String> REPORT = new ArrayList<>();

    /** 序号在中间的一份待审核的申请（除以 20 余 13）。 */
    private static final int PROBE = APPLICATIONS / 2 + 13;

    private static AdmissionItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcAdmissionStore admissions;
    private static JdbcAgreementStore agreements;
    private static JdbcOnboardingStore steps;

    @BeforeAll
    static void loadData() {
        db = AdmissionItDb.create("it_adm_perf_");
        app = db.app();
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        AdmissionTables t = db.tables();
        admissions = new JdbcAdmissionStore(app, t);
        agreements = new JdbcAgreementStore(app, t);
        steps = new JdbcOnboardingStore(app, t);

        long started = System.nanoTime();
        // 整个造数据的过程只占一个连接，语句一条跑完再跑下一条，每条各自提交
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));
            admin.update("INSERT INTO " + t.agreementVersion() + " (agreement_type, version, title, effective_at, "
                    + "created_at) VALUES ('DATA_AUTHORIZATION', 'V1.0', '数据授权协议', ?, ?)", BASE.minusDays(30), BASE);
            for (int from = 0; from < APPLICATIONS; from += LOAD_BATCH) {
                loadBatch(admin, t, from);
            }
            return null;
        });
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        for (String table : List.of(t.admission(), t.category(), t.agreementVersion(), t.agreementSigning(), t.onboardingStep())) {
            db.admin().execute("ANALYZE TABLE " + table);
        }
        report("规模：%d 份准入申请", APPLICATIONS);
        report("造数据：准入申请 %d 行，申报的经营大类 %d 行，协议版本 %d 行，协议签署记录 %d 行，入驻步骤 %d 行；"
                + "一条语句最多 %d 行，单连接顺序写；共 %d 毫秒", count(t.admission()), count(t.category()),
                count(t.agreementVersion()), count(t.agreementSigning()), count(t.onboardingStep()), LOAD_BATCH, loadMillis);
        assertThat(count(t.admission())).isEqualTo(APPLICATIONS);
        assertThat(count(t.category())).isEqualTo(APPLICATIONS * 2L);
        assertThat(count(t.agreementSigning())).isEqualTo(APPLICATIONS / 20 * 19);
        assertThat(count(t.onboardingStep())).isEqualTo(APPLICATIONS + APPLICATIONS / 20 * 12);
    }

    /** 写序号从 from 起的 {@value #LOAD_BATCH} 份申请和它们的大类、签署记录、入驻步骤：六条语句，每条最多这么多行。 */
    private static void loadBatch(JdbcTemplate admin, AdmissionTables t, int from) {
        String all = "(SELECT " + from + " + n AS i FROM " + NUMBERS + ") t";
        admin.update("INSERT INTO " + t.admission() + " (application_id, enterprise_id, enterprise_name, status, "
                + "status_version, business_form, non_steel_only, source, certified_at_submit, submit_seq, "
                + "submitted_by, submitted_by_name, first_submitted_at, submitted_at, created_at, updated_at) SELECT "
                + FIRST_APPLICATION + " + i, " + FIRST_ENTERPRISE + " + i, CONCAT('钢贸', LPAD(i, 6, '0'), '有限公司'), "
                + "CASE WHEN i % 20 < 12 THEN 'APPROVED' WHEN i % 20 < 16 THEN 'PENDING' WHEN i % 20 < 18 THEN 'INTENT' "
                + "WHEN i % 20 = 18 THEN 'RETURNED' ELSE 'DEFERRED' END, 1, 'TRADER', IF(i % 20 IN (16, 17), 1, 0), "
                + "'SELF_REGISTERED', 1, 1, (" + FIRST_ENTERPRISE + " + i) * 10 + 1, '联系人', ?, "
                + "DATE_ADD(?, INTERVAL i DIV 3 MINUTE), ?, ? FROM " + all, BASE, BASE, BASE, BASE);
        admin.update("INSERT INTO " + t.category() + " (application_id, submit_seq, category_code, is_main, created_at) "
                + "SELECT " + FIRST_APPLICATION + " + i, 1, IF(i % 20 IN (16, 17), 'NS_CEMENT', 'CONSTRUCTION_STEEL'), 1, ? "
                + "FROM " + all, BASE);
        admin.update("INSERT INTO " + t.category() + " (application_id, submit_seq, category_code, is_main, created_at) "
                + "SELECT " + FIRST_APPLICATION + " + i, 1, IF(i % 20 IN (16, 17), 'NS_CABLE', 'MEDIUM_PLATE'), 0, ? FROM "
                + all, BASE);
        admin.update("INSERT INTO " + t.agreementSigning() + " (enterprise_id, agreement_type, agreement_version, "
                + "signing_id, signer_user_id, signer_name, sign_method, signed_at) SELECT " + FIRST_ENTERPRISE
                + " + i, 'DATA_AUTHORIZATION', 'V1.0', 8000000 + i, (" + FIRST_ENTERPRISE + " + i) * 10 + 1, '联系人', "
                + "'ONLINE_CONFIRM', ? FROM " + all + " WHERE i % 20 <> 15", BASE);
        admin.update("INSERT INTO " + t.onboardingStep() + " (enterprise_id, step_code, status, started_at, completed_at, "
                + "updated_at) SELECT " + FIRST_ENTERPRISE + " + i, 'CERTIFICATION', IF(i % 20 < 12, 'DONE', 'DOING'), ?, "
                + "IF(i % 20 < 12, ?, NULL), ? FROM " + all, BASE, BASE, BASE);
        admin.update("INSERT INTO " + t.onboardingStep() + " (enterprise_id, step_code, status, started_at, completed_at, "
                + "updated_at) SELECT " + FIRST_ENTERPRISE + " + i, 'AGREEMENT', 'DONE', ?, ?, ? FROM " + all
                + " WHERE i % 20 < 12", BASE, BASE, BASE);
    }

    @AfterAll
    static void dropTablesAndWriteReport() {
        if (db != null) {
            db.admin().execute("DROP TABLE IF EXISTS " + NUMBERS);
            db.close();
        }
        try {
            Path target = Path.of("target");
            Files.createDirectories(target);
            Files.write(target.resolve("admission-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[准入性能自检] " + line);
    }

    /**
     * 看一条查询的计划：没有全表扫描、用的是指定的扫描方式、扫描行数在预算内、耗时在上限内。
     *
     * @param access 期望的扫描方式，写成“算子名”或“算子名:索引名”
     */
    private static Plan check(String name, String access, String sql, Object... args) {
        Plan plan = guard.analyze(sql, args);
        long[] nanos = new long[9];
        int returned = 0;
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            returned = app.queryForList(sql, args).size();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        double median = nanos[nanos.length / 2] / 1_000_000.0;
        double slowest = nanos[nanos.length - 1] / 1_000_000.0;
        List<String> scans = plan.operators().stream().filter(Operator::isScan)
                .map(operator -> operator.name() + "(" + operator.accessObject() + ")").toList();
        report("%s：%s；扫描 %d 行（预算 %d）；返回 %d 行；耗时中位数 %.1f 毫秒，9 次里最慢 %.1f 毫秒", name,
                String.join(" + ", scans), plan.scannedRows(), SCAN_BUDGET, returned, median, slowest);

        plan.assertOk(SCAN_BUDGET);
        assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
        String[] expected = access.split(":");
        assertThat(plan.operators()).as(name + "：扫描方式").anySatisfy(operator -> {
            assertThat(operator.name()).endsWith(expected[0]);
            if (expected.length > 1) {
                assertThat(operator.accessObject()).contains("index:" + expected[1]);
            }
        });
        assertThat(median).as(name + "：耗时中位数（毫秒）").isLessThan(SQL_MILLIS);
        return plan;
    }

    /** 量一个查询入口整体的耗时（里面有好几条 SQL）：跑 40 次，取 P95。 */
    private static <T> T timed(String name, Supplier<T> call) {
        long[] nanos = new long[40];
        T result = null;
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            result = call.get();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        double p95 = nanos[(int) Math.ceil(nanos.length * 0.95) - 1] / 1_000_000.0;
        report("%s：40 次，中位数 %.1f 毫秒，P95 %.1f 毫秒（上限 %.0f）", name, nanos[nanos.length / 2] / 1_000_000.0, p95,
                API_P95_MILLIS);
        assertThat(p95).as(name + "：P95（毫秒）").isLessThan(API_P95_MILLIS);
        return result;
    }

    private static long applicationId(int i) {
        return FIRST_APPLICATION + i;
    }

    private static long enterpriseId(int i) {
        return FIRST_ENTERPRISE + i;
    }

    // ---------------------------------------------------------------- 每一条 SQL 的计划

    @Test
    void 准入申请_按申请标识和按企业都是点查() {
        check("准入申请 按申请标识", "Point_Get", admissions.findSql(), applicationId(PROBE));
        check("准入申请 按企业（企业看自己的申请、提交、看入驻进度读的都是这一条）", "Point_Get:uk_da_enterprise",
                admissions.findByEnterpriseSql(), enterpriseId(PROBE));
    }

    @Test
    void 准入申请_运营按状态看列表_走状态和提交时间的索引_第一页和翻到中间都只读一页() {
        Plan first = check("准入申请 按状态筛 待审核 第一页 101 份（待审核的共 600 份）",
                "IndexRangeScan:idx_da_status_submitted", admissions.statusFirstPageSql(),
                AdmissionStatus.PENDING.name(), 101);
        assertThat(first.scannedRows()).as("读一页，不是把待审核的都读出来").isLessThanOrEqualTo(303);
        AdmissionApplication probe = admissions.find(applicationId(PROBE)).orElseThrow();
        Plan deep = check("准入申请 按状态筛 待审核 从中间接着取 101 份", "IndexRangeScan:idx_da_status_submitted",
                admissions.statusNextPageSql(), AdmissionStatus.PENDING.name(), probe.submittedAt(),
                probe.applicationId(), 101);
        assertThat(deep.scannedRows()).as("翻到多深都只读一页").isLessThanOrEqualTo(303);
        Plan intent = check("准入申请 找登记意向的企业 一批 200 份（通知“受理范围扩大”时一批一批找，共 300 份）",
                "IndexRangeScan:idx_da_status_submitted", admissions.statusFirstPageSql(),
                AdmissionStatus.INTENT.name(), 200);
        assertThat(intent.scannedRows()).isLessThanOrEqualTo(600);
    }

    @Test
    void 准入申请_不分状态的列表_按主键的范围_第一页和翻到中间都只读一页() {
        Plan first = check("准入申请 不筛 第一页 101 份", "TableRangeScan", admissions.allPageSql(), Long.MAX_VALUE, 101);
        assertThat(first.scannedRows()).isLessThanOrEqualTo(303);
        Plan deep = check("准入申请 不筛 翻到中间 101 份", "TableRangeScan", admissions.allPageSql(),
                applicationId(APPLICATIONS / 2), 101);
        assertThat(deep.scannedRows()).as("翻到多深都只读一页").isLessThanOrEqualTo(303);
    }

    @Test
    void 申报的经营大类_一份申请的和一页申请的_都走主键的范围() {
        Plan one = check("申报的经营大类 一份申请最近一次提交的", "TableRangeScan", admissions.categoriesSql(),
                applicationId(PROBE), 1);
        assertThat(one.scannedRows()).isLessThanOrEqualTo(6);
        Object[] args = LongStream.range(0, 100).boxed()
                .flatMap(n -> java.util.stream.Stream.<Object>of(applicationId((int) (n * 7 + 1)), 1)).toArray();
        Plan page = check("申报的经营大类 一页 100 份申请最近一次提交的", "TableRangeScan",
                admissions.latestCategoriesSql(100), args);
        assertThat(page.scannedRows()).as("只读这 100 份申请的，每份两行").isLessThanOrEqualTo(600);
    }

    @Test
    void 协议_现行版本_签署记录点查_一页企业里谁确认了_一家企业的签署记录() {
        check("协议 现行版本（版本表只有几行）", "RangeScan", agreements.currentVersionSql(),
                AgreementType.DATA_AUTHORIZATION.name(), BASE);
        check("协议签署记录 一家企业对一个版本的（企业确认协议、运营通过准入时读）", "Point_Get",
                agreements.findSigningSql(), enterpriseId(PROBE), AgreementType.DATA_AUTHORIZATION.name(), "V1.0");
        List<Object> args = new ArrayList<>();
        LongStream.range(0, 100).forEach(n -> args.add(enterpriseId((int) (n * 7 + 1))));
        args.add(AgreementType.DATA_AUTHORIZATION.name());
        args.add("V1.0");
        check("协议签署记录 一页 100 家企业里谁确认了现行版本", "Batch_Point_Get", agreements.confirmedAmongSql(100),
                args.toArray());
        Plan mine = check("协议签署记录 一家企业的全部", "TableRangeScan", agreements.signingsOfSql(), enterpriseId(PROBE),
                JdbcAgreementStore.MAX_SIGNINGS);
        assertThat(mine.scannedRows()).isLessThanOrEqualTo(3);
    }

    @Test
    void 入驻步骤_一家企业的各步走主键的范围_一步是点查() {
        Plan all = check("入驻步骤 一家企业的各步", "TableRangeScan", steps.stepsOfSql(), enterpriseId(4));
        assertThat(all.scannedRows()).as("一家企业最多九步").isLessThanOrEqualTo(27);
        check("入驻步骤 一家企业的一步", "Point_Get", steps.findSql(), enterpriseId(4), OnboardingStep.AGREEMENT.name());
    }

    // ---------------------------------------------------------------- 列表一页背后的几条查询合起来

    @Test
    void 运营的列表一页_申请加申报的大类加协议确认情况_合起来的耗时_结果对得上() {
        List<AdmissionApplication> page = timed("准入列表 待审核 一页 100 份：申请、申报的大类、协议确认情况三条查询", () -> {
            List<AdmissionApplication> items = admissions.pageByStatus(AdmissionStatus.PENDING, null, 0, 101);
            admissions.latestCategories(items);
            agreements.confirmedAmong(items.stream().map(AdmissionApplication::enterpriseId).toList(),
                    AgreementType.DATA_AUTHORIZATION, "V1.0");
            return items;
        });
        assertThat(page).hasSize(101).allSatisfy(item -> assertThat(item.status()).isEqualTo(AdmissionStatus.PENDING));
        assertThat(page).as("最近提交的在前").isSortedAccordingTo((a, b) -> {
            int byTime = b.submittedAt().compareTo(a.submittedAt());
            return byTime != 0 ? byTime : Long.compare(b.applicationId(), a.applicationId());
        });
        Map<Long, List<DeclaredCategory>> categories = admissions.latestCategories(page);
        assertThat(categories).hasSize(101);
        assertThat(categories.get(page.get(0).applicationId())).containsExactly(
                new DeclaredCategory("CONSTRUCTION_STEEL", true), new DeclaredCategory("MEDIUM_PLATE", false));
        Set<Long> confirmed = agreements.confirmedAmong(page.stream().map(AdmissionApplication::enterpriseId).toList(),
                AgreementType.DATA_AUTHORIZATION, "V1.0");
        // 待审核的是余数 12 至 15 的，其中余数 15 的没确认协议
        assertThat(confirmed).allSatisfy(id -> assertThat((id - FIRST_ENTERPRISE) % 20).isBetween(12L, 14L));
        assertThat(confirmed.size()).isBetween(70, 80);

        timed("准入列表 不筛 翻到中间 一页 100 份：三条查询", () -> {
            List<AdmissionApplication> items = admissions.pageAll(applicationId(APPLICATIONS / 2), 101);
            admissions.latestCategories(items);
            return agreements.confirmedAmong(items.stream().map(AdmissionApplication::enterpriseId).toList(),
                    AgreementType.DATA_AUTHORIZATION, "V1.0");
        });
    }
}
