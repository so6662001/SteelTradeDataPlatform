package com.sdp.access.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class PricePurgeMessageTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 10, 0, 0, 123_000_000);

    @Test
    void 写出来的样子固定_标识是字符串_里面没有任何价格数据() {
        PricePurgeMessage message = new PricePurgeMessage(1_866_000_000_000_000_001L, 9_660_101L,
                PricePurgeRequest.Range.BEFORE_DATE, LocalDate.of(2026, 11, 1), AT);

        assertThat(new String(message.encode(), StandardCharsets.UTF_8)).isEqualTo(
                "{\"v\":1,\"requestId\":\"1866000000000000001\",\"enterpriseId\":\"9660101\","
                        + "\"range\":\"BEFORE_DATE\",\"beforeDate\":\"2026-11-01\","
                        + "\"requestedAt\":\"2026-12-03T10:00:00.123\"}");
    }

    @Test
    void 写出去再读回来是同一个_全部范围时日期是空() {
        PricePurgeMessage all = new PricePurgeMessage(7L, 9_660_102L, PricePurgeRequest.Range.ALL, null,
                LocalDateTime.of(2026, 12, 3, 10, 0));
        PricePurgeMessage dated = new PricePurgeMessage(8L, 9_660_102L, PricePurgeRequest.Range.BEFORE_DATE,
                LocalDate.of(2026, 1, 1), AT);

        assertThat(new String(all.encode(), StandardCharsets.UTF_8)).contains("\"beforeDate\":null");
        assertThat(PricePurgeMessage.decode(all.encode())).isEqualTo(all);
        assertThat(PricePurgeMessage.decode(dated.encode())).isEqualTo(dated);
    }

    @Test
    void 从请求做出消息() {
        PricePurgeRequest request = new PricePurgeRequest(9L, 9_660_103L, PricePurgeRequest.Range.ALL, null,
                PricePurgeRequest.Status.REQUESTED, 55L, "某人", AT, null, null);

        assertThat(PricePurgeMessage.of(request))
                .isEqualTo(new PricePurgeMessage(9L, 9_660_103L, PricePurgeRequest.Range.ALL, null, AT));
        assertThat(new String(PricePurgeMessage.of(request).encode(), StandardCharsets.UTF_8))
                .as("消息里不带提交的人").doesNotContain("某人").doesNotContain("55");
    }

    @Test
    void 不认识的版本和读不出来的内容都拒绝() {
        assertThatThrownBy(() -> PricePurgeMessage.decode("{\"v\":2,\"requestId\":\"1\"}".getBytes(
                StandardCharsets.UTF_8))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("版本");
        assertThatThrownBy(() -> PricePurgeMessage.decode("不是 JSON".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PricePurgeMessage.decode(
                "{\"v\":1,\"requestId\":\"x\",\"enterpriseId\":\"1\",\"range\":\"ALL\",\"requestedAt\":\"2026\"}"
                        .getBytes(StandardCharsets.UTF_8))).isInstanceOf(IllegalArgumentException.class);
    }
}
