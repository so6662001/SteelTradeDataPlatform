package com.sdp.app.biz.params;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** 参数变更的两种通知翻译成通知组件的哪个事件、发给谁、带什么，以及重复发是不是同一件事。 */
class ParamNotificationsTest {

    private static final LocalDate RAISED_ON = LocalDate.of(2026, 11, 23);
    private static final LocalDateTime EFFECTIVE_AT = LocalDateTime.of(2026, 12, 1, 0, 0);

    private final InMemoryNotificationPublisher published = new InMemoryNotificationPublisher();
    private final List<Integer> batchSizes = new ArrayList<>();

    private static <T> ObjectProvider<T> provider(T bean) {
        return new ObjectProvider<>() {

            @Override
            public T getObject() {
                return bean;
            }
        };
    }

    /** 下游企业是 from 到 to（含两头），一批最多给 batchSize 家。 */
    private ParamNotifications notifications(long from, long to) {
        DownstreamAudience audience = (batchSize, consumer) -> {
            List<Long> all = LongStream.rangeClosed(from, to).boxed().toList();
            for (int start = 0; start < all.size(); start += batchSize) {
                List<Long> batch = all.subList(start, Math.min(all.size(), start + batchSize));
                batchSizes.add(batch.size());
                consumer.accept(batch);
            }
        };
        return new ParamNotifications(provider(published), provider(audience));
    }

    private static ParamNotice notice(ParamNotice.Kind kind, LocalDateTime effectiveAt) {
        return new ParamNotice(kind, 77001L, "CHG-20261123-01", "PLATFORM_PARAM", "disclosure.k",
                "单元格最小贡献企业数", effectiveAt, RAISED_ON);
    }

    @Test
    void 待复核_发一条给安全审计员的通知_不带接收企业_不带参数的名称和取值() {
        notifications(1, 3).handle(notice(ParamNotice.Kind.REVIEW_PENDING, null));

        assertThat(published.published()).hasSize(1);
        NotificationRequest request = published.published().get(0);
        assertThat(request.event()).isEqualTo(NotifyEvent.OP_SECURITY_REVIEW_PENDING);
        assertThat(request.enterpriseId()).isNull();
        assertThat(request.dedupKey()).isEqualTo("param-review-77001");
        assertThat(request.occurredOn()).isEqualTo(RAISED_ON);
        assertThat(request.variables()).isEqualTo(Map.of("item", "参数变更待复核"));
        assertThat(request.recipientUserIds()).isEmpty();
    }

    @Test
    void 生效前公告_每家下游企业一条_只带生效日期() {
        notifications(9300001, 9300003).handle(notice(ParamNotice.Kind.ANNOUNCEMENT, EFFECTIVE_AT));

        assertThat(published.published()).hasSize(3);
        assertThat(published.published()).extracting(NotificationRequest::enterpriseId)
                .containsExactly(9300001L, 9300002L, 9300003L);
        assertThat(published.published()).allSatisfy(request -> {
            assertThat(request.event()).isEqualTo(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE);
            assertThat(request.dedupKey()).isEqualTo("param-announce-77001");
            assertThat(request.occurredOn()).isEqualTo(RAISED_ON);
            assertThat(request.variables()).isEqualTo(Map.of("effectiveDate", "2026-12-01"));
        });
    }

    @Test
    void 生效前公告_企业多的时候分批发布_一批不超过通知组件的上限_一家不落一家不重() {
        notifications(1, 1203).handle(notice(ParamNotice.Kind.ANNOUNCEMENT, EFFECTIVE_AT));

        assertThat(batchSizes).containsExactly(NotificationPublisher.MAX_BATCH, NotificationPublisher.MAX_BATCH, 203);
        assertThat(published.published()).hasSize(1203);
        assertThat(published.published()).extracting(NotificationRequest::enterpriseId).doesNotHaveDuplicates();
    }

    @Test
    void 重复调一次_发布的和第一次一模一样_通知组件按企业日期事件幂等键认得出是同一件事() {
        ParamNotifications notifications = notifications(9300001, 9300002);
        notifications.handle(notice(ParamNotice.Kind.ANNOUNCEMENT, EFFECTIVE_AT));
        notifications.handle(notice(ParamNotice.Kind.REVIEW_PENDING, null));
        List<NotificationRequest> first = published.published();
        published.clear();
        notifications.handle(notice(ParamNotice.Kind.ANNOUNCEMENT, EFFECTIVE_AT));
        notifications.handle(notice(ParamNotice.Kind.REVIEW_PENDING, null));

        assertThat(published.published()).isEqualTo(first);
    }

    @Test
    void 没有下游企业_公告一条也不发_不算出错() {
        DownstreamAudience nobody = (batchSize, consumer) -> { };
        new ParamNotifications(provider(published), provider(nobody))
                .handle(notice(ParamNotice.Kind.ANNOUNCEMENT, EFFECTIVE_AT));

        assertThat(published.published()).isEmpty();
    }

    @Test
    void 发布出错_异常原样抛出去_参数中心据此下一轮再发() {
        NotificationPublisher broken = new NotificationPublisher() {

            @Override
            public void publish(NotificationRequest request) {
                throw new IllegalStateException("发件箱写不进去（测试里故意的）");
            }

            @Override
            public void publishAll(List<NotificationRequest> requests) {
                throw new IllegalStateException("发件箱写不进去（测试里故意的）");
            }
        };
        DownstreamAudience one = (batchSize, consumer) -> consumer.accept(List.of(9300001L));
        ParamNotifications notifications = new ParamNotifications(provider(broken), provider(one));

        assertThatThrownBy(() -> notifications.handle(notice(ParamNotice.Kind.REVIEW_PENDING, null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> notifications.handle(notice(ParamNotice.Kind.ANNOUNCEMENT, EFFECTIVE_AT)))
                .isInstanceOf(IllegalStateException.class);
        // 待生效的变更一定有生效时间；万一没有，也不发一条没有日期的公告
        assertThatThrownBy(() -> notifications(1, 1).handle(notice(ParamNotice.Kind.ANNOUNCEMENT, null)))
                .isInstanceOf(IllegalStateException.class);
    }
}
