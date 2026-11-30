package com.sdp.enterprise.listing;

import com.sdp.common.app.SdpApp;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 上架的哪些组件装在哪个应用里，按 spring.application.name 判断。跟着数据库账号的权限走：
 * 匿名编号表、申报核对表、规则型变更的内容只有业务后台的账号读写，读它们的组件只装在业务后台。
 */
public final class ListingAppConditions {

    private ListingAppConditions() {
    }

    /** 当前应用是业务后台。 */
    public static class OnBizApi extends SpringBootCondition {

        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String name = context.getEnvironment().getProperty("spring.application.name");
            return SdpApp.BIZ_API.artifactId().equals(name) ? ConditionOutcome.match("业务后台管上架的审核和申报核对")
                    : ConditionOutcome.noMatch("只有业务后台管上架的审核和申报核对");
        }
    }
}
