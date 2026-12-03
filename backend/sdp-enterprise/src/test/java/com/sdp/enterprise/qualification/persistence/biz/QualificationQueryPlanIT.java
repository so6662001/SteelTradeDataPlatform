package com.sdp.enterprise.qualification.persistence.biz;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.persistence.biz.EnterpriseTables;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.qualification.ApplicationStatus;
import com.sdp.enterprise.qualification.ApplicationType;
import com.sdp.enterprise.qualification.BuyerGroupLookup;
import com.sdp.enterprise.qualification.InMemoryQualificationCategoryLookup;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationItDb;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.GrantedBuyers;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListItem;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationListScope;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationOverview;
import com.sdp.enterprise.qualification.QualificationOpsViews.QualificationStats;
import com.sdp.enterprise.qualification.QualificationProperties;
import com.sdp.enterprise.qualification.QualificationReader;
import com.sdp.enterprise.qualification.QualificationReviewService;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.QualificationStatistics;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.QualifiedCategory;
import com.sdp.enterprise.qualification.SdpQualificationAutoConfiguration;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationApplicationStore.Filter;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Operator;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 资格认证每一条查询的执行计划和耗时（性能自检）。在 it_qual_perf_ 临时表里造 1500 家厂家的资格和申请
 * （一共约一万七千行，一条语句最多 500 行），逐条看：不能有全表扫描、走的是设计的索引、扫描行数在预算内。
 * 结果写到 target/qualification-perf-report.txt。
 *
 * <p>厂家是少数（上游厂家的量级是几百到几千家），这里的规模已经是偏大的估计。
 */
class QualificationQueryPlanIT {

    static final int LOAD_BATCH = 500;

    private static final int MILLS = 1500;
    private static final long FIRST_QUALIFICATION = 6_000_000L;
    private static final long FIRST_APPLICATION = 7_000_000L;
    private static final long FIRST_ENTERPRISE = 9_520_500L;
    private static final long FIRST_BUYER = 7_500_000L;
    private static final String NUMBERS = SdpTestEnv.requireItName("it_qual_perf_num");
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 1, 8, 0);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    private static final long SCAN_BUDGET = 10_000;
    private static final double SQL_MILLIS = 200;
    private static final double API_P95_MILLIS = 500;

    private static final List<String> REPORT = new ArrayList<>();

    /** 序号在中间的一家已通过的厂家（除以 20 余 13）。 */
    private static final int PROBE = MILLS / 2 + 3;

    private static QualificationItDb db;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcQualificationStore qualifications;
    private static JdbcQualificationApplicationStore applications;
    private static JdbcMaterialItemStore items;

    @BeforeAll
    static void loadData() {
        db = QualificationItDb.create("it_qual_perf_");
        db.seedItems();
        app = db.app();
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        QualificationTables t = db.tables();
        qualifications = new JdbcQualificationStore(app, t);
        applications = new JdbcQualificationApplicationStore(app, t);
        items = new JdbcMaterialItemStore(app, t);

        long started = System.nanoTime();
        db.admin().execute((ConnectionCallback<Void>) connection -> {
            JdbcTemplate admin = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            admin.execute("DROP TABLE IF EXISTS " + NUMBERS);
            admin.execute("CREATE TABLE " + NUMBERS + " (n INT NOT NULL, PRIMARY KEY (n))");
            admin.update("INSERT INTO " + NUMBERS + " (n) VALUES " + IntStream.range(0, LOAD_BATCH)
                    .mapToObj(n -> "(" + n + ")").collect(Collectors.joining(", ")));
            for (int from = 0; from < MILLS; from += LOAD_BATCH) {
                loadBatch(admin, t, from);
            }
            return null;
        });
        loadGroups(db.admin());
        long loadMillis = (System.nanoTime() - started) / 1_000_000;
        for (String table : List.of(t.qualification(), t.application(), t.declared(), t.brand(), t.material(),
                t.usage(), t.category(), t.review(), db.enterpriseTables().buyer(), db.enterpriseTables().member())) {
            db.admin().execute("ANALYZE TABLE " + table);
        }
        report("规模：%d 家厂家，各一份资格、一份申请", MILLS);
        report("集团归并（T-M1-23，按购买主体归并着数用）：每 10 家的头一家是一个购买主体的本部（%d 个），"
                + "它后面 4 家是已生效的关联企业、第 5 家是登记了还没有复核的（归并关系 %d 行）",
                count(db.enterpriseTables().buyer()), count(db.enterpriseTables().member()));
        report("造数据：资格 %d 行，申请 %d 行，申报的大类 %d 行，申报的品牌 %d 行，材料 %d 行，申请用到的材料 %d 行，"
                + "登记的资格大类 %d 行，审核记录 %d 行；一条语句最多 %d 行，单连接顺序写；共 %d 毫秒",
                count(t.qualification()), count(t.application()), count(t.declared()), count(t.brand()),
                count(t.material()), count(t.usage()), count(t.category()), count(t.review()), LOAD_BATCH,
                loadMillis);
        assertThat(count(t.qualification())).isEqualTo(MILLS);
        assertThat(count(t.application())).isEqualTo(MILLS);
        assertThat(count(t.declared())).isEqualTo(MILLS * 2L);
        assertThat(count(t.category())).isEqualTo(MILLS / 20 * 15 * 2L);
        assertThat(count(t.review())).isEqualTo(MILLS * 3L);
    }

    /**
     * 写序号从 from 起的 500 家。序号除以 20 的余数决定状态：0、1 待初审，2 待复核，3 待补充，4 已驳回，5 已暂停，
     * 6 已到期，7 已撤销，其余 12 种已通过。已通过的有效期至从今天往后按序号错开（一年里均匀分布）。
     */
    private static void loadBatch(JdbcTemplate admin, QualificationTables t, int from) {
        String all = "(SELECT " + from + " + n AS i FROM " + NUMBERS + ") t";
        String granted = "i % 20 >= 5";
        String status = "CASE i % 20 WHEN 0 THEN 'PENDING_FIRST' WHEN 1 THEN 'PENDING_FIRST' WHEN 2 THEN "
                + "'PENDING_SECOND' WHEN 3 THEN 'SUPPLEMENT' WHEN 4 THEN 'REJECTED' WHEN 5 THEN 'SUSPENDED' "
                + "WHEN 6 THEN 'EXPIRED' WHEN 7 THEN 'REVOKED' ELSE 'APPROVED' END";
        String applicationStatus = "CASE i % 20 WHEN 0 THEN 'PENDING_FIRST' WHEN 1 THEN 'PENDING_FIRST' WHEN 2 THEN "
                + "'PENDING_SECOND' WHEN 3 THEN 'SUPPLEMENT' WHEN 4 THEN 'REJECTED' ELSE 'APPROVED' END";
        String validTo = "IF(i % 20 = 6, DATE_SUB(?, INTERVAL 5 DAY), DATE_ADD(?, INTERVAL (i % 365) DAY))";
        String name = "CONCAT('钢厂', LPAD(i, 6, '0'), '有限公司')";
        admin.update("INSERT INTO " + t.qualification() + " (qualification_id, enterprise_id, enterprise_name, status, "
                + "status_version, has_steel, has_non_steel, valid_from, valid_to, current_application_id, "
                + "status_changed_at, created_at, updated_at) SELECT " + FIRST_QUALIFICATION + " + i, "
                + FIRST_ENTERPRISE + " + i, " + name + ", " + status + ", 3, 1, IF(i % 4 = 0, 1, 0), IF(" + granted
                + ", ?, NULL), IF(" + granted + ", " + validTo + ", NULL), " + FIRST_APPLICATION + " + i, ?, ?, ? FROM "
                + all, TODAY.minusDays(200), TODAY, TODAY, BASE, BASE, BASE);
        admin.update("INSERT INTO " + t.application() + " (application_id, application_no, qualification_id, "
                + "enterprise_id, enterprise_name, type, status, status_version, has_steel, has_non_steel, submit_seq, "
                + "submitted_by, submitted_by_name, first_submitted_at, submitted_at, created_at, updated_at) SELECT "
                + FIRST_APPLICATION + " + i, CONCAT('QA-20261101-', LPAD(i, 6, '0')), " + FIRST_QUALIFICATION + " + i, "
                + FIRST_ENTERPRISE + " + i, " + name + ", IF(i % 10 = 9, 'RENEWAL', 'FIRST'), " + applicationStatus
                + ", 3, 1, IF(i % 4 = 0, 1, 0), 1, (" + FIRST_ENTERPRISE + " + i) * 10 + 3, '联系人', ?, "
                + "DATE_ADD(?, INTERVAL i DIV 3 MINUTE), ?, ? FROM " + all, BASE, BASE, BASE, BASE);
        for (String code : List.of("CONSTRUCTION_STEEL", "PIPE")) {
            admin.update("INSERT INTO " + t.declared() + " (application_id, submit_seq, category_code, steel, "
                    + "declared_product_ids, decision, verified_product_ids, created_at, updated_at) SELECT "
                    + FIRST_APPLICATION + " + i, 1, '" + code + "', 1, '700101', IF(" + granted
                    + ", 'REGISTER', NULL), IF(" + granted + ", '700101', NULL), ?, ? FROM " + all, BASE, BASE);
            admin.update("INSERT INTO " + t.category() + " (qualification_id, category_code, enterprise_id, steel, "
                    + "product_ids, status, valid_from, valid_to, source_application_id, created_at, updated_at) SELECT "
                    + FIRST_QUALIFICATION + " + i, '" + code + "', " + FIRST_ENTERPRISE + " + i, 1, '700101', 'ACTIVE', "
                    + "?, " + validTo + ", " + FIRST_APPLICATION + " + i, ?, ? FROM " + all + " WHERE " + granted,
                    TODAY.minusDays(200), TODAY, TODAY, BASE, BASE);
        }
        admin.update("INSERT INTO " + t.brand() + " (brand_id, application_id, submit_seq, enterprise_id, brand_name, "
                + "name_key, category_codes, proof_type, link_decision, registered, created_at, updated_at) SELECT "
                + "8000000 + i, " + FIRST_APPLICATION + " + i, 1, " + FIRST_ENTERPRISE + " + i, CONCAT('品牌', i), "
                + "CONCAT('品牌', i), 'CONSTRUCTION_STEEL,PIPE', 'TRADEMARK_CERTIFICATE', IF(" + granted
                + ", 1, NULL), IF(i % 20 >= 5 AND i % 20 <> 7, 1, 0), ?, ? FROM " + all, BASE, BASE);
        admin.update("INSERT INTO " + t.material() + " (material_id, enterprise_id, file_name, content_type, "
                + "size_bytes, sha256, object_key, uploaded_by, uploaded_by_name, created_at) SELECT 8500000 + i, "
                + FIRST_ENTERPRISE + " + i, '营业执照.pdf', 'application/pdf', 1024, REPEAT('0', 64), "
                + "CONCAT('qualification/', " + FIRST_ENTERPRISE + " + i, '/', 8500000 + i), 1, '联系人', ? FROM " + all,
                BASE);
        admin.update("INSERT INTO " + t.usage() + " (application_id, submit_seq, material_id, item_id, created_at, "
                + "updated_at) SELECT " + FIRST_APPLICATION + " + i, 1, 8500000 + i, 1, ?, ? FROM " + all, BASE, BASE);
        for (int step = 0; step < 3; step++) {
            admin.update("INSERT INTO " + t.review() + " (record_id, qualification_id, application_id, enterprise_id, "
                    + "enterprise_name, step, renewal, to_status, actor, operator_id, operator_name, created_at) SELECT "
                    + (9_000_000L + step * 100_000L) + " + i, " + FIRST_QUALIFICATION + " + i, " + FIRST_APPLICATION
                    + " + i, " + FIRST_ENTERPRISE + " + i, " + name + ", '"
                    + List.of("SUBMIT", "FIRST_REVIEW", "SECOND_REVIEW").get(step) + "', 0, 'PENDING_FIRST', '"
                    + (step == 0 ? "ENTERPRISE_ADMIN" : "OPERATOR") + "', 501, '运营', ? FROM " + all, BASE);
        }
    }

    /**
     * 集团归并：序号除以 10 余 0 的是一个购买主体的本部，余 1 到 4 的是它已生效的关联企业，余 5 的登记了还没有复核，
     * 其余的不属于任何集团（也没有购买主体那一行，按购买主体归并着数时算它自己）。
     */
    private static void loadGroups(JdbcTemplate admin) {
        EnterpriseTables e = db.enterpriseTables();
        for (int from = 0; from < MILLS; from += LOAD_BATCH) {
            String all = "(SELECT " + from + " + n AS i FROM " + NUMBERS + ") t";
            admin.update("INSERT INTO " + e.buyer() + " (buyer_id, buyer_type, name, principal_enterprise_id, status, "
                    + "version, created_at, updated_at) SELECT " + FIRST_BUYER + " + i, 'GROUP', "
                    + "CONCAT('钢铁集团', LPAD(i, 6, '0')), " + FIRST_ENTERPRISE + " + i, 'ACTIVE', 1, ?, ? FROM " + all
                    + " WHERE i % 10 = 0", BASE, BASE);
            admin.update("INSERT INTO " + e.member() + " (member_id, buyer_id, enterprise_id, member_role, basis, "
                    + "status, open_marker, registered_by, registered_at, reviewed_by, reviewed_at, updated_at) SELECT "
                    + "7800000 + i, " + FIRST_BUYER + " + i - i % 10, " + FIRST_ENTERPRISE + " + i, 'AFFILIATED_MILL', "
                    + "'EQUITY', IF(i % 10 = 5, 'PENDING_REVIEW', 'ACTIVE'), 1, 501, ?, IF(i % 10 = 5, NULL, 502), "
                    + "IF(i % 10 = 5, NULL, ?), ? FROM " + all + " WHERE i % 10 BETWEEN 1 AND 5", BASE, BASE, BASE);
        }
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
            Files.write(target.resolve("qualification-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------------------------------------------------------------- 每一条 SQL 的计划

    @Test
    void 资格_按资格标识和按企业都是点查_一批企业是批量点查() {
        check("资格 按资格标识", "Point_Get", qualifications.findSql(), qualificationId(PROBE));
        check("资格 按企业（厂家看自己的资格、提交、资格前置读的都是这一条）", "Point_Get:uk_mq_enterprise",
                qualifications.findByEnterpriseSql(), enterpriseId(PROBE));
        Object[] members = IntStream.range(0, 50).mapToObj(i -> (Object) enterpriseId(PROBE + i)).toArray();
        Plan group = check("资格 一个购买主体的 50 家成员企业（取并集时读）", "Batch_Point_Get:uk_mq_enterprise",
                qualifications.findByEnterprisesSql(50), members);
        assertThat(group.scannedRows()).isLessThanOrEqualTo(100);
    }

    @Test
    void 资格_按状态看列表_走状态和资格标识的索引_只读一页() {
        Plan suspended = check("资格 已暂停的 第一页 51 份（已暂停的共 75 份）", "IndexRangeScan:idx_mq_status_id",
                qualifications.statusPageSql(), QualificationStatus.SUSPENDED.name(), Long.MAX_VALUE, 51);
        assertThat(suspended.scannedRows()).isLessThanOrEqualTo(153);
        Plan approved = check("资格 已通过的 从中间接着取 201 份（统计有效厂家数时一批一批读）",
                "IndexRangeScan:idx_mq_status_id", qualifications.statusPageSql(),
                QualificationStatus.APPROVED.name(), qualificationId(PROBE), 201);
        assertThat(approved.scannedRows()).isLessThanOrEqualTo(603);
        Plan granted = check("资格 取得过资格的 第一页 51 份", "TableRangeScan", qualifications.grantedPageSql(),
                Long.MAX_VALUE, 51);
        assertThat(granted.scannedRows()).as("按主键倒着读，读够一页就停").isLessThanOrEqualTo(200);
    }

    @Test
    void 资格_快到期的_到期任务找过期的和要提醒的_都走状态和有效期至的索引() {
        Plan expiring = check("资格 快到期的 第一页 51 份（60 天以内到期的约 150 份）",
                "IndexRangeScan:idx_mq_status_valid", qualifications.expiringFirstPageSql(),
                QualificationStatus.APPROVED.name(), TODAY.plusDays(60), 51);
        assertThat(expiring.scannedRows()).isLessThanOrEqualTo(153);
        Plan deep = check("资格 快到期的 从中间接着取 51 份", "IndexRangeScan:idx_mq_status_valid",
                qualifications.expiringNextPageSql(), QualificationStatus.APPROVED.name(), TODAY.plusDays(60),
                TODAY.plusDays(30), qualificationId(PROBE), 51);
        assertThat(deep.scannedRows()).isLessThanOrEqualTo(153);
        check("资格 到期任务找过了有效期的 一批 200 份（现在没有）", "IndexRangeScan:idx_mq_status_valid",
                qualifications.overdueSql(), QualificationStatus.APPROVED.name(), TODAY, 200);
        Plan remind = check("资格 到期任务找 30 天以内到期、还没有提醒过这一档的 一批 200 份",
                "IndexRangeScan:idx_mq_status_valid", qualifications.toRemindSql(),
                QualificationStatus.APPROVED.name(), TODAY, TODAY.plusDays(30), 30, 200);
        assertThat(remind.scannedRows()).isLessThanOrEqualTo(600);
        Plan count = check("资格 数 60 天以内到期的（指标卡）", "IndexRangeScan:idx_mq_status_valid",
                qualifications.countExpiringSql(), QualificationStatus.APPROVED.name(), TODAY.plusDays(60));
        assertThat(count.scannedRows()).isLessThanOrEqualTo(600);
    }

    @Test
    void 资格_按状态数份数_只读索引_行数就是厂家数() {
        Plan plan = check("资格 按状态和钢材非钢材数份数（指标卡；读索引一遍，行数是厂家的总数）",
                "IndexRangeScan:idx_mq_status_id", qualifications.countByStatusSql());
        assertThat(plan.scannedRows()).isLessThanOrEqualTo(MILLS * 2L);
    }

    @Test
    void 登记的资格大类_一份资格的和一批资格的_都走主键的范围() {
        check("登记的资格大类 一份资格的", "TableRangeScan", qualifications.categoriesOfSql(),
                qualificationId(PROBE));
        Object[] ids = IntStream.range(0, 50).mapToObj(i -> (Object) qualificationId(PROBE + i)).toArray();
        Plan many = check("登记的资格大类 一批 50 份资格的", "TableRangeScan", qualifications.categoriesOfManySql(50),
                ids);
        assertThat(many.scannedRows()).isLessThanOrEqualTo(300);
    }

    @Test
    void 审核记录_一份资格的走资格和记录标识的索引_全部记录按主键倒着读一页() {
        Plan one = check("审核记录 一份资格的 最近 100 条", "IndexRangeScan:idx_qr_qualification",
                qualifications.recordsOfSql(), qualificationId(PROBE), 100);
        assertThat(one.scannedRows()).isLessThanOrEqualTo(12);
        Plan page = check("审核记录 全部记录 第一页 21 条", "TableRangeScan", qualifications.recordsPageSql(),
                Long.MAX_VALUE, 21);
        assertThat(page.scannedRows()).isLessThanOrEqualTo(63);
    }

    @Test
    void 申请_按标识是点查_按状态看列表走状态和提交时间的索引_第一页和翻到中间都只读一页() {
        check("申请 按申请标识", "Point_Get", applications.findSql(), applicationId(PROBE));
        Object[] ids = IntStream.range(0, 50).mapToObj(i -> (Object) applicationId(PROBE + i)).toArray();
        check("申请 一批 50 份（资格列表里带上在审的到期复核）", "Batch_Point_Get", applications.findAllSql(50), ids);
        Plan first = check("申请 待初审 第一页 21 份（待初审的共 150 份）", "IndexRangeScan:idx_qa_status_submitted",
                applications.statusPageSql(true, Filter.NONE), ApplicationStatus.PENDING_FIRST.name(), 21);
        assertThat(first.scannedRows()).isLessThanOrEqualTo(63);
        QualificationApplication probe = applications.find(applicationId(MILLS / 2 + 10)).orElseThrow();
        assertThat(probe.status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        Plan deep = check("申请 待初审 从中间接着取 21 份", "IndexRangeScan:idx_qa_status_submitted",
                applications.statusPageSql(false, Filter.NONE), ApplicationStatus.PENDING_FIRST.name(),
                probe.submittedAt(), probe.applicationId(), 21);
        assertThat(deep.scannedRows()).isLessThanOrEqualTo(63);
        // 带筛选：先按索引顺序读，再过滤，最坏读完这个状态的全部（待初审的积压，量级是几十到几百）
        Plan filtered = check("申请 待初审 只看到期复核、申报了非钢材、名称含“钢厂0007” 第一页 21 份",
                "IndexRangeScan:idx_qa_status_submitted",
                applications.statusPageSql(true, new Filter(ApplicationType.RENEWAL, false, "钢厂0007")),
                ApplicationStatus.PENDING_FIRST.name(), ApplicationType.RENEWAL.name(), "%钢厂0007%", 21);
        assertThat(filtered.scannedRows()).isLessThanOrEqualTo(MILLS / 10 * 3L);
    }

    @Test
    void 申请_不分状态的列表按主键倒着读_指标卡和统计走状态和提交时间的索引() {
        Plan all = check("申请 不分状态 第一页 21 份", "TableRangeScan", applications.allPageSql(Filter.NONE),
                Long.MAX_VALUE, 21);
        assertThat(all.scannedRows()).isLessThanOrEqualTo(63);
        Plan open = check("申请 数还没有结论的（指标卡；读三个在审状态的索引，共 300 份）",
                "IndexRangeScan:idx_qa_status_submitted", applications.countOpenSql());
        assertThat(open.scannedRows()).isLessThanOrEqualTo(MILLS / 20 * 4 * 3L);
        Plan since = check("申请 最近 90 天提交、已通过的 最多 2000 份（统计）",
                "IndexRangeScan:idx_qa_status_submitted", applications.submittedSinceSql(),
                ApplicationStatus.APPROVED.name(), BASE.minusDays(90), 2000);
        assertThat(since.scannedRows()).isLessThanOrEqualTo(MILLS * 3L);
    }

    @Test
    void 申报的大类品牌材料_一份申请的和一页申请的() {
        check("申报的大类 一份申请一次提交的", "TableRangeScan", applications.categoriesSql(), applicationId(PROBE), 1);
        Object[] pairs = IntStream.range(0, 20)
                .mapToObj(i -> new Object[] {applicationId(PROBE + i), 1}).flatMap(Arrays::stream).toArray();
        Plan declared = check("申报的大类 一页 20 份申请各自最近一次提交的", "TableRangeScan",
                applications.latestCategoriesSql(20), pairs);
        assertThat(declared.scannedRows()).isLessThanOrEqualTo(120);
        check("申报的品牌 一份申请一次提交的", "IndexRangeScan:idx_qab_application", applications.brandsSql(),
                applicationId(PROBE), 1);
        Plan brands = check("申报的品牌 一页 20 份申请的", "IndexRangeScan:idx_qab_application",
                applications.latestBrandsSql(20), pairs);
        assertThat(brands.scannedRows()).isLessThanOrEqualTo(120);
        check("登记的品牌 一家厂家的", "IndexRangeScan:idx_qab_enterprise", applications.registeredBrandsSql(),
                enterpriseId(PROBE));
        Plan clash = check("品牌冲突 5 个品牌名有没有登记在别家名下", "IndexRangeScan:idx_qab_name",
                applications.registeredElsewhereSql(5), "品牌" + PROBE, "品牌" + (PROBE + 1), "品牌1", "没有的品牌",
                "品牌2", enterpriseId(1));
        assertThat(clash.scannedRows()).isLessThanOrEqualTo(30);
        check("品牌冲突 一页申请的品牌名一起查", "IndexRangeScan:idx_qab_name", applications.registeredWithKeysSql(3),
                "品牌" + PROBE, "品牌1", "品牌2");
        check("材料 按标识取 5 份", "Batch_Point_Get", applications.materialsSql(5), 8_500_001L, 8_500_002L,
                8_500_003L, 8_500_004L, 8_500_005L);
        check("申请用到的材料 一份申请一次提交的", "TableRangeScan", applications.usagesSql(), applicationId(PROBE), 1);
    }

    @Test
    void 材料清单_整张读_最多两百行() {
        Plan plan = check("材料清单 全部（八条）", "TableRangeScan", items.allSql(), JdbcMaterialItemStore.MAX_ITEMS);
        assertThat(plan.scannedRows()).isLessThanOrEqualTo(JdbcMaterialItemStore.MAX_ITEMS);
        check("材料清单 一项", "Point_Get", items.findSql(), 1L);
    }

    // ---------------------------------------------------------------- 几个入口整体的耗时

    @Test
    void 运营的列表一页和只读入口_合起来的耗时_结果对得上() {
        QualificationProperties properties = new QualificationProperties();
        InMemoryQualificationCategoryLookup categories = InMemoryQualificationCategoryLookup.prototypeCatalog();
        TestClock clock = new TestClock(Instant.parse("2026-11-30T02:00:00Z"));
        QualificationReader reader = new QualificationReader(qualifications, applications, categories, properties);
        QualificationReviewService reviews = new QualificationReviewService(qualifications, applications, items,
                categories, reader, new com.sdp.enterprise.qualification.QualificationNotifier(null), null,
                Optional::empty, Optional::empty, properties, new TestIds(), new InMemoryAuditLogger(),
                db.appTransaction(), clock);
        QualificationScopeQueries scope = new QualificationScopeQueries(qualifications,
                new SdpQualificationAutoConfiguration.OwnEnterpriseGroupLookup(), clock);

        KeysetPage<ApplicationListItem> pending = timed("运营看待初审的申请 一页 20 份（申请、申报的大类、品牌、品牌冲突）",
                () -> asOperator(() -> reviews.page(ApplicationStatus.PENDING_FIRST, null, null, null, null, 20)));
        assertThat(pending.items()).hasSize(20);
        assertThat(pending.nextCursor()).isNotNull();
        assertThat(pending.items()).allMatch(item -> item.view().categories().size() == 2
                && item.view().brands().size() == 1);

        KeysetPage<QualificationListItem> expiring = timed("运营看快到期的资格 一页 20 份（资格、登记的大类、在审的到期复核）",
                () -> asOperator(() -> reviews.pageQualifications(QualificationListScope.EXPIRING, null, 20)));
        assertThat(expiring.items()).hasSize(20);
        assertThat(expiring.items()).allMatch(item -> item.categories().size() == 2 && item.remainingDays() <= 60);
        assertThat(expiring.items()).extracting(item -> item.qualification().validTo()).isSorted();

        MillQualification probe = qualifications.find(qualificationId(PROBE)).orElseThrow();
        assertThat(probe.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(timed("资格前置：这家企业有没有有效资格", () -> scope.qualified(enterpriseId(PROBE)))).isTrue();
        List<QualifiedCategory> own = timed("这家企业的可见大类", () -> scope.categoriesOfEnterprise(enterpriseId(PROBE)));
        assertThat(own).extracting(QualifiedCategory::categoryCode).containsExactly("CONSTRUCTION_STEEL", "PIPE");
        assertThat(scope.qualified(enterpriseId(MILLS / 2 + 15))).as("已暂停的").isFalse();
    }

    /**
     * T-M1-23：指标卡多了“按购买主体归并”的数，按品类统计多了“驳回的主要原因”和合计。两个入口都没有新的读申请、读资格的语句；
     * 归并要多读的是：已通过的资格一批 200 份翻一遍（上面“已通过的 从中间接着取”那一条），每批两条按键取的语句
     * （归并关系按“企业、未结束标记”的唯一键，购买主体按主键；这两条的计划在 EnterpriseQueryPlanIT 里看）。
     */
    @Test
    void 指标卡和按品类统计_带上按购买主体归并和驳回原因以后_合起来的耗时_结果对得上() {
        QualificationProperties properties = new QualificationProperties();
        InMemoryQualificationCategoryLookup categories = InMemoryQualificationCategoryLookup.prototypeCatalog();
        TestClock clock = new TestClock(Instant.parse("2026-11-30T02:00:00Z"));
        JdbcBuyerStore buyerStore = new JdbcBuyerStore(app, db.enterpriseTables());
        QualificationStatistics merged = new QualificationStatistics(qualifications, applications, categories,
                new BuyerGroupLookup(new BuyerQueries(buyerStore)), properties, clock);
        QualificationStatistics own = new QualificationStatistics(qualifications, applications, categories,
                new SdpQualificationAutoConfiguration.OwnEnterpriseGroupLookup(), properties, clock);

        QualificationOverview before = timed("指标卡（读不到购买主体的应用里，不归并；改动前就是这些语句）",
                () -> asOperator(own::overview));
        assertThat(before.grantedBuyers()).isNull();
        QualificationOverview overview = timed("指标卡（带按购买主体归并：已通过的 900 份资格分 5 批，每批再读归并关系、购买主体各一次）",
                () -> asOperator(merged::overview));
        // 每 20 家里已通过的是余 8 到 19 的 12 家：只有钢材的 9 家，两类都有的 3 家（余 8、12、16）
        assertThat(overview.grantedSteelOnly()).isEqualTo(MILLS / 20 * 9L);
        assertThat(overview.grantedNonSteelOnly()).isZero();
        assertThat(overview.grantedBoth()).isEqualTo(MILLS / 20 * 3L);
        // 归并以后：余 10 的本部和余 11 到 14 的关联企业合成一个（两类都有），余 15 的还没有复核不算；
        // 所以每 20 家是 8 个：只有钢材的 5 个（余 9、15、17、18、19），两类都有的 3 个（那个集团、余 8、余 16）
        assertThat(overview.grantedBuyers()).isEqualTo(
                new GrantedBuyers(MILLS / 20 * 8L, MILLS / 20 * 5L, 0, MILLS / 20 * 3L, false));
        report("指标卡的数：按企业 %d 家（钢材 %d、非钢材 %d、两类都有 %d），按购买主体归并以后 %d 个（钢材 %d、非钢材 %d、两类都有 %d）",
                overview.grantedSteelOnly() + overview.grantedNonSteelOnly() + overview.grantedBoth(),
                overview.grantedSteelOnly(), overview.grantedNonSteelOnly(), overview.grantedBoth(),
                overview.grantedBuyers().total(), overview.grantedBuyers().steelOnly(),
                overview.grantedBuyers().nonSteelOnly(), overview.grantedBuyers().both());

        QualificationStats stats = timed("按资格品类统计（1500 份申请，带驳回的主要原因和合计；语句和改动前一样）",
                () -> asOperator(merged::byCategory));
        assertThat(stats.truncated()).isFalse();
        assertThat(stats.total().applied()).as("每份申请只算一次").isEqualTo(MILLS);
        assertThat(stats.total().rejected()).isEqualTo(MILLS / 20);
        assertThat(stats.total().passed()).isEqualTo(overview.recentPassed());
        assertThat(stats.total().rejectedUnclassified()).as("造的驳回申请没有记审核内容").isEqualTo(MILLS / 20);
        assertThat(stats.total().mainRejectReasons()).isEmpty();
        assertThat(stats.categories().stream().mapToLong(c -> c.applied()).sum()).as("每份申请报了两个大类")
                .isEqualTo(MILLS * 2L);
        assertThat(stats.total().qualifiedMills()).isEqualTo(stats.steelTotal().qualifiedMills());
    }

    // ---------------------------------------------------------------- 小工具

    private static <T> T asOperator(Supplier<T> call) {
        AtomicReference<T> result = new AtomicReference<>();
        as(operator(501), () -> result.set(call.get()));
        return result.get();
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[资格性能自检] " + line);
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

    private static long qualificationId(int i) {
        return FIRST_QUALIFICATION + i;
    }

    private static long applicationId(int i) {
        return FIRST_APPLICATION + i;
    }

    private static long enterpriseId(int i) {
        return FIRST_ENTERPRISE + i;
    }
}
