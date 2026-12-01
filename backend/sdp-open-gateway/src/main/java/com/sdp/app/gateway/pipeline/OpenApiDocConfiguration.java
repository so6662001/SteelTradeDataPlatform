package com.sdp.app.gateway.pipeline;

import com.sdp.app.gateway.open.OpenApi;
import com.sdp.app.gateway.open.OpenCall;
import com.sdp.app.gateway.open.OpenCaller;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 接口文档（/v3/api-docs）里开放接口的样子：处理方法不写签名用的请求头（过滤器已经验过了），
 * 文档里由这里统一补上，和契约 contracts/open/sdp-open-gateway.yaml 对得上。
 */
@Configuration(proxyBeanMethods = false)
class OpenApiDocConfiguration {

    static {
        // 这两个参数是过滤器验签以后放进请求里的，不是调用方传的，不能出现在文档里
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(OpenCaller.class, OpenCall.class);
    }

    @Bean
    OperationCustomizer gatewayOpenApiHeaders() {
        return (operation, handlerMethod) -> {
            OpenApi api = handlerMethod.getMethodAnnotation(OpenApi.class);
            if (api == null) {
                return operation;
            }
            operation.addParametersItem(header(OpenApiFilter.HEADER_APP_KEY, "应用标识"));
            operation.addParametersItem(header(OpenApiFilter.HEADER_TIMESTAMP, "13 位毫秒时间戳"));
            operation.addParametersItem(header(OpenApiFilter.HEADER_NONCE, "16 至 32 位的随机串"));
            operation.addParametersItem(header(OpenApiFilter.HEADER_SIGNATURE, "HMAC-SHA256 签名的十六进制"));
            if (api.idempotent()) {
                operation.addParametersItem(header(OpenApiFilter.HEADER_IDEMPOTENCY_KEY,
                        "幂等键。同一个键重复提交，返回第一次的结果"));
            }
            return operation;
        };
    }

    private static HeaderParameter header(String name, String description) {
        HeaderParameter parameter = new HeaderParameter();
        parameter.setName(name);
        parameter.setRequired(true);
        parameter.setDescription(description);
        parameter.setSchema(new StringSchema());
        return parameter;
    }
}
