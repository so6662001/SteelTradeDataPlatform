package com.sdp.access.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessCallRecord;
import com.sdp.access.AccessEnv;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 调用记录在消息队列里的写法：写出去再读回来一样；读不懂的整条拒收。
 */
class AccessCallLogCodecTest {

    private static final AccessCallRecord FULL = new AccessCallRecord(9_635_040_000_001L, 9_635_040L, AccessEnv.SANDBOX,
            77L, "ERP-NC", LocalDateTime.of(2026, 12, 1, 9, 12, 7, 345_000_000), "POST /sales/batch", "B20261201-01",
            120, 202, 0, "已受理", List.of("PRICE_DROPPED", "ROWS_SKIPPED"), 86, "req-0123456789abcdef");
    private static final AccessCallRecord BARE = new AccessCallRecord(9_635_040_000_002L, 9_635_040L, AccessEnv.PROD,
            78L, "ERP-NC", LocalDateTime.of(2026, 12, 1, 9, 12, 8), "GET /ping", null, null, 401, 1002, "签名错误",
            List.of(), 1, null);

    @Test
    void 写出去再读回来_每个字段都一样_空的还是空的() {
        List<AccessCallRecord> back = AccessCallLogCodec.decode(AccessCallLogCodec.encode(List.of(FULL, BARE)));

        assertThat(back).containsExactly(FULL, BARE);
        assertThat(back.get(1).batchNo()).isNull();
        assertThat(back.get(1).rowCount()).isNull();
        assertThat(back.get(1).requestId()).isNull();
    }

    @Test
    void 空的一批也能写能读() {
        assertThat(AccessCallLogCodec.decode(AccessCallLogCodec.encode(List.of()))).isEmpty();
    }

    @Test
    void 消息体是带版本号的JSON_中文原样() {
        String json = new String(AccessCallLogCodec.encode(List.of(BARE)), StandardCharsets.UTF_8);

        assertThat(json).startsWith("{\"v\":1,\"records\":[{").contains("\"resultMessage\":\"签名错误\"")
                .contains("\"calledAt\":\"2026-12-01T09:12:08\"").contains("\"env\":\"PROD\"");
    }

    @Test
    void 多出来的不认识的字段跳过_以后加字段不用两边一起发版() {
        String json = new String(AccessCallLogCodec.encode(List.of(FULL)), StandardCharsets.UTF_8)
                .replace("\"callId\":", "\"somethingNew\":{\"a\":[1,2]},\"callId\":");

        assertThat(AccessCallLogCodec.decode(json.getBytes(StandardCharsets.UTF_8))).containsExactly(FULL);
    }

    @Test
    void 不认识的版本_不是这个格式的_缺必要字段的_整条拒收() {
        String json = new String(AccessCallLogCodec.encode(List.of(FULL)), StandardCharsets.UTF_8);

        for (String bad : List.of(json.replace("\"v\":1", "\"v\":2"), "[]", "{}", "not json", "",
                "{\"v\":1,\"records\":{}}", json.replace("\"callId\":9635040000001,", ""),
                json.replace("\"SANDBOX\"", "\"STAGING\""), json.replace("2026-12-01T09:12:07.345", "昨天"))) {
            assertThatThrownBy(() -> AccessCallLogCodec.decode(bad.getBytes(StandardCharsets.UTF_8)))
                    .as("消息体 [%s]", bad).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
