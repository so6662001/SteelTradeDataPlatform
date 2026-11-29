package com.sdp.common.auth.startup;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.AuthTestSupport.InMemoryActivePortalStore;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.LoginAuthenticator;
import com.sdp.common.auth.RecordingAuditLogger;
import com.sdp.common.auth.RequireAnyPermission;
import com.sdp.common.auth.RequireLogin;
import com.sdp.common.auth.RequirePermission;
import java.util.Optional;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 启动检查用的各种应用片段。这个包不被任何测试应用扫描，每个测试自己挑要哪几块。
 */
final class StartupFixtures {

    private StartupFixtures() {
    }

    /** 只有自动配置，没有登录态的来源，也没有“现在在哪一端”的存储。 */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Bare {
    }

    @Configuration(proxyBeanMethods = false)
    static class WithAuthenticator {

        @Bean
        LoginAuthenticator loginAuthenticator() {
            return request -> Optional.empty();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class WithStore {

        @Bean
        InMemoryActivePortalStore activePortalStore() {
            return new InMemoryActivePortalStore();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class WithAudit {

        @Bean
        RecordingAuditLogger auditLogger() {
            return new RecordingAuditLogger();
        }
    }

    @RestController
    static class DeclaredController {

        @RequireLogin
        @GetMapping("/api/biz/ok/me")
        ApiResponse<String> me() {
            return ApiResponse.ok("me");
        }

        @RequirePermission(feature = Feature.OP_WORKBENCH, level = AccessLevel.READ)
        @GetMapping("/api/biz/ok/workbench")
        ApiResponse<String> workbench() {
            return ApiResponse.ok("workbench");
        }

        @GetMapping("/public/hello")
        ApiResponse<String> hello() {
            return ApiResponse.ok("hello");
        }
    }

    @RestController
    static class UndeclaredController {

        @GetMapping("/api/biz/bad/forgotten")
        ApiResponse<String> forgotten() {
            return ApiResponse.ok("leak");
        }
    }

    @RestController
    static class WrongPrefixController {

        @RequireLogin
        @GetMapping("/api/upstream/bad/elsewhere")
        ApiResponse<String> elsewhere() {
            return ApiResponse.ok("x");
        }
    }

    @RestController
    static class DoubleDeclaredController {

        @RequireLogin
        @RequirePermission(feature = Feature.OP_WORKBENCH, level = AccessLevel.READ)
        @GetMapping("/api/biz/bad/twice")
        ApiResponse<String> twice() {
            return ApiResponse.ok("x");
        }
    }

    @RestController
    static class EmptyAnyController {

        @RequireAnyPermission({})
        @GetMapping("/api/biz/bad/empty-any")
        ApiResponse<String> emptyAny() {
            return ApiResponse.ok("x");
        }
    }
}
