package com.sdp.notify.inbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InboxMessageTest {

    @Test
    void 对外的消息标识_日期加标识_拆得回来() {
        String id = InboxMessage.externalId(LocalDate.of(2026, 11, 29), 7_300_000_000_000_001L);

        assertThat(id).isEqualTo("20261129-7300000000000001");
        InboxMessage.Key key = InboxMessage.parse(id).orElseThrow();
        assertThat(key.msgDate()).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(key.messageId()).isEqualTo(7_300_000_000_000_001L);
        assertThat(InboxMessage.parse("20260101-1")).isPresent();
        assertThat(InboxMessage.parse("20261129-" + Long.MAX_VALUE)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "7300000000000001", "2026-11-29-73", "20261129_73", "20261129-", "20261129-0",
            "20261129-073", "20261129--73", "20261329-73", "20261130-73 ", " 20261130-73", "20260230-73",
            "20261129-73; DROP TABLE notify_inbox", "20261129-99999999999999999999", "20261129-9223372036854775808",
            "２０２６１１２９-73", "20261129-73\n"})
    void 写法不对的_认不出来_不报错(String externalId) {
        assertThat(InboxMessage.parse(externalId)).as(externalId).isEmpty();
    }

    @Test
    void 没有给_认不出来() {
        assertThat(InboxMessage.parse(null)).isEmpty();
    }
}
