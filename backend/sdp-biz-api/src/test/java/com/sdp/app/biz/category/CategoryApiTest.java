package com.sdp.app.biz.category;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.category.CategoryApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.masterdata.category.CategoryChange.ChangeAcceptance;
import com.sdp.masterdata.category.CategoryChange.CreateCategory;
import com.sdp.masterdata.category.CategoryChange.CreateProduct;
import com.sdp.masterdata.category.CategoryChangeService;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.category.CategoryEvent;
import com.sdp.masterdata.category.ChangeContext;
import com.sdp.masterdata.category.MeasureType;
import com.sdp.masterdata.category.UnitConversion;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.math.BigDecimal;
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
 * 运营后台品类树的接口，在真的应用上走：真的启动类和 application.yml、替身登录、业务库里迁移建好的正式表和初始数据。
 * 审计换成放在内存里的。
 *
 * <p>共用的测试环境里别的线也可能读这几张表，所以写进正式表的只有一个大类（编码以 IT_T_M1_01 开头，
 * 建的时候不在受理范围内）和它下面的品名，变更单号以 IT-T-M1-01 开头，提交人标识在 J 线的 9540000 段；
 * 每个用例前后按这两个开头清掉。初始数据不动。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, CategoryApiTest.EventSinkConfig.class})
class CategoryApiTest {

    private static final String CODE = "IT_T_M1_01_A";
    private static final String REF = "IT-T-M1-01";
    private static final long OPERATOR_ID = 9_540_002L;
    private static final String CATEGORIES = "/api/biz/admin/categories";
    private static final String PRODUCTS = "/api/biz/admin/category-products/";
    private static final String TEMPLATES = "/api/biz/admin/category-templates";
    private static final String LOGS = "/api/biz/admin/category-change-logs";

    /** 记下应用里发出的品类树事件。 */
    static final class EventSink {

        final List<CategoryEvent> events = new CopyOnWriteArrayList<>();

        @EventListener
        void on(CategoryEvent event) {
            events.add(event);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EventSinkConfig {

        @Bean
        EventSink categoryEventSink() {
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
    private CategoryDirectory directory;

    @Autowired
    private CategoryChangeService changes;

    @Autowired
    private EventSink sink;

    private CategoryApiClient client;

    @BeforeEach
    void setUp() {
        client = new CategoryApiClient(port);
        cleanUp();
        audit.clear();
        sink.events.clear();
    }

    @AfterEach
    void cleanUp() {
        List<Long> categoryIds = biz.queryForList("SELECT category_id FROM md_category WHERE category_code LIKE ?",
                Long.class, "IT\\_T\\_M1\\_01%");
        for (Long categoryId : categoryIds) {
            List<Long> productIds = biz.queryForList("SELECT /*+ USE_INDEX(md_product, idx_md_product_category) */ "
                    + "product_id FROM md_product WHERE category_id = ?", Long.class, categoryId);
            for (Long productId : productIds) {
                biz.update("DELETE FROM md_product_unit_conv WHERE product_id = ?", productId);
                biz.update("DELETE FROM md_product_compat WHERE product_id = ?", productId);
                biz.update("DELETE FROM md_product_config WHERE product_id = ?", productId);
                biz.update("DELETE FROM md_product WHERE product_id = ?", productId);
            }
            biz.update("DELETE FROM md_category WHERE category_id = ?", categoryId);
        }
        // 变更日志没有按单号的索引，表也小：先按主键范围取出来，在程序里挑自己的
        List<Map<String, Object>> logs = biz.queryForList(
                "SELECT log_id, change_ref FROM md_category_change_log WHERE log_id > 0");
        for (Map<String, Object> log : logs) {
            if (String.valueOf(log.get("change_ref")).startsWith(REF)) {
                biz.update("DELETE FROM md_category_change_log WHERE log_id = ?", log.get("log_id"));
            }
        }
    }

    private List<Reply> callAll(String cookie) {
        return List.of(client.get(CATEGORIES, cookie), client.get(PRODUCTS + "700101", cookie),
                client.get(TEMPLATES, cookie), client.get(LOGS, cookie));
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

    private static ChangeContext context(String suffix) {
        return new ChangeContext(REF + suffix, OPERATOR_ID, "T-M1-01 集成测试", "集成测试，跑完就删", "没有影响");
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
        long before = biz.queryForObject("SELECT COUNT(*) FROM md_category WHERE category_id > 0", Long.class);

        for (String path : List.of(CATEGORIES, PRODUCTS + "700101", TEMPLATES, LOGS)) {
            Reply reply = client.post(path, cookie, "{\"name\":\"直接改\",\"categoryCode\":\"IT_T_M1_01_X\"}");
            assertThat(reply.status()).as(path).isEqualTo(405);
            assertThat(reply.code()).isEqualTo(2102);
        }

        assertThat(biz.queryForObject("SELECT COUNT(*) FROM md_category WHERE category_id > 0", Long.class))
                .isEqualTo(before);
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).isEmpty();
    }

    // ---------------------------------------------------------------- 查询

    @Test
    void 品类树_初始的九个大类_字段和契约_原型对得上() {
        JsonNode categories = ok(client.get(CATEGORIES, client.login("op_operator"))).get("categories");

        assertThat(list(categories, c -> c.get("categoryCode").asText())).containsExactly("CONSTRUCTION_STEEL",
                "HOT_ROLLED_COIL", "MEDIUM_PLATE", "COLD_ROLLED_COATED", "PIPE", "SECTION_STEEL", "SPECIAL_STEEL",
                "STAINLESS_STEEL", "AUX_MATERIAL");
        assertThat(list(categories, c -> c.get("name").asText())).containsExactly("建筑钢材", "热轧板卷", "中厚板",
                "冷轧及涂镀", "管材", "型钢", "优特钢", "不锈钢", "配套辅材");

        JsonNode construction = categories.get(0);
        assertThat(construction.get("categoryId").isTextual()).isTrue();
        assertThat(construction.get("categoryId").asText()).isEqualTo("7001");
        assertThat(construction.get("steel").asBoolean()).isTrue();
        assertThat(construction.get("measureType").asText()).isEqualTo("tonnage");
        assertThat(construction.get("accepted").asBoolean()).isTrue();
        assertThat(construction.get("status").asText()).isEqualTo("enabled");
        assertThat(construction.get("depth").asInt()).isEqualTo(4);
        assertThat(construction.get("targetDepth").asInt()).isEqualTo(5);
        assertThat(list(construction.get("templateCodes"), JsonNode::asText)).containsExactly("CONSTRUCTION");
        // 映射率、积压、“其他品名”占比要等映射做出来：字段在，值是 null
        for (String field : List.of("mappingRate", "mappingBacklog", "otherShare")) {
            assertThat(construction.has(field)).isTrue();
            assertThat(construction.get(field).isNull()).isTrue();
        }
        assertThat(list(construction.get("products"), p -> p.get("name").asText()))
                .containsExactly("螺纹钢", "盘螺", "高线", "其他品名");
        JsonNode rebar = construction.get("products").get(0);
        assertThat(rebar.get("productId").asText()).isEqualTo("700101");
        assertThat(rebar.get("longTail").asBoolean()).isFalse();
        assertThat(rebar.get("templateCode").asText()).isEqualTo("CONSTRUCTION");
        assertThat(rebar.get("templateName").asText()).isEqualTo("建材");
        assertThat(rebar.get("measureType").asText()).isEqualTo("tonnage");
        assertThat(rebar.get("quantityUnit").isNull()).isTrue();
        assertThat(rebar.get("depth").asInt()).isEqualTo(4);
        assertThat(rebar.get("dim2Type").isNull()).isTrue();
        assertThat(rebar.get("kgBasis").isNull()).isTrue();
        assertThat(rebar.get("status").asText()).isEqualTo("enabled");

        // 每个大类的最后一个是归口项：深度 1、“其他”模板、没有数量单位
        for (JsonNode category : categories) {
            JsonNode products = category.get("products");
            JsonNode last = products.get(products.size() - 1);
            assertThat(last.get("longTail").asBoolean()).as(category.get("name").asText()).isTrue();
            assertThat(last.get("name").asText()).isEqualTo("其他品名");
            assertThat(last.get("depth").asInt()).isEqualTo(1);
            assertThat(last.get("templateCode").asText()).isEqualTo("OTHER");
            assertThat(last.get("quantityUnit").isNull()).isTrue();
            assertThat(list(products, p -> p.get("longTail").asBoolean()).stream().filter(b -> b)).hasSize(1);
        }

        // 型钢：第二维度按品名固定
        JsonNode section = find(categories, "categoryCode", "SECTION_STEEL");
        JsonNode hBeam = find(section.get("products"), "productId", "700601");
        assertThat(hBeam.get("dim2Type").asText()).isEqualTo("neg_tolerance");
        assertThat(hBeam.get("kgBasis").isNull()).isTrue();
        JsonNode iBeam = find(section.get("products"), "productId", "700602");
        assertThat(iBeam.get("dim2Type").asText()).isEqualTo("kg");
        assertThat(iBeam.get("kgBasis").asText()).isEqualTo("per_meter");

        // 非钢材：按数量计量，品名带标准数量单位
        JsonNode aux = find(categories, "categoryCode", "AUX_MATERIAL");
        assertThat(aux.get("steel").asBoolean()).isFalse();
        assertThat(aux.get("measureType").asText()).isEqualTo("quantity");
        assertThat(list(aux.get("products"), p -> p.get("quantityUnit").isNull() ? null
                : p.get("quantityUnit").asText())).containsExactly("个", "套", "片", null);
        assertThat(list(aux.get("templateCodes"), JsonNode::asText)).containsExactly("OTHER");
    }

    @Test
    void 品名详情_模板_换算关系_兼容性规则() {
        String cookie = client.login("op_operator");

        JsonNode sleeve = ok(client.get(PRODUCTS + "700901", cookie));
        assertThat(sleeve.get("product").get("name").asText()).isEqualTo("钢筋连接套筒");
        assertThat(sleeve.get("product").get("quantityUnit").asText()).isEqualTo("个");
        assertThat(sleeve.get("categoryId").asText()).isEqualTo("7009");
        assertThat(sleeve.get("categoryCode").asText()).isEqualTo("AUX_MATERIAL");
        assertThat(sleeve.get("categoryName").asText()).isEqualTo("配套辅材");
        assertThat(sleeve.get("steel").asBoolean()).isFalse();
        assertThat(sleeve.get("accepted").asBoolean()).isTrue();
        assertThat(sleeve.get("template").get("templateCode").asText()).isEqualTo("OTHER");
        assertThat(list(sleeve.get("template").get("measureTypes"), JsonNode::asText))
                .containsExactly("tonnage", "quantity");
        assertThat(list(sleeve.get("unitConversions"), c -> c.get("uploadUnit").asText() + "="
                + c.get("factor").asText())).containsExactly("只=1", "枚=1");
        assertThat(sleeve.get("unitConversions").get(0).get("factor").isNumber()).isTrue();

        JsonNode rebar = ok(client.get(PRODUCTS + "700101", cookie));
        assertThat(list(rebar.get("template").get("measureTypes"), JsonNode::asText)).containsExactly("tonnage");
        JsonNode dim = rebar.get("template").get("dims").get(0);
        assertThat(dim.get("seq").asInt()).isEqualTo(1);
        assertThat(dim.get("dimCode").asText()).isEqualTo("SPEC");
        assertThat(dim.get("name").asText()).isEqualTo("规格");
        assertThat(dim.get("valueKind").asText()).isEqualTo("discrete");
        assertThat(dim.get("unit").asText()).isEqualTo("mm");
        assertThat(dim.get("apiField").asText()).isEqualTo("diameter");
        assertThat(dim.get("required").asBoolean()).isTrue();
        assertThat(rebar.get("unitConversions")).isEmpty();
        assertThat(list(rebar.get("compatRules"), r -> r.get("materialCode").asText() + "/"
                + r.get("verdict").asText() + "/" + r.get("handling").asText()))
                .containsExactly("HRB400E/legal/none", "HRB500E/legal/none");
        assertThat(rebar.get("compatRules").get(0).get("ruleId").isTextual()).isTrue();
        assertThat(rebar.get("compatRules").get(0).get("specRange").isNull()).isTrue();

        // 归口项也查得到，没有规则
        JsonNode longTail = ok(client.get(PRODUCTS + "700199", cookie));
        assertThat(longTail.get("product").get("longTail").asBoolean()).isTrue();
        assertThat(longTail.get("compatRules")).isEmpty();
    }

    @Test
    void 品名详情_不存在的和写法不对的标识都按不存在() {
        String cookie = client.login("op_operator");

        assertRejected(client.get(PRODUCTS + "9540000001", cookie), 404, 3622);
        assertRejected(client.get(PRODUCTS + "abc", cookie), 404, 3622);
        assertRejected(client.get(PRODUCTS + "9".repeat(30), cookie), 404, 3622);
    }

    @Test
    void 统计维度模板_五个_各自的维度槽位按顺序() {
        JsonNode templates = ok(client.get(TEMPLATES, client.login("op_operator"))).get("templates");

        assertThat(list(templates, t -> t.get("templateCode").asText() + ":" + t.get("name").asText()))
                .containsExactly("CONSTRUCTION:建材", "PLATE:板材", "PIPE:管材", "SECTION:型材", "OTHER:其他品类");
        assertThat(list(templates, t -> String.join("+", list(t.get("dims"), d -> d.get("dimCode").asText()))))
                .containsExactly("SPEC", "THICKNESS+WIDTH", "SPEC+WALL_THICKNESS", "SPEC+DIM2", "SPEC");
        assertThat(list(templates, t -> t.get("measureTypes").size())).containsExactly(1, 1, 1, 1, 2);
        JsonNode plate = templates.get(1);
        assertThat(list(plate.get("dims"), d -> d.get("valueKind").asText())).containsExactly("continuous",
                "continuous");
        assertThat(list(plate.get("dims"), d -> d.get("seq").asInt())).containsExactly(1, 2);
        assertThat(plate.get("dims").get(0).get("note").isNull()).isTrue();
    }

    @Test
    void 变更日志_参数不对的拒绝() {
        String cookie = client.login("op_operator");

        assertRejected(client.get(LOGS + "?pageSize=0", cookie), 400, 2003);
        assertRejected(client.get(LOGS + "?pageSize=101", cookie), 400, 2003);
        assertRejected(client.get(LOGS + "?pageSize=abc", cookie), 400, 2003);
        assertRejected(client.get(LOGS + "?cursor=not-a-cursor", cookie), 400, 2003);
    }

    // ---------------------------------------------------------------- 变更流程调的入口，在真的应用里走一遍

    @Test
    void 经模块内入口生效的变更_页面查得到_留了审计_发了事件_查询入口答得对() {
        String cookie = client.login("op_operator");
        // 到生效日期由定时任务执行：没有登录的人，操作主体是系统任务
        Long[] created = new Long[2];
        AuditActors.runAs(AuditActor.system("T-M1-01 集成测试"), () -> {
            created[0] = changes.apply(new CreateCategory(CODE, "IT-T-M1-01 测试大类", false, MeasureType.QUANTITY,
                    false, 3, null), context("-1")).categoryId();
            created[1] = changes.apply(new CreateProduct(created[0], "IT-T-M1-01 测试品名", null, "OTHER", "套",
                    List.of(new UnitConversion("箱", new BigDecimal("12")))), context("-2")).productId();
        });

        // 还不在受理范围内：查询入口说“存在、启用、不受理、不是钢材”
        Map<String, CategoryFacts> facts = directory.lookup(List.of("CONSTRUCTION_STEEL", "AUX_MATERIAL", CODE,
                "IT_T_M1_01_NOT_THERE", "写法不对"));
        assertThat(facts).containsOnlyKeys("CONSTRUCTION_STEEL", "AUX_MATERIAL", CODE);
        assertThat(facts.get("CONSTRUCTION_STEEL").usable()).isTrue();
        assertThat(facts.get("CONSTRUCTION_STEEL").steel()).isTrue();
        assertThat(facts.get("AUX_MATERIAL").steel()).isFalse();
        assertThat(facts.get("AUX_MATERIAL").measureType()).isEqualTo(MeasureType.QUANTITY);
        assertThat(facts.get(CODE).enabled()).isTrue();
        assertThat(facts.get(CODE).accepted()).isFalse();
        assertThat(facts.get(CODE).usable()).isFalse();
        assertThat(sink.events.stream().filter(CategoryEvent.AcceptanceChanged.class::isInstance)).isEmpty();

        AuditActors.runAs(AuditActor.system("T-M1-01 集成测试"),
                () -> changes.apply(new ChangeAcceptance(Map.of(CODE, true)), context("-3")));

        // 纳入受理范围：发出事件（下游准入那一边接“通知登记意向的企业”）
        assertThat(directory.lookup(List.of(CODE)).get(CODE).usable()).isTrue();
        assertThat(sink.events.stream().filter(CategoryEvent.AcceptanceChanged.class::isInstance))
                .containsExactly(new CategoryEvent.AcceptanceChanged(List.of(CODE), List.of()));

        // 页面：树的最后多了这个大类，带新品名和归口项
        JsonNode categories = ok(client.get(CATEGORIES, cookie)).get("categories");
        JsonNode added = categories.get(categories.size() - 1);
        assertThat(added.get("categoryCode").asText()).isEqualTo(CODE);
        assertThat(added.get("categoryId").asText()).isEqualTo(Long.toString(created[0]));
        assertThat(added.get("accepted").asBoolean()).isTrue();
        assertThat(added.get("depth").asInt()).isEqualTo(2);
        assertThat(list(added.get("products"), p -> p.get("name").asText()))
                .containsExactly("IT-T-M1-01 测试品名", "其他品名");
        JsonNode detail = ok(client.get(PRODUCTS + created[1], cookie));
        assertThat(detail.get("product").get("quantityUnit").asText()).isEqualTo("套");
        assertThat(list(detail.get("unitConversions"), c -> c.get("uploadUnit").asText() + "="
                + c.get("factor").asText())).containsExactly("箱=12");

        // 变更日志：从新到旧，带变更单号和提交人；能接着往下翻
        JsonNode page = ok(client.get(LOGS + "?pageSize=2", cookie));
        assertThat(list(page.get("items"), l -> l.get("action").asText() + "/" + l.get("changeRef").asText()))
                .containsExactly("accept/" + REF + "-3", "create/" + REF + "-2");
        JsonNode first = page.get("items").get(0);
        assertThat(first.get("logId").isTextual()).isTrue();
        assertThat(first.get("objectType").asText()).isEqualTo("category");
        assertThat(first.get("objectId").asText()).isEqualTo(Long.toString(created[0]));
        assertThat(first.get("operatorName").asText()).isEqualTo("T-M1-01 集成测试");
        assertThat(first.get("impact").asText()).isEqualTo("没有影响");
        assertThat(first.get("occurredAt").asText()).matches("\\d{4}-\\d{2}-\\d{2}T.*\\+08:00");
        assertThat(page.get("items").get(1).get("objectType").asText()).isEqualTo("product");
        assertThat(page.get("nextCursor").isTextual()).isTrue();
        JsonNode next = ok(client.get(LOGS + "?pageSize=2&cursor="
                + CategoryApiClient.encode(page.get("nextCursor").asText()), cookie));
        assertThat(next.get("items").get(0).get("changeRef").asText()).isEqualTo(REF + "-1");

        // 审计：三次变更各一行“开始”、一行“成功”，归在 MASTER_DATA_CHANGE，带变更单号
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.MASTER_DATA_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(AuditOutcome.STARTED,
                AuditOutcome.SUCCESS, AuditOutcome.STARTED, AuditOutcome.SUCCESS, AuditOutcome.STARTED,
                AuditOutcome.SUCCESS);
        assertThat(rows).extracting(row -> row.event().refNo()).containsExactly(REF + "-1", REF + "-1", REF + "-2",
                REF + "-2", REF + "-3", REF + "-3");
        assertThat(rows.get(0).actor().name()).isEqualTo("T-M1-01 集成测试");
    }

    @Test
    void 没有操作主体的变更不生效() {
        long before = biz.queryForObject("SELECT COUNT(*) FROM md_category WHERE category_id > 0", Long.class);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> changes.apply(new CreateCategory(CODE,
                "IT-T-M1-01 测试大类", false, MeasureType.QUANTITY, false, 3, null), context("-9")))
                .isInstanceOf(com.sdp.common.error.BizException.class);

        assertThat(biz.queryForObject("SELECT COUNT(*) FROM md_category WHERE category_id > 0", Long.class))
                .isEqualTo(before);
        assertThat(sink.events).isEmpty();
    }
}
