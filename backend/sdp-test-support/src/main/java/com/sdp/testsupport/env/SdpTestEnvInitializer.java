package com.sdp.testsupport.env;

import com.sdp.common.app.SdpApp;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/**
 * 把应用连到测试环境：按 spring.application.name 找到是哪个应用，把数据库的地址和它自己账号的密码
 * 当作环境变量给它（名字和 application.yml 里引用的一样）。应用的 application.yml 原样生效，所以也检查了它。
 *
 * <p>真的设置了同名环境变量时，以真的环境变量为准。
 *
 * <p>用在把整个应用起起来的测试上：
 * <pre>
 * &#64;ContextConfiguration(initializers = SdpTestEnvInitializer.class)
 * </pre>
 */
public class SdpTestEnvInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String name = context.getEnvironment().getProperty("spring.application.name");
        SdpApp app = SdpApp.fromArtifactId(name);
        if (app == null) {
            throw new IllegalStateException("spring.application.name 是 " + name + "，不在六个应用之内");
        }
        Map<String, Object> environment = new LinkedHashMap<>(SdpTestEnv.get().appEnvironment(app));
        context.getEnvironment().getPropertySources().addLast(new MapPropertySource("sdpTestEnv", environment));
    }
}
