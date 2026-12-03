package com.sdp.testsupport.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 后端的架构规则：模块依赖方向、哪个模块能用哪个库。
 *
 * <p>约定（根包 com.sdp）：
 * <ul>
 *   <li>库模块的包：common、ports、masterdata、disclosure、engine、detail、audit；应用的包：app.gateway、app.processor、
 *       app.aggregator、app.upstream、app.downstream、app.biz。</li>
 *   <li>访问数据库的代码（Mapper、JdbcTemplate、数据源的使用）只能放在 persistence.加库名 的包里，
 *       库名是 biz、audit、detail、pool、fact；数据源本身的配置放在 common.datasource。</li>
 * </ul>
 *
 * <p>这些规则和数据库账号授权是两道闸：账号授权在运行时挡，这里在编译后就挡。两道都不能去掉。
 */
public final class SdpArchRules {

    public static final String ROOT = "com.sdp";

    /** 用到这些包里的类型，就算在访问数据库。 */
    private static final String[] DATA_ACCESS_PACKAGES = {
            "java.sql..", "javax.sql..", "org.springframework.jdbc..", "org.apache.ibatis..",
            "org.mybatis..", "com.baomidou..", "com.zaxxer.hikari.."
    };

    private static final String[] LIBRARY_MODULES = {"common", "ports", "masterdata", "disclosure", "engine", "detail",
            "audit"};

    /** 库模块可以依赖哪些库模块（不含自己）。 */
    private static final Map<String, List<String>> LIBRARY_DEPENDENCIES = new LinkedHashMap<>();

    static {
        LIBRARY_DEPENDENCIES.put("common", List.of());
        LIBRARY_DEPENDENCIES.put("disclosure", List.of());
        LIBRARY_DEPENDENCIES.put("ports", List.of("common"));
        LIBRARY_DEPENDENCIES.put("masterdata", List.of("common", "ports"));
        LIBRARY_DEPENDENCIES.put("engine", List.of("common", "ports", "masterdata", "disclosure"));
        // detail 是明细库的公共访问代码，只有能用明细库的应用引用它。引擎也给上游查询用，所以引擎不能依赖它
        LIBRARY_DEPENDENCIES.put("detail", List.of("common"));
        // audit 是审计留痕的实现，只有能用审计库的应用引用它。别的库模块要留痕，用 common 里的审计接口
        LIBRARY_DEPENDENCIES.put("audit", List.of("common"));
    }

    private final String root;

    public SdpArchRules() {
        this(ROOT);
    }

    /** 根包可以换，只是为了能拿一组故意违规的类来证明规则拦得住。 */
    public SdpArchRules(String root) {
        this.root = root;
    }

    /** 读入类路径上根包下的所有正式代码（不含测试代码）。 */
    public JavaClasses importProductionClasses() {
        return new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(root);
    }

    /** 对所有模块都成立的规则。 */
    public List<ArchRule> moduleRules() {
        List<ArchRule> rules = new ArrayList<>();
        LIBRARY_DEPENDENCIES.forEach((module, allowed) -> rules.add(libraryDependsOnlyOn(module, allowed)));
        rules.add(librariesDoNotDependOnApps());
        rules.add(appsDoNotDependOnEachOther());
        rules.add(disclosureIsPure());
        rules.add(productionCodeDoesNotDependOnTestSupport());
        rules.add(dataAccessOnlyInPersistencePackages());
        rules.add(persistencePackageNamesADatabase());
        rules.add(factAccessCodeLivesInEngine());
        rules.add(factAccessCodeOnlyUsedByEngine());
        rules.add(auditAccessCodeLivesInAudit());
        rules.add(portStubsOnlyUsedInsidePorts());

        rules.add(notifyDependsOnlyOnCommonAndPorts());
        rules.add(notifyImplementationOnlyUsedByApps());


        rules.add(paramsDependsOnlyOnCommon());
        rules.add(paramsImplementationOnlyUsedByApps());


        rules.add(enterpriseDependsOnlyOnCommonAndPorts());
        rules.add(otherLibrariesDoNotDependOnEnterprise());

        rules.add(datagenDependsOnlyOnCommonPortsMasterdataEnterprise());
        rules.add(nothingDependsOnDatagen());

        rules.add(accessDependsOnlyOnCommonAndPorts());
        rules.add(onlyAppsDependOnAccess());

        rules.add(gatewayUsesAccessOnlyToVerify());
        rules.add(processorUsesAccessOnlyToWriteCallLog());

        rules.add(gatewayEntryUsesUploadSettingOnlyToRead());
        rules.add(gatewayUsesMasterdataOnlyToQueryDict());

        rules.add(gatewayEntryUsesUploadRuleOnlyToRead());

        rules.add(gatewayEntryUsesPriceUploadOnlyToRead());

        return rules;
    }

    /** 某个应用的规则：它的类路径上不能有访问禁用库的代码，它自己的代码也不能引用。 */
    public List<ArchRule> appRules(SdpApp app) {
        List<ArchRule> rules = new ArrayList<>();
        for (SdpDatabase database : app.forbiddenDatabases()) {
            rules.add(classpathHasNoAccessCodeFor(app, database));
            rules.add(appDoesNotUse(app, database));
        }
        return rules;
    }

    private ArchRule libraryDependsOnlyOn(String module, List<String> allowed) {
        List<String> forbidden = new ArrayList<>();
        for (String other : LIBRARY_MODULES) {
            if (!other.equals(module) && !allowed.contains(other)) {
                forbidden.add(pkg(other));
            }
        }
        String allowedText = allowed.isEmpty() ? "不依赖其他模块" : "只能依赖 " + String.join("、", allowed);
        return noClasses().that().resideInAPackage(pkg(module))
                .should().dependOnClassesThat().resideInAnyPackage(forbidden.toArray(String[]::new))
                .as("模块依赖方向：" + module + " " + allowedText)
                .allowEmptyShould(true);
    }

    private ArchRule librariesDoNotDependOnApps() {
        return noClasses().that().resideInAnyPackage(libraryPackages())
                .should().dependOnClassesThat().resideInAPackage(root + ".app..")
                .as("模块依赖方向：库模块不依赖应用")
                .allowEmptyShould(true);
    }

    private ArchRule appsDoNotDependOnEachOther() {
        ArchCondition<JavaClass> notDependOnAnotherApp = new ArchCondition<>("不依赖另一个应用的类") {
            @Override
            public void check(JavaClass origin, ConditionEvents events) {
                String originApp = appOf(origin);
                for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
                    String targetApp = appOf(dependency.getTargetClass());
                    if (targetApp != null && !targetApp.equals(originApp)) {
                        events.add(SimpleConditionEvent.violated(dependency, dependency.getDescription()));
                    }
                }
            }
        };
        return classes().that().resideInAPackage(root + ".app..")
                .should(notDependOnAnotherApp)
                .as("模块依赖方向：应用之间互不依赖")
                .allowEmptyShould(true);
    }

    private ArchRule disclosureIsPure() {
        List<String> forbidden = new ArrayList<>(List.of("org.springframework..", "jakarta.servlet..",
                "jakarta.persistence.."));
        forbidden.addAll(Arrays.asList(DATA_ACCESS_PACKAGES));
        return noClasses().that().resideInAPackage(pkg("disclosure"))
                .should().dependOnClassesThat().resideInAnyPackage(forbidden.toArray(String[]::new))
                .as("披露判定内核是纯函数：不依赖 Spring、不依赖数据库")
                .allowEmptyShould(true);
    }

    private ArchRule productionCodeDoesNotDependOnTestSupport() {
        return noClasses().that().resideInAnyPackage(root + ".app..").or().resideInAnyPackage(libraryPackages())
                .should().dependOnClassesThat().resideInAPackage(root + ".testsupport..")
                .as("正式代码不依赖测试支持模块")
                .allowEmptyShould(true);
    }

    private ArchRule dataAccessOnlyInPersistencePackages() {
        List<String> allowed = new ArrayList<>();
        for (SdpDatabase database : SdpDatabase.values()) {
            allowed.add(root + database.packagePattern());
        }
        allowed.add(pkg("common.datasource"));
        return noClasses().that().resideInAPackage(root + "..")
                .and().resideOutsideOfPackages(allowed.toArray(String[]::new))
                .should().dependOnClassesThat().resideInAnyPackage(DATA_ACCESS_PACKAGES)
                .as("访问数据库的代码只能放在 persistence.库名 的包里（数据源配置放 common.datasource）")
                .allowEmptyShould(true);
    }

    private ArchRule persistencePackageNamesADatabase() {
        List<String> allowed = new ArrayList<>();
        for (SdpDatabase database : SdpDatabase.values()) {
            allowed.add(root + database.packagePattern());
        }
        return classes().that().resideInAPackage(root + "..persistence..")
                .should().resideInAnyPackage(allowed.toArray(String[]::new))
                .as("persistence 包的下一级必须是库名（biz、audit、detail、pool、fact），不能含糊")
                .allowEmptyShould(true);
    }

    private ArchRule factAccessCodeLivesInEngine() {
        return classes().that().resideInAPackage(root + SdpDatabase.FACT.packagePattern())
                .should().resideInAPackage(pkg("engine"))
                .as("事实库的访问代码只能在聚合引擎模块里")
                .allowEmptyShould(true);
    }

    private ArchRule factAccessCodeOnlyUsedByEngine() {
        return noClasses().that().resideOutsideOfPackage(pkg("engine"))
                .should().dependOnClassesThat().resideInAPackage(root + SdpDatabase.FACT.packagePattern())
                .as("事实库只有聚合引擎模块能访问，其他模块只能调引擎对外的接口")
                .allowEmptyShould(true);
    }

    /**
     * 审计库只追加，每一行还带着摘要链。往审计库写的代码都收在审计模块里，才能保证每一行都经过同一套
     * 屏蔽和摘要；哪个应用自己另写一份，就绕过去了。读审计库的代码（审计日志页的检索）也放在审计模块里。
     */
    private ArchRule auditAccessCodeLivesInAudit() {
        return classes().that().resideInAPackage(root + SdpDatabase.AUDIT.packagePattern())
                .should().resideInAPackage(pkg("audit"))
                .as("审计库的访问代码只能在审计模块里")
                .allowEmptyShould(true);
    }

    /**
     * 业务代码只认端口接口。替身由端口模块按配置登记，别的模块直接引用替身类，
     * 就等于绕过了“配置里没写 stub 就不许用替身”的启动检查。
     */
    private ArchRule portStubsOnlyUsedInsidePorts() {
        return noClasses().that().resideOutsideOfPackage(pkg("ports"))
                .should().dependOnClassesThat().resideInAPackage(root + ".ports..stub..")
                .as("适配端口的本地替身只能由端口模块自己登记，其他模块只能用端口接口")
                .allowEmptyShould(true);
    }

    /**
     * 通知组件（notify）是通知的实现：发件箱、投递、站内信、模板。它只用公共模块和适配端口；
     * 别的库模块、应用、测试支持模块都不许引用，哪个应用都能带上它而不带进多余的东西。
     */
    private ArchRule notifyDependsOnlyOnCommonAndPorts() {
        DescribedPredicate<JavaClass> otherModule = new DescribedPredicate<>("根包下 common、ports、notify 以外的类") {
            @Override
            public boolean test(JavaClass target) {
                String name = target.getPackageName() + ".";
                return name.startsWith(root + ".") && !name.startsWith(root + ".common.")
                        && !name.startsWith(root + ".ports.") && !name.startsWith(root + ".notify.");
            }
        };
        return noClasses().that().resideInAPackage(pkg("notify"))
                .should().dependOnClassesThat(otherModule)
                .as("模块依赖方向：notify 只能依赖 common、ports")
                .allowEmptyShould(true);
    }

    /**
     * 业务模块要发通知，只认 common 里的发布接口（com.sdp.common.notify）。通知组件的实现由应用带上、由自动配置登记；
     * 别的库模块直接引用它，就把“这个应用能不能写通知的表”这件事绕过去了。
     */
    private ArchRule notifyImplementationOnlyUsedByApps() {
        return noClasses().that().resideOutsideOfPackages(pkg("notify"), root + ".app..")
                .should().dependOnClassesThat().resideInAPackage(pkg("notify"))
                .as("通知组件的实现只能由应用引用，其他模块发布通知用 common 里的发布接口")
                .allowEmptyShould(true);
    }

    private ArchRule classpathHasNoAccessCodeFor(SdpApp app, SdpDatabase database) {
        return noClasses().should().resideInAPackage(root + database.packagePattern())
                .as(app.artifactId() + " 的类路径上不能有访问 " + database.segment() + " 库的代码")
                .allowEmptyShould(true);
    }

    private ArchRule appDoesNotUse(SdpApp app, SdpDatabase database) {
        return noClasses().that().resideInAPackage(root + ".app." + app.packageSegment() + "..")
                .should().dependOnClassesThat().resideInAPackage(root + database.packagePattern())
                .as(app.artifactId() + " 自己的代码不能引用访问 " + database.segment() + " 库的代码")
                .allowEmptyShould(true);
    }

    /**
     * 参数中心（params）是参数和双人复核的实现：变更单、生效任务、带缓存的读取。六个应用都要带上它读参数，
     * 所以它只用公共模块：别的库模块、应用、测试支持模块都不许引用，带上它不会带进任何别的东西。
     */
    private ArchRule paramsDependsOnlyOnCommon() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> otherModule =
                new com.tngtech.archunit.base.DescribedPredicate<>("根包下 common、params 以外的类") {
                    @Override
                    public boolean test(JavaClass target) {
                        String name = target.getPackageName() + ".";
                        return name.startsWith(root + ".") && !name.startsWith(root + ".common.")
                                && !name.startsWith(root + ".params.");
                    }
                };
        return noClasses().that().resideInAPackage(pkg("params"))
                .should().dependOnClassesThat(otherModule)
                .as("模块依赖方向：params 只能依赖 common")
                .allowEmptyShould(true);
    }

    /**
     * 别的模块读参数、登记可复核的变更类型，只认 common 里的接口（com.sdp.common.params）。
     * 参数中心的实现由应用带上、由自动配置按应用登记（变更单只有业务后台读写）；别的库模块直接引用它，
     * 就能绕过“哪个应用能碰哪张参数表”，也能绕过提交、复核的流程直接写变更单和生效表。
     */
    private ArchRule paramsImplementationOnlyUsedByApps() {
        return noClasses().that().resideOutsideOfPackages(pkg("params"), root + ".app..")
                .should().dependOnClassesThat().resideInAPackage(pkg("params"))
                .as("参数中心的实现只能由应用引用，其他模块读参数、登记变更类型用 common 里的接口")
                .allowEmptyShould(true);
    }

    private String appOf(JavaClass javaClass) {
        String prefix = root + ".app.";
        String name = javaClass.getPackageName();
        if (!name.startsWith(prefix)) {
            return null;
        }
        String rest = name.substring(prefix.length());
        int dot = rest.indexOf('.');
        return dot < 0 ? rest : rest.substring(0, dot);
    }

    private String pkg(String module) {
        return root + "." + module + "..";
    }

    private String[] libraryPackages() {
        return Arrays.stream(LIBRARY_MODULES).map(this::pkg).toArray(String[]::new);
    }

    /**
     * enterprise 是企业与购买主体的模块（T-M1-07）：企业档案、下游板块状态、集团归并。
     * 它要留痕用 common 里的审计接口，要企业认证用 ports 里的端口接口，别的都不依赖。
     */
    private ArchRule enterpriseDependsOnlyOnCommonAndPorts() {
        return noClasses().that().resideInAPackage(pkg("enterprise"))
                .should().dependOnClassesThat().resideInAnyPackage(pkg("masterdata"), pkg("disclosure"),
                        pkg("engine"), pkg("detail"), pkg("audit"), root + ".app..", root + ".testsupport..")
                .as("模块依赖方向：enterprise 只能依赖 common、ports，不依赖应用和测试支持模块")
                .allowEmptyShould(true);
    }

    /**
     * 企业资料里有企业名称和统一社会信用代码，只有业务后台这样的应用引用 enterprise 模块。
     * 别的库模块（尤其是也给上游查询用的聚合引擎）不能依赖它；它们要知道板块状态，订阅状态变更事件或者由应用传进来。
     */
    private ArchRule otherLibrariesDoNotDependOnEnterprise() {
        return noClasses().that().resideInAnyPackage(libraryPackages())
                .should().dependOnClassesThat().resideInAPackage(pkg("enterprise"))
                .as("模块依赖方向：其他库模块不依赖 enterprise（只有应用引用它）")
                .allowEmptyShould(true);
    }

    /**
     * datagen 是测试数据生成器（T-M0-13）：给测试环境和压测造数据的命令行工具，不是六个应用之一，不随应用部署。
     * 它用 masterdata、enterprise 的枚举、状态机、名称归一，造出来的行才和这两个模块自己写出来的一样；
     * 别的库模块、应用、测试支持模块都不许引用。以后造别的域的数据要多依赖一个模块时，在这条规则里把它加进来。
     */
    private ArchRule datagenDependsOnlyOnCommonPortsMasterdataEnterprise() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> otherModule =
                new com.tngtech.archunit.base.DescribedPredicate<>(
                        "根包下 common、ports、masterdata、enterprise、datagen 以外的类") {
                    @Override
                    public boolean test(JavaClass target) {
                        String name = target.getPackageName() + ".";
                        if (!name.startsWith(root + ".")) {
                            return false;
                        }
                        for (String allowed : List.of("common", "ports", "masterdata", "enterprise", "datagen")) {
                            if (name.startsWith(root + "." + allowed + ".")) {
                                return false;
                            }
                        }
                        return true;
                    }
                };
        return noClasses().that().resideInAPackage(pkg("datagen"))
                .should().dependOnClassesThat(otherModule)
                .as("模块依赖方向：datagen 只能依赖 common、ports、masterdata、enterprise")
                .allowEmptyShould(true);
    }

    /**
     * access 是接入应用、密钥与沙箱的模块（T-M2-01）。开放接入网关以后也要引用它（验签、白名单），
     * 所以它只能依赖 common、ports：一旦依赖了别的模块，网关的类路径上就会多出它不该有的东西（审计库、企业档案的访问代码）。
     * 写成“除了这几个都不行”，以后新加的模块自动在禁止之列。
     */
    private ArchRule accessDependsOnlyOnCommonAndPorts() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> otherModule =
                new com.tngtech.archunit.base.DescribedPredicate<>("根包下 common、ports、access 以外的类") {
                    @Override
                    public boolean test(JavaClass target) {
                        String name = target.getPackageName() + ".";
                        if (!name.startsWith(root + ".")) {
                            return false;
                        }
                        for (String allowed : List.of("common", "ports", "access")) {
                            if (name.startsWith(root + "." + allowed + ".")) {
                                return false;
                            }
                        }
                        return true;
                    }
                };
        return noClasses().that().resideInAPackage(pkg("access"))
                .should().dependOnClassesThat(otherModule)
                .as("模块依赖方向：access 只能依赖 common、ports")
                .allowEmptyShould(true);
    }

    /**
     * access 里有密钥的加解密和应用的管理，只有应用引用它（下游业务服务、业务后台服务，以后还有开放接入网关）。
     * 别的库模块要知道应用的事，由应用传进来，或者在应用里写适配器。
     */
    private ArchRule onlyAppsDependOnAccess() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> libraryOtherThanAccess =
                new com.tngtech.archunit.base.DescribedPredicate<>("根包下应用和 access 以外的类") {
                    @Override
                    public boolean test(JavaClass source) {
                        String name = source.getPackageName() + ".";
                        return name.startsWith(root + ".") && !name.startsWith(root + ".app.")
                                && !name.startsWith(root + ".access.");
                    }
                };
        return noClasses().that(libraryOtherThanAccess)
                .should().dependOnClassesThat().resideInAPackage(pkg("access"))
                .as("模块依赖方向：其他库模块不依赖 access（只有应用引用它）")
                .allowEmptyShould(true);
    }

    /**
     * 造数工具绕过业务规则直接往表里成批地写假数据，还带着清理的语句。它只能作为单独的命令行程序运行：
     * 任何库模块、任何应用都不许引用它，免得这些代码跟着应用进到线上。
     */
    private ArchRule nothingDependsOnDatagen() {
        return noClasses().that().resideOutsideOfPackage(pkg("datagen"))
                .should().dependOnClassesThat().resideInAPackage(pkg("datagen"))
                .as("测试数据生成器（datagen）不随应用部署，任何模块和应用都不能引用它")
                .allowEmptyShould(true);
    }

    /**
     * 开放接入网关引用 access 只为了验签（T-M2-02）：它自己的代码只能用 access.gateway 包里的只读入口，
     * 加上根包里几个不带行为的值类型（环境、应用状态、调用记录、时间、白名单）。
     * 创建应用、轮换密钥、停用启用、密钥保管箱、调用日志的读写这些类它不能用：网关对业务库只读，不管理应用，也不自己写日志。
     */
    private ArchRule gatewayUsesAccessOnlyToVerify() {
        return noClasses().that().resideInAPackage(root + ".app.gateway..")
                .should().dependOnClassesThat(accessClassesOtherThan(true,
                        List.of("AccessEnv", "AccessAppStatus", "AccessCallRecord", "AccessTime", "IpWhitelist")))
                .as("开放接入网关对 access 只用验签的只读入口（access.gateway 包）和几个值类型，不用管理应用、保管密钥、读写调用日志的类")
                .allowEmptyShould(true);
    }

    /**
     * 数据处理服务引用 access 只为了替网关把调用记录写进调用日志表（T-M2-02）：它自己的代码只能用写入入口、
     * 调用记录和环境这两个值类型、消息里调用记录的写法。应用和密钥的类它不能用：它的账号对这两张表没有任何权限。
     */
    private ArchRule processorUsesAccessOnlyToWriteCallLog() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> other =
                new com.tngtech.archunit.base.DescribedPredicate<>("access 里写调用日志用不到的类") {
                    @Override
                    public boolean test(JavaClass target) {
                        if (!(target.getPackageName() + ".").startsWith(root + ".access.")) {
                            return false;
                        }
                        String name = outermostName(target);
                        if (target.getPackageName().equals(root + ".access")) {
                            return !List.of("AccessCallLogWriter", "AccessCallRecord", "AccessEnv").contains(name);
                        }
                        return !(target.getPackageName().equals(root + ".access.gateway")
                                && name.equals("AccessCallLogCodec"));
                    }
                };
        return noClasses().that().resideInAPackage(root + ".app.processor..")
                .should().dependOnClassesThat(other)
                .as("数据处理服务对 access 只用调用日志的写入入口（AccessCallLogWriter、调用记录和它在消息里的写法），不用应用和密钥的类")
                .allowEmptyShould(true);
    }

    /**
     * 给网关的只读入口（access.gateway 包）里有“上传设置查询”（T-M2-03 第二步）。这个包是网关唯一能用的一组，
     * 所以它对上传设置（access.setting 包）只能用只读的查询服务和两个值类型：提交和撤销粒度切换、改规格写法声明、
     * 到期生效的任务、这个包的数据访问类都不能用，否则这些会改东西的类就经这个包到了网关手里。
     */
    private ArchRule gatewayEntryUsesUploadSettingOnlyToRead() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> other =
                new com.tngtech.archunit.base.DescribedPredicate<>("access.setting 里查询上传设置用不到的类") {
                    @Override
                    public boolean test(JavaClass target) {
                        String pkg = target.getPackageName();
                        if (!(pkg + ".").startsWith(root + ".access.setting.")) {
                            return false;
                        }
                        return !(pkg.equals(root + ".access.setting")
                                && List.of("UploadSettingQueryService", "UploadSettingPrice", "UploadGrain")
                                        .contains(outermostName(target)));
                    }
                };
        return noClasses().that().resideInAPackage(root + ".access.gateway..")
                .should().dependOnClassesThat(other)
                .as("给网关的只读入口（access.gateway 包）对上传设置只用只读的查询（UploadSettingQueryService 和它返回的值），不用改设置的类和数据访问类")
                .allowEmptyShould(true);
    }

    /**
     * 给网关的只读入口（access.gateway 包）里有“生效规则拉取”和上传时按规则过滤的入口（T-M2-04）。这个包是网关唯一能用的一组，
     * 所以它对上传条件规则（access.rule 包）只能用只读的查询服务和几个值类型：改草稿、试算、保存、取消、回滚的服务，
     * 到期生效的任务，状态机，这个包的数据访问类都不能用，否则这些会改东西的类就经这个包到了网关手里。
     */
    private ArchRule gatewayEntryUsesUploadRuleOnlyToRead() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> other =
                new com.tngtech.archunit.base.DescribedPredicate<>("access.rule 里查询上传条件规则用不到的类") {
                    @Override
                    public boolean test(JavaClass target) {
                        String pkg = target.getPackageName();
                        if (!(pkg + ".").startsWith(root + ".access.rule.")) {
                            return false;
                        }
                        return !(pkg.equals(root + ".access.rule")
                                && List.of("UploadRuleQueryService", "UploadRuleVersion", "UploadRuleCondition",
                                        "UploadRuleRow", "UploadRuleDataType", "UploadRuleDim", "UploadRuleMode",
                                        "UploadRuleOp").contains(outermostName(target)));
                    }
                };
        return noClasses().that().resideInAPackage(root + ".access.gateway..")
                .should().dependOnClassesThat(other)
                .as("给网关的只读入口（access.gateway 包）对上传条件规则只用只读的查询（UploadRuleQueryService 和它用到的值），不用改规则的类和数据访问类")
                .allowEmptyShould(true);
    }

    /**
     * 给网关的只读入口（access.gateway 包）里有上传时丢弃价格字段和禁止字段的入口（T-M2-05）。这个包是网关唯一能用的一组，
     * 所以它对价格上传（access.price 包）只能用只读的读取、丢弃字段的纯函数和几个值类型：开启、关闭、改范围、提交清除的服务，
     * 发清除消息的类，状态机，这个包的数据访问类都不能用，否则这些会改东西的类就经这个包到了网关手里。
     */
    private ArchRule gatewayEntryUsesPriceUploadOnlyToRead() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> other =
                new com.tngtech.archunit.base.DescribedPredicate<>("access.price 里读价格上传设置、丢弃字段用不到的类") {
                    @Override
                    public boolean test(JavaClass target) {
                        String pkg = target.getPackageName();
                        if (!(pkg + ".").startsWith(root + ".access.price.")) {
                            return false;
                        }
                        return !(pkg.equals(root + ".access.price")
                                && List.of("PriceUploadReader", "IngestFieldFilter", "IngestDataType", "IngestRowFacts",
                                        "PriceUploadSetting", "PriceUploadStatus", "PriceScope", "PriceDefaults")
                                        .contains(outermostName(target)));
                    }
                };
        return noClasses().that().resideInAPackage(root + ".access.gateway..")
                .should().dependOnClassesThat(other)
                .as("给网关的只读入口（access.gateway 包）对价格上传只用只读的读取和丢弃字段的纯函数（PriceUploadReader、IngestFieldFilter 和它们的值），不用改设置、提交清除的类和数据访问类")
                .allowEmptyShould(true);
    }

    /** access 模块里的类，除了（可选）access.gateway 包里的和根包里点了名的那几个。 */
    private com.tngtech.archunit.base.DescribedPredicate<JavaClass> accessClassesOtherThan(boolean gatewayPackage,
            List<String> rootTypes) {
        return new com.tngtech.archunit.base.DescribedPredicate<>("access 里没有点名允许的类") {
            @Override
            public boolean test(JavaClass target) {
                String pkg = target.getPackageName();
                if (!(pkg + ".").startsWith(root + ".access.")) {
                    return false;
                }
                if (gatewayPackage && (pkg + ".").startsWith(root + ".access.gateway.")) {
                    return false;
                }
                return !(pkg.equals(root + ".access") && rootTypes.contains(outermostName(target)));
            }
        };
    }

    /** 类的名字；嵌套类算它最外层的那个类。 */
    private static String outermostName(JavaClass target) {
        String name = target.getName().substring(target.getPackageName().length() + 1);
        int nested = name.indexOf('$');
        return nested < 0 ? name : name.substring(0, nested);
    }

    /**
     * 开放接入网关引用 masterdata 只为了给 ERP 查字典（T-M1-06 第二步）：它自己的代码只能用字典查询的入口
     * （masterdata.dict 这一个包里点了名的几个类：查询服务、调用方、结果和条目、错误码、分段字典版本的核对结果）。
     * 字典的缓存、装配、数据访问（masterdata.dict 里别的类和它的子包）、主数据的维护和变更（masterdata 别的包）都不能用：
     * 网关的账号对字典的表只有查询权限，改主数据只发生在业务后台。
     */
    private ArchRule gatewayUsesMasterdataOnlyToQueryDict() {
        com.tngtech.archunit.base.DescribedPredicate<JavaClass> other =
                new com.tngtech.archunit.base.DescribedPredicate<>("masterdata 里查字典的入口以外的类") {
                    @Override
                    public boolean test(JavaClass target) {
                        String pkg = target.getPackageName();
                        if (!(pkg + ".").startsWith(root + ".masterdata.")) {
                            return false;
                        }
                        return !(pkg.equals(root + ".masterdata.dict")
                                && List.of("DictQueryService", "DictCaller", "DictResult", "DictItems", "DictErrorCode",
                                        "BandVersionCheck").contains(outermostName(target)));
                    }
                };
        return noClasses().that().resideInAPackage(root + ".app.gateway..")
                .should().dependOnClassesThat(other)
                .as("开放接入网关对 masterdata 只用字典查询的入口（masterdata.dict 包里的查询服务和它的参数、结果、错误码），不用字典的缓存和数据访问、不用维护主数据的类")
                .allowEmptyShould(true);
    }
}
