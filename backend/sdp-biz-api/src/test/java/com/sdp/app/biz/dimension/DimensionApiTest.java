package com.sdp.app.biz.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.dimension.DimensionApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import com.sdp.masterdata.dimension.DimensionChange.AddAlias;
import com.sdp.masterdata.dimension.DimensionChange.RemoveAlias;
import com.sdp.masterdata.dimension.DimensionChangeContext;
import com.sdp.masterdata.dimension.DimensionChangeService;
import com.sdp.masterdata.dimension.DimensionChangeService.Outcome;
import com.sdp.masterdata.dimension.DimensionDirectory;
import com.sdp.masterdata.dimension.DimensionEvent;
import com.sdp.masterdata.dimension.NormalizedSpec;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 运营后台统计维度、分段、取值表和规格归一的接口，在真的应用上走：真的启动类和 application.yml、替身登录、
 * 业务库里迁移建好的正式表和初始数据、参数中心里的外径匹配容差。审计换成放在内存里的。
 *
 * <p>共用的测试环境里别的线也可能读这几张表，所以写进正式表的只有方矩管“50*100”上的一个别名
 * （写法以“集成测试N线”开头，只对 N 线的测试企业 9590101 生效，不影响别人的归一）和它的两条变更日志
 * （变更单号以 IT-T-M1-02 开头）；每个用例前后清掉。初始数据不动。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, DimensionApiTest.EventSinkConfig.class})
class DimensionApiTest {

    private static final String REF = "IT-T-M1-02";
    private static final String ALIAS = "集成测试N线叫法";
    private static final long OPERATOR_ID = 9_590_002L;
    private static final long ENTERPRISE_ID = 9_590_101L;
    private static final long SQUARE_TUBE = 700504;
    private static final long PIPE_SPEC = 71031;
    private static final LocalDateTime REVIEWED_AT = LocalDateTime.of(2026, 11, 30, 9, 0, 0);

    private static final String TEMPLATES = "/api/biz/admin/dimension-templates";
    private static final String PRODUCTS = "/api/biz/admin/dimension-products/";
    private static final String RULES = "/api/biz/admin/dimension-norm-rules";
    private static final String TRIAL = "/api/biz/admin/dimension-trial";
    private static final String LOGS = "/api/biz/admin/dimension-change-logs";

    /** 记下应用里发出的统计维度事件。 */
    static final class EventSink {

        final List<DimensionEvent> events = new CopyOnWriteArrayList<>();

        @EventListener
        void on(DimensionEvent event) {
            events.add(event);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EventSinkConfig {

        @Bean
        EventSink dimensionEventSink() {
            return new EventSink();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate biz;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private DimensionDirectory directory;

    @Autowired
    private DimensionChangeService changes;

    @Autowired
    private ParamReader params;

    @Autowired
    private EventSink sink;

    private DimensionApiClient client;

    @BeforeEach
    void setUp() {
        client = new DimensionApiClient(port);
        cleanUp();
        audit.clear();
        sink.events.clear();
    }

    @AfterEach
    void cleanUp() {
        // 方矩管的别名本来是空的，按品名取出来（走索引），在程序里挑自己的
        List<Map<String, Object>> aliases = biz.queryForList(
                "SELECT alias_id, alias_text FROM md_dim_std_alias WHERE product_id = ?", SQUARE_TUBE);
        for (Map<String, Object> alias : aliases) {
            if (String.valueOf(alias.get("alias_text")).startsWith("集成测试N线")) {
                biz.update("DELETE FROM md_dim_std_alias WHERE alias_id = ?", alias.get("alias_id"));
            }
        }
        // 变更日志没有按单号的索引，表也小：先按主键范围取出来，在程序里挑自己的
        List<Map<String, Object>> logs = biz.queryForList(
                "SELECT log_id, change_ref FROM md_dim_change_log WHERE log_id > 0");
        for (Map<String, Object> log : logs) {
            if (String.valueOf(log.get("change_ref")).startsWith(REF)) {
                biz.update("DELETE FROM md_dim_change_log WHERE log_id = ?", log.get("log_id"));
            }
        }
    }

    private List<Reply> callAll(String cookie) {
        return List.of(client.get(TEMPLATES, cookie), client.get(PRODUCTS + SQUARE_TUBE, cookie),
                client.get(RULES, cookie), client.get(trial(SQUARE_TUBE, "100*50*2.75"), cookie),
                client.get(LOGS, cookie));
    }

    private static String trial(Object productId, String spec) {
        return TRIAL + "?productId=" + productId + "&spec=" + DimensionApiClient.encode(spec);
    }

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

    private static <T> List<T> list(JsonNode array, Function<JsonNode, T> mapper) {
        List<T> values = new ArrayList<>();
        array.forEach(node -> values.add(mapper.apply(node)));
        return values;
    }

    private static JsonNode find(JsonNode array, String field, String value) {
        for (JsonNode node : array) {
            if (value.equals(node.get(field).asText())) {
                return node;
            }
        }
        throw new AssertionError("没有 " + field + " = " + value + " 的一项：" + array);
    }

    private static String textOrNull(JsonNode node) {
        return node.isNull() ? null : node.asText();
    }

    private static DimensionChangeContext context(String suffix) {
        return new DimensionChangeContext(REF + suffix, OPERATOR_ID, "T-M1-02 集成测试", "集成测试，跑完就删", "没有影响",
                REVIEWED_AT);
    }

    /** 一张表有几行。表小；写成主键上的一段范围（标识都是正数）。 */
    private long rows(String table, String key) {
        return biz.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + key + " > 0", Long.class);
    }

    private long valueRows() {
        return rows("md_dim_std_value", "value_id");
    }

    private long aliasRows() {
        return rows("md_dim_std_alias", "alias_id");
    }

    private long logRows() {
        return rows("md_dim_change_log", "log_id");
    }

    // ---------------------------------------------------------------- 权限

    @Test
    void 没登录的调不了() {
        for (Reply reply : callAll(null)) {
            assertRejected(reply, 401, 1101);
        }
    }

    @Test
    void 矩阵里没有这一行权限的角色调不了_质量_财务_审计员_企业的人() {
        for (String account : List.of("op_quality", "op_finance", "op_auditor", "dn_admin")) {
            String cookie = client.login(account);
            for (Reply reply : callAll(cookie)) {
                assertRejected(reply, 403, 1102);
            }
        }
    }

    @Test
    void 只读的运营专员和可操作的主数据管理员_超级管理员都能看() {
        for (String account : List.of("op_operator", "op_master", "op_super")) {
            String cookie = client.login(account);
            for (Reply reply : callAll(cookie)) {
                ok(reply);
            }
        }
    }

    @Test
    void 没有改数据的接口_对这几个地址发写请求不会成功() {
        String cookie = client.login("op_master");
        long values = valueRows();
        long aliases = aliasRows();
        long logs = logRows();

        for (String path : List.of(TEMPLATES, PRODUCTS + SQUARE_TUBE, RULES, trial(SQUARE_TUBE, "100*50"), LOGS)) {
            Reply reply = client.post(path, cookie, "{\"value\":\"55*55\",\"aliasText\":\"集成测试N线直接改\"}");
            assertThat(reply.status()).as(path).isEqualTo(405);
            assertThat(reply.code()).isEqualTo(2102);
        }

        assertThat(valueRows()).isEqualTo(values);
        assertThat(aliasRows()).isEqualTo(aliases);
        assertThat(logRows()).isEqualTo(logs);
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).isEmpty();
    }

    // ---------------------------------------------------------------- 查询

    @Test
    void 五个模板的维度定义和披露路径_管材板材按实际取值_别的分段() {
        JsonNode templates = ok(client.get(TEMPLATES, client.login("op_operator"))).get("templates");

        assertThat(list(templates, t -> t.get("templateCode").asText()))
                .containsExactly("CONSTRUCTION", "PLATE", "PIPE", "SECTION", "OTHER");
        assertThat(list(templates, t -> t.get("name").asText())).containsExactly("建材", "板材", "管材", "型材", "其他品类");

        // 管材：规格、壁厚都按实际取值；规格默认按外径，五个品名另有（焊管、镀锌管按公称口径，方矩管三个按边长）
        JsonNode pipe = find(templates, "templateCode", "PIPE");
        List<JsonNode> defaults = list(pipe.get("dims"), d -> d).stream().filter(d -> d.get("productId").isNull())
                .toList();
        assertThat(defaults).extracting(d -> d.get("dimCode").asText()).containsExactly("SPEC", "WALL_THICKNESS");
        assertThat(defaults).extracting(d -> d.get("discloseMode").asText()).containsOnly("actual");
        JsonNode spec = defaults.get(0);
        assertThat(spec.get("dimId").isTextual()).isTrue();
        assertThat(spec.get("dimId").asText()).isEqualTo("71031");
        assertThat(spec.get("seq").asInt()).isEqualTo(1);
        assertThat(spec.get("valueSource").asText()).isEqualTo("spec_list");
        assertThat(spec.get("specNorm").asText()).isEqualTo("outer_diameter");
        assertThat(spec.get("roundScale").isNull()).isTrue();
        JsonNode wall = defaults.get(1);
        assertThat(wall.get("valueSource").asText()).isEqualTo("value_table");
        assertThat(wall.get("specNorm").asText()).isEqualTo("numeric");
        assertThat(wall.get("roundScale").asInt()).isEqualTo(2);
        assertThat(wall.get("unit").asText()).isEqualTo("mm");
        List<JsonNode> own = list(pipe.get("dims"), d -> d).stream().filter(d -> !d.get("productId").isNull())
                .toList();
        assertThat(own).extracting(d -> d.get("productId").asText() + "/" + d.get("specNorm").asText())
                .containsExactly("700501/nominal_dn", "700502/nominal_dn", "700504/square_tube",
                        "700505/square_tube", "700506/square_tube");
        assertThat(list(pipe.get("rollup"), r -> r.get("levelNo").asInt() + "." + r.get("branchNo").asInt() + " "
                + r.get("label").asText() + " " + r.get("dim1Grain").asText() + "/" + r.get("dim2Grain").asText()))
                .containsExactly("1.1 规格 × 壁厚 value/value", "2.1 规格（不分壁厚） value/all", "3.1 品名 all/all");

        // 板材：厚度、宽度都按实际取值，表外的归“其他厚度”“其他宽度”，没写宽度的归“未填宽度”
        JsonNode plate = find(templates, "templateCode", "PLATE");
        assertThat(list(plate.get("dims"), d -> d.get("dimCode").asText() + "/" + d.get("discloseMode").asText()
                + "/" + textOrNull(d.get("otherLabel")) + "/" + textOrNull(d.get("blankLabel"))))
                .containsExactly("THICKNESS/actual/其他厚度/null", "WIDTH/actual/其他宽度/未填宽度");

        // 建材、型材、其他：分段；型材的同一级有两条并列的走法
        for (String code : List.of("CONSTRUCTION", "SECTION", "OTHER")) {
            assertThat(list(find(templates, "templateCode", code).get("dims"), d -> d.get("discloseMode").asText()))
                    .as(code).containsOnly("banded");
        }
        JsonNode section = find(templates, "templateCode", "SECTION");
        assertThat(list(section.get("dims"), d -> d.get("valueSource").asText()))
                .containsExactly("spec_list", "product_dim2");
        assertThat(list(section.get("rollup"), r -> r.get("levelNo").asInt() + "." + r.get("branchNo").asInt()))
                .containsExactly("1.1", "2.1", "2.2", "3.1", "4.1");
        assertThat(find(templates, "templateCode", "CONSTRUCTION").get("rollup")).hasSize(3);
    }

    @Test
    void 一个品名的维度_方矩管不分段有合并组_螺纹钢按规格归段_型材有公斤段和理论重量() {
        String cookie = client.login("op_operator");

        JsonNode tube = ok(client.get(PRODUCTS + SQUARE_TUBE, cookie));
        assertThat(tube.get("productId").asText()).isEqualTo("700504");
        assertThat(tube.get("productName").asText()).isEqualTo("方矩管");
        assertThat(tube.get("templateCode").asText()).isEqualTo("PIPE");
        assertThat(tube.get("templateName").asText()).isEqualTo("管材");
        assertThat(tube.get("dims")).hasSize(2);
        JsonNode tubeSpec = tube.get("dims").get(0);
        assertThat(tubeSpec.get("def").get("specNorm").asText()).isEqualTo("square_tube");
        assertThat(tubeSpec.get("def").get("productId").asText()).isEqualTo("700504");
        assertThat(list(tubeSpec.get("values"), v -> v.get("code").asText())).hasSize(13)
                .startsWith("20*40", "30*30", "25*50").contains("50*100", "40*80", "60*60");
        JsonNode value = find(tubeSpec.get("values"), "code", "50*100");
        assertThat(value.get("valueId").isTextual()).isTrue();
        assertThat(value.get("displayName").asText()).isEqualTo("50*100");
        assertThat(value.get("numValue").isNull()).isTrue();
        assertThat(value.get("status").asText()).isEqualTo("enabled");
        assertThat(value.get("bandName").isNull()).isTrue();
        // 不分段：没有分段的版本，段是空的
        for (JsonNode dim : tube.get("dims")) {
            assertThat(dim.get("bandKind").isNull()).isTrue();
            assertThat(dim.get("bandVersionNo").isNull()).isTrue();
            assertThat(dim.get("bandEffectiveDate").isNull()).isTrue();
            assertThat(dim.get("bands")).isEmpty();
        }
        JsonNode tubeWall = tube.get("dims").get(1);
        assertThat(tubeWall.get("def").get("productId").isNull()).isTrue();
        assertThat(find(tubeWall.get("values"), "code", "2.75").get("numValue").isNumber()).isTrue();
        assertThat(find(tubeWall.get("values"), "code", "2.75").get("numValue").decimalValue())
                .isEqualByComparingTo("2.75");
        assertThat(list(tube.get("mergeGroups"), g -> g.get("name").asText()))
                .containsExactlyInAnyOrder("20*40/30*30", "40*60/50*50", "40*80/60*60");
        JsonNode group = find(tube.get("mergeGroups"), "name", "40*80/60*60");
        assertThat(group.get("groupId").asText()).isEqualTo("7600003");
        assertThat(group.get("family").asText()).isEqualTo("square_tube");
        assertThat(list(group.get("members"), JsonNode::asText)).containsExactly("40*80", "60*60");
        assertThat(tube.get("theoryWeights")).isEmpty();

        // 螺纹钢：规格逐个归到段，每个规格带着它所在的段
        JsonNode rebar = ok(client.get(PRODUCTS + "700101", cookie));
        JsonNode rebarSpec = rebar.get("dims").get(0);
        assertThat(rebar.get("dims")).hasSize(1);
        assertThat(rebarSpec.get("bandKind").asText()).isEqualTo("group");
        assertThat(rebarSpec.get("bandVersionNo").asInt()).isEqualTo(1);
        assertThat(rebarSpec.get("bandEffectiveDate").asText()).isEqualTo("2026-11-01");
        assertThat(list(rebarSpec.get("bands"), b -> b.get("seq").asInt() + " " + b.get("name").asText()))
                .startsWith("1 Φ12–14", "2 Φ16–25", "3 Φ28–40");
        JsonNode firstBand = rebarSpec.get("bands").get(0);
        assertThat(firstBand.get("bandId").isTextual()).isTrue();
        assertThat(firstBand.get("lower").isNull()).isTrue();
        assertThat(firstBand.get("upper").isNull()).isTrue();
        assertThat(list(firstBand.get("members"), JsonNode::asText)).containsExactly("Φ12", "Φ14");
        assertThat(find(rebarSpec.get("values"), "code", "Φ16").get("bandName").asText()).isEqualTo("Φ16–25");
        assertThat(rebar.get("mergeGroups")).isEmpty();

        // 工字钢：第二维度是公斤段（按比值分），有理论重量表
        JsonNode iBeam = ok(client.get(PRODUCTS + "700602", cookie));
        assertThat(iBeam.get("dims")).hasSize(2);
        assertThat(iBeam.get("dims").get(0).get("bandKind").asText()).isEqualTo("cut");
        JsonNode dim2 = iBeam.get("dims").get(1);
        assertThat(dim2.get("def").get("valueSource").asText()).isEqualTo("product_dim2");
        assertThat(dim2.get("bandKind").asText()).isEqualTo("ratio");
        assertThat(dim2.get("values")).isEmpty();
        assertThat(list(dim2.get("bands"), b -> b.get("name").asText() + " [" + textOrNull(b.get("lower")) + ", "
                + textOrNull(b.get("upper")) + ")")).containsExactly("理重 97% 以上 [0.97, null)",
                        "理重 95%–97% [0.95, 0.97)", "理重 92%–95% [0.92, 0.95)", "理重 92% 以下 [null, 0.92)");
        assertThat(dim2.get("bands").get(0).get("lower").isNumber()).isTrue();
        JsonNode weight = find(iBeam.get("theoryWeights"), "modelCode", "20a");
        assertThat(weight.get("weightId").isTextual()).isTrue();
        assertThat(weight.get("kgPerMeter").isNumber()).isTrue();
        assertThat(weight.get("kgPerMeter").decimalValue()).isEqualByComparingTo("27.929");
        assertThat(weight.get("standard").isNull()).isTrue();

        // 归口项：有维度的定义，没有清单
        JsonNode longTail = ok(client.get(PRODUCTS + "700199", cookie));
        assertThat(longTail.get("templateCode").asText()).isEqualTo("OTHER");
        assertThat(longTail.get("dims").get(0).get("values")).isEmpty();
    }

    @Test
    void 品名不存在或者标识不是数字_都是没有这个品名() {
        String cookie = client.login("op_operator");

        for (String id : List.of("1", "abc", "700504x", "9999999999999999999")) {
            assertRejected(client.get(PRODUCTS + id, cookie), 404, 3622);
            assertRejected(client.get(trial(id, "100*50*2.75"), cookie), 404, 3622);
        }
    }

    @Test
    void 规格归一的规则_容差是参数中心此刻的值_对照表和合并组是初始数据() {
        JsonNode rules = ok(client.get(RULES, client.login("op_operator")));

        BigDecimal tolerance = params.snapshot().decimal(PlatformParams.INGEST_OUTER_DIAMETER_TOLERANCE_MM);
        assertThat(rules.get("toleranceMm").isNumber()).isTrue();
        assertThat(rules.get("toleranceMm").decimalValue()).isEqualByComparingTo(tolerance);

        JsonNode entries = rules.get("dnEntries");
        assertThat(entries).hasSize(61);
        JsonNode stdOd = find(entries, "text", "21.3");
        assertThat(stdOd.get("mapId").isTextual()).isTrue();
        assertThat(stdOd.get("dnCode").asText()).isEqualTo("DN15");
        assertThat(stdOd.get("kind").asText()).isEqualTo("std_od");
        assertThat(stdOd.get("numValue").decimalValue()).isEqualByComparingTo("21.3");
        assertThat(list(entries, e -> e.get("kind").asText())).containsOnly("std_od", "od", "inch");
        // 一个公称口径只有一个标准外径；英制、俗称没有数值
        assertThat(list(entries, e -> e).stream().filter(e -> e.get("kind").asText().equals("std_od"))
                .map(e -> e.get("dnCode").asText())).doesNotHaveDuplicates().contains("DN15", "DN50", "DN200");
        assertThat(list(entries, e -> e).stream().filter(e -> e.get("kind").asText().equals("inch")))
                .isNotEmpty().allSatisfy(e -> assertThat(e.get("numValue").isNull()).isTrue());

        assertThat(list(rules.get("mergeGroups"), g -> g.get("name").asText()))
                .containsExactlyInAnyOrder("20*40/30*30", "40*60/50*50", "40*80/60*60");
        assertThat(list(rules.get("families"), f -> f.get("productId").asText() + "/" + f.get("dimId").asText()
                + "/" + f.get("specNorm").asText())).hasSize(5).contains("700504/71031/square_tube",
                        "700501/71031/nominal_dn");
    }

    @Test
    void 试一试_方矩管小边在前归到合并组_焊管的外径归到公称口径_两边都对得上的不自动归一() {
        String cookie = client.login("op_operator");

        JsonNode tube = ok(client.get(trial(SQUARE_TUBE, "80×40×2.75"), cookie));
        assertThat(tube.get("productId").asText()).isEqualTo("700504");
        assertThat(tube.get("text").asText()).isEqualTo("80*40*2.75");
        assertThat(tube.get("pending").asBoolean()).isFalse();
        assertThat(tube.get("pendingReason").isNull()).isTrue();
        assertThat(tube.get("specCode").asText()).isEqualTo("40*80");
        assertThat(tube.get("mergeGroup").asText()).isEqualTo("40*80/60*60");
        assertThat(tube.get("stdOuterDiameter").isNull()).isTrue();
        assertThat(tube.get("dims")).hasSize(2);
        JsonNode dim1 = tube.get("dims").get(0);
        assertThat(dim1.get("seq").asInt()).isEqualTo(1);
        assertThat(dim1.get("dimId").asText()).isEqualTo("71031");
        assertThat(dim1.get("dimName").asText()).isEqualTo("规格");
        assertThat(dim1.get("kind").asText()).isEqualTo("matched");
        assertThat(dim1.get("valueId").isTextual()).isTrue();
        assertThat(dim1.get("code").asText()).isEqualTo("40*80");
        assertThat(dim1.get("label").asText()).isEqualTo("40*80/60*60");
        assertThat(dim1.get("bandName").isNull()).isTrue();
        assertThat(dim1.get("hint").isNull()).isTrue();
        JsonNode dim2 = tube.get("dims").get(1);
        assertThat(dim2.get("seq").asInt()).isEqualTo(2);
        assertThat(dim2.get("kind").asText()).isEqualTo("matched");
        assertThat(dim2.get("code").asText()).isEqualTo("2.75");
        assertThat(tube.get("steps").size()).isGreaterThan(0);
        assertThat(tube.get("steps").get(0).isTextual()).isTrue();

        // 壁厚不在取值表里：照常归一，归“其他壁厚”，带提示码
        JsonNode other = ok(client.get(trial(SQUARE_TUBE, "50*100*2.77"), cookie));
        assertThat(other.get("pending").asBoolean()).isFalse();
        assertThat(other.get("dims").get(1).get("kind").asText()).isEqualTo("other");
        assertThat(other.get("dims").get(1).get("valueId").isNull()).isTrue();
        assertThat(other.get("dims").get(1).get("code").isNull()).isTrue();
        assertThat(other.get("dims").get(1).get("label").asText()).isEqualTo("其他壁厚");
        assertThat(other.get("dims").get(1).get("hint").asText()).isEqualTo(NormalizedSpec.HINT_VALUE_UNLISTED);

        // 焊管报外径：按对照表归到公称口径，带标准外径
        JsonNode pipe = ok(client.get(trial(700501, "60*3.5"), cookie));
        assertThat(pipe.get("pending").asBoolean()).isFalse();
        assertThat(pipe.get("specCode").asText()).isEqualTo("DN50");
        assertThat(pipe.get("stdOuterDiameter").decimalValue()).isEqualByComparingTo("60.3");
        assertThat(pipe.get("mergeGroup").isNull()).isTrue();

        // 20 既可能是 DN20，也可能是 DN15 的外径：不自动归一，没有各维度的结果
        JsonNode pending = ok(client.get(trial(700501, "20*2.75"), cookie));
        assertThat(pending.get("pending").asBoolean()).isTrue();
        assertThat(pending.get("pendingReason").asText()).isNotBlank();
        assertThat(pending.get("dims")).isEmpty();
        assertThat(pending.get("specCode").isNull()).isTrue();

        // 板材：厚度*宽度*长度，长度不参与统计维度
        JsonNode coil = ok(client.get(trial(700201, "2.75*1250*6000"), cookie));
        assertThat(coil.get("dims")).hasSize(2);
        assertThat(coil.get("extra").isNull()).isFalse();
        assertThat(coil.get("specCode").isNull()).isTrue();

        // 试算不写任何东西
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).isEmpty();
        assertThat(sink.events).isEmpty();
    }

    @Test
    void 试一试_没给品名_没给规格写法或者是空白是缺必填项_规格写法太长是参数不对() {
        String cookie = client.login("op_operator");

        assertRejected(client.get(TRIAL + "?spec=100*50", cookie), 400, 2002);
        assertRejected(client.get(TRIAL + "?productId=" + SQUARE_TUBE, cookie), 400, 2002);
        assertRejected(client.get(trial(SQUARE_TUBE, " "), cookie), 400, 2002);
        assertRejected(client.get(trial(SQUARE_TUBE, "1".repeat(101)), cookie), 400, 2003);
        ok(client.get(trial(SQUARE_TUBE, "1".repeat(100)), cookie));
    }

    // ---------------------------------------------------------------- 变更：服务入口生效，页面上看得到

    @Test
    void 服务入口登记和去掉一个别名_变更日志里有类型_复核时间_去向的规格_历史怎么办() {
        String cookie = client.login("op_operator");
        long valueId = find(ok(client.get(PRODUCTS + SQUARE_TUBE, cookie)).get("dims").get(0).get("values"), "code",
                "50*100").get("valueId").asLong();
        long aliasesBefore = aliasRows();

        Outcome[] outcomes = new Outcome[2];
        AuditActors.runAs(AuditActor.system("T-M1-02 集成测试"), () ->
                outcomes[0] = changes.apply(new AddAlias(valueId, ALIAS, ENTERPRISE_ID, true), context("-1")));

        // 查询入口马上用上：这家企业报这个叫法能归一，别的企业不能
        assertThat(directory.normalize(SQUARE_TUBE, ALIAS, ENTERPRISE_ID).orElseThrow().specCode())
                .isEqualTo("50*100");
        assertThat(directory.normalize(SQUARE_TUBE, ALIAS, 0).orElseThrow().pending()).isTrue();
        JsonNode aliases = ok(client.get(PRODUCTS + SQUARE_TUBE, cookie)).get("dims").get(0).get("aliases");
        JsonNode alias = find(aliases, "aliasText", ALIAS);
        assertThat(alias.get("aliasId").asText()).isEqualTo(Long.toString(outcomes[0].objectId()));
        assertThat(alias.get("valueId").asText()).isEqualTo(Long.toString(valueId));
        assertThat(alias.get("enterpriseId").asText()).isEqualTo(Long.toString(ENTERPRISE_ID));

        AuditActors.runAs(AuditActor.system("T-M1-02 集成测试"), () ->
                outcomes[1] = changes.apply(new RemoveAlias(outcomes[0].objectId()), context("-2")));
        assertThat(aliasRows()).isEqualTo(aliasesBefore);
        assertThat(directory.normalize(SQUARE_TUBE, ALIAS, ENTERPRISE_ID).orElseThrow().pending()).isTrue();

        // 变更日志：新的在前
        JsonNode page = ok(client.get(LOGS + "?pageSize=2", cookie));
        assertThat(list(page.get("items"), i -> i.get("logId").asText()))
                .containsExactly(Long.toString(outcomes[1].logId()), Long.toString(outcomes[0].logId()));
        JsonNode removed = page.get("items").get(0);
        assertThat(removed.get("changeType").asText()).isEqualTo("alias_remove");
        assertThat(removed.get("changeRef").asText()).isEqualTo(REF + "-2");
        JsonNode added = page.get("items").get(1);
        assertThat(added.get("logId").isTextual()).isTrue();
        assertThat(added.get("changeType").asText()).isEqualTo("alias_add");
        assertThat(added.get("fromPending").asBoolean()).isTrue();
        assertThat(added.get("objectType").asText()).isEqualTo("alias");
        assertThat(added.get("objectId").asText()).isEqualTo(Long.toString(outcomes[0].objectId()));
        assertThat(added.get("productId").asText()).isEqualTo("700504");
        assertThat(added.get("dimId").asText()).isEqualTo(Long.toString(PIPE_SPEC));
        assertThat(added.get("enterpriseId").asText()).isEqualTo(Long.toString(ENTERPRISE_ID));
        assertThat(added.get("rawText").asText()).isEqualTo(ALIAS);
        assertThat(added.get("targetCode").asText()).isEqualTo("50*100");
        // 待归一的写法有了去向：已经入库的等回补生效日按批回补
        assertThat(added.get("historyHandling").asText()).isEqualTo("backfill");
        assertThat(added.get("reviewedAt").asText()).isEqualTo("2026-11-30T09:00:00+08:00");
        assertThat(added.get("occurredAt").asText()).endsWith("+08:00");
        assertThat(added.get("operatorName").asText()).isEqualTo("T-M1-02 集成测试");
        assertThat(added.get("content").asText()).contains(ALIAS);
        assertThat(added.get("impact").asText()).isEqualTo("没有影响");
        assertThat(added.get("changeRef").asText()).isEqualTo(REF + "-1");

        // 一页一条，带着游标接着取
        JsonNode first = ok(client.get(LOGS + "?pageSize=1", cookie));
        assertThat(first.get("items")).hasSize(1);
        assertThat(first.get("nextCursor").isTextual()).isTrue();
        JsonNode second = ok(client.get(LOGS + "?pageSize=1&cursor="
                + DimensionApiClient.encode(first.get("nextCursor").asText()), cookie));
        assertThat(second.get("items").get(0).get("logId").asText()).isEqualTo(Long.toString(outcomes[0].logId()));

        // 审计：每次生效前后各一行，填了被操作的企业；领域事件各发一次
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.MASTER_DATA_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(AuditOutcome.STARTED,
                AuditOutcome.SUCCESS, AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).event().targetEnterpriseId()).isEqualTo(ENTERPRISE_ID);
        assertThat(sink.events).hasSize(2);
    }

    @Test
    void 变更日志的分页参数不对_是参数不对() {
        String cookie = client.login("op_operator");

        assertRejected(client.get(LOGS + "?pageSize=0", cookie), 400, 2003);
        assertRejected(client.get(LOGS + "?pageSize=101", cookie), 400, 2003);
        assertRejected(client.get(LOGS + "?cursor=" + DimensionApiClient.encode("不是游标"), cookie), 400, 2003);
        ok(client.get(LOGS + "?pageSize=100", cookie));
    }
}
