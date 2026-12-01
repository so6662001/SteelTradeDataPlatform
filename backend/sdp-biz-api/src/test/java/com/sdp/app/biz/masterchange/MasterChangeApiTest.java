package com.sdp.app.biz.masterchange;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.masterchange.MasterChangeApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.change.DictVersion;
import com.sdp.masterdata.change.DictVersions;
import com.sdp.masterdata.change.InMemoryMasterChangeAudience;
import com.sdp.masterdata.change.MasterChangeActivator;
import com.sdp.masterdata.change.MasterChangeScheduler;
import com.sdp.masterdata.dimension.DimensionDirectory;
import com.sdp.masterdata.dimension.DimensionEvent;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 主数据变更流程的接口，在真的应用上走：真的启动类和 application.yml、替身登录、业务库里迁移建好的正式表、
 * 四个模块真的改动入口。审计和通知换成放在内存里的；受影响的厂家用放在内存里的名单（配置项 audience-source=memory）；
 * 到期生效的定时任务关掉，由测试把钟拨到生效日期以后自己触发，这样看得清每一步。
 *
 * <p>共用的测试环境里别的线也在读这些表，所以真的生效的只有一件事：方矩管“50*100”上登记一个只对 T 线的测试企业
 * 9605101 生效的别名（写法以“集成测试T线”开头，不影响别人的归一）。变更单的对象都以 IT_T_M1_05 开头；每个用例前后
 * 把自己的变更单、待回补项、空了的批次、别名、变更日志都删掉，字典版本号退回原来的。生效日期填的是明天：
 * 别处在跑的业务后台（它们的定时任务按真的时间走）不会来动这几张单。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"sdp.masterdata.change.audience-source=memory",
                "sdp.masterdata.change.activation.enabled=false"})
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class, MasterChangeApiTest.TestBeans.class})
class MasterChangeApiTest {

    private static final String TARGET = "IT_T_M1_05 方矩管 · 标准规格清单";
    private static final String ALIAS = "集成测试T线叫法";
    private static final long ENTERPRISE_ID = 9_605_101L;
    private static final long SQUARE_TUBE = 700504;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final String CHANGES = "/api/biz/admin/master-changes";
    private static final String BACKFILL = "/api/biz/admin/norm-backfill";

    /** 可以往后拨的钟。 */
    static final class ShiftedClock extends Clock {

        final AtomicReference<Duration> shift = new AtomicReference<>(Duration.ZERO);

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(shift.get());
        }
    }

    /** 记下应用里发出的统计维度事件。 */
    static final class EventSink {

        final List<DimensionEvent> events = new CopyOnWriteArrayList<>();

        @EventListener
        void on(DimensionEvent event) {
            events.add(event);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {

        @Bean
        ShiftedClock masterChangeTestClock() {
            return new ShiftedClock();
        }

        @Bean
        EventSink masterChangeEventSink() {
            return new EventSink();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate biz;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notifications;

    @Autowired
    private InMemoryMasterChangeAudience audience;

    @Autowired
    private MasterChangeActivator activator;

    @Autowired
    private DictVersions dictVersions;

    @Autowired
    private DimensionDirectory dimensions;

    @Autowired
    private CategoryDirectory categories;

    @Autowired
    private ShiftedClock clock;

    @Autowired
    private EventSink sink;

    private MasterChangeApiClient client;
    private String master;
    private String superAdmin;

    @BeforeEach
    void setUp() {
        client = new MasterChangeApiClient(port);
        clock.shift.set(Duration.ZERO);
        cleanUp();
        audit.clear();
        notifications.clear();
        audience.clear();
        sink.events.clear();
        master = client.login("op_master");
        superAdmin = client.login("op_super");
    }

    /** 删掉这个测试写进正式表的东西。表都小；按主键范围取出来（标识都是正数），在程序里挑自己的。 */
    @AfterEach
    void cleanUp() {
        clock.shift.set(Duration.ZERO);
        Set<String> changeNos = new LinkedHashSet<>();
        for (Map<String, Object> change : biz.queryForList(
                "SELECT change_id, change_no, target FROM master_change WHERE change_id > 0")) {
            if (!String.valueOf(change.get("target")).startsWith("IT_T_M1_05")) {
                continue;
            }
            Object changeId = change.get("change_id");
            changeNos.add(String.valueOf(change.get("change_no")));
            List<Long> batchIds = biz.queryForList("SELECT /*+ USE_INDEX(norm_backfill_item, uk_norm_backfill_item_op) */ "
                    + "batch_id FROM norm_backfill_item WHERE change_id = ?", Long.class, changeId);
            biz.update("DELETE FROM norm_backfill_item WHERE change_id = ?", changeId);
            for (Long batchId : new LinkedHashSet<>(batchIds)) {
                // 这个批次是这个测试的待回补项带出来的：没有别的待回补项了就一起删掉
                biz.update("DELETE FROM norm_backfill_batch WHERE batch_id = ? AND status = 'PENDING' AND NOT EXISTS "
                        + "(SELECT 1 FROM norm_backfill_item i WHERE i.batch_id = ?)", batchId, batchId);
            }
            biz.update("DELETE FROM master_change WHERE change_id = ?", changeId);
        }
        for (Map<String, Object> alias : biz.queryForList(
                "SELECT alias_id, alias_text FROM md_dim_std_alias WHERE product_id = ?", SQUARE_TUBE)) {
            if (String.valueOf(alias.get("alias_text")).startsWith("集成测试T线")) {
                biz.update("DELETE FROM md_dim_std_alias WHERE alias_id = ?", alias.get("alias_id"));
            }
        }
        if (changeNos.isEmpty()) {
            return;
        }
        for (Map<String, Object> log : biz.queryForList(
                "SELECT log_id, change_ref FROM md_dim_change_log WHERE log_id > 0")) {
            if (changeNos.contains(String.valueOf(log.get("change_ref")))) {
                biz.update("DELETE FROM md_dim_change_log WHERE log_id = ?", log.get("log_id"));
            }
        }
        // 字典版本号：这个测试加上去的版本记录删掉，现行的退回剩下的最新一条
        for (DictType type : DictType.values()) {
            List<Map<String, Object>> versions = biz.queryForList("SELECT version_seq, version_label, change_ref, "
                    + "changed_at FROM md_dict_version_log WHERE dict_type = ? AND version_seq > 0 "
                    + "ORDER BY dict_type DESC, version_seq DESC LIMIT 50", type.code());
            boolean removed = false;
            Map<String, Object> latest = null;
            for (Map<String, Object> version : versions) {
                if (changeNos.contains(String.valueOf(version.get("change_ref")))) {
                    biz.update("DELETE FROM md_dict_version_log WHERE dict_type = ? AND version_seq = ?", type.code(),
                            version.get("version_seq"));
                    removed = true;
                } else if (latest == null) {
                    latest = version;
                }
            }
            if (removed && latest != null) {
                biz.update("UPDATE md_dict_version SET version_seq = ?, version_label = ?, change_ref = ?, "
                        + "changed_at = ? WHERE dict_type = ?", latest.get("version_seq"), latest.get("version_label"),
                        latest.get("change_ref"), latest.get("changed_at"), type.code());
            }
        }
    }

    // ---------------------------------------------------------------- 小工具

    private static void assertRejected(Reply reply, int httpStatus, int code) {
        assertThat(reply.code()).as(reply.body().toString()).isEqualTo(code);
        assertThat(reply.status()).isEqualTo(httpStatus);
        assertThat(reply.data().isNull()).isTrue();
    }

    private static JsonNode ok(Reply reply) {
        assertThat(reply.code()).as(reply.body().toString()).isZero();
        assertThat(reply.status()).isEqualTo(200);
        return reply.data();
    }

    private String valueId() {
        JsonNode dims = ok(client.get("/api/biz/admin/dimension-products/" + SQUARE_TUBE, master)).get("dims");
        for (JsonNode value : dims.get(0).get("values")) {
            if ("50*100".equals(value.get("code").asText())) {
                return value.get("valueId").asText();
            }
        }
        throw new AssertionError("方矩管没有 50*100 这个标准规格");
    }

    private String aliasDraft(String suffix) {
        return "{\"categoryCode\":\"PIPE\",\"target\":\"" + TARGET + suffix + "\",\"ops\":[{\"kind\":\"alias_add\","
                + "\"body\":{\"valueId\":\"" + valueId() + "\",\"aliasText\":\"" + ALIAS + suffix + "\","
                + "\"enterpriseId\":\"" + ENTERPRISE_ID + "\",\"fromPending\":true}}]}";
    }

    private static String submitBody(LocalDate effectiveDate) {
        return "{\"reason\":\"IT_T_M1_05 集成测试，跑完就删\",\"effectiveDate\":\"" + effectiveDate + "\"}";
    }

    private static LocalDate tomorrow() {
        return LocalDate.now(ZONE).plusDays(1);
    }

    private String path(String changeId, String action) {
        return CHANGES + "/" + changeId + (action.isEmpty() ? "" : "/" + action);
    }

    private long aliasRows() {
        return biz.queryForObject("SELECT COUNT(*) FROM md_dim_std_alias WHERE alias_id > 0", Long.class);
    }

    private long dimLogRows() {
        return biz.queryForObject("SELECT COUNT(*) FROM md_dim_change_log WHERE log_id > 0", Long.class);
    }

    private static List<String> texts(JsonNode array, String field) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.get(field).asText()));
        return values;
    }

    // ---------------------------------------------------------------- 权限

    @Test
    void 没登录的_矩阵里没有这一行权限的调不了_只读的运营专员能看不能改() {
        String changeId = ok(client.post(CHANGES, master, aliasDraft(""))).get("changeId").asText();
        List<String> reads = List.of(CHANGES, path(changeId, ""), BACKFILL, BACKFILL + "/batches");
        List<String> writes = List.of("discard", "assess", "revise", "withdraw", "reopen");

        for (String read : reads) {
            assertRejected(client.get(read, null), 401, 1101);
        }
        assertRejected(client.post(CHANGES, null, aliasDraft("")), 401, 1101);
        for (String account : List.of("op_quality", "op_finance", "op_auditor", "dn_admin")) {
            String cookie = client.login(account);
            for (String read : reads) {
                assertRejected(client.get(read, cookie), 403, 1102);
            }
            assertRejected(client.post(CHANGES, cookie, aliasDraft("")), 403, 1102);
            assertRejected(client.post(path(changeId, "assess"), cookie, "{}"), 403, 1102);
        }

        String operator = client.login("op_operator");
        for (String read : reads) {
            ok(client.get(read, operator));
        }
        assertThat(ok(client.get(path(changeId, ""), operator)).get("mine").asBoolean()).isFalse();
        assertRejected(client.post(CHANGES, operator, aliasDraft("")), 403, 1102);
        assertRejected(client.post(path(changeId, ""), operator, aliasDraft("").replace("{\"categoryCode\"",
                "{\"revision\":1,\"categoryCode\"")), 403, 1102);
        for (String write : writes) {
            assertRejected(client.post(path(changeId, write), operator, "{}"), 403, 1102);
        }
        assertRejected(client.post(path(changeId, "submit"), operator, submitBody(tomorrow())), 403, 1102);
        assertRejected(client.post(path(changeId, "approve"), operator, "{}"), 403, 1102);
        assertRejected(client.post(path(changeId, "reject"), operator, "{\"comment\":\"不行\"}"), 403, 1102);

        assertThat(ok(client.get(path(changeId, ""), master)).get("status").asText()).isEqualTo("draft");
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).as("被拒绝的请求和草稿都不留“做过”的痕迹").isEmpty();
    }

    @Test
    void 归一回补只有查询_没有提前回补和强制回补的入口() {
        String cookie = master;
        JsonNode overview = ok(client.get(BACKFILL, cookie));
        // 周期的默认值是每旬（需求文档 V0.14）；这张表别的用例可能改过参数，所以三个值都认，生效日按读到的周期核对
        String frequency = overview.get("frequency").asText();
        assertThat(frequency).isIn("ten_day", "monthly", "quarterly");
        assertThat(overview.get("minBackfillBatch").asInt()).isGreaterThanOrEqualTo(overview.get("k").asInt());
        assertThat(LocalDate.parse(overview.get("nextEffectiveDate").asText())).isAfter(LocalDate.now(ZONE))
                .satisfies(day -> {
                    if ("ten_day".equals(frequency)) {
                        assertThat(day.getDayOfMonth()).isIn(1, 11, 21);
                    } else {
                        assertThat(day.getDayOfMonth()).isEqualTo(1);
                    }
                });
        ok(client.get(BACKFILL + "/batches", cookie));
        assertRejected(client.get(BACKFILL + "/batches/404/items", cookie), 404, 3810);
        assertRejected(client.get(BACKFILL + "/batches/abc/items", cookie), 404, 3810);

        // 对这几个地址发写请求不会成功；也没有“执行”“提前”“强制”这样的地址
        for (String path : List.of(BACKFILL, BACKFILL + "/batches", BACKFILL + "/batches/1/items")) {
            Reply reply = client.post(path, cookie, "{}");
            assertThat(reply.status()).as(path).isEqualTo(405);
            assertThat(reply.code()).isEqualTo(2102);
        }
        for (String path : List.of(BACKFILL + "/batches/1/run", BACKFILL + "/batches/1/execute",
                BACKFILL + "/items/1/force", BACKFILL + "/run", BACKFILL + "/batches/1/items/1/backfill")) {
            assertThat(client.post(path, cookie, "{}").status()).as(path).isEqualTo(404);
        }
    }

    // ---------------------------------------------------------------- 整条路

    @Test
    void 建草稿_评估_提交_另一个人复核_到期生效_四个模块真的改动入口_留痕_事件_待回补项_字典版本号() {
        long aliasesBefore = aliasRows();
        long logsBefore = dimLogRows();
        DictVersion versionBefore = dictVersions.current(DictType.DIMENSION_VALUES);

        // 建草稿、改草稿
        JsonNode draft = ok(client.post(CHANGES, master, aliasDraft("")));
        String changeId = draft.get("changeId").asText();
        String changeNo = draft.get("changeNo").asText();
        assertThat(changeNo).matches("MDC-\\d{8}-\\d{3}");
        assertThat(draft.get("status").asText()).isEqualTo("draft");
        assertThat(draft.get("objectType").asText()).isEqualTo("spec_value");
        assertThat(draft.get("categoryName").asText()).isNotEqualTo("PIPE").isNotBlank();
        assertThat(draft.get("mine").asBoolean()).isTrue();
        assertThat(draft.has("impact")).as("还没做影响评估，不带这个字段").isFalse();
        JsonNode op = draft.get("ops").get(0);
        assertThat(op.get("kind").asText()).isEqualTo("alias_add");
        assertThat(op.get("body").get("enterpriseId").asText()).isEqualTo(Long.toString(ENTERPRISE_ID));
        assertThat(op.get("body").has("productId")).as("没有用到的字段不带").isFalse();

        assertRejected(client.post(path(changeId, ""), master, aliasDraft("").replace("{\"categoryCode\"",
                "{\"revision\":7,\"categoryCode\"")), 409, 3803);
        JsonNode edited = ok(client.post(path(changeId, ""), master, aliasDraft("").replace("{\"categoryCode\"",
                "{\"revision\":1,\"content\":\"给 50*100 登记一个别名\",\"categoryCode\"")));
        assertThat(edited.get("revision").asInt()).isEqualTo(2);
        assertThat(edited.get("content").asText()).isEqualTo("给 50*100 登记一个别名");
        assertRejected(client.post(path(changeId, ""), superAdmin, aliasDraft("").replace("{\"categoryCode\"",
                "{\"revision\":2,\"categoryCode\"")), 409, 3804);

        // 影响评估：真的改动入口试做一遍，做完回滚
        assertRejected(client.post(path(changeId, "assess"), superAdmin, "{}"), 409, 3804);
        JsonNode assessed = ok(client.post(path(changeId, "assess"), master, "{}"));
        assertThat(assessed.get("status").asText()).isEqualTo("assessing");
        JsonNode impact = assessed.get("impact");
        assertThat(impact.get("rows").size()).isPositive();
        assertThat(impact.get("history").get("treatment").asText()).isEqualTo("backfill_batch");
        assertThat(impact.has("permission")).as("不是大类变更，不带这个字段").isFalse();
        assertThat(impact.get("backfill").size()).isEqualTo(1);
        assertThat(impact.get("backfill").get(0).get("changeType").asText()).isEqualTo("alias_add");
        assertThat(impact.get("backfill").get(0).get("targetSpec").asText()).isEqualTo("50*100");
        assertThat(aliasRows()).as("试做回滚了，主数据没变").isEqualTo(aliasesBefore);
        assertThat(dimLogRows()).isEqualTo(logsBefore);
        assertThat(sink.events).as("试做不发事件").isEmpty();
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).as("试做不留痕").isEmpty();

        // 提交
        assertRejected(client.post(path(changeId, "submit"), master, "{\"reason\":\"原因\"}"), 400, 2002);
        assertRejected(client.post(path(changeId, "submit"), master, submitBody(LocalDate.now(ZONE).minusDays(1))),
                400, 2802);
        assertRejected(client.post(path(changeId, "submit"), master, submitBody(tomorrow()).replace("\"}",
                "\",\"recalcRequested\":true}")), 409, 3809);
        JsonNode submitted = ok(client.post(path(changeId, "submit"), master, submitBody(tomorrow())));
        assertThat(submitted.get("status").asText()).isEqualTo("in_review");
        assertThat(submitted.get("effectiveDate").asText()).isEqualTo(tomorrow().toString());
        assertThat(notifications.of(NotifyEvent.OP_MASTER_DATA_TASK_PENDING)).hasSize(1);
        assertThat(notifications.of(NotifyEvent.OP_MASTER_DATA_TASK_PENDING).get(0).variables())
                .containsEntry("item", "主数据变更待复核");

        // 复核：提交人自己不行，另一个人可以
        assertRejected(client.post(path(changeId, "approve"), master, "{}"), 409, 3805);
        assertRejected(client.post(path(changeId, "reject"), superAdmin, "{\"comment\":\" \"}"), 400, 2002);
        JsonNode approved = ok(client.post(path(changeId, "approve"), superAdmin, "{\"comment\":\"同意\"}"));
        assertThat(approved.get("status").asText()).isEqualTo("pending_effective");
        assertThat(approved.get("reviewerName").asText()).isNotBlank().isNotEqualTo(approved.get("submitterName").asText());
        assertThat(approved.get("mine").asBoolean()).isFalse();
        assertThat(aliasRows()).as("复核通过不让主数据生效").isEqualTo(aliasesBefore);
        assertRejected(client.post(path(changeId, "withdraw"), master, "{}"), 409, 3802);

        // 待回补项挂在下一个回补生效日的批次上，查得到
        JsonNode overview = ok(client.get(BACKFILL, master));
        assertThat(overview.get("itemCount").asInt()).isPositive();
        String batchId = overview.get("batch").get("batchId").asText();
        assertThat(overview.get("batch").get("status").asText()).isEqualTo("pending");
        assertThat(overview.get("batch").get("effectiveDate").asText())
                .isEqualTo(overview.get("nextEffectiveDate").asText());
        assertThat(texts(ok(client.get(BACKFILL + "/batches", master)).get("items"), "batchId")).contains(batchId);
        JsonNode item = mine(ok(client.get(BACKFILL + "/batches/" + batchId + "/items?pageSize=100", master)), changeId);
        assertThat(item.get("changeNo").asText()).isEqualTo(changeNo);
        assertThat(item.get("productId").asText()).isEqualTo(Long.toString(SQUARE_TUBE));
        assertThat(item.get("targetSpec").asText()).isEqualTo("50*100");
        assertThat(item.get("changeActivated").asBoolean()).isFalse();
        assertThat(item.get("enterpriseCount").isNull()).isTrue();
        assertThat(item.get("doneNote").isNull()).isTrue();

        // 没到生效日期：不动
        assertThat(activator.activateDue()).isZero();
        assertThat(activator.activate(Long.parseLong(changeId))).isFalse();
        assertThat(aliasRows()).isEqualTo(aliasesBefore);
        audit.clear();

        // 到了生效日期
        clock.shift.set(Duration.ofDays(1));
        assertThat(activator.activate(Long.parseLong(changeId))).isTrue();
        clock.shift.set(Duration.ZERO);

        JsonNode effective = ok(client.get(path(changeId, ""), master));
        assertThat(effective.get("status").asText()).isEqualTo("effective");
        assertThat(effective.get("activatedAt").isNull()).isFalse();
        assertThat(effective.get("applyError").isNull()).isTrue();
        assertThat(aliasRows()).isEqualTo(aliasesBefore + 1);
        assertThat(dimensions.normalize(SQUARE_TUBE, ALIAS, ENTERPRISE_ID).orElseThrow().specCode())
                .as("查询入口马上用上").isEqualTo("50*100");
        assertThat(dimensions.normalize(SQUARE_TUBE, ALIAS, 0).orElseThrow().pending()).isTrue();

        // 模块自己的变更日志和事件：带着变更单号，事件在事务提交以后才发
        List<Map<String, Object>> logs = biz.queryForList(
                "SELECT log_id, change_ref, history_handling, reviewed_at FROM md_dim_change_log WHERE log_id > 0")
                .stream().filter(log -> changeNo.equals(log.get("change_ref"))).toList();
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).get("history_handling")).isEqualTo("BACKFILL");
        assertThat(logs.get(0).get("reviewed_at")).isNotNull();
        assertThat(sink.events).hasSize(1);
        assertThat(sink.events.get(0).logId()).isEqualTo(((Number) logs.get(0).get("log_id")).longValue());

        // 留痕：生效一条（系统做的），模块的登记别名一条，都成功，都带变更单号
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.MASTER_DATA_CHANGE).stream()
                .filter(row -> row.outcome() != AuditOutcome.STARTED).toList();
        assertThat(rows).hasSize(2).allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
            assertThat(row.event().refNo()).isEqualTo(changeNo);
        });
        assertThat(rows).extracting(row -> row.event().objectType()).contains("MASTER_CHANGE");

        // 待回补项补上了变更日志的标识；字典版本号加一
        JsonNode bound = mine(ok(client.get(BACKFILL + "/batches/" + batchId + "/items?pageSize=100", master)), changeId);
        assertThat(bound.get("changeActivated").asBoolean()).isTrue();
        DictVersion versionAfter = dictVersions.current(DictType.DIMENSION_VALUES);
        assertThat(versionAfter.seq()).isEqualTo(versionBefore.seq() + 1);
        assertThat(versionAfter.changeRef()).isEqualTo(changeNo);
        assertThat(dictVersions.changedSince(DictType.DIMENSION_VALUES, versionBefore.label())).isTrue();
        assertThat(dictVersions.current(DictType.CATEGORY).seq()).isEqualTo(
                dictVersions.history(DictType.CATEGORY, 1).get(0).seq());

        // 已生效是终态
        for (String action : List.of("assess", "revise", "withdraw", "reopen", "discard")) {
            assertRejected(client.post(path(changeId, action), master, "{}"), 409, 3802);
        }
        assertThat(activator.activate(Long.parseLong(changeId))).isFalse();
        assertThat(aliasRows()).isEqualTo(aliasesBefore + 1);

        // 列表里看得到，可以按状态筛
        JsonNode listed = ok(client.get(CHANGES + "?status=effective&pageSize=100", master));
        assertThat(texts(listed.get("items"), "changeId")).contains(changeId);
        assertThat(texts(ok(client.get(CHANGES + "?status=draft&pageSize=100", master)).get("items"), "changeId"))
                .doesNotContain(changeId);
        assertRejected(client.get(CHANGES + "?status=gone", master), 400, 2003);

        // 清掉以后字典版本号退回原来的（别的线读到的不变）
        cleanUp();
        assertThat(dictVersions.current(DictType.DIMENSION_VALUES)).isEqualTo(versionBefore);
        assertThat(aliasRows()).isEqualTo(aliasesBefore);
        assertThat(dimLogRows()).isEqualTo(logsBefore);
    }

    private static JsonNode mine(JsonNode page, String changeId) {
        for (JsonNode item : page.get("items")) {
            if (changeId.equals(item.get("changeId").asText())) {
                return item;
            }
        }
        throw new AssertionError("批次里没有这张变更单的待回补项：" + page);
    }

    @Test
    void 返回修改_撤回_驳回_退回草稿_放弃_每一步的状态和不允许的操作() {
        String changeId = ok(client.post(CHANGES, master, aliasDraft("二"))).get("changeId").asText();
        assertRejected(client.post(path(changeId, "submit"), master, submitBody(tomorrow())), 409, 3802);
        assertRejected(client.post(path(changeId, "approve"), superAdmin, "{}"), 409, 3802);
        assertRejected(client.post(path(changeId, "revise"), master, "{}"), 409, 3802);

        ok(client.post(path(changeId, "assess"), master, "{}"));
        assertRejected(client.post(path(changeId, "discard"), master, "{}"), 409, 3802);
        JsonNode revised = ok(client.post(path(changeId, "revise"), master, "{}"));
        assertThat(revised.get("status").asText()).isEqualTo("draft");
        assertThat(revised.get("revision").asInt()).isEqualTo(2);

        ok(client.post(path(changeId, "assess"), master, "{}"));
        ok(client.post(path(changeId, "submit"), master, submitBody(tomorrow())));
        assertRejected(client.post(path(changeId, "withdraw"), superAdmin, "{}"), 409, 3804);
        assertThat(ok(client.post(path(changeId, "withdraw"), master, "{}")).get("status").asText())
                .isEqualTo("withdrawn");
        assertRejected(client.post(path(changeId, "approve"), superAdmin, "{}"), 409, 3802);
        assertThat(ok(client.post(path(changeId, "reopen"), master, "{}")).get("status").asText()).isEqualTo("draft");

        ok(client.post(path(changeId, "assess"), master, "{}"));
        ok(client.post(path(changeId, "submit"), master, submitBody(tomorrow())));
        JsonNode rejected = ok(client.post(path(changeId, "reject"), superAdmin, "{\"comment\":\"别名不规范\"}"));
        assertThat(rejected.get("status").asText()).isEqualTo("rejected");
        assertThat(rejected.get("reviewComment").asText()).isEqualTo("别名不规范");
        assertRejected(client.post(path(changeId, "reopen"), superAdmin, "{}"), 409, 3804);
        ok(client.post(path(changeId, "reopen"), master, "{}"));

        assertRejected(client.post(path(changeId, "discard"), superAdmin, "{}"), 409, 3804);
        assertThat(ok(client.post(path(changeId, "discard"), master, "{}")).get("changeId").asText())
                .isEqualTo(changeId);
        assertRejected(client.get(path(changeId, ""), master), 404, 3801);
        assertRejected(client.get(path("abc", ""), master), 404, 3801);

        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS).map(row -> row.event().summary().substring(0, 2)))
                .containsExactly("提交", "撤回", "提交", "驳回");
        assertThat(biz.queryForObject("SELECT COUNT(*) FROM md_dim_std_alias WHERE product_id = ? AND enterprise_id = ?",
                Long.class, SQUARE_TUBE, ENTERPRISE_ID)).as("没有生效过，主数据没变").isZero();
    }

    @Test
    void 内容不对的草稿和不合主数据规则的操作() {
        // 字段不齐、给了这种操作不认的字段、枚举不认识
        assertRejected(client.post(CHANGES, master, "{\"target\":\"" + TARGET + "\",\"ops\":[]}"), 400, 2002);
        assertRejected(client.post(CHANGES, master, "{\"target\":\"" + TARGET + "\",\"ops\":[{\"kind\":\"alias_add\","
                + "\"body\":{\"aliasText\":\"" + ALIAS + "\"}}]}"), 400, 2801);
        assertRejected(client.post(CHANGES, master, "{\"target\":\"" + TARGET + "\",\"ops\":[{\"kind\":\"alias_add\","
                + "\"body\":{\"valueId\":\"1\",\"aliasText\":\"" + ALIAS + "\",\"millId\":\"1\"}}]}"), 400, 2801);
        assertRejected(client.post(CHANGES, master, "{\"target\":\"" + TARGET + "\",\"ops\":[{\"kind\":\"ALIAS_ADD\","
                + "\"body\":{}}]}"), 400, 2003);
        assertRejected(client.post(CHANGES, master, "{\"target\":\"" + TARGET + "\",\"ops\":[{\"kind\":\"alias_add\","
                + "\"body\":{\"valueId\":\"12abc\",\"aliasText\":\"x\"}}]}"), 400, 2003);

        // 内容本身没毛病、但主数据里没有这个标准取值：影响评估时报统计维度自己的错误码，说明是第几个操作
        String changeId = ok(client.post(CHANGES, master, "{\"target\":\"" + TARGET + "\",\"ops\":[{\"kind\":"
                + "\"alias_add\",\"body\":{\"valueId\":\"9605999\",\"aliasText\":\"" + ALIAS + "\"}}]}"))
                .get("changeId").asText();
        Reply reply = client.post(path(changeId, "assess"), master, "{}");
        assertThat(reply.status()).as(reply.body().toString()).isIn(404, 409);
        assertThat(reply.code() % 1000).as("统计维度自己的错误码（x7xx 的 01 至 29）").isBetween(701, 729);
        assertThat(reply.message()).contains("第 1 个操作");
        assertThat(ok(client.get(path(changeId, ""), master)).get("status").asText()).isEqualTo("draft");
    }

    @Test
    void 大类变更_列出受影响的厂家_有厂家会失去范围时拦住_试做不改品类树() {
        CategoryFacts category = categories.categories().stream().filter(CategoryFacts::enabled).findFirst()
                .orElseThrow();
        audience.mill(9_605_111L, "IT_T_M1_05 集成测试厂", Map.of(category.code(), Set.of()));
        String body = "{\"categoryCode\":\"" + category.code() + "\",\"target\":\"" + TARGET + " 停用大类\",\"ops\":["
                + "{\"kind\":\"category_update\",\"body\":{\"categoryId\":\"" + category.categoryId()
                + "\",\"status\":\"disabled\"}}]}";

        JsonNode draft = ok(client.post(CHANGES, master, body));
        String changeId = draft.get("changeId").asText();
        assertThat(draft.get("permissionChange").asBoolean()).isTrue();
        assertThat(draft.get("objectType").asText()).isEqualTo("category");
        assertThat(draft.get("categoryName").asText()).isEqualTo(category.name());

        JsonNode impact = ok(client.post(path(changeId, "assess"), master, "{}")).get("impact");
        JsonNode permission = impact.get("permission");
        assertThat(permission.get("mills").size()).isEqualTo(1);
        assertThat(permission.get("mills").get(0).get("name").asText()).isEqualTo("IT_T_M1_05 集成测试厂");
        assertThat(permission.get("mills").get(0).get("loss").asBoolean()).isTrue();
        assertThat(permission.get("losses").size()).isEqualTo(1);
        assertThat(permission.get("noticeDays").asInt()).isPositive();
        assertThat(permission.get("earliestEffectiveDate").asText())
                .isEqualTo(LocalDate.now(ZONE).plusDays(permission.get("noticeDays").asInt()).toString());
        assertThat(impact.get("history").get("treatment").asText()).isEqualTo("no_recalc");

        LocalDate far = LocalDate.now(ZONE).plusDays(permission.get("noticeDays").asInt() + 1L);
        Reply blocked = client.post(path(changeId, "submit"), master, submitBody(far).replace("\"}",
                "\",\"impactAcked\":true}"));
        assertRejected(blocked, 409, 3806);
        assertThat(blocked.message()).contains("IT_T_M1_05 集成测试厂");

        // 没有厂家受影响了：还要确认、要留出公示期
        audience.clear();
        assertRejected(client.post(path(changeId, "submit"), master, submitBody(far)), 409, 3808);
        assertRejected(client.post(path(changeId, "submit"), master, submitBody(tomorrow()).replace("\"}",
                "\",\"impactAcked\":true}")), 409, 3807);
        JsonNode submitted = ok(client.post(path(changeId, "submit"), master, submitBody(far).replace("\"}",
                "\",\"impactAcked\":true}")));
        assertThat(submitted.get("noticeDays").asInt()).isEqualTo(permission.get("noticeDays").asInt());
        ok(client.post(path(changeId, "withdraw"), master, "{}"));

        assertThat(categories.lookup(List.of(category.code())).get(category.code()).enabled())
                .as("评估和提交都只是试做，大类还是启用的").isTrue();
        assertThat(biz.queryForList("SELECT log_id, change_ref FROM md_category_change_log WHERE log_id > 0").stream()
                .filter(log -> String.valueOf(log.get("change_ref")).equals(draft.get("changeNo").asText())))
                .isEmpty();
    }

    @Test
    void 这个测试里定时任务是关着的() {
        assertThat(context.getBeansOfType(MasterChangeScheduler.class)).isEmpty();
    }
}
