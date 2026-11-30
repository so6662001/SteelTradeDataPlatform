package com.sdp.app.downstream.access;

import com.sdp.access.AccessAdmissionLookup;
import com.sdp.access.AccessAppEvent;
import com.sdp.access.AccessAppListener;
import com.sdp.enterprise.admission.AdmissionStatus;
import com.sdp.enterprise.admission.OnboardingProgressService;
import com.sdp.enterprise.admission.OnboardingStep;
import com.sdp.enterprise.admission.OnboardingStepStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 把接入应用模块（sdp-access）和企业模块（sdp-enterprise）接起来。两个模块互不依赖，联动的两件事在这个应用里做：
 * <ul>
 *   <li>创建应用前问“这家企业的下游准入通过了没有”（FL-02：创建应用排在运营审核通过之后）；</li>
 *   <li>应用创建成功，把入驻步骤“创建应用与密钥”标成已完成（DN-04）。在创建应用的那个业务库事务里做，一起成败。</li>
 * </ul>
 * 企业暂停或退出时应用状态不变（SM-06），所以这里不听企业板块状态的变化。
 *
 * <p>企业模块的服务用到时才取：这样这两个 Bean 不要求企业模块先装配好。
 */
@Configuration(proxyBeanMethods = false)
class AccessWiringConfiguration {

    @Bean
    AccessAdmissionLookup accessAdmissionLookup(ObjectProvider<OnboardingProgressService> onboarding) {
        return enterpriseId -> onboarding.getObject().of(enterpriseId).admissionStatus() == AdmissionStatus.APPROVED;
    }

    /**
     * 已经标成完成的不再去标：这家企业建第二个应用时不碰入驻步骤。
     * 这个应用的数据库账号对入驻步骤表只有查询和插入的权限，企业模块标“已完成”时，没有记录的走插入，够用。
     */
    @Bean
    AccessAppListener accessOnboardingListener(ObjectProvider<OnboardingProgressService> onboarding) {
        return event -> {
            if (event.type() != AccessAppEvent.Type.CREATED) {
                return;
            }
            OnboardingProgressService progress = onboarding.getObject();
            boolean done = progress.of(event.enterpriseId()).steps().stream()
                    .anyMatch(step -> step.step() == OnboardingStep.APP_KEY
                            && step.status() == OnboardingStepStatus.DONE);
            if (!done) {
                progress.markCompleted(event.enterpriseId(), OnboardingStep.APP_KEY);
            }
        };
    }
}
