package com.sdp.enterprise.admission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.EnterpriseSource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 准入发的三种通知：事件、接收方、变量、幂等键。通知请求在构造时就按事件登记的变量和词表检查，
 * 所以这里能构造出来就说明用的词都在词表里。
 */
class AdmissionNotifierTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 30, 10, 0);

    private final List<NotificationRequest> published = new ArrayList<>();
    private final AdmissionNotifier notifier = new AdmissionNotifier(new NotificationPublisher() {
        @Override
        public void publish(NotificationRequest request) {
            published.add(request);
        }

        @Override
        public void publishAll(List<NotificationRequest> requests) {
            published.addAll(requests);
        }
    });

    @Test
    void 进入待审核_给运营的待审核准入_不带接收企业() {
        notifier.pendingReview(application(AdmissionStatus.PENDING, 3));

        NotificationRequest request = published.get(0);
        assertThat(request.event()).isEqualTo(NotifyEvent.OP_PENDING_REVIEW);
        assertThat(request.enterpriseId()).isNull();
        assertThat(request.variables()).containsExactly(java.util.Map.entry("item", "准入"));
        assertThat(request.dedupKey()).isEqualTo("admission-70001-pending-3");
    }

    @Test
    void 四种结论各有一个说法_都在通知事件登记的词表里() {
        for (AdmissionConclusion conclusion : AdmissionConclusion.values()) {
            notifier.reviewResult(application(conclusion.transition().to(), 2), conclusion);
        }

        assertThat(published).hasSize(4).allSatisfy(request -> {
            assertThat(request.event()).isEqualTo(NotifyEvent.DN_ADMISSION_REVIEW_RESULT);
            assertThat(request.enterpriseId()).isEqualTo(9_550_001L);
            assertThat(request.variables()).containsEntry("item", "准入");
            assertThat(request.dedupKey()).isEqualTo("admission-70001-review-2");
            assertThat(request.recipientUserIds()).as("按角色找企业管理员，不指定人").isEmpty();
        });
        assertThat(published.stream().map(request -> request.variables().get("result")).toList())
                .containsExactly("通过", "要求补充", "登记意向", "暂缓");
        assertThat(AdmissionNotifier.resultWord(AdmissionConclusion.RETURN)).isEqualTo("要求补充");
    }

    @Test
    void 受理范围扩大_发给登记的联系人也就是提交申请的人() {
        notifier.scopeOpened(application(AdmissionStatus.INTENT, 2));

        NotificationRequest request = published.get(0);
        assertThat(request.event()).isEqualTo(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED);
        assertThat(request.enterpriseId()).isEqualTo(9_550_001L);
        assertThat(request.recipientUserIds()).containsExactly(95_500_011L);
        assertThat(request.externalMobile()).isNull();
        assertThat(request.variables()).isEmpty();
        assertThat(request.dedupKey()).isEqualTo("admission-70001-scope-2");
    }

    @Test
    void 幂等键随状态版本号变_同一次变更重复发布算一次_下一次变更是新的() {
        notifier.pendingReview(application(AdmissionStatus.PENDING, 1));
        notifier.pendingReview(application(AdmissionStatus.PENDING, 1));
        notifier.pendingReview(application(AdmissionStatus.PENDING, 3));

        assertThat(published.stream().map(NotificationRequest::dedupKey).distinct().toList())
                .containsExactly("admission-70001-pending-1", "admission-70001-pending-3");
        assertThat(published).allSatisfy(request -> assertThat(request.dedupKey()).matches("[A-Za-z0-9_.:-]{1,64}"));
    }

    @Test
    void 幂等键在申请标识最长的时候也不超长() {
        AdmissionApplication longest = new AdmissionApplication(Long.MAX_VALUE, 9_550_001L, "测试企业",
                AdmissionStatus.PENDING, 999_999L, BusinessForm.TRADER, false, null, null, null,
                EnterpriseSource.SELF_REGISTERED, true, 1, 95_500_011L, "张三", AT, AT, null, List.of(), null, null,
                null, null);
        assertThatCode(() -> notifier.pendingReview(longest)).doesNotThrowAnyException();
        assertThatCode(() -> notifier.reviewResult(longest, AdmissionConclusion.DEFER)).doesNotThrowAnyException();
        assertThatCode(() -> notifier.scopeOpened(longest)).doesNotThrowAnyException();
    }

    @Test
    void 应用里没有通知组件_只写日志_不拦业务() {
        AdmissionNotifier silent = new AdmissionNotifier(null);

        assertThatCode(() -> {
            silent.pendingReview(application(AdmissionStatus.PENDING, 1));
            silent.reviewResult(application(AdmissionStatus.APPROVED, 2), AdmissionConclusion.APPROVE);
            silent.scopeOpened(application(AdmissionStatus.INTENT, 2));
        }).doesNotThrowAnyException();
    }

    private static AdmissionApplication application(AdmissionStatus status, long version) {
        return new AdmissionApplication(70_001L, 9_550_001L, "测试企业", status, version, BusinessForm.TRADER, false,
                null, null, null, EnterpriseSource.SELF_REGISTERED, true, 1, 95_500_011L, "张三", AT, AT, null,
                List.of(), null, null, null, null);
    }
}
