package com.sdp.testsupport.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sdp.testsupport.contract.ContractComparator.Difference;
import com.sdp.testsupport.contract.ContractComparator.Kind;
import com.sdp.testsupport.contract.fixtureapp.ContractFixtureApp;
import com.sdp.testsupport.env.SdpTestEnv;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 比对器的自证。“后端”这一边不是手写的 JSON，而是把夹具应用（{@link ContractFixtureApp}）真的起起来，
 * 取 springdoc 实际输出的接口文档；“契约”这一边是 contracts/fixtures/sdp-fixture-api.yaml。
 * 先证明一致的时候不误报，再逐个做出不一致的情况（改后端输出的那棵树，等于后端没有照契约实现），
 * 每一种都要正好报出预期的那一处。
 *
 * <p>各应用共用的默认配置不让 /stub/ 下的地址进接口文档（sdp-defaults.properties 的 springdoc.paths-to-exclude）。
 * 这里特意把这一项改回只排除 /error，让夹具应用 /stub/ 下的那个地址出现在接口文档里：
 * 要证明的是“就算接口文档里有 /stub/ 下的地址，比对器也不拿它和契约比”，不能靠默认配置碰巧把它排除掉。
 */
@SpringBootTest(classes = ContractFixtureApp.class,
        properties = {"springdoc.api-docs.enabled=true", "springdoc.paths-to-exclude=/error"})
@AutoConfigureMockMvc
class ContractComparatorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ORDERS = "/api/fixture/orders";
    private static final String ORDER = "/api/fixture/orders/{orderId}";

    @Autowired
    private MockMvc mvc;

    private JsonNode contract;
    private ObjectNode actual;

    @BeforeEach
    void load() throws Exception {
        contract = ContractFiles.read(SdpTestEnv.get().repoRoot().resolve("contracts/fixtures/sdp-fixture-api.yaml"));
        String body = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        actual = (ObjectNode) MAPPER.readTree(body);
    }

    // ------------------------------------------------------------ 一致的时候不误报

    @Test
    void 夹具应用照契约实现_和springdoc的真实输出比对_没有差异() {
        assertThat(actual.path("openapi").asText()).startsWith("3.");
        assertThat(actual.path("paths").size()).as("夹具应用的 5 个地址加一个 /stub/ 下的").isEqualTo(5);
        assertThat(actual.path("paths").has("/stub/fixture/login")).as("/stub/ 下的地址在接口文档里，但不参加比对").isTrue();

        assertThat(ContractComparator.compare(contract, actual)).isEmpty();
    }

    @Test
    void 两边写法不同但意思一样_不算差异() {
        // schema 换个名字
        ObjectNode schemas = schemas(actual);
        schemas.set("OrderView", schemas.remove("Order"));
        replaceText(actual, "#/components/schemas/Order", "#/components/schemas/OrderView");
        // “可以是 null”换成 OpenAPI 3.0 的写法
        ObjectNode amount = (ObjectNode) schemas.path("OrderView").path("properties").path("amount");
        amount.put("type", "number").put("nullable", true);
        // “可以是 null”换成 oneOf 的写法
        ObjectNode band = (ObjectNode) schemas.path("StatRow").path("properties").path("contribBand");
        band.removeAll().putArray("oneOf").add(MAPPER.createObjectNode().put("type", "string"))
                .add(MAPPER.createObjectNode().put("type", "null"));
        // 引用外面套一层 allOf，再加说明文字、长度限制、别的出错响应
        ObjectNode items = (ObjectNode) schemas.path("OrderPage").path("properties").path("items").path("items");
        String ref = items.remove("$ref").asText();
        items.put("description", "一行订单").putArray("allOf").add(MAPPER.createObjectNode().put("$ref", ref));
        ((ObjectNode) actual.path("paths").path(ORDERS).path("get").path("responses")).set("500", MAPPER.createObjectNode());

        assertThat(ContractComparator.compare(contract, actual)).isEmpty();
    }

    // ------------------------------------------------------------ 接口多了、少了

    @Test
    void 后端多一个接口_报出来() {
        ((ObjectNode) actual.path("paths")).putObject("/api/fixture/orders/export").putObject("get");
        ((ObjectNode) actual.path("paths").path(ORDER)).putObject("delete");

        assertDifferences(
                new Difference(Kind.NOT_IN_CONTRACT, "DELETE /api/fixture/orders/{orderId}", ""),
                new Difference(Kind.NOT_IN_CONTRACT, "GET /api/fixture/orders/export", ""));
    }

    @Test
    void 后端少一个接口_报出来() {
        ((ObjectNode) actual.path("paths")).remove("/api/fixture/stats");
        ((ObjectNode) actual.path("paths").path(ORDERS)).remove("post");

        assertDifferences(
                new Difference(Kind.NOT_IMPLEMENTED, "POST /api/fixture/orders", ""),
                new Difference(Kind.NOT_IMPLEMENTED, "GET /api/fixture/stats", ""));
    }

    @Test
    void 不在api下的地址不看_stub和管理端点都不进契约() {
        ((ObjectNode) actual.path("paths")).putObject("/stub/identity/login").putObject("get");
        ((ObjectNode) actual.path("paths")).putObject("/actuator/health").putObject("get");

        assertThat(ContractComparator.compare(contract, actual)).isEmpty();
    }

    @Test
    void 应用没有契约文件时_后端也不能有api下的接口() {
        assertThat(ContractComparator.compareWithoutContract(actual))
                .extracting(Difference::kind).containsOnly(Kind.NOT_IN_CONTRACT).hasSize(5);
        assertThat(ContractComparator.compareWithoutContract(actual)).extracting(Difference::where)
                .contains("GET /api/fixture/orders", "POST /api/fixture/orders/{orderId}/cancel")
                .noneMatch(where -> where.contains("/stub/"));

        ObjectNode onlyOthers = MAPPER.createObjectNode();
        onlyOthers.putObject("paths").putObject("/stub/identity/login").putObject("get");
        assertThat(ContractComparator.compareWithoutContract(onlyOthers)).isEmpty();
        assertThat(ContractComparator.compareWithoutContract(MAPPER.createObjectNode())).isEmpty();
    }

    // ------------------------------------------------------------ 返回的内容

    @Test
    void 字段类型不同_报出来() {
        mutateSchema("Order", order -> ((ObjectNode) order.path("properties").path("orderId")).put("type", "integer").put("format", "int64"));

        assertDifferences(inEveryOrder(Kind.TYPE, "orderId", "契约：string；后端：integer（int64）"));
    }

    @Test
    void 契约写了format而后端不同_报出来() {
        mutateSchema("Stats", stats -> ((ObjectNode) stats.path("properties").path("dataDate")).put("format", "date-time"));

        assertDifferences(
                new Difference(Kind.TYPE, "GET /api/fixture/stats 响应 200 data.dataDate", "契约：string（date）；后端：string（date-time）"));
    }

    @Test
    void 少一个必填字段_报出来() {
        mutateSchema("Order", order -> {
            ((ObjectNode) order.path("properties")).remove("createdAt");
            removeText((ArrayNode) order.path("required"), "createdAt");
        });

        assertDifferences(inEveryOrder(Kind.FIELD_MISSING, "createdAt", "契约里它是必填的"));
    }

    @Test
    void 多返回一个字段_报出来() {
        mutateSchema("Order", order -> ((ObjectNode) order.path("properties")).putObject("enterpriseName").put("type", "string"));

        assertDifferences(inEveryOrder(Kind.FIELD_EXTRA, "enterpriseName", ""));
    }

    @Test
    void 必填与否不同_报出来() {
        mutateSchema("Order", order -> removeText((ArrayNode) order.path("required"), "status"));
        mutateSchema("Order", order -> ((ArrayNode) order.path("required")).add("remark"));

        assertDifferences(
                new Difference(Kind.REQUIRED, "GET /api/fixture/orders 响应 200 data.items[].status", "契约：必填；后端：选填"),
                new Difference(Kind.REQUIRED, "POST /api/fixture/orders 响应 200 data.status", "契约：必填；后端：选填"),
                new Difference(Kind.REQUIRED, "GET /api/fixture/orders/{orderId} 响应 200 data.status", "契约：必填；后端：选填"),
                new Difference(Kind.REQUIRED, "GET /api/fixture/orders 响应 200 data.items[].remark", "契约：选填；后端：必填"),
                new Difference(Kind.REQUIRED, "POST /api/fixture/orders 响应 200 data.remark", "契约：选填；后端：必填"),
                new Difference(Kind.REQUIRED, "GET /api/fixture/orders/{orderId} 响应 200 data.remark", "契约：选填；后端：必填"));
    }

    @Test
    void 能不能是null不同_报出来() {
        mutateSchema("StatRow", row -> ((ObjectNode) row.path("properties").path("quantity")).put("type", "number"));
        mutateSchema("Stats", stats -> ((ObjectNode) stats.path("properties").path("dataDate")).put("nullable", true));

        assertDifferences(
                new Difference(Kind.NULLABLE, "GET /api/fixture/stats 响应 200 data.dataDate", "契约：不能是 null；后端：可以是 null"),
                new Difference(Kind.NULLABLE, "GET /api/fixture/stats 响应 200 data.rows[].quantity", "契约：可以是 null；后端：不能是 null"));
    }

    @Test
    void 枚举的取值不同_报出来() {
        mutateSchema("Order", order -> ((ArrayNode) order.path("properties").path("status").path("enum")).add("refunded"));

        assertDifferences(inEveryOrder(Kind.ENUM, "status", "契约：[canceled, paid, pending]；后端：[canceled, paid, pending, refunded]"));
    }

    @Test
    void 键不固定的对象和固定字段的对象不同_值的类型不同_报出来() {
        mutateSchema("Stats", stats -> ((ObjectNode) stats.path("properties").path("units").path("additionalProperties")).put("type", "integer"));
        assertDifferences(
                new Difference(Kind.TYPE, "GET /api/fixture/stats 响应 200 data.units.*", "契约：string；后端：integer"));

        mutateSchema("Stats", stats -> ((ObjectNode) stats.path("properties").path("units")).remove("additionalProperties"));
        assertDifferences(
                new Difference(Kind.TYPE, "GET /api/fixture/stats 响应 200 data.units",
                        "契约：键不固定的对象（additionalProperties）；后端：固定字段的对象"));
    }

    @Test
    void 契约说没有返回内容而后端有_报出来() {
        ((ObjectNode) schemas(actual).path("ApiResponseVoid").path("properties")).putObject("data").put("type", "string");

        assertDifferences(
                new Difference(Kind.TYPE, "POST /api/fixture/orders/{orderId}/cancel 响应 200 data", "契约：没有内容（null）；后端：string"));
    }

    @Test
    void 后端的返回不是统一结构_报出来() {
        ObjectNode ok = (ObjectNode) actual.path("paths").path(ORDER).path("get").path("responses").path("200")
                .path("content").path("application/json");
        ok.putObject("schema").put("$ref", "#/components/schemas/Order");

        assertDifferences(
                new Difference(Kind.ENVELOPE, "GET /api/fixture/orders/{orderId} 响应 200", "缺少 code、message、requestId、data；控制器要返回 ApiResponse"));
    }

    @Test
    void 成功时的状态码不同_报出来() {
        ObjectNode responses = (ObjectNode) actual.path("paths").path(ORDERS).path("post").path("responses");
        responses.set("201", responses.remove("200"));

        assertDifferences(new Difference(Kind.SUCCESS_STATUS, "POST /api/fixture/orders", "契约：[200]；后端：[201]"));
    }

    // ------------------------------------------------------------ 参数和请求体

    @Test
    void 参数多了_少了_类型不同_必填与否不同_报出来() {
        ArrayNode parameters = (ArrayNode) actual.path("paths").path(ORDERS).path("get").path("parameters");
        for (int i = parameters.size() - 1; i >= 0; i--) {
            ObjectNode parameter = (ObjectNode) parameters.get(i);
            switch (parameter.path("name").asText()) {
                case "keyword" -> parameters.remove(i);
                case "page" -> ((ObjectNode) parameter.path("schema")).put("type", "string").remove("format");
                case "dateTo" -> parameter.put("required", false);
                default -> { }
            }
        }
        parameters.addObject().put("name", "enterpriseId").put("in", "query").put("required", false)
                .putObject("schema").put("type", "string");
        parameters.addObject().put("name", "X-Trace").put("in", "header").putObject("schema").put("type", "string");

        assertDifferences(
                new Difference(Kind.PARAMETER_MISSING, "GET /api/fixture/orders 参数 keyword（query）", ""),
                new Difference(Kind.REQUIRED, "GET /api/fixture/orders 参数 dateTo（query）", "契约：必填；后端：选填"),
                new Difference(Kind.TYPE, "GET /api/fixture/orders 参数 page（query）", "契约：integer（int32）；后端：string"),
                new Difference(Kind.PARAMETER_EXTRA, "GET /api/fixture/orders 参数 enterpriseId（query）", ""),
                new Difference(Kind.PARAMETER_EXTRA, "GET /api/fixture/orders 参数 X-Trace（header）", ""));
    }

    @Test
    void 路径参数换了位置_数组参数的元素类型不同_报出来() {
        ObjectNode orderId = (ObjectNode) actual.path("paths").path(ORDER).path("get").path("parameters").get(0);
        orderId.put("in", "query");
        ObjectNode regions = (ObjectNode) actual.path("paths").path("/api/fixture/stats").path("get").path("parameters").get(1);
        ((ObjectNode) regions.path("schema").path("items")).put("type", "integer");

        assertDifferences(
                new Difference(Kind.PARAMETER_MISSING, "GET /api/fixture/orders/{orderId} 参数 orderId（path）", ""),
                new Difference(Kind.PARAMETER_EXTRA, "GET /api/fixture/orders/{orderId} 参数 orderId（query）", ""),
                new Difference(Kind.TYPE, "GET /api/fixture/stats 参数 regions（query）[]", "契约：string；后端：integer"));
    }

    @Test
    void 请求体没有了_多出来了_字段对不上_报出来() {
        mutateSchema("OrderSubmit", submit -> {
            ((ObjectNode) submit.path("properties")).remove("remark");
            ((ObjectNode) submit.path("properties")).putObject("enterpriseId").put("type", "string");
            removeText((ArrayNode) submit.path("required"), "lines");
        });
        ((ObjectNode) actual.path("paths").path("/api/fixture/orders/{orderId}/cancel").path("post"))
                .putObject("requestBody").put("required", true);

        assertDifferences(
                new Difference(Kind.REQUIRED, "POST /api/fixture/orders 请求体.lines", "契约：必填；后端：选填"),
                new Difference(Kind.FIELD_MISSING, "POST /api/fixture/orders 请求体.remark", "契约里它是选填的"),
                new Difference(Kind.FIELD_EXTRA, "POST /api/fixture/orders 请求体.enterpriseId", ""),
                new Difference(Kind.REQUEST_BODY, "POST /api/fixture/orders/{orderId}/cancel 请求体", "契约：没有请求体；后端：有请求体"));

        ((ObjectNode) actual.path("paths").path(ORDERS).path("post")).remove("requestBody");
        assertThat(ContractComparator.compare(contract, actual))
                .contains(new Difference(Kind.REQUEST_BODY, "POST /api/fixture/orders 请求体", "契约：有请求体；后端：没有请求体"));
    }

    @Test
    void 请求体可有可无和必须有不同_报出来() {
        ((ObjectNode) actual.path("paths").path(ORDERS).path("post").path("requestBody")).put("required", false);

        assertDifferences(new Difference(Kind.REQUIRED, "POST /api/fixture/orders 请求体", "契约：必填；后端：选填"));
    }

    // ------------------------------------------------------------ 读不懂的写法

    @Test
    void 读不懂的写法报出来_不当成一致() {
        mutateSchema("Stats", stats -> {
            ObjectNode rows = (ObjectNode) stats.path("properties").path("rows").path("items");
            rows.removeAll().putArray("oneOf").add(MAPPER.createObjectNode().put("type", "string"))
                    .add(MAPPER.createObjectNode().put("type", "integer"));
            ((ObjectNode) stats.path("properties").path("dataDate")).removeAll().put("$ref", "#/components/schemas/NoSuch");
        });

        assertThat(ContractComparator.compare(contract, actual)).extracting(Difference::kind, Difference::where).containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple(Kind.UNSUPPORTED, "GET /api/fixture/stats 响应 200 data.rows[]"),
                org.assertj.core.groups.Tuple.tuple(Kind.UNSUPPORTED, "GET /api/fixture/stats 响应 200 data.dataDate"));
    }

    @Test
    void 自己引用自己的结构_比对能结束() {
        ObjectNode both = MAPPER.createObjectNode();
        both.putObject("paths").putObject("/api/fixture/tree").putObject("get").putObject("responses").putObject("200")
                .putObject("content").putObject("application/json").putObject("schema").put("$ref", "#/components/schemas/TreeResponse");
        ObjectNode schemas = both.putObject("components").putObject("schemas");
        ObjectNode envelope = schemas.putObject("TreeResponse").put("type", "object").putObject("properties");
        envelope.putObject("code").put("type", "integer");
        envelope.putObject("message").put("type", "string");
        envelope.putObject("requestId").put("type", "string");
        envelope.putObject("data").put("$ref", "#/components/schemas/Node");
        ObjectNode node = schemas.putObject("Node").put("type", "object").putObject("properties");
        node.putObject("name").put("type", "string");
        node.putObject("children").put("type", "array").putObject("items").put("$ref", "#/components/schemas/Node");

        assertThat(ContractComparator.compare(both, both.deepCopy())).isEmpty();

        ObjectNode other = both.deepCopy();
        ((ObjectNode) other.path("components").path("schemas").path("Node").path("properties").path("name")).put("type", "integer");
        assertThat(ContractComparator.compare(both, other)).containsExactly(
                new Difference(Kind.TYPE, "GET /api/fixture/tree 响应 200 data.name", "契约：string；后端：integer"));
    }

    // ------------------------------------------------------------ 读契约文件

    @Test
    void 契约文件按YAML读出来和接口文档是同样的树() {
        assertThat(contract.path("openapi").asText()).isEqualTo("3.1.0");
        assertThat(contract.path("info").path("title").asText()).isEqualTo("sdp-fixture-api");
        JsonNode amount = contract.path("components").path("schemas").path("FixtureOrder").path("properties").path("amount");
        assertThat(amount.path("type").isArray()).isTrue();
        assertThat(amount.path("type").get(1).asText()).as("加了引号的 'null' 是字符串，不是空值").isEqualTo("null");
        assertThat(contract.path("paths").path(ORDERS).path("get").path("responses").has("200")).isTrue();
        assertThat(contract.path("paths").path(ORDERS).path("get").path("parameters").get(4).path("required").isBoolean()).isTrue();
    }

    @Test
    void 正式契约的位置_没有契约文件的应用读出来是空() {
        assertThat(ContractFiles.pathOf("sdp-biz-api")).isEqualTo(SdpTestEnv.get().repoRoot().resolve("contracts/openapi/sdp-biz-api.yaml"));
        assertThat(ContractFiles.find("sdp-biz-api")).as("会话接口的契约已经有了").isPresent();
        assertThat(ContractFiles.find("sdp-no-such-app")).isEmpty();
    }

    // ------------------------------------------------------------ 工具

    private void assertDifferences(Difference... expected) {
        assertThat(ContractComparator.compare(contract, actual)).containsExactlyInAnyOrder(expected);
    }

    /** 订单这个结构有三个操作在返回，改了它，三个操作各报一处。 */
    private static Difference[] inEveryOrder(Kind kind, String field, String detail) {
        return new Difference[] {
                new Difference(kind, "GET /api/fixture/orders 响应 200 data.items[]." + field, detail),
                new Difference(kind, "POST /api/fixture/orders 响应 200 data." + field, detail),
                new Difference(kind, "GET /api/fixture/orders/{orderId} 响应 200 data." + field, detail)};
    }

    private static ObjectNode schemas(JsonNode doc) {
        return (ObjectNode) doc.path("components").path("schemas");
    }

    private void mutateSchema(String name, Consumer<ObjectNode> change) {
        JsonNode schema = schemas(actual).get(name);
        assertThat(schema).as("夹具应用的接口文档里有 " + name).isNotNull();
        change.accept((ObjectNode) schema);
    }

    private static void removeText(ArrayNode array, String text) {
        for (int i = array.size() - 1; i >= 0; i--) {
            if (text.equals(array.get(i).asText())) {
                array.remove(i);
            }
        }
    }

    /** 把整棵树里等于 from 的文本值都换成 to。 */
    private static void replaceText(JsonNode node, String from, String to) {
        if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            List<String> names = new java.util.ArrayList<>();
            object.fieldNames().forEachRemaining(names::add);
            for (String name : names) {
                JsonNode child = object.get(name);
                if (child.isTextual() && child.asText().equals(from)) {
                    object.put(name, to);
                } else {
                    replaceText(child, from, to);
                }
            }
        } else if (node.isArray()) {
            node.forEach(child -> replaceText(child, from, to));
        }
    }
}
