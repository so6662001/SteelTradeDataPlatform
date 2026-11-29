package com.sdp.app.biz.region;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.region.AdminApiClient.Reply;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.masterdata.region.RegionDirectory;
import com.sdp.masterdata.region.StatRegion;
import com.sdp.masterdata.region.WarehouseDirectory;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

/**
 * 运营后台“地区与仓库”的接口，在真的应用上走：真的启动类和 application.yml、替身登录、业务库里迁移建好的正式表。
 * 审计换成放在内存里的。
 *
 * <p>共用的测试环境里别的线也在用这几张表，所以：
 * <ul>
 *   <li>写进正式表的仓库都建在阿拉善盟（152900）里，名称以“IT-T-M1-04”开头，每个用例前后按这个开头清掉
 *       （仓库、它的词、它的变更日志）；</li>
 *   <li>行政区划的同步只走到“比对”和各种被拒绝的情况，不真的生效：生效会改共用的字典。
 *       生效的逻辑在 sdp-masterdata 的 RegionSyncServiceIT 里用临时表测。</li>
 * </ul>
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
class RegionWarehouseApiTest {

    private static final String MARK = "IT-T-M1-04";
    private static final String CITY = "152900";
    private static final String OTHER_CITY = "152500";
    private static final String WAREHOUSES = "/api/biz/admin/warehouses";
    private static final String SYNC_BODY = "{\"version\":\"" + MARK + "\",\"sourceNote\":\"集成测试，不生效\",\"full\":false,"
            + "\"items\":[%s]%s}";

    @LocalServerPort
    private int port;

    @Autowired
    @Qualifier(SdpDataSources.BIZ_JDBC)
    private JdbcTemplate biz;

    @Autowired
    private InMemoryAuditLogger audit;

    @Autowired
    private WarehouseDirectory warehouseDirectory;

    @Autowired
    private RegionDirectory regionDirectory;

    private AdminApiClient client;

    @BeforeEach
    void setUp() {
        client = new AdminApiClient(port);
        cleanUp();
        audit.clear();
    }

    @AfterEach
    void cleanUp() {
        List<Long> ids = biz.queryForList("SELECT warehouse_id FROM md_warehouse WHERE city_code IN (?, ?) "
                + "AND name LIKE ?", Long.class, CITY, OTHER_CITY, MARK + "%");
        for (Long id : ids) {
            biz.update("DELETE FROM md_warehouse_alias WHERE warehouse_id = ?", id);
            biz.update("DELETE FROM md_region_change_log WHERE object_type = 'WAREHOUSE' AND object_id = ?",
                    Long.toString(id));
            biz.update("DELETE FROM md_warehouse WHERE warehouse_id = ?", id);
        }
    }

    /** 十五个接口各调一次，不带会改数据的有效内容。 */
    private List<Reply> callAll(String cookie) {
        String sync = String.format(SYNC_BODY, "", "");
        return List.of(
                client.get("/api/biz/admin/regions", cookie),
                client.get("/api/biz/admin/regions/320500", cookie),
                client.get("/api/biz/admin/region-summary", cookie),
                client.post("/api/biz/admin/region-sync/preview", cookie, sync),
                client.post("/api/biz/admin/region-sync/apply", cookie, sync),
                client.get("/api/biz/admin/region-syncs", cookie),
                client.get("/api/biz/admin/region-syncs/1/changes", cookie),
                client.get("/api/biz/admin/region-change-logs", cookie),
                client.get("/api/biz/admin/warehouse-summary", cookie),
                client.get(WAREHOUSES, cookie),
                client.post(WAREHOUSES, cookie, "{}"),
                client.get(WAREHOUSES + "/1", cookie),
                client.post(WAREHOUSES + "/1", cookie, "{}"),
                client.get(WAREHOUSES + "/1/merge-preview?targetId=2", cookie),
                client.post(WAREHOUSES + "/1/merge", cookie, "{\"targetId\":\"2\"}"));
    }

    private static void assertDenied(Reply reply, int httpStatus, int code) {
        assertThat(reply.status()).isEqualTo(httpStatus);
        assertThat(reply.code()).isEqualTo(code);
        assertThat(reply.data().isNull()).isTrue();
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

    private String createBody(String name, String cityCode, String address, String... aliases) {
        StringBuilder json = new StringBuilder("{\"name\":\"" + name + "\",\"cityCode\":\"" + cityCode + "\"");
        if (address != null) {
            json.append(",\"address\":\"").append(address).append("\"");
        }
        json.append(",\"aliases\":[");
        for (int i = 0; i < aliases.length; i++) {
            json.append(i == 0 ? "" : ",").append("\"").append(aliases[i]).append("\"");
        }
        return json.append("]}").toString();
    }

    private int testRows() {
        return biz.queryForObject("SELECT COUNT(1) FROM md_warehouse WHERE city_code IN (?, ?) AND name LIKE ?",
                Integer.class, CITY, OTHER_CITY, MARK + "%");
    }

    // ---------------------------------------------------------------- 权限：在服务端强制

    @Test
    void 没有登录_十五个接口都是1101() {
        for (Reply reply : callAll(null)) {
            assertDenied(reply, 401, 1101);
        }
    }

    @Test
    void 矩阵里对主数据没有权限的角色_以及别的端的人_十五个接口都是1102() {
        for (String account : List.of("op_quality", "op_finance", "op_auditor", "dn_admin")) {
            String cookie = client.login(account);
            for (Reply reply : callAll(cookie)) {
                assertDenied(reply, 403, 1102);
            }
        }
        assertThat(testRows()).isZero();
    }

    @Test
    void 只读的角色_运营专员_能看不能改_比对也不行() {
        String cookie = client.login("op_operator");
        List<Reply> replies = callAll(cookie);

        // 八个只读的接口放行（仓库 1 不存在，过了权限检查以后是 3604）
        for (int index : List.of(0, 1, 2, 5, 6, 7, 8, 9)) {
            ok(replies.get(index));
        }
        assertRejected(replies.get(11), 404, 3604);
        // 比对、生效、新增、修改、合并的影响评估、合并：不放行，并且在看请求内容之前就拒绝
        for (int index : List.of(3, 4, 10, 12, 13, 14)) {
            assertDenied(replies.get(index), 403, 1102);
        }
        assertDenied(client.post(WAREHOUSES, cookie, createBody(MARK + " 只读角色建不了", CITY, null)), 403, 1102);
        assertThat(testRows()).isZero();
    }

    @Test
    void 可操作的角色_主数据管理员和超级管理员_能新增() {
        for (String account : List.of("op_master", "op_super")) {
            JsonNode created = ok(client.post(WAREHOUSES, client.login(account),
                    createBody(MARK + " " + account, CITY, null)));
            assertThat(created.get("status").asText()).isEqualTo("enabled");
        }
        assertThat(testRows()).isEqualTo(2);
    }

    // ---------------------------------------------------------------- 行政区划

    @Test
    void 行政区划_列表_详情_概况_字段和契约一致() {
        String cookie = client.login("op_operator");

        JsonNode all = ok(client.get("/api/biz/admin/regions", cookie)).get("items");
        assertThat(all.size()).isGreaterThanOrEqualTo(34 + 333);
        JsonNode first = all.get(0);
        assertThat(first.get("regionCode").asText()).isEqualTo("110000");
        assertThat(first.get("name").asText()).isEqualTo("北京市");
        assertThat(first.get("fullName").asText()).isEqualTo("北京市");
        assertThat(first.get("level").asText()).isEqualTo("province");
        assertThat(first.has("parentCode")).isTrue();
        assertThat(first.get("parentCode").isNull()).isTrue();
        assertThat(first.get("status").asText()).isEqualTo("enabled");

        assertThat(list(ok(client.get("/api/biz/admin/regions?maxLevel=1", cookie)).get("items"),
                node -> node.get("level").asText())).hasSize(34).containsOnly("province");
        assertThat(list(ok(client.get("/api/biz/admin/regions?parentCode=320000", cookie)).get("items"),
                node -> node.get("fullName").asText())).contains("江苏省 · 苏州市").hasSize(13);
        assertThat(list(ok(client.get("/api/biz/admin/regions?keyword=" + AdminApiClient.encode("苏州"), cookie))
                .get("items"), node -> node.get("regionCode").asText())).contains("320500");

        JsonNode detail = ok(client.get("/api/biz/admin/regions/320500", cookie));
        assertThat(detail.get("fullName").asText()).isEqualTo("江苏省 · 苏州市");
        assertThat(detail.get("level").asText()).isEqualTo("city");
        assertThat(detail.get("parentCode").asText()).isEqualTo("320000");
        assertThat(detail.get("parentName").asText()).isEqualTo("江苏省");
        assertThat(detail.get("disclosure").asText()).isEqualTo("finest");
        assertThat(detail.get("successorCode").isNull()).isTrue();
        assertThat(detail.get("warehouseCount").isInt()).isTrue();
        // 企业数要等企业的仓库映射做出来：返回 null，不返回 0
        assertThat(detail.has("enterpriseCount")).isTrue();
        assertThat(detail.get("enterpriseCount").isNull()).isTrue();
        assertThat(ok(client.get("/api/biz/admin/regions/320000", cookie)).get("disclosure").asText())
                .isEqualTo("disclosed");
        assertRejected(client.get("/api/biz/admin/regions/999999", cookie), 404, 3601);

        JsonNode summary = ok(client.get("/api/biz/admin/region-summary", cookie));
        assertThat(summary.get("provinceCount").asInt()).isEqualTo(34);
        assertThat(summary.get("cityCount").asInt()).isGreaterThanOrEqualTo(333);
        assertThat(summary.get("districtCount").asInt()).isGreaterThanOrEqualTo(0);
        assertThat(summary.get("version").asText()).isNotBlank();
        assertThat(summary.get("sourceNote").asText()).isNotBlank();
        assertThat(summary.get("verified").isBoolean()).isTrue();
        assertThat(summary.get("syncedAt").asText()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?\\+08:00");

        JsonNode batches = ok(client.get("/api/biz/admin/region-syncs?pageSize=100", cookie));
        JsonNode seed = batches.get("items").get(batches.get("items").size() - 1);
        assertThat(seed.get("syncId").asText()).isEqualTo("1");
        assertThat(seed.get("origin").asText()).isEqualTo("seed");
        assertThat(seed.get("sourceNote").asText()).contains("没有对照官方文件核对过");
        assertThat(seed.get("appliedAt").asText()).endsWith("+08:00");
        assertThat(batches.get("nextCursor").isNull()).isTrue();
        assertThat(ok(client.get("/api/biz/admin/region-syncs/1/changes", cookie)).get("items").size()).isZero();
    }

    @Test
    void 行政区划_查询参数不对_是格式错误() {
        String cookie = client.login("op_operator");

        assertRejected(client.get("/api/biz/admin/regions?parentCode=32", cookie), 400, 2003);
        assertRejected(client.get("/api/biz/admin/regions?maxLevel=4", cookie), 400, 2003);
        assertRejected(client.get("/api/biz/admin/regions?maxLevel=abc", cookie), 400, 2003);
        assertRejected(client.get("/api/biz/admin/regions?keyword=" + "a".repeat(33), cookie), 400, 2003);
        assertRejected(client.get("/api/biz/admin/region-syncs?pageSize=0", cookie), 400, 2003);
        assertRejected(client.get("/api/biz/admin/region-syncs?pageSize=101", cookie), 400, 2003);
        assertRejected(client.get("/api/biz/admin/region-syncs?cursor=not-a-cursor", cookie), 400, 2003);
        assertRejected(client.get("/api/biz/admin/region-syncs/abc/changes", cookie), 400, 2003);
        assertRejected(client.get("/api/biz/admin/region-change-logs?pageSize=1000", cookie), 400, 2003);
    }

    @Test
    void 同步行政区划_比对只列差异不改数据_生效的各种拒绝() {
        String cookie = client.login("op_master");
        int regionsBefore = biz.queryForObject("SELECT COUNT(1) FROM md_region WHERE region_code >= '000000'",
                Integer.class);
        long latest = biz.queryForObject("SELECT sync_id FROM md_region_sync WHERE sync_seq >= 1 "
                + "ORDER BY sync_seq DESC LIMIT 1", Long.class);
        String entry = "{\"regionCode\":\"152999\",\"name\":\"" + MARK + " 测试区\",\"level\":\"district\","
                + "\"parentCode\":\"152900\"}";

        JsonNode diff = ok(client.post("/api/biz/admin/region-sync/preview", cookie,
                String.format(SYNC_BODY, entry, "")));
        assertThat(diff.get("baseSyncId").asText()).isEqualTo(Long.toString(latest));
        assertThat(diff.get("addedCount").asInt()).isEqualTo(1);
        assertThat(diff.get("changeCount").asInt()).isEqualTo(1);
        assertThat(diff.get("truncated").asBoolean()).isFalse();
        JsonNode change = diff.get("changes").get(0);
        assertThat(change.get("regionCode").asText()).isEqualTo("152999");
        assertThat(change.get("changeType").asText()).isEqualTo("added");
        assertThat(change.get("level").asText()).isEqualTo("district");
        assertThat(change.get("oldName").isNull()).isTrue();
        assertThat(change.get("newParentCode").asText()).isEqualTo("152900");
        assertThat(change.get("warehouseCount").isNull()).isTrue();

        // 清单不合法：说得出是哪个代码
        Reply invalid = client.post("/api/biz/admin/region-sync/preview", cookie, String.format(SYNC_BODY,
                "{\"regionCode\":\"152999\",\"name\":\"测试区\",\"level\":\"district\",\"parentCode\":\"150000\"}", ""));
        assertRejected(invalid, 400, 2601);
        assertThat(invalid.message()).contains("152999");
        // 请求的结构不对
        assertRejected(client.post("/api/biz/admin/region-sync/preview", cookie, "{\"version\":\"x\"}"), 400, 2002);
        assertRejected(client.post("/api/biz/admin/region-sync/preview", cookie, String.format(SYNC_BODY,
                "{\"regionCode\":\"152999\",\"name\":\"测试区\",\"level\":\"town\",\"parentCode\":\"152900\"}", "")),
                400, 2003);
        assertRejected(client.post("/api/biz/admin/region-sync/preview", cookie, String.format(SYNC_BODY,
                "{\"regionCode\":\"152999\",\"name\":\"测试区\",\"level\":2,\"parentCode\":\"152900\"}", "")),
                400, 2003);

        // 生效：没有带比对时的批次、批次不是数字、批次已经不是最新的、清单和字典一致
        assertRejected(client.post("/api/biz/admin/region-sync/apply", cookie, String.format(SYNC_BODY, entry, "")),
                400, 2002);
        assertRejected(client.post("/api/biz/admin/region-sync/apply", cookie,
                String.format(SYNC_BODY, entry, ",\"baseSyncId\":\"abc\"")), 400, 2003);
        assertRejected(client.post("/api/biz/admin/region-sync/apply", cookie,
                String.format(SYNC_BODY, entry, ",\"baseSyncId\":\"999\"")), 409, 3609);
        assertRejected(client.post("/api/biz/admin/region-sync/apply", cookie, String.format(SYNC_BODY,
                "{\"regionCode\":\"110000\",\"name\":\"北京市\",\"level\":\"province\"}",
                ",\"baseSyncId\":\"" + latest + "\"")), 409, 3610);

        assertThat(biz.queryForObject("SELECT COUNT(1) FROM md_region WHERE region_code >= '000000'", Integer.class))
                .isEqualTo(regionsBefore);
        assertThat(biz.queryForObject("SELECT sync_id FROM md_region_sync WHERE sync_seq >= 1 "
                + "ORDER BY sync_seq DESC LIMIT 1", Long.class)).isEqualTo(latest);
        assertThat(regionDirectory.find("152999")).isEmpty();
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).isEmpty();
    }

    // ---------------------------------------------------------------- 标准仓库

    @Test
    void 标准仓库_新增_查看_修改_停用_合并_一路走下来_留痕里的人是登录的人() {
        String cookie = client.login("op_master");

        // 新增：请求里夹带的操作人、企业、状态以外的字段不起作用
        JsonNode created = ok(client.post(WAREHOUSES, cookie, "{\"name\":\"" + MARK + " 甲库\",\"cityCode\":\"" + CITY
                + "\",\"address\":\"巴彦浩特镇测试路 88 号\",\"aliases\":[\"" + MARK + " 甲仓\"],"
                + "\"operatorName\":\"伪造的人\",\"userId\":\"1\",\"enterpriseId\":\"9200001\",\"warehouseCode\":\"X\"}"));
        String id = created.get("warehouseId").asText();
        assertThat(id).matches("[0-9]+");
        assertThat(created.get("warehouseCode").asText()).matches("WH-152900-\\d{3}");
        assertThat(created.get("name").asText()).isEqualTo(MARK + " 甲库");
        assertThat(created.get("provinceCode").asText()).isEqualTo("150000");
        assertThat(created.get("provinceName").asText()).isEqualTo("内蒙古自治区");
        assertThat(created.get("cityName").asText()).isEqualTo("阿拉善盟");
        assertThat(created.get("districtCode").isNull()).isTrue();
        assertThat(created.get("districtName").isNull()).isTrue();
        assertThat(created.get("regionName").asText()).isEqualTo("内蒙古自治区 · 阿拉善盟");
        assertThat(list(created.get("aliases"), JsonNode::asText)).containsExactly(MARK + " 甲仓");
        assertThat(created.get("aliasCount").asInt()).isEqualTo(1);
        assertThat(created.get("enterpriseCount").isNull()).isTrue();
        assertThat(created.get("status").asText()).isEqualTo("enabled");
        assertThat(created.get("suspectedDuplicate").asBoolean()).isFalse();
        assertThat(created.get("duplicateOfId").isNull()).isTrue();
        assertThat(created.get("mergedIntoId").isNull()).isTrue();
        assertThat(created.get("updatedAt").asText()).endsWith("+08:00");

        // D-20：销量、库存的地区口径按仓库所在地——别的任务调这个方法
        assertThat(warehouseDirectory.statRegionOf(Long.parseLong(id))).contains(new StatRegion("150000", CITY));
        assertThat(warehouseDirectory.matchByName(MARK + "甲仓", CITY)).hasSize(1);

        // 第二个：地址基本一样，标成疑似重复
        JsonNode second = ok(client.post(WAREHOUSES, cookie,
                createBody(MARK + " 乙库", CITY, "巴彦浩特镇测试路88号东门")));
        String secondId = second.get("warehouseId").asText();
        assertThat(second.get("suspectedDuplicate").asBoolean()).isTrue();
        assertThat(second.get("duplicateOfId").asText()).isEqualTo(id);

        // 同名：拒绝
        Reply conflict = client.post(WAREHOUSES, cookie, createBody(MARK + "甲仓", CITY, null));
        assertRejected(conflict, 409, 3603);
        assertThat(conflict.message()).contains(MARK + " 甲库");

        // 列表：按地区和关键字
        JsonNode page = ok(client.get(WAREHOUSES + "?regionCode=" + CITY + "&keyword="
                + AdminApiClient.encode(MARK) + "&pageSize=1", cookie));
        assertThat(page.get("items").size()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("warehouseId").asText()).isEqualTo(id);
        assertThat(page.get("keywordTruncated").asBoolean()).isFalse();
        String cursor = page.get("nextCursor").asText();
        JsonNode next = ok(client.get(WAREHOUSES + "?regionCode=" + CITY + "&keyword=" + AdminApiClient.encode(MARK)
                + "&pageSize=1&cursor=" + AdminApiClient.encode(cursor), cookie));
        assertThat(next.get("items").get(0).get("warehouseId").asText()).isEqualTo(secondId);
        assertThat(next.get("nextCursor").isNull()).isTrue();
        assertThat(list(ok(client.get(WAREHOUSES + "?regionCode=150000&suspectedOnly=true&keyword="
                + AdminApiClient.encode(MARK), cookie)).get("items"), node -> node.get("warehouseId").asText()))
                .containsExactly(secondId);

        // 修改：改名，旧名称留作别名
        JsonNode updated = ok(client.post(WAREHOUSES + "/" + id, cookie, "{\"name\":\"" + MARK + " 甲库（新）\","
                + "\"address\":\"巴彦浩特镇测试路 88 号\",\"aliases\":[\"" + MARK + " 甲仓\"],\"status\":\"enabled\"}"));
        assertThat(updated.get("name").asText()).isEqualTo(MARK + " 甲库（新）");
        assertThat(list(updated.get("aliases"), JsonNode::asText)).containsExactlyInAnyOrder(MARK + " 甲仓",
                MARK + " 甲库");
        assertThat(ok(client.get(WAREHOUSES + "/" + id, cookie)).get("name").asText()).isEqualTo(MARK + " 甲库（新）");

        // 合并的影响评估，再合并：乙库并到甲库
        JsonNode preview = ok(client.get(WAREHOUSES + "/" + secondId + "/merge-preview?targetId=" + id, cookie));
        assertThat(preview.get("source").get("warehouseId").asText()).isEqualTo(secondId);
        assertThat(preview.get("target").get("warehouseId").asText()).isEqualTo(id);
        assertThat(preview.get("aliasMoveCount").asInt()).isEqualTo(1);
        assertThat(preview.get("enterpriseCount").isNull()).isTrue();
        assertThat(preview.get("mappingCount").isNull()).isTrue();
        assertThat(preview.get("historyRowCount").isNull()).isTrue();
        JsonNode merged = ok(client.post(WAREHOUSES + "/" + secondId + "/merge", cookie,
                "{\"targetId\":\"" + id + "\"}"));
        assertThat(merged.get("warehouseId").asText()).isEqualTo(id);
        assertThat(list(merged.get("aliases"), JsonNode::asText)).contains(MARK + " 乙库");
        JsonNode gone = ok(client.get(WAREHOUSES + "/" + secondId, cookie));
        assertThat(gone.get("status").asText()).isEqualTo("merged");
        assertThat(gone.get("mergedIntoId").asText()).isEqualTo(id);
        assertThat(gone.get("suspectedDuplicate").asBoolean()).isFalse();
        assertThat(list(ok(client.get(WAREHOUSES + "?status=merged&regionCode=" + CITY, cookie)).get("items"),
                node -> node.get("warehouseId").asText())).contains(secondId);
        // 已合并是终态
        assertRejected(client.post(WAREHOUSES + "/" + secondId + "/merge", cookie, "{\"targetId\":\"" + id + "\"}"),
                409, 3605);
        assertRejected(client.post(WAREHOUSES + "/" + secondId, cookie, "{\"name\":\"" + MARK + " 乙库\","
                + "\"address\":\"\",\"aliases\":[],\"status\":\"enabled\"}"), 409, 3605);

        // 停用：别的内容原样交回去，只改状态
        JsonNode disabled = ok(client.post(WAREHOUSES + "/" + id, cookie, "{\"name\":\"" + MARK + " 甲库（新）\","
                + "\"address\":\"巴彦浩特镇测试路 88 号\",\"aliases\":" + merged.get("aliases")
                + ",\"status\":\"disabled\"}"));
        assertThat(disabled.get("status").asText()).isEqualTo("disabled");
        assertThat(warehouseDirectory.matchByName(MARK + " 甲库（新）", CITY)).isEmpty();
        assertThat(warehouseDirectory.statRegionOf(Long.parseLong(secondId))).contains(new StatRegion("150000", CITY));

        // 变更日志：最新的在前，操作人是登录的人，不是请求里夹带的
        JsonNode logs = ok(client.get("/api/biz/admin/region-change-logs?pageSize=100", cookie)).get("items");
        List<JsonNode> mine = list(logs, node -> node).stream()
                .filter(node -> node.get("objectId").asText().equals(id)
                        || node.get("objectId").asText().equals(secondId)).toList();
        assertThat(mine).extracting(node -> node.get("action").asText())
                .containsExactly("disable", "merge", "update", "create", "create");
        assertThat(mine).allSatisfy(node -> {
            assertThat(node.get("objectType").asText()).isEqualTo("warehouse");
            assertThat(node.get("operatorName").asText()).isNotBlank().isNotEqualTo("伪造的人");
            assertThat(node.get("occurredAt").asText()).endsWith("+08:00");
            assertThat(node.get("logId").asText()).matches("[0-9]+");
            assertThat(node.has("impact")).isTrue();
        });
        String operator = mine.get(0).get("operatorName").asText();
        assertThat(mine).allMatch(node -> node.get("operatorName").asText().equals(operator));
        Long operatorId = biz.queryForObject("SELECT updated_by FROM md_warehouse WHERE warehouse_id = ?", Long.class,
                Long.valueOf(id));
        assertThat(biz.queryForList("SELECT DISTINCT operator_id FROM md_region_change_log WHERE object_type = "
                + "'WAREHOUSE' AND object_id IN (?, ?)", Long.class, id, secondId)).containsExactly(operatorId);

        // 审计：五次成功的变更各有“开始”和“成功”，两次被拒绝的（同名、已合并再合并、已合并再修改在动手之前就拒绝，不留痕）
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.MASTER_DATA_CHANGE);
        assertThat(rows).filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS).hasSize(5);
        assertThat(rows).filteredOn(row -> row.outcome() == AuditOutcome.FAILURE).isEmpty();
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.event().objectType()).isEqualTo("WAREHOUSE");
            assertThat(row.actor().name()).isEqualTo("op_master");
            assertThat(row.actor().userId()).isEqualTo(operatorId);
            assertThat(row.text()).doesNotContain("伪造的人");
        });

        JsonNode summary = ok(client.get("/api/biz/admin/warehouse-summary", cookie));
        assertThat(summary.get("total").asInt()).isEqualTo(
                summary.get("enabledCount").asInt() + summary.get("disabledCount").asInt());
        assertThat(summary.get("disabledCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(summary.get("mergedCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(summary.get("aliasCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(summary.get("suspectedCount").isInt()).isTrue();
        assertThat(summary.get("mappingRate").isNull()).isTrue();
        assertThat(summary.get("pendingMappingCount").isNull()).isTrue();
    }

    @Test
    void 标准仓库_合并不允许的情况_各有明确的错误码() {
        String cookie = client.login("op_super");
        String a = ok(client.post(WAREHOUSES, cookie, createBody(MARK + " 丙库", CITY, null)))
                .get("warehouseId").asText();
        String other = ok(client.post(WAREHOUSES, cookie, createBody(MARK + " 丁库", OTHER_CITY, null)))
                .get("warehouseId").asText();
        String disabled = ok(client.post(WAREHOUSES, cookie, "{\"name\":\"" + MARK + " 戊库\",\"cityCode\":\"" + CITY
                + "\",\"status\":\"disabled\"}")).get("warehouseId").asText();

        assertRejected(client.post(WAREHOUSES + "/" + a + "/merge", cookie, "{\"targetId\":\"" + other + "\"}"),
                409, 3606);
        assertRejected(client.get(WAREHOUSES + "/" + a + "/merge-preview?targetId=" + other, cookie), 409, 3606);
        assertRejected(client.post(WAREHOUSES + "/" + a + "/merge", cookie, "{\"targetId\":\"" + disabled + "\"}"),
                409, 3607);
        assertRejected(client.post(WAREHOUSES + "/" + a + "/merge", cookie, "{\"targetId\":\"" + a + "\"}"),
                409, 3607);
        assertRejected(client.post(WAREHOUSES + "/" + a + "/merge", cookie, "{\"targetId\":\"404\"}"), 404, 3604);
        assertRejected(client.post(WAREHOUSES + "/404/merge", cookie, "{\"targetId\":\"" + a + "\"}"), 404, 3604);
        assertRejected(client.post(WAREHOUSES + "/" + a + "/merge", cookie, "{}"), 400, 2002);
        assertRejected(client.get(WAREHOUSES + "/" + a + "/merge-preview", cookie), 400, 2002);
        assertThat(ok(client.get(WAREHOUSES + "/" + a, cookie)).get("status").asText()).isEqualTo("enabled");
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE))
                .filteredOn(row -> row.outcome() == AuditOutcome.SUCCESS).hasSize(3);
    }

    @Test
    void 标准仓库_请求不对_是格式错误或不存在_什么都不写() {
        String cookie = client.login("op_master");

        assertRejected(client.post(WAREHOUSES, cookie, "{\"cityCode\":\"" + CITY + "\"}"), 400, 2002);
        assertRejected(client.post(WAREHOUSES, cookie, "{\"name\":\"" + MARK + " x\"}"), 400, 2002);
        assertRejected(client.post(WAREHOUSES, cookie, "{\"name\":\" \",\"cityCode\":\"" + CITY + "\"}"), 400, 2002);
        assertRejected(client.post(WAREHOUSES, cookie, "{\"name\":\"" + MARK + " x\",\"cityCode\":\"1529\"}"),
                400, 2003);
        assertRejected(client.post(WAREHOUSES, cookie, "{\"name\":\"" + MARK + "x".repeat(60) + "\",\"cityCode\":\""
                + CITY + "\"}"), 400, 2003);
        assertRejected(client.post(WAREHOUSES, cookie, "{\"name\":\"" + MARK + " x\",\"cityCode\":\"" + CITY
                + "\",\"status\":\"merged\"}"), 400, 2003);
        assertRejected(client.post(WAREHOUSES, cookie, "{\"name\":\"" + MARK + " x\",\"cityCode\":\"" + CITY
                + "\",\"status\":0}"), 400, 2003);
        assertRejected(client.post(WAREHOUSES, cookie, "{\"name\":\"" + MARK + " x\",\"cityCode\":\"" + CITY
                + "\",\"aliases\":[\"\"]}"), 400, 2002);
        assertRejected(client.post(WAREHOUSES, cookie, "not json"), 400, 2004);
        // 所在地区要选到启用的地级
        assertRejected(client.post(WAREHOUSES, cookie, createBody(MARK + " x", "150000", null)), 409, 3602);
        assertRejected(client.post(WAREHOUSES, cookie, createBody(MARK + " x", "999900", null)), 409, 3602);

        assertRejected(client.get(WAREHOUSES + "/404", cookie), 404, 3604);
        assertRejected(client.get(WAREHOUSES + "/abc", cookie), 404, 3604);
        assertRejected(client.post(WAREHOUSES + "/404", cookie,
                "{\"name\":\"x\",\"address\":\"\",\"aliases\":[],\"status\":\"enabled\"}"), 404, 3604);
        assertRejected(client.post(WAREHOUSES + "/404", cookie, "{\"name\":\"x\"}"), 400, 2002);

        assertRejected(client.get(WAREHOUSES + "?status=deleted", cookie), 400, 2003);
        assertRejected(client.get(WAREHOUSES + "?status=ENABLED", cookie), 400, 2003);
        assertRejected(client.get(WAREHOUSES + "?regionCode=abc", cookie), 400, 2003);
        assertRejected(client.get(WAREHOUSES + "?regionCode=999999", cookie), 404, 3601);
        assertRejected(client.get(WAREHOUSES + "?pageSize=0", cookie), 400, 2003);
        assertRejected(client.get(WAREHOUSES + "?suspectedOnly=maybe", cookie), 400, 2003);
        assertRejected(client.get(WAREHOUSES + "?cursor=not-a-cursor", cookie), 400, 2003);

        assertThat(testRows()).isZero();
        assertThat(audit.of(AuditAction.MASTER_DATA_CHANGE)).isEmpty();
    }
}
