package com.sdp.testsupport.arch;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 每个应用继承一次，对这个应用类路径上的全部正式代码检查架构规则。
 *
 * <p>检查的是应用实际打包进去的东西，所以某个库模块里出现了这个应用不该碰的库的访问代码，
 * 这个应用的测试就会失败。这是守卫测试，不要删、不要跳过。
 */
public abstract class AbstractAppArchitectureTest {

    private static final SdpArchRules RULES = new SdpArchRules();

    private final SdpApp app;
    private final JavaClasses classes = RULES.importProductionClasses();

    protected AbstractAppArchitectureTest(SdpApp app) {
        this.app = app;
    }

    /** 防止规则在空集合上“全部通过”：确认读进来的确实有这个应用自己的类和公共库的类。 */
    @Test
    void 读入了这个应用和它依赖的库的代码() {
        String appPackage = SdpArchRules.ROOT + ".app." + app.packageSegment();
        assertThat(classes.stream().filter(c -> c.getPackageName().startsWith(appPackage)).count())
                .as("没有读到 %s 下的类", appPackage).isPositive();
        assertThat(classes.stream().filter(c -> c.getPackageName().startsWith(SdpArchRules.ROOT + ".common")).count())
                .as("没有读到公共库的类").isPositive();
        assertThat(classes.stream().noneMatch(c -> c.getSource().map(s -> s.getUri().toString()).orElse("")
                .contains("/test-classes/"))).as("不应该读入测试代码").isTrue();
    }

    @TestFactory
    Stream<DynamicTest> 架构规则() {
        List<ArchRule> rules = new ArrayList<>(RULES.moduleRules());
        rules.addAll(RULES.appRules(app));
        return rules.stream().map(rule -> DynamicTest.dynamicTest(rule.getDescription(), () -> rule.check(classes)));
    }
}
