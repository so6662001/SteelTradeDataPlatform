package com.sdp.app.gateway.web;

import io.swagger.v3.oas.models.media.Schema;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 接口文档（/v3/api-docs）里“一个对象，或者 null”的字段怎么写（T-M2-03 的“上传设置查询”先用到：
 * 没有待生效的切换、没有开启价格上传时这几个字段是 null）。
 *
 * <p>字段上标 {@code @Schema(types = {"object", "null"})} 以后，文档生成器给的是“引用另一个结构，旁边再写 type”，
 * 照 OpenAPI 3.1 的意思那是两个条件都要满足，等于还是不能为 null。这里把它改成标准的写法
 * “这个结构或者 null 任选其一”，和契约 contracts/open/sdp-open-gateway.yaml 里的写法一样，契约一致性测试才对得上。
 * 只动“带引用而且 type 里有 null”的字段，别的不碰。
 */
@Configuration(proxyBeanMethods = false)
class OpenNullableRefDocConfiguration {

    @Bean
    OpenApiCustomizer gatewayNullableRefs() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            for (Schema<?> schema : openApi.getComponents().getSchemas().values()) {
                rewrite(schema);
            }
        };
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void rewrite(Schema<?> schema) {
        Map<String, Schema> properties = schema.getProperties();
        if (properties == null) {
            return;
        }
        Map<String, Schema> rewritten = new LinkedHashMap<>();
        properties.forEach((name, property) -> rewritten.put(name, nullableRef(property)));
        schema.setProperties(rewritten);
    }

    private static Schema<?> nullableRef(Schema<?> property) {
        if (property.get$ref() == null || property.getTypes() == null || !property.getTypes().contains("null")) {
            return property;
        }
        Schema<?> target = new Schema<>();
        target.set$ref(property.get$ref());
        Schema<?> nothing = new Schema<>();
        nothing.addType("null");
        Schema<?> either = new Schema<>();
        either.addOneOfItem(target);
        either.addOneOfItem(nothing);
        either.setDescription(property.getDescription());
        return either;
    }
}
