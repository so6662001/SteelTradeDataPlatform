package com.sdp.masterdata.change.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.change.ChangeActor;
import com.sdp.masterdata.change.ChangeOp;
import com.sdp.masterdata.change.ChangeOpKind;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.change.MasterChange;
import com.sdp.masterdata.change.MasterChangeService.DraftCommand;
import com.sdp.masterdata.change.MasterChangeService.SubmitCommand;
import com.sdp.masterdata.change.MasterChangeStatus;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import com.sdp.testsupport.guard.Violation;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 性能自检：变更单、归一回补批次和字典版本号这五张表都是小表（一年几百张变更单、十二个批次）。这里灌进远大于它的数据
 * （6000 张变更单、60 个批次、12000 条待回补项、每种字典 200 条版本记录），更新统计信息以后逐条看查询语句的执行计划
 * 和实际扫描的行数，再量各个操作的耗时。表是照迁移脚本建的临时表（it_mdc_plan_ 开头）；每张表灌的行数都不到 2 万，每批 500 行。
 *
 * <p>更新语句都是按主键改一行（变更单）或者按唯一索引的前缀改几行（待回补项补日志标识），计划只看、不执行。
 * 实测的数字写在 backend/README.md“主数据变更流程”和任务汇报里。
 */
@SdpIntegrationTest
class MasterChangePlanIT {

    private static final int CHANGES = 6000;
    private static final int PENDING = 100;
    private static final int IN_REVIEW = 60;
    private static final int DRAFTS = 40;
    private static final int NOTICE = 20;
    private static final int BATCHES = 60;
    private static final int ITEMS_PER_BATCH = 200;
    private static final int VERSIONS_PER_DICT = 200;

    private static final long FIRST_CHANGE_ID = 9_605_100_000_000L;
    private static final long FIRST_BATCH_ID = 9_605_200_000_000L;
    private static final long FIRST_ITEM_ID = 9_605_300_000_000L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 20);

    private static MasterChangeItDb db;
    private static ExplainGuard guard;
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Violation> FAILED = new ArrayList<>();

    @BeforeAll
    static void load() {
        db = new MasterChangeItDb("plan");
        db.create();
        db.today(TODAY);
        guard = new ExplainGuard((sql, args) -> db.biz.queryForList(sql, args));

        String ops = db.json.writeOps(List.of(new ChangeOp(ChangeOpKind.GRADE_CREATE, Map.of("code", "IT-T-M1-05"))));
        String impact = "{\"rows\":[],\"warnings\":[]," + "\"note\":\"" + "性能自检".repeat(300) + "\"}";
        List<Object[]> changes = new ArrayList<>();
        for (int i = 0; i < CHANGES; i++) {
            // 最新的 200 张里放待生效、待复核和草稿，别的都是已生效：和真的分布一样，绝大多数是走完了的
            int fromEnd = CHANGES - 1 - i;
            String status = fromEnd < PENDING ? "PENDING_EFFECTIVE" : fromEnd < PENDING + IN_REVIEW ? "IN_REVIEW"
                    : fromEnd < PENDING + IN_REVIEW + DRAFTS ? "DRAFT" : "EFFECTIVE";
            LocalDate day = TODAY.minusDays(fromEnd / 20);
            changes.add(new Object[] {FIRST_CHANGE_ID + i, String.format("MDC-%s-%03d",
                    day.toString().replace("-", ""), i % 20 + 1), ops, impact, status,
                    status.equals("PENDING_EFFECTIVE") ? TODAY.plusDays(fromEnd % 10 - 2) : day,
                    fromEnd < NOTICE ? 1 + fromEnd % 3 : 0});
        }
        List<Object[]> batches = new ArrayList<>();
        List<Object[]> items = new ArrayList<>();
        for (int b = 0; b < BATCHES; b++) {
            batches.add(new Object[] {FIRST_BATCH_ID + b, LocalDate.of(2022, 1, 1).plusMonths(b),
                    b == BATCHES - 1 ? "PENDING" : "PUBLISHED"});
            for (int n = 0; n < ITEMS_PER_BATCH; n++) {
                // 一张变更单 4 条待回补项
                long change = FIRST_CHANGE_ID + (b * ITEMS_PER_BATCH + n) / 4;
                items.add(new Object[] {FIRST_ITEM_ID + b * 1000L + n, FIRST_BATCH_ID + b, change, "MDC-PLAN-" + b,
                        n % 4});
            }
        }
        List<Object[]> versions = new ArrayList<>();
        for (DictType type : DictType.values()) {
            for (int v = 2; v <= VERSIONS_PER_DICT; v++) {
                versions.add(new Object[] {type.code(), v, "2026.12." + v, "MDC-PLAN-" + v});
            }
        }

        insert("INSERT INTO " + db.itName("master_change") + " (change_id, change_no, object_type, category_code, "
                + "target, content, ops, op_count, permission_change, status, revision, impact, effective_date, "
                + "recalc_requested, impact_acked, submitter_id, submitter_name, notice_pending, apply_attempts, "
                + "created_at, updated_at) VALUES ",
                "(?,?,'MATERIAL','PIPE','性能自检','性能自检的变更',?,1,0,?,1,?,?,0,0,9605001,'起草人甲',?,0,NOW(3),NOW(3))",
                changes.stream().map(row -> new Object[] {row[0], row[1], row[2], row[4], row[3], row[5], row[6]})
                        .toList());
        insert("INSERT INTO " + db.itName("norm_backfill_batch") + " (batch_id, effective_date, status, created_at, "
                + "updated_at) VALUES ", "(?,?,?,NOW(3),NOW(3))", batches);
        insert("INSERT INTO " + db.itName("norm_backfill_item") + " (item_id, batch_id, change_id, change_no, "
                + "op_index, change_type, product_id, product_name, change_text, target_spec, handler_id, "
                + "handler_name, reviewer_id, reviewer_name, reviewed_at, change_effective_date, created_at, "
                + "updated_at) VALUES ", "(?,?,?,?,?,'ALIAS_ADD',700501,'焊管','性能自检的归一变更','DN15',9605001,"
                        + "'起草人甲',9605002,'复核人乙',NOW(3),'2026-11-20',NOW(3),NOW(3))", items);
        insert("INSERT INTO " + db.itName("md_dict_version_log") + " (dict_type, version_seq, version_label, "
                + "change_ref, changed_at) VALUES ", "(?,?,?,?,NOW(3))", versions);
        // 现行版本号和版本记录要对得上：每种字典都已经到第 200 版
        db.admin.update("UPDATE " + db.itName("md_dict_version") + " SET version_seq = ?, version_label = ? "
                + "WHERE dict_type <> ''", VERSIONS_PER_DICT, "2026.12." + VERSIONS_PER_DICT);
        for (String table : List.of("master_change", "norm_backfill_batch", "norm_backfill_item", "md_dict_version",
                "md_dict_version_log")) {
            db.admin.execute("ANALYZE TABLE " + db.itName(table));
        }
        REPORT.add(String.format("  [数据量] 变更单 %d 行（待生效 %d、待复核 %d、草稿 %d、有通知没发完的 %d），"
                + "回补批次 %d 行，待回补项 %d 行，字典版本号 %d 行，版本记录 %d 行", count("master_change"), PENDING,
                IN_REVIEW, DRAFTS, NOTICE, count("norm_backfill_batch"), count("norm_backfill_item"),
                count("md_dict_version"), count("md_dict_version_log")));
        MasterChangeItDb.login(MasterChangeItDb.DRAFTER);
    }

    @AfterAll
    static void dropTables() {
        MasterChangeItDb.logout();
        System.out.println("==== 主数据变更流程：执行计划和耗时 ====");
        REPORT.forEach(System.out::println);
        db.close();
    }

    private static int count(String table) {
        return db.admin.queryForObject("SELECT COUNT(*) FROM " + db.itName(table), Integer.class);
    }

    private static void insert(String head, String tuple, List<Object[]> rows) {
        int chunk = 500;
        assertThat(rows.size()).as("一张表灌的行数").isLessThanOrEqualTo(20_000);
        for (int from = 0; from < rows.size(); from += chunk) {
            List<Object[]> part = rows.subList(from, Math.min(rows.size(), from + chunk));
            List<Object> args = new ArrayList<>();
            part.forEach(row -> args.addAll(Arrays.asList(row)));
            db.admin.update(head + String.join(",", Collections.nCopies(part.size(), tuple)), args.toArray());
        }
    }

    /** 查询语句：真的执行一遍，不许有全表、全索引扫描，扫描行数不超过预算。 */
    private static void indexed(String label, long budget, String sql, Object... args) {
        Plan plan = guard.analyze(sql, args);
        REPORT.add(String.format("  [走索引] %-34s 扫描 %5d 行（预算 %d）  %s", label, plan.scannedRows(), budget,
                scans(plan)));
        FAILED.addAll(plan.check(budget));
    }

    /** 更新语句：只看计划、不执行，不许有全表、全索引扫描。 */
    private static void planned(String label, String sql, Object... args) {
        Plan plan = guard.explain(sql, args);
        REPORT.add(String.format("  [只看计划] %-32s %s", label, plan.operators().stream()
                .map(ExplainGuard.Operator::name).collect(Collectors.joining(" > "))));
        assertThat(plan.hasFullScan()).as(label + " 不许全表扫描").isFalse();
    }

    private static String scans(Plan plan) {
        return plan.operators().stream().filter(ExplainGuard.Operator::isScan)
                .map(op -> op.name() + "(" + op.accessObject().replaceAll("table:\\w+,? ?", "").trim() + ")")
                .collect(Collectors.joining(" + "));
    }

    @AfterEach
    void noViolations() {
        List<Violation> failed = List.copyOf(FAILED);
        FAILED.clear();
        Violation.assertNone(failed);
    }

    private static void timed(String label, int rounds, double p95LimitMillis, Supplier<Object> work) {
        work.get();
        long[] nanos = new long[rounds];
        for (int i = 0; i < rounds; i++) {
            long start = System.nanoTime();
            work.get();
            nanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(nanos);
        double p50 = nanos[rounds / 2] / 1_000_000.0;
        double p95 = nanos[Math.min(rounds - 1, (int) (rounds * 0.95))] / 1_000_000.0;
        REPORT.add(String.format("  [耗时]   %-34s p50=%.1f ms  p95=%.1f ms（%d 次，上限 %.0f ms）", label, p50, p95,
                rounds, p95LimitMillis));
        // 上限放得宽，只用来发现数量级的问题；测试环境是单机的 TiDB，和别的线共用
        assertThat(p95).as(label + " 的 p95 耗时（毫秒）").isLessThan(p95LimitMillis);
    }

    // ---------------------------------------------------------------- 执行计划

    @Test
    void 变更单_按标识取_列表_到期的_通知没发完的_当日最大单号_都走索引() {
        long middle = FIRST_CHANGE_ID + CHANGES / 2;
        indexed("变更单：按标识取一张", 1, db.store.findSql(), middle);
        indexed("变更单：列表第一页（21 条）", 21, db.store.pageSql(21), Long.MAX_VALUE);
        indexed("变更单：列表接着取", 21, db.store.pageSql(21), middle);
        indexed("变更单：按状态筛第一页（待复核）", 2 * 21, db.store.pageByStatusSql(21), "IN_REVIEW", Long.MAX_VALUE);
        indexed("变更单：按状态筛接着取（已生效）", 2 * 21, db.store.pageByStatusSql(21), "EFFECTIVE", middle);
        // 到期的：待生效的一共 100 张，索引上读这一段、回表看生效日期
        indexed("变更单：到期要生效的（一次 50 张）", 2L * PENDING, db.store.dueSql(50), "PENDING_EFFECTIVE", TODAY,
                db.clock.now());
        indexed("变更单：通知没发完的（一次 50 张）", NOTICE, db.store.pendingNoticeSql(50));
        indexed("变更单：当日最大的单号", 20, db.store.lastNoSql(), "MDC-20261120-", "MDC-20261120-\uffff");
        indexed("变更单：没有单子的一天的最大单号", 1, db.store.lastNoSql(), "MDC-20270101-", "MDC-20270101-\uffff");
    }

    @Test
    void 变更单的更新都是按主键改一行() {
        String table = db.itName("master_change");
        planned("变更单：提交（带条件的更新）", "UPDATE " + table + " SET status = 'IN_REVIEW' WHERE change_id = ? "
                + "AND status = 'ASSESSING' AND revision = ? AND submitter_id = ?", FIRST_CHANGE_ID, 1, 9605001L);
        planned("变更单：复核", "UPDATE " + table + " SET status = 'PENDING_EFFECTIVE' WHERE change_id = ? "
                + "AND status = 'IN_REVIEW' AND submitter_id <> ?", FIRST_CHANGE_ID, 9605002L);
        planned("变更单：生效", "UPDATE " + table + " SET status = 'EFFECTIVE' WHERE change_id = ? "
                + "AND status = 'PENDING_EFFECTIVE' AND effective_date <= ?", FIRST_CHANGE_ID, TODAY);
        planned("待回补项：补上变更日志的标识", "UPDATE " + db.itName("norm_backfill_item") + " SET dim_log_id = ? "
                + "WHERE change_id = ? AND op_index = ? AND dim_log_id IS NULL", 1L, FIRST_CHANGE_ID, 0);
    }

    @Test
    void 回补批次和待回补项_按标识_按回补生效日_按批次_按变更单取_都走索引() {
        long batch = FIRST_BATCH_ID + 30;
        indexed("批次：按标识取一个", 1, db.backfillStore.findBatchSql(), batch);
        indexed("批次：按回补生效日取一个", 2, db.backfillStore.findBatchByDateSql(), LocalDate.of(2024, 7, 1));
        indexed("批次：列表第一页（21 个）", 2 * 21, db.backfillStore.pageBatchesSql(21), LocalDate.of(9999, 12, 31));
        indexed("批次：列表接着取", 2 * 21, db.backfillStore.pageBatchesSql(21), LocalDate.of(2024, 7, 1));
        indexed("待回补项：一个批次的第一页（51 条）", 2 * 51, db.backfillStore.pageItemsSql(51), batch, 0L);
        indexed("待回补项：一个批次接着取", 2 * 51, db.backfillStore.pageItemsSql(51), batch,
                FIRST_ITEM_ID + 30 * 1000L + 100);
        indexed("待回补项：一张变更单生成的（4 条）", 2 * 4, db.backfillStore.itemsOfChangeSql(), FIRST_CHANGE_ID + 77);
        indexed("待回补项：一个批次有几条（200 条）", ITEMS_PER_BATCH, db.backfillStore.countItemsSql(), batch);
    }

    @Test
    void 字典版本号_取一种_取全部_版本记录_都走主键() {
        indexed("字典版本号：取一种", 1, db.dictStore.findSql(), DictType.CATEGORY.code());
        Object[] all = Arrays.stream(DictType.values()).map(DictType::code).toArray();
        indexed("字典版本号：九种一起取", 9, db.dictStore.allSql(all.length), all);
        indexed("字典版本号：一种的最近 20 条版本记录", 20, db.dictStore.historySql(20), DictType.CATEGORY.code());
    }

    // ---------------------------------------------------------------- 耗时

    @Test
    void 各个操作的耗时() {
        ChangeActor drafter = MasterChangeItDb.DRAFTER;
        ChangeActor reviewer = MasterChangeItDb.REVIEWER;
        long middle = FIRST_CHANGE_ID + CHANGES / 2;
        timed("页面：变更记录一页（20 条）", 200, 200, () -> db.service.page(null, null, 20));
        timed("页面：按状态筛一页（20 条）", 200, 200, () -> db.service.page(MasterChangeStatus.EFFECTIVE, null, 20));
        timed("页面：一张变更单的详情", 200, 200, () -> db.service.get(middle));
        timed("页面：归一回补的概览", 100, 300, () -> db.backfill.overview());
        timed("页面：一个批次的待回补项一页（50 条）", 100, 300, () -> db.backfill.items(FIRST_BATCH_ID + 30, null, 50));
        timed("页面：历次回补批次一页（20 个）", 100, 300, () -> db.backfill.batches(null, 20));
        timed("字典版本号：九种一起取", 200, 200, () -> db.dictVersions.all());
        timed("定时任务：一轮（没有到期的）", 50, 500, () -> {
            db.today(TODAY.minusDays(30));
            int done = db.activator.activateDue();
            db.today(TODAY);
            return done;
        });

        ChangeOp alias = new ChangeOp(ChangeOpKind.ALIAS_ADD,
                Map.of("valueId", 12, "aliasText", "4分管", "enterpriseId", 0, "fromPending", true));
        DraftCommand command = new DraftCommand("PIPE", "性能自检", null, List.of(alias));
        List<Long> created = new ArrayList<>();
        timed("建草稿", 30, 1000, () -> {
            MasterChange change = db.service.create(command, drafter);
            created.add(change.changeId());
            return change;
        });
        int[] next = {0};
        timed("影响评估（四个改动入口是替身）", 25, 1000, () -> db.service.assess(created.get(next[0]++), drafter));
        next[0] = 0;
        timed("提交", 25, 1000, () -> db.service.submit(created.get(next[0]++),
                new SubmitCommand("性能自检", TODAY, false, false), drafter));
        next[0] = 0;
        MasterChangeItDb.login(reviewer);
        timed("复核通过（生成待回补项、挂批次）", 25, 1000, () -> db.service.approve(created.get(next[0]++), null,
                reviewer));
        next[0] = 0;
        timed("到期生效（补日志标识、字典版本号加一）", 25, 1000, () -> {
            boolean activated = db.activator.activate(created.get(next[0]++));
            assertThat(activated).as("量的是生效成了的那条路").isTrue();
            return activated;
        });
        assertThat(db.dictVersions.current(DictType.DIMENSION_VALUES).seq()).isEqualTo(VERSIONS_PER_DICT + 26L);
        assertThat(db.backfill.itemsOfChange(created.get(0)).get(0).dimLogId()).isNotNull();
    }
}
