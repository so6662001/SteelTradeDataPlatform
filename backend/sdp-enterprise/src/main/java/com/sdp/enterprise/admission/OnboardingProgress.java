package com.sdp.enterprise.admission;

import java.util.List;

/**
 * 一家企业的入驻进度。
 *
 * @param admissionStatus 准入申请的状态；还没有提交过是 null
 * @param nonSteelOnly    是不是只经营非钢材；还没有提交过是 false
 * @param steps           这家企业有的步骤，按引导的先后排
 */
public record OnboardingProgress(long enterpriseId, AdmissionStatus admissionStatus, boolean nonSteelOnly,
        List<OnboardingStepState> steps) {

    public OnboardingProgress {
        steps = List.copyOf(steps);
    }

    public int doneCount() {
        return (int) steps.stream().filter(step -> step.status() == OnboardingStepStatus.DONE).count();
    }

    public int totalCount() {
        return steps.size();
    }
}
