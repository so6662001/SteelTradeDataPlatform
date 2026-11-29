package com.sdp.params;

import com.sdp.common.app.SdpApp;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 参数中心的哪些组件装在哪个应用里，按 spring.application.name 判断。跟着数据库账号的权限走：
 * 账号读不到的表，不装读它的组件。
 */
public final class ParamAppConditions {

    private ParamAppConditions() {
    }

    /** 当前应用是业务后台：变更单（param_change）只有它的账号读写。 */
    public static class OnBizApi extends SpringBootCondition {

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return app(context) == SdpApp.BIZ_API ? ConditionOutcome.match("业务后台管参数的变更")
                    : ConditionOutcome.noMatch("只有业务后台管参数的变更");
        }
    }

    /** 当前应用的账号读得到规则型变更的内容（param_rule_effective）：业务后台（整库读写）和聚合服务（整库只读）。 */
    public static class OnRuleReadingApp extends SpringBootCondition {

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            SdpApp app = app(context);
            return app == SdpApp.BIZ_API || app == SdpApp.AGGREGATOR ? ConditionOutcome.match("读得到规则型变更的内容")
                    : ConditionOutcome.noMatch("这个应用的数据库账号读不到规则型变更的内容");
        }
    }

    private static SdpApp app(ConditionContext context) {
        return SdpApp.fromArtifactId(context.getEnvironment().getProperty("spring.application.name"));
    }
}
