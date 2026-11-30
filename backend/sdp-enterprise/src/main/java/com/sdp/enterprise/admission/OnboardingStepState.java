package com.sdp.enterprise.admission;

import java.time.LocalDateTime;

/**
 * 一家企业的一个入驻步骤现在的样子。
 *
 * @param startedAt   开始的时间；未开始是 null
 * @param completedAt 完成的时间；没完成是 null
 */
public record OnboardingStepState(OnboardingStep step, OnboardingStepStatus status, LocalDateTime startedAt,
        LocalDateTime completedAt) {

    public static OnboardingStepState todo(OnboardingStep step) {
        return new OnboardingStepState(step, OnboardingStepStatus.TODO, null, null);
    }
}
