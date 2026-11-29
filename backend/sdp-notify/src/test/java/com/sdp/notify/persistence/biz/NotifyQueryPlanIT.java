package com.sdp.notify.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyProperties;
import com.sdp.notify.NotifyTables;
import com.sdp.notify.dispatch.NotifyDispatcher;
import com.sdp.notify.dispatch.RecipientResolver;
import com.sdp.notify.persistence.biz.NotifyItDb.FakeDirectory;
import com.sdp.notify.publish.OutboxNotificationPublisher;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.guard.ExplainGuard;
import com.sdp.testsupport.guard.ExplainGuard.Operator;
import com.sdp.testsupport.guard.ExplainGuard.Plan;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 性能自检：通知组件每一条读写语句，在真的 TiDB 上、几万行数据上，都走主键或索引的范围扫描、
 * 只碰用得到的月分区、扫描行数在预算内；顺带量一下发布和投递的耗时。
 *
 * <p>数据写在照迁移脚本建的临时表里（it_notify_plan_ 开头），读写用业务后台服务的真实账号。
 * 被检查的语句就是各个存储类里实际执行的那几条，不是另写的。计划和耗时写到 target/notify-perf-report.txt。
 */
@SdpIntegrationTest
class NotifyQueryPlanIT {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final long FIRST_ENTERPRISE = NotifyItDb.FIRST_ENTERPRISE + 5000;
    private static final int ENTERPRISES = 200;
    private static final int USERS_PER_ENTERPRISE = 5;
    private static final int MESSAGES_PER_USER = 30;
    /** 消息最多的一个人：三千条，其中两千条未读。 */
    private static final long HEAVY_ENTERPRISE = FIRST_ENTERPRISE;
    private static final long HEAVY_USER = 7_000_001L;
    private static final int HEAVY_MESSAGES = 3_000;
    /** 人最多的一家企业：四百个人各二十条。查其中一个人的消息，不能把别人的八千条都扫一遍。 */
    private static final long BIG_ENTERPRISE = FIRST_ENTERPRISE + 4000;
    private static final int BIG_USERS = 400;
    private static final int BIG_MESSAGES_PER_USER = 20;
    private static final long BIG_USER = 8_000_123L;
    private static final int PLATFORM_USERS = 20;
    private static final int MESSAGES_PER_PLATFORM_USER = 400;
    private static final int DAYS = 60;

    private static final List<String> REPORT = new ArrayList<>();

    private static NotifyTables tables;
    private static JdbcTemplate app;
    private static JdbcTemplate admin;
    private static TransactionTemplate tx;
    private static ExplainGuard guard;
    private static LocalDate today;
    private static LocalDate from;
    private static LocalDate to;

    private static JdbcNotifyInboxStore inbox;
    private static JdbcNotifyDeliveryStore deliveries;
    private static JdbcNotifyAttemptStore attempts;
    private static JdbcNotifyEventStore events;
    private static JdbcNotifyOutboxStore outbox;
    private static JdbcNotifySendQueueStore queue;

    private static long sampleEventId;
    private static long sampleDeliveryId;
    private static LocalDate sampleDate;
    private static long sampleMessageId;

    @BeforeAll
    static void loadData() {
        tables = NotifyItDb.create("plan");
        app = NotifyItDb.as(SdpApp.BIZ_API);
        admin = NotifyItDb.admin();
        tx = NotifyItDb.transaction(app);
        guard = new ExplainGuard((sql, args) -> app.queryForList(sql, args));
        today = LocalDate.now(ZONE);
        // 和站内信服务用的窗口一样：最近 90 天，结束日多留一天
        from = today.minusDays(89);
        to = today.plusDays(1);
        inbox = new JdbcNotifyInboxStore(app, tables.inbox());
        deliveries = new JdbcNotifyDeliveryStore(app, tables.delivery());
        attempts = new JdbcNotifyAttemptStore(app, tables.attempt());
        events = new JdbcNotifyEventStore(app, tables.event());
        outbox = new JdbcNotifyOutboxStore(app, tables.outbox());
        queue = new JdbcNotifySendQueueStore(app, tables.sendQueue());

        long started = System.nanoTime();
        int inboxRows = loadInbox();
        int recordRows = loadRecords();
        int queueRows = loadQueues();
        report("造数据：站内信 %d 行，事件、发送记录、发送尝试各 %d 行，发件箱、发送队列各 %d 行，共 %d 毫秒", inboxRows,
                recordRows, queueRows, (System.nanoTime() - started) / 1_000_000);
        for (String table : List.of(tables.inbox(), tables.delivery(), tables.attempt(), tables.event(),
                tables.outbox(), tables.sendQueue())) {
            admin.execute("ANALYZE TABLE " + table);
        }
    }

    @AfterAll
    static void dropTablesAndWriteReport() {
        NotifyItDb.drop(tables);
        try {
            Path target = Path.of("target");
            Files.createDirectories(target);
            Files.write(target.resolve("notify-perf-report.txt"), REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------------------------------------------------------------- 造数据

    private static LocalDate dayOf(int i) {
        return today.minusDays(i % DAYS);
    }

    private static int loadInbox() {
        List<JdbcNotifyInboxStore.Row> rows = new ArrayList<>();
        for (int e = 0; e < ENTERPRISES; e++) {
            for (int u = 0; u < USERS_PER_ENTERPRISE; u++) {
                for (int m = 0; m < MESSAGES_PER_USER; m++) {
                    rows.add(message(FIRST_ENTERPRISE + e, 1000L * (e + 1) + u, PortalSide.DOWNSTREAM,
                            dayOf(e + m * 2), m));
                }
            }
        }
        for (int m = 0; m < HEAVY_MESSAGES; m++) {
            JdbcNotifyInboxStore.Row row = message(HEAVY_ENTERPRISE, HEAVY_USER, PortalSide.DOWNSTREAM, dayOf(m), m);
            rows.add(row);
            if (m == 1500) {
                sampleMessageId = row.messageId();
            }
        }
        for (int u = 0; u < BIG_USERS; u++) {
            for (int m = 0; m < BIG_MESSAGES_PER_USER; m++) {
                rows.add(message(BIG_ENTERPRISE, 8_000_000L + u, PortalSide.DOWNSTREAM, dayOf(u + m * 3), m));
            }
        }
        for (int u = 0; u < PLATFORM_USERS; u++) {
            for (int m = 0; m < MESSAGES_PER_PLATFORM_USER; m++) {
                rows.add(message(0, 500L + u, PortalSide.PLATFORM, dayOf(u + m), m));
            }
        }
        insertInBatches(rows, inbox::insertAll);
        // 每个人三条里读过一条；消息最多的那个人三千条里读过一千条
        admin.update("UPDATE " + tables.inbox() + " SET read_flag = 1, read_at = created_at "
                + "WHERE MOD(message_id, 3) = 0");
        return rows.size();
    }

    private static JdbcNotifyInboxStore.Row message(long enterpriseId, long userId, PortalSide side, LocalDate day,
            int n) {
        return new JdbcNotifyInboxStore.Row(enterpriseId, day, NotifyItDb.ids().nextId(), userId, side.name(),
                "DN_UPLOAD_ALERT", n, "WARN", "未上传或上传失败告警", "今天还没有收到贵司的数据，请到“数据接入”页面查看。",
                "PG-D03", false, null, day.atTime(9, 0).plusSeconds(n));
    }

    /** 事件、发送记录、发送尝试：每家企业每天若干个事件，一个事件 5 条发送记录，一条发送记录 1 行尝试。 */
    private static int loadRecords() {
        List<JdbcNotifyEventStore.Row> eventRows = new ArrayList<>();
        List<JdbcNotifyDeliveryStore.Row> deliveryRows = new ArrayList<>();
        List<JdbcNotifyAttemptStore.Row> attemptRows = new ArrayList<>();
        for (int e = 0; e < ENTERPRISES; e++) {
            long enterprise = FIRST_ENTERPRISE + e;
            for (int n = 0; n < 20; n++) {
                LocalDate day = dayOf(e + n * 3);
                LocalDateTime at = day.atTime(10, 0);
                long eventId = NotifyItDb.ids().nextId();
                eventRows.add(new JdbcNotifyEventStore.Row(enterprise, day, eventId, "DN_UPLOAD_ALERT",
                        "upload-" + n, "{\"kind\":\"未上传\"}", "DISPATCHED", 5, "it-notify", at, at));
                for (int u = 0; u < 5; u++) {
                    long deliveryId = NotifyItDb.ids().nextId();
                    deliveryRows.add(new JdbcNotifyDeliveryStore.Row(enterprise, day, deliveryId, eventId,
                            "DN_UPLOAD_ALERT", u == 0 ? "SMS" : "INBOX", "USER", 1000L * (e + 1) + u, "DOWNSTREAM",
                            "u" + (1000L * (e + 1) + u), "DELIVERED", 1, "", "", at, at, at));
                    if (u == 0) {
                        attemptRows.add(new JdbcNotifyAttemptStore.Row(enterprise, day, NotifyItDb.ids().nextId(),
                                deliveryId, "SEND", 1, "n" + deliveryId + "r1", "DELIVERED", "", false, at));
                    }
                    if (e == 0 && n == 0 && u == 0) {
                        sampleEventId = eventId;
                        sampleDeliveryId = deliveryId;
                        sampleDate = day;
                    }
                }
            }
        }
        // 一条重试了很多次的发送：尝试表里同一条发送记录有多行
        for (int a = 2; a <= 6; a++) {
            attemptRows.add(new JdbcNotifyAttemptStore.Row(HEAVY_ENTERPRISE, sampleDate, NotifyItDb.ids().nextId(),
                    sampleDeliveryId, "SEND", a, "n" + sampleDeliveryId + "r" + a, "FAILED", "CHANNEL_REJECTED",
                    a < 6, sampleDate.atTime(10, a)));
        }
        insertInBatches(eventRows, batch -> batch.forEach(events::insert));
        insertInBatches(deliveryRows, deliveries::insertAll);
        insertInBatches(attemptRows, batch -> batch.forEach(attempts::insert));
        return eventRows.size();
    }

    /** 发件箱和发送队列：平时几乎是空的；这里放两千行还没到期的、二十行到期的，看“取到期的行”是不是只扫到期的那一段。 */
    private static int loadQueues() {
        LocalDateTime now = LocalDateTime.now(ZONE).withNano(0);
        List<JdbcNotifyOutboxStore.Row> outboxRows = new ArrayList<>();
        List<JdbcNotifySendQueueStore.Row> queueRows = new ArrayList<>();
        for (int i = 0; i < 2020; i++) {
            LocalDateTime next = i < 20 ? now.minusSeconds(i) : now.plusHours(1).plusSeconds(i);
            outboxRows.add(new JdbcNotifyOutboxStore.Row(NotifyItDb.ids().nextId(), FIRST_ENTERPRISE + i % 200,
                    "DN_UPLOAD_ALERT", today, "queued-" + i, "{\"variables\":{\"kind\":\"未上传\"}}", "it-notify", 0,
                    next, now));
            queueRows.add(new JdbcNotifySendQueueStore.Row(NotifyItDb.ids().nextId(), FIRST_ENTERPRISE + i % 200,
                    today, "SMS", "SEND", 1, 0, "{\"templateCode\":\"SDP_X\",\"userId\":1}", "", null, next, now));
        }
        insertInBatches(outboxRows, outbox::insertAll);
        insertInBatches(queueRows, queue::insertAll);
        // 另有一些已经放弃的行，不该被“取到期的行”扫到
        admin.update("UPDATE " + tables.outbox() + " SET state = 'DEAD' WHERE MOD(outbox_id, 10) = 0 "
                + "AND next_attempt_at > ?", now.plusMinutes(30));
        return outboxRows.size();
    }

    private static <T> void insertInBatches(List<T> rows, java.util.function.Consumer<List<T>> insert) {
        for (int start = 0; start < rows.size(); start += 1000) {
            List<T> batch = rows.subList(start, Math.min(rows.size(), start + 1000));
            tx.executeWithoutResult(status -> insert.accept(batch));
        }
    }

    // ---------------------------------------------------------------- 检查计划

    private static void report(String format, Object... args) {
        String line = String.format(format, args);
        REPORT.add(line);
        System.out.println("[通知性能自检] " + line);
    }

    /** 一段日期落在哪些月分区里。第一个分区 p202611 装的是 2026-12-01 以前的全部。 */
    private static Set<String> partitionsOf(LocalDate first, LocalDate last) {
        Set<String> names = new LinkedHashSet<>();
        YearMonth month = YearMonth.from(first).isBefore(YearMonth.of(2026, 11)) ? YearMonth.of(2026, 11)
                : YearMonth.from(first);
        for (; !month.isAfter(YearMonth.from(last)); month = month.plusMonths(1)) {
            names.add(String.format("p%04d%02d", month.getYear(), month.getMonthValue()));
        }
        return names;
    }

    /**
     * 看一条查询的计划：没有全表扫描、只碰指定的分区（没分区的表给 null）、扫描行数在预算内。
     * 走主键还是走二级索引由优化器按数据分布挑（一家企业只有一个人时，按主键扫企业加日期的范围更省），
     * 这里不规定，只规定扫描的行数；index 不为 null 时才要求用到那个索引。
     */
    private static void check(String name, long budget, Set<String> partitions, String index, String sql,
            Object... args) {
        Plan plan = guard.analyze(sql, args);
        long[] nanos = new long[5];
        int returned = 0;
        for (int i = 0; i < nanos.length; i++) {
            long started = System.nanoTime();
            returned = app.queryForList(sql, args).size();
            nanos[i] = System.nanoTime() - started;
        }
        Arrays.sort(nanos);
        describe(name, plan, budget, "返回 " + returned + " 行；耗时中位数 "
                + String.format("%.1f", nanos[nanos.length / 2] / 1_000_000.0) + " 毫秒");
        verify(name, plan, budget, partitions, index);
    }

    /** 写入语句只看计划，不执行。 */
    private static void checkWrite(String name, long budget, Set<String> partitions, String index, String sql,
            Object... args) {
        Plan plan = guard.explain(sql, args);
        describe(name, plan, budget, "只看计划，行数是估计值");
        verify(name, plan, budget, partitions, index);
    }

    private static void describe(String name, Plan plan, long budget, String tail) {
        List<String> scans = plan.operators().stream().filter(Operator::isScan)
                .map(operator -> operator.name() + "(" + operator.accessObject() + ")").toList();
        report("%s：%s；分区 %s；扫描 %d 行（预算 %d）；%s", name, String.join(" + ", scans), plan.partitions(),
                plan.scannedRows(), budget, tail);
    }

    private static void verify(String name, Plan plan, long budget, Set<String> partitions, String index) {
        plan.assertOk(budget);
        assertThat(plan.hasFullScan()).as(name + "：不能有全表扫描").isFalse();
        if (partitions != null) {
            assertThat(partitions).as(name + "：只碰用得到的月分区").containsAll(plan.partitions());
            assertThat(plan.partitions()).as(name + "：做了分区裁剪").isNotEmpty();
        }
        if (index != null) {
            assertThat(plan.operators()).as(name + "：用索引 " + index)
                    .anySatisfy(operator -> assertThat(operator.accessObject()).contains("index:" + index));
        }
    }

    // ---------------------------------------------------------------- 站内信

    @Test
    void 站内信列表_第一页和翻页_只读一页左右的行() {
        Set<String> window = partitionsOf(from, to);
        check("站内信列表 第一页（消息最多的人，三千条）", 300, window, null, inbox.listSql(), HEAVY_ENTERPRISE,
                HEAVY_USER, "DOWNSTREAM", from, to, 21);
        check("站内信列表 翻到中间", 300, window, null, inbox.listAfterSql(), HEAVY_ENTERPRISE, HEAVY_USER,
                "DOWNSTREAM", from, to, today.minusDays(30), sampleMessageId, 21);
        check("站内信列表 只看未读 翻到中间", 300, window, null, inbox.listUnreadAfterSql(), HEAVY_ENTERPRISE,
                HEAVY_USER, "DOWNSTREAM", from, to, today.minusDays(30), sampleMessageId, 21);
        check("站内信列表 平台人员（企业 0，二十个人各四百条）", 300, window, null, inbox.listSql(), 0L, 500L, "PLATFORM",
                from, to, 21);
        check("站内信列表 四百人的企业里的一个人", 300, window, null, inbox.listSql(), BIG_ENTERPRISE, BIG_USER,
                "DOWNSTREAM", from, to, 21);
        check("站内信列表 四百人的企业里的一个人 只看未读", 300, window, null, inbox.listUnreadSql(), BIG_ENTERPRISE,
                BIG_USER, "DOWNSTREAM", from, to, 21);
    }

    @Test
    void 未读数_最多数到上限_不扫别人的消息() {
        Set<String> window = partitionsOf(from, to);
        // 预算比上限宽：LIMIT 下推到存储层以后是分批读的，实际处理的键会比返回的行多一些
        check("未读数（消息最多的人，两千条未读，数到 1000）", 2_500, window, null, inbox.unreadIdsSql(),
                HEAVY_ENTERPRISE, HEAVY_USER, "DOWNSTREAM", from, to, 1000);
        check("未读数（普通用户）", 100, window, null, inbox.unreadIdsSql(), FIRST_ENTERPRISE + 7,
                1000L * 8 + 2, "DOWNSTREAM", from, to, 1000);
        check("未读数（四百人的企业里的一个人）", 100, window, null, inbox.unreadIdsSql(), BIG_ENTERPRISE, BIG_USER,
                "DOWNSTREAM", from, to, 1000);
    }

    @Test
    void 标已读_按主键点到一行_全部标已读只扫自己的未读() {
        LocalDate day = today.minusDays(1500 % DAYS);
        checkWrite("标一条已读", 5, partitionsOf(day, day), null, inbox.markReadSql(),
                LocalDateTime.now(ZONE).withNano(0), HEAVY_ENTERPRISE, day, sampleMessageId, HEAVY_USER,
                "DOWNSTREAM");
        checkWrite("全部标已读（消息最多的人，一批 500）", 3_500, partitionsOf(from, to), null, inbox.markAllReadSql(),
                LocalDateTime.now(ZONE).withNano(0), HEAVY_ENTERPRISE, HEAVY_USER, "DOWNSTREAM", from, to, 500);
        checkWrite("全部标已读（四百人的企业里的一个人）", 100, partitionsOf(from, to), null, inbox.markAllReadSql(),
                LocalDateTime.now(ZONE).withNano(0), BIG_ENTERPRISE, BIG_USER, "DOWNSTREAM", from, to, 500);
    }

    // ---------------------------------------------------------------- 发送记录

    @Test
    void 发送记录_按事件查_按标识查_改状态_都只碰一个月分区() {
        Set<String> month = partitionsOf(sampleDate, sampleDate);
        check("一个事件的发送记录", 20, month, null, deliveries.byEventSql(), HEAVY_ENTERPRISE, sampleDate,
                sampleEventId, 200);
        check("一条发送记录", 5, month, null, deliveries.byIdSql(), HEAVY_ENTERPRISE, sampleDate, sampleDeliveryId);
        checkWrite("改一条发送记录的状态", 5, month, null, deliveries.updateSql(), "DELIVERED", 1, "", "",
                LocalDateTime.now(ZONE).withNano(0), null, HEAVY_ENTERPRISE, sampleDate, sampleDeliveryId);
        check("一条发送记录的全部尝试", 20, month, null, attempts.byDeliverySql(), HEAVY_ENTERPRISE,
                sampleDate, sampleDeliveryId, 100);
        check("按幂等键找事件", 5, month, null, events.byDedupSql(), HEAVY_ENTERPRISE, sampleDate,
                "DN_UPLOAD_ALERT", "upload-0");
    }

    // ---------------------------------------------------------------- 发件箱和发送队列

    @Test
    void 取到期的行_走到期索引_只扫到期的那一段() {
        LocalDateTime now = LocalDateTime.now(ZONE).withNano(0).plusSeconds(1);
        check("发件箱里到期的行（两千行里二十行到期）", 60, null, "idx_due", outbox.dueSql(), now, 50);
        check("发送队列里到期的行（两千行里二十行到期）", 60, null, "idx_due", queue.dueSql(), now, 50);
    }

    // ---------------------------------------------------------------- 耗时

    @Test
    void 发布和投递的耗时() {
        NotifyTables timing = NotifyItDb.create("ptim");
        try {
            Clock clock = Clock.system(ZONE);
            JdbcNotifyOutboxStore timingOutbox = new JdbcNotifyOutboxStore(app, timing.outbox());
            OutboxNotificationPublisher publisher = new OutboxNotificationPublisher(timingOutbox, NotifyItDb.ids(),
                    clock, "it-notify");
            FakeDirectory directory = new FakeDirectory();
            int eventCount = 300;
            long first = NotifyItDb.FIRST_ENTERPRISE + 9000;
            List<NotificationRequest> requests = new ArrayList<>();
            for (int i = 0; i < eventCount; i++) {
                long enterprise = first + i % 50;
                if (i < 50) {
                    for (int u = 0; u < 5; u++) {
                        directory.add(NotifyItDb.enterpriseAccount(enterprise * 10 + u, enterprise,
                                PortalSide.UPSTREAM, Role.UP_ADMIN.code()));
                    }
                }
                requests.add(NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)
                        .enterprise(enterprise).dedupKey("timing-" + i).variable("result", "通过").build());
            }

            long started = System.nanoTime();
            tx.executeWithoutResult(status -> publisher.publishAll(requests));
            long publishMillis = (System.nanoTime() - started) / 1_000_000;

            NotifyProperties properties = new NotifyProperties();
            NotifyDispatcher dispatcher = new NotifyDispatcher(timingOutbox,
                    new JdbcNotifyEventStore(app, timing.event()), new JdbcNotifyDeliveryStore(app, timing.delivery()),
                    new JdbcNotifyInboxStore(app, timing.inbox()),
                    new JdbcNotifySendQueueStore(app, timing.sendQueue()),
                    new JdbcNotifyTemplateStore(app, timing.template()),
                    new RecipientResolver(() -> Optional.of(directory)), NotifyItDb.ids(), tx, clock, properties);
            started = System.nanoTime();
            int handled = 0;
            int batch;
            do {
                batch = dispatcher.runOnce();
                handled += batch;
            } while (batch > 0);
            long dispatchMillis = (System.nanoTime() - started) / 1_000_000;

            assertThat(handled).isEqualTo(eventCount);
            assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + timing.inbox(), Integer.class))
                    .isEqualTo(eventCount * 5);
            report("发布 %d 个事件（一批，一个事务）：%d 毫秒", eventCount, publishMillis);
            report("投递 %d 个事件、每个 5 个接收人（共 %d 条站内信，一个事件一个事务）：%d 毫秒，每个事件 %.1f 毫秒", eventCount,
                    eventCount * 5, dispatchMillis, dispatchMillis / (double) eventCount);
            // 只设很宽的上限，防的是“慢了一个数量级”；实际数字看报告
            assertThat(publishMillis).as("发布 300 个事件").isLessThan(10_000);
            assertThat(dispatchMillis).as("投递 300 个事件").isLessThan(120_000);
        } finally {
            NotifyItDb.drop(timing);
        }
    }
}
