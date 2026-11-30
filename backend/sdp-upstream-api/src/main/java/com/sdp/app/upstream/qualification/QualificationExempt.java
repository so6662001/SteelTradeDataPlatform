package com.sdp.app.upstream.qualification;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标在上游厂家端的控制器或者接口方法上：这个接口不要求企业已经取得有效的厂家资格。
 *
 * <p>上游厂家端的接口默认都要有效的厂家资格（{@link QualificationGateInterceptor}），没有取得资格的企业只开放
 * 资格认证和模拟数据演示看板（AUTH-12、US-U02）。只有这两处的接口可以标它；别的接口要标，先确认需求里写了不受资格限制。
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface QualificationExempt {
}
