package com.sdp.app.biz.material;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.material.MaterialApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.error.BizException;
import com.sdp.masterdata.category.CategoryChange.CompatSpec;
import com.sdp.masterdata.category.CategoryChange.SaveCompatRules;
import com.sdp.masterdata.category.CategoryChangeService;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.category.CompatRule.Handling;
import com.sdp.masterdata.category.CompatRule.Verdict;
import com.sdp.masterdata.category.MaterialGradeLookup;
import com.sdp.masterdata.material.DefaultMaterialDictionary;
import com.sdp.masterdata.material.MaterialChange.CreateGrade;
import com.sdp.masterdata.material.MaterialChangeContext;
import com.sdp.masterdata.material.MaterialChangeService;
import com.sdp.masterdata.material.MaterialDictionary;
import com.sdp.masterdata.material.MaterialEvent;
import com.sdp.masterdata.material.MaterialGrade;
import com.sdp.masterdata.mill.BrandDictionary;
import com.sdp.masterdata.mill.BrandMatch;
import com.sdp.masterdata.mill.BrandOwnerNameLookup;
import com.sdp.masterdata.mill.InMemoryQualifiedCategoryLookup;
import com.sdp.masterdata.mill.MillChange.CreateBrand;
import com.sdp.masterdata.mill.MillChange.CreateMill;
import com.sdp.masterdata.mill.MillChange.LinkBrand;
import com.sdp.masterdata.mill.MillChangeService;
import com.sdp.masterdata.mill.MillEvent;
import com.sdp.masterdata.mill.QualifiedCategoryLookup;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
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
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 运营后台材质牌号、生产厂家与品牌的接口，在真的应用上走：真的启动类和 application.yml、替身登录、
 * 业务库里迁移建好的正式表和初始数据（23 个牌号、“无品牌”），加上测试环境种子里的生产厂家和品牌（30-mill-brand.sql）。
 * 审计换成放在内存里的；归属企业的名称用测试里登记的一份清单回答；企业的资格大类配成用主数据模块自带的放在内存里的清单
 * （{@code sdp.masterdata.mill.qualification-source=memory}），用例里自己往里放。默认配置下这两样问企业模块的那条线
 * 另有 {@link MaterialLookupWiringTest}、{@link QualificationScopeCategoryLookupTest}。
 *
 * <p>共用的测试环境里别的线也可能读这几张表，所以写进正式表的只有编码、名称以 IT-T-M1-03 开头的牌号、生产厂家和它名下的品牌，
 * 变更单号以 IT-T-M1-03 开头，提交人和企业标识在 O 线的 9593000 段；每个用例前后按这个开头清掉。初始数据和种子不动。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "sdp.masterdata.mill.qualification-source=memory")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import({InMemoryAuditConfig.class, MaterialApiTest.TestBeans.class})
class MaterialApiTest {

    private static final String PREFIX = "IT-T-M1-03";
    private static final long OPERATOR_ID = 9_593_051L;
    private static final long OWNER = 9_593_052L;
    private static final String OWNER_NAME = "IT-T-M1-03 测试厂家有限公司";
    private static final String GRADES = "/api/biz/admin/material-grades";
    private static final String BRANDS = "/api/biz/admin/mill-brands";
    private static final String LOGS = "/api/biz/admin/material-change-logs";
    private static final String PRODUCT_GRADES = "/api/biz/admin/category-products/%s/material-grades";

    /** 记下应用里发出的材质牌号、生产厂家与品牌的事件。 */
    static final class EventSink {

        final List<Object> events = new CopyOnWriteArrayList<>();

        @EventListener
        void on(MaterialEvent event) {
            events.add(event);
        }

        @EventListener
        void on(MillEvent event) {
            events.add(event);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {

        @Bean
        EventSink materialEventSink() {
            return new EventSink();
        }

        /** 测试企业在企业档案里没有行：这里登记一份只认测试企业的，盖过应用里问企业档案的那一个。 */
        @Bean
        @Primary
        BrandOwnerNameLookup testBrandOwnerNames() {
            return ids -> ids.contains(OWNER) ? Map.of(OWNER, OWNER_NAME) : Map.of();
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
    private MaterialDictionary materials;

    @Autowired
    private BrandDictionary brands;

    @Autowired
    private MaterialGradeLookup gradeLookup;

    @Autowired
    private QualifiedCategoryLookup qualifications;

    @Autowired
    private MaterialChangeService materialChanges;

    @Autowired
    private MillChangeService millChanges;

    @Autowired
    private CategoryChangeService categoryChanges;

    @Autowired
    private EventSink sink;

    private MaterialApiClient client;

    @BeforeEach
    void setUp() {
        client = new MaterialApiClient(port);
        cleanUp();
        audit.clear();
        sink.events.clear();
    }

    @AfterEach
    void cleanUp() {
        if (qualifications instanceof InMemoryQualifiedCategoryLookup inMemory) {
            inMemory.clear();
        }
        List<Long> gradeIds = biz.queryForList("SELECT grade_id FROM md_material_grade WHERE grade_code LIKE ?",
                Long.class, PREFIX + "%");
        for (Long gradeId : gradeIds) {
            biz.update("DELETE FROM md_material_alias WHERE grade_id = ?", gradeId);
            biz.update("DELETE FROM md_material_grade WHERE grade_id = ?", gradeId);
        }
        List<Long> millIds = biz.queryForList("SELECT mill_id FROM md_mill WHERE name_norm LIKE ?", Long.class,
                PREFIX.toLowerCase() + "%");
        for (Long millId : millIds) {
            List<Long> brandIds = biz.queryForList("SELECT /*+ USE_INDEX(md_brand, idx_md_brand_mill) */ brand_id "
                    + "FROM md_brand WHERE mill_id = ?", Long.class, millId);
            for (Long brandId : brandIds) {
                biz.update("DELETE FROM md_brand_alias WHERE brand_id = ?", brandId);
                biz.update("DELETE FROM md_brand_category WHERE brand_id = ?", brandId);
                biz.update("DELETE FROM md_brand WHERE brand_id = ?", brandId);
            }
            biz.update("DELETE FROM md_mill WHERE mill_id = ?", millId);
        }
        // 变更日志没有按单号的索引，表也小：先按主键范围取出来，在程序里挑自己的
        List<Map<String, Object>> logs = biz.queryForList(
                "SELECT log_id, change_ref FROM md_material_change_log WHERE log_id > 0");
        for (Map<String, Object> log : logs) {
            if (String.valueOf(log.get("change_ref")).startsWith(PREFIX)) {
                biz.update("DELETE FROM md_material_change_log WHERE log_id = ?", log.get("log_id"));
            }
        }
    }

    private List<Reply> callAll(String cookie) {
        return List.of(client.get(GRADES, cookie), client.get(String.format(PRODUCT_GRADES, "700101"), cookie),
                client.get(BRANDS, cookie), client.get(LOGS, cookie));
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

    private static MaterialChangeContext context(String suffix) {
        return new MaterialChangeContext(PREFIX + suffix, OPERATOR_ID, "T-M1-03 集成测试", "集成测试，跑完就删", "没有影响");
    }

    /** 把一个列表接口从头翻到尾。 */
    private List<JsonNode> all(String path, String cookie) {
        List<JsonNode> items = new ArrayList<>();
        String cursor = null;
        do {
            String query = (path.contains("?") ? "&" : "?") + "pageSize=100"
                    + (cursor == null ? "" : "&cursor=" + MaterialApiClient.encode(cursor));
            JsonNode page = ok(client.get(path + query, cookie));
            page.get("items").forEach(items::add);
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asText();
        } while (cursor != null);
        return items;
    }

    private static JsonNode byField(List<JsonNode> items, String field, String value) {
        return items.stream().filter(node -> value.equals(node.get(field).asText())).findFirst()
                .orElseThrow(() -> new AssertionError("没有 " + field + " = " + value + " 的一项"));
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
        long gradesBefore = biz.queryForObject("SELECT COUNT(*) FROM md_material_grade WHERE grade_id > 0", Long.class);
        long brandsBefore = biz.queryForObject("SELECT COUNT(*) FROM md_brand WHERE brand_id > 0", Long.class);

        for (String path : List.of(GRADES, String.format(PRODUCT_GRADES, "700101"), BRANDS, LOGS)) {
            Reply reply = client.post(path, cookie, "{\"code\":\"IT-T-M1-03-X\",\"name\":\"直接改\"}");
            assertThat(reply.status()).as(path).isEqualTo(405);
            assertThat(reply.code()).isEqualTo(2102);
        }

        assertThat(biz.queryForObject("SELECT COUNT(*) FROM md_material_grade WHERE grade_id > 0", Long.class))
                .isEqualTo(gradesBefore);
        assertThat(biz.queryForObject("SELECT COUNT(*) FROM md_brand WHERE brand_id > 0", Long.class))
                .isEqualTo(brandsBefore);
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).isEmpty();
    }

    // ---------------------------------------------------------------- 查询

    @Test
    void 牌号列表_初始的23个牌号_字段和契约_原型对得上_能翻页() {
        String cookie = client.login("op_operator");

        List<JsonNode> grades = all(GRADES, cookie);

        assertThat(grades).hasSize(23);
        assertThat(grades.stream().map(g -> g.get("code").asText())).startsWith("HRB400E", "HRB500E", "HPB300")
                .contains("Q235B", "45#", "DX51D+Z", "304", "KTH330-08");
        JsonNode hrb = grades.get(0);
        assertThat(hrb.get("gradeId").isTextual()).isTrue();
        assertThat(hrb.get("gradeId").asText()).isEqualTo("720001");
        assertThat(hrb.get("steelFamily").asText()).isEqualTo("热轧带肋钢筋 400 级（抗震）");
        assertThat(hrb.get("standard").isNull()).isTrue();
        assertThat(hrb.get("gbGrade").asText()).isEqualTo("HRB400E");
        assertThat(hrb.get("astmGrade").asText()).isEqualTo("A615 Gr.60");
        assertThat(hrb.get("jisGrade").asText()).isEqualTo("SD390");
        assertThat(hrb.get("enGrade").asText()).isEqualTo("B500B");
        assertThat(hrb.get("status").asText()).isEqualTo("enabled");
        assertThat(list(hrb.get("aliases"), JsonNode::asText))
                .containsExactly("三级螺纹", "抗震螺纹", "HRB400", "Ⅲ级抗震", "400E");
        // 原型里“—”的对照是 null；原型的牌号表里没有的那一个只有名字
        assertThat(byField(grades, "code", "HPB300").get("enGrade").isNull()).isTrue();
        JsonNode kth = byField(grades, "code", "KTH330-08");
        for (String field : List.of("steelFamily", "standard", "gbGrade", "astmGrade", "jisGrade", "enGrade")) {
            assertThat(kth.has(field)).isTrue();
            assertThat(kth.get(field).isNull()).as(field).isTrue();
        }
        assertThat(kth.get("aliases")).isEmpty();

        // 不传 pageSize 是 20 个一页
        JsonNode first = ok(client.get(GRADES, cookie));
        assertThat(first.get("items")).hasSize(20);
        assertThat(first.get("nextCursor").isTextual()).isTrue();
        JsonNode second = ok(client.get(GRADES + "?cursor=" + MaterialApiClient.encode(
                first.get("nextCursor").asText()), cookie));
        assertThat(second.get("items")).hasSize(3);
        assertThat(second.get("nextCursor").isNull()).isTrue();
        assertThat(second.get("items").get(0).get("gradeId").asText()).isEqualTo("720021");
    }

    @Test
    void 一个品名用到的牌号_来自它的兼容性规则_带别名() {
        String cookie = client.login("op_operator");

        JsonNode rebar = ok(client.get(String.format(PRODUCT_GRADES, "700101"), cookie)).get("items");
        assertThat(list(rebar, g -> g.get("code").asText())).containsExactly("HRB400E", "HRB500E");
        assertThat(list(rebar.get(1).get("aliases"), JsonNode::asText)).containsExactly("四级螺纹", "HRB500", "500E");
        assertThat(rebar.get(0).get("steelFamily").asText()).isEqualTo("热轧带肋钢筋 400 级（抗震）");

        // 归口项没有兼容性规则：一个牌号都没有
        assertThat(ok(client.get(String.format(PRODUCT_GRADES, "700199"), cookie)).get("items")).isEmpty();

        assertRejected(client.get(String.format(PRODUCT_GRADES, "9593000001"), cookie), 404, 3622);
        assertRejected(client.get(String.format(PRODUCT_GRADES, "abc"), cookie), 404, 3622);
    }

    @Test
    void 品牌列表_无品牌和种子里的品牌_字段和契约_原型对得上_可以按大类筛() {
        String cookie = client.login("op_operator");

        List<JsonNode> all = all(BRANDS, cookie);

        JsonNode noBrand = byField(all, "brandId", "730000");
        assertThat(noBrand.get("name").asText()).isEqualTo("无品牌");
        assertThat(noBrand.get("standardValue").asBoolean()).isTrue();
        for (String field : List.of("millId", "millName", "groupName", "ownerEnterpriseId", "ownerName",
                "ownerBasis", "linkNote", "version")) {
            assertThat(noBrand.has(field)).isTrue();
            assertThat(noBrand.get(field).isNull()).as(field).isTrue();
        }
        assertThat(list(noBrand.get("aliases"), JsonNode::asText)).containsExactly("无", "/", "空", "杂牌", "散件");
        assertThat(list(noBrand.get("categoryCodes"), JsonNode::asText)).containsExactly("AUX_MATERIAL");
        assertThat(noBrand.get("status").asText()).isEqualTo("enabled");

        JsonNode dongyue = byField(all, "brandId", "730001");
        assertThat(dongyue.get("name").asText()).isEqualTo("东岳");
        assertThat(dongyue.get("standardValue").asBoolean()).isFalse();
        assertThat(dongyue.get("millId").asText()).isEqualTo("731001");
        assertThat(dongyue.get("millName").asText()).isEqualTo("东岳钢铁");
        assertThat(list(dongyue.get("aliases"), JsonNode::asText)).containsExactly("东岳钢铁", "DY", "东岳牌");
        assertThat(list(dongyue.get("categoryCodes"), JsonNode::asText))
                .containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "MEDIUM_PLATE");
        assertThat(dongyue.get("ownerEnterpriseId").isNull()).isTrue();
        assertThat(byField(all, "brandId", "730004").get("linkNote").asText()).isEqualTo("该厂家尚未入驻");

        // 按大类筛：配套辅材里有“无品牌”、华固、HG-LOCK 和管件的“鲁中”；建筑钢材里是另一个“鲁中”
        List<JsonNode> aux = all(BRANDS + "?categoryCode=AUX_MATERIAL", cookie);
        assertThat(aux.stream().map(b -> b.get("brandId").asText()))
                .contains("730000", "730005", "730006", "730007").doesNotContain("730001", "730008");
        List<JsonNode> steel = all(BRANDS + "?categoryCode=CONSTRUCTION_STEEL", cookie);
        assertThat(steel.stream().map(b -> b.get("brandId").asText()))
                .contains("730001", "730002", "730003", "730008").doesNotContain("730000", "730007");
        assertThat(byField(steel, "brandId", "730008").get("millName").asText()).isEqualTo("鲁中钢铁");
        assertThat(byField(aux, "brandId", "730007").get("millName").asText()).isEqualTo("鲁中管件集团");
        assertThat(all(BRANDS + "?categoryCode=IT_T_M1_03_NOT_THERE", cookie)).isEmpty();

        JsonNode page = ok(client.get(BRANDS + "?pageSize=2", cookie));
        assertThat(list(page.get("items"), b -> b.get("brandId").asText())).containsExactly("730000", "730001");
        assertThat(page.get("nextCursor").isTextual()).isTrue();
    }

    @Test
    void 参数不对的拒绝() {
        String cookie = client.login("op_operator");

        for (String path : List.of(GRADES, BRANDS, LOGS)) {
            assertRejected(client.get(path + "?pageSize=0", cookie), 400, 2003);
            assertRejected(client.get(path + "?pageSize=101", cookie), 400, 2003);
            assertRejected(client.get(path + "?pageSize=abc", cookie), 400, 2003);
            assertRejected(client.get(path + "?cursor=not-a-cursor", cookie), 400, 2003);
        }
        assertRejected(client.get(BRANDS + "?categoryCode=aux_material", cookie), 400, 2003);
        assertRejected(client.get(BRANDS + "?categoryCode=" + MaterialApiClient.encode("配套辅材"), cookie), 400, 2003);
    }

    // ---------------------------------------------------------------- 变更流程调的入口，在真的应用里走一遍

    @Test
    void 应用里的接线_材质字典回答品类树的牌号核对_资格大类默认谁都没有() {
        assertThat(gradeLookup).isInstanceOf(DefaultMaterialDictionary.class);
        assertThat(materials).isSameAs(gradeLookup);
        assertThat(gradeLookup.unknown(List.of("HRB400E", "IT-T-M1-03-NOT-THERE"))).containsExactly("IT-T-M1-03-NOT-THERE");
        // 保存兼容性规则时会核对牌号：材质字典里没有的牌号过不了校验（只校验，不生效）
        assertThatThrownBy(() -> categoryChanges.check(new SaveCompatRules(700101L, List.of(
                new CompatSpec("HRB400E", Verdict.LEGAL, null, Handling.NONE),
                new CompatSpec("IT-T-M1-03-NOT-THERE", Verdict.LEGAL, null, Handling.NONE)))))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(CategoryErrorCode.COMPAT_RULE_INVALID);
                    assertThat(e.getMessage()).contains("IT-T-M1-03-NOT-THERE").doesNotContain("HRB400E");
                });

        // 这个测试配的是放在内存里的清单，默认是空的：谁都没有资格大类
        assertThat(qualifications).isInstanceOf(InMemoryQualifiedCategoryLookup.class);
        assertThat(qualifications.qualifiedCategoryCodes(9_200_001L)).isEmpty();
        assertThat(brands.ownBrandIds(List.of(9_200_001L), "CONSTRUCTION_STEEL")).isEmpty();
    }

    @Test
    void 经模块内入口生效的变更_页面查得到_留了审计_发了事件_查询入口答得对() {
        String cookie = client.login("op_operator");
        ((InMemoryQualifiedCategoryLookup) qualifications).put(OWNER, List.of("PIPE"));
        // 到生效日期由定时任务执行：没有登录的人，操作主体是系统任务
        Long[] created = new Long[3];
        AuditActors.runAs(AuditActor.system("T-M1-03 集成测试"), () -> {
            created[0] = materialChanges.apply(new CreateGrade(PREFIX + "-G1", "集成测试钢种", null, null, null, null,
                    null, List.of(PREFIX + " 别名")), context("-1")).gradeId();
            created[1] = millChanges.apply(new CreateMill(PREFIX + " 测试生产厂家", null), context("-2")).millId();
            created[2] = millChanges.apply(new CreateBrand(created[1], PREFIX + " 测试品牌", List.of("PIPE"),
                    List.of(PREFIX + " 简称"), "该厂家尚未入驻"), context("-3")).brandId();
            millChanges.apply(new LinkBrand(created[2], OWNER, "商标注册证 第 1234567 号（示例）"), context("-4"));
        });

        // 查询入口：上报的写法归得到新牌号、新品牌；品牌在资格大类里是这家企业的本厂品牌
        assertThat(materials.resolve("it-t-m1-03别名")).map(MaterialGrade::gradeId).contains(created[0]);
        assertThat(brands.resolve("PIPE", "it-t-m1-03 简称")).map(BrandMatch::brandId).contains(created[2]);
        assertThat(brands.resolve("CONSTRUCTION_STEEL", PREFIX + " 测试品牌")).isEmpty();
        assertThat(brands.isOwnBrand(OWNER, created[2], "PIPE")).isTrue();
        assertThat(brands.ownBrandIds(List.of(OWNER), "PIPE")).containsExactly(created[2]);
        assertThat(brands.isOwnBrand(OWNER + 1, created[2], "PIPE")).isFalse();

        // 页面：牌号列表的最后多了这个牌号
        List<JsonNode> grades = all(GRADES, cookie);
        JsonNode grade = grades.get(grades.size() - 1);
        assertThat(grade.get("gradeId").asText()).isEqualTo(Long.toString(created[0]));
        assertThat(grade.get("code").asText()).isEqualTo(PREFIX + "-G1");
        assertThat(grade.get("steelFamily").asText()).isEqualTo("集成测试钢种");
        assertThat(list(grade.get("aliases"), JsonNode::asText)).containsExactly(PREFIX + " 别名");

        // 页面：管材的品牌里有它，带生产厂家、归属企业和依据；归属企业的名称由应用里登记的查询回答
        JsonNode brand = byField(all(BRANDS + "?categoryCode=PIPE", cookie), "brandId", Long.toString(created[2]));
        assertThat(brand.get("name").asText()).isEqualTo(PREFIX + " 测试品牌");
        assertThat(brand.get("millId").asText()).isEqualTo(Long.toString(created[1]));
        assertThat(brand.get("millName").asText()).isEqualTo(PREFIX + " 测试生产厂家");
        assertThat(brand.get("ownerEnterpriseId").isTextual()).isTrue();
        assertThat(brand.get("ownerEnterpriseId").asText()).isEqualTo(Long.toString(OWNER));
        assertThat(brand.get("ownerName").asText()).isEqualTo(OWNER_NAME);
        assertThat(brand.get("ownerBasis").asText()).isEqualTo("商标注册证 第 1234567 号（示例）");
        assertThat(brand.get("linkNote").isNull()).isTrue();
        assertThat(brand.get("version").isNull()).isTrue();

        // 变更日志：从新到旧
        JsonNode logs = ok(client.get(LOGS + "?pageSize=4", cookie)).get("items");
        assertThat(list(logs, l -> l.get("objectType").asText() + "/" + l.get("action").asText()))
                .containsExactly("brand/link", "brand/create", "mill/create", "grade/create");
        JsonNode link = logs.get(0);
        assertThat(link.get("logId").isTextual()).isTrue();
        assertThat(link.get("objectId").asText()).isEqualTo(Long.toString(created[2]));
        assertThat(link.get("objectName").asText()).isEqualTo(PREFIX + " 测试品牌");
        assertThat(link.get("operatorName").asText()).isEqualTo("T-M1-03 集成测试");
        assertThat(link.get("changeRef").asText()).isEqualTo(PREFIX + "-4");
        assertThat(link.get("impact").asText()).isEqualTo("没有影响");
        assertThat(link.get("content").asText()).contains("关联到企业 " + OWNER);
        assertThat(link.get("occurredAt").asText()).matches("\\d{4}-\\d{2}-\\d{2}T.*\\+08:00");

        // 审计：四次变更各一条成功的，关联的那一条带着被操作的企业
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE).stream()
                .filter(row -> row.event().refNo() != null && row.event().refNo().startsWith(PREFIX))
                .filter(row -> row.outcome() == com.sdp.common.audit.AuditOutcome.SUCCESS)
                .map(row -> row.event().objectType() + ":" + row.event().targetEnterpriseId()))
                .containsExactly("MATERIAL_GRADE:null", "MILL:null", "MILL_BRAND:null", "MILL_BRAND:" + OWNER);
        // 事件
        assertThat(sink.events).hasSize(4);
        assertThat(sink.events.get(0)).isInstanceOf(MaterialEvent.GradeChanged.class);
        assertThat(sink.events.get(3)).isEqualTo(new MillEvent.BrandOwnerChanged(created[2], null, OWNER));
    }
}
