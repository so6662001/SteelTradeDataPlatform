package com.sdp.app.downstream.uploadsetting;

import static com.sdp.app.downstream.uploadsetting.UploadSettingApiClient.fieldNames;
import static com.sdp.app.downstream.uploadsetting.UploadSettingApiClient.texts;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.setting.SpecWritingReader;
import com.sdp.access.setting.SpecWritingService;
import com.sdp.app.downstream.DownstreamApiApplication;
import com.sdp.app.downstream.uploadsetting.UploadSettingApiClient.Reply;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.sdp.testsupport.notify.InMemoryNotifyConfig;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;

/**
 * 下游经销端“上传设置”页的三个规格写法声明接口（看现在的声明、改声明、变更记录），在真的应用上走真的 HTTP：
 * 真的启动类和 application.yml、替身登录、业务库里正式的表（迁移 V231 建的规格写法声明表）、这个应用自己的数据库账号
 * （用的就是 T-M2-03 第二步加的那一条表级授权：只有查询和插入）。审计和通知是放在内存里的替身。
 *
 * <p>企业只能从登录态来，替身登录的账号又固定在两家种子企业上（dn_ 开头的在 9200011，dual_ 开头的在 9200021），
 * 所以这个测试写的声明是这两家企业的。每个测试开头和全部结束时把这两家在声明表里的行删干净，跑完不留数据，
 * 种子数据（企业、成员、品名）不动。应用的账号对这张表没有删除的权限，删除用测试环境的管理员账号。
 *
 * <p>应用里的时钟是真的，所以时间只核对“是今天、带东八区的偏移”；按收到数据的时间取声明的边界在 sdp-access 的
 * SpecWritingServiceIT 里用可以拨的时钟测。
 */
@SpringBootTest(classes = DownstreamApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, InMemoryNotifyConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DownstreamSpecWritingApiTest {

    private static final String SPEC = "/api/downstream/upload-settings/spec-writing";
    private static final String CHANGES = SPEC + "/changes";

    /** dn_ 开头的四个账号所在的企业。 */
    private static final long GENG = 9_200_011L;
    /** dual_ 开头的账号所在的企业。 */
    private static final long XIN = 9_200_021L;

    private static final String ADMIN = "dn_admin";
    private static final String DATA = "dn_data";
    private static final String INTEGRATOR = "dn_integrator";
    private static final String READONLY = "dn_readonly";
    private static final String OTHER_ENTERPRISE = "dual_admin";
    private static final String OTHER_ENTERPRISE_DATA = "dual_dn_data";

    private static final String WELDED = "700501";
    private static final String GALVANIZED = "700502";
    /** 方矩管：不按公称口径归一，不能声明。 */
    private static final String SQUARE_TUBE = "700504";

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private InMemoryNotificationPublisher notify;

    @Autowired
    private SpecWritingReader reader;

    private JdbcTemplate admin;
    private UploadSettingApiClient client;
    private LocalDate today;

    @BeforeAll
    void connect() {
        SdpTestEnv env = SdpTestEnv.get();
        admin = new JdbcTemplate(new DriverManagerDataSource(env.tidbUrl(SdpDatabase.BIZ), env.tidbAdminAccount(),
                env.tidbPassword(env.tidbAdminAccount())));
        client = new UploadSettingApiClient(port);
    }

    @BeforeEach
    void clean() {
        deleteRows();
        audit.clear();
        notify.clear();
        today = LocalDate.now(AccessTime.ZONE);
    }

    @AfterAll
    void deleteRows() {
        admin.update("DELETE FROM spec_writing_declaration WHERE enterprise_id IN (?, ?)", GENG, XIN);
    }

    // ---------------------------------------------------------------- 辅助

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private Reply change(String account, String env, String writing, String... productIds) {
        return client.post(account, CHANGES, body("env", env, "productIds", Arrays.asList(productIds), "writing",
                writing));
    }

    private JsonNode current(String account, String env) {
        return client.get(account, SPEC + "?env=" + env).ok();
    }

    private static JsonNode itemOf(JsonNode list, String productId) {
        for (JsonNode item : list.get("items")) {
            if (item.get("productId").asText().equals(productId)) {
                return item;
            }
        }
        throw new AssertionError("没有品名 " + productId + "：" + list);
    }

    private List<String> rows(long enterpriseId) {
        return admin.queryForList("SELECT CONCAT(env, ' ', product_id, ' #', change_seq, ' ', from_writing, '>', "
                + "to_writing) FROM spec_writing_declaration WHERE enterprise_id = ? ORDER BY env, product_id, "
                + "change_seq", String.class, enterpriseId);
    }

    private List<InMemoryAuditLogger.Row> changes() {
        return audit.rows().stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS)
                .filter(row -> row.event().action() == AuditAction.UPLOAD_SETTING_CHANGE).toList();
    }

    // ---------------------------------------------------------------- 看现在的声明

    @Test
    void 看声明_没有声明过的都是自动识别_没有生效时间_字段和契约一致_焊管在前() {
        JsonNode prod = current(DATA, "PROD");
        assertThat(fieldNames(prod)).containsExactly("env", "items", "canChange");
        assertThat(prod.get("env").asText()).isEqualTo("PROD");
        assertThat(texts(prod.get("items"), "productId")).containsExactly(WELDED, GALVANIZED);
        assertThat(texts(prod.get("items"), "productName")).containsExactly("焊管", "镀锌管");
        assertThat(texts(prod.get("items"), "writing")).containsExactly("AUTO", "AUTO");
        for (JsonNode item : prod.get("items")) {
            assertThat(fieldNames(item)).as("没有声明过的没有 effectiveAt；标识是字符串")
                    .containsExactly("productId", "productName", "writing");
            assertThat(item.get("productId").isTextual()).isTrue();
        }
        assertThat(current(INTEGRATOR, "SANDBOX").get("env").asText()).isEqualTo("SANDBOX");
        assertThat(client.get(DATA, CHANGES).ok().get("items")).isEmpty();
        assertThat(rows(GENG)).as("看一眼不往表里写").isEmpty();
        assertThat(changes()).isEmpty();
    }

    // ---------------------------------------------------------------- 改声明

    @Test
    void 改声明_两个品名一起_返回改完以后的声明_保存即生效_留一条痕_变更记录各一条_焊管在前() {
        Instant before = Instant.now();
        JsonNode changed = change(ADMIN, "PROD", "NOMINAL", WELDED, GALVANIZED).ok();

        assertThat(fieldNames(changed)).containsExactly("env", "items", "canChange");
        assertThat(changed.get("canChange").asBoolean()).as("能改的人改完，看到的还是能改").isTrue();
        assertThat(texts(changed.get("items"), "writing")).containsExactly("NOMINAL", "NOMINAL");
        JsonNode welded = itemOf(changed, WELDED);
        assertThat(fieldNames(welded)).as("不给企业标识、用户标识").containsExactly("productId", "productName", "writing",
                "effectiveAt");
        OffsetDateTime effectiveAt = OffsetDateTime.parse(welded.get("effectiveAt").asText());
        assertThat(effectiveAt.getOffset().getTotalSeconds()).as("时间带东八区的偏移").isEqualTo(8 * 3600);
        assertThat(effectiveAt.toLocalDate()).isEqualTo(today);
        assertThat(itemOf(changed, GALVANIZED).get("effectiveAt")).as("一起设的生效时间相同")
                .isEqualTo(welded.get("effectiveAt"));
        assertThat(rows(GENG)).containsExactly("PROD 700501 #1 AUTO>NOMINAL", "PROD 700502 #1 AUTO>NOMINAL");
        assertThat(current(ADMIN, "PROD")).as("再看一遍和改完返回的一样").isEqualTo(changed);

        // 保存即生效：保存以后平台收到的数据按新声明，保存以前收到的按原来的（自动识别）
        assertThat(reader.writingAt(GENG, AccessEnv.PROD, 700_501L, Instant.now()).name())
                .isEqualTo("NOMINAL");
        assertThat(reader.writingAt(GENG, AccessEnv.PROD, 700_501L, before.minusSeconds(1)).name())
                .isEqualTo("AUTO");

        // 变更记录：两条，焊管在前，状态都是已生效
        JsonNode log = client.get(INTEGRATOR, CHANGES).ok();
        assertThat(fieldNames(log)).as("只有一页，没有 nextCursor").containsExactly("items");
        assertThat(texts(log.get("items"), "productName")).containsExactly("焊管", "镀锌管");
        JsonNode first = log.get("items").get(0);
        assertThat(fieldNames(first)).containsExactly("changeId", "env", "productId", "productName", "fromWriting",
                "toWriting", "effectiveAt", "operatorName", "status");
        assertThat(first.get("changeId").asText()).matches("[1-9][0-9]*");
        assertThat(first.get("env").asText()).isEqualTo("PROD");
        assertThat(first.get("productId").asText()).isEqualTo(WELDED);
        assertThat(first.get("fromWriting").asText()).isEqualTo("AUTO");
        assertThat(first.get("toWriting").asText()).isEqualTo("NOMINAL");
        assertThat(first.get("effectiveAt")).isEqualTo(welded.get("effectiveAt"));
        assertThat(first.get("operatorName").asText()).isEqualTo("虚构用户11");
        assertThat(first.get("status").asText()).isEqualTo("EFFECTIVE");

        // 留痕：一次保存一条“上传设置变更”，操作人是登录的人，对象是这次保存里的第一条变更
        assertThat(changes()).hasSize(1);
        InMemoryAuditLogger.Row row = changes().get(0);
        assertThat(row.actor().userId()).isEqualTo(9_100_011L);
        assertThat(row.actor().enterpriseId()).isEqualTo(GENG);
        assertThat(row.event().objectType()).isEqualTo(SpecWritingService.OBJECT_DECLARATION);
        assertThat(row.event().objectId()).isEqualTo(first.get("changeId").asText());
        assertThat(row.event().summary()).isEqualTo("修改规格写法声明");
        assertThat(notify.published()).as("改声明不发通知").isEmpty();
    }

    @Test
    void 正式和沙箱各设各的_别的企业看不到也不受影响() {
        change(ADMIN, "SANDBOX", "OUTER_DIAMETER", WELDED).ok();

        assertThat(texts(current(ADMIN, "SANDBOX").get("items"), "writing")).containsExactly("OUTER_DIAMETER", "AUTO");
        assertThat(texts(current(ADMIN, "PROD").get("items"), "writing")).as("沙箱的声明不影响正式环境")
                .containsExactly("AUTO", "AUTO");
        assertThat(texts(current(OTHER_ENTERPRISE, "SANDBOX").get("items"), "writing")).containsExactly("AUTO", "AUTO");
        assertThat(client.get(OTHER_ENTERPRISE, CHANGES).ok().get("items")).isEmpty();

        change(OTHER_ENTERPRISE, "SANDBOX", "NOMINAL", WELDED, GALVANIZED).ok();
        change(ADMIN, "PROD", "NOMINAL", GALVANIZED).ok();
        assertThat(rows(GENG)).containsExactly("PROD 700502 #1 AUTO>NOMINAL", "SANDBOX 700501 #1 AUTO>OUTER_DIAMETER");
        assertThat(rows(XIN)).containsExactly("SANDBOX 700501 #1 AUTO>NOMINAL", "SANDBOX 700502 #1 AUTO>NOMINAL");
        assertThat(texts(current(ADMIN, "SANDBOX").get("items"), "writing")).containsExactly("OUTER_DIAMETER", "AUTO");

        // 变更记录：不写环境两个环境的都有（新的在前），写了只有那个环境的
        assertThat(texts(client.get(DATA, CHANGES).ok().get("items"), "env")).containsExactly("PROD", "SANDBOX");
        assertThat(texts(client.get(DATA, CHANGES + "?env=SANDBOX").ok().get("items"), "productName"))
                .containsExactly("焊管");
        assertThat(texts(client.get(OTHER_ENTERPRISE, CHANGES + "?env=SANDBOX").ok().get("items"), "productName"))
                .containsExactly("焊管", "镀锌管");
        assertThat(client.get(OTHER_ENTERPRISE, CHANGES + "?env=PROD").ok().get("items")).isEmpty();
    }

    @Test
    void 改了又改_原声明接着上一次的_已经是这一种的品名跳过_改回自动识别也留记录() {
        change(ADMIN, "PROD", "OUTER_DIAMETER", WELDED).ok();
        JsonNode second = change(ADMIN, "PROD", "OUTER_DIAMETER", WELDED, GALVANIZED).ok();
        assertThat(texts(second.get("items"), "writing")).containsExactly("OUTER_DIAMETER", "OUTER_DIAMETER");
        JsonNode third = change(ADMIN, "PROD", "AUTO", WELDED).ok();
        assertThat(texts(third.get("items"), "writing")).containsExactly("AUTO", "OUTER_DIAMETER");
        assertThat(itemOf(third, WELDED).has("effectiveAt")).as("改回自动识别以后有生效时间").isTrue();

        assertThat(rows(GENG)).containsExactly("PROD 700501 #1 AUTO>OUTER_DIAMETER", "PROD 700501 #2 OUTER_DIAMETER>AUTO",
                "PROD 700502 #1 AUTO>OUTER_DIAMETER");
        JsonNode log = client.get(DATA, CHANGES + "?env=PROD").ok();
        List<String> lines = new ArrayList<>();
        log.get("items").forEach(item -> lines.add(item.get("productName").asText() + " "
                + item.get("fromWriting").asText() + ">" + item.get("toWriting").asText()));
        assertThat(lines).as("新的在前").containsExactly("焊管 OUTER_DIAMETER>AUTO", "镀锌管 AUTO>OUTER_DIAMETER",
                "焊管 AUTO>OUTER_DIAMETER");
        assertThat(changes()).hasSize(3);
    }

    @Test
    void 改声明被拒绝的各种情况_各有各的错误码_什么都没写进去() {
        change(ADMIN, "PROD", "AUTO", WELDED).denied(400, 3951);
        change(ADMIN, "PROD", "AUTO", WELDED, GALVANIZED).denied(400, 3951);
        change(ADMIN, "PROD", "NOMINAL", SQUARE_TUBE).denied(400, 3950);
        change(ADMIN, "PROD", "NOMINAL", WELDED, SQUARE_TUBE).denied(400, 3950);
        change(ADMIN, "PROD", "NOMINAL", "9640599999").denied(400, 3950);

        change(ADMIN, "PROD", "NOMINAL").denied(400, 2002);
        client.post(ADMIN, CHANGES, body("env", "PROD", "writing", "NOMINAL")).denied(400, 2002);
        client.post(ADMIN, CHANGES, body("productIds", List.of(WELDED), "writing", "NOMINAL")).denied(400, 2002);
        client.post(ADMIN, CHANGES, body("env", "PROD", "productIds", List.of(WELDED))).denied(400, 2002);
        client.post(ADMIN, CHANGES, body("env", "PROD", "productIds", Arrays.asList(WELDED, null), "writing",
                "NOMINAL")).denied(400, 2002);
        change(ADMIN, "PROD", "NOMINAL", WELDED, GALVANIZED, WELDED).denied(400, 2003);
        change(ADMIN, "PROD", "NOMINAL", "abc").denied(400, 2003);
        change(ADMIN, "PROD", "NOMINAL", "0").denied(400, 2003);
        change(ADMIN, "PROD", "NOMINAL", "-700501").denied(400, 2003);
        change(ADMIN, "PROD", "NOMINAL", "99999999999999999999").denied(400, 2003);
        change(ADMIN, "TEST", "NOMINAL", WELDED).denied(400, 2003);
        change(ADMIN, "PROD", "DN", WELDED).denied(400, 2003);
        client.post(ADMIN, CHANGES, "{不是 JSON").denied(400, 2004);
        client.get(ADMIN, SPEC).denied(400, 2002);
        client.get(ADMIN, SPEC + "?env=TEST").denied(400, 2003);

        assertThat(rows(GENG)).isEmpty();
        assertThat(changes()).isEmpty();
    }

    @Test
    void 变更记录_键集翻页不重不漏_页的大小和游标不对报格式错误() {
        String[] cycle = {"NOMINAL", "OUTER_DIAMETER", "AUTO"};
        for (int i = 0; i < 5; i++) {
            change(ADMIN, "PROD", cycle[i % 3], WELDED).ok();
        }
        List<String> all = texts(client.get(DATA, CHANGES + "?env=PROD").ok().get("items"), "changeId");
        assertThat(all).hasSize(5);
        assertThat(all.stream().map(Long::parseLong).toList()).as("新的在前")
                .isSortedAccordingTo((a, b) -> Long.compare(b, a));

        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = client.get(DATA, CHANGES + "?pageSize=2" + (cursor == null ? "" : "&cursor=" + cursor))
                    .ok();
            seen.addAll(texts(page.get("items"), "changeId"));
            cursor = page.has("nextCursor") ? page.get("nextCursor").asText() : null;
            pages++;
        } while (cursor != null);
        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactlyElementsOf(all);

        client.get(DATA, CHANGES + "?pageSize=0").denied(400, 2003);
        client.get(DATA, CHANGES + "?pageSize=101").denied(400, 2003);
        client.get(DATA, CHANGES + "?cursor=xyz").denied(400, 2003);
        client.get(DATA, CHANGES + "?env=TEST").denied(400, 2003);
    }

    // ---------------------------------------------------------------- 身份和权限
    // 照权限矩阵里“规格写法声明”这一行（Feature.DN_SPEC_WRITING，PRD 01 第 3.4 节）。业务方 2026-12-01 确认
    // （需求文档 V0.15 的 DN-131 第（3）点）：企业管理员（dn_admin）和数据管理员（dn_data）都能改，
    // 接口对接员（dn_integrator）只能看。只读成员（dn_readonly）暂按看不到，OQ-261。
    // 接口声明的是不是这一行，由 DownstreamSpecWritingPermissionTest 直接看控制器上的标注。

    @Test
    void 没登录_三个接口都是_401() {
        client.get(null, SPEC + "?env=PROD").denied(401, 1101);
        client.get(null, CHANGES).denied(401, 1101);
        change(null, "PROD", "NOMINAL", WELDED).denied(401, 1101);
        assertThat(rows(GENG)).isEmpty();
    }

    @Test
    void 数据管理员_能看也能改_改了留行留痕_操作人是他自己() {
        change(ADMIN, "PROD", "NOMINAL", WELDED).ok();
        audit.clear();

        JsonNode seen = current(DATA, "PROD");
        assertThat(texts(seen.get("items"), "writing")).containsExactly("NOMINAL", "AUTO");
        assertThat(seen.get("canChange").asBoolean()).as("数据管理员有修改的入口").isTrue();
        assertThat(client.get(DATA, CHANGES + "?env=PROD").ok().get("items")).hasSize(1);

        // 接着企业管理员那一次往下改；两个品名一起设也行
        JsonNode changed = change(DATA, "PROD", "OUTER_DIAMETER", WELDED, GALVANIZED).ok();
        assertThat(texts(changed.get("items"), "writing")).containsExactly("OUTER_DIAMETER", "OUTER_DIAMETER");
        assertThat(changed.get("canChange").asBoolean()).isTrue();
        assertThat(rows(GENG)).containsExactly("PROD 700501 #1 AUTO>NOMINAL", "PROD 700501 #2 NOMINAL>OUTER_DIAMETER",
                "PROD 700502 #1 AUTO>OUTER_DIAMETER");

        // 留痕：一条，操作人是数据管理员；变更记录里的操作人也是他
        assertThat(changes()).hasSize(1);
        InMemoryAuditLogger.Row row = changes().get(0);
        assertThat(row.actor().userId()).isEqualTo(9_100_012L);
        assertThat(row.actor().enterpriseId()).isEqualTo(GENG);
        assertThat(row.event().objectType()).isEqualTo(SpecWritingService.OBJECT_DECLARATION);
        assertThat(row.event().summary()).isEqualTo("修改规格写法声明");
        JsonNode log = client.get(DATA, CHANGES + "?env=PROD").ok().get("items");
        assertThat(texts(log, "operatorName")).containsExactly("虚构用户12", "虚构用户12", "虚构用户11");
        assertThat(row.event().objectId()).isEqualTo(log.get(0).get("changeId").asText());

        // 沙箱环境他也能改，和正式环境各是各的
        change(DATA, "SANDBOX", "NOMINAL", GALVANIZED).ok();
        assertThat(texts(current(DATA, "SANDBOX").get("items"), "writing")).containsExactly("AUTO", "NOMINAL");
        assertThat(texts(current(DATA, "PROD").get("items"), "writing"))
                .containsExactly("OUTER_DIAMETER", "OUTER_DIAMETER");
    }

    @Test
    void 另一家企业的数据管理员_也能改自己企业的_动不到别家的() {
        change(ADMIN, "PROD", "NOMINAL", WELDED).ok();

        change(OTHER_ENTERPRISE_DATA, "PROD", "OUTER_DIAMETER", WELDED).ok();

        assertThat(rows(XIN)).containsExactly("PROD 700501 #1 AUTO>OUTER_DIAMETER");
        assertThat(rows(GENG)).containsExactly("PROD 700501 #1 AUTO>NOMINAL");
    }

    @Test
    void 接口对接员_能看不能改_没有修改的入口_被拒绝的不留行() {
        change(ADMIN, "PROD", "NOMINAL", WELDED).ok();
        audit.clear();

        JsonNode seen = current(INTEGRATOR, "PROD");
        assertThat(texts(seen.get("items"), "writing")).containsExactly("NOMINAL", "AUTO");
        assertThat(seen.get("canChange").asBoolean()).as("接口对接员没有修改的入口").isFalse();
        assertThat(current(INTEGRATOR, "SANDBOX").get("canChange").asBoolean()).isFalse();
        assertThat(client.get(INTEGRATOR, CHANGES + "?env=PROD").ok().get("items")).hasSize(1);

        change(INTEGRATOR, "PROD", "OUTER_DIAMETER", GALVANIZED).denied(403, 1102);
        change(INTEGRATOR, "SANDBOX", "OUTER_DIAMETER", WELDED, GALVANIZED).denied(403, 1102);
        // 和当前相同的、品名不对的，也先按没有权限拒绝，不告诉他别的
        change(INTEGRATOR, "PROD", "NOMINAL", WELDED).denied(403, 1102);
        change(INTEGRATOR, "PROD", "NOMINAL", SQUARE_TUBE).denied(403, 1102);

        assertThat(rows(GENG)).containsExactly("PROD 700501 #1 AUTO>NOMINAL");
        assertThat(changes()).as("被拒绝的没有成功的留痕").isEmpty();
    }

    /** 只读成员暂按看不到（从严），OQ-261：业务方确认“谁能改”时没有提到只读成员。 */
    @Test
    void 只读成员_三个接口都进不来() {
        change(ADMIN, "PROD", "NOMINAL", WELDED).ok();

        client.get(READONLY, SPEC + "?env=PROD").denied(403, 1102);
        client.get(READONLY, SPEC + "?env=SANDBOX").denied(403, 1102);
        client.get(READONLY, CHANGES).denied(403, 1102);
        change(READONLY, "PROD", "OUTER_DIAMETER", GALVANIZED).denied(403, 1102);
        assertThat(rows(GENG)).containsExactly("PROD 700501 #1 AUTO>NOMINAL");
    }
}
