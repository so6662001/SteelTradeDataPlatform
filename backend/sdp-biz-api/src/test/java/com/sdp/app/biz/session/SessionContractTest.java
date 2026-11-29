package com.sdp.app.biz.session;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.app.biz.BizApiApplication;
import com.sdp.app.biz.session.StubLoginClient.Reply;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.yaml.snakeyaml.Yaml;

/**
 * 会话接口和契约（contracts/openapi/sdp-biz-api.yaml）逐项对照：地址、方法、operationId、字段名、必填、枚举值。
 * 契约改了而实现没跟上，或者实现多返回了契约里没有的字段，这里失败。
 */
@SpringBootTest(classes = BizApiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
@Import(InMemoryAuditConfig.class)
class SessionContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode contract;

    @LocalServerPort
    private int port;

    private StubLoginClient client;

    @BeforeAll
    static void readContract() throws IOException {
        try (Reader reader = Files.newBufferedReader(
                SdpTestEnv.get().repoRoot().resolve("contracts/openapi/sdp-biz-api.yaml"), StandardCharsets.UTF_8)) {
            contract = JSON.valueToTree(new Yaml().load(reader));
        }
    }

    @BeforeEach
    void setUp() {
        client = new StubLoginClient(port);
    }

    private static JsonNode schema(String name) {
        JsonNode schema = contract.at("/components/schemas/" + name);
        assertThat(schema.isMissingNode()).as("契约里的 %s", name).isFalse();
        return schema;
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static List<String> names(JsonNode object) {
        List<String> names = new ArrayList<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<String> components(Class<?> record) {
        return Arrays.stream(record.getRecordComponents()).map(RecordComponent::getName).toList();
    }

    private static List<String> jsonNames(Enum<?>[] values) {
        return Arrays.stream(values).map(value -> JSON.valueToTree(value).asText()).toList();
    }

    // ---------------------------------------------------------------- 类型和契约的结构一致

    @Test
    void 端和资格状态的取值和契约的枚举一样() {
        assertThat(jsonNames(PortalCode.values())).containsExactlyElementsOf(texts(schema("Portal").get("enum")));
        assertThat(jsonNames(QualStatus.values()))
                .containsExactlyElementsOf(texts(schema("QualStatus").get("enum")));
        for (QualStatus status : QualStatus.values()) {
            assertThat(status.code()).isEqualTo(JSON.valueToTree(status).asText());
        }
    }

    @Test
    void 会话的字段和契约一样_不多不少() {
        assertThat(components(SessionView.class)).containsExactlyElementsOf(names(schema("Session").get("properties")));
        assertThat(components(UpstreamContextView.class))
                .containsExactlyElementsOf(names(schema("UpstreamContext").get("properties")));
        assertThat(components(SwitchPortalRequest.class))
                .containsExactlyElementsOf(names(schema("SwitchPortalRequest").get("properties")));
        assertThat(texts(schema("SwitchPortalRequest").get("required"))).containsExactly("portal");
    }

    @Test
    void 契约里必填的字段_每种账号的会话里都有_可以没有的字段只在取得到时才有() {
        List<String> required = texts(schema("Session").get("required"));
        List<String> allowed = names(schema("Session").get("properties"));
        List<String> upstreamRequired = texts(schema("UpstreamContext").get("required"));

        for (String account : List.of("up_admin", "up3_admin", "dn_admin", "dn_readonly", "op_operator", "op_super",
                "op_conflict", "dual_admin", "dual_dn_data")) {
            Reply reply = client.get("/api/biz/session", client.login(account));
            assertThat(reply.status()).as(account).isEqualTo(200);
            assertThat(names(reply.body())).as(account)
                    .containsExactlyElementsOf(texts(schema("SessionResponse").get("required")));
            JsonNode data = reply.data();
            assertThat(names(data)).as(account).containsAll(required);
            assertThat(allowed).as(account).containsAll(names(data));
            assertThat(texts(schema("Portal").get("enum"))).contains(data.get("portal").asText())
                    .containsAll(texts(data.get("portals")));
            data.fields().forEachRemaining(field -> assertThat(field.getValue().isNull())
                    .as("%s 的 %s 不应该是 null，取不到就不返回", account, field.getKey()).isFalse());
            if (data.has("upstream")) {
                assertThat(names(data.get("upstream"))).containsExactlyElementsOf(upstreamRequired);
                assertThat(texts(schema("QualStatus").get("enum")))
                        .contains(data.get("upstream").get("qualStatus").asText());
            }
            assertThat(data.has("unreadCount")).as("未读消息数现在取不到，不返回").isFalse();
        }
    }

    @Test
    void 出错时的响应和契约的ErrorResponse一样() {
        Reply reply = client.get("/api/biz/session", null);
        assertThat(reply.status()).isEqualTo(401);
        assertThat(names(reply.body())).containsAll(texts(schema("ErrorResponse").get("required")));
        assertThat(names(schema("ErrorResponse").get("properties"))).containsAll(names(reply.body()));
        assertThat(reply.body().get("data").isNull()).isTrue();
    }

    // ---------------------------------------------------------------- 实现输出的接口文档

    @Test
    void 实现的地址_方法_operationId和契约一样() {
        JsonNode docs = client.get("/v3/api-docs", null).body();
        Map<String, String> operations = Map.of("/api/biz/session", "get", "/api/biz/session/switch-portal", "post");

        operations.forEach((path, method) -> {
            JsonNode expected = contract.get("paths").get(path).get(method);
            JsonNode actual = docs.get("paths").get(path);
            assertThat(actual).as("接口文档里的 %s", path).isNotNull();
            assertThat(names(actual)).as("%s 支持的方法", path).containsExactly(method);
            assertThat(actual.get(method).get("operationId").asText()).isEqualTo(expected.get("operationId").asText());
            assertThat(texts(actual.get(method).get("tags"))).isEqualTo(texts(expected.get("tags")));
        });
    }

    @Test
    void 接口文档里的必填字段_枚举_类型和契约一样() {
        JsonNode schemas = client.get("/v3/api-docs", null).body().at("/components/schemas");
        Map<String, String> pairs = Map.of("SessionView", "Session", "UpstreamContextView", "UpstreamContext",
                "SwitchPortalRequest", "SwitchPortalRequest");

        pairs.forEach((implemented, inContract) -> {
            JsonNode actual = schemas.get(implemented);
            JsonNode expected = schema(inContract);
            assertThat(actual).as("接口文档里的 %s", implemented).isNotNull();
            assertThat(names(actual.get("properties"))).as("%s 的字段", implemented)
                    .containsExactlyElementsOf(names(expected.get("properties")));
            assertThat(texts(actual.get("required"))).as("%s 的必填字段", implemented)
                    .containsExactlyInAnyOrderElementsOf(texts(expected.get("required")));
        });
        assertThat(texts(schemas.at("/SessionView/properties/portal/enum")))
                .containsExactlyElementsOf(texts(schema("Portal").get("enum")));
        assertThat(texts(schemas.at("/SessionView/properties/portals/items/enum")))
                .containsExactlyElementsOf(texts(schema("Portal").get("enum")));
        assertThat(texts(schemas.at("/SwitchPortalRequest/properties/portal/enum")))
                .containsExactlyElementsOf(texts(schema("Portal").get("enum")));
        assertThat(texts(schemas.at("/UpstreamContextView/properties/qualStatus/enum")))
                .containsExactlyElementsOf(texts(schema("QualStatus").get("enum")));
        assertThat(schemas.at("/SessionView/properties/unreadCount/format").asText())
                .isEqualTo(schema("Session").at("/properties/unreadCount/format").asText());
        assertThat(schemas.at("/SessionView/properties/roles/items/type").asText()).isEqualTo("string");
        assertThat(schemas.at("/UpstreamContextView/properties/hasSteelQual/type").asText()).isEqualTo("boolean");
    }

    @Test
    void 实现的页面接口都在契约里() {
        JsonNode docs = client.get("/v3/api-docs", null).body();
        List<String> implemented = names(docs.get("paths")).stream().filter(path -> path.startsWith("/api/")).toList();
        assertThat(names(contract.get("paths"))).containsAll(implemented);
    }

    @Test
    void 替身的地址不进接口文档_登录态这个参数也不进() {
        String docs = client.get("/v3/api-docs", null).raw().body();
        assertThat(docs).doesNotContain("/stub").doesNotContain("LoginSession").doesNotContain("whoami");
        JsonNode parsed = client.get("/v3/api-docs", null).body();
        assertThat(parsed.at("/paths/~1api~1biz~1session/get/parameters").isMissingNode()).isTrue();
        assertThat(parsed.at("/paths/~1api~1biz~1session~1switch-portal/post/parameters").isMissingNode()).isTrue();
    }
}
