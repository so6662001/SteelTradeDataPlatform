package com.sdp.enterprise.admission;

import java.util.List;

/**
 * 运营看一家企业的入驻情况：步骤进度，加上协议签署记录。
 */
public record OnboardingOverview(OnboardingProgress progress, List<SigningView> signings) {
}
