package com.sdp.testsupport.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.testsupport.contract.ContractComparator.Difference;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ContextConfiguration;

/**
 * 有页面接口的应用各继承一次：把应用起起来，取它输出的接口文档（/v3/api-docs），
 * 和 contracts/openapi/应用名.yaml 比对，后端的实现要和契约一致（比什么见 {@link ContractComparator}）。
 * 这个应用还没有契约文件时，它也不能有 /api/ 下的接口。子类要放在应用的根包下。
 *
 * <p>这是守卫测试：不要删、不要跳过、不要加条件。没通过时，要么实现没有照契约做，要么契约该改而没有改；
 * 契约先行，先改契约（并在 frontend/ 下运行 pnpm gen:api），再改实现。
 *
 * <p>启动方式和 {@code AbstractAppSmokeTest} 完全一样，同一个模块里两个测试共用一个已经起好的应用。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.api-docs.enabled=true")
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
public abstract class AbstractContractConformanceTest {

    @Autowired
    private TestRestTemplate rest;

    private final String applicationName;

    protected AbstractContractConformanceTest(String applicationName) {
        this.applicationName = applicationName;
    }

    @Test
    void 后端的实现和接口契约一致() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/v3/api-docs", JsonNode.class);
        assertThat(response.getStatusCode().value()).as("接口文档 /v3/api-docs").isEqualTo(200);
        JsonNode actual = response.getBody();

        Optional<JsonNode> contract = ContractFiles.find(applicationName);
        List<Difference> differences = contract
                .map(c -> ContractComparator.compare(c, actual))
                .orElseGet(() -> ContractComparator.compareWithoutContract(actual));

        String file = "contracts/openapi/" + applicationName + ".yaml";
        String head = contract.isPresent()
                ? applicationName + " 的实现和契约 " + file + " 有 " + differences.size() + " 处不一致"
                : applicationName + " 还没有契约文件 " + file + "，却已经有 /api/ 下的接口（" + differences.size() + " 个）";
        assertThat(differences)
                .as(head + "。契约先行：先改契约，再改实现。\n"
                        + differences.stream().map(d -> "  - " + d).collect(Collectors.joining("\n")) + "\n")
                .isEmpty();
    }
}
