package com.sdp.common.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 页面接口声明自己需要的权限点：哪项功能、什么程度，必要时写明是哪个动作。
 *
 * <p>写在控制器方法上；写在控制器类上时，对类里没有单独声明的方法生效。
 * 请求到达时统一检查：没有登录报 1101；当前所在的端不对、角色没有这个权限点报 1102。
 *
 * <pre>
 * &#64;RequirePermission(feature = Feature.UP_DASHBOARD, level = AccessLevel.READ)       // 能看聚合看板的人
 * &#64;RequirePermission(feature = Feature.UP_POOL_ADJUST, level = AccessLevel.OPERATE)   // 能调整数据池的人
 * &#64;RequirePermission(feature = Feature.OP_PRICE_CONTROL, level = AccessLevel.OPERATE,
 *         action = FeatureAction.REVIEW)                                              // 复核闸口申请
 * </pre>
 *
 * <p>这里只管“这个角色能不能用这个功能”。数据范围（只能看自己企业的、只能看资格大类以内的）
 * 由业务代码按 {@code RequestContext} 里的企业标识再判断，不能只靠这个注解。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePermission {

    Feature feature();

    AccessLevel level();

    /** 矩阵里对动作有限定的功能（价格数据管控、带动奖励规则）要写明动作；其余功能不用写。 */
    FeatureAction action() default FeatureAction.ANY;
}
