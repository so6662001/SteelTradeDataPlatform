package com.sdp.testsupport.env;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * 标在连真的 TiDB、StarRocks 的测试类上。测试环境没起来时，这个类的测试失败并提示先运行 deploy/env.sh up，不跳过。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@Tag("integration")
@ExtendWith(SdpEnvExtension.class)
public @interface SdpIntegrationTest {
}
