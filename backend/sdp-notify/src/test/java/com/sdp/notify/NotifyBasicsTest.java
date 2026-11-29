package com.sdp.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.ports.notification.NotificationChannel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 通知组件里不碰数据库的几样小东西：配置项、表名、时间、通道、存进库里的 JSON。
 */
class NotifyBasicsTest {

    // ---------------------------------------------------------------- 配置项

    @Test
    void 默认的配置项过得了检查_默认不投递() {
        NotifyProperties properties = new NotifyProperties();

        properties.validate();
        assertThat(properties.getDispatcher().isEnabled()).isFalse();
        assertThat(properties.getDispatcher().getPollInterval()).isEqualTo(Duration.ofSeconds(5));
        assertThat(properties.getDispatcher().getMaxRecipients()).isEqualTo(200);
        assertThat(properties.getRetry().getMaxAttempts()).isEqualTo(5);
        assertThat(properties.getRetry().getBackoff()).containsExactly(Duration.ofMinutes(1), Duration.ofMinutes(5),
                Duration.ofMinutes(30), Duration.ofHours(2));
        assertThat(properties.getReceipt().getTimeout()).isEqualTo(Duration.ofHours(24));
        assertThat(properties.getInbox().getVisibleDays()).isEqualTo(90);
        assertThat(properties.getInbox().getUnreadCap()).isEqualTo(999);
    }

    @Test
    void 退避间隔_按第几次失败取_次数多了用最后一项() {
        NotifyProperties.Retry retry = new NotifyProperties().getRetry();

        assertThat(retry.backoffAfter(1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(retry.backoffAfter(2)).isEqualTo(Duration.ofMinutes(5));
        assertThat(retry.backoffAfter(4)).isEqualTo(Duration.ofHours(2));
        assertThat(retry.backoffAfter(9)).isEqualTo(Duration.ofHours(2));
        assertThat(retry.backoffAfter(0)).isEqualTo(Duration.ofMinutes(1));
    }

    @Test
    void 配置写错了_检查不过_说得出是哪一项() {
        assertInvalid(p -> p.getDispatcher().setPollInterval(Duration.ZERO), "sdp.notify.dispatcher.poll-interval");
        assertInvalid(p -> p.getDispatcher().setRetryBackoff(Duration.ofSeconds(-1)),
                "sdp.notify.dispatcher.retry-backoff");
        assertInvalid(p -> p.getDispatcher().setBatchSize(0), "sdp.notify.dispatcher.batch-size");
        assertInvalid(p -> p.getDispatcher().setBatchSize(501), "sdp.notify.dispatcher.batch-size");
        assertInvalid(p -> p.getDispatcher().setMaxAttempts(0), "sdp.notify.dispatcher.max-attempts");
        assertInvalid(p -> p.getDispatcher().setMaxRecipients(201), "sdp.notify.dispatcher.max-recipients");
        assertInvalid(p -> p.getSend().setBatchSize(0), "sdp.notify.send.batch-size");
        assertInvalid(p -> p.getSend().setLease(null), "sdp.notify.send.lease");
        assertInvalid(p -> p.getRetry().setMaxAttempts(21), "sdp.notify.retry.max-attempts");
        assertInvalid(p -> p.getRetry().setBackoff(List.of()), "sdp.notify.retry.backoff");
        assertInvalid(p -> p.getRetry().setBackoff(List.of(Duration.ofMinutes(1), Duration.ZERO)),
                "sdp.notify.retry.backoff");
        assertInvalid(p -> p.getReceipt().setPollInterval(Duration.ZERO), "sdp.notify.receipt.poll-interval");
        assertInvalid(p -> p.getReceipt().setTimeout(null), "sdp.notify.receipt.timeout");
        assertInvalid(p -> p.getInbox().setVisibleDays(0), "sdp.notify.inbox.visible-days");
        assertInvalid(p -> p.getInbox().setVisibleDays(367), "sdp.notify.inbox.visible-days");
        assertInvalid(p -> p.getInbox().setUnreadCap(1000), "sdp.notify.inbox.unread-cap");
    }

    private static void assertInvalid(Consumer<NotifyProperties> change, String name) {
        NotifyProperties properties = new NotifyProperties();
        change.accept(properties);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(name);
    }

    // ---------------------------------------------------------------- 表名

    @Test
    void 表名_只有正式的和测试用的两种() {
        NotifyTables standard = NotifyTables.standard();
        assertThat(List.of(standard.template(), standard.outbox(), standard.event(), standard.delivery(),
                standard.attempt(), standard.sendQueue(), standard.inbox())).containsExactly("notify_template",
                "notify_outbox", "notify_event", "notify_delivery", "notify_delivery_attempt", "notify_send_queue",
                "notify_inbox");

        NotifyTables test = NotifyTables.forTest("unit");
        assertThat(test.outbox()).isEqualTo("it_notify_unit_outbox");
        assertThat(test.inbox()).isEqualTo("it_notify_unit_inbox");

        assertThat(NotifyTables.requireTable("notify_inbox", "notify_inbox")).isEqualTo("notify_inbox");
        assertThat(NotifyTables.requireTable("it_notify_unit_inbox", "notify_inbox"))
                .isEqualTo("it_notify_unit_inbox");
        for (String bad : new String[] {"notify_outbox", "sys_param", "it_other_inbox",
                "notify_inbox; DROP TABLE notify_inbox", "it_notify_", "it_notify_A", "it_notify_x y",
                "sdp_detail.it_notify_x", ""}) {
            assertThatThrownBy(() -> NotifyTables.requireTable(bad, "notify_inbox")).as(bad)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> NotifyTables.requireTable(null, "notify_inbox"))
                .isInstanceOf(RuntimeException.class);
    }

    // ---------------------------------------------------------------- 时间

    @Test
    void 时间_按东八区算_截到毫秒() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-29T16:30:00.123456789Z"), ZoneOffset.UTC);

        assertThat(NotifyTime.now(clock)).isEqualTo(LocalDateTime.of(2026, 11, 30, 0, 30, 0, 123_000_000));
        assertThat(NotifyTime.today(clock)).as("东八区已经是第二天").isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(NotifyTime.of(Instant.parse("2026-11-29T00:00:00.999999Z")))
                .isEqualTo(LocalDateTime.of(2026, 11, 29, 8, 0, 0, 999_000_000));
    }

    // ---------------------------------------------------------------- 通道

    @Test
    void 通道_站内信在本板块_其余三个对着通知端口() {
        assertThat(NotifyChannel.INBOX.external()).isFalse();
        assertThat(NotifyChannel.SMS.external()).isTrue();
        assertThat(NotifyChannel.SMS.portChannel()).isEqualTo(NotificationChannel.SMS);
        assertThat(NotifyChannel.EMAIL.portChannel()).isEqualTo(NotificationChannel.EMAIL);
        assertThat(NotifyChannel.WECHAT.portChannel()).isEqualTo(NotificationChannel.WECHAT);
        assertThat(NotifyChannel.fromCode("SMS")).contains(NotifyChannel.SMS);
        assertThat(NotifyChannel.fromCode("sms")).isEmpty();
        assertThat(NotifyChannel.fromCode("FAX")).isEmpty();
        assertThat(NotifyChannel.fromCode(null)).isEmpty();
        for (NotifyChannel channel : NotifyChannel.values()) {
            assertThat(channel.label()).isNotBlank();
        }
    }

    // ---------------------------------------------------------------- 存进库里的 JSON

    @Test
    void 发件箱和发送队列的内容_编了能解回来_写进日志的样子不带手机号和变量的值() {
        NotifyPayloads.Outbox outbox = new NotifyPayloads.Outbox(Map.of("result", "通过"), List.of(11L, 12L),
                "13800005555");
        NotifyPayloads.Outbox back = NotifyPayloads.decodeOutbox(NotifyPayloads.encode(outbox));
        assertThat(back.variables()).containsExactly(Map.entry("result", "通过"));
        assertThat(back.userIds()).containsExactly(11L, 12L);
        assertThat(back.mobile()).isEqualTo("13800005555");
        assertThat(outbox.toString()).doesNotContain("13800005555").doesNotContain("通过");

        NotifyPayloads.Outbox empty = NotifyPayloads.decodeOutbox("{}");
        assertThat(empty.variables()).isEmpty();
        assertThat(empty.userIds()).isEmpty();
        assertThat(empty.mobile()).isNull();

        NotifyPayloads.Send send = new NotifyPayloads.Send("SDP_INVITE", Map.of("inviteCode", "INV-1"), 0,
                "13800005555");
        NotifyPayloads.Send sendBack = NotifyPayloads.decodeSend(NotifyPayloads.encode(send));
        assertThat(sendBack).isEqualTo(send);
        assertThat(send.toString()).doesNotContain("13800005555").doesNotContain("INV-1");
    }

    @Test
    void 认不出来的JSON_报错里不带原文() {
        assertThatThrownBy(() -> NotifyPayloads.decodeOutbox("{\"mobile\":\"13800005555\""))
                .isInstanceOf(IllegalStateException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("13800005555"))
                .hasNoCause();
    }

    @Test
    void 手机号打码_只留前三后四() {
        assertThat(NotifyPayloads.maskMobile("13800005555")).isEqualTo("138****5555");
        assertThat(NotifyPayloads.maskMobile("1234567")).isEqualTo("***");
        assertThat(NotifyPayloads.maskMobile(null)).isEqualTo("***");
    }
}
