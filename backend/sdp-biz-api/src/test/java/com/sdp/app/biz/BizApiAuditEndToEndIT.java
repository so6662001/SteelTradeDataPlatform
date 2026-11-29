package com.sdp.app.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.audit.AuditDigest;
import com.sdp.audit.AuditRow;
import com.sdp.audit.ChainStamp;
import com.sdp.audit.QueryAuditRow;
import com.sdp.audit.Stamped;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditScope;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.audit.Audited;
import com.sdp.common.audit.QueryAuditEntry;
import com.sdp.common.audit.QueryAuditRecorder;
import com.sdp.common.audit.QueryChannel;
import com.sdp.common.audit.QueryConditions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 端到端：把业务后台服务真的起起来（真实的启动类、真实的配置、它自己的账号），
 * 通过一个只在这个测试里存在的接口调用带审计注解的方法，再到审计库的正式表里看留下了什么。
 *
 * <p>往正式表 audit_log、query_audit 里写数据的测试只有这一个和登录留痕的三个（SessionAuditEndToEndIT、
 * UpstreamApiLoginAuditIT、DownstreamApiLoginAuditIT，它们各写几行 audit_log）；审计表只能追加，写了就删不掉。
 * 每跑一次留下 6 行操作审计、1 行查询审计，都能认出来：enterprise_id 是 {@value #TEST_ENTERPRISE}（不是真的企业），
 * 对象类型或视图编码是 {@value #MARK}，操作内容以“集成测试”开头。
 *
 * <p>测试接口和被调用的服务写成这个类的内部类：别的测试扫描不到它们，不会混进别的测试起的应用里。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@Import({BizApiAuditEndToEndIT.ProbeController.class, BizApiAuditEndToEndIT.ProbeService.class})
@SdpIntegrationTest
class BizApiAuditEndToEndIT {

    static final long TEST_ENTERPRISE = 9_400_900L;
    static final String MARK = "IT_AUDIT_E2E";
    private static final long TEST_USER = 9_400_901L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    @Qualifier(SdpDataSources.AUDIT_JDBC)
    private JdbcTemplate auditJdbc;

    @Autowired
    private ProbeService service;

    // ---------------------------------------------------------------- 只在这个测试里存在的接口和服务

    @RestController
    @RequestMapping("/it-audit")
    static class ProbeController {

        private final ProbeService service;
        private final QueryAuditRecorder queries;

        ProbeController(ProbeService service, QueryAuditRecorder queries) {
            this.service = service;
            this.queries = queries;
        }

        /** 身份组件还没有做，这里替它把登录的人放进请求上下文。 */
        private static void login() {
            RequestContext.setCurrentUser(new CurrentUser(TEST_USER, TEST_ENTERPRISE, PortalSide.DOWNSTREAM,
                    Set.of("ENT_ADMIN", "ENT_OPERATOR")));
        }

        @PostMapping("/change")
        String change(@RequestParam String code, @RequestParam String reason, @RequestParam String ticket) {
            login();
            return service.change(code, reason, ticket);
        }

        @PostMapping("/refuse")
        String refuse(@RequestParam String code) {
            login();
            return service.refuse(code);
        }

        @PostMapping("/rollback")
        String rollback(@RequestParam String code) {
            login();
            return service.rollback(code);
        }

        @PostMapping("/anonymous")
        String anonymous(@RequestParam String code) {
            return service.refuse(code);
        }

        @PostMapping("/export")
        String export() {
            login();
            queries.record(QueryAuditEntry.builder(QueryChannel.EXPORT, QueryConditions.builder().view(MARK)
                    .metrics(List.of("SALES_VOLUME")).dimensions(List.of("REGION")).granularity("MONTH")
                    .dateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30)).build())
                    .includesPrice(true).cells(40, 6).export("IT-EXP-1", 34).build());
            return "ok";
        }
    }

    @Service
    static class ProbeService {

        private final AtomicInteger executed = new AtomicInteger();

        /** 注入进来的是代理对象，直接读字段读不到，所以走方法。 */
        public int executedCount() {
            return executed.get();
        }

        @Audited(action = AuditAction.PARAM_CHANGE, objectType = MARK, objectId = "#code", summary = "集成测试：改一个参数",
                reason = "#reason", refNo = "#ticket")
        public String change(String code, String reason, String ticket) {
            executed.incrementAndGet();
            AuditScope.require().before(AuditValues.builder().put("最少企业数", 5).put("挂牌价", "3521.50").build())
                    .after(AuditValues.builder().put("最少企业数", 6).put("挂牌价", "3600.00").build());
            return "changed";
        }

        @Audited(action = AuditAction.ROLE_CHANGE, objectType = MARK, objectId = "#code", summary = "集成测试：会被拒绝的操作")
        public String refuse(String code) {
            executed.incrementAndGet();
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }

        @Audited(action = AuditAction.POOL_CHANGE, objectType = MARK, objectId = "#code", summary = "集成测试：事务会回滚的操作")
        @Transactional(transactionManager = SdpDataSources.BIZ_TX)
        public String rollback(String code) {
            executed.incrementAndGet();
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return "rolled back";
        }
    }

    // ---------------------------------------------------------------- 到审计库里看

    private static final String LOG_COLUMNS = "enterprise_id, audit_date, audit_id, op_id, occurred_at, outcome, "
            + "category, action, actor_type, actor_side, actor_user_id, actor_name, actor_roles, "
            + "target_enterprise_id, object_type, object_id, summary, reason, ref_no, before_value, after_value, "
            + "error_code, failure_reason, request_id, client_ip, app_name, "
            + "chain_id, chain_seq, prev_digest, row_digest, digest_version";

    /** 这一次请求留下的操作审计，按写入的先后。用业务后台服务自己的账号读（它对审计库有读权限）。 */
    private List<Stamped<AuditRow>> auditRowsOf(String requestId) {
        LocalDate today = LocalDate.now(ZONE);
        return auditJdbc.query("SELECT " + LOG_COLUMNS + " FROM audit_log"
                + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? AND request_id = ?"
                + " ORDER BY audit_date, audit_id LIMIT 20",
                (rs, n) -> new Stamped<>(new AuditRow(rs.getLong("enterprise_id"),
                        rs.getObject("audit_date", LocalDate.class), rs.getLong("audit_id"), rs.getLong("op_id"),
                        rs.getObject("occurred_at", LocalDateTime.class), rs.getString("outcome"),
                        rs.getString("category"), rs.getString("action"), rs.getString("actor_type"),
                        rs.getString("actor_side"), rs.getLong("actor_user_id"), rs.getString("actor_name"),
                        rs.getString("actor_roles"), rs.getLong("target_enterprise_id"),
                        rs.getString("object_type"), rs.getString("object_id"), rs.getString("summary"),
                        rs.getString("reason"), rs.getString("ref_no"), rs.getString("before_value"),
                        rs.getString("after_value"), integer(rs, "error_code"), rs.getString("failure_reason"),
                        rs.getString("request_id"), rs.getString("client_ip"), rs.getString("app_name")),
                        stamp(rs)),
                TEST_ENTERPRISE, today.minusDays(1), today.plusDays(2), requestId);
    }

    private static ChainStamp stamp(ResultSet rs) throws SQLException {
        return new ChainStamp(rs.getLong("chain_id"), rs.getLong("chain_seq"), rs.getString("prev_digest"),
                rs.getString("row_digest"), rs.getInt("digest_version"));
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private ResponseEntity<JsonNode> post(String path) {
        return rest.postForEntity("/it-audit" + path, null, JsonNode.class);
    }

    private static void assertWho(AuditRow row) {
        assertThat(row.enterpriseId()).isEqualTo(TEST_ENTERPRISE);
        assertThat(row.actorType()).isEqualTo("USER");
        assertThat(row.actorSide()).isEqualTo("DOWNSTREAM");
        assertThat(row.actorUserId()).isEqualTo(TEST_USER);
        assertThat(row.actorRoles()).isEqualTo("ENT_ADMIN,ENT_OPERATOR");
        assertThat(row.targetEnterpriseId()).as("操作的是自己企业的数据").isEqualTo(TEST_ENTERPRISE);
        assertThat(row.clientIp()).isEqualTo("127.0.0.1");
        assertThat(row.appName()).isEqualTo("sdp-biz-api");
        assertThat(row.occurredAt()).isCloseTo(LocalDateTime.now(ZONE), within(1, ChronoUnit.MINUTES));
        assertThat(row.auditDate()).isEqualTo(row.occurredAt().toLocalDate());
    }

    @Test
    void 调用带审计注解的方法_审计库里有开始和成功两行_每一项都齐() {
        int before = service.executedCount();

        ResponseEntity<String> response = rest.postForEntity(
                "/it-audit/change?code=MIN_ENTERPRISES&reason=季度复核&ticket=T-2026-118", null, String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo("changed");
        assertThat(service.executedCount()).isEqualTo(before + 1);
        String requestId = response.getHeaders().getFirst(REQUEST_ID_HEADER);
        List<Stamped<AuditRow>> rows = auditRowsOf(requestId);
        assertThat(rows).extracting(s -> s.row().outcome()).containsExactly("STARTED", "SUCCESS");

        AuditRow started = rows.get(0).row();
        AuditRow success = rows.get(1).row();
        for (AuditRow row : List.of(started, success)) {
            assertWho(row);
            assertThat(row.category()).isEqualTo("PARAM_CHANGE");
            assertThat(row.action()).isEqualTo("PARAM_CHANGE");
            assertThat(row.objectType()).isEqualTo(MARK);
            assertThat(row.objectId()).isEqualTo("MIN_ENTERPRISES");
            assertThat(row.summary()).isEqualTo("集成测试：改一个参数");
            assertThat(row.reason()).isEqualTo("季度复核");
            assertThat(row.refNo()).isEqualTo("T-2026-118");
            assertThat(row.requestId()).as("和响应头里的追踪号一样").isEqualTo(requestId).matches("req-[0-9a-f]{16}");
            assertThat(row.errorCode()).isNull();
            assertThat(row.failureReason()).isNull();
        }
        assertThat(success.opId()).as("两行是同一次操作").isEqualTo(started.opId()).isEqualTo(started.auditId());
        assertThat(started.beforeValue()).as("开始的时候还不知道前后值").isNull();
        // 前后值是方法里补的；价格不落库
        assertThat(success.beforeValue()).isEqualTo("{\"最少企业数\":\"5\",\"挂牌价\":\"[已屏蔽]\"}");
        assertThat(success.afterValue()).isEqualTo("{\"最少企业数\":\"6\",\"挂牌价\":\"[已屏蔽]\"}");

        assertThat(rows).as("每一行的摘要都对得上").allMatch(AuditDigest::matchesLog);
        assertThat(rows.get(1).stamp().chainId()).isEqualTo(rows.get(0).stamp().chainId());
        assertThat(rows.get(1).stamp().chainSeq()).isGreaterThan(rows.get(0).stamp().chainSeq());
    }

    @Test
    void 操作被拒绝_审计库里有开始和失败两行_带错误码_响应照常是统一结构() {
        ResponseEntity<JsonNode> response = post("/refuse?code=ROLE-31");

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().get("code").asInt()).isEqualTo(3102);
        String requestId = response.getHeaders().getFirst(REQUEST_ID_HEADER);
        assertThat(response.getBody().get("requestId").asText()).isEqualTo(requestId);

        List<Stamped<AuditRow>> rows = auditRowsOf(requestId);
        assertThat(rows).extracting(s -> s.row().outcome()).containsExactly("STARTED", "FAILURE");
        AuditRow failure = rows.get(1).row();
        assertWho(failure);
        assertThat(failure.category()).isEqualTo("PERMISSION_CHANGE");
        assertThat(failure.action()).isEqualTo("ROLE_CHANGE");
        assertThat(failure.objectId()).isEqualTo("ROLE-31");
        assertThat(failure.errorCode()).isEqualTo(3102);
        assertThat(failure.failureReason()).isEqualTo("当前状态不允许这个操作");
        assertThat(failure.opId()).isEqualTo(rows.get(0).row().opId());
        assertThat(rows).allMatch(AuditDigest::matchesLog);
    }

    @Test
    void 方法正常返回但业务库的事务回滚了_审计记的是失败() {
        ResponseEntity<String> response = rest.postForEntity("/it-audit/rollback?code=POOL-7", null, String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        List<Stamped<AuditRow>> rows = auditRowsOf(response.getHeaders().getFirst(REQUEST_ID_HEADER));
        assertThat(rows).extracting(s -> s.row().outcome()).containsExactly("STARTED", "FAILURE");
        // 方法没有抛异常，调用方看到的是 200；但数据没有改成，审计不能说成功
        assertThat(rows.get(1).row().failureReason()).isEqualTo("所在的事务已回滚");
        assertThat(rows.get(1).row().errorCode()).isNull();
        assertThat(rows).allMatch(AuditDigest::matchesLog);
    }

    @Test
    void 没有登录_方法不执行_也不留痕() {
        int before = service.executedCount();

        ResponseEntity<JsonNode> response = post("/anonymous?code=ROLE-31");

        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getBody().get("code").asInt()).isEqualTo(1101);
        assertThat(service.executedCount()).isEqualTo(before);
        // 没有登录的人不属于这家测试企业，也不该记在 0 号企业下
        LocalDate today = LocalDate.now(ZONE);
        String requestId = response.getHeaders().getFirst(REQUEST_ID_HEADER);
        assertThat(auditRowsOf(requestId)).isEmpty();
        assertThat(auditJdbc.queryForObject("SELECT COUNT(*) FROM audit_log"
                + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? AND request_id = ?", Long.class,
                0L, today.minusDays(1), today.plusDays(2), requestId)).isZero();
    }

    @Test
    void 导出_查询审计表里当场有一行_只有条件和行数_没有结果() {
        ResponseEntity<String> response = rest.postForEntity("/it-audit/export", null, String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        String requestId = response.getHeaders().getFirst(REQUEST_ID_HEADER);
        LocalDate today = LocalDate.now(ZONE);
        List<Stamped<QueryAuditRow>> rows = auditJdbc.query("SELECT enterprise_id, audit_date, audit_id, "
                + "occurred_at, outcome, channel, includes_price, actor_type, actor_side, actor_user_id, actor_name, "
                + "actor_roles, buyer_id, member_version, param_version, view_code, conditions, hit_cells, "
                + "masked_cells, masked_breakdown, export_rows, export_no, error_code, request_id, client_ip, "
                + "app_name, chain_id, chain_seq, prev_digest, row_digest, digest_version FROM query_audit"
                + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? AND request_id = ? LIMIT 20",
                (rs, n) -> new Stamped<>(new QueryAuditRow(rs.getLong("enterprise_id"),
                        rs.getObject("audit_date", LocalDate.class), rs.getLong("audit_id"),
                        rs.getObject("occurred_at", LocalDateTime.class), rs.getString("outcome"),
                        rs.getString("channel"), rs.getInt("includes_price") == 1, rs.getString("actor_type"),
                        rs.getString("actor_side"), rs.getLong("actor_user_id"), rs.getString("actor_name"),
                        rs.getString("actor_roles"), rs.getLong("buyer_id"), rs.getString("member_version"),
                        integer(rs, "param_version"), rs.getString("view_code"), rs.getString("conditions"),
                        rs.getInt("hit_cells"), rs.getInt("masked_cells"), rs.getString("masked_breakdown"),
                        integer(rs, "export_rows"), rs.getString("export_no"), integer(rs, "error_code"),
                        rs.getString("request_id"), rs.getString("client_ip"), rs.getString("app_name")),
                        stamp(rs)),
                TEST_ENTERPRISE, today.minusDays(1), today.plusDays(2), requestId);

        assertThat(rows).as("导出的留痕当场写进去，不等攒批").hasSize(1);
        QueryAuditRow row = rows.get(0).row();
        assertThat(row.channel()).isEqualTo("EXPORT");
        assertThat(row.outcome()).isEqualTo("SUCCESS");
        assertThat(row.includesPrice()).isTrue();
        assertThat(row.actorUserId()).isEqualTo(TEST_USER);
        assertThat(row.actorSide()).isEqualTo("DOWNSTREAM");
        assertThat(row.viewCode()).isEqualTo(MARK);
        assertThat(row.conditions()).isEqualTo("{\"view\":\"IT_AUDIT_E2E\",\"metrics\":[\"SALES_VOLUME\"],"
                + "\"dimensions\":[\"REGION\"],\"granularity\":\"MONTH\",\"dateFrom\":\"2026-09-01\","
                + "\"dateTo\":\"2026-11-30\",\"filters\":{}}");
        assertThat(row.hitCells()).isEqualTo(40);
        assertThat(row.maskedCells()).isEqualTo(6);
        assertThat(row.exportRows()).isEqualTo(34);
        assertThat(row.exportNo()).isEqualTo("IT-EXP-1");
        assertThat(row.appName()).isEqualTo("sdp-biz-api");
        assertThat(AuditDigest.matchesQuery(rows.get(0))).isTrue();
    }
}
