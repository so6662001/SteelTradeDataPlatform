package com.sdp.testsupport.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * 读接口契约文件。正式契约在仓库的 contracts/openapi/ 下，一个应用一个文件，文件名就是应用名。
 */
public final class ContractFiles {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ContractFiles() {
    }

    /** 某个应用的契约文件应该在哪。 */
    public static Path pathOf(String applicationName) {
        return SdpTestEnv.get().repoRoot().resolve("contracts/openapi").resolve(applicationName + ".yaml");
    }

    /** 读某个应用的契约。这个应用还没有契约文件时返回空。 */
    public static Optional<JsonNode> find(String applicationName) {
        Path file = pathOf(applicationName);
        return Files.isRegularFile(file) ? Optional.of(read(file)) : Optional.empty();
    }

    /** 读一份契约文件。 */
    public static JsonNode read(Path file) {
        try {
            return parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("读不了契约文件 " + file, e);
        }
    }

    /** 把 YAML 文本解析成和接口文档（JSON）同样的树。 */
    public static JsonNode parse(String yaml) {
        Object tree = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        return MAPPER.valueToTree(tree);
    }
}
