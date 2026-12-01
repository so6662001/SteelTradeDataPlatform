package com.sdp.app.gateway.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.app.gateway.open.OpenApi;
import com.sdp.app.gateway.pipeline.OpenEndpointRegistry.Match;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 开放接口的登记表：启动时把声明不对的接口拦下来；按请求方法和路径找接口。
 */
class OpenEndpointRegistryTest {

    @SuppressWarnings("unused")
    static final class Unmarked {
        @GetMapping("/openapi/v1/forgot")
        public void forgot() {
        }
    }

    @SuppressWarnings("unused")
    static final class MarkedElsewhere {
        @GetMapping("/api/v1/internal")
        @OpenApi
        public void internal() {
        }
    }

    @SuppressWarnings("unused")
    static final class WrongVersion {
        @GetMapping("/openapi/v2/ping")
        @OpenApi
        public void ping() {
        }
    }

    @SuppressWarnings("unused")
    static final class NoMethod {
        @RequestMapping("/openapi/v1/any")
        @OpenApi
        public void any() {
        }
    }

    @SuppressWarnings("unused")
    static final class IdempotentGet {
        @GetMapping("/openapi/v1/items")
        @OpenApi(idempotent = true)
        public void items() {
        }
    }

    @SuppressWarnings("unused")
    static final class RowsOnGet {
        @GetMapping("/openapi/v1/items")
        @OpenApi(rowsField = "items")
        public void items() {
        }
    }

    @SuppressWarnings("unused")
    static final class Mixed {
        @GetMapping("/api/v1/pages")
        public void page() {
        }

        @GetMapping("/openapi/v1/dicts/{type}")
        @OpenApi
        public void dict() {
        }

        @PostMapping("/openapi/v1/sales/batch")
        @OpenApi(acceptsData = true, idempotent = true, rowsField = "items")
        public void sales() {
        }

        @PutMapping("/openapi/v1/settings")
        @OpenApi(idempotent = true, maxBodyBytes = 2048, rateLimited = false)
        public void settings() {
        }
    }

    @Test
    void 开放接口没标OpenApi_启动失败_提示里说是哪个接口() {
        assertThatThrownBy(() -> FilterHarness.registryOf(Unmarked.class)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("/openapi/v1/forgot").hasMessageContaining("没有标 @OpenApi");
    }

    @Test
    void 不在开放接口路径下的处理方法标了OpenApi_启动失败() {
        assertThatThrownBy(() -> FilterHarness.registryOf(MarkedElsewhere.class))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("/api/v1/internal");
    }

    @Test
    void 开放接口不在v1下_没写请求方法_启动失败() {
        assertThatThrownBy(() -> FilterHarness.registryOf(WrongVersion.class))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("/openapi/v1/");
        assertThatThrownBy(() -> FilterHarness.registryOf(NoMethod.class)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("请求方法");
    }

    @Test
    void 没有请求体的接口声明要幂等键或数行数_启动失败() {
        assertThatThrownBy(() -> FilterHarness.registryOf(IdempotentGet.class))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("没有请求体");
        assertThatThrownBy(() -> FilterHarness.registryOf(RowsOnGet.class))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("没有请求体");
    }

    @Test
    void 声明原样读出来_页面接口不进登记表_接口名是请求方法加去掉前缀的路径() {
        OpenEndpointRegistry registry = FilterHarness.registryOf(Mixed.class);

        assertThat(registry.endpoints()).extracting(OpenEndpoint::api)
                .containsExactlyInAnyOrder("GET /dicts/{type}", "POST /sales/batch", "PUT /settings");
        OpenEndpoint sales = registry.match("POST", "/openapi/v1/sales/batch").endpoint();
        assertThat(sales.acceptsData()).isTrue();
        assertThat(sales.idempotent()).isTrue();
        assertThat(sales.rateLimited()).isTrue();
        assertThat(sales.maxBodyBytes()).isEqualTo(-1);
        assertThat(sales.rowsField()).isEqualTo("items");
        assertThat(sales.countsRows()).isTrue();
        OpenEndpoint settings = registry.match("PUT", "/openapi/v1/settings").endpoint();
        assertThat(settings.acceptsData()).isFalse();
        assertThat(settings.rateLimited()).isFalse();
        assertThat(settings.maxBodyBytes()).isEqualTo(2048);
        assertThat(settings.countsRows()).isFalse();
        OpenEndpoint dict = registry.match("GET", "/openapi/v1/dicts/bands").endpoint();
        assertThat(dict.api()).isEqualTo("GET /dicts/{type}");
        assertThat(dict.idempotent()).isFalse();
    }

    @Test
    void 路径对不上是没有_路径对得上请求方法不对是方法不对() {
        OpenEndpointRegistry registry = FilterHarness.registryOf(Mixed.class);

        assertThat(registry.match("GET", "/openapi/v1/nothing")).isEqualTo(new Match(null, false));
        assertThat(registry.match("GET", "/openapi/v1/sales/batch")).isEqualTo(new Match(null, true));
        assertThat(registry.match("GET", "/openapi/v1/dicts/a/b")).isEqualTo(new Match(null, false));
        assertThat(registry.match("GET", "/api/v1/pages")).isEqualTo(new Match(null, false));
    }

    @Test
    void 哪些路径归网关的过滤器管() {
        assertThat(OpenEndpointRegistry.isOpenPath("/openapi/v1/ping")).isTrue();
        assertThat(OpenEndpointRegistry.isOpenPath("/openapi/")).isTrue();
        assertThat(OpenEndpointRegistry.isOpenPath("/openapi")).isTrue();
        assertThat(OpenEndpointRegistry.isOpenPath("/openapi-docs")).isFalse();
        assertThat(OpenEndpointRegistry.isOpenPath("/actuator/health")).isFalse();
        assertThat(OpenEndpointRegistry.isOpenPath("/v3/api-docs")).isFalse();
    }
}
