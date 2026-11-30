package com.sdp.enterprise.listing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 上架和申报核对发的三种通知：事件、接收方、变量、幂等键。通知请求在构造时就按事件登记的变量和词表检查，
 * 所以这里能构造出来就说明用的词都在词表里。
 */
class ListingNotifierTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 30, 10, 0);
    private static final long ENTERPRISE = 9_525_001L;

    private final List<NotificationRequest> published = new ArrayList<>();
    private final ListingNotifier notifier = new ListingNotifier(new NotificationPublisher() {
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
    void 进入待审核_给运营的待审核上架_不带接收企业() {
        notifier.pendingReview(listing(ENTERPRISE, ListingStatus.PENDING, 3));

        NotificationRequest request = published.get(0);
        assertThat(request.event()).isEqualTo(NotifyEvent.OP_PENDING_REVIEW);
        assertThat(request.enterpriseId()).isNull();
        assertThat(request.variables()).containsExactly(Map.entry("item", "上架"));
        assertThat(request.dedupKey()).isEqualTo("listing-9525001-pending-3");
    }

    @Test
    void 审核的两个结论各有一个说法_发给企业管理员_都在通知事件登记的词表里() {
        notifier.reviewResult(listing(ENTERPRISE, ListingStatus.LISTED, 2), ReviewConclusion.APPROVE);
        notifier.reviewResult(listing(ENTERPRISE, ListingStatus.NOT_LISTED, 2), ReviewConclusion.REJECT);

        assertThat(published).hasSize(2).allSatisfy(request -> {
            assertThat(request.event()).isEqualTo(NotifyEvent.DN_ADMISSION_REVIEW_RESULT);
            assertThat(request.enterpriseId()).isEqualTo(ENTERPRISE);
            assertThat(request.variables()).containsEntry("item", "上架");
            assertThat(request.dedupKey()).isEqualTo("listing-9525001-review-2");
            assertThat(request.recipientUserIds()).as("按角色找企业管理员，不指定人").isEmpty();
        });
        assertThat(published.stream().map(request -> request.variables().get("result")).toList())
                .containsExactly("通过", "驳回");
    }

    @Test
    void 提醒企业核对申报_发给企业管理员_通知里不带大类和占比() {
        notifier.declarationMismatch(check(ENTERPRISE, 4));

        NotificationRequest request = published.get(0);
        assertThat(request.event()).isEqualTo(NotifyEvent.DN_CATEGORY_DECLARATION_MISMATCH);
        assertThat(request.enterpriseId()).isEqualTo(ENTERPRISE);
        assertThat(request.variables()).isEmpty();
        assertThat(request.recipientUserIds()).isEmpty();
        assertThat(request.dedupKey()).isEqualTo("declaration-check-9525001-remind-4");
    }

    @Test
    void 幂等键随版本号变_同一次变更重复发布算一次_下一次变更是新的() {
        notifier.pendingReview(listing(ENTERPRISE, ListingStatus.PENDING, 1));
        notifier.pendingReview(listing(ENTERPRISE, ListingStatus.PENDING, 1));
        notifier.pendingReview(listing(ENTERPRISE, ListingStatus.PENDING, 5));

        assertThat(published.stream().map(NotificationRequest::dedupKey).distinct().toList())
                .containsExactly("listing-9525001-pending-1", "listing-9525001-pending-5");
        assertThat(published).allSatisfy(request -> assertThat(request.dedupKey()).matches("[A-Za-z0-9_.:-]{1,64}"));
    }

    @Test
    void 幂等键在企业标识和版本号最长的时候也不超长() {
        Listing longest = listing(Long.MAX_VALUE, ListingStatus.PENDING, Long.MAX_VALUE);

        assertThatCode(() -> notifier.pendingReview(longest)).doesNotThrowAnyException();
        assertThatCode(() -> notifier.reviewResult(longest, ReviewConclusion.REJECT)).doesNotThrowAnyException();
        assertThatCode(() -> notifier.declarationMismatch(check(Long.MAX_VALUE, Long.MAX_VALUE)))
                .doesNotThrowAnyException();
    }

    @Test
    void 应用里没有通知组件_只写日志_不拦业务() {
        ListingNotifier silent = new ListingNotifier(null);

        assertThatCode(() -> {
            silent.pendingReview(listing(ENTERPRISE, ListingStatus.PENDING, 1));
            silent.reviewResult(listing(ENTERPRISE, ListingStatus.LISTED, 2), ReviewConclusion.APPROVE);
            silent.declarationMismatch(check(ENTERPRISE, 1));
        }).doesNotThrowAnyException();
    }

    private static Listing listing(long enterpriseId, ListingStatus status, long version) {
        return new Listing(enterpriseId, status, version, AT, ListingMode.NONE, ListingMode.REAL_NAME, 0, 1, 1,
                enterpriseId * 10 + 1, AT, null, null, null, null, null, null, null, null);
    }

    private static DeclarationCheck check(long enterpriseId, long version) {
        return new DeclarationCheck(enterpriseId, CheckStatus.REMINDED, version, 3, 10,
                List.of("CONSTRUCTION_STEEL"), List.of(), List.of("PIPE"), List.of(), 1, AT,
                List.of(RemindChannel.SITE_MESSAGE), null, 501L, AT, AT);
    }
}
