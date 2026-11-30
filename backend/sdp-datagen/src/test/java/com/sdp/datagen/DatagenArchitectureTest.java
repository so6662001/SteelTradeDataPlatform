package com.sdp.datagen;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.testsupport.arch.SdpArchRules;
import com.tngtech.archunit.core.domain.JavaClasses;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 造数工具不是六个应用之一，没有哪个应用的架构测试会检查到它，所以它自己检查一遍：
 * 对所有模块都成立的规则（访问数据库的代码只在 persistence.库名 的包里、不依赖测试支持模块……），
 * 加上它自己的两条（只依赖 common、ports、masterdata、enterprise；没有人引用它）。
 * 这是守卫测试，不要删、不要跳过。
 */
class DatagenArchitectureTest {

    private static final SdpArchRules RULES = new SdpArchRules();

    private final JavaClasses classes = RULES.importProductionClasses();

    /** 防止规则在空集合上“全部通过”。 */
    @Test
    void 读入了造数工具和它依赖的库的代码() {
        for (String module : List.of("datagen", "datagen.persistence.biz", "common", "masterdata", "enterprise")) {
            String prefix = SdpArchRules.ROOT + "." + module;
            assertThat(classes.stream().filter(c -> c.getPackageName().startsWith(prefix)).count())
                    .as("没有读到 %s 下的类", prefix).isPositive();
        }
        assertThat(classes.stream().noneMatch(c -> c.getSource().map(s -> s.getUri().toString()).orElse("")
                .contains("/test-classes/"))).as("不应该读入测试代码").isTrue();
    }

    @TestFactory
    Stream<DynamicTest> 架构规则() {
        return RULES.moduleRules().stream()
                .map(rule -> DynamicTest.dynamicTest(rule.getDescription(), () -> rule.check(classes)));
    }

    /**
     * 架构规则看的是“有没有代码引用它”。这里再看一层：别的模块、六个应用的 pom 里根本不许出现 sdp-datagen，
     * 这样它的 jar 不会被打进任何一个应用的包里。
     */
    @Test
    void 别的模块和应用的pom里都没有引用造数工具() throws IOException {
        Path backend = Path.of("").toAbsolutePath();
        while (backend != null && !Files.exists(backend.resolve("mvnw"))) {
            backend = backend.getParent();
        }
        assertThat(backend).as("找不到 backend 目录").isNotNull();
        List<String> referencing = new ArrayList<>();
        int checked = 0;
        try (Stream<Path> modules = Files.list(backend)) {
            for (Path module : modules.sorted().toList()) {
                Path pom = module.resolve("pom.xml");
                if (!Files.exists(pom) || module.getFileName().toString().equals("sdp-datagen")) {
                    continue;
                }
                checked++;
                if (Files.readString(pom, StandardCharsets.UTF_8).contains("sdp-datagen")) {
                    referencing.add(module.getFileName().toString());
                }
            }
        }
        assertThat(checked).as("至少检查了六个应用和七个库模块").isGreaterThanOrEqualTo(13);
        assertThat(referencing).as("这些模块的 pom 里出现了 sdp-datagen").isEmpty();
        // 根 pom 里只有“有这么一个模块”这一处，没有把它放进统一的依赖版本表里
        String root = Files.readString(backend.resolve("pom.xml"), StandardCharsets.UTF_8);
        assertThat(root.split("sdp-datagen", -1).length - 1).as("根 pom 里 sdp-datagen 出现的次数").isEqualTo(1);
    }
}
