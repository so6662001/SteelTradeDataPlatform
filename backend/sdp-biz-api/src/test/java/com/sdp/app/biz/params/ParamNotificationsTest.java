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

/** 参数变更的五种通知翻译成通知组件的哪个事件、发给谁、带什么，以及重复发是不是同一件事。 */
class ParamNotificationsTest {

    private static final LocalDate RAISED_ON = LocalDate.of(2026, 11, 23);
    private static final LocalDateTime RAISED_AT = LocalDateTime.of(2026, 11, 23, 10, 15, 30, 123_000_000);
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
        return notice(kind, effectiveAt, "单元格最小贡献企业数", RAISED_AT);
    }

    private static ParamNotice notice(ParamNotice.Kind kind, LocalDateTime effectiveAt, String objectName,
            LocalDateTime raisedAt) {
        return new ParamNotice(kind, 77001L, "CHG-20261123-01", "PLATFORM_PARAM", "disclosure.k", objectName,
                effectiveAt, raisedAt == null ? RAISED_ON : raisedAt.toLocalDate(), raisedAt);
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
    void 撤销申请待复核_发一条给安全审计员的通知_写明是撤销申请_幂等键带这一次申请的时刻() {
        ParamNotifications notifications = notifications(1, 3);
        notifications.handle(notice(ParamNotice.Kind.CANCEL_REVIEW_PENDING, EFFECTIVE_AT));

        assertThat(published.published()).hasSize(1);
        NotificationRequest request = published.published().get(0);
        assertThat(request.event()).isEqualTo(NotifyEvent.OP_SECURITY_REVIEW_PENDING);
        assertThat(request.enterpriseId()).isNull();
        assertThat(request.dedupKey()).isEqualTo("param-cancel-review-77001-20261123101530123");
        assertThat(request.occurredOn()).isEqualTo(RAISED_ON);
        assertThat(request.variables()).isEqualTo(Map.of("item", "参数变更的撤销申请待复核"));
        // 这个说法是通知事件登记过的取值
        assertThat(NotifyEvent.OP_SECURITY_REVIEW_PENDING.variables().get(0).allowed())
                .contains(ParamNotifications.REVIEW_ITEM, ParamNotifications.CANCEL_REVIEW_ITEM);

        // 同一次申请重发：同一个键。驳回以后再申请一次：另一个键，是另一件事
        notifications.handle(notice(ParamNotice.Kind.CANCEL_REVIEW_PENDING, EFFECTIVE_AT));
        notifications.handle(notice(ParamNotice.Kind.CANCEL_REVIEW_PENDING, EFFECTIVE_AT, "单元格最小贡献企业数",
                RAISED_AT.plusHours(3)));
        assertThat(published.published()).extracting(NotificationRequest::dedupKey).containsExactly(
                "param-cancel-review-77001-20261123101530123", "param-cancel-review-77001-20261123101530123",
                "param-cancel-review-77001-20261123131530123");
        // 和提交时的待复核不是同一个键
        assertThat(request.dedupKey()).isNotEqualTo("param-review-77001");
        // 键的长度在通知组件的限制以内，变更标识取到最长也一样
        ParamNotice longest = new ParamNotice(ParamNotice.Kind.CANCEL_REVIEW_PENDING, Long.MAX_VALUE,
                "CHG-20261123-01", "PLATFORM_PARAM", "disclosure.k", "名称", EFFECTIVE_AT, RAISED_ON, RAISED_AT);
        published.clear();
        notifications.handle(longest);
        assertThat(published.published().get(0).dedupKey()).hasSizeLessThanOrEqualTo(64);
    }

    @Test
    void 生效时通知_关闭了提前公告的变更生效以后_每家下游企业一条_日期是实际生效的那一天() {
        // 原定的生效时间是 12-01，实际生效（通知发生）在 11-23：通知里写实际的
        notifications(9300001, 9300003).handle(notice(ParamNotice.Kind.EFFECTIVE_NOTICE, EFFECTIVE_AT));

        assertThat(published.published()).hasSize(3);
        assertThat(published.published()).extracting(NotificationRequest::enterpriseId)
                .containsExactly(9300001L, 9300002L, 9300003L);
        assertThat(published.published()).allSatisfy(request -> {
            assertThat(request.event()).isEqualTo(NotifyEvent.DN_DISCLOSURE_PARAM_CHANGED);
            assertThat(request.dedupKey()).isEqualTo("param-effective-77001");
            assertThat(request.occurredOn()).isEqualTo(RAISED_ON);
            assertThat(request.variables()).isEqualTo(Map.of("effectiveDate", "2026-11-23"));
        });
    }

    @Test
    void 公告作废_每家下游企业一条_带原公告说的是哪一项和原定的生效日期_不带取值() {
        notifications(9300001, 9300002).handle(notice(ParamNotice.Kind.ANNOUNCE_VOID, EFFECTIVE_AT,
                "单元格最小贡献企业数、价格类最小贡献企业数、最小回补批量", RAISED_AT));

        assertThat(published.published()).hasSize(2);
        assertThat(published.published()).allSatisfy(request -> {
            assertThat(request.event()).isEqualTo(NotifyEvent.DN_DISCLOSURE_PARAM_NOTICE_VOID);
            assertThat(request.dedupKey()).isEqualTo("param-announce-void-77001");
            assertThat(request.occurredOn()).isEqualTo(RAISED_ON);
            assertThat(request.variables()).isEqualTo(Map.of("item",
                    "单元格最小贡献企业数、价格类最小贡献企业数、最小回补批量", "effectiveDate", "2026-12-01"));
        });
        // 和原来那条公告不是同一个键：公告发过了，作废的通知不能被当成重复的去掉
        assertThat(published.published().get(0).dedupKey()).isNotEqualTo("param-announce-77001");
    }

    @Test
    void 公告作废_名称太长的截到最后一个完整的名称_放不下或没有名称的说披露参数() {
        assertThat(ParamNotifications.voidItem("单元格最小贡献企业数")).isEqualTo("单元格最小贡献企业数");
        assertThat(ParamNotifications.voidItem("  单元格最小贡献企业数 ")).isEqualTo("单元格最小贡献企业数");
        assertThat(ParamNotifications.voidItem(null)).isEqualTo("披露参数");
        assertThat(ParamNotifications.voidItem("  ")).isEqualTo("披露参数");

        String exact = "名".repeat(64);
        assertThat(ParamNotifications.voidItem(exact)).isEqualTo(exact);
        // 三个名称连起来 20 + 1 + 30 + 1 + 20 = 72 个字符，超过 64：留前两个，接“等”
        String joined = "甲".repeat(20) + "、" + "乙".repeat(30) + "、" + "丙".repeat(20);
        assertThat(ParamNotifications.voidItem(joined)).isEqualTo("甲".repeat(20) + "、" + "乙".repeat(30) + "等");
        assertThat(ParamNotifications.voidItem(joined).length()).isLessThanOrEqualTo(64);
        // 第一个名称自己就放不下
        assertThat(ParamNotifications.voidItem("名".repeat(65))).isEqualTo("披露参数");
        assertThat(ParamNotifications.voidItem("名".repeat(70) + "、乙")).isEqualTo("披露参数");
        // 截完正好卡在上限：63 个字符加“等”
        String edge = "甲".repeat(63) + "、" + "乙".repeat(5);
        assertThat(ParamNotifications.voidItem(edge)).isEqualTo("甲".repeat(63) + "等").hasSize(64);
    }

    @Test
    void 五种通知各用各的幂等键_同一条变更的几种通知不会互相当成重复的() {
        ParamNotifications notifications = notifications(9300001, 9300001);
        for (ParamNotice.Kind kind : ParamNotice.Kind.values()) {
            notifications.handle(notice(kind, EFFECTIVE_AT));
        }
        assertThat(published.published()).hasSize(ParamNotice.Kind.values().length);
        assertThat(published.published()).extracting(NotificationRequest::dedupKey).doesNotHaveDuplicates();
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
        for (ParamNotice.Kind kind : ParamNotice.Kind.values()) {
            notifications.handle(notice(kind, EFFECTIVE_AT));
        }
        List<NotificationRequest> first = List.copyOf(published.published());
        assertThat(first).hasSize(2 + 3 * 2);
        published.clear();
        for (ParamNotice.Kind kind : ParamNotice.Kind.values()) {
            notifications.handle(notice(kind, EFFECTIVE_AT));
        }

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
        assertThatThrownBy(() -> notifications.handle(notice(ParamNotice.Kind.CANCEL_REVIEW_PENDING, EFFECTIVE_AT)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> notifications.handle(notice(ParamNotice.Kind.EFFECTIVE_NOTICE, EFFECTIVE_AT)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> notifications.handle(notice(ParamNotice.Kind.ANNOUNCE_VOID, EFFECTIVE_AT)))
                .isInstanceOf(IllegalStateException.class);
        // 待生效的变更一定有生效时间；万一没有，也不发一条没有日期的公告、没有日期的作废通知
        assertThatThrownBy(() -> notifications(1, 1).handle(notice(ParamNotice.Kind.ANNOUNCEMENT, null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> notifications(1, 1).handle(notice(ParamNotice.Kind.ANNOUNCE_VOID, null)))
                .isInstanceOf(IllegalStateException.class);
        // 撤销申请没有申请的时刻就拼不出这一次的幂等键，不发
        assertThatThrownBy(() -> notifications(1, 1).handle(notice(ParamNotice.Kind.CANCEL_REVIEW_PENDING,
                EFFECTIVE_AT, "名称", null))).isInstanceOf(IllegalStateException.class);
        assertThat(published.published()).isEmpty();
    }
}
