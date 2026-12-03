package com.sdp.testsupport.arch;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 证明架构规则真的拦得住：拿一组故意违规的类（fixture.bad）去检查，每条规则都要报出预期的那个类；
 * 再拿一组守规矩的类（fixture.good）去检查，不能误报。
 */
class SdpArchRulesTest {

    private static final String GOOD_ROOT = "com.sdp.testsupport.fixture.good";
    private static final String BAD_ROOT = "com.sdp.testsupport.fixture.bad";

    /** 规则描述 -> 应该被报出来的类。新加规则时要在这里补一个违规的例子，否则这个测试会失败。 */
    private static final Map<String, List<String>> EXPECTED = new LinkedHashMap<>();

    static {
        EXPECTED.put("模块依赖方向：common 不依赖其他模块", List.of("CommonUsesPorts"));
        EXPECTED.put("模块依赖方向：disclosure 不依赖其他模块", List.of("DisclosureUsesCommon"));
        EXPECTED.put("模块依赖方向：ports 只能依赖 common", List.of("PortUsesMasterdata"));
        EXPECTED.put("模块依赖方向：masterdata 只能依赖 common、ports",
                List.of("MasterdataUsesEngine", "MasterdataUsesAudit"));
        EXPECTED.put("模块依赖方向：engine 只能依赖 common、ports、masterdata、disclosure", List.of("EngineUsesDetail"));
        EXPECTED.put("模块依赖方向：detail 只能依赖 common", List.of("DetailUsesPorts"));
        EXPECTED.put("模块依赖方向：audit 只能依赖 common", List.of("AuditUsesPorts"));
        EXPECTED.put("模块依赖方向：库模块不依赖应用", List.of("EngineUsesApp"));
        EXPECTED.put("模块依赖方向：应用之间互不依赖", List.of("UpstreamUsesBizApp"));
        EXPECTED.put("披露判定内核是纯函数：不依赖 Spring、不依赖数据库",
                List.of("DisclosureUsesSpring", "DisclosureUsesJdbc"));
        EXPECTED.put("正式代码不依赖测试支持模块", List.of("ProdUsesTestSupport"));
        EXPECTED.put("访问数据库的代码只能放在 persistence.库名 的包里（数据源配置放 common.datasource）",
                List.of("JdbcOutsidePersistence", "JdbcTemplateOutsidePersistence"));
        EXPECTED.put("persistence 包的下一级必须是库名（biz、audit、detail、pool、fact），不能含糊",
                List.of("VaguePersistence", "UnknownDatabase"));
        EXPECTED.put("事实库的访问代码只能在聚合引擎模块里", List.of("FactOutsideEngine"));
        EXPECTED.put("事实库只有聚合引擎模块能访问，其他模块只能调引擎对外的接口",
                List.of("UpstreamUsesFactDirectly", "BizUsesFact"));
        EXPECTED.put("审计库的访问代码只能在审计模块里", List.of("AuditDaoOutsideAuditModule"));
        EXPECTED.put("适配端口的本地替身只能由端口模块自己登记，其他模块只能用端口接口",
                List.of("BizUsesPortStub", "MasterdataUsesPortStub"));
        EXPECTED.put("sdp-upstream-api 的类路径上不能有访问 detail 库的代码", List.of("DetailDao"));
        EXPECTED.put("sdp-upstream-api 自己的代码不能引用访问 detail 库的代码", List.of("UpstreamUsesDetail"));
        EXPECTED.put("sdp-biz-api 的类路径上不能有访问 detail 库的代码", List.of("DetailDao"));
        EXPECTED.put("sdp-biz-api 自己的代码不能引用访问 detail 库的代码", List.of("BizUsesDetail"));
        EXPECTED.put("sdp-biz-api 的类路径上不能有访问 pool 库的代码", List.of("PoolDao"));
        EXPECTED.put("sdp-biz-api 自己的代码不能引用访问 pool 库的代码", List.of("BizUsesPool"));
        EXPECTED.put("sdp-biz-api 的类路径上不能有访问 fact 库的代码", List.of("FactStore"));
        EXPECTED.put("sdp-biz-api 自己的代码不能引用访问 fact 库的代码", List.of("BizUsesFact"));

        EXPECTED.put("模块依赖方向：notify 只能依赖 common、ports",
                List.of("NotifyUsesMasterdata", "NotifyUsesApp", "NotifyUsesTestSupport"));
        EXPECTED.put("通知组件的实现只能由应用引用，其他模块发布通知用 common 里的发布接口",
                List.of("EngineUsesNotify", "PortUsesNotify"));


        EXPECTED.put("模块依赖方向：params 只能依赖 common",
                List.of("ParamsUsesPorts", "ParamsUsesApp", "ParamsUsesTestSupport"));
        EXPECTED.put("参数中心的实现只能由应用引用，其他模块读参数、登记变更类型用 common 里的接口",
                List.of("EngineUsesParams", "MasterdataUsesParams"));


        EXPECTED.put("模块依赖方向：enterprise 只能依赖 common、ports，不依赖应用和测试支持模块",
                List.of("EnterpriseUsesAudit", "EnterpriseUsesApp"));
        EXPECTED.put("模块依赖方向：其他库模块不依赖 enterprise（只有应用引用它）", List.of("EngineUsesEnterprise"));

        EXPECTED.put("模块依赖方向：datagen 只能依赖 common、ports、masterdata、enterprise",
                List.of("DatagenUsesEngine", "DatagenUsesApp", "DatagenUsesTestSupport"));
        EXPECTED.put("测试数据生成器（datagen）不随应用部署，任何模块和应用都不能引用它",
                List.of("BizUsesDatagen", "MasterdataUsesDatagen"));

        EXPECTED.put("模块依赖方向：access 只能依赖 common、ports",
                List.of("AccessUsesEnterprise", "AccessUsesAudit", "AccessUsesApp", "AccessUsesTestSupport"));
        EXPECTED.put("模块依赖方向：其他库模块不依赖 access（只有应用引用它）",
                List.of("EnterpriseUsesAccess", "NotifyUsesAccess"));

        EXPECTED.put("开放接入网关对 access 只用验签的只读入口（access.gateway 包）和几个值类型，不用管理应用、保管密钥、读写调用日志的类",
                List.of("GatewayUsesAccessAdmin", "GatewayUsesAccessDao"));
        EXPECTED.put("数据处理服务对 access 只用调用日志的写入入口（AccessCallLogWriter、调用记录和它在消息里的写法），不用应用和密钥的类",
                List.of("ProcessorUsesAccessAdmin", "ProcessorUsesAccessReader"));

        EXPECTED.put("给网关的只读入口（access.gateway 包）对上传设置只用只读的查询（UploadSettingQueryService 和它返回的值），不用改设置的类和数据访问类",
                List.of("GatewayEntryUsesSettingAdmin", "GatewayEntryUsesSettingDao"));

        EXPECTED.put("开放接入网关对 masterdata 只用字典查询的入口（masterdata.dict 包里的查询服务和它的参数、结果、错误码），不用字典的缓存和数据访问、不用维护主数据的类",
                List.of("GatewayUsesMasterdataAdmin", "GatewayUsesDictCache", "GatewayUsesDictDao"));

        EXPECTED.put("给网关的只读入口（access.gateway 包）对上传条件规则只用只读的查询（UploadRuleQueryService 和它用到的值），不用改规则的类和数据访问类",
                List.of("GatewayEntryUsesRuleAdmin", "GatewayEntryUsesRuleDao"));

        EXPECTED.put("给网关的只读入口（access.gateway 包）对价格上传只用只读的读取和丢弃字段的纯函数（PriceUploadReader、IngestFieldFilter 和它们的值），不用改设置、提交清除的类和数据访问类",
                List.of("GatewayEntryUsesPriceAdmin", "GatewayEntryUsesPriceDao"));

    }

    @TestFactory
    Stream<DynamicTest> 故意违规的类_每条规则都拦得住() {
        SdpArchRules rules = new SdpArchRules(BAD_ROOT);
        JavaClasses classes = new ClassFileImporter().importPackages(BAD_ROOT);
        assertThat(classes.size()).isGreaterThan(20);

        List<ArchRule> all = new ArrayList<>(rules.moduleRules());
        all.addAll(rules.appRules(SdpApp.UPSTREAM_API));
        all.addAll(rules.appRules(SdpApp.BIZ_API));

        return all.stream().map(rule -> DynamicTest.dynamicTest(rule.getDescription(), () -> {
            List<String> expectedClasses = EXPECTED.get(rule.getDescription());
            assertThat(expectedClasses)
                    .as("规则“%s”没有对应的违规例子，请在 fixture.bad 里补一个并登记到 EXPECTED", rule.getDescription())
                    .isNotNull();
            EvaluationResult result = rule.evaluate(classes);
            assertThat(result.hasViolation()).as("规则“%s”没有拦住违规的类", rule.getDescription()).isTrue();
            String details = String.join("\n", result.getFailureReport().getDetails());
            for (String expectedClass : expectedClasses) {
                assertThat(details).as("规则“%s”应该报出 %s", rule.getDescription(), expectedClass)
                        .contains(expectedClass);
            }
        }));
    }

    @Test
    void 登记的违规例子和规则一一对应_没有多余的() {
        SdpArchRules rules = new SdpArchRules(BAD_ROOT);
        List<String> descriptions = new ArrayList<>();
        rules.moduleRules().forEach(rule -> descriptions.add(rule.getDescription()));
        rules.appRules(SdpApp.UPSTREAM_API).forEach(rule -> descriptions.add(rule.getDescription()));
        rules.appRules(SdpApp.BIZ_API).forEach(rule -> descriptions.add(rule.getDescription()));
        assertThat(descriptions).containsExactlyInAnyOrderElementsOf(EXPECTED.keySet());
    }

    @TestFactory
    Stream<DynamicTest> 守规矩的类_不误报() {
        SdpArchRules rules = new SdpArchRules(GOOD_ROOT);
        JavaClasses classes = new ClassFileImporter().importPackages(GOOD_ROOT);
        assertThat(classes.size()).isGreaterThanOrEqualTo(12);

        List<ArchRule> all = new ArrayList<>(rules.moduleRules());
        all.addAll(rules.appRules(SdpApp.UPSTREAM_API));
        return all.stream().map(rule -> DynamicTest.dynamicTest(rule.getDescription(), () -> rule.check(classes)));
    }

    @Test
    void 守规矩的一组放到没有分析库权限的应用里_也要被拦住() {
        SdpArchRules rules = new SdpArchRules(GOOD_ROOT);
        JavaClasses classes = new ClassFileImporter().importPackages(GOOD_ROOT);
        long violated = rules.appRules(SdpApp.GATEWAY).stream()
                .filter(rule -> rule.evaluate(classes).hasViolation()).count();
        // 这组类里有访问 audit、pool、fact 的代码，网关三个都不许用
        assertThat(violated).isEqualTo(3);
    }
}
