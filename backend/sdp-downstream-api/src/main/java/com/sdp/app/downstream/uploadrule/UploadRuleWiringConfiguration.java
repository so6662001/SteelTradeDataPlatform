package com.sdp.app.downstream.uploadrule;

import com.sdp.access.rule.UploadRuleEnterpriseTraits;
import com.sdp.access.rule.UploadRuleListener;
import com.sdp.access.rule.UploadRuleValueLookup;
import com.sdp.enterprise.admission.AdmissionStatus;
import com.sdp.enterprise.admission.OnboardingProgress;
import com.sdp.enterprise.admission.OnboardingProgressService;
import com.sdp.enterprise.admission.OnboardingStep;
import com.sdp.enterprise.admission.OnboardingStepStatus;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.mill.BrandNameQueries;
import com.sdp.masterdata.region.RegionDirectory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 把上传条件规则（sdp-access 的 com.sdp.access.rule）和主数据模块、企业模块接起来。规则模块不依赖这两个模块，
 * 联动的三件事在这个应用里做：
 * <ul>
 *   <li>保存草稿时，条件里的大类、品牌、地区问主数据认不认得（{@link MasterDataUploadRuleValueLookup}）；</li>
 *   <li>这家企业是不是只经营非钢材，问企业模块的准入申请（US-D04 第 4 条：只经营非钢材的企业的条件里没有钢材的规格条件和单笔吨位）；</li>
 *   <li>保存了一个版本，把入驻步骤“设置上传条件规则”标成已完成（DN-04）。在保存的那个业务库事务里做，一起成败。</li>
 * </ul>
 * “已标记无库存经营”现在没有地方可问（标记是后面任务的），用规则模块默认的“都没有标记”，试算照常显示无数据日的提示。
 *
 * <p>企业模块、主数据模块的服务用到时才取：这样这几个 Bean 不要求那两个模块先装配好。
 */
@Configuration(proxyBeanMethods = false)
class UploadRuleWiringConfiguration {

    @Bean
    UploadRuleValueLookup uploadRuleValueLookup(ObjectProvider<CategoryDirectory> categories,
            ObjectProvider<BrandNameQueries> brands, ObjectProvider<RegionDirectory> regions) {
        return new MasterDataUploadRuleValueLookup(categories, brands, regions);
    }

    @Bean
    UploadRuleEnterpriseTraits uploadRuleEnterpriseTraits(ObjectProvider<OnboardingProgressService> onboarding) {
        return new UploadRuleEnterpriseTraits() {
            @Override
            public boolean nonSteelOnly(long enterpriseId) {
                return onboarding.getObject().of(enterpriseId).nonSteelOnly();
            }

            @Override
            public boolean noInventoryBusiness(long enterpriseId) {
                return false;
            }
        };
    }

    /**
     * 入驻步骤“设置上传条件规则”排在运营审核通过之后（FL-02）。准入还没有通过的企业保存规则时不去标（标了企业模块会拒绝，
     * 规则就保存不了了）；已经标成完成的不再去标。
     * 这个应用的数据库账号对入驻步骤表只有查询和插入的权限，企业模块标“已完成”时，没有记录的走插入，够用。
     */
    @Bean
    UploadRuleListener uploadRuleOnboardingListener(ObjectProvider<OnboardingProgressService> onboarding) {
        return (enterpriseId, dataType, first) -> {
            OnboardingProgressService service = onboarding.getObject();
            OnboardingProgress progress = service.of(enterpriseId);
            if (progress.admissionStatus() != AdmissionStatus.APPROVED) {
                return;
            }
            boolean done = progress.steps().stream().anyMatch(step -> step.step() == OnboardingStep.UPLOAD_RULES
                    && step.status() == OnboardingStepStatus.DONE);
            if (!done) {
                service.markCompleted(enterpriseId, OnboardingStep.UPLOAD_RULES);
            }
        };
    }
}
