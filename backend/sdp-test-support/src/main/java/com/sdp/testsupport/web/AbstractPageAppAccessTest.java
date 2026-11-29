package com.sdp.testsupport.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sdp.common.app.SdpApp;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.auth.LoginAuthenticator;
import com.sdp.common.auth.event.AuditingSecurityEventListener;
import com.sdp.common.auth.event.SecurityEventListener;
import com.sdp.common.auth.persistence.biz.JdbcActivePortalStore;
import com.sdp.common.auth.web.AccessConfigurationException;
import com.sdp.common.auth.web.AccessDeclarationValidator;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.audit.InMemoryAuditLogger.Row;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.env.SdpTestEnvInitializer;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 三个有页面接口的应用各继承一次：用应用真正的启动类和 application.yml 起起来（身份端口是本地替身），
 * 检查登录和权限在这个应用里确实接上了，而且是默认拒绝的。这是守卫测试，不要删、不要跳过。
 * 子类要放在应用的根包下，并且写上 {@code @Import(InMemoryAuditConfig.class)}：
 * 这组测试反复登录、反复被拒绝，审计放在内存里，不往正式的审计表里写。
 *
 * <p>要先运行 deploy/env.sh up。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ContextConfiguration(initializers = SdpTestEnvInitializer.class)
@SdpIntegrationTest
public abstract class AbstractPageAppAccessTest {

    /** 替身登录 Cookie 的名字。写在这里而不引用替身的类：测试支持模块不依赖端口模块。 */
    protected static final String LOGIN_COOKIE = "SDP_STUB_LOGIN";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private AccessDeclarationValidator validator;

    @Autowired
    private AuditLogger auditLogger;

    private final SdpApp app;
    private final Class<?> applicationClass;

    protected AbstractPageAppAccessTest(SdpApp app, Class<?> applicationClass) {
        this.app = app;
        this.applicationClass = applicationClass;
    }

    // ---------------------------------------------------------------- 给子类用的

    /** 通过替身的登录入口登录一个种子账号，返回登录 Cookie。 */
    protected Cookie login(String account) throws Exception {
        MvcResult result = mvc.perform(post("/stub/identity/login")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("account", account))
                .andExpect(status().isSeeOther()).andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).startsWith(LOGIN_COOKIE + "=");
        return new Cookie(LOGIN_COOKIE, setCookie.substring(LOGIN_COOKIE.length() + 1, setCookie.indexOf(';')));
    }

    // ---------------------------------------------------------------- 默认拒绝

    @Test
    void 页面接口都声明了权限_地址都在本应用的前缀下() {
        assertThat(validator.violations()).isEmpty();
    }

    @Test
    void 每个页面接口没有登录都进不来() throws Exception {
        int checked = 0;
        for (RequestMappingHandlerMapping mapping : context.getBeansOfType(RequestMappingHandlerMapping.class)
                .values()) {
            for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mapping.getHandlerMethods().entrySet()) {
                for (String pattern : entry.getKey().getPatternValues()) {
                    if (!pattern.startsWith("/api/")) {
                        continue;
                    }
                    Set<RequestMethod> methods = entry.getKey().getMethodsCondition().getMethods();
                    for (RequestMethod method : methods.isEmpty() ? Set.of(RequestMethod.GET) : methods) {
                        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method.name()),
                                pattern.replaceAll("\\{[^/]+}", "x"));
                        Set<MediaType> consumes = entry.getKey().getConsumesCondition().getConsumableMediaTypes();
                        if (!consumes.isEmpty()) {
                            builder.contentType(consumes.iterator().next());
                        } else if (method != RequestMethod.GET && method != RequestMethod.HEAD) {
                            builder.contentType(MediaType.APPLICATION_JSON).content("{}");
                        }
                        mvc.perform(builder).andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.code").value(1101));
                        checked++;
                    }
                }
            }
        }
        // 一个接口可以有几个地址、几种方法，所以检查过的次数只会多不会少
        assertThat(checked).as("检查过的页面接口数").isGreaterThanOrEqualTo(validator.pageApiCount());
    }

    @Test
    void api下不存在的地址_没有登录也是1101_不告诉没登录的人这里有没有接口() throws Exception {
        mvc.perform(get(app.pageApiPrefix() + "no-such-thing"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(1101));
        mvc.perform(get("/api/no-such-thing"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(1101));
    }

    @Test
    void 伪造的登录凭据_进不来() throws Exception {
        for (String forged : List.of("op_super", "v1.b3Bfc3VwZXI.AAAA")) {
            mvc.perform(get("/stub/identity/whoami").cookie(new Cookie(LOGIN_COOKIE, forged)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(1101));
        }
        String valid = login("dn_readonly").getValue();
        String tampered = valid.substring(0, valid.length() - 2) + (valid.endsWith("AA") ? "BB" : "AA");
        mvc.perform(get("/stub/identity/whoami").cookie(new Cookie(LOGIN_COOKIE, tampered)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(1101));
    }

    // ---------------------------------------------------------------- 接线

    @Test
    void 登录态的来源接上了_现在在哪一端读的是业务库里的表() {
        assertThat(context.getBeansOfType(LoginAuthenticator.class)).hasSize(1);
        assertThat(context.getBean(ActivePortalStore.class)).isInstanceOf(JdbcActivePortalStore.class);
    }

    /** 这组测试里的审计是放在内存里的；子类没有写 {@code @Import(InMemoryAuditConfig.class)} 时在这里失败。 */
    private InMemoryAuditLogger audit() {
        assertThat(auditLogger).as("这组测试反复登录、反复被拒绝，不要连真的审计库：子类要 @Import(InMemoryAuditConfig.class)")
                .isInstanceOf(InMemoryAuditLogger.class);
        return (InMemoryAuditLogger) auditLogger;
    }

    @Test
    void 留痕接上了审计_写审计的监听者排在写日志的前面() {
        audit();
        List<SecurityEventListener> listeners = context.getBeanProvider(SecurityEventListener.class).orderedStream()
                .toList();
        assertThat(listeners).hasSizeGreaterThanOrEqualTo(2);
        assertThat(listeners.get(0)).isInstanceOf(AuditingSecurityEventListener.class);
    }

    @Test
    void 登录和伪造的登录凭据都进了审计_审计里没有登录凭据本身() throws Exception {
        InMemoryAuditLogger audit = audit();
        String forged = "v1.b3Bfc3VwZXI.AAAA";
        Cookie cookie = login("dn_readonly");
        mvc.perform(get("/stub/identity/whoami").cookie(new Cookie(LOGIN_COOKIE, forged)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(1101));

        // 登录不限频，每次一行；这个应用里别的测试也登录过，看最后一行
        List<Row> logins = audit.of(AuditAction.LOGIN).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS).toList();
        assertThat(logins).isNotEmpty();
        Row login = logins.get(logins.size() - 1);
        assertThat(login.actor().type()).isEqualTo(AuditActorType.USER);
        assertThat(login.actor().name()).isEqualTo("dn_readonly");
        assertThat(login.actor().side()).isEqualTo(AuditSide.DOWNSTREAM);
        assertThat(login.actor().userId()).isNotNull();
        assertThat(login.actor().enterpriseId()).isNotNull();
        assertThat(login.actor().roles()).containsExactly("DN_READONLY");
        assertThat(login.event().objectId()).isEqualTo("dn_readonly");

        // 凭据验不过的限频：同一种原因一分钟里只记一行，可能是前面别的测试触发的那一行
        List<Row> rejected = audit.of(AuditAction.CREDENTIAL_REJECTED);
        assertThat(rejected).isNotEmpty().allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
            assertThat(row.errorCode()).isEqualTo(1101);
            assertThat(row.actor().type()).isEqualTo(AuditActorType.ANONYMOUS);
            assertThat(row.actor().side()).as("不知道是谁的事，按应用所在的一端记").isEqualTo(expectedAppSide());
            assertThat(row.actor().name()).isEmpty();
        });

        assertThat(audit.text()).doesNotContain(cookie.getValue()).doesNotContain(forged)
                .doesNotContain(LOGIN_COOKIE);
    }

    private AuditSide expectedAppSide() {
        return switch (app) {
            case UPSTREAM_API -> AuditSide.UPSTREAM;
            case DOWNSTREAM_API -> AuditSide.DOWNSTREAM;
            case BIZ_API -> AuditSide.PLATFORM;
            default -> throw new IllegalStateException(app + " 没有页面接口");
        };
    }

    @Test
    void 应用自己的配置文件里没有身份端口的默认值_用哪种实现必须由部署明确给出() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties properties = yaml.getObject();
        assertThat(properties).isNotNull();
        assertThat(properties.getProperty("spring.application.name")).isEqualTo(app.artifactId());
        assertThat(properties.stringPropertyNames()).noneMatch(name -> name.startsWith("sdp.ports.identity"))
                .noneMatch(name -> name.startsWith("sdp.auth"));
        assertThat(properties.values()).noneMatch(value -> String.valueOf(value).contains("IDENTITY"));
    }

    @Test
    void 没有配置身份端口用哪种实现_启动失败_不会变成谁都不用登录() {
        Map<String, Object> properties = environment();
        properties.put("sdp.ports.identity.provider", "");
        assertThat(startupFailure(properties))
                .anySatisfy(cause -> assertThat(cause).isInstanceOf(AccessConfigurationException.class)
                        .hasMessageContaining("没有配置登录态从哪里来"));
    }

    @Test
    void 身份端口配成货袋子而真的实现没有接入_启动失败_不退回替身() {
        Map<String, Object> properties = environment();
        properties.put("sdp.ports.identity.provider", "huodaizi");
        assertThat(startupFailure(properties)).anySatisfy(cause -> assertThat(cause)
                .hasMessageContaining("sdp.ports.identity.provider=huodaizi").hasMessageContaining("不会退回本地替身"));
    }

    @Test
    void 替身登录Cookie的签名密钥没有默认值_不给就启动失败() {
        Map<String, Object> properties = environment();
        properties.put("sdp.ports.identity.stub.signing-key", "");
        assertThat(startupFailure(properties)).anySatisfy(cause -> assertThat(cause)
                .hasMessageContaining("sdp.ports.identity.stub.signing-key").hasMessageContaining("没有配置"));
    }

    private Map<String, Object> environment() {
        return new LinkedHashMap<>(SdpTestEnv.get().appEnvironment(app));
    }

    /** 用这些配置启动应用，返回启动失败的原因（从外到里的每一层）；能启动就让测试失败。 */
    private List<Throwable> startupFailure(Map<String, Object> properties) {
        // 当作启动参数给，优先级比真的环境变量高
        String[] args = properties.entrySet().stream()
                .map(entry -> "--" + entry.getKey() + "=" + entry.getValue()).toArray(String[]::new);
        try {
            new SpringApplicationBuilder(applicationClass).web(WebApplicationType.NONE).run(args).close();
        } catch (RuntimeException e) {
            List<Throwable> causes = new ArrayList<>();
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                causes.add(cause);
            }
            return causes;
        }
        throw new AssertionError("应用不应该能启动");
    }
}
