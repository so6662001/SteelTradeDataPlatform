package com.sdp.params.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.params.CachedParamReader;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamChangeStore.Filter;
import com.sdp.params.ParamClock;
import com.sdp.params.ParamTestKit;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 性能自检：参数中心用到的每一条查询，在真的 TiDB 上、近两万行变更单上，看执行计划和实际扫描的行数，顺带量耗时。
 *
 * <p>近两万行远多于这张表实际会有的量（人工提交，一年几百行），为的是让“没走索引”能看出来。
 * 共用的测试环境内存紧，一次测试往库里写的总量不许超过两万行：变更单 19,747 行加生效表 58 行，一条语句最多 500 行，一个连接顺着写。
 * 数据写在照迁移脚本建的临时表里（it_params_plan_ 开头），查询用业务后台自己的账号。
 * 计划和耗时写到 target/params-perf-report.txt，方便写汇报时引用。
 */
@SdpIntegrationTest
class ParamQueryPlanIT {

    /**
     * 加上稀少类型的 3 行和生效表的 58 行，总量在两万行以内（共用测试环境的规矩）。
     * 行是按对象轮着造的，最新的 50 行是在途的变更；取这个数，在途的那 50 行里有平台参数的（下面查在途变更的几条要扫得到行）。
     */
    private static final int ROWS = 19_744;
    private static final int RULE_TYPES = 5;
    private static final int OBJECTS_PER_RULE_TYPE = 40;
    private static final int SUBMITTERS = 12;
    private static final long FIRST_SUBMITTER = 9_510_200L;
    private static final long FIRST_ID = 9_510_100_000_000L;
    private static final LocalDateTime FIRST_TIME = LocalDateTime.of(2025, 10, 1, 9, 0);
    private static final int IN_REVIEW = 30;
    private static final int PENDING = 20;
    private static final int PENDING_DUE = 5;
    /** 稀少的那个类型只有这么多行，全在表的最老的一头。 */
    private static final String RARE_TYPE = "RARE_RULE";
    private static final int RARE_ROWS = 3;

    private static final List<String> REPORT = new ArrayList<>();

    private static ParamsItDb.Tables tables;
    private static JdbcTemplate admin;
    private static JdbcTemplate app;
    private static ExplainGuard guard;
    private static JdbcParamChangeStore changes;
    private static JdbcParamEffectiveStore effective;
    private static final List<String[]> OBJECTS = new ArrayList<>();
    private static LocalDateTime lastTime;

    @BeforeAll
    static void loadData() {
        tables = ParamsItDb.create("plan");
        admin = ParamsItDb.admin();
        app = ParamsItDb.as(SdpApp.BIZ_API);
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        changes = tables.changeStore(app);
        effective = (JdbcParamEffectiveStore) tables.effectiveStores(app).platform();

        for (ParamDefinition definition : PlatformParams.all()) {
            OBJECTS.add(new String[] {PlatformParams.CHANGE_TYPE, definition.code()});
        }
        for (int t = 0; t < RULE_TYPES; t++) {
            for (int o = 0; o < OBJECTS_PER_RULE_TYPE; o++) {
                OBJECTS.add(new String[] {"RULE_TYPE_" + t, "object-" + o});
            }
        }
        long started = System.nanoTime();
        insertChanges();
        report("造数据：变更单 %d 行（%d 个对象，其中在途 %d 条），%d 毫秒", ROWS + RARE_ROWS, OBJECTS.size(),
                IN_REVIEW + PENDING, (System.nanoTime() - started) / 1_000_000);
        // 生效表：每个平台参数一行
        int version = 1;
        for (ParamDefinition definition : PlatformParams.all()) {
            effective.put(new com.sdp.common.params.EffectiveContent(PlatformParams.CHANGE_TYPE, definition.code(),
                    version++, definition.defaultValue(), FIRST_TIME, FIRST_ID), FIRST_TIME);
        }
        admin.execute("ANALYZE TABLE " + tables.change());
        admin.execute("ANALYZE TABLE " + tables.effective());
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.change(), Integer.class))
                .isEqualTo(ROWS + RARE_ROWS);
    }

    @AfterAll
    static void dropTablesAndWriteReport() {
        tables.drop();
        try {
            Path target = Path.of("target");
            Files.createDirectories(target);
            Files.write(target.resolve("params-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * 每个对象的变更轮着来：最后一条生效过的是“已生效”，更早生效的是“已被取代”，中间夹着驳回和撤回的；
     * 最新的 50 条里挑 50 个对象各留一条在途的。
     */
    private static void insertChanges() {
        String columns = "(change_id, change_no, param_type, object_key, object_name, before_value, after_value, "
                + "before_label, after_label, direction, reason, effective_mode, effective_at, announce_days, "
                + "review_required, status, version_no, in_flight_key, submitter_id, submitter_account, "
                + "submitter_name, submitted_at, reviewer_id, reviewer_account, reviewer_name, reviewed_at, "
                + "activated_at, created_at, updated_at)";
        String placeholders = "(" + "?, ".repeat(28) + "?)";
        DateTimeFormatter day = DateTimeFormatter.ofPattern("yyyyMMdd");
        Map<String, Integer> perDay = new HashMap<>();
        Map<Integer, Integer> versions = new HashMap<>();
        // 每个对象最后一条“生效过”的行是第几行：它是已生效，之前的是已被取代
        Map<Integer, Integer> lastActivated = new HashMap<>();
        int inFlightFrom = ROWS - (IN_REVIEW + PENDING);
        for (int i = 0; i < inFlightFrom; i++) {
            if (i % 5 < 3) {
                lastActivated.put(i % OBJECTS.size(), i);
            }
        }
        List<Object[]> rows = new ArrayList<>();
        for (int i = -RARE_ROWS; i < ROWS; i++) {
            LocalDateTime at = FIRST_TIME.plusMinutes(30L * (i + RARE_ROWS));
            lastTime = at;
            String[] object = i < 0 ? new String[] {RARE_TYPE, "default"} : OBJECTS.get(i % OBJECTS.size());
            int objectIndex = i < 0 ? -1 : i % OBJECTS.size();
            String status;
            Integer versionNo = null;
            String inFlightKey = null;
            LocalDateTime effectiveAt = at.plusHours(1);
            if (i < 0) {
                status = "REJECTED";
            } else if (i >= inFlightFrom) {
                int n = i - inFlightFrom;
                status = n < IN_REVIEW ? "IN_REVIEW" : "PENDING_EFFECTIVE";
                inFlightKey = object[0] + ":" + object[1];
                // 待生效的里面只有几条已经到时间
                effectiveAt = n < IN_REVIEW + PENDING_DUE ? at.plusHours(1) : at.plusDays(400);
            } else if (i % 5 < 3) {
                versionNo = versions.merge(objectIndex, 1, Integer::sum);
                status = lastActivated.get(objectIndex) == i ? "EFFECTIVE" : "SUPERSEDED";
            } else {
                status = i % 5 == 3 ? "REJECTED" : "WITHDRAWN";
            }
            String date = at.toLocalDate().format(day);
            int sequence = perDay.merge(date, 1, Integer::sum);
            long submitter = FIRST_SUBMITTER + (i + RARE_ROWS) % SUBMITTERS;
            long reviewer = FIRST_SUBMITTER + (i + RARE_ROWS + 1) % SUBMITTERS;
            boolean reviewed = !status.equals("IN_REVIEW") && !status.equals("WITHDRAWN");
            rows.add(new Object[] {FIRST_ID + i + RARE_ROWS, String.format("CHG-%s-%02d", date, sequence), object[0],
                    object[1], "对象 " + object[1], "10", Integer.toString(10 + i % 7), "10", "变更后的内容",
                    "ADJUST", "性能自检造的数据", "AT_TIME", effectiveAt, 0, 1, status, versionNo, inFlightKey,
                    submitter, "it_user_" + submitter, "测试用户", at, reviewed ? reviewer : null,
                    reviewed ? "it_user_" + reviewer : null, reviewed ? "测试用户" : null, reviewed ? at : null,
                    versionNo == null ? null : effectiveAt, at, at});
        }
        for (int from = 0; from < rows.size(); from += 500) {
            List<Object[]> batch = rows.subList(from, Math.min(rows.size(), from + 500));
            String sql = "INSERT INTO " + tables.change() + " " + columns + " VALUES "
                    + (placeholders + ", ").repeat(batch.size() - 1) + placeholders;
            admin.update(sql, batch.stream().flatMap(Arrays::stream).toArray());
        }
    }

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[参数中心性能自检] " + line);
    }

    /** 看计划、核对预算、记进报告。 */
    private static ExplainGuard.Plan check(String name, long budget, String sql, Object... args) {
        ExplainGuard.Plan plan = guard.analyze(sql, args);
        report("%s：实际扫描 %d 行（预算 %d），算子 %s", name, plan.scannedRows(), budget,
                plan.operators().stream().map(ExplainGuard.Operator::name).toList());
        plan.assertOk(budget);
        return plan;
    }

    /**
     * 列表的第一页（没有游标）在筛选条件不怎么挑行的时候，优化器有两种都说得过去的走法，哪一种看当时的统计信息：
     * 走筛选项的索引；或者按主键倒着读、条件和行数限制都推到存储层、读够一页就停。后一种在没有游标时
     * 被 TiDB 叫作 TableFullScan，但实际扫描的行数是“一页的行数 ÷ 符合条件的行的占比”这个量级，不是全表。
     * 这张表不是大表（架构文档 3.4 节的“不出现全表扫描”说的是大表），所以这里两种走法都接受，
     * 只核对实际扫描的行数；出现后一种时要求行数限制确实在计划里。
     */
    private static void checkFirstPage(String name, long budget, String sql, Object... args) {
        ExplainGuard.Plan plan = guard.analyze(sql, args);
        report("%s：实际扫描 %d 行（预算 %d），算子 %s", name, plan.scannedRows(), budget,
                plan.operators().stream().map(ExplainGuard.Operator::name).toList());
        assertThat(plan.operators()).extracting(ExplainGuard.Operator::name).contains("Limit");
        assertThat(plan.scannedRows()).as(name + " 实际扫描的行数").isLessThanOrEqualTo(budget);
    }

    /** 跑 times 次取中位数，毫秒。 */
    private static double medianMillis(int times, Supplier<?> work) {
        long[] nanos = new long[times];
        for (int i = 0; i < times; i++) {
            long started = System.nanoTime();
            work.get();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        return nanos[times / 2] / 1_000_000.0;
    }

    private static Set<String> allTypes() {
        Set<String> types = new TreeSet<>();
        OBJECTS.forEach(object -> types.add(object[0]));
        types.add(RARE_TYPE);
        return types;
    }

    /** 找待发通知时用的“现在”：比造的数据都晚。 */
    private static final LocalDateTime NOTICE_NOW = LocalDateTime.of(2027, 6, 1, 0, 0);

    /** 只有一种状态情形的筛选，列表就是一条语句。 */
    private static String listSql(Filter filter, List<Object> args) {
        List<ParamChangeStore.StatusCase> cases = filter.statusCases();
        assertThat(cases).hasSize(1);
        return changes.listSql(filter, cases.get(0), args);
    }

    private static Object[] listArgs(List<Object> args, int pageSize) {
        List<Object> all = new ArrayList<>(args);
        all.add(Long.MAX_VALUE);
        all.add(pageSize + 1);
        return all.toArray();
    }

    // ---------------------------------------------------------------- 读参数的一方

    @Test
    void 读整套平台参数_一次范围查询_只碰生效表里平台参数的那几十行() {
        ExplainGuard.Plan plan = check("读整套平台参数（param_effective）", 100, effective.findAllSql(),
                PlatformParams.CHANGE_TYPE);
        assertThat(plan.hasFullScan()).isFalse();
        check("读一个对象此刻生效的内容（param_effective 主键）", 1, effective.findSql(), PlatformParams.CHANGE_TYPE,
                "disclosure.k");

        CachedParamReader reader = new CachedParamReader(effective, new ParamClock(Clock.systemUTC()),
                Duration.ofSeconds(5));
        ParamSnapshot first = reader.fresh();
        assertThat(first.unreadableCodes()).isEmpty();
        double fresh = medianMillis(50, reader::fresh);
        double cached = medianMillis(1000, reader::snapshot);
        report("读整套平台参数耗时：直接读库中位数 %.2f 毫秒，走缓存中位数 %.4f 毫秒", fresh, cached);
        // 上限放得很宽，防的是“慢了一个数量级”；实际数字看报告
        assertThat(fresh).isLessThan(200);
        assertThat(cached).isLessThan(1);
    }

    // ---------------------------------------------------------------- 变更单：按主键和唯一键

    @Test
    void 按标识_按在途键_数当日的编号_都是点查或很小的范围() {
        check("按标识取一条变更", 1, changes.findSql(), FIRST_ID + 100);
        check("取一个对象在途的变更", 2, changes.findInFlightSql(), PlatformParams.CHANGE_TYPE + ":disclosure.k");
        check("取一个类型全部在途的变更", (IN_REVIEW + PENDING) * 2L, changes.findInFlightOfTypeSql(),
                PlatformParams.CHANGE_TYPE + ":", PlatformParams.CHANGE_TYPE + ";");
        String prefix = "CHG-" + lastTime.toLocalDate().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-";
        check("数当日已有的申请编号", 60, changes.countByNoSql(), prefix, prefix + "~");
    }

    // ---------------------------------------------------------------- 生效任务

    @Test
    void 找到时间的待生效变更_只扫待生效的那几行() {
        ExplainGuard.Plan plan = check("找到时间的待生效变更", PENDING * 2L, changes.findDueSql(), lastTime.plusDays(1),
                100);
        assertThat(plan.hasFullScan()).isFalse();
        List<ParamChange> due = changes.findDue(lastTime.plusDays(1), 100);
        assertThat(due).hasSize(PENDING_DUE);
        assertThat(due).isSortedAccordingTo((a, b) -> a.effectiveAt().compareTo(b.effectiveAt()));
        report("找到时间的待生效变更耗时：中位数 %.2f 毫秒", medianMillis(30, () -> changes.findDue(lastTime, 100)));
    }

    @Test
    void 找还有通知没发的变更_只碰带标记的那几行_不随表的大小长() {
        // 表里近两万行都没有标记，给其中 3 行打上
        admin.update("UPDATE " + tables.change() + " SET notice_pending = 'ANNOUNCEMENT' WHERE change_id IN (?, ?)",
                FIRST_ID + 10, FIRST_ID + 5000);
        admin.update("UPDATE " + tables.change() + " SET notice_pending = 'REVIEW_PENDING' WHERE change_id = ?",
                FIRST_ID + 20);
        try {
            ExplainGuard.Plan plan = check("找还有通知没发的变更", 10, changes.findNoticePendingSql(),
                    changes.findNoticePendingArgs(NOTICE_NOW, 100));
            assertThat(plan.hasFullScan()).isFalse();
            assertThat(changes.findNoticePending(NOTICE_NOW, 100))
                    .extracting(pending -> pending.change().changeId())
                    .containsExactly(FIRST_ID + 10, FIRST_ID + 5000, FIRST_ID + 20);
            report("找还有通知没发的变更耗时：中位数 %.2f 毫秒",
                    medianMillis(30, () -> changes.findNoticePending(NOTICE_NOW, 100)));
        } finally {
            admin.update("UPDATE " + tables.change() + " SET notice_pending = NULL WHERE notice_pending IS NOT NULL");
        }
    }

    @Test
    void 找撤销申请还没通知复核人的变更_只碰撤销待复核的那几行_不随表的大小长() {
        // 表里近两万行都不是撤销待复核，把其中 3 行（原来都是已撤回）改成撤销待复核：两行还没通知，一行通知过了
        admin.update("UPDATE " + tables.change() + " SET status = 'CANCEL_REVIEW', cancel_status = 'APPLIED', "
                + "cancel_applicant_id = 1, cancel_applied_at = ? WHERE change_id IN (?, ?, ?)", lastTime,
                FIRST_ID + 27, FIRST_ID + 6002, FIRST_ID + 9002);
        admin.update("UPDATE " + tables.change() + " SET cancel_notified_at = ? WHERE change_id = ?", lastTime,
                FIRST_ID + 9002);
        try {
            ExplainGuard.Plan plan = check("找撤销申请还没通知复核人的变更", 10, changes.findCancelNoticePendingSql(), 100);
            assertThat(plan.hasFullScan()).isFalse();
            assertThat(plan.operators()).anySatisfy(operator ->
                    assertThat(operator.accessObject()).contains("idx_param_change_status"));
            assertThat(changes.findNoticePending(NOTICE_NOW, 100))
                    .extracting(pending -> pending.change().changeId())
                    .containsExactly(FIRST_ID + 27, FIRST_ID + 6002);

            // 列表里“等我复核的撤销申请”：撤销待复核、不是我申请撤销的
            List<ParamChangeStore.StatusCase> cases = new Filter(allTypes(), null, null, null, null, 2L).statusCases();
            assertThat(cases).extracting(ParamChangeStore.StatusCase::status)
                    .containsExactly(ParamChangeStatus.IN_REVIEW, ParamChangeStatus.CANCEL_REVIEW);
            List<Object> args = new ArrayList<>();
            String cancelToReview = changes.listSql(new Filter(allTypes(), null, null, null, null, 2L), cases.get(1),
                    args);
            check("列表：待我复核的撤销申请（撤销待复核、不是我申请的）", 20, cancelToReview, listArgs(args, 20));
            assertThat(changes.list(new Filter(allTypes(), null, ParamChangeStatus.CANCEL_REVIEW, null, null, 2L),
                    null, 20).items()).extracting(ParamChange::changeId)
                    .containsExactly(FIRST_ID + 9002, FIRST_ID + 6002, FIRST_ID + 27);
            // 申请的人自己看不到
            assertThat(changes.list(new Filter(allTypes(), null, ParamChangeStatus.CANCEL_REVIEW, null, null, 1L),
                    null, 20).items()).isEmpty();
        } finally {
            // 改回原来的已撤回
            admin.update("UPDATE " + tables.change() + " SET status = 'WITHDRAWN', cancel_status = NULL, "
                    + "cancel_applicant_id = NULL, cancel_applied_at = NULL, cancel_notified_at = NULL "
                    + "WHERE status = 'CANCEL_REVIEW'");
        }
    }

    // ---------------------------------------------------------------- 两项一起改

    @Test
    void 按变更单取两条_按变更单改两行_都走变更单标识上的索引_不随表的大小长() {
        // 表里近两万行都不是两项一起改的，给其中两行连成一张变更单
        long pairId = FIRST_ID + 300;
        admin.update("UPDATE " + tables.change() + " SET pair_id = ? WHERE change_id IN (?, ?)", pairId, pairId,
                pairId + 1);
        try {
            ExplainGuard.Plan plan = check("按变更单取两条变更", 4, changes.findPairSql(), pairId);
            assertThat(plan.hasFullScan()).isFalse();
            assertThat(changes.findPair(pairId)).extracting(ParamChange::changeId)
                    .containsExactly(pairId, pairId + 1);
            report("按变更单取两条变更耗时：中位数 %.2f 毫秒", medianMillis(30, () -> changes.findPair(pairId)));

            // 写入的语句只看计划、不执行：参数的个数各不一样，按问号的个数补
            for (String sql : changes.pairUpdateSqls()) {
                Object[] args = new Object[(int) sql.chars().filter(c -> c == '?').count()];
                Arrays.fill(args, 1);
                ExplainGuard.Plan update = guard.explain(sql, args);
                report("按变更单改两行：算子 %s｜%s", update.operators().stream().map(ExplainGuard.Operator::name)
                        .toList(), sql.substring(0, Math.min(60, sql.length())));
                assertThat(update.hasFullScan()).as(sql).isFalse();
                assertThat(update.operators()).as(sql).anySatisfy(operator ->
                        assertThat(operator.accessObject()).contains("idx_param_change_pair"));
            }
        } finally {
            admin.update("UPDATE " + tables.change() + " SET pair_id = NULL WHERE pair_id IS NOT NULL");
        }
    }

    // ---------------------------------------------------------------- 历史版本

    @Test
    void 一个对象的历史版本_只扫这个对象的行() {
        long perObject = ROWS / OBJECTS.size() + 2;
        check("一个对象的历史版本", perObject * 2, changes.versionsSql(), PlatformParams.CHANGE_TYPE, "disclosure.k");
        List<ParamChange> versions = changes.versions(PlatformParams.CHANGE_TYPE, "disclosure.k");
        assertThat(versions).isNotEmpty();
        assertThat(versions.get(0).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(versions.stream().skip(1)).allSatisfy(change ->
                assertThat(change.status()).isEqualTo(ParamChangeStatus.SUPERSEDED));
        report("一个对象的历史版本（%d 版）耗时：中位数 %.2f 毫秒", versions.size(),
                medianMillis(30, () -> changes.versions(PlatformParams.CHANGE_TYPE, "disclosure.k")));
    }

    // ---------------------------------------------------------------- 变更记录的列表

    @Test
    void 列表_带对象的_带状态的_带提交人的_扫描行数和一页的大小是一个量级_不随表的大小长() {
        int pageSize = 20;
        List<Object> args = new ArrayList<>();
        String byObject = listSql(new Filter(Set.of(PlatformParams.CHANGE_TYPE), "disclosure.k", null, null,
                null), args);
        check("列表：一个对象的变更记录", 100, byObject, listArgs(args, pageSize));

        args = new ArrayList<>();
        String toReview = listSql(new Filter(allTypes(), null, ParamChangeStatus.IN_REVIEW, null,
                FIRST_SUBMITTER), args);
        check("列表：待我复核（待复核、不是我提交的）", IN_REVIEW * 2L + 20, toReview, listArgs(args, pageSize));

        args = new ArrayList<>();
        String byStatus = listSql(new Filter(allTypes(), null, ParamChangeStatus.REJECTED, null, null),
                args);
        // 已驳回的占全表两成：走（状态，标识，类型）的索引是五十来行，按主键倒着读是一两百行
        checkFirstPage("列表：某个状态的变更记录（第一页）", 600, byStatus, listArgs(args, pageSize));
        List<Object> next = new ArrayList<>(args);
        next.add(FIRST_ID + ROWS / 2);
        next.add(pageSize + 1);
        check("列表：某个状态的变更记录（后续页，带游标）", 600, byStatus, next.toArray());

        args = new ArrayList<>();
        String mine = listSql(new Filter(allTypes(), null, null, FIRST_SUBMITTER + 3, null), args);
        // 一个人提交的占全表十二分之一
        checkFirstPage("列表：我提交的（第一页）", 600, mine, listArgs(args, pageSize));
        next = new ArrayList<>(args);
        next.add(FIRST_ID + ROWS / 2);
        next.add(pageSize + 1);
        check("列表：我提交的（后续页，带游标）", 600, mine, next.toArray());

    }

    @Test
    void 列表_什么筛选都不带_顺着主键从新到旧读到够一页就停() {
        int pageSize = 20;
        List<Object> args = new ArrayList<>();
        String all = listSql(new Filter(allTypes(), null, null, null, null), args);

        // 第一页没有游标：按主键倒着读到够一页就停（见 checkFirstPage 的说明）
        checkFirstPage("列表：全部变更记录（第一页）", 100, all, listArgs(args, pageSize));

        // 第二页起带着游标，是主键的范围扫描，守卫的规则全都满足
        List<Object> next = new ArrayList<>(args);
        next.add(FIRST_ID + ROWS / 2);
        next.add(pageSize + 1);
        check("列表：全部变更记录的后续页（带游标）", 100, all, next.toArray());
    }

    @Test
    void 列表_什么筛选都不带而且看得到的类型在表里很少_不会顺着主键扫过整张表() {
        // 这个类型只有 3 行，全在最老的一头：要是顺着主键从新到旧找，得扫过整张表才凑得出这一页。
        // 统计信息是新的时候，优化器会改走（变更类型，对象键，标识）的索引
        List<Object> args = new ArrayList<>();
        String sql = listSql(new Filter(Set.of(RARE_TYPE), null, null, null, null), args);
        check("列表：只看得到一个很少见的类型、不带别的筛选", 100, sql, listArgs(args, 20));
        KeysetPage<ParamChange> page = changes.list(new Filter(Set.of(RARE_TYPE), null, null, null, null), null, 20);
        assertThat(page.items()).hasSize(RARE_ROWS);
        report("同上的耗时（近两万行）：中位数 %.2f 毫秒", medianMillis(10,
                () -> changes.list(new Filter(Set.of(RARE_TYPE), null, null, null, null), null, 20)));
    }

    @Test
    void 列表_一页一页翻到底_每一页的耗时不随翻的深度变长() {
        Filter filter = new Filter(allTypes(), null, ParamChangeStatus.REJECTED, null, null);
        String cursor = null;
        int pages = 0;
        int rows = 0;
        long worst = 0;
        long firstPage = 0;
        do {
            long started = System.nanoTime();
            KeysetPage<ParamChange> page = changes.list(filter, cursor, 100);
            long nanos = System.nanoTime() - started;
            if (pages == 0) {
                firstPage = nanos;
            }
            worst = Math.max(worst, nanos);
            rows += page.items().size();
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);
        report("列表翻到底：%d 页共 %d 行，第一页 %.2f 毫秒，最慢的一页 %.2f 毫秒", pages, rows, firstPage / 1_000_000.0,
                worst / 1_000_000.0);
        assertThat(rows).isEqualTo(admin.queryForObject("SELECT COUNT(*) FROM " + tables.change()
                + " WHERE status = 'REJECTED'", Integer.class));
        assertThat(worst).isLessThan(Duration.ofSeconds(2).toNanos());
    }

    // ---------------------------------------------------------------- 写入

    @Test
    void 状态变更的每一条更新_都按主键或对象的索引定位_不扫表() {
        String table = tables.change();
        LocalDateTime now = lastTime;
        Map<String, Object[]> updates = new java.util.LinkedHashMap<>();
        updates.put("UPDATE " + table + " SET status = 'PENDING_EFFECTIVE', updated_at = ? WHERE change_id = ? "
                + "AND status = 'IN_REVIEW' AND submitter_id <> ?", new Object[] {now, FIRST_ID + 100, 1L});
        updates.put("UPDATE " + table + " SET status = 'EFFECTIVE', in_flight_key = NULL, updated_at = ? "
                + "WHERE change_id = ? AND status = 'PENDING_EFFECTIVE' AND effective_at <= ?",
                new Object[] {now, FIRST_ID + 100, now});
        // 取代上一个版本：用的就是存取实现里真的那一条语句
        updates.put(changes.supersedeSql(),
                new Object[] {now, 1L, now, PlatformParams.CHANGE_TYPE, "disclosure.k", 1L});
        long perObject = ROWS / OBJECTS.size() + 2;
        for (Map.Entry<String, Object[]> update : updates.entrySet()) {
            ExplainGuard.Plan plan = guard.explain(update.getKey(), update.getValue());
            report("更新语句的计划：估计扫描 %d 行，算子 %s，读的是 %s —— %s", plan.scannedRows(),
                    plan.operators().stream().map(ExplainGuard.Operator::name).toList(),
                    plan.operators().stream().filter(ExplainGuard.Operator::isScan)
                            .map(ExplainGuard.Operator::accessObject).toList(),
                    update.getKey().substring(0, Math.min(70, update.getKey().length())).replace(table, "param_change"));
            plan.assertOk(perObject * 2);
        }
        assertThat(guard.explain(changes.supersedeSql(), updates.get(changes.supersedeSql())).operators())
                .anySatisfy(operator -> assertThat(operator.accessObject()).contains("idx_param_change_object"));
    }

    @Test
    void 一条变更从提交到生效_连真库的整条链路耗时() {
        ParamsItDb.Tables flow = ParamsItDb.create("planflow");
        try {
            JdbcTemplate jdbc = ParamsItDb.as(SdpApp.BIZ_API);
            ParamTestKit kit = new ParamTestKit(flow.changeStore(jdbc), flow.effectiveStores(jdbc),
                    ParamsItDb.transaction(jdbc), 9_510_900_000_000L);
            int rounds = 20;
            long[] submit = new long[rounds];
            long[] approve = new long[rounds];
            for (int i = 0; i < rounds; i++) {
                // 达标参数：须复核、不用公告
                String value = Integer.toString(81 + i % 2);
                long t0 = System.nanoTime();
                long id = kit.as(ParamTestKit.OPERATOR, () -> kit.service.submit(kit.platformNow(
                        "compliance.timelinessThreshold", value))).change().changeId();
                long t1 = System.nanoTime();
                kit.as(ParamTestKit.SUPER, () -> kit.service.approve(id, null));
                long t2 = System.nanoTime();
                submit[i] = t1 - t0;
                approve[i] = t2 - t1;
            }
            Arrays.sort(submit);
            Arrays.sort(approve);
            report("整条链路（每次操作新开连接，没有连接池）：提交中位数 %.1f 毫秒，复核通过并当场生效中位数 %.1f 毫秒",
                    submit[rounds / 2] / 1_000_000.0, approve[rounds / 2] / 1_000_000.0);
            assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "compliance.timelinessThreshold")
                    .orElseThrow().versionNo()).isEqualTo(rounds);
            assertThat(submit[rounds / 2]).isLessThan(Duration.ofSeconds(2).toNanos());
            assertThat(approve[rounds / 2]).isLessThan(Duration.ofSeconds(2).toNanos());
        } finally {
            flow.drop();
        }
    }
}
