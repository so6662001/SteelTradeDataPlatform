package com.sdp.app.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.testsupport.contract.ContractComparator;
import com.sdp.testsupport.contract.ContractComparator.Difference;
import com.sdp.testsupport.contract.ContractFiles;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ContextConfiguration;

/**
 * 开放接口的实现和契约 contracts/open/sdp-open-gateway.yaml 一致：契约里的每个地址后端都有，
 * 后端 /openapi/ 下的每个地址契约里都有；请求头、请求体、成功响应逐项比（用页面接口同一个比对器）。
 *
 * <p>这是守卫测试：不要删、不要跳过、不要加条件。没通过时先改契约，再改实现。
 * 启动方式和冒烟测试一样，共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
class GatewayOpenContractTest {

    private static final String CONTRACT = "contracts/open/sdp-open-gateway.yaml";
    private static final List<String> METHODS = List.of("get", "post", "put", "patch", "delete");

    @Autowired
    private TestRestTemplate rest;

    @Test
    void 开放接口的实现和契约一致() {
        JsonNode actual = apiDocs();
        JsonNode contract = ContractFiles.read(GatewayRepoFiles.root().resolve(CONTRACT));

        List<Difference> differences = ContractComparator.compare(contract, actual);
        assertThat(differences)
                .as("实现和契约 " + CONTRACT + " 不一致。契约先行：先改契约，再改实现。\n"
                        + differences.stream().map(d -> "  - " + d).collect(Collectors.joining("\n")) + "\n")
                .isEmpty();

        TreeSet<String> wanted = operations(contract);
        TreeSet<String> present = operations(actual);
        assertThat(wanted).as("契约里的开放接口").contains("GET /openapi/v1/ping");
        assertThat(present).as("后端 /openapi/ 下的接口应该和契约里的一样多").isEqualTo(wanted);
    }

    @Test
    void 开放接口的结构名都以Open开头_不和页面接口的结构重名() {
        JsonNode contract = ContractFiles.read(GatewayRepoFiles.root().resolve(CONTRACT));
        List<String> names = new ArrayList<>();
        contract.path("components").path("schemas").fieldNames().forEachRemaining(names::add);
        assertThat(names).isNotEmpty().allMatch(name -> name.startsWith("Open"));

        List<String> operationIds = new ArrayList<>();
        for (JsonNode path : contract.path("paths")) {
            for (String method : METHODS) {
                if (path.has(method)) {
                    operationIds.add(path.get(method).path("operationId").asText());
                }
            }
        }
        assertThat(operationIds).isNotEmpty().allMatch(id -> id.startsWith("open")).doesNotHaveDuplicates();
    }

    private JsonNode apiDocs() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/v3/api-docs", JsonNode.class);
        assertThat(response.getStatusCode().value()).as("接口文档 /v3/api-docs").isEqualTo(200);
        return response.getBody();
    }

    /** 文档里 /openapi/ 下的全部操作，写成“方法 地址”。 */
    private static TreeSet<String> operations(JsonNode doc) {
        TreeSet<String> out = new TreeSet<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = doc.path("paths").fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> path = it.next();
            if (!path.getKey().startsWith("/openapi/")) {
                continue;
            }
            for (String method : METHODS) {
                if (path.getValue().has(method)) {
                    out.add(method.toUpperCase() + " " + path.getKey());
                }
            }
        }
        return out;
    }
}
