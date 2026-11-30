package com.sdp.enterprise.admission;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.RepoFiles;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 入驻步骤的清单对照需求 DN-04 的原文：八步的先后，经厂家邀请入驻的开头多一步，只经营非钢材的“粒度与价格设置”只有粒度。
 */
class OnboardingStepTest {

    @Test
    void 八个步骤的先后和需求DN04写的一样_开头另有确认带动关系() {
        Matcher row = Pattern.compile("(?m)^\\| DN-04 \\| .*分步清单显示完成进度（(.+?)）").matcher(
                RepoFiles.read("docs/steel-trade-data-platform-requirements.md"));
        assertThat(row.find()).isTrue();
        List<String> inRequirement = Arrays.asList(row.group(1).split(" → "));
        assertThat(inRequirement).containsExactly("认证", "协议", "粒度与价格设置", "密钥", "联调", "规则", "映射", "首次上传");

        List<OnboardingStep> steps = Arrays.asList(OnboardingStep.values());
        assertThat(steps.get(0)).isEqualTo(OnboardingStep.REFERRAL_CONFIRM);
        assertThat(steps.subList(1, steps.size())).containsExactly(OnboardingStep.CERTIFICATION,
                OnboardingStep.AGREEMENT, OnboardingStep.UPLOAD_SETTINGS, OnboardingStep.APP_KEY,
                OnboardingStep.SANDBOX, OnboardingStep.UPLOAD_RULES, OnboardingStep.MAPPING,
                OnboardingStep.FIRST_UPLOAD);
        for (int i = 0; i < inRequirement.size(); i++) {
            assertThat(steps.get(i + 1).title(false)).as(inRequirement.get(i)).contains(inRequirement.get(i));
        }
    }

    @Test
    void 只经营非钢材的企业_粒度与价格设置一步只有粒度_别的步骤名称不变() {
        assertThat(OnboardingStep.UPLOAD_SETTINGS.title(false)).isEqualTo("粒度与价格设置");
        assertThat(OnboardingStep.UPLOAD_SETTINGS.title(true)).isEqualTo("粒度设置");
        for (OnboardingStep step : OnboardingStep.values()) {
            if (step != OnboardingStep.UPLOAD_SETTINGS) {
                assertThat(step.title(true)).isEqualTo(step.title(false));
            }
        }
    }

    @Test
    void 确认带动关系只有经邀请入驻的才有_其余每家都有() {
        assertThat(OnboardingStep.REFERRAL_CONFIRM.always()).isFalse();
        assertThat(Arrays.stream(OnboardingStep.values()).filter(OnboardingStep::always)).hasSize(8);
    }

    @Test
    void 准入通过以前能办的只有确认带动关系_认证_协议() {
        assertThat(Arrays.stream(OnboardingStep.values()).filter(step -> !step.afterAdmission()))
                .containsExactly(OnboardingStep.REFERRAL_CONFIRM, OnboardingStep.CERTIFICATION,
                        OnboardingStep.AGREEMENT);
    }

    @Test
    void 技术步骤是密钥_联调_映射三步() {
        assertThat(Arrays.stream(OnboardingStep.values()).filter(OnboardingStep::technical))
                .containsExactly(OnboardingStep.APP_KEY, OnboardingStep.SANDBOX, OnboardingStep.MAPPING);
    }

    @Test
    void 进度里完成几步算几步() {
        OnboardingProgress progress = new OnboardingProgress(9_550_001L, AdmissionStatus.PENDING, true, List.of(
                new OnboardingStepState(OnboardingStep.CERTIFICATION, OnboardingStepStatus.DOING, null, null),
                new OnboardingStepState(OnboardingStep.AGREEMENT, OnboardingStepStatus.DONE, null, null),
                OnboardingStepState.todo(OnboardingStep.UPLOAD_SETTINGS)));

        assertThat(progress.doneCount()).isEqualTo(1);
        assertThat(progress.totalCount()).isEqualTo(3);
    }
}
