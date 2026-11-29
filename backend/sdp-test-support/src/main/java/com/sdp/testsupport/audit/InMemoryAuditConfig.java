package com.sdp.testsupport.audit;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 把应用的审计换成放在内存里的：测试类上写 {@code @Import(InMemoryAuditConfig.class)}。
 *
 * <p>什么时候用：测试要反复登录、反复被拒绝，而它要看的不是审计本身。正式的审计表只能追加、删不掉，
 * 这样的测试连真的审计库会留下一大堆认不出来的行。要看“真的写进审计库了”的测试不要用它，
 * 那种测试写的行要少、要认得出来（照 sdp-biz-api 的 SessionAuditEndToEndIT）。
 *
 * <p>每个测试类自己写这一行，不靠父类带：一眼看得出这个测试连不连真的审计库。
 */
@TestConfiguration(proxyBeanMethods = false)
public class InMemoryAuditConfig {

    @Bean
    InMemoryAuditLogger inMemoryAuditLogger() {
        return new InMemoryAuditLogger();
    }
}
